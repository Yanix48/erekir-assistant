package erekirassistant.logistics;

import erekirassistant.mining.DrillGeometry;
import erekirassistant.planning.ErekirRules;
import erekirassistant.planning.PlanStep;
import erekirassistant.safety.SafeBuild;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.LiquidStack;
import mindustry.world.Block;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Universal perimeter port allocator and multi-input connector for Erekir multi-port factories
 * (SiliconArcFurnace, CarbideCrucible, PhaseSynthesizer, SurgeCrucible, UnitFactory, UnitAssembler).
 * Ensures every mandatory item, liquid, and output port is allocated independently with exact
 * coordinates/directions and verifies that no mandatory input is left unconnected.
 */
public final class MultiPortFactoryPlanner {
    private MultiPortFactoryPlanner() {}

    public enum PortKind {
        ITEM_IN,
        LIQUID_IN,
        HEAT_IN,
        ITEM_OUT
    }

    public record PortSlot(int x, int y, int dir, PortKind kind) {
        /** Direction pointing from this perimeter tile INTO the factory footprint. */
        public int inwardDir() {
            return (dir + 2) & 3;
        }
    }

    public record PortAllocationResult(
        List<PortSlot> ports,
        List<String> missingInputs,
        List<String> errors
    ) {
        public boolean complete() {
            return missingInputs.isEmpty() && errors.isEmpty();
        }
    }

    public record ConnectionResult(
        boolean connected,
        List<PlanStep> steps,
        List<PortSlot> allocatedPorts,
        List<String> missingInputs,
        List<String> errors
    ) {}

    /**
     * Pure-Java port allocation around a square building footprint at {@code (fx, fy)} of {@code size}.
     * Spreads ports across distinct sides so item, liquid, heat, and output lines do not collide.
     */
    public static List<PortSlot> allocatePorts(
        int fx,
        int fy,
        int size,
        int itemInputs,
        int liquidInputs,
        boolean hasHeatInput,
        boolean hasItemOutput,
        Set<Long> occupied
    ) {
        List<String> itemNames = new ArrayList<>();
        for (int i = 0; i < itemInputs; i++) itemNames.add("Предмет #" + (i + 1));
        List<String> liquidNames = new ArrayList<>();
        for (int i = 0; i < liquidInputs; i++) liquidNames.add("Жидкость #" + (i + 1));
        return allocatePortsStrict(
            fx, fy, size, itemNames, liquidNames, hasHeatInput, hasItemOutput, occupied
        ).ports();
    }

