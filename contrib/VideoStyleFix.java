package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一录像模式（"video"）LUT 列表与颜色表映射：
 * - 所有 29 款非鲜明录像滤镜（含原厂 8 款 + 去重后的 Ultra/胶片/复古 LUT）统一交由 App GL 管线上色，解除 1080p30 限制。
 * - 修复「自然」等在 movielut/ 下高光压灰或红通道反转的问题，改用 newfilter/ 满量程单调 PNG。
 * - 移除重复的 stylecolor_new_zeiss_nature，并按显示标题运行时去重。
 * - 不再向电影人像（movie_effect）注入无效 LUT。
 */
public final class VideoStyleFix {
    private static final String KEY = "pref_camera_movie_lut_key";
    private static final ThreadLocal<Boolean> IN_VIDEO_REAR = new ThreadLocal<>();

    /** 全部 29 款非鲜明录像滤镜 -> assets/ 下 1024x32 PNG 路径。 */
    private static final Map<String, String> ALL_LUTS = new LinkedHashMap<>();
    /** 原厂 v4 录像自带但会被 MultiStyle base 列表丢弃的 5 款，统一补回并走 4K App GL。 */
    private static final String[] STOCK_RETAIN = {"clear_blue", "grapefruit", "night_wind", "marca", "yogurt"};
    /** 开启 VIDEO_LUT 开关时额外注入的 19 款扩展风格（已剔除重复的 stylecolor_new_zeiss_nature）。 */
    private static final String[] EXTRA_IDS = {
        "5207", "5219", "stylecolor_film", "stylecolor_black_and_white",
        "classicmovie", "fushi_cc", "modern_film", "sunny_day",
        "cold_silver_salt", "daylight_film", "natural_portrait", "warm_time",
        "summer_sea_breeze", "retro_color", "harbor_wind_night", "blackgold_city",
        "cyberpunk", "provence", "withequanimity"
    };
    /** Film Style 已用独立 ID 展示的同源色表，避免重复出现两份。 */
    private static final String[][] FILM_TWINS = {
        {"film_style_classic", "classicmovie"},
        {"film_style_modern", "modern_film"},
        {"film_style_sunny_day", "sunny_day"},
        {"film_style_afterglow", "5207"}
    };

    static {
        // 8 款原厂录像滤镜（统一走 4K App GL；negative/positive/clear_blue 优先选用 8-bit 满量程版本）
        ALL_LUTS.put("cold_white", "movielut/new_filter_cold_white.png");
        ALL_LUTS.put("negative", "newfilter/new_filter_humanities_fuji_nc_v2.png");
        ALL_LUTS.put("positive", "newfilter/new_filter_positive.png");
        ALL_LUTS.put("clear_blue", "newfilter/new_filter_clear_blue.png");
        ALL_LUTS.put("grapefruit", "movielut/new_filter_grapefruit.png");
        ALL_LUTS.put("night_wind", "movielut/new_filter_nightwind.png");
        ALL_LUTS.put("marca", "movielut/new_filter_marca.png");
        ALL_LUTS.put("yogurt", "movielut/new_filter_yogurt.png");

        // 4 款在 movielut/ 下高光压灰/偏色的条目，改用 newfilter/ 满量程原图
        ALL_LUTS.put("stylecolor_zeiss_nature", "newfilter/new_filter_new_zeiss_nature.png");
        ALL_LUTS.put("ricoh_gr", "newfilter/new_filter_humanities_ricoh_gr.png");
        ALL_LUTS.put("provence", "newfilter/new_filter_provence.png");
        ALL_LUTS.put("withequanimity", "newfilter/new_filter_withequanimity.png");

        // 其余 17 款 Ultra / 胶片 / 旅拍录像 LUT
        ALL_LUTS.put("5207", "movielut/new_movie_lut_5207.png");
        ALL_LUTS.put("5219", "movielut/new_movie_lut_5219.png");
        ALL_LUTS.put("stylecolor_film", "movielut/new_filter_stylecolor_film.png");
        ALL_LUTS.put("stylecolor_black_and_white", "movielut/new_filter_black_and_white.png");
        ALL_LUTS.put("classicmovie", "movielut/new_filter_classicmovie.png");
        ALL_LUTS.put("fushi_cc", "movielut/new_filter_fushi_cc.png");
        ALL_LUTS.put("modern_film", "movielut/new_movie_lut_modern_film.png");
        ALL_LUTS.put("sunny_day", "movielut/new_movie_lut_sunny_day.png");
        ALL_LUTS.put("cold_silver_salt", "movielut/new_movie_lut_cold_silver_salt.png");
        ALL_LUTS.put("daylight_film", "movielut/new_movie_lut_daylight_film.png");
        ALL_LUTS.put("natural_portrait", "movielut/new_filter_natural_portrait.png");
        ALL_LUTS.put("warm_time", "movielut/new_filter_warm_time.png");
        ALL_LUTS.put("summer_sea_breeze", "movielut/new_filter_summer_sea.png");
        ALL_LUTS.put("retro_color", "movielut/new_filter_black_mist.png");
        ALL_LUTS.put("harbor_wind_night", "movielut/new_filter_hk_night.png");
        ALL_LUTS.put("blackgold_city", "movielut/new_filter_blackgold_city.png");
        ALL_LUTS.put("cyberpunk", "movielut/new_filter_cyberpunk.png");
    }

