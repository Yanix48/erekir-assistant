package erekirassistant.maintenance;

import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.maintenance.BaseCaptureTracker.BuildingSnapshot;
import erekirassistant.maintenance.BaseCaptureTracker.CapturedBase;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.planning.ReplacePolicy;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Door;
import mindustry.world.blocks.defense.ForceProjector;
import mindustry.world.blocks.defense.MendProjector;
import mindustry.world.blocks.defense.Radar;
import mindustry.world.blocks.defense.RegenProjector;
import mindustry.world.blocks.defense.ShockwaveTower;
import mindustry.world.blocks.defense.ShieldWall;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.distribution.MassDriver;
import mindustry.world.blocks.distribution.OverflowDuct;
import mindustry.world.blocks.distribution.OverflowGate;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Sorter;
import mindustry.world.blocks.heat.HeatConductor;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.payloads.Constructor;
import mindustry.world.blocks.payloads.PayloadConveyor;
import mindustry.world.blocks.payloads.PayloadLoader;
import mindustry.world.blocks.payloads.PayloadMassDriver;
import mindustry.world.blocks.payloads.PayloadRouter;
import mindustry.world.blocks.payloads.PayloadUnloader;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.Pump;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.Unloader;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.RepairTower;
import mindustry.world.blocks.units.RepairTurret;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssemblerModule;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reclaims surviving derelict structures and reconstructs destroyed enemy buildings
 * around a fallen enemy core in prioritized stages so the player can rebuild step-by-step.
 */
public final class BaseCapturePlanFactory {
    public enum ReconstructionStage {
        CORE_AND_POWER("1. Ядро и энергия", 1),
        MINING_AND_LOGISTICS("2. Добыча и логистика", 2),
        PRODUCTION("3. Переработка и тепло", 3),
        UNITS("4. Юниты и подключение", 4),
        DEFENSE_TURRETS("5. Турели и их подключение", 5),
        WALLS("6. Стены и двери", 6),
        ALL("Восстановить всё сразу", 99);

        private final String title;
        private final int order;

        ReconstructionStage(String title, int order) {
            this.title = title;
            this.order = order;
        }

        public String title() { return title; }
        public int order() { return order; }
    }

    private record CandidateItem(
        int x, int y, Block block, int rot, Object config,
        boolean derelict, ReconstructionStage stage, int subOrder
    ) {}

    private BaseCapturePlanFactory() {}

    public static AssistantPlan create(BaseCaptureTracker tracker) {
        return create(tracker, -1, ReconstructionStage.ALL);
    }

    public static AssistantPlan create(BaseCaptureTracker tracker, ReconstructionStage stage) {
        return create(tracker, -1, stage);
    }


