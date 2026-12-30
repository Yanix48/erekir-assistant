package erekirassistant.production;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecipeSolverTest {

    @Test
    void plansSiliconOxideCarbideAndLateErekirChainsWhenMissing() {
        Map<String, Integer> emptyCore = Map.of(
            "silicon", 0, "oxide", 10, "carbide", 5,
            "phase-fabric", 0, "cyanogen", 0, "neoplasm", 0
        );
        assertEquals(List.of("silicon-arc-furnace"),
            RecipeSolver.planIntermediateChain("silicon", emptyCore));
        assertEquals(List.of("oxidation-chamber", "electrolyzer"),
            RecipeSolver.planIntermediateChain("oxide", emptyCore));
        assertEquals(List.of("carbide-crucible"),
            RecipeSolver.planIntermediateChain("carbide", emptyCore));
        assertEquals(List.of("phase-synthesizer", "electrolyzer"),
            RecipeSolver.planIntermediateChain("phase-fabric", emptyCore));
        assertEquals(List.of("cyanogen-synthesizer"),
            RecipeSolver.planIntermediateChain("cyanogen", emptyCore));
        assertEquals(List.of("neoplasia-reactor"),
            RecipeSolver.planIntermediateChain("neoplasm", emptyCore));
    }

    @Test
    void skipsChainWhenCoreHasEnoughStock() {
        Map<String, Integer> richCore = Map.of(
            "silicon", 120, "oxide", 40, "carbide", 80, "phase-fabric", 50
        );
        assertTrue(RecipeSolver.planIntermediateChain("silicon", richCore).isEmpty());
        assertTrue(RecipeSolver.planIntermediateChain("oxide", richCore).isEmpty());
        assertTrue(RecipeSolver.planIntermediateChain("carbide", richCore).isEmpty());
        assertTrue(RecipeSolver.planIntermediateChain("phase-fabric", richCore).isEmpty());
    }
}
