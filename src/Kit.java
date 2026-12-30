package io.github.z905888415_beep.x300camerapro;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Liquid Glass 组件库（参考 21ar/open-ui、站酷、UI Notes 飓风相机 v1.8）。所有数值取自 res/values/tokens.xml。 */
final class Kit {
    private static final int[] PRESSED = {android.R.attr.state_pressed};

    final Context context;
    private final Resources res;
    final Typeface heavy = Typeface.create(Typeface.DEFAULT, 800, false);
    final Typeface bold = Typeface.create(Typeface.DEFAULT, 700, false);
    final Typeface medium = Typeface.create(Typeface.DEFAULT, 500, false);
    final Typeface mono = Typeface.create(Typeface.MONOSPACE, 500, false);
    final Typeface monoStrong = Typeface.create(Typeface.MONOSPACE, 700, false);

    Kit(Context context) {
        this.context = context;
        this.res = context.getResources();
    }

    int color(int id) {
        return context.getColor(id);
    }

    int px(int dimen) {
        return res.getDimensionPixelSize(dimen);
    }

    int dp(float n) {
        return Math.round(n * res.getDisplayMetrics().density);
    }

    // ---- Liquid Glass 材质 ----

    LiquidGlassDrawable glassSurface(int radiusId) {
        return new LiquidGlassDrawable(
                px(radiusId), Math.max(1f, dp(1f)),
                color(R.color.glass_surface_hi),
                color(R.color.glass_surface),
                color(R.color.glass_surface_lo),
                color(R.color.rim_top_left),
                color(R.color.rim_mid),
                color(R.color.rim_bottom_right),
                color(R.color.caustic_sheen));
    }

    LiquidGlassDrawable glassHighlight(int radiusId) {
        return new LiquidGlassDrawable(
                px(radiusId), Math.max(1.2f, dp(1.2f)),
                color(R.color.glass_hero_save_hi),
                color(R.color.glass_hero_save),
                color(R.color.glass_hero_save_lo),
                color(R.color.rim_active),
                color(R.color.rim_top_left),
                color(R.color.rim_bottom_right),
                0x36FFFFFF);
    }

    LiquidGlassDrawable glassRaised(int radiusId) {
        return new LiquidGlassDrawable(
                px(radiusId), Math.max(1f, dp(1f)),
                color(R.color.glass_raised_hi),
                color(R.color.glass_raised),
                color(R.color.glass_surface),
                color(R.color.rim_top_left),
                color(R.color.rim_mid),
                color(R.color.rim_subtle),
                0x1AFFFFFF);
    }

    LiquidGlassDrawable glassChip(boolean active) {
        if (active) {
            return new LiquidGlassDrawable(
                    px(R.dimen.radius_full), Math.max(1f, dp(1f)),
                    color(R.color.glass_active_pill_hi),
                    color(R.color.glass_active_pill_lo),
                    color(R.color.glass_hero_save_lo),
                    color(R.color.rim_active),
                    color(R.color.rim_top_left),
                    color(R.color.rim_bottom_right),
                    0x2AFFFFFF);
        }
        return glassRaised(R.dimen.radius_full);
    }

    LiquidGlassDrawable glassField(boolean focused) {
        return new LiquidGlassDrawable(
                px(R.dimen.radius_field), focused ? Math.max(1.5f, dp(1.5f)) : Math.max(1f, dp(1f)),
                color(R.color.glass_input),
                color(R.color.glass_surface_lo),
                color(R.color.glass_input),
                color(focused ? R.color.rim_active : R.color.rim_subtle),
                color(focused ? R.color.rim_top_left : R.color.rim_mid),
                color(focused ? R.color.accent_cyan : R.color.rim_bottom_right),
                focused ? 0x1E4CE1FF : 0);
    }

    // ---- 容器 ----

    LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    LinearLayout row() {
        LinearLayout v = new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static LinearLayout.LayoutParams fill(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = top;
        return p;
    }

    static LinearLayout.LayoutParams wrap(int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = left;
        return p;
    }

    static LinearLayout.LayoutParams share(int left, int height, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, height, weight);
        p.leftMargin = left;
        return p;
    }

