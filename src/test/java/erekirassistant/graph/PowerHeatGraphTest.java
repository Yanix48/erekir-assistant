package erekirassistant.graph;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PowerHeatGraphTest {

    @Test
    void connectedPowerGridPassesValidation() {
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);
        InfraNode furnace = new InfraNode("furn", "silicon-arc-furnace", 16, 10, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, furnace));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.valid(), () -> "Expected valid power grid, got: " + report.issues());
        assertTrue(report.netPower() > 0f);
        assertEquals(1400f, report.existingPowerProduced(), 0.01f);
        assertEquals(0f, report.plannedPowerProduced(), 0.01f);
    }

    @Test
    void multipleGeneratorsSumExistingAndPlannedSeparately() {
        InfraNode gen1 = new InfraNode("gen1", "turbine-condenser", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode gen2 = new InfraNode("gen2", "chemical-combustion-chamber", 16, 10, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen1, gen2, node));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.valid());
        assertEquals(180f, report.existingPowerProduced(), 0.01f);
        assertEquals(550f, report.plannedPowerProduced(), 0.01f);
        assertEquals(730f, report.totalPowerProduced(), 0.01f);
    }

    @Test
    void unknownGeneratorDoesNotUseFakeDefaultAndFailsValidation() {
        InfraNode unknownGen = new InfraNode("ugen", "custom-mod-gen", 10, 10, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);
        InfraNode furnace = new InfraNode("furn", "silicon-arc-furnace", 16, 10, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(unknownGen, node, furnace));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertFalse(report.valid());
        assertEquals(0f, report.totalPowerProduced(), 0.01f);
        assertTrue(report.unknownPowerBlocks().contains("custom-mod-gen"));
    }

    @Test
    void blockedBeamNodeCannotReachConsumerBehindObstacle() {
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        // Non-power wall/duct at (15, 10) blocks the beam between node (13, 10) and furnace (18, 10)
        InfraNode blocker = new InfraNode("wall", "insulated-wall", 15, 10, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.GENERIC, false, false, false, false, false, false, 0, false, false);
        InfraNode furnace = new InfraNode("furn", "silicon-arc-furnace", 18, 10, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, blocker, furnace));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertFalse(report.valid());
        assertTrue(report.issues().stream().anyMatch(i -> i.isError() && i.type() == ConnectionType.POWER));
    }

    @Test
    void isolatedBeamNodeWithoutGeneratorIsFlaggedAsError() {
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);
        InfraNode furnace = new InfraNode("furn", "silicon-arc-furnace", 16, 10, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, true, true, false, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(node, furnace));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertFalse(report.valid());
        assertTrue(report.issues().stream().anyMatch(i -> i.isError() && i.type() == ConnectionType.POWER));
    }

    @Test
    void heatRedirectorChainDeliversSufficientHeat() {
        InfraNode gen = new InfraNode("gen", "turbine-condenser", 5, 5, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, false, false, false, true, 0, false, false);
        InfraNode pNode = new InfraNode("pn", "beam-node", 8, 5, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 5, false, false);
        InfraNode pNode2 = new InfraNode("pn2", "beam-node", 8, 20, 1, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 20, false, false);

        InfraNode heater = new InfraNode("h1", "slag-heater", 12, 20, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, true, false, false, false, 0, false, true);
        InfraNode redir = new InfraNode("r1", "heat-redirector", 15, 20, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.HEAT_ROUTER, false, false, false, false, false, false, 0, true, true);
        InfraNode phase = new InfraNode("p1", "phase-synthesizer", 18, 20, 3, 0, NodeState.PLANNED, 2,
            InfraNode.Role.FACTORY, true, true, true, false, false, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, pNode, pNode2, heater, redir, phase));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.valid(), () -> "Expected valid heat chain, got: " + report.issues());
        assertTrue(report.issues().stream().noneMatch(i -> i.isError() && i.type() == ConnectionType.HEAT));
    }

    @Test
    void insufficientHeatWarnsWhenElectricHeaterFeedsCarbideCrucible() {
        InfraNode heater = new InfraNode("h1", "electric-heater", 10, 20, 2, 0, NodeState.PLANNED, 0,
            InfraNode.Role.HEAT_PRODUCER, false, false, false, false, false, false, 0, false, true);
        InfraNode carbide = new InfraNode("c1", "carbide-crucible", 13, 20, 3, 0, NodeState.PLANNED, 1,
            InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(heater, carbide));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(report.issues().stream().anyMatch(i ->
            i.type() == ConnectionType.HEAT && i.message().contains("3 тепла из требуемых 40")));
    }

    @Test
    void isolatedHeatConsumerIsFlaggedAsError() {
        InfraNode carbide = new InfraNode("c1", "carbide-crucible", 13, 20, 3, 0, NodeState.PLANNED, 0,
            InfraNode.Role.FACTORY, true, true, false, false, false, false, 0, true, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(carbide));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertFalse(report.valid());
        assertTrue(report.issues().stream().anyMatch(i ->
            i.isError() && i.type() == ConnectionType.HEAT && i.message().contains("не подключён к нагревателю")));
    }

    @Test
    void beamNodePassesOverDuctAndConduit() {
        InfraNode gen = new InfraNode("gen", "pyrolysis-generator", 10, 10, 3, 0, NodeState.EXISTING, -1,
            InfraNode.Role.POWER_GENERATOR, false, false, true, false, false, true, 0, false, false);
        InfraNode node = new InfraNode("node", "beam-node", 13, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.POWER_NODE, false, false, false, false, false, false, 10, false, false);
        InfraNode duct = new InfraNode("d1", "duct", 15, 10, 1, 0, NodeState.PLANNED, 1,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);
        InfraNode conduit = new InfraNode("c1", "reinforced-conduit", 16, 10, 1, 0, NodeState.PLANNED, 2,
            InfraNode.Role.LIQUID_CONDUIT, false, false, true, true, false, false, 0, false, false);
        InfraNode drill = new InfraNode("drill", "impact-drill", 19, 10, 4, 0, NodeState.PLANNED, 3,
            InfraNode.Role.DRILL, false, true, true, false, true, false, 0, false, false);

        InfrastructureGraph g = InfrastructureGraph.build(List.of(gen, node, duct, conduit, drill));
        PowerHeatValidator.PowerHeatReport report = PowerHeatValidator.validateAll(g);
        assertTrue(
            report.issues().stream().noneMatch(i -> i.isError() && i.type() == ConnectionType.POWER),
            () -> "BeamNode should pass over ducts/conduits, got: " + report.issues()
        );
    }
}
