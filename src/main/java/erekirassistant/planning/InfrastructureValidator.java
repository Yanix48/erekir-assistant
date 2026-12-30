package erekirassistant.planning;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.content.Blocks;
/** Structural checks for planned building footprints before a plan can be executed. */
public final class InfrastructureValidator {
    private InfrastructureValidator() {}

    private static boolean isDeliberateReplacement(PlanStep step) {
        return step != null && step.replacePolicy() != null && step.replacePolicy() != ReplacePolicy.NONE;
    }

    /** Tile footprint geometry copied from the resolved Mindustry block definition. */
    public record Footprint(int size, int sizeOffset) {
        public Footprint {
            if (size < 1) throw new IllegalArgumentException("footprint size must be positive");
        }
    }

    @FunctionalInterface
    public interface FootprintResolver {
        Footprint resolve(PlanStep step);
    }

    public record ValidationResult(List<String> errors) {
        public ValidationResult {
            errors = errors == null ? List.of() : List.copyOf(errors);
        }
        public boolean valid() { return errors.isEmpty(); }
    }


    /** Validates that every planned footprint is inside the current map and on placeable terrain. */
    public static ValidationResult validateWorldPlacement(List<PlanStep> steps, FootprintResolver resolver) {
        List<String> errors = new ArrayList<>();
        if (steps == null || steps.isEmpty()) return new ValidationResult(errors);
        if (Vars.world == null) {
            errors.add("world is not loaded; placement cannot be validated");
            return new ValidationResult(errors);
        }
        if (resolver == null) {
            errors.add("footprint resolver is required");
            return new ValidationResult(errors);
        }
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (step == null) continue;
            Footprint footprint = resolver.resolve(step);
            Block block = step.resolveBlock();
            if (footprint == null || block == null) continue;
            if (!block.environmentBuildable()) {
                errors.add("step " + index + " (" + step.blockName() + ") is not buildable in this environment");
                continue;
            }
            for (int dx = 0; dx < footprint.size(); dx++) {
                for (int dy = 0; dy < footprint.size(); dy++) {
                    int x = step.x() + footprint.sizeOffset() + dx;
                    int y = step.y() + footprint.sizeOffset() + dy;
                    if (x < 0 || y < 0 || x >= Vars.world.width() || y >= Vars.world.height()) {
                        errors.add("step " + index + " footprint leaves map at (" + x + ", " + y + ")");
                        continue;
                    }
                    Tile tile = Vars.world.tile(x, y);
                    if (tile == null) {
                        errors.add("step " + index + " has no tile at (" + x + ", " + y + ")");
                        continue;
                    }
                    if (!block.floating && !block.placeableLiquid && !block.requiresWater
                        && (tile.floor() == null || !tile.floor().placeableOn || tile.floor().isDeep())) {
                        errors.add("step " + index + " is on non-placeable terrain at (" + x + ", " + y + ")");
                    }
                    boolean deliberateUpgrade = isDeliberateReplacement(step);
                    boolean sameOwnBlock = Vars.player != null && tile.build != null
                        && tile.build.team == Vars.player.team() && tile.block() == block
                        && tile.build.tileX() == step.x() && tile.build.tileY() == step.y();
                    if (!deliberateUpgrade && !sameOwnBlock
                        && (tile.build != null || (tile.block() != Blocks.air && !tile.block().alwaysReplace))) {
                        errors.add("step " + index + " is occupied at (" + x + ", " + y + ")");
                    }
                }
            }
            Tile centerTile = Vars.world.tile(step.x(), step.y());
            boolean alreadyBuiltOwn = centerTile != null && Vars.player != null && centerTile.build != null
                && centerTile.build.team == Vars.player.team() && centerTile.block() == block
                && centerTile.build.tileX() == step.x() && centerTile.build.tileY() == step.y();
            if (!isDeliberateReplacement(step) && !alreadyBuiltOwn
                && Vars.state != null && Vars.player != null && Vars.player.team() != null
                && !Build.validPlaceIgnoreUnits(block, Vars.player.team(), step.x(), step.y(), step.rotation(), true, true)) {
                errors.add("step " + index + " (" + step.blockName() + ") fails Build.validPlace at ("
                    + step.x() + ", " + step.y() + ")");
            }
        }
        return new ValidationResult(errors);
    }

    /**
     * Detects collisions between planned block footprints. This is deliberately a structural
     * check: terrain, team rules, block-specific ports and transport direction are validated
     * by the live-world placement/routing systems, not inferred here.
     */
    public static ValidationResult validateFootprints(List<PlanStep> steps, FootprintResolver resolver) {
        List<String> errors = new ArrayList<>();
        if (steps == null || steps.isEmpty()) return new ValidationResult(errors);
        if (resolver == null) {
            errors.add("footprint resolver is required");
            return new ValidationResult(errors);
        }

        Map<Long, Integer> occupiedByStep = new HashMap<>();
        for (int index = 0; index < steps.size(); index++) {
            PlanStep step = steps.get(index);
            if (step == null) {
                errors.add("step " + index + " is null");
                continue;
            }
            Footprint footprint = resolver.resolve(step);
            if (footprint == null) {
                errors.add("step " + index + " (" + step.blockName() + ") has no footprint");
                continue;
            }
            for (int dx = 0; dx < footprint.size(); dx++) {
                for (int dy = 0; dy < footprint.size(); dy++) {
                    int x = step.x() + footprint.sizeOffset() + dx;
                    int y = step.y() + footprint.sizeOffset() + dy;
                    long key = (((long) x) << 32) | (y & 0xffffffffL);
                    Integer previous = occupiedByStep.putIfAbsent(key, index);
                    if (previous != null && previous != index) {
                        if (isDeliberateReplacement(step)) {
                            occupiedByStep.put(key, index);
                        } else {
                            errors.add("steps " + previous + " and " + index
                                + " overlap at tile (" + x + ", " + y + ")");
                        }
                    }
                }
            }
        }
        return new ValidationResult(errors);
    }
}
