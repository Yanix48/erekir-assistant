package erekirassistant.logistics;

import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraIssue;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphBuilder;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.world.Block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Automatically repairs isolated power or heat consumers in a plan using {@link PowerRouter}
 * and {@link HeatRouter}, validating tile geometry, avoiding duplicates, limiting retry attempts,
 * and reporting both fixed and unfixed issues.
 */
public final class PowerHeatAutoFixer {
    public static final int MAX_ATTEMPTS = 3;

    private PowerHeatAutoFixer() {}

    public record FixResult(
        boolean success,
        List<PlanStep> steps,
        PowerHeatValidator.PowerHeatReport report,
        List<InfraIssue> fixedIssues,
        List<InfraIssue> unfixedIssues,
        String failureReason
    ) {
        public FixResult(List<PlanStep> steps, PowerHeatValidator.PowerHeatReport report) {
            this(
                report != null && report.valid(),
                steps,
                report,
                List.of(),
                report == null ? List.of() : report.issues().stream().filter(InfraIssue::isError).toList(),
                (report != null && report.valid()) ? "" : "Не все проблемы энергосети или тепла удалось устранить."
            );
        }
    }

    /** Full transactional state snapshot for rollback on failed/partial auto-fix. */
    public record StateSnapshot(
        List<PlanStep> steps,
        Set<Long> occupied,
        Map<Long, Object> routerConfigs
    ) {}

    public static StateSnapshot captureSnapshot(List<PlanStep> initialSteps, Set<Long> occupied) {
        List<PlanStep> stepsCopy = initialSteps != null ? List.copyOf(initialSteps) : List.of();
        Set<Long> occCopy = occupied != null ? Set.copyOf(occupied) : Set.of();
        Map<Long, Object> configs = new HashMap<>();
        for (PlanStep s : stepsCopy) {
            if (s != null && s.config() != null) {
                configs.put(pack(s.x(), s.y()), s.config());
            }
        }
        return new StateSnapshot(stepsCopy, occCopy, Collections.unmodifiableMap(configs));
    }

    public static FixResult fixAndRevalidate(List<PlanStep> initialSteps, Team team, Set<Long> occupied) {
        StateSnapshot snapshot = captureSnapshot(initialSteps, occupied);
        List<PlanStep> steps = new ArrayList<>(snapshot.steps());
        Set<Long> occ = new HashSet<>(snapshot.occupied());
        Set<Long> existingStepCoords = new HashSet<>();
        for (PlanStep s : steps) {
            if (s != null) {
                markStepFootprint(s, existingStepCoords);
                markStepFootprint(s, occ);
            }
        }

        InfrastructureGraph g = InfrastructureGraphBuilder.fromWorldAndPlan(team, steps);
        PowerHeatValidator.PowerHeatReport initialReport = PowerHeatValidator.validateAll(g);
        List<InfraIssue> initialErrors = filterPowerHeatErrors(initialReport);

        if (initialErrors.isEmpty()) {
            return new FixResult(true, steps, initialReport, List.of(), List.of(), "");
        }
        if (Vars.world == null || team == null) {
            return new FixResult(
                false, snapshot.steps(), initialReport, List.of(), initialErrors,
                "Недостаточно данных карты или команды для автоисправления."
            );
        }

        PowerHeatValidator.PowerHeatReport currentReport = initialReport;
        Set<String> attemptedTargets = new HashSet<>();

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            List<InfraIssue> currentErrors = filterPowerHeatErrors(currentReport);
            if (currentErrors.isEmpty()) break;

            boolean addedAny = false;
            for (InfraIssue issue : currentErrors) {
                if (issue.stepIndex() < 0 || issue.stepIndex() >= steps.size()) continue;
                String targetKey = issue.type().name() + ":" + issue.stepIndex() + ":" + issue.x() + ":" + issue.y();
                if (!attemptedTargets.add(targetKey)) continue; // Avoid infinite retry loops on same node

                PlanStep target = steps.get(issue.stepIndex());
                Block b = target.resolveBlock();
                if (b == null) continue;

                List<PlanStep> candidateFix = List.of();
                Set<Long> routeOcc = new HashSet<>(occ);
                if (issue.type() == ConnectionType.POWER) {
                    candidateFix = PowerRouter.routePowerToRect(target.x(), target.y(), b.size, team, routeOcc, steps);
                } else if (issue.type() == ConnectionType.HEAT) {
                    float reqHeat = HeatRouter.requiredHeat(b);
                    if (reqHeat > 0f) {
                        candidateFix = HeatRouter.routeHeatToRect(target.x(), target.y(), b.size, reqHeat, team, routeOcc, steps);
                    }
                }

                for (PlanStep fixStep : candidateFix) {
                    if (isValidNonDuplicateStep(fixStep, team, occ, existingStepCoords)) {
                        steps.add(fixStep);
                        markStepFootprint(fixStep, existingStepCoords);
                        markStepFootprint(fixStep, occ);
                        addedAny = true;
                    }
                }
            }

            if (!addedAny) break;
            g = InfrastructureGraphBuilder.fromWorldAndPlan(team, steps);
            currentReport = PowerHeatValidator.validateAll(g);
        }

