package erekirassistant.bot;

import arc.Events;
import arc.struct.Seq;
import arc.util.Time;
import erekirassistant.army.ArmyCommander;
import erekirassistant.mining.OreScanner;
import erekirassistant.planning.PerformanceCache;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import erekirassistant.ui.BotToast;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.units.BuildPlan;
import mindustry.entities.units.AIController;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.graphics.Pal;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.type.weapons.RepairBeamWeapon;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.HashMap;
import java.util.Map;

/** Creates and controls the non-combat helper unit for the local player's team. */
public final class AssistantBot {
    private static final String FREE_MODE_SETTINGS_KEY = "erekir-assistant-free-mode";
    private static final String ASSIST_MODE_SETTINGS_KEY = "erekir-assistant-assist-player-build";
    private static final int BOT_ITEM_CAPACITY = 200;
    private static final float REPAIR_BEAM_RANGE = 75f;
    private static volatile boolean freeModeFallback = true;
    private static volatile boolean assistModeFallback = false;

    private final UnitType type;
    private Unit unit;
    private PlanExecutor executor;
    private ArmyCommander armyCommander;
    private int worldLoadSerial;

    private boolean returningToCore;
    private boolean assistingPlayer;
    private Tile passiveMineTarget;
    private Item passiveMineItem;
    private float rescanTimer;

    public AssistantBot() {
        type = new UnitType("erekir-assistant");
        type.constructor = GhostUnitEntity::new;
        type.controller = u -> new AssistantAI();
        type.aiController = AssistantAI::new;
        type.flying = true;
        type.omniMovement = true;
        type.speed = 4.6f;
        type.accel = 0.7f;
        type.drag = 0.08f;
        type.rotateSpeed = 12f;
        type.buildSpeed = 3.2f;
        type.buildRange = 260f;
        type.health = 1000000f;
        type.hitSize = 11f;
        type.outlineColor = Pal.darkOutline;
        type.outlineRadius = 3;
        type.engineSize = 2.6f;
        type.engineOffset = 7.2f;
        type.setEnginesMirror(new UnitType.UnitEngine(5.5f, -5.5f, 1.8f, 315f));
        type.trailLength = 9;
        type.trailColor = Pal.accent;
        type.lightRadius = 56f;
        type.lightColor = Pal.accent;
        type.mineFloor = false;
        type.mineWalls = true;
        type.mineHardnessScaling = false;
        type.mineSpeed = 6.5f;
        type.mineTier = 3;
        type.mineRange = 80f;
        type.mineBeamOffset = 8f;
        type.itemCapacity = BOT_ITEM_CAPACITY;
        type.isEnemy = false;
        type.canAttack = false;
        type.playerControllable = false;
        type.logicControllable = false;
        type.targetable = false;
        type.hittable = false;
        type.killable = false;
        type.useUnitCap = false;
        type.createWreck = false;
        type.createScorch = false;
        type.canDrown = false;
        type.fogRadius = 0f;
        type.hidden = false;

        RepairBeamWeapon repairBeam = new RepairBeamWeapon();
        repairBeam.widthSinMag = 0.11f;
        repairBeam.reload = 20f;
        repairBeam.x = 0f;
        repairBeam.y = 6.5f;
        repairBeam.rotate = true;
        repairBeam.shootY = 0f;
        repairBeam.beamWidth = 0.7f;
        repairBeam.repairSpeed = 3.1f;
        repairBeam.fractionRepairSpeed = 0.06f;
        repairBeam.shootCone = 15f;
        repairBeam.mirror = false;
        repairBeam.targetUnits = false;
        repairBeam.targetBuildings = true;
        repairBeam.autoTarget = true;
        repairBeam.controllable = false;
        repairBeam.laserColor = Pal.accent;
        repairBeam.healColor = Pal.accent;
        repairBeam.bullet = new BulletType() {{
            maxRange = REPAIR_BEAM_RANGE;
        }};
        type.weapons.add(repairBeam);

        Events.on(WorldLoadEvent.class, event -> {
            unit = null;
            returningToCore = false;
            assistingPlayer = false;
            passiveMineTarget = null;
            passiveMineItem = null;
            rescanTimer = 0f;
            worldLoadSerial++;
            int serial = worldLoadSerial;
            SafeBuild.invalidate();
            OreScanner.invalidateCache();
            PerformanceCache.invalidateAll();
            if (executor != null) executor.cancel();
            Time.run(45f, () -> spawnForLocalPlayer(serial));
        });
    }

