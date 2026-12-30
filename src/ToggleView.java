package io.github.z905888415_beep.x300camerapro;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.animation.OvershootInterpolator;
import android.widget.CompoundButton;

/**
 * Liquid Glass 胶囊开关（参考 21ar/open-ui 1455614462 & 1883681828）：
 * v2.7.0 优化：预建开/关静态轨道与描边 Shader（稳态零分配），滑块 RadialGradient 通过 Matrix 平移，
 * 并在 onDetachedFromWindow 取消动画避免泄漏。
 */
final class ToggleView extends CompoundButton {
    private static final ArgbEvaluator MIX = new ArgbEvaluator();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private final Matrix thumbMatrix = new Matrix();
    private final int width, height;
    private final float radius, thumbRadius;
    private final LinearGradient trackOff, trackOn, rimOff, rimOn;
    private final RadialGradient thumbShader;

    private LinearGradient trackMid, rimMid;
    private float cachedAt = -1f;
    private ValueAnimator slide;
    private float at;

    ToggleView(Kit kit) {
        super(kit.context);
        width = kit.px(R.dimen.toggle_width);
        height = kit.px(R.dimen.toggle_height);
        radius = height / 2f;
        thumbRadius = radius * 0.78f;

        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, kit.dp(1f)));
        float halfStroke = rim.getStrokeWidth() / 2f;
        track.set(halfStroke, halfStroke, width - halfStroke, height - halfStroke);

        trackOff = new LinearGradient(0, 0, width, height, 0x3614203B, 0x260A1328, Shader.TileMode.CLAMP);
        trackOn = new LinearGradient(0, 0, width, height, 0xFF1F66FF, 0xFF42E0FF, Shader.TileMode.CLAMP);
        rimOff = new LinearGradient(0, 0, width, height, 0x60FFFFFF, 0x366CE1FF, Shader.TileMode.CLAMP);
        rimOn = new LinearGradient(0, 0, width, height, 0xB8FFFFFF, 0xD876EEFF, Shader.TileMode.CLAMP);
        thumbShader = new RadialGradient(
                -thumbRadius * 0.32f, -thumbRadius * 0.34f, thumbRadius * 1.45f,
                new int[]{0xFFFFFFFF, 0xFFF2F8FF, 0xFFD9ECFF},
                new float[]{0f, 0.65f, 1f}, Shader.TileMode.CLAMP);
        thumbPaint.setColor(0xFFFFFFFF);
        thumbPaint.setShader(thumbShader);

        setBackground(null);
        setClickable(true);
        setFocusable(true);
    }

    @Override
    public void setChecked(boolean on) {
        boolean changed = on != isChecked();
        super.setChecked(on);
        if (!changed) return;
        if (slide != null) slide.cancel();
        float to = on ? 1f : 0f;
        if (!isAttachedToWindow() || !isShown() || !ValueAnimator.areAnimatorsEnabled()) {
            at = to;
            invalidate();
            return;
        }
        slide = ValueAnimator.ofFloat(at, to).setDuration(240);
        slide.setInterpolator(new OvershootInterpolator(1.1f));
        slide.addUpdateListener(a -> {
            at = Math.max(0f, Math.min(1f, (Float) a.getAnimatedValue()));
            invalidate();
        });
        slide.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (slide != null) {
            slide.cancel();
            slide = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (at <= 0.001f) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(trackOff);
            rim.setShader(rimOff);
        } else if (at >= 0.999f) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(trackOn);
            rim.setShader(rimOn);
        } else {
            if (Math.abs(at - cachedAt) > 0.005f || trackMid == null) {
                cachedAt = at;
                int left = (Integer) MIX.evaluate(at, 0x3614203B, 0xFF1F66FF);
                int right = (Integer) MIX.evaluate(at, 0x260A1328, 0xFF42E0FF);
                trackMid = new LinearGradient(0, 0, width, height, left, right, Shader.TileMode.CLAMP);
                int r1 = (Integer) MIX.evaluate(at, 0x60FFFFFF, 0xB8FFFFFF);
                int r2 = (Integer) MIX.evaluate(at, 0x366CE1FF, 0xD876EEFF);
                rimMid = new LinearGradient(0, 0, width, height, r1, r2, Shader.TileMode.CLAMP);
            }
            paint.setColor(0xFFFFFFFF);
            paint.setShader(trackMid);
            rim.setShader(rimMid);
        }
        canvas.drawRoundRect(track, radius, radius, paint);
        paint.setShader(null);
        canvas.drawRoundRect(track, radius, radius, rim);

        float cx = radius + at * (width - height);
        paint.setColor(0x52040A18);
        canvas.drawCircle(cx, radius + 1.5f, thumbRadius, paint);

        thumbMatrix.setTranslate(cx, radius);
        thumbShader.setLocalMatrix(thumbMatrix);
        canvas.drawCircle(cx, radius, thumbRadius, thumbPaint);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return android.widget.Switch.class.getName();
    }
}
