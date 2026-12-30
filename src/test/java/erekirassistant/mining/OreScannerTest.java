package erekirassistant.mining;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OreScannerTest {

    @Test
    void keepsSpatiallySeparatedClustersAndDropsDuplicates() {
        List<OreCandidate> raw = List.of(
            new OreCandidate(null, 10, 10, 8, 100f, false),
            new OreCandidate(null, 13, 12, 6, 110f, false), // < 9 tiles from (10,10) -> merged
            new OreCandidate(null, 30, 30, 7, 150f, false), // >= 9 tiles -> kept
            new OreCandidate(null, 10, 10, 5, 100f, true)   // wallOre=true -> distinct from floor
        );

        List<OreCandidate> clustered = OreScanner.clusterCandidates(raw, 9, 16);
        assertEquals(3, clustered.size());
    }

    @Test
    void respectsMaxResultsLimit() {
        List<OreCandidate> raw = List.of(
            new OreCandidate(null, 0, 0, 10, 50f, false),
            new OreCandidate(null, 20, 0, 9, 50f, false),
            new OreCandidate(null, 40, 0, 8, 50f, false)
        );

        List<OreCandidate> clustered = OreScanner.clusterCandidates(raw, 9, 2);
        assertEquals(2, clustered.size());
        assertEquals(0, clustered.get(0).tileX());
        assertEquals(20, clustered.get(1).tileX());
    }
}
