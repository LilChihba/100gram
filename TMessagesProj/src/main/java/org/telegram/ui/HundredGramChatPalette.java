package org.telegram.ui;

import org.telegram.ui.ActionBar.Theme;

/** Local paint values for the main chats surface, never installed in the Theme registry. */
final class HundredGramChatPalette {
    private HundredGramChatPalette() {}

    static final int SURFACE = 0xFF181818, PILL = 0xFF232323;
    static final int SELECTED = 0xFF88BFFF, LABEL = 0xFFCECECE;

    static boolean applies(boolean mainChats, Theme.ResourcesProvider override) {
        if (!HundredAppearance.graphite || !mainChats || override != null) return false;
        // getCurrentTheme() is the DAY setting, not necessarily what the user sees.
        Theme.ThemeInfo active = Theme.getActiveTheme();
        if (active == null || (active != Theme.getTheme("Dark Blue") && active != Theme.getTheme("Night"))
                || active.info != null || active.pathToFile != null || active.overrideWallpaper != null) return false;
        Theme.ThemeAccent accent = active.getAccent(false);
        // isHome identifies each preset's original accent. No new accent or preferences are created.
        return accent != null && Theme.isHome(accent) && accent.info == null
                && accent.overrideWallpaper == null && accent.pathToFile == null;
    }

    static int color(boolean mainChats, Theme.ResourcesProvider override, int key) {
        int pluginColor = org.telegram.ui.hundredgram.PluginRuntime.color(key);
        if (pluginColor != 0) return pluginColor;
        if (applies(mainChats, override)) {
            if (key == Theme.key_windowBackgroundWhite) return SURFACE;
            if (key == Theme.key_glass_targetMainTabs || key == Theme.key_glass_targetMainTopPanel) return PILL;
            if (key == Theme.key_glass_tabSelected || key == Theme.key_glass_tabSelectedText
                    || key == Theme.key_actionBarTabActiveText) return SELECTED;
            if (key == Theme.key_glass_tabUnselected || key == Theme.key_actionBarTabUnactiveText) return LABEL;
        }
        return Theme.getColor(key, override);
    }
}
