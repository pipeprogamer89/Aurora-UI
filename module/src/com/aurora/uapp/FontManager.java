package com.aurora.uapp;

import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Loads the bundled typefaces. In the UAPP process fonts are fetched from our provider. */
public final class FontManager {
    public static final String[] FAMILIES = {"system", "inter", "manrope", "outfit", "playfair", "spacegrotesk", "jetbrains"};
    public static final String[] DISPLAY = {"Sistema", "Inter", "Manrope", "Outfit", "Playfair", "Space Grotesk", "JetBrains Mono"};
    private static final String[] FILES = {null, "Inter.ttf", "Manrope.ttf", "Outfit.ttf", "PlayfairDisplay.ttf", "SpaceGrotesk.ttf", "JetBrainsMono.ttf"};
    private static final Map<String, Typeface> CACHE = new HashMap<>();

    private FontManager() {}

    public static String assetFor(String family) {
        for (int i = 0; i < FAMILIES.length; i++) if (FAMILIES[i].equals(family)) return FILES[i];
        return FILES[1];
    }

    public static String displayName(String family) {
        for (int i = 0; i < FAMILIES.length; i++) if (FAMILIES[i].equals(family)) return DISPLAY[i];
        return "Inter";
    }

    private static final Map<String, byte[]> REMOTE_BYTES = new HashMap<>();

    public static Typeface get(Context context, String family, int weight) {
        if (family == null || "system".equals(family)) {
            return systemTypeface(weight);
        }
        int w = weight < 450 ? 400 : (weight < 550 ? 500 : (weight < 650 ? 600 : (weight < 750 ? 700 : 800)));
        String key = context.getPackageName() + "|" + family + "|" + w;
        Typeface cached = CACHE.get(key);
        if (cached != null) return cached;
        Typeface result = null;
        try {
            String asset = assetFor(family);
            if ("com.aurora.uapp".equals(context.getPackageName())) {
                result = weightedAsset(context, asset, w);
            } else {
                byte[] bytes = REMOTE_BYTES.get(family);
                if (bytes == null) {
                    bytes = XposedSettingsReader.readFontBytes(family);
                    if (bytes != null && bytes.length > 4096) REMOTE_BYTES.put(family, bytes);
                }
                if (bytes != null && bytes.length > 4096) {
                    File dir = new File(context.getCacheDir(), "aurora_fonts");
                    if (!dir.exists()) dir.mkdirs();
                    File file = new File(dir, asset);
                    boolean needWrite = !file.exists() || file.length() != bytes.length;
                    if (needWrite) {
                        File tmp = new File(dir, asset + ".tmp");
                        FileOutputStream fos = new FileOutputStream(tmp);
                        fos.write(bytes);
                        fos.close();
                        if (file.exists()) file.delete();
                        if (!tmp.renameTo(file)) {
                            FileOutputStream direct = new FileOutputStream(file);
                            direct.write(bytes);
                            direct.close();
                            tmp.delete();
                        }
                    }
                    if (file.exists() && file.length() > 4096) {
                        result = weightedFile(file, w);
                        if (result == null) {
                            Typeface base = Typeface.createFromFile(file);
                            result = w >= 600 ? Typeface.create(base, Typeface.BOLD) : base;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (result == null) result = systemTypeface(weight);
        CACHE.put(key, result);
        return result;
    }

    private static Typeface weightedAsset(Context context, String asset, int weight) {
        Typeface result = null;
        try {
            Typeface.Builder b = new Typeface.Builder(context.getAssets(), "fonts/" + asset).setWeight(weight);
            try { b.setFontVariationSettings("'wght' " + weight); } catch (Throwable ignored) {}
            result = b.build();
        } catch (Throwable ignored) {}
        if (result == null) {
            try { result = new Typeface.Builder(context.getAssets(), "fonts/" + asset).setWeight(weight).build(); } catch (Throwable ignored) {}
        }
        if (result == null) {
            try {
                Typeface base = Typeface.createFromAsset(context.getAssets(), "fonts/" + asset);
                result = weight >= 600 ? Typeface.create(base, Typeface.BOLD) : base;
            } catch (Throwable ignored) {}
        }
        return result;
    }

    private static Typeface weightedFile(File file, int weight) {
        Typeface result = null;
        try {
            Typeface.Builder b = new Typeface.Builder(file).setWeight(weight);
            try { b.setFontVariationSettings("'wght' " + weight); } catch (Throwable ignored) {}
            result = b.build();
        } catch (Throwable ignored) {}
        if (result == null) {
            try { result = new Typeface.Builder(file).setWeight(weight).build(); } catch (Throwable ignored) {}
        }
        if (result == null) {
            try {
                Typeface base = Typeface.createFromFile(file);
                result = weight >= 600 ? Typeface.create(base, Typeface.BOLD) : base;
            } catch (Throwable ignored) {}
        }
        return result;
    }

    public static Typeface systemTypeface(int weight) {
        String name = weight >= 600 ? "sans-serif" : (weight >= 500 ? "sans-serif-medium" : "sans-serif");
        int style = weight >= 600 ? Typeface.BOLD : Typeface.NORMAL;
        return Typeface.create(name, style);
    }

    public static Typeface styled(Context context, String family, int existingStyle) {
        int weight = (existingStyle & Typeface.BOLD) != 0 ? 700 : ((existingStyle & Typeface.ITALIC) != 0 ? 500 : 400);
        Typeface tf = get(context, family, weight);
        if ((existingStyle & Typeface.ITALIC) != 0) tf = Typeface.create(tf, Typeface.ITALIC);
        return tf;
    }
}
