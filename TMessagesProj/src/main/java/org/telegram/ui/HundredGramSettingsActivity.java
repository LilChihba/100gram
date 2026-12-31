package org.telegram.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.hundredgram.PluginManagerActivity;

import java.util.ArrayList;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

/** Authenticated 100gram settings and appearance. */
public final class HundredGramSettingsActivity extends BaseFragment {
    private static final int MATCH = -1, WRAP = -2;
    private static final String PAGE = "hg_hub_page";

    private enum Page {
        HOME(R.string.hg_hub_name, 0), APPEARANCE(R.string.hg_hub_appearance, R.drawable.hg_hub_custom);
        final int label, icon;
        Page(int label, int icon) { this.label = label; this.icon = icon; }
    }

    private enum Tone { BACKGROUND, SURFACE, INK, SOFT, ACCENT, LINE, PRESS }

    private final ArrayList<Runnable> recolor = new ArrayList<>();
    private final int[] palette = new int[Tone.values().length];
    private FrameLayout barContent;
    private LinearLayout body;

    public HundredGramSettingsActivity() { super(); }
    private HundredGramSettingsActivity(Bundle args) { super(args); }

    private Page page() {
        Bundle args = getArguments();
        if (args == null) return Page.HOME;
        String id = args.getString(PAGE);
        for (Page p : Page.values()) if (p.name().equals(id)) return p;
        return Page.HOME;
    }

    private void open(Page page) {
        Bundle args = new Bundle();
        args.putString(PAGE, page.name());
        presentFragment(new HundredGramSettingsActivity(args));
    }

    private static GradientDrawable shape(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        return result;
    }

    // The upstream application does not opt all screens into Android's automatic RTL mirroring.
    // These small layouts use physical positions derived from Telegram's active locale instead.
    private static boolean rtl() { return LocaleController.isRTL; }
    private static int startGravity() { return rtl() ? Gravity.RIGHT : Gravity.LEFT; }
    private static void edges(View v, int start, int top, int end, int bottom) {
        v.setPadding(dp(rtl() ? end : start), dp(top), dp(rtl() ? start : end), dp(bottom));
    }
    private static void margins(android.view.ViewGroup.MarginLayoutParams lp, int start, int end) {
        lp.leftMargin = dp(rtl() ? end : start);
        lp.rightMargin = dp(rtl() ? start : end);
    }
    private static void next(LinearLayout layout, View child, LinearLayout.LayoutParams lp) {
        layout.addView(child, rtl() ? 0 : -1, lp);
    }

    private int color(Tone t) { return palette[t.ordinal()]; }

