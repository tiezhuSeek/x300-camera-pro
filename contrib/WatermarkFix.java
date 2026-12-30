package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 解锁本机自带 V7 照片水印模板并解除过期/pending 限制（动态挂当前机型 FeatureConfig）。
 * 兼容 VivoCamera 双仓结构：直接打包的 assets/<dir>/photo.apk，以及去重仓 assets/wmfinalimage-res/<md5>.apk（index.json）。
 */
public final class WatermarkFix {
    private static final String BASE = Cam.PKG + "featureconfig.configuration.watermark.";
    private static final String FINAL_IMAGE_DIR = "wmfinalimage-res";

    private static final String[] PRO_IDS = {
        "BORDER_ZEISS_UP_DOWN_PHOTO",
        "BORDER_BLUE_IMG",
        "BLUE_ZEISS_INSIDE_PHOTO",
        "BORDER_TONE",
        "CUSTOM_DUALFRAME_PHOTO",
        "RETRO_TIMESTAMP_PHOTO",
        "LOCATION_BLUR_PHOTO",
        "GEOGRAPHIC_PHOTO",
        "SIGNIN_PHOTO",
        "BORDER_PHOTO_AURALIGHT",
        "MASTER_PHOTO_AURALIGHT",
        "FEATURE_PHOTO_AURALIGHT"
    };

    private static final String[] COLLAB_IDS = {
        "BORDER_PHOTO_LUOXIAOHEI",
        "BORDER_PHOTO_SKY",
        "DISNEY_MICKEY_PHOTO_2026",
        "DISNEY_JUDY_PHOTO_2026",
        "DISNEY_PLUTO_PHOTO_2026",
        "DISNEY_CHIP_DALE_PHOTO_2026",
        "DISNEY_DONALD_DUCK_PHOTO_2026"
    };

    private static final String[] CAMPUS_IDS = {
        "BORDER_CAMPUS_SUBJECT_PHOTO",
        "CAMPUS_BADGE_PHOTO",
        "BORDER_CAMPUS_BADGE_UP_DOWN_PHOTO",
        "CAMPUS_MESSAGE_PHOTO",
        "BORDER_CAMPUS_MESSAGE_UP_DOWN_PHOTO",
        "BORDER_HUAKE_CAMPUS_PHOTO",
        "BORDER_HUAKE_CAMPUS_UP_DOWN_PHOTO",
        "CAMPUS_BADGE_HUAKE_PHOTO",
        "BORDER_CAMPUS_BADGE_HUAKE_UP_DOWN_PHOTO",
        "BORDER_ZHEJIANG_CAMPUS_PHOTO",
        "BORDER_ZHEJIANG_CAMPUS_UP_DOWN_PHOTO",
        "CAMPUS_BADGE_ZHEJIANG_PHOTO",
        "BORDER_CAMPUS_BADGE_ZHEJIANG_UP_DOWN_PHOTO"
    };

    private static boolean installed;

    private final ClassLoader loader;
    private final Object cfg;
    private final LinkedHashSet<String> allowed = new LinkedHashSet<>();
    private final Method getId, getAll, setSelected, setEndTime, photo;
    private final Method resource, setResourceFile, getItems, setItems, assetsMap;
    private final Method uriToFile, fileExists;
    private final Field pool;
    private final Constructor<?> copy;
    private final Class<?> json, tmpl, utils, pendingCls;
    private final Map<String, Boolean> assetCache = new ConcurrentHashMap<>();
    private final AtomicBoolean loggedSupport = new AtomicBoolean();
    private final AtomicBoolean emittedHealth = new AtomicBoolean();
    private volatile Map<String, String> finalImageIndex;
    private volatile String lastStrToTmplLog = "";

    private WatermarkFix(ClassLoader loader, boolean wmPro, boolean wmCollab, boolean wmCampus) throws Exception {
        this.loader = loader;
        this.cfg = Cam.featureConfig(loader);
        if (cfg == null) throw new IllegalStateException("FeatureConfig.instance unavailable");

        if (wmPro) allowed.addAll(Arrays.asList(PRO_IDS));
        if (wmCollab) allowed.addAll(Arrays.asList(COLLAB_IDS));
        if (wmCampus) allowed.addAll(Arrays.asList(CAMPUS_IDS));

        json = Class.forName(BASE + "WatermarkOnlineJSON", false, loader);
        tmpl = Class.forName(BASE + "WMOnlineTempl", false, loader);
        utils = Class.forName(Cam.PKG + "utils.watermark.WatermarkUtils", false, loader);
        pendingCls = Class.forName(BASE + "WMOnlineTemplateConfig", false, loader);
        pool = Class.forName(BASE + "WatermarkOnlinePool", false, loader).getField("onLinePool");
        copy = tmpl.getConstructor(tmpl);
        getId = tmpl.getMethod("getTemplateId");
        getAll = json.getMethod("getAllSupportTmpl");
        setSelected = tmpl.getMethod("setSelected", boolean.class);
        setEndTime = tmpl.getMethod("setEndTime", String.class);
        photo = tmpl.getMethod("isPhoto");
        resource = tmpl.getMethod("getResourceFile");
        setResourceFile = tmpl.getMethod("setResourceFile", String.class);
        getItems = tmpl.getMethod("getWmOnLineItems");
        setItems = tmpl.getMethod("setWmOnLineItems", List.class);
        assetsMap = utils.getDeclaredMethod("getWatermarkAssetsMap");
        assetsMap.setAccessible(true);

        Class<?> transferCls = Class.forName(Cam.PKG + "utils.watermark.WMTransferDataUtils", false, loader);
        uriToFile = transferCls.getMethod("getUriToFileName", String.class);
        fileExists = transferCls.getMethod("getCameraORGalleryFileNameIsExist", String.class);
    }

