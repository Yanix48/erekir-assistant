package erekirassistant.production;

import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.LiquidThroughputPlanner;
import erekirassistant.logistics.MultiPortFactoryPlanner;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.planning.ErekirRules;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recursive Erekir crafting chain solver for intermediate & late-game resources
 * (Silicon, Oxide, Carbide, Phase Fabric, Surge Alloy, Cyanogen, Nitrogen, Neoplasm),
 * wiring required power, heat, fluid, and item inputs atomically with strict rollback.
 */
public final class RecipeSolver {
    private RecipeSolver() {}

    /** Computes balanced recursive production requirements via {@link ProductionBalancer}. */
    public static ProductionBalancer.BalanceReport planBalancedChain(
        String product, double targetRatePerSec, int existingFactories
    ) {
        return ProductionBalancer.calculateBalance(product, targetRatePerSec, existingFactories);
    }

    /** Pure transactional check for unit testing without live Mindustry world state. */
    public static boolean evaluateProducerTransaction(
        boolean powerSatisfied,
        boolean heatSatisfied,
        boolean liquidsSatisfied,
        boolean itemsSatisfied,
        boolean outputSatisfied
    ) {
        return powerSatisfied && heatSatisfied && liquidsSatisfied && itemsSatisfied && outputSatisfied;
    }

    public static boolean ensureIngredients(
        ItemStack[] requirements,
        int anchorX,
        int anchorY,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        if (requirements == null || team == null || core == null) return false;

        Set<Long> tempOccupied = new HashSet<>(occupied);
        List<PlanStep> tempSteps = new ArrayList<>(outSteps);
        List<String> tempWarnings = new ArrayList<>();
        for (ItemStack req : requirements) {
            if (req == null || req.item == null) continue;
            if (!ensureItem(req.item, anchorX, anchorY, team, core, tempOccupied, tempSteps, tempWarnings)) {
                if (outWarnings != null) outWarnings.addAll(tempWarnings);
                return false;
            }
        }
        occupied.clear();
        occupied.addAll(tempOccupied);
        outSteps.clear();
        outSteps.addAll(tempSteps);
        if (outWarnings != null) outWarnings.addAll(tempWarnings);
        return true;
    }

    public static boolean ensureFluidChain(
        Liquid liquid,
        int anchorX,
        int anchorY,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        return ensureFluidChain(liquid, anchorX, anchorY, 3, team, occupied, outSteps, outWarnings);
    }

    public static boolean ensureFluidChain(
        Liquid liquid,
        int anchorX,
        int anchorY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        if (liquid == null || team == null) return false;
        int tSize = Math.max(1, targetSize);
        if (liquid == Liquids.cyanogen || liquid == Liquids.ozone || liquid == Liquids.hydrogen
            || liquid == Liquids.nitrogen || liquid == Liquids.slag || liquid == Liquids.arkycite
            || liquid == Liquids.water) {
            LiquidThroughputPlanner lp = new LiquidThroughputPlanner();
            List<PlanStep> route = lp.routeLiquidToRect(
                anchorX, anchorY, tSize, liquid, team, occupied,
                "Жидкость (" + liquid.localizedName + ")", true, outSteps
            );
            if (!route.isEmpty()) {
                outSteps.addAll(route);
                return true;
            } else {
                if (outWarnings != null) {
                    outWarnings.add("Не удалось обеспечить подачу жидкости «" + liquid.localizedName + "».");
                }
                return false;
            }
        } else if (liquid == Liquids.neoplasm) {
            Set<Long> tempOcc = new HashSet<>(occupied);
            List<PlanStep> reactor = PowerAuditor.planNeoplasiaReactor(
                anchorX, anchorY, team, tempOcc, outSteps, outWarnings
            );
            if (!reactor.isEmpty()) {
                PlanStep rStep = reactor.get(0);
                List<PlanStep> pipe = GridPathfinder.routeRectToRect(
                    rStep.x(), rStep.y(), Blocks.neoplasiaReactor.size,
                    anchorX, anchorY, tSize,
                    Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                    team, tempOcc, "Неоплазма от реактора"
                );
                if (pipe.isEmpty()) {
                    if (outWarnings != null) {
                        outWarnings.add("Не удалось проложить трубу неоплазмы от реактора до цели.");
                    }
                    return false;
                }
                occupied.addAll(tempOcc);
                outSteps.addAll(reactor);
                outSteps.addAll(pipe);
                return true;
            }
            return false;
        }
        return false;
    }

