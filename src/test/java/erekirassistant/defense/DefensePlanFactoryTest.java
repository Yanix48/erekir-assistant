package erekirassistant.defense;

import erekirassistant.planning.AssistantPlan;
import erekirassistant.planning.PlanStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefensePlanFactoryTest {

    @Test
    void createAndCreateAtReturnBlockedWhenWorldNotLoaded() {
        AssistantPlan autoPlan = DefensePlanFactory.create();
        assertEquals(PlanStatus.BLOCKED, autoPlan.status());

        AssistantPlan pointPlan = DefensePlanFactory.createAt(50, 50);
        assertEquals(PlanStatus.BLOCKED, pointPlan.status());
    }

    @Test
    void orientPassDirectionAlwaysFacesTowardThreatNotAway() {
        double[] northThreat = DefensePlanFactory.orientPassDirection(50, 50, new int[]{50, 90}, null);
        assertTrue(northThreat[1] > 0.5, "Defense must face north toward threat at y=90");

        double[] westThreat = DefensePlanFactory.orientPassDirection(50, 50, new int[]{10, 50}, null);
        assertTrue(westThreat[0] < -0.5, "Defense must face west toward threat at x=10");
    }
}
