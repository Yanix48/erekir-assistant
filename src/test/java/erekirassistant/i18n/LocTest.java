package erekirassistant.i18n;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LocTest {

    @AfterEach
    void reset() {
        Loc.setTestRussianOverride(null);
        Loc.setLanguageMode(Loc.MODE_AUTO);
    }

    @Test
    void detectsRussianLanguageTagsAccurately() {
        assertTrue(Loc.isRussianLanguageTag("ru"));
        assertTrue(Loc.isRussianLanguageTag("ru_RU"));
        assertTrue(Loc.isRussianLanguageTag("ru-KZ"));
        assertFalse(Loc.isRussianLanguageTag("en"));
        assertFalse(Loc.isRussianLanguageTag("en_US"));
        assertFalse(Loc.isRussianLanguageTag("de"));
        assertFalse(Loc.isRussianLanguageTag(null));
    }

    @Test
    void trSwitchesBetweenEnglishAndRussian() {
        Loc.setTestRussianOverride(false);
        assertEquals("Close", Loc.tr("Close", "Закрыть"));
        Loc.setTestRussianOverride(true);
        assertEquals("Закрыть", Loc.tr("Close", "Закрыть"));
    }

    @Test
    void manualLanguageModeOverridesAndCyclesCleanly() {
        Loc.setLanguageMode(Loc.MODE_AUTO);
        assertEquals(Loc.MODE_EN, Loc.cycleLanguageMode());
        assertFalse(Loc.isRussian());
        assertEquals("Close", Loc.get("ea.menu.close", "Close", "Закрыть"));

        assertEquals(Loc.MODE_RU, Loc.cycleLanguageMode());
        assertTrue(Loc.isRussian());
        assertEquals("Закрыть", Loc.get("ea.menu.close", "Close", "Закрыть"));

        assertEquals(Loc.MODE_AUTO, Loc.cycleLanguageMode());
        assertEquals(Loc.MODE_AUTO, Loc.getLanguageMode());
    }
}
