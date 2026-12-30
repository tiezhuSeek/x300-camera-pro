package io.github.z905888415_beep.x300camerapro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 全屏深海蓝黑极光光学背景。
 * v2.7.0 优化：预建 3 个焦散 RadialGradient 并通过 Matrix 平移实现 onDraw 零分配；
 * 呼吸动效限频 20fps 并在窗口不可见/失焦/分离时自动暂停释放，大幅降低静止待机耗电。
 */
final class LiquidBackdropView extends View {
    private static final long FRAME_INTERVAL_MS = 50L;

    private final Bitmap aurora;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final Rect dst = new Rect();
    private final Matrix shaderMatrix = new Matrix();
    private final RadialGradient[] pools = new RadialGradient[3];
    private final float[] poolRadii = new float[3];

    private ValueAnimator breathe;
    private float phase;
    private float scrollShift;
    private long lastDrawMs;
    private boolean windowVisible = true;

    LiquidBackdropView(Context ctx) {
        super(ctx);
        aurora = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.bg_liquid_aurora);
        if (aurora != null) src.set(0, 0, aurora.getWidth(), aurora.getHeight());
        paint.setAlpha(220);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setScrollShift(int scrollY) {
        float next = Math.max(-140f, Math.min(140f, -scrollY * 0.08f));
        if (Math.abs(next - scrollShift) < 0.8f) return;
        scrollShift = next;
        invalidate();
    }

    private void syncAnimator() {
        boolean shouldRun = isAttachedToWindow() && windowVisible && getVisibility() == VISIBLE
                && ValueAnimator.areAnimatorsEnabled();
        if (shouldRun) {
            if (breathe == null) {
                breathe = ValueAnimator.ofFloat(phase, phase + (float) (Math.PI * 2)).setDuration(14000);
                breathe.setRepeatCount(ValueAnimator.INFINITE);
                breathe.setInterpolator(new LinearInterpolator());
                breathe.addUpdateListener(a -> {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastDrawMs < FRAME_INTERVAL_MS) return;
                    lastDrawMs = now;
                    phase = (Float) a.getAnimatedValue();
                    invalidate();
                });
                breathe.start();
            } else if (breathe.isPaused()) {
                breathe.resume();
            }
        } else if (breathe != null) {
            if (!isAttachedToWindow()) {
                breathe.cancel();
                breathe = null;
            } else if (!breathe.isPaused()) {
                breathe.pause();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (breathe != null) {
            breathe.cancel();
            breathe = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = (visibility == VISIBLE);
        syncAnimator();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        int[] colors = {0x3D2AD8FF, 0x381D52FF, 0x344B2BD6};
        float[] factors = {0.62f, 0.72f, 0.64f};
        for (int i = 0; i < 3; i++) {
            poolRadii[i] = Math.max(1f, w * factors[i]);
            pools[i] = new RadialGradient(0f, 0f, poolRadii[i],
                    new int[]{colors[i], colors[i] & 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        canvas.drawColor(0xFF040814);
        if (aurora != null && w > 0 && h > 0) {
            float scale = Math.max(w / (float) aurora.getWidth(), h / (float) aurora.getHeight()) * 1.06f;
            float sw = aurora.getWidth() * scale, sh = aurora.getHeight() * scale;
            float left = (w - sw) / 2f;
            float top = (h - sh) / 2f + scrollShift * 0.45f;
            dst.set(Math.round(left), Math.round(top), Math.round(left + sw), Math.round(top + sh));
            canvas.drawBitmap(aurora, src, dst, paint);
        }

        float dx1 = (float) Math.sin(phase) * w * 0.06f;
        float dy1 = (float) Math.cos(phase * 0.8f) * h * 0.025f + scrollShift;
        drawPool(canvas, 0, w * 0.84f + dx1, h * 0.14f + dy1);

        float dx2 = (float) Math.cos(phase * 0.9f) * w * 0.07f;
        float dy2 = (float) Math.sin(phase * 0.7f) * h * 0.03f - scrollShift * 0.6f;
        drawPool(canvas, 1, w * 0.16f + dx2, h * 0.48f + dy2);

        float dx3 = (float) Math.sin(phase * 1.1f) * w * 0.05f;
        drawPool(canvas, 2, w * 0.56f + dx3, h * 0.88f + scrollShift * 0.4f);
    }

    private void drawPool(Canvas canvas, int idx, float cx, float cy) {
        RadialGradient g = pools[idx];
        if (g == null) return;
        shaderMatrix.setTranslate(cx, cy);
        g.setLocalMatrix(shaderMatrix);
        orbPaint.setShader(g);
        canvas.drawCircle(cx, cy, poolRadii[idx], orbPaint);
    }
}
