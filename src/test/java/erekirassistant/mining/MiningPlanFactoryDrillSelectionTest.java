package erekirassistant.mining;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MiningPlanFactoryDrillSelectionTest {

    @AfterEach
    void resetPreset() {
        MiningPlanFactory.applyDrillPresetAll();
    }

    @Test
    void drillPresetsSwitchBetweenAllBasicTopAndCustom() {
        MiningPlanFactory.applyDrillPresetAll();
        assertEquals("all", MiningPlanFactory.getActiveDrillPreset());
        assertTrue(MiningPlanFactory.isDrillEnabled("plasma-bore"));
        assertTrue(MiningPlanFactory.isDrillEnabled("large-plasma-bore"));
        assertTrue(MiningPlanFactory.isDrillEnabled("eruption-drill"));

        MiningPlanFactory.applyDrillPresetBasic();
        assertEquals("basic", MiningPlanFactory.getActiveDrillPreset());
        assertTrue(MiningPlanFactory.isDrillEnabled("plasma-bore"));
        assertTrue(MiningPlanFactory.isDrillEnabled("cliff-crusher"));
        assertTrue(MiningPlanFactory.isDrillEnabled("impact-drill"));
        assertFalse(MiningPlanFactory.isDrillEnabled("large-plasma-bore"));
        assertFalse(MiningPlanFactory.isDrillEnabled("large-cliff-crusher"));
        assertFalse(MiningPlanFactory.isDrillEnabled("eruption-drill"));

        MiningPlanFactory.applyDrillPresetTop();
        assertEquals("top", MiningPlanFactory.getActiveDrillPreset());
        assertFalse(MiningPlanFactory.isDrillEnabled("plasma-bore"));
        assertTrue(MiningPlanFactory.isDrillEnabled("large-plasma-bore"));
        assertTrue(MiningPlanFactory.isDrillEnabled("large-cliff-crusher"));
        assertTrue(MiningPlanFactory.isDrillEnabled("eruption-drill"));

        MiningPlanFactory.setDrillEnabled("plasma-bore", true);
        assertEquals("custom", MiningPlanFactory.getActiveDrillPreset());
    }

    @Test
    void toggleDrillFlipsEnabledStateCleanly() {
        MiningPlanFactory.applyDrillPresetAll();
        assertFalse(MiningPlanFactory.toggleDrill("eruption-drill"));
        assertFalse(MiningPlanFactory.isDrillEnabled("eruption-drill"));
        assertTrue(MiningPlanFactory.toggleDrill("eruption-drill"));
        assertTrue(MiningPlanFactory.isDrillEnabled("eruption-drill"));
    }
}
