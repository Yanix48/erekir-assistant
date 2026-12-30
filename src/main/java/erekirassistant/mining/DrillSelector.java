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
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.meta.Attribute;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Selects an unlocked, buildable drill/bore and finds a valid placement with clearance from existing setups. */
public final class DrillSelector {
    private DrillSelector() {}

    public record Placement(Block block, int tileX, int tileY, int rotation, int oreCoverage) {}

    public record OccupiedRect(int minX, int minY, int maxX, int maxY) {
        public static OccupiedRect of(int centerX, int centerY, int size) {
            int offset = -(size - 1) / 2;
            int minX = centerX + offset;
            int minY = centerY + offset;
            return new OccupiedRect(minX, minY, minX + size - 1, minY + size - 1);
        }

        public boolean overlaps(OccupiedRect other) {
            return minX <= other.maxX && maxX >= other.minX && minY <= other.maxY && maxY >= other.minY;
        }
    }

    public static Placement select(OreCandidate candidate, Team team, List<OccupiedRect> occupied) {
        return select(candidate, team, occupied, Set.of(), Set.of());
    }

    public static Placement select(
        OreCandidate candidate,
        Team team,
        List<OccupiedRect> occupied,
        Set<Long> plannedWallTiles,
        Set<Long> plannedFloorTiles
    ) {
        if (Vars.world == null || team == null) return null;

        Set<Long> minedWallTiles = new HashSet<>(plannedWallTiles);
        Set<Long> minedFloorTiles = new HashSet<>(plannedFloorTiles);
        OreScanner.collectMinedFaces(team, minedWallTiles, minedFloorTiles);

        List<Block> options = candidateBlocks(candidate.item(), candidate.wallOre());
        for (Block block : options) {
            if (!isAvailable(block, candidate.item(), candidate.wallOre())) continue;

            Placement placement = candidate.wallOre()
                ? findWallPlacement(block, candidate, team, occupied, minedWallTiles)
                : findFloorPlacement(block, candidate, team, occupied, minedFloorTiles);

            if (placement != null) return placement;
        }
        return null;
    }

    private static List<Block> candidateBlocks(Item item, boolean wallOre) {
        List<Block> list = new ArrayList<>();
        if (wallOre) {
            if (item == Items.sand) {
                list.add(Blocks.largeCliffCrusher);
                list.add(Blocks.cliffCrusher);
            } else if (item == Items.beryllium || item == Items.graphite) {
                list.add(Blocks.plasmaBore);
                list.add(Blocks.largePlasmaBore);
            } else {
                list.add(Blocks.largePlasmaBore);
                list.add(Blocks.plasmaBore);
            }
        } else {
            list.add(Blocks.impactDrill);
            list.add(Blocks.eruptionDrill);
        }
        return list;
    }

    private static boolean isAvailable(Block block, Item item, boolean wallOre) {
        if (block == null) return false;
        if (!block.unlockedNow()) return false;
        if (!block.environmentBuildable()) return false;
        if (Vars.state != null && Vars.state.rules != null && Vars.state.rules.bannedBlocks.contains(block)) {
            return false;
        }
        if (!wallOre && block instanceof Drill drill) {
            return drill.tier >= item.hardness
                && (drill.blockedItems == null || !drill.blockedItems.contains(item));
        }
        if (wallOre && block instanceof BeamDrill beamDrill) {
            return beamDrill.tier >= item.hardness
                && (beamDrill.blockedItems == null || !beamDrill.blockedItems.contains(item));
        }
        return true;
    }

