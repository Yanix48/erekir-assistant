package erekirassistant.production;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductionBalancerTest {

    @Test
    void doesNotAddRedundantFactoriesWhenExistingCapacitySuffices() {
        ProductionBalancer.BalanceReport report = ProductionBalancer.analyze(
            "silicon", 4.0, 1, Map.of("graphite", 5.0, "sand", 10.0)
        );
        assertEquals(1, report.existingFactories());
        assertEquals(0, report.additionalFactoriesNeeded());
        assertTrue(report.totalOutputPerSec() >= 4.79);
    }

    @Test
    void computesAdditionalFactoriesAndAccumulationTime() {
        ProductionBalancer.BalanceReport report = ProductionBalancer.analyze(
            "carbide", 2.5, 0, Map.of("tungsten", 15.0, "graphite", 20.0)
        );
        assertEquals(2, report.additionalFactoriesNeeded());
        assertEquals(80.0, report.totalHeatRequired(), 0.01);
        double sec = report.estimatedSecondsToAccumulate(315, 0);
        assertTrue(sec > 80.0 && sec < 95.0, "Expected ~88.6s, got " + sec);
    }

    @Test
    void resolvesRecursiveUpstreamChainsForSurgeAndPhase() {
        ProductionBalancer.BalanceReport surge = ProductionBalancer.analyze(
            "surge-alloy", 0.3, 0, Map.of()
        );
        assertEquals(List.of("surge-crucible", "silicon-arc-furnace"), surge.recursiveChain());

        ProductionBalancer.BalanceReport phase = ProductionBalancer.analyze(
            "phase-fabric", 0.4, 0, Map.of()
        );
        assertEquals(List.of("phase-synthesizer", "electrolyzer"), phase.recursiveChain());
    }

    @Test
    void allErekirRecipesAreSupported() {
        for (String product : List.of(
            "silicon", "oxide", "carbide", "phase-fabric",
            "surge-alloy", "ozone", "hydrogen", "cyanogen"
        )) {
            ProductionBalancer.RecipeNode node = ProductionBalancer.recipeFor(product);
            assertNotNull(node, "Missing Erekir recipe for " + product);
            assertTrue(node.outputPerSec() > 0.0);
        }
        ProductionBalancer.BalanceReport missing = ProductionBalancer.analyze("copper", 1.0, 0, Map.of());
        assertTrue(missing.warnings().stream().anyMatch(w -> w.contains("недоступен")));
    }

    @Test
    void detectsLiquidDeficitAndCyclicRecipes() {
        ProductionBalancer.BalanceReport liqDeficit = ProductionBalancer.analyze(
            "surge-alloy", 0.3, 0, Map.of("silicon", 5.0, "slag", 10.0)
        );
        assertTrue(liqDeficit.warnings().stream().anyMatch(w -> w.contains("Дефицит жидкости «slag»")));

        Map<String, ProductionBalancer.RecipeNode> cyclic = Map.of(
            "a", new ProductionBalancer.RecipeNode("a", "b-a", 1.0, 1.0, Map.of("b", 1.0), Map.of(), 0, 0),
            "b", new ProductionBalancer.RecipeNode("b", "b-b", 1.0, 1.0, Map.of("a", 1.0), Map.of(), 0, 0)
        );
        assertTrue(ProductionBalancer.hasCycle("a", cyclic));
    }

    @Test
    void flagsInputDeficitAndDuctOverload() {
        ProductionBalancer.BalanceReport report = ProductionBalancer.analyze(
            "silicon", 16.0, 0, Map.of("graphite", 10.0, "sand", 6.0)
        );
        assertEquals(4, report.additionalFactoriesNeeded());
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("Дефицит «sand»")));
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("15/с")));
    }
}
