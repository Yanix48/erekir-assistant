package erekirassistant.production;

import erekirassistant.planning.ErekirRules;
import mindustry.Vars;
import mindustry.type.ItemStack;
import mindustry.type.LiquidStack;
import mindustry.world.Block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recursive Erekir production chain & per-second resource balance calculator.
 * Builds a unified recipe tree, aggregates shared intermediate & raw resources,
 * accounts for existing factory capacity, alternative recipes, liquids, heat, power,
 * logistics throughput limits, cycles, and exact deficits.
 */
public final class ProductionBalancer {
    public static final double DUCT_CAPACITY_PER_SEC = 15.0;
    public static final double SURGE_CONVEYOR_CAPACITY_PER_SEC = 50.0;
    public static final double REINFORCED_CONDUIT_CAPACITY_PER_SEC = 100.0;

    public record RecipeNode(
        String product,
        String blockName,
        double craftTimeSec,
        double outputPerCraft,
        Map<String, Double> itemInputsPerCraft,
        Map<String, Double> liquidInputsPerSec,
        double heatRequired,
        double powerPerSec,
        Map<String, Double> liquidOutputsPerSec
    ) {
        public RecipeNode(
            String product,
            String blockName,
            double craftTimeSec,
            double outputPerCraft,
            Map<String, Double> itemInputsPerCraft,
            Map<String, Double> liquidInputsPerSec,
            double heatRequired,
            double powerPerSec
        ) {
            this(product, blockName, craftTimeSec, outputPerCraft, itemInputsPerCraft, liquidInputsPerSec,
                heatRequired, powerPerSec, Map.of());
        }

        public double outputPerSec() {
            return outputPerCraft / Math.max(0.05, craftTimeSec);
        }
    }

    public record RecipeTreeNode(
        String product,
        String blockName,
        double requiredRatePerSec,
        int existingFactories,
        int additionalFactoriesNeeded,
        double achievedRatePerSec,
        double powerPerSec,
        double heatRequired,
        List<RecipeTreeNode> children
    ) {}

    public enum SupplyStatus {
        CONFIRMED_SUFFICIENT,
        CONFIRMED_DEFICIT,
        UNCONFIRMED_SUPPLY
    }

    public record RecursiveBalanceReport(
        String targetProduct,
        double requestedRatePerSec,
        RecipeTreeNode rootTree,
        Map<String, Integer> existingFactoriesByBlock,
        Map<String, Integer> additionalFactoriesByBlock,
        Map<String, Double> totalItemConsumptionPerSec,
        Map<String, Double> totalLiquidConsumptionPerSec,
        Map<String, Double> totalLiquidByproductPerSec,
        Map<String, Double> resourceDeficitsPerSec,
        Map<String, Integer> factoryDeficits,
        double totalPowerPerSec,
        double totalHeatRequired,
        boolean hasCycle,
        List<String> recursiveChain,
        List<String> warnings,
        Map<String, SupplyStatus> resourceSupplyStatus,
        List<String> unconfirmedResources,
        Map<String, String> recipeSelectionReasons
    ) {
        public RecursiveBalanceReport(
            String targetProduct,
            double requestedRatePerSec,
            RecipeTreeNode rootTree,
            Map<String, Integer> existingFactoriesByBlock,
            Map<String, Integer> additionalFactoriesByBlock,
            Map<String, Double> totalItemConsumptionPerSec,
            Map<String, Double> totalLiquidConsumptionPerSec,
            Map<String, Double> totalLiquidByproductPerSec,
            Map<String, Double> resourceDeficitsPerSec,
            Map<String, Integer> factoryDeficits,
            double totalPowerPerSec,
            double totalHeatRequired,
            boolean hasCycle,
            List<String> recursiveChain,
            List<String> warnings
        ) {
            this(
                targetProduct, requestedRatePerSec, rootTree, existingFactoriesByBlock,
                additionalFactoriesByBlock, totalItemConsumptionPerSec, totalLiquidConsumptionPerSec,
                totalLiquidByproductPerSec, resourceDeficitsPerSec, factoryDeficits,
                totalPowerPerSec, totalHeatRequired, hasCycle, recursiveChain, warnings,
                Map.of(), List.of(), Map.of()
            );
        }

        public boolean balanced() {
            return !hasCycle
                && resourceDeficitsPerSec.isEmpty()
                && factoryDeficits.isEmpty()
                && (unconfirmedResources == null || unconfirmedResources.isEmpty());
        }
    }

