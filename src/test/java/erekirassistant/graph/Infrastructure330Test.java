package erekirassistant.graph;

import erekirassistant.logistics.GridPathfinder;
import erekirassistant.planning.PlanStep;
import erekirassistant.production.ProductionBalancer;
import erekirassistant.production.RecipeSolver;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Infrastructure330Test {

    @Test
    void payloadNetworkGraphValidatesDirectionalAlignmentAndReachability() {
        List<PlanStep> validSteps = List.of(
            new PlanStep(10, 10, "tank-fabricator", 0, "Завод"),
            new PlanStep(13, 10, "reinforced-payload-conveyor", 0, "Конвейер"),
            new PlanStep(16, 10, "tank-refabricator", 0, "Рефабрикатор")
        );
        PayloadNetworkGraph validGraph = PayloadNetworkGraph.fromPlanSteps(validSteps);
        assertTrue(validGraph.reachesTarget("step-0", "step-2"));
        assertTrue(validGraph.validate().isEmpty(), validGraph.validate().toString());

        List<PlanStep> opposingSteps = List.of(
            new PlanStep(10, 10, "tank-fabricator", 0, "Завод"),
            new PlanStep(13, 10, "reinforced-payload-conveyor", 2, "Встречный конвейер")
        );
        PayloadNetworkGraph badGraph = PayloadNetworkGraph.fromPlanSteps(opposingSteps);
        assertFalse(badGraph.reachesTarget("step-0", "step-1"));
        assertFalse(badGraph.validate().isEmpty());
    }

    @Test
    void gridPathfinderPathStateSeparatesDirectionsAndBridgeModes() {
        var sEast = new GridPathfinder.PathState(10, 10, 0, GridPathfinder.TransportMode.NORMAL, GridPathfinder.BridgeState.NONE);
        var sNorth = new GridPathfinder.PathState(10, 10, 1, GridPathfinder.TransportMode.NORMAL, GridPathfinder.BridgeState.NONE);
        var sBridge = new GridPathfinder.PathState(10, 10, 0, GridPathfinder.TransportMode.BRIDGE, GridPathfinder.BridgeState.BRIDGE_END);

        Map<GridPathfinder.PathState, Double> bestG = new HashMap<>();
        bestG.put(sEast, 1.0);
        bestG.put(sNorth, 2.0);
        bestG.put(sBridge, 3.0);

        assertEquals(3, bestG.size());
        assertEquals(1.0, bestG.get(sEast));
        assertEquals(2.0, bestG.get(sNorth));
        assertEquals(3.0, bestG.get(sBridge));
    }

    @Test
    void infrastructureGraphValidatesFactoryOutputsAndComputesEdgeThroughput() {
        InfraNode disconnectedFactory = new InfraNode(
            "f0", "silicon-arc-furnace", 10, 10, 3, 0,
            NodeState.PLANNED, 0, InfraNode.Role.FACTORY,
            true, true, false, false, false, false, 0, false, false
        );
        InfrastructureGraph badGraph = InfrastructureGraph.build(List.of(disconnectedFactory));
        var badRes = InfrastructureGraphValidator.validate(badGraph);
        assertFalse(badRes.valid());

        InfraNode duct1 = new InfraNode(
            "d1", "duct", 12, 10, 1, 0,
            NodeState.PLANNED, 1, InfraNode.Role.ITEM_DUCT,
            true, true, false, false, false, false, 0, false, false
        );
        InfraNode core = new InfraNode(
            "c0", "core-bastion", 14, 10, 3, 0,
            NodeState.EXISTING, -1, InfraNode.Role.CORE,
            true, false, false, false, false, false, 0, false, false
        );
        InfrastructureGraph okGraph = InfrastructureGraph.build(List.of(disconnectedFactory, duct1, core));
        var okRes = InfrastructureGraphValidator.validate(okGraph);
        assertTrue(okRes.valid(), okRes.errorMessages().toString());
        assertEquals(15.0, InfrastructureGraphValidator.bottleneckThroughput(okGraph, "f0", "c0", ConnectionType.ITEM));
    }

    @Test
    void recipeSolverDelegatesBalancedChainToProductionBalancer() {
        ProductionBalancer.BalanceReport report = RecipeSolver.planBalancedChain("carbide", 1.0, 0);
        assertNotNull(report);
        assertTrue(report.additionalFactoriesNeeded() >= 1);
        assertTrue(report.totalOutputPerSec() > 0.0);
        assertFalse(report.recursiveChain().isEmpty());
    }
}
