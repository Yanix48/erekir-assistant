package erekirassistant.defense;

import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.planning.PlanStep;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.entities.bullet.BulletType;
import mindustry.type.Item;
import mindustry.world.Block;
import erekirassistant.safety.SafeBuild;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.List;
import java.util.Set;

/**
 * Evaluates enemy threat risk at newly planned mining sites.
 * If a drill is exposed and uncovered by allied turrets or combat units,
 * proposes adding and connecting an Erekir turret (+ protective wall) in the same plan.
 */
public final class MiningThreatAdvisor {
    private MiningThreatAdvisor() {}

    public static void evaluateAndProtect(
        int drillX,
        int drillY,
        int drillSize,
        Item minedItem,
        Team team,
        CoreBuild core,
        Set<Long> occupied,
        List<PlanStep> outSteps,
        List<String> outWarnings
    ) {
        if (Vars.state == null || Vars.world == null || team == null || core == null) return;
        if (!Vars.state.rules.waves && !Vars.state.rules.attackMode) return;

        int[] threat = findNearestThreat(drillX, drillY, team);
        if (threat == null) return;

        if (!isExposed(drillX, drillY, core, threat)) return;
        if (isCoveredByTurretOrUnit(drillX, drillY, team, outSteps)) return;

        Block turret = pickMiningDefenseTurret(minedItem);
        if (turret == null) return;

        double dx = threat[0] - drillX;
        double dy = threat[1] - drillY;
        double len = Math.max(1.0, Math.hypot(dx, dy));
        double dirX = dx / len;
        double dirY = dy / len;

        int idealX = clampX(drillX + (int)Math.round(dirX * 4));
        int idealY = clampY(drillY + (int)Math.round(dirY * 4));
        int[] turretSite = findValidSite(idealX, idealY, turret, team, occupied, 5);
        if (turretSite == null) return;

        int tx = turretSite[0];
        int ty = turretSite[1];
        markFootprint(tx, ty, turret.size, occupied);
        outSteps.add(new PlanStep(
            tx, ty, turret.name, 0,
            "Прикрытие добычи: " + turret.localizedName + " · (" + tx + ", " + ty + ")"
        ));

        // Optional compact front wall
        Block wall = pickCompactWall();
        if (wall != null) {
            double perpX = -dirY;
            double perpY = dirX;
            for (int k = -1; k <= 1; k++) {
                int wx = clampX(tx + (int)Math.round(dirX * 2 + perpX * k));
                int wy = clampY(ty + (int)Math.round(dirY * 2 + perpY * k));
                if (FogHelper.isDiscovered(team, wx, wy)
                    && SafeBuild.canPlace(wall, team, wx, wy, 0, occupied)
                    && !overlaps(wx, wy, wall.size, occupied)) {
                    markFootprint(wx, wy, wall.size, occupied);
                    outSteps.add(new PlanStep(
                        wx, wy, wall.name, 0,
                        "Стена прикрытия: " + wall.localizedName + " · (" + wx + ", " + wy + ")"
                    ));
                }
            }
        }

        // Connect power if needed
        if (turret.hasPower && turret.consPower != null) {
            outSteps.addAll(PowerRouter.routePowerToRect(tx, ty, turret.size, team, occupied));
        }

        // Prefer tapping an existing rich ammo line via DuctRouter; never unload from Erekir cores (unloadable == false)
        boolean ammoConnected = false;
        Item ammo = turret == Blocks.diffuse ? Items.graphite
            : (minedItem == Items.tungsten ? Items.tungsten : Items.beryllium);
        List<PlanStep> tappedAmmo = new DuctThroughputPlanner().tapExistingItemLine(
            ammo, tx, ty, turret.size, team, occupied, outSteps,
            "Боеприпасы для прикрытия (" + ammo.localizedName + ")", 1.0f
        );
        if (!tappedAmmo.isEmpty()) {
            outSteps.addAll(tappedAmmo);
            ammoConnected = true;
        }
        if (!ammoConnected) {
            Building src = null;
            double bestD = 52.0;
            if (team.data() != null) for (Building b : team.data().buildings) {
                if (b == null || b.dead || b.block == null || !b.block.outputsItems()) continue;
                if (b.block instanceof CoreBlock) continue;
                if (b.items == null || b.items.get(ammo) <= 0) continue;
                double d = Math.hypot(b.tileX() - tx, b.tileY() - ty);
                if (d < bestD) { bestD = d; src = b; }
            }
            if (src != null) {
                List<PlanStep> ammoRoute = GridPathfinder.routeRectToRect(
                    src.tileX(), src.tileY(), src.block.size, tx, ty, turret.size,
                    Blocks.duct, Blocks.ductBridge, team, occupied,
                    "Боеприпасы для прикрытия (" + ammo.localizedName + ")", ammo
                );
                if (!ammoRoute.isEmpty()) {
                    outSteps.addAll(ammoRoute);
                    ammoConnected = true;
                }
            }
        }

        outWarnings.add("У точки добычи (" + drillX + ", " + drillY
            + ") есть риск атаки врага и нет прикрытия — в схему добавлена турель «"
            + turret.localizedName + (ammoConnected ? "» с подачей боеприпасов." : "» (подведите боеприпасы от бура/линии — выгрузка из ядра на Эрекире отключена)."));
    }