    public record BalanceReport(
        String targetProduct,
        double requestedRatePerSec,
        int existingFactories,
        int additionalFactoriesNeeded,
        double totalOutputPerSec,
        double totalPowerPerSec,
        double totalHeatRequired,
        Map<String, Double> itemConsumptionPerSec,
        Map<String, Double> liquidConsumptionPerSec,
        List<String> recursiveChain,
        List<String> warnings
    ) {
        public double estimatedSecondsToAccumulate(int targetAmount, int currentAmount) {
            int remaining = Math.max(0, targetAmount - currentAmount);
            if (remaining == 0) return 0.0;
            if (totalOutputPerSec <= 1e-6) return Double.POSITIVE_INFINITY;
            return remaining / totalOutputPerSec;
        }
    }

    /** Headless fallback specs used only when {@code Vars.content} is unavailable (unit tests). */
    private static final Map<String, RecipeNode> HEADLESS_FALLBACK_RECIPES = Map.of(
        "silicon", new RecipeNode(
            "silicon", "silicon-arc-furnace", 50.0 / 60.0, 4.0,
            Map.of("graphite", 1.0, "sand", 4.0), Map.of(), 0.0, 300.0
        ),
        "oxide", new RecipeNode(
            "oxide", "oxidation-chamber", 120.0 / 60.0, 1.0,
            Map.of("beryllium", 1.0), Map.of("ozone", 2.0), 0.0, 30.0
        ),
        "carbide", new RecipeNode(
            "carbide", "carbide-crucible", 135.0 / 4.0 / 60.0, 1.0,
            Map.of("tungsten", 2.0, "graphite", 3.0), Map.of(), 40.0, 120.0
        ),
        "phase-fabric", new RecipeNode(
            "phase-fabric", "phase-synthesizer", 120.0 / 4.0 / 60.0, 1.0,
            Map.of("thorium", 2.0, "sand", 6.0), Map.of("ozone", 8.0), 32.0, 480.0
        ),
        "surge-alloy", new RecipeNode(
            "surge-alloy", "surge-crucible", 180.0 / 4.0 / 60.0, 1.0,
            Map.of("silicon", 3.0), Map.of("slag", 160.0), 40.0, 90.0
        ),
        "ozone", new RecipeNode(
            "ozone", "electrolyzer", 10.0 / 60.0, 4.0 / 6.0,
            Map.of(), Map.of("water", 10.0), 0.0, 60.0, Map.of("hydrogen", 6.0)
        ),
        "hydrogen", new RecipeNode(
            "hydrogen", "electrolyzer", 10.0 / 60.0, 1.0,
            Map.of(), Map.of("water", 10.0), 0.0, 60.0, Map.of("ozone", 4.0)
        ),
        "cyanogen", new RecipeNode(
            "cyanogen", "cyanogen-synthesizer", 80.0 / 4.0 / 60.0, 4.0,
            Map.of("graphite", 1.0), Map.of("arkycite", 160.0), 20.0, 120.0
        ),
        "nitrogen", new RecipeNode(
            "nitrogen", "atmospheric-concentrator", 1.0, 16.0,
            Map.of(), Map.of(), 24.0, 120.0
        )
    );

    private ProductionBalancer() {}

    public static RecipeNode fromRecipeSpec(String product, ErekirRules.RecipeSpec spec) {
        if (spec == null || product == null) return null;
        double craftSec = Math.max(0.05, spec.craftTimeSec());
        double outPerCraft = 0.0;
        for (ItemStack is : spec.itemOutputs()) {
            if (is.item != null && product.equalsIgnoreCase(is.item.name)) {
                outPerCraft = is.amount;
                break;
            }
        }
        if (outPerCraft <= 0.0) {
            for (LiquidStack ls : spec.liquidOutputs()) {
                if (ls.liquid != null && product.equalsIgnoreCase(ls.liquid.name)) {
                    outPerCraft = ls.amount * 60.0 * craftSec;
                    break;
                }
            }
        }
        if (outPerCraft <= 0.0) return null;

        Map<String, Double> items = new LinkedHashMap<>();
        for (ItemStack is : spec.itemInputs()) {
            if (is.item != null) items.put(is.item.name, (double) is.amount);
        }
        Map<String, Double> liquids = new LinkedHashMap<>();
        for (LiquidStack ls : spec.liquidInputs()) {
            if (ls.liquid != null) liquids.put(ls.liquid.name, ls.amount * 60.0);
        }
        Map<String, Double> liqOutputs = new LinkedHashMap<>();
        for (LiquidStack ls : spec.liquidOutputs()) {
            if (ls.liquid != null) liqOutputs.put(ls.liquid.name, ls.amount * 60.0);
        }
        return new RecipeNode(
            product.toLowerCase(), spec.blockName(), craftSec, outPerCraft,
            items, liquids, spec.heatRequired(), spec.powerPerSec(), liqOutputs
        );
    }

