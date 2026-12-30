package io.github.z905888415_beep.x300camerapro;

/**
 * 4K App GL 录像管线的单一状态事实源，集中管理会话挂载/卸载、录像中状态与当前生效 LUT，
 * 消除跨类分散静态字段带来的切回鲜明粘连与抓拍门控竞态。
 */
final class VideoPipelineSession {
    enum Mode {
        /** 编码器直连硬件管线（无 LUT 且无电影边框）。 */
        DIRECT,
        /** 仅通过引擎做 4K App GL LUT 着色（无电影边框）。 */
        ENGINE_LUT,
        /** 电影风格边框模式（带上下黑边与文字，可选叠加 LUT）。 */
        ENGINE_BORDER
    }

    private static volatile Mode mode = Mode.DIRECT;
    private static volatile AppLook activeLook;
    private static volatile Object activeBorder;
    private static volatile boolean directCapable;
    private static volatile boolean recording;
    private static volatile boolean engineFailed;

    private VideoPipelineSession() {}

    static Mode mode() {
        return mode;
    }

    static AppLook look() {
        return activeLook;
    }

    static void setLook(AppLook look) {
        activeLook = look;
    }

    static Object activeBorder() {
        return activeBorder;
    }

    static boolean isEngineAttached() {
        return activeBorder != null;
    }

    static boolean isEngineFailed() {
        return engineFailed;
    }

    static void setEngineFailed(boolean failed) {
        engineFailed = failed;
    }

    static boolean isRecording() {
        return recording;
    }

    static void setRecording(boolean on) {
        recording = on;
    }

    /** 记录会话留在直连模式（未接入 PAGBorderWatermarkEffectEngine）。 */
    static void enterDirect(boolean canConnectLater) {
        activeBorder = null;
        mode = Mode.DIRECT;
        directCapable = canConnectLater;
        recording = false;
        engineFailed = false;
    }

    /** 记录会话已接入 PAGBorderWatermarkEffectEngine。 */
    static void attachEngine(Object border, boolean bars) {
        activeBorder = border;
        mode = bars ? Mode.ENGINE_BORDER : Mode.ENGINE_LUT;
        directCapable = !bars;
        engineFailed = false;
    }

    /** 引擎释放或退出录像模式时清理归属。 */
    static void detachEngine(Object border) {
        if (activeBorder == border) {
            activeBorder = null;
            mode = Mode.DIRECT;
        }
    }

    static void resetAll(Object border) {
        recording = false;
        directCapable = false;
        detachEngine(border);
    }

    /** 当前直连编码器，需要重建会话接入 4K App GL 引擎以应用录像 LUT。 */
    static boolean needsConnect(boolean wantLook) {
        return wantLook && mode == Mode.DIRECT && directCapable && activeBorder == null && !recording;
    }

    /** 当前仅因 LUT 挂载引擎，用户切回「鲜明」且未开电影边框时重建会话恢复直连编码器。 */
    static boolean needsDisconnect(boolean wantLook, boolean bars) {
        return !wantLook && !bars && mode == Mode.ENGINE_LUT && activeBorder != null && !recording;
    }

    /** 录像中抓拍是否需要经由引擎取帧（电影边框或 LUT 生效时走引擎，否则归还原厂硬件抓拍）。 */
    static boolean shouldCaptureFromEngine() {
        if (activeBorder == null) return false;
        return mode == Mode.ENGINE_BORDER || activeLook != null;
    }
}
