package com.aurora.uapp;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;

/** SharedPreferences persistence shared by the settings UI and the settings provider. */
public final class SettingsStore {
    public static final String PREFS = "aurora_settings";
    public static final String FONT_PREFS = "aurora_font";
    public static final String RULES_PREFS = "aurora_rules";
    public static final String AUTHORITY = "com.aurora.uapp.settings";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY + "/settings");

    private SettingsStore() {}

    public static UiSettings load(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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
    }

    public static void save(Context context, UiSettings s) {
        s.normalized();
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        e.putString("json", s.toJson().toString());
        // Keep a few legacy keys for downgrade compatibility.
        e.putBoolean("enabled", s.enabled);
        e.putString("colorSource", s.colorSource);
        e.putString("themeMode", s.themeMode);
        e.putInt("customSeed", s.customSeed);
        e.putString("fontFamily", s.fontFamily);
        e.remove("fontData");
        e.remove("fontDataFamily");
        // commit() is synchronous so we can immediately chmod the world-readable prefs file
        // used by the hooked UAPP process through XSharedPreferences.
        e.commit();
        makePrefsReadable(p, PREFS);

        // Store the selected TTF separately so normal settings saves stay small.
        try {
            SharedPreferences fp = context.getSharedPreferences(FONT_PREFS, Context.MODE_PRIVATE);
            String prevFamily = fp.getString("family", null);
            boolean hasData = fp.contains("data");
            boolean needWrite = !s.fontFamily.equals(prevFamily) || ("system".equals(s.fontFamily) ? false : !hasData);
            if (needWrite) {
                SharedPreferences.Editor fe = fp.edit();
                fe.putString("family", s.fontFamily);
                if ("system".equals(s.fontFamily)) {
                    fe.remove("data");
                } else {
                    String asset = FontManager.assetFor(s.fontFamily);
                    InputStream in = context.getAssets().open("fonts/" + asset);
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    fe.putString("data", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP));
                }
                fe.commit();
                makePrefsReadable(fp, FONT_PREFS);
            } else if (!prefsReadable(fp)) {
                makePrefsReadable(fp, FONT_PREFS);
            }
        } catch (Throwable t) {
            Log.d("AuroraUI", "font prefs save failed: " + t);
        }
    }

    /** Writes the editable rules text to the world-readable xposed prefs bridge. */
    public static void saveRulesBridge(Context context, String content) {
        try {
            SharedPreferences rp = context.getSharedPreferences(RULES_PREFS, Context.MODE_PRIVATE);
            SharedPreferences.Editor e = rp.edit();
            e.putString("content", content == null ? "" : content);
            e.putLong("updated", System.currentTimeMillis());
            e.commit();
            makePrefsReadable(rp, RULES_PREFS);
        } catch (Throwable t) {
            Log.d("AuroraUI", "rules prefs save failed: " + t);
        }
    }

    /** Best-effort chmod 644 on the redirected SharedPreferences file (mFile). */
    public static void makePrefsReadable(SharedPreferences sp, String name) {
        try {
            Field f = sp.getClass().getDeclaredField("mFile");
            f.setAccessible(true);
            Object v = f.get(sp);
            if (v instanceof File) {
                File file = (File) v;
                boolean ok = file.setReadable(true, false);
                File dir = file.getParentFile();
                if (dir != null) {
                    dir.setReadable(true, false);
                    dir.setExecutable(true, false);
                }
                if (!ok) Log.d("AuroraUI", "chmod failed for " + file);
            }
        } catch (Throwable t) {
            Log.d("AuroraUI", "prefs chmod reflection failed (" + name + "): " + t);
        }
    }

    private static boolean prefsReadable(SharedPreferences sp) {
        try {
            Field f = sp.getClass().getDeclaredField("mFile");
            f.setAccessible(true);
            Object v = f.get(sp);
            if (v instanceof File) {
                File file = (File) v;
                return (file.length() == 0) || file.setReadable(true, false);
            }
        } catch (Throwable ignored) {}
        return true;
    }

    public static void notifyChanged(Context context) {
        try {
            context.getContentResolver().notifyChange(URI, null);
        } catch (Throwable ignored) {}
    }

    /** Reads the JSON served by the module's provider from an arbitrary process. */
    public static String fetchJson(Context context) {
        try {
            ContentResolver cr = context.getContentResolver();
            android.os.Bundle b = cr.call(URI, "get", null, null);
            return b == null ? null : b.getString("json");
        } catch (Throwable t) {
            try { android.util.Log.d("AuroraUI", "fetchJson failed: " + t); } catch (Throwable ignored) {}
            return null;
        }
    }
}
