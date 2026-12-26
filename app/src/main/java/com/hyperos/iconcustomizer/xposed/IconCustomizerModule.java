package com.hyperos.iconcustomizer.xposed;

import android.util.Log;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * LSPosed API 102 entry point (see META-INF/xposed/java_init.list).
 */
public final class IconCustomizerModule extends XposedModule {
    private static final String TAG = "IconCustomizer";

    public IconCustomizerModule() {
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        ClassLoader cl = param.getDefaultClassLoader();
        try {
            if ("com.miui.home".equals(pkg)) {
                LauncherHooks.install(this, cl);
            } else if ("com.android.thememanager".equals(pkg)) {
                ThemeHooks.install(this, cl);
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "Failed to install hooks for " + pkg, t);
        }
    }
}