    private static boolean isExposed(int drillX, int drillY, CoreBuild core, int[] threat) {
        double distToThreat = Math.hypot(drillX - threat[0], drillY - threat[1]);
        double distToCore = Math.hypot(drillX - core.tileX(), drillY - core.tileY());
        double coreToThreat = Math.hypot(core.tileX() - threat[0], core.tileY() - threat[1]);
        return distToThreat <= 55.0 || (distToCore >= 20.0 && distToThreat < coreToThreat);
    }

    private static boolean isCoveredByTurretOrUnit(int drillX, int drillY, Team team, List<PlanStep> plannedSteps) {
        if (team.data() != null) for (Building b : team.data().buildings) {
            if (b.block instanceof Turret turret && turret.targetGround) {
                double rangeTiles = effectiveTurretRangeTiles(b);
                if (Math.hypot(b.tileX() - drillX, b.tileY() - drillY) <= rangeTiles) {
                    return true;
                }
            }
        }
        for (PlanStep st : plannedSteps) {
            Block b = st.resolveBlock();
            if (b instanceof Turret t && t.targetGround) {
                double rangeTiles = effectiveTurretRangeTiles(t, null);
                if (Math.hypot(st.x() - drillX, st.y() - drillY) <= rangeTiles) {
                    return true;
                }
            }
        }
        int nearbyCombatUnits = 0;
        if (team.data() != null) for (Unit u : team.data().units) {
            if (u.type != null && u.type.canAttack && Math.hypot(u.tileX() - drillX, u.tileY() - drillY) <= 18.0) {
                if (++nearbyCombatUnits >= 2) return true;
            }
        }
        return false;
    }

