package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import arc.scene.ui.layout.Table;
import erekirassistant.logistics.PowerFarmPlanFactory;
import erekirassistant.logistics.PowerFarmPlanFactory.PowerFarmMode;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import mindustry.content.Blocks;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;

/** Lets the player choose an Erekir compact power farm layout and generator count. */
public final class PowerSetupDialog extends BaseDialog {
    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;
    private int generatorCount = 2;

    public PowerSetupDialog(PlanExecutor executor, PlanPreviewRenderer renderer) {
        super(Loc.tr("Erekir Power Farms", "Энергофермы Эрекира"));
        this.executor = executor;
        this.renderer = renderer;
        addCloseButton();
        closeOnBack();
        buildBody();
    }

    private void buildBody() {
        cont.clear();
        cont.defaults().growX().pad(4f);

        cont.add(Loc.tr("[accent]Generators per farm:[white]", "[accent]Генераторов в ферме:[white]")).left().row();
        Table countRow = new Table();
        countRow.defaults().width(76f).height(38f).pad(3f);
        for (int c : new int[]{1, 2, 3, 4}) {
            String label = generatorCount == c ? "[accent]" + c + "[white]" : String.valueOf(c);
            countRow.button(label, Styles.defaultt, () -> {
                generatorCount = c;
                buildBody();
            });
        }
        cont.add(countRow).left().row();

        cont.add(Loc.tr("[accent]Power farm type:[white]", "[accent]Тип энергофермы:[white]")).left().padTop(6f).row();
        Table list = new Table();
        list.defaults().width(440f).pad(3f);
        for (PowerFarmMode mode : PowerFarmMode.values()) {
            Block iconBlock = switch (mode) {
                case ARKY_SLAG -> Blocks.pyrolysisGenerator;
                case ARKY_OZONE -> Blocks.chemicalCombustionChamber;
                case STEAM_VENTS, AUTO -> Blocks.turbineCondenser;
            };
            UiIcons.iconButton(list, iconBlock, mode.displayTitle(), () -> {
                hide();
                AssistantPlan plan = PowerFarmPlanFactory.create(mode, generatorCount);
                new PlanPreviewDialog(plan, executor, renderer).show();
            });
            list.row();
        }
        cont.add(list).left().row();
    }
}
