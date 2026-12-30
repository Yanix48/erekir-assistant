package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import mindustry.ui.dialogs.BaseDialog;

import arc.struct.Seq;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.schematics.SchematicCatalog;
import erekirassistant.schematics.SchematicCatalog.RemoteEntry;
import erekirassistant.schematics.SchematicPlanFactory;
import mindustry.Vars;
import mindustry.game.Schematic;
import mindustry.game.Schematics;
import mindustry.ui.Styles;

import java.util.List;

/** Lets the player build from local schematics, pasted Base64 codes, or a GitHub Raw JSON catalog. */
public final class SchematicsDialog extends BaseDialog {
    private static String lastCatalogUrl = "";
    private boolean fetchingCatalog = false;

    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;

    public SchematicsDialog(PlanExecutor executor, PlanPreviewRenderer renderer) {
        super(Loc.tr("Build from Schematics", "Строить по схемам"));
        this.executor = executor;
        this.renderer = renderer;
        addCloseButton();
        closeOnBack();
        buildMain();
    }

    private void buildMain() {
        cont.clear();
        cont.defaults().width(390f).pad(4f);

        cont.button(Loc.tr("Paste schematic code (bXNja...)", "Вставить код схемы (bXNja...)"), Styles.defaultt, this::promptBase64).height(44f).row();
        cont.button(Loc.tr("Load catalog from GitHub (JSON URL)", "Загрузить каталог с GitHub (JSON URL)"), Styles.defaultt, this::promptCatalogUrl).height(44f).row();

        cont.row();
        cont.add(Loc.tr("Saved schematics:", "Сохранённые схемы игрока:")).left().row();

        Seq<Schematic> local = Vars.schematics != null ? Vars.schematics.all() : new Seq<>();
        if (local.isEmpty()) {
            cont.add(Loc.tr("No local schematics yet.", "Локальных схем пока нет.")).left().row();
            return;
        }

        cont.pane(list -> {
            list.defaults().width(380f).height(42f).pad(3f);
            for (Schematic s : local) {
                String label = s.name() + " (" + s.width + "×" + s.height + ")";
                list.button(label, Styles.defaultt, () -> {
                    hide();
                    AssistantPlan plan = SchematicPlanFactory.create(s, s.name());
                    new PlanPreviewDialog(plan, executor, renderer).show();
                }).row();
            }
        }).maxHeight(280f).growX().row();
    }

    private void promptBase64() {
        Vars.ui.showTextInput(Loc.tr("Mindustry Schematic Code", "Код схемы Mindustry"), Loc.tr("Paste string starting with bXNja...", "Вставьте строку, начинающуюся с bXNja..."), 8192, "", false, text -> {
            if (Vars.state == null || !Vars.state.isGame()) return;
            try {
                Schematic schematic = Schematics.readBase64(text.trim());
                hide();
                AssistantPlan plan = SchematicPlanFactory.create(schematic, schematic.name());
                new PlanPreviewDialog(plan, executor, renderer).show();
            } catch (Throwable t) {
                Vars.ui.showErrorMessage(Loc.tr("Failed to read schematic: ", "Не удалось прочитать схему: ") + t.getMessage());
            }
        });
    }

    private void promptCatalogUrl() {
        if (fetchingCatalog) {
            BotToast.show(Loc.tr("Catalog is already loading...", "Каталог уже загружается..."), 2f);
            return;
        }
        Vars.ui.showTextInput(Loc.tr("GitHub Schematic Catalog", "Каталог схем GitHub"), Loc.tr("Raw JSON URL (array of {name, category, base64}):", "URL на raw JSON (массив {name, category, base64}):"), 512, lastCatalogUrl, false, url -> {
            lastCatalogUrl = url.trim();
            fetchingCatalog = true;
            BotToast.show(Loc.tr("Loading schematic catalog...", "Загрузка каталога схем..."), 2f);
            SchematicCatalog.fetch(
                lastCatalogUrl,
                entries -> {
                    fetchingCatalog = false;
                    showRemoteCatalog(entries);
                },
                err -> {
                    fetchingCatalog = false;
                    Vars.ui.showErrorMessage(err);
                }
            );
        });
    }

    private void showRemoteCatalog(List<RemoteEntry> entries) {
        if (Vars.state == null || !Vars.state.isGame()) return;
        if (entries.isEmpty()) {
            Vars.ui.showInfo(Loc.tr("Catalog is empty.", "Каталог пуст."));
            return;
        }
        BaseDialog remoteDialog = new BaseDialog(Loc.tr("Schematic Catalog (GitHub)", "Каталог схем (GitHub)"));
        remoteDialog.addCloseButton();
        remoteDialog.cont.pane(list -> {
            list.defaults().width(380f).height(44f).pad(3f);
            for (RemoteEntry entry : entries) {
                String label = "[" + entry.category() + "] " + entry.name();
                list.button(label, Styles.defaultt, () -> {
                    if (Vars.state == null || !Vars.state.isGame()) return;
                    try {
                        Schematic schematic = Schematics.readBase64(entry.base64());
                        remoteDialog.hide();
                        hide();
                        AssistantPlan plan = SchematicPlanFactory.create(schematic, entry.name());
                        new PlanPreviewDialog(plan, executor, renderer).show();
                    } catch (Throwable t) {
                        Vars.ui.showErrorMessage(Loc.tr("Error in schematic \"" + entry.name() + "\": ", "Ошибка в схеме «" + entry.name() + "»: ") + t.getMessage());
                    }
                }).row();
            }
        }).maxHeight(360f).growX().row();
        remoteDialog.show();
    }
}
