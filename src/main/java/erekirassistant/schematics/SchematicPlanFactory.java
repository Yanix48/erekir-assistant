package erekirassistant.schematics;

import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.game.Team;
import erekirassistant.safety.SafeBuild;

import java.util.ArrayList;
import java.util.List;

/** Validates a Mindustry Schematic, finds a valid placement on the map, and builds an executable plan. */
public final class SchematicPlanFactory {
    private static final int MAX_SEARCH_RADIUS = 28;

    private SchematicPlanFactory() {}

    public static AssistantPlan create(Schematic schematic, String customTitle) {
        String title = customTitle != null && !customTitle.isBlank()
            ? customTitle
            : (schematic != null ? schematic.name() : "Схема");

        if (schematic == null || schematic.tiles == null || schematic.tiles.isEmpty()) {
            return new AssistantPlan("Схема: " + title, List.of(),
                List.of("Схема пустая или не распознана."), PlanStatus.BLOCKED);
        }

        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Схема: " + title, List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        Team team = Vars.player.team();
        List<String> techErrors = checkTech(schematic);
        if (!techErrors.isEmpty()) {
            return new AssistantPlan("Схема: " + title, List.of(), techErrors, PlanStatus.BLOCKED);
        }

        int anchorX = Vars.player.tileX();
        int anchorY = Vars.player.tileY();
        Schematic placedSchematic = schematic;
        int[] origin = findPlacement(placedSchematic, team, anchorX, anchorY);
        if (origin == null && team.core() != null) {
            origin = findPlacement(placedSchematic, team, team.core().tileX(), team.core().tileY());
        }
        if (origin == null) {
            for (int r = 1; r <= 3; r++) {
                Schematic rotated = Schematics.rotate(schematic, r);
                origin = findPlacement(rotated, team, anchorX, anchorY);
                if (origin == null && team.core() != null) {
                    origin = findPlacement(rotated, team, team.core().tileX(), team.core().tileY());
                }
                if (origin != null) {
                    placedSchematic = rotated;
                    break;
                }
            }
        }
        schematic = placedSchematic;

        if (origin == null) {
            return new AssistantPlan("Схема: " + title, List.of(),
                List.of("Рядом с игроком и ядром не найдено ровной свободной площадки под размер схемы ("
                    + schematic.width + "×" + schematic.height + ")."),
                PlanStatus.BLOCKED);
        }

        int ox = origin[0];
        int oy = origin[1];

        List<PlanStep> steps = new ArrayList<>(schematic.tiles.size);
        java.util.Set<Long> occupied = new java.util.HashSet<>(SafeBuild.protectedTiles(team));
        boolean needsPower = false;
        for (Stile st : schematic.tiles) {
            if (st == null || st.block == null) continue;
            int tx = ox + st.x;
            int ty = oy + st.y;
            int off = -(st.block.size - 1) / 2;
            for (int dx = 0; dx < st.block.size; dx++) {
                for (int dy = 0; dy < st.block.size; dy++) {
                    occupied.add(GridPathfinder.pack(tx + off + dx, ty + off + dy));
                }
            }
            if (st.block.hasPower && st.block.consPower != null) {
                needsPower = true;
            }
            String purpose = st.block.localizedName + " (" + tx + ", " + ty + ")";
            steps.add(new PlanStep(tx, ty, st.block.name, st.rotation & 3, purpose, st.config));
        }
        if (needsPower) {
            int cx = ox + schematic.width / 2;
            int cy = oy + schematic.height / 2;
            steps.addAll(PowerRouter.routePowerToRect(cx, cy, Math.max(1, Math.min(schematic.width, schematic.height)), team, occupied));
        }

        if (steps.isEmpty()) {
            return new AssistantPlan("Схема: " + title, List.of(),
                List.of("В схеме нет распознанных блоков."), PlanStatus.BLOCKED);
        }

        PlanCost cost = PlanCost.calculate(steps, team);
        if (cost.affordable()) {
            return new AssistantPlan(
                "Схема: " + title,
                steps,
                List.of("Площадка найдена в точке (" + ox + ", " + oy + "). Все блоки схемы открыты."),
                PlanStatus.WAITING_FOR_CONFIRMATION,
                cost,
                List.of()
            );
        }

        return new AssistantPlan(
            "Схема: " + title,
            steps,
            List.of("Недостаточно ресурсов в ядре для постройки схемы."),
            PlanStatus.BLOCKED,
            cost,
            List.of()
        );
    }

    private static List<String> checkTech(Schematic schematic) {
        List<String> missing = new ArrayList<>();
        for (Stile st : schematic.tiles) {
            if (st == null || st.block == null) continue;
            if ((Vars.state != null && Vars.state.rules != null && Vars.state.rules.bannedBlocks.contains(st.block))
                || st.block.isBanned()) {
                String msg = "Блок «" + st.block.localizedName + "» запрещён правилами сектора.";
                if (!missing.contains(msg)) missing.add(msg);
            } else if (!st.block.environmentBuildable() || !st.block.isPlaceable()) {
                String msg = "Блок «" + st.block.localizedName + "» недоступен на этой планете.";
                if (!missing.contains(msg)) missing.add(msg);
            } else if (!st.block.unlockedNowHost()) {
                String msg = "Не открыта технология: " + st.block.localizedName;
                if (!missing.contains(msg)) missing.add(msg);
            }
        }
        return missing;
    }

    private static int[] findPlacement(Schematic schematic, Team team, int centerX, int centerY) {
        int halfW = schematic.width / 2;
        int halfH = schematic.height / 2;

        for (int r = 0; r <= MAX_SEARCH_RADIUS; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int ox = centerX + dx - halfW;
                    int oy = centerY + dy - halfH;
                    if (canPlaceAt(schematic, team, ox, oy)) {
                        return new int[]{ox, oy};
                    }
                }
            }
        }
        return null;
    }

    private static boolean canPlaceAt(Schematic schematic, Team team, int ox, int oy) {
        java.util.Set<Long> tempOcc = new java.util.HashSet<>(SafeBuild.protectedTiles(team));
        for (Stile st : schematic.tiles) {
            if (st == null || st.block == null) continue;
            int tx = ox + st.x;
            int ty = oy + st.y;
            int off = st.block.sizeOffset;
            for (int dx = 0; dx < st.block.size; dx++) {
                for (int dy = 0; dy < st.block.size; dy++) {
                    if (!FogHelper.isDiscovered(team, tx + off + dx, ty + off + dy)) {
                        return false;
                    }
                }
            }
            if (!SafeBuild.canPlace(st.block, team, tx, ty, st.rotation & 3, tempOcc)) {
                return false;
            }
            for (int dx = 0; dx < st.block.size; dx++) {
                for (int dy = 0; dy < st.block.size; dy++) {
                    tempOcc.add(GridPathfinder.pack(tx + off + dx, ty + off + dy));
                }
            }
        }
        return true;
    }
}
