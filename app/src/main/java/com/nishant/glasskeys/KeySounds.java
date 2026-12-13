package com.nishant.glasskeys;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/**
 * Key sounds made for each theme, synthesised on the phone (no sound files shipped):
 * Liquid Glass — a small glass tick · Shadow Realm — a low thock · Still — a muted click · Soft Glass — a soft pop.
 * Space / delete / enter use a deeper variant. Silent and vibrate mode are respected.
 */
final class KeySounds {
    private static final int RATE = 44100;
    private SoundPool pool;
    private final int[][] ids = new int[4][2];
    private final AudioManager audio;
    private final Context ctx;
    private boolean ready;

    KeySounds(Context c) {
        ctx = c.getApplicationContext();
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    private void init() {
        if (pool != null) return;
        pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        File dir = new File(ctx.getCacheDir(), "keysounds");
        dir.mkdirs();
        for (int pack = 0; pack < 4; pack++) for (int v = 0; v < 2; v++) {
            File f = new File(dir, "k" + pack + v + "_2.wav");
            if (!f.exists()) write(f, synth(pack, v == 1));
            ids[pack][v] = pool.load(f.getPath(), 1);
        }
        ready = true;
    }

    /** Plays the theme's key sound; deep = space, delete, enter, shift. */
    void play(int pack, boolean deep, float volume) {
        if (audio != null && audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        try {
            init();
            if (!ready) return;
            int p = Math.max(0, Math.min(3, pack));
            pool.play(ids[p][deep ? 1 : 0], volume, volume, 1, 0, 1f);
        } catch (Exception ignored) { }
    }

    void release() { if (pool != null) { pool.release(); pool = null; ready = false; } }

    // ---------------------------------------------------------------- synthesis

    static float[] synth(int pack, boolean deep) {
        float k = deep ? 0.72f : 1f;
        Random r = new Random(7 + pack);
        int n;
        float[] out;
        switch (pack) {
            case 1: { // Shadow Realm: low wooden thock with a falling pitch
                n = (int) (0.09f * RATE); out = new float[n];
                float ph = 0, lp = 0;
                for (int i = 0; i < n; i++) {
                    float t = i / (float) RATE;
                    float f = (175 - 55 * Math.min(1f, t / 0.05f)) * k;
                    ph += 2 * Math.PI * f / RATE;
                    float body = (float) Math.sin(ph) * (float) Math.exp(-t / 0.028f);
                    lp += 0.25f * ((r.nextFloat() * 2 - 1) - lp);
                    float click = lp * (float) Math.exp(-t / 0.004f);
                    out[i] = 0.55f * body + 0.35f * click;
                }
                break;
            }
            case 2: { // Still: a short, muted click
                n = (int) (0.04f * RATE); out = new float[n];
                float lp = 0;
                for (int i = 0; i < n; i++) {
                    float t = i / (float) RATE;
                    lp += 0.35f * ((r.nextFloat() * 2 - 1) - lp);
                    out[i] = 0.32f * lp * (float) Math.exp(-t / 0.006f)
                            + 0.12f * (float) Math.sin(2 * Math.PI * 900 * k * t) * (float) Math.exp(-t / 0.008f);
                }
                break;
            }
            case 3: { // Soft Glass: soft rounded pop
                n = (int) (0.06f * RATE); out = new float[n];
                float ph = 0;
                for (int i = 0; i < n; i++) {
                    float t = i / (float) RATE;
                    float f = (1500 - 400 * Math.min(1f, t / 0.012f)) * k;
                    ph += 2 * Math.PI * f / RATE;
                    out[i] = (0.38f * (float) Math.sin(ph) + 0.08f * (float) Math.sin(2 * ph)) * (float) Math.exp(-t / 0.014f);
                }
                break;
            }
            default: { // Liquid Glass: a tiny glass tick (inharmonic partials ring like glass)
                n = (int) (0.07f * RATE); out = new float[n];
                for (int i = 0; i < n; i++) {
                    float t = i / (float) RATE;
                    float env = (float) Math.exp(-t / 0.018f);
                    float s = 0.30f * (float) Math.sin(2 * Math.PI * 2950 * k * t)
                            + 0.16f * (float) Math.sin(2 * Math.PI * 4430 * k * t) * (float) Math.exp(-t / 0.010f)
                            + 0.06f * (float) Math.sin(2 * Math.PI * 7010 * k * t) * (float) Math.exp(-t / 0.006f);
                    float tr = i < RATE / 500 ? 0.25f * (r.nextFloat() * 2 - 1) * (1 - i / (RATE / 500f)) : 0f;
                    out[i] = s * env + tr;
                }
            }
        }
        // 0.6 ms fade-in so nothing pops
        int a = (int) (0.0006f * RATE);
        for (int i = 0; i < a && i < out.length; i++) out[i] *= i / (float) a;
        return out;
    }

    private static void write(File f, float[] s) {
        int bytes = s.length * 2;
        byte[] h = new byte[44 + bytes];
        put(h, 0, "RIFF"); le32(h, 4, 36 + bytes); put(h, 8, "WAVE"); put(h, 12, "fmt ");
        le32(h, 16, 16); le16(h, 20, 1); le16(h, 22, 1); le32(h, 24, RATE); le32(h, 28, RATE * 2); le16(h, 32, 2); le16(h, 34, 16);
        put(h, 36, "data"); le32(h, 40, bytes);
        for (int i = 0; i < s.length; i++) {
            int v = Math.max(-32767, Math.min(32767, Math.round(s[i] * 32767)));
            h[44 + 2 * i] = (byte) v; h[45 + 2 * i] = (byte) (v >> 8);
        }
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(h); } catch (Exception ignored) { }
    }

    private static void put(byte[] b, int o, String s) { for (int i = 0; i < 4; i++) b[o + i] = (byte) s.charAt(i); }
    private static void le32(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
}
