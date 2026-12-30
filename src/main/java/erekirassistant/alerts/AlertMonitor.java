package erekirassistant.alerts;

import erekirassistant.ui.BotToast;
import arc.Events;
import arc.util.Time;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.EventType.WaveEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.world.blocks.heat.HeatConsumer;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;

import java.util.ArrayList;
import java.util.List;

/**
 * Monitors threats near the core, destroyed blocks, critical resource shortages,
 * stalled factories, heat deficits, disconnected power consumers, and drill losses.
 */
public final class AlertMonitor {
    private static final float CHECK_INTERVAL_TICKS = 480f; // ~8 seconds
    private static final float THREAT_COOLDOWN_TICKS = 1500f;
    private static final float REBUILD_COOLDOWN_TICKS = 2100f;
    private static final float RESOURCE_COOLDOWN_TICKS = 2700f;
    private static final float INFRA_COOLDOWN_TICKS = 2400f;

    private float checkTimer;
    private float threatCooldown;
    private float rebuildCooldown;
    private float resourceCooldown;
    private float sandCooldown;
    private float neoplasiaCooldown;
    private float factoryCooldown;
    private float heatCooldown;
    private float powerCooldown;
    private float drillLossCooldown;
    private int lastDrillCount = -1;
    private boolean eventsRegistered;

    /** Pure health snapshot evaluator for unit testing without live Mindustry world state. */
    public static List<String> evaluateHealthSnapshot(
        int stalledFactories,
        int heatDeficitCount,
        int unpoweredConsumers,
        int previousDrills,
        int currentDrills
    ) {
        List<String> alerts = new ArrayList<>();
        if (stalledFactories > 0) {
            alerts.add("Остановлено заводов: " + stalledFactories + ".");
        }
        if (heatDeficitCount > 0) {
            alerts.add("Дефицит тепла у блоков: " + heatDeficitCount + ".");
        }
        if (unpoweredConsumers > 0) {
            alerts.add("Разрыв энергосети: обесточено потребителей — " + unpoweredConsumers + ".");
        }
        if (previousDrills > 0 && currentDrills < previousDrills) {
            alerts.add("Потеряно буров: " + (previousDrills - currentDrills) + ".");
        }
        return alerts;
    }

    /** Extended strategic snapshot evaluator covering sand bottlenecks, neoplasia explosion risk, and sector-switch lock. */
    public static List<String> evaluateStrategicAlerts(
        boolean sandBottleneck,
        boolean overloadedDuct,
        boolean neoplasiaDrainBlocked,
        boolean sectorUnderAttack
    ) {
        List<String> alerts = new ArrayList<>();
        if (sandBottleneck) {
            alerts.add("Узкое место: дефицит песка для кремниевых печей — расширьте Cliff Crusher.");
        }
        if (overloadedDuct) {
            alerts.add("Перегрузка конвейера (>15 предм/с) — разделите поток на параллельный Duct.");
        }
        if (neoplasiaDrainBlocked) {
            alerts.add("ОПАСНОСТЬ: у Neoplasia Reactor нет свободного стока неоплазмы — риск взрыва базы!");
        }
        if (sectorUnderAttack) {
            alerts.add("Сектор под атакой — переключение сектора заблокировано до отражения угрозы.");
        }
        return alerts;
    }

    public void registerEvents() {
        if (eventsRegistered) return;
        eventsRegistered = true;
        Events.on(WaveEvent.class, event -> {
            if (Vars.headless || Vars.ui == null || Vars.state == null || !Vars.state.isGame()) return;
            BotToast.show("[accent]Волна " + Vars.state.wave + "[white] началась.", 3.5f);
        });
    }

    public void reset() {
        checkTimer = 0f;
        threatCooldown = 0f;
        rebuildCooldown = 0f;
        resourceCooldown = 0f;
        sandCooldown = 0f;
        neoplasiaCooldown = 0f;
        factoryCooldown = 0f;
        heatCooldown = 0f;
        powerCooldown = 0f;
        drillLossCooldown = 0f;
        lastDrillCount = -1;
    }

