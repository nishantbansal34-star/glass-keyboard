package com.nishant.glasskeys;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** A scrollable (inside a ScrollView) grid of emoji drawn on one canvas — fast even with hundreds. */
public class EmojiGrid extends View {
    public interface OnPick { void pick(String emoji); }
    /** A skin tone was chosen by holding an emoji (0 = default yellow … 5 = darkest). */
    public interface OnTone { void tone(int tone); }

    private final List<String> items = new ArrayList<>();
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GlassPainter gp;
    private final float dp;
    private Theme theme = Theme.get(0);
    private OnPick onPick;
    private int cols = 8;
    private float cell;
    private int pressed = -1;
    private float downX, downY;
    private String emptyText = "";
    public Runnable feedback;
    private OnTone onTone;
    public void setOnTone(OnTone t) { onTone = t; }
    /** Text faces etc.: 3 wide cells per row instead of square emoji cells. */
    private boolean wide;
    private float rowH;
    // hold an emoji -> skin tone picker
    private int toneFor = -1, toneSel = -1;
    private final RectF toneRect = new RectF();
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable openTones = () -> {
        if (pressed < 0 || !Emojis.takesTone(items.get(pressed))) return;
        toneFor = pressed;
        toneSel = 0;
        getParent().requestDisallowInterceptTouchEvent(true);
        if (feedback != null) feedback.run();
        invalidate();
    };

    public EmojiGrid(Context c, GlassPainter gp) {
        super(c);
        this.gp = gp;
        dp = c.getResources().getDisplayMetrics().density;
        tp.setTextAlign(Paint.Align.CENTER);
    }

    public void setTheme(Theme t) { theme = t; invalidate(); }
    public void setOnPick(OnPick p) { onPick = p; }

    public void setItems(List<String> list, String empty) {
        items.clear();
        items.addAll(list);
        emptyText = empty;
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        wide = false;
        for (String s : items) if (s.codePointCount(0, s.length()) > 3 && !s.contains("\u200D")) { wide = true; break; }
        cols = wide ? 3 : Math.max(6, (int) (w / (46 * dp)));
        cell = w / (float) cols;
        rowH = wide ? 50 * dp : cell;
        int rows = (items.size() + cols - 1) / cols;
        setMeasuredDimension(w, Math.max((int) (rows * rowH + 8 * dp), (int) (120 * dp)));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (items.isEmpty()) {
            tp.setTextSize(14 * dp);
            tp.setColor(theme.subText);
            c.drawText(emptyText, getWidth() / 2f, 60 * dp, tp);
            return;
        }
        gp.setOriginFromView(this);
        tp.setTextSize(wide ? 15 * dp : cell * 0.56f);
        tp.setColor(wide ? theme.text : 0xFF000000);
        Paint.FontMetrics fm = tp.getFontMetrics();
        for (int i = 0; i < items.size(); i++) {
            float x = (i % cols) * cell, y = (i / cols) * rowH + 4 * dp;
            if (i == pressed && toneFor < 0) {
                RectF r = new RectF(x + 3 * dp, y + 3 * dp, x + cell - 3 * dp, y + rowH - 3 * dp);
                gp.drawGlass(c, r, 10 * dp, GlassPainter.STYLE_KEY, true, theme);
            }
            c.drawText(items.get(i), x + cell / 2, y + rowH / 2 - (fm.ascent + fm.descent) / 2, tp);
        }
        if (toneFor >= 0) drawTones(c);
    }

    private void drawTones(Canvas c) {
        float x = (toneFor % cols) * cell + cell / 2, y = (toneFor / cols) * rowH + 4 * dp;
        float w = Math.min(getWidth() - 8 * dp, 6 * 44 * dp), hh = 52 * dp;
        float left = Math.max(4 * dp, Math.min(getWidth() - 4 * dp - w, x - w / 2));
        float top = y - hh - 4 * dp;
        if (top < 0) top = y + rowH + 4 * dp;   // first row: show below
        toneRect.set(left, top, left + w, top + hh);
        gp.drawGlass(c, toneRect, 14 * dp, GlassPainter.STYLE_KEY, false, theme);
        float cw = w / 6f;
        tp.setTextSize(cw * 0.6f);
        tp.setColor(0xFF000000);
        Paint.FontMetrics fm = tp.getFontMetrics();
        String e = items.get(toneFor);
        for (int t = 0; t < 6; t++) {
            float cx = left + cw * t + cw / 2;
            if (t == toneSel) gp.drawGlass(c, new RectF(cx - cw / 2 + 3 * dp, top + 4 * dp, cx + cw / 2 - 3 * dp, top + hh - 4 * dp), 10 * dp, GlassPainter.STYLE_KEY, true, theme);
            String v = t == 0 ? e.replace("\uD83C\uDFFB", "").replace("\uD83C\uDFFC", "").replace("\uD83C\uDFFD", "").replace("\uD83C\uDFFE", "").replace("\uD83C\uDFFF", "") : Emojis.withTone(toneless(e), t);
            c.drawText(v, cx, top + hh / 2 - (fm.ascent + fm.descent) / 2, tp);
        }
    }

    private static String toneless(String e) {
        for (int t = 1; t < Emojis.TONES.length; t++) e = e.replace(Emojis.TONES[t], "");
        return e;
    }

    private int indexAt(float x, float y) {
        int col = (int) (x / cell), row = (int) ((y - 4 * dp) / rowH);
        int i = row * cols + col;
        return (col >= 0 && col < cols && row >= 0 && i < items.size()) ? i : -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                pressed = indexAt(downX, downY);
                toneFor = -1;
                if (pressed >= 0 && !wide) h.postDelayed(openTones, 380);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (toneFor >= 0) {
                    float cw = toneRect.width() / 6f;
                    int t = (int) ((e.getX() - toneRect.left) / cw);
                    t = Math.max(0, Math.min(5, t));
                    if (t != toneSel) { toneSel = t; invalidate(); }
                    return true;
                }
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 12 * dp && pressed != -1) { pressed = -1; h.removeCallbacks(openTones); invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(openTones);
                if (toneFor >= 0) {
                    String base = toneless(items.get(toneFor));
                    String v = toneSel == 0 ? base : Emojis.withTone(base, toneSel);
                    int t = toneSel;
                    toneFor = -1; pressed = -1;
                    invalidate();
                    if (onTone != null) onTone.tone(t);
                    if (onPick != null) onPick.pick(v);
                    return true;
                }
                int p = pressed;
                pressed = -1;
                invalidate();
                if (p >= 0 && onPick != null) {
                    if (feedback != null) feedback.run();
                    onPick.pick(items.get(p));
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(openTones);
                toneFor = -1;
                pressed = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
