package erekirassistant.logistics;

import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.production.RecipeSolver;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.safety.SafeBuild;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Liquid;
import arc.math.geom.Geometry;
import mindustry.world.Tile;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.payloads.Constructor;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.consumers.Consume;
import mindustry.world.consumers.ConsumeItemDynamic;
import mindustry.world.consumers.ConsumeItemFilter;
import mindustry.world.consumers.ConsumeItems;
import mindustry.type.LiquidStack;
import mindustry.world.consumers.ConsumeLiquid;
import mindustry.world.consumers.ConsumeLiquidFilter;
import mindustry.world.consumers.ConsumeLiquids;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Analyzes a selected building and plans item, liquid, and power connections to the core/network. */
public final class ConnectPlanFactory {
    private ConnectPlanFactory() {}

    public static AssistantPlan create(Building target) {
        if (target == null || Vars.player == null) {
            return new AssistantPlan("Подключить к ядру", List.of(),
                List.of("Блок не выбран."), PlanStatus.BLOCKED);
        }

        Team team = Vars.player.team();
        CoreBuild core = findNearestCore(target.tileX(), target.tileY(), team);
        if (core == null) {
            return new AssistantPlan("Подключить к ядру", List.of(),
                List.of("У команды нет ядра для подключения."), PlanStatus.BLOCKED);
        }

        if (target == core) {
            return new AssistantPlan("Подключить к ядру", List.of(),
                List.of("Выбрано само ядро. Выберите производственный, добывающий или оборонный блок."),
                PlanStatus.BLOCKED);
        }

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        DuctThroughputPlanner.reservePayloadOutputPorts(team, occupied);
        List<PlanStep> allSteps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        List<PlanStep> powerSteps = new ArrayList<>();
        if (PowerRouter.needsPower(target)) {
            if (PowerAuditor.needsLocalPower(target.tileX(), target.tileY(), team, 1.5f, allSteps)) {
                powerSteps.addAll(PowerAuditor.planPowerSource(
                    target.tileX(), target.tileY(), team, occupied, allSteps));
            }
            List<PlanStep> combinedForPower = new ArrayList<>(allSteps);
            combinedForPower.addAll(powerSteps);
            List<PlanStep> routedPower = PowerRouter.routePowerToRect(
                target.tileX(), target.tileY(), target.block.size, team, occupied, combinedForPower);
            powerSteps.addAll(routedPower);
            if (routedPower.isEmpty() && powerSteps.isEmpty()) {
                warnings.add("Не удалось найти источник энергии или свободную линию для лучевых узлов.");
            } else {
                allSteps.addAll(powerSteps);
            }
        }

        if (CatapultNetworkPlanner.isCatapult(target.block)) {
            CatapultNetworkPlanner.linkSingleCatapult(target, core, team, occupied, allSteps, warnings);
        }

        DuctThroughputPlanner ductPlanner = new DuctThroughputPlanner();
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();
        List<Item> neededItems = extractNeededItems(target);
        List<Liquid> neededLiquids = extractNeededLiquids(target);
        boolean needsOutput = target.block.outputsItems() && !CatapultNetworkPlanner.isCatapult(target.block);
        boolean needsHeat = HeatRouter.needsHeat(target);
        boolean useMultiPort = MultiPortFactoryPlanner.isMultiPortFactory(target.block)
            || (neededItems.size() + neededLiquids.size() > 1);

        if (neededItems.isEmpty() && (target.block instanceof Constructor || target.block instanceof UnitFactory)) {
            warnings.add("У блока «" + target.block.localizedName
                + "» не выбран рецепт или юнит — выберите его в настройках блока, чтобы подвести ресурсы.");
        }

        if (target.block instanceof Constructor
            || target.block instanceof UnitFactory
            || target.block instanceof mindustry.world.blocks.units.Reconstructor) {
            protectPayloadOutputFront(target, occupied);
        }

        List<Item> missingItems = new ArrayList<>();
        for (Item item : neededItems) {
            if (!hasAdjacentInputFor(target, item, team)) missingItems.add(item);
        }
        List<Liquid> missingLiquids = new ArrayList<>();
        for (Liquid liq : neededLiquids) {
            if (!hasAdjacentLiquidInputFor(target, liq, team)) missingLiquids.add(liq);
        }

        MultiPortFactoryPlanner.PortSlot outputPort = null;
        List<MultiPortFactoryPlanner.PortSlot> itemPorts = new ArrayList<>();
        List<MultiPortFactoryPlanner.PortSlot> liquidPorts = new ArrayList<>();
        Set<Long> preTxOccupied = new HashSet<>(occupied);
        DuctThroughputPlanner.Snapshot ductSnap = ductPlanner.snapshot();
        LiquidThroughputPlanner.Snapshot liqSnap = liquidPlanner.snapshot();
        int preTxStepsSize = allSteps.size();
        boolean multiPortFailed = false;

        if (useMultiPort && (!missingItems.isEmpty() || !missingLiquids.isEmpty() || needsOutput || needsHeat)) {
            List<String> itemNames = new ArrayList<>(missingItems.size());
            for (Item it : missingItems) itemNames.add(it.localizedName);
            List<String> liquidNames = new ArrayList<>(missingLiquids.size());
            for (Liquid liq : missingLiquids) liquidNames.add(liq.localizedName);
            MultiPortFactoryPlanner.PortAllocationResult alloc = MultiPortFactoryPlanner.allocatePortsStrict(
                target.tileX(), target.tileY(), target.block.size,
                itemNames, liquidNames, needsHeat, needsOutput, occupied
            );
            if (!alloc.complete() || MultiPortFactoryPlanner.hasPortConflicts(alloc.ports())) {
                warnings.addAll(alloc.errors());
                multiPortFailed = true;
            } else {
                for (MultiPortFactoryPlanner.PortSlot ps : alloc.ports()) {
                    if (ps.kind() == MultiPortFactoryPlanner.PortKind.ITEM_OUT) outputPort = ps;
                    else if (ps.kind() == MultiPortFactoryPlanner.PortKind.ITEM_IN) itemPorts.add(ps);
                    else if (ps.kind() == MultiPortFactoryPlanner.PortKind.LIQUID_IN) liquidPorts.add(ps);
                    occupied.add(GridPathfinder.pack(ps.x(), ps.y()));
                }
            }
        }

        List<PlanStep> outputSteps = new ArrayList<>();
        if (needsOutput && !multiPortFailed) {
            Item outItem = detectPrimaryOutputItem(target);
            if (outputPort != null && outItem != null) {
                occupied.remove(GridPathfinder.pack(outputPort.x(), outputPort.y()));
                outputSteps = MultiPortFactoryPlanner.routeFactoryOutput(
                    target.tileX(), target.tileY(), target.block.size, outputPort,
                    core.tileX(), core.tileY(), core.block.size, outItem, team, occupied, ductPlanner);
            } else {
                if (outputPort != null) occupied.remove(GridPathfinder.pack(outputPort.x(), outputPort.y()));
                outputSteps = GridPathfinder.routeRectToRect(
                    target.tileX(), target.tileY(), target.block.size,
                    core.tileX(), core.tileY(), core.block.size,
                    Blocks.duct, Blocks.ductBridge, team, occupied, "Вывод в ядро", outItem);
            }
            if (outputSteps.isEmpty()) {
                warnings.add("Не удалось проложить дакт-маршрут от блока до ядра.");
                if (useMultiPort) multiPortFailed = true;
            } else {
                if (outItem != null) ductPlanner.recordPlannedRoute(outItem, outputSteps);
                allSteps.addAll(outputSteps);
            }
        }

        List<PlanStep> inputSteps = new ArrayList<>();
        if (!missingItems.isEmpty() && !multiPortFailed) {
            for (int idx = 0; idx < missingItems.size(); idx++) {
                Item item = missingItems.get(idx);
                MultiPortFactoryPlanner.PortSlot ipSlot = idx < itemPorts.size() ? itemPorts.get(idx) : null;
                int tx = ipSlot != null ? ipSlot.x() : target.tileX();
                int ty = ipSlot != null ? ipSlot.y() : target.tileY();
                int tSize = ipSlot != null ? 1 : target.block.size;
                if (ipSlot != null) occupied.remove(GridPathfinder.pack(ipSlot.x(), ipSlot.y()));

                List<PlanStep> tapped = new ArrayList<>(ductPlanner.tapExistingItemLine(
                    item, tx, ty, tSize,
                    team, occupied, allSteps, "Подача " + item.localizedName, 1.5f
                ));
                if (ipSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        tapped, ipSlot, Blocks.duct.name, "Подача " + item.localizedName);
                }
                if (!tapped.isEmpty() && (ipSlot == null || MultiPortFactoryPlanner.reachesPort(tapped, ipSlot))) {
                    inputSteps.addAll(tapped);
                    allSteps.addAll(tapped);
                    continue;
                }
                List<PlanStep> srcRoute = new ArrayList<>(routeItemFromNearestProducer(
                    target, tx, ty, tSize, item, team, occupied, ductPlanner, allSteps));
                if (ipSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        srcRoute, ipSlot, Blocks.duct.name, "Подача " + item.localizedName);
                }
                if (!srcRoute.isEmpty() && (ipSlot == null || MultiPortFactoryPlanner.reachesPort(srcRoute, ipSlot))) {
                    for (PlanStep rs : srcRoute) {
                        occupied.add(GridPathfinder.pack(rs.x(), rs.y()));
                    }
                    ductPlanner.recordPlannedRoute(item, srcRoute);
                    inputSteps.addAll(srcRoute);
                    allSteps.addAll(srcRoute);
                    continue;
                }
                List<PlanStep> mined = new ArrayList<>();
                if (MiningPlanFactory.wireMissingInputToBuilding(
                    item, tx, ty, tSize, 2,
                    team, occupied, ductPlanner, liquidPlanner, mined, warnings
                )) {
                    if (ipSlot != null) {
                        MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                            mined, ipSlot, Blocks.duct.name, "Подача " + item.localizedName);
                    }
                    inputSteps.addAll(mined);
                    allSteps.addAll(mined);
                    continue;
                }
                List<PlanStep> crafted = new ArrayList<>();
                if (RecipeSolver.ensureItemForced(
                    item, tx, ty, tSize, team, core, occupied, crafted, warnings, ductPlanner, liquidPlanner
                )) {
                    if (ipSlot != null) {
                        MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                            crafted, ipSlot, Blocks.duct.name, "Подача " + item.localizedName);
                    }
                    inputSteps.addAll(crafted);
                    allSteps.addAll(crafted);
                    continue;
                }
                List<PlanStep> lowFlowTap = new ArrayList<>(ductPlanner.tapExistingItemLine(
                    item, tx, ty, tSize,
                    team, occupied, allSteps, "Подача " + item.localizedName, 0.1f
                ));
                if (ipSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        lowFlowTap, ipSlot, Blocks.duct.name, "Подача " + item.localizedName);
                }
                if (!lowFlowTap.isEmpty() && (ipSlot == null || MultiPortFactoryPlanner.reachesPort(lowFlowTap, ipSlot))) {
                    inputSteps.addAll(lowFlowTap);
                    allSteps.addAll(lowFlowTap);
                } else {
                    if (DuctThroughputPlanner.hasNearbyMixedLine(target.tileX(), target.tileY(), item, team, 48.0)) {
                        warnings.add("Рядом с «" + target.block.localizedName + "» идёт смешанная линия с «"
                            + item.localizedName + "»: поставьте блок вплотную к Underflow/DuctRouter на линии, чтобы не забить боковой конвейер.");
                    } else {
                        warnings.add("Не удалось найти линию, источник или месторождение для подачи «"
                            + item.localizedName + "» к «" + target.block.localizedName + "».");
                    }
                    if (useMultiPort) multiPortFailed = true;
                }
            }
        }

        if (needsHeat && !multiPortFailed) {
            List<PlanStep> heatSteps = HeatRouter.routeHeatToRect(
                target.tileX(), target.tileY(), target.block.size,
                HeatRouter.requiredHeat(target.block), team, occupied, allSteps
            );
            if (heatSteps.isEmpty() && HeatRouter.countExistingAdjacentHeat(target.tileX(), target.tileY(), target.block.size, team) < HeatRouter.requiredHeat(target.block) - 0.01f) {
                warnings.add("Блок «" + target.block.localizedName + "» требует тепло, но рядом нет места для нагревателей.");
                if (useMultiPort) multiPortFailed = true;
            } else {
                allSteps.addAll(heatSteps);
            }
        }

        List<PlanStep> liquidSteps = new ArrayList<>();
        if (!missingLiquids.isEmpty() && !multiPortFailed) {
            for (int idx = 0; idx < missingLiquids.size(); idx++) {
                Liquid neededLiquid = missingLiquids.get(idx);
                MultiPortFactoryPlanner.PortSlot lpSlot = idx < liquidPorts.size() ? liquidPorts.get(idx) : null;
                int tx = lpSlot != null ? lpSlot.x() : target.tileX();
                int ty = lpSlot != null ? lpSlot.y() : target.tileY();
                int tSize = lpSlot != null ? 1 : target.block.size;
                if (lpSlot != null) occupied.remove(GridPathfinder.pack(lpSlot.x(), lpSlot.y()));

                List<PlanStep> route = new ArrayList<>(liquidPlanner.routeLiquidToRect(
                    tx, ty, tSize,
                    neededLiquid, team, occupied, "Жидкость (" + neededLiquid.localizedName + ")", true, allSteps));
                if (lpSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        route, lpSlot, Blocks.reinforcedConduit.name, "Жидкость (" + neededLiquid.localizedName + ")");
                }
                if (route.isEmpty() || (lpSlot != null && !MultiPortFactoryPlanner.reachesPort(route, lpSlot))) {
                    warnings.add("Не удалось найти источник или проложить трубу для жидкости «" + neededLiquid.localizedName + "».");
                    if (useMultiPort) multiPortFailed = true;
                } else {
                    liquidSteps.addAll(route);
                    allSteps.addAll(route);
                }
            }
        }

        if (useMultiPort && multiPortFailed) {
            occupied.clear();
            occupied.addAll(preTxOccupied);
            ductPlanner.restore(ductSnap);
            liquidPlanner.restore(liqSnap);
            while (allSteps.size() > preTxStepsSize) {
                allSteps.remove(allSteps.size() - 1);
            }
            return new AssistantPlan("Подключить: " + target.block.localizedName, List.of(), warnings, PlanStatus.BLOCKED);
        }

        if (allSteps.isEmpty()) {
            if (warnings.isEmpty()) {
                warnings.add("Блок «" + target.block.localizedName + "» уже обеспечен энергией и не требует новых линий.");
            }
            return new AssistantPlan("Подключить: " + target.block.localizedName, List.of(), warnings, PlanStatus.BLOCKED);
        }

        PlanCost cost = PlanCost.calculate(allSteps, team);
        if (cost.affordable()) {
            return new AssistantPlan(
                "Подключить: " + target.block.localizedName,
                allSteps,
                warnings,
                PlanStatus.WAITING_FOR_CONFIRMATION,
                cost,
                List.of()
            );
        }

        List<AssistantPlan> alternatives = buildAlternatives(team, powerSteps, outputSteps, inputSteps, liquidSteps);
        warnings.add(0, "Недостаточно ресурсов в ядре для полного подключения.");
        return new AssistantPlan(
            "Подключить: " + target.block.localizedName + " (полный план)",
            allSteps,
            warnings,
            PlanStatus.BLOCKED,
            cost,
            alternatives
        );
    }

    private static void protectPayloadOutputFront(Building target, Set<Long> occupied) {
        if (target == null || target.block == null || Vars.world == null) return;
        int size = target.block.size;
        int off = -(size - 1) / 2;
        int minX = target.tileX() + off;
        int minY = target.tileY() + off;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;
        int rot = target.rotation & 3;
        int dx = Geometry.d4(rot).x;
        int dy = Geometry.d4(rot).y;
        int perpX = -dy;
        int perpY = dx;
        int half = size / 2;
        for (int depth = 1; depth <= 2; depth++) {
            int baseX = (dx > 0 ? maxX + depth : (dx < 0 ? minX - depth : target.tileX()));
            int baseY = (dy > 0 ? maxY + depth : (dy < 0 ? minY - depth : target.tileY()));
            for (int lat = -half; lat <= half; lat++) {
                int tx = baseX + (dx != 0 ? 0 : perpX * lat);
                int ty = baseY + (dy != 0 ? 0 : perpY * lat);
                if (dx != 0) ty = target.tileY() + lat;
                if (dy != 0) tx = target.tileX() + lat;
                occupied.add(GridPathfinder.pack(tx, ty));
            }
        }
    }

    private static boolean producerOutputsItem(Building b, Item item) {
        if (b == null || b.block == null || item == null) return false;
        if (b.items != null && b.items.get(item) > 0) return true;
        if (b.block instanceof GenericCrafter gc) {
            if (gc.outputItem != null && gc.outputItem.item == item) return true;
            if (gc.outputItems != null) {
                for (ItemStack st : gc.outputItems) {
                    if (st != null && st.item == item) return true;
                }
            }
        }
        if (b.block instanceof mindustry.world.blocks.production.BeamDrill bd && Vars.world != null) {
            int rot = b.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = bd.sizeOffset;
            for (int i = 0; i < bd.size; i++) {
                int ox = dx == 0 ? b.tileX() + off + i : (dx > 0 ? b.tileX() + off + bd.size - 1 : b.tileX() + off);
                int oy = dy == 0 ? b.tileY() + off + i : (dy > 0 ? b.tileY() + off + bd.size - 1 : b.tileY() + off);
                for (int dist = 1; dist <= bd.range; dist++) {
                    Tile t = Vars.world.tile(ox + dx * dist, oy + dy * dist);
                    if (t == null) break;
                    if (t.solid()) {
                        if (t.wallDrop() == item) return true;
                        break;
                    }
                }
            }
        }
        if (b.block instanceof mindustry.world.blocks.production.Drill dr && Vars.world != null) {
            int off = -(dr.size - 1) / 2;
            for (int dx = 0; dx < dr.size; dx++) {
                for (int dy = 0; dy < dr.size; dy++) {
                    Tile t = Vars.world.tile(b.tileX() + off + dx, b.tileY() + off + dy);
                    if (t != null && t.drop() == item) return true;
                }
            }
        }
        if (b.block instanceof mindustry.world.blocks.production.WallCrafter wc && Vars.world != null && wc.output == item) {
            int rot = b.rotation & 3;
            int dx = Geometry.d4(rot).x;
            int dy = Geometry.d4(rot).y;
            int off = wc.sizeOffset;
            for (int i = 0; i < wc.size; i++) {
                int wx = dx == 0 ? b.tileX() + off + i : (dx > 0 ? b.tileX() + off + wc.size : b.tileX() + off - 1);
                int wy = dy == 0 ? b.tileY() + off + i : (dy > 0 ? b.tileY() + off + wc.size : b.tileY() + off - 1);
                Tile t = Vars.world.tile(wx, wy);
                if (t != null && t.solid() && t.wallDrop() == item) return true;
            }
        }
        return false;
    }

    private static List<PlanStep> routeItemFromNearestProducer(
        Building target, int tx, int ty, int tSize, Item item, Team team, Set<Long> occupied,
        DuctThroughputPlanner ductPlanner, List<PlanStep> allSteps
    ) {
        if (team == null || target == null || item == null) return List.of();
        record ProducerCand(Building building, double dist, int load) {}
        List<ProducerCand> cands = new ArrayList<>();
        if (team.data() == null || team.data().buildings == null) return List.of();
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b == target || b.block == null) continue;
            if (!b.block.outputsItems() || b.block instanceof mindustry.world.blocks.storage.CoreBlock) continue;
            if (b.block == Blocks.duct || b.block == Blocks.armoredDuct || b.block == Blocks.ductRouter
                || b.block == Blocks.overflowDuct || b.block == Blocks.underflowDuct || b.block == Blocks.ductBridge
                || b.block == Blocks.surgeConveyor || b.block == Blocks.surgeRouter) continue;
            if (!producerOutputsItem(b, item)) continue;
            if (!erekirassistant.units.UnitProductionPlanFactory.isProducerReady(b)) continue;
            double d = Math.hypot(b.tileX() - target.tileX(), b.tileY() - target.tileY());
            if (d <= 320.0) {
                int load = erekirassistant.units.UnitProductionPlanFactory.countProducerOutgoingConnections(
                    b.tileX(), b.tileY(), b.block.size, team, allSteps);
                cands.add(new ProducerCand(b, d, load));
            }
        }
        cands.sort(java.util.Comparator.comparingDouble(c -> c.dist() + c.load() * 45.0));
        for (int i = 0; i < Math.min(10, cands.size()); i++) {
            Building src = cands.get(i).building();
            List<PlanStep> route = GridPathfinder.routeRectToRect(
                src.tileX(), src.tileY(), src.block.size,
                tx, ty, tSize,
                Blocks.duct, Blocks.ductBridge, team, occupied, "Подача " + item.localizedName,
                item, ductPlanner != null ? ductPlanner.plannedItemMap() : null
            );
            if (!route.isEmpty()) {
                return route;
            }
        }
        return List.of();
    }

    private static Item detectPrimaryOutputItem(Building target) {
        if (target == null) return null;
        if (target.items != null && target.items.total() > 0) {
            return target.items.first();
        }
        if (target.tile != null && target.tile.drop() != null) {
            return target.tile.drop();
        }
        return null;
    }

    private static List<Item> extractNeededItems(Building target) {
        List<Item> items = new ArrayList<>();
        if (target.block.consumers == null) return items;
        for (Consume c : target.block.consumers) {
            if (c instanceof ConsumeItems ci && ci.items != null) {
                for (ItemStack stack : ci.items) {
                    if (stack != null && stack.item != null && !items.contains(stack.item)) {
                        items.add(stack.item);
                    }
                }
            } else if (c instanceof ConsumeItemDynamic cid && cid.items != null) {
                ItemStack[] dynamic = cid.items.get(target);
                if (dynamic != null) {
                    for (ItemStack stack : dynamic) {
                        if (stack != null && stack.item != null && !items.contains(stack.item)) {
                            items.add(stack.item);
                        }
                    }
                }
            } else if (c instanceof ConsumeItemFilter cif && cif.filter != null) {
                Item picked = pickFilteredItem(cif, target);
                if (picked != null && !items.contains(picked)) {
                    items.add(picked);
                }
            }
        }
        if (items.isEmpty() && target instanceof Constructor.ConstructorBuild cb && cb.recipe != null && cb.recipe.requirements != null) {
            for (ItemStack stack : cb.recipe.requirements) {
                if (stack != null && stack.item != null && !items.contains(stack.item)) {
                    items.add(stack.item);
                }
            }
        }
        return items;
    }

    private static Item pickFilteredItem(ConsumeItemFilter cif, Building target) {
        if (target != null && target.items != null && target.items.total() > 0 && Vars.content != null) {
            for (Item it : Vars.content.items()) {
                if (it != null && target.items.get(it) > 0 && cif.filter.get(it)) {
                    return it;
                }
            }
        }
        Item[] preferred = {
            Items.beryllium, Items.graphite, Items.tungsten, Items.thorium,
            Items.oxide, Items.carbide, Items.silicon, Items.surgeAlloy,
            Items.phaseFabric, Items.sand
        };
        CoreBuild core = target != null && target.team != null ? target.team.core() : null;
        if (core != null && core.items != null) {
            for (Item it : preferred) {
                if (it != null && cif.filter.get(it) && core.items.get(it) > 0) {
                    return it;
                }
            }
        }
        for (Item it : preferred) {
            if (it != null && cif.filter.get(it)) {
                return it;
            }
        }
        if (Vars.content != null) {
            for (Item it : Vars.content.items()) {
                if (it != null && cif.filter.get(it)) {
                    return it;
                }
            }
        }
        return null;
    }

    private static List<Liquid> extractNeededLiquids(Building target) {
        List<Liquid> liquids = new ArrayList<>();
        if (target.block.consumers == null) return liquids;
        for (Consume c : target.block.consumers) {
            if (c == null || c.optional || c.booster) continue;
            if (c instanceof ConsumeLiquid cl && cl.liquid != null && !liquids.contains(cl.liquid)) {
                liquids.add(cl.liquid);
            } else if (c instanceof ConsumeLiquids cls && cls.liquids != null) {
                for (LiquidStack ls : cls.liquids) {
                    if (ls != null && ls.liquid != null && !liquids.contains(ls.liquid)) {
                        liquids.add(ls.liquid);
                    }
                }
            } else if (c instanceof ConsumeLiquidFilter clf && clf.filter != null) {
                Liquid picked = pickFilteredLiquid(clf, target);
                if (picked != null && !liquids.contains(picked)) {
                    liquids.add(picked);
                }
            }
        }
        return liquids;
    }

    private static Liquid pickFilteredLiquid(ConsumeLiquidFilter clf, Building target) {
        if (target != null && target.liquids != null && target.liquids.currentAmount() > 0.01f) {
            Liquid cur = target.liquids.current();
            if (cur != null && clf.filter.get(cur)) {
                return cur;
            }
        }
        Liquid[] preferred = {
            Liquids.water, Liquids.ozone, Liquids.hydrogen, Liquids.nitrogen,
            Liquids.cyanogen, Liquids.arkycite, Liquids.slag
        };
        for (Liquid liq : preferred) {
            if (liq != null && clf.filter.get(liq)) {
                return liq;
            }
        }
        if (Vars.content != null) {
            for (Liquid liq : Vars.content.liquids()) {
                if (liq != null && clf.filter.get(liq)) {
                    return liq;
                }
            }
        }
        return null;
    }

    private static List<AssistantPlan> buildAlternatives(
        Team team,
        List<PlanStep> powerSteps,
        List<PlanStep> outputSteps,
        List<PlanStep> inputSteps,
        List<PlanStep> liquidSteps
    ) {
        List<AssistantPlan> alts = new ArrayList<>();
        addIfAffordable(alts, "Только энергия", powerSteps, team);
        addIfAffordable(alts, "Только вывод в ядро", outputSteps, team);
        addIfAffordable(alts, "Только подача из ядра", inputSteps, team);
        addIfAffordable(alts, "Только жидкость", liquidSteps, team);
        return alts;
    }

    private static void addIfAffordable(List<AssistantPlan> alts, String name, List<PlanStep> steps, Team team) {
        if (steps == null || steps.isEmpty()) return;
        PlanCost cost = PlanCost.calculate(steps, team);
        if (cost.affordable()) {
            alts.add(new AssistantPlan(name, steps, List.of("Частичное подключение под текущие ресурсы ядра."),
                PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of()));
        }
    }

    private static CoreBuild findNearestCore(int x, int y, Team team) {
        if (team == null) return null;
        CoreBuild best = team.core();
        if (team.cores() == null || team.cores().isEmpty()) return best;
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

    private static boolean hasAdjacentInputFor(Building target, Item item, Team team) {
        if (Vars.world == null || target == null || item == null) return false;
        int size = target.block.size;
        int off = -(size - 1) / 2;
        int minX = target.tileX() + off;
        int minY = target.tileY() + off;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;
        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int y = minY - 1; y <= maxY + 1; y++) {
                boolean onPerimeter = (x == minX - 1 || x == maxX + 1 || y == minY - 1 || y == maxY + 1);
                boolean isCorner = (x == minX - 1 || x == maxX + 1) && (y == minY - 1 || y == maxY + 1);
                if (!onPerimeter || isCorner) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null || t.build.team != team) continue;
                Building adj = t.build;
                boolean feedsTarget = false;
                if (adj.block == Blocks.ductRouter || adj.block == Blocks.surgeRouter
                    || adj.block == Blocks.overflowDuct || adj.block == Blocks.underflowDuct) {
                    feedsTarget = adj.nearby((adj.rotation + 2) & 3) != target;
                } else if (adj.block == Blocks.duct || adj.block == Blocks.armoredDuct
                    || adj.block == Blocks.surgeConveyor || adj.block == Blocks.ductUnloader) {
                    feedsTarget = adj.nearby(adj.rotation & 3) == target;
                } else if (adj.block == Blocks.ductBridge) {
                    feedsTarget = adj.nearby(adj.rotation & 3) == target
                        && (!(adj instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild db) || db.findLink() == null);
                } else if (adj.block.outputsItems()
                    && !(adj.block instanceof mindustry.world.blocks.distribution.Duct)
                    && !(adj.block instanceof mindustry.world.blocks.distribution.StackConveyor)
                    && !(adj.block instanceof mindustry.world.blocks.distribution.StackRouter)
                    && !(adj.block instanceof mindustry.world.blocks.storage.CoreBlock)) {
                    feedsTarget = true;
                }
                if (feedsTarget && adj.items != null && adj.items.get(item) > 0) return true;
            }
        }
        return false;
    }

    private static boolean hasAdjacentLiquidInputFor(Building target, Liquid liquid, Team team) {
        if (Vars.world == null || target == null || liquid == null) return false;
        int size = target.block.size;
        int off = -(size - 1) / 2;
        int minX = target.tileX() + off;
        int minY = target.tileY() + off;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;
        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int y = minY - 1; y <= maxY + 1; y++) {
                boolean onPerimeter = (x == minX - 1 || x == maxX + 1 || y == minY - 1 || y == maxY + 1);
                boolean isCorner = (x == minX - 1 || x == maxX + 1) && (y == minY - 1 || y == maxY + 1);
                if (!onPerimeter || isCorner) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null || t.build.team != team) continue;
                Building adj = t.build;
                if (adj.liquids == null || adj.liquids.get(liquid) <= 0.01f) continue;
                boolean feedsTarget = adj.block == Blocks.reinforcedLiquidRouter
                    || adj.block == Blocks.liquidRouter;
                if (!feedsTarget && (adj.block == Blocks.reinforcedBridgeConduit)) {
                    feedsTarget = adj.nearby(adj.rotation & 3) == target
                        && (!(adj instanceof mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild db) || db.findLink() == null);
                }
                if (!feedsTarget && adj.block instanceof Conduit) {
                    Building fwd = adj.nearby(adj.rotation & 3);
                    feedsTarget = fwd == target;
                }
                if (!feedsTarget && adj.block.outputsLiquid && !(adj.block instanceof Conduit)) {
                    feedsTarget = true;
                }
                if (feedsTarget) return true;
            }
        }
        return false;
    }
}
