package org.telegram.ui;

import org.telegram.ui.ActionBar.Theme;

/** Neutral stock Night/Dark Blue chrome for local settings and profile surfaces only.
 * Never writes a Theme key, changes wallpapers, or installs a chat resources provider. */
public final class HundredGramGraphitePalette {
    private HundredGramGraphitePalette() {}

    public static final int SURFACE = HundredGramChatPalette.SURFACE;
    public static final int CARD = HundredGramChatPalette.PILL;
    static final int PROFILE_SURFACE = 0xFF101010;
    static final int PROFILE_CARD = 0xFF181818;
    public static final int INK = 0xFFF4F4F4;
    public static final int SOFT = 0xFFCECECE;
    public static final int LINE = 0xFF383838;
    public static final int PRESS = 0x2EFFFFFF;

    public static boolean applies(Theme.ResourcesProvider override) {
        return HundredGramChatPalette.applies(true, override);
    }

    public static int color(Theme.ResourcesProvider override, int key) {
        if (applies(override)) {
            if (key == Theme.key_windowBackgroundGray || key == Theme.key_actionBarDefault) return SURFACE;
            if (key == Theme.key_windowBackgroundWhite
                    || key == Theme.key_glass_targetMainTopPanel || key == Theme.key_glass_targetMainTabs) return CARD;
            if (key == Theme.key_windowBackgroundWhiteBlackText || key == Theme.key_actionBarDefaultTitle
                    || key == Theme.key_actionBarDefaultIcon || key == Theme.key_profile_title) return INK;
            if (key == Theme.key_windowBackgroundWhiteGrayText || key == Theme.key_windowBackgroundWhiteGrayText2
                    || key == Theme.key_windowBackgroundWhiteGrayIcon || key == Theme.key_actionBarDefaultSubtitle) return SOFT;
            if (key == Theme.key_divider) return LINE;
            if (key == Theme.key_listSelector || key == Theme.key_actionBarDefaultSelector) return PRESS;
        }
        return Theme.getColor(key, override);
    }

    /** The standalone manager retains its factory light surfaces and the stock dark treatment.
     * Alternate built-in accents may have small IDs (e.g. Dark Blue #4), so use the actual
     * stock-accent identity and wallpaper/remote metadata, not an arbitrary numeric cutoff. */
    public static boolean useNativePluginColors(Theme.ThemeInfo active) {
        if (active == null) return false;
        if (active.pathToFile != null || active.info != null || active.overrideWallpaper != null) return true;
        Theme.ThemeAccent accent = active.getAccent(false);
        if (accent == null || !Theme.isHome(accent) || accent.info != null
                || accent.pathToFile != null || accent.overrideWallpaper != null) return true;
        return active != Theme.getTheme("Blue") && active != Theme.getTheme("Day")
                && active != Theme.getTheme("Dark Blue") && active != Theme.getTheme("Night");
    }

    /** Profile uses a slightly darker two-tone surface. A peer gradient, custom
     * provider or any non-stock theme must keep the original native palette. */
    static int profileColor(boolean ordinaryUser, boolean coloredPeer,
                            Theme.ResourcesProvider override, int key) {
        if (!ordinaryUser || coloredPeer || !applies(override)) {
            return Theme.getColor(key, override);
        }
        if (key == Theme.key_windowBackgroundGray || key == Theme.key_actionBarDefault) return PROFILE_SURFACE;
        if (key == Theme.key_windowBackgroundWhite) return PROFILE_CARD;
        return color(override, key);
    }

    // This provider lives only in the calling screen; global and per-chat providers keep precedence.
    // Generic windows opened from these views retain their native palette.
    private static final Theme.ResourcesProvider LOCAL = new Theme.ResourcesProvider() {
        @Override public int getColor(int key) {
            return color(null, key);
        }
        @Override public Theme.ResourcesProvider getWindowsProvider() {
            return null;
        }
    };

    static Theme.ResourcesProvider settings(Theme.ResourcesProvider nativeProvider) {
        return nativeProvider != null ? nativeProvider : LOCAL;
    }
}
