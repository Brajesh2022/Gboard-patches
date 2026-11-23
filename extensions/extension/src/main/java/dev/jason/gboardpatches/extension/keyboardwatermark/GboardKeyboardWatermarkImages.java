package dev.jason.gboardpatches.extension.keyboardwatermark;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;

/**
 * Loads the bundled Spidey ASCII-dots watermark asset and handles safe downscaled import &
 * decoding for user-selected custom watermark images.
 */
public final class GboardKeyboardWatermarkImages {
    public static final String SPIDEY_ASSET_PATH = "bboard_watermark_spidey.png";
    public static final int MAX_IMPORT_BYTES = 8 * 1024 * 1024;
    public static final int MAX_STORED_IMAGE_EDGE = 640;
    public static final int MAX_STORED_BINARY_BYTES = 480 * 1024;
    private static final long MAX_SOURCE_PIXELS = 40_000_000L;

    private static Bitmap spideyBitmap;
    private static boolean spideyAttempted;

    private static String cachedCustomKey;
    private static Bitmap cachedCustomBitmap;

    private GboardKeyboardWatermarkImages() {
    }

    public static synchronized Bitmap resolveBitmap(
            Context context, GboardKeyboardWatermarkSettings.Snapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        if (snapshot.usesCustomImage()) {
            Bitmap custom = customBitmap(snapshot.customImageBase64);
            if (custom != null && !custom.isRecycled()) {
                return custom;
            }
        }
        return builtInSpideyBitmap(context);
    }

    public static synchronized Bitmap builtInSpideyBitmap(Context context) {
        if (spideyBitmap != null && !spideyBitmap.isRecycled()) {
            return spideyBitmap;
        }
        if (spideyAttempted || context == null) {
            return null;
        }
        spideyAttempted = true;
        try {
            Context app = context.getApplicationContext();
            Context assetOwner = app != null ? app : context;
            AssetManager assets = assetOwner.getAssets();
            if (assets == null) {
                return null;
            }
            byte[] bytes;
            try (InputStream input = assets.open(SPIDEY_ASSET_PATH)) {
                bytes = readAllBytes(input);
            }
            if (bytes.length == 0) {
                return null;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            spideyBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            return spideyBitmap;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static synchronized Bitmap customBitmap(String base64) {
        String bounded = GboardKeyboardWatermarkSettings.boundCustomImage(base64);
        if (bounded.isEmpty()) {
            cachedCustomKey = null;
            cachedCustomBitmap = null;
            return null;
        }
        if (bounded.equals(cachedCustomKey)
                && cachedCustomBitmap != null
                && !cachedCustomBitmap.isRecycled()) {
            return cachedCustomBitmap;
        }
        cachedCustomKey = bounded;
        cachedCustomBitmap = null;
        try {
            byte[] decodedBytes = Base64.getDecoder().decode(bounded);
            if (decodedBytes.length == 0 || decodedBytes.length > MAX_STORED_BINARY_BYTES) {
                return null;
            }
            BitmapFactory.Options bounds = decodeBounds(decodedBytes);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || bounds.outWidth > MAX_STORED_IMAGE_EDGE
                    || bounds.outHeight > MAX_STORED_IMAGE_EDGE) {
                return null;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            cachedCustomBitmap = BitmapFactory.decodeByteArray(
                    decodedBytes, 0, decodedBytes.length, opts);
        } catch (Throwable ignored) {
            cachedCustomBitmap = null;
        }
        return cachedCustomBitmap;
    }

    public static synchronized void clearCustomCache() {
        cachedCustomKey = null;
        cachedCustomBitmap = null;
    }

    /** Test hook to reset built-in cache across Robolectric runs. */
    static synchronized void resetCachesForTest() {
        spideyAttempted = false;
        spideyBitmap = null;
        cachedCustomKey = null;
        cachedCustomBitmap = null;
    }

    /**
     * Validates, proportionally downscales (never crops or enlarges), and encodes an imported
     * PNG/WebP/JPEG image as a compact Base64 string safe for SharedPreferences & Backup/Restore.
     */
    public static String importImage(byte[] source) throws IOException {
        if (source == null || source.length == 0 || source.length > MAX_IMPORT_BYTES) {
            throw new IOException("Image is empty or too large");
        }
        BitmapFactory.Options bounds = decodeBounds(source);
        if (!isSupportedMime(bounds.outMimeType)
                || bounds.outWidth <= 0
                || bounds.outHeight <= 0
                || (long) bounds.outWidth * bounds.outHeight > MAX_SOURCE_PIXELS
                || Math.max(bounds.outWidth, bounds.outHeight) > 16384) {
            throw new IOException("Unsupported image format or dimensions");
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        opts.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / opts.inSampleSize
                > MAX_STORED_IMAGE_EDGE * 2) {
            opts.inSampleSize *= 2;
        }

        Bitmap decoded = BitmapFactory.decodeByteArray(source, 0, source.length, opts);
        if (decoded == null) {
            throw new IOException("Image could not be decoded");
        }
        Bitmap scaled = decoded;
        try {
            float scale = Math.min(1f,
                    (float) MAX_STORED_IMAGE_EDGE
                            / Math.max(decoded.getWidth(), decoded.getHeight()));
            if (scale < 1f) {
                int targetW = Math.max(1, Math.round(decoded.getWidth() * scale));
                int targetH = Math.max(1, Math.round(decoded.getHeight() * scale));
                scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true);
            }
            byte[] encoded = compressWithinBudget(scaled);
            if (encoded == null || encoded.length > MAX_STORED_BINARY_BYTES) {
                throw new IOException("Image exceeds storage budget");
            }
            return Base64.getEncoder().encodeToString(encoded);
        } finally {
            if (scaled != decoded) {
                scaled.recycle();
            }
            decoded.recycle();
        }
    }

    private static byte[] compressWithinBudget(Bitmap bitmap) {
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
                && pngOut.size() <= MAX_STORED_BINARY_BYTES) {
            return pngOut.toByteArray();
        }
        // Photographic images with many colors may be large as PNG; fall back to WebP.
        Bitmap.CompressFormat webpFormat = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSY
                : Bitmap.CompressFormat.WEBP;
        for (int quality : new int[] {88, 75, 60}) {
            ByteArrayOutputStream webpOut = new ByteArrayOutputStream();
            if (bitmap.compress(webpFormat, quality, webpOut)
                    && webpOut.size() <= MAX_STORED_BINARY_BYTES) {
                return webpOut.toByteArray();
            }
        }
        return null;
    }

    private static boolean isSupportedMime(String mime) {
        return "image/png".equals(mime)
                || "image/jpeg".equals(mime)
                || "image/webp".equals(mime);
    }

    private static BitmapFactory.Options decodeBounds(byte[] bytes) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        return options;
    }

    private static byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }
}
