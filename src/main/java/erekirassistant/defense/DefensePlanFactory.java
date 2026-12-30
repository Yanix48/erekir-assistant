package erekirassistant.defense;

import erekirassistant.i18n.Loc;

import arc.math.geom.Geometry;
import erekirassistant.army.ThreatMap;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.LiquidRouter;
import erekirassistant.logistics.LiquidThroughputPlanner;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.production.RecipeSolver;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Plans systematic Erekir defensive lines (walls, turret battery, regen, power, ammo) at a player-chosen spot or chokepoint. */
public final class DefensePlanFactory {
    public enum DefensePreset {
        FULL_LINE("Полный рубеж (стена от скалы до скалы + 3 турели + поддержка)", 3, true, 10),
        ECHELON_BASTION("Эшелонированный бастион (2 линии турелей + ремонт + ПТО)", 4, true, 10),
        KILL_BOX("Огневой мешок (фланговые стены + перекрёстный огонь)", 3, true, 9),
        BATTERY("Укреплённая батарея (стена + 2 турели + боеприпасы)", 2, false, 8),
        ANTI_AIR("ПВО-зонтик (защита от авиации + радар)", 3, true, 6),
        OUTPOST("Быстрый блокпост (1 турель + короткая стена)", 1, false, 4);

        public final String title;
        public final int maxTurrets;
        public final boolean includeSupport;
        public final int maxWallHalfSpan;

        DefensePreset(String title, int maxTurrets, boolean includeSupport, int maxWallHalfSpan) {
            this.title = title;
            this.maxTurrets = maxTurrets;
            this.includeSupport = includeSupport;
            this.maxWallHalfSpan = maxWallHalfSpan;
        }

        public String displayTitle() {
            return switch (this) {
                case FULL_LINE -> Loc.tr("Full line (wall-to-wall + 3 turrets + support)", title);
                case ECHELON_BASTION -> Loc.tr("Echelon bastion (2 turret rows + regen + AA)", title);
                case KILL_BOX -> Loc.tr("Kill box (flank walls + crossfire)", title);
                case BATTERY -> Loc.tr("Fortified battery (wall + 2 turrets + ammo)", title);
                case ANTI_AIR -> Loc.tr("Anti-air umbrella (AA defense + radar)", title);
                case OUTPOST -> Loc.tr("Quick outpost (1 turret + short wall)", title);
            };
        }
    }

    public enum WallMaterial {
        AUTO("Авто (лучшая открытая)"),
        BERYLLIUM("Бериллий", Blocks.berylliumWallLarge, Blocks.berylliumWall),
        TUNGSTEN("Вольфрам", Blocks.tungstenWallLarge, Blocks.tungstenWall),
        SURGE("Усиленный сплав", Blocks.reinforcedSurgeWallLarge, Blocks.reinforcedSurgeWall),
        CARBIDE("Карбид", Blocks.carbideWallLarge, Blocks.carbideWall),
        SHIELDED("Щитовая стена", Blocks.shieldedWall);

        public final String title;
        private final Block[] blocks;

        WallMaterial(String title, Block... blocks) {
            this.title = title;
            this.blocks = blocks;
        }

        public String displayTitle() {
            return switch (this) {
                case AUTO -> Loc.tr("Auto (best unlocked)", title);
                case BERYLLIUM -> Loc.tr("Beryllium", title);
                case TUNGSTEN -> Loc.tr("Tungsten", title);
                case SURGE -> Loc.tr("Reinforced Surge", title);
                case CARBIDE -> Loc.tr("Carbide", title);
                case SHIELDED -> Loc.tr("Shielded Wall", title);
            };
        }

        public Block iconBlock() {
            return blocks.length > 0 ? blocks[0] : Blocks.berylliumWallLarge;
        }

        public boolean isUnlocked() {
            if (this == AUTO) return true;
            for (Block b : blocks) {
                if (b != null && b.unlockedNow() && b.environmentBuildable()) return true;
            }
            return false;
        }

        public Block pickBestBlock() {
            for (Block b : blocks) {
                if (b != null && b.unlockedNow() && b.environmentBuildable()) return b;
            }
            return null;
        }

        public Block pickCompactBlock() {
            for (int i = blocks.length - 1; i >= 0; i--) {
                Block b = blocks[i];
                if (b != null && b.unlockedNow() && b.environmentBuildable()) return b;
            }
            return null;
        }
    }

    private static volatile WallMaterial preferredWallMaterial = WallMaterial.AUTO;

    public static WallMaterial preferredWallMaterial() {
        return preferredWallMaterial;
    }

    public static void setPreferredWallMaterial(WallMaterial material) {
        preferredWallMaterial = material != null ? material : WallMaterial.AUTO;
    }

    public enum TurretRole {
        FRONTLINE,
        LONG_RANGE,
        ANTI_AIR
    }

    /** Classifies Erekir turrets into tactical lines: short-range front vs long-range artillery/anti-air back. */
    public static TurretRole classifyTurretRole(String blockName) {
        if (blockName == null) return TurretRole.FRONTLINE;
        return switch (blockName) {
            case "disperse" -> TurretRole.ANTI_AIR;
            case "afflict", "titan", "scathe", "smite", "malign" -> TurretRole.LONG_RANGE;
            default -> TurretRole.FRONTLINE;
        };
    }

    /** Pure helper: detects when a narrow natural rock ridge lets enemy AoE splash hit buildings behind it. */
    public static boolean isThinRockRidge(int rockThicknessTiles, float enemyAoERadiusTiles) {
        return rockThicknessTiles > 0 && rockThicknessTiles <= Math.max(2, (int) Math.ceil(enemyAoERadiusTiles));
    }

    private enum TurretFormation {
        LINE("Линейный строй"),
        TWO_TIER_ECHELON("Двухэшелонный строй"),
        FLANKING_KILL_BOX("Фланговый мешок"),
        ANTI_AIR_CLUSTER("ПВО-зонтик");

        final String label;
        TurretFormation(String label) { this.label = label; }
    }

    private DefensePlanFactory() {}

    public static AssistantPlan create() {
        return create(null, DefensePreset.FULL_LINE);
    }

    public static AssistantPlan create(Block preferredTurret, DefensePreset preset) {
        return create(preferredTurret, preset, preferredWallMaterial);
    }

