package org.telegram.ui.hundredgram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.R;
import org.telegram.messenger.hundredgram.PluginDownload;
import org.telegram.messenger.hundredgram.DraftPicker;
import org.telegram.messenger.hundredgram.PluginStore;
import org.telegram.ui.ActionBar.Theme;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A local workspace, shared by this installation. It has no account/session dependency.
 * Package sources are user selected, previewed, and installed disabled; no intent extras accepted. */
public final class PluginManagerActivity extends Activity {
    private static final int PICK_PLUGIN = 1073, MAX_BYTES = 65536;
    private static final int MATCH = -1, WRAP = -2;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private PluginStore store;
    private ScrollView scroll;
    private LinearLayout body;
    private ProgressBar spinner;
    private boolean busy, destroyed;
    private int bg, panel, ink, soft, accent, edge;
    private List<PluginStore.Spec> known = new ArrayList<>();

    public static void open(Activity owner) {
        if (owner != null && !owner.isFinishing()) {
            owner.startActivity(new Intent(owner, PluginManagerActivity.class));
        }
    }

    /** Visible, labelled, keyboard-accessible entry for the onboarding and number screens. */
    public static TextView entry(Context context, Runnable action) {
        TextView view = new TextView(context);
        int gutter = (int) (12 * context.getResources().getDisplayMetrics().density + .5f);
        view.setText(R.string.hg_entry);
        view.setTextSize(15);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        view.setGravity(Gravity.CENTER);
        view.setPadding(gutter, 0, gutter, 0);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(gutter, Color.TRANSPARENT,
                Theme.getColor(Theme.key_listSelector)));
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    @Override protected void onCreate(Bundle state) {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES;
        setTheme(night ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        bg = night ? 0xFF11191B : 0xFFF2F6F5;
        panel = night ? 0xFF1E2A2C : Color.WHITE;
        ink = night ? 0xFFEDF5F4 : 0xFF142C2D;
        soft = night ? 0xFFB7CFCC : 0xFF4A6262;
        accent = night ? 0xFF88E5D6 : 0xFF06695E;
        edge = night ? 0xFF324345 : 0xFFC9DCD7;
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().setStatusBarColor(0xFF203839);
        getWindow().setNavigationBarColor(0xFF203839);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(bg);
        outer.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(panel);
        bar.setPadding(dp(6), 0, dp(16), 0);
        outer.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(58)));
        Button back = button("‹", this::finish);
        back.setTextSize(28);
        back.setContentDescription(getString(R.string.hg_back));
        bar.addView(back, new LinearLayout.LayoutParams(dp(54), MATCH));
        TextView top = label(getString(R.string.hg_kicker), 13, accent, true);
        top.setLetterSpacing(.10f);
        bar.addView(top, new LinearLayout.LayoutParams(0, WRAP, 1));
        spinner = new ProgressBar(this);
        spinner.setContentDescription(getString(R.string.hg_loading));
        spinner.setVisibility(View.GONE);
        bar.addView(spinner, new LinearLayout.LayoutParams(dp(22), dp(22)));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setPadding(dp(16), dp(16), dp(16), dp(36));
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        outer.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(outer);
        outer.requestApplyInsets();
        reload();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        io.shutdownNow();
        super.onDestroy();
    }

    private boolean alive() { return !destroyed && !isFinishing() && !isDestroyed(); }
    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }
    private void busy(boolean now) {
        busy = now;
        spinner.setVisibility(now ? View.VISIBLE : View.GONE);
        body.setAlpha(now ? .72f : 1f);
    }

    private interface Job<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T value); }
    private interface Change { void run() throws Exception; }
    private <T> void runJob(Job<T> work, Result<T> done, int error) {
        if (busy || !alive()) return;
        busy(true);
        io.execute(() -> {
            try {
                T value = work.run();
                runOnUiThread(() -> {
                    if (!alive()) return;
                    busy(false);
                    done.accept(value);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (!alive()) return;
                    busy(false);
                    if (body.getChildCount() == 0) {
                        body.addView(label(getString(error), 16, ink, false));
                        addAction(body, R.string.hg_retry, this::reload);
                    }
                    message(error);
                });
            }
        });
    }
    private void message(int id) {
        new AlertDialog.Builder(this).setMessage(id).setPositiveButton(android.R.string.ok, null).show();
    }

    private static final class State {
        final List<PluginStore.Spec> specs;
        final List<PluginStore.Card> cards;
        final boolean safe;
        State(List<PluginStore.Spec> specs, List<PluginStore.Card> cards, boolean safe) {
            this.specs = specs; this.cards = cards; this.safe = safe;
        }
    }
    private void reload() {
        runJob(() -> {
            if (store == null) store = new PluginStore(getApplicationContext());
            return new State(store.list(), store.activeCards(), store.isSafeMode());
        }, this::render, R.string.hg_error_read);
    }
    private void mutate(Change job) {
        runJob(() -> { job.run(); return true; }, ok -> {
            Toast.makeText(this, R.string.hg_changed, Toast.LENGTH_SHORT).show();
            reload();
        }, R.string.hg_error_change);
    }

    private TextView label(CharSequence text, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);       // Treat all imported strings as inert plain text, never HTML or links.
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private Button button(CharSequence title, Runnable action) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(title); b.setTextColor(accent); b.setAllCaps(false); b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setMinHeight(dp(48)); b.setMinimumHeight(dp(48));
        b.setOnClickListener(v -> { if (!busy) action.run(); });
        return b;
    }
    private void addAction(LinearLayout owner, int res, Runnable action) {
        owner.addView(button(getString(res), action), new LinearLayout.LayoutParams(MATCH, WRAP));
    }
    private GradientDrawable shape(int color, int border) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color);
        g.setCornerRadius(dp(18)); g.setStroke(dp(1), border); return g;
    }
    private LinearLayout box() {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12)); c.setBackground(shape(panel, edge));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP); p.bottomMargin = dp(12);
        body.addView(c, p); return c;
    }
    private void text(LinearLayout target, String value, int size, int color, boolean bold) {
        target.addView(label(value, size, color, bold), new LinearLayout.LayoutParams(MATCH, WRAP));
    }
    private void section(int res) {
        TextView t = label(getString(res), 18, ink, true);
        t.setPadding(0, dp(9), 0, dp(8));
        body.addView(t);
    }

    private void render(State state) {
        int position = scroll.getScrollY();
        known = state.specs;
        body.removeAllViews();
        LinearLayout intro = box();
        intro.setBackground(shape(0xFF143E3C, 0xFF21514D));
        text(intro, getString(R.string.hg_title), 26, Color.WHITE, true);
        text(intro, getString(R.string.hg_subtitle), 15, 0xFFD8EDE7, false);
        section(R.string.hg_import_title);
        LinearLayout actions = box();
        addAction(actions, R.string.hg_file, this::choose);
        addAction(actions, R.string.hg_link, this::link);
        addAction(actions, R.string.hg_sample, this::example);
        text(actions, getString(R.string.hg_format), 13, soft, false);
        LinearLayout safety = box();
        text(safety, getString(R.string.hg_safe), 18, ink, true);
        text(safety, getString(state.safe ? R.string.hg_safe_active : R.string.hg_safe_hint), 14, soft, false);
        addAction(safety, state.safe ? R.string.hg_resume : R.string.hg_pause, () ->
                mutate(() -> store.setSafeMode(!state.safe)));
        section(R.string.hg_draft_label);
        LinearLayout draft = box();
        final EditText trial = new EditText(this);
        trial.setHint(R.string.hg_draft_hint);
        trial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        trial.setMinLines(2); trial.setMaxLines(5);
        trial.setTextColor(ink); trial.setHintTextColor(soft);
        trial.setSaveEnabled(false);
        trial.setFilters(new InputFilter[] { new InputFilter.LengthFilter(4096) });
        draft.setFocusableInTouchMode(true); // Do not open the keyboard on activity launch.
        draft.addView(trial, new LinearLayout.LayoutParams(MATCH, WRAP));
        addAction(draft, R.string.hg_try_draft, () -> DraftPicker.show(this, new DraftPicker.Host() {
            @Override public boolean active() { return alive() && !busy && trial.isAttachedToWindow(); }
            @Override public void insert(String value) {
                if (active()) DraftPicker.insertAtCursor(trial, value);
            }
        }));
        section(R.string.hg_installed);
        if (state.specs.isEmpty()) text(box(), getString(R.string.hg_empty), 15, soft, false);
        for (PluginStore.Spec spec : state.specs) {
            LinearLayout row = box();
            text(row, spec.name, 18, ink, true);
            text(row, spec.id + " · v" + spec.version + " · " +
                    getString(spec.enabled ? R.string.hg_enabled : R.string.hg_disabled), 13, soft, false);
            text(row, spec.description, 14, ink, false);
            addAction(row, R.string.hg_detail, () -> new AlertDialog.Builder(this)
                    .setTitle(R.string.hg_detail).setMessage(metadata(spec, null))
                    .setPositiveButton(android.R.string.ok, null).show());
            addAction(row, spec.enabled ? R.string.hg_disable : R.string.hg_enable, () ->
                    mutate(() -> store.setEnabled(spec.id, !spec.enabled)));
            addAction(row, R.string.hg_remove, () -> new AlertDialog.Builder(this).setTitle(spec.name)
                    .setMessage(R.string.hg_remove_confirm).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.hg_remove, (d, w) -> mutate(() -> store.remove(spec.id))).show());
        }
        section(R.string.hg_active_cards);
        if (state.safe || state.cards.isEmpty()) {
            text(box(), getString(state.safe ? R.string.hg_safe_active : R.string.hg_no_cards), 15, soft, false);
        } else for (PluginStore.Card card : state.cards) {
            LinearLayout row = box();
            text(row, card.title, 17, ink, true);
            text(row, card.text, 15, soft, false);
        }
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void choose() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*"); // SAF providers often use application/octet-stream for custom extensions.
        picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(picker, PICK_PLUGIN); }
        catch (ActivityNotFoundException | SecurityException e) { message(R.string.hg_error_picker); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_PLUGIN || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme()) || TextUtils.isEmpty(uri.getAuthority())) {
            message(R.string.hg_error_import); return;
        }
        prepare(() -> {
            ProviderInfo provider = getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
            if (provider != null && provider.applicationInfo.uid == Process.myUid())
                throw new IOException("Own provider is not an import source");
            return bounded(getContentResolver().openInputStream(uri));
        }, getString(R.string.hg_file_source), R.string.hg_error_import);
    }
    private void example() {
        final String[] assets = {"hundredgram/welcome.100gram", "hundredgram/quick-replies.100gram"};
        new AlertDialog.Builder(this).setTitle(R.string.hg_sample)
                .setItems(new String[]{"Welcome · ui.card", "Quick replies · draft.snippet"}, (dialog, i) ->
                    prepare(() -> bounded(getAssets().open(assets[i])), getString(R.string.hg_sample_source), R.string.hg_error_import))
                .setNegativeButton(android.R.string.cancel, null).show();
    }
    private void link() {
        LinearLayout wrapper = new LinearLayout(this); wrapper.setPadding(dp(24), dp(4), dp(24), 0);
        EditText url = new EditText(this);
        url.setSingleLine(true); url.setHint(R.string.hg_url_hint);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        wrapper.addView(url, new LinearLayout.LayoutParams(MATCH, WRAP));
        new AlertDialog.Builder(this).setTitle(R.string.hg_url_title).setMessage(R.string.hg_url_info)
                .setView(wrapper).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.hg_download, (dialog, which) -> {
                    String value = url.getText().toString().trim();
                    prepare(() -> PluginDownload.fetch(value), value, R.string.hg_error_url);
                }).show();
    }
    private static byte[] bounded(InputStream raw) throws IOException {
        if (raw == null) throw new IOException("Empty input");
        try (InputStream input = raw; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096]; int n;
            while ((n = input.read(buf)) != -1) {
                if (n == 0 || out.size() > MAX_BYTES - n) throw new IOException("Invalid size");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static final class Candidate {
        final byte[] bytes; final PluginStore.Spec spec;
        Candidate(byte[] bytes, PluginStore.Spec spec) { this.bytes = bytes; this.spec = spec; }
    }
    private void prepare(Job<byte[]> source, String origin, int error) {
        runJob(source, data -> runJob(() -> {
            if (data == null || data.length > MAX_BYTES) throw new IOException("Invalid size");
            return new Candidate(data, store.preview(data));
        }, selection -> preview(selection, origin), R.string.hg_error_import), error);
    }
    private String metadata(PluginStore.Spec spec, String origin) {
        StringBuilder text = new StringBuilder();
        text.append(spec.description).append("\n\nID: ").append(spec.id)
                .append("\n").append(getString(R.string.hg_version)).append(": ").append(spec.version);
        if (origin != null) text.append("\n").append(getString(R.string.hg_from)).append(": ").append(origin);
        text.append("\n\n").append(getString(R.string.hg_permissions)).append(":");
        for (String cap : spec.capabilities) {
            text.append("\n• ").append("ui.card".equals(cap) ? getString(R.string.hg_c_card)
                    : "draft.snippet".equals(cap) ? getString(R.string.hg_c_snip) : cap);
        }
        text.append("\n\nSHA-256:\n").append(spec.digest);
        return text.toString();
    }
    private void preview(Candidate candidate, String origin) {
        PluginStore.Spec previous = null;
        for (PluginStore.Spec c : known) if (c.id.equals(candidate.spec.id)) { previous = c; break; }
        String info = candidate.spec.name + "\n" + metadata(candidate.spec, origin) +
                "\n\n" + getString(R.string.hg_untrusted);
        if (previous != null) info += "\n\n" + getString(previous.version >= candidate.spec.version
                ? R.string.hg_old : R.string.hg_update_hint);
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(R.string.hg_confirm).setMessage(info)
                .setNegativeButton(android.R.string.cancel, null);
        if (previous == null || candidate.spec.version > previous.version) {
            d.setPositiveButton(previous == null ? R.string.hg_install : R.string.hg_update,
                    (dialog, w) -> mutate(() -> store.install(candidate.bytes))); // Same bytes as preview; never refetch.
        }
        d.show();
    }
}
