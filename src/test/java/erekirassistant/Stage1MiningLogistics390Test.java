package erekirassistant;

import erekirassistant.logistics.CatapultNetworkPlanner;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.mining.DepositScanner;
import erekirassistant.mining.DrillPacker;
import erekirassistant.mining.DrillSpec;
import erekirassistant.mining.OreDeposit;
import erekirassistant.mining.Terrain;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class Stage1MiningLogistics390Test {

    private static final class SandQualityTerrain implements Terrain {
        final int w, h;
        final int[][] wall, crush;
        final float[][] crushEff;
        final boolean[][] solid, free;

        SandQualityTerrain(int w, int h) {
            this.w = w;
            this.h = h;
            this.wall = new int[w][h];
            this.crush = new int[w][h];
            this.crushEff = new float[w][h];
            this.solid = new boolean[w][h];
            this.free = new boolean[w][h];
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++) {
                    free[x][y] = true;
                }
            }
        }

        void setCrushWall(int x, int y, int ore, float eff) {
            crush[x][y] = ore;
            crushEff[x][y] = eff;
            solid[x][y] = true;
            free[x][y] = false;
        }

        void setWallOre(int x, int y, int ore) {
            wall[x][y] = ore;
            solid[x][y] = true;
            free[x][y] = false;
        }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public boolean discovered(int x, int y) { return true; }
        @Override public boolean free(int x, int y) { return free[x][y]; }
        @Override public int floorOre(int x, int y) { return 0; }
        @Override public int wallOre(int x, int y) { return wall[x][y]; }
        @Override public int crushOre(int x, int y) { return crush[x][y]; }
        @Override public float crushEfficiency(int x, int y) { return crushEff[x][y]; }
        @Override public boolean solid(int x, int y) { return !inBounds(x, y) || solid[x][y]; }
        @Override public boolean claimed(int x, int y) { return false; }
    }

    @Test
    void cliffCrusherPrefersSoftSandWallOverBrownRock() {
        SandQualityTerrain t = new SandQualityTerrain(16, 12);
        // Low-yield brown rock wall near anchor (x=2..3, y=8)
        t.setCrushWall(2, 8, 1, 0.5f);
        t.setCrushWall(3, 8, 1, 0.5f);
        // Soft sand wall (x=10..11, y=8)
        t.setCrushWall(10, 8, 1, 1.0f);
        t.setCrushWall(11, 8, 1, 1.0f);

        List<OreDeposit> deps = DepositScanner.scan(t);
        assertEquals(2, deps.size());

        DrillSpec crusher = new DrillSpec(
            "cliff-crusher", "cliff-crusher", DrillSpec.Kind.CRUSH, 2, 1,
            o -> o == 1, null, o -> 0.55, false, 10.0
        );

        OreDeposit rockDep = deps.get(0).minX() < 6 ? deps.get(0) : deps.get(1);
        OreDeposit softDep = deps.get(0).minX() >= 6 ? deps.get(0) : deps.get(1);

        DrillPacker.Packing rockPack = DrillPacker.pack(t, rockDep, crusher, Set.of(), 1, 2, 2);
        DrillPacker.Packing softPack = DrillPacker.pack(t, softDep, crusher, Set.of(), 1, 2, 2);

        assertEquals(1, rockPack.placed().size());
        assertEquals(1, softPack.placed().size());
        assertTrue(softPack.totalRate() > rockPack.totalRate() * 1.5,
            "Soft sand wall should yield noticeably higher rate than brown rock");
    }

    @Test
    void beamDrillPacksCornerFromMultipleSides() {
        SandQualityTerrain t = new SandQualityTerrain(14, 14);
        // Small 2x2 corner ore block at (6..7, 6..7)
        t.setWallOre(6, 6, 2);
        t.setWallOre(7, 6, 2);
        t.setWallOre(6, 7, 2);
        t.setWallOre(7, 7, 2);

        List<OreDeposit> deps = DepositScanner.scan(t);
        assertEquals(1, deps.size());

        DrillSpec bore = new DrillSpec(
            "plasma-bore", "plasma-bore", DrillSpec.Kind.BEAM, 2, 5,
            o -> o == 2, null, o -> 0.375, false, 15.0
        );

        DrillPacker.Packing pack = DrillPacker.pack(t, deps.get(0), bore, Set.of(), 4, 2, 2);
        assertTrue(pack.placed().size() >= 2,
            "Corner wall ore should allow at least 2 perpendicular plasma bores");
    }

    @Test
    void gridPathfinderDetectsAirborneCollinearBridgeChaining() {
        // Two bridges in dir=0 (east) within range 4 would auto-link mid-air
        assertTrue(GridPathfinder.wouldChainBridgesAirborne(10, 5, 11, 5, 0, 4));
        assertTrue(GridPathfinder.wouldChainBridgesAirborne(10, 5, 14, 5, 0, 4));
        // Outside range 4 or off-axis is safe
        assertFalse(GridPathfinder.wouldChainBridgesAirborne(10, 5, 15, 5, 0, 4));
        assertFalse(GridPathfinder.wouldChainBridgesAirborne(10, 5, 11, 6, 0, 4));
    }

    @Test
    void ductThroughputEnforces15ItemsPerSecCap() {
        assertEquals(15.0f, DuctThroughputPlanner.MAX_DUCT_ITEMS_PER_SEC, 1e-4f);
        assertTrue(DuctThroughputPlanner.canShareBranch(6.0f, 4.0f));
        assertFalse(DuctThroughputPlanner.canShareBranch(10.0f, 4.0f));
    }

    @Test
    void catapultPlannerSelectsCargoDronesWithNitrogenOrMassDriverWithout() {
        CatapultNetworkPlanner.RemoteTransportRecommendation highLoadWithNitrogen =
            CatapultNetworkPlanner.recommendRemoteTransport(24.0, true, true);
        assertEquals(CatapultNetworkPlanner.RemoteTransportKind.CARGO_DRONE, highLoadWithNitrogen.kind());
        assertEquals(3, highLoadWithNitrogen.recommendedLoaders());

        CatapultNetworkPlanner.RemoteTransportRecommendation withoutNitrogen =
            CatapultNetworkPlanner.recommendRemoteTransport(24.0, false, true);
        assertEquals(CatapultNetworkPlanner.RemoteTransportKind.MASS_DRIVER, withoutNitrogen.kind());
    }
}
