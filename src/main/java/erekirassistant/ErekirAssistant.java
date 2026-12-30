package erekirassistant;

import erekirassistant.ui.BotToast;
import arc.Core;
import arc.Events;
import arc.input.KeyCode;
import arc.scene.ui.layout.Table;
import arc.util.Log;
import erekirassistant.alerts.AlertMonitor;
import erekirassistant.army.ArmyCommander;
import erekirassistant.army.ArmyPreviewRenderer;
import erekirassistant.automation.AutomationCoordinator;
import erekirassistant.autopilot.AutopilotController;
import erekirassistant.bot.AssistantBot;
import erekirassistant.defense.DefensePlanFactory;
import erekirassistant.i18n.Loc;
import erekirassistant.logistics.ConnectPlanFactory;
import erekirassistant.maintenance.BaseCaptureTracker;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.production.IndustryClusterPlanner;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PerformanceCache;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.selection.SelectionMode;
import erekirassistant.selection.SelectionModeState;
import erekirassistant.ui.ArmyPreviewDialog;
import erekirassistant.ui.AssistantDialog;
import erekirassistant.ui.PlanPreviewDialog;
import erekirassistant.util.ModLog;
import mindustry.Vars;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.mod.Mod;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.type.Item;
import mindustry.world.Tile;

/** Entry point of the Erekir Assistant mod. */
public final class ErekirAssistant extends Mod {
    private static final String MOD_VERSION = "1.0.0";
    private AssistantDialog dialog;
    private AssistantBot bot;
    private PlanExecutor executor;
    private PlanPreviewRenderer renderer;
    private AutopilotController autopilot;
    private AutomationCoordinator automationCoordinator;
    private AlertMonitor alerts;
    private BaseCaptureTracker baseCaptureTracker;
    private ArmyCommander armyCommander;
    private ArmyPreviewRenderer armyRenderer;
    private final SelectionModeState selectionMode = new SelectionModeState();
    private boolean captureCornerSet = false;
    private int captureCornerX = 0;
    private int captureCornerY = 0;
    private int pendingMiningDrills = 3;
    private boolean pendingMiningAutoConnect = true;
    private Item pendingIndustryItem;
    private int pendingIndustryDrills = 3;
    private boolean pendingIndustryAutoConnect = true;
    private int pendingIndustryCount = 2;
    private Block pendingDefenseTurret = null;
    private DefensePlanFactory.DefensePreset pendingDefensePreset = DefensePlanFactory.DefensePreset.FULL_LINE;

    @Override
    public void loadContent() {
        bot = new AssistantBot();
        executor = new PlanExecutor(bot);
        bot.setExecutor(executor);
        renderer = new PlanPreviewRenderer(bot, executor);
        armyCommander = new ArmyCommander();
        armyCommander.setBot(bot);
        bot.setArmyCommander(armyCommander);
        autopilot = new AutopilotController(executor, armyCommander);
        automationCoordinator = new AutomationCoordinator(autopilot, executor);
        alerts = new AlertMonitor();
        baseCaptureTracker = new BaseCaptureTracker();
        armyRenderer = new ArmyPreviewRenderer(armyCommander);
    }

