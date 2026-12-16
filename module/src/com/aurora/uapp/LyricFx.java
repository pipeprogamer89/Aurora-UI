package com.aurora.uapp;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/** Extra light effects painted behind UAPP's lyrics. It never changes lyric timing or playback. */
public final class LyricFx {
    private LyricFx() {}

    public static void onDrawBefore(View view, Canvas canvas) {
        try {
            ThemeEngine engine = EngineManager.activeEngine();
            if (engine == null || canvas == null || view == null) return;
            UiSettings settings = engine.settings;
            ThemePalette palette = engine.palette;
            UappIds ids = engine.ids;
            if (settings == null || palette == null || ids == null || !settings.enabled) return;
            if ("off".equals(settings.lyricEffect)) return;
            if (ids.lyricsView != 0 && view.getId() != ids.lyricsView) return;

            Object linesObj = XposedHelpers.getObjectField(view, "a");
            if (!(linesObj instanceof List) || ((List<?>) linesObj).isEmpty()) return;
            int current = XposedHelpers.getIntField(view, "d");
            int count = ((List<?>) linesObj).size();
            if (current < 0 || current >= count) return;

            float offset = XposedHelpers.getFloatField(view, "e");
            float lineHeight = ((Number) XposedHelpers.callMethod(view, "b", current)).floatValue();
            float lineSum = ((Number) XposedHelpers.callMethod(view, "a", current)).floatValue();
            float h = view.getHeight();
            float w = view.getWidth();
            float center = h / 2f + lineSum - offset;
            float top = center - lineHeight / 2f;
            float bottom = center + lineHeight / 2f;
            if (bottom < -20f || top > h + 20f || w <= 0f) return;

            float density = view.getResources().getDisplayMetrics().density;
            float time = (SystemClock.uptimeMillis() % 60000L) / 1000f;
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);

            float padV = 7f * density;
            float side = 4f * density;
            float radius = 20f * density;
            RectF rect = new RectF(side, top - padV, w - side, bottom + padV);

            if ("glow".equals(settings.lyricEffect)) {
                float pulse = 0.16f + 0.08f * (float) Math.sin(time * 2.0f);
                LinearGradient shader = new LinearGradient(rect.left, rect.top, rect.right, rect.top,
                        new int[]{ColorUtils.alpha(palette.primary, 0f),
                                ColorUtils.alpha(palette.primary, pulse),
                                ColorUtils.alpha(palette.tertiary, pulse * 0.85f),
                                ColorUtils.alpha(palette.primary, 0f)},
                        new float[]{0f, 0.30f, 0.70f, 1f}, Shader.TileMode.CLAMP);
                paint.setShader(shader);
                canvas.drawRoundRect(rect, radius, radius, paint);
                drawUnderline(canvas, paint, palette, w, bottom + padV * 0.55f, density, 0.45f + 0.12f * (float) Math.sin(time * 2.0f), false, time);
            } else { // karaoke
                float cycle = 2.8f;
                float pos = (time % cycle) / cycle;
                float band = w * 0.34f;
                float sx = -band + (w + band * 2f) * pos;
                LinearGradient sweep = new LinearGradient(sx, 0, sx + band, 0,
                        new int[]{ColorUtils.alpha(palette.primary, 0f),
                                ColorUtils.alpha(palette.primary, 0.26f),
                                ColorUtils.alpha(palette.tertiary, 0.14f),
                                ColorUtils.alpha(palette.primary, 0f)},
                        new float[]{0f, 0.42f, 0.70f, 1f}, Shader.TileMode.CLAMP);
                paint.setShader(sweep);
                canvas.drawRoundRect(rect, radius, radius, paint);
                drawUnderline(canvas, paint, palette, w, bottom + padV * 0.55f, density, 1f, true, time);
            }
        } catch (Throwable ignored) {}
    }

    private static void drawUnderline(Canvas canvas, Paint paint, ThemePalette p, float w, float y,
                                      float density, float alpha, boolean progress, float time) {
        float half = 42f * density;
        float cx = w / 2f;
        float stroke = 3f * density;
        paint.setShader(null);
        paint.setColor(ColorUtils.alpha(p.onSurface, 0.10f));
        RectF track = new RectF(cx - half, y - stroke / 2f, cx + half, y + stroke / 2f);
        canvas.drawRoundRect(track, stroke, stroke, paint);
        float fraction = progress ? (0.15f + 0.85f * ((time % 3.4f) / 3.4f)) : 1f;
        paint.setColor(ColorUtils.alpha(p.primary, alpha));
        RectF fill = new RectF(cx - half, y - stroke / 2f, cx - half + half * 2f * fraction, y + stroke / 2f);
        canvas.drawRoundRect(fill, stroke, stroke, paint);
        paint.setColor(ColorUtils.alpha(p.tertiary, alpha * 0.9f));
        float dotR = 2.2f * density;
        canvas.drawCircle(fill.right, y, dotR, paint);
    }
}
