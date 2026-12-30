package erekirassistant.logistics;

import arc.math.geom.Geometry;
import erekirassistant.mining.MiningPlanFactory;
import erekirassistant.planning.PlanStep;
import erekirassistant.planning.ReplacePolicy;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.liquid.LiquidRouter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shares planned and existing Erekir ReinforcedConduit / ReinforcedLiquidRouter networks of the same liquid,
 * inserting a ReinforcedLiquidRouter when branching off a straight conduit, and auto-building
 * Electrolyzer (hydrogen/ozone), CyanogenSynthesizer (cyanogen), or AtmosphericConcentrator (nitrogen)
 * when no source exists yet.
 */
public final class LiquidThroughputPlanner {
    private static final double MAX_EXISTING_HYDROGEN_DIST = 40.0;
    private static final double MAX_SHARE_DIST = 72.0;
    private final Map<Liquid, List<int[]>> plannedPipes = new HashMap<>();
    private final List<int[]> plannedElectrolyzers = new ArrayList<>();
    private final Map<Liquid, List<int[]>> plannedProducers = new HashMap<>();
    private final Map<Long, Liquid> plannedLiquidByTile = new HashMap<>();
    private final Set<Long> claimedProducers = new HashSet<>();
    private boolean routingPumpHydrogen = false;

    public record Snapshot(
        Map<Liquid, List<int[]>> plannedPipes,
        List<int[]> plannedElectrolyzers,
        Map<Liquid, List<int[]>> plannedProducers,
        Map<Long, Liquid> plannedLiquidByTile,
        Set<Long> claimedProducers
    ) {}

    public Snapshot snapshot() {
        Map<Liquid, List<int[]>> pipesCopy = new HashMap<>();
        plannedPipes.forEach((k, v) -> pipesCopy.put(k, new ArrayList<>(v)));
        Map<Liquid, List<int[]>> prodCopy = new HashMap<>();
        plannedProducers.forEach((k, v) -> prodCopy.put(k, new ArrayList<>(v)));
        return new Snapshot(pipesCopy, new ArrayList<>(plannedElectrolyzers), prodCopy,
            new HashMap<>(plannedLiquidByTile), new HashSet<>(claimedProducers));
    }

    public void restore(Snapshot snap) {
        if (snap == null) return;
        plannedPipes.clear();
        snap.plannedPipes().forEach((k, v) -> plannedPipes.put(k, new ArrayList<>(v)));
        plannedElectrolyzers.clear();
        plannedElectrolyzers.addAll(snap.plannedElectrolyzers());
        plannedProducers.clear();
        snap.plannedProducers().forEach((k, v) -> plannedProducers.put(k, new ArrayList<>(v)));
        plannedLiquidByTile.clear();
        plannedLiquidByTile.putAll(snap.plannedLiquidByTile());
        claimedProducers.clear();
        claimedProducers.addAll(snap.claimedProducers());
    }

    public List<PlanStep> routeLiquidToRect(
        int targetX,
        int targetY,
        int targetSize,
        Liquid liquid,
        Team team,
        Set<Long> occupied,
        String label
    ) {
        return routeLiquidToRect(targetX, targetY, targetSize, liquid, team, occupied, label, true, List.of());
    }

