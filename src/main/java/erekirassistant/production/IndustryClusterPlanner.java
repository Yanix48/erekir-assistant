package erekirassistant.production;

import arc.math.geom.Geometry;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.LiquidRouter;
import erekirassistant.logistics.LiquidThroughputPlanner;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.mining.DepositScanner;
import erekirassistant.mining.DrillPacker;
import erekirassistant.mining.DrillSpec;
import erekirassistant.mining.MiningLayoutOptimizer;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.mining.OreDeposit;
import erekirassistant.mining.WorldTerrain;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.sector.FogHelper;
import erekirassistant.safety.SafeBuild;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.consumers.Consume;
import mindustry.world.consumers.ConsumeItems;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Ground-up Erekir factory & furnace cluster planner ("печки/заводы").
 * Supports all 4 orientations, collision-free item/liquid/output manifolds,
 * dedicated 3-tile heat lanes for Carbide/Surge/Phase, and throughput-driven drill wiring.
 */
public final class IndustryClusterPlanner {
    private IndustryClusterPlanner() {}

    public record FactorySpec(
        Item outputItem,
        Block factoryBlock,
        Item inputA,
        double rateA,
        Item inputB,
        double rateB,
        Liquid liquidReq,
        float requiredHeat
    ) {}

    public enum Orientation {
        OUT_TOP(1, 0, 0, 1, 1),
        OUT_BOTTOM(1, 0, 0, -1, 3),
        OUT_RIGHT(0, 1, 1, 0, 0),
        OUT_LEFT(0, 1, -1, 0, 2);

        public final int axisDx;
        public final int axisDy;
        public final int outDx;
        public final int outDy;
        public final int outDir;
        public final int inDx;
        public final int inDy;
        public final int inDir;
        public final int axisDir;
        public final int revAxisDir;

        Orientation(int axisDx, int axisDy, int outDx, int outDy, int outDir) {
            this.axisDx = axisDx;
            this.axisDy = axisDy;
            this.outDx = outDx;
            this.outDy = outDy;
            this.outDir = outDir;
            this.inDx = -outDx;
            this.inDy = -outDy;
            this.inDir = (outDir + 2) & 3;
            this.axisDir = (axisDx == 1) ? 0 : 1;
            this.revAxisDir = (axisDx == 1) ? 2 : 3;
        }
    }

    public static boolean isCraftedItem(Item item) {
        if (item == null) return false;
        return item == Items.silicon
            || item == Items.oxide
            || item == Items.carbide
            || item == Items.surgeAlloy
            || item == Items.phaseFabric
            || isCraftedItem(item.name);
    }

    public static boolean isCraftedItem(String itemName) {
        if (itemName == null) return false;
        return switch (itemName) {
            case "silicon", "oxide", "carbide", "surge-alloy", "phase-fabric" -> true;
            default -> false;
        };
    }

    public static FactorySpec specFor(Item item) {
        if (item == Items.silicon) {
            return buildSpec(item, Blocks.siliconArcFurnace, Items.sand, Items.graphite, null);
        }
        if (item == Items.oxide) {
            return buildSpec(item, Blocks.oxidationChamber, Items.beryllium, null, Liquids.ozone);
        }
        if (item == Items.carbide) {
            return buildSpec(item, Blocks.carbideCrucible, Items.tungsten, Items.graphite, null);
        }
        if (item == Items.surgeAlloy) {
            return buildSpec(item, Blocks.surgeCrucible, Items.silicon, null, Liquids.slag);
        }
        if (item == Items.phaseFabric) {
            return buildSpec(item, Blocks.phaseSynthesizer, Items.thorium, Items.sand, Liquids.ozone);
        }
        return null;
    }

    private static FactorySpec buildSpec(Item out, Block block, Item inA, Item inB, Liquid liq) {
        double rateA = inputRatePerSec(block, inA, 2.0);
        double rateB = inB != null ? inputRatePerSec(block, inB, 1.5) : 0.0;
        float heat = block != null ? HeatRouter.requiredHeat(block) : 0f;
        return new FactorySpec(out, block, inA, rateA, inB, rateB, liq, heat);
    }

    private static double inputRatePerSec(Block block, Item item, double fallback) {
        if (block instanceof GenericCrafter gc && gc.craftTime > 0f && gc.consumers != null) {
            double craftSec = gc.craftTime / 60.0;
            for (Consume c : gc.consumers) {
                if (c instanceof ConsumeItems ci && ci.items != null) {
                    for (ItemStack st : ci.items) {
                        if (st != null && st.item == item) {
                            return st.amount / craftSec;
                        }
                    }
                }
            }
        }
        return fallback;
    }

    public static AssistantPlan createPlan(Item item, int maxDrills, boolean autoConnect) {
        return createPlan(item, maxDrills, autoConnect, 1, -1, -1);
    }

