package erekirassistant.logistics;

import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.production.HeatCrafter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Plans Erekir heat supply (ElectricHeater / HeatRedirector) flush against heat-consuming blocks,
 * verifying directional output-edge contact and required heat capacity (P0.6).
 */
public final class HeatRouter {
    private static final float ELECTRIC_HEATER_OUTPUT = 3f;
    private static final float SLAG_HEATER_OUTPUT = 8f;
    private static final float PHASE_HEATER_OUTPUT = 15f;
    private static final float OXIDATION_CHAMBER_OUTPUT = 5f;

    /**
     * Evaluates heat-per-power efficiency of Erekir heat producers.
     * Explicitly treats slag-incinerator as 0 heat (common player trap).
     */
    public static float heatEfficiencyScore(String blockName) {
        if (blockName == null) return 0f;
        return switch (blockName) {
            case "slag-incinerator" -> 0f; // trap: consumes slag, produces 0 heat
            case "slag-heater" -> 80f;     // 8 heat for 0 power
            case "phase-heater" -> 30f;    // 15 heat for 100 power (+ phase)
            case "oxidation-chamber" -> OXIDATION_CHAMBER_OUTPUT / 30f * 10f; // 5 heat for 30 power + oxide
            case "electric-heater" -> ELECTRIC_HEATER_OUTPUT / 100f * 10f;   // 3 heat for 100 power
            default -> 0f;
        };
    }

    /** Returns true if the block is a real heat producer (explicitly excluding slag-incinerator). */
    public static boolean isValidHeatSource(String blockName) {
        if (blockName == null || "slag-incinerator".equals(blockName)) return false;
        return "electric-heater".equals(blockName)
            || "slag-heater".equals(blockName)
            || "phase-heater".equals(blockName)
            || "oxidation-chamber".equals(blockName)
            || "neoplasia-reactor".equals(blockName);
    }

    private HeatRouter() {}

    /** Confirmed heat may only be counted after power (if required) is verified or routed. */
    public static boolean shouldCountHeaterHeat(boolean requiresPower, boolean powerRouted, boolean localPowerAvailable) {
        if (!requiresPower) return true;
        return powerRouted || localPowerAvailable;
    }

    public static boolean needsHeat(Building target) {
        if (target == null || target.block == null) return false;
        return requiredHeat(target.block) > 0.01f;
    }

    public static float requiredHeat(Block block) {
        if (block == null) return 0f;
        if (block instanceof HeatCrafter hc) {
            return Math.max(3f, hc.heatRequirement);
        }
        if (block instanceof mindustry.world.blocks.power.VariableReactor vr) {
            return vr.maxHeat;
        }
        if (block == Blocks.atmosphericConcentrator) return 24f;
        if (block == Blocks.carbideCrucible) return 40f;
        if (block == Blocks.phaseSynthesizer) return 32f;
        if (block == Blocks.surgeCrucible) return 40f;
        if (block == Blocks.fluxReactor) return 150f;
        if (block == Blocks.afflict) return 20f;
        if (block == Blocks.malign) return 144f;
        return requiredHeatByName(block.name);
    }

    /** Pure block-name heat requirement lookup for unit tests without initialized Mindustry content. */
    public static float requiredHeatByName(String blockName) {
        if (blockName == null) return 0f;
        return switch (blockName) {
            case "cyanogen-synthesizer" -> 20f;
            case "atmospheric-concentrator" -> 24f;
            case "carbide-crucible" -> 40f;
            case "phase-synthesizer" -> 32f;
            case "surge-crucible" -> 40f;
            case "flux-reactor" -> 150f;
            case "afflict" -> 20f;
            case "malign" -> 144f;
            default -> 0f;
        };
    }

