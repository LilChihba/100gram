package org.telegram.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;




import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.HundredAppearance.*;

/** One scrollable appearance page. Previews and controls read the same values as the app. */
final class AppearancePanel extends LinearLayout {
    private final HundredGramSettingsActivity host;
    private LinearLayout group;
    private boolean expanded;
    private int ink, soft, accent, surface, line;
    private Preview avatarPreview;
    private TextView avatarBadge;

    AppearancePanel(Context context, HundredGramSettingsActivity host) {
        super(context);
        this.host = host;
        setOrientation(VERTICAL);
        refresh();
    }

    private void change(String key, Object value) {
        save(key, value);
        if ("graphite".equals(key)) {
            // Rebind existing views and system bars without reloading the chat wallpaper.
            Theme.refreshThemeColors(false, true);
        }
        host.appearanceChanged();
        refresh();
    }

    void refresh() {
        removeAllViews();
        ink = host.lookInk();
        soft = host.lookSoft();
        accent = host.lookAccent();
        surface = host.lookSurface();
        line = host.lookLine();
        group = null;
        section(R.string.hg_look_avatar);
        slider(true);
        avatarPreview = preview(0, 100);
        toggle(R.string.hg_look_unified, "unified", unified, R.string.hg_look_unified_tip);
        note(R.string.hg_look_unified_note);

        section(R.string.hg_look_list);
        preview(1, 94);
        toggle(R.string.hg_look_snow, "snow", snow, R.string.hg_look_snow_note);
        toggle(R.string.hg_look_center, "center", center);
        toggle(R.string.hg_look_stories, "stories", storiesHidden, R.string.hg_look_stories_tip);
        toggle(R.string.hg_look_fab, "fab", fabHidden, R.string.hg_look_fab_tip);
        toggle(R.string.hg_look_search, "search", searchHidden, R.string.hg_look_search_tip);
        toggle(R.string.hg_look_mini, "mini", mini, R.string.hg_look_mini_tip);
        row(R.string.hg_look_title, 0, brand(), 0, this::editTitle);
        note(R.string.hg_look_title_note);

        section(R.string.hg_look_folders);
        preview(2, 72);
        choice(R.string.hg_look_labels, "folders", folders, R.string.hg_look_names, R.string.hg_look_both, R.string.hg_look_icons);
        choice(R.string.hg_look_counters, "counters", counters, R.string.hg_look_all, R.string.hg_look_some, R.string.hg_look_none);
        toggle(R.string.hg_look_hide, "hideAll", hideAll);
        if (folders != 0) {
            int account=host.getCurrentAccount();
            for (var filter : host.getMessagesController().getDialogFilters()) {
                String name=filter.isDefault()?getString(R.string.hg_look_all):filter.name;
                row(R.string.hg_look_folder_icon,0,name,HgChatLabels.icon(account,filter),
                    ()->pickFolderIcon(account,filter,name));
            }
        }
        note(R.string.hg_look_folder_note);

        section(0);
        row(R.string.hg_look_nav, R.string.hg_look_nav_note, null, R.drawable.msg_folders, () -> host.presentFragment(new HgNavigation()));
        LinearLayout app = row(R.string.hg_look_app, HgLauncherPicker.currentTitle(), null, R.drawable.msg_palette,
                () -> host.presentFragment(new HgLauncherPicker(this::refresh)));
        app.addView(HgLauncherPicker.currentPreview(getContext()), dp(34), dp(34));
        row(R.string.hg_look_sets, R.string.IconPacksInfo, null, R.drawable.msg_customize, () -> host.presentFragment(new HgIconPacksActivity()));
        row(R.string.hg_look_pill, R.string.PillStackPillsInfo, null, R.drawable.msg_search, () -> host.presentFragment(new com.exteragram.messenger.pillstack.ui.PillStackPreferencesActivity()));

        section(R.string.hg_hub_appearance);
        LinearLayout styles = horizontal();
        styles.setPadding(dp(12), dp(12), dp(12), dp(12));
        for (int i = 0; i < 2; i++) {
            boolean rounded = i == 1;
            Preview item = new Preview(3 + i);
            item.setContentDescription(getString(rounded ? R.string.hg_look_rect : R.string.hg_look_round));
            item.setSelected(rounded == md(5));
            item.setOnClickListener(v -> setMaterial(5, rounded));
            styles.addView(item, new LayoutParams(0, dp(84), 1));
        }
        group.addView(styles);
        toggle(R.string.hg_look_fonts, "useSystemBoldFont", SharedConfig.useSystemBoldFont);
        toggle(R.string.hg_look_emoji, "useSystemEmoji", SharedConfig.useSystemEmoji);
        LinearLayout master = row(R.string.hg_look_material, 0, Integer.bitCount(mask) + "/8 " + (expanded ? "⌃" : "⌄"), 0, () -> {
            expanded = !expanded;
            refresh();
        });
        Indicator power = new Indicator(material, false);
        power.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        checkable(power, material);
        power.setContentDescription(getString(R.string.hg_look_material));
        power.setOnClickListener(v -> {
            if (!material && mask == 0) save("mask", 7);
            change("material", !material);
        });
        master.addView(power, dp(54), dp(48));
        if (expanded) {
            int[] names = {R.string.hg_look_md0, R.string.hg_look_md1, R.string.hg_look_md2, R.string.hg_look_md3, R.string.hg_look_md4, R.string.hg_look_md5, R.string.hg_look_md6, R.string.hg_look_md7};
            for (int i = 0; i < names.length; i++) {
                int bit = i;
                boolean checked = (mask & (1 << bit)) != 0;
                LinearLayout option = row(names[i], 0, null, 0, () -> setMaterial(bit, !checked));
                option.setPaddingRelative(dp(48), 0, dp(12), 0);
                option.addView(new Indicator(checked, true), 0, new LayoutParams(dp(42), dp(44)));
                checkable(option, checked);
            }
        }
        toggle(R.string.hg_look_sticky, "sticky", sticky, R.string.hg_look_sticky_tip);
        toggle(R.string.hg_look_themes, "themes", themes);
        note(R.string.hg_look_themes_note);

        section(R.string.hg_look_sections);
        slider(false);
        toggle(R.string.hg_look_separate, "separate", separate, R.string.hg_look_separate_tip);
        choice(R.string.hg_look_divider, "divider", divider, R.string.hg_look_line, R.string.hg_look_full, R.string.hg_look_none);

        section(R.string.hg_look_blur);
        choice(R.string.hg_look_stroke, "stroke", stroke, R.string.hg_look_glints, R.string.hg_look_line, R.string.hg_look_none);
        toggle(R.string.hg_look_glass, "glass", glass, R.string.hg_look_glass_note);
        toggle(R.string.hg_look_message_blur, "messageMenuBlur", messageMenuBlur, R.string.hg_look_message_blur_note);
        toggle(R.string.hg_look_force, "blur", forceBlur);
        note(R.string.hg_look_force_note);

        section(0);
        toggle(R.string.hg_look_graphite, "graphite", graphite, R.string.hg_look_graphite_note);
    }

