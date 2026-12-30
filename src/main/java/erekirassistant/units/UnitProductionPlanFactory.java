package erekirassistant.units;

import arc.math.geom.Geometry;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.LiquidThroughputPlanner;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.safety.SafeBuild;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.graph.PayloadNetworkGraph;
import erekirassistant.logistics.MultiPortFactoryPlanner;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.production.RecipeSolver;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.type.PayloadStack;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssembler.AssemblerUnitPlan;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.consumers.ConsumeLiquid;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.blocks.units.UnitFactory.UnitPlan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plans combat unit production chains (T1-T5) with output clearance, assembler modules, power audit, and RecipeSolver. */
public final class UnitProductionPlanFactory {
    public enum TerrainMobility {
        TANK_GROUND,
        MECH_ROUGH,
        HOVER_OR_AIR
    }

    private UnitProductionPlanFactory() {}

    /** Recommends unit branch based on map obstacles (slag lakes -> Elude/air, rough terrain -> mechs, cliff-locked -> air). */
    public static TerrainMobility recommendUnitLineForTerrain(
        boolean hasSlagOrLavaObstacle, boolean hasRoughTerrain, boolean cliffLockedPocket
    ) {
        if (cliffLockedPocket || hasSlagOrLavaObstacle) return TerrainMobility.HOVER_OR_AIR;
        if (hasRoughTerrain) return TerrainMobility.MECH_ROUGH;
        return TerrainMobility.TANK_GROUND;
    }

    /** T5 takes ~3 min/unit: under tight wave timers (<240s) or unstabilized economy, prefer massed T3/T4. */
    public static boolean shouldPreferT3T4OverT5(double secondsToCriticalWave, boolean economyStabilized) {
        return !economyStabilized || (secondsToCriticalWave >= 0.0 && secondsToCriticalWave < 240.0);
    }

    /** Recommends building an extra Core (Bastion/Citadel) when unit count nears the current unit cap. */
    public static boolean shouldBuildExtraCoreForCap(int currentUnits, int unitCap) {
        return unitCap > 0 && currentUnits >= Math.max(1, unitCap - 2);
    }

    /** Verifies a payload conveyor step points directly into the next tile along the chain (never backwards). */
    public static boolean conveyorPointsIntoTarget(int cx, int cy, int rot, int nextX, int nextY) {
        int dx = Geometry.d4(rot & 3).x;
        int dy = Geometry.d4(rot & 3).y;
        return (cx + dx == nextX && cy + dy == nextY) || (cx + dx * 2 == nextX && cy + dy * 2 == nextY);
    }

    public record UnitOption(UnitType unit, Block factory, String roleLabel, boolean requiresAssemblerModule) {
        public UnitOption(UnitType unit, Block factory, String roleLabel) {
            this(unit, factory, roleLabel, false);
        }
    }

    public static List<UnitOption> options() {
        return List.of(
            new UnitOption(UnitTypes.stell, Blocks.tankFabricator, "Т1 танк · наземный бой"),
            new UnitOption(UnitTypes.elude, Blocks.shipFabricator, "Т1 корабль · воздух и манёвры"),
            new UnitOption(UnitTypes.merui, Blocks.mechFabricator, "Т1 мех · поддержка и штурм"),
            new UnitOption(UnitTypes.locus, Blocks.tankRefabricator, "Т2 танк · рефабрикатор"),
            new UnitOption(UnitTypes.avert, Blocks.shipRefabricator, "Т2 корабль · рефабрикатор"),
            new UnitOption(UnitTypes.cleroi, Blocks.mechRefabricator, "Т2 мех · рефабрикатор"),
            new UnitOption(UnitTypes.precept, Blocks.primeRefabricator, "Т3 танк · прайм-рефабрикатор"),
            new UnitOption(UnitTypes.obviate, Blocks.primeRefabricator, "Т3 корабль · прайм-рефабрикатор"),
            new UnitOption(UnitTypes.anthicus, Blocks.primeRefabricator, "Т3 мех · прайм-рефабрикатор"),
            new UnitOption(UnitTypes.vanquish, Blocks.tankAssembler, "Т4 танк · сборочный цех"),
            new UnitOption(UnitTypes.quell, Blocks.shipAssembler, "Т4 корабль · ракетоносец"),
            new UnitOption(UnitTypes.tecta, Blocks.mechAssembler, "Т4 мех · сборочный цех"),
            new UnitOption(UnitTypes.conquer, Blocks.tankAssembler, "Т5 танк · штурмовой гигант", true),
            new UnitOption(UnitTypes.disrupt, Blocks.shipAssembler, "Т5 корабль · осадный ракетоносец", true),
            new UnitOption(UnitTypes.collaris, Blocks.mechAssembler, "Т5 мех · дальнобойная артиллерия", true)
        );
    }

    private record PlacedStage(UnitOption option, int x, int y, int rot, int planIndex, ItemStack[] reqs) {}
    private record PlacedConveyor(int x, int y, int rot) {}
    private record ChainPlacement(List<PlacedStage> stages, List<PlacedConveyor> conveyors, int rot) {}

