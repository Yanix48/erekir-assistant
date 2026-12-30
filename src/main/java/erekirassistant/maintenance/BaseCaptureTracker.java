package erekirassistant.maintenance;

import arc.Core;
import erekirassistant.util.ModLog;
import arc.math.geom.Point2;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.ui.BotToast;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tracks ALL enemy buildings across the entire map (including through fog of war and far from any core).
 * Append/update-only while enemy buildings are alive: newly built or upgraded enemy factories and newly
 * revealed cores/sectors are merged automatically, and destroyed structures remain remembered for
 * rectangle-based one-shot restoration.
 */
public final class BaseCaptureTracker {
    public static final int BASE_SCAN_RADIUS = 72;
    private static final String SETTINGS_PREFIX = "erekir-assistant.captured-bases.";

    public record BuildingSnapshot(int x, int y, String blockName, int rot, Object config) {}

    public record CapturedBase(int coreX, int coreY, String coreBlockName, Team formerTeam, List<BuildingSnapshot> buildings) {}

    private final Map<Long, BuildingSnapshot> globalEnemySnapshot = new LinkedHashMap<>();
    private final Map<Long, CapturedBase> trackedEnemyBases = new LinkedHashMap<>();
    private final List<CapturedBase> destroyedBases = new ArrayList<>();
    private int tickCounter;
    private String activeMapKey;
    private boolean mapExpansionPending;

    public void reset() {
        globalEnemySnapshot.clear();
        trackedEnemyBases.clear();
        destroyedBases.clear();
        tickCounter = 0;
        activeMapKey = resolveCurrentMapKey();
        loadFromSettings();
    }

    public List<CapturedBase> destroyedBases() {
        return destroyedBases;
    }

    public List<CapturedBase> trackedBases() {
        return new ArrayList<>(trackedEnemyBases.values());
    }

    public int globalSnapshotCount() {
        return globalEnemySnapshot.size();
    }

    /** Returns every remembered enemy building whose center tile lies within [minX..maxX, minY..maxY]. */
    public List<BuildingSnapshot> snapshotInRect(int minX, int minY, int maxX, int maxY) {
        int x0 = Math.min(minX, maxX);
        int x1 = Math.max(minX, maxX);
        int y0 = Math.min(minY, maxY);
        int y1 = Math.max(minY, maxY);
        List<BuildingSnapshot> out = new ArrayList<>();
        for (BuildingSnapshot s : globalEnemySnapshot.values()) {
            if (s.x() >= x0 && s.x() <= x1 && s.y() >= y0 && s.y() <= y1) {
                out.add(s);
            }
        }
        return out;
    }

    public boolean consumeMapExpansionEvent() {
        boolean v = mapExpansionPending;
        mapExpansionPending = false;
        return v;
    }

