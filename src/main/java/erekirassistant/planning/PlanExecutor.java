package erekirassistant.planning;

import erekirassistant.ui.BotToast;
import arc.math.geom.Geometry;
import arc.util.Time;
import erekirassistant.bot.AssistantBot;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.NeuralRouteAdvisor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.safety.SafeBuild;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Executes an approved AssistantPlan step by step using the helper unit.
 * Handles unit overlap and resource shortages by deferring blocked tiles,
 * reroutes around permanently blocked conduit/duct steps, retreats from active enemy danger,
 * prunes unreachable front BuildPlans, and tracks active ConstructBuild progress.
 */
public final class PlanExecutor {
    private static final float UNIT_WAIT_LIMIT_TICKS = 90f; // 1.5s before deferring a unit-blocked tile
    private static final float BUILD_STALL_LIMIT_TICKS = 720f;
    private static final int LOOKAHEAD_QUEUE = 10;
    private static final int MAX_DEFER_RETRIES = 4;

    private final AssistantBot bot;
    private AssistantPlan activePlan;
    private AssistantPlan lastIncompletePlan;
    private PlanExecutionOutcome lastOutcome = PlanExecutionOutcome.NONE;
    private PlanExecutionReport lastReport;
    private final Set<PlanStep> cascadeSkippedSteps = new HashSet<>();
    private final Map<PlanStep, StepState> stepStates = new HashMap<>();
    private List<PlanStep> executionQueue = new ArrayList<>();
    private final Map<PlanStep, Integer> deferCounts = new HashMap<>();
    private final Set<PlanStep> reroutedSteps = new HashSet<>();
    private int stepIndex;
    private int builtCount;
    private int skippedCount;
    private int deferredResolvedCount;
    private int healPasses;
    private boolean dangerRetreating;
    private boolean paused;
    private float waitTicks;
    private float stallTicks;
    private float lastBuildProgress = -1f;
    private long lastResourceToastMs = 0L;
    private float lastTargetDist = Float.MAX_VALUE;

    public PlanExecutor(AssistantBot bot) {
        this.bot = bot;
    }

    public void start(AssistantPlan plan) {
        start(plan, false);
    }

    /** Starts plan execution even when diagnostics or resource checks flagged non-fatal warnings. */
    public void startForced(AssistantPlan plan) {
        start(plan, true);
    }

    private void start(AssistantPlan plan, boolean force) {
        if (plan == null || plan.steps().isEmpty()) return;
        if (!force && !plan.canExecute()) return;
        if (Vars.net != null && Vars.net.client() && bot.unit() == null) {
            if (Vars.ui != null) {
                BotToast.show("На клиенте мультиплеера бот-строитель недоступен (требуется хост или одиночная игра).", 4.5f);
            }
            return;
        }
        this.activePlan = plan;
        this.lastOutcome = PlanExecutionOutcome.RUNNING;
        this.executionQueue = new ArrayList<>(PlanPrioritizer.sort(plan.dependencyGraph()));
        this.deferCounts.clear();
        this.reroutedSteps.clear();
        this.cascadeSkippedSteps.clear();
        this.stepStates.clear();
        for (PlanStep st : this.executionQueue) {
            this.stepStates.put(st, StepState.PENDING);
        }
        this.stepIndex = 0;
        this.builtCount = 0;
        this.skippedCount = 0;
        this.deferredResolvedCount = 0;
        this.healPasses = 0;
        this.dangerRetreating = false;
        this.paused = false;
        resetStepTimers();

        Unit unit = bot.unit();
        if (unit != null) {
            unit.clearBuilding();
        }
        if (Vars.ui != null) {
            BotToast.show("План запущен: " + plan.title(), 3f);
        }
    }

    public void cancel() {
        if (activePlan == null) return;
        lastOutcome = PlanExecutionOutcome.CANCELLED;
        lastIncompletePlan = activePlan;
        activePlan = null;
        executionQueue.clear();
        deferCounts.clear();
        reroutedSteps.clear();
        cascadeSkippedSteps.clear();
        lastReport = null;
        stepStates.clear();
        stepIndex = 0;
        dangerRetreating = false;
        paused = false;
        resetStepTimers();
        Unit unit = bot.unit();
        if (unit != null) {
            unit.clearBuilding();
        }
        if (Vars.ui != null) {
            BotToast.show("Выполнение плана остановлено", 3f);
        }
    }

