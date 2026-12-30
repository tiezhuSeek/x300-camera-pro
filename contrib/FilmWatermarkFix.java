package io.github.z905888415_beep.x300camerapro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.hardware.camera2.CaptureResult;
import android.opengl.Matrix;
import android.os.Handler;
import android.util.Size;
import android.view.Surface;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * 电影风格视频水印与统一 4K App GL 录像引擎桥接。
 *
 * v2.7.0 改进：
 * - 状态收口至 {@link VideoPipelineSession}，彻底解决切回鲜明粘连与误劫持抓拍；
 * - 兼容杜比视界（HLG）与 HDR10+（PQ）两种 10-bit 色彩空间；
 * - 抓拍按 getImageRotation 单遍旋正像素、清零 P3 ICC 错配、写入 SENSOR_TIMESTAMP，
 *   并在挂载引擎时提前预热 PostDataAddition 避免开录瞬间丢 EXIF。
 */
public final class FilmWatermarkFix {
    private static final String ADD = Cam.PKG + "additionnew.";
    private static final String ENGINE = "com.vivo.mediaeffectsdk.motioneffect.camera.pagborderwatermark.";
    private static final String MISSING = ADD + "videoborderwatermark.VideoBorderWatermarkAddition";

    /** 停录派发编码器事件 / 录像抓拍期间临时放开 isFilmWatermarkOn()。 */
    private static final ThreadLocal<Boolean> ENGINE_GATE = new ThreadLocal<>();
    private static boolean installed;

    private FilmWatermarkFix() {}

