package com.nishant.glasskeys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Grid of your stickers and GIFs inside the keyboard: tap one to send it. */
public class MediaGrid extends View {
    public interface OnPick { void pick(File f); }

    private final List<File> items = new ArrayList<>();
    private final GlassPainter gp;
    private final float dp;
    private Theme theme = Theme.get(0);
    private OnPick onPick;
    private int cols = 4;
    private float cell;
    private int pressed = -1;
    private float downX, downY;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    public Runnable feedback;

    public MediaGrid(Context c, GlassPainter gp) {
        super(c);
        this.gp = gp;
        dp = c.getResources().getDisplayMetrics().density;
        tp.setTextAlign(Paint.Align.CENTER);
    }

    public void setTheme(Theme t) { theme = t; invalidate(); }
    public void setOnPick(OnPick p) { onPick = p; }

    public void setItems(List<File> l) {
        items.clear();
        items.addAll(l);
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        cols = Math.max(4, (int) (w / (92 * dp)));
        cell = w / (float) cols;
        int rows = (items.size() + cols - 1) / cols;
        setMeasuredDimension(w, Math.max((int) (rows * cell + 8 * dp), (int) (160 * dp)));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (items.isEmpty()) {
            tp.setTextSize(14 * dp);
            tp.setColor(theme.subText);
            c.drawText("No stickers or GIFs yet", getWidth() / 2f, 60 * dp, tp);
            tp.setTextSize(12.5f * dp);
            c.drawText("Tap the gear to make stickers from your photos or add GIFs", getWidth() / 2f, 82 * dp, tp);
            return;
        }
        gp.setOriginFromView(this);
        int px = (int) cell;
        for (int i = 0; i < items.size(); i++) {
            float x = (i % cols) * cell, y = (i / cols) * cell + 4 * dp;
            RectF r = new RectF(x + 4 * dp, y + 4 * dp, x + cell - 4 * dp, y + cell - 4 * dp);
            if (i == pressed) {
                gp.drawGlass(c, r, 12 * dp, GlassPainter.STYLE_KEY, true, theme);
                c.save();
                c.scale(0.96f, 0.96f, r.centerX(), r.centerY());
            }
            File f = items.get(i);
            Bitmap b = Media.thumb(f, px);
            if (b != null) {
                float s = Math.min((r.width() - 6 * dp) / b.getWidth(), (r.height() - 6 * dp) / b.getHeight());
                float bw = b.getWidth() * s, bh = b.getHeight() * s;
                c.drawBitmap(b, null, new RectF(r.centerX() - bw / 2, r.centerY() - bh / 2, r.centerX() + bw / 2, r.centerY() + bh / 2), bmp);
            }
            if (Media.isGif(f)) {
                tp.setTextSize(9.5f * dp);
                tp.setFakeBoldText(true);
                RectF badge = new RectF(r.right - 30 * dp, r.bottom - 17 * dp, r.right - 4 * dp, r.bottom - 4 * dp);
                tp.setColor(0x99000000);
                c.drawRoundRect(badge, 5 * dp, 5 * dp, tp);
                tp.setColor(0xFFFFFFFF);
                c.drawText("GIF", badge.centerX(), badge.centerY() + 3.4f * dp, tp);
                tp.setFakeBoldText(false);
            }
            if (i == pressed) c.restore();
        }
    }

    private int indexAt(float x, float y) {
        int col = (int) (x / cell), row = (int) ((y - 4 * dp) / cell);
        int i = row * cols + col;
        return col >= 0 && col < cols && row >= 0 && i < items.size() ? i : -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                pressed = indexAt(downX, downY);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed != -1 && Math.hypot(e.getX() - downX, e.getY() - downY) > 12 * dp) { pressed = -1; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP: {
                int p = pressed;
                pressed = -1;
                invalidate();
                if (p >= 0 && onPick != null) { if (feedback != null) feedback.run(); onPick.pick(items.get(p)); }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
