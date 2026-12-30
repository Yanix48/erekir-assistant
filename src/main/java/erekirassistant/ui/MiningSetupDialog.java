package erekirassistant.ui;

import arc.scene.ui.layout.Table;
import erekirassistant.i18n.Loc;
import erekirassistant.mining.DepositScanner;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.production.IndustryClusterPlanner;
import erekirassistant.mining.OreDeposit;
import erekirassistant.mining.WorldTerrain;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lets the player choose any Erekir raw or crafted resource to develop, drill count, and auto-connect. */
public final class MiningSetupDialog extends BaseDialog {
    private final PlanExecutor executor;
    private final PlanPreviewRenderer renderer;
    @FunctionalInterface
    public interface IndustryTargetStarter { void start(Item item, int maxDrills, boolean autoConnect, int factoryCount); }
    private final java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode;
    private final IndustryTargetStarter onStartIndustryTargetMode;
    private final java.util.function.BiConsumer<Integer, Boolean> onStartSandTargetMode;
    private int maxDrills = 3;
    private int factoryCount = 2;
    private boolean pickFactoryLocation = false;
    private boolean autoConnect = true;

    public MiningSetupDialog(PlanExecutor executor, PlanPreviewRenderer renderer) {
        this(executor, renderer, null);
    }

    public MiningSetupDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode
    ) {
        this(executor, renderer, onStartMiningTargetMode, null);
    }

    public MiningSetupDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode,
        IndustryTargetStarter onStartIndustryTargetMode
    ) {
        this(executor, renderer, onStartMiningTargetMode, onStartIndustryTargetMode, null);
    }

    public MiningSetupDialog(
        PlanExecutor executor,
        PlanPreviewRenderer renderer,
        java.util.function.BiConsumer<Integer, Boolean> onStartMiningTargetMode,
        IndustryTargetStarter onStartIndustryTargetMode,
        java.util.function.BiConsumer<Integer, Boolean> onStartSandTargetMode
    ) {
        super(Loc.tr("Resource Development Setup", "Настройка развития ресурсов"));
        this.executor = executor;
        this.renderer = renderer;
        this.onStartMiningTargetMode = onStartMiningTargetMode;
        this.onStartIndustryTargetMode = onStartIndustryTargetMode;
        this.onStartSandTargetMode = onStartSandTargetMode;
        addCloseButton();
        closeOnBack();
        buildBody();
    }

    private void buildBody() {
        cont.clear();
        cont.defaults().growX().pad(4f);

        cont.add(Loc.tr("Drills per plan:", "Количество буров в плане:")).left().row();
        Table countRow = new Table();
        countRow.defaults().width(68f).height(38f).pad(3f);
        for (int count : new int[]{1, 2, 3, 5, 8, 25}) {
            String text = count == 25 ? Loc.tr("Max", "Макс") : String.valueOf(count);
            String label = maxDrills == count ? "[accent]" + text + "[white]" : text;
            countRow.button(label, Styles.defaultt, () -> {
                maxDrills = count;
                buildBody();
            });
        }
        cont.add(countRow).left().row();

        String connectLabel = autoConnect
            ? Loc.tr("Auto-connect to core/factory (ducts & power): [lime]ON[white]", "Подключать к ядру/заводу (дакты и энергия): [lime]ВКЛ[white]")
            : Loc.tr("Auto-connect to core/factory (ducts & power): [lightgray]OFF[white]", "Подключать к ядру/заводу (дакты и энергия): [lightgray]ВЫКЛ[white]");
        cont.button(connectLabel, Styles.defaultt, () -> {
            autoConnect = !autoConnect;
            buildBody();
        }).height(40f).row();

        boolean optOn = MiningPlanFactory.isOptimizerEnabled();
        String optLabel = optOn
            ? Loc.tr("Layout Optimizer (best variant): [lime]ON[white]", "Перебор вариантов (поиск лучшего): [lime]ВКЛ[white]")
            : Loc.tr("Layout Optimizer (best variant): [lightgray]OFF[white]", "Перебор вариантов (поиск лучшего): [lightgray]ВЫКЛ[white]");
        cont.button(optLabel, Styles.defaultt, () -> {
            MiningPlanFactory.toggleOptimizer();
            buildBody();
        }).height(40f).row();

        String activePreset = MiningPlanFactory.getActiveDrillPreset();
        cont.add(Loc.tr("Drills allowed:", "Какие буры использовать:")).left().row();
        Table presetRow = new Table();
        presetRow.defaults().height(34f).pad(2f).growX();
        presetRow.button(
            "basic".equals(activePreset) ? Loc.tr("[lime]Basic (eco)[white]", "[lime]Базовые (эконом)[white]") : Loc.tr("Basic (eco)", "Базовые (эконом)"),
            Styles.defaultt, () -> { MiningPlanFactory.applyDrillPresetBasic(); buildBody(); }
        );
        presetRow.button(
            "all".equals(activePreset) ? Loc.tr("[accent]Auto (all)[white]", "[accent]Авто (все)[white]") : Loc.tr("Auto (all)", "Авто (все)"),
            Styles.defaultt, () -> { MiningPlanFactory.applyDrillPresetAll(); buildBody(); }
        );
        presetRow.button(
            "top".equals(activePreset) ? Loc.tr("[orange]Top (large)[white]", "[orange]Топ (крупные)[white]") : Loc.tr("Top (large)", "Топ (крупные)"),
            Styles.defaultt, () -> { MiningPlanFactory.applyDrillPresetTop(); buildBody(); }
        );
        cont.add(presetRow).growX().row();

        Table drillRow = new Table();
        drillRow.defaults().height(32f).pad(2f).growX();
        addDrillToggle(drillRow, Blocks.plasmaBore, "Plasma");
        addDrillToggle(drillRow, Blocks.largePlasmaBore, "L.Plasma");
        addDrillToggle(drillRow, Blocks.cliffCrusher, "Crusher");
        drillRow.row();
        addDrillToggle(drillRow, Blocks.largeCliffCrusher, "L.Crusher");
        addDrillToggle(drillRow, Blocks.impactDrill, "Impact");
        addDrillToggle(drillRow, Blocks.eruptionDrill, "Eruption");
        cont.add(drillRow).growX().row();

        Team team = Vars.player != null ? Vars.player.team() : null;
        Map<Item, Integer> depositCounts = new LinkedHashMap<>();
        int totalDeposits = 0;
        if (team != null && Vars.world != null) {
            WorldTerrain terrain = new WorldTerrain(team, Set.of());
            List<OreDeposit> deps = DepositScanner.scan(terrain);
            for (OreDeposit dep : deps) {
                if (dep.freeCount(terrain) <= 0) continue;
                Item item = WorldTerrain.itemFromId(dep.ore());
                if (item != null) {
                    depositCounts.merge(item, 1, Integer::sum);
                    totalDeposits++;
                }
            }
        }

        final int totalFree = totalDeposits;
        cont.pane(list -> {
            list.defaults().width(430f).pad(3f);

            String presetBadge = switch (activePreset) {
                case "basic" -> Loc.tr(" · Basic", " · Базовые");
                case "top" -> Loc.tr(" · Top", " · Топ");
                case "custom" -> Loc.tr(" · Custom", " · Свой набор");
                default -> Loc.tr(" · Auto", " · Авто");
            };
            UiIcons.iconButton(list, Blocks.plasmaBore, Loc.tr("All available resources (", "Все доступные ресурсы (") + totalFree + Loc.tr(" dep.", " мест.") + presetBadge + ")", () -> {
                hide();
                AssistantPlan plan = MiningPlanFactory.create(null, maxDrills, autoConnect);
                new PlanPreviewDialog(plan, executor, renderer).show();
            });
            list.row();

            if (onStartMiningTargetMode != null) {
                UiIcons.iconButton(list, Blocks.impactDrill, Loc.tr("Select ore vein on map", "Указать жилу на карте"), () -> {
                    hide();
                    onStartMiningTargetMode.accept(maxDrills, autoConnect);
                });
                list.row();
            }

            if (onStartSandTargetMode != null) {
                UiIcons.iconButton(list, Blocks.cliffCrusher, Loc.tr("Select sand wall (split across furnaces)", "Указать песок на карте (поровну к печкам)"), () -> {
                    hide();
                    onStartSandTargetMode.accept(maxDrills, autoConnect);
                });
                list.row();
            }

            UiIcons.iconButton(list, Blocks.eruptionDrill, Loc.tr("Upgrade older drills", "Модернизировать старые буры"), () -> {
                hide();
                AssistantPlan plan = MiningPlanFactory.createUpgradePlan();
                new PlanPreviewDialog(plan, executor, renderer).show();
            });
            list.row();

            list.add(Loc.tr("[accent]Ore mining (shared trunk per deposit):[white]", "[accent]Добыча руд (единая сеть на месторождение):[white]")).height(28f).left().row();
            addOreButton(list, Items.beryllium, Loc.tr("Beryllium", "Бериллий"), depositCounts);
            addOreButton(list, Items.graphite, Loc.tr("Graphite", "Графит"), depositCounts);
            addOreButton(list, Items.tungsten, Loc.tr("Tungsten", "Вольфрам"), depositCounts);
            addOreButton(list, Items.thorium, Loc.tr("Thorium", "Торий"), depositCounts);
            addOreButton(list, Items.sand, Loc.tr("Sand (to furnace / phase)", "Песок (в печь / фазу)"), depositCounts);

            list.add(Loc.tr("[accent]Erekir material production (factory cluster):[white]", "[accent]Производство материалов Эрекира (система печек/заводов):[white]")).height(28f).left().row();
            Table fCountRow = new Table();
            fCountRow.add(Loc.tr("Factories in cluster: ", "Печей в системе: ")).left().padRight(6f);
            for (int fc : new int[]{1, 2, 3, 4}) {
                String fl = factoryCount == fc ? "[accent]" + fc + "[white]" : String.valueOf(fc);
                fCountRow.button(fl, Styles.defaultt, () -> {
                    factoryCount = fc;
                    buildBody();
                }).size(54f, 34f).pad(2f);
            }
            list.add(fCountRow).left().row();
            if (onStartIndustryTargetMode != null) {
                String locLabel = pickFactoryLocation
                    ? Loc.tr("Factory location: [lime]Pick on map[white]", "Место для печек/заводов: [lime]Указать на карте[white]")
                    : Loc.tr("Factory location: [lightgray]Auto[white]", "Место для печек/заводов: [lightgray]Авто[white]");
                list.button(locLabel, Styles.defaultt, () -> {
                    pickFactoryLocation = !pickFactoryLocation;
                    buildBody();
                }).height(36f).row();
            }
            addIndustryButton(list, Items.silicon, Blocks.siliconArcFurnace, Loc.tr("Silicon (sand + graphite)", "Кремний (песок + графит)"));
            addIndustryButton(list, Items.oxide, Blocks.oxidationChamber, Loc.tr("Oxide (beryllium + ozone)", "Оксид (бериллий + озон)"));
            addIndustryButton(list, Items.carbide, Blocks.carbideCrucible, Loc.tr("Carbide (tungsten + graphite)", "Карбид (вольфрам + графит)"));
            addIndustryButton(list, Items.surgeAlloy, Blocks.surgeCrucible, Loc.tr("Surge Alloy (silicon + slag)", "Импульсный сплав (кремний + шлак)"));
            addIndustryButton(list, Items.phaseFabric, Blocks.phaseSynthesizer, Loc.tr("Phase Fabric (thorium + sand + ozone)", "Фазовая ткань (торий + песок + озон)"));
        }).maxHeight(430f).growX().row();
    }

    private void addDrillToggle(Table row, Block block, String shortName) {
        boolean on = MiningPlanFactory.isDrillEnabled(block);
        String color = on ? "[lime]" : "[lightgray]";
        String state = on ? Loc.tr("ON", "ВКЛ") : Loc.tr("OFF", "ВЫКЛ");
        row.button(color + shortName + " · " + state + "[white]", Styles.defaultt, () -> {
            MiningPlanFactory.toggleDrill(block.name);
            buildBody();
        });
    }

    private void addOreButton(Table list, Item item, String title, Map<Item, Integer> depositCounts) {
        int patches = depositCounts.getOrDefault(item, 0);
        String suffix = patches > 0 ? Loc.tr(" [lime](" + patches + " dep.)[white]", " [lime](" + patches + " мест.)[white]") : Loc.tr(" [lightgray](none revealed)[white]", " [lightgray](нет открытых)[white]");
        UiIcons.iconButton(list, item, Loc.tr("Mine: ", "Добыча: ") + title + suffix, () -> {
            hide();
            AssistantPlan plan = MiningPlanFactory.create(item, maxDrills, autoConnect);
            new PlanPreviewDialog(plan, executor, renderer).show();
        });
        list.row();
    }

    private void addIndustryButton(Table list, Item item, Block factory, String title) {
        boolean ready = factory != null && factory.unlockedNow() && factory.environmentBuildable();
        String suffix = ready ? "" : Loc.tr(" [lightgray](locked)[white]", " [lightgray](не открыто)[white]");
        UiIcons.iconButton(list, item, Loc.tr("Factory: ", "Завод: ") + title + suffix, () -> {
            hide();
            if (pickFactoryLocation && onStartIndustryTargetMode != null) {
                onStartIndustryTargetMode.start(item, maxDrills, autoConnect, factoryCount);
            } else {
                AssistantPlan plan = IndustryClusterPlanner.createPlan(item, maxDrills, autoConnect, factoryCount, -1, -1);
                new PlanPreviewDialog(plan, executor, renderer).show();
            }
        });
        list.row();
    }
}
