package org.telegram.ui.hundredgram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.hundredgram.PluginDownload;
import org.telegram.messenger.hundredgram.DraftPicker;
import org.telegram.messenger.hundredgram.PluginStore;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.HundredGramGraphitePalette;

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
    private int bg, panel, ink, soft, separator, ripple;
    private State currentState;
    private EngineRow engine;
    private EditText scratchpad;
    private String scratchText = "";
    private int scratchCursor;
    private boolean showPausedTools, rtl;
    private int switchAccent, danger;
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
        // Follow the theme of the Telegram screen that launched us, even if it differs from Android.
        Theme.ThemeInfo activeTheme = Theme.getActiveTheme();
        boolean night = activeTheme != null ? Theme.isCurrentThemeDark() :
                (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES;
        setTheme(night ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        bg = night ? Color.BLACK : 0xFFF2F2F7;
        panel = night ? 0xFF181818 : Color.WHITE;
        ink = night ? 0xFFF4F4F7 : 0xFF16161B;
        soft = night ? 0xFFB4B4BD : 0xFF5C5C66;
        separator = night ? 0xFF37373D : 0xFFE0E0E6;
        rtl = LocaleController.isRTL || getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        switchAccent = Theme.getColor(Theme.key_switchTrackChecked);
        danger = night ? 0xFFFF8580 : 0xFFB2222B;
        ripple = night ? 0x2EFFFFFF : 0x18000000;
        // File/server themes, alternate built-in accents and customized wallpaper retain native colors.
        // Factory light and stock Night/Dark Blue keep their own existing surfaces.
        if (HundredGramGraphitePalette.useNativePluginColors(activeTheme)) {
            bg = Theme.getColor(Theme.key_windowBackgroundGray);
            panel = Theme.getColor(Theme.key_windowBackgroundWhite);
            ink = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            soft = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2);
            separator = Theme.getColor(Theme.key_divider);
            danger = Theme.getColor(Theme.key_text_RedRegular);
            ripple = Theme.getColor(Theme.key_listSelector);
        }
        if (HundredGramGraphitePalette.applies(null)) {
            bg = HundredGramGraphitePalette.SURFACE;
            panel = HundredGramGraphitePalette.CARD;
            ink = HundredGramGraphitePalette.INK;
            soft = HundredGramGraphitePalette.SOFT;
            separator = HundredGramGraphitePalette.LINE;
            ripple = HundredGramGraphitePalette.PRESS;
        }
        boolean lightBars = 299 * Color.red(bg) + 587 * Color.green(bg) + 114 * Color.blue(bg) > 160000;
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (lightBars) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (lightBars && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(lightBars && Build.VERSION.SDK_INT < 26 ? Color.BLACK : bg);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(bg);
        outer.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        // Telegram disables platform supportsRtl and performs mirroring itself.
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(8), dp(4), dp(8), dp(4));
        bar.setMinimumHeight(dp(64));
        outer.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
        ImageButton back = roundAction(R.drawable.ic_ab_back, R.string.hg_back, this::finish);
        if (rtl) back.setScaleX(-1f);
        TextView title = label(getString(R.string.plugin_ui_title), 22, ink, true);
        title.setPaddingRelative(dp(10), 0, dp(8), 0);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        spinner = new ProgressBar(this);
        spinner.setContentDescription(getString(R.string.hg_loading));
        spinner.setVisibility(View.GONE);
        ImageButton info = roundAction(R.drawable.msg_info, R.string.plugin_ui_about_title, this::showInfo);
        bar.addView(rtl ? info : back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        if (rtl) bar.addView(spinner, new LinearLayout.LayoutParams(dp(20), dp(20)));
        bar.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (!rtl) bar.addView(spinner, new LinearLayout.LayoutParams(dp(20), dp(20)));
        bar.addView(rtl ? back : info, new LinearLayout.LayoutParams(dp(48), dp(48)));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setPadding(dp(12), dp(4), dp(12), dp(28));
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
        if (engine != null) engine.setEnabled(!now);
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
        runJob(() -> {
            job.run();
            PluginRuntime.reload(getApplicationContext());
            return true;
        }, ok -> {
            Toast.makeText(this, R.string.hg_changed, Toast.LENGTH_SHORT).show();
            reload();
        }, R.string.hg_error_change);
    }

    private TextView label(CharSequence text, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);       // Treat all imported strings as inert plain text, never HTML or links.
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private Button button(CharSequence title, Runnable action) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(title); b.setAllCaps(false); b.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        b.setTextSize(16); b.setTextColor(ink);
        b.setPaddingRelative(dp(16), dp(10), dp(16), dp(10));
        b.setMinHeight(dp(50)); b.setMinimumHeight(dp(50));
        b.setOnClickListener(v -> { if (!busy) action.run(); });
        return b;
    }
    private void addAction(LinearLayout owner, int res, Runnable action) {
        if (owner.getChildCount() != 0) {
            View line = new View(this);
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.setBackgroundColor(separator);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
            if (rtl) lp.rightMargin = dp(16); else lp.leftMargin = dp(16);
            owner.addView(line, lp);
        }
        Button b = button(getString(res), action);
        int icon = res == R.string.hg_file ? R.drawable.msg_addfolder :
                res == R.string.hg_link ? R.drawable.msg_link :
                res == R.string.hg_sample ? R.drawable.msg_fave : 0;
        if (icon != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(rtl ? 0 : icon, 0, rtl ? icon : 0, 0);
            b.setCompoundDrawableTintList(ColorStateList.valueOf(soft));
            b.setCompoundDrawablePadding(dp(12));
        }
        if (res == R.string.hg_remove) b.setTextColor(danger);
        owner.addView(b, new LinearLayout.LayoutParams(MATCH, WRAP));
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }
    private RippleDrawable surface(int radius) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), shape(panel, radius), null);
    }
    private ImageButton roundAction(int icon, int description, Runnable click) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setContentDescription(getString(description));
        button.setImageTintList(ColorStateList.valueOf(ink));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setBackground(new InsetDrawable(surface(24), dp(4)));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setOnClickListener(v -> click.run());
        return button;
    }
    private LinearLayout box() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(4), 0, dp(4));
        c.setBackground(shape(panel, 18));
        c.setClipToOutline(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.bottomMargin = dp(8);
        body.addView(c, p);
        return c;
    }
    private void text(LinearLayout target, String value, int size, int color, boolean bold) {
        TextView t = label(value, size, color, bold);
        t.setPaddingRelative(dp(16), dp(6), dp(16), dp(6));
        target.addView(t, new LinearLayout.LayoutParams(MATCH, WRAP));
    }
    private void section(int res) {
        TextView t = label(getString(res), 14, soft, true);
        t.setPaddingRelative(dp(16), dp(16), dp(12), dp(8));
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        body.addView(t);
    }

    /** Single native switch semantic for touch, keyboard and accessibility. Manual physical ordering is
     * needed here because the upstream manifest opts out of Android's global RTL mirroring. */
    private final class EngineRow extends LinearLayout {
        private final boolean checked;

        EngineRow(boolean running) {
            super(PluginManagerActivity.this);
            checked = running;
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(16), dp(8), dp(16), dp(8));
            setMinimumHeight(dp(56));
            setBackground(surface(28));
            setFocusable(true);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setContentDescription(getString(R.string.plugin_ui_engine));

            TextView caption = label(getString(R.string.plugin_ui_engine), 16, ink, false);
            caption.setPadding(rtl ? dp(12) : 0, 0, rtl ? 0 : dp(12), 0);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            Switch indicator = new Switch(getContext());
            indicator.setShowText(false);
            indicator.setChecked(running);
            indicator.setClickable(false);
            indicator.setFocusable(false);
            indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int[][] states = new int[][] { { android.R.attr.state_checked }, {} };
            indicator.setTrackTintList(new ColorStateList(states, new int[] { switchAccent, soft }));
            indicator.setThumbTintList(new ColorStateList(states, new int[] {
                    Theme.getColor(Theme.key_switchTrackBlueThumbChecked),
                    Theme.getColor(Theme.key_switchTrackBlueThumb) }));
            if (rtl) indicator.setScaleX(-1f);
            if (rtl) addView(indicator, new LinearLayout.LayoutParams(WRAP, WRAP));
            addView(caption, new LinearLayout.LayoutParams(0, WRAP, 1));
            if (!rtl) addView(indicator, new LinearLayout.LayoutParams(WRAP, WRAP));

            // Only dispatch is paused: no individual install or enable bits are changed.
            setOnClickListener(v -> {
                if (!busy) mutate(() -> store.setSafeMode(running));
            });
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) { return true; }
        @Override public CharSequence getAccessibilityClassName() { return Switch.class.getName(); }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node) {
            super.onInitializeAccessibilityNodeInfo(node);
            node.setCheckable(true);
            node.setChecked(checked);
        }
    }

    private void showInfo() {
        AlertDialog.Builder info = new AlertDialog.Builder(this).setTitle(R.string.plugin_ui_about_title)
                .setMessage(getString(R.string.hg_subtitle) + "\n\n" + getString(R.string.plugin_ui_pause_help)
                        + "\n\n" + getString(R.string.hg_format))
                .setPositiveButton(android.R.string.ok, null);
        // Management does not dispatch anything. Preserve access to it even with all effects paused.
        if (!busy && currentState != null && currentState.safe && !showPausedTools) {
            info.setNeutralButton(R.string.plugin_ui_manage_paused, (d, w) -> {
                showPausedTools = true;
                render(currentState);
            });
        }
        info.show();
    }

    private void render(State state) {
        int position = scroll.getScrollY();
        boolean refocusEngine = engine != null && engine.hasFocus();
        if (scratchpad != null) {
            scratchText = scratchpad.getText().toString();
            scratchCursor = Math.max(0, scratchpad.getSelectionEnd());
            scratchpad = null;
        }
        currentState = state;
        known = state.specs;
        body.removeAllViews();
        final boolean running = !state.safe;
        if (running) showPausedTools = false;
        engine = new EngineRow(running);
        body.addView(engine, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (refocusEngine) engine.requestFocus();
        if (!running && !showPausedTools) {
            scroll.scrollTo(0, 0);
            return;
        }
        section(R.string.hg_import_title);
        LinearLayout actions = box();
        addAction(actions, R.string.hg_file, this::choose);
        addAction(actions, R.string.hg_link, this::link);
        addAction(actions, R.string.hg_sample, this::example);
        text(actions, getString(R.string.hg_format), 13, soft, false);
        section(R.string.hg_draft_label);
        LinearLayout draft = box();
        final EditText trial = new EditText(this);
        trial.setHint(R.string.hg_draft_hint);
        scratchpad = trial;
        trial.setText(scratchText);
        trial.setSelection(Math.min(scratchCursor, trial.length()));
        trial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        trial.setMinLines(2); trial.setMaxLines(5);
        trial.setTextColor(ink); trial.setHintTextColor(soft);
        trial.setSaveEnabled(false);
        trial.setFilters(new InputFilter[] { new InputFilter.LengthFilter(4096) });
        draft.setFocusableInTouchMode(true); // Do not open the keyboard on activity launch.
        LinearLayout.LayoutParams field = new LinearLayout.LayoutParams(MATCH, WRAP);
        field.setMarginStart(dp(14)); field.setMarginEnd(dp(14));
        draft.addView(trial, field);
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
        final String[] assets = {"hundredgram/TabBlur-Classic.100gram", "hundredgram/welcome.100gram",
                "hundredgram/quick-replies.100gram", "hundredgram/Mint.100gram", "hundredgram/QuickNote.100gram"};
        new AlertDialog.Builder(this).setTitle(R.string.hg_sample)
                .setItems(new String[]{getString(R.string.hg_classic), "Welcome · ui.card", "Quick replies · draft.snippet",
                        "Mint · ui.theme", "QuickNote · chat.tool"}, (dialog, i) ->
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
                    : "ui.tabBlur".equals(cap) ? getString(spec.extensions.get(cap).containsKey("style")
                            ? R.string.hg_c_glass : R.string.hg_c_tab_blur, spec.extensions.get(cap).get("radiusDp"))
                    : "ui.motion".equals(cap) ? getString(R.string.hg_c_motion, spec.extensions.get(cap).get("durationMs"))
                    : "ui.theme".equals(cap) ? getString(R.string.hg_c_theme, spec.extensions.get(cap).size())
                    : "chat.tool".equals(cap) ? getString(R.string.hg_c_tool, spec.extensions.get(cap).get("title"))
                    : "draft.snippet".equals(cap) ? getString(R.string.hg_c_snip) : cap);
        }
        text.append("\n\nSHA-256:\n").append(spec.digest);
        return text.toString();
    }
    private void preview(Candidate candidate, String origin) {
        java.util.Map<String,String> colors = candidate.spec.extensions.get("ui.theme");
        if (colors != null) {
            for (String key : colors.keySet()) {
                if (org.telegram.ui.ActionBar.ThemeColors.stringKeyToInt(key) <= 0) {
                    message(R.string.hg_error_import);
                    return;
                }
            }
        }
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
