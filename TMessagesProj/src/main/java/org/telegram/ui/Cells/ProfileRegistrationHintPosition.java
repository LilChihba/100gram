package org.telegram.ui.Cells;

/** Pure physical-coordinate placement, independent of global Android RTL support. */
final class ProfileRegistrationHintPosition {
    private ProfileRegistrationHintPosition() {}

    // [left, top, caretX, caret direction]: +1 points down, -1 points up, 0 overlaps/no caret.
    static int[] place(int w, int h, int ax, int ay, int aw, int ah, int bw, int bh,
                       boolean rtl, int margin, int gap, int corner) {
        int left = clamp(rtl ? ax : ax + aw - bw, margin, Math.max(margin, w - margin - bw));
        int availableAbove = ay - margin - gap;
        int availableBelow = h - margin - (ay + ah + gap);
        // Prefer above where possible, to stay clear of bottom navigation.
        boolean above = availableAbove >= bh || availableAbove >= availableBelow;
        int top = clamp(above ? ay - gap - bh : ay + ah + gap,
                margin, Math.max(margin, h - margin - bh));
        int inset = Math.min(corner, bw / 2);
        int caretX = clamp(ax + aw / 2, left + inset, left + bw - inset);
        int caret = top + bh + gap <= ay ? 1 : top >= ay + ah + gap ? -1 : 0;
        return new int[]{left, top, caretX, caret};
    }

    private static int clamp(int value, int lo, int hi) {
        return Math.max(lo, Math.min(hi, value));
    }
}
