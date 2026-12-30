package erekirassistant.planning;

/** Lifecycle of a plan: no construction is allowed before explicit player approval. */
public enum PlanStatus {
    DRAFT,
    WAITING_FOR_CONFIRMATION,
    APPROVED,
    EXECUTING,
    COMPLETED,
    CANCELLED,
    BLOCKED
}
