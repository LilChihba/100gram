package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.util.LruCache;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;

/** Artwork only: a tiny process-local snapshot of the native player's existing visual cache. */
public final class ProfileMusicArtwork {
    private static final int SIZE = 192;
    private static final LruCache<String, Bitmap> CAPTURES = new LruCache<>(16);

    private ProfileMusicArtwork() {}

    public static String key(int account, TLRPC.Document d) {
        return d == null || d.id == 0 ? null : account + ":" + d.dc_id + ":" + d.id + ":" + d.access_hash;
    }

    /** Creates an independent software bitmap (never owns or recycles the player's image). */
    public static Bitmap snapshot(Bitmap source) {
        if (source == null || source.isRecycled() || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
        Bitmap converted = null;
        try {
            Bitmap input = source;
            if (Build.VERSION.SDK_INT >= 26 && source.getConfig() == Bitmap.Config.HARDWARE) {
                converted = source.copy(Bitmap.Config.ARGB_8888, false);
                input = converted;
                if (input == null) return null;
            }
            int side = Math.min(input.getWidth(), input.getHeight());
            if (side <= 0) return null;
            int width = Math.min(SIZE, side);
            Bitmap out = Bitmap.createBitmap(width, width, Bitmap.Config.ARGB_8888);
            RectF dst = new RectF(0, 0, width, width);
            int x = (input.getWidth() - side) / 2, y = (input.getHeight() - side) / 2;
            new Canvas(out).drawBitmap(input, new android.graphics.Rect(x, y, x + side, y + side), dst,
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            return out;
        } catch (RuntimeException | OutOfMemoryError ignored) {
            return null;
        } finally {
            if (converted != null && converted != source) converted.recycle();
        }
    }

    public static void onNativeCover(MessageObject message, Bitmap source) {
        if (message == null || !message.isMusic()) return;
        TLRPC.Document document = message.getDocument();
        String key = key(message.currentAccount, document);
        if (key == null) return;
        Bitmap bitmap = snapshot(source);
        if (bitmap == null) return;
        CAPTURES.put(key, bitmap);
        NotificationCenter.getInstance(message.currentAccount).postNotificationName(
                NotificationCenter.profileMusicArtworkUpdated, key);
    }

    public static Bitmap getCaptured(int account, TLRPC.Document document) {
        String key = key(account, document);
        return key == null ? null : CAPTURES.get(key);
    }

    /** Same image-only cache key as AudioPlayerAlert, with no request to its URL. UI thread. */
    public static Bitmap getNativeMemory(TLRPC.Document document) {
        for (boolean small : new boolean[]{false, true}) {
            String url = MessageObject.getArtworkUrl(document, small);
            if (url == null) continue;
            BitmapDrawable drawable = ImageLoader.getInstance().getImageFromMemory(null, url, null);
            if (drawable != null) {
                Bitmap result = snapshot(drawable.getBitmap());
                if (result != null) return result;
            }
        }
        return null;
    }

    /** Disk cache already written by Telegram's native artwork loader. Call only off the UI thread. */
    public static Bitmap getNativeDisk(TLRPC.Document document) {
        if (document == null) return null;
        for (boolean small : new boolean[]{false, true}) {
            String url = MessageObject.getArtworkUrl(document, small);
            if (url == null) continue;
            // Do not open the URL or any audio document. Only the exact native image-cache filename.
            String name = Utilities.MD5(url) + "." + ImageLoader.getHttpUrlExtension(url, "jpg");
            File dir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
            if (dir == null) continue;
            File file = new File(dir, name);
            if (!file.isFile() || file.length() <= 0 || file.length() > 16L * 1024 * 1024) continue;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getPath(), options);
                if (options.outWidth <= 0 || options.outHeight <= 0 || options.outWidth > 16384 || options.outHeight > 16384) continue;
                options.inJustDecodeBounds = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > SIZE * 2) options.inSampleSize *= 2;
                Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
                if (decoded != null) {
                    Bitmap result = snapshot(decoded);
                    decoded.recycle();
                    if (result != null) return result;
                }
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // Missing/evicted/malformed artwork never prevents showing the title.
            }
        }
        return null;
    }
}
