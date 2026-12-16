package com.aurora.uapp;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XposedHelpers;

/**
 * Applies Aurora's visual language to the UAPP main activity. It only reads/change view properties,
 * drawables, typography and layout styling. It never calls any audio, DSP or playback API.
 */
public class ThemeEngine {
    private static final String TAG = "AuroraUI";
    private static final int TAG_TEXT = 0x7f990001;

    public final Activity activity;
    public final UappIds ids;
    public UiSettings settings;
    public ThemePalette palette;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, Drawable> ownedBg = new WeakHashMap<>();
    private final WeakHashMap<View, Float> outlineRadii = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> pressInstalled = new WeakHashMap<>();
    private final WeakHashMap<ImageView, TintState> tintStates = new WeakHashMap<>();
    private final WeakHashMap<TextView, Float> baseTextSizes = new WeakHashMap<>();
    private final WeakHashMap<View, String> ruleAppliedSig = new WeakHashMap<>();
    private final WeakHashMap<View, String> seekBarSig = new WeakHashMap<>();

    private RuleEngine.RuleSet rules;
    private String rulesError = "";
    private String rulesSig = "";
    private long lastRulesCheck;
    private int lastNavOrderSig = Integer.MIN_VALUE;
    private String[] navCellKeys;

    private static class TintState {
        ColorFilter filter; int color;
        TintState(ColorFilter filter, int color) { this.filter = filter; this.color = color; }
    }
    private BackdropView backdrop;
    private Bitmap backdropCover;
    private boolean backdropCoverDirty;
    private int[] wallpaperSeeds;
    private int[] albumSeeds;
    private int albumToken;
    private Object lastCoverKey;
    private long lastFetchTime;
    private long lastAnimTime;
    private boolean attached, resumed, destroyed, applying, ticking;
    private int attachRetries;
    private ContentObserverBridge observerBridge;

    // Navigation wrapper state
    private ViewGroup navWrappedFor;
    private View[] navButtons;
    private LinearLayout[] navCells;
    private TextView[] navLabels;
    private View activeNavButton;
    private int lastNavLayoutSig = Integer.MIN_VALUE;
    private int lastNavBgSig = Integer.MIN_VALUE;
    private String lastPaletteSig = "";
    private String lastSettingsSig = "";
    private boolean sheetCallbackInstalled;
    private ViewTreeObserver.OnPreDrawListener sheetPreDraw;
    private java.lang.ref.WeakReference<View> sheetHolderRef;

    public interface Host {
        ThemeEngine getEngine();
    }

    public boolean isDestroyed() {
        return destroyed;
    }

    public ThemeEngine(Activity activity) {
        this.activity = activity;
        this.ids = UappIds.resolve(activity.getResources());
        this.settings = new UiSettings();
        this.wallpaperSeeds = PaletteExtractor.wallpaperSeeds(activity);
        this.palette = buildPalette(false);
    }

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    public void onCreate() {
        loadSettingsFromProvider();
        reloadRules(true);
        refreshPalette(false);
        if (!tryAttach()) scheduleAttachRetry();
    }

    public RuleEngine.RuleSet getRules() {
        return settings != null && settings.rulesEnabled ? rules : null;
    }

    public String getRulesError() {
        return rulesError;
    }

    public void onResume() {
        resumed = true;
        if (destroyed) return;
        refreshWallpaper();
        loadSettingsFromProvider();
        reloadRules(true);
        boolean paletteChanged = refreshPalette(false);
        LyricsController.setContext(activity);
        if (!attached) {
            if (!tryAttach()) { scheduleAttachRetry(); return; }
        }
        registerObserver();
        if (albumSeeds == null) processExistingArtwork();
        if (navWrappedFor != null) activeNavButton = activity.findViewById(ids.homeImageButton);
        consumePendingCover();
        applyAll(true);
        startTicker();
        if (paletteChanged && backdrop != null) {
            backdrop.setTheme(palette, settings.animations);
        }
    }

    public void onPause() {
        resumed = false;
        stopTicker();
        unregisterObserver();
    }

    public void onDestroy() {
        destroyed = true;
        stopTicker();
        unregisterObserver();
        if (backdrop != null) {
            ViewParentUtil.removeFromParent(backdrop);
        }
        try {
            if (sheetPreDraw != null && sheetHolderRef != null && sheetHolderRef.get() != null) {
                sheetHolderRef.get().getViewTreeObserver().removeOnPreDrawListener(sheetPreDraw);
            }
        } catch (Throwable ignored) {}
        ownedBg.clear();
        outlineRadii.clear();
        pressInstalled.clear();
        tintStates.clear();
        baseTextSizes.clear();
        ruleAppliedSig.clear();
        seekBarSig.clear();
        LyricsController.clear();
    }

    public void onConfigurationChanged() {
        refreshWallpaper();
        refreshPalette(settings.animations);
        applyAll(true);
    }

    private static class ViewParentUtil {
        static void removeFromParent(View v) {
            try {
                if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
            } catch (Throwable ignored) {}
        }
    }

    private void scheduleAttachRetry() {
        if (destroyed || attachRetries > 30) return;
        attachRetries++;
        main.postDelayed(() -> {
            if (destroyed) return;
            if (attached) return;
            if (tryAttach()) {
                consumePendingCover();
                applyAll(true);
                if (resumed) startTicker();
            } else {
                scheduleAttachRetry();
            }
        }, 150);
    }

    private boolean tryAttach() {
        if (attached || destroyed) return attached;
        View top = activity.findViewById(ids.topRelLayout);
        if (top == null) return false;
        ensureBackdrop(top);
        attached = true;
        if (resumed) registerObserver();
        processExistingArtwork();
        return true;
    }

    private void processExistingArtwork() {
        try {
            View big = activity.findViewById(ids.big_album_art);
            if (big instanceof ImageView) {
                ImageView iv = (ImageView) big;
                if (iv.getDrawable() != null) onImageViewChanged(iv, true);
            }
        } catch (Throwable ignored) {}
    }

