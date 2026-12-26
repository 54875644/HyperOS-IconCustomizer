package com.hyperos.iconcustomizer.xposed;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;

import com.hyperos.iconcustomizer.util.IconArt;

import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Process-local, read-only cache of the module configuration. Loaded from ConfigProvider in a
 * single IPC call and invalidated by the explicit refresh broadcast from the module app.
 */
public final class RemoteConfig {
    public static final class Entry {
        public final String pkg;
        public final String name;
        public final boolean hasIcon;
        public final long version;

        Entry(String pkg, String name, boolean hasIcon, long version) {
            this.pkg = pkg;
            this.name = (name == null || name.isEmpty()) ? null : name;
            this.hasIcon = hasIcon;
            this.version = version;
        }
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static final Map<String, Bitmap> ICON_CACHE = new ConcurrentHashMap<>();

    private static volatile Context sAppContext;
    private static volatile boolean sLoaded = false;
    private static volatile boolean sLoadOk = false;
    private static volatile long sLoadedAt = 0L;
    private static volatile boolean sHideMoreIcons = true;

    private RemoteConfig() {
    }

    public static void configure(Context context) {
        if (context != null) {
            sAppContext = context.getApplicationContext();
        }
    }

    public static Context appContext() {
        return sAppContext;
    }

    private static Context pick(Context context) {
        return context != null ? context : sAppContext;
    }

    public static void invalidate() {
        sLoaded = false;
        sLoadOk = false;
        ENTRIES.clear();
        ICON_CACHE.clear();
    }

    private static synchronized void ensureLoaded(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (sLoaded && (sLoadOk || now - sLoadedAt < 5000L)) {
            return;
        }
        sLoadedAt = now;
        sLoaded = true;
        Context ctx = pick(context);
        if (ctx == null) {
            sLoadOk = false;
            return;
        }
        try {
            Bundle res = ctx.getContentResolver().call(
                    HookContract.BASE_URI, HookContract.METHOD_GET_ALL, null, null);
            ENTRIES.clear();
            if (res != null) {
                sHideMoreIcons = res.getBoolean(HookContract.KEY_HIDE_MORE, true);
                java.util.ArrayList<String> rows = res.getStringArrayList(HookContract.KEY_ENTRIES);
                if (rows != null) {
                    for (String row : rows) {
                        if (row == null) {
                            continue;
                        }
                        String[] parts = row.split(String.valueOf(HookContract.ENTRY_SEP), -1);
                        if (parts.length < 4 || TextUtils.isEmpty(parts[0])) {
                            continue;
                        }
                        long version;
                        try {
                            version = Long.parseLong(parts[3]);
                        } catch (Throwable t) {
                            version = 0L;
                        }
                        Entry e = new Entry(parts[0], parts[1], "1".equals(parts[2]), version);
                        ENTRIES.put(e.pkg, e);
                    }
                }
                sLoadOk = true;
            } else {
                sLoadOk = false;
            }
        } catch (Throwable t) {
            sLoadOk = false;
            ENTRIES.clear();
        }
    }

    public static void reloadNow(Context context) {
        invalidate();
        ensureLoaded(context);
    }

    public static Entry getEntry(Context context, String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return null;
        }
        ensureLoaded(context);
        return ENTRIES.get(pkg);
    }

    public static String getCustomName(Context context, String pkg) {
        Entry e = getEntry(context, pkg);
        return e == null ? null : e.name;
    }

    public static boolean hasCustomIcon(Context context, String pkg) {
        Entry e = getEntry(context, pkg);
        return e != null && e.hasIcon;
    }

    public static boolean isHideMoreIcons(Context context) {
        ensureLoaded(context);
        return sHideMoreIcons;
    }

    public static boolean isNightMode(Context context) {
        if (context == null) {
            return true;
        }
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Direct provider call used by the picker page so it always sees the latest values. */
    public static Bundle fetchAppConfig(Context context, String pkg) {
        try {
            return context.getContentResolver().call(
                    HookContract.BASE_URI, HookContract.METHOD_GET_APP, pkg, null);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Bitmap getSourceBitmap(Context context, Entry entry) {
        if (entry == null || !entry.hasIcon) {
            return null;
        }
        String key = entry.pkg + "#" + entry.version;
        Bitmap cached = ICON_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        Context ctx = pick(context);
        if (ctx == null) {
            return null;
        }
        try (InputStream in = ctx.getContentResolver().openInputStream(HookContract.iconUri(entry.pkg))) {
            byte[] data = IconArt.readAll(in);
            Bitmap bmp = IconArt.decodeScaled(data, 512);
            if (bmp != null) {
                String prefix = entry.pkg + "#";
                for (String oldKey : new java.util.ArrayList<>(ICON_CACHE.keySet())) {
                    if (oldKey.startsWith(prefix) && !oldKey.equals(key)) {
                        ICON_CACHE.remove(oldKey);
                    }
                }
                ICON_CACHE.put(key, bmp);
                return bmp;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static void markHooked(Context context, String tag) {
        Context ctx = pick(context);
        if (ctx == null) {
            return;
        }
        try {
            ctx.getContentResolver().call(
                    HookContract.BASE_URI, HookContract.METHOD_MARK_HOOKED, tag, null);
        } catch (Throwable ignored) {
        }
    }
}