    public static RecipeNode recipeFor(String product) {
        List<RecipeNode> all = recipesFor(product);
        return all.isEmpty() ? null : all.get(0);
    }

    /** Returns all available Erekir recipes (including alternative blocks) that produce {@code product}. */
    public static List<RecipeNode> recipesFor(String product) {
        if (product == null || product.isEmpty()) return List.of();
        String key = product.toLowerCase();
        List<RecipeNode> out = new ArrayList<>();
        if (Vars.content != null && Vars.content.blocks() != null) {
            for (Block b : Vars.content.blocks()) {
                if (b == null || !b.environmentBuildable()) continue;
                if (b.shownPlanets != null && !b.shownPlanets.isEmpty()
                    && !b.shownPlanets.contains(mindustry.content.Planets.erekir)) continue;
                ErekirRules.RecipeSpec spec = ErekirRules.inspectRecipe(b);
                RecipeNode dynamic = fromRecipeSpec(key, spec);
                if (dynamic != null) out.add(dynamic);
            }
        }
        if (out.isEmpty()) {
            RecipeNode fb = HEADLESS_FALLBACK_RECIPES.get(key);
            if (fb != null) out.add(fb);
        }
        return out;
    }

    /** Detects cyclic dependencies across a custom recipe map. */
    public static boolean hasCycle(String rootProduct, Map<String, RecipeNode> recipes) {
        if (rootProduct == null || recipes == null) return false;
        return detectCycleDfs(rootProduct.toLowerCase(), recipes, new LinkedHashSet<>(), new LinkedHashSet<>());
    }

    private static boolean detectCycleDfs(
        String product, Map<String, RecipeNode> recipes, Set<String> visiting, Set<String> visited
    ) {
        if (visiting.contains(product)) return true;
        if (!visited.add(product)) return false;
        RecipeNode node = recipes.get(product);
        if (node == null) return false;
        visiting.add(product);
        for (String item : node.itemInputsPerCraft().keySet()) {
            if (recipes.containsKey(item) && detectCycleDfs(item, recipes, visiting, visited)) return true;
        }
        for (String liq : node.liquidInputsPerSec().keySet()) {
            if (recipes.containsKey(liq) && detectCycleDfs(liq, recipes, visiting, visited)) return true;
        }
        visiting.remove(product);
        return false;
    }

