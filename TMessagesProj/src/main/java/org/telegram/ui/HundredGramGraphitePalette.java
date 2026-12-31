package org.telegram.ui;

import android.util.SparseIntArray;

import org.telegram.ui.ActionBar.Theme;

/** The shared surfaces of the stock dark themes. Applied after Telegram computes accent colors. */
public final class HundredGramGraphitePalette {
    private HundredGramGraphitePalette() {}

    public static final int SURFACE = 0xFF181818;
    public static final int CARD = 0xFF232323;
    // Profiles, including their peer-independent info cards, use the same two-tone palette.
    static final int PROFILE_SURFACE = SURFACE;
    static final int PROFILE_CARD = CARD;
    public static final int INK = 0xFFF4F4F4;
    public static final int SOFT = 0xFFCECECE;
    public static final int LINE = 0xFF383838;
    public static final int PRESS = 0x2EFFFFFF;

    public static boolean applies(Theme.ResourcesProvider override) {
        if (!HundredAppearance.graphite || override != null) return false;
        Theme.ThemeInfo active = Theme.getActiveTheme();
        return active != null && (active == Theme.getTheme("Dark Blue") || active == Theme.getTheme("Night"))
                && !useNativePluginColors(active);
    }

    private static void put(SparseIntArray colors, int color, int... keys) {
        for (int key : keys) colors.put(key, color);
    }

    /** Called once per palette rebuild on a private copy, never on a published table. */
    public static void applyTo(SparseIntArray colors) {
        put(colors, SURFACE, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault,
                Theme.key_actionBarDefaultArchived, Theme.key_dialogBackgroundGray,
                Theme.key_dialogGiftsBackground, Theme.key_dialog_inlineProgressBackground,
                Theme.key_chats_menuBackground, Theme.key_actionBarDefaultSubmenuSeparator,
                Theme.key_premiumGradientBackground1, Theme.key_premiumGradientBackground2,
                Theme.key_premiumGradientBackground3, Theme.key_premiumGradientBackground4);
        put(colors, CARD, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundUnchecked,
                Theme.key_graySection, Theme.key_dialogBackground, Theme.key_actionBarDefaultSubmenuBackground,
                Theme.key_actionBarActionModeDefault, Theme.key_actionBarActionModeDefaultTop,
                Theme.key_glass_targetMainTabs, Theme.key_glass_targetMainTopPanel,
                Theme.key_chats_menuTopBackgroundCats, Theme.key_inappPlayerBackground, Theme.key_player_background,
                Theme.key_chat_messagePanelBackground, Theme.key_chat_topPanelBackground,
                Theme.key_chat_emojiPanelBackground);
        put(colors, 0xFF303030, Theme.key_dialogSearchBackground, Theme.key_chat_emojiSearchBackground,
                Theme.key_dialogLineProgressBackground, Theme.key_groupcreate_spanBackground);
        put(colors, INK, Theme.key_windowBackgroundWhiteBlackText, Theme.key_dialogTextBlack,
                Theme.key_actionBarDefaultTitle, Theme.key_actionBarDefaultIcon, Theme.key_profile_title);
        put(colors, SOFT, Theme.key_windowBackgroundWhiteGrayText, Theme.key_windowBackgroundWhiteGrayText2,
                Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_actionBarDefaultSubtitle);
        put(colors, LINE, Theme.key_divider, Theme.key_dialogGrayLine);
        put(colors, PRESS, Theme.key_listSelector, Theme.key_settings_listSelector, Theme.key_actionBarDefaultSelector);
    }

    public static int color(Theme.ResourcesProvider override, int key) {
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

    /** Only the visible body of user profiles: the global stock selection controls it,
     * even if the hero uses a peer gradient or the originating chat supplies a theme. */
    static boolean profileBodyApplies(boolean userProfile) {
        return userProfile && applies(null);
    }

    static int profileBodyColor(boolean userProfile, Theme.ResourcesProvider delegated, int key) {
        int pluginColor = org.telegram.ui.hundredgram.PluginRuntime.color(key);
        if (pluginColor != 0) return pluginColor;
        if (!profileBodyApplies(userProfile)) return Theme.getColor(key, delegated);
        if (key == Theme.key_windowBackgroundGray || key == Theme.key_actionBarDefault) return PROFILE_SURFACE;
        if (key == Theme.key_windowBackgroundWhite || key == Theme.key_graySection) return PROFILE_CARD;
        if (key == Theme.key_windowBackgroundWhiteBlackText || key == Theme.key_dialogTextBlack
                || key == Theme.key_actionBarDefaultIcon || key == Theme.key_chats_name) return INK;
        if (key == Theme.key_windowBackgroundWhiteGrayText || key == Theme.key_windowBackgroundWhiteGrayText2
                || key == Theme.key_windowBackgroundWhiteGrayText3 || key == Theme.key_windowBackgroundWhiteGrayText4
                || key == Theme.key_windowBackgroundWhiteGrayText5 || key == Theme.key_windowBackgroundWhiteGrayText6
                || key == Theme.key_windowBackgroundWhiteGrayText7 || key == Theme.key_windowBackgroundWhiteGrayText8
                || key == Theme.key_windowBackgroundWhiteGrayIcon || key == Theme.key_windowBackgroundWhiteHintText
                || key == Theme.key_dialogTextGray || key == Theme.key_dialogTextGray2 || key == Theme.key_dialogTextGray3
                || key == Theme.key_graySectionText || key == Theme.key_profile_tabText
                || key == Theme.key_chats_message || key == Theme.key_chats_date) return SOFT;
        if (key == Theme.key_divider) return LINE;
        if (key == Theme.key_listSelector || key == Theme.key_settings_listSelector) return PRESS;
        // The text/accent of profile rows must be readable over the stock neutral card even if
        // the chat had a light local theme. These providers are never installed in that chat.
        if (key == Theme.key_windowBackgroundWhiteBlueText || key == Theme.key_windowBackgroundWhiteBlueText2
                || key == Theme.key_windowBackgroundWhiteBlueText3 || key == Theme.key_windowBackgroundWhiteBlueText4
                || key == Theme.key_windowBackgroundWhiteBlueText5 || key == Theme.key_windowBackgroundWhiteBlueText6
                || key == Theme.key_windowBackgroundWhiteBlueText7 || key == Theme.key_windowBackgroundWhiteBlueIcon
                || key == Theme.key_windowBackgroundWhiteBlueHeader || key == Theme.key_windowBackgroundWhiteBlueButton
                || key == Theme.key_windowBackgroundWhiteValueText || key == Theme.key_windowBackgroundWhiteLinkText
                || key == Theme.key_windowBackgroundWhiteLinkSelection || key == Theme.key_chat_messageLinkIn
                || key == Theme.key_chat_linkSelectBackground || key == Theme.key_profile_tabSelectedText
                || key == Theme.key_text_RedRegular || key == Theme.key_avatar_nameInMessageGreen
                || key == Theme.key_emptyListPlaceholder || key == Theme.key_switchTrack || key == Theme.key_switchTrackChecked
                || key == Theme.key_switch2TrackChecked) return Theme.getColor(key, (Theme.ResourcesProvider) null);
        // Keep message, media and other unrelated keys delegated; no global theme mutations.
        return Theme.getColor(key, delegated);
    }

    /** The profile uses the common two-tone surface. A peer gradient, custom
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

    // Existing lists expect a non-null provider. Windows and direct lookups use the same palette.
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
