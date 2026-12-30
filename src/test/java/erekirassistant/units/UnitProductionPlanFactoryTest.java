package erekirassistant.units;

import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitProductionPlanFactoryTest {

    @Test
    void optionsContainAllErekirTiersAndHandleNullWorldGracefully() {
        var opts = UnitProductionPlanFactory.options();
        assertFalse(opts.isEmpty());
        assertTrue(opts.size() >= 15);
        AssistantPlan plan = UnitProductionPlanFactory.create(opts.get(3)); // T2 tank
        assertEquals(PlanStatus.BLOCKED, plan.status());
    }
}
