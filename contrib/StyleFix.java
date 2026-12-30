package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.json.JSONObject;

/** S60 拍立得四色与人像风格（动态挂当前机型 FeatureConfig，已移除重复「自然」与风光冗余项）。 */
public final class StyleFix {
    private static final String[] PORTRAIT_REAR = {
        // S60 拍立得 4 款胶片滤镜（生动/冷胶/拾遗/暖阳）
        "new_texture_for_polaroid_fs_v4",
        "new_texture_for_polaroid_fs_v40",
        "new_texture_for_polaroid_fr",
        "new_texture_for_polaroid_bll",
        // S60 专属人像风格
        "live_clear_sky",
        "live_fever_movie",
        "ricoh_gr_blue",
        "hanabi_filter",
        "ricoh_gr_green",
        "french_impression",
        "ccd_vintage_rear",
        "back_low_light_portrait"
    };

    private static final String[] PORTRAIT_FRONT = {
        "new_texture_for_polaroid_fs_v4_front",
        "new_texture_for_polaroid_fs_v40_front",
        "new_texture_for_polaroid_fr_front",
        "new_texture_for_polaroid_bll_front",
        "live_clear_sky_front",
        "live_fever_movie_front",
        "ricoh_gr_blue",
        "hanabi_filter",
        "ricoh_gr_green",
        "ccd_vintage_front",
        "front_low_light_portrait"
    };

    private static final Map<String, Boolean> validCache = new ConcurrentHashMap<>();
    private static final Set<String> loggedModes = Collections.synchronizedSet(new HashSet<>());
    private static boolean installed;

    private StyleFix() {}

    private static boolean checkArray(Context ctx, Class<?> arrays, String id, boolean checkChildren) {
        String cacheKey = id + ":" + checkChildren;
        Boolean cached = validCache.get(cacheKey);
        if (cached != null) return cached;
        boolean ok = false;
        try {
            int res = arrays.getField("cfg_style_" + id).getInt(null);
            TypedArray a = ctx.getResources().obtainTypedArray(res);
            try {
                if (a.length() >= 8 && a.getString(0) != null && a.getString(2) != null) {
                    ok = true;
                    if (checkChildren) {
                        String jsonStr = a.getString(2).trim();
                        if (jsonStr.startsWith("{")) {
                            String children = new JSONObject(jsonStr).optString("childStyle", "");
                            if (!children.isEmpty()) {
                                for (String ch : children.split(",")) {
                                    String cid = ch.trim();
                                    if (!cid.isEmpty() && !checkArray(ctx, arrays, cid, false)) {
                                        ok = false;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                a.recycle();
            }
        } catch (Throwable ignored) {
            ok = false;
        }
        validCache.put(cacheKey, ok);
        return ok;
    }

    public static synchronized void install(final ClassLoader cl, boolean enabled) {
        if (installed || !enabled) return;
        final Object cfg = Cam.featureConfig(cl);
        if (cfg == null) return;
        try {
            final Class<?> arrays = Class.forName(Cam.PKG + "additionnew.R$array", false, cl);
            Method m = Cam.findMethod(cfg.getClass(), "getStyleVersion",
                    String.class, boolean.class, String.class, Object[].class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.thisObject != cfg || !(p.getResult() instanceof ArrayList)) return;
                    String mode = (String) p.args[0];
                    if (!"portrait".equals(mode)) return;
                    Object[] extra = (Object[]) p.args[3];
                    if (extra != null && extra.length > 0 && extra[0] instanceof Integer && ((Integer) extra[0]) == 5) {
                        return;
                    }
                    boolean isFront = Boolean.TRUE.equals(p.args[1]);
                    Context ctx = Cam.appContext(cl);
                    if (ctx == null) return;

                    List<String> orig = (List<String>) p.getResult();
                    ArrayList<String> out = new ArrayList<>(orig);
                    out.remove("stylecolor_new_zeiss_nature");
                    String[] candidates = isFront ? PORTRAIT_FRONT : PORTRAIT_REAR;
                    for (String id : candidates) {
                        if (!out.contains(id) && checkArray(ctx, arrays, id, true)) {
                            out.add(id);
                        }
                    }
                    List<String> deduped = Cam.dedupByTitle(ctx, arrays, "cfg_style_", out);
                    if (!deduped.equals(orig)) {
                        ArrayList<String> result = new ArrayList<>(deduped);
                        p.setResult(result);
                        String logKey = (isFront ? "front:" : "rear:") + orig.size() + "->" + result.size();
                        if (loggedModes.add(logKey)) {
                            Trace.i("style portrait " + logKey);
                        }
                    }
                }
            });
            installed = true;
            HealthReport.put("style", "ok");
            Trace.i("style ready (S60 Polaroid + portrait, dedup)");
        } catch (Throwable t) {
            HealthReport.put("style", "err");
            Log.w(Cam.TAG, "style install failed: " + t);
        }
    }
}