    private void ensureBackdrop(View top) {
        if (top == null) return;
        if (backdrop == null) {
            backdrop = new BackdropView(activity);
            backdrop.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            backdrop.configure(palette, backdropCover, settings.blurEnabled, settings.blurStrength,
                    settings.particlesEnabled, settings.particleDensity, false, settings.animations);
        }
        if (backdrop.getParent() != top) {
            ViewParentUtil.removeFromParent(backdrop);
            ViewGroup topGroup = (ViewGroup) top;
            try {
                topGroup.addView(backdrop, 0, new android.widget.RelativeLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable t) {
                topGroup.addView(backdrop, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        backdrop.setVisibility(settings.enabled ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------------------------------------
    // Settings synchronization
    // ---------------------------------------------------------------------------------------------

    private void loadSettingsFromProvider() {
        UiSettings loaded = XposedSettingsReader.readSettings();
        lastFetchTime = SystemClock.uptimeMillis();
        if (loaded != null && !loaded.sameAs(settings)) settings = loaded;
    }

    private void checkSettings(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastFetchTime < 500) return;
        lastFetchTime = now;
        UiSettings loaded = XposedSettingsReader.readSettings();
        if (loaded == null) return;
        if (loaded.sameAs(settings)) return;
        settings = loaded;
        lastCoverKey = null;
        onSettingsChanged();
    }

    private void onSettingsChanged() {
        reloadRules(true);
        boolean paletteChanged = refreshPalette(true);
        lastNavLayoutSig = Integer.MIN_VALUE;
        lastNavBgSig = Integer.MIN_VALUE;
        lastNavOrderSig = Integer.MIN_VALUE;
        ruleAppliedSig.clear();
        seekBarSig.clear();
        applyAll(true);
        LyricsController.onSettingsChanged();
        if (backdrop != null) {
            backdrop.setTheme(palette, settings.animations && paletteChanged);
            int[] fx = effectiveBackdropFx();
            backdrop.setEffects(fx[0] != 0, fx[1], fx[2] != 0, fx[3], fx[4] != 0);
            backdrop.setParticleSpeed(fx[5]);
            consumePendingCover();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Editable rules file (hot reload, safe fallback)
    // ---------------------------------------------------------------------------------------------

    private void reloadRules(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastRulesCheck < 350) return;
        lastRulesCheck = now;
        if (!settings.rulesEnabled) {
            rules = null;
            rulesSig = "";
            rulesError = "";
            return;
        }
        try {
            RulesStore.Snapshot snap = RulesStore.readForUapp(activity);
            if (snap == null) {
                rulesSig = "";
                rules = new RuleEngine.RuleSet();
                rulesError = "";
                return;
            }
            String sig = snap.content.hashCode() + "|" + snap.content.length() + "|" + snap.path;
            if (sig.equals(rulesSig)) return;
            RuleEngine.Result res = RuleEngine.parse(snap.content);
            if (res.ok()) {
                rules = res.rules;
                rulesError = "";
                rulesSig = sig;
                log("rules loaded (" + res.count + ") from " + snap.path);
            } else {
                // Keep last valid rules; never crash or blank the UI.
                rulesError = res.error == null ? "Error de sintaxis" : res.error;
                rulesSig = sig;
                log("rules parse error, keeping previous valid rules: " + rulesError);
            }
        } catch (Throwable t) {
            rulesError = String.valueOf(t);
        }
    }

    private int[] effectiveBackdropFx() {
        // [blurEnabled, blurStrength, particlesEnabled, density, motion, particleSpeed]
        RuleEngine.RuleSet rs = getRules();
        RuleEngine.Rule bgRule = rs != null ? rs.resolve("background", "backdrop") : null;
        boolean blur = settings.blurEnabled;
        int blurStrength = settings.blurStrength;
        boolean particles = settings.particlesEnabled;
        int density = settings.particleDensity;
        boolean motion = settings.animations;
        int speed = settings.particleSpeed;
        if (bgRule != null) {
            if (bgRule.has("blur")) blur = RuleEngine.bool(bgRule.get("blur"), blur);
            if (bgRule.has("blurstrength", "blur")) {
                String v = bgRule.get("blurstrength");
                if (v != null) blurStrength = Math.round(RuleEngine.number(v, blurStrength));
            }
            if (bgRule.has("particles")) particles = RuleEngine.bool(bgRule.get("particles"), particles);
            if (bgRule.has("particledensity", "density")) density = Math.round(RuleEngine.number(bgRule.get("particledensity", "density"), density));
            if (bgRule.has("animations", "motion")) motion = RuleEngine.bool(bgRule.get("animations", "motion"), motion);
            if (bgRule.has("particlespeed", "speed")) speed = Math.round(RuleEngine.number(bgRule.get("particlespeed", "speed"), speed));
        }
        blurStrength = ColorUtils.clamp(blurStrength, 0, 100);
        density = ColorUtils.clamp(density, 0, 100);
        speed = ColorUtils.clamp(speed, 0, 200);
        return new int[]{blur ? 1 : 0, blurStrength, particles ? 1 : 0, density, motion ? 1 : 0, speed};
    }

    private void registerObserver() {
        if (observerBridge != null) return;
        try {
            observerBridge = new ContentObserverBridge(main, () -> {
                if (destroyed) return;
                checkSettings(true);
            });
            activity.getContentResolver().registerContentObserver(SettingsStore.URI, true, observerBridge);
        } catch (Throwable t) {
            observerBridge = null;
        }
    }

    private void unregisterObserver() {
        if (observerBridge == null) return;
        try { activity.getContentResolver().unregisterContentObserver(observerBridge); } catch (Throwable ignored) {}
        observerBridge = null;
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!resumed || destroyed) return;
            checkSettings(false);
            String prevSig = rulesSig;
            String prevErr = rulesError;
            reloadRules(false);
            if (!rulesSig.equals(prevSig) || !rulesError.equals(prevErr)) {
                lastNavLayoutSig = Integer.MIN_VALUE;
                lastNavBgSig = Integer.MIN_VALUE;
                ruleAppliedSig.clear();
                seekBarSig.clear();
                applyAll(true);
            } else {
                applyAll(false);
            }
            main.postDelayed(this, 450);
        }
    };

    private void startTicker() {
        if (ticking || destroyed) return;
        ticking = true;
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, 450);
    }

    private void stopTicker() {
        ticking = false;
        main.removeCallbacks(ticker);
    }

    // ---------------------------------------------------------------------------------------------
    // Palette
    // ---------------------------------------------------------------------------------------------

    private void refreshWallpaper() {
        try {
            int[] ws = PaletteExtractor.wallpaperSeeds(activity);
            if (ws != null) wallpaperSeeds = ws;
        } catch (Throwable ignored) {}
    }

    private ThemePalette buildPalette(boolean darkOverrideUnused) {
        boolean dark = PaletteExtractor.isDarkMode(activity, settings.themeMode);
        int[] wp = wallpaperSeeds != null ? wallpaperSeeds : PaletteExtractor.DEFAULT_SEEDS;
        int[] seeds;
        switch (settings.colorSource) {
            case "wallpaper":
                seeds = wp;
                break;
            case "custom": {
                float[] hsl = ColorUtils.toHsl(settings.customSeed);
                seeds = new int[]{settings.customSeed,
                        ColorUtils.hsl(hsl[0] + 40f, 0.62f, 0.56f),
                        ColorUtils.hsl(hsl[0] - 58f, 0.66f, 0.55f)};
                break;
            }
            case "album":
                seeds = albumSeeds != null ? albumSeeds : wp;
                break;
            case "auto":
            default:
                seeds = albumSeeds != null ? albumSeeds : wp;
                break;
        }
        return applyPaletteOverrides(ThemePalette.fromSeeds(dark, seeds[0], seeds[1], seeds[2]));
    }

    private ThemePalette applyPaletteOverrides(ThemePalette p) {
        if (p == null) return null;
        if (settings.colorAccent != 0) {
            p.primary = settings.colorAccent;
            p.seedPrimary = settings.colorAccent;
            p.aurora1 = settings.colorAccent;
            p.onPrimary = ColorUtils.contrast(0xFFFFFFFF, p.primary) >= 3.0f ? 0xFFFFFFFF : 0xFF111111;
        }
        if (settings.colorText != 0) p.onSurface = settings.colorText;
        if (settings.colorSubtitle != 0) p.onSurfaceVariant = settings.colorSubtitle;
        if (settings.colorBackground != 0) {
            p.background = settings.colorBackground;
            p.bgTop = ColorUtils.mix(settings.colorBackground, 0xFFFFFFFF, p.dark ? 0.06f : 0.04f);
            p.bgMid = settings.colorBackground;
            p.bgBottom = ColorUtils.mix(settings.colorBackground, 0xFF000000, p.dark ? 0.18f : 0.06f);
        }
        if (settings.colorCard != 0) {
            p.surfaceContainer = settings.colorCard;
            p.surfaceContainerHigh = ColorUtils.mix(settings.colorCard, p.dark ? 0xFFFFFFFF : 0xFF000000, 0.08f);
            p.surface = settings.colorCard;
        }
        if (settings.colorNav != 0) {
            p.glassNav = ColorUtils.setAlpha(settings.colorNav, Color.alpha(p.glassNav));
            p.surfaceContainerHigh = settings.colorNav;
        }
        if (settings.colorButton != 0) p.secondaryContainer = settings.colorButton;
        if (settings.colorLyrics != 0) p.onSurfaceVariant = ColorUtils.mix(p.onSurfaceVariant, settings.colorLyrics, 0.35f);
        if (settings.colorLyricsActive != 0) p.primary = ColorUtils.mix(p.primary, settings.colorLyricsActive, 0.25f);
        if (settings.colorProgress != 0) p.primary = ColorUtils.mix(p.primary, settings.colorProgress, 0.25f);
        return p;
    }

    /** @return true when the resulting palette changed. */
    private boolean refreshPalette(boolean animate) {
        ThemePalette np = buildPalette(false);
        String sig = paletteSig(np) + "|" + settings.sourceKey();
        boolean changed = palette == null || !sig.equals(lastPaletteSig);
        palette = np;
        lastPaletteSig = sig;
        if (backdrop != null) {
            backdrop.setTheme(np, animate && settings.animations);
            int[] fx = effectiveBackdropFx();
            backdrop.setEffects(fx[0] != 0, fx[1], fx[2] != 0, fx[3], fx[4] != 0);
            backdrop.setParticleSpeed(fx[5]);
        }
        return changed;
    }

    private static String paletteSig(ThemePalette p) {
        return p.dark + "|" + p.bgTop + "|" + p.bgBottom + "|" + p.primary + "|" + p.glassNav + "|" + p.onSurface + "|" + p.aurora1;
    }

    // ---------------------------------------------------------------------------------------------
    // Album art -> palette + blurred backdrop
    // ---------------------------------------------------------------------------------------------

    public void onImageViewChanged(ImageView view, boolean fromBig) {
        if (!attached || destroyed || view == null) return;
        int id = view.getId();
        if (id != ids.big_album_art && id != ids.album_art) return;
        if (id == ids.album_art && ids.big_album_art != 0) {
            // Only use mini artwork as a fallback when the big artwork is empty.
            View big = activity.findViewById(ids.big_album_art);
            if (big instanceof ImageView && ((ImageView) big).getDrawable() != null) return;
        }
        Drawable drawable = view.getDrawable();
        if (drawable == null) return;
        if (id == ids.big_album_art && drawable == lastCoverKey && albumSeeds != null) return;
        Bitmap src = bitmapFromDrawable(drawable);
        if (src == null) return;
        if (id == ids.big_album_art) lastCoverKey = drawable;
        final int token = ++albumToken;
        final Bitmap source = src;
        Thread th = new Thread(() -> {
            try {
                int[] seeds = PaletteExtractor.extractSeeds(source);
                Bitmap cover = coverFromBitmap(source, 360);
                Bitmap blurred = BackdropView.makeBlurredCover(cover, Math.max(30, settings.blurStrength));
                if (cover != null) cover.recycle();
                main.post(() -> {
                    if (destroyed || token != albumToken) {
                        if (blurred != null) blurred.recycle();
                        return;
                    }
                    boolean seedsChanged = seeds != null && !sameSeeds(albumSeeds, seeds);
                    if (seeds != null) albumSeeds = seeds;
                    if (blurred != null) {
                        backdropCover = blurred;
                        backdropCoverDirty = true;
                    }
                    boolean paletteChanged = refreshPalette(true);
                    consumePendingCover();
                    applyAll(true);
                    View big = activity.findViewById(ids.big_album_art);
                    if (big != null && settings.animations && fromBig) animateAlbumArt(big);
                    if (paletteChanged) {
                        lastNavLayoutSig = Integer.MIN_VALUE;
                        lastNavBgSig = Integer.MIN_VALUE;
                    }
                });
            } catch (Throwable ignored) {}
        }, "aurora-palette");
        th.setDaemon(true);
        th.start();
    }

    private void consumePendingCover() {
        if (!backdropCoverDirty || backdrop == null) return;
        backdropCoverDirty = false;
        backdrop.setCover(backdropCover);
    }

    private static boolean sameSeeds(int[] a, int[] b) {
        if (a == null || b == null) return false;
        return a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
    }

    private static Bitmap bitmapFromDrawable(Drawable d) {
        for (int depth = 0; d != null && depth < 5; depth++) {
            try {
                if (d instanceof BitmapDrawable) {
                    Bitmap b = ((BitmapDrawable) d).getBitmap();
                    if (b != null && !b.isRecycled()) return b;
                }
                if (d instanceof android.graphics.drawable.TransitionDrawable) {
                    android.graphics.drawable.TransitionDrawable td = (android.graphics.drawable.TransitionDrawable) d;
                    Drawable layer = td.getNumberOfLayers() > 1 ? td.getDrawable(td.getNumberOfLayers() - 1) : td.getDrawable(0);
                    if (layer != null) { d = layer; continue; }
                }
                if (d instanceof android.graphics.drawable.LayerDrawable) {
                    android.graphics.drawable.LayerDrawable ld = (android.graphics.drawable.LayerDrawable) d;
                    Drawable best = null;
                    for (int i = 0; i < ld.getNumberOfLayers(); i++) {
                        Drawable layer = ld.getDrawable(i);
                        if (layer != null) best = layer;
                    }
                    if (best != null) { d = best; continue; }
                }
                if (Build.VERSION.SDK_INT >= 23 && d instanceof android.graphics.drawable.DrawableWrapper) {
                    Drawable inner = ((android.graphics.drawable.DrawableWrapper) d).getDrawable();
                    if (inner != null) { d = inner; continue; }
                }
                // Custom drawables such as UAPP's xi4 keep the actual Bitmap in a field.
                for (java.lang.reflect.Field f : d.getClass().getDeclaredFields()) {
                    if (Bitmap.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object v = f.get(d);
                        if (v instanceof Bitmap && !((Bitmap) v).isRecycled()) return (Bitmap) v;
                    }
                }
            } catch (Throwable ignored) {}
            return null;
        }
        return null;
    }

    /** Center-crops a software copy so we never retain the full-size artwork. */
    private static Bitmap coverFromBitmap(Bitmap src, int side) {
        try {
            if (src == null) return null;
            Bitmap software = src;
            if (src.getConfig() == Bitmap.Config.HARDWARE) {
                software = src.copy(Bitmap.Config.ARGB_8888, false);
            }
            int w = software.getWidth(), h = software.getHeight();
            int s = Math.min(w, h);
            int sx = (w - s) / 2, sy = (h - s) / 2;
            Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(out);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(software, new android.graphics.Rect(sx, sy, sx + s, sy + s),
                    new android.graphics.Rect(0, 0, side, side), p);
            if (software != src) software.recycle();
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private void animateAlbumArt(View albumArt) {
        try {
            albumArt.animate().cancel();
            albumArt.setAlpha(0.45f);
            albumArt.setScaleX(0.955f);
            albumArt.setScaleY(0.955f);
            albumArt.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(460).setInterpolator(new DecelerateInterpolator(1.4f)).start();
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------------
    // Apply everything
    // ---------------------------------------------------------------------------------------------

    public void requestApplyNow() {
        if (destroyed) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            checkSettings(false);
            if (attached) applyAll(false);
            else if (tryAttach()) { consumePendingCover(); applyAll(true); }
        } else {
            main.post(() -> {
                checkSettings(false);
                if (attached) applyAll(false);
                else if (tryAttach()) { consumePendingCover(); applyAll(true); }
            });
        }
    }

    public void applyAll(boolean force) {
        if (destroyed || applying || !attached) return;
        applying = true;
        try {
            ThemePalette p = palette;
            if (p == null) return;
            applyWindow();
            View top = activity.findViewById(ids.topRelLayout);
            if (top == null) return;
            ensureBackdrop(top);
            if (backdrop != null) {
                if (backdrop.getVisibility() != (settings.enabled ? View.VISIBLE : View.GONE)) {
                    backdrop.setVisibility(settings.enabled ? View.VISIBLE : View.GONE);
                }
                if (force) {
                    int[] fx = effectiveBackdropFx();
                    backdrop.setEffects(fx[0] != 0, fx[1], fx[2] != 0, fx[3], fx[4] != 0);
                    backdrop.setParticleSpeed(fx[5]);
                }
            }
            if (!settings.enabled) return;
            setBgColor(top, Color.TRANSPARENT, "top-transparent");

            View toolbar = activity.findViewById(ids.toolbar);
            if (toolbar != null) toolbar.setVisibility(settings.showToolbar ? View.VISIBLE : View.GONE);
            styleToolbar(toolbar);

            View drawer = activity.findViewById(ids.drawer_layout);
            if (drawer != null) setBgColor(drawer, Color.TRANSPARENT, "drawer-transparent");

            ViewGroup fragmentContainer = null;
            View fc = activity.findViewById(ids.fragment_container);
            if (fc instanceof ViewGroup) fragmentContainer = (ViewGroup) fc;
            styleFragmentContainer(fc);
            if (fragmentContainer != null) styleBrowse(fragmentContainer);

            View coord = activity.findViewById(ids.coordinatorLayout);
            if (coord != null) setBgColor(coord, Color.TRANSPARENT, "coord-transparent");

            ViewGroup holder = null;
            View h = activity.findViewById(ids.mini_player_fragment_container);
            if (h instanceof ViewGroup) holder = (ViewGroup) h;
            if (holder != null) {
                setBgColor(holder, Color.TRANSPARENT, "holder-transparent");
                installSheetCallback(holder, coord);
                if (holder.getChildCount() > 0) {
                    View songRoot = holder.getChildAt(0);
                    styleNowPlaying(songRoot);
                    View controls = songRoot.findViewById(ids.controls_container);
                    View miniRoot = controls != null ? controls.findViewById(ids.rel_layout) : null;
                    styleMiniPlayer(controls, miniRoot);
                }
            }

            LinearLayout nav = null;
            View n = activity.findViewById(ids.bottom_navigation);
            if (n instanceof LinearLayout) nav = (LinearLayout) n;
            styleBottomNav(nav);

            View navigation = activity.findViewById(ids.navigation);
            styleDrawer(navigation);

            // Per-element rules pass (applies to any view id/class, including tiny elements).
            View contentRoot = activity.findViewById(android.R.id.content);
            RuleEngine.RuleSet rs = getRules();
            if (contentRoot != null && rs != null && !rs.isEmpty()) applyGenericRules(contentRoot, 0);
        } catch (Throwable t) {
            log("applyAll error: " + t);
        } finally {
            applying = false;
        }
    }

    private void applyWindow() {
        try {
            Window w = activity.getWindow();
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                w.setStatusBarContrastEnforced(false);
                w.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(palette.dark ? 0 : mask, mask);
                }
            } else {
                View decor = w.getDecorView();
                int flags = decor.getSystemUiVisibility();
                int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                flags = palette.dark ? (flags & ~light) : (flags | light);
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------------
    // Toolbar & drawer
    // ---------------------------------------------------------------------------------------------

    private void styleToolbar(View toolbar) {
        if (toolbar == null) return;
        RuleEngine.Rule tr = ruleFor(toolbar, "toolbar");
        if (tr != null && (tr.has("background", "bg", "fill") || tr.has("glass", "glassstyle"))) {
            String glass = glassStyleFor(tr);
            int fill = tr.has("background", "bg", "fill") ? RuleEngine.color(tr.get("background", "bg", "fill"), palette, Color.TRANSPARENT) : Color.TRANSPARENT;
            String sig = "tb|" + fill + "|" + glass + "|" + settings.glassIntensity;
            Drawable old = ownedBg.get(toolbar);
            if (old == null || !sig.equals(toolbar.getTag(0x7f990002)) || toolbar.getBackground() != old) {
                Drawable d = glassContent(fill, 0f, Color.TRANSPARENT, 0f, glass);
                toolbar.setBackground(d);
                ownedBg.put(toolbar, d);
                toolbar.setTag(0x7f990002, sig);
            }
        } else {
            setBgColor(toolbar, Color.TRANSPARENT, "toolbar-transparent");
        }
        // The toolbar must not float above the expanded player sheet.
        if (toolbar.getElevation() != 0f) toolbar.setElevation(0f);
        if (toolbar.getTranslationZ() != 0f) toolbar.setTranslationZ(0f);
        try {
            XposedHelpers.callMethod(toolbar, "setTitleTextColor", palette.onSurface);
            XposedHelpers.callMethod(toolbar, "setSubtitleTextColor", palette.onSurfaceVariant);
        } catch (Throwable ignored) {}
        String sig = "overflow|" + palette.onSurface;
        if (!sig.equals(toolbar.getTag(0x7f990002))) {
            try {
                Drawable ov = (Drawable) XposedHelpers.callMethod(toolbar, "getOverflowIcon");
                if (ov != null) {
                    ov = ov.mutate();
                    ov.setColorFilter(palette.onSurface, PorterDuff.Mode.SRC_IN);
                    XposedHelpers.callMethod(toolbar, "setOverflowIcon", ov);
                    toolbar.setTag(0x7f990002, sig);
                }
            } catch (Throwable ignored) {}
        }
        // Title & menu text.
        styleToolbarTexts(toolbar, 0);
        // Tint nav + action icons and give the nav button a glass circle.
        tintToolbarIcons(toolbar, 0);
    }

    private void styleToolbarTexts(View v, int depth) {
        if (v == null || depth > 6) return;
        if (v instanceof TextView) {
            int id = v.getId();
            if (id != ids.line1 && id != ids.line2) {
                styleText((TextView) v, palette.onSurface, 700);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) styleToolbarTexts(g.getChildAt(i), depth + 1);
        }
    }

    private void tintToolbarIcons(View v, int depth) {
        if (v == null || depth > 6) return;
        if (v instanceof ImageButton) {
            tintIcon((ImageView) v, palette.onSurface);
            styleGlassIconButton((ImageButton) v, "tb|" + palette.glass + "|" + palette.onSurface,
                    palette.glass, dp(22), palette.divider, palette.onSurface, true);
            installPress(v, false);
        } else if (v instanceof ImageView) {
            int id = v.getId();
            // Do not tint content images; toolbar icons are action icons.
            if (id == 0 || !isBrowseMediaImage(id)) {
                tintIcon((ImageView) v, palette.onSurface);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tintToolbarIcons(g.getChildAt(i), depth + 1);
        }
    }

    private boolean isBrowseMediaImage(int id) {
        return id == ids.icon || id == ids.album_art || id == ids.big_album_art || id == ids.hiresAudio || id == ids.hiresAudioImageView;
    }

    private void styleDrawer(View navigation) {
        if (navigation == null) return;
        RuleEngine.Rule r = ruleFor(navigation, "drawer");
        String glass = glassStyleFor(r);
        int fill = ColorUtils.alpha(palette.surface, 0.985f);
        float radiusDp = 26f;
        if (r != null) {
            if (r.has("background", "bg", "fill")) fill = RuleEngine.color(r.get("background", "bg", "fill"), palette, fill);
            if (r.has("radius", "cornerradius")) radiusDp = RuleEngine.number(r.get("radius", "cornerradius"), radiusDp);
        }
        String sig = "drawer|" + fill + "|" + glass + "|" + settings.glassIntensity + "|" + palette.primary + "|" + palette.onSurface + "|" + radiusDp;
        if (sig.equals(navigation.getTag(0x7f990002))) return;
        try {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(brightenForGlass(fill, glass));
            bg.setCornerRadii(new float[]{0, 0, dp(radiusDp), dp(radiusDp), dp(radiusDp), dp(radiusDp), 0, 0});
            navigation.setBackground(bg);
            navigation.setElevation(dp(16));
            int[][] states = new int[][]{{android.R.attr.state_checked}, {}};
            ColorStateList tint = new ColorStateList(states, new int[]{palette.primary, palette.onSurface});
            XposedHelpers.callMethod(navigation, "setItemTextColor", tint);
            XposedHelpers.callMethod(navigation, "setItemIconTint", tint);
            try {
                GradientDrawable item = new GradientDrawable();
                item.setColor(palette.primaryContainer);
                item.setCornerRadius(dp(16));
                RippleDrawable rip = new RippleDrawable(ColorStateList.valueOf(ColorUtils.alpha(palette.primary, 0.22f)), item, null);
                XposedHelpers.callMethod(navigation, "setItemBackground", rip);
            } catch (Throwable ignored) {}
            navigation.setTag(0x7f990002, sig);
        } catch (Throwable ignored) {}
        styleDrawerTexts(navigation, 0);
    }

    private void styleDrawerTexts(View v, int depth) {
        if (v == null || depth > 7) return;
        if (v instanceof TextView) {
            // Let ColorStateList handle checked item colour; only typography is forced here.
            TextView tv = (TextView) v;
            if (tv.getId() == android.R.id.text1 || tv.getClass().getName().contains("CheckedTextView")) {
                // NavigationMenuItemView texts use itemTextColor state list.
            } else {
                styleText(tv, palette.onSurface, 500);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) styleDrawerTexts(g.getChildAt(i), depth + 1);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Browse / lists
    // ---------------------------------------------------------------------------------------------

    private void styleFragmentContainer(View fc) {
        if (fc == null) return;
        RuleEngine.Rule r = ruleFor(fc, "browse", "card");
        String glass = glassStyleFor(r);
        int fill = palette.glassList;
        float radiusDp = settings.cornerCards;
        if (r != null) {
            if (r.has("background", "bg", "fill")) fill = RuleEngine.color(r.get("background", "bg", "fill"), palette, fill);
            if (r.has("radius", "cornerradius")) radiusDp = RuleEngine.number(r.get("radius", "cornerradius"), radiusDp);
        }
        int fillC = brightenForGlass(fill, glass);
        String sig = "fc|" + fillC + "|" + glass + "|" + settings.glassIntensity + "|" + dp(radiusDp) + "|" + palette.divider;
        Drawable old = ownedBg.get(fc);
        if (old != null && sig.equals(fc.getTag(0x7f990002)) && fc.getBackground() == old) return;
        Drawable g = glassContent(fillC, dp(radiusDp), ColorUtils.alpha(palette.onSurface, 0.08f), Math.max(1, dp(1)), glass);
        fc.setBackground(g);
        ownedBg.put(fc, g);
        fc.setTag(0x7f990002, sig);
    }

    private void styleBrowse(ViewGroup container) {
        if (container == null) return;
        if (container.getChildCount() > 0) {
            View child = container.getChildAt(0);
            if (child instanceof ViewGroup) {
                clearBrowseRootBackgrounds((ViewGroup) child);
            }
        }
        styleBrowseTree(container, 0);
    }

    private void clearBrowseRootBackgrounds(ViewGroup root) {
        // Only the direct browse fragment root; specific list containers are cleared below.
        setBgColorIfOpaque(root, Color.TRANSPARENT, "browse-root");
        View lv = root.findViewById(ids.listViewForBiggerThumb);
        if (lv != null) setBgColorIfOpaque(lv, Color.TRANSPARENT, "browse-list");
        View lv2 = root.findViewById(ids.listView);
        if (lv2 != null) setBgColorIfOpaque(lv2, Color.TRANSPARENT, "browse-list2");
        View alpha = root.findViewById(ids.alphabetView);
        if (alpha != null) setBgColorIfOpaque(alpha, Color.TRANSPARENT, "browse-alpha");
    }

    /** Only replaces opaque backgrounds so we do not clobber UAPP's selection ripples. */
    private void setBgColorIfOpaque(View v, int color, String sigBase) {
        Drawable bg = v.getBackground();
        if (bg == null) return;
        if (bg instanceof ColorDrawable) {
            int c = ((ColorDrawable) bg).getColor();
            if (Color.alpha(c) == 255) setBgColor(v, color, sigBase);
        } else if (bg instanceof GradientDrawable) {
            // Gradients may be UAPP's selection backgrounds; leave them alone.
            return;
        }
    }

    private void styleBrowseTree(View v, int depth) {
        if (v == null || depth > 24) return;
        int id = v.getId();
        String cn = v.getClass().getName();
        if (cn.endsWith("TabLayout")) {
            styleTabLayout(v);
        }
        if (cn.contains(".Chip") || cn.endsWith("Chip")) {
            styleChip(v);
            return;
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            if (isInsideClass(v, "TabLayout")) {
                boolean sel = tv.isSelected();
                styleText(tv, sel ? palette.primary : palette.onSurfaceVariant, sel ? 700 : 500);
                return;
            }
            if (id == ids.line1) {
                RuleEngine.Rule lr = ruleFor(tv, "list_title", "list_item");
                styleText(tv, ruleColor(lr, "color", palette.onSurface), 600);
            } else if (id == ids.line2 || id == ids.line3) {
                RuleEngine.Rule lr = ruleFor(tv, "list_subtitle", "list_item");
                styleText(tv, ruleColor(lr, "color", palette.onSurfaceVariant), 400);
            } else if (id == ids.duration) {
                styleText(tv, palette.onSurfaceVariant, 500);
            } else if (id == ids.titleLine) {
                styleText(tv, palette.onSurfaceVariant, 600);
            } else if (id == ids.titleTextView) {
                styleText(tv, palette.onSurface, 700);
            } else {
                styleText(tv, palette.onSurface, 400);
            }
            if (tv.isClickable() && tv.getBackground() != null && id != ids.line1 && id != ids.line2
                    && id != ids.line3 && id != ids.titleTextView && id != ids.duration) {
                stylePillTextButton(tv);
            }
            return;
        }
        if (v instanceof ImageButton) {
            tintIcon((ImageView) v, palette.onSurface);
            return;
        }
        if (v instanceof ImageView) {
            if (id == ids.popup_menu || id == ids.checkboxIcon) {
                tintIcon((ImageView) v, id == ids.checkboxIcon ? palette.primary : palette.onSurfaceVariant);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) styleBrowseTree(g.getChildAt(i), depth + 1);
        }
    }

    private boolean isInsideClass(View v, String simpleNamePart) {
        try {
            android.view.ViewParent p = v.getParent();
            int guard = 0;
            while (p != null && guard++ < 6) {
                if (p.getClass().getName().contains(simpleNamePart)) return true;
                p = p.getParent();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void styleTabLayout(View tabLayout) {
        String sig = "tabs|" + palette.primary + "|" + palette.onSurfaceVariant + "|" + dp(3);
        if (sig.equals(tabLayout.getTag(0x7f990004))) return;
        try {
            ColorStateList colors = new ColorStateList(
                    new int[][]{{android.R.attr.state_selected}, {}},
                    new int[]{palette.primary, palette.onSurfaceVariant});
            XposedHelpers.callMethod(tabLayout, "setSelectedTabIndicatorColor", palette.primary);
            XposedHelpers.callMethod(tabLayout, "setTabTextColors", colors);
            XposedHelpers.callMethod(tabLayout, "setSelectedTabIndicatorHeight", dp(3));
            tabLayout.setBackgroundColor(Color.TRANSPARENT);
            tabLayout.setTag(0x7f990004, sig);
        } catch (Throwable ignored) {}
    }

    private void styleChip(View chip) {
        String sig = "chip|" + palette.primaryContainer + "|" + palette.onPrimaryContainer + "|" + dp(settings.cornerCards);
        if (!sig.equals(chip.getTag(0x7f990004))) {
            try {
                XposedHelpers.callMethod(chip, "setChipBackgroundColor", ColorStateList.valueOf(palette.primaryContainer));
                XposedHelpers.callMethod(chip, "setChipStrokeColor", ColorStateList.valueOf(Color.TRANSPARENT));
                XposedHelpers.callMethod(chip, "setChipStrokeWidth", 0f);
                try { XposedHelpers.callMethod(chip, "setChipCornerRadius", (float) dp(Math.min(22, Math.max(10, settings.cornerCards / 2 + 4)))); } catch (Throwable ignored) {}
                XposedHelpers.callMethod(chip, "setRippleColor", ColorStateList.valueOf(ColorUtils.alpha(palette.onPrimaryContainer, 0.20f)));
                chip.setTag(0x7f990004, sig);
            } catch (Throwable ignored) {}
        }
        if (chip instanceof TextView) styleText((TextView) chip, palette.onPrimaryContainer, 600);
    }

    private void stylePillTextButton(TextView tv) {
        try {
            String glass = settings.glassStyle;
            int fill = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.72f) : ColorUtils.alpha(0xFFFFFFFF, 0.62f);
            int radius = dp(Math.min(22f, settings.cornerButtons));
            String sig = "pilltext|" + fill + "|" + glass + "|" + settings.glassIntensity + "|" + palette.onSurface + "|" + radius;
            Drawable old = ownedBg.get(tv);
            if (old == null || !sig.equals(tv.getTag(0x7f990002)) || tv.getBackground() != old) {
                Drawable content = glassContent(fill, radius, palette.divider, Math.max(1, dp(1)), glass);
                RippleDrawable rip = new RippleDrawable(ColorStateList.valueOf(ColorUtils.alpha(palette.onSurface, 0.16f)), content, null);
                tv.setBackground(rip);
                ownedBg.put(tv, rip);
                tv.setTag(0x7f990002, sig);
            }
            styleText(tv, palette.onSurface, 600);
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------------
    // Mini player
    // ---------------------------------------------------------------------------------------------

    private void styleMiniPlayer(View controls, View miniRoot) {
        if (controls == null || miniRoot == null) return;
        try {
            if (controls.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) controls.getParent();
                // Keep the mini player card above the album art that lives just below it in the sheet.
                if (parent.indexOfChild(controls) != parent.getChildCount() - 1) controls.bringToFront();
                ViewGroup.LayoutParams clp = controls.getLayoutParams();
                if (clp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) clp;
                    int side = dp(settings.edgeMargin);
                    if (mlp.leftMargin != side || mlp.rightMargin != side || mlp.topMargin != 0) {
                        mlp.leftMargin = side;
                        mlp.rightMargin = side;
                        mlp.topMargin = 0;
                        controls.setLayoutParams(mlp);
                    }
                }
            }
        } catch (Throwable ignored) {}
        RuleEngine.Rule mr = ruleFor(controls, "mini_player");
        int cardColor = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.95f)
                : ColorUtils.alpha(palette.surface, 0.96f);
        if (settings.colorCard != 0) cardColor = ColorUtils.setAlpha(settings.colorCard, palette.dark ? 240 : 246);
        float radiusDp = settings.cornerMini;
        if (mr != null) {
            if (mr.has("background", "bg", "fill")) cardColor = RuleEngine.color(mr.get("background", "bg", "fill"), palette, cardColor);
            if (mr.has("radius", "cornerradius")) radiusDp = RuleEngine.number(mr.get("radius", "cornerradius"), radiusDp);
        }
        String cardSig = "mini-card|" + cardColor + "|" + palette.dark + "|" + dp(radiusDp);
        applyCard(controls, dp(radiusDp), cardColor, dp(18), cardSig, "mini_player");
        setBgColor(miniRoot, Color.TRANSPARENT, "mini-root");

        View art = miniRoot.findViewById(ids.album_art);
        if (art != null) {
            RuleEngine.Rule ar = ruleFor(art, "mini_album_art");
            float rad = Math.max(8, Math.round(settings.cornerAlbum * 0.42f));
            if (ar != null && ar.has("radius", "cornerradius")) rad = RuleEngine.number(ar.get("radius", "cornerradius"), rad);
            applyRoundedOutline(art, dp(rad), dp(3));
        }

        View title = miniRoot.findViewById(ids.title);
        View artist = miniRoot.findViewById(ids.artist);
        RuleEngine.Rule tr = ruleFor(title, "mini_title");
        int titleColor = ruleColor(tr, "color", palette.onSurface);
        if (title != null) styleTextTree(title, titleColor, tr != null && tr.has("weight", "fontweight")
                ? Math.round(RuleEngine.number(tr.get("weight", "fontweight"), 600)) : 600);
        RuleEngine.Rule ar2 = ruleFor(artist, "mini_artist");
        int artistColor = ruleColor(ar2, "color", palette.onSurfaceVariant);
        if (artist != null) styleTextTree(artist, artistColor, ar2 != null && ar2.has("weight", "fontweight")
                ? Math.round(RuleEngine.number(ar2.get("weight", "fontweight"), 400)) : 400);
        View freq1 = miniRoot.findViewById(ids.frequency1);
        View freq2 = miniRoot.findViewById(ids.frequency2);
        if (freq1 instanceof TextView) { TextView tv = (TextView) freq1; styleText(tv, palette.onSurfaceVariant, 500); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); }
        if (freq2 instanceof TextView) { TextView tv = (TextView) freq2; styleText(tv, palette.onSurfaceVariant, 400); tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); }
        for (int id : new int[]{ids.logo, ids.state, ids.bitperfectImageView}) {
            View iv = miniRoot.findViewById(id);
            if (iv instanceof ImageView) tintIcon((ImageView) iv, palette.onSurfaceVariant);
        }
        View cart = miniRoot.findViewById(ids.shopping_cart);
        if (cart instanceof ImageView) tintIcon((ImageView) cart, palette.primary);
        View play = miniRoot.findViewById(ids.play_pause);
        if (play instanceof ImageButton) {
            ImageButton ib = (ImageButton) play;
            styleCircleButton(ib, "mini-play|" + palette.primaryContainer + "|" + palette.onPrimaryContainer,
                    palette.primaryContainer, palette.onPrimaryContainer, palette.onPrimaryContainer, dp(15), dp(3), dp(56));
            installPress(ib, false);
        }
    }

    private void styleMiniTextsPlaceholder() {}

    private void installSheetCallback(ViewGroup holder, View coordinator) {
        if (sheetCallbackInstalled || holder == null) return;
        try {
            final View coord = coordinator != null ? coordinator : (View) holder.getParent();
            if (coord == null) return;
            sheetHolderRef = new java.lang.ref.WeakReference<>(holder);
            sheetPreDraw = new ViewTreeObserver.OnPreDrawListener() {
                private float lastOffset = -1f;
                @Override
                public boolean onPreDraw() {
                    try {
                        int coordH = coord.getHeight();
                        int top = holder.getTop();
                        int peek = dp(66);
                        float off;
                        if (coordH <= peek || top <= 1) off = 1f;
                        else off = 1f - (top - 0) / (float) (coordH - peek);
                        off = ColorUtils.clamp(off, 0f, 1f);
                        if (Math.abs(off - lastOffset) > 0.01f) {
                            lastOffset = off;
                            applySheetOffset(off);
                        }
                    } catch (Throwable ignored) {}
                    return true;
                }
            };
            holder.getViewTreeObserver().addOnPreDrawListener(sheetPreDraw);
            sheetCallbackInstalled = true;
            applySheetOffset(1f - (coord.getHeight() > 0 ? Math.max(0f, holder.getTop() / (float) Math.max(1, coord.getHeight() - dp(66))) : 0f));
        } catch (Throwable t) {
            log("sheet observer unavailable: " + t);
        }
    }

    /** Fades out the browse layer while the now-playing sheet slides over it. */
    private void applySheetOffset(float offset) {
        try {
            if (destroyed) return;
            float clamped = ColorUtils.clamp(offset, 0f, 1f);
            View fc = activity.findViewById(ids.fragment_container);
            if (fc == null) return;
            float alpha = 1f - clamped;
            if (Math.abs(fc.getAlpha() - alpha) > 0.01f) fc.setAlpha(alpha);
            int want = alpha <= 0.01f ? View.INVISIBLE : View.VISIBLE;
            if (fc.getVisibility() != want && (want == View.VISIBLE || alpha <= 0.01f)) fc.setVisibility(want);
            View toolbar = activity.findViewById(ids.toolbar);
            if (toolbar != null && Math.abs(toolbar.getAlpha() - alpha) > 0.01f) {
                toolbar.setAlpha(alpha);
            }
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------------
    // Now playing (full player sheet)
    // ---------------------------------------------------------------------------------------------

    private void styleNowPlaying(View root) {
        if (root == null) return;
        RuleEngine.Rule nr = ruleFor(root, "now_playing");
        if (nr != null && nr.has("background", "bg", "fill")) {
            int bg = RuleEngine.color(nr.get("background", "bg", "fill"), palette, Color.TRANSPARENT);
            setBgColor(root, bg, "song-root-rule");
        } else if (root instanceof ViewGroup) setBgColor(root, Color.TRANSPARENT, "song-root");

        View bigArt = root.findViewById(ids.big_album_art);
        if (bigArt != null) {
            bigArt.setVisibility(settings.showAlbumArt ? View.VISIBLE : View.GONE);
            // No elevation here: the album art sits below the mini player in the same sheet and
            // must never be promoted above the mini player card.
            RuleEngine.Rule artRule = ruleFor(bigArt, "album_art");
            float artRadius = settings.cornerAlbum;
            if (artRule != null && artRule.has("radius", "cornerradius")) {
                artRadius = RuleEngine.number(artRule.get("radius", "cornerradius"), artRadius);
            }
            applyRoundedOutline(bigArt, dp(artRadius), 0f);
            setBgColor(bigArt, Color.TRANSPARENT, "big-art-bg");
            ViewGroup.LayoutParams blp = bigArt.getLayoutParams();
            if (blp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) blp;
                int m = dp(settings.contentPadding);
                if (mlp.leftMargin != m || mlp.rightMargin != m) {
                    mlp.leftMargin = m; mlp.rightMargin = m;
                    bigArt.setLayoutParams(mlp);
                }
            }
        }
        View hires = root.findViewById(ids.hiresAudio);
        if (hires instanceof ImageView) tintIcon((ImageView) hires, palette.onSurface);

        // Buttons under the album cover.
        ViewGroup buttons = null;
        View bv = root.findViewById(ids.buttonsLayout);
        if (bv instanceof ViewGroup) buttons = (ViewGroup) bv;
        if (buttons != null) {
            for (int id : new int[]{ids.addToPlayListButton, ids.ratingButton, ids.lyricsButton, ids.menuButton}) {
                View v = buttons.findViewById(id);
                if (v instanceof ImageButton) {
                    int actFill = settings.colorButton != 0
                            ? ColorUtils.setAlpha(settings.colorButton, palette.dark ? 200 : 180)
                            : (palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.72f) : ColorUtils.alpha(0xFFFFFFFF, 0.62f));
                    styleGlassIconButton((ImageButton) v, "act|" + actFill + "|" + palette.onSurface + "|" + dp(settings.cornerButtons),
                            actFill, Math.min(dp(settings.cornerButtons), dp(24)), palette.divider, palette.onSurface, false);
                    installPress(v, false);
                }
            }
            // Keep the lyrics button reachable whenever native/extracted lyrics are available
            // (UAPP sometimes resolves embedded metadata after its own visibility pass).
            View lb = buttons.findViewById(ids.lyricsButton);
            if (lb != null) {
                LrcParser.Song cs = LyricsController.currentSong();
                String raw = LyricsController.state().raw;
                boolean has = (cs != null && !cs.isEmpty()) || (raw != null && raw.trim().length() > 0);
                if (has && lb.getVisibility() != View.VISIBLE) lb.setVisibility(View.VISIBLE);
            }
        }

        // Lyrics container.
        View lyricsContainer = root.findViewById(ids.lyricsContainer);
        if (lyricsContainer != null) {
            RuleEngine.Rule lcRule = ruleFor(lyricsContainer, "lyrics_card");
            float lcRadius = settings.cornerLyrics;
            int lcColor = palette.dark ? ColorUtils.alpha(palette.surfaceContainer, 0.88f) : ColorUtils.alpha(palette.surface, 0.92f);
            if (settings.colorCard != 0) lcColor = ColorUtils.setAlpha(settings.colorCard, palette.dark ? 225 : 235);
            if (lcRule != null) {
                if (lcRule.has("radius", "cornerradius")) lcRadius = RuleEngine.number(lcRule.get("radius", "cornerradius"), lcRadius);
                if (lcRule.has("background", "bg", "fill")) lcColor = RuleEngine.color(lcRule.get("background", "bg", "fill"), palette, lcColor);
            }
            String sig = "lyrics-card|" + lcColor + "|" + palette.dark + "|" + dp(lcRadius);
            applyCard(lyricsContainer, dp(lcRadius), lcColor, dp(4), sig, "lyrics_card");
            ViewGroup.LayoutParams llp = lyricsContainer.getLayoutParams();
            if (llp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) llp;
                int m = dp(settings.contentPadding);
                if (mlp.leftMargin != m || mlp.rightMargin != m) {
                    mlp.leftMargin = m; mlp.rightMargin = m;
                    lyricsContainer.setLayoutParams(mlp);
                }
            }
        }
        View lyrics = root.findViewById(ids.lyricsView);
        if (lyrics != null) styleLyrics(lyrics);

        // Song info.
        View title = root.findViewById(ids.title);
        // Note: root.findViewById returns the mini player title first. Find the one inside ids.content.
        View content = root.findViewById(ids.content);
        if (content != null) {
            ViewGroup.LayoutParams clp = content.getLayoutParams();
            if (clp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) clp;
                int m = dp(settings.contentPadding);
                if (mlp.leftMargin != m || mlp.rightMargin != m) {
                    mlp.leftMargin = m; mlp.rightMargin = m;
                    content.setLayoutParams(mlp);
                }
            }
        }
        if (content instanceof ViewGroup) {
            View t = content.findViewById(ids.title);
            if (t != null) {
                RuleEngine.Rule tr = ruleFor(t, "title");
                styleTextTree(t, ruleColor(tr, "color", palette.onSurface),
                        tr != null && tr.has("weight", "fontweight") ? Math.round(RuleEngine.number(tr.get("weight", "fontweight"), 700)) : 700);
            }
            View s1 = content.findViewById(ids.subtitle);
            if (s1 != null) {
                RuleEngine.Rule sr = ruleFor(s1, "subtitle");
                styleTextTree(s1, ruleColor(sr, "color", palette.onSurfaceVariant),
                        sr != null && sr.has("weight", "fontweight") ? Math.round(RuleEngine.number(sr.get("weight", "fontweight"), 500)) : 500);
            }
            View s2 = content.findViewById(ids.subtitle2);
            if (s2 != null) {
                RuleEngine.Rule sr2 = ruleFor(s2, "subtitle2");
                styleTextTree(s2, ruleColor(sr2, "color", palette.primary),
                        sr2 != null && sr2.has("weight", "fontweight") ? Math.round(RuleEngine.number(sr2.get("weight", "fontweight"), 500)) : 500);
            }
        }
        View content2 = root.findViewById(ids.content2);
        if (content2 instanceof ViewGroup) {
            int[] tids = {ids.text1, ids.text2, ids.text3};
            for (int id : tids) {
                View tv = content2.findViewById(id);
                if (tv instanceof TextView) styleText((TextView) tv, palette.onSurface, 400);
            }
            View cart = content2.findViewById(ids.shopping_cart);
            if (cart instanceof ImageView) tintIcon((ImageView) cart, palette.primary);
        }

        // Seek bar with custom thickness / rounded track.
        View seek = root.findViewById(ids.seekBar);
        View cur = root.findViewById(ids.currentTime);
        View dur = root.findViewById(ids.duration);
        int progressVis = settings.showProgress ? View.VISIBLE : View.GONE;
        if (seek != null && seek.getVisibility() != progressVis) seek.setVisibility(progressVis);
        if (cur != null && cur.getVisibility() != progressVis) cur.setVisibility(progressVis);
        if (dur != null && dur.getVisibility() != progressVis) dur.setVisibility(progressVis);
        if (seek instanceof SeekBar) styleSeekBar((SeekBar) seek);
        if (cur instanceof TextView) styleText((TextView) cur, palette.onSurfaceVariant, 500);
        if (dur instanceof TextView) styleText((TextView) dur, palette.onSurfaceVariant, 500);

        // Transport controls.
        View transport = root.findViewById(ids.transport_controls);
        if (transport != null) {
            transport.setVisibility(settings.showTransport ? View.VISIBLE : View.GONE);
            if (transport instanceof ViewGroup) styleTransport((ViewGroup) transport);
        }

        // Format / frequency line.
        View csf = root.findViewById(ids.frequencyLayoutCSF);
        if (csf != null) {
            csf.setVisibility(settings.showFrequency ? View.VISIBLE : View.GONE);
            if (csf instanceof ViewGroup) {
                View f1 = csf.findViewById(ids.frequency1);
                View f2 = csf.findViewById(ids.frequency2);
                RuleEngine.Rule fr = ruleFor(csf, "frequency");
                int fcol = ruleColor(fr, "color", palette.onSurfaceVariant);
                if (f1 instanceof TextView) styleText((TextView) f1, fcol, 500);
                if (f2 instanceof TextView) styleText((TextView) f2, fcol, 400);
                for (int id : new int[]{ids.logo, ids.state, ids.bitperfectImageView}) {
                    View iv = csf.findViewById(id);
                    if (iv instanceof ImageView) {
                        RuleEngine.Rule ir = ruleFor(iv, "frequency_icon");
                        tintIcon((ImageView) iv, ruleColor(ir, "tint", fcol));
                    }
                }
            }
        }
    }

    private void styleSeekBar(SeekBar sb) {
        try {
            RuleEngine.Rule sr = ruleFor(sb, "seekbar");
            RuleEngine.Rule pr = ruleFor(sb, "seekbar_progress", "progress");
            RuleEngine.Rule tr = ruleFor(sb, "seekbar_track", "track");
            int progressColor = settings.colorProgress != 0 ? settings.colorProgress : palette.primary;
            int trackColor = palette.trackInactive;
            float thicknessDp = settings.progressThickness;
            if (sr != null) {
                if (sr.has("color", "textcolor")) progressColor = RuleEngine.color(sr.get("color", "textcolor"), palette, progressColor);
                if (sr.has("background", "bg")) trackColor = RuleEngine.color(sr.get("background", "bg"), palette, trackColor);
                if (sr.has("thickness", "height", "size")) thicknessDp = RuleEngine.number(sr.get("thickness", "height", "size"), thicknessDp);
            }
            if (pr != null && pr.has("color", "background", "bg")) progressColor = RuleEngine.color(pr.get("color", "background", "bg"), palette, progressColor);
            if (pr != null && pr.has("thickness", "height")) thicknessDp = RuleEngine.number(pr.get("thickness", "height"), thicknessDp);
            if (tr != null && tr.has("color", "background", "bg")) trackColor = RuleEngine.color(tr.get("color", "background", "bg"), palette, trackColor);
            thicknessDp = ColorUtils.clamp(thicknessDp, 2f, 14f);
            float thickPx = Math.max(2f, dp(thicknessDp));
            String sig = progressColor + "|" + trackColor + "|" + thickPx;
            String old = seekBarSig.get(sb);
            if (sig.equals(old)) return;
            seekBarSig.put(sb, sig);
            AuroraSeekBarDrawable track = new AuroraSeekBarDrawable(trackColor, progressColor, thickPx);
            sb.setSplitTrack(false);
            sb.setProgressDrawable(track);
            GradientDrawable thumb = new GradientDrawable();
            thumb.setShape(GradientDrawable.OVAL);
            thumb.setColor(progressColor);
            int thumbPx = Math.max(dp(12), Math.round(thickPx * 3.6f));
            thumb.setSize(thumbPx, thumbPx);
            sb.setThumb(thumb);
            sb.setThumbOffset(0);
            sb.setPadding(thumbPx / 2, sb.getPaddingTop(), thumbPx / 2, sb.getPaddingBottom());
            try { sb.setProgressTintList(null); sb.setThumbTintList(null); sb.setProgressBackgroundTintList(null); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    private void styleLyrics(View lyrics) {
        try {
            RuleEngine.Rule lr = ruleFor(lyrics, "lyrics");
            RuleEngine.Rule nr = ruleFor(lyrics, "lyrics_normal");
            int normalColor = settings.colorLyrics != 0 ? settings.colorLyrics : ColorUtils.alpha(palette.onSurfaceVariant, 0.62f);
            int activeColor = settings.colorLyricsActive != 0 ? settings.colorLyricsActive : palette.primary;
            if (nr != null && nr.has("color", "textcolor")) normalColor = RuleEngine.color(nr.get("color", "textcolor"), palette, normalColor);
            if (lr != null && lr.has("color", "textcolor")) activeColor = RuleEngine.color(lr.get("color", "textcolor"), palette, activeColor);
            String sig = "lrc|" + normalColor + "|" + activeColor + "|" + palette.onSurface + "|" + settings.fontFamily + "|" + settings.fontWeight;
            if (!sig.equals(lyrics.getTag(0x7f990002))) {
                XposedHelpers.callMethod(lyrics, "setNormalColor", normalColor);
                XposedHelpers.callMethod(lyrics, "setCurrentIndicateLineTextColor", palette.onSurface);
                XposedHelpers.callMethod(lyrics, "setCurrentPlayLineColor", activeColor);
                XposedHelpers.callMethod(lyrics, "setNoLrcTextColor", palette.onSurfaceVariant);
                lyrics.setBackgroundColor(Color.TRANSPARENT);
                lyrics.setTag(0x7f990002, sig);
            }
            XposedHelpers.callMethod(lyrics, "setTypeFace", FontManager.get(activity, settings.fontFamily, settings.fontWeight));
            if (lr != null) {
                if (lr.has("alpha", "opacity")) {
                    float a = RuleEngine.number(lr.get("alpha", "opacity"), 1f);
                    if (a > 1f) a /= 255f;
                    lyrics.setAlpha(ColorUtils.clamp(a, 0f, 1f));
                }
                if (lr.has("visibility", "visible")) {
                    int vis = RuleEngine.visibility(lr.get("visibility", "visible"), lyrics.getVisibility());
                    if (lyrics.getVisibility() != vis) lyrics.setVisibility(vis);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void styleTransport(ViewGroup transport) {
        View repeat = transport.findViewById(ids.repeat);
        View shuffle = transport.findViewById(ids.shuffle);
        View prev = transport.findViewById(ids.prev);
        View next = transport.findViewById(ids.next);
        View play = transport.findViewById(ids.play_pause);

        int glassFill = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.48f) : ColorUtils.alpha(0xFFFFFFFF, 0.46f);
        for (View v : new View[]{repeat, shuffle}) {
            if (v instanceof ImageButton) {
                styleCircleButton((ImageButton) v, "tr-side|" + glassFill + "|" + palette.onSurfaceVariant,
                        glassFill, palette.outline, palette.onSurfaceVariant, dp(11), dp(0), dp(52));
                installPress(v, false);
            }
        }
        for (View v : new View[]{prev, next}) {
            if (v instanceof ImageButton) {
                int fill = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.72f) : ColorUtils.alpha(0xFFFFFFFF, 0.66f);
                styleCircleButton((ImageButton) v, "tr-nav|" + fill + "|" + palette.onSurface,
                        fill, palette.divider, palette.onSurface, dp(11), dp(0), dp(52));
                installPress(v, false);
            }
        }
        if (play instanceof ImageButton) {
            ImageButton pb = (ImageButton) play;
            styleCircleButton(pb, "tr-play|" + palette.primary + "|" + palette.onPrimary,
                    palette.primary, palette.primary, palette.onPrimary, dp(14), dp(8), dp(64));
            installPress(pb, false);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Bottom navigation
    // ---------------------------------------------------------------------------------------------

    private static final String[] NAV_KEYS = {"home", "queue", "search", "volume", "settings"};

    private void styleBottomNav(LinearLayout nav) {
        if (nav == null) return;
        if (navWrappedFor != nav) wrapBottomNav(nav);
        RuleEngine.Rule rNav = ruleFor(nav, "bottom_nav", "nav");
        boolean hidden = "hidden".equals(settings.navStyle);
        int wantVis = hidden ? View.GONE : View.VISIBLE;
        if (rNav != null && rNav.has("visibility", "visible")) {
            wantVis = RuleEngine.visibility(rNav.get("visibility", "visible"), wantVis);
        }
        if (nav.getVisibility() != wantVis) nav.setVisibility(wantVis);
        if (wantVis != View.VISIBLE) return;
        if (navButtons == null) return;
        if (navCells != null) applyNavOrder(nav);

        boolean labels = settings.navLabels;
        int effectiveDp = settings.navHeight;
        if (rNav != null && rNav.has("height")) effectiveDp = Math.round(RuleEngine.number(rNav.get("height"), effectiveDp));
        if (labels) effectiveDp = Math.max(effectiveDp, 56);
        if ("classic".equals(settings.navStyle)) effectiveDp = Math.max(effectiveDp, labels ? 62 : 54);
        else effectiveDp = Math.min(effectiveDp, 96);
        int heightPx = dp(effectiveDp);
        int inset = getNavInset();
        int sideMargin, bottomGap;
        switch (settings.navStyle) {
            case "capsule": sideMargin = dp(Math.max(settings.navSide, 22)); bottomGap = dp(settings.navGap); break;
            case "classic": sideMargin = 0; bottomGap = 0; break;
            case "floating":
            default: sideMargin = dp(Math.max(settings.navSide, 2)); bottomGap = dp(settings.navGap); break;
        }
        int layoutSig = (settings.navStyle + "|" + heightPx + "|" + inset + "|" + sideMargin + "|" + bottomGap + "|" + labels + "|" + settings.fontScale).hashCode();
        boolean layoutMatches = layoutSig == lastNavLayoutSig;
        if (layoutMatches) {
            ViewGroup.LayoutParams cur = nav.getLayoutParams();
            if (cur == null || cur.height != heightPx) layoutMatches = false;
            else if (cur instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) cur;
                int wantBottom = inset + bottomGap;
                if (mlp.leftMargin != sideMargin || mlp.rightMargin != sideMargin
                        || mlp.bottomMargin != wantBottom || mlp.topMargin != 0) layoutMatches = false;
            }
        }
        for (int i = 0; i < navLabels.length && layoutMatches; i++) {
            if (navLabels[i] != null && (navLabels[i].getVisibility() == (labels ? View.VISIBLE : View.GONE)) == false) layoutMatches = false;
        }
        if (!layoutMatches) {
            lastNavLayoutSig = layoutSig;
            ViewGroup.LayoutParams lp = nav.getLayoutParams();
            if (lp != null) {
                lp.height = heightPx;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.leftMargin = sideMargin;
                    mlp.rightMargin = sideMargin;
                    mlp.bottomMargin = inset + bottomGap;
                    mlp.topMargin = 0;
                }
                nav.setLayoutParams(lp);
            }
            nav.setGravity(android.view.Gravity.CENTER_VERTICAL);
            for (int i = 0; i < navCells.length; i++) {
                if (navCells[i] != null && navLabels[i] != null) {
                    navLabels[i].setVisibility(labels ? View.VISIBLE : View.GONE);
                }
            }
        }

        // Background: glass pill / solid bar.
        int navColor = ColorUtils.setAlpha(palette.glassNav, Math.round(255 * ColorUtils.clamp(settings.navOpacity / 100f, 0.2f, 1f)));
        if ("classic".equals(settings.navStyle)) {
            navColor = ColorUtils.setAlpha(ColorUtils.mix(palette.surfaceContainer, palette.surface, 0.4f),
                    Math.round(255 * ColorUtils.clamp(settings.navOpacity / 100f, 0.55f, 1f)));
        }
        if (settings.colorNav != 0) {
            navColor = ColorUtils.setAlpha(settings.colorNav, Math.round(255 * ColorUtils.clamp(settings.navOpacity / 100f, 0.2f, 1f)));
        }
        float radiusDp = settings.cornerNav;
        String glass = settings.glassStyle;
        if (rNav != null) {
            if (rNav.has("background", "bg", "fill", "color")) {
                int rc = RuleEngine.color(rNav.get("background", "bg", "fill", "color"), palette, navColor);
                int op = rNav.has("opacity", "alpha") ? Math.round(RuleEngine.number(rNav.get("opacity", "alpha"), settings.navOpacity)) : settings.navOpacity;
                navColor = ColorUtils.setAlpha(rc, Math.round(255 * ColorUtils.clamp(op / 100f, 0.15f, 1f)));
            }
            if (rNav.has("radius", "cornerradius")) radiusDp = RuleEngine.number(rNav.get("radius", "cornerradius"), radiusDp);
            glass = glassStyleFor(rNav);
        }
        float radius = dp(radiusDp);
        String bgSig = "nav|" + settings.navStyle + "|" + navColor + "|" + radius + "|" + heightPx + "|" + palette.divider + "|" + glass + "|" + settings.glassIntensity;
        int bgHash = bgSig.hashCode();
        Drawable old = ownedBg.get(nav);
        if (old == null || bgHash != lastNavBgSig || nav.getBackground() != old) {
            lastNavBgSig = bgHash;
            Drawable g;
            if ("classic".equals(settings.navStyle)) {
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.RECTANGLE);
                gd.setColor(brightenForGlass(navColor, glass));
                float topR = Math.min(radius, dp(24));
                gd.setCornerRadii(new float[]{topR, topR, topR, topR, 0, 0, 0, 0});
                gd.setStroke(0, Color.TRANSPARENT);
                g = gd;
            } else {
                float r = Math.min(radius, heightPx / 2f);
                g = glassContent(navColor, r, ColorUtils.alpha(palette.outline, 0.42f), Math.max(1, dp(1)), glass);
            }
            nav.setBackground(g);
            ownedBg.put(nav, g);
            nav.setElevation("classic".equals(settings.navStyle) ? dp(2) : dp(12));
            nav.setClipToOutline(false);
        }

        int activeBg = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.45f) : ColorUtils.alpha(0xFFFFFFFF, 0.45f);
        int activeInactive = palette.onSurfaceVariant;
        int activeColor = palette.primary;
        int iconPad = dp(labels ? 5 : 8);
        for (int i = 0; i < navButtons.length; i++) {
            View v = navButtons[i];
            if (v == null) continue;
            boolean active = v == activeNavButton;
            RuleEngine.Rule rBtn = ruleFor(v, "nav_button");
            int btnActive = activeColor, btnInactive = activeInactive;
            if (rBtn != null && rBtn.has("color", "tint", "textcolor")) {
                int rc = RuleEngine.color(rBtn.get("color", "tint", "textcolor"), palette, activeColor);
                btnActive = rc;
                btnInactive = ColorUtils.alpha(rc, 0.55f);
            }
            if (rBtn != null && rBtn.has("size")) {
                iconPad = dp(Math.max(2, RuleEngine.number(rBtn.get("size"), labels ? 5 : 8) * 0.6f));
            }
            if (v instanceof ImageButton) {
                ImageButton ib = (ImageButton) v;
                tintIcon(ib, active ? btnActive : btnInactive);
                if (ib.getPaddingLeft() != iconPad) ib.setPadding(iconPad, iconPad, iconPad, iconPad);
                String sig = "navbtn|" + activeBg + "|" + btnActive + "|" + palette.onSurface;
                setRippleOnly(ib, sig, active ? ColorUtils.alpha(palette.primary, 0.22f) : ColorUtils.alpha(palette.onSurface, 0.16f));
                installPress(ib, true);
            }
            if (navLabels != null && navLabels[i] != null) {
                TextView lab = navLabels[i];
                RuleEngine.Rule rLab = ruleFor(lab, "nav_label");
                int labCol = active ? btnActive : activeInactive;
                if (rLab != null && rLab.has("color", "textcolor")) labCol = RuleEngine.color(rLab.get("color", "textcolor"), palette, labCol);
                styleText(lab, labCol, active ? 700 : 500);
                float wantSp = "capsule".equals(settings.navStyle) ? 9f : 9.5f;
                if (rLab != null && rLab.has("size", "textsize")) wantSp = RuleEngine.number(rLab.get("size", "textsize"), wantSp);
                wantSp = wantSp * (settings.fontScale / 100f);
                float wantPx = wantSp * activity.getResources().getDisplayMetrics().scaledDensity;
                if (Math.abs(lab.getTextSize() - wantPx) > 0.5f) {
                    lab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, wantPx);
                }
                if (lab.getVisibility() != (labels ? View.VISIBLE : View.GONE)) lab.setVisibility(labels ? View.VISIBLE : View.GONE);
            }
        }
    }

    private void applyNavOrder(LinearLayout nav) {
        if (nav == null || navCells == null || navCells.length != 5) return;
        String orderSig = settings.navOrder + "|" + settings.navHidden;
        int hash = orderSig.hashCode();
        if (hash == lastNavOrderSig) return;
        lastNavOrderSig = hash;
        HashSet<String> hiddenSet = new HashSet<>();
        if (settings.navHidden != null) {
            for (String s : settings.navHidden.split(",")) if (!s.trim().isEmpty()) hiddenSet.add(s.trim().toLowerCase(Locale.US));
        }
        ArrayList<Integer> order = new ArrayList<>();
        boolean[] used = new boolean[5];
        if (settings.navOrder != null) {
            for (String key : settings.navOrder.split(",")) {
                String k = key.trim().toLowerCase(Locale.US);
                for (int i = 0; i < NAV_KEYS.length; i++) {
                    if (!used[i] && NAV_KEYS[i].equals(k)) {
                        order.add(i); used[i] = true; break;
                    }
                }
            }
        }
        for (int i = 0; i < 5; i++) if (!used[i]) order.add(i);
        nav.removeAllViews();
        for (int idx : order) {
            LinearLayout cell = navCells[idx];
            if (cell == null) continue;
            boolean hide = hiddenSet.contains(NAV_KEYS[idx]);
            cell.setVisibility(hide ? View.GONE : View.VISIBLE);
            ViewGroup parent = (ViewGroup) cell.getParent();
            if (parent != null) parent.removeView(cell);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            cell.setLayoutParams(lp);
            nav.addView(cell, lp);
        }
    }

    private void wrapBottomNav(LinearLayout nav) {
        if (nav == null || nav.getChildCount() != 5) return;
        String[] texts = {"Inicio", "Cola", "Buscar", "Volumen", "Ajustes"};
        ImageButton[] found = new ImageButton[5];
        for (int i = 0; i < 5; i++) {
            View c = nav.getChildAt(i);
            if (!(c instanceof ImageButton)) return;
            found[i] = (ImageButton) c;
        }
        navWrappedFor = nav;
        navButtons = found;
        navCells = new LinearLayout[5];
        navLabels = new TextView[5];
        nav.removeAllViews();
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(android.view.Gravity.CENTER_VERTICAL);
        nav.setClipChildren(false);
        nav.setClipToPadding(false);
        for (int i = 0; i < 5; i++) {
            ImageButton btn = found[i];
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER);
            cell.setClipChildren(false);
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            cell.setLayoutParams(cellLp);
            btn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            btn.setPadding(dp(6), dp(6), dp(6), dp(6));
            btn.setMinimumWidth(0);
            btn.setMinimumHeight(0);
            cell.addView(btn);
            TextView label = new TextView(activity);
            label.setText(texts[i]);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f);
            label.setLetterSpacing(0.01f);
            label.setGravity(android.view.Gravity.CENTER);
            label.setSingleLine(true);
            label.setIncludeFontPadding(false);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams labLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labLp.topMargin = -dp(1);
            label.setLayoutParams(labLp);
            cell.addView(label);
            nav.addView(cell);
            navCells[i] = cell;
            navLabels[i] = label;
        }
        activeNavButton = found[0];
        lastNavLayoutSig = Integer.MIN_VALUE;
        lastNavBgSig = Integer.MIN_VALUE;
        lastNavOrderSig = Integer.MIN_VALUE;
        applyNavOrder(nav);
    }

    private void refreshNavActive() {
        LinearLayout nav = null;
        View n = activity.findViewById(ids.bottom_navigation);
        if (n instanceof LinearLayout) nav = (LinearLayout) n;
        if (nav != null && navWrappedFor == nav) styleBottomNav(nav);
    }

    // ---------------------------------------------------------------------------------------------
    // Rules + glass helpers
    // ---------------------------------------------------------------------------------------------

    private RuleEngine.Rule ruleFor(View v, String... semantic) {
        RuleEngine.RuleSet rs = getRules();
        if (rs == null || rs.isEmpty()) return null;
        ArrayList<String> names = new ArrayList<>();
        names.add("*");
        if (v != null) {
            names.add(v.getClass().getSimpleName().toLowerCase(Locale.US));
            names.add(v.getClass().getName().toLowerCase(Locale.US));
        }
        if (semantic != null) for (String s : semantic) if (s != null) names.add(s);
        if (v != null) {
            int id = v.getId();
            if (id != 0) {
                try {
                    String n = activity.getResources().getResourceEntryName(id);
                    if (n != null) names.add(n.toLowerCase(Locale.US));
                } catch (Throwable ignored) {}
            }
        }
        return rs.resolve(names.toArray(new String[0]));
    }

    private int ruleColor(RuleEngine.Rule r, String prop, int def) {
        if (r == null) return def;
        String v = r.get(prop);
        if (v == null) return def;
        return RuleEngine.color(v, palette, def);
    }

    private float ruleDp(RuleEngine.Rule r, String prop, float defDp) {
        if (r == null || !r.has(prop)) return defDp;
        return RuleEngine.number(r.get(prop), defDp);
    }

    private String glassStyleFor(RuleEngine.Rule r) {
        String st = settings.glassStyle;
        if (r != null) {
            String v = r.get("glass", "glassstyle");
            if (v != null) {
                v = v.trim().toLowerCase(Locale.US);
                if (UiSettings.isOneOf(v, "none", "frosted", "liquid", "aero")) st = v;
            }
        }
        return st == null ? "frosted" : st;
    }

    private int glassFill(int baseFill, String style) {
        if ("none".equals(style)) {
            int a = Math.max(Color.alpha(baseFill), Math.round(255 * 0.94f));
            return ColorUtils.setAlpha(baseFill, a);
        }
        float intensity = ColorUtils.clamp(settings.glassIntensity / 100f, 0f, 1f);
        if ("liquid".equals(style)) {
            return ColorUtils.setAlpha(baseFill, Math.round(Color.alpha(baseFill) * (0.86f + 0.10f * intensity)));
        }
        if ("aero".equals(style)) {
            return ColorUtils.setAlpha(baseFill, Math.round(Color.alpha(baseFill) * (0.82f + 0.12f * intensity)));
        }
        return baseFill;
    }

    /** Builds a translucency/glass drawable (base + subtle sheen/border) for cards, panels and controls. */
    private Drawable glassContent(int fill, float radiusPx, int strokeColor, float strokePx, String style) {
        int fillC = glassFill(fill, style);
        GradientDrawable base = new GradientDrawable();
        base.setShape(GradientDrawable.RECTANGLE);
        base.setColor(fillC);
        base.setCornerRadius(Math.max(0f, radiusPx));
        if (strokePx > 0f) base.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        float intensity = ColorUtils.clamp(settings.glassIntensity / 100f, 0f, 1f);
        if ("frosted".equals(style) || "liquid".equals(style) || "aero".equals(style)) {
            GradientDrawable sheen = new GradientDrawable();
            sheen.setShape(GradientDrawable.RECTANGLE);
            sheen.setCornerRadius(Math.max(0f, radiusPx));
            if ("liquid".equals(style)) {
                int hi = ColorUtils.alpha(0xFFFFFFFF, 0.10f + 0.16f * intensity);
                int mid = ColorUtils.alpha(0xFFFFFFFF, 0.015f + 0.025f * intensity);
                int lo = ColorUtils.alpha(0xFF000000, palette.dark ? 0.10f + 0.08f * intensity : 0.03f + 0.03f * intensity);
                sheen.setColors(new int[]{hi, mid, lo});
                sheen.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            } else if ("aero".equals(style)) {
                int hi = ColorUtils.alpha(0xFFFFFFFF, 0.16f + 0.22f * intensity);
                int mid = ColorUtils.alpha(0xFFFFFFFF, 0.02f + 0.04f * intensity);
                int lo = ColorUtils.alpha(palette.primary, 0.06f + 0.10f * intensity);
                sheen.setColors(new int[]{hi, mid, lo});
                sheen.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            } else {
                int hi = ColorUtils.alpha(0xFFFFFFFF, 0.06f + 0.12f * intensity);
                int mid = ColorUtils.alpha(0xFFFFFFFF, 0.01f);
                int lo = ColorUtils.alpha(0xFF000000, palette.dark ? 0.06f + 0.05f * intensity : 0.015f);
                sheen.setColors(new int[]{hi, mid, lo});
                sheen.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            }
            LayerDrawable layer = new LayerDrawable(new Drawable[]{base, sheen});
            return layer;
        }
        return base;
    }

    private Drawable glassRipple(int fill, float radiusPx, int strokeColor, float strokePx, String style, int rippleColor) {
        Drawable content = glassContent(fill, radiusPx, strokeColor, strokePx, style);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    private void applyGenericRules(View v, int depth) {
        if (v == null || depth > 24) return;
        String cn = v.getClass().getName();
        if (cn.startsWith("com.aurora.uapp.")) return;
        RuleEngine.RuleSet rs = getRules();
        if (rs == null || rs.isEmpty()) return;
        try {
            ArrayList<String> names = new ArrayList<>();
            names.add("*");
            names.add(v.getClass().getSimpleName().toLowerCase(Locale.US));
            names.add(cn.toLowerCase(Locale.US));
            int id = v.getId();
            if (id != 0) {
                try {
                    String n = activity.getResources().getResourceEntryName(id);
                    if (n != null) names.add(n.toLowerCase(Locale.US));
                } catch (Throwable ignored) {}
            }
            RuleEngine.Rule r = rs.resolve(names.toArray(new String[0]));
            if (r != null && !r.isEmpty()) {
                String sig = r.props.toString();
                String old = ruleAppliedSig.get(v);
                if (!sig.equals(old)) {
                    ruleAppliedSig.put(v, sig);
                    applyRuleToView(v, r);
                }
            }
        } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int count = Math.min(g.getChildCount(), 400);
            for (int i = 0; i < count; i++) applyGenericRules(g.getChildAt(i), depth + 1);
        }
    }

    private void applyRuleToView(View v, RuleEngine.Rule r) {
        try {
            // Text and content description (allows renaming any visible label/button).
            String textVal = r.get("text", "label");
            if (textVal != null && v instanceof TextView) {
                ((TextView) v).setText(textVal);
            }
            String cd = r.get("contentdescription", "description");
            if (cd != null) v.setContentDescription(cd);

            // Colors / tint.
            String colVal = r.get("color", "textcolor", "tint");
            if (colVal != null) {
                int col = RuleEngine.color(colVal, palette, palette.onSurface);
                if (v instanceof TextView) ((TextView) v).setTextColor(col);
                else if (v instanceof ImageView) tintIcon((ImageView) v, col);
            }
            String tintVal = r.get("tint", "icontint");
            if (tintVal != null && v instanceof ImageView) tintIcon((ImageView) v, RuleEngine.color(tintVal, palette, palette.onSurface));

            // Typography.
            if (v instanceof TextView) {
                TextView tv = (TextView) v;
                String sizeVal = r.get("size", "textsize", "fontsize");
                if (sizeVal != null) {
                    float sp = RuleEngine.number(sizeVal, 14f);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, ColorUtils.clamp(sp, 6f, 64f));
                }
                String weightVal = r.get("weight", "fontweight");
                String fontVal = r.get("font", "fontfamily");
                if (weightVal != null || fontVal != null) {
                    int wt = weightVal != null ? Math.round(RuleEngine.number(weightVal, settings.fontWeight)) : settings.fontWeight;
                    String fam = fontVal != null ? fontVal.toLowerCase(Locale.US) : settings.fontFamily;
                    tv.setTypeface(FontManager.get(activity, fam, wt));
                }
                String ls = r.get("letterspacing");
                if (ls != null) tv.setLetterSpacing(ColorUtils.clamp(RuleEngine.number(ls, 0f), -0.2f, 1.0f));
                String gravity = r.get("gravity");
                if (gravity != null) {
                    String g = gravity.toLowerCase(Locale.US);
                    int gr = tv.getGravity();
                    if (g.contains("center")) gr = android.view.Gravity.CENTER;
                    else if (g.contains("right") || g.contains("end")) gr = android.view.Gravity.END;
                    else if (g.contains("left") || g.contains("start")) gr = android.view.Gravity.START;
                    tv.setGravity(gr);
                }
            }

            // Background / radius / stroke / glass.
            String bgVal = r.get("background", "bg", "fill");
            String radiusVal = r.get("radius", "cornerradius", "borderradius");
            String glassVal = r.get("glass", "glassstyle");
            String strokeVal = r.get("stroke", "border");
            String strokeW = r.get("strokewidth", "borderwidth");
            if (bgVal != null || radiusVal != null || glassVal != null || strokeVal != null) {
                String glass = glassStyleFor(r);
                int fill;
                if (bgVal == null) {
                    Drawable cur = v.getBackground();
                    if (cur instanceof ColorDrawable) fill = ((ColorDrawable) cur).getColor();
                    else if (cur instanceof GradientDrawable) fill = ColorUtils.alpha(palette.surfaceContainerHigh, 0.6f);
                    else fill = Color.TRANSPARENT;
                } else if ("glass".equalsIgnoreCase(bgVal) || "frosted".equalsIgnoreCase(bgVal)
                        || "liquid".equalsIgnoreCase(bgVal) || "aero".equalsIgnoreCase(bgVal)) {
                    fill = palette.dark ? ColorUtils.alpha(palette.surfaceContainerHigh, 0.72f)
                            : ColorUtils.alpha(Color.WHITE, 0.62f);
                    if (glassVal == null) glass = bgVal.toLowerCase(Locale.US);
                } else {
                    fill = RuleEngine.color(bgVal, palette, Color.TRANSPARENT);
                }
                float rad = radiusVal != null ? dp(RuleEngine.number(radiusVal, 0f)) : 0f;
                int strokeC = strokeVal != null ? RuleEngine.color(strokeVal, palette, palette.outline) : Color.TRANSPARENT;
                float strokePx = strokeW != null ? dp(RuleEngine.number(strokeW, 1f))
                        : (strokeVal != null ? Math.max(1f, dp(1)) : 0f);
                Drawable content = glassContent(fill, rad, strokeC, strokePx, glass);
                Drawable bg = v.isClickable()
                        ? new RippleDrawable(ColorStateList.valueOf(ColorUtils.alpha(palette.onSurface, 0.16f)), content, null)
                        : content;
                v.setBackground(bg);
                ownedBg.put(v, bg);
            }
            if (radiusVal != null && bgVal == null && glassVal == null && strokeVal == null) {
                // Apply rounded outline clipping even when only radius was specified.
                float rad = dp(RuleEngine.number(radiusVal, 0f));
                final float fr = Math.max(0f, rad);
                v.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), fr);
                    }
                });
                v.setClipToOutline(true);
            }

            // Alpha / visibility / transform.
            String alphaVal = r.get("alpha", "opacity");
            if (alphaVal != null) {
                float a = RuleEngine.number(alphaVal, 1f);
                if (a > 1f) a /= 255f;
                v.setAlpha(ColorUtils.clamp(a, 0f, 1f));
            }
            String visVal = r.get("visibility", "visible");
            if (visVal != null) {
                int vis = RuleEngine.visibility(visVal, v.getVisibility());
                if (v.getVisibility() != vis) v.setVisibility(vis);
            }
            String rot = r.get("rotation");
            if (rot != null) v.setRotation(RuleEngine.number(rot, 0f));
            String scale = r.get("scale");
            if (scale != null) {
                float sc = RuleEngine.number(scale, 1f);
                v.setScaleX(sc); v.setScaleY(sc);
            }
            String sx = r.get("scalex"), sy = r.get("scaley");
            if (sx != null) v.setScaleX(RuleEngine.number(sx, 1f));
            if (sy != null) v.setScaleY(RuleEngine.number(sy, 1f));
            String elev = r.get("elevation", "shadow");
            if (elev != null) v.setElevation(dp(RuleEngine.number(elev, 0f)));

            // Padding / margin.
            String padVal = r.get("padding");
            if (padVal != null) {
                int[] p = parseBox(padVal, -1);
                if (p[0] >= 0) v.setPadding(p[0], p[1], p[2], p[3]);
                else {
                    int s = dp(p[4]);
                    v.setPadding(s, s, s, s);
                }
            }
            String marginVal = r.get("margin");
            if (marginVal != null) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    int[] m = parseBox(marginVal, -1);
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    if (m[0] >= 0) { mlp.leftMargin = m[0]; mlp.topMargin = m[1]; mlp.rightMargin = m[2]; mlp.bottomMargin = m[3]; }
                    else { int s = dp(m[4]); mlp.leftMargin = s; mlp.topMargin = s; mlp.rightMargin = s; mlp.bottomMargin = s; }
                    v.setLayoutParams(mlp);
                }
            }
            String wVal = r.get("width"), hVal = r.get("height");
            if (wVal != null || hVal != null) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp != null) {
                    if (wVal != null) {
                        int dw = Math.round(RuleEngine.number(wVal, lp.width));
                        lp.width = (wVal.contains("%") ? lp.width : (dw > 0 ? dp(dw) : lp.width));
                        if (wVal.equalsIgnoreCase("match") || wVal.equals("-1")) lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                        if (wVal.equalsIgnoreCase("wrap") || wVal.equals("-2")) lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    }
                    if (hVal != null) {
                        int dh = Math.round(RuleEngine.number(hVal, lp.height));
                        lp.height = (dh > 0 ? dp(dh) : lp.height);
                        if (hVal.equalsIgnoreCase("match") || hVal.equals("-1")) lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                        if (hVal.equalsIgnoreCase("wrap") || hVal.equals("-2")) lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    }
                    v.setLayoutParams(lp);
                }
            }
            String minH = r.get("minheight");
            if (minH != null) v.setMinimumHeight(dp(RuleEngine.number(minH, 0f)));
        } catch (Throwable ignored) {}
    }

    /** Returns four dp values if 4/2 values were given, or [ -1,-1,-1,-1, value ]. */
    private int[] parseBox(String raw, int unused) {
        String[] parts = raw.trim().split("\\s+");
        if (parts.length == 4) {
            return new int[]{dp(RuleEngine.number(parts[0], 0)), dp(RuleEngine.number(parts[1], 0)),
                    dp(RuleEngine.number(parts[2], 0)), dp(RuleEngine.number(parts[3], 0)), 0};
        }
        if (parts.length == 2) {
            int v = dp(RuleEngine.number(parts[0], 0)), h = dp(RuleEngine.number(parts[1], 0));
            return new int[]{h, v, h, v, 0};
        }
        int s = Math.round(RuleEngine.number(parts[0], 0));
        return new int[]{-1, -1, -1, -1, s};
    }

    // ---------------------------------------------------------------------------------------------
    // Low-level styling helpers
    // ---------------------------------------------------------------------------------------------

    private void styleGlassIconButton(ImageButton ib, String sig, int fill, float radius, int strokeColor, int iconColor, boolean toolbar) {
        tintIcon(ib, iconColor);
        String glass = settings.glassStyle;
        RuleEngine.Rule r = ruleFor(ib, "action_button", "button");
        if (r != null) {
            glass = glassStyleFor(r);
            fill = glassFill(r, fill);
            radius = r.has("radius", "cornerradius") ? dp(RuleEngine.number(r.get("radius", "cornerradius"), dp(settings.cornerButtons))) : radius;
            if (r.has("color", "tint", "icontint")) iconColor = RuleEngine.color(r.get("tint", "icontint", "color"), palette, iconColor);
            tintIcon(ib, iconColor);
        }
        String fullSig = sig + "|" + glass + "|" + settings.glassIntensity;
        Drawable old = ownedBg.get(ib);
        if (old != null && fullSig.equals(ib.getTag(0x7f990002)) && ib.getBackground() == old) return;
        Drawable content = glassContent(fill, radius, ColorUtils.alpha(strokeColor, 0.55f), Math.max(1, dp(1)), glass);
        int rc = iconColor == palette.onPrimary ? ColorUtils.alpha(palette.onPrimary, 0.28f) : ColorUtils.alpha(palette.onSurface, 0.18f);
        Drawable rip = new RippleDrawable(ColorStateList.valueOf(rc), content, null);
        Drawable finalBg = toolbar ? new android.graphics.drawable.InsetDrawable(rip, dp(9), dp(9), dp(9), dp(9)) : rip;
        ib.setBackground(finalBg);
        ownedBg.put(ib, finalBg);
        ib.setTag(0x7f990002, fullSig);
        if (toolbar) {
            int in = dp(16);
            if (ib.getPaddingLeft() != in) ib.setPadding(in, in, in, in);
            ib.setElevation(0f);
        }
    }

    private int glassFill(RuleEngine.Rule r, int fallback) {
        if (r == null) return fallback;
        String bg = r.get("background", "bg", "fill");
        if (bg == null) return fallback;
        return RuleEngine.color(bg, palette, fallback);
    }

    private void styleCircleButton(ImageButton ib, String sig, int fill, int strokeColor, int iconColor, int paddingPx, float elevationPx, int diameterPx) {
        String glass = settings.glassStyle;
        RuleEngine.Rule r = ruleFor(ib, "button", "transport_button");
        if (r != null) {
            glass = glassStyleFor(r);
            fill = glassFill(r, fill);
            if (r.has("color", "tint", "icontint")) iconColor = RuleEngine.color(r.get("tint", "icontint", "color"), palette, iconColor);
            if (r.has("size")) {
                int ds = Math.round(RuleEngine.number(r.get("size"), diameterPx));
                if (ds > 0) diameterPx = dp(Math.min(ds, 120));
            } else if (r.has("width")) {
                int ds = Math.round(RuleEngine.number(r.get("width"), diameterPx));
                if (ds > 0) diameterPx = dp(Math.min(ds, 120));
            }
        }
        tintIcon(ib, iconColor);
        if (diameterPx > 0) {
            ViewGroup.LayoutParams lp = ib.getLayoutParams();
            if (lp != null && (lp.width != diameterPx || lp.height != diameterPx)) {
                lp.width = diameterPx;
                lp.height = diameterPx;
                ib.setLayoutParams(lp);
            }
        }
        if (ib.getPaddingLeft() != paddingPx) ib.setPadding(paddingPx, paddingPx, paddingPx, paddingPx);
        float elevWant = elevationPx;
        if (Math.abs(ib.getElevation() - elevWant) > 1f) ib.setElevation(elevWant);
        String shape = settings.buttonShape;
        String fullSig = sig + "|" + glass + "|" + settings.glassIntensity + "|" + shape + "|" + settings.cornerButtons + "|" + (r != null ? r.props.toString() : "");
        Drawable old = ownedBg.get(ib);
        if (old != null && fullSig.equals(ib.getTag(0x7f990002)) && ib.getBackground() == old) return;
        GradientDrawable content = new GradientDrawable();
        float rad;
        if ("rounded".equals(shape)) {
            content.setShape(GradientDrawable.RECTANGLE);
            rad = dp(settings.cornerButtons);
            if (diameterPx > 0) rad = Math.min(rad, diameterPx / 2f);
        } else if ("square".equals(shape)) {
            content.setShape(GradientDrawable.RECTANGLE);
            rad = 0f;
        } else {
            content.setShape(GradientDrawable.OVAL);
            rad = diameterPx > 0 ? diameterPx / 2f : 0f;
        }
        content.setColor(glassFill(fill, glass));
        content.setCornerRadius(rad);
        if (strokeColor != 0) content.setStroke(Math.max(1, dp(1)), ColorUtils.alpha(strokeColor, 0.6f));
        Drawable contentDrawable;
        if ("frosted".equals(glass) || "liquid".equals(glass) || "aero".equals(glass)) {
            // Build a layered version keeping the same shape (use glassContent for rect, oval handled by base).
            if (content.getShape() == GradientDrawable.OVAL) {
                GradientDrawable sheen = new GradientDrawable();
                sheen.setShape(GradientDrawable.OVAL);
                float intensity = ColorUtils.clamp(settings.glassIntensity / 100f, 0f, 1f);
                sheen.setColors(new int[]{ColorUtils.alpha(0xFFFFFFFF, 0.16f + 0.18f * intensity),
                        ColorUtils.alpha(0xFFFFFFFF, 0.02f),
                        ColorUtils.alpha(0xFF000000, palette.dark ? 0.08f : 0.02f)});
                sheen.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                contentDrawable = new LayerDrawable(new Drawable[]{content, sheen});
            } else {
                contentDrawable = glassContent(fill, rad, strokeColor != 0 ? ColorUtils.alpha(strokeColor, 0.6f) : Color.TRANSPARENT,
                        strokeColor != 0 ? Math.max(1, dp(1)) : 0f, glass);
            }
        } else {
            contentDrawable = content;
        }
        int ripple = iconColor == palette.onPrimary ? ColorUtils.alpha(palette.onPrimary, 0.28f) : ColorUtils.alpha(palette.onSurface, 0.18f);
        RippleDrawable rip = new RippleDrawable(ColorStateList.valueOf(ripple), contentDrawable, null);
        ib.setBackground(rip);
        ownedBg.put(ib, rip);
        ib.setTag(0x7f990002, fullSig);
    }

    private void setRippleOnly(View v, String sig, int rippleColor) {
        Drawable old = ownedBg.get(v);
        if (old != null && sig.equals(v.getTag(0x7f990002)) && v.getBackground() == old) return;
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.OVAL);
        content.setColor(Color.TRANSPARENT);
        RippleDrawable rip = new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
        v.setBackground(rip);
        ownedBg.put(v, rip);
        v.setTag(0x7f990002, sig);
    }

    private void applyCard(View card, int radiusPx, int color, int elevationPx, String sig, String... extraSemantic) {
        try {
            String[] sem = new String[1 + (extraSemantic == null ? 0 : extraSemantic.length)];
            sem[0] = "card";
            if (extraSemantic != null) System.arraycopy(extraSemantic, 0, sem, 1, extraSemantic.length);
            RuleEngine.Rule r = ruleFor(card, sem);
            String glass = glassStyleFor(r);
            if (r != null) {
                if (r.has("radius", "cornerradius")) radiusPx = dp(RuleEngine.number(r.get("radius", "cornerradius"), radiusPx / Math.max(1f, activity.getResources().getDisplayMetrics().density)));
                if (r.has("background", "bg", "fill")) color = brightenForGlass(RuleEngine.color(r.get("background", "bg", "fill"), palette, color), glass);
                if (r.has("elevation", "shadow")) elevationPx = dp(RuleEngine.number(r.get("elevation", "shadow"), elevationPx / Math.max(1f, activity.getResources().getDisplayMetrics().density)));
            }
            color = brightenForGlass(color, glass);
            String fullSig = sig + "|" + glass + "|" + settings.glassIntensity + "|" + (r != null ? r.props.toString() : "");
            Object oldSig = card.getTag(0x7f990002);
            int curColor = -1;
            float curRadius = -1f;
            float curElev = -1f;
            try {
                Object cs = XposedHelpers.callMethod(card, "getCardBackgroundColor");
                if (cs instanceof ColorStateList) curColor = ((ColorStateList) cs).getDefaultColor();
            } catch (Throwable ignored) {}
            try { curRadius = ((Number) XposedHelpers.callMethod(card, "getRadius")).floatValue(); } catch (Throwable ignored) {}
            try { curElev = ((Number) XposedHelpers.callMethod(card, "getCardElevation")).floatValue(); } catch (Throwable ignored) {}
            if (fullSig.equals(oldSig) && curColor == color && Math.abs(curRadius - radiusPx) < 1f && Math.abs(curElev - elevationPx) < 1f) return;
            XposedHelpers.callMethod(card, "setRadius", (float) radiusPx);
            XposedHelpers.callMethod(card, "setCardBackgroundColor", color);
            XposedHelpers.callMethod(card, "setCardElevation", (float) elevationPx);
            XposedHelpers.callMethod(card, "setMaxCardElevation", (float) elevationPx);
            if ("frosted".equals(glass) || "liquid".equals(glass) || "aero".equals(glass)) {
                try {
                    GradientDrawable sheen = new GradientDrawable();
                    sheen.setCornerRadius(radiusPx);
                    float intensity = ColorUtils.clamp(settings.glassIntensity / 100f, 0f, 1f);
                    if ("aero".equals(glass)) {
                        sheen.setColors(new int[]{ColorUtils.alpha(0xFFFFFFFF, 0.18f + 0.22f * intensity),
                                ColorUtils.alpha(0xFFFFFFFF, 0.02f), ColorUtils.alpha(palette.primary, 0.08f * intensity)});
                    } else if ("liquid".equals(glass)) {
                        sheen.setColors(new int[]{ColorUtils.alpha(0xFFFFFFFF, 0.10f + 0.16f * intensity),
                                ColorUtils.alpha(0xFFFFFFFF, 0.015f), ColorUtils.alpha(0xFF000000, palette.dark ? 0.10f : 0.02f)});
                    } else {
                        sheen.setColors(new int[]{ColorUtils.alpha(0xFFFFFFFF, 0.06f + 0.12f * intensity),
                                ColorUtils.alpha(0xFFFFFFFF, 0.01f), ColorUtils.alpha(0xFF000000, palette.dark ? 0.06f : 0.015f)});
                    }
                    sheen.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                    if (Build.VERSION.SDK_INT >= 23) card.setForeground(sheen);
                } catch (Throwable ignored) {}
            } else if (Build.VERSION.SDK_INT >= 23) {
                try { card.setForeground(null); } catch (Throwable ignored) {}
            }
            card.setTag(0x7f990002, fullSig);
        } catch (Throwable ignored) {}
    }

    private int brightenForGlass(int color, String glass) {
        if ("none".equals(glass)) return ColorUtils.setAlpha(color, Math.max(Color.alpha(color), Math.round(255 * 0.94f)));
        if ("liquid".equals(glass) || "aero".equals(glass)) {
            float k = ColorUtils.clamp(settings.glassIntensity / 100f, 0f, 1f);
            return ColorUtils.setAlpha(color, Math.round(Color.alpha(color) * (0.88f + 0.10f * k)));
        }
        return color;
    }

    private void applyRoundedOutline(View v, float radiusPx, float elevationPx) {
        if (v == null) return;
        Float old = outlineRadii.get(v);
        if (old == null || Math.abs(old - radiusPx) > 0.5f) {
            final float r = Math.max(0f, radiusPx);
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                }
            });
            v.setClipToOutline(true);
            outlineRadii.put(v, radiusPx);
        }
        if (Math.abs(v.getElevation() - elevationPx) > 0.5f) v.setElevation(elevationPx);
    }

    private void styleText(TextView tv, int color, int weight) {
        if (tv == null) return;
        boolean ruleTypo = tv.getTag(0x7f990007) != null;
        if (!ruleTypo) {
            int effectiveWeight = ColorUtils.clamp(weight + (settings.fontWeight - 500), 300, 800);
            Typeface tf = FontManager.get(activity, settings.fontFamily, effectiveWeight);
            if (tv.getTypeface() != tf) tv.setTypeface(tf);
            if (settings.fontScale != 100) {
                Float base = baseTextSizes.get(tv);
                if (base == null) {
                    base = tv.getTextSize();
                    baseTextSizes.put(tv, base);
                }
                float target = base * (settings.fontScale / 100f);
                if (Math.abs(tv.getTextSize() - target) > 0.6f) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, target);
                }
            } else {
                Float base = baseTextSizes.get(tv);
                if (base != null && Math.abs(tv.getTextSize() - base) > 0.6f) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, base);
                }
            }
        }
        if (tv.getCurrentTextColor() != color) tv.setTextColor(color);
    }

    private void styleTextTree(View view, int color, int weight) {
        if (view == null) return;
        if (view instanceof TextView) {
            styleText((TextView) view, color, weight);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) styleTextTree(g.getChildAt(i), color, weight);
        }
    }

    private void tintIcon(ImageView iv, int color) {
        if (iv == null) return;
        try {
            TintState state = tintStates.get(iv);
            ColorFilter current = iv.getColorFilter();
            // A ColorFilter also survives UAPP re-applying its own image tint (e.g. the heart icon).
            if (state != null && state.color == color && current == state.filter && current != null) return;
            PorterDuffColorFilter filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            iv.setColorFilter(filter);
            tintStates.put(iv, new TintState(filter, color));
        } catch (Throwable t) {
            try { iv.setImageTintList(ColorStateList.valueOf(color)); } catch (Throwable ignored) {}
        }
    }

    private void setBgColor(View v, int color, String sig) {
        Drawable old = ownedBg.get(v);
        if (old instanceof ColorDrawable && ((ColorDrawable) old).getColor() == color
                && sig.equals(v.getTag(0x7f990003)) && v.getBackground() == old) return;
        ColorDrawable d = new ColorDrawable(color);
        v.setBackground(d);
        ownedBg.put(v, d);
        v.setTag(0x7f990003, sig);
    }

    private void installPress(View v, boolean navButton) {
        if (v == null || pressInstalled.containsKey(v)) return;
        pressInstalled.put(v, Boolean.TRUE);
        v.setOnTouchListener((view, event) -> {
            if (event == null) return false;
            int action = event.getActionMasked();
            boolean animate = settings.animations;
            float pressed = ColorUtils.clamp(settings.pressScale / 100f, 0.6f, 1f);
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (animate) {
                        view.animate().cancel();
                        view.animate().scaleX(pressed).scaleY(pressed).setDuration(90)
                                .setInterpolator(new DecelerateInterpolator()).start();
                    }
                    if (settings.haptics) {
                        try { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); } catch (Throwable ignored) {}
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (animate) {
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f).setDuration(Math.max(120, Math.min(420, settings.transitionMs / 2)))
                                .setInterpolator(new OvershootInterpolator(1.6f)).start();
                    }
                    if (navButton && event.getX() >= 0 && event.getY() >= 0
                            && event.getX() <= view.getWidth() && event.getY() <= view.getHeight()) {
                        activeNavButton = view;
                        main.postDelayed(ThemeEngine.this::refreshNavActive, 20);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (animate) {
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private int getNavInset() {
        try {
            View decor = activity.getWindow().getDecorView();
            WindowInsets wi = decor.getRootWindowInsets();
            if (wi != null) {
                if (Build.VERSION.SDK_INT >= 30) return wi.getInsets(WindowInsets.Type.navigationBars()).bottom;
                return wi.getSystemWindowInsetBottom();
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static void log(String message) {
        try { de.robv.android.xposed.XposedBridge.log("AuroraUI: " + message); } catch (Throwable ignored) {}
        try { android.util.Log.d("AuroraUI", message); } catch (Throwable ignored) {}
    }

    /** Small wrapper so ThemeEngine does not need android.database imports at call sites. */
    private static class ContentObserverBridge extends android.database.ContentObserver {
        private final Runnable onChange;
        ContentObserverBridge(Handler handler, Runnable onChange) {
            super(handler);
            this.onChange = onChange;
        }
        @Override
        public void onChange(boolean selfChange) {
            onChange.run();
        }
        @Override
        public void onChange(boolean selfChange, android.net.Uri uri) {
            onChange.run();
        }
    }
}
