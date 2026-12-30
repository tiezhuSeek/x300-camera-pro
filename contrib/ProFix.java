package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 专业拍照/录像 V4 + VideoLogLUT.cube 共享内存兜底 + 人文街拍 3.5 Pro（动态匹配当前机型 FeatureConfig）。 */
public final class ProFix {
    private static final String BUSINESS = Cam.PKG + "setting.SettingBusinessContext";
    private static final String VIDEO = "video_advanced";
    private static final String VALUE = "item_value", ICON = "item_icon", TITLE = "item_title";
    private static final String CUBE_PATH = "/odm/etc/camera/VideoLogLUT.cube";
    private static final String LEGACY_SWITCH = "pref_video_log_lut_switch";
    private static final String V4_SWITCH = "pref_log_lut_switch_state";
    private static volatile byte[] sCube33Bytes;
    private static volatile boolean sCubeLoadTried;
    private static boolean installed;

    private ProFix() {}

    private static boolean hook(ClassLoader cl, String type, String name,
                                XC_MethodHook callback, Class<?>... args) {
        try {
            Method m = Cam.findMethod(Class.forName(type, false, cl), name, args);
            XposedBridge.hookMethod(m, callback);
            return true;
        } catch (Throwable t) {
            Trace.w("pro: " + type + "." + name + " skipped: " + t.getMessage());
            return false;
        }
    }

    private static int index(List<?> rows) {
        for (int i = 0; i < rows.size(); i++) {
            Object row = rows.get(i);
            if (row instanceof Map && VIDEO.equals(((Map<?, ?>) row).get(VALUE))) return i;
        }
        return -1;
    }

