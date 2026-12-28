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
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.hundredgram.PluginManagerActivity;

import java.util.ArrayList;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

/** Visual shell. The four previews deliberately have no preference, account or permission access. */
public final class HundredGramSettingsActivity extends BaseFragment {
    private static final int MATCH = -1, WRAP = -2;
    private static final String PAGE = "hg_hub_page";
    private static final String SOURCE = "https://github.com/LilChihba/100gram";
    // The public default branch need not contain the plugin guide. Use the published source revision.
    private static final String GUIDE = SOURCE + "/blob/912fcad8baa8273d29313af725aab97991b0bbac/docs/100gram-plugins-ru.md";

    private enum Page {
        HOME(R.string.hg_hub_name, 0), GHOST(R.string.hg_hub_ghost, R.drawable.hg_hub_ghost),
        SPY(R.string.hg_hub_spy, R.drawable.hg_hub_spy), FILTERS(R.string.hg_hub_filters, R.drawable.hg_hub_filters),
        CUSTOM(R.string.hg_hub_custom, R.drawable.hg_hub_custom);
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
    private static int endGravity() { return rtl() ? Gravity.LEFT : Gravity.RIGHT; }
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
        if (Build.VERSION.SDK_INT >= 28) scroll.setAccessibilityPaneTitle(getString(page.label));
        if (page == Page.HOME) home(context); else preview(context, page);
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

        FrameLayout tile = new FrameLayout(context);
        tile.setBackground(shape(0xFF16333E, 24));
        tile.setClipToOutline(true);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        identity.addView(tile, new LinearLayout.LayoutParams(dp(76), dp(76)));
        ImageView glyph = new ImageView(context);
        glyph.setBackgroundResource(R.drawable.hundredgram_tile);
        glyph.setImageResource(R.drawable.hundredgram_mark);
        glyph.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(glyph, new FrameLayout.LayoutParams(MATCH, MATCH));
        TextView name = label(context, getString(R.string.hg_hub_name), 24, Tone.INK, true);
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
        for (Page category : Page.values()) {
            if (category != Page.HOME) action(categories, category.label, category.icon, () -> open(category));
        }
        action(categories, R.string.hg_hub_plugins, R.drawable.hg_plugin_mark, this::plugins);
        section(R.string.hg_hub_links);
        LinearLayout links = card();
        action(links, R.string.hg_hub_source, R.drawable.hg_hub_code, R.string.hg_hub_source_value, () -> Browser.openUrl(getParentActivity(), SOURCE));
        action(links, R.string.hg_hub_docs, R.drawable.hg_hub_docs, R.string.hg_hub_docs_value, () -> Browser.openUrl(getParentActivity(), GUIDE));
    }

    private void plugins() { PluginManagerActivity.open(getParentActivity()); }

    private void preview(Context context, Page page) {
        section(R.string.hg_hub_preview);
        caption(R.string.hg_hub_preview_note);
        switch (page) {
            case GHOST:
                section(R.string.hg_hub_ghost);
                group(R.string.hg_hub_ghost, R.string.hg_hub_ghost_read);
                separate(); group(R.string.hg_hub_ghost_queue);
                separate(); group(R.string.hg_hub_ghost_silent, R.string.hg_hub_ghost_stories);
                break;
            case SPY:
                section(R.string.hg_hub_spy_messages);
                group(R.string.hg_hub_spy_deleted, R.string.hg_hub_spy_edits, R.string.hg_hub_spy_exclusions);
                section(R.string.hg_hub_spy_media);
                group(R.string.hg_hub_spy_save_media, R.string.hg_hub_spy_folder, R.string.hg_hub_spy_storage);
                section(R.string.hg_hub_spy_status);
                group(R.string.hg_hub_spy_read, R.string.hg_hub_spy_online);
                break;
            case CUSTOM:
                section(R.string.hg_hub_custom_markers);
                group(R.string.hg_hub_custom_deleted, R.string.hg_hub_custom_edited, R.string.hg_hub_custom_colors);
                section(R.string.hg_hub_custom_nav);
                group(R.string.hg_hub_custom_pill, R.string.hg_hub_custom_gestures);
                caption(R.string.hg_hub_custom_note);
                separate(); group(R.string.hg_hub_custom_tools);
                break;
            case FILTERS:
                section(R.string.hg_hub_filters);
                LinearLayout empty = card();
                TextView message = label(context, getString(R.string.hg_hub_no_filters), 16, Tone.SOFT, false);
                message.setPadding(dp(16), dp(16), dp(16), dp(16));
                empty.addView(message);
                break;
            default: break;
        }
        separate();
        action(card(), R.string.hg_hub_go_plugins, R.drawable.hg_plugin_mark, this::plugins);
    }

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

