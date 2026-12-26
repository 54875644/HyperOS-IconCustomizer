package com.hyperos.iconcustomizer.xposed;

import android.net.Uri;

/**
 * Constants shared by the module app, its ContentProvider and code injected into scoped apps.
 */
public final class HookContract {
    public static final String MODULE_PKG = "com.hyperos.iconcustomizer";
    public static final String THEME_PKG = "com.android.thememanager";
    public static final String LAUNCHER_PKG = "com.miui.home";

    public static final String AUTHORITY = "com.hyperos.iconcustomizer.provider";
    public static final Uri BASE_URI = Uri.parse("content://" + AUTHORITY);

    public static final String ACTION_CONFIG_CHANGED =
            "com.hyperos.iconcustomizer.action.CONFIG_CHANGED";
    public static final String ACTION_RELOAD_LAUNCHER =
            "com.hyperos.iconcustomizer.action.RELOAD_LAUNCHER";

    // ContentProvider call methods
    public static final String METHOD_GET_ALL = "get_all_config";
    public static final String METHOD_GET_APP = "get_app_config";
    public static final String METHOD_COMMIT = "commit";
    public static final String METHOD_RESET_APP = "reset_app";
    public static final String METHOD_RESET_ALL = "reset_all";
    public static final String METHOD_MARK_HOOKED = "mark_hooked";
    public static final String METHOD_GET_STATUS = "get_status";

    // Bundle keys
    public static final String KEY_NAME = "name";
    public static final String KEY_HAS_ICON = "has_icon";
    public static final String KEY_ICON_VERSION = "icon_version";
    public static final String KEY_HIDE_MORE = "hide_more_icons";
    public static final String KEY_ENTRIES = "entries";
    public static final String KEY_HAS_NEW_ICON = "has_new_icon";
    public static final String KEY_REMOVE_ICON = "remove_icon";
    public static final String KEY_PACKAGE = "pkg";

    public static final String TAG_HOME = "home";
    public static final String TAG_THEME = "theme";

    public static final char ENTRY_SEP = '\u0001';

    private HookContract() {
    }

    public static Uri iconUri(String pkg) {
        return Uri.parse("content://" + AUTHORITY + "/icon/" + Uri.encode(pkg));
    }

    public static String sanitizeName(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t' || c == ENTRY_SEP) {
                sb.append(' ');
            } else if (c >= 0x20) {
                sb.append(c);
            }
        }
        String s = sb.toString().trim();
        while (s.contains("  ")) {
            s = s.replace("  ", " ");
        }
        if (s.length() > 32) {
            s = s.substring(0, 32).trim();
        }
        return s;
    }
}