    /**
     * Checks whether a heat-emitting block at (hx, hy) with given footprint (hSize, hOffset)
     * and rotation rot (0:+X, 1:+Y, 2:-X, 3:-Y) has its output face flush against the target rect.
     */
    public static boolean outputsHeatToRect(
        int hx, int hy, int hSize, int hOffset, int rot,
        int tx, int ty, int tSize
    ) {
        int hMinX = hx + hOffset;
        int hMinY = hy + hOffset;
        int hMaxX = hMinX + hSize - 1;
        int hMaxY = hMinY + hSize - 1;

        int tOff = -(tSize - 1) / 2;
        int tMinX = tx + tOff;
        int tMinY = ty + tOff;
        int tMaxX = tMinX + tSize - 1;
        int tMaxY = tMinY + tSize - 1;

        return switch (Math.floorMod(rot, 4)) {
            case 0 -> hMaxX + 1 == tMinX && hMaxY >= tMinY && hMinY <= tMaxY;
            case 1 -> hMaxY + 1 == tMinY && hMaxX >= tMinX && hMinX <= tMaxX;
            case 2 -> hMinX - 1 == tMaxX && hMaxY >= tMinY && hMinY <= tMaxY;
            case 3 -> hMinY - 1 == tMaxY && hMaxX >= tMinX && hMinX <= tMaxX;
            default -> false;
        };
    }

    public static List<PlanStep> routeHeatToRect(
        int tx, int ty, int tSize, float requiredHeat,
        Team team, Set<Long> occupied, List<PlanStep> plannedSteps
    ) {
        if (Vars.world == null || team == null || requiredHeat <= 0.01f) return List.of();
        boolean anyHeaterAvailable = (Blocks.electricHeater.unlockedNow() && Blocks.electricHeater.environmentBuildable())
            || (Blocks.slagHeater.unlockedNow() && Blocks.slagHeater.environmentBuildable())
            || (Blocks.phaseHeater.unlockedNow() && Blocks.phaseHeater.environmentBuildable());
        if (!anyHeaterAvailable) return List.of();

        float supplied = countExistingAdjacentHeat(tx, ty, tSize, team)
            + countAdjacentPlannedHeat(tx, ty, tSize, plannedSteps);
        if (supplied >= requiredHeat - 0.01f) return List.of();

        Set<Long> tempOccupied = new HashSet<>(occupied);
        List<PlanStep> result = new ArrayList<>();
        List<PlanStep> combined = new ArrayList<>(plannedSteps != null ? plannedSteps : List.of());

        supplied += placeTieredHeaters(tx, ty, tSize, requiredHeat - supplied, team, tempOccupied, combined, result);
        if (supplied < requiredHeat - 0.01f
            && Blocks.electricHeater.unlockedNow()
            && Blocks.electricHeater.environmentBuildable()) {
            supplied += placeDirectHeaters(tx, ty, tSize, requiredHeat - supplied, team, tempOccupied, combined, result);
        }

        // If direct perimeter slots are insufficient, try placing up to 2 HeatRedirector clusters
        // flush against target (e.g. left and right heat lanes) and feeding each from 3 sides.
        for (int attempt = 0; attempt < 2; attempt++) {
            if (supplied >= requiredHeat - 0.01f) break;
            if (!Blocks.heatRedirector.unlockedNow() || !Blocks.heatRedirector.environmentBuildable()) break;
            float added = tryAddRedirectorCluster(tx, ty, tSize, requiredHeat - supplied, team, tempOccupied, combined, result);
            if (added <= 0.01f) break;
            supplied += added;
        }

        // In Mindustry 160.8, HeatCrafter works at partial efficiency (heat / heatRequirement)
        // when 40 heat cannot fit directly (e.g. before PhaseHeater/SlagHeater). Keep partial heat
        // instead of discarding all heaters and blocking the plan.
        if (result.isEmpty()) {
            return List.of();
        }

        occupied.addAll(tempOccupied);
        return result;
    }

