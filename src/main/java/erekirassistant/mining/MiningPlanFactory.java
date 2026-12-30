package erekirassistant.mining;

import arc.math.geom.Geometry;
import erekirassistant.defense.MiningThreatAdvisor;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.LiquidRouter;
import erekirassistant.logistics.LiquidThroughputPlanner;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.production.IndustryClusterPlanner;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.planning.ReplacePolicy;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds unified mining systems per deposit:
 * - Packs drills on the deposit via DrillPacker + DepositScanner.
 * - Routes ONE shared conveyor trunk per deposit/resource to the proper destination
 *   (Core for ores, Silicon Arc Furnace for sand — never sending sand to Core).
 * - Shares power nodes across the deposit and taps existing graphite lines via DuctRouter when building a furnace.
 */
public final class MiningPlanFactory {
    private static final String OPTIMIZER_SETTINGS_KEY = "erekir-assistant-variant-optimizer";
    private static final String DISABLED_DRILLS_SETTINGS_KEY = "erekir-assistant-disabled-drills";
    private static volatile boolean optimizerEnabled = false;
    private static final Set<String> disabledDrills = java.util.Collections.synchronizedSet(new HashSet<>());
    private static volatile boolean disabledDrillsLoaded = false;

    private static final String[] BASIC_DRILL_NAMES = {
        "plasma-bore", "cliff-crusher", "impact-drill"
    };
    private static final String[] TOP_DRILL_NAMES = {
        "large-plasma-bore", "large-cliff-crusher", "eruption-drill"
    };

    private MiningPlanFactory() {}

    private static void ensureDrillPrefsLoaded() {
        if (disabledDrillsLoaded) return;
        disabledDrillsLoaded = true;
        if (arc.Core.settings != null) {
            String raw = arc.Core.settings.getString(DISABLED_DRILLS_SETTINGS_KEY, "");
            if (raw != null && !raw.isBlank()) {
                for (String token : raw.split(",")) {
                    String trimmed = token.trim();
                    if (!trimmed.isEmpty()) disabledDrills.add(trimmed);
                }
            }
        }
    }

    private static void saveDrillPrefs() {
        if (arc.Core.settings != null) {
            synchronized (disabledDrills) {
                arc.Core.settings.put(DISABLED_DRILLS_SETTINGS_KEY, String.join(",", disabledDrills));
            }
        }
    }

    public static boolean isDrillEnabled(String blockName) {
        if (blockName == null || blockName.isEmpty()) return false;
        ensureDrillPrefsLoaded();
        return !disabledDrills.contains(blockName);
    }

    public static boolean isDrillEnabled(Block block) {
        return block != null && isDrillEnabled(block.name);
    }

    public static void setDrillEnabled(String blockName, boolean enabled) {
        if (blockName == null || blockName.isEmpty()) return;
        ensureDrillPrefsLoaded();
        if (enabled) disabledDrills.remove(blockName);
        else disabledDrills.add(blockName);
        saveDrillPrefs();
    }

    public static boolean toggleDrill(String blockName) {
        boolean next = !isDrillEnabled(blockName);
        setDrillEnabled(blockName, next);
        return next;
    }

    public static void applyDrillPresetAll() {
        ensureDrillPrefsLoaded();
        disabledDrills.clear();
        saveDrillPrefs();
    }

    public static void applyDrillPresetBasic() {
        ensureDrillPrefsLoaded();
        disabledDrills.clear();
        for (String name : TOP_DRILL_NAMES) disabledDrills.add(name);
        saveDrillPrefs();
    }

    public static void applyDrillPresetTop() {
        ensureDrillPrefsLoaded();
        disabledDrills.clear();
        for (String name : BASIC_DRILL_NAMES) disabledDrills.add(name);
        saveDrillPrefs();
    }

    public static String getActiveDrillPreset() {
        ensureDrillPrefsLoaded();
        if (disabledDrills.isEmpty()) return "all";
        boolean allTopOff = true;
        boolean anyBasicOn = false;
        for (String n : TOP_DRILL_NAMES) if (!disabledDrills.contains(n)) allTopOff = false;
        for (String n : BASIC_DRILL_NAMES) if (!disabledDrills.contains(n)) anyBasicOn = true;
        if (allTopOff && anyBasicOn) {
            boolean allBasicOn = true;
            for (String n : BASIC_DRILL_NAMES) if (disabledDrills.contains(n)) allBasicOn = false;
            if (allBasicOn) return "basic";
        }
        boolean allBasicOff = true;
        boolean allTopOn = true;
        for (String n : BASIC_DRILL_NAMES) if (!disabledDrills.contains(n)) allBasicOff = false;
        for (String n : TOP_DRILL_NAMES) if (disabledDrills.contains(n)) allTopOn = false;
        if (allBasicOff && allTopOn) return "top";
        return "custom";
    }

    public static boolean isOptimizerEnabled() {
        if (arc.Core.settings != null) {
            return arc.Core.settings.getBool(OPTIMIZER_SETTINGS_KEY, optimizerEnabled);
        }
        return optimizerEnabled;
    }

    public static void setOptimizerEnabled(boolean enabled) {
        optimizerEnabled = enabled;
        if (arc.Core.settings != null) {
            arc.Core.settings.put(OPTIMIZER_SETTINGS_KEY, enabled);
        }
    }

    public static boolean toggleOptimizer() {
        boolean next = !isOptimizerEnabled();
        setOptimizerEnabled(next);
        return next;
    }

    public static AssistantPlan create() {
        return create(null, 3, false);
    }

    public static AssistantPlan createAt(int targetX, int targetY, int maxDrills, boolean autoConnect) {
        return createInternal(null, maxDrills, autoConnect, targetX, targetY);
    }

    /** Mines sand at the selected map location and distributes it evenly across nearby furnaces. */
    public static AssistantPlan createSandToFurnacesAt(int targetX, int targetY, int maxDrills, boolean autoConnect) {
        return createInternal(Items.sand, maxDrills, autoConnect, targetX, targetY);
    }

    public static AssistantPlan create(Item filterItem, int maxDrills, boolean autoConnect) {
        return createInternal(filterItem, maxDrills, autoConnect, -1, -1);
    }

