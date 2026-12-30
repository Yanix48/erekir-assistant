package erekirassistant.mining;

import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Evaluates multiple drill-packing variants (single-tier, compact, and hybrid large+small)
 * on a deposit and selects the layout that maximizes ore yield while minimizing resource cost.
 */
public final class MiningLayoutOptimizer {
    private MiningLayoutOptimizer() {}

    public record VariantResult(
        List<DrillPacker.Placed> drills,
        Set<Long> reserved,
        double totalRate,
        int totalCoverage,
        int resourceCost,
        boolean affordable,
        int variantsEvaluated,
        String description
    ) {}

    public static VariantResult optimizeDeposit(
        WorldTerrain terrain,
        OreDeposit dep,
        List<DrillSpec> availableSpecs,
        Set<Long> occupiedTiles,
        int maxDrills,
        int destX,
        int destY,
        CoreBuild core
    ) {
        if (terrain == null || dep == null || availableSpecs == null || availableSpecs.isEmpty() || maxDrills <= 0) {
            return null;
        }

        List<DrillSpec> matching = new ArrayList<>();
        for (DrillSpec spec : availableSpecs) {
            if (spec != null && spec.mines(dep.ore()) && kindMatches(dep.kind(), spec.kind)) {
                matching.add(spec);
            }
        }
        if (matching.isEmpty()) return null;

        List<Candidate> candidates = new ArrayList<>();
        int evaluated = 0;

        // 1. Evaluate every single-spec packing variant (and reverse-anchor variant)
        for (DrillSpec spec : matching) {
            evaluated++;
            DrillPacker.Packing p1 = DrillPacker.pack(terrain, dep, spec, occupiedTiles, maxDrills, destX, destY);
            if (!p1.placed().isEmpty()) {
                candidates.add(scoreVariant(p1.placed(), p1.reserved(), core, ((Block) spec.block).localizedName));
            }

            // Also try anchoring from the opposite side of the deposit (helps on corners/ledges)
            if (maxDrills >= 2) {
                int oppX = (int) Math.round(dep.centerX() * 2 - destX);
                int oppY = (int) Math.round(dep.centerY() * 2 - destY);
                evaluated++;
                DrillPacker.Packing p2 = DrillPacker.pack(terrain, dep, spec, occupiedTiles, maxDrills, oppX, oppY);
                if (!p2.placed().isEmpty()) {
                    candidates.add(scoreVariant(p2.placed(), p2.reserved(), core, ((Block) spec.block).localizedName + " (альт.)"));
                }
            }
        }

        // 2. Evaluate hybrid variants (e.g. 1..k large bores + compact 2x2 bores in remaining corners)
        if (maxDrills >= 2 && matching.size() >= 2) {
            for (DrillSpec largeSpec : matching) {
                if (largeSpec.size < 3) continue;
                for (DrillSpec smallSpec : matching) {
                    if (smallSpec.size >= largeSpec.size) continue;
                    for (int largeCap = 1; largeCap < maxDrills; largeCap++) {
                        evaluated++;
                        DrillPacker.Packing first = DrillPacker.pack(
                            terrain, dep, largeSpec, occupiedTiles, largeCap, destX, destY);
                        if (first.placed().isEmpty()) break;

                        Set<Long> nextReserved = new HashSet<>(occupiedTiles);
                        nextReserved.addAll(first.reserved());
                        int rem = maxDrills - first.placed().size();
                        if (rem <= 0) break;

                        DrillPacker.Packing second = DrillPacker.pack(
                            terrain, dep, smallSpec, nextReserved, rem, destX, destY);
                        if (!second.placed().isEmpty()) {
                            List<DrillPacker.Placed> combined = new ArrayList<>(first.placed());
                            combined.addAll(second.placed());
                            Set<Long> combinedRes = new HashSet<>(first.reserved());
                            combinedRes.addAll(second.reserved());
                            candidates.add(scoreVariant(
                                combined, combinedRes, core,
                                ((Block) largeSpec.block).localizedName + " + " + ((Block) smallSpec.block).localizedName));
                        }
                        if (first.placed().size() < largeCap) break;
                    }
                }
            }
        }

        if (candidates.isEmpty()) return null;

        Candidate best = candidates.get(0);
        for (int i = 1; i < candidates.size(); i++) {
            if (candidates.get(i).score > best.score) {
                best = candidates.get(i);
            }
        }

        String summary = String.format(
            Locale.ROOT,
            "Оптимизатор (%d вар.): %s · %.1f/с · охват %d · %d ед. рес.",
            evaluated, best.description, best.totalRate, best.totalCoverage, best.resourceCost
        );
        return new VariantResult(
            best.drills, best.reserved, best.totalRate, best.totalCoverage,
            best.resourceCost, best.affordable, evaluated, summary
        );
    }

    /** Standalone entry point: builds an optimized mining plan for the given resource/count. */
    public static erekirassistant.planning.AssistantPlan createOptimalPlan(
        Item filterItem, int maxDrills, boolean autoConnect
    ) {
        boolean prev = MiningPlanFactory.isOptimizerEnabled();
        MiningPlanFactory.setOptimizerEnabled(true);
        try {
            return MiningPlanFactory.create(filterItem, maxDrills, autoConnect);
        } finally {
            MiningPlanFactory.setOptimizerEnabled(prev);
        }
    }

    private record Candidate(
        List<DrillPacker.Placed> drills,
        Set<Long> reserved,
        double totalRate,
        int totalCoverage,
        int resourceCost,
        boolean affordable,
        double score,
        String description
    ) {}

    private static Candidate scoreVariant(
        List<DrillPacker.Placed> drills, Set<Long> reserved, CoreBuild core, String description
    ) {
        double totalRate = 0.0;
        int totalCov = 0;
        int resourceCost = 0;
        java.util.Map<Item, Integer> needed = new java.util.HashMap<>();

        for (DrillPacker.Placed p : drills) {
            totalRate += p.rate();
            totalCov += p.coverage();
            Block b = (Block) p.spec().block;
            if (b != null && b.requirements != null) {
                for (ItemStack st : b.requirements) {
                    resourceCost += st.amount;
                    needed.merge(st.item, st.amount, Integer::sum);
                }
            }
            // Account for estimated power/liquid infrastructure overhead when comparing cheap vs expensive drills
            if (b != null && b.hasPower && b.consPower != null) resourceCost += 12;
            if (p.spec().requiresLiquid) resourceCost += 35;
        }

        boolean affordable = true;
        if (core != null) {
            for (var e : needed.entrySet()) {
                if (core.items.get(e.getKey()) < e.getValue()) {
                    affordable = false;
                    break;
                }
            }
        }

        // Primary: maximize ore yield (totalRate & coverage); Secondary: minimize resource cost; Prefer affordable layouts
        double score = (affordable ? 1_000_000.0 : 0.0)
            + totalRate * 1000.0
            + totalCov * 15.0
            - resourceCost * 0.65;
        return new Candidate(drills, reserved, totalRate, totalCov, resourceCost, affordable, score, description);
    }

    private static boolean kindMatches(OreDeposit.Kind dep, DrillSpec.Kind spec) {
        return (dep == OreDeposit.Kind.FLOOR && spec == DrillSpec.Kind.FLOOR)
            || (dep == OreDeposit.Kind.WALL && spec == DrillSpec.Kind.BEAM)
            || (dep == OreDeposit.Kind.CRUSH && spec == DrillSpec.Kind.CRUSH);
    }
}