    /**
     * Unified area-based restoration: collects ALL remembered enemy buildings (from the global fog-ignoring
     * snapshot) and ALL surviving Team.derelict buildings inside [minX..maxX, minY..maxY], sorted once in
     * strict build dependency order (Core -> Power -> Mining -> Production -> Logistics -> Units -> Defense -> Walls).
     * Never blocks the entire plan on partial resource shortage so the bot can rebuild what is affordable right away.
     */
    public static AssistantPlan createForArea(BaseCaptureTracker tracker, int minX, int minY, int maxX, int maxY) {
        int x0 = Math.min(minX, maxX);
        int x1 = Math.max(minX, maxX);
        int y0 = Math.min(minY, maxY);
        int y1 = Math.max(minY, maxY);
        String planTitle = "Восстановление области (" + x0 + "," + y0 + " — " + x1 + "," + y1 + ")";

        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan(planTitle, List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        if (team == null) {
            return new AssistantPlan(planTitle, List.of(), List.of("Команда не определена."), PlanStatus.BLOCKED);
        }

        java.util.LinkedHashMap<Long, CandidateItem> byTile = new java.util.LinkedHashMap<>();
        List<int[]> empty = List.of();

        // 1. Surviving derelict buildings inside rectangle (highest priority: cheap reclaim & repair)
        if (Groups.build != null) {
            for (Building b : Groups.build) {
                if (b == null || b.dead || b.block == null || b.team != Team.derelict) continue;
                int bx = b.tileX(), by = b.tileY();
                if (bx < x0 || bx > x1 || by < y0 || by > y1) continue;
                if (b.block == Blocks.beamTower) continue;
                if (!(b.block instanceof CoreBlock) && !isBuildable(b.block)) continue;
                Block resolved = b.block instanceof CoreBlock ? pickCoreBlock(b.block.name) : b.block;
                if (resolved == null) continue;
                byTile.put(GridPathfinder.pack(bx, by), new CandidateItem(
                    bx, by, resolved, b.rotation & 3, b.config(),
                    true, classifyStage(resolved, bx, by, empty, empty, empty), subOrderFor(resolved)
                ));
            }
        }

        // 2. Remembered enemy buildings inside rectangle (including through fog of war)
        if (tracker != null) {
            for (BuildingSnapshot s : tracker.snapshotInRect(x0, y0, x1, y1)) {
                long k = GridPathfinder.pack(s.x(), s.y());
                if (byTile.containsKey(k)) continue;
                Block resolved = s.blockName() != null && Vars.content != null
                    ? Vars.content.block(s.blockName()) : null;
                if (resolved == null) continue;
                if (resolved == Blocks.beamTower) continue;
                if (resolved instanceof CoreBlock) {
                    resolved = pickCoreBlock(s.blockName());
                    if (resolved == null) continue;
                } else if (!isBuildable(resolved)) {
                    continue;
                }
                Tile t = Vars.world.tile(s.x(), s.y());
                if (t != null && t.build != null && t.build.team == team && t.build.block == resolved
                    && t.build.tileX() == s.x() && t.build.tileY() == s.y()
                    && (!resolved.rotate || (t.build.rotation & 3) == (s.rot() & 3))
                    && java.util.Objects.deepEquals(t.build.config(), s.config())) {
                    continue; // Already rebuilt by ally with matching placement/rotation/config
                }
                byTile.put(k, new CandidateItem(
                    s.x(), s.y(), resolved, s.rot() & 3, s.config(),
                    false, classifyStage(resolved, s.x(), s.y(), empty, empty, empty), subOrderFor(resolved)
                ));
            }
        }

        if (byTile.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("В выделенной области нет запомненных вражеских построек или обломков для восстановления."),
                PlanStatus.BLOCKED);
        }

        List<CandidateItem> sorted = new ArrayList<>(byTile.values());
        sorted.sort(Comparator
            .comparingInt(CandidateItem::subOrder)
            .thenComparingInt(c -> c.derelict() ? 0 : 1)
            .thenComparingInt(CandidateItem::x)
            .thenComparingInt(CandidateItem::y));

        List<PlanStep> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<PlanDependency> dependencies = new ArrayList<>();
        Set<Long> occupied = new HashSet<>();

        int coreStepIndex = -1;
        int reclaimedCount = 0;
        int rebuiltCount = 0;
        int skippedCount = 0;

        for (CandidateItem c : sorted) {
            if (c.block() instanceof CoreBlock) {
                Tile ct = Vars.world.tile(c.x(), c.y());
                boolean coreFreeOrDerelict = ct != null && (ct.build == null || ct.build.team == Team.derelict);
                if (!coreFreeOrDerelict
                    || !Build.validPlaceIgnoreUnits(c.block(), team, c.x(), c.y(), 0, true, true)
                    || overlaps(c.x(), c.y(), c.block().size, occupied)) {
                    skippedCount++;
                    continue;
                }
                markFootprint(c.x(), c.y(), c.block().size, occupied);
                coreStepIndex = steps.size();
                String origCore = (ct != null && ct.build != null && ct.build.block != null) ? ct.build.block.name : null;
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, 0,
                    "Захват ядра «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    ReplacePolicy.CAPTURE_ALLOWED_TARGET, origCore
                ));
                if (c.derelict()) reclaimedCount++;
                else rebuiltCount++;
                continue;
            }

            if (overlaps(c.x(), c.y(), c.block().size, occupied)) {
                skippedCount++;
                continue;
            }
            Tile centerTile = Vars.world.tile(c.x(), c.y());
            boolean hasDerelictOnTile = centerTile != null && centerTile.build != null && centerTile.build.team == Team.derelict;
            if (!c.derelict() && !hasDerelictOnTile && !canRebuildOnBaseTile(c.block(), team, c.x(), c.y(), c.rot())) {
                skippedCount++;
                continue;
            }

