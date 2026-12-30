package erekirassistant.safety;

import erekirassistant.planning.PlanStep;
import erekirassistant.planning.ReplacePolicy;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.payloads.PayloadBlock;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.WallCrafter;

import java.util.HashSet;
import java.util.Set;

/**
 * "Never destroy what the player built."
 *
 * <p>Every planner asks {@link #canPlace} instead of raw {@code Build.validPlace}, requiring
 * completely empty ground and keeping clear of zones that existing buildings depend on
 * (the open laser corridor of a beam drill, the exit side of a unit factory).
 * Deliberate replacements require an explicit {@link ReplacePolicy} and an unchanged original block.
 */
public final class SafeBuild {
    public enum LayoutSpacing {
        COMPACT(0),
        STANDARD_GAP_1(1),
        CORRIDOR_GAP_2(2);

        public final int bufferTiles;
        LayoutSpacing(int bufferTiles) { this.bufferTiles = bufferTiles; }
    }

    /** @deprecated Use {@link ReplacePolicy} on {@link PlanStep} instead of string prefixes. */
    @Deprecated
    public static final String REPLACE_MARK = "Апгрейд";

    private static final long CACHE_MS = 1500L;
    private static Set<Long> cache;
    private static Team cacheTeam;
    private static int cacheCount = -1;
    private static long cacheAt;

    private SafeBuild() {}

    public static long pack(int x, int y) {
        return (((long) x) << 32) | (y & 0xffffffffL);
    }

    public static void invalidate() {
        cache = null;
    }

    /**
     * Checks whether a planned replacement is explicitly permitted by {@link ReplacePolicy}
     * and whether the original block on the tile has remained unchanged since planning.
     */
    public static boolean isReplacementAllowed(PlanStep step, Team team) {
        if (step == null || team == null || Vars.world == null) return false;
        ReplacePolicy policy = step.replacePolicy();
        if (policy == null || policy == ReplacePolicy.NONE) return false;

        Tile tile = Vars.world.tile(step.x(), step.y());
        if (tile == null) return false;

        Building b = tile.build;
        String actualName = (b != null && b.block != null)
            ? b.block.name
            : (tile.block() != null ? tile.block().name : null);

        if (step.expectedOriginalBlock() != null && !step.expectedOriginalBlock().isBlank()) {
            if (!step.expectedOriginalBlock().equals(actualName)) {
                return false;
            }
        }

        return switch (policy) {
            case NONE -> false;
            case REPLACE_OWN_DUCT -> b != null && b.team == team
                && (b.block instanceof Duct || b.block instanceof DuctBridge || b.block instanceof DuctRouter
                    || b.block == Blocks.surgeConveyor || b.block == Blocks.surgeRouter);
            case REPLACE_OWN_CONDUIT -> b != null && b.team == team
                && (b.block instanceof Conduit || b.block instanceof LiquidBridge
                    || b.block instanceof DirectionLiquidBridge || b.block instanceof LiquidRouter);
            case UPGRADE_OWN_DRILL -> b != null && b.team == team
                && (b.block instanceof Drill || b.block instanceof BeamDrill || b.block instanceof WallCrafter);
            case RECLAIM_DERELICT -> b != null && b.team == Team.derelict;
            case CAPTURE_ALLOWED_TARGET -> b == null || b.team == Team.derelict || (b.block != null && b.block.alwaysReplace);
        };
    }

    /** Pure overload for unit testing replacement policy and original-block stability without Vars.world. */
    public static boolean isReplacementAllowed(
        ReplacePolicy policy,
        String expectedOriginalBlock,
        String actualBlockName,
        boolean sameTeam,
        boolean isDerelict
    ) {
        if (policy == null || policy == ReplacePolicy.NONE) return false;
        if (expectedOriginalBlock != null && !expectedOriginalBlock.isBlank()) {
            if (!expectedOriginalBlock.equals(actualBlockName)) return false;
        }
        return switch (policy) {
            case NONE -> false;
            case REPLACE_OWN_DUCT -> sameTeam && actualBlockName != null
                && (actualBlockName.contains("duct")
                    || actualBlockName.contains("surge-conveyor")
                    || actualBlockName.contains("surge-router"));
            case REPLACE_OWN_CONDUIT -> sameTeam && actualBlockName != null
                && (actualBlockName.equals("conduit")
                    || actualBlockName.equals("pulse-conduit")
                    || actualBlockName.equals("plated-conduit")
                    || actualBlockName.equals("reinforced-conduit")
                    || actualBlockName.equals("bridge-conduit")
                    || actualBlockName.equals("phase-conduit")
                    || actualBlockName.equals("reinforced-bridge-conduit")
                    || actualBlockName.equals("liquid-router")
                    || actualBlockName.equals("reinforced-liquid-router"));
            case UPGRADE_OWN_DRILL -> sameTeam && actualBlockName != null
                && (actualBlockName.contains("drill") || actualBlockName.contains("bore") || actualBlockName.contains("crusher"));
            case RECLAIM_DERELICT -> isDerelict;
            case CAPTURE_ALLOWED_TARGET -> isDerelict;
        };
    }

