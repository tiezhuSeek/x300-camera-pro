package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.content.res.TypedArray;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 共享反射与动态机型配置工具。
 * 通过读取 {@code FeatureConfig.instance} 动态定位当前 vivo/iQOO 机型的配置类，不写死任何机型代号。
 */
final class Cam {
    static final String PKG = "com.android.camera.";
    static final String TAG = "X300Fix";

    private static volatile Object cachedConfig;
    private static volatile Object cachedMeat;
    private static volatile boolean meatLoaded;

    private Cam() {}

    static Context appContext(ClassLoader cl) {
        try {
            Class<?> holder = Class.forName(PKG + "globalclass.AndroidContext", false, cl);
            return (Context) holder.getMethod("get").invoke(holder.getMethod("instance").invoke(null));
        } catch (Throwable t) {
            return null;
        }
    }

    static Object featureConfig(ClassLoader cl) {
        Object c = cachedConfig;
        if (c != null) return c;
        try {
            Class<?> holder = Class.forName(PKG + "featureconfig.FeatureConfig", false, cl);
            Field f = holder.getDeclaredField("instance");
            f.setAccessible(true);
            c = f.get(null);
            cachedConfig = c;
            return c;
        } catch (Throwable t) {
            return null;
        }
    }

    static Class<?> featureConfigClass(ClassLoader cl) {
        Object c = featureConfig(cl);
        return c == null ? null : c.getClass();
    }

    static Object meatConfig(ClassLoader cl) {
        if (meatLoaded) return cachedMeat;
        meatLoaded = true;
        try {
            Object cfg = featureConfig(cl);
            if (cfg == null) return null;
            Class<?> meat = Class.forName(PKG + "featureconfig.configuration.loader.FeatureConfig_MEAT", false, cl);
            if (!meat.isInstance(cfg)) return null;
            Field f = findField(meat, "mIMeatFeatureConfig");
            cachedMeat = f.get(cfg);
            return cachedMeat;
        } catch (Throwable t) {
            return null;
        }
    }

    static Method findMethod(Class<?> cls, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                Method m = cur.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(cls.getName() + "." + name);
    }

    static Field findField(Class<?> cls, String name) throws NoSuchFieldException {
        for (Class<?> cur = cls; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(cls.getName() + "." + name);
    }

    /** 拦截当前机型 FeatureConfig 实例的指定无参方法并返回固定值；支持按 StockRoute 临时回退原值。 */
    static boolean hookFeatureReturn(ClassLoader cl, final String methodName, final Object value, final int stockRouteFlag) {
        final Object cfg = featureConfig(cl);
        if (cfg == null) return false;
        return hookTargetReturn(cfg, methodName, value, stockRouteFlag, "feature");
    }

    /** 拦截 FeatureConfig_MEAT 内部委托对象（如 $$MEAT）的指定无参方法。 */
    static boolean hookMeatReturn(ClassLoader cl, final String methodName, final Object value) {
        final Object meat = meatConfig(cl);
        if (meat == null || meat == featureConfig(cl)) return false;
        return hookTargetReturn(meat, methodName, value, 0, "meat");
    }

    private static boolean hookTargetReturn(final Object target, final String methodName, final Object value,
                                            final int stockRouteFlag, final String label) {
        try {
            Class<?> cls = target.getClass();
            Method m = findMethod(cls, methodName);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                private final AtomicBoolean first = new AtomicBoolean();
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.thisObject != target) return;
                    if (stockRouteFlag != 0 && StockRoute.hides(stockRouteFlag)) return;
                    Object old = p.getResult();
                    p.setResult(value);
                    if (first.compareAndSet(false, true)) {
                        Trace.i(label + ": " + cls.getSimpleName() + "." + methodName + " " + old + " -> " + value);
                    }
                }
            });
            return true;
        } catch (Throwable t) {
            Trace.w(label + " hook " + methodName + " skipped: " + t.getMessage());
            return false;
        }
    }

    /** 读取指定资源数组第 0 项（界面展示的中文/本地化标题）。 */
    static String arrayTitle(Context ctx, Class<?> arrays, String prefix, String id) {
        if (ctx == null || arrays == null || id == null) return null;
        try {
            int res = arrays.getField(prefix + id).getInt(null);
            TypedArray a = ctx.getResources().obtainTypedArray(res);
            try {
                if (a.length() > 0) {
                    String s = a.getString(0);
                    return s == null ? null : s.trim();
                }
            } finally {
                a.recycle();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** 按界面展示标题去重，保留 divider / add 与首次出现的项，防止出现两个「自然」或两个「巴黎余晖」。 */
    static List<String> dedupByTitle(Context ctx, Class<?> arrays, String prefix, List<String> ids) {
        if (ctx == null || arrays == null || ids == null) return ids;
        Set<String> seen = new HashSet<>();
        List<String> out = new ArrayList<>(ids.size());
        for (String id : ids) {
            if ("divider".equals(id) || "add".equals(id)) {
                out.add(id);
                continue;
            }
            String title = arrayTitle(ctx, arrays, prefix, id);
            if (title != null && !title.isEmpty() && !seen.add(title)) {
                continue;
            }
            out.add(id);
        }
        return out;
    }
}
