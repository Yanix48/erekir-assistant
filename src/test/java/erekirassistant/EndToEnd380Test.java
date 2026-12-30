package erekirassistant;

import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphValidator;
import erekirassistant.graph.NodeState;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import erekirassistant.logistics.MultiPortFactoryPlanner;
import erekirassistant.logistics.PowerHeatAutoFixer;
import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import erekirassistant.planning.PlanRecoveryManager;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import erekirassistant.production.ProductionBalancer;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EndToEnd380Test {

    @Test
    void allCoreErekirRecipesResolveWithValidBalanceAndDependencies() {
        List<String> products = List.of(
            "silicon", "oxide", "carbide", "phase-fabric",
            "surge-alloy", "cyanogen", "ozone", "hydrogen", "nitrogen"
        );
        Map<String, Double> abundantRaw = Map.of(
            "graphite", 20.0,
            "sand", 40.0,
            "beryllium", 20.0,
            "tungsten", 20.0,
            "thorium", 20.0,
            "water", 200.0,
            "slag", 300.0,
            "arkycite", 300.0
        );
        for (String product : products) {
            ProductionBalancer.RecursiveBalanceReport rep = ProductionBalancer.analyzeRecursive(
                product, 1.0, Map.of(), abundantRaw, null
            );
            assertNotNull(rep.rootTree(), "Missing recipe tree for " + product);
            assertFalse(rep.hasCycle(), "Unexpected cycle for " + product);
            assertTrue(rep.resourceDeficitsPerSec().isEmpty(), "Unexpected deficit for " + product + ": " + rep.resourceDeficitsPerSec());
            assertTrue(rep.unconfirmedResources().isEmpty(), "Unexpected unconfirmed resources for " + product + ": " + rep.unconfirmedResources());
        }
    }

    @Test
    void endToEndProductionChainConnectsPortsValidatesPowerHeatLogisticsAndRecovers() {
        // 1. Multi-port factory connection
        Set<Long> occupied = new HashSet<>();
        MultiPortFactoryPlanner.ConnectionResult conn = MultiPortFactoryPlanner.connectBuildingWithRoutes(
            40, 40, 3, "Phase Synthesizer",
            List.of("Торий", "Песок"), List.of("Озон"), true, true,
            occupied,
            (slot, label, scoped, acc) -> List.of(new PlanStep(slot.x(), slot.y(), "duct", slot.inwardDir(), label)),
            (slot, label, scoped, acc) -> List.of(new PlanStep(slot.x(), slot.y(), "reinforced-conduit", slot.inwardDir(), label)),
            (slot, scoped, acc) -> List.of(new PlanStep(slot.x(), slot.y(), "phase-heater", slot.inwardDir(), "Тепло")),
            (slot, label, scoped, acc) -> List.of(new PlanStep(slot.x(), slot.y(), "duct", slot.dir(), label))
        );
        assertTrue(conn.connected(), "Multi-port connection failed: " + conn.errors());

        // 2. Power + Heat + Logistics infrastructure validation
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode bn1 = new InfraNode("bn1", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode bn2 = new InfraNode("bn2", "beam-node", 13, 18, 1, 0, NodeState.PLANNED, 1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode drill = new InfraNode("dr", "plasma-bore", 16, 18, 2, 0, NodeState.PLANNED, 2,
            InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false);
        InfraNode d1 = new InfraNode("d1", "duct", 18, 18, 1, 0, NodeState.PLANNED, 3,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);
        InfraNode d2 = new InfraNode("d2", "duct", 19, 18, 1, 0, NodeState.PLANNED, 4,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);
        InfraNode core = new InfraNode("core", "core-bastion", 21, 18, 4, 0, NodeState.EXISTING, -1,
            InfraNode.Role.CORE, true, true, false, false, false, false, 0, false, false);

        InfrastructureGraph graph = InfrastructureGraph.build(List.of(gen, bn1, bn2, drill, d1, d2, core));
        InfrastructureGraphValidator.ValidationResult infraRes = InfrastructureGraphValidator.validate(graph);
        assertEquals(ValidationStatus.VALID, infraRes.status(), () -> "Infra errors: " + infraRes.errorMessages());
        PowerHeatValidator.PowerHeatReport phRes = PowerHeatValidator.validateAll(graph);
        assertEquals(ValidationStatus.VALID, phRes.status(), () -> "Power/Heat issues: " + phRes.issues());

        // 3. Recovery & transactional autofix idempotency
        AssistantPlan plan = new AssistantPlan(
            "E2E 3.8.0",
            conn.steps(),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            List.of(new PlanDependency(0, 1, DependencyType.HEAT, "Heat -> Input"))
        );
        PlanRecoveryManager.RecoveryResult rec = PlanRecoveryManager.buildRecoveryPlan(
            plan, step -> step == conn.steps().get(0)
        );
        assertTrue(rec.hasRemainingWork());
        assertEquals(1, rec.confirmedPrerequisitesCount());

        PowerHeatAutoFixer.FixResult fix = PowerHeatAutoFixer.fixAndRevalidate(List.of(
            new PlanStep(18, 18, "duct", 0, "Конвейер")
        ), null, new HashSet<>());
        assertTrue(fix.success());
    }
}
