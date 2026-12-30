package io.github.z905888415_beep.x300camerapro;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** 液态玻璃分段条：已开为冰青->钴蓝发光胶囊，未开为磨砂暗玻璃。v2.7.0 预建共享渐变，onDraw 零分配。 */
final class StripView extends View {
    private final Paint litPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint offPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int height, gap;
    private boolean[] cells;

    StripView(Kit kit, int count) {
        super(kit.context);
        cells = new boolean[count];
        offPaint.setColor(kit.color(R.color.mute));
        litPaint.setColor(0xFFFFFFFF);
        height = kit.px(R.dimen.strip_height);
        gap = kit.px(R.dimen.strip_gap);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void set(boolean[] next) {
        cells = next;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0) {
            litPaint.setShader(new LinearGradient(0, 0, w, 0,
                    0xFF2B7CFF, 0xFF5CEBFF, Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (cells.length == 0 || getWidth() <= 0) return;
        float cell = (getWidth() - gap * (cells.length - 1f)) / cells.length;
        float r = height / 2f;
        for (int i = 0; i < cells.length; i++) {
            float x = i * (cell + gap);
            canvas.drawRoundRect(x, 0, x + cell, height, r, r, cells[i] ? litPaint : offPaint);
        }
    }
}
