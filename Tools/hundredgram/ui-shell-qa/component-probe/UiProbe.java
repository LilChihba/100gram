package org.lilchihba.hundredgram.qa.probe;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Test-only Android framework instrumentation for the exact credential-free target APK.
 * Reflection loads the ACTUAL app classes; no copied widget implementation, session,
 * activity login, account or third-party transport. The offscreen native layout is
 * measured and drawn by Android. The runner separately assures both package UID
 * egress blocks before am instrument. Invalid fixtures are failures, not passes.
 */
public final class UiProbe extends Instrumentation {
    private static final String TARGET = "org.lilchihba.hundredgram.web";
    private static final String PREFIX = "org.telegram.";
    private static final long FIXTURE_ID = 900000001L;
    private static final String TITLE = "Synthetic component artwork";
    private static final String ARTIST = "Synthetic component performer";
    private final StringBuilder evidence = new StringBuilder();
    private ClassLoader loader;
    private Context base;
    private float density;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private Class<?> type(String suffix) throws ClassNotFoundException {
        return Class.forName(PREFIX + suffix, true, loader);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static void setField(Object owner, String name, Object value) throws ReflectiveOperationException {
        Field f = owner.getClass().getField(name);
        f.set(owner, value);
    }

    private static Object call(Object target, String name, Class<?>[] params, Object... args)
            throws ReflectiveOperationException {
        return target.getClass().getMethod(name, params).invoke(target, args);
    }

    private int dp(float value) {
        return (int) Math.ceil(value * density);
    }

    private void near(int actual, int expected, int tolerance, String message) {
        require(Math.abs(actual - expected) <= tolerance,
                message + " actual=" + actual + " expected=" + expected);
    }

    private Context configured(boolean rtl, float fontScale) {
        Configuration c = new Configuration(base.getResources().getConfiguration());
        c.fontScale = fontScale;
        c.setLayoutDirection(rtl ? new Locale("ar") : Locale.ENGLISH);
        c.setLocale(rtl ? new Locale("ar") : Locale.ENGLISH);
        return new ContextThemeWrapper(base.createConfigurationContext(c),
                android.R.style.Theme_Material_Light_NoActionBar);
    }

    private static Rect boundsIn(View root, View descendant) {
        int x = 0, y = 0;
        View current = descendant;
        while (current != root) {
            x += Math.round(current.getX());
            y += Math.round(current.getY());
            ViewParent parent = current.getParent();
            require(parent instanceof View, "Probe descendant is not in the native widget");
            current = (View) parent;
        }
        return new Rect(x, y, x + descendant.getWidth(), y + descendant.getHeight());
    }

    private static void layout(View root, int width) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        require(root.getMeasuredWidth() == width && root.getMeasuredHeight() > 0,
                "Native component did not measure");
        root.layout(0, 0, width, root.getMeasuredHeight());
    }

    private int backgroundColor() throws ReflectiveOperationException {
        Class<?> theme = type("ui.ActionBar.Theme");
        int key = theme.getField("key_windowBackgroundWhite").getInt(null);
        return (Integer) theme.getMethod("getColor", int.class).invoke(null, key) | 0xff000000;
    }

    private Bitmap render(View root) throws ReflectiveOperationException {
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(backgroundColor());
        root.draw(canvas);
        return bitmap;
    }

