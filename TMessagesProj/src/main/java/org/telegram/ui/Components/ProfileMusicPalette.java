package org.telegram.ui.Components;

/**
 * Artwork-only palette math. No Android, files, URLs, track IDs or networking.
 * The caller supplies pixels from the image actually displayed in the profile.
 */
public final class ProfileMusicPalette {
    private static final int BINS = 24;
    private static final int BLACK = 0xff000000, WHITE = 0xffffffff;

    private ProfileMusicPalette() {}

    public static final class Artwork {
        public final boolean chromatic;
        public final double hue, saturation, value;
        private Artwork(boolean chromatic, double hue, double saturation, double value) {
            this.chromatic = chromatic;
            this.hue = hue;
            this.saturation = saturation;
            this.value = value;
        }

        public int representativeColor() {
            return hsv(hue, chromatic ? saturation : 0, value);
        }
    }

    /**
     * The dominant hue cluster, not a global RGB average. Black/white margins of
     * an artwork must not erase the actual chromatic subject, and two opposing
     * colours should not merge into muddy grey. Transparent pixels are absent.
     */
    public static Artwork analyze(int[] pixels) {
        if (pixels == null || pixels.length == 0) return null;
        double[] weights = new double[BINS];
        double[] sins = new double[BINS], coses = new double[BINS];
        double[] saturations = new double[BINS], values = new double[BINS];
        double tone = 0, toneWeight = 0;
        int opaque = 0, chromatic = 0;
        for (int color : pixels) {
            int alpha = color >>> 24;
            if (alpha < 128) continue;
            opaque++;
            double a = alpha / 255.0;
            double r = ((color >> 16) & 255) / 255.0;
            double g = ((color >> 8) & 255) / 255.0;
            double b = (color & 255) / 255.0;
            double max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            double delta = max - min;
            tone += max * a;
            toneWeight += a;
            double sat = max == 0 ? 0 : delta / max;
            if (max < .17 || sat < .24 || (max > .96 && sat < .35)) continue;
            chromatic++;
            double hue;
            if (max == r) hue = (g - b) / delta;
            else if (max == g) hue = 2 + (b - r) / delta;
            else hue = 4 + (r - g) / delta;
            hue = wrap(hue * 60);
            int bin = (int) (hue * BINS / 360);
            double w = a * sat * sat * (.25 + .75 * max);
            double angle = Math.toRadians(hue);
            weights[bin] += w;
            sins[bin] += w * Math.sin(angle);
            coses[bin] += w * Math.cos(angle);
            saturations[bin] += w * sat;
            values[bin] += w * max;
        }
        if (opaque == 0) return null;
        // A single antialias pixel or compression artefact is not a colour theme.
        if (chromatic < Math.max(2, Math.ceil(opaque * .015))) {
            return new Artwork(false, 0, 0, tone / toneWeight);
        }

        int peak = 0;
        double best = -1;
        for (int k = 0; k < BINS; k++) {
            double score = weights[k] + .58 * (weights[bin(k - 1)] + weights[bin(k + 1)]) +
                    .18 * (weights[bin(k - 2)] + weights[bin(k + 2)]);
            if (score > best) {
                best = score;
                peak = k;
            }
        }
        double w = 0, sin = 0, cos = 0, sat = 0, value = 0;
        for (int offset = -2; offset <= 2; offset++) {
            int k = bin(peak + offset);
            w += weights[k];
            sin += sins[k];
            cos += coses[k];
            sat += saturations[k];
            value += values[k];
        }
        if (w <= 0) return new Artwork(false, 0, 0, tone / toneWeight);
        return new Artwork(true, wrap(Math.toDegrees(Math.atan2(sin, cos))), sat / w, value / w);
    }

