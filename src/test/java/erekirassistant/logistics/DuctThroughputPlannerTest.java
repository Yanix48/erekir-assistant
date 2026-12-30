package erekirassistant.logistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DuctThroughputPlannerTest {

    @Test
    void enforcesExact75PercentThresholdOf15PerSec() {
        assertEquals(11.25f, DuctThroughputPlanner.SHARE_LOAD_THRESHOLD, 1e-4f);
        assertTrue(DuctThroughputPlanner.canShareBranch(11.25f, 0.0f));
        assertFalse(DuctThroughputPlanner.canShareBranch(11.25f, 0.01f));
        assertTrue(DuctThroughputPlanner.canShareBranch(6.25f, 5.0f));
    }

    @Test
    void handlesZeroCoverageSafelyInRateEstimate() {
        assertTrue(DuctThroughputPlanner.estimateDrillRate(null, 0) >= 5.0f);
    }

    @Test
    void donorLineScoringPrefersSufficientFlowOverWeakNearbyLine() {
        double weakNear = DuctThroughputPlanner.scoreDonorLine(8.0, 2.0f, 6.0f);
        double richFarther = DuctThroughputPlanner.scoreDonorLine(25.0, 9.0f, 6.0f);
        assertTrue(richFarther < weakNear, "line with sufficient flow must beat weak nearby line");
    }

    @Test
    void rejectsUnknownCapacityPlannedBranches() {
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(0.0f, 0.0f, 1.0f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(-5.0f, 0.0f, 1.0f));
    }

    @Test
    void preventsMultipleConsumersFromOverloadingSharedBranch() {
        float supply = 12.0f;
        float reserved = 0.0f;
        assertTrue(DuctThroughputPlanner.canTapPlannedBranch(supply, reserved, 4.0f));
        reserved += 4.0f;
        assertTrue(DuctThroughputPlanner.canTapPlannedBranch(supply, reserved, 4.0f));
        reserved += 4.0f;
        assertTrue(DuctThroughputPlanner.canTapPlannedBranch(supply, reserved, 3.25f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(supply, reserved, 3.3f),
            "total demand exceeding 75% duct cap (11.25/s) must be rejected");
    }

    @Test
    void directionalDuctFlowRejectsParallelSideBySideAndHeadOnLines() {
        // Two parallel ducts going North (rot=1), checked East (dir=0)
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 1, false, 1, 0));
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 1, false, 1, 2));

        // Head-on opposing ducts: A points East (0), B points West (2), dir A->B is East (0)
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 0, false, 2, 0));
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 2, false, 0, 2));
    }

    @Test
    void directionalDuctFlowAllowsStraightChainsTJunctionsAndDistributors() {
        // Straight chain East (rot=0 -> rot=0 along dir=0)
        assertTrue(DuctThroughputPlanner.canPushDirection(false, 0, false, 0, 0));
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 0, false, 0, 2));

        // T-junction: A points East (0) into side of B pointing North (1)
        assertTrue(DuctThroughputPlanner.canPushDirection(false, 0, false, 1, 0));
        assertFalse(DuctThroughputPlanner.canPushDirection(false, 1, false, 0, 2));

        // Duct pointing into distributor, and distributor pushing into outgoing duct
        assertTrue(DuctThroughputPlanner.canPushDirection(false, 0, true, 0, 0));
        assertTrue(DuctThroughputPlanner.canPushDirection(true, 0, false, 0, 0));
        assertFalse(DuctThroughputPlanner.canPushDirection(true, 0, false, 2, 0));
    }

    @Test
    void directionalDuctFlowWorksAcrossAllFourCardinalDirections() {
        for (int rot = 0; rot < 4; rot++) {
            int opp = (rot + 2) & 3;
            assertTrue(DuctThroughputPlanner.canPushDirection(false, rot, false, rot, rot));
            assertFalse(DuctThroughputPlanner.canPushDirection(false, rot, false, opp, rot));
            assertFalse(DuctThroughputPlanner.canPushDirection(false, rot, false, rot, opp));
            assertTrue(DuctThroughputPlanner.canPushDirection(true, 0, false, rot, rot));
            assertFalse(DuctThroughputPlanner.canPushDirection(true, 0, false, opp, rot));
        }
    }
}