    private static void fixMoreModeRow(ClassLoader cl) {
        hook(cl, BUSINESS, "filterBottomOrMoreModule", new XC_MethodHook() {
            @Override
            @SuppressWarnings("unchecked")
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                try {
                    Context c = (Context) XposedHelpers.getObjectField(p.thisObject, "mContext");
                    Object bottomPref = XposedHelpers.getObjectField(p.thisObject, "mBottomModules");
                    Object morePref = XposedHelpers.getObjectField(p.thisObject, "mMoreModules");
                    List<?> bottom = bottomPref == null ? null : (List<?>) XposedHelpers.getObjectField(bottomPref, "mDataItems");
                    List<Map<String, Object>> more = morePref == null ? null : (List<Map<String, Object>>) XposedHelpers.getObjectField(morePref, "mDataItems");
                    List<Map<String, Object>> moreOrig = morePref == null ? null : (List<Map<String, Object>>) XposedHelpers.getObjectField(morePref, "mOriginalDataItems");
                    if (more == null || c == null) return;
                    int at = index(more);
                    if (at < 0 || (bottom != null && index(bottom) >= 0)) return;
                    Map<String, Object> row = more.get(at);
                    int icon = c.getResources().getIdentifier("mode_new_video_advanced", "drawable", c.getPackageName());
                    int title = c.getResources().getIdentifier("mode_pro_advancedvideo", "string", c.getPackageName());
                    if (icon == 0 || title == 0) return;
                    String label = c.getString(title);
                    if (Integer.valueOf(icon).equals(row.get(ICON)) && label.equals(row.get(TITLE))) return;
                    HashMap<String, Object> fixed = new HashMap<>(row);
                    fixed.put(ICON, icon);
                    fixed.put(TITLE, label);
                    fixed.put("item_title_resid", title);
                    more.set(at, fixed);
                    if (moreOrig != null) {
                        int atOrig = index(moreOrig);
                        if (atOrig >= 0) moreOrig.set(atOrig, fixed);
                    }
                } catch (Throwable t) {
                    Trace.w("pro: mode metadata skipped: " + t.getMessage());
                }
            }
        });
    }

    private static List<String> replaceSwitchKey(List<String> src, boolean[] changed) {
        if (src == null || !src.contains(LEGACY_SWITCH)) return src;
        ArrayList<String> out = new ArrayList<>(src.size());
        for (String item : src) {
            if (LEGACY_SWITCH.equals(item)) {
                if (!out.contains(V4_SWITCH)) out.add(V4_SWITCH);
                changed[0] = true;
            } else {
                out.add(item);
            }
        }
        return out;
    }

    private static void patchOrdersConfig(ClassLoader cl, String methodName, String configClassName) {
        Object cfgObj = Cam.featureConfig(cl);
        if (cfgObj == null) return;
        try {
            Class<?> cfgCls = Class.forName(configClassName, false, cl);
            final Constructor<?> ctor = cfgCls.getConstructor(List.class, List.class, List.class, List.class);
            final Method getFront = cfgCls.getMethod("getFrontConfig");
            final Method getBack = cfgCls.getMethod("getBackConfig");
            final Method getPro = cfgCls.getMethod("getProConfig");
            final Method getCommon = cfgCls.getMethod("getCommonConfig");
            Method m = Cam.findMethod(cfgObj.getClass(), methodName, String.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.thisObject != cfgObj || p.getResult() == null) return;
                    String mod = (String) p.args[0];
                    if (!"video".equals(mod) && !VIDEO.equals(mod)) return;
                    try {
                        Object cfg = p.getResult();
                        boolean[] ch = new boolean[1];
                        List<String> f = replaceSwitchKey((List<String>) getFront.invoke(cfg), ch);
                        List<String> b = replaceSwitchKey((List<String>) getBack.invoke(cfg), ch);
                        List<String> pr = replaceSwitchKey((List<String>) getPro.invoke(cfg), ch);
                        List<String> cm = replaceSwitchKey((List<String>) getCommon.invoke(cfg), ch);
                        if (ch[0]) p.setResult(ctor.newInstance(f, b, pr, cm));
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable t) {
            Trace.w("pro: " + methodName + " skipped: " + t.getMessage());
        }
    }

    private static synchronized byte[] loadCube33Bytes() {
        if (sCubeLoadTried) return sCube33Bytes;
        sCubeLoadTried = true;
        File file = new File(CUBE_PATH);
        if (!file.exists() || !file.canRead()) {
            Log.w(Cam.TAG, "pro lut: missing " + CUBE_PATH);
            return null;
        }
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            int size = 0;
            float[] src = null;
            int idx = 0;
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("TITLE")
                        || line.startsWith("DOMAIN_MIN") || line.startsWith("DOMAIN_MAX")) {
                    continue;
                }
                if (line.startsWith("LUT_3D_SIZE")) {
                    String[] parts = line.split("\\s+");
                    if (parts.length >= 2) {
                        size = Integer.parseInt(parts[1]);
                        src = new float[size * size * size * 3];
                    }
                    continue;
                }
                if (src == null) continue;
                String[] parts = line.split("\\s+");
                if (parts.length >= 3 && idx + 2 < src.length) {
                    src[idx++] = Float.parseFloat(parts[0]);
                    src[idx++] = Float.parseFloat(parts[1]);
                    src[idx++] = Float.parseFloat(parts[2]);
                }
            }
            if (size < 2 || src == null || idx != src.length) return null;
            int dstSize = 33;
            float[] dst = new float[dstSize * dstSize * dstSize * 3];
            int di = 0;
            float scale = (size - 1) / (float) (dstSize - 1);
            for (int b = 0; b < dstSize; b++) {
                float fb = b * scale;
                int b0 = Math.min(size - 1, (int) fb), b1 = Math.min(size - 1, b0 + 1);
                float tb = fb - b0;
                for (int g = 0; g < dstSize; g++) {
                    float fg = g * scale;
                    int g0 = Math.min(size - 1, (int) fg), g1 = Math.min(size - 1, g0 + 1);
                    float tg = fg - g0;
                    for (int r = 0; r < dstSize; r++) {
                        float fr = r * scale;
                        int r0 = Math.min(size - 1, (int) fr), r1 = Math.min(size - 1, r0 + 1);
                        float tr = fr - r0;
                        for (int c = 0; c < 3; c++) {
                            float c000 = src[((b0 * size + g0) * size + r0) * 3 + c];
                            float c001 = src[((b0 * size + g0) * size + r1) * 3 + c];
                            float c010 = src[((b0 * size + g1) * size + r0) * 3 + c];
                            float c011 = src[((b0 * size + g1) * size + r1) * 3 + c];
                            float c100 = src[((b1 * size + g0) * size + r0) * 3 + c];
                            float c101 = src[((b1 * size + g0) * size + r1) * 3 + c];
                            float c110 = src[((b1 * size + g1) * size + r0) * 3 + c];
                            float c111 = src[((b1 * size + g1) * size + r1) * 3 + c];
                            float c00 = c000 + (c001 - c000) * tr;
                            float c01 = c010 + (c011 - c010) * tr;
                            float c10 = c100 + (c101 - c100) * tr;
                            float c11 = c110 + (c111 - c110) * tr;
                            float c0 = c00 + (c01 - c00) * tg;
                            float c1 = c10 + (c11 - c10) * tg;
                            dst[di++] = c0 + (c1 - c0) * tb;
                        }
                    }
                }
            }
            ByteBuffer bb = ByteBuffer.allocate(dst.length * 4);
            bb.order(ByteOrder.nativeOrder());
            bb.asFloatBuffer().put(dst);
            sCube33Bytes = bb.array();
            Trace.i("pro lut: cached " + CUBE_PATH + " " + size + "^3 -> 33^3");
            return sCube33Bytes;
        } catch (Throwable t) {
            Trace.w("pro lut: load failed: " + t.getMessage());
            return null;
        }
    }

    private static String entityId(Object entity) {
        if (entity == null) return null;
        try {
            Field f = entity.getClass().getField("id");
            Object v = f.get(entity);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void installLogLutFallback(ClassLoader cl) {
        try {
            Class<?> mgrCls = Class.forName(Cam.PKG + "additionnew.baseLogLut.LogLutParamsManager", false, cl);
            Class<?> entityCls = Class.forName(Cam.PKG + "entity.VideoLogLutDataEntity", false, cl);
            final Method createShm = Class.forName(Cam.PKG + "utils.module.video.LutFileUtil", false, cl)
                    .getDeclaredMethod("createSharedMemory", byte[].class, int.class);
            createShm.setAccessible(true);

            XC_MethodHook fallbackHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.getResult() != null) return;
                    String id = entityId(p.args[0]);
                    if (!"rec_709".equals(id) && !"hdr".equals(id)) return;
                    byte[] bytes = loadCube33Bytes();
                    if (bytes == null) return;
                    try {
                        Object lutData = createShm.invoke(null, bytes, bytes.length);
                        if (lutData != null) p.setResult(lutData);
                    } catch (Throwable ignored) {}
                }
            };
            hook(cl, mgrCls.getName(), "getVideoStyleLutFdParams", fallbackHook, entityCls);
            hook(cl, mgrCls.getName(), "getMultiLutFdParams", fallbackHook, entityCls, boolean.class, boolean.class);
        } catch (Throwable t) {
            Trace.w("pro lut fallback skipped: " + t.getMessage());
        }
    }

    public static synchronized void install(ClassLoader cl, boolean proVideo, boolean humanitiesPro) {
        if (installed || (!proVideo && !humanitiesPro)) return;
        installed = true;
        StringBuilder status = new StringBuilder();
        if (proVideo) {
            if (Cam.hookFeatureReturn(cl, "getAdvancedModuleVersion", 4, 0)) {
                Cam.hookMeatReturn(cl, "getAdvancedModuleVersion", 4);
                fixMoreModeRow(cl);
            }
            Cam.hookFeatureReturn(cl, "isSupportNewAdvancedAWBUI", Boolean.TRUE, 0);
            Cam.hookFeatureReturn(cl, "isSupportVideoLogLutOnHDR", Boolean.TRUE, 0);
            patchOrdersConfig(cl, "getSideButtonOrdersConfig", Cam.PKG + "featureconfig.configuration.toolbox.SideButtonOrdersConfig");
            patchOrdersConfig(cl, "getToolsButtonOrdersConfig", Cam.PKG + "featureconfig.configuration.toolbox.ToolsButtonOrdersConfig");
            installLogLutFallback(cl);
            status.append("V4");
        }
        if (humanitiesPro) {
            try {
                Class.forName(Cam.PKG + "humanities.ui.moduleui.addition.PhotometerAdditionUI", false, cl);
                Cam.hookFeatureReturn(cl, "isSupportHumanities3P5ProTools", Boolean.TRUE, 0);
                status.append("H");
            } catch (Throwable t) {
                Trace.w("pro: humanities UI skipped: " + t.getMessage());
            }
        }
        if (status.length() > 0) HealthReport.put("pro", status.toString());
    }
}
