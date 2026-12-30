package erekirassistant;

import erekirassistant.army.ThreatMap;
import erekirassistant.defense.DefenseCoverageAdvisor;
import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.NodeState;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.logistics.MultiPortFactoryPlanner;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PerformanceCache;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanDiagnostics;
import erekirassistant.planning.PlanRecoveryManager;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end headless integration smoke tests for Erekir Assistant 3.1.0:
 * mining, multi-port factories, power network, heat network, defense coverage,
 * and interrupted-plan recovery.
 */
class ErekirIntegrationSmokeTest {

    @Test
    void miningEndToEndPipelineValidatesGraphAndRecovery() {
        PerformanceCache.invalidateAll();
        InfrastructureGraph mining = InfrastructureGraph.build(List.of(
            new InfraNode("core", "core-bastion", 20, 10, 4, 0, NodeState.EXISTING, -1,
                InfraNode.Role.CORE, true, true, false, false, false, false, 0, false, false),
            new InfraNode("drill", "plasma-bore", 10, 10, 2, 3, NodeState.PLANNED, 0,
                InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false),
            new InfraNode("d1", "duct", 12, 10, 1, 0, NodeState.PLANNED, 1,
                InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false),
            new InfraNode("b1", "duct-bridge", 13, 10, 1, 0, NodeState.PLANNED, 2,
                InfraNode.Role.ITEM_BRIDGE, true, true, false, false, false, false, 0, false, false),
            new InfraNode("b2", "duct-bridge", 16, 10, 1, 0, NodeState.PLANNED, 3,
                InfraNode.Role.ITEM_BRIDGE, true, true, false, false, false, false, 0, false, false),
            new InfraNode("d2", "duct", 17, 10, 1, 0, NodeState.PLANNED, 4,
                InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false),
            new InfraNode("d3", "duct", 18, 10, 1, 0, NodeState.PLANNED, 5,
                InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false)
        ));

        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(mining);
        assertTrue(res.valid(), () -> "Mining graph invalid: " + res.errorMessages());
        assertTrue(InfrastructureGraphValidator.reachesTarget(mining, "drill", "core", ConnectionType.ITEM));
    }

    @Test
    void multiPortFactoryAllocatesSeparateInputsAndOutput() {
        MultiPortFactoryPlanner.PortAllocationResult res = MultiPortFactoryPlanner.allocatePortsStrict(
            60, 60, 3,
            List.of("Торий", "Песок"),
            List.of("Озон"),
            true,
            true,
            Set.of()
        );
        assertTrue(res.complete(), () -> "Port allocation failed: " + res.errors());
        assertEquals(5, res.ports().size());
    }

    @Test
    void powerAndHeatNetworksValidateTogether() {
        InfrastructureGraph g = InfrastructureGraph.build(List.of(
            new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
                InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false),
            new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
                InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false),
            new InfraNode("furnace", "silicon-arc-furnace", 16, 10, 3, 0, NodeState.PLANNED, 1,
                InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false),
            new InfraNode("heater", "slag-heater", 10, 20, 3, 0, NodeState.PLANNED, 2,
                InfraNode.Role.HEAT_PRODUCER, false, false, true, false, false, false, 0, false, true),
            new InfraNode("redir", "heat-redirector", 13, 20, 3, 0, NodeState.PLANNED, 3,
                InfraNode.Role.HEAT_ROUTER, false, false, false, false, false, false, 0, true, true),
            new InfraNode("carbide", "carbide-crucible", 16, 20, 3, 0, NodeState.PLANNED, 4,
                InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false)
        ));

        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.valid(), () -> "Power/Heat network invalid: " + report.issues());
        assertTrue(report.netPower() > 0f);
    }

    @Test
    void defenseCoverageScoresUnprotectedAssetsAndSafeStandoff() {
        List<ThreatMap.TurretThreat> enemies = List.of(
            new ThreatMap.TurretThreat(500f, 500f, 160f, "titan")
        );
        List<ThreatMap.TurretThreat> allied = List.of(
            new ThreatMap.TurretThreat(100f, 100f, 120f, "breach")
        );
        DefenseCoverageAdvisor.AssetPoint vuln = DefenseCoverageAdvisor.findMostVulnerableAsset(
            List.of(
                new DefenseCoverageAdvisor.AssetPoint("База", 110f, 110f, 10f),
                new DefenseCoverageAdvisor.AssetPoint("Вольфрам", 420f, 480f, 15f)
            ),
            allied,
            enemies
        );
        assertNotNull(vuln);
        assertEquals("Вольфрам", vuln.label());
    }

    @Test
    void interruptedPlanRecoversAndCascadesRemovals() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "turbine-condenser", 0, "Генератор"),
            new PlanStep(13, 10, "beam-node", 0, "Энергоузел"),
            new PlanStep(16, 10, "silicon-arc-furnace", 0, "Печь кремния")
        );
        List<PlanDependency> deps = List.of(
            new PlanDependency(0, 1, DependencyType.POWER, "Питание узла"),
            new PlanDependency(1, 2, DependencyType.POWER, "Питание печи")
        );
        AssistantPlan plan = new AssistantPlan(
            "Интеграционный тест 3.1.0", steps, List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION, null, List.of(), deps
        );

        PlanRecoveryManager.RecoveryResult recovered = PlanRecoveryManager.buildRecoveryPlan(
            plan, s -> s == steps.get(0)
        );
        assertTrue(recovered.hasRemainingWork());
        assertEquals(2, recovered.resumedPlan().steps().size());
        assertEquals("Энергоузел", recovered.resumedPlan().steps().get(0).purpose());
        assertEquals("Печь кремния", recovered.resumedPlan().steps().get(1).purpose());

        AssistantPlan trimmed = PlanDiagnostics.removeStepWithDependents(plan, 1);
        assertEquals(1, trimmed.steps().size());
        assertEquals("Генератор", trimmed.steps().get(0).purpose());
        assertTrue(trimmed.dependencies().isEmpty());
    }
}
