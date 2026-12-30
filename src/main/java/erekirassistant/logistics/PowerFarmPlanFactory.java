package erekirassistant.logistics;

import erekirassistant.i18n.Loc;

import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds compact late-game Erekir power farms:
 * - Arkycite + Ozone (ChemicalCombustionChamber row with dual liquid manifolds + auto Electrolyzer)
 * - Arkycite + Slag (PyrolysisGenerator row with dual liquid manifolds)
 * - Steam Vents (TurbineCondenser cluster)
 */
public final class PowerFarmPlanFactory {
    public enum PowerFarmMode {
        AUTO("Авто (лучшая доступная ферма)"),
        ARKY_SLAG("Ферма: Аркицит + Шлак (Пиролизный генератор)"),
        ARKY_OZONE("Ферма: Аркицит + Озон (Камера сгорания)"),
        STEAM_VENTS("Геотермальная: Выходы пара (Конденсатор)");

        public String displayTitle() {
            return switch (this) {
                case AUTO -> Loc.tr("Auto (best available farm)", title);
                case ARKY_SLAG -> Loc.tr("Farm: Arkycite + Slag (Pyrolysis Generator)", title);
                case ARKY_OZONE -> Loc.tr("Farm: Arkycite + Ozone (Chemical Combustion)", title);
                case STEAM_VENTS -> Loc.tr("Geothermal: Steam Vents (Turbine Condenser)", title);
            };
        }

        public final String title;

        PowerFarmMode(String title) {
            this.title = title;
        }
    }

    private PowerFarmPlanFactory() {}

    public static AssistantPlan create(PowerFarmMode mode, int count) {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Энергоферма", List.of(), List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }
        Team team = Vars.player.team();
        CoreBuild core = team.core();
        if (core == null) {
            return new AssistantPlan("Энергоферма", List.of(), List.of("У команды нет ядра."), PlanStatus.BLOCKED);
        }

        int desiredCount = Math.max(1, Math.min(4, count));
        PowerFarmMode resolved = mode != null ? mode : PowerFarmMode.AUTO;

        if (resolved == PowerFarmMode.AUTO) {
            if (isBuildable(Blocks.pyrolysisGenerator)
                && hasLiquidAvailable(team, Liquids.arkycite)
                && hasLiquidAvailable(team, Liquids.slag)) {
                AssistantPlan p = buildLiquidFarm(
                    Blocks.pyrolysisGenerator, Liquids.arkycite, Liquids.slag, desiredCount, team, core);
                if (p.status() != PlanStatus.BLOCKED || !p.steps().isEmpty()) return p;
            }
            if (isBuildable(Blocks.chemicalCombustionChamber)
                && hasLiquidAvailable(team, Liquids.arkycite)) {
                AssistantPlan p = buildLiquidFarm(
                    Blocks.chemicalCombustionChamber, Liquids.arkycite, Liquids.ozone, desiredCount, team, core);
                if (p.status() != PlanStatus.BLOCKED || !p.steps().isEmpty()) return p;
            }
            return buildSteamFarm(desiredCount, team, core);
        }

        return switch (resolved) {
            case ARKY_SLAG -> buildLiquidFarm(
                Blocks.pyrolysisGenerator, Liquids.arkycite, Liquids.slag, desiredCount, team, core);
            case ARKY_OZONE -> buildLiquidFarm(
                Blocks.chemicalCombustionChamber, Liquids.arkycite, Liquids.ozone, desiredCount, team, core);
            case STEAM_VENTS -> buildSteamFarm(desiredCount, team, core);
            case AUTO -> buildSteamFarm(desiredCount, team, core);
        };
    }

