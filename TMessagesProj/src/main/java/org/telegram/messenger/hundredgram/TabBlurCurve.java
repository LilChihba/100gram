package org.telegram.messenger.hundredgram;

/** Stateless. Input is a signed distance in pixels, output is in dp. */
public final class TabBlurCurve {
    private TabBlurCurve() {}

    public static final int LEVELS = 32;

    /** Distance from the nearest resting position. Symmetric for incoming and outgoing panes. */
    public static int frostLevel(float offset, int width) {
        float distance = Math.abs(offset);
        if (!(distance > 0 && distance < width)) return 0;
        float t = 2f * Math.min(distance, width - distance) / width;
        return Math.round(LEVELS * t * (2f - t));
    }

    /** Ease in and out on tab taps. Swipes are always driven directly by the finger. */
    public static float ease(float t) {
        float u = 1f - t;
        return 1f - u * u * u * (1f + 3f * t);
    }

    public static int radius(float offset, int width, int peak) {
        float distance = Math.abs(offset);
        if (peak <= 0 || !(distance > 0 && distance < width)) return 0;
        float p = distance / width;
        return Math.round(4f * peak * p * (1f - p));
    }
}
