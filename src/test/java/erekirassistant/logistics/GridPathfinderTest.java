package erekirassistant.logistics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GridPathfinderTest {

    @Test
    void findsPathAroundObstacle() {
        boolean[][] blocked = new boolean[10][10];
        for (int y = 0; y < 8; y++) {
            blocked[5][y] = true;
        }
        List<int[]> path = GridPathfinder.findGridPath(10, 10, blocked, null, 2, 2, 8, 2);
        assertFalse(path.isEmpty(), "Path should go around the wall at y >= 8");
        assertArrayEquals(new int[]{2, 2}, path.get(0));
        assertArrayEquals(new int[]{8, 2}, path.get(path.size() - 1));
        for (int[] step : path) {
            assertFalse(blocked[step[0]][step[1]], "Path must not step on blocked tiles");
        }
    }

    @Test
    void avoidsHighPenaltyThreatZone() {
        double[][] extraCost = new double[10][10];
        // Place a turret threat zone across the direct middle row y=4..6
        for (int x = 3; x <= 6; x++) {
            for (int y = 3; y <= 5; y++) {
                extraCost[x][y] = 50.0;
            }
        }
        List<int[]> path = GridPathfinder.findGridPath(10, 10, null, extraCost, 1, 4, 8, 4);
        assertFalse(path.isEmpty());
        for (int[] step : path) {
            assertEquals(0.0, extraCost[step[0]][step[1]], 1e-6, "Path should route around +50 threat zone");
        }
    }

    @Test
    void returnsEmptyWhenBlockedCompletely() {
        boolean[][] blocked = new boolean[6][6];
        for (int y = 0; y < 6; y++) {
            blocked[3][y] = true;
        }
        List<int[]> path = GridPathfinder.findGridPath(6, 6, blocked, null, 1, 2, 5, 2);
        assertTrue(path.isEmpty());
    }

    @Test
    void enforcesDuct75PercentSharingLimit() {
        // 15/sec max -> 75% threshold = 11.25/sec
        assertTrue(DuctThroughputPlanner.canShareBranch(5.0f, 5.0f));
        assertFalse(DuctThroughputPlanner.canShareBranch(10.0f, 5.0f));
    }
}
