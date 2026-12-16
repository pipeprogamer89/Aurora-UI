package com.aurora.uapp;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point. Every hook in this class is strictly a UI hook: Activities, Views, ImageView,
 * LrcView drawing and Dialogs. No audio, DSP, bit-perfect or playback class is touched.
 */
public class AuroraHook implements IXposedHookLoadPackage {
    private static final String UAPP = "com.extreamsd.usbaudioplayershared";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if (!UappIds.PKG.equals(lp.packageName)) return;
        log("loaded in " + lp.packageName);

        Class<?> mainActivity = XposedHelpers.findClassIfExists(UAPP + ".ScreenSlidePagerActivity", lp.classLoader);
        if (mainActivity != null) {
            XposedBridge.hookAllMethods(mainActivity, "onCreate", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length == 1 && param.args[0] instanceof Bundle && param.thisObject instanceof Activity) {
                        EngineManager.onMainActivityCreated((Activity) param.thisObject);
                    }
                }
            });
            XposedBridge.hookAllMethods(mainActivity, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) EngineManager.onMainActivityResumed((Activity) param.thisObject);
                }
            });
            XposedBridge.hookAllMethods(mainActivity, "onPause", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) EngineManager.onMainActivityPaused((Activity) param.thisObject);
                }
            });
            XposedBridge.hookAllMethods(mainActivity, "onDestroy", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) EngineManager.onMainActivityDestroyed((Activity) param.thisObject);
                }
            });
            XposedBridge.hookAllMethods(mainActivity, "onConfigurationChanged", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) EngineManager.onMainConfigChanged((Activity) param.thisObject);
                }
            });
            // UAPP repaints its own album-colour background here; re-assert our backdrop right after.
            safeHook(mainActivity, "B", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) { EngineManager.requestApplySoon(); }
            });
        } else {
            log("ScreenSlidePagerActivity not found, falling back to generic Activity hooks");
        }

        Class<?> currentSong = XposedHelpers.findClassIfExists(UAPP + ".CurrentSongFragment", lp.classLoader);
        if (currentSong != null) {
            safeHook(currentSong, "P", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    EngineManager.requestApplySoon();
                    LyricsController.syncFromFragment(param.thisObject);
                }
            });
            XposedBridge.hookAllMethods(currentSong, "onViewCreated", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    EngineManager.requestApplySoon();
                    LyricsController.syncFromFragment(param.thisObject);
                }
            });
            // UAPP's UI refresh loop calls O(long positionMs) about twice per second; we only read it.
            safeHook(currentSong, "O", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Long) {
                        LyricsController.onPosition((Long) param.args[0]);
                        LyricsController.periodicSyncFromFragment(param.thisObject);
                    }
                }
            }, long.class);
            // Metadata update methods that already receive ESDTrackInfo; read-only observation.
            XC_MethodHook trackInfoHook = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length >= 2 && param.args[1] != null) {
                        LyricsController.onTrackObject(param.args[1]);
                    }
                }
            };
            try { XposedBridge.hookAllMethods(currentSong, "L", trackInfoHook); } catch (Throwable ignored) {}
            try { XposedBridge.hookAllMethods(currentSong, "N", trackInfoHook); } catch (Throwable ignored) {}
        }

        Class<?> miniPlayer = XposedHelpers.findClassIfExists(UAPP + ".MiniPlayerFragment", lp.classLoader);
        if (miniPlayer != null) {
            safeHook(miniPlayer, "H", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) { EngineManager.requestApplySoon(); }
            }, TextView.class, TextView.class);
            safeHook(miniPlayer, "K", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) { EngineManager.requestApplySoon(); }
            }, TextView.class, TextView.class, int.class);
        }

        // Album artwork arrives through ImageView; only the two artwork ids trigger palette work.
        XC_MethodHook imageHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.thisObject instanceof ImageView) EngineManager.onImageChanged((ImageView) param.thisObject);
            }
        };
        try {
            XposedHelpers.findAndHookMethod(ImageView.class, "setImageDrawable", Drawable.class, imageHook);
            XposedHelpers.findAndHookMethod(ImageView.class, "setImageBitmap", Bitmap.class, imageHook);
            XposedHelpers.findAndHookMethod(ImageView.class, "setImageResource", int.class, imageHook);
        } catch (Throwable t) {
            log("image hooks failed: " + t);
        }

        // Word-synced native lyrics overlay + legacy glow/karaoke fallback behind UAPP's LrcView.
        Class<?> lrcView = XposedHelpers.findClassIfExists(UAPP + ".LrcView", lp.classLoader);
        if (lrcView != null) {
            // UAPP feeds the playback clock (ms) to LrcView.e(long) every UI refresh.
            safeHook(lrcView, "e", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length >= 1 && param.args[0] instanceof Long) {
                        LyricsController.onPosition((Long) param.args[0]);
                    }
                }
            }, long.class);
            safeHook(lrcView, "onDraw", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof View && param.args != null && param.args.length > 0 && param.args[0] instanceof Canvas) {
                        View v = (View) param.thisObject;
                        Canvas canvas = (Canvas) param.args[0];
                        try {
                            if (SyncedLyricsRenderer.draw(v, canvas)) {
                                param.setResult(null);
                                return;
                            }
                        } catch (Throwable ignored) {}
                        LyricFx.onDrawBefore(v, canvas);
                    }
                }
            }, Canvas.class);
        }

        // Generic secondary screens (Preferences) and dialogs.
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) {
                        Activity a = (Activity) param.thisObject;
                        if (UappIds.PKG.equals(a.getPackageName()) && !EngineManager.isMainActivity(a)
                                && !a.getClass().getName().endsWith("ScreenSlidePagerActivity")) {
                            GenericTheme.onNonMainActivityResumed(a);
                        }
                    }
                }
            });
        } catch (Throwable t) {
            log("generic activity hook failed: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(Dialog.class, "show", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Dialog) GenericTheme.applyDialog((Dialog) param.thisObject);
                }
            });
        } catch (Throwable t) {
            log("dialog hook failed: " + t);
        }
    }

    private static void safeHook(Class<?> clazz, String method, XC_MethodHook hook, Object... params) {
        try {
            Object[] args = new Object[params.length + 1];
            System.arraycopy(params, 0, args, 0, params.length);
            args[params.length] = hook;
            XposedHelpers.findAndHookMethod(clazz, method, args);
        } catch (Throwable t) {
            log("hook " + clazz.getSimpleName() + "." + method + " skipped: " + t);
        }
    }

    private static void log(String msg) {
        try { XposedBridge.log("AuroraUI: " + msg); } catch (Throwable ignored) {}
        try { android.util.Log.d("AuroraUI", msg); } catch (Throwable ignored) {}
    }
}
