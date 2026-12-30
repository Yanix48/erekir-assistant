package erekirassistant.maintenance;

import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.PowerAuditor;
import erekirassistant.logistics.PowerRouter;
import erekirassistant.planning.PlanPrioritizer;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanCost;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.game.Teams.BlockPlan;
import mindustry.gen.Building;
import mindustry.world.Block;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.safety.SafeBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plans reconstruction of destroyed allied blocks and placement of regen projectors for damaged zones. */
public final class RepairPlanFactory {
    private static final int MAX_REBUILD_STEPS = 40;

    private RepairPlanFactory() {}

    public static AssistantPlan create() {
        if (Vars.player == null || Vars.world == null) {
            return new AssistantPlan("Ремонт и перестройка", List.of(),
                List.of("Мир ещё не загружен."), PlanStatus.BLOCKED);
        }

        Team team = Vars.player.team();
        if (team == null || team.data() == null) {
            return new AssistantPlan("Ремонт и перестройка", List.of(),
                List.of("Данные команды ещё не загружены."), PlanStatus.BLOCKED);
        }
        List<PlanStep> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<PlanDependency> dependencies = new ArrayList<>();
        Set<Long> occupied = new HashSet<>(SafeBuild.protectedTiles(team));

        // 1. Rebuild destroyed blocks recorded in team.data().plans (critical blocks first)
        List<BlockPlan> sortedPlans = new ArrayList<>();
        for (BlockPlan bp : team.data().plans) {
            if (bp != null && !bp.removed && bp.block != null) sortedPlans.add(bp);
        }
        sortedPlans.sort(java.util.Comparator.comparingInt(bp -> PlanPrioritizer.priority(bp.block)));
        for (BlockPlan bp : sortedPlans) {
            if (steps.size() >= MAX_REBUILD_STEPS) break;
            if (bp == null || bp.removed || bp.block == null) continue;
            if (!FogHelper.isDiscovered(team, bp.x, bp.y)) continue;
            if (!SafeBuild.canPlace(bp.block, team, bp.x, bp.y, bp.rotation, occupied)) continue;
            if (overlapsOccupied(occupied, bp.x, bp.y, bp.block.size)) continue;

            markFootprint(occupied, bp.x, bp.y, bp.block.size);
            steps.add(new PlanStep(
                bp.x, bp.y, bp.block.name, bp.rotation & 3,
                "Восстановить: " + bp.block.localizedName + " (" + bp.x + ", " + bp.y + ")",
                bp.config
            ));
        }

        // 2. Check damaged allied buildings and suggest a regenProjector if needed
        int damagedCount = 0;
        Building mostDamaged = null;
        float lowestRatio = 1f;
        for (Building b : team.data().buildings) {
            if (b != null && !b.dead && b.maxHealth > 0 && b.damaged()) {
                damagedCount++;
                float ratio = b.health / b.maxHealth;
                if (ratio < lowestRatio) {
                    lowestRatio = ratio;
                    mostDamaged = b;
                }
            }
        }

        if (damagedCount > 0) {
            warnings.add("На базе обнаружено повреждённых блоков: " + damagedCount + ".");
            if (mostDamaged != null
                && Blocks.regenProjector.unlockedNow()
                && Blocks.regenProjector.environmentBuildable()) {
                int[] pos = findNear(mostDamaged.tileX(), mostDamaged.tileY(), Blocks.regenProjector, team, occupied);
                if (pos != null) {
                    markFootprint(occupied, pos[0], pos[1], Blocks.regenProjector.size);
                    int regenIdx = steps.size();
                    steps.add(new PlanStep(pos[0], pos[1], Blocks.regenProjector.name, 0,
                        "Поставить " + Blocks.regenProjector.localizedName
                            + " рядом с повреждённой зоной (" + pos[0] + ", " + pos[1] + ")"));
                    int pStart = steps.size();
                    if (PowerAuditor.needsMorePower(team, 1.5f)) {
                        steps.addAll(PowerAuditor.planPowerSource(pos[0], pos[1], team, occupied, steps));
                    }
                    List<PlanStep> powerSteps = PowerRouter.routePowerToRect(
                        pos[0], pos[1], Blocks.regenProjector.size, team, occupied, steps
                    );
                    steps.addAll(powerSteps);
                    for (int i = pStart; i < steps.size(); i++) {
                        dependencies.add(new PlanDependency(i, regenIdx, DependencyType.POWER, "Подготовить питание регенератора"));
                    }
                    int lStart = steps.size();
                    erekirassistant.logistics.LiquidThroughputPlanner rLiq = new erekirassistant.logistics.LiquidThroughputPlanner();
                    List<PlanStep> hydroSteps = rLiq.routeLiquidToRect(
                        pos[0], pos[1], Blocks.regenProjector.size, mindustry.content.Liquids.hydrogen,
                        team, occupied, "Водород для регенератора", true, steps
                    );
                    if (!hydroSteps.isEmpty()) {
                        steps.addAll(hydroSteps);
                        for (int i = lStart; i < steps.size(); i++) {
                            dependencies.add(new PlanDependency(i, regenIdx, DependencyType.LIQUID, "Подготовить водород для регенератора"));
                        }
                    } else {
                        warnings.add("«" + Blocks.regenProjector.localizedName + "» требует водород (Liquids.hydrogen) для работы.");
                    }
                }
            }
        }

        if (steps.isEmpty()) {
            return new AssistantPlan(
                "Ремонт и перестройка",
                List.of(),
                List.of(damagedCount == 0
                    ? "Разрушенных и повреждённых блоков не обнаружено."
                    : "Повреждения есть, но разрушенных блоков для перестройки нет."),
                PlanStatus.BLOCKED
            );
        }

        PlanCost cost = PlanCost.calculate(steps, team);
        if (cost.affordable()) {
            return new AssistantPlan("Ремонт и перестройка", steps, warnings,
                PlanStatus.WAITING_FOR_CONFIRMATION, cost, List.of(), dependencies);
        }

        List<PlanStep> affordable = new ArrayList<>();
        for (PlanStep step : steps) {
            List<PlanStep> test = new ArrayList<>(affordable);
            test.add(step);
            if (PlanCost.calculate(test, team).affordable()) {
                affordable.add(step);
            }
        }

        List<AssistantPlan> alternatives = new ArrayList<>();
        if (!affordable.isEmpty()) {
            alternatives.add(new AssistantPlan(
                "Частичное восстановление (" + affordable.size() + " из " + steps.size() + ")",
                affordable,
                List.of("Восстановить столько блоков, на сколько хватает ресурсов ядра."),
                PlanStatus.WAITING_FOR_CONFIRMATION,
                PlanCost.calculate(affordable, team),
                List.of()
            ));
        }

        warnings.add(0, "Недостаточно ресурсов в ядре для полного восстановления.");
        return new AssistantPlan("Ремонт и перестройка (полный план)", steps, warnings,
            PlanStatus.BLOCKED, cost, alternatives);
    }

    private static int[] findNear(int cx, int cy, Block block, Team team, Set<Long> occupied) {
        for (int r = 1; r <= 6; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int tx = cx + dx;
                    int ty = cy + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    if (overlapsOccupied(occupied, tx, ty, block.size)) continue;
                    if (SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) {
                        return new int[]{tx, ty};
                    }
                }
            }
        }
        return null;
    }

    private static boolean overlapsOccupied(Set<Long> occupied, int cx, int cy, int size) {
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                if (occupied.contains(GridPathfinder.pack(cx + off + dx, cy + off + dy))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void markFootprint(Set<Long> occupied, int cx, int cy, int size) {
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                occupied.add(GridPathfinder.pack(cx + off + dx, cy + off + dy));
            }
        }
    }
}
