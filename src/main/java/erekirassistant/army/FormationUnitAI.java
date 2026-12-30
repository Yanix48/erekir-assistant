package erekirassistant.army;

import arc.math.Mathf;
import arc.util.Tmp;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.entities.units.AIController;
import mindustry.gen.Teamc;
import mindustry.world.Tile;

import java.util.List;

/**
 * Custom formation AI controller for Erekir combat units.
 * Handles weapon firing, slot keeping, focus-fire targeting, siege kiting,
 * repair retreat with hysteresis, local windowed A* pathfinding, and fog-of-war safety.
 */
public final class FormationUnitAI extends AIController {
    private static final float RETREAT_HP_THRESHOLD = 0.25f;
    private static final float RECOVER_HP_THRESHOLD = 0.65f;
    private static final float SCATHE_MAX_KITE_RANGE = 600f;

    private final ArmyCommander commander;
    private boolean retreatingForRepair;
    private List<int[]> cachedPath = List.of();
    private int cachedPathIdx;
    private float cachedGoalX;
    private float cachedGoalY;
    private float lastProgressX;
    private float lastProgressY;
    private float stuckTicks;

    public FormationUnitAI(ArmyCommander commander) {
        this.commander = commander;
    }

    /**
     * Prevents fast air squads from outrunning slow ground tanks straight into enemy anti-air,
     * unless the unit is acting as a dedicated vanguard scout.
     */
    public static float clampGroupSyncSpeed(float mySpeed, float slowestGroundSpeed, boolean isVanguardScout) {
        if (isVanguardScout || slowestGroundSpeed <= 0f) return mySpeed;
        return Math.min(mySpeed, slowestGroundSpeed * 1.15f);
    }

    /**
     * Minimum stand-off distance for high-tier AoE flyers (Quell/Disrupt) so self-splash does not damage them
     * when firing at walls at point-blank range.
     */
    public static float safeSplashStandOffDist(boolean isHighTierAirAoE, float baseRange) {
        if (!isHighTierAirAoE) return 0f;
        return Math.min(Math.max(48f, baseRange * 0.55f), Math.max(48f, baseRange - 24f));
    }

    /** Pure hysteresis helper: triggers retreat below 25% HP and recovers at >= 65% HP. */
    public static boolean nextRetreatState(
        boolean currentlyRetreating,
        float hpRatio,
        FormationType formation,
        boolean vanguardScout
    ) {
        if (vanguardScout || formation == FormationType.WEDGE_BREACH) return false;
        if (!currentlyRetreating) {
            return hpRatio < RETREAT_HP_THRESHOLD;
        }
        return hpRatio < RECOVER_HP_THRESHOLD;
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground) {
        return TargetScorer.findBestTarget(unit, commander.activeFormation());
    }

    @Override
    public Teamc findMainTarget(float x, float y, float range, boolean air, boolean ground) {
        return TargetScorer.findBestTarget(unit, commander.activeFormation());
    }

    @Override
    public void updateTargeting() {
        if (unit == null || unit.dead) return;
        if (target != null && invalid(target)) {
            target = null;
        }
        if (timer.get(timerTarget, 12f)) {
            target = TargetScorer.findBestTarget(unit, commander.activeFormation());
        }
        if (target != null) {
            updateWeapons();
        } else {
            stopShooting();
        }
    }

