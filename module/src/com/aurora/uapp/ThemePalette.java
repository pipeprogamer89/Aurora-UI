package com.aurora.uapp;

import android.graphics.Color;

/** Material-You inspired tonal palette generated from three seed colours. */
public class ThemePalette {
    public boolean dark;
    public int seedPrimary, seedSecondary, seedTertiary;

    public int primary, onPrimary, primaryContainer, onPrimaryContainer;
    public int secondary, onSecondary, secondaryContainer, onSecondaryContainer;
    public int tertiary, onTertiary, tertiaryContainer, onTertiaryContainer;

    public int background, bgTop, bgMid, bgBottom;
    public int surface, surfaceContainer, surfaceContainerHigh, surfaceVariant;
    public int onSurface, onSurfaceVariant, outline;
    public int glass, glassStrong, glassNav, glassList;
    public int aurora1, aurora2, aurora3;
    public int trackInactive, divider, scrim;
    public int error = 0xFFFFB4AB;

    public static ThemePalette fromSeeds(boolean dark, int p, int s, int t) {
        ThemePalette c = new ThemePalette();
        c.dark = dark;

        float[] hp = ColorUtils.toHsl(p);
        float[] hs = ColorUtils.toHsl(s);
        float[] ht = ColorUtils.toHsl(t);

        // Harmonise grey / near-black / blown-out seeds so the result is never muddy.
        float h1 = hp[0];
        float s1 = hp[1];
        float l1 = hp[2];
        if (s1 < 0.16f) { s1 = 0.60f; l1 = 0.55f; }
        if (l1 < 0.14f) l1 = 0.50f;
        if (l1 > 0.92f) l1 = 0.60f;

        float h2 = hs[0];
        float s2 = hs[1];
        float l2 = hs[2];
        if (s2 < 0.16f || hueDist(h2, h1) < 28f) { h2 = h1 + 42f; s2 = Math.max(0.45f, s1 * 0.8f); l2 = 0.56f; }
        float h3 = ht[0];
        float s3 = ht[1];
        float l3 = ht[2];
        if (s3 < 0.16f || hueDist(h3, h1) < 32f || hueDist(h3, h2) < 20f) { h3 = h1 - 58f; s3 = Math.max(0.50f, s1 * 0.86f); l3 = 0.56f; }

        c.seedPrimary = ColorUtils.hsl(h1, Math.max(0.45f, s1), MathUtilsClamp(l1, 0.3f, 0.7f));
        c.seedSecondary = ColorUtils.hsl(h2, Math.max(0.38f, s2), MathUtilsClamp(l2, 0.3f, 0.7f));
        c.seedTertiary = ColorUtils.hsl(h3, Math.max(0.42f, s3), MathUtilsClamp(l3, 0.3f, 0.7f));

        float sp = MathUtilsClamp(s1 * 0.82f + 0.24f, 0.48f, 0.88f);
        float ss = MathUtilsClamp(s2 * 0.72f + 0.16f, 0.36f, 0.78f);
        float st = MathUtilsClamp(s3 * 0.78f + 0.18f, 0.42f, 0.86f);

        if (dark) {
            float pL = 0.72f;
            if (h1 > 40f && h1 < 95f) pL = 0.76f;
            if (h1 > 200f && h1 < 280f) pL = 0.75f;
            c.primary = ColorUtils.hsl(h1, sp, pL);
            c.onPrimary = ColorUtils.hsl(h1, 0.55f, 0.11f);
            c.primaryContainer = ColorUtils.hsl(h1, sp * 0.72f, 0.27f);
            c.onPrimaryContainer = ColorUtils.hsl(h1, 0.72f, 0.92f);

            c.secondary = ColorUtils.hsl(h2, ss, 0.75f);
            c.onSecondary = ColorUtils.hsl(h2, 0.45f, 0.13f);
            c.secondaryContainer = ColorUtils.hsl(h2, ss * 0.62f, 0.24f);
            c.onSecondaryContainer = ColorUtils.hsl(h2, 0.62f, 0.90f);

            c.tertiary = ColorUtils.hsl(h3, st, 0.74f);
            c.onTertiary = ColorUtils.hsl(h3, 0.48f, 0.13f);
            c.tertiaryContainer = ColorUtils.hsl(h3, st * 0.65f, 0.25f);
            c.onTertiaryContainer = ColorUtils.hsl(h3, 0.68f, 0.92f);

            c.background = ColorUtils.hsl(h1, 0.26f, 0.052f);
            c.bgTop = ColorUtils.hsl(h1, 0.34f, 0.135f);
            c.bgMid = ColorUtils.hsl(h1, 0.26f, 0.082f);
            c.bgBottom = ColorUtils.hsl(mixHue(h1, h2, 0.28f), 0.24f, 0.050f);

            c.surface = ColorUtils.hsl(h1, 0.15f, 0.095f);
            c.surfaceContainer = ColorUtils.hsl(h1, 0.17f, 0.130f);
            c.surfaceContainerHigh = ColorUtils.hsl(h1, 0.17f, 0.185f);
            c.surfaceVariant = ColorUtils.hsl(h1, 0.14f, 0.21f);
            c.onSurface = ColorUtils.hsl(h1, 0.12f, 0.955f);
            c.onSurfaceVariant = ColorUtils.hsl(h1, 0.10f, 0.76f);
            c.outline = ColorUtils.hsl(h1, 0.08f, 0.44f);

            c.glass = ColorUtils.alpha(c.surfaceContainerHigh, 0.66f);
            c.glassStrong = ColorUtils.alpha(c.surfaceContainer, 0.84f);
            c.glassList = ColorUtils.alpha(c.surface, 0.62f);
            c.glassNav = ColorUtils.alpha(c.surfaceContainerHigh, 0.82f);
            c.aurora1 = ColorUtils.hsl(h1, MathUtilsClamp(sp * 1.08f, 0.6f, 0.95f), 0.62f);
            c.aurora2 = ColorUtils.hsl(h3, MathUtilsClamp(st * 1.08f, 0.6f, 0.95f), 0.62f);
            c.aurora3 = ColorUtils.hsl(h2, MathUtilsClamp(ss * 1.05f, 0.55f, 0.9f), 0.58f);
            c.trackInactive = ColorUtils.alpha(c.onSurface, 0.18f);
            c.divider = ColorUtils.alpha(c.onSurface, 0.10f);
            c.scrim = 0x99000000;
        } else {
            float pL = 0.40f;
            if (h1 > 25f && h1 < 95f) pL = 0.35f;
            if (h1 > 180f && h1 < 235f) pL = 0.39f;
            c.primary = ColorUtils.hsl(h1, sp, pL);
            // Guarantee white text on the accent.
            int guard = 0;
            while (ColorUtils.contrast(0xFFFFFFFF, c.primary) < 4.6 && guard++ < 12) {
                c.primary = ColorUtils.hsl(h1, sp, ColorUtils.lightness(c.primary) - 0.025f);
            }
            c.onPrimary = 0xFFFFFFFF;
            c.primaryContainer = ColorUtils.hsl(h1, MathUtilsClamp(sp * 0.85f, 0.4f, 0.8f), 0.90f);
            c.onPrimaryContainer = ColorUtils.hsl(h1, 0.65f, 0.17f);

            float secL = 0.41f;
            c.secondary = ColorUtils.hsl(h2, ss, secL);
            int guard2 = 0;
            while (ColorUtils.contrast(0xFFFFFFFF, c.secondary) < 4.2 && guard2++ < 10) {
                c.secondary = ColorUtils.hsl(h2, ss, ColorUtils.lightness(c.secondary) - 0.025f);
            }
            c.onSecondary = 0xFFFFFFFF;
            c.secondaryContainer = ColorUtils.hsl(h2, MathUtilsClamp(ss * 0.85f, 0.35f, 0.75f), 0.91f);
            c.onSecondaryContainer = ColorUtils.hsl(h2, 0.58f, 0.18f);

            float terL = 0.40f;
            c.tertiary = ColorUtils.hsl(h3, st, terL);
            int guard3 = 0;
            while (ColorUtils.contrast(0xFFFFFFFF, c.tertiary) < 4.2 && guard3++ < 10) {
                c.tertiary = ColorUtils.hsl(h3, st, ColorUtils.lightness(c.tertiary) - 0.025f);
            }
            c.onTertiary = 0xFFFFFFFF;
            c.tertiaryContainer = ColorUtils.hsl(h3, MathUtilsClamp(st * 0.85f, 0.4f, 0.8f), 0.90f);
            c.onTertiaryContainer = ColorUtils.hsl(h3, 0.62f, 0.18f);

            c.background = ColorUtils.hsl(h1, 0.36f, 0.968f);
            c.bgTop = ColorUtils.hsl(h1, 0.55f, 0.925f);
            c.bgMid = ColorUtils.hsl(h1, 0.38f, 0.957f);
            c.bgBottom = ColorUtils.hsl(h2, 0.40f, 0.935f);

            c.surface = ColorUtils.hsl(h1, 0.30f, 0.988f);
            c.surfaceContainer = ColorUtils.hsl(h1, 0.32f, 0.945f);
            c.surfaceContainerHigh = ColorUtils.hsl(h1, 0.26f, 0.975f);
            c.surfaceVariant = ColorUtils.hsl(h1, 0.28f, 0.905f);
            c.onSurface = ColorUtils.hsl(h1, 0.38f, 0.125f);
            c.onSurfaceVariant = ColorUtils.hsl(h1, 0.20f, 0.34f);
            c.outline = ColorUtils.hsl(h1, 0.14f, 0.55f);

            c.glass = ColorUtils.alpha(ColorUtils.hsl(h1, 0.35f, 0.99f), 0.74f);
            c.glassStrong = ColorUtils.alpha(c.surface, 0.86f);
            c.glassList = ColorUtils.alpha(c.surface, 0.72f);
            c.glassNav = ColorUtils.alpha(ColorUtils.hsl(h1, 0.35f, 0.985f), 0.84f);
            c.aurora1 = ColorUtils.hsl(h1, MathUtilsClamp(sp * 1.0f, 0.55f, 0.9f), 0.64f);
            c.aurora2 = ColorUtils.hsl(h3, MathUtilsClamp(st * 1.0f, 0.55f, 0.9f), 0.62f);
            c.aurora3 = ColorUtils.hsl(h2, MathUtilsClamp(ss * 0.95f, 0.5f, 0.85f), 0.60f);
            c.trackInactive = ColorUtils.alpha(c.onSurface, 0.22f);
            c.divider = ColorUtils.alpha(c.onSurface, 0.10f);
            c.scrim = 0x66000000;
        }
        c.glassNav = ColorUtils.setAlpha(c.glassNav, Math.round(Color.alpha(c.glassNav) * 0.95f));
        return c;
    }

