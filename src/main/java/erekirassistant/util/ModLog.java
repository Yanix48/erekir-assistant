package erekirassistant.util;

import arc.Core;
import arc.files.Fi;
import erekirassistant.i18n.Loc;
import mindustry.Vars;
import mindustry.core.Version;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Pattern;

/**
 * Privacy-safe diagnostic logger with ring buffer, file rotation, and report export.
 * Strips local user paths and never logs usernames, hostnames, or credentials.
 */
public final class ModLog {
    public static final String SETTINGS_KEY = "erekir-assistant-logging-enabled";
    static final String LOG_DIR = "erekir-assistant/logs";
    static final String LOG_FILE = "erekir-assistant.log";
    static final String ROTATED_FILE = "erekir-assistant.log.1";
    static final int MAX_BUFFER_LINES = 500;
    static final long MAX_LOG_FILE_BYTES = 1_048_576L;
    private static final int MAX_STACK_FRAMES = 8;

    private static final DateTimeFormatter TS_FMT =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter FILE_TS_FMT =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private static final Pattern WIN_USER_PATH =
        Pattern.compile("(?i)[A-Z]:[\\\\/]Users[\\\\/][^\\\\/\\s\"'<>|]+");
    private static final Pattern UNIX_USER_PATH =
        Pattern.compile("/(?:home|Users)/[^/\\s\"'<>|]+");

    private static final Object LOCK = new Object();
    private static final Deque<String> BUFFER = new ArrayDeque<>(MAX_BUFFER_LINES);
    private static volatile boolean fallbackEnabled = true;

    private ModLog() {}

    public static boolean isEnabled() {
        if (Core.settings == null) return fallbackEnabled;
        try {
            return Core.settings.getBool(SETTINGS_KEY, fallbackEnabled);
        } catch (Throwable ignored) {
            return fallbackEnabled;
        }
    }