    public static synchronized void install(ClassLoader loader, boolean wmPro, boolean wmCollab, boolean wmCampus) {
        if (installed || (!wmPro && !wmCollab && !wmCampus)) return;
        try {
            new WatermarkFix(loader, wmPro, wmCollab, wmCampus).attach();
            installed = true;
        } catch (Throwable t) {
            HealthReport.put("wm", "err");
            Log.w(Cam.TAG, "WM V7 skipped: " + t);
        }
    }

    @SuppressWarnings("unchecked")
    private String assetDirFor(String id) {
        try {
            Map<String, String> map = (Map<String, String>) assetsMap.invoke(null);
            return map == null ? null : map.get(id);
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean isDownloadedOnDisk(String rf) {
        if (rf == null || rf.isEmpty()) return false;
        try {
            String name = (String) uriToFile.invoke(null, rf);
            return name != null && !name.isEmpty() && Boolean.TRUE.equals(fileExists.invoke(null, name));
        } catch (Throwable t) {
            return false;
        }
    }

    private Map<String, String> loadFinalImageIndex(Context context) {
        Map<String, String> cached = finalImageIndex;
        if (cached != null) return cached;
        synchronized (this) {
            if (finalImageIndex != null) return finalImageIndex;
            Map<String, String> map = new HashMap<>();
            try (InputStream in = context.getAssets().open(FINAL_IMAGE_DIR + "/index.json")) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                JSONArray arr = new JSONArray(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    String name = obj.optString("templateName", "");
                    String file = obj.optString("apkFileName", "");
                    if (!name.isEmpty() && !file.isEmpty()) map.put(name, file);
                }
            } catch (Throwable ignored) {
                // 旧版相机没有 wmfinalimage-res/index.json 时直接按 photo.apk 校验。
            }
            finalImageIndex = Collections.unmodifiableMap(map);
            return finalImageIndex;
        }
    }

    private boolean isValidZipAsset(Context context, String assetPath) {
        if (assetPath == null || assetPath.isEmpty()) return false;
        try (InputStream in = context.getAssets().open(assetPath)) {
            return in.read() == 'P' && in.read() == 'K' && in.read() == 3 && in.read() == 4;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean hasAssetsCached(Context context, String id) {
        Boolean cached = assetCache.get(id);
        if (cached != null) return cached;
        if (context == null) return false;
        boolean ok = hasAssets(context, id);
        assetCache.put(id, ok);
        return ok;
    }

    private void attach() throws Exception {
        XposedBridge.hookMethod(Cam.findMethod(cfg.getClass(), "supportWatermarkTmpl"), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.thisObject != cfg || !(p.getResult() instanceof String[])) return;
                String[] orig = (String[]) p.getResult();
                Context ctx = Cam.appContext(loader);
                LinkedHashSet<String> merged = new LinkedHashSet<>(Arrays.asList(orig));
                int before = merged.size();
                for (String id : allowed) {
                    if (ctx == null || hasAssetsCached(ctx, id)) merged.add(id);
                }
                if (merged.size() > before) {
                    p.setResult(merged.toArray(new String[0]));
                    if (loggedSupport.compareAndSet(false, true)) {
                        Trace.i("WM supportWatermarkTmpl " + before + " -> " + merged.size());
                    }
                }
            }
        });

        XposedBridge.hookMethod(pendingCls.getMethod("putPending", String.class, tmpl), new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (!(p.args[0] instanceof String)) return;
                String id = (String) p.args[0];
                if (allowed.contains(id) && hasAssetsCached(Cam.appContext(loader), id)) {
                    p.setResult(null);
                }
            }
        });
        XposedBridge.hookMethod(pendingCls.getMethod("hasPending", String.class), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(p.getResult()) || !(p.args[0] instanceof String)) return;
                String id = (String) p.args[0];
                if (allowed.contains(id) && hasAssetsCached(Cam.appContext(loader), id)) {
                    p.setResult(Boolean.FALSE);
                }
            }
        });

        XposedBridge.hookMethod(json.getMethod("strToTmpl", String.class), new XC_MethodHook() {
            @Override
            @SuppressWarnings("unchecked")
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !(p.getResult() instanceof LinkedHashMap)) return;
                try {
                    Map<String, Object> map = (Map<String, Object>) p.getResult();
                    if (!map.containsKey("DEFAULT_PHOTO")) return;
                    Context ctx = Cam.appContext(loader);
                    Map<?, ?> onlinePool = (Map<?, ?>) pool.get(null);
                    if (ctx == null || onlinePool == null) return;

                    int validCount = 0;
                    List<String> injected = new ArrayList<>();
                    for (String id : allowed) {
                        if (!hasAssetsCached(ctx, id)) continue;
                        validCount++;
                        Object poolObj = onlinePool.get(id);
                        Object existing = map.get(id);
                        if (existing != null) {
                            setEndTime.invoke(existing, "");
                            String rf = (String) resource.invoke(existing);
                            if (rf != null && !rf.isEmpty() && !isDownloadedOnDisk(rf)) {
                                setResourceFile.invoke(existing, "");
                                if (poolObj != null) {
                                    Object curItems = getItems.invoke(existing);
                                    if (!(curItems instanceof List) || ((List<?>) curItems).isEmpty()) {
                                        Object defItems = getItems.invoke(copy.newInstance(poolObj));
                                        if (defItems instanceof List) setItems.invoke(existing, defItems);
                                    }
                                }
                            }
                        } else if (poolObj != null && Boolean.TRUE.equals(photo.invoke(poolObj))) {
                            Object entry = copy.newInstance(poolObj);
                            setSelected.invoke(entry, false);
                            setEndTime.invoke(entry, "");
                            setResourceFile.invoke(entry, "");
                            map.put(id, entry);
                            injected.add(id);
                        }
                    }
                    HealthReport.put("wm", validCount + "/" + allowed.size());
                    if (emittedHealth.compareAndSet(false, true)) {
                        HealthReport.emit();
                    }
                    if (!injected.isEmpty()) {
                        String summary = "WM strToTmpl injected=" + injected.size() + " valid=" + validCount + "/" + allowed.size() + " total=" + map.size();
                        if (!summary.equals(lastStrToTmplLog)) {
                            lastStrToTmplLog = summary;
                            Trace.i(summary);
                        }
                    }
                } catch (Throwable t) {
                    Log.w(Cam.TAG, "WM strToTmpl skipped: " + t);
                }
            }
        });

        XposedBridge.hookMethod(utils.getMethod("isInsideTemplateResource", tmpl), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.FALSE.equals(p.getResult()) || p.args[0] == null) return;
                try {
                    String id = (String) getId.invoke(p.args[0]);
                    if (!allowed.contains(id)) return;
                    if (isDownloadedOnDisk((String) resource.invoke(p.args[0]))) return;
                    String dir = assetDirFor(id);
                    if (dir != null && dir.startsWith(id + "-")) p.setResult(true);
                } catch (Throwable ignored) {}
            }
        });

        for (final String name : new String[]{"updateCurrentTmpl", "updateOtherTmpl"}) {
            XposedBridge.hookMethod(json.getMethod(name, tmpl), new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Object item = p.args[0];
                        if (item == null) return;
                        String id = (String) getId.invoke(item);
                        if (!allowed.contains(id) || !Boolean.TRUE.equals(photo.invoke(item))) return;
                        setEndTime.invoke(item, "");
                        String rf = (String) resource.invoke(item);
                        if (rf != null && !rf.isEmpty() && !isDownloadedOnDisk(rf)) setResourceFile.invoke(item, "");
                        Map<String, Object> state = stateOf(p.thisObject);
                        if (!state.containsKey(id) && state.containsKey("DEFAULT_PHOTO")) {
                            state.put(id, item);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        }

        XposedBridge.hookMethod(json.getDeclaredConstructor(String.class), new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Map<String, Object> state = stateOf(p.thisObject);
                    if (state == null) return;
                    for (String id : allowed) {
                        Object existing = state.get(id);
                        if (existing != null) setEndTime.invoke(existing, "");
                    }
                } catch (Throwable ignored) {}
            }
        });

        HealthReport.put("wm", "ready/" + allowed.size());
        Trace.i("WM V7 ready target=" + allowed.size());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> stateOf(Object j) throws Exception {
        return (Map<String, Object>) getAll.invoke(j);
    }

    /**
     * 校验内置 V7 模板资源完整：
     * 1) assets/<dir>/edit.apk 必须为有效 ZIP；
     * 2) 拍照成图包满足「assets/<dir>/photo.apk 为有效 ZIP」或「存在于 wmfinalimage-res/index.json 且对应 MD5 APK 为有效 ZIP」。
     */
    private boolean hasAssets(Context context, String id) {
        String dir = assetDirFor(id);
        if (dir == null || dir.isEmpty()) return false;
        String prefix = dir + "/";
        if (!isValidZipAsset(context, prefix + "edit.apk")) return false;
        if (isValidZipAsset(context, prefix + "photo.apk")) return true;
        String indexedApk = loadFinalImageIndex(context).get(id);
        return indexedApk != null && isValidZipAsset(context, FINAL_IMAGE_DIR + "/" + indexedApk);
    }
}
