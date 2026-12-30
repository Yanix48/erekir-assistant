package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import arc.scene.ui.Dialog;
import mindustry.ui.dialogs.BaseDialog;

import erekirassistant.army.ArmyCommander;
import erekirassistant.army.FormationType;
import erekirassistant.army.UnitFilter;
import erekirassistant.army.UnitRole;
import erekirassistant.bot.AssistantBot;
import mindustry.Vars;
import mindustry.gen.Unit;
import mindustry.ui.Styles;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Command dialog for selecting Erekir unit formations, squad filters, escort mode, and tactical orders. */
public final class ArmyCommandDialog extends BaseDialog {
    private final ArmyCommander commander;
    private final AssistantBot bot;
    private final Runnable onStartMapTargetSelection;

    public ArmyCommandDialog(
        ArmyCommander commander,
        AssistantBot bot,
        Runnable onStartMapTargetSelection
    ) {
        super(Loc.tr("Army Command", "Командование войсками"));
        this.commander = commander;
        this.bot = bot;
        this.onStartMapTargetSelection = onStartMapTargetSelection;
        addCloseButton();
        closeOnBack();
        buildContent();
    }

    @Override
    public Dialog show() {
        buildContent();
        return super.show();
    }

    private void buildContent() {
        cont.clear();
        if (Vars.player == null || Vars.state == null || !Vars.state.isGame()) return;

        List<Unit> combatUnits = commander.collectCombatUnits(Vars.player.team(), commander.selectedFilter());
        EnumMap<UnitRole, Integer> counts = commander.countByRole(combatUnits);

        cont.pane(body -> {
            body.defaults().width(420f).pad(4f);

            StringBuilder armyInfo = new StringBuilder();
            armyInfo.append(Loc.tr("[accent]Filtered (", "[accent]По фильтру (")).append(commander.selectedFilter().label)
                .append("): ").append(combatUnits.size()).append("[white]");
            for (Map.Entry<UnitRole, Integer> entry : counts.entrySet()) {
                if (entry.getValue() > 0) {
                    armyInfo.append(" · ").append(entry.getKey().label).append(": ").append(entry.getValue());
                }
            }
            body.add(armyInfo.toString()).left().wrap().row();

            if (commander.isActive()) {
                String modeTag = commander.isEscortMode() ? Loc.tr(" [Bot Escort]", " [Эскорт бота]") : "";
                body.add(Loc.tr("[lime]Active formation: [white]", "[lime]Активный строй: [white]") + commander.activeFormation().title
                    + modeTag + " (" + commander.commandedCount() + Loc.tr(" units)", " юнитов)")).left().wrap().row();
            }

            body.button(Loc.tr("Filter: ", "Состав: ") + commander.selectedFilter().label, Styles.defaultt, () -> {
                UnitFilter[] values = UnitFilter.values();
                int next = (commander.selectedFilter().ordinal() + 1) % values.length;
                commander.setSelectedFilter(values[next]);
                buildContent();
            }).height(40f).row();

            body.add(Loc.tr("Select formation:", "Выберите построение:")).left().row();
            for (FormationType type : FormationType.values()) {
                boolean selected = type == commander.selectedFormation();
                String label = (selected ? "[accent]► " : "") + type.title;
                body.button(label, Styles.defaultt, () -> {
                    commander.setSelectedFormation(type);
                    buildContent();
                }).height(40f).row();
                if (selected) {
                    body.add("[lightgray]" + type.shortDesc).left().wrap().row();
                }
            }

            body.add(Loc.tr("Actions:", "Действия:")).left().padTop(6f).row();
            body.button(Loc.tr("Pick point on map (with preview)", "Указать точку на карте (с превью)"), Styles.defaultt, () -> {
                hide();
                onStartMapTargetSelection.run();
            }).height(42f).row();

            body.button(Loc.tr("Hold nearest chokepoint", "Занять ближайший узкий проход"), Styles.defaultt, () -> {
                if (Vars.player == null || Vars.state == null || !Vars.state.isGame()) return;
                float[] choke = commander.findNearestChokepointWorld(Vars.player.team());
                if (choke == null) {
                    if (Vars.ui != null) BotToast.show(Loc.tr("No scouted chokepoint toward threat found.", "Не найден разведанный проход к угрозе."), 3f);
                    return;
                }
                hide();
                ArmyCommander.ArmyPreview preview = commander.buildPreview(
                    Vars.player.team(), commander.selectedFormation(), choke[0], choke[1]
                );
                new ArmyPreviewDialog(commander, preview, onStartMapTargetSelection).show();
            }).height(42f).row();

            body.button(Loc.tr("Rally formation near bot", "Собрать строй рядом с ботом"), Styles.defaultt, () -> {
                if (Vars.player == null || Vars.state == null || !Vars.state.isGame()) return;
                float ax = bot != null && bot.unit() != null ? bot.unit().x : Vars.player.x;
                float ay = bot != null && bot.unit() != null ? bot.unit().y : Vars.player.y;
                hide();
                ArmyCommander.ArmyPreview preview = commander.buildPreview(
                    Vars.player.team(), commander.selectedFormation(), ax, ay
                );
                new ArmyPreviewDialog(commander, preview, onStartMapTargetSelection).show();
            }).height(42f).row();

            body.button(Loc.tr("Escort helper bot", "Эскорт бота-помощника"), Styles.defaultt, () -> {
                if (Vars.player == null || Vars.state == null || !Vars.state.isGame()) return;
                List<Unit> currentUnits = commander.collectCombatUnits(Vars.player.team(), commander.selectedFilter());
                if (currentUnits.isEmpty()) {
                    if (Vars.ui != null) BotToast.show(Loc.tr("No units available to escort.", "Нет доступных юнитов для эскорта."), 2.5f);
                    return;
                }
                commander.startEscortBot(Vars.player.team());
                if (Vars.ui != null) {
                    BotToast.show(Loc.tr("Bot escort started: moving toward enemy (", "Эскорт бота запущен: отряд выдвигается к врагу (") + commander.activeFormation().title + ")", 3.5f);
                }
                hide();
            }).height(42f).row();

            if (commander.isActive()) {
                body.button(Loc.tr("[scarlet]Release units (default AI)", "[scarlet]Отпустить войска (стандартный ИИ)"), Styles.defaultt, () -> {
                    commander.releaseAll();
                    if (Vars.ui != null) BotToast.show(Loc.tr("Units returned to default control.", "Войска возвращены под стандартное управление."), 2.5f);
                    buildContent();
                }).height(40f).row();
            }
        }).maxHeight(540f).growX().row();
    }
}
