package com.hyperos.iconcustomizer.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.ExifInterface;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * Framework-only bitmap utilities shared by the module UI and injected hooks.
 */
public final class IconArt {
    private IconArt() {
    }

    public static byte[] readAll(InputStream in) throws Exception {
        if (in == null) {
            return null;
        }
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int total = 0;
            int n;
            while ((n = input.read(buf)) > 0) {
                total += n;
                if (total > 24 * 1024 * 1024) {
                    throw new IllegalStateException("image is too large");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** Decodes a photo, applies EXIF rotation, downsamples it and caps the largest side. */
    public static Bitmap decodeScaled(byte[] data, int maxSide) {
        if (data == null || data.length == 0) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxDim / sample > maxSide * 2) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp;
        try {
            bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
        if (bmp == null) {
            return null;
        }
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(data));
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Throwable ignored) {
        }
        if (orientation != ExifInterface.ORIENTATION_NORMAL
                && orientation != ExifInterface.ORIENTATION_UNDEFINED) {
            Bitmap rotated = rotateForExif(bmp, orientation);
            if (rotated != null && rotated != bmp) {
                bmp.recycle();
                bmp = rotated;
            }
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int currentMax = Math.max(w, h);
        if (currentMax > maxSide) {
            float scale = (float) maxSide / (float) currentMax;
            int nw = Math.max(1, Math.round(w * scale));
            int nh = Math.max(1, Math.round(h * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
            if (scaled != bmp) {
                bmp.recycle();
                bmp = scaled;
            }
        }
        return bmp;
    }

    private static Bitmap rotateForExif(Bitmap src, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90);
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270);
                m.postScale(-1, 1);
                break;
            default:
                return src;
        }
        try {
            return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        } catch (Throwable t) {
            return src;
        }
    }

    /**
     * Center-crops {@code src} to the requested aspect ratio and draws it into a rounded bitmap.
     *
     * @param cornerRatio corner radius as a fraction of the shorter output side
     */
    public static Bitmap centerCropRounded(
            Bitmap src, float aspectW, float aspectH, int outW, int outH, float cornerRatio) {
        if (src == null || src.isRecycled() || outW <= 0 || outH <= 0) {
            return null;
        }
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= 0 || sh <= 0) {
            return null;
        }
        float targetAspect = aspectW / aspectH;
        float srcAspect = (float) sw / (float) sh;
        float cropW;
        float cropH;
        if (srcAspect > targetAspect) {
            cropH = sh;
            cropW = Math.max(1f, sh * targetAspect);
        } else {
            cropW = sw;
            cropH = Math.max(1f, sw / targetAspect);
        }
        float left = (sw - cropW) / 2f;
        float top = (sh - cropH) / 2f;

        Bitmap out;
        try {
            out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return null;
        }
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        RectF srcRect = new RectF(left, top, left + cropW, top + cropH);
        RectF dstRect = new RectF(0, 0, outW, outH);
        matrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        float radius = Math.min(outW, outH) * cornerRatio;
        if (radius > 0f) {
            canvas.drawRoundRect(dstRect, radius, radius, paint);
        } else {
            canvas.drawRect(dstRect, paint);
        }
        return out;
    }

    public static Bitmap squareIcon(Bitmap src, int outSize, float cornerRatio) {
        return centerCropRounded(src, 1f, 1f, outSize, outSize, cornerRatio);
    }

    public static Bitmap spanIcon(Bitmap src, int spanX, int spanY) {
        return spanIcon(src, spanX, spanY, true);
    }

    /**
     * Crops {@code src} to the aspect ratio of the target span.
     *
     * @param preRound whether to bake rounded corners into the bitmap. BigShortcutIcon in HyperOS
     *                 applies its own exact corner mask via roundedIcon(), so big icons pass
     *                 {@code false} to avoid double rounding.
     */
    public static Bitmap spanIcon(Bitmap src, int spanX, int spanY, boolean preRound) {
        if (spanX >= 2 && spanY == 1) {
            return spanIconAspect(src, 2f, 1f, preRound);
        }
        if (spanX == 1 && spanY >= 2) {
            return spanIconAspect(src, 1f, 2f, preRound);
        }
        if (spanX >= 2 && spanY >= 2) {
            return spanIconAspect(src, 1f, 1f, preRound);
        }
        return centerCropRounded(src, 1f, 1f, 384, 384, preRound ? 0.235f : 0f);
    }

    /**
     * Crops {@code src} to an exact target aspect ratio (for example the real pixel aspect of a
     * HyperOS big-icon view) so the bitmap is never stretched when the host draws it into bounds.
     */
    public static Bitmap spanIconAspect(Bitmap src, float aspectW, float aspectH, boolean preRound) {
        if (src == null || src.isRecycled() || aspectW <= 0f || aspectH <= 0f) {
            return null;
        }
        float aspect = aspectW / aspectH;
        int outW;
        int outH;
        if (aspect >= 1f) {
            outW = 512;
            outH = Math.max(1, Math.round(512f / aspect));
        } else {
            outH = 512;
            outW = Math.max(1, Math.round(512f * aspect));
        }
        return centerCropRounded(src, aspectW, aspectH, outW, outH, preRound ? 0.14f : 0f);
    }
}