    public void update(Team allyTeam) {
        if (allyTeam == null || Vars.world == null || Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) return;
        String currentKey = resolveCurrentMapKey();
        if (activeMapKey == null || !activeMapKey.equals(currentKey)) {
            activeMapKey = currentKey;
            globalEnemySnapshot.clear();
            trackedEnemyBases.clear();
            destroyedBases.clear();
            loadFromSettings();
        }
        if (tickCounter++ % 30 != 0) return;
        boolean freshWorld = Vars.state.tick < 60f;
        boolean changed = false;

        // 1. Detect if any tracked enemy core has been destroyed
        Iterator<Map.Entry<Long, CapturedBase>> it = trackedEnemyBases.entrySet().iterator();
        while (it.hasNext()) {
            CapturedBase base = it.next().getValue();
            Tile ct = Vars.world.tile(base.coreX(), base.coreY());
            boolean stillEnemyCore = ct != null && ct.build != null
                && ct.build.team == base.formerTeam()
                && ct.build.block instanceof CoreBlock;
            if (!stillEnemyCore) {
                it.remove();
                if (freshWorld) {
                    changed = true;
                    continue;
                }
                List<BuildingSnapshot> areaSlice = snapshotInRect(
                    base.coreX() - BASE_SCAN_RADIUS, base.coreY() - BASE_SCAN_RADIUS,
                    base.coreX() + BASE_SCAN_RADIUS, base.coreY() + BASE_SCAN_RADIUS
                );
                mergeIntoDestroyedBases(new CapturedBase(
                    base.coreX(), base.coreY(), base.coreBlockName(), base.formerTeam(), areaSlice
                ));
                mapExpansionPending = true;
                changed = true;
                if (Vars.ui != null) {
                    BotToast.show(
                        "Вражеское ядро (" + base.coreX() + ", " + base.coreY()
                            + ") разрушено! Выделите область в «Помощник → Восстановить базу врага».",
                        5f
                    );
                }
            }
        }

        // 2. Full-map live snapshot (ignores fog of war & core radius so distant outposts & expansions are captured)
        if (Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td.team == allyTeam || td.team == Team.derelict) continue;

                if (td.buildings != null) {
                    for (Building b : td.buildings) {
                        if (b == null || b.dead || b.block == null) continue;
                        int bx = b.tileX();
                        int by = b.tileY();
                        int rot = b.rotation & 3;
                        String bName = b.block.name;
                        long bk = GridPathfinder.pack(bx, by);
                        BuildingSnapshot prev = globalEnemySnapshot.get(bk);
                        Object cfg = b.config();
                        if (prev == null
                            || !prev.blockName().equals(bName)
                            || prev.rot() != rot
                            || !Objects.deepEquals(prev.config(), cfg)) {
                            globalEnemySnapshot.put(bk, new BuildingSnapshot(bx, by, bName, rot, cfg));
                            changed = true;
                        }
                    }
                }

                if (td.cores == null || td.cores.isEmpty()) continue;
                for (CoreBlock.CoreBuild core : td.cores) {
                    if (core == null || core.dead) continue;
                    int cx = core.tileX();
                    int cy = core.tileY();
                    long key = GridPathfinder.pack(cx, cy);
                    CapturedBase prevBase = trackedEnemyBases.get(key);
                    if (prevBase == null || !prevBase.coreBlockName().equals(core.block.name) || prevBase.formerTeam() != td.team) {
                        trackedEnemyBases.put(
                            key,
                            new CapturedBase(cx, cy, core.block.name, td.team, List.of())
                        );
                        changed = true;
                    }
                }
            }
        }

        if (changed) {
            saveToSettings();
        }
    }

    private void mergeIntoDestroyedBases(CapturedBase base) {
        if (base == null) return;
        for (int i = 0; i < destroyedBases.size(); i++) {
            CapturedBase existing = destroyedBases.get(i);
            if (existing.coreX() == base.coreX() && existing.coreY() == base.coreY()) {
                Map<Long, BuildingSnapshot> merged = new LinkedHashMap<>();
                for (BuildingSnapshot s : existing.buildings()) {
                    merged.put(GridPathfinder.pack(s.x(), s.y()), s);
                }
                for (BuildingSnapshot s : base.buildings()) {
                    merged.put(GridPathfinder.pack(s.x(), s.y()), s);
                }
                destroyedBases.set(i, new CapturedBase(
                    base.coreX(), base.coreY(), base.coreBlockName(), base.formerTeam(),
                    new ArrayList<>(merged.values())
                ));
                return;
            }
        }
        destroyedBases.add(base);
    }

    private static String resolveCurrentMapKey() {
        if (Vars.state == null) return null;
        String sector = null;
        if (Vars.state.rules != null && Vars.state.rules.sector != null) {
            String planet = Vars.state.rules.sector.planet != null ? Vars.state.rules.sector.planet.name : "planet";
            sector = planet + "_" + Vars.state.rules.sector.id + "_" + Vars.state.rules.sector.name();
        }
        String mapName = Vars.state.map != null ? Vars.state.map.name() : "map";
        String mapFile = (Vars.state.map != null && Vars.state.map.file != null)
            ? "_" + Vars.state.map.file.nameWithoutExtension() : "";
        String id = (sector != null && !sector.isBlank()) ? sector : (mapName + mapFile);
        // Stable key independent of dynamic map expansion bounds
        return SETTINGS_PREFIX + id;
    }

    private static final String STORAGE_DIR = "erekir-assistant/captured-bases";
    private static final long MIN_SAVE_INTERVAL_MS = 5000L;
    private static final long MAX_SNAPSHOT_BYTES = 16L * 1024L * 1024L;
    private long lastSaveTimeMs;

    /**
     * Converts any map/sector key into a Windows-safe filename (ASCII alnum, '.', '_', '-').
     * Appends a short hex hash suffix so distinct non-ASCII names never collide.
     */
    static String safeFileName(String key) {
        String raw = key == null ? "map" : key;
        if (raw.startsWith(SETTINGS_PREFIX)) {
            raw = raw.substring(SETTINGS_PREFIX.length());
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String cleaned = sb.toString().replaceAll("_+", "_");
        if (cleaned.length() > 64) cleaned = cleaned.substring(0, 64);
        if (cleaned.isEmpty() || cleaned.equals("_")) cleaned = "map";
        String hash = Integer.toHexString(raw.hashCode());
        return cleaned + "_" + hash + ".txt";
    }

    private static arc.files.Fi snapshotFile(String mapKey) {
        if (Vars.dataDirectory == null || mapKey == null) return null;
        return Vars.dataDirectory.child(STORAGE_DIR).child(safeFileName(mapKey));
    }

    /**
     * Removes legacy {@code erekir-assistant.captured-bases.*} entries from {@code settings.bin}
     * so Arc Settings (Java DataOutputStream.writeUTF, 65 535-byte limit) stops throwing UTFDataFormatException.
     */
    public static int purgeLegacySettingsKeys() {
        if (Core.settings == null) return 0;
        List<String> legacyKeys = new ArrayList<>();
        for (String key : Core.settings.keys()) {
            if (key != null && key.startsWith(SETTINGS_PREFIX)) {
                legacyKeys.add(key);
            }
        }
        if (legacyKeys.isEmpty()) return 0;
        for (String key : legacyKeys) {
            try {
                // Best-effort migration of old data to disk before removing from settings.bin
                arc.files.Fi file = snapshotFile(key);
                if (file != null && !file.exists()) {
                    String raw = Core.settings.getString(key, "");
                    if (raw != null && !raw.isEmpty()) {
                        file.parent().mkdirs();
                        file.writeString(raw, false, "UTF-8");
                    }
                }
            } catch (Throwable ignored) {
                // Even if migration fails, removing the oversized key is mandatory to keep settings.bin savable.
            }
            Core.settings.remove(key);
        }
        try {
            Core.settings.forceSave();
        } catch (Throwable ignored) {
        }
        return legacyKeys.size();
    }

    private void saveToSettings() {
        if (activeMapKey == null) return;
        // Always ensure no legacy oversized key lingers under activeMapKey in settings.bin
        if (Core.settings != null && Core.settings.has(activeMapKey)) {
            Core.settings.remove(activeMapKey);
        }
        long now = System.currentTimeMillis();
        if (lastSaveTimeMs > 0L && (now - lastSaveTimeMs) < MIN_SAVE_INTERVAL_MS) return;
        arc.files.Fi file = snapshotFile(activeMapKey);
        if (file == null) return;
        try {
            file.parent().mkdirs();
            String data = serializeState();
            arc.files.Fi tmp = file.sibling(file.name() + ".tmp");
            tmp.writeString(data, false, "UTF-8");
            try {
                tmp.moveTo(file);
            } catch (Throwable moveErr) {
                file.writeString(data, false, "UTF-8");
                try { tmp.delete(); } catch (Throwable ignored) {}
            }
            lastSaveTimeMs = now;
        } catch (Throwable ignored) {
        }
    }

    private void loadFromSettings() {
        if (activeMapKey == null) return;
        arc.files.Fi file = snapshotFile(activeMapKey);
        if (file != null && file.exists()) {
            try {
                if (file.length() > MAX_SNAPSHOT_BYTES) {
                    ModLog.warn("BaseCapture", "Snapshot file skipped: exceeds 16 MB safety limit.");
                } else if (file.length() > 0L) {
                    String raw = file.readString("UTF-8");
                    if (raw != null && !raw.isEmpty()) {
                        deserializeState(raw);
                        return;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // One-time migration from legacy settings.bin entry if present
        if (Core.settings != null && Core.settings.has(activeMapKey)) {
            String raw = Core.settings.getString(activeMapKey, "");
            if (raw != null && !raw.isEmpty()) {
                deserializeState(raw);
                if (file != null) {
                    try {
                        file.parent().mkdirs();
                        file.writeString(raw, false, "UTF-8");
                    } catch (Throwable ignored) {
                    }
                }
            }
            Core.settings.remove(activeMapKey);
        }
    }

    public String serializeState() {
        StringBuilder sb = new StringBuilder();
        if (!globalEnemySnapshot.isEmpty()) {
            sb.append("G|");
            boolean first = true;
            for (BuildingSnapshot s : globalEnemySnapshot.values()) {
                if (!first) sb.append(';');
                first = false;
                sb.append(s.x()).append(',')
                    .append(s.y()).append(',')
                    .append(encode(s.blockName())).append(',')
                    .append(s.rot()).append(',')
                    .append(encode(encodeConfig(s.config())));
            }
            sb.append('\n');
        }
        for (CapturedBase b : trackedEnemyBases.values()) {
            appendBaseLine(sb, "T", b);
        }
        for (CapturedBase b : destroyedBases) {
            appendBaseLine(sb, "D", b);
        }
        return sb.toString();
    }

    public void deserializeState(String data) {
        if (data == null || data.isBlank()) return;
        globalEnemySnapshot.clear();
        trackedEnemyBases.clear();
        destroyedBases.clear();
        String[] lines = data.split("\n");
        for (String line : lines) {
            if (line == null || line.isBlank()) continue;
            if (line.startsWith("G|")) {
                parseSnapshotList(line.substring(2), globalEnemySnapshot);
                continue;
            }
            String[] parts = line.split("\\|", -1);
            if (parts.length < 6) continue;
            String kind = parts[0];
            try {
                int cx = Integer.parseInt(parts[1]);
                int cy = Integer.parseInt(parts[2]);
                String coreName = decode(parts[3]);
                int teamId = Integer.parseInt(parts[4]);
                Team formerTeam = Team.get(teamId);
                Map<Long, BuildingSnapshot> map = new LinkedHashMap<>();
                parseSnapshotList(parts[5], map);
                List<BuildingSnapshot> buildings = new ArrayList<>(map.values());
                // Also fold legacy base-bound snapshots into the unified global snapshot map
                for (BuildingSnapshot bs : buildings) {
                    globalEnemySnapshot.putIfAbsent(GridPathfinder.pack(bs.x(), bs.y()), bs);
                }
                CapturedBase base = new CapturedBase(cx, cy, coreName, formerTeam, buildings);
                if ("T".equals(kind)) {
                    trackedEnemyBases.put(GridPathfinder.pack(cx, cy), base);
                } else if ("D".equals(kind)) {
                    mergeIntoDestroyedBases(base);
                }
            } catch (Exception ignored) {
                // Skip malformed entry without losing the rest
            }
        }
    }

    private static void parseSnapshotList(String raw, Map<Long, BuildingSnapshot> target) {
        if (raw == null || raw.isEmpty()) return;
        for (String bEntry : raw.split(";")) {
            if (bEntry.isEmpty()) continue;
            String[] bp = bEntry.split(",", -1);
            if (bp.length < 4) continue;
            try {
                int bx = Integer.parseInt(bp[0]);
                int by = Integer.parseInt(bp[1]);
                String bName = decode(bp[2]);
                int rot = Integer.parseInt(bp[3]);
                Object cfg = bp.length >= 5 ? decodeConfig(decode(bp[4])) : null;
                target.put(GridPathfinder.pack(bx, by), new BuildingSnapshot(bx, by, bName, rot, cfg));
            } catch (Exception ignored) {
                // Skip malformed record
            }
        }
    }

    private static void appendBaseLine(StringBuilder sb, String kind, CapturedBase b) {
        sb.append(kind).append('|')
            .append(b.coreX()).append('|')
            .append(b.coreY()).append('|')
            .append(encode(b.coreBlockName())).append('|')
            .append(b.formerTeam() != null ? b.formerTeam().id : 2).append('|');
        for (int i = 0; i < b.buildings().size(); i++) {
            BuildingSnapshot s = b.buildings().get(i);
            if (i > 0) sb.append(';');
            sb.append(s.x()).append(',')
                .append(s.y()).append(',')
                .append(encode(s.blockName())).append(',')
                .append(s.rot()).append(',')
                .append(encode(encodeConfig(s.config())));
        }
        sb.append('\n');
    }

    private static String encodeConfig(Object cfg) {
        if (cfg == null) return "";
        if (cfg instanceof mindustry.type.Item item) return "I:" + item.name;
        if (cfg instanceof mindustry.type.UnitType ut) return "U:" + ut.name;
        if (cfg instanceof mindustry.type.Liquid liq) return "L:" + liq.name;
        if (cfg instanceof mindustry.world.Block blk) return "B:" + blk.name;
        if (cfg instanceof Boolean b) return "Z:" + (b ? "1" : "0");
        if (cfg instanceof Integer i) return "N:" + i;
        if (cfg instanceof String str) return "S:" + encode(str);
        if (cfg instanceof Point2 p) return "P:" + p.x + ":" + p.y;
        if (cfg instanceof Point2[] arr) {
            StringBuilder sb = new StringBuilder("PA:");
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append('/');
                Point2 p = arr[i];
                if (p != null) sb.append(p.x).append(':').append(p.y);
            }
            return sb.toString();
        }
        return "";
    }

    private static Object decodeConfig(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        if (raw.startsWith("Z:")) return "1".equals(raw.substring(2));
        if (raw.startsWith("N:")) {
            try { return Integer.parseInt(raw.substring(2)); } catch (NumberFormatException ignored) { return null; }
        }
        if (raw.startsWith("S:")) return decode(raw.substring(2));
        if (raw.startsWith("P:")) {
            String[] xy = raw.substring(2).split(":");
            if (xy.length == 2) {
                try { return new Point2(Integer.parseInt(xy[0]), Integer.parseInt(xy[1])); }
                catch (NumberFormatException ignored) { return null; }
            }
            return null;
        }
        if (raw.startsWith("PA:")) {
            String body = raw.substring(3);
            if (body.isEmpty()) return new Point2[0];
            String[] parts = body.split("/", -1);
            Point2[] out = new Point2[parts.length];
            for (int i = 0; i < parts.length; i++) {
                String[] xy = parts[i].split(":");
                if (xy.length == 2) {
                    try { out[i] = new Point2(Integer.parseInt(xy[0]), Integer.parseInt(xy[1])); }
                    catch (NumberFormatException ignored) {}
                }
            }
            return out;
        }
        if (Vars.content == null) return null;
        if (raw.startsWith("I:")) return Vars.content.item(raw.substring(2));
        if (raw.startsWith("U:")) return Vars.content.unit(raw.substring(2));
        if (raw.startsWith("L:")) return Vars.content.liquid(raw.substring(2));
        if (raw.startsWith("B:")) return Vars.content.block(raw.substring(2));
        return null;
    }

    private static String encode(String s) {
        if (s == null) return "";
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String s) {
        if (s == null || s.isEmpty()) return "";
        return new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8);
    }
}
