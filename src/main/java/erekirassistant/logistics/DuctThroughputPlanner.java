package erekirassistant.logistics;

import erekirassistant.mining.DrillPacker;
import erekirassistant.planning.PlanStep;
import erekirassistant.planning.ReplacePolicy;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import arc.math.geom.Geometry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Enforces Erekir's 15 items/sec duct throughput limit and builds one unified conveyor trunk per deposit/resource.
 */
public final class DuctThroughputPlanner {
    public static final float MAX_DUCT_ITEMS_PER_SEC = 15.0f;
    public static final float SHARE_LOAD_THRESHOLD = MAX_DUCT_ITEMS_PER_SEC * 0.75f; // 11.25 items/sec
    public static final float DEPOSIT_MERGE_LIMIT = 14.5f;

    private static final class Branch {
        final Item item;
        final int targetX;
        final int targetY;
        float loadPerSec;
        float supplyPerSec;
        float reservedPerSec;
        final List<int[]> ductTiles = new ArrayList<>(); // {x, y, rot}

        Branch(Item item, int targetX, int targetY, float loadPerSec) {
            this(item, targetX, targetY, loadPerSec, loadPerSec, 0f);
        }

        Branch(Item item, int targetX, int targetY, float loadPerSec, float supplyPerSec, float reservedPerSec) {
            this.item = item;
            this.targetX = targetX;
            this.targetY = targetY;
            this.loadPerSec = loadPerSec;
            this.supplyPerSec = supplyPerSec;
            this.reservedPerSec = reservedPerSec;
        }

        Branch copy() {
            Branch b = new Branch(item, targetX, targetY, loadPerSec, supplyPerSec, reservedPerSec);
            for (int[] t : ductTiles) {
                b.ductTiles.add(t.clone());
            }
            return b;
        }
    }

    private final List<Branch> branches = new ArrayList<>();
    private final Map<Long, Item> plannedItemByTile = new HashMap<>();

    public Map<Long, Item> plannedItemMap() {
        return java.util.Collections.unmodifiableMap(plannedItemByTile);
    }

    public record Snapshot(List<Branch> branches, Map<Long, Item> plannedItemByTile) {}

    public Snapshot snapshot() {
        List<Branch> copy = new ArrayList<>(branches.size());
        for (Branch b : branches) copy.add(b.copy());
        return new Snapshot(copy, new HashMap<>(plannedItemByTile));
    }

    public void restore(Snapshot snap) {
        if (snap == null) return;
        branches.clear();
        branches.addAll(snap.branches());
        plannedItemByTile.clear();
        plannedItemByTile.putAll(snap.plannedItemByTile());
    }

    /** Estimates output rate (items/sec) for Erekir drills. */
    public static float estimateDrillRate(Block drill, int oreCoverage) {
        return estimateDrillRate(drill, oreCoverage, null);
    }

    public static float estimateDrillRate(Block drill, int oreCoverage, Item item) {
        if (drill == null) return 5.0f;
        int cov = Math.max(1, oreCoverage);
        float mult = (item != null && drill instanceof mindustry.world.blocks.production.Drill dr && dr.drillMultipliers != null)
            ? dr.drillMultipliers.get(item, 1f) : 1f;
        if (drill == Blocks.eruptionDrill) return 5.333f * mult;
        if (drill == Blocks.largePlasmaBore) return Math.min(1.8f, 0.6f * cov);
        if (drill == Blocks.impactDrill) return 1.333f * mult;
        if (drill == Blocks.largeCliffCrusher) return Math.min(3.75f, 1.25f * cov);
        if (drill == Blocks.plasmaBore) return Math.min(0.75f, 0.375f * cov);
        if (drill == Blocks.cliffCrusher) return Math.min(1.091f, 0.545f * cov);
        return 2.0f;
    }

    /**
     * Selects the proper priority duct junction:
     * - forwardIsConsumer=true: forward goes to factory/turret/units, side overflows to Core -> OverflowDuct.
     * - forwardIsConsumer=false: forward goes to Core, side feeds priority consumer -> UnderflowDuct.
     */
    public static Block pickPriorityJunction(boolean forwardIsConsumer, boolean allowPriorityDuct) {
        if (allowPriorityDuct) {
            Block preferred = forwardIsConsumer ? Blocks.overflowDuct : Blocks.underflowDuct;
            if (preferred != null && preferred.unlockedNow() && preferred.environmentBuildable()) {
                return preferred;
            }
        }
        return Blocks.ductRouter;
    }

    private static boolean isPriorityConsumerLabel(String labelPrefix) {
        if (labelPrefix == null) return false;
        String lower = labelPrefix.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("боеприпасы")
            || lower.contains("в завод")
            || lower.contains("печ")
            || lower.contains("фабрик")
            || lower.contains("реконстр")
            || lower.contains("турел");
    }

    /** Pure check for whether a branch can accept additional throughput within the 75% limit. */
    public static boolean canShareBranch(float currentLoad, float additionalRate) {
        return (currentLoad + additionalRate) <= SHARE_LOAD_THRESHOLD + 1e-4f;
    }

    /** Pure check for tapping a planned branch against both the 75% duct cap and known source supply (UNKNOWN_CAPACITY <= 0 is rejected). */
    public static boolean canTapPlannedBranch(float branchSupplyPerSec, float branchReservedPerSec, float additionalRate) {
        if (branchSupplyPerSec <= 0f) return false;
        if (!canShareBranch(branchReservedPerSec, additionalRate)) return false;
        return (branchReservedPerSec + additionalRate) <= branchSupplyPerSec + 1e-4f;
    }

    /** Returns the effective rate of a DrillPacker placement, preferring its exact computed rate(). */
    public static float effectivePlacedRate(DrillPacker.Placed p, Block fallbackDrill, Item item) {
        if (p == null) return 0f;
        if (p.rate() > 1e-6) return (float) p.rate();
        Block pb = (p.spec() != null && p.spec().block instanceof Block b) ? b : fallbackDrill;
        return estimateDrillRate(pb, p.coverage(), item);
    }

    /**
     * Routes all drills of a single deposit as ONE unified system:
     * the drill closest to (targetX, targetY) establishes one main trunk (or joins an existing same-item trunk),
     * and every other drill in the deposit feeds directly into the nearest duct tile of that trunk.
     */
    public List<PlanStep> routeDepositToTarget(
        List<DrillPacker.Placed> drills,
        Block drillBlock,
        Item item,
        int targetX,
        int targetY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        String targetLabel
    ) {
        return routeDepositToTarget(
            drills, drillBlock, item, targetX, targetY, targetSize, team, occupied, targetLabel, true
        );
    }

