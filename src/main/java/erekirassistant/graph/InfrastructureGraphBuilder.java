package erekirassistant.graph;

import erekirassistant.planning.ErekirRules;
import erekirassistant.planning.PlanStep;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret;
import erekirassistant.logistics.HeatRouter;
import mindustry.world.blocks.power.BeamNode;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.ArrayList;
import java.util.List;

/** Builds an {@link InfrastructureGraph} from live Mindustry world buildings plus planned {@link PlanStep}s. */
public final class InfrastructureGraphBuilder {
    private InfrastructureGraphBuilder() {}

    public static InfrastructureGraph fromWorldAndPlan(Team team, List<PlanStep> steps) {
        List<InfraNode> plannedNodes = new ArrayList<>();
        if (steps != null) {
            for (int i = 0; i < steps.size(); i++) {
                PlanStep s = steps.get(i);
                if (s == null) continue;
                Block b = s.resolveBlock();
                if (b != null) {
                    plannedNodes.add(fromBlock(
                        "step:" + i,
                        b, s.x(), s.y(), s.rotation(),
                        NodeState.PLANNED, i
                    ));
                } else if (s.blockName() != null && !s.blockName().isEmpty() && !"не выбран".equals(s.blockName())) {
                    plannedNodes.add(fromBlockName(
                        "step:" + i,
                        s.blockName(), s.x(), s.y(), s.rotation(),
                        NodeState.PLANNED, i
                    ));
                }
            }
        }

        List<InfraNode> existingNodes = new ArrayList<>();
        if (Vars.world != null && team != null && team.data() != null && team.data().buildings != null) {
            for (Building b : team.data().buildings) {
                if (b == null || b.dead || b.block == null || !b.isValid()) continue;
                existingNodes.add(fromBlock(
                    "world:" + b.tileX() + "," + b.tileY(),
                    b.block, b.tileX(), b.tileY(), b.rotation,
                    NodeState.EXISTING, -1
                ));
            }
        }

        return buildWithReplacementFootprints(existingNodes, plannedNodes);
    }

    /**
     * Excludes existing buildings whose full multi-tile footprint overlaps any planned building's
     * full footprint, preventing stale replaced nodes from remaining in the graph or emitting edges.
     */
    public static InfrastructureGraph buildWithReplacementFootprints(
        List<InfraNode> existingNodes, List<InfraNode> plannedNodes
    ) {
        java.util.Set<Long> plannedTiles = new java.util.HashSet<>();
        List<InfraNode> activePlanned = new ArrayList<>();
        if (plannedNodes != null) {
            for (InfraNode pn : plannedNodes) {
                if (pn == null || pn.size <= 0) continue;
                activePlanned.add(pn);
                for (int tx = pn.minX(); tx <= pn.maxX(); tx++) {
                    for (int ty = pn.minY(); ty <= pn.maxY(); ty++) {
                        plannedTiles.add(InfraNode.pack(tx, ty));
                    }
                }
            }
        }

        List<InfraNode> combined = new ArrayList<>();
        if (existingNodes != null) {
            for (InfraNode en : existingNodes) {
                if (en == null || en.size <= 0) continue;
                if (footprintsOverlap(en, plannedTiles)) continue;
                combined.add(en);
            }
        }
        combined.addAll(activePlanned);
        return InfrastructureGraph.build(combined);
    }

    private static boolean footprintsOverlap(InfraNode node, java.util.Set<Long> occupiedTiles) {
        for (int tx = node.minX(); tx <= node.maxX(); tx++) {
            for (int ty = node.minY(); ty <= node.maxY(); ty++) {
                if (occupiedTiles.contains(InfraNode.pack(tx, ty))) return true;
            }
        }
        return false;
    }

    public static InfraNode fromBlock(
        String id, Block b, int x, int y, int rot, NodeState state, int stepIndex
    ) {
        InfraNode.Role role = classifyRole(b);
        boolean acceptsItems = b.hasItems && (!ErekirRules.mandatoryItems(b).isEmpty()
            || b instanceof CoreBlock || b instanceof Turret
            || role == InfraNode.Role.ITEM_DUCT || role == InfraNode.Role.ITEM_ROUTER
            || role == InfraNode.Role.ITEM_BRIDGE || role == InfraNode.Role.ITEM_UNLOADER);
        boolean outputsItems = b.outputsItems()
            || role == InfraNode.Role.ITEM_DUCT || role == InfraNode.Role.ITEM_ROUTER
            || role == InfraNode.Role.ITEM_BRIDGE || role == InfraNode.Role.ITEM_UNLOADER;

        boolean acceptsLiquids = b.hasLiquids && (!ErekirRules.mandatoryLiquids(b).isEmpty()
            || role == InfraNode.Role.LIQUID_CONDUIT || role == InfraNode.Role.LIQUID_ROUTER
            || role == InfraNode.Role.LIQUID_BRIDGE);
        boolean outputsLiquids = b.outputsLiquid
            || role == InfraNode.Role.LIQUID_CONDUIT || role == InfraNode.Role.LIQUID_ROUTER
            || role == InfraNode.Role.LIQUID_BRIDGE || role == InfraNode.Role.LIQUID_PUMP;

        boolean requiresPower = b.hasPower && b.consPower != null && !b.conductivePower;
        boolean producesPower = b instanceof mindustry.world.blocks.power.PowerGenerator;
        int powerRange = (b instanceof BeamNode bn) ? bn.range : 0;

        boolean isHeatRouter = b == Blocks.heatRedirector || b == Blocks.smallHeatRedirector || b == Blocks.heatRouter;
        boolean acceptsHeat = HeatRouter.requiredHeat(b) > 0.01f || isHeatRouter;
        boolean outputsHeat = b == Blocks.electricHeater || b == Blocks.slagHeater || b == Blocks.phaseHeater
            || b == Blocks.oxidationChamber || b == Blocks.neoplasiaReactor || isHeatRouter;

        return new InfraNode(
            id, b.name, x, y, b.size, rot, state, stepIndex, role,
            acceptsItems, outputsItems,
            acceptsLiquids, outputsLiquids,
            requiresPower, producesPower, powerRange,
            acceptsHeat, outputsHeat
        );
    }


