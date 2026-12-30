package erekirassistant.graph;

/** Lifecycle state of a node or edge in the unified infrastructure graph. */
public enum NodeState {
    /** Already built and active on the map. */
    EXISTING,
    /** Part of the currently evaluated construction plan. */
    PLANNED,
    /** Referenced or required connection that has not been built or planned yet. */
    MISSING
}