    /** Skips the current step (e.g. a block the bot cannot build) and advances to the next step. */
    public boolean skipCurrentStep() {
        if (activePlan == null || paused || stepIndex >= executionQueue.size()) return false;
        PlanStep step = executionQueue.get(stepIndex);
        stepStates.put(step, StepState.SKIPPED);
        markDependentsSkipped(step);
        skippedCount++;
        stepIndex++;
        resetStepTimers();
        Unit unit = bot.unit();
        if (unit != null && unit.plans != null) {
            unit.plans.remove(bp -> bp != null && bp.x == step.x() && bp.y == step.y());
        }
        if (Vars.ui != null) {
            Block blk = step.resolveBlock();
            String bName = blk != null ? blk.localizedName : step.blockName();
            BotToast.show("Пропущен блок: " + bName + " (" + step.x() + ", " + step.y() + ")", 2.5f);
        }
        return true;
    }

    public String currentStepSummary() {
        PlanStep step = currentStep();
        if (step == null) return "";
        Block blk = step.resolveBlock();
        String name = blk != null ? blk.localizedName : step.blockName();
        return name + " (" + step.x() + "," + step.y() + ")";
    }

    public boolean isPaused() {
        return activePlan != null && paused;
    }

    /** Pauses active construction so the bot is free to mine, repair, or escort without losing plan progress. */
    public void pause() {
        if (activePlan == null || paused) return;
        paused = true;
        dangerRetreating = false;
        Unit unit = bot.unit();
        if (unit != null) {
            unit.clearBuilding();
        }
        if (Vars.ui != null) {
            BotToast.show("Стройка на паузе — бот свободен для других задач.", 3f);
        }
    }

    /** Resumes a paused plan from the exact step where it stopped. */
    public void resume() {
        if (activePlan == null || !paused) return;
        paused = false;
        resetStepTimers();
        Unit unit = bot.unit();
        if (unit != null) {
            unit.clearBuilding();
        }
        if (Vars.ui != null) {
            BotToast.show("Стройка продолжена: " + activePlan.title(), 3f);
        }
    }

    public void togglePause() {
        if (paused) resume();
        else pause();
    }

    public boolean isCurrentStepStalled() {
        return activePlan != null && !paused && stallTicks > 150f;
    }

