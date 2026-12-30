package erekirassistant.planning;

import java.util.ArrayList;
import java.util.Collections;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfraIssue;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import mindustry.Vars;
import mindustry.game.Team;
import java.util.List;
import java.util.Objects;

/** Immutable proposal shown to the player before the bot starts building. */
public final class AssistantPlan {
    private final String title;
    private final List<PlanStep> steps;
    private final List<String> warnings;
    private final PlanStatus status;
    private final PlanCost cost;
    private final List<AssistantPlan> alternatives;
    private final List<PlanDependency> dependencies;
    private final boolean allowPartialInfrastructure;
    private final boolean allowPartialCost;
    private transient List<String> cachedValidationErrors;
    private transient long cachedValidationAtMs;
    private transient long cachedValidationGen = -1L;
    private transient int cachedValidationBuildings = -1;
    private transient ValidationStatus cachedInfraStatus = ValidationStatus.NOT_CHECKED;
    private transient List<String> cachedUncheckedSections = List.of();

    public AssistantPlan(
        String title,
        List<PlanStep> steps,
        List<String> warnings,
        PlanStatus status
    ) {
        this(title, steps, warnings, status, null, List.of(), List.of());
    }

    public AssistantPlan(
        String title,
        List<PlanStep> steps,
        List<String> warnings,
        PlanStatus status,
        PlanCost cost,
        List<AssistantPlan> alternatives
    ) {
        this(title, steps, warnings, status, cost, alternatives, List.of());
    }

    public AssistantPlan(
        String title,
        List<PlanStep> steps,
        List<String> warnings,
        PlanStatus status,
        PlanCost cost,
        List<AssistantPlan> alternatives,
        List<PlanDependency> dependencies
    ) {
        this(title, steps, warnings, status, cost, alternatives, dependencies, false);
    }

    public AssistantPlan(
        String title,
        List<PlanStep> steps,
        List<String> warnings,
        PlanStatus status,
        PlanCost cost,
        List<AssistantPlan> alternatives,
        List<PlanDependency> dependencies,
        boolean allowPartialInfrastructure
    ) {
        this(title, steps, warnings, status, cost, alternatives, dependencies, allowPartialInfrastructure, false);
    }