    @Override
    public void updateMovement() {
        if (unit == null || unit.dead || !unit.isAdded()) return;
        if (unit.isPlayer()) return;

        FormationGeometry.SlotTarget slot = commander.slotFor(unit.id);
        if (slot == null) {
            faceMovement();
            return;
        }

        FormationType formation = commander.activeFormation();
        float goalX = slot.x();
        float goalY = slot.y();

        float hpRatio = unit.maxHealth > 0f ? (unit.health / unit.maxHealth) : 1f;
        float[] repairPt = commander.findNearestRepairPoint(unit.team(), unit.x, unit.y);
        if (repairPt == null) {
            retreatingForRepair = false;
        } else {
            retreatingForRepair = nextRetreatState(retreatingForRepair, hpRatio, formation, slot.vanguardScout());
        }

        if (retreatingForRepair && repairPt != null) {
            goalX = repairPt[0];
            goalY = repairPt[1];
        } else {
            boolean shouldKite = slot.role() != UnitRole.FRONT_TANK && (
                formation == FormationType.SIEGE_KITE
                || slot.role() == UnitRole.AIR_SIEGE
                || (slot.role() == UnitRole.MECH_SUPPORT && UnitClassifier.isSiegeLongRange(unit.type) && formation != FormationType.WEDGE_BREACH)
            );

            if (shouldKite) {
                float[] kiteAdjusted = applySiegeKiting(goalX, goalY);
                goalX = kiteAdjusted[0];
                goalY = kiteAdjusted[1];
            }
            boolean isHighTierAirAoE = unit.type == mindustry.content.UnitTypes.quell
                || unit.type == mindustry.content.UnitTypes.disrupt;
            if (isHighTierAirAoE && target != null && !invalid(target)) {
                float minStandOff = safeSplashStandOffDist(true, unit.range());
                float dToTarget = Mathf.dst(goalX, goalY, target.x(), target.y());
                if (dToTarget < minStandOff && dToTarget > 0.01f) {
                    float dx = (goalX - target.x()) / dToTarget;
                    float dy = (goalY - target.y()) / dToTarget;
                    goalX = target.x() + dx * minStandOff;
                    goalY = target.y() + dy * minStandOff;
                }
            }
        }

        // Strict fog-of-war: non-scout units never advance blindly into undiscovered tiles
        if (!slot.vanguardScout() && !FogHelper.isDiscoveredWorld(unit.team(), goalX, goalY)) {
            float[] safe = clampToDiscovered(unit.x, unit.y, goalX, goalY);
            goalX = safe[0];
            goalY = safe[1];
        }

        float stopTol = Math.max(10f, unit.hitSize * 0.6f);
        float dst = unit.dst(goalX, goalY);
        if (dst > stopTol) {
            moveWithObstacleAvoidance(goalX, goalY, slot.role());
        } else {
            if (target != null && !invalid(target)) {
                unit.lookAt(target);
            } else {
                float facing = commander.activeFacingRad();
                unit.lookAt(unit.x + Mathf.cos(facing) * 40f, unit.y + Mathf.sin(facing) * 40f);
            }
        }
    }

    /** Adjusts the desired goal position outside threatening turret ranges without oscillation. */
    private float[] applySiegeKiting(float goalX, float goalY) {
        List<ThreatMap.TurretThreat> turrets = commander.cachedVisibleTurrets();
        if (turrets.isEmpty()) return new float[]{goalX, goalY};

        float adjX = goalX;
        float adjY = goalY;
        float unitRadius = unit.hitSize * 0.5f;

        for (ThreatMap.TurretThreat t : turrets) {
            if (t.range() > SCATHE_MAX_KITE_RANGE) continue;
            float safeRadius = t.range() + unitRadius + 20f;
            float dx = adjX - t.x();
            float dy = adjY - t.y();
            float d = Mathf.len(dx, dy);
            if (d < safeRadius) {
                if (d < 0.01f) {
                    dx = unit.x - t.x();
                    dy = unit.y - t.y();
                    d = Math.max(0.01f, Mathf.len(dx, dy));
                }
                adjX = t.x() + (dx / d) * safeRadius;
                adjY = t.y() + (dy / d) * safeRadius;
            }
        }

        // Keep current target within ~92% of weapon range if possible
        if (target != null && !invalid(target)) {
            float maxDesired = unit.range() * 0.92f;
            float dTarget = Mathf.dst(adjX, adjY, target.x(), target.y());
            if (dTarget > maxDesired && dTarget > 0.01f) {
                float pull = (dTarget - maxDesired) / dTarget;
                adjX += (target.x() - adjX) * pull * 0.35f;
                adjY += (target.y() - adjY) * pull * 0.35f;
            }
        }
        return new float[]{adjX, adjY};
    }

