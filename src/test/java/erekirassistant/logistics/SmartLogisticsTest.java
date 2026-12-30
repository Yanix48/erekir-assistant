package erekirassistant.logistics;

import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SmartLogisticsTest {

    @Test
    void siliconArcFurnaceAllocatesDistinctNonOverlappingPorts() {
        List<MultiPortFactoryPlanner.PortSlot> ports = MultiPortFactoryPlanner.allocatePorts(
            50, 50, 3, 2, 0, false, true, Set.of()
        );
        assertEquals(3, ports.size());
        Set<Long> uniqueCoords = new HashSet<>();
        for (MultiPortFactoryPlanner.PortSlot p : ports) {
            long key = GridPathfinder.pack(p.x(), p.y());
            assertTrue(uniqueCoords.add(key), "Duplicate port at (" + p.x() + ", " + p.y() + ")");
            assertTrue(p.x() < 49 || p.x() > 51 || p.y() < 49 || p.y() > 51);
        }
        assertEquals(1, ports.stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.ITEM_OUT).count());
        assertEquals(2, ports.stream().filter(p -> p.kind() == MultiPortFactoryPlanner.PortKind.ITEM_IN).count());
    }

    @Test
    void factoryWithTwoThreeAndFourInputsGetsUniquePortsAndInwardDirs() {
        // 2 inputs (e.g. SiliconArcFurnace: graphite + sand + output)
        MultiPortFactoryPlanner.PortAllocationResult twoIn = MultiPortFactoryPlanner.allocatePortsStrict(
            40, 40, 3, List.of("Графит", "Песок"), List.of(), false, true, Set.of()
        );
        assertTrue(twoIn.complete());
        assertEquals(3, twoIn.ports().size());

        // 3 inputs (e.g. CarbideCrucible / SurgeCrucible: 2 items + 1 liquid/heat + output)
        MultiPortFactoryPlanner.PortAllocationResult threeIn = MultiPortFactoryPlanner.allocatePortsStrict(
            70, 70, 3, List.of("Вольфрам", "Графит"), List.of("Шлак"), true, true, Set.of()
        );
        assertTrue(threeIn.complete());
        assertEquals(5, threeIn.ports().size());

        // 4 inputs (e.g. PhaseSynthesizer / UnitAssembler: 3 items + 1 liquid + heat + output)
        MultiPortFactoryPlanner.PortAllocationResult fourIn = MultiPortFactoryPlanner.allocatePortsStrict(
            100, 100, 3, List.of("Торий", "Песок", "Кремний"), List.of("Озон"), true, true, Set.of()
        );
        assertTrue(fourIn.complete());
        assertEquals(6, fourIn.ports().size());

        Set<Long> unique = new HashSet<>();
        for (MultiPortFactoryPlanner.PortSlot slot : fourIn.ports()) {
            assertTrue(unique.add(GridPathfinder.pack(slot.x(), slot.y())));
            assertNotEquals(slot.dir(), slot.inwardDir());
        }
    }

    @Test
    void insufficientPortsReportsExactMissingInputName() {
        // 3x3 factory has 12 perimeter tiles; block 10 of them so only 2 remain for 1 output + 2 items
        Set<Long> occupied = new HashSet<>();
        for (int tx = 49; tx <= 51; tx++) {
            occupied.add(GridPathfinder.pack(tx, 48));
            occupied.add(GridPathfinder.pack(tx, 52));
        }
        for (int ty = 49; ty <= 51; ty++) {
            occupied.add(GridPathfinder.pack(48, ty));
            if (ty != 49) occupied.add(GridPathfinder.pack(52, ty));
        }

        MultiPortFactoryPlanner.PortAllocationResult res = MultiPortFactoryPlanner.allocatePortsStrict(
            50, 50, 3, List.of("Графит", "Песок"), List.of(), false, true, occupied
        );

        assertFalse(res.complete());
        assertTrue(res.missingInputs().contains("Песок"),
            "Expected missing input name 'Песок', got: " + res.missingInputs());
        assertFalse(res.errors().isEmpty());
    }

    @Test
    void routeCollisionAndReachabilityChecksPreventInvalidPortConnection() {
        MultiPortFactoryPlanner.PortSlot port = new MultiPortFactoryPlanner.PortSlot(50, 48, 3, MultiPortFactoryPlanner.PortKind.ITEM_IN);
        Set<Long> occupied = Set.of(GridPathfinder.pack(50, 48));
        assertFalse(MultiPortFactoryPlanner.isPortAvailable(port, occupied));

        List<PlanStep> farRoute = List.of(new PlanStep(60, 60, "duct", 0, "Далеко"));
        assertFalse(MultiPortFactoryPlanner.reachesPort(farRoute, port));

        List<PlanStep> touchingRoute = List.of(new PlanStep(50, 48, "duct", 1, "В порт"));
        assertTrue(MultiPortFactoryPlanner.reachesPort(touchingRoute, port));
    }

    @Test
    void portAllocatorSkipsOccupiedTiles() {
        Set<Long> occupied = Set.of(
            GridPathfinder.pack(50, 48), // South mid
            GridPathfinder.pack(52, 50)  // East mid
        );
        List<MultiPortFactoryPlanner.PortSlot> ports = MultiPortFactoryPlanner.allocatePorts(
            50, 50, 3, 2, 1, false, true, occupied
        );
        assertEquals(4, ports.size());
        for (MultiPortFactoryPlanner.PortSlot p : ports) {
            assertFalse(occupied.contains(GridPathfinder.pack(p.x(), p.y())),
                "Allocated an already occupied tile!");
        }
    }
}
