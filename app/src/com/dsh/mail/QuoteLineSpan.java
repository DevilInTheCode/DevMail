package com.dsh.mail;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.style.LeadingMarginSpan;

/** Цветная полоска слева у процитированного куска письма (как в почтовых клиентах). */
public class QuoteLineSpan implements LeadingMarginSpan {

    private final int color;
    private final int width;
    private final int gap;

    public QuoteLineSpan(int color, int width, int gap) {
        this.color = color;
        this.width = width;
        this.gap = gap;
    }

    @Override
    public int getLeadingMargin(boolean first) {
        return width + gap;
    }

    @Override
    public void drawLeadingMargin(Canvas c, Paint p, int x, int dir, int top, int baseline,
                                  int bottom, CharSequence text, int start, int end,
                                  boolean first, Layout l) {
        int savedColor = p.getColor();
        Paint.Style savedStyle = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRect(x, top, x + width, bottom, p);
        p.setStyle(savedStyle);
        p.setColor(savedColor);
    }
}
