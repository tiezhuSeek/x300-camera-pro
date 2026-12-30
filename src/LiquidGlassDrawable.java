package io.github.z905888415_beep.x300camerapro;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;

/**
 * 21ar/open-ui Liquid Glass 多层折射玻璃绘制器：
 * v2.7.0 优化：预建裁剪 Path 与单位波纹 RadialGradient（通过 Matrix 缩放平移 + Paint Alpha 渐变），
 * 实现 draw() 全程零堆分配，并支持 View 分离时 cancelAnimations()。
 */
final class LiquidGlassDrawable extends Drawable {
    private final float radius;
    private final float strokeWidth;
    private final int fillTop, fillMid, fillBottom;
    private final int rimTopLeft, rimMid, rimBottomRight;
    private final int sheenColor;
    private final boolean drawSheen;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulsePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF sheenRect = new RectF();
    private final Path clipPath = new Path();
    private final Matrix pulseMatrix = new Matrix();
    private RadialGradient unitPulse;

    private float cornerRadius;
    private ValueAnimator pulseAnim;
    private float pulseX, pulseY, pulseProgress;
    private boolean pulsing;

    LiquidGlassDrawable(float radius, float strokeWidth,
                        int fillTop, int fillMid, int fillBottom,
                        int rimTopLeft, int rimMid, int rimBottomRight,
                        int sheenColor) {
        this.radius = radius;
        this.strokeWidth = strokeWidth;
        this.fillTop = fillTop;
        this.fillMid = fillMid;
        this.fillBottom = fillBottom;
        this.rimTopLeft = rimTopLeft;
        this.rimMid = rimMid;
        this.rimBottomRight = rimBottomRight;
        this.sheenColor = sheenColor;
        this.drawSheen = (sheenColor >>> 24) > 0;
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(strokeWidth);
    }

    /** 触发液态玻璃点击光波（参考 1455614462）；系统关闭动画时自动跳过。 */
    void pulse(float x, float y) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        if (pulseAnim != null) pulseAnim.cancel();
        pulseX = x;
        pulseY = y;
        pulsing = true;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f).setDuration(420);
        pulseAnim.setInterpolator(new DecelerateInterpolator(2f));
        pulseAnim.addUpdateListener(a -> {
            pulseProgress = (Float) a.getAnimatedValue();
            if (pulseProgress >= 0.999f) pulsing = false;
            invalidateSelf();
        });
        pulseAnim.start();
    }

    void cancelAnimations() {
        if (pulseAnim != null) {
            pulseAnim.cancel();
            pulseAnim = null;
        }
        pulsing = false;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        super.onBoundsChange(b);
        float half = strokeWidth / 2f;
        rect.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
        cornerRadius = Math.min(radius, Math.min(rect.width(), rect.height()) / 2f);
        clipPath.reset();
        if (!rect.isEmpty()) {
            clipPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW);
        }
        sheenRect.set(rect.left + strokeWidth, rect.top + strokeWidth,
                rect.right - strokeWidth, rect.top + Math.min(rect.height() * 0.42f, radius * 1.4f));

        bodyPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                new int[]{fillTop, fillMid, fillBottom},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));

        rimPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                new int[]{rimTopLeft, rimMid, rimBottomRight},
                new float[]{0f, 0.46f, 1f},
                Shader.TileMode.CLAMP));

        if (drawSheen) {
            sheenPaint.setShader(new LinearGradient(
                    0f, sheenRect.top, 0f, sheenRect.bottom,
                    new int[]{sheenColor, 0x00FFFFFF},
                    null,
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas canvas) {
        if (rect.isEmpty()) return;
        float r = cornerRadius;
        canvas.drawRoundRect(rect, r, r, bodyPaint);

        if (drawSheen) {
            canvas.save();
            canvas.clipRect(sheenRect);
            canvas.drawRoundRect(rect, r, r, sheenPaint);
            canvas.restore();
        }

        if (pulsing) {
            if (unitPulse == null) {
                unitPulse = new RadialGradient(0f, 0f, 1f,
                        new int[]{0xFF68E8FF, 0x004CE1FF}, null, Shader.TileMode.CLAMP);
                pulsePaint.setShader(unitPulse);
            }
            float maxR = Math.max(rect.width(), rect.height()) * 0.85f;
            float cr = Math.max(1f, maxR * pulseProgress);
            int a = Math.round((1f - pulseProgress) * 95f);
            pulseMatrix.setScale(cr, cr);
            pulseMatrix.postTranslate(pulseX, pulseY);
            unitPulse.setLocalMatrix(pulseMatrix);
            pulsePaint.setAlpha(a);
            canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawCircle(pulseX, pulseY, cr, pulsePaint);
            canvas.restore();
        }

        canvas.drawRoundRect(rect, r, r, rimPaint);
    }

    @Override public void setAlpha(int alpha) { bodyPaint.setAlpha(alpha); rimPaint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter cf) { bodyPaint.setColorFilter(cf); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
