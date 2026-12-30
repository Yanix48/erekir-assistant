package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlanDependencyGraphTest {
    private PlanStep step(String name) {
        return new PlanStep(0, 0, name, 0, null);
    }

    @Test
    void prerequisiteIsScheduledBeforeConsumerEvenWhenDeclaredLater() {
        List<PlanStep> steps = List.of(step("consumer"), step("duct"), step("producer"));
        PlanDependencyGraph graph = PlanDependencyGraph.builder(steps)
            .dependsOn(2, 1, DependencyType.RESOURCE)
            .dependsOn(1, 0, DependencyType.OUTPUT)
            .build();

        assertEquals(List.of("producer", "duct", "consumer"),
            PlanScheduler.schedule(graph).stream().map(PlanStep::blockName).toList());
    }

    @Test
    void independentStepsKeepStableOriginalOrder() {
        List<PlanStep> steps = List.of(step("zeta"), step("alpha"), step("middle"));
        PlanDependencyGraph graph = new PlanDependencyGraph(steps, List.of());

        assertEquals(steps, PlanScheduler.schedule(graph));
        assertEquals(steps, PlanScheduler.schedule(graph));
    }

    @Test
    void readyIndependentStepKeepsOriginalOrderWhenAnotherChainExists() {
        List<PlanStep> steps = List.of(step("first"), step("second"), step("third"));
        PlanDependencyGraph graph = PlanDependencyGraph.builder(steps)
            .dependsOn(2, 0, DependencyType.POWER)
            .build();

        assertEquals(List.of("second", "third", "first"),
            PlanScheduler.schedule(graph).stream().map(PlanStep::blockName).toList());
    }

    @Test
    void reportsMissingStepReferences() {
        PlanDependencyGraph graph = PlanDependencyGraph.builder(List.of(step("only")))
            .dependsOn(0, 4, DependencyType.RESOURCE)
            .build();

        PlanGraphValidator.ValidationResult result = PlanGraphValidator.validate(graph);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("missing dependent step 4")));
        assertThrows(IllegalArgumentException.class, () -> PlanScheduler.schedule(graph));
    }

    @Test
    void detectsMultiNodeCycle() {
        PlanDependencyGraph graph = PlanDependencyGraph.builder(
                List.of(step("a"), step("b"), step("c")))
            .dependsOn(0, 1, DependencyType.RESOURCE)
            .dependsOn(1, 2, DependencyType.POWER)
            .dependsOn(2, 0, DependencyType.LIQUID)
            .build();

        PlanGraphValidator.ValidationResult result = PlanGraphValidator.validate(graph);
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("cycle")));
        assertThrows(IllegalArgumentException.class, () -> PlanScheduler.schedule(graph));
    }

    @Test
    void detectsSelfCycle() {
        PlanDependencyGraph graph = PlanDependencyGraph.builder(List.of(step("a")))
            .dependsOn(0, 0, DependencyType.SPATIAL)
            .build();

        assertFalse(PlanGraphValidator.validate(graph).valid());
    }

    @Test
    void validatesAllDependencyTypes() {
        assertEquals(7, DependencyType.values().length);
    }

    @Test
    void graphDefensivelyCopiesInputs() {
        var steps = new java.util.ArrayList<>(List.of(step("a")));
        var edges = new java.util.ArrayList<PlanDependency>();
        PlanDependencyGraph graph = new PlanDependencyGraph(steps, edges);
        steps.add(step("b"));
        edges.add(new PlanDependency(0, 1, DependencyType.RESOURCE));

        assertEquals(1, graph.steps().size());
        assertTrue(graph.dependencies().isEmpty());
    }
}
