package io.github.z905888415_beep.x300camerapro;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.opengl.GLES20;
import android.opengl.GLUtils;

/**
 * 在编码器画面的上下留黑处画电影边框，并负责录像中抓拍像素的翻转、旋正与 HDR->sRGB 映射。
 * v2.7.0 优化：
 * - draw() 复用 GlState 并缓存 Uniform/Attrib 句柄，热路径零分配；
 * - configure() 安全回收被覆盖的旧 pending Bitmap；
 * - snapshot() 改为单遍逐行写入（消除 33MB int[] 内存尖峰），同步完成 0/90/180/270° 旋正，
 *   并内置静态单例 HLG/PQ 双曲线查找表（热循环零 Math.exp）。
 */
final class BorderPainter {
    private static final String VERTEX = "attribute vec4 aPos;varying vec2 vUv;"
            + "void main(){gl_Position=vec4(aPos.xy,0.0,1.0);vUv=aPos.zw;}";
    private static final String FRAGMENT = "precision highp float;uniform sampler2D uTex;uniform float uGain;"
            + "varying vec2 vUv;void main(){gl_FragColor=vec4(texture2D(uTex,vUv).rgb*uGain,1.0);}";
    // x, y, u, v. The first strip reads upright; the second is turned by 180 degrees.
    private static final float[] QUADS = {
        -1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0,
        -1, -1, 1, 0, 1, -1, 0, 0, -1, 1, 1, 1, 1, 1, 0, 1
    };

    private final GlState glState = new GlState();
    private Bitmap pending;
    private int width, height, bar;
    private boolean turned;
    private float gain = 1f;
    private int program, texture, buffer;
    private int aPosLoc = -1, uTexLoc = -1, uGainLoc = -1;
    private boolean broken;

    /** 新一段录像开始时调用。turned 表示手机反向横拿，成片会被播放器转 180°，所以边框要先反着画。 */
    synchronized void configure(Bitmap bottom, int width, int height, int bar, boolean turned, float gain) {
        if (this.pending != null && this.pending != bottom && !this.pending.isRecycled()) {
            this.pending.recycle();
        }
        this.pending = bottom;
        this.width = width;
        this.height = height;
        this.bar = bar;
        this.turned = turned;
        this.gain = gain;
    }

