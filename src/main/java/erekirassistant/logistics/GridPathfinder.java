package erekirassistant.logistics;

import arc.math.geom.Geometry;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.meta.Attribute;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** A* grid pathfinder for ducts and conduits, with bridge jumps, threat avoidance, and duct spacing. */
public final class GridPathfinder {
    private static final int MAX_ITERATIONS = 24000;
    static final int BRIDGE_MAX_RANGE = 4;

    private GridPathfinder() {}

    public static long pack(int x, int y) {
        return (((long)x) << 32) | (y & 0xffffffffL);
    }

    public enum TransportMode {
        NORMAL,
        BRIDGE
    }

    public enum BridgeState {
        NONE,
        BRIDGE_START,
        BRIDGE_END
    }

    /** Full A* search state key so paths arriving with different directions or bridge states never collide. */
    public record PathState(
        int x,
        int y,
        int direction,
        TransportMode transportMode,
        BridgeState bridgeState
    ) {}

    private static final class Node {
        final PathState state;
        final int x, y;
        final int dir;
        final boolean isBridge;
        final Node parent;
        final double g, f;

        Node(PathState state, Node parent, double g, double f) {
            this.state = state;
            this.x = state.x();
            this.y = state.y();
            this.dir = state.direction();
            this.isBridge = state.transportMode() == TransportMode.BRIDGE;
            this.parent = parent;
            this.g = g;
            this.f = f;
        }
    }

    public static List<PlanStep> route(
        Building from,
        Building to,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix
    ) {
        if (from == null || to == null) return List.of();
        return routeStarts(
            perimeterTiles(from.tileX(), from.tileY(), from.block.size),
            to.tileX(), to.tileY(), to.block.size,
            conduit, bridge, team, occupied, labelPrefix, null
        );
    }

    public static List<PlanStep> routeFromTile(
        int startX,
        int startY,
        int startDir,
        Building to,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix
    ) {
        if (to == null || !inBounds(startX, startY)) return List.of();
        return routeStarts(
            List.of(new int[]{startX, startY, startDir}),
            to.tileX(), to.tileY(), to.block.size,
            conduit, bridge, team, occupied, labelPrefix, null
        );
    }

    public static List<PlanStep> routeToRect(
        int startX,
        int startY,
        int startDir,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix
    ) {
        if (!inBounds(startX, startY)) return List.of();
        return routeStarts(
            List.of(new int[]{startX, startY, startDir}),
            goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, null
        );
    }

    public static List<PlanStep> routeRectToRect(
        int fromCenterX,
        int fromCenterY,
        int fromSize,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix
    ) {
        return routeRectToRect(
            fromCenterX, fromCenterY, fromSize,
            goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, null
        );
    }

    public static List<PlanStep> routeRectToRect(
        int fromCenterX,
        int fromCenterY,
        int fromSize,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem
    ) {
        return routeRectToRect(
            fromCenterX, fromCenterY, fromSize,
            goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, expectedItem, null
        );
    }

    public static List<PlanStep> routeRectToRect(
        int fromCenterX,
        int fromCenterY,
        int fromSize,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem,
        Map<Long, Item> plannedItemByTile
    ) {
        return routeStarts(
            perimeterTiles(fromCenterX, fromCenterY, fromSize),
            goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, expectedItem, plannedItemByTile, null, null
        );
    }

    public static List<PlanStep> routeRectToRect(
        int fromCenterX,
        int fromCenterY,
        int fromSize,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Liquid expectedLiquid,
        Map<Long, Liquid> plannedLiquidByTile
    ) {
        return routeStarts(
            perimeterTiles(fromCenterX, fromCenterY, fromSize),
            goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, null, null, expectedLiquid, plannedLiquidByTile
        );
    }

    public static List<PlanStep> routeFromStarts(
        List<int[]> starts,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem,
        Map<Long, Item> plannedItemByTile
    ) {
        return routeStarts(
            starts, goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, expectedItem, plannedItemByTile, null, null
        );
    }

    public static List<PlanStep> routeFromStarts(
        List<int[]> starts,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Liquid expectedLiquid,
        Map<Long, Liquid> plannedLiquidByTile
    ) {
        return routeStarts(
            starts, goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, null, null, expectedLiquid, plannedLiquidByTile
        );
    }

