package erekirassistant.planning;

/** Result of the most recently executed construction plan. */
public enum PlanExecutionOutcome {
    NONE,
    RUNNING,
    SUCCEEDED,
    PARTIAL,
    CANCELLED;

    public static PlanExecutionOutcome fromCounts(int skippedSteps) {
        return skippedSteps > 0 ? PARTIAL : SUCCEEDED;
    }
}
