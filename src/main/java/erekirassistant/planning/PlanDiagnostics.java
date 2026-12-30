package erekirassistant.planning;

import erekirassistant.graph.InfraIssue;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import mindustry.Vars;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified diagnostics engine for {@link AssistantPlan}.
 * Collects, categorizes, and enriches validation errors with coordinates, dependent steps,
 * actionable fix suggestions, and selective step cancellation.
 */
public final class PlanDiagnostics {
    public enum DiagnosticCategory {
        ITEM("Предметы"),
        LIQUID("Жидкости"),
        POWER("Энергия"),
        HEAT("Тепло"),
        GEOMETRY("Геометрия"),
        TERRAIN("Карта и поверхность"),
        COST("Ресурсы ядра"),
        GRAPH("Зависимости"),
        UNCHECKED("Непроверенные участки");

        public final String title;

        DiagnosticCategory(String title) {
            this.title = title;
        }
    }

    public record DiagnosticEntry(
        DiagnosticCategory category,
        int stepIndex,
        String stepTitle,
        int x,
        int y,
        String reason,
        String suggestedFix,
        List<Integer> dependentSteps
    ) {
        public boolean hasLocation() {
            return x >= 0 && y >= 0;
        }
    }

    private PlanDiagnostics() {}

    public static List<DiagnosticEntry> analyze(AssistantPlan plan) {
        List<DiagnosticEntry> entries = new ArrayList<>();
        if (plan == null) return entries;

        List<PlanStep> steps = plan.steps();
        PlanDependencyGraph depGraph = plan.dependencyGraph();

        if (steps.isEmpty()) {
            entries.add(new DiagnosticEntry(
                DiagnosticCategory.GRAPH, -1, "План", -1, -1,
                "План не содержит шагов строительства.",
                "Попробуйте выбрать другой участок или режим.",
                List.of()
            ));
            return entries;
        }

        PlanGraphValidator.ValidationResult graphCheck = PlanGraphValidator.validate(depGraph);
        for (String err : graphCheck.errors()) {
            entries.add(new DiagnosticEntry(
                DiagnosticCategory.GRAPH, -1, "Граф", -1, -1, err,
                "Перестройте план или сбросьте проблемный узел.", List.of()
            ));
        }

        if (Vars.world != null) {
            InfrastructureValidator.FootprintResolver resolver = step -> {
                var block = step.resolveBlock();
                return block == null ? null : new InfrastructureValidator.Footprint(block.size, block.sizeOffset);
            };
            for (String err : InfrastructureValidator.validateFootprints(steps, resolver).errors()) {
                List<Integer> idxs = extractStepIndices(err);
                if (idxs.isEmpty()) idxs = List.of(-1);
                for (int idx : idxs) {
                    PlanStep st = getStep(steps, idx);
                    entries.add(new DiagnosticEntry(
                        DiagnosticCategory.GEOMETRY, idx, stepTitle(st, idx),
                        st != null ? st.x() : -1, st != null ? st.y() : -1,
                        err, "Удалите пересекающийся шаг или укажите другую точку на карте.",
                        dependentsList(depGraph, idx)
                    ));
                }
            }
            for (String err : InfrastructureValidator.validateWorldPlacement(steps, resolver).errors()) {
                int idx = extractLeadingStepIndex(err);
                PlanStep st = getStep(steps, idx);
                entries.add(new DiagnosticEntry(
                    DiagnosticCategory.TERRAIN, idx, stepTitle(st, idx),
                    st != null ? st.x() : -1, st != null ? st.y() : -1,
                    err, "Проверьте поверхность/препятствия или уберите этот шаг.",
                    dependentsList(depGraph, idx)
                ));
            }
        }

        if (Vars.world != null && Vars.player != null && Vars.player.team() != null) {
            InfrastructureGraph infraGraph = PerformanceCache.getOrBuildGraph(Vars.player.team(), steps);
            InfrastructureGraphValidator.ValidationResult infraRes = InfrastructureGraphValidator.validate(infraGraph, plan.allowPartialInfrastructure());
            if (infraRes.status() == ValidationStatus.NOT_CHECKED) {
                for (String sec : infraRes.uncheckedSections()) {
                    entries.add(new DiagnosticEntry(
                        DiagnosticCategory.UNCHECKED, -1, "Инфраструктура", -1, -1,
                        "NOT_CHECKED: " + sec,
                        "Убедитесь, что граф построен полностью перед автостроительством.",
                        List.of()
                    ));
                }
            }
            for (InfraIssue issue : infraRes.issues()) {
                if (!issue.isError()) continue;
                entries.add(fromInfraIssue(issue, steps, depGraph));
            }
            PowerHeatValidator.PowerHeatReport phReport = PowerHeatValidator.validateAll(infraGraph);
            if (phReport.status() == ValidationStatus.NOT_CHECKED) {
                for (String sec : phReport.uncheckedSections()) {
                    entries.add(new DiagnosticEntry(
                        DiagnosticCategory.UNCHECKED, -1, "Энергия/тепло", -1, -1,
                        "NOT_CHECKED: " + sec,
                        "Проверьте неизвестные блоки или топливо генераторов вручную.",
                        List.of()
                    ));
                }
            }
            for (InfraIssue issue : phReport.issues()) {
                if (!issue.isError()) continue;
                entries.add(fromInfraIssue(issue, steps, depGraph));
            }
        }

        if (plan.cost() != null && !plan.cost().affordable() && !plan.allowPartialCost()) {
            entries.add(new DiagnosticEntry(
                DiagnosticCategory.COST, -1, "Ресурсы ядра", -1, -1,
                "Недостаточно ресурсов ядра: " + plan.cost().summaryText().replaceAll("\\[[^]]*]", ""),
                "Накопите недостающие ресурсы или запустите добычу.",
                List.of()
            ));
        }

        return entries;
    }

