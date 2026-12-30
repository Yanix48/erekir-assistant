package erekirassistant.defense;

import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DefensePlanDependencyTest {

    @Test
    void infrastructureStepsBecomePrerequisitesOfTheirTurret() {
        List<PlanDependency> edges = new ArrayList<>();
        DefensePlanFactory.addDefensePrerequisites(edges, 4, 7, 2,
            DependencyType.POWER, "power before turret");

        assertEquals(List.of(
            new PlanDependency(4, 2, DependencyType.POWER, "power before turret"),
            new PlanDependency(5, 2, DependencyType.POWER, "power before turret"),
            new PlanDependency(6, 2, DependencyType.POWER, "power before turret")
        ), edges);
    }

    @Test
    void helperDoesNotCreateSelfDependency() {
        List<PlanDependency> edges = new ArrayList<>();
        DefensePlanFactory.addDefensePrerequisites(edges, 2, 4, 2,
            DependencyType.RESOURCE, "ammo before turret");
        assertEquals(List.of(new PlanDependency(3, 2, DependencyType.RESOURCE, "ammo before turret")), edges);
    }
}
