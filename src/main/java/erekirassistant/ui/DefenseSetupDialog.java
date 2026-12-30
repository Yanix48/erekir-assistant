package erekirassistant.ui;

import erekirassistant.i18n.Loc;

import arc.scene.ui.layout.Table;
import erekirassistant.defense.DefensePlanFactory;
import erekirassistant.defense.DefensePlanFactory.DefensePreset;
import erekirassistant.defense.DefensePlanFactory.WallMaterial;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import mindustry.content.Blocks;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;

import java.util.function.BiConsumer;

/** Lets the player choose a defense preset, wall material, turret type, and auto-chokepoint or manual area placement. */
public final class DefenseSetupDialog extends BaseDialog {
    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;
    private final BiConsumer<Block, DefensePreset> onStartDefenseTargetMode;
    private DefensePreset selectedPreset = DefensePreset.FULL_LINE;
    private WallMaterial selectedWall = DefensePlanFactory.preferredWallMaterial();
    private Block selectedTurret = null;

    public DefenseSetupDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        BiConsumer<Block, DefensePreset> onStartDefenseTargetMode
    ) {
        super(Loc.tr("Defense Setup", "Настройка обороны"));
        this.executor = executor;
        this.renderer = renderer;
        this.onStartDefenseTargetMode = onStartDefenseTargetMode;
        addCloseButton();
        closeOnBack();
        buildBody();
    }

    private void buildBody() {
        cont.clear();
        cont.defaults().growX().pad(4f);

        cont.add(Loc.tr("[accent]Defense layout:[white]", "[accent]Вариант рубежа:[white]")).left().row();
        cont.pane(presetBox -> {
            presetBox.defaults().width(440f).height(36f).pad(2f);
            for (DefensePreset preset : DefensePreset.values()) {
                String pTitle = preset.displayTitle();
                String label = selectedPreset == preset ? "[accent]► " + pTitle + "[white]" : pTitle;
                presetBox.button(label, Styles.defaultt, () -> {
                    selectedPreset = preset;
                    buildBody();
                }).row();
            }
        }).maxHeight(140f).growX().row();

        cont.add(Loc.tr("[accent]Wall material:[white]", "[accent]Материал стен:[white]")).left().padTop(4f).row();
        cont.pane(wallBox -> {
            wallBox.defaults().width(440f).pad(2f);
            for (WallMaterial material : WallMaterial.values()) {
                boolean unlocked = material.isUnlocked();
                String prefix = selectedWall == material ? "[accent]► " : "";
                String status = unlocked ? "" : Loc.tr(" [lightgray](locked)[white]", " [lightgray](не открыто)[white]");
                String label = prefix + material.displayTitle() + status + "[white]";
                UiIcons.iconButton(wallBox, material.iconBlock(), label, () -> {
                    selectedWall = material;
                    DefensePlanFactory.setPreferredWallMaterial(material);
                    buildBody();
                });
                wallBox.row();
            }
        }).maxHeight(155f).growX().row();

        cont.add(Loc.tr("[accent]Turret choice:[white]", "[accent]Выбор турели:[white]")).left().padTop(4f).row();
        cont.pane(list -> {
            list.defaults().width(440f).pad(2f);
            String autoLabel = selectedTurret == null
                ? Loc.tr("[accent]► Auto (best by resources)[white]", "[accent]► Авто (лучшая по ресурсам)[white]")
                : Loc.tr("Auto (best by resources)", "Авто (лучшая по ресурсам)");
            UiIcons.iconButton(list, Blocks.breach, autoLabel, () -> {
                selectedTurret = null;
                buildBody();
            });
            list.row();

            addTurretOption(list, Blocks.breach, Loc.tr("Breach (beryllium)", "Брешь (бериллий)"));
            addTurretOption(list, Blocks.diffuse, Loc.tr("Diffuse (graphite)", "Рассеиватель (графит)"));
            addTurretOption(list, Blocks.sublimate, Loc.tr("Sublimate (ozone)", "Сублимат (озон)"));
            addTurretOption(list, Blocks.titan, Loc.tr("Titan (thorium)", "Титан (торий)"));
            addTurretOption(list, Blocks.disperse, Loc.tr("Disperse (tungsten)", "Разброс (вольфрам)"));
            addTurretOption(list, Blocks.afflict, Loc.tr("Afflict (power + heat)", "Кара (энергия + тепло)"));
            addTurretOption(list, Blocks.lustre, Loc.tr("Lustre (power + nitrogen)", "Блеск (энергия + азот)"));
            addTurretOption(list, Blocks.scathe, Loc.tr("Scathe (carbide)", "Скат (карбид)"));
            addTurretOption(list, Blocks.malign, Loc.tr("Malign (power + heat)", "Злоба (энергия + тепло)"));
            addTurretOption(list, Blocks.smite, Loc.tr("Smite (surge alloy)", "Кара небес / Smite (сплав)"));
        }).maxHeight(190f).growX().row();

        cont.add(Loc.tr("[accent]Placement:[white]", "[accent]Размещение:[white]")).left().padTop(4f).row();
        Table actions = new Table();
        actions.defaults().width(440f).height(40f).pad(3f);
        actions.button(Loc.tr("Auto-position (chokepoint toward threat)", "Авто-позиция (узкий проход к угрозе)"), Styles.defaultt, () -> {
            hide();
            DefensePlanFactory.setPreferredWallMaterial(selectedWall);
            AssistantPlan plan = DefensePlanFactory.create(selectedTurret, selectedPreset, selectedWall);
            new PlanPreviewDialog(plan, executor, renderer).show();
        }).row();

        if (onStartDefenseTargetMode != null) {
            actions.button(Loc.tr("Select area on map", "Выбрать область на карте"), Styles.defaultt, () -> {
                hide();
                DefensePlanFactory.setPreferredWallMaterial(selectedWall);
                onStartDefenseTargetMode.accept(selectedTurret, selectedPreset);
            }).row();
        }
        cont.add(actions).left().row();
    }

    private void addTurretOption(Table list, Block turret, String info) {
        if (turret == null) return;
        boolean unlocked = turret.unlockedNow() && turret.environmentBuildable();
        String prefix = selectedTurret == turret ? "[accent]► " : "";
        String status = unlocked ? "" : Loc.tr(" [lightgray](locked)[white]", " [lightgray](не открыто)[white]");
        String label = prefix + info + status;
        UiIcons.iconButton(list, turret, label, () -> {
            selectedTurret = turret;
            buildBody();
        });
        list.row();
    }
}