    public List<PlanStep> routeLiquidToRect(
        int targetX,
        int targetY,
        int targetSize,
        Liquid liquid,
        Team team,
        Set<Long> occupied,
        String label,
        boolean allowAutoBuildProducer,
        List<PlanStep> plannedSteps
    ) {
        if (Vars.world == null || team == null || liquid == null) return List.of();
        if (!Blocks.reinforcedConduit.unlockedNow() || !Blocks.reinforcedConduit.environmentBuildable()) {
            return List.of();
        }

        // 0. Prefer a nearby free liquid producer (e.g. VentCondenser / ReinforcedPump) whose liquid isn't going anywhere yet
        Building freeProducer = erekirassistant.logistics.LiquidRouter.findFreeExistingLiquidSource(
            targetX, targetY, liquid, team, claimedProducers
        );
        if (freeProducer != null
            && Math.hypot(freeProducer.tileX() - targetX, freeProducer.tileY() - targetY) <= MAX_SHARE_DIST) {
            List<PlanStep> direct = GridPathfinder.routeRectToRect(
                freeProducer.tileX(), freeProducer.tileY(), freeProducer.block.size,
                targetX, targetY, targetSize,
                Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                team, occupied, label, liquid, plannedLiquidByTile
            );
            if (!direct.isEmpty()) {
                claimedProducers.add(GridPathfinder.pack(freeProducer.tileX(), freeProducer.tileY()));
                recordPipes(liquid, direct);
                return direct;
            }
        }

        // 1. Tap an already-planned conduit branch of the same liquid via ReinforcedLiquidRouter
        List<int[]> pipes = plannedPipes.get(liquid);
        if (pipes != null && !pipes.isEmpty()) {
            int[] best = null;
            double bestDist = MAX_SHARE_DIST;
            for (int[] p : pipes) {
                double d = Math.hypot(p[0] - targetX, p[1] - targetY);
                if (d >= 2.0 && d < bestDist) {
                    bestDist = d;
                    best = p;
                }
            }
            if (best != null) {
                List<int[]> lateral = lateralPipeStarts(best[0], best[1], best.length > 2 ? best[2] : -1, team, occupied);
                List<PlanStep> merge = lateral.isEmpty() ? List.of() : GridPathfinder.routeFromStarts(
                    lateral, targetX, targetY, targetSize,
                    Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                    team, occupied, label, liquid, plannedLiquidByTile
                );
                if (!merge.isEmpty()) {
                    List<PlanStep> out = new ArrayList<>();
                    if (Blocks.reinforcedLiquidRouter.unlockedNow() && Blocks.reinforcedLiquidRouter.environmentBuildable()) {
                        out.add(new PlanStep(best[0], best[1], Blocks.reinforcedLiquidRouter.name, 0,
                            "Замена трубы на жидкостный маршрутизатор " + liquid.localizedName
                                + " (" + best[0] + ", " + best[1] + ")",
                            ReplacePolicy.REPLACE_OWN_CONDUIT, Blocks.reinforcedConduit.name));
                    }
                    out.addAll(merge);
                    recordPipes(liquid, merge);
                    return out;
                }
            }
        }

        // 2. Tap an existing allied ReinforcedConduit or ReinforcedLiquidRouter carrying the same liquid
        Building existing = findNearestMatchingConduit(targetX, targetY, liquid, team, MAX_SHARE_DIST);
        if (existing != null && (occupied == null || !occupied.contains(GridPathfinder.pack(existing.tileX(), existing.tileY())))) {
            List<int[]> lateral = (existing.block instanceof LiquidRouter)
                ? lateralPipeStarts(existing.tileX(), existing.tileY(), -1, team, occupied)
                : lateralPipeStarts(existing.tileX(), existing.tileY(), existing.rotation, team, occupied);
            List<PlanStep> merge = lateral.isEmpty() ? List.of() : GridPathfinder.routeFromStarts(
                lateral, targetX, targetY, targetSize,
                Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                team, occupied, label, liquid, plannedLiquidByTile
            );
            if (!merge.isEmpty()) {
                List<PlanStep> out = new ArrayList<>();
                if (!(existing.block instanceof LiquidRouter)
                    && Blocks.reinforcedLiquidRouter.unlockedNow()
                    && Blocks.reinforcedLiquidRouter.environmentBuildable()) {
                    String origConduit = existing.block != null ? existing.block.name : Blocks.reinforcedConduit.name;
                    out.add(new PlanStep(existing.tileX(), existing.tileY(), Blocks.reinforcedLiquidRouter.name, 0,
                        "Замена трубы на жидкостный маршрутизатор " + liquid.localizedName
                            + " (" + existing.tileX() + ", " + existing.tileY() + ")",
                        ReplacePolicy.REPLACE_OWN_CONDUIT, origConduit));
                }
                out.addAll(merge);
                recordPipes(liquid, merge);
                return out;
            }
        }

        // 3. Reuse closest already-planned Electrolyzer within reasonable range
        if ((liquid == Liquids.hydrogen || liquid == Liquids.ozone) && !plannedElectrolyzers.isEmpty()) {
            List<int[]> sortedEls = new ArrayList<>(plannedElectrolyzers);
            sortedEls.sort(java.util.Comparator.comparingDouble(el -> Math.hypot(el[0] - targetX, el[1] - targetY)));
            int portDir = liquid == Liquids.ozone ? 1 : 3;
            int portOff = Blocks.electrolyzer.size / 2 + 1;
            for (int[] el : sortedEls) {
                if (Math.hypot(el[0] - targetX, el[1] - targetY) > MAX_EXISTING_HYDROGEN_DIST) continue;
                int portX = el[0] + arc.math.geom.Geometry.d4x(portDir) * portOff;
                int portY = el[1] + arc.math.geom.Geometry.d4y(portDir) * portOff;
                if (occupied != null && occupied.contains(GridPathfinder.pack(portX, portY))) continue;
                if (!SafeBuild.canPlace(Blocks.reinforcedConduit, team, portX, portY, portDir, occupied)) continue;
                Set<Long> portOcc = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
                portOcc.add(GridPathfinder.pack(portX, portY));
                int exitX = portX + arc.math.geom.Geometry.d4x(portDir);
                int exitY = portY + arc.math.geom.Geometry.d4y(portDir);
                List<PlanStep> route = (!portOcc.contains(GridPathfinder.pack(exitX, exitY))
                    && SafeBuild.canPlace(Blocks.reinforcedConduit, team, exitX, exitY, portDir, portOcc))
                    ? GridPathfinder.routeRectToRect(
                        exitX, exitY, 1, targetX, targetY, targetSize,
                        Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                        team, portOcc, label, liquid, plannedLiquidByTile)
                    : List.of();
                if (!route.isEmpty()) {
                    List<PlanStep> withPort = new ArrayList<>();
                    withPort.add(new PlanStep(portX, portY, Blocks.reinforcedConduit.name, portDir, label));
                    withPort.addAll(route);
                    recordPipes(liquid, withPort);
                    if (occupied != null) {
                        for (PlanStep ws : withPort) occupied.add(GridPathfinder.pack(ws.x(), ws.y()));
                    }
                    return withPort;
                }
            }
        }
        List<int[]> prevProducers = plannedProducers.get(liquid);
        if (prevProducers != null && !prevProducers.isEmpty()) {
            int[] pr = prevProducers.get(0);
            List<PlanStep> route = GridPathfinder.routeRectToRect(
                pr[0], pr[1], pr[2],
                targetX, targetY, targetSize,
                Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                team, occupied, label, liquid, plannedLiquidByTile
            );
            if (!route.isEmpty()) {
                recordPipes(liquid, route);
                return route;
            }
        }

        // 4. Delegate to existing producer (or VentCondenser / ReinforcedPump when allowAutoBuildProducer)
        if (allowAutoBuildProducer) {
            Building existingProd = erekirassistant.logistics.LiquidRouter.findExistingLiquidSource(targetX, targetY, liquid, team);
            // For hydrogen, don't drag a pipe across the whole map — prefer building a local Electrolyzer
            // near the nearest water condenser so all nearby big drills can connect to it.
            if (liquid == Liquids.hydrogen && !routingPumpHydrogen && isBuildable(Blocks.electrolyzer)) {
                double existingDist = existingProd != null
                    ? Math.hypot(existingProd.tileX() - targetX, existingProd.tileY() - targetY)
                    : Double.MAX_VALUE;
                if (existingDist > MAX_EXISTING_HYDROGEN_DIST) {
                    List<PlanStep> localHydro = tryBuildElectrolyzerAndRoute(
                        targetX, targetY, targetSize, liquid, team, occupied, label, plannedSteps);
                    if (!localHydro.isEmpty()) return localHydro;
                }
            }
            List<PlanStep> fresh = erekirassistant.logistics.LiquidRouter.routeLiquidToRect(
                targetX, targetY, targetSize, liquid, team, occupied, label
            );
            if (!fresh.isEmpty()) {
                if (existingProd != null) {
                    claimedProducers.add(GridPathfinder.pack(existingProd.tileX(), existingProd.tileY()));
                }
                recordPipes(liquid, fresh);
                PlanStep pumpStep = null;
                boolean hasHydroInFresh = false;
                for (PlanStep fs : fresh) {
                    if (fs == null) continue;
                    if (Blocks.reinforcedPump.name.equals(fs.blockName())) {
                        pumpStep = fs;
                    } else if (fs.purpose() != null && fs.purpose().contains("Водород")) {
                        hasHydroInFresh = true;
                    }
                }
                if (pumpStep != null && !hasHydroInFresh && !routingPumpHydrogen) {
                    List<PlanStep> withHydro = new ArrayList<>(fresh);
                    List<PlanStep> combinedForPump = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
                    combinedForPump.addAll(withHydro);
                    routingPumpHydrogen = true;
                    List<PlanStep> hydro;
                    try {
                        hydro = routeLiquidToRect(
                            pumpStep.x(), pumpStep.y(), Blocks.reinforcedPump.size,
                            Liquids.hydrogen, team, occupied, "Водород для насоса", true, combinedForPump
                        );
                    } finally {
                        routingPumpHydrogen = false;
                    }
                    if (!hydro.isEmpty()) {
                        withHydro.addAll(hydro);
                        return withHydro;
                    }
                }
                return fresh;
            }

            // 5. Auto-build Electrolyzer for required hydrogen/ozone
            if ((liquid == Liquids.hydrogen || liquid == Liquids.ozone)
                && !routingPumpHydrogen && isBuildable(Blocks.electrolyzer)) {
                List<PlanStep> built = tryBuildElectrolyzerAndRoute(
                    targetX, targetY, targetSize, liquid, team, occupied, label, plannedSteps);
                if (!built.isEmpty()) return built;
            }

            // 6. Auto-build CyanogenSynthesizer for cyanogen (arkycite + graphite + heat + power)
            if (liquid == Liquids.cyanogen && isBuildable(Blocks.cyanogenSynthesizer)) {
                List<PlanStep> built = tryBuildCyanogenSynthesizerAndRoute(
                    targetX, targetY, targetSize, team, occupied, label, plannedSteps);
                if (!built.isEmpty()) return built;
            }

            // 7. Auto-build AtmosphericConcentrator for nitrogen (heat + power)
            if (liquid == Liquids.nitrogen && isBuildable(Blocks.atmosphericConcentrator)) {
                List<PlanStep> built = tryBuildAtmosphericConcentratorAndRoute(
                    targetX, targetY, targetSize, team, occupied, label, plannedSteps);
                if (!built.isEmpty()) return built;
            }
        } else {
            // Optional boost: only tap an already-built producer building, don't construct new condensers/electrolyzers
            Building producer = erekirassistant.logistics.LiquidRouter.findExistingLiquidSource(targetX, targetY, liquid, team);
            if (producer != null) {
                List<PlanStep> route = GridPathfinder.routeRectToRect(
                    producer.tileX(), producer.tileY(), producer.block.size,
                    targetX, targetY, targetSize,
                    Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                    team, occupied, label
                );
                if (!route.isEmpty()) {
                    recordPipes(liquid, route);
                    return route;
                }
            }
        }

        return List.of();
    }