    private static float placeTieredHeaters(
        int tx, int ty, int tSize, float neededHeat,
        Team team, Set<Long> tempOccupied, List<PlanStep> combined, List<PlanStep> outSteps
    ) {
        float added = 0f;
        int tOff = -(tSize - 1) / 2;
        int tMinX = tx + tOff;
        int tMinY = ty + tOff;
        int tMaxX = tMinX + tSize - 1;
        int tMaxY = tMinY + tSize - 1;

        boolean hasPhase = Blocks.phaseHeater != null && Blocks.phaseHeater.unlockedNow()
            && Blocks.phaseHeater.environmentBuildable()
            && team.core() != null && team.core().items.get(Items.phaseFabric) >= 20;
        if (hasPhase && (neededHeat - added) >= 7f) {
            Block phase = Blocks.phaseHeater; // 2x2, sizeOffset = 0, 15 heat
            List<int[]> pCands = new ArrayList<>();
            for (int hy = tMinY; hy <= Math.max(tMinY, tMaxY - 1); hy++) {
                pCands.add(new int[]{tMinX - 2, hy, 0});
                pCands.add(new int[]{tMaxX + 1, hy, 2});
            }
            for (int hx = tMinX; hx <= Math.max(tMinX, tMaxX - 1); hx++) {
                pCands.add(new int[]{hx, tMinY - 2, 1});
                pCands.add(new int[]{hx, tMaxY + 1, 3});
            }
            for (int[] c : pCands) {
                if ((neededHeat - added) < 7f) break;
                int hx = c[0], hy = c[1], rot = c[2];
                if (!outputsHeatToRect(hx, hy, phase.size, phase.sizeOffset, rot, tx, ty, tSize)) continue;
                if (!FogHelper.isDiscovered(team, hx, hy)) continue;
                if (!SafeBuild.canPlace(phase, team, hx, hy, rot, tempOccupied)) continue;
                if (overlaps(hx, hy, phase.size, phase.sizeOffset, tempOccupied)) continue;

                Set<Long> candOcc = new HashSet<>(tempOccupied);
                markFootprint(hx, hy, phase.size, phase.sizeOffset, candOcc);
                PlanStep step = new PlanStep(hx, hy, phase.name, rot,
                    "Фазовый нагреватель «" + phase.localizedName + "» · (" + hx + ", " + hy + ")");
                List<PlanStep> candCombined = new ArrayList<>(combined);
                candCombined.add(step);
                List<PlanStep> pSteps = PowerRouter.routePowerToRect(hx, hy, phase.size, team, candOcc, candCombined);
                boolean localPower = PowerRouter.isNearExistingPower(hx, hy, phase.size, team, candCombined);
                if (!shouldCountHeaterHeat(true, !pSteps.isEmpty(), localPower)) continue;

                DuctThroughputPlanner phaseDuct = new DuctThroughputPlanner();
                List<PlanStep> fabricSteps = phaseDuct.tapExistingItemLine(
                    Items.phaseFabric, hx, hy, phase.size, team, candOcc, candCombined,
                    "Фазовая ткань (" + phase.localizedName + ")", 0.2f
                );
                if (fabricSteps.isEmpty()) continue;

                tempOccupied.addAll(candOcc);
                outSteps.add(step);
                outSteps.addAll(pSteps);
                outSteps.addAll(fabricSteps);
                combined.add(step);
                combined.addAll(pSteps);
                combined.addAll(fabricSteps);
                added += PHASE_HEATER_OUTPUT;
            }
        }

        boolean hasSlag = Blocks.slagHeater != null && Blocks.slagHeater.unlockedNow()
            && Blocks.slagHeater.environmentBuildable()
            && LiquidRouter.findExistingLiquidSource(tx, ty, Liquids.slag, team) != null;
        if (hasSlag && (neededHeat - added) >= 5f) {
            Block slagH = Blocks.slagHeater; // 3x3, sizeOffset = -1, 8 heat, 0 power
            List<int[]> sCands = List.of(
                new int[]{tMinX - 2, ty, 0},
                new int[]{tMaxX + 2, ty, 2},
                new int[]{tx, tMinY - 2, 1},
                new int[]{tx, tMaxY + 2, 3}
            );
            LiquidThroughputPlanner lp = new LiquidThroughputPlanner();
            for (int[] c : sCands) {
                if ((neededHeat - added) < 5f) break;
                int hx = c[0], hy = c[1], rot = c[2];
                if (!outputsHeatToRect(hx, hy, slagH.size, slagH.sizeOffset, rot, tx, ty, tSize)) continue;
                if (!FogHelper.isDiscovered(team, hx, hy)) continue;
                if (!SafeBuild.canPlace(slagH, team, hx, hy, rot, tempOccupied)) continue;
                if (overlaps(hx, hy, slagH.size, slagH.sizeOffset, tempOccupied)) continue;

                Set<Long> candOcc = new HashSet<>(tempOccupied);
                markFootprint(hx, hy, slagH.size, slagH.sizeOffset, candOcc);
                List<PlanStep> slagPipe = lp.routeLiquidToRect(
                    hx, hy, slagH.size, Liquids.slag, team, candOcc,
                    "Шлак для нагревателя", false, combined);
                if (!slagPipe.isEmpty()) {
                    tempOccupied.addAll(candOcc);
                    PlanStep step = new PlanStep(hx, hy, slagH.name, rot,
                        "Шлаковый нагреватель «" + slagH.localizedName + "» · (" + hx + ", " + hy + ")");
                    outSteps.add(step);
                    combined.add(step);
                    outSteps.addAll(slagPipe);
                    combined.addAll(slagPipe);
                    added += SLAG_HEATER_OUTPUT;
                }
            }
        }
        return added;
    }

