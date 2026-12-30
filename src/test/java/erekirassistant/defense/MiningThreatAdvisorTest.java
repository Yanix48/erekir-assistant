package erekirassistant.defense;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MiningThreatAdvisorTest {

    @Test
    void penalizesDepositsInsideOrNearEnemyTurretRange() {
        double insideRange = MiningThreatAdvisor.computeTurretPenalty(18.0, 20.0);
        double nearRange = MiningThreatAdvisor.computeTurretPenalty(30.0, 20.0);
        double safeRear = MiningThreatAdvisor.computeTurretPenalty(60.0, 20.0);

        assertTrue(insideRange > nearRange);
        assertTrue(nearRange > safeRear);
        assertEquals(0.0, safeRear, 1e-6);
    }

    @Test
    void penalizesDepositsCloseToEnemySpawners() {
        assertTrue(MiningThreatAdvisor.computeSpawnerPenalty(20.0) > MiningThreatAdvisor.computeSpawnerPenalty(40.0));
        assertEquals(0.0, MiningThreatAdvisor.computeSpawnerPenalty(60.0), 1e-6);
    }
}
