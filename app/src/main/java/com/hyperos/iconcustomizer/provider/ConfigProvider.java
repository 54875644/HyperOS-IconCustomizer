package com.hyperos.iconcustomizer.provider;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.text.TextUtils;

import com.hyperos.iconcustomizer.data.ConfigStore;
import com.hyperos.iconcustomizer.xposed.HookContract;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

/**
 * Exported, caller-restricted bridge used by the hooked ThemeManager and Launcher processes.
 * All custom data stays inside this module's private app directory.
 */
public final class ConfigProvider extends ContentProvider {
    private ConfigStore store;

    @Override
    public boolean onCreate() {
        store = new ConfigStore(getCtx());
        return true;
    }

    private Context getCtx() {
        Context ctx = getContext();
        if (ctx == null) {
            throw new IllegalStateException("provider context is null");
        }
        return ctx;
    }

    private boolean isAllowedCaller(boolean write) {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid == 0) {
            return true;
        }
        String[] pkgs;
        try {
            pkgs = getCtx().getPackageManager().getPackagesForUid(uid);
        } catch (Throwable t) {
            return false;
        }
        if (pkgs == null) {
            return false;
        }
        boolean theme = false;
        boolean launcher = false;
        for (String p : pkgs) {
            if (HookContract.THEME_PKG.equals(p)) {
                theme = true;
            } else if (HookContract.LAUNCHER_PKG.equals(p)) {
                launcher = true;
            }
        }
        if (theme) {
            return true;
        }
        // Launcher is read-only: it may read config, icon files and mark itself hooked.
        return !write && launcher;
    }

    private boolean isThemeOrSelf() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid == 0) {
            return true;
        }
        String[] pkgs;
        try {
            pkgs = getCtx().getPackageManager().getPackagesForUid(uid);
        } catch (Throwable t) {
            return false;
        }
        if (pkgs != null) {
            for (String p : pkgs) {
                if (HookContract.THEME_PKG.equals(p)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Bundle appBundle(String pkg) {
        Bundle b = new Bundle();
        String name = store.getCustomName(pkg);
        b.putString(HookContract.KEY_NAME, name == null ? "" : name);
        b.putBoolean(HookContract.KEY_HAS_ICON, store.hasCustomIcon(pkg));
        b.putLong(HookContract.KEY_ICON_VERSION, store.getIconVersion(pkg));
        b.putBoolean(HookContract.KEY_HIDE_MORE, store.isHideMoreIcons());
        return b;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (method == null) {
            return null;
        }
        boolean writeMethod = HookContract.METHOD_COMMIT.equals(method)
                || HookContract.METHOD_RESET_APP.equals(method)
                || HookContract.METHOD_RESET_ALL.equals(method);
        if (!isAllowedCaller(writeMethod)) {
            throw new SecurityException("caller is not allowed to call " + method);
        }

        switch (method) {
            case HookContract.METHOD_GET_ALL: {
                Bundle out = new Bundle();
                out.putBoolean(HookContract.KEY_HIDE_MORE, store.isHideMoreIcons());
                out.putLong("global_rev", store.getGlobalRev());
                ArrayList<String> rows = new ArrayList<>();
                List<String> pkgs = store.getConfiguredPackages();
                for (String pkg : pkgs) {
                    String name = store.getCustomName(pkg);
                    rows.add(pkg + HookContract.ENTRY_SEP
                            + (name == null ? "" : name) + HookContract.ENTRY_SEP
                            + (store.hasCustomIcon(pkg) ? "1" : "0") + HookContract.ENTRY_SEP
                            + store.getIconVersion(pkg));
                }
                out.putStringArrayList(HookContract.KEY_ENTRIES, rows);
                return out;
            }
            case HookContract.METHOD_GET_APP: {
                if (TextUtils.isEmpty(arg)) {
                    return null;
                }
                return appBundle(arg);
            }
            case HookContract.METHOD_COMMIT: {
                if (TextUtils.isEmpty(arg) || extras == null) {
                    return null;
                }
                String pkg = arg;
                String cleanName = HookContract.sanitizeName(extras.getString(HookContract.KEY_NAME, ""));
                store.setCustomName(pkg, cleanName);

                boolean removeIcon = extras.getBoolean(HookContract.KEY_REMOVE_ICON, false);
                boolean hasNewIcon = extras.getBoolean(HookContract.KEY_HAS_NEW_ICON, false);
                if (removeIcon) {
                    store.setIconPresent(pkg, false);
                } else if (hasNewIcon) {
                    File icon = store.iconFile(pkg);
                    if (icon.isFile() && icon.length() > 0) {
                        store.setIconPresent(pkg, true);
                    }
                }
                store.bumpIconVersion(pkg);
                notifyConfigChanged(getCtx(), pkg, true);
                Bundle res = appBundle(pkg);
                res.putLong("global_rev", store.getGlobalRev());
                return res;
            }
            case HookContract.METHOD_RESET_APP: {
                if (TextUtils.isEmpty(arg)) {
                    return null;
                }
                store.removeApp(arg);
                notifyConfigChanged(getCtx(), arg, true);
                return appBundle(arg);
            }
            case HookContract.METHOD_RESET_ALL: {
                store.resetAll();
                notifyConfigChanged(getCtx(), "", true);
                return null;
            }
            case HookContract.METHOD_MARK_HOOKED: {
                if (HookContract.TAG_HOME.equals(arg) || HookContract.TAG_THEME.equals(arg)) {
                    store.markHooked(arg);
                }
                return null;
            }
            case HookContract.METHOD_GET_STATUS: {
                Bundle out = new Bundle();
                out.putLong("hooked_home", store.getHookedAt(HookContract.TAG_HOME));
                out.putLong("hooked_theme", store.getHookedAt(HookContract.TAG_THEME));
                out.putLong("global_rev", store.getGlobalRev());
                return out;
            }
            default:
                return super.call(method, arg, extras);
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        boolean write = mode != null && mode.contains("w");
        if (write ? !isThemeOrSelf() : !isAllowedCaller(false)) {
            throw new SecurityException("caller is not allowed to access icon file");
        }
        String pkg = parseIconPackage(uri);
        File file = store.iconFile(pkg);
        if (write) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            int flags = ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE
                    | ParcelFileDescriptor.MODE_WRITE_ONLY;
            return ParcelFileDescriptor.open(file, flags);
        }
        if (!file.isFile()) {
            throw new FileNotFoundException(file.getAbsolutePath());
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private String parseIconPackage(Uri uri) throws FileNotFoundException {
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2 || !"icon".equals(segs.get(0))) {
            throw new FileNotFoundException("bad icon uri: " + uri);
        }
        String pkg = segs.get(1);
        if (TextUtils.isEmpty(pkg) || pkg.length() > 200 || !pkg.matches("[A-Za-z0-9._-]+")) {
            throw new FileNotFoundException("bad package name");
        }
        return pkg;
    }

    @Override
    public String getType(Uri uri) {
        List<String> segs = uri.getPathSegments();
        if (segs != null && segs.size() == 2 && "icon".equals(segs.get(0))) {
            return "image/png";
        }
        return null;
    }

    /** Sends an explicit refresh broadcast to the hooked launcher process. */
    public static void notifyConfigChanged(Context context, String pkg, boolean reloadLauncher) {
        try {
            Intent i = new Intent(reloadLauncher
                    ? HookContract.ACTION_CONFIG_CHANGED
                    : HookContract.ACTION_RELOAD_LAUNCHER);
            i.setPackage(HookContract.LAUNCHER_PKG);
            if (pkg != null && !pkg.isEmpty()) {
                i.putExtra(HookContract.KEY_PACKAGE, pkg);
            }
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            context.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    public static void notifyManualReload(Context context) {
        try {
            Intent i = new Intent(HookContract.ACTION_RELOAD_LAUNCHER);
            i.setPackage(HookContract.LAUNCHER_PKG);
            i.putExtra("manual", true);
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            context.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String[] getStreamTypes(Uri uri, String mimeTypeFilter) {
        return new String[]{"image/png"};
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("insert is not supported");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("delete is not supported");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("update is not supported");
    }
}