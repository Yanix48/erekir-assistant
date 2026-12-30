package erekirassistant.recon;

import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.mining.OreCandidate;
import erekirassistant.mining.OreScanner;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.world.Tile;
import mindustry.world.meta.Attribute;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Scans discovered areas for threats, geothermal vents, and ore deposits,
 * and plans Erekir Radar placement at the fog-of-war frontier when fog is active.
 */
public final class ReconPlanFactory {
    private ReconPlanFactory() {}

    public static AssistantPlan create() {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Разведка", List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        Team team = Vars.player.team();
        List<PlanStep> notes = new ArrayList<>();
        List<String> summaryLines = new ArrayList<>();

        // Discovered enemy spawns
        if (Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile spawn : Vars.spawner.getSpawns()) {
                if (!FogHelper.isDiscovered(team, spawn.x, spawn.y)) continue;
                int distTiles = (int)Math.round(Math.hypot(spawn.x - Vars.player.tileX(), spawn.y - Vars.player.tileY()));
                String text = "[scarlet]Точка спавна врагов[white] · (" + spawn.x + ", " + spawn.y + ") · ~" + distTiles + " кл.";
                notes.add(new PlanStep(spawn.x, spawn.y, "не выбран", 0, text));
                summaryLines.add("Обнаружен спавн врагов: (" + spawn.x + ", " + spawn.y + ")");
            }
        }

        // Discovered enemy cores
        if (Vars.state != null && Vars.state.teams != null) for (TeamData td : Vars.state.teams.getActive()) {
            if (td.team == team || td.team == Team.derelict || td.core() == null) continue;
            int cx = td.core().tileX();
            int cy = td.core().tileY();
            if (!FogHelper.isDiscovered(team, cx, cy)) continue;
            int distTiles = (int)Math.round(Math.hypot(cx - Vars.player.tileX(), cy - Vars.player.tileY()));
            String text = "[scarlet]Вражеское ядро (" + td.team.name + ")[white] · (" + cx + ", " + cy + ") · ~" + distTiles + " кл.";
            notes.add(new PlanStep(cx, cy, "не выбран", 0, text));
            summaryLines.add("Обнаружено вражеское ядро: (" + cx + ", " + cy + ")");
        }

        // Nearest discovered geothermal steam vent
        Tile bestVent = findNearestDiscoveredSteamVent(team);
        if (bestVent != null) {
            int distTiles = (int)Math.round(Math.hypot(bestVent.x - Vars.player.tileX(), bestVent.y - Vars.player.tileY()));
            notes.add(new PlanStep(bestVent.x, bestVent.y, "не выбран", 0,
                "[accent]Геотермальный выход пара[white] · (" + bestVent.x + ", " + bestVent.y + ") · ~" + distTiles + " кл."));
            summaryLines.add("Разведан выход пара: (" + bestVent.x + ", " + bestVent.y + ")");
        }

        // Discovered ore deposits
        List<OreCandidate> ores = OreScanner.scan();
        for (OreCandidate ore : ores) {
            String kind = ore.wallOre() ? "стенная" : "напольная";
            notes.add(new PlanStep(ore.tileX(), ore.tileY(), "не выбран", 0,
                "Руда «" + ore.item().localizedName + "» (" + kind + ") · (" + ore.coordinates()
                    + ") · плотность: " + ore.nearbyTiles()));
        }

        // If fog of war is active and Radar is unlocked, offer building a Radar at the fog frontier
        if (FogHelper.isFogEnabled() && Blocks.radar.unlockedNow() && Blocks.radar.environmentBuildable()) {
            List<PlanStep> radarSteps = planFrontierRadar(team);
            if (!radarSteps.isEmpty()) {
                PlanCost cost = PlanCost.calculate(radarSteps, team);
                List<String> warnings = new ArrayList<>();
                warnings.add("Туман войны активен: бот учитывает только разведанные клетки.");
                if (!summaryLines.isEmpty()) {
                    warnings.add(String.join("; ", summaryLines));
                }
                if (cost.affordable()) {
                    return new AssistantPlan(
                        "Разведка: поставить Радар на границе тумана",
                        radarSteps,
                        warnings,
                        PlanStatus.WAITING_FOR_CONFIRMATION,
                        cost,
                        List.of()
                    );
                } else {
                    warnings.add(0, "Недостаточно ресурсов для постройки радара на границе тумана.");
                    return new AssistantPlan(
                        "Разведка (радар недоступен по ресурсам)",
                        notes,
                        warnings,
                        PlanStatus.DRAFT
                    );
                }
            }
        }