    public void update() {
        if (activePlan == null || paused || bot.isAssistingPlayer() || Vars.world == null || Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) return;
        Unit unit = bot.unit();
        if (unit == null || !unit.isAdded()) return;

        dangerRetreating = false;
        pruneUnreachableFrontPlans(unit);

        while (stepIndex < executionQueue.size()) {
            PlanStep step = executionQueue.get(stepIndex);
            if (cascadeSkippedSteps.contains(step) || hasFailedPrerequisite(step)) {
                stepStates.put(step, StepState.CANCELLED);
                markDependentsSkipped(step);
                skippedCount++;
                stepIndex++;
                resetStepTimers();
                continue;
            }
            Block block = step.resolveBlock();
            Tile tile = Vars.world.tile(step.x(), step.y());

            if (block == null || tile == null) {
                stepStates.put(step, StepState.FAILED);
                markDependentsSkipped(step);
                skippedCount++;
                stepIndex++;
                resetStepTimers();
                continue;
            }

            // A matching block owned by another team is not completion of our step.
            // Require a real Building instance so ownership and anchor coordinates can be verified.
            boolean builtHere = tile.block() == block && tile.build != null
                && tile.build.team == unit.team()
                && tile.build.tileX() == step.x()
                && tile.build.tileY() == step.y()
                && (!block.rotate || tile.build.rotation == step.rotation())
                && (!block.configurable || step.config() == null || step.configMatches(tile.build.config()));
            if (tile.block() == block && tile.build != null
                && tile.build.team == unit.team()
                && tile.build.tileX() == step.x()
                && tile.build.tileY() == step.y()
                && (!block.rotate || tile.build.rotation == step.rotation())
                && block.configurable
                && step.config() != null
                && !step.configMatches(tile.build.config())) {
                if (Vars.net != null && Vars.net.active() && Vars.player != null) {
                    mindustry.gen.Call.tileConfig(Vars.player, tile.build, step.config());
                } else {
                    tile.build.configure(step.config());
                }
                builtHere = step.configMatches(tile.build.config());
            }
            if (builtHere) {
                stepStates.put(step, StepState.BUILT);
                if (deferCounts.containsKey(step)) {
                    deferredResolvedCount++;
                }
                if (block instanceof Duct || block instanceof Conduit) {
                    NeuralRouteAdvisor.reinforce(new double[]{1.0, 0.0, 0.2, 0.2, 0.0, 0.0, 0.0}, true);
                }
                builtCount++;
                stepIndex++;
                resetStepTimers();
                continue;
            }

            if (!areDependenciesCompleted(step)) {
                if (hasFailedPrerequisite(step)) {
                    stepStates.put(step, StepState.FAILED);
                    markDependentsSkipped(step);
                    skippedCount++;
                    stepIndex++;
                    resetStepTimers();
                    continue;
                }
                int depDefers = deferCounts.getOrDefault(step, 0);
                if (depDefers < MAX_DEFER_RETRIES && deferStepNear(step)) {
                    deferCounts.put(step, depDefers + 1);
                    resetStepTimers();
                    continue;
                }
                break;
            }

            // AssistantBot is untargetable/immortal on Erekir, so it never retreats from enemies.

            // Enemy block or incompatible permanent obstacle on tile
            boolean isDeliberateReplace = step.replacePolicy() != null && step.replacePolicy() != ReplacePolicy.NONE;
            boolean replaceAllowed = isDeliberateReplace && SafeBuild.isReplacementAllowed(step, unit.team());

            if (tile.block() != Blocks.air && !(tile.build instanceof ConstructBuild)
                && tile.team() != unit.team() && tile.team() != Team.derelict && !tile.block().alwaysReplace
                && !replaceAllowed) {
                boolean rerouted = tryRerouteAroundBlockedStep(step, block, unit.team());
                if (rerouted) {
                    stepStates.put(step, StepState.BUILT);
                } else {
                    stepStates.put(step, StepState.FAILED);
                    markDependentsSkipped(step);
                    skippedCount++;
                }
                stepIndex++;
                resetStepTimers();
                continue;
            }

            boolean constructingHere = tile.build instanceof ConstructBuild cb && cb.current == block && cb.tileX() == step.x() && cb.tileY() == step.y();
            BuildPlan currentBuildPlan = findBuildPlan(unit, step);
            boolean currentlyBuildingThis = currentBuildPlan != null;
            if (!currentlyBuildingThis && !constructingHere && isDeliberateReplace && !replaceAllowed) {
                stepStates.put(step, StepState.FAILED);
                markDependentsSkipped(step);
                skippedCount++;
                stepIndex++;
                resetStepTimers();
                continue;
            }
            if (!currentlyBuildingThis && !constructingHere && !replaceAllowed
                && SafeBuild.blockedByExisting(block, step.x(), step.y())) {
                boolean rerouted = tryRerouteAroundBlockedStep(step, block, unit.team());
                if (rerouted) {
                    stepStates.put(step, StepState.BUILT);
                } else {
                    stepStates.put(step, StepState.FAILED);
                    markDependentsSkipped(step);
                    skippedCount++;
                }
                stepIndex++;
                resetStepTimers();
                continue;
            }
            if (!currentlyBuildingThis && !constructingHere && !Build.validPlace(block, unit.team(), step.x(), step.y(), step.rotation())) {
                boolean onlyUnitOverlap = Build.validPlaceIgnoreUnits(
                    block, unit.team(), step.x(), step.y(), step.rotation(), true, true);
                if (onlyUnitOverlap) {
                    int defers = deferCounts.getOrDefault(step, 0);
                    if (defers < MAX_DEFER_RETRIES && stepIndex + 1 < executionQueue.size() && deferStepNear(step)) {
                        deferCounts.put(step, defers + 1);
                        resetStepTimers();
                        continue;
                    }
                    if (waitTicks < UNIT_WAIT_LIMIT_TICKS * 2f) {
                        waitTicks += Time.delta;
                        break;
                    }
                }
                boolean rerouted = tryRerouteAroundBlockedStep(step, block, unit.team());
                if (rerouted) {
                    stepStates.put(step, StepState.BUILT);
                } else {
                    stepStates.put(step, StepState.FAILED);
                    markDependentsSkipped(step);
                    skippedCount++;
                }
                stepIndex++;
                resetStepTimers();
                continue;
            }

            waitTicks = 0f;
            float dist = unit.dst(tile.worldx() + block.offset, tile.worldy() + block.offset);
            if (dist <= unit.type.buildRange * 0.88f) {
                if (!currentlyBuildingThis && !constructingHere) {
                    unit.addBuild(new BuildPlan(step.x(), step.y(), step.rotation(), block, step.config()));
                }
                stepStates.put(step, StepState.BUILDING);
                queueNearbyLookahead(unit);

                // Lookahead may have queued several builds. Read progress only from the
                // BuildPlan that actually represents this step, never from queue head blindly.
                float prog = constructingHere ? ((ConstructBuild)tile.build).progress()
                    : (currentBuildPlan != null ? currentBuildPlan.progress : -1f);
                if (prog > lastBuildProgress + 0.0001f) {
                    lastBuildProgress = prog;
                    stallTicks = 0f;
                } else if (!canTeamAfford(block, unit)) {
                    notifyMissingResource(block, unit);
                    int defers = deferCounts.getOrDefault(step, 0);
                    if (stallTicks > 180f && defers < MAX_DEFER_RETRIES && stepIndex + 1 < executionQueue.size() && deferStepNear(step)) {
                        if (currentBuildPlan != null && unit.plans != null) {
                            unit.plans.remove(currentBuildPlan);
                        }
                        deferCounts.put(step, defers + 1);
                        resetStepTimers();
                        continue;
                    }
                    stallTicks += Time.delta;
                } else {
                    stallTicks += Time.delta;
                }

                if (stallTicks >= BUILD_STALL_LIMIT_TICKS) {
                    unit.clearBuilding();
                    if (block instanceof Duct || block instanceof Conduit) {
                        NeuralRouteAdvisor.reinforce(new double[]{0.0, 0.5, 0.8, 0.5, 0.5, 0.5, 0.0}, false);
                    }
                    boolean rerouted = tryRerouteAroundBlockedStep(step, block, unit.team());
                    if (rerouted) {
                        stepStates.put(step, StepState.BUILT);
                    } else {
                        stepStates.put(step, StepState.FAILED);
                        markDependentsSkipped(step);
                        skippedCount++;
                    }
                    stepIndex++;
                    resetStepTimers();
                    continue;
                }
            } else {
                if (dist < lastTargetDist - 0.5f) {
                    lastTargetDist = dist;
                    stallTicks = 0f;
                } else {
                    stallTicks += Time.delta;
                }
                if (stallTicks >= BUILD_STALL_LIMIT_TICKS) {
                    stepStates.put(step, StepState.FAILED);
                    markDependentsSkipped(step);
                    skippedCount++;
                    stepIndex++;
                    resetStepTimers();
                    continue;
                }
            }
            break;
        }

        if (activePlan != null && stepIndex >= executionQueue.size()) {
            if (healPasses < 1 && verifyAndHealPlan(unit)) {
                healPasses++;
                return;
            }
            int[] drillStats = summarizeDrillHealth(unit);
            int[] factoryStats = summarizeFactoryHealth(unit);
            String title = activePlan.title();
            int total = Math.max(activePlan.steps().size(), executionQueue.size());
            int built = builtCount;
            int skipped = skippedCount;
            int deferred = deferredResolvedCount;
            lastOutcome = PlanExecutionOutcome.fromCounts(skipped);
            lastIncompletePlan = skipped > 0 ? activePlan : null;
            lastReport = new PlanExecutionReport(
                title, lastOutcome, total, built, skipped, deferred,
                factoryStats[0], factoryStats[1], drillStats[0], drillStats[1], List.of()
            );
            activePlan = null;
            executionQueue.clear();
            deferCounts.clear();
            reroutedSteps.clear();
            stepStates.clear();
            stepIndex = 0;
            dangerRetreating = false;
            resetStepTimers();
            unit.clearBuilding();
            if (Vars.ui != null) {
                BotToast.show(lastReport.summaryText(), 4.5f);
            }
        }
    }

