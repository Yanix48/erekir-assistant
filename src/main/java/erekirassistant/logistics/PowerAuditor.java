package erekirassistant.logistics;

import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.meta.Attribute;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Audits team power balance and plans Erekir power generation:
 * 1. TurbineCondenser on free geothermal steam vents, or
 * 2. Fuel generators (ChemicalCombustionChamber / PyrolysisGenerator) with liquid supply.
 */
public final class PowerAuditor {
    private PowerAuditor() {}

    public static boolean needsLocalPower(
        int nearX, int nearY, Team team, float extraPowerRequired, List<PlanStep> plannedSteps
    ) {
        if (team == null) return false;
        double maxPowerLinkRange = 46.0;
        if (plannedSteps != null && !plannedSteps.isEmpty()) {
            float plannedNetPerTick = 0f;
            boolean hasAnyConnectedGen = false;
            for (PlanStep st : plannedSteps) {
                if (st == null) continue;
                boolean isTurbine = Blocks.turbineCondenser.name.equals(st.blockName());
                boolean isFuelOrReactor = Blocks.pyrolysisGenerator.name.equals(st.blockName())
                    || Blocks.chemicalCombustionChamber.name.equals(st.blockName())
                    || Blocks.fluxReactor.name.equals(st.blockName())
                    || Blocks.neoplasiaReactor.name.equals(st.blockName());
                if ((isTurbine || isFuelOrReactor) && Math.hypot(st.x() - nearX, st.y() - nearY) <= maxPowerLinkRange) {
                    boolean hasPowerLink = hasPlannedPowerLinkNear(plannedSteps, st.x(), st.y(), nearX, nearY);
                    boolean hasFuelSupply = isTurbine || hasRequiredPlannedFuelNear(plannedSteps, st);
                    if (hasPowerLink && hasFuelSupply) {
                        hasAnyConnectedGen = true;
                        plannedNetPerTick += plannedGenerationPerTick(st.blockName());
                    }
                } else {
                    Block b = st.resolveBlock();
                    if (b != null && b.hasPower && b.consPower != null
                        && Math.hypot(st.x() - nearX, st.y() - nearY) <= maxPowerLinkRange) {
                        plannedNetPerTick -= b.consPower.usage;
                    }
                }
            }
            if (hasAnyConnectedGen && plannedNetPerTick >= extraPowerRequired) {
                return false;
            }
        }
        Set<Integer> seenLocalGraphs = new HashSet<>();
        if (team.data() == null || team.data().buildings == null) return true;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.power == null || b.power.graph == null) continue;
            if (Math.hypot(b.tileX() - nearX, b.tileY() - nearY) > maxPowerLinkRange) continue;
            int id = b.power.graph.getID();
            if (seenLocalGraphs.add(id)) {
                float produced = b.power.graph.getPowerProduced();
                float needed = b.power.graph.getPowerNeeded();
                if (produced > 0.001f && (produced - needed) >= extraPowerRequired) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean needsMorePower(Team team, float extraPowerRequired) {
        if (team == null) return false;
        Set<Integer> seenGraphs = new HashSet<>();
        List<float[]> graphs = new ArrayList<>();

        if (team.data() == null || team.data().buildings == null) return false;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.power == null || b.power.graph == null) continue;
            int id = b.power.graph.getID();
            if (seenGraphs.add(id)) {
                graphs.add(new float[]{b.power.graph.getPowerProduced(), b.power.graph.getPowerNeeded()});
            }
        }

