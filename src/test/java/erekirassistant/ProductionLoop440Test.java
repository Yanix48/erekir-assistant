package erekirassistant;

import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.mining.DrillSpec;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.safety.SafeBuild;
import erekirassistant.units.UnitProductionPlanFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProductionLoop440Test {

    @Test
    void plannedBranchEnforcesBoth75PercentCapAndKnownSupply() {
        assertTrue(DuctThroughputPlanner.canTapPlannedBranch(10.0f, 0.0f, 5.0f));
        assertTrue(DuctThroughputPlanner.canTapPlannedBranch(10.0f, 5.0f, 5.0f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(10.0f, 5.0f, 5.1f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(15.0f, 7.0f, 5.0f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(0.0f, 6.0f, 5.25f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(0.0f, 6.0f, 5.3f));
        assertFalse(DuctThroughputPlanner.canTapPlannedBranch(-1.0f, 0.0f, 1.0f));
    }

    @Test
    void layoutSpacingDefinesCleanGapBuffers() {
        assertEquals(0, SafeBuild.LayoutSpacing.COMPACT.bufferTiles);
        assertEquals(1, SafeBuild.LayoutSpacing.STANDARD_GAP_1.bufferTiles);
        assertEquals(2, SafeBuild.LayoutSpacing.CORRIDOR_GAP_2.bufferTiles);
    }

    @Test
    void sharedDrillRateFormulaAppliesErekirBoostMultipliers() {
        assertEquals(1.8, DrillSpec.effectiveRatePerSec("large-plasma-bore", 0.6, 3, false), 1e-4);
        assertEquals(4.5, DrillSpec.effectiveRatePerSec("large-plasma-bore", 0.6, 3, true), 1e-4);
        assertEquals(6.0, DrillSpec.effectiveRatePerSec("large-cliff-crusher", 1.25, 3, true), 1e-4);
        assertEquals(2.0, DrillSpec.effectiveRatePerSec("eruption-drill", 1.0, 1, true), 1e-4);
    }

    @Test
    void depositSystemScoreFavorsRicherFartherDepositOverTinyNearPatch() {
        double tinyNear = MiningPlanFactory.scoreDepositSystem(1.5, 10.0, 1, 0.0);
        double richFar = MiningPlanFactory.scoreDepositSystem(8.0, 55.0, 3, 5.0);
        assertTrue(richFar > tinyNear);
    }

    @Test
    void unitProductionReadinessRejectsNullProducerAndComputesSafeDemand() {
        assertFalse(UnitProductionPlanFactory.isProducerReady(null));
        assertEquals(0.5f, UnitProductionPlanFactory.computeInputDemandPerSec(null, 3), 1e-4f);
    }
}
