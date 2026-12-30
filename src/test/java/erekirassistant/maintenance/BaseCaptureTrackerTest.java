package erekirassistant.maintenance;

import mindustry.game.Team;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;

class BaseCaptureTrackerTest {

    @Test
    void serializeAndDeserializePreservesDestroyedAndTrackedBases() {
        BaseCaptureTracker src = new BaseCaptureTracker();
        String sample = "D|120|85|Y29yZS1iYXN0aW9u|" + Team.malis.id + "|115,85,dHVyYmluZS1jb25kZW5zZXI=,0;124,88,c2lsaWNvbi1hcmMtZnVybmFjZQ==,1\n"
            + "T|200|140|Y29yZS1jaXRhZGVs|" + Team.malis.id + "|195,140,YmVhbS1ub2Rl,0\n";

        src.deserializeState(sample);
        assertEquals(1, src.destroyedBases().size());
        assertEquals(1, src.trackedBases().size());

        BaseCaptureTracker.CapturedBase d = src.destroyedBases().get(0);
        assertEquals(120, d.coreX());
        assertEquals(85, d.coreY());
        assertEquals("core-bastion", d.coreBlockName());
        assertEquals(Team.malis, d.formerTeam());
        assertEquals(2, d.buildings().size());
        assertEquals("turbine-condenser", d.buildings().get(0).blockName());
        assertEquals("silicon-arc-furnace", d.buildings().get(1).blockName());

        BaseCaptureTracker restored = new BaseCaptureTracker();
        restored.deserializeState(src.serializeState());
        assertEquals(src.destroyedBases().size(), restored.destroyedBases().size());
        assertEquals(src.trackedBases().size(), restored.trackedBases().size());
        assertEquals(
            src.destroyedBases().get(0).buildings(),
            restored.destroyedBases().get(0).buildings()
        );
    }

    @Test
    void globalSnapshotRoundTripAndRectQuery() {
        BaseCaptureTracker src = new BaseCaptureTracker();
        String sample = "G|10,20,Y29yZS1iYXN0aW9u,0,;150,200,dHVyYmluZS1jb25kZW5zZXI=,2,;12,25,ZHVjdA==,1,\n";
        src.deserializeState(sample);
        assertEquals(3, src.globalSnapshotCount());
        assertEquals(2, src.snapshotInRect(0, 0, 50, 50).size());
        assertEquals(1, src.snapshotInRect(140, 190, 160, 210).size());

        BaseCaptureTracker restored = new BaseCaptureTracker();
        restored.deserializeState(src.serializeState());
        assertEquals(3, restored.globalSnapshotCount());
        assertEquals(2, restored.snapshotInRect(0, 0, 50, 50).size());
    }

    @org.junit.jupiter.api.Test
    void safeFileNameStripsInvalidWindowsCharsAndPrefix() {
        String name = BaseCaptureTracker.safeFileName(
            "erekir-assistant.captured-bases.erekir_37_Расщелина/test:1*2?3|4"
        );
        assertTrue(name.endsWith(".txt"));
        assertFalse(name.contains("erekir-assistant.captured-bases."));
        assertTrue(name.matches("[a-zA-Z0-9._-]+"), "Must be ASCII filename-safe: " + name);
        assertTrue(name.length() <= 80);
    }

    @org.junit.jupiter.api.Test
    void safeFileNameHandlesNullAndVeryLongKeys() {
        String fromNull = BaseCaptureTracker.safeFileName(null);
        assertTrue(fromNull.endsWith(".txt"));
        assertTrue(fromNull.matches("[a-zA-Z0-9._-]+"));

        String longKey = "erekir-assistant.captured-bases." + "sector_name_".repeat(30);
        String fromLong = BaseCaptureTracker.safeFileName(longKey);
        assertTrue(fromLong.endsWith(".txt"));
        assertTrue(fromLong.length() <= 80);
        assertTrue(fromLong.matches("[a-zA-Z0-9._-]+"));
    }
}