    private void writePng(Bitmap image, String name) throws Exception {
        require(name.matches("hg-qa-component-[a-z-]+\\.png"), "Unexpected synthetic render path");
        File path = new File(base.getCacheDir(), name);
        try (FileOutputStream stream = new FileOutputStream(path)) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, stream), "Synthetic PNG write failed");
        }
    }

    private static int pixelCount(Bitmap bitmap, Rect r, int color, int tolerance) {
        int matches = 0;
        for (int y = Math.max(0, r.top); y < Math.min(r.bottom, bitmap.getHeight()); y++) {
            for (int x = Math.max(0, r.left); x < Math.min(r.right, bitmap.getWidth()); x++) {
                int p = bitmap.getPixel(x, y);
                if (Math.abs(Color.red(p) - Color.red(color)) <= tolerance
                        && Math.abs(Color.green(p) - Color.green(color)) <= tolerance
                        && Math.abs(Color.blue(p) - Color.blue(color)) <= tolerance) {
                    matches++;
                }
            }
        }
        return matches;
    }

    private static int textViews(View view) {
        if (view.getVisibility() != View.VISIBLE) return 0;
        int n = 0;
        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            require(!text.contains("@ayugrambot"), "External caption must not be visible on identity row");
            n++;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) n += textViews(group.getChildAt(i));
        }
        return n;
    }

    private void verifyActions(boolean rtl, float fontScale, int widthDp, String name) throws Exception {
        Class<?> locale = type("messenger.LocaleController");
        Field rtlField = locale.getField("isRTL");
        boolean previous = rtlField.getBoolean(null);
        rtlField.setBoolean(null, rtl);
        try {
            Context c = configured(rtl, fontScale);
            Class<?> provider = type("ui.ActionBar.Theme$ResourcesProvider");
            Class<?> detailType = type("ui.Cells.TextDetailCell");
            // The same native constructor arguments as the username row in ProfileActivity.
            View detail = (View) detailType.getConstructor(Context.class, int.class, provider,
                    boolean.class, boolean.class).newInstance(c, 18, null, false, false);
            call(detail, "setTextAndValue", new Class<?>[]{CharSequence.class, CharSequence.class, boolean.class},
                    "@synthetic_fixture", "Username", false);
            int qrId = base.getResources().getIdentifier("header_qr_24", "drawable", TARGET);
            if (qrId == 0) qrId = type("messenger.R$drawable").getField("header_qr_24").getInt(null);
            require(qrId != 0, "Packaged native QR drawable is missing");
            Drawable qrIcon = c.getDrawable(qrId);
            require(qrIcon != null, "Native QR drawable failed to decode");
            call(detail, "setImage", new Class<?>[]{Drawable.class, CharSequence.class}, qrIcon, "Get QR code");
            call(detail, "setImageClickListener", new Class<?>[]{View.OnClickListener.class},
                    (View.OnClickListener) v -> { throw new AssertionError("QA must never open QR"); });
            ImageView qr = (ImageView) call(detail, "getImageView", new Class<?>[0]);

            final AtomicInteger external = new AtomicInteger(0);
            final AtomicInteger copied = new AtomicInteger(0);
            final AtomicInteger local = new AtomicInteger(0);
            FrameLayout hintHost = new FrameLayout(c);
            AtomicBoolean eligible = new AtomicBoolean(true); // mock eligibility only; not an account or provider
            BooleanSupplier externalAvailable = eligible::get;
            Consumer<Object> noExternalTraffic = v -> external.incrementAndGet();
            Consumer<Object> detached = v -> {};
            Class<?> identityType = type("ui.Cells.ProfileIdentityCell");
            View identity = (View) identityType.getConstructor(Context.class, provider, Runnable.class,
                    Supplier.class, Supplier.class, BooleanSupplier.class, Consumer.class, Consumer.class)
                    .newInstance(c, null, (Runnable) copied::incrementAndGet,
                            (Supplier<CharSequence>) () -> { local.incrementAndGet(); return "Synthetic local date"; },
                            (Supplier<FrameLayout>) () -> hintHost,
                            externalAvailable, noExternalTraffic, detached);
            call(identity, "bind", new Class<?>[]{long.class}, FIXTURE_ID);
            ImageButton calendar = (ImageButton) field(identity, "calendar");
            View copy = (View) field(identity, "copy");
            LinearLayout rows = new LinearLayout(c);
            rows.setOrientation(LinearLayout.VERTICAL);
            rows.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            rows.addView(detail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rows.addView(identity, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            int width = dp(widthDp);
            layout(rows, width);

            Rect q = boundsIn(rows, qr);
            Rect cal = boundsIn(rows, calendar);
            Rect cp = boundsIn(rows, copy);
            Rect usernameRow = boundsIn(rows, detail);
            Rect identityRow = boundsIn(rows, identity);
            for (Rect hit : new Rect[]{q, cal}) {
                near(hit.width(), dp(48), 2, "Native trailing hit target width");
                near(hit.height(), dp(48), 2, "Native trailing hit target height");
                near(rtl ? hit.left : width - hit.right, dp(12), 2, "Native logical end inset");
            }
            near(q.centerX(), cal.centerX(), 1, "QR/calendar horizontal centers");
            near(q.centerY(), usernameRow.centerY(), 2, "QR centered in username row");
            near(cal.centerY(), identityRow.centerY(), 2, "Calendar centered in ID row");
            require(qr.isClickable() && calendar.isClickable() && copy.isClickable(),
                    "Independent native QR/calendar/copy actions required");
            require(rtl ? Math.abs(cal.right - cp.left) <= 2 : Math.abs(cp.right - cal.left) <= 2,
                    "Icon-only calendar row has a reserved disclosure gap or overlapping actions");
            require(identity instanceof ViewGroup && ((ViewGroup)identity).getChildCount()==2,
                    "Native identity must contain only copy and calendar root children");
            require(textViews(identity) == 2, "Icon-only identity row must show just ID and existing Telegram-ID caption");
            String description = calendar.getContentDescription().toString();
            require(description.equals("Registration date via the third-party bot @ayugrambot. Tap to send the selected profile ID. The request is associated with your Telegram account.")
                    || description.equals("Дата регистрации через стороннего бота @ayugrambot. Нажатие передаст числовой ID выбранного профиля. Запрос связан с вашим аккаунтом Telegram."),
                    "Calendar's complete accessible external action description is missing");
            // Do not call performClick: unknown external action must never be attempted here.
            require(!(Boolean) call(identity, "isExternalActionAdvertised", new Class<?>[0]),
                    "Offscreen icon must not advertise an executable external action");
            require(external.get() == 0 && copied.get() == 0 && local.get() == 0,
                    "Binding or offscreen layout invoked a callback");
            Bitmap bitmap = render(rows);
            writePng(bitmap, "hg-qa-component-" + name + ".png");
            bitmap.recycle();
            // Local/official eligibility is the same icon, same slot, short native label.
            eligible.set(false);
            call(identity, "bind", new Class<?>[]{long.class}, FIXTURE_ID);
            layout(rows, width);
            Rect known = boundsIn(rows, calendar);
            require(known.equals(cal), "External/local state moved the calendar hit target");
            String localDescription = calendar.getContentDescription().toString();
            require("Registration date".equals(localDescription) || "Дата регистрации".equals(localDescription),
                    "Known local date does not expose the original short label");
            require(textViews(identity) == 2 && external.get() == 0 && copied.get() == 0 && local.get() == 0,
                    "Changing local eligibility added visible text or invoked callback");
            evidence.append("PASS actual native components ").append(name)
                    .append(" QR/calendar 48dp same X/end12dp; icon-only, no extra visible caption or reserved gap; zero callbacks\n");
        } finally {
            rtlField.setBoolean(null, previous);
        }
    }

    private void verifyMusic() throws Exception {
        Class<?> provider = type("ui.ActionBar.Theme$ResourcesProvider");
        Class<?> docBase = type("tgnet.TLRPC$Document");
        Object doc = type("tgnet.TLRPC$TL_document").getConstructor().newInstance();
        setField(doc, "id", 900000002L);
        setField(doc, "access_hash", 0L);
        setField(doc, "dc_id", 0);
        setField(doc, "size", 0L);
        setField(doc, "file_reference", new byte[0]);
        setField(doc, "mime_type", "audio/mpeg");
        Object audio = type("tgnet.TLRPC$TL_documentAttributeAudio").getConstructor().newInstance();
        setField(audio, "flags", 3);
        setField(audio, "title", TITLE);
        setField(audio, "performer", ARTIST);
        @SuppressWarnings("unchecked") ArrayList<Object> attrs = (ArrayList<Object>) docBase.getField("attributes").get(doc);
        attrs.add(audio);

        Context c = configured(false, 1f);
        Class<?> musicType = type("ui.Cells.ProfileMusicBannerCell");
        View music = (View) musicType.getConstructor(Context.class, int.class, provider).newInstance(c, 0, null);
        // Bind unattached: native renderer's observing=false prevents artwork request.
        require(!music.isAttachedToWindow(), "Music probe must be offscreen");
        call(music, "bind", new Class<?>[]{docBase}, doc);
        require(!(Boolean) field(music, "observing") && !(Boolean) field(music, "nativeLookupAttempted"),
                "Offscreen music bind unexpectedly requested artwork");
        String desc = String.valueOf(music.getContentDescription());
        require(desc.contains(TITLE) && desc.contains(ARTIST), "Native synthetic metadata was not bound");
        // Original generated two-color bitmap only. Call the exact native cached-cover consumer,
        // never the player, network request, audio bytes, remote document or external URL.
        int cyan = Color.rgb(0, 210, 230), orange = Color.rgb(255, 115, 0);
        Bitmap art = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
        Canvas artCanvas = new Canvas(art);
        artCanvas.drawColor(cyan);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(orange);
        artCanvas.drawRect(0, 64, 128, 128, p);
        Method cover = musicType.getDeclaredMethod("showSharedArtwork", Bitmap.class);
        cover.setAccessible(true);
        cover.invoke(music, art);

        layout(music, dp(360));
        View tile = (View) field(music, "tile");
        Rect tileRect = boundsIn(music, tile);
        near(music.getHeight(), dp(108), dp(4), "Compact native music outer height");
        near(tileRect.width(), dp(64), 2, "Compact native artwork width");
        near(tileRect.height(), dp(64), 2, "Compact native artwork height");
        Bitmap rendered = render(music);
        Rect interior = new Rect(tileRect);
        interior.inset(dp(8), dp(8));
        require(pixelCount(rendered, interior, cyan, 22) > dp(8) * dp(8)
                        && pixelCount(rendered, interior, orange, 22) > dp(8) * dp(8),
                "Generated cover was not physically drawn by actual native music component");
        require(!(Boolean) field(music, "nativeLookupAttempted"), "Probe attempted a native artwork fetch");
        writePng(rendered, "hg-qa-component-music.png");
        rendered.recycle();
        evidence.append("PASS actual offscreen native music card 108dp outer, 64dp cover, generated art pixels and metadata\n");
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            base = getTargetContext();
            require(TARGET.equals(base.getPackageName()), "Wrong instrumentation target");
            require((base.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                    "Refuse a non-debug application");
            loader = base.getClassLoader();
            // The fresh target app has no user/auth/session. Use actual native process context,
            // but no activity/login route, no profile controller, no real messaging API.
            runOnMainSync(() -> {
                try {
                    // Android utilities and native theme are initialized by target Application.onCreate.
                    Class<?> app = type("messenger.ApplicationLoader");
                    require(app.getField("applicationContext").get(null) != null, "Target application not initialized");
                    Class<?> userConfig = type("messenger.UserConfig");
                    int max = userConfig.getField("MAX_ACCOUNT_COUNT").getInt(null);
                    for (int i = 0; i < max; i++) {
                        Object cfg = userConfig.getMethod("getInstance", int.class).invoke(null, i);
                        call(cfg, "loadConfig", new Class<?>[0]);
                        require(!(Boolean) call(cfg, "isClientActivated", new Class<?>[0]),
                                "Refuse instrumentation with activated account");
                    }
                    // Native classes depend on standard app initialization. Runner blocks both UIDs.
                    app.getMethod("postInitApplication").invoke(null);
                    density = type("messenger.AndroidUtilities").getField("density").getFloat(null);
                    require(density > 0f, "Target display density unavailable");
                    verifyActions(false, 1f, 360, "ltr");
                    verifyActions(true, 1.5f, 360, "rtl-large");
                    verifyActions(false, 1.5f, 280, "narrow-large");
                    verifyMusic();
                } catch (Throwable t) {
                    failure.set(t);
                }
            });
            if (failure.get() != null) throw failure.get();
            result.putString("hg_probe", "PASS");
            result.putString("stream", "\n" + evidence);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            Throwable cause = error;
            while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
            String explanation = cause.getClass().getSimpleName() + ": " + String.valueOf(cause.getMessage());
            result.putString("hg_probe", "FAIL");
            result.putString("stream", "\n" + evidence + "FAIL actual component probe: " + explanation + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