    /** Builds a local production line for a crafted item even if core stock >= 40 (needed for continuous unit supply). */
    public static boolean ensureItemForced(
        Item item,
        int anchorX,
        int anchorY,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        return ensureItemForced(item, anchorX, anchorY, 3, team, core, occupied, outSteps, outWarnings);
    }

    public static boolean ensureItemForced(
        Item item,
        int anchorX,
        int anchorY,
        int targetSize,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        return ensureItemForced(item, anchorX, anchorY, targetSize, team, core, occupied, outSteps, outWarnings, null, null);
    }

    public static boolean ensureItemForced(
        Item item,
        int anchorX,
        int anchorY,
        int targetSize,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings,
        DuctThroughputPlanner sharedDuctPlanner,
        LiquidThroughputPlanner sharedLiquidPlanner
    ) {
        if (item == null || team == null) return false;
        int tSize = Math.max(1, targetSize);
        if (item == Items.silicon) {
            return tryAddProducer(Blocks.siliconArcFurnace, "кремния", anchorX, anchorY, tSize, team, occupied, outSteps, outWarnings, item, sharedDuctPlanner, sharedLiquidPlanner);
        } else if (item == Items.oxide) {
            return tryAddProducer(Blocks.oxidationChamber, "оксида", anchorX, anchorY, tSize, team, occupied, outSteps, outWarnings, item, sharedDuctPlanner, sharedLiquidPlanner);
        } else if (item == Items.carbide) {
            return tryAddProducer(Blocks.carbideCrucible, "карбида", anchorX, anchorY, tSize, team, occupied, outSteps, outWarnings, item, sharedDuctPlanner, sharedLiquidPlanner);
        } else if (item == Items.phaseFabric) {
            return tryAddProducer(Blocks.phaseSynthesizer, "фазовой ткани", anchorX, anchorY, tSize, team, occupied, outSteps, outWarnings, item, sharedDuctPlanner, sharedLiquidPlanner);
        } else if (item == Items.surgeAlloy) {
            Set<Long> tempOccupied = new HashSet<>(occupied);
            List<PlanStep> tempSteps = new ArrayList<>(outSteps);
            List<String> tempWarnings = new ArrayList<>();
            boolean hasSiliconInCore = core != null && core.items.get(Items.silicon) >= 40;
            if (!hasSiliconInCore
                && !ensureItemForced(Items.silicon, anchorX, anchorY, tSize, team, core, tempOccupied, tempSteps, tempWarnings, sharedDuctPlanner, sharedLiquidPlanner)) {
                if (outWarnings != null) {
                    outWarnings.addAll(tempWarnings);
                    outWarnings.add("Цепочка «кинетического сплава» отклонена: не обеспечен кремний.");
                }
                return false;
            }
            boolean addedSurge = tryAddProducer(
                Blocks.surgeCrucible, "кинетического сплава", anchorX, anchorY, tSize, team, tempOccupied, tempSteps, tempWarnings, item, sharedDuctPlanner, sharedLiquidPlanner);
            if (!addedSurge) {
                if (outWarnings != null) outWarnings.addAll(tempWarnings);
                return false;
            }
            occupied.clear();
            occupied.addAll(tempOccupied);
            outSteps.clear();
            outSteps.addAll(tempSteps);
            if (outWarnings != null) outWarnings.addAll(tempWarnings);
            return true;
        }
        return false;
    }

