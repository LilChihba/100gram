/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.pillstack.custom;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.exteragram.messenger.pillstack.custom.ui.PillImportSheet;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class CustomPillIO {

    public static final String EXTENSION = ".pill";
    private static final int MAX_SIZE = 64 * 1024;

    private CustomPillIO() {
    }

    public static String export(CustomPillSpec spec) {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(spec.toJson(false));
    }

    @Nullable
    public static CustomPillSpec parse(@Nullable String text) {
        if (TextUtils.isEmpty(text) || text.length() > MAX_SIZE) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("﻿")) {
            trimmed = trimmed.substring(1);
        }
        if (!trimmed.startsWith("{")) {
            return null;
        }
        try {
            CustomPillSpec spec = CustomPillSpec.fromJson(JsonParser.parseString(trimmed), false);
            if (spec != null) {
                spec.id = 0;
            }
            return spec;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isPillFile(@Nullable String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(EXTENSION);
    }

    public static boolean isPillFile(@Nullable MessageObject messageObject) {
        if (messageObject == null || messageObject.getDocumentName() == null) {
            return false;
        }
        String path = org.telegram.messenger.FileLoader.getInstance(messageObject.currentAccount).getPathToMessage(messageObject.messageOwner).getAbsolutePath();
        return !TextUtils.isEmpty(path) && isPillFile(path) && new File(path).exists();
    }

    @Nullable
    public static CustomPillSpec readFile(@Nullable String path) {
        if (TextUtils.isEmpty(path)) {
            return null;
        }
        File file = new File(path);
        if (!file.exists() || file.length() > MAX_SIZE) {
            return null;
        }
        try (FileInputStream stream = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int read = 0;
            while (read < data.length) {
                int count = stream.read(data, read, data.length - read);
                if (count < 0) {
                    break;
                }
                read += count;
            }
            return parse(new String(data, 0, read, StandardCharsets.UTF_8));
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public static void handleFile(BaseFragment fragment, MessageObject messageObject) {
        handleFile(fragment, org.telegram.messenger.FileLoader.getInstance(messageObject.currentAccount).getPathToMessage(messageObject.messageOwner).getAbsolutePath());
    }

    public static void handleFile(BaseFragment fragment, @Nullable String path) {
        CustomPillSpec spec = readFile(path);
        if (spec == null) {
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.CustomPillImportInvalid)).show();
            return;
        }
        showImport(fragment, spec);
    }

    public static void showImport(BaseFragment fragment, CustomPillSpec spec) {
        if (!CustomPillStore.canCreate()) {
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.formatString(R.string.CustomPillLimitReached, CustomPillStore.MAX_PILLS)).show();
            return;
        }
        fragment.showDialog(new PillImportSheet(fragment, spec));
    }

    @Nullable
    public static CustomPillSpec readClipboard(Context context) {
        try {
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = clipboard != null ? clipboard.getPrimaryClip() : null;
            if (clip == null || clip.getItemCount() == 0) {
                return null;
            }
            CharSequence text = clip.getItemAt(0).coerceToText(context);
            return text != null ? parse(text.toString()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static void copy(BaseFragment fragment, CustomPillSpec spec) {
        if (AndroidUtilities.addToClipboard(export(spec))) {
            BulletinFactory.of(fragment).createCopyBulletin(LocaleController.getString(R.string.CustomPillCopied)).show();
        }
    }

    public static void share(BaseFragment fragment, CustomPillSpec spec) {
        String name = spec.name.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").replaceAll("^_+|_+$", "");
        if (TextUtils.isEmpty(name)) {
            name = "pill";
        }
        File file = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), name + EXTENSION);
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            writer.write(export(spec));
        } catch (Exception e) {
            FileLog.e(e);
            return;
        }
        try {
            Context context = fragment.getParentActivity();
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(context,
                org.telegram.messenger.ApplicationLoader.getApplicationId() + ".provider", file);
            android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("application/octet-stream")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri(file.getName(), uri));
            context.startActivity(android.content.Intent.createChooser(send, spec.name));
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
        }
    }

    public static void pickFile(BaseFragment fragment, android.net.Uri uri) {
        android.content.ContentResolver resolver = fragment.getContext().getContentResolver();
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            CustomPillSpec result = null;
            try (java.io.InputStream in = resolver.openInputStream(uri)) {
                byte[] bytes = new byte[MAX_SIZE + 1];
                int size = 0, count;
                while (size < bytes.length && (count = in.read(bytes, size, bytes.length-size)) > 0) size += count;
                if (size <= MAX_SIZE) result = parse(new String(bytes, 0, size, StandardCharsets.UTF_8));
            } catch (Exception | StackOverflowError ignored) {}
            CustomPillSpec spec = result;
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == null) return;
                if (spec != null) showImport(fragment, spec);
                else BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.CustomPillImportInvalid)).show();
            });
        });
    }
}
