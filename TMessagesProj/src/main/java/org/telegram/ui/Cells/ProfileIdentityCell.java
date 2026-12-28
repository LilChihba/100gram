package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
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
import org.telegram.messenger.hundredgram.ManualRegistrationLookup;
import org.telegram.ui.ActionBar.Theme;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The number and the registration calendar are independent accessible actions. */
public final class ProfileIdentityCell extends LinearLayout {
    private final Theme.ResourcesProvider colors;
    private final LinearLayout copy;
    private final TextView number, caption, externalNotice;
    private final ImageButton calendar;
    private int primary, secondary, selector;
    private boolean colorsSet;
    private long boundId;
    private ProfileRegistrationHint registrationHint;
    private Runnable onHintClosed;
    private final BooleanSupplier externalAvailable;
    private final Consumer<ProfileIdentityCell> onUnavailable;
    private boolean lookupRunning;
    private final Consumer<ProfileIdentityCell> onDetach;
    private final Runnable hideRegistrationHint = this::closeRegistrationHintByUser;

    public ProfileIdentityCell(Context context, Theme.ResourcesProvider colors, Runnable onCopy, Supplier<CharSequence> onCalendar,
                               Supplier<FrameLayout> hintHost, BooleanSupplier externalAvailable,
                               Consumer<ProfileIdentityCell> onUnavailable,
                               Consumer<ProfileIdentityCell> onDetach) {
        super(context);
        this.colors = colors;
        this.externalAvailable = externalAvailable;
        this.onUnavailable = onUnavailable;
        this.onDetach = onDetach;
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

        // A visible disclosure belongs outside the ID-copy hit area. It may wrap at large font sizes
        // without pushing the calendar out of the shared fixed trailing slot.
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(VERTICAL);
        column.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        column.addView(copy, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        externalNotice = new TextView(context);
        externalNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        externalNotice.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
        externalNotice.setText(getString(R.string.hg_profile_registration_manual_notice));
        externalNotice.setPadding(dp(18), 0, dp(8), dp(8));
        if (rtl) externalNotice.setPadding(dp(8), 0, dp(18), dp(8));
        externalNotice.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES); // Read the visible notice independently; calendar has full action disclosure.
        externalNotice.setVisibility(GONE);
        column.addView(externalNotice, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        calendar = new ImageButton(context);
        calendar.setScaleType(ImageView.ScaleType.CENTER);
        calendar.setImageResource(R.drawable.msg_calendar);
        calendar.setContentDescription(getString(R.string.hg_profile_registration));
        calendar.setOnClickListener(v -> {
            // Never disclose an ID from a click whose external-action label was not already visible.
            boolean advertisedBeforeTap = isExternalActionAdvertised();
            refreshRegistrationAction();
            ManualRegistrationLookup.dispatchCalendarTap(advertisedBeforeTap, isExternalActionAdvertised(), lookupRunning,
                    () -> this.onUnavailable.accept(this), () -> {
                        closeRegistrationHintByUser();
                        showRegistrationHint(onCalendar.get(), hintHost.get(), null, null, null);
                    });
        });
        calendar.setFocusable(true);
        LayoutParams cp = new LayoutParams(0, -2, 1f);
        // Match TextDetailCell's native QR slot, using physical margins for Telegram's locale RTL.
        LayoutParams cal = new LayoutParams(dp(TextDetailCell.TRAILING_ACTION_SIZE_DP), dp(TextDetailCell.TRAILING_ACTION_SIZE_DP));
        if (rtl) cal.leftMargin = dp(TextDetailCell.TRAILING_ACTION_END_INSET_DP);
        else cal.rightMargin = dp(TextDetailCell.TRAILING_ACTION_END_INSET_DP);
        if (!rtl) addView(column, cp);
        addView(calendar, cal);
        if (rtl) addView(column, cp);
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
        if (boundId != id) {
            onDetach.accept(this);
            dismissRegistrationHint();
        }
        boundId = id;
        String value = Long.toString(id); // Keep the full 64-bit ID, without separators.
        number.setText(value);
        copy.setContentDescription(getString(R.string.hg_profile_copy_id) + ": " + value);
        refreshRegistrationAction();
    }

    /** Local eligibility only: binding or attachment cannot start a request. */
    private void refreshRegistrationAction() {
        boolean external = boundId > 0 && externalAvailable.getAsBoolean();
        int visibility = external ? VISIBLE : GONE;
        if (externalNotice.getVisibility() != visibility) {
            externalNotice.setVisibility(visibility);
            calendar.setContentDescription(getString(external ?
                    R.string.hg_profile_registration_manual_calendar : R.string.hg_profile_registration));
        }
    }

    public boolean isExternalActionAdvertised() {
        if (lookupRunning || !isBoundTo(boundId) || !externalNotice.isShown()) return false;
        Rect visible = new Rect();
        // A partially clipped disclosure cannot authorize a direct transfer, even if the icon is visible.
        return externalNotice.getVisibility() == VISIBLE && externalNotice.getWidth() > 0
                && externalNotice.getHeight() > 0 && externalNotice.getLocalVisibleRect(visible)
                && visible.width() == externalNotice.getWidth() && visible.height() == externalNotice.getHeight();
    }

    public void setRegistrationLookupRunning(boolean running) {
        lookupRunning = running;
        calendar.setEnabled(!running);
        refreshRegistrationAction();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshRegistrationAction();
    }

    /** Anchored in the existing profile hierarchy: no separate window/token or hidden accessibility root. */
    public boolean isBoundTo(long id) {
        return boundId == id && id > 0 && isAttachedToWindow() && calendar.isAttachedToWindow();
    }

    public void showRegistrationHint(CharSequence message, FrameLayout host,
                                     CharSequence actionLabel, Runnable action, Runnable onClosed) {
        dismissRegistrationHint();
        if (TextUtils.isEmpty(message)) message = getString(R.string.hg_profile_registration_unknown);
        if (!calendar.isAttachedToWindow()) return;
        calendar.announceForAccessibility(message);
        if (host == null || !host.isAttachedToWindow()) return;
        ProfileRegistrationHint hint = new ProfileRegistrationHint(getContext(), colors, calendar,
                message, actionLabel, action, this::dismissRegistrationHint);
        registrationHint = hint;
        onHintClosed = onClosed;
        host.addView(hint, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        hint.bringToFront();
        int duration = onClosed != null ? 20000 : 10000;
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
        if (registrationHint == target) closeRegistrationHintByUser();
    }

    private void closeRegistrationHintByUser() {
        Runnable closed = onHintClosed;
        dismissRegistrationHint();
        if (closed != null) closed.run();
    }

    public void dismissRegistrationHint() {
        onHintClosed = null;
        calendar.removeCallbacks(hideRegistrationHint);
        ProfileRegistrationHint hint = registrationHint;
        registrationHint = null;
        if (hint != null && hint.getParent() instanceof ViewGroup) {
            ((ViewGroup) hint.getParent()).removeView(hint);
        }
    }

    @Override protected void onDetachedFromWindow() {
        onDetach.accept(this);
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
        number.setTextColor(p); caption.setTextColor(s); externalNotice.setTextColor(s); calendar.setColorFilter(s);
        copy.setBackground(Theme.createSelectorDrawable(r, 2));
        calendar.setBackground(Theme.createSelectorDrawable(r, 1));
        calendar.setPadding(0, 0, 0, 0);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        updateColors();
        super.dispatchDraw(canvas);
    }
}
