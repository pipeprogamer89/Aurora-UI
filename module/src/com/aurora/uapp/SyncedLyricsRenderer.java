package com.aurora.uapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.style.ForegroundColorSpan;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XposedHelpers;

/**
 * Draws UAPP's LrcView with native word-level synchronization (Apple Music / Spotify style).
 * Only touches the View/Canvas; playback timing comes from UAPP's UI callbacks and the
 * LrcView scroll/layout fields are read-only.
 */
public final class SyncedLyricsRenderer {
    private SyncedLyricsRenderer() {}

    private static final int TICK_MS = 33; // ~30 fps, capped for low CPU usage
    private static WeakReference<View> tickerView;
    private static boolean ticking;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            View v = tickerView != null ? tickerView.get() : null;
            if (v == null || !v.isAttachedToWindow() || !v.isShown()) { ticking = false; return; }
            ThemeEngine e = EngineManager.activeEngine();
            if (e == null || e.isDestroyed() || e.settings == null || !e.settings.enabled || !e.settings.nativeLyrics) {
                ticking = false;
                return;
            }
            if (v.getVisibility() == View.VISIBLE) v.invalidate();
            MAIN.postDelayed(this, TICK_MS);
        }
    };

    private static void ensureTicker(View view) {
        tickerView = new WeakReference<>(view);
        if (!ticking) {
            ticking = true;
            MAIN.removeCallbacks(TICK);
            MAIN.postDelayed(TICK, TICK_MS);
        }
    }

    private static final WeakHashMapCompat<View, RenderCache> CACHES = new WeakHashMapCompat<>();

    private static final class WeakHashMapCompat<K, V> {
        private final java.util.WeakHashMap<K, V> map = new java.util.WeakHashMap<>();
        V get(K k) { return map.get(k); }
        void put(K k, V v) { map.put(k, v); }
    }

    private static final class RenderCache {
        String settingsSig = "";
        int width = -1;
        final HashMap<String, StaticLayout> layouts = new HashMap<>();
        String alignedSig = "";
        Aligned aligned;
        final HashMap<Integer, Float> uappHeights = new HashMap<>();
    }

    private static final class Aligned {
        LrcParser.Line[] lines;
        long[] times;
        float[] heightsCache;
        int uappCount;
        boolean ownLayout;
        LrcParser.Song song;
    }

    /** Returns true if the overlay handled the drawing (original LrcView.onDraw must be skipped). */
    public static boolean draw(View view, Canvas canvas) {
        if (view == null || canvas == null) return false;
        ThemeEngine engine = EngineManager.activeEngine();
        if (engine == null || engine.isDestroyed() || engine.settings == null || engine.palette == null) return false;
        UiSettings s = engine.settings;
        if (!s.enabled || !s.nativeLyrics) return false;
        if (view.getId() != 0 && engine.ids.lyricsView != 0 && view.getId() != engine.ids.lyricsView) {
            // Still accept LrcView by class name if ids differ.
            if (!view.getClass().getName().endsWith("LrcView")) return false;
        }
        try {
            Contents contents = prepare(view, engine, s);
            if (contents == null) return false;
            LyricsController.attachView(view);
            ensureTicker(view);
            render(view, canvas, engine, s, contents);
            return true;
        } catch (Throwable t) {
            log("renderer error: " + t);
            return false;
        }
    }

    private static final class Contents {
        Aligned aligned;
        RenderCache cache;
        TextPaint paint;
        int width;
        boolean hasLyrics;
        long posMs;
        int activeIdx;
    }

    private static Contents prepare(View view, ThemeEngine engine, UiSettings s) {
        RenderCache cache = CACHES.get(view);
        if (cache == null) { cache = new RenderCache(); CACHES.put(view, cache); }
        int w = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        int h = view.getHeight();
        if (w <= 0 || h <= 0) return null;
        String sig = s.fontFamily + "|" + s.fontWeight + "|" + s.lyricSize + "|" + s.lyricLineSpacing
                + "|" + s.lyricPauseMargin + "|" + s.wordSync + "|" + s.lyricAnimation + "|" + w
                + "|" + engine.palette.primary + "|" + engine.palette.onSurfaceVariant + "|" + engine.palette.onSurface
                + "|" + s.colorLyrics + "|" + s.colorLyricsActive;
        if (!sig.equals(cache.settingsSig) || cache.width != w) {
            cache.layouts.clear();
            cache.uappHeights.clear();
            cache.settingsSig = sig;
            cache.width = w;
            cache.alignedSig = "";
            cache.aligned = null;
        }
        LrcParser.Song controllerSong = LyricsController.currentSong();
        long duration = LyricsController.state().durationMs;
        int pause = s.lyricPauseMargin;
        List<?> uappLines = null;
        try {
            Object o = XposedHelpers.getObjectField(view, "a");
            if (o instanceof List) uappLines = (List<?>) o;
        } catch (Throwable ignored) {}

        Aligned aligned = cache.aligned;
        String alignSig = buildAlignSig(uappLines, controllerSong, pause);
        if (aligned == null || !alignSig.equals(cache.alignedSig)) {
            aligned = buildAligned(view, uappLines, controllerSong, duration, pause);
            cache.aligned = aligned;
            cache.alignedSig = alignSig;
        }
        if (aligned == null || aligned.lines == null || aligned.lines.length == 0) return null;
        Contents c = new Contents();
        c.aligned = aligned;
        c.cache = cache;
        c.width = w;
        c.posMs = LyricsController.estimatedPosition();
        c.hasLyrics = true;
        // Active index
        int active = -1;
        if (aligned.song != null && aligned.song.synced) {
            long[] times = aligned.times;
            int lo = 0, hi = times.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (times[mid] <= c.posMs) { active = mid; lo = mid + 1; }
                else hi = mid - 1;
            }
        }
        c.activeIdx = active;
        c.paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        c.paint.setTextAlign(Paint.Align.LEFT);
        c.paint.setTextSize(s.lyricSize * view.getResources().getDisplayMetrics().scaledDensity);
        String fam = s.fontFamily;
        int weight = s.fontWeight;
        c.paint.setTypeface(FontManager.get(view.getContext(), fam, weight));
        return c;
    }

    private static String buildAlignSig(List<?> uappLines, LrcParser.Song song, int pause) {
        StringBuilder sb = new StringBuilder();
        sb.append(uappLines == null ? 0 : uappLines.size()).append('|');
        if (uappLines != null && !uappLines.isEmpty()) {
            try {
                Object first = uappLines.get(0);
                Object last = uappLines.get(uappLines.size() - 1);
                sb.append(XposedHelpers.getLongField(first, "a")).append('|');
                sb.append(XposedHelpers.getLongField(last, "a")).append('|');
            } catch (Throwable ignored) {}
        }
        sb.append(song == null ? 0 : song.lines.size()).append('|');
        if (song != null && !song.lines.isEmpty()) {
            sb.append(song.lines.get(0).timeMs).append('|');
            sb.append(song.lines.get(song.lines.size() - 1).timeMs).append('|');
            sb.append(song.raw.length()).append('|');
            sb.append(song.lines.get(0).text.length()).append('|');
        }
        sb.append(pause);
        return sb.toString();
    }

    private static Aligned buildAligned(View view, List<?> uappLines, LrcParser.Song controllerSong,
                                        long duration, int pause) {
        Aligned a = new Aligned();
        int uappCount = uappLines == null ? 0 : uappLines.size();
        a.uappCount = uappCount;
        long dur = duration > 0 ? duration : (controllerSong != null ? controllerSong.durationMs : 0);
        if (uappCount > 0) {
            LrcParser.Song fromUapp = LrcParser.fromUappLines(uappLines, dur, pause);
            LrcParser.Song source = controllerSong;
            boolean useController = source != null && !source.isEmpty() && source.synced
                    && source.lines.size() == uappCount && timestampsClose(source, uappLines);
            LrcParser.Song base = useController ? source : fromUapp;
            ArrayList<LrcParser.Line> lines = new ArrayList<>();
            ArrayList<Long> times = new ArrayList<>();
            if (useController || (fromUapp != null && fromUapp.lines.size() == uappCount && base != null)) {
                for (int i = 0; i < uappCount; i++) {
                    long t = getUappTime(uappLines.get(i));
                    LrcParser.Line l = i < base.lines.size() ? base.lines.get(i) : fromUappLine(uappLines, i, dur, pause);
                    if (l == null) l = new LrcParser.Line();
                    lines.add(l);
                    times.add(t);
                }
            } else {
                for (int i = 0; i < uappCount; i++) {
                    LrcParser.Line l = fromUappLine(uappLines, i, dur, pause);
                    if (l == null) {
                        l = new LrcParser.Line();
                        l.timeMs = getUappTime(uappLines.get(i));
                        l.endMs = l.timeMs + 3000;
                        l.text = stripTags(getUappText(uappLines.get(i)));
                    }
                    lines.add(l);
                    times.add(getUappTime(uappLines.get(i)));
                }
            }
            a.lines = lines.toArray(new LrcParser.Line[0]);
            a.times = new long[times.size()];
            for (int i = 0; i < a.times.length; i++) a.times[i] = times.get(i);
            a.ownLayout = false;
            LrcParser.Song s = new LrcParser.Song();
            s.lines.addAll(lines);
            s.synced = true;
            s.durationMs = dur;
            a.song = s;
            return a;
        }
        // No UAPP lines: render the controller song with our own layout.
        if (controllerSong != null && !controllerSong.isEmpty()) {
            a.lines = controllerSong.lines.toArray(new LrcParser.Line[0]);
            a.times = new long[a.lines.length];
            for (int i = 0; i < a.lines.length; i++) a.times[i] = a.lines[i].timeMs;
            a.ownLayout = true;
            a.song = controllerSong;
            return a;
        }
        return null;
    }

    private static boolean timestampsClose(LrcParser.Song song, List<?> uappLines) {
        if (song == null || uappLines == null || song.lines.size() != uappLines.size()) return false;
        for (int i = 0; i < song.lines.size(); i++) {
            long t = getUappTime(uappLines.get(i));
            if (Math.abs(song.lines.get(i).timeMs - t) > 180) return false;
        }
        return true;
    }

    private static long getUappTime(Object ay2) {
        try { return XposedHelpers.getLongField(ay2, "a"); } catch (Throwable ignored) { return 0L; }
    }

    private static String getUappText(Object ay2) {
        try {
            Object o = XposedHelpers.getObjectField(ay2, "b");
            return o == null ? "" : String.valueOf(o);
        } catch (Throwable ignored) { return ""; }
    }

    private static LrcParser.Line fromUappLine(List<?> uappLines, int index, long duration, int pause) {
        try {
            long t = getUappTime(uappLines.get(index));
            long next = index + 1 < uappLines.size() ? getUappTime(uappLines.get(index + 1)) : (duration > t ? duration : t + 5000);
            String text = getUappText(uappLines.get(index));
            if (text == null || text.trim().isEmpty()) return null;
            if (next <= t) next = t + 5000;
            LrcParser.Line l = LrcParser.parseSingle(t, next, text.trim(), pause);
            if (l.text == null || l.text.trim().isEmpty()) return null;
            l.timeMs = t;
            l.endMs = next;
            return l;
        } catch (Throwable ignored) { return null; }
    }

    private static void render(View view, Canvas canvas, ThemeEngine engine, UiSettings s, Contents c) {
        ThemePalette p = engine.palette;
        RuleEngine.RuleSet rules = engine.getRules();
        RuleEngine.Rule ruleLyrics = rules != null ? rules.resolve("lyrics") : null;
        RuleEngine.Rule ruleNormal = rules != null ? rules.resolve("lyrics_normal") : null;
        RuleEngine.Rule ruleActive = rules != null ? rules.resolve("lyrics_active") : null;
        RuleEngine.Rule ruleCard = rules != null ? rules.resolve("lyrics_card") : null;

        int normalColor = s.colorLyrics != 0 ? s.colorLyrics : ColorUtils.alpha(p.onSurfaceVariant, 0.62f);
        if (ruleNormal != null) normalColor = RuleEngine.color(ruleNormal.get("color", "textcolor"), p, normalColor);
        int activeColor = s.colorLyricsActive != 0 ? s.colorLyricsActive : p.primary;
        if (ruleActive != null) activeColor = RuleEngine.color(ruleActive.get("color", "textcolor"), p, activeColor);
        if (ruleLyrics != null) {
            String cval = ruleLyrics.get("color", "textcolor");
            if (cval != null) {
                // applies to active by default, normal keeps its own unless set
                activeColor = RuleEngine.color(cval, p, activeColor);
            }
            Float sz = ruleLyrics.has("size", "textsize", "fontsize") ? RuleEngine.number(ruleLyrics.get("size", "textsize", "fontsize"), s.lyricSize) : null;
            if (sz != null) {
                c.paint.setTextSize(ColorUtils.clamp(sz, 8f, 48f) * view.getResources().getDisplayMetrics().scaledDensity);
            }
            String fam = ruleLyrics.get("font", "fontfamily");
            if (fam != null && !fam.equalsIgnoreCase(s.fontFamily)) c.paint.setTypeface(FontManager.get(view.getContext(), fam.toLowerCase(java.util.Locale.US), s.fontWeight));
            String wt = ruleLyrics.get("weight", "fontweight");
            if (wt != null) c.paint.setTypeface(FontManager.get(view.getContext(), s.fontFamily, Math.round(RuleEngine.number(wt, s.fontWeight))));
        }
        String anim = s.lyricAnimation;
        if (ruleActive != null) {
            String a = ruleActive.get("animation");
            if (a != null) anim = a.toLowerCase(java.util.Locale.US);
        }
        if (ruleLyrics != null) {
            String a = ruleLyrics.get("animation");
            if (a != null) anim = a.toLowerCase(java.util.Locale.US);
        }
        boolean wordMode = s.wordSync && ("word".equals(anim) || "karaoke".equals(anim));

        int w = view.getWidth();
        int h = view.getHeight();
        int padL = view.getPaddingLeft();
        int contentW = c.width;
        float density = view.getResources().getDisplayMetrics().density;
        float lineGapPx = s.lyricLineSpacing * density;
        int spacingAdd = Math.max(0, Math.round(s.lyricLineSpacing * 0.35f * density));

        canvas.save();
        // Clip to view bounds/padding.
        canvas.clipRect(view.getPaddingLeft(), view.getPaddingTop(),
                w - view.getPaddingRight(), h - view.getPaddingBottom());

        Aligned a = c.aligned;
        boolean own = a.ownLayout;
        boolean synced = a.song != null && a.song.synced;
        long pos = c.posMs;

        // Compute per-line vertical centers.
        float[] centers = new float[a.lines.length];
        float scrollOffset = 0f;
        if (!own) {
            try { scrollOffset = XposedHelpers.getFloatField(view, "e"); } catch (Throwable ignored) {}
            float lineSpace = 0f;
            try { lineSpace = XposedHelpers.getFloatField(view, "m"); } catch (Throwable ignored) {}
            float cumulative = 0f;
            float prevH = 0f;
            for (int i = 0; i < a.lines.length; i++) {
                float lh = uappLineHeight(view, c.cache, i, contentW);
                if (i > 0) cumulative += (lh + prevH) / 2f + lineSpace;
                centers[i] = h / 2f + cumulative - scrollOffset;
                prevH = lh;
            }
        } else if (!synced) {
            // Unsynced static lyrics: stack from top.
            float y = view.getPaddingTop() + 20f * density;
            for (int i = 0; i < a.lines.length; i++) {
                centers[i] = y + 12f * density;
                y += 36f * density + lineGapPx;
            }
        } else {
            // Auto-center active line with own layout heights.
            int active = c.activeIdx;
            float cumulative = 0f;
            float prevH = 0f;
            float[] sums = new float[a.lines.length];
            for (int i = 0; i < a.lines.length; i++) {
                String text = a.lines[i].text == null ? "" : a.lines[i].text;
                StaticLayout probe = getLayout(c.cache, "h|" + text + "|" + spacingAdd, text, c.paint, contentW, spacingAdd);
                float lh = probe.getHeight();
                if (i > 0) cumulative += (lh + prevH) / 2f + lineGapPx;
                sums[i] = cumulative;
                prevH = lh;
            }
            float target = active >= 0 && active < sums.length ? sums[active] : 0f;
            if (!s.animations) scrollOffset = target;
            else {
                String key = "scroll";
                Float old = c.cache.uappHeights.get(-999);
                float oldVal = old != null ? old : target;
                scrollOffset = oldVal + (target - oldVal) * 0.22f;
                c.cache.uappHeights.put(-999, scrollOffset);
            }
            for (int i = 0; i < a.lines.length; i++) {
                centers[i] = h / 2f + sums[i] - scrollOffset;
            }
        }

        int activeIdx = synced ? c.activeIdx : -1;
        long now = SystemClock.uptimeMillis();
        float pulse = 0.5f + 0.5f * (float) Math.sin((now % 4000L) / 4000f * Math.PI * 2f);

        for (int i = 0; i < a.lines.length; i++) {
            LrcParser.Line line = a.lines[i];
            if (line == null) continue;
            String text = line.text == null ? "" : line.text;
            if (text.isEmpty()) continue;
            float cy = centers[i];
            // Build layouts to know actual height.
            float lineTopGuess = cy - 18f * density;
            if (lineTopGuess > h + 80 * density || cy < -80 * density) continue;

            if (i == activeIdx && synced && s.wordSync && !line.words.isEmpty()) {
                drawActiveLine(view, canvas, c, line, text, cy, padL, contentW, activeColor, normalColor,
                        anim, wordMode, pos, pulse, density, spacingAdd, p, s, ruleCard);
            } else {
                int col = (i == activeIdx && synced) ? activeColor : normalColor;
                if (i == activeIdx && synced && ruleActive != null) {
                    col = RuleEngine.color(ruleActive.get("color", "textcolor"), p, col);
                }
                c.paint.setColor(col);
                String key = "n|" + text + "|" + col + "|" + spacingAdd;
                StaticLayout layout = getLayout(c.cache, key, text, c.paint, contentW, spacingAdd);
                // Keep active line readable even when word sync is off.
                float top = cy - layout.getHeight() / 2f;
                canvas.save();
                canvas.translate(padL, top);
                layout.draw(canvas);
                canvas.restore();
            }
        }
        canvas.restore();
    }

    private static void drawActiveLine(View view, Canvas canvas, Contents c, LrcParser.Line line, String text,
                                       float cy, int padL, int contentW, int activeColor, int normalColor,
                                       String anim, boolean wordMode, long pos, float pulse, float density,
                                       int spacingAdd, ThemePalette p, UiSettings s, RuleEngine.Rule ruleCard) {
        // Determine word state.
        int currentWord = -1;
        float currentProgress = 0f;
        int wordsCount = line.words.size();
        if (pos >= line.endMs) {
            currentWord = wordsCount; // all done
            currentProgress = 1f;
        } else if (pos >= line.timeMs) {
            for (int i = 0; i < wordsCount; i++) {
                LrcParser.Word w = line.words.get(i);
                if (pos >= w.endMs) continue;
                if (pos >= w.startMs) {
                    currentWord = i;
                    currentProgress = ColorUtils.clamp((pos - w.startMs) / (float) Math.max(1, w.endMs - w.startMs), 0f, 1f);
                } else {
                    currentWord = i;
                    currentProgress = 0f;
                }
                break;
            }
        }

        boolean useWords = wordMode && currentWord >= 0;
        // Base layout: fully sung previous words coloured active; rest normal.
        SpannableString baseSpan = new SpannableString(text);
        int prevCount = currentWord < 0 ? 0 : Math.min(currentWord, wordsCount);
        if (currentWord == wordsCount) prevCount = wordsCount;
        // If currentWord == -1 (before line start) nothing highlighted.
        if (currentWord > 0) {
            for (int i = 0; i < prevCount; i++) {
                LrcParser.Word w = line.words.get(i);
                if (w.startChar >= 0 && w.endChar <= text.length() && w.endChar > w.startChar) {
                    baseSpan.setSpan(new ForegroundColorSpan(activeColor), w.startChar, w.endChar,
                            SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        if (currentWord >= wordsCount) {
            // Whole line active.
            baseSpan.setSpan(new ForegroundColorSpan(activeColor), 0, text.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        String baseKey = "a|" + text + "|" + activeColor + "|" + normalColor + "|" + prevCount + "|" + currentWord + "|" + spacingAdd;
        // Layout with spans: getLayout uses TextPaint color normalColor; spans override active words.
        c.paint.setColor(normalColor);
        StaticLayout baseLayout = getLayout(c.cache, baseKey, baseSpan, c.paint, contentW, spacingAdd);
        float layoutH = baseLayout.getHeight();
        float top = cy - layoutH / 2f;

        // Subtle glass pill / glow behind active line.
        if (s.glassStyle != null && !"none".equals(s.glassStyle) || "glow".equals(anim) || "karaoke".equals(anim)) {
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            float stroke = Math.max(1f, density * 0.8f);
            float radius = Math.min(24f * density, s.cornerLyrics * density * 0.5f);
            float padX = 8f * density;
            float padY = 7f * density;
            RectF rect = new RectF(padL + 4f * density, top - padY, padL + contentW - 4f * density, top + layoutH + padY);
            int glowAlpha = "glow".equals(anim) ? Math.round((0.10f + 0.06f * pulse) * 255f)
                    : ("karaoke".equals(anim) ? Math.round((0.08f + 0.04f * pulse) * 255f) : Math.round(0.06f * 255f));
            int fill = ColorUtils.alpha(activeColor, glowAlpha / 255f);
            if ("aero".equals(s.glassStyle)) fill = ColorUtils.alpha(Color.WHITE, (glowAlpha + 10) / 255f);
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(fill);
            canvas.drawRoundRect(rect, radius, radius, bg);
            bg.setStyle(Paint.Style.STROKE);
            bg.setStrokeWidth(stroke);
            bg.setColor(ColorUtils.alpha(activeColor, 0.18f + 0.06f * pulse));
            canvas.drawRoundRect(rect, radius, radius, bg);
        }

        if (!useWords) {
            // Line-level active rendering (glow/fade/none or no wordSync).
            SpannableString activeSpan = new SpannableString(text);
            activeSpan.setSpan(new ForegroundColorSpan(activeColor), 0, text.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
            int alpha = 255;
            if ("fade".equals(anim) && line.endMs > line.timeMs) {
                float frac = ColorUtils.clamp((pos - line.timeMs) / (float) Math.max(1, line.endMs - line.timeMs), 0f, 1f);
                alpha = Math.round(alpha * (0.55f + 0.45f * Math.min(1f, frac * 4f)));
            }
            activeSpan.setSpan(new ForegroundColorSpan(ColorUtils.alpha(activeColor, alpha / 255f)), 0, text.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
            int activeP = ColorUtils.alpha(activeColor, alpha / 255f);
            String key = "act|" + text + "|" + activeP + "|" + spacingAdd;
            c.paint.setColor(activeP);
            StaticLayout activeLayout = getLayout(c.cache, key, text, c.paint, contentW, spacingAdd);
            canvas.save();
            canvas.translate(padL, top);
            activeLayout.draw(canvas);
            canvas.restore();
        } else {
            canvas.save();
            canvas.translate(padL, top);
            baseLayout.draw(canvas);
            canvas.restore();
            // Partial highlight of the current word.
            if (currentWord < wordsCount && currentWord >= 0 && currentProgress > 0f && currentProgress < 1f) {
                LrcParser.Word w = line.words.get(currentWord);
                SpannableString hiSpan = new SpannableString(text);
                for (int i = 0; i <= currentWord && i < wordsCount; i++) {
                    LrcParser.Word sw = line.words.get(i);
                    if (sw.startChar >= 0 && sw.endChar <= text.length() && sw.endChar > sw.startChar) {
                        hiSpan.setSpan(new ForegroundColorSpan(activeColor), sw.startChar, sw.endChar,
                                SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                String hiKey = "hi|" + text + "|" + activeColor + "|" + currentWord + "|" + spacingAdd;
                c.paint.setColor(normalColor);
                StaticLayout hiLayout = getLayout(c.cache, hiKey, hiSpan, c.paint, contentW, spacingAdd);
                int lineNo = hiLayout.getLineForOffset(Math.min(w.startChar, text.length() - 1));
                int endOff = Math.min(Math.max(w.endChar, w.startChar + 1), text.length());
                int endLine = hiLayout.getLineForOffset(Math.max(0, endOff - 1));
                float x1 = hiLayout.getPrimaryHorizontal(w.startChar);
                float x2 = endLine == lineNo ? hiLayout.getPrimaryHorizontal(Math.min(endOff, text.length())) : hiLayout.getLineRight(lineNo);
                if (x2 < x1) { float tmp = x1; x1 = x2; x2 = tmp; }
                float y1 = hiLayout.getLineTop(lineNo);
                float y2 = hiLayout.getLineBottom(lineNo);
                float clipRight = x1 + (x2 - x1) * currentProgress;
                canvas.save();
                canvas.translate(padL, top);
                canvas.clipRect(x1 - 2f, y1 - 2f, clipRight + 2f, y2 + 2f);
                hiLayout.draw(canvas);
                canvas.restore();
            } else if (currentWord == 0 && currentProgress <= 0f) {
                // Before first word starts: base layout already drawn.
            }
            // Soft glow on the active word text.
            if (currentWord >= 0 && currentWord < wordsCount && ("word".equals(anim) || "karaoke".equals(anim))) {
                LrcParser.Word w = line.words.get(currentWord);
                if (w.startChar >= 0 && w.endChar <= text.length()) {
                    Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
                    glow.setColor(ColorUtils.alpha(activeColor, 0.25f));
                    glow.setShadowLayer(8f * density, 0f, 0f, ColorUtils.alpha(activeColor, 0.7f));
                    // glow point under current word (cheap visual cue without re-layout).
                    // The actual text already has a subtle glow via the glass pill.
                }
            }
            // Progress underline for the line (Spotify-like micro detail).
            float frac = line.endMs > line.timeMs ? ColorUtils.clamp((pos - line.timeMs) / (float) (line.endMs - line.timeMs), 0f, 1f) : 0f;
            Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
            float barW = Math.min(contentW * 0.26f, 96f * density);
            float barH = Math.max(2f, 3f * density);
            float bx = padL + (contentW - barW) / 2f;
            float by = top + layoutH + 7f * density;
            bar.setColor(ColorUtils.alpha(p.onSurface, 0.12f));
            canvas.drawRoundRect(new RectF(bx, by, bx + barW, by + barH), barH, barH, bar);
            bar.setColor(activeColor);
            canvas.drawRoundRect(new RectF(bx, by, bx + barW * frac, by + barH), barH, barH, bar);
        }
    }

    private static float uappLineHeight(View view, RenderCache cache, int index, int width) {
        Float cached = cache.uappHeights.get(index);
        if (cached != null) return cached;
        try {
            Object h = XposedHelpers.callMethod(view, "b", index);
            if (h instanceof Number) {
                float v = ((Number) h).floatValue();
                cache.uappHeights.put(index, v);
                return v;
            }
        } catch (Throwable ignored) {}
        return 48f;
    }

    private static StaticLayout getLayout(RenderCache cache, String key, CharSequence text,
                                          TextPaint paint, int width, int spacingAdd) {
        StaticLayout layout = cache.layouts.get(key);
        if (layout != null) return layout;
        if (cache.layouts.size() > 320) cache.layouts.clear();
        if (width <= 0) width = 1;
        try {
            layout = new StaticLayout(text, paint, width, Layout.Alignment.ALIGN_CENTER, 1.0f, spacingAdd, false);
        } catch (Throwable t) {
            layout = new StaticLayout(text, paint, width, Layout.Alignment.ALIGN_CENTER, 1.0f, 0f, false);
        }
        cache.layouts.put(key, layout);
        return layout;
    }

    private static String stripTags(String s) {
        if (s == null) return "";
        return s.replaceAll("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>", "").trim();
    }

    private static void log(String msg) {
        try { android.util.Log.d("AuroraUI", msg); } catch (Throwable ignored) {}
    }
}