    private static float placeDirectHeaters(
        int tx, int ty, int tSize, float neededHeat,
        Team team, Set<Long> tempOccupied, List<PlanStep> combined, List<PlanStep> outSteps
    ) {
        int tOff = -(tSize - 1) / 2;
        int tMinX = tx + tOff;
        int tMinY = ty + tOff;
        int tMaxX = tMinX + tSize - 1;
        int tMaxY = tMinY + tSize - 1;

        Block heater = Blocks.electricHeater; // 2x2, sizeOffset = 0
        List<int[]> candidates = new ArrayList<>();
        for (int hy = tMinY; hy <= Math.max(tMinY, tMaxY - 1); hy++) {
            candidates.add(new int[]{tMinX - 2, hy, 0});
            candidates.add(new int[]{tMaxX + 1, hy, 2});
        }
        for (int hx = tMinX; hx <= Math.max(tMinX, tMaxX - 1); hx++) {
            candidates.add(new int[]{hx, tMinY - 2, 1});
            candidates.add(new int[]{hx, tMaxY + 1, 3});
        }

        float added = 0f;
        for (int[] c : candidates) {
            if (added >= neededHeat - 0.01f) break;
            int hx = c[0], hy = c[1], rot = c[2];
            if (!outputsHeatToRect(hx, hy, heater.size, heater.sizeOffset, rot, tx, ty, tSize)) continue;
            if (!FogHelper.isDiscovered(team, hx, hy)) continue;
            if (!SafeBuild.canPlace(heater, team, hx, hy, rot, tempOccupied)) continue;
            if (overlaps(hx, hy, heater.size, heater.sizeOffset, tempOccupied)) continue;

            Set<Long> candOcc = new HashSet<>(tempOccupied);
            markFootprint(hx, hy, heater.size, heater.sizeOffset, candOcc);
            PlanStep step = new PlanStep(
                hx, hy, heater.name, rot,
                "Нагреватель «" + heater.localizedName + "» · (" + hx + ", " + hy + ")"
            );
            List<PlanStep> candCombined = new ArrayList<>(combined);
            candCombined.add(step);

            List<PlanStep> pSteps = PowerRouter.routePowerToRect(
                hx, hy, heater.size, team, candOcc, candCombined
            );
            boolean localPower = PowerRouter.isNearExistingPower(hx, hy, heater.size, team, candCombined);
            if (!shouldCountHeaterHeat(true, !pSteps.isEmpty(), localPower)) continue;

            tempOccupied.addAll(candOcc);
            outSteps.add(step);
            outSteps.addAll(pSteps);
            combined.add(step);
            combined.addAll(pSteps);
            added += ELECTRIC_HEATER_OUTPUT;
        }
        return added;
    }

