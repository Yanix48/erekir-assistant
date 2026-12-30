package erekirassistant.ui;

import arc.scene.ui.Dialog;
import arc.scene.ui.layout.Table;
import erekirassistant.army.ArmyCommander;
import erekirassistant.automation.AutomationCoordinator;
import erekirassistant.autopilot.AutopilotController;
import erekirassistant.bot.AssistantBot;
import erekirassistant.defense.DefensePlanFactory;
import erekirassistant.i18n.Loc;
import erekirassistant.defense.NeuralDefenseAdvisor;
import erekirassistant.logistics.CatapultNetworkPlanner;
import erekirassistant.logistics.NeuralRouteAdvisor;
import erekirassistant.maintenance.RepairPlanFactory;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanFactory;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.recon.ReconPlanFactory;
import erekirassistant.sector.SectorContext;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.gen.Icon;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;

/** Main command center of Erekir Assistant with square icon category tiles and section views. */
public final class AssistantDialog extends BaseDialog {
    private enum Section {
        ROOT,
        LOGISTICS_POWER,
        ARMY_UNITS,
        MAINTENANCE,
        AUTOMATION
    }

    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;
    private final AutopilotController autopilot;
    private final AutomationCoordinator automationCoordinator;
    private final ArmyCommander armyCommander;
    private final AssistantBot bot;
    private final erekirassistant.maintenance.BaseCaptureTracker baseCaptureTracker;
    private Runnable onStartCaptureAreaMode;
    private final Runnable onStartConnectMode;
    private final Runnable onStartArmyTargetMode;
    private final java.util.function.BiConsumer<Block, DefensePlanFactory.DefensePreset> onStartDefenseTargetMode;
    private final java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode;
    private final MiningSetupDialog.IndustryTargetStarter onStartIndustryTargetMode;
    private final java.util.function.BiConsumer<Integer, Boolean> onStartSandTargetMode;
    private Section currentSection = Section.ROOT;

