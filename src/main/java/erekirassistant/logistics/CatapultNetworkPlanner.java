package erekirassistant.logistics;

import arc.math.Mathf;
import arc.math.geom.Point2;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.MassDriver;
import mindustry.world.blocks.payloads.Constructor;
import mindustry.world.blocks.payloads.PayloadConveyor;
import mindustry.world.blocks.payloads.PayloadLoader;
import mindustry.world.blocks.payloads.PayloadMassDriver;
import mindustry.world.blocks.payloads.PayloadRouter;
import mindustry.world.blocks.payloads.PayloadUnloader;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Connects all allied PayloadMassDriver and MassDriver catapults into a unified resource/payload
 * transport network toward core/unloader receivers, adding power and relay catapults when needed.
 */
public final class CatapultNetworkPlanner {
    public static final double CARGO_DRONE_SINGLE_LOADER_CAP = 10.0;

    public enum RemoteTransportKind {
        CARGO_DRONE,
        MASS_DRIVER
    }

    public record RemoteTransportRecommendation(RemoteTransportKind kind, int recommendedLoaders, String reason) {}

    private CatapultNetworkPlanner() {}

    /**
     * Chooses between Unit Cargo Loader (needs nitrogen from slag/oxidation) and Payload Mass Driver
     * for isolated islands or cross-lava supply, scaling loader count when throughput exceeds a single drone.
     */
    public static RemoteTransportRecommendation recommendRemoteTransport(
        double itemsPerSec, boolean hasNitrogenOrSlag, boolean cargoLoaderUnlocked
    ) {
        if (hasNitrogenOrSlag && cargoLoaderUnlocked) {
            int loaders = Math.max(1, (int) Math.ceil(Math.max(0.1, itemsPerSec) / CARGO_DRONE_SINGLE_LOADER_CAP));
            String note = loaders > 1
                ? "Высокий поток (" + String.format(java.util.Locale.ROOT, "%.1f", itemsPerSec)
                    + "/с): рекомендуется " + loaders + " Unit Cargo Loader с азотом."
                : "Азот доступен: достаточно 1 Unit Cargo Loader.";
            return new RemoteTransportRecommendation(RemoteTransportKind.CARGO_DRONE, loaders, note);
        }
        return new RemoteTransportRecommendation(
            RemoteTransportKind.MASS_DRIVER,
            0,
            "Нет азота/шлака для карго-дронов — используйте Large Payload Mass Driver."
        );
    }

    public static AssistantPlan createConnectAllPlan() {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Соединить катапульты", List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        List<Building> allDrivers = collectDrivers(team);
        if (allDrivers.isEmpty()) {
            return new AssistantPlan("Соединить катапульты", List.of(),
                List.of("На карте не найдено союзных грузовых катапульт."), PlanStatus.BLOCKED);
        }

        List<Building> payloadDrivers = new ArrayList<>();
        List<Building> itemDrivers = new ArrayList<>();
        for (Building b : allDrivers) {
            if (b.block instanceof PayloadMassDriver) payloadDrivers.add(b);
            else if (b.block instanceof MassDriver) itemDrivers.add(b);
        }

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        List<PlanStep> steps = new ArrayList<>();
        List<PlanDependency> deps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (!payloadDrivers.isEmpty()) {
            planDriverGroup(payloadDrivers, true, team, occupied, steps, deps, warnings);
        }
        if (!itemDrivers.isEmpty()) {
            planDriverGroup(itemDrivers, false, team, occupied, steps, deps, warnings);
        }

        auditCargoLoaders(team, occupied, steps, warnings);

        if (steps.isEmpty()) {
            return new AssistantPlan(
                "Соединить катапульты",
                List.of(),
                warnings.isEmpty() ? List.of("Все катапульты уже соединены и запитаны.") : warnings,
                PlanStatus.BLOCKED
            );
        }

        PlanCost cost = PlanCost.calculate(steps, team);
        PlanStatus status = cost.affordable() ? PlanStatus.WAITING_FOR_CONFIRMATION : PlanStatus.BLOCKED;
        if (!cost.affordable()) {
            warnings.add(0, "Недостаточно ресурсов для постройки ретрансляторов или энергоузлов.");
        }
        return new AssistantPlan("Соединить катапульты", steps, warnings, status, cost, List.of(), deps);
    }