    private boolean tryRerouteAroundBlockedStep(PlanStep blocked, Block block, Team team) {
        if (reroutedSteps.contains(blocked)) return false;
        if (block == Blocks.beamNode) {
            reroutedSteps.add(blocked);
            for (int dir = 0; dir < 4; dir++) {
                int nx = blocked.x() + Geometry.d4(dir).x;
                int ny = blocked.y() + Geometry.d4(dir).y;
                if (SafeBuild.canPlace(block, team, nx, ny, 0)) {
                    executionQueue.add(stepIndex + 1, new PlanStep(
                        nx, ny, block.name, 0, "Сдвиг узла энергии (" + nx + ", " + ny + ")"));
                    return true;
                }
            }
            return false;
        }
        if (!(block instanceof Duct || block instanceof Conduit)) return false;
        if (stepIndex <= 0 || stepIndex + 1 >= executionQueue.size()) return false;
        reroutedSteps.add(blocked);

        PlanStep prev = executionQueue.get(stepIndex - 1);
        PlanStep next = executionQueue.get(stepIndex + 1);
        if (prev.resolveBlock() != block || next.resolveBlock() != block) return false;
        if (Math.abs(prev.x() - blocked.x()) + Math.abs(prev.y() - blocked.y()) != 1
            || Math.abs(next.x() - blocked.x()) + Math.abs(next.y() - blocked.y()) != 1) {
            return false;
        }

        Set<Long> occupied = new HashSet<>();
        occupied.add(GridPathfinder.pack(blocked.x(), blocked.y()));
        Block bridge = (block instanceof Duct) ? Blocks.ductBridge : Blocks.reinforcedBridgeConduit;
        List<PlanStep> detour = GridPathfinder.routeToRect(
            prev.x(), prev.y(), prev.rotation(),
            next.x(), next.y(), 1,
            block, bridge, team, occupied, "Обход"
        );

        if (detour.size() > 2 && detour.size() <= 14) {
            ReplacePolicy policy = (block instanceof Conduit)
                ? ReplacePolicy.REPLACE_OWN_CONDUIT
                : ReplacePolicy.REPLACE_OWN_DUCT;
            PlanStep reorientPrev = new PlanStep(
                detour.get(0).x(), detour.get(0).y(), block.name, detour.get(0).rotation(),
                "Поворот обхода (" + detour.get(0).x() + ", " + detour.get(0).y() + ")",
                policy, block.name
            );
            List<PlanStep> tail = new ArrayList<>();
            tail.add(reorientPrev);
            tail.addAll(detour.subList(1, detour.size()));
            executionQueue.addAll(stepIndex + 1, tail);
            return true;
        }
        return false;
    }

