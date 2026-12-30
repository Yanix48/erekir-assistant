package erekirassistant.logistics;

import arc.math.geom.Geometry;
import erekirassistant.graph.ConnectionType;
import erekirassistant.graph.InfraEdge;
import erekirassistant.graph.InfraNode;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphBuilder;
import erekirassistant.graph.NodeState;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Routes Erekir BeamNodes only (BeamTower is prohibited) to the nearest power network with clear beam LoS. */
public final class PowerRouter {
    private static final int BEAM_NODE_RANGE = 10;
    private static final int MAX_ITERATIONS = 4000;

    private PowerRouter() {}

    private static final class Node {
        final int x, y;
        final Node parent;
        final double g, f;

        Node(int x, int y, Node parent, double g, double f) {
            this.x = x;
            this.y = y;
            this.parent = parent;
            this.g = g;
            this.f = f;
        }
    }

    private record PowerAnchor(int x, int y, int size, int range) {}

    public static boolean isNearExistingPower(
        int targetX, int targetY, int targetSize, Team team, List<PlanStep> plannedSteps
    ) {
        Set<Long> planned = collectPlannedPowerTiles(plannedSteps);
        Set<Long> energizedPlanned = collectEnergizedPlannedTiles(team, plannedSteps);
        return isAlreadyCovered(targetX, targetY, targetSize, null, team, plannedSteps, planned, energizedPlanned);
    }

    public static boolean needsPower(Building target) {
        if (target == null || !target.block.hasPower || target.block.consPower == null) return false;
        return target.power == null || target.power.graph == null || target.power.graph.getPowerProduced() <= 0.001f;
    }

    public static List<PlanStep> routePower(Building target, Team team, Set<Long> occupied) {
        if (!needsPower(target)) return List.of();
        return routePowerToRect(target.tileX(), target.tileY(), target.block.size, target, team, occupied, List.of());
    }

    public static List<PlanStep> routePowerToRect(
        int targetX, int targetY, int targetSize, Team team, Set<Long> occupied
    ) {
        return routePowerToRect(targetX, targetY, targetSize, null, team, occupied, List.of());
    }

    public static List<PlanStep> routePowerToRect(
        int targetX, int targetY, int targetSize, Team team, Set<Long> occupied, List<PlanStep> plannedSteps
    ) {
        return routePowerToRect(targetX, targetY, targetSize, null, team, occupied, plannedSteps);
    }

    private static List<PlanStep> routePowerToRect(
        int targetX, int targetY, int targetSize, Building excludeBuilding,
        Team team, Set<Long> occupied, List<PlanStep> plannedSteps
    ) {
        if (Vars.world == null || team == null) return List.of();

        Set<Long> plannedPowerTiles = collectPlannedPowerTiles(plannedSteps);
        Set<Long> energizedPlanned = collectEnergizedPlannedTiles(team, plannedSteps);

        if (isAlreadyCovered(targetX, targetY, targetSize, excludeBuilding, team, plannedSteps, plannedPowerTiles, energizedPlanned)) {
            return List.of();
        }

        PowerAnchor anchor = findNearestPowerAnchor(targetX, targetY, excludeBuilding, team, plannedSteps, energizedPlanned);
        if (anchor == null) return List.of();

        // BeamTower is intentionally prohibited: bot always routes power using BeamNode only.
        Block beam = Blocks.beamNode;
        int range = BEAM_NODE_RANGE;
        if (!beam.unlockedNow() || !beam.environmentBuildable()) return List.of();

        return routeWithBlock(
            targetX, targetY, targetSize, anchor, beam, range, team, occupied, excludeBuilding, plannedSteps, plannedPowerTiles, energizedPlanned);
    }

    private static Set<Long> collectPlannedPowerTiles(List<PlanStep> plannedSteps) {
        Set<Long> tiles = new HashSet<>();
        if (plannedSteps == null) return tiles;
        for (PlanStep st : plannedSteps) {
            Block b = st.resolveBlock();
            if (b == null || (!b.hasPower && !b.absorbLasers)) continue;
            markFootprint(st.x(), st.y(), b.size, tiles);
        }
        return tiles;
    }

