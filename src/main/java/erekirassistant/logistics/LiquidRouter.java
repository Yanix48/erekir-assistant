package erekirassistant.logistics;

import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.type.LiquidStack;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.meta.Attribute;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Routes Erekir liquids (water coolant/boosters, arkycite, slag, ozone, hydrogen, nitrogen, cyanogen)
 * to buildings or planned rectangles using ReinforcedConduit / ReinforcedBridgeConduit,
 * placing VentCondenser or ReinforcedPump if needed.
 */
public final class LiquidRouter {
    private LiquidRouter() {}

    public static List<PlanStep> routeLiquidToRect(
        int targetX,
        int targetY,
        int targetSize,
        Liquid liquid,
        Team team,
        Set<Long> occupied,
        String label
    ) {
        if (Vars.world == null || team == null || liquid == null) return List.of();
        if (!Blocks.reinforcedConduit.unlockedNow() || !Blocks.reinforcedConduit.environmentBuildable()) {
            return List.of();
        }

        // 1. Try existing allied building outputting this liquid (even if its internal buffer is currently empty)
        Building existing = findExistingLiquidSource(targetX, targetY, liquid, team);
        if (existing != null) {
            List<PlanStep> route = routeFromRectToRect(
                existing.tileX(), existing.tileY(), existing.block.size,
                targetX, targetY, targetSize,
                team, occupied, label, liquid
            );
            if (!route.isEmpty()) return route;
        }

        // 2. If liquid is water, prefer VentCondenser when no hydrogen source exists (since ReinforcedPump requires hydrogen)
        if (liquid == Liquids.water) {
            boolean hasHydro = findExistingLiquidSource(targetX, targetY, Liquids.hydrogen, team) != null;
            if (hasHydro) {
                List<PlanStep> pumpRoute = tryPlacePumpAndRoute(
                    targetX, targetY, targetSize, Liquids.water, team, occupied, label);
                if (!pumpRoute.isEmpty()) return pumpRoute;
            }
            List<PlanStep> ventRoute = tryPlaceVentCondenserAndRoute(
                targetX, targetY, targetSize, team, occupied, label);
            if (!ventRoute.isEmpty()) return ventRoute;
            if (!hasHydro) {
                List<PlanStep> pumpRoute = tryPlacePumpAndRoute(
                    targetX, targetY, targetSize, Liquids.water, team, occupied, label);
                if (!pumpRoute.isEmpty()) return pumpRoute;
            }
        }

        // 3. If liquid is arkycite or slag, try placing a ReinforcedPump on matching floor liquid
        if (liquid == Liquids.arkycite || liquid == Liquids.slag) {
            return tryPlacePumpAndRoute(targetX, targetY, targetSize, liquid, team, occupied, label);
        }

        return List.of();
    }

    public static Building findExistingLiquidSource(int nearX, int nearY, Liquid liquid, Team team) {
        return findExistingLiquidSource(nearX, nearY, liquid, team, null, false);
    }

    /** Finds the nearest liquid producer whose liquid is not yet routed anywhere. */
    public static Building findFreeExistingLiquidSource(
        int nearX, int nearY, Liquid liquid, Team team, Set<Long> alreadyClaimed
    ) {
        return findExistingLiquidSource(nearX, nearY, liquid, team, alreadyClaimed, true);
    }

