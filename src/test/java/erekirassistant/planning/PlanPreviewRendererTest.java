package erekirassistant.planning;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class PlanPreviewRendererTest {
    @Test
    void computeBridgeLinksDetectsValidAndOpposingBridges() {
        List<PlanStep> steps = List.of(
            new PlanStep(10, 10, "duct-bridge", 0, "Мост 1"),
            new PlanStep(13, 10, "duct-bridge", 0, "Мост 2"),
            new PlanStep(20, 20, "reinforced-bridge-conduit", 1, "Трубный мост 1"),
            new PlanStep(20, 22, "reinforced-bridge-conduit", 3, "Трубный мост встречный")
        );
        List<PlanPreviewRenderer.BridgeLink> links = PlanPreviewRenderer.computeBridgeLinks(steps);
        assertEquals(2, links.size());
        assertFalse(links.get(0).isLiquid());
        assertTrue(links.get(0).valid());
        assertTrue(links.get(1).isLiquid());
        assertFalse(links.get(1).valid());
    }

    @Test
    void setPreviewPlanWithoutCallbackClearsStaleConfirmCallback() {
        PlanPreviewRenderer renderer = new PlanPreviewRenderer(null, null);
        AtomicBoolean called = new AtomicBoolean(false);
        AssistantPlan p1 = new AssistantPlan("План 1", List.of(), List.of(), PlanStatus.DRAFT);
        AssistantPlan p2 = new AssistantPlan("План 2", List.of(), List.of(), PlanStatus.DRAFT);

        renderer.setPreviewPlan(p1, () -> called.set(true));
        assertNotNull(renderer.previewConfirm());

        renderer.setPreviewPlan(p2);
        assertNull(renderer.previewConfirm());
        assertEquals(p2, renderer.previewPlan());
    }
}
