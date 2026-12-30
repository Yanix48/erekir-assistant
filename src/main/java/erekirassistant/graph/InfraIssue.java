package erekirassistant.graph;

/** Structured diagnostic issue discovered during infrastructure graph port or route validation. */
public record InfraIssue(
    Severity severity,
    ConnectionType type,
    int stepIndex,
    int x,
    int y,
    String message
) {
    public enum Severity {
        ERROR,
        WARNING
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }
}