    private void setMaterial(int bit, boolean enabled) {
        int next = enabled ? mask | (1 << bit) : mask & ~(1 << bit);
        save("mask", next);
        change("material", next != 0 && (enabled || material));
    }

    private String brand() {
        return HgChatLabels.title(host.getCurrentAccount(), titleMode);
    }

    private void editTitle() {
        android.widget.RadioGroup group = new android.widget.RadioGroup(getContext());
        group.setPadding(dp(20),0,dp(20),dp(10));
        int[] labels = {R.string.hg_look_brand, R.string.hg_look_username, R.string.hg_look_name,
                R.string.hg_look_chats, R.string.hg_look_custom};
        for (int i=0; i<labels.length; i++) {
            android.widget.RadioButton button = new android.widget.RadioButton(getContext());
            button.setId(i+1);
            button.setTextColor(ink);
            button.setTextSize(16);
            button.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
            button.setPaddingRelative(dp(8),0,0,0);
            button.setText(getString(labels[i]));
            group.addView(button,-1,dp(46));
        }
        group.check(titleMode+1);
        EditText input = new EditText(getContext());
        input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setTextColor(ink);
        input.setHintTextColor(soft);
        input.setHint(getString(R.string.hg_look_custom));
        input.setText(title);
        input.setSelection(input.length());
        input.setOnFocusChangeListener((v,focused)->{if(focused)group.check(5);});
        input.setOnClickListener(v->group.check(5));
        group.addView(input,-1,dp(50));
        TextView sample = text(brand(),16,accent);
        group.addView(sample,-1,dp(36));
        group.setOnCheckedChangeListener((g,id)->{
            if(id!=5)input.clearFocus();
            sample.setText(id==5 ? input.getText() : HgChatLabels.title(host.getCurrentAccount(),id-1));
        });
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){group.check(5);sample.setText(s);}
            public void afterTextChanged(android.text.Editable s){}
        });
        group.setFocusableInTouchMode(true);
        group.requestFocus();
        host.showDialog(new AlertDialog.Builder(getContext(),host.getResourceProvider()).setTitle(getString(R.string.hg_look_title)).setView(group)
                .setPositiveButton(getString(R.string.Save), (d, i) -> {
                    int mode = group.getCheckedRadioButtonId()-1;
                    String custom = input.getText().toString().trim();
                    save("title",custom);
                    change("titleMode",mode==4 && custom.isEmpty()?0:mode);
                })
                .setNegativeButton(getString(R.string.Cancel), null).create());
    }

    private void pickFolderIcon(int account,org.telegram.messenger.MessagesController.DialogFilter filter,String name){
        LinearLayout grid=new LinearLayout(getContext());
        grid.setOrientation(VERTICAL);
        grid.setPadding(dp(12),dp(8),dp(12),dp(8));
        AlertDialog dialog=new AlertDialog.Builder(getContext(),host.getResourceProvider())
            .setTitle(name).setView(grid).setNegativeButton(getString(R.string.Cancel),null)
            .setPositiveButton(getString(R.string.DistanceUnitsAutomatic),(d,i)->{
                HgChatLabels.select(account,filter,null);host.appearanceChanged();refresh();
            }).create();
        int active=HgChatLabels.icon(account,filter);
        LinearLayout line=null;
        for(int i=0;i<HgChatLabels.SYMBOLS.length;i++){
            if(i%6==0){line=new LinearLayout(getContext());grid.addView(line,-1,dp(48));}
            int res=HgChatLabels.DRAWABLES[i];
            String symbol=HgChatLabels.SYMBOLS[i];
            ImageView image=new ImageView(getContext());
            image.setPadding(dp(8),dp(8),dp(8),dp(8));
            image.setImageResource(res);image.setColorFilter(active==res?accent:ink);
            image.setContentDescription(symbol);image.setSelected(active==res);
            if(active==res)image.setBackground(Theme.createRoundRectDrawable(dp(12),ColorUtils.setAlphaComponent(accent,40)));
            image.setOnClickListener(v->{
                HgChatLabels.select(account,filter,symbol);
                dialog.dismiss();host.appearanceChanged();refresh();
            });
            line.addView(image,new LayoutParams(0,-1,1));
        }
        host.showDialog(dialog);
    }

    private void choice(int name, String key, int selected, int... options) {
        picker(name, 0, 0, key, selected, options);
    }

    private void picker(int name, int hint, int icon, String key, int selected, int... options) {
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) labels[i] = getString(options[i]);
        row(name, hint, hint == 0 ? labels[selected] : null, icon, () ->
                host.showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(name))
                        .setItems(labels, (d, i) -> change(key, i)).create()));
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(getContext());
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return t;
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void section(int name) {
        boolean first = group == null;
        group = new LinearLayout(getContext());
        group.setOrientation(VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surface);
        bg.setCornerRadius(dp(radius));
        group.setBackground(bg);
        group.setClipToOutline(true);
        if (name != 0) {
            TextView label = text(getString(name), 14, accent);
            label.setTypeface(Typeface.create("sans-serif-medium", 0));
            boolean inside = first || !separate;
            int edge = dp(inside ? 20 : 12);
            if (first) {
                LinearLayout header = horizontal();
                header.setPadding(edge, dp(16), edge, dp(4));
                label.setPaddingRelative(0, 0, dp(6), 0);
                header.addView(label);
                avatarBadge = text(String.valueOf(avatar), 12, accent);
                GradientDrawable badge = new GradientDrawable();
                badge.setCornerRadius(dp(4));
                badge.setColor(ColorUtils.setAlphaComponent(accent, 36));
                avatarBadge.setBackground(badge);
                avatarBadge.setPadding(dp(6), 0, dp(6), 0);
                header.addView(avatarBadge);
                group.addView(header);
            } else {
                label.setPadding(edge, dp(inside ? 16 : 12), edge, dp(inside ? 6 : 10));
                (inside ? group : this).addView(label);
            }
        }
        LayoutParams lp = new LayoutParams(-1, -2);
        lp.topMargin = dp(first ? 0 : name == 0 || !separate ? 16 : 4);
        addView(group, lp);
    }

    private void note(int name) {
        TextView note = text(getString(name), 13, soft);
        note.setPadding(dp(12), dp(10), dp(12), dp(8));
        addView(note);
    }

    private LinearLayout row(int name, int hint, String value, int icon, Runnable click) {
        if (divider != 2 && group.getChildCount() > 0) {
            View rule = new View(getContext());
            rule.setBackgroundColor(line);
            LayoutParams params = new LayoutParams(-1, 1);
            params.setMarginStart(dp(divider == 1 ? 0 : icon == 0 ? 20 : 60));
            group.addView(rule, params);
        }
        LinearLayout row = horizontal();
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(20), 0, dp(18), 0);
        row.setBackground(Theme.createSelectorDrawable(ColorUtils.setAlphaComponent(ink, 24), 2));
        if (icon != 0) {
            ImageView image = new ImageView(getContext());
            image.setImageResource(icon);
            image.setColorFilter(soft);
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            LayoutParams lp = new LayoutParams(dp(24), dp(24));
            lp.setMarginEnd(dp(16));
            row.addView(image, lp);
        }
        LinearLayout labels = new LinearLayout(getContext());
        labels.setOrientation(VERTICAL);
        labels.setPaddingRelative(0, dp(10), dp(6), dp(10));
        labels.addView(text(getString(name), 16, ink));
        if (hint != 0) {
            TextView desc = text(getString(hint), 13, soft);
            desc.setPadding(0, dp(3), 0, 0);
            labels.addView(desc);
        }
        row.addView(labels, new LayoutParams(0, -2, 1));
        if (value != null) {
            TextView detail = text(value, 15, accent);
            detail.setMaxWidth(dp(132));
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(detail);
        }
        row.setOnClickListener(v -> click.run());
        group.addView(row, -1, -2);
        return row;
    }

    private void toggle(int name, String key, boolean state, int... hint) {
        LinearLayout row = row(name, hint.length == 0 ? 0 : hint[0], null, 0, () -> change(key, !state));
        row.addView(new Indicator(state, false), dp(42), dp(44));
        checkable(row, state);
    }

    private void checkable(View v, boolean checked) {
        v.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(checked);
            }
        });
    }

    private final class Indicator extends View {
        private final boolean checked, small;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Indicator(boolean state, boolean small) {
            super(AppearancePanel.this.getContext());
            checked = state;
            this.small = small;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            p.setColor(checked ? accent : soft);
            p.setStyle(checked ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.5f));
            if (small) {
                c.drawCircle(x, y, dp(9), p);
                if (checked) {
                    p.setColor(Color.WHITE);
                    c.drawLine(x - dp(5), y, x - dp(1), y + dp(4), p);
                    c.drawLine(x - dp(1), y + dp(4), x + dp(5), y - dp(4), p);
                }
            } else {
                c.drawRoundRect(x - dp(19), y - dp(11.5f), x + dp(19), y + dp(11.5f), dp(12), dp(12), p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(checked ? surface : soft);
                c.drawCircle(x + (checked ? dp(8) : -dp(8)), y, dp(checked ? 9 : 6), p);
            }
        }
    }

    private void slider(boolean avatars) {
        LinearLayout captions = horizontal();
        captions.setPadding(dp(20), dp(12), dp(20), 0);
        int start = avatars ? avatar : radius;
        TextView value = avatars ? avatarBadge : text(start + " dp", 13, accent);
        captions.addView(text(getString(avatars ? R.string.hg_look_square : R.string.hg_look_off), 13, soft), new LayoutParams(0, -2, 1));
        if (!avatars) captions.addView(value);
        TextView end = text(getString(avatars ? R.string.hg_look_circle : R.string.hg_look_max), 13, soft);
        end.setGravity(Gravity.END);
        captions.addView(end, new LayoutParams(0, -2, 1));
        group.addView(captions);
        SeekBar bar = new SeekBar(getContext()) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override protected synchronized void onDraw(Canvas canvas) {
                float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
                float center = getHeight() / 2f, r = dp(4);
                float thumb = left + (right - left) * getProgress() / getMax();
                canvas.save();
                if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, getWidth() / 2f, center);
                paint.setColor(ColorUtils.blendARGB(surface, ink, .16f));
                if (thumb + dp(6) < right) canvas.drawRoundRect(thumb + dp(6), center - r, right, center + r, r, r, paint);
                paint.setColor(accent);
                if (thumb - dp(6) > left) canvas.drawRoundRect(left, center - r, thumb - dp(6), center + r, r, r, paint);
                canvas.drawRoundRect(thumb - dp(1.6f), center - dp(12), thumb + dp(1.6f), center + dp(12), dp(2), dp(2), paint);
                canvas.restore();
            }
        };
        bar.setContentDescription(getString(avatars ? R.string.hg_look_avatar : R.string.hg_look_sections));
        bar.setMax(28);
        bar.setProgress(start);
        bar.setPadding(dp(20), 0, dp(20), 0);
        bar.setThumb(null);

        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int n, boolean user) {
                if (!user) return;
                save(avatars ? "avatar" : "radius", n);
                host.appearanceChanged();
                value.setText(n + (avatars ? "" : " dp"));
                if (avatars) avatarPreview.invalidate();
                else for (int i = 0; i < getChildCount(); i++) {
                    if (getChildAt(i).getBackground() instanceof GradientDrawable) {
                        ((GradientDrawable) getChildAt(i).getBackground()).setCornerRadius(dp(n));
                    }
                }
            }
        });
        group.addView(bar, -1, dp(40));
    }

    private Preview preview(int kind, int height) {
        Preview view = new Preview(kind);
        group.addView(view, -1, dp(height));
        return view;
    }

    private final class Preview extends View {
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Preview(int kind) {
            super(AppearancePanel.this.getContext());
            this.kind = kind;
        }

        private void box(Canvas c, float x, float y, float w, float h, float r, int color) {
            p.setColor(color);
            c.drawRoundRect(x, y, x + w, y + h, r, r, p);
        }

        @Override protected void onDraw(Canvas c) {
            float density = getResources().getDisplayMetrics().density;
            c.scale(density, density);
            float edge = kind >= 3 ? 8 : 20;
            float w = getWidth() / density - edge * 2;
            float h = kind == 0 ? 80 : kind == 2 ? 36 : kind == 1 ? 54 : 70;
            c.translate(edge, kind == 0 ? 0 : (getHeight() / density - h) / 2);
            int base = ColorUtils.blendARGB(surface, ink, .055f);
            int light = ColorUtils.blendARGB(base, ink, .16f);
            int dim = ColorUtils.blendARGB(base, ink, .09f);
            boolean selected = kind >= 3 && md(5) == (kind == 4);
            box(c, 0, 0, w, h, kind == 2 ? 18 : 13, selected ? accent : light);
            float b = selected ? 2 : .6f;
            box(c, b, b, w - b * 2, h - b * 2, kind == 2 ? 18 : 12, base);
            p.setTypeface(Typeface.create("sans-serif-medium", 0));
            if (kind == 0) {
                box(c, 11, 10, 60, 60, avatar * 27f / 28 + 3, 0xff55c891);
                box(c, 13, 12, 56, 56, avatar * 27f / 28 + 1, base);
                box(c, 15, 14, 52, 52, avatar * 26f / 28, light);
                box(c, 54, 53, 16, 16, 8, base);
                box(c, 57, 56, 10, 10, 5, accent);
                box(c, 84, 16, (w - 110) * .6f, 8, 4, light);
                box(c, w - 56, 16, 40, 8, 4, dim);
                box(c, 84, 37, (w - 110) * .8f, 8, 4, dim);
                box(c, 84, 55, (w - 110) * .56f, 8, 4, dim);
            } else if (kind == 1) {
                if (snow) {
                    p.setColor(0x88ffffff);
                    for (int i = 0; i < 80; i++) c.drawCircle(5 + (i * 73 % 113) * (w - 10) / 113,
                            4 + (i * i * 7 % 101) * 46f / 101, i % 4 == 0 ? 1 : .55f, p);
                }
                p.setTextSize(19);
                p.setColor(ink);
                String name = folders == 2 ? getString(R.string.hg_look_all) : brand();
                c.save();
                c.clipRect(12, 0, w - 36, h);
                c.drawText(name, center ? Math.max(12, (w - p.measureText(name)) / 2) : 18, 34, p);
                c.restore();
                if (!HgNavigation.drawer) for (int i = -1; i <= 1; i++) c.drawCircle(w - 23, 27 + i * 6, 1.8f, p);
            } else if (kind == 2) {
                float x = 4;
                c.clipRect(4, 0, w - 6, h);
                p.setTextSize(14);
                int[] labels = {R.string.hg_look_all, R.string.hg_look_personal, R.string.hg_look_work};
                for (int i = hideAll ? 1 : 0; i < 3; i++) {
                    boolean active = x == 4;
                    String name = folders == 2 ? "" : getString(labels[i]);
                    int iconWidth = folders==0?0:folders==1?23:19;
                    boolean count = i < 2 && (counters == 0 || counters == 1 && i != 0);
                    float width = p.measureText(name) + iconWidth + 22 + (count ? 26 : 0);
                    if (active) box(c, x, 4, width, 28, 14, ColorUtils.blendARGB(base, accent, .14f));
                    p.setColor(active ? accent : soft);
                    if (iconWidth>0) {
                        android.graphics.drawable.Drawable icon=getContext().getDrawable(i==0?R.drawable.filter_all:i==1?R.drawable.filter_private:R.drawable.filter_work).mutate();
                        icon.setTint(p.getColor());
                        icon.setBounds((int)x+10,9,(int)x+29,28);
                        icon.draw(c);
                    }
                    c.drawText(name, x + 10 + iconWidth, 23, p);
                    if (count) {
                        box(c, x + width - 29, 10, 22, 16, 8, active ? accent : soft);
                        p.setTextSize(11);
                        p.setColor(surface);
                        c.drawText(i == 0 ? "53" : "26", x + width - 24, 22, p);
                        p.setTextSize(14);
                    }
                    x += width;
                }
            } else {
                for (int i = 0; i < 2; i++) {
                    float y = 10 + 30 * i;
                    box(c, 10, y, 20, 20, avatar * .36f, dim);
                    box(c, 38, y + 3, Math.max(8, (w - 80) * .56f), 4, 2, light);
                    box(c, 38, y + 13, Math.max(8, w - 88), 4, 2, dim);
                }
                box(c, w - 40, 30, 29, 29, kind == 3 ? 15 : 9, accent);
                box(c, w - 32, 38, 13, 13, 7, Color.WHITE);
                box(c, w - 29, 44, 7, 1.5f, 1, accent);
                box(c, w - 26, 41, 1.5f, 7, 1, accent);
            }
        }
    }
}
