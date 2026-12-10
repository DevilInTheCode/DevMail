package com.dsh.mail;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Фон пузыря с узкой цветной полосой у левого края: сразу видно, кто написал.
 * Полоса обрезается по форме пузыря, поэтому не вылезает за скругления.
 */
public class BubbleBarDrawable extends Drawable {

    private final Drawable base;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float[] radii;
    private final float barWidth;

    public BubbleBarDrawable(Drawable base, int color, float barWidth, float[] radii) {
        this.base = base;
        this.barWidth = barWidth;
        this.radii = radii;
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        base.setBounds(b);
        base.draw(canvas);
        if (barWidth <= 0f) return;
        int save = canvas.save();
        rect.set(b);
        path.reset();
        path.addRoundRect(rect, radii, Path.Direction.CW);
        canvas.clipPath(path);
        canvas.drawRect(b.left, b.top, b.left + barWidth, b.bottom, paint);
        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        base.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        paint.setColorFilter(cf);
        base.setColorFilter(cf);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void getOutline(Outline outline) {
        base.getOutline(outline);
    }

    @Override
    public boolean isStateful() {
        return base.isStateful();
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean changed = base.setState(state);
        if (changed) invalidateSelf();
        return changed;
    }
}