    private static Set<Long> collectEnergizedPlannedTiles(Team team, List<PlanStep> plannedSteps) {
        Set<Long> energizedCoords = new HashSet<>();
        if (team == null || plannedSteps == null || plannedSteps.isEmpty()) return energizedCoords;
        InfrastructureGraph g = InfrastructureGraphBuilder.fromWorldAndPlan(team, plannedSteps);
        Map<String, List<String>> adj = new HashMap<>();
        for (InfraEdge e : g.edges()) {
            if (e.type() != ConnectionType.POWER) continue;
            adj.computeIfAbsent(e.sourceId(), k -> new ArrayList<>()).add(e.targetId());
            adj.computeIfAbsent(e.targetId(), k -> new ArrayList<>()).add(e.sourceId());
        }
        Set<Long> livePoweredCoords = new HashSet<>();
        if (team.data() != null && team.data().buildings != null) {
            for (Building b : team.data().buildings) {
                if (b != null && !b.dead && b.block != Blocks.beamTower && b.power != null && b.power.graph != null
                    && b.power.graph.getPowerProduced() > 0.001f) {
                    livePoweredCoords.add(GridPathfinder.pack(b.tileX(), b.tileY()));
                }
            }
        }
        Set<String> visited = new HashSet<>();
        java.util.ArrayDeque<String> q = new java.util.ArrayDeque<>();
        for (InfraNode n : g.nodes()) {
            boolean isLivePowered = n.state == NodeState.EXISTING
                && livePoweredCoords.contains(GridPathfinder.pack(n.x, n.y));
            if (n.role == InfraNode.Role.POWER_GENERATOR || n.producesPower || isLivePowered) {
                if (visited.add(n.id)) q.add(n.id);
            }
        }
        while (!q.isEmpty()) {
            String cur = q.poll();
            InfraNode node = g.node(cur);
            if (node != null && Blocks.beamTower.name.equals(node.blockName)) continue;
            if (node != null && node.state == NodeState.PLANNED) {
                energizedCoords.add(GridPathfinder.pack(node.x, node.y));
            }
            for (String nxt : adj.getOrDefault(cur, List.of())) {
                InfraNode nextNode = g.node(nxt);
                if (nextNode != null && Blocks.beamTower.name.equals(nextNode.blockName)) continue;
                if (visited.add(nxt)) q.add(nxt);
            }
        }
        return energizedCoords;
    }

    private static boolean isAlreadyCovered(
        int targetX, int targetY, int targetSize, Building exclude, Team team,
        List<PlanStep> plannedSteps, Set<Long> plannedPowerTiles, Set<Long> energizedPlanned
    ) {
        if (plannedSteps != null) {
            for (PlanStep st : plannedSteps) {
                Block b = st.resolveBlock();
                if (b != Blocks.beamNode) continue;
                if (energizedPlanned != null && !energizedPlanned.contains(GridPathfinder.pack(st.x(), st.y()))) continue;
                int r = BEAM_NODE_RANGE;
                if (isRectCoveredByNode(st.x(), st.y(), targetX, targetY, targetSize, r, plannedPowerTiles)) {
                    return true;
                }
            }
        }
        if (team.data() != null && team.data().buildings != null) {
            for (Building b : team.data().buildings) {
                if (b == exclude || b == null || b.dead || b.block == null) continue;
                if (b.block != Blocks.beamNode) continue;
                if (b.power == null || b.power.graph == null || b.power.graph.getPowerProduced() <= 0.001f) continue;
                int r = BEAM_NODE_RANGE;
                if (isRectCoveredByNode(b.tileX(), b.tileY(), targetX, targetY, targetSize, r, plannedPowerTiles)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isRectCoveredByNode(
        int nx, int ny, int targetX, int targetY, int targetSize, int range, Set<Long> plannedPowerTiles
    ) {
        int offset = -(targetSize - 1) / 2;
        int minX = targetX + offset;
        int minY = targetY + offset;
        int maxX = minX + targetSize - 1;
        int maxY = minY + targetSize - 1;

        int srcHalf = 0;
        if (nx >= minX && nx <= maxX) {
            if (ny < minY && Math.abs(ny - minY) <= range && hasClearBeam(nx, ny, nx, minY, plannedPowerTiles, srcHalf)) return true;
            if (ny > maxY && Math.abs(ny - maxY) <= range && hasClearBeam(nx, ny, nx, maxY, plannedPowerTiles, srcHalf)) return true;
        }
        if (ny >= minY && ny <= maxY) {
            if (nx < minX && Math.abs(nx - minX) <= range && hasClearBeam(nx, ny, minX, ny, plannedPowerTiles, srcHalf)) return true;
            if (nx > maxX && Math.abs(nx - maxX) <= range && hasClearBeam(nx, ny, maxX, ny, plannedPowerTiles, srcHalf)) return true;
        }
        return false;
    }

    private static List<PlanStep> routeWithBlock(
        int targetX, int targetY, int targetSize, PowerAnchor anchor,
        Block beam, int range, Team team, Set<Long> occupied,
        Building excludeBuilding, List<PlanStep> plannedSteps, Set<Long> plannedPowerTiles, Set<Long> energizedPlanned
    ) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        Map<Long, Double> bestG = new HashMap<>();

        seedAlignedWith(targetX, targetY, targetSize, beam, range, team, occupied, anchor, open, bestG, plannedPowerTiles);

        Node reached = null;
        int iterations = 0;

        while (!open.isEmpty() && iterations++ < MAX_ITERATIONS) {
            Node cur = open.poll();
            if (isOrthogonallyConnected(cur.x, cur.y, anchor, range, plannedPowerTiles)
                || isConnectedToAnyPowerSource(cur.x, cur.y, range, team, excludeBuilding, plannedSteps, plannedPowerTiles, energizedPlanned)) {
                reached = cur;
                break;
            }

            Double known = bestG.get(GridPathfinder.pack(cur.x, cur.y));
            if (known != null && cur.g > known + 1e-6) continue;

            for (int dir = 0; dir < 4; dir++) {
                int dx = Geometry.d4(dir).x;
                int dy = Geometry.d4(dir).y;

                int minDist = 1 + beam.size / 2;
                for (int dist = range; dist >= minDist; dist--) {
                    int nx = cur.x + dx * dist;
                    int ny = cur.y + dy * dist;
                    if (!inBounds(nx, ny)) continue;

                    long key = GridPathfinder.pack(nx, ny);
                    if (overlapsFootprint(nx, ny, beam.size, occupied)) continue;
                    if (!SafeBuild.canPlace(beam, team, nx, ny, 0, occupied)) continue;
                    if (!hasClearBeam(cur.x, cur.y, nx, ny, plannedPowerTiles)) continue;

                    double ng = cur.g + 1.0 + dist * 0.05;
                    Double prev = bestG.get(key);
                    if (prev == null || ng < prev) {
                        bestG.put(key, ng);
                        double h = Math.hypot(nx - anchor.x(), ny - anchor.y()) / range;
                        open.add(new Node(nx, ny, cur, ng, ng + h));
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
        for (Node n : chain) {
            markFootprint(n.x, n.y, beam.size, occupied);
            steps.add(new PlanStep(n.x, n.y, beam.name, 0,
                "Энергия: " + beam.localizedName + " (" + n.x + ", " + n.y + ")"));
        }
        return steps;
    }

    private static boolean isGeneratorBlock(Block b) {
        return b == Blocks.turbineCondenser || b == Blocks.pyrolysisGenerator
            || b == Blocks.chemicalCombustionChamber || b == Blocks.fluxReactor
            || b == Blocks.neoplasiaReactor;
    }

    private static PowerAnchor findNearestPowerAnchor(
        int targetX, int targetY, Building exclude, Team team, List<PlanStep> plannedSteps, Set<Long> energizedPlanned
    ) {
        PowerAnchor bestGrid = null;
        double bestGridDist = Double.MAX_VALUE;
        PowerAnchor bestConsumer = null;
        double bestConsumerDist = Double.MAX_VALUE;
        PowerAnchor bestFallback = null;
        double bestFallbackDist = Double.MAX_VALUE;

        if (plannedSteps != null) {
            for (PlanStep st : plannedSteps) {
                Block b = st.resolveBlock();
                if (b == null) continue;
                double d = Math.hypot(st.x() - targetX, st.y() - targetY);
                if (b == Blocks.beamNode) {
                    if (energizedPlanned != null && !energizedPlanned.contains(GridPathfinder.pack(st.x(), st.y()))) continue;
                    if (d < bestGridDist) {
                        bestGridDist = d;
                        bestGrid = new PowerAnchor(st.x(), st.y(), b.size, BEAM_NODE_RANGE);
                    }
                } else if (isGeneratorBlock(b)) {
                    if (d < bestFallbackDist) {
                        bestFallbackDist = d;
                        bestFallback = new PowerAnchor(st.x(), st.y(), b.size, BEAM_NODE_RANGE);
                    }
                }
            }
        }

        if (team.data() != null && team.data().buildings != null) {
            for (Building b : team.data().buildings) {
                if (b == exclude || !b.block.hasPower || b.block == Blocks.beamTower) continue;
                if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
                double d = Math.hypot(b.tileX() - targetX, b.tileY() - targetY);
                boolean isGenerator = b.block == Blocks.turbineCondenser || b.block == Blocks.pyrolysisGenerator
                    || b.block == Blocks.chemicalCombustionChamber || b.block == Blocks.fluxReactor
                    || b.block == Blocks.neoplasiaReactor;
                boolean isNode = b.block == Blocks.beamNode;

                if (b.power != null && b.power.graph != null && b.power.graph.getPowerProduced() > 0.001f) {
                    boolean healthySurplus = b.power.graph.getPowerProduced() >= b.power.graph.getPowerNeeded();
                    int r = BEAM_NODE_RANGE;
                    if ((isNode || isGenerator) && healthySurplus) {
                        if (d < bestGridDist) {
                            bestGridDist = d;
                            bestGrid = new PowerAnchor(b.tileX(), b.tileY(), b.block.size, r);
                        }
                    } else if (d < bestConsumerDist) {
                        bestConsumerDist = d;
                        bestConsumer = new PowerAnchor(b.tileX(), b.tileY(), b.block.size, r);
                    }
                } else if (isGenerator) {
                    if (d < bestFallbackDist) {
                        bestFallbackDist = d;
                        bestFallback = new PowerAnchor(b.tileX(), b.tileY(), b.block.size, BEAM_NODE_RANGE);
                    }
                }
            }
        }

        if (bestGrid != null) return bestGrid;
        return bestConsumer != null ? bestConsumer : bestFallback;
    }

    private static void seedAlignedWith(
        int centerX, int centerY, int size,
        Block beam, int range, Team team, Set<Long> occupied, PowerAnchor goal,
        PriorityQueue<Node> open, Map<Long, Double> bestG, Set<Long> plannedPowerTiles
    ) {
        int offset = -(size - 1) / 2;
        int minX = centerX + offset;
        int minY = centerY + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        for (int x = minX; x <= maxX; x++) {
            for (int d = 1 + beam.size / 2; d <= range; d++) {
                trySeed(x, minY - d, x, minY, beam, range, team, occupied, goal, open, bestG, plannedPowerTiles);
                trySeed(x, maxY + d, x, maxY, beam, range, team, occupied, goal, open, bestG, plannedPowerTiles);
            }
        }
        for (int y = minY; y <= maxY; y++) {
            for (int d = 1 + beam.size / 2; d <= range; d++) {
                trySeed(minX - d, y, minX, y, beam, range, team, occupied, goal, open, bestG, plannedPowerTiles);
                trySeed(maxX + d, y, maxX, y, beam, range, team, occupied, goal, open, bestG, plannedPowerTiles);
            }
        }
    }

    private static void trySeed(
        int x, int y, int edgeX, int edgeY, Block beam, int range, Team team, Set<Long> occupied, PowerAnchor goal,
        PriorityQueue<Node> open, Map<Long, Double> bestG, Set<Long> plannedPowerTiles
    ) {
        if (!inBounds(x, y) || !FogHelper.isDiscovered(team, x, y)) return;
        long key = GridPathfinder.pack(x, y);
        if (overlapsFootprint(x, y, beam.size, occupied)) return;
        if (!SafeBuild.canPlace(beam, team, x, y, 0, occupied)) return;
        if (!hasClearBeam(x, y, edgeX, edgeY, plannedPowerTiles)) return;

        double orePenalty = 0.0;
        if (Vars.world != null) {
            Tile t = Vars.world.tile(x, y);
            if (t != null && t.drop() != null) orePenalty += 3.5;
            for (int d = 0; d < 4; d++) {
                Tile adj = Vars.world.tile(x + Geometry.d4(d).x, y + Geometry.d4(d).y);
                if (adj != null && adj.solid() && adj.build == null && adj.wallDrop() != null) {
                    orePenalty += 2.5;
                    break;
                }
            }
        }
        double startG = 1.0 + orePenalty;
        double h = Math.hypot(x - goal.x(), y - goal.y()) / range;
        if (bestG.putIfAbsent(key, startG) == null) {
            open.add(new Node(x, y, null, startG, startG + h));
        }
    }

    private static boolean isOrthogonallyConnected(int x, int y, PowerAnchor a, int range, Set<Long> plannedPowerTiles) {
        int effectiveRange = Math.max(range, a.range());
        int size = a.size();
        int offset = -(size - 1) / 2;
        int minX = a.x() + offset;
        int minY = a.y() + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;

        // BeamNode and BeamTower emit orthogonal beams from their center tile (a.x(), a.y()).
        if (x == a.x()) {
            if (y < minY && Math.abs(y - minY) <= effectiveRange && hasClearBeam(x, y, x, minY, plannedPowerTiles)) return true;
            if (y > maxY && Math.abs(y - maxY) <= effectiveRange && hasClearBeam(x, y, x, maxY, plannedPowerTiles)) return true;
        }
        if (y == a.y()) {
            if (x < minX && Math.abs(x - minX) <= effectiveRange && hasClearBeam(x, y, minX, y, plannedPowerTiles)) return true;
            if (x > maxX && Math.abs(x - maxX) <= effectiveRange && hasClearBeam(x, y, maxX, y, plannedPowerTiles)) return true;
        }
        return false;
    }

    private static boolean isConnectedToAnyPowerSource(
        int x, int y, int range, Team team, Building exclude, List<PlanStep> plannedSteps,
        Set<Long> plannedPowerTiles, Set<Long> energizedPlanned
    ) {
        if (plannedSteps != null) {
            for (PlanStep st : plannedSteps) {
                Block b = st.resolveBlock();
                if (b == null) continue;
                if (b != Blocks.beamNode && !isGeneratorBlock(b)) continue;
                if (b == Blocks.beamNode
                    && energizedPlanned != null && !energizedPlanned.contains(GridPathfinder.pack(st.x(), st.y()))) continue;
                int r = BEAM_NODE_RANGE;
                if (isOrthogonallyConnected(x, y, new PowerAnchor(st.x(), st.y(), b.size, r), range, plannedPowerTiles)) {
                    return true;
                }
            }
        }
        if (team.data() != null && team.data().buildings != null) {
            for (Building b : team.data().buildings) {
                if (b == exclude || b == null || b.dead || b.block == null || !b.block.hasPower || b.block == Blocks.beamTower) continue;
                if (b.power == null || b.power.graph == null || b.power.graph.getPowerProduced() <= 0.001f) continue;
                int r = BEAM_NODE_RANGE;
                if (isOrthogonallyConnected(x, y, new PowerAnchor(b.tileX(), b.tileY(), b.block.size, r), range, plannedPowerTiles)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean overlapsFootprint(int cx, int cy, int size, Set<Long> occupied) {
        if (size <= 1) return occupied.contains(GridPathfinder.pack(cx, cy));
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        if (size <= 1) {
            occupied.add(GridPathfinder.pack(cx, cy));
            return;
        }
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }

    private static boolean hasClearBeam(int x1, int y1, int x2, int y2, Set<Long> plannedPowerTiles) {
        return hasClearBeam(x1, y1, x2, y2, plannedPowerTiles, 0);
    }

    private static boolean hasClearBeam(int x1, int y1, int x2, int y2, Set<Long> plannedPowerTiles, int srcHalf) {
        if (x1 != x2 && y1 != y2) return false;
        int dx = Integer.compare(x2, x1);
        int dy = Integer.compare(y2, y1);
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 1; i < steps; i++) {
            int mx = x1 + dx * i;
            int my = y1 + dy * i;
            if (i > srcHalf && plannedPowerTiles != null && plannedPowerTiles.contains(GridPathfinder.pack(mx, my))) {
                return false;
            }
            Tile t = Vars.world != null ? Vars.world.tile(mx, my) : null;
            if (t != null && t.block() != null && t.block().absorbLasers) {
                return false;
            }
            if (t != null && t.build != null && t.build.block != null
                && (t.build.isInsulated() || (t.build.block.hasPower && t.build.block.connectedPower
                    && !(t.build.block instanceof mindustry.world.blocks.power.PowerNode)))) {
                return false;
            }
        }
        return true;
    }

    /** Pure orthogonal line-of-sight helper for unit testing without Vars.world. */
    public static boolean isLineClear(int x1, int y1, int x2, int y2, boolean[][] blocked) {
        if (x1 != x2 && y1 != y2) return false;
        int dx = Integer.compare(x2, x1);
        int dy = Integer.compare(y2, y1);
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 1; i < steps; i++) {
            int mx = x1 + dx * i;
            int my = y1 + dy * i;
            if (blocked != null && mx >= 0 && my >= 0 && mx < blocked.length && my < blocked[0].length && blocked[mx][my]) {
                return false;
            }
        }
        return true;
    }

    private static boolean inBounds(int x, int y) {
        return Vars.world != null && x >= 0 && y >= 0 && x < Vars.world.width() && y < Vars.world.height();
    }
}
