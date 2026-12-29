package org.telegram.ui.hundredgram;

import android.animation.ValueAnimator;
import java.util.Map;
import java.util.WeakHashMap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessagesController;

import org.telegram.messenger.hundredgram.PluginExtensions;
import org.telegram.messenger.hundredgram.TabBlurCurve;

/** Each pager owns its effect. No plugin code and no registry access on animation frames. */
public final class PluginTabBlur implements View.OnAttachStateChangeListener {
    private static int peak;
    private static boolean glass;

    public static boolean frosted() { return glass && Build.VERSION.SDK_INT >= 31; }
    private static final WeakHashMap<PluginTabBlur,Boolean> running = new WeakHashMap<>();
    private final View target;
    private int applied, appliedWidth;

    public PluginTabBlur(View target) {
        this.target = target;
        if (Build.VERSION.SDK_INT >= 31) target.addOnAttachStateChangeListener(this);
    }

    public static final class Controller implements NativeModule {
        @Override public String capability() { return PluginExtensions.BLUR; }
        @Override public void enable(Map<String,String> options) {
            glass = "frosted".equals(options.get("style"));
            peak = Integer.parseInt(options.get("radiusDp"));
        }
        @Override public void disable() {
            peak = 0;
            glass = false;
            for (PluginTabBlur blur : new java.util.ArrayList<>(running.keySet())) {
                if (blur != null) blur.update(0, 0);
            }
        }
    }

    public void update(float offset, int width) {
        if (Build.VERSION.SDK_INT < 31 || (peak == 0 && applied == 0)) return;
        int strength = peak == 0 ? 0 : glass ? TabBlurCurve.frostLevel(offset, width)
                : TabBlurCurve.radius(offset, width, peak);
        if (strength != 0 && (!target.isShown() || !target.isHardwareAccelerated()
                || !ValueAnimator.areAnimatorsEnabled()
                || !LiteMode.isEnabled(LiteMode.FLAG_CHAT_BLUR)
                || !MessagesController.getGlobalMainSettings().getBoolean("view_animations", true))) {
            strength = 0;
        }
        if (applied != strength || (glass && strength > 0 && appliedWidth != width)) {
            if (glass && strength > 0) Api31.frost(target, width, strength);
            else Api31.set(target, strength);
            if (strength == 0) running.remove(this);
            else if (applied == 0) running.put(this, true);
            applied = strength;
            appliedWidth = width;
        }
    }

    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { update(0f, 0); }

    @android.annotation.TargetApi(31)
    private static final class Api31 {
        // Immutable effects shared by pages on the UI thread, bounded by the schema.
        private static final RenderEffect[] effects = new RenderEffect[PluginExtensions.MAX_BLUR_DP + 1];
        private static float density;

        static void frost(View target, int width, int strength) {
            float scale = target.getResources().getDisplayMetrics().density;
            target.setRenderEffect(FrostedGlass.at(width, strength, peak, scale));
        }

        static void set(View target, int radius) {
            float scale = target.getResources().getDisplayMetrics().density;
            if (density != scale) {
                density = scale;
                java.util.Arrays.fill(effects, null);
            }
            if (radius > 0 && effects[radius] == null) {
                float px = radius * density;
                effects[radius] = RenderEffect.createBlurEffect(px, px, Shader.TileMode.CLAMP);
            }
            target.setRenderEffect(effects[radius]);
        }
    }
}