    public static Map<DiagnosticCategory, List<DiagnosticEntry>> groupByCategory(List<DiagnosticEntry> entries) {
        Map<DiagnosticCategory, List<DiagnosticEntry>> grouped = new LinkedHashMap<>();
        if (entries == null) return grouped;
        for (DiagnosticEntry e : entries) {
            grouped.computeIfAbsent(e.category(), k -> new ArrayList<>()).add(e);
        }
        return grouped;
    }

    /**
     * Cancels a specific problematic step together with all steps that transitively depend on it,
     * returning an updated {@link AssistantPlan} with remapped dependency indices.
     */
    public static AssistantPlan removeStepWithDependents(AssistantPlan plan, int stepIndex) {
        if (plan == null || stepIndex < 0 || stepIndex >= plan.steps().size()) return plan;
        Set<Integer> toRemove = new HashSet<>();
        toRemove.add(stepIndex);
        toRemove.addAll(PlanRecoveryManager.findDependentSteps(plan.dependencyGraph(), stepIndex));

        List<PlanStep> oldSteps = plan.steps();
        List<PlanStep> keptSteps = new ArrayList<>();
        Map<Integer, Integer> oldToNew = new HashMap<>();
        for (int i = 0; i < oldSteps.size(); i++) {
            if (toRemove.contains(i)) continue;
            oldToNew.put(i, keptSteps.size());
            keptSteps.add(oldSteps.get(i));
        }

        List<PlanDependency> newDeps = new ArrayList<>();
        for (PlanDependency dep : plan.dependencies()) {
            Integer np = oldToNew.get(dep.prerequisiteStep());
            Integer nd = oldToNew.get(dep.dependentStep());
            if (np != null && nd != null && !np.equals(nd)) {
                newDeps.add(new PlanDependency(np, nd, dep.type(), dep.description()));
            }
        }

        PlanCost newCost = plan.cost();
        if (Vars.player != null && Vars.player.team() != null) {
            newCost = PlanCost.calculate(keptSteps, Vars.player.team());
        }
        return new AssistantPlan(
            plan.title(),
            keptSteps,
            List.of(),
            keptSteps.isEmpty() ? PlanStatus.BLOCKED : PlanStatus.WAITING_FOR_CONFIRMATION,
            newCost,
            plan.alternatives(),
            newDeps,
            plan.allowPartialInfrastructure(),
            plan.allowPartialCost()
        );
    }

    private static DiagnosticEntry fromInfraIssue(
        InfraIssue issue, List<PlanStep> steps, PlanDependencyGraph depGraph
    ) {
        DiagnosticCategory cat = switch (issue.type()) {
            case ITEM -> DiagnosticCategory.ITEM;
            case LIQUID -> DiagnosticCategory.LIQUID;
            case POWER -> DiagnosticCategory.POWER;
            case HEAT -> DiagnosticCategory.HEAT;
        };
        PlanStep st = getStep(steps, issue.stepIndex());
        String fix = switch (issue.type()) {
            case POWER -> "Нажмите «Автоисправление сетей» или подключите BeamNode к генератору.";
            case HEAT -> "Нажмите «Автоисправление сетей» или подведите нагреватель/HeatRedirector.";
            case LIQUID -> "Проверьте направление труб, дальность моста (<=4) и подключение насоса.";
            case ITEM -> "Проверьте направление конвейеров, мостов и конечный потребитель.";
        };
        return new DiagnosticEntry(
            cat, issue.stepIndex(), stepTitle(st, issue.stepIndex()),
            issue.x(), issue.y(), issue.message(), fix,
            dependentsList(depGraph, issue.stepIndex())
        );
    }

    private static List<Integer> dependentsList(PlanDependencyGraph graph, int stepIndex) {
        if (stepIndex < 0) return List.of();
        List<Integer> list = new ArrayList<>(PlanRecoveryManager.findDependentSteps(graph, stepIndex));
        Collections.sort(list);
        return list;
    }

    private static PlanStep getStep(List<PlanStep> steps, int idx) {
        return (idx >= 0 && idx < steps.size()) ? steps.get(idx) : null;
    }

    private static String stepTitle(PlanStep step, int idx) {
        if (step != null && step.purpose() != null && !step.purpose().isEmpty()) return step.purpose();
        return idx >= 0 ? ("Шаг " + (idx + 1)) : "План";
    }

    private static int extractLeadingStepIndex(String err) {
        List<Integer> idxs = extractStepIndices(err);
        return idxs.isEmpty() ? -1 : idxs.get(0);
    }

    private static List<Integer> extractStepIndices(String err) {
        List<Integer> out = new ArrayList<>();
        if (err == null) return out;
        String[] parts = err.split("\\s+");
        for (int i = 0; i + 1 < parts.length; i++) {
            if ("step".equalsIgnoreCase(parts[i])) {
                try {
                    out.add(Integer.parseInt(parts[i + 1].replaceAll("[^0-9]", "")));
                } catch (NumberFormatException ignored) {}
            } else if ("steps".equalsIgnoreCase(parts[i])) {
                try {
                    out.add(Integer.parseInt(parts[i + 1].replaceAll("[^0-9]", "")));
                } catch (NumberFormatException ignored) {}
                if (i + 3 < parts.length && "and".equalsIgnoreCase(parts[i + 2])) {
                    try {
                        out.add(Integer.parseInt(parts[i + 3].replaceAll("[^0-9]", "")));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return out;
    }
}
