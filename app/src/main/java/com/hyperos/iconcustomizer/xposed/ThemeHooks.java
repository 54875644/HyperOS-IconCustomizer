package com.hyperos.iconcustomizer.xposed;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * Hooks for com.android.thememanager (Theme Wallpaper 10.9.2.0), class
 * com.android.thememanager.activity.LargeIconPickerActivity &amp; LargeIconPickerFragment.
 */
public final class ThemeHooks {
    private static final String TAG = "IconCustomizer/Theme";

    private ThemeHooks() {
    }

    public static void install(XposedModule module, ClassLoader cl) {
        Class<?> activityCls = Reflect.loadClass(
                cl, "com.android.thememanager.activity.LargeIconPickerActivity");
        if (activityCls == null) {
            module.log(Log.WARN, TAG, "LargeIconPickerActivity not found");
            return;
        }
        hookActivity(module, activityCls);

        Class<?> fragmentCls = Reflect.loadClass(
                cl, "com.android.thememanager.activity.LargeIconPickerFragment");
        if (fragmentCls == null) {
            module.log(Log.WARN, TAG, "LargeIconPickerFragment not found");
            return;
        }
        Method onViewCreated = Reflect.findMethod(
                fragmentCls, "onViewCreated", View.class, android.os.Bundle.class);
        if (onViewCreated != null) {
            module.hook(onViewCreated).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    Object result = chain.proceed();
                    try {
                        PickerUi.inject(module, chain.getThisObject(), (View) chain.getArg(0));
                    } catch (Throwable t) {
                        module.log(Log.WARN, TAG, "picker inject failed", t);
                    }
                    return result;
                }
            });
        } else {
            module.log(Log.WARN, TAG, "LargeIconPickerFragment.onViewCreated not found");
        }

        Class<?> headerCls = Reflect.loadClass(
                cl, "com.android.thememanager.view.largeicon.LargeIconHeaderView");
        if (headerCls != null) {
            Method update = Reflect.findSingleParamMethod(headerCls, "r8s8", "SelectedElement");
            if (update != null) {
                module.hook(update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                    @Override
                    public Object intercept(Chain chain) throws Throwable {
                        Object result = chain.proceed();
                        try {
                            PickerUi.onHeaderUpdated(chain.getThisObject());
                        } catch (Throwable ignored) {
                        }
                        return result;
                    }
                });
            } else {
                module.log(Log.WARN, TAG, "LargeIconHeaderView preview update not found");
            }
        }

        module.log(Log.INFO, TAG, "theme picker hooks installed");

        hookAdapter(module, cl);
    }

    /**
     * Appends the "上传本地图标" tile to LargeIconPickerAdapter without subclassing
     * RecyclerView.Adapter / ViewHolder (host AndroidX classes are not visible to the module
     * class loader, and using a different copy would break RecyclerView type checks).
     */
    private static void hookAdapter(XposedModule module, ClassLoader cl) {
        Class<?> adapterCls = Reflect.loadClass(
                cl, "com.android.thememanager.recommend.view.listview.LargeIconPickerAdapter");
        if (adapterCls == null) {
            module.log(Log.WARN, TAG, "LargeIconPickerAdapter not found");
            return;
        }

        Method getItemCount = findDeclared(adapterCls, "getItemCount", 0, null);
        if (getItemCount != null && getItemCount.getReturnType() == int.class) {
            module.hook(getItemCount).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    Object result = chain.proceed();
                    int nativeCount = result instanceof Number ? ((Number) result).intValue() : 0;
                    try {
                        PickerUi.PageState st = PickerUi.stateForAdapter(chain.getThisObject());
                        if (st != null) {
                            st.nativeCount = nativeCount;
                            return nativeCount + 1;
                        }
                    } catch (Throwable ignored) {
                    }
                    return result;
                }
            });
        } else {
            module.log(Log.WARN, TAG, "adapter.getItemCount not found");
        }

        Method getItemViewType = findDeclared(adapterCls, "getItemViewType", 1, null);
        if (getItemViewType != null) {
            module.hook(getItemViewType).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        int position = (Integer) chain.getArg(0);
                        PickerUi.PageState st = PickerUi.stateForAdapter(chain.getThisObject());
                        if (st != null && st.isUploadPosition(position)) {
                            return PickerUi.VIEW_TYPE_UPLOAD;
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        }

        Method onCreate = findCreateViewHolder(adapterCls);
        if (onCreate != null) {
            module.hook(onCreate).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        int viewType = (Integer) chain.getArg(1);
                        if (viewType == PickerUi.VIEW_TYPE_UPLOAD) {
                            // Reuse the native purchased-icon holder layout (view type 0); its
                            // children are replaced in onBindViewHolder for our extra position.
                            return chain.proceed(new Object[]{chain.getArg(0), 0});
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        } else {
            module.log(Log.WARN, TAG, "adapter.onCreateViewHolder not found");
        }

        Method onBind = findBindViewHolder(adapterCls);
        if (onBind != null) {
            module.hook(onBind).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        int position = (Integer) chain.getArg(1);
                        PickerUi.PageState st = PickerUi.stateForAdapter(chain.getThisObject());
                        if (st != null && st.isUploadPosition(position)) {
                            PickerUi.bindUploadViewHolder(st, chain.getArg(0));
                            return null;
                        }
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        } else {
            module.log(Log.WARN, TAG, "adapter.onBindViewHolder not found");
        }
    }

    /**
     * R8 may rename the real onCreateViewHolder override (e.g. to "eqxt") while keeping a bridge
     * method named onCreateViewHolder. Locate the real implementation by its return type so the
     * hook is independent of the obfuscated name; fall back to the bridge method.
     */
    private static Method findCreateViewHolder(Class<?> clazz) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == ViewGroup.class
                    && m.getParameterTypes()[1] == int.class
                    && m.getReturnType().getSimpleName().endsWith("BaseLargeIconPickerViewHolder")) {
                m.setAccessible(true);
                return m;
            }
        }
        return findDeclared(clazz, "onCreateViewHolder", 2, null);
    }

    /**
     * Same as {@link #findCreateViewHolder(Class)} for the real onBindViewHolder override (e.g.
     * "oc"), matched by its (BaseLargeIconPickerViewHolder, int) -> void signature.
     */
    private static Method findBindViewHolder(Class<?> clazz) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getParameterCount() == 2
                    && m.getParameterTypes()[0].getSimpleName().endsWith("BaseLargeIconPickerViewHolder")
                    && m.getParameterTypes()[1] == int.class
                    && m.getReturnType() == void.class) {
                m.setAccessible(true);
                return m;
            }
        }
        return findDeclared(clazz, "onBindViewHolder", 2, "BaseLargeIconPickerViewHolder");
    }

    private static Method findDeclared(Class<?> clazz, String name, int paramCount, String param0Suffix) {
        Method fallback = null;
        for (Method m : clazz.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != paramCount) {
                continue;
            }
            if (param0Suffix != null) {
                if (paramCount > 0
                        && m.getParameterTypes()[0].getSimpleName().endsWith(param0Suffix)) {
                    m.setAccessible(true);
                    return m;
                }
                if (fallback == null) {
                    fallback = m;
                }
            } else {
                m.setAccessible(true);
                return m;
            }
        }
        if (fallback != null) {
            fallback.setAccessible(true);
        }
        return fallback;
    }

    private static void hookActivity(XposedModule module, Class<?> activityCls) {
        Method onCreate = Reflect.findMethod(activityCls, "onCreate", android.os.Bundle.class);
        if (onCreate != null) {
            module.hook(onCreate).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    Object result = chain.proceed();
                    try {
                        PickerUi.onActivityCreated((Activity) chain.getThisObject());
                    } catch (Throwable ignored) {
                    }
                    return result;
                }
            });
        }

        Method onClick = Reflect.findMethod(activityCls, "onClick", View.class);
        if (onClick != null) {
            module.hook(onClick).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        Activity act = (Activity) chain.getThisObject();
                        View v = (View) chain.getArg(0);
                        if (PickerUi.isConfirmView(act, v)) {
                            if (!PickerUi.onConfirmClick(module, act)) {
                                return null;
                            }
                        } else if (PickerUi.isCancelView(act, v)) {
                            PickerUi.onCancelClick(act);
                        }
                    } catch (Throwable t) {
                        module.log(Log.WARN, TAG, "confirm/cancel hook failed", t);
                    }
                    return chain.proceed();
                }
            });
        }

        Method onActivityResult = Reflect.findMethod(
                activityCls, "onActivityResult", int.class, int.class, Intent.class);
        if (onActivityResult != null) {
            module.hook(onActivityResult).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        int requestCode = (Integer) chain.getArg(0);
                        int resultCode = (Integer) chain.getArg(1);
                        Intent data = (Intent) chain.getArg(2);
                        if (PickerUi.handleActivityResult(
                                module, (Activity) chain.getThisObject(), requestCode, resultCode, data)) {
                            return null;
                        }
                    } catch (Throwable t) {
                        module.log(Log.WARN, TAG, "onActivityResult hook failed", t);
                    }
                    return chain.proceed();
                }
            });
        }

        Method onBackPressed = Reflect.findMethod(activityCls, "onBackPressed");
        if (onBackPressed != null) {
            module.hook(onBackPressed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        PickerUi.onCancelClick((Activity) chain.getThisObject());
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        }

        Method onDestroy = Reflect.findMethod(activityCls, "onDestroy");
        if (onDestroy != null) {
            module.hook(onDestroy).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(new Hooker() {
                @Override
                public Object intercept(Chain chain) throws Throwable {
                    try {
                        PickerUi.onActivityDestroyed((Activity) chain.getThisObject());
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                }
            });
        }
    }
}