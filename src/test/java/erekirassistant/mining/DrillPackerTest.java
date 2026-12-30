package erekirassistant.mining;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DrillPackerTest {
    static final int BERYLLIUM = 1;
    static final int TUNGSTEN = 2;
    static final int SAND = 3;

    static DrillSpec floorDrill(int size) {
        return new DrillSpec(null, "floor" + size, DrillSpec.Kind.FLOOR, size, 1,
            ore -> true, ore -> ore == SAND, ore -> 0.2, false, 10);
    }

    static DrillSpec beam(int size, int range) {
        return new DrillSpec(null, "beam" + size, DrillSpec.Kind.BEAM, size, range,
            ore -> ore != SAND, ore -> false, ore -> 0.3, false, 10);
    }

    static OreDeposit only(List<OreDeposit> all, int ore) {
        OreDeposit best = null;
        for (OreDeposit d : all) {
            if (d.ore() == ore && (best == null || d.count() > best.count())) best = d;
        }
        assertNotNull(best, "deposit of ore " + ore + " must exist");
        return best;
    }

    // ---- deposit scanning -------------------------------------------------------------------

    @Test
    void floodFillMergesNearbyTilesAndSeparatesFarOnes() {
        GridTerrain t = new GridTerrain(60, 30);
        t.floorOre(5, 5, 14, 14, BERYLLIUM);     // 10x10 field
        t.floorOre(16, 8, 17, 9, BERYLLIUM);     // Chebyshev distance 2 from x=14 -> same deposit
        t.floorOre(45, 5, 48, 8, BERYLLIUM);     // far away -> its own deposit
        t.floorOre(30, 20, 33, 23, TUNGSTEN);

        List<OreDeposit> deps = DepositScanner.scan(t);
        int berylliumDeposits = 0;
        for (OreDeposit d : deps) if (d.ore() == BERYLLIUM) berylliumDeposits++;
        assertEquals(2, berylliumDeposits);
        assertEquals(100 + 4, only(deps, BERYLLIUM).count());
        assertEquals(16, only(deps, TUNGSTEN).count());
    }

    @Test
    void largeFieldIsOneDepositNotAFewSeeds() {
        GridTerrain t = new GridTerrain(80, 80);
        t.floorOre(10, 10, 49, 49, BERYLLIUM);
        List<OreDeposit> deps = DepositScanner.scan(t);
        assertEquals(1, deps.size());
        assertEquals(1600, deps.get(0).count());
    }

    // ---- floor drills -----------------------------------------------------------------------

    @Test
    void packsManyFloorDrillsOnABigDeposit() {
        GridTerrain t = new GridTerrain(50, 50);
        t.floorOre(10, 10, 29, 29, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, floorDrill(2), Set.of(), 100, 0, 0);
        assertTrue(packing.placed().size() >= 30,
            "a 20x20 field must hold many 2x2 drills, got " + packing.placed().size());
        for (DrillPacker.Placed p : packing.placed()) {
            assertTrue(p.coverage() >= 2);
            assertEquals(BERYLLIUM, p.ore());
        }
    }

    @Test
    void floorDrillsNeverOverlapEachOtherOrOccupiedTiles() {
        GridTerrain t = new GridTerrain(50, 50);
        t.floorOre(10, 10, 29, 29, BERYLLIUM);
        t.blockFree(15, 12, 18, 25);              // the player's own buildings
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, floorDrill(3), Set.of(), 100, 0, 0);
        assertFalse(packing.placed().isEmpty());
        Set<Long> used = new HashSet<>();
        for (DrillPacker.Placed p : packing.placed()) {
            int minX = p.footprintMinX();
            int minY = p.footprintMinY();
            for (int x = minX; x < minX + 3; x++) {
                for (int y = minY; y < minY + 3; y++) {
                    assertTrue(t.free(x, y), "drill sits on an occupied tile (" + x + "," + y + ")");
                    assertTrue(used.add(Terrain.pack(x, y)), "two drills share tile (" + x + "," + y + ")");
                }
            }
        }
    }

    @Test
    void respectsMaxCountAndPriorReservations() {
        GridTerrain t = new GridTerrain(40, 40);
        t.floorOre(5, 5, 24, 24, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        assertEquals(4, DrillPacker.pack(t, dep, floorDrill(2), Set.of(), 4, 0, 0).placed().size());

        Set<Long> reserved = new HashSet<>();
        for (int x = 5; x <= 24; x++) for (int y = 5; y <= 24; y++) reserved.add(Terrain.pack(x, y));
        assertTrue(DrillPacker.pack(t, dep, floorDrill(2), reserved, 50, 0, 0).placed().isEmpty(),
            "fully reserved ground must not receive drills");
    }

    @Test
    void rejectsPlacementWhereAnotherOreDominates() {
        GridTerrain t = new GridTerrain(30, 30);
        t.floorOre(10, 10, 13, 13, BERYLLIUM);
        t.floorOre(10, 10, 13, 11, TUNGSTEN);   // tungsten covers the lower half and a drill would mine it
        t.floorOre(10, 12, 13, 13, BERYLLIUM);
        t.blockFree(0, 0, 29, 9);
        t.blockFree(0, 14, 29, 29);
        t.blockFree(0, 10, 9, 13);
        t.blockFree(14, 10, 29, 13);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, floorDrill(4), Set.of(), 5, 0, 0);
        // 4x4 on the whole patch sees 8 tungsten + 8 beryllium: the higher item id wins, so beryllium is not mined.
        assertTrue(packing.placed().isEmpty());
    }

    @Test
    void alreadyMinedTilesAreNotCounted() {
        GridTerrain t = new GridTerrain(30, 30);
        t.floorOre(10, 10, 15, 15, BERYLLIUM);
        for (int x = 10; x <= 15; x++) for (int y = 10; y <= 15; y++) { t.claimed[x][y] = true; t.free[x][y] = false; }
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);
        assertEquals(0, dep.freeCount(t));
        assertTrue(DrillPacker.pack(t, dep, floorDrill(2), Set.of(), 10, 0, 0).placed().isEmpty());
    }

    @Test
    void everyDrillKeepsAnOutletToOpenGround() {
        GridTerrain t = new GridTerrain(50, 50);
        t.floorOre(10, 10, 29, 29, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);
        DrillPacker.Packing packing = DrillPacker.pack(t, dep, floorDrill(2), Set.of(), 200, 0, 0);

        Set<Long> footprints = new HashSet<>();
        for (DrillPacker.Placed p : packing.placed()) {
            for (int x = p.footprintMinX(); x < p.footprintMinX() + 2; x++)
                for (int y = p.footprintMinY(); y < p.footprintMinY() + 2; y++) footprints.add(Terrain.pack(x, y));
        }
        for (DrillPacker.Placed p : packing.placed()) {
            boolean outlet = false;
            for (int x = p.footprintMinX() - 1; x <= p.footprintMinX() + 2; x++) {
                for (int y = p.footprintMinY() - 1; y <= p.footprintMinY() + 2; y++) {
                    boolean edge = (x == p.footprintMinX() - 1 || x == p.footprintMinX() + 2)
                        ^ (y == p.footprintMinY() - 1 || y == p.footprintMinY() + 2);
                    if (edge && t.inBounds(x, y) && !footprints.contains(Terrain.pack(x, y))) outlet = true;
                }
            }
            assertTrue(outlet, "drill at " + p.x() + "," + p.y() + " is walled in");
        }
    }

    // ---- beam drills ------------------------------------------------------------------------

    @Test
    void beamDrillsLineUpAlongAWallAndKeepTheirBeamClear() {
        GridTerrain t = new GridTerrain(50, 30);
        t.wallOre(5, 15, 40, 20, BERYLLIUM);        // solid cliff, open floor below it (y < 15)
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), Set.of(), 100, 0, 0);
        assertTrue(packing.placed().size() >= 8, "got " + packing.placed().size());

        Set<Long> footprints = new HashSet<>();
        for (DrillPacker.Placed p : packing.placed()) {
            for (int x = p.footprintMinX(); x < p.footprintMinX() + 2; x++)
                for (int y = p.footprintMinY(); y < p.footprintMinY() + 2; y++)
                    assertTrue(footprints.add(Terrain.pack(x, y)), "drills overlap");
        }
        // No later drill may stand in the open corridor of any active ore-mining column of an earlier drill.
        Set<Long> earlier = new HashSet<>();
        for (DrillPacker.Placed p : packing.placed()) {
            for (int i = 0; i < 2; i++) {
                int ox = DrillGeometry.originX(p.x(), 2, p.rot(), i);
                int oy = DrillGeometry.originY(p.y(), 2, p.rot(), i);
                boolean hitsOre = false;
                for (int step = 1; step <= 4; step++) {
                    int wx = ox + DrillGeometry.DX[p.rot()] * step;
                    int wy = oy + DrillGeometry.DY[p.rot()] * step;
                    if (earlier.contains(Terrain.pack(wx, wy))) break;
                    if (t.solid(wx, wy)) {
                        hitsOre = t.wallOre(wx, wy) > 0;
                        break;
                    }
                }
                if (!hitsOre) continue;
                for (int step = 1; step <= 4; step++) {
                    int wx = ox + DrillGeometry.DX[p.rot()] * step;
                    int wy = oy + DrillGeometry.DY[p.rot()] * step;
                    if (t.solid(wx, wy)) break;
                    assertFalse(footprints.contains(Terrain.pack(wx, wy)),
                        "drill at " + p.x() + "," + p.y() + " has its beam blocked by another drill");
                }
            }
            for (int x = p.footprintMinX(); x < p.footprintMinX() + 2; x++)
                for (int y = p.footprintMinY(); y < p.footprintMinY() + 2; y++)
                    earlier.add(Terrain.pack(x, y));
        }
    }

    @Test
    void beamDrillSkipsWallTilesAnExistingDrillAlreadyMines() {
        GridTerrain t = new GridTerrain(30, 20);
        t.wallOre(0, 10, 29, 19, BERYLLIUM);
        for (int x = 0; x < 30; x++) t.claimed[x][10] = true;    // the only exposed wall row is already mined
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), Set.of(), 50, 0, 0);
        assertTrue(packing.placed().isEmpty(),
            "a beam hits the first wall row only; that row is taken, so nothing new is gained");
    }

    @Test
    void beamDrillCannotBeBuiltIntoReservedBeamCorridor() {
        GridTerrain t = new GridTerrain(30, 20);
        t.wallOre(5, 12, 24, 15, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        Set<Long> corridor = new HashSet<>();                    // a player's laser corridor in front of the wall
        for (int x = 5; x <= 24; x++) for (int y = 8; y <= 11; y++) corridor.add(Terrain.pack(x, y));
        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), corridor, 50, 0, 0);
        for (DrillPacker.Placed p : packing.placed()) {
            for (int x = p.footprintMinX(); x < p.footprintMinX() + 2; x++)
                for (int y = p.footprintMinY(); y < p.footprintMinY() + 2; y++)
                    assertFalse(corridor.contains(Terrain.pack(x, y)), "drill placed inside a protected corridor");
        }
    }

    @Test
    void liquidCooledFloorDrillsKeepOneTileGap() {
        GridTerrain t = new GridTerrain(40, 40);
        t.floorOre(5, 5, 25, 25, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);
        DrillSpec impact = new DrillSpec(null, "impact-test", DrillSpec.Kind.FLOOR, 4, 1,
            ore -> true, ore -> false, ore -> 0.4, true, 10);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, impact, Set.of(), 4, 0, 0);
        assertTrue(packing.placed().size() >= 2);
        List<DrillPacker.Placed> list = packing.placed();
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                DrillPacker.Placed a = list.get(i);
                DrillPacker.Placed b = list.get(j);
                int centerDist = Math.max(Math.abs(a.x() - b.x()), Math.abs(a.y() - b.y()));
                assertTrue(centerDist >= 5, "Liquid-cooled 4x4 floor drills must keep >= 1 tile gap");
            }
        }
    }


    @Test
    void beamDrillCanCrossExistingLaserCorridorWithItsOwnLaser() {
        GridTerrain t = new GridTerrain(30, 30);
        t.wallOre(12, 16, 15, 19, BERYLLIUM);
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        // Simulated existing beam corridor running horizontally along y = 14 (between wall and drill)
        Set<Long> corridor = new HashSet<>();
        for (int x = 5; x <= 25; x++) corridor.add(Terrain.pack(x, 14));

        // Drill placed at y = 12 (below corridor y=14) shooting UP across y=14 into wall y=16 should succeed!
        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), corridor, 1, 13, 10);
        assertFalse(packing.placed().isEmpty(), "Laser beam should cross an existing laser corridor without blocking");
    }


    @Test
    void beamDrillLookaheadPacksTwoDrillsInsteadOfOneInMiddle() {
        GridTerrain t = new GridTerrain(20, 20);
        // 3 unmined wall tiles + 1 already-mined wall tile on the right, bounded to 4 columns of space
        t.wallOre(5, 5, 8, 5, TUNGSTEN);
        t.claimed[8][5] = true;
        t.blockFree(4, 5, 4, 12);   // left duct wall
        t.blockFree(9, 5, 9, 12);   // right duct wall
        t.blockFree(5, 11, 8, 12);  // top duct wall
        for (int x = 5; x <= 8; x++) {
            t.solid[x][4] = true;   // solid rock behind the ore wall (1-sided pocket)
            t.free[x][4] = false;
        }
        t.solid[4][5] = true;       // solid side rock blocking laser beams from the left/right edges
        t.solid[9][5] = true;
        OreDeposit dep = only(DepositScanner.scan(t), TUNGSTEN);

        // Anchor (core) is on the right (18, 10): without lookahead, middle x=6..7 would beat x=5..6 and block the 2nd drill.
        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), Set.of(), 3, 18, 10);
        assertEquals(2, packing.placed().size(), "should place 2 drills across the 4-tile pocket");
        assertEquals(3, packing.placed().stream().mapToInt(DrillPacker.Placed::coverage).sum());
    }

    @Test
    void beamDrillsPackFlushWithoutLeavingOneTileOreGaps() {
        GridTerrain t = new GridTerrain(20, 20);
        // 5-tile stepped wall: x=1..2 at y=10, x=3..5 at y=9
        t.wallOre(1, 10, 2, 10, TUNGSTEN);
        t.wallOre(3, 9, 5, 9, TUNGSTEN);
        OreDeposit dep = only(DepositScanner.scan(t), TUNGSTEN);

        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), Set.of(), 2, 18, 12);
        assertEquals(2, packing.placed().size());
        // The two drills must not leave a 1-tile unmined gap between them
        DrillPacker.Placed a = packing.placed().get(0);
        DrillPacker.Placed b = packing.placed().get(1);
        int gapX = Math.abs(a.x() - b.x()) - 2;
        assertEquals(0, gapX, "adjacent beam drills must pack flush without a 1-tile gap");
    }

    @Test
    void cornerWallBlockCanBeMinedFromPerpendicularFaces() {
        GridTerrain t = new GridTerrain(20, 20);
        // L-shaped ore wall matching the user's diagram:
        // (10,10) top-left, (11,10) top-right corner, (11,9) lower-right, (11,8) solid non-ore blocker
        t.wallOre(10, 10, 11, 10, BERYLLIUM);
        t.wallOre(11, 9, 11, 9, BERYLLIUM);
        t.solid[11][8] = true;
        t.free[11][8] = false;
        OreDeposit dep = only(DepositScanner.scan(t), BERYLLIUM);

        // Two 2x2 plasma bores should both be placed: one shooting DOWN (rot=3) hitting (10,10) & (11,10),
        // and one shooting LEFT (rot=2) hitting the RIGHT face of corner (11,10) & (11,9).
        DrillPacker.Packing packing = DrillPacker.pack(t, dep, beam(2, 4), Set.of(), 2, 14, 14);
        assertEquals(2, packing.placed().size(), "Corner ore block must allow perpendicular drills on different faces");
        int totalCov = packing.placed().stream().mapToInt(DrillPacker.Placed::coverage).sum();
        assertEquals(4, totalCov, "Both drills should count full 2-tile coverage across the corner");
    }
}
