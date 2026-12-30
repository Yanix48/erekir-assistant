package erekirassistant.automation;

import erekirassistant.autopilot.AutopilotController;
import erekirassistant.planning.PlanExecutor;

/**
 * Single authoritative owner of autonomous base control.
 */
public final class AutomationCoordinator {
    public enum Mode {
        NONE,
        JAVA_AUTOPILOT
    }

    private final AutopilotController javaAutopilot;
    private final PlanExecutor executor;
    private Mode activeMode = Mode.NONE;

    public AutomationCoordinator(
        AutopilotController javaAutopilot,
        PlanExecutor executor
    ) {
        this.javaAutopilot = javaAutopilot;
        this.executor = executor;
    }

    public Mode activeMode() {
        syncFromControllers();
        return activeMode;
    }

    public void activate(Mode mode) {
        Mode target = mode == null ? Mode.NONE : mode;
        if (target == Mode.JAVA_AUTOPILOT) {
            if (javaAutopilot != null && !javaAutopilot.isEnabled()) {
                javaAutopilot.setEnabled(true);
            }
            activeMode = (javaAutopilot != null && javaAutopilot.isEnabled()) ? Mode.JAVA_AUTOPILOT : Mode.NONE;
        } else {
            if (javaAutopilot != null && javaAutopilot.isEnabled()) javaAutopilot.setEnabled(false);
            activeMode = Mode.NONE;
        }
    }

    public void update() {
        syncFromControllers();
        if (activeMode == Mode.JAVA_AUTOPILOT && javaAutopilot != null) {
            javaAutopilot.update();
        }
    }

    public void reset() {
        activeMode = Mode.NONE;
        if (javaAutopilot != null) javaAutopilot.reset();
        if (executor != null && executor.isRunning()) {
            executor.cancel();
        }
    }

    private void syncFromControllers() {
        boolean javaOn = javaAutopilot != null && javaAutopilot.isEnabled();
        activeMode = javaOn ? Mode.JAVA_AUTOPILOT : Mode.NONE;
    }
}
