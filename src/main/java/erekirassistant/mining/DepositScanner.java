package erekirassistant.mining;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds whole ore deposits by flood fill. The old scanner kept at most 40 single "seed" tiles for the whole map,
 * so a big field produced one drill. Here every connected patch is one deposit, however large it is.
 */
public final class DepositScanner {
    /** Ore tiles up to this many tiles apart (Chebyshev) belong to the same deposit. */
    public static final int GAP = 2;

    private DepositScanner() {}

    public static List<OreDeposit> scan(Terrain t) {
        List<OreDeposit> out = new ArrayList<>();
        for (OreDeposit.Kind kind : OreDeposit.Kind.values()) {
            scanKind(t, kind, out);
        }
        return out;
    }

    private static int oreAt(Terrain t, OreDeposit.Kind kind, int x, int y) {
        return switch (kind) {
            case FLOOR -> t.floorOre(x, y);
            case WALL -> t.wallOre(x, y);
            case CRUSH -> t.crushOre(x, y);
        };
    }

    private static void scanKind(Terrain t, OreDeposit.Kind kind, List<OreDeposit> out) {
        int w = t.width();
        int h = t.height();
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[Math.max(16, w * h)];

        for (int sx = 0; sx < w; sx++) {
            for (int sy = 0; sy < h; sy++) {
                int start = sx * h + sy;
                if (seen[start] || !t.discovered(sx, sy)) continue;
                int ore = oreAt(t, kind, sx, sy);
                if (ore <= 0) continue;

                List<int[]> tiles = new ArrayList<>();
                int head = 0;
                int tail = 0;
                queue[tail++] = start;
                seen[start] = true;
                while (head < tail) {
                    int cur = queue[head++];
                    int cx = cur / h;
                    int cy = cur % h;
                    tiles.add(new int[]{cx, cy});
                    for (int dx = -GAP; dx <= GAP; dx++) {
                        for (int dy = -GAP; dy <= GAP; dy++) {
                            int nx = cx + dx;
                            int ny = cy + dy;
                            if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                            int idx = nx * h + ny;
                            if (seen[idx] || !t.discovered(nx, ny)) continue;
                            if (oreAt(t, kind, nx, ny) != ore) continue;
                            seen[idx] = true;
                            queue[tail++] = idx;
                        }
                    }
                }

                int[] xs = new int[tiles.size()];
                int[] ys = new int[tiles.size()];
                for (int i = 0; i < xs.length; i++) {
                    xs[i] = tiles.get(i)[0];
                    ys[i] = tiles.get(i)[1];
                }
                out.add(new OreDeposit(ore, kind, xs, ys));
            }
        }
    }
}
