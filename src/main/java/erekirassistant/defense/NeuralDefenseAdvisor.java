package erekirassistant.defense;

import arc.Core;
import erekirassistant.logistics.NeuralRouteAdvisor;

/**
 * Lightweight pure-Java 7->10->1 MLP advisor for Erekir defense planning (position & turret selection).
 * Acts strictly as an optional enhancement on top of deterministic defense heuristics:
 * when AI is disabled via {@link NeuralRouteAdvisor#isEnabled()}, all scoring methods return 0.0
 * and the bot falls back cleanly to standard deterministic defense logic.
 */
public final class NeuralDefenseAdvisor {
    private static final String POS_W2_KEY = "erekir-assistant-neural-def-pos-w2";
    private static final String POS_B2_KEY = "erekir-assistant-neural-def-pos-b2";
    private static final String TUR_W2_KEY = "erekir-assistant-neural-def-tur-w2";
    private static final String TUR_B2_KEY = "erekir-assistant-neural-def-tur-b2";

    private static final int INPUTS = 7;
    private static final int HIDDEN = 10;
    private static final double LEARNING_RATE = 0.015;

    // Position MLP weights (7 x 10):
    // Features: [0]=chokeNarrowness, [1]=threatDistanceNorm, [2]=coreSafetyMargin,
    // [3]=openBuildSpace, [4]=resourceProximity, [5]=enemyTurretExposure, [6]=wallSealScore
    private static final double[][] POS_W1 = {
        { 1.30, -0.95,  1.15, -0.80,  1.25,  0.70,  1.10, -0.85,  1.20,  0.65}, // chokeNarrowness (higher -> better)
        { 0.55, -0.40,  0.50, -0.35,  0.45,  0.30,  0.45, -0.35,  0.50,  0.25}, // threatDistanceNorm (safe distance -> better)
        { 0.70, -0.55,  0.65, -0.45,  0.60,  0.40,  0.55, -0.50,  0.65,  0.35}, // coreSafetyMargin (away from core -> better)
        { 0.90, -0.75,  0.85, -0.60,  0.80,  0.50,  0.75, -0.65,  0.85,  0.45}, // openBuildSpace (room behind wall -> better)
        { 0.50, -0.35,  0.45, -0.30,  0.40,  0.25,  0.40, -0.30,  0.45,  0.20}, // resourceProximity (ammo nearby -> better)
        {-1.45,  1.10, -1.30,  0.95, -1.35, -0.85, -1.20,  1.00, -1.40, -0.80}, // enemyTurretExposure (bad -> lower score)
        { 1.15, -0.90,  1.05, -0.75,  1.10,  0.65,  1.00, -0.80,  1.15,  0.60}  // wallSealScore (rock-to-rock -> better)
    };
    private static final double[] POS_B1 = {
        -0.35, 0.30, -0.30, 0.25, -0.35, -0.20, -0.30, 0.25, -0.35, -0.15
    };
    private static final double[] DEFAULT_POS_W2 = {
        0.90, -0.80, 0.85, -0.70, 0.85, 0.55, 0.75, -0.65, 0.90, 0.50
    };
    private static final double DEFAULT_POS_B2 = -0.40;

    // Turret MLP weights (7 x 10):
    // Features: [0]=turretTier, [1]=ammoReadiness, [2]=threatRangeFit,
    // [3]=powerMargin, [4]=heatMargin, [5]=aoeNeed, [6]=airThreat
    private static final double[][] TUR_W1 = {
        { 0.85, -0.65,  0.80, -0.55,  0.75,  0.45,  0.70, -0.60,  0.80,  0.40}, // turretTier
        { 1.40, -1.10,  1.25, -0.95,  1.30,  0.80,  1.15, -1.00,  1.35,  0.75}, // ammoReadiness (critical)
        { 0.95, -0.75,  0.90, -0.65,  0.85,  0.55,  0.80, -0.70,  0.90,  0.50}, // threatRangeFit
        { 0.65, -0.50,  0.60, -0.40,  0.55,  0.35,  0.50, -0.45,  0.60,  0.30}, // powerMargin
        { 0.60, -0.45,  0.55, -0.35,  0.50,  0.30,  0.45, -0.40,  0.55,  0.25}, // heatMargin
        { 0.75, -0.55,  0.70, -0.45,  0.65,  0.40,  0.60, -0.50,  0.70,  0.35}, // aoeNeed
        { 0.80, -0.60,  0.75, -0.50,  0.70,  0.45,  0.65, -0.55,  0.75,  0.40}  // airThreat
    };
    private static final double[] TUR_B1 = {
        -3.30, 2.53, -3.05, 2.12, -2.92, -1.81, -2.67, 2.31, -3.11, -1.62
    };
    private static final double[] DEFAULT_TUR_W2 = {
        0.95, -0.80, 0.85, -0.70, 0.90, 0.55, 0.75, -0.65, 0.90, 0.50
    };
    private static final double DEFAULT_TUR_B2 = -0.20;

    private static final double[] posW2 = DEFAULT_POS_W2.clone();
    private static double posB2 = DEFAULT_POS_B2;
    private static final double[] turW2 = DEFAULT_TUR_W2.clone();
    private static double turB2 = DEFAULT_TUR_B2;
    private static boolean weightsLoaded = false;

    private NeuralDefenseAdvisor() {}

    public static boolean isEnabled() {
        return NeuralRouteAdvisor.isEnabled();
    }