    public static void setEnabled(boolean enabled) {
        fallbackEnabled = enabled;
        if (Core.settings != null) {
            try {
                Core.settings.put(SETTINGS_KEY, enabled);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void info(String tag, String message) {
        record("INFO", tag, message, null);
    }

    public static void warn(String tag, String message) {
        record("WARN", tag, message, null);
    }

    public static void error(String tag, String message) {
        record("ERROR", tag, message, null);
    }

    public static void error(String tag, String message, Throwable err) {
        record("ERROR", tag, message, err);
    }

    /** Strips local paths, home directory prefixes, and control newlines to prevent leaks and log injection. */
    public static String sanitize(String input) {
        if (input == null) return "";
        String s = input.replace('\r', ' ').replace('\n', ' ');
        try {
            if (Vars.dataDirectory != null) {
                String dataPath = Vars.dataDirectory.absolutePath();
                if (dataPath != null && !dataPath.isEmpty()) {
                    s = s.replace(dataPath, "<data>");
                    s = s.replace(dataPath.replace('\\', '/'), "<data>");
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String home = System.getProperty("user.home", "");
            if (!home.isEmpty()) {
                s = s.replace(home, "<home>");
                s = s.replace(home.replace('\\', '/'), "<home>");
            }
        } catch (Throwable ignored) {
        }
        s = WIN_USER_PATH.matcher(s).replaceAll("<user_dir>");
        s = UNIX_USER_PATH.matcher(s).replaceAll("<user_dir>");
        return s;
    }

    private static void record(String level, String tag, String message, Throwable err) {
        if (!isEnabled()) return;
        String ts = TS_FMT.format(Instant.now());
        String cleanTag = sanitize(tag == null || tag.isBlank() ? "Core" : tag);
        String cleanMsg = sanitize(message);
        StringBuilder line = new StringBuilder(128)
            .append('[').append(ts).append("] ")
            .append('[').append(level).append("] ")
            .append('[').append(cleanTag).append("] ")
            .append(cleanMsg);
        if (err != null) {
            line.append(" | ").append(err.getClass().getSimpleName());
            if (err.getMessage() != null && !err.getMessage().isBlank()) {
                line.append(": ").append(sanitize(err.getMessage()));
            }
            StackTraceElement[] frames = err.getStackTrace();
            if (frames != null && frames.length > 0) {
                int count = Math.min(frames.length, MAX_STACK_FRAMES);
                line.append(" @ ");
                for (int i = 0; i < count; i++) {
                    if (i > 0) line.append(" <- ");
                    StackTraceElement f = frames[i];
                    line.append(f.getClassName()).append('.').append(f.getMethodName())
                        .append(':').append(f.getLineNumber());
                }
            }
        }
        String formatted = line.toString();
        synchronized (LOCK) {
            while (BUFFER.size() >= MAX_BUFFER_LINES) {
                BUFFER.pollFirst();
            }
            BUFFER.addLast(formatted);
            appendToFileLocked(formatted);
        }
    }

    private static void appendToFileLocked(String line) {
        Fi file = logFile();
        if (file == null) return;
        try {
            Fi parent = file.parent();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (file.exists() && file.length() >= MAX_LOG_FILE_BYTES) {
                Fi rotated = parent.child(ROTATED_FILE);
                if (rotated.exists()) rotated.delete();
                file.moveTo(rotated);
            }
            file.writeString(line + System.lineSeparator(), true, "UTF-8");
        } catch (Throwable ignored) {
            // Logging must never crash the game.
        }
    }

    private static Fi logFile() {
        try {
            if (Vars.dataDirectory == null) return null;
            return Vars.dataDirectory.child(LOG_DIR).child(LOG_FILE);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Builds a sanitized, developer-ready text report from the ring buffer. */
    public static String buildReport(String modVersion) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("=== Erekir Assistant Diagnostic Log ===\n");
        sb.append("Mod version: ").append(modVersion != null ? modVersion : "unknown").append('\n');
        sb.append("Timestamp (UTC): ").append(TS_FMT.format(Instant.now())).append('\n');
        try {
            sb.append("Mindustry: ").append(Version.combined()).append('\n');
        } catch (Throwable ignored) {
            sb.append("Mindustry: unknown\n");
        }
        sb.append("Java: ").append(System.getProperty("java.version", "unknown")).append('\n');
        sb.append("OS: ").append(System.getProperty("os.name", "unknown")).append('\n');
        try {
            sb.append("Language mode: ").append(Loc.getLanguageMode()).append('\n');
        } catch (Throwable ignored) {
        }
        sb.append("Logging enabled: ").append(isEnabled()).append('\n');
        sb.append("---------------------------------------\n");
        synchronized (LOCK) {
            if (BUFFER.isEmpty()) {
                sb.append("(no log entries recorded yet)\n");
            } else {
                for (String line : BUFFER) {
                    sb.append(line).append('\n');
                }
            }
        }
        return sb.toString();
    }

    /** Saves a sanitized report file under {@code <data>/erekir-assistant/logs/} and returns it. */
    public static Fi exportReport(String modVersion) {
        if (Vars.dataDirectory == null) return null;
        try {
            Fi dir = Vars.dataDirectory.child(LOG_DIR);
            if (!dir.exists()) dir.mkdirs();
            String name = "erekir-assistant-report-" + FILE_TS_FMT.format(Instant.now()) + ".txt";
            Fi out = dir.child(name);
            out.writeString(buildReport(modVersion), false, "UTF-8");
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean copyReportToClipboard(String modVersion) {
        if (Core.app == null) return false;
        try {
            Core.app.setClipboardText(buildReport(modVersion));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            BUFFER.clear();
            try {
                if (Vars.dataDirectory != null) {
                    Fi dir = Vars.dataDirectory.child(LOG_DIR);
                    if (dir.exists()) {
                        Fi cur = dir.child(LOG_FILE);
                        Fi rot = dir.child(ROTATED_FILE);
                        if (cur.exists()) cur.delete();
                        if (rot.exists()) rot.delete();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static int bufferedCount() {
        synchronized (LOCK) {
            return BUFFER.size();
        }
    }
}
