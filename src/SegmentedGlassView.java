package io.github.z905888415_beep.x300camerapro;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 液态玻璃分段选择器（参考 飓风相机 手动/自动 与 21ar/open-ui 1304148941）。
 * 选中项以弹性滑动的折射玻璃胶囊高亮；传入 -1（自定义）时隐藏高亮胶囊。
 */
final class SegmentedGlassView extends FrameLayout {
    interface OnSelectListener {
        void onSelect(int index);
    }

    private final Kit kit;
    private final LiquidGlassDrawable activePill;
    private final TextView[] labels;
    private final int pad;
    private final int textOn, textOff;
    private final Typeface faceOn = Typeface.create(Typeface.DEFAULT, 700, false);
    private final Typeface faceOff = Typeface.create(Typeface.DEFAULT, 500, false);

    private ValueAnimator anim;
    private float pos;
    private boolean hasSelection;
    private OnSelectListener listener;

    SegmentedGlassView(Kit kit, String[] items) {
        super(kit.context);
        this.kit = kit;
        this.pad = kit.dp(4);
        this.textOn = kit.color(R.color.text_1);
        this.textOff = kit.color(R.color.text_2);
        setWillNotDraw(false);
        setBackground(kit.glassSurface(R.dimen.radius_full));
        activePill = kit.glassChip(true);

        LinearLayout row = kit.row();
        row.setPadding(pad, pad, pad, pad);
        labels = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            TextView t = new TextView(kit.context);
            t.setText(items[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, kit.context.getResources().getDimension(R.dimen.type_prose));
            t.setTextColor(textOff);
            t.setTypeface(faceOff);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setIncludeFontPadding(false);
            t.setContentDescription(items[i]);
            kit.pressable(t, v -> {
                if (listener != null) listener.onSelect(index);
            });
            labels[i] = t;
            row.addView(t, new LinearLayout.LayoutParams(0, -1, 1f));
        }
        addView(row, new LayoutParams(-1, -1));
    }

    void setOnSelectListener(OnSelectListener l) {
        this.listener = l;
    }

    void setSelectedIndex(int index, boolean animate) {
        boolean valid = index >= 0 && index < labels.length;
        for (int i = 0; i < labels.length; i++) {
            boolean on = valid && i == index;
            labels[i].setTextColor(on ? textOn : textOff);
            labels[i].setTypeface(on ? faceOn : faceOff);
        }
        if (anim != null) anim.cancel();
        if (!valid) {
            hasSelection = false;
            invalidate();
            return;
        }
        if (!hasSelection || !animate || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
            hasSelection = true;
            pos = index;
            invalidate();
            return;
        }
        hasSelection = true;
        anim = ValueAnimator.ofFloat(pos, index).setDuration(280);
        anim.setInterpolator(new OvershootInterpolator(1.1f));
        anim.addUpdateListener(a -> {
            pos = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        activePill.cancelAnimations();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasSelection || labels.length == 0) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float slot = (w - pad * 2f) / labels.length;
        float left = pad + pos * slot;
        activePill.setBounds(Math.round(left), pad, Math.round(left + slot), h - pad);
        activePill.draw(canvas);
    }
}
