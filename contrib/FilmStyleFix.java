package io.github.z905888415_beep.x300camerapro;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一 4K 录像滤镜所需的特性开关与杜比视界互斥规则。
 *
 * - 只要启用录像 LUT 管线（VIDEO_LUT 或 FILM_STYLE），就开启 isSupportVideoMultiStyle（让 4K 也允许选滤镜）
 *   与 isMovieLutNotSupportDolby（杜比视界与非鲜明滤镜自动互斥），并通过 StockRoute 保持 X300 原厂采样管线。
 * - FILM_STYLE 关闭（推荐配置）时，仅在注册 VideoBorderWatermarkAddition 与录像中抓拍期间临时放开
 *   isSupportFilmWatermark，保证 4K App GL 录像链路完整且不打扰系统水印设置页。
 * - 已删除原 1080p30 降级规则拦截与不可达的 33^3 Ashmem LUT 合成死代码。
 */
public final class FilmStyleFix {
    private static final Map<String, String> FILM_PNG_MAP = new HashMap<>();
    private static final ThreadLocal<Boolean> ALLOW_BORDER_ADDITION = new ThreadLocal<>();
    private static boolean installed;

    static {
        FILM_PNG_MAP.put("film_style_classic", "movielut/new_filter_classicmovie.png");
        FILM_PNG_MAP.put("film_style_modern", "movielut/new_movie_lut_modern_film.png");
        FILM_PNG_MAP.put("film_style_sunny_day", "movielut/new_movie_lut_sunny_day.png");
        FILM_PNG_MAP.put("film_style_afterglow", "movielut/new_movie_lut_5207.png");
        FILM_PNG_MAP.put("film_style_muted", "newfilter/filter_muted.png");
        FILM_PNG_MAP.put("film_style_vibrant", "newfilter/filter_vibrant.png");
    }

    private FilmStyleFix() {}

    /** 电影风格对应的 1024x32 PNG 路径；非电影风格返回 null。 */
    static String filmPng(String id) {
        return id == null ? null : FILM_PNG_MAP.get(id);
    }

    public static synchronized void install(ClassLoader cl, ObfuscatedProfile obf, boolean filmStyle) {
        if (installed) return;
        Cam.hookFeatureReturn(cl, "isSupportVideoMultiStyle", Boolean.TRUE, StockRoute.VIDEO_STYLE);
        Cam.hookFeatureReturn(cl, "isMovieLutNotSupportDolby", Boolean.TRUE, 0);

        if (filmStyle) {
            Cam.hookFeatureReturn(cl, "isSupportMultiStyleMergeFilm", Boolean.TRUE, StockRoute.MERGE_FILM);
            Cam.hookFeatureReturn(cl, "isSupportFilmWatermark", Boolean.TRUE, 0);
            Cam.hookFeatureReturn(cl, "isSupportVideo24Fps", Boolean.TRUE, 0);
        } else {
            scopeFilmWatermarkForEngine(cl, obf);
            ensureDolbyMutex(cl);
        }

        try {
            keepStockColourRoute(cl, obf);
        } catch (Throwable t) {
            Trace.w("film: colour route unchanged: " + t);
        }
        installed = true;
        HealthReport.put("film", filmStyle ? "on" : "lut");
        Trace.i("film: ready filmStyle=" + filmStyle);
    }

