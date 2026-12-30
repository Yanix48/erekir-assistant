package erekirassistant.graph;

import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanStatus;
import erekirassistant.planning.PlanStep;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InfrastructureValidationStatusTest {

    @Test
    void nullGraphReturnsNotCheckedAndNeverValid() {
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(null);
        assertEquals(ValidationStatus.NOT_CHECKED, res.status());
        assertFalse(res.valid());
        assertFalse(res.uncheckedSections().isEmpty());
        assertFalse(res.errorMessages().isEmpty());
    }

    @Test
    void emptyGraphReturnsNotCheckedAndNeverValid() {
        InfrastructureGraph empty = InfrastructureGraph.build(List.of());
        InfrastructureGraphValidator.ValidationResult res = InfrastructureGraphValidator.validate(empty);
        assertEquals(ValidationStatus.NOT_CHECKED, res.status());
        assertFalse(res.valid());
        assertFalse(res.uncheckedSections().isEmpty());
    }

    @Test
    void powerHeatValidatorNullAndEmptyReturnNotChecked() {
        PowerHeatValidator.PowerHeatReport nullRep = PowerHeatValidator.validateAll(null);
        assertEquals(ValidationStatus.NOT_CHECKED, nullRep.status());
        assertFalse(nullRep.valid());
        assertFalse(nullRep.uncheckedSections().isEmpty());

        PowerHeatValidator.PowerHeatReport emptyRep = PowerHeatValidator.validateAll(InfrastructureGraph.build(List.of()));
        assertEquals(ValidationStatus.NOT_CHECKED, emptyRep.status());
        assertFalse(emptyRep.valid());
    }

    @Test
    void assistantPlanBlocksExecutionWhenGraphIsNotChecked() {
        AssistantPlan.InfraAssessment nullAssess = AssistantPlan.assessInfrastructure(null, false);
        assertEquals(ValidationStatus.NOT_CHECKED, nullAssess.status());
        assertFalse(nullAssess.errors().isEmpty());

        AssistantPlan plan = new AssistantPlan(
            "Тест", List.of(new PlanStep(10, 10, "duct", 0, "Дакт")),
            List.of(), PlanStatus.WAITING_FOR_CONFIRMATION
        );
        // Without live world, graph is NOT_CHECKED so canExecute() must be false
        assertEquals(ValidationStatus.NOT_CHECKED, plan.infrastructureStatus());
        assertFalse(plan.canExecute());
    }

    @Test
    void intentionalOpenEndDowngradesToWarningWhenAllowed() {
        InfraNode duct = new InfraNode("d0", "duct", 10, 10, 1, 0, NodeState.PLANNED, 0,
            InfraNode.Role.ITEM_DUCT, true, true, false, false, false, false, 0, false, false);
        InfrastructureGraph g = InfrastructureGraph.build(List.of(duct));

        InfrastructureGraphValidator.ValidationResult strict = InfrastructureGraphValidator.validate(g, false);
        assertEquals(ValidationStatus.INVALID, strict.status());
        assertFalse(strict.valid());

        InfrastructureGraphValidator.ValidationResult openAllowed = InfrastructureGraphValidator.validate(g, true);
        assertEquals(ValidationStatus.VALID, openAllowed.status());
        assertTrue(openAllowed.valid());
        assertTrue(openAllowed.issues().stream().anyMatch(i -> i.severity() == InfraIssue.Severity.WARNING));
    }
}