    private static AssistantPlan createInternal(Item filterItem, int maxDrills, boolean autoConnect, int targetX, int targetY) {
        if (IndustryClusterPlanner.isCraftedItem(filterItem)) {
            return IndustryClusterPlanner.createPlan(filterItem, maxDrills, autoConnect);
        }
        Team team = Vars.player != null ? Vars.player.team() : null;
        String titleSuffix = filterItem != null ? " (" + filterItem.localizedName + ")" : "";
        if (team == null) {
            return new AssistantPlan("Развитие добычи" + titleSuffix, List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        Set<Long> occupiedTiles = new HashSet<>(SafeBuild.protectedTiles(team));
        WorldTerrain terrain = new WorldTerrain(team, occupiedTiles);
        List<OreDeposit> allDeposits = DepositScanner.scan(terrain);

        List<OreDeposit> deposits = new ArrayList<>();
        for (OreDeposit dep : allDeposits) {
            Item item = WorldTerrain.itemFromId(dep.ore());
            if (item == null) continue;
            if (filterItem != null && item != filterItem) continue;
            if (dep.freeCount(terrain) <= 0) continue;
            deposits.add(dep);
        }

        if (deposits.isEmpty()) {
            return new AssistantPlan("Развитие добычи" + titleSuffix, List.of(),
                List.of("Свободных неразработанных месторождений не найдено (уже добываемые участки исключены)."),
                PlanStatus.BLOCKED);
        }

        CoreBuild core = team.core();
        int refX = core != null ? core.tileX() : (Vars.player != null ? Vars.player.tileX() : 0);
        int refY = core != null ? core.tileY() : (Vars.player != null ? Vars.player.tileY() : 0);

        if (targetX >= 0 && targetY >= 0) {
            deposits.removeIf(d -> d.minDistanceTo(targetX, targetY) > 18.0);
            deposits.sort(Comparator.comparingDouble(d -> d.minDistanceTo(targetX, targetY)));
            if (deposits.size() > 1) {
                deposits = new ArrayList<>(deposits.subList(0, 1));
            }
        } else if (filterItem == null) {
            Set<Item> alreadyMinedItems = detectActiveMinedItems(team);
            deposits.sort(Comparator
                .comparingInt((OreDeposit d) -> {
                    Item it = WorldTerrain.itemFromId(d.ore());
                    if (it == Items.sand) return 2; // never treat sand as core-scarce resource
                    if (core != null && it != null && core.items.get(it) >= core.storageCapacity) return 3;
                    return (core != null && it != null && core.items.get(it) < 150) ? 0 : 1;
                })
                .thenComparingInt(d -> {
                    Item it = WorldTerrain.itemFromId(d.ore());
                    return (core != null && it != null) ? core.items.get(it) : 0;
                })
                .thenComparingInt(d -> {
                    Item it = WorldTerrain.itemFromId(d.ore());
                    return (it != null && alreadyMinedItems.contains(it)) ? 1 : 0;
                })
                .thenComparingInt(d -> {
                    boolean tightPower = PowerAuditor.needsMorePower(team, 120f);
                    if (tightPower && d.kind() == OreDeposit.Kind.FLOOR) return 1;
                    return 0;
                })
                .thenComparingDouble(d -> MiningThreatAdvisor.threatPenalty((int) Math.round(d.centerX()), (int) Math.round(d.centerY()), team)
                    + distToNearestCore(d.centerX(), d.centerY(), team, refX, refY)));
        } else {
            WorldTerrain sortTerrain = new WorldTerrain(team, occupiedTiles);
            deposits.sort(Comparator.comparingDouble((OreDeposit d) -> {
                double threat = MiningThreatAdvisor.threatPenalty((int) Math.round(d.centerX()), (int) Math.round(d.centerY()), team);
                double dist = distToNearestCore(d.centerX(), d.centerY(), team, refX, refY);
                int free = Math.max(1, Math.min(d.freeMiningFaces(sortTerrain), 24));
                String drillName;
                double perUnitRate;
                int tilesPerDrill;
                if (d.kind() == OreDeposit.Kind.WALL) {
                    drillName = Blocks.plasmaBore.name;
                    perUnitRate = 0.375;
                    tilesPerDrill = 2;
                } else if (d.kind() == OreDeposit.Kind.CRUSH) {
                    drillName = Blocks.cliffCrusher.name;
                    perUnitRate = 0.545;
                    tilesPerDrill = 2;
                } else {
                    drillName = Blocks.impactDrill.name;
                    perUnitRate = (filterItem == Items.beryllium) ? 0.1667 : 0.0833;
                    tilesPerDrill = 16;
                }
                int estDrills = Math.max(1, Math.min(6, (int) Math.ceil((double) free / tilesPerDrill)));
                double estRate = DrillSpec.effectiveRatePerSec(drillName, perUnitRate, free, false);
                return -scoreDepositSystem(estRate, dist, estDrills, threat);
            }));
        }

        List<DrillSpec> specs = buildAvailableSpecs();
        if (specs.isEmpty()) {
            boolean allDisabled = true;
            for (String n : BASIC_DRILL_NAMES) if (isDrillEnabled(n)) allDisabled = false;
            for (String n : TOP_DRILL_NAMES) if (isDrillEnabled(n)) allDisabled = false;
            String msg = allDisabled
                ? "Все буры отключены — включите хотя бы один в «Настройке развития ресурсов»."
                : "Нет открытых и доступных буров среди выбранных.";
            return new AssistantPlan("Развитие добычи" + titleSuffix, List.of(),
                List.of(msg), PlanStatus.BLOCKED);
        }

        List<PlanStep> fullSteps = new ArrayList<>();
        List<PlanDependency> fullDependencies = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (filterItem == null && detectSandBottleneck(team)) {
            warnings.add("Обнаружен дефицит песка для текущих кремниевых печей — стоит расширить Cliff Crusher на мягких песчаных стенах.");
        }
        DuctThroughputPlanner ductPlanner = new DuctThroughputPlanner();
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();

        List<Object[]> plannedAnchors = new ArrayList<>();
        int drillsPlaced = 0;

        for (OreDeposit dep : deposits) {
            if (drillsPlaced >= maxDrills) break;
            Item item = WorldTerrain.itemFromId(dep.ore());
            if (item == null) continue;

            CoreBuild anchorCore = findNearestCore(dep.centerX(), dep.centerY(), team, core);
            int anchorX = anchorCore != null ? anchorCore.tileX() : refX;
            int anchorY = anchorCore != null ? anchorCore.tileY() : refY;

            // Sand must NEVER be routed to the core — only to a Silicon Arc Furnace.
            int destX = anchorX;
            int destY = anchorY;
            int destSize = anchorCore != null ? anchorCore.block.size : 4;
            String destLabel = "Вывод " + item.localizedName;

            OreDeposit packDep = (targetX >= 0 && targetY >= 0 && dep.count() > 20)
                ? dep.nearTarget(targetX, targetY, 16.0)
                : dep;
            double sandAnchorX = targetX >= 0 ? targetX : packDep.centerX();
            double sandAnchorY = targetY >= 0 ? targetY : packDep.centerY();

            boolean skipOutputToCore = false;
            List<Building> sandConsumers = List.of();
            if (item == Items.sand) {
                sandConsumers = autoConnect ? findSandConsumerCluster(sandAnchorX, sandAnchorY, team) : List.of();
                if (!sandConsumers.isEmpty()) {
                    Building existingTarget = sandConsumers.get(0);
                    destX = existingTarget.tileX();
                    destY = existingTarget.tileY();
                    destSize = existingTarget.block.size;
                    destLabel = existingTarget.block == Blocks.phaseSynthesizer
                        ? "Песок в фазовый синтезатор"
                        : (sandConsumers.size() > 1 ? "Песок поровну в печи" : "Песок в систему печек");
                } else {
                    skipOutputToCore = true;
                    if (autoConnect) {
                        warnings.add("Песок не подключается к ядру — постройте кремниевую печь и используйте «Подключить к ядру».");
                    }
                }
            }

            List<DrillSpec> orderedSpecs = orderSpecsForDeposit(specs, dep, terrain, team, team.core());
            DrillSpec chosenSpec = null;
            DrillPacker.Packing chosenPacking = null;
            int remaining = maxDrills - drillsPlaced;

            if (isOptimizerEnabled() && remaining > 0) {
                MiningLayoutOptimizer.VariantResult opt = MiningLayoutOptimizer.optimizeDeposit(
                    terrain, packDep, orderedSpecs, occupiedTiles, remaining, destX, destY, team.core());
                if ((opt == null || opt.drills().isEmpty()) && packDep != dep) {
                    opt = MiningLayoutOptimizer.optimizeDeposit(
                        terrain, dep, orderedSpecs, occupiedTiles, remaining, destX, destY, team.core());
                }
                if (opt != null && !opt.drills().isEmpty()) {
                    chosenSpec = opt.drills().get(0).spec();
                    chosenPacking = new DrillPacker.Packing(opt.drills(), opt.reserved());
                    warnings.add(opt.description());
                }
            }

            if (chosenPacking == null) {
                for (DrillSpec spec : orderedSpecs) {
                    if (remaining <= 0) break;
                    DrillPacker.Packing packing = DrillPacker.pack(
                        terrain, packDep, spec, occupiedTiles, remaining, destX, destY);
                    if (packing.placed().isEmpty() && packDep != dep) {
                        packing = DrillPacker.pack(
                            terrain, dep, spec, occupiedTiles, remaining, destX, destY);
                    }
                    if (packing.placed().isEmpty()) continue;
                    if (chosenPacking == null || packing.totalRate() > chosenPacking.totalRate() + 0.15) {
                        chosenSpec = spec;
                        chosenPacking = packing;
                    }
                    // When the first preferred spec in orderedSpecs already fits (e.g. basic drill on early game),
                    // do not keep searching just to replace it with a more expensive larger drill.
                    if (chosenSpec == orderedSpecs.get(0) && chosenPacking.placed().size() >= 1) {
                        break;
                    }
                    if (chosenPacking.placed().size() >= Math.min(2, remaining)
                        && (chosenSpec.size <= 2 || chosenPacking.totalRate() >= 5.0)) {
                        break;
                    }
                }
            }
            if (chosenPacking != null && chosenSpec != null) {
                DrillSpec spec = chosenSpec;
                DrillPacker.Packing packing = chosenPacking;

                occupiedTiles.addAll(packing.reserved());
                Block block = (Block) spec.block;

                List<Integer> depositDrillSteps = new ArrayList<>();
                List<DrillPacker.Placed> connectedPlaced = new ArrayList<>();
                for (DrillPacker.Placed p : packing.placed()) {
                    Block pBlock = (p.spec().block instanceof Block b) ? b : block;
                    String kindLabel = switch (dep.kind()) {
                        case WALL -> "стенная руда";
                        case CRUSH -> "песчаная стена";
                        case FLOOR -> "напольная руда";
                    };
                    String purpose = pBlock.localizedName
                        + " для «" + item.localizedName + "» (" + kindLabel + ")"
                        + " · позиция (" + p.x() + ", " + p.y() + ")"
                        + " · охват: " + p.coverage();

                    int drillStart = fullSteps.size();
                    Set<Long> preDrillOcc = new HashSet<>(occupiedTiles);
                    LiquidThroughputPlanner.Snapshot preDrillLiq = liquidPlanner != null ? liquidPlanner.snapshot() : null;
                    fullSteps.add(new PlanStep(p.x(), p.y(), pBlock.name, p.rot(), purpose));
                    int drillStep = fullSteps.size() - 1;

                    boolean drillLiquidsOk = true;
                    if (autoConnect && core != null) {
                        int liquidStart = fullSteps.size();
                        drillLiquidsOk = routeDrillLiquids(pBlock, p.x(), p.y(), team, occupiedTiles, liquidPlanner, fullSteps, warnings);
                        if (drillLiquidsOk) {
                            addPrerequisiteRange(fullDependencies, liquidStart, fullSteps.size(), drillStep,
                                DependencyType.LIQUID, "Подвести необходимые жидкости к буру");
                        }
                    } else if (pBlock == Blocks.impactDrill) {
                        warnings.add("«" + pBlock.localizedName + "» требует воду — подключите его командой «Подключить к ядру».");
                    } else if (pBlock == Blocks.largePlasmaBore
                        || pBlock == Blocks.largeCliffCrusher
                        || pBlock == Blocks.eruptionDrill) {
                        warnings.add("«" + pBlock.localizedName + "» требует водород — подключите его командой «Подключить к ядру».");
                    }

                    if (!drillLiquidsOk) {
                        while (fullSteps.size() > drillStart) fullSteps.remove(fullSteps.size() - 1);
                        occupiedTiles.clear();
                        occupiedTiles.addAll(preDrillOcc);
                        if (liquidPlanner != null && preDrillLiq != null) liquidPlanner.restore(preDrillLiq);
                        continue;
                    }
                    depositDrillSteps.add(drillStep);
                    connectedPlaced.add(p);
                    drillsPlaced++;
                }

                if (!connectedPlaced.isEmpty() && autoConnect && (core != null || item == Items.sand) && !skipOutputToCore) {
                    int outputStart = fullSteps.size();
                    List<PlanStep> depositDucts;
                    if (item == Items.sand && sandConsumers.size() >= 2) {
                        depositDucts = routeSandBalancedToConsumers(
                            connectedPlaced, block, sandConsumers, team, occupiedTiles, ductPlanner, warnings
                        );
                        if (depositDucts.isEmpty()) {
                            depositDucts = ductPlanner.routeDepositToTarget(
                                connectedPlaced, block, item,
                                destX, destY, destSize,
                                team, occupiedTiles, destLabel
                            );
                        }
                    } else {
                        depositDucts = ductPlanner.routeDepositToTarget(
                            connectedPlaced, block, item,
                            destX, destY, destSize,
                            team, occupiedTiles, destLabel
                        );
                    }
                    if (depositDucts.isEmpty()) {
                        warnings.add("Не удалось проложить единый дакт от месторождения «"
                            + item.localizedName + "» к цели.");
                    } else {
                        fullSteps.addAll(depositDucts);
                        for (int drillStep : depositDrillSteps) {
                            addDependentRange(fullDependencies, drillStep, outputStart, fullSteps.size(),
                                DependencyType.OUTPUT, "Отвод добытого ресурса после размещения бура");
                        }
                    }

                }
                if (autoConnect && core != null) {
                    for (int di = 0; di < packing.placed().size(); di++) {
                        DrillPacker.Placed p = packing.placed().get(di);
                        Block pBlock = (p.spec().block instanceof Block b) ? b : block;
                        int drillStep = depositDrillSteps.get(di);
                        if (pBlock.hasPower && pBlock.consPower != null) {
                            int powerStart = fullSteps.size();
                            if (PowerAuditor.needsLocalPower(p.x(), p.y(), team, 1.5f, fullSteps)) {
                                fullSteps.addAll(PowerAuditor.planPowerSource(p.x(), p.y(), team, occupiedTiles));
                            }
                            fullSteps.addAll(PowerRouter.routePowerToRect(
                                p.x(), p.y(), pBlock.size, team, occupiedTiles, fullSteps));
                            addPrerequisiteRange(fullDependencies, powerStart, fullSteps.size(), drillStep,
                                DependencyType.POWER, "Подготовить питание бура до его запуска");
                        }
                    }

                    DrillPacker.Placed anchor = packing.placed().get(0);
                    plannedAnchors.add(new Object[]{block, anchor.x(), anchor.y(), item});
                }
            }
        }

        // Do not auto-build turrets or walls around drills; player configures defense separately.

        if (drillsPlaced == 0) {
            String msg = "Свободные месторождения найдены, но для них нет открытых буров или безопасных площадок с выходом.";
            return new AssistantPlan("Развитие добычи" + titleSuffix, List.of(), List.of(msg), PlanStatus.BLOCKED);
        }

        if (!autoConnect) {
            warnings.add("При необходимости подключите построенные буры командой «Подключить к ядру».");
        }

        PlanCost fullCost = PlanCost.calculate(fullSteps, team);
        if (fullCost.affordable()) {
            return new AssistantPlan(
                "Развитие добычи" + titleSuffix,
                fullSteps,
                warnings,
                PlanStatus.WAITING_FOR_CONFIRMATION,
                fullCost,
                List.of(),
                fullDependencies
            );
        }

        List<AssistantPlan> alternatives = buildAlternatives(fullSteps, team);
        warnings.add(0, "В ядре недостаточно ресурсов для полного плана.");
        return new AssistantPlan(
            "Развитие добычи" + titleSuffix + " (полный план)",
            fullSteps,
            warnings,
            PlanStatus.BLOCKED,
            fullCost,
            alternatives,
            fullDependencies
        );
    }

    static void addPrerequisiteRange(List<PlanDependency> edges, int start, int end,
                                             int dependent, DependencyType type, String description) {
        for (int i = start; i < end; i++) {
            if (i != dependent) edges.add(new PlanDependency(i, dependent, type, description));
        }
    }

    static void addDependentRange(List<PlanDependency> edges, int prerequisite,
                                          int start, int end, DependencyType type, String description) {
        for (int i = start; i < end; i++) {
            if (i != prerequisite) edges.add(new PlanDependency(prerequisite, i, type, description));
        }
    }

    /**
     * Connects a missing raw-item input to an already-placed player building (e.g. SiliconArcFurnace):
     * first tries tapping a rich existing duct via DuctRouter, otherwise builds up to drillBudget drills/crushers
     * on the nearest free ore deposit and routes them directly into the building.
     */
    public static boolean wireMissingInputToBuilding(
        Item inputItem, int fx, int fy, int fSize, int drillBudget,
        Team team, Set<Long> occupied, DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner, List<PlanStep> steps, List<String> warnings
    ) {
        if (inputItem == null || team == null || Vars.world == null) return false;
        WorldTerrain terrain = new WorldTerrain(team, occupied);
        List<OreDeposit> allDeposits = DepositScanner.scan(terrain);
        List<DrillSpec> specs = buildAvailableSpecs();
        int before = steps.size();
        wireInputToFactory(
            inputItem, fx, fy, fSize, drillBudget,
            terrain, allDeposits, specs, team, occupied, ductPlanner, liquidPlanner, steps, warnings
        );
        return steps.size() > before;
    }

    private static void wireInputToFactory(
        Item inputItem, int fx, int fy, int fSize, int drillBudget,
        WorldTerrain terrain, List<OreDeposit> allDeposits, List<DrillSpec> specs,
        Team team, Set<Long> occupied, DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner, List<PlanStep> steps, List<String> warnings
    ) {
        List<PlanStep> tapped = ductPlanner.tapExistingItemLine(
            inputItem, fx, fy, fSize, team, occupied, steps, inputItem.localizedName + " в завод"
        );
        if (!tapped.isEmpty()) {
            steps.addAll(tapped);
            return;
        }
        List<OreDeposit> matchingDeps = new ArrayList<>();
        for (OreDeposit d : allDeposits) {
            if (WorldTerrain.itemFromId(d.ore()) == inputItem && d.freeCount(terrain) > 0) {
                matchingDeps.add(d);
            }
        }
        matchingDeps.sort(java.util.Comparator.comparingDouble(d -> Math.hypot(d.centerX() - fx, d.centerY() - fy)));
        int depTries = Math.min(4, matchingDeps.size());
        for (int di = 0; di < depTries; di++) {
            OreDeposit dep = matchingDeps.get(di);
            List<DrillSpec> orderedSpecs = orderSpecsForDeposit(specs, dep, terrain, team, team.core());
            List<DrillPacker.Packing> candidatePackings = new ArrayList<>();
            if (isOptimizerEnabled() && drillBudget > 0) {
                MiningLayoutOptimizer.VariantResult opt = MiningLayoutOptimizer.optimizeDeposit(
                    terrain, dep, orderedSpecs, occupied, Math.min(2, drillBudget), fx, fy, team.core());
                if (opt != null && !opt.drills().isEmpty()) {
                    candidatePackings.add(new DrillPacker.Packing(opt.drills(), opt.reserved()));
                }
            }
            for (DrillSpec spec : orderedSpecs) {
                DrillPacker.Packing packed = DrillPacker.pack(
                    terrain, dep, spec, occupied, Math.min(2, drillBudget), fx, fy);
                if (!packed.placed().isEmpty()) {
                    candidatePackings.add(packed);
                }
            }
            List<String> candidateWarnings = new ArrayList<>();
            for (DrillPacker.Packing packing : candidatePackings) {
                DrillSpec spec = packing.placed().get(0).spec();
                if (packing.placed().isEmpty()) continue;
                Set<Long> tempOcc = new HashSet<>(occupied);
                tempOcc.addAll(packing.reserved());
                LiquidThroughputPlanner.Snapshot liqSnap = liquidPlanner != null ? liquidPlanner.snapshot() : null;
                List<PlanStep> localDrillSteps = new ArrayList<>();
                List<PlanStep> combinedSteps = new ArrayList<>(steps);
                List<String> localWarn = new ArrayList<>();
                Block block = (Block) spec.block;
                boolean drillPowerOk = true;
                boolean drillLiquidsOk = true;
                for (DrillPacker.Placed p : packing.placed()) {
                    PlanStep ds = new PlanStep(p.x(), p.y(), block.name, p.rot(),
                        block.localizedName + " для «" + inputItem.localizedName + "» (" + p.x() + ", " + p.y() + ")");
                    localDrillSteps.add(ds);
                    combinedSteps.add(ds);
                    if (block.hasPower && block.consPower != null) {
                        if (PowerAuditor.needsLocalPower(p.x(), p.y(), team, block.consPower.usage, combinedSteps)) {
                            List<PlanStep> lg = PowerAuditor.planPowerSource(p.x(), p.y(), team, tempOcc, combinedSteps);
                            localDrillSteps.addAll(lg);
                            combinedSteps.addAll(lg);
                        }
                        List<PlanStep> ps = PowerRouter.routePowerToRect(p.x(), p.y(), block.size, team, tempOcc, combinedSteps);
                        if (ps.isEmpty() && !PowerRouter.isNearExistingPower(p.x(), p.y(), block.size, team, combinedSteps)) {
                            drillPowerOk = false;
                        }
                        localDrillSteps.addAll(ps);
                        combinedSteps.addAll(ps);
                    }
                    if (!routeDrillLiquids(block, p.x(), p.y(), team, tempOcc, liquidPlanner, localDrillSteps, localWarn)) {
                        drillLiquidsOk = false;
                    }
                }
                List<PlanStep> ducts = (drillPowerOk && drillLiquidsOk) ? ductPlanner.routeDepositToTarget(
                    packing.placed(), block, inputItem, fx, fy, fSize, team, tempOcc,
                    inputItem.localizedName + " в завод"
                ) : List.of();
                if (!ducts.isEmpty()) {
                    occupied.addAll(tempOcc);
                    steps.addAll(localDrillSteps);
                    steps.addAll(ducts);
                    warnings.addAll(localWarn);
                    return;
                }
                if (!drillLiquidsOk && !localWarn.isEmpty()) {
                    for (String lw : localWarn) {
                        if (!candidateWarnings.contains(lw)) candidateWarnings.add(lw);
                    }
                }
                if (liquidPlanner != null && liqSnap != null) {
                    liquidPlanner.restore(liqSnap);
                }
            }
            for (String cw : candidateWarnings) {
                if (!warnings.contains(cw)) warnings.add(cw);
            }
        }
        warnings.add("Подведите «" + inputItem.localizedName + "» к (" + fx + ", " + fy + ").");
    }

    public static OreDeposit findNearestDepositForItem(
        List<OreDeposit> all, WorldTerrain terrain, Item item, int x, int y
    ) {
        OreDeposit best = null;
        double bestDist = Double.MAX_VALUE;
        for (OreDeposit d : all) {
            if (WorldTerrain.itemFromId(d.ore()) != item) continue;
            if (d.freeCount(terrain) <= 0) continue;
            double dist = Math.hypot(d.centerX() - x, d.centerY() - y);
            if (dist < bestDist) {
                bestDist = dist;
                best = d;
            }
        }
        return best;
    }

    private record TargetRect(int x, int y, int size, String label) {}

    private static List<Building> findSandConsumerCluster(double x, double y, Team team) {
        if (team == null || team.data() == null || team.data().buildings == null) return List.of();
        List<Building> furnaces = new ArrayList<>();
        List<Building> synthesizers = new ArrayList<>();
        for (Building b : team.data().buildings) {
            if (b == null || b.dead) continue;
            if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
            if (b.block == Blocks.siliconArcFurnace) furnaces.add(b);
            else if (b.block == Blocks.phaseSynthesizer) synthesizers.add(b);
        }
        List<Building> pool = !furnaces.isEmpty() ? furnaces : synthesizers;
        if (pool.isEmpty()) return List.of();

        pool.sort(Comparator.comparingDouble(b -> Math.hypot(b.tileX() - x, b.tileY() - y)));
        Building anchor = pool.get(0);
        List<Building> cluster = new ArrayList<>();
        for (Building b : pool) {
            if (Math.hypot(b.tileX() - anchor.tileX(), b.tileY() - anchor.tileY()) <= 45.0) {
                cluster.add(b);
                if (cluster.size() >= 8) break;
            }
        }
        cluster.sort(Comparator.comparingInt(Building::tileX).thenComparingInt(Building::tileY));
        return cluster;
    }

    private static List<PlanStep> routeSandBalancedToConsumers(
        List<DrillPacker.Placed> drills,
        Block drillBlock,
        List<Building> consumers,
        Team team,
        Set<Long> occupied,
        DuctThroughputPlanner ductPlanner,
        List<String> warnings
    ) {
        if (drills == null || drills.isEmpty() || consumers == null || consumers.size() < 2) return List.of();
        if (!Blocks.ductRouter.unlockedNow() || !Blocks.ductRouter.environmentBuildable()) {
            return List.of();
        }

        List<TargetRect> targets = new ArrayList<>();
        for (int i = 0; i < consumers.size(); i++) {
            Building b = consumers.get(i);
            targets.add(new TargetRect(b.tileX(), b.tileY(), b.block.size,
                b.block.localizedName + " #" + (i + 1)));
        }

        double drillCx = 0, drillCy = 0;
        for (DrillPacker.Placed p : drills) {
            drillCx += p.x();
            drillCy += p.y();
        }
        int srcX = (int) Math.round(drillCx / drills.size());
        int srcY = (int) Math.round(drillCy / drills.size());

        Set<Long> workingOcc = new HashSet<>(occupied);
        List<PlanStep> treeSteps = new ArrayList<>();
        int[] rootEntry = buildBalancedSplitterTree(targets, srcX, srcY, team, workingOcc, treeSteps);
        if (rootEntry == null) {
            return List.of();
        }

        List<PlanStep> drillSteps = ductPlanner.routeDepositToTarget(
            drills, drillBlock, Items.sand,
            rootEntry[0], rootEntry[1], 1,
            team, workingOcc, "Песок к делителю печей", false
        );
        if (drillSteps.isEmpty()) {
            return List.of();
        }

        occupied.addAll(workingOcc);
        List<PlanStep> all = new ArrayList<>(drillSteps.size() + treeSteps.size());
        all.addAll(drillSteps);
        all.addAll(treeSteps);
        warnings.add("Песок распределён поровну между " + targets.size() + " печами через делители.");
        return all;
    }

    private static int[] buildBalancedSplitterTree(
        List<TargetRect> group,
        int srcX,
        int srcY,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps
    ) {
        if (group.size() < 2) return null;

        int k = (group.size() == 3) ? 3 : 2;
        List<List<TargetRect>> subGroups = splitBalancedGroups(group, k);

        double gx = 0, gy = 0;
        for (TargetRect t : group) {
            gx += t.x();
            gy += t.y();
        }
        gx /= group.size();
        gy /= group.size();

        double vx = srcX - gx;
        double vy = srcY - gy;
        double vLen = Math.hypot(vx, vy);
        int hubHintX = (int) Math.round(gx + (vLen > 1.0 ? (vx / vLen) * 4.0 : 0.0));
        int hubHintY = (int) Math.round(gy + (vLen > 1.0 ? (vy / vLen) * 4.0 : 0.0));

        for (int r = 0; r <= 18; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int rx = hubHintX + dx;
                    int ry = hubHintY + dy;
                    if (!FogHelper.isDiscovered(team, rx, ry)) continue;
                    if (occupied.contains(GridPathfinder.pack(rx, ry))) continue;
                    if (!SafeBuild.canPlace(Blocks.ductRouter, team, rx, ry, 0, occupied)) continue;

                    int[] ports = pickRouterPorts(rx, ry, srcX, srcY, subGroups, team, occupied);
                    if (ports == null) continue;

                    int inDir = ports[0];
                    int inX = rx - Geometry.d4x(inDir);
                    int inY = ry - Geometry.d4y(inDir);

                    Set<Long> snapOcc = new HashSet<>(occupied);
                    int snapSteps = outSteps.size();

                    occupied.add(GridPathfinder.pack(rx, ry));
                    occupied.add(GridPathfinder.pack(inX, inY));
                    for (int d = 0; d < 4; d++) {
                        occupied.add(GridPathfinder.pack(rx + Geometry.d4x(d), ry + Geometry.d4y(d)));
                    }

                    outSteps.add(new PlanStep(rx, ry, Blocks.ductRouter.name, 0,
                        "Равномерный делитель песка (" + group.size() + " печ.)"));
                    outSteps.add(new PlanStep(inX, inY, Blocks.duct.name, inDir,
                        "Вход делителя песка"));

                    boolean allOk = true;
                    for (int j = 0; j < k; j++) {
                        int outDir = ports[1 + j];
                        int outX = rx + Geometry.d4x(outDir);
                        int outY = ry + Geometry.d4y(outDir);
                        occupied.remove(GridPathfinder.pack(outX, outY));

                        List<TargetRect> sub = subGroups.get(j);
                        List<PlanStep> branchSteps;
                        if (sub.size() == 1) {
                            TargetRect t = sub.get(0);
                            branchSteps = GridPathfinder.routeToRect(
                                outX, outY, outDir, t.x(), t.y(), t.size(),
                                Blocks.duct, Blocks.ductBridge, team, occupied,
                                "Песок поровну → " + t.label()
                            );
                        } else {
                            int[] childEntry = buildBalancedSplitterTree(sub, outX, outY, team, occupied, outSteps);
                            if (childEntry == null) {
                                allOk = false;
                                break;
                            }
                            branchSteps = GridPathfinder.routeToRect(
                                outX, outY, outDir, childEntry[0], childEntry[1], 1,
                                Blocks.duct, Blocks.ductBridge, team, occupied,
                                "Линия к делителю песка"
                            );
                        }
                        if (branchSteps.isEmpty()) {
                            allOk = false;
                            break;
                        }
                        for (PlanStep st : branchSteps) {
                            occupied.add(GridPathfinder.pack(st.x(), st.y()));
                        }
                        outSteps.addAll(branchSteps);
                    }

                    if (allOk) {
                        return new int[]{inX, inY, inDir};
                    }

                    occupied.clear();
                    occupied.addAll(snapOcc);
                    while (outSteps.size() > snapSteps) {
                        outSteps.remove(outSteps.size() - 1);
                    }
                }
            }
        }
        return null;
    }