    /**
     * Full recursive production tree & balance analysis (Stage 4):
     * resolves intermediate recipes recursively, aggregates shared resource consumption,
     * checks existing capacity, alternative recipes, liquid inputs/outputs, heat, power,
     * logistics throughput, cycles, and exact deficits.
     */
    public static RecursiveBalanceReport analyzeRecursive(
        String targetProduct,
        double requestedRatePerSec,
        Map<String, Integer> existingFactoriesByBlock,
        Map<String, Double> availableSupplyPerSec,
        Map<String, List<RecipeNode>> customRecipes
    ) {
        Map<String, Integer> existingRemaining = new LinkedHashMap<>();
        if (existingFactoriesByBlock != null) {
            existingFactoriesByBlock.forEach((k, v) -> {
                if (k != null && v != null && v > 0) existingRemaining.put(k, v);
            });
        }

        Map<String, Integer> usedExisting = new LinkedHashMap<>();
        Map<String, Integer> additionalNeeded = new LinkedHashMap<>();
        Map<String, Double> totalItemConsumption = new LinkedHashMap<>();
        Map<String, Double> totalLiquidConsumption = new LinkedHashMap<>();
        Map<String, Double> totalLiquidByproducts = new LinkedHashMap<>();
        Map<String, Double> resourceDeficits = new LinkedHashMap<>();
        Map<String, Integer> factoryDeficits = new LinkedHashMap<>();
        Map<String, SupplyStatus> supplyStatus = new LinkedHashMap<>();
        List<String> unconfirmedResources = new ArrayList<>();
        Map<String, String> selectionReasons = new LinkedHashMap<>();
        List<String> chain = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        double[] totals = new double[2]; // [0]=power, [1]=heat
        boolean[] cycleFlag = new boolean[1];

        RecipeTreeNode root = expandRecursiveNode(
            targetProduct == null ? "" : targetProduct.toLowerCase(),
            Math.max(0.0, requestedRatePerSec),
            existingRemaining,
            usedExisting,
            additionalNeeded,
            totalItemConsumption,
            totalLiquidConsumption,
            totalLiquidByproducts,
            factoryDeficits,
            totals,
            chain,
            warnings,
            new LinkedHashSet<>(),
            cycleFlag,
            customRecipes,
            availableSupplyPerSec,
            selectionReasons
        );

        // Track remaining external supply & byproducts without double-counting across branches
        Map<String, Double> remainingSupply = new LinkedHashMap<>();
        if (availableSupplyPerSec != null) {
            availableSupplyPerSec.forEach((k, v) -> {
                if (k != null && v != null && !Double.isNaN(v) && v >= 0.0) {
                    remainingSupply.put(k, v);
                }
            });
        }
        Map<String, Double> remainingByproducts = new LinkedHashMap<>(totalLiquidByproducts);

        for (Map.Entry<String, Double> e : totalItemConsumption.entrySet()) {
            String item = e.getKey();
            double needed = e.getValue();
            if (needed > DUCT_CAPACITY_PER_SEC + 1e-6) {
                warnings.add("Потребление «" + item + "» (" + String.format("%.1f", needed)
                    + "/с) превышает пропускную способность одного Duct (15/с).");
            }
            if (!hasAnyRecipe(item, customRecipes)) {
                evaluateRawSupply(
                    item, needed, false,
                    availableSupplyPerSec, remainingSupply,
                    resourceDeficits, supplyStatus, unconfirmedResources, warnings
                );
            }
        }
        for (Map.Entry<String, Double> e : totalLiquidConsumption.entrySet()) {
            String liq = e.getKey();
            double needed = e.getValue();
            if (needed > REINFORCED_CONDUIT_CAPACITY_PER_SEC + 1e-6) {
                warnings.add("Потребление жидкости «" + liq + "» (" + String.format("%.1f", needed)
                    + "/с) превышает одну Reinforced Conduit (100/с).");
            }
            if (!hasAnyRecipe(liq, customRecipes)) {
                double byp = remainingByproducts.getOrDefault(liq, 0.0);
                double usedByp = Math.min(byp, needed);
                remainingByproducts.put(liq, Math.max(0.0, byp - usedByp));
                double externalNeeded = Math.max(0.0, needed - usedByp);
                if (externalNeeded <= 1e-6) {
                    supplyStatus.put(liq, SupplyStatus.CONFIRMED_SUFFICIENT);
                } else {
                    evaluateRawSupply(
                        liq, externalNeeded, true,
                        availableSupplyPerSec, remainingSupply,
                        resourceDeficits, supplyStatus, unconfirmedResources, warnings
                    );
                }
            }
        }

        return new RecursiveBalanceReport(
            targetProduct,
            requestedRatePerSec,
            root,
            Collections.unmodifiableMap(usedExisting),
            Collections.unmodifiableMap(additionalNeeded),
            Collections.unmodifiableMap(totalItemConsumption),
            Collections.unmodifiableMap(totalLiquidConsumption),
            Collections.unmodifiableMap(totalLiquidByproducts),
            Collections.unmodifiableMap(resourceDeficits),
            Collections.unmodifiableMap(factoryDeficits),
            totals[0],
            totals[1],
            cycleFlag[0],
            Collections.unmodifiableList(chain),
            Collections.unmodifiableList(warnings),
            Collections.unmodifiableMap(supplyStatus),
            Collections.unmodifiableList(unconfirmedResources),
            Collections.unmodifiableMap(selectionReasons)
        );
    }