    /**
     * Strict port allocation that checks availability of every required input/output slot
     * and reports exact missing input names when perimeter ports are exhausted or blocked.
     */
    public static PortAllocationResult allocatePortsStrict(
        int fx,
        int fy,
        int size,
        List<String> itemInputNames,
        List<String> liquidInputNames,
        boolean hasHeatInput,
        boolean hasItemOutput,
        Set<Long> occupied
    ) {
        List<int[]> candidates = perimeterCandidates(fx, fy, size);
        int off = DrillGeometry.offset(size);
        int x0 = fx + off;
        int y0 = fy + off;
        int x1 = x0 + size - 1;
        int y1 = y0 + size - 1;
        int midX = (x0 + x1) / 2;
        int midY = (y0 + y1) / 2;

        List<PortSlot> result = new ArrayList<>();
        List<String> missingInputs = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<Long> used = new HashSet<>();

        // 1. Reserve output port independently first (separate from inputs)
        if (hasItemOutput) {
            int[] slot = pickFree(candidates, occupied, used, new int[]{x1 + 1, midY, 0}, new int[]{midX, y1 + 1, 1});
            if (slot != null) {
                used.add(pack(slot[0], slot[1]));
                result.add(new PortSlot(slot[0], slot[1], slot[2], PortKind.ITEM_OUT));
            } else {
                missingInputs.add("Выход продукции");
                errors.add("Нет свободного порта для выхода продукции завода.");
            }
        }

        // 2. Reserve each mandatory item input independently
        if (itemInputNames != null) {
            for (String itemName : itemInputNames) {
                int[] slot = pickFree(candidates, occupied, used);
                if (slot != null) {
                    used.add(pack(slot[0], slot[1]));
                    result.add(new PortSlot(slot[0], slot[1], slot[2], PortKind.ITEM_IN));
                } else {
                    String label = (itemName == null || itemName.isEmpty()) ? "Предмет" : itemName;
                    missingInputs.add(label);
                    errors.add("Недостаточно свободных портов для входа: " + label + ".");
                }
            }
        }

        // 3. Reserve each mandatory liquid input independently
        if (liquidInputNames != null) {
            for (String liquidName : liquidInputNames) {
                int[] slot = pickFree(candidates, occupied, used);
                if (slot != null) {
                    used.add(pack(slot[0], slot[1]));
                    result.add(new PortSlot(slot[0], slot[1], slot[2], PortKind.LIQUID_IN));
                } else {
                    String label = (liquidName == null || liquidName.isEmpty()) ? "Жидкость" : liquidName;
                    missingInputs.add(label);
                    errors.add("Недостаточно свободных портов для жидкости: " + label + ".");
                }
            }
        }

        // 4. Reserve heat input independently if required
        if (hasHeatInput) {
            int[] slot = pickFree(candidates, occupied, used);
            if (slot != null) {
                used.add(pack(slot[0], slot[1]));
                result.add(new PortSlot(slot[0], slot[1], slot[2], PortKind.HEAT_IN));
            } else {
                missingInputs.add("Тепло");
                errors.add("Недостаточно свободных портов для подвода тепла.");
            }
        }

        return new PortAllocationResult(result, missingInputs, errors);
    }

    /** Functional router hook for pure-Java transactional multi-port tests. */
    @FunctionalInterface
    public interface PortRouteProvider {
        List<PlanStep> route(PortSlot slot, String label, Set<Long> scopedOccupied, List<PlanStep> accumulatedSteps);
    }

    /** Functional heat router hook for pure-Java transactional multi-port tests. */
    @FunctionalInterface
    public interface HeatRouteProvider {
        List<PlanStep> routeHeat(PortSlot heatSlot, Set<Long> scopedOccupied, List<PlanStep> accumulatedSteps);
    }

    /** Verifies that all allocated ports occupy distinct perimeter coordinates without overlap. */
    public static boolean hasPortConflicts(List<PortSlot> ports) {
        if (ports == null || ports.isEmpty()) return false;
        Set<Long> seen = new HashSet<>();
        for (PortSlot p : ports) {
            if (p == null) return true;
            if (!seen.add(pack(p.x(), p.y()))) return true;
        }
        return false;
    }

    /**
     * Pure-Java transactional multi-port connection orchestrator used by both live Mindustry
     * planning and deterministic unit tests. Rolls back {@code occupied} on any missing input,
     * heat, or output failure.
     */
    public static ConnectionResult connectBuildingWithRoutes(
        int fx,
        int fy,
        int size,
        String buildingLabel,
        List<String> itemInputNames,
        List<String> liquidInputNames,
        boolean hasHeatInput,
        boolean hasItemOutput,
        Set<Long> occupied,
        PortRouteProvider itemRouter,
        PortRouteProvider liquidRouter,
        HeatRouteProvider heatRouter,
        PortRouteProvider outputRouter
    ) {
        return connectBuildingWithRoutes(
            fx, fy, size, buildingLabel, itemInputNames, liquidInputNames,
            hasHeatInput, hasItemOutput, occupied,
            itemRouter, liquidRouter, heatRouter, outputRouter, Set.of()
        );
    }