    private static boolean isDangerNear(Unit botUnit, Tile tile) {
        return false;
    }

    private void notifyMissingResource(Block block, Unit unit) {
        if (Vars.ui == null || unit == null || unit.team() == null || unit.team().core() == null || block.requirements == null) return;
        long now = Time.millis();
        if (now - lastResourceToastMs < 5000L) return;
        CoreBuild core = unit.team().core();
        for (var req : block.requirements) {
            if (req != null && req.item != null && core.items.get(req.item) < req.amount) {
                lastResourceToastMs = now;
                BotToast.show(
                    "Ожидание ресурса «" + req.item.localizedName + "» для «" + block.localizedName + "» ("
                        + core.items.get(req.item) + "/" + req.amount + ")", 3.5f);
                return;
            }
        }
    }

    public static boolean canTeamAfford(Block block, Unit unit) {
        if (Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources) return true;
        if (unit != null && unit.team() != null && unit.team().rules().infiniteResources) return true;
        if (unit == null || unit.team() == null || unit.team().core() == null || block.requirements == null) return true;
        float mult = (Vars.state != null && Vars.state.rules != null) ? Vars.state.rules.buildCostMultiplier : 1f;
        for (ItemStack req : block.requirements) {
            int needed = Math.round(req.amount * mult);
            if (unit.team().core().items.get(req.item) < needed) return false;
        }
        return true;
    }

    private static void pruneUnreachableFrontPlans(Unit unit) {
        if (unit.plans == null || unit.plans.isEmpty()) return;
        while (!unit.plans.isEmpty()) {
            BuildPlan front = unit.plans.first();
            if (front == null || front.block == null) {
                unit.plans.removeFirst();
                continue;
            }
            Tile t = Vars.world.tile(front.x, front.y);
            if (t == null || (t.block() == front.block && t.build != null
                && t.build.team == unit.team() && t.build.tileX() == front.x && t.build.tileY() == front.y)) {
                unit.plans.removeFirst();
                continue;
            }
            float d = unit.dst(t.worldx() + front.block.offset, t.worldy() + front.block.offset);
            boolean invalidFront = !(t.build instanceof ConstructBuild)
                && !Build.validPlaceIgnoreUnits(front.block, unit.team(), front.x, front.y, front.rotation, true, true);
            if (d > unit.type.buildRange * 1.1f || invalidFront) {
                unit.plans.removeFirst();
                continue;
            }
            break;
        }
    }

    private boolean deferStepNear(PlanStep step) {
        int insertAt = Math.min(executionQueue.size(), stepIndex + 5);
        if (activePlan != null) {
            insertAt = clampDeferIndexForDag(activePlan.dependencyGraph(), executionQueue, stepIndex, insertAt);
        }
        if (insertAt <= stepIndex + 1) {
            return false;
        }
        executionQueue.remove(stepIndex);
        executionQueue.add(insertAt - 1, step);
        stepStates.put(step, StepState.DEFERRED);
        return true;
    }

