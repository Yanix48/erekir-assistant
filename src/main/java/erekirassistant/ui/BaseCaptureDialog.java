package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import arc.scene.ui.Dialog;
import erekirassistant.maintenance.BaseCaptureTracker;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

/**
 * Unified enemy base restoration dialog: displays live full-map snapshot counts
 * and launches rectangle area selection to restore everything inside at once.
 */
public final class BaseCaptureDialog extends BaseDialog {
    private final BaseCaptureTracker tracker;
    private final Runnable onStartAreaSelect;

    public BaseCaptureDialog(BaseCaptureTracker tracker, PlanExecutor executor, PlanPreviewRenderer renderer) {
        this(tracker, executor, renderer, null);
    }

    public BaseCaptureDialog(
        BaseCaptureTracker tracker,
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        Runnable onStartAreaSelect
    ) {
        super(Loc.tr("Restore Enemy Base", "Восстановление базы врага"));
        this.tracker = tracker;
        this.onStartAreaSelect = onStartAreaSelect;
        addCloseButton();
        closeOnBack();
        buildBody();
    }

    @Override
    public Dialog show() {
        buildBody();
        return super.show();
    }

    private void buildBody() {
        cont.clear();
        cont.defaults().width(440f).pad(6f);

        int totalSaved = tracker != null ? tracker.globalSnapshotCount() : 0;
        int trackedCores = tracker != null ? tracker.trackedBases().size() : 0;
        int destroyedCores = tracker != null ? tracker.destroyedBases().size() : 0;

        cont.add(Loc.tr("[accent]Map snapshot (incl. fog):[white] " + totalSaved + " buildings", "[accent]Снимок карты (включая туман войны):[white] " + totalSaved + " построек"))
            .left().wrap().row();
        cont.add(Loc.tr("[lightgray]Enemy cores: active " + trackedCores + " · destroyed " + destroyedCores + "[white]", "[lightgray]Ядра врага: активных " + trackedCores + " · разрушенных " + destroyedCores + "[white]"))
            .left().wrap().row();
        cont.add(Loc.tr("Select a rectangular area on the map — the bot will reclaim surviving derelicts and rebuild destroyed structures in proper order (core → power → mining → factories → logistics → units → turrets → walls).", "Выделите прямоугольную область на карте — бот одним планом захватит уцелевшие обломки и восстановит разрушенные постройки в правильном порядке (ядро → энергия → добыча → заводы → логистика → юниты → турели → стены)."))
            .left().wrap().padTop(6f).row();
        cont.add(Loc.tr("[lightgray]Controls: LMB — 1st corner, LMB — 2nd corner, RMB or Esc to cancel.[white]", "[lightgray]Управление: ЛКМ — 1-й угол, ЛКМ — 2-й угол, ПКМ или Esc — отмена.[white]"))
            .left().wrap().padBottom(8f).row();

        cont.button(Loc.tr("Select restore area", "Выделить область восстановления"), Styles.defaultt, () -> {
            hide();
            if (onStartAreaSelect != null) {
                onStartAreaSelect.run();
            }
        }).height(48f).width(420f).disabled(b -> onStartAreaSelect == null).row();
    }
}