    /**
     * A chromatic cover determines the gradient directly. Theme surface only
     * selects its light or dark tone family. A real grayscale cover stays neutral;
     * only missing/transparent art uses the subtle original theme-accent fallback.
     */
    public static int[] gradient(Artwork art, int surface, int accent) {
        surface |= 0xff000000;
        accent |= 0xff000000;
        int start, end;
        if (art == null) {
            start = mix(surface, accent, .10);
            end = mix(surface, accent, .07);
            for (int i = 0; i < 12 && Math.max(minContrast(WHITE, start, end), minContrast(BLACK, start, end)) < 4.5; i++) {
                int target = luminance(surface) < .18 ? BLACK : WHITE;
                start = mix(start, target, .10);
                end = mix(end, target, .10);
            }
            return new int[]{start, end};
        }

        boolean dark = luminance(surface) < .44;
        if (art.chromatic) {
            if (dark) {
                double s = clamp(art.saturation * .86 + .16, .55, .80);
                double v = clamp(.40 + .24 * art.value, .52, .63);
                start = hsv(art.hue, s, v);
                end = hsv(art.hue - 3, clamp(s * .96, .50, .78), clamp(v * .79, .40, .51));
            } else {
                double s = clamp(art.saturation * .48 + .08, .28, .52);
                start = hsv(art.hue, s * .78, .98);
                end = hsv(art.hue - 3, s, .92);
            }
        } else if (dark) {
            start = hsv(0, 0, .15 + .29 * art.value);
            end = hsv(0, 0, .11 + .23 * art.value);
        } else {
            start = hsv(0, 0, .86 + .13 * art.value);
            end = hsv(0, 0, .77 + .14 * art.value);
        }
        // Give secondary text room as well as an accessible black/white title.
        // Mixing with black preserves the dark artwork's hue/saturation; light
        // art can be gently lifted if a saturated blue would otherwise be too dark.
        int foreground = dark ? WHITE : BLACK;
        int target = dark ? BLACK : WHITE;
        for (int i = 0; i < 24 && minContrast(foreground, start, end) < 5.25; i++) {
            start = mix(start, target, .06);
            end = mix(end, target, .06);
        }
        return new int[]{start, end};
    }

    public static double minContrast(int text, int start, int end) {
        double min = Double.POSITIVE_INFINITY;
        for (int i = 0; i <= 16; i++) {
            double a = luminance(text), b = luminance(mix(start, end, i / 16.0));
            min = Math.min(min, (Math.max(a, b) + .05) / (Math.min(a, b) + .05));
        }
        return min;
    }

    private static int bin(int n) { return (n + BINS) % BINS; }
    private static double wrap(double degrees) { return (degrees % 360 + 360) % 360; }
    private static double clamp(double value, double min, double max) { return Math.min(max, Math.max(min, value)); }

    private static int hsv(double h, double s, double v) {
        h = wrap(h) / 60;
        double c = v * s, x = c * (1 - Math.abs(h % 2 - 1)), m = v - c;
        double r = 0, g = 0, b = 0;
        if (h < 1) { r = c; g = x; }
        else if (h < 2) { r = x; g = c; }
        else if (h < 3) { g = c; b = x; }
        else if (h < 4) { g = x; b = c; }
        else if (h < 5) { r = x; b = c; }
        else { r = c; b = x; }
        return rgb(r + m, g + m, b + m);
    }

    private static int rgb(double r, double g, double b) {
        return 0xff000000 | ((int) Math.round(clamp(r, 0, 1) * 255) << 16) |
                ((int) Math.round(clamp(g, 0, 1) * 255) << 8) | (int) Math.round(clamp(b, 0, 1) * 255);
    }

    private static int mix(int a, int b, double f) {
        return rgb((((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f) / 255,
                (((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f) / 255,
                ((a & 255) * (1 - f) + (b & 255) * f) / 255);
    }

    private static double linear(int v) {
        double x = v / 255.0;
        return x <= .04045 ? x / 12.92 : Math.pow((x + .055) / 1.055, 2.4);
    }

    private static double luminance(int color) {
        return .2126 * linear((color >> 16) & 255) + .7152 * linear((color >> 8) & 255) +
                .0722 * linear(color & 255);
    }
}