    public AssistantPlan(
        String title,
        List<PlanStep> steps,
        List<String> warnings,
        PlanStatus status,
        PlanCost cost,
        List<AssistantPlan> alternatives,
        List<PlanDependency> dependencies,
        boolean allowPartialInfrastructure,
        boolean allowPartialCost
    ) {
        this.title = Objects.requireNonNull(title);
        this.steps = steps == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(steps));
        this.warnings = warnings == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(warnings));
        this.status = Objects.requireNonNull(status);
        this.cost = cost;
        this.alternatives = alternatives == null
            ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(alternatives));
        this.dependencies = dependencies == null
            ? List.of()
            : Collections.unmodifiableList(new ArrayList<>(dependencies));
        this.allowPartialInfrastructure = allowPartialInfrastructure;
        this.allowPartialCost = allowPartialCost;
    }

    public boolean allowPartialInfrastructure() { return allowPartialInfrastructure; }
    public boolean allowPartialCost() { return allowPartialCost; }

    public String title() { return title; }
    public List<PlanStep> steps() { return steps; }
    public List<String> warnings() { return warnings; }
    public PlanStatus status() { return status; }
    public PlanCost cost() { return cost; }
    public List<AssistantPlan> alternatives() { return alternatives; }
    public List<PlanDependency> dependencies() { return dependencies; }
    public PlanDependencyGraph dependencyGraph() { return new PlanDependencyGraph(steps, dependencies); }

    public void invalidateValidationCache() {
        cachedValidationErrors = null;
        cachedValidationAtMs = 0L;
    }

    /** Returns actionable reasons why this plan cannot currently be executed. */
    public List<String> validationErrors() {
        Team team = (Vars.world != null && Vars.player != null) ? Vars.player.team() : null;
        int bCount = PerformanceCache.worldBuildingCount(team);
        long gen = PerformanceCache.worldGeneration();
        long now = System.currentTimeMillis();
        if (cachedValidationErrors != null
            && cachedValidationGen == gen
            && cachedValidationBuildings == bCount
            && (now - cachedValidationAtMs) <= 500L) {
            return cachedValidationErrors;
        }
        List<String> errors = new ArrayList<>();
        if (steps.isEmpty()) errors.add("План не содержит шагов строительства.");

        PlanGraphValidator.ValidationResult graphCheck = PlanGraphValidator.validate(dependencyGraph());
        for (String error : graphCheck.errors()) errors.add("Граф зависимостей: " + error);

        if (status != PlanStatus.WAITING_FOR_CONFIRMATION && status != PlanStatus.APPROVED) {
            errors.add("Недопустимый статус плана: " + status + ". Требуется подтверждение.");
        }

        for (int i = 0; i < steps.size(); i++) {
            PlanStep step = steps.get(i);
            if (step == null) {
                errors.add("Шаг " + (i + 1) + ": отсутствуют данные шага.");
            } else if (step.resolveBlock() == null) {
                errors.add("Шаг " + (i + 1) + " (" + step.blockName() + "): блок не найден.");
            }
        }

        InfrastructureValidator.FootprintResolver resolver = step -> {
            var block = step.resolveBlock();
            return block == null ? null
                : new InfrastructureValidator.Footprint(block.size, block.sizeOffset);
        };
        InfrastructureValidator.ValidationResult footprintCheck =
            InfrastructureValidator.validateFootprints(steps, resolver);
        for (String error : footprintCheck.errors()) errors.add("Геометрия: " + error);

        InfrastructureValidator.ValidationResult worldCheck =
            InfrastructureValidator.validateWorldPlacement(steps, resolver);
        for (String error : worldCheck.errors()) errors.add("Карта: " + error);

        List<String> unchecked = new ArrayList<>();
        ValidationStatus infraStatus = ValidationStatus.NOT_CHECKED;
        if (Vars.world != null && Vars.player != null && Vars.player.team() != null) {
            InfrastructureGraph infraGraph = PerformanceCache.getOrBuildGraph(Vars.player.team(), steps);
            InfraAssessment assessment = assessInfrastructure(infraGraph, allowPartialInfrastructure);
            infraStatus = assessment.status();
            unchecked.addAll(assessment.uncheckedSections());
            errors.addAll(assessment.errors());
        } else {
            unchecked.add("Мир или команда не загружены — граф инфраструктуры не проверен (NOT_CHECKED).");
        }
        cachedInfraStatus = infraStatus;
        cachedUncheckedSections = Collections.unmodifiableList(unchecked);

        if (cost != null && !cost.affordable() && !allowPartialCost) {
            errors.add("Недостаточно ресурсов ядра: " + cost.summaryText().replaceAll("\\[[^]]*]", ""));
        }
        List<String> unmodifiable = Collections.unmodifiableList(errors);
        cachedValidationErrors = unmodifiable;
        cachedValidationGen = gen;
        cachedValidationBuildings = bCount;
        cachedValidationAtMs = now;
        return unmodifiable;
    }

    public boolean canExecute() {
        return validationErrors().isEmpty() && cachedInfraStatus != ValidationStatus.NOT_CHECKED;
    }

    public ValidationStatus infrastructureStatus() {
        validationErrors();
        return cachedInfraStatus;
    }

    public List<String> uncheckedSections() {
        validationErrors();
        return cachedUncheckedSections;
    }

    public record InfraAssessment(
        ValidationStatus status,
        List<String> errors,
        List<String> uncheckedSections
    ) {}

    /** Evaluates an explicit {@link InfrastructureGraph} for both live plans and headless unit tests. */
    public static InfraAssessment assessInfrastructure(InfrastructureGraph infraGraph, boolean allowIntentionalOpenEnds) {
        List<String> errors = new ArrayList<>();
        List<String> unchecked = new ArrayList<>();
        InfrastructureGraphValidator.ValidationResult infraCheck =
            InfrastructureGraphValidator.validate(infraGraph, allowIntentionalOpenEnds);
        PowerHeatValidator.PowerHeatReport phReport = PowerHeatValidator.validateAll(infraGraph);

        if (infraCheck.status() == ValidationStatus.NOT_CHECKED) {
            unchecked.addAll(infraCheck.uncheckedSections());
            errors.add("Инфраструктура не проверена (NOT_CHECKED): "
                + (infraCheck.uncheckedSections().isEmpty() ? "граф отсутствует" : String.join("; ", infraCheck.uncheckedSections())));
        }
        for (String error : infraCheck.errorMessages()) {
            String msg = "Инфраструктура: " + error;
            if (!errors.contains(msg)) errors.add(msg);
        }

        if (phReport.status() == ValidationStatus.NOT_CHECKED) {
            unchecked.addAll(phReport.uncheckedSections());
            errors.add("Энергия/тепло не подтверждены (NOT_CHECKED): "
                + (phReport.uncheckedSections().isEmpty() ? "неизвестные блоки" : String.join("; ", phReport.uncheckedSections())));
        }
        for (InfraIssue issue : phReport.issues()) {
            if (issue.isError()) {
                errors.add("Сеть (" + issue.type().title + "): " + issue.message());
            }
        }

        ValidationStatus overall;
        if (infraCheck.status() == ValidationStatus.INVALID || phReport.status() == ValidationStatus.INVALID) {
            overall = ValidationStatus.INVALID;
        } else if (infraCheck.status() == ValidationStatus.NOT_CHECKED || phReport.status() == ValidationStatus.NOT_CHECKED) {
            overall = ValidationStatus.NOT_CHECKED;
        } else {
            overall = ValidationStatus.VALID;
        }
        return new InfraAssessment(overall, Collections.unmodifiableList(errors), Collections.unmodifiableList(unchecked));
    }
}
