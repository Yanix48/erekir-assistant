package erekirassistant.planning;

/**
 * Typed replacement policy for a {@link PlanStep} replacing the fragile string-prefix marker.
 */
public enum ReplacePolicy {
    /** Never overwrite any existing non-replaceable block. */
    NONE,
    /** Allowed to upgrade/replace player's own item duct or router in place. */
    REPLACE_OWN_DUCT,
    /** Allowed to upgrade/replace player's own liquid conduit or router in place. */
    REPLACE_OWN_CONDUIT,
    /** Allowed to upgrade player's own drill on the same ore patch. */
    UPGRADE_OWN_DRILL,
    /** Allowed to reclaim derelict neutral structures. */
    RECLAIM_DERELICT,
    /** Allowed to replace an explicitly snapshotted capture target if unchanged. */
    CAPTURE_ALLOWED_TARGET
}
