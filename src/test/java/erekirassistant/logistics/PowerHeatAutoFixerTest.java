package erekirassistant.logistics;

import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraIssue;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PowerHeatAutoFixerTest {

    @Test
    void failedAutofixWithoutWorldReturnsUnfixedIssuesAndFalseSuccess() {
        List<PlanStep> steps = List.of(
            new PlanStep(15, 15, "silicon-arc-furnace", 0, "Печь без энергии")
        );
        PowerHeatAutoFixer.FixResult res = PowerHeatAutoFixer.fixAndRevalidate(steps, null, new HashSet<>());
        assertFalse(res.success());
        assertFalse(res.unfixedIssues().isEmpty());
        assertFalse(res.failureReason().isEmpty());
        assertTrue(res.fixedIssues().isEmpty());
    }

    @Test
    void validPlanNeedsNoFixesAndReturnsSuccess() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "duct", 0, "Конвейер")
        );
        PowerHeatAutoFixer.FixResult res = PowerHeatAutoFixer.fixAndRevalidate(steps, null, new HashSet<>());
        assertTrue(res.success());
        assertTrue(res.unfixedIssues().isEmpty());
        assertEquals("", res.failureReason());
    }

    @Test
    void duplicateAndOccupiedTileStepsAreRejected() {
        PlanStep step = new PlanStep(20, 20, "beam-node", 0, "Узел");
        Set<Long> occupied = Set.of((((long) 20) << 32) | (20 & 0xffffffffL));
        assertFalse(PowerHeatAutoFixer.isValidNonDuplicateStep(step, null, occupied, Set.of()));
        assertFalse(PowerHeatAutoFixer.isValidNonDuplicateStep(step, null, Set.of(), occupied));
        assertTrue(PowerHeatAutoFixer.isValidNonDuplicateStep(step, null, Set.of(), Set.of()));
    }

    @Test
    void fixResultBackwardsCompatibleConstructorReflectsReportValidity() {
        InfraIssue err = new InfraIssue(InfraIssue.Severity.ERROR, ConnectionType.POWER, 0, 10, 10, "Нет энергии");
        PowerHeatValidator.PowerHeatReport bad = new PowerHeatValidator.PowerHeatReport(List.of(err), 0f, 300f);
        PowerHeatAutoFixer.FixResult badRes = new PowerHeatAutoFixer.FixResult(List.of(), bad);
        assertFalse(badRes.success());
        assertEquals(1, badRes.unfixedIssues().size());

        PowerHeatValidator.PowerHeatReport ok = new PowerHeatValidator.PowerHeatReport(List.of(), 400f, 300f);
        PowerHeatAutoFixer.FixResult okRes = new PowerHeatAutoFixer.FixResult(List.of(), ok);
        assertTrue(okRes.success());
        assertTrue(okRes.unfixedIssues().isEmpty());
    }

    @Test
    void failedAutofixRestoresSnapshotAndLeavesPlanUnchanged() {
        PlanStep s0 = new PlanStep(15, 15, "silicon-arc-furnace", 0, "Печь", "silicon");
        List<PlanStep> originalSteps = List.of(s0);
        Set<Long> occupied = new HashSet<>();
        long preKey = (((long) 5) << 32) | (5 & 0xffffffffL);
        occupied.add(preKey);

        erekirassistant.planning.AssistantPlan plan = new erekirassistant.planning.AssistantPlan(
            "Тест отката", originalSteps, List.of(), erekirassistant.planning.PlanStatus.BLOCKED
        );
        erekirassistant.planning.AssistantPlan after = PowerHeatAutoFixer.fixPlan(plan, null, occupied);

        assertSame(plan, after, "Original plan must be returned untouched when autofix fails");
        assertEquals(Set.of(preKey), occupied, "Occupied tiles must be rolled back on failure");
        PowerHeatAutoFixer.StateSnapshot snap = PowerHeatAutoFixer.captureSnapshot(originalSteps, occupied);
        assertEquals("silicon", snap.routerConfigs().get((((long) 15) << 32) | (15 & 0xffffffffL)));
    }

    @Test
    void repeatedAutofixOnValidPlanIsIdempotent() {
        List<PlanStep> steps = List.of(new PlanStep(10, 10, "duct", 0, "Конвейер"));
        Set<Long> occupied = new HashSet<>();
        PowerHeatAutoFixer.FixResult first = PowerHeatAutoFixer.fixAndRevalidate(steps, null, occupied);
        PowerHeatAutoFixer.FixResult second = PowerHeatAutoFixer.fixAndRevalidate(first.steps(), null, occupied);

        assertTrue(first.success());
        assertTrue(second.success());
        assertEquals(first.steps(), second.steps());
    }
}