    /** Clamps a deferred step's target index so it never moves past any step that depends on it. */
    public static int clampDeferIndexForDag(
        PlanDependencyGraph graph, List<PlanStep> queue, int currentIdx, int proposedInsertAt
    ) {
        if (graph == null || queue == null || currentIdx < 0 || currentIdx >= queue.size()) return proposedInsertAt;
        PlanStep step = queue.get(currentIdx);
        int origIdx = graph.steps().indexOf(step);
        if (origIdx < 0) return proposedInsertAt;

        int limit = proposedInsertAt;
        for (PlanDependency dep : graph.dependencies()) {
            if (dep.prerequisiteStep() == origIdx && dep.dependentStep() >= 0 && dep.dependentStep() < graph.steps().size()) {
                PlanStep dependent = graph.steps().get(dep.dependentStep());
                for (int i = currentIdx + 1; i < Math.min(queue.size(), limit); i++) {
                    if (queue.get(i) == dependent) {
                        limit = i;
                        break;
                    }
                }
            }
        }
        return limit;
    }

    /** Returns true only if every DAG prerequisite of {@code candidate} is already BUILT. */
    public static boolean canQueueLookaheadStep(
        PlanDependencyGraph graph, Map<PlanStep, StepState> states, PlanStep candidate
    ) {
        if (candidate == null) return false;
        if (graph == null || graph.dependencies().isEmpty()) return true;
        int origIdx = graph.steps().indexOf(candidate);
        if (origIdx < 0) return true;
        for (PlanDependency dep : graph.dependencies()) {
            if (dep.dependentStep() == origIdx && dep.prerequisiteStep() >= 0 && dep.prerequisiteStep() < graph.steps().size()) {
                PlanStep prereq = graph.steps().get(dep.prerequisiteStep());
                StepState st = states != null ? states.getOrDefault(prereq, StepState.PENDING) : StepState.PENDING;
                if (st != StepState.BUILT) return false;
            }
        }
        return true;
    }

    public StepState stepState(PlanStep step) {
        return stepStates.getOrDefault(step, StepState.PENDING);
    }

    public Map<PlanStep, StepState> stepStatesSnapshot() {
        return Map.copyOf(stepStates);
    }

    private boolean areDependenciesCompleted(PlanStep step) {
        if (activePlan == null) return true;
        return canQueueLookaheadStep(activePlan.dependencyGraph(), stepStates, step);
    }

    private boolean hasFailedPrerequisite(PlanStep step) {
        if (activePlan == null || activePlan.dependencies().isEmpty()) return false;
        int origIdx = activePlan.steps().indexOf(step);
        if (origIdx < 0) return false;
        for (PlanDependency dep : activePlan.dependencies()) {
            if (dep.dependentStep() == origIdx && dep.prerequisiteStep() >= 0 && dep.prerequisiteStep() < activePlan.steps().size()) {
                PlanStep prereq = activePlan.steps().get(dep.prerequisiteStep());
                StepState st = stepStates.getOrDefault(prereq, StepState.PENDING);
                if (st == StepState.FAILED || st == StepState.CANCELLED || st == StepState.SKIPPED) return true;
            }
        }
        return false;
    }

    private void resetStepTimers() {
        waitTicks = 0f;
        stallTicks = 0f;
        lastBuildProgress = -1f;
        lastTargetDist = Float.MAX_VALUE;
    }

    private void queueNearbyLookahead(Unit unit) {
        PlanDependencyGraph graph = activePlan != null ? activePlan.dependencyGraph() : null;
        int limit = Math.min(executionQueue.size(), stepIndex + LOOKAHEAD_QUEUE);
        for (int i = stepIndex + 1; i < limit; i++) {
            PlanStep next = executionQueue.get(i);
            if (cascadeSkippedSteps.contains(next)) continue;
            if (!canQueueLookaheadStep(graph, stepStates, next)) continue;
            Block nb = next.resolveBlock();
            Tile nt = Vars.world.tile(next.x(), next.y());
            if (nb == null || nt == null) continue;
            if (nt.block() == nb && nt.build != null && nt.build.team == unit.team()
                && nt.build.tileX() == next.x() && nt.build.tileY() == next.y()) continue;
            if (findBuildPlan(unit, next) != null) continue;
            boolean isReplace = next.replacePolicy() != null && next.replacePolicy() != ReplacePolicy.NONE;
            if (isReplace && !SafeBuild.isReplacementAllowed(next, unit.team())) continue;
            if (!isReplace && SafeBuild.blockedByExisting(nb, next.x(), next.y())) continue;
            float d = unit.dst(nt.worldx() + nb.offset, nt.worldy() + nb.offset);
            if (d <= unit.type.buildRange * 0.85f
                && erekirassistant.sector.FogHelper.isDiscovered(unit.team(), next.x(), next.y())
                && (isReplace
                    ? Build.validPlaceIgnoreUnits(nb, unit.team(), next.x(), next.y(), next.rotation(), true, true)
                    : Build.validPlaceIgnoreUnits(nb, unit.team(), next.x(), next.y(), next.rotation(), true, true))) {
                unit.addBuild(new BuildPlan(next.x(), next.y(), next.rotation(), nb, next.config()));
                stepStates.put(next, StepState.QUEUED);
            }
        }
    }

