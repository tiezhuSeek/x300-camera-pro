package io.github.z905888415_beep.x300camerapro;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

/**
 * 悬浮毛玻璃胶囊底部导航栏（参考 21ar/open-ui 1648729689 & 1304148941）：
 * v2.7.0 优化：引入 blurDirty 脏标记按需录制模糊底图（切页弹簧滑块动画期间无需每帧重录整棵视图树），
 * 预分配坐标数组实现绘制零分配，并在 onDetachedFromWindow 时清理动画与 RenderNode DisplayList。
 */
final class FrostedBarLayout extends FrameLayout {
    private final LiquidGlassDrawable shell;
    private final LiquidGlassDrawable activePill;
    private final Path clip = new Path();
    private final int[] myLoc = new int[2];
    private final int[] srcLoc = new int[2];
    private final int tabCount;
    private final int pad;

    private View backdropSource;
    private View contentSource;
    private Object blurNodeObj; // RenderNode on API 31+
    private boolean capturing;
    private boolean blurDirty = true;

    private float pillIndex;
    private ValueAnimator pillAnim;

    FrostedBarLayout(Kit kit, int tabCount) {
        super(kit.context);
        this.tabCount = tabCount;
        this.pad = kit.dp(5);
        setWillNotDraw(false);
        float radius = kit.dp(999);
        shell = new LiquidGlassDrawable(
                radius, Math.max(1f, kit.dp(1f)),
                kit.color(R.color.glass_dock_hi),
                kit.color(R.color.glass_dock),
                kit.color(R.color.glass_surface_lo),
                kit.color(R.color.rim_top_left),
                kit.color(R.color.rim_mid),
                kit.color(R.color.rim_bottom_right),
                kit.color(R.color.caustic_sheen));
        activePill = new LiquidGlassDrawable(
                radius, Math.max(1f, kit.dp(1f)),
                kit.color(R.color.glass_active_pill_hi),
                kit.color(R.color.glass_active_pill_lo),
                kit.color(R.color.glass_hero_save_lo),
                kit.color(R.color.rim_active),
                kit.color(R.color.rim_subtle),
                kit.color(R.color.rim_bottom_right),
                kit.color(R.color.caustic_sheen));

        if (Build.VERSION.SDK_INT >= 31) {
            RenderNode node = new RenderNode("frosted_tab_blur");
            float blurPx = kit.dp(22);
            node.setRenderEffect(RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP));
            blurNodeObj = node;
        }
    }

    void bindBlurSources(View backdrop, View content) {
        this.backdropSource = backdrop;
        this.contentSource = content;
        markBlurDirty();
    }

    /** 滚动、切换标签或底层内容状态变更时通知重建模糊快照。 */
    void markBlurDirty() {
        blurDirty = true;
        invalidate();
    }

    void selectTab(int index, boolean animate) {
        if (pillAnim != null) pillAnim.cancel();
        blurDirty = true;
        if (!animate || !ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow()) {
            pillIndex = index;
            invalidate();
            return;
        }
        pillAnim = ValueAnimator.ofFloat(pillIndex, index).setDuration(320);
        pillAnim.setInterpolator(new OvershootInterpolator(1.15f));
        pillAnim.addUpdateListener(a -> {
            pillIndex = (Float) a.getAnimatedValue();
            invalidate();
        });
        pillAnim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        shell.setBounds(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(0, 0, w, h, h / 2f, h / 2f, Path.Direction.CW);
        blurDirty = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pillAnim != null) {
            pillAnim.cancel();
            pillAnim = null;
        }
        shell.cancelAnimations();
        activePill.cancelAnimations();
        if (Build.VERSION.SDK_INT >= 31 && blurNodeObj instanceof RenderNode) {
            ((RenderNode) blurNodeObj).discardDisplayList();
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            super.dispatchDraw(canvas);
            return;
        }

        canvas.save();
        canvas.clipPath(clip);
        if (Build.VERSION.SDK_INT >= 31 && blurNodeObj instanceof RenderNode && canvas.isHardwareAccelerated() && !capturing) {
            drawBlurredUnderlay(canvas, w, h);
        }
        shell.draw(canvas);
        float slot = (w - pad * 2f) / tabCount;
        float left = pad + pillIndex * slot;
        activePill.setBounds(Math.round(left), pad, Math.round(left + slot), h - pad);
        activePill.draw(canvas);
        canvas.restore();

        super.dispatchDraw(canvas);
    }

    private void drawBlurredUnderlay(Canvas canvas, int w, int h) {
        if (backdropSource == null) return;
        RenderNode node = (RenderNode) blurNodeObj;
        if (!blurDirty && node.hasDisplayList()) {
            canvas.drawRenderNode(node);
            return;
        }
        capturing = true;
        try {
            node.setPosition(0, 0, w, h);
            RecordingCanvas rc = node.beginRecording(w, h);
            rc.drawColor(0xFF040814);

            getLocationInWindow(myLoc);

            backdropSource.getLocationInWindow(srcLoc);
            rc.save();
            rc.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
            backdropSource.draw(rc);
            rc.restore();

            if (contentSource != null && contentSource.getVisibility() == VISIBLE) {
                contentSource.getLocationInWindow(srcLoc);
                rc.save();
                rc.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
                contentSource.draw(rc);
                rc.restore();
            }
            node.endRecording();
            blurDirty = false;
            canvas.drawRenderNode(node);
        } catch (Throwable ignored) {
            // Fall back cleanly to translucent glass shell if hardware recording rejects a frame.
        } finally {
            capturing = false;
        }
    }
}
