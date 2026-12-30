package erekirassistant.graph;

import erekirassistant.planning.PlanStep;
import mindustry.Vars;
import mindustry.world.Block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Directed graph for Erekir payload logistics (unit factories, refabricators,
 * unit assemblers, constructors, payload conveyors, routers, loaders, and mass drivers).
 * Validates footprint alignment, facing direction, payload size compatibility, and reachability.
 */
public final class PayloadNetworkGraph {
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};

    public enum Kind {
        PRODUCER,
        REFABRICATOR,
        CONVEYOR,
        ROUTER,
        LOADER,
        UNLOADER,
        CONSTRUCTOR,
        ASSEMBLER,
        MASS_DRIVER
    }

    public record PayloadNode(
        String id,
        String blockName,
        int x,
        int y,
        int size,
        int sizeOffset,
        int rotation,
        Kind kind,
        int maxPayloadSize,
        boolean outputsPayload,
        boolean acceptsPayload
    ) {
        public int minX() { return x + sizeOffset; }
        public int minY() { return y + sizeOffset; }
        public int maxX() { return minX() + size - 1; }
        public int maxY() { return minY() + size - 1; }
    }

    public record PayloadEdge(
        String sourceId,
        String targetId,
        int direction,
        int maxPayloadSize,
        boolean valid
    ) {}

    private final List<PayloadNode> nodes;
    private final Map<String, PayloadNode> byId;
    private final Map<Long, PayloadNode> byTile;
    private final List<PayloadEdge> edges;
    private final Map<String, List<PayloadEdge>> outgoing;

    private PayloadNetworkGraph(List<PayloadNode> nodes) {
        this.nodes = nodes == null ? List.of() : List.copyOf(nodes);
        this.byId = new HashMap<>();
        this.byTile = new HashMap<>();
        this.outgoing = new HashMap<>();
        List<PayloadEdge> built = new ArrayList<>();

        for (PayloadNode n : this.nodes) {
            byId.put(n.id(), n);
            for (int tx = n.minX(); tx <= n.maxX(); tx++) {
                for (int ty = n.minY(); ty <= n.maxY(); ty++) {
                    byTile.put(InfraNode.pack(tx, ty), n);
                }
            }
        }

        buildEdges(built);
        this.edges = Collections.unmodifiableList(built);
        for (PayloadEdge e : this.edges) {
            outgoing.computeIfAbsent(e.sourceId(), k -> new ArrayList<>()).add(e);
        }
    }

    public static PayloadNetworkGraph fromNodes(List<PayloadNode> nodes) {
        return new PayloadNetworkGraph(nodes);
    }

    public static PayloadNetworkGraph fromPlanSteps(List<PlanStep> steps) {
        if (steps == null || steps.isEmpty()) return new PayloadNetworkGraph(List.of());
        List<PayloadNode> list = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            PlanStep st = steps.get(i);
            if (st == null) continue;
            PayloadNode node = toPayloadNode("step-" + i, st);
            if (node != null) list.add(node);
        }
        return new PayloadNetworkGraph(list);
    }

    private static PayloadNode toPayloadNode(String id, PlanStep st) {
        String name = st.blockName();
        if (name == null) return null;
        Kind kind = classifyKind(name);
        if (kind == null) return null;

        int size = defaultSize(name);
        int off = -(size - 1) / 2;
        if (Vars.content != null) {
            Block b = Vars.content.block(name);
            if (b != null) {
                size = b.size;
                off = b.sizeOffset;
            }
        }
        int maxPayload = defaultMaxPayloadSize(name, size);
        boolean outputs = true;
        boolean accepts = kind != Kind.PRODUCER && kind != Kind.CONSTRUCTOR;
        return new PayloadNode(id, name, st.x(), st.y(), size, off, st.rotation() & 3, kind, maxPayload, outputs, accepts);
    }

    public static Kind classifyKind(String blockName) {
        if (blockName == null) return null;
        return switch (blockName) {
            case "tank-fabricator", "ship-fabricator", "mech-fabricator" -> Kind.PRODUCER;
            case "tank-refabricator", "ship-refabricator", "mech-refabricator",
                 "prime-refabricator" -> Kind.REFABRICATOR;
            case "tank-assembler", "ship-assembler", "mech-assembler" -> Kind.ASSEMBLER;
            case "constructor", "large-constructor" -> Kind.CONSTRUCTOR;
            case "reinforced-payload-conveyor" -> Kind.CONVEYOR;
            case "reinforced-payload-router" -> Kind.ROUTER;
            case "payload-loader" -> Kind.LOADER;
            case "payload-unloader" -> Kind.UNLOADER;
            case "payload-mass-driver", "large-payload-mass-driver" -> Kind.MASS_DRIVER;
            default -> null;
        };
    }

    private static int defaultSize(String blockName) {
        return switch (blockName) {
            case "tank-assembler", "ship-assembler", "mech-assembler", "large-constructor", "prime-refabricator", "large-payload-mass-driver" -> 5;
            case "tank-refabricator", "ship-refabricator", "mech-refabricator", "tank-fabricator", "ship-fabricator", "mech-fabricator",
                 "constructor", "reinforced-payload-conveyor", "reinforced-payload-router",
                 "payload-loader", "payload-unloader", "payload-mass-driver" -> 3;
            default -> 3;
        };
    }

    private static int defaultMaxPayloadSize(String blockName, int blockSize) {
        return switch (blockName) {
            case "reinforced-payload-conveyor", "reinforced-payload-router",
                 "payload-loader", "payload-unloader" -> 3;
            case "constructor" -> 2;
            case "large-constructor" -> 3;
            case "large-payload-mass-driver" -> 4;
            case "prime-refabricator" -> 3;
            case "tank-assembler", "ship-assembler", "mech-assembler" -> 5;
            default -> blockSize;
        };
    }

    public List<PayloadNode> nodes() { return nodes; }
    public List<PayloadEdge> edges() { return edges; }
    public PayloadNode node(String id) { return byId.get(id); }
    public PayloadNode nodeAt(int x, int y) { return byTile.get(InfraNode.pack(x, y)); }
    public List<PayloadEdge> outgoing(String id) { return outgoing.getOrDefault(id, List.of()); }

    private void buildEdges(List<PayloadEdge> out) {
        for (PayloadNode src : nodes) {
            if (!src.outputsPayload()) continue;
            if (src.kind() == Kind.ROUTER) {
                for (int dir = 0; dir < 4; dir++) {
                    connectInDirection(src, dir, out);
                }
            } else {
                connectInDirection(src, src.rotation(), out);
            }
        }
    }

    private void connectInDirection(PayloadNode src, int dir, List<PayloadEdge> out) {
        int dx = DX[dir & 3];
        int dy = DY[dir & 3];
        Set<String> seenTargets = new HashSet<>();

        for (int tx = src.minX(); tx <= src.maxX(); tx++) {
            for (int ty = src.minY(); ty <= src.maxY(); ty++) {
                boolean onExitEdge = (dx > 0 && tx == src.maxX())
                    || (dx < 0 && tx == src.minX())
                    || (dy > 0 && ty == src.maxY())
                    || (dy < 0 && ty == src.minY());
                if (!onExitEdge) continue;

                PayloadNode dst = byTile.get(InfraNode.pack(tx + dx, ty + dy));
                if (dst == null || dst == src || !dst.acceptsPayload()) continue;
                if (src.kind() == Kind.ROUTER && dst.outputsPayload() && dst.kind() != Kind.ROUTER
                    && dst.rotation() == ((dir + 2) & 3)) {
                    continue; // Block feeds INTO this router, not an outgoing edge
                }
                if (!seenTargets.add(dst.id())) continue;

                boolean opposing = (dst.kind() == Kind.CONVEYOR
                    || dst.kind() == Kind.REFABRICATOR
                    || dst.kind() == Kind.ASSEMBLER
                    || dst.kind() == Kind.LOADER
                    || dst.kind() == Kind.UNLOADER
                    || dst.kind() == Kind.MASS_DRIVER)
                    && dst.rotation() == ((dir + 2) & 3);
                boolean sizeOk = dst.maxPayloadSize() >= src.maxPayloadSize();
                boolean valid = !opposing && sizeOk;
                out.add(new PayloadEdge(src.id(), dst.id(), dir, Math.min(src.maxPayloadSize(), dst.maxPayloadSize()), valid));
            }
        }
    }

    public boolean reachesTarget(String sourceId, String targetId) {
        if (sourceId == null || targetId == null) return false;
        Set<String> visited = new HashSet<>();
        ArrayDeque<String> q = new ArrayDeque<>();
        q.add(sourceId);
        visited.add(sourceId);
        while (!q.isEmpty()) {
            String cur = q.poll();
            if (targetId.equals(cur)) return true;
            for (PayloadEdge e : outgoing(cur)) {
                if (!e.valid()) continue;
                if (visited.add(e.targetId())) q.add(e.targetId());
            }
        }
        return false;
    }

    /** Validates payload network integrity: broken links, opposing conveyors, and size mismatches. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        for (PayloadEdge e : edges) {
            if (!e.valid()) {
                PayloadNode s = byId.get(e.sourceId());
                PayloadNode t = byId.get(e.targetId());
                errors.add("Несовместимое или встречное payload-соединение: "
                    + (s != null ? s.blockName() : e.sourceId()) + " -> "
                    + (t != null ? t.blockName() : e.targetId()) + ".");
            }
        }
        List<PayloadNode> sinks = new ArrayList<>();
        for (PayloadNode n : nodes) {
            if (n.kind() == Kind.ASSEMBLER || n.kind() == Kind.REFABRICATOR
                || n.kind() == Kind.LOADER || n.kind() == Kind.MASS_DRIVER
                || n.kind() == Kind.UNLOADER) {
                sinks.add(n);
            }
        }
        for (PayloadNode n : nodes) {
            if ((n.kind() == Kind.CONVEYOR || n.kind() == Kind.CONSTRUCTOR)
                && outgoing(n.id()).isEmpty()) {
                errors.add("Payload-узел «" + n.blockName() + "» на (" + n.x() + ", " + n.y() + ") не имеет выхода.");
            } else if (!sinks.isEmpty() && (n.kind() == Kind.CONVEYOR || n.kind() == Kind.CONSTRUCTOR)) {
                boolean reachesAny = false;
                for (PayloadNode sink : sinks) {
                    if (reachesTarget(n.id(), sink.id())) {
                        reachesAny = true;
                        break;
                    }
                }
                if (!reachesAny) {
                    errors.add("Payload-узел «" + n.blockName() + "» на (" + n.x() + ", " + n.y() + ") не достигает ни одного потребителя payload.");
                }
            }
        }
        return errors;
    }
}
