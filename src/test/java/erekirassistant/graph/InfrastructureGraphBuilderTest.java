package erekirassistant.graph;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InfrastructureGraphBuilderTest {

    @Test
    void multiTileReplacementExcludesStaleExistingBuildingByFullFootprint() {
        // Existing 3x3 drill at (10, 10) covers (9..11, 9..11)
        InfraNode oldDrill = new InfraNode("world:10,10", "impact-drill", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false);
        // Existing duct fed by oldDrill at (12, 10)
        InfraNode oldDuct = new InfraNode("world:12,10", "duct", 12, 10, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);

        // Planned 2x2 block at (11, 11) overlaps (11, 11) of the 3x3 drill even though anchor != (10,10)
        InfraNode replacement = new InfraNode("step:0", "electric-heater", 11, 11, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, false, false, true, false, 0, false, true);

        InfrastructureGraph g = InfrastructureGraphBuilder.buildWithReplacementFootprints(
            List.of(oldDrill, oldDuct), List.of(replacement)
        );

        assertNull(g.node("world:10,10"), "Replaced 3x3 building must be excluded by full footprint overlap");
        assertNotNull(g.node("world:12,10"));
        assertNotNull(g.node("step:0"));
        assertTrue(g.outgoing("world:10,10").isEmpty(), "Stale node must not emit any edges");
    }

    @Test
    void nonOverlappingExistingMultiTileBuildingIsPreserved() {
        InfraNode furnace = new InfraNode("world:20,20", "silicon-arc-furnace", 20, 20, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);
        InfraNode duct = new InfraNode("step:0", "duct", 22, 20, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraphBuilder.buildWithReplacementFootprints(
            List.of(furnace), List.of(duct)
        );

        assertNotNull(g.node("world:20,20"));
        assertNotNull(g.node("step:0"));
        assertFalse(g.outgoing("world:20,20").isEmpty());
    }
}