            markFootprint(c.x(), c.y(), c.block().size, occupied);
            if (c.derelict()) {
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Захват и ремонт «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config(), ReplacePolicy.RECLAIM_DERELICT, c.block().name
                ));
                reclaimedCount++;
            } else if (hasDerelictOnTile) {
                String origName = centerTile.build.block != null ? centerTile.build.block.name : null;
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Восстановление «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config(), ReplacePolicy.CAPTURE_ALLOWED_TARGET, origName
                ));
                rebuiltCount++;
            } else {
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Восстановление «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config()
                ));
                rebuiltCount++;
            }
        }

        if (steps.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("Все постройки в выделенной области уже заняты или не могут быть размещены."),
                PlanStatus.BLOCKED);
        }

        // Keep area restoration ordered by subOrderFor() without rigid cascading dependencies,
        // so one blocked/unaffordable tile never cancels the rest of the base.
        warnings.add("К захвату/ремонту: " + reclaimedCount + " · к постройке: " + rebuiltCount
            + (skippedCount > 0 ? " · пропущено: " + skippedCount : "") + ".");
        PlanCost cost = PlanCost.calculate(steps, team);
        if (!cost.affordable()) {
            warnings.add(0, "В ядре не хватает ресурсов на всю область — бот построит то, на что хватит.");
        }
        return new AssistantPlan(planTitle, steps, warnings, PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of(), dependencies, true, true);
    }

    public static AssistantPlan create(BaseCaptureTracker tracker, int baseIndex, ReconstructionStage stage) {
        ReconstructionStage activeStage = stage != null ? stage : ReconstructionStage.ALL;
        String planTitle = "Восстановление базы: " + activeStage.title();

        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan(planTitle, List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        if (team == null) {
            return new AssistantPlan(planTitle, List.of(), List.of("Команда не определена."), PlanStatus.BLOCKED);
        }

        CapturedBase targetBase = resolveTargetBase(tracker, baseIndex);
        List<Building> derelictList = collectDerelictBuildings(team, targetBase);
        if (targetBase == null && derelictList.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("Нет разрушенных вражеских ядер или заброшенных построек для захвата."), PlanStatus.BLOCKED);
        }

        List<CandidateItem> allItems = collectCandidates(team, targetBase, derelictList);
        if (allItems.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("Все постройки на месте разрушенной базы уже восстановлены или не открыты в исследованиях."),
                PlanStatus.BLOCKED);
        }

        List<CandidateItem> filtered = new ArrayList<>();
        for (CandidateItem item : allItems) {
            if (activeStage == ReconstructionStage.ALL || item.stage() == activeStage) {
                filtered.add(item);
            }
        }
        if (filtered.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("Для этапа «" + activeStage.title() + "» не осталось невосстановленных построек."),
                PlanStatus.BLOCKED);
        }

        filtered.sort(Comparator
            .comparingInt((CandidateItem c) -> c.stage().order())
            .thenComparingInt(CandidateItem::subOrder)
            .thenComparingInt(c -> c.derelict() ? 0 : 1)
            .thenComparingInt(CandidateItem::x)
            .thenComparingInt(CandidateItem::y));

        List<PlanStep> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<PlanDependency> dependencies = new ArrayList<>();
        Set<Long> occupied = new HashSet<>();

        int coreStepIndex = -1;
        int reclaimedCount = 0;
        int rebuiltCount = 0;

        for (CandidateItem c : filtered) {
            if (c.block() instanceof CoreBlock) {
                Tile ct = Vars.world.tile(c.x(), c.y());
                boolean coreFreeOrDerelict = ct != null && (ct.build == null || ct.build.team == Team.derelict);
                if (!coreFreeOrDerelict
                    || !Build.validPlaceIgnoreUnits(c.block(), team, c.x(), c.y(), 0, true, true)
                    || overlaps(c.x(), c.y(), c.block().size, occupied)) {
                    continue;
                }
                markFootprint(c.x(), c.y(), c.block().size, occupied);
                coreStepIndex = steps.size();
                String origCore = (ct != null && ct.build != null && ct.build.block != null) ? ct.build.block.name : null;
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, 0,
                    "Захват ядра «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    ReplacePolicy.CAPTURE_ALLOWED_TARGET, origCore
                ));
                if (c.derelict()) reclaimedCount++;
                else rebuiltCount++;
                continue;
            }

            if (overlaps(c.x(), c.y(), c.block().size, occupied)) continue;
            Tile centerTile = Vars.world.tile(c.x(), c.y());
            boolean hasDerelictOnTile = centerTile != null && centerTile.build != null && centerTile.build.team == Team.derelict;
            if (!c.derelict() && !hasDerelictOnTile && !canRebuildOnBaseTile(c.block(), team, c.x(), c.y(), c.rot())) continue;

            markFootprint(c.x(), c.y(), c.block().size, occupied);
            if (c.derelict()) {
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Захват и ремонт «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config(), ReplacePolicy.RECLAIM_DERELICT, c.block().name
                ));
                reclaimedCount++;
            } else if (hasDerelictOnTile) {
                String origName = centerTile.build.block != null ? centerTile.build.block.name : null;
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Восстановление «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config(), ReplacePolicy.CAPTURE_ALLOWED_TARGET, origName
                ));
                rebuiltCount++;
            } else {
                steps.add(new PlanStep(
                    c.x(), c.y(), c.block().name, c.rot(),
                    "Восстановление «" + c.block().localizedName + "» · (" + c.x() + ", " + c.y() + ")",
                    c.config()
                ));
                rebuiltCount++;
            }
        }

        if (steps.isEmpty()) {
            return new AssistantPlan(planTitle, List.of(),
                List.of("Все постройки выбранного этапа уже заняты или не могут быть размещены."),
                PlanStatus.BLOCKED);
        }

        // Smart dependency graph: Core -> Power -> Logistics/Sources -> Consumers/Turrets
        if (coreStepIndex >= 0) {
            for (int i = 0; i < steps.size(); i++) {
                if (i != coreStepIndex) {
                    dependencies.add(new PlanDependency(coreStepIndex, i, DependencyType.POWER,
                        "Сначала восстановить ядро захваченной базы"));
                }
            }
        }

        // Auto-link captured core to existing allied power grid if needed (in CORE_AND_POWER or ALL)
        if ((activeStage == ReconstructionStage.CORE_AND_POWER || activeStage == ReconstructionStage.ALL)
            && coreStepIndex >= 0) {
            PlanStep coreStep = steps.get(coreStepIndex);
            Block coreBlk = coreStep.resolveBlock();
            int cSize = coreBlk != null ? coreBlk.size : 4;
            List<PlanStep> gridLink = PowerRouter.routePowerToRect(
                coreStep.x(), coreStep.y(), cSize, team, occupied, steps
            );
            if (!gridLink.isEmpty()) {
                steps.addAll(gridLink);
            }
        }

        int firstPowerIdx = -1;
        for (int i = 0; i < steps.size(); i++) {
            Block b = steps.get(i).resolveBlock();
            if (b instanceof PowerGenerator || b instanceof PowerNode) {
                firstPowerIdx = i;
                break;
            }
        }
        if (firstPowerIdx >= 0) {
            for (int i = 0; i < steps.size(); i++) {
                if (i == firstPowerIdx || i == coreStepIndex) continue;
                Block b = steps.get(i).resolveBlock();
                if (b instanceof Turret || b instanceof GenericCrafter || isUnitBuilding(b) || b instanceof BeamDrill) {
                    dependencies.add(new PlanDependency(firstPowerIdx, i, DependencyType.POWER,
                        "Сначала восстановить питание базы"));
                }
            }
        }

        warnings.add("Этап «" + activeStage.title() + "»: к захвату/ремонту " + reclaimedCount
            + " · к постройке заново " + rebuiltCount + ".");
        PlanCost cost = PlanCost.calculate(steps, team);
        if (!cost.affordable()) {
            warnings.add(0, "В ядре недостаточно ресурсов для этого этапа.");
        }
        PlanStatus status = cost.affordable() ? PlanStatus.WAITING_FOR_CONFIRMATION : PlanStatus.BLOCKED;
        boolean staged = activeStage != ReconstructionStage.ALL;
        return new AssistantPlan(planTitle, steps, warnings, status, cost, List.of(), dependencies, staged);
    }

    public static Map<ReconstructionStage, Integer> countRemainingByStage(BaseCaptureTracker tracker, int baseIndex) {
        EnumMap<ReconstructionStage, Integer> counts = new EnumMap<>(ReconstructionStage.class);
        for (ReconstructionStage st : ReconstructionStage.values()) {
            counts.put(st, 0);
        }
        if (Vars.player == null || Vars.world == null) return counts;
        Team team = Vars.player.team();
        if (team == null) return counts;
        CapturedBase targetBase = resolveTargetBase(tracker, baseIndex);
        List<Building> derelictList = collectDerelictBuildings(team, targetBase);
        List<CandidateItem> items = collectCandidates(team, targetBase, derelictList);
        for (CandidateItem c : items) {
            counts.merge(c.stage(), 1, Integer::sum);
        }
        counts.put(ReconstructionStage.ALL, items.size());
        return counts;
    }

    private static CapturedBase resolveTargetBase(BaseCaptureTracker tracker, int baseIndex) {
        List<CapturedBase> candidates = tracker != null ? tracker.destroyedBases() : List.of();
        if (candidates.isEmpty()) return null;
        if (baseIndex >= 0 && baseIndex < candidates.size()) return candidates.get(baseIndex);
        return candidates.get(candidates.size() - 1);
    }

    private static List<CandidateItem> collectCandidates(
        Team team, CapturedBase targetBase, List<Building> derelictList
    ) {
        List<CandidateItem> raw = new ArrayList<>();
        Set<Long> seenTiles = new HashSet<>();

        // Collect anchor positions for context-aware classification (power gens, turrets, units)
        List<int[]> powerGenPos = new ArrayList<>();
        List<int[]> turretPos = new ArrayList<>();
        List<int[]> unitPos = new ArrayList<>();

        if (targetBase != null) {
            Block coreBlock = pickCoreBlock(targetBase.coreBlockName());
            Tile ct = Vars.world.tile(targetBase.coreX(), targetBase.coreY());
            boolean coreFreeOrDerelict = ct != null && (ct.build == null || ct.build.team == Team.derelict);
            if (coreBlock != null && coreFreeOrDerelict
                && Build.validPlaceIgnoreUnits(coreBlock, team, targetBase.coreX(), targetBase.coreY(), 0, true, true)) {
                long k = GridPathfinder.pack(targetBase.coreX(), targetBase.coreY());
                seenTiles.add(k);
                raw.add(new CandidateItem(
                    targetBase.coreX(), targetBase.coreY(), coreBlock, 0, null,
                    ct != null && ct.build != null, ReconstructionStage.CORE_AND_POWER, 0
                ));
            }
        }

        for (Building b : derelictList) {
            if (b.block == Blocks.beamTower) continue;
            if (!isBuildable(b.block)) continue;
            if (b.block instanceof CoreBlock) continue;
            long k = GridPathfinder.pack(b.tileX(), b.tileY());
            if (!seenTiles.add(k)) continue;
            recordAnchor(b.block, b.tileX(), b.tileY(), powerGenPos, turretPos, unitPos);
            raw.add(new CandidateItem(
                b.tileX(), b.tileY(), b.block, b.rotation & 3, b.config(),
                true, ReconstructionStage.PRODUCTION, 5
            ));
        }

        if (targetBase != null) {
            for (BuildingSnapshot snap : targetBase.buildings()) {
                Block block = Vars.content != null ? Vars.content.block(snap.blockName()) : null;
                if (block == null || block == Blocks.beamTower || !isBuildable(block)) continue;
                if (block instanceof CoreBlock) continue;
                Tile t = Vars.world.tile(snap.x(), snap.y());
                if (t != null && t.build != null && t.build.team == team) continue;
                long k = GridPathfinder.pack(snap.x(), snap.y());
                if (!seenTiles.add(k)) continue;
                boolean hasDerelict = t != null && t.build != null && t.build.team == Team.derelict;
                if (!hasDerelict && !canRebuildOnBaseTile(block, team, snap.x(), snap.y(), snap.rot())) continue;
                recordAnchor(block, snap.x(), snap.y(), powerGenPos, turretPos, unitPos);
                raw.add(new CandidateItem(
                    snap.x(), snap.y(), block, snap.rot(), snap.config(),
                    false, ReconstructionStage.PRODUCTION, 5
                ));
            }
        }

        List<CandidateItem> classified = new ArrayList<>(raw.size());
        for (CandidateItem c : raw) {
            if (c.block() instanceof CoreBlock) {
                classified.add(c);
                continue;
            }
            ReconstructionStage st = classifyStage(c.block(), c.x(), c.y(), powerGenPos, turretPos, unitPos);
            int sub = subOrderFor(c.block());
            classified.add(new CandidateItem(c.x(), c.y(), c.block(), c.rot(), c.config(), c.derelict(), st, sub));
        }
        return classified;
    }

    private static void recordAnchor(
        Block b, int x, int y,
        List<int[]> powerGenPos, List<int[]> turretPos, List<int[]> unitPos
    ) {
        if (b instanceof PowerGenerator) powerGenPos.add(new int[]{x, y});
        else if (b instanceof Turret) turretPos.add(new int[]{x, y});
        else if (isUnitBuilding(b)) unitPos.add(new int[]{x, y});
    }

    private static ReconstructionStage classifyStage(
        Block b, int x, int y,
        List<int[]> powerGenPos, List<int[]> turretPos, List<int[]> unitPos
    ) {
        if (b instanceof CoreBlock || b instanceof PowerGenerator || b instanceof PowerNode) {
            return ReconstructionStage.CORE_AND_POWER;
        }
        if (b instanceof Wall || b instanceof Door || b instanceof ShieldWall) {
            return ReconstructionStage.WALLS;
        }
        if (b instanceof Turret || b instanceof ForceProjector || b instanceof MendProjector || b instanceof Radar || b instanceof ShockwaveTower) {
            return ReconstructionStage.DEFENSE_TURRETS;
        }
        if (b instanceof RegenProjector) {
            return isNearAny(x, y, turretPos, 12.0) ? ReconstructionStage.DEFENSE_TURRETS : ReconstructionStage.UNITS;
        }
        if (isUnitBuilding(b)) {
            return ReconstructionStage.UNITS;
        }
        if (b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter) {
            return ReconstructionStage.MINING_AND_LOGISTICS;
        }

        boolean isPipeOrPump = b instanceof Pump || b instanceof Conduit || b instanceof LiquidBridge
            || b instanceof DirectionLiquidBridge || b instanceof LiquidRouter;
        boolean isDuct = isItemLogistics(b);
        boolean isHeat = b instanceof HeatProducer || b instanceof HeatConductor;
        if ((isPipeOrPump || isHeat || b instanceof GenericCrafter) && isNearAny(x, y, powerGenPos, 9.0)) {
            return ReconstructionStage.CORE_AND_POWER;
        }
        if ((isPipeOrPump || isDuct) && isNearAny(x, y, turretPos, 10.0) && !isNearAny(x, y, unitPos, 7.0)) {
            return ReconstructionStage.DEFENSE_TURRETS;
        }
        if ((isPipeOrPump || isDuct) && isNearAny(x, y, unitPos, 12.0)) {
            return ReconstructionStage.UNITS;
        }
        if (isPipeOrPump || isDuct) {
            return ReconstructionStage.MINING_AND_LOGISTICS;
        }
        return ReconstructionStage.PRODUCTION;
    }

    private static boolean isUnitBuilding(Block b) {
        return b instanceof UnitFactory
            || b instanceof Reconstructor
            || b instanceof UnitAssembler
            || b instanceof UnitAssemblerModule
            || b instanceof Constructor
            || b instanceof PayloadConveyor
            || b instanceof PayloadRouter
            || b instanceof PayloadMassDriver
            || b instanceof PayloadLoader
            || b instanceof PayloadUnloader
            || b instanceof RepairTower
            || b instanceof RepairTurret
            || b instanceof RegenProjector;
    }

    private static boolean isItemLogistics(Block b) {
        return b instanceof Duct
            || b instanceof DuctBridge
            || b instanceof DuctRouter
            || b instanceof Conveyor
            || b instanceof Router
            || b instanceof Junction
            || b instanceof OverflowDuct
            || b instanceof OverflowGate
            || b instanceof Sorter
            || b instanceof Unloader
            || b instanceof MassDriver
            || b instanceof ItemBridge;
    }

    private static int subOrderFor(Block b) {
        if (b instanceof CoreBlock) return 0;
        if (b instanceof PowerGenerator) return 1;
        if (b instanceof PowerNode) return 2;
        if (b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter || b instanceof Pump) return 3;
        if (b instanceof HeatProducer || b instanceof HeatConductor || b instanceof GenericCrafter) return 4;
        if (isItemLogistics(b) || b instanceof Conduit || b instanceof LiquidBridge
            || b instanceof DirectionLiquidBridge || b instanceof LiquidRouter) return 5;
        if (b instanceof Constructor || b instanceof UnitFactory || b instanceof PayloadConveyor
            || b instanceof PayloadRouter || b instanceof PayloadLoader || b instanceof PayloadUnloader
            || b instanceof PayloadMassDriver) return 6;
        if (b instanceof Reconstructor || b instanceof UnitAssemblerModule || b instanceof UnitAssembler) return 7;
        if (b instanceof Turret || b instanceof ForceProjector || b instanceof MendProjector
            || b instanceof RegenProjector || b instanceof Radar || b instanceof ShockwaveTower) return 8;
        return 9;
    }

    private static boolean isNearAny(int x, int y, List<int[]> anchors, double maxDist) {
        for (int[] a : anchors) {
            if (Math.hypot(x - a[0], y - a[1]) <= maxDist) return true;
        }
        return false;
    }

    private static Block pickCoreBlock(String originalName) {
        if (Vars.content != null && originalName != null) {
            Block orig = Vars.content.block(originalName);
            if (orig instanceof CoreBlock && orig.unlockedNow() && orig.environmentBuildable()) {
                return orig;
            }
        }
        if (Blocks.coreBastion != null && Blocks.coreBastion.unlockedNow() && Blocks.coreBastion.environmentBuildable()) {
            return Blocks.coreBastion;
        }
        return null;
    }

    private static List<Building> collectDerelictBuildings(Team allyTeam, CapturedBase base) {
        List<Building> list = new ArrayList<>();
        if (Groups.build == null) return list;
        for (Building b : Groups.build) {
            if (b == null || b.dead || b.block == null || b.team != Team.derelict) continue;
            if (b.block == Blocks.beamTower || !isBuildable(b.block)) continue;
            if (!FogHelper.isDiscovered(allyTeam, b.tileX(), b.tileY())) continue;
            if (base != null
                && Math.hypot(b.tileX() - base.coreX(), b.tileY() - base.coreY()) > BaseCaptureTracker.BASE_SCAN_RADIUS + 4) {
                continue;
            }
            list.add(b);
        }
        return list;
    }

    private static boolean canRebuildOnBaseTile(Block block, Team team, int x, int y, int rot) {
        if (block == null || team == null || Vars.world == null) return false;
        int off = block.sizeOffset;
        for (int dx = 0; dx < block.size; dx++) {
            for (int dy = 0; dy < block.size; dy++) {
                Tile t = Vars.world.tile(x + off + dx, y + off + dy);
                if (t == null) return false;
                if (t.build != null && t.build.team != Team.derelict) return false;
                Block tb = t.block();
                if (tb != Blocks.air && !tb.alwaysReplace && (t.build == null || t.build.team != Team.derelict)) {
                    return false;
                }
                if (!block.floating && !block.placeableLiquid && !block.requiresWater
                    && (t.floor() == null || !t.floor().placeableOn || t.floor().isDeep())) {
                    return false;
                }
            }
        }
        return Build.validPlaceIgnoreUnits(block, team, x, y, rot, true, true);
    }

    private static boolean overlaps(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int x = cx + off; x < cx + off + size; x++) {
            for (int y = cy + off; y < cy + off + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int x = cx + off; x < cx + off + size; x++) {
            for (int y = cy + off; y < cy + off + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    private static boolean isBuildable(Block b) {
        return b != null
            && b.unlockedNow()
            && b.environmentBuildable()
            && (Vars.state == null || Vars.state.rules == null || !Vars.state.rules.bannedBlocks.contains(b));
    }
}
