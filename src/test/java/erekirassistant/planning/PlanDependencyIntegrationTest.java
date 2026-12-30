package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Integration coverage for AssistantPlan -> dependency graph -> stable build queue. */
class PlanDependencyIntegrationTest {
    private PlanStep step(String name) {
        return new PlanStep(0, 0, name, 0, name);
    }

    @Test
    void assistantPlanQueueHonorsMixedInfrastructureAndPayloadDependencies() {
        List<PlanStep> steps = List.of(
            step("assembler"),
            step("reinforced-payload-conveyor"),
            step("factory"),
            step("resource-route"),
            step("power-route"),
            step("liquid-route"),
            step("output-route")
        );
        List<PlanDependency> edges = List.of(
            new PlanDependency(2, 1, DependencyType.PAYLOAD),
            new PlanDependency(1, 0, DependencyType.PAYLOAD),
            new PlanDependency(3, 2, DependencyType.RESOURCE),
            new PlanDependency(4, 2, DependencyType.POWER),
            new PlanDependency(5, 2, DependencyType.LIQUID),
            new PlanDependency(2, 6, DependencyType.OUTPUT)
        );
        AssistantPlan plan = new AssistantPlan("integration", steps, List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION, null, List.of(), edges);

        assertEquals(List.of("resource-route", "power-route", "liquid-route", "factory",
                "reinforced-payload-conveyor", "assembler", "output-route"),
            PlanPrioritizer.sort(plan.dependencyGraph()).stream().map(PlanStep::purpose).toList());
        assertEquals(List.of(), PlanGraphValidator.validate(plan.dependencyGraph()).errors());
    }

    @Test
    void assistantPlanGraphRejectsCyclesBeforeScheduling() {
        AssistantPlan plan = new AssistantPlan("cyclic", List.of(step("a"), step("b")), List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION, null, List.of(), List.of(
                new PlanDependency(0, 1, DependencyType.RESOURCE),
                new PlanDependency(1, 0, DependencyType.POWER)
            ));

        assertFalse(PlanGraphValidator.validate(plan.dependencyGraph()).valid());
        assertThrows(IllegalArgumentException.class,
            () -> PlanPrioritizer.sort(plan.dependencyGraph()));
    }
}
