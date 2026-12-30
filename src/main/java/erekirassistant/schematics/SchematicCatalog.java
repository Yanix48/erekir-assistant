package erekirassistant.schematics;

import arc.Core;
import arc.func.Cons;
import arc.util.Http;
import arc.util.serialization.Jval;
import erekirassistant.i18n.Loc;
import erekirassistant.util.ModLog;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Fetches curated Mindustry schematics (Base64 bXNja... strings) from an HTTPS JSON catalog. */
public final class SchematicCatalog {
    public record RemoteEntry(String name, String category, String base64) {}

    static final int MAX_URL_LENGTH = 1024;
    static final int MAX_RESPONSE_BYTES = 1_048_576;
    static final int MAX_ENTRIES = 200;
    static final int MAX_NAME_LENGTH = 120;
    static final int MAX_CATEGORY_LENGTH = 60;
    static final int MAX_BASE64_LENGTH = 65_536;
    static final String SCHEMATIC_PREFIX = "bXNja";

    private SchematicCatalog() {}

    /**
     * Allows only HTTPS URLs pointing to public hosts (blocks cleartext HTTP, file://, credentials,
     * loopback, RFC1918 private networks, and link-local addresses).
     */
    public static boolean isAllowedUrl(String rawUrl) {
        if (rawUrl == null) return false;
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_URL_LENGTH) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F) return false;
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException e) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !scheme.equalsIgnoreCase("https")) return false;
        if (uri.getRawUserInfo() != null) return false;
        String host = uri.getHost();
        if (host == null || host.isBlank()) return false;
        return !isDisallowedHost(host);
    }

    private static boolean isDisallowedHost(String rawHost) {
        String host = rawHost.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local")) return true;
        if (host.equals("::1") || host.equals("::") || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) {
            return true;
        }
        String[] parts = host.split("\\.");
        if (parts.length == 4) {
            try {
                int a = Integer.parseInt(parts[0]);
                int b = Integer.parseInt(parts[1]);
                int c = Integer.parseInt(parts[2]);
                int d = Integer.parseInt(parts[3]);
                if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) return false;
                if (a == 0 || a == 10 || a == 127) return true;
                if (a == 169 && b == 254) return true;
                if (a == 172 && b >= 16 && b <= 31) return true;
                if (a == 192 && b == 168) return true;
                if (a == 100 && b >= 64 && b <= 127) return true;
            } catch (NumberFormatException ignored) {
                // Not an IPv4 literal.
            }
        }
        return false;
    }

    private static String clamp(String value, int maxLen, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String clean = value.trim();
        return clean.length() > maxLen ? clean.substring(0, maxLen) : clean;
    }

    /**
     * Parses and validates a catalog JSON payload with strict size, entry-count, and Base64 prefix limits.
     */
    static List<RemoteEntry> parseCatalog(String body) {
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException(Loc.tr("Empty response from server.", "Пустой ответ от сервера."));
        }
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_RESPONSE_BYTES) {
            throw new IllegalArgumentException(Loc.tr(
                "Catalog response exceeds the 1 MB safety limit.",
                "Размер каталога превышает лимит безопасности (1 МБ)."
            ));
        }
        Jval root = Jval.read(body);
        if (root == null || !root.isArray()) {
            throw new IllegalArgumentException(Loc.tr("Expected a JSON array of schematics.", "Ожидался JSON-массив схем."));
        }
        List<RemoteEntry> list = new ArrayList<>();
        for (Jval item : root.asArray()) {
            if (list.size() >= MAX_ENTRIES) break;
            if (item == null || !item.isObject()) continue;
            String rawBase64 = item.getString("base64", "");
            if (rawBase64 == null) continue;
            String base64 = rawBase64.trim();
            if (base64.isEmpty() || base64.length() > MAX_BASE64_LENGTH) continue;
            if (!base64.startsWith(SCHEMATIC_PREFIX)) continue;
            String name = clamp(item.getString("name", ""), MAX_NAME_LENGTH, Loc.tr("Untitled", "Без названия"));
            String category = clamp(item.getString("category", ""), MAX_CATEGORY_LENGTH, Loc.tr("General", "Общее"));
            list.add(new RemoteEntry(name, category, base64));
        }
        return list;
    }

    /**
     * Expected JSON format:
     * [
     *   { "name": "Silicon hub", "category": "Production", "base64": "bXNja..." }
     * ]
     */
    public static void fetch(String rawJsonUrl, Cons<List<RemoteEntry>> onSuccess, Cons<String> onError) {
        Cons<String> safeError = onError != null ? onError : err -> {};
        Cons<List<RemoteEntry>> safeSuccess = onSuccess != null ? onSuccess : list -> {};

        if (rawJsonUrl == null || rawJsonUrl.isBlank()) {
            safeError.get(Loc.tr(
                "Enter a link to a JSON catalog (for example, HTTPS GitHub Raw).",
                "Укажите ссылку на JSON-каталог (например, HTTPS GitHub Raw)."
            ));
            return;
        }
        String trimmedUrl = rawJsonUrl.trim();
        if (!isAllowedUrl(trimmedUrl)) {
            ModLog.warn("SchematicCatalog", "Blocked non-public or non-HTTPS catalog URL.");
            safeError.get(Loc.tr(
                "Only public HTTPS catalog URLs are allowed.",
                "Разрешены только публичные HTTPS-ссылки на каталог."
            ));
            return;
        }

        Http.get(trimmedUrl)
            .error(err -> {
                ModLog.error("SchematicCatalog", "HTTP fetch failed", err);
                String msg = err != null && err.getMessage() != null
                    ? err.getMessage()
                    : Loc.tr("unknown network error", "неизвестная ошибка сети");
                Runnable notify = () -> safeError.get(Loc.tr("Load error: ", "Ошибка загрузки: ") + msg);
                if (Core.app != null) Core.app.post(notify);
                else notify.run();
            })
            .submit(res -> {
                if (res == null) {
                    Runnable notify = () -> safeError.get(Loc.tr("Empty response from server.", "Пустой ответ от сервера."));
                    if (Core.app != null) Core.app.post(notify);
                    else notify.run();
                    return;
                }
                String body = res.getResultAsString();
                Runnable parse = () -> {
                    try {
                        List<RemoteEntry> list = parseCatalog(body);
                        safeSuccess.get(list);
                    } catch (Throwable t) {
                        ModLog.error("SchematicCatalog", "JSON parse failed", t);
                        String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                        safeError.get(Loc.tr("Failed to parse catalog JSON: ", "Не удалось разобрать JSON каталога: ") + msg);
                    }
                };
                if (Core.app != null) Core.app.post(parse);
                else parse.run();
            });
    }
}
