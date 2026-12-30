package erekirassistant.graph;

import erekirassistant.logistics.HeatRouter;
import mindustry.Vars;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.power.PowerGenerator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates Power Graph (reachability to a confirmed generator, BeamNode/BeamTower geometry,
 * per-network existing+planned power balance) and Heat Graph (finite source heat distribution
 * without double-counting, HeatRedirector/HeatRouter splitting, disconnected vs overloaded).
 */
public final class PowerHeatValidator {
    /** Validates that a NeoplasiaReactor has an open neoplasm drain route so it does not explode. */
    public static ValidationStatus validateNeoplasiaDrain(boolean hasNeoplasiaReactor, boolean hasOpenDrainRoute) {
        if (!hasNeoplasiaReactor) return ValidationStatus.VALID;
        return hasOpenDrainRoute ? ValidationStatus.VALID : ValidationStatus.INVALID;
    }
    private static final Map<String, Float> EREKIR_POWER_GEN = Map.of(
        "turbine-condenser", 180f,
        "chemical-combustion-chamber", 550f,
        "pyrolysis-generator", 1400f,
        "flux-reactor", 18000f,
        "neoplasia-reactor", 8400f
    );

    private static final Map<String, Float> EREKIR_POWER_USE = Map.ofEntries(
        Map.entry("silicon-arc-furnace", 300f),
        Map.entry("electrolyzer", 60f),
        Map.entry("atmospheric-concentrator", 120f),
        Map.entry("oxidation-chamber", 30f),
        Map.entry("carbide-crucible", 120f),
        Map.entry("surge-crucible", 90f),
        Map.entry("phase-synthesizer", 480f),
        Map.entry("cyanogen-synthesizer", 120f),
        Map.entry("electric-heater", 100f),
        Map.entry("plasma-bore", 9f),
        Map.entry("large-plasma-bore", 48f),
        Map.entry("cliff-crusher", 11f),
        Map.entry("large-cliff-crusher", 60f),
        Map.entry("impact-drill", 160f),
        Map.entry("eruption-drill", 360f),
        Map.entry("surge-conveyor", 1f),
        Map.entry("surge-router", 3f),
        Map.entry("vent-condenser", 30f),
        Map.entry("unit-cargo-loader", 8f),
        Map.entry("unit-repair-tower", 60f),
        Map.entry("shockwave-tower", 100f),
        Map.entry("radar", 36f),
        Map.entry("regen-projector", 60f),
        Map.entry("build-tower", 180f),
        Map.entry("afflict", 300f),
        Map.entry("lustre", 200f),
        Map.entry("malign", 2400f),
        Map.entry("tank-fabricator", 90f),
        Map.entry("ship-fabricator", 90f),
        Map.entry("mech-fabricator", 90f),
        Map.entry("tank-refabricator", 180f),
        Map.entry("ship-refabricator", 150f),
        Map.entry("mech-refabricator", 150f),
        Map.entry("prime-refabricator", 270f),
        Map.entry("tank-assembler", 150f),
        Map.entry("ship-assembler", 150f),
        Map.entry("mech-assembler", 180f),
        Map.entry("basic-assembler-module", 210f),
        Map.entry("payload-loader", 120f),
        Map.entry("payload-unloader", 120f),
        Map.entry("payload-mass-driver", 30f),
        Map.entry("large-payload-mass-driver", 180f)
    );

    private PowerHeatValidator() {}

    public record PowerNetworkBalance(
        int networkIndex,
        float existingProduced,
        float plannedProduced,
        float existingConsumed,
        float plannedConsumed,
        boolean connectedToGenerator,
        boolean sufficient,
        List<String> unconfirmedBlocks,
        ValidationStatus status
    ) {
        public float totalProduced() {
            return existingProduced + plannedProduced;
        }

        public float totalConsumed() {
            return existingConsumed + plannedConsumed;
        }

        public float netPower() {
            return totalProduced() - totalConsumed();
        }
    }

