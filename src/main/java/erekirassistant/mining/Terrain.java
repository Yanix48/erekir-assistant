package erekirassistant.mining;

/**
 * Read-only view of the map used by the deposit scanner and drill packer.
 * The game implementation is {@link WorldTerrain}; tests use a plain array grid.
 * Ore ids are small positive ints (0 = nothing); the game adapter uses {@code item.id + 1}.
 */
public interface Terrain {
    int width();

    int height();

    /** Tile is revealed (fog of war) and may be used for planning. */
    boolean discovered(int x, int y);

    /** Empty buildable tile that no building, protected zone or earlier reservation occupies. */
    boolean free(int x, int y);

    /** Ore id dropped by the floor at this tile (for floor drills), or 0. */
    int floorOre(int x, int y);

    /** Ore id dropped by a mineable wall at this tile (for beam drills such as plasma bores), or 0. */
    int wallOre(int x, int y);

    /** Ore id yielded by a sand-bearing wall at this tile (for cliff crushers), or 0. */
    int crushOre(int x, int y);

    /** Sand yield multiplier (e.g. soft sand wall = 1.0, brown rock = 0.5). */
    default float crushEfficiency(int x, int y) {
        return crushOre(x, y) > 0 ? 1.0f : 0.0f;
    }

    /** Tile stops a beam: static wall or any solid building. Out of bounds counts as solid. */
    boolean solid(int x, int y);

    /** Ore tile that an existing drill already works. */
    boolean claimed(int x, int y);

    /**
     * Ore wall face mined from drill direction {@code rot} (0=right, 1=up, 2=left, 3=down).
     * Corner wall blocks have multiple exposed faces and can be mined simultaneously from perpendicular sides.
     */
    default boolean claimed(int x, int y, int rot) {
        return claimed(x, y);
    }

    default boolean inBounds(int x, int y) {
        return x >= 0 && y >= 0 && x < width() && y < height();
    }

    static long pack(int x, int y) {
        return (((long) x) << 32) | (y & 0xffffffffL);
    }

    /** Packs a wall tile and drill facing direction (0..3) so each exposed wall face is tracked independently. */
    static long packFace(int x, int y, int rot) {
        return (((long) (rot & 3)) << 60) | (((long) x & 0x3fffffffL) << 30) | (y & 0x3fffffffL);
    }
}