    public static synchronized void resetWeights() {
        System.arraycopy(DEFAULT_POS_W2, 0, posW2, 0, HIDDEN);
        posB2 = DEFAULT_POS_B2;
        System.arraycopy(DEFAULT_TUR_W2, 0, turW2, 0, HIDDEN);
        turB2 = DEFAULT_TUR_B2;
        weightsLoaded = true;
        if (Core.settings != null) {
            Core.settings.remove(POS_W2_KEY);
            Core.settings.remove(POS_B2_KEY);
            Core.settings.remove(TUR_W2_KEY);
            Core.settings.remove(TUR_B2_KEY);
        }
    }

    public static double scorePosition(
        double chokeNarrowness,
        double threatDistanceNorm,
        double coreSafetyMargin,
        double openBuildSpace,
        double resourceProximity,
        double enemyTurretExposure,
        double wallSealScore
    ) {
        if (!isEnabled()) return 0.0;
        ensureLoaded();
        double[] x = {
            clamp01(chokeNarrowness),
            clamp01(threatDistanceNorm),
            clamp01(coreSafetyMargin),
            clamp01(openBuildSpace),
            clamp01(resourceProximity),
            clamp01(enemyTurretExposure),
            clamp01(wallSealScore)
        };
        return forward(x, POS_W1, POS_B1, posW2, posB2);
    }

    public static double scoreTurretOption(
        double turretTier,
        double ammoReadiness,
        double threatRangeFit,
        double powerMargin,
        double heatMargin,
        double aoeNeed,
        double airThreat
    ) {
        if (!isEnabled()) return 0.0;
        ensureLoaded();
        double[] x = {
            clamp01(turretTier),
            clamp01(ammoReadiness),
            clamp01(threatRangeFit),
            clamp01(powerMargin),
            clamp01(heatMargin),
            clamp01(aoeNeed),
            clamp01(airThreat)
        };
        return forward(x, TUR_W1, TUR_B1, turW2, turB2);
    }

    public static synchronized void reinforcePosition(double[] features, boolean defenseHeld) {
        if (!isEnabled() || features == null || features.length != INPUTS) return;
        ensureLoaded();
        posB2 = reinforceStep(features, defenseHeld, POS_W1, POS_B1, posW2, posB2);
        saveVector(POS_W2_KEY, POS_B2_KEY, posW2, posB2);
    }

    public static synchronized void reinforceTurret(double[] features, boolean defenseHeld) {
        if (!isEnabled() || features == null || features.length != INPUTS) return;
        ensureLoaded();
        turB2 = reinforceStep(features, defenseHeld, TUR_W1, TUR_B1, turW2, turB2);
        saveVector(TUR_W2_KEY, TUR_B2_KEY, turW2, turB2);
    }

    private static double reinforceStep(
        double[] features, boolean succeeded,
        double[][] w1, double[] b1, double[] w2, double b2
    ) {
        double[] h = new double[HIDDEN];
        double sumOut = b2;
        for (int j = 0; j < HIDDEN; j++) {
            double z = b1[j];
            for (int i = 0; i < INPUTS; i++) {
                z += clamp01(features[i]) * w1[i][j];
            }
            h[j] = Math.tanh(z);
            sumOut += h[j] * w2[j];
        }
        double pred = sigmoid(sumOut);
        double target = succeeded ? 0.85 : 0.15;
        double err = (target - pred) * pred * (1.0 - pred);
        for (int j = 0; j < HIDDEN; j++) {
            w2[j] = clampWeight(w2[j] + LEARNING_RATE * err * h[j]);
        }
        return clampWeight(b2 + LEARNING_RATE * err);
    }

    private static void ensureLoaded() {
        if (weightsLoaded) return;
        weightsLoaded = true;
        posB2 = loadVector(POS_W2_KEY, POS_B2_KEY, posW2, DEFAULT_POS_W2, DEFAULT_POS_B2);
        turB2 = loadVector(TUR_W2_KEY, TUR_B2_KEY, turW2, DEFAULT_TUR_W2, DEFAULT_TUR_B2);
    }

    private static double loadVector(String wKey, String bKey, double[] dst, double[] defW, double defB) {
        if (Core.settings == null) return defB;
        String raw = Core.settings.getString(wKey, "");
        if (raw != null && !raw.isEmpty()) {
            String[] parts = raw.split(",");
            if (parts.length == HIDDEN) {
                try {
                    for (int i = 0; i < HIDDEN; i++) {
                        dst[i] = clampWeight(Double.parseDouble(parts[i]));
                    }
                    return clampWeight(Core.settings.getFloat(bKey, (float) defB));
                } catch (NumberFormatException ignored) {
                    System.arraycopy(defW, 0, dst, 0, HIDDEN);
                }
            }
        }
        return defB;
    }

    private static void saveVector(String wKey, String bKey, double[] w2, double b2) {
        if (Core.settings == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < HIDDEN; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.ROOT, "%.4f", w2[i]));
        }
        Core.settings.put(wKey, sb.toString());
        Core.settings.put(bKey, (float) b2);
    }

    private static double forward(double[] x, double[][] w1, double[] b1, double[] w2, double b2) {
        double sumOut = b2;
        for (int j = 0; j < HIDDEN; j++) {
            double z = b1[j];
            for (int i = 0; i < INPUTS; i++) {
                z += x[i] * w1[i][j];
            }
            sumOut += Math.tanh(z) * w2[j];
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
