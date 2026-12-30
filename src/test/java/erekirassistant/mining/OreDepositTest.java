package erekirassistant.mining;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class OreDepositTest {
    @Test
    void minDistanceAndNearTargetLocalizeLongSandRidge() {
        int[] xs = new int[60];
        int[] ys = new int[60];
        for (int i = 0; i < 60; i++) {
            xs[i] = 10 + i;
            ys[i] = 20;
        }
        OreDeposit ridge = new OreDeposit(5, OreDeposit.Kind.CRUSH, xs, ys);
        assertTrue(Math.hypot(ridge.centerX() - 12, ridge.centerY() - 20) > 25.0);
        assertEquals(0.0, ridge.minDistanceTo(12, 20), 1e-6);

        OreDeposit local = ridge.nearTarget(12, 20, 5.0);
        assertTrue(local.count() < ridge.count());
        assertTrue(local.count() >= 5);
        assertEquals(0.0, local.minDistanceTo(12, 20), 1e-6);
    }

    @Test
    void freeMiningFacesTracksExposedSidesIndependentlyFromTileCount() {
        boolean[] claimedFace = new boolean[4];
        Terrain t = new Terrain() {
            @Override public int width() { return 10; }
            @Override public int height() { return 10; }
            @Override public boolean discovered(int x, int y) { return true; }
            @Override public boolean free(int x, int y) { return !(x == 5 && y == 5); }
            @Override public int floorOre(int x, int y) { return 0; }
            @Override public int wallOre(int x, int y) { return (x == 5 && y == 5) ? 1 : 0; }
            @Override public int crushOre(int x, int y) { return 0; }
            @Override public boolean solid(int x, int y) { return x == 5 && y == 5; }
            @Override public boolean claimed(int x, int y) { return false; }
            @Override public boolean claimed(int x, int y, int rot) {
                return x == 5 && y == 5 && rot >= 0 && rot < 4 && claimedFace[rot];
            }
        };
        OreDeposit pillar = new OreDeposit(1, OreDeposit.Kind.WALL, new int[]{5}, new int[]{5});

        assertEquals(1, pillar.freeCount(t));
        assertEquals(4, pillar.freeMiningFaces(t));

        claimedFace[0] = true;
        assertEquals(1, pillar.freeCount(t));
        assertEquals(3, pillar.freeMiningFaces(t));

        claimedFace[1] = true;
        claimedFace[2] = true;
        claimedFace[3] = true;
        assertEquals(0, pillar.freeCount(t));
        assertEquals(0, pillar.freeMiningFaces(t));
    }
}
