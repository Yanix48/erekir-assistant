package erekirassistant.mining;

/** A connected patch of one ore (tiles closer than the scanner's gap are merged). */
public record OreDeposit(int ore, Kind kind, int[] xs, int[] ys) {
    public enum Kind { FLOOR, WALL, CRUSH }

    public int count() {
        return xs.length;
    }

    public int minX() {
        int v = Integer.MAX_VALUE;
        for (int x : xs) v = Math.min(v, x);
        return v;
    }

    public int maxX() {
        int v = Integer.MIN_VALUE;
        for (int x : xs) v = Math.max(v, x);
        return v;
    }

    public int minY() {
        int v = Integer.MAX_VALUE;
        for (int y : ys) v = Math.min(v, y);
        return v;
    }

    public int maxY() {
        int v = Integer.MIN_VALUE;
        for (int y : ys) v = Math.max(v, y);
        return v;
    }

    public double centerX() {
        double s = 0;
        for (int x : xs) s += x;
        return s / Math.max(1, xs.length);
    }

    public double centerY() {
        double s = 0;
        for (int y : ys) s += y;
        return s / Math.max(1, ys.length);
    }

    /** Minimum Euclidean distance from (tx, ty) to any tile in this deposit. */
    public double minDistanceTo(double tx, double ty) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i < xs.length; i++) {
            double d = Math.hypot(xs[i] - tx, ys[i] - ty);
            if (d < best) best = d;
        }
        return best;
    }

    /** Returns a localized sub-deposit containing tiles within {@code radius} of (tx, ty), or this deposit if none match. */
    public OreDeposit nearTarget(double tx, double ty, double radius) {
        int n = 0;
        for (int i = 0; i < xs.length; i++) {
            if (Math.hypot(xs[i] - tx, ys[i] - ty) <= radius) n++;
        }
        if (n == 0 || n == xs.length) return this;
        int[] nxs = new int[n];
        int[] nys = new int[n];
        int idx = 0;
        for (int i = 0; i < xs.length; i++) {
            if (Math.hypot(xs[i] - tx, ys[i] - ty) <= radius) {
                nxs[idx] = xs[i];
                nys[idx] = ys[i];
                idx++;
            }
        }
        return new OreDeposit(ore, kind, nxs, nys);
    }

    /** Ore tiles of this deposit that still have at least one unclaimed mining target (face-aware for wall/crush). */
    public int freeCount(Terrain t) {
        int n = 0;
        if (kind == Kind.WALL || kind == Kind.CRUSH) {
            final int[] dx = {1, 0, -1, 0};
            final int[] dy = {0, 1, 0, -1};
            for (int i = 0; i < xs.length; i++) {
                int x = xs[i], y = ys[i];
                boolean anyFreeFace = false;
                for (int rot = 0; rot < 4; rot++) {
                    int nx = x - dx[rot];
                    int ny = y - dy[rot];
                    if (t.inBounds(nx, ny) && !t.solid(nx, ny) && !t.claimed(x, y, rot)) {
                        anyFreeFace = true;
                        break;
                    }
                }
                if (anyFreeFace) n++;
            }
            return n;
        }
        for (int i = 0; i < xs.length; i++) {
            if (!t.claimed(xs[i], ys[i])) n++;
        }
        return n;
    }

    /** Total available exposed mining faces (wall/crush) or unclaimed floor tiles. */
    public int freeMiningFaces(Terrain t) {
        int n = 0;
        if (kind == Kind.WALL || kind == Kind.CRUSH) {
            final int[] dx = {1, 0, -1, 0};
            final int[] dy = {0, 1, 0, -1};
            for (int i = 0; i < xs.length; i++) {
                int x = xs[i], y = ys[i];
                for (int rot = 0; rot < 4; rot++) {
                    int nx = x - dx[rot];
                    int ny = y - dy[rot];
                    if (t.inBounds(nx, ny) && !t.solid(nx, ny) && !t.claimed(x, y, rot)) {
                        n++;
                    }
                }
            }
            return n;
        }
        return freeCount(t);
    }
}