    public static AssistantPlan create(Block preferredTurret, DefensePreset preset, WallMaterial wallMaterial) {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        if (team == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("Команда не определена."), PlanStatus.BLOCKED);
        }
        CoreBuild core = team.core();
        if (core == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("У команды нет ядра."), PlanStatus.BLOCKED);
        }
        int[] threat = findThreatCenter(core, team);
        int[] choke = findChokepoint(threat[0], threat[1], core.tileX(), core.tileY(), team);
        return createAtInternal(
            choke[0], choke[1], threat, true, preferredTurret,
            preset != null ? preset : DefensePreset.FULL_LINE,
            wallMaterial != null ? wallMaterial : preferredWallMaterial
        );
    }

    public static AssistantPlan createAt(int targetX, int targetY) {
        return createAt(targetX, targetY, null, DefensePreset.FULL_LINE, preferredWallMaterial);
    }

    public static AssistantPlan createAt(int targetX, int targetY, Block preferredTurret, DefensePreset preset) {
        return createAt(targetX, targetY, preferredTurret, preset, preferredWallMaterial);
    }

    public static AssistantPlan createAt(
        int targetX, int targetY, Block preferredTurret, DefensePreset preset, WallMaterial wallMaterial
    ) {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        if (team == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("Команда не определена."), PlanStatus.BLOCKED);
        }
        CoreBuild core = team.core();
        if (core == null) {
            return new AssistantPlan("Оборона", List.of(), List.of("У команды нет ядра."), PlanStatus.BLOCKED);
        }
        int tx = clampX(targetX);
        int ty = clampY(targetY);
        if (!FogHelper.isDiscovered(team, tx, ty)) {
            return new AssistantPlan("Оборона", List.of(),
                List.of("Выбранная точка скрыта туманом войны — выберите открытую область."), PlanStatus.BLOCKED);
        }
        int[] threat = findThreatCenterForPoint(core, team, tx, ty);
        return createAtInternal(
            tx, ty, threat, false, preferredTurret,
            preset != null ? preset : DefensePreset.FULL_LINE,
            wallMaterial != null ? wallMaterial : preferredWallMaterial
        );
    }

    private static AssistantPlan createAtInternal(
        int anchorX, int anchorY, int[] threat, boolean autoChoke, Block preferredTurret,
        DefensePreset preset, WallMaterial wallMaterial
    ) {
        Team team = Vars.player.team();
        CoreBuild core = team.core();

        Block turret;
        if (preferredTurret != null && preferredTurret.unlockedNow() && preferredTurret.environmentBuildable()) {
            turret = preferredTurret;
        } else if (preset == DefensePreset.ANTI_AIR && Blocks.disperse != null
            && Blocks.disperse.unlockedNow() && Blocks.disperse.environmentBuildable()) {
            turret = Blocks.disperse;
        } else {
            turret = pickTurretWithAi(team, core, anchorX, anchorY, threat);
        }
        WallMaterial effectiveWallMat = wallMaterial != null ? wallMaterial : WallMaterial.AUTO;
        Block wall = pickWall(effectiveWallMat);
        boolean wallFallback = false;
        if (wall == null && effectiveWallMat != WallMaterial.AUTO) {
            wall = pickWall(WallMaterial.AUTO);
            wallFallback = wall != null;
        }
        if (turret == null && wall == null) {
            return new AssistantPlan("Оборона", List.of(),
                List.of("Нет открытых турелей или стен для Эрекира."), PlanStatus.BLOCKED);
        }

        double[] dir = orientPassDirection(anchorX, anchorY, threat, core);
        double dirX = dir[0];
        double dirY = dir[1];
        double perpX = -dirY;
        double perpY = dirX;
        int turretRot = ((int) Math.round(Math.atan2(dirY, dirX) / (Math.PI / 2.0))) & 3;

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        List<PlanStep> allSteps = new ArrayList<>();
        List<PlanStep> wallSteps = new ArrayList<>();
        List<PlanStep> turretSteps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (wallFallback) {
            warnings.add("Материал стен «" + effectiveWallMat.title + "» ещё не открыт — использована стена «" + wall.localizedName + "».");
        }
        if (NeuralDefenseAdvisor.isEnabled() && turret != null) {
            warnings.add("ИИ-советник обороны: " + (autoChoke ? "подобран узкий проход (" + anchorX + ", " + anchorY + ")" : "учтена область (" + anchorX + ", " + anchorY + ")")
                + ", турель «" + turret.localizedName + "».");
        }
        List<PlanDependency> dependencies = new ArrayList<>();

        // 1. Seal the pass solidly rock-to-rock with zero gaps (using 1x1 compact wall fill for any remaining 1-tile slots)
        Block door = pickErekirDoor();
        Block compactWall = pickCompactWall(effectiveWallMat, wall);
        int negPassSpan = rayToSolid(anchorX, anchorY, -perpX, -perpY, 12);
        int posPassSpan = rayToSolid(anchorX, anchorY, perpX, perpY, 12);
        boolean openCorridorMode = false;
        int corridorDepth = 5;
        int wallExtentHalf = preset.maxWallHalfSpan;

        if (wall != null) {
            int stepSpacing = wall.size;
            int maxSpan = preset.maxWallHalfSpan;
            int maxNegTiles = Math.min(maxSpan * stepSpacing, negPassSpan);
            int maxPosTiles = Math.min(maxSpan * stepSpacing, posPassSpan);
            wallExtentHalf = Math.max(maxNegTiles, maxPosTiles);

            if (door != null) {
                placeWallSegment(anchorX, anchorY, door, team, occupied, wallSteps, allSteps);
                if (door.size == 1) {
                    int gx = clampX(anchorX + (int) Math.round(perpX));
                    int gy = clampY(anchorY + (int) Math.round(perpY));
                    placeWallSegment(gx, gy, door, team, occupied, wallSteps, allSteps);
                }
            } else {
                if (!placeWallSegment(anchorX, anchorY, wall, team, occupied, wallSteps, allSteps) && compactWall != null) {
                    placeWallSegment(anchorX, anchorY, compactWall, team, occupied, wallSteps, allSteps);
                }
            }

            for (int sign : new int[]{-1, 1}) {
                for (int k = 1; k <= maxSpan; k++) {
                    int wx = clampX(anchorX + (int) Math.round(perpX * sign * k * stepSpacing));
                    int wy = clampY(anchorY + (int) Math.round(perpY * sign * k * stepSpacing));
                    Tile centerTile = Vars.world.tile(wx, wy);
                    if (centerTile == null || centerTile.solid()) {
                        break; // reached natural rock boundary
                    }
                    placeWallSegment(wx, wy, wall, team, occupied, wallSteps, allSteps);
                }
            }

            // Second pass: seal every 1-tile gap along the entire wall span (edges, diagonal offsets, rock joints)
            if (compactWall != null) {
                sealWallLineGaps(
                    anchorX, anchorY, perpX, perpY, maxNegTiles, maxPosTiles,
                    compactWall, team, occupied, wallSteps, allSteps
                );
            }
            if (door != null) {
                warnings.add("В центре рубежа установлены ворота «" + door.localizedName + "» для выхода войск.");
            }
        }

        // Reserve the entire front zone in front of the wall line so logistics NEVER route under enemy fire or through the wall
        int reserveHalfWidth = Math.max(8, wallExtentHalf + 4);
        for (int f = 1; f <= 6; f++) {
            for (int s = -reserveHalfWidth; s <= reserveHalfWidth; s++) {
                int fx = clampX(anchorX + (int) Math.round(dirX * f + perpX * s));
                int fy = clampY(anchorY + (int) Math.round(dirY * f + perpY * s));
                occupied.add(GridPathfinder.pack(fx, fy));
            }
        }

        // 2. Place a battery of turrets behind the wall using AI-selected tactical formation
        TurretFormation formation = selectFormation(preset, openCorridorMode, negPassSpan + posPassSpan, turret);
        if (NeuralDefenseAdvisor.isEnabled()) {
            warnings.add("Построение турелей: " + formation.label + ".");
        }
        if (preset == DefensePreset.KILL_BOX && wall != null) {
            int wingDist = 3;
            for (int side : new int[]{-1, 1}) {
                for (int fwd = 1; fwd <= wingDist; fwd++) {
                    int kx = clampX(anchorX + (int) Math.round(dirX * fwd) + (int) Math.round(perpX * side * 4));
                    int ky = clampY(anchorY + (int) Math.round(dirY * fwd) + (int) Math.round(perpY * side * 4));
                    Tile kt = Vars.world.tile(kx, ky);
                    if (kt != null && !kt.solid()) {
                        placeWallSegment(kx, ky, wall, team, occupied, wallSteps, allSteps);
                    }
                }
            }
        }
        List<int[]> turretPositions = new ArrayList<>();
        if (turret != null) {
            int backDist = 2 + turret.size / 2;
            int turretSpacing = turret.size + 1;
            int secondLineDist = backDist + turret.size + 2;
            int[][] placements = switch (formation) {
                case FLANKING_KILL_BOX -> new int[][]{
                    {-(2 + turret.size / 2 + 1), backDist},
                    {(2 + turret.size / 2 + 1), backDist},
                    {0, corridorDepth + 2 + turret.size / 2},
                    {-turretSpacing, secondLineDist}
                };
                case TWO_TIER_ECHELON -> new int[][]{
                    {-turretSpacing / 2 - 1, backDist},
                    {turretSpacing / 2 + 1, backDist},
                    {-turretSpacing, secondLineDist},
                    {turretSpacing, secondLineDist}
                };
                case ANTI_AIR_CLUSTER -> new int[][]{
                    {0, backDist + 1},
                    {-turretSpacing, backDist + 2},
                    {turretSpacing, backDist + 2}
                };
                case LINE -> new int[][]{
                    {0, backDist},
                    {-turretSpacing, backDist},
                    {turretSpacing, backDist}
                };
            };
            int limit = Math.min(preset.maxTurrets, placements.length);
            for (int idx = 0; idx < limit; idx++) {
                Block slotTurret = (preferredTurret == null && (formation == TurretFormation.TWO_TIER_ECHELON || formation == TurretFormation.FLANKING_KILL_BOX))
                    ? pickEchelonSlotTurret(turret, idx, team, core)
                    : turret;
                int latOffset = placements[idx][0];
                int depthOffset = placements[idx][1];
                int candX = clampX(anchorX - (int) Math.round(dirX * depthOffset) + (int) Math.round(perpX * latOffset));
                int candY = clampY(anchorY - (int) Math.round(dirY * depthOffset) + (int) Math.round(perpY * latOffset));
                int[] pos = findValidSite(candX, candY, slotTurret, team, occupied, 4);
                if (pos == null && slotTurret != turret) {
                    slotTurret = turret;
                    pos = findValidSite(candX, candY, slotTurret, team, occupied, 4);
                }
                if (pos != null) {
                    markFootprint(pos[0], pos[1], slotTurret.size, occupied);
                    turretPositions.add(pos);
                    PlanStep ts = new PlanStep(pos[0], pos[1], slotTurret.name, turretRot,
                        "Турель «" + slotTurret.localizedName + "» за стеной · (" + pos[0] + ", " + pos[1] + ")");
                    turretSteps.add(ts);
                    allSteps.add(ts);
                }
            }
            if (turretPositions.isEmpty()) {
                warnings.add("Не найдено свободной площадки для турелей «" + turret.localizedName + "».");
            }
        }

        int centerTx = turretPositions.isEmpty() ? anchorX : turretPositions.get(0)[0];
        int centerTy = turretPositions.isEmpty() ? anchorY : turretPositions.get(0)[1];

        // 3. Place RegenProjector behind the turret battery if unlocked
        int[] regenPos = null;
        int regenStepIndex = -1;
        if (preset.includeSupport && Blocks.regenProjector.unlockedNow() && Blocks.regenProjector.environmentBuildable()) {
            int regenDist = turret != null ? (turret.size + 1) : 3;
            int rx = clampX(centerTx - (int) Math.round(dirX * regenDist));
            int ry = clampY(centerTy - (int) Math.round(dirY * regenDist));
            regenPos = findValidSite(rx, ry, Blocks.regenProjector, team, occupied, 5);
            if (regenPos != null) {
                markFootprint(regenPos[0], regenPos[1], Blocks.regenProjector.size, occupied);
                regenStepIndex = allSteps.size();
                allSteps.add(new PlanStep(regenPos[0], regenPos[1], Blocks.regenProjector.name, 0,
                    Blocks.regenProjector.localizedName + " для ремонта · (" + regenPos[0] + ", " + regenPos[1] + ")"));
            }
        }

        // 3b. Place ShockwaveTower & Radar behind the defensive line if unlocked
        int[] shockPos = null;
        int shockStepIndex = -1;
        if (preset.includeSupport && Blocks.shockwaveTower.unlockedNow() && Blocks.shockwaveTower.environmentBuildable()) {
            int sx = clampX(centerTx - (int) Math.round(dirX * 5) + (int) Math.round(perpX * 3));
            int sy = clampY(centerTy - (int) Math.round(dirY * 5) + (int) Math.round(perpY * 3));
            shockPos = findValidSite(sx, sy, Blocks.shockwaveTower, team, occupied, 5);
            if (shockPos != null) {
                markFootprint(shockPos[0], shockPos[1], Blocks.shockwaveTower.size, occupied);
                shockStepIndex = allSteps.size();
                allSteps.add(new PlanStep(shockPos[0], shockPos[1], Blocks.shockwaveTower.name, 0,
                    Blocks.shockwaveTower.localizedName + " (ПТО) · (" + shockPos[0] + ", " + shockPos[1] + ")"));
            }
        }
        int[] radarPos = null;
        int radarStepIndex = -1;
        int[] buildTowerPos = null;
        int buildTowerStepIdx = -1;
        if (preset.includeSupport && preset.maxTurrets >= 3
            && Blocks.buildTower != null && Blocks.buildTower.unlockedNow() && Blocks.buildTower.environmentBuildable()) {
            int bx = clampX(centerTx - (int) Math.round(dirX * 6));
            int by = clampY(centerTy - (int) Math.round(dirY * 6));
            buildTowerPos = findValidSite(bx, by, Blocks.buildTower, team, occupied, 5);
            if (buildTowerPos != null) {
                markFootprint(buildTowerPos[0], buildTowerPos[1], Blocks.buildTower.size, occupied);
                buildTowerStepIdx = allSteps.size();
                allSteps.add(new PlanStep(buildTowerPos[0], buildTowerPos[1], Blocks.buildTower.name, 0,
                    Blocks.buildTower.localizedName + " (автоотстройка рубежа) · (" + buildTowerPos[0] + ", " + buildTowerPos[1] + ")"));
            }
        }
        if (hasThinRockRidgeAoERisk(anchorX, anchorY, dirX, dirY)) {
            warnings.add("Рядом узкий каменный хребет: вражеский AoE-сплэш может доставать постройки за скалой — держите буфер от края.");
        }
        if (preset.includeSupport && Blocks.radar.unlockedNow() && Blocks.radar.environmentBuildable()) {
            int rdx = clampX(centerTx - (int) Math.round(dirX * 4) - (int) Math.round(perpX * 4));
            int rdy = clampY(centerTy - (int) Math.round(dirY * 4) - (int) Math.round(perpY * 4));
            radarPos = findValidSite(rdx, rdy, Blocks.radar, team, occupied, 5);
            if (radarPos != null) {
                markFootprint(radarPos[0], radarPos[1], Blocks.radar.size, occupied);
                radarStepIndex = allSteps.size();
                allSteps.add(new PlanStep(radarPos[0], radarPos[1], Blocks.radar.name, 0,
                    Blocks.radar.localizedName + " (подсветка тумана) · (" + radarPos[0] + ", " + radarPos[1] + ")"));
            }
        }

        // 4. Supply power, liquids, and unified ammo system to the turret battery
        DuctThroughputPlanner ductPlanner = new DuctThroughputPlanner();
        LiquidThroughputPlanner defLiquid = new LiquidThroughputPlanner();

        if (regenPos != null) {
            int powerStart = allSteps.size();
            allSteps.addAll(PowerRouter.routePowerToRect(
                regenPos[0], regenPos[1], Blocks.regenProjector.size, team, occupied, allSteps));
            addDefensePrerequisites(dependencies, powerStart, allSteps.size(), regenStepIndex,
                DependencyType.POWER, "Подготовить питание регенератора");
            List<PlanStep> regenHydro = defLiquid.routeLiquidToRect(
                regenPos[0], regenPos[1], Blocks.regenProjector.size, Liquids.hydrogen, team, occupied,
                "Водород для регенератора", true, allSteps);
            if (!regenHydro.isEmpty()) {
                int liqStart = allSteps.size();
                allSteps.addAll(regenHydro);
                addDefensePrerequisites(dependencies, liqStart, allSteps.size(), regenStepIndex,
                    DependencyType.LIQUID, "Подготовить подачу водорода до регенератора");
            } else {
                warnings.add("«" + Blocks.regenProjector.localizedName + "» требует водород (Liquids.hydrogen) для работы.");
            }
        }
        if (shockPos != null) {
            int powerStart = allSteps.size();
            allSteps.addAll(PowerRouter.routePowerToRect(
                shockPos[0], shockPos[1], Blocks.shockwaveTower.size, team, occupied, allSteps));
            addDefensePrerequisites(dependencies, powerStart, allSteps.size(), shockStepIndex,
                DependencyType.POWER, "Подготовить питание ударной башни");
            List<PlanStep> shockCyano = defLiquid.routeLiquidToRect(
                shockPos[0], shockPos[1], Blocks.shockwaveTower.size, Liquids.cyanogen, team, occupied,
                "Циан для ударной башни", true, allSteps);
            if (!shockCyano.isEmpty()) {
                int liqStart = allSteps.size();
                allSteps.addAll(shockCyano);
                addDefensePrerequisites(dependencies, liqStart, allSteps.size(), shockStepIndex,
                    DependencyType.LIQUID, "Подготовить подачу циана до ударной башни");
            } else {
                warnings.add("«" + Blocks.shockwaveTower.localizedName + "» требует циан (Liquids.cyanogen) для работы.");
            }
        }
        if (radarPos != null) {
            int powerStart = allSteps.size();
            allSteps.addAll(PowerRouter.routePowerToRect(
                radarPos[0], radarPos[1], Blocks.radar.size, team, occupied, allSteps));
            addDefensePrerequisites(dependencies, powerStart, allSteps.size(), radarStepIndex,
                DependencyType.POWER, "Подготовить питание радара");
        }
        if (buildTowerPos != null) {
            int powerStart = allSteps.size();
            allSteps.addAll(PowerRouter.routePowerToRect(
                buildTowerPos[0], buildTowerPos[1], Blocks.buildTower.size, team, occupied, allSteps));
            addDefensePrerequisites(dependencies, powerStart, allSteps.size(), buildTowerStepIdx,
                DependencyType.POWER, "Подготовить питание строительной башни");
            List<PlanStep> btNitro = defLiquid.routeLiquidToRect(
                buildTowerPos[0], buildTowerPos[1], Blocks.buildTower.size, Liquids.nitrogen, team, occupied,
                "Азот для строительной башни", false, allSteps);
            if (btNitro.isEmpty()) {
                warnings.add("Строительная башня требует азот (Liquids.nitrogen) для работы.");
            } else {
                int liqStart = allSteps.size();
                allSteps.addAll(btNitro);
                addDefensePrerequisites(dependencies, liqStart, allSteps.size(), buildTowerStepIdx,
                    DependencyType.LIQUID, "Подготовить подачу азота до строительной башни");
            }
        }

        if (!turretPositions.isEmpty()) {
            float totalPowerNeed = 0f;
            for (int i = 0; i < turretSteps.size(); i++) {
                Block sb = turretSteps.get(i).resolveBlock();
                if (sb != null && sb.hasPower && sb.consPower != null) {
                    totalPowerNeed += sb.consPower.usage;
                }
            }
            if (buildTowerPos != null && Blocks.buildTower.hasPower && Blocks.buildTower.consPower != null) {
                totalPowerNeed += Blocks.buildTower.consPower.usage;
            }
            if (regenPos != null && Blocks.regenProjector.hasPower && Blocks.regenProjector.consPower != null) {
                totalPowerNeed += Blocks.regenProjector.consPower.usage;
            }
            if (radarPos != null && Blocks.radar.hasPower && Blocks.radar.consPower != null) {
                totalPowerNeed += Blocks.radar.consPower.usage;
            }
            if (shockPos != null && Blocks.shockwaveTower.hasPower && Blocks.shockwaveTower.consPower != null) {
                totalPowerNeed += Blocks.shockwaveTower.consPower.usage;
            }
            if (totalPowerNeed > 0f && PowerAuditor.needsLocalPower(centerTx, centerTy, team, Math.max(2.0f, totalPowerNeed), allSteps)) {
                int sourceStart = allSteps.size();
                allSteps.addAll(PowerAuditor.planPowerSource(centerTx, centerTy, team, occupied));
                addDefensePrerequisites(dependencies, sourceStart, allSteps.size(), turretSteps,
                    DependencyType.POWER, "Подготовить источник энергии до турелей", allSteps);
            }
            boolean warnedLustreNitro = false;
            for (int i = 0; i < turretPositions.size(); i++) {
                int[] tPos = turretPositions.get(i);
                Block sb = turretSteps.get(i).resolveBlock();
                if (sb == null) sb = turret;
                int stepIdx = allSteps.indexOf(turretSteps.get(i));
                if (sb.hasPower && sb.consPower != null) {
                    int powerStart = allSteps.size();
                    allSteps.addAll(PowerRouter.routePowerToRect(
                        tPos[0], tPos[1], sb.size, team, occupied, allSteps));
                    addDefensePrerequisites(dependencies, powerStart, allSteps.size(), stepIdx,
                        DependencyType.POWER, "Подготовить силовое подключение до турели");
                }
                if (sb == Blocks.afflict || sb == Blocks.malign) {
                    float reqHeat = HeatRouter.requiredHeat(sb);
                    int heatStart = allSteps.size();
                    allSteps.addAll(HeatRouter.routeHeatToRect(
                        tPos[0], tPos[1], sb.size, reqHeat, team, occupied, allSteps));
                    addDefensePrerequisites(dependencies, heatStart, allSteps.size(), stepIdx,
                        DependencyType.HEAT, "Подготовить тепловую связь до турели");
                }
                if (sb == Blocks.sublimate) {
                    boolean hasCyanogen = LiquidRouter.findExistingLiquidSource(tPos[0], tPos[1], Liquids.cyanogen, team) != null;
                    List<PlanStep> subLiq = hasCyanogen
                        ? defLiquid.routeLiquidToRect(tPos[0], tPos[1], sb.size, Liquids.cyanogen, team, occupied, "Циан для Sublimate", false, allSteps)
                        : List.of();
                    if (subLiq.isEmpty()) {
                        subLiq = defLiquid.routeLiquidToRect(
                            tPos[0], tPos[1], sb.size, Liquids.ozone, team, occupied, "Озон для турели");
                    }
                    if (subLiq.isEmpty()) {
                        warnings.add("Не удалось подвести озон/циан к «" + sb.localizedName + "».");
                    } else {
                        int liquidStart = allSteps.size();
                        allSteps.addAll(subLiq);
                        addDefensePrerequisites(dependencies, liquidStart, allSteps.size(), stepIdx,
                            DependencyType.LIQUID, "Подготовить подачу топлива до турели");
                    }
                } else if (sb == Blocks.titan) {
                    List<PlanStep> hydro = defLiquid.routeLiquidToRect(
                        tPos[0], tPos[1], sb.size, Liquids.hydrogen, team, occupied, "Водород для Titan");
                    if (hydro.isEmpty()) {
                        warnings.add("Турель Titan требует водород (Liquids.hydrogen) для стрельбы.");
                    } else {
                        int liquidStart = allSteps.size();
                        allSteps.addAll(hydro);
                        addDefensePrerequisites(dependencies, liquidStart, allSteps.size(), stepIdx,
                            DependencyType.LIQUID, "Подготовить подачу водорода до Titan");
                    }
                } else if (sb == Blocks.lustre) {
                    List<PlanStep> nitro = defLiquid.routeLiquidToRect(
                        tPos[0], tPos[1], sb.size, Liquids.nitrogen, team, occupied, "Азот для Lustre");
                    if (nitro.isEmpty()) {
                        if (!warnedLustreNitro) {
                            warnings.add("Турель Lustre требует азот (Liquids.nitrogen) для стрельбы.");
                            warnedLustreNitro = true;
                        }
                    } else {
                        int liquidStart = allSteps.size();
                        allSteps.addAll(nitro);
                        addDefensePrerequisites(dependencies, liquidStart, allSteps.size(), stepIdx,
                            DependencyType.LIQUID, "Подготовить подачу азота до Lustre");
                    }
                }

                if (sb == Blocks.breach || sb == Blocks.diffuse || sb == Blocks.disperse
                    || sb == Blocks.lustre || sb == Blocks.afflict || sb == Blocks.titan
                    || sb == Blocks.scathe || sb == Blocks.smite || sb == Blocks.malign) {
                    boolean canBuildCoolantSource = Blocks.reinforcedPump.unlockedNow()
                        || Blocks.ventCondenser.unlockedNow();
                    List<PlanStep> coolant = defLiquid.routeLiquidToRect(
                        tPos[0], tPos[1], sb.size, Liquids.water, team, occupied, "Вода (охлаждение)",
                        canBuildCoolantSource, allSteps);
                    if (!coolant.isEmpty()) {
                        int coolStart = allSteps.size();
                        allSteps.addAll(coolant);
                        addDefensePrerequisites(dependencies, coolStart, allSteps.size(), stepIdx,
                            DependencyType.LIQUID, "Подготовить охлаждение водой для турели");
                    }
                }

                Item slotAmmo = preferredAmmo(sb, team, core);
                if (slotAmmo != null) {
                    int tx = tPos[0], ty = tPos[1];
                    int ammoStart = allSteps.size();
                    List<PlanStep> tapped = ductPlanner.tapExistingItemLine(
                        slotAmmo, tx, ty, sb.size, team, occupied, allSteps,
                        "Боеприпасы (" + slotAmmo.localizedName + ")");
                    if (!tapped.isEmpty()) {
                        allSteps.addAll(tapped);
                        addDefensePrerequisites(dependencies, ammoStart, allSteps.size(), stepIdx,
                            DependencyType.RESOURCE, "Подготовить маршрут боеприпасов до турели");
                        continue;
                    }
                    List<PlanStep> prodRoute = routeAmmoFromProducer(slotAmmo, tx, ty, sb.size, team, occupied);
                    if (!prodRoute.isEmpty()) {
                        ductPlanner.recordPlannedRoute(slotAmmo, prodRoute);
                        int prodRouteStart = allSteps.size();
                        allSteps.addAll(prodRoute);
                        addDefensePrerequisites(dependencies, prodRouteStart, allSteps.size(), stepIdx,
                            DependencyType.RESOURCE, "Подготовить маршрут боеприпасов до турели");
                        continue;
                    }
                    int minedAmmoStart = allSteps.size();
                    if (MiningPlanFactory.wireMissingInputToBuilding(
                        slotAmmo, tx, ty, sb.size, 2,
                        team, occupied, ductPlanner, defLiquid, allSteps, warnings)) {
                        addDefensePrerequisites(dependencies, minedAmmoStart, allSteps.size(), stepIdx,
                            DependencyType.RESOURCE, "Подготовить добычу и маршрут боеприпасов до турели");
                        continue;
                    }
                    int craftAmmoStart = allSteps.size();
                    if (RecipeSolver.ensureItemForced(slotAmmo, tx, ty, team, core, occupied, allSteps, warnings)) {
                        ductPlanner.recordPlannedRoute(slotAmmo, allSteps.subList(craftAmmoStart, allSteps.size()));
                        addDefensePrerequisites(dependencies, craftAmmoStart, allSteps.size(), stepIdx,
                            DependencyType.RESOURCE, "Построить производство боеприпасов до турели");
                        continue;
                    }
                    warnings.add("Не удалось найти источник «" + slotAmmo.localizedName + "» для турели (" + tx + ", " + ty + ").");
                }
            }
        }

        if (allSteps.isEmpty()) {
            return new AssistantPlan("Оборона", List.of(),
                List.of("Не удалось подобрать свободную позицию для оборонительного рубежа."), PlanStatus.BLOCKED);
        }

        String title = (autoChoke ? "Оборона в узком проходе (" : "Рубеж обороны (") + anchorX + ", " + anchorY + ")";
        PlanCost cost = PlanCost.calculate(allSteps, team);
        if (cost.affordable()) {
            return new AssistantPlan(
                title,
                allSteps,
                warnings,
                PlanStatus.WAITING_FOR_CONFIRMATION,
                cost,
                List.of(),
                dependencies
            );
        }

        List<AssistantPlan> alternatives = new ArrayList<>();
        if (!turretSteps.isEmpty()) {
            List<PlanStep> minimal = new ArrayList<>();
            int wallKeep = Math.min(3, wallSteps.size());
            for (int i = 0; i < wallKeep; i++) minimal.add(wallSteps.get(i));
            minimal.add(turretSteps.get(0));
            PlanCost mc = PlanCost.calculate(minimal, team);
            if (mc.affordable()) {
                alternatives.add(new AssistantPlan(
                    "Минимальный рубеж (1 турель + стены)",
                    minimal,
                    List.of("Сокращённый рубеж под текущие ресурсы ядра."),
                    PlanStatus.WAITING_FOR_CONFIRMATION,
                    mc,
                    List.of()
                ));
            }

            List<PlanStep> wallsAndTurrets = new ArrayList<>(wallSteps);
            wallsAndTurrets.addAll(turretSteps);
            PlanCost wtc = PlanCost.calculate(wallsAndTurrets, team);
            if (wtc.affordable() && wallsAndTurrets.size() > minimal.size()) {
                alternatives.add(new AssistantPlan(
                    "Стены и турели (без логистики)",
                    wallsAndTurrets,
                    List.of("Только укрепления под текущие ресурсы ядра."),
                    PlanStatus.WAITING_FOR_CONFIRMATION,
                    wtc,
                    List.of()
                ));
            }
        }

        warnings.add(0, "Недостаточно ресурсов в ядре для полного рубежа обороны.");
        return new AssistantPlan(title + " (полный план)", allSteps, warnings, PlanStatus.BLOCKED, cost, alternatives, dependencies);
    }

    private static void addDefensePrerequisites(List<PlanDependency> dependencies, int start, int end,
                                                List<PlanStep> dependents, DependencyType type, String description,
                                                List<PlanStep> allSteps) {
        for (PlanStep dependent : dependents) {
            addDefensePrerequisites(dependencies, start, end, allSteps.indexOf(dependent), type, description);
        }
    }

    static void addDefensePrerequisites(List<PlanDependency> dependencies, int start, int end,
                                        int dependentIndex, DependencyType type, String description) {
        for (int i = start; i < end; i++) {
            if (i != dependentIndex) dependencies.add(new PlanDependency(i, dependentIndex, type, description));
        }
    }

    private static List<PlanStep> routeAmmoFromProducer(
        Item ammo, int tx, int ty, int turretSize, Team team, Set<Long> occupied
    ) {
        Building src = null;
        double bestD = 52.0;
        if (team == null || team.data() == null) return List.of();
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null || !b.block.outputsItems()) continue;
            if (b.block instanceof mindustry.world.blocks.storage.CoreBlock) continue;
            if (b.block == Blocks.duct || b.block == Blocks.ductRouter || b.block == Blocks.ductBridge) continue;
            boolean hasItem = b.items != null && b.items.get(ammo) > 0;
            boolean craftsItem = b.block instanceof GenericCrafter gc
                && gc.outputItem != null && gc.outputItem.item == ammo;
            if (!hasItem && !craftsItem) continue;
            double d = Math.hypot(b.tileX() - tx, b.tileY() - ty);
            if (d < bestD) {
                bestD = d;
                src = b;
            }
        }
        if (src == null) return List.of();
        return GridPathfinder.routeRectToRect(
            src.tileX(), src.tileY(), src.block.size, tx, ty, turretSize,
            Blocks.duct, Blocks.ductBridge, team, occupied, "Боеприпасы (" + ammo.localizedName + ")", ammo);
    }

    /** Finds a ground A* path from threat to core and picks the narrowest chokepoint tile along it. */
    private static int[] findChokepoint(int startX, int startY, int goalX, int goalY, Team team) {
        record PNode(int x, int y, PNode parent, double g, double f) {}

        PriorityQueue<PNode> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<Long, Double> bestG = new HashMap<>();
        open.add(new PNode(startX, startY, null, 0, Math.hypot(startX - goalX, startY - goalY)));
        bestG.put(GridPathfinder.pack(startX, startY), 0.0);

        PNode reached = null;
        int iter = 0;
        while (!open.isEmpty() && iter++ < 15000) {
            PNode cur = open.poll();
            if (Math.abs(cur.x - goalX) <= 3 && Math.abs(cur.y - goalY) <= 3) {
                reached = cur;
                break;
            }
            for (int dir = 0; dir < 4; dir++) {
                int nx = cur.x + Geometry.d4(dir).x;
                int ny = cur.y + Geometry.d4(dir).y;
                if (!FogHelper.isDiscovered(team, nx, ny)) continue;
                Tile t = Vars.world.tile(nx, ny);
                if (t == null || t.solid()) continue;
                long key = GridPathfinder.pack(nx, ny);
                double ng = cur.g + 1.0;
                Double prev = bestG.get(key);
                if (prev == null || ng < prev) {
                    bestG.put(key, ng);
                    open.add(new PNode(nx, ny, cur, ng, ng + Math.hypot(nx - goalX, ny - goalY)));
                }
            }
        }

        if (reached != null) {
            List<int[]> path = new ArrayList<>();
            for (PNode n = reached; n != null; n = n.parent) {
                path.add(new int[]{n.x, n.y});
            }
            Collections.reverse(path);

            int bestX = -1, bestY = -1;
            int maxWallNeighbors = -1;
            double bestAiScore = -1.0;
            boolean useAi = NeuralDefenseAdvisor.isEnabled();
            List<ThreatMap.TurretThreat> enemyTurrets = useAi ? ThreatMap.visibleEnemyTurrets(team) : List.of();
            for (int i = 8; i < path.size() - 10; i++) {
                int px = path.get(i)[0];
                int py = path.get(i)[1];
                int walls = countNearbyWalls(px, py);
                if (useAi) {
                    double aiScore = scoreChokeCandidateWithAi(px, py, startX, startY, goalX, goalY, walls, enemyTurrets);
                    if (aiScore > bestAiScore) {
                        bestAiScore = aiScore;
                        bestX = px;
                        bestY = py;
                    }
                } else if (walls > maxWallNeighbors) {
                    maxWallNeighbors = walls;
                    bestX = px;
                    bestY = py;
                }
            }
            if (bestX >= 0) return new int[]{bestX, bestY};
        }

        int midX = (startX + goalX) / 2;
        int midY = (startY + goalY) / 2;
        if (Vars.world != null) {
            Tile mt = Vars.world.tile(clampX(midX), clampY(midY));
            if (mt != null && !mt.solid()) {
                return new int[]{mt.x, mt.y};
            }
        }
        double dx = startX - goalX;
        double dy = startY - goalY;
        double len = Math.max(1.0, Math.hypot(dx, dy));
        return new int[]{
            clampX(goalX + (int) Math.round((dx / len) * Math.min(14.0, len * 0.5))),
            clampY(goalY + (int) Math.round((dy / len) * Math.min(14.0, len * 0.5)))
        };
    }

    private static int countNearbyWalls(int cx, int cy) {
        int count = 0;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                Tile t = Vars.world.tile(cx + dx, cy + dy);
                if (t == null || t.solid()) count++;
            }
        }
        return count;
    }

    private static double scoreChokeCandidateWithAi(
        int px, int py, int threatX, int threatY, int coreX, int coreY,
        int walls, List<ThreatMap.TurretThreat> enemyTurrets
    ) {
        double narrowness = Math.min(1.0, walls / 45.0);
        double threatDist = Math.hypot(px - threatX, py - threatY);
        double coreDist = Math.hypot(px - coreX, py - coreY);
        double threatDistNorm = Math.min(1.0, threatDist / 50.0);
        double coreMarginNorm = Math.min(1.0, coreDist / 45.0);
        double openBuild = 1.0 - Math.min(1.0, walls / 70.0);
        double resProx = coreDist < 35.0 ? 0.8 : 0.45;
        boolean exposed = ThreatMap.isInsideTurretRange(enemyTurrets, px * Vars.tilesize, py * Vars.tilesize, 24f);
        double exposure = exposed ? 1.0 : 0.0;
        double sealScore = Math.min(1.0, walls / 36.0);
        return NeuralDefenseAdvisor.scorePosition(
            narrowness, threatDistNorm, coreMarginNorm, openBuild, resProx, exposure, sealScore
        );
    }

    private static TurretFormation selectFormation(
        DefensePreset preset, boolean openCorridorMode, int passWidth, Block turret
    ) {
        if (preset == DefensePreset.ANTI_AIR) return TurretFormation.ANTI_AIR_CLUSTER;
        if (preset == DefensePreset.ECHELON_BASTION) return TurretFormation.TWO_TIER_ECHELON;
        if (preset == DefensePreset.KILL_BOX || openCorridorMode) return TurretFormation.FLANKING_KILL_BOX;
        if (preset == DefensePreset.FULL_LINE && passWidth >= 8
            && (turret == Blocks.titan || turret == Blocks.scathe || turret == Blocks.malign || turret == Blocks.afflict)) {
            return TurretFormation.TWO_TIER_ECHELON;
        }
        return TurretFormation.LINE;
    }

    private static Block pickEchelonSlotTurret(Block primary, int slotIdx, Team team, CoreBuild core) {
        if (primary == null) return null;
        if (slotIdx < 2) {
            if (classifyTurretRole(primary.name) == TurretRole.FRONTLINE) return primary;
            Block[] front = {Blocks.lustre, Blocks.sublimate, Blocks.diffuse, Blocks.breach};
            for (Block b : front) {
                if (b != null && b.unlockedNow() && b.environmentBuildable()) {
                    Item ammo = preferredAmmo(b);
                    if (ammo == null || hasResourcePotential(ammo, team, core)) return b;
                }
            }
            return primary;
        }
        if (classifyTurretRole(primary.name) == TurretRole.LONG_RANGE) return primary;
        Block[] back = {Blocks.smite, Blocks.titan, Blocks.afflict, Blocks.malign, Blocks.disperse};
        for (Block b : back) {
            if (b != null && b.unlockedNow() && b.environmentBuildable()) {
                Item ammo = preferredAmmo(b);
                if (ammo == null || hasResourcePotential(ammo, team, core)) return b;
            }
        }
        return primary;
    }

    private static boolean hasThinRockRidgeAoERisk(int anchorX, int anchorY, double dirX, double dirY) {
        if (Vars.world == null) return false;
        int solidRun = 0;
        for (int s = 1; s <= 5; s++) {
            Tile t = Vars.world.tile(clampX(anchorX + (int) Math.round(dirX * s)), clampY(anchorY + (int) Math.round(dirY * s)));
            if (t != null && t.solid()) {
                solidRun++;
            } else if (solidRun > 0) {
                return isThinRockRidge(solidRun, 2.5f);
            }
        }
        return false;
    }

    private static Block pickTurretWithAi(Team team, CoreBuild core, int anchorX, int anchorY, int[] threat) {
        if (!NeuralDefenseAdvisor.isEnabled()) {
            return pickTurret(team, core);
        }
        Block[] candidates = {
            Blocks.breach, Blocks.diffuse, Blocks.disperse, Blocks.sublimate,
            Blocks.titan, Blocks.afflict, Blocks.lustre, Blocks.scathe, Blocks.smite, Blocks.malign
        };
        double threatDistTiles = Math.hypot(threat[0] - anchorX, threat[1] - anchorY);
        boolean hasPower = !PowerAuditor.needsLocalPower(anchorX, anchorY, team, 2.0f, List.of());
        boolean hasHeat = Blocks.electricHeater != null && Blocks.electricHeater.unlockedNow();
        double airThreat = 0.25;
        if (mindustry.gen.Groups.unit != null) {
            for (mindustry.gen.Unit u : mindustry.gen.Groups.unit) {
                if (u != null && !u.dead && u.team != team && u.team != Team.derelict && u.isFlying()) {
                    airThreat = 0.9;
                    break;
                }
            }
        }

        Block best = null;
        double bestScore = -1.0;
        for (int i = 0; i < candidates.length; i++) {
            Block b = candidates[i];
            if (b == null || !b.unlockedNow() || !b.environmentBuildable()) continue;
            if (b == Blocks.disperse && airThreat < 0.5) continue;
            if ((b == Blocks.afflict || b == Blocks.malign) && !hasHeat) continue;

            double tier = (i + 1.0) / candidates.length;
            Item ammo = preferredAmmo(b);
            double ammoReady = (ammo == null || hasResourcePotential(ammo, team, core)) ? 0.95 : 0.25;
            double rangeFit = (b == Blocks.scathe || b == Blocks.titan || b == Blocks.malign)
                ? (threatDistTiles > 28 ? 0.95 : 0.65)
                : (threatDistTiles <= 28 ? 0.90 : 0.60);
            double powerMargin = (!b.hasPower || hasPower) ? 0.9 : 0.2;
            double heatMargin = (b == Blocks.afflict || b == Blocks.malign) ? (hasHeat ? 0.85 : 0.1) : 0.7;
            double aoeNeed = (b == Blocks.diffuse || b == Blocks.titan || b == Blocks.afflict || b == Blocks.malign) ? 0.85 : 0.5;
            double airFit = (b == Blocks.disperse || b == Blocks.diffuse || b == Blocks.smite || b == Blocks.malign)
                ? airThreat : (1.0 - airThreat * 0.4);

            double score = NeuralDefenseAdvisor.scoreTurretOption(
                tier, ammoReady, rangeFit, powerMargin, heatMargin, aoeNeed, airFit
            );
            if (score > bestScore) {
                bestScore = score;
                best = b;
            }
        }
        return best != null ? best : pickTurret(team, core);
    }

    private static Block pickTurret(Team team, CoreBuild core) {
        if (Blocks.malign != null && Blocks.malign.unlockedNow() && Blocks.malign.environmentBuildable()
            && Blocks.electricHeater.unlockedNow()) {
            return Blocks.malign;
        }
        if (Blocks.smite != null && Blocks.smite.unlockedNow() && Blocks.smite.environmentBuildable()
            && hasResourcePotential(Items.surgeAlloy, team, core)) {
            return Blocks.smite;
        }
        if (Blocks.scathe != null && Blocks.scathe.unlockedNow() && Blocks.scathe.environmentBuildable()
            && hasResourcePotential(Items.carbide, team, core)) {
            return Blocks.scathe;
        }
        if (Blocks.afflict != null && Blocks.afflict.unlockedNow() && Blocks.afflict.environmentBuildable()
            && Blocks.electricHeater.unlockedNow()) {
            return Blocks.afflict;
        }
        if (Blocks.lustre != null && Blocks.lustre.unlockedNow() && Blocks.lustre.environmentBuildable()) {
            return Blocks.lustre;
        }
        if (Blocks.titan != null && Blocks.titan.unlockedNow() && Blocks.titan.environmentBuildable()
            && hasResourcePotential(Items.thorium, team, core)) {
            return Blocks.titan;
        }
        if (Blocks.diffuse != null && Blocks.diffuse.unlockedNow() && Blocks.diffuse.environmentBuildable()
            && hasResourcePotential(Items.graphite, team, core)) {
            return Blocks.diffuse;
        }
        if (Blocks.sublimate != null && Blocks.sublimate.unlockedNow() && Blocks.sublimate.environmentBuildable()) {
            return Blocks.sublimate;
        }
        if (Blocks.breach != null && Blocks.breach.unlockedNow() && Blocks.breach.environmentBuildable()) {
            return Blocks.breach;
        }
        return null;
    }

    private static boolean hasResourcePotential(Item item, Team team, CoreBuild core) {
        if (core != null && core.items != null && core.items.get(item) >= 20) return true;
        if (team != null && team.data() != null) {
            for (Building b : team.data().buildings) {
                if (b != null && !b.dead && b.items != null && b.items.get(item) >= 10) return true;
            }
        }
        return false;
    }

    private static Block pickErekirDoor() {
        Block b = Blocks.blastDoor;
        return (b != null && b.unlockedNow() && b.environmentBuildable()) ? b : null;
    }

    private static Block pickWall(WallMaterial material) {
        if (material != null && material != WallMaterial.AUTO) {
            return material.pickBestBlock();
        }
        Block[] candidates = {
            Blocks.carbideWallLarge,
            Blocks.reinforcedSurgeWallLarge,
            Blocks.tungstenWallLarge,
            Blocks.berylliumWallLarge,
            Blocks.carbideWall,
            Blocks.reinforcedSurgeWall,
            Blocks.tungstenWall,
            Blocks.berylliumWall
        };
        for (Block b : candidates) {
            if (b != null && b.unlockedNow() && b.environmentBuildable()) return b;
        }
        return null;
    }

    private static Item preferredAmmo(Block turret) {
        if (turret == Blocks.breach) return Items.beryllium;
        if (turret == Blocks.diffuse) return Items.graphite;
        if (turret == Blocks.disperse) return Items.tungsten;
        if (turret == Blocks.titan) return Items.thorium;
        if (turret == Blocks.scathe) return Items.carbide;
        if (turret == Blocks.smite) return Items.surgeAlloy;
        return null;
    }

    private static Item preferredAmmo(Block turret, Team team, CoreBuild core) {
        if (turret == Blocks.breach) {
            if (hasResourcePotential(Items.tungsten, team, core)) return Items.tungsten;
            return Items.beryllium;
        }
        if (turret == Blocks.titan) {
            return Items.thorium;
        }
        if (turret == Blocks.scathe) {
            return Items.carbide;
        }
        return preferredAmmo(turret);
    }

    private static Block pickCompactWall(WallMaterial material, Block primaryWall) {
        if (material != null && material != WallMaterial.AUTO) {
            Block b = material.pickCompactBlock();
            if (b != null) return b;
        }
        Block[] smalls = {
            Blocks.carbideWall, Blocks.reinforcedSurgeWall, Blocks.tungstenWall, Blocks.berylliumWall
        };
        for (Block b : smalls) {
            if (b != null && b.unlockedNow() && b.environmentBuildable()) return b;
        }
        return primaryWall != null && primaryWall.size == 1 ? primaryWall : null;
    }

    private static boolean placeWallSegment(
        int wx, int wy, Block wall, Team team, Set<Long> occupied,
        List<PlanStep> wallSteps, List<PlanStep> allSteps
    ) {
        if (FogHelper.isDiscovered(team, wx, wy)
            && SafeBuild.canPlace(wall, team, wx, wy, 0, occupied)
            && !overlaps(wx, wy, wall.size, occupied)) {
            markFootprint(wx, wy, wall.size, occupied);
            PlanStep ws = new PlanStep(wx, wy, wall.name, 0,
                "Стена «" + wall.localizedName + "» · (" + wx + ", " + wy + ")");
            wallSteps.add(ws);
            allSteps.add(ws);
            return true;
        }
        return false;
    }

    /**
     * Walks tile-by-tile along both sides of the wall axis up to natural rock boundaries
     * and seals any 1-tile gap (including diagonal steps and rock joints) with a 1x1 wall.
     */
    private static void sealWallLineGaps(
        int ax, int ay, double perpX, double perpY, int negLimit, int posLimit,
        Block compactWall, Team team, Set<Long> occupied,
        List<PlanStep> wallSteps, List<PlanStep> allSteps
    ) {
        for (int sign : new int[]{-1, 1}) {
            int limit = sign < 0 ? negLimit : posLimit;
            int prevX = ax;
            int prevY = ay;
            for (int t = 0; t <= limit; t++) {
                int wx = clampX(ax + (int) Math.round(perpX * sign * t));
                int wy = clampY(ay + (int) Math.round(perpY * sign * t));
                Tile tile = Vars.world.tile(wx, wy);
                if (tile == null || tile.solid()) break;

                // Seal diagonal corner bridge so enemies cannot squeeze diagonally between two wall tiles
                if (t > 0 && wx != prevX && wy != prevY) {
                    placeWallSegment(wx, prevY, compactWall, team, occupied, wallSteps, allSteps);
                }
                placeWallSegment(wx, wy, compactWall, team, occupied, wallSteps, allSteps);
                prevX = wx;
                prevY = wy;
            }
        }
    }

    /**
     * Orients the defense perpendicular to the narrowest local pass axis so walls seal rock-to-rock,
     * while facing toward the incoming threat (away from our core).
     */
    static double[] orientPassDirection(int ax, int ay, int[] threat, CoreBuild core) {
        double tdx = threat[0] - ax;
        double tdy = threat[1] - ay;
        double tLen = Math.hypot(tdx, tdy);
        double fallbackX = tLen > 1.0 ? tdx / tLen : 1.0;
        double fallbackY = tLen > 1.0 ? tdy / tLen : 0.0;

        // Probe 4 wall axes (0, 45, 90, 135 deg) to find the tightest corridor span between solid rocks
        double bestSpan = Double.MAX_VALUE;
        double bestPerpX = -fallbackY;
        double bestPerpY = fallbackX;
        for (int i = 0; i < 4; i++) {
            double ang = i * (Math.PI / 4.0);
            double px = Math.cos(ang);
            double py = Math.sin(ang);
            int neg = rayToSolid(ax, ay, -px, -py, 16);
            int pos = rayToSolid(ax, ay, px, py, 16);
            if (neg < 15 && pos < 15) {
                double span = neg + pos;
                if (span < bestSpan) {
                    bestSpan = span;
                    bestPerpX = px;
                    bestPerpY = py;
                }
            }
        }
        if (bestSpan < Double.MAX_VALUE) {
            double candDirX = -bestPerpY;
            double candDirY = bestPerpX;
            // Ensure front faces toward threat (or away from core)
            double dot = candDirX * fallbackX + candDirY * fallbackY;
            if (dot < 0) {
                candDirX = -candDirX;
                candDirY = -candDirY;
            }
            return new double[]{candDirX, candDirY};
        }
        return new double[]{fallbackX, fallbackY};
    }

    private static int rayToSolid(int sx, int sy, double dx, double dy, int maxSteps) {
        if (Vars.world == null) return maxSteps;
        for (int s = 1; s <= maxSteps; s++) {
            int tx = clampX(sx + (int) Math.round(dx * s));
            int ty = clampY(sy + (int) Math.round(dy * s));
            Tile t = Vars.world.tile(tx, ty);
            if (t == null || t.solid()) return s;
        }
        return maxSteps;
    }

    private static CoreBuild nearestFriendlyCore(Team team, CoreBuild fallbackCore, int tx, int ty) {
        if (team == null || team.data() == null || team.data().cores == null || team.data().cores.isEmpty()) {
            return fallbackCore;
        }
        CoreBuild best = fallbackCore;
        double bestDist = Double.MAX_VALUE;
        for (CoreBuild c : team.data().cores) {
            if (c == null || c.dead) continue;
            double d = Math.hypot(c.tileX() - tx, c.tileY() - ty);
            if (d < bestDist) {
                bestDist = d;
                best = c;
            }
        }
        return best;
    }

    private static int[] findThreatCenterForPoint(CoreBuild core, Team team, int tx, int ty) {
        CoreBuild nearCore = nearestFriendlyCore(team, core, tx, ty);
        int[] bestThreat = null;
        double bestDist = Double.MAX_VALUE;

        // 1. Live enemy units near the chosen defense point
        if (mindustry.gen.Groups.unit != null) {
            for (mindustry.gen.Unit u : mindustry.gen.Groups.unit) {
                if (u == null || u.dead || u.team == team || u.team == Team.derelict) continue;
                int ux = u.tileX(), uy = u.tileY();
                if (!FogHelper.isDiscovered(team, ux, uy)) continue;
                double d = Math.hypot(ux - tx, uy - ty);
                if (d < 65.0 && d < bestDist) {
                    bestDist = d;
                    bestThreat = new int[]{ux, uy};
                }
            }
        }
        if (bestThreat != null) return bestThreat;

        // 2. Discovered enemy spawns
        if (Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile t : Vars.spawner.getSpawns()) {
                if (!FogHelper.isDiscovered(team, t.x, t.y)) continue;
                double d = Math.hypot(t.x - tx, t.y - ty);
                if (d < bestDist) {
                    bestDist = d;
                    bestThreat = new int[]{t.x, t.y};
                }
            }
        }

        // 3. Discovered enemy cores
        if (Vars.state != null && Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td.team == team || td.team == Team.derelict || td.core() == null) continue;
                int ex = td.core().tileX(), ey = td.core().tileY();
                if (!FogHelper.isDiscovered(team, ex, ey)) continue;
                double d = Math.hypot(ex - tx, ey - ty);
                if (d < bestDist) {
                    bestDist = d;
                    bestThreat = new int[]{ex, ey};
                }
            }
        }
        if (bestThreat != null) return bestThreat;

        // 4. Fallback: face away from our nearest friendly core
        if (nearCore != null) {
            double dx = tx - nearCore.tileX();
            double dy = ty - nearCore.tileY();
            double len = Math.hypot(dx, dy);
            if (len > 1.0) {
                return new int[]{
                    clampX(tx + (int) Math.round((dx / len) * 20.0)),
                    clampY(ty + (int) Math.round((dy / len) * 20.0))
                };
            }
        }
        return new int[]{clampX(tx + 20), clampY(ty)};
    }

    private static int[] findThreatCenter(CoreBuild core, Team team) {
        if (Vars.spawner != null && Vars.spawner.getSpawns() != null && !Vars.spawner.getSpawns().isEmpty()) {
            Tile nearest = null;
            double best = Double.MAX_VALUE;
            for (Tile t : Vars.spawner.getSpawns()) {
                if (!FogHelper.isDiscovered(team, t.x, t.y)) continue;
                double d = Math.hypot(t.x - core.tileX(), t.y - core.tileY());
                if (d < best) {
                    best = d;
                    nearest = t;
                }
            }
            if (nearest != null) return new int[]{nearest.x, nearest.y};
        }

        int[] nearestCore = null;
        double bestCoreDist = Double.MAX_VALUE;
        if (Vars.state != null && Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td.team == team || td.team == Team.derelict || td.core() == null) continue;
                if (!FogHelper.isDiscovered(team, td.core().tileX(), td.core().tileY())) continue;
                double d = Math.hypot(td.core().tileX() - core.tileX(), td.core().tileY() - core.tileY());
                if (d < bestCoreDist) {
                    bestCoreDist = d;
                    nearestCore = new int[]{td.core().tileX(), td.core().tileY()};
                }
            }
        }
        if (nearestCore != null) return nearestCore;

        return new int[]{clampX(core.tileX() + 20), clampY(core.tileY())};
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
}