    private static List<List<TargetRect>> splitBalancedGroups(List<TargetRect> group, int k) {
        List<List<TargetRect>> res = new ArrayList<>(k);
        int n = group.size();
        int idx = 0;
        for (int i = 0; i < k; i++) {
            int sz = n / k + (i < (n % k) ? 1 : 0);
            res.add(new ArrayList<>(group.subList(idx, idx + sz)));
            idx += sz;
        }
        return res;
    }

    private static int[] pickRouterPorts(
        int rx, int ry, int srcX, int srcY,
        List<List<TargetRect>> subGroups, Team team, Set<Long> occupied
    ) {
        int k = subGroups.size();
        int bestInDir = -1;
        double bestInDist = Double.MAX_VALUE;
        for (int dir = 0; dir < 4; dir++) {
            int ix = rx - Geometry.d4x(dir);
            int iy = ry - Geometry.d4y(dir);
            if (!FogHelper.isDiscovered(team, ix, iy)) continue;
            if (occupied.contains(GridPathfinder.pack(ix, iy))) continue;
            if (!SafeBuild.canPlace(Blocks.duct, team, ix, iy, dir, occupied)) continue;
            double d = Math.hypot(ix - srcX, iy - srcY);
            if (d < bestInDist) {
                bestInDist = d;
                bestInDir = dir;
            }
        }
        if (bestInDir < 0) return null;

        int forbiddenOutDir = (bestInDir + 2) & 3;
        List<Integer> availOut = new ArrayList<>(3);
        for (int dir = 0; dir < 4; dir++) {
            if (dir == forbiddenOutDir) continue;
            int ox = rx + Geometry.d4x(dir);
            int oy = ry + Geometry.d4y(dir);
            if (!FogHelper.isDiscovered(team, ox, oy)) continue;
            if (occupied.contains(GridPathfinder.pack(ox, oy))) continue;
            if (!SafeBuild.canPlace(Blocks.duct, team, ox, oy, dir, occupied)) continue;
            availOut.add(dir);
        }
        if (availOut.size() < k) return null;

        double[] scx = new double[k];
        double[] scy = new double[k];
        for (int j = 0; j < k; j++) {
            for (TargetRect t : subGroups.get(j)) {
                scx[j] += t.x();
                scy[j] += t.y();
            }
            scx[j] /= subGroups.get(j).size();
            scy[j] /= subGroups.get(j).size();
        }

        int[] out = new int[1 + k];
        out[0] = bestInDir;
        boolean[] used = new boolean[availOut.size()];
        for (int j = 0; j < k; j++) {
            int bestIdx = -1;
            double bestD = Double.MAX_VALUE;
            for (int a = 0; a < availOut.size(); a++) {
                if (used[a]) continue;
                int dir = availOut.get(a);
                int ox = rx + Geometry.d4x(dir);
                int oy = ry + Geometry.d4y(dir);
                double d = Math.hypot(ox - scx[j], oy - scy[j]);
                if (d < bestD) {
                    bestD = d;
                    bestIdx = a;
                }
            }
            if (bestIdx < 0) return null;
            used[bestIdx] = true;
            out[1 + j] = availOut.get(bestIdx);
        }
        return out;
    }

