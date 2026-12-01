package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Простейший редактор фона: изображение вписывается в экран, поверх него
 * рамка-обрезка с четырьмя углами (двигается целиком и тянется за угол).
 */
public class CropView extends View {

    private static final int MODE_NONE = 0;
    private static final int MODE_MOVE = 1;
    private static final int MODE_LT = 2;
    private static final int MODE_RT = 3;
    private static final int MODE_LB = 4;
    private static final int MODE_RB = 5;

    private Bitmap bmp;
    private final RectF image = new RectF();
    private final RectF crop = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int mode = MODE_NONE;
    private float lastX, lastY;
    private int darken;
    /** Желаемое соотношение сторон рамки (ширина/высота); 0 — свободная рамка. */
    private float aspect;

    public CropView(Context c) {
        super(c);
        init();
    }

    public CropView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    public CropView(Context c, AttributeSet a, int defStyle) {
        super(c, a, defStyle);
        init();
    }

    private void init() {
        dim.setStyle(Paint.Style.FILL);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Ui.dp(getContext(), 2));
    }

    /** Рамка по умолчанию под пропорции экрана: сразу видно, что попадёт в фон. */
    public void setAspect(float wOverH) {
        aspect = wOverH > 0 ? wOverH : 0;
        if (bmp != null) {
            fit();
            invalidate();
        }
    }

    public void setBitmap(Bitmap b) {
        bmp = b;
        fit();
        invalidate();
    }

    public Bitmap getBitmap() {
        return bmp;
    }

    public void setDarken(int percent) {
        darken = Math.max(0, Math.min(100, percent));
        invalidate();
    }

    /** Поворот на 90° по часовой стрелке; рамка сбрасывается на весь кадр. */
    public void rotate() {
        if (bmp == null) return;
        Matrix m = new Matrix();
        m.postRotate(90);
        Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
        if (r != bmp) bmp.recycle();
        bmp = r;
        fit();
        invalidate();
    }

    private void fit() {
        int w = getWidth();
        int h = getHeight();
        if (bmp == null || w <= 0 || h <= 0) return;
        float s = Math.min(w / (float) bmp.getWidth(), h / (float) bmp.getHeight());
        float iw = bmp.getWidth() * s;
        float ih = bmp.getHeight() * s;
        float l = (w - iw) / 2f;
        float t = (h - ih) / 2f;
        image.set(l, t, l + iw, t + ih);
        if (aspect > 0) {
            // Наибольший прямоугольник нужных пропорций внутри картинки.
            float cw = iw;
            float ch = cw / aspect;
            if (ch > ih) {
                ch = ih;
                cw = ch * aspect;
            }
            float cx = (w - cw) / 2f;
            float cy = (h - ch) / 2f;
            crop.set(cx, cy, cx + cw, cy + ch);
        } else {
            // отступ, чтобы за углы было удобно тянуть
            float inset = Math.min(iw, ih) * 0.06f;
            crop.set(image.left + inset, image.top + inset, image.right - inset, image.bottom - inset);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bmp == null) return;
        canvas.drawBitmap(bmp, null, image, paint);

        dim.setColor(0x99000000);
        if (crop.top > image.top) canvas.drawRect(image.left, image.top, image.right, crop.top, dim);
        if (crop.bottom < image.bottom) canvas.drawRect(image.left, crop.bottom, image.right, image.bottom, dim);
        if (crop.left > image.left) canvas.drawRect(image.left, crop.top, crop.left, crop.bottom, dim);
        if (crop.right < image.right) canvas.drawRect(crop.right, crop.top, image.right, crop.bottom, dim);

        if (darken > 0) {
            dim.setColor((Math.round(darken * 255f / 100f) << 24) | 0x000000);
            canvas.drawRect(crop, dim);
        }

        border.setColor(Ui.attr(getContext(), R.attr.c_accent));
        canvas.drawRect(crop, border);

        float r = Ui.dp(getContext(), 6);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(crop.left, crop.top, r, paint);
        canvas.drawCircle(crop.right, crop.top, r, paint);
        canvas.drawCircle(crop.left, crop.bottom, r, paint);
        canvas.drawCircle(crop.right, crop.bottom, r, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bmp == null) return false;
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = pick(x, y);
                lastX = x;
                lastY = y;
                return mode != MODE_NONE;
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_NONE) return false;
                if (mode == MODE_MOVE) {
                    float dx = x - lastX;
                    float dy = y - lastY;
                    if (crop.left + dx >= image.left && crop.right + dx <= image.right) crop.offset(dx, 0);
                    if (crop.top + dy >= image.top && crop.bottom + dy <= image.bottom) crop.offset(0, dy);
                } else {
                    resize(x, y);
                }
                lastX = x;
                lastY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = MODE_NONE;
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private int pick(float x, float y) {
        float t = Ui.dp(getContext(), 30);
        if (near(x, y, crop.left, crop.top, t)) return MODE_LT;
        if (near(x, y, crop.right, crop.top, t)) return MODE_RT;
        if (near(x, y, crop.left, crop.bottom, t)) return MODE_LB;
        if (near(x, y, crop.right, crop.bottom, t)) return MODE_RB;
        if (crop.contains(x, y)) return MODE_MOVE;
        return MODE_NONE;
    }

    private boolean near(float x, float y, float cx, float cy, float t) {
        return Math.abs(x - cx) <= t && Math.abs(y - cy) <= t;
    }

    private void resize(float x, float y) {
        float min = Ui.dp(getContext(), 64);
        x = Math.max(image.left, Math.min(image.right, x));
        y = Math.max(image.top, Math.min(image.bottom, y));
        switch (mode) {
            case MODE_LT:
                crop.left = Math.min(x, crop.right - min);
                crop.top = Math.min(y, crop.bottom - min);
                break;
            case MODE_RT:
                crop.right = Math.max(x, crop.left + min);
                crop.top = Math.min(y, crop.bottom - min);
                break;
            case MODE_LB:
                crop.left = Math.min(x, crop.right - min);
                crop.bottom = Math.max(y, crop.top + min);
                break;
            case MODE_RB:
                crop.right = Math.max(x, crop.left + min);
                crop.bottom = Math.max(y, crop.top + min);
                break;
            default:
                break;
        }
    }

    /** Вырезает обрезанный (и при необходимости затемнённый) кадр. */
    public Bitmap result() {
        if (bmp == null || crop.width() < 2 || crop.height() < 2) return null;
        float scale = image.width() / bmp.getWidth();
        if (scale <= 0) return null;
        int x = Math.round((crop.left - image.left) / scale);
        int y = Math.round((crop.top - image.top) / scale);
        int w = Math.round(crop.width() / scale);
        int h = Math.round(crop.height() / scale);
        x = Math.max(0, Math.min(bmp.getWidth() - 1, x));
        y = Math.max(0, Math.min(bmp.getHeight() - 1, y));
        w = Math.max(1, Math.min(bmp.getWidth() - x, w));
        h = Math.max(1, Math.min(bmp.getHeight() - y, h));
        Bitmap out = Bitmap.createBitmap(bmp, x, y, w, h);
        if (darken > 0) {
            Canvas c = new Canvas(out);
            Paint p = new Paint();
            p.setColor((Math.round(darken * 255f / 100f) << 24) | 0x000000);
            c.drawRect(0, 0, out.getWidth(), out.getHeight(), p);
        }
        return out;
    }
}
