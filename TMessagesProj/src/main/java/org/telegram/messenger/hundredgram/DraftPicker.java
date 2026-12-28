package org.telegram.messenger.hundredgram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.widget.EditText;
import android.widget.Toast;

import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A user-triggered display surface. A package can supply literal text but cannot see the editor or the host. */
public final class DraftPicker {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private DraftPicker() { }

    public interface Host {
        boolean active();
        void insert(String text);
    }

    /** Leaves an existing draft and any selected text intact. */
    public static void insertAtCursor(EditText field, String text) {
        if (field == null || text == null || text.length() == 0) return;
        Editable editor = field.getText();
        if (editor == null) return;
        int originalLength = editor.length();
        int caret = Math.max(field.getSelectionStart(), field.getSelectionEnd());
        if (caret < 0 || caret > originalLength) caret = originalLength;
        editor.insert(caret, text);
        // InputFilters can reject or shorten the addition; never move past the actual end.
        field.setSelection(Math.min(editor.length(), caret + Math.max(0, editor.length() - originalLength)));
    }

    private static boolean alive(Activity activity, Host host) {
        return !activity.isFinishing() && !activity.isDestroyed() && host.active();
    }

    public static void show(Activity activity, Host host) {
        if (activity == null || host == null || !alive(activity, host)) return;
        final Context app = activity.getApplicationContext();
        IO.execute(() -> {
            try {
                List<PluginStore.Card> cards = new ArrayList<>(new PluginStore(app).activeSnippets());
                activity.runOnUiThread(() -> {
                    if (!alive(activity, host)) return;
                    if (cards.isEmpty()) {
                        new AlertDialog.Builder(activity).setTitle(R.string.HundredDraftTitle)
                            .setMessage(R.string.HundredDraftEmpty).setPositiveButton(android.R.string.ok, null).show();
                        return;
                    }
                    String[] labels = new String[cards.size()];
                    for (int i = 0; i < cards.size(); i++) labels[i] = cards.get(i).title;
                    new AlertDialog.Builder(activity).setTitle(R.string.HundredDraftTitle)
                        .setItems(labels, (dialog, index) -> {
                            if (!alive(activity, host)) return;
                            PluginStore.Card card = cards.get(index);
                            // Plain native TextView, never a WebView, executable command or HTML parser.
                            new AlertDialog.Builder(activity).setTitle(card.title).setMessage(card.text)
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(R.string.HundredDraftInsert, (d, w) -> confirm(app, activity, host, card))
                                .show();
                        }).setNegativeButton(android.R.string.cancel, null).show();
                });
            } catch (Exception e) {
                notice(activity, host, R.string.HundredDraftUnavailable);
            }
        });
    }

    private static void confirm(Context app, Activity activity, Host host, PluginStore.Card selected) {
        IO.execute(() -> {
            try {
                // A stale dialog cannot apply a changed/disabled package or bypass safe mode.
                for (PluginStore.Card current : new PluginStore(app).activeSnippets()) {
                    if (selected.title.equals(current.title) && selected.text.equals(current.text)) {
                        activity.runOnUiThread(() -> {
                            if (alive(activity, host)) host.insert(current.text);
                        });
                        return;
                    }
                }
            } catch (Exception ignored) {
                // No package contents, chat IDs, draft, or exception messages go into logs.
            }
            notice(activity, host, R.string.HundredDraftUnavailable);
        });
    }

    private static void notice(Activity activity, Host host, int textId) {
        activity.runOnUiThread(() -> {
            if (alive(activity, host)) Toast.makeText(activity, textId, Toast.LENGTH_SHORT).show();
        });
    }
}
