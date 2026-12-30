package erekirassistant.graph;

/** Directed or undirected connection between two nodes in the unified infrastructure graph. */
public record InfraEdge(
    String sourceId,
    String targetId,
    ConnectionType type,
    int direction,
    NodeState state,
    String detail,
    double throughputPerSec
) {
    public InfraEdge(
        String sourceId,
        String targetId,
        ConnectionType type,
        int direction,
        NodeState state,
        String detail
    ) {
        this(sourceId, targetId, type, direction, state, detail, 0.0);
    }

    public InfraEdge {
        if (sourceId == null || targetId == null || type == null || state == null) {
            throw new IllegalArgumentException("InfraEdge fields must be non-null");
        }
        detail = detail == null ? "" : detail;
        if (throughputPerSec < 0.0) throughputPerSec = 0.0;
    }
}
