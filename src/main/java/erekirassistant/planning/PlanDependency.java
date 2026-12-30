package erekirassistant.planning;

import java.util.Objects;

/**
 * Directed dependency between two step positions in a plan.
 * The prerequisite must be completed before the dependent step is scheduled.
 */
public record PlanDependency(int prerequisiteStep, int dependentStep,
                             DependencyType type, String description) {
    public PlanDependency {
        if (prerequisiteStep < 0 || dependentStep < 0) {
            throw new IllegalArgumentException("step indexes must be non-negative");
        }
        Objects.requireNonNull(type, "type");
        description = description == null ? "" : description;
    }

    public PlanDependency(int prerequisiteStep, int dependentStep, DependencyType type) {
        this(prerequisiteStep, dependentStep, type, "");
    }
}
