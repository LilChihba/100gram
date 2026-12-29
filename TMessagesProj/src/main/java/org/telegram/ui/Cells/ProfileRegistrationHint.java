package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;

import java.util.function.Consumer;

/** Tap-only anchored text bubble, in the same window and accessibility tree as the profile. */
final class ProfileRegistrationHint extends FrameLayout {
    private final View anchor;
    private final LinearLayout bubble;
    private final Consumer<ProfileRegistrationHint> dismiss;
    private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path caretPath = new Path();
    private final int[] anchorLocation = new int[2], hintLocation = new int[2];
    private final Rect visibleAnchor = new Rect();
    private final ViewTreeObserver.OnPreDrawListener reposition = () -> {
        positionBubble();
        return true;
    };
    private int caretX, caretDirection;
    private boolean closePosted, positioned;

    ProfileRegistrationHint(Context context, Theme.ResourcesProvider colors, View anchor,
                            CharSequence text, CharSequence actionLabel, Runnable action,
                            Consumer<ProfileRegistrationHint> dismiss) {
        super(context);
        this.anchor = anchor;
        this.dismiss = dismiss;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClipChildren(false);

        int surface = Theme.getColor(Theme.key_undo_background, colors);
        caretPaint.setColor(surface);
        bubble = new LinearLayout(context);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(13), dp(10), dp(13), dp(10));
        bubble.setBackground(Theme.createRoundRectDrawable(dp(12), surface));
        bubble.setElevation(dp(4));
        bubble.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        final int textColor = Theme.getColor(Theme.key_undo_infoColor, colors);
        TextView message = new TextView(context);
        message.setText(text);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        message.setTextColor(textColor);
        message.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        message.setTextDirection(LocaleController.isRTL ? TEXT_DIRECTION_FIRST_STRONG_RTL : TEXT_DIRECTION_FIRST_STRONG_LTR);
        message.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        message.setFocusable(true);
        message.setOnClickListener(v -> requestClose());
        bubble.addView(message, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        if (actionLabel != null && action != null) {
            Button button = new Button(context);
            button.setText(actionLabel);
            button.setAllCaps(false);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            button.setTextColor(textColor);
            button.setMinHeight(dp(48));
            button.setMinimumHeight(dp(48));
            button.setPadding(dp(4), dp(4), dp(4), dp(4));
            button.setBackground(Theme.createSelectorDrawable(0x33FFFFFF, 1));
            button.setGravity(Gravity.CENTER);
            button.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            button.setOnClickListener(v -> action.run());
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            buttonParams.gravity = LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;
            bubble.addView(button, buttonParams);
        }
        addView(bubble, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        bubble.measure(MeasureSpec.makeMeasureSpec(Math.max(1, Math.min(dp(300), w - dp(24))), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(Math.max(1, h - dp(24)), MeasureSpec.AT_MOST));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        bubble.layout(0, 0, bubble.getMeasuredWidth(), bubble.getMeasuredHeight());
        positionBubble();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(reposition);
    }

    @Override protected void onDetachedFromWindow() {
        ViewTreeObserver observer = getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnPreDrawListener(reposition);
        super.onDetachedFromWindow();
    }

    private void positionBubble() {
        if (!anchor.isAttachedToWindow() || !anchor.getLocalVisibleRect(visibleAnchor) ||
                visibleAnchor.isEmpty()) {
            requestClose();
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0 || bubble.getWidth() <= 0) return;
        anchor.getLocationInWindow(anchorLocation);
        getLocationInWindow(hintLocation);
        int ax = anchorLocation[0] - hintLocation[0], ay = anchorLocation[1] - hintLocation[1];
        // Never keep a bubble for a calendar that has scrolled beyond the profile viewport.
        if (ax + anchor.getWidth() <= 0 || ax >= getWidth() || ay + anchor.getHeight() <= 0 || ay >= getHeight()) {
            requestClose();
            return;
        }
        int[] placement = ProfileRegistrationHintPosition.place(getWidth(), getHeight(), ax, ay,
                anchor.getWidth(), anchor.getHeight(), bubble.getWidth(), bubble.getHeight(),
                LocaleController.isRTL, dp(12), dp(7), dp(14));
        boolean changed = !positioned || bubble.getTranslationX() != placement[0] || bubble.getTranslationY() != placement[1]
                || caretX != placement[2] || caretDirection != placement[3];
        positioned = true;
        if (changed) {
            bubble.setTranslationX(placement[0]);
            bubble.setTranslationY(placement[1]);
            caretX = placement[2];
            caretDirection = placement[3];
            invalidate();
        }
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (!positioned) return;
        if (caretDirection != 0) {
            float y = bubble.getTranslationY() + (caretDirection > 0 ? bubble.getHeight() - dp(1) : dp(1));
            caretPath.reset();
            caretPath.moveTo(caretX - dp(6), y);
            caretPath.lineTo(caretX, y + caretDirection * dp(7));
            caretPath.lineTo(caretX + dp(6), y);
            caretPath.close();
            canvas.drawPath(caretPath, caretPaint);
        }
        super.dispatchDraw(canvas);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN &&
                (!positioned || event.getX() < bubble.getX() || event.getX() >= bubble.getX() + bubble.getWidth()
                        || event.getY() < bubble.getY() || event.getY() >= bubble.getY() + bubble.getHeight())) {
            // Dismiss on an outside tap but do not consume the underlying profile interaction.
            requestClose();
            return false;
        }
        return super.dispatchTouchEvent(event);
    }

    private void requestClose() {
        if (closePosted) return;
        closePosted = true;
        post(() -> dismiss.accept(this));
    }
}
