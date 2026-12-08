package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Один прямоугольник с фотографиями без полей: 1 — целиком во всю ширину,
 * 2 — рядом, 3 — большая слева и две справа, 4 — сетка 2×2, 5–10 — ровные ряды
 * по три. Несколько фото обрезаются по центру, чтобы заполнить ячейки.
 */
public class PhotoCollage extends View {

    public interface OnOpen {
        void onOpen(int index);
    }

    private final List<AttachmentInfo> photos = new ArrayList<AttachmentInfo>();
    private final List<Bitmap> bitmaps = new ArrayList<Bitmap>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private OnOpen onOpen;
    private int[] cells = new int[0];
    private int radius;

    public PhotoCollage(Context c) {
        super(c);
        radius = Ui.dp(c, 12);
        fill.setColor(0xFF20242A);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setPhotos(List<AttachmentInfo> list, OnOpen open) {
        photos.clear();
        bitmaps.clear();
        if (list != null) photos.addAll(list);
        int px = getResources().getDisplayMetrics().widthPixels;
        int thumbPx = photos.size() == 1 ? Math.max(Ui.dp(getContext(), 320), px) : Ui.dp(getContext(), 320);
        for (AttachmentInfo a : photos) {
            bitmaps.add(AttachStore.thumb(a, thumbPx));
        }
        onOpen = open;
        requestLayout();
        invalidate();
    }

    private int heightFor(int w) {
        int n = Math.max(1, photos.size());
        if (n == 1) {
            Bitmap b = bitmaps.isEmpty() ? null : bitmaps.get(0);
            float ratio = b != null && b.getWidth() > 0
                    ? b.getHeight() / (float) b.getWidth() : 0.72f;
            // Одиночное фото не режем: высота по натуральным пропорциям.
            return Math.max(Ui.dp(getContext(), 80), Math.round(w * ratio));
        }
        if (n == 2) return Math.round(w * 0.62f);
        if (n == 3) return Math.round(w * 0.76f);
        if (n == 4) return w;
        int rows = (n + 2) / 3;
        return Math.min(Ui.dp(getContext(), 460), Math.round(w * rows / 3f));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (w <= 0) w = Ui.dp(getContext(), 260);
        setMeasuredDimension(w, heightFor(w));
    }

    private void layoutCells(int w, int h) {
        int n = photos.size();
        cells = new int[n * 4];
        if (n == 0) return;
        if (n == 1) {
            setCell(0, 0, 0, w, h);
        } else if (n == 2) {
            int half = w / 2;
            setCell(0, 0, 0, half, h);
            setCell(1, half, 0, w - half, h);
        } else if (n == 3) {
            int left = Math.round(w * 0.66f);
            int top = h / 2;
            setCell(0, 0, 0, left, h);
            setCell(1, left, 0, w - left, top);
            setCell(2, left, top, w - left, h - top);
        } else if (n == 4) {
            int cx = w / 2;
            int cy = h / 2;
            setCell(0, 0, 0, cx, cy);
            setCell(1, cx, 0, w - cx, cy);
            setCell(2, 0, cy, cx, h - cy);
            setCell(3, cx, cy, w - cx, h - cy);
        } else {
            int rows = (n + 2) / 3;
            int rowH = h / rows;
            int idx = 0;
            for (int r = 0; r < rows; r++) {
                int count = Math.min(3, n - idx);
                int cw = w / count;
                for (int c = 0; c < count; c++) {
                    int x = c * cw;
                    setCell(idx, x, r * rowH, (c == count - 1 ? w : x + cw) - x, rowH);
                    idx++;
                }
            }
        }
    }

    private void setCell(int i, int x, int y, int w, int h) {
        cells[i * 4] = x;
        cells[i * 4 + 1] = y;
        cells[i * 4 + 2] = w;
        cells[i * 4 + 3] = h;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        layoutCells(w, h);
        rect.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(fill.getColor());
        for (int i = 0; i < photos.size(); i++) {
            int x = cells[i * 4];
            int y = cells[i * 4 + 1];
            int cw = cells[i * 4 + 2];
            int ch = cells[i * 4 + 3];
            Bitmap b = i < bitmaps.size() ? bitmaps.get(i) : null;
            if (b == null || b.isRecycled()) continue;
            boolean single = photos.size() == 1;
            float scale = single
                    ? Math.min(cw / (float) b.getWidth(), ch / (float) b.getHeight())
                    : Math.max(cw / (float) b.getWidth(), ch / (float) b.getHeight());
            float dw = b.getWidth() * scale;
            float dh = b.getHeight() * scale;
            float dx = x + (cw - dw) / 2f;
            float dy = y + (ch - dh) / 2f;
            c.save();
            c.clipRect(x, y, x + cw, y + ch);
            c.drawBitmap(b, dx, dy, paint);
            c.restore();
        }
        c.restore();
        // Тонкая рамка по краю, чтобы светлые фото не сливались с фоном пузыря.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 0.5f));
        paint.setColor(0x22000000);
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            int n = photos.size();
            layoutCells(getWidth(), getHeight());
            for (int i = 0; i < n; i++) {
                int x = cells[i * 4];
                int y = cells[i * 4 + 1];
                int w = cells[i * 4 + 2];
                int h = cells[i * 4 + 3];
                if (e.getX() >= x && e.getX() < x + w && e.getY() >= y && e.getY() < y + h) {
                    performClick();
                    if (onOpen != null) onOpen.onOpen(i);
                    return true;
                }
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