    private static boolean isBuildable(Block block) {
        return block != null
            && block.unlockedNow()
            && block.environmentBuildable()
            && (Vars.state == null || Vars.state.rules == null || !Vars.state.rules.bannedBlocks.contains(block));
    }

    private List<PlanStep> tryBuildElectrolyzerAndRoute(
        int targetX, int targetY, int targetSize, Liquid liquid,
        Team team, Set<Long> occupied, String label, List<PlanStep> plannedSteps
    ) {
        int[] site = null;
        // Prefer placing the Electrolyzer right next to the nearest water condenser (VentCondenser)
        // within a reasonable distance of the drill cluster, rather than dragging water/hydrogen across the map.
        Building waterSrc = erekirassistant.logistics.LiquidRouter.findExistingLiquidSource(
            targetX, targetY, Liquids.water, team);
        if (waterSrc != null
            && Math.hypot(waterSrc.tileX() - targetX, waterSrc.tileY() - targetY) <= MAX_EXISTING_HYDROGEN_DIST) {
            int[] candidate = findSiteNear(waterSrc.tileX(), waterSrc.tileY(), Blocks.electrolyzer, team, occupied);
            if (candidate != null
                && Math.hypot(candidate[0] - targetX, candidate[1] - targetY) <= MAX_EXISTING_HYDROGEN_DIST * 1.5) {
                site = candidate;
            }
        }
        if (site == null) {
            site = findSiteNear(targetX, targetY, Blocks.electrolyzer, team, occupied);
        }
        if (site == null) return List.of();

        int ex = site[0];
        int ey = site[1];
        int size = Blocks.electrolyzer.size;
        Snapshot snap = snapshot();
        Set<Long> tempOccupied = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
        markFootprint(ex, ey, size, tempOccupied);

        List<PlanStep> steps = new ArrayList<>();
        steps.add(new PlanStep(ex, ey, Blocks.electrolyzer.name, 0,
            Blocks.electrolyzer.localizedName + " для " + liquid.localizedName + " (" + ex + ", " + ey + ")"));

        List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
        combined.addAll(steps);

        List<PlanStep> water = routeLiquidToRect(
            ex, ey, size, Liquids.water, team, tempOccupied,
            "Вода (" + Blocks.electrolyzer.localizedName + ")", true, combined
        );
        if (water.isEmpty()) { restore(snap); return List.of(); }
        steps.addAll(water);
        combined.addAll(water);

        int portDir = liquid == Liquids.ozone ? 1 : (liquid == Liquids.hydrogen ? 3 : 0);
        int portOff = size / 2 + 1;
        int portX = ex + arc.math.geom.Geometry.d4x(portDir) * portOff;
        int portY = ey + arc.math.geom.Geometry.d4y(portDir) * portOff;
        if (tempOccupied.contains(GridPathfinder.pack(portX, portY))
            || !SafeBuild.canPlace(Blocks.reinforcedConduit, team, portX, portY, portDir, tempOccupied)) {
            restore(snap);
            return List.of();
        }
        tempOccupied.add(GridPathfinder.pack(portX, portY));
        int exitX = portX + arc.math.geom.Geometry.d4x(portDir);
        int exitY = portY + arc.math.geom.Geometry.d4y(portDir);
        List<PlanStep> routedFromPort = (!tempOccupied.contains(GridPathfinder.pack(exitX, exitY))
            && SafeBuild.canPlace(Blocks.reinforcedConduit, team, exitX, exitY, portDir, tempOccupied))
            ? GridPathfinder.routeRectToRect(
                exitX, exitY, 1, targetX, targetY, targetSize,
                Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
                team, tempOccupied, label, liquid, plannedLiquidByTile)
            : List.of();
        if (routedFromPort.isEmpty()) { restore(snap); return List.of(); }
        List<PlanStep> outPipe = new ArrayList<>();
        outPipe.add(new PlanStep(portX, portY, Blocks.reinforcedConduit.name, portDir, label));
        outPipe.addAll(routedFromPort);

        if (PowerAuditor.needsMorePower(team, 1.5f) && !PowerAuditor.hasPlannedGenerator(combined)) {
            List<PlanStep> gen = PowerAuditor.planPowerSource(ex, ey, team, tempOccupied, combined);
            steps.addAll(gen);
            combined.addAll(gen);
        }
        List<PlanStep> pSteps = PowerRouter.routePowerToRect(ex, ey, size, team, tempOccupied, combined);
        if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(ex, ey, size, team, combined)) { restore(snap); return List.of(); }
        steps.addAll(pSteps);

