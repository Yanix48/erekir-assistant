package erekirassistant.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArmyLogicTest {

    @Test
    void unitFilterMatchesExpectedRoles() {
        assertTrue(UnitFilter.GROUND_ONLY.matches(UnitRole.FRONT_TANK));
        assertTrue(UnitFilter.GROUND_ONLY.matches(UnitRole.MECH_SUPPORT));
        assertFalse(UnitFilter.GROUND_ONLY.matches(UnitRole.AIR_FLANKER));
        assertFalse(UnitFilter.GROUND_ONLY.matches(UnitRole.NON_COMBAT));

        assertTrue(UnitFilter.AIR_ONLY.matches(UnitRole.AIR_FLANKER));
        assertTrue(UnitFilter.AIR_ONLY.matches(UnitRole.AIR_SIEGE));
        assertFalse(UnitFilter.AIR_ONLY.matches(UnitRole.FRONT_TANK));

        assertTrue(UnitFilter.MECHS_AND_SIEGE.matches(UnitRole.MECH_SUPPORT));
        assertTrue(UnitFilter.MECHS_AND_SIEGE.matches(UnitRole.AIR_SIEGE));
        assertFalse(UnitFilter.MECHS_AND_SIEGE.matches(UnitRole.FRONT_TANK));
    }

    @Test
    void repairRetreatUsesHysteresisAndExemptions() {
        // Triggers below 25% HP
        assertTrue(FormationUnitAI.nextRetreatState(false, 0.20f, FormationType.LINE_PHALANX, false));
        assertFalse(FormationUnitAI.nextRetreatState(false, 0.30f, FormationType.LINE_PHALANX, false));

        // Stays retreating until >= 65% HP
        assertTrue(FormationUnitAI.nextRetreatState(true, 0.50f, FormationType.LINE_PHALANX, false));
        assertFalse(FormationUnitAI.nextRetreatState(true, 0.65f, FormationType.LINE_PHALANX, false));

        // Wedge breach and vanguard scouts do not retreat
        assertFalse(FormationUnitAI.nextRetreatState(false, 0.10f, FormationType.WEDGE_BREACH, false));
        assertFalse(FormationUnitAI.nextRetreatState(false, 0.10f, FormationType.LINE_PHALANX, true));
    }

    @Test
    void eludeHoversOverDeepLiquidsButStopsAtWalls() {
        // Elude: isFlying=false, canHover=true
        assertTrue(FormationUnitAI.isPassableFlags(false, true, false, UnitRole.AIR_FLANKER, false, true));
        assertFalse(FormationUnitAI.isPassableFlags(true, false, false, UnitRole.AIR_FLANKER, false, true));
        // Tanks cannot cross deep liquids
        assertFalse(FormationUnitAI.isPassableFlags(false, true, false, UnitRole.FRONT_TANK, false, false));
        // True flying ships (Avert+) cross both walls and liquids
        assertTrue(FormationUnitAI.isPassableFlags(true, true, false, UnitRole.AIR_FLANKER, true, false));
    }
}