    private float[] clampToDiscovered(float fromX, float fromY, float toX, float toY) {
        float dx = toX - fromX;
        float dy = toY - fromY;
        float len = Mathf.len(dx, dy);
        if (len < 1f) return new float[]{fromX, fromY};

        int steps = Math.min(24, Math.max(4, (int) (len / 12f)));
        float lastX = fromX;
        float lastY = fromY;
        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float sx = fromX + dx * t;
            float sy = fromY + dy * t;
            if (!FogHelper.isDiscoveredWorld(unit.team(), sx, sy)) {
                return new float[]{lastX, lastY};
            }
            lastX = sx;
            lastY = sy;
        }
        return new float[]{toX, toY};
    }

    private void moveWithObstacleAvoidance(float goalX, float goalY, UnitRole role) {
        float circleLen = unit.isFlying() ? 2f : Math.max(5f, unit.hitSize * 0.35f);
        if (unit.isFlying() || Vars.world == null) {
            moveTo(Tmp.v1.set(goalX, goalY), circleLen, 8f);
            if (target != null && !invalid(target) && unit.within(target, unit.range())) {
                unit.lookAt(target);
            }
            return;
        }

        // Stuck detection: if unit barely moves for 20 ticks, force immediate A* replan
        if (Mathf.dst(unit.x, unit.y, lastProgressX, lastProgressY) > 2.5f) {
            lastProgressX = unit.x;
            lastProgressY = unit.y;
            stuckTicks = 0f;
        } else {
            stuckTicks += arc.util.Time.delta;
        }
        boolean isStuck = stuckTicks >= 20f;
        boolean goalMoved = Mathf.dst(goalX, goalY, cachedGoalX, cachedGoalY) > 18f;

        if (!isStuck && !hasDirectBlockage(unit.x, unit.y, goalX, goalY, role)) {
            cachedPath = List.of();
            cachedPathIdx = 0;
            moveTo(Tmp.v1.set(goalX, goalY), circleLen, 8f);
            return;
        }

        if (cachedPath.isEmpty() || cachedPathIdx >= cachedPath.size() || goalMoved || isStuck || timer.get(timerTarget2, 30f)) {
            int sx = Vars.world.toTile(unit.x);
            int sy = Vars.world.toTile(unit.y);
            int gx = Vars.world.toTile(goalX);
            int gy = Vars.world.toTile(goalY);
            int prefClearance = unit.hitSize > 10f ? 1 : 0;
            List<int[]> path = findLocalGroundPath(sx, sy, gx, gy, role, prefClearance);
            if (path.isEmpty() && prefClearance > 0) {
                path = findLocalGroundPath(sx, sy, gx, gy, role, 0);
            }
            cachedPath = path;
            cachedPathIdx = path.size() > 1 ? 1 : 0;
            cachedGoalX = goalX;
            cachedGoalY = goalY;
            if (isStuck) stuckTicks = 0f;
        }

        if (cachedPath.size() > 1 && cachedPathIdx < cachedPath.size()) {
            // Advance along waypoints & pick the furthest visible waypoint (string-pulling)
            while (cachedPathIdx + 1 < cachedPath.size()) {
                float wx = cachedPath.get(cachedPathIdx)[0] * Vars.tilesize;
                float wy = cachedPath.get(cachedPathIdx)[1] * Vars.tilesize;
                if (unit.dst(wx, wy) <= Math.max(12f, unit.hitSize * 0.75f)) {
                    cachedPathIdx++;
                } else {
                    break;
                }
            }
            int lookIdx = cachedPathIdx;
            int maxLook = Math.min(cachedPath.size() - 1, cachedPathIdx + 5);
            for (int k = maxLook; k > cachedPathIdx; k--) {
                float kx = cachedPath.get(k)[0] * Vars.tilesize;
                float ky = cachedPath.get(k)[1] * Vars.tilesize;
                if (!hasDirectBlockage(unit.x, unit.y, kx, ky, role)) {
                    lookIdx = k;
                    break;
                }
            }
            cachedPathIdx = lookIdx;
            float wx = cachedPath.get(cachedPathIdx)[0] * Vars.tilesize;
            float wy = cachedPath.get(cachedPathIdx)[1] * Vars.tilesize;
            moveTo(Tmp.v1.set(wx, wy), circleLen, 8f);
            return;
        }

        // If A* could not find a path and unit is blocked, sidestep laterally instead of ramming the wall
        if (isStuck) {
            float dx = goalX - unit.x;
            float dy = goalY - unit.y;
            float len = Math.max(1f, Mathf.len(dx, dy));
            float sideSign = (unit.id % 2 == 0) ? 1f : -1f;
            float sx = unit.x + (-dy / len) * 28f * sideSign;
            float sy = unit.y + (dx / len) * 28f * sideSign;
            moveTo(Tmp.v1.set(sx, sy), circleLen, 8f);
            return;
        }

        moveTo(Tmp.v1.set(goalX, goalY), circleLen, 8f);
    }

    private boolean hasDirectBlockage(float x1, float y1, float x2, float y2, UnitRole role) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dst = Mathf.len(dx, dy);
        if (dst < 1f) return false;
        float nx = -dy / dst;
        float ny = dx / dst;
        float halfWidth = Math.max(4f, unit.hitSize * 0.45f);
        int checks = Math.min(18, Math.max(3, (int) (dst / 12f)));
        for (int i = 1; i < checks; i++) {
            float t = i / (float) checks;
            float cx = x1 + dx * t;
            float cy = y1 + dy * t;
            if (!isPassableTile(Vars.world.tileWorld(cx, cy), unit, role)) return true;
            if (!isPassableTile(Vars.world.tileWorld(cx + nx * halfWidth, cy + ny * halfWidth), unit, role)) return true;
            if (!isPassableTile(Vars.world.tileWorld(cx - nx * halfWidth, cy - ny * halfWidth), unit, role)) return true;
        }
        return false;
    }

    private List<int[]> findLocalGroundPath(int sx, int sy, int gx, int gy, UnitRole role, int clearance) {
        int w = Vars.world.width();
        int h = Vars.world.height();
        if (sx < 0 || sy < 0 || gx < 0 || gy < 0 || sx >= w || sy >= h || gx >= w || gy >= h) {
            return List.of();
        }
        int minX = Math.max(0, Math.min(sx, gx) - 28);
        int maxX = Math.min(w - 1, Math.max(sx, gx) + 28);
        int minY = Math.max(0, Math.min(sy, gy) - 28);
        int maxY = Math.min(h - 1, Math.max(sy, gy) + 28);
        int winW = maxX - minX + 1;
        int winH = maxY - minY + 1;

        boolean[][] blocked = new boolean[winW][winH];

        for (int lx = 0; lx < winW; lx++) {
            for (int ly = 0; ly < winH; ly++) {
                int wx = minX + lx;
                int wy = minY + ly;
                if (!FogHelper.isDiscovered(unit.team(), wx, wy) || !isPassableWithClearance(wx, wy, clearance, role)) {
                    blocked[lx][ly] = true;
                }
            }
        }
        blocked[sx - minX][sy - minY] = false;
        blocked[gx - minX][gy - minY] = false;

        List<int[]> localPath = GridPathfinder.findGridPath(winW, winH, blocked, null, sx - minX, sy - minY, gx - minX, gy - minY);
        if (localPath.isEmpty()) return localPath;

        for (int[] p : localPath) {
            p[0] += minX;
            p[1] += minY;
        }
        return localPath;
    }

    private boolean isPassableWithClearance(int tx, int ty, int clearance, UnitRole role) {
        if (clearance <= 0) {
            return isPassableTile(Vars.world.tile(tx, ty), unit, role);
        }
        for (int dx = -clearance; dx <= clearance; dx++) {
            for (int dy = -clearance; dy <= clearance; dy++) {
                if (!isPassableTile(Vars.world.tile(tx + dx, ty + dy), unit, role)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean isPassableTile(Tile tile, mindustry.gen.Unit unit, UnitRole role) {
        boolean flying = unit != null && unit.isFlying();
        boolean hovering = unit != null && unit.type != null && unit.type.hovering;
        return isPassableTile(tile, role, flying, hovering);
    }

    public static boolean isPassableTile(Tile tile, UnitRole role, boolean isFlying, boolean canHover) {
        if (tile == null) return false;
        boolean deep = tile.floor() != null && tile.floor().isDeep();
        return isPassableFlags(tile.solid(), deep, tile.build != null, role, isFlying, canHover);
    }

    /** Pure Erekir passability check (Elude hovers over deep liquids but cannot cross solid walls). */
    public static boolean isPassableFlags(
        boolean solid, boolean deepFloor, boolean hasBuild,
        UnitRole role, boolean isFlying, boolean canHover
    ) {
        if (isFlying) return true;
        if (canHover) return !solid;
        if (deepFloor) return false;
        if (role == UnitRole.MECH_SUPPORT) {
            return !solid || hasBuild;
        }
        return !solid;
    }
}