    /** 仅在注册 NormalVideo Addition 与录像抓拍时放开 isSupportFilmWatermark，避免推荐配置下改动水印设置 UI。 */
    private static void scopeFilmWatermarkForEngine(ClassLoader cl, ObfuscatedProfile obf) {
        final Object cfg = Cam.featureConfig(cl);
        if (cfg == null) return;
        try {
            XposedBridge.hookMethod(Cam.findMethod(cfg.getClass(), "isSupportFilmWatermark"), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!p.hasThrowable() && p.thisObject == cfg && Boolean.TRUE.equals(ALLOW_BORDER_ADDITION.get())) {
                        p.setResult(Boolean.TRUE);
                    }
                }
            });
            XC_MethodHook gate = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    ALLOW_BORDER_ADDITION.set(Boolean.TRUE);
                }
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    ALLOW_BORDER_ADDITION.remove();
                }
            };
            Method addApi = Class.forName(Cam.PKG + "normalvideo.api.NormalVideoFunctionApiImpl", false, cl)
                    .getDeclaredMethod("getAdditionNameDTOs", boolean.class, String.class, Object.class);
            XposedBridge.hookMethod(addApi, gate);
            if (obf != null && obf.snapshotGate != null) {
                for (Method m : obf.snapshotGate.recordingSnapshotClass.getDeclaredMethods()) {
                    if (obf.snapshotGate.recordingSnapshotMethodName.equals(m.getName()) && !m.isBridge()) {
                        XposedBridge.hookMethod(m, gate);
                    }
                }
            }
        } catch (Throwable t) {
            Trace.w("film: scoped watermark gate skipped: " + t);
        }
    }

    /** FILM_STYLE 关闭时原厂 _configMutex 缺少杜比视界与录像滤镜双向互斥，这里直接补上。 */
    private static void ensureDolbyMutex(ClassLoader cl) {
        try {
            Class<?> mutexCfg = Class.forName(Cam.PKG + "setting.rule.RuleTable$MutexConfig", false, cl);
            final Field tableField = Cam.findField(mutexCfg, "ruleTable");
            final Field settingField = Cam.findField(mutexCfg, "mSetting");
            final Method getRule = Class.forName(Cam.PKG + "setting.rule.RuleTable", false, cl)
                    .getMethod("get", Object.class);

            hookMutex(cl, "MovieLutRuleState", mutexCfg, tableField, settingField, getRule, "pref_video_dolby_hdr");
            hookMutex(cl, "VideoDolbyHdrRuleState", mutexCfg, tableField, settingField, getRule, AppLook.KEY);
        } catch (Throwable t) {
            Trace.w("film: dolby mutex skipped: " + t);
        }
    }

    private static void hookMutex(ClassLoader cl, String stateName, Class<?> mutexCfg, final Field tableField,
                                  final Field settingField, final Method getRule, final String peerKey) throws Exception {
        Class<?> cls = Class.forName(Cam.PKG + "setting.rule.states." + stateName, false, cl);
        XposedBridge.hookMethod(cls.getDeclaredMethod("_configMutex", mutexCfg, List.class), new XC_MethodHook() {
            @Override
            @SuppressWarnings("unchecked")
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.args[1] instanceof List)) return;
                try {
                    Object setting = settingField.get(p.args[0]);
                    Object mod = setting.getClass().getMethod("getCurrentModuleId").invoke(setting);
                    if (!"video".equals(mod.getClass().getMethod("getModuleId").invoke(mod))) return;
                    Object peer = getRule.invoke(tableField.get(p.args[0]), peerKey);
                    List<Object> list = (List<Object>) p.args[1];
                    if (peer != null && !list.contains(peer)) list.add(peer);
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void keepStockColourRoute(ClassLoader cl, ObfuscatedProfile obf) throws Exception {
        final Class<?> entity = Class.forName(Cam.PKG + "entity.MovieLutDataEntity", false, cl);
        final Field idField = entity.getField("id");
        final Class<?> lutDb = Class.forName(Cam.PKG + "featureconfig.configuration.database.MovieLutDateBase", false, cl);
        final Class<?> filter = Class.forName(Cam.PKG + "additionnew.filter.FilterAddition", false, cl);
        final Class<?> multi = Class.forName(Cam.PKG + "additionnew.movielut.MultiStyleLutAddition", false, cl);

        StockRoute.wrap(cl, filter.getName(), StockRoute.VIDEO_STYLE | StockRoute.MERGE_FILM,
                "configSessionParam", "configPreviewParam", "onSettingChanged", "updateFilterRender",
                "updateMovieLutRequest", "setMovieLutRenderRequest", "isPassMultiStyleRoute",
                "isSupportVideoMovieLutRequest", "needUpdateMovieLutRequest", "getMovieLutParam");
        StockRoute.wrap(cl, Cam.PKG + "additionnew.beauty.BeautyAddition", StockRoute.VIDEO_STYLE,
                "configSessionParam", "configPreviewParam");
        StockRoute.wrap(cl, Cam.PKG + "additionnew.twopass.TwoPassAddition", StockRoute.VIDEO_STYLE, "isNeedOpenTwoPass");
        if (obf != null && obf.videoSwitch != null) {
            ObfuscatedProfile.VideoSwitchGroup vs = obf.videoSwitch;
            StockRoute.wrap(cl, vs.videoModuleClassName, StockRoute.VIDEO_STYLE, vs.videoModuleStyleMethods);
            StockRoute.wrap(cl, vs.videoModuleClassName, StockRoute.VIDEO_STYLE | StockRoute.MERGE_FILM, vs.videoModuleSwitchMethods);
            StockRoute.wrap(cl, vs.videoBaseClassName, StockRoute.VIDEO_STYLE, vs.videoBaseStyleMethods);
        }

        // 导入的 .cube 仍走共享内存路径，其余由 AppLook / HAL 处理
        XposedBridge.hookMethod(Cam.findMethod(filter, "needUpdateMovieLutRequest", entity), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                if (p.args[0] != null && isImported(lutDb, (String) idField.get(p.args[0]))) p.setResult(Boolean.FALSE);
            }
        });
        final Method current = Cam.findMethod(multi, "getMovieLutDataEntity");
        Class<?> preview = Class.forName(Cam.PKG + "cameradevice.api.param.PreviewParam", false, cl);
        XposedBridge.hookMethod(Cam.findMethod(multi, "updateMovieLutRequest", preview), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                Object style = current.invoke(p.thisObject);
                if (style == null || !isImported(lutDb, (String) idField.get(style))) p.setResult(null);
            }
        });
        XposedBridge.hookMethod(Cam.findMethod(multi, "updateFilmModePreviewParam", preview), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(null);
            }
        });
        Trace.i("film: X300 colour route kept");
    }

    private static boolean isImported(Class<?> lutDb, String id) throws Exception {
        Field field = lutDb.getDeclaredField("import_movie_lut_names_string_import");
        field.setAccessible(true);
        Object names = field.get(null);
        return names instanceof List && ((List<?>) names).contains(id);
    }
}