        if (notes.isEmpty()) {
            return new AssistantPlan("Разведка", List.of(),
                List.of("В разведанной области значимых точек интереса не найдено."), PlanStatus.BLOCKED);
        }

        return new AssistantPlan(
            "Разведка карты (разведанная область)",
            notes,
            List.of("Это отчёт разведки по открытой туманом зоне. Карта не изменялась."),
            PlanStatus.DRAFT
        );
    }

    /** Finds a discovered frontier tile near unexplored fog and plans a Radar + power connection. */
    public static List<PlanStep> planFrontierRadar(Team team) {
        if (Vars.world == null || team == null || team.core() == null) return List.of();
        int w = Vars.world.width();
        int h = Vars.world.height();
        int coreX = team.core().tileX();
        int coreY = team.core().tileY();

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        int bestX = -1, bestY = -1;
        double bestScore = Double.MAX_VALUE;

        for (int x = 3; x < w - 3; x += 2) {
            for (int y = 3; y < h - 3; y += 2) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                if (!isNearFogFrontier(team, x, y)) continue;
                if (!SafeBuild.canPlace(Blocks.radar, team, x, y, 0, occupied)) continue;

                double d = Math.hypot(x - coreX, y - coreY);
                if (d < bestScore) {
                    bestScore = d;
                    bestX = x;
                    bestY = y;
                }
            }
        }

        if (bestX < 0) return List.of();

        List<PlanStep> steps = new ArrayList<>();
        int rSize = Blocks.radar.size;
        int rOff = Blocks.radar.sizeOffset;
        for (int dx = 0; dx < rSize; dx++) {
            for (int dy = 0; dy < rSize; dy++) {
                occupied.add(GridPathfinder.pack(bestX + rOff + dx, bestY + rOff + dy));
            }
        }
        steps.add(new PlanStep(
            bestX, bestY, Blocks.radar.name, 0,
            "Радар для открытия тумана · (" + bestX + ", " + bestY + ")"
        ));

        if (PowerAuditor.needsMorePower(team, 1.0f)) {
            steps.addAll(PowerAuditor.planPowerSource(bestX, bestY, team, occupied));
        }
        steps.addAll(PowerRouter.routePowerToRect(bestX, bestY, Blocks.radar.size, team, occupied));
        return steps;
    }

    private static boolean isNearFogFrontier(Team team, int x, int y) {
        int[][] offsets = {{8, 0}, {-8, 0}, {0, 8}, {0, -8}, {6, 6}, {-6, -6}, {6, -6}, {-6, 6}};
        for (int[] off : offsets) {
            int nx = x + off[0];
            int ny = y + off[1];
            if (nx >= 0 && ny >= 0 && nx < Vars.world.width() && ny < Vars.world.height()
                && !FogHelper.isDiscovered(team, nx, ny)) {
                return true;
            }
        }
        return false;
    }

    private static Tile findNearestDiscoveredSteamVent(Team team) {
        Tile best = null;
        double bestDist = Double.MAX_VALUE;
        int w = Vars.world.width();
        int h = Vars.world.height();
        for (int x = 0; x < w; x += 2) {
            for (int y = 0; y < h; y += 2) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.floor() == null) continue;
                if (t.floor().attributes.get(Attribute.steam) > 0f) {
                    double d = Math.hypot(x - Vars.player.tileX(), y - Vars.player.tileY());
                    if (d < bestDist) {
                        bestDist = d;
                        best = t;
                    }
                }
            }
        }
        return best;
    }
}