    private static void evaluateRawSupply(
        String resource,
        double needed,
        boolean isLiquid,
        Map<String, Double> availableSupplyPerSec,
        Map<String, Double> remainingSupply,
        Map<String, Double> resourceDeficits,
        Map<String, SupplyStatus> supplyStatus,
        List<String> unconfirmedResources,
        List<String> warnings
    ) {
        if (needed <= 1e-6) {
            supplyStatus.put(resource, SupplyStatus.CONFIRMED_SUFFICIENT);
            return;
        }
        if (availableSupplyPerSec == null
            || !availableSupplyPerSec.containsKey(resource)
            || availableSupplyPerSec.get(resource) == null
            || Double.isNaN(availableSupplyPerSec.get(resource))
            || availableSupplyPerSec.get(resource) < 0.0) {
            supplyStatus.put(resource, SupplyStatus.UNCONFIRMED_SUPPLY);
            if (!unconfirmedResources.contains(resource)) {
                unconfirmedResources.add(resource);
            }
            warnings.add("Снабжение " + (isLiquid ? "жидкостью " : "ресурсом ")
                + "«" + resource + "» не подтверждено — отсутствуют данные о поставках.");
            return;
        }
        double sup = remainingSupply.getOrDefault(resource, 0.0);
        if (sup + 1e-6 < needed) {
            double deficit = needed - sup;
            resourceDeficits.merge(resource, deficit, Double::sum);
            remainingSupply.put(resource, 0.0);
            supplyStatus.put(resource, SupplyStatus.CONFIRMED_DEFICIT);
            warnings.add("Дефицит " + (isLiquid ? "жидкости " : "") + "«" + resource + "»: нужно "
                + String.format("%.1f", needed) + "/с, доступно "
                + String.format("%.1f", sup) + "/с (нехватка "
                + String.format("%.1f", deficit) + "/с).");
        } else {
            remainingSupply.put(resource, sup - needed);
            supplyStatus.put(resource, SupplyStatus.CONFIRMED_SUFFICIENT);
        }
    }

    private static RecipeTreeNode expandRecursiveNode(
        String product,
        double requiredRatePerSec,
        Map<String, Integer> existingRemaining,
        Map<String, Integer> usedExisting,
        Map<String, Integer> additionalNeeded,
        Map<String, Double> totalItemConsumption,
        Map<String, Double> totalLiquidConsumption,
        Map<String, Double> totalLiquidByproducts,
        Map<String, Integer> factoryDeficits,
        double[] totals,
        List<String> chain,
        List<String> warnings,
        Set<String> visiting,
        boolean[] cycleFlag,
        Map<String, List<RecipeNode>> customRecipes,
        Map<String, Double> availableSupplyPerSec,
        Map<String, String> selectionReasons
    ) {
        if (!visiting.add(product)) {
            cycleFlag[0] = true;
            warnings.add("Обнаружена циклическая производственная зависимость на продукте: " + product);
            return new RecipeTreeNode(product, "cycle", requiredRatePerSec, 0, 0, 0.0, 0.0, 0.0, List.of());
        }

        try {
            List<RecipeNode> candidates = lookupRecipes(product, customRecipes);
            if (candidates.isEmpty()) {
                warnings.add("Рецепт производства недоступен для продукта: " + product);
                return new RecipeTreeNode(product, "none", requiredRatePerSec, 0, 0, 0.0, 0.0, 0.0, List.of());
            }

            // Stage 4: Full-chain multi-recipe optimization
            RecipeNode chosen = selectBestRecipe(
                product, requiredRatePerSec, candidates, existingRemaining, visiting,
                customRecipes, availableSupplyPerSec, selectionReasons
            );

            double perFactoryOut = chosen.outputPerSec();
            int availExisting = existingRemaining.getOrDefault(chosen.blockName(), 0);
            int neededFactoriesTotal = requiredRatePerSec <= 1e-9 ? 0 : (int) Math.ceil(requiredRatePerSec / perFactoryOut);
            int takenExisting = Math.min(availExisting, neededFactoriesTotal);
            int addCount = Math.max(0, neededFactoriesTotal - takenExisting);

            if (takenExisting > 0) {
                existingRemaining.put(chosen.blockName(), availExisting - takenExisting);
                usedExisting.merge(chosen.blockName(), takenExisting, Integer::sum);
            }
            if (addCount > 0) {
                additionalNeeded.merge(chosen.blockName(), addCount, Integer::sum);
                factoryDeficits.merge(chosen.blockName(), addCount, Integer::sum);
            }
            if (!chain.contains(chosen.blockName())) {
                chain.add(chosen.blockName());
            }

            int totalFactories = takenExisting + addCount;
            double achieved = totalFactories * perFactoryOut;
            double nodePower = totalFactories * chosen.powerPerSec();
            double nodeHeat = totalFactories * chosen.heatRequired();
            totals[0] += nodePower;
            totals[1] += nodeHeat;

            if (chosen.liquidOutputsPerSec() != null) {
                for (Map.Entry<String, Double> outLiq : chosen.liquidOutputsPerSec().entrySet()) {
                    totalLiquidByproducts.merge(outLiq.getKey(), totalFactories * outLiq.getValue(), Double::sum);
                }
            }

            List<RecipeTreeNode> children = new ArrayList<>();
            for (Map.Entry<String, Double> inItem : chosen.itemInputsPerCraft().entrySet()) {
                double reqItemRate = totalFactories * (inItem.getValue() / chosen.craftTimeSec());
                totalItemConsumption.merge(inItem.getKey(), reqItemRate, Double::sum);
                if (hasAnyRecipe(inItem.getKey(), customRecipes)) {
                    children.add(expandRecursiveNode(
                        inItem.getKey(), reqItemRate, existingRemaining, usedExisting, additionalNeeded,
                        totalItemConsumption, totalLiquidConsumption, totalLiquidByproducts,
                        factoryDeficits, totals, chain, warnings, visiting, cycleFlag, customRecipes,
                        availableSupplyPerSec, selectionReasons
                    ));
                }
            }
            for (Map.Entry<String, Double> inLiq : chosen.liquidInputsPerSec().entrySet()) {
                double reqLiqRate = totalFactories * inLiq.getValue();
                totalLiquidConsumption.merge(inLiq.getKey(), reqLiqRate, Double::sum);
                if (hasAnyRecipe(inLiq.getKey(), customRecipes)) {
                    children.add(expandRecursiveNode(
                        inLiq.getKey(), reqLiqRate, existingRemaining, usedExisting, additionalNeeded,
                        totalItemConsumption, totalLiquidConsumption, totalLiquidByproducts,
                        factoryDeficits, totals, chain, warnings, visiting, cycleFlag, customRecipes,
                        availableSupplyPerSec, selectionReasons
                    ));
                }
            }

            return new RecipeTreeNode(
                product, chosen.blockName(), requiredRatePerSec,
                takenExisting, addCount, achieved, nodePower, nodeHeat,
                Collections.unmodifiableList(children)
            );
        } finally {
            visiting.remove(product);
        }
    }


