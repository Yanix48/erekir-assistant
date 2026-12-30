package erekirassistant.planning;

import mindustry.Vars;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Aggregates resource costs for a plan and compares them against the team's core. */
public final class PlanCost {
    private final List<Entry> entries;
    private final boolean affordable;

    public record Entry(Item item, int required, int available) {
        public int missing() {
            return Math.max(0, required - available);
        }
    }

    public static PlanCost unaffordableEmpty() {
        return new PlanCost(List.of(), false);
    }

    private PlanCost(List<Entry> entries, boolean affordable) {
        this.entries = List.copyOf(entries);
        this.affordable = affordable;
    }

    public static PlanCost calculate(List<PlanStep> steps, Team team) {
        Map<Item, Integer> totals = new LinkedHashMap<>();
        for (PlanStep step : steps) {
            Block block = step.resolveBlock();
            if (block == null || block.requirements == null) continue;
            if (Vars.world != null && team != null) {
                mindustry.world.Tile existing = Vars.world.tile(step.x(), step.y());
                if (existing != null && existing.block() == block && existing.build != null
                    && existing.build.team == team
                    && existing.build.tileX() == step.x() && existing.build.tileY() == step.y()) {
                    continue;
                }
            }
            float mult = (Vars.state != null && Vars.state.rules != null) ? Vars.state.rules.buildCostMultiplier : 1f;
            for (ItemStack stack : block.requirements) {
                if (stack != null && stack.item != null && stack.amount > 0) {
                    int amt = Math.round(stack.amount * mult);
                    if (amt > 0) totals.merge(stack.item, amt, Integer::sum);
                }
            }
        }

        if (totals.isEmpty()) {
            return new PlanCost(List.of(), true);
        }

        boolean infinite = (Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources)
            || (team != null && team.rules().infiniteResources);
        CoreBuild core = team != null ? team.core() : null;

        List<Entry> entries = new ArrayList<>();
        boolean affordable = true;
        for (Map.Entry<Item, Integer> entry : totals.entrySet()) {
            Item item = entry.getKey();
            int required = entry.getValue();
            int available = infinite ? required : (core != null ? core.items.get(item) : 0);
            if (!infinite && available < required) {
                affordable = false;
            }
            entries.add(new Entry(item, required, available));
        }

        return new PlanCost(entries, affordable);
    }

    public List<Entry> entries() {
        return entries;
    }

    public boolean affordable() {
        return affordable;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public String summaryText() {
        if (entries.isEmpty()) return "Стоимость: не требуется";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (i > 0) sb.append(" · ");
            if (e.missing() > 0) {
                sb.append("[scarlet]").append(e.item().localizedName)
                  .append(": ").append(e.available()).append("/").append(e.required())
                  .append(" (не хватает ").append(e.missing()).append(")[white]");
            } else {
                sb.append("[accent]").append(e.item().localizedName)
                  .append(": ").append(e.required()).append("[white] (в ядре: ").append(e.available()).append(")");
            }
        }
        return sb.toString();
    }
}
