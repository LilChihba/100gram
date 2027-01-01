package org.telegram.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.Theme;

import static org.telegram.messenger.AndroidUtilities.dp;

/** A message menu row with the action icon on the trailing edge. */
final class FocusedMessageMenuItem extends ActionBarMenuSubItem {
    private final boolean divider;

    FocusedMessageMenuItem(Context context, boolean first, boolean last, Theme.ResourcesProvider provider) {
        super(context, first, last, provider);
        divider = !first;
        FrameLayout.LayoutParams icon = (FrameLayout.LayoutParams) getImageView().getLayoutParams();
        icon.gravity = Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        updateSelectorBackground(first, last, 16);
    }

    @Override
    public void setTextAndIcon(CharSequence text, int icon, Drawable drawable) {
        super.setTextAndIcon(text, icon, drawable);
        reserveIconSpace(getTextView());
    }

    @Override
    public void setSubtext(CharSequence text) {
        super.setSubtext(text);
        reserveIconSpace(subtextView);
    }

    private void reserveIconSpace(TextView label) {
        int inset = getImageView().getVisibility() == VISIBLE ? dp(40) : 0;
        label.setPadding(LocaleController.isRTL ? inset : 0, 0, LocaleController.isRTL ? 0 : inset, 0);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (divider) {
            int color = Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider);
            canvas.drawRect(0, 0, getWidth(), 1, Theme.fillingPaint(Theme.multAlpha(color, .14f)));
        }
    }
}
