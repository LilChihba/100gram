package org.telegram.ui.hundredgram;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.PorterDuff;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.util.LruCache;

import org.telegram.messenger.hundredgram.TabBlurCurve;
import org.telegram.ui.ActionBar.Theme;

/** UI thread only. Composite the glass AFTER the blur so the grain stays sharp. */
@TargetApi(31)
final class FrostedGlass {
    private static final float[] STOPS = {0, .16f, .29f, .36f, .47f, .74f, 1};
    private static final int[] NIGHT = {0x34496180, 0x395b7896, 0x3989a7c6, 0x36c8e1f7,
            0x386f90b2, 0x302a425c, 0x34496180};
    private static final int[] DAY = {0x60d6e5f2, 0x70e2ecf6, 0x73f0f7ff, 0x95ffffff,
            0x78e5f1fc, 0x5ecbdcec, 0x60d6e5f2};
    private static final LruCache<Integer,RenderEffect> cache = new LruCache<>(96);
    private static final BitmapShader[] grains = new BitmapShader[TabBlurCurve.LEVELS + 1];
    private static float density;

    private FrostedGlass() {}

    static RenderEffect at(int width, int level, int peak, float scale) {
        if (density != scale) {
            density = scale;
            cache.evictAll();
        }
        boolean dark = Theme.isCurrentThemeDark();
        // Width, material, peak (1..12) and intensity (1..32). Both pages share one effect.
        int key = (width << 11) | (dark ? 1024 : 0) | (peak << 6) | level;
        RenderEffect cached = cache.get(key);
        if (cached != null) return cached;
        float amount = (float)level / TabBlurCurve.LEVELS;
        int[] palette = dark ? NIGHT : DAY;
        int[] colors = new int[palette.length];
        for (int i = 0; i < colors.length; i++) {
            int alpha = Math.round((palette[i] >>> 24) * amount);
            colors[i] = (alpha << 24) | (palette[i] & 0x00ffffff);
        }
        // One horizontal period per page keeps the highlight continuous across folder seams.
        float slope = .29f;
        float dx = width / (1 + slope * slope);
        float start = width * (.03f + .12f * amount);
        Shader reflection = new LinearGradient(start, 0, start + dx, dx * slope,
                colors, STOPS, Shader.TileMode.REPEAT);
        if (grains[level] == null) grains[level] = grain(amount);
        Shader film = new ComposeShader(reflection, grains[level], PorterDuff.Mode.SRC_OVER);
        float radius = Math.max(.25f, peak * amount * scale);
        RenderEffect blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
        RenderEffect result = RenderEffect.createBlendModeEffect(blur,
                RenderEffect.createShaderEffect(film), BlendMode.SRC_OVER);
        cache.put(key, result);
        return result;
    }

    private static BitmapShader grain(float amount) {
        // Same seed at every intensity. Only opacity changes during the gesture.
        int size = 96;
        int[] pixels = new int[size * size];
        int seed = 8093;
        for (int i = 0; i < pixels.length; i++) {
            seed = 1664525 * seed + 1013904223;
            int opacity = Math.round(amount * ((seed >>> 24) & 7));
            pixels[i] = (opacity << 24) | (seed < 0 ? 0x00ffffff : 0);
        }
        Bitmap tile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
        return new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }
}
