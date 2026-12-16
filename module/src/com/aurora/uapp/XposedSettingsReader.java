package com.aurora.uapp;

import android.util.Base64;

import de.robv.android.xposed.XSharedPreferences;

/**
 * Reads the module preferences inside the hooked UAPP process through LSPosed's world-readable
 * shared preferences bridge (xposedsharedprefs). This avoids Android 11+ package visibility
 * restrictions that would block querying our own ContentProvider from UAPP.
 */
public final class XposedSettingsReader {
    private XposedSettingsReader() {}

    private static XSharedPreferences open() {
        try {
            XSharedPreferences p = new XSharedPreferences("com.aurora.uapp", SettingsStore.PREFS);
            p.reload();
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Returns null when the module preferences file has never been created. */
    public static UiSettings readSettings() {
        try {
            XSharedPreferences p = open();
            if (p == null) return null;
            if (p.getAll().isEmpty()) return null;
            String json = p.getString("json", null);
            if (json != null && json.length() > 2) {
                return UiSettings.fromJson(json);
            }
            UiSettings s = new UiSettings();
            s.enabled = p.getBoolean("enabled", s.enabled);
            s.colorSource = p.getString("colorSource", s.colorSource);
            s.themeMode = p.getString("themeMode", s.themeMode);
            s.customSeed = p.getInt("customSeed", s.customSeed);
            s.cornerCards = p.getInt("cornerCards", s.cornerCards);
            s.cornerAlbum = p.getInt("cornerAlbum", s.cornerAlbum);
            s.cornerNav = p.getInt("cornerNav", s.cornerNav);
            s.navStyle = p.getString("navStyle", s.navStyle);
            s.navHeight = p.getInt("navHeight", s.navHeight);
            s.navOpacity = p.getInt("navOpacity", s.navOpacity);
            s.navLabels = p.getBoolean("navLabels", s.navLabels);
            s.animations = p.getBoolean("animations", s.animations);
            s.haptics = p.getBoolean("haptics", s.haptics);
            s.blurEnabled = p.getBoolean("blurEnabled", s.blurEnabled);
            s.blurStrength = p.getInt("blurStrength", s.blurStrength);
            s.particlesEnabled = p.getBoolean("particlesEnabled", s.particlesEnabled);
            s.particleDensity = p.getInt("particleDensity", s.particleDensity);
            s.lyricEffect = p.getString("lyricEffect", s.lyricEffect);
            s.fontFamily = p.getString("fontFamily", s.fontFamily);
            return s.normalized();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Reads the rules text + timestamp mirrored in xposed prefs (fallback for file access). */
    public static String[] readRulesBridge() {
        try {
            XSharedPreferences p = new XSharedPreferences("com.aurora.uapp", SettingsStore.RULES_PREFS);
            p.reload();
            if (p.getAll().isEmpty()) return null;
            String content = p.getString("content", null);
            long updated = p.getLong("updated", 0L);
            if (content == null) return null;
            return new String[]{content, Long.toString(updated)};
        } catch (Throwable t) {
            return null;
        }
    }

    /** Returns decoded TTF bytes for the selected family, or null when unavailable. */
    public static byte[] readFontBytes(String family) {
        try {
            if (family == null || "system".equals(family)) return null;
            XSharedPreferences p = new XSharedPreferences("com.aurora.uapp", SettingsStore.FONT_PREFS);
            p.reload();
            String dataFamily = p.getString("family", null);
            if (!family.equals(dataFamily)) return null;
            String data = p.getString("data", null);
            if (data == null || data.length() < 100) return null;
            return Base64.decode(data, Base64.DEFAULT);
        } catch (Throwable t) {
            return null;
        }
    }
}
