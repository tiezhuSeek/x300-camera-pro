package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 拍照 / 专业 / 人文 旗舰与经典隐藏滤镜注入（动态匹配高分辨率数组，已移除重复的 stylecolor_new_zeiss_nature 并按标题去重）。 */
public final class FilterFix {
    private static final String KEY = "pref_camera_filter_key";

    // 分隔线前的基础色调（已移除与「自然」重复的 stylecolor_new_zeiss_nature）
    private static final String[] ULTRA_BASIC = {
        "warm_light", "cold_shadow", "sunny"
    };
    // 分隔线后的电影 / 胶片 / 黑白（已移除会导致 X300 打开摄像头失败的 layer_black）
    private static final String[] ULTRA_FILMS = {
        "classicmovie", "modern", "muted", "vibrant",
        "american_movies", "france_movies", "japanese_movies", "silent",
        "classic_film", "retro_film", "high_contrast_black_white"
    };
    // 本机内置的隐藏城市 / 风景 / 经典滤镜
    private static final String[] CLASSIC_PACK = {
        "blackgold_city", "cyberpunk", "kamakura_story", "provence",
        "old_dream", "whispers_of_autumn", "withequanimity", "morocco",
        "shinjuku", "clearsky", "moonlight", "cedar", "asakusa",
        "smalltown", "blackcurrant", "bubble", "greenland", "feeling", "rosa"
    };

    private static final ThreadLocal<String> scopedMode = new ThreadLocal<>();
    private static boolean installed;

    private FilterFix() {}

    private static boolean valid(Context ctx, Class<?> arrays, String id) {
        try {
            int res = arrays.getField("cfg_filter_" + id).getInt(null);
            TypedArray a = ctx.getResources().obtainTypedArray(res);
            try {
                return a.length() >= 6 && a.getString(0) != null
                        && a.getString(2) != null && a.getString(2).contains("filterValue")
                        && a.getResourceId(3, 0) != 0;
            } finally {
                a.recycle();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean target(String mode) {
        return "photo".equals(mode) || "advanced".equals(mode) || "humanities".equals(mode);
    }

    /** 收集所有机型的高分辨率滤镜列表引用，避免写死某款机型（如 X300_ricoh）。 */
    private static Set<Object> highResLists(Class<?> db) {
        Set<Object> lists = new HashSet<>();
        for (Field f : db.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || !f.getName().startsWith("high_resolution_names_")) continue;
            try {
                Object v = f.get(null);
                if (v instanceof List) lists.add(v);
            } catch (Throwable ignored) {}
        }
        return lists;
    }

    @SuppressWarnings("unchecked")
    public static synchronized void install(ClassLoader cl, final boolean ultraPack, final boolean classicPack) {
        if (installed || (!ultraPack && !classicPack)) return;
        try {
            Class<?> module = Class.forName(Cam.PKG + "setting.CameraModuleIdInfo", false, cl);
            Class<?> lens = Class.forName(Cam.PKG + "setting.CameraIdInfo", false, cl);
            final Method moduleId = module.getMethod("getModuleId");
            final Method isFront = lens.getMethod("isFront");
            Class<?> pref = Class.forName(Cam.PKG + "setting.preference.UIListPreference", false, cl);
            final Method key = pref.getMethod("getKey");
            final Field context = Cam.findField(pref, "mContext");
            final Class<?> arrays = Class.forName(Cam.PKG + "additionnew.R$array", false, cl);
            final Class<?> db = Class.forName(Cam.PKG + "featureconfig.configuration.database.FilterDataBase", false, cl);
            final Set<Object> hiRes = highResLists(db);
            Method reset = Class.forName(Cam.PKG + "setting.SettingSupportManager", false, cl)
                    .getDeclaredMethod("resetFilters", Map.class, module, lens);
            Method init = pref.getDeclaredMethod("initPreferenceData", List.class);

            XposedBridge.hookMethod(reset, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    scopedMode.remove();
                    try {
                        String mode = (String) moduleId.invoke(p.args[1]);
                        if (target(mode) && Boolean.FALSE.equals(isFront.invoke(p.args[2]))) {
                            scopedMode.set(mode);
                        }
                    } catch (Throwable ignored) {}
                }
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    scopedMode.remove();
                }
            });

            XposedBridge.hookMethod(init, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    String mode = scopedMode.get();
                    if (mode == null || !(p.args[0] instanceof List)) return;
                    try {
                        if (!KEY.equals(key.invoke(p.thisObject))) return;
                        List<String> original = (List<String>) p.args[0];
                        for (Object skip : hiRes) {
                            if (skip == original) return;
                        }
                        if (original.isEmpty()
                                || (!original.contains("stylecolor_film")
                                && !original.contains("stylecolor_vivid")
                                && !original.contains("ricoh_gr"))) return;
                        Context ctx = (Context) context.get(p.thisObject);
                        List<String> out = new ArrayList<>(original);
                        out.remove("stylecolor_new_zeiss_nature");

                        int split = out.indexOf("divider");
                        if (split < 0) split = out.size();
                        if (ultraPack) {
                            for (String id : ULTRA_BASIC) {
                                if (!out.contains(id) && valid(ctx, arrays, id)) out.add(split++, id);
                            }
                        }
                        List<String> styles = new ArrayList<>();
                        if ("humanities".equals(mode)) {
                            if (ultraPack) styles.add("humanity_gelatin_silver");
                        } else {
                            if (ultraPack) {
                                for (String id : ULTRA_FILMS) styles.add(id);
                            }
                            if (classicPack) {
                                for (String id : CLASSIC_PACK) styles.add(id);
                            }
                        }
                        int cursor = split;
                        for (String id : styles) {
                            if (out.contains(id) || !valid(ctx, arrays, id)) continue;
                            if (cursor == split) {
                                if (out.size() == split) {
                                    if (!valid(ctx, arrays, "divider")) break;
                                    out.add("divider");
                                }
                                cursor++;
                            }
                            out.add(cursor++, id);
                        }

                        List<String> deduped = Cam.dedupByTitle(ctx, arrays, "cfg_filter_", out);
                        if (!deduped.equals(original)) {
                            p.args[0] = deduped;
                            Trace.i("filter " + mode + " " + original.size() + " -> " + deduped.size());
                        }
                    } catch (Throwable t) {
                        Log.w(Cam.TAG, "filter unchanged: " + t);
                    }
                }
            });

            installed = true;
            HealthReport.put("filter", (ultraPack ? "U" : "") + (classicPack ? "C" : ""));
            Trace.i("filter ready ultra=" + ultraPack + " classic=" + classicPack);
        } catch (Throwable t) {
            HealthReport.put("filter", "err");
            Log.w(Cam.TAG, "filter install failed: " + t);
        }
    }
}
