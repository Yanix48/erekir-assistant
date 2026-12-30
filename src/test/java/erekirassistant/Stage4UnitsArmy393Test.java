package erekirassistant;

import erekirassistant.army.FormationType;
import erekirassistant.army.FormationUnitAI;
import erekirassistant.army.TargetScorer;
import erekirassistant.units.UnitProductionPlanFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Stage4UnitsArmy393Test {

    @Test
    void unitLineMatchesTerrainObstaclesAndPocketLock() {
        assertEquals(
            UnitProductionPlanFactory.TerrainMobility.HOVER_OR_AIR,
            UnitProductionPlanFactory.recommendUnitLineForTerrain(true, false, false)
        );
        assertEquals(
            UnitProductionPlanFactory.TerrainMobility.MECH_ROUGH,
            UnitProductionPlanFactory.recommendUnitLineForTerrain(false, true, false)
        );
        assertEquals(
            UnitProductionPlanFactory.TerrainMobility.HOVER_OR_AIR,
            UnitProductionPlanFactory.recommendUnitLineForTerrain(false, false, true)
        );
    }

    @Test
    void t5TimingAndPayloadConveyorOrientationChecks() {
        assertTrue(UnitProductionPlanFactory.shouldPreferT3T4OverT5(150.0, true));
        assertFalse(UnitProductionPlanFactory.shouldPreferT3T4OverT5(420.0, true));
        assertTrue(UnitProductionPlanFactory.shouldBuildExtraCoreForCap(15, 16));
        assertFalse(UnitProductionPlanFactory.shouldBuildExtraCoreForCap(8, 16));

        assertTrue(UnitProductionPlanFactory.conveyorPointsIntoTarget(10, 10, 0, 11, 10));
        assertFalse(UnitProductionPlanFactory.conveyorPointsIntoTarget(10, 10, 2, 11, 10));
    }

    @Test
    void surgicalRaidScoresPowerSupplyAndUnitFactoriesHigh() {
        double nodeFlank = TargetScorer.scoreEnemyBuildingMetrics(
            "beam-node", false, false, true, false, false, false, 1f, 50f, FormationType.FLANK_ENVELOPMENT);
        double supplyFlank = TargetScorer.scoreEnemyBuildingMetrics(
            "duct", false, false, false, true, false, false, 1f, 50f, FormationType.FLANK_ENVELOPMENT);
        double crafterFlank = TargetScorer.scoreEnemyBuildingMetrics(
            "silicon-arc-furnace", false, false, false, false, false, true, 1f, 50f, FormationType.FLANK_ENVELOPMENT);

        assertTrue(nodeFlank > supplyFlank);
        assertTrue(supplyFlank > crafterFlank);
    }

    @Test
    void groupSyncSpeedAndAirSplashStandoffWork() {
        assertEquals(2.3f, FormationUnitAI.clampGroupSyncSpeed(5.0f, 2.0f, false), 1e-4f);
        assertEquals(5.0f, FormationUnitAI.clampGroupSyncSpeed(5.0f, 2.0f, true), 1e-4f);
        assertTrue(FormationUnitAI.safeSplashStandOffDist(true, 220f) >= 48f);
        assertEquals(0f, FormationUnitAI.safeSplashStandOffDist(false, 220f), 1e-4f);
    }
}