    /** One tile holds no building (of any team, including construction sites) and is buildable ground. */
    public static boolean tileFree(int x, int y) {
        if (Vars.world == null) return false;
        Tile t = Vars.world.tile(x, y);
        if (t == null || t.build != null) return false;
        Block b = t.block();
        if (b != Blocks.air && !b.alwaysReplace) return false;
        return t.floor() != null && t.floor().placeableOn && !t.floor().isDeep();
    }

    public static boolean canPlace(Block block, Team team, int x, int y, int rotation) {
        return canPlace(block, team, x, y, rotation, null);
    }

    /**
     * True when {@code block} fits on completely empty ground, does not touch a protected zone, is not in
     * {@code reserved} and passes Mindustry's own placement rules (ignoring units that may move away).
     */
    public static boolean canPlace(Block block, Team team, int x, int y, int rotation, Set<Long> reserved) {
        if (block == null || Vars.world == null || team == null) return false;
        Set<Long> prot = protectedTiles(team);
        int off = block.sizeOffset;
        for (int dx = 0; dx < block.size; dx++) {
            for (int dy = 0; dy < block.size; dy++) {
                int tx = x + off + dx;
                int ty = y + off + dy;
                if (!tileFree(tx, ty)) return false;
                long k = pack(tx, ty);
                if (prot.contains(k)) return false;
                if (reserved != null && reserved.contains(k)) return false;
            }
        }
        return Build.validPlaceIgnoreUnits(block, team, x, y, rotation, true, true);
    }

    /**
     * Checks {@link #canPlace} plus a free buffer ring around the footprint so independent factories/constructors
     * never touch edge-to-edge. Tiles listed in {@code allowedNeighbors} (e.g., an attached payload conveyor) are exempt.
     */
    public static boolean canPlaceWithBuffer(
        Block block, Team team, int x, int y, int rotation,
        Set<Long> reserved, int bufferTiles, Set<Long> allowedNeighbors
    ) {
        if (!canPlace(block, team, x, y, rotation, reserved)) return false;
        if (bufferTiles <= 0) return true;
        int off = block.sizeOffset;
        int minX = x + off;
        int minY = y + off;
        int maxX = minX + block.size - 1;
        int maxY = minY + block.size - 1;
        for (int tx = minX - bufferTiles; tx <= maxX + bufferTiles; tx++) {
            for (int ty = minY - bufferTiles; ty <= maxY + bufferTiles; ty++) {
                if (tx >= minX && tx <= maxX && ty >= minY && ty <= maxY) continue;
                long k = pack(tx, ty);
                if (allowedNeighbors != null && allowedNeighbors.contains(k)) continue;
                if (reserved != null && reserved.contains(k)) return false;
                Tile t = Vars.world.tile(tx, ty);
                if (t != null && t.build != null && t.build.block != null) {
                    Block nb = t.build.block;
                    boolean lightweightInfra = nb == Blocks.duct || nb == Blocks.armoredDuct
                        || nb == Blocks.ductRouter || nb == Blocks.overflowDuct || nb == Blocks.underflowDuct
                        || nb == Blocks.ductBridge || nb == Blocks.reinforcedConduit
                        || nb == Blocks.reinforcedLiquidRouter || nb == Blocks.reinforcedBridgeConduit
                        || nb == Blocks.beamNode;
                    if (!lightweightInfra) return false;
                }
            }
        }
        return true;
    }

