package erekirassistant.planning;

import java.util.List;

/** Structured post-execution and post-verification summary for a completed or partial plan. */
public record PlanExecutionReport(
    String planTitle,
    PlanExecutionOutcome outcome,
    int totalSteps,
    int builtCount,
    int skippedCount,
    int deferredResolvedCount,
    int verifiedFactories,
    int readyFactories,
    int verifiedDrills,
    int readyDrills,
    List<String> issues
) {
    public PlanExecutionReport {
        planTitle = planTitle == null ? "" : planTitle;
        outcome = outcome == null ? PlanExecutionOutcome.NONE : outcome;
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    public boolean fullyHealthy() {
        return outcome == PlanExecutionOutcome.SUCCEEDED
            && skippedCount == 0
            && readyFactories >= verifiedFactories
            && readyDrills >= verifiedDrills
            && issues.isEmpty();
    }

    public String summaryText() {
        StringBuilder msg = new StringBuilder();
        msg.append("План «").append(planTitle).append("» ");
        msg.append(skippedCount > 0 ? "завершён частично" : "завершён успешно");
        msg.append(": построено ").append(builtCount);
        if (deferredResolvedCount > 0) msg.append(", с повтора ").append(deferredResolvedCount);
        if (skippedCount > 0) msg.append(", пропущено ").append(skippedCount);
        if (verifiedDrills > 0) {
            msg.append(" | буры: ").append(readyDrills).append("/").append(verifiedDrills);
        }
        if (verifiedFactories > 0) {
            msg.append(" | заводы: ").append(readyFactories).append("/").append(verifiedFactories);
        }
        return msg.toString();
    }
}
