package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import mindustry.ui.dialogs.BaseDialog;

import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.units.UnitProductionPlanFactory;
import erekirassistant.units.UnitProductionPlanFactory.UnitOption;

/** Lets the player choose which Erekir combat unit type (T1-T5) to produce before previewing the plan. */
public final class UnitProductionDialog extends BaseDialog {
    public UnitProductionDialog(PlanExecutor executor, PlanPreviewRenderer renderer) {
        super(Loc.tr("Select Combat Unit (T1-T5)", "Выбор боевой единицы (Т1–Т5)"));
        addCloseButton();
        closeOnBack();

        cont.defaults().width(420f).pad(4f);
        cont.add(Loc.tr("Choose a unit type to build its factory chain and supply lines:", "Выберите тип юнита для постройки фабрики и подводки:")).left().wrap().row();

        cont.pane(list -> {
            list.defaults().width(420f).pad(3f);
            for (UnitOption option : UnitProductionPlanFactory.options()) {
                boolean unlocked = option.factory().unlockedNow() && option.unit().unlockedNow();
                String label = option.unit().localizedName
                    + " — " + option.roleLabel()
                    + (unlocked ? "" : Loc.tr(" [scarlet](locked)[white]", " [scarlet](закрыто)[white]"));

                UiIcons.iconButton(list, option.unit(), label, () -> {
                    hide();
                    AssistantPlan plan = UnitProductionPlanFactory.create(option);
                    new PlanPreviewDialog(plan, executor, renderer).show();
                });
                list.row();
            }
        }).maxHeight(480f).row();
    }
}