    private static int[] findNearestThreat(int x, int y, Team team) {
        int[] best = null;
        double bestDist = Double.MAX_VALUE;
        if (Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile s : Vars.spawner.getSpawns()) {
                if (!FogHelper.isDiscovered(team, s.x, s.y)) continue;
                double d = Math.hypot(s.x - x, s.y - y);
                if (d < bestDist) {
                    bestDist = d;
                    best = new int[]{s.x, s.y};
                }
            }
        }
        if (Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td.team == team || td.team == Team.derelict || td.core() == null) continue;
                if (!FogHelper.isDiscovered(team, td.core().tileX(), td.core().tileY())) continue;
                double d = Math.hypot(td.core().tileX() - x, td.core().tileY() - y);
                if (d < bestDist) {
                    bestDist = d;
                    best = new int[]{td.core().tileX(), td.core().tileY()};
                }
            }
        }
        return best;
    }

    private static Block pickMiningDefenseTurret(Item minedItem) {
        if (minedItem == Items.graphite && Blocks.diffuse.unlockedNow() && Blocks.diffuse.environmentBuildable()) {
            return Blocks.diffuse;
        }
        if (Blocks.breach.unlockedNow() && Blocks.breach.environmentBuildable()) return Blocks.breach;
        if (Blocks.diffuse.unlockedNow() && Blocks.diffuse.environmentBuildable()) return Blocks.diffuse;
        return null;
    }

    private static Block pickCompactWall() {
        DefensePlanFactory.WallMaterial pref = DefensePlanFactory.preferredWallMaterial();
        if (pref != null && pref != DefensePlanFactory.WallMaterial.AUTO) {
            Block preferred = pref.pickCompactBlock();
            if (preferred != null) return preferred;
        }
        if (Blocks.tungstenWall.unlockedNow() && Blocks.tungstenWall.environmentBuildable()) return Blocks.tungstenWall;
        if (Blocks.berylliumWall.unlockedNow() && Blocks.berylliumWall.environmentBuildable()) return Blocks.berylliumWall;
        return null;
    }

    private static int[] findValidSite(int cx, int cy, Block block, Team team, Set<Long> occupied, int maxRadius) {
        for (int r = 0; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int tx = cx + dx;
                    int ty = cy + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    if (!SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) continue;
                    if (overlaps(tx, ty, block.size, occupied)) continue;
                    return new int[]{tx, ty};
                }
            }
        }
        return null;
    }

    private static boolean overlaps(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    private static int clampX(int x) {
        return Math.max(2, Math.min(Vars.world.width() - 3, x));
    }

    private static int clampY(int y) {
        return Math.max(2, Math.min(Vars.world.height() - 3, y));
    }

    /**
     * Pre-placement deposit safety score: penalizes deposits near visible enemy turrets,
     * spawners, or enemy cores so MiningPlanFactory develops safe rear deposits first.
     */
    public static double threatPenalty(int x, int y, Team team) {
        if (Vars.state == null || Vars.world == null || team == null) return 0.0;
        if (!Vars.state.rules.waves && !Vars.state.rules.attackMode) return 0.0;

        double penalty = 0.0;
        if (Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td.team == team || td.team == Team.derelict) continue;
                for (Building b : td.buildings) {
                    if (b == null || b.dead || !(b.block instanceof Turret)) continue;
                    if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
                    double rangeTiles = effectiveTurretRangeTiles(b);
                    double d = Math.hypot(b.tileX() - x, b.tileY() - y);
                    penalty += computeTurretPenalty(d, rangeTiles);
                }
                if (td.core() != null && FogHelper.isDiscovered(team, td.core().tileX(), td.core().tileY())) {
                    double dc = Math.hypot(td.core().tileX() - x, td.core().tileY() - y);
                    penalty += computeSpawnerPenalty(dc);
                }
            }
        }
        if (Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile sp : Vars.spawner.getSpawns()) {
                if (!FogHelper.isDiscovered(team, sp.x, sp.y)) continue;
                double ds = Math.hypot(sp.x - x, sp.y - y);
                penalty += computeSpawnerPenalty(ds);
            }
        }
        return penalty;
    }

    public static double computeTurretPenalty(double distTiles, double turretRangeTiles) {
        if (distTiles <= turretRangeTiles + 6.0) return 10000.0;
        if (distTiles <= turretRangeTiles + 20.0) return 2500.0;
        return 0.0;
    }

    public static double computeSpawnerPenalty(double distTiles) {
        if (distTiles <= 32.0) return 1200.0;
        if (distTiles <= 48.0) return 400.0;
        return 0.0;
    }


    public static double effectiveTurretRangeTiles(Building b) {
        if (b == null || !(b.block instanceof Turret turret)) return 0.0;
        BulletType loaded = (b instanceof Turret.TurretBuild tb && tb.hasAmmo()) ? tb.peekAmmo() : null;
        return effectiveTurretRangeTiles(turret, loaded);
    }

    public static double effectiveTurretRangeTiles(Turret turret, BulletType loadedAmmo) {
        if (turret == null) return 0.0;
        float rangePx = turret.range;
        if (loadedAmmo != null) {
            rangePx += loadedAmmo.rangeChange;
        } else if (turret instanceof ItemTurret it && it.ammoTypes != null && !it.ammoTypes.isEmpty()) {
            float maxBonus = 0f;
            for (BulletType bt : it.ammoTypes.values()) {
                if (bt != null && bt.rangeChange > maxBonus) {
                    maxBonus = bt.rangeChange;
                }
            }
            rangePx += maxBonus;
        }
        return Math.max(1.0, rangePx / Vars.tilesize);
    }
}