    private static boolean ensureItem(
        Item item,
        int anchorX,
        int anchorY,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        boolean infinite = Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources;
        if (infinite || (core != null && core.items.get(item) >= 40)) return true;

        if (item == Items.silicon) {
            for (PlanStep st : outSteps) {
                if (st != null && Blocks.siliconArcFurnace.name.equals(st.blockName())) return true;
            }
            return tryAddProducer(Blocks.siliconArcFurnace, "кремния", anchorX, anchorY, team, occupied, outSteps, outWarnings, item);
        } else if (item == Items.oxide) {
            return tryAddProducer(Blocks.oxidationChamber, "оксида", anchorX, anchorY, team, occupied, outSteps, outWarnings, item);
        } else if (item == Items.carbide) {
            return tryAddProducer(Blocks.carbideCrucible, "карбида", anchorX, anchorY, team, occupied, outSteps, outWarnings, item);
        } else if (item == Items.phaseFabric) {
            return tryAddProducer(Blocks.phaseSynthesizer, "фазовой ткани", anchorX, anchorY, team, occupied, outSteps, outWarnings, item);
        } else if (item == Items.surgeAlloy) {
            Set<Long> tempOccupied = new HashSet<>(occupied);
            List<PlanStep> tempSteps = new ArrayList<>(outSteps);
            List<String> tempWarnings = new ArrayList<>();
            if (!ensureItem(Items.silicon, anchorX, anchorY, team, core, tempOccupied, tempSteps, tempWarnings)) {
                if (outWarnings != null) {
                    outWarnings.addAll(tempWarnings);
                    outWarnings.add("Цепочка «кинетического сплава» отклонена: не обеспечен кремний.");
                }
                return false;
            }
            boolean addedSurge = tryAddProducer(
                Blocks.surgeCrucible, "кинетического сплава", anchorX, anchorY, team, tempOccupied, tempSteps, tempWarnings, item);
            if (!addedSurge) {
                if (outWarnings != null) outWarnings.addAll(tempWarnings);
                return false;
            }
            occupied.clear();
            occupied.addAll(tempOccupied);
            outSteps.clear();
            outSteps.addAll(tempSteps);
            if (outWarnings != null) outWarnings.addAll(tempWarnings);
            return true;
        }
        return true; // Raw ore or non-crafted item
    }

    private static final ThreadLocal<Set<String>> ACTIVE_ITEM_CHAIN = ThreadLocal.withInitial(HashSet::new);

    private static boolean tryAddProducer(
        Block block,
        String label,
        int anchorX,
        int anchorY,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings,
        Item outputItem
    ) {
        return tryAddProducer(block, label, anchorX, anchorY, 3, team, occupied, outSteps, outWarnings, outputItem);
    }

    private static boolean tryAddProducer(
        Block block,
        String label,
        int anchorX,
        int anchorY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings,
        Item outputItem
    ) {
        return tryAddProducer(block, label, anchorX, anchorY, targetSize, team, occupied, outSteps, outWarnings, outputItem, null, null);
    }

