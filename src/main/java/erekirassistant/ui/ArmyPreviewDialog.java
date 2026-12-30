package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import mindustry.ui.dialogs.BaseDialog;

import erekirassistant.army.ArmyCommander;
import erekirassistant.army.ThreatMap;
import erekirassistant.army.UnitRole;
import mindustry.Vars;
import mindustry.ui.Styles;

import java.util.Map;

/** Confirmation dialog for an army formation preview before issuing the order. */
public final class ArmyPreviewDialog extends BaseDialog {
    private final ArmyCommander commander;
    private final ArmyCommander.ArmyPreview preview;
    private final Runnable onReselectPoint;
    private boolean orderConfirmed;

    public ArmyPreviewDialog(
        ArmyCommander commander,
        ArmyCommander.ArmyPreview preview,
        Runnable onReselectPoint
    ) {
        super(Loc.tr("Army Formation Preview", "Превью построения войск"));
        this.commander = commander;
        this.preview = preview;
        this.onReselectPoint = onReselectPoint;
        commander.setPreview(preview);
        closeOnBack();
        hidden(() -> {
            if (!orderConfirmed) {
                commander.clearPreview();
            }
        });
        buildContent();
    }

    private void buildContent() {
        cont.clear();
        cont.defaults().width(420f).pad(4f);

        cont.add("[accent]" + preview.formation().title).left().wrap().row();
        cont.add("[lightgray]" + preview.formation().tacticalTip).left().wrap().row();

        StringBuilder roles = new StringBuilder();
        for (Map.Entry<UnitRole, Integer> entry : preview.roleCounts().entrySet()) {
            if (entry.getValue() > 0) {
                roles.append("\n• ").append(entry.getKey().label).append(": [accent]").append(entry.getValue()).append("[white]");
            }
        }
        if (preview.totalUnits() == 0) {
            cont.add(Loc.tr("[scarlet]No combat units available for formation.", "[scarlet]Нет свободных боевых юнитов для построения.")).left().wrap().row();
        } else {
            cont.add(Loc.tr("Squad composition (", "Состав отряда (") + preview.totalUnits() + "):" + roles).left().wrap().row();
        }

        if (preview.vanguardCount() > 0) {
            cont.add(Loc.tr("[lime]Scout vanguard: [white]" + preview.vanguardCount() + " ship(s) will fly ahead to clear fog of war.", "[lime]Авангард разведки: [white]" + preview.vanguardCount() + " корабль(я) пойдут впереди для снятия тумана войны.")).left().wrap().row();
        }

        if (preview.targetInFog()) {
            cont.add(Loc.tr("[orange]Target in fog of war:[white] ground units will hold at the visibility edge until scouts reveal the path.", "[orange]Цель в тумане войны:[white] танки и мехи остановятся на границе видимости, пока разведка не откроет путь.")).left().wrap().row();
        }

        int nearbyTurrets = 0;
        for (ThreatMap.TurretThreat t : preview.visibleTurrets()) {
            float dx = t.x() - preview.anchorX();
            float dy = t.y() - preview.anchorY();
            if (dx * dx + dy * dy <= (t.range() + 180f) * (t.range() + 180f)) {
                nearbyTurrets++;
            }
        }
        if (nearbyTurrets > 0) {
            cont.add(Loc.tr("[scarlet]Visible turrets nearby: [white]" + nearbyTurrets + " (red circles on map).", "[scarlet]Видимые турели в зоне: [white]" + nearbyTurrets + " (красные круги на карте).")).left().wrap().row();
        }

        buttons.clear();
        buttons.defaults().height(46f).pad(4f);
        buttons.button(Loc.tr("Cancel", "Отмена"), Styles.defaultt, () -> {
            commander.clearPreview();
            hide();
        }).width(120f);

        if (onReselectPoint != null) {
            buttons.button(Loc.tr("Change point", "Другая точка"), Styles.defaultt, () -> {
                commander.clearPreview();
                hide();
                onReselectPoint.run();
            }).width(140f);
        }

        if (preview.totalUnits() > 0) {
            buttons.button(Loc.tr("Move squad", "Вести войска"), Styles.defaultt, () -> {
                if (Vars.player != null && Vars.state != null && Vars.state.isGame()) {
                    orderConfirmed = true;
                    commander.executeOrder(Vars.player.team(), preview);
                    if (Vars.ui != null) {
                        BotToast.show(Loc.tr("Order issued: ", "Приказ отдан: ") + preview.formation().title, 3f);
                    }
                }
                hide();
            }).width(160f);
        }
    }
}