    private static RecipeNode selectBestRecipe(
        String product,
        double requiredRatePerSec,
        List<RecipeNode> candidates,
        Map<String, Integer> existingRemaining,
        Set<String> visiting,
        Map<String, List<RecipeNode>> customRecipes,
        Map<String, Double> availableSupplyPerSec,
        Map<String, String> selectionReasons
    ) {
        if (candidates.size() == 1) {
            RecipeNode only = candidates.get(0);
            if (selectionReasons != null) {
                selectionReasons.put(product, "Единственный рецепт: " + only.blockName());
            }
            return only;
        }
        RecipeNode best = candidates.get(0);
        double bestScore = Double.POSITIVE_INFINITY;
        String bestReason = "";
        for (RecipeNode cand : candidates) {
            ChainScore sc = evaluateCandidateChain(
                product, cand, requiredRatePerSec,
                new LinkedHashMap<>(existingRemaining),
                new LinkedHashSet<>(visiting),
                customRecipes, availableSupplyPerSec
            );
            if (sc.score < bestScore - 1e-6) {
                bestScore = sc.score;
                best = cand;
                bestReason = sc.reason;
            }
        }
        if (selectionReasons != null && !bestReason.isEmpty()) {
            selectionReasons.put(product, bestReason);
        }
        return best;
    }

    private record ChainScore(double score, String reason) {}

