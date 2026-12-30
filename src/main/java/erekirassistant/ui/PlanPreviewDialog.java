package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import arc.Core;
import arc.scene.ui.layout.Table;
import erekirassistant.logistics.PowerHeatAutoFixer;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PerformanceCache;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanDiagnostics;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.recon.ReconPlanFactory;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Displays a plan with scrollable steps, cost breakdown, grouped diagnostics, map preview, and confirmation. */
public final class PlanPreviewDialog extends BaseDialog {
    private AssistantPlan plan;
    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;
    private final Runnable onConfirm;
    private PowerHeatAutoFixer.FixResult lastFixResult;
    private boolean keepPreviewOnHide;

    public PlanPreviewDialog(AssistantPlan plan, PlanExecutor executor, PlanPreviewRenderer renderer) {
        this(plan, executor, renderer, null);
    }

    public PlanPreviewDialog(
        AssistantPlan plan,
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        Runnable onConfirm
    ) {
        super(Loc.tr("Plan: ", "План: ") + plan.title());
        this.plan = plan;
        this.executor = executor;
        this.renderer = renderer;
        this.onConfirm = onConfirm;

        renderer.setPreviewPlan(plan, onConfirm);
        addCloseButton();
        closeOnBack();
        hidden(() -> {
            if (!keepPreviewOnHide) {
                renderer.clearPreview();
            }
        });
        buildBody();
    }

