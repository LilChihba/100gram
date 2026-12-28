package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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
import org.telegram.messenger.R;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ProfileMusicView;

/** Metadata-only presentation. Binding never opens the player or requests an audio document. */
public final class ProfileMusicBannerCell extends FrameLayout {
    private final int account;
    private final Theme.ResourcesProvider colors;
    private final LinearLayout card;
    private final FrameLayout tile;
    private final ImageView note;
    private final BackupImageView artwork;
    private final TextView title, artist, album;
    private int lastSurface, lastAccent, lastPrimary, lastSecondary;
    private boolean colorsSet;

    public ProfileMusicBannerCell(Context context, int account, Theme.ResourcesProvider colors) {
        super(context);
        this.account = account;
        this.colors = colors;
        final boolean rtl = LocaleController.isRTL;
        setPadding(dp(12), dp(3), dp(12), dp(8));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setLayoutDirection(LAYOUT_DIRECTION_LTR); // Child order below is explicit in the native RTL mode.
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(72));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(card, new FrameLayout.LayoutParams(-1, -2));

        tile = new FrameLayout(context);
        note = new ImageView(context);
        note.setScaleType(ImageView.ScaleType.FIT_CENTER);
        note.setImageResource(R.drawable.files_music);
        tile.addView(note, new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        artwork = new BackupImageView(context);
        artwork.setRoundRadius(dp(10));
        artwork.getImageReceiver().setCurrentAccount(account);
        tile.addView(artwork, new FrameLayout.LayoutParams(-1, -1));

        final LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        title = label(context, 16, true, rtl);
        artist = label(context, 14, false, rtl);
        album = label(context, 12, false, rtl);
        labels.addView(title);
        labels.addView(artist);
        labels.addView(album);

        final LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        if (rtl) textParams.rightMargin = dp(12); else textParams.leftMargin = dp(12);
        if (rtl) card.addView(labels, textParams);
        card.addView(tile, new LinearLayout.LayoutParams(dp(50), dp(50)));
        if (!rtl) card.addView(labels, textParams);
        updateColors();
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
        int cardColor = ColorUtils.blendARGB(surface, accent, .10f);
        card.setBackground(Theme.createRoundRectDrawable(dp(18), cardColor));
        tile.setBackground(Theme.createRoundRectDrawable(dp(10), ColorUtils.blendARGB(cardColor, accent, .19f)));
        note.setColorFilter(accent);
        title.setTextColor(primary);
        artist.setTextColor(ColorUtils.blendARGB(primary, secondary, .35f));
        album.setTextColor(ColorUtils.blendARGB(primary, secondary, .58f));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        updateColors();
        super.dispatchDraw(canvas);
    }

    public void bind(TLRPC.Document document) {
        if (document == null) {
            artwork.setImageBitmap((Bitmap) null);
            title.setText(null); artist.setText(null); album.setText(null);
            setContentDescription(null);
            setVisibility(View.GONE);
            return;
        }
        setVisibility(View.VISIBLE);
        // Telegram exposes title and performer, not an album tag. Only use additional
        // tags/embedded art already parsed by the native player for this exact account/document.
        AudioInfo info = null;
        final MediaController media = MediaController.getInstance();
        final MessageObject playing = media.getPlayingMessageObject();
        if (document.id != 0 && playing != null && playing.currentAccount == account &&
                playing.getDocument() != null && playing.getDocument().id == document.id) {
            info = media.getAudioInfo();
        }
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

        Bitmap cover = info == null ? null : info.getSmallCover();
        if (cover != null && !cover.isRecycled()) {
            artwork.setImageBitmap(cover);
        } else {
            // Request only the image thumbnail from the visible document, never its audio bytes.
            TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, dp(50));
            if (thumb == null || thumb instanceof TLRPC.TL_photoSizeEmpty) artwork.setImageBitmap((Bitmap) null);
            else artwork.setImage(ImageLocation.getForDocument(thumb, document), "50_50", (android.graphics.drawable.Drawable) null, document);
        }
    }
}