    private static Placement findFloorPlacement(
        Block block, OreCandidate candidate, Team team, List<OccupiedRect> occupied, Set<Long> minedFloorTiles
    ) {
        int bestX = 0;
        int bestY = 0;
        int bestCoverage = 0;
        double bestDist = Double.MAX_VALUE;
        int radius = 5;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                int tx = candidate.tileX() + dx;
                int ty = candidate.tileY() + dy;
                if (!FogHelper.isDiscovered(team, tx, ty) || !erekirassistant.safety.SafeBuild.canPlace(block, team, tx, ty, 0)) continue;

                OccupiedRect rect = OccupiedRect.of(tx, ty, block.size);
                if (overlapsAny(rect, occupied)) continue;
                if (overlapsTileSet(rect, minedFloorTiles)) continue;
                if (crowdsExistingSetup(rect, team)) continue;

                int coverage = countFloorCoverage(rect, candidate.item());
                if (coverage <= 0) continue;

                double dist = Math.hypot(dx, dy);
                if (coverage > bestCoverage || (coverage == bestCoverage && dist < bestDist)) {
                    bestCoverage = coverage;
                    bestDist = dist;
                    bestX = tx;
                    bestY = ty;
                }
            }
        }

        return bestCoverage > 0 ? new Placement(block, bestX, bestY, 0, bestCoverage) : null;
    }

    private static Placement findWallPlacement(
        Block block, OreCandidate candidate, Team team, List<OccupiedRect> occupied, Set<Long> minedWallTiles
    ) {
        int bestX = 0;
        int bestY = 0;
        int bestRot = 0;
        int bestCoverage = 0;
        int bestBeamDist = Integer.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;
        int radius = 6;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                int tx = candidate.tileX() + dx;
                int ty = candidate.tileY() + dy;
                OccupiedRect rect = OccupiedRect.of(tx, ty, block.size);
                if (overlapsAny(rect, occupied)) continue;
                if (crowdsExistingDrill(rect, team)) continue;

                for (int rot = 0; rot < 4; rot++) {
                    if (!FogHelper.isDiscovered(team, tx, ty) || !erekirassistant.safety.SafeBuild.canPlace(block, team, tx, ty, rot)) continue;
                    int[] covAndDist = evaluateWallCoverage(block, tx, ty, rot, candidate.item(), minedWallTiles, occupied);
                    int coverage = covAndDist[0];
                    int avgBeamDist = covAndDist[1];
                    if (coverage <= 0) continue;

                    double dist = Math.hypot(dx, dy);
                    boolean better = coverage > bestCoverage
                        || (coverage == bestCoverage && avgBeamDist < bestBeamDist)
                        || (coverage == bestCoverage && avgBeamDist == bestBeamDist && dist < bestDist);
                    if (better) {
                        bestCoverage = coverage;
                        bestBeamDist = avgBeamDist;
                        bestDist = dist;
                        bestX = tx;
                        bestY = ty;
                        bestRot = rot;
                    }
                }
            }
        }

        return bestCoverage > 0 ? new Placement(block, bestX, bestY, bestRot, bestCoverage) : null;
    }

    private static int[] evaluateWallCoverage(
        Block block, int tx, int ty, int rot, Item targetItem, Set<Long> minedWallTiles, List<OccupiedRect> occupied
    ) {
        Point2 dir = Geometry.d4(rot);
        int off = -(block.size - 1) / 2;
        int range = (block instanceof BeamDrill bd) ? bd.range : 1;
        int coverage = 0;
        int distSum = 0;

        for (int i = 0; i < block.size; i++) {
            int sx = tx + (dir.x == 0 ? off + i : (dir.x > 0 ? off + block.size - 1 : off));
            int sy = ty + (dir.y == 0 ? off + i : (dir.y > 0 ? off + block.size - 1 : off));

            for (int step = 1; step <= range; step++) {
                int wx = sx + dir.x * step;
                int wy = sy + dir.y * step;
                if (containsTile(occupied, wx, wy)) break;
                Tile t = Vars.world.tile(wx, wy);
                if (t == null) break;
                if (t.build != null) break;
                if (t.block() != Blocks.air && t.solid()) {
                    if (minedWallTiles.contains(Terrain.packFace(wx, wy, rot))) {
                        break;
                    }
                    Item wi = t.wallDrop();
                    if (wi == null && block instanceof WallCrafter && t.block().attributes.get(Attribute.sand) > 0f) {
                        wi = Items.sand;
                    }
                    if (wi == targetItem) {
                        coverage++;
                        distSum += step;
                    }
                    break;
                }
            }
        }
        return new int[]{coverage, coverage > 0 ? distSum : Integer.MAX_VALUE};
    }

    public static void markPlannedTargets(Placement placement, Set<Long> plannedWallTiles, Set<Long> plannedFloorTiles) {
        if (placement == null || Vars.world == null) return;
        Block block = placement.block();
        if (block instanceof BeamDrill bd) {
            Point2 dir = Geometry.d4(placement.rotation() & 3);
            int off = -(bd.size - 1) / 2;
            for (int i = 0; i < bd.size; i++) {
                int sx = placement.tileX() + (dir.x == 0 ? off + i : (dir.x > 0 ? off + bd.size - 1 : off));
                int sy = placement.tileY() + (dir.y == 0 ? off + i : (dir.y > 0 ? off + bd.size - 1 : off));
                for (int step = 1; step <= bd.range; step++) {
                    int wx = sx + dir.x * step;
                    int wy = sy + dir.y * step;
                    Tile t = Vars.world.tile(wx, wy);
                    if (t == null) break;
                    if (t.block() != Blocks.air && t.solid()) {
                        plannedWallTiles.add(Terrain.packFace(wx, wy, placement.rotation() & 3));
                        break;
                    }
                }
            }
        } else if (block instanceof WallCrafter wc) {
            Point2 dir = Geometry.d4(placement.rotation() & 3);
            int off = -(wc.size - 1) / 2;
            for (int i = 0; i < wc.size; i++) {
                int tx = placement.tileX() + (dir.x == 0 ? off + i : (dir.x > 0 ? off + wc.size : off - 1));
                int ty = placement.tileY() + (dir.y == 0 ? off + i : (dir.y > 0 ? off + wc.size : off - 1));
                if (Vars.world.tile(tx, ty) != null) plannedWallTiles.add(Terrain.packFace(tx, ty, placement.rotation() & 3));
            }
        } else if (block instanceof Drill d) {
            int off = -(d.size - 1) / 2;
            for (int dx = -1; dx <= d.size; dx++) {
                for (int dy = -1; dy <= d.size; dy++) {
                    plannedFloorTiles.add(GridPathfinder.pack(placement.tileX() + off + dx, placement.tileY() + off + dy));
                }
            }
        }
    }

    /** Reserves the open laser beam gap in front of a BeamDrill so ducts/nodes never block its beam. */
    public static void markBeamClearance(Placement placement, Set<Long> occupiedTiles) {
        if (placement == null || Vars.world == null || !(placement.block() instanceof BeamDrill bd)) return;
        Point2 dir = Geometry.d4(placement.rotation() & 3);
        int off = -(bd.size - 1) / 2;
        for (int i = 0; i < bd.size; i++) {
            int sx = placement.tileX() + (dir.x == 0 ? off + i : (dir.x > 0 ? off + bd.size - 1 : off));
            int sy = placement.tileY() + (dir.y == 0 ? off + i : (dir.y > 0 ? off + bd.size - 1 : off));
            for (int step = 1; step <= bd.range; step++) {
                int wx = sx + dir.x * step;
                int wy = sy + dir.y * step;
                Tile t = Vars.world.tile(wx, wy);
                if (t == null) break;
                if (t.block() != Blocks.air && t.solid()) break;
                occupiedTiles.add(GridPathfinder.pack(wx, wy));
            }
        }
    }

    private static boolean containsTile(List<OccupiedRect> occupied, int x, int y) {
        for (OccupiedRect r : occupied) {
            if (x >= r.minX() && x <= r.maxX() && y >= r.minY() && y <= r.maxY()) return true;
        }
        return false;
    }

    private static boolean overlapsTileSet(OccupiedRect rect, Set<Long> tiles) {
        for (int x = rect.minX(); x <= rect.maxX(); x++) {
            for (int y = rect.minY(); y <= rect.maxY(); y++) {
                if (tiles.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    /** Ensures at least a 1-tile buffer around existing floor drills and ducts so player setups are never blocked. */
    private static boolean crowdsExistingDrill(OccupiedRect rect, Team team) {
        for (int x = rect.minX() - 1; x <= rect.maxX() + 1; x++) {
            for (int y = rect.minY() - 1; y <= rect.maxY() + 1; y++) {
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null) continue;
                Building b = t.build;
                if (b.team != team) continue;
                if (b.block instanceof Drill || b.block instanceof BeamDrill || b.block instanceof WallCrafter) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean crowdsExistingSetup(OccupiedRect rect, Team team) {
        for (int x = rect.minX() - 1; x <= rect.maxX() + 1; x++) {
            for (int y = rect.minY() - 1; y <= rect.maxY() + 1; y++) {
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null) continue;
                Building b = t.build;
                if (b.team != team) continue;

                if (b.block instanceof Drill
                    || b.block instanceof Duct
                    || b.block instanceof DuctRouter
                    || b.block instanceof DirectionBridge) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean overlapsAny(OccupiedRect rect, List<OccupiedRect> occupied) {
        for (OccupiedRect other : occupied) {
            if (rect.overlaps(other)) return true;
        }
        return false;
    }

    private static int countFloorCoverage(OccupiedRect rect, Item item) {
        java.util.Map<Item, Integer> counts = new java.util.HashMap<>();
        for (int x = rect.minX(); x <= rect.maxX(); x++) {
            for (int y = rect.minY(); y <= rect.maxY(); y++) {
                Tile t = Vars.world.tile(x, y);
                if (t != null && (t.block() == Blocks.air || t.block().alwaysReplace) && t.drop() != null) {
                    counts.merge(t.drop(), 1, Integer::sum);
                }
            }
        }
        int targetCount = counts.getOrDefault(item, 0);
        if (targetCount <= 0) return 0;
        // Mindustry Drill/BurstDrill only mines the single dominantItem (highest count, tie-broken by highest item.id)
        for (var entry : counts.entrySet()) {
            Item other = entry.getKey();
            int otherCount = entry.getValue();
            if (other == item) continue;
            if (!other.lowPriority && item.lowPriority) return 0;
            if (other.lowPriority && !item.lowPriority) continue;
            if (otherCount > targetCount || (otherCount == targetCount && other.id > item.id)) {
                return 0;
            }
        }
        return targetCount;
    }
}