    /** Links a single selected catapult into the nearest receiver/core-side catapult (used by ConnectPlanFactory). */
    public static void linkSingleCatapult(
        Building target,
        CoreBuild core,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> warnings
    ) {
        if (target == null || team == null || !isCatapult(target.block)) return;
        boolean isPayload = target.block instanceof PayloadMassDriver;
        float range = driverRange(target.block);

        List<Building> peers = new ArrayList<>();
        for (Building b : collectDrivers(team)) {
            if (b == target) continue;
            if ((b.block instanceof PayloadMassDriver) == isPayload) {
                peers.add(b);
            }
        }

        Building bestReceiver = null;
        double bestScore = Double.MAX_VALUE;
        for (Building peer : peers) {
            double dst = Mathf.dst(target.x, target.y, peer.x, peer.y);
            if (dst > range - 4f) continue;
            double toCore = core != null ? Mathf.dst(peer.x, peer.y, core.x, core.y) : 0.0;
            boolean receiverBonus = isTerminalReceiver(peer, team, core);
            double score = toCore - (receiverBonus ? 180.0 : 0.0) + dst * 0.2;
            if (score < bestScore) {
                bestScore = score;
                bestReceiver = peer;
            }
        }

        if (bestReceiver != null) {
            Point2 rel = new Point2(bestReceiver.tileX() - target.tileX(), bestReceiver.tileY() - target.tileY());
            outSteps.add(new PlanStep(
                target.tileX(), target.tileY(), target.block.name, 0,
                "Связать катапульту -> (" + bestReceiver.tileX() + ", " + bestReceiver.tileY() + ")",
                rel
            ));
            return;
        }

        // No peer in range: try placing a receiving catapult near the core within range
        if (core != null && target.block.unlockedNow() && target.block.environmentBuildable()) {
            int[] site = findRelaySiteToward(target.tileX(), target.tileY(), core.tileX(), core.tileY(),
                target.block, range, team, occupied);
            if (site != null) {
                markFootprint(site[0], site[1], target.block.size, occupied);
                outSteps.add(new PlanStep(
                    site[0], site[1], target.block.name, 0,
                    "Приёмная/промежуточная катапульта (" + site[0] + ", " + site[1] + ")"
                ));
                outSteps.addAll(PowerRouter.routePowerToRect(
                    site[0], site[1], target.block.size, team, occupied, outSteps));
                Point2 rel = new Point2(site[0] - target.tileX(), site[1] - target.tileY());
                outSteps.add(new PlanStep(
                    target.tileX(), target.tileY(), target.block.name, 0,
                    "Связать катапульту -> (" + site[0] + ", " + site[1] + ")",
                    rel
                ));
                return;
            }
        }

        warnings.add("В радиусе действия катапульты (" + Math.round(range / Vars.tilesize)
            + " тайлов) нет другой катапульты для связи.");
    }