    private static float MathUtilsClamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static float hueDist(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return d > 180f ? 360f - d : d;
    }

    private static float mixHue(float a, float b, float t) {
        float d = b - a;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        float r = a + d * t;
        return ((r % 360f) + 360f) % 360f;
    }

    public int withNavOpacity(int percent) {
        float a = ColorUtils.clamp(percent / 100f, 0.2f, 1f);
        return ColorUtils.alpha(glassNav, a);
    }

    public static ThemePalette lerp(ThemePalette a, ThemePalette b, float t) {
        if (a == null) return b;
        if (b == null) return a;
        float u = 1f - t;
        ThemePalette c = new ThemePalette();
        c.dark = t < 0.5f ? a.dark : b.dark;
        c.seedPrimary = t < 0.5f ? a.seedPrimary : b.seedPrimary;
        c.seedSecondary = t < 0.5f ? a.seedSecondary : b.seedSecondary;
        c.seedTertiary = t < 0.5f ? a.seedTertiary : b.seedTertiary;
        c.primary = mix(a.primary, b.primary, u, t);
        c.onPrimary = mix(a.onPrimary, b.onPrimary, u, t);
        c.primaryContainer = mix(a.primaryContainer, b.primaryContainer, u, t);
        c.onPrimaryContainer = mix(a.onPrimaryContainer, b.onPrimaryContainer, u, t);
        c.secondary = mix(a.secondary, b.secondary, u, t);
        c.onSecondary = mix(a.onSecondary, b.onSecondary, u, t);
        c.secondaryContainer = mix(a.secondaryContainer, b.secondaryContainer, u, t);
        c.onSecondaryContainer = mix(a.onSecondaryContainer, b.onSecondaryContainer, u, t);
        c.tertiary = mix(a.tertiary, b.tertiary, u, t);
        c.onTertiary = mix(a.onTertiary, b.onTertiary, u, t);
        c.tertiaryContainer = mix(a.tertiaryContainer, b.tertiaryContainer, u, t);
        c.onTertiaryContainer = mix(a.onTertiaryContainer, b.onTertiaryContainer, u, t);
        c.background = mix(a.background, b.background, u, t);
        c.bgTop = mix(a.bgTop, b.bgTop, u, t);
        c.bgMid = mix(a.bgMid, b.bgMid, u, t);
        c.bgBottom = mix(a.bgBottom, b.bgBottom, u, t);
        c.surface = mix(a.surface, b.surface, u, t);
        c.surfaceContainer = mix(a.surfaceContainer, b.surfaceContainer, u, t);
        c.surfaceContainerHigh = mix(a.surfaceContainerHigh, b.surfaceContainerHigh, u, t);
        c.surfaceVariant = mix(a.surfaceVariant, b.surfaceVariant, u, t);
        c.onSurface = mix(a.onSurface, b.onSurface, u, t);
        c.onSurfaceVariant = mix(a.onSurfaceVariant, b.onSurfaceVariant, u, t);
        c.outline = mix(a.outline, b.outline, u, t);
        c.glass = mix(a.glass, b.glass, u, t);
        c.glassStrong = mix(a.glassStrong, b.glassStrong, u, t);
        c.glassNav = mix(a.glassNav, b.glassNav, u, t);
        c.glassList = mix(a.glassList, b.glassList, u, t);
        c.aurora1 = mix(a.aurora1, b.aurora1, u, t);
        c.aurora2 = mix(a.aurora2, b.aurora2, u, t);
        c.aurora3 = mix(a.aurora3, b.aurora3, u, t);
        c.trackInactive = mix(a.trackInactive, b.trackInactive, u, t);
        c.divider = mix(a.divider, b.divider, u, t);
        c.scrim = mix(a.scrim, b.scrim, u, t);
        return c;
    }

    private static int mix(int a, int b, float wa, float wb) {
        float alphaA = Color.alpha(a) / 255f;
        float alphaB = Color.alpha(b) / 255f;
        // Interpolate premultiplied so transparent glass fades cleanly between themes.
        int r = Math.round((Color.red(a) * alphaA * wa) + (Color.red(b) * alphaB * wb));
        int g = Math.round((Color.green(a) * alphaA * wa) + (Color.green(b) * alphaB * wb));
        int bl = Math.round((Color.blue(a) * alphaA * wa) + (Color.blue(b) * alphaB * wb));
        float alpha = alphaA * wa + alphaB * wb;
        if (alpha <= 0.001f) return 0;
        return Color.argb(Math.round(ColorUtils.clamp(alpha, 0f, 1f) * 255f),
                ColorUtils.clamp(Math.round(r / alpha), 0, 255),
                ColorUtils.clamp(Math.round(g / alpha), 0, 255),
                ColorUtils.clamp(Math.round(bl / alpha), 0, 255));
    }
}
