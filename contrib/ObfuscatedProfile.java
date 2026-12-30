package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.camera2.CaptureResult;
import android.util.Log;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Tier B 版本混淆符号隔离表（当前默认值对应 VivoCamera 16.3.2.62），按 4 个独立能力子组解析与降级：
 * - previewLut：预览 LUT 查表工厂与渲染构建器
 * - videoSwitch：录像开关字与基类路由
 * - recorder：MediaRecorder 编码尺寸（仅电影边框需要）
 * - snapshotGate：录像抓拍 / 停录门控与存储包字段
 *
 * 适配其他 vivo/iQOO 机型或新版相机时，按 ADAPTATION.md 中的 6 个非混淆锚点更新常量即可；
 * 若某个子组不匹配，其余子组与全部 Tier A 能力仍可独立工作。
 */
final class ObfuscatedProfile {
    // 1. 预览 LUT 查表工厂 — 锚点: "ColorFilterTypeInfo", "FilterTypeInfoBuilder"
    private static final String FILTER_INFO_CLASS = "w7.a";
    private static final String FILTER_INFO_FACTORY = "w7.c";
    private static final String FILTER_INFO_FACTORY_METHOD = "a";

    // 2. 预览渲染请求构建器 — 锚点: "PreviewRenderBuilder"
    private static final String PREVIEW_BUILDER_CLASS = "o7.v";
    private static final String PREVIEW_BUILDER_CORE_FIELD = "b";
    private static final String[] PREVIEW_BUILDER_METHODS = {"h", "g", "i"};
    private static final String PREVIEW_CORE_SETTINGS_METHOD = "m0";
    private static final String PREVIEW_CORE_STATE_METHOD = "i0";
    private static final String PREVIEW_STATE_TABLE_FIELD = "n";
    private static final String PREVIEW_STATE_SET_TABLE = "j4";
    private static final String PREVIEW_STATE_SET_LEVEL = "h4";

    // 3. 录像预览开关字与基类 — 锚点: "mUiSwitchState : "
    private static final String VIDEO_MODULE_CLASS = "xa.l";
    private static final String[] VIDEO_MODULE_STYLE_METHODS = {"t"};
    private static final String[] VIDEO_MODULE_SWITCH_METHODS = {"J4", "B4"};
    private static final String VIDEO_BASE_CLASS = "x9.w";
    private static final String[] VIDEO_BASE_STYLE_METHODS = {"K0"};

    // 4. MediaRecorder 编码尺寸配置 — 锚点: VMediaEncoderParam.isArriFilmWatermarkOn 调用点
    private static final String RECORDER_CONFIG_CLASS = "z8.f0";
    private static final String RECORDER_CONFIG_METHOD = "e";

    // 5. 录像中抓拍与停止录像水印门控 — 锚点: "SnapShotPhotoSavingRequest", StateRecordingStopping_VideoBase.java
    private static final String SNAPSHOT_STATE_CLASS = "y9.b0";
    private static final String SNAPSHOT_STATE_METHOD = "w";
    private static final String RECORDING_SNAPSHOT_CLASS = "y9.r0";
    private static final String RECORDING_SNAPSHOT_METHOD = "u";
    private static final String RECORDING_STOP_CLASS = "y9.k0";
    private static final String RECORDING_STOP_METHOD = "F";

    // 6. 模块事件与抓拍存储包 — 锚点: IAddition.handleModuleEvent 参数, SnapShotPhotoStorageBundle
    private static final String EVENT_TYPE_METHOD = "g";
    private static final String EVENT_ARG_METHOD = "a";
    private static final String BUNDLE_CLASS = Cam.PKG + "storage_ext.photo.bundle.SnapShotPhotoStorageBundle";
    private static final String BUNDLE_SET_CAPTURE_RESULT = "j1";
    private static final String BUNDLE_SET_IMAGE_TYPE = "d1";
    private static final String BUNDLE_SET_ORIENTATION = "r";
    private static final String BUNDLE_GET_ORIENTATION = "g";
    private static final String BUNDLE_SET_P3_FLAG = "g1";
    private static final String BUNDLE_SET_SENSOR_TS = "A1";
    private static final String BUNDLE_GET_TIMESTAMP = "K";
    private static final String BUNDLE_SET_BITMAP = "O0";
    private static final String BUNDLE_GET_REQUEST_ID = "b";

    static final class PreviewLutGroup {
        final Constructor<?> filterInfoCtor;
        final Method filterInfoLookup;
        final Class<?> previewBuilderClass;
        final Field previewCoreField;
        final Method[] previewBuildMethods;
        final Method previewSettingsMethod;
        final Method previewStateMethod;
        final Field previewTableField;
        final Method previewSetTableMethod;
        final Method previewSetLevelMethod;

