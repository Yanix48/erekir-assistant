package erekirassistant.bot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class AssistantBotAssistModeTest {

    @Test
    void slowerThanThresholdUsesStrictGreaterComparison() {
        float wallTime = 120f;
        assertFalse(AssistantBot.isSlowerThanThreshold(wallTime, wallTime));
        assertFalse(AssistantBot.isSlowerThanThreshold(wallTime - 1f, wallTime));
        assertTrue(AssistantBot.isSlowerThanThreshold(wallTime + 0.1f, wallTime));
        assertFalse(AssistantBot.isSlowerThanThreshold(0f, -1f));
        assertFalse(AssistantBot.isSlowerThanThreshold(-10f, -20f));
    }
}