    public AssistantDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        AutopilotController autopilot,
        ArmyCommander armyCommander,
        AssistantBot bot,
        erekirassistant.maintenance.BaseCaptureTracker baseCaptureTracker,
        Runnable onStartConnectMode,
        Runnable onStartArmyTargetMode,
        java.util.function.BiConsumer<Block, DefensePlanFactory.DefensePreset> onStartDefenseTargetMode,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode,
        MiningSetupDialog.IndustryTargetStarter onStartIndustryTargetMode
    ) {
        this(
            executor, renderer, autopilot, null,
            armyCommander, bot, baseCaptureTracker,
            onStartConnectMode, onStartArmyTargetMode, onStartDefenseTargetMode,
            onStartMiningTargetMode, onStartIndustryTargetMode, null
        );
    }

    public AssistantDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        AutopilotController autopilot,
        AutomationCoordinator automationCoordinator,
        ArmyCommander armyCommander,
        AssistantBot bot,
        erekirassistant.maintenance.BaseCaptureTracker baseCaptureTracker,
        Runnable onStartConnectMode,
        Runnable onStartArmyTargetMode,
        java.util.function.BiConsumer<Block, DefensePlanFactory.DefensePreset> onStartDefenseTargetMode,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode,
        MiningSetupDialog.IndustryTargetStarter onStartIndustryTargetMode
    ) {
        this(
            executor, renderer, autopilot, automationCoordinator,
            armyCommander, bot, baseCaptureTracker,
            onStartConnectMode, onStartArmyTargetMode, onStartDefenseTargetMode,
            onStartMiningTargetMode, onStartIndustryTargetMode, null
        );
    }

    public AssistantDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        AutopilotController autopilot,
        AutomationCoordinator automationCoordinator,
        ArmyCommander armyCommander,
        AssistantBot bot,
        erekirassistant.maintenance.BaseCaptureTracker baseCaptureTracker,
        Runnable onStartConnectMode,
        Runnable onStartArmyTargetMode,
        java.util.function.BiConsumer<Block, DefensePlanFactory.DefensePreset> onStartDefenseTargetMode,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode,
        MiningSetupDialog.IndustryTargetStarter onStartIndustryTargetMode,
        java.util.function.BiConsumer<Integer, Boolean> onStartSandTargetMode
    ) {
        super(Loc.get("ea.menu.title", "Erekir Assistant", "Помощник Эрекира"));
        this.executor = executor;
        this.renderer = renderer;
        this.autopilot = autopilot;
        this.automationCoordinator = automationCoordinator;
        this.armyCommander = armyCommander;
        this.bot = bot;
        this.baseCaptureTracker = baseCaptureTracker;
        this.onStartConnectMode = onStartConnectMode;
        this.onStartArmyTargetMode = onStartArmyTargetMode;
        this.onStartDefenseTargetMode = onStartDefenseTargetMode;
        this.onStartMiningTargetMode = onStartMiningTargetMode;
        this.onStartIndustryTargetMode = onStartIndustryTargetMode;
        this.onStartSandTargetMode = onStartSandTargetMode;
        addCloseButton();
        closeOnBack();
        buildMenu();
    }

    public void setCaptureAreaStarter(Runnable onStartCaptureAreaMode) {
        this.onStartCaptureAreaMode = onStartCaptureAreaMode;
    }

    @Override
    public Dialog show() {
        currentSection = Section.ROOT;
        buildMenu();
        return super.show();
    }

    private void buildMenu() {
        cont.clear();
        cont.pane(menu -> {
            menu.defaults().pad(3f);

            if (currentSection == Section.ROOT) {
                buildRootMenu(menu);
            } else {
                buildSectionMenu(menu);
            }
        }).maxHeight(560f).growX().row();
    }

    private void buildRootMenu(Table menu) {
        Table status = new Table();
        status.defaults().width(480f).pad(2f);

        if (Vars.player != null && Vars.state != null && Vars.state.isGame()) {
            SectorContext ctx = SectorContext.capture(Vars.player.team());
            status.add("[accent]" + ctx.sectorName + "[lightgray] · " + ctx.modeLabel).left().wrap().row();
            if (!ctx.objectives.isEmpty()) {
                status.add(Loc.tr("[lightgray]Goal: [white]", "[lightgray]Цель: [white]") + ctx.objectives.get(0)).left().wrap().row();
            }
        }

        if (executor.isRunning() && executor.activePlan() != null) {
            AssistantPlan active = executor.activePlan();
            String prefix = executor.isPaused() ? Loc.tr("[gold]Paused:[white] ", "[gold]На паузе:[white] ") : Loc.tr("[lime]Building:[white] ", "[lime]Строится:[white] ");
            status.add(prefix + active.title()
                + " (" + Math.min(executor.stepIndex() + 1, active.steps().size())
                + "/" + active.steps().size() + ")").left().wrap().row();
            UiIcons.iconButton(status, executor.isPaused() ? Icon.play : Icon.pause,
                executor.isPaused() ? Loc.tr("Resume build", "Продолжить стройку") : Loc.tr("Pause build", "Пауза стройки"), () -> {
                executor.togglePause();
                buildMenu();
            });
            status.row();
            UiIcons.iconButton(status, Icon.cancel, Loc.tr("Cancel current plan", "Остановить текущий план"), () -> {
                executor.cancel();
                buildMenu();
            });
            status.row();
        }

        if (executor.hasIncompletePlan()) {
            AssistantPlan rec = executor.buildRecoveryPlan();
            if (rec != null) {
                UiIcons.iconButton(status, Icon.refresh, Loc.tr("Resume incomplete plan", "Восстановить незавершённый план"), () -> {
                    hide();
                    new PlanPreviewDialog(rec, executor, renderer).show();
                });
                status.row();
            }
        }

        if (renderer.previewPlan() != null) {
            AssistantPlan preview = renderer.previewPlan();
            UiIcons.iconButton(status, Icon.zoom, Loc.tr("Open preview: ", "Открыть предпросмотр: ") + preview.title(), () -> {
                hide();
                new PlanPreviewDialog(preview, executor, renderer, renderer.previewConfirm()).show();
            });
            status.row();
        }

        if (armyCommander != null && armyCommander.isActive()) {
            status.add(Loc.tr("[lime]Army active:[white] ", "[lime]Армия в строю:[white] ") + armyCommander.activeFormation().title
                + " (" + armyCommander.commandedCount() + Loc.tr(" units)", " ед.)")).left().wrap().row();
        }

        menu.add(status).left().row();

        Table grid = new Table();
        UiIcons.tileButton(grid, Blocks.plasmaBore,
            Loc.get("ea.cat.mining", "Mining & Factories", "Добыча и заводы"),
            Loc.get("ea.cat.mining.sub", "Ores, sand, furnaces", "Руды, песок, печи"), () -> {
            hide();
            new MiningSetupDialog(executor, renderer, onStartMiningTargetMode, onStartIndustryTargetMode, onStartSandTargetMode).show();
        });
        UiIcons.tileButton(grid, Blocks.breach,
            Loc.get("ea.cat.defense", "Defense & Turrets", "Оборона и турели"),
            Loc.get("ea.cat.defense.sub", "Lines, walls, AA", "Рубежи, стены, ПВО"), () -> {
            hide();
            new DefenseSetupDialog(executor, renderer, onStartDefenseTargetMode).show();
        });
        UiIcons.tileButton(grid, Blocks.pyrolysisGenerator,
            Loc.get("ea.cat.logistics", "Power & Logistics", "Энергия и логистика"),
            Loc.get("ea.cat.logistics.sub", "Farms, ducts, payloads", "Фермы, дакты, грузы"), () -> {
            currentSection = Section.LOGISTICS_POWER;
            buildMenu();
        });
        grid.row();

        UiIcons.tileButton(grid, UnitTypes.stell,
            Loc.get("ea.cat.army", "Army & Units", "Армия и юниты"),
            Loc.get("ea.cat.army.sub", "T1-T5, formations, recon", "Т1–Т5, строй, разведка"), () -> {
            currentSection = Section.ARMY_UNITS;
            buildMenu();
        });
        UiIcons.tileButton(grid, Blocks.regenProjector,
            Loc.get("ea.cat.maintenance", "Maintenance", "Обслуживание"),
            Loc.get("ea.cat.maintenance.sub", "Repair, capture, schematics", "Ремонт, захват, схемы"), () -> {
            currentSection = Section.MAINTENANCE;
            buildMenu();
        });
        UiIcons.tileButton(grid, UnitTypes.evoke,
            Loc.get("ea.cat.automation", "Automation", "Автоматизация"),
            Loc.get("ea.cat.automation.sub", "Autopilot, Free Mode", "Автопилот, «Свобода»"), () -> {
            currentSection = Section.AUTOMATION;
            buildMenu();
        });
        grid.row();

        menu.add(grid).center().padTop(4f).row();
        menu.button(Loc.get("ea.menu.close", "Close", "Закрыть"), Styles.defaultt, this::hide).width(220f).height(42f).padTop(8f).row();
    }

    private void buildSectionMenu(Table menu) {
        Table list = new Table();
        list.defaults().width(440f).pad(3f);

        UiIcons.iconButton(list, Icon.left, Loc.get("ea.menu.back", "Back to sections", "Назад к разделам"), () -> {
            currentSection = Section.ROOT;
            buildMenu();
        });
        list.row();

        switch (currentSection) {
            case LOGISTICS_POWER -> {
                sectionHeader(list, Loc.tr("Power & Logistics", "Энергия и логистика"));
                command(list, Blocks.pyrolysisGenerator, Loc.tr("Erekir Power Farms", "Энергофермы Эрекира"), () ->
                    new PowerSetupDialog(executor, renderer).show());
                command(list, Blocks.duct, Loc.tr("Connect block to core", "Подключить блок к ядру"), onStartConnectMode);
                command(list, Blocks.largePayloadMassDriver, Loc.tr("Connect all mass drivers", "Соединить все катапульты"), () ->
                    new PlanPreviewDialog(CatapultNetworkPlanner.createConnectAllPlan(), executor, renderer).show());
            }
            case ARMY_UNITS -> {
                sectionHeader(list, Loc.tr("Army & Units", "Армия и юниты"));
                command(list, Blocks.tankFabricator, Loc.tr("Unit production (T1-T5)", "Производство юнитов (Т1–Т5)"), () ->
                    new UnitProductionDialog(executor, renderer).show());
                command(list, UnitTypes.vanquish, Loc.tr("Army command", "Командование армией"), () ->
                    new ArmyCommandDialog(armyCommander, bot, onStartArmyTargetMode).show());
                command(list, Blocks.radar, Loc.tr("Fog of war recon", "Разведка тумана войны"), () ->
                    new PlanPreviewDialog(ReconPlanFactory.create(), executor, renderer).show());
            }
            case MAINTENANCE -> {
                sectionHeader(list, Loc.tr("Maintenance & Schematics", "Обслуживание и схемы"));
                command(list, Blocks.regenProjector, Loc.tr("Repair & rebuild", "Ремонт и перестройка"), () ->
                    new PlanPreviewDialog(RepairPlanFactory.create(), executor, renderer).show());
                command(list, Blocks.coreBastion, Loc.tr("Restore enemy base", "Восстановить базу врага"), () ->
                    new BaseCaptureDialog(baseCaptureTracker, executor, renderer, onStartCaptureAreaMode).show());
                command(list, Blocks.constructor, Loc.tr("Schematics", "Схемы строительства"), () ->
                    new SchematicsDialog(executor, renderer).show());
            }
            case AUTOMATION -> {
                sectionHeader(list, Loc.tr("Automation & AI", "Автоматизация и ИИ"));
                boolean javaOn = automationCoordinator != null
                    ? automationCoordinator.activeMode() == AutomationCoordinator.Mode.JAVA_AUTOPILOT
                    : (autopilot != null && autopilot.isEnabled());
                String autoLabel = javaOn
                    ? Loc.tr("Base Autopilot (Java): [lime]ON[white]", "Автопилот базы (Java): [lime]ВКЛ[white]")
                    : Loc.tr("Base Autopilot (Java): [lightgray]OFF[white]", "Автопилот базы (Java): [lightgray]ВЫКЛ[white]");
                UiIcons.iconButton(list, Blocks.coreBastion, autoLabel, () -> {
                    if (automationCoordinator != null) {
                        automationCoordinator.activate(javaOn
                            ? AutomationCoordinator.Mode.NONE
                            : AutomationCoordinator.Mode.JAVA_AUTOPILOT);
                    } else if (autopilot != null) {
                        autopilot.toggle();
                    }
                    buildMenu();
                });
                list.row();

                boolean assistOn = AssistantBot.isAssistPlayerModeEnabled();
                boolean assistingNow = bot != null && bot.isAssistingPlayer();
                String assistLabel = assistOn
                    ? (Loc.tr("Build Assist (> beryllium wall): [lime]ON[white]", "Помощь в стройке (> бериллиевой стены): [lime]ВКЛ[white]")
                        + (assistingNow ? Loc.tr(" · [yellow]ASSISTING[white]", " · [yellow]ПОМОГАЮ[white]") : ""))
                    : Loc.tr("Build Assist (> beryllium wall): [lightgray]OFF[white]", "Помощь в стройке (> бериллиевой стены): [lightgray]ВЫКЛ[white]");
                UiIcons.iconButton(list, Blocks.berylliumWall, assistLabel, () -> {
                    AssistantBot.toggleAssistPlayerMode();
                    buildMenu();
                });
                list.row();

                boolean freeModeOn = AssistantBot.isFreeModeEnabled();
                String freeLabel = freeModeOn
                    ? Loc.tr("Free Mode (repair & mining): [lime]ON[white]", "Режим «Свобода» (починка и добыча): [lime]ВКЛ[white]")
                    : Loc.tr("Free Mode (repair & mining): [lightgray]OFF[white]", "Режим «Свобода» (починка и добыча): [lightgray]ВЫКЛ[white]");
                UiIcons.iconButton(list, UnitTypes.evoke, freeLabel, () -> {
                    AssistantBot.toggleFreeMode();
                    buildMenu();
                });
                list.row();

                boolean variantOptOn = MiningPlanFactory.isOptimizerEnabled();
                String variantOptLabel = variantOptOn
                    ? Loc.tr("Layout Optimizer (best variant): [lime]ON[white]", "Перебор вариантов (поиск лучшего): [lime]ВКЛ[white]")
                    : Loc.tr("Layout Optimizer (best variant): [lightgray]OFF[white]", "Перебор вариантов (поиск лучшего): [lightgray]ВЫКЛ[white]");
                UiIcons.iconButton(list, Blocks.radar, variantOptLabel, () -> {
                    MiningPlanFactory.toggleOptimizer();
                    buildMenu();
                });
                list.row();

                String neuralLabel = NeuralRouteAdvisor.isEnabled()
                    ? Loc.tr("Neural route optimization: [lime]ON[white]", "Нейро-оптимизация маршрутов: [lime]ВКЛ[white]")
                    : Loc.tr("Neural route optimization: [lightgray]OFF[white]", "Нейро-оптимизация маршрутов: [lightgray]ВЫКЛ[white]");
                UiIcons.iconButton(list, Blocks.ductRouter, neuralLabel, () -> {
                    NeuralRouteAdvisor.toggle();
                    buildMenu();
                });
                list.row();

                if (NeuralRouteAdvisor.isEnabled()) {
                    UiIcons.iconButton(list, Icon.refresh, Loc.tr("Reset neural weights", "Сбросить нейро-веса"), () -> {
                        NeuralRouteAdvisor.resetWeights();
                        NeuralDefenseAdvisor.resetWeights();
                        if (Vars.ui != null) BotToast.show(Loc.tr("Routing & defense neural weights reset.", "Нейро-веса маршрутизации и обороны сброшены"), 2.5f);
                    });
                    list.row();
                }
            }
            case ROOT -> {}
        }

        menu.add(list).center().row();
        menu.button(Loc.get("ea.menu.close", "Close", "Закрыть"), Styles.defaultt, this::hide).width(220f).height(42f).padTop(8f).row();
    }

    private static void sectionHeader(Table menu, String title) {
        menu.add("[accent]— " + title + " —[white]").left().padTop(6f).padBottom(4f).row();
    }

    private void command(Table menu, mindustry.ctype.UnlockableContent icon, String title, Runnable action) {
        UiIcons.iconButton(menu, icon, title, () -> {
            hide();
            if (action != null) {
                action.run();
            } else {
                new PlanPreviewDialog(PlanFactory.template(title), executor, renderer).show();
            }
        });
        menu.row();
    }
}
