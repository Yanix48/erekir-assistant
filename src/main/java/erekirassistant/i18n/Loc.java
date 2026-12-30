package erekirassistant.i18n;

import arc.Core;

import java.util.Locale;

/**
 * Localization helper supporting automatic detection from Mindustry's locale
 * plus a persisted in-game override ("auto", "en", "ru") configured in Mindustry Settings.
 */
public final class Loc {
    public static final String SETTINGS_KEY = "erekir-assistant-language";
    public static final String MODE_AUTO = "auto";
    public static final String MODE_EN = "en";
    public static final String MODE_RU = "ru";

    private static volatile String modeFallback = MODE_AUTO;
    private static volatile Boolean testRussianOverride;

    private Loc() {}

    /** Package/test hook to verify EN/RU branching headlessly. */
    static void setTestRussianOverride(Boolean ru) {
        testRussianOverride = ru;
    }

    public static String getLanguageMode() {
        String raw = modeFallback;
        try {
            if (Core.settings != null) {
                raw = Core.settings.getString(SETTINGS_KEY, modeFallback);
            }
        } catch (Throwable ignored) {
        }
        return normalizeMode(raw);
    }

    public static void setLanguageMode(String mode) {
        String norm = normalizeMode(mode);
        modeFallback = norm;
        try {
            if (Core.settings != null) {
                Core.settings.put(SETTINGS_KEY, norm);
            }
        } catch (Throwable ignored) {
        }
    }

    public static String cycleLanguageMode() {
        String cur = getLanguageMode();
        String next = switch (cur) {
            case MODE_AUTO -> MODE_EN;
            case MODE_EN -> MODE_RU;
            default -> MODE_AUTO;
        };
        setLanguageMode(next);
        return next;
    }

    public static String normalizeMode(String raw) {
        if (raw == null) return MODE_AUTO;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (MODE_EN.equals(lower) || lower.startsWith("en_") || lower.startsWith("en-")) return MODE_EN;
        if (MODE_RU.equals(lower) || lower.startsWith("ru_") || lower.startsWith("ru-")) return MODE_RU;
        return MODE_AUTO;
    }

    public static String getLanguageModeLabel() {
        return switch (getLanguageMode()) {
            case MODE_EN -> "English";
            case MODE_RU -> "Русский";
            default -> tr("Auto (Mindustry)", "Авто (Mindustry)");
        };
    }

    public static boolean isRussian() {
        Boolean ov = testRussianOverride;
        if (ov != null) return ov;
        String mode = getLanguageMode();
        if (MODE_RU.equals(mode)) return true;
        if (MODE_EN.equals(mode)) return false;
        try {
            if (Core.bundle != null && Core.bundle.getLocale() != null) {
                String lang = Core.bundle.getLocale().getLanguage();
                if (lang != null && !lang.isEmpty()) {
                    return isRussianLanguageTag(lang);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Core.settings != null) {
                String saved = Core.settings.getString("locale", "");
                if (saved != null && !saved.isEmpty()) {
                    return isRussianLanguageTag(saved);
                }
            }
        } catch (Throwable ignored) {
        }
        return isRussianLanguageTag(Locale.getDefault().getLanguage());
    }

    static boolean isRussianLanguageTag(String tag) {
        if (tag == null) return false;
        String lower = tag.trim().toLowerCase(Locale.ROOT);
        return lower.equals("ru") || lower.startsWith("ru_") || lower.startsWith("ru-");
    }

    /** Returns {@code ru} when Russian is active, otherwise {@code en}. */
    public static String tr(String en, String ru) {
        return isRussian() ? ru : en;
    }

    /** Looks up a key from {@code bundles/bundle*.properties} when in auto mode, otherwise returns EN/RU directly. */
    public static String get(String key, String enFallback, String ruFallback) {
        if (testRussianOverride == null && MODE_AUTO.equals(getLanguageMode())
            && Core.bundle != null && Core.bundle.has(key)) {
            return Core.bundle.get(key);
        }
        return isRussian() ? ruFallback : enFallback;
    }
}