    private static BuildPlan findBuildPlan(Unit unit, PlanStep step) {
        if (unit == null || unit.plans == null || step == null) return null;
        Block expectedBlock = step.resolveBlock();
        if (expectedBlock == null) return null;
        for (BuildPlan bp : unit.plans) {
            if (bp == null || bp.x != step.x() || bp.y != step.y()) continue;
            if (bp.block != expectedBlock) continue;
            if (expectedBlock.rotate && bp.rotation != step.rotation()) continue;
            if (!step.configMatches(bp.config)) continue;
            return bp;
        }
        return null;
    }

    public List<PlanStep> executionQueueSnapshot() {
        return List.copyOf(executionQueue);
    }

    public AssistantPlan activePlan() {
        return activePlan;
    }

    public PlanExecutionOutcome lastOutcome() {
        return lastOutcome;
    }

    public PlanExecutionReport lastReport() {
        return lastReport;
    }

    /** Returns and consumes a partial-failure result so automation can pause instead of cascading. */
    public boolean consumePartialFailure() {
        if (lastOutcome != PlanExecutionOutcome.PARTIAL) return false;
        lastOutcome = PlanExecutionOutcome.NONE;
        return true;
    }

    public int stepIndex() {
        return Math.min(stepIndex, executionQueue.size());
    }

    public boolean isRunning() {
        return activePlan != null;
    }

    public boolean isDangerRetreating() {
        return dangerRetreating;
    }

    public PlanStep currentStep() {
        if (activePlan == null || stepIndex >= executionQueue.size()) return null;
        return executionQueue.get(stepIndex);
    }

    public Tile currentTargetTile() {
        if (activePlan == null || paused || stepIndex >= executionQueue.size() || Vars.world == null) return null;
        PlanStep step = executionQueue.get(stepIndex);
        return Vars.world.tile(step.x(), step.y());
    }

    private boolean verifyAndHealPlan(Unit unit) {
        if (unit == null || unit.team() == null || Vars.world == null) return false;
        CoreBuild core = unit.team().core();
        if (core == null) return false;

        List<PlanStep> recovery = new ArrayList<>();
        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(unit.team()));
        for (PlanStep st : executionQueue) {
            Block b = st.resolveBlock();
            if (b != null) {
                int off = -(b.size - 1) / 2;
                for (int dx = 0; dx < b.size; dx++) {
                    for (int dy = 0; dy < b.size; dy++) {
                        occupied.add(GridPathfinder.pack(st.x() + off + dx, st.y() + off + dy));
                    }
                }
            }
        }

        Set<PlanStep> seenVerify = new HashSet<>();
        for (PlanStep st : executionQueue) {
            if (!seenVerify.add(st)) continue;
            Block b = st.resolveBlock();
            boolean isExtractor = b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter;
            boolean isFactory = b instanceof mindustry.world.blocks.production.GenericCrafter
                || b instanceof mindustry.world.blocks.units.UnitFactory
                || b instanceof mindustry.world.blocks.units.Reconstructor
                || b instanceof mindustry.world.blocks.units.UnitAssembler;
            if (!isExtractor && !isFactory) continue;
            Tile t = Vars.world.tile(st.x(), st.y());
            if (t == null || t.build == null || t.build.block != b) continue;

            if (PowerRouter.needsPower(t.build)) {
                recovery.addAll(PowerRouter.routePower(t.build, unit.team(), occupied));
            }
            if (b.outputsItems() && !hasAdjacentDuctOrCore(t.build)) {
                CoreBuild nearest = findNearestCore(t.build.tileX(), t.build.tileY(), unit.team(), core);
                if (nearest != null) {
                    recovery.addAll(GridPathfinder.routeRectToRect(
                        t.build.tileX(), t.build.tileY(), b.size,
                        nearest.tileX(), nearest.tileY(), nearest.block.size,
                        Blocks.duct, Blocks.ductBridge, unit.team(), occupied, "Восстановление вывода"
                    ));
                }
            }
        }

