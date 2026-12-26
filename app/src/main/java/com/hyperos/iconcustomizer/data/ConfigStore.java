package com.hyperos.iconcustomizer.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Single source of truth for module configuration. Lives in the module app's private storage.
 */
public final class ConfigStore {
    private static final String PREFS_NAME = "icon_customizer";

    private static final String KEY_HIDE_MORE = "hide_more_icons";
    private static final String PREFIX_NAME = "name_";
    private static final String PREFIX_ICON = "icon_";
    private static final String PREFIX_VERSION = "ver_";
    private static final String PREFIX_HOOKED = "hooked_";
    private static final String KEY_GLOBAL_REV = "global_rev";

    private final Context appContext;
    private final SharedPreferences prefs;

    public ConfigStore(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isHideMoreIcons() {
        return prefs.getBoolean(KEY_HIDE_MORE, true);
    }

    public void setHideMoreIcons(boolean hide) {
        prefs.edit().putBoolean(KEY_HIDE_MORE, hide).commit();
    }

    public String getCustomName(String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return null;
        }
        String name = prefs.getString(PREFIX_NAME + pkg, null);
        return TextUtils.isEmpty(name) ? null : name;
    }

    public boolean setCustomName(String pkg, String name) {
        String clean = TextUtils.isEmpty(name) ? "" : name.trim();
        String old = prefs.getString(PREFIX_NAME + pkg, null);
        if (TextUtils.isEmpty(clean)) {
            if (old == null) {
                return false;
            }
            prefs.edit().remove(PREFIX_NAME + pkg).commit();
            return true;
        }
        if (clean.equals(old)) {
            return false;
        }
        prefs.edit().putString(PREFIX_NAME + pkg, clean).commit();
        return true;
    }

    public File iconFile(String pkg) {
        File dir = new File(appContext.getFilesDir(), "icons");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, safeFileName(pkg) + ".png");
    }

    public boolean hasCustomIcon(String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return false;
        }
        if (!prefs.getBoolean(PREFIX_ICON + pkg, false)) {
            return false;
        }
        File f = iconFile(pkg);
        return f.isFile() && f.length() > 0;
    }

    public long getIconVersion(String pkg) {
        return prefs.getLong(PREFIX_VERSION + pkg, 0L);
    }

    public void setIconPresent(String pkg, boolean present) {
        if (present) {
            prefs.edit().putBoolean(PREFIX_ICON + pkg, true).commit();
        } else {
            prefs.edit().remove(PREFIX_ICON + pkg).commit();
            //noinspection ResultOfMethodCallIgnored
            iconFile(pkg).delete();
        }
        bumpIconVersion(pkg);
    }

    public void bumpIconVersion(String pkg) {
        long next = prefs.getLong(PREFIX_VERSION + pkg, 0L) + 1L;
        prefs.edit()
                .putLong(PREFIX_VERSION + pkg, next)
                .putLong(KEY_GLOBAL_REV, getGlobalRev() + 1L)
                .commit();
    }

    public long getGlobalRev() {
        return prefs.getLong(KEY_GLOBAL_REV, 0L);
    }

    public List<String> getConfiguredPackages() {
        Set<String> pkgs = new HashSet<>();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(PREFIX_NAME)) {
                pkgs.add(key.substring(PREFIX_NAME.length()));
            } else if (key.startsWith(PREFIX_ICON)) {
                pkgs.add(key.substring(PREFIX_ICON.length()));
            }
        }
        List<String> out = new ArrayList<>();
        for (String pkg : pkgs) {
            if (TextUtils.isEmpty(pkg)) {
                continue;
            }
            if (getCustomName(pkg) != null || hasCustomIcon(pkg)) {
                out.add(pkg);
            }
        }
        Collections.sort(out);
        return out;
    }

    public boolean removeApp(String pkg) {
        boolean existed = getCustomName(pkg) != null || hasCustomIcon(pkg);
        prefs.edit()
                .remove(PREFIX_NAME + pkg)
                .remove(PREFIX_ICON + pkg)
                .putLong(PREFIX_VERSION + pkg, getIconVersion(pkg) + 1L)
                .putLong(KEY_GLOBAL_REV, getGlobalRev() + 1L)
                .commit();
        File f = iconFile(pkg);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        return existed;
    }

    public void resetAll() {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : new ArrayList<>(prefs.getAll().keySet())) {
            if (key.startsWith(PREFIX_NAME) || key.startsWith(PREFIX_ICON) || key.startsWith(PREFIX_VERSION)) {
                editor.remove(key);
            }
        }
        editor.putLong(KEY_GLOBAL_REV, getGlobalRev() + 1L);
        editor.commit();
        File dir = new File(appContext.getFilesDir(), "icons");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    public void markHooked(String tag) {
        prefs.edit().putLong(PREFIX_HOOKED + tag, System.currentTimeMillis()).commit();
    }

    public long getHookedAt(String tag) {
        return prefs.getLong(PREFIX_HOOKED + tag, 0L);
    }

    public void clearHooked(String tag) {
        prefs.edit().remove(PREFIX_HOOKED + tag).commit();
    }

    private static String safeFileName(String pkg) {
        return pkg.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}