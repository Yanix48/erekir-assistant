package erekirassistant;

import erekirassistant.alerts.AlertMonitor;
import erekirassistant.army.ArmyCommander;
import erekirassistant.automation.AutomationCoordinator;
import erekirassistant.autopilot.AutopilotController;
import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.NodeState;
import erekirassistant.graph.PayloadNetworkGraph;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.planning.PlanExecutionOutcome;
import erekirassistant.planning.PlanExecutionReport;
import erekirassistant.planning.PlanExecutor;
import erekirassistant.planning.PlanPreviewRenderer;
import erekirassistant.planning.PlanStep;
import erekirassistant.production.ProductionBalancer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndToEnd340Test {

    @Test
    void automationCoordinatorEnforcesSingleActiveOwner() {
        PlanExecutor executor = new PlanExecutor(null);
        ArmyCommander army = new ArmyCommander();
        AutopilotController javaAuto = new AutopilotController(executor, army);
        AutomationCoordinator coordinator = new AutomationCoordinator(javaAuto, executor);

        assertEquals(AutomationCoordinator.Mode.NONE, coordinator.activeMode());
        coordinator.activate(AutomationCoordinator.Mode.JAVA_AUTOPILOT);
        assertEquals(AutomationCoordinator.Mode.JAVA_AUTOPILOT, coordinator.activeMode());
        assertTrue(javaAuto.isEnabled());

        coordinator.reset();
        assertEquals(AutomationCoordinator.Mode.NONE, coordinator.activeMode());
        assertFalse(javaAuto.isEnabled());
    }

    @Test
    void alertMonitorDetectsAllFourInfrastructureFailureModes() {
        List<String> alerts = AlertMonitor.evaluateHealthSnapshot(2, 1, 3, 5, 3);
        assertEquals(4, alerts.size());
        assertTrue(alerts.stream().anyMatch(a -> a.contains("Остановлено заводов")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("Дефицит тепла")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("Разрыв энергосети")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("Потеряно буров: 2")));
    }

    @Test
    void planPreviewRendererComputesValidAndOpposingBridgeLinks() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "duct-bridge", 0, "Мост 1"),
            new PlanStep(13, 10, "duct-bridge", 0, "Мост 2"),
            new PlanStep(20, 10, "reinforced-bridge-conduit", 0, "Труба-мост 1"),
            new PlanStep(23, 10, "reinforced-bridge-conduit", 2, "Встречный мост")
        );
        List<PlanPreviewRenderer.BridgeLink> links = PlanPreviewRenderer.computeBridgeLinks(steps);
        assertEquals(2, links.size());
        assertTrue(links.get(0).valid());
        assertFalse(links.get(0).isLiquid());
        assertFalse(links.get(1).valid());
        assertTrue(links.get(1).isLiquid());
    }

    @Test
    void endToEndProductionAndPayloadChainValidation() {
        // 1. Balance a real Erekir carbide production target
        ProductionBalancer.BalanceReport balance = ProductionBalancer.calculateBalance("carbide", 1.0, 0);
        assertTrue(balance.additionalFactoriesNeeded() >= 1);

        // 2. Validate item transport graph from factory -> duct -> core
        InfraNode factory = new InfraNode(
            "f0", "carbide-crucible", 10, 10, 3, 0,
            NodeState.PLANNED, 0, InfraNode.Role.FACTORY,
            true, true, false, false, false, false, 0, false, false
        );
        InfraNode duct = new InfraNode(
            "d1", "duct", 12, 10, 1, 0,
            NodeState.PLANNED, 1, InfraNode.Role.ITEM_DUCT,
            true, true, false, false, false, false, 0, false, false
        );
        InfraNode core = new InfraNode(
            "c0", "core-bastion", 14, 10, 3, 0,
            NodeState.EXISTING, -1, InfraNode.Role.CORE,
            true, false, false, false, false, false, 0, false, false
        );
        InfrastructureGraph infraGraph = InfrastructureGraph.build(List.of(factory, duct, core));
        assertTrue(InfrastructureGraphValidator.validate(infraGraph).valid());
        assertEquals(15.0, InfrastructureGraphValidator.bottleneckThroughput(infraGraph, "f0", "c0", ConnectionType.ITEM));

        // 3. Validate payload network from fabricator -> reinforced-payload-conveyor -> refabricator
        PayloadNetworkGraph payloadGraph = PayloadNetworkGraph.fromPlanSteps(List.of(
            new PlanStep(30, 30, "tank-fabricator", 0, "Фабрика"),
            new PlanStep(33, 30, "reinforced-payload-conveyor", 0, "Конвейер"),
            new PlanStep(36, 30, "tank-refabricator", 0, "Рефабрикатор")
        ));
        assertTrue(payloadGraph.reachesTarget("step-0", "step-2"));
        assertTrue(payloadGraph.validate().isEmpty());

        // 4. Verify PlanExecutionReport summary
        PlanExecutionReport report = new PlanExecutionReport(
            "Карбид и Т2", PlanExecutionOutcome.SUCCEEDED, 5, 5, 0, 0, 2, 2, 1, 1, List.of()
        );
        assertTrue(report.fullyHealthy());
        assertTrue(report.summaryText().contains("заводы: 2/2"));
        assertTrue(report.summaryText().contains("буры: 1/1"));
    }

    @Test
    void alertMonitorSkipsHealthySnapshots() {
        List<String> healthy = AlertMonitor.evaluateHealthSnapshot(0, 0, 0, 4, 4);
        assertTrue(healthy.isEmpty());
    }

    @Test
    void planPreviewRendererComputesVerticalBridgeLinks() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "duct-bridge", 1, "Мост вверх 1"),
            new PlanStep(10, 14, "duct-bridge", 1, "Мост вверх 2"),
            new PlanStep(20, 20, "reinforced-bridge-conduit", 3, "Труба вниз 1"),
            new PlanStep(20, 17, "reinforced-bridge-conduit", 1, "Встречная труба")
        );
        List<PlanPreviewRenderer.BridgeLink> links = PlanPreviewRenderer.computeBridgeLinks(steps);
        assertEquals(2, links.size());
        assertTrue(links.get(0).valid());
        assertEquals(10, links.get(0).toX());
        assertEquals(14, links.get(0).toY());
        assertFalse(links.get(1).valid());
        assertTrue(links.get(1).isLiquid());
    }

    @Test
    void payloadNetworkGraphClassifiesErekirReinforcedBlocks() {
        assertEquals(PayloadNetworkGraph.Kind.CONVEYOR,
            PayloadNetworkGraph.classifyKind("reinforced-payload-conveyor"));
        assertEquals(PayloadNetworkGraph.Kind.ROUTER,
            PayloadNetworkGraph.classifyKind("reinforced-payload-router"));
        assertEquals(PayloadNetworkGraph.Kind.REFABRICATOR,
            PayloadNetworkGraph.classifyKind("tank-refabricator"));
        assertNull(PayloadNetworkGraph.classifyKind("payload-conveyor"));
    }

    @Test
    void heatRouterReports24HeatForAtmosphericConcentrator() {
        assertEquals(24f, HeatRouter.requiredHeatByName("atmospheric-concentrator"));
    }

    @Test
    void payloadNetworkGraphDetectsOpposingLoaderAndMissingRefabricatorExit() {
        PayloadNetworkGraph g = PayloadNetworkGraph.fromPlanSteps(List.of(
            new PlanStep(10, 10, "tank-fabricator", 0, "Фабрика"),
            new PlanStep(13, 10, "payload-loader", 2, "Встречный загрузчик"),
            new PlanStep(20, 20, "tank-refabricator", 0, "Рефабрикатор без выхода")
        ));
        List<String> errs = g.validate();
        assertEquals(1, errs.size(), errs.toString());
    }

    @Test
    void infrastructureGraphValidatorRejectsDeadEndExistingConduitAsSource() {
        InfraNode existingConduit = new InfraNode(
            "e1", "reinforced-conduit", 10, 10, 1, 0,
            NodeState.EXISTING, -1, InfraNode.Role.LIQUID_CONDUIT,
            false, false, true, true, false, false, 0, false, false
        );
        InfraNode plannedConduit = new InfraNode(
            "p1", "reinforced-conduit", 11, 10, 1, 0,
            NodeState.PLANNED, 0, InfraNode.Role.LIQUID_CONDUIT,
            false, false, true, true, false, false, 0, false, false
        );
        InfraNode factory = new InfraNode(
            "f1", "carbide-crucible", 13, 10, 3, 0,
            NodeState.PLANNED, 1, InfraNode.Role.FACTORY,
            true, false, true, false, false, false, 0, false, false
        );
        InfrastructureGraph g = InfrastructureGraph.build(List.of(existingConduit, plannedConduit, factory));
        var res = InfrastructureGraphValidator.validate(g);
        assertTrue(
            res.issues().stream().anyMatch(i -> i.message().contains("без источника")),
            () -> "Expected missing liquid source issue, got: " + res.issues()
        );
    }
}
