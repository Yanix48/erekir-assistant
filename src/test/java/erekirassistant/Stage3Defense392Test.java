package erekirassistant;

import erekirassistant.army.ThreatMap;
import erekirassistant.defense.DefenseCoverageAdvisor;
import erekirassistant.defense.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Stage3Defense392Test {

    @Test
    void turretRoleClassificationSeparatesFrontlineArtilleryAndAntiAir() {
        assertEquals(DefensePlanFactory.TurretRole.FRONTLINE, DefensePlanFactory.classifyTurretRole("lustre"));
        assertEquals(DefensePlanFactory.TurretRole.FRONTLINE, DefensePlanFactory.classifyTurretRole("sublimate"));
        assertEquals(DefensePlanFactory.TurretRole.LONG_RANGE, DefensePlanFactory.classifyTurretRole("afflict"));
        assertEquals(DefensePlanFactory.TurretRole.LONG_RANGE, DefensePlanFactory.classifyTurretRole("titan"));
        assertEquals(DefensePlanFactory.TurretRole.LONG_RANGE, DefensePlanFactory.classifyTurretRole("malign"));
        assertEquals(DefensePlanFactory.TurretRole.ANTI_AIR, DefensePlanFactory.classifyTurretRole("disperse"));
    }

    @Test
    void thinRockRidgeDetectsAoeSplashVulnerability() {
        assertTrue(DefensePlanFactory.isThinRockRidge(2, 2.5f));
        assertFalse(DefensePlanFactory.isThinRockRidge(6, 2.5f));
    }

    @Test
    void airFlankExposureDetectsUnprotectedBacklinePower() {
        List<ThreatMap.TurretThreat> aa = List.of(new ThreatMap.TurretThreat(100f, 100f, 80f, "disperse"));
        assertFalse(DefenseCoverageAdvisor.isExposedToAirFlank(110f, 110f, aa));
        assertTrue(DefenseCoverageAdvisor.isExposedToAirFlank(400f, 400f, aa));
    }
}
