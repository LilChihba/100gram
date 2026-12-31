package com.exteragram.messenger.utils.ui;
import android.content.Context;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CombinedDrawable;
public class AddButtonDrawable extends CombinedDrawable {
    public AddButtonDrawable(Context context) {
        super(context.getDrawable(R.drawable.poll_add_circle).mutate(), context.getDrawable(R.drawable.poll_add_plus).mutate());
    }
    public void updateColors(Theme.ResourcesProvider provider) {
        getBackground().setTint(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText,provider));
        getIcon().setTint(Theme.getColor(Theme.key_windowBackgroundWhite,provider));
    }
}