        List<InfraIssue> remainingErrors = filterPowerHeatErrors(currentReport);
        Set<String> remainingMessages = new LinkedHashSet<>();
        for (InfraIssue e : remainingErrors) remainingMessages.add(e.message());

        List<InfraIssue> fixed = new ArrayList<>();
        for (InfraIssue orig : initialErrors) {
            if (!remainingMessages.contains(orig.message())) {
                fixed.add(orig);
            }
        }

        boolean ok = remainingErrors.isEmpty() && currentReport.valid();
        String reason = ok ? "" : (remainingErrors.isEmpty()
            ? "В плане остались нерешённые ошибки валидации."
            : remainingErrors.get(0).message());

        if (ok) {
            if (occupied != null) {
                occupied.clear();
                occupied.addAll(occ);
            }
            return new FixResult(
                true,
                Collections.unmodifiableList(steps),
                currentReport,
                Collections.unmodifiableList(fixed),
                List.of(),
                ""
            );
        }

        // Rollback on partial failure or unresolved error: restore original occupied & steps
        if (occupied != null) {
            occupied.clear();
            occupied.addAll(snapshot.occupied());
        }
        return new FixResult(
            false,
            snapshot.steps(),
            initialReport,
            List.of(),
            Collections.unmodifiableList(remainingErrors),
            reason
        );
    }

    /**
     * Transactionally repairs an {@link AssistantPlan}; leaves {@code originalPlan} untouched on failure.
     */
    public static AssistantPlan fixPlan(AssistantPlan originalPlan, Team team, Set<Long> occupied) {
        if (originalPlan == null) return null;
        FixResult res = fixAndRevalidate(originalPlan.steps(), team, occupied);
        if (!res.success()) {
            return originalPlan;
        }
        PlanCost cost = (Vars.world != null && team != null)
            ? PlanCost.calculate(res.steps(), team)
            : originalPlan.cost();
        PlanStatus nextStatus = (cost == null || cost.affordable())
            ? PlanStatus.WAITING_FOR_CONFIRMATION
            : PlanStatus.BLOCKED;
        return new AssistantPlan(
            originalPlan.title(),
            res.steps(),
            originalPlan.warnings(),
            nextStatus,
            cost,
            originalPlan.alternatives(),
            originalPlan.dependencies()
        );
    }

    static boolean isValidNonDuplicateStep(
        PlanStep step, Team team, Set<Long> occupied, Set<Long> existingStepCoords
    ) {
        if (step == null) return false;
        Block b = Vars.content != null ? step.resolveBlock() : null;
        int size = b != null ? b.size : 1;
        int off = b != null ? b.sizeOffset : 0;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                long key = pack(step.x() + off + dx, step.y() + off + dy);
                if (existingStepCoords.contains(key)) return false;
                if (occupied.contains(key)) return false;
            }
        }
        if (Vars.world != null && team != null) {
            if (b == null) return false;
            return SafeBuild.canPlace(b, team, step.x(), step.y(), step.rotation(), occupied);
        }
        return true;
    }

    private static void markStepFootprint(PlanStep step, Set<Long> set) {
        Block b = Vars.content != null ? step.resolveBlock() : null;
        int size = b != null ? b.size : 1;
        int off = b != null ? b.sizeOffset : 0;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                set.add(pack(step.x() + off + dx, step.y() + off + dy));
            }
        }
    }

    private static List<InfraIssue> filterPowerHeatErrors(PowerHeatValidator.PowerHeatReport report) {
        if (report == null) return List.of();
        List<InfraIssue> errs = new ArrayList<>();
        for (InfraIssue i : report.issues()) {
            if (i.isError() && (i.type() == ConnectionType.POWER || i.type() == ConnectionType.HEAT)) {
                errs.add(i);
            }
        }
        return errs;
    }

    private static long pack(int x, int y) {
        return (((long) x) << 32) | (y & 0xffffffffL);
    }
}