    public static ConnectionResult connectBuildingWithRoutes(
        int fx,
        int fy,
        int size,
        String buildingLabel,
        List<String> itemInputNames,
        List<String> liquidInputNames,
        boolean hasHeatInput,
        boolean hasItemOutput,
        Set<Long> occupied,
        PortRouteProvider itemRouter,
        PortRouteProvider liquidRouter,
        HeatRouteProvider heatRouter,
        PortRouteProvider outputRouter,
        Set<String> alreadyConnectedLabels
    ) {
        Set<String> already = alreadyConnectedLabels != null ? alreadyConnectedLabels : Set.of();
        List<String> items = new ArrayList<>();
        if (itemInputNames != null) {
            for (String s : itemInputNames) {
                if (s != null && !already.contains(s)) items.add(s);
            }
        }
        List<String> liquids = new ArrayList<>();
        if (liquidInputNames != null) {
            for (String s : liquidInputNames) {
                if (s != null && !already.contains(s)) liquids.add(s);
            }
        }
        boolean needHeat = hasHeatInput && !already.contains("Тепло");
        boolean needOutput = hasItemOutput && !already.contains("Выход продукции");
        if (items.isEmpty() && liquids.isEmpty() && !needHeat && !needOutput) {
            return new ConnectionResult(true, List.of(), List.of(), List.of(), List.of());
        }

        PortAllocationResult alloc = allocatePortsStrict(
            fx, fy, size, items, liquids, needHeat, needOutput, occupied
        );
        List<PortSlot> ports = alloc.ports();
        List<String> missing = new ArrayList<>(alloc.missingInputs());
        List<String> errors = new ArrayList<>(alloc.errors());

        if (hasPortConflicts(ports)) {
            errors.add("Обнаружен конфликт координат между портами «" + buildingLabel + "».");
        }
        if (!alloc.complete() || !errors.isEmpty()) {
            return new ConnectionResult(false, List.of(), ports, missing, errors);
        }

        List<PortSlot> itemPorts = new ArrayList<>();
        List<PortSlot> liquidPorts = new ArrayList<>();
        PortSlot heatPort = null;
        PortSlot outputPort = null;
        for (PortSlot p : ports) {
            if (p.kind() == PortKind.ITEM_IN) itemPorts.add(p);
            else if (p.kind() == PortKind.LIQUID_IN) liquidPorts.add(p);
            else if (p.kind() == PortKind.HEAT_IN) heatPort = p;
            else if (p.kind() == PortKind.ITEM_OUT) outputPort = p;
        }

        List<Long> allPerimeterKeys = new ArrayList<>();
        for (int[] c : perimeterCandidates(fx, fy, size)) {
            allPerimeterKeys.add(pack(c[0], c[1]));
        }

        List<PlanStep> steps = new ArrayList<>();
        Set<Long> workingOccupied = occupied != null ? new HashSet<>(occupied) : new HashSet<>();

        // Reserve allocated ports up front inside workingOccupied so routes for other ports cannot collide
        Set<Long> reservedPortKeys = new HashSet<>();
        for (PortSlot p : ports) {
            reservedPortKeys.add(pack(p.x(), p.y()));
        }

        // 1. Route heat input independently via HeatRouter if required
        if (needHeat) {
            if (heatPort == null || !isPortAvailable(heatPort, workingOccupied)) {
                missing.add("Тепло");
                errors.add("Тепловой порт для «" + buildingLabel + "» недоступен.");
            } else {
                Set<Long> scoped = scopeOccupiedToPort(workingOccupied, reservedPortKeys, heatPort);
                List<PlanStep> heatSteps = heatRouter != null ? heatRouter.routeHeat(heatPort, scoped, steps) : List.of();
                if (heatSteps == null || heatSteps.isEmpty()) {
                    missing.add("Тепло");
                    errors.add("Не удалось подвести тепло к «" + buildingLabel + "».");
                } else {
                    reserveRouteTiles(workingOccupied, heatSteps, heatPort);
                    steps.addAll(heatSteps);
                }
            }
        }

        // 2. Route each mandatory item independently through its dedicated PortSlot
        for (int i = 0; i < items.size(); i++) {
            String itemName = items.get(i);
            PortSlot port = i < itemPorts.size() ? itemPorts.get(i) : null;
            if (port == null || !isPortAvailable(port, workingOccupied)) {
                missing.add(itemName);
                errors.add("Порт для предмета «" + itemName + "» недоступен.");
                continue;
            }
            Set<Long> scoped = scopeOccupiedToPort(workingOccupied, allPerimeterKeys, port);
            scoped.addAll(reservedPortKeys);
            scoped.remove(pack(port.x(), port.y()));
            List<PlanStep> route = itemRouter != null ? itemRouter.route(port, itemName, scoped, steps) : List.of();
            if (route == null || route.isEmpty() || !reachesPort(route, port)) {
                missing.add(itemName);
                errors.add("Не удалось проложить маршрут к порту (" + port.x() + ", " + port.y()
                    + ") для «" + itemName + "».");
                continue;
            }
            if (!hasValidPortDirection(route, port)) {
                missing.add(itemName);
                errors.add("Неверное направление подключения к порту (" + port.x() + ", " + port.y()
                    + ") для «" + itemName + "».");
                continue;
            }
            reserveRouteTiles(workingOccupied, route, port);
            steps.addAll(route);
        }

        // 3. Route each mandatory liquid independently through its dedicated PortSlot
        for (int i = 0; i < liquids.size(); i++) {
            String liquidName = liquids.get(i);
            PortSlot port = i < liquidPorts.size() ? liquidPorts.get(i) : null;
            if (port == null || !isPortAvailable(port, workingOccupied)) {
                missing.add(liquidName);
                errors.add("Порт для жидкости «" + liquidName + "» недоступен.");
                continue;
            }
            Set<Long> scoped = scopeOccupiedToPort(workingOccupied, allPerimeterKeys, port);
            scoped.addAll(reservedPortKeys);
            scoped.remove(pack(port.x(), port.y()));
            List<PlanStep> pipe = liquidRouter != null ? liquidRouter.route(port, liquidName, scoped, steps) : List.of();
            if (pipe == null || pipe.isEmpty() || !reachesPort(pipe, port)) {
                missing.add(liquidName);
                errors.add("Не удалось проложить трубу к порту (" + port.x() + ", " + port.y()
                    + ") для «" + liquidName + "».");
                continue;
            }
            if (!hasValidPortDirection(pipe, port)) {
                missing.add(liquidName);
                errors.add("Неверное направление трубы на порту (" + port.x() + ", " + port.y()
                    + ") для «" + liquidName + "».");
                continue;
            }
            reserveRouteTiles(workingOccupied, pipe, port);
            steps.addAll(pipe);
        }

        // 4. Route product output independently through its dedicated ITEM_OUT PortSlot
        if (needOutput) {
            if (outputPort == null || !isPortAvailable(outputPort, workingOccupied)) {
                missing.add("Выход продукции");
                errors.add("Выходной порт для «" + buildingLabel + "» недоступен.");
            } else if (outputRouter != null) {
                Set<Long> scoped = scopeOccupiedToPort(workingOccupied, allPerimeterKeys, outputPort);
                scoped.addAll(reservedPortKeys);
                scoped.remove(pack(outputPort.x(), outputPort.y()));
                List<PlanStep> outRoute = outputRouter.route(outputPort, "Выход", scoped, steps);
                if (outRoute == null || outRoute.isEmpty()) {
                    missing.add("Выход продукции");
                    errors.add("Не удалось проложить выходной маршрут от порта ("
                        + outputPort.x() + ", " + outputPort.y() + ") «" + buildingLabel + "».");
                } else if (!hasValidPortDirection(outRoute, outputPort)) {
                    missing.add("Выход продукции");
                    errors.add("Неверное направление выходного маршрута от порта ("
                        + outputPort.x() + ", " + outputPort.y() + ") «" + buildingLabel + "».");
                } else {
                    reserveRouteTiles(workingOccupied, outRoute, outputPort);
                    steps.addAll(outRoute);
                }
            }
        }

        boolean ok = missing.isEmpty() && errors.isEmpty();
        if (ok && occupied != null) {
            occupied.addAll(workingOccupied);
        }
        return new ConnectionResult(ok, ok ? steps : List.of(), ports, missing, errors);
    }

