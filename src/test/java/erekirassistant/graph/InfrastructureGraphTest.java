package erekirassistant.graph;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InfrastructureGraphTest {

    private static InfraNode core(int x, int y) {
        return new InfraNode("core", "core-bastion", x, y, 4, 0, NodeState.EXISTING, -1,
            InfraNode.Role.CORE, true, true, false, false, false, false, 0, false, false);
    }

    private static InfraNode drill(String id, int x, int y, NodeState state, int step) {
        return new InfraNode(id, "plasma-bore", x, y, 2, 3, state, step,
            InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false);
    }

    private static InfraNode duct(String id, int x, int y, int rot, NodeState state, int step) {
        return new InfraNode(id, "duct", x, y, 1, rot, state, step,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);
    }

    private static InfraNode router(String id, int x, int y, NodeState state, int step) {
        return new InfraNode(id, "duct-router", x, y, 1, 0, state, step,
            InfraNode.Role.ITEM_ROUTER, true, true, false, false, false, false, 0, false, false);
    }

    private static InfraNode bridge(String id, int x, int y, int rot, NodeState state, int step) {
        return new InfraNode(id, "duct-bridge", x, y, 1, rot, state, step,
            InfraNode.Role.ITEM_BRIDGE, true, true, false, false, false, false, 0, false, false);
    }

    private static InfraNode conduit(String id, int x, int y, int rot, NodeState state, int step) {
        return new InfraNode(id, "reinforced-conduit", x, y, 1, rot, state, step,
            InfraNode.Role.LIQUID_CONDUIT, false, false, true, true, false, false, 0, false, false);
    }

    private static InfraNode liquidRouter(String id, int x, int y, NodeState state, int step) {
        return new InfraNode(id, "reinforced-liquid-router", x, y, 1, 0, state, step,
            InfraNode.Role.LIQUID_ROUTER, false, false, true, true, false, false, 0, false, false);
    }

    private static InfraNode liquidBridge(String id, int x, int y, int rot, NodeState state, int step) {
        return new InfraNode(id, "reinforced-bridge-conduit", x, y, 1, rot, state, step,
            InfraNode.Role.LIQUID_BRIDGE, false, false, true, true, false, false, 0, false, false);
    }

    private static InfraNode pump(String id, int x, int y) {
        return new InfraNode(id, "reinforced-pump", x, y, 2, 0, NodeState.EXISTING, -1,
            InfraNode.Role.LIQUID_PUMP, false, false, false, true, true, false, 0, false, false);
    }

    private static InfraNode factory(String id, int x, int y) {
        return new InfraNode(id, "oxide-chamber", x, y, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.FACTORY, true, true, true, false, true, false, 0, false, false);
    }

    @Test
    void validDrillDuctBridgeToCorePassesWithoutErrors() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            core(20, 10),
            drill("d1", 10, 10, NodeState.PLANNED, 0),
            duct("s1", 12, 10, 0, NodeState.PLANNED, 1),
            duct("s2", 13, 10, 0, NodeState.PLANNED, 2),
            bridge("b1", 14, 10, 0, NodeState.PLANNED, 3),
            bridge("b2", 17, 10, 0, NodeState.PLANNED, 4),
            duct("s3", 18, 10, 0, NodeState.PLANNED, 5)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertTrue(res.valid(), () -> "Expected valid graph, got: " + res.errorMessages());
        assertTrue(res.issues().isEmpty(), () -> "Expected no warnings either, got: " + res.issues());
        assertTrue(InfrastructureGraphValidator.reachesTarget(g, "d1", "core", ConnectionType.ITEM));
    }

    @Test
    void itemRouterAndLiquidRouterConnectorsValidateBidirectionalLinks() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            core(18, 10),
            drill("d1", 10, 10, NodeState.PLANNED, 0),
            duct("s1", 12, 10, 0, NodeState.PLANNED, 1),
            router("r1", 13, 10, NodeState.PLANNED, 2),
            duct("s2", 14, 10, 0, NodeState.PLANNED, 3),
            duct("s3", 15, 10, 0, NodeState.PLANNED, 4),
            duct("s4", 16, 10, 0, NodeState.PLANNED, 5),
            pump("p1", 10, 20),
            conduit("c1", 12, 20, 0, NodeState.PLANNED, 6),
            liquidRouter("lr1", 13, 20, NodeState.PLANNED, 7),
            liquidBridge("lb1", 14, 20, 0, NodeState.PLANNED, 8),
            liquidBridge("lb2", 17, 20, 0, NodeState.PLANNED, 9),
            factory("f1", 19, 20)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertTrue(res.valid(), () -> "Expected valid router+bridge graph, got: " + res.errorMessages());
        assertTrue(InfrastructureGraphValidator.reachesTarget(g, "p1", "f1", ConnectionType.LIQUID));
    }

    @Test
    void opposingBridgesAreFlaggedAsBroken() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            bridge("b1", 10, 10, 0, NodeState.PLANNED, 0),
            bridge("b2", 13, 10, 2, NodeState.PLANNED, 1)
        ));
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("мост")));
    }

    @Test
    void closedDuctLoopWithoutConsumerIsFlagged() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            duct("s1", 10, 10, 0, NodeState.PLANNED, 0),
            duct("s2", 11, 10, 1, NodeState.PLANNED, 1),
            duct("s3", 11, 11, 2, NodeState.PLANNED, 2),
            duct("s4", 10, 11, 3, NodeState.PLANNED, 3)
        ));
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("конечного потребителя")));
    }

    @Test
    void openEndAllowedModeDowngradesDanglingDuctToWarning() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            drill("d1", 10, 10, NodeState.PLANNED, 0),
            duct("s1", 12, 10, 0, NodeState.PLANNED, 1)
        ));
        assertFalse(InfrastructureGraphValidator.validate(g, false).valid());
        assertTrue(InfrastructureGraphValidator.validate(g, true).valid());
    }

    @Test
    void brokenBridgeBeyondMaxRangeIsFlagged() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            core(25, 10),
            drill("d1", 10, 10, NodeState.PLANNED, 0),
            duct("s1", 12, 10, 0, NodeState.PLANNED, 1),
            bridge("b1", 13, 10, 0, NodeState.PLANNED, 2),
            bridge("b2", 19, 10, 0, NodeState.PLANNED, 3)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("мост")),
            () -> "Expected bridge error, got: " + res.errorMessages());
    }

    @Test
    void headOnOpposingDuctsAreFlagged() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            duct("s1", 10, 10, 0, NodeState.PLANNED, 0),
            duct("s2", 11, 10, 2, NodeState.PLANNED, 1)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("встречное")),
            () -> "Expected opposing direction error, got: " + res.errorMessages());
    }

    @Test
    void danglingDuctWithoutConsumerIsFlagged() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            drill("d1", 10, 10, NodeState.PLANNED, 0),
            duct("s1", 12, 10, 0, NodeState.PLANNED, 1),
            duct("s2", 13, 10, 0, NodeState.PLANNED, 2)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("оборванный")),
            () -> "Expected dangling duct error, got: " + res.errorMessages());
    }

    @Test
    void itemDuctPointingIntoLiquidConduitIsFlagged() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            duct("s1", 10, 10, 0, NodeState.PLANNED, 0),
            conduit("c1", 11, 10, 1, NodeState.PLANNED, 1)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);
        assertFalse(res.valid());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("жидкостную")),
            () -> "Expected incompatible transport error, got: " + res.errorMessages());
    }

    @Test
    void powerAndHeatEdgesAreBuiltInUnifiedGraph() {
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);
        InfraNode heater = new InfraNode("heat", "slag-heater", 20, 20, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.HEAT_PRODUCER, false, false, true, false, false, false, 0, false, true);
        InfraNode crucible = new InfraNode("carb", "carbide-crucible", 23, 20, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, heater, crucible));
        assertTrue(g.edges().stream().anyMatch(e -> e.type() == ConnectionType.POWER
            && e.sourceId().equals("node") && e.targetId().equals("gen")));
        assertTrue(g.edges().stream().anyMatch(e -> e.type() == ConnectionType.HEAT
            && e.sourceId().equals("heat") && e.targetId().equals("carb")));
    }

    @Test
    void overloadedItemDuctBottleneckIsDetectedAndInvalid() {
        // eruption-drill (24/s) feeding a single duct (15/s) -> must fail with specific bottleneck coordinates
        InfraNode drill = new InfraNode("ed", "eruption-drill", 10, 10, 5, 0, NodeState.PLANNED, 0,
            InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false);
        InfraNode d1 = duct("d1", 13, 10, 0, NodeState.PLANNED, 1);
        InfraNode d2 = duct("d2", 14, 10, 0, NodeState.PLANNED, 2);
        InfraNode c = core(17, 10);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(drill, d1, d2, c));
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(g);

        assertFalse(res.valid(), "Overloaded 24/s on 15/s duct must not pass validation");
        assertEquals(ValidationStatus.INVALID, res.status());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("узкое место логистики") && m.contains("(13, 10)")));
    }

    @Test
    void overloadedSharedLiquidConduitBottleneckIsDetected() {
        InfraNode p1 = new InfraNode("p1", "reinforced-pump", 10, 10, 2, 0, NodeState.EXISTING, -1,
            InfraNode.Role.LIQUID_PUMP, false, false, false, true, true, false, 0, false, false);
        InfraNode p2 = new InfraNode("p2", "reinforced-pump", 10, 14, 2, 0, NodeState.EXISTING, -1,
            InfraNode.Role.LIQUID_PUMP, false, false, false, true, true, false, 0, false, false);
        InfraNode c1 = conduit("c1", 12, 10, 0, NodeState.PLANNED, 0);
        InfraNode c2 = conduit("c2", 12, 14, 0, NodeState.PLANNED, 1);
        InfraNode c2a = conduit("c2a", 13, 14, 3, NodeState.PLANNED, 2);
        InfraNode c2b = conduit("c2b", 13, 13, 3, NodeState.PLANNED, 3);
        InfraNode c3 = conduit("c3", 13, 12, 3, NodeState.PLANNED, 4);
        InfraNode c4 = conduit("c4", 13, 11, 3, NodeState.PLANNED, 5);
        InfraNode r1 = liquidRouter("r1", 13, 10, NodeState.PLANNED, 6);
        InfraNode c5 = conduit("c5", 14, 10, 0, NodeState.PLANNED, 7);
        InfraNode f = factory("f1", 16, 10);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(p1, p2, c1, c2, c2a, c2b, c3, c4, r1, c5, f));
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validateWithThroughput(
            g, java.util.Map.of("p1", 60.0, "p2", 60.0)
        );
        assertEquals(ValidationStatus.INVALID, res.status());
        assertTrue(res.errorMessages().stream().anyMatch(m -> m.contains("узкое место логистики")));
    }
}
