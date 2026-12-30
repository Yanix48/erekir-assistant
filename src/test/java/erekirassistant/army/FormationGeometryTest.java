package erekirassistant.army;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FormationGeometryTest {

    private List<FormationGeometry.UnitSpec> sampleArmy() {
        return List.of(
            new FormationGeometry.UnitSpec(1, UnitRole.FRONT_TANK, 1, 12f, 140f),
            new FormationGeometry.UnitSpec(2, UnitRole.FRONT_TANK, 4, 22f, 200f),
            new FormationGeometry.UnitSpec(3, UnitRole.FRONT_TANK, 2, 16f, 160f),
            new FormationGeometry.UnitSpec(4, UnitRole.MECH_SUPPORT, 5, 24f, 340f),
            new FormationGeometry.UnitSpec(5, UnitRole.MECH_SUPPORT, 2, 14f, 190f),
            new FormationGeometry.UnitSpec(6, UnitRole.AIR_FLANKER, 1, 12f, 130f),
            new FormationGeometry.UnitSpec(7, UnitRole.AIR_FLANKER, 2, 14f, 160f),
            new FormationGeometry.UnitSpec(8, UnitRole.AIR_SIEGE, 4, 22f, 360f),
            new FormationGeometry.UnitSpec(9, UnitRole.NON_COMBAT, 1, 10f, 0f)
        );
    }

    @Test
    void linePhalanxPlacesTanksFrontMechsSecondAndSiegeRear() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.LINE_PHALANX, 0f, 0f, 0f, false, sampleArmy()
        );
        assertFalse(slots.containsKey(9), "Non-combat units must be excluded");
        assertEquals(8, slots.size());

        float tankX = slots.get(2).x();
        float mechX = slots.get(4).x();
        float siegeX = slots.get(8).x();

        assertTrue(tankX > mechX, "Tanks must be ahead of mechs");
        assertTrue(mechX > siegeX, "Mechs must be ahead of siege rear");
        assertTrue(Math.abs(slots.get(6).y()) > 40f, "Air flankers should guard lateral wings");
    }

    @Test
    void wedgeBreachPlacesHighestTierTankAtApex() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.WEDGE_BREACH, 100f, 100f, 0f, false, sampleArmy()
        );
        float apexX = slots.get(2).x(); // Tier 4 Vanquish
        assertTrue(apexX > slots.get(1).x(), "Highest tier tank must lead the wedge apex");
        assertTrue(apexX > slots.get(3).x(), "Highest tier tank must lead the wedge apex");
        assertEquals(100f, slots.get(2).y(), 1e-3f, "Apex must be centered");
    }

    @Test
    void flankEnvelopmentSplitsMechsAndAirToBothSides() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.FLANK_ENVELOPMENT, 0f, 0f, 0f, false, sampleArmy()
        );
        float mech1Y = slots.get(4).y();
        float mech2Y = slots.get(5).y();
        assertTrue(mech1Y * mech2Y < 0f, "Mechs should split onto opposite flanks");

        float air1Y = slots.get(6).y();
        float air2Y = slots.get(7).y();
        assertTrue(air1Y * air2Y < 0f, "Air flankers should split onto opposite outer flanks");
    }

    @Test
    void siegeKiteKeepsTanksAheadOfLongRangeSiegeUnits() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.SIEGE_KITE, 0f, 0f, 0f, false, sampleArmy()
        );
        assertTrue(slots.get(2).x() > slots.get(4).x(), "Tanks screen ahead of long-range mechs");
        assertTrue(slots.get(2).x() > slots.get(8).x(), "Tanks screen ahead of air siege units");
    }

    @Test
    void patrolInterceptFormsConvexCrescentFacingThreat() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.PATROL_INTERCEPT, 0f, 0f, 0f, false, sampleArmy()
        );
        // Center tank (tier 4, id 2) should be at least as far forward as wing tanks (ids 1, 3)
        assertTrue(slots.get(2).x() >= slots.get(1).x());
        assertTrue(slots.get(2).x() >= slots.get(3).x());
    }

    @Test
    void fogAheadPromotesUpToTwoAirFlankersToVanguardScouts() {
        Map<Integer, FormationGeometry.SlotTarget> slots = FormationGeometry.computeSlots(
            FormationType.LINE_PHALANX, 0f, 0f, 0f, true, sampleArmy()
        );
        long scoutCount = slots.values().stream().filter(FormationGeometry.SlotTarget::vanguardScout).count();
        assertEquals(2, scoutCount);
        assertTrue(slots.get(7).vanguardScout());
        assertTrue(slots.get(6).vanguardScout());
        assertTrue(slots.get(7).x() > slots.get(2).x(), "Vanguard scouts must fly ahead of front tanks");
    }
}
