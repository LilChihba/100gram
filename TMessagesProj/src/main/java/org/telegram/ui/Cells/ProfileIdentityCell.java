package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.PopupWindow;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

import java.util.function.Supplier;

/** The number and the registration calendar are independent accessible actions. */
public final class ProfileIdentityCell extends LinearLayout {
    private final Theme.ResourcesProvider colors;
    private final LinearLayout copy;
    private final TextView number, caption;
    private final ImageButton calendar;
    private int primary, secondary, selector;
    private boolean colorsSet;
    private long boundId;
    private PopupWindow registrationHint;
    private final Runnable hideRegistrationHint = this::dismissRegistrationHint;

    public ProfileIdentityCell(Context context, Theme.ResourcesProvider colors, Runnable onCopy, Supplier<CharSequence> onCalendar) {
        super(context);
        this.colors = colors;
        final boolean rtl = LocaleController.isRTL;
        setOrientation(HORIZONTAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(dp(60));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        copy = new LinearLayout(context);
        copy.setOrientation(VERTICAL);
        copy.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(18), dp(6), dp(18), dp(6));
        copy.setMinimumHeight(dp(60));
        copy.setFocusable(true);
        copy.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        copy.setOnClickListener(v -> onCopy.run());
        number = text(context, 16, rtl);
        caption = text(context, 13, rtl);
        caption.setText(getString(R.string.hg_profile_telegram_id));
        copy.addView(number);
        copy.addView(caption);

        calendar = new ImageButton(context);
        calendar.setScaleType(ImageView.ScaleType.CENTER);
        calendar.setImageResource(R.drawable.msg_calendar);
        calendar.setContentDescription(getString(R.string.hg_profile_registration));
        calendar.setOnClickListener(v -> showRegistrationHint(onCalendar.get()));
        calendar.setFocusable(true);
        LayoutParams cp = new LayoutParams(0, -2, 1f);
        LayoutParams cal = new LayoutParams(dp(48), dp(48));
        if (rtl) cal.leftMargin = dp(6); else cal.rightMargin = dp(6);
        if (!rtl) addView(copy, cp);
        addView(calendar, cal);
        if (rtl) addView(copy, cp);
        updateColors();
    }

    private static TextView text(Context context, int size, boolean rtl) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    public void bind(long id) {
        if (boundId != id) dismissRegistrationHint();
        boundId = id;
        String value = Long.toString(id); // Keep the full 64-bit ID, without separators.
        number.setText(value);
        copy.setContentDescription(getString(R.string.hg_profile_copy_id) + ": " + value);
    }

    /** A lightweight, tap-only bubble anchored to the calendar; never opens a dialog or activity. */
    private void showRegistrationHint(CharSequence message) {
        dismissRegistrationHint();
        if (TextUtils.isEmpty(message) || !calendar.isAttachedToWindow()) return;
        final boolean rtl = LocaleController.isRTL;
        final TextView label = new TextView(getContext());
        label.setText(message);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setTextColor(Theme.getColor(Theme.key_undo_infoColor, colors));
        label.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        label.setTextDirection(rtl ? TEXT_DIRECTION_FIRST_STRONG_RTL : TEXT_DIRECTION_FIRST_STRONG_LTR);
        label.setPadding(dp(13), dp(10), dp(13), dp(10));
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);

        final int width = Math.min(dp(300), Math.max(dp(120), getResources().getDisplayMetrics().widthPixels - dp(24)));
        final PopupWindow hint = new PopupWindow(label, width, LayoutParams.WRAP_CONTENT, false);
        hint.setBackgroundDrawable(Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_undo_background, colors)));
        hint.setElevation(dp(4));
        hint.setOutsideTouchable(true);
        hint.setClippingEnabled(true);
        hint.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        label.setOnClickListener(v -> dismissRegistrationHint());
        hint.setOnDismissListener(() -> {
            if (registrationHint == hint) {
                registrationHint = null;
                calendar.removeCallbacks(hideRegistrationHint);
            }
        });
        registrationHint = hint;
        try {
            // The platform positions and clips the non-modal popup around this exact anchor.
            hint.showAsDropDown(calendar, 0, dp(4), rtl ? Gravity.LEFT : Gravity.RIGHT);
        } catch (WindowManager.BadTokenException ignored) {
            dismissRegistrationHint();
            return;
        }
        calendar.announceForAccessibility(message);
        calendar.postDelayed(hideRegistrationHint, 6500);
    }

    public void dismissRegistrationHint() {
        calendar.removeCallbacks(hideRegistrationHint);
        PopupWindow hint = registrationHint;
        registrationHint = null;
        if (hint != null) hint.dismiss();
    }

    @Override protected void onDetachedFromWindow() {
        dismissRegistrationHint();
        super.onDetachedFromWindow();
    }

    private void updateColors() {
        int p = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors);
        int s = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, colors);
        int r = Theme.getColor(Theme.key_listSelector, colors);
        if (colorsSet && primary == p && secondary == s && selector == r) return;
        colorsSet = true;
        primary = p; secondary = s; selector = r;
        number.setTextColor(p); caption.setTextColor(s); calendar.setColorFilter(s);
        copy.setBackground(Theme.createSelectorDrawable(r, 2));
        calendar.setBackground(Theme.createSelectorDrawable(r, 1));
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        updateColors();
        super.dispatchDraw(canvas);
    }
}