    private static List<PlanStep> routeStarts(
        List<int[]> starts,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem
    ) {
        return routeStarts(
            starts, goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, expectedItem, null, null, null
        );
    }

    private static List<PlanStep> routeStarts(
        List<int[]> starts,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem,
        Map<Long, Item> plannedItemByTile
    ) {
        return routeStarts(
            starts, goalCenterX, goalCenterY, goalSize,
            conduit, bridge, team, occupied, labelPrefix, expectedItem, plannedItemByTile, null, null
        );
    }

    private static List<PlanStep> routeStarts(
        List<int[]> starts,
        int goalCenterX,
        int goalCenterY,
        int goalSize,
        Block conduit,
        Block bridge,
        Team team,
        Set<Long> occupied,
        String labelPrefix,
        Item expectedItem,
        Map<Long, Item> plannedItemByTile,
        Liquid expectedLiquid,
        Map<Long, Liquid> plannedLiquidByTile
    ) {
        if (conduit == null || Vars.world == null) return List.of();
        if (!conduit.unlockedNow() || !conduit.environmentBuildable()) return List.of();

        boolean bridgeReady = bridge != null && bridge.unlockedNow() && bridge.environmentBuildable();
        List<Building> enemyTurrets = collectEnemyTurrets(team);

        List<int[]> goals = perimeterTiles(goalCenterX, goalCenterY, goalSize);
        if (starts.isEmpty() || goals.isEmpty()) return List.of();

        Map<Long, Integer> goalInwardDir = new HashMap<>();
        for (int[] g : goals) {
            // perimeterTiles returns outward dir; opposite (dir + 2) % 4 points directly into the building
            goalInwardDir.put(pack(g[0], g[1]), (g[2] + 2) % 4);
        }
        Set<Long> goalSet = goalInwardDir.keySet();

        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<PathState, Double> bestG = new HashMap<>();

        for (int[] s : starts) {
            int sx = s[0], sy = s[1], sdir = s[2] & 3;
            long key = pack(sx, sy);
            if (occupied.contains(key)) continue;
            if (!FogHelper.isDiscovered(team, sx, sy)) continue;
            if (!SafeBuild.canPlace(conduit, team, sx, sy, sdir, occupied)) continue;

            double h = Math.abs(sx - goalCenterX) + Math.abs(sy - goalCenterY);
            PathState st = new PathState(sx, sy, sdir, TransportMode.NORMAL, BridgeState.NONE);
            open.add(new Node(st, null, 0.0, h));
            bestG.put(st, 0.0);
        }

        Node reached = null;
        int iterations = 0;

        while (!open.isEmpty() && iterations++ < MAX_ITERATIONS) {
            Node cur = open.poll();
            long curKey = pack(cur.x, cur.y);

            if (goalSet.contains(curKey)) {
                reached = cur;
                break;
            }

            Double known = bestG.get(cur.state);
            if (known != null && cur.g > known + 1e-6) continue;

            for (int dir = 0; dir < 4; dir++) {
                int dx = Geometry.d4(dir).x;
                int dy = Geometry.d4(dir).y;
                int nx = cur.x + dx;
                int ny = cur.y + dy;

                if (inBounds(nx, ny) && FogHelper.isDiscovered(team, nx, ny)) {
                    long nKey = pack(nx, ny);
                    if (!occupied.contains(nKey)
                        && SafeBuild.canPlace(conduit, team, nx, ny, dir, occupied)
                        && (expectedItem == null || !(conduit instanceof Duct)
                            || !hasForeignDuctInput(nx, ny, team, expectedItem, goalSet.contains(nKey), plannedItemByTile))
                        && (expectedLiquid == null || !(conduit instanceof Conduit)
                            || !hasForeignConduitInput(nx, ny, team, expectedLiquid, goalSet.contains(nKey), plannedLiquidByTile))) {
                        double penalty = tileCostPenalty(nx, ny, cur.x, cur.y, goalCenterX, goalCenterY, cur.dir != dir, false, team, enemyTurrets, goalSet.contains(nKey));
                        double ng = cur.g + 1.0 + (cur.dir != dir && cur.parent != null ? 0.35 : 0.0) + penalty;
                        PathState nextState = new PathState(nx, ny, dir, TransportMode.NORMAL, BridgeState.NONE);
                        Double prev = bestG.get(nextState);
                        if (prev == null || ng < prev) {
                            bestG.put(nextState, ng);
                            double h = Math.abs(nx - goalCenterX) + Math.abs(ny - goalCenterY);
                            open.add(new Node(nextState, cur, ng, ng + h));
                        }
                    }
                }

                if (bridgeReady && !cur.isBridge && !occupied.contains(curKey)
                    && SafeBuild.canPlace(bridge, team, cur.x, cur.y, dir, occupied)) {
                    for (int dist = 2; dist <= BRIDGE_MAX_RANGE; dist++) {
                        int lx = cur.x + dx * dist;
                        int ly = cur.y + dy * dist;
                        if (!inBounds(lx, ly) || !FogHelper.isDiscovered(team, lx, ly)) break;

                        boolean midBridgeConflict = false;
                        boolean jumpsObstacle = false;
                        for (int m = 1; m < dist; m++) {
                            int mx = cur.x + dx * m;
                            int my = cur.y + dy * m;
                            Tile mt = Vars.world.tile(mx, my);
                            if (mt != null && mt.build != null && mt.build.block == bridge) {
                                midBridgeConflict = true;
                                break;
                            }
                            long mKey = pack(mx, my);
                            if (occupied.contains(mKey) || !SafeBuild.canPlace(conduit, team, mx, my, dir, occupied)) {
                                jumpsObstacle = true;
                            }
                        }
                        if (midBridgeConflict || !jumpsObstacle) continue;

                        long lKey = pack(lx, ly);
                        if (occupied.contains(lKey)) continue;
                        if (!SafeBuild.canPlace(bridge, team, lx, ly, dir, occupied)) continue;
                        if (expectedItem != null && (conduit instanceof Duct)
                            && hasForeignDuctInput(lx, ly, team, expectedItem, goalSet.contains(lKey), plannedItemByTile)) continue;
                        if (expectedLiquid != null && (conduit instanceof Conduit)
                            && hasForeignConduitInput(lx, ly, team, expectedLiquid, goalSet.contains(lKey), plannedLiquidByTile)) continue;
                        if (wouldChainBridgesAirborne(cur, dir)) continue;
                        if (hasCollinearBridgeConflict(cur.x, cur.y, lx, ly, dir, bridge, team)) continue;

                        double penalty = tileCostPenalty(lx, ly, cur.x, cur.y, goalCenterX, goalCenterY, cur.dir != dir, true, team, enemyTurrets, goalSet.contains(lKey));
                        double ng = cur.g + dist + 9.5 + (cur.dir != dir && cur.parent != null ? 1.2 : 0.0) + penalty;
                        PathState bridgeEnd = new PathState(lx, ly, dir, TransportMode.BRIDGE, BridgeState.BRIDGE_END);
                        Double prev = bestG.get(bridgeEnd);
                        if (prev == null || ng < prev) {
                            bestG.put(bridgeEnd, ng);
                            double h = Math.abs(lx - goalCenterX) + Math.abs(ly - goalCenterY);
                            open.add(new Node(bridgeEnd, cur, ng, ng + h));
                        }
                    }
                }
            }
        }

        if (reached == null) return List.of();

        List<Node> chain = new ArrayList<>();
        for (Node n = reached; n != null; n = n.parent) {
            chain.add(n);
        }
        Collections.reverse(chain);

        List<PlanStep> steps = new ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            Node n = chain.get(i);
            Node next = (i + 1 < chain.size()) ? chain.get(i + 1) : null;

            int rot;
            Block block;
            if (next != null && next.isBridge) {
                block = bridge;
                rot = directionBetween(n.x, n.y, next.x, next.y);
            } else if (n.isBridge) {
                block = bridge;
                rot = next != null
                    ? directionBetween(n.x, n.y, next.x, next.y)
                    : goalInwardDir.getOrDefault(pack(n.x, n.y), directionBetween(n.x, n.y, goalCenterX, goalCenterY));
            } else {
                block = conduit;
                rot = next != null
                    ? directionBetween(n.x, n.y, next.x, next.y)
                    : goalInwardDir.getOrDefault(pack(n.x, n.y), directionBetween(n.x, n.y, goalCenterX, goalCenterY));
            }

            occupied.add(pack(n.x, n.y));
            String purpose = labelPrefix + ": " + block.localizedName + " (" + n.x + ", " + n.y + ")";
            steps.add(new PlanStep(n.x, n.y, block.name, rot, purpose));
        }

