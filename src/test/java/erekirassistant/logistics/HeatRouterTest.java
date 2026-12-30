package erekirassistant.logistics;

import mindustry.content.Blocks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeatRouterTest {

    @Test
    void requiredHeatMatchesErekirHeatConsumers() {
        assertEquals(0f, HeatRouter.requiredHeat(null));
        assertEquals(0f, HeatRouter.requiredHeatByName(null));
        assertTrue(HeatRouter.requiredHeatByName("atmospheric-concentrator") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("carbide-crucible") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("phase-synthesizer") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("surge-crucible") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("flux-reactor") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("afflict") > 0f);
        assertTrue(HeatRouter.requiredHeatByName("malign") > 0f);
        assertEquals(0f, HeatRouter.requiredHeatByName("silicon-arc-furnace"));

        if (Blocks.carbideCrucible != null) {
            assertTrue(HeatRouter.requiredHeat(Blocks.carbideCrucible) > 0f);
            assertEquals(0f, HeatRouter.requiredHeat(Blocks.siliconArcFurnace));
        }
    }

    @Test
    void directionalOutputFaceCheckRejectsWrongRotationAndDiagonals() {
        // 3x3 target at (10, 10) covers [9..11, 9..11]; 2x2 heater (offset 0) at (7, 9) covers [7..8, 9..10]
        assertTrue(HeatRouter.outputsHeatToRect(7, 9, 2, 0, 0, 10, 10, 3));  // facing +X into target
        assertFalse(HeatRouter.outputsHeatToRect(7, 9, 2, 0, 2, 10, 10, 3)); // facing -X away from target
        assertFalse(HeatRouter.outputsHeatToRect(7, 7, 2, 0, 0, 10, 10, 3)); // diagonal corner only
    }
}
