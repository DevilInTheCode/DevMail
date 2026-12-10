package com.dsh.mail;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Полоса вдоль края экрана для группы пузырей одного автора.
 * Рисуется фоном строки: у соседних пузырей полосы стыкуются в одну,
 * а закругления появляются только в начале и в конце группы.
 */
public class GroupRailDrawable extends Drawable {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final boolean right;
    private final float width;
    private final boolean topCap;
    private final boolean bottomCap;

    public GroupRailDrawable(int color, boolean right, float width,
                             boolean topCap, boolean bottomCap) {
        this.right = right;
        this.width = width;
        this.topCap = topCap;
        this.bottomCap = bottomCap;
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty() || width <= 0f) return;
        float left = right ? b.right - width : b.left;
        float r = Math.min(width / 2f, b.height() / 2f);
        rect.set(left, b.top, left + width, b.bottom);
        path.reset();
        // addRoundRect(RectF, float[], ...) требует ровно 8 значений:
        // по два радиуса (x/y) на каждый из четырёх углов.
        float[] radii = {
                topCap ? r : 0f, topCap ? r : 0f,
                topCap ? r : 0f, topCap ? r : 0f,
                bottomCap ? r : 0f, bottomCap ? r : 0f,
                bottomCap ? r : 0f, bottomCap ? r : 0f
        };
        path.addRoundRect(rect, radii, Path.Direction.CW);
        canvas.drawPath(path, paint);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        paint.setColorFilter(cf);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
