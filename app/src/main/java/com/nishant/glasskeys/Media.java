package com.nishant.glasskeys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Your stickers (files/stickers, PNG cut-outs) and GIFs (files/gifs), kept on the phone. */
final class Media {
    static File dir(Context c, String kind) {
        File d = new File(c.getFilesDir(), kind);
        d.mkdirs();
        return d;
    }

    /** Stickers then GIFs, newest first. */
    static List<File> all(Context c) {
        List<File> out = new ArrayList<>();
        for (String kind : new String[]{"stickers", "gifs"}) {
            File[] f = dir(c, kind).listFiles();
            if (f == null) continue;
            Arrays.sort(f, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            out.addAll(Arrays.asList(f));
        }
        return out;
    }

    static boolean isGif(File f) { return f.getName().toLowerCase().endsWith(".gif"); }

    private static final android.util.LruCache<String, Bitmap> THUMBS = new android.util.LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    /** A small preview (a GIF shows its first frame). */
    static Bitmap thumb(File f, int px) {
        String key = f.getPath() + ":" + f.lastModified() + ":" + px;
        Bitmap b = THUMBS.get(key);
        if (b != null) return b;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= px) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b != null) THUMBS.put(key, b);
        return b;
    }

    private Media() { }
}
