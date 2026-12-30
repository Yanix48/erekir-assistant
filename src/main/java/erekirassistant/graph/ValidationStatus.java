package erekirassistant.graph;

/**
 * Unified validation status for infrastructure, power, and heat checks.
 * Missing or incomplete graph data must never be reported as {@link #VALID}.
 */
public enum ValidationStatus {
    VALID,
    INVALID,
    NOT_CHECKED
}
