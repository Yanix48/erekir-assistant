package erekirassistant.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModLogTest {

    @Test
    void sanitizesLocalUserPathsAndNewlines() {
        assertEquals("Path <user_dir>\\Downloads\\mod.zip", ModLog.sanitize("Path C:\\Users\\Alice\\Downloads\\mod.zip"));
        assertEquals("Path <user_dir>/file.txt", ModLog.sanitize("Path /home/bob/file.txt"));
        assertEquals("Path <user_dir>/file.txt", ModLog.sanitize("Path /Users/carol/file.txt"));
        assertEquals("line1 line2", ModLog.sanitize("line1\nline2"));
    }

    @Test
    void ringBufferIsBoundedAndProducesReport() {
        ModLog.clear();
        ModLog.setEnabled(true);
        for (int i = 0; i < ModLog.MAX_BUFFER_LINES + 25; i++) {
            ModLog.info("Test", "entry-" + i);
        }
        assertEquals(ModLog.MAX_BUFFER_LINES, ModLog.bufferedCount());
        String report = ModLog.buildReport("4.7.5");
        assertTrue(report.contains("Mod version: 4.7.5"));
        assertFalse(report.contains("entry-0\n"));
        assertTrue(report.contains("entry-" + (ModLog.MAX_BUFFER_LINES + 24)));
        ModLog.clear();
    }
}