    private static boolean tryAddProducer(
        Block block,
        String label,
        int anchorX,
        int anchorY,
        int targetSize,
        Team team,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings,
        Item outputItem,
        DuctThroughputPlanner sharedDuctPlanner,
        LiquidThroughputPlanner sharedLiquidPlanner
    ) {
        if (block == null || !block.unlockedNow() || !block.environmentBuildable()) {
            if (outWarnings != null && block != null) {
                outWarnings.add("Рецепт «" + block.localizedName + "» недоступен в текущем секторе.");
            }
            return false;
        }
        Set<String> chain = ACTIVE_ITEM_CHAIN.get();
        if (!chain.add(block.name)) {
            if (outWarnings != null) {
                outWarnings.add("Обнаружена циклическая зависимость при расчёте рецепта «" + block.localizedName + "».");
            }
            return false;
        }

        DuctThroughputPlanner dp = sharedDuctPlanner != null ? sharedDuctPlanner : new DuctThroughputPlanner();
        LiquidThroughputPlanner lp = sharedLiquidPlanner != null ? sharedLiquidPlanner : new LiquidThroughputPlanner();
        DuctThroughputPlanner.Snapshot dpSnap = dp.snapshot();
        LiquidThroughputPlanner.Snapshot lpSnap = lp.snapshot();
        boolean committed = false;
        try {
            if (team.data() != null && team.data().getCount(block) > 0 && outputItem == null) return false;
            if (outputItem == null) {
                for (PlanStep st : outSteps) {
                    if (block.name.equals(st.blockName())) return false;
                }
            }

            int[] pos = findBuildSiteNear(anchorX, anchorY, block, team, occupied, 3, 20);
            if (pos == null) {
                if (outWarnings != null) {
                    outWarnings.add("Не найдено площадки для «" + block.localizedName + "» (" + label + ").");
                }
                return false;
            }

            Set<Long> tempOccupied = new HashSet<>(occupied);
            List<PlanStep> localSteps = new ArrayList<>();
            List<String> localWarnings = new ArrayList<>();

            markFootprint(pos[0], pos[1], block.size, tempOccupied);
            localSteps.add(new PlanStep(
                pos[0], pos[1], block.name, 0,
                "Цепочка: " + block.localizedName + " для " + label + " · (" + pos[0] + ", " + pos[1] + ")"
            ));

            List<PlanStep> combined = new ArrayList<>(outSteps);
            combined.addAll(localSteps);

            // 1. Mandatory Power check (transactional)
            boolean powerOk = true;
            if (block.hasPower && block.consPower != null) {
                List<PlanStep> powerSteps = PowerRouter.routePowerToRect(pos[0], pos[1], block.size, team, tempOccupied, combined);
                float reqPower = Math.max(0.1f, block.consPower.usage);
                if (powerSteps.isEmpty() && PowerAuditor.needsLocalPower(pos[0], pos[1], team, reqPower, combined)) {
                    List<PlanStep> localGen = PowerAuditor.planPowerSource(pos[0], pos[1], team, tempOccupied, combined);
                    if (!localGen.isEmpty()) {
                        localSteps.addAll(localGen);
                        combined.addAll(localGen);
                        powerSteps = PowerRouter.routePowerToRect(pos[0], pos[1], block.size, team, tempOccupied, combined);
                    }
                }
                if (powerSteps.isEmpty() && PowerAuditor.needsLocalPower(pos[0], pos[1], team, reqPower, combined)) {
                    powerOk = false;
                    if (outWarnings != null) {
                        outWarnings.add("Блок «" + block.localizedName + "» отклонён: не удалось подключить питание.");
                    }
                } else {
                    localSteps.addAll(powerSteps);
                    combined.addAll(powerSteps);
                }
            }
            if (!powerOk) return false;

            // 2. Mandatory Heat check (transactional)
            boolean heatOk = true;
            float reqHeat = HeatRouter.requiredHeat(block);
            if (reqHeat > 0.01f) {
                List<PlanStep> heatSteps = HeatRouter.routeHeatToRect(
                    pos[0], pos[1], block.size, reqHeat, team, tempOccupied, combined
                );
                if (heatSteps.isEmpty()) {
                    heatOk = false;
                    if (outWarnings != null) {
                        outWarnings.add("Блок «" + block.localizedName + "» отклонён: не удалось подвести тепло (" + (int) reqHeat + ").");
                    }
                    return false;
                }
                localSteps.addAll(heatSteps);
                combined.addAll(heatSteps);
            }

            // Allocate dedicated perimeter PortSlots via MultiPortFactoryPlanner
            List<Liquid> reqLiquids = requiredLiquidsFor(block);
            List<Item> reqItems = requiredItemsFor(block);
            List<String> itemNames = new ArrayList<>(reqItems.size());
            for (Item ri : reqItems) itemNames.add(ri.localizedName);
            List<String> liquidNames = new ArrayList<>(reqLiquids.size());
            for (Liquid rl : reqLiquids) liquidNames.add(rl.localizedName);

            MultiPortFactoryPlanner.PortAllocationResult portAlloc = MultiPortFactoryPlanner.allocatePortsStrict(
                pos[0], pos[1], block.size, itemNames, liquidNames, false, outputItem != null, tempOccupied
            );
            if (!portAlloc.complete()) {
                if (outWarnings != null) outWarnings.addAll(portAlloc.errors());
                return false;
            }
            List<MultiPortFactoryPlanner.PortSlot> itemPorts = new ArrayList<>();
            List<MultiPortFactoryPlanner.PortSlot> liquidPorts = new ArrayList<>();
            MultiPortFactoryPlanner.PortSlot outputPort = null;
            for (MultiPortFactoryPlanner.PortSlot ps : portAlloc.ports()) {
                if (ps.kind() == MultiPortFactoryPlanner.PortKind.ITEM_IN) itemPorts.add(ps);
                else if (ps.kind() == MultiPortFactoryPlanner.PortKind.LIQUID_IN) liquidPorts.add(ps);
                else if (ps.kind() == MultiPortFactoryPlanner.PortKind.ITEM_OUT) outputPort = ps;
            }

            // 3. Mandatory Liquid inputs check (transactional, routed to dedicated PortSlots)
            boolean liquidsOk = true;
            boolean itemsOk = true;
            boolean outputOk = true;
            for (int i = 0; i < reqLiquids.size(); i++) {
                Liquid reqLiquid = reqLiquids.get(i);
                MultiPortFactoryPlanner.PortSlot lpSlot = i < liquidPorts.size() ? liquidPorts.get(i) : null;
                int tx = lpSlot != null ? lpSlot.x() : pos[0];
                int ty = lpSlot != null ? lpSlot.y() : pos[1];
                int tSize = lpSlot != null ? 1 : block.size;
                List<PlanStep> lSteps = new ArrayList<>(lp.routeLiquidToRect(
                    tx, ty, tSize, reqLiquid, team, tempOccupied,
                    reqLiquid.localizedName + " для " + block.localizedName, true, combined
                ));
                if (lpSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        lSteps, lpSlot, Blocks.reinforcedConduit.name,
                        reqLiquid.localizedName + " -> вход " + block.localizedName
                    );
                }
                if (lSteps.isEmpty() || (lpSlot != null && !MultiPortFactoryPlanner.reachesPort(lSteps, lpSlot))) {
                    if (outWarnings != null) {
                        outWarnings.add("Блок «" + block.localizedName + "» отклонён: не удалось подвести жидкость «"
                            + reqLiquid.localizedName + "».");
                    }
                    return false;
                }
                localSteps.addAll(lSteps);
                combined.addAll(lSteps);
                if (lpSlot != null) tempOccupied.add(GridPathfinder.pack(lpSlot.x(), lpSlot.y()));
            }

            // 4. Mandatory Item inputs check (transactional, routed to dedicated PortSlots)

            for (int i = 0; i < reqItems.size(); i++) {
                Item reqItem = reqItems.get(i);
                MultiPortFactoryPlanner.PortSlot ipSlot = i < itemPorts.size() ? itemPorts.get(i) : null;
                int tx = ipSlot != null ? ipSlot.x() : pos[0];
                int ty = ipSlot != null ? ipSlot.y() : pos[1];
                int tSize = ipSlot != null ? 1 : block.size;
                List<PlanStep> tapped = new ArrayList<>(dp.tapExistingItemLine(
                    reqItem, tx, ty, tSize, team, tempOccupied, combined,
                    "Подача " + reqItem.localizedName + " в " + block.localizedName, 1.5f
                ));
                if (ipSlot != null) {
                    MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                        tapped, ipSlot, Blocks.duct.name,
                        reqItem.localizedName + " -> вход " + block.localizedName
                    );
                }
                if (!tapped.isEmpty()
                    && (ipSlot == null || (MultiPortFactoryPlanner.reachesPort(tapped, ipSlot)
                        && MultiPortFactoryPlanner.hasValidPortDirection(tapped, ipSlot)))) {
                    localSteps.addAll(tapped);
                    combined.addAll(tapped);
                    if (ipSlot != null) tempOccupied.add(GridPathfinder.pack(ipSlot.x(), ipSlot.y()));
                    continue;
                }
                List<PlanStep> mined = new ArrayList<>();
                if (MiningPlanFactory.wireMissingInputToBuilding(
                    reqItem, tx, ty, tSize, 2, team, tempOccupied, dp, lp, mined, localWarnings)) {
                    if (ipSlot != null) {
                        MultiPortFactoryPlanner.appendPortEntryIfAdjacent(
                            mined, ipSlot, Blocks.duct.name,
                            reqItem.localizedName + " -> вход " + block.localizedName
                        );
                    }
                    boolean minedPortOk = ipSlot == null
                        || (MultiPortFactoryPlanner.reachesPort(mined, ipSlot)
                            && MultiPortFactoryPlanner.hasValidPortDirection(mined, ipSlot));
                    if (minedPortOk) {
                        localSteps.addAll(mined);
                        combined.addAll(mined);
                        if (ipSlot != null) tempOccupied.add(GridPathfinder.pack(ipSlot.x(), ipSlot.y()));
                    } else {
                        if (outWarnings != null) {
                            outWarnings.add("Блок «" + block.localizedName + "» отклонён: маршрут для «"
                                + reqItem.localizedName + "» не дошёл до выделенного порта.");
                        }
                        return false;
                    }
                } else {
                    if (outWarnings != null) {
                        outWarnings.add("Блок «" + block.localizedName + "» отклонён: не обеспечен вход «"
                            + reqItem.localizedName + "».");
                    }
                    return false;
                }
            }