    private static ChainScore evaluateCandidateChain(
        String product,
        RecipeNode cand,
        double requiredRatePerSec,
        Map<String, Integer> simExisting,
        Set<String> simVisiting,
        Map<String, List<RecipeNode>> customRecipes,
        Map<String, Double> availableSupplyPerSec
    ) {
        Map<String, Integer> usedEx = new LinkedHashMap<>();
        Map<String, Integer> addNeed = new LinkedHashMap<>();
        Map<String, Double> itemCons = new LinkedHashMap<>();
        Map<String, Double> liqCons = new LinkedHashMap<>();
        Map<String, Double> liqByp = new LinkedHashMap<>();
        Map<String, Integer> facDef = new LinkedHashMap<>();
        double[] totals = new double[2];
        boolean[] cycle = new boolean[1];
        List<String> chain = new ArrayList<>();
        List<String> warns = new ArrayList<>();

        // Simulate forced root recipe for this candidate
        double perOut = cand.outputPerSec();
        int availEx = simExisting.getOrDefault(cand.blockName(), 0);
        int needTotal = requiredRatePerSec <= 1e-9 ? 0 : (int) Math.ceil(requiredRatePerSec / perOut);
        int takenEx = Math.min(availEx, needTotal);
        int addCount = Math.max(0, needTotal - takenEx);
        if (takenEx > 0) simExisting.put(cand.blockName(), availEx - takenEx);
        int totalFac = takenEx + addCount;
        totals[0] += totalFac * cand.powerPerSec();
        totals[1] += totalFac * cand.heatRequired();
        if (cand.liquidOutputsPerSec() != null) {
            cand.liquidOutputsPerSec().forEach((k, v) -> liqByp.merge(k, totalFac * v, Double::sum));
        }

        for (Map.Entry<String, Double> inItem : cand.itemInputsPerCraft().entrySet()) {
            double rate = totalFac * (inItem.getValue() / cand.craftTimeSec());
            itemCons.merge(inItem.getKey(), rate, Double::sum);
            if (hasAnyRecipe(inItem.getKey(), customRecipes)) {
                expandRecursiveNode(
                    inItem.getKey(), rate, simExisting, usedEx, addNeed,
                    itemCons, liqCons, liqByp, facDef, totals, chain, warns,
                    simVisiting, cycle, customRecipes, availableSupplyPerSec, null
                );
            }
        }
        for (Map.Entry<String, Double> inLiq : cand.liquidInputsPerSec().entrySet()) {
            double rate = totalFac * inLiq.getValue();
            liqCons.merge(inLiq.getKey(), rate, Double::sum);
            if (hasAnyRecipe(inLiq.getKey(), customRecipes)) {
                expandRecursiveNode(
                    inLiq.getKey(), rate, simExisting, usedEx, addNeed,
                    itemCons, liqCons, liqByp, facDef, totals, chain, warns,
                    simVisiting, cycle, customRecipes, availableSupplyPerSec, null
                );
            }
        }

        if (cycle[0]) {
            return new ChainScore(1e9, "Цикл в цепочке");
        }

        int totalNewFactories = addCount;
        for (int v : addNeed.values()) totalNewFactories += v;

        double rawCost = 0.0;
        double deficitPenalty = 0.0;
        double logisticsPenalty = 0.0;

        for (Map.Entry<String, Double> e : itemCons.entrySet()) {
            double rate = e.getValue();
            if (rate > DUCT_CAPACITY_PER_SEC + 1e-6) logisticsPenalty += (rate - DUCT_CAPACITY_PER_SEC) * 5.0;
            if (!hasAnyRecipe(e.getKey(), customRecipes)) {
                rawCost += rate * 10.0;
                if (availableSupplyPerSec != null && availableSupplyPerSec.containsKey(e.getKey())) {
                    double sup = availableSupplyPerSec.get(e.getKey());
                    if (sup + 1e-6 < rate) deficitPenalty += (rate - sup) * 500.0;
                }
            }
        }
        for (Map.Entry<String, Double> e : liqCons.entrySet()) {
            double rate = e.getValue();
            if (rate > REINFORCED_CONDUIT_CAPACITY_PER_SEC + 1e-6) {
                logisticsPenalty += (rate - REINFORCED_CONDUIT_CAPACITY_PER_SEC) * 2.0;
            }
            if (!hasAnyRecipe(e.getKey(), customRecipes)) {
                double netRate = Math.max(0.0, rate - liqByp.getOrDefault(e.getKey(), 0.0));
                rawCost += netRate * 1.0;
                if (availableSupplyPerSec != null && availableSupplyPerSec.containsKey(e.getKey())) {
                    double sup = availableSupplyPerSec.get(e.getKey());
                    if (sup + 1e-6 < netRate) deficitPenalty += (netRate - sup) * 100.0;
                }
            }
        }

        double score = totalNewFactories * 1000.0
            + rawCost
            + deficitPenalty
            + logisticsPenalty
            + totals[0] * 0.25
            + totals[1] * 15.0
            - takenEx * 200.0;

        String reason = cand.blockName()
            + ": сущ.заводов=" + takenEx
            + ", новых=" + totalNewFactories
            + ", энергия=" + Math.round(totals[0])
            + ", тепло=" + Math.round(totals[1]);
        return new ChainScore(score, reason);
    }

    private static List<RecipeNode> lookupRecipes(String product, Map<String, List<RecipeNode>> customRecipes) {
        if (customRecipes != null && customRecipes.containsKey(product)) {
            return customRecipes.get(product);
        }
        return recipesFor(product);
    }

    private static boolean hasAnyRecipe(String product, Map<String, List<RecipeNode>> customRecipes) {
        return !lookupRecipes(product, customRecipes).isEmpty();
    }

