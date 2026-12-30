package erekirassistant.units;

import erekirassistant.planning.DependencyType;
import erekirassistant.planning.PlanDependency;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitProductionDependencyTest {

    @Test
    void payloadChainRequiresEarlierFactoryAndConveyorBeforeFinalStage() {
        List<PlanDependency> edges = UnitProductionPlanFactory.buildPayloadDependencies(
            List.of(0, 3, 5), List.of(1, 2, 4));

        assertTrue(edges.contains(new PlanDependency(0, 3, DependencyType.PAYLOAD,
            "Предыдущий уровень производства должен быть подготовлен раньше следующего")));
        assertTrue(edges.contains(new PlanDependency(3, 5, DependencyType.PAYLOAD,
            "Предыдущий уровень производства должен быть подготовлен раньше следующего")));
        assertTrue(edges.stream().anyMatch(e -> e.prerequisiteStep() == 0
            && e.dependentStep() == 1 && e.type() == DependencyType.PAYLOAD));
        assertTrue(edges.stream().anyMatch(e -> e.prerequisiteStep() == 4
            && e.dependentStep() == 5 && e.type() == DependencyType.PAYLOAD));
    }

    @Test
    void assemblerPayloadRequiresProducerThenConveyorThenAssembler() {
        List<PlanDependency> edges = new java.util.ArrayList<>();
        UnitProductionPlanFactory.addAssemblerPayloadDependencies(edges, 7, 9, 12);

        assertEquals(List.of(
            new PlanDependency(7, 9, DependencyType.PAYLOAD,
                "Производитель должен подготовить payload до его передачи в сборочный цех"),
            new PlanDependency(9, 12, DependencyType.PAYLOAD,
                "Payload-конвейер должен передать объект в сборочный цех")
        ), edges);
    }

    @Test
    void assemblerPayloadHelperRejectsInvalidOrSelfLinks() {
        List<PlanDependency> edges = new java.util.ArrayList<>();
        UnitProductionPlanFactory.addAssemblerPayloadDependencies(edges, 3, 3, 5);
        UnitProductionPlanFactory.addAssemblerPayloadDependencies(edges, -1, 4, 5);
        assertTrue(edges.isEmpty());
    }

    @Test
    void singleStagePlanDoesNotInventPayloadDependencies() {
        assertEquals(List.of(), UnitProductionPlanFactory.buildPayloadDependencies(List.of(0), List.of()));
    }
}