    private static void auditCargoLoaders(Team team, Set<Long> occupied, List<PlanStep> steps, List<String> warnings) {
        if (team == null || team.data() == null || team.data().buildings == null) return;
        LiquidThroughputPlanner liqPlanner = new LiquidThroughputPlanner();
        int loaderCount = 0;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block != Blocks.unitCargoLoader) continue;
            loaderCount++;
            if (b.liquids == null || b.liquids.get(mindustry.content.Liquids.nitrogen) < 1.0f) {
                List<PlanStep> nitrogen = liqPlanner.routeLiquidToRect(
                    b.tileX(), b.tileY(), b.block.size, mindustry.content.Liquids.nitrogen,
                    team, occupied, "Азот в Unit Cargo Loader"
                );
                if (!nitrogen.isEmpty()) {
                    steps.addAll(nitrogen);
                } else {
                    warnings.add("Unit Cargo Loader на (" + b.tileX() + ", " + b.tileY()
                        + ") без азота — подведите азот или замените на Payload Mass Driver.");
                }
            }
        }
        if (loaderCount == 1) {
            warnings.add("При высокой выработке острова 1 Unit Cargo Loader может стать узким местом — добавьте второй.");
        }
    }

    public static boolean isCatapult(Block block) {
        return block instanceof PayloadMassDriver || block instanceof MassDriver;
    }

    private static void planDriverGroup(
        List<Building> drivers,
        boolean isPayload,
        Team team,
        Set<Long> occupied,
        List<PlanStep> steps,
        List<PlanDependency> deps,
        List<String> warnings
    ) {
        CoreBuild core = team.core();
        if (drivers.size() == 1) {
            Building only = drivers.get(0);
            if (PowerRouter.needsPower(only)) {
                steps.addAll(PowerRouter.routePowerToRect(only.tileX(), only.tileY(), only.block.size, team, occupied, steps));
            }
            warnings.add("Найдена только 1 " + (isPayload ? "массовая катапульта" : "катапульта предметов")
                + " — постройте вторую в радиусе действия, чтобы соединить их.");
            return;
        }

        // 1. Power any unpowered catapults first
        for (Building b : drivers) {
            if (PowerRouter.needsPower(b)) {
                steps.addAll(PowerRouter.routePowerToRect(b.tileX(), b.tileY(), b.block.size, team, occupied, steps));
            }
        }

        // 2. Identify terminal receivers (near core / unloader / unit factory, or fallback closest to core)
        Set<Building> terminals = new HashSet<>();
        for (Building b : drivers) {
            if (isTerminalReceiver(b, team, core)) {
                terminals.add(b);
            }
        }
        if (terminals.isEmpty()) {
            Building closest = drivers.get(0);
            double bestDist = Double.MAX_VALUE;
            for (Building b : drivers) {
                double d = core != null ? Mathf.dst(b.x, b.y, core.x, core.y) : 0.0;
                if (d < bestDist) {
                    bestDist = d;
                    closest = b;
                }
            }
            terminals.add(closest);
        }

        // 3. Multi-source Dijkstra from all terminal receivers to orient every catapult toward a receiver
        Map<Building, Double> distToTerminal = new HashMap<>();
        Map<Building, Building> nextHop = new HashMap<>();
        PriorityQueue<Building> pq = new PriorityQueue<>(Comparator.comparingDouble(distToTerminal::get));

        for (Building t : terminals) {
            distToTerminal.put(t, 0.0);
            pq.add(t);
        }

        while (!pq.isEmpty()) {
            Building dst = pq.poll();
            double dDst = distToTerminal.get(dst);
            for (Building src : drivers) {
                if (src == dst || terminals.contains(src)) continue;
                float range = driverRange(src.block);
                double edgeDist = Mathf.dst(src.x, src.y, dst.x, dst.y);
                if (edgeDist > range - 4f) continue;
                double nd = dDst + edgeDist + 24.0;
                Double prev = distToTerminal.get(src);
                if (prev == null || nd < prev) {
                    distToTerminal.put(src, nd);
                    nextHop.put(src, dst);
                    pq.add(src);
                }
            }
        }

        // 4. Bridge any isolated catapults that are out of range of the main component
        for (Building isolated : drivers) {
            if (distToTerminal.containsKey(isolated)) continue;
            Building nearestConnected = null;
            double bestGap = Double.MAX_VALUE;
            for (Building cand : distToTerminal.keySet()) {
                double d = Mathf.dst(isolated.x, isolated.y, cand.x, cand.y);
                if (d < bestGap) {
                    bestGap = d;
                    nearestConnected = cand;
                }
            }
            if (nearestConnected == null) continue;

            float range = driverRange(isolated.block);
            if (bestGap <= range * 1.85f && isolated.block.unlockedNow() && isolated.block.environmentBuildable()) {
                int[] relay = findRelaySiteBetween(isolated, nearestConnected, isolated.block, range, team, occupied);
                if (relay != null) {
                    markFootprint(relay[0], relay[1], isolated.block.size, occupied);
                    int relayStep = steps.size();
                    Point2 relayToTarget = new Point2(
                        nearestConnected.tileX() - relay[0],
                        nearestConnected.tileY() - relay[1]
                    );
                    steps.add(new PlanStep(
                        relay[0], relay[1], isolated.block.name, 0,
                        "Ретранслятор катапульт -> (" + nearestConnected.tileX() + ", " + nearestConnected.tileY() + ")",
                        relayToTarget
                    ));
                    int pwrStart = steps.size();
                    steps.addAll(PowerRouter.routePowerToRect(
                        relay[0], relay[1], isolated.block.size, team, occupied, steps));
                    for (int pi = pwrStart; pi < steps.size(); pi++) {
                        deps.add(new PlanDependency(pi, relayStep, DependencyType.POWER,
                            "Питание ретранслятора катапульт"));
                    }
                    Point2 isoToRelay = new Point2(relay[0] - isolated.tileX(), relay[1] - isolated.tileY());
                    int linkStep = steps.size();
                    steps.add(new PlanStep(
                        isolated.tileX(), isolated.tileY(), isolated.block.name, 0,
                        "Связать катапульту -> ретранслятор (" + relay[0] + ", " + relay[1] + ")",
                        isoToRelay
                    ));
                    deps.add(new PlanDependency(relayStep, linkStep, DependencyType.OUTPUT,
                        "Связать после постройки ретранслятора"));
                    continue;
                }
            }
            warnings.add("Катапульта (" + isolated.tileX() + ", " + isolated.tileY()
                + ") слишком далеко от сети (" + Math.round(bestGap / Vars.tilesize) + " тайлов).");
        }

        // 5. Emit link configuration steps for every catapult whose current link is missing or doesn't match
        for (Map.Entry<Building, Building> e : nextHop.entrySet()) {
            Building src = e.getKey();
            Building dst = e.getValue();
            if (hasValidLink(src, dst, drivers)) continue;
            Point2 rel = new Point2(dst.tileX() - src.tileX(), dst.tileY() - src.tileY());
            steps.add(new PlanStep(
                src.tileX(), src.tileY(), src.block.name, 0,
                "Связать катапульту (" + src.tileX() + ", " + src.tileY() + ") -> ("
                    + dst.tileX() + ", " + dst.tileY() + ")",
                rel
            ));
        }
    }

    private static boolean hasValidLink(Building src, Building desiredDst, List<Building> allDrivers) {
        if (src == null || desiredDst == null) return false;
        Object cfg = src.config();
        if (!(cfg instanceof Point2 p)) return false;
        int tx = src.tileX() + p.x;
        int ty = src.tileY() + p.y;
        if (tx == desiredDst.tileX() && ty == desiredDst.tileY()) return true;
        // Also accept if already linked to another valid downstream catapult in range
        for (Building other : allDrivers) {
            if (other != src && other.tileX() == tx && other.tileY() == ty) {
                return Mathf.dst(src.x, src.y, other.x, other.y) <= driverRange(src.block);
            }
        }
        return false;
    }

    private static boolean isTerminalReceiver(Building b, Team team, CoreBuild core) {
        if (b == null || Vars.world == null) return false;
        if (core != null && Mathf.dst(b.x, b.y, core.x, core.y) <= 14f * Vars.tilesize) {
            return true;
        }
        int size = b.block.size;
        int off = -(size - 1) / 2;
        int minX = b.tileX() + off;
        int minY = b.tileY() + off;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int y = minY - 1; y <= maxY + 1; y++) {
                if (x >= minX && x <= maxX && y >= minY && y <= maxY) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null || t.build.team != team) continue;
                Block adj = t.build.block;
                if (adj instanceof PayloadUnloader
                    || adj instanceof CoreBlock
                    || adj instanceof UnitFactory
                    || adj instanceof Reconstructor
                    || adj instanceof UnitAssembler
                    || adj == Blocks.unloader) {
                    return true;
                }
                // Check if a PayloadConveyor/Router leads out from this catapult (not into it)
                if ((adj instanceof PayloadConveyor || adj instanceof PayloadRouter)
                    && !(adj instanceof PayloadLoader) && !(adj instanceof Constructor)) {
                    int rot = t.build.rotation & 3;
                    int fx = t.build.tileX() + arc.math.geom.Geometry.d4x(rot);
                    int fy = t.build.tileY() + arc.math.geom.Geometry.d4y(rot);
                    if (fx < minX || fx > maxX || fy < minY || fy > maxY) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<Building> collectDrivers(Team team) {
        List<Building> list = new ArrayList<>();
        if (team == null || team.data() == null || team.data().buildings == null) return list;
        for (Building b : team.data().buildings) {
            if (b != null && !b.dead && b.isValid() && isCatapult(b.block)) {
                list.add(b);
            }
        }
        return list;
    }

    private static float driverRange(Block block) {
        if (block instanceof PayloadMassDriver pmd) return pmd.range;
        if (block instanceof MassDriver md) return md.range;
        return 440f;
    }

    private static int[] findRelaySiteBetween(
        Building a, Building b, Block block, float range, Team team, Set<Long> occupied
    ) {
        int midX = (a.tileX() + b.tileX()) / 2;
        int midY = (a.tileY() + b.tileY()) / 2;
        for (int r = 0; r <= 12; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int tx = midX + dx;
                    int ty = midY + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    if (!SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) continue;
                    float da = Mathf.dst(a.tileX(), a.tileY(), tx, ty) * Vars.tilesize;
                    float db = Mathf.dst(b.tileX(), b.tileY(), tx, ty) * Vars.tilesize;
                    if (da <= range - 8f && db <= range - 8f) {
                        return new int[]{tx, ty};
                    }
                }
            }
        }
        return null;
    }

    private static int[] findRelaySiteToward(
        int fromX, int fromY, int toX, int toY, Block block, float range, Team team, Set<Long> occupied
    ) {
        int rangeTiles = Math.max(8, (int) (range / Vars.tilesize) - 2);
        float ang = Mathf.atan2(toY - fromY, toX - fromX);
        int distTiles = Math.min(rangeTiles, Math.round(Mathf.dst(fromX, fromY, toX, toY)));
        int targetX = fromX + Math.round(Mathf.cos(ang) * distTiles);
        int targetY = fromY + Math.round(Mathf.sin(ang) * distTiles);
        for (int r = 0; r <= 10; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int tx = targetX + dx;
                    int ty = targetY + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    if (!SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) continue;
                    if (Mathf.dst(fromX, fromY, tx, ty) * Vars.tilesize <= range - 8f) {
                        return new int[]{tx, ty};
                    }
                }
            }
        }
        return null;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                occupied.add(GridPathfinder.pack(cx + off + dx, cy + off + dy));
            }
        }
    }
}
