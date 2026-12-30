package erekirassistant.autopilot;

import erekirassistant.ui.BotToast;
import arc.math.Mathf;
import arc.util.Time;
import erekirassistant.army.ArmyCommander;
import erekirassistant.army.FormationType;
import erekirassistant.army.ThreatMap;
import erekirassistant.army.UnitFilter;
import erekirassistant.army.UnitRole;
import erekirassistant.defense.DefensePlanFactory;
import erekirassistant.maintenance.RepairPlanFactory;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.production.IndustryClusterPlanner;
import erekirassistant.mining.OreScanner;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.recon.ReconPlanFactory;
import erekirassistant.sector.FogHelper;
import erekirassistant.sector.SectorContext;
import erekirassistant.units.UnitProductionPlanFactory;
import erekirassistant.units.UnitProductionPlanFactory.UnitOption;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.EnumMap;
import java.util.List;

/** 4-phase Erekir sector autopilot with automatic troop formation deployment. */
public final class AutopilotController {
    private static final float CHECK_INTERVAL_TICKS = 360f; // ~6 seconds

    private final PlanExecutor executor;
    private final ArmyCommander armyCommander;
    private boolean enabled;
    private float timer;
    private int phase = 1;

    public AutopilotController(PlanExecutor executor, ArmyCommander armyCommander) {
        this.executor = executor;
        this.armyCommander = armyCommander;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Returns true when the player should batch-plan on pause because wave timers are tight. */
    public static boolean shouldUsePauseBatchPlanning(boolean isPaused, boolean wavesEnabled, double secondsToWave) {
        return isPaused && wavesEnabled && secondsToWave >= 0.0;
    }

    public int currentPhase() {
        return phase;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (enabled && executor != null) executor.consumePartialFailure();
        this.timer = 0f;
        if (Vars.ui != null) {
            BotToast.show(enabled
                ? "Автопилот включён (Фаза " + phase + "): бот будет развивать и защищать базу."
                : "Автопилот выключен.", 3.5f);
        }
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public void reset() {
        enabled = false;
        timer = 0f;
        phase = 1;
    }

    /** Called when an enemy core is destroyed so newly opened territory is scanned immediately. */
    public void onMapExpanded() {
        erekirassistant.planning.PerformanceCache.invalidateAll();
        timer = CHECK_INTERVAL_TICKS;
    }

    public void update() {
        if (!enabled || Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) return;
        if (executor == null || executor.isRunning() || Vars.player == null) return;
        if (executor.consumePartialFailure()) {
            timer = -CHECK_INTERVAL_TICKS * 2f;
            if (Vars.ui != null) {
                BotToast.show("Автопилот: предыдущий план выполнен частично, пауза перед следующим шагом.", 4f);
            }
            return;
        }

        timer += Time.delta;
        if (timer < CHECK_INTERVAL_TICKS) return;
        timer = 0f;

        Team team = Vars.player.team();
        CoreBuild core = team.core();
        if (core == null) return;

        SectorContext ctx = SectorContext.capture(team);
        manageAutopilotArmy(team, core, ctx);

        // Always prioritize rebuilding destroyed structures first
        if (!team.data().plans.isEmpty()) {
            AssistantPlan repair = pickExecutable(RepairPlanFactory.create());
            if (repair != null) {
                executor.start(repair);
                return;
            }
        }

        updatePhase(team, core);

        // If fog is enabled and we lack free ores, try expanding vision with Radar first
        if (ctx.fogEnabled && FogHelper.isFogEnabled() && countDrills(team) < 2 && OreScanner.scan().isEmpty()) {
            AssistantPlan radar = pickExecutable(ReconPlanFactory.create());
            if (radar != null && !radar.steps().isEmpty() && radar.status() == erekirassistant.planning.PlanStatus.WAITING_FOR_CONFIRMATION) {
                executor.start(radar);
                return;
            }
        }

        switch (phase) {
            case 1 -> runPhase1Start(team);
            case 2 -> runPhase2SiliconAndT1(team);
            case 3 -> runPhase3Midgame(team);
            case 4 -> runPhase4LateT2(team);
            default -> runPhase5EndgameT3ToT5(team);
        }
    }

    private void manageAutopilotArmy(Team team, CoreBuild core, SectorContext ctx) {
        if (armyCommander == null || armyCommander.isManualOrder()) return;
        List<Unit> combat = armyCommander.collectCombatUnits(team, UnitFilter.ALL);
        if (combat.size() < 4) return;

        if (ctx.attackMode) {
            float[] threat = ThreatMap.nearestVisibleThreat(team, core.x, core.y);
            if (threat != null) {
                EnumMap<UnitRole, Integer> counts = armyCommander.countByRole(combat);
                FormationType formation = counts.getOrDefault(UnitRole.AIR_SIEGE, 0) > 0
                    ? FormationType.SIEGE_KITE
                    : FormationType.LINE_PHALANX;
                float angle = Mathf.atan2(threat[1] - core.y, threat[0] - core.x);
                float standOff = formation == FormationType.SIEGE_KITE ? 220f : 140f;
                float maxW = Vars.world != null ? Vars.world.unitWidth() - Vars.tilesize : 4000f;
                float maxH = Vars.world != null ? Vars.world.unitHeight() - Vars.tilesize : 4000f;
                float tx = Mathf.clamp(threat[0] - Mathf.cos(angle) * standOff, Vars.tilesize, Math.max(Vars.tilesize, maxW));
                float ty = Mathf.clamp(threat[1] - Mathf.sin(angle) * standOff, Vars.tilesize, Math.max(Vars.tilesize, maxH));
                armyCommander.issueAutopilotOrder(team, formation, tx, ty);
                return;
            }
        }

        float[] choke = armyCommander.findNearestChokepointWorld(team);
        if (choke != null) {
            armyCommander.issueAutopilotOrder(team, FormationType.PATROL_INTERCEPT, choke[0], choke[1]);
        }
    }

    private void updatePhase(Team team, CoreBuild core) {
        int drills = countDrills(team);
        int turrets = countTurrets(team);
        boolean hasT1 = team.data().getCount(Blocks.tankFabricator) > 0
            || team.data().getCount(Blocks.shipFabricator) > 0
            || team.data().getCount(Blocks.mechFabricator) > 0;
        boolean hasT2 = team.data().getCount(Blocks.tankRefabricator) > 0
            || team.data().getCount(Blocks.shipRefabricator) > 0
            || team.data().getCount(Blocks.mechRefabricator) > 0;

        boolean combatSector = Vars.state.rules.waves || Vars.state.rules.attackMode;
        boolean canBuildT1 = Blocks.tankFabricator.unlockedNow()
            || Blocks.shipFabricator.unlockedNow()
            || Blocks.mechFabricator.unlockedNow();
        boolean canBuildT2 = Blocks.tankRefabricator.unlockedNow()
            || Blocks.shipRefabricator.unlockedNow()
            || Blocks.mechRefabricator.unlockedNow();
        if (drills < 2 || (combatSector && turrets < 1)) {
            phase = 1;
        } else if ((!hasT1 && canBuildT1) || (core.items.get(Items.silicon) < 60 && Blocks.siliconArcFurnace.unlockedNow())) {
            phase = 2;
        } else if (drills < 4 || (combatSector && turrets < 2)) {
            phase = 3;
        } else if (!hasT2 && canBuildT2) {
            phase = 4;
        } else {
            phase = 5;
        }
    }

    private void runPhase1Start(Team team) {
        if (countDrills(team) < 2) {
            AssistantPlan mining = pickExecutable(MiningPlanFactory.create(null, 2, true));
            if (mining != null) {
                executor.start(mining);
                return;
            }
        }
        if (countTurrets(team) < 1 && (Vars.state.rules.waves || Vars.state.rules.attackMode)) {
            AssistantPlan defense = pickExecutable(DefensePlanFactory.create());
            if (defense != null) executor.start(defense);
        }
    }

    private void runPhase2SiliconAndT1(Team team) {
        CoreBuild core = team.core();
        if (core != null && core.items.get(Items.silicon) < 60 && Blocks.siliconArcFurnace.unlockedNow()) {
            if (erekirassistant.logistics.PowerAuditor.needsMorePower(team, 2.0f)) {
                AssistantPlan pwr = pickExecutable(erekirassistant.logistics.PowerFarmPlanFactory.create(erekirassistant.logistics.PowerFarmPlanFactory.PowerFarmMode.AUTO, 2));
                if (pwr != null) {
                    executor.start(pwr);
                    return;
                }
            }
            if (team.data().getCount(Blocks.siliconArcFurnace) == 0) {
                AssistantPlan silicon = pickExecutable(IndustryClusterPlanner.createPlan(Items.silicon, 2, true, 2, -1, -1));
                if (silicon != null) {
                    executor.start(silicon);
                    return;
                }
            } else if (MiningPlanFactory.detectSandBottleneck(team)) {
                AssistantPlan sand = pickExecutable(MiningPlanFactory.create(Items.sand, 2, true));
                if (sand != null) {
                    executor.start(sand);
                    return;
                }
            }
        }
        if (team.data().getCount(Blocks.tankFabricator) == 0 && Blocks.tankFabricator.unlockedNow()
            && !UnitProductionPlanFactory.options().isEmpty()) {
            UnitOption stell = UnitProductionPlanFactory.options().get(0);
            AssistantPlan prod = pickExecutable(UnitProductionPlanFactory.create(stell));
            if (prod != null) {
                executor.start(prod);
                return;
            }
        }
        if (countDrills(team) < 4) {
            AssistantPlan mining = pickExecutable(MiningPlanFactory.create(Items.graphite, 2, true));
            if (mining != null) executor.start(mining);
        }
    }

    private void runPhase3Midgame(Team team) {
        if (countTurrets(team) < 2 && (Vars.state.rules.waves || Vars.state.rules.attackMode)) {
            AssistantPlan defense = pickExecutable(DefensePlanFactory.create());
            if (defense != null) {
                executor.start(defense);
                return;
            }
        }
        AssistantPlan tungsten = pickExecutable(MiningPlanFactory.create(Items.tungsten, 2, true));
        if (tungsten != null) {
            executor.start(tungsten);
            return;
        }
        AssistantPlan general = pickExecutable(MiningPlanFactory.create(null, 2, true));
        if (general != null) executor.start(general);
    }

    private void runPhase4LateT2(Team team) {
        if (Blocks.tankRefabricator.unlockedNow() && team.data().getCount(Blocks.tankRefabricator) == 0) {
            for (UnitOption opt : UnitProductionPlanFactory.options()) {
                if (opt.factory() == Blocks.tankRefabricator) {
                    AssistantPlan prod = pickExecutable(UnitProductionPlanFactory.create(opt));
                    if (prod != null) {
                        executor.start(prod);
                        return;
                    }
                }
            }
        }
        if (team.core() == null || team.core().items.get(Items.thorium) < 60) {
            AssistantPlan thorium = pickExecutable(MiningPlanFactory.create(Items.thorium, 1, true));
            if (thorium != null) executor.start(thorium);
        }
    }

    private void runPhase5EndgameT3ToT5(Team team) {
        if (countTurrets(team) < 4 && (Vars.state.rules.waves || Vars.state.rules.attackMode)) {
            AssistantPlan defense = pickExecutable(DefensePlanFactory.create());
            if (defense != null) {
                executor.start(defense);
                return;
            }
        }
        // Progress through T3 (primeRefabricator) and T4/T5 (unit assemblers)
        for (UnitOption opt : UnitProductionPlanFactory.options()) {
            if (opt.factory() == Blocks.primeRefabricator) {
                if (opt.factory().unlockedNow() && team.data().getCount(Blocks.primeRefabricator) == 0) {
                    AssistantPlan prod = pickExecutable(UnitProductionPlanFactory.create(opt));
                    if (prod != null) {
                        executor.start(prod);
                        return;
                    }
                }
            } else if (opt.factory() == Blocks.tankAssembler
                || opt.factory() == Blocks.shipAssembler
                || opt.factory() == Blocks.mechAssembler) {
                if (opt.factory().unlockedNow() && !hasConfiguredFactoryForUnit(team, opt)) {
                    AssistantPlan prod = pickExecutable(UnitProductionPlanFactory.create(opt));
                    if (prod != null) {
                        executor.start(prod);
                        return;
                    }
                }
            }
        }
        if (Blocks.carbideCrucible.unlockedNow() && team.core() != null && team.core().items.get(Items.carbide) < 80) {
            AssistantPlan carbide = pickExecutable(IndustryClusterPlanner.createPlan(Items.carbide, 1, true));
            if (carbide != null) {
                executor.start(carbide);
                return;
            }
        }
        if (Blocks.phaseSynthesizer.unlockedNow() && team.core() != null && team.core().items.get(Items.phaseFabric) < 60) {
            AssistantPlan phasePlan = pickExecutable(IndustryClusterPlanner.createPlan(Items.phaseFabric, 1, true));
            if (phasePlan != null) executor.start(phasePlan);
        }
    }

    private static boolean hasConfiguredFactoryForUnit(Team team, UnitOption opt) {
        if (team == null || team.data() == null || opt == null) return false;
        for (var b : team.data().buildings) {
            if (b == null || b.dead || b.block != opt.factory()) continue;
            Object cfg = b.config();
            if (opt.unit() != null && opt.unit().equals(cfg)) return true;
            if (b instanceof mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild uab
                && uab.unit() == opt.unit()) {
                return true;
            }
            if (b instanceof mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild ufb
                && opt.factory() instanceof mindustry.world.blocks.units.UnitFactory uf
                && uf.plans != null && ufb.currentPlan >= 0 && ufb.currentPlan < uf.plans.size
                && uf.plans.get(ufb.currentPlan).unit == opt.unit()) {
                return true;
            }
        }
        return false;
    }

    private static int countDrills(Team team) {
        return team.data().getCount(Blocks.plasmaBore)
            + team.data().getCount(Blocks.largePlasmaBore)
            + team.data().getCount(Blocks.impactDrill)
            + team.data().getCount(Blocks.eruptionDrill)
            + team.data().getCount(Blocks.cliffCrusher)
            + team.data().getCount(Blocks.largeCliffCrusher);
    }

    private static int countTurrets(Team team) {
        return team.data().getCount(Blocks.breach)
            + team.data().getCount(Blocks.diffuse)
            + team.data().getCount(Blocks.sublimate)
            + team.data().getCount(Blocks.titan)
            + team.data().getCount(Blocks.disperse)
            + team.data().getCount(Blocks.afflict)
            + team.data().getCount(Blocks.lustre)
            + team.data().getCount(Blocks.scathe)
            + team.data().getCount(Blocks.malign)
            + team.data().getCount(Blocks.smite);
    }

    private static AssistantPlan pickExecutable(AssistantPlan plan) {
        if (plan == null) return null;
        if (plan.canExecute()) return plan;
        for (AssistantPlan alt : plan.alternatives()) {
            if (alt.canExecute()) return alt;
        }
        return null;
    }
}
