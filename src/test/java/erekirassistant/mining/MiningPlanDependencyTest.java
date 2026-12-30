package erekirassistant.mining;

import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanDependencyGraph;
import erekirassistant.planning.PlanScheduler;
import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MiningPlanDependencyTest {
    @Test
    void prerequisiteRangeCreatesTypedEdgesIntoConsumer() {
        List<PlanDependency> edges = new ArrayList<>();
        MiningPlanFactory.addPrerequisiteRange(edges, 1, 4, 0,
            DependencyType.RESOURCE, "input ready");

        assertEquals(3, edges.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(i + 1, edges.get(i).prerequisiteStep());
            assertEquals(0, edges.get(i).dependentStep());
            assertEquals(DependencyType.RESOURCE, edges.get(i).type());
        }
    }

    @Test
    void outputRangeDependsOnFactory() {
        List<PlanDependency> edges = new ArrayList<>();
        MiningPlanFactory.addDependentRange(edges, 0, 4, 6,
            DependencyType.OUTPUT, "output after factory");

        assertEquals(2, edges.size());
        assertEquals(0, edges.get(0).prerequisiteStep());
        assertEquals(4, edges.get(0).dependentStep());
        assertEquals(0, edges.get(1).prerequisiteStep());
        assertEquals(5, edges.get(1).dependentStep());
        assertTrue(edges.stream().allMatch(e -> e.type() == DependencyType.OUTPUT));
    }

    @Test
    void schedulerMovesPrerequisitesBeforeFactoryAndOutputAfterIt() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "factory", 0, "factory"),
            new PlanStep(1, 1, "drill", 0, "drill"),
            new PlanStep(2, 1, "duct", 0, "resource route"),
            new PlanStep(11, 10, "output-duct", 0, "output route")
        );
        List<PlanDependency> edges = new ArrayList<>();
        MiningPlanFactory.addPrerequisiteRange(edges, 1, 3, 0,
            DependencyType.RESOURCE, "input ready");
        MiningPlanFactory.addDependentRange(edges, 0, 3, 4,
            DependencyType.OUTPUT, "output after factory");

        List<PlanStep> scheduled = PlanScheduler.schedule(new PlanDependencyGraph(steps, edges));
        assertEquals(List.of("drill", "resource route", "factory", "output route"),
            scheduled.stream().map(PlanStep::purpose).toList());
    }

    @Test
    void emptyRangeDoesNotInventDependencies() {
        List<PlanDependency> edges = new ArrayList<>();
        MiningPlanFactory.addPrerequisiteRange(edges, 2, 2, 0,
            DependencyType.POWER, "no planned power steps");
        assertTrue(edges.isEmpty());
    }
}