    public List<PlanStep> routeDepositToTarget(
        List<DrillPacker.Placed> drills,
        Block drillBlock,
        Item item,
        int targetX,
        int targetY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        String targetLabel,
        boolean allowLiveMerge
    ) {
        List<PlanStep> steps = new ArrayList<>();
        if (drills == null || drills.isEmpty() || drillBlock == null || item == null || team == null) return steps;

        List<DrillPacker.Placed> ordered = new ArrayList<>(drills);
        ordered.sort(Comparator.comparingDouble(p -> Math.hypot(p.x() - targetX, p.y() - targetY)));

        String baseLabel = targetLabel != null ? targetLabel : ("Вывод " + item.localizedName);
        Branch activeBranch = null;

        boolean uniformSize = true;
        int firstSize = ordered.get(0).spec().size;
        for (DrillPacker.Placed p : ordered) {
            if (p.spec().size != firstSize) { uniformSize = false; break; }
        }

        // 1. Try laying a straight collector duct bus along the back side of the drill row
        if (uniformSize && ordered.size() >= 2) {
            float totalRate = 0f;
            for (DrillPacker.Placed p : ordered) {
                totalRate += effectivePlacedRate(p, drillBlock, item);
            }
            if (totalRate <= DEPOSIT_MERGE_LIMIT) {
                List<DrillPacker.Placed> busConnected = new ArrayList<>();
                List<PlanStep> busSteps = tryBuildCollectorBus(
                    ordered, drillBlock, item, targetX, targetY, targetSize, team, occupied, baseLabel, busConnected, allowLiveMerge);
                if (!busSteps.isEmpty() && busConnected.size() >= 2) {
                    float busRate = 0f;
                    for (DrillPacker.Placed p : busConnected) busRate += effectivePlacedRate(p, drillBlock, item);
                    activeBranch = new Branch(item, targetX, targetY, busRate, busRate, 0f);
                    recordDuctTiles(activeBranch, busSteps);
                    branches.add(activeBranch);
                    steps.addAll(busSteps);
                    ordered.removeAll(busConnected);
                    if (ordered.isEmpty()) return steps;
                }
            }
        }
        for (DrillPacker.Placed p : ordered) {
            Block pBlock = (p.spec().block instanceof Block b) ? b : drillBlock;
            int pSize = pBlock.size;
            float rate = effectivePlacedRate(p, drillBlock, item);

            if (activeBranch != null && (activeBranch.loadPerSec + rate) <= DEPOSIT_MERGE_LIMIT) {
                List<PlanStep> feeder = routeIntoBranch(p.x(), p.y(), pSize, item, activeBranch, team, occupied);
                if (!feeder.isEmpty()) {
                    activeBranch.loadPerSec += rate;
                    activeBranch.supplyPerSec += rate;
                    recordDuctTiles(activeBranch, feeder);
                    steps.addAll(feeder);
                    continue;
                }
            }

            Branch existingSameTarget = findNearestBranchForTarget(p.x(), p.y(), item, targetX, targetY, rate);
            if (existingSameTarget != null) {
                List<PlanStep> feeder = routeIntoBranch(p.x(), p.y(), pSize, item, existingSameTarget, team, occupied);
                if (!feeder.isEmpty()) {
                    existingSameTarget.loadPerSec += rate;
                    existingSameTarget.supplyPerSec += rate;
                    recordDuctTiles(existingSameTarget, feeder);
                    activeBranch = existingSameTarget;
                    steps.addAll(feeder);
                    continue;
                }
            }

            // First try connecting into an already-existing allied duct of the same item on the map
            double distToTarget = Math.hypot(p.x() - targetX, p.y() - targetY);
            Building liveDuct = allowLiveMerge
                ? findNearestMatchingDuct(p.x(), p.y(), item, team, Math.min(40.0, distToTarget * 0.95))
                : null;
            float liveLoad = (liveDuct != null
                && liveDuct.block == Blocks.duct
                && FogHelper.isDiscovered(team, liveDuct.tileX(), liveDuct.tileY()))
                ? estimateLiveDuctLoad(liveDuct, item, team)
                : Float.MAX_VALUE;
            if (liveLoad + rate <= DEPOSIT_MERGE_LIMIT) {
                int lRot = liveDuct.rotation & 3;
                Set<Long> mergeOcc = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
                mergeOcc.add(GridPathfinder.pack(
                    liveDuct.tileX() + Geometry.d4x(lRot),
                    liveDuct.tileY() + Geometry.d4y(lRot)
                ));
                List<PlanStep> mergeLive = GridPathfinder.routeRectToRect(
                    p.x(), p.y(), pSize,
                    liveDuct.tileX(), liveDuct.tileY(), 1,
                    Blocks.duct, Blocks.ductBridge, team, mergeOcc,
                    "Подключение к линии " + item.localizedName, item, plannedItemByTile
                );
                if (!mergeLive.isEmpty() && occupied != null) {
                    for (PlanStep ms : mergeLive) occupied.add(GridPathfinder.pack(ms.x(), ms.y()));
                }
                if (!mergeLive.isEmpty()) {
                    activeBranch = new Branch(item, targetX, targetY, liveLoad + rate, liveLoad + rate, liveLoad);
                    recordDuctTiles(activeBranch, mergeLive);
                    branches.add(activeBranch);
                    steps.addAll(mergeLive);
                    continue;
                }
            }

            String label = targetLabel != null ? targetLabel : ("Вывод " + item.localizedName);
            List<PlanStep> trunk = GridPathfinder.routeRectToRect(
                p.x(), p.y(), pSize,
                targetX, targetY, targetSize,
                Blocks.duct, Blocks.ductBridge, team, occupied, label, item, plannedItemByTile
            );
            // Never drop the expectedItem filter on fallback routes to guarantee item purity.
            float fallbackLiveLoad = 0f;
            if (trunk.isEmpty() && allowLiveMerge) {
                Building fallbackDuct = findNearestMatchingDuct(p.x(), p.y(), item, team, 140.0);
                if (fallbackDuct != null && fallbackDuct.block == Blocks.duct) {
                    float fl = estimateLiveDuctLoad(fallbackDuct, item, team);
                    if (fl + rate <= DEPOSIT_MERGE_LIMIT) {
                        int lRot = fallbackDuct.rotation & 3;
                        Set<Long> mergeOcc = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
                        mergeOcc.add(GridPathfinder.pack(
                            fallbackDuct.tileX() + Geometry.d4x(lRot),
                            fallbackDuct.tileY() + Geometry.d4y(lRot)
                        ));
                        trunk = GridPathfinder.routeRectToRect(
                            p.x(), p.y(), pSize,
                            fallbackDuct.tileX(), fallbackDuct.tileY(), 1,
                            Blocks.duct, Blocks.ductBridge, team, mergeOcc,
                            "Резервное подключение к линии " + item.localizedName, item, plannedItemByTile
                        );
                        if (!trunk.isEmpty()) {
                            if (occupied != null) {
                                for (PlanStep ts : trunk) occupied.add(GridPathfinder.pack(ts.x(), ts.y()));
                            }
                            fallbackLiveLoad = fl;
                        }
                    }
                }
            }
            if (!trunk.isEmpty()) {
                activeBranch = new Branch(item, targetX, targetY, fallbackLiveLoad + rate, fallbackLiveLoad + rate, fallbackLiveLoad);
                recordDuctTiles(activeBranch, trunk);
                branches.add(activeBranch);
                steps.addAll(trunk);
            }
        }

        return steps;
    }

    /**
     * Smartly branches an existing or planned item line (e.g. graphite duct) into a consumer (e.g. silicon furnace),
     * inserting a DuctRouter when available so the main line is not starved.
     */
    /** Registers an externally routed duct line so subsequent consumers can branch off it via DuctRouter. */
    public void recordPlannedRoute(Item item, List<PlanStep> routeSteps) {
        recordPlannedRoute(item, routeSteps, 0f, 0f);
    }

    /** Registers an externally routed duct line with explicit source supply and already-reserved consumer demand. */
    public void recordPlannedRoute(Item item, List<PlanStep> routeSteps, float supplyPerSec, float reservedPerSec) {
        if (item == null || routeSteps == null || routeSteps.isEmpty()) return;
        float initialLoad = Math.max(supplyPerSec, reservedPerSec);
        Branch branch = new Branch(item, 0, 0, initialLoad, Math.max(0f, supplyPerSec), Math.max(0f, reservedPerSec));
        for (PlanStep st : routeSteps) {
            if (st != null && Blocks.duct.name.equals(st.blockName())) {
                branch.ductTiles.add(new int[]{st.x(), st.y(), st.rotation() & 3});
                plannedItemByTile.put(GridPathfinder.pack(st.x(), st.y()), item);
            }
        }
        if (!branch.ductTiles.isEmpty()) {
            branches.add(branch);
        }
    }

    public List<PlanStep> tapExistingItemLine(
        Item item,
        int targetX,
        int targetY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        List<PlanStep> plannedSteps,
        String labelPrefix
    ) {
        return tapExistingItemLine(item, targetX, targetY, targetSize, team, occupied, plannedSteps, labelPrefix, 1.5f);
    }

