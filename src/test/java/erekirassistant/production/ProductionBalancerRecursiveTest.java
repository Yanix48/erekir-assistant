package erekirassistant.production;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductionBalancerRecursiveTest {

    @Test
    void recursiveTreeAggregatesSharedIntermediatesPowerAndHeat() {
        // Surge-alloy requires silicon (crafted by silicon-arc-furnace from graphite + sand) + slag + 40 heat
        ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
            "surge-alloy", 1.0, Map.of(), Map.of("graphite", 1.0, "sand", 2.0, "slag", 100.0), null
        );
        assertFalse(rep.hasCycle());
        assertNotNull(rep.rootTree());
        assertEquals(1, rep.additionalFactoriesByBlock().get("surge-crucible"));
        assertTrue(rep.additionalFactoriesByBlock().getOrDefault("silicon-arc-furnace", 0) >= 1);
        assertTrue(rep.totalItemConsumptionPerSec().containsKey("graphite"));
        assertTrue(rep.totalItemConsumptionPerSec().containsKey("sand"));
        assertTrue(rep.totalPowerPerSec() >= 390.0, "Must sum surge-crucible (90) + silicon-arc-furnace (300)");
        assertEquals(40.0, rep.totalHeatRequired(), 0.01);
        assertTrue(rep.resourceDeficitsPerSec().containsKey("sand"));
        assertTrue(rep.resourceDeficitsPerSec().containsKey("slag"));
    }

    @Test
    void alternativeRecipeUsesExistingCapacityFirst() {
        ProductionBalancer.RecipeNode slow = new ProductionBalancer.RecipeNode(
            "custom-ingot", "slow-smelter", 2.0, 1.0, Map.of("ore", 1.0), Map.of(), 0.0, 50.0
        );
        ProductionBalancer.RecipeNode fast = new ProductionBalancer.RecipeNode(
            "custom-ingot", "fast-smelter", 1.0, 2.0, Map.of("ore", 2.0), Map.of(), 10.0, 150.0
        );
        Map<String, List<ProductionBalancer.RecipeNode>> custom = Map.of("custom-ingot", List.of(slow, fast));

        ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
            "custom-ingot", 2.0, Map.of("fast-smelter", 1), Map.of("ore", 10.0), custom
        );
        assertEquals(1, rep.existingFactoriesByBlock().getOrDefault("fast-smelter", 0));
        assertTrue(rep.additionalFactoriesByBlock().isEmpty());
        assertTrue(rep.balanced());
    }

    @Test
    void recursiveCycleDetectionStopsGracefully() {
        ProductionBalancer.RecipeNode a = new ProductionBalancer.RecipeNode(
            "item-a", "maker-a", 1.0, 1.0, Map.of("item-b", 1.0), Map.of(), 0.0, 10.0
        );
        ProductionBalancer.RecipeNode b = new ProductionBalancer.RecipeNode(
            "item-b", "maker-b", 1.0, 1.0, Map.of("item-a", 1.0), Map.of(), 0.0, 10.0
        );
        Map<String, List<ProductionBalancer.RecipeNode>> custom = Map.of("item-a", List.of(a), "item-b", List.of(b));

        ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
            "item-a", 1.0, Map.of(), Map.of(), custom
        );
        assertTrue(rep.hasCycle());
        assertFalse(rep.balanced());
    }

    @Test
    void missingSupplyDataMarksUnconfirmedAndNotBalanced() {
        ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
            "carbide", 1.0, Map.of(), Map.of("tungsten", 10.0), null // graphite supply missing!
        );
        assertFalse(rep.balanced(), "Missing raw supply data must never report balanced");
        assertTrue(rep.unconfirmedResources().contains("graphite"));
        assertEquals(ProductionBalancer.SupplyStatus.UNCONFIRMED_SUPPLY,
            rep.resourceSupplyStatus().get("graphite"));
        assertEquals(ProductionBalancer.SupplyStatus.CONFIRMED_SUFFICIENT,
            rep.resourceSupplyStatus().get("tungsten"));
    }

    @Test
    void alternativeRecipeSelectsLowerTotalChainCost() {
        ProductionBalancer.RecipeNode expensive = new ProductionBalancer.RecipeNode(
            "alloy-x", "heavy-forge", 1.0, 1.0,
            Map.of("raw-ore", 8.0), Map.of(), 20.0, 600.0
        );
        ProductionBalancer.RecipeNode efficient = new ProductionBalancer.RecipeNode(
            "alloy-x", "arc-forge", 1.0, 1.0,
            Map.of("raw-ore", 2.0), Map.of(), 0.0, 120.0
        );
        Map<String, List<ProductionBalancer.RecipeNode>> custom = Map.of(
            "alloy-x", List.of(expensive, efficient)
        );

        ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
            "alloy-x", 1.0, Map.of("heavy-forge", 1, "arc-forge", 1), Map.of("raw-ore", 10.0), custom
        );
        assertTrue(rep.balanced());
        assertEquals("arc-forge", rep.rootTree().blockName());
        assertTrue(rep.recipeSelectionReasons().containsKey("alloy-x"));
    }
}
