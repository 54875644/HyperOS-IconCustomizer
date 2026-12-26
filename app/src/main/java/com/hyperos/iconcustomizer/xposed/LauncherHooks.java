package com.hyperos.iconcustomizer.xposed;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherActivityInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.view.View;

import com.hyperos.iconcustomizer.util.IconArt;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * Hooks for com.miui.home (System Launcher, RELEASE-6.01.05.2408).
 *
 * <p>Icons are overridden at the final ShortcutIcon.setIconDrawable(...) boundary so that home
 * screen, app drawer, folders and large-icon spans (1x1 / 2x1 / 1x2 / 2x2) all pick up the same
 * custom artwork, regardless of IconCache state. Labels are overridden in ShortcutInfo.getTitle
 * and ShortcutIcon.setTitle.</p>
 */
public final class LauncherHooks {
    private static final String TAG = "IconCustomizer/Launcher";
    private static final LruCache<String, Bitmap> RENDER_CACHE = new LruCache<>(24);

    private static volatile Context sApp;
    private static volatile boolean sReceiverRegistered;

    private LauncherHooks() {
    }

    public static void install(XposedModule module, ClassLoader cl) {
        hookApplication(module, cl);
        hookShortcutIcon(module, cl);
        hookShortcutInfo(module, cl);
        hookFolderPreview(module, cl);
        hookIconProvider(module, cl);
    }