        if (recovery.isEmpty()) return false;
        executionQueue.addAll(recovery);
        return true;
    }

    private int[] summarizeFactoryHealth(Unit unit) {
        int total = 0;
        int ready = 0;
        if (Vars.world == null || unit == null) return new int[]{0, 0};
        Set<PlanStep> seenFactory = new HashSet<>();
        for (PlanStep st : executionQueue) {
            if (!seenFactory.add(st)) continue;
            Block b = st.resolveBlock();
            boolean isFactory = b instanceof mindustry.world.blocks.production.GenericCrafter
                || b instanceof mindustry.world.blocks.units.UnitFactory
                || b instanceof mindustry.world.blocks.units.Reconstructor
                || b instanceof mindustry.world.blocks.units.UnitAssembler;
            if (!isFactory) continue;
            Tile t = Vars.world.tile(st.x(), st.y());
            if (t == null || t.build == null || t.build.block != b) continue;
            total++;
            boolean powered = !b.hasPower || !PowerRouter.needsPower(t.build);
            boolean connected = !b.outputsItems() || hasAdjacentDuctOrCore(t.build);
            if (powered && connected) ready++;
        }
        return new int[]{total, ready};
    }

    private int[] summarizeDrillHealth(Unit unit) {
        int total = 0;
        int ready = 0;
        if (Vars.world == null || unit == null) return new int[]{0, 0};
        Set<PlanStep> seenDrill = new HashSet<>();
        for (PlanStep st : executionQueue) {
            if (!seenDrill.add(st)) continue;
            Block b = st.resolveBlock();
            if (!(b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter)) continue;
            Tile t = Vars.world.tile(st.x(), st.y());
            if (t == null || t.build == null || t.build.block != b) continue;
            total++;
            boolean powered = !b.hasPower || !PowerRouter.needsPower(t.build);
            boolean connected = !b.outputsItems() || hasAdjacentDuctOrCore(t.build);
            if (powered && connected) ready++;
        }
        return new int[]{total, ready};
    }

    private static boolean hasAdjacentDuctOrCore(Building b) {
        if (b == null || Vars.world == null) return false;
        for (int[] p : GridPathfinder.perimeterTiles(b)) {
            Tile t = Vars.world.tile(p[0], p[1]);
            if (t == null || t.build == null || t.build.team != b.team) continue;
            if (t.build.block instanceof Duct || t.build.block instanceof DuctBridge
                || t.build.block instanceof DuctRouter || t.build instanceof CoreBuild) {
                return true;
            }
        }
        return false;
    }

    private static CoreBuild findNearestCore(int x, int y, Team team, CoreBuild fallback) {
        if (team == null || team.cores() == null || team.cores().isEmpty()) return fallback;
        CoreBuild best = fallback;
        double bestDist = Double.MAX_VALUE;
        for (CoreBuild c : team.cores()) {
            if (c == null || c.dead) continue;
            double d = Math.hypot(c.tileX() - x, c.tileY() - y);
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    public boolean hasIncompletePlan() {
        return lastIncompletePlan != null && !isRunning();
    }

    public AssistantPlan lastIncompletePlan() {
        return lastIncompletePlan;
    }

    /** Builds a clean recovery plan containing only unbuilt/missing steps from the last incomplete plan. */
    public AssistantPlan buildRecoveryPlan() {
        if (lastIncompletePlan == null || Vars.player == null) return null;
        Team team = Vars.player.team();
        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            lastIncompletePlan, step -> isStepBuiltOnMap(step, team)
        );
        return res.hasRemainingWork() ? res.resumedPlan() : null;
    }

    private static boolean isStepBuiltOnMap(PlanStep step, Team team) {
        if (step == null || Vars.world == null || team == null) return false;
        Block block = step.resolveBlock();
        Tile tile = Vars.world.tile(step.x(), step.y());
        if (block == null || tile == null || tile.build == null) return false;
        return tile.block() == block
            && tile.build.team == team
            && tile.build.tileX() == step.x()
            && tile.build.tileY() == step.y()
            && (!block.rotate || tile.build.rotation == step.rotation())
            && (!block.configurable || step.config() == null || step.configMatches(tile.build.config()));
    }

    private void markDependentsSkipped(PlanStep failedStep) {
        if (activePlan == null || failedStep == null || activePlan.dependencies().isEmpty()) return;
        int origIdx = activePlan.steps().indexOf(failedStep);
        if (origIdx < 0) return;
        Set<Integer> deps = PlanRecoveryManager.findDependentSteps(activePlan.dependencyGraph(), origIdx);
        for (int idx : deps) {
            if (idx >= 0 && idx < activePlan.steps().size()) {
                PlanStep depStep = activePlan.steps().get(idx);
                cascadeSkippedSteps.add(depStep);
                stepStates.put(depStep, StepState.CANCELLED);
            }
        }
    }
}