    public List<PlanStep> tapExistingItemLine(
        Item item,
        int targetX,
        int targetY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        List<PlanStep> plannedSteps,
        String labelPrefix,
        float minDonorRate
    ) {
        if (item == null || team == null || Vars.world == null) return List.of();
        // Never create a dead T-junction without a DuctRouter: if router isn't unlocked, let caller build a dedicated line.
        if (!Blocks.ductRouter.unlockedNow() || !Blocks.ductRouter.environmentBuildable()) return List.of();

        // 1. Prefer tapping an already-planned branch of the same item in this plan (try closest candidates)
        record BranchTap(Branch branch, int[] tile, double dist) {}
        List<BranchTap> branchCands = new ArrayList<>();
        for (Branch b : branches) {
            if (b.item != item || b.ductTiles.size() < 3) continue;
            if (!canTapPlannedBranch(b.supplyPerSec, b.reservedPerSec, minDonorRate)) continue;
            for (int idx = 1; idx < b.ductTiles.size() - 1; idx++) {
                int[] prev = b.ductTiles.get(idx - 1);
                int[] dt = b.ductTiles.get(idx);
                int rRot = dt.length >= 3 ? (dt[2] & 3) : 0;
                int pRot = prev.length >= 3 ? (prev[2] & 3) : -1;
                if (pRot != rRot) continue;
                if (prev[0] + Geometry.d4(rRot).x != dt[0] || prev[1] + Geometry.d4(rRot).y != dt[1]) continue;
                if (!canPlaceRouterSafely(dt[0], dt[1], rRot, item, team, plannedItemByTile)) continue;
                if (lateralRouterStarts(dt[0], dt[1], rRot, team, occupied).isEmpty()) continue;
                double d = Math.hypot(dt[0] - targetX, dt[1] - targetY);
                if (d >= 2.0) branchCands.add(new BranchTap(b, dt, d));
            }
        }
        branchCands.sort(java.util.Comparator.comparingDouble(BranchTap::dist));
        for (int i = 0; i < Math.min(8, branchCands.size()); i++) {
            BranchTap bt = branchCands.get(i);
            int rx = bt.tile()[0];
            int ry = bt.tile()[1];
            int rRot = bt.tile().length >= 3 ? (bt.tile()[2] & 3) : 0;
            List<int[]> starts = lateralRouterStarts(rx, ry, rRot, team, occupied);
            if (starts.isEmpty()) continue;
            Set<Long> branchOcc = new HashSet<>(occupied);
            branchOcc.add(GridPathfinder.pack(rx, ry));
            branchOcc.add(GridPathfinder.pack(rx + Geometry.d4(rRot).x, ry + Geometry.d4(rRot).y));
            branchOcc.add(GridPathfinder.pack(rx - Geometry.d4(rRot).x, ry - Geometry.d4(rRot).y));
            List<PlanStep> route = GridPathfinder.routeFromStarts(
                starts, targetX, targetY, targetSize,
                Blocks.duct, Blocks.ductBridge, team, branchOcc, labelPrefix, item, plannedItemByTile
            );
            if (!route.isEmpty()) {
                mindustry.world.Block jBlock = pickPriorityJunction(false, isPriorityConsumerLabel(labelPrefix));
                List<PlanStep> out = new ArrayList<>();
                out.add(new PlanStep(rx, ry, jBlock.name, rRot,
                    "Замена конвейера на " + jBlock.localizedName + " (" + item.localizedName + ") (" + rx + ", " + ry + ")",
                    ReplacePolicy.REPLACE_OWN_DUCT, Blocks.duct.name));
                occupied.add(GridPathfinder.pack(rx, ry));
                for (PlanStep rs : route) {
                    occupied.add(GridPathfinder.pack(rs.x(), rs.y()));
                }
                float prevRemaining = bt.branch().supplyPerSec > 0f
                    ? Math.max(0f, bt.branch().supplyPerSec - bt.branch().reservedPerSec)
                    : SHARE_LOAD_THRESHOLD;
                bt.branch().ductTiles.remove(bt.tile());
                bt.branch().reservedPerSec += minDonorRate;
                bt.branch().loadPerSec = Math.max(bt.branch().loadPerSec, bt.branch().reservedPerSec);
                plannedItemByTile.put(GridPathfinder.pack(rx, ry), item);
                float sideSupply = Math.min(prevRemaining, minDonorRate);
                recordPlannedRoute(item, route, sideSupply, minDonorRate);
                out.addAll(route);
                return out;
            }
        }

        // 2. Otherwise tap the best live allied duct or router carrying this item on the map (try up to 12 candidates)
        List<Building> donorCandidates = findCandidateDonorDucts(targetX, targetY, targetSize, item, team, 360.0, minDonorRate, occupied, plannedItemByTile);
        for (Building liveDuct : donorCandidates) {
            if (!FogHelper.isDiscovered(team, liveDuct.tileX(), liveDuct.tileY())) continue;
            int lx = liveDuct.tileX();
            int ly = liveDuct.tileY();
            int rRot = liveDuct.rotation & 3;
            boolean alreadyJunction = liveDuct.block == Blocks.ductRouter
                || liveDuct.block == Blocks.overflowDuct
                || liveDuct.block == Blocks.underflowDuct;
            boolean mixed = isMixedDuctLine(liveDuct, item, team);
            boolean flushToTarget = isTileAdjacentToRect(lx, ly, targetX, targetY, targetSize);

            // Mixed-item line (e.g., from PayloadUnloader / MassDriver):
            // Only safe if consumer is flush against UnderflowDuct/DuctRouter, or a Sorter filters the side branch.
            if (mixed && flushToTarget) {
                if (!alreadyJunction && !SafeBuild.isReplacementAllowed(
                    new PlanStep(lx, ly, Blocks.underflowDuct.name, rRot, "", ReplacePolicy.REPLACE_OWN_DUCT,
                        (liveDuct.block != null ? liveDuct.block.name : Blocks.duct.name)), team)) {
                    continue;
                }
                List<PlanStep> out = new ArrayList<>();
                if (!alreadyJunction) {
                    mindustry.world.Block jBlock = (Blocks.underflowDuct.unlockedNow() && Blocks.underflowDuct.environmentBuildable())
                        ? Blocks.underflowDuct : Blocks.ductRouter;
                    String origBlock = liveDuct.block != null ? liveDuct.block.name : Blocks.duct.name;
                    out.add(new PlanStep(lx, ly, jBlock.name, rRot,
                        "Смешанная линия: " + jBlock.localizedName + " вплотную к потребителю (" + item.localizedName + ") (" + lx + ", " + ly + ")",
                        ReplacePolicy.REPLACE_OWN_DUCT, origBlock));
                }
                float liveSurplus = estimateLiveDuctSurplus(liveDuct, item, team);
                if (liveSurplus + 1e-4f < minDonorRate) continue;
                if (occupied != null) occupied.add(GridPathfinder.pack(lx, ly));
                plannedItemByTile.put(GridPathfinder.pack(lx, ly), item);
                float realSupply = Math.min(SHARE_LOAD_THRESHOLD, liveSurplus);
                Branch flushBranch = new Branch(item, targetX, targetY, realSupply, realSupply, minDonorRate);
                flushBranch.ductTiles.add(new int[]{lx, ly, rRot});
                branches.add(flushBranch);
                return out;
            }

            if (mixed) {
                // Never branch a long side duct off a mixed line without placing a configured Sorter.
                continue;
            }

            List<int[]> starts = lateralRouterStarts(lx, ly, rRot, team, occupied);
            if (starts.isEmpty()) continue;
            if (!alreadyJunction && !SafeBuild.isReplacementAllowed(
                new PlanStep(lx, ly, Blocks.ductRouter.name, rRot, "", ReplacePolicy.REPLACE_OWN_DUCT,
                    (liveDuct.block != null ? liveDuct.block.name : Blocks.duct.name)), team)) {
                continue;
            }
            Set<Long> branchOcc = new HashSet<>(occupied);
            branchOcc.add(GridPathfinder.pack(lx, ly));
            branchOcc.add(GridPathfinder.pack(lx + Geometry.d4(rRot).x, ly + Geometry.d4(rRot).y));
            branchOcc.add(GridPathfinder.pack(lx - Geometry.d4(rRot).x, ly - Geometry.d4(rRot).y));
            List<PlanStep> route = GridPathfinder.routeFromStarts(
                starts, targetX, targetY, targetSize,
                Blocks.duct, Blocks.ductBridge, team, branchOcc, labelPrefix, item, plannedItemByTile
            );
            if (!route.isEmpty()) {
                List<PlanStep> out = new ArrayList<>();
                if (!alreadyJunction) {
                    mindustry.world.Block jBlock = pickPriorityJunction(false, isPriorityConsumerLabel(labelPrefix));
                    String origBlock = liveDuct.block != null ? liveDuct.block.name : Blocks.duct.name;
                    out.add(new PlanStep(lx, ly, jBlock.name, rRot,
                        "Замена конвейера на " + jBlock.localizedName + " (" + item.localizedName + ") (" + lx + ", " + ly + ")",
                        ReplacePolicy.REPLACE_OWN_DUCT, origBlock));
                }
                occupied.add(GridPathfinder.pack(lx, ly));
                for (PlanStep rs : route) {
                    occupied.add(GridPathfinder.pack(rs.x(), rs.y()));
                }
                plannedItemByTile.put(GridPathfinder.pack(lx, ly), item);
                float liveSurplus = estimateLiveDuctSurplus(liveDuct, item, team);
                float realSupply = Math.min(SHARE_LOAD_THRESHOLD, liveSurplus);
                recordPlannedRoute(item, route, realSupply, minDonorRate);
                out.addAll(route);
                return out;
            }
        }

        return List.of();
    }

    /**
     * Routes ore from a single drill at (drillX, drillY, drillSize) to either a shareable duct
     * or directly to the core, respecting the 15 items/sec duct limit.
     */
    public List<PlanStep> routeDrillOutput(
        int drillX,
        int drillY,
        int drillSize,
        Block drillBlock,
        int oreCoverage,
        Item item,
        CoreBuild core,
        Team team,
        Set<Long> occupied,
        List<PlanStep> allStepsSoFar
    ) {
        if (core == null || team == null || item == null) return List.of();
        float rate = estimateDrillRate(drillBlock, oreCoverage, item);
        double distToCore = Math.hypot(drillX - core.tileX(), drillY - core.tileY());

        // 1. Try sharing a planned branch with the same item (Duct merges directly without requiring DuctRouter)
        Branch bestBranch = findNearestBranchForTarget(drillX, drillY, item, core.tileX(), core.tileY(), rate);
        if (bestBranch != null) {
            List<PlanStep> mergeRoute = routeIntoBranch(drillX, drillY, drillSize, item, bestBranch, team, occupied);
            if (!mergeRoute.isEmpty()) {
                bestBranch.loadPerSec += rate;
                bestBranch.supplyPerSec += rate;
                recordDuctTiles(bestBranch, mergeRoute);
                return mergeRoute;
            }
        }

        // 2. Also check existing allied Duct tiles on the map carrying the same item
        boolean crowdedCore = isCorePerimeterCrowded(core);
        double maxMergeDist = crowdedCore ? Math.min(36.0, distToCore * 0.95) : Math.min(28.0, distToCore * 0.85);
        if (rate <= SHARE_LOAD_THRESHOLD * 0.72f) {
            Building existingDuct = findNearestMatchingDuct(drillX, drillY, item, team, maxMergeDist);
            float liveLoad = (existingDuct != null
                && FogHelper.isDiscovered(team, existingDuct.tileX(), existingDuct.tileY())
                && !occupied.contains(GridPathfinder.pack(existingDuct.tileX(), existingDuct.tileY())))
                ? estimateLiveDuctLoad(existingDuct, item, team)
                : Float.MAX_VALUE;
            if (liveLoad + rate <= DEPOSIT_MERGE_LIMIT) {
                List<PlanStep> mergeRoute = routeToTile(
                    drillX, drillY, drillSize, existingDuct.tileX(), existingDuct.tileY(),
                    team, occupied, "Врезка " + item.localizedName, item);
                if (!mergeRoute.isEmpty()) {
                    Branch tracked = new Branch(item, core.tileX(), core.tileY(), liveLoad + rate, liveLoad + rate, liveLoad);
                    recordDuctTiles(tracked, mergeRoute);
                    branches.add(tracked);
                    return mergeRoute;
                }
            }
        }

        // 3. Otherwise route a fresh dedicated branch to the core
        List<PlanStep> direct = GridPathfinder.routeRectToRect(
            drillX, drillY, drillSize,
            core.tileX(), core.tileY(), core.block.size,
            Blocks.duct, Blocks.ductBridge, team, occupied,
            "Вывод " + item.localizedName,
            item, plannedItemByTile
        );
        // Never drop the expectedItem filter on fallback routes to guarantee item purity.
        if (!direct.isEmpty()) {
            Branch branch = new Branch(item, core.tileX(), core.tileY(), rate);
            recordDuctTiles(branch, direct);
            branches.add(branch);
            return direct;
        }

        // 4. Fallback: try merging into any matching allied duct within range
        Building fallbackDuct = findNearestMatchingDuct(drillX, drillY, item, team, Math.max(32.0, distToCore));
        float fallbackLiveLoad = (fallbackDuct != null
            && FogHelper.isDiscovered(team, fallbackDuct.tileX(), fallbackDuct.tileY())
            && !occupied.contains(GridPathfinder.pack(fallbackDuct.tileX(), fallbackDuct.tileY())))
            ? estimateLiveDuctLoad(fallbackDuct, item, team)
            : Float.MAX_VALUE;
        if (fallbackLiveLoad + rate <= DEPOSIT_MERGE_LIMIT) {
            List<PlanStep> mergeRoute = routeToTile(
                drillX, drillY, drillSize, fallbackDuct.tileX(), fallbackDuct.tileY(),
                team, occupied, "Врезка " + item.localizedName, item);
            if (!mergeRoute.isEmpty()) {
                Branch tracked = new Branch(item, core.tileX(), core.tileY(), fallbackLiveLoad + rate, fallbackLiveLoad + rate, fallbackLiveLoad);
                recordDuctTiles(tracked, mergeRoute);
                branches.add(tracked);
                return mergeRoute;
            }
        }
        return List.of();
    }

