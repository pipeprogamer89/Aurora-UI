package com.aurora.uapp;

import android.graphics.Color;

/** Small colour toolkit used by the palette builder and the custom views. */
public final class ColorUtils {
    private ColorUtils() {}

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    public static int argb(int alpha, int rgb) {
        return (clamp(alpha, 0, 255) << 24) | (rgb & 0x00FFFFFF);
    }

    public static int alpha(int color, float alpha) {
        return argb(Math.round(clamp(alpha, 0f, 1f) * 255f), color);
    }

    public static int setAlpha(int color, int a) {
        return (clamp(a, 0, 255) << 24) | (color & 0x00FFFFFF);
    }

    public static int rgb(int color) {
        return color & 0x00FFFFFF;
    }

    public static int mix(int c1, int c2, float t) {
        t = clamp(t, 0f, 1f);
        int a = Math.round(lerp(Color.alpha(c1), Color.alpha(c2), t));
        int r = Math.round(lerp(Color.red(c1), Color.red(c2), t));
        int g = Math.round(lerp(Color.green(c1), Color.green(c2), t));
        int b = Math.round(lerp(Color.blue(c1), Color.blue(c2), t));
        return Color.argb(a, r, g, b);
    }

    /** Interpolates RGB channels only and keeps c1's alpha. */
    public static int mixRgb(int c1, int c2, float t) {
        return setAlpha(mix(c1 | 0xFF000000, c2 | 0xFF000000, t), Color.alpha(c1));
    }

    public static int hsl(float h, float s, float l) {
        return hsl(h, s, l, 1f);
    }

    public static int hsl(float h, float s, float l, float alpha) {
        h = ((h % 360f) + 360f) % 360f;
        s = clamp(s, 0f, 1f);
        l = clamp(l, 0f, 1f);
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c / 2f;
        float r, g, b;
        if (h < 60f) { r = c; g = x; b = 0; }
        else if (h < 120f) { r = x; g = c; b = 0; }
        else if (h < 180f) { r = 0; g = c; b = x; }
        else if (h < 240f) { r = 0; g = x; b = c; }
        else if (h < 300f) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        int ri = Math.round(clamp(r + m, 0f, 1f) * 255f);
        int gi = Math.round(clamp(g + m, 0f, 1f) * 255f);
        int bi = Math.round(clamp(b + m, 0f, 1f) * 255f);
        int ai = Math.round(clamp(alpha, 0f, 1f) * 255f);
        return Color.argb(ai, ri, gi, bi);
    }

    /** Returns {hue 0..360, saturation 0..1, lightness 0..1}. */
    public static float[] toHsl(int color) {
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float h = 0f;
        float l = (max + min) / 2f;
        float d = max - min;
        float s = 0f;
        if (d > 0.00001f) {
            s = d / (1f - Math.abs(2f * l - 1f));
            if (max == r) h = 60f * (((g - b) / d) % 6f);
            else if (max == g) h = 60f * (((b - r) / d) + 2f);
            else h = 60f * (((r - g) / d) + 4f);
        }
        if (h < 0f) h += 360f;
        return new float[]{h, clamp(s, 0f, 1f), clamp(l, 0f, 1f)};
    }

    public static int hue(int color) { return Math.round(toHsl(color)[0]); }
    public static float saturation(int color) { return toHsl(color)[1]; }
    public static float lightness(int color) { return toHsl(color)[2]; }

    public static int shift(int color, float dh, float sMul, float absL) {
        float[] hsl = toHsl(color);
        return hsl(hsl[0] + dh, clamp(hsl[1] * sMul, 0f, 1f), absL);
    }

    public static float luminance(int color) {
        return (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f;
    }

    public static double contrast(int c1, int c2) {
        double l1 = linearLum(c1);
        double l2 = linearLum(c2);
        double hi = Math.max(l1, l2), lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double linearLum(int c) {
        double r = Color.red(c) / 255.0, g = Color.green(c) / 255.0, b = Color.blue(c) / 255.0;
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
    }

    private static double lin(double v) {
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Picks whichever of a/b gives the best contrast on bg. */
    public static int bestOn(int bg, int a, int b) {
        return contrast(a, bg) >= contrast(b, bg) ? a : b;
    }

    /** Makes sure fg is readable on bg by darkening/lightening its tone if needed. */
    public static int readable(int fg, int bg, double minContrast) {
        int result = fg;
        int tries = 0;
        while (contrast(result, bg) < minContrast && tries < 12) {
            float[] hsl = toHsl(result);
            float l = hsl[2];
            boolean darken = luminance(bg) > 0.45f;
            l = darken ? Math.max(0.07f, l - 0.07f) : Math.min(0.98f, l + 0.07f);
            float[] hsl2 = {hsl[0], hsl[1], l};
            result = hsl(hsl2[0], hsl2[1], hsl2[2]);
            tries++;
        }
        return result;
    }
}
