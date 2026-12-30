package erekirassistant.planning;

import java.util.ArrayList;
import java.util.List;

/** Structural validation for dependency graphs. Does not inspect live game infrastructure. */
public final class PlanGraphValidator {
    private PlanGraphValidator() {}

    public record ValidationResult(List<String> errors) {
        public ValidationResult {
            errors = List.copyOf(errors);
        }
        public boolean valid() { return errors.isEmpty(); }
    }

    public static ValidationResult validate(PlanDependencyGraph graph) {
        List<String> errors = new ArrayList<>();
        if (graph == null) {
            errors.add("graph is null");
            return new ValidationResult(errors);
        }
        int size = graph.steps().size();
        for (int i = 0; i < graph.dependencies().size(); i++) {
            PlanDependency edge = graph.dependencies().get(i);
            if (edge.prerequisiteStep() >= size) {
                errors.add("dependency " + i + " references missing prerequisite step "
                    + edge.prerequisiteStep());
            }
            if (edge.dependentStep() >= size) {
                errors.add("dependency " + i + " references missing dependent step "
                    + edge.dependentStep());
            }
            if (edge.prerequisiteStep() == edge.dependentStep()) {
                errors.add("dependency " + i + " is a self-cycle at step " + edge.prerequisiteStep());
            }
        }
        if (errors.isEmpty() && PlanScheduler.hasCycle(graph)) {
            errors.add("dependency graph contains a cycle");
        }
        return new ValidationResult(errors);
    }
}
