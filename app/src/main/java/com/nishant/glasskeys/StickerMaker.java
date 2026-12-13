package com.nishant.glasskeys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.net.Uri;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Turns a photo into a sticker: the phone cuts out the main subject (ML Kit, on the phone; the cut-out model
 * comes with Google Play services), adds a white sticker outline and saves a 512×512 PNG.
 * If cutting out isn't available, the photo becomes a rounded square sticker instead.
 */
final class StickerMaker {
    /** Run on a background thread. Returns the saved file, or null. "cut" tells whether the subject was cut out. */
    static File make(Context c, Uri uri, boolean[] cut) {
        Bitmap src = load(c, uri, 1280);
        if (src == null) return null;
        Bitmap fg = null;
        try {
            SubjectSegmenter seg = SubjectSegmentation.getClient(new SubjectSegmenterOptions.Builder().enableForegroundBitmap().build());
            SubjectSegmentationResult r = Tasks.await(seg.process(InputImage.fromBitmap(src, 0)), 30, java.util.concurrent.TimeUnit.SECONDS);
            fg = r.getForegroundBitmap();
            seg.close();
        } catch (Exception ignored) { }
        Bitmap out;
        if (fg != null && trim(fg) != null) {
            out = outlined(trim(fg));
            cut[0] = true;
        } else {
            out = rounded(src);
            cut[0] = false;
        }
        File f = new File(Media.dir(c, "stickers"), "stk_" + System.currentTimeMillis() + ".png");
        try (FileOutputStream o = new FileOutputStream(f)) { out.compress(Bitmap.CompressFormat.PNG, 100, o); }
        catch (Exception e) { return null; }
        return f;
    }

    private static Bitmap load(Context c, Uri uri, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return null;
            int rot = 0;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) {
                android.media.ExifInterface ex = new android.media.ExifInterface(in);
                int or = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                rot = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            } catch (Exception ignored) { }
            if (rot != 0) {
                Matrix m = new Matrix();
                m.postRotate(rot);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            return b.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Exception e) { return null; }
    }

    /** Crops to the visible subject. */
    private static Bitmap trim(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int l = w, t = h, r = -1, bt = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((px[y * w + x] >>> 24) > 24) {
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bt) bt = y;
        }
        if (r < l || bt < t || (r - l) * (bt - t) < 400) return null;
        return Bitmap.createBitmap(b, l, t, r - l + 1, bt - t + 1);
    }

    /** 512×512 with a white sticker border and a soft shadow, like real stickers. */
    private static Bitmap outlined(Bitmap fg) {
        final int S = 512, PAD = 22, BORDER = 10;
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        float sc = Math.min((S - 2f * PAD) / fg.getWidth(), (S - 2f * PAD) / fg.getHeight());
        int w = Math.round(fg.getWidth() * sc), h = Math.round(fg.getHeight() * sc);
        Bitmap s = Bitmap.createScaledBitmap(fg, Math.max(1, w), Math.max(1, h), true);
        float x = (S - w) / 2f, y = (S - h) / 2f;
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        shadow.setColorFilter(new PorterDuffColorFilter(0x33000000, PorterDuff.Mode.SRC_IN));
        shadow.setMaskFilter(new android.graphics.BlurMaskFilter(8, android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawBitmap(s, x, y + 4, shadow);
        Paint white = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        white.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        for (int a = 0; a < 24; a++) {
            double ang = a * Math.PI / 12;
            c.drawBitmap(s, x + (float) Math.cos(ang) * BORDER, y + (float) Math.sin(ang) * BORDER, white);
        }
        c.drawBitmap(s, x, y, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    /** Fallback: a centre square with rounded corners and a white rim. */
    private static Bitmap rounded(Bitmap src) {
        final int S = 512, PAD = 14;
        int side = Math.min(src.getWidth(), src.getHeight());
        Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        android.graphics.RectF r = new android.graphics.RectF(PAD, PAD, S - PAD, S - PAD);
        c.drawRoundRect(r, 64, 64, p);
        android.graphics.Path clip = new android.graphics.Path();
        android.graphics.RectF in = new android.graphics.RectF(PAD + 10, PAD + 10, S - PAD - 10, S - PAD - 10);
        clip.addRoundRect(in, 56, 56, android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawBitmap(sq, null, in, new Paint(Paint.FILTER_BITMAP_FLAG));
        c.restore();
        return out;
    }

    private StickerMaker() { }
}
