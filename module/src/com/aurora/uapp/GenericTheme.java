package com.aurora.uapp;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.Checkable;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Lighter generic theming for UAPP's secondary activities (preferences) and dialogs.
 * This keeps the rest of the app visually consistent without touching any playback code.
 */
public final class GenericTheme {
    private GenericTheme() {}

    public static ThemePalette paletteFor(Context ctx, UiSettings s) {
        boolean dark = PaletteExtractor.isDarkMode(ctx, s.themeMode);
        int[] wp = PaletteExtractor.wallpaperSeeds(ctx);
        int[] seeds;
        if ("custom".equals(s.colorSource)) {
            float[] hsl = ColorUtils.toHsl(s.customSeed);
            seeds = new int[]{s.customSeed,
                    ColorUtils.hsl(hsl[0] + 40f, 0.62f, 0.56f),
                    ColorUtils.hsl(hsl[0] - 58f, 0.66f, 0.55f)};
        } else {
            seeds = wp;
        }
        return ThemePalette.fromSeeds(dark, seeds[0], seeds[1], seeds[2]);
    }

    public static void onNonMainActivityResumed(Activity activity) {
        try {
            if (activity == null || !UappIds.PKG.equals(activity.getPackageName())) return;
            if (EngineManager.isMainActivity(activity)) return;
            UiSettings loaded = XposedSettingsReader.readSettings();
            final UiSettings s = loaded != null ? loaded : new UiSettings();
            if (!s.enabled) return;
            ThemeEngine eng = EngineManager.activeEngine();
            ThemePalette p = (eng != null && eng.palette != null) ? eng.palette : paletteFor(activity, s);
            applyActivity(activity, s, p);
            Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(() -> { try { applyActivity(activity, s, p); } catch (Throwable ignored) {} }, 400);
            h.postDelayed(() -> { try { applyActivity(activity, s, p); } catch (Throwable ignored) {} }, 1100);
        } catch (Throwable ignored) {}
    }

    public static void applyActivity(Activity activity, UiSettings s, ThemePalette p) {
        try {
            Window w = activity.getWindow();
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(p.bgBottom);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setStatusBarContrastEnforced(false);
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(p.dark ? 0 : mask, mask);
                }
            }
            View decor = w.getDecorView();
            if (decor != null) {
                GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{p.bgTop, p.bgMid, p.bgBottom});
                decor.setBackground(bg);
            }
            View content = activity.findViewById(android.R.id.content);
            if (content != null) styleTree(content, activity, s, p, 0);
        } catch (Throwable ignored) {}
    }

    private static void styleTree(View v, Context ctx, UiSettings s, ThemePalette p, int depth) {
        if (v == null || depth > 16) return;
        int id = v.getId();
        if (v instanceof EditText) {
            EditText et = (EditText) v;
            et.setTextColor(p.onSurface);
            et.setHintTextColor(ColorUtils.alpha(p.onSurfaceVariant, 0.75f));
            et.setHighlightColor(ColorUtils.alpha(p.primary, 0.35f));
            et.setTypeface(FontManager.get(ctx, s.fontFamily, 400));
        } else if (v instanceof Button) {
            Button b = (Button) v;
            b.setTextColor(p.primary);
            b.setTypeface(FontManager.get(ctx, s.fontFamily, 600));
        } else if (v instanceof TextView) {
            TextView tv = (TextView) v;
            boolean summary = id == android.R.id.summary;
            int color = summary ? p.onSurfaceVariant : p.onSurface;
            int weight = summary ? 400 : (tv.getTextSize() > sp(ctx, 19f) ? 700 : 500);
            Typeface tf = FontManager.get(ctx, s.fontFamily, weight);
            if (tv.getTypeface() != tf) tv.setTypeface(tf);
            if (tv.getCurrentTextColor() != color) tv.setTextColor(color);
        } else if (v instanceof Switch) {
            Switch sw = (Switch) v;
            ColorStateList thumb = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                    new int[]{p.onPrimary, p.outline});
            ColorStateList track = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                    new int[]{p.primary, ColorUtils.alpha(p.surfaceVariant, 0.9f)});
            sw.setThumbTintList(thumb);
            sw.setTrackTintList(track);
        } else if (v instanceof CompoundButton) {
            CompoundButton cb = (CompoundButton) v;
            cb.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                    new int[]{p.primary, p.onSurfaceVariant}));
        } else if (v instanceof SeekBar) {
            SeekBar sb = (SeekBar) v;
            ColorStateList a = ColorStateList.valueOf(p.primary);
            sb.setProgressTintList(a);
            sb.setThumbTintList(a);
            sb.setProgressBackgroundTintList(ColorStateList.valueOf(p.trackInactive));
        }
        // Toolbar icons are tinted; leave preference row icons and media images untouched.
        if (v instanceof ImageButton) {
            tint((ImageView) v, p.onSurface);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            String cn = g.getClass().getName();
            if (cn.contains("Toolbar") || cn.contains("ActionBar") || cn.contains("RecyclerView") || cn.contains("ListView")) {
                Drawable bg = g.getBackground();
                if (bg == null || bg instanceof ColorDrawable || cn.contains("Toolbar") || cn.contains("ActionBar")) {
                    if (!(g instanceof android.widget.ListView)) g.setBackgroundColor(Color.TRANSPARENT);
                }
            }
            for (int i = 0; i < g.getChildCount(); i++) styleTree(g.getChildAt(i), ctx, s, p, depth + 1);
        }
    }

    private static float sp(Context ctx, float sp) {
        return sp * ctx.getResources().getDisplayMetrics().scaledDensity;
    }

    private static void tint(ImageView iv, int color) {
        try {
            ColorStateList cur = iv.getImageTintList();
            if (cur != null && cur.getDefaultColor() == color) return;
            iv.setImageTintList(ColorStateList.valueOf(color));
        } catch (Throwable ignored) {}
    }

    public static void applyDialog(Dialog dialog) {
        try {
            if (dialog == null) return;
            Context ctx = dialog.getContext();
            if (ctx == null || !UappIds.PKG.equals(ctx.getPackageName())) return;
            UiSettings s = XposedSettingsReader.readSettings();
            if (s == null) s = new UiSettings();
            if (!s.enabled) return;
            ThemePalette p;
            ThemeEngine eng = EngineManager.activeEngine();
            p = eng != null && eng.palette != null ? eng.palette : paletteFor(ctx, s);
            Window w = dialog.getWindow();
            if (w == null) return;
            int radius = UappIds.dp(ctx, Math.max(18, Math.min(32, s.cornerCards)));
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(p.dark ? ColorUtils.mix(p.surfaceContainerHigh, p.surfaceContainer, 0.35f) : p.surface);
            bg.setCornerRadius(radius);
            bg.setStroke(Math.max(1, UappIds.dp(ctx, 1)), ColorUtils.alpha(p.outline, 0.35f));
            int inset = UappIds.dp(ctx, 20);
            w.setBackgroundDrawable(new InsetDrawable(bg, inset, inset, inset, inset));
            View decor = w.getDecorView();
            if (decor != null) styleTree(decor, ctx, s, p, 0);
        } catch (Throwable ignored) {}
    }
}
