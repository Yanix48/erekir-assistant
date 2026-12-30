package erekirassistant.logistics;

import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MultiPortFactoryPlannerIntegrationTest {

    private static MultiPortFactoryPlanner.PortRouteProvider validDuctRouter() {
        return (slot, label, scoped, acc) -> {
            assertFalse(scoped.contains(GridPathfinder.pack(slot.x(), slot.y())),
                "Target port must not be marked occupied in its own scoped set");
            return List.of(
                new PlanStep(slot.x(), slot.y(), "duct", slot.inwardDir(), label)
            );
        };
    }

    private static MultiPortFactoryPlanner.PortRouteProvider validLiquidRouter() {
        return (slot, label, scoped, acc) -> List.of(
            new PlanStep(slot.x(), slot.y(), "reinforced-conduit", slot.inwardDir(), label)
        );
    }

    private static MultiPortFactoryPlanner.HeatRouteProvider validHeatRouter() {
        return (slot, scoped, acc) -> List.of(
            new PlanStep(slot.x(), slot.y(), "electric-heater", slot.inwardDir(), "Тепло")
        );
    }

    private static MultiPortFactoryPlanner.PortRouteProvider validOutputRouter() {
        return (slot, label, scoped, acc) -> List.of(
            new PlanStep(slot.x(), slot.y(), "duct", slot.dir(), label)
        );
    }

    @Test
    void factoryWithTwoItemInputsConnectsDistinctPortsAndOutput() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            50, 50, 3, "Silicon Arc Furnace",
            List.of("Графит", "Песок"), List.of(), false, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertTrue(res.connected(), "Errors: " + res.errors());
        assertTrue(res.missingInputs().isEmpty());
        assertFalse(MultiPortFactoryPlanner.hasPortConflicts(res.allocatedPorts()));
        assertEquals(3, res.allocatedPorts().size());
        assertEquals(3, res.steps().size());
        assertEquals(3, occupied.size());
    }

    @Test
    void factoryWithThreeInputsConnectsAllIndependently() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            60, 60, 3, "Three-Input Crafter",
            List.of("Торий", "Песок", "Кремний"), List.of(), false, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertTrue(res.connected(), "Errors: " + res.errors());
        assertFalse(MultiPortFactoryPlanner.hasPortConflicts(res.allocatedPorts()));
        assertEquals(4, res.allocatedPorts().size());
        assertEquals(4, res.steps().size());
    }

    @Test
    void factoryWithItemsAndLiquidsConnectsBothWithoutCollision() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            70, 70, 3, "Surge Crucible",
            List.of("Кремний"), List.of("Шлак"), false, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertTrue(res.connected(), "Errors: " + res.errors());
        assertFalse(MultiPortFactoryPlanner.hasPortConflicts(res.allocatedPorts()));
        assertEquals(1, res.allocatedPorts().stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.ITEM_IN).count());
        assertEquals(1, res.allocatedPorts().stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.LIQUID_IN).count());
        assertEquals(1, res.allocatedPorts().stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.ITEM_OUT).count());
    }

    @Test
    void factoryWithHeatIntegratesHeatPortAndAllInputs() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            80, 80, 3, "Phase Synthesizer",
            List.of("Торий", "Песок"), List.of("Озон"), true, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertTrue(res.connected(), "Errors: " + res.errors());
        assertFalse(MultiPortFactoryPlanner.hasPortConflicts(res.allocatedPorts()));
        assertEquals(1, res.allocatedPorts().stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.HEAT_IN).count());
        assertEquals(5, res.allocatedPorts().size());
        assertTrue(res.steps().stream().anyMatch(s -> "electric-heater".equals(s.blockName())));
    }

    @Test
    void insufficientPortsFailsAndLeavesOccupiedUntouched() {
        Set<Long> occupied = new HashSet<>();
        for (int tx = 49; tx <= 51; tx++) {
            occupied.add(GridPathfinder.pack(tx, 48));
            occupied.add(GridPathfinder.pack(tx, 52));
        }
        for (int ty = 49; ty <= 51; ty++) {
            occupied.add(GridPathfinder.pack(48, ty));
            if (ty != 49) occupied.add(GridPathfinder.pack(52, ty));
        }
        Set<Long> snapshot = new HashSet<>(occupied);

        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            50, 50, 3, "Silicon Arc Furnace",
            List.of("Графит", "Песок"), List.of(), false, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertFalse(res.connected());
        assertTrue(res.missingInputs().contains("Песок"));
        assertEquals(snapshot, occupied, "Occupied set must not be mutated when port allocation fails");
    }

    @Test
    void failedInputRouteRollsBackAllIntermediateChanges() {
        Set<Long> occupied = new HashSet<>();
        occupied.add(GridPathfinder.pack(10, 10));
        Set<Long> snapshot = new HashSet<>(occupied);

        MultiPortFactoryPlanner.PortRouteProvider failSecondItem = (slot, label, scoped, acc) -> {
            if ("Песок".equals(label)) return List.of();
            return List.of(new PlanStep(slot.x(), slot.y(), "duct", slot.inwardDir(), label));
        };

        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            50, 50, 3, "Silicon Arc Furnace",
            List.of("Графит", "Песок"), List.of(), false, true,
            occupied, failSecondItem, validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertFalse(res.connected());
        assertTrue(res.missingInputs().contains("Песок"));
        assertTrue(res.steps().isEmpty(), "Failed transaction must return empty steps");
        assertEquals(snapshot, occupied, "Failed input route must roll back all reserved tiles");
    }

    @Test
    void missingOutputRouteFailsAndRollsBackInputs() {
        Set<Long> occupied = new HashSet<>();
        Set<Long> snapshot = new HashSet<>(occupied);

        MultiPortFactoryPlanner.PortRouteProvider failingOutput = (slot, label, scoped, acc) -> List.of();

        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            50, 50, 3, "Carbide Crucible",
            List.of("Вольфрам", "Графит"), List.of(), true, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), failingOutput
        );
        assertFalse(res.connected());
        assertTrue(res.missingInputs().contains("Выход продукции"));
        assertTrue(res.steps().isEmpty());
        assertEquals(snapshot, occupied, "Missing output route must roll back heat and input tiles");
    }

    @Test
    void wrongPortDirectionFailsAndRollsBack() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.PortRouteProvider badDirRouter = (slot, label, scoped, acc) -> List.of(
            new PlanStep(slot.x(), slot.y(), "duct", slot.dir(), label) // points outward instead of inwardDir
        );

        MultiPortFactoryPlanner.ConnectionResult res = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            50, 50, 3, "Silicon Arc Furnace",
            List.of("Графит", "Песок"), List.of(), false, true,
            occupied, badDirRouter, validLiquidRouter(), validHeatRouter(), validOutputRouter()
        );
        assertFalse(res.connected());
        assertTrue(res.errors().stream().anyMatch(e -> e.contains("направление")));
        assertTrue(occupied.isEmpty(), "Wrong port direction must roll back occupied set");
    }

    @Test
    void reconnectSkipsAlreadyConnectedPortsAndConnectsMissingOnes() {
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult first = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            80, 80, 3, "Phase Synthesizer",
            List.of("Торий", "Песок"), List.of("Озон"), true, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter(),
            Set.of("Озон")
        );
        assertTrue(first.connected(), "First partial connect should succeed");
        int afterFirstSize = occupied.size();

        // Reconnect: existing ports already connected, only missing "Озон" remains
        MultiPortFactoryPlanner.ConnectionResult reconnect = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            80, 80, 3, "Phase Synthesizer",
            List.of("Торий", "Песок"), List.of("Озон"), true, true,
            occupied, validDuctRouter(), validLiquidRouter(), validHeatRouter(), validOutputRouter(),
            Set.of("Торий", "Песок", "Тепло", "Выход продукции")
        );
        assertTrue(reconnect.connected(), "Reconnect must succeed without port conflicts: " + reconnect.errors());
        assertEquals(1, reconnect.allocatedPorts().size());
        assertEquals(MultiPortFactoryPlanner.PortKind.LIQUID_IN, reconnect.allocatedPorts().get(0).kind());
        assertEquals(afterFirstSize + 1, occupied.size());
    }
}
