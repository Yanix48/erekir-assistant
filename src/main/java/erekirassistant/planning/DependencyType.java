package erekirassistant.planning;

/** Semantic reason why one build step must precede another. */
public enum DependencyType {
    RESOURCE, POWER, LIQUID, HEAT, PAYLOAD, OUTPUT, SPATIAL
}
