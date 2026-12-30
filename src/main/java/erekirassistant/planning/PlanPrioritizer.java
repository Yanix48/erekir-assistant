package erekirassistant.planning;

import mindustry.world.Block;
import mindustry.world.blocks.defense.Door;
import mindustry.world.blocks.defense.RegenProjector;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.distribution.OverflowDuct;
import mindustry.world.blocks.distribution.StackConveyor;
import mindustry.content.Blocks;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.liquid.LiquidJunction;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.power.BeamNode;
import mindustry.world.blocks.power.PowerDistributor;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.Pump;
import mindustry.world.blocks.production.WallCrafter;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssemblerModule;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Legacy block classifier retained for diagnostics and future dependency-aware scheduling.
 *
 * A global type-based sort is intentionally disabled: plan factories already append steps in
 * dependency-sensitive order (producer before route, source before consumer, payload source
 * before assembler). Moving all power blocks or all drills to the front can break those edges.
 * Until explicit dependency edges exist, preserving planner order is safer than guessing.
 */
public final class PlanPrioritizer {
    private PlanPrioritizer() {}

    public static List<PlanStep> sort(List<PlanStep> steps) {
        if (steps == null || steps.isEmpty()) return List.of();
        // Do not reorder without explicit dependency metadata. ArrayList also protects the
        // executor from callers mutating the source plan after execution has started.
        return new ArrayList<>(steps);
    }

    /** Schedules only from explicit edges; no type-based global ordering is applied. */
    public static List<PlanStep> sort(PlanDependencyGraph graph) {
        return PlanScheduler.schedule(graph);
    }

    public static int priorityOf(PlanStep step) {
        if (step == null) return 5;
        Block b = step.resolveBlock();
        if (b == null) return priorityByName(step.blockName());
        int p = priority(b);
        return p < 5 ? p : priorityByName(step.blockName());
    }

    public static int priority(Block b) {
        if (b == null) return 5;
        if (b instanceof PowerGenerator || b instanceof PowerNode || b instanceof PowerDistributor
            || b instanceof BeamNode || b instanceof RegenProjector) {
            return 0;
        }
        if (b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter
            || b instanceof Pump || b instanceof GenericCrafter
            || b instanceof UnitFactory || b instanceof Reconstructor
            || b instanceof UnitAssembler || b instanceof UnitAssemblerModule) {
            return 1;
        }
        if (b instanceof Duct || b instanceof DuctBridge || b instanceof DuctRouter
            || b == Blocks.ductUnloader || b instanceof DirectionBridge
            || b instanceof StackConveyor || b instanceof OverflowDuct
            || b instanceof Conduit || b instanceof LiquidBridge
            || b instanceof DirectionLiquidBridge || b instanceof LiquidRouter
            || b instanceof LiquidJunction) {
            return 2;
        }
        if (b instanceof Turret) {
            return 3;
        }
        if (b instanceof Wall || b instanceof Door) {
            return 4;
        }
        return 5;
    }

    /** Pure fallback for unit tests when Mindustry content blocks are not initialized. */
    public static int priorityByName(String name) {
        if (name == null) return 5;
        String n = name.toLowerCase();
        if (n.contains("beam-node") || n.contains("beam-tower") || n.contains("beam-link") || n.contains("turbine")
            || n.contains("generator") || n.contains("combustion") || n.contains("neoplasia")
            || n.contains("regen-projector")) {
            return 0;
        }
        if (n.contains("bore") || n.contains("drill") || n.contains("crusher")
            || n.contains("pump") || n.contains("condenser") || n.contains("fabricator")
            || n.contains("refabricator") || n.contains("assembler") || n.contains("furnace")
            || n.contains("crucible") || n.contains("synthesizer") || n.contains("electrolyzer")) {
            return 1;
        }
        if (n.contains("duct") || n.contains("conduit") || n.contains("bridge") || n.contains("router")
            || n.contains("surge-conveyor") || n.contains("junction")) {
            return 2;
        }
        if (n.contains("breach") || n.contains("diffuse") || n.contains("sublimate")
            || n.contains("titan") || n.contains("disperse") || n.contains("afflict")
            || n.contains("lustre") || n.contains("scathe") || n.contains("malign") || n.contains("smite")) {
            return 3;
        }
        if (n.contains("wall") || n.contains("door")) {
            return 4;
        }
        return 5;
    }
}
