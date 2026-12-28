package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.os.Build;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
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
    private ProfileRegistrationHint registrationHint;
    private final Runnable hideRegistrationHint = this::dismissRegistrationHint;

    public ProfileIdentityCell(Context context, Theme.ResourcesProvider colors, Runnable onCopy, Supplier<CharSequence> onCalendar,
                               Supplier<FrameLayout> hintHost) {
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
        calendar.setOnClickListener(v -> showRegistrationHint(onCalendar.get(), hintHost.get()));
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

    /** Anchored in the existing profile hierarchy: no separate window/token or hidden accessibility root. */
    private void showRegistrationHint(CharSequence message, FrameLayout host) {
        dismissRegistrationHint();
        if (TextUtils.isEmpty(message)) message = getString(R.string.hg_profile_registration_unknown);
        if (!calendar.isAttachedToWindow()) return;
        calendar.announceForAccessibility(message);
        if (host == null || !host.isAttachedToWindow()) return;
        ProfileRegistrationHint hint = new ProfileRegistrationHint(getContext(), colors, calendar,
                message, this::dismissRegistrationHint);
        registrationHint = hint;
        host.addView(hint, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        hint.bringToFront();
        int duration = 10000;
        if (Build.VERSION.SDK_INT >= 29) {
            AccessibilityManager manager = getContext().getSystemService(AccessibilityManager.class);
            if (manager != null) {
                duration = manager.getRecommendedTimeoutMillis(duration,
                        AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
            }
        }
        calendar.postDelayed(hideRegistrationHint, duration);
    }

    private void dismissRegistrationHint(ProfileRegistrationHint target) {
        if (registrationHint == target) dismissRegistrationHint();
    }

    public void dismissRegistrationHint() {
        calendar.removeCallbacks(hideRegistrationHint);
        ProfileRegistrationHint hint = registrationHint;
        registrationHint = null;
        if (hint != null && hint.getParent() instanceof ViewGroup) {
            ((ViewGroup) hint.getParent()).removeView(hint);
        }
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
