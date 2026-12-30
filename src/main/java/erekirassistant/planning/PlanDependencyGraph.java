package erekirassistant.planning;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable DAG input: the original plan steps plus explicit directed dependencies. */
public final class PlanDependencyGraph {
    private final List<PlanStep> steps;
    private final List<PlanDependency> dependencies;

    public PlanDependencyGraph(List<PlanStep> steps, List<PlanDependency> dependencies) {
        this.steps = steps == null ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(steps));
        this.dependencies = dependencies == null ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(dependencies));
        if (this.steps.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("steps must not contain null");
        }
        if (this.dependencies.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("dependencies must not contain null");
        }
    }

    public List<PlanStep> steps() { return steps; }
    public List<PlanDependency> dependencies() { return dependencies; }

    public static Builder builder(List<PlanStep> steps) { return new Builder(steps); }

    public static final class Builder {
        private final List<PlanStep> steps;
        private final List<PlanDependency> dependencies = new ArrayList<>();

        private Builder(List<PlanStep> steps) {
            this.steps = steps == null ? List.of() : new ArrayList<>(steps);
        }

        public Builder dependsOn(int prerequisiteStep, int dependentStep, DependencyType type) {
            dependencies.add(new PlanDependency(prerequisiteStep, dependentStep, type));
            return this;
        }

        public Builder dependsOn(int prerequisiteStep, int dependentStep,
                                 DependencyType type, String description) {
            dependencies.add(new PlanDependency(prerequisiteStep, dependentStep, type, description));
            return this;
        }

        public PlanDependencyGraph build() { return new PlanDependencyGraph(steps, dependencies); }
    }
}