    private Branch findNearestBranchForTarget(int x, int y, Item item, int targetX, int targetY, float additionalRate) {
        Branch best = null;
        double bestDist = Math.max(28.0, Math.hypot(x - targetX, y - targetY) * 0.95);
        for (Branch b : branches) {
            if (b.item != item || b.targetX != targetX || b.targetY != targetY) continue;
            if (b.ductTiles.size() < 2) continue;
            if ((b.loadPerSec + additionalRate) > DEPOSIT_MERGE_LIMIT) continue;
            for (int[] dt : b.ductTiles) {
                double d = Math.hypot(dt[0] - x, dt[1] - y);
                if (d >= 1.5 && d < bestDist) {
                    bestDist = d;
                    best = b;
                }
            }
        }
        return best;
    }

    private List<PlanStep> routeIntoBranch(
        int drillX, int drillY, int drillSize, Item item, Branch branch, Team team, Set<Long> occupied
    ) {
        List<int[]> sortedTiles = new ArrayList<>(branch.ductTiles);
        sortedTiles.sort(Comparator.comparingDouble(dt -> Math.hypot(dt[0] - drillX, dt[1] - drillY)));
        int tried = 0;
        int maxAttempts = Math.min(16, sortedTiles.size());
        for (int[] dt : sortedTiles) {
            if (tried >= maxAttempts) break;
            if (!hasFreeMergeSide(dt[0], dt[1], dt.length >= 3 ? dt[2] : -1, team, occupied)) continue;
            tried++;
            List<PlanStep> r = routeToTile(
                drillX, drillY, drillSize, dt[0], dt[1], team, occupied,
                "Врезка " + item.localizedName, item);
            if (!r.isEmpty()) return r;
        }
        return List.of();
    }

    private static boolean hasFreeMergeSide(int tx, int ty, int tRot, Team team, Set<Long> occupied) {
        if (Vars.world == null) return true;
        for (int d = 0; d < 4; d++) {
            // Do not attempt a head-on merge into the duct's output face
            if (tRot >= 0 && d == (tRot & 3)) continue;
            int nx = tx + Geometry.d4x(d);
            int ny = ty + Geometry.d4y(d);
            if (nx < 0 || ny < 0 || nx >= Vars.world.width() || ny >= Vars.world.height()) continue;
            if (!FogHelper.isDiscovered(team, nx, ny)) continue;
            if (occupied != null && occupied.contains(GridPathfinder.pack(nx, ny))) continue;
            if (SafeBuild.canPlace(Blocks.duct, team, nx, ny, (d + 2) & 3, occupied)) return true;
        }
        return false;
    }

    private List<PlanStep> routeToTile(
        int drillX, int drillY, int drillSize,
        int targetX, int targetY, Team team, Set<Long> occupied, String label, Item item
    ) {
        return GridPathfinder.routeRectToRect(
            drillX, drillY, drillSize,
            targetX, targetY, 1,
            Blocks.duct, Blocks.ductBridge, team, occupied, label, item, plannedItemByTile
        );
    }

    private void recordDuctTiles(Branch branch, List<PlanStep> steps) {
        for (PlanStep st : steps) {
            if (Blocks.duct.name.equals(st.blockName())) {
                branch.ductTiles.add(new int[]{st.x(), st.y(), st.rotation()});
                plannedItemByTile.put(GridPathfinder.pack(st.x(), st.y()), branch.item);
            } else if (Blocks.ductBridge.name.equals(st.blockName())) {
                plannedItemByTile.put(GridPathfinder.pack(st.x(), st.y()), branch.item);
            }
        }
    }

    private static List<int[]> lateralRouterStarts(int rx, int ry, int rRot, Team team, Set<Long> occupied) {
        List<int[]> starts = new ArrayList<>(2);
        if (Vars.world == null) return starts;
        for (int side : new int[]{(rRot + 1) & 3, (rRot + 3) & 3}) {
            int lx = rx + Geometry.d4(side).x;
            int ly = ry + Geometry.d4(side).y;
            if (lx < 0 || ly < 0 || lx >= Vars.world.width() || ly >= Vars.world.height()) continue;
            if (!FogHelper.isDiscovered(team, lx, ly)) continue;
            if (occupied.contains(GridPathfinder.pack(lx, ly))) continue;
            if (!SafeBuild.canPlace(Blocks.duct, team, lx, ly, side, occupied)) continue;
            starts.add(new int[]{lx, ly, side});
        }
        return starts;
    }

    private static boolean isDuctFamily(Block b) {
        return b == Blocks.duct || b == Blocks.armoredDuct || b == Blocks.ductRouter
            || b == Blocks.overflowDuct || b == Blocks.underflowDuct || b == Blocks.ductBridge;
    }

    public static boolean drillProducesItem(Building drill, Item item) {
        if (drill == null || drill.tile == null || item == null) return false;
        if (drill.block instanceof mindustry.world.blocks.production.BeamDrill bd && Vars.world != null) {
            int rot = drill.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = bd.sizeOffset;
            for (int i = 0; i < bd.size; i++) {
                int ox = dx == 0 ? drill.tileX() + off + i : (dx > 0 ? drill.tileX() + off + bd.size - 1 : drill.tileX() + off);
                int oy = dy == 0 ? drill.tileY() + off + i : (dy > 0 ? drill.tileY() + off + bd.size - 1 : drill.tileY() + off);
                for (int dist = 1; dist <= bd.range; dist++) {
                    Tile t = Vars.world.tile(ox + dx * dist, oy + dy * dist);
                    if (t == null) break;
                    if (t.solid()) {
                        if (t.wallDrop() == item) return true;
                        break;
                    }
                }
            }
        } else if (drill.block instanceof mindustry.world.blocks.production.Drill dr && Vars.world != null) {
            int off = -(dr.size - 1) / 2;
            for (int dx = 0; dx < dr.size; dx++) {
                for (int dy = 0; dy < dr.size; dy++) {
                    Tile t = Vars.world.tile(drill.tileX() + off + dx, drill.tileY() + off + dy);
                    if (t != null && t.drop() == item) return true;
                }
            }
        } else if (drill.block instanceof mindustry.world.blocks.production.WallCrafter wc && Vars.world != null && wc.output == item) {
            int rot = drill.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = wc.sizeOffset;
            for (int i = 0; i < wc.size; i++) {
                int wx = dx == 0 ? drill.tileX() + off + i : (dx > 0 ? drill.tileX() + off + wc.size : drill.tileX() + off - 1);
                int wy = dy == 0 ? drill.tileY() + off + i : (dy > 0 ? drill.tileY() + off + wc.size : drill.tileY() + off - 1);
                Tile t = Vars.world.tile(wx, wy);
                if (t != null && t.solid() && t.wallDrop() == item) return true;
            }
        }
        return false;
    }

