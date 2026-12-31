package com.exteragram.messenger.utils.ui;
import android.content.Context;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
public final class PopupUtils {
    public static void showDialog(CharSequence[] labels, Object icons, String title, int selected, Context context,
                                  Utilities.Callback<Integer> callback, Theme.ResourcesProvider provider, boolean dismiss) {
        labels[selected] = "✓  " + labels[selected];
        new AlertDialog.Builder(context, provider).setTitle(title).setItems(labels, (d,i) -> callback.run(i)).show();
    }
}