    private void readPalette() {
        int base = getThemedColor(Theme.key_windowBackgroundGray);
        int white = getThemedColor(Theme.key_windowBackgroundWhite);
        boolean dark = ColorUtils.calculateLuminance(base) < .24;
        palette[Tone.BACKGROUND.ordinal()] = dark ? ColorUtils.blendARGB(base, Color.BLACK, .88f) : base;
        // A charcoal surface even for pure black custom themes, preserving a hint of their hue.
        palette[Tone.SURFACE.ordinal()] = dark ? ColorUtils.blendARGB(white, 0xFF202022, .78f) : white;
        palette[Tone.INK.ordinal()] = getThemedColor(Theme.key_windowBackgroundWhiteBlackText);
        palette[Tone.SOFT.ordinal()] = getThemedColor(Theme.key_windowBackgroundWhiteGrayText2);
        palette[Tone.ACCENT.ordinal()] = getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader);
        palette[Tone.LINE.ordinal()] = getThemedColor(Theme.key_divider);
        palette[Tone.PRESS.ordinal()] = getThemedColor(Theme.key_listSelector);
        if (HundredGramGraphitePalette.applies(getResourceProvider())) {
            palette[Tone.BACKGROUND.ordinal()] = HundredGramGraphitePalette.SURFACE;
            palette[Tone.SURFACE.ordinal()] = HundredGramGraphitePalette.CARD;
            palette[Tone.INK.ordinal()] = HundredGramGraphitePalette.INK;
            palette[Tone.SOFT.ordinal()] = HundredGramGraphitePalette.SOFT;
            palette[Tone.LINE.ordinal()] = HundredGramGraphitePalette.LINE;
            palette[Tone.PRESS.ordinal()] = HundredGramGraphitePalette.PRESS;
        }
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        readPalette();
        if (appearance != null) appearance.refresh();
        for (Runnable update : recolor) update.run();
    }

    @Override public boolean isLightStatusBar() {
        return ColorUtils.calculateLuminance(getThemedColor(Theme.key_windowBackgroundGray)) > .6;
    }

    private void bind(Runnable update) { recolor.add(update); update.run(); }

    @Override public View createView(Context context) {
        recolor.clear();
        readPalette();
        Page page = page();
        configureBar(context, page);
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bind(() -> scroll.setBackgroundColor(color(Tone.BACKGROUND)));
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(page == Page.HOME ? 6 : 8), dp(12), dp(24));
        scroll.addView(body, new ScrollView.LayoutParams(MATCH, WRAP));
        fragmentView = scroll;
        if (Build.VERSION.SDK_INT >= 28) scroll.setAccessibilityPaneTitle(page == Page.HOME ? context.getString(R.string.hg_hub_name) : getString(page.label));
        if (page == Page.HOME) home(context);
        else {
            appearance = new AppearancePanel(context, this);
            body.addView(appearance, MATCH, WRAP);
        }
        return fragmentView;
    }

    private void configureBar(Context context, Page page) {
        actionBar.setCastShadows(false);
        if (barContent != null && barContent.getParent() instanceof FrameLayout) {
            ((FrameLayout) barContent.getParent()).removeView(barContent);
        }
        barContent = new FrameLayout(context);
        barContent.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int rowHeight = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 48 : 54;
        actionBar.addView(barContent, new FrameLayout.LayoutParams(MATCH, dp(rowHeight), Gravity.BOTTOM));
        bind(() -> actionBar.setBackgroundColor(color(Tone.BACKGROUND)));

        ImageButton back = new ImageButton(context);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setPadding(0, 0, 0, 0);
        back.setImageResource(R.drawable.hg_hub_back);
        if (rtl()) back.setScaleX(-1);
        back.setFocusable(true);
        back.setContentDescription(getString(R.string.AccDescrGoBack));
        back.setOnClickListener(v -> finishFragment());
        GradientDrawable disk = shape(color(Tone.SURFACE), 24);
        RippleDrawable touch = new RippleDrawable(ColorStateList.valueOf(color(Tone.PRESS)), disk, null);
        back.setBackground(new InsetDrawable(touch, dp(3)));
        bind(() -> {
            disk.setColor(color(Tone.SURFACE));
            touch.setColor(ColorStateList.valueOf(color(Tone.PRESS)));
            back.setColorFilter(color(Tone.INK));
        });
        FrameLayout.LayoutParams button = new FrameLayout.LayoutParams(dp(48), dp(48), startGravity() | Gravity.CENTER_VERTICAL);
        margins(button, 9, 0);
        barContent.addView(back, button);

        if (page != Page.HOME) {
            TextView title = label(context, getString(page.label), 20, Tone.INK, true);
            title.setGravity(startGravity() | Gravity.CENTER_VERTICAL);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            heading(title);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH, MATCH);
            margins(lp, 62, 62);
            barContent.addView(title, lp);
        }
    }

    private void home(Context context) {
        LinearLayout identity = new LinearLayout(context);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setGravity(Gravity.CENTER);
        identity.setPadding(0, dp(2), 0, dp(10));
        body.addView(identity, new LinearLayout.LayoutParams(MATCH, WRAP));

        // Use the same Android resource as the launcher and the Settings entry;
        // it already supplies its own mask, artwork and colors.
        ImageView glyph = new ImageView(context);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glyph.setImageResource(R.mipmap.hundredgram_launcher);
        glyph.setScaleType(ImageView.ScaleType.FIT_CENTER);
        identity.addView(glyph, new LinearLayout.LayoutParams(dp(76), dp(76)));
        TextView name = label(context, context.getString(R.string.hg_hub_name), 24, Tone.INK, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(9), 0, 0);
        heading(name);
        identity.addView(name);
        try {
            String version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            if (version != null && !version.isEmpty()) {
                TextView versionView = label(context, LocaleController.formatString(R.string.hg_hub_version, version), 14, Tone.SOFT, false);
                versionView.setGravity(Gravity.CENTER);
                identity.addView(versionView);
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // Do not display a made-up version for an unavailable package.
        }

        section(R.string.hg_hub_categories);
        LinearLayout categories = card();
        action(categories, R.string.hg_hub_plugins, R.drawable.hg_plugin_mark, this::plugins);
        action(categories, Page.APPEARANCE.label, Page.APPEARANCE.icon, () -> open(Page.APPEARANCE));
    }

    private AppearancePanel appearance;
    private boolean dirty;

    int lookInk() { return color(Tone.INK); }
    int lookSoft() { return color(Tone.SOFT); }
    int lookSurface() { return color(Tone.SURFACE); }
    int lookLine() { return color(Tone.LINE); }
    int lookAccent() { return color(Tone.ACCENT); }
    boolean premiumIcons() { return getUserConfig().isPremium(); }

    void appearanceChanged() {
        dirty = true;
        readPalette();
        for (Runnable update : recolor) update.run();
    }

    @Override public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (dirty) {
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                if (LaunchActivity.instance != null) LaunchActivity.instance.rebuildAllFragments(true);
            });
        }
    }

    private void plugins() { PluginManagerActivity.open(getParentActivity()); }

    private static void heading(TextView v) {
        if (Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
    }

    private TextView label(Context context, String text, int sp, Tone tone, boolean medium) {
        TextView result = new TextView(context);
        result.setText(text);
        result.setTextSize(sp);
        result.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        result.setTextDirection(rtl() ? View.TEXT_DIRECTION_FIRST_STRONG_RTL : View.TEXT_DIRECTION_FIRST_STRONG_LTR);
        result.setGravity(startGravity() | Gravity.CENTER_VERTICAL);
        if (medium) result.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        bind(() -> result.setTextColor(color(tone)));
        return result;
    }

    private void section(int title) {
        TextView header = label(body.getContext(), getString(title), 14, Tone.ACCENT, true);
        edges(header, 14, 14, 14, 7);
        heading(header);
        body.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(body.getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = shape(color(Tone.SURFACE), 22);
        card.setBackground(shape);
        card.setClipToOutline(true);
        bind(() -> shape.setColor(color(Tone.SURFACE)));
        body.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    private void divider(LinearLayout card, int start) {
        if (card.getChildCount() == 0) return;
        View line = new View(card.getContext());
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bind(() -> line.setBackgroundColor(color(Tone.LINE)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 1);
        margins(lp, start, 0);
        card.addView(line, lp);
    }

    private void action(LinearLayout card, int res, int icon, Runnable click) {
        divider(card, 56);
        Context c = card.getContext();
        LinearLayout row = row(card);
        RippleDrawable touch = new RippleDrawable(ColorStateList.valueOf(color(Tone.PRESS)), null, shape(Color.WHITE, 0));
        row.setBackground(touch);
        bind(() -> touch.setColor(ColorStateList.valueOf(color(Tone.PRESS))));
        row.setContentDescription(getString(res));
        row.setFocusable(true);
        row.setOnClickListener(v -> click.run());
        ImageView image = new ImageView(c);
        image.setImageResource(icon);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bind(() -> image.setColorFilter(color(Tone.SOFT)));
        next(row, image, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView title = label(c, getString(res), 16, Tone.INK, false);
        edges(title, 16, 9, 0, 9);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        next(row, title, new LinearLayout.LayoutParams(0, WRAP, 1));
    }

    private LinearLayout row(LinearLayout card) {
        LinearLayout row = new LinearLayout(card.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.CENTER_VERTICAL);
        edges(row, 16, 0, 16, 0);
        row.setMinimumHeight(dp(52));
        card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        return row;
    }

    @Override public void clearViews() {
        super.clearViews();
        recolor.clear();
        barContent = null;
        body = null;
        appearance = null;
    }
}