    public static BalanceReport calculateBalance(
        String targetProduct,
        double requestedRatePerSec,
        int existingFactories
    ) {
        return analyze(targetProduct, requestedRatePerSec, existingFactories, Map.of());
    }

    public static BalanceReport analyze(
        String targetProduct,
        double requestedRatePerSec,
        int existingFactories,
        Map<String, Double> availableSupplyPerSec
    ) {
        RecipeNode node = recipeFor(targetProduct);
        if (node == null) {
            return new BalanceReport(
                targetProduct, requestedRatePerSec, existingFactories, 0, 0.0, 0.0, 0.0,
                Map.of(), Map.of(), List.of(), List.of("Рецепт производства недоступен для продукта: " + targetProduct)
            );
        }

        double perFactoryOut = node.outputPerSec();
        int safeExisting = Math.max(0, existingFactories);
        double existingOut = safeExisting * perFactoryOut;

        int additional = 0;
        if (requestedRatePerSec > existingOut + 1e-6) {
            additional = (int) Math.ceil((requestedRatePerSec - existingOut) / perFactoryOut);
        }
        int totalFactories = safeExisting + additional;
        double totalOut = totalFactories * perFactoryOut;

        Map<String, Double> itemRates = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : node.itemInputsPerCraft().entrySet()) {
            itemRates.put(e.getKey(), totalFactories * (e.getValue() / node.craftTimeSec()));
        }
        Map<String, Double> liqRates = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : node.liquidInputsPerSec().entrySet()) {
            liqRates.put(e.getKey(), totalFactories * e.getValue());
        }

        List<String> chain = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        Set<String> visiting = new LinkedHashSet<>();
        collectRecursiveChain(targetProduct, visited, visiting, chain, warnings);

        if (totalOut > DUCT_CAPACITY_PER_SEC) {
            warnings.add("Выход " + targetProduct + " (" + String.format("%.1f", totalOut)
                + "/с) превышает пропускную способность Duct (15/с) — нужен раздельный вывод или Surge Conveyor.");
        }
        for (Map.Entry<String, Double> e : itemRates.entrySet()) {
            if (e.getValue() > DUCT_CAPACITY_PER_SEC) {
                warnings.add("Потребление «" + e.getKey() + "» (" + String.format("%.1f", e.getValue())
                    + "/с) превышает пропускную способность одного Duct (15/с).");
            }
            if (availableSupplyPerSec != null && availableSupplyPerSec.containsKey(e.getKey())) {
                double sup = availableSupplyPerSec.get(e.getKey());
                if (sup + 1e-6 < e.getValue()) {
                    warnings.add("Дефицит «" + e.getKey() + "»: нужно "
                        + String.format("%.1f", e.getValue()) + "/с, доступно "
                        + String.format("%.1f", sup) + "/с.");
                }
            }
        }
        for (Map.Entry<String, Double> e : liqRates.entrySet()) {
            if (availableSupplyPerSec != null && availableSupplyPerSec.containsKey(e.getKey())) {
                double sup = availableSupplyPerSec.get(e.getKey());
                if (sup + 1e-6 < e.getValue()) {
                    warnings.add("Дефицит жидкости «" + e.getKey() + "»: нужно "
                        + String.format("%.1f", e.getValue()) + "/с, доступно "
                        + String.format("%.1f", sup) + "/с.");
                }
            }
        }

        return new BalanceReport(
            targetProduct,
            requestedRatePerSec,
            safeExisting,
            additional,
            totalOut,
            totalFactories * node.powerPerSec(),
            totalFactories * node.heatRequired(),
            itemRates,
            liqRates,
            chain,
            warnings
        );
    }

    private static void collectRecursiveChain(
        String product, Set<String> visited, Set<String> visiting, List<String> out, List<String> warnings
    ) {
        if (product == null) return;
        String key = product.toLowerCase();
        if (visiting.contains(key)) {
            warnings.add("Обнаружена циклическая производственная зависимость на продукте: " + key);
            return;
        }
        if (!visited.add(key)) return;
        RecipeNode node = recipeFor(key);
        if (node == null) return;
        visiting.add(key);
        out.add(node.blockName());
        for (String item : node.itemInputsPerCraft().keySet()) {
            if (recipeFor(item) != null) collectRecursiveChain(item, visited, visiting, out, warnings);
        }
        for (String liq : node.liquidInputsPerSec().keySet()) {
            if (recipeFor(liq) != null) collectRecursiveChain(liq, visited, visiting, out, warnings);
        }
        visiting.remove(key);
    }
}