        PreviewLutGroup(ClassLoader cl) throws Exception {
            Class<?> infoCls = Class.forName(FILTER_INFO_CLASS, false, cl);
            filterInfoCtor = infoCls.getDeclaredConstructor(String.class, String.class, String.class, String.class, boolean.class);
            filterInfoCtor.setAccessible(true);
            filterInfoLookup = Class.forName(FILTER_INFO_FACTORY, false, cl)
                    .getDeclaredMethod(FILTER_INFO_FACTORY_METHOD, Context.class, String.class, boolean.class);
            if (filterInfoLookup.getReturnType() != infoCls) {
                throw new IllegalStateException("filterInfoLookup return type mismatch");
            }
            Class<?> requests = Class.forName(Cam.PKG + "constant.glrender.RenderRequestType", false, cl);
            Class<?> rb = Class.forName("com.vivo.viengine.session.RenderRequestBuilder", false, cl);
            previewBuilderClass = Class.forName(PREVIEW_BUILDER_CLASS, false, cl);
            previewCoreField = Cam.findField(previewBuilderClass, PREVIEW_BUILDER_CORE_FIELD);
            previewBuildMethods = new Method[PREVIEW_BUILDER_METHODS.length];
            for (int i = 0; i < PREVIEW_BUILDER_METHODS.length; i++) {
                previewBuildMethods[i] = previewBuilderClass.getDeclaredMethod(PREVIEW_BUILDER_METHODS[i], rb, requests);
            }
            Class<?> coreCls = previewCoreField.getType();
            previewSettingsMethod = coreCls.getMethod(PREVIEW_CORE_SETTINGS_METHOD);
            previewStateMethod = coreCls.getMethod(PREVIEW_CORE_STATE_METHOD);
            Class<?> stateCls = previewStateMethod.getReturnType();
            previewTableField = Cam.findField(stateCls, PREVIEW_STATE_TABLE_FIELD);
            previewSetTableMethod = stateCls.getMethod(PREVIEW_STATE_SET_TABLE, String.class);
            previewSetLevelMethod = stateCls.getMethod(PREVIEW_STATE_SET_LEVEL, float.class);
        }
    }

    static final class VideoSwitchGroup {
        final String videoModuleClassName = VIDEO_MODULE_CLASS;
        final String[] videoModuleStyleMethods = VIDEO_MODULE_STYLE_METHODS;
        final String[] videoModuleSwitchMethods = VIDEO_MODULE_SWITCH_METHODS;
        final String videoBaseClassName = VIDEO_BASE_CLASS;
        final String[] videoBaseStyleMethods = VIDEO_BASE_STYLE_METHODS;

        VideoSwitchGroup(ClassLoader cl) throws Exception {
            Class<?> vm = Class.forName(VIDEO_MODULE_CLASS, false, cl);
            Class<?> vb = Class.forName(VIDEO_BASE_CLASS, false, cl);
            for (String m : VIDEO_MODULE_STYLE_METHODS) {
                if (!hasDeclared(vm, m)) throw new IllegalStateException("missing " + VIDEO_MODULE_CLASS + "." + m);
            }
            for (String m : VIDEO_MODULE_SWITCH_METHODS) {
                if (!hasDeclared(vm, m)) throw new IllegalStateException("missing " + VIDEO_MODULE_CLASS + "." + m);
            }
            for (String m : VIDEO_BASE_STYLE_METHODS) {
                if (!hasDeclared(vb, m)) throw new IllegalStateException("missing " + VIDEO_BASE_CLASS + "." + m);
            }
        }
    }

    static final class RecorderGroup {
        final Method recorderConfigureMethod;

        RecorderGroup(ClassLoader cl) throws Exception {
            Class<?> encoderParam = Class.forName(Cam.PKG + "mediacodec.api.VMediaEncoderParam", false, cl);
            recorderConfigureMethod = Class.forName(RECORDER_CONFIG_CLASS, false, cl)
                    .getDeclaredMethod(RECORDER_CONFIG_METHOD, encoderParam, boolean.class);
        }
    }

    static final class SnapshotGateGroup {
        final Class<?> snapshotStateClass;
        final String snapshotStateMethodName = SNAPSHOT_STATE_METHOD;
        final Class<?> recordingSnapshotClass;
        final String recordingSnapshotMethodName = RECORDING_SNAPSHOT_METHOD;
        final Class<?> recordingStopClass;
        final String recordingStopMethodName = RECORDING_STOP_METHOD;
        final String eventTypeMethodName = EVENT_TYPE_METHOD;
        final String eventArgMethodName = EVENT_ARG_METHOD;
        final String bundleSetCaptureResult = BUNDLE_SET_CAPTURE_RESULT;
        final String bundleSetImageType = BUNDLE_SET_IMAGE_TYPE;
        final String bundleSetOrientation = BUNDLE_SET_ORIENTATION;
        final String bundleGetOrientation = BUNDLE_GET_ORIENTATION;
        final String bundleSetP3Flag = BUNDLE_SET_P3_FLAG;
        final String bundleSetSensorTs = BUNDLE_SET_SENSOR_TS;
        final String bundleGetTimestamp = BUNDLE_GET_TIMESTAMP;
        final String bundleSetBitmap = BUNDLE_SET_BITMAP;
        final String bundleGetRequestId = BUNDLE_GET_REQUEST_ID;
        final boolean hasP3Flag;
        final boolean hasSensorTs;
        final boolean hasGetOrientation;

