package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlanExecutionOutcomeTest {
    @Test
    void reportsSuccessOnlyWhenNoStepsWereSkipped() {
        assertEquals(PlanExecutionOutcome.SUCCEEDED, PlanExecutionOutcome.fromCounts(0));
        assertEquals(PlanExecutionOutcome.PARTIAL, PlanExecutionOutcome.fromCounts(1));
        assertEquals(PlanExecutionOutcome.PARTIAL, PlanExecutionOutcome.fromCounts(4));
    }
}
