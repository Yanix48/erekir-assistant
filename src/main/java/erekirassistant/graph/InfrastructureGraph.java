package erekirassistant.graph;

import mindustry.Vars;
import mindustry.world.Tile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified infrastructure graph combining ITEM, LIQUID, POWER, and HEAT connections
 * across existing world buildings and planned construction steps.
 */
public final class InfrastructureGraph {
    public static final int BRIDGE_MAX_RANGE = 4;

    private final List<InfraNode> nodes;
    private final Map<String, InfraNode> byId;
    private final Map<Long, InfraNode> byTile;
    private final List<InfraEdge> edges;
    private final Map<String, List<InfraEdge>> outgoing;
    private final Map<String, List<InfraEdge>> incoming;

    private InfrastructureGraph(List<InfraNode> nodes) {
        this.nodes = List.copyOf(nodes);
        this.byId = new HashMap<>(nodes.size() * 2);
        this.byTile = new HashMap<>(nodes.size() * 4);
        this.outgoing = new HashMap<>(nodes.size() * 2);
        this.incoming = new HashMap<>(nodes.size() * 2);
        List<InfraEdge> builtEdges = new ArrayList<>();

        for (InfraNode n : this.nodes) {
            byId.put(n.id, n);
            for (int tx = n.minX(); tx <= n.maxX(); tx++) {
                for (int ty = n.minY(); ty <= n.maxY(); ty++) {
                    // Later (planned) nodes override if replacing existing tiles
                    byTile.put(InfraNode.pack(tx, ty), n);
                }
            }
        }

        buildEdges(builtEdges);
        this.edges = Collections.unmodifiableList(builtEdges);

        for (InfraEdge e : this.edges) {
            outgoing.computeIfAbsent(e.sourceId(), k -> new ArrayList<>()).add(e);
            incoming.computeIfAbsent(e.targetId(), k -> new ArrayList<>()).add(e);
        }
    }

    public static InfrastructureGraph build(List<InfraNode> nodes) {
        return new InfrastructureGraph(nodes == null ? List.of() : nodes);
    }

    public List<InfraNode> nodes() { return nodes; }
    public List<InfraEdge> edges() { return edges; }

    public InfraNode node(String id) { return byId.get(id); }

    public InfraNode nodeAt(int tx, int ty) { return byTile.get(InfraNode.pack(tx, ty)); }

    public List<InfraEdge> outgoing(String nodeId) {
        return outgoing.getOrDefault(nodeId, List.of());
    }

    public List<InfraEdge> incoming(String nodeId) {
        return incoming.getOrDefault(nodeId, List.of());
    }

    private void buildEdges(List<InfraEdge> out) {
        List<InfraNode> powerNodes = new ArrayList<>();

        for (InfraNode src : nodes) {
            switch (src.role) {
                case ITEM_DUCT, ITEM_UNLOADER -> connectDirectionalItem(src, out);
                case ITEM_ROUTER -> connectRouterItem(src, out);
                case ITEM_BRIDGE -> connectBridge(src, ConnectionType.ITEM, out);
                case DRILL -> connectPerimeterOutputs(src, ConnectionType.ITEM, out);
                case FACTORY -> {
                    if (src.outputsItems) connectPerimeterOutputs(src, ConnectionType.ITEM, out);
                    if (src.outputsLiquids) connectPerimeterOutputs(src, ConnectionType.LIQUID, out);
                    if (src.outputsHeat) connectHeat(src, out);
                }
                case LIQUID_CONDUIT -> connectDirectionalLiquid(src, out);
                case LIQUID_ROUTER -> connectRouterLiquid(src, out);
                case LIQUID_BRIDGE -> connectBridge(src, ConnectionType.LIQUID, out);
                case LIQUID_PUMP -> connectPerimeterOutputs(src, ConnectionType.LIQUID, out);
                case POWER_NODE -> powerNodes.add(src);
                case HEAT_PRODUCER, HEAT_ROUTER -> connectHeat(src, out);
                case POWER_GENERATOR -> { if (src.outputsHeat) connectHeat(src, out); }
                default -> {}
            }
        }

        // Power links from BeamNodes / BeamTowers
        for (InfraNode pNode : powerNodes) {
            connectPowerNode(pNode, out);
        }
    }

