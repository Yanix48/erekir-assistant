package erekirassistant;

import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.LiquidRouter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Stage2PowerHeat391Test {

    @Test
    void slagIncineratorIsRejectedAsHeatSource() {
        assertFalse(HeatRouter.isValidHeatSource("slag-incinerator"));
        assertEquals(0f, HeatRouter.heatEfficiencyScore("slag-incinerator"), 1e-4f);
    }

    @Test
    void slagHeaterAndOxidationChamberOutrankElectricHeater() {
        float slagScore = HeatRouter.heatEfficiencyScore("slag-heater");
        float oxScore = HeatRouter.heatEfficiencyScore("oxidation-chamber");
        float elecScore = HeatRouter.heatEfficiencyScore("electric-heater");

        assertTrue(slagScore > oxScore);
        assertTrue(oxScore > elecScore);
        assertTrue(HeatRouter.isValidHeatSource("oxidation-chamber"));
    }

    @Test
    void ventCondenserSwapBlockedWhenPowerNetDropsNegative() {
        // Surplus 150, removing 180 turbine + adding 20 vent condenser => negative net power
        assertFalse(LiquidRouter.canSwapTurbineForVentCondenser(150f, 20f, 180f));
        // Surplus 250 => safe
        assertTrue(LiquidRouter.canSwapTurbineForVentCondenser(250f, 20f, 180f));
    }

    @Test
    void neoplasiaReactorWithoutDrainIsInvalid() {
        assertEquals(ValidationStatus.INVALID, PowerHeatValidator.validateNeoplasiaDrain(true, false));
        assertEquals(ValidationStatus.VALID, PowerHeatValidator.validateNeoplasiaDrain(true, true));
        assertEquals(ValidationStatus.VALID, PowerHeatValidator.validateNeoplasiaDrain(false, false));
    }
}