    /**
     * Connects all mandatory item, liquid, heat inputs and output of an existing Erekir multi-port
     * building independently, using the exact coordinates and direction of each allocated {@link PortSlot}.
     * Rolls back all intermediate state if any mandatory input, heat, or output route fails.
     */
    public static ConnectionResult connectBuilding(
        Building target,
        Team team,
        Set<Long> occupied,
        DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner
    ) {
        return connectBuilding(target, team, occupied, ductPlanner, liquidPlanner, null, null, List.of());
    }

    public static ConnectionResult connectBuilding(
        Building target,
        Team team,
        Set<Long> occupied,
        DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner,
        CoreBuild outputTarget,
        Item outputItem,
        List<PlanStep> existingPlannedSteps
    ) {
        if (target == null || target.block == null || team == null) {
            return new ConnectionResult(false, List.of(), List.of(), List.of("Целевой блок"),
                List.of("Целевой завод или команда не заданы."));
        }
        Block b = target.block;
        List<ItemStack> items = ErekirRules.mandatoryItems(b);
        List<LiquidStack> liquids = ErekirRules.mandatoryLiquids(b);
        float reqHeat = HeatRouter.requiredHeat(b);
        boolean hasHeat = reqHeat > 0.01f;
        boolean hasOutput = b.outputsItems();

        if (items.isEmpty() && liquids.isEmpty() && !hasHeat && (!hasOutput || outputTarget == null || outputItem == null)) {
            return new ConnectionResult(true, List.of(), List.of(), List.of(), List.of());
        }

        List<String> itemNames = new ArrayList<>(items.size());
        java.util.Map<String, Item> itemByName = new java.util.HashMap<>();
        for (ItemStack is : items) {
            itemNames.add(is.item.localizedName);
            itemByName.put(is.item.localizedName, is.item);
        }
        List<String> liquidNames = new ArrayList<>(liquids.size());
        java.util.Map<String, mindustry.type.Liquid> liquidByName = new java.util.HashMap<>();
        for (LiquidStack ls : liquids) {
            liquidNames.add(ls.liquid.localizedName);
            liquidByName.put(ls.liquid.localizedName, ls.liquid);
        }

        DuctThroughputPlanner.Snapshot ductSnap = ductPlanner != null ? ductPlanner.snapshot() : null;
        LiquidThroughputPlanner.Snapshot liqSnap = liquidPlanner != null ? liquidPlanner.snapshot() : null;
        List<PlanStep> baseSteps = existingPlannedSteps != null ? existingPlannedSteps : List.of();

        PortRouteProvider itemRouter = (port, label, scoped, acc) -> {
            if (ductPlanner == null) return List.of();
            Item item = itemByName.get(label);
            if (item == null) return List.of();
            List<PlanStep> combined = new ArrayList<>(baseSteps);
            combined.addAll(acc);
            List<PlanStep> route = new ArrayList<>(ductPlanner.tapExistingItemLine(
                item, port.x(), port.y(), 1, team, scoped, combined,
                item.localizedName + " -> порт (" + port.x() + "," + port.y() + ") " + b.localizedName
            ));
            appendPortEntryIfAdjacent(route, port, Blocks.duct.name,
                item.localizedName + " -> вход (" + port.x() + "," + port.y() + ") " + b.localizedName);
            return route;
        };

        PortRouteProvider liquidRouter = (port, label, scoped, acc) -> {
            if (liquidPlanner == null) return List.of();
            mindustry.type.Liquid liq = liquidByName.get(label);
            if (liq == null) return List.of();
            List<PlanStep> combined = new ArrayList<>(baseSteps);
            combined.addAll(acc);
            List<PlanStep> pipe = new ArrayList<>(liquidPlanner.routeLiquidToRect(
                port.x(), port.y(), 1, liq, team, scoped,
                liq.localizedName + " -> порт (" + port.x() + "," + port.y() + ") " + b.localizedName,
                true, combined
            ));
            appendPortEntryIfAdjacent(pipe, port, Blocks.reinforcedConduit.name,
                liq.localizedName + " -> вход (" + port.x() + "," + port.y() + ") " + b.localizedName);
            return pipe;
        };

        HeatRouteProvider heatRouter = (heatSlot, scoped, acc) -> {
            List<PlanStep> combined = new ArrayList<>(baseSteps);
            combined.addAll(acc);
            return HeatRouter.routeHeatToRect(
                target.tileX(), target.tileY(), b.size, reqHeat, team, scoped, combined
            );
        };

        PortRouteProvider outputRouter = (outputTarget != null && outputItem != null)
            ? (outSlot, label, scoped, acc) -> routeFactoryOutput(
                target.tileX(), target.tileY(), b.size, outSlot,
                outputTarget.tileX(), outputTarget.tileY(), outputTarget.block.size,
                outputItem, team, scoped, ductPlanner)
            : null;

        Set<String> alreadyConnected = detectConnectedLabels(
            target.tileX(), target.tileY(), b.size, itemNames, liquidNames, hasHeat, outputItem, baseSteps
        );
        ConnectionResult res = connectBuildingWithRoutes(
            target.tileX(), target.tileY(), b.size, b.localizedName,
            itemNames, liquidNames, hasHeat, hasOutput, occupied,
            itemRouter, liquidRouter, heatRouter, outputRouter, alreadyConnected
        );
        if (!res.connected()) {
            if (ductPlanner != null && ductSnap != null) ductPlanner.restore(ductSnap);
            if (liquidPlanner != null && liqSnap != null) liquidPlanner.restore(liqSnap);
        }
        return res;
    }

