package org.telegram.ui;

import org.telegram.ui.ActionBar.Theme;

/** Flat chat lists use the page surface where other lists use a rounded card. */
final class HundredGramChatPalette {
    private HundredGramChatPalette() {}

    static final int SURFACE = HundredGramGraphitePalette.SURFACE, PILL = HundredGramGraphitePalette.CARD;
    static final int SELECTED = 0xFF88BFFF, LABEL = HundredGramGraphitePalette.SOFT;

    static boolean applies(boolean mainChats, Theme.ResourcesProvider override) {
        return mainChats && HundredGramGraphitePalette.applies(override);
    }

    static int color(boolean mainChats, Theme.ResourcesProvider override, int key) {
        int pluginColor = org.telegram.ui.hundredgram.PluginRuntime.color(key);
        if (pluginColor != 0) return pluginColor;
        if (applies(mainChats, override)) {
            if (key == Theme.key_windowBackgroundWhite) return SURFACE;
            if (key == Theme.key_glass_tabSelected || key == Theme.key_glass_tabSelectedText
                    || key == Theme.key_actionBarTabActiveText) return SELECTED;
            if (key == Theme.key_glass_tabUnselected || key == Theme.key_actionBarTabUnactiveText) return LABEL;
        }
        return Theme.getColor(key, override);
    }
}
