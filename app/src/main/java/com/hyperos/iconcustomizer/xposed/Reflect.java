package com.hyperos.iconcustomizer.xposed;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Small reflection helper (the modern libxposed API intentionally ships no XposedHelpers). */
final class Reflect {
    private Reflect() {
    }

    static Class<?> loadClass(ClassLoader cl, String name) {
        try {
            return Class.forName(name, false, cl);
        } catch (Throwable t) {
            return null;
        }
    }

    static Method findMethod(Class<?> clazz, String name, Class<?>... params) {
        if (clazz == null) {
            return null;
        }
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        // Fallback: match by name + assignable parameter types (covers interface-declared methods).
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != params.length) {
                    continue;
                }
                Class<?>[] actual = m.getParameterTypes();
                boolean ok = true;
                for (int i = 0; i < params.length; i++) {
                    if (params[i] != null && !actual[i].isAssignableFrom(params[i])) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    static Method findSingleParamMethod(Class<?> clazz, String preferredName, String paramSimpleSuffix) {
        if (clazz == null) {
            return null;
        }
        if (preferredName != null) {
            for (Method m : clazz.getDeclaredMethods()) {
                if (m.getName().equals(preferredName) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].getSimpleName().endsWith(paramSimpleSuffix)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getParameterCount() == 1 && m.getReturnType() == void.class
                    && m.getParameterTypes()[0].getSimpleName().endsWith(paramSimpleSuffix)) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    static Field findField(Class<?> clazz, String name) {
        if (clazz == null) {
            return null;
        }
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    static Object getField(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        try {
            Field f = findField(obj.getClass(), name);
            return f == null ? null : f.get(obj);
        } catch (Throwable t) {
            return null;
        }
    }

    static int getIntField(Object obj, String name, int def) {
        Object v = getField(obj, name);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    static void setIntField(Object obj, String name, int value) {
        if (obj == null) {
            return;
        }
        try {
            Field f = findField(obj.getClass(), name);
            if (f != null && f.getType() == int.class && !java.lang.reflect.Modifier.isFinal(f.getModifiers())) {
                f.setInt(obj, value);
            }
        } catch (Throwable ignored) {
        }
    }

    static Object invokeNoArg(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        try {
            Method m = findMethod(obj.getClass(), name);
            return m == null ? null : m.invoke(obj);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object invokeStatic(Class<?> clazz, String name) {
        if (clazz == null) {
            return null;
        }
        try {
            Method m = findMethod(clazz, name);
            return m == null ? null : m.invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object invoke(Object obj, String name, Class<?>[] params, Object... args) {
        if (obj == null) {
            return null;
        }
        try {
            Method m = findMethod(obj.getClass(), name, params == null ? new Class<?>[0] : params);
            return m == null ? null : m.invoke(obj, args);
        } catch (Throwable t) {
            return null;
        }
    }
}