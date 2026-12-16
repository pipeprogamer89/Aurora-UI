package com.aurora.uapp;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * UI-thread coordinator for native word-synced lyrics. Observes the playback clock already
 * delivered to UAPP's UI (CurrentSongFragment.O / LrcView.e), extracts embedded lyrics off the
 * main thread, and keeps the latest parsed song for the LrcView overlay renderer.
 */
public final class LyricsController {
    private LyricsController() {}

    public static final class State {
        public String key = "";
        public String ref = "";
        public String raw = "";
        public String source = "";
        public String error = "";
        public String title = "";
        public String artist = "";
        public LrcParser.Song song;
        public long durationMs;
        public long posMs;
        public long posAt;
        public boolean playing;
        public boolean loading;
        public int sameCount;
        public long updates;
    }

    private static final State STATE = new State();
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "aurora-lyrics");
        t.setDaemon(true);
        return t;
    });
    private static Context appContext;
    private static WeakReference<View> lrcViewRef;
    private static int token;
    private static String extractingKey = "";
    private static String extractedKey = "";
    private static String fallbackParsedRaw = "";
    private static long lastInvalidate;
    private static String lastLog = "";

    public static State state() { return STATE; }

    public static void setContext(Context ctx) {
        if (ctx != null) {
            try { appContext = ctx.getApplicationContext(); } catch (Throwable ignored) { appContext = ctx; }
        }
    }

    public static void attachView(View view) {
        if (view != null) lrcViewRef = new WeakReference<>(view);
    }

    public static void invalidateView() {
        try {
            View v = lrcViewRef != null ? lrcViewRef.get() : null;
            if (v != null && v.isAttachedToWindow()) {
                v.invalidate();
            }
        } catch (Throwable ignored) {}
    }

    private static long lastSyncAt;

    public static void periodicSyncFromFragment(Object fragment) {
        long now = SystemClock.uptimeMillis();
        if (now - lastSyncAt < 1100) return;
        lastSyncAt = now;
        syncFromFragment(fragment);
    }

    /** Reads current track metadata from CurrentSongFragment's already-bound service object. */
    public static void syncFromFragment(Object fragment) {
        if (fragment == null) return;
        try {
            if (appContext == null) {
                ThemeEngine e = EngineManager.activeEngine();
                if (e != null) setContext(e.activity);
                if (appContext == null) {
                    Object ctx = call(fragment, "getContext");
                    if (ctx instanceof Context) setContext((Context) ctx);
                }
            }
            Object service = getField(fragment, "a");
            if (service == null) return;
            Object playerState = getField(service, "c0");
            if (playerState == null) return;
            Object track = call(playerState, "i");
            if (track == null) return;
            onTrackObject(track);
        } catch (Throwable ignored) {}
    }

    /** Called from hooks that already receive ESDTrackInfo (UI metadata update paths). */
    public static void onTrackObject(Object track) {
        if (track == null) return;
        try {
            String fileName = str(call(track, "getFileName"));
            String title = str(call(track, "getTitle"));
            String artist = str(call(track, "getArtist"));
            String rawLyrics = str(call(track, "getLyrics"));
            long durationMs = 0;
            try {
                Object d = call(track, "getDuration");
                if (d instanceof Number) durationMs = Math.round(((Number) d).doubleValue() * 1000.0);
            } catch (Throwable ignored) {}
            onTrack(appContext, fileName, rawLyrics, durationMs, title, artist);
        } catch (Throwable ignored) {}
    }

    public static void onTrack(Context ctx, String ref, String rawLyrics, long durationMs, String title, String artist) {
        if (ctx != null) setContext(ctx);
        String safeRef = ref == null ? "" : ref;
        String safeRaw = rawLyrics == null ? "" : rawLyrics;
        String key = safeRef + "|" + (title == null ? "" : title) + "|" + durationMs;
        boolean sameTrack = key.equals(STATE.key);
        boolean sameRaw = safeRaw.equals(STATE.raw);
        if (sameTrack && sameRaw && STATE.song != null) return;
        if (!sameTrack) {
            log("track: title=" + title + " ref=" + shortName(ref) + " duration=" + durationMs
                    + " rawLyrics=" + safeRaw.length() + " extract=" + extractEnabled());
            token++;
            extractingKey = "";
            extractedKey = "";
            STATE.key = key;
            STATE.ref = safeRef;
            STATE.title = title == null ? "" : title;
            STATE.artist = artist == null ? "" : artist;
            STATE.durationMs = durationMs;
            STATE.source = "";
            STATE.error = "";
            STATE.song = null;
            fallbackParsedRaw = "";
            STATE.sameCount = 0;
        }
        STATE.raw = safeRaw;
        int pausePct = 18;
        ThemeEngine eng = EngineManager.activeEngine();
        boolean extract = true;
        if (eng != null && eng.settings != null) {
            pausePct = eng.settings.lyricPauseMargin;
            extract = eng.settings.extractEmbedded;
        }
        // Parse whatever UAPP already exposes immediately so there is no blank gap.
        if (!safeRaw.trim().isEmpty() && !safeRaw.equals(fallbackParsedRaw)) {
            fallbackParsedRaw = safeRaw;
            LrcParser.Song s = LrcParser.parse(safeRaw, durationMs, pausePct);
            if (!s.isEmpty()) {
                s.source = "UAPP";
                STATE.song = s;
                if (STATE.source.isEmpty()) STATE.source = "UAPP metadata";
                invalidateView();
            }
        }
        if (!extract || safeRef.isEmpty()) {
            STATE.loading = false;
            return;
        }
        if (key.equals(extractedKey) || key.equals(extractingKey)) return;
        final int myToken = token;
        extractingKey = key;
        STATE.loading = true;
        final String refFinal = safeRef;
        final String rawFinal = safeRaw;
        final long durFinal = durationMs;
        final int pauseFinal = pausePct;
        EXEC.execute(() -> {
            LyricExtractor.Result res;
            try {
                res = LyricExtractor.extract(appContext, refFinal, rawFinal);
            } catch (Throwable t) {
                res = new LyricExtractor.Result();
                res.error = String.valueOf(t);
            }
            final LyricExtractor.Result result = res;
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            main.post(() -> {
                if (myToken != token) return;
                STATE.loading = false;
                if (!key.equals(extractingKey) && !key.equals(STATE.key)) return;
                extractingKey = "";
                extractedKey = key;
                if (result.found()) {
                    int currentPause = pauseFinal;
                    ThemeEngine e = EngineManager.activeEngine();
                    if (e != null && e.settings != null) currentPause = e.settings.lyricPauseMargin;
                    LrcParser.Song parsed = LrcParser.parse(result.raw, durFinal, currentPause);
                    parsed.source = result.source;
                    if (!parsed.isEmpty()) {
                        STATE.song = parsed;
                        STATE.raw = result.raw;
                        STATE.source = result.source;
                        STATE.error = "";
                        fallbackParsedRaw = result.raw;
                        log("lyrics loaded source=" + result.source + " lines=" + parsed.lines.size()
                                + " synced=" + parsed.synced + " words=" + countWords(parsed) + " track=" + shortName(refFinal));
                        invalidateView();
                        try { EngineManager.requestApplySoon(); } catch (Throwable ignored) {}
                        return;
                    }
                }
                STATE.error = result.error == null ? "" : result.error;
                if (result.error != null && !result.error.isEmpty()) log("lyrics extract error: " + result.error);
            });
        });
    }

    /** Re-applies the pause margin and word timing to the already parsed song. */
    public static void onSettingsChanged() {
        ThemeEngine e = EngineManager.activeEngine();
        if (e == null || e.settings == null) return;
        int pause = e.settings.lyricPauseMargin;
        LrcParser.Song s = STATE.song;
        if (s != null) {
            LrcParser.applyPauseMargin(s, pause);
            invalidateView();
        }
    }

    public static void onPosition(long posMs) {
        if (posMs < 0) return;
        long now = SystemClock.uptimeMillis();
        long prev = STATE.posMs;
        if (posMs == prev) {
            STATE.sameCount++;
            if (STATE.sameCount >= 2) STATE.playing = false;
        } else {
            STATE.sameCount = 0;
            STATE.playing = true;
        }
        STATE.posMs = posMs;
        STATE.posAt = now;
        STATE.updates++;
    }

    public static long estimatedPosition() {
        long p = STATE.posMs;
        if (STATE.playing) {
            long dt = SystemClock.uptimeMillis() - STATE.posAt;
            if (dt > 0) p += Math.min(dt, 1400);
        }
        if (STATE.durationMs > 0 && p > STATE.durationMs) p = STATE.durationMs;
        return Math.max(0, p);
    }

    public static LrcParser.Song currentSong() {
        return STATE.song;
    }

    public static String sourceLabel() {
        return STATE.source;
    }

    /** Refresh metadata while a song plays; called from periodic UI ticker. */
    public static void periodicSync() {
        // handled by AuroraHook hooks; kept as a safe no-op hook point
    }

    public static void clear() {
        token++;
        extractingKey = "";
        extractedKey = "";
        fallbackParsedRaw = "";
        STATE.key = "";
        STATE.ref = "";
        STATE.raw = "";
        STATE.source = "";
        STATE.song = null;
        STATE.loading = false;
    }

    private static boolean extractEnabled() {
        ThemeEngine e = EngineManager.activeEngine();
        return e == null || e.settings == null || e.settings.extractEmbedded;
    }

    public static String diagnostic() {
        String s = "track=" + (STATE.title == null ? "" : STATE.title)
                + " source=" + STATE.source
                + " lines=" + (STATE.song == null ? 0 : STATE.song.lines.size())
                + " synced=" + (STATE.song != null && STATE.song.synced)
                + " pos=" + estimatedPosition() + " playing=" + STATE.playing
                + " loading=" + STATE.loading;
        return s;
    }

    private static int countWords(LrcParser.Song song) {
        int n = 0;
        if (song != null) for (LrcParser.Line l : song.lines) n += l.words.size();
        return n;
    }

    private static String shortName(String ref) {
        if (ref == null) return "";
        int i = ref.lastIndexOf('/');
        String s = i >= 0 ? ref.substring(i + 1) : ref;
        try { s = java.net.URLDecoder.decode(s, "UTF-8"); } catch (Throwable ignored) {}
        return s.length() > 48 ? "…" + s.substring(s.length() - 47) : s;
    }

    private static Object getField(Object target, String name) {
        try {
            Class<?> c = target.getClass();
            while (c != null && c != Object.class) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(target);
                } catch (NoSuchFieldException ignored) { c = c.getSuperclass(); }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object call(Object target, String method) {
        if (target == null) return null;
        try {
            Class<?> c = target.getClass();
            while (c != null && c != Object.class) {
                try {
                    Method m = c.getDeclaredMethod(method);
                    m.setAccessible(true);
                    return m.invoke(target);
                } catch (NoSuchMethodException ignored) { c = c.getSuperclass(); }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static void log(String msg) {
        try { Log.d("AuroraUI", msg); } catch (Throwable ignored) {}
        try { de.robv.android.xposed.XposedBridge.log("AuroraUI: " + msg); } catch (Throwable ignored) {}
    }
}
