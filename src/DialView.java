package io.github.z905888415_beep.x300camerapro;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/**
 * Liquid Glass 光学镜头旋钮（参考 21ar/open-ui 1202096253）：
 * v2.7.0 优化：光晕与双角高光描边 Shader 构造期预建，onDraw 零堆分配；分离窗口时自动取消动画。
 */
final class DialView extends View {
    private static final int STEPS = 5;
    private static final float SWEEP = 270f;

    private final Kit kit;
    private final int max;
    private final float size, reach;
    private final int litColor, peakColor, offColor;
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Bitmap lens;
    private final Rect srcRect = new Rect();
    private final Rect dstRect = new Rect();
    private ValueAnimator turn;
    private float value;

    DialView(Kit kit, float size, int max) {
        super(kit.context);
        this.kit = kit;
        this.size = size;
        this.max = max;
        this.reach = size / 2f + kit.dp(22);
        this.litColor = kit.color(R.color.accent_cyan);
        this.peakColor = kit.color(R.color.text_1);
        this.offColor = kit.color(R.color.scale_off);
        this.lens = BitmapFactory.decodeResource(kit.context.getResources(), R.drawable.ic_liquid_lens);
        if (lens != null) srcRect.set(0, 0, lens.getWidth(), lens.getHeight());

        float r = size / 2f;
        int half = Math.round(r * 0.96f);
        dstRect.set(-half, -half, half, half);
        haloPaint.setStyle(Paint.Style.FILL);
        haloPaint.setShader(new RadialGradient(0, 0, r * 1.24f,
                new int[]{0x524CE1FF, 0x261B54FF, 0x00000000},
                new float[]{0.55f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(1.2f, kit.dp(1.2f)));
        rimPaint.setShader(new LinearGradient(-r, -r, r, r,
                new int[]{0xD8FFFFFF, 0x26FFFFFF, 0xB84CE1FF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void set(int next) {
        setContentDescription("已启用 " + next + " 项，共 " + max + " 项");
        if (turn != null) turn.cancel();
        if (!isShown() || !ValueAnimator.areAnimatorsEnabled()) {
            value = next;
            invalidate();
            return;
        }
        turn = ValueAnimator.ofFloat(value, next).setDuration(380);
        turn.setInterpolator(new OvershootInterpolator(0.9f));
        turn.addUpdateListener(a -> {
            value = (Float) a.getAnimatedValue();
            invalidate();
        });
        turn.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (turn != null) {
            turn.cancel();
            turn = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int side = (int) Math.ceil(reach * 2);
        setMeasuredDimension(side, side);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float c = getWidth() / 2f;
        float r = size / 2f;
        canvas.save();
        canvas.translate(c, c);

        canvas.drawCircle(0, 0, r * 1.24f, haloPaint);
        if (lens != null) {
            canvas.drawBitmap(lens, srcRect, dstRect, paint);
        }
        canvas.drawCircle(0, 0, r * 0.96f, rimPaint);

        int last = max * STEPS;
        float majorW = kit.dp(2.2f), minorW = kit.dp(1.5f);
        float from = -(r + kit.dp(9));
        float majorLen = kit.dp(9.5f), minorLen = kit.dp(5f);
        for (int i = 0; i <= last; i++) {
            boolean major = i % STEPS == 0;
            boolean lit = value > 0 && i <= value * STEPS + 0.01f;
            paint.setStrokeWidth(major ? majorW : minorW);
            paint.setColor(lit ? (major ? peakColor : litColor) : offColor);
            canvas.save();
            canvas.rotate(-SWEEP / 2f + SWEEP * i / last);
            canvas.drawLine(0, from, 0, from - (major ? majorLen : minorLen), paint);
            canvas.restore();
        }

        canvas.rotate(-SWEEP / 2f + SWEEP * value / max);
        paint.setStrokeWidth(size * 0.044f);
        paint.setColor(0x66040814);
        canvas.drawLine(kit.dp(0.8f), -size * 0.355f + kit.dp(1f), kit.dp(0.8f), -size * 0.25f + kit.dp(1f), paint);
        paint.setStrokeWidth(size * 0.032f);
        paint.setColor(0xFFF5FAFF);
        canvas.drawLine(0, -size * 0.355f, 0, -size * 0.25f, paint);
        canvas.restore();
    }
}