    public record PowerHeatReport(
        ValidationStatus status,
        List<InfraIssue> issues,
        float totalPowerProduced,
        float totalPowerConsumed,
        float existingPowerProduced,
        float plannedPowerProduced,
        float existingPowerConsumed,
        float plannedPowerConsumed,
        List<String> unknownPowerBlocks,
        List<String> uncheckedSections,
        List<PowerNetworkBalance> networks
    ) {
        public PowerHeatReport(List<InfraIssue> issues, float totalPowerProduced, float totalPowerConsumed) {
            this(
                deriveStatus(issues, List.of(), List.of()),
                issues, totalPowerProduced, totalPowerConsumed,
                totalPowerProduced, 0f, totalPowerConsumed, 0f,
                List.of(), List.of(), List.of()
            );
        }

        public PowerHeatReport(
            List<InfraIssue> issues,
            float totalPowerProduced,
            float totalPowerConsumed,
            float existingPowerProduced,
            float plannedPowerProduced,
            List<String> unknownPowerBlocks
        ) {
            this(
                deriveStatus(issues, unknownPowerBlocks, List.of()),
                issues, totalPowerProduced, totalPowerConsumed,
                existingPowerProduced, plannedPowerProduced, 0f, totalPowerConsumed,
                unknownPowerBlocks, List.of(), List.of()
            );
        }

        private static ValidationStatus deriveStatus(
            List<InfraIssue> issues, List<String> unknownBlocks, List<String> unchecked
        ) {
            if ((unchecked != null && !unchecked.isEmpty()) || (unknownBlocks != null && !unknownBlocks.isEmpty())) {
                return ValidationStatus.NOT_CHECKED;
            }
            if (issues != null) {
                for (InfraIssue i : issues) {
                    if (i != null && i.isError()) return ValidationStatus.INVALID;
                }
            }
            return ValidationStatus.VALID;
        }

        public boolean valid() {
            if (status != ValidationStatus.VALID) return false;
            for (InfraIssue i : issues) {
                if (i.isError()) return false;
            }
            return true;
        }

        public float netPower() {
            return totalPowerProduced - totalPowerConsumed;
        }
    }