    public void update() {
        if (Vars.headless || Vars.ui == null || Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) {
            return;
        }
        if (Vars.player == null) return;

        float dt = Time.delta;
        threatCooldown = Math.max(0f, threatCooldown - dt);
        rebuildCooldown = Math.max(0f, rebuildCooldown - dt);
        resourceCooldown = Math.max(0f, resourceCooldown - dt);
        sandCooldown = Math.max(0f, sandCooldown - dt);
        neoplasiaCooldown = Math.max(0f, neoplasiaCooldown - dt);
        factoryCooldown = Math.max(0f, factoryCooldown - dt);
        heatCooldown = Math.max(0f, heatCooldown - dt);
        powerCooldown = Math.max(0f, powerCooldown - dt);
        drillLossCooldown = Math.max(0f, drillLossCooldown - dt);

        checkTimer += dt;
        if (checkTimer < CHECK_INTERVAL_TICKS) return;
        checkTimer = 0f;

        Team team = Vars.player.team();
        CoreBuild core = team.core();
        if (core == null) return;

        if (threatCooldown <= 0f && hasEnemyNearCore(team, core)) {
            threatCooldown = THREAT_COOLDOWN_TICKS;
            BotToast.show("[scarlet]Угроза у ядра![white] Вражеские юниты рядом с базой.", 4f);
        }

        if (rebuildCooldown <= 0f && !team.data().plans.isEmpty()) {
            rebuildCooldown = REBUILD_COOLDOWN_TICKS;
            BotToast.show(
                "[accent]Разрушено блоков: " + team.data().plans.size
                    + ".[white] Откройте «Ремонт и перестройка» для восстановления.", 4f);
        }

        if (resourceCooldown <= 0f
            && !Vars.state.rules.infiniteResources
            && core.items.get(Items.beryllium) < 20) {
            resourceCooldown = RESOURCE_COOLDOWN_TICKS;
            BotToast.show("[accent]Мало бериллия в ядре (< 20).[white] Проверьте добычу.", 4f);
        }
        if (neoplasiaCooldown <= 0f && team.data() != null && team.data().buildings != null && Vars.world != null) {
            boolean neoplasiaBlocked = false;
            for (Building b : team.data().buildings) {
                if (b == null || b.dead || b.block != mindustry.content.Blocks.neoplasiaReactor) continue;
                float neo = b.liquids != null ? b.liquids.get(mindustry.content.Liquids.neoplasm) : 0f;
                if (b.block.liquidCapacity > 0f && neo > b.block.liquidCapacity * 0.5f) {
                    neoplasiaBlocked = true;
                    break;
                }
            }
            if (neoplasiaBlocked) {
                neoplasiaCooldown = RESOURCE_COOLDOWN_TICKS;
                BotToast.show("[scarlet]Опасность взрыва Neoplasia Reactor![white] Отведите неоплазму.", 5f);
            }
        }
        if (sandCooldown <= 0f) {
            boolean sandBottleneck = MiningPlanFactory.detectSandBottleneck(team);
            List<String> strategic = evaluateStrategicAlerts(sandBottleneck, false, false, false);
            if (!strategic.isEmpty()) {
                sandCooldown = RESOURCE_COOLDOWN_TICKS;
                BotToast.show("[accent]" + strategic.get(0) + "[white]", 4.5f);
            }
        }

        if (team.data() == null) return;
        int stalledFactories = 0;
        int heatDeficit = 0;
        int unpowered = 0;
        int drills = 0;

        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (b.block instanceof Drill || b.block instanceof BeamDrill || b.block instanceof WallCrafter) {
                drills++;
            }
            if (b.enabled && b.efficiency <= 0.01f) {
                if (b instanceof GenericCrafterBuild gcb) {
                    boolean outputFull = false;
                    if (core != null && gcb.block instanceof mindustry.world.blocks.production.GenericCrafter gc
                        && gc.outputItem != null && core.items != null
                        && core.items.get(gc.outputItem.item) >= core.storageCapacity) {
                        outputFull = true;
                    }
                    if (!outputFull) stalledFactories++;
                } else if (b instanceof UnitFactoryBuild uf && uf.currentPlan != -1) {
                    stalledFactories++;
                } else if (b instanceof ReconstructorBuild rb && rb.constructing()) {
                    stalledFactories++;
                }
            }
            if (b.enabled && b instanceof HeatConsumer hc && hc.heatRequirement() > 0.01f) {
                float actualHeat = 0f;
                float[] sides = hc.sideHeat();
                if (sides != null) {
                    for (float sh : sides) actualHeat += sh;
                }
                if (actualHeat < hc.heatRequirement() * 0.8f) {
                    heatDeficit++;
                }
            }
            if (b.enabled && b.block.hasPower && b.block.consPower != null && b.power != null) {
                if (b.power.graph == null || b.power.graph.getPowerProduced() <= 0.001f || b.power.status < 0.25f) {
                    unpowered++;
                }
            }
        }

        List<String> snapshotAlerts = evaluateHealthSnapshot(stalledFactories, heatDeficit, unpowered, lastDrillCount, drills);
        if (factoryCooldown <= 0f && stalledFactories > 0) {
            factoryCooldown = INFRA_COOLDOWN_TICKS;
            BotToast.show("[accent]" + snapshotAlerts.get(0) + "[white] Проверьте сырьё или вывод.", 4f);
        }
        if (heatCooldown <= 0f && heatDeficit > 0) {
            heatCooldown = INFRA_COOLDOWN_TICKS;
            BotToast.show("[accent]Дефицит тепла у блоков: " + heatDeficit + ".[white] Проверьте нагреватели.", 4f);
        }
        if (powerCooldown <= 0f && unpowered > 0) {
            powerCooldown = INFRA_COOLDOWN_TICKS;
            BotToast.show("[scarlet]Разрыв энергосети:[white] обесточено потребителей — " + unpowered + ".", 4f);
        }
        if (drillLossCooldown <= 0f) {
            if (lastDrillCount > 0 && drills < lastDrillCount) {
                drillLossCooldown = INFRA_COOLDOWN_TICKS;
                BotToast.show("[scarlet]Потеряно буров: " + (lastDrillCount - drills) + ".[white] Проверьте защиту рудников.", 4f);
            }
            lastDrillCount = drills;
        } else if (lastDrillCount < 0 || drills > lastDrillCount) {
            lastDrillCount = drills;
        }
    }

    private static boolean hasEnemyNearCore(Team team, CoreBuild core) {
        if (Groups.unit == null || team.data() == null) return false;
        float maxDst = 28f * Vars.tilesize;
        float maxDst2 = maxDst * maxDst;
        for (Unit u : Groups.unit) {
            if (u == null || u.dead || u.team == Team.derelict || u.team == team) continue;
            if (u.inFogTo(team) || !FogHelper.isVisibleWorld(team, u.x, u.y)) continue;
            for (CoreBuild c : team.data().cores) {
                float dx = u.x - c.x;
                float dy = u.y - c.y;
                if (dx * dx + dy * dy <= maxDst2) return true;
            }
        }
        return false;
    }
}