    synchronized void draw() {
        if (broken || bar <= 0 || width <= 0) return;
        boolean checkError = false;
        glState.save(true);
        try {
            if (program == 0) {
                program = GlState.program(VERTEX, FRAGMENT);
                buffer = GlState.vertices(QUADS);
                aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
                uTexLoc = GLES20.glGetUniformLocation(program, "uTex");
                uGainLoc = GLES20.glGetUniformLocation(program, "uGain");
                checkError = true;
            }
            if (upload()) checkError = true;

            GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glScissor(0, 0, width, bar);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glScissor(0, height - bar, width, bar);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);

            if (texture != 0) {
                GLES20.glDisable(GLES20.GL_BLEND);
                // Row 0 of the default framebuffer is the bottom line of the picture.
                GLES20.glViewport(0, turned ? height - bar : 0, width, bar);
                GLES20.glUseProgram(program);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
                GLES20.glUniform1i(uTexLoc, 0);
                GLES20.glUniform1f(uGainLoc, gain);
                GlState.quad(aPosLoc, buffer, turned ? 4 : 0);
            }
        } catch (RuntimeException e) {
            broken = true;
            checkError = true;
            Trace.w("film border: drawing disabled: " + e);
        } finally {
            glState.restore("film border", true, checkError);
        }
    }

    private boolean upload() {
        Bitmap next = pending;
        if (next == null) return false;
        pending = null;
        if (next.isRecycled()) return false;
        if (texture == 0) texture = GlState.texture();
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, next, 0);
        next.recycle();
        return true;
    }

    /** 把相机排好的左、中、右三块文字合成一条黑底横条；太高或太宽时整体缩小。都没有时居中写 fallback。 */
    static Bitmap bottomBar(Bitmap left, Bitmap center, Bitmap right, String fallback, int width, int bar) {
        Bitmap out = Bitmap.createBitmap(width, bar, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.BLACK);
        Bitmap[] parts = {usable(left), usable(center), usable(right)};
        int total = 0, tallest = 0;
        for (Bitmap part : parts) {
            if (part == null) continue;
            total += part.getWidth();
            tallest = Math.max(tallest, part.getHeight());
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (total == 0) {
            if (fallback != null) {
                paint.setColor(Color.WHITE);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(bar * 0.36f);
                canvas.drawText(fallback, width / 2f, bar / 2f - (paint.ascent() + paint.descent()) / 2f, paint);
            }
            return out;
        }
        float scale = Math.min(1f, Math.min(bar / (float) tallest, width / (float) total));
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] == null) continue;
            float w = parts[i].getWidth() * scale, h = parts[i].getHeight() * scale;
            float x = i == 0 ? 0 : i == 1 ? (width - w) / 2f : width - w;
            float y = (bar - h) / 2f;
            canvas.drawBitmap(parts[i], null, new RectF(x, y, x + w, y + h), paint);
        }
        return out;
    }

    private static Bitmap usable(Bitmap b) {
        if (b == null || b.isRecycled() || b.getWidth() <= 0 || b.getHeight() <= 0) return null;
        return b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b;
    }

    /** 规范化旋转角度至 {0, 90, 180, 270}。 */
    static int normalizeRotation(int deg) {
        int r = ((deg % 360) + 360) % 360;
        if (r == 90 || r == 180 || r == 270) return r;
        return 0;
    }

    /**
     * glReadPixels（自下而上）单遍逐行转为已旋正的 sRGB ARGB_8888 Bitmap：
     * - 仅分配单行 int[outW] 缓冲（4K 下 15KB，避免旧版 33MB 整帧数组峰值）；
     * - 同步完成 0°/90°/180°/270° 顺时针旋转，匹配相机对 ImageType.BITMAP 的零方向约定；
     * - 10-bit HDR（HLG / PQ）使用静态预计算查找表映射到 sRGB，循环内零 Math.exp。
     */
    static Bitmap snapshot(byte[] data, int width, int height, boolean hdrTenBit, boolean pq, int rotationDeg) {
        int rot = normalizeRotation(rotationDeg);
        boolean swap = rot == 90 || rot == 270;
        int outW = swap ? height : width;
        int outH = swap ? width : height;
        Bitmap picture = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        int[] row = new int[outW];
        for (int dy = 0; dy < outH; dy++) {
            renderRow(data, width, height, rot, hdrTenBit, pq, dy, row);
            picture.setPixels(row, 0, outW, 0, dy, outW, 1);
        }
        return picture;
    }

    /** 纯 Java 单行像素映射（供单元测试在桌面 JVM 直接验证旋转与色调映射）。 */
    static void renderRow(byte[] data, int width, int height, int rot, boolean hdrTenBit, boolean pq, int dy, int[] row) {
        Tone tone = hdrTenBit ? Tone.INSTANCE : null;
        if (rot == 0) {
            int in = (height - 1 - dy) * width * 4;
            for (int dx = 0; dx < width; dx++, in += 4) {
                row[dx] = unpack(data, in, tone, pq);
            }
        } else if (rot == 180) {
            int in = (dy * width + (width - 1)) * 4;
            for (int dx = 0; dx < width; dx++, in -= 4) {
                row[dx] = unpack(data, in, tone, pq);
            }
        } else if (rot == 90) {
            int colOff = dy * 4;
            int stride = width * 4;
            int in = colOff;
            for (int dx = 0; dx < height; dx++, in += stride) {
                row[dx] = unpack(data, in, tone, pq);
            }
        } else { // 270
            int colOff = (width - 1 - dy) * 4;
            int stride = width * 4;
            int in = (height - 1) * stride + colOff;
            for (int dx = 0; dx < height; dx++, in -= stride) {
                row[dx] = unpack(data, in, tone, pq);
            }
        }
    }

    private static int unpack(byte[] data, int in, Tone tone, boolean pq) {
        int r = data[in] & 255, g = data[in + 1] & 255, b = data[in + 2] & 255;
        if (tone == null) return 0xff000000 | (r << 16) | (g << 8) | b;
        int packed = r | (g << 8) | (b << 16) | ((data[in + 3] & 255) << 24);
        return pq ? tone.mapPq(packed) : tone.mapHlg(packed);
    }

    /**
     * BT.2020 10-bit (HLG / ST-2084 PQ) -> sRGB 静态单例查表器。
     * 低亮度 [0, 0.8] 4096 阶高精度查表，高光 (0.8, 4.0] 2048 阶预烘焙平滑滚降查表，热循环零 Math.exp/Math.pow。
     */
    static final class Tone {
        static final Tone INSTANCE = new Tone();
        private static final float KNEE = 0.8f;
        private static final float MAX_LINEAR = 4.0f;
        private static final int LOW_SIZE = 4096;
        private static final int HIGH_SIZE = 2048;

        private final float[] hlgLinear = new float[1024];
        private final float[] pqLinear = new float[1024];
        private final int[] srgbLow = new int[LOW_SIZE];
        private final int[] srgbHigh = new int[HIGH_SIZE];

        private Tone() {
            // HLG OETF^-1, normalized so 75% signal (reference white) = 1.0
            for (int i = 0; i < 1024; i++) {
                double v = i / 1023.0;
                double l = v <= 0.5 ? v * v / 3.0
                        : (Math.exp((v - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
                hlgLinear[i] = (float) (l / 0.26496256);
            }
            // ST 2084 PQ EOTF, normalized so 203 nits (BT.2408 diffuse white) = 1.0
            final double m1 = 2610.0 / 16384.0;
            final double m2 = 2523.0 / 32.0;
            final double c1 = 3424.0 / 4096.0;
            final double c2 = 2413.0 / 128.0;
            final double c3 = 2392.0 / 128.0;
            for (int i = 0; i < 1024; i++) {
                double v = i / 1023.0;
                double vp = Math.pow(v, 1.0 / m2);
                double num = Math.max(0.0, vp - c1);
                double den = c2 - c3 * vp;
                double nits = den > 0.0 ? 10000.0 * Math.pow(num / den, 1.0 / m1) : 10000.0;
                pqLinear[i] = (float) (nits / 203.0);
            }
            for (int i = 0; i < LOW_SIZE; i++) {
                double v = (i / (double) (LOW_SIZE - 1)) * KNEE;
                srgbLow[i] = toSrgbByte(v);
            }
            for (int i = 0; i < HIGH_SIZE; i++) {
                double v = KNEE + (i / (double) (HIGH_SIZE - 1)) * (MAX_LINEAR - KNEE);
                double rolled = KNEE + (1.0 - KNEE) * (1.0 - Math.exp((KNEE - v) / (1.0 - KNEE)));
                srgbHigh[i] = toSrgbByte(rolled);
            }
        }

        private static int toSrgbByte(double v) {
            if (v <= 0.0) return 0;
            if (v >= 1.0) return 255;
            double s = v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1.0 / 2.4) - 0.055;
            int out = (int) Math.round(s * 255.0);
            return Math.max(0, Math.min(255, out));
        }

        int out(float v) {
            if (v <= 0f) return 0;
            if (v <= KNEE) {
                return srgbLow[(int) (v * ((LOW_SIZE - 1) / KNEE) + 0.5f)];
            }
            if (v >= MAX_LINEAR) return 255;
            return srgbHigh[(int) ((v - KNEE) * ((HIGH_SIZE - 1) / (MAX_LINEAR - KNEE)) + 0.5f)];
        }

        int mapHlg(int rgba1010102) {
            return mapWith(rgba1010102, hlgLinear);
        }

        int mapPq(int rgba1010102) {
            return mapWith(rgba1010102, pqLinear);
        }

        private int mapWith(int rgba1010102, float[] curve) {
            float r = curve[rgba1010102 & 1023];
            float g = curve[(rgba1010102 >>> 10) & 1023];
            float b = curve[(rgba1010102 >>> 20) & 1023];
            return 0xff000000
                    | (out(1.6605f * r - 0.5876f * g - 0.0728f * b) << 16)
                    | (out(-0.1246f * r + 1.1329f * g - 0.0083f * b) << 8)
                    | out(-0.0182f * r - 0.1006f * g + 1.1187f * b);
        }
    }
}
