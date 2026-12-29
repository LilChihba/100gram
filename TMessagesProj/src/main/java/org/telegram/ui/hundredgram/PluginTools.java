package org.telegram.ui.hundredgram;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.Toast;
import org.telegram.messenger.R;
import org.telegram.messenger.hundredgram.DraftPicker;
import org.telegram.messenger.hundredgram.PluginExtensions;
import org.telegram.messenger.hundredgram.PluginStore;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** User-entered text only. Preview the literal result before inserting into this same editor. */
public final class PluginTools {
    private PluginTools() {}
    public static void show(Activity activity, DraftPicker.Host host) {
        List<PluginStore.Spec> tools = PluginRuntime.tools;
        if (activity == null || !host.active() || tools.isEmpty()) return;
        String[] labels = new String[tools.size()];
        for (int i = 0; i < tools.size(); i++) {
            labels[i] = tools.get(i).extensions.get(PluginExtensions.TOOL).get("title");
        }
        new AlertDialog.Builder(activity).setTitle(R.string.hg_tools)
                .setItems(labels, (dialog, index) -> enter(activity, host, tools.get(index)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private static void enter(Activity a, DraftPicker.Host host, PluginStore.Spec spec) {
        if (!host.active() || !PluginRuntime.tools.contains(spec)) return;
        Map<String,String> tool = spec.extensions.get(PluginExtensions.TOOL);
        EditText field = new EditText(a);
        field.setHint(R.string.hg_tool_input);
        field.setSaveEnabled(false);
        field.setFilters(new InputFilter[] { new InputFilter.LengthFilter(2048) });
        new AlertDialog.Builder(a).setTitle(tool.get("title")).setView(field)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.hg_tool_preview, (d, w) -> {
                    if (!host.active() || !PluginRuntime.tools.contains(spec)) return;
                    Date now = new Date();
                    String text = PluginExtensions.render(tool.get("format"), field.getText().toString(),
                            DateFormat.getDateInstance(DateFormat.SHORT).format(now),
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(now));
                    if (text == null || text.trim().isEmpty()) {
                        Toast.makeText(a, R.string.hg_tool_size, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(a).setTitle(R.string.hg_tool_preview).setMessage(text)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.HundredDraftInsert, (preview, which) -> {
                            if (host.active() && PluginRuntime.tools.contains(spec)) host.insert(text);
                        }).show();
                }).show();
    }
}
