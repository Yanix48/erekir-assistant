package erekirassistant.planning;

import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import erekirassistant.mining.DrillGeometry;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Tile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recovery and dependency-cascade engine for partially executed or interrupted plans.
 * Verifies already-built blocks by team, coordinates, block type, rotation, and config;
 * filters obsolete steps, preserves dependencies, recalculates cost, and re-validates routes.
 */
public final class PlanRecoveryManager {
    @FunctionalInterface
    public interface StepCompletionChecker {
        boolean isBuilt(PlanStep step);
    }

    @FunctionalInterface
    public interface StepNecessityChecker {
        boolean isStillNeeded(PlanStep step);
    }

    public record RecoveryResult(
        AssistantPlan resumedPlan,
        int totalSteps,
        int alreadyBuiltCount,
        int remainingCount,
        int skippedObsoleteCount,
        int confirmedPrerequisitesCount,
        int deduplicatedCount
    ) {
        public RecoveryResult(AssistantPlan resumedPlan, int totalSteps, int alreadyBuiltCount, int remainingCount) {
            this(resumedPlan, totalSteps, alreadyBuiltCount, remainingCount, 0, 0, 0);
        }

        public RecoveryResult(
            AssistantPlan resumedPlan, int totalSteps, int alreadyBuiltCount, int remainingCount, int skippedObsoleteCount
        ) {
            this(resumedPlan, totalSteps, alreadyBuiltCount, remainingCount, skippedObsoleteCount, 0, 0);
        }

        public boolean hasRemainingWork() {
            return resumedPlan != null && !resumedPlan.steps().isEmpty();
        }
    }

    private PlanRecoveryManager() {}

    /**
     * Checks whether a step is already built in the live Mindustry world matching team,
     * coordinates, block type, rotation (if rotatable), and configuration (if configured).
     */
    public static boolean isStepBuiltInWorld(PlanStep step, Team team) {
        if (step == null || team == null || Vars.world == null) return false;
        Tile tile = Vars.world.tile(step.x(), step.y());
        if (tile == null || tile.build == null) return false;
        Building b = tile.build;
        if (b.dead || b.team != team || b.block == null) return false;
        if (!b.block.name.equals(step.blockName())) return false;
        if (b.tileX() != step.x() || b.tileY() != step.y()) return false;
        if (b.block.rotate && ((b.rotation & 3) != (step.rotation() & 3))) return false;
        if (b.block.configurable && step.config() != null && !step.configMatches(b.config())) return false;
        // Verify full multi-tile footprint match
        int size = Math.max(1, b.block.size);
        if (size > 1) {
            int off = DrillGeometry.offset(size);
            for (int dx = 0; dx < size; dx++) {
                for (int dy = 0; dy < size; dy++) {
                    Tile ft = Vars.world.tile(step.x() + off + dx, step.y() + off + dy);
                    if (ft == null || ft.build != b) return false;
                }
            }
        }
        return true;
    }

    /**
     * Checks whether the world tile at {@code step} is occupied by a mismatched block,
     * wrong rotation, or modified configuration after the plan was created.
     */
    public static boolean hasWorldBlockConflict(PlanStep step, Team team) {
        if (step == null || team == null || Vars.world == null) return false;
        Tile tile = Vars.world.tile(step.x(), step.y());
        if (tile == null || tile.build == null || tile.build.dead) return false;
        return !isStepBuiltInWorld(step, team);
    }

    public static RecoveryResult buildRecoveryPlan(AssistantPlan original, StepCompletionChecker checker) {
        return buildRecoveryPlan(original, checker, null, null);
    }

