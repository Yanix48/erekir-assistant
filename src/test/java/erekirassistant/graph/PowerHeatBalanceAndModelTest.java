package erekirassistant.graph;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PowerHeatBalanceAndModelTest {

    @Test
    void perNetworkBalanceTracksExistingAndPlannedSeparately() {
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode existingDrill = new InfraNode("ed", "plasma-bore", 16, 10, 2, 0, NodeState.EXISTING, -1,
            InfraNode.Role.DRILL, false, true, false, false, true, false, 0, false, false);
        InfraNode plannedFurnace = new InfraNode("pf", "silicon-arc-furnace", 10, 15, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);
        InfraNode node2 = new InfraNode("node2", "beam-node", 13, 15, 1, 0, NodeState.PLANNED, 1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, existingDrill, plannedFurnace, node2));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);

        assertEquals(180f, report.existingPowerProduced(), 0.01f);
        assertEquals(9f, report.existingPowerConsumed(), 0.01f);
        assertEquals(300f, report.plannedPowerConsumed(), 0.01f);
        assertFalse(report.networks().isEmpty());
        PowerHeatValidator.PowerNetworkBalance net = report.networks().get(0);
        assertTrue(net.connectedToGenerator());
        assertFalse(net.sufficient(), "180/s produced < 309/s consumed must report insufficient power");
    }

    @Test
    void unknownConsumerMarksPowerNotCheckedInsteadOfValid() {
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode unknown = new InfraNode("unk", "mystery-consumer", 16, 10, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, unknown));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);

        assertEquals(ValidationStatus.NOT_CHECKED, report.status());
        assertFalse(report.valid());
        assertTrue(report.unknownPowerBlocks().contains("mystery-consumer"));
    }

    @Test
    void beamLinkGeometryDetectsObstaclesAndOutOfRange() {
        assertTrue(PowerHeatValidator.isBeamLinkClear(10, 10, 1, 18, 10, 3, 10, Set.of()));
        assertFalse(PowerHeatValidator.isBeamLinkClear(10, 10, 1, 18, 10, 3, 10, Set.of(InfraNode.pack(14, 10))));
        assertFalse(PowerHeatValidator.isBeamLinkClear(10, 10, 1, 30, 10, 3, 10, Set.of()));
        assertFalse(PowerHeatValidator.isBeamLinkClear(10, 10, 1, 15, 15, 3, 10, Set.of()));
    }

    @Test
    void overloadedHeatNetworkSplitsSingleSourceWithoutDoubleCounting() {
        // One phase-heater (15 heat) feeding a heat-router (rot=0) that splits to 2 carbide-crucibles (40 heat each)
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 5, 5, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode heater = new InfraNode("h1", "phase-heater", 10, 20, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, false, false, false, false, 0, false, true);
        InfraNode router = new InfraNode("hr", "heat-router", 13, 20, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.HEAT_ROUTER, false, false, false, false, false, false, 0, true, true);
        InfraNode c1 = new InfraNode("c1", "carbide-crucible", 16, 20, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false);
        InfraNode c2 = new InfraNode("c2", "carbide-crucible", 13, 23, 3, 0, NodeState.PLANNED, 3,
            InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, heater, router, c1, c2));
        Map<String, Float> delivered = PowerHeatValidator.computeDistributedHeat(g);
        float sumDelivered = delivered.getOrDefault("c1", 0f) + delivered.getOrDefault("c2", 0f);
        assertEquals(15f, sumDelivered, 0.05f, "Single 15-heat source must not be double-counted across 2 consumers");
        assertTrue(delivered.getOrDefault("c1", 0f) < 40f);
        assertTrue(delivered.getOrDefault("c2", 0f) < 40f);

        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.issues().stream().anyMatch(i ->
            i.type() == ConnectionType.HEAT && i.severity() == InfraIssue.Severity.WARNING));
    }

    @Test
    void insufficientPowerMarksNetworkInvalidAndNotValid() {
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode furnace = new InfraNode("pf", "silicon-arc-furnace", 16, 10, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, furnace));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);

        assertEquals(ValidationStatus.INVALID, report.status(), "Power deficit must make report INVALID");
        assertFalse(report.valid(), "Power deficit must never pass as valid");
        assertEquals(ValidationStatus.INVALID, report.networks().get(0).status());
        assertTrue(report.issues().stream().anyMatch(i ->
            i.isError() && i.type() == ConnectionType.POWER && i.message().contains("недостаточная мощность")));
    }

    @Test
    void unequalHeatConsumersReceiveDemandCappedHeatWithoutWaste() {
        // Neoplasia reactor outputs 60 heat -> heat-router -> cyanogen-synthesizer (needs 20) + carbide-crucible (needs 40)
        // Equal split would give 30 & 30 (wasting 10 on cyanogen and starving carbide); demand-capped split gives 20 & 40!
        InfraNode reactor = new InfraNode("nr", "neoplasia-reactor", 10, 20, 5, 0, NodeState.EXISTING, -1,
            InfraNode.Role.HEAT_PRODUCER, false, false, true, false, false, true, 0, false, true);
        InfraNode router = new InfraNode("hr", "heat-router", 14, 20, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_ROUTER, false, false, false, false, false, false, 0, true, true);
        InfraNode cyano = new InfraNode("cy", "cyanogen-synthesizer", 17, 20, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, true, true, true, false, false, false, 0, true, false);
        InfraNode carbide = new InfraNode("ca", "carbide-crucible", 14, 23, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(reactor, router, cyano, carbide));
        Map<String, Float> delivered = PowerHeatValidator.computeDistributedHeat(g);

        assertEquals(20f, delivered.getOrDefault("cy", 0f), 0.1f, "Low-demand branch must not hoard excess heat");
        assertEquals(40f, delivered.getOrDefault("ca", 0f), 0.1f, "High-demand branch must receive full remaining 40 heat");
    }

    @Test
    void beamNodeAndPayloadUnloaderAreNeverTreatedAsUnknownGenerators() {
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        // Simulate outputsPower=true flags on beam-node and payload-unloader
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, true, 10, false, false);
        InfraNode unloader = new InfraNode("pu", "payload-unloader", 16, 10, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.GENERIC, false, false, false, false, true, true, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, unloader));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);

        assertEquals(ValidationStatus.VALID, report.status(), "Issues: " + report.issues());
        assertTrue(report.valid());
        assertTrue(report.unknownPowerBlocks().isEmpty());
    }

    @Test
    void unknownHeatProducerMarksReportNotChecked() {
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 5, 5, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode unkHeat = new InfraNode("uh", "mystery-heater", 10, 20, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, false, false, false, false, 0, false, true);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, unkHeat));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);

        assertEquals(ValidationStatus.NOT_CHECKED, report.status());
        assertFalse(report.valid());
    }
}