    /**
     * Backward-compatible wrapper returning steps only when all mandatory inputs succeed.
     */
    public static List<PlanStep> connectBuildingInputs(
        Building target,
        Team team,
        Set<Long> occupied,
        DuctThroughputPlanner ductPlanner,
        LiquidThroughputPlanner liquidPlanner
    ) {
        ConnectionResult res = connectBuilding(target, team, occupied, ductPlanner, liquidPlanner);
        return res.connected() ? res.steps() : List.of();
    }

    /**
     * Routes factory product output from a dedicated {@link PortKind#ITEM_OUT} slot to the target core/consumer.
     */
    public static List<PlanStep> routeFactoryOutput(
        int fx,
        int fy,
        int fSize,
        PortSlot outputPort,
        int targetX,
        int targetY,
        int targetSize,
        Item outputItem,
        Team team,
        Set<Long> occupied,
        DuctThroughputPlanner ductPlanner
    ) {
        if (team == null || outputItem == null) return List.of();
        List<PlanStep> route = List.of();
        if (outputPort != null && isPortAvailable(outputPort, occupied)) {
            route = GridPathfinder.routeToRect(
                outputPort.x(), outputPort.y(), outputPort.dir(),
                targetX, targetY, targetSize,
                Blocks.duct, Blocks.ductBridge, team, occupied,
                "Вывод " + outputItem.localizedName
            );
        }
        if (route.isEmpty() && outputPort == null) {
            route = GridPathfinder.routeRectToRect(
                fx, fy, fSize, targetX, targetY, targetSize,
                Blocks.duct, Blocks.ductBridge, team, occupied,
                "Вывод " + outputItem.localizedName, outputItem
            );
        }
        if (!route.isEmpty()) {
            if (occupied != null) {
                if (outputPort != null) occupied.add(pack(outputPort.x(), outputPort.y()));
                for (PlanStep s : route) {
                    if (s != null) occupied.add(pack(s.x(), s.y()));
                }
            }
            if (ductPlanner != null) {
                ductPlanner.recordPlannedRoute(outputItem, route);
            }
        }
        return route;
    }

