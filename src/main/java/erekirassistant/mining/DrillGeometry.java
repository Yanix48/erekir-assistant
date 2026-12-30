package erekirassistant.mining;

/** Footprint and beam geometry shared by the packer and the world adapter. Mirrors Mindustry's block offsets. */
public final class DrillGeometry {
    public static final int[] DX = {1, 0, -1, 0};
    public static final int[] DY = {0, 1, 0, -1};

    private DrillGeometry() {}

    /** Mindustry's {@code Block.sizeOffset}: footprint starts at x + offset. */
    public static int offset(int size) {
        return -(size - 1) / 2;
    }

    /** X of the front-edge tile of beam column {@code i} for a drill at (x, y) facing {@code rot}. */
    public static int originX(int x, int size, int rot, int i) {
        int off = offset(size);
        return DX[rot] == 0 ? x + off + i : (DX[rot] > 0 ? x + off + size - 1 : x + off);
    }

    public static int originY(int y, int size, int rot, int i) {
        int off = offset(size);
        return DY[rot] == 0 ? y + off + i : (DY[rot] > 0 ? y + off + size - 1 : y + off);
    }
}
