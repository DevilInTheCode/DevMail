package com.dsh.mail;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * Проигрыватель GIF без сторонних библиотек: android.graphics.Movie умеет
 * декодировать кадры, а мы вручную запускаем и останавливаем анимацию.
 */
public class GifView extends View {

    private Movie movie;
    private boolean playing;
    private long startedAt;
    private int pausedTime;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();

    public GifView(Context c) {
        super(c);
        setBackgroundColor(0xFF11151A);
    }

    /** @return false, если файл не GIF или не декодировался. */
    public boolean setSource(String path) {
        try {
            movie = Movie.decodeFile(path);
        } catch (Throwable ignored) {
            movie = null;
        }
        playing = false;
        pausedTime = 0;
        invalidate();
        return movie != null;
    }

    public boolean ready() {
        return movie != null;
    }

    public boolean isPlaying() {
        return playing;
    }

    public int sourceWidth() {
        return movie == null ? 0 : movie.width();
    }

    public int sourceHeight() {
        return movie == null ? 0 : movie.height();
    }

    public void play() {
        if (movie == null) return;
        int dur = Math.max(1, movie.duration());
        if (pausedTime >= dur - 1) pausedTime = 0;
        startedAt = SystemClock.uptimeMillis() - pausedTime;
        playing = true;
        invalidate();
    }

    public void pause() {
        if (playing && movie != null) {
            int dur = Math.max(1, movie.duration());
            pausedTime = (int) ((SystemClock.uptimeMillis() - startedAt) % dur);
        }
        playing = false;
        invalidate();
    }

    public void stop() {
        playing = false;
        pausedTime = 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (movie == null) return;
        int w = getWidth();
        int h = getHeight();
        int mw = Math.max(1, movie.width());
        int mh = Math.max(1, movie.height());
        int dur = Math.max(1, movie.duration());
        int time = playing
                ? (int) ((SystemClock.uptimeMillis() - startedAt) % dur)
                : pausedTime % dur;
        movie.setTime(time);

        float scale = Math.min(w / (float) mw, h / (float) mh);
        float dw = mw * scale;
        float dh = mh * scale;
        float left = (w - dw) / 2f;
        float top = (h - dh) / 2f;
        int save = canvas.save();
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, w, h), dp(12), dp(12), Path.Direction.CW);
        canvas.clipPath(clip);
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        movie.draw(canvas, 0, 0, paint);
        canvas.restoreToCount(save);
        if (playing) postInvalidateOnAnimation();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDetachedFromWindow() {
        playing = false;
        super.onDetachedFromWindow();
    }
}