    private static float tryAddRedirectorCluster(
        int tx, int ty, int tSize, float neededHeat,
        Team team, Set<Long> tempOccupied, List<PlanStep> combined, List<PlanStep> outSteps
    ) {
        Block redir = Blocks.heatRedirector; // 3x3, sizeOffset = -1
        int tOff = -(tSize - 1) / 2;
        int tMinX = tx + tOff;
        int tMinY = ty + tOff;
        int tMaxX = tMinX + tSize - 1;
        int tMaxY = tMinY + tSize - 1;

        List<int[]> rCandidates = List.of(
            new int[]{tMinX - 2, ty, 0},
            new int[]{tMaxX + 2, ty, 2},
            new int[]{tx, tMinY - 2, 1},
            new int[]{tx, tMaxY + 2, 3}
        );

        float totalAdded = 0f;
        for (int[] rc : rCandidates) {
            if (totalAdded >= neededHeat - 0.01f) break;
            int rx = rc[0], ry = rc[1], rot = rc[2];
            if (!outputsHeatToRect(rx, ry, redir.size, redir.sizeOffset, rot, tx, ty, tSize)) continue;
            if (!FogHelper.isDiscovered(team, rx, ry)) continue;
            if (!SafeBuild.canPlace(redir, team, rx, ry, rot, tempOccupied)) continue;
            if (overlaps(rx, ry, redir.size, redir.sizeOffset, tempOccupied)) continue;

            Set<Long> clusterOccupied = new HashSet<>(tempOccupied);
            markFootprint(rx, ry, redir.size, redir.sizeOffset, clusterOccupied);
            List<PlanStep> clusterSteps = new ArrayList<>();
            PlanStep redirStep = new PlanStep(
                rx, ry, redir.name, rot,
                "Теплопровод «" + redir.localizedName + "» · (" + rx + ", " + ry + ")"
            );
            clusterSteps.add(redirStep);
            List<PlanStep> clusterCombined = new ArrayList<>(combined);
            clusterCombined.add(redirStep);

            float fed = placeDirectHeaters(
                rx, ry, redir.size, neededHeat - totalAdded,
                team, clusterOccupied, clusterCombined, clusterSteps
            );
            if (fed >= ELECTRIC_HEATER_OUTPUT) {
                tempOccupied.addAll(clusterOccupied);
                outSteps.addAll(clusterSteps);
                combined.addAll(clusterSteps);
                totalAdded += fed;
            }
        }
        return totalAdded;
    }

