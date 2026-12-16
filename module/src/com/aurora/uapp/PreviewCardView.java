package com.aurora.uapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Interactive preview of the player UI drawn entirely on a Canvas. */
public class PreviewCardView extends View {
    private UiSettings settings = new UiSettings();
    private ThemePalette palette;
    private Bitmap blurredCover;
    private long start = SystemClock.uptimeMillis();
    private long lastTick;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private long animStart;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow()) return;
            long now = SystemClock.uptimeMillis();
            if (settings.animations && isShown() && now - lastTick >= 33) {
                lastTick = now;
                invalidate();
            }
            postOnAnimation(this);
        }
    };

    public PreviewCardView(Context context) {
        super(context);
        setWillNotDraw(false);
        setContentDescription("Vista previa en vivo del reproductor con el tema Aurora");
        animStart = SystemClock.uptimeMillis();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postOnAnimation(ticker);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    public void setPreview(UiSettings s, ThemePalette p, Bitmap blurredCover) {
        this.settings = s;
        this.palette = p;
        this.blurredCover = blurredCover;
        invalidate();
    }

    private static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (palette == null) return;
        ThemePalette p = palette;
        UiSettings s = settings;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        float time = s.animations ? ((SystemClock.uptimeMillis() - animStart) / 1000f) : 3.4f;

        float radius = dp(getContext(), ColorUtils.clamp(s.cornerCards + 4, 22, 36));
        path.reset();
        path.addRoundRect(new RectF(0, 0, w, h), radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(path);

        BackdropView.renderBackdrop(canvas, (int) w, (int) h, p, blurredCover,
                s.blurEnabled && blurredCover != null, s.blurStrength,
                s.particlesEnabled, s.particleDensity, time);

        // Subtle readability veil for the lower half.
        paint.setShader(new LinearGradient(0, h * 0.45f, 0, h,
                new int[]{ColorUtils.alpha(p.bgMid, 0f), ColorUtils.alpha(p.bgBottom, p.dark ? 0.58f : 0.42f)},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        float px = w * 0.055f;
        // Header label.
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 700));
        paint.setTextSize(w * 0.029f);
        paint.setLetterSpacing(0.14f);
        paint.setColor(p.primary);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("AHORA SUENA", px, h * 0.058f, paint);
        paint.setLetterSpacing(0f);
        paint.setColor(p.onSurfaceVariant);
        for (int i = 0; i < 3; i++) canvas.drawCircle(w - px - (2 - i) * w * 0.026f, h * 0.050f, w * 0.0075f, paint);

        // Album artwork.
        float artSide = w * 0.38f;
        float artLeft = (w - artSide) / 2f;
        float artTop = h * 0.078f;
        float artRadius = dp(getContext(), s.cornerAlbum) * 0.56f;
        RectF art = new RectF(artLeft, artTop, artLeft + artSide, artTop + artSide);
        // soft shadow
        paint.setColor(0x55000000);
        paint.setShadowLayer(18f, 0, 10f, 0x66000000);
        path.reset(); path.addRoundRect(new RectF(art.left + 2, art.top + 12, art.right + 2, art.bottom + 12), artRadius, artRadius, Path.Direction.CW);
        canvas.drawPath(path, paint);
        paint.clearShadowLayer();
        canvas.save();
        path.reset(); path.addRoundRect(art, artRadius, artRadius, Path.Direction.CW);
        canvas.clipPath(path);
        drawCoverArt(canvas, art);
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, w * 0.0015f));
        paint.setColor(ColorUtils.alpha(p.onSurface, 0.14f));
        canvas.drawRoundRect(art, artRadius, artRadius, paint);
        paint.setStyle(Paint.Style.FILL);

        // Action pills (add, like, lyrics, more).
        float actionY = art.bottom + h * 0.030f;
        float pillH = w * 0.060f, pillW = w * 0.118f, pillGap = w * 0.016f;
        float totalPill = pillW * 4 + pillGap * 3;
        float pillX = (w - totalPill) / 2f;
        float pillR = pillH / 2f;
        for (int i = 0; i < 4; i++) {
            RectF pill = new RectF(pillX + i * (pillW + pillGap), actionY - pillH / 2f, pillX + i * (pillW + pillGap) + pillW, actionY + pillH / 2f);
            paint.setColor(p.dark ? ColorUtils.alpha(p.surfaceContainerHigh, 0.62f) : ColorUtils.alpha(0xFFFFFFFF, 0.55f));
            canvas.drawRoundRect(pill, pillR, pillR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, density * 0.55f));
            paint.setColor(ColorUtils.alpha(p.onSurface, 0.24f));
            canvas.drawRoundRect(pill, pillR, pillR, paint);
            paint.setStyle(Paint.Style.FILL);
            float cx = pill.centerX(), cy = pill.centerY(), is = pillH * 0.34f;
            if (i == 0) drawPlusIcon(canvas, cx, cy, is, p.onSurface, density);
            else if (i == 1) drawHeartIcon(canvas, cx, cy, is, p.onSurface, density);
            else if (i == 2) drawLyricsIcon(canvas, cx, cy, is, p.onSurface, density);
            else drawMoreIcon(canvas, cx, cy, is, p.onSurface, density);
        }

        // Title + subtitle.
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 700));
        paint.setTextSize(w * 0.047f);
        paint.setColor(p.onSurface);
        float titleY = actionY + h * 0.072f;
        canvas.drawText("Aurora Nights", w / 2f, titleY, paint);
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 500));
        paint.setTextSize(w * 0.029f);
        paint.setColor(p.onSurfaceVariant);
        canvas.drawText("Aurora · Now Playing", w / 2f, titleY + h * 0.031f, paint);

        // Lyrics glass card.
        float lyricTop = titleY + h * 0.054f;
        float lyricH = h * 0.132f;
        RectF lyricRect = new RectF(px, lyricTop, w - px, lyricTop + lyricH);
        float cardRadius = Math.max(dp(getContext(), 8), dp(getContext(), s.cornerCards) * 0.52f);
        paint.setColor(p.dark ? ColorUtils.alpha(p.surface, 0.58f) : ColorUtils.alpha(0xFFFFFFFF, 0.58f));
        canvas.drawRoundRect(lyricRect, cardRadius, cardRadius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density * 0.5f));
        paint.setColor(ColorUtils.alpha(p.onSurface, 0.10f));
        canvas.drawRoundRect(lyricRect, cardRadius, cardRadius, paint);
        paint.setStyle(Paint.Style.FILL);

        float lcx = w / 2f;
        float prevY = lyricTop + lyricH * 0.30f;
        float actY = lyricTop + lyricH * 0.68f;
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 500));
        paint.setTextSize(w * 0.027f);
        paint.setColor(ColorUtils.alpha(p.onSurfaceVariant, 0.62f));
        canvas.drawText("Luces de neón sobre la ciudad", lcx, prevY, paint);

        String activeLine = "Y el cielo empieza a girar";
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 700));
        paint.setTextSize(w * 0.033f);
        float textW = paint.measureText(activeLine);
        float actTextLeft = lcx - textW / 2f, actTextRight = lcx + textW / 2f;
        if ("glow".equals(s.lyricEffect) || "karaoke".equals(s.lyricEffect)) {
            float gx0 = actTextLeft - w * 0.05f, gx1 = actTextRight + w * 0.05f;
            float gy0 = actY - w * 0.042f, gy1 = actY + w * 0.020f;
            if ("glow".equals(s.lyricEffect)) {
                float pulse = 0.24f + 0.08f * (float) Math.sin(time * 2f);
                paint.setShader(new LinearGradient(gx0, 0, gx1, 0,
                        new int[]{ColorUtils.alpha(p.primary, 0), ColorUtils.alpha(p.primary, pulse),
                                ColorUtils.alpha(p.tertiary, pulse * 0.8f), ColorUtils.alpha(p.primary, 0)},
                        new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(new RectF(gx0, gy0, gx1, gy1), 40f, 40f, paint);
                paint.setShader(null);
            } else {
                float pos = (time % 2.8f) / 2.8f;
                float band = (gx1 - gx0) * 0.34f;
                float sx = gx0 - band + (gx1 - gx0 + band * 2f) * pos;
                paint.setShader(new LinearGradient(sx, 0, sx + band, 0,
                        new int[]{ColorUtils.alpha(p.primary, 0), ColorUtils.alpha(p.primary, 0.30f),
                                ColorUtils.alpha(p.tertiary, 0.16f), ColorUtils.alpha(p.primary, 0)},
                        new float[]{0f, 0.42f, 0.7f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(new RectF(gx0, gy0, gx1, gy1), 40f, 40f, paint);
                paint.setShader(null);
            }
        }
        paint.setColor(p.primary);
        canvas.drawText(activeLine, lcx, actY, paint);
        if ("glow".equals(s.lyricEffect) || "karaoke".equals(s.lyricEffect)) {
            float uy = actY + w * 0.034f;
            float half = w * 0.085f;
            paint.setColor(ColorUtils.alpha(p.onSurface, 0.12f));
            canvas.drawRoundRect(new RectF(lcx - half, uy - 2.2f, lcx + half, uy + 2.2f), 3f, 3f, paint);
            float frac = "karaoke".equals(s.lyricEffect) ? (0.15f + 0.85f * ((time % 3.4f) / 3.4f)) : 1f;
            paint.setColor(p.primary);
            canvas.drawRoundRect(new RectF(lcx - half, uy - 2.2f, lcx - half + 2f * half * frac, uy + 2.2f), 3f, 3f, paint);
            paint.setColor(p.tertiary);
            canvas.drawCircle(lcx - half + 2f * half * frac, uy, 4.2f, paint);
        }

        // Progress bar + timestamps.
        float barY = lyricTop + lyricH + h * 0.026f;
        float trackL = px + w * 0.03f, trackR = w - px - w * 0.03f;
        paint.setColor(ColorUtils.alpha(p.onSurface, 0.18f));
        canvas.drawRoundRect(new RectF(trackL, barY - 2.2f, trackR, barY + 2.2f), 3f, 3f, paint);
        float prog = 0.62f;
        float projX = trackL + (trackR - trackL) * prog;
        paint.setColor(p.primary);
        canvas.drawRoundRect(new RectF(trackL, barY - 2.2f, projX, barY + 2.2f), 3f, 3f, paint);
        canvas.drawCircle(projX, barY, w * 0.0155f, paint);
        paint.setTypeface(FontManager.get(getContext(), s.fontFamily, 500));
        paint.setTextSize(w * 0.024f);
        paint.setColor(p.onSurfaceVariant);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("1:48", trackL, barY + h * 0.029f, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("2:54", trackR, barY + h * 0.029f, paint);

        // Transport controls.
        float transY = barY + h * 0.088f;
        float sideR = w * 0.045f;
        float playR = w * 0.068f;
        int sideGlass = p.dark ? ColorUtils.alpha(p.surfaceContainerHigh, 0.66f) : ColorUtils.alpha(0xFFFFFFFF, 0.60f);
        float[] sideCx = {w * 0.19f, w * 0.34f, w * 0.66f, w * 0.81f};
        for (int i = 0; i < 4; i++) {
            paint.setColor(sideGlass);
            canvas.drawCircle(sideCx[i], transY, sideR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, density * 0.55f));
            paint.setColor(ColorUtils.alpha(p.onSurface, 0.20f));
            canvas.drawCircle(sideCx[i], transY, sideR, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        drawRepeatIcon(canvas, sideCx[0], transY, sideR * 0.46f, p.onSurfaceVariant, density);
        drawPrevIcon(canvas, sideCx[1], transY, sideR * 0.50f, p.onSurface, density);
        drawNextIcon(canvas, sideCx[2], transY, sideR * 0.50f, p.onSurface, density);
        drawShuffleIcon(canvas, sideCx[3], transY, sideR * 0.46f, p.onSurfaceVariant, density);
        // Play button.
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(p.primary);
        canvas.drawCircle(w * 0.5f, transY, playR, paint);
        paint.setColor(p.onPrimary);
        path.reset();
        float tri = playR * 0.42f;
        path.moveTo(w * 0.5f - tri * 0.55f, transY - tri);
        path.lineTo(w * 0.5f + tri * 0.95f, transY);
        path.lineTo(w * 0.5f - tri * 0.55f, transY + tri);
        path.close();
        canvas.drawPath(path, paint);

        // Mini bottom navigation drawn according to the selected configuration.
        if (!"hidden".equals(s.navStyle)) {
            float scale = 0.48f;
            float navH = dp(getContext(), s.navHeight) * scale;
            if (s.navLabels) navH = Math.max(navH, dp(getContext(), 58) * scale);
            float bottomPad = h * 0.014f;
            float navTop = h - bottomPad - navH;
            boolean classic = "classic".equals(s.navStyle);
            boolean capsule = "capsule".equals(s.navStyle);
            float side = classic ? 0f : (capsule ? w * 0.10f : w * 0.048f);
            RectF nav = new RectF(side, navTop, w - side, navTop + navH);
            float navR = Math.min(dp(getContext(), s.cornerNav) * scale, navH / 2f);
            float opacity = ColorUtils.clamp(s.navOpacity / 100f, 0.25f, 1f);
            int navFill = classic ? ColorUtils.setAlpha(ColorUtils.mix(p.surfaceContainer, p.surface, 0.4f), Math.round(255 * Math.max(0.55f, opacity)))
                    : ColorUtils.setAlpha(p.surfaceContainerHigh, Math.round(255 * opacity));
            paint.setColor(navFill);
            if (classic) {
                path.reset();
                path.addRoundRect(new RectF(nav.left, nav.top - 40f, nav.right + 40f, nav.bottom + 40f), navR, navR, Path.Direction.CW);
                canvas.save();
                canvas.clipRect(nav);
                canvas.drawPath(path, paint);
                canvas.restore();
            } else {
                canvas.drawRoundRect(nav, navR, navR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, density * 0.5f));
                paint.setColor(ColorUtils.alpha(p.outline, 0.42f));
                canvas.drawRoundRect(nav, navR, navR, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            int[] iconTypes = {0, 1, 2, 3, 4};
            String[] labels = {"Inicio", "Cola", "Buscar", "Volumen", "Ajustes"};
            float cellW = nav.width() / 5f;
            float iconSize = Math.min(navH * 0.22f, w * 0.035f);
            for (int i = 0; i < 5; i++) {
                float cx = nav.left + cellW * (i + 0.5f);
                float iconCy = s.navLabels ? (nav.top + navH * 0.38f) : nav.centerY();
                drawNavIcon(canvas, iconTypes[i], cx, iconCy, iconSize, i == 0 ? p.primary : p.onSurfaceVariant, density);
                if (s.navLabels) {
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTypeface(FontManager.get(getContext(), s.fontFamily, i == 0 ? 700 : 500));
                    paint.setTextSize(Math.min(navH * 0.16f, w * 0.029f));
                    paint.setColor(i == 0 ? p.primary : p.onSurfaceVariant);
                    canvas.drawText(labels[i], cx, nav.bottom - navH * 0.10f, paint);
                }
            }
        }

        canvas.restoreToCount(save);

        // Outer card outline + top highlight.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, density));
        paint.setColor(ColorUtils.alpha(p.outline, 0.36f));
        canvas.drawRoundRect(new RectF(0.6f, 0.6f, w - 0.6f, h - 0.6f), radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    // ---------------------------------------------------------------------------------------------
    // Demo album cover
    // ---------------------------------------------------------------------------------------------

    /** Creates a small software bitmap of the synthetic cover for the blurred backdrop. */
    public static Bitmap makeCoverBitmap(Context ctx) {
        int size = 256;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        drawCoverArt(c, new RectF(0, 0, size, size));
        return bmp;
    }

    private static void drawCoverArt(Canvas canvas, RectF r) {
        float w = r.width(), h = r.height();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                new int[]{0xFF24143F, 0xFF3B1F6B, 0xFF141026}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(r, p);
        // Stars / tiny dots.
        p.setShader(null);
        long seed = 7;
        for (int i = 0; i < 26; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float x = r.left + (float) (((seed >>> 33) & 0xFFFF) / 65535f) * w;
            float y = r.top + (float) (((seed >>> 17) & 0xFFFF) / 65535f) * h * 0.55f;
            p.setColor(ColorUtils.alpha(0xFFFFFFFF, 0.25f + (i % 4) * 0.12f));
            canvas.drawCircle(x, y, Math.max(1f, w * (0.004f + (i % 3) * 0.002f)), p);
        }
        // Glow.
        float cx = r.left + w * 0.63f, cy = r.top + h * 0.40f;
        p.setShader(new RadialGradient(cx, cy, w * 0.55f,
                new int[]{0xE6FF9B6B, 0x997A5CFF, 0x003B1F6B}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, w * 0.55f, p);
        p.setShader(null);
        // Sun.
        p.setColor(0xFFFFD08A);
        canvas.drawCircle(cx, cy, w * 0.145f, p);
        p.setColor(ColorUtils.alpha(0xFFFF7A59, 0.75f));
        canvas.drawCircle(cx - w * 0.045f, cy - h * 0.025f, w * 0.115f, p);
        // Floating orb ring.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w * 0.012f);
        p.setColor(0x88FFE0B8);
        canvas.save();
        canvas.rotate(-18f, cx, cy);
        canvas.drawOval(new RectF(cx - w * 0.33f, cy - w * 0.085f, cx + w * 0.33f, cy + w * 0.085f), p);
        canvas.restore();
        p.setStyle(Paint.Style.FILL);
        // Layered hills.
        p.setColor(0xFF4C2A88);
        Path hill = new Path();
        hill.moveTo(r.left, r.bottom);
        hill.lineTo(r.left, r.top + h * 0.72f);
        hill.cubicTo(r.left + w * 0.25f, r.top + h * 0.58f, r.left + w * 0.36f, r.top + h * 0.78f, r.left + w * 0.55f, r.top + h * 0.68f);
        hill.cubicTo(r.left + w * 0.75f, r.top + h * 0.58f, r.left + w * 0.85f, r.top + h * 0.78f, r.right, r.top + h * 0.66f);
        hill.lineTo(r.right, r.bottom);
        hill.close();
        canvas.drawPath(hill, p);
        p.setColor(0xFF1B1138);
        Path hill2 = new Path();
        hill2.moveTo(r.left, r.bottom);
        hill2.lineTo(r.left, r.top + h * 0.84f);
        hill2.cubicTo(r.left + w * 0.22f, r.top + h * 0.72f, r.left + w * 0.38f, r.top + h * 0.92f, r.left + w * 0.58f, r.top + h * 0.82f);
        hill2.cubicTo(r.left + w * 0.78f, r.top + h * 0.72f, r.left + w * 0.88f, r.top + h * 0.90f, r.right, r.top + h * 0.80f);
        hill2.lineTo(r.right, r.bottom);
        hill2.close();
        canvas.drawPath(hill2, p);
        // Aurora ribbon.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w * 0.022f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 2; i++) {
            p.setColor(i == 0 ? 0xAAFF8A5B : 0x997A5CFF);
            Path rib = new Path();
            float yy = r.top + h * (0.26f + i * 0.07f);
            rib.moveTo(r.left + w * 0.08f, yy + h * 0.08f);
            rib.cubicTo(r.left + w * 0.28f, yy - h * 0.11f, r.left + w * 0.44f, yy + h * 0.08f, r.left + w * 0.38f, yy + h * 0.02f);
            canvas.drawPath(rib, p);
        }
        p.setStyle(Paint.Style.FILL);
        // Title on the cover.
        p.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(w * 0.13f);
        p.setLetterSpacing(0.18f);
        p.setColor(0xFFFDF4E7);
        canvas.drawText("AURORA", r.centerX(), r.bottom - h * 0.115f, p);
        p.setLetterSpacing(0f);
        p.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        p.setTextSize(w * 0.045f);
        p.setColor(ColorUtils.alpha(0xFFFDF4E7, 0.72f));
        canvas.drawText("N O C T U R N O", r.centerX(), r.bottom - h * 0.062f, p);
    }

    // ---------------------------------------------------------------------------------------------
    // Vector-ish icons
    // ---------------------------------------------------------------------------------------------

    private void drawPlusIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        stroke(c, color, d * 0.9f);
        c.drawLine(cx - s, cy, cx + s, cy, paint);
        c.drawLine(cx, cy - s, cx, cy + s, paint);
        c.drawLine(cx - s, cy - s * 0.55f, cx - s * 0.35f, cy - s * 0.55f, paint);
    }

    private void drawHeartIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        Path p = new Path();
        p.moveTo(cx, cy + s * 0.9f);
        p.cubicTo(cx - s * 1.5f, cy - s * 0.1f, cx - s * 0.7f, cy - s * 1.15f, cx, cy - s * 0.35f);
        p.cubicTo(cx + s * 0.7f, cy - s * 1.15f, cx + s * 1.5f, cy - s * 0.1f, cx, cy + s * 0.9f);
        p.close();
        stroke(c, color, d * 0.95f);
        c.drawPath(p, paint);
    }

    private void drawLyricsIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        stroke(c, color, d * 0.9f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx - s, cy - s * 0.55f, cx + s, cy - s * 0.55f, paint);
        c.drawLine(cx - s, cy, cx + s * 0.45f, cy, paint);
        c.drawLine(cx - s, cy + s * 0.55f, cx + s * 0.7f, cy + s * 0.55f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawMoreIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(cx, cy - s * 0.8f, s * 0.24f, paint);
        c.drawCircle(cx, cy, s * 0.24f, paint);
        c.drawCircle(cx, cy + s * 0.8f, s * 0.24f, paint);
    }

    private void drawPrevIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        Path p = new Path();
        p.moveTo(cx + s * 0.85f, cy - s); p.lineTo(cx + s * 0.85f, cy + s); p.lineTo(cx - s * 0.55f, cy); p.close();
        c.drawPath(p, paint);
        float barW = Math.max(2f, s * 0.28f);
        c.drawRoundRect(new RectF(cx - s * 1.05f, cy - s, cx - s * 1.05f + barW, cy + s), barW / 2f, barW / 2f, paint);
    }

    private void drawNextIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        Path p = new Path();
        p.moveTo(cx - s * 0.85f, cy - s); p.lineTo(cx - s * 0.85f, cy + s); p.lineTo(cx + s * 0.55f, cy); p.close();
        c.drawPath(p, paint);
        float barW = Math.max(2f, s * 0.28f);
        c.drawRoundRect(new RectF(cx + s * 1.05f - barW, cy - s, cx + s * 1.05f, cy + s), barW / 2f, barW / 2f, paint);
    }

    private void drawRepeatIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        stroke(c, color, d * 0.9f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx - s, cy - s * 0.55f, cx + s * 0.8f, cy - s * 0.55f, paint);
        c.drawLine(cx - s * 0.8f, cy + s * 0.55f, cx + s, cy + s * 0.55f, paint);
        c.drawLine(cx + s * 0.45f, cy - s, cx + s * 0.95f, cy - s * 0.55f, paint);
        c.drawLine(cx + s * 0.45f, cy - s * 0.1f, cx + s * 0.95f, cy - s * 0.55f, paint);
        c.drawLine(cx - s * 0.45f, cy + s, cx - s * 0.95f, cy + s * 0.55f, paint);
        c.drawLine(cx - s * 0.45f, cy + s * 0.1f, cx - s * 0.95f, cy + s * 0.55f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawShuffleIcon(Canvas c, float cx, float cy, float s, int color, float d) {
        stroke(c, color, d * 0.9f);
        c.drawLine(cx - s, cy - s * 0.6f, cx + s * 0.65f, cy + s * 0.6f, paint);
        c.drawLine(cx - s, cy + s * 0.6f, cx + s * 0.65f, cy - s * 0.6f, paint);
        c.drawLine(cx + s * 0.35f, cy - s * 0.95f, cx + s * 0.95f, cy - s * 0.6f, paint);
        c.drawLine(cx + s * 0.35f, cy - s * 0.25f, cx + s * 0.95f, cy - s * 0.6f, paint);
        c.drawLine(cx + s * 0.35f, cy + s * 0.95f, cx + s * 0.95f, cy + s * 0.6f, paint);
        c.drawLine(cx + s * 0.35f, cy + s * 0.25f, cx + s * 0.95f, cy + s * 0.6f, paint);
    }

    private void drawNavIcon(Canvas c, int type, float cx, float cy, float s, int color, float d) {
        stroke(c, color, d * 0.95f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (type == 0) { // home
            Path p = new Path();
            p.moveTo(cx - s, cy); p.lineTo(cx, cy - s * 0.9f); p.lineTo(cx + s, cy);
            p.moveTo(cx - s * 0.65f, cy - s * 0.15f); p.lineTo(cx - s * 0.65f, cy + s * 0.85f);
            p.lineTo(cx + s * 0.65f, cy + s * 0.85f); p.lineTo(cx + s * 0.65f, cy - s * 0.15f);
            c.drawPath(p, paint);
        } else if (type == 1) { // queue
            c.drawLine(cx - s, cy - s * 0.6f, cx + s * 0.3f, cy - s * 0.6f, paint);
            c.drawLine(cx - s, cy, cx + s * 0.1f, cy, paint);
            c.drawLine(cx - s, cy + s * 0.6f, cx + s * 0.1f, cy + s * 0.6f, paint);
            c.drawLine(cx + s * 0.6f, cy + s * 0.55f, cx + s * 0.6f, cy - s * 0.7f, paint);
            c.drawCircle(cx + s * 0.35f, cy + s * 0.6f, s * 0.25f, paint);
        } else if (type == 2) { // search
            c.drawCircle(cx - s * 0.15f, cy - s * 0.15f, s * 0.62f, paint);
            c.drawLine(cx + s * 0.32f, cy + s * 0.32f, cx + s * 0.9f, cy + s * 0.9f, paint);
        } else if (type == 3) { // bars
            paint.setStyle(Paint.Style.FILL);
            float bw = s * 0.32f;
            c.drawRoundRect(new RectF(cx - s * 0.85f, cy - s * 0.15f, cx - s * 0.85f + bw, cy + s * 0.86f), bw / 3f, bw / 3f, paint);
            c.drawRoundRect(new RectF(cx - bw / 2f, cy - s * 0.55f, cx + bw / 2f, cy + s * 0.86f), bw / 3f, bw / 3f, paint);
            c.drawRoundRect(new RectF(cx + s * 0.85f - bw, cy - s * 0.85f, cx + s * 0.85f, cy + s * 0.86f), bw / 3f, bw / 3f, paint);
        } else { // gear
            c.drawCircle(cx, cy, s * 0.42f, paint);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4.0;
                c.drawLine(cx + (float) Math.cos(a) * s * 0.68f, cy + (float) Math.sin(a) * s * 0.68f,
                        cx + (float) Math.cos(a) * s * 0.95f, cy + (float) Math.sin(a) * s * 0.95f, paint);
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private void stroke(Canvas c, int color, float width) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }
}
