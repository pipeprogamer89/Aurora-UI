package com.aurora.uapp;

import android.app.Activity;
import android.widget.ImageView;

/** Process-wide coordinator that connects Xposed callbacks to the active UAPP ThemeEngine. */
public final class EngineManager {
    private static ThemeEngine mainEngine;

    private EngineManager() {}

    public static ThemeEngine activeEngine() {
        ThemeEngine e = mainEngine;
        return (e != null && !e.isDestroyed()) ? e : null;
    }

    public static void onMainActivityCreated(Activity activity) {
        try {
            if (mainEngine != null && mainEngine.activity == activity) return;
            if (mainEngine != null) mainEngine.onDestroy();
            ThemeEngine engine = new ThemeEngine(activity);
            mainEngine = engine;
            engine.onCreate();
        } catch (Throwable t) {
            log("onMainActivityCreated: " + t);
        }
    }

    public static void onMainActivityResumed(Activity activity) {
        try {
            if (mainEngine == null || mainEngine.activity != activity) onMainActivityCreated(activity);
            if (mainEngine != null) mainEngine.onResume();
        } catch (Throwable t) {
            log("onMainActivityResumed: " + t);
        }
    }

    public static void onMainActivityPaused(Activity activity) {
        try {
            if (mainEngine != null && mainEngine.activity == activity) mainEngine.onPause();
        } catch (Throwable ignored) {}
    }

    public static void onMainActivityDestroyed(Activity activity) {
        try {
            if (mainEngine != null && mainEngine.activity == activity) {
                mainEngine.onDestroy();
                mainEngine = null;
            }
        } catch (Throwable ignored) {}
    }

    public static void onMainConfigChanged(Activity activity) {
        try {
            if (mainEngine != null && mainEngine.activity == activity) mainEngine.onConfigurationChanged();
        } catch (Throwable ignored) {}
    }

    public static void onImageChanged(ImageView view) {
        try {
            ThemeEngine e = mainEngine;
            if (e == null || e.isDestroyed() || view == null) return;
            int id = view.getId();
            if (id == e.ids.big_album_art) e.onImageViewChanged(view, true);
            else if (id == e.ids.album_art) e.onImageViewChanged(view, false);
        } catch (Throwable ignored) {}
    }

    public static void requestApplySoon() {
        try {
            ThemeEngine e = mainEngine;
            if (e != null && !e.isDestroyed()) e.requestApplyNow();
        } catch (Throwable ignored) {}
    }

    public static boolean isMainActivity(Activity activity) {
        return mainEngine != null && mainEngine.activity == activity;
    }

    private static void log(String msg) {
        try { de.robv.android.xposed.XposedBridge.log("AuroraUI: " + msg); } catch (Throwable ignored) {}
        try { android.util.Log.d("AuroraUI", msg); } catch (Throwable ignored) {}
    }
}