        SnapshotGateGroup(ClassLoader cl) throws Exception {
            snapshotStateClass = Class.forName(SNAPSHOT_STATE_CLASS, false, cl);
            recordingSnapshotClass = Class.forName(RECORDING_SNAPSHOT_CLASS, false, cl);
            recordingStopClass = Class.forName(RECORDING_STOP_CLASS, false, cl);
            if (!hasDeclared(snapshotStateClass, SNAPSHOT_STATE_METHOD)
                    || !hasDeclared(recordingSnapshotClass, RECORDING_SNAPSHOT_METHOD)
                    || !hasDeclared(recordingStopClass, RECORDING_STOP_METHOD)) {
                throw new IllegalStateException("snapshot/stop gate method missing");
            }
            Class<?> additionApi = Class.forName(Cam.PKG + "additionnew.api.IAddition", false, cl);
            Class<?> eventCls = null;
            for (Method m : additionApi.getMethods()) {
                if ("handleModuleEvent".equals(m.getName()) && m.getParameterCount() == 1) {
                    eventCls = m.getParameterTypes()[0];
                    break;
                }
            }
            if (eventCls == null) throw new IllegalStateException("IAddition.handleModuleEvent missing");
            eventCls.getMethod(EVENT_TYPE_METHOD);
            eventCls.getMethod(EVENT_ARG_METHOD, int.class);

            Class<?> bundleCls = Class.forName(BUNDLE_CLASS, false, cl);
            Class<?> imageType = Class.forName(Cam.PKG + "utils.storageutils.storeentity.ImageType", false, cl);
            Cam.findMethod(bundleCls, BUNDLE_SET_CAPTURE_RESULT, CaptureResult.class);
            Cam.findMethod(bundleCls, BUNDLE_SET_IMAGE_TYPE, imageType);
            Cam.findMethod(bundleCls, BUNDLE_SET_ORIENTATION, int.class);
            Cam.findMethod(bundleCls, BUNDLE_GET_TIMESTAMP);
            Cam.findMethod(bundleCls, BUNDLE_SET_BITMAP, Bitmap.class);
            Cam.findMethod(bundleCls, BUNDLE_GET_REQUEST_ID);
            hasGetOrientation = hasMethod(bundleCls, BUNDLE_GET_ORIENTATION);
            hasP3Flag = hasMethod(bundleCls, BUNDLE_SET_P3_FLAG, int.class);
            hasSensorTs = hasMethod(bundleCls, BUNDLE_SET_SENSOR_TS, long.class);
        }
    }

    final PreviewLutGroup previewLut;
    final VideoSwitchGroup videoSwitch;
    final RecorderGroup recorder;
    final SnapshotGateGroup snapshotGate;

    private static volatile boolean resolved;
    private static volatile ObfuscatedProfile cached;

    private ObfuscatedProfile(ClassLoader cl) {
        previewLut = tryBuild("previewLut", () -> new PreviewLutGroup(cl));
        videoSwitch = tryBuild("videoSwitch", () -> new VideoSwitchGroup(cl));
        recorder = tryBuild("recorder", () -> new RecorderGroup(cl));
        snapshotGate = tryBuild("snapshotGate", () -> new SnapshotGateGroup(cl));
    }

    private interface Factory<T> {
        T build() throws Exception;
    }

    private static <T> T tryBuild(String name, Factory<T> f) {
        try {
            return f.build();
        } catch (Throwable t) {
            Log.w(Cam.TAG, "tierB[" + name + "] mismatch: " + t.getMessage());
            return null;
        }
    }

    int matchedGroups() {
        int n = 0;
        if (previewLut != null) n++;
        if (videoSwitch != null) n++;
        if (recorder != null) n++;
        if (snapshotGate != null) n++;
        return n;
    }

    /** 4K App GL 录像滤镜管线所需的最小能力子组：预览 LUT + 录像开关路由 + 编码器/事件桥接。 */
    boolean canRunVideoGlPipeline() {
        return previewLut != null && videoSwitch != null && snapshotGate != null;
    }

    private static boolean hasDeclared(Class<?> cls, String name) {
        for (Method m : cls.getDeclaredMethods()) {
            if (name.equals(m.getName()) && !m.isBridge()) return true;
        }
        return false;
    }

    private static boolean hasMethod(Class<?> cls, String name, Class<?>... args) {
        try {
            Cam.findMethod(cls, name, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static synchronized ObfuscatedProfile resolve(ClassLoader cl) {
        if (resolved) return cached;
        resolved = true;
        cached = new ObfuscatedProfile(cl);
        int matched = cached.matchedGroups();
        HealthReport.put("tierB", matched + "/4");
        if (matched == 4) {
            Trace.i("tierB: obfuscated profile matched (4/4)");
        } else if (matched > 0) {
            Trace.w("tierB: partial profile match (" + matched + "/4); degraded safely");
        } else {
            Log.w(Cam.TAG, "tierB: obfuscated profile mismatch (0/4); Tier A remains active");
        }
        return cached;
    }
}