    /**
     * Builds a clean recovery plan containing only steps from {@code original} that are not yet built
     * and still needed, preserving mandatory dependencies, recalculating cost for remaining steps,
     * and re-validating graph & route integrity.
     */
    public static RecoveryResult buildRecoveryPlan(
        AssistantPlan original,
        StepCompletionChecker checker,
        StepNecessityChecker necessityChecker,
        Team team
    ) {
        if (original == null || original.steps().isEmpty() || checker == null) {
            return new RecoveryResult(null, 0, 0, 0, 0);
        }

        List<PlanStep> origSteps = original.steps();
        List<PlanStep> missing = new ArrayList<>();
        Map<Integer, Integer> oldToNewIndex = new HashMap<>();
        Set<Integer> builtIndices = new HashSet<>();
        Set<String> seenRemainingKeys = new HashSet<>();
        int built = 0;
        int obsolete = 0;
        int deduplicated = 0;

        for (int i = 0; i < origSteps.size(); i++) {
            PlanStep step = origSteps.get(i);
            if (step == null) continue;
            if (checker.isBuilt(step)) {
                built++;
                builtIndices.add(i);
            } else if (necessityChecker != null && !necessityChecker.isStillNeeded(step)) {
                obsolete++;
            } else {
                String routeKey = step.x() + ":" + step.y() + ":" + step.blockName();
                if (!seenRemainingKeys.add(routeKey)) {
                    deduplicated++;
                    continue;
                }
                oldToNewIndex.put(i, missing.size());
                missing.add(step);
            }
        }

        if (missing.isEmpty()) {
            return new RecoveryResult(null, origSteps.size(), built, 0, obsolete, built, deduplicated);
        }

        int confirmedPrereqs = 0;
        boolean brokenPrerequisite = false;
        List<String> warnings = new ArrayList<>(original.warnings());
        List<PlanDependency> remappedDeps = new ArrayList<>();
        for (PlanDependency dep : original.dependencies()) {
            Integer newPre = oldToNewIndex.get(dep.prerequisiteStep());
            Integer newDep = oldToNewIndex.get(dep.dependentStep());
            if (newPre != null && newDep != null && !newPre.equals(newDep)) {
                remappedDeps.add(new PlanDependency(newPre, newDep, dep.type(), dep.description()));
            } else if (newDep != null && builtIndices.contains(dep.prerequisiteStep())) {
                confirmedPrereqs++;
            } else if (newDep != null && newPre == null) {
                brokenPrerequisite = true;
                warnings.add("Зависимость шага " + (newDep + 1) + " не подтверждена после восстановления: " + dep.description());
            }
        }

        PlanGraphValidator.ValidationResult depCheck = PlanGraphValidator.validate(
            new PlanDependencyGraph(missing, remappedDeps)
        );
        if (!depCheck.valid()) {
            warnings.addAll(depCheck.errors());
        }

        boolean infraValid = true;
        PlanCost remainingCost = original.cost();
        if (Vars.world != null && team != null) {
            for (PlanStep m : missing) {
                if (hasWorldBlockConflict(m, team)) {
                    warnings.add("Блок на (" + m.x() + ", " + m.y() + ") изменился после создания плана: ожидался «"
                        + m.blockName() + "».");
                    PerformanceCache.invalidateInfrastructure();
                }
            }
            remainingCost = PlanCost.calculate(missing, team);
            InfrastructureGraph graph = PerformanceCache.getOrBuildGraph(team, missing);
            InfrastructureGraphValidator.ValidationResult infraRes = InfrastructureGraphValidator.validate(graph, original.allowPartialInfrastructure());
            if (infraRes.status() != ValidationStatus.VALID) {
                infraValid = false;
                warnings.addAll(infraRes.errorMessages());
            }
            PowerHeatValidator.PowerHeatReport phRes = PowerHeatValidator.validateAll(graph);
            if (phRes.status() != ValidationStatus.VALID) {
                infraValid = false;
                for (var issue : phRes.issues()) {
                    if (issue.isError()) warnings.add(issue.message());
                }
            }
        }

        boolean affordable = original.allowPartialCost() || remainingCost == null || remainingCost.affordable();
        PlanStatus status = (!depCheck.valid() || !affordable || brokenPrerequisite || !infraValid)
            ? PlanStatus.BLOCKED
            : PlanStatus.WAITING_FOR_CONFIRMATION;

        AssistantPlan resumed = new AssistantPlan(
            "Восстановление: " + original.title(),
            missing,
            warnings,
            status,
            remainingCost,
            List.of(),
            remappedDeps,
            original.allowPartialInfrastructure(),
            original.allowPartialCost()
        );
        return new RecoveryResult(resumed, origSteps.size(), built, missing.size(), obsolete, confirmedPrereqs, deduplicated);
    }

    /**
     * Computes all downstream step indices that transitively depend on {@code failedStepIndex}
     * so dependent steps are not built into a broken prerequisite.
     */
    public static Set<Integer> findDependentSteps(PlanDependencyGraph graph, int failedStepIndex) {
        Set<Integer> affected = new HashSet<>();
        if (graph == null || failedStepIndex < 0) return affected;

        boolean changed = true;
        Set<Integer> frontier = new HashSet<>();
        frontier.add(failedStepIndex);

        while (changed) {
            changed = false;
            for (PlanDependency dep : graph.dependencies()) {
                if (frontier.contains(dep.prerequisiteStep()) && affected.add(dep.dependentStep())) {
                    frontier.add(dep.dependentStep());
                    changed = true;
                }
            }
        }
        return affected;
    }
}
