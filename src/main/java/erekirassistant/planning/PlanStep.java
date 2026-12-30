package erekirassistant.planning;

import mindustry.Vars;
import mindustry.world.Block;

import java.util.Objects;

/** One proposed build operation. Coordinates are tile coordinates, not world pixels. */
public record PlanStep(
    int x,
    int y,
    String blockName,
    int rotation,
    String purpose,
    Object config,
    ReplacePolicy replacePolicy,
    String expectedOriginalBlock
) {
    public PlanStep(int x, int y, String blockName, int rotation, String purpose) {
        this(x, y, blockName, rotation, purpose, null, ReplacePolicy.NONE, null);
    }

    public PlanStep(int x, int y, String blockName, int rotation, String purpose, Object config) {
        this(x, y, blockName, rotation, purpose, config, ReplacePolicy.NONE, null);
    }

    public PlanStep(
        int x, int y, String blockName, int rotation, String purpose,
        ReplacePolicy replacePolicy, String expectedOriginalBlock
    ) {
        this(x, y, blockName, rotation, purpose, null, replacePolicy, expectedOriginalBlock);
    }

    public PlanStep {
        if (blockName == null || blockName.isBlank()) throw new IllegalArgumentException("blockName is required");
        if (rotation < 0 || rotation > 3) throw new IllegalArgumentException("rotation must be 0..3");
        if (replacePolicy == null) replacePolicy = ReplacePolicy.NONE;
    }

    /**
     * Compares a planned configuration with the configuration reported by a live building or BuildPlan.
     * Deep equality is important for array-backed configuration payloads used by some Mindustry blocks.
     */
    public boolean configMatches(Object actualConfig) {
        return Objects.deepEquals(config, actualConfig);
    }

    /** Resolves the Mindustry block by its internal name, or null if this step is informational. */
    public Block resolveBlock() {
        if (Vars.content == null || blockName.startsWith("ore:") || blockName.equals("не выбран")) {
            return null;
        }
        return Vars.content.block(blockName);
    }
}
