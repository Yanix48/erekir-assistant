package erekirassistant.defense;

import erekirassistant.army.ThreatMap;

import java.util.List;

/**
 * Shared tactical advisor bridging Defense and Army systems via {@link ThreatMap}:
 * evaluates turret kill-zone overlap, finds unprotected remote drills/factories,
 * and decides wounded-unit retreat thresholds.
 */
public final class DefenseCoverageAdvisor {
    public record AssetPoint(String label, float x, float y, float priority) {}

    private DefenseCoverageAdvisor() {}

    /**
     * Scores a candidate allied turret position based on how well it covers a target point
     * without creating excessive (>3) redundant turret overlap.
     */
    public static double scoreTurretPlacement(
        List<ThreatMap.TurretThreat> existingAlliedTurrets,
        float candX,
        float candY,
        float candRange,
        float defendPointX,
        float defendPointY
    ) {
        double distToPoint = Math.hypot(candX - defendPointX, candY - defendPointY);
        if (distToPoint > candRange) return -1000.0;

        int existingCov = ThreatMap.countCoveringTurrets(existingAlliedTurrets, defendPointX, defendPointY);
        // Ideal kill-box overlap is 2-3 turrets; 0->1 or 1->2 gives highest bonus, >3 has diminishing returns.
        double coverageBonus = existingCov == 0 ? 120.0 : (existingCov == 1 ? 85.0 : (existingCov == 2 ? 45.0 : 10.0));
        return coverageBonus - distToPoint * 0.15;
    }

    /**
     * Finds the highest-priority remote production asset (drill/factory) that currently has
     * zero allied turret coverage and lies closest to known enemy threats.
     */
    public static AssetPoint findMostVulnerableAsset(
        List<AssetPoint> assets,
        List<ThreatMap.TurretThreat> alliedTurrets,
        List<ThreatMap.TurretThreat> enemyThreats
    ) {
        if (assets == null || assets.isEmpty()) return null;
        AssetPoint best = null;
        double bestScore = -Double.MAX_VALUE;
        for (AssetPoint a : assets) {
            int cov = ThreatMap.countCoveringTurrets(alliedTurrets, a.x(), a.y());
            if (cov > 0) continue; // already protected
            double threatProx = 0.0;
            if (enemyThreats != null && !enemyThreats.isEmpty()) {
                double minDist = Double.MAX_VALUE;
                for (ThreatMap.TurretThreat et : enemyThreats) {
                    minDist = Math.min(minDist, Math.hypot(a.x() - et.x(), a.y() - et.y()));
                }
                threatProx = 500.0 / Math.max(32.0, minDist);
            }
            double score = a.priority() + threatProx;
            if (score > bestScore) {
                bestScore = score;
                best = a;
            }
        }
        return best;
    }

    /**
     * Returns true when a backline asset (power node/generator/long duct) has no nearby anti-air turret coverage,
     * leaving it vulnerable to flyers bypassing ground walls and lava.
     */
    public static boolean isExposedToAirFlank(
        float assetX, float assetY, List<ThreatMap.TurretThreat> alliedAaTurrets
    ) {
        return ThreatMap.countCoveringTurrets(alliedAaTurrets, assetX, assetY) == 0;
    }

    /** Returns true when a combat unit should disengage toward a repair point or core. */
    public static boolean shouldRetreatForRepair(float hpFraction, boolean insideEnemyTurretRange) {
        if (hpFraction <= 0.35f) return true;
        return insideEnemyTurretRange && hpFraction <= 0.52f;
    }
}