    private static void hookApplication(XposedModule module, ClassLoader cl) {
        Class<?> appCls = Reflect.loadClass(cl, "com.miui.home.launcher.Application");
        Method onCreate = Reflect.findMethod(appCls, "onCreate");
        if (onCreate == null) {
            module.log(Log.WARN, TAG, "Application.onCreate not found; launcher hooks partially active");
            return;
        }
        module.hook(onCreate).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
            @Override
            public Object intercept(Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    Context app = (Context) chain.getThisObject();
                    onAppCreated(module, app);
                } catch (Throwable t) {
                    module.log(Log.WARN, TAG, "onAppCreated failed", t);
                }
                return result;
            }
        });
    }

    private static void onAppCreated(XposedModule module, Context app) {
        if (app == null || sApp != null) {
            return;
        }
        sApp = app.getApplicationContext();
        RemoteConfig.configure(sApp);
        RemoteConfig.reloadNow(sApp);
        RemoteConfig.markHooked(sApp, HookContract.TAG_HOME);
        registerRefreshReceiver(module, sApp);
        module.log(Log.INFO, TAG, "launcher hooks active");
    }

    private static void registerRefreshReceiver(XposedModule module, Context app) {
        if (sReceiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(HookContract.ACTION_CONFIG_CHANGED);
        filter.addAction(HookContract.ACTION_RELOAD_LAUNCHER);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                try {
                    RemoteConfig.invalidate();
                    RemoteConfig.markHooked(context, HookContract.TAG_HOME);
                    final Context appContext = context.getApplicationContext();
                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> reloadLauncher(module, appContext), 80L);
                } catch (Throwable t) {
                    module.log(Log.WARN, TAG, "refresh broadcast failed", t);
                }
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(receiver, filter);
            }
            sReceiverRegistered = true;
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "registerReceiver failed", t);
        }
    }

    private static void reloadLauncher(XposedModule module, Context appContext) {
        try {
            Class<?> appCls = Class.forName("com.miui.home.launcher.Application", false, appContext.getClassLoader());
            Object launcher = Reflect.invokeStatic(appCls, "getLauncher");
            if (launcher == null) {
                return;
            }
            Method forceReload = Reflect.findMethod(launcher.getClass(), "forceReload");
            if (forceReload != null) {
                forceReload.invoke(launcher);
                module.log(Log.INFO, TAG, "launcher forceReload invoked");
            }
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "forceReload failed", t);
        }
    }

    private static void hookShortcutIcon(XposedModule module, ClassLoader cl) {
        Class<?> iconCls = Reflect.loadClass(cl, "com.miui.home.launcher.ShortcutIcon");
        if (iconCls == null) {
            module.log(Log.WARN, TAG, "ShortcutIcon not found");
            return;
        }

        // 1) Final icon boundary: covers home, drawer, folders, large icons and folder previews.
        Method setIcon = Reflect.findMethod(iconCls, "setIconDrawable", Drawable.class, Bitmap.class);
        if (setIcon != null) {
            module.hook(setIcon).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        View self = (View) chain.getThisObject();
                        if (self != null) {
                            Object tag = self.getTag();
                            if (tag != null && !isToggle(tag) && isAppItem(tag)) {
                                String pkg = packageOf(tag);
                                Context ctx = self.getContext();
                                RemoteConfig.Entry entry = RemoteConfig.getEntry(ctx, pkg);
                                if (entry != null && entry.hasIcon) {
                                    Bitmap source = RemoteConfig.getSourceBitmap(ctx, entry);
                                    if (source != null) {
                                        int sx = clampSpan(Reflect.getIntField(tag, "spanX", 1));
                                        int sy = clampSpan(Reflect.getIntField(tag, "spanY", 1));
                                        boolean viewRounds = isBigIcon(tag)
                                                || self.getClass().getName().contains("BigShortcutIcon");
                                        // BigShortcutIcon stretches the drawable to
                                        // mLauncherIconWidth x mLauncherIconHeight, whose ratio on
                                        // HyperOS is not exactly 2:1 / 1:2. Match the real ratio.
                                        float aspectW = sx;
                                        float aspectH = sy;
                                        if (viewRounds) {
                                            int iw = Reflect.getIntField(self, "mLauncherIconWidth", 0);
                                            int ih = Reflect.getIntField(self, "mLauncherIconHeight", 0);
                                            if (iw > 0 && ih > 0) {
                                                aspectW = iw;
                                                aspectH = ih;
                                            } else if (self.getWidth() > 0 && self.getHeight() > 0) {
                                                aspectW = self.getWidth();
                                                aspectH = self.getHeight();
                                            }
                                        }
                                        Bitmap rendered = renderIcon(
                                                entry, source, sx, sy, !viewRounds, aspectW, aspectH);
                                        if (rendered != null) {
                                            if (viewRounds) {
                                                // Let BigShortcutIcon apply the exact HyperOS corner mask.
                                                Reflect.setIntField(tag, "mEnableIconMask", 1);
                                            }
                                            Drawable custom = new BitmapDrawable(ctx.getResources(), rendered);
                                            return chain.proceed(new Object[]{custom, chain.getArg(1)});
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Throwable t) {
                        module.log(Log.WARN, TAG, "setIconDrawable override failed", t);
                    }
                    return chain.proceed();
                }
            });
        } else {
            module.log(Log.WARN, TAG, "ShortcutIcon.setIconDrawable not found");
        }

        // 2) Label boundary: keep display, content description and accessibility in sync.
        Method setTitle = Reflect.findMethod(iconCls, "setTitle", CharSequence.class);
        if (setTitle != null) {
            module.hook(setTitle).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        View self = (View) chain.getThisObject();
                        if (self != null) {
                            Object tag = self.getTag();
                            if (tag != null && !isToggle(tag) && isAppItem(tag)) {
                                String customName = RemoteConfig.getCustomName(self.getContext(), packageOf(tag));
                                if (customName != null) {
                                    return chain.proceed(new Object[]{customName});
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        } else {
            module.log(Log.WARN, TAG, "ShortcutIcon.setTitle not found");
        }
    }

    private static void hookShortcutInfo(XposedModule module, ClassLoader cl) {
        Class<?> infoCls = Reflect.loadClass(cl, "com.miui.home.launcher.ShortcutInfo");
        if (infoCls == null) {
            return;
        }
        Method getTitle = Reflect.findMethod(infoCls, "getTitle", Context.class);
        if (getTitle == null) {
            module.log(Log.WARN, TAG, "ShortcutInfo.getTitle not found");
            return;
        }
        module.hook(getTitle).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
            @Override
            public Object intercept(Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self != null && !isToggle(self) && isAppItem(self)) {
                        Context ctx = (Context) chain.getArg(0);
                        String customName = RemoteConfig.getCustomName(ctx, packageOf(self));
                        if (customName != null) {
                            return customName;
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            }
        });
    }

    private static void hookFolderPreview(XposedModule module, ClassLoader cl) {
        Class<?> previewCls = Reflect.loadClass(cl, "com.miui.home.folder.FolderPreviewIconView");
        if (previewCls == null) {
            return;
        }
        Method setImage = Reflect.findMethod(previewCls, "setImageDrawable", Drawable.class);
        if (setImage == null) {
            return;
        }
        module.hook(setImage).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
            @Override
            public Object intercept(Chain chain) throws Throwable {
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof View) {
                        View view = (View) self;
                        Object buddy = Reflect.invokeNoArg(self, "getMBuddyInfo");
                        if (buddy != null && !isToggle(buddy) && isAppItem(buddy)) {
                            String pkg = packageOf(buddy);
                            Context ctx = view.getContext();
                            RemoteConfig.Entry entry = RemoteConfig.getEntry(ctx, pkg);
                            if (entry != null && entry.hasIcon) {
                                Bitmap source = RemoteConfig.getSourceBitmap(ctx, entry);
                                Bitmap rendered = renderIcon(entry, source, 1, 1, true);
                                if (rendered != null) {
                                    return chain.proceed(new Object[]{
                                            new BitmapDrawable(ctx.getResources(), rendered)});
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            }
        });
    }

    private static void hookIconProvider(XposedModule module, ClassLoader cl) {
        Class<?> providerCls = Reflect.loadClass(cl, "com.miui.home.icon.IconProvider");
        if (providerCls == null) {
            return;
        }
        Method getActivityIcon = Reflect.findMethod(
                providerCls, "getActivityIcon", LauncherActivityInfo.class);
        if (getActivityIcon == null) {
            return;
        }
        module.hook(getActivityIcon).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new io.github.libxposed.api.XposedInterface.Hooker() {
            @Override
            public Object intercept(Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    Object arg = chain.getArg(0);
                    if (arg instanceof LauncherActivityInfo) {
                        ComponentName cn = ((LauncherActivityInfo) arg).getComponentName();
                        String pkg = cn == null ? null : cn.getPackageName();
                        Context ctx = RemoteConfig.appContext();
                        RemoteConfig.Entry entry = RemoteConfig.getEntry(ctx, pkg);
                        if (entry != null && entry.hasIcon && ctx != null) {
                            Bitmap source = RemoteConfig.getSourceBitmap(ctx, entry);
                            Bitmap rendered = renderIcon(entry, source, 1, 1, true);
                            if (rendered != null) {
                                return new BitmapDrawable(ctx.getResources(), rendered);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            }
        });
    }

    private static int clampSpan(int v) {
        if (v < 1) {
            return 1;
        }
        return Math.min(v, 2);
    }

    private static Bitmap renderIcon(RemoteConfig.Entry entry, Bitmap source, int sx, int sy, boolean preRound) {
        return renderIcon(entry, source, sx, sy, preRound, sx, sy);
    }

    private static Bitmap renderIcon(
            RemoteConfig.Entry entry, Bitmap source, int sx, int sy, boolean preRound,
            float aspectW, float aspectH) {
        if (source == null || source.isRecycled() || aspectW <= 0f || aspectH <= 0f) {
            return null;
        }
        int keyAspectW = Math.round(aspectW * 100f);
        int keyAspectH = Math.round(aspectH * 100f);
        String key = entry.pkg + "#" + entry.version + "#" + sx + "x" + sy + "#" + preRound
                + "#" + keyAspectW + ":" + keyAspectH;
        Bitmap cached = RENDER_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        Bitmap rendered;
        if (sx == 1 && sy == 1 && keyAspectW == 100 && keyAspectH == 100) {
            rendered = IconArt.spanIcon(source, sx, sy, preRound);
        } else {
            rendered = IconArt.spanIconAspect(source, aspectW, aspectH, preRound);
        }
        if (rendered != null) {
            RENDER_CACHE.put(key, rendered);
        }
        return rendered;
    }

    private static boolean isBigIcon(Object tag) {
        Object type = Reflect.invokeNoArg(tag, "getIconType");
        return type instanceof Integer && ((Integer) type) == 8;
    }

    private static boolean isToggle(Object tag) {
        Object type = Reflect.invokeNoArg(tag, "getIconType");
        return type instanceof Integer && ((Integer) type) == 3;
    }

    /**
     * Only real app icons (ItemInfo.itemType == 0) are customized. Deep shortcuts and widgets can
     * share a package name but must keep their own artwork/title.
     */
    private static boolean isAppItem(Object tag) {
        if (tag == null) {
            return false;
        }
        Object type = Reflect.getField(tag, "itemType");
        if (type instanceof Number) {
            return ((Number) type).intValue() == 0;
        }
        Object res = Reflect.invokeNoArg(tag, "isApplication");
        if (res instanceof Boolean) {
            return (Boolean) res;
        }
        return true;
    }

    private static String packageOf(Object tag) {
        if (tag == null) {
            return null;
        }
        try {
            Object pkg = Reflect.invokeNoArg(tag, "getPackageName");
            if (pkg instanceof String && !((String) pkg).isEmpty()) {
                return (String) pkg;
            }
            Object cn = Reflect.invokeNoArg(tag, "getComponentName");
            if (cn instanceof ComponentName) {
                return ((ComponentName) cn).getPackageName();
            }
            cn = Reflect.getField(tag, "componentName");
            if (cn instanceof ComponentName) {
                return ((ComponentName) cn).getPackageName();
            }
            Object intent = Reflect.getField(tag, "mIntent");
            if (intent instanceof Intent) {
                ComponentName c = ((Intent) intent).getComponent();
                if (c != null) {
                    return c.getPackageName();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}