    private void connectDirectionalItem(InfraNode src, List<InfraEdge> out) {
        if ("overflow-duct".equals(src.blockName) || "underflow-duct".equals(src.blockName)) {
            for (int offset : new int[]{0, 1, 3}) {
                int dir = (src.rotation + offset) & 3;
                InfraNode dst = nodeAt(src.x + InfraNode.DX[dir], src.y + InfraNode.DY[dir]);
                if (dst == null || dst == src) continue;
                if (!dst.acceptsItems && !dst.isItemTransport()) continue;
                if (("overflow-duct".equals(dst.blockName) || "underflow-duct".equals(dst.blockName))
                    && dst.rotation != dir) {
                    continue;
                }
                if ((dst.role == InfraNode.Role.ITEM_DUCT || dst.role == InfraNode.Role.ITEM_UNLOADER || dst.role == InfraNode.Role.ITEM_BRIDGE || dst.role == InfraNode.Role.ITEM_BRIDGE)
                    && dst.rotation == ((dir + 2) & 3)) {
                    continue;
                }
                out.add(new InfraEdge(src.id, dst.id, ConnectionType.ITEM, dir, combinedState(src, dst), src.blockName, edgeCapacity(src.blockName, ConnectionType.ITEM)));
            }
            return;
        }
        int fx = src.frontX();
        int fy = src.frontY();
        InfraNode dst = nodeAt(fx, fy);
        if (dst == null || dst == src) return;
        if (!dst.acceptsItems && !dst.isItemTransport()) return;
        if (("overflow-duct".equals(dst.blockName) || "underflow-duct".equals(dst.blockName))
            && dst.rotation != src.rotation) {
            return; // OverflowDuct/UnderflowDuct only accept from back
        }
        if ("surge-conveyor".equals(dst.blockName) && dst.rotation != src.rotation) {
            InfraNode backOfDst = nodeAt(dst.x - InfraNode.DX[dst.rotation], dst.y - InfraNode.DY[dst.rotation]);
            if (backOfDst != null && "surge-conveyor".equals(backOfDst.blockName) && backOfDst.rotation == dst.rotation) {
                return; // StackConveyor only accepts side input in stateLoad (no back surge-conveyor)
            }
        }
        if ((dst.role == InfraNode.Role.ITEM_DUCT || dst.role == InfraNode.Role.ITEM_UNLOADER || dst.role == InfraNode.Role.ITEM_BRIDGE)
            && dst.rotation == ((src.rotation + 2) & 3)) {
            return; // head-on opposing conflict; flagged by validator
        }
        out.add(new InfraEdge(src.id, dst.id, ConnectionType.ITEM, src.rotation, combinedState(src, dst), src.blockName, edgeCapacity(src.blockName, ConnectionType.ITEM)));
    }

    private void connectRouterItem(InfraNode src, List<InfraEdge> out) {
        for (int dir = 0; dir < 4; dir++) {
            InfraNode dst = nodeAt(src.x + InfraNode.DX[dir], src.y + InfraNode.DY[dir]);
            if (dst == null || dst == src) continue;
            if (!dst.acceptsItems && !dst.isItemTransport()) continue;
            // Do not treat an incoming duct pointing INTO the router as an outgoing edge
            if ((dst.role == InfraNode.Role.ITEM_DUCT || dst.role == InfraNode.Role.ITEM_UNLOADER)
                && dst.frontX() == src.x && dst.frontY() == src.y) {
                continue;
            }
            out.add(new InfraEdge(src.id, dst.id, ConnectionType.ITEM, dir, combinedState(src, dst), "router", edgeCapacity(src.blockName, ConnectionType.ITEM)));
        }
    }

    private void connectDirectionalLiquid(InfraNode src, List<InfraEdge> out) {
        int fx = src.frontX();
        int fy = src.frontY();
        InfraNode dst = nodeAt(fx, fy);
        if (dst == null || dst == src) return;
        if (!dst.acceptsLiquids && !dst.isLiquidTransport()) return;
        if ((dst.role == InfraNode.Role.LIQUID_CONDUIT || dst.role == InfraNode.Role.LIQUID_BRIDGE)
            && dst.rotation == ((src.rotation + 2) & 3)) {
            return; // head-on opposing conflict
        }
        out.add(new InfraEdge(src.id, dst.id, ConnectionType.LIQUID, src.rotation, combinedState(src, dst), src.blockName, edgeCapacity(src.blockName, ConnectionType.LIQUID)));
    }

    private void connectRouterLiquid(InfraNode src, List<InfraEdge> out) {
        boolean isJunction = "reinforced-liquid-junction".equals(src.blockName);
        for (int dir = 0; dir < 4; dir++) {
            if (isJunction) {
                InfraNode opp = nodeAt(src.x - InfraNode.DX[dir], src.y - InfraNode.DY[dir]);
                if (opp == null || (!opp.isLiquidTransport() && !opp.outputsLiquids)) continue;
            }
            InfraNode dst = nodeAt(src.x + InfraNode.DX[dir], src.y + InfraNode.DY[dir]);
            if (dst == null || dst == src) continue;
            if (!dst.acceptsLiquids && !dst.isLiquidTransport()) continue;
            if (dst.role == InfraNode.Role.LIQUID_CONDUIT) {
                if (dst.frontX() == src.x && dst.frontY() == src.y) continue;
                if ("reinforced-conduit".equals(dst.blockName) && dst.rotation != dir) continue;
            }
            out.add(new InfraEdge(src.id, dst.id, ConnectionType.LIQUID, dir, combinedState(src, dst),
                isJunction ? "liquid-junction" : "liquid-router", edgeCapacity(src.blockName, ConnectionType.LIQUID)));
        }
    }

    private void connectBridge(InfraNode src, ConnectionType type, List<InfraEdge> out) {
        InfraNode.Role expectedBridge = type == ConnectionType.ITEM
            ? InfraNode.Role.ITEM_BRIDGE
            : InfraNode.Role.LIQUID_BRIDGE;
        int dx = InfraNode.DX[src.rotation];
        int dy = InfraNode.DY[src.rotation];

        // 1. Look for a receiving bridge within 1..4 tiles in facing direction
        for (int step = 1; step <= BRIDGE_MAX_RANGE; step++) {
            InfraNode cand = nodeAt(src.x + dx * step, src.y + dy * step);
            if (cand != null && cand != src && cand.role == expectedBridge) {
                if (cand.rotation == ((src.rotation + 2) & 3)) {
                    return; // Head-on opposing bridge; flagged by validator
                }
                out.add(new InfraEdge(src.id, cand.id, type, src.rotation, combinedState(src, cand),
                    "bridge(" + step + ")", edgeCapacity(src.blockName, type)));
                return;
            }
        }

        // 2. Otherwise, check step 1 for a direct receiving block (exit bridge -> duct/factory/core)
        InfraNode adj = nodeAt(src.x + dx, src.y + dy);
        if (adj != null && adj != src) {
            boolean accepts = type == ConnectionType.ITEM
                ? (adj.acceptsItems || adj.isItemTransport())
                : (adj.acceptsLiquids || adj.isLiquidTransport());
            if (accepts) {
                out.add(new InfraEdge(src.id, adj.id, type, src.rotation, combinedState(src, adj), "bridge-exit", edgeCapacity(src.blockName, type)));
            }
        }
    }

    private void connectPerimeterOutputs(InfraNode src, ConnectionType type, List<InfraEdge> out) {
        for (int[] p : src.perimeterTiles()) {
            InfraNode dst = nodeAt(p[0], p[1]);
            if (dst == null || dst == src) continue;
            if (type == ConnectionType.ITEM) {
                if (!dst.acceptsItems && !dst.isItemTransport()) continue;
                // Never treat a duct/bridge/unloader pointing INTO this producer as an output edge
                if ((dst.role == InfraNode.Role.ITEM_DUCT || dst.role == InfraNode.Role.ITEM_BRIDGE || dst.role == InfraNode.Role.ITEM_UNLOADER)
                    && dst.frontX() >= src.minX() && dst.frontX() <= src.maxX()
                    && dst.frontY() >= src.minY() && dst.frontY() <= src.maxY()) {
                    continue;
                }
                out.add(new InfraEdge(src.id, dst.id, ConnectionType.ITEM, p[2], combinedState(src, dst), "output", edgeCapacity(dst.blockName, ConnectionType.ITEM)));
            } else if (type == ConnectionType.LIQUID) {
                if (!dst.acceptsLiquids && !dst.isLiquidTransport()) continue;
                if ((dst.role == InfraNode.Role.LIQUID_CONDUIT || dst.role == InfraNode.Role.LIQUID_BRIDGE)
                    && dst.frontX() >= src.minX() && dst.frontX() <= src.maxX()
                    && dst.frontY() >= src.minY() && dst.frontY() <= src.maxY()) {
                    continue;
                }
                if (dst.role == InfraNode.Role.LIQUID_CONDUIT && "reinforced-conduit".equals(dst.blockName)
                    && dst.rotation != p[2]) {
                    continue;
                }
                out.add(new InfraEdge(src.id, dst.id, ConnectionType.LIQUID, p[2], combinedState(src, dst), "liquid-out", edgeCapacity(dst.blockName, ConnectionType.LIQUID)));
            }
        }
    }

    private void connectHeat(InfraNode src, List<InfraEdge> out) {
        // HeatRouter outputs on front, left, and right edges (all directions except back)
        if ("heat-router".equals(src.blockName)) {
            Set<String> seen = new HashSet<>();
            for (int offset : new int[]{0, 1, 3}) {
                connectHeatInDir(src, (src.rotation + offset) & 3, seen, out);
            }
            return;
        }
        connectHeatInDir(src, src.rotation, new HashSet<>(), out);
    }

    private void connectHeatInDir(InfraNode src, int dir, Set<String> seenHeatTargets, List<InfraEdge> out) {
        int dx = InfraNode.DX[dir & 3];
        int dy = InfraNode.DY[dir & 3];
        if (dx != 0) {
            int tx = dx > 0 ? src.maxX() + 1 : src.minX() - 1;
            for (int ty = src.minY(); ty <= src.maxY(); ty++) {
                InfraNode dst = nodeAt(tx, ty);
                if (dst != null && dst != src && dst.acceptsHeat
                    && !(dst.role == InfraNode.Role.HEAT_ROUTER && dst.rotation == ((dir + 2) & 3))
                    && seenHeatTargets.add(dst.id)) {
                    out.add(new InfraEdge(src.id, dst.id, ConnectionType.HEAT, dir, combinedState(src, dst), "heat"));
                }
            }
        } else {
            int ty = dy > 0 ? src.maxY() + 1 : src.minY() - 1;
            for (int tx = src.minX(); tx <= src.maxX(); tx++) {
                InfraNode dst = nodeAt(tx, ty);
                if (dst != null && dst != src && dst.acceptsHeat
                    && !(dst.role == InfraNode.Role.HEAT_ROUTER && dst.rotation == ((dir + 2) & 3))
                    && seenHeatTargets.add(dst.id)) {
                    out.add(new InfraEdge(src.id, dst.id, ConnectionType.HEAT, dir, combinedState(src, dst), "heat"));
                }
            }
        }
    }

    private void connectPowerNode(InfraNode node, List<InfraEdge> out) {
        if (node.powerRange <= 0) return;
        int edgeOffset = Math.max(0, (node.size - 1) / 2);
        for (int dir = 0; dir < 4; dir++) {
            int dx = InfraNode.DX[dir];
            int dy = InfraNode.DY[dir];
            for (int step = 1; step <= node.powerRange; step++) {
                int dist = edgeOffset + step;
                int tx = node.x + dx * dist;
                int ty = node.y + dy * dist;
                InfraNode hit = nodeAt(tx, ty);
                if (hit != null && hit != node) {
                    if (hit.isPowerInfra()) {
                        out.add(new InfraEdge(node.id, hit.id, ConnectionType.POWER, dir, combinedState(node, hit), "beam"));
                        break;
                    }
                    if (hit.blockName != null && hit.blockName.contains("insulated")) {
                        break;
                    }
                }
                if (Vars.world != null) {
                    Tile tile = Vars.world.tile(tx, ty);
                    if (tile == null) break;
                    if (tile.build != null && tile.build.isInsulated()) {
                        break;
                    }
                }
            }
        }
    }

    /** Nominal Erekir transport throughput (items/sec or liquid units/sec) for a block. */
    public static double edgeCapacity(String blockName, ConnectionType type) {
        if (type == ConnectionType.ITEM) {
            if ("surge-conveyor".equals(blockName) || "surge-router".equals(blockName)) return 50.0;
            return 15.0;
        }
        if (type == ConnectionType.LIQUID) {
            return 100.0;
        }
        return 0.0;
    }

    private static NodeState combinedState(InfraNode a, InfraNode b) {
        if (a.state == NodeState.MISSING || b.state == NodeState.MISSING) return NodeState.MISSING;
        if (a.state == NodeState.PLANNED || b.state == NodeState.PLANNED) return NodeState.PLANNED;
        return NodeState.EXISTING;
    }
}
