package erekirassistant.planning;

import arc.Events;
import erekirassistant.army.ThreatMap.TurretThreat;
import erekirassistant.graph.InfrastructureGraph;
import erekirassistant.graph.InfrastructureGraphBuilder;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BlockDestroyEvent;
import mindustry.game.EventType.BuildRotateEvent;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.gen.Building;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Lightweight frame/TTL cache for expensive world scans (InfrastructureGraph, enemy turrets)
 * with automatic invalidation on world edits (build, destroy, rotate, config, world load)
 * and full structural fingerprinting of buildings and planned steps.
 */
public final class PerformanceCache {
    private static final long GRAPH_CACHE_TTL_MS = 1000L;
    private static final long TURRET_CACHE_TTL_MS = 750L;

    private static volatile long worldGeneration = 1L;
    private static volatile long infraGeneration = 1L;
    private static boolean listenersRegistered;

    private static long cachedGraphGen = -1L;
    private static long cachedInfraGen = -1L;
    private static Team cachedGraphTeam;
    private static long cachedWorldFingerprint;
    private static int cachedGraphStepsHash;
    private static long cachedGraphAtMs;
    private static InfrastructureGraph cachedGraph;

    private static long cachedTurretGen = -1L;
    private static Team cachedTurretTeam;
    private static long cachedTurretAtMs;
    private static List<TurretThreat> cachedTurrets;

    private PerformanceCache() {}

    public static void registerWorldListeners() {
        if (listenersRegistered) return;
        listenersRegistered = true;
        Events.on(WorldLoadEvent.class, e -> invalidateAll());
        Events.on(BlockBuildEndEvent.class, e -> invalidateInfrastructure());
        Events.on(BlockDestroyEvent.class, e -> invalidateInfrastructure());
        Events.on(BuildRotateEvent.class, e -> invalidateInfrastructure());
        Events.on(ConfigEvent.class, e -> invalidateInfrastructure());
    }

    public static void invalidateAll() {
        worldGeneration++;
        infraGeneration++;
        cachedGraph = null;
        cachedGraphAtMs = 0L;
        cachedTurrets = null;
        cachedTurretAtMs = 0L;
    }

    public static void invalidateInfrastructure() {
        infraGeneration++;
        cachedGraph = null;
        cachedGraphAtMs = 0L;
    }

    public static long worldGeneration() {
        return worldGeneration;
    }

    public static long infraGeneration() {
        return infraGeneration;
    }

    public static int worldBuildingCount(Team team) {
        if (Vars.world == null || team == null || team.data() == null || team.data().buildings == null) {
            return -1;
        }
        return team.data().buildings.size;
    }

    /**
     * Computes a structural fingerprint across all live team buildings including
     * coordinates, block type, rotation, and configuration so 1-for-1 replacements,
     * rotations, and config changes always invalidate stale graphs.
     */
    public static long worldFingerprint(Team team) {
        if (Vars.world == null || team == null || team.data() == null || team.data().buildings == null) {
            return -1L;
        }
        long h = 1469598103934665603L;
        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block == null) continue;
            h ^= b.tileX(); h *= 1099511628211L;
            h ^= b.tileY(); h *= 1099511628211L;
            h ^= b.block.id; h *= 1099511628211L;
            h ^= (b.rotation & 3); h *= 1099511628211L;
            h ^= Objects.hashCode(b.config()); h *= 1099511628211L;
        }
        return h;
    }

    public static boolean isGraphCacheFresh(Team team, List<PlanStep> steps) {
        int stepsHash = computeStepsHash(steps);
        long fingerprint = worldFingerprint(team);
        long now = System.currentTimeMillis();
        return cachedGraph != null
            && cachedGraphGen == worldGeneration
            && cachedInfraGen == infraGeneration
            && cachedGraphTeam == team
            && cachedWorldFingerprint == fingerprint
            && cachedGraphStepsHash == stepsHash
            && (now - cachedGraphAtMs) <= GRAPH_CACHE_TTL_MS;
    }

    public static InfrastructureGraph getOrBuildGraph(Team team, List<PlanStep> steps) {
        int stepsHash = computeStepsHash(steps);
        long fingerprint = worldFingerprint(team);
        long now = System.currentTimeMillis();

        if (isGraphCacheFresh(team, steps)) {
            return cachedGraph;
        }

        InfrastructureGraph built = InfrastructureGraphBuilder.fromWorldAndPlan(team, steps);
        cachedGraph = built;
        cachedGraphGen = worldGeneration;
        cachedInfraGen = infraGeneration;
        cachedGraphTeam = team;
        cachedWorldFingerprint = fingerprint;
        cachedGraphStepsHash = stepsHash;
        cachedGraphAtMs = now;
        return built;
    }

    public static List<TurretThreat> getOrScanTurrets(Team allyTeam, Supplier<List<TurretThreat>> loader) {
        long now = System.currentTimeMillis();
        if (cachedTurrets != null
            && cachedTurretGen == worldGeneration
            && cachedTurretTeam == allyTeam
            && (now - cachedTurretAtMs) <= TURRET_CACHE_TTL_MS) {
            return cachedTurrets;
        }
        List<TurretThreat> loaded = loader != null ? loader.get() : List.of();
        cachedTurrets = loaded == null ? List.of() : List.copyOf(loaded);
        cachedTurretGen = worldGeneration;
        cachedTurretTeam = allyTeam;
        cachedTurretAtMs = now;
        return cachedTurrets;
    }

    static int computeStepsHash(List<PlanStep> steps) {
        if (steps == null || steps.isEmpty()) return 0;
        int h = 1;
        for (PlanStep s : steps) {
            h = 31 * h + (s == null ? 0 : Objects.hash(s.blockName(), s.x(), s.y(), s.rotation(), s.config()));
        }
        return h;
    }
}
