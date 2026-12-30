package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class InfrastructureValidatorTest {
    private static final Map<String, InfrastructureValidator.Footprint> FOOTPRINTS = Map.of(
        "small", new InfrastructureValidator.Footprint(1, 0),
        "large", new InfrastructureValidator.Footprint(3, -1)
    );

    private PlanStep step(String block, int x, int y) {
        return new PlanStep(x, y, block, 0, "test");
    }

    private PlanStep replaceStep(String block, int x, int y) {
        return new PlanStep(x, y, block, 0, "Замена на роутер", ReplacePolicy.REPLACE_OWN_DUCT, "small");
    }

    private InfrastructureValidator.ValidationResult validate(List<PlanStep> steps) {
        return InfrastructureValidator.validateFootprints(steps, s -> FOOTPRINTS.get(s.blockName()));
    }

    @Test
    void acceptsNonOverlappingFootprintsIncludingAdjacentEdges() {
        var result = validate(List.of(step("large", 5, 5), step("small", 7, 5), step("small", 8, 5)));
        assertTrue(result.valid(), result.errors().toString());
    }

    @Test
    void detectsOverlapBetweenDifferentFootprintSizes() {
        var result = validate(List.of(step("large", 5, 5), step("small", 5, 5)));
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("overlap")));
    }

    @Test
    void allowsDeliberateReplacementOverEarlierStepOnSameTile() {
        var result = validate(List.of(step("small", 4, 4), replaceStep("small", 4, 4)));
        assertTrue(result.valid(), result.errors().toString());
    }

    @Test
    void reportsMissingFootprintInsteadOfSilentlyAcceptingStep() {
        var result = validate(List.of(step("unknown", 1, 1)));
        assertFalse(result.valid());
        assertTrue(result.errors().get(0).contains("has no footprint"));
    }

    @Test
    void emptyPlanIsStructurallyValid() {
        assertTrue(InfrastructureValidator.validateFootprints(List.of(), s -> null).valid());
    }
}