    private void buildBody() {
        cont.clear();
        cont.defaults().growX().pad(5f);

        if (plan.steps().isEmpty()) {
            cont.add(Loc.tr("No executable steps available.", "Нет доступных шагов для выполнения.")).left().wrap().row();
        } else {
            cont.add(Loc.tr("Build steps (", "Этапы строительства (") + plan.steps().size() + "):").left().row();
            cont.pane(stepsTable -> {
                stepsTable.defaults().growX().left().pad(2f);
                for (int i = 0; i < plan.steps().size(); i++) {
                    final int stepIdx = i;
                    PlanStep step = plan.steps().get(i);
                    stepsTable.table(sRow -> {
                        sRow.add((stepIdx + 1) + ". " + step.purpose()).left().wrap().growX();
                        sRow.button(Loc.tr("[scarlet]Remove[white]", "[scarlet]Убрать[white]"), Styles.defaultt, () -> {
                            AssistantPlan trimmed = PlanDiagnostics.removeStepWithDependents(plan, stepIdx);
                            if (Vars.player != null && Vars.player.team() != null) {
                                PlanCost newCost = PlanCost.calculate(trimmed.steps(), Vars.player.team());
                                boolean hasDiagErrors = !PlanDiagnostics.analyze(trimmed).isEmpty();
                                boolean costOk = plan.allowPartialCost() || newCost.affordable();
                                PlanStatus newStatus = (trimmed.steps().isEmpty() || !costOk || hasDiagErrors)
                                    ? PlanStatus.BLOCKED
                                    : PlanStatus.WAITING_FOR_CONFIRMATION;
                                trimmed = new AssistantPlan(
                                    trimmed.title(), trimmed.steps(), trimmed.warnings(), newStatus,
                                    newCost, trimmed.alternatives(), trimmed.dependencies(),
                                    plan.allowPartialInfrastructure(), plan.allowPartialCost()
                                );
                            }
                            plan = trimmed;
                            renderer.setPreviewPlan(plan, onConfirm);
                            buildBody();
                        }).width(74f).height(28f).padLeft(4f);
                    }).growX().row();
                }
            }).maxHeight(220f).growX().row();
        }

        if (plan.cost() != null) {
            cont.row();
            cont.add(Loc.tr("Core resources: ", "Ресурсы ядра: ") + plan.cost().summaryText()).left().wrap().row();
        }

        List<PlanDiagnostics.DiagnosticEntry> diagnostics = PlanDiagnostics.analyze(plan);
        Map<PlanDiagnostics.DiagnosticCategory, List<PlanDiagnostics.DiagnosticEntry>> grouped =
            PlanDiagnostics.groupByCategory(diagnostics);

        List<String> uncheckedSections = plan.uncheckedSections();
        if (!uncheckedSections.isEmpty()) {
            cont.row();
            cont.add(Loc.tr("[orange]Unchecked sections (NOT_CHECKED):[white]", "[orange]Непроверенные участки (NOT_CHECKED):[white]")).left().wrap().row();
            for (String sec : uncheckedSections) {
                cont.add("[orange]•[white] " + sec).left().wrap().row();
            }
        }

        if (!diagnostics.isEmpty()) {
            cont.row();
            cont.add(Loc.tr("[scarlet]Plan diagnostics (" + diagnostics.size() + " issues):[white]", "[scarlet]Диагностика плана (" + diagnostics.size() + " проблем):[white]")).left().wrap().row();
            cont.pane(errorTable -> {
                errorTable.defaults().growX().left().pad(2f);
                for (Map.Entry<PlanDiagnostics.DiagnosticCategory, List<PlanDiagnostics.DiagnosticEntry>> entry : grouped.entrySet()) {
                    errorTable.add("[accent]" + entry.getKey().title + " (" + entry.getValue().size() + "):[white]")
                        .left().padTop(4f).row();
                    for (PlanDiagnostics.DiagnosticEntry d : entry.getValue()) {
                        errorTable.table(row -> {
                            row.defaults().left().pad(2f);
                            row.table(info -> {
                                info.defaults().growX().left();
                                info.add("[scarlet]•[white] " + d.reason()).left().wrap().row();
                                if (d.hasLocation() || !d.dependentSteps().isEmpty()) {
                                    StringBuilder meta = new StringBuilder("[gray]");
                                    if (d.hasLocation()) {
                                        meta.append(Loc.tr("Tile (", "Клетка (")).append(d.x()).append(", ").append(d.y()).append(")");
                                    }
                                    if (!d.dependentSteps().isEmpty()) {
                                        if (d.hasLocation()) meta.append(" · ");
                                        meta.append(Loc.tr("Dependent steps: ", "Зависимых шагов: ")).append(d.dependentSteps().size());
                                    }
                                    meta.append("[white]");
                                    info.add(meta.toString()).left().wrap().row();
                                }
                                info.add(Loc.tr("[lightgray]Fix: ", "[lightgray]Исправление: ") + d.suggestedFix() + "[white]").left().wrap().row();
                            }).growX().left();

                            row.table(btns -> {
                                btns.defaults().pad(2f).height(34f);
                                if (d.hasLocation()) {
                                    btns.button(Loc.tr("Find", "Найти"), Styles.defaultt, () -> {
                                        if (Core.camera != null) {
                                            Core.camera.position.set(d.x() * Vars.tilesize, d.y() * Vars.tilesize);
                                        }
                                        keepPreviewOnHide = true;
                                        renderer.setPreviewPlan(plan, onConfirm);
                                        hide();
                                        if (Vars.ui != null) {
                                            BotToast.show(Loc.tr("Camera focused on (", "Камера наведена на (") + d.x() + ", " + d.y() + ").", 3f);
                                        }
                                    }).width(80f);
                                }
                                if (d.stepIndex() >= 0) {
                                    btns.button(Loc.tr("Remove step", "Убрать шаг"), Styles.defaultt, () -> {
                                        AssistantPlan trimmed = PlanDiagnostics.removeStepWithDependents(plan, d.stepIndex());
                                        if (Vars.player != null && Vars.player.team() != null) {
                                            PlanCost newCost = PlanCost.calculate(trimmed.steps(), Vars.player.team());
                                            boolean hasDiagErrors = !PlanDiagnostics.analyze(trimmed).isEmpty();
                                            boolean costOk = plan.allowPartialCost() || newCost.affordable();
                                            PlanStatus newStatus = (trimmed.steps().isEmpty() || !costOk || hasDiagErrors)
                                                ? PlanStatus.BLOCKED
                                                : PlanStatus.WAITING_FOR_CONFIRMATION;
                                            trimmed = new AssistantPlan(
                                                trimmed.title(), trimmed.steps(), trimmed.warnings(), newStatus,
                                                newCost, trimmed.alternatives(), trimmed.dependencies(),
                                                plan.allowPartialInfrastructure(), plan.allowPartialCost()
                                            );
                                        }
                                        plan = trimmed;
                                        renderer.setPreviewPlan(plan, onConfirm);
                                        buildBody();
                                    }).width(105f);
                                }
                            }).right().top();
                        }).growX().row();
                    }
                }
            }).maxHeight(210f).growX().row();

            cont.row();
            Table diagActions = new Table();
            diagActions.defaults().pad(3f).height(38f);
            boolean hasPowerOrHeat = grouped.containsKey(PlanDiagnostics.DiagnosticCategory.POWER)
                || grouped.containsKey(PlanDiagnostics.DiagnosticCategory.HEAT);
            if (hasPowerOrHeat && Vars.player != null && Vars.player.team() != null) {
                diagActions.button(Loc.tr("Auto-fix networks", "Автоисправление сетей"), Styles.defaultt, () -> {
                    PowerHeatAutoFixer.FixResult fix = PowerHeatAutoFixer.fixAndRevalidate(
                        plan.steps(), Vars.player.team(), new HashSet<>()
                    );
                    lastFixResult = fix;
                    PlanCost newCost = PlanCost.calculate(fix.steps(), Vars.player.team());
                    java.util.List<erekirassistant.planning.PlanDependency> preservedDeps = new java.util.ArrayList<>();
                    if (fix.steps().size() == plan.steps().size()) {
                        for (erekirassistant.planning.PlanDependency dep : plan.dependencies()) {
                            if (dep.prerequisiteStep() >= 0 && dep.prerequisiteStep() < fix.steps().size()
                                && dep.dependentStep() >= 0 && dep.dependentStep() < fix.steps().size()) {
                                preservedDeps.add(dep);
                            }
                        }
                    }
                    AssistantPlan candidate = new AssistantPlan(
                        plan.title(), fix.steps(), plan.warnings(), PlanStatus.WAITING_FOR_CONFIRMATION,
                        newCost, plan.alternatives(), preservedDeps,
                        plan.allowPartialInfrastructure(), plan.allowPartialCost()
                    );
                    boolean hasDiagErrors = !PlanDiagnostics.analyze(candidate).isEmpty();
                    boolean costOk = plan.allowPartialCost() || newCost.affordable();
                    PlanStatus newStatus = (fix.success() && costOk && !hasDiagErrors)
                        ? PlanStatus.WAITING_FOR_CONFIRMATION
                        : PlanStatus.BLOCKED;
                    plan = new AssistantPlan(
                        plan.title(), fix.steps(), plan.warnings(), newStatus,
                        newCost, plan.alternatives(), preservedDeps,
                        plan.allowPartialInfrastructure(), plan.allowPartialCost()
                    );
                    renderer.setPreviewPlan(plan, onConfirm);
                    buildBody();
                }).width(200f);
            }
            diagActions.button(Loc.tr("Re-check", "Перепроверить"), Styles.defaultt, () -> {
                PerformanceCache.invalidateAll();
                plan.invalidateValidationCache();
                lastFixResult = null;
                renderer.setPreviewPlan(plan, onConfirm);
                buildBody();
            }).width(150f);
            cont.add(diagActions).left().row();
        } else {
            cont.row();
            cont.add(Loc.tr("[accent]Plan checks passed.[white]", "[accent]Проверки плана пройдены.[white]")).left().wrap().row();
        }

        if (lastFixResult != null) {
            cont.row();
            String fixHeader = lastFixResult.success()
                ? Loc.tr("[lime]Network auto-fix done:[white] issues fixed — ", "[lime]Автоисправление сетей выполнено:[white] устранено проблем — ") + lastFixResult.fixedIssues().size()
                : Loc.tr("[scarlet]Partial auto-fix:[white] ", "[scarlet]Автоисправление частично:[white] ") + lastFixResult.failureReason();
            cont.add(fixHeader).left().wrap().row();
            if (!lastFixResult.unfixedIssues().isEmpty()) {
                for (var unfixed : lastFixResult.unfixedIssues()) {
                    cont.add(Loc.tr("[scarlet]• Unfixed:[white] ", "[scarlet]• Не устранено:[white] ") + unfixed.message()).left().wrap().row();
                }
            }
        }

        if (!plan.warnings().isEmpty()) {
            cont.row();
            for (String warning : plan.warnings()) {
                cont.add(Loc.tr("[accent]Note:[white] ", "[accent]Важно:[white] ") + warning).left().wrap().row();
            }
        }

        if (!plan.alternatives().isEmpty()) {
            cont.row();
            cont.add(Loc.tr("Available options:", "Доступные варианты:")).left().row();
            for (AssistantPlan alt : plan.alternatives()) {
                cont.button(alt.title(), Styles.defaultt, () -> {
                    keepPreviewOnHide = true;
                    hide();
                    new PlanPreviewDialog(alt, executor, renderer, onConfirm).show();
                }).height(40f).growX().row();
            }
        }

        cont.row();
        Table actions = new Table();
        actions.defaults().pad(4f).width(155f).height(44f);

        actions.button(Loc.tr("Show on map", "На карте"), Styles.defaultt, () -> {
            keepPreviewOnHide = true;
            renderer.setPreviewPlan(plan, onConfirm);
            hide();
            if (Vars.ui != null) {
                BotToast.show(Loc.tr("Map preview: click Confirm or Plan on the right under Assistant.", "Превью на карте: нажмите «Подтвердить» или «К плану» справа под «Помощник»."), 4f);
            }
        }).disabled(plan.steps().isEmpty());

        if (plan.status() == PlanStatus.BLOCKED && FogHelper.isFogEnabled()) {
            actions.button(Loc.tr("Radar recon", "Разведка радаром"), Styles.defaultt, () -> {
                keepPreviewOnHide = false;
                hide();
                new PlanPreviewDialog(ReconPlanFactory.create(), executor, renderer).show();
            });
        }

        actions.button(Loc.tr("Confirm", "Подтвердить"), Styles.defaultt, () -> {
            if (!plan.canExecute()) return;
            keepPreviewOnHide = false;
            renderer.consumePreviewConfirm();
            hide();
            if (onConfirm != null) onConfirm.run();
            executor.start(plan);
        }).disabled(!plan.canExecute());

        if ((!diagnostics.isEmpty() || !plan.canExecute()) && !plan.steps().isEmpty()) {
            actions.button(Loc.tr("Execute anyway", "Выполнить в любом случае"), Styles.defaultt, () -> {
                keepPreviewOnHide = false;
                renderer.consumePreviewConfirm();
                hide();
                if (onConfirm != null) onConfirm.run();
                executor.startForced(plan);
            }).width(195f);
        }

        cont.add(actions).growX().row();
    }
}
