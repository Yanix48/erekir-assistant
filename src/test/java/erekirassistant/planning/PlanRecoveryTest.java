package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PlanRecoveryTest {

    @Test
    void recoverySkipsAlreadyBuiltStepsAndRemapsDependencies() {
        PlanStep s0 = new PlanStep(10, 10, "plasma-bore", 3, "Бур");
        PlanStep s1 = new PlanStep(12, 10, "duct", 0, "Конвейер 1");
        PlanStep s2 = new PlanStep(13, 10, "duct", 0, "Конвейер 2");
        PlanStep s3 = new PlanStep(14, 10, "beam-node", 0, "Узел");

        List<PlanDependency> deps = List.of(
            new PlanDependency(0, 1, DependencyType.RESOURCE, "Бур -> Конвейер 1"),
            new PlanDependency(1, 2, DependencyType.RESOURCE, "Конвейер 1 -> Конвейер 2"),
            new PlanDependency(0, 3, DependencyType.POWER, "Бур -> Узел")
        );

        AssistantPlan original = new AssistantPlan(
            "Добыча бериллия",
            List.of(s0, s1, s2, s3),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            deps
        );

        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original, step -> step == s0 || step == s1
        );

        assertTrue(res.hasRemainingWork());
        assertEquals(2, res.alreadyBuiltCount());
        assertEquals(2, res.remainingCount());
        assertEquals(List.of(s2, s3), res.resumedPlan().steps());
        assertTrue(res.resumedPlan().dependencies().isEmpty());
    }

    @Test
    void recoveryPreservesDependenciesBetweenRemainingSteps() {
        PlanStep s0 = new PlanStep(10, 10, "plasma-bore", 3, "Бур");
        PlanStep s1 = new PlanStep(12, 10, "duct", 0, "Конвейер 1");
        PlanStep s2 = new PlanStep(13, 10, "duct", 0, "Конвейер 2");

        AssistantPlan original = new AssistantPlan(
            "Тест",
            List.of(s0, s1, s2),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            List.of(
                new PlanDependency(0, 1, DependencyType.RESOURCE, "0->1"),
                new PlanDependency(1, 2, DependencyType.RESOURCE, "1->2")
            )
        );

        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original, step -> step == s0
        );
        assertEquals(1, res.resumedPlan().dependencies().size());
        PlanDependency remapped = res.resumedPlan().dependencies().get(0);
        assertEquals(0, remapped.prerequisiteStep());
        assertEquals(1, remapped.dependentStep());
    }

    @Test
    void partialDestructionRebuildsDestroyedStepWhileKeepingIntactOnes() {
        PlanStep s0 = new PlanStep(10, 10, "turbine-condenser", 0, "Турбина");
        PlanStep s1 = new PlanStep(13, 10, "beam-node", 0, "Узел");
        PlanStep s2 = new PlanStep(16, 10, "silicon-arc-furnace", 0, "Печь");

        AssistantPlan original = new AssistantPlan(
            "Энергия и печь",
            List.of(s0, s1, s2),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            List.of(
                new PlanDependency(0, 1, DependencyType.POWER, "Турбина -> Узел"),
                new PlanDependency(1, 2, DependencyType.POWER, "Узел -> Печь")
            )
        );

        // Simulate s1 destroyed on map while s0 and s2 survive
        Set<PlanStep> intact = Set.of(s0, s2);
        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original, intact::contains
        );
        assertTrue(res.hasRemainingWork());
        assertEquals(1, res.remainingCount());
        assertEquals(List.of(s1), res.resumedPlan().steps());
    }

    @Test
    void recoveryAfterMapChangeSkipsObsoleteStepsAndBlocksWhenUnaffordable() {
        PlanStep s0 = new PlanStep(10, 10, "duct", 0, "Нужный конвейер");
        PlanStep s1 = new PlanStep(11, 10, "duct", 0, "Лишний конвейер");
        PlanCost unaffordable = PlanCost.unaffordableEmpty();

        AssistantPlan original = new AssistantPlan(
            "После изменения карты",
            List.of(s0, s1),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            unaffordable,
            List.of(),
            List.of()
        );

        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original,
            step -> false,
            step -> step == s0, // s1 is no longer needed
            null
        );

        assertEquals(1, res.skippedObsoleteCount());
        assertEquals(1, res.remainingCount());
        assertEquals(List.of(s0), res.resumedPlan().steps());
        assertEquals(PlanStatus.BLOCKED, res.resumedPlan().status());
    }

    @Test
    void cascadeFindsTransitiveDependentStepsWithoutTouchingUnrelatedBranches() {
        PlanStep s0 = new PlanStep(10, 10, "electrolyzer", 0, "Электролизер");
        PlanStep s1 = new PlanStep(13, 10, "reinforced-conduit", 0, "Труба озона");
        PlanStep s2 = new PlanStep(15, 10, "phase-synthesizer", 0, "Синтезатор");
        PlanStep s3 = new PlanStep(30, 30, "turbine-condenser", 0, "Независимая турбина");

        PlanDependencyGraph graph = new PlanDependencyGraph(
            List.of(s0, s1, s2, s3),
            List.of(
                new PlanDependency(0, 1, DependencyType.LIQUID, "Озон"),
                new PlanDependency(1, 2, DependencyType.LIQUID, "Озон в синтезатор")
            )
        );

        Set<Integer> affected = PlanRecoveryManager.findDependentSteps(graph, 0);
        assertEquals(Set.of(1, 2), affected);
        assertFalse(affected.contains(3));
    }

    @Test
    void recoveryConfirmsBuiltPrerequisitesAndDeduplicatesRoutes() {
        PlanStep s0 = new PlanStep(10, 10, "plasma-bore", 3, "Бур");
        PlanStep s1 = new PlanStep(12, 10, "duct", 0, "Конвейер");
        PlanStep s1Dup = new PlanStep(12, 10, "duct", 0, "Дубль конвейера");

        AssistantPlan original = new AssistantPlan(
            "Восстановление маршрута",
            List.of(s0, s1, s1Dup),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            List.of(new PlanDependency(0, 1, DependencyType.RESOURCE, "Бур -> Конвейер"))
        );

        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original, step -> step == s0
        );
        assertEquals(1, res.confirmedPrerequisitesCount());
        assertEquals(1, res.deduplicatedCount());
        assertEquals(1, res.remainingCount());
        assertEquals(PlanStatus.WAITING_FOR_CONFIRMATION, res.resumedPlan().status());
    }

    @Test
    void recoveryDetectsChangedBlockConfigOrRotationAndPreservesRemainingOrder() {
        PlanStep s0 = new PlanStep(10, 10, "duct", 0, "Вход", "beryllium");
        PlanStep s1 = new PlanStep(11, 10, "duct", 0, "Выход");
        AssistantPlan original = new AssistantPlan(
            "Конфиг-тест",
            List.of(s0, s1),
            List.of(),
            PlanStatus.WAITING_FOR_CONFIRMATION,
            null,
            List.of(),
            List.of(new PlanDependency(0, 1, DependencyType.RESOURCE, "0->1"))
        );

        // Simulate s0 rotated/config-changed in world (so completion checker returns false)
        PlanRecoveryManager.RecoveryResult res = PlanRecoveryManager.buildRecoveryPlan(
            original, step -> false
        );
        assertTrue(res.hasRemainingWork());
        assertEquals(2, res.remainingCount());
        assertEquals(1, res.resumedPlan().dependencies().size());
    }
}
