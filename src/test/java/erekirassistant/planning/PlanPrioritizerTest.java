package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlanPrioritizerTest {

    @Test
    void preservesPlannerOrderUntilExplicitDependenciesExist() {
        PlanStep wall = new PlanStep(1, 1, "beryllium-wall", 0, "wall");
        PlanStep turret = new PlanStep(2, 2, "breach", 0, "turret");
        PlanStep duct1 = new PlanStep(3, 3, "duct", 0, "duct1");
        PlanStep drill = new PlanStep(5, 5, "plasma-bore", 0, "drill");
        PlanStep power = new PlanStep(6, 6, "beam-node", 0, "power");

        List<PlanStep> ordered = PlanPrioritizer.sort(List.of(wall, turret, duct1, drill, power));

        assertEquals(List.of(wall, turret, duct1, drill, power), ordered);
    }

    @Test
    void returnsAnIndependentList() {
        PlanStep first = new PlanStep(1, 1, "duct", 0, "first");
        List<PlanStep> source = new java.util.ArrayList<>(List.of(first));

        List<PlanStep> ordered = PlanPrioritizer.sort(source);
        source.clear();

        assertEquals(List.of(first), ordered);
    }
}
