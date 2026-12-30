package erekirassistant.army;

import erekirassistant.planning.PerformanceCache;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.unit.MissileUnitType;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.ArrayList;
import java.util.List;

/**
 * Fog-aware threat scanner for enemy turrets, combat units, missiles, spawners, and cores.
 */
public final class ThreatMap {
    public record TurretThreat(float x, float y, float range, String blockName) {}

    private ThreatMap() {}

    public static List<TurretThreat> visibleEnemyTurrets(Team allyTeam) {
        if (allyTeam == null || Groups.build == null) return List.of();
        return PerformanceCache.getOrScanTurrets(allyTeam, () -> {
            List<TurretThreat> list = new ArrayList<>();
            for (Building b : Groups.build) {
                if (b == null || b.dead || b.team == Team.derelict || b.team == allyTeam) continue;
                if (!(b.block instanceof Turret turret)) continue;
                if (!FogHelper.isDiscoveredWorld(allyTeam, b.x, b.y)) continue;
                float effectiveRange = turret.range;
                if (turret instanceof mindustry.world.blocks.defense.turrets.ItemTurret it && it.ammoTypes != null) {
                    float maxBonus = 0f;
                    for (var entry : it.ammoTypes.entries()) {
                        if (entry.value != null && entry.value.rangeChange > maxBonus) {
                            maxBonus = entry.value.rangeChange;
                        }
                    }
                    effectiveRange += maxBonus;
                }
                list.add(new TurretThreat(b.x, b.y, effectiveRange, turret.localizedName != null ? turret.localizedName : turret.name));
            }
            return list;
        });
    }

    public static boolean isInsideTurretRange(List<TurretThreat> threats, float wx, float wy, float safetyMargin) {
        if (threats == null) return false;
        for (TurretThreat t : threats) {
            float dx = wx - t.x();
            float dy = wy - t.y();
            float r = t.range() + safetyMargin;
            if (dx * dx + dy * dy <= r * r) return true;
        }
        return false;
    }

    /** Returns the nearest fog-visible enemy threat [x, y] or null if none visible. */
    public static float[] nearestVisibleThreat(Team allyTeam, float fromX, float fromY) {
        if (allyTeam == null) return null;
        float bestDst2 = Float.MAX_VALUE;
        float bestX = 0f;
        float bestY = 0f;
        boolean found = false;

        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u.dead || u.type == null || u.team == Team.derelict || u.team == allyTeam) continue;
                if (!u.type.playerControllable && !(u.type instanceof MissileUnitType)) continue;
                if (!FogHelper.isVisibleWorld(allyTeam, u.x, u.y)) continue;
                float d2 = dst2(fromX, fromY, u.x, u.y);
                if (d2 < bestDst2) {
                    bestDst2 = d2;
                    bestX = u.x;
                    bestY = u.y;
                    found = true;
                }
            }
        }

        if (Groups.build != null) {
            for (Building b : Groups.build) {
                if (b == null || b.dead || b.team == Team.derelict || b.team == allyTeam) continue;
                if (!(b.block instanceof Turret) && !(b.block instanceof CoreBlock)) continue;
                if (!FogHelper.isDiscoveredWorld(allyTeam, b.x, b.y)) continue;
                float d2 = dst2(fromX, fromY, b.x, b.y);
                if (d2 < bestDst2) {
                    bestDst2 = d2;
                    bestX = b.x;
                    bestY = b.y;
                    found = true;
                }
            }
        }

        if (!found && Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile spawn : Vars.spawner.getSpawns()) {
                if (spawn == null || !FogHelper.isDiscovered(allyTeam, spawn.x, spawn.y)) continue;
                float d2 = dst2(fromX, fromY, spawn.worldx(), spawn.worldy());
                if (d2 < bestDst2) {
                    bestDst2 = d2;
                    bestX = spawn.worldx();
                    bestY = spawn.worldy();
                    found = true;
                }
            }
        }

        return found ? new float[]{bestX, bestY} : null;
    }

    private static float dst2(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return dx * dx + dy * dy;
    }

    /**
     * Evaluates route danger between two world points by sampling points along the segment
     * and counting how many enemy turret zones overlap the path.
     */
    public static int routeDangerScore(
        List<TurretThreat> threats, float x1, float y1, float x2, float y2, float safetyMargin
    ) {
        if (threats == null || threats.isEmpty()) return 0;
        double dist = Math.hypot(x2 - x1, y2 - y1);
        int samples = Math.max(2, (int) Math.ceil(dist / 32.0));
        int hits = 0;
        for (int i = 0; i <= samples; i++) {
            float t = (float) i / samples;
            float sx = x1 + (x2 - x1) * t;
            float sy = y1 + (y2 - y1) * t;
            for (TurretThreat tt : threats) {
                float r = tt.range() + safetyMargin;
                float dx = sx - tt.x();
                float dy = sy - tt.y();
                if (dx * dx + dy * dy <= r * r) {
                    hits++;
                }
            }
        }
        return hits;
    }

    /** Counts how many turrets cover a given world point (for mutual overlap & gap analysis). */
    public static int countCoveringTurrets(List<TurretThreat> turrets, float wx, float wy) {
        if (turrets == null || turrets.isEmpty()) return 0;
        int count = 0;
        for (TurretThreat t : turrets) {
            float dx = wx - t.x();
            float dy = wy - t.y();
            if (dx * dx + dy * dy <= t.range() * t.range()) count++;
        }
        return count;
    }

    /** Computes a safe standoff world point along the approach vector from {@code (fromX, fromY)} to {@code (targetX, targetY)}. */
    public static float[] safeStandoffPoint(
        List<TurretThreat> threats, float fromX, float fromY, float targetX, float targetY, float desiredRange
    ) {
        double angle = Math.atan2(targetY - fromY, targetX - fromX);
        for (float extra = 0f; extra <= 160f; extra += 32f) {
            float r = desiredRange + extra;
            float sx = (float) (targetX - Math.cos(angle) * r);
            float sy = (float) (targetY - Math.sin(angle) * r);
            if (!isInsideTurretRange(threats, sx, sy, 16f)) {
                return new float[]{sx, sy};
            }
        }
        return new float[]{
            (float) (targetX - Math.cos(angle) * desiredRange),
            (float) (targetY - Math.sin(angle) * desiredRange)
        };
    }
}
