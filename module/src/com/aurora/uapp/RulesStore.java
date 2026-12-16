package com.aurora.uapp;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Reads/writes the user-editable rules file and mirrors it to the XSharedPreferences bridge. */
public final class RulesStore {
    private RulesStore() {}

    public static final String DEFAULT_NAME = "rules.json";
    public static final String UAPP_RULES_NAME = "aurora_rules.json";
    public static final String UAPP_RULES_LEGACY = "/storage/emulated/0/Android/data/com.extreamsd.usbaudioplayerpro/files/UAPP/" + UAPP_RULES_NAME;
    public static final String[] PUBLIC_PATHS = {
            "/storage/emulated/0/AuroraUI/rules.json",
            "/storage/emulated/0/AuroraUI/rules.css",
            "/storage/emulated/0/Download/AuroraUI/rules.json",
            "/storage/emulated/0/Download/AuroraUI/rules.css"
    };

    public static final String SAMPLE_RULES = "/* Aurora UI · reglas de interfaz (JSON o CSS)\n"
            + "   Selectores: * (todo), toolbar, bottom_nav, nav_button, nav_label,\n"
            + "   mini_player, mini_title, mini_artist, album_art, lyrics_card, lyrics,\n"
            + "   lyrics_normal, lyrics_active, play_pause, prev, next, repeat, shuffle,\n"
            + "   action_button, seekbar, seekbar_track, seekbar_progress, current_time,\n"
            + "   duration, title, subtitle, subtitle2, frequency, card, list_item,\n"
            + "   list_title, list_subtitle, drawer, background, o cualquier id (#play_pause).\n"
            + "   Ejemplo con propiedades:\n"
            + "*/\n"
            + "bottom_nav {\n"
            + "  glass: liquid;\n"
            + "  radius: 32dp;\n"
            + "  opacity: 0.86;\n"
            + "}\n"
            + "lyrics_active {\n"
            + "  color: #FFCC66;\n"
            + "  weight: 700;\n"
            + "}\n"
            + "lyrics_normal {\n"
            + "  color: rgba(255,255,255,0.55);\n"
            + "}\n"
            + "#play_pause {\n"
            + "  background: aurora1;\n"
            + "  radius: 32dp;\n"
            + "}\n";

    public static final String EMPTY_RULES = "{\n  \"version\": 1,\n  \"rules\": {}\n}\n";

    public static final class Snapshot {
        public final String content;
        public final String path;
        public final long stamp;
        public final boolean fromFile;
        public Snapshot(String content, String path, long stamp, boolean fromFile) {
            this.content = content == null ? "" : content;
            this.path = path;
            this.stamp = stamp;
            this.fromFile = fromFile;
        }
    }

    /** Returns the editable rules file inside UAPP's own external files dir (readable by UAPP itself). */
    public static File uappRulesFile(Context ctx) {
        try {
            File ext = ctx.getExternalFilesDir(null);
            if (ext != null) {
                File dir = new File(ext, "UAPP");
                if (!dir.exists()) dir.mkdirs();
                return new File(dir, UAPP_RULES_NAME);
            }
        } catch (Throwable ignored) {}
        try {
            return new File(ctx.getFilesDir(), UAPP_RULES_NAME);
        } catch (Throwable ignored) {}
        return new File(UAPP_RULES_LEGACY);
    }

    /** Best source for the settings app: prefs bridge (updated by in-app editor) + own copy. */
    public static Snapshot readBest(Context ctx) {
        Snapshot best = null;
        try {
            SharedPreferences rp = ctx.getSharedPreferences(SettingsStore.RULES_PREFS, Context.MODE_PRIVATE);
            String content = rp.getString("content", null);
            long updated = rp.getLong("updated", 0L);
            if (content != null) best = new Snapshot(content, "puente de reglas", updated, false);
        } catch (Throwable ignored) {}
        return best != null ? best : new Snapshot(EMPTY_RULES, "por defecto", 0, false);
    }

