package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一 4K App GL 录像滤镜管线。
 *
 * v2.7.0 改进：
 * - 状态统一收口到 {@link VideoPipelineSession}；
 * - 显式隔离前置录像，避免前置误入后置 GL 管线；
 * - 切回「鲜明」且未开电影边框时同样触发会话重建，彻底脱离引擎恢复原厂直连编码与硬件抓拍；
 * - 监听帧率 / 杜比视界 / HDR10+ / Log / 双景开关变更，并在 keepOnPreview 中同步最新 activeLook；
 * - 优先选用 8-bit 满量程 LUT（支持旧机型回退），且保证预览 ThreadLocal 无泄漏。
 */
final class AppLook {
    static final String KEY = "pref_camera_movie_lut_key";
    private static final String PREFIX = "x300:";
    private static final int FASTEST = 60;
    private static final String[] WATCHED_KEYS = {
        KEY,
        "pref_camera_movie_lut_intensities_key",
        "pref_movie_lut_film_mode",
        "pref_video_frame_rate_key_value",
        "pref_video_dolby_hdr",
        "pref_video_hdr_ten_plus",
        "pref_video_log_mode",
        "pref_video_double_vision"
    };

    private static ClassLoader loader;
    private static boolean installed;
    private static boolean onScreen;

    final String id, asset;
    /** 0..1 */
    final float level;

    private AppLook(String id, String asset, float level) {
        this.id = id;
        this.asset = asset;
        this.level = level;
    }

    @Override
    public String toString() {
        return id + "@" + Math.round(level * 100) + " " + asset;
    }

    static String assetOf(String id) {
        if (id == null) return null;
        String film = FilmStyleFix.filmPng(id);
        if (film != null) return film;
        Context ctx = loader == null ? null : Cam.appContext(loader);
        return VideoStyleFix.resolvePng(ctx, id);
    }

    static AppLook current(Object settings) {
        StockRoute.suspend();
        try {
            if (!"video".equals(call(call(settings, "getCurrentModuleId"), "getModuleId"))) return null;
            Object camId = call(settings, "getCurrentCameraId");
            if (camId != null && Boolean.TRUE.equals(call(camId, "isFront"))) return null;
            String id = selected(settings);
            String asset = assetOf(id);
            if (asset == null) return null;
            Object depend = call(settings, "getDependManager");
            for (String other : new String[]{"isDolbyHdrOpen", "isHdrTenPlusOpen", "isVideoLogModeOn", "isVideoDoubleVisionOn"}) {
                if (Boolean.TRUE.equals(call(depend, other))) return null;
            }
            if (framesPerSecond(settings) > FASTEST) return null;
            Object entity = call(call(settings, "findCameraPreferenceFromKey", KEY), "getPreferenceDataByID", id);
            int level = 100;
            if (entity != null) {
                Object extra = entity.getClass().getField("extra").get(entity);
                level = extra.getClass().getField("currentLevel").getInt(extra);
            }
            if (level <= 0 && id.startsWith("film_style_")) level = 100;
            return new AppLook(id, asset, Math.max(0, Math.min(100, level)) / 100f);
        } catch (Throwable t) {
            Trace.w("look: not readable: " + t);
            return null;
        } finally {
            StockRoute.leave();
        }
    }

    static String selected(Object settings) {
        Object id = call(settings, "getSettingValueFromKey", KEY, new Class<?>[0]);
        return id instanceof String ? (String) id : null;
    }

    private static int framesPerSecond(Object settings) {
        try {
            return Integer.parseInt(String.valueOf(
                    call(settings, "getSettingValueFromKey", "pref_video_frame_rate_key_value", new Class<?>[0])).trim());
        } catch (NumberFormatException e) {
            return 30;
        }
    }

    private static Object call(Object target, String name, Object... args) {
        return XposedHelpers.callMethod(target, name, args);
    }

    /** 1024x32 的非预乘 ARGB_8888 颜色表，兼容 16-bit PNG；用完由调用者回收。 */
    Bitmap strip() {
        Context context = Cam.appContext(loader);
        if (context == null) return null;
        try (InputStream in = context.getAssets().open(asset)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inPremultiplied = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap strip = BitmapFactory.decodeStream(in, null, options);
            if (strip == null) return null;
            if (strip.getWidth() != 1024 || strip.getHeight() != 32) {
                strip.recycle();
                return null;
            }
            if (strip.getConfig() != Bitmap.Config.ARGB_8888) {
                Bitmap copy = strip.copy(Bitmap.Config.ARGB_8888, false);
                strip.recycle();
                strip = copy;
            }
            return strip;
        } catch (Throwable t) {
            Trace.w("look: " + asset + ": " + t);
        }
        return null;
    }