    public static boolean isMultiPortFactory(Block b) {
        return b == Blocks.siliconArcFurnace
            || b == Blocks.carbideCrucible
            || b == Blocks.phaseSynthesizer
            || b == Blocks.surgeCrucible
            || b == Blocks.oxidationChamber
            || b == Blocks.cyanogenSynthesizer
            || b == Blocks.atmosphericConcentrator
            || b == Blocks.electrolyzer
            || b == Blocks.neoplasiaReactor
            || b == Blocks.tankFabricator || b == Blocks.shipFabricator || b == Blocks.mechFabricator
            || b == Blocks.tankRefabricator || b == Blocks.shipRefabricator || b == Blocks.mechRefabricator
            || b == Blocks.primeRefabricator
            || b == Blocks.tankAssembler || b == Blocks.shipAssembler || b == Blocks.mechAssembler;
    }

    static boolean isPortAvailable(PortSlot port, Set<Long> occupied) {
        if (port == null) return false;
        long key = pack(port.x(), port.y());
        if (occupied != null && occupied.contains(key)) return false;
        if (Vars.world != null) {
            return SafeBuild.tileFree(port.x(), port.y());
        }
        return true;
    }

    public static void appendPortEntryIfAdjacent(List<PlanStep> route, PortSlot port, String blockName, String purpose) {
        if (route == null || route.isEmpty() || port == null || reachesPort(route, port)) return;
        PlanStep last = route.get(route.size() - 1);
        if (last != null && Math.abs(last.x() - port.x()) + Math.abs(last.y() - port.y()) == 1) {
            if (Vars.world != null && !SafeBuild.tileFree(port.x(), port.y())) return;
            route.add(new PlanStep(port.x(), port.y(), blockName, port.inwardDir(), purpose));
        }
    }

