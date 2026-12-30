package erekirassistant.mining;

import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.meta.Attribute;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Scans map tiles for distinct, unmined floor and wall ore clusters. Never changes the world. */
public final class OreScanner {
    private static final int SEARCH_RADIUS = 4;
    private static final int CLUSTER_SEPARATION = 3;
    private static final int MAX_RESULTS = 40;
    private static final long CACHE_TTL_MS = 3000L;

    private static List<OreCandidate> cachedScan;
    private static long cachedAtMs;
    private static Team cachedTeam;
    private static int cachedBuildings;

    private OreScanner() {}

    public static void invalidateCache() {
        cachedScan = null;
        cachedAtMs = 0L;
    }

    public static List<OreCandidate> scan() {
        if (Vars.world == null || Vars.player == null) return List.of();

        Team team = Vars.player.team();
        int bCount = (team != null && team.data() != null && team.data().buildings != null)
            ? team.data().buildings.size : -1;
        long now = System.currentTimeMillis();
        if (cachedScan != null && cachedTeam == team && cachedBuildings == bCount
            && (now - cachedAtMs) <= CACHE_TTL_MS) {
            return cachedScan;
        }
        Set<Long> minedWallTiles = new HashSet<>();
        Set<Long> minedFloorTiles = new HashSet<>();
        collectMinedTiles(team, minedWallTiles, minedFloorTiles);

        List<OreCandidate> raw = new ArrayList<>();
        int width = Vars.world.width();
        int height = Vars.world.height();

        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                Tile tile = Vars.world.tile(x, y);
                if (tile == null) continue;

                long key = GridPathfinder.pack(x, y);

                if ((tile.block() == Blocks.air || tile.block().alwaysReplace) && tile.drop() != null) {
                    if (!minedFloorTiles.contains(key)) {
                        raw.add(makeCandidate(tile.drop(), x, y, tile, false));
                    }
                }

                Item wallItem = tile.wallDrop();
                if (wallItem == null && tile.solid() && tile.block().attributes.get(Attribute.sand) > 0f) {
                    wallItem = Items.sand;
                }
                if (wallItem != null && !minedWallTiles.contains(key)) {
                    raw.add(makeCandidate(wallItem, x, y, tile, true));
                }
            }
        }

        List<OreCandidate> result = clusterCandidates(raw, CLUSTER_SEPARATION, MAX_RESULTS);
        cachedScan = result;
        cachedAtMs = System.currentTimeMillis();
        cachedTeam = team;
        cachedBuildings = bCount;
        return result;
    }

    /** Computes exact wall & floor tiles currently mined by existing team drills/bores (including BeamDrill laser reach). */
    public static void collectMinedTiles(Team team, Set<Long> minedWallTiles, Set<Long> minedFloorTiles) {
        if (Vars.world == null || team == null || team.data() == null) return;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;

            if (b.block instanceof BeamDrill bd) {
                int bx = b.tileX();
                int by = b.tileY();
                int rot = b.rotation & 3;
                Point2 dir = Geometry.d4(rot);
                int off = -(bd.size - 1) / 2;
                for (int i = 0; i < bd.size; i++) {
                    int sx = bx + (dir.x == 0 ? off + i : (dir.x > 0 ? off + bd.size - 1 : off));
                    int sy = by + (dir.y == 0 ? off + i : (dir.y > 0 ? off + bd.size - 1 : off));
                    for (int step = 1; step <= bd.range; step++) {
                        int tx = sx + dir.x * step;
                        int ty = sy + dir.y * step;
                        Tile t = Vars.world.tile(tx, ty);
                        if (t == null) break;
                        if (t.block() != Blocks.air && t.solid()) {
                            minedWallTiles.add(GridPathfinder.pack(tx, ty));
                            break;
                        }
                    }
                }
            } else if (b.block instanceof WallCrafter wc) {
                int bx = b.tileX();
                int by = b.tileY();
                int rot = b.rotation & 3;
                Point2 dir = Geometry.d4(rot);
                int off = -(wc.size - 1) / 2;
                for (int i = 0; i < wc.size; i++) {
                    int tx = bx + (dir.x == 0 ? off + i : (dir.x > 0 ? off + wc.size : off - 1));
                    int ty = by + (dir.y == 0 ? off + i : (dir.y > 0 ? off + wc.size : off - 1));
                    minedWallTiles.add(GridPathfinder.pack(tx, ty));
                }
            } else if (b.block instanceof Drill d) {
                int bx = b.tileX();
                int by = b.tileY();
                int off = -(d.size - 1) / 2;
                for (int dx = -1; dx <= d.size; dx++) {
                    for (int dy = -1; dy <= d.size; dy++) {
                        minedFloorTiles.add(GridPathfinder.pack(bx + off + dx, by + off + dy));
                    }
                }
            }
        }
    }

    /**
     * Computes exact wall faces ({@link Terrain#packFace(int, int, int)}) and floor tiles currently mined
     * by existing team drills/bores. Using faces allows perpendicular drills to mine different exposed sides
     * of the same corner ore wall block simultaneously, matching Mindustry's actual BeamDrill/WallCrafter rules.
     */
    public static void collectMinedFaces(Team team, Set<Long> minedWallFaces, Set<Long> minedFloorTiles) {
        if (Vars.world == null || team == null || team.data() == null) return;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;

            if (b.block instanceof BeamDrill bd) {
                int bx = b.tileX();
                int by = b.tileY();
                int rot = b.rotation & 3;
                Point2 dir = Geometry.d4(rot);
                int off = -(bd.size - 1) / 2;
                for (int i = 0; i < bd.size; i++) {
                    int sx = bx + (dir.x == 0 ? off + i : (dir.x > 0 ? off + bd.size - 1 : off));
                    int sy = by + (dir.y == 0 ? off + i : (dir.y > 0 ? off + bd.size - 1 : off));
                    for (int step = 1; step <= bd.range; step++) {
                        int tx = sx + dir.x * step;
                        int ty = sy + dir.y * step;
                        Tile t = Vars.world.tile(tx, ty);
                        if (t == null) break;
                        if (t.block() != Blocks.air && t.solid()) {
                            minedWallFaces.add(Terrain.packFace(tx, ty, rot));
                            break;
                        }
                    }
                }
            } else if (b.block instanceof WallCrafter wc) {
                int bx = b.tileX();
                int by = b.tileY();
                int rot = b.rotation & 3;
                Point2 dir = Geometry.d4(rot);
                int off = -(wc.size - 1) / 2;
                for (int i = 0; i < wc.size; i++) {
                    int tx = bx + (dir.x == 0 ? off + i : (dir.x > 0 ? off + wc.size : off - 1));
                    int ty = by + (dir.y == 0 ? off + i : (dir.y > 0 ? off + wc.size : off - 1));
                    if (Vars.world.tile(tx, ty) != null) minedWallFaces.add(Terrain.packFace(tx, ty, rot));
                }
            } else if (b.block instanceof Drill d) {
                int bx = b.tileX();
                int by = b.tileY();
                int off = -(d.size - 1) / 2;
                for (int dx = -1; dx <= d.size; dx++) {
                    for (int dy = -1; dy <= d.size; dy++) {
                        minedFloorTiles.add(GridPathfinder.pack(bx + off + dx, by + off + dy));
                    }
                }
            }
        }
    }

    /** Filters and sorts raw ore candidates into spatially separated clusters (testable without world). */
    public static List<OreCandidate> clusterCandidates(
        List<OreCandidate> rawInput, int minSeparation, int maxResults
    ) {
        if (rawInput == null || rawInput.isEmpty()) return List.of();
        List<OreCandidate> raw = new ArrayList<>(rawInput);
        raw.sort(Comparator.comparingDouble(OreScanner::score).reversed());

        List<OreCandidate> clusters = new ArrayList<>();
        for (OreCandidate cand : raw) {
            boolean nearExisting = false;
            for (OreCandidate kept : clusters) {
                if (kept.item() == cand.item() && kept.wallOre() == cand.wallOre()) {
                    double d = Math.hypot(kept.tileX() - cand.tileX(), kept.tileY() - cand.tileY());
                    if (d < minSeparation) {
                        nearExisting = true;
                        break;
                    }
                }
            }
            if (!nearExisting) {
                clusters.add(cand);
                if (clusters.size() >= maxResults) break;
            }
        }
        return List.copyOf(clusters);
    }

    private static OreCandidate makeCandidate(Item item, int x, int y, Tile tile, boolean wallOre) {
        int density = countNearby(item, x, y, wallOre);
        CoreBuild core = Vars.player != null && Vars.player.team() != null ? Vars.player.team().core() : null;
        float refX = core != null ? core.x : (Vars.player != null ? Vars.player.x : 0f);
        float refY = core != null ? core.y : (Vars.player != null ? Vars.player.y : 0f);
        float distance = (float)Math.hypot(tile.worldx() - refX, tile.worldy() - refY);
        return new OreCandidate(item, x, y, density, distance, wallOre);
    }

    private static int countNearby(Item item, int centerX, int centerY, boolean wallOre) {
        int count = 0;
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dy = -SEARCH_RADIUS; dy <= SEARCH_RADIUS; dy++) {
                Tile nearby = Vars.world.tile(centerX + dx, centerY + dy);
                if (nearby == null) continue;
                if (wallOre) {
                    Item wi = nearby.wallDrop();
                    if (wi == null && nearby.solid() && nearby.block().attributes.get(Attribute.sand) > 0f) {
                        wi = Items.sand;
                    }
                    if (wi == item) count++;
                } else {
                    if ((nearby.block() == Blocks.air || nearby.block().alwaysReplace) && nearby.drop() == item) count++;
                }
            }
        }
        return count;
    }

    private static double score(OreCandidate candidate) {
        return candidate.nearbyTiles() / (1.0 + candidate.distance() / 90f);
    }
}