        if (occupied != null) occupied.addAll(tempOccupied);
        plannedElectrolyzers.add(new int[]{ex, ey});
        recordPipes(liquid, outPipe);
        steps.addAll(outPipe);
        return steps;
    }

    private List<PlanStep> tryBuildCyanogenSynthesizerAndRoute(
        int targetX, int targetY, int targetSize,
        Team team, Set<Long> occupied, String label, List<PlanStep> plannedSteps
    ) {
        Block synth = Blocks.cyanogenSynthesizer;
        int[] site = findSiteNear(targetX, targetY, synth, team, occupied);
        if (site == null) return List.of();

        int sx = site[0];
        int sy = site[1];
        Snapshot snap = snapshot();
        Set<Long> tempOccupied = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
        markFootprint(sx, sy, synth.size, tempOccupied);

        List<PlanStep> steps = new ArrayList<>();
        steps.add(new PlanStep(sx, sy, synth.name, 0,
            synth.localizedName + " (" + sx + ", " + sy + ")"));

        List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
        combined.addAll(steps);

        List<PlanStep> arkycite = routeLiquidToRect(
            sx, sy, synth.size, Liquids.arkycite, team, tempOccupied,
            "Аркицит (" + synth.localizedName + ")", true, combined
        );
        if (arkycite.isEmpty()) { restore(snap); return List.of(); }
        steps.addAll(arkycite);
        combined.addAll(arkycite);

        List<PlanStep> heat = HeatRouter.routeHeatToRect(
            sx, sy, synth.size, HeatRouter.requiredHeat(synth), team, tempOccupied, combined
        );
        if (heat.isEmpty()) { restore(snap); return List.of(); }
        steps.addAll(heat);
        combined.addAll(heat);

        DuctThroughputPlanner dp = new DuctThroughputPlanner();
        List<PlanStep> graphite = dp.tapExistingItemLine(
            Items.graphite, sx, sy, synth.size, team, tempOccupied, combined,
            "Графит (" + synth.localizedName + ")"
        );
        if (!graphite.isEmpty()) {
            steps.addAll(graphite);
            combined.addAll(graphite);
        } else {
            List<PlanStep> minedGraphite = new ArrayList<>();
            List<String> dummyWarn = new ArrayList<>();
            if (MiningPlanFactory.wireMissingInputToBuilding(
                Items.graphite, sx, sy, synth.size, 1, team, tempOccupied, dp, this, minedGraphite, dummyWarn)) {
                steps.addAll(minedGraphite);
                combined.addAll(minedGraphite);
            } else {
                restore(snap);
                return List.of();
            }
        }

        List<PlanStep> outPipe = GridPathfinder.routeRectToRect(
            sx, sy, synth.size, targetX, targetY, targetSize,
            Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
            team, tempOccupied, label
        );
        if (outPipe.isEmpty()) { restore(snap); return List.of(); }

        if (PowerAuditor.needsMorePower(team, 2.0f) && !PowerAuditor.hasPlannedGenerator(combined)) {
            List<PlanStep> gen = PowerAuditor.planPowerSource(sx, sy, team, tempOccupied, combined);
            steps.addAll(gen);
            combined.addAll(gen);
        }
        List<PlanStep> pSteps = PowerRouter.routePowerToRect(sx, sy, synth.size, team, tempOccupied, combined);
        if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(sx, sy, synth.size, team, combined)) { restore(snap); return List.of(); }
        steps.addAll(pSteps);

        if (occupied != null) occupied.addAll(tempOccupied);
        plannedProducers.computeIfAbsent(Liquids.cyanogen, k -> new ArrayList<>())
            .add(new int[]{sx, sy, synth.size});
        recordPipes(Liquids.cyanogen, outPipe);
        steps.addAll(outPipe);
        return steps;
    }

    private List<PlanStep> tryBuildAtmosphericConcentratorAndRoute(
        int targetX, int targetY, int targetSize,
        Team team, Set<Long> occupied, String label, List<PlanStep> plannedSteps
    ) {
        Block conc = Blocks.atmosphericConcentrator;
        int[] site = findSiteNear(targetX, targetY, conc, team, occupied);
        if (site == null) return List.of();

        int cx = site[0];
        int cy = site[1];
        Snapshot snap = snapshot();
        Set<Long> tempOccupied = occupied != null ? new HashSet<>(occupied) : new HashSet<>();
        markFootprint(cx, cy, conc.size, tempOccupied);

        List<PlanStep> steps = new ArrayList<>();
        steps.add(new PlanStep(cx, cy, conc.name, 0,
            conc.localizedName + " (" + cx + ", " + cy + ")"));

        List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());
        combined.addAll(steps);

        List<PlanStep> heat = HeatRouter.routeHeatToRect(
            cx, cy, conc.size, HeatRouter.requiredHeat(conc), team, tempOccupied, combined
        );
        if (heat.isEmpty()) { restore(snap); return List.of(); }
        steps.addAll(heat);
        combined.addAll(heat);

        List<PlanStep> outPipe = GridPathfinder.routeRectToRect(
            cx, cy, conc.size, targetX, targetY, targetSize,
            Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
            team, tempOccupied, label
        );
        if (outPipe.isEmpty()) { restore(snap); return List.of(); }

        if (PowerAuditor.needsMorePower(team, 2.0f) && !PowerAuditor.hasPlannedGenerator(combined)) {
            List<PlanStep> gen = PowerAuditor.planPowerSource(cx, cy, team, tempOccupied, combined);
            steps.addAll(gen);
            combined.addAll(gen);
        }
        List<PlanStep> pSteps = PowerRouter.routePowerToRect(cx, cy, conc.size, team, tempOccupied, combined);
        if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(cx, cy, conc.size, team, combined)) { restore(snap); return List.of(); }
        steps.addAll(pSteps);

        if (occupied != null) occupied.addAll(tempOccupied);
        plannedProducers.computeIfAbsent(Liquids.nitrogen, k -> new ArrayList<>())
            .add(new int[]{cx, cy, conc.size});
        recordPipes(Liquids.nitrogen, outPipe);
        steps.addAll(outPipe);
        return steps;
    }

    private static int[] findSiteNear(int nearX, int nearY, Block block, Team team, Set<Long> occupied) {
        for (int r = 3; r <= 22; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int x = nearX + dx;
                    int y = nearY + dy;
                    if (!FogHelper.isDiscovered(team, x, y)) continue;
                    if (SafeBuild.canPlace(block, team, x, y, 0, occupied)) {
                        return new int[]{x, y};
                    }
                }
            }
        }
        return null;
    }

    private static void markFootprint(int cx, int cy, int size, Set<Long> occupied) {
        int off = -(size - 1) / 2;
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                occupied.add(GridPathfinder.pack(cx + off + dx, cy + off + dy));
            }
        }
    }

    private static List<int[]> lateralPipeStarts(int rx, int ry, int pipeRot, Team team, Set<Long> occupied) {
        List<int[]> starts = new ArrayList<>(4);
        int[] dirs = (pipeRot >= 0)
            ? new int[]{(pipeRot + 1) & 3, (pipeRot + 3) & 3}
            : new int[]{0, 1, 2, 3};
        for (int dir : dirs) {
            int nx = rx + Geometry.d4x(dir);
            int ny = ry + Geometry.d4y(dir);
            if (!FogHelper.isDiscovered(team, nx, ny)) continue;
            if (occupied != null && occupied.contains(GridPathfinder.pack(nx, ny))) continue;
            if (!SafeBuild.canPlace(Blocks.reinforcedConduit, team, nx, ny, dir, occupied)) continue;
            starts.add(new int[]{nx, ny, dir});
        }
        return starts;
    }

    private void recordPipes(Liquid liquid, List<PlanStep> steps) {
        List<int[]> list = plannedPipes.computeIfAbsent(liquid, k -> new ArrayList<>());
        for (PlanStep st : steps) {
            String bn = st.blockName();
            if (Blocks.reinforcedConduit.name.equals(bn)
                || Blocks.reinforcedBridgeConduit.name.equals(bn)
                || Blocks.reinforcedLiquidRouter.name.equals(bn)) {
                plannedLiquidByTile.put(GridPathfinder.pack(st.x(), st.y()), liquid);
                if (Blocks.reinforcedConduit.name.equals(bn)) {
                    list.add(new int[]{st.x(), st.y(), st.rotation() & 3});
                }
            }
        }
    }

    private static Building findNearestMatchingConduit(int x, int y, Liquid liquid, Team team, double maxDist) {
        if (Vars.world == null || team == null || team.data() == null || liquid == null) return null;
        Building best = null;
        double bestDist = maxDist;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (!(b.block instanceof Conduit || b.block instanceof LiquidRouter)) continue;
            if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
            if (b.liquids == null || b.liquids.get(liquid) <= 0.1f) continue;
            double d = Math.hypot(b.tileX() - x, b.tileY() - y);
            if (d >= 2.0 && d < bestDist) {
                bestDist = d;
                best = b;
            }
        }
        return best;
    }
}