    static synchronized void install(ClassLoader cl, final ObfuscatedProfile obf) {
        if (installed || obf == null || obf.previewLut == null) return;
        loader = cl;
        final ObfuscatedProfile.PreviewLutGroup pl = obf.previewLut;
        try {
            final Class<?> filter = Class.forName(Cam.PKG + "additionnew.filter.FilterAddition", false, cl);
            final Class<?> entity = Class.forName(Cam.PKG + "entity.MovieLutDataEntity", false, cl);
            final Class<?> requests = Class.forName(Cam.PKG + "constant.glrender.RenderRequestType", false, cl);
            final Object request = requests.getField("PREVIEW_FILTER_RENDER_REQUEST").get(null);
            final Method ask = Class.forName(Cam.PKG + "glrender.api.IRenderController", false, cl)
                    .getMethod("setPreviewRenderRequest", requests, Object[].class);
            final Field settings = Cam.findField(filter, "mSettingManager");
            final Field render = Cam.findField(filter, "mRenderController");
            final Field idField = entity.getField("id");

            Method update = filter.getDeclaredMethod("updateMovieLutRequest", entity);
            Method redraw = filter.getDeclaredMethod("updateFilterRender");
            Method param = filter.getDeclaredMethod("getMovieLutParam", entity);

            XposedBridge.hookMethod(pl.filterInfoLookup, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                    String id = (String) p.args[1];
                    if (id == null || !id.startsWith(PREFIX)) return;
                    String asset = id.substring(PREFIX.length());
                    p.setResult(pl.filterInfoCtor.newInstance("x300_look", asset, null, null, false));
                }
            });
            XC_MethodHook refresh = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        show(settings.get(p.thisObject), render.get(p.thisObject), ask, request);
                    } catch (Throwable t) {
                        Trace.w("look: preview unchanged: " + t);
                    }
                }
            };
            XposedBridge.hookMethod(update, refresh);
            XposedBridge.hookMethod(redraw, refresh);
            // 全部非鲜明后置录像滤镜均由 App GL 着色，向驱动传 lut[0]=0 避免双重调色或 1080p 降级。
            XposedBridge.hookMethod(param, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) throws Throwable {
                    if (p.hasThrowable() || p.args[0] == null || !(p.getResult() instanceof int[])) return;
                    int[] lut = (int[]) p.getResult();
                    String id = (String) idField.get(p.args[0]);
                    if (assetOf(id) != null && lut.length > 0) {
                        // 仅后置录像置 0；前置录像保留原厂路径
                        Object mgr = settings.get(p.thisObject);
                        if (mgr != null) {
                            Object cam = call(mgr, "getCurrentCameraId");
                            if (cam != null && Boolean.TRUE.equals(call(cam, "isFront"))) return;
                        }
                        lut[0] = 0;
                    }
                }
            });
            keepOnPreview(pl, requests);
            followSettings(cl, filter, settings, render, ask, request);
            restartWhenNeeded(cl);
            installed = true;
            HealthReport.put("look", "4K");
            Trace.i("look: unified 4K App GL pipeline ready");
        } catch (Throwable t) {
            HealthReport.put("look", "err");
            Trace.w("look: unavailable: " + t);
        }
    }

    private static synchronized void show(Object settings, Object render, Method ask, Object request) throws Exception {
        boolean video = "video".equals(call(call(settings, "getCurrentModuleId"), "getModuleId"));
        AppLook look = video ? current(settings) : null;
        AppLook before = VideoPipelineSession.look();
        VideoPipelineSession.setLook(look);
        if (look != null) {
            ask.invoke(render, request, new Object[]{PREFIX + look.asset, look.level});
        } else if (onScreen && video) {
            ask.invoke(render, request, new Object[]{"0", 0f});
        }
        onScreen = look != null;
        if (look == null ? before != null : before == null || !look.toString().equals(before.toString())) {
            Trace.i("look: " + (look == null ? "off" : look));
        }
    }

    private static void keepOnPreview(final ObfuscatedProfile.PreviewLutGroup pl, Class<?> requests) throws Exception {
        final Map<Object, Object> coloured = new HashMap<>();
        coloured.put(requests.getField("PREVIEW_NORMAL_RENDER_REQUEST").get(null),
                requests.getField("PREVIEW_FILTER_RENDER_REQUEST").get(null));
        coloured.put(requests.getField("PREVIEW_EFFECT_ADJUSTER_RENDER_REQUEST").get(null),
                requests.getField("PREVIEW_EFFECT_ALL_RENDER_REQUEST").get(null));
        final ThreadLocal<Object[]> frame = new ThreadLocal<>();
        final String firstMethod = pl.previewBuildMethods[0].getName();
        final String endMethod = pl.previewBuildMethods[pl.previewBuildMethods.length - 1].getName();
        XC_MethodHook hook = new XC_MethodHook() {
            private String last;
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                Object builderObj = p.args[0];
                String methodName = p.method == null ? null : p.method.getName();
                if (firstMethod.equals(methodName)) frame.remove();
                if (builderObj != null) {
                    Object[] cached = frame.get();
                    if (cached != null) {
                        if (cached[0] == builderObj) {
                            if (cached[1] != null) p.args[1] = cached[1];
                            if (endMethod.equals(methodName)) frame.remove();
                            return;
                        }
                        frame.remove();
                    }
                }
                Object wanted = coloured.get(p.args[1]);
                if (wanted == null && !coloured.containsValue(p.args[1])) {
                    if (builderObj != null && !endMethod.equals(methodName)) {
                        frame.set(new Object[]{builderObj, null});
                    }
                    return;
                }
                try {
                    Object engine = pl.previewCoreField.get(p.thisObject);
                    Object manager = pl.previewSettingsMethod.invoke(engine);
                    if (manager == null) return;
                    Object current = pl.previewStateMethod.invoke(engine);
                    AppLook look = current(manager);
                    if ("video".equals(call(call(manager, "getCurrentModuleId"), "getModuleId"))) {
                        VideoPipelineSession.setLook(look);
                    }
                    if (look != null) {
                        pl.previewSetTableMethod.invoke(current, PREFIX + look.asset);
                        pl.previewSetLevelMethod.invoke(current, look.level);
                        if (wanted != null) p.args[1] = wanted;
                    } else if (String.valueOf(pl.previewTableField.get(current)).startsWith(PREFIX)) {
                        pl.previewSetTableMethod.invoke(current, "0");
                    }
                    if (builderObj != null) {
                        if (endMethod.equals(methodName)) frame.remove();
                        else frame.set(new Object[]{builderObj, p.args[1]});
                    }
                    if (firstMethod.equals(methodName)) {
                        String line = "look: preview " + p.args[1] + " " + look;
                        if (!line.equals(last)) {
                            last = line;
                            Trace.i(line);
                        }
                    }
                } catch (Throwable t) {
                    frame.remove();
                    Trace.w("look: preview left as asked", t);
                }
            }
        };
        for (Method m : pl.previewBuildMethods) XposedBridge.hookMethod(m, hook);
    }

    private static void followSettings(ClassLoader cl, Class<?> filter, final Field settings, final Field render,
                                       final Method ask, final Object request) throws Exception {
        Class<?> list = Class.forName(Cam.PKG + "setting.api.PreferenceList", false, cl);
        final Method has = list.getMethod("isSupport", String.class);
        XposedBridge.hookMethod(filter.getDeclaredMethod("onSettingChanged", list), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    boolean ours = false;
                    for (String key : WATCHED_KEYS) {
                        if (Boolean.TRUE.equals(has.invoke(p.args[0], key))) {
                            ours = true;
                            break;
                        }
                    }
                    if (!ours) return;
                    Object mgr = settings.get(p.thisObject);
                    AppLook look = current(mgr), shown = VideoPipelineSession.look();
                    if (String.valueOf(look).equals(String.valueOf(shown))) return;
                    show(mgr, render.get(p.thisObject), ask, request);
                } catch (Throwable t) {
                    Trace.w("look: change not shown", t);
                }
            }
        });
    }

    private static void restartWhenNeeded(ClassLoader cl) throws Exception {
        Class<?> type = Class.forName(Cam.PKG + "setting.SettingBusinessProcessor", false, cl);
        Class<?> item = Class.forName(Cam.PKG + "setting.SettingBusinessProcessor$CameraAndModuleItem", false, cl);
        XposedBridge.hookMethod(type.getDeclaredMethod("checkChangeSession", List.class, item), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !Boolean.FALSE.equals(p.getResult())) return;
                if (!(p.args[0] instanceof List) || !((List<?>) p.args[0]).contains(KEY)) return;
                try {
                    Object settings = call(p.thisObject, "setting");
                    boolean wantLook = current(settings) != null;
                    boolean bars = Boolean.TRUE.equals(call(call(settings, "getDependManager"), "isFilmWatermarkOn"));
                    if (VideoPipelineSession.needsConnect(wantLook)) {
                        p.setResult(true);
                        Trace.i("look: rebuilding session to attach 4K App GL");
                    } else if (VideoPipelineSession.needsDisconnect(wantLook, bars)) {
                        p.setResult(true);
                        Trace.i("look: rebuilding session to detach engine (back to stock Vivid)");
                    }
                } catch (Throwable t) {
                    Trace.w("look: session unchanged: " + t);
                }
            }
        });
    }
}