    /**
     * Source for the hooked UAPP process. Uses UAPP's own external directory (no scoped-storage
     * denials) plus the xposed prefs mirror. The newest of file mtime vs prefs timestamp wins;
     * prefs changes are mirrored to the file, and external edits to the file are picked up live.
     */
    public static Snapshot readForUapp(Context ctx) {
        Snapshot prefs = null;
        try {
            String[] bridge = XposedSettingsReader.readRulesBridge();
            if (bridge != null && bridge[0] != null) {
                long updated = 0L;
                try { updated = Long.parseLong(bridge[1]); } catch (Throwable ignored) {}
                prefs = new Snapshot(bridge[0], "xposed-prefs", updated, false);
            }
        } catch (Throwable ignored) {}
        Snapshot file = null;
        File f = null;
        try {
            f = ctx != null ? uappRulesFile(ctx) : new File(UAPP_RULES_LEGACY);
            if (f.exists() && f.isFile()) {
                long m = f.lastModified();
                if (m == 0) m = 1;
                String c = readFile(f);
                if (c != null && !c.isEmpty()) file = new Snapshot(c, f.getAbsolutePath(), m, true);
            }
        } catch (Throwable ignored) {}
        // Prefer prefs when the settings app wrote recently.
        if (prefs != null && !prefs.content.isEmpty()) {
            if (file == null || prefs.stamp > file.stamp) {
                // Mirror the updated rules to the editable file for external editors.
                try {
                    if (f != null) writeLocal(f, prefs.content);
                } catch (Throwable ignored) {}
                return prefs;
            }
            if (file.content.equals(prefs.content)) return file;
        }
        if (file != null) return file;
        if (prefs != null) return prefs;
        return new Snapshot(EMPTY_RULES, "por defecto", 0, false);
    }

    /** Saves rules from the settings app. */
    public static String write(Context ctx, String content) {
        if (content == null) content = "";
        SettingsStore.saveRulesBridge(ctx, content);
        // Copy for direct editing/backup in the app's own external dir and Downloads.
        String path = "puente de reglas";
        try {
            File ext = ctx.getExternalFilesDir(null);
            if (ext != null && (!ext.exists() || ext.mkdirs())) {
                File f = new File(ext, DEFAULT_NAME);
                writeLocal(f, content);
                path = f.getAbsolutePath();
            }
        } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                writeViaMediaStore(ctx, content);
                path = "/storage/emulated/0/Download/AuroraUI/rules.json";
            } catch (Throwable t) {
                Log.d("AuroraUI", "MediaStore rules write failed: " + t);
            }
        }
        return path;
    }

    private static void writeLocal(File f, String content) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(f.getAbsolutePath() + ".tmp");
        FileOutputStream fos = new FileOutputStream(tmp);
        fos.write(content.getBytes(StandardCharsets.UTF_8));
        fos.flush();
        fos.close();
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) {
            FileOutputStream direct = new FileOutputStream(f);
            direct.write(content.getBytes(StandardCharsets.UTF_8));
            direct.close();
            tmp.delete();
        }
        f.setLastModified(System.currentTimeMillis());
    }

    public static String readFile(File f) {
        try {
            if (f.length() > 512 * 1024) return null;
            long len = f.length();
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(len, 65536));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String writeViaMediaStore(Context ctx, String content) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        Uri existing = null;
        try (Cursor c = cr.query(collection, new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH},
                MediaStore.Downloads.DISPLAY_NAME + "=?", new String[]{"rules.json"}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String rel = c.getString(1);
                    if (rel != null && rel.replace('/', ' ').toLowerCase().contains("auroraui")) {
                        existing = Uri.withAppendedPath(collection, String.valueOf(c.getLong(0)));
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        java.io.OutputStream out;
        if (existing != null) {
            out = cr.openOutputStream(existing, "wt");
        } else {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, "rules.json");
            v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AuroraUI");
            Uri uri = cr.insert(collection, v);
            if (uri == null) throw new IllegalStateException("MediaStore insert failed");
            out = cr.openOutputStream(uri, "wt");
        }
        if (out == null) throw new IllegalStateException("MediaStore stream null");
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.flush();
        out.close();
        return "/storage/emulated/0/Download/AuroraUI/rules.json";
    }

    /** Ensures a default file exists the first time the settings app is opened. */
    public static void ensureDefault(Context ctx) {
        try {
            SharedPreferences rp = ctx.getSharedPreferences(SettingsStore.RULES_PREFS, Context.MODE_PRIVATE);
            if (!rp.contains("content")) {
                saveRulesBridgeAndFile(ctx, EMPTY_RULES);
            }
        } catch (Throwable ignored) {}
    }

    private static void saveRulesBridgeAndFile(Context ctx, String content) {
        SettingsStore.saveRulesBridge(ctx, content);
        try {
            File ext = ctx.getExternalFilesDir(null);
            if (ext != null) writeLocal(new File(ext, DEFAULT_NAME), content);
        } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= 29) {
            try { writeViaMediaStore(ctx, content); } catch (Throwable ignored) {}
        }
    }
}