    private static Building findExistingLiquidSource(
        int nearX, int nearY, Liquid liquid, Team team, Set<Long> alreadyClaimed, boolean freeOnly
    ) {
        if (team == null || team.data() == null || liquid == null) return null;
        Building best = null;
        double bestScore = Double.MAX_VALUE;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            if (!b.block.outputsLiquid || b.block instanceof Conduit || b.block instanceof LiquidBridge
                || b.block instanceof mindustry.world.blocks.liquid.LiquidRouter) continue;
            if (!FogHelper.isDiscovered(team, b.tileX(), b.tileY())) continue;
            if (!outputsLiquid(b, liquid)) continue;
            if (alreadyClaimed != null && alreadyClaimed.contains(GridPathfinder.pack(b.tileX(), b.tileY()))) continue;
            boolean connected = hasOutgoingLiquidConnection(b);
            if (freeOnly && connected) continue;
            double d = Math.hypot(b.tileX() - nearX, b.tileY() - nearY) + (connected ? 1000.0 : 0.0);
            if (d < bestScore) {
                bestScore = d;
                best = b;
            }
        }
        return best;
    }

    /** Checks whether a liquid producer already has an adjacent conduit, bridge, router, or consumer taking its liquid. */
    public static boolean hasOutgoingLiquidConnection(Building b) {
        if (b == null || b.block == null || Vars.world == null) return false;
        int size = b.block.size;
        int offset = -((size - 1) / 2);
        int minX = b.tileX() + offset;
        int minY = b.tileY() + offset;
        int maxX = minX + size - 1;
        int maxY = minY + size - 1;
        for (int x = minX - 1; x <= maxX + 1; x++) {
            for (int y = minY - 1; y <= maxY + 1; y++) {
                boolean onCorner = (x < minX || x > maxX) && (y < minY || y > maxY);
                boolean inside = x >= minX && x <= maxX && y >= minY && y <= maxY;
                if (onCorner || inside) continue;
                Tile t = Vars.world.tile(x, y);
                if (t == null || t.build == null || t.build == b || t.build.team != b.team) continue;
                Block adj = t.build.block;
                if (adj instanceof Conduit || adj instanceof LiquidBridge
                    || adj instanceof DirectionLiquidBridge
                    || adj instanceof mindustry.world.blocks.liquid.LiquidRouter) {
                    return true;
                }
                if (adj.hasLiquids && !adj.outputsLiquid) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Recognizes whether a building produces the given liquid even when its buffer is empty (P1.17). */
    public static boolean outputsLiquid(Building b, Liquid liquid) {
        if (b == null || b.block == null || liquid == null) return false;
        if (b.liquids != null && b.liquids.get(liquid) > 0.1f) return true;
        if (b.block == Blocks.ventCondenser) return liquid == Liquids.water;
        if (b.block == Blocks.reinforcedPump) {
            return b.tile != null && b.tile.floor() != null && b.tile.floor().liquidDrop == liquid;
        }
        if (b.block instanceof GenericCrafter gc) {
            if (gc.outputLiquid != null && gc.outputLiquid.liquid == liquid) return true;
            if (gc.outputLiquids != null) {
                for (LiquidStack stack : gc.outputLiquids) {
                    if (stack != null && stack.liquid == liquid) return true;
                }
            }
        }
        return false;
    }

    private static List<PlanStep> tryPlacePumpAndRoute(
        int targetX, int targetY, int targetSize, Liquid liquid, Team team, Set<Long> occupied, String label
    ) {
        if (!Blocks.reinforcedPump.unlockedNow() || !Blocks.reinforcedPump.environmentBuildable()) {
            return List.of();
        }

        int[] pumpSite = findLiquidFloorSite(targetX, targetY, Blocks.reinforcedPump, liquid, team, occupied, 32);
        if (pumpSite == null) return List.of();

        Set<Long> tempOccupied = new HashSet<>(occupied);
        List<PlanStep> steps = new ArrayList<>();
        markFootprint(pumpSite[0], pumpSite[1], Blocks.reinforcedPump.size, tempOccupied);
        steps.add(new PlanStep(
            pumpSite[0], pumpSite[1], Blocks.reinforcedPump.name, 0,
            "Насос (" + liquid.localizedName + "): " + Blocks.reinforcedPump.localizedName
                + " · (" + pumpSite[0] + ", " + pumpSite[1] + ")"
        ));

        List<PlanStep> route = routeFromRectToRect(
            pumpSite[0], pumpSite[1], Blocks.reinforcedPump.size,
            targetX, targetY, targetSize,
            team, tempOccupied, label, liquid
        );
        if (route.isEmpty()) return List.of();

        if (Blocks.reinforcedPump.hasPower && Blocks.reinforcedPump.consPower != null) {
            steps.addAll(PowerRouter.routePowerToRect(
                pumpSite[0], pumpSite[1], Blocks.reinforcedPump.size, team, tempOccupied, steps));
        }
        Building hydroSrc = findExistingLiquidSource(pumpSite[0], pumpSite[1], Liquids.hydrogen, team);
        if (hydroSrc != null) {
            List<PlanStep> hydroRoute = routeFromRectToRect(
                hydroSrc.tileX(), hydroSrc.tileY(), hydroSrc.block.size,
                pumpSite[0], pumpSite[1], Blocks.reinforcedPump.size,
                team, tempOccupied, "Водород для насоса", Liquids.hydrogen
            );
            if (hydroRoute.isEmpty()) {
                return List.of();
            }
            steps.addAll(hydroRoute);
        }
        occupied.addAll(tempOccupied);
        steps.addAll(route);
        return steps;
    }

    /** Ensures VentCondenser (consumes power) is not built on a steam vent when the team is in power deficit. */
    public static boolean canAffordVentCondenserPower(Team team) {
        if (team == null) return true;
        // VentCondenser costs 30 power/s (0.5/tick) and occupies a vent that could host a TurbineCondenser (+180/s)
        return !PowerAuditor.needsMorePower(team, 0.5f);
    }

    /** Pure helper for tests: evaluates whether placing VentCondenser on a steam vent is safe for power balance. */
    public static boolean canSwapTurbineForVentCondenser(float netPowerSurplus, float ventCondenserPowerUse, float turbinePowerOutput) {
        return (netPowerSurplus - turbinePowerOutput - ventCondenserPowerUse) >= 0f;
    }

    private static List<PlanStep> tryPlaceVentCondenserAndRoute(
        int targetX, int targetY, int targetSize, Team team, Set<Long> occupied, String label
    ) {
        if (!Blocks.ventCondenser.unlockedNow() || !Blocks.ventCondenser.environmentBuildable()) {
            return List.of();
        }
        if (!canAffordVentCondenserPower(team)) {
            return List.of();
        }

        int w = Vars.world.width();
        int h = Vars.world.height();
        int bestX = -1, bestY = -1;
        double bestScore = -1e9;

        for (int x = 1; x < w - 1; x++) {
            for (int y = 1; y < h - 1; y++) {
                double d = Math.hypot(x - targetX, y - targetY);
                if (d >= 36.0) continue;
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
                if (steamSum <= 0.1f) continue;
                if (!SafeBuild.canPlace(Blocks.ventCondenser, team, x, y, 0, occupied)) continue;
                if (overlapsFootprint(x, y, Blocks.ventCondenser.size, occupied)) continue;
                double score = steamSum * 100.0 - d;
                if (score > bestScore) {
                    bestScore = score;
                    bestX = x;
                    bestY = y;
                }
            }
        }

        if (bestX < 0) return List.of();

        Set<Long> tempOccupied = new HashSet<>(occupied);
        List<PlanStep> steps = new ArrayList<>();
        markFootprint(bestX, bestY, Blocks.ventCondenser.size, tempOccupied);
        steps.add(new PlanStep(
            bestX, bestY, Blocks.ventCondenser.name, 0,
            "Вода из пара: " + Blocks.ventCondenser.localizedName + " · (" + bestX + ", " + bestY + ")"
        ));

        if (Blocks.ventCondenser.hasPower && Blocks.ventCondenser.consPower != null) {
            List<PlanStep> pSteps = PowerRouter.routePowerToRect(
                bestX, bestY, Blocks.ventCondenser.size, team, tempOccupied, steps);
            if (pSteps.isEmpty() && !PowerRouter.isNearExistingPower(bestX, bestY, Blocks.ventCondenser.size, team, steps)) {
                return List.of();
            }
            steps.addAll(pSteps);
        }

        List<PlanStep> route = routeFromRectToRect(
            bestX, bestY, Blocks.ventCondenser.size,
            targetX, targetY, targetSize,
            team, tempOccupied, label, Liquids.water
        );
        if (route.isEmpty()) return List.of();

        occupied.addAll(tempOccupied);
        steps.addAll(route);
        return steps;
    }

    private static List<PlanStep> routeFromRectToRect(
        int srcX, int srcY, int srcSize,
        int dstX, int dstY, int dstSize,
        Team team, Set<Long> occupied, String label, Liquid liquid
    ) {
        return GridPathfinder.routeRectToRect(
            srcX, srcY, srcSize,
            dstX, dstY, dstSize,
            Blocks.reinforcedConduit, Blocks.reinforcedBridgeConduit,
            team, occupied, label, liquid, null
        );
    }

    private static int[] findLiquidFloorSite(
        int cx, int cy, Block pump, Liquid liquid, Team team, Set<Long> occupied, int maxRadius
    ) {
        for (int r = 2; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    int tx = cx + dx;
                    int ty = cy + dy;
                    if (!FogHelper.isDiscovered(team, tx, ty)) continue;
                    Tile t = Vars.world.tile(tx, ty);
                    if (t == null || t.floor() == null || t.floor().liquidDrop != liquid) continue;
                    if (!SafeBuild.canPlace(pump, team, tx, ty, 0, occupied)) continue;
                    if (overlapsFootprint(tx, ty, pump.size, occupied)) continue;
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