    public static float countExistingAdjacentHeat(int tx, int ty, int tSize, Team team) {
        if (team.data() == null || team.data().buildings == null) return 0f;
        float heat = 0f;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (!(b instanceof HeatBlock hb)) continue;
            if (!outputsHeatToRect(b.tileX(), b.tileY(), b.block.size, b.block.sizeOffset, b.rotation, tx, ty, tSize)) {
                continue;
            }
            float h = hb.heat();
            if (h <= 0.01f && b.block instanceof HeatProducer hp) {
                h = hp.heatOutput;
            }
            if (h > 0.01f) heat += h;
        }
        return heat;
    }

    private static float countAdjacentPlannedHeat(int tx, int ty, int tSize, List<PlanStep> plannedSteps) {
        if (plannedSteps == null) return 0f;
        float heat = 0f;
        for (PlanStep st : plannedSteps) {
            if (st == null) continue;
            Block hb = null;
            float output = 0f;
            if (Blocks.electricHeater.name.equals(st.blockName())) {
                hb = Blocks.electricHeater;
                output = ELECTRIC_HEATER_OUTPUT;
            } else if (Blocks.slagHeater.name.equals(st.blockName())) {
                hb = Blocks.slagHeater;
                output = SLAG_HEATER_OUTPUT;
            } else if (Blocks.phaseHeater.name.equals(st.blockName())) {
                hb = Blocks.phaseHeater;
                output = PHASE_HEATER_OUTPUT;
            } else if (Blocks.heatRedirector.name.equals(st.blockName())) {
                hb = Blocks.heatRedirector;
                output = ELECTRIC_HEATER_OUTPUT;
            }
            if (hb != null && outputsHeatToRect(st.x(), st.y(), hb.size, hb.sizeOffset,
                st.rotation(), tx, ty, tSize)) {
                boolean connected;
                if (hb == Blocks.heatRedirector) {
                    float fed = countDirectPlannedHeat(st.x(), st.y(), hb.size, plannedSteps);
                    connected = fed > 0.01f;
                    output = fed;
                } else if (hb == Blocks.slagHeater) {
                    connected = hasPlannedLiquidNear(plannedSteps, st.x(), st.y());
                } else {
                    connected = hasPlannedPowerNear(plannedSteps, st.x(), st.y());
                }
                if (connected) heat += output;
            }
        }
        return heat;
    }

    private static float countDirectPlannedHeat(int tx, int ty, int tSize, List<PlanStep> plannedSteps) {
        if (plannedSteps == null) return 0f;
        float heat = 0f;
        for (PlanStep st : plannedSteps) {
            if (st == null) continue;
            Block hb = null;
            float output = 0f;
            if (Blocks.electricHeater.name.equals(st.blockName())) {
                hb = Blocks.electricHeater;
                output = ELECTRIC_HEATER_OUTPUT;
            } else if (Blocks.slagHeater.name.equals(st.blockName())) {
                hb = Blocks.slagHeater;
                output = SLAG_HEATER_OUTPUT;
            } else if (Blocks.phaseHeater.name.equals(st.blockName())) {
                hb = Blocks.phaseHeater;
                output = PHASE_HEATER_OUTPUT;
            }
            if (hb != null && outputsHeatToRect(st.x(), st.y(), hb.size, hb.sizeOffset,
                st.rotation(), tx, ty, tSize)) {
                boolean connected = (hb == Blocks.slagHeater)
                    ? hasPlannedLiquidNear(plannedSteps, st.x(), st.y())
                    : hasPlannedPowerNear(plannedSteps, st.x(), st.y());
                if (connected) heat += output;
            }
        }
        return heat;
    }

    private static boolean hasPlannedPowerNear(List<PlanStep> steps, int hx, int hy) {
        for (PlanStep st : steps) {
            if (st == null) continue;
            if (Blocks.beamNode.name.equals(st.blockName())) {
                int range = 10;
                if ((st.x() == hx || st.y() == hy) && Math.max(Math.abs(st.x() - hx), Math.abs(st.y() - hy)) <= range) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasPlannedLiquidNear(List<PlanStep> steps, int hx, int hy) {
        for (PlanStep st : steps) {
            if (st == null) continue;
            if (Blocks.reinforcedConduit.name.equals(st.blockName())
                || Blocks.reinforcedBridgeConduit.name.equals(st.blockName())
                || Blocks.reinforcedLiquidRouter.name.equals(st.blockName())
                || Blocks.reinforcedPump.name.equals(st.blockName())) {
                int dx = Math.abs(st.x() - hx);
                int dy = Math.abs(st.y() - hy);
                if (dx <= 2 && dy <= 2 && (dx == 2 || dy == 2) && (dx <= 1 || dy <= 1)) return true;
            }
        }
        return false;
    }

    private static boolean overlaps(int cx, int cy, int size, int offset, Set<Long> occupied) {
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                if (occupied.contains(GridPathfinder.pack(x, y))) return true;
            }
        }
        return false;
    }

    private static void markFootprint(int cx, int cy, int size, int offset, Set<Long> occupied) {
        for (int x = cx + offset; x < cx + offset + size; x++) {
            for (int y = cy + offset; y < cy + offset + size; y++) {
                occupied.add(GridPathfinder.pack(x, y));
            }
        }
    }
}
