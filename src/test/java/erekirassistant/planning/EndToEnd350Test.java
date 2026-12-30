package erekirassistant.planning;

import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.NodeState;
import erekirassistant.graph.PayloadNetworkGraph;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.safety.SafeBuild;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndToEnd350Test {
    @Test
    void t2AndT3RefabricatorWithoutOutgoingIsValidAndPrimeRefabricatorIsSize5() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "tank-fabricator", 0, "Т1"),
            new PlanStep(13, 10, "tank-refabricator", 0, "Т2"),
            new PlanStep(20, 20, "prime-refabricator", 0, "Т3")
        );
        PayloadNetworkGraph graph = PayloadNetworkGraph.fromPlanSteps(steps);
        assertEquals(5, graph.node("step-2").size());
        assertTrue(graph.validate().isEmpty(), () -> "Ожидалась валидная цепочка Т2/Т3: " + graph.validate());
    }

    @Test
    void heatRouterDistributesToThreeSidesAndNeoplasiaOutputsHeat() {
        InfraNode heater = new InfraNode(
            "h", "phase-heater", 10, 10, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, false, false, true, false, 0, false, true
        );
        InfraNode router = new InfraNode(
            "r", "heat-router", 13, 10, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.HEAT_ROUTER, false, false, false, false, false, false, 0, true, true
        );
        InfraNode topConsumer = new InfraNode(
            "c1", "carbide-crucible", 13, 13, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, true, false
        );
        InfraNode frontConsumer = new InfraNode(
            "c2", "surge-crucible", 16, 10, 3, 0, NodeState.PLANNED, 3,
            InfraNode.Role.FACTORY, true, true, true, false, true, false, 0, true, false
        );
        InfrastructureGraph g = InfrastructureGraph.build(List.of(heater, router, topConsumer, frontConsumer));
        long heatEdgesFromRouter = g.outgoing("r").stream().filter(e -> e.type() == ConnectionType.HEAT).count();
        assertEquals(2, heatEdgesFromRouter);

        assertEquals(24f, HeatRouter.requiredHeatByName("atmospheric-concentrator"));

        InfraNode neo = new InfraNode(
            "n", "neoplasia-reactor", 30, 30, 5, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, true
        );
        InfraNode conc = new InfraNode(
            "a", "atmospheric-concentrator", 34, 30, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, false, false, false, true, true, false, 0, true, false
        );
        InfrastructureGraph neoGraph = InfrastructureGraph.build(List.of(neo, conc));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(neoGraph);
        assertTrue(report.issues().stream().noneMatch(i -> i.type() == ConnectionType.HEAT && i.isError()));
    }

    @Test
    void safeBuildReplacementPolicyEnforcesTeamAndOriginalBlock() {
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.NONE, null, "duct", true, false));
        assertTrue(SafeBuild.isReplacementAllowed(ReplacePolicy.REPLACE_OWN_DUCT, "duct", "duct", true, false));
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.REPLACE_OWN_DUCT, "duct", "surge-conveyor", true, false));
        assertTrue(SafeBuild.isReplacementAllowed(ReplacePolicy.RECLAIM_DERELICT, "turbine-condenser", "turbine-condenser", false, true));
    }
}