    @Override
    public void init() {
        alerts.registerEvents();
            PerformanceCache.registerWorldListeners();

        Events.on(WorldLoadEvent.class, event -> {
            clearSelection();
            if (renderer != null) renderer.clearPreview();
            if (executor != null) executor.cancel();
            if (automationCoordinator != null) automationCoordinator.reset();
            else autopilot.reset();
            alerts.reset();
            baseCaptureTracker.reset();
            armyCommander.reset();
            BotToast.clear();
            ModLog.info("World", "World loaded; state reset.");
        });

        Events.on(ClientLoadEvent.class, event -> {
            dialog = new AssistantDialog(
                executor,
                renderer,
                autopilot,
                automationCoordinator,
                armyCommander,
                bot,
                baseCaptureTracker,
                this::startConnectTargetSelection,
                this::startArmyTargetSelection,
                this::startDefenseTargetSelection,
                this::startMiningTargetSelection,
                this::startIndustryTargetSelection,
                this::startSandTargetSelection
            );
            dialog.setCaptureAreaStarter(this::startCaptureAreaSelection);
            registerGameSettings();
            addHudButton();
            int purged = BaseCaptureTracker.purgeLegacySettingsKeys();
            if (purged > 0) {
                Log.info("[Erekir Assistant] Removed @ legacy captured-bases key(s) from settings.bin.", purged);
            }
            ModLog.info("Mod", "Loaded v" + MOD_VERSION + " (purged legacy keys: " + purged + ").");
            Log.info("[Erekir Assistant] Loaded.");
            if (Vars.ui != null) {
                BotToast.show(Loc.get("ea.mod.loaded", "Erekir Assistant 1.0.0 loaded", "Erekir Assistant 1.0.0 загружен"), 3f);
            }
        });

        Events.run(Trigger.update, () -> {
            if (Vars.world == null || Vars.state == null || !Vars.state.isGame()
                || Vars.player == null || Vars.player.team() == null) {
                selectionMode.clear();
                return;
            }
            BotToast.update();
            bot.update();
            executor.update();
            if (!Vars.state.isPaused()) {
                if (automationCoordinator != null) automationCoordinator.update();
                else autopilot.update();
                alerts.update();
                if (Vars.player != null) {
                    baseCaptureTracker.update(Vars.player.team());
                    if (baseCaptureTracker.consumeMapExpansionEvent() && autopilot != null && autopilot.isEnabled()) {
                        autopilot.onMapExpanded();
                    }
                }
                armyCommander.update();
            }
            handleWorldInput();
        });

        Events.run(Trigger.draw, () -> {
            if (renderer != null) renderer.draw();
            if (armyRenderer != null) armyRenderer.draw();
            drawSelectionCursor();
        });
    }

    private void clearSelection() {
        captureCornerSet = false;
        selectionMode.clear();
    }

    private void startCaptureAreaSelection() {
        captureCornerSet = false;
        selectionMode.activate(SelectionMode.CAPTURE_AREA);
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("LMB — 1st corner of enemy base restore area (RMB or Esc to cancel).", "ЛКМ — 1-й угол области восстановления базы врага (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startConnectTargetSelection() {
        selectionMode.activate(SelectionMode.CONNECT);
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click your block on the map to connect it to the core (RMB or Esc to cancel).", "Нажмите на ваш блок на карте, чтобы подключить его к ядру (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startArmyTargetSelection() {
        selectionMode.activate(SelectionMode.ARMY);
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click a point on the map for army formation (RMB or Esc to cancel).", "Нажмите на точку на карте для построения войск (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startIndustryTargetSelection(Item item, int maxDrills, boolean autoConnect, int factoryCount) {
        selectionMode.activate(SelectionMode.INDUSTRY);
        pendingIndustryItem = item;
        pendingIndustryDrills = maxDrills;
        pendingIndustryAutoConnect = autoConnect;
        pendingIndustryCount = factoryCount;
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click a location on the map for the furnace/factory cluster (RMB or Esc to cancel).", "Нажмите на место на карте для постройки системы печек/заводов (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startMiningTargetSelection(int maxDrills, boolean autoConnect) {
        selectionMode.activate(SelectionMode.MINING);
        pendingMiningDrills = maxDrills;
        pendingMiningAutoConnect = autoConnect;
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click an ore deposit on the map to start mining (RMB or Esc to cancel).", "Нажмите на месторождение на карте для начала добычи (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startSandTargetSelection(int maxDrills, boolean autoConnect) {
        selectionMode.activate(SelectionMode.SAND);
        pendingMiningDrills = maxDrills;
        pendingMiningAutoConnect = autoConnect;
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click a sand wall on the map — sand will be mined and split evenly across furnaces (RMB or Esc to cancel).", "Нажмите на песчаную стену на карте — песок будет добыт и поровну подан к печкам (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void startDefenseTargetSelection(Block turret, DefensePlanFactory.DefensePreset preset) {
        selectionMode.activate(SelectionMode.DEFENSE);
        pendingDefenseTurret = turret;
        pendingDefensePreset = preset != null ? preset : DefensePlanFactory.DefensePreset.FULL_LINE;
        if (Vars.ui != null) {
            BotToast.show(Loc.tr("Click a spot on the map to build the defense line (RMB or Esc to cancel).", "Нажмите на место на карте, где поставить рубеж обороны (ПКМ или Esc — отмена)."), 5f);
        }
    }

    private void handleWorldInput() {
        if (Vars.headless || Core.scene == null || Core.input == null || Vars.player == null) return;

        if (selectionMode.active() == SelectionMode.NONE && armyCommander.isPlayerDirectMode()) {
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && Core.input.keyTap(KeyCode.mouseRight)) {
                float wx = Core.input.mouseWorldX();
                float wy = Core.input.mouseWorldY();
                armyCommander.commandDirectTo(Vars.player.team(), wx, wy);
                if (Vars.ui != null) {
                    BotToast.show(Loc.tr("[accent]Commander:[white] moving squad to target (", "[accent]Бот-командир:[white] веду отряд к указанной точке (") + armyCommander.activeFormation().title + ")", 2.5f);
                }
            }
        }

        if (selectionMode.isActive(SelectionMode.CONNECT)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Block selection cancelled.", "Выбор блока отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null && tile.build != null && tile.build.team == Vars.player.team()) {
                    selectionMode.clear();
                    AssistantPlan plan = ConnectPlanFactory.create(tile.build);
                    new PlanPreviewDialog(plan, executor, renderer).show();
                } else if (Vars.ui != null) {
                    BotToast.show(Loc.tr("Select a block belonging to your team.", "Выберите блок вашей команды."), 2f);
                }
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.ARMY)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Formation target cancelled.", "Выбор точки построения отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                float wx = Core.input.mouseWorldX();
                float wy = Core.input.mouseWorldY();
                selectionMode.clear();
                ArmyCommander.ArmyPreview preview = armyCommander.buildPreview(
                    Vars.player.team(), armyCommander.selectedFormation(), wx, wy
                );
                new ArmyPreviewDialog(armyCommander, preview, this::startArmyTargetSelection).show();
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.MINING)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Deposit selection cancelled.", "Выбор жилы отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null) {
                    selectionMode.clear();
                    AssistantPlan plan = MiningPlanFactory.createAt(tile.x, tile.y, pendingMiningDrills, pendingMiningAutoConnect);
                    new PlanPreviewDialog(plan, executor, renderer).show();
                }
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.SAND)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Sand selection cancelled.", "Выбор песка отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null) {
                    selectionMode.clear();
                    AssistantPlan plan = MiningPlanFactory.createSandToFurnacesAt(tile.x, tile.y, pendingMiningDrills, pendingMiningAutoConnect);
                    new PlanPreviewDialog(plan, executor, renderer).show();
                }
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.DEFENSE)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Defense placement cancelled.", "Выбор места обороны отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null) {
                    selectionMode.clear();
                    AssistantPlan plan = DefensePlanFactory.createAt(tile.x, tile.y, pendingDefenseTurret, pendingDefensePreset);
                    new PlanPreviewDialog(plan, executor, renderer).show();
                }
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.INDUSTRY)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Factory location cancelled.", "Выбор места для системы печек/заводов отменён."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null && pendingIndustryItem != null) {
                    selectionMode.clear();
                    AssistantPlan plan = IndustryClusterPlanner.createPlan(
                        pendingIndustryItem, pendingIndustryDrills, pendingIndustryAutoConnect,
                        pendingIndustryCount, tile.x, tile.y
                    );
                    new PlanPreviewDialog(plan, executor, renderer).show();
                }
            }
            return;
        }

