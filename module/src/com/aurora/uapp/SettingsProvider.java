package com.aurora.uapp;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Read-only settings endpoint for the hooked UAPP process (plus a debug-only setter for adb/shell). */
public class SettingsProvider extends ContentProvider {
    @Override
    public void attachInfo(Context context, ProviderInfo info) {
        super.attachInfo(context, info);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        if (uri != null && uri.getPath() != null && uri.getPath().startsWith("/font/")) return "font/ttf";
        return "application/json";
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        if ("get".equals(method) || "ping".equals(method)) {
            String json = SettingsStore.load(getContext()).toJson().toString();
            out.putString("json", json);
            out.putBoolean("ok", true);
            return out;
        }
        if ("getrules".equals(method)) {
            RulesStore.Snapshot s = RulesStore.readBest(getContext());
            out.putString("content", s == null ? "" : s.content);
            out.putBoolean("ok", true);
            return out;
        }
        if ("setrules".equals(method)) {
            int uid = Binder.getCallingUid();
            int myUid = Process.myUid();
            if (uid != myUid && uid != 0 && uid != 2000) {
                throw new SecurityException("Aurora UI rules are read-only for this caller");
            }
            String content = extras != null ? extras.getString("content") : null;
            if (content == null) content = arg == null ? "" : arg;
            RulesStore.write(getContext(), content);
            if (getContext() != null) SettingsStore.notifyChanged(getContext());
            out.putBoolean("ok", true);
            return out;
        }
        if ("set".equals(method) || "reset".equals(method)) {
            int uid = Binder.getCallingUid();
            int myUid = Process.myUid();
            // Our own app, root shell and adb shell may write. The hooked app (UAPP) cannot.
            if (uid != myUid && uid != 0 && uid != 2000) {
                throw new SecurityException("Aurora UI settings are read-only for this caller");
            }
            UiSettings s;
            if ("reset".equals(method)) {
                s = new UiSettings();
            } else {
                String extraJson = extras != null ? extras.getString("json") : null;
                String json = extraJson != null ? extraJson : arg;
                s = UiSettings.fromJson(json);
            }
            if (getContext() != null) {
                SettingsStore.save(getContext(), s);
                SettingsStore.notifyChanged(getContext());
            }
            out.putBoolean("ok", true);
            out.putString("json", s.toJson().toString());
            return out;
        }
        out.putBoolean("ok", false);
        return out;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        String path = uri == null ? null : uri.getPath();
        if (path != null && path.startsWith("/font/")) {
            String name = path.substring("/font/".length());
            if (isAllowedFont(name)) {
                try {
                    return getContext().getAssets().openFd("fonts/" + name);
                } catch (Throwable t) {
                    // Assets may be compressed in some builds; stream through a pipe.
                    try {
                        final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                        final Context ctx = getContext();
                        final String asset = "fonts/" + name;
                        Thread th = new Thread(() -> {
                            InputStream in = null;
                            OutputStream out = null;
                            try {
                                in = ctx.getAssets().open(asset);
                                out = new FileOutputStream(pipe[1].getFileDescriptor());
                                byte[] buf = new byte[16384];
                                int n;
                                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                                out.flush();
                            } catch (Throwable ignored) {
                            } finally {
                                try { if (in != null) in.close(); } catch (Throwable ignored) {}
                                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                                try { pipe[1].close(); } catch (Throwable ignored) {}
                            }
                        }, "aurora-font-pipe");
                        th.setDaemon(true);
                        th.start();
                        return new AssetFileDescriptor(pipe[0], 0, AssetFileDescriptor.UNKNOWN_LENGTH);
                    } catch (Throwable t2) {
                        throw new java.io.FileNotFoundException("Unable to serve font " + name);
                    }
                }
            }
        }
        throw new java.io.FileNotFoundException("Not found: " + uri);
    }

    private static boolean isAllowedFont(String name) {
        if (name == null) return false;
        switch (name) {
            case "Inter.ttf":
            case "Manrope.ttf":
            case "Outfit.ttf":
            case "PlayfairDisplay.ttf":
            case "SpaceGrotesk.ttf":
            case "JetBrainsMono.ttf":
                return true;
            default:
                return false;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
