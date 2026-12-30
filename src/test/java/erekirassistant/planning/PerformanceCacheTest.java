package erekirassistant.planning;

import erekirassistant.army.ThreatMap.TurretThreat;
import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.NodeState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PerformanceCacheTest {

    @Test
    void turretScanCacheAvoidsRepeatedFullScansWithinTtl() {
        PerformanceCache.invalidateAll();
        AtomicInteger calls = new AtomicInteger();

        List<TurretThreat> first = PerformanceCache.getOrScanTurrets(null, () -> {
            calls.incrementAndGet();
            return List.of(new TurretThreat(100f, 100f, 160f, "breach"));
        });
        List<TurretThreat> second = PerformanceCache.getOrScanTurrets(null, () -> {
            calls.incrementAndGet();
            return List.of(new TurretThreat(200f, 200f, 160f, "diffuse"));
        });

        assertEquals(1, calls.get());
        assertEquals(first, second);

        long prevGen = PerformanceCache.worldGeneration();
        PerformanceCache.invalidateAll();
        assertNotEquals(prevGen, PerformanceCache.worldGeneration());

        List<TurretThreat> third = PerformanceCache.getOrScanTurrets(null, () -> {
            calls.incrementAndGet();
            return List.of(new TurretThreat(200f, 200f, 160f, "diffuse"));
        });
        assertEquals(2, calls.get());
        assertEquals("diffuse", third.get(0).blockName());
    }

    @Test
    void stepChangesRotationAndConfigInvalidateStepsHashAndGraph() {
        PlanStep base = new PlanStep(10, 10, "duct", 0, "Шаг", null);
        PlanStep rotated = new PlanStep(10, 10, "duct", 1, "Шаг", null);
        PlanStep configured = new PlanStep(10, 10, "duct", 0, "Шаг", "beryllium");
        PlanStep extra = new PlanStep(11, 10, "duct", 0, "Шаг 2", null);

        int hBase = PerformanceCache.computeStepsHash(List.of(base));
        assertNotEquals(hBase, PerformanceCache.computeStepsHash(List.of(rotated)));
        assertNotEquals(hBase, PerformanceCache.computeStepsHash(List.of(configured)));
        assertNotEquals(hBase, PerformanceCache.computeStepsHash(List.of(base, extra)));

        long genBefore = PerformanceCache.infraGeneration();
        PerformanceCache.invalidateInfrastructure();
        assertNotEquals(genBefore, PerformanceCache.infraGeneration());
    }

    @Test
    void assistantPlanValidationCacheResetsOnExplicitInvalidate() {
        AssistantPlan plan = new AssistantPlan(
            "Тест кэша", List.of(), List.of(), PlanStatus.BLOCKED
        );
        List<String> first = plan.validationErrors();
        List<String> second = plan.validationErrors();
        assertEquals(first, second);

        plan.invalidateValidationCache();
        List<String> third = plan.validationErrors();
        assertEquals(first, third);
    }

    @Test
    void largeGraphBuildPerformanceBenchmarkStaysFast() {
        List<InfraNode> nodes = new ArrayList<>(1600);
        for (int i = 0; i < 1600; i++) {
            nodes.add(new InfraNode(
                "n" + i, "duct", i % 200, (i / 200) * 2, 1, 0,
                NodeState.PLANNED, i, InfraNode.Role.ITEM_DUCT,
                true, true, false, false, false, false, 0, false, false
            ));
        }
        long t0 = System.nanoTime();
        InfrastructureGraph g = InfrastructureGraph.build(nodes);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        assertEquals(1600, g.nodes().size());
        assertTrue(elapsedMs < 2000L, "Large graph build took too long: " + elapsedMs + " ms");
    }

    @Test
    void graphCacheFreshnessBecomesFalseAfterInvalidation() {
        PerformanceCache.invalidateAll();
        assertFalse(PerformanceCache.isGraphCacheFresh(null, List.of()));
        PerformanceCache.getOrBuildGraph(null, List.of());
        assertTrue(PerformanceCache.isGraphCacheFresh(null, List.of()));
        PerformanceCache.invalidateInfrastructure();
        assertFalse(PerformanceCache.isGraphCacheFresh(null, List.of()));
    }
}
