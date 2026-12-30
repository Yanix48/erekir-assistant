package erekirassistant.alerts;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AlertMonitorTest {
    @Test
    void evaluateHealthSnapshotReportsAllActiveAnomalies() {
        List<String> alerts = AlertMonitor.evaluateHealthSnapshot(2, 1, 3, 6, 4);
        assertEquals(4, alerts.size());
        assertTrue(alerts.get(0).contains("Остановлено заводов: 2"));
        assertTrue(alerts.get(1).contains("Дефицит тепла у блоков: 1"));
        assertTrue(alerts.get(2).contains("обесточено потребителей — 3"));
        assertTrue(alerts.get(3).contains("Потеряно буров: 2"));
    }

    @Test
    void evaluateHealthSnapshotIsEmptyWhenBaseHealthy() {
        List<String> alerts = AlertMonitor.evaluateHealthSnapshot(0, 0, 0, 5, 5);
        assertTrue(alerts.isEmpty());
    }
}
