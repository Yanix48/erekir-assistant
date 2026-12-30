package erekirassistant;

import erekirassistant.alerts.AlertMonitor;
import erekirassistant.autopilot.AutopilotController;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Stage5AutopilotAlerts400Test {

    @Test
    void strategicAlertsDetectSandDuctNeoplasiaAndAttackLock() {
        List<String> alerts = AlertMonitor.evaluateStrategicAlerts(true, true, true, true);
        assertEquals(4, alerts.size());
        assertTrue(alerts.stream().anyMatch(a -> a.contains("песка")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("15 предм/с")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("Neoplasia Reactor")));
        assertTrue(alerts.stream().anyMatch(a -> a.contains("под атакой")));
    }

    @Test
    void pauseBatchPlanningTriggersWhenWaveTimerActiveOnPause() {
        assertTrue(AutopilotController.shouldUsePauseBatchPlanning(true, true, 90.0));
        assertFalse(AutopilotController.shouldUsePauseBatchPlanning(false, true, 90.0));
        assertFalse(AutopilotController.shouldUsePauseBatchPlanning(true, false, 90.0));
    }
}