    private void caption(int res) {
        TextView note = label(body.getContext(), getString(res), 14, Tone.SOFT, false);
        edges(note, 14, 6, 14, 5);
        body.addView(note, new LinearLayout.LayoutParams(MATCH, WRAP));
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

    private void separate() {
        View space = new View(body.getContext());
        space.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        body.addView(space, new LinearLayout.LayoutParams(1, dp(10)));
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
        action(card, res, icon, 0, click);
    }

    private void action(LinearLayout card, int res, int icon, int trailingValue, Runnable click) {
        divider(card, 56);
        Context c = card.getContext();
        LinearLayout row = row(card);
        RippleDrawable touch = new RippleDrawable(ColorStateList.valueOf(color(Tone.PRESS)), null, shape(Color.WHITE, 0));
        row.setBackground(touch);
        bind(() -> touch.setColor(ColorStateList.valueOf(color(Tone.PRESS))));
        row.setContentDescription(trailingValue == 0 ? getString(res) : getString(res) + ", " + getString(trailingValue));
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
        if (trailingValue != 0) {
            TextView value = label(c, getString(trailingValue), 14, Tone.ACCENT, false);
            edges(value, 8, 9, 0, 9);
            value.setGravity(endGravity() | Gravity.CENTER_VERTICAL);
            value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            next(row, value, new LinearLayout.LayoutParams(WRAP, WRAP));
        }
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

    private void group(int... labels) {
        LinearLayout group = card();
        for (int id : labels) {
            divider(group, 16);
            LinearLayout row = row(group);
            // Disabled previews are not widgets: TalkBack can read the labels; no fake switch or slider actions.
            row.setEnabled(false);
            TextView name = label(group.getContext(), getString(id), 16, Tone.SOFT, false);
            edges(name, 0, 9, 8, 9);
            next(row, name, new LinearLayout.LayoutParams(0, WRAP, 1));
            if (id == R.string.hg_hub_custom_colors) {
                for (int i = 0; i < 3; i++) dot(row, i);
            } else if (id == R.string.hg_hub_spy_storage) {
                View rule = new View(group.getContext());
                rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                GradientDrawable line = shape(color(Tone.LINE), 2);
                bind(() -> line.setColor(color(Tone.LINE)));
                rule.setBackground(line);
                next(row, rule, new LinearLayout.LayoutParams(dp(44), dp(3)));
            } else {
                // A short, neutral dash means unavailable; never render a fabricated on/off value.
                TextView unavailable = label(group.getContext(), "\u2014", 16, Tone.SOFT, false);
                unavailable.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                next(row, unavailable, new LinearLayout.LayoutParams(WRAP, WRAP));
            }
        }
    }

    private void dot(LinearLayout row, int i) {
        final int[] hues = { 0xFF829699, 0xFFAD9390, 0xFF9097A9 };
        View v = new View(row.getContext());
        v.setBackground(shape(hues[i], 6));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(12), dp(12));
        margins(size, 4, 0);
        next(row, v, size);
    }

    @Override public void clearViews() {
        super.clearViews();
        recolor.clear();
        barContent = null;
        body = null;
    }
}
