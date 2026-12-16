package com.aurora.uapp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Ambient gradient + blurred cover + aurora blobs + particles, drawn behind UAPP's real UI. */
public class BackdropView extends View {
    private ThemePalette from, to, animCurrent;
    private ValueAnimator paletteAnim;
    private float blend = 1f;

    private Bitmap blurredCover;
    private boolean blurEnabled = true;
    private int blurStrength = 60;
    private boolean particlesEnabled = true;
    private int particleDensity = 40;
    private int particleSpeed = 100;
    private boolean motion = true;
    private final long startTime = SystemClock.uptimeMillis();
    private long lastInvalidate;

    private final Runnable ticker;

    public BackdropView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ticker = new Runnable() {
            @Override
            public void run() {
                if (!isAttachedToWindow()) return;
                long now = SystemClock.uptimeMillis();
                if (motion && now - lastInvalidate >= 32 && isShown()) {
                    lastInvalidate = now;
                    invalidate();
                }
                postOnAnimation(this);
            }
        };
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postOnAnimation(ticker);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        if (paletteAnim != null) paletteAnim.cancel();
        super.onDetachedFromWindow();
    }

    public void configure(ThemePalette palette, Bitmap cover, boolean blur, int strength,
                          boolean particles, int density, boolean animate, boolean motion) {
        this.blurEnabled = blur;
        this.blurStrength = ColorUtils.clamp(strength, 0, 100);
        this.particlesEnabled = particles;
        this.particleDensity = ColorUtils.clamp(density, 0, 100);
        this.motion = motion;
        setTheme(palette, animate);
        setCover(cover);
    }

    public void setTheme(ThemePalette palette, boolean animate) {
        if (palette == null) return;
        if (!animate || to == null) {
            if (paletteAnim != null) paletteAnim.cancel();
            from = to = palette;
            blend = 1f;
            animCurrent = palette;
            invalidate();
            return;
        }
        final ThemePalette start = ThemePalette.lerp(from, to, blend);
        from = start;
        to = palette;
        blend = 0f;
        if (paletteAnim != null) paletteAnim.cancel();
        paletteAnim = ValueAnimator.ofFloat(0f, 1f);
        paletteAnim.setDuration(620);
        paletteAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        paletteAnim.addUpdateListener(a -> {
            blend = (float) a.getAnimatedValue();
            animCurrent = ThemePalette.lerp(from, to, blend);
            invalidate();
        });
        paletteAnim.start();
    }

    public void setEffects(boolean blur, int strength, boolean particles, int density, boolean motion) {
        this.blurEnabled = blur;
        this.blurStrength = ColorUtils.clamp(strength, 0, 100);
        this.particlesEnabled = particles;
        this.particleDensity = ColorUtils.clamp(density, 0, 100);
        this.motion = motion;
        invalidate();
    }

    public void setParticleSpeed(int speed) {
        int v = ColorUtils.clamp(speed, 0, 200);
        if (v != particleSpeed) {
            particleSpeed = v;
            invalidate();
        }
    }

    public void setCover(Bitmap cover) {
        if (cover == null) {
            blurredCover = null;
            invalidate();
            return;
        }
        Bitmap prepared = makeBlurredCover(cover, Math.max(30, blurStrength));
        if (prepared != null) {
            blurredCover = prepared;
            invalidate();
        }
    }

    private ThemePalette currentPalette() {
        if (animCurrent != null) return animCurrent;
        if (to != null) return to;
        return from;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        ThemePalette p = currentPalette();
        if (p == null) return;
        float t = motion ? (SystemClock.uptimeMillis() - startTime) / 1000f : 4.2f;
        renderBackdropSpeed(canvas, getWidth(), getHeight(), p, blurredCover,
                blurEnabled && blurredCover != null, blurStrength, particlesEnabled, particleDensity, t, particleSpeed / 100f);
    }

    // ---------------------------------------------------------------------------------------------
    // Static rendering helpers shared with the settings preview.
    // ---------------------------------------------------------------------------------------------

    public static void renderBackdrop(Canvas canvas, int w, int h, ThemePalette p, Bitmap cover,
                                      boolean blur, int strength, boolean particles, int density, float time) {
        renderBackdropSpeed(canvas, w, h, p, cover, blur, strength, particles, density, time, 1f);
    }

    public static void renderBackdropSpeed(Canvas canvas, int w, int h, ThemePalette p, Bitmap cover,
                                      boolean blur, int strength, boolean particles, int density, float time, float speedScale) {
        if (w <= 0 || h <= 0 || p == null) return;
        int save = canvas.save();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.FILL);

        LinearGradient base = new LinearGradient(0, 0, w * 0.25f, h,
                new int[]{p.bgTop, p.bgMid, p.bgBottom}, new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP);
        paint.setShader(base);
        canvas.drawRect(0, 0, w, h, paint);

        float st = ColorUtils.clamp(strength / 100f, 0f, 1f);
        if (cover != null && blur && strength > 0) {
            paint.setShader(null);
            paint.setAlpha(Math.round((p.dark ? 0.22f + 0.34f * st : 0.10f + 0.22f * st) * 255f));
            drawCenterCrop(canvas, cover, w, h, paint);
            paint.setAlpha(255);
            LinearGradient fade = new LinearGradient(0, 0, 0, h, new int[]{
                    ColorUtils.alpha(p.bgTop, 0.10f),
                    ColorUtils.alpha(p.bgMid, 0.38f),
                    ColorUtils.alpha(p.bgBottom, 0.94f)},
                    new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP);
            paint.setShader(fade);
            canvas.drawRect(0, 0, w, h, paint);
        }

        // Soft aurora blobs drifting slowly.
        int[] blobColors = {p.aurora1, p.aurora2, p.aurora3};
        float maxR = Math.max(w, h);
        for (int i = 0; i < 3; i++) {
            float cx = w * (0.5f + 0.42f * (float) Math.sin(time * 0.105f + i * 2.1f + 0.6f));
            float cy = h * (0.28f + 0.20f * (float) Math.cos(time * 0.085f + i * 1.7f));
            float radius = maxR * (i == 0 ? 0.60f : 0.52f);
            float alpha = p.dark ? (i == 0 ? 0.34f : 0.24f) : (i == 0 ? 0.27f : 0.18f);
            if (cover != null && blur) alpha *= 0.72f;
            int c = ColorUtils.alpha(blobColors[i], alpha);
            RadialGradient rg = new RadialGradient(0, 0, radius, c, ColorUtils.setAlpha(blobColors[i], 0), Shader.TileMode.CLAMP);
            paint.setShader(rg);
            canvas.save();
            canvas.translate(cx, cy);
            canvas.drawCircle(0, 0, radius, paint);
            canvas.restore();
        }
        paint.setShader(null);

        if (particles && density > 0) {
            int count = 8 + Math.round(density * 0.52f);
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setStyle(Paint.Style.FILL);
            int[] colors = {p.aurora1, p.aurora2, p.aurora3, p.onSurface};
            for (int i = 0; i < count; i++) {
                float r1 = hash(i * 3.17f + 1.3f), r2 = hash(i * 7.73f + 2.1f), r3 = hash(i * 5.41f + 4.7f);
                float r4 = hash(i * 9.13f + 0.9f), r5 = hash(i * 2.29f + 6.4f), r6 = hash(i * 4.87f + 3.2f);
                float sp = Math.max(0f, speedScale);
                float speed = (0.010f + r3 * 0.022f) * sp;
                float y = ((r2 - time * speed) % 1.12f + 1.12f) % 1.12f - 0.06f;
                float x = r1 + 0.035f * (float) Math.sin(time * sp * (0.25f + r4 * 0.5f) + r5 * 6.28f);
                float radiusPx = w * (0.0022f + 0.0048f * r4) * (0.7f + density / 140f);
                float twinkle = 0.55f + 0.45f * (float) Math.sin(time * (0.7f + r6 * 1.4f) + r5 * 6.28f);
                float alpha = (p.dark ? 0.42f : 0.30f) * (0.35f + r6 * 0.65f) * twinkle;
                int col = colors[i % colors.length];
                dot.setColor(ColorUtils.alpha(col, alpha * 0.32f));
                canvas.drawCircle(x * w, y * h, radiusPx * 2.7f, dot);
                dot.setColor(ColorUtils.alpha(col, alpha));
                canvas.drawCircle(x * w, y * h, radiusPx, dot);
            }
        }

        // Gentle top sheen for depth.
        paint.setShader(new RadialGradient(w * 0.15f, 0f, w * 0.9f,
                ColorUtils.alpha(0xFFFFFFFF, p.dark ? 0.055f : 0.20f), 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h * 0.55f, paint);
        canvas.restoreToCount(save);
    }

    private static float hash(float x) {
        float v = (float) Math.sin(x * 127.1f + 311.7f) * 43758.5453f;
        return v - (float) Math.floor(v);
    }

    public static void drawCenterCrop(Canvas canvas, Bitmap bmp, int dw, int dh, Paint paint) {
        if (bmp == null || bmp.isRecycled()) return;
        float sw = bmp.getWidth(), sh = bmp.getHeight();
        float scale = Math.max(dw / sw, dh / sh);
        float tw = sw * scale, th = sh * scale;
        float left = (dw - tw) / 2f, top = (dh - th) / 2f;
        Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
        RectF dst = new RectF(left, top, left + tw, top + th);
        canvas.drawBitmap(bmp, src, dst, paint);
    }

    public static Bitmap makeBlurredCover(Bitmap source, int strength) {
        if (source == null || source.isRecycled()) return null;
        try {
            int target = 144;
            int low = 48;
            Bitmap sq = Bitmap.createBitmap(low, low, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(sq);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            int sw = source.getWidth(), sh = source.getHeight();
            int side = Math.min(sw, sh);
            int sx = (sw - side) / 2, sy = (sh - side) / 2;
            Rect src = new Rect(sx, sy, sx + side, sy + side);
            c.drawBitmap(source, src, new Rect(0, 0, low, low), p);
            Bitmap out = Bitmap.createScaledBitmap(sq, target, target, true);
            sq.recycle();
            int[] px = new int[target * target];
            out.getPixels(px, 0, target, 0, 0, target, target);
            int radius = 3 + Math.round(ColorUtils.clamp(strength, 0, 100) / 100f * 13f);
            for (int pass = 0; pass < 3; pass++) {
                px = boxBlur(px, target, target, radius);
            }
            out.setPixels(px, 0, target, 0, 0, target, target);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int[] boxBlur(int[] src, int w, int h, int r) {
        int[] tmp = new int[w * h];
        int[] out = new int[w * h];
        int div = r * 2 + 1;
        // Horizontal.
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int ar = 0, ag = 0, ab = 0;
            for (int k = -r; k <= r; k++) {
                int c = src[row + ColorUtils.clamp(k, 0, w - 1)];
                ar += Color.red(c); ag += Color.green(c); ab += Color.blue(c);
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = Color.rgb(ar / div, ag / div, ab / div);
                int add = src[row + ColorUtils.clamp(x + r + 1, 0, w - 1)];
                int rem = src[row + ColorUtils.clamp(x - r, 0, w - 1)];
                ar += Color.red(add) - Color.red(rem);
                ag += Color.green(add) - Color.green(rem);
                ab += Color.blue(add) - Color.blue(rem);
            }
        }
        // Vertical.
        for (int x = 0; x < w; x++) {
            int ar = 0, ag = 0, ab = 0;
            for (int k = -r; k <= r; k++) {
                int c = tmp[ColorUtils.clamp(k, 0, h - 1) * w + x];
                ar += Color.red(c); ag += Color.green(c); ab += Color.blue(c);
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = Color.rgb(ar / div, ag / div, ab / div);
                int add = tmp[ColorUtils.clamp(y + r + 1, 0, h - 1) * w + x];
                int rem = tmp[ColorUtils.clamp(y - r, 0, h - 1) * w + x];
                ar += Color.red(add) - Color.red(rem);
                ag += Color.green(add) - Color.green(rem);
                ab += Color.blue(add) - Color.blue(rem);
            }
        }
        return out;
    }
}
