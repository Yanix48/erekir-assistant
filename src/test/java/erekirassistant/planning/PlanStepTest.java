package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanStepTest {

    @Test
    void comparesConfigurationPayloadsIncludingArrays() {
        PlanStep itemConfig = new PlanStep(1, 2, "duct-unloader", 0, "unload", "beryllium");
        assertTrue(itemConfig.configMatches("beryllium"));
        assertFalse(itemConfig.configMatches("tungsten"));

        PlanStep arrayConfig = new PlanStep(1, 2, "test", 0, "array", new int[]{1, 2, 3});
        assertTrue(arrayConfig.configMatches(new int[]{1, 2, 3}));
        assertFalse(arrayConfig.configMatches(new int[]{1, 2, 4}));
    }

    @Test
    void treatsNonBlockPlaceholdersAsNullBlock() {
        PlanStep marker = new PlanStep(10, 20, "не выбран", 0, "Отчёт разведки");
        assertNull(marker.resolveBlock());
        assertEquals(10, marker.x());
        assertEquals(20, marker.y());
    }
}