    private static volatile List<String> checkedExtras;
    private static volatile List<String> checkedRetained;
    private static boolean installed;

    private VideoStyleFix() {}

    /** 8-bit 优先表在旧机型缺失时的回退路径（如 negative 回退至 movielut/new_filter_negative.png）。 */
    private static String fallbackPng(String id) {
        if ("negative".equals(id)) return "movielut/new_filter_negative.png";
        if ("stylecolor_zeiss_nature".equals(id)) return "newfilter/new_filter_zeiss_nature.png";
        return null;
    }

    /** 返回该录像滤镜对应的 1024x32 PNG 资源路径；鲜明或未知 ID 返回 null。 */
    static String stylePng(String id) {
        return id == null ? null : ALL_LUTS.get(id);
    }

    /** 带 Context 校验的解析：若首选 8-bit 满量程表在当前机型不存在则自动回退到兼容表。 */
    static String resolvePng(Context c, String id) {
        String primary = stylePng(id);
        if (primary == null) return null;
        if (c == null || pngExists(c, primary)) return primary;
        String fb = fallbackPng(id);
        return fb != null && pngExists(c, fb) ? fb : primary;
    }

    private static boolean hasFilmTwin(List<String> list, String id) {
        for (String[] twin : FILM_TWINS) {
            if (twin[1].equals(id) && list.contains(twin[0])) return true;
        }
        return false;
    }

