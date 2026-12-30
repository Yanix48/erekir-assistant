package erekirassistant.army;

import erekirassistant.sector.FogHelper;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.type.unit.MissileUnitType;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitBlock;

/**
 * Tactical target scoring for focus fire on Erekir.
 * Strictly respects live fog-of-war visibility for units and discovered status for buildings.
 */
public final class TargetScorer {
    private TargetScorer() {}

    public static Teamc findBestTarget(Unit unit, FormationType formation) {
        if (unit == null || unit.dead || unit.type == null) return null;

        float searchRange = Math.max(unit.range() * 1.15f, 160f);
        boolean canHitAir = unit.type.targetAir;
        boolean canHitGround = unit.type.targetGround;
        boolean antiAirSpec = UnitClassifier.isAntiAirSpecialist(unit.type);
        Team myTeam = unit.team();

        Teamc best = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        if (Groups.unit != null) {
            for (Unit enemy : Groups.unit) {
                if (enemy == null || enemy.dead || enemy.type == null || enemy.team == Team.derelict || enemy.team == myTeam) continue;
                if (!enemy.hittable()) continue;
                if (enemy.isFlying() && !canHitAir) continue;
                if (!enemy.isFlying() && !canHitGround) continue;
                if (!FogHelper.isVisibleWorld(myTeam, enemy.x, enemy.y)) continue;

                float dst = unit.dst(enemy);
                if (dst > searchRange) continue;

                double score = scoreEnemyUnit(enemy, dst, antiAirSpec);
                if (score > bestScore) {
                    bestScore = score;
                    best = enemy;
                }
            }
        }

        if (canHitGround && Groups.build != null) {
            for (Building b : Groups.build) {
                if (b == null || b.dead || b.block == null || !b.block.targetable || b.team == Team.derelict || b.team == myTeam) continue;
                if (!FogHelper.isDiscoveredWorld(myTeam, b.x, b.y)) continue;

                float dst = unit.dst(b);
                if (dst > searchRange) continue;

                double score = scoreEnemyBuilding(b, dst, formation);
                if (score > bestScore) {
                    bestScore = score;
                    best = b;
                }
            }
        }

        return best;
    }

    /** Pure scoring helper for unit targets (higher is better). */
    public static double scoreEnemyUnit(boolean isFlying, boolean isMissile, float hpRatio, float dst, boolean antiAirSpecialist) {
        double base = 120.0;
        if (isMissile) {
            base += antiAirSpecialist ? 140.0 : 50.0;
        } else if (isFlying && antiAirSpecialist) {
            base += 80.0;
        }
        base += (1.0 - Math.max(0f, Math.min(1f, hpRatio))) * 65.0;
        base -= dst * 0.15;
        return base;
    }

    private static double scoreEnemyUnit(Unit enemy, float dst, boolean antiAirSpecialist) {
        float hpRatio = enemy.maxHealth > 0f ? enemy.health / enemy.maxHealth : 1f;
        boolean isMissile = enemy.type instanceof MissileUnitType;
        return scoreEnemyUnit(enemy.isFlying(), isMissile, hpRatio, dst, antiAirSpecialist);
    }

    private static double scoreEnemyBuilding(Building b, float dst, FormationType formation) {
        String name = b.block.name != null ? b.block.name : "";
        boolean isTurret = b.block instanceof Turret;
        boolean isCore = b.block instanceof CoreBlock;
        boolean isPower = b.block instanceof PowerGenerator || b.block instanceof PowerNode;
        boolean isSupplyLine = b.block instanceof Duct || b.block instanceof Conduit;
        boolean isUnitFactory = b.block instanceof UnitBlock;
        boolean isCrafter = b.block instanceof GenericCrafter;
        float hpRatio = b.maxHealth > 0f ? b.health / b.maxHealth : 1f;
        double base = scoreEnemyBuildingMetrics(
            name, isTurret, isCore, isPower, isSupplyLine, isUnitFactory, isCrafter, hpRatio, dst, formation
        );
        if (isTurret && b.efficiency <= 0.05f) {
            base -= 45.0; // unpowered or ammo-starved enemy turret is less urgent
        }
        return base;
    }

    /** Surgical raid scoring: prioritizes starving turrets (supply ducts/pipes & power nodes) and stopping enemy production (UnitFactory/Core). */
    public static double scoreEnemyBuildingMetrics(
        String name,
        boolean isTurret,
        boolean isCore,
        boolean isPowerOrNode,
        boolean isSupplyLine,
        boolean isUnitFactory,
        boolean isCrafter,
        float hpRatio,
        float dst,
        FormationType formation
    ) {
        double score = 30.0;
        boolean flank = formation == FormationType.FLANK_ENVELOPMENT;
        if (isTurret) {
            score = 150.0 + turretThreatWeight(name);
        } else if (isCore) {
            score = 160.0; // destroying enemy core stops expansion/cap
        } else if ("regen-projector".equals(name) || "build-tower".equals(name)) {
            score = 155.0; // snipe enemy repair/build support towers
        } else if (isUnitFactory) {
            score = flank ? 170.0 : 145.0; // stop enemy unit production early
        } else if (isPowerOrNode) {
            score = flank ? 180.0 : 115.0; // snipe beam nodes & generators to shut down turrets
        } else if (isSupplyLine) {
            score = flank ? 155.0 : 95.0;  // cut ammo ducts & fuel/water conduits
        } else if (isCrafter) {
            score = flank ? 130.0 : 75.0;
        }
        score += (1.0 - Math.max(0f, Math.min(1f, hpRatio))) * 50.0;
        score -= dst * 0.12;
        return score;
    }

    public static double turretThreatWeight(String blockName) {
        if (blockName == null) return 10.0;
        return switch (blockName) {
            case "malign", "smite", "scathe" -> 80.0;
            case "titan", "afflict", "lustre" -> 65.0;
            case "disperse", "sublimate" -> 45.0;
            case "diffuse", "breach" -> 25.0;
            default -> 20.0;
        };
    }
}
