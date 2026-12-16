package com.aurora.uapp;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Extracts three representative seed colours from wallpaper or album art. */
public final class PaletteExtractor {
    private PaletteExtractor() {}

    public static final int[] DEFAULT_SEEDS = {0xFF7C6CF6, 0xFFE6A46B, 0xFF59C7C0};
    public static final int[] PREVIEW_ALBUM_SEEDS = {0xFFFF7459, 0xFF7357FF, 0xFF22B8A8};

    public static int[] wallpaperSeeds(Context context) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            if (wm != null) {
                WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (wc != null && wc.getPrimaryColor() != null) {
                    int p = wc.getPrimaryColor().toArgb();
                    int s = wc.getSecondaryColor() != null ? wc.getSecondaryColor().toArgb() : 0;
                    int t = wc.getTertiaryColor() != null ? wc.getTertiaryColor().toArgb() : 0;
                    if (s == 0 || s == p) s = shiftHue(p, 42f, 0.9f, 0.55f);
                    if (t == 0 || t == p || t == s) t = shiftHue(p, -56f, 1.0f, 0.55f);
                    // Fix near-white / near-black wallpaper primaries so tonal generation stays colourful.
                    float[] hsl = ColorUtils.toHsl(p);
                    if (hsl[2] > 0.86f || hsl[2] < 0.14f) {
                        p = ColorUtils.hsl(hsl[0], Math.max(0.55f, hsl[1]), 0.55f);
                    }
                    return new int[]{p, s, t};
                }
            }
        } catch (Throwable ignored) {}
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                int p = context.getColor(android.R.color.system_accent1_500);
                int s = context.getColor(android.R.color.system_accent2_500);
                int t = context.getColor(android.R.color.system_accent3_500);
                return new int[]{p, s, t};
            }
        } catch (Throwable ignored) {}
        try {
            int p = context.getResources().getColor(android.R.color.holo_blue_light);
            return new int[]{p, shiftHue(p, 48f, 0.9f, 0.6f), shiftHue(p, -60f, 1.0f, 0.58f)};
        } catch (Throwable ignored) {}
        return DEFAULT_SEEDS.clone();
    }

    private static int shiftHue(int color, float dh, float sMul, float l) {
        float[] hsl = ColorUtils.toHsl(color);
        return ColorUtils.hsl(hsl[0] + dh, ColorUtils.clamp(hsl[1] * sMul, 0.45f, 0.95f), l);
    }

    public static int[] extractSeeds(Bitmap source) {
        if (source == null || source.isRecycled()) return null;
        Bitmap small;
        try {
            int max = 56;
            int w = source.getWidth(), h = source.getHeight();
            if (w <= 0 || h <= 0) return null;
            float scale = Math.min(1f, max / (float) Math.max(w, h));
            int sw = Math.max(8, Math.round(w * scale));
            int sh = Math.max(8, Math.round(h * scale));
            small = Bitmap.createScaledBitmap(source, sw, sh, true);
        } catch (Throwable t) {
            return null;
        }
        int width = small.getWidth(), height = small.getHeight();
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        if (small != source) small.recycle();

        int[] pointR = new int[2200];
        int[] pointG = new int[2200];
        int[] pointB = new int[2200];
        int[] pointW = new int[2200];
        int count = 0;
        for (int px : pixels) {
            int a = Color.alpha(px);
            if (a < 180) continue;
            int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
            float[] hsl = ColorUtils.toHsl(px);
            if (hsl[2] < 0.06f || hsl[2] > 0.96f) continue;
            // Extra weight for chromatic pixels, but keep neutrals as a fallback.
            int weight = 1 + Math.round(hsl[1] * 4f);
            if (count < pointR.length) {
                pointR[count] = r; pointG[count] = g; pointB[count] = b; pointW[count] = weight;
                count++;
            }
        }
        if (count < 12) {
            // Mostly black/white cover: use a deterministic fallback derived from its average tone.
            long rr = 0, gg = 0, bb = 0; int n = 0;
            for (int px : pixels) {
                rr += Color.red(px); gg += Color.green(px); bb += Color.blue(px); n++;
            }
            if (n == 0) return null;
            int avg = Color.rgb((int) (rr / n), (int) (gg / n), (int) (bb / n));
            float[] hsl = ColorUtils.toHsl(avg);
            int p = ColorUtils.hsl(hsl[0] + 24f, 0.62f, 0.56f);
            return new int[]{p, ColorUtils.hsl(hsl[0] + 92f, 0.58f, 0.58f), ColorUtils.hsl(hsl[0] - 58f, 0.60f, 0.56f)};
        }

        final int K = 6;
        float[] cr = new float[K], cg = new float[K], cb = new float[K];
        // Deterministic k-means++ style seeding: most saturated pixel first, then farthest weighted.
        int first = 0; float bestChroma = -1f;
        for (int i = 0; i < count; i++) {
            int max = Math.max(pointR[i], Math.max(pointG[i], pointB[i]));
            int min = Math.min(pointR[i], Math.min(pointG[i], pointB[i]));
            float chroma = (max - min) * (0.4f + pointW[i] * 0.15f);
            if (chroma > bestChroma) { bestChroma = chroma; first = i; }
        }
        cr[0] = pointR[first]; cg[0] = pointG[first]; cb[0] = pointB[first];
        boolean[] used = new boolean[count];
        for (int k = 1; k < K; k++) {
            int far = 0; float farD = -1f;
            for (int i = 0; i < count; i++) {
                if (used[i]) continue;
                float minD = Float.MAX_VALUE;
                for (int j = 0; j < k; j++) {
                    float dr = pointR[i] - cr[j], dg = pointG[i] - cg[j], db = pointB[i] - cb[j];
                    float d = dr * dr + dg * dg + db * db;
                    if (d < minD) minD = d;
                }
                float score = minD * (0.35f + pointW[i] * 0.12f);
                if (score > farD) { farD = score; far = i; }
            }
            used[far] = true;
            cr[k] = pointR[far]; cg[k] = pointG[far]; cb[k] = pointB[far];
        }
        float[] sumR = new float[K], sumG = new float[K], sumB = new float[K], sumW = new float[K];
        int[] assign = new int[count];
        for (int iter = 0; iter < 10; iter++) {
            Arrays.fill(sumR, 0); Arrays.fill(sumG, 0); Arrays.fill(sumB, 0); Arrays.fill(sumW, 0);
            for (int i = 0; i < count; i++) {
                int best = 0; float bestD = Float.MAX_VALUE;
                for (int k = 0; k < K; k++) {
                    float dr = pointR[i] - cr[k], dg = pointG[i] - cg[k], db = pointB[i] - cb[k];
                    float d = dr * dr + dg * dg + db * db;
                    if (d < bestD) { bestD = d; best = k; }
                }
                assign[i] = best;
                float w = pointW[i];
                sumR[best] += pointR[i] * w; sumG[best] += pointG[i] * w; sumB[best] += pointB[i] * w; sumW[best] += w;
            }
            for (int k = 0; k < K; k++) {
                if (sumW[k] > 0) {
                    cr[k] = sumR[k] / sumW[k]; cg[k] = sumG[k] / sumW[k]; cb[k] = sumB[k] / sumW[k];
                }
            }
        }

        List<Cluster> clusters = new ArrayList<>();
        for (int k = 0; k < K; k++) {
            if (sumW[k] <= 0) continue;
            int col = Color.rgb(Math.round(cr[k]), Math.round(cg[k]), Math.round(cb[k]));
            jobs:
            for (Cluster existing : clusters) {
                if (ColorUtils.contrast(col, existing.color) < 1.12 && ColorUtils.hue(col) == ColorUtils.hue(existing.color)) {
                    existing.weight += sumW[k];
                    break jobs;
                }
            }
            Cluster c = new Cluster(col, sumW[k]);
            clusters.add(c);
        }
        if (clusters.isEmpty()) return null;
        for (Cluster c : clusters) {
            float[] hsl = ColorUtils.toHsl(c.color);
            float lumBalance = 1f - Math.abs(hsl[2] - 0.52f) * 1.25f;
            float score = (float) Math.pow(c.weight, 0.58f) * (0.30f + hsl[1] * 1.35f) * (0.55f + lumBalance * 0.65f);
            // Penalise very dark and almost white clusters; they make poor accents.
            if (hsl[2] < 0.18f) score *= 0.45f;
            if (hsl[2] > 0.86f) score *= 0.5f;
            c.score = score;
        }
        clusters.sort((a, b) -> Float.compare(b.score, a.score));

        int p = upgrade(clusters.get(0).color, 0.58f, 0.64f);
        int s = 0, t = 0;
        for (Cluster c : clusters) {
            int col = upgrade(c.color, 0.52f, 0.62f);
            if (s == 0 && hueDist(ColorUtils.hue(col), ColorUtils.hue(p)) > 26f) { s = col; continue; }
            if (t == 0 && hueDist(ColorUtils.hue(col), ColorUtils.hue(p)) > 26f && hueDist(ColorUtils.hue(col), ColorUtils.hue(s)) > 22f) { t = col; break; }
        }
        if (s == 0) s = ColorUtils.hsl(ColorUtils.hue(p) + 44f, 0.55f, 0.60f);
        if (t == 0) t = ColorUtils.hsl(ColorUtils.hue(p) - 58f, 0.60f, 0.58f);
        return new int[]{p, s, t};
    }

    /** Lifts dark/dull cluster colours to a usable accent tone while keeping their hue. */
    private static int upgrade(int color, float minSat, float lightness) {
        float[] hsl = ColorUtils.toHsl(color);
        float sat = ColorUtils.clamp(Math.max(hsl[1] * 1.25f + 0.12f, minSat), 0.45f, 0.90f);
        float l = lightness;
        if (hsl[2] > 0.35f && hsl[2] < 0.72f) l = ColorUtils.lerp(lightness, hsl[2], 0.45f);
        return ColorUtils.hsl(hsl[0], sat, l);
    }

    private static float hueDist(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return d > 180f ? 360f - d : d;
    }

    private static class Cluster {
        int color; float weight; float score;
        Cluster(int color, float weight) { this.color = color; this.weight = weight; }
    }

    public static int[] seedsFromDrawable(Drawable drawable) {
        if (drawable == null) return null;
        Bitmap bmp = null;
        try {
            if (drawable instanceof BitmapDrawable) {
                bmp = ((BitmapDrawable) drawable).getBitmap();
            }
            if (bmp == null) {
                int w = Math.max(1, Math.min(128, drawable.getIntrinsicWidth() > 0 ? drawable.getIntrinsicWidth() : 64));
                int h = Math.max(1, Math.min(128, drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : 64));
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                drawable.setBounds(0, 0, w, h);
                drawable.draw(c);
            }
            return extractSeeds(bmp);
        } catch (Throwable t) {
            return null;
        }
    }

    public static int[] seedsFromBitmap(Bitmap bmp) {
        try {
            return extractSeeds(bmp);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isDarkMode(Context ctx, String themeMode) {
        if ("dark".equals(themeMode)) return true;
        if ("light".equals(themeMode)) return false;
        try {
            int mode = ctx.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            if (mode == android.content.res.Configuration.UI_MODE_NIGHT_YES) return true;
            if (mode == android.content.res.Configuration.UI_MODE_NIGHT_NO) return false;
            int system = android.provider.Settings.System.getInt(ctx.getContentResolver(), "ui_night_mode", 0);
            return system == 2;
        } catch (Throwable ignored) {
            return true;
        }
    }
}