        return steps;
    }

    private static List<Building> collectEnemyTurrets(Team team) {
        List<Building> list = new ArrayList<>();
        if (Vars.state == null || Vars.state.teams == null) return list;
        for (TeamData td : Vars.state.teams.getActive()) {
            if (td.team == team || td.team == Team.derelict) continue;
            for (Building b : td.buildings) {
                if (b.block instanceof Turret && FogHelper.isDiscovered(team, b.tileX(), b.tileY())) {
                    list.add(b);
                }
            }
        }
        return list;
    }

    private static boolean hasForeignConduitInput(
        int x, int y, Team team, Liquid expectedLiquid, boolean isGoalTile, Map<Long, Liquid> plannedLiquidByTile
    ) {
        if (Vars.world == null || expectedLiquid == null) return false;
        for (int dir = 0; dir < 4; dir++) {
            int ax = x + Geometry.d4(dir).x;
            int ay = y + Geometry.d4(dir).y;
            if (plannedLiquidByTile != null) {
                Liquid planned = plannedLiquidByTile.get(pack(ax, ay));
                if (planned != null && planned != expectedLiquid) {
                    return true;
                }
            }
            Tile adj = Vars.world.tile(ax, ay);
            if (adj == null || adj.build == null || adj.build.team != team) continue;
            Block b = adj.build.block;
            if (!(b instanceof Conduit || b instanceof mindustry.world.blocks.liquid.LiquidRouter
                || b instanceof mindustry.world.blocks.liquid.LiquidBridge
                || b instanceof mindustry.world.blocks.distribution.DirectionBridge)) continue;
            if (adj.build.liquids != null && adj.build.liquids.currentAmount() > 0.1f
                && adj.build.liquids.current() != expectedLiquid) {
                return true;
            }
        }
        return false;
    }

    /** Prevents two consecutive collinear bridges on the same line from auto-linking mid-air instead of dropping onto ground ducts. */
    static boolean wouldChainBridgesAirborne(Node cur, int dir) {
        if (cur == null) return false;
        if (cur.isBridge) return true;
        Node p = cur;
        int steps = 0;
        while (p != null && steps < BRIDGE_MAX_RANGE) {
            if (p.parent != null && p.parent.isBridge && p.dir == dir) {
                return true;
            }
            if (p.dir != dir) break;
            p = p.parent;
            steps++;
        }
        return false;
    }

    /** Pure helper for tests: checks whether two bridge spans on the same axis/direction would chain mid-air. */
    public static boolean wouldChainBridgesAirborne(int firstEndX, int firstEndY, int secondStartX, int secondStartY, int dir, int maxRange) {
        int dx = Geometry.d4(dir & 3).x;
        int dy = Geometry.d4(dir & 3).y;
        int along = (secondStartX - firstEndX) * dx + (secondStartY - firstEndY) * dy;
        int perp = Math.abs((secondStartX - firstEndX) * dy - (secondStartY - firstEndY) * dx);
        return perp == 0 && along >= 0 && along <= maxRange;
    }

    private static boolean hasCollinearBridgeConflict(
        int sx, int sy, int lx, int ly, int dir, Block bridge, Team team
    ) {
        if (Vars.world == null || bridge == null) return false;
        int dx = Geometry.d4(dir).x;
        int dy = Geometry.d4(dir).y;
        for (int step = 1; step <= BRIDGE_MAX_RANGE; step++) {
            Tile back = Vars.world.tile(sx - dx * step, sy - dy * step);
            if (back != null && back.build != null && back.build.team == team
                && back.build.block == bridge && (back.build.rotation & 3) == dir) {
                return true;
            }
            Tile ahead = Vars.world.tile(lx + dx * step, ly + dy * step);
            if (ahead != null && ahead.build != null && ahead.build.team == team
                && ahead.build.block == bridge) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasForeignDuctInput(
        int x, int y, Team team, Item expectedItem, boolean isGoalTile, Map<Long, Item> plannedItemByTile
    ) {
        if (Vars.world == null || expectedItem == null) return false;
        for (int dir = 0; dir < 4; dir++) {
            int ax = x + Geometry.d4(dir).x;
            int ay = y + Geometry.d4(dir).y;
            if (plannedItemByTile != null) {
                Item planned = plannedItemByTile.get(pack(ax, ay));
                if (planned != null && planned != expectedItem) {
                    return true;
                }
            }
            Tile adj = Vars.world.tile(ax, ay);
            if (adj == null || adj.build == null || adj.build.team != team) continue;
            Block b = adj.build.block;
            if (b == Blocks.ductRouter || b == Blocks.overflowDuct || b == Blocks.underflowDuct
                || b == Blocks.ductBridge || b == Blocks.ductUnloader) {
                return true;
            }
            if (!(b instanceof Duct)) continue;
            if (adj.build.items != null && adj.build.items.total() > 0) {
                Item first = adj.build.items.first();
                if (first != null && first != expectedItem) {
                    return true;
                }
            } else {
                // Check immediate upstream producer/duct so empty live foreign ducts are also avoided
                int backDir = (adj.build.rotation + 2) & 3;
                Building up = adj.build.nearby(backDir);
                if (up != null && up.team == team) {
                    if (up.block instanceof GenericCrafter gc && gc.outputItem != null && gc.outputItem.item != expectedItem) {
                        return true;
                    }
                    if (up.items != null && up.items.total() > 0) {
                        Item upFirst = up.items.first();
                        if (upFirst != null && upFirst != expectedItem) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static double tileCostPenalty(
        int x, int y, int prevX, int prevY, int goalX, int goalY,
        boolean turnChanged, boolean isBridge,
        Team team, List<Building> enemyTurrets, boolean isGoalTile
    ) {
        double penalty = 0.0;
        if (!isGoalTile && Vars.world != null) {
            Tile curTile = Vars.world.tile(x, y);
            if (curTile != null && curTile.drop() != null) {
                penalty += 28.0; // avoid burying floor ore under ducts/conduits
            }
            for (int dir = 0; dir < 4; dir++) {
                int ox = Geometry.d4(dir).x;
                int oy = Geometry.d4(dir).y;
                Tile t1 = Vars.world.tile(x + ox, y + oy);
                if (t1 != null && t1.solid() && t1.build == null
                    && (t1.wallDrop() != null || t1.block().attributes.get(Attribute.sand) > 0f)) {
                    penalty += 22.0; // keep wall-ore face clear for PlasmaBore / CliffCrusher
                    break;
                }
                Tile t2 = Vars.world.tile(x + ox * 2, y + oy * 2);
                if (t1 != null && !t1.solid() && t1.build == null
                    && t2 != null && t2.solid() && t2.build == null
                    && (t2.wallDrop() != null || t2.block().attributes.get(Attribute.sand) > 0f)) {
                    penalty += 12.0; // keep 2-tile beam/bore clearance in front of wall ore
                    break;
                }
            }
        }
        double threatProx = 0.0;
        for (Building t : enemyTurrets) {
            if (t.block instanceof Turret turret) {
                float rangeTiles = turret.range / Vars.tilesize + 2f;
                double d = Math.hypot(x - t.tileX(), y - t.tileY());
                if (d <= rangeTiles) {
                    penalty += 50.0;
                    threatProx = 1.0;
                    break;
                } else if (d <= rangeTiles + 6.0) {
                    threatProx = Math.max(threatProx, 1.0 - (d - rangeTiles) / 6.0);
                }
            }
        }
        int adjDucts = 0;
        int adjCore = 0;
        int adjFactory = 0;
        for (int dir = 0; dir < 4; dir++) {
            Tile adj = Vars.world.tile(x + Geometry.d4(dir).x, y + Geometry.d4(dir).y);
            if (adj == null || adj.build == null || adj.build.team != team) continue;
            if (adj.build.block instanceof Duct) {
                penalty += 2.0;
                adjDucts++;
            } else if (!isGoalTile && (adj.build.block instanceof GenericCrafter
                || adj.build.block instanceof UnitFactory
                || adj.build.block instanceof mindustry.world.blocks.payloads.Constructor
                || adj.build.block instanceof mindustry.world.blocks.units.Reconstructor
                || adj.build.block instanceof mindustry.world.blocks.units.UnitAssembler)) {
                penalty += 26.0;
                adjFactory++;
            } else if (!isGoalTile && adj.build instanceof CoreBuild) {
                penalty += 16.0;
                adjCore++;
            }
        }
        if (NeuralRouteAdvisor.isEnabled()) {
            double dPrev = Math.abs(prevX - goalX) + Math.abs(prevY - goalY);
            double dCur = Math.abs(x - goalX) + Math.abs(y - goalY);
            double goalProgress = dCur < dPrev ? 1.0 : 0.0;
            penalty += NeuralRouteAdvisor.scoreStep(
                goalProgress,
                threatProx,
                Math.min(1.0, adjDucts / 3.0),
                Math.min(1.0, adjCore / 2.0),
                Math.min(1.0, adjFactory / 2.0),
                turnChanged ? 1.0 : 0.0,
                isBridge ? 1.0 : 0.0
            );
        }
        return penalty;
    }

    public static List<int[]> perimeterTiles(Building b) {
        return perimeterTiles(b.tileX(), b.tileY(), b.block.size);
    }

    public static List<int[]> perimeterTiles(int centerX, int centerY, int size) {
        List<int[]> result = new ArrayList<>();
        int offset = -(size - 1) / 2;
        int minX = centerX + offset;
        int minY = centerY + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        for (int x = minX; x <= maxX; x++) {
            if (inBounds(x, minY - 1)) result.add(new int[]{x, minY - 1, 3});
            if (inBounds(x, maxY + 1)) result.add(new int[]{x, maxY + 1, 1});
        }
        for (int y = minY; y <= maxY; y++) {
            if (inBounds(minX - 1, y)) result.add(new int[]{minX - 1, y, 2});
            if (inBounds(maxX + 1, y)) result.add(new int[]{maxX + 1, y, 0});
        }
        return result;
    }

    public static int directionBetween(int x1, int y1, int x2, int y2) {
        int dx = x2 - x1;
        int dy = y2 - y1;
        if (Math.abs(dx) >= Math.abs(dy)) {
            return dx >= 0 ? 0 : 2;
        }
        return dy >= 0 ? 1 : 3;
    }

    private static boolean inBounds(int x, int y) {
        return Vars.world != null && x >= 0 && y >= 0 && x < Vars.world.width() && y < Vars.world.height();
    }

    /** Pure synthetic-grid A* helper (used for unit tests and offline grid planning). */
    public static List<int[]> findGridPath(
        int width, int height, boolean[][] blocked, double[][] extraCost,
        int startX, int startY, int goalX, int goalY
    ) {
        if (width <= 0 || height <= 0) return List.of();
        if (startX < 0 || startY < 0 || startX >= width || startY >= height) return List.of();
        if (goalX < 0 || goalY < 0 || goalX >= width || goalY >= height) return List.of();
        if (blocked != null && (blocked[startX][startY] || blocked[goalX][goalY])) return List.of();

        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<Long, Double> bestG = new HashMap<>();
        double h0 = Math.abs(startX - goalX) + Math.abs(startY - goalY);
        open.add(new Node(new PathState(startX, startY, 0, TransportMode.NORMAL, BridgeState.NONE), null, 0.0, h0));
        bestG.put(pack(startX, startY), 0.0);

        Node reached = null;
        int iter = 0;
        while (!open.isEmpty() && iter++ < MAX_ITERATIONS) {
            Node cur = open.poll();
            if (cur.x == goalX && cur.y == goalY) {
                reached = cur;
                break;
            }
            for (int dir = 0; dir < 4; dir++) {
                int nx = cur.x + dx[dir];
                int ny = cur.y + dy[dir];
                if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue;
                if (blocked != null && blocked[nx][ny]) continue;
                double pen = (extraCost != null) ? extraCost[nx][ny] : 0.0;
                double ng = cur.g + 1.0 + pen;
                long key = pack(nx, ny);
                Double prev = bestG.get(key);
                if (prev == null || ng < prev) {
                    bestG.put(key, ng);
                    double h = Math.abs(nx - goalX) + Math.abs(ny - goalY);
                    open.add(new Node(new PathState(nx, ny, dir, TransportMode.NORMAL, BridgeState.NONE), cur, ng, ng + h));
                }
            }
        }
        if (reached == null) return List.of();
        List<int[]> path = new ArrayList<>();
        for (Node n = reached; n != null; n = n.parent) {
            path.add(new int[]{n.x, n.y});
        }
        Collections.reverse(path);
        return path;
    }

}