    public static AssistantPlan create(UnitOption option) {
        if (option == null || Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Производство боевых единиц", List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        Team team = Vars.player.team();
        CoreBuild core = team.core();
        if (core == null) {
            return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                List.of("У команды нет ядра."), PlanStatus.BLOCKED);
        }

        List<UnitOption> chainOptions = buildChainOptions(option);
        for (UnitOption stageOpt : chainOptions) {
            Block f = stageOpt.factory();
            if (!f.unlockedNow() || !f.environmentBuildable()) {
                return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                    List.of("Фабрика «" + f.localizedName + "» ещё не открыта или недоступна на этой планете."),
                    PlanStatus.BLOCKED);
            }
            if (!stageOpt.unit().unlockedNow()) {
                return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                    List.of("Юнит «" + stageOpt.unit().localizedName + "» ещё не исследован."),
                    PlanStatus.BLOCKED);
            }
        }

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        Set<Long> placementOccupied = new HashSet<>(occupied);
        reserveCoreBuffer(core, placementOccupied, 2);
        Block topFactory = chainOptions.get(chainOptions.size() - 1).factory();
        int prefMinR = (topFactory instanceof UnitAssembler) ? 14 : 10;
        int fallbackMinR = (topFactory instanceof UnitAssembler) ? 8 : 6;
        ChainPlacement placement = findChainSiteWithClearExit(
            core.tileX(), core.tileY(), chainOptions, team, placementOccupied, prefMinR, 46);
        if (placement == null) {
            placement = findChainSiteWithClearExit(
                core.tileX(), core.tileY(), chainOptions, team, placementOccupied, fallbackMinR, 46);
        }
        if (placement == null) {
            return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                List.of("Рядом с ядром не найдено площадки со свободным выходом для цепочки «" + option.factory().localizedName + "»."),
                PlanStatus.BLOCKED);
        }

        for (PlacedStage st : placement.stages()) {
            markFootprint(st.x(), st.y(), st.option().factory().size, occupied);
        }
        for (PlacedConveyor conv : placement.conveyors()) {
            markFootprint(conv.x(), conv.y(), Blocks.reinforcedPayloadConveyor.size, occupied);
        }

        PlacedStage finalStage = placement.stages().get(placement.stages().size() - 1);
        int fx = finalStage.x();
        int fy = finalStage.y();
        Block factory = finalStage.option().factory();
        int resDepth = (factory instanceof UnitAssembler ua) ? ua.areaSize + 4 : 4;
        int resHalfW = (factory instanceof UnitAssembler ua) ? ua.areaSize / 2 : factory.size / 2;
        reserveOutputCorridor(fx, fy, factory.size, placement.rot(), resDepth, resHalfW, occupied);

        List<PlanStep> allSteps = new ArrayList<>();
        List<PlanStep> coreFactorySteps = new ArrayList<>();
        List<Integer> stageStepIndexes = new ArrayList<>();
        List<Integer> conveyorStepIndexes = new ArrayList<>();
        List<PlanDependency> dependencies = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        for (PlacedStage st : placement.stages()) {
            Block b = st.option().factory();
            PlanStep step = new PlanStep(
                st.x(), st.y(), b.name, st.rot(),
                b.localizedName + " (выпуск " + st.option().unit().localizedName + ") · (" + st.x() + ", " + st.y() + ")",
                b instanceof UnitFactory ? st.planIndex() : null
            );
            stageStepIndexes.add(allSteps.size());
            allSteps.add(step);
            coreFactorySteps.add(step);
        }
        for (PlacedConveyor conv : placement.conveyors()) {
            PlanStep convStep = new PlanStep(
                conv.x(), conv.y(), Blocks.reinforcedPayloadConveyor.name, conv.rot(),
                Blocks.reinforcedPayloadConveyor.localizedName + " (передача юнитов) · (" + conv.x() + ", " + conv.y() + ")"
            );
            conveyorStepIndexes.add(allSteps.size());
            allSteps.add(convStep);
            coreFactorySteps.add(convStep);
        }
        dependencies.addAll(buildPayloadDependencies(stageStepIndexes, conveyorStepIndexes));



        if (option.requiresAssemblerModule()) {
            if (!Blocks.basicAssemblerModule.unlockedNow() || !Blocks.basicAssemblerModule.environmentBuildable()) {
                return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                    List.of("Для Т5 требуется «" + Blocks.basicAssemblerModule.localizedName + "», но он ещё не открыт."),
                    PlanStatus.BLOCKED);
            }
            int areaSize = (factory instanceof UnitAssembler ua) ? ua.areaSize : 11;
            PlanStep modStep = tryPlaceAssemblerModule(fx, fy, placement.rot(), factory.size, areaSize, team, occupied, allSteps);
            if (modStep == null) {
                return new AssistantPlan("Производство: " + option.unit().localizedName, List.of(),
                    List.of("Не найдено места у строительной рамки цеха для «" + Blocks.basicAssemblerModule.localizedName + "» (обязателен для Т5)."),
                    PlanStatus.BLOCKED);
            }
            int modIdx = allSteps.indexOf(modStep);
            if (modIdx >= 0) {
                addPrerequisiteRange(dependencies, modIdx + 1, allSteps.size(), modIdx, DependencyType.POWER,
                    "Подготовить питание до модуля Т5");
            }
            int assemblerIdx = stageStepIndexes.get(stageStepIndexes.size() - 1);
            if (modIdx >= 0 && assemblerIdx >= 0) {
                dependencies.add(new PlanDependency(assemblerIdx, modIdx, DependencyType.PAYLOAD,
                    "Построить сборочный цех до модуля Т5"));
            }
            if (Vars.state != null && Vars.state.rules != null && Vars.state.rules.waves) {
                double secondsToWave = Vars.state.wavetime / 60.0;
                boolean econOk = core != null && core.items.get(Items.silicon) >= 120;
                if (shouldPreferT3T4OverT5(secondsToWave, econOk) && Vars.state.wave <= 4) {
                    warnings.add("Т5 строится ~3 мин/юнит — при жёстком таймере волн выгоднее массовые Т3/Т4.");
                }
            }
        }

        DuctThroughputPlanner unitDuctPlanner = new DuctThroughputPlanner();
        LiquidThroughputPlanner unitLiquidPlanner = new LiquidThroughputPlanner();

        if (PowerAuditor.needsLocalPower(fx, fy, team, 2.0f, allSteps)) {
            List<PlanStep> gen = PowerAuditor.planPowerSource(fx, fy, team, occupied, allSteps);
            if (!gen.isEmpty()) {
                int genStart = allSteps.size();
                allSteps.addAll(gen);
                addPrerequisiteRange(dependencies, genStart, allSteps.size(), stageStepIndexes, DependencyType.POWER,
                    "Подготовить источник энергии до строительства производственной фабрики");
                warnings.add("Добавлен источник энергии для покрытия энергобаланса.");
            }
        }
        boolean blockedByInfra = false;
        if (factory instanceof UnitAssembler ua) {
            if (!planAssemblerPayloads(ua, option.unit(), fx, fy, placement.rot(), team, core, occupied,
                unitDuctPlanner, unitLiquidPlanner, allSteps, warnings, dependencies,
                stageStepIndexes.get(stageStepIndexes.size() - 1))) {
                blockedByInfra = true;
            }
        }
        for (PlacedStage st : placement.stages()) {
            Block stBlock = st.option().factory();
            int sx = st.x(), sy = st.y();
            ItemStack[] stReqs = st.reqs();
            int stageIndex = stageStepIndexes.get(placement.stages().indexOf(st));
            if (stReqs != null && stReqs.length > 0) {
                int resourceStart = allSteps.size();
                if (!wireStageItemInputs(stReqs, sx, sy, stBlock.size, stageIndex,
                    team, core, occupied, unitDuctPlanner, unitLiquidPlanner, allSteps, warnings, dependencies,
                    stBlock, st.planIndex())) {
                    blockedByInfra = true;
                }
                addPrerequisiteRange(dependencies, resourceStart, allSteps.size(), stageIndex, DependencyType.RESOURCE,
                    "Подготовить ресурсы и инфраструктуру до фабрики");
            }

            if (stBlock instanceof Reconstructor rec) {
                ConsumeLiquid cl = rec.findConsumer(c -> c instanceof ConsumeLiquid);
                if (cl != null && cl.liquid != null) {
                    int liquidStart = allSteps.size();
                    if (!RecipeSolver.ensureFluidChain(cl.liquid, sx, sy, stBlock.size, team, occupied, allSteps, warnings)) {
                        blockedByInfra = true;
                    }
                    addPrerequisiteRange(dependencies, liquidStart, allSteps.size(), stageIndex, DependencyType.LIQUID,
                        "Подготовить жидкостную цепочку до реконструктора");
                }
            } else if (stBlock instanceof UnitAssembler) {
                int liquidStart = allSteps.size();
                if (!RecipeSolver.ensureFluidChain(Liquids.cyanogen, sx, sy, stBlock.size, team, occupied, allSteps, warnings)) {
                    blockedByInfra = true;
                }
                addPrerequisiteRange(dependencies, liquidStart, allSteps.size(), stageIndex, DependencyType.LIQUID,
                    "Подготовить циан до сборочного цеха");
            }

            List<PlanStep> stagePower = PowerRouter.routePowerToRect(sx, sy, stBlock.size, team, occupied, allSteps);
            if (stagePower.isEmpty() && stBlock.hasPower && stBlock.consPower != null) {
                List<PlanStep> localGen = PowerAuditor.planPowerSource(sx, sy, team, occupied, allSteps);
                if (!localGen.isEmpty()) {
                    int lgStart = allSteps.size();
                    allSteps.addAll(localGen);
                    addPrerequisiteRange(dependencies, lgStart, allSteps.size(), stageIndex, DependencyType.POWER,
                        "Подготовить локальный источник энергии");
                    stagePower = PowerRouter.routePowerToRect(sx, sy, stBlock.size, team, occupied, allSteps);
                }
            }
            if (stagePower.isEmpty() && stBlock.hasPower && stBlock.consPower != null) {
                warnings.add("Не удалось найти источник энергии для «" + stBlock.localizedName + "».");
                blockedByInfra = true;
            } else {
                int powerStart = allSteps.size();
                allSteps.addAll(stagePower);
                addPrerequisiteRange(dependencies, powerStart, allSteps.size(), stageIndex, DependencyType.POWER,
                    "Подготовить силовое подключение до фабрики");
            }

        }

        if (team != null && team.data() != null && team.data().units != null
            && shouldBuildExtraCoreForCap(team.data().units.size, mindustry.entities.Units.getCap(team))) {
            warnings.add("Лимит юнитов почти исчерпан — постройте дополнительное ядро (Бастион/Цитадель).");
        }

        List<String> payloadErrors = PayloadNetworkGraph.fromPlanSteps(allSteps).validate();
        for (String err : payloadErrors) {
            if (!warnings.contains(err)) warnings.add(err);
            blockedByInfra = true;
        }

        PlanCost fullCost = PlanCost.calculate(allSteps, team);
        if (fullCost.affordable() && !blockedByInfra) {
            return new AssistantPlan(
                "Производство: " + option.unit().localizedName,
                allSteps,
                warnings,
                PlanStatus.WAITING_FOR_CONFIRMATION,
                fullCost,
                List.of(),
                dependencies
            );
        }

        List<AssistantPlan> alternatives = new ArrayList<>();
        if (!blockedByInfra) {
            List<PlanStep> factoryWithPower = new ArrayList<>(coreFactorySteps);
            Set<Long> altOcc = new HashSet<>(occupied);
            boolean powerOk = true;
            for (PlacedStage st : placement.stages()) {
                Block stBlock = st.option().factory();
                if (stBlock.hasPower && stBlock.consPower != null) {
                    List<PlanStep> pw = PowerRouter.routePowerToRect(st.x(), st.y(), stBlock.size, team, altOcc, factoryWithPower);
                    if (pw.isEmpty() && !PowerRouter.isNearExistingPower(st.x(), st.y(), stBlock.size, team, factoryWithPower)) {
                        powerOk = false;
                        break;
                    }
                    factoryWithPower.addAll(pw);
                }
            }
            PlanCost factoryOnlyCost = PlanCost.calculate(factoryWithPower, team);
            if (powerOk && factoryOnlyCost.affordable()) {
                alternatives.add(new AssistantPlan(
                    "Цепочка фабрик с питанием «" + option.unit().localizedName + "»",
                    factoryWithPower,
                    List.of("Построить фабрики с питанием и грузовыми конвейерами; ресурсные линии можно подвести позже."),
                    PlanStatus.WAITING_FOR_CONFIRMATION,
                    factoryOnlyCost,
                    List.of(),
                    buildPayloadDependencies(stageStepIndexes, conveyorStepIndexes)
                ));
            }
        }

        warnings.add(0, "Недостаточно ресурсов в ядре для полного производственного комплекса.");
        return new AssistantPlan(
            "Производство: " + option.unit().localizedName + " (полный план)",
            allSteps,
            warnings,
            PlanStatus.BLOCKED,
            fullCost,
            alternatives,
            dependencies
        );
    }

    static List<PlanDependency> buildPayloadDependencies(List<Integer> stageIndexes, List<Integer> conveyorIndexes) {
        List<PlanDependency> result = new ArrayList<>();
        if (stageIndexes == null || stageIndexes.size() < 2) return result;
        for (int i = 1; i < stageIndexes.size(); i++) {
            result.add(new PlanDependency(stageIndexes.get(i - 1), stageIndexes.get(i), DependencyType.PAYLOAD,
                "Предыдущий уровень производства должен быть подготовлен раньше следующего"));
        }
        if (conveyorIndexes != null && !conveyorIndexes.isEmpty()) {
            int intervals = stageIndexes.size() - 1;
            for (int c = 0; c < conveyorIndexes.size(); c++) {
                int conveyor = conveyorIndexes.get(c);
                int seg = Math.min(intervals - 1, (c * intervals) / conveyorIndexes.size());
                int fromStage = stageIndexes.get(seg);
                int toStage = stageIndexes.get(seg + 1);
                result.add(new PlanDependency(fromStage, conveyor, DependencyType.PAYLOAD,
                    "Сначала подготовить источник payload"));
                result.add(new PlanDependency(conveyor, toStage, DependencyType.PAYLOAD,
                    "Payload-конвейер должен быть готов до принимающей фабрики"));
            }
        }
        return result;
    }

    static void addAssemblerPayloadDependencies(List<PlanDependency> dependencies,
                                                int producerStep, int conveyorStep, int assemblerStep) {
        if (dependencies == null || producerStep < 0 || conveyorStep < 0 || assemblerStep < 0) return;
        if (producerStep == conveyorStep || conveyorStep == assemblerStep || producerStep == assemblerStep) return;
        dependencies.add(new PlanDependency(producerStep, conveyorStep, DependencyType.PAYLOAD,
            "Производитель должен подготовить payload до его передачи в сборочный цех"));
        dependencies.add(new PlanDependency(conveyorStep, assemblerStep, DependencyType.PAYLOAD,
            "Payload-конвейер должен передать объект в сборочный цех"));
    }

    private static void addPrerequisiteRange(List<PlanDependency> dependencies, int start, int end,
                                             int dependent, DependencyType type, String description) {
        for (int i = start; i < end; i++) {
            if (i != dependent) dependencies.add(new PlanDependency(i, dependent, type, description));
        }
    }

    private static void addPrerequisiteRange(List<PlanDependency> dependencies, int start, int end,
                                             List<Integer> dependents, DependencyType type, String description) {
        for (int dependent : dependents) addPrerequisiteRange(dependencies, start, end, dependent, type, description);
    }

    private static List<UnitOption> buildChainOptions(UnitOption target) {
        Block f = target.factory();
        if (f == Blocks.tankRefabricator) {
            return List.of(new UnitOption(UnitTypes.stell, Blocks.tankFabricator, "Т1 танк"), target);
        }
        if (f == Blocks.shipRefabricator) {
            return List.of(new UnitOption(UnitTypes.elude, Blocks.shipFabricator, "Т1 корабль"), target);
        }
        if (f == Blocks.mechRefabricator) {
            return List.of(new UnitOption(UnitTypes.merui, Blocks.mechFabricator, "Т1 мех"), target);
        }
        if (f == Blocks.primeRefabricator) {
            if (target.unit() == UnitTypes.precept) {
                return List.of(
                    new UnitOption(UnitTypes.stell, Blocks.tankFabricator, "Т1 танк"),
                    new UnitOption(UnitTypes.locus, Blocks.tankRefabricator, "Т2 танк"),
                    target
                );
            }
            if (target.unit() == UnitTypes.obviate) {
                return List.of(
                    new UnitOption(UnitTypes.elude, Blocks.shipFabricator, "Т1 корабль"),
                    new UnitOption(UnitTypes.avert, Blocks.shipRefabricator, "Т2 корабль"),
                    target
                );
            }
            if (target.unit() == UnitTypes.anthicus) {
                return List.of(
                    new UnitOption(UnitTypes.merui, Blocks.mechFabricator, "Т1 мех"),
                    new UnitOption(UnitTypes.cleroi, Blocks.mechRefabricator, "Т2 мех"),
                    target
                );
            }
        }
        return List.of(target);
    }

    private static PlanStep tryPlaceAssemblerModule(
        int fx, int fy, int rot, int factorySize, int areaSize, Team team, Set<Long> occupied, List<PlanStep> outSteps
    ) {
        Block mod = Blocks.basicAssemblerModule;
        int dx = Geometry.d4(rot & 3).x;
        int dy = Geometry.d4(rot & 3).y;
        int areaCenterX = fx + dx * ((factorySize + areaSize) / 2);
        int areaCenterY = fy + dy * ((factorySize + areaSize) / 2);
        int offset = (areaSize + mod.size) / 2;
        int exitDir = rot & 3;
        int[][] candidates = {
            {areaCenterX, areaCenterY + offset, 3},
            {areaCenterX, areaCenterY - offset, 1},
            {areaCenterX + offset, areaCenterY, 2},
            {areaCenterX - offset, areaCenterY, 0}
        };
        for (int[] c : candidates) {
            // Never place the 5x5 module directly across the assembler's forward unit exit.
            if (((c[2] + 2) & 3) == exitDir) continue;
            int mx = c[0], my = c[1], modRot = c[2];
            if (!FogHelper.isDiscovered(team, mx, my) || !SafeBuild.canPlace(mod, team, mx, my, modRot, occupied)) continue;
            if (footprintOverlaps(mx, my, mod.size, occupied)) continue;
            Set<Long> trialOcc = new HashSet<>(occupied);
            markFootprint(mx, my, mod.size, trialOcc);
            List<PlanStep> modPower = PowerRouter.routePowerToRect(mx, my, mod.size, team, trialOcc, outSteps);
            if (modPower.isEmpty() && !PowerRouter.isNearExistingPower(mx, my, mod.size, team, outSteps)) {
                List<PlanStep> gen = PowerAuditor.planPowerSource(mx, my, team, trialOcc, outSteps);
                if (!gen.isEmpty()) {
                    List<PlanStep> withGen = new ArrayList<>(outSteps);
                    withGen.addAll(gen);
                    List<PlanStep> modPower2 = PowerRouter.routePowerToRect(mx, my, mod.size, team, trialOcc, withGen);
                    if (!modPower2.isEmpty() || PowerRouter.isNearExistingPower(mx, my, mod.size, team, withGen)) {
                        modPower = new ArrayList<>(gen);
                        modPower.addAll(modPower2);
                    }
                }
            }
            if (modPower.isEmpty() && !PowerRouter.isNearExistingPower(mx, my, mod.size, team, outSteps)) {
                continue;
            }
            occupied.addAll(trialOcc);
            markFootprint(mx, my, mod.size, occupied);
            PlanStep step = new PlanStep(mx, my, mod.name, modRot,
                mod.localizedName + " (модуль Т5) · (" + mx + ", " + my + ")");
            outSteps.add(step);
            for (PlanStep ps : modPower) {
                Block pb = ps.resolveBlock();
                markFootprint(ps.x(), ps.y(), pb != null ? pb.size : 1, occupied);
            }
            outSteps.addAll(modPower);
            return step;
        }
        return null;
    }

    private static ChainPlacement findChainSiteWithClearExit(
        int centerX, int centerY, List<UnitOption> chain, Team team, Set<Long> occupied, int minRadius, int maxRadius
    ) {
        UnitOption finalOpt = chain.get(chain.size() - 1);
        Block finalFactory = finalOpt.factory();
        int half = finalFactory.size / 2;
        int exitDepth = (finalFactory instanceof UnitAssembler ua) ? ua.areaSize + finalFactory.size / 2 + 1 : 4;
        boolean canPayloadConv = Blocks.reinforcedPayloadConveyor.unlockedNow() && Blocks.reinforcedPayloadConveyor.environmentBuildable();

        for (int r = minRadius; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int fx = centerX + dx;
                    int fy = centerY + dy;
                    if (!FogHelper.isDiscovered(team, fx, fy)) continue;
                    if (footprintOverlaps(fx, fy, finalFactory.size, occupied)) continue;
                    for (int rot = 0; rot < 4; rot++) {
                        if (!SafeBuild.canPlace(finalFactory, team, fx, fy, rot, occupied)) continue;
                        if (!hasClearExit(fx, fy, half, rot, exitDepth)) continue;
                        ChainPlacement placed = tryBuildChainAt(fx, fy, rot, chain, team, occupied, canPayloadConv);
                        if (placed != null) return placed;
                    }
                }
            }
        }
        return null;
    }

    private static ChainPlacement tryBuildChainAt(
        int finalX, int finalY, int rot, List<UnitOption> chain, Team team, Set<Long> occupied, boolean canPayloadConv
    ) {
        List<PlacedStage> stages = new ArrayList<>();
        List<PlacedConveyor> conveyors = new ArrayList<>();
        Set<Long> tempOcc = new HashSet<>(occupied);

        int dirX = Geometry.d4(rot).x;
        int dirY = Geometry.d4(rot).y;

        UnitOption lastOpt = chain.get(chain.size() - 1);
        int lastPlanIdx = findPlanIndex(lastOpt.factory(), lastOpt.unit());
        stages.add(new PlacedStage(lastOpt, finalX, finalY, rot, lastPlanIdx, findPlanRequirements(lastOpt.factory(), lastPlanIdx)));
        markFootprint(finalX, finalY, lastOpt.factory().size, tempOcc);

        int headX = finalX;
        int headY = finalY;
        int headSize = lastOpt.factory().size;

        for (int i = chain.size() - 2; i >= 0; i--) {
            UnitOption opt = chain.get(i);
            Block b = opt.factory();
            int planIdx = findPlanIndex(b, opt.unit());
            ItemStack[] reqs = findPlanRequirements(b, planIdx);

            if (canPayloadConv) {
                int convStep = (Blocks.reinforcedPayloadConveyor.size + headSize) / 2;
                int convX = headX - dirX * convStep;
                int convY = headY - dirY * convStep;
                int leftStep = (b.size + Blocks.reinforcedPayloadConveyor.size) / 2;
                int leftX = convX - dirX * leftStep;
                int leftY = convY - dirY * leftStep;
                if (FogHelper.isDiscovered(team, convX, convY)
                    && FogHelper.isDiscovered(team, leftX, leftY)
                    && SafeBuild.canPlace(Blocks.reinforcedPayloadConveyor, team, convX, convY, rot, tempOcc)
                    && SafeBuild.canPlace(b, team, leftX, leftY, rot, tempOcc)
                    && !footprintOverlaps(convX, convY, Blocks.reinforcedPayloadConveyor.size, tempOcc)
                    && !footprintOverlaps(leftX, leftY, b.size, tempOcc)) {
                    markFootprint(convX, convY, Blocks.reinforcedPayloadConveyor.size, tempOcc);
                    markFootprint(leftX, leftY, b.size, tempOcc);
                    conveyors.add(new PlacedConveyor(convX, convY, rot));
                    stages.add(new PlacedStage(opt, leftX, leftY, rot, planIdx, reqs));
                    headX = leftX;
                    headY = leftY;
                    headSize = b.size;
                    continue;
                }
            }

            int flushStep = (b.size + headSize) / 2;
            int flushX = headX - dirX * flushStep;
            int flushY = headY - dirY * flushStep;
            if (FogHelper.isDiscovered(team, flushX, flushY)
                && SafeBuild.canPlace(b, team, flushX, flushY, rot, tempOcc)
                && !footprintOverlaps(flushX, flushY, b.size, tempOcc)) {
                markFootprint(flushX, flushY, b.size, tempOcc);
                stages.add(new PlacedStage(opt, flushX, flushY, rot, planIdx, reqs));
                headX = flushX;
                headY = flushY;
                headSize = b.size;
                continue;
            }
            return null;
        }

        java.util.Collections.reverse(stages);
        return new ChainPlacement(stages, conveyors, rot);
    }

    private static boolean planAssemblerPayloads(
        UnitAssembler ua, UnitType targetUnit, int ax, int ay, int rot,
        Team team, CoreBuild core, Set<Long> occupied,
        DuctThroughputPlanner ductPlanner, LiquidThroughputPlanner liquidPlanner,
        List<PlanStep> allSteps, List<String> warnings,
        List<PlanDependency> dependencies, int assemblerStepIndex
    ) {
        if (ua == null || ua.plans == null || targetUnit == null) return false;
        boolean allOk = true;
        AssemblerUnitPlan matched = null;
        for (AssemblerUnitPlan p : ua.plans) {
            if (p != null && p.unit == targetUnit) {
                matched = p;
                break;
            }
        }
        if (matched == null) {
            warnings.add("Не найден рецепт сборочного цеха для юнита «" + targetUnit.localizedName + "».");
            return false;
        }
        if (matched.requirements == null || matched.requirements.isEmpty()) return true;

        int backRot = rot;
        int sideRotLeft = (rot + 3) & 3;  // points into assembler from left side
        int sideRotRight = (rot + 1) & 3; // points into assembler from right side
        int[] feedRots = {backRot, sideRotLeft, sideRotRight};
        boolean[] usedSide = new boolean[feedRots.length];

        for (PayloadStack ps : matched.requirements) {
            if (ps == null || ps.item == null) continue;
            if (ps.item instanceof Block reqWall) {
                Block cons = reqWall.size <= 2 ? Blocks.constructor : Blocks.largeConstructor;
                if (!cons.unlockedNow() || !cons.environmentBuildable()) {
                    warnings.add("Для цеха нужен «" + cons.localizedName + "» (производство «" + reqWall.localizedName + "»).");
                    allOk = false;
                    continue;
                }
                boolean placedWall = false;
                for (int si = 0; si < feedRots.length; si++) {
                    if (usedSide[si]) continue;
                    int fRot = feedRots[si];
                    int fDirX = Geometry.d4(fRot).x;
                    int fDirY = Geometry.d4(fRot).y;
                    int convDist = (ua.size + Blocks.reinforcedPayloadConveyor.size) / 2;
                    int cx = ax - fDirX * convDist;
                    int cy = ay - fDirY * convDist;
                    int consDist = (Blocks.reinforcedPayloadConveyor.size + cons.size) / 2;
                    int bx = cx - fDirX * consDist;
                    int by = cy - fDirY * consDist;
                    if (!(Blocks.reinforcedPayloadConveyor.unlockedNow()
                        && FogHelper.isDiscovered(team, cx, cy) && SafeBuild.canPlace(Blocks.reinforcedPayloadConveyor, team, cx, cy, fRot, occupied)
                        && FogHelper.isDiscovered(team, bx, by)
                        && !footprintOverlaps(cx, cy, Blocks.reinforcedPayloadConveyor.size, occupied)
                        && SafeBuild.canPlaceWithBuffer(cons, team, bx, by, fRot, occupied,
                            SafeBuild.LayoutSpacing.STANDARD_GAP_1.bufferTiles,
                            footprintTileSet(cx, cy, Blocks.reinforcedPayloadConveyor.size)))) {
                        continue;
                    }
                    Set<Long> preOcc = new HashSet<>(occupied);
                    int preSteps = allSteps.size();
                    int preDeps = dependencies.size();
                    DuctThroughputPlanner.Snapshot preDuct = ductPlanner != null ? ductPlanner.snapshot() : null;
                    LiquidThroughputPlanner.Snapshot preLiq = liquidPlanner != null ? liquidPlanner.snapshot() : null;

                    markFootprint(cx, cy, Blocks.reinforcedPayloadConveyor.size, occupied);
                    markFootprint(bx, by, cons.size, occupied);
                    int constructorIndex = allSteps.size();
                    allSteps.add(new PlanStep(bx, by, cons.name, fRot,
                        cons.localizedName + " («" + reqWall.localizedName + "») · (" + bx + ", " + by + ")", reqWall));
                    int conveyorIndex = allSteps.size();
                    allSteps.add(new PlanStep(cx, cy, Blocks.reinforcedPayloadConveyor.name, fRot,
                        Blocks.reinforcedPayloadConveyor.localizedName + " в цех · (" + cx + ", " + cy + ")"));
                    addAssemblerPayloadDependencies(dependencies, constructorIndex, conveyorIndex, assemblerStepIndex);
                    int powerStart = allSteps.size();
                    List<PlanStep> consPower = PowerRouter.routePowerToRect(bx, by, cons.size, team, occupied, allSteps);
                    if (consPower.isEmpty() && !PowerRouter.isNearExistingPower(bx, by, cons.size, team, allSteps)) {
                        Set<Long> trialOcc = new HashSet<>(occupied);
                        List<PlanStep> gen = PowerAuditor.planPowerSource(bx, by, team, trialOcc, allSteps);
                        if (!gen.isEmpty()) {
                            List<PlanStep> withGen = new ArrayList<>(allSteps);
                            withGen.addAll(gen);
                            List<PlanStep> consPower2 = PowerRouter.routePowerToRect(bx, by, cons.size, team, trialOcc, withGen);
                            if (!consPower2.isEmpty() || PowerRouter.isNearExistingPower(bx, by, cons.size, team, withGen)) {
                                occupied.addAll(trialOcc);
                                consPower = new ArrayList<>(gen);
                                consPower.addAll(consPower2);
                            }
                        }
                    }
                    boolean powerOk = !consPower.isEmpty() || PowerRouter.isNearExistingPower(bx, by, cons.size, team, allSteps);
                    if (powerOk) {
                        allSteps.addAll(consPower);
                        addPrerequisiteRange(dependencies, powerStart, allSteps.size(), constructorIndex,
                            DependencyType.POWER, "Подготовить питание конструктора");
                    }
                    boolean inputsOk = powerOk;
                    if (inputsOk && reqWall.requirements != null) {
                        inputsOk = wireStageItemInputs(reqWall.requirements, bx, by, cons.size, constructorIndex,
                            team, core, occupied, ductPlanner, liquidPlanner, allSteps, warnings, dependencies, cons, -1);
                    }
                    if (!inputsOk) {
                        occupied.clear();
                        occupied.addAll(preOcc);
                        if (ductPlanner != null && preDuct != null) ductPlanner.restore(preDuct);
                        if (liquidPlanner != null && preLiq != null) liquidPlanner.restore(preLiq);
                        while (allSteps.size() > preSteps) allSteps.remove(allSteps.size() - 1);
                        while (dependencies.size() > preDeps) dependencies.remove(dependencies.size() - 1);
                        continue;
                    }
                    usedSide[si] = true;
                    placedWall = true;
                    break;
                }
                if (!placedWall) {
                    warnings.add("Не найдено место или питание/ресурсы для конструктора «" + reqWall.localizedName + "» рядом с цехом.");
                    allOk = false;
                }
            } else if (ps.item instanceof UnitType reqUnit) {
                UnitOption reqOpt = findOptionForUnit(reqUnit);
                if (reqOpt == null) {
                    warnings.add("Не найден способ производства требуемого юнита «" + reqUnit.localizedName + "».");
                    allOk = false;
                    continue;
                }
                List<UnitOption> subChain = buildChainOptions(reqOpt);
                boolean placedSub = false;
                for (int si = 0; si < feedRots.length; si++) {
                    if (usedSide[si]) continue;
                    int fRot = feedRots[si];
                    int fDirX = Geometry.d4(fRot).x;
                    int fDirY = Geometry.d4(fRot).y;
                    int convDist = (ua.size + Blocks.reinforcedPayloadConveyor.size) / 2;
                    int cx = ax - fDirX * convDist;
                    int cy = ay - fDirY * convDist;
                    Block firstB = subChain.get(subChain.size() - 1).factory();
                    int firstDist = (Blocks.reinforcedPayloadConveyor.size + firstB.size) / 2;
                    int sx = cx - fDirX * firstDist;
                    int sy = cy - fDirY * firstDist;
                    if (!(Blocks.reinforcedPayloadConveyor.unlockedNow()
                        && FogHelper.isDiscovered(team, cx, cy) && SafeBuild.canPlace(Blocks.reinforcedPayloadConveyor, team, cx, cy, fRot, occupied)
                        && !footprintOverlaps(cx, cy, Blocks.reinforcedPayloadConveyor.size, occupied))) {
                        continue;
                    }
                    ChainPlacement sub = tryBuildChainAt(sx, sy, fRot, subChain, team, occupied, true);
                    if (sub == null) continue;

                    Set<Long> preOcc = new HashSet<>(occupied);
                    int preSteps = allSteps.size();
                    int preDeps = dependencies.size();
                    DuctThroughputPlanner.Snapshot preDuct = ductPlanner != null ? ductPlanner.snapshot() : null;
                    LiquidThroughputPlanner.Snapshot preLiq = liquidPlanner != null ? liquidPlanner.snapshot() : null;

                    markFootprint(cx, cy, Blocks.reinforcedPayloadConveyor.size, occupied);
                    int subConveyorIndex = allSteps.size();
                    allSteps.add(new PlanStep(cx, cy, Blocks.reinforcedPayloadConveyor.name, fRot,
                        Blocks.reinforcedPayloadConveyor.localizedName + " юнитов в цех · (" + cx + ", " + cy + ")"));
                    for (PlacedStage st : sub.stages()) {
                        markFootprint(st.x(), st.y(), st.option().factory().size, occupied);
                    }
                    for (PlacedConveyor pc : sub.conveyors()) {
                        markFootprint(pc.x(), pc.y(), Blocks.reinforcedPayloadConveyor.size, occupied);
                    }
                    boolean subOk = true;
                    List<Integer> subStageIndexes = new ArrayList<>();
                    for (PlacedStage st : sub.stages()) {
                        int currentSubStageIndex = allSteps.size();
                        subStageIndexes.add(currentSubStageIndex);
                        allSteps.add(new PlanStep(st.x(), st.y(), st.option().factory().name, st.rot(),
                            st.option().factory().localizedName + " («" + st.option().unit().localizedName + "»)",
                            st.option().factory() instanceof UnitFactory ? st.planIndex() : null));
                        int subPowerStart = allSteps.size();
                        List<PlanStep> subPower = PowerRouter.routePowerToRect(st.x(), st.y(), st.option().factory().size, team, occupied, allSteps);
                        if (subPower.isEmpty() && !PowerRouter.isNearExistingPower(st.x(), st.y(), st.option().factory().size, team, allSteps)) {
                            Set<Long> trialOcc = new HashSet<>(occupied);
                            List<PlanStep> gen = PowerAuditor.planPowerSource(st.x(), st.y(), team, trialOcc, allSteps);
                            if (!gen.isEmpty()) {
                                List<PlanStep> withGen = new ArrayList<>(allSteps);
                                withGen.addAll(gen);
                                List<PlanStep> subPower2 = PowerRouter.routePowerToRect(st.x(), st.y(), st.option().factory().size, team, trialOcc, withGen);
                                if (!subPower2.isEmpty() || PowerRouter.isNearExistingPower(st.x(), st.y(), st.option().factory().size, team, withGen)) {
                                    occupied.addAll(trialOcc);
                                    subPower = new ArrayList<>(gen);
                                    subPower.addAll(subPower2);
                                }
                            }
                        }
                        if (subPower.isEmpty() && !PowerRouter.isNearExistingPower(st.x(), st.y(), st.option().factory().size, team, allSteps)) {
                            warnings.add("Не удалось подвести питание к суб-фабрике «" + st.option().factory().localizedName + "» на (" + st.x() + ", " + st.y() + ").");
                            subOk = false;
                            break;
                        }
                        allSteps.addAll(subPower);
                        addPrerequisiteRange(dependencies, subPowerStart, allSteps.size(), currentSubStageIndex,
                            DependencyType.POWER, "Подготовить питание фабрики цепочки payload");
                        if (!wireStageItemInputs(st.reqs(), st.x(), st.y(), st.option().factory().size, currentSubStageIndex,
                            team, core, occupied, ductPlanner, liquidPlanner, allSteps, warnings, dependencies,
                            st.option().factory(), st.planIndex())) {
                            subOk = false;
                            break;
                        }
                        if (st.option().factory() instanceof Reconstructor rec) {
                            ConsumeLiquid cl = rec.findConsumer(c -> c instanceof ConsumeLiquid);
                            if (cl != null && cl.liquid != null) {
                                int subLiqStart = allSteps.size();
                                if (!RecipeSolver.ensureFluidChain(cl.liquid, st.x(), st.y(), st.option().factory().size, team, occupied, allSteps, warnings)) {
                                    subOk = false;
                                    break;
                                }
                                addPrerequisiteRange(dependencies, subLiqStart, allSteps.size(), currentSubStageIndex,
                                    DependencyType.LIQUID, "Подготовить жидкость для суб-фабрики");
                            }
                        }
                    }
                    if (!subOk) {
                        occupied.clear();
                        occupied.addAll(preOcc);
                        if (ductPlanner != null && preDuct != null) ductPlanner.restore(preDuct);
                        if (liquidPlanner != null && preLiq != null) liquidPlanner.restore(preLiq);
                        while (allSteps.size() > preSteps) allSteps.remove(allSteps.size() - 1);
                        while (dependencies.size() > preDeps) dependencies.remove(dependencies.size() - 1);
                        continue;
                    }
                    List<Integer> subConveyorIndexes = new ArrayList<>();
                    for (PlacedConveyor pc : sub.conveyors()) {
                        subConveyorIndexes.add(allSteps.size());
                        allSteps.add(new PlanStep(pc.x(), pc.y(), Blocks.reinforcedPayloadConveyor.name, pc.rot(),
                            Blocks.reinforcedPayloadConveyor.localizedName));
                    }
                    dependencies.addAll(buildPayloadDependencies(subStageIndexes, subConveyorIndexes));
                    if (!subStageIndexes.isEmpty()) {
                        addAssemblerPayloadDependencies(dependencies,
                            subStageIndexes.get(subStageIndexes.size() - 1), subConveyorIndex, assemblerStepIndex);
                    }
                    usedSide[si] = true;
                    placedSub = true;
                    break;
                }
                if (!placedSub) {
                    warnings.add("Не удалось разместить суб-цепочку юнита «" + reqUnit.localizedName + "» для цеха.");
                    allOk = false;
                }
            }
        }
        return allOk;
    }

    private static boolean wireStageItemInputs(
        ItemStack[] reqs, int sx, int sy, int size, int dependentStepIndex,
        Team team, CoreBuild core, Set<Long> occupied,
        DuctThroughputPlanner ductPlanner, LiquidThroughputPlanner liquidPlanner,
        List<PlanStep> allSteps, List<String> warnings, List<PlanDependency> dependencies
    ) {
        return wireStageItemInputs(reqs, sx, sy, size, dependentStepIndex, team, core, occupied,
            ductPlanner, liquidPlanner, allSteps, warnings, dependencies, null, -1);
    }

    private static boolean wireStageItemInputs(
        ItemStack[] reqs, int sx, int sy, int size, int dependentStepIndex,
        Team team, CoreBuild core, Set<Long> occupied,
        DuctThroughputPlanner ductPlanner, LiquidThroughputPlanner liquidPlanner,
        List<PlanStep> allSteps, List<String> warnings, List<PlanDependency> dependencies,
        Block factoryBlock, int planIndex
    ) {
        if (reqs == null || reqs.length == 0) return true;
        List<ItemStack> validReqs = new ArrayList<>();
        List<String> reqNames = new ArrayList<>();
        for (ItemStack req : reqs) {
            if (req != null && req.item != null) {
                validReqs.add(req);
                reqNames.add(req.item.localizedName);
            }
        }
        if (validReqs.isEmpty()) return true;

        Set<Long> preOcc = new HashSet<>(occupied);
        DuctThroughputPlanner.Snapshot ductSnap = ductPlanner != null ? ductPlanner.snapshot() : null;
        LiquidThroughputPlanner.Snapshot liqSnap = liquidPlanner != null ? liquidPlanner.snapshot() : null;
        int preStepsSize = allSteps.size();
        int preDepsSize = dependencies.size();

        List<MultiPortFactoryPlanner.PortSlot> itemPorts = new ArrayList<>();
        if (validReqs.size() > 1) {
            MultiPortFactoryPlanner.PortAllocationResult alloc = MultiPortFactoryPlanner.allocatePortsStrict(
                sx, sy, size, reqNames, List.of(), false, false, occupied
            );
            if (!alloc.complete() || MultiPortFactoryPlanner.hasPortConflicts(alloc.ports())) {
                if (warnings != null) warnings.addAll(alloc.errors());
                return false;
            }
            for (MultiPortFactoryPlanner.PortSlot ps : alloc.ports()) {
                if (ps.kind() == MultiPortFactoryPlanner.PortKind.ITEM_IN) {
                    itemPorts.add(ps);
                    occupied.add(GridPathfinder.pack(ps.x(), ps.y()));
                }
            }
        }

        boolean allOk = true;
        for (int reqIdx = 0; reqIdx < validReqs.size(); reqIdx++) {
            ItemStack req = validReqs.get(reqIdx);
            MultiPortFactoryPlanner.PortSlot ipSlot = reqIdx < itemPorts.size() ? itemPorts.get(reqIdx) : null;
            int tx = ipSlot != null ? ipSlot.x() : sx;
            int ty = ipSlot != null ? ipSlot.y() : sy;
            int tSize = ipSlot != null ? 1 : size;
            if (ipSlot != null) occupied.remove(GridPathfinder.pack(ipSlot.x(), ipSlot.y()));

            // 1. Tap an existing/planned conveyor line with spare throughput via DuctRouter (transactional rollback on miss)
            int supplyStart = allSteps.size();
            float reqDemandPerSec = computeInputDemandPerSec(req, factoryBlock, planIndex);
            Set<Long> preTapOcc = new HashSet<>(occupied);
            DuctThroughputPlanner.Snapshot preTapDuct = ductPlanner != null ? ductPlanner.snapshot() : null;
            LiquidThroughputPlanner.Snapshot preTapLiq = liquidPlanner != null ? liquidPlanner.snapshot() : null;
            List<PlanStep> tapped = new ArrayList<>(ductPlanner.tapExistingItemLine(
                req.item, tx, ty, tSize, team, occupied, allSteps, "Подача " + req.item.localizedName, reqDemandPerSec));
            if (ipSlot != null) {
                MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                    tapped, ipSlot, Blocks.duct.name, "Подача " + req.item.localizedName);
            }
            if (!tapped.isEmpty() && (ipSlot == null || MultiPortFactoryPlanner.reachesPort(tapped, ipSlot))) {
                for (PlanStep s : tapped) occupied.add(GridPathfinder.pack(s.x(), s.y()));
                allSteps.addAll(tapped);
                addPrerequisiteRange(dependencies, supplyStart, allSteps.size(), dependentStepIndex,
                    DependencyType.RESOURCE, "Подготовить маршрут входных предметов");
                continue;
            }
            occupied.clear();
            occupied.addAll(preTapOcc);
            if (ductPlanner != null && preTapDuct != null) ductPlanner.restore(preTapDuct);
            if (liquidPlanner != null && preTapLiq != null) liquidPlanner.restore(preTapLiq);

            // 2. Route from the least-loaded producing building (spreads constructors across multiple furnaces)
            record ProducerSite(int x, int y, int size, double dist, int load, float supplyPerSec) {}
            List<ProducerSite> producers = new ArrayList<>();
            if (Vars.content != null) {
                for (PlanStep pst : allSteps) {
                    if (pst == null || pst.blockName() == null) continue;
                    Block pb = Vars.content.block(pst.blockName());
                    if (pb instanceof GenericCrafter gc) {
                        boolean craftsItem = (gc.outputItem != null && gc.outputItem.item == req.item);
                        if (!craftsItem && gc.outputItems != null) {
                            for (ItemStack out : gc.outputItems) {
                                if (out != null && out.item == req.item) { craftsItem = true; break; }
                            }
                        }
                        if (craftsItem) {
                            double d = Math.hypot(pst.x() - sx, pst.y() - sy);
                            if (d <= 240.0) {
                                int load = countProducerOutgoingConnections(pst.x(), pst.y(), pb.size, team, allSteps);
                                producers.add(new ProducerSite(pst.x(), pst.y(), pb.size, d, load,
                                    estimateProducerOutputRate(pb, req.item)));
                            }
                        }
                    }
                }
            }
            if (team.data() != null && team.data().buildings != null) {
                for (mindustry.gen.Building b : team.data().buildings) {
                    if (b == null || b.dead || b.block == null || !b.block.outputsItems()) continue;
                    boolean isProducer = b.block instanceof GenericCrafter
                        || b.block instanceof mindustry.world.blocks.production.Drill
                        || b.block instanceof mindustry.world.blocks.production.BeamDrill
                        || b.block instanceof mindustry.world.blocks.production.WallCrafter;
                    if (!isProducer) continue;
                    boolean hasItem = !(b.block instanceof GenericCrafter)
                        && ((b.items != null && b.items.get(req.item) > 0)
                            || DuctThroughputPlanner.drillProducesItem(b, req.item));
                    boolean craftsItem = false;
                    if (b.block instanceof GenericCrafter gc) {
                        if (gc.outputItem != null && gc.outputItem.item == req.item) {
                            craftsItem = true;
                        } else if (gc.outputItems != null) {
                            for (ItemStack out : gc.outputItems) {
                                if (out != null && out.item == req.item) {
                                    craftsItem = true;
                                    break;
                                }
                            }
                        }
                    }
                    if (!hasItem && !craftsItem) continue;
                    if (!isProducerReady(b)) continue;
                    double d = Math.hypot(b.tileX() - sx, b.tileY() - sy);
                    if (d <= 240.0) {
                        int load = countProducerOutgoingConnections(b.tileX(), b.tileY(), b.block.size, team, allSteps);
                        producers.add(new ProducerSite(b.tileX(), b.tileY(), b.block.size, d, load,
                            estimateProducerOutputRate(b.block, req.item) * Math.max(0f, b.efficiency)));
                    }
                }
            }
            producers.sort(java.util.Comparator.comparingDouble(p -> p.dist() + p.load() * 45.0));
            boolean routedFromProducer = false;
            for (int pi = 0; pi < Math.min(10, producers.size()); pi++) {
                ProducerSite ps = producers.get(pi);
                List<PlanStep> supply = new ArrayList<>(GridPathfinder.routeRectToRect(
                    ps.x(), ps.y(), ps.size(), tx, ty, tSize,
                    Blocks.duct, Blocks.ductBridge, team, occupied,
                    "Подача " + req.item.localizedName, req.item, ductPlanner.plannedItemMap()));
                if (ipSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        supply, ipSlot, Blocks.duct.name, "Подача " + req.item.localizedName);
                }
                if (!supply.isEmpty() && (ipSlot == null || MultiPortFactoryPlanner.reachesPort(supply, ipSlot))) {
                    for (PlanStep s : supply) {
                        occupied.add(GridPathfinder.pack(s.x(), s.y()));
                    }
                    ductPlanner.recordPlannedRoute(req.item, supply, ps.supplyPerSec(), reqDemandPerSec);
                    int sourceRouteStart = allSteps.size();
                    allSteps.addAll(supply);
                    addPrerequisiteRange(dependencies, sourceRouteStart, allSteps.size(), dependentStepIndex,
                        DependencyType.RESOURCE, "Подготовить маршрут входных предметов");
                    routedFromProducer = true;
                    break;
                }
            }
            if (routedFromProducer) continue;

            // 3. Mine raw ore from nearest deposit and route to the constructor/factory
            int minedStart = allSteps.size();
            Set<Long> stepOccSnap = new HashSet<>(occupied);
            DuctThroughputPlanner.Snapshot dStepSnap = ductPlanner != null ? ductPlanner.snapshot() : null;
            LiquidThroughputPlanner.Snapshot lStepSnap = liquidPlanner != null ? liquidPlanner.snapshot() : null;
            if (MiningPlanFactory.wireMissingInputToBuilding(
                req.item, tx, ty, tSize, 2, team, occupied, ductPlanner, liquidPlanner, allSteps, warnings)) {
                boolean portOk = true;
                if (ipSlot != null) {
                    List<PlanStep> addedMine = new ArrayList<>(allSteps.subList(minedStart, allSteps.size()));
                    if (!MultiPortFactoryPlanner.reachesPort(addedMine, ipSlot)
                        && !occupied.contains(GridPathfinder.pack(ipSlot.x(), ipSlot.y()))
                        && SafeBuild.canPlace(Blocks.duct, team, ipSlot.x(), ipSlot.y(), ipSlot.inwardDir(), occupied)) {
                        int before = addedMine.size();
                        MultiPortFactoryPlanner.appendPortEntryIfAdjacent(addedMine, ipSlot, Blocks.duct.name, "Подача " + req.item.localizedName);
                        if (addedMine.size() > before) {
                            PlanStep entry = addedMine.get(addedMine.size() - 1);
                            occupied.add(GridPathfinder.pack(entry.x(), entry.y()));
                            allSteps.add(entry);
                        }
                    }
                    portOk = MultiPortFactoryPlanner.reachesPort(addedMine, ipSlot);
                }
                if (portOk) {
                    addPrerequisiteRange(dependencies, minedStart, allSteps.size(), dependentStepIndex,
                        DependencyType.RESOURCE, "Добыть и подвести ресурс к производству");
                    continue;
                }
                occupied.clear();
                occupied.addAll(stepOccSnap);
                if (ductPlanner != null && dStepSnap != null) ductPlanner.restore(dStepSnap);
                if (liquidPlanner != null && lStepSnap != null) liquidPlanner.restore(lStepSnap);
                while (allSteps.size() > minedStart) allSteps.remove(allSteps.size() - 1);
            }

            // 4. Build a dedicated crafter (e.g. SiliconArcFurnace) for crafted items and wire output
            int craftStart = allSteps.size();
            Set<Long> craftOccSnap = new HashSet<>(occupied);
            DuctThroughputPlanner.Snapshot dCraftSnap = ductPlanner != null ? ductPlanner.snapshot() : null;
            LiquidThroughputPlanner.Snapshot lCraftSnap = liquidPlanner != null ? liquidPlanner.snapshot() : null;
            if (RecipeSolver.ensureItemForced(
                req.item, tx, ty, tSize, team, core, occupied, allSteps, warnings, ductPlanner, liquidPlanner)) {
                boolean portOk = true;
                if (ipSlot != null) {
                    List<PlanStep> addedCraft = new ArrayList<>(allSteps.subList(craftStart, allSteps.size()));
                    if (!MultiPortFactoryPlanner.reachesPort(addedCraft, ipSlot)
                        && !occupied.contains(GridPathfinder.pack(ipSlot.x(), ipSlot.y()))
                        && SafeBuild.canPlace(Blocks.duct, team, ipSlot.x(), ipSlot.y(), ipSlot.inwardDir(), occupied)) {
                        int before = addedCraft.size();
                        MultiPortFactoryPlanner.appendPortEntryIfAdjacent(addedCraft, ipSlot, Blocks.duct.name, "Подача " + req.item.localizedName);
                        if (addedCraft.size() > before) {
                            PlanStep entry = addedCraft.get(addedCraft.size() - 1);
                            occupied.add(GridPathfinder.pack(entry.x(), entry.y()));
                            allSteps.add(entry);
                        }
                    }
                    portOk = MultiPortFactoryPlanner.reachesPort(addedCraft, ipSlot);
                }
                if (portOk) {
                    addPrerequisiteRange(dependencies, craftStart, allSteps.size(), dependentStepIndex,
                        DependencyType.RESOURCE, "Построить производство ресурса для фабрики");
                    continue;
                }
                occupied.clear();
                occupied.addAll(craftOccSnap);
                if (ductPlanner != null && dCraftSnap != null) ductPlanner.restore(dCraftSnap);
                if (liquidPlanner != null && lCraftSnap != null) liquidPlanner.restore(lCraftSnap);
                while (allSteps.size() > craftStart) allSteps.remove(allSteps.size() - 1);
            }

            allOk = false;
            warnings.add("Не удалось найти или построить источник «" + req.item.localizedName + "» для (" + sx + ", " + sy + ").");
        }
        if (!allOk) {
            occupied.clear();
            occupied.addAll(preOcc);
            if (ductPlanner != null && ductSnap != null) ductPlanner.restore(ductSnap);
            if (liquidPlanner != null && liqSnap != null) liquidPlanner.restore(liqSnap);
            while (allSteps.size() > preStepsSize) allSteps.remove(allSteps.size() - 1);
            while (dependencies.size() > preDepsSize) dependencies.remove(dependencies.size() - 1);
        }
        return allOk;
    }

    private static UnitOption findOptionForUnit(UnitType u) {
        for (UnitOption o : options()) {
            if (o.unit() == u) return o;
        }
        return null;
    }

    private static boolean hasClearExit(int cx, int cy, int half, int rot, int depth) {
        int dirX = Geometry.d4(rot).x;
        int dirY = Geometry.d4(rot).y;
        int perpX = -dirY;
        int perpY = dirX;
        for (int step = half + 1; step <= half + depth; step++) {
            for (int lat = -half; lat <= half; lat++) {
                Tile t = Vars.world.tile(cx + dirX * step + perpX * lat, cy + dirY * step + perpY * lat);
                if (t == null || t.solid() || t.build != null) return false;
            }
        }
        return true;
    }

    private static void reserveOutputCorridor(int cx, int cy, int size, int rot, int depth, int halfWidth, Set<Long> occupied) {
        int half = size / 2;
        int dirX = Geometry.d4(rot).x;
        int dirY = Geometry.d4(rot).y;
        int perpX = -dirY;
        int perpY = dirX;
        for (int step = half + 1; step <= half + depth; step++) {
            for (int lat = -halfWidth; lat <= halfWidth; lat++) {
                occupied.add(GridPathfinder.pack(cx + dirX * step + perpX * lat, cy + dirY * step + perpY * lat));
            }
        }
    }

    private static int findPlanIndex(Block factory, UnitType target) {
        if (factory instanceof UnitFactory uf && uf.plans != null) {
            for (int i = 0; i < uf.plans.size; i++) {
                UnitPlan plan = uf.plans.get(i);
                if (plan != null && plan.unit == target) return i;
            }
        }
        return 0;
    }

    private static ItemStack[] findPlanRequirements(Block factory, int index) {
        if (factory instanceof UnitFactory uf && uf.plans != null && index >= 0 && index < uf.plans.size) {
            UnitPlan plan = uf.plans.get(index);
            if (plan != null) return plan.requirements;
        }
        if (factory instanceof Reconstructor rec) {
            ConsumeItems ci = rec.findConsumer(c -> c instanceof ConsumeItems);
            if (ci != null) return ci.items;
        }
        if (factory instanceof UnitAssembler) {
            // Assemblers consume unit & wall payloads via conveyors rather than direct item ducts
            return new ItemStack[0];
        }
        return factory.requirements;
    }

    private static void reserveCoreBuffer(CoreBuild core, Set<Long> occupied, int margin) {
        if (core == null || core.block == null) return;
        int half = core.block.size / 2 + margin;
        for (int x = core.tileX() - half; x <= core.tileX() + half; x++) {
            for (int y = core.tileY() - half; y <= core.tileY() + half; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    public static int countProducerOutgoingConnections(
        int px, int py, int pSize, Team team, List<PlanStep> plannedSteps
    ) {
        int count = 0;
        int off = -(pSize - 1) / 2;
        int minX = px + off;
        int minY = py + off;
        int maxX = minX + pSize - 1;
        int maxY = minY + pSize - 1;
        if (Vars.world != null && team != null) {
            for (int x = minX - 1; x <= maxX + 1; x++) {
                for (int y = minY - 1; y <= maxY + 1; y++) {
                    boolean onPerim = (x == minX - 1 || x == maxX + 1 || y == minY - 1 || y == maxY + 1);
                    boolean corner = (x == minX - 1 || x == maxX + 1) && (y == minY - 1 || y == maxY + 1);
                    if (!onPerim || corner) continue;
                    Tile t = Vars.world.tile(x, y);
                    if (t == null || t.build == null || t.build.team != team) continue;
                    Block b = t.build.block;
                    if (b == Blocks.duct || b == Blocks.armoredDuct || b == Blocks.ductBridge
                        || b == Blocks.ductRouter || b == Blocks.overflowDuct || b == Blocks.underflowDuct) {
                        int rot = t.build.rotation & 3;
                        int bx = x - Geometry.d4(rot).x;
                        int by = y - Geometry.d4(rot).y;
                        boolean fedByProducer = (bx >= minX && bx <= maxX && by >= minY && by <= maxY)
                            || b == Blocks.ductRouter || b == Blocks.overflowDuct || b == Blocks.underflowDuct;
                        if (fedByProducer) count++;
                    }
                }
            }
        }
        if (plannedSteps != null) {
            for (PlanStep st : plannedSteps) {
                if (st == null || st.blockName() == null) continue;
                if (!st.blockName().equals(Blocks.duct.name) && !st.blockName().equals(Blocks.ductBridge.name)
                    && !st.blockName().equals(Blocks.ductRouter.name)) continue;
                int x = st.x(), y = st.y();
                boolean onPerim = (x >= minX - 1 && x <= maxX + 1 && y >= minY - 1 && y <= maxY + 1)
                    && (x == minX - 1 || x == maxX + 1 || y == minY - 1 || y == maxY + 1);
                if (!onPerim) continue;
                int rot = st.rotation() & 3;
                int bx = x - Geometry.d4(rot).x;
                int by = y - Geometry.d4(rot).y;
                if ((bx >= minX && bx <= maxX && by >= minY && by <= maxY)
                    || st.blockName().equals(Blocks.ductRouter.name)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        int minX = cx + offset;
        int minY = cy + offset;
        for (int x = minX; x < minX + size; x++) {
            for (int y = minY; y < minY + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    /** Computes consumer item demand (items/sec) using actual Mindustry recipe craft times when known. */
    public static float computeInputDemandPerSec(ItemStack req, Block factory, int planIndex) {
        if (req == null || req.amount <= 0) return 0.5f;
        float craftSec = -1f;
        if (factory instanceof UnitFactory uf && uf.plans != null && planIndex >= 0 && planIndex < uf.plans.size) {
            UnitFactory.UnitPlan plan = uf.plans.get(planIndex);
            if (plan != null && plan.time > 0f) craftSec = plan.time / 60f;
        } else if (factory instanceof Reconstructor rec && rec.constructTime > 0f) {
            craftSec = rec.constructTime / 60f;
        } else if (factory instanceof GenericCrafter gc && gc.craftTime > 0f) {
            craftSec = gc.craftTime / 60f;
        }
        if (craftSec <= 0f) {
            return computeInputDemandPerSec(req, factory != null ? factory.size : 3);
        }
        return Math.max(0.1f, Math.min(DuctThroughputPlanner.SHARE_LOAD_THRESHOLD, req.amount / craftSec));
    }

    /** Estimates real producer output rate (items/sec) instead of assuming full duct capacity. */
    public static float estimateProducerOutputRate(Block block, Item item) {
        if (block instanceof GenericCrafter gc && gc.craftTime > 0f) {
            int outAmt = 1;
            if (gc.outputItem != null && gc.outputItem.item == item) {
                outAmt = Math.max(1, gc.outputItem.amount);
            } else if (gc.outputItems != null) {
                for (ItemStack st : gc.outputItems) {
                    if (st != null && st.item == item) {
                        outAmt = Math.max(1, st.amount);
                        break;
                    }
                }
            }
            return Math.max(0.25f, Math.min(DuctThroughputPlanner.MAX_DUCT_ITEMS_PER_SEC, outAmt / (gc.craftTime / 60f)));
        }
        return DuctThroughputPlanner.estimateDrillRate(block, 4, item);
    }

    /** Estimates consumer item demand (items/sec) from stack size instead of a fixed 1.5/s placeholder. */
    public static float computeInputDemandPerSec(ItemStack req, int factorySize) {
        if (req == null || req.amount <= 0) return 0.5f;
        float craftSec = factorySize >= 5 ? 10.0f : (factorySize >= 3 ? 6.0f : 4.0f);
        return Math.max(0.25f, Math.min(DuctThroughputPlanner.SHARE_LOAD_THRESHOLD, req.amount / craftSec));
    }

    /** Verifies a live producer building is enabled, sufficiently powered (if required), and actively producing. */
    public static boolean isProducerReady(mindustry.gen.Building b) {
        if (b == null || b.dead || !b.enabled || b.block == null) return false;
        if (b.block.hasPower && b.block.consPower != null) {
            if (b.power == null || b.power.graph == null) return false;
            float produced = b.power.graph.getPowerProduced();
            float needed = b.power.graph.getPowerNeeded();
            if (produced <= 0.001f || (b.power.status <= 0.05f && produced < needed)) {
                return false;
            }
        }
        return b.efficiency > 0.05f;
    }

    private static Set<Long> footprintTileSet(int cx, int cy, int size) {
        Set<Long> set = new HashSet<>();
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                set.add(GridPathfinder.pack(cx + off + dx, cy + off + dy));
            }
        }
        return set;
    }

    private static boolean footprintOverlaps(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        int minX = cx + offset;
        int minY = cy + offset;
        for (int x = minX; x < minX + size; x++) {
            for (int y = minY; y < minY + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }
}