    public void setExecutor(PlanExecutor executor) {
        this.executor = executor;
    }

    public void setArmyCommander(ArmyCommander armyCommander) {
        this.armyCommander = armyCommander;
    }

    public static boolean isFreeModeEnabled() {
        if (arc.Core.settings != null) {
            return arc.Core.settings.getBool(FREE_MODE_SETTINGS_KEY, freeModeFallback);
        }
        return freeModeFallback;
    }

    public static void setFreeModeEnabled(boolean enabled) {
        freeModeFallback = enabled;
        if (arc.Core.settings != null) {
            arc.Core.settings.put(FREE_MODE_SETTINGS_KEY, enabled);
        }
    }

    public static boolean toggleFreeMode() {
        boolean next = !isFreeModeEnabled();
        setFreeModeEnabled(next);
        return next;
    }

    public static boolean isAssistPlayerModeEnabled() {
        if (arc.Core.settings != null) {
            return arc.Core.settings.getBool(ASSIST_MODE_SETTINGS_KEY, assistModeFallback);
        }
        return assistModeFallback;
    }

    public static void setAssistPlayerModeEnabled(boolean enabled) {
        assistModeFallback = enabled;
        if (arc.Core.settings != null) {
            arc.Core.settings.put(ASSIST_MODE_SETTINGS_KEY, enabled);
        }
    }

    public static boolean toggleAssistPlayerMode() {
        boolean next = !isAssistPlayerModeEnabled();
        setAssistPlayerModeEnabled(next);
        return next;
    }

    public boolean isAssistingPlayer() {
        return assistingPlayer;
    }

    /** Returns true iff {@code block} takes strictly longer to build than a beryllium wall. */
    public static boolean isSlowerThanBerylliumWall(Block block) {
        if (block == null || Blocks.berylliumWall == null) return false;
        return isSlowerThanThreshold(block.buildTime, Blocks.berylliumWall.buildTime);
    }

    /** Pure build-time comparison helper (package-visible for headless tests). */
    static boolean isSlowerThanThreshold(float blockBuildTime, float thresholdBuildTime) {
        return blockBuildTime > thresholdBuildTime && blockBuildTime > 0f;
    }

    private BuildPlan findPlayerSlowBuildPlan(Unit pUnit) {
        if (pUnit == null || Vars.world == null) return null;
        BuildPlan current = pUnit.buildPlan();
        if (isAssistableSlowPlan(current)) return current;
        if (pUnit.plans != null) {
            for (int i = 0; i < pUnit.plans.size; i++) {
                BuildPlan bp = pUnit.plans.get(i);
                if (isAssistableSlowPlan(bp)) return bp;
            }
        }
        return null;
    }

    private static boolean isAssistableSlowPlan(BuildPlan bp) {
        if (bp == null || bp.breaking || bp.block == null) return false;
        Tile tile = Vars.world != null ? Vars.world.tile(bp.x, bp.y) : null;
        if (tile == null) return false;
        Block targetBlock = bp.block;
        if (tile.build instanceof ConstructBuild cb && cb.current != null) {
            targetBlock = cb.current;
        } else if (tile.build != null && tile.build.block == bp.block) {
            return false;
        }
        return isSlowerThanBerylliumWall(targetBlock);
    }