    private static void markSquare(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                occupied.add(GridPathfinder.pack(cx + off + dx, cy + off + dy));
            }
        }
    }

    public static List<DrillSpec> buildAvailableSpecs() {
        List<DrillSpec> list = new ArrayList<>();
        if (isDrillEnabled(Blocks.plasmaBore)) addBeamSpec(list, Blocks.plasmaBore, false, 1.0);
        if (isDrillEnabled(Blocks.largePlasmaBore)) addBeamSpec(list, Blocks.largePlasmaBore, true, 3.0);
        if (isDrillEnabled(Blocks.cliffCrusher)) addCrushSpec(list, Blocks.cliffCrusher, false, 1.0);
        if (isDrillEnabled(Blocks.largeCliffCrusher)) addCrushSpec(list, Blocks.largeCliffCrusher, true, 3.0);
        if (isDrillEnabled(Blocks.impactDrill)) addFloorSpec(list, Blocks.impactDrill, true, 2.0);
        if (isDrillEnabled(Blocks.eruptionDrill)) addFloorSpec(list, Blocks.eruptionDrill, true, 4.0);
        return list;
    }

    private static boolean isBuildable(Block b) {
        if (b == null || !b.unlockedNow() || !b.environmentBuildable()) return false;
        return Vars.state == null || Vars.state.rules == null || !Vars.state.rules.bannedBlocks.contains(b);
    }

    private static void addBeamSpec(List<DrillSpec> out, Block b, boolean requiresLiquid, double cost) {
        if (!isBuildable(b) || !(b instanceof BeamDrill bd)) return;
        double rate = bd.drillTime > 0f ? 60.0 / bd.drillTime : 0.3;
        out.add(new DrillSpec(
            bd, bd.name, DrillSpec.Kind.BEAM, bd.size, bd.range,
            oreId -> {
                Item it = WorldTerrain.itemFromId(oreId);
                return it != null && bd.tier >= it.hardness
                    && (bd.blockedItems == null || !bd.blockedItems.contains(it));
            },
            oreId -> {
                Item it = WorldTerrain.itemFromId(oreId);
                return it != null && it.lowPriority;
            },
            oreId -> rate,
            requiresLiquid,
            cost
        ));
    }

    private static void addCrushSpec(List<DrillSpec> out, Block b, boolean requiresLiquid, double cost) {
        if (!isBuildable(b) || !(b instanceof WallCrafter wc)) return;
        double rate = wc.drillTime > 0f ? 60.0 / wc.drillTime : 0.3;
        int outId = WorldTerrain.idFromItem(wc.output);
        out.add(new DrillSpec(
            wc, wc.name, DrillSpec.Kind.CRUSH, wc.size, 1,
            oreId -> oreId > 0 && oreId == outId,
            oreId -> false,
            oreId -> rate,
            requiresLiquid,
            cost
        ));
    }

    private static void addFloorSpec(List<DrillSpec> out, Block b, boolean requiresLiquid, double cost) {
        if (!isBuildable(b) || !(b instanceof Drill d)) return;
        double rate = d.drillTime > 0f ? 60.0 / d.drillTime : 0.25;
        out.add(new DrillSpec(
            d, d.name, DrillSpec.Kind.FLOOR, d.size, 1,
            oreId -> {
                Item it = WorldTerrain.itemFromId(oreId);
                return it != null && d.tier >= it.hardness
                    && (d.blockedItems == null || !d.blockedItems.contains(it));
            },
            oreId -> {
                Item it = WorldTerrain.itemFromId(oreId);
                return it != null && it.lowPriority;
            },
            oreId -> {
                Item it = WorldTerrain.itemFromId(oreId);
                float mult = it != null ? d.drillMultipliers.get(it, 1f) : 1f;
                return rate * mult;
            },
            requiresLiquid,
            cost
        ));
    }

    private static boolean routeDrillLiquids(
        Block block, int x, int y, Team team, Set<Long> occupiedTiles,
        LiquidThroughputPlanner liquidPlanner, List<PlanStep> fullSteps, List<String> warnings
    ) {
        boolean mandatoryOk = true;
        if (block == Blocks.impactDrill) {
            List<PlanStep> waterRoute = liquidPlanner.routeLiquidToRect(
                x, y, block.size, Liquids.water, team, occupiedTiles,
                "Вода (" + block.localizedName + ")", true, fullSteps
            );
            if (!waterRoute.isEmpty()) {
                fullSteps.addAll(waterRoute);
            } else {
                warnings.add("«" + block.localizedName + "» требует воду — рядом не найден источник воды или пара.");
                mandatoryOk = false;
            }
        } else if (block == Blocks.largePlasmaBore
            || block == Blocks.eruptionDrill
            || block == Blocks.largeCliffCrusher) {
            List<PlanStep> hydroRoute = liquidPlanner.routeLiquidToRect(
                x, y, block.size, Liquids.hydrogen, team, occupiedTiles,
                "Водород (" + block.localizedName + ")", true, fullSteps
            );
            if (!hydroRoute.isEmpty()) {
                fullSteps.addAll(hydroRoute);
            } else {
                warnings.add("«" + block.localizedName + "» требует водород — подключите электролизер.");
                mandatoryOk = false;
            }
            if (mandatoryOk && block == Blocks.largePlasmaBore
                && LiquidRouter.findExistingLiquidSource(x, y, Liquids.nitrogen, team) != null) {
                List<PlanStep> nitroBoost = liquidPlanner.routeLiquidToRect(
                    x, y, block.size, Liquids.nitrogen, team, occupiedTiles,
                    "Азот-буст (" + block.localizedName + ")", false, fullSteps
                );
                if (!nitroBoost.isEmpty()) {
                    fullSteps.addAll(nitroBoost);
                }
            }
        }
        return mandatoryOk;
    }

    private static Set<Item> detectActiveMinedItems(Team team) {
        Set<Item> mined = new HashSet<>();
        if (team.data() == null || team.data().buildings == null) return mined;
        for (Building b : team.data().buildings) {
            if (b instanceof Drill.DrillBuild db) {
                if (db.dominantItem != null) {
                    mined.add(db.dominantItem);
                } else if (b.tile != null && b.tile.drop() != null) {
                    mined.add(b.tile.drop());
                }
            } else if ((b.block instanceof BeamDrill || b.block instanceof WallCrafter) && b.items != null) {
                b.items.each((item, amount) -> {
                    if (amount > 0) mined.add(item);
                });
            }
        }
        return mined;
    }

    private static List<AssistantPlan> buildAlternatives(List<PlanStep> fullSteps, Team team) {
        List<AssistantPlan> alternatives = new ArrayList<>();
        List<PlanStep> affordableSteps = new ArrayList<>();
        for (PlanStep step : fullSteps) {
            List<PlanStep> candidate = new ArrayList<>(affordableSteps);
            candidate.add(step);
            if (PlanCost.calculate(candidate, team).affordable()) {
                affordableSteps.add(step);
            } else {
                break;
            }
        }

        if (!affordableSteps.isEmpty()) {
            PlanCost cost = PlanCost.calculate(affordableSteps, team);
            alternatives.add(new AssistantPlan(
                "Экономный вариант (" + affordableSteps.size() + " из " + fullSteps.size() + " шагов)",
                affordableSteps,
                List.of("Сокращённый план под текущие ресурсы ядра."),
                PlanStatus.WAITING_FOR_CONFIRMATION,
                cost,
                List.of()
            ));
        }
        return alternatives;
    }

    private static double distToNearestCore(double x, double y, Team team, int fallbackX, int fallbackY) {
        CoreBuild c = findNearestCore(x, y, team, null);
        if (c != null) return Math.hypot(c.tileX() - x, c.tileY() - y);
        return Math.hypot(fallbackX - x, fallbackY - y);
    }

    private static CoreBuild findNearestCore(double x, double y, Team team, CoreBuild fallback) {
        if (team == null || team.cores() == null || team.cores().isEmpty()) return fallback;
        CoreBuild best = fallback;
        double bestDist = Double.MAX_VALUE;
        for (CoreBuild c : team.cores()) {
            if (c == null || c.dead) continue;
            double d = Math.hypot(c.tileX() - x, c.tileY() - y);
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private static boolean canUpgradeDrillInPlace(Building existing, Block targetBlock, Team team, int tx, int ty, int rot) {
        if (Vars.world == null || existing == null || targetBlock == null) return false;
        if (!targetBlock.canPlaceOn(Vars.world.tile(tx, ty), team, rot)) return false;
        int off = targetBlock.sizeOffset;
        for (int dx = 0; dx < targetBlock.size; dx++) {
            for (int dy = 0; dy < targetBlock.size; dy++) {
                int wx = tx + off + dx;
                int wy = ty + off + dy;
                if (!FogHelper.isDiscovered(team, wx, wy)) return false;
                Tile t = Vars.world.tile(wx, wy);
                if (t == null) return false;
                if (t.build == existing) continue;
                if (!SafeBuild.tileFree(wx, wy)) return false;
            }
        }
        return true;
    }

    private static boolean footprintOverlaps(int cx, int cy, int size, Set<Long> occupied) {
        if (occupied == null || occupied.isEmpty()) return false;
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                if (occupied.contains(GridPathfinder.pack(cx + off + dx, cy + off + dy))) return true;
            }
        }
        return false;
    }

    /** Plans upgrading existing PlasmaBore / CliffCrusher drills to their Large counterparts. */
    public static AssistantPlan createUpgradePlan() {
        Team team = Vars.player != null ? Vars.player.team() : null;
        if (team == null || team.data() == null) {
            return new AssistantPlan("Модернизация буров", List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        List<PlanStep> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();
        int upgraded = 0;

        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            Block targetBlock = null;
            if (b.block == Blocks.plasmaBore) {
                targetBlock = Blocks.largePlasmaBore;
            } else if (b.block == Blocks.cliffCrusher) {
                targetBlock = Blocks.largeCliffCrusher;
            }
            if (targetBlock == null || !isBuildable(targetBlock) || !isDrillEnabled(targetBlock)) continue;

            int tx = b.tileX();
            int ty = b.tileY();
            int rot = b.rotation;
            if (!footprintOverlaps(tx, ty, targetBlock.size, occupied)
                && canUpgradeDrillInPlace(b, targetBlock, team, tx, ty, rot)) {
                int off = targetBlock.sizeOffset;
                for (int dx = 0; dx < targetBlock.size; dx++) {
                    for (int dy = 0; dy < targetBlock.size; dy++) {
                        occupied.add(GridPathfinder.pack(tx + off + dx, ty + off + dy));
                    }
                }
                String origDrill = b.block != null ? b.block.name : null;
                steps.add(new PlanStep(
                    tx, ty, targetBlock.name, rot,
                    "Апгрейд бура: " + targetBlock.localizedName + " · (" + tx + ", " + ty + ")",
                    ReplacePolicy.UPGRADE_OWN_DRILL, origDrill
                ));
                if (targetBlock.hasPower && targetBlock.consPower != null) {
                    if (PowerAuditor.needsLocalPower(tx, ty, team, 1.5f, steps)) {
                        steps.addAll(PowerAuditor.planPowerSource(tx, ty, team, occupied, steps));
                    }
                    steps.addAll(PowerRouter.routePowerToRect(tx, ty, targetBlock.size, team, occupied, steps));
                }
                List<PlanStep> hydro = liquidPlanner.routeLiquidToRect(
                    tx, ty, targetBlock.size, Liquids.hydrogen, team, occupied,
                    "Водород (" + targetBlock.localizedName + ")"
                );
                if (!hydro.isEmpty()) {
                    steps.addAll(hydro);
                } else {
                    warnings.add("«" + targetBlock.localizedName + "» на (" + tx + ", " + ty + ") потребует водород.");
                }
                upgraded++;
                if (upgraded >= 4) break;
            }
        }

        if (steps.isEmpty()) {
            return new AssistantPlan("Модернизация буров", List.of(),
                List.of("Нет подходящих буров для апгрейда или не открыты крупные буры."),
                PlanStatus.BLOCKED);
        }

        PlanCost cost = PlanCost.calculate(steps, team);
        if (!cost.affordable()) {
            warnings.add(0, "Недостаточно ресурсов в ядре для модернизации.");
            return new AssistantPlan("Модернизация буров", steps, warnings, PlanStatus.BLOCKED, cost, List.of());
        }
        return new AssistantPlan("Модернизация буров", steps, warnings, PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of());
    }

    /**
     * Prefers LargePlasmaBore / LargeCliffCrusher (3x3) on rich 6+ tile deposits when hydrogen/resources
     * are available, and compact 2x2 bores on narrow ledges or early economy.
     */
    public static List<DrillSpec> orderSpecsForDeposit(
        List<DrillSpec> specs, OreDeposit dep, WorldTerrain terrain, Team team, CoreBuild core
    ) {
        if (specs == null || specs.size() <= 1 || dep == null) return specs;
        int freeTiles = dep.freeCount(terrain);
        boolean richPatch = freeTiles >= 6;
        boolean hasLargeRes = core == null
            || (core.items.get(Items.beryllium) >= 180 && core.items.get(Items.silicon) >= 120);
        boolean hasEruptionRes = core == null
            || (core.items.get(Items.beryllium) >= 300
                && core.items.get(Items.silicon) >= 200
                && core.items.get(Items.tungsten) >= 150);
        int hcx = (int) Math.round(dep.centerX());
        int hcy = (int) Math.round(dep.centerY());
        boolean hasHydrogen = LiquidRouter.findExistingLiquidSource(hcx, hcy, Liquids.hydrogen, team) != null
            || LiquidRouter.findExistingLiquidSource(hcx, hcy, Liquids.nitrogen, team) != null
            || (isBuildable(Blocks.electrolyzer)
                && (LiquidRouter.findExistingLiquidSource(hcx, hcy, Liquids.water, team) != null
                    || hasSteamOrWaterNearby(hcx, hcy, team, 42)));

        boolean preferLargeWall = richPatch && hasLargeRes && hasHydrogen;
        boolean preferLargeCrush = richPatch && hasLargeRes && hasHydrogen;
        boolean preferLargeFloor = richPatch && hasEruptionRes && hasHydrogen;

        List<DrillSpec> ordered = new ArrayList<>(specs);
        ordered.sort(Comparator.comparingInt(spec -> {
            if (spec.block == Blocks.largePlasmaBore) return preferLargeWall ? 0 : 2;
            if (spec.block == Blocks.plasmaBore) return preferLargeWall ? 1 : 0;
            if (spec.block == Blocks.largeCliffCrusher) return preferLargeCrush ? 0 : 2;
            if (spec.block == Blocks.cliffCrusher) return preferLargeCrush ? 1 : 0;
            if (spec.block == Blocks.eruptionDrill) return preferLargeFloor ? 0 : 2;
            if (spec.block == Blocks.impactDrill) return preferLargeFloor ? 1 : 0;
            return 1;
        }));
        return ordered;
    }

    /** Scores an entire deposit system: higher net yield beats a tiny closer patch, penalized by route distance and threat. */
    public static double scoreDepositSystem(double totalRatePerSec, double distToCore, int drillCount, double threatPenalty) {
        return totalRatePerSec * 18.0 - distToCore * 0.35 - drillCount * 1.5 - threatPenalty;
    }

    /** Plans the minimum reasonable drill count covering a target item throughput (+15% safety margin). */
    public static AssistantPlan createForDemand(Item ore, float targetItemsPerSec, boolean allowPowerAndLiquid) {
        float padded = Math.max(0.5f, targetItemsPerSec * 1.15f);
        double singleDrillRate;
        if (ore == Items.sand) {
            singleDrillRate = (isBuildable(Blocks.largeCliffCrusher) && isDrillEnabled(Blocks.largeCliffCrusher))
                ? DrillSpec.effectiveRatePerSec(Blocks.largeCliffCrusher.name, 1.25, 3, false)
                : DrillSpec.effectiveRatePerSec(Blocks.cliffCrusher.name, 0.545, 2, false);
        } else if (ore == Items.beryllium || ore == Items.graphite || ore == Items.tungsten) {
            singleDrillRate = (isBuildable(Blocks.largePlasmaBore) && isDrillEnabled(Blocks.largePlasmaBore))
                ? DrillSpec.effectiveRatePerSec(Blocks.largePlasmaBore.name, 0.6, 3, false)
                : DrillSpec.effectiveRatePerSec(Blocks.plasmaBore.name, 0.375, 2, false);
        } else {
            singleDrillRate = (isBuildable(Blocks.eruptionDrill) && isDrillEnabled(Blocks.eruptionDrill))
                ? DrillSpec.effectiveRatePerSec(Blocks.eruptionDrill.name, 0.333, 16, false)
                : DrillSpec.effectiveRatePerSec(Blocks.impactDrill.name, 0.0833, 16, false);
        }
        int estimatedDrills = Math.max(1, Math.min(8, (int) Math.ceil(padded / Math.max(0.5, singleDrillRate))));
        return create(ore, estimatedDrills, allowPowerAndLiquid);
    }

    /** Returns true when allied Silicon Arc Furnaces / Phase Synthesizers demand more sand than current Cliff Crushers supply. */
    public static boolean detectSandBottleneck(Team team) {
        if (team == null || team.data() == null || team.data().buildings == null) return false;
        double sandDemandPerSec = 0.0;
        double sandSupplyPerSec = 0.0;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (b.block == Blocks.siliconArcFurnace) {
                sandDemandPerSec += 4.0 / (50f / 60f); // 4 sand per ~0.833s
            } else if (b.block == Blocks.phaseSynthesizer) {
                sandDemandPerSec += 6.0 / 0.5;
            } else if (b.block == Blocks.cliffCrusher) {
                sandSupplyPerSec += 1.091;
            } else if (b.block == Blocks.largeCliffCrusher) {
                sandSupplyPerSec += 3.75;
            }
        }
        return sandDemandPerSec > 0.1 && sandSupplyPerSec + 0.5 < sandDemandPerSec;
    }

    private static boolean hasSteamOrWaterNearby(int cx, int cy, Team team, int radius) {
        if (Vars.world == null) return false;
        int w = Vars.world.width(), h = Vars.world.height();
        int minX = Math.max(0, cx - radius), maxX = Math.min(w - 1, cx + radius);
        int minY = Math.max(0, cy - radius), maxY = Math.min(h - 1, cy + radius);
        for (int x = minX; x <= maxX; x += 2) {
            for (int y = minY; y <= maxY; y += 2) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.floor() == null) continue;
                if (t.floor().liquidDrop == Liquids.water) return true;
                if (t.floor().attributes.get(mindustry.world.meta.Attribute.steam) > 0.1f) return true;
            }
        }
        return false;
    }

}
