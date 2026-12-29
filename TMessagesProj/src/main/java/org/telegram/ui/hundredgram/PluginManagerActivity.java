package org.telegram.ui.hundredgram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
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
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.hundredgram.PluginDownload;
import org.telegram.messenger.hundredgram.PluginExtensions;
import org.telegram.messenger.hundredgram.PluginExtensions.Setting;
import org.telegram.messenger.hundredgram.PluginStore;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.HundredGramGraphitePalette;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private boolean installed, rtl;
    private Button manageTab, installedTab;
    private View manageLine, installedLine;
    private int accent;
    private int switchAccent, danger;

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
        accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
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
        installed = state != null && state.getBoolean("installed");
        LinearLayout tabs = new LinearLayout(this);
        tabs.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        manageTab = tab(R.string.plugin_ui_manage, false);
        installedTab = tab(R.string.plugin_ui_installed, true);
        manageLine = new View(this);
        installedLine = new View(this);
        addTab(tabs, rtl ? installedTab : manageTab, rtl ? installedLine : manageLine);
        addTab(tabs, rtl ? manageTab : installedTab, rtl ? manageLine : installedLine);
        outer.addView(tabs, new LinearLayout.LayoutParams(MATCH, WRAP));
        divider(outer, 0);
        updateTabs();
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setPadding(dp(12), dp(10), dp(12), dp(28));
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        outer.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(outer);
        outer.requestApplyInsets();
        reload();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("installed", installed);
    }

    private Button tab(int title, boolean target) {
        Button tab = button(getString(title), () -> {
            if (installed == target || currentState == null) return;
            installed = target;
            scroll.scrollTo(0, 0);
            render(currentState);
        });
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(4), dp(8), dp(4), dp(8));
        tab.setTextSize(15);
        return tab;
    }

    private void addTab(LinearLayout tabs, Button tab, View line) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(tab, new LinearLayout.LayoutParams(MATCH, WRAP));
        line.setBackground(shape(accent, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, dp(3));
        lp.leftMargin = lp.rightMargin = dp(24);
        column.addView(line, lp);
        tabs.addView(column, new LinearLayout.LayoutParams(0, WRAP, 1));
    }

    private void updateTabs() {
        manageTab.setSelected(!installed);
        installedTab.setSelected(installed);
        manageTab.setTextColor(installed ? soft : accent);
        installedTab.setTextColor(installed ? accent : soft);
        manageLine.setVisibility(installed ? View.INVISIBLE : View.VISIBLE);
        installedLine.setVisibility(installed ? View.VISIBLE : View.INVISIBLE);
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
                    if (currentState != null && error == R.string.hg_error_change) render(currentState);
                    message(error);
                });
            }
        });
    }
    private void message(int id) {
        new AlertDialog.Builder(this).setMessage(id).setPositiveButton(android.R.string.ok, null).show();
    }

    /** Decode off the main thread, after the document reader has bounded the PNG dimensions. */
    private static Bitmap decodeIcon(PluginStore.Spec spec) {
        byte[] png = spec.iconPng();
        return png == null ? null : BitmapFactory.decodeByteArray(png, 0, png.length);
    }

    private static final class State {
        final List<PluginStore.Spec> specs;
        final Map<String,Bitmap> icons = new HashMap<>();
        final List<PluginStore.Card> cards;
        final boolean safe;
        State(List<PluginStore.Spec> specs, List<PluginStore.Card> cards, boolean safe) {
            this.specs = specs; this.cards = cards; this.safe = safe;
            for (PluginStore.Spec spec : specs) {
                Bitmap bitmap = decodeIcon(spec);
                if (bitmap != null) icons.put(spec.id, bitmap);
            }
        }
    }
    private void reload() {
        runJob(() -> {
            if (store == null) store = new PluginStore(getApplicationContext());
            return new State(store.list(), store.activeCards(), store.isSafeMode());
        }, this::render, R.string.hg_error_read);
    }
    private void mutate(Change job) {
        mutate(job, false);
    }
    private void mutate(Change job, boolean showInstalled) {
        runJob(() -> {
            job.run();
            PluginRuntime.reload(getApplicationContext());
            return true;
        }, ok -> {
            if (showInstalled) {
                installed = true;
                scroll.scrollTo(0, 0);
            }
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
    private void divider(LinearLayout owner, int inset) {
        View line = new View(this);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.setBackgroundColor(separator);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
        if (rtl) lp.rightMargin = dp(inset); else lp.leftMargin = dp(inset);
        owner.addView(line, lp);
    }
    private void addAction(LinearLayout owner, int res, Runnable action) {
        if (owner.getChildCount() != 0) divider(owner, 16);
        Button b = button(getString(res), action);
        int icon = res == R.string.hg_file ? R.drawable.msg_addfolder :
                res == R.string.hg_link ? R.drawable.msg_link :
                res == R.string.hg_detail ? R.drawable.msg_info :
                res == R.string.hg_remove ? R.drawable.msg_delete : 0;
        if (icon != 0) {
            b.setCompoundDrawablesWithIntrinsicBounds(rtl ? 0 : icon, 0, rtl ? icon : 0, 0);
            b.setCompoundDrawableTintList(ColorStateList.valueOf(res == R.string.hg_remove ? danger : accent));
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
    private LinearLayout box() { return box(body); }
    private LinearLayout box(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(4), 0, dp(4));
        c.setBackground(shape(panel, 18));
        c.setClipToOutline(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.bottomMargin = dp(8);
        parent.addView(c, p);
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

    private Switch toggle(boolean enabled) {
        Switch indicator = new Switch(this);
        indicator.setShowText(false);
        indicator.setChecked(enabled);
        indicator.setMinHeight(dp(48));
        indicator.setMinimumWidth(dp(48));
        GradientDrawable track = shape(soft, 12);
        track.setSize(dp(44), dp(24));
        indicator.setTrackDrawable(track);
        indicator.setTrackTintList(new ColorStateList(new int[][] { { android.R.attr.state_checked }, {} },
                new int[] { switchAccent, (soft & 0x00ffffff) | 0x77000000 }));
        GradientDrawable thumb = shape(Color.WHITE, 10);
        thumb.setSize(dp(20), dp(20));
        indicator.setThumbDrawable(new InsetDrawable(thumb, dp(2)));
        indicator.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        indicator.setSplitTrack(false);
        if (rtl) indicator.setScaleX(-1f);
        return indicator;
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
            setPadding(dp(16), dp(4), dp(16), dp(4));
            setMinimumHeight(dp(56));
            setBackground(surface(18));
            setFocusable(true);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setContentDescription(getString(R.string.plugin_ui_engine));

            TextView caption = label(getString(R.string.plugin_ui_engine), 16, ink, false);
            caption.setPadding(rtl ? dp(12) : 0, 0, rtl ? 0 : dp(12), 0);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            Switch indicator = toggle(running);
            indicator.setClickable(false);
            indicator.setFocusable(false);
            indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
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
        info.show();
    }

    private void render(State state) {
        boolean refocusEngine = engine != null && engine.hasFocus();
        engine = null;
        currentState = state;
        updateTabs();
        body.removeAllViews();
        if (installed) {
            renderInstalled(state);
            return;
        }
        engine = new EngineRow(!state.safe);
        body.addView(engine, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (refocusEngine) engine.requestFocus();
        section(R.string.hg_import_title);
        LinearLayout actions = box();
        addAction(actions, R.string.hg_file, this::choose);
        addAction(actions, R.string.hg_link, this::link);
        text(body, getString(R.string.hg_hint), 14, soft, false);
        if (!state.safe && !state.cards.isEmpty()) {
            section(R.string.hg_active_cards);
            for (PluginStore.Card card : state.cards) {
                LinearLayout row = box();
                text(row, card.title, 17, ink, true);
                text(row, card.text, 15, soft, false);
            }
        }
    }

    private ImageView icon(PluginStore.Spec spec, int size) {
        ImageView icon = new ImageView(this);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Bitmap bitmap = currentState.icons.get(spec.id);
        if (bitmap != null) {
            icon.setBackground(shape(Color.TRANSPARENT, Math.round(size * .26f)));
            icon.setClipToOutline(true);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            icon.setImageBitmap(bitmap);
            return icon;
        }
        int symbol = R.drawable.hg_plugin_mark, start = 0xff9666fa, end = 0xff4930ae;
        if (spec.extensions.containsKey(PluginExtensions.THEME)) {
            symbol = R.drawable.msg_palette; start = 0xff27cbb0; end = 0xff087a80;
        } else if (spec.extensions.containsKey(PluginExtensions.TOOL)) {
            symbol = R.drawable.msg_edit; start = 0xffffb438; end = 0xffdd6714;
        } else if (!spec.snippets.isEmpty()) {
            symbol = R.drawable.menu_reply; start = 0xfff764b3; end = 0xffbc246c;
        } else if (!spec.cards.isEmpty()) {
            symbol = R.drawable.msg_fave; start = 0xff4bbaff; end = 0xff2251b9;
        }
        GradientDrawable tile = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        tile.setCornerRadius(dp(size * .26f));
        icon.setBackground(tile);
        icon.setImageResource(symbol);
        icon.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = dp(size * .18f);
        icon.setPadding(padding, padding, padding, padding);
        return icon;
    }

    private LinearLayout row(View main, View control) {
        LinearLayout row = new LinearLayout(this);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (rtl) row.addView(control, new LinearLayout.LayoutParams(WRAP, WRAP));
        row.addView(main, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (!rtl) row.addView(control, new LinearLayout.LayoutParams(WRAP, WRAP));
        return row;
    }

    private void renderInstalled(State state) {
        section(R.string.hg_installed);
        if (state.specs.isEmpty()) {
            LinearLayout empty = box();
            text(empty, getString(R.string.hg_empty), 16, soft, false);
            addAction(empty, R.string.hg_import_title, () -> manageTab.performClick());
            return;
        }
        if (state.safe) text(body, getString(R.string.hg_safe_active), 14, soft, false);
        LinearLayout list = box();
        for (PluginStore.Spec spec : state.specs) {
            if (list.getChildCount() > 0) divider(list, 76);
            LinearLayout title = new LinearLayout(this);
            title.setOrientation(LinearLayout.VERTICAL);
            title.setPadding(dp(14), 0, dp(10), 0);
            TextView name = label(spec.name, 16, ink, true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            title.addView(name);
            title.addView(label("v" + spec.version, 14, soft, false));
            LinearLayout summary = new LinearLayout(this);
            summary.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            summary.setGravity(Gravity.CENTER_VERTICAL);
            ImageView image = icon(spec, 46);
            if (!rtl) summary.addView(image, dp(46), dp(46));
            summary.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
            if (rtl) summary.addView(image, dp(46), dp(46));
            Switch enabled = toggle(spec.enabled);
            enabled.setContentDescription(getString(R.string.hg_toggle, spec.name));
            enabled.setOnCheckedChangeListener((button, checked) -> {
                if (checked == spec.enabled) return;
                if (busy) button.setChecked(spec.enabled);
                else mutate(() -> store.setEnabled(spec.id, checked));
            });
            LinearLayout card = row(summary, enabled);
            card.setPadding(dp(16), dp(11), dp(16), dp(11));
            card.setBackground(surface(0));
            card.setFocusable(true);
            card.setOnClickListener(v -> { if (!busy) showPlugin(spec); });
            list.addView(card);
        }
    }

    private void showPlugin(PluginStore.Spec spec) {
        BottomSheet sheet = new BottomSheet(this, true);
        sheet.setBackgroundColor(bg);
        sheet.setCanDismissWithSwipe(false);
        ScrollView viewport = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(12), 0, dp(12), dp(12));
        viewport.addView(content);
        FrameLayout top = new FrameLayout(this);
        top.addView(icon(spec, 84), new FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER));
        top.addView(roundAction(R.drawable.ic_ab_close, R.string.hg_close, sheet::dismiss),
                new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | (rtl ? Gravity.LEFT : Gravity.RIGHT)));
        content.addView(top, new LinearLayout.LayoutParams(MATCH, dp(104)));
        TextView name = label(spec.name, 22, ink, true);
        name.setGravity(Gravity.CENTER);
        content.addView(name);
        String byline = spec.author != null ? spec.author : spec.id;
        TextView version = label(byline + "  ·  v" + spec.version, 14, soft, false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(4), 0, dp(16));
        content.addView(version);
        if (currentState.safe) text(content, getString(R.string.hg_safe_active), 14, soft, false);
        LinearLayout controls = box(content);
        Switch enabled = toggle(spec.enabled);
        enabled.setContentDescription(getString(R.string.hg_enabled));
        TextView caption = label(getString(R.string.hg_enabled), 16, ink, false);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout power = row(caption, enabled);
        power.setPadding(dp(16), 0, dp(16), 0);
        power.setOnClickListener(v -> enabled.performClick());
        controls.addView(power);
        EnumMap<Setting,Integer> values = new EnumMap<>(Setting.class);
        for (Setting setting : spec.settings) {
            values.put(setting, setting.value(spec.extensions));
            divider(controls, 16);
            if (setting == Setting.STYLE) {
                String[] choices = {getString(R.string.hg_classic), getString(R.string.hg_frosted)};
                TextView selected = label(choices[values.get(setting)], 15, accent, false);
                LinearLayout style = row(label(getString(R.string.hg_style), 16, ink, false), selected);
                style.setMinimumHeight(dp(52));
                style.setPadding(dp(16), dp(6), dp(16), dp(6));
                style.setBackground(surface(0));
                style.setFocusable(true);
                style.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(R.string.hg_style)
                        .setSingleChoiceItems(choices, values.get(setting), (dialog, index) -> {
                            values.put(setting, index);
                            selected.setText(choices[index]);
                            dialog.dismiss();
                        }).setNegativeButton(android.R.string.cancel, null).show());
                controls.addView(style);
            } else {
                addSlider(controls, setting, values);
            }
        }
        if (spec.settings.isEmpty()) {
            enabled.setOnCheckedChangeListener((v, checked) -> {
                sheet.dismiss();
                mutate(() -> store.setEnabled(spec.id, checked));
            });
        } else {
            Button save = button(getString(R.string.hg_save), () -> {
                boolean checked = enabled.isChecked();
                sheet.dismiss();
                mutate(() -> store.configure(spec, checked, values));
            });
            save.setGravity(Gravity.CENTER);
            save.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
            save.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                    shape(Theme.getColor(Theme.key_featuredStickers_addButton), 14), null));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
            lp.topMargin = dp(6);
            lp.bottomMargin = dp(14);
            content.addView(save, lp);
        }
        LinearLayout actions = box(content);
        addAction(actions, R.string.hg_detail, () -> new AlertDialog.Builder(this)
                .setTitle(R.string.hg_detail).setMessage(metadata(spec, null))
                .setPositiveButton(android.R.string.ok, null).show());
        addAction(actions, R.string.hg_remove, () -> new AlertDialog.Builder(this).setTitle(spec.name)
                .setMessage(R.string.hg_remove_confirm).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.hg_remove, (d, w) -> {
                    sheet.dismiss();
                    mutate(() -> store.remove(spec.id));
                }).show());
        sheet.setCustomView(viewport);
        sheet.show();
    }

    private void addSlider(LinearLayout controls, Setting setting, EnumMap<Setting,Integer> values) {
        boolean motion = setting == Setting.DURATION;
        String title = getString(motion ? R.string.hg_duration : R.string.hg_radius);
        int unit = motion ? R.string.hg_ms : R.string.hg_dp;
        TextView value = label(getString(unit, values.get(setting)), 15, soft, false);
        LinearLayout line = row(label(title, 16, ink, false), value);
        line.setPadding(dp(16), dp(12), dp(16), 0);
        controls.addView(line);
        SeekBar slider = new SeekBar(this);
        slider.setMax(setting.max - setting.min);
        slider.setProgress(values.get(setting) - setting.min);
        slider.setProgressTintList(ColorStateList.valueOf(switchAccent));
        slider.setThumbTintList(ColorStateList.valueOf(switchAccent));
        slider.setContentDescription(title + ", " + value.getText());
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                values.put(setting, setting.min + progress);
                value.setText(getString(unit, values.get(setting)));
                bar.setContentDescription(title + ", " + value.getText());
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        controls.addView(slider, new LinearLayout.LayoutParams(MATCH, dp(48)));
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
        final byte[] bytes;
        final PluginStore.Spec spec;
        final Bitmap icon;
        Candidate(byte[] bytes, PluginStore.Spec spec) throws IOException {
            this.bytes = bytes;
            this.spec = spec;
            this.icon = decodeIcon(spec);
            if (icon == null && spec.hasIcon()) throw new IOException("Unreadable plugin icon");
        }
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
        if (spec.author != null) text.append("\n").append(getString(R.string.hg_author)).append(": ").append(spec.author);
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
        for (PluginStore.Spec c : currentState.specs) if (c.id.equals(candidate.spec.id)) { previous = c; break; }
        String info = candidate.spec.name + "\n" + metadata(candidate.spec, origin) +
                "\n\n" + getString(R.string.hg_untrusted);
        boolean newer = previous == null || candidate.spec.version.compareTo(previous.version) > 0;
        if (previous != null) info += "\n\n" + getString(!newer
                ? R.string.hg_old : R.string.hg_update_hint);
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(R.string.hg_confirm).setMessage(info)
                .setNegativeButton(android.R.string.cancel, null);
        if (candidate.icon != null) d.setIcon(new BitmapDrawable(getResources(), candidate.icon));
        if (newer) {
            d.setPositiveButton(previous == null ? R.string.hg_install : R.string.hg_update,
                    (dialog, w) -> mutate(() -> store.install(candidate.bytes), true)); // Same bytes as preview; never refetch.
        }
        d.show();
    }
}
