package erekirassistant.logistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeuralRouteAdvisorTest {

    @Test
    void returnsZeroWhenDisabledWithoutChangingAStar() {
        boolean prev = NeuralRouteAdvisor.isEnabled();
        try {
            NeuralRouteAdvisor.setEnabled(false);
            double cost = NeuralRouteAdvisor.scoreStep(0.8, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0);
            assertEquals(0.0, cost, 1e-9);
        } finally {
            NeuralRouteAdvisor.setEnabled(prev);
        }
    }

    @Test
    void penalizesDangerousCrowdedTilesMoreThanSafeOpenTiles() {
        boolean prev = NeuralRouteAdvisor.isEnabled();
        try {
            NeuralRouteAdvisor.setEnabled(true);
            double safeCost = NeuralRouteAdvisor.scoreStep(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
            double riskyCost = NeuralRouteAdvisor.scoreStep(0.0, 1.0, 0.8, 0.8, 1.0, 1.0, 0.0);
            assertTrue(riskyCost > safeCost + 2.0,
                "Expected risky crowded tile (" + riskyCost + ") > safe tile (" + safeCost + ")");
        } finally {
            NeuralRouteAdvisor.setEnabled(prev);
        }
    }
}
