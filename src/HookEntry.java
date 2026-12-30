package io.github.z905888415_beep.x300camerapro;

import android.os.Build;
import android.util.Log;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.File;
import static io.github.z905888415_beep.x300camerapro.Options.*;

public final class HookEntry implements IXposedHookLoadPackage {
    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!CAM.equals(p.packageName) || !CAM.equals(p.processName)) return;
        try {
            ClassLoader c = p.classLoader;
            if (Cam.featureConfig(c) == null) {
                Log.w(TAG, "FeatureConfig.instance unavailable; unchanged");
                return;
            }
            HealthReport.reset();
            XSharedPreferences prefs = new XSharedPreferences("io.github.z905888415_beep.x300camerapro", PREF);
            prefs.reload();
            String value = prefs.getString(KEY, null);
            String model = cleanModel(prefs.getString(MODEL_KEY, ""));
            final int b;
            final String effective;
            final String cfgState;
            if (value == null) {
                boolean fileExists = false;
                try {
                    File f = prefs.getFile();
                    fileExists = f != null && f.exists();
                } catch (Throwable ignored) {}
                b = RECOMMENDED;
                effective = "default:" + RECOMMENDED;
                cfgState = fileExists ? "emptyFallback" : "default";
            } else if (!value.matches(VALUE_PATTERN)) {
                Log.w(TAG, "invalid shared preference=" + value + "; using stock");
                return;
            } else {
                b = bits(value);
                effective = value;
                cfgState = "saved";
            }
            try { Trace.install(c); } catch (Throwable t) { Log.w(TAG, "file log unavailable", t); }
            HealthReport.put("cfg", cfgState);
            HealthReport.put("dev", Build.DEVICE);
            Trace.i("CONFIG " + effective + " source=LSPosed device=" + Build.DEVICE + " v2.7.0");
            if (b == 0 && model.isEmpty()) {
                HealthReport.put("mode", "stock");
                HealthReport.emit();
                Log.i(TAG, "STOCK no hooks");
                return;
            }

            // Tier A：零混淆依赖，动态挂载当前机型的 FeatureConfig 实例
            try { ModelNameFix.install(c, model); } catch (Throwable t) { Log.w(TAG, "model text skipped", t); }
            try { ProFix.install(c, (b & PRO_VIDEO) != 0, (b & HUMAN) != 0); } catch (Throwable t) { Log.w(TAG, "pro skipped", t); }
            try { FilterFix.install(c, (b & PHOTO_ULTRA) != 0, (b & PHOTO_CLASSIC) != 0); } catch (Throwable t) { Log.w(TAG, "filter skipped", t); }
            try { StyleFix.install(c, (b & PORTRAIT_S60) != 0); } catch (Throwable t) { Log.w(TAG, "style skipped", t); }
            try { WatermarkFix.install(c, (b & WM_PRO) != 0, (b & WM_COLLAB) != 0, (b & WM_CAMPUS) != 0); } catch (Throwable t) { Log.w(TAG, "watermark skipped", t); }

            // Tier B：4K App GL 录像滤镜管线与电影风格（按 4 个能力子组独立校验与分级降级）
            boolean wantVideoPipeline = (b & (FILM_STYLE | VIDEO_LUT)) != 0;
            if (wantVideoPipeline) {
                ObfuscatedProfile obf = ObfuscatedProfile.resolve(c);
                if (obf.canRunVideoGlPipeline()) {
                    try { VideoStyleFix.install(c, (b & VIDEO_LUT) != 0); } catch (Throwable t) { Log.w(TAG, "video styles skipped", t); }
                    try { FilmStyleFix.install(c, obf, (b & FILM_STYLE) != 0); } catch (Throwable t) { Log.w(TAG, "film style skipped", t); }
                    try { FilmWatermarkFix.install(c, obf); } catch (Throwable t) { Log.w(TAG, "film border skipped", t); }
                    try { AppLook.install(c, obf); } catch (Throwable t) { Log.w(TAG, "looks skipped", t); }
                } else {
                    HealthReport.put("videoGl", "degraded");
                }
            }
            HealthReport.emit();
        } catch (Throwable t) {
            Log.w(TAG, "configuration failed; no further changes", t);
        }
    }
}