    private static boolean pngExists(Context c, String assetPath) {
        if (assetPath == null) return false;
        try (InputStream s = c.getAssets().open(assetPath)) {
            return s.read() == 137 && s.read() == 80 && s.read() == 78 && s.read() == 71;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean validEntry(Context c, Class<?> arrays, String id) {
        try {
            int res = arrays.getField("cfg_movielut_" + id).getInt(null);
            TypedArray a = c.getResources().obtainTypedArray(res);
            try {
                if (a.length() < 7 || a.getString(0) == null || a.getResourceId(5, 0) == 0) return false;
            } finally {
                a.recycle();
            }
            return resolvePng(c, id) != null && pngExists(c, resolvePng(c, id));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static synchronized List<String> validate(Context c, Class<?> arrays, String[] ids, boolean extras) {
        List<String> cached = extras ? checkedExtras : checkedRetained;
        if (cached != null) return cached;
        List<String> good = new ArrayList<>();
        for (String id : ids) {
            if (validEntry(c, arrays, id)) good.add(id);
        }
        if (extras) {
            checkedExtras = Collections.unmodifiableList(good);
            Trace.i("movie LUT validated extras=" + good.size() + "/" + ids.length);
        } else {
            checkedRetained = Collections.unmodifiableList(good);
        }
        return good;
    }

    public static synchronized void install(ClassLoader cl, final boolean injectExtras) {
        if (installed) return;
        try {
            Class<?> module = Class.forName(Cam.PKG + "setting.CameraModuleIdInfo", false, cl);
            Class<?> lens = Class.forName(Cam.PKG + "setting.CameraIdInfo", false, cl);
            final Method getId = module.getMethod("getModuleId");
            final Method front = lens.getMethod("isFront");
            final Class<?> arrays = Class.forName(Cam.PKG + "additionnew.R$array", false, cl);
            Class<?> pref = Class.forName(Cam.PKG + "setting.preference.UIListPreference", false, cl);
            final Field context = Cam.findField(pref, "mContext");
            final Method key = pref.getMethod("getKey");
            Method reset = Class.forName(Cam.PKG + "setting.SettingSupportManager", false, cl)
                    .getDeclaredMethod("resetMovieLut", module, lens);
            Method init = pref.getDeclaredMethod("initPreferenceData", List.class);

            XposedBridge.hookMethod(reset, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    IN_VIDEO_REAR.remove();
                    try {
                        if ("video".equals(getId.invoke(p.args[0]))
                                && Boolean.FALSE.equals(front.invoke(p.args[1]))) {
                            IN_VIDEO_REAR.set(Boolean.TRUE);
                        }
                    } catch (Throwable ignored) {}
                }
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    IN_VIDEO_REAR.remove();
                }
            });

            XposedBridge.hookMethod(init, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!Boolean.TRUE.equals(IN_VIDEO_REAR.get()) || !(p.args[0] instanceof List)) return;
                    try {
                        if (!KEY.equals(key.invoke(p.thisObject))) return;
                        List<String> base = (List<String>) p.args[0];
                        Context ctx = (Context) context.get(p.thisObject);
                        List<String> changed = new ArrayList<>(base);

                        // 永远剔除压暗高光且与「自然」重名的 stylecolor_new_zeiss_nature
                        changed.remove("stylecolor_new_zeiss_nature");

                        // 确保被 MultiStyle base 列表丢弃的 5 款原厂滤镜仍在列表里
                        int afterPositive = changed.indexOf("positive");
                        if (afterPositive < 0) afterPositive = changed.indexOf("add");
                        if (afterPositive < 0) afterPositive = changed.size();
                        else afterPositive++;
                        for (String id : validate(ctx, arrays, STOCK_RETAIN, false)) {
                            if (!changed.contains(id)) changed.add(afterPositive++, id);
                        }

                        if (injectExtras) {
                            int pos = changed.indexOf("add");
                            if (pos < 0) pos = changed.size();
                            for (String id : validate(ctx, arrays, EXTRA_IDS, true)) {
                                if (!changed.contains(id) && !hasFilmTwin(changed, id)) {
                                    changed.add(pos++, id);
                                }
                            }
                        }

                        List<String> deduped = Cam.dedupByTitle(ctx, arrays, "cfg_movielut_", changed);
                        if (!deduped.equals(base)) {
                            p.args[0] = deduped;
                            Trace.i("movie LUT video " + base.size() + " -> " + deduped.size()
                                    + " extras=" + injectExtras);
                        }
                    } catch (Throwable t) {
                        Log.w(Cam.TAG, "movie LUT unchanged: " + t);
                    }
                }
            });

            installed = true;
            HealthReport.put("videoLut", injectExtras ? "29" : "stock");
            Trace.i("movie LUT ready (video-only, dedup, extras=" + injectExtras + ")");
        } catch (Throwable t) {
            HealthReport.put("videoLut", "err");
            Log.w(Cam.TAG, "movie LUT hooks unavailable: " + t);
        }
    }
}