    private static AssistantPlan buildLiquidFarm(
        Block generator, Liquid bottomLiquid, Liquid topLiquid,
        int desiredCount, Team team, CoreBuild core
    ) {
        String title = "Энергоферма: " + generator.localizedName + " ×" + desiredCount;
        if (!isBuildable(generator)) {
            return new AssistantPlan(title, List.of(),
                List.of("Генератор «" + generator.localizedName + "» ещё не открыт или запрещён."), PlanStatus.BLOCKED);
        }
        if (!isBuildable(Blocks.reinforcedConduit) || !isBuildable(Blocks.reinforcedLiquidRouter)) {
            return new AssistantPlan(title, List.of(),
                List.of("Требуются укреплённый трубопровод и жидкостный маршрутизатор."), PlanStatus.BLOCKED);
        }

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        int[] anchor = findLiquidAnchor(core.tileX(), core.tileY(), bottomLiquid, topLiquid, team);

        int size = generator.size; // 3 for ChemicalCombustionChamber & PyrolysisGenerator
        int half = size / 2;       // 1
        int step = size + 1;       // 4

        int actualCount = desiredCount;
        int[] origin = null;
        while (actualCount >= 1 && origin == null) {
            origin = findFarmOrigin(generator, actualCount, step, anchor[0], anchor[1], team, occupied);
            if (origin == null) actualCount--;
        }
        if (origin == null) {
            return new AssistantPlan(title, List.of(),
                List.of("Не найдена ровная площадка для компактной энергофермы."), PlanStatus.BLOCKED);
        }

        int fx0 = origin[0];
        int fy0 = origin[1];
        int lastFx = fx0 + (actualCount - 1) * step;

        for (int i = 0; i < actualCount; i++) {
            markSquare(fx0 + i * step, fy0, size, occupied);
        }
        int botPortY = fy0 - half - 1;
        int botTrunkY = fy0 - half - 2;
        int topPortY = fy0 + half + 1;
        int topTrunkY = fy0 + half + 2;
        for (int x = fx0 - 1; x <= lastFx + 1; x++) {
            occupied.add(GridPathfinder.pack(x, botPortY));
            occupied.add(GridPathfinder.pack(x, botTrunkY));
            occupied.add(GridPathfinder.pack(x, topPortY));
            occupied.add(GridPathfinder.pack(x, topTrunkY));
        }

        List<PlanStep> steps = new ArrayList<>();
        List<PlanDependency> dependencies = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        if (actualCount < desiredCount) {
            warnings.add("Помещено " + actualCount + " из " + desiredCount + " генераторов.");
        }

        List<Integer> genIndices = new ArrayList<>();
        for (int i = 0; i < actualCount; i++) {
            int fx = fx0 + i * step;
            genIndices.add(steps.size());
            steps.add(new PlanStep(fx, fy0, generator.name, 0,
                generator.localizedName + " #" + (i + 1) + " · (" + fx + ", " + fy0 + ")"));
        }

        // Bottom manifold (Arkycite)
        int botStart = steps.size();
        for (int x = fx0; x <= lastFx; x++) {
            boolean isPort = ((x - fx0) % step) == 0;
            if (isPort) {
                steps.add(new PlanStep(x, botTrunkY, Blocks.reinforcedLiquidRouter.name, 0,
                    "Раздача «" + bottomLiquid.localizedName + "» в генератор"));
                steps.add(new PlanStep(x, botPortY, Blocks.reinforcedConduit.name, 1,
                    "Вход «" + bottomLiquid.localizedName + "» в генератор"));
            } else {
                steps.add(new PlanStep(x, botTrunkY, Blocks.reinforcedConduit.name, 0,
                    "Коллектор «" + bottomLiquid.localizedName + "»"));
            }
        }
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();
        List<PlanStep> botFeed = liquidPlanner.routeLiquidToRect(
            fx0, botTrunkY, 1, bottomLiquid, team, occupied,
            "Подача «" + bottomLiquid.localizedName + "» на ферму", true, steps);
        if (botFeed.isEmpty()) {
            warnings.add("Не найден источник жидкости «" + bottomLiquid.localizedName + "» — подключите насос вручную.");
        } else {
            steps.addAll(botFeed);
        }
        int botEnd = steps.size();

        // Top manifold (Ozone or Slag)
        int topStart = steps.size();
        for (int x = fx0; x <= lastFx; x++) {
            boolean isPort = ((x - fx0) % step) == 0;
            if (isPort) {
                steps.add(new PlanStep(x, topTrunkY, Blocks.reinforcedLiquidRouter.name, 0,
                    "Раздача «" + topLiquid.localizedName + "» в генератор"));
                steps.add(new PlanStep(x, topPortY, Blocks.reinforcedConduit.name, 3,
                    "Вход «" + topLiquid.localizedName + "» в генератор"));
            } else {
                steps.add(new PlanStep(x, topTrunkY, Blocks.reinforcedConduit.name, 0,
                    "Коллектор «" + topLiquid.localizedName + "»"));
            }
        }
        List<PlanStep> topFeed = liquidPlanner.routeLiquidToRect(
            fx0, topTrunkY, 1, topLiquid, team, occupied,
            "Подача «" + topLiquid.localizedName + "» на ферму", true, steps);
        if (topFeed.isEmpty()) {
            warnings.add("Не найден источник жидкости «" + topLiquid.localizedName + "» — подключите вручную.");
        } else {
            steps.addAll(topFeed);
        }
        int topEnd = steps.size();

        // Power routing for generators
        int powerStart = steps.size();
        for (int i = 0; i < actualCount; i++) {
            int fx = fx0 + i * step;
            List<PlanStep> pSteps = PowerRouter.routePowerToRect(fx, fy0, size, team, occupied, steps);
            if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(fx, fy0, size, team, steps)) {
                warnings.add("Не удалось подключить генератор #" + (i + 1) + " к энергосети.");
            } else {
                steps.addAll(pSteps);
            }
        }
        int powerEnd = steps.size();

