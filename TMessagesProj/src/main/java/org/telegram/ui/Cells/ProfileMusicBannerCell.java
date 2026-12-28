package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.R;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ProfileMusicView;
import org.telegram.ui.Components.ProfileMusicArtwork;
import org.telegram.ui.Components.RecyclerListView;

/** Metadata-only presentation. Binding never opens the player or requests an audio document. */
public final class ProfileMusicBannerCell extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
    private static final int CARD_HEIGHT_DP = 110;
    private static final int ARTWORK_SIZE_DP = 80;
    private static final int ARTWORK_RADIUS_DP = 14;
    private static final String ARTWORK_THUMB_FILTER = "80_80";

    private final int account;
    private final Theme.ResourcesProvider colors;
    private final LinearLayout card;
    private final FrameLayout tile;
    private final ImageView note;
    private final BackupImageView artwork;
    private final TextView title, artist, album;
    private int lastSurface, lastAccent, lastPrimary, lastSecondary;
    private boolean colorsSet;
    private Integer artworkColor;
    private Bitmap sampledArtwork;
    private Bitmap sharedArtwork;
    private TLRPC.Document document;
    private String documentKey;
    private int bindGeneration;
    private boolean observing;
    private boolean diskReadPending;
    private boolean nativeLookupAttempted;

    public ProfileMusicBannerCell(Context context, int account, Theme.ResourcesProvider colors) {
        super(context);
        this.account = account;
        this.colors = colors;
        final boolean rtl = LocaleController.isRTL;
        // Not a row of the surrounding profile-info section: our card has its own radius and gap.
        setTag(RecyclerListView.TAG_NOT_SECTION);
        setPadding(dp(12), dp(6), dp(12), dp(12));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setLayoutDirection(LAYOUT_DIRECTION_LTR); // Child order below is explicit in the native RTL mode.
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(CARD_HEIGHT_DP));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(card, new FrameLayout.LayoutParams(-1, -2));

        tile = new FrameLayout(context);
        note = new ImageView(context);
        note.setScaleType(ImageView.ScaleType.FIT_CENTER);
        note.setImageResource(R.drawable.files_music);
        tile.addView(note, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        artwork = new BackupImageView(context);
        artwork.setRoundRadius(dp(ARTWORK_RADIUS_DP));
        artwork.getImageReceiver().setCurrentAccount(account);
        artwork.getImageReceiver().setDelegate((receiver, set, thumb, memCache) -> {
            Bitmap bitmap = set ? receiver.getBitmap() : null;
            if (sampledArtwork == bitmap) return;
            sampledArtwork = bitmap;
            artworkColor = colorFromArtwork(bitmap);
            colorsSet = false;
            invalidate();
        });
        tile.addView(artwork, new FrameLayout.LayoutParams(-1, -1));

        final LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        title = label(context, 17, true, rtl);
        artist = label(context, 14, false, rtl);
        album = label(context, 12, false, rtl);
        labels.addView(title);
        labels.addView(artist);
        labels.addView(album);

        final LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        if (rtl) textParams.rightMargin = dp(12); else textParams.leftMargin = dp(12);
        if (rtl) card.addView(labels, textParams);
        card.addView(tile, new LinearLayout.LayoutParams(dp(ARTWORK_SIZE_DP), dp(ARTWORK_SIZE_DP)));
        if (!rtl) card.addView(labels, textParams);
        updateColors();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int side = dp(ARTWORK_SIZE_DP);
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // Reserve usable label width in split-screen or a narrow profile column.
            // The art stays 80dp at normal phone widths; text remains weighted and ellipsized.
            final int content = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) -
                    getPaddingLeft() - getPaddingRight() - card.getPaddingLeft() - card.getPaddingRight() - dp(12));
            side = Math.min(side, Math.max(dp(56), content - dp(116)));
            side = Math.min(side, Math.max(0, content - dp(56)));
        }
        // Height is deliberately wrap_content so large font scaling can increase it.
        final LinearLayout.LayoutParams imageParams = (LinearLayout.LayoutParams) tile.getLayoutParams();
        imageParams.width = imageParams.height = side;
        final FrameLayout.LayoutParams noteParams = (FrameLayout.LayoutParams) note.getLayoutParams();
        noteParams.width = noteParams.height = Math.min(dp(30), side);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static TextView label(Context context, int size, boolean bold, boolean rtl) {
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
        if (bold) text.setTypeface(AndroidUtilities.bold());
        return text;
    }

    private void updateColors() {
        int surface = Theme.getColor(Theme.key_windowBackgroundWhite, colors);
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, colors);
        int primary = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors);
        int secondary = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, colors);
        if (colorsSet && lastSurface == surface && lastAccent == accent && lastPrimary == primary && lastSecondary == secondary) return;
        colorsSet = true;
        lastSurface = surface; lastAccent = accent; lastPrimary = primary; lastSecondary = secondary;
        surface = ColorUtils.setAlphaComponent(surface, 255);
        accent = ColorUtils.setAlphaComponent(accent, 255);
        final int art = artworkColor != null ? artworkColor : accent;
        final boolean hasArt = artworkColor != null;
        int bgStart = ColorUtils.blendARGB(surface, art, hasArt ? .36f : .10f);
        int bgEnd = ColorUtils.blendARGB(surface, art, hasArt ? .15f : .07f);
        // Custom themes can have a mid-luminance surface. Preserve contrast if an artwork
        // crosses the light/dark threshold, rather than picking unreadable black/white.
        for (int i = 0; i < 10 && Math.max(minContrast(Color.BLACK, bgStart, bgEnd),
                minContrast(Color.WHITE, bgStart, bgEnd)) < 4.5; i++) {
            int target = ColorUtils.calculateLuminance(surface) < .18 ? Color.BLACK : Color.WHITE;
            bgStart = ColorUtils.blendARGB(bgStart, target, .10f);
            bgEnd = ColorUtils.blendARGB(bgEnd, target, .10f);
        }
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{bgStart, bgEnd});
        gradient.setCornerRadius(dp(20));
        card.setBackground(gradient);
        tile.setBackground(Theme.createRoundRectDrawable(dp(ARTWORK_RADIUS_DP), ColorUtils.blendARGB(bgStart, art, .19f)));
        int main = readableColor(primary, bgStart, bgEnd);
        note.setColorFilter(readableColor(accent, bgStart, bgEnd));
        title.setTextColor(main);
        artist.setTextColor(readableColor(ColorUtils.blendARGB(main, secondary, .35f), bgStart, bgEnd));
        album.setTextColor(readableColor(ColorUtils.blendARGB(main, secondary, .58f), bgStart, bgEnd));
    }

    private static double minContrast(int text, int a, int b) {
        text = ColorUtils.setAlphaComponent(text, 255);
        double contrast = Math.min(ColorUtils.calculateContrast(text, a), ColorUtils.calculateContrast(text, b));
        for (int i = 1; i < 4; i++) contrast = Math.min(contrast,
                ColorUtils.calculateContrast(text, ColorUtils.blendARGB(a, b, i / 4f)));
        return contrast;
    }

    private static int readableColor(int preferred, int a, int b) {
        preferred = ColorUtils.setAlphaComponent(preferred, 255);
        if (minContrast(preferred, a, b) >= 4.5) return preferred;
        return minContrast(Color.BLACK, a, b) > minContrast(Color.WHITE, a, b) ? Color.BLACK : Color.WHITE;
    }

    /** Sample the actual decoded thumbnail, not its URL/track identity. Ignore transparent pixels. */
    private static Integer colorFromArtwork(Bitmap image) {
        Bitmap small = ProfileMusicArtwork.snapshot(image);
        if (small == null) return null;
        long red = 0, green = 0, blue = 0, weight = 0;
        try {
            for (int iy = 0; iy < 8; iy++) for (int ix = 0; ix < 8; ix++) {
                int px = small.getPixel(ix * (small.getWidth() - 1) / 7, iy * (small.getHeight() - 1) / 7);
                int max = Math.max(Color.red(px), Math.max(Color.green(px), Color.blue(px)));
                int min = Math.min(Color.red(px), Math.min(Color.green(px), Color.blue(px)));
                int w = Color.alpha(px) < 128 ? 0 : 32 + max - min;
                weight += w;
                red += (long) Color.red(px) * w;
                green += (long) Color.green(px) * w;
                blue += (long) Color.blue(px) * w;
            }
        } finally {
            small.recycle();
        }
        return weight == 0 ? null : Color.rgb((int) (red / weight), (int) (green / weight), (int) (blue / weight));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        updateColors();
        super.dispatchDraw(canvas);
    }

    public void bind(TLRPC.Document newDocument) {
        String newKey = ProfileMusicArtwork.key(account, newDocument);
        boolean changed = newKey == null ? newDocument != document : !newKey.equals(documentKey);
        document = newDocument;
        documentKey = newKey;
        if (changed || document == null) {
            bindGeneration++;
            diskReadPending = false;
            nativeLookupAttempted = false;
            sharedArtwork = null;
            artwork.setImageBitmap((Bitmap) null);
            sampledArtwork = null;
            artworkColor = null;
            colorsSet = false;
        }
        if (document == null) {
            title.setText(null); artist.setText(null); album.setText(null);
            setContentDescription(null);
            setVisibility(View.GONE);
            return;
        }
        setVisibility(View.VISIBLE);
        if (changed) {
            // A thumbnail supplied with this document is the native fallback (not the audio).
            TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, dp(ARTWORK_SIZE_DP));
            if (thumb != null && !(thumb instanceof TLRPC.TL_photoSizeEmpty)) {
                artwork.setImage(ImageLocation.getForDocument(thumb, document), ARTWORK_THUMB_FILTER, (android.graphics.drawable.Drawable) null, document);
            }
        }
        refreshArtwork();
    }

    private AudioInfo matchingAudioInfo() {
        MediaController media = MediaController.getInstance();
        MessageObject playing = media.getPlayingMessageObject();
        return document != null && document.id != 0 && playing != null && playing.currentAccount == account &&
                playing.getDocument() != null && playing.getDocument().id == document.id && documentKey != null &&
                documentKey.equals(ProfileMusicArtwork.key(account, playing.getDocument())) ? media.getAudioInfo() : null;
    }

    private void refreshArtwork() {
        if (document == null) return;
        AudioInfo info = matchingAudioInfo();
        CharSequence track = ProfileMusicView.getTitle(document);
        CharSequence performer = ProfileMusicView.getAuthor(document);
        if (TextUtils.isEmpty(track) && info != null) track = info.getTitle();
        if (TextUtils.isEmpty(performer) && info != null) performer = info.getArtist();
        if (TextUtils.isEmpty(track)) track = getString(R.string.AudioUnknownTitle);
        if (TextUtils.isEmpty(performer)) performer = getString(R.string.AudioUnknownArtist);
        String albumTag = info == null ? null : info.getAlbum();

        title.setText(track);
        artist.setText(performer);
        album.setText(albumTag);
        album.setVisibility(TextUtils.isEmpty(albumTag) ? View.GONE : View.VISIBLE);
        setContentDescription(getString(R.string.AccDescrProfileMusic) + ": " + track + ", " + performer +
                (TextUtils.isEmpty(albumTag) ? "" : ", " + albumTag));

        // Prefer the actual image rendered in the native player, then its already-available local metadata.
        Bitmap captured = ProfileMusicArtwork.getCaptured(account, document);
        if (captured != null) {
            showSharedArtwork(captured);
            return;
        }
        Bitmap cover = info == null ? null : info.getSmallCover();
        if (cover == null && info != null) cover = info.getCover();
        if (cover != null && !cover.isRecycled()) {
            if (sharedArtwork == null) showSharedArtwork(ProfileMusicArtwork.snapshot(cover));
            return;
        }
        if (sharedArtwork != null) return;
        Bitmap cached = ProfileMusicArtwork.getNativeMemory(document);
        if (cached != null) {
            showSharedArtwork(cached);
            return;
        }
        if (diskReadPending || nativeLookupAttempted || !observing) return;
        final int generation = bindGeneration;
        final TLRPC.Document current = document;
        diskReadPending = true;
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap bitmap = ProfileMusicArtwork.getNativeDisk(current);
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != bindGeneration || !observing) return;
                diskReadPending = false;
                if (sharedArtwork != null) return;
                if (bitmap != null) showSharedArtwork(bitmap);
                else requestNativeArtwork();
            });
        });
    }

    /**
     * Cold image cache: use precisely the existing native player ARTWORK request.
     * The same full artwork key and no filter let ImageLoader coalesce with the
     * stock player's request. This never opens the player or accesses audio bytes.
     */
    private void requestNativeArtwork() {
        if (!observing || nativeLookupAttempted || document == null || documentKey == null || sharedArtwork != null) return;
        nativeLookupAttempted = true;
        // A sufficiently sized image already available from the document is enough.
        Bitmap current = artwork.getImageReceiver().getBitmap();
        if (current != null && !current.isRecycled() &&
                Math.min(current.getWidth(), current.getHeight()) >= dp(ARTWORK_SIZE_DP)) return;

        final String artworkUrl = MessageObject.getArtworkUrl(document, false);
        if (TextUtils.isEmpty(artworkUrl)) return;
        final TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, dp(ARTWORK_SIZE_DP));
        final ImageLocation fallback = thumb == null || thumb instanceof TLRPC.TL_photoSizeEmpty
                ? null : ImageLocation.getForDocument(thumb, document);
        // Same cache type and URL path as AudioPlayerAlert.updateCover; fallback is the document's image thumb.
        artwork.setImage(ImageLocation.getForPath(artworkUrl), null, fallback, ARTWORK_THUMB_FILTER, null, null, 0, 1, document);
    }

    private void showSharedArtwork(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled() || sharedArtwork == bitmap) return;
        sharedArtwork = bitmap;
        artwork.setImageBitmap(bitmap);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        observing = true;
        NotificationCenter n = NotificationCenter.getInstance(account);
        n.addObserver(this, NotificationCenter.profileMusicArtworkUpdated);
        n.addObserver(this, NotificationCenter.messagePlayingDidStart);
        n.addObserver(this, NotificationCenter.fileLoaded);
        refreshArtwork();
    }

    @Override protected void onDetachedFromWindow() {
        observing = false;
        NotificationCenter n = NotificationCenter.getInstance(account);
        n.removeObserver(this, NotificationCenter.profileMusicArtworkUpdated);
        n.removeObserver(this, NotificationCenter.messagePlayingDidStart);
        n.removeObserver(this, NotificationCenter.fileLoaded);
        bindGeneration++;
        diskReadPending = false;
        // BackupImageView's ImageReceiver retains only the matching image request for reattach;
        // releasing the receiver detaches this subscriber from the native coalesced image load.
        artwork.getImageReceiver().cancelLoadImage();
        super.onDetachedFromWindow();
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (this.account != account || document == null) return;
        if (id == NotificationCenter.profileMusicArtworkUpdated) {
            if (documentKey != null && args.length > 0 && documentKey.equals(args[0])) refreshArtwork();
        } else if (id == NotificationCenter.messagePlayingDidStart) {
            if (matchingAudioInfo() != null) refreshArtwork();
        } else if (id == NotificationCenter.fileLoaded && args.length > 0 &&
                FileLoader.getAttachFileName(document).equals(args[0])) {
            refreshArtwork();
        }
    }
}
