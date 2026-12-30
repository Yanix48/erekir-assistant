package erekirassistant.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates ports, transport direction, bridge reach, router connectivity,
 * source/consumer reachability, and route continuity on {@link InfrastructureGraph}.
 */
public final class InfrastructureGraphValidator {
    private InfrastructureGraphValidator() {}

    public record ValidationResult(
        ValidationStatus status,
        List<InfraIssue> issues,
        List<String> uncheckedSections
    ) {
        public ValidationResult {
            status = status == null ? ValidationStatus.NOT_CHECKED : status;
            issues = issues == null ? List.of() : List.copyOf(issues);
            uncheckedSections = uncheckedSections == null ? List.of() : List.copyOf(uncheckedSections);
        }

        public ValidationResult(List<InfraIssue> issues) {
            this(deriveStatus(issues, List.of()), issues, List.of());
        }

        private static ValidationStatus deriveStatus(List<InfraIssue> issues, List<String> unchecked) {
            if (unchecked != null && !unchecked.isEmpty()) return ValidationStatus.NOT_CHECKED;
            if (issues != null) {
                for (InfraIssue i : issues) {
                    if (i != null && i.isError()) return ValidationStatus.INVALID;
                }
            }
            return ValidationStatus.VALID;
        }

        public boolean valid() {
            if (status != ValidationStatus.VALID) return false;
            for (InfraIssue i : issues) {
                if (i.isError()) return false;
            }
            return true;
        }

        public List<String> errorMessages() {
            List<String> out = new ArrayList<>();
            for (InfraIssue i : issues) {
                if (i.isError()) out.add(i.message());
            }
            if (status == ValidationStatus.NOT_CHECKED && out.isEmpty()) {
                if (!uncheckedSections.isEmpty()) {
                    out.addAll(uncheckedSections);
                } else {
                    out.add("Инфраструктурный граф не проверен (NOT_CHECKED).");
                }
            }
            return out;
        }
    }

    public static ValidationResult validate(InfrastructureGraph graph) {
        return validate(graph, false);
    }