    public static AssistantPlan createPlan(
        Item item, int maxDrills, boolean autoConnect, int factoryCount, int targetX, int targetY
    ) {
        Team team = Vars.player != null ? Vars.player.team() : null;
        if (team == null || item == null) {
            return new AssistantPlan("Система печек: " + (item != null ? item.localizedName : ""), List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        FactorySpec spec = specFor(item);
        if (spec == null || spec.factoryBlock() == null) {
            return new AssistantPlan("Система печек: " + item.localizedName, List.of(),
                List.of("Неизвестный тип производства."), PlanStatus.BLOCKED);
        }

        Block block = spec.factoryBlock();
        if (!block.unlockedNow() || !block.environmentBuildable()) {
            return new AssistantPlan("Система печек: " + item.localizedName, List.of(),
                List.of("Блок «" + block.localizedName + "» ещё не открыт или запрещён в этом секторе."),
                PlanStatus.BLOCKED);
        }

        CoreBuild core = team.core();
        int coreX = core != null ? core.tileX() : (Vars.player != null ? Vars.player.tileX() : 0);
        int coreY = core != null ? core.tileY() : (Vars.player != null ? Vars.player.tileY() : 0);

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        DuctThroughputPlanner.reservePayloadOutputPorts(team, occupied);
        WorldTerrain terrain = new WorldTerrain(team, occupied);
        List<OreDeposit> allDeposits = DepositScanner.scan(terrain);
        List<DrillSpec> drillSpecs = MiningPlanFactory.buildAvailableSpecs();

        OreDeposit depA = MiningPlanFactory.findNearestDepositForItem(allDeposits, terrain, spec.inputA(), coreX, coreY);
        OreDeposit depB = spec.inputB() != null
            ? MiningPlanFactory.findNearestDepositForItem(allDeposits, terrain, spec.inputB(), coreX, coreY)
            : null;
        Building liqSrc = spec.liquidReq() != null
            ? LiquidRouter.findExistingLiquidSource(coreX, coreY, spec.liquidReq(), team)
            : null;

        int desiredCount = Math.max(1, Math.min(4, factoryCount));
        boolean needsHeat = spec.requiredHeat() > 0.01f;
        int step = block.size + (needsHeat ? 3 : 1);

        SiteChoice site = findBestSite(
            block, spec, desiredCount, step, targetX, targetY,
            coreX, coreY, depA, depB, liqSrc, team, occupied, terrain
        );
        if (site == null) {
            return new AssistantPlan("Система печек: " + item.localizedName, List.of(),
                List.of("Не найдена подходящая площадка для «" + block.localizedName + "»."),
                PlanStatus.BLOCKED);
        }

        int count = site.count();
        Orientation ori = site.ori();
        int fx0 = site.fx0();
        int fy0 = site.fy0();
        int half = block.size / 2;

        List<PlanStep> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (count < desiredCount) {
            warnings.add("На выбранной площадке поместилось " + count + " из " + desiredCount + " печей.");
        }

        // 1. Place factories & reserve full cluster footprint
        for (int i = 0; i < count; i++) {
            int fx = fx0 + i * step * ori.axisDx;
            int fy = fy0 + i * step * ori.axisDy;
            reserveSquare(fx, fy, block.size, occupied);
            steps.add(new PlanStep(fx, fy, block.name, 0,
                block.localizedName + " #" + (i + 1) + " («" + item.localizedName + "») · (" + fx + ", " + fy + ")"));
        }

        // Reserve perimeter lanes so drills/pipes/power never cut across ports
        reserveClusterLanes(fx0, fy0, count, step, half, spec, ori, occupied);

        // 2. Output trunk (+out * 2 port -> +out * 3 trunk)
        CoreBuild nearestCore = findNearestCore(fx0, fy0, team, core);
        int lastS = (count - 1) * step;
        int endX = fx0 + lastS * ori.axisDx;
        int endY = fy0 + lastS * ori.axisDy;
        boolean coreTowardEnd = nearestCore == null
            || Math.hypot(endX - nearestCore.tileX(), endY - nearestCore.tileY())
               <= Math.hypot(fx0 - nearestCore.tileX(), fy0 - nearestCore.tileY());
        int outTrunkDir = coreTowardEnd ? ori.axisDir : ori.revAxisDir;
        int exitS = coreTowardEnd ? lastS : 0;
        int exitX = fx0 + exitS * ori.axisDx + 3 * ori.outDx;
        int exitY = fy0 + exitS * ori.axisDy + 3 * ori.outDy;
        int exitTrunkIdx = -1;

        for (int i = 0; i < count; i++) {
            int fx = fx0 + i * step * ori.axisDx;
            int fy = fy0 + i * step * ori.axisDy;
            steps.add(new PlanStep(
                fx + 2 * ori.outDx, fy + 2 * ori.outDy,
                Blocks.duct.name, ori.outDir,
                "Вывод «" + item.localizedName + "» в канал"
            ));
        }
        for (int s = 0; s <= lastS; s++) {
            int tx = fx0 + s * ori.axisDx + 3 * ori.outDx;
            int ty = fy0 + s * ori.axisDy + 3 * ori.outDy;
            if (s == exitS) exitTrunkIdx = steps.size();
            steps.add(new PlanStep(tx, ty, Blocks.duct.name, outTrunkDir,
                "Канал «" + item.localizedName + "»"));
        }

        // 3. Input A manifold (+in * 2 port <- +in * 3 trunk)
        int inAEntryX = fx0 - 2 * ori.axisDx + 3 * ori.inDx;
        int inAEntryY = fy0 - 2 * ori.axisDy + 3 * ori.inDy;
        boolean hasEntryA = SafeBuild.canPlace(Blocks.duct, team, inAEntryX, inAEntryY, ori.axisDir, occupied);
        if (hasEntryA) {
            occupied.add(GridPathfinder.pack(inAEntryX, inAEntryY));
            steps.add(new PlanStep(inAEntryX, inAEntryY, Blocks.duct.name, ori.axisDir,
                "Вход магистрали «" + spec.inputA().localizedName + "»"));
        } else {
            inAEntryX = fx0 - ori.axisDx + 3 * ori.inDx;
            inAEntryY = fy0 - ori.axisDy + 3 * ori.inDy;
        }
        for (int s = -1; s <= lastS - 1; s++) {
            int x = fx0 + s * ori.axisDx + 3 * ori.inDx;
            int y = fy0 + s * ori.axisDy + 3 * ori.inDy;
            boolean isPort = ((s + 1) % step) == 0;
            boolean isLast = (s == lastS - 1);
            if (isPort && isLast) {
                steps.add(new PlanStep(x, y, Blocks.duct.name, ori.outDir,
                    "Поворот «" + spec.inputA().localizedName + "» в печь"));
                steps.add(new PlanStep(x - ori.inDx, y - ori.inDy, Blocks.duct.name, ori.outDir,
                    "Вход «" + spec.inputA().localizedName + "» в печь"));
            } else if (isPort && Blocks.ductRouter.unlockedNow() && Blocks.ductRouter.environmentBuildable()) {
                steps.add(new PlanStep(x, y, Blocks.ductRouter.name, ori.axisDir,
                    "Раздача «" + spec.inputA().localizedName + "»"));
                steps.add(new PlanStep(x - ori.inDx, y - ori.inDy, Blocks.duct.name, ori.outDir,
                    "Вход «" + spec.inputA().localizedName + "» в печь"));
            } else {
                steps.add(new PlanStep(x, y, Blocks.duct.name, ori.axisDir,
                    "Магистраль «" + spec.inputA().localizedName + "»"));
            }
        }

        // 4. Input B manifold (+in * 2 bridge <- +in * 4 bridge <- +in * 5 trunk)
        int inBEntryX = fx0 + 5 * ori.inDx;
        int inBEntryY = fy0 + 5 * ori.inDy;
        if (spec.inputB() != null) {
            steps.add(new PlanStep(inBEntryX, inBEntryY, Blocks.duct.name, ori.axisDir,
                "Вход магистрали «" + spec.inputB().localizedName + "»"));
            for (int s = 1; s <= lastS + 1; s++) {
                int x = fx0 + s * ori.axisDx + 5 * ori.inDx;
                int y = fy0 + s * ori.axisDy + 5 * ori.inDy;
                boolean isPort = ((s - 1) % step) == 0;
                boolean isLast = (s == lastS + 1);
                if (isPort && isLast) {
                    steps.add(new PlanStep(x, y, Blocks.duct.name, ori.outDir,
                        "Поворот «" + spec.inputB().localizedName + "» на мост"));
                    addBridgeInputPair(steps, x - ori.inDx, y - ori.inDy, ori.outDir, spec.inputB());
                } else if (isPort && Blocks.ductRouter.unlockedNow() && Blocks.ductRouter.environmentBuildable()) {
                    steps.add(new PlanStep(x, y, Blocks.ductRouter.name, ori.axisDir,
                        "Раздача «" + spec.inputB().localizedName + "»"));
                    addBridgeInputPair(steps, x - ori.inDx, y - ori.inDy, ori.outDir, spec.inputB());
                } else {
                    steps.add(new PlanStep(x, y, Blocks.duct.name, ori.axisDir,
                        "Магистраль «" + spec.inputB().localizedName + "»"));
                }
            }
        }

        // 5. Liquid manifold on output side (+out * 2 bridge <- +out * 4 bridge <- +out * 5 trunk)
        int liqEntryX = fx0 - ori.axisDx + 5 * ori.outDx;
        int liqEntryY = fy0 - ori.axisDy + 5 * ori.outDy;
        if (spec.liquidReq() != null) {
            for (int s = -1; s <= lastS - 1; s++) {
                int x = fx0 + s * ori.axisDx + 5 * ori.outDx;
                int y = fy0 + s * ori.axisDy + 5 * ori.outDy;
                boolean isPort = ((s + 1) % step) == 0;
                boolean isLast = (s == lastS - 1);
                if (isPort && isLast) {
                    steps.add(new PlanStep(x, y, Blocks.reinforcedConduit.name, ori.inDir,
                        "Поворот «" + spec.liquidReq().localizedName + "» на мост"));
                    steps.add(new PlanStep(x + ori.inDx, y + ori.inDy, Blocks.reinforcedBridgeConduit.name, ori.inDir,
                        "Мост «" + spec.liquidReq().localizedName + "» к печи"));
                    steps.add(new PlanStep(
                        x + 3 * ori.inDx, y + 3 * ori.inDy,
                        Blocks.reinforcedBridgeConduit.name, ori.inDir,
                        "Приём «" + spec.liquidReq().localizedName + "» в печь"
                    ));
                } else if (isPort) {
                    steps.add(new PlanStep(x, y, Blocks.reinforcedLiquidRouter.name, 0,
                        "Раздача «" + spec.liquidReq().localizedName + "»"));
                    steps.add(new PlanStep(x + ori.inDx, y + ori.inDy, Blocks.reinforcedBridgeConduit.name, ori.inDir,
                        "Мост «" + spec.liquidReq().localizedName + "» к печи"));
                    steps.add(new PlanStep(
                        x + 3 * ori.inDx, y + 3 * ori.inDy,
                        Blocks.reinforcedBridgeConduit.name, ori.inDir,
                        "Приём «" + spec.liquidReq().localizedName + "» в печь"
                    ));
                } else {
                    steps.add(new PlanStep(x, y, Blocks.reinforcedConduit.name, ori.axisDir,
                        "Коллектор «" + spec.liquidReq().localizedName + "»"));
                }
            }
        }

        // 6. Wire Power & Heat FIRST (into dedicated 3-tile gaps before external ducts/pipes clutter perimeter)
        boolean blockedByInfra = false;
        List<PlanDependency> dependencies = new ArrayList<>();
        DuctThroughputPlanner ductPlanner = new DuctThroughputPlanner();
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();

        if (block.hasPower && block.consPower != null) {
            int pGenStart = steps.size();
            float neededPower = Math.max(2.0f * count, block.consPower.usage * count);
            if (PowerAuditor.needsLocalPower(fx0, fy0, team, neededPower, steps)) {
                steps.addAll(PowerAuditor.planPowerSource(fx0, fy0, team, occupied, steps));
            }
            for (int i = 0; i < count; i++) {
                addDepRange(dependencies, pGenStart, steps.size(), i, DependencyType.POWER, "Питание кластера");
            }
            for (int i = 0; i < count; i++) {
                int fx = fx0 + i * step * ori.axisDx;
                int fy = fy0 + i * step * ori.axisDy;
                int pStart = steps.size();
                List<PlanStep> pSteps = PowerRouter.routePowerToRect(fx, fy, block.size, team, occupied, steps);
                if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(fx, fy, block.size, team, steps)) {
                    warnings.add("Не удалось подключить питание к печи #" + (i + 1) + ".");
                    blockedByInfra = true;
                } else {
                    steps.addAll(pSteps);
                    addDepRange(dependencies, pStart, steps.size(), i, DependencyType.POWER, "Подключить питание печи");
                }
            }
        }

        if (needsHeat) {
            for (int i = 0; i < count; i++) {
                int fx = fx0 + i * step * ori.axisDx;
                int fy = fy0 + i * step * ori.axisDy;
                int hStart = steps.size();
                List<PlanStep> hSteps = HeatRouter.routeHeatToRect(fx, fy, block.size, spec.requiredHeat(), team, occupied, steps);
                if (hSteps.isEmpty()) {
                    warnings.add("Не удалось подвести тепло (" + (int) spec.requiredHeat() + ") к печи #" + (i + 1) + ".");
                    blockedByInfra = true;
                } else {
                    steps.addAll(hSteps);
                    addDepRange(dependencies, hStart, steps.size(), i, DependencyType.HEAT, "Подвести тепло к печи");
                }
            }
        }

        // 7. Wire Liquid into the single manifold entry
        if (spec.liquidReq() != null) {
            int lStart = steps.size();
            List<PlanStep> liq = liquidPlanner.routeLiquidToRect(
                liqEntryX, liqEntryY, 1, spec.liquidReq(), team, occupied,
                spec.liquidReq().localizedName + " в коллектор печей", true, steps
            );
            if (!liq.isEmpty()) {
                steps.addAll(liq);
                for (int i = 0; i < count; i++) {
                    addDepRange(dependencies, lStart, steps.size(), i, DependencyType.LIQUID, "Подать жидкость в кластер");
                }
            } else {
                warnings.add("Не удалось подвести «" + spec.liquidReq().localizedName + "» к коллектору печей.");
                blockedByInfra = true;
            }
        }

        // 8. Wire Input A & Input B with throughput matching (N * rate)
        int drillBudget = Math.max(count * 2, maxDrills);
        long inBBackTile = GridPathfinder.pack(inBEntryX - ori.axisDx, inBEntryY - ori.axisDy);
        boolean reservedInBBack = spec.inputB() != null && occupied.add(inBBackTile);
        int inAStart = steps.size();
        boolean inAOk = wireThroughputInput(
            spec.inputA(), spec.rateA() * count, inAEntryX, inAEntryY, drillBudget,
            terrain, allDeposits, drillSpecs, team, core, occupied, ductPlanner, liquidPlanner, steps, warnings
        );
        if (!inAOk) blockedByInfra = true;
        for (int i = 0; i < count; i++) {
            addDepRange(dependencies, inAStart, steps.size(), i, DependencyType.RESOURCE, "Подать «" + spec.inputA().localizedName + "»");
        }

        if (reservedInBBack) {
            occupied.remove(inBBackTile);
        }
        if (spec.inputB() != null) {
            int inBStart = steps.size();
            boolean inBOk = wireThroughputInput(
                spec.inputB(), spec.rateB() * count, inBEntryX, inBEntryY, drillBudget,
                terrain, allDeposits, drillSpecs, team, core, occupied, ductPlanner, liquidPlanner, steps, warnings
            );
            if (!inBOk) blockedByInfra = true;
            for (int i = 0; i < count; i++) {
                addDepRange(dependencies, inBStart, steps.size(), i, DependencyType.RESOURCE, "Подать «" + spec.inputB().localizedName + "»");
            }
        }

        // 9. Route unified output trunk to core
        if (autoConnect && nearestCore != null) {
            int outStart = steps.size();
            List<PlanStep> outRoute = GridPathfinder.routeRectToRect(
                exitX, exitY, 1,
                nearestCore.tileX(), nearestCore.tileY(), nearestCore.block.size,
                Blocks.duct, Blocks.ductBridge, team, occupied,
                "Вывод «" + item.localizedName + "» в ядро", item, ductPlanner.plannedItemMap()
            );
            if (!outRoute.isEmpty()) {
                if (exitTrunkIdx >= 0) {
                    PlanStep firstOut = outRoute.get(0);
                    int exitDir = GridPathfinder.directionBetween(exitX, exitY, firstOut.x(), firstOut.y());
                    if (exitDir != outTrunkDir) {
                        steps.set(exitTrunkIdx, new PlanStep(
                            exitX, exitY, Blocks.duct.name, exitDir,
                            "Канал «" + item.localizedName + "»"
                        ));
                    }
                }
                float clusterOutRate = 0f;
                if (block instanceof mindustry.world.blocks.production.GenericCrafter gc && gc.craftTime > 0f) {
                    int outAmt = 1;
                    if (gc.outputItem != null && gc.outputItem.item == item) {
                        outAmt = Math.max(1, gc.outputItem.amount);
                    } else if (gc.outputItems != null) {
                        for (mindustry.type.ItemStack st : gc.outputItems) {
                            if (st != null && st.item == item) {
                                outAmt = Math.max(1, st.amount);
                                break;
                            }
                        }
                    }
                    clusterOutRate = (outAmt / (gc.craftTime / 60f)) * count;
                }
                ductPlanner.recordPlannedRoute(item, outRoute, clusterOutRate, 0f);
                steps.addAll(outRoute);
                for (int i = 0; i < count; i++) {
                    addDepAfter(dependencies, i, outStart, steps.size(), DependencyType.OUTPUT, "Вывод продукции в ядро");
                }
            } else {
                warnings.add("Не удалось провести канал «" + item.localizedName + "» до ядра.");
                blockedByInfra = true;
            }
        }

        PlanCost cost = PlanCost.calculate(steps, team);
        String title = "Печи: " + block.localizedName + (count > 1 ? " ×" + count : "");
        if (!cost.affordable() || blockedByInfra) {
            if (!cost.affordable()) {
                warnings.add(0, "В ядре недостаточно ресурсов для постройки кластера печей.");
            }
            return new AssistantPlan(title, steps, warnings, PlanStatus.BLOCKED, cost, List.of(), dependencies);
        }
        return new AssistantPlan(title, steps, warnings, PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of(), dependencies);
    }

    private static void addBridgeInputPair(List<PlanStep> steps, int bx, int by, int outDir, Item item) {
        if (Blocks.ductBridge.unlockedNow() && Blocks.ductBridge.environmentBuildable()) {
            steps.add(new PlanStep(bx, by, Blocks.ductBridge.name, outDir,
                "Мост «" + item.localizedName + "» над линией"));
            int rx = bx + 2 * Geometry.d4x(outDir);
            int ry = by + 2 * Geometry.d4y(outDir);
            steps.add(new PlanStep(rx, ry, Blocks.ductBridge.name, outDir,
                "Приём «" + item.localizedName + "» в печь"));
        }
    }

    private static boolean wireThroughputInput(
        Item inputItem, double neededRate, int entryX, int entryY, int drillBudget,
        WorldTerrain terrain, List<OreDeposit> allDeposits, List<DrillSpec> drillSpecs,
        Team team, CoreBuild core, Set<Long> occupied, DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner, List<PlanStep> steps, List<String> warnings
    ) {
        List<PlanStep> tapped = ductPlanner.tapExistingItemLine(
            inputItem, entryX, entryY, 1, team, occupied, steps,
            inputItem.localizedName + " в печи", (float) Math.max(1.0, neededRate)
        );
        if (!tapped.isEmpty()) {
            steps.addAll(tapped);
            return true;
        }

        List<OreDeposit> matching = new ArrayList<>();
        for (OreDeposit dep : allDeposits) {
            if (WorldTerrain.itemFromId(dep.ore()) == inputItem && dep.freeCount(terrain) > 0) {
                matching.add(dep);
            }
        }
        matching.sort(Comparator.comparingDouble(d -> Math.hypot(d.centerX() - entryX, d.centerY() - entryY)));

        double supplied = 0.0;
        int drillsUsed = 0;
        for (OreDeposit dep : matching) {
            if (supplied >= neededRate * 0.95 || drillsUsed >= drillBudget) break;
            int remaining = drillBudget - drillsUsed;
            List<DrillSpec> ordered = MiningPlanFactory.orderSpecsForDeposit(drillSpecs, dep, terrain, team, core);
            DrillPacker.Packing best = null;
            if (MiningPlanFactory.isOptimizerEnabled()) {
                MiningLayoutOptimizer.VariantResult opt = MiningLayoutOptimizer.optimizeDeposit(
                    terrain, dep, ordered, occupied, remaining, entryX, entryY, core
                );
                if (opt != null && !opt.drills().isEmpty()) {
                    best = new DrillPacker.Packing(opt.drills(), opt.reserved());
                }
            }
            if (best == null) {
                for (DrillSpec ds : ordered) {
                    DrillPacker.Packing p = DrillPacker.pack(terrain, dep, ds, occupied, remaining, entryX, entryY);
                    if (!p.placed().isEmpty() && (best == null || p.totalRate() > best.totalRate())) {
                        best = p;
                    }
                }
            }
            if (best == null || best.placed().isEmpty()) continue;

            Set<Long> tempOcc = new HashSet<>(occupied);
            tempOcc.addAll(best.reserved());
            Block drillBlock = (Block) best.placed().get(0).spec().block;
            List<PlanStep> ductSteps = ductPlanner.routeDepositToTarget(
                best.placed(), drillBlock, inputItem, entryX, entryY, 1,
                team, tempOcc, inputItem.localizedName + " в печи"
            );
            if (ductSteps.isEmpty()) continue;

            occupied.addAll(tempOcc);
            for (DrillPacker.Placed p : best.placed()) {
                Block pb = (p.spec().block instanceof Block b) ? b : drillBlock;
                steps.add(new PlanStep(p.x(), p.y(), pb.name, p.rot(),
                    pb.localizedName + " для «" + inputItem.localizedName + "»"));
                if (pb.hasPower && pb.consPower != null) {
                    steps.addAll(PowerRouter.routePowerToRect(p.x(), p.y(), pb.size, team, occupied, steps));
                }
                if (p.spec().requiresLiquid) {
                    Liquid booster = (pb == Blocks.impactDrill) ? Liquids.water : Liquids.hydrogen;
                    steps.addAll(liquidPlanner.routeLiquidToRect(
                        p.x(), p.y(), pb.size, booster,
                        team, occupied, "Жидкость для бура", false, steps
                    ));
                }
            }
            steps.addAll(ductSteps);
            supplied += best.totalRate();
            drillsUsed += best.placed().size();
        }

        if (supplied > 0.0) {
            if (supplied < neededRate * 0.7) {
                warnings.add("Для «" + inputItem.localizedName + "» подведено " + String.format("%.1f", supplied)
                    + " / " + String.format("%.1f", neededRate) + " ед/с — при желании добавьте буры.");
            }
            return true;
        }

        if (isCraftedItem(inputItem)
            && RecipeSolver.ensureItemForced(inputItem, entryX, entryY, 1, team, core, occupied, steps, warnings, ductPlanner, liquidPlanner)) {
            return true;
        }

        List<PlanStep> fallbackTap = ductPlanner.tapExistingItemLine(
            inputItem, entryX, entryY, 1, team, occupied, steps,
            inputItem.localizedName + " в печи", 0.1f
        );
        if (!fallbackTap.isEmpty()) {
            steps.addAll(fallbackTap);
            return true;
        }
        warnings.add("Не найден источник «" + inputItem.localizedName + "» для печей — подключите линию вручную.");
        return false;
    }

    private record SiteChoice(int fx0, int fy0, int count, Orientation ori, double score) {}

    private static SiteChoice findBestSite(
        Block block, FactorySpec spec, int desiredCount, int step,
        int targetX, int targetY, int coreX, int coreY,
        OreDeposit depA, OreDeposit depB, Building liqSrc,
        Team team, Set<Long> occupied, WorldTerrain terrain
    ) {
        List<int[]> centers = new ArrayList<>();
        if (targetX >= 0 && targetY >= 0) {
            centers.add(new int[]{targetX, targetY});
        } else {
            if (depA != null && depB != null) {
                centers.add(new int[]{
                    (int) Math.round((depA.centerX() + depB.centerX() + coreX) / 3.0),
                    (int) Math.round((depA.centerY() + depB.centerY() + coreY) / 3.0)
                });
            }
            if (depA != null) centers.add(new int[]{(int) Math.round(depA.centerX()), (int) Math.round(depA.centerY())});
            if (depB != null) centers.add(new int[]{(int) Math.round(depB.centerX()), (int) Math.round(depB.centerY())});
            centers.add(new int[]{coreX, coreY});
        }

        int maxRadius = (targetX >= 0 && targetY >= 0) ? 16 : 22;
        SiteChoice best = null;

        for (int count = desiredCount; count >= 1; count--) {
            for (int[] c : centers) {
                for (int r = 0; r <= maxRadius; r += (r < 8 ? 1 : 2)) {
                    int stepDelta = r < 8 ? 1 : 2;
                    for (int dx = -r; dx <= r; dx += stepDelta) {
                        for (int dy = -r; dy <= r; dy += stepDelta) {
                            if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                            int fx0 = c[0] + dx;
                            int fy0 = c[1] + dy;
                            for (Orientation ori : Orientation.values()) {
                                if (!isSiteValid(block, count, step, spec, ori, fx0, fy0, team, occupied)) continue;
                                double score = scoreSite(
                                    fx0, fy0, count, step, block.size, ori,
                                    targetX, targetY, coreX, coreY, depA, depB, liqSrc, terrain
                                );
                                if (best == null || score < best.score()) {
                                    best = new SiteChoice(fx0, fy0, count, ori, score);
                                }
                            }
                        }
                    }
                    if (best != null && targetX >= 0 && r >= 6) break;
                }
            }
            if (best != null) break;
        }
        return best;
    }

    private static double scoreSite(
        int fx0, int fy0, int count, int step, int size, Orientation ori,
        int targetX, int targetY, int coreX, int coreY,
        OreDeposit depA, OreDeposit depB, Building liqSrc, WorldTerrain terrain
    ) {
        double cx = fx0 + ((count - 1) * step * 0.5) * ori.axisDx;
        double cy = fy0 + ((count - 1) * step * 0.5) * ori.axisDy;
        double score = 0.0;
        if (targetX >= 0 && targetY >= 0) {
            score += Math.hypot(cx - targetX, cy - targetY) * 2.5;
        } else {
            score += Math.hypot(cx - coreX, cy - coreY) * 0.55;
            if (depA != null) score += Math.hypot(cx - depA.centerX(), cy - depA.centerY()) * 0.9;
            if (depB != null) score += Math.hypot(cx - depB.centerX(), cy - depB.centerY()) * 0.9;
            if (liqSrc != null) score += Math.hypot(cx - liqSrc.tileX(), cy - liqSrc.tileY()) * 0.5;
        }
        int half = size / 2;
        for (int i = 0; i < count; i++) {
            int fx = fx0 + i * step * ori.axisDx;
            int fy = fy0 + i * step * ori.axisDy;
            for (int ox = -half; ox <= half; ox++) {
                for (int oy = -half; oy <= half; oy++) {
                    if (terrain.floorOre(fx + ox, fy + oy) != 0) {
                        score += 25.0;
                    }
                }
            }
        }
        return score;
    }

    private static boolean isSiteValid(
        Block block, int count, int step, FactorySpec spec, Orientation ori,
        int fx0, int fy0, Team team, Set<Long> occupied
    ) {
        if (Vars.world == null) return false;
        int size = block.size;
        int half = size / 2;
        int lastS = (count - 1) * step;

        // Check factories & 3-tile heat gaps
        for (int i = 0; i < count; i++) {
            int fx = fx0 + i * step * ori.axisDx;
            int fy = fy0 + i * step * ori.axisDy;
            if (!FogHelper.isDiscovered(team, fx, fy)) return false;
            if (!SafeBuild.canPlace(block, team, fx, fy, 0, occupied)) return false;
            for (int ox = -half; ox <= half; ox++) {
                for (int oy = -half; oy <= half; oy++) {
                    if (occupied.contains(GridPathfinder.pack(fx + ox, fy + oy))) return false;
                }
            }
        }

        // Check output + liquid lanes (+2..+5 out)
        int maxOut = spec.liquidReq() != null ? 5 : 3;
        for (int s = -1; s <= lastS; s++) {
            for (int d = 2; d <= maxOut; d++) {
                int tx = fx0 + s * ori.axisDx + d * ori.outDx;
                int ty = fy0 + s * ori.axisDy + d * ori.outDy;
                if (!isTileClear(tx, ty, team, occupied)) return false;
            }
        }

        // Check input lanes (+2..+5 in)
        int maxIn = spec.inputB() != null ? 5 : 3;
        for (int s = -2; s <= lastS + 1; s++) {
            for (int d = 2; d <= maxIn; d++) {
                int tx = fx0 + s * ori.axisDx + d * ori.inDx;
                int ty = fy0 + s * ori.axisDy + d * ori.inDy;
                if (!isTileClear(tx, ty, team, occupied)) return false;
            }
        }

        // Check dedicated 3-tile heat gaps between/beside factories when heat is required
        if (spec.requiredHeat() > 0.01f) {
            for (int i = 0; i < count; i++) {
                int gapStart = i * step + 2;
                boolean rightClear = true;
                for (int gs = gapStart; gs <= gapStart + 2; gs++) {
                    for (int gd = -1; gd <= 1; gd++) {
                        int gx = fx0 + gs * ori.axisDx + gd * ori.outDx;
                        int gy = fy0 + gs * ori.axisDy + gd * ori.outDy;
                        if (!isTileClear(gx, gy, team, occupied)) {
                            rightClear = false;
                            break;
                        }
                    }
                    if (!rightClear) break;
                }
                if (!rightClear && i == 0) {
                    boolean leftClear = true;
                    for (int gs = -3; gs <= -2; gs++) {
                        for (int gd = -1; gd <= 1; gd++) {
                            int gx = fx0 + gs * ori.axisDx + gd * ori.outDx;
                            int gy = fy0 + gs * ori.axisDy + gd * ori.outDy;
                            if (!isTileClear(gx, gy, team, occupied)) {
                                leftClear = false;
                                break;
                            }
                        }
                        if (!leftClear) break;
                    }
                    if (!leftClear) return false;
                } else if (!rightClear) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isTileClear(int x, int y, Team team, Set<Long> occupied) {
        if (Vars.world == null) return false;
        if (x < 2 || y < 2 || x >= Vars.world.width() - 2 || y >= Vars.world.height() - 2) return false;
        if (occupied.contains(GridPathfinder.pack(x, y))) return false;
        Tile t = Vars.world.tile(x, y);
        return SafeBuild.tileFree(x, y) && FogHelper.isDiscovered(team, x, y);
    }

    private static void reserveSquare(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int x = cx + off; x < cx + off + size; x++) {
            for (int y = cy + off; y < cy + off + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    private static void reserveClusterLanes(
        int fx0, int fy0, int count, int step, int half, FactorySpec spec, Orientation ori, Set<Long> occupied
    ) {
        int lastS = (count - 1) * step;
        int maxOut = spec.liquidReq() != null ? 5 : 3;
        for (int s = -1; s <= lastS; s++) {
            for (int d = 2; d <= maxOut; d++) {
                occupied.add(GridPathfinder.pack(
                    fx0 + s * ori.axisDx + d * ori.outDx,
                    fy0 + s * ori.axisDy + d * ori.outDy
                ));
            }
        }
        int maxIn = spec.inputB() != null ? 5 : 3;
        for (int s = -1; s <= lastS + 1; s++) {
            for (int d = 2; d <= maxIn; d++) {
                if (d == 5 && s < 0) continue;
                if (d == 3 && s == -1) continue;
                occupied.add(GridPathfinder.pack(
                    fx0 + s * ori.axisDx + d * ori.inDx,
                    fy0 + s * ori.axisDy + d * ori.inDy
                ));
            }
        }
    }

    private static CoreBuild findNearestCore(int x, int y, Team team, CoreBuild fallback) {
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

    private static void addDepRange(
        List<PlanDependency> edges, int start, int end, int dependent, DependencyType type, String desc
    ) {
        for (int i = start; i < end; i++) {
            if (i != dependent) edges.add(new PlanDependency(i, dependent, type, desc));
        }
    }

    private static void addDepAfter(
        List<PlanDependency> edges, int prereq, int start, int end, DependencyType type, String desc
    ) {
        for (int i = start; i < end; i++) {
            if (i != prereq) edges.add(new PlanDependency(prereq, i, type, desc));
        }
    }
}
