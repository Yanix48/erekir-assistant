package erekirassistant.mining;

import java.util.function.IntPredicate;
import java.util.function.IntToDoubleFunction;

/** Game-independent description of one drill type, so packing can be tested without Mindustry content. */
public final class DrillSpec {
    public enum Kind {
        /** Floor drill: mines the dominant ore under its footprint (impact / eruption drill). */
        FLOOR,
        /** Beam drill: each footprint column shoots a beam into the first solid tile (plasma bores). */
        BEAM,
        /** Wall crafter: like a beam drill with range 1 that mines sand-bearing walls (cliff crushers). */
        CRUSH
    }

    /** The Mindustry {@code Block} for this spec (opaque here so tests need no game content). */
    public final Object block;
    public final String name;
    public final Kind kind;
    public final int size;
    public final int range;
    public final int minCoverage;
    public final boolean requiresLiquid;
    public final double cost;
    private final IntPredicate mines;
    private final IntPredicate lowPriority;
    private final IntToDoubleFunction ratePerUnit;

    public DrillSpec(
        Object block, String name, Kind kind, int size, int range,
        IntPredicate mines, IntPredicate lowPriority, IntToDoubleFunction ratePerUnit,
        boolean requiresLiquid, double cost
    ) {
        this.block = block;
        this.name = name;
        this.kind = kind;
        this.size = size;
        this.range = kind == Kind.CRUSH ? 1 : range;
        this.mines = mines;
        this.lowPriority = lowPriority == null ? o -> false : lowPriority;
        this.ratePerUnit = ratePerUnit;
        this.requiresLiquid = requiresLiquid;
        this.cost = cost;
        this.minCoverage = defaultMinCoverage(kind, size);
    }

    /** Smallest worthwhile coverage: 40% of a floor drill's footprint, half of a beam drill's columns. */
    public static int defaultMinCoverage(Kind kind, int size) {
        if (kind == Kind.FLOOR) return Math.max(2, (int) Math.ceil(size * size * 0.4));
        return Math.max(1, (int) Math.ceil(size * 0.5));
    }

    public boolean mines(int ore) {
        return mines.test(ore);
    }

    public boolean lowPriority(int ore) {
        return lowPriority.test(ore);
    }

    /** Items per second produced for every covered tile (floor) or beam column (beam, crusher). */
    public double rate(int ore) {
        return ratePerUnit.applyAsDouble(ore);
    }

    /** Single shared formula for effective drill output per second across DrillPacker and DuctThroughputPlanner. */
    public static double effectiveRatePerSec(String blockName, double baseRate, int coverage, boolean boosted) {
        return effectiveRatePerSec(blockName, baseRate, (double) Math.max(1, coverage), boosted);
    }

    /** Fractional-coverage overload used by DrillPacker for crusher efficiency weighting. */
    public static double effectiveRatePerSec(String blockName, double baseRate, double coverage, boolean boosted) {
        double cov = Math.max(0.0, coverage);
        double boostMult = 1.0;
        if (boosted && blockName != null) {
            boostMult = switch (blockName) {
                case "plasma-bore", "large-plasma-bore" -> 2.5;
                case "large-cliff-crusher" -> 1.6;
                case "impact-drill" -> 1.75;
                case "eruption-drill" -> 2.0;
                default -> 1.0;
            };
        }
        return Math.max(0.0, baseRate * cov * boostMult);
    }

    @Override
    public String toString() {
        return name + "[" + kind + " " + size + "x" + size + "]";
    }
}