        return hasDeficitAcrossGraphs(graphs, extraPowerRequired);
    }

    /** Evaluates each independent PowerGraph separately instead of summing disconnected grids. */
    public static boolean hasDeficitAcrossGraphs(List<float[]> graphProducedAndNeeded, float extraPowerRequired) {
        if (graphProducedAndNeeded == null || graphProducedAndNeeded.isEmpty()) return true;
        boolean hasHealthyGraph = false;
        for (float[] pn : graphProducedAndNeeded) {
            if (pn == null || pn.length < 2) continue;
            float produced = pn[0];
            float needed = pn[1];
            if (needed > produced + 0.001f) {
                return true;
            }
            if (produced > 0.001f && (produced - needed) >= extraPowerRequired) {
                hasHealthyGraph = true;
            }
        }
        return !hasHealthyGraph;
    }

    private static boolean hasPlannedPowerLinkNear(List<PlanStep> steps, int gx, int gy, int tx, int ty) {
        if (steps == null) return false;
        for (PlanStep st : steps) {
            if (st != null && Blocks.beamNode.name.equals(st.blockName())) {
                int r = 10;
                boolean nearGen = (st.x() == gx || st.y() == gy)
                    && Math.max(Math.abs(st.x() - gx), Math.abs(st.y() - gy)) <= r;
                boolean nearTarget = (st.x() == tx || st.y() == ty)
                    && Math.max(Math.abs(st.x() - tx), Math.abs(st.y() - ty)) <= r;
                if (nearGen && nearTarget) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasRequiredPlannedFuelNear(List<PlanStep> steps, PlanStep gen) {
        int requiredInputs = Blocks.fluxReactor.name.equals(gen.blockName()) ? 1 : 2;
        int radius = Blocks.fluxReactor.name.equals(gen.blockName()) || Blocks.neoplasiaReactor.name.equals(gen.blockName()) ? 4 : 3;
        int matched = 0;
        for (PlanStep st : steps) {
            if (Blocks.reinforcedConduit.name.equals(st.blockName())
                || Blocks.reinforcedBridgeConduit.name.equals(st.blockName())
                || Blocks.reinforcedLiquidRouter.name.equals(st.blockName())
                || Blocks.reinforcedLiquidJunction.name.equals(st.blockName())) {
                if (Math.max(Math.abs(st.x() - gen.x()), Math.abs(st.y() - gen.y())) <= radius) {
                    matched++;
                    if (matched >= requiredInputs) return true;
                }
            }
        }
        return false;
    }

    /**
     * Plans a power source near (nearX, nearY): prefers TurbineCondenser on free steam vents,
     * falling back to Erekir fuel generators if all steam vents are occupied.
     */
    public static List<PlanStep> planPowerSource(int nearX, int nearY, Team team, Set<Long> occupied) {
        return planPowerSource(nearX, nearY, team, occupied, List.of());
    }

    private static float plannedGenerationPerTick(String blockName) {
        if (Blocks.turbineCondenser.name.equals(blockName)) return 3.0f;
        if (Blocks.chemicalCombustionChamber.name.equals(blockName)) return 550f / 60f;
        if (Blocks.pyrolysisGenerator.name.equals(blockName)) return 1400f / 60f;
        if (Blocks.fluxReactor.name.equals(blockName)) return 18000f / 60f;
        if (Blocks.neoplasiaReactor.name.equals(blockName)) return 140f;
        return 0f;
    }

    public static List<PlanStep> planPowerSource(
        int nearX, int nearY, Team team, Set<Long> occupied, List<PlanStep> plannedSteps
    ) {
        Set<Long> tempOcc = new HashSet<>(occupied);
        PlanStep turbine = planTurbineCondenser(nearX, nearY, team, tempOcc);
        if (turbine != null) {
            List<PlanStep> steps = new ArrayList<>();
            steps.add(turbine);
            List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
            combined.add(turbine);
            List<PlanStep> pSteps = PowerRouter.routePowerToRect(
                turbine.x(), turbine.y(), Blocks.turbineCondenser.size, team, tempOcc, combined);
            if (!pSteps.isEmpty() || PowerRouter.isNearExistingPower(turbine.x(), turbine.y(), Blocks.turbineCondenser.size, team, combined)) {
                steps.addAll(pSteps);
                occupied.addAll(tempOcc);
                return steps;
            }
        }
        return planFuelGenerator(nearX, nearY, team, occupied, plannedSteps);
    }

    /** Finds a free 3x3 geothermal steam vent and returns a PlanStep for TurbineCondenser, or null. */
    public static PlanStep planTurbineCondenser(int nearX, int nearY, Team team, Set<Long> occupied) {
        if (Vars.world == null || team == null) return null;
        if (!Blocks.turbineCondenser.unlockedNow() || !Blocks.turbineCondenser.environmentBuildable()) return null;

        int w = Vars.world.width();
        int h = Vars.world.height();
        int bestX = -1;
        int bestY = -1;
        double bestScore = -1e9;

        for (int x = 1; x < w - 1; x++) {
            for (int y = 1; y < h - 1; y++) {
                if (!FogHelper.isDiscovered(team, x, y)) continue;
                float steamSum = 0f;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        Tile st = Vars.world.tile(x + dx, y + dy);
                        if (st != null && st.floor() != null) {
                            steamSum += st.floor().attributes.get(Attribute.steam);
                        }
                    }
                }
                if (steamSum < 9f - 0.0001f) continue;
                if (!SafeBuild.canPlace(Blocks.turbineCondenser, team, x, y, 0, occupied)) continue;
                if (overlapsFootprint(x, y, Blocks.turbineCondenser.size, occupied)) continue;

                double d = Math.hypot(x - nearX, y - nearY);
                double score = steamSum * 100.0 - d;
                if (score > bestScore) {
                    bestScore = score;
                    bestX = x;
                    bestY = y;
                }
            }
        }

        if (bestX < 0) return null;
        markFootprint(bestX, bestY, Blocks.turbineCondenser.size, occupied);
        return new PlanStep(
            bestX, bestY, Blocks.turbineCondenser.name, 0,
            "Энергия: " + Blocks.turbineCondenser.localizedName + " на выходе пара (" + bestX + ", " + bestY + ")"
        );
    }

    /**
     * Fallback when steam vents are unavailable: plans ChemicalCombustionChamber (ozone + arkycite)
     * or PyrolysisGenerator (slag + arkycite) and routes their required Erekir liquids.
     */
    public static boolean hasPlannedGenerator(List<PlanStep> steps) {
        for (PlanStep st : steps) {
            if (Blocks.turbineCondenser.name.equals(st.blockName())
                || Blocks.pyrolysisGenerator.name.equals(st.blockName())
                || Blocks.chemicalCombustionChamber.name.equals(st.blockName())
                || Blocks.fluxReactor.name.equals(st.blockName())
                || Blocks.neoplasiaReactor.name.equals(st.blockName())) {
                return true;
            }
        }
        return false;
    }

    public static List<PlanStep> planFuelGenerator(int nearX, int nearY, Team team, Set<Long> occupied) {
        return planFuelGenerator(nearX, nearY, team, occupied, List.of());
    }

    public static List<PlanStep> planFuelGenerator(
        int nearX, int nearY, Team team, Set<Long> occupied, List<PlanStep> plannedSteps
    ) {
        if (Vars.world == null || team == null) return List.of();
        LiquidThroughputPlanner liquidPlanner = new LiquidThroughputPlanner();

        Block[] candidates = {Blocks.pyrolysisGenerator, Blocks.chemicalCombustionChamber};
        for (Block generator : candidates) {
            if (generator == null || !generator.unlockedNow() || !generator.environmentBuildable()) continue;
            int[] site = findBuildSite(nearX, nearY, generator, team, occupied, 24);
            if (site == null) continue;

            Set<Long> tempOccupied = new HashSet<>(occupied);
            List<PlanStep> steps = new ArrayList<>();
            markFootprint(site[0], site[1], generator.size, tempOccupied);
            steps.add(new PlanStep(
                site[0], site[1], generator.name, 0,
                "Энергия (топливо): " + generator.localizedName + " · (" + site[0] + ", " + site[1] + ")"
            ));

            List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
            combined.addAll(steps);
            List<PlanStep> arkycite = liquidPlanner.routeLiquidToRect(
                site[0], site[1], generator.size, Liquids.arkycite, team, tempOccupied,
                "Аркицит для генератора", true, combined
            );
            if (!arkycite.isEmpty()) combined.addAll(arkycite);
            List<PlanStep> secondary = (generator == Blocks.pyrolysisGenerator)
                ? liquidPlanner.routeLiquidToRect(
                    site[0], site[1], generator.size, Liquids.slag, team, tempOccupied, "Шлак для пиролиза", true, combined)
                : liquidPlanner.routeLiquidToRect(
                    site[0], site[1], generator.size, Liquids.ozone, team, tempOccupied, "Озон для камеры сгорания", true, combined);

            if (!arkycite.isEmpty() && !secondary.isEmpty()) {
                steps.addAll(arkycite);
                steps.addAll(secondary);
                combined.addAll(secondary);
                List<PlanStep> pSteps = PowerRouter.routePowerToRect(
                    site[0], site[1], generator.size, team, tempOccupied, combined);
                if (!pSteps.isEmpty() || PowerRouter.isNearExistingPower(site[0], site[1], generator.size, team, combined)) {
                    steps.addAll(pSteps);
                    occupied.addAll(tempOccupied);
                    return steps;
                }
            }
        }

        // Late-game FluxReactor (cyanogen + heat)
        if (Blocks.fluxReactor.unlockedNow() && Blocks.fluxReactor.environmentBuildable()) {
            int[] site = findBuildSite(nearX, nearY, Blocks.fluxReactor, team, occupied, 24);
            if (site != null) {
                Set<Long> tempOccupied = new HashSet<>(occupied);
                List<PlanStep> steps = new ArrayList<>();
                markFootprint(site[0], site[1], Blocks.fluxReactor.size, tempOccupied);
                steps.add(new PlanStep(
                    site[0], site[1], Blocks.fluxReactor.name, 0,
                    "Энергия (реактор): " + Blocks.fluxReactor.localizedName + " · (" + site[0] + ", " + site[1] + ")"
                ));
                List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
                combined.addAll(steps);
                List<PlanStep> cyan = liquidPlanner.routeLiquidToRect(
                    site[0], site[1], Blocks.fluxReactor.size, Liquids.cyanogen, team, tempOccupied,
                    "Цианоген для реактора", true, combined);
                if (!cyan.isEmpty()) {
                    combined.addAll(cyan);
                    List<PlanStep> heat = HeatRouter.routeHeatToRect(
                        site[0], site[1], Blocks.fluxReactor.size, HeatRouter.requiredHeat(Blocks.fluxReactor), team, tempOccupied, combined);
                    if (!heat.isEmpty()) {
                        steps.addAll(cyan);
                        steps.addAll(heat);
                        combined.addAll(heat);
                        List<PlanStep> pSteps = PowerRouter.routePowerToRect(
                            site[0], site[1], Blocks.fluxReactor.size, team, tempOccupied, combined);
                        if (!pSteps.isEmpty() || PowerRouter.isNearExistingPower(site[0], site[1], Blocks.fluxReactor.size, team, combined)) {
                            steps.addAll(pSteps);
                            occupied.addAll(tempOccupied);
                            return steps;
                        }
                    }
                }
            }
        }

        // Late-game NeoplasiaReactor via unified specialized builder
        List<PlanStep> neoplasia = planNeoplasiaReactor(nearX, nearY, team, occupied, plannedSteps, null);
        if (!neoplasia.isEmpty()) {
            return neoplasia;
        }

        return List.of();
    }

    /**
     * Unified specialized builder for {@link Blocks#neoplasiaReactor}:
     * enforces arkycite + water supply, mandatory >=3-tile neoplasm drain, and power connection.
     */
    public static List<PlanStep> planNeoplasiaReactor(
        int nearX,
        int nearY,
        Team team,
        Set<Long> occupied,
        List<PlanStep> plannedSteps,
        List<String> outWarnings
    ) {
        if (Vars.world == null || team == null || Blocks.neoplasiaReactor == null) return List.of();
        if (!Blocks.neoplasiaReactor.unlockedNow() || !Blocks.neoplasiaReactor.environmentBuildable()) {
            if (outWarnings != null) {
                outWarnings.add("Реактор неоплазмы недоступен в текущем секторе.");
            }
            return List.of();
        }
        int[] site = findBuildSite(nearX, nearY, Blocks.neoplasiaReactor, team, occupied, 24);
        if (site == null) {
            if (outWarnings != null) {
                outWarnings.add("Не найдено площадки для «" + Blocks.neoplasiaReactor.localizedName + "».");
            }
            return List.of();
        }
        Set<Long> tempOccupied = new HashSet<>(occupied);
        List<PlanStep> steps = new ArrayList<>();
        markFootprint(site[0], site[1], Blocks.neoplasiaReactor.size, tempOccupied);
        steps.add(new PlanStep(
            site[0], site[1], Blocks.neoplasiaReactor.name, 0,
            "Энергия (неоплазма): " + Blocks.neoplasiaReactor.localizedName + " · (" + site[0] + ", " + site[1] + ")"
        ));
        LiquidThroughputPlanner neoLiquid = new LiquidThroughputPlanner();
        List<PlanStep> ark = neoLiquid.routeLiquidToRect(
            site[0], site[1], Blocks.neoplasiaReactor.size, Liquids.arkycite, team, tempOccupied, "Аркицит для реактора", true, plannedSteps);
        List<PlanStep> wat = neoLiquid.routeLiquidToRect(
            site[0], site[1], Blocks.neoplasiaReactor.size, Liquids.water, team, tempOccupied, "Вода для реактора", true, plannedSteps);
        if (ark.isEmpty() || wat.isEmpty()) {
            if (outWarnings != null) {
                outWarnings.add("«" + Blocks.neoplasiaReactor.localizedName + "» отклонён: не обеспечены аркицит и вода.");
            }
            return List.of();
        }
        List<PlanStep> drain = planNeoplasmDrain(site[0], site[1], Blocks.neoplasiaReactor.size, team, tempOccupied);
        if (drain.size() < 3) {
            if (outWarnings != null) {
                outWarnings.add("«" + Blocks.neoplasiaReactor.localizedName + "» отклонён: не удалось проложить обязательный отвод неоплазмы.");
            }
            return List.of();
        }
        steps.addAll(ark);
        steps.addAll(wat);
        steps.addAll(drain);
        List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
        combined.addAll(steps);
        DuctThroughputPlanner neoDuct = new DuctThroughputPlanner();
        List<PlanStep> phaseLine = neoDuct.tapExistingItemLine(
            mindustry.content.Items.phaseFabric, site[0], site[1], Blocks.neoplasiaReactor.size,
            team, tempOccupied, combined, "Фазовая ткань для реактора"
        );
        if (phaseLine.isEmpty()) {
            if (outWarnings != null) {
                outWarnings.add("«" + Blocks.neoplasiaReactor.localizedName + "» отклонён: не подведена фазовая ткань (phase-fabric).");
            }
            return List.of();
        }
        steps.addAll(phaseLine);
        combined.addAll(phaseLine);
        List<PlanStep> pSteps = PowerRouter.routePowerToRect(
            site[0], site[1], Blocks.neoplasiaReactor.size, team, tempOccupied, combined);
        if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(site[0], site[1], Blocks.neoplasiaReactor.size, team, combined)) {
            if (outWarnings != null) {
                outWarnings.add("«" + Blocks.neoplasiaReactor.localizedName + "» отклонён: не удалось подключить энергосеть.");
            }
            return List.of();
        }
        steps.addAll(pSteps);
        occupied.addAll(tempOccupied);
        return steps;
    }

    /**
     * Plans a multi-tile (3-6 tiles) ReinforcedConduit drain line away from NeoplasiaReactor
     * so neoplasm does not immediately back up and detonate the reactor (P0.3).
     */
    private static List<PlanStep> planNeoplasmDrain(
        int cx, int cy, int size, Team team, Set<Long> occupied
    ) {
        int half = size / 2;
        List<PlanStep> best = List.of();
        for (int dir = 0; dir < 4; dir++) {
            int sx = arc.math.geom.Geometry.d4(dir).x;
            int sy = arc.math.geom.Geometry.d4(dir).y;
            List<PlanStep> line = new ArrayList<>();
            for (int step = 1; step <= 6; step++) {
                int dx = cx + sx * (half + step);
                int dy = cy + sy * (half + step);
                long k = GridPathfinder.pack(dx, dy);
                if (occupied.contains(k)
                    || !FogHelper.isDiscovered(team, dx, dy)
                    || !SafeBuild.canPlace(Blocks.reinforcedConduit, team, dx, dy, dir, occupied)) {
                    break;
                }
                line.add(new PlanStep(dx, dy, Blocks.reinforcedConduit.name, dir,
                    "Отвод неоплазмы · (" + dx + ", " + dy + ")"));
            }
            if (line.size() > best.size()) {
                best = line;
            }
        }
        List<PlanStep> trimmed = new ArrayList<>(best);
        while (trimmed.size() >= 3) {
            PlanStep tail = trimmed.get(trimmed.size() - 1);
            int dir = tail.rotation() & 3;
            int outX = tail.x() + arc.math.geom.Geometry.d4(dir).x;
            int outY = tail.y() + arc.math.geom.Geometry.d4(dir).y;
            Tile outTile = Vars.world != null ? Vars.world.tile(outX, outY) : null;
            if (outTile != null && !outTile.solid() && outTile.build == null
                && !occupied.contains(GridPathfinder.pack(outX, outY))) {
                for (PlanStep st : trimmed) {
                    occupied.add(GridPathfinder.pack(st.x(), st.y()));
                }
                return trimmed;
            }
            trimmed.remove(trimmed.size() - 1);
        }
        return List.of();
    }

    private static int[] findBuildSite(int cx, int cy, Block block, Team team, Set<Long> occupied, int maxRadius) {
        for (int r = 2; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int tx = cx + dx;
                    int ty = cy + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    if (!SafeBuild.canPlace(block, team, tx, ty, 0, occupied)) continue;
                    if (overlapsFootprint(tx, ty, block.size, occupied)) continue;
                    return new int[]{tx, ty};
                }
            }
        }
        return null;
    }

    private static boolean overlapsFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int offset = -(size - 1) / 2;
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }
}
