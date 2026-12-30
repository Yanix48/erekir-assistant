package erekirassistant.defense;

import erekirassistant.logistics.NeuralRouteAdvisor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeuralDefenseAdvisorTest {

    @Test
    void returnsZeroWhenAiDisabledSoDeterministicDefenseRunsUnchanged() {
        boolean prev = NeuralRouteAdvisor.isEnabled();
        try {
            NeuralRouteAdvisor.setEnabled(false);
            assertEquals(0.0, NeuralDefenseAdvisor.scorePosition(0.9, 0.7, 0.8, 0.8, 0.7, 0.0, 0.9), 1e-9);
            assertEquals(0.0, NeuralDefenseAdvisor.scoreTurretOption(0.8, 0.9, 0.9, 0.9, 0.8, 0.7, 0.7), 1e-9);
        } finally {
            NeuralRouteAdvisor.setEnabled(prev);
        }
    }

    @Test
    void prefersNarrowSafeChokepointAndReadyTurretWhenEnabled() {
        boolean prev = NeuralRouteAdvisor.isEnabled();
        try {
            NeuralRouteAdvisor.setEnabled(true);
            NeuralDefenseAdvisor.resetWeights();

            double goodChoke = NeuralDefenseAdvisor.scorePosition(0.95, 0.75, 0.80, 0.75, 0.80, 0.0, 0.95);
            double exposedOpen = NeuralDefenseAdvisor.scorePosition(0.10, 0.20, 0.20, 0.30, 0.20, 1.0, 0.10);
            assertTrue(goodChoke > exposedOpen + 0.25,
                "Expected good chokepoint (" + goodChoke + ") > exposed open (" + exposedOpen + ")");

            double readyTurret = NeuralDefenseAdvisor.scoreTurretOption(0.75, 0.95, 0.90, 0.90, 0.75, 0.85, 0.80);
            double unreadyTurret = NeuralDefenseAdvisor.scoreTurretOption(0.75, 0.15, 0.40, 0.20, 0.10, 0.30, 0.20);
            assertTrue(readyTurret > unreadyTurret + 0.25,
                "Expected ready turret (" + readyTurret + ") > unready turret (" + unreadyTurret + ")");
        } finally {
            NeuralRouteAdvisor.setEnabled(prev);
        }
    }
}