    /**
     * True when any footprint tile already holds a building (other than a construction site of this very block).
     * The executor refuses such steps, so a stale or foreign plan can never overwrite the player's blocks.
     */
    public static boolean blockedByExisting(Block block, int x, int y) {
        if (block == null || Vars.world == null) return true;
        int off = block.sizeOffset;
        for (int dx = 0; dx < block.size; dx++) {
            for (int dy = 0; dy < block.size; dy++) {
                Tile t = Vars.world.tile(x + off + dx, y + off + dy);
                if (t == null) return true;
                Building b = t.build;
                if (b != null) {
                    if (b instanceof ConstructBuild cb && cb.current == block
                        && b.tileX() == x && b.tileY() == y
                        && (Vars.player == null || cb.team == Vars.player.team())) continue;
                    return true;
                }
                Block tb = t.block();
                if (tb != Blocks.air && !tb.alwaysReplace) return true;
            }
        }
        return false;
    }

    /**
     * Tiles that must stay empty because an existing building of the team needs them:
     * the open corridor in front of every beam drill (a building there cuts its laser)
     * and the exit side of payload blocks such as unit factories.
     */
    public static Set<Long> protectedTiles(Team team) {
        if (Vars.world == null || team == null || team.data() == null) return Set.of();
        int count = team.data().buildings.size;
        long now = System.currentTimeMillis();
        if (cache != null && cacheTeam == team && cacheCount == count && now - cacheAt < CACHE_MS) {
            return cache;
        }
        Set<Long> out = new HashSet<>();
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (b.block instanceof BeamDrill bd) {
                addBeamCorridor(b, bd, out);
            } else if (b.block instanceof mindustry.world.blocks.units.UnitAssembler ua) {
                addAssemblerArea(b, ua, out);
            } else if (b.block instanceof PayloadBlock pb && pb.outputsPayload) {
                addPayloadExit(b, out);
            }
        }
        cache = out;
        cacheTeam = team;
        cacheCount = count;
        cacheAt = now;
        return out;
    }

    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};

    private static void addBeamCorridor(Building b, BeamDrill bd, Set<Long> out) {
        int rot = b.rotation & 3;
        int size = bd.size;
        int off = bd.sizeOffset;
        for (int i = 0; i < size; i++) {
            int ox = DX[rot] == 0 ? b.tileX() + off + i : (DX[rot] > 0 ? b.tileX() + off + size - 1 : b.tileX() + off);
            int oy = DY[rot] == 0 ? b.tileY() + off + i : (DY[rot] > 0 ? b.tileY() + off + size - 1 : b.tileY() + off);
            for (int step = 1; step <= bd.range; step++) {
                int wx = ox + DX[rot] * step;
                int wy = oy + DY[rot] * step;
                Tile t = Vars.world.tile(wx, wy);
                if (t == null || t.solid()) break;
                out.add(pack(wx, wy));
            }
        }
    }

    private static void addAssemblerArea(Building b, mindustry.world.blocks.units.UnitAssembler ua, Set<Long> out) {
        int rot = b.rotation & 3;
        int area = ua.areaSize;
        int halfArea = area / 2;
        int startDepth = ua.size / 2 + 1;
        for (int depth = startDepth; depth < startDepth + area; depth++) {
            for (int lat = -halfArea; lat <= halfArea; lat++) {
                int wx = DX[rot] == 0 ? b.tileX() + lat : b.tileX() + DX[rot] * depth;
                int wy = DY[rot] == 0 ? b.tileY() + lat : b.tileY() + DY[rot] * depth;
                out.add(pack(wx, wy));
            }
        }
    }

    private static void addPayloadExit(Building b, Set<Long> out) {
        int rot = b.rotation & 3;
        int size = b.block.size;
        int off = b.block.sizeOffset;
        int maxDepth = (b.block instanceof mindustry.world.blocks.units.UnitAssembler ua) ? Math.max(4, ua.areaSize) : 2;
        for (int depth = 1; depth <= maxDepth; depth++) {
            for (int i = 0; i < size; i++) {
                int ox = DX[rot] == 0 ? b.tileX() + off + i : (DX[rot] > 0 ? b.tileX() + off + size - 1 : b.tileX() + off);
                int oy = DY[rot] == 0 ? b.tileY() + off + i : (DY[rot] > 0 ? b.tileY() + off + size - 1 : b.tileY() + off);
                out.add(pack(ox + DX[rot] * depth, oy + DY[rot] * depth));
            }
        }
    }
}