    public static synchronized void install(final ClassLoader cl, final ObfuscatedProfile obf) {
        if (installed || obf == null || obf.snapshotGate == null) return;
        try {
            Class.forName(MISSING, false, cl);
            HealthReport.put("border", "stock");
            Trace.i("film border: camera already provides its own");
            return;
        } catch (ClassNotFoundException expected) {
            // The gap this class fills.
        }
        try {
            final Api api = new Api(cl, obf);

            Method create = Class.forName(ADD + "AdditionManager", false, cl)
                    .getDeclaredMethod("createAddition", String.class);
            XposedBridge.hookMethod(create, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!MISSING.equals(p.args[0])) return;
                    try {
                        Object controller = XposedHelpers.getObjectField(p.thisObject, "mModuleController");
                        p.setResult(new Border(api, p.thisObject, controller).asAddition());
                        Trace.i("film border: addition supplied");
                    } catch (Throwable t) {
                        Trace.w("film border: addition unavailable: " + t);
                    }
                }
            });

            final Field effect = api.renderClass.getDeclaredField("mEffectEngine");
            effect.setAccessible(true);
            XposedBridge.hookMethod(api.renderClass.getDeclaredMethod("create"), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) throws Throwable {
                    Object unused = effect.get(p.thisObject);
                    effect.set(p.thisObject, null);
                    if (unused != null) XposedHelpers.callMethod(unused, "release");
                }
            });
            XposedBridge.hookMethod(api.renderClass.getDeclaredMethod("process", long.class, int.class), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Object cur = VideoPipelineSession.activeBorder();
                    if (cur instanceof Border) {
                        Border border = (Border) cur;
                        if (border.render == p.thisObject && Boolean.TRUE.equals(p.getResult())) {
                            border.painter.draw();
                        }
                    }
                }
            });
            XposedBridge.hookMethod(api.renderClass.getDeclaredMethod("drawToSurface", int.class), new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Object cur = VideoPipelineSession.activeBorder();
                    if (!(cur instanceof Border)) return;
                    Border border = (Border) cur;
                    if (border.render != p.thisObject || border.hdr) return;
                    p.args[0] = border.colours.paint((Integer) p.args[0], border.width, border.height, VideoPipelineSession.look());
                }
            });
            if (obf.recorder != null) {
                makeRoomForBars(cl, api, obf.recorder);
            } else {
                Trace.w("film border: recorder symbol missing; borders size hook skipped");
            }
            hookEngineGates(cl, obf.snapshotGate);
            installed = true;
            HealthReport.put("border", obf.recorder != null ? "ok" : "lutOnly");
            Trace.i("film border: ready");
        } catch (Throwable t) {
            HealthReport.put("border", "err");
            Trace.w("film border: unavailable: " + t);
        }
    }

    /** 修正 MediaRecorder 编码尺寸，避免电影上下黑边被裁切。 */
    private static void makeRoomForBars(ClassLoader cl, final Api api, ObfuscatedProfile.RecorderGroup rec) throws Exception {
        final Class<?> param = Class.forName(Cam.PKG + "mediacodec.api.VMediaEncoderParam", false, cl);
        final Class<?> bundle = Class.forName(Cam.PKG + "mediacodec.api.MultiMediaEncoderParam", false, cl);
        final Method bars = param.getDeclaredMethod("isArriFilmWatermarkOn");
        final Method children = bundle.getDeclaredMethod("getMediaEncoderParamList");
        final Field size = param.getDeclaredField("videoEncoderSize");
        size.setAccessible(true);
        XposedBridge.hookMethod(rec.recorderConfigureMethod, new XC_MethodHook() {
            private final ThreadLocal<Object[]> raised = new ThreadLocal<>();
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                raised.remove();
                try {
                    Object video = p.args[0];
                    if (bundle.isInstance(video)) {
                        List<?> list = (List<?>) children.invoke(video);
                        if (list != null && !list.isEmpty()) video = list.get(0);
                    }
                    if (video == null || VideoPipelineSession.isEngineFailed() || !Boolean.TRUE.equals(bars.invoke(video))) return;
                    Size old = (Size) size.get(video);
                    if (old == null) return;
                    int bar = (Integer) api.borderWidth.invoke(null, Math.max(old.getWidth(), old.getHeight()));
                    raised.set(new Object[]{video, old});
                    size.set(video, new Size(old.getWidth(), old.getHeight() + 2 * bar));
                    Trace.i("film border: encoder " + old + " -> " + size.get(video));
                } catch (Throwable t) {
                    Trace.w("film border: encoder size unchanged: " + t);
                }
            }
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                Object[] back = raised.get();
                if (back == null) return;
                raised.remove();
                try {
                    size.set(back[0], back[1]);
                } catch (Throwable t) {
                    Trace.w("film border: encoder size not restored: " + t);
                }
            }
        });
    }

    /**
     * 停录派发编码器事件（y9.k0.F）按「引擎是否已挂载」放开，
     * 录像抓拍（y9.b0.w / y9.r0.u）仅在「确实开启电影边框或 LUT 着色」时才走引擎截帧。
     */
    private static void hookEngineGates(ClassLoader cl, ObfuscatedProfile.SnapshotGateGroup sg) throws Exception {
        XC_MethodHook snapshotAsk = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                ENGINE_GATE.set(VideoPipelineSession.shouldCaptureFromEngine());
            }
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                ENGINE_GATE.remove();
            }
        };
        XC_MethodHook stopAsk = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                ENGINE_GATE.set(VideoPipelineSession.isEngineAttached());
            }
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                ENGINE_GATE.remove();
            }
        };
        int hits = 0;
        hits += hookAll(sg.snapshotStateClass, sg.snapshotStateMethodName, snapshotAsk);
        hits += hookAll(sg.recordingSnapshotClass, sg.recordingSnapshotMethodName, snapshotAsk);
        hits += hookAll(sg.recordingStopClass, sg.recordingStopMethodName, stopAsk);
        XposedBridge.hookMethod(
                Class.forName(Cam.PKG + "setting.SettingDependManager", false, cl).getDeclaredMethod("isFilmWatermarkOn"),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (Boolean.TRUE.equals(ENGINE_GATE.get())) p.setResult(true);
                    }
                });
        if (hits < 3) Trace.w("look: engine gate hooks " + hits + "/3");
    }

    private static int hookAll(Class<?> cls, String name, XC_MethodHook hook) {
        int n = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (!name.equals(m.getName()) || m.isBridge()) continue;
            XposedBridge.hookMethod(m, hook);
            n++;
        }
        return n;
    }

    private static final class Api {
        final ObfuscatedProfile.SnapshotGateGroup sg;
        final Class<?> addition, managerApi, names, watermarkGet, recordType, imageType, orientationManager, threads;
        final Class<?> rotationGet, metadataListener, renderClass, captureListener, configBuilder, colorMode, effectType, utils;
        final Constructor<?> engine;
        final Method prepare, start, reset, release, takePicture, borderWidth;
        final Field engineRender, recordSize, recordSurface;

        Api(ClassLoader cl, ObfuscatedProfile obf) throws Exception {
            this.sg = obf.snapshotGate;
            addition = Class.forName(ADD + "api.IAddition", false, cl);
            managerApi = Class.forName(ADD + "api.IAdditionInnerManager", false, cl);
            names = Class.forName(ADD + "api.AdditionName", false, cl);
            watermarkGet = Class.forName(ADD + "api.watermark.WatermarkAdditionGet", false, cl);
            rotationGet = Class.forName(ADD + "api.imagerotation.ImageRotationAdditionGet", false, cl);
            metadataListener = Class.forName(ADD + "api.postdata.MetadataListener", false, cl);
            recordType = Class.forName(Cam.PKG + "constant.video.RecordType", false, cl);
            imageType = Class.forName(Cam.PKG + "utils.storageutils.storeentity.ImageType", false, cl);
            orientationManager = Class.forName(Cam.PKG + "globalclass.orientation.OrientationManager", false, cl);
            threads = Class.forName(Cam.PKG + "globalclass.ThreadManager", false, cl);
            utils = Class.forName(Cam.PKG + "utils.watermark.WatermarkUtils", false, cl);
            borderWidth = utils.getDeclaredMethod("getBoderderWidth", int.class);

            Class<?> session = Class.forName(Cam.PKG + "cameradevice.api.param.SessionParam", false, cl);
            recordSize = session.getField("recordSize");
            recordSurface = session.getField("recordSurface");

            renderClass = Class.forName(ENGINE + "render.PAGBorderWatermarkRender", false, cl);
            captureListener = Class.forName(ENGINE + "CaptureResultListener", false, cl);
            configBuilder = Class.forName(ENGINE + "PAGBorderWatermarkConfig$Builder", false, cl);
            colorMode = Class.forName(ENGINE + "ColorMode", false, cl);
            effectType = Class.forName("com.vivo.mediaeffectsdk.motioneffect.api.entity.effect.VMEffectType", false, cl);
            Class<?> type = Class.forName(ENGINE + "PAGBorderWatermarkEffectEngine", false, cl);
            engine = type.getConstructor(Context.class);
            prepare = type.getMethod("prepare", int.class, int.class, colorMode);
            start = type.getMethod("start", Class.forName(ENGINE + "PAGBorderWatermarkConfig", false, cl));
            reset = type.getMethod("reset");
            release = type.getMethod("release");
            takePicture = type.getMethod("takePicture", long.class, Handler.class, captureListener);
            engineRender = type.getDeclaredField("mRender");
            engineRender.setAccessible(true);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object constant(Class<?> type, String name) {
        return Enum.valueOf((Class<Enum>) type.asSubclass(Enum.class), name);
    }

    private static Object call(Object target, String name, Object... args) {
        return XposedHelpers.callMethod(target, name, args);
    }

    private static final class Border implements InvocationHandler {
        private final Api api;
        private final Object manager, controller;
        private final Object metadataTap;
        volatile BorderPainter painter = new BorderPainter();
        volatile LookPainter colours = new LookPainter();
        volatile Object render;
        volatile int width, height;
        volatile boolean hdr, hdrPq;
        private Size sessionSize;
        private volatile CaptureResult latest;
        private Object engine;
        private boolean tapping;

        Border(Api api, Object manager, Object controller) {
            this.api = api;
            this.manager = manager;
            this.controller = controller;
            this.metadataTap = Proxy.newProxyInstance(api.addition.getClassLoader(), new Class<?>[]{api.metadataListener},
                    (proxy, m, args) -> {
                        if (m.getDeclaringClass() == Object.class) return identity(proxy, m, args);
                        if ("onMetadataCallback".equals(m.getName()) && args != null && args.length > 1) {
                            latest = (CaptureResult) args[1];
                        }
                        return empty(m.getReturnType());
                    });
        }

        Object asAddition() {
            return Proxy.newProxyInstance(api.addition.getClassLoader(), new Class<?>[]{api.addition}, this);
        }

        private static Object identity(Object proxy, Method m, Object[] args) {
            switch (m.getName()) {
                case "equals": return proxy == args[0];
                case "hashCode": return System.identityHashCode(proxy);
                default: return "X300FilmBorder@" + Integer.toHexString(System.identityHashCode(proxy));
            }
        }

        private static Object empty(Class<?> type) {
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            if (type == float.class) return 0f;
            return null;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] args) {
            if (m.getDeclaringClass() == Object.class) return identity(proxy, m, args);
            switch (m.getName()) {
                case "get": return args[1];
                case "getAdditionInnerManager": return api.managerApi.isInstance(manager) ? manager : null;
                case "handleAdditionCommand":
                case "handleModuleEvent":
                case "onStatePrepareRecording":
                case "onStateRecordingStopping":
                case "exit": break;
                default: return empty(m.getReturnType());
            }
            StockRoute.suspend();
            try {
                switch (m.getName()) {
                    case "handleAdditionCommand": command((Object[]) args[0]); break;
                    case "handleModuleEvent": moduleEvent(args[0]); break;
                    case "onStatePrepareRecording":
                        VideoPipelineSession.setRecording(true);
                        rewind();
                        tapMetadata(true);
                        break;
                    case "onStateRecordingStopping":
                        VideoPipelineSession.setRecording(false);
                        rewind();
                        break;
                    default:
                        tapMetadata(false);
                        VideoPipelineSession.resetAll(this);
                        releaseEngine();
                }
            } catch (Throwable t) {
                Trace.w("film border: " + m.getName() + " failed", t);
            } finally {
                StockRoute.leave();
            }
            return empty(m.getReturnType());
        }

        private Object settings() {
            return call(controller, "getSettingManager");
        }

        private boolean depends(String question) {
            return Boolean.TRUE.equals(call(call(settings(), "getDependManager"), question));
        }

        private Object addition(String name) {
            return call(manager, "getAddition", constant(api.names, name));
        }

        private void command(Object[] args) throws Exception {
            if (args == null || args.length < 2 || !(args[0] instanceof Enum)) return;
            String name = ((Enum<?>) args[0]).name();
            if ("createSession".equals(name)) createSession(args[1]);
            else if ("capture".equals(name)) capture(args[1]);
        }

        private synchronized void createSession(Object session) throws Exception {
            releaseEngine();
            VideoPipelineSession.setEngineFailed(false);
            VideoPipelineSession.setRecording(false);
            boolean bars = depends("isFilmWatermarkOn");
            boolean canDirect = !bars && api.recordSurface.get(session) != null;
            AppLook look = AppLook.current(settings());
            VideoPipelineSession.setLook(look);
            if (!bars && (look == null || !canDirect)) {
                VideoPipelineSession.enterDirect(canDirect);
                Trace.i("film border: session " + api.recordSize.get(session) + " left direct, look="
                        + AppLook.selected(settings()) + " direct=" + canDirect);
                return;
            }
            VideoPipelineSession.setEngineFailed(true);
            Size size = (Size) api.recordSize.get(session);
            boolean dolby = depends("isDolbyHdrOpen");
            boolean hdr10p = depends("isHdrTenPlusOpen");
            hdr = dolby || hdr10p;
            hdrPq = hdr10p && !dolby;
            painter = new BorderPainter();
            colours = new LookPainter();
            sessionSize = size;
            Object next = api.engine.newInstance(call(controller, "getContext"));
            render = api.engineRender.get(next);
            VideoPipelineSession.attachEngine(this, bars);
            try {
                String modeName = !hdr ? "SDR_8BIT" : (hdrPq ? "HDR_10BIT_BT2020_PQ" : "HDR_10BIT_BT2020_HLG");
                Surface input = (Surface) api.prepare.invoke(next, size.getWidth(), size.getHeight(),
                        constant(api.colorMode, modeName));
                if (input == null) throw new IllegalStateException("engine gave no input surface");
                api.recordSurface.set(session, input);
                engine = next;
            } finally {
                if (engine == null) {
                    VideoPipelineSession.detachEngine(this);
                    render = null;
                    api.release.invoke(next);
                }
            }
            VideoPipelineSession.setEngineFailed(false);
            // 挂载引擎后即预热 metadata 监听，避免开录瞬间抓拍时 CaptureResult 为空导致缺失 EXIF。
            tapMetadata(true);
            Trace.i("film border: session " + size + " bars=" + bars + " hdr=" + hdr
                    + (hdrPq ? "(PQ)" : hdr ? "(HLG)" : "") + " look=" + look);
        }

        private synchronized void rewind() throws Exception {
            if (engine != null) api.reset.invoke(engine);
        }

        private synchronized void releaseEngine() throws Exception {
            tapMetadata(false);
            Object old = engine;
            engine = null;
            render = null;
            VideoPipelineSession.detachEngine(this);
            if (old != null) api.release.invoke(old);
        }

        private void moduleEvent(Object event) throws Exception {
            Object type = call(event, api.sg.eventTypeMethodName);
            if (!(type instanceof Enum)
                    || !"EVENT_MODULE_MEDIA_ENCODER_PREPARED_COMPLETE".equals(((Enum<?>) type).name())) return;
            boolean bars = depends("isFilmWatermarkOn");
            if (bars || engine != null) startRecording((Surface) call(event, api.sg.eventArgMethodName, 0), bars);
        }

        private synchronized void startRecording(Surface encoder, boolean bars) throws Exception {
            if (engine == null || encoder == null) {
                Trace.w("film border: encoder ready but engine=" + engine + " surface=" + encoder);
                return;
            }
            Object settings = settings();
            Size size = bars ? (Size) call(call(settings, "getSettingCharacteristics"), "getPictureSize") : sessionSize;
            int width = size.getWidth(), bar = bars ? (Integer) api.borderWidth.invoke(null, width) : 0;
            int height = size.getHeight() + 2 * bar;
            int held = heldAngle();
            this.width = width;
            this.height = height;
            VideoPipelineSession.setLook(AppLook.current(settings));
            Bitmap bottom = !bars ? null
                    : BorderPainter.bottomBar(text("Left"), text("Center"), text("Right"), modelText(settings), width, bar);
            painter.configure(bottom, width, height, bar, held == 90 || held == 180, hdr ? 0.75f : 1f);

            float[] picture = new float[16], output = new float[16];
            Matrix.setIdentityM(output, 0);
            Matrix.setIdentityM(picture, 0);
            Matrix.translateM(picture, 0, 0.5f, 0.5f, 0);
            Matrix.scaleM(picture, 0, 1, -height / (float) size.getHeight(), 1);
            Matrix.translateM(picture, 0, -0.5f, -0.5f, 0);

            Object config = api.configBuilder.getConstructor().newInstance();
            call(config, "setOutputSurface", encoder);
            call(config, "setOutputSize", width, height);
            api.configBuilder.getMethod("setEffect", android.content.res.AssetManager.class, String.class, api.effectType)
                    .invoke(config, null, "x300-film-border", constant(api.effectType, "THEME"));
            call(config, "setVideoViewportRect", new RectF(0, bar, width, height - bar));
            call(config, "setTransformMatrix", (Object) picture);
            call(config, "setOutputMatrix", (Object) output);
            call(config, "setUseHdrColorSpace", hdr);
            api.start.invoke(engine, call(config, "build"));
            Trace.i("film border: recording " + width + "x" + height + " bar=" + bar + " held=" + held
                    + " look=" + VideoPipelineSession.look());
        }

        private int heldAngle() {
            try {
                Object angle = call(addition("ImageRotationAddition"), "get",
                        constant(api.rotationGet, "getDeviceOrientation"), 0);
                if (angle instanceof Integer) return (Integer) angle;
            } catch (Throwable ignored) {}
            return deviceAngle();
        }

        private int imageRotationAngle() {
            try {
                Object angle = call(addition("ImageRotationAddition"), "get",
                        constant(api.rotationGet, "getImageRotation"), 0);
                if (angle instanceof Integer) return (Integer) angle;
            } catch (Throwable ignored) {}
            // 后置传感器默认顺时针 90°
            return (90 + deviceAngle()) % 360;
        }

        private int deviceAngle() {
            return (Integer) call(XposedHelpers.callStaticMethod(api.orientationManager, "instance"), "getDeviceOrientation");
        }

        private Bitmap text(String side) {
            try {
                Method get = api.addition.getMethod("get", Object.class, Object.class, Object[].class);
                return (Bitmap) get.invoke(addition("WatermarkAddition"),
                        constant(api.watermarkGet, "getVideoBorderBottom" + side + "Bitmap"), null,
                        new Object[]{constant(api.recordType, "NORMAL_RECORDER")});
            } catch (Throwable t) {
                Trace.w("film border: no " + side + " text: " + t);
                return null;
            }
        }

        private String modelText(Object settings) {
            try {
                Object front = call(call(settings, "getCurrentCameraId"), "isFront");
                return (String) call(XposedHelpers.callStaticMethod(api.utils, "generateLogoText", front), "getFullName");
            } catch (Throwable t) {
                return null;
            }
        }

        private void tapMetadata(boolean on) throws Exception {
            if (on == tapping || (on && engine == null && !depends("isFilmWatermarkOn"))) return;
            Object post = addition("PostDataAddition");
            if (post == null) return;
            call(post, on ? "addListener" : "removeListener", metadataTap);
            tapping = on;
            if (!on) latest = null;
        }

        private synchronized void capture(final Object request) throws Exception {
            if (engine == null && !depends("isFilmWatermarkOn")) return;
            final Object bundle = request.getClass().getMethod("getStorageBundle").invoke(request);
            if (bundle == null) return;
            if (engine == null) {
                giveUp(bundle, "no engine");
                return;
            }
            CaptureResult meta = latest;
            if (meta != null) {
                call(bundle, api.sg.bundleSetCaptureResult, meta);
                if (api.sg.hasSensorTs) {
                    Long ts = meta.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (ts != null) call(bundle, api.sg.bundleSetSensorTs, ts.longValue());
                }
            }
            // 读取相机为当前竖/横拍计算好的图像旋正角（Portrait=90, Landscape=0/180, UpsideDown=270）
            int rot = imageRotationAngle();
            if (api.sg.hasGetOrientation) {
                try {
                    Object existing = call(bundle, api.sg.bundleGetOrientation);
                    if (existing instanceof Integer) rot = (Integer) existing;
                } catch (Throwable ignored) {}
            }
            final int rotation = BorderPainter.normalizeRotation(rot);
            final boolean isPq = this.hdrPq;
            call(bundle, api.sg.bundleSetImageType, constant(api.imageType, "BITMAP"));
            // 抓拍像素将直接旋正为直立 sRGB，显式清零 P3 ICC 避免相册过饱和偏色。
            if (api.sg.hasP3Flag) call(bundle, api.sg.bundleSetP3Flag, 0);
            call(bundle, api.sg.bundleSetOrientation, 0);

            Object listener = Proxy.newProxyInstance(api.addition.getClassLoader(), new Class<?>[]{api.captureListener},
                    (proxy, m, args) -> {
                        if (m.getDeclaringClass() == Object.class) return identity(proxy, m, args);
                        try {
                            if ("onCaptureResult".equals(m.getName())) save(request, bundle, args[0], rotation, isPq);
                            else giveUp(bundle, String.valueOf(args[1]));
                        } catch (Throwable t) {
                            Trace.w("film border: snapshot failed", t);
                            giveUp(bundle, t.toString());
                        }
                        return null;
                    });
            Handler saver = (Handler) XposedHelpers.callStaticMethod(api.threads, "imageSaveHandler");
            api.takePicture.invoke(engine, (Long) call(bundle, api.sg.bundleGetTimestamp), saver, listener);
        }

        private void save(Object request, Object bundle, Object frame, int rotation, boolean pq) {
            boolean tenBit = "RGBA_1010102".equals(String.valueOf(XposedHelpers.getObjectField(frame, "format")));
            Bitmap picture = BorderPainter.snapshot((byte[]) XposedHelpers.getObjectField(frame, "data"),
                    (Integer) XposedHelpers.getObjectField(frame, "width"),
                    (Integer) XposedHelpers.getObjectField(frame, "height"), tenBit, pq, rotation);
            call(bundle, api.sg.bundleSetBitmap, picture);
            call(call(controller, "getISaveManager"), "enqueueNonVifSavingRequest", request);
        }

        private void giveUp(Object bundle, String why) {
            Trace.w("film border: snapshot dropped: " + why);
            call(call(controller, "getISaveManager"), "removePhotoSavingRequest",
                    (Long) call(bundle, api.sg.bundleGetRequestId));
        }
    }
}