    private static boolean ductCarriesItem(Building duct, Item item) {
        if (duct.items != null && duct.items.get(item) > 0) return true;
        for (int dir = 0; dir < 4; dir++) {
            Building adj = duct.nearby(dir);
            if (adj == null || adj.team != duct.team || adj.block == null) continue;
            if (adj.block instanceof mindustry.world.blocks.storage.CoreBlock) continue;
            if (adj.block == Blocks.unloader) {
                Object cfg = adj.config();
                if (cfg == item || (cfg == null && adj.items != null && adj.items.get(item) > 0)) return true;
            }
            if (adj.block instanceof mindustry.world.blocks.payloads.PayloadUnloader
                || adj.block instanceof mindustry.world.blocks.distribution.MassDriver) {
                if (adj.items != null && adj.items.get(item) > 0) return true;
            }
            if (adj.block instanceof mindustry.world.blocks.production.GenericCrafter gc) {
                if (gc.outputItem != null && gc.outputItem.item == item) return true;
                if (gc.outputItems != null) {
                    for (mindustry.type.ItemStack st : gc.outputItems) {
                        if (st != null && st.item == item) return true;
                    }
                }
            }
            if (drillProducesItem(adj, item)) return true;
            if (adj.items != null && adj.items.get(item) > 0
                && (isDuctFamily(adj.block) || adj.block == Blocks.ductBridge
                    || adj.block instanceof mindustry.world.blocks.production.Drill
                    || adj.block instanceof mindustry.world.blocks.production.BeamDrill
                    || adj.block instanceof mindustry.world.blocks.production.WallCrafter)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStraightLiveDuct(Building b) {
        if (b == null) return false;
        int rRot = b.rotation & 3;
        Building back = b.nearby((rRot + 2) & 3);
        if (back == null || back.team != b.team) return false;
        boolean backLinearAligned = (back.block != Blocks.duct && back.block != Blocks.armoredDuct && back.block != Blocks.ductBridge)
            || (back.rotation & 3) == rRot;
        boolean validBack = (isDuctFamily(back.block) && backLinearAligned)
            || back.block == Blocks.ductBridge
            || back.block == Blocks.unloader
            || back.block instanceof mindustry.world.blocks.payloads.PayloadUnloader
            || back.block instanceof mindustry.world.blocks.distribution.MassDriver
            || back.block instanceof mindustry.world.blocks.production.GenericCrafter
            || back.block instanceof mindustry.world.blocks.production.Drill
            || back.block instanceof mindustry.world.blocks.production.BeamDrill
            || back.block instanceof mindustry.world.blocks.production.WallCrafter;
        if (!validBack) return false;
        Building front = b.nearby(rRot);
        if (front == null || front.team != b.team) return false;
        return front.block != Blocks.duct || (front.rotation & 3) != ((rRot + 2) & 3);
    }

    private static boolean canPlaceRouterSafely(
        int rx, int ry, int rRot, Item item, Team team, Map<Long, Item> plannedItemByTile
    ) {
        if (Vars.world == null) return false;
        // Front output: must not dump into another router/sorter or foreign-item duct
        int fx = rx + Geometry.d4(rRot).x;
        int fy = ry + Geometry.d4(rRot).y;
        if (plannedItemByTile != null) {
            Item plannedF = plannedItemByTile.get(GridPathfinder.pack(fx, fy));
            if (plannedF != null && plannedF != item) return false;
        }
        Tile fAdj = Vars.world.tile(fx, fy);
        if (fAdj != null && fAdj.build != null && fAdj.build.team == team) {
            Block fb = fAdj.build.block;
            if (fb == Blocks.ductRouter || fb == Blocks.underflowDuct || fb == Blocks.overflowDuct) return false;
            if (fb instanceof mindustry.world.blocks.distribution.Duct
                && fAdj.build.items != null && fAdj.build.items.total() > 0
                && fAdj.build.items.first() != item) return false;
        }
        // Lateral outputs: at least one side is empty, and neither side may touch an existing building or planned tile
        int freeSides = 0;
        for (int sideDir : new int[]{(rRot + 1) & 3, (rRot + 3) & 3}) {
            int ax = rx + Geometry.d4(sideDir).x;
            int ay = ry + Geometry.d4(sideDir).y;
            if (plannedItemByTile != null && plannedItemByTile.containsKey(GridPathfinder.pack(ax, ay))) {
                return false;
            }
            Tile adj = Vars.world.tile(ax, ay);
            if (adj != null && adj.build != null) {
                return false;
            }
            if (adj != null && !adj.solid()) freeSides++;
        }
        return freeSides > 0;
    }

    private static List<Building> findCandidateDonorDucts(
        int x, int y, int targetSize, Item item, Team team, double maxDist, float minDesiredLoad,
        Set<Long> occupied, Map<Long, Item> plannedItemByTile
    ) {
        if (Vars.world == null || team == null || team.data() == null) return List.of();
        Set<Building> liveLine = collectLiveDuctsCarryingItem(item, team);
        record ScoredDonor(Building building, double score) {}
        List<ScoredDonor> cands = new ArrayList<>();
        for (Building b : liveLine) {
            if (b == null || b.dead) continue;
            boolean isJunction = b.block == Blocks.ductRouter || b.block == Blocks.overflowDuct || b.block == Blocks.underflowDuct;
            if (b.block != Blocks.duct && !isJunction) continue;
            if (occupied.contains(GridPathfinder.pack(b.tileX(), b.tileY()))) continue;
            if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
            int rRot = b.rotation & 3;
            boolean mixed = isMixedDuctLine(b, item, team);
            boolean flush = isTileAdjacentToRect(b.tileX(), b.tileY(), x, y, targetSize);
            if (!isJunction) {
                if (!isStraightLiveDuct(b)) continue;
                if (!(mixed && flush) && !canPlaceRouterSafely(b.tileX(), b.tileY(), rRot, item, team, plannedItemByTile)) continue;
            }
            if (!(mixed && flush) && lateralRouterStarts(b.tileX(), b.tileY(), rRot, team, occupied).isEmpty()) continue;
            double d = Math.hypot(b.tileX() - x, b.tileY() - y);
            if (d < 1.0 || d >= maxDist) continue;
            DuctNetworkStats stats = analyzeLiveDuctNetwork(b, item, team);
            if (stats.truncated()) continue;
            float load = stats.producedRate();
            float surplus = Math.max(0f, stats.producedRate() - stats.consumedRate());
            // Hard-reject mixed lines unless flush with consumer, and reject lines without spare capacity or surplus
            if (mixed && !flush) continue;
            if (!canShareBranch(load, minDesiredLoad)) continue;
            if (surplus + 1e-4f < minDesiredLoad) continue;
            double mixedPenalty = mixed ? -15.0 : 0.0;
            double score = scoreDonorLine(d, load, minDesiredLoad) - (isJunction ? 12.0 : 0.0) + mixedPenalty;
            cands.add(new ScoredDonor(b, score));
        }
        cands.sort(java.util.Comparator.comparingDouble(ScoredDonor::score));
        List<Building> out = new ArrayList<>(Math.min(12, cands.size()));
        for (int i = 0; i < Math.min(12, cands.size()); i++) {
            out.add(cands.get(i).building());
        }
        return out;
    }

    public static boolean isMixedDuctLine(Building duct, Item expectedItem, Team team) {
        if (duct == null || expectedItem == null || team == null) return false;
        Set<Building> visited = new HashSet<>();
        java.util.ArrayDeque<Building> q = new java.util.ArrayDeque<>();
        visited.add(duct);
        q.add(duct);
        int steps = 0;
        while (!q.isEmpty() && steps++ < 512) {
            Building cur = q.poll();
            if (cur.items != null && cur.items.total() > cur.items.get(expectedItem)) {
                return true;
            }
            for (int dir = 0; dir < 4; dir++) {
                Building adj = cur.nearby(dir);
                if (adj == null || adj.team != team || adj.block == null) continue;
                if ((adj.block instanceof mindustry.world.blocks.payloads.PayloadUnloader
                    || adj.block instanceof mindustry.world.blocks.distribution.MassDriver
                    || ((adj.block == Blocks.unloader || adj.block == Blocks.ductUnloader) && adj.config() == null))
                    && (cur.block != Blocks.duct && cur.block != Blocks.armoredDuct || dir != (cur.rotation & 3))) {
                    // Unfiltered mixed source adjacent on an input side can inject foreign items.
                    return true;
                }
                if (!isDuctFamily(adj.block)) continue;
                boolean adjFeedsCur = (adj.block == Blocks.ductRouter || adj.block == Blocks.overflowDuct || adj.block == Blocks.underflowDuct)
                    ? dir != ((adj.rotation + 2) & 3)
                    : (adj.rotation & 3) == ((dir + 2) & 3);
                boolean curFeedsAdj = (cur.block == Blocks.ductRouter || cur.block == Blocks.overflowDuct || cur.block == Blocks.underflowDuct)
                    ? dir != ((cur.rotation + 2) & 3)
                    : (cur.rotation & 3) == dir;
                if ((adjFeedsCur || curFeedsAdj) && visited.add(adj)) {
                    q.add(adj);
                }
            }
            if (cur instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild db) {
                Building link = db.findLink();
                if (link != null && link.team == team && isDuctFamily(link.block) && visited.add(link)) {
                    q.add(link);
                }
            }
        }
        return false;
    }

    public static boolean hasNearbyMixedLine(int x, int y, Item item, Team team, double maxDist) {
        if (team == null || team.data() == null || item == null) return false;
        for (Building b : collectLiveDuctsCarryingItem(item, team)) {
            if (b != null && !b.dead && Math.hypot(b.tileX() - x, b.tileY() - y) <= maxDist
                && isMixedDuctLine(b, item, team)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isTileAdjacentToRect(int tx, int ty, int rectCenterX, int rectCenterY, int rectSize) {
        int off = -(rectSize - 1) / 2;
        int minX = rectCenterX + off;
        int minY = rectCenterY + off;
        int maxX = minX + rectSize - 1;
        int maxY = minY + rectSize - 1;
        boolean horizTouch = (tx == minX - 1 || tx == maxX + 1) && ty >= minY && ty <= maxY;
        boolean vertTouch = (ty == minY - 1 || ty == maxY + 1) && tx >= minX && tx <= maxX;
        return horizTouch || vertTouch;
    }

    /** Reserves payload exit tiles in front of Constructor, PayloadLoader, PayloadUnloader, UnitFactory, Reconstructor, and UnitAssembler. */
    public static void reservePayloadOutputPorts(Team team, Set<Long> occupied) {
        if (team == null || team.data() == null || team.data().buildings == null || occupied == null) return;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (b.block instanceof mindustry.world.blocks.units.UnitAssembler ua) {
                int rot = b.rotation & 3;
                int dx = Geometry.d4x(rot);
                int dy = Geometry.d4y(rot);
                int perpX = -dy;
                int perpY = dx;
                int half = ua.size / 2;
                int halfW = ua.areaSize / 2;
                for (int step = half + 1; step <= half + ua.areaSize; step++) {
                    for (int lat = -halfW; lat <= halfW; lat++) {
                        occupied.add(GridPathfinder.pack(
                            b.tileX() + dx * step + perpX * lat,
                            b.tileY() + dy * step + perpY * lat
                        ));
                    }
                }
                continue;
            }
            if (!(b.block instanceof mindustry.world.blocks.payloads.Constructor
                || b.block instanceof mindustry.world.blocks.payloads.PayloadLoader
                || b.block instanceof mindustry.world.blocks.payloads.PayloadUnloader
                || b.block instanceof mindustry.world.blocks.units.UnitFactory
                || b.block instanceof mindustry.world.blocks.units.Reconstructor)) {
                continue;
            }
            int rot = b.rotation & 3;
            int size = b.block.size;
            int off = -(size - 1) / 2;
            int dx = Geometry.d4x(rot);
            int dy = Geometry.d4y(rot);
            for (int i = 0; i < size; i++) {
                int fx = b.tileX() + (dx == 0 ? off + i : (dx > 0 ? off + size : off - 1));
                int fy = b.tileY() + (dy == 0 ? off + i : (dy > 0 ? off + size : off - 1));
                occupied.add(GridPathfinder.pack(fx, fy));
            }
        }
    }

    /** Lower score is better: strongly prefers lines whose estimated flow meets requiredPerSec. */
    public static double scoreDonorLine(double dist, float flowPerSec, float requiredPerSec) {
        double deficitPenalty = flowPerSec < requiredPerSec ? 80.0 + (requiredPerSec - flowPerSec) * 15.0 : 0.0;
        return dist + deficitPenalty - Math.min(flowPerSec, 15.0f) * 1.2;
    }

    private static Set<Building> collectLiveDuctsCarryingItem(Item item, Team team) {
        Set<Building> result = new HashSet<>();
        if (Vars.world == null || team == null || team.data() == null || item == null) return result;
        java.util.ArrayDeque<Building> queue = new java.util.ArrayDeque<>();
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || !isDuctFamily(b.block)) continue;
            if (ductCarriesItem(b, item)) {
                if (result.add(b)) queue.add(b);
            }
        }
        int steps = 0;
        while (!queue.isEmpty() && steps++ < 1200) {
            Building cur = queue.poll();
            for (int dir = 0; dir < 4; dir++) {
                boolean forwardFromCur;
                if (cur.block == Blocks.ductBridge) {
                    boolean hasLink = (cur instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild db) && db.findLink() != null;
                    forwardFromCur = !hasLink && dir == (cur.rotation & 3);
                } else if (cur.block == Blocks.duct || cur.block == Blocks.armoredDuct) {
                    forwardFromCur = dir == (cur.rotation & 3);
                } else {
                    forwardFromCur = dir != ((cur.rotation + 2) & 3);
                }
                if (forwardFromCur) {
                    Building next = cur.nearby(dir);
                    if (next != null && next.team == team && isDuctFamily(next.block) && !terminatesInConsumer(next)) {
                        if (result.add(next)) queue.add(next);
                    }
                }
                Building prev = cur.nearby(dir);
                if (prev != null && prev.team == team && isDuctFamily(prev.block)
                    && (prev.rotation & 3) == ((dir + 2) & 3) && !terminatesInConsumer(prev)) {
                    boolean prevLinkedAway = prev.block == Blocks.ductBridge
                        && (prev instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild pdb)
                        && pdb.findLink() != null;
                    if (!prevLinkedAway && result.add(prev)) queue.add(prev);
                }
            }
            if (cur instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild db) {
                Building link = db.findLink();
                if (link != null && link.team == team && isDuctFamily(link.block) && !terminatesInConsumer(link)) {
                    if (result.add(link)) queue.add(link);
                }
            }
        }
        return result;
    }

    private static Building findNearestMatchingDuct(int x, int y, Item item, Team team, double maxDist) {
        if (Vars.world == null || team == null || team.data() == null) return null;
        CoreBuild core = team.core();
        double srcToCore = core != null ? Math.hypot(x - core.tileX(), y - core.tileY()) : Double.MAX_VALUE;
        Set<Building> liveLine = collectLiveDuctsCarryingItem(item, team);
        Building best = null;
        double bestD = maxDist;
        for (Building b : liveLine) {
            if (b == null || b.dead || b.block != Blocks.duct) continue;
            double d = Math.hypot(b.tileX() - x, b.tileY() - y);
            if (d < 1.0 || d >= bestD) continue;
            if (core != null && d > 16.0 && Math.hypot(b.tileX() - core.tileX(), b.tileY() - core.tileY()) > srcToCore + 6.0) {
                continue;
            }
            if (terminatesInConsumer(b)) continue;
            if (isMixedDuctLine(b, item, team)) continue;
            bestD = d;
            best = b;
        }
        return best;
    }

    private static boolean terminatesInConsumer(Building duct) {
        Building cur = duct;
        for (int i = 0; i < 6 && cur != null; i++) {
            Building next = cur.nearby(cur.rotation & 3);
            if (next == null) return true;
            if (next.block instanceof mindustry.world.blocks.storage.CoreBlock) return false;
            if (next.block instanceof mindustry.world.blocks.production.GenericCrafter
                || next.block instanceof mindustry.world.blocks.defense.turrets.Turret
                || next.block instanceof mindustry.world.blocks.units.UnitFactory
                || next.block instanceof mindustry.world.blocks.units.Reconstructor
                || next.block instanceof mindustry.world.blocks.payloads.Constructor
                || next.block instanceof mindustry.world.blocks.payloads.PayloadLoader) {
                return true;
            }
            if (next.block != Blocks.duct) return false;
            cur = next;
        }
        return false;
    }

    private static boolean isCorePerimeterCrowded(CoreBuild core) {
        if (core == null || Vars.world == null) return false;
        List<int[]> perim = GridPathfinder.perimeterTiles(core);
        if (perim.isEmpty()) return false;
        int occupiedCount = 0;
        for (int[] p : perim) {
            Tile t = Vars.world.tile(p[0], p[1]);
            if (t == null || t.solid() || t.build != null) {
                occupiedCount++;
            }
        }
        return (occupiedCount / (double)perim.size()) >= 0.75;
    }

    /**
     * Lays a straight collector duct bus along the target-facing side of a drill row
     * and connects its endpoint to (targetX, targetY) with a single A* trunk.
     */
    private static int scoreBusSideOrePenalty(boolean horizontal, int fixedCoord, int minX, int maxX, int minY, int maxY) {
        if (Vars.world == null) return 0;
        int pen = 0;
        if (horizontal) {
            for (int x = minX; x <= maxX; x++) {
                Tile t = Vars.world.tile(x, fixedCoord);
                if (t != null && t.drop() != null) pen += 3;
                for (int d = 0; d < 4; d++) {
                    Tile adj = Vars.world.tile(x + Geometry.d4(d).x, fixedCoord + Geometry.d4(d).y);
                    if (adj != null && adj.solid() && adj.build == null && adj.wallDrop() != null) {
                        pen += 2;
                        break;
                    }
                }
            }
        } else {
            for (int y = minY; y <= maxY; y++) {
                Tile t = Vars.world.tile(fixedCoord, y);
                if (t != null && t.drop() != null) pen += 3;
                for (int d = 0; d < 4; d++) {
                    Tile adj = Vars.world.tile(fixedCoord + Geometry.d4(d).x, y + Geometry.d4(d).y);
                    if (adj != null && adj.solid() && adj.build == null && adj.wallDrop() != null) {
                        pen += 2;
                        break;
                    }
                }
            }
        }
        return pen;
    }

    private List<PlanStep> tryBuildCollectorBus(
        List<DrillPacker.Placed> drills,
        Block drillBlock,
        Item item,
        int targetX,
        int targetY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        String label,
        List<DrillPacker.Placed> outConnected,
        boolean allowLiveMerge
    ) {
        if (!Blocks.duct.unlockedNow() || !Blocks.duct.environmentBuildable()) return List.of();
        int size = drillBlock.size;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (DrillPacker.Placed p : drills) {
            int px0 = p.footprintMinX();
            int py0 = p.footprintMinY();
            minX = Math.min(minX, px0);
            minY = Math.min(minY, py0);
            maxX = Math.max(maxX, px0 + size - 1);
            maxY = Math.max(maxY, py0 + size - 1);
        }

        boolean horizontal = (maxX - minX) >= (maxY - minY);
        double midX = (minX + maxX) * 0.5;
        double midY = (minY + maxY) * 0.5;

        int sideA = horizontal ? (targetY >= midY ? maxY + 1 : minY - 1) : (targetX >= midX ? maxX + 1 : minX - 1);
        int sideB = horizontal ? (targetY >= midY ? minY - 1 : maxY + 1) : (targetX >= midX ? minX - 1 : maxX + 1);
        int orePenaltyA = scoreBusSideOrePenalty(horizontal, sideA, minX, maxX, minY, maxY);
        int orePenaltyB = scoreBusSideOrePenalty(horizontal, sideB, minX, maxX, minY, maxY);
        int[] candidates = orePenaltyB < orePenaltyA ? new int[]{sideB, sideA} : new int[]{sideA, sideB};

        for (int fixedCoord : candidates) {
            List<PlanStep> bus = new ArrayList<>();
            Set<Long> busTiles = new java.util.HashSet<>();
            int rot;

            if (horizontal) {
                boolean forward = targetX >= midX;
                rot = forward ? 0 : 2;
                int start = forward ? minX : maxX;
                int end = forward ? maxX : minX;
                int step = forward ? 1 : -1;
                for (int x = start; forward ? x <= end : x >= end; x += step) {
                    if (!FogHelper.isDiscovered(team, x, fixedCoord)
                        || !SafeBuild.canPlace(Blocks.duct, team, x, fixedCoord, rot, occupied)) {
                        if (bus.size() >= 2) break;
                        bus.clear();
                        busTiles.clear();
                        continue;
                    }
                    busTiles.add(GridPathfinder.pack(x, fixedCoord));
                    bus.add(new PlanStep(x, fixedCoord, Blocks.duct.name, rot,
                        label + " (шина): " + Blocks.duct.localizedName + " (" + x + ", " + fixedCoord + ")"));
                }
            } else {
                boolean forward = targetY >= midY;
                rot = forward ? 1 : 3;
                int start = forward ? minY : maxY;
                int end = forward ? maxY : minY;
                int step = forward ? 1 : -1;
                for (int y = start; forward ? y <= end : y >= end; y += step) {
                    if (!FogHelper.isDiscovered(team, fixedCoord, y)
                        || !SafeBuild.canPlace(Blocks.duct, team, fixedCoord, y, rot, occupied)) {
                        if (bus.size() >= 2) break;
                        bus.clear();
                        busTiles.clear();
                        continue;
                    }
                    busTiles.add(GridPathfinder.pack(fixedCoord, y));
                    bus.add(new PlanStep(fixedCoord, y, Blocks.duct.name, rot,
                        label + " (шина): " + Blocks.duct.localizedName + " (" + fixedCoord + ", " + y + ")"));
                }
            }

            if (bus.size() < 2) continue;

            // Count how many drills directly touch the contiguous bus tail
            List<DrillPacker.Placed> touching = new ArrayList<>();
            for (DrillPacker.Placed p : drills) {
                int px0 = p.footprintMinX(), py0 = p.footprintMinY();
                boolean touches = false;
                if (horizontal) {
                    if (fixedCoord == py0 - 1 || fixedCoord == py0 + size) {
                        for (int x = px0; x < px0 + size; x++) {
                            if (busTiles.contains(GridPathfinder.pack(x, fixedCoord))) { touches = true; break; }
                        }
                    }
                } else {
                    if (fixedCoord == px0 - 1 || fixedCoord == px0 + size) {
                        for (int y = py0; y < py0 + size; y++) {
                            if (busTiles.contains(GridPathfinder.pack(fixedCoord, y))) { touches = true; break; }
                        }
                    }
                }
                if (touches) touching.add(p);
            }

            if (touching.size() < 2) continue;

            // Route single trunk from the bus endpoint to target
            PlanStep last = bus.get(bus.size() - 1);
            Set<Long> tempOcc = new java.util.HashSet<>(occupied);
            tempOcc.addAll(busTiles);
            // Allow routing from the tile immediately after the bus endpoint
            int[] dx = {1, 0, -1, 0};
            int[] dy = {0, 1, 0, -1};
            int sx = last.x() + dx[rot];
            int sy = last.y() + dy[rot];
            float busRate = 0f;
            for (DrillPacker.Placed tp : touching) busRate += effectivePlacedRate(tp, drillBlock, item);
            List<PlanStep> trunk = List.of();
            boolean sxFree = SafeBuild.canPlace(Blocks.duct, team, sx, sy, rot, tempOcc);
            double busDistToTarget = Math.hypot(sx - targetX, sy - targetY);
            Building liveDuct = allowLiveMerge
                ? findNearestMatchingDuct(sx, sy, item, team, Math.min(36.0, busDistToTarget * 0.9))
                : null;
            if (sxFree && liveDuct != null
                && liveDuct.block == Blocks.duct
                && FogHelper.isDiscovered(team, liveDuct.tileX(), liveDuct.tileY())
                && estimateLiveDuctLoad(liveDuct, item, team) + busRate <= DEPOSIT_MERGE_LIMIT) {
                int lRot = liveDuct.rotation & 3;
                long frontTile = GridPathfinder.pack(
                    liveDuct.tileX() + Geometry.d4x(lRot),
                    liveDuct.tileY() + Geometry.d4y(lRot)
                );
                Set<Long> mergeOcc = new HashSet<>(tempOcc);
                mergeOcc.add(frontTile);
                trunk = GridPathfinder.routeRectToRect(
                    sx, sy, 1, liveDuct.tileX(), liveDuct.tileY(), 1,
                    Blocks.duct, Blocks.ductBridge, team, mergeOcc,
                    "Подключение шины к линии " + item.localizedName, item, plannedItemByTile
                );
                if (!trunk.isEmpty()) tempOcc.addAll(mergeOcc);
            }
            if (trunk.isEmpty() && sxFree) {
                trunk = GridPathfinder.routeRectToRect(
                    sx, sy, 1, targetX, targetY, targetSize,
                    Blocks.duct, Blocks.ductBridge, team, tempOcc, label, item, plannedItemByTile
                );
            }
            if (trunk.isEmpty()) {
                trunk = GridPathfinder.routeRectToRect(
                    last.x(), last.y(), 1, targetX, targetY, targetSize,
                    Blocks.duct, Blocks.ductBridge, team, tempOcc, label, item, plannedItemByTile
                );
            }
            if (!trunk.isEmpty()) {
                occupied.addAll(tempOcc);
                List<PlanStep> combined = new ArrayList<>(bus);
                combined.addAll(trunk);
                outConnected.addAll(touching);
                return combined;
            }
        }
        return List.of();
    }


    private record DuctNetworkStats(float producedRate, float consumedRate, boolean truncated) {}

    private static float estimateLiveDuctLoad(Building liveDuct, Item item, Team team) {
        DuctNetworkStats stats = analyzeLiveDuctNetwork(liveDuct, item, team);
        return stats.truncated() ? Float.MAX_VALUE : stats.producedRate();
    }

    private static float estimateLiveDuctSurplus(Building liveDuct, Item item, Team team) {
        DuctNetworkStats stats = analyzeLiveDuctNetwork(liveDuct, item, team);
        if (stats.truncated()) return 0f;
        return Math.max(0f, stats.producedRate() - stats.consumedRate());
    }

    private static boolean isDistributorDuct(Block b) {
        return b == Blocks.ductRouter || b == Blocks.surgeRouter
            || b == Blocks.ductUnloader || b == Blocks.overflowDuct
            || b == Blocks.underflowDuct;
    }

    private static boolean isDirectionalDuct(Block b) {
        return b == Blocks.duct || b == Blocks.surgeConveyor || b == Blocks.ductBridge;
    }

    /**
     * Pure directional connectivity predicate (package-visible for headless unit tests).
     * Returns true iff items can flow strictly from {@code src} into {@code dst} along {@code dirFromSrc}.
     */
    static boolean canPushDirection(
        boolean srcIsDistributor, int srcRot,
        boolean dstIsDistributor, int dstRot,
        int dirFromSrc
    ) {
        int d = dirFromSrc & 3;
        int opp = (d + 2) & 3;
        boolean srcOutputs = srcIsDistributor || ((srcRot & 3) == d);
        if (!srcOutputs) return false;
        return dstIsDistributor || ((dstRot & 3) != opp);
    }

    private static boolean canPushDuctItem(Building src, Building dst, int dirFromSrc) {
        Block sb = src.block;
        Block db = dst.block;
        boolean srcDist = isDistributorDuct(sb);
        boolean srcDir = isDirectionalDuct(sb);
        if (!srcDist && !srcDir) return false;
        boolean dstDist = isDistributorDuct(db);
        boolean dstDir = isDirectionalDuct(db);
        if (!dstDist && !dstDir) return false;
        return canPushDirection(srcDist, src.rotation, dstDist, dst.rotation, dirFromSrc);
    }

    private static boolean isDuctNode(Block b) {
        return isDirectionalDuct(b) || isDistributorDuct(b);
    }

    private static int estimateLiveDrillCoverage(Building drill, Item item) {
        if (drill == null || drill.tile == null || item == null || Vars.world == null) return 0;
        int count = 0;
        if (drill.block instanceof mindustry.world.blocks.production.BeamDrill bd) {
            int rot = drill.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = bd.sizeOffset;
            for (int i = 0; i < bd.size; i++) {
                int ox = dx == 0 ? drill.tileX() + off + i : (dx > 0 ? drill.tileX() + off + bd.size - 1 : drill.tileX() + off);
                int oy = dy == 0 ? drill.tileY() + off + i : (dy > 0 ? drill.tileY() + off + bd.size - 1 : drill.tileY() + off);
                for (int dist = 1; dist <= bd.range; dist++) {
                    Tile t = Vars.world.tile(ox + dx * dist, oy + dy * dist);
                    if (t == null) break;
                    if (t.solid()) {
                        if (t.wallDrop() == item) count++;
                        break;
                    }
                }
            }
        } else if (drill.block instanceof mindustry.world.blocks.production.Drill dr) {
            int off = -(dr.size - 1) / 2;
            for (int dx = 0; dx < dr.size; dx++) {
                for (int dy = 0; dy < dr.size; dy++) {
                    Tile t = Vars.world.tile(drill.tileX() + off + dx, drill.tileY() + off + dy);
                    if (t != null && t.drop() == item) count++;
                }
            }
        } else if (drill.block instanceof mindustry.world.blocks.production.WallCrafter wc && wc.output == item) {
            int rot = drill.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = wc.sizeOffset;
            for (int i = 0; i < wc.size; i++) {
                int wx = dx == 0 ? drill.tileX() + off + i : (dx > 0 ? drill.tileX() + off + wc.size : drill.tileX() + off - 1);
                int wy = dy == 0 ? drill.tileY() + off + i : (dy > 0 ? drill.tileY() + off + wc.size : drill.tileY() + off - 1);
                Tile t = Vars.world.tile(wx, wy);
                if (t != null && t.solid() && t.wallDrop() == item) count++;
            }
        }
        return count;
    }

    private static DuctNetworkStats analyzeLiveDuctNetwork(Building liveDuct, Item item, Team team) {
        if (liveDuct == null || team == null || item == null || Vars.world == null) {
            return new DuctNetworkStats(0f, 0f, false);
        }
        Set<Long> upstreamVisited = new HashSet<>();
        Set<Long> downstreamVisited = new HashSet<>();
        Set<Long> countedProducers = new HashSet<>();
        Set<Long> countedConsumers = new HashSet<>();
        java.util.ArrayDeque<Building> upstreamQueue = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<Building> downstreamQueue = new java.util.ArrayDeque<>();
        long startKey = GridPathfinder.pack(liveDuct.tileX(), liveDuct.tileY());
        upstreamVisited.add(startKey);
        downstreamVisited.add(startKey);
        upstreamQueue.add(liveDuct);
        downstreamQueue.add(liveDuct);

        float producedRate = 0f;
        float consumedRate = 0f;
        boolean truncated = false;
        int maxVisited = 400;

        // Pass 1: strictly upstream (incoming edges -> liveDuct) to gather producers feeding this point
        while (!upstreamQueue.isEmpty()) {
            Building cur = upstreamQueue.poll();
            if (cur == null || cur.dead || cur.block == null) continue;
            if (cur.block == Blocks.ductBridge) {
                for (int dir = 0; dir < 4; dir++) {
                    int opp = (dir + 2) & 3;
                    for (int step = 1; step <= GridPathfinder.BRIDGE_MAX_RANGE; step++) {
                        mindustry.world.Tile bt = Vars.world.tile(
                            cur.tileX() + Geometry.d4x(dir) * step,
                            cur.tileY() + Geometry.d4y(dir) * step
                        );
                        if (bt != null && bt.build != null && !bt.build.dead
                            && bt.build.team == team && bt.build.block == Blocks.ductBridge) {
                            if ((bt.build.rotation & 3) == opp) {
                                long bKey = GridPathfinder.pack(bt.build.tileX(), bt.build.tileY());
                                if (!upstreamVisited.contains(bKey)) {
                                    if (upstreamVisited.size() >= maxVisited) {
                                        truncated = true;
                                    } else {
                                        upstreamVisited.add(bKey);
                                        upstreamQueue.add(bt.build);
                                    }
                                }
                            }
                            break;
                        }
                    }
                }
            }
            for (int dir = 0; dir < 4; dir++) {
                int opp = (dir + 2) & 3;
                mindustry.world.Tile nt = Vars.world.tile(cur.tileX() + Geometry.d4x(dir), cur.tileY() + Geometry.d4y(dir));
                if (nt == null || nt.build == null || nt.build.dead || nt.build.team != team || nt.build.block == null) {
                    continue;
                }
                Building nb = nt.build;
                long nKey = GridPathfinder.pack(nb.tileX(), nb.tileY());
                Block b = nb.block;
                if (isDuctNode(b)) {
                    if (canPushDuctItem(nb, cur, opp) && !upstreamVisited.contains(nKey)) {
                        if (upstreamVisited.size() >= maxVisited) {
                            truncated = true;
                        } else {
                            upstreamVisited.add(nKey);
                            upstreamQueue.add(nb);
                        }
                    }
                    continue;
                }
                if (b == Blocks.plasmaBore || b == Blocks.largePlasmaBore
                    || b == Blocks.cliffCrusher || b == Blocks.largeCliffCrusher
                    || b == Blocks.impactDrill || b == Blocks.eruptionDrill) {
                    if (!countedProducers.contains(nKey) && drillProducesItem(nb, item) && nb.efficiency > 0.05f) {
                        int cov = estimateLiveDrillCoverage(nb, item);
                        if (cov > 0) {
                            countedProducers.add(nKey);
                            producedRate += estimateDrillRate(b, cov, item) * nb.efficiency;
                        }
                    }
                } else if (b instanceof mindustry.world.blocks.production.GenericCrafter gc && gc.craftTime > 0f && nb.efficiency > 0.05f) {
                    float craftSec = gc.craftTime / 60f;
                    int outAmt = 0;
                    if (gc.outputItem != null && gc.outputItem.item == item) {
                        outAmt = gc.outputItem.amount;
                    } else if (gc.outputItems != null) {
                        for (mindustry.type.ItemStack st : gc.outputItems) {
                            if (st != null && st.item == item) {
                                outAmt = st.amount;
                                break;
                            }
                        }
                    }
                    if (outAmt > 0 && countedProducers.add(nKey)) {
                        producedRate += (outAmt / craftSec) * nb.efficiency;
                    }
                }
            }
        }

        // Pass 2: strictly downstream (liveDuct -> outgoing edges) to gather consumers fed by this point
        while (!downstreamQueue.isEmpty()) {
            Building cur = downstreamQueue.poll();
            if (cur == null || cur.dead || cur.block == null) continue;
            if (cur.block == Blocks.ductBridge) {
                int bDir = cur.rotation & 3;
                for (int step = 1; step <= GridPathfinder.BRIDGE_MAX_RANGE; step++) {
                    mindustry.world.Tile bt = Vars.world.tile(
                        cur.tileX() + Geometry.d4x(bDir) * step,
                        cur.tileY() + Geometry.d4y(bDir) * step
                    );
                    if (bt != null && bt.build != null && !bt.build.dead
                        && bt.build.team == team && bt.build.block == Blocks.ductBridge) {
                        long bKey = GridPathfinder.pack(bt.build.tileX(), bt.build.tileY());
                        if (!downstreamVisited.contains(bKey)) {
                            if (downstreamVisited.size() >= maxVisited) {
                                truncated = true;
                            } else {
                                downstreamVisited.add(bKey);
                                downstreamQueue.add(bt.build);
                            }
                        }
                        break;
                    }
                }
            }
            for (int dir = 0; dir < 4; dir++) {
                mindustry.world.Tile nt = Vars.world.tile(cur.tileX() + Geometry.d4x(dir), cur.tileY() + Geometry.d4y(dir));
                if (nt == null || nt.build == null || nt.build.dead || nt.build.team != team || nt.build.block == null) {
                    continue;
                }
                Building nb = nt.build;
                long nKey = GridPathfinder.pack(nb.tileX(), nb.tileY());
                Block b = nb.block;
                if (isDuctNode(b)) {
                    if (canPushDuctItem(cur, nb, dir) && !downstreamVisited.contains(nKey)) {
                        if (downstreamVisited.size() >= maxVisited) {
                            truncated = true;
                        } else {
                            downstreamVisited.add(nKey);
                            downstreamQueue.add(nb);
                        }
                    }
                    continue;
                }
                if (b instanceof mindustry.world.blocks.production.GenericCrafter gc && gc.craftTime > 0f && nb.efficiency > 0.05f) {
                    float craftSec = gc.craftTime / 60f;
                    if (!countedConsumers.contains(nKey) && gc.consumers != null) {
                        for (mindustry.world.consumers.Consume c : gc.consumers) {
                            if (c instanceof mindustry.world.consumers.ConsumeItems ci && ci.items != null) {
                                for (mindustry.type.ItemStack st : ci.items) {
                                    if (st != null && st.item == item && st.amount > 0) {
                                        countedConsumers.add(nKey);
                                        consumedRate += (st.amount / craftSec) * nb.efficiency;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return new DuctNetworkStats(producedRate, consumedRate, truncated);
    }

}