    private static InfraNode fromBlockName(
        String id, String name, int x, int y, int rot, NodeState state, int stepIndex
    ) {
        boolean requiresPower = "silicon-arc-furnace".equals(name) || "electrolyzer".equals(name)
            || "atmospheric-concentrator".equals(name) || "oxidation-chamber".equals(name)
            || "carbide-crucible".equals(name) || "surge-crucible".equals(name)
            || "phase-synthesizer".equals(name) || "cyanogen-synthesizer".equals(name)
            || "electric-heater".equals(name) || "plasma-bore".equals(name)
            || "large-plasma-bore".equals(name) || "impact-drill".equals(name)
            || "eruption-drill".equals(name);
        boolean producesPower = "turbine-condenser".equals(name) || "chemical-combustion-chamber".equals(name)
            || "pyrolysis-generator".equals(name) || "flux-reactor".equals(name)
            || "neoplasia-reactor".equals(name);
        boolean acceptsHeat = HeatRouter.requiredHeatByName(name) > 0.01f
            || "heat-redirector".equals(name) || "small-heat-redirector".equals(name) || "heat-router".equals(name);
        boolean outputsHeat = "electric-heater".equals(name) || "slag-heater".equals(name)
            || "phase-heater".equals(name) || "oxidation-chamber".equals(name)
            || "neoplasia-reactor".equals(name) || "heat-redirector".equals(name)
            || "small-heat-redirector".equals(name) || "heat-router".equals(name);
        InfraNode.Role role = producesPower ? InfraNode.Role.POWER_GENERATOR
            : (outputsHeat && !requiresPower ? InfraNode.Role.HEAT_PRODUCER : InfraNode.Role.GENERIC);
        int size = ("neoplasia-reactor".equals(name) || "flux-reactor".equals(name)) ? 5
            : ("duct".equals(name) || "reinforced-conduit".equals(name) ? 1 : 3);
        return new InfraNode(
            id, name, x, y, size, rot, state, stepIndex, role,
            false, false, false, false,
            requiresPower, producesPower, "beam-node".equals(name) ? 10 : ("beam-tower".equals(name) ? 23 : 0),
            acceptsHeat, outputsHeat
        );
    }

    private static InfraNode.Role classifyRole(Block b) {
        if (b instanceof CoreBlock) return InfraNode.Role.CORE;
        if (b == Blocks.duct || b == Blocks.armoredDuct || b == Blocks.surgeConveyor
            || b == Blocks.overflowDuct || b == Blocks.underflowDuct) return InfraNode.Role.ITEM_DUCT;
        if (b == Blocks.ductRouter || b == Blocks.surgeRouter) return InfraNode.Role.ITEM_ROUTER;
        if (b == Blocks.ductBridge) return InfraNode.Role.ITEM_BRIDGE;
        if (b == Blocks.ductUnloader) return InfraNode.Role.ITEM_UNLOADER;

        if (b == Blocks.reinforcedConduit) return InfraNode.Role.LIQUID_CONDUIT;
        if (b == Blocks.reinforcedLiquidRouter || b == Blocks.reinforcedLiquidJunction) return InfraNode.Role.LIQUID_ROUTER;
        if (b == Blocks.reinforcedBridgeConduit) return InfraNode.Role.LIQUID_BRIDGE;
        if (b == Blocks.reinforcedPump || b == Blocks.electrolyzer
            || b == Blocks.atmosphericConcentrator) return InfraNode.Role.LIQUID_PUMP;

        if (b == Blocks.beamNode || b == Blocks.beamTower) return InfraNode.Role.POWER_NODE;
        if (b == Blocks.turbineCondenser || b == Blocks.chemicalCombustionChamber
            || b == Blocks.pyrolysisGenerator || b == Blocks.fluxReactor
            || b == Blocks.neoplasiaReactor) return InfraNode.Role.POWER_GENERATOR;

        if (b == Blocks.electricHeater || b == Blocks.slagHeater || b == Blocks.phaseHeater) {
            return InfraNode.Role.HEAT_PRODUCER;
        }
        if (b == Blocks.heatRedirector || b == Blocks.smallHeatRedirector || b == Blocks.heatRouter) {
            return InfraNode.Role.HEAT_ROUTER;
        }

        if (b == Blocks.plasmaBore || b == Blocks.largePlasmaBore
            || b == Blocks.impactDrill || b == Blocks.eruptionDrill
            || b == Blocks.cliffCrusher || b == Blocks.largeCliffCrusher) {
            return InfraNode.Role.DRILL;
        }

        if (b instanceof Turret) return InfraNode.Role.TURRET;
        if (b.outputsItems() || b.hasItems) return InfraNode.Role.FACTORY;
        return InfraNode.Role.GENERIC;
    }
}