    public static boolean reachesPort(List<PlanStep> route, PortSlot port) {
        if (route == null || route.isEmpty() || port == null) return false;
        for (PlanStep s : route) {
            if (s != null && s.x() == port.x() && s.y() == port.y()) return true;
        }
        return false;
    }

    /**
     * Verifies that the route step placed on {@code port} is oriented consistently with {@link PortKind}:
     * input ports must point inward ({@code port.inwardDir()}), output ports must point outward ({@code port.dir()})
     * and never point back into the factory.
     */
    public static boolean hasValidPortDirection(List<PlanStep> route, PortSlot port) {
        if (route == null || route.isEmpty() || port == null) return false;
        for (PlanStep s : route) {
            if (s == null) continue;
            if (s.x() == port.x() && s.y() == port.y()) {
                int rot = s.rotation() & 3;
                if (port.kind() == PortKind.ITEM_OUT) {
                    return rot != port.inwardDir();
                }
                if (port.kind() == PortKind.ITEM_IN || port.kind() == PortKind.LIQUID_IN) {
                    return rot == port.inwardDir();
                }
                return true;
            }
        }
        return false;
    }

    private static Set<Long> scopeOccupiedToPort(
        Set<Long> baseOccupied, java.util.Collection<Long> allPerimeterKeys, PortSlot targetPort
    ) {
        Set<Long> scoped = baseOccupied != null ? new HashSet<>(baseOccupied) : new HashSet<>();
        long targetKey = pack(targetPort.x(), targetPort.y());
        for (long pk : allPerimeterKeys) {
            if (pk != targetKey) scoped.add(pk);
        }
        scoped.remove(targetKey);
        return scoped;
    }