    public void update() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) return;
        if (unit == null || !unit.isAdded()) return;

        unit.elevation = 1f;
        if (!(unit.controller() instanceof AssistantAI)) {
            unit.controller(new AssistantAI());
        }

        Unit pUnit = Vars.player != null ? Vars.player.unit() : null;
        syncMiningStatsWithPlayer(pUnit);

        float tx;
        float ty;
        float stopRadius;
        float lookX;
        float lookY;

        // Highest-priority mode: assist the player finishing any block slower to build than a beryllium wall.
        BuildPlan assistPlan = (isAssistPlayerModeEnabled() && pUnit != null && pUnit.team() == unit.team())
            ? findPlayerSlowBuildPlan(pUnit)
            : null;
        Tile assistTile = (assistPlan != null && Vars.world != null) ? Vars.world.tile(assistPlan.x, assistPlan.y) : null;
        boolean hasAssist = assistPlan != null && assistTile != null;
        if (!hasAssist && assistingPlayer) {
            assistingPlayer = false;
            unit.clearBuilding();
        }

        Tile target = executor != null ? executor.currentTargetTile() : null;
        boolean isBuilding = target != null;
        boolean isEscorting = armyCommander != null && armyCommander.isEscortMode() && armyCommander.hasEscortTarget();

        if (hasAssist) {
            assistingPlayer = true;
            unit.mineTile = null;
            returningToCore = false;
            BuildPlan botCurrent = unit.buildPlan();
            boolean samePlan = botCurrent != null
                && !botCurrent.breaking
                && botCurrent.x == assistPlan.x
                && botCurrent.y == assistPlan.y
                && botCurrent.block == assistPlan.block;
            if (!samePlan) {
                unit.clearBuilding();
                unit.addBuild(new BuildPlan(assistPlan.x, assistPlan.y, assistPlan.rotation, assistPlan.block, assistPlan.config));
            }
            float off = assistPlan.block != null ? assistPlan.block.offset : 0f;
            tx = assistTile.worldx() + off;
            ty = assistTile.worldy() + off;
            lookX = tx;
            lookY = ty;
            stopRadius = unit.type.buildRange * 0.45f;
        } else if (isBuilding) {
            unit.mineTile = null;
            returningToCore = false;
            PlanStep step = executor.currentStep();
            Block b = step != null ? step.resolveBlock() : null;
            float off = b != null ? b.offset : 0f;
            tx = target.worldx() + off;
            ty = target.worldy() + off;
            lookX = tx;
            lookY = ty;
            stopRadius = unit.type.buildRange * 0.45f;
        } else if (isEscorting) {
            unit.mineTile = null;
            returningToCore = false;
            tx = armyCommander.escortTargetX();
            ty = armyCommander.escortTargetY();
            lookX = tx;
            lookY = ty;
            stopRadius = 14f;
        } else if (!isFreeModeEnabled()) {
            unit.mineTile = null;
            returningToCore = false;
            if (Vars.player != null && Vars.player.team() == unit.team()) {
                tx = Vars.player.x + 28f;
                ty = Vars.player.y + 28f;
                lookX = tx;
                lookY = ty;
                stopRadius = 18f;
            } else {
                return;
            }
        } else {
            // Passive / Free mode ("Свобода"): repair damaged buildings, mine scarcest ore up to 200, and return to core
            CoreBuild core = findNearestCore(unit.team());
            int carried = unit.stack != null ? unit.stack.amount : 0;
            if (carried >= BOT_ITEM_CAPACITY) {
                returningToCore = true;
            } else if (carried <= 0) {
                returningToCore = false;
            }

            if (returningToCore && core != null) {
                unit.mineTile = null;
                tx = core.x;
                ty = core.y;
                lookX = core.x;
                lookY = core.y;
                stopRadius = coreDropRadius(core) * 0.7f;
                if (unit.within(core, coreDropRadius(core))) {
                    depositCarriedItemsToCore(core);
                }
            } else {
                Building damaged = findNearestDamagedBuilding(unit.team());
                if (damaged != null) {
                    unit.mineTile = null;
                    tx = damaged.x;
                    ty = damaged.y;
                    lookX = damaged.x;
                    lookY = damaged.y;
                    stopRadius = Math.max(24f, REPAIR_BEAM_RANGE * 0.65f);
                } else {
                    rescanTimer -= Time.delta;
                    boolean targetInvalid = passiveMineTarget != null && unit.getMineResult(passiveMineTarget) == null;
                    if (rescanTimer <= 0f || targetInvalid) {
                        rescanTimer = 45f;
                        updateScarcestOreTarget(core);
                    }

                    if (carried > 0 && unit.stack.item != null
                        && (passiveMineItem == null || unit.stack.item != passiveMineItem)
                        && core != null) {
                        returningToCore = true;
                        unit.mineTile = null;
                        tx = core.x;
                        ty = core.y;
                        lookX = core.x;
                        lookY = core.y;
                        stopRadius = coreDropRadius(core) * 0.7f;
                        if (unit.within(core, coreDropRadius(core))) {
                            depositCarriedItemsToCore(core);
                        }
                    } else if (passiveMineTarget != null && unit.getMineResult(passiveMineTarget) != null) {
                        tx = passiveMineTarget.worldx();
                        ty = passiveMineTarget.worldy();
                        lookX = tx;
                        lookY = ty;
                        stopRadius = Math.max(20f, type.mineRange * 0.65f);
                        if (unit.within(tx, ty, type.mineRange * 0.85f)) {
                            unit.mineTile = passiveMineTarget;
                        } else {
                            unit.mineTile = null;
                        }
                    } else if (carried > 0 && core != null) {
                        returningToCore = true;
                        unit.mineTile = null;
                        tx = core.x;
                        ty = core.y;
                        lookX = core.x;
                        lookY = core.y;
                        stopRadius = coreDropRadius(core) * 0.7f;
                        if (unit.within(core, coreDropRadius(core))) {
                            depositCarriedItemsToCore(core);
                        }
                    } else if (Vars.player != null && Vars.player.team() == unit.team()) {
                        unit.mineTile = null;
                        tx = Vars.player.x + 28f;
                        ty = Vars.player.y + 28f;
                        lookX = tx;
                        lookY = ty;
                        stopRadius = 18f;
                    } else {
                        return;
                    }
                }
            }
        }

        float dst = unit.dst(tx, ty);
        unit.lookAt(lookX, lookY);
        if (dst > stopRadius) {
            float speed = type.speed;
            if (target == null && armyCommander != null && armyCommander.isEscortMode() && armyCommander.hasEscortTarget()) {
                speed = armyCommander.escortMaxMoveSpeed(type.speed);
            }
            if (speed <= 0.01f) {
                unit.vel.setZero();
            } else {
                float moveStep = Math.min(dst - stopRadius, speed * Time.delta);
                float dx = (tx - unit.x) / dst;
                float dy = (ty - unit.y) / dst;
                unit.set(unit.x + dx * moveStep, unit.y + dy * moveStep);
                unit.vel.set(dx * speed, dy * speed);
            }
        } else {
            unit.vel.setZero();
        }
    }

    private void syncMiningStatsWithPlayer(Unit pUnit) {
        type.itemCapacity = BOT_ITEM_CAPACITY;
        type.mineFloor = false;
        type.mineWalls = true;
        type.mineSpeed = 6.5f;
        type.mineTier = 3;
        type.mineRange = 80f;
        if (pUnit == null || pUnit.type == null || pUnit.type == type) return;
        if (pUnit.type.mineSpeed > 0f && pUnit.type.mineTier > 0) {
            type.mineSpeed = pUnit.type.mineSpeed;
            type.mineTier = pUnit.type.mineTier;
            type.mineFloor = pUnit.type.mineFloor;
            type.mineWalls = pUnit.type.mineWalls;
        }
        type.mineRange = Math.max(70f, pUnit.type.mineRange);
    }

    private float coreDropRadius(CoreBuild core) {
        return (core.block.size * Vars.tilesize) * 0.5f + 36f;
    }

    private CoreBuild findNearestCore(Team team) {
        if (team == null || team.cores() == null || team.cores().isEmpty()) {
            return team != null ? team.core() : null;
        }
        CoreBuild best = null;
        float bestDst = Float.MAX_VALUE;
        for (CoreBuild c : team.cores()) {
            if (c == null || c.dead) continue;
            float d = unit.dst2(c);
            if (d < bestDst) {
                bestDst = d;
                best = c;
            }
        }
        return best;
    }

    private void depositCarriedItemsToCore(CoreBuild core) {
        if (unit == null || unit.stack == null || unit.stack.item == null || unit.stack.amount <= 0) {
            returningToCore = false;
            return;
        }
        if (core == null || core.dead || core.items == null) return;
        int space = Math.max(0, core.storageCapacity - core.items.get(unit.stack.item));
        int transfer = Math.min(unit.stack.amount, space);
        if (transfer > 0) {
            if (Vars.net != null && Vars.net.server()) {
                Call.transferItemTo(unit, unit.stack.item, transfer, unit.x, unit.y, core);
            } else if (Vars.net == null || !Vars.net.client()) {
                core.items.add(unit.stack.item, transfer);
                unit.stack.amount -= transfer;
                if (unit.stack.amount <= 0) {
                    unit.stack.item = null;
                }
            }
        } else {
            // Core is full for this item; discard unstoreable stack so bot does not loop infinitely
            if (Vars.net == null || !Vars.net.client()) {
                unit.stack.amount = 0;
                unit.stack.item = null;
            }
            returningToCore = false;
        }
        if (unit.stack.amount <= 0) {
            returningToCore = false;
        }
    }

    private Building findNearestDamagedBuilding(Team team) {
        if (team == null || team.data() == null || team.data().buildings == null) return null;
        Building best = null;
        float bestDst = Float.MAX_VALUE;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || !b.damaged()) continue;
            float d = unit.dst2(b);
            if (d < bestDst) {
                bestDst = d;
                best = b;
            }
        }
        return best;
    }

    private void updateScarcestOreTarget(CoreBuild core) {
        passiveMineTarget = null;
        passiveMineItem = null;
        if (unit == null || core == null || core.items == null || Vars.world == null) return;
        Team team = unit.team();
        if (team == null) return;

        Map<Item, Tile> bestTileByItem = new HashMap<>();
        Map<Item, Float> bestDstByItem = new HashMap<>();

        int w = Vars.world.width();
        int h = Vars.world.height();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                Tile tile = Vars.world.tile(x, y);
                if (tile == null) continue;
                Item drop = unit.getMineResult(tile);
                if (drop == null) continue;
                if (core.items.get(drop) >= core.storageCapacity) continue;

                float d = unit.dst2(tile.worldx(), tile.worldy());
                Float prev = bestDstByItem.get(drop);
                if (prev == null || d < prev) {
                    bestDstByItem.put(drop, d);
                    bestTileByItem.put(drop, tile);
                }
            }
        }

        if (bestTileByItem.isEmpty()) return;

        Item scarcestItem = null;
        int minAmount = Integer.MAX_VALUE;
        float bestDst = Float.MAX_VALUE;
        for (Map.Entry<Item, Tile> e : bestTileByItem.entrySet()) {
            Item item = e.getKey();
            int amt = core.items.get(item);
            float dst = bestDstByItem.get(item);
            if (amt < minAmount || (amt == minAmount && dst < bestDst)) {
                minAmount = amt;
                bestDst = dst;
                scarcestItem = item;
            }
        }

        if (scarcestItem != null) {
            passiveMineItem = scarcestItem;
            passiveMineTarget = bestTileByItem.get(scarcestItem);
        }
    }

    private void spawnForLocalPlayer(int serial) {
        if (serial != worldLoadSerial) return;
        if (Vars.headless || (Vars.net != null && Vars.net.client())) return;
        if (Vars.player == null || Vars.player.team() == null || Vars.state == null || !Vars.state.isGame()) return;
        if (unit != null && unit.isAdded()) return;

        Seq<Unit> existing = Vars.player.team().data().getUnits(type);
        if (existing != null && !existing.isEmpty()) {
            Unit prev = existing.first();
            if (prev instanceof GhostUnitEntity) {
                unit = prev;
                if (!(unit.controller() instanceof AssistantAI)) {
                    unit.controller(new AssistantAI());
                }
                unit.elevation = 1f;
                return;
            }
            // Replace legacy UnitEntity from older saves so enemy turrets never target the helper bot
            float px = prev.x;
            float py = prev.y;
            prev.remove();
            unit = type.spawn(Vars.player.team(), px, py);
            unit.elevation = 1f;
            if (!(unit.controller() instanceof AssistantAI)) {
                unit.controller(new AssistantAI());
            }
            return;
        }

        unit = type.spawn(Vars.player.team(), Vars.player.x + 18f, Vars.player.y + 18f);
        unit.elevation = 1f;
        if (!(unit.controller() instanceof AssistantAI)) {
            unit.controller(new AssistantAI());
        }
        if (Vars.ui != null) {
            BotToast.show("Бот-помощник появился рядом. Нажми на бота или кнопку «Помощник».", 5f);
        }
    }

    public Unit unit() {
        if (unit != null && unit.isAdded() && !(unit.controller() instanceof AssistantAI)) {
            unit.controller(new AssistantAI());
        }
        return unit;
    }

    public boolean isHit(float worldX, float worldY) {
        if (unit == null || !unit.isAdded()) return false;
        return unit.dst(worldX, worldY) <= unit.hitSize + 12f;
    }

    private static final class AssistantAI extends AIController {
        @Override
        public void updateMovement() {
            // Movement is driven directly in AssistantBot.update()
        }
    }

    /**
     * Untargetable, unhittable helper unit entity so enemy turrets and units never lock onto it.
     * Overrides both targetable/hittable and checkTarget (used directly by turret target scans).
     */
    private static final class GhostUnitEntity extends UnitEntity {
        @Override
        public boolean targetable(Team targeter) {
            return false;
        }

        @Override
        public boolean hittable() {
            return false;
        }

        @Override
        public boolean checkTarget(boolean targetAir, boolean targetGround) {
            return false;
        }

        @Override
        public boolean killable() {
            return false;
        }

        @Override
        public void damage(float amount) {
            // Immune to all damage including splash
        }

        @Override
        public void damage(float amount, boolean withEffect) {
            // Immune to all damage including splash
        }

        @Override
        public void kill() {
            // Cannot be destroyed by turrets or hazards
        }
    }
}
