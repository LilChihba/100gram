package org.telegram.ui;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;

/** Process-wide snapshot. Drawing code never reads from disk. */
public final class HundredAppearance {
    private HundredAppearance() {}

    public static boolean graphite = true, unified, snow, center, storiesHidden, fabHidden,
            searchHidden, mini, hideAll, sticky = true, themes = true, separate = true,
            glass = true, messageMenuBlur = true, forceBlur, material, systemFonts;
    public static int avatar = 28, folders, counters, radius = 20, divider, stroke, mask = 7;
    public static String title = "";
    public static int titleMode;
    private static SharedPreferences prefs;

    public static void load(SharedPreferences p) {
        prefs = p;
        graphite = p.getBoolean("hg.graphite", true);
        unified = p.getBoolean("hg.unified", false);
        snow = p.getBoolean("hg.snow", false);
        center = p.getBoolean("hg.center", false);
        storiesHidden = p.getBoolean("hg.stories", false);
        fabHidden = p.getBoolean("hg.fab", false);
        searchHidden = p.getBoolean("hg.search", false);
        mini = p.getBoolean("hg.mini", false);
        hideAll = p.getBoolean("hg.hideAll", false);
        sticky = p.getBoolean("hg.sticky", true);
        themes = p.getBoolean("hg.themes", true);
        separate = p.getBoolean("hg.separate", true);
        glass = p.getBoolean("hg.glass", true);
        messageMenuBlur = p.getBoolean("hg.messageMenuBlur", true);
        forceBlur = p.getBoolean("hg.blur", false);
        material = p.getBoolean("hg.material", false);
        systemFonts = p.getBoolean("useSystemBoldFont", false);
        avatar = p.getInt("hg.avatar", 28);
        radius = p.getInt("hg.radius", 20);
        folders = p.getInt("hg.folders", 0);
        counters = p.getInt("hg.counters", 0);
        divider = p.getInt("hg.divider", 0);
        stroke = p.getInt("hg.stroke", 0);
        mask = p.getInt("hg.mask", 7);
        title = p.getString("hg.title", "");
        titleMode = p.getInt("hg.titleMode", title.isEmpty() ? 0 : 4);
    }

    static void save(String key, Object value) {
        SharedPreferences.Editor edit = prefs.edit();
        if ("useSystemEmoji".equals(key)) {
            SharedConfig.useSystemEmoji = (boolean) value;
        } else if ("useSystemBoldFont".equals(key)) {
            SharedConfig.useSystemBoldFont = (boolean) value;
            AndroidUtilities.mediumTypeface = null;
        } else {
            key = "hg." + key;
        }
        if (value instanceof Integer) edit.putInt(key, (int) value);
        else if (value instanceof Boolean) edit.putBoolean(key, (boolean) value);
        else edit.putString(key, (String) value);
        edit.apply();
        load(prefs);
    }

    public static boolean md(int index) {
        return material && (mask & (1 << index)) != 0;
    }

    public static int round(int halfDp, int original, boolean special) {
        if (special && !unified) return original;
        return AndroidUtilities.dp(halfDp * avatar / 28f);
    }

}