        if (selectionMode.isActive(SelectionMode.CAPTURE_AREA)) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.mouseRight)) {
                captureCornerSet = false;
                selectionMode.clear();
                if (Vars.ui != null) BotToast.show(Loc.tr("Restore area selection cancelled.", "Выделение области восстановления отменено."), 2.5f);
                return;
            }
            boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
            if (!Core.scene.hasMouse() && !Core.scene.hasDialog() && tap) {
                Tile tile = Vars.world != null
                    ? Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY())
                    : null;
                if (tile != null) {
                    if (!captureCornerSet) {
                        captureCornerSet = true;
                        captureCornerX = tile.x;
                        captureCornerY = tile.y;
                        if (Vars.ui != null) BotToast.show(Loc.tr("LMB — 2nd corner of area (RMB or Esc to cancel).", "ЛКМ — 2-й угол области (ПКМ или Esc — отмена)."), 4f);
                    } else {
                        int x0 = captureCornerX;
                        int y0 = captureCornerY;
                        captureCornerSet = false;
                        selectionMode.clear();
                        AssistantPlan plan = erekirassistant.maintenance.BaseCapturePlanFactory.createForArea(
                            baseCaptureTracker, x0, y0, tile.x, tile.y
                        );
                        new PlanPreviewDialog(plan, executor, renderer).show();
                    }
                }
            }
            return;
        }

        if (Core.scene.hasMouse() || Core.scene.hasDialog()) return;
        boolean tap = Vars.mobile ? Core.input.justTouched() : Core.input.keyTap(KeyCode.mouseLeft);
        if (!tap) return;

        float worldX = Core.input.mouseWorldX();
        float worldY = Core.input.mouseWorldY();
        if (bot != null && bot.isHit(worldX, worldY)) {
            openCommandWindow();
        }
    }

    private void registerGameSettings() {
        if (Vars.ui == null || Vars.ui.settings == null) return;
        Vars.ui.settings.addCategory("Erekir Assistant", mindustry.gen.Icon.units, table -> {
            table.button(btn -> btn.label(() -> Loc.tr("Language: ", "Язык: ") + "[accent]" + Loc.getLanguageModeLabel() + "[white]"),
                mindustry.ui.Styles.defaultt, () -> {
                    Loc.cycleLanguageMode();
                    BotToast.show(Loc.tr("Erekir Assistant language: English", "Язык Erekir Assistant: Русский"), 2.5f);
                }).size(300f, 44f).pad(6f).row();
            table.add("[lightgray]" + Loc.tr(
                "Changes apply immediately to newly opened menus.",
                "Изменения применяются сразу для вновь открываемых меню."
            )).wrap().width(360f).pad(4f).row();
            table.button(btn -> btn.label(() -> Loc.tr("Diagnostic logs: ", "Логи работы: ")
                + (ModLog.isEnabled() ? Loc.tr("[lime]ON[white]", "[lime]ВКЛ[white]") : Loc.tr("[scarlet]OFF[white]", "[scarlet]ВЫКЛ[white]"))),
                mindustry.ui.Styles.defaultt, () -> {
                    ModLog.setEnabled(!ModLog.isEnabled());
                    BotToast.show(ModLog.isEnabled()
                        ? Loc.tr("Diagnostic logging enabled.", "Запись логов включена.")
                        : Loc.tr("Diagnostic logging disabled.", "Запись логов выключена."), 2.5f);
                }).size(300f, 44f).pad(6f).row();
            table.button(btn -> btn.label(() -> Loc.tr("Copy log report", "Скопировать отчёт логов")),
                mindustry.ui.Styles.defaultt, () -> {
                    boolean ok = ModLog.copyReportToClipboard(MOD_VERSION);
                    BotToast.show(ok
                        ? Loc.tr("Log report copied to clipboard.", "Отчёт логов скопирован в буфер обмена.")
                        : Loc.tr("Failed to copy log report.", "Не удалось скопировать отчёт логов."), 3f);
                }).size(300f, 42f).pad(4f).row();
            table.button(btn -> btn.label(() -> Loc.tr("Save log file", "Сохранить лог в файл")),
                mindustry.ui.Styles.defaultt, () -> {
                    arc.files.Fi saved = ModLog.exportReport(MOD_VERSION);
                    BotToast.show(saved != null
                        ? Loc.tr("Log saved: ", "Лог сохранён: ") + saved.name()
                        : Loc.tr("Failed to save log file.", "Не удалось сохранить файл лога."), 3.5f);
                }).size(300f, 42f).pad(4f).row();
            table.button(btn -> btn.label(() -> Loc.tr("Clear logs", "Очистить логи")),
                mindustry.ui.Styles.defaultt, () -> {
                    ModLog.clear();
                    BotToast.show(Loc.tr("Logs cleared.", "Логи очищены."), 2.5f);
                }).size(300f, 40f).pad(4f).row();
            table.add("[lightgray]" + Loc.tr(
                "Logs strip local paths and user folders before saving.",
                "Логи автоматически удаляют локальные пути и папки пользователя."
            )).wrap().width(360f).pad(4f).row();
        });
    }

    private void addHudButton() {
        if (Vars.ui == null || Vars.ui.hudGroup == null) return;

        Table button = new Table();
        button.top().right().marginTop(210f).marginRight(8f);
        button.button(btn -> btn.label(() -> Loc.tr("Assistant", "Помощник")), Styles.defaultt, this::openCommandWindow)
            .size(144f, 42f).row();
        button.table(statusBar -> {
            statusBar.defaults().width(144f).padTop(3f);
            statusBar.label(() -> {
                if (executor.isRunning()) {
                    AssistantPlan act = executor.activePlan();
                    if (act == null) return "";
                    int totalSteps = Math.max(act.steps().size(), executor.stepIndex() + 1);
                    int idx = Math.min(executor.stepIndex() + 1, totalSteps);
                    if (executor.isPaused()) {
                        return "[gold]Пауза: " + idx + "/" + totalSteps + "[white]";
                    }
                    return "[lime]Шаг " + idx + "/" + totalSteps + "[white]";
                }
                AutomationCoordinator.Mode mode = automationCoordinator != null
                    ? automationCoordinator.activeMode()
                    : AutomationCoordinator.Mode.NONE;
                if (mode == AutomationCoordinator.Mode.JAVA_AUTOPILOT && autopilot != null) {
                    return "[accent]Автопилот: Ф" + autopilot.currentPhase() + "[white]";
                }
                return "";
            }).center().row();
            statusBar.label(() -> {
                if (!executor.isRunning() || executor.currentStep() == null) return "";
                String color = executor.isCurrentStepStalled() ? "[scarlet]" : "[lightgray]";
                return color + executor.currentStepSummary() + "[white]";
            }).center().wrap().visible(() -> executor.isRunning() && executor.currentStep() != null).row();
            statusBar.button(
                btn -> btn.label(() -> executor.isPaused() ? "[lime]Продолжить[white]" : "[gold]Пауза стройки[white]"),
                Styles.defaultt,
                () -> executor.togglePause()
            ).height(32f).visible(() -> executor.isRunning()).row();
            statusBar.button("[accent]Пропустить блок[white]", Styles.defaultt, () -> executor.skipCurrentStep())
                .height(32f)
                .visible(() -> executor.isRunning() && !executor.isPaused() && executor.currentStep() != null).row();
            statusBar.button("[scarlet]Стоп стройку[white]", Styles.defaultt, () -> executor.cancel())
                .height(32f)
                .visible(() -> executor.isRunning()).row();
        }).visible(() -> Vars.state != null && Vars.state.isGame()
            && (executor.isRunning()
                || (automationCoordinator != null && automationCoordinator.activeMode() != AutomationCoordinator.Mode.NONE))).row();
        button.table(selBar -> {
            selBar.defaults().size(134f, 34f).padTop(4f);
            selBar.label(() -> "[accent]" + selectionLabel(selectionMode.active()) + "[white]")
                .center().row();
            selBar.button("[scarlet]Отменить выбор[white]", Styles.defaultt, () -> {
                clearSelection();
                if (Vars.ui != null) BotToast.show(Loc.tr("Map selection cancelled.", "Выбор на карте отменён."), 2f);
            }).row();
        }).visible(() -> Vars.state != null && Vars.state.isGame()
            && selectionMode.active() != SelectionMode.NONE).row();
        button.table(previewBar -> {
            previewBar.defaults().size(134f, 38f).padTop(4f);
            previewBar.button(btn -> btn.label(() -> Loc.tr("[lime]Confirm[white]", "[lime]Подтвердить[white]")), Styles.defaultt, () -> {
                AssistantPlan preview = renderer.previewPlan();
                if (preview != null && preview.canExecute()) {
                    Runnable confirmCb = renderer.consumePreviewConfirm();
                    renderer.clearPreview();
                    if (confirmCb != null) confirmCb.run();
                    executor.start(preview);
                }
            }).disabled(b -> renderer.previewPlan() == null || !renderer.previewPlan().canExecute()).row();
            previewBar.button(btn -> btn.label(() -> Loc.tr("Plan", "К плану")), Styles.defaultt, () -> {
                AssistantPlan preview = renderer.previewPlan();
                if (preview != null) {
                    new PlanPreviewDialog(preview, executor, renderer, renderer.previewConfirm()).show();
                }
            }).row();
            previewBar.button("Убрать превью", Styles.defaultt, () -> renderer.clearPreview()).row();
        }).visible(() -> Vars.state != null && Vars.state.isGame()
            && renderer != null && renderer.previewPlan() != null);
        button.setFillParent(true);
        button.touchable = arc.scene.event.Touchable.childrenOnly;
        Vars.ui.hudGroup.addChild(button);

        Table armyHud = new Table();
        armyHud.bottom().left().marginBottom(150f).marginLeft(8f);
        armyHud.button(
            btn -> btn.label(() -> armyCommander.isPlayerDirectMode() ? Loc.tr("[lime]Commander: ON[white]", "[lime]Бот-командир: ВКЛ[white]") : Loc.tr("Commander: OFF", "Бот-командир: ВЫКЛ")),
            Styles.defaultt,
            () -> {
                if (Vars.player == null || Vars.state == null || !Vars.state.isGame()) return;
                boolean next = !armyCommander.isPlayerDirectMode();
                armyCommander.setPlayerDirectMode(next, Vars.player.team());
                if (Vars.ui != null) {
                    BotToast.show(next
                        ? Loc.tr("[lime]Commander ON:[white] right-click the map to lead your squad.", "[lime]Бот-командир ВКЛ:[white] нажимайте ПКМ по карте, чтобы вести отряд.")
                        : Loc.tr("Commander OFF: units released.", "Бот-командир ВЫКЛ: войска отпущены."), 3f);
                }
            }
        ).size(182f, 38f).row();
        armyHud.label(() -> {
            if (!armyCommander.isPlayerDirectMode()) return "";
            if (!armyCommander.isActive()) return "[lightgray]ПКМ по карте — вести отряд[white]";
            return "[accent]" + armyCommander.activeFormation().title + " (" + armyCommander.commandedCount() + ")[white]";
        }).left().padTop(2f).visible(() -> armyCommander.isPlayerDirectMode()).row();
        armyHud.visible(() -> Vars.state != null && Vars.state.isGame());
        Vars.ui.hudGroup.addChild(armyHud);
    }

    private void drawSelectionCursor() {
        if (Vars.headless || selectionMode.active() == SelectionMode.NONE || Vars.world == null || Core.input == null) return;
        Tile tile = Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY());
        if (tile == null) return;
        float pulse = arc.math.Mathf.absin(arc.util.Time.time, 6f, 2.2f);
        arc.graphics.g2d.Draw.z(mindustry.graphics.Layer.overlayUI);
        arc.graphics.g2d.Draw.color(mindustry.graphics.Pal.accent, 0.9f);
        arc.graphics.g2d.Lines.stroke(1.8f);
        arc.graphics.g2d.Lines.circle(tile.worldx(), tile.worldy(), Vars.tilesize * 1.4f + pulse);
        arc.graphics.g2d.Draw.color(mindustry.graphics.Pal.accent, 0.35f);
        arc.graphics.g2d.Lines.stroke(1.1f);
        arc.graphics.g2d.Lines.circle(tile.worldx(), tile.worldy(), Vars.tilesize * 2.2f);
        if (selectionMode.isActive(SelectionMode.CAPTURE_AREA) && captureCornerSet) {
            int x0 = Math.min(captureCornerX, tile.x);
            int x1 = Math.max(captureCornerX, tile.x);
            int y0 = Math.min(captureCornerY, tile.y);
            int y1 = Math.max(captureCornerY, tile.y);
            float rx = x0 * Vars.tilesize - Vars.tilesize * 0.5f;
            float ry = y0 * Vars.tilesize - Vars.tilesize * 0.5f;
            float rw = (x1 - x0 + 1) * Vars.tilesize;
            float rh = (y1 - y0 + 1) * Vars.tilesize;
            arc.graphics.g2d.Draw.color(mindustry.graphics.Pal.accent, 0.14f);
            arc.graphics.g2d.Fill.crect(rx, ry, rw, rh);
            arc.graphics.g2d.Draw.color(mindustry.graphics.Pal.accent, 0.9f);
            arc.graphics.g2d.Lines.stroke(2f);
            arc.graphics.g2d.Lines.rect(rx, ry, rw, rh);
            if (baseCaptureTracker != null) {
                for (erekirassistant.maintenance.BaseCaptureTracker.BuildingSnapshot s : baseCaptureTracker.snapshotInRect(x0, y0, x1, y1)) {
                    Tile st = Vars.world.tile(s.x(), s.y());
                    boolean isDerelict = st != null && st.build != null && st.build.team == mindustry.game.Team.derelict;
                    arc.graphics.g2d.Draw.color(isDerelict ? arc.graphics.Color.lime : arc.graphics.Color.yellow, 0.65f);
                    arc.graphics.g2d.Fill.square(s.x() * Vars.tilesize, s.y() * Vars.tilesize, Vars.tilesize * 0.4f);
                }
            }
        }
        arc.graphics.g2d.Draw.reset();
    }

    private String selectionLabel(SelectionMode mode) {
        if (mode == null) return "";
        return switch (mode) {
            case CONNECT -> "Кликните по блоку";
            case ARMY -> "Точка построения";
            case MINING -> "Кликните по жиле";
            case DEFENSE -> "Точка обороны";
            case INDUSTRY -> "Место для печек";
            case SAND -> "Кликните по стене песка";
            case CAPTURE_AREA -> captureCornerSet ? "2-й угол области" : "1-й угол области";
            case NONE -> "";
        };
    }

    public void openCommandWindow() {
        if (dialog != null && Vars.state != null && Vars.state.isGame()) dialog.show();
    }
}
