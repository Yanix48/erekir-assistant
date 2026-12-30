package erekirassistant.army;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TargetScorerTest {

    @Test
    void antiAirSpecialistPrioritizesMissilesAndAirTargets() {
        double missileScore = TargetScorer.scoreEnemyUnit(true, true, 1.0f, 100f, true);
        double groundScore = TargetScorer.scoreEnemyUnit(false, false, 1.0f, 100f, true);
        assertTrue(missileScore > groundScore + 100.0);
    }

    @Test
    void damagedTargetsGetFocusFireBonus() {
        double wounded = TargetScorer.scoreEnemyUnit(false, false, 0.2f, 100f, false);
        double healthy = TargetScorer.scoreEnemyUnit(false, false, 1.0f, 100f, false);
        assertTrue(wounded > healthy);
    }

    @Test
    void highThreatErekirTurretsOutrankBasicBreach() {
        assertTrue(TargetScorer.turretThreatWeight("malign") > TargetScorer.turretThreatWeight("titan"));
        assertTrue(TargetScorer.turretThreatWeight("titan") > TargetScorer.turretThreatWeight("breach"));
    }
}
