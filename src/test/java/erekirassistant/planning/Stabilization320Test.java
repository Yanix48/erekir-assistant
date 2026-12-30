package erekirassistant.planning;

import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.production.RecipeSolver;
import erekirassistant.safety.SafeBuild;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class Stabilization320Test {

    @Test
    void recipeSolverTransactionRejectsAnyMissingDependency() {
        assertTrue(RecipeSolver.evaluateProducerTransaction(true, true, true, true, true));
        assertFalse(RecipeSolver.evaluateProducerTransaction(false, true, true, true, true));
        assertFalse(RecipeSolver.evaluateProducerTransaction(true, false, true, true, true));
        assertFalse(RecipeSolver.evaluateProducerTransaction(true, true, false, true, true));
        assertFalse(RecipeSolver.evaluateProducerTransaction(true, true, true, false, true));
        assertFalse(RecipeSolver.evaluateProducerTransaction(true, true, true, true, false));
    }

    @Test
    void heatRouterOnlyCountsHeaterWhenPowerIsConfirmed() {
        assertFalse(HeatRouter.shouldCountHeaterHeat(true, false, false));
        assertTrue(HeatRouter.shouldCountHeaterHeat(true, true, false));
        assertTrue(HeatRouter.shouldCountHeaterHeat(true, false, true));
        assertTrue(HeatRouter.shouldCountHeaterHeat(false, false, false));
    }

    @Test
    void safeBuildEnforcesReplacePolicyAndExpectedOriginalBlock() {
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.NONE, "duct", "duct", true, false));
        assertTrue(SafeBuild.isReplacementAllowed(ReplacePolicy.REPLACE_OWN_DUCT, "duct", "duct", true, false));
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.REPLACE_OWN_DUCT, "duct", "duct-router", true, false));
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.REPLACE_OWN_DUCT, "duct", "duct", false, false));

        assertTrue(SafeBuild.isReplacementAllowed(ReplacePolicy.UPGRADE_OWN_DRILL, "plasma-bore", "plasma-bore", true, false));
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.UPGRADE_OWN_DRILL, "plasma-bore", "duct", true, false));

        assertTrue(SafeBuild.isReplacementAllowed(ReplacePolicy.RECLAIM_DERELICT, "breach", "breach", false, true));
        assertFalse(SafeBuild.isReplacementAllowed(ReplacePolicy.RECLAIM_DERELICT, "breach", "breach", false, false));
    }

    @Test
    void planExecutorClampsDeferAndBlocksLookaheadUntilPrerequisiteBuilt() {
        PlanStep prereq = new PlanStep(10, 10, "beam-node", 0, "Энергия");
        PlanStep dependent = new PlanStep(12, 10, "silicon-arc-furnace", 0, "Завод");
        PlanStep unrelated = new PlanStep(20, 20, "duct", 0, "Конвейер");

        PlanDependencyGraph graph = PlanDependencyGraph.builder(List.of(prereq, unrelated, dependent))
            .dependsOn(0, 2, DependencyType.POWER)
            .build();

        List<PlanStep> queue = List.of(prereq, unrelated, dependent);
        int clamped = PlanExecutor.clampDeferIndexForDag(graph, queue, 0, 3);
        assertEquals(2, clamped, "Defer must stop before dependent step at index 2");

        Map<PlanStep, StepState> states = new HashMap<>();
        states.put(prereq, StepState.PENDING);
        assertFalse(PlanExecutor.canQueueLookaheadStep(graph, states, dependent));

        states.put(prereq, StepState.BUILDING);
        assertFalse(PlanExecutor.canQueueLookaheadStep(graph, states, dependent));

        states.put(prereq, StepState.BUILT);
        assertTrue(PlanExecutor.canQueueLookaheadStep(graph, states, dependent));
    }

    @Test
    void powerAuditorChecksIndependentPowerGraphsSeparately() {
        // One healthy graph (+80 surplus) and one overloaded graph (-40 deficit)
        List<float[]> splitGraphs = List.of(
            new float[]{100f, 20f},
            new float[]{10f, 50f}
        );
        assertTrue(PowerAuditor.hasDeficitAcrossGraphs(splitGraphs, 10f));

        List<float[]> healthyGraphs = List.of(
            new float[]{100f, 20f}
        );
        assertFalse(PowerAuditor.hasDeficitAcrossGraphs(healthyGraphs, 30f));
        assertTrue(PowerAuditor.hasDeficitAcrossGraphs(healthyGraphs, 90f));
        assertTrue(PowerAuditor.hasDeficitAcrossGraphs(List.of(), 10f));
    }
}