    private static void reserveRouteTiles(Set<Long> occupied, List<PlanStep> route, PortSlot port) {
        occupied.add(pack(port.x(), port.y()));
        for (PlanStep s : route) {
            if (s != null) occupied.add(pack(s.x(), s.y()));
        }
    }

    private static List<int[]> perimeterCandidates(int fx, int fy, int size) {
        int off = DrillGeometry.offset(size);
        int x0 = fx + off;
        int y0 = fy + off;
        int x1 = x0 + size - 1;
        int y1 = y0 + size - 1;
        int midX = (x0 + x1) / 2;
        int midY = (y0 + y1) / 2;

        List<int[]> raw = new ArrayList<>();
        raw.add(new int[]{midX, y0 - 1, 3});
        raw.add(new int[]{x0 - 1, midY, 2});
        raw.add(new int[]{midX, y1 + 1, 1});
        raw.add(new int[]{x1 + 1, midY, 0});
        for (int tx = x0; tx <= x1; tx++) {
            raw.add(new int[]{tx, y0 - 1, 3});
            raw.add(new int[]{tx, y1 + 1, 1});
        }
        for (int ty = y0; ty <= y1; ty++) {
            raw.add(new int[]{x0 - 1, ty, 2});
            raw.add(new int[]{x1 + 1, ty, 0});
        }
        List<int[]> candidates = new ArrayList<>(raw.size());
        Set<Long> seen = new HashSet<>();
        for (int[] c : raw) {
            if (seen.add(pack(c[0], c[1]))) {
                candidates.add(c);
            }
        }
        return candidates;
    }

    private static int[] pickFree(List<int[]> candidates, Set<Long> occupied, Set<Long> used, int[]... preferred) {
        for (int[] pref : preferred) {
            long k = pack(pref[0], pref[1]);
            if (isTileCandidateFree(pref[0], pref[1], k, occupied, used)) {
                return pref;
            }
        }
        for (int[] c : candidates) {
            long k = pack(c[0], c[1]);
            if (isTileCandidateFree(c[0], c[1], k, occupied, used)) {
                return c;
            }
        }
        return null;
    }

    private static boolean isTileCandidateFree(int x, int y, long k, Set<Long> occupied, Set<Long> used) {
        if ((occupied != null && occupied.contains(k)) || used.contains(k)) return false;
        if (Vars.world != null && !SafeBuild.tileFree(x, y)) return false;
        return true;
    }


    static Set<String> detectConnectedLabels(
        int fx, int fy, int size,
        List<String> itemNames, List<String> liquidNames,
        boolean hasHeat, Item outputItem, List<PlanStep> existingSteps
    ) {
        Set<String> connected = new HashSet<>();
        if (existingSteps == null || existingSteps.isEmpty()) return connected;
        List<int[]> perim = perimeterCandidates(fx, fy, size);
        for (PlanStep s : existingSteps) {
            if (s == null) continue;
            int[] matchedPerim = null;
            for (int[] c : perim) {
                if (c[0] == s.x() && c[1] == s.y()) {
                    matchedPerim = c;
                    break;
                }
            }
            if (matchedPerim == null) continue;
            int inward = (matchedPerim[2] + 2) & 3;
            int rot = s.rotation() & 3;
            String purpose = s.purpose() != null ? s.purpose() : "";
            if (rot == inward) {
                for (String inName : itemNames) {
                    if (purpose.contains(inName)) connected.add(inName);
                }
                for (String liqName : liquidNames) {
                    if (purpose.contains(liqName)) connected.add(liqName);
                }
                if (hasHeat && (s.blockName().contains("heat") || purpose.contains("Тепло"))) {
                    connected.add("Тепло");
                }
            } else if (outputItem != null && rot == matchedPerim[2]
                && (purpose.contains("Вывод") || purpose.contains(outputItem.localizedName))) {
                connected.add("Выход продукции");
            }
        }
        return connected;
    }

    private static long pack(int x, int y) {
        return (((long) x) << 32) | (y & 0xffffffffL);
    }
}
