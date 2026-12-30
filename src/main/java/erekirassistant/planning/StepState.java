package erekirassistant.planning;

/**
 * Explicit execution lifecycle state for each step tracked by {@link PlanExecutor}.
 */
public enum StepState {
    PENDING,
    QUEUED,
    BUILDING,
    BUILT,
    DEFERRED,
    FAILED,
    CANCELLED,
    SKIPPED
}