    // ---- 文字 ----

    TextView text(String s, int sizeId, int colorId, Typeface face) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(sizeId));
        t.setTextColor(color(colorId));
        t.setTypeface(face);
        t.setIncludeFontPadding(false);
        return t;
    }

    TextView label(String s, int colorId) {
        TextView t = text(s, R.dimen.type_label, colorId, mono);
        t.setLetterSpacing(0.04f);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    TextView title(String s, int sizeId, int colorId) {
        TextView t = text(s, sizeId, colorId, heavy);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    TextView prose(String s, int colorId) {
        TextView t = text(s, R.dimen.type_prose, colorId, medium);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    // ---- 原子组件 ----

    /** 40dp 磨砂圆角方形角标（"V4" / "4K" / "12"）。 */
    TextView badge(String s) {
        TextView t = text(s, R.dimen.type_label, R.color.accent_cyan, monoStrong);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setBackground(glassRaised(R.dimen.radius_badge));
        t.setLayoutParams(new LinearLayout.LayoutParams(px(R.dimen.badge_size), px(R.dimen.badge_size)));
        return t;
    }

    /** 顶部右侧状态胶囊。 */
    LinearLayout statusPill(TextView label) {
        LinearLayout pill = row();
        pill.setMinimumHeight(px(R.dimen.capsule_height));
        pill.setPadding(dp(11), 0, dp(11), 0);
        pill.setBackground(glassRaised(R.dimen.radius_full));
        pill.addView(label);
        return pill;
    }

    /** 主/次全圆角玻璃按钮。 */
    LinearLayout actionPill(int drawable, String name, boolean primary, View.OnClickListener click) {
        LinearLayout btn = row();
        btn.setGravity(Gravity.CENTER);
        btn.setMinimumHeight(px(R.dimen.action_height));
        btn.setPadding(dp(16), 0, dp(16), 0);
        btn.setBackground(primary ? glassHighlight(R.dimen.radius_full) : glassSurface(R.dimen.radius_full));
        btn.addView(glyph(drawable, R.color.text_1, dp(16)));
        TextView t = text(name, R.dimen.type_field, R.color.text_1, primary ? bold : medium);
        t.setSingleLine(true);
        btn.addView(t, wrap(dp(7)));
        btn.setContentDescription(name);
        pressable(btn, click);
        return btn;
    }

    TextView chip(String s, View.OnClickListener click) {
        TextView t = label(s, R.color.text_2);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(px(R.dimen.chip_height));
        t.setPadding(dp(13), 0, dp(13), 0);
        t.setBackground(glassChip(false));
        pressable(t, click);
        return t;
    }

    void chipSelected(TextView chip, boolean on) {
        chip.setBackground(glassChip(on));
        chip.setTextColor(color(on ? R.color.text_1 : R.color.text_2));
        chip.setTypeface(on ? monoStrong : mono);
        chip.setSelected(on);
    }

    ImageView glyph(int drawable, int colorId, int size) {
        ImageView v = new ImageView(context);
        v.setImageResource(drawable);
        v.setImageTintList(ColorStateList.valueOf(color(colorId)));
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** 触控弹簧缩放 + 液态玻璃点击光波（1455614462，遵循 Reduced Motion）。 */
    void pressable(View v, View.OnClickListener click) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            StateListAnimator a = new StateListAnimator();
            a.addState(PRESSED, scale(v, 0.965f, 90));
            a.addState(new int[0], scale(v, 1f, 220));
            v.setStateListAnimator(a);
        }
        v.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                Drawable bg = view.getBackground();
                if (bg instanceof LiquidGlassDrawable) {
                    ((LiquidGlassDrawable) bg).pulse(event.getX(), event.getY());
                }
            }
            return false;
        });
        v.setOnClickListener(click);
    }

    private static ObjectAnimator scale(View v, float to, int ms) {
        return ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, to)).setDuration(ms);
    }
}
