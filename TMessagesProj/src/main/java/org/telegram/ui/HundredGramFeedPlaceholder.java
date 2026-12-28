package org.telegram.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

/** A surface in the tab shell, not a feed implementation. */
final class HundredGramFeedPlaceholder extends BaseFragment implements MainTabsActivity.TabFragmentDelegate {
    @Override
    public View createView(Context context) {
        actionBar.setTitle(LocaleController.getString(R.string.HgNavFeed));
        FrameLayout root = new FrameLayout(context);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundGray, getResourceProvider());
        TextView message = new TextView(context);
        message.setText(LocaleController.getString(R.string.HgNavFeedEmpty));
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        message.setGravity(Gravity.CENTER);
        int gutter = AndroidUtilities.dp(24);
        message.setPadding(gutter, 0, gutter, 0);
        ThemeBind.textColor(message, Theme.key_windowBackgroundWhiteGrayText, getResourceProvider());
        root.addView(message, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        return fragmentView = root;
    }

    @Override
    public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        return true;
    }
}