    public static PowerHeatReport validateAll(InfrastructureGraph graph) {
        List<InfraIssue> issues = new ArrayList<>();
        List<String> unchecked = new ArrayList<>();
        if (graph == null) {
            unchecked.add("Граф энергии и тепла отсутствует (NOT_CHECKED).");
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, ConnectionType.POWER, -1, -1, -1,
                "Граф энергии и тепла не передан — проверка не выполнена (NOT_CHECKED)."
            ));
            return new PowerHeatReport(
                ValidationStatus.NOT_CHECKED, issues, 0f, 0f, 0f, 0f, 0f, 0f,
                List.of(), unchecked, List.of()
            );
        }
        if (graph.nodes().isEmpty()) {
            unchecked.add("Граф энергии и тепла пуст — нет узлов для проверки (NOT_CHECKED).");
            issues.add(new InfraIssue(
                InfraIssue.Severity.ERROR, ConnectionType.POWER, -1, -1, -1,
                "Граф энергии и тепла пуст — проверка не выполнена (NOT_CHECKED)."
            ));
            return new PowerHeatReport(
                ValidationStatus.NOT_CHECKED, issues, 0f, 0f, 0f, 0f, 0f, 0f,
                List.of(), unchecked, List.of()
            );
        }

        List<String> unknownBlocks = new ArrayList<>();
        List<PowerNetworkBalance> networks = new ArrayList<>();
        float[] balance = validatePower(graph, issues, unknownBlocks, unchecked, networks);
        validateHeat(graph, issues, unchecked);
        validateNeoplasiaNodes(graph, issues);

        boolean hasError = issues.stream().anyMatch(InfraIssue::isError);
        ValidationStatus status;
        if (hasError) {
            status = ValidationStatus.INVALID;
        } else if (!unknownBlocks.isEmpty() || !unchecked.isEmpty()) {
            status = ValidationStatus.NOT_CHECKED;
        } else {
            status = ValidationStatus.VALID;
        }

        return new PowerHeatReport(
            status,
            issues,
            balance[0],
            balance[1],
            balance[2],
            balance[3],
            balance[4],
            balance[5],
            Collections.unmodifiableList(unknownBlocks),
            Collections.unmodifiableList(unchecked),
            Collections.unmodifiableList(networks)
        );
    }

    /**
     * Resolves power production per second from live Mindustry block stats when available,
     * falling back to known Erekir specs in headless tests, or {@code Float.NaN} if unknown.
     */
    static float resolvePowerProduction(String blockName) {
        if (blockName == null || blockName.isEmpty()) return Float.NaN;
        if (Vars.content != null) {
            Block b = Vars.content.block(blockName);
            if (b != null) {
                if (b instanceof mindustry.world.blocks.power.ThermalGenerator tg) {
                    return Math.max(0f, tg.powerProduction * 60f * tg.size * tg.size);
                }
                if (b instanceof PowerGenerator pg) {
                    return Math.max(0f, pg.powerProduction * 60f);
                }
                return 0f;
            }
        }
        Float known = EREKIR_POWER_GEN.get(blockName);
        return known != null ? known : Float.NaN;
    }

    /**
     * Resolves power consumption per second from live Mindustry block stats when available,
     * falling back to known Erekir specs in headless tests, or {@code Float.NaN} if unknown.
     */
    static float resolvePowerConsumption(String blockName) {
        if (blockName == null || blockName.isEmpty()) return Float.NaN;
        if (Vars.content != null) {
            Block b = Vars.content.block(blockName);
            if (b != null) {
                if (b.consPower != null) {
                    return Math.max(0f, b.consPower.usage * 60f);
                }
                return 0f;
            }
        }
        Float known = EREKIR_POWER_USE.get(blockName);
        return known != null ? known : Float.NaN;
    }

    /**
     * Checks whether a BeamNode or BeamTower link between (x1, y1) and (x2, y2) is orthogonal,
     * within {@code range}, and free of solid/insulated obstacles.
     */
    public static boolean isBeamLinkClear(
        int x1, int y1, int size1, int x2, int y2, int size2, int range, Set<Long> obstacles
    ) {
        if (range <= 0) return false;
        int dx = Integer.compare(x2, x1);
        int dy = Integer.compare(y2, y1);
        if (dx != 0 && dy != 0) return false;
        if (dx == 0 && dy == 0) return false;
        int dist = Math.abs(x2 - x1) + Math.abs(y2 - y1);
        int edgeOffset1 = Math.max(0, (size1 - 1) / 2);
        int edgeOffset2 = Math.max(0, (size2 - 1) / 2);
        if (dist - edgeOffset1 - edgeOffset2 > range) return false;

        for (int step = edgeOffset1 + 1; step < dist - edgeOffset2; step++) {
            int tx = x1 + dx * step;
            int ty = y1 + dy * step;
            if (obstacles != null && obstacles.contains(InfraNode.pack(tx, ty))) return false;
            if (Vars.world != null) {
                Tile tile = Vars.world.tile(tx, ty);
                if (tile == null) return false;
                if (tile.build != null && tile.build.isInsulated()) return false;
            }
        }
        return true;
    }

    private static float[] validatePower(
        InfrastructureGraph graph,
        List<InfraIssue> issues,
        List<String> unknownBlocks,
        List<String> uncheckedSections,
        List<PowerNetworkBalance> networks
    ) {
        Map<String, List<String>> adj = new HashMap<>();
        for (InfraEdge e : graph.edges()) {
            if (e.type() != ConnectionType.POWER) continue;
            adj.computeIfAbsent(e.sourceId(), k -> new ArrayList<>()).add(e.targetId());
            adj.computeIfAbsent(e.targetId(), k -> new ArrayList<>()).add(e.sourceId());
        }

        // Partition all power-relevant nodes into connected components
        Set<String> visited = new HashSet<>();
        List<List<InfraNode>> components = new ArrayList<>();
        for (InfraNode n : graph.nodes()) {
            if (!n.isPowerInfra()) continue;
            if (!visited.add(n.id)) continue;
            List<InfraNode> comp = new ArrayList<>();
            ArrayDeque<String> q = new ArrayDeque<>();
            q.add(n.id);
            while (!q.isEmpty()) {
                String curId = q.poll();
                InfraNode curNode = graph.node(curId);
                if (curNode != null) comp.add(curNode);
                for (String nxt : adj.getOrDefault(curId, List.of())) {
                    if (visited.add(nxt)) q.add(nxt);
                }
            }
            components.add(comp);
        }

        float totalExistingProd = 0f;
        float totalPlannedProd = 0f;
        float totalExistingCons = 0f;
        float totalPlannedCons = 0f;

        int netIdx = 0;
        for (List<InfraNode> comp : components) {
            float compExProd = 0f;
            float compPlProd = 0f;
            float compExCons = 0f;
            float compPlCons = 0f;
            int confirmedGens = 0;
            List<String> compUnconfirmed = new ArrayList<>();
            List<InfraNode> compConsumers = new ArrayList<>();

            for (InfraNode n : comp) {
                if (n.role == InfraNode.Role.POWER_GENERATOR
                    || (n.producesPower && n.role != InfraNode.Role.POWER_NODE && !"beam-node".equals(n.blockName)
                        && !"beam-tower".equals(n.blockName) && !"payload-unloader".equals(n.blockName)
                        && !"payload-loader".equals(n.blockName))) {
                    float gen = resolvePowerProduction(n.blockName);
                    if (Float.isNaN(gen)) {
                        unknownBlocks.add(n.blockName);
                        compUnconfirmed.add(n.blockName);
                        uncheckedSections.add("Неподтверждённый генератор: " + n.blockName);
                        issues.add(new InfraIssue(
                            InfraIssue.Severity.WARNING, ConnectionType.POWER, n.stepIndex, n.x, n.y,
                            "Неизвестная мощность генератора «" + n.blockName + "» — выработка не подтверждена (NOT_CHECKED)."
                        ));
                    } else if (gen > 0f) {
                        boolean sourceOk = isGeneratorSourceConfirmed(graph, n, issues);
                        if (sourceOk) {
                            confirmedGens++;
                            if (n.state == NodeState.EXISTING) compExProd += gen;
                            else if (n.state == NodeState.PLANNED) compPlProd += gen;
                        } else {
                            compUnconfirmed.add(n.blockName);
                            uncheckedSections.add("Неподтверждённое топливо/источник генератора: " + n.blockName);
                        }
                    }
                }
                if (n.requiresPower) {
                    compConsumers.add(n);
                    float use = resolvePowerConsumption(n.blockName);
                    if (Float.isNaN(use)) {
                        unknownBlocks.add(n.blockName);
                        compUnconfirmed.add(n.blockName);
                        uncheckedSections.add("Неподтверждённое потребление: " + n.blockName);
                        issues.add(new InfraIssue(
                            InfraIssue.Severity.WARNING, ConnectionType.POWER, n.stepIndex, n.x, n.y,
                            "Неизвестное энергопотребление блока «" + n.blockName + "» — баланс не подтверждён (NOT_CHECKED)."
                        ));
                    } else {
                        if (n.state == NodeState.EXISTING) compExCons += use;
                        else if (n.state == NodeState.PLANNED) compPlCons += use;
                    }
                }
            }

            boolean hasConsumers = !compConsumers.isEmpty();
            boolean connected = confirmedGens > 0;
            if (hasConsumers && !connected) {
                for (InfraNode c : compConsumers) {
                    String prefix = c.state == NodeState.PLANNED ? "Шаг " + (c.stepIndex + 1) + ": " : "Существующий ";
                    issues.add(new InfraIssue(
                        InfraIssue.Severity.ERROR, ConnectionType.POWER, c.stepIndex, c.x, c.y,
                        prefix + "потребитель «" + c.blockName + "» изолирован от подтверждённого источника питания ("
                            + c.x + ", " + c.y + ")"
                    ));
                }
            }

            float compProd = compExProd + compPlProd;
            float compCons = compExCons + compPlCons;
            boolean sufficient = compUnconfirmed.isEmpty() && (compCons <= compProd + 1f || compCons <= 0f);

            if (hasConsumers && connected && compUnconfirmed.isEmpty() && compCons > compProd + 1f) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.POWER, -1, 0, 0,
                    "Сеть #" + (netIdx + 1) + ": недостаточная мощность (выработка "
                        + Math.round(compProd) + "/с < потребление " + Math.round(compCons) + "/с)"
                ));
            }

            ValidationStatus netStatus;
            if ((hasConsumers && !connected) || (hasConsumers && compUnconfirmed.isEmpty() && !sufficient)) {
                netStatus = ValidationStatus.INVALID;
            } else if (!compUnconfirmed.isEmpty()) {
                netStatus = ValidationStatus.NOT_CHECKED;
            } else {
                netStatus = ValidationStatus.VALID;
            }

            networks.add(new PowerNetworkBalance(
                netIdx++, compExProd, compPlProd, compExCons, compPlCons,
                connected, sufficient, Collections.unmodifiableList(compUnconfirmed), netStatus
            ));

            totalExistingProd += compExProd;
            totalPlannedProd += compPlProd;
            totalExistingCons += compExCons;
            totalPlannedCons += compPlCons;
        }

        float totalProd = totalExistingProd + totalPlannedProd;
        float totalCons = totalExistingCons + totalPlannedCons;
        return new float[]{totalProd, totalCons, totalExistingProd, totalPlannedProd, totalExistingCons, totalPlannedCons};
    }

    private static boolean isGeneratorSourceConfirmed(
        InfrastructureGraph graph, InfraNode gen, List<InfraIssue> issues
    ) {
        if (gen == null || gen.state == NodeState.EXISTING) return true;
        String name = gen.blockName;
        boolean graphHasLiquidInfra = graph.nodes().stream().anyMatch(
            n -> n.role == InfraNode.Role.LIQUID_CONDUIT
                || n.role == InfraNode.Role.LIQUID_PUMP
                || n.role == InfraNode.Role.LIQUID_ROUTER
                || n.role == InfraNode.Role.LIQUID_BRIDGE
        );
        if ((graphHasLiquidInfra || Vars.world != null)
            && ("chemical-combustion-chamber".equals(name)
                || "pyrolysis-generator".equals(name)
                || "neoplasia-reactor".equals(name))) {
            boolean hasLiquidIn = false;
            for (InfraEdge in : graph.incoming(gen.id)) {
                if (in.type() == ConnectionType.LIQUID) {
                    hasLiquidIn = true;
                    break;
                }
            }
            if (!hasLiquidIn) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.WARNING, ConnectionType.POWER, gen.stepIndex, gen.x, gen.y,
                    "Шаг " + (gen.stepIndex + 1) + ": генератор «" + name
                        + "» не имеет подтверждённого подвода топлива/жидкости."
                ));
                return false;
            }
        }
        if ("flux-reactor".equals(name) && gen.acceptsHeat) {
            boolean hasHeat = false;
            for (InfraEdge in : graph.incoming(gen.id)) {
                if (in.type() == ConnectionType.HEAT) {
                    hasHeat = true;
                    break;
                }
            }
            if (!hasHeat) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.WARNING, ConnectionType.POWER, gen.stepIndex, gen.x, gen.y,
                    "Шаг " + (gen.stepIndex + 1) + ": реактор «" + name
                        + "» не имеет подтверждённого подвода тепла."
                ));
                return false;
            }
        }
        return true;
    }

    /**
     * Full thermal network model (Stage 6):
     * Computes finite heat output per source, propagates through {@link InfraNode.Role#HEAT_ROUTER}
     * nodes splitting across outgoing branches without double-counting any single source,
     * and distinguishes disconnected consumers (ERROR) from overloaded/insufficient heat (WARNING).
     */
    private static void validateHeat(InfrastructureGraph graph, List<InfraIssue> issues, List<String> unchecked) {
        for (InfraNode n : graph.nodes()) {
            if (n.role == InfraNode.Role.HEAT_PRODUCER && producerHeatOutput(n.blockName) <= 0f) {
                unchecked.add("Неподтверждённый источник тепла: " + n.blockName);
                issues.add(new InfraIssue(
                    InfraIssue.Severity.WARNING, ConnectionType.HEAT, n.stepIndex, n.x, n.y,
                    "Неизвестная тепловая мощность блока «" + n.blockName + "» (NOT_CHECKED)."
                ));
            }
            if (n.acceptsHeat && n.role != InfraNode.Role.HEAT_ROUTER && HeatRouter.requiredHeatByName(n.blockName) <= 0f) {
                unchecked.add("Неподтверждённый потребитель тепла: " + n.blockName);
                issues.add(new InfraIssue(
                    InfraIssue.Severity.WARNING, ConnectionType.HEAT, n.stepIndex, n.x, n.y,
                    "Неизвестная потребность в тепле у блока «" + n.blockName + "» (NOT_CHECKED)."
                ));
            }
        }
        Map<String, Float> deliveredByConsumer = computeDistributedHeat(graph);

        for (InfraNode n : graph.nodes()) {
            if (!n.acceptsHeat || n.role == InfraNode.Role.HEAT_ROUTER) continue;

            float required = HeatRouter.requiredHeatByName(n.blockName);
            if (required <= 0f) continue;

            float delivered = deliveredByConsumer.getOrDefault(n.id, 0f);
            if (delivered <= 0.01f) {
                if (n.state == NodeState.PLANNED) {
                    issues.add(new InfraIssue(
                        InfraIssue.Severity.ERROR, ConnectionType.HEAT, n.stepIndex, n.x, n.y,
                        "Шаг " + (n.stepIndex + 1) + ": потребитель тепла «" + n.blockName
                            + "» не подключён к нагревателю (" + n.x + ", " + n.y + ")"
                    ));
                }
            } else if (delivered + 0.01f < required) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.WARNING, ConnectionType.HEAT, n.stepIndex, n.x, n.y,
                    (n.state == NodeState.PLANNED ? "Шаг " + (n.stepIndex + 1) + ": " : "")
                        + "«" + n.blockName + "» получает "
                        + (Math.abs(delivered - Math.round(delivered)) < 0.05f ? String.valueOf(Math.round(delivered)) : String.valueOf(Math.round(delivered * 10f) / 10f)) + " тепла из требуемых " + Math.round(required)
                        + " (перегрузка тепловой сети)"
                ));
            }
        }
    }

    /**
     * Distributes finite heat from each source through heat edges without double-counting.
     * Exposed package-private/public for direct unit testing of overloaded heat networks.
     */
    public static Map<String, Float> computeDistributedHeat(InfrastructureGraph graph) {
        Map<String, Float> delivered = new HashMap<>();
        if (graph == null) return delivered;

        // Topological/iterative propagation of finite heat from sources
        Map<String, Float> nodeHeatPool = new LinkedHashMap<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        Set<String> inQueue = new HashSet<>();

        for (InfraNode n : graph.nodes()) {
            float prod = producerHeatOutput(n.blockName);
            if (prod > 0f) {
                nodeHeatPool.put(n.id, prod);
                queue.add(n.id);
                inQueue.add(n.id);
            }
        }

        // Track remaining heat already pushed along each edge to avoid infinite cycles and double-counting
        Map<String, Float> pushedFromSource = new HashMap<>();
        int guard = graph.nodes().size() * 8 + 32;
        while (!queue.isEmpty() && guard-- > 0) {
            String srcId = queue.poll();
            inQueue.remove(srcId);
            float totalPool = nodeHeatPool.getOrDefault(srcId, 0f);
            float alreadyPushed = pushedFromSource.getOrDefault(srcId, 0f);
            float available = totalPool - alreadyPushed;
            if (available <= 0.001f) continue;

            InfraNode srcNode = graph.node(srcId);
            if (srcNode == null) continue;
            // HeatConductor / HeatRouter has no hard heat cap in Mindustry v8/160.8

            List<InfraEdge> heatOuts = new ArrayList<>();
            for (InfraEdge e : graph.outgoing(srcId)) {
                if (e.type() == ConnectionType.HEAT) {
                    InfraNode dst = graph.node(e.targetId());
                    if (dst != null && dst.acceptsHeat) {
                        heatOuts.add(e);
                    }
                }
            }
            if (heatOuts.isEmpty()) continue;

            // Demand-aware water-filling heat distribution: never waste heat on low-demand branches
            float[] remDemand = new float[heatOuts.size()];
            float[] allocated = new float[heatOuts.size()];
            for (int i = 0; i < heatOuts.size(); i++) {
                InfraNode dst = graph.node(heatOuts.get(i).targetId());
                remDemand[i] = estimateHeatBranchDemand(graph, dst, delivered, nodeHeatPool, pushedFromSource, new HashSet<>());
            }

            float remainingAvail = available;
            while (remainingAvail > 0.001f) {
                int active = 0;
                for (float d : remDemand) {
                    if (d > 0.001f) active++;
                }
                if (active == 0) break;

                float fairShare = remainingAvail / active;
                float roundSpent = 0f;
                for (int i = 0; i < heatOuts.size(); i++) {
                    if (remDemand[i] <= 0.001f) continue;
                    float give = Math.min(remDemand[i], fairShare);
                    if (give > 0.0001f) {
                        allocated[i] += give;
                        remDemand[i] -= give;
                        roundSpent += give;
                    }
                }
                if (roundSpent <= 0.0001f) break;
                remainingAvail -= roundSpent;
            }

            float spent = 0f;
            for (int i = 0; i < heatOuts.size(); i++) {
                float give = allocated[i];
                if (give <= 0.0001f) continue;
                InfraNode dst = graph.node(heatOuts.get(i).targetId());
                if (dst == null) continue;
                if (dst.role == InfraNode.Role.HEAT_ROUTER) {
                    nodeHeatPool.merge(dst.id, give, Float::sum);
                    if (inQueue.add(dst.id)) queue.add(dst.id);
                } else {
                    delivered.merge(dst.id, give, Float::sum);
                }
                spent += give;
            }
            pushedFromSource.put(srcId, alreadyPushed + spent);
        }

        return delivered;
    }


    private static float estimateHeatBranchDemand(
        InfrastructureGraph graph,
        InfraNode node,
        Map<String, Float> delivered,
        Map<String, Float> nodeHeatPool,
        Map<String, Float> pushedFromSource,
        Set<String> visited
    ) {
        if (node == null || !node.acceptsHeat || !visited.add(node.id)) return 0f;
        if (node.role != InfraNode.Role.HEAT_ROUTER) {
            float req = HeatRouter.requiredHeatByName(node.blockName);
            float cur = delivered.getOrDefault(node.id, 0f);
            return req > 0f ? Math.max(0f, req - cur) : 0f;
        }
        float sumDownstream = 0f;
        for (InfraEdge e : graph.outgoing(node.id)) {
            if (e.type() != ConnectionType.HEAT) continue;
            InfraNode child = graph.node(e.targetId());
            sumDownstream += estimateHeatBranchDemand(graph, child, delivered, nodeHeatPool, pushedFromSource, visited);
        }
        return sumDownstream;
    }

    private static void validateNeoplasiaNodes(InfrastructureGraph graph, List<InfraIssue> issues) {
        boolean hasLiquidNetwork = false;
        for (InfraEdge e : graph.edges()) {
            if (e.type() == ConnectionType.LIQUID) {
                hasLiquidNetwork = true;
                break;
            }
        }
        if (!hasLiquidNetwork && Vars.world == null) return;
        for (InfraNode n : graph.nodes()) {
            if (!"neoplasia-reactor".equals(n.blockName)) continue;
            boolean hasLiquidOut = false;
            for (InfraEdge e : graph.outgoing(n.id)) {
                if (e.type() == ConnectionType.LIQUID) {
                    hasLiquidOut = true;
                    break;
                }
            }
            if (validateNeoplasiaDrain(true, hasLiquidOut) == ValidationStatus.INVALID) {
                issues.add(new InfraIssue(
                    InfraIssue.Severity.ERROR, ConnectionType.LIQUID, n.stepIndex, n.x, n.y,
                    "Неоплазийный реактор (" + n.x + "," + n.y + ") без отвода неоплазмы — есть риск взрыва."
                ));
            }
        }
    }

    private static float producerHeatOutput(String blockName) {
        if (blockName == null) return 0f;
        return switch (blockName) {
            case "electric-heater" -> 3f;
            case "slag-heater" -> 8f;
            case "phase-heater" -> 15f;
            case "oxidation-chamber" -> 5f;
            case "neoplasia-reactor" -> 60f;
            default -> 0f;
        };
    }
}
