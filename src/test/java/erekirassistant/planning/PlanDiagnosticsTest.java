package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanDiagnosticsTest {

    @Test
    void analyzeEmptyPlanReportsGraphIssue() {
        AssistantPlan empty = new AssistantPlan(
            "Пустой план", List.of(), List.of(), PlanStatus.BLOCKED
        );
        List<PlanDiagnostics.DiagnosticEntry> entries = PlanDiagnostics.analyze(empty);
        assertEquals(1, entries.size());
        assertEquals(PlanDiagnostics.DiagnosticCategory.GRAPH, entries.get(0).category());
    }

    @Test
    void groupByCategoryGroupsEntriesCorrectly() {
        List<PlanDiagnostics.DiagnosticEntry> entries = List.of(
            new PlanDiagnostics.DiagnosticEntry(
                PlanDiagnostics.DiagnosticCategory.POWER, 0, "Шаг 1", 10, 10,
                "Нет энергии", "Подключите BeamNode", List.of(1)
            ),
            new PlanDiagnostics.DiagnosticEntry(
                PlanDiagnostics.DiagnosticCategory.POWER, 2, "Шаг 3", 12, 10,
                "Изолированный потребитель", "Подключите BeamNode", List.of()
            ),
            new PlanDiagnostics.DiagnosticEntry(
                PlanDiagnostics.DiagnosticCategory.HEAT, 1, "Шаг 2", 14, 10,
                "Недостаточно тепла", "Поставьте ElectricHeater", List.of()
            )
        );

        Map<PlanDiagnostics.DiagnosticCategory, List<PlanDiagnostics.DiagnosticEntry>> grouped =
            PlanDiagnostics.groupByCategory(entries);

        assertEquals(2, grouped.size());
        assertEquals(2, grouped.get(PlanDiagnostics.DiagnosticCategory.POWER).size());
        assertEquals(1, grouped.get(PlanDiagnostics.DiagnosticCategory.HEAT).size());
    }

    @Test
    void removeStepWithDependentsRemapsRemainingIndices() {
        PlanStep s0 = new PlanStep(1, 1, "duct", 0, "Шаг 0");
        PlanStep s1 = new PlanStep(2, 1, "duct", 0, "Шаг 1");
        PlanStep s2 = new PlanStep(3, 1, "duct", 0, "Шаг 2");
        PlanStep s3 = new PlanStep(5, 5, "turbine-condenser", 0, "Шаг 3");
        PlanStep s4 = new PlanStep(7, 5, "beam-node", 0, "Шаг 4");

        List<PlanDependency> deps = List.of(
            new PlanDependency(0, 1, DependencyType.RESOURCE, "0 -> 1"),
            new PlanDependency(1, 2, DependencyType.RESOURCE, "1 -> 2"),
            new PlanDependency(3, 4, DependencyType.POWER, "3 -> 4")
        );

        AssistantPlan plan = new AssistantPlan(
            "Тест удаления",
            List.of(s0, s1, s2, s3, s4),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            deps
        );

        AssistantPlan updated = PlanDiagnostics.removeStepWithDependents(plan, 0);

        assertEquals(2, updated.steps().size());
        assertEquals("Шаг 3", updated.steps().get(0).purpose());
        assertEquals("Шаг 4", updated.steps().get(1).purpose());
        assertEquals(1, updated.dependencies().size());
        assertEquals(0, updated.dependencies().get(0).prerequisiteStep());
        assertEquals(1, updated.dependencies().get(0).dependentStep());
        assertFalse(updated.steps().isEmpty());
        assertTrue(updated.status() == PlanStatus.WAITING_FOR_CONFIRMATION);
    }
}
