package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.text.Layout;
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

        // Compact disclosure belongs to the trailing calendar action, not below the copied ID.
        // The text may wrap, but the calendar itself always occupies the native QR's fixed end slot.
        LinearLayout actionGroup = new LinearLayout(context);
        actionGroup.setOrientation(HORIZONTAL);
        actionGroup.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        actionGroup.setGravity(Gravity.CENTER_VERTICAL);
        actionGroup.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        externalNotice = new TextView(context);
        externalNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        externalNotice.setGravity((rtl ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        externalNotice.setText(getString(R.string.hg_profile_registration_manual_notice));
        externalNotice.setPadding(dp(4), dp(6), dp(4), dp(6));
        externalNotice.setSingleLine(false);
        externalNotice.setEllipsize(null);
        externalNotice.setMaxWidth(dp(124));
        externalNotice.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        externalNotice.setVisibility(GONE);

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
        LayoutParams notice = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (!rtl) actionGroup.addView(externalNotice, notice);
        actionGroup.addView(calendar, cal);
        if (rtl) actionGroup.addView(externalNotice, notice);
        if (!rtl) addView(copy, cp);
        addView(actionGroup, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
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

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Leave a reasonable width for the 64-bit ID and reserve the native end slot first.
        // With narrower rows the adjacent caption wraps; it never pushes or shrinks the icon.
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int room = Math.max(0, MeasureSpec.getSize(widthMeasureSpec)
                    - dp(TextDetailCell.TRAILING_ACTION_SIZE_DP) - dp(TextDetailCell.TRAILING_ACTION_END_INSET_DP));
            int copyReserve = Math.min(dp(136), (int) (room * 0.64f));
            int labelMax = Math.min(dp(124), Math.max(0, room - copyReserve));
            if (externalNotice.getMaxWidth() != labelMax) externalNotice.setMaxWidth(labelMax);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public boolean isExternalActionAdvertised() {
        if (lookupRunning || !isBoundTo(boundId) || !externalNotice.isShown()) return false;
        // A partially clipped or incomplete caption cannot authorize a direct transfer.
        // Check the actual laid-out text as well as the visible view rectangle.
        Layout layout = externalNotice.getLayout();
        if (externalNotice.getWidth() < dp(48) || layout == null || layout.getLineCount() == 0
                || layout.getLineEnd(layout.getLineCount() - 1) != externalNotice.getText().length()
                || layout.getHeight() > externalNotice.getHeight()
                        - externalNotice.getCompoundPaddingTop() - externalNotice.getCompoundPaddingBottom()) return false;
        for (int line = 0; line < layout.getLineCount(); line++) {
            if (layout.getEllipsisCount(line) != 0 || layout.getLineLeft(line) < -1f
                    || layout.getLineRight(line) > layout.getWidth() + 1f) return false;
        }
        Rect visible = new Rect();
        return externalNotice.getVisibility() == VISIBLE && externalNotice.getHeight() > 0
                && externalNotice.getLocalVisibleRect(visible)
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
