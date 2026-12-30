package erekirassistant.mining;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Packs as many drills as are worthwhile onto one deposit.
 *
 * <p>Rules that keep it safe and useful:
 * <ul>
 *   <li>A drill only goes where every footprint tile is {@link Terrain#free free} and not reserved - nothing existing is replaced.</li>
 *   <li>Coverage is counted the way Mindustry mines: a floor drill works the <i>dominant</i> ore under it, a beam drill the
 *       first solid tile of each column. Placements whose dominant ore is another resource are rejected.</li>
 *   <li>The open beam corridor of a beam drill is reserved so no later drill or duct can cut the laser.</li>
 *   <li>Every drill keeps a free neighbouring tile that leads to open ground, so an output duct can always leave.</li>
 * </ul>
 */
public final class DrillPacker {
    /** A free neighbour counts as an outlet when at least this many free tiles are reachable from it. */
    static final int OPEN_TILES = 4;

    private DrillPacker() {}

    public record Placed(DrillSpec spec, int x, int y, int rot, int coverage, int ore, double rate) {
        public int footprintMinX() { return x + DrillGeometry.offset(spec.size); }
        public int footprintMinY() { return y + DrillGeometry.offset(spec.size); }
    }

    /** Result of one packing run: the placements and every tile they newly reserve (footprints and beam corridors). */
    public record Packing(List<Placed> placed, Set<Long> reserved) {
        public double totalRate() {
            double s = 0;
            for (Placed p : placed) s += p.rate();
            return s;
        }
    }

    private static final class Cand {
        int x, y, rot, coverage, ore, beamSteps;
        double effectiveCoverage;
        double score;
        final List<Long> footprintTiles = new ArrayList<>();
        final List<Long> tiles = new ArrayList<>();
        final List<Long> minedOreTiles = new ArrayList<>();
    }

    public static Packing pack(
        Terrain t, OreDeposit dep, DrillSpec spec, Set<Long> alreadyReserved,
        int maxCount, int anchorX, int anchorY
    ) {
        if (maxCount <= 0 || !spec.mines(dep.ore()) || !kindMatches(dep.kind(), spec.kind)) {
            return new Packing(List.of(), Set.of());
        }
        if (maxCount >= 2 && (maxCount <= 12 || (spec.kind != DrillSpec.Kind.FLOOR && maxCount <= 30))) {
            List<Cand> initial = collectCandidates(
                t, dep, spec, alreadyReserved, Set.of(), Set.of(), Set.of(), anchorX, anchorY, List.of());
            if (initial.size() >= 2) {
                Packing best = null;
                int bestCov = -1;
                int bestCount = -1;
                double bestScore = -Double.MAX_VALUE;
                List<Cand> seeds = new ArrayList<>();
                Set<Long> seenSeeds = new HashSet<>();
                for (int i = 0; i < Math.min(6, initial.size()); i++) {
                    Cand c = initial.get(i);
                    if (seenSeeds.add(candKey(c.x, c.y, c.rot))) seeds.add(c);
                }
                for (int r = 0; r < 4; r++) {
                    int addedForRot = 0;
                    int addedSteppedBack = 0;
                    for (Cand c : initial) {
                        if (c.rot != r) continue;
                        if (addedForRot < 2 && seenSeeds.add(candKey(c.x, c.y, c.rot))) {
                            seeds.add(c);
                            addedForRot++;
                        } else if (spec.kind == DrillSpec.Kind.BEAM && c.beamSteps > c.coverage
                            && addedSteppedBack < 3 && seenSeeds.add(candKey(c.x, c.y, c.rot))) {
                            // Try stepped-back beam placements so a perpendicular drill can tuck into a corner
                            seeds.add(c);
                            addedSteppedBack++;
                        }
                        if (addedForRot >= 2 && (spec.kind != DrillSpec.Kind.BEAM || addedSteppedBack >= 3)) break;
                    }
                }
                for (Cand first : seeds) {
                    Packing candPack = packGreedy(t, dep, spec, alreadyReserved, maxCount, anchorX, anchorY, first);
                    int cov = 0;
                    for (Placed p : candPack.placed()) cov += p.coverage();
                    int cnt = candPack.placed().size();
                    double sc = first.score;
                    if (cov > bestCov
                        || (cov == bestCov && cnt < bestCount)
                        || (cov == bestCov && cnt == bestCount && sc > bestScore)) {
                        best = candPack;
                        bestCov = cov;
                        bestCount = cnt;
                        bestScore = sc;
                    }
                }
                if (best != null) return best;
            }
        }
        return packGreedy(t, dep, spec, alreadyReserved, maxCount, anchorX, anchorY, null);
    }

    private static List<Cand> collectCandidates(
        Terrain t, OreDeposit dep, DrillSpec spec, Set<Long> res, Set<Long> plannedFootprints,
        Set<Long> plannedMinedOre, Set<Long> rejected, int anchorX, int anchorY, List<Placed> placed
    ) {
        int pad = spec.size + spec.range + 1;
        int x0 = Math.max(0, dep.minX() - pad);
        int y0 = Math.max(0, dep.minY() - pad);
        int x1 = Math.min(t.width() - 1, dep.maxX() + pad);
        int y1 = Math.min(t.height() - 1, dep.maxY() + pad);
        int rots = spec.kind == DrillSpec.Kind.FLOOR ? 1 : 4;

        List<Cand> cands = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int rot = 0; rot < rots; rot++) {
                    if (rejected.contains(candKey(x, y, rot))) continue;
                    Cand c = evaluate(t, dep, spec, res, plannedFootprints, plannedMinedOre, x, y, rot, anchorX, anchorY, placed);
                    if (c != null) cands.add(c);
                }
            }
        }
        cands.sort(Comparator
            .comparingDouble((Cand c) -> -c.score)
            .thenComparingInt(c -> c.x).thenComparingInt(c -> c.y).thenComparingInt(c -> c.rot));
        return cands;
    }

    private static Packing packGreedy(
        Terrain t, OreDeposit dep, DrillSpec spec, Set<Long> alreadyReserved,
        int maxCount, int anchorX, int anchorY, Cand forcedFirst
    ) {
        Set<Long> res = new HashSet<>(alreadyReserved);
        Set<Long> plannedFootprints = new HashSet<>();
        Set<Long> plannedMinedOre = new HashSet<>();
        Set<Long> added = new HashSet<>();
        List<Placed> placed = new ArrayList<>();
        Set<Long> rejected = new HashSet<>();

        while (placed.size() < maxCount) {
            List<Cand> cands;
            if (placed.isEmpty() && forcedFirst != null) {
                cands = List.of(forcedFirst);
            } else {
                cands = collectCandidates(
                    t, dep, spec, res, plannedFootprints, plannedMinedOre, rejected, anchorX, anchorY, placed);
            }
            if (cands.isEmpty()) break;

            boolean accepted = false;
            for (Cand c : cands) {
                if (!placed.isEmpty() && spec.kind == DrillSpec.Kind.FLOOR && spec.size >= 2 && c.coverage < 2) continue;
                List<Long> fresh = new ArrayList<>();
                for (long k : c.tiles) {
                    if (res.add(k)) fresh.add(k);
                }
                List<Long> freshFp = new ArrayList<>();
                for (long k : c.footprintTiles) {
                    if (plannedFootprints.add(k)) freshFp.add(k);
                }
                List<Long> freshOre = new ArrayList<>();
                for (long k : c.minedOreTiles) {
                    if (plannedMinedOre.add(k)) freshOre.add(k);
                }
                double rateCov = (spec.kind == DrillSpec.Kind.CRUSH && c.effectiveCoverage > 0.0)
                    ? c.effectiveCoverage : c.coverage;
                double effectiveRate = DrillSpec.effectiveRatePerSec(spec.name, spec.rate(c.ore), rateCov, false);
                Placed p = new Placed(spec, c.x, c.y, c.rot, c.coverage, c.ore, effectiveRate);
                placed.add(p);
                if (allHaveOutlet(t, placed, res)) {
                    added.addAll(fresh);
                    accepted = true;
                    break;
                }
                placed.remove(placed.size() - 1);
                res.removeAll(fresh);
                plannedFootprints.removeAll(freshFp);
                plannedMinedOre.removeAll(freshOre);
                rejected.add(candKey(c.x, c.y, c.rot));
            }
            if (!accepted) break;
        }
        return new Packing(placed, added);
    }

    private static boolean kindMatches(OreDeposit.Kind dep, DrillSpec.Kind spec) {
        return (dep == OreDeposit.Kind.FLOOR && spec == DrillSpec.Kind.FLOOR)
            || (dep == OreDeposit.Kind.WALL && spec == DrillSpec.Kind.BEAM)
            || (dep == OreDeposit.Kind.CRUSH && spec == DrillSpec.Kind.CRUSH);
    }

    private static long candKey(int x, int y, int rot) {
        return Terrain.packFace(x, y, rot);
    }

    private static Cand evaluate(
        Terrain t, OreDeposit dep, DrillSpec spec, Set<Long> res, Set<Long> plannedFootprints,
        Set<Long> plannedMinedOre, int x, int y, int rot, int anchorX, int anchorY, List<Placed> placed
    ) {
        int size = spec.size;
        int off = DrillGeometry.offset(size);
        Cand cand = new Cand();
        cand.x = x;
        cand.y = y;
        cand.rot = rot;

        Map<Integer, Integer> counts = new HashMap<>();
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                int tx = x + off + dx;
                int ty = y + off + dy;
                if (!t.inBounds(tx, ty) || !t.discovered(tx, ty) || !t.free(tx, ty)) return null;
                long k = Terrain.pack(tx, ty);
                if (res.contains(k)) return null;
                cand.footprintTiles.add(k);
                cand.tiles.add(k);
                if (spec.kind == DrillSpec.Kind.FLOOR) {
                    int ore = t.floorOre(tx, ty);
                    if (ore > 0 && spec.mines(ore) && !t.claimed(tx, ty) && !plannedMinedOre.contains(k)) {
                        counts.merge(ore, 1, Integer::sum);
                        cand.minedOreTiles.add(k);
                    }
                }
            }
        }

        int beamSteps = 0;
        double crushYieldSum = 0.0;
        int cornerWalls = 0;
        if (spec.kind != DrillSpec.Kind.FLOOR) {
            for (int i = 0; i < size; i++) {
                int ox = DrillGeometry.originX(x, size, rot, i);
                int oy = DrillGeometry.originY(y, size, rot, i);
                List<Long> corridor = new ArrayList<>();
                boolean hit = false;
                for (int step = 1; step <= spec.range; step++) {
                    int wx = ox + DrillGeometry.DX[rot] * step;
                    int wy = oy + DrillGeometry.DY[rot] * step;
                    if (!t.inBounds(wx, wy)) break;
                    long wk = Terrain.pack(wx, wy);
                    if (plannedFootprints.contains(wk)) break; // another planned drill footprint blocks the beam
                    if (t.solid(wx, wy)) {
                        int ore = spec.kind == DrillSpec.Kind.BEAM ? t.wallOre(wx, wy) : t.crushOre(wx, wy);
                        long faceKey = Terrain.packFace(wx, wy, rot);
                        if (ore > 0 && spec.mines(ore) && !t.claimed(wx, wy, rot) && !plannedMinedOre.contains(faceKey)) {
                            counts.merge(ore, 1, Integer::sum);
                            cand.minedOreTiles.add(faceKey);
                            if (spec.kind == DrillSpec.Kind.CRUSH) {
                                crushYieldSum += Math.max(0.1, t.crushEfficiency(wx, wy));
                            }
                            if (spec.kind == DrillSpec.Kind.BEAM) {
                                int px = DrillGeometry.DY[rot];
                                int py = DrillGeometry.DX[rot];
                                boolean sideFreeA = t.inBounds(wx + px, wy + py) && t.free(wx + px, wy + py);
                                boolean sideFreeB = t.inBounds(wx - px, wy - py) && t.free(wx - px, wy - py);
                                if (sideFreeA || sideFreeB) cornerWalls++;
                            }
                            beamSteps += step;
                            hit = true;
                        }
                        break;
                    }
                    corridor.add(wk);
                }
                // Reserve the open gap only for columns that actually reach ore, so unused columns do not waste space.
                if (hit) cand.tiles.addAll(corridor);
            }
        }

        int dom = dominant(counts, spec);
        if (dom <= 0 || dom != dep.ore()) return null;
        cand.ore = dom;
        cand.coverage = counts.get(dom);
        if (cand.coverage < spec.minCoverage) return null;

        // For liquid-cooled floor drills (ImpactDrill / EruptionDrill), reserve 1 tile gap between drills
        // so cooling pipes and output ducts never block each other's exit.
        if (spec.kind == DrillSpec.Kind.FLOOR && spec.requiresLiquid) {
            for (Placed p : placed) {
                if (Math.max(Math.abs(p.x() - x), Math.abs(p.y() - y)) < size + 1) {
                    return null;
                }
            }
        }

        double dist = Math.hypot(x - anchorX, y - anchorY);
        int flushNeighbours = 0;
        int gapOnePenalties = 0;
        boolean aligned = false;
        for (Placed p : placed) {
            int dx = Math.abs(p.x() - x);
            int dy = Math.abs(p.y() - y);
            if (dx <= size && dy <= size) {
                flushNeighbours++;
                if (p.x() == x || p.y() == y) aligned = true;
            } else if (spec.kind != DrillSpec.Kind.FLOOR
                && ((dx == size + 1 && dy <= size) || (dy == size + 1 && dx <= size))) {
                gapOnePenalties++;
            }
        }
        cand.beamSteps = beamSteps;
        cand.effectiveCoverage = crushYieldSum;
        double qualityCov = (spec.kind == DrillSpec.Kind.CRUSH && crushYieldSum > 0.0)
            ? crushYieldSum : cand.coverage;
        cand.score = qualityCov * 1000.0 - beamSteps * 1.2 - dist * 0.5
            + Math.min(flushNeighbours, 2) * 18.0 + (aligned ? 24.0 : 0.0)
            + Math.min(cornerWalls, 2) * 32.0 - gapOnePenalties * 16.0;
        return cand;
    }

    /** Mindustry's rule: non-low-priority ores first, then the larger count, then the higher item id. */
    static int dominant(Map<Integer, Integer> counts, DrillSpec spec) {
        int best = 0;
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            int ore = e.getKey();
            if (best == 0) { best = ore; continue; }
            boolean lowA = spec.lowPriority(ore);
            boolean lowB = spec.lowPriority(best);
            if (lowA != lowB) {
                if (!lowA) best = ore;
                continue;
            }
            int ca = e.getValue();
            int cb = counts.get(best);
            if (ca != cb) {
                if (ca > cb) best = ore;
                continue;
            }
            if (ore > best) best = ore;
        }
        return best;
    }

    private static boolean allHaveOutlet(Terrain t, List<Placed> placed, Set<Long> res) {
        for (Placed p : placed) {
            if (!hasOutlet(t, p, res)) return false;
        }
        return true;
    }

    private static boolean hasOutlet(Terrain t, Placed p, Set<Long> res) {
        int size = p.spec().size;
        int minX = p.footprintMinX();
        int minY = p.footprintMinY();
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;
        for (int x = minX; x <= maxX; x++) {
            if (openFrom(t, x, minY - 1, res) || openFrom(t, x, maxY + 1, res)) return true;
        }
        for (int y = minY; y <= maxY; y++) {
            if (openFrom(t, minX - 1, y, res) || openFrom(t, maxX + 1, y, res)) return true;
        }
        return false;
    }

    private static boolean usable(Terrain t, int x, int y, Set<Long> res) {
        return t.inBounds(x, y) && t.discovered(x, y) && t.free(x, y) && !res.contains(Terrain.pack(x, y));
    }

    private static boolean openFrom(Terrain t, int sx, int sy, Set<Long> res) {
        if (!usable(t, sx, sy, res)) return false;
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[]{sx, sy});
        seen.add(Terrain.pack(sx, sy));
        while (!queue.isEmpty()) {
            if (seen.size() >= OPEN_TILES) return true;
            int[] c = queue.poll();
            for (int d = 0; d < 4; d++) {
                int nx = c[0] + DrillGeometry.DX[d];
                int ny = c[1] + DrillGeometry.DY[d];
                if (!usable(t, nx, ny, res)) continue;
                if (seen.add(Terrain.pack(nx, ny))) queue.add(new int[]{nx, ny});
            }
        }
        return seen.size() >= OPEN_TILES;
    }
}
