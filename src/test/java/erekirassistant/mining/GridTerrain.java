package erekirassistant.mining;

/** Plain-array terrain for tests. All tiles are discovered, free and empty unless a test says otherwise. */
final class GridTerrain implements Terrain {
    final int w, h;
    final int[][] floor, wall, crush;
    final boolean[][] solid, free, claimed;

    GridTerrain(int w, int h) {
        this.w = w;
        this.h = h;
        floor = new int[w][h];
        wall = new int[w][h];
        crush = new int[w][h];
        solid = new boolean[w][h];
        free = new boolean[w][h];
        claimed = new boolean[w][h];
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) free[x][y] = true;
    }

    void floorOre(int x0, int y0, int x1, int y1, int ore) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) floor[x][y] = ore;
    }

    /** Solid wall rows carrying a wall ore. */
    void wallOre(int x0, int y0, int x1, int y1, int ore) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                wall[x][y] = ore;
                solid[x][y] = true;
                free[x][y] = false;
            }
        }
    }

    void blockFree(int x0, int y0, int x1, int y1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) free[x][y] = false;
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }
    @Override public boolean discovered(int x, int y) { return true; }
    @Override public boolean free(int x, int y) { return free[x][y]; }
    @Override public int floorOre(int x, int y) { return floor[x][y]; }
    @Override public int wallOre(int x, int y) { return wall[x][y]; }
    @Override public int crushOre(int x, int y) { return crush[x][y]; }
    @Override public boolean solid(int x, int y) { return !inBounds(x, y) || solid[x][y]; }
    @Override public boolean claimed(int x, int y) { return claimed[x][y]; }
}
