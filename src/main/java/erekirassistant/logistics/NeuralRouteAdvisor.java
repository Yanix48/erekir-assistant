package erekirassistant.logistics;

import arc.Core;

/**
 * Lightweight pure-Java 7->10->1 MLP route advisor for Erekir logistics pathfinding.
 * Runs completely offline in microseconds per tile and can be toggled off without
 * altering standard A* behavior (returns 0.0 when disabled).
 */
public final class NeuralRouteAdvisor {
    private static final String SETTINGS_KEY = "erekir-assistant-neural-routing";
    private static final String W2_KEY = "erekir-assistant-neural-w2";
    private static final String B2_KEY = "erekir-assistant-neural-b2";
    private static final int INPUTS = 7;
    private static final int HIDDEN = 10;
    private static final double MAX_COST_BONUS = 10.0;
    private static final double LEARNING_RATE = 0.015;

    private static volatile boolean fallbackEnabled = true;

    // Input -> Hidden weights (7 x 10):
    // Features: [0]=goalProgress, [1]=threatProximity, [2]=ductCrowding,
    // [3]=coreCrowding, [4]=factoryCrowding, [5]=turnChange, [6]=isBridge
    private static final double[][] W1 = {
        {-0.65,  0.40, -0.35,  0.25, -0.50,  0.15, -0.45,  0.30, -0.55,  0.20}, // goalProgress (good -> lower cost)
        { 1.45, -1.10,  1.25, -0.95,  1.30,  0.85,  1.15, -1.05,  1.40,  0.90}, // threatProximity (bad -> higher cost)
        { 0.55, -0.45,  0.60, -0.30,  0.40,  0.35,  0.50, -0.40,  0.45,  0.25}, // ductCrowding
        { 0.80, -0.65,  0.70, -0.50,  0.75,  0.45,  0.60, -0.55,  0.85,  0.40}, // coreCrowding
        { 0.95, -0.80,  0.90, -0.70,  0.85,  0.65,  0.75, -0.60,  0.95,  0.55}, // factoryCrowding
        { 0.35, -0.25,  0.30, -0.20,  0.25,  0.15,  0.30, -0.15,  0.25,  0.20}, // turnChange
        { 0.30, -0.15,  0.25, -0.10,  0.20,  0.15,  0.20, -0.15,  0.25,  0.10}  // isBridge
    };

    private static final double[] B1 = {
        -0.45, 0.35, -0.40, 0.30, -0.35, -0.25, -0.30, 0.25, -0.40, -0.20
    };

    // Hidden -> Output weights (10)
    private static final double[] DEFAULT_W2 = {
        0.95, -0.85, 0.80, -0.70, 0.90, 0.55, 0.75, -0.65, 0.95, 0.50
    };
    private static final double DEFAULT_B2 = -0.55;

    private static final double[] W2 = DEFAULT_W2.clone();
    private static double b2 = DEFAULT_B2;
    private static boolean weightsLoaded = false;

    private NeuralRouteAdvisor() {}

    public static boolean isEnabled() {
        if (Core.settings != null) {
            return Core.settings.getBool(SETTINGS_KEY, true);
        }
        return fallbackEnabled;
    }

    public static void setEnabled(boolean enabled) {
        fallbackEnabled = enabled;
        if (Core.settings != null) {
            Core.settings.put(SETTINGS_KEY, enabled);
        }
    }

    public static boolean toggle() {
        boolean next = !isEnabled();
        setEnabled(next);
        return next;
    }

    /**
     * Computes an extra routing cost in [0, MAX_COST_BONUS].
     * Returns 0.0 immediately when disabled so standard A* is completely unchanged.
     */
    public static synchronized void resetWeights() {
        System.arraycopy(DEFAULT_W2, 0, W2, 0, HIDDEN);
        b2 = DEFAULT_B2;
        weightsLoaded = true;
        if (Core.settings != null) {
            Core.settings.remove(W2_KEY);
            Core.settings.remove(B2_KEY);
        }
    }

    private static void ensureLoaded() {
        if (weightsLoaded) return;
        weightsLoaded = true;
        if (Core.settings == null) return;
        String raw = Core.settings.getString(W2_KEY, "");
        if (raw != null && !raw.isEmpty()) {
            String[] parts = raw.split(",");
            if (parts.length == HIDDEN) {
                try {
                    for (int i = 0; i < HIDDEN; i++) {
                        W2[i] = clampWeight(Double.parseDouble(parts[i]));
                    }
                    b2 = clampWeight(Core.settings.getFloat(B2_KEY, (float)DEFAULT_B2));
                } catch (NumberFormatException ignored) {
                    System.arraycopy(DEFAULT_W2, 0, W2, 0, HIDDEN);
                    b2 = DEFAULT_B2;
                }
            }
        }
    }

    private static void saveWeights() {
        if (Core.settings == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < HIDDEN; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.ROOT, "%.4f", W2[i]));
        }
        Core.settings.put(W2_KEY, sb.toString());
        Core.settings.put(B2_KEY, (float)b2);
    }

    public static double scoreStep(
        double goalProgress,
        double threatProximity,
        double ductCrowding,
        double coreCrowding,
        double factoryCrowding,
        double turnChange,
        double isBridge
    ) {
        if (!isEnabled()) return 0.0;
        ensureLoaded();
        double[] x = {
            clamp01(goalProgress),
            clamp01(threatProximity),
            clamp01(ductCrowding),
            clamp01(coreCrowding),
            clamp01(factoryCrowding),
            clamp01(turnChange),
            clamp01(isBridge)
        };
        return forward(x) * MAX_COST_BONUS;
    }

    /** Optional lightweight online adaptation when a route succeeds or fails. */
    public static synchronized void reinforce(double[] features, boolean routeSucceeded) {
        if (!isEnabled() || features == null || features.length != INPUTS) return;
        ensureLoaded();
        double[] h = new double[HIDDEN];
        double sumOut = b2;
        for (int j = 0; j < HIDDEN; j++) {
            double z = B1[j];
            for (int i = 0; i < INPUTS; i++) {
                z += clamp01(features[i]) * W1[i][j];
            }
            h[j] = Math.tanh(z);
            sumOut += h[j] * W2[j];
        }
        double pred = sigmoid(sumOut);
        double target = routeSucceeded ? 0.15 : 0.85;
        double err = (target - pred) * pred * (1.0 - pred);
        for (int j = 0; j < HIDDEN; j++) {
            W2[j] = clampWeight(W2[j] + LEARNING_RATE * err * h[j]);
        }
        b2 = clampWeight(b2 + LEARNING_RATE * err);
        saveWeights();
    }

    private static double forward(double[] x) {
        double sumOut = b2;
        for (int j = 0; j < HIDDEN; j++) {
            double z = B1[j];
            for (int i = 0; i < INPUTS; i++) {
                z += x[i] * W1[i][j];
            }
            sumOut += Math.tanh(z) * W2[j];
        }
        return sigmoid(sumOut);
    }

    private static double sigmoid(double z) {
        return 1.0 / (1.0 + Math.exp(-z));
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double clampWeight(double w) {
        return Math.max(-2.5, Math.min(2.5, w));
    }
}