        for (int gi : genIndices) {
            for (int li = botStart; li < botEnd; li++) {
                dependencies.add(new PlanDependency(li, gi, DependencyType.LIQUID,
                    "Подвести " + bottomLiquid.localizedName + " к генератору"));
            }
            for (int ti = topStart; ti < topEnd; ti++) {
                dependencies.add(new PlanDependency(ti, gi, DependencyType.LIQUID,
                    "Подвести " + topLiquid.localizedName + " к генератору"));
            }
            for (int pi = powerStart; pi < powerEnd; pi++) {
                dependencies.add(new PlanDependency(gi, pi, DependencyType.POWER,
                    "Подключить генератор к энергосети"));
            }
        }

        String finalTitle = "Энергоферма: " + generator.localizedName + " ×" + actualCount;
        PlanCost cost = PlanCost.calculate(steps, team);
        if (!cost.affordable()) {
            warnings.add(0, "В ядре недостаточно ресурсов для полной энергофермы.");
            return new AssistantPlan(finalTitle, steps, warnings, PlanStatus.BLOCKED, cost, List.of(), dependencies);
        }
        return new AssistantPlan(finalTitle, steps, warnings, PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of(), dependencies);
    }

    private static AssistantPlan buildSteamFarm(int desiredCount, Team team, CoreBuild core) {
        String title = "Энергоферма: Конденсаторы пара";
        if (!isBuildable(Blocks.turbineCondenser)) {
            return new AssistantPlan(title, List.of(),
                List.of("Блок «" + Blocks.turbineCondenser.localizedName + "» ещё не открыт."), PlanStatus.BLOCKED);
        }

        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));
        List<PlanStep> steps = new ArrayList<>();
        int placed = 0;
        for (int i = 0; i < desiredCount; i++) {
            PlanStep vent = PowerAuditor.planTurbineCondenser(core.tileX(), core.tileY(), team, occupied);
            if (vent == null) break;
            steps.add(vent);
            steps.addAll(PowerRouter.routePowerToRect(
                vent.x(), vent.y(), Blocks.turbineCondenser.size, team, occupied, steps));
            placed++;
        }

        if (placed == 0) {
            return new AssistantPlan(title, List.of(),
                List.of("Свободных выходов пара рядом не найдено."), PlanStatus.BLOCKED);
        }

        String finalTitle = "Энергоферма: " + Blocks.turbineCondenser.localizedName + " ×" + placed;
        PlanCost cost = PlanCost.calculate(steps, team);
        List<String> warnings = new ArrayList<>();
        if (!cost.affordable()) {
            warnings.add("В ядре недостаточно ресурсов для энергофермы.");
            return new AssistantPlan(finalTitle, steps, warnings, PlanStatus.BLOCKED, cost, List.of());
        }
        return new AssistantPlan(finalTitle, steps, warnings, PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of());
    }

    private static int[] findFarmOrigin(
        Block block, int count, int step, int cx, int cy, Team team, Set<Long> occupied
    ) {
        int size = block.size;
        int half = size / 2;
        int[] best = null;
        double bestDist = Double.MAX_VALUE;
        for (int r = 0; r <= 34; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int fx0 = cx + dx;
                    int fy0 = cy + dy;
                    if (!canPlaceFarmAt(block, count, step, half, fx0, fy0, team, occupied)) continue;
                    double d = Math.hypot(fx0 - cx, fy0 - cy);
                    if (d < bestDist) {
                        bestDist = d;
                        best = new int[]{fx0, fy0};
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean canPlaceFarmAt(
        Block block, int count, int step, int half, int fx0, int fy0, Team team, Set<Long> occupied
    ) {
        if (Vars.world == null) return false;
        for (int i = 0; i < count; i++) {
            int fx = fx0 + i * step;
            if (!FogHelper.isDiscovered(team, fx, fy0)) return false;
            if (!SafeBuild.canPlace(block, team, fx, fy0, 0, occupied)) return false;
            if (overlapsSquare(fx, fy0, block.size, occupied)) return false;
        }
        int lastFx = fx0 + (count - 1) * step;
        int[] ys = {fy0 - half - 1, fy0 - half - 2, fy0 + half + 1, fy0 + half + 2};
        for (int x = fx0; x <= lastFx; x++) {
            for (int y : ys) {
                if (!FogHelper.isDiscovered(team, x, y)) return false;
                if (occupied.contains(GridPathfinder.pack(x, y))) return false;
                if (!SafeBuild.canPlace(Blocks.reinforcedConduit, team, x, y, 0, occupied)) return false;
            }
        }
        return true;
    }

    private static int[] findLiquidAnchor(int coreX, int coreY, Liquid a, Liquid b, Team team) {
        Building srcA = LiquidRouter.findExistingLiquidSource(coreX, coreY, a, team);
        if (srcA != null) return new int[]{srcA.tileX(), srcA.tileY()};
        if (Vars.world != null) {
            int bestX = coreX, bestY = coreY;
            double bestD = Double.MAX_VALUE;
            int w = Vars.world.width(), h = Vars.world.height();
            for (int x = 0; x < w; x += 3) {
                for (int y = 0; y < h; y += 3) {
                    if (!FogHelper.isDiscovered(team, x, y)) continue;
                    Tile t = Vars.world.tile(x, y);
                    if (t != null && t.floor() != null && t.floor().liquidDrop == a) {
                        double d = Math.hypot(x - coreX, y - coreY);
                        if (d < bestD) {
                            bestD = d;
                            bestX = x;
                            bestY = y;
                        }
                    }
                }
            }
            if (bestD < Double.MAX_VALUE) return new int[]{bestX, bestY};
        }
        Building srcB = LiquidRouter.findExistingLiquidSource(coreX, coreY, b, team);
        if (srcB != null) return new int[]{srcB.tileX(), srcB.tileY()};
        return new int[]{coreX, coreY};
    }

    private static boolean hasLiquidAvailable(Team team, Liquid liquid) {
        if (LiquidRouter.findExistingLiquidSource(0, 0, liquid, team) != null) return true;
        if (Vars.world == null) return false;
        int w = Vars.world.width(), h = Vars.world.height();
        for (int x = 0; x < w; x += 4) {
            for (int y = 0; y < h; y += 4) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                Tile t = Vars.world.tile(x, y);
                if (t != null && t.floor() != null && t.floor().liquidDrop == liquid) return true;
            }
        }
        return false;
    }

    private static boolean isBuildable(Block b) {
        if (b == null || !b.unlockedNow() || !b.environmentBuildable()) return false;
        return Vars.state == null || Vars.state.rules == null || !Vars.state.rules.bannedBlocks.contains(b);
    }

    private static boolean overlapsSquare(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int x = cx + off; x < cx + off + size; x++) {
            for (int y = cy + off; y < cy + off + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markSquare(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int x = cx + off; x < cx + off + size; x++) {
            for (int y = cy + off; y < cy + off + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }
}
