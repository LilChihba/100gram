/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package org.telegram.ui;

import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import static org.telegram.messenger.MessagesController.*;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.AndroidUtilities.dp;
import org.telegram.messenger.R;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.FilterTabsView;

final class HgChatLabels {
    static String title(int account, int mode) {
        var user = UserConfig.getInstance(account).getCurrentUser();
        String name = user == null ? "" : UserObject.getUserName(user);
        if (mode == 1 && user != null) {
            String username = DialogObject.getPublicUsername(user);
            if (!TextUtils.isEmpty(username)) return "@" + username;
        }
        if ((mode == 1 || mode == 2) && !TextUtils.isEmpty(name)) return name;
        if (mode == 3) return getString(R.string.hg_look_chats);
        if (mode == 4 && !HundredAppearance.title.isEmpty()) return HundredAppearance.title;
        return org.telegram.messenger.ApplicationLoader.applicationContext.getString(R.string.hundredgram_app_name);
    }

    static final String[] SYMBOLS = {
        "\uD83D\uDC31", "\uD83D\uDCD5", "\uD83D\uDCB0", "\uD83C\uDFAE", "\uD83D\uDCA1", "\uD83D\uDC4C", "\uD83C\uDFB5", "\uD83C\uDFA8", "\u2708", "\u26BD", "\u2B50", "\uD83C\uDF93", "\uD83D\uDEEB", "\uD83D\uDC64", "\uD83D\uDC65", "\uD83D\uDCAC", "\u2705", "\uD83E\uDD16", "\uD83D\uDC51", "\uD83C\uDF39", "\uD83C\uDFE0", "\u2764", "\uD83C\uDFAD", "\uD83C\uDF78", "\uD83D\uDCC8", "\uD83D\uDCBC", "\uD83D\uDD14", "\uD83D\uDCE2", "\uD83D\uDCC1", "\uD83D\uDCCB"
    };
    static final int[] DRAWABLES = {
        R.drawable.filter_cat, R.drawable.filter_book, R.drawable.filter_money, R.drawable.filter_game, R.drawable.filter_light, R.drawable.filter_like, R.drawable.filter_note, R.drawable.filter_palette, R.drawable.filter_travel, R.drawable.filter_sport, R.drawable.filter_favorite, R.drawable.filter_study, R.drawable.filter_airplane, R.drawable.filter_private, R.drawable.filter_group, R.drawable.filter_all, R.drawable.filter_unread, R.drawable.filter_bots, R.drawable.filter_crown, R.drawable.filter_flower, R.drawable.filter_home, R.drawable.filter_love, R.drawable.filter_mask, R.drawable.filter_party, R.drawable.filter_trade, R.drawable.filter_work, R.drawable.filter_unmuted, R.drawable.filter_channels, R.drawable.filter_custom, R.drawable.filter_setup
    };

    private static int symbol(String emoji) {
        if (TextUtils.isEmpty(emoji)) return 0;
        String key = emoji.replace("\ufe0f","");
        for (int i=0;i<SYMBOLS.length;i++) if(SYMBOLS[i].equals(key))return DRAWABLES[i];
        return 0;
    }

    private static String key(int account, DialogFilter folder) {
        return "hg.tabSymbol."+UserConfig.getInstance(account).getClientUserId()+"."+folder.id;
    }

    static void select(int account, DialogFilter folder, String emoji) {
        getMainSettings(account).edit().putString(key(account, folder), emoji).apply();
    }

    static int icon(int account, DialogFilter folder) {
        int override = symbol(getMainSettings(account).getString(key(account,folder),null));
        if (override != 0) return override;
        if (folder.isDefault()) return R.drawable.filter_all;
        int id = symbol(folder.emoticon);
        if (id != 0) return id;
        if (!TextUtils.isEmpty(folder.name)) {
            id = symbol(folder.name.substring(0,Character.charCount(folder.name.codePointAt(0))));
            if (id != 0) return id;
        }
        int flags = folder.flags & DIALOG_FILTER_FLAG_ALL_CHATS;
        if (flags == DIALOG_FILTER_FLAG_CHANNELS) return R.drawable.filter_channels;
        if (flags == DIALOG_FILTER_FLAG_GROUPS) return R.drawable.filter_group;
        if (flags == DIALOG_FILTER_FLAG_BOTS) return R.drawable.filter_bots;
        if (flags != 0 && (flags & ~(DIALOG_FILTER_FLAG_CONTACTS | DIALOG_FILTER_FLAG_NON_CONTACTS)) == 0)
            return R.drawable.filter_private;
        if ((folder.flags & DIALOG_FILTER_FLAG_EXCLUDE_READ) != 0) return R.drawable.filter_unread;
        if ((folder.flags & DIALOG_FILTER_FLAG_EXCLUDE_MUTED) != 0) return R.drawable.filter_unmuted;
        return R.drawable.filter_custom;
    }

    static CharSequence tab(int account, FilterTabsView tabs, DialogFilter folder, String name) {
        CharSequence title = tabs.text(name, folder.isDefault() ? null : folder.entities);
        if (!tabs.customFolderLabels) return title;
        ColoredImageSpan span = new ColoredImageSpan(icon(account,folder), ColoredImageSpan.ALIGN_CENTER);
        span.setSize(dp(20));
        SpannableStringBuilder label = new SpannableStringBuilder("\ufffc");
        label.setSpan(span,0,1,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (HundredAppearance.folders == 1) label.append(" ").append(title);
        return label;
    }
}