    /**
     * @param allowIntentionalOpenEnds when true, open-ended routes without a final consumer are
     *                                 downgraded from ERROR to WARNING (intentional staging/expansion).
     */
    public static ValidationResult validate(InfrastructureGraph graph, boolean allowIntentionalOpenEnds) {
        List<InfraIssue> issues = new ArrayList<>();
        List<String> unchecked = new ArrayList<>();
        if (graph == null) {
            unchecked.add("Граф инфраструктуры отсутствует (NOT_CHECKED).");
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, ConnectionType.ITEM, -1, -1, -1,
                "Граф инфраструктуры не построен — проверка не выполнена (NOT_CHECKED)."
            ));
            return new ValidationResult(ValidationStatus.NOT_CHECKED, issues, unchecked);
        }
        if (graph.nodes().isEmpty()) {
            unchecked.add("Граф инфраструктуры пуст — отсутствуют узлы для проверки (NOT_CHECKED).");
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, ConnectionType.ITEM, -1, -1, -1,
                "Граф инфраструктуры пуст — проверка не выполнена (NOT_CHECKED)."
            ));
            return new ValidationResult(ValidationStatus.NOT_CHECKED, issues, unchecked);
        }

        for (InfraNode node : graph.nodes()) {
            if (node.state != NodeState.PLANNED) continue;

            if (node.role == InfraNode.Role.ITEM_DUCT || node.role == InfraNode.Role.ITEM_UNLOADER) {
                validateDirectionalItem(graph, node, allowIntentionalOpenEnds, issues);
            } else if (node.role == InfraNode.Role.ITEM_ROUTER) {
                validateRouter(graph, node, ConnectionType.ITEM, issues);
            } else if (node.role == InfraNode.Role.LIQUID_CONDUIT) {
                validateDirectionalLiquid(graph, node, allowIntentionalOpenEnds, issues);
            } else if (node.role == InfraNode.Role.LIQUID_ROUTER) {
                validateRouter(graph, node, ConnectionType.LIQUID, issues);
            } else if (node.role == InfraNode.Role.ITEM_BRIDGE) {
                validateBridge(graph, node, ConnectionType.ITEM, issues);
            } else if (node.role == InfraNode.Role.LIQUID_BRIDGE) {
                validateBridge(graph, node, ConnectionType.LIQUID, issues);
            } else if (node.role == InfraNode.Role.FACTORY && (node.outputsItems || node.outputsLiquids)) {
                validateFactoryOutputs(graph, node, allowIntentionalOpenEnds, issues);
            }
        }

        validateLogisticsThroughput(graph, java.util.Map.of(), issues);

        boolean hasError = issues.stream().anyMatch(InfraIssue::isError);
        ValidationStatus status = hasError
            ? ValidationStatus.INVALID
            : (!unchecked.isEmpty() ? ValidationStatus.NOT_CHECKED : ValidationStatus.VALID);
        return new ValidationResult(status, issues, unchecked);
    }

    /**
     * Verifies that a route starting at {@code sourceNodeId} reaches {@code expectedTargetId}
     * over {@code type} edges.
     */
    public static boolean reachesTarget(
        InfrastructureGraph graph, String sourceNodeId, String expectedTargetId, ConnectionType type
    ) {
        if (graph == null || sourceNodeId == null || expectedTargetId == null) return false;
        Set<String> visited = new HashSet<>();
        ArrayDeque<String> q = new ArrayDeque<>();
        q.add(sourceNodeId);
        visited.add(sourceNodeId);
        while (!q.isEmpty()) {
            String cur = q.poll();
            if (expectedTargetId.equals(cur)) return true;
            for (InfraEdge e : graph.outgoing(cur)) {
                if (e.type() != type) continue;
                if (visited.add(e.targetId())) q.add(e.targetId());
            }
        }
        return false;
    }

    /**
     * Computes the maximum bottleneck throughput (items/sec or liquid/sec) from {@code sourceId}
     * to {@code targetId} over edges of {@code type}, or 0.0 if disconnected.
     */
    public static double bottleneckThroughput(
        InfrastructureGraph graph, String sourceId, String targetId, ConnectionType type
    ) {
        if (graph == null || sourceId == null || targetId == null || type == null) return 0.0;
        if (sourceId.equals(targetId)) return Double.POSITIVE_INFINITY;
        java.util.Map<String, Double> best = new java.util.HashMap<>();
        java.util.PriorityQueue<java.util.Map.Entry<String, Double>> pq =
            new java.util.PriorityQueue<>((a, b) -> Double.compare(b.getValue(), a.getValue()));
        best.put(sourceId, Double.POSITIVE_INFINITY);
        pq.add(java.util.Map.entry(sourceId, Double.POSITIVE_INFINITY));
        while (!pq.isEmpty()) {
            var cur = pq.poll();
            String id = cur.getKey();
            double cap = cur.getValue();
            if (targetId.equals(id)) return cap;
            if (cap < best.getOrDefault(id, 0.0) - 1e-9) continue;
            for (InfraEdge e : graph.outgoing(id)) {
                if (e.type() != type) continue;
                double edgeCap = e.throughputPerSec() > 0 ? e.throughputPerSec()
                    : InfrastructureGraph.edgeCapacity(e.detail(), type);
                double nextCap = Math.min(cap, edgeCap);
                if (nextCap > best.getOrDefault(e.targetId(), 0.0)) {
                    best.put(e.targetId(), nextCap);
                    pq.add(java.util.Map.entry(e.targetId(), nextCap));
                }
            }
        }
        return 0.0;
    }

    private static void validateFactoryOutputs(
        InfrastructureGraph g, InfraNode factory, boolean allowOpenEnds, List<InfraIssue> issues
    ) {
        if (factory.outputsItems) {
            boolean hasItemOut = false;
            for (InfraEdge out : g.outgoing(factory.id)) {
                if (out.type() != ConnectionType.ITEM) continue;
                InfraNode dst = g.node(out.targetId());
                if (dst != null && (!dst.isItemTransport() || hasDownstreamConsumer(g, dst, ConnectionType.ITEM))) {
                    hasItemOut = true;
                    break;
                }
            }
            if (!hasItemOut) {
                issues.add(new InfraIssue(
                    allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                    ConnectionType.ITEM, factory.stepIndex, factory.x, factory.y,
                    "Шаг " + (factory.stepIndex + 1) + ": завод «" + factory.blockName
                        + "» не имеет выходящего маршрута продукции (" + factory.x + ", " + factory.y + ")"
                ));
            }
        }
        if (factory.outputsLiquids) {
            boolean hasLiqOut = false;
            for (InfraEdge out : g.outgoing(factory.id)) {
                if (out.type() != ConnectionType.LIQUID) continue;
                InfraNode dst = g.node(out.targetId());
                if (dst != null && (!dst.isLiquidTransport() || hasDownstreamConsumer(g, dst, ConnectionType.LIQUID))) {
                    hasLiqOut = true;
                    break;
                }
            }
            if (!hasLiqOut) {
                issues.add(new InfraIssue(
                    allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                    ConnectionType.LIQUID, factory.stepIndex, factory.x, factory.y,
                    "Шаг " + (factory.stepIndex + 1) + ": завод «" + factory.blockName
                        + "» не имеет выходящего жидкостного маршрута (" + factory.x + ", " + factory.y + ")"
                ));
            }
        }
    }

    private static void validateDirectionalItem(
        InfrastructureGraph g, InfraNode node, boolean allowOpenEnds, List<InfraIssue> issues
    ) {
        InfraNode front = g.nodeAt(node.frontX(), node.frontY());
        if (front != null && front != node) {
            if (front.isLiquidTransport()) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.ITEM, node.stepIndex, node.x, node.y,
                    "Шаг " + (node.stepIndex + 1) + ": предметный конвейер упирается в жидкостную трубу ("
                        + node.x + ", " + node.y + ")"
                ));
                return;
            }
            if ((front.role == InfraNode.Role.ITEM_DUCT
                || front.role == InfraNode.Role.ITEM_UNLOADER
                || front.role == InfraNode.Role.ITEM_BRIDGE)
                && front.rotation == ((node.rotation + 2) & 3)) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.ITEM, node.stepIndex, node.x, node.y,
                    "Шаг " + (node.stepIndex + 1) + ": встречное направление конвейеров ("
                        + node.x + ", " + node.y + ")"
                ));
                return;
            }
        }

        if (g.outgoing(node.id).isEmpty()) {
            issues.add(new InfraIssue(
                allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                ConnectionType.ITEM, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": оборванный конвейер без потребителя ("
                    + node.x + ", " + node.y + ")"
            ));
            return;
        }

        if (!hasDownstreamConsumer(g, node, ConnectionType.ITEM)) {
            issues.add(new InfraIssue(
                allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                ConnectionType.ITEM, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": предметная линия не доходит до конечного потребителя ("
                    + node.x + ", " + node.y + ")"
            ));
            return;
        }

        if (!hasUpstreamItemSource(g, node)) {
            issues.add(new InfraIssue(
                InfraIssue.Severity.WARNING, ConnectionType.ITEM, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": предметная линия без источника ("
                    + node.x + ", " + node.y + ")"
            ));
        }
    }

    private static void validateDirectionalLiquid(
        InfrastructureGraph g, InfraNode node, boolean allowOpenEnds, List<InfraIssue> issues
    ) {
        InfraNode front = g.nodeAt(node.frontX(), node.frontY());
        if (front != null && front != node) {
            if (front.isItemTransport()) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.LIQUID, node.stepIndex, node.x, node.y,
                    "Шаг " + (node.stepIndex + 1) + ": труба упирается в предметный конвейер ("
                        + node.x + ", " + node.y + ")"
                ));
                return;
            }
            if ((front.role == InfraNode.Role.LIQUID_CONDUIT || front.role == InfraNode.Role.LIQUID_BRIDGE)
                && front.rotation == ((node.rotation + 2) & 3)) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.LIQUID, node.stepIndex, node.x, node.y,
                    "Шаг " + (node.stepIndex + 1) + ": встречное направление труб ("
                        + node.x + ", " + node.y + ")"
                ));
                return;
            }
        }

        if (g.outgoing(node.id).isEmpty()) {
            issues.add(new InfraIssue(
                allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                ConnectionType.LIQUID, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": оборванная труба без потребителя ("
                    + node.x + ", " + node.y + ")"
            ));
            return;
        }

        if (!hasDownstreamConsumer(g, node, ConnectionType.LIQUID)) {
            issues.add(new InfraIssue(
                allowOpenEnds ? InfraIssue.Severity.WARNING : InfraIssue.Severity.ERROR,
                ConnectionType.LIQUID, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": жидкостная линия не доходит до конечного потребителя ("
                    + node.x + ", " + node.y + ")"
            ));
            return;
        }

        if (!hasUpstreamLiquidSource(g, node)) {
            issues.add(new InfraIssue(
                InfraIssue.Severity.WARNING, ConnectionType.LIQUID, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": жидкостная линия без источника ("
                    + node.x + ", " + node.y + ")"
            ));
        }
    }

    private static void validateRouter(
        InfrastructureGraph g, InfraNode node, ConnectionType type, List<InfraIssue> issues
    ) {
        if (g.incoming(node.id).isEmpty()) {
            issues.add(new InfraIssue(
                InfraIssue.Severity.WARNING, type, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": маршрутизатор «" + node.blockName
                    + "» не имеет входящего потока (" + node.x + ", " + node.y + ")"
            ));
        }
        if (g.outgoing(node.id).isEmpty()) {
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, type, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": маршрутизатор «" + node.blockName
                    + "» не имеет выходящего соединения (" + node.x + ", " + node.y + ")"
            ));
        }
    }

    private static void validateBridge(
        InfrastructureGraph g, InfraNode node, ConnectionType type, List<InfraIssue> issues
    ) {
        if (g.outgoing(node.id).isEmpty()) {
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, type, node.stepIndex, node.x, node.y,
                "Шаг " + (node.stepIndex + 1) + ": мост не соединён с ответным мостом или целью в радиусе "
                    + InfrastructureGraph.BRIDGE_MAX_RANGE + " (" + node.x + ", " + node.y + ")"
            ));
        }
    }

    private static boolean hasUpstreamItemSource(InfrastructureGraph g, InfraNode start) {
        Set<String> visited = new HashSet<>();
        ArrayDeque<InfraNode> q = new ArrayDeque<>();
        q.add(start);
        visited.add(start.id);
        while (!q.isEmpty()) {
            InfraNode cur = q.poll();
            if (cur.role == InfraNode.Role.DRILL
                || cur.role == InfraNode.Role.CORE
                || (cur.role == InfraNode.Role.FACTORY && cur.outputsItems)) {
                return true;
            }
            if (cur.role == InfraNode.Role.ITEM_UNLOADER) {
                int bx = cur.x - InfraNode.DX[cur.rotation & 3];
                int by = cur.y - InfraNode.DY[cur.rotation & 3];
                InfraNode back = g.nodeAt(bx, by);
                if (back != null && (back.role == InfraNode.Role.CORE || back.role == InfraNode.Role.FACTORY)) {
                    return true;
                }
            }
            for (InfraEdge in : g.incoming(cur.id)) {
                if (in.type() != ConnectionType.ITEM) continue;
                InfraNode src = g.node(in.sourceId());
                if (src != null && visited.add(src.id)) q.add(src);
            }
        }
        return false;
    }

    private static boolean hasUpstreamLiquidSource(InfrastructureGraph g, InfraNode start) {
        Set<String> visited = new HashSet<>();
        ArrayDeque<InfraNode> q = new ArrayDeque<>();
        q.add(start);
        visited.add(start.id);
        while (!q.isEmpty()) {
            InfraNode cur = q.poll();
            if (cur.role == InfraNode.Role.LIQUID_PUMP
                || (cur.role == InfraNode.Role.FACTORY && cur.outputsLiquids)) {
                return true;
            }
            for (InfraEdge in : g.incoming(cur.id)) {
                if (in.type() != ConnectionType.LIQUID) continue;
                InfraNode src = g.node(in.sourceId());
                if (src != null && visited.add(src.id)) q.add(src);
            }
        }
        return false;
    }

    private static boolean hasDownstreamConsumer(InfrastructureGraph g, InfraNode start, ConnectionType type) {
        Set<String> visited = new HashSet<>();
        ArrayDeque<InfraNode> q = new ArrayDeque<>();
        q.add(start);
        visited.add(start.id);
        while (!q.isEmpty()) {
            InfraNode cur = q.poll();
            if (cur != start) {
                boolean isTransport = type == ConnectionType.ITEM ? cur.isItemTransport() : cur.isLiquidTransport();
                if (!isTransport) {
                    return true;
                }
            }
            for (InfraEdge out : g.outgoing(cur.id)) {
                if (out.type() != type) continue;
                InfraNode dst = g.node(out.targetId());
                if (dst != null && visited.add(dst.id)) q.add(dst);
            }
        }
        return false;
    }

    public static ValidationResult validateWithThroughput(
        InfrastructureGraph graph, java.util.Map<String, Double> sourceRatesPerSec
    ) {
        if (graph == null || graph.nodes().isEmpty()) {
            return validate(graph, false);
        }
        ValidationResult base = validate(graph, false);
        List<InfraIssue> issues = new ArrayList<>(base.issues());
        validateLogisticsThroughput(graph, sourceRatesPerSec != null ? sourceRatesPerSec : java.util.Map.of(), issues);
        boolean hasError = issues.stream().anyMatch(InfraIssue::isError);
        ValidationStatus status = hasError
            ? ValidationStatus.INVALID
            : (!base.uncheckedSections().isEmpty() ? ValidationStatus.NOT_CHECKED : ValidationStatus.VALID);
        return new ValidationResult(status, issues, base.uncheckedSections());
    }

    public static void validateLogisticsThroughput(
        InfrastructureGraph graph,
        java.util.Map<String, Double> customSourceRates,
        List<InfraIssue> issues
    ) {
        if (graph == null || issues == null) return;
        java.util.Map<String, Double> itemLoad = new java.util.HashMap<>();
        java.util.Map<String, Double> liquidLoad = new java.util.HashMap<>();

        for (InfraNode src : graph.nodes()) {
            if (src.role != InfraNode.Role.FACTORY && src.role != InfraNode.Role.DRILL
                && src.role != InfraNode.Role.LIQUID_PUMP) {
                continue;
            }
            if (src.outputsItems) {
                double rate = resolveSourceRate(src, ConnectionType.ITEM, customSourceRates);
                if (rate > 0.0) {
                    propagateLoad(graph, src.id, rate, ConnectionType.ITEM, itemLoad);
                }
            }
            if (src.outputsLiquids) {
                double rate = resolveSourceRate(src, ConnectionType.LIQUID, customSourceRates);
                if (rate > 0.0) {
                    propagateLoad(graph, src.id, rate, ConnectionType.LIQUID, liquidLoad);
                }
            }
        }

        checkLoadExceedsCapacity(graph, itemLoad, ConnectionType.ITEM, issues);
        checkLoadExceedsCapacity(graph, liquidLoad, ConnectionType.LIQUID, issues);
    }

    private static void propagateLoad(
        InfrastructureGraph graph,
        String startId,
        double initialRate,
        ConnectionType type,
        java.util.Map<String, Double> loadMap
    ) {
        java.util.Map<String, Double> branchFlow = new java.util.HashMap<>();
        ArrayDeque<String> q = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        branchFlow.put(startId, initialRate);
        q.add(startId);
        visited.add(startId);

        while (!q.isEmpty()) {
            String curId = q.poll();
            double flow = branchFlow.getOrDefault(curId, 0.0);
            if (flow <= 1e-6) continue;

            List<InfraEdge> outs = new ArrayList<>();
            for (InfraEdge e : graph.outgoing(curId)) {
                if (e.type() == type) outs.add(e);
            }
            if (outs.isEmpty()) continue;

            double perOut = flow / outs.size();
            for (InfraEdge e : outs) {
                InfraNode dst = graph.node(e.targetId());
                if (dst == null) continue;
                boolean isTransport = type == ConnectionType.ITEM ? dst.isItemTransport() : dst.isLiquidTransport();
                if (!isTransport) continue;
                loadMap.merge(dst.id, perOut, Double::sum);
                if (visited.add(dst.id)) {
                    branchFlow.put(dst.id, perOut);
                    q.add(dst.id);
                }
            }
        }
    }

    private static void checkLoadExceedsCapacity(
        InfrastructureGraph graph,
        java.util.Map<String, Double> loadMap,
        ConnectionType type,
        List<InfraIssue> issues
    ) {
        for (java.util.Map.Entry<String, Double> e : loadMap.entrySet()) {
            InfraNode node = graph.node(e.getKey());
            if (node == null) continue;
            double load = e.getValue();
            double cap = InfrastructureGraph.edgeCapacity(node.blockName, type);
            if (cap > 0.0 && load > cap + 0.05) {
                String msg = (node.stepIndex >= 0 ? "Шаг " + (node.stepIndex + 1) + ": " : "")
                    + "узкое место логистики «" + node.blockName + "» на (" + node.x + ", " + node.y
                    + ") — нагрузка " + String.format(java.util.Locale.US, "%.1f", load)
                    + "/с > пропускная способность " + String.format(java.util.Locale.US, "%.1f", cap) + "/с.";
                boolean alreadyReported = issues.stream().anyMatch(i -> i.message().equals(msg));
                if (!alreadyReported) {
                    issues.add(new InfraIssue(
                        InfraIssue.Severity.ERROR, type, node.stepIndex, node.x, node.y, msg
                    ));
                }
            }
        }
    }

    private static double resolveSourceRate(
        InfraNode node, ConnectionType type, java.util.Map<String, Double> customSourceRates
    ) {
        if (customSourceRates != null && customSourceRates.containsKey(node.id)) {
            Double v = customSourceRates.get(node.id);
            return v != null ? Math.max(0.0, v) : 0.0;
        }
        String name = node.blockName == null ? "" : node.blockName;
        if (type == ConnectionType.ITEM) {
            return switch (name) {
                case "plasma-bore" -> 4.0;
                case "large-plasma-bore" -> 10.0;
                case "cliff-crusher" -> 3.0;
                case "large-cliff-crusher" -> 8.0;
                case "impact-drill" -> 12.0;
                case "eruption-drill" -> 24.0;
                case "silicon-arc-furnace" -> 4.8;
                case "oxide-chamber", "oxidation-chamber" -> 0.5;
                case "carbide-crucible" -> 1.78;
                case "phase-synthesizer" -> 2.0;
                case "surge-crucible" -> 1.33;
                default -> 0.0;
            };
        }
        return switch (name) {
            case "reinforced-pump" -> 20.0;
            case "electrolyzer" -> 10.0;
            case "atmospheric-concentrator" -> 16.0;
            case "cyanogen-synthesizer" -> 12.0;
            default -> 0.0;
        };
    }

}