            // 5. Mandatory Product Output check (transactional via MultiPortFactoryPlanner.routeFactoryOutput)
            if (outputItem != null) {
                List<PlanStep> outRoute = MultiPortFactoryPlanner.routeFactoryOutput(
                    pos[0], pos[1], block.size, outputPort,
                    anchorX, anchorY, targetSize, outputItem, team, tempOccupied, dp
                );
                if (outRoute.isEmpty()) {
                    if (outWarnings != null) {
                        outWarnings.add("Блок «" + block.localizedName + "» отклонён: не удалось проложить вывод «"
                            + outputItem.localizedName + "».");
                    }
                    return false;
                }
                localSteps.addAll(outRoute);
            }

            if (!evaluateProducerTransaction(powerOk, heatOk, liquidsOk, itemsOk, outputOk)) {
                return false;
            }

            // Commit transaction
            committed = true;
            occupied.addAll(tempOccupied);
            outSteps.addAll(localSteps);
            if (outWarnings != null) {
                outWarnings.addAll(localWarnings);
                outWarnings.add("В цепочку добавлен блок «" + block.localizedName + "» для производства " + label + ".");
            }
            return true;
        } finally {
            if (!committed) {
                dp.restore(dpSnap);
                lp.restore(lpSnap);
            }
            chain.remove(block.name);
        }
    }

    private static List<Liquid> requiredLiquidsFor(Block block) {
        ErekirRules.RecipeSpec spec = ErekirRules.inspectRecipe(block);
        if (spec != null && !spec.liquidInputs().isEmpty()) {
            List<Liquid> list = new ArrayList<>();
            for (var ls : spec.liquidInputs()) {
                if (ls != null && ls.liquid != null) list.add(ls.liquid);
            }
            if (!list.isEmpty()) return list;
        }
        if (block == Blocks.neoplasiaReactor) return List.of(Liquids.arkycite, Liquids.water);
        return List.of();
    }

    private static List<Item> requiredItemsFor(Block block) {
        ErekirRules.RecipeSpec spec = ErekirRules.inspectRecipe(block);
        if (spec != null && !spec.itemInputs().isEmpty()) {
            List<Item> list = new ArrayList<>();
            for (var is : spec.itemInputs()) {
                if (is != null && is.item != null) list.add(is.item);
            }
            if (!list.isEmpty()) return list;
        }
        if (block == Blocks.siliconArcFurnace) return List.of(Items.sand, Items.graphite);
        if (block == Blocks.oxidationChamber) return List.of(Items.beryllium);
        if (block == Blocks.carbideCrucible) return List.of(Items.tungsten, Items.graphite);
        if (block == Blocks.phaseSynthesizer) return List.of(Items.thorium, Items.sand);
        if (block == Blocks.surgeCrucible) return List.of(Items.silicon);
        return List.of();
    }

    private static int[] findBuildSiteNear(
        int centerX, int centerY, Block block, Team team, Set<Long> occupied, int minRadius, int maxRadius
    ) {
        for (int r = minRadius; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int tx = centerX + dx;
                    int ty = centerY + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty) || !SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) continue;
                    if (footprintOverlaps(tx, ty, block.size, occupied)) continue;
                    return new int[]{tx, ty};
                }
            }
        }
        return null;
    }

    private static boolean footprintOverlaps(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    /** Pure Erekir dependency resolver for unit tests and offline recipe planning. */
    public static List<String> planIntermediateChain(String itemName, Map<String, Integer> coreStock) {
        if (itemName == null || coreStock == null) return List.of();
        if (coreStock.getOrDefault(itemName, 0) >= 40) return List.of();
        List<String> chain = new ArrayList<>();
        switch (itemName) {
            case "silicon" -> chain.add("silicon-arc-furnace");
            case "oxide" -> {
                chain.add("oxidation-chamber");
                chain.add("electrolyzer");
            }
            case "carbide" -> chain.add("carbide-crucible");
            case "phase-fabric" -> {
                chain.add("phase-synthesizer");
                chain.add("electrolyzer");
            }
            case "cyanogen" -> chain.add("cyanogen-synthesizer");
            case "neoplasm" -> chain.add("neoplasia-reactor");
            case "nitrogen" -> chain.add("atmospheric-concentrator");
            case "ozone", "hydrogen" -> chain.add("electrolyzer");
            default -> {}
        }
        return chain;
    }
}
