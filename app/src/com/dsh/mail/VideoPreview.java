package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Видео в пузыре: кадр, кнопка Play и длительность. И видео, и кружок
 * проигрываются прямо здесь — как GIF, без перехода на полноэкранный плеер.
 */
public class VideoPreview extends FrameLayout {

    private static final ExecutorService worker = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> cache =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private final ImageView image;
    private final ImageView play;
    private final TextView dur;
    private final String path;
    private final String key;
    private final boolean circle;

    private TextureView texture;
    private MediaPlayer player;
    private Surface surface;
    private boolean prepared;
    private boolean requested;
    private boolean finished;
    private int videoW;
    private int videoH;
    private Runnable openAction;

    public VideoPreview(Context c, final AttachmentInfo a, boolean circle,
                        int width, int height) {
        super(c);
        this.circle = circle;
        path = a.path;
        key = (a.path == null ? a.name : a.path) + "@" + width;
        setClipToOutline(true);
        final boolean oval = circle;
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                if (oval) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                } else {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(c, 12));
                }
            }
        });

        GradientDrawable frame = new GradientDrawable();
        frame.setColor(0xFF11151A);
        if (oval) {
            frame.setShape(GradientDrawable.OVAL);
            frame.setStroke(dp(c, 2), 0x66FFFFFF);
        } else {
            frame.setCornerRadius(dp(c, 12));
            frame.setStroke(dp(c, 1), 0x33FFFFFF);
        }
        setBackground(frame);

        image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(0xFF11151A);
        addView(image, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        texture = new TextureView(c);
        texture.setVisibility(View.GONE);
        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                if (requested) startPlayer();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
                sizeTexture();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                releasePlayer();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });
        addView(texture, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        Bitmap cached = cache.get(key);
        if (cached != null) image.setImageBitmap(cached);
        else loadThumb(a.path);

        play = Ui.playButton(c, dp(c, 54));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(c, 54), dp(c, 54));
        plp.gravity = Gravity.CENTER;
        addView(play, plp);

        dur = new TextView(c);
        dur.setTextSize(10);
        dur.setTextColor(0xFFFFFFFF);
        dur.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
        GradientDrawable db = new GradientDrawable();
        db.setColor(0x99000000);
        db.setCornerRadius(dp(c, 8));
        dur.setBackground(db);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        dlp.rightMargin = dp(c, 7);
        dlp.bottomMargin = dp(c, 7);
        addView(dur, dlp);
        loadDuration(a.path, dur);

        setOnClickListener(v -> {
            if (openAction != null) openAction.run();
            else toggleInline();
        });
    }

    /** Обычное видео открывается отдельным полноэкранным плеером. */
    public void setOpenAction(Runnable action) {
        openAction = action;
    }

    private void toggleInline() {
        if (player != null) {
            if (!prepared) return;
            if (player.isPlaying()) {
                player.pause();
                play.setVisibility(View.VISIBLE);
                return;
            }
            try {
                int durMs = player.getDuration();
                if (finished || (durMs > 0 && player.getCurrentPosition() >= durMs - 250)) {
                    player.seekTo(0);
                }
                finished = false;
                player.start();
                play.setVisibility(View.GONE);
                dur.setVisibility(View.GONE);
            } catch (Throwable ignored) {
            }
            return;
        }
        requested = true;
        texture.setAlpha(0f);
        texture.setVisibility(View.VISIBLE);
        startPlayer();
    }

    private void startPlayer() {
        if (player != null || path == null) return;
        if (texture.getSurfaceTexture() == null) return;
        if (!new File(path).isFile()) {
            Toast.makeText(getContext(), L.t("Видео не найдено"), Toast.LENGTH_SHORT).show();
            requested = false;
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(path);
            surface = new Surface(texture.getSurfaceTexture());
            player.setSurface(surface);
            player.setOnVideoSizeChangedListener((mp, w, h) -> {
                videoW = w;
                videoH = h;
                sizeTexture();
            });
            player.setOnPreparedListener(mp -> {
                prepared = true;
                finished = false;
                // Страховка для прошивок, где onVideoSizeChanged приходит
                // позже onPrepared: иначе превью остаётся растянутым.
                if (videoW <= 0 || videoH <= 0) {
                    int vw = mp.getVideoWidth();
                    int vh = mp.getVideoHeight();
                    if (vw > 0 && vh > 0) {
                        videoW = vw;
                        videoH = vh;
                    }
                }
                sizeTexture();
                texture.setAlpha(1f);
                texture.setVisibility(View.VISIBLE);
                image.setVisibility(View.GONE);
                play.setVisibility(View.GONE);
                dur.setVisibility(View.GONE);
                mp.start();
            });
            player.setOnCompletionListener(mp -> {
                finished = true;
                play.setVisibility(View.VISIBLE);
                dur.setVisibility(View.VISIBLE);
            });
            player.setOnErrorListener((mp, what, extra) -> {
                releasePlayer();
                Toast.makeText(getContext(), L.t("Не удалось воспроизвести видео"),
                        Toast.LENGTH_SHORT).show();
                return true;
            });
            player.prepareAsync();
        } catch (Throwable e) {
            releasePlayer();
            Toast.makeText(getContext(), L.t("Не удалось воспроизвести видео"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** Кружок заполняет овал, обычное видео вписывается без обрезки. */
    private void sizeTexture() {
        if (texture == null || videoW <= 0 || videoH <= 0) return;
        int cw = getWidth();
        int ch = getHeight();
        if (cw <= 0 || ch <= 0) return;
        float scale = circle
                ? Math.max(cw / (float) videoW, ch / (float) videoH)
                : Math.min(cw / (float) videoW, ch / (float) videoH);
        int tw = Math.max(1, Math.round(videoW * scale));
        int th = Math.max(1, Math.round(videoH * scale));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) texture.getLayoutParams();
        if (lp != null && lp.width == tw && lp.height == th) return;
        texture.setLayoutParams(new FrameLayout.LayoutParams(tw, th, Gravity.CENTER));
    }

    private void releasePlayer() {
        MediaPlayer p = player;
        player = null;
        prepared = false;
        finished = false;
        if (p != null) {
            try {
                p.reset();
            } catch (Throwable ignored) {
            }
            try {
                p.release();
            } catch (Throwable ignored) {
            }
        }
        if (surface != null) {
            try {
                surface.release();
            } catch (Throwable ignored) {
            }
            surface = null;
        }
        if (texture != null) {
            texture.setAlpha(0f);
            texture.setVisibility(View.GONE);
        }
        image.setVisibility(View.VISIBLE);
        play.setVisibility(View.VISIBLE);
        dur.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sizeTexture();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE && player != null && prepared && player.isPlaying()) {
            player.pause();
            play.setVisibility(View.VISIBLE);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        requested = false;
        releasePlayer();
        super.onDetachedFromWindow();
    }

    private void loadThumb(final String path) {
        if (path == null) return;
        worker.execute(() -> {
            Bitmap bm = null;
            MediaMetadataRetriever r = null;
            try {
                r = new MediaMetadataRetriever();
                r.setDataSource(path);
                bm = r.getFrameAtTime(700000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (bm != null && Math.max(bm.getWidth(), bm.getHeight()) > 720) {
                    float k = 720f / Math.max(bm.getWidth(), bm.getHeight());
                    Bitmap small = Bitmap.createScaledBitmap(bm,
                            Math.max(1, (int) (bm.getWidth() * k)),
                            Math.max(1, (int) (bm.getHeight() * k)), true);
                    if (small != bm) bm.recycle();
                    bm = small;
                }
            } catch (Throwable ignored) {
            } finally {
                if (r != null) try {
                    r.release();
                } catch (Throwable ignored) {
                }
            }
            final Bitmap out = bm;
            if (out == null) return;
            cache.put(key, out);
            ui.post(() -> {
                if (key.equals((String) image.getTag())) return;
                image.setTag(key);
                image.setImageBitmap(out);
            });
        });
    }

    private void loadDuration(final String path, final TextView view) {
        if (path == null) return;
        worker.execute(() -> {
            long ms = 0;
            MediaMetadataRetriever r = null;
            try {
                r = new MediaMetadataRetriever();
                r.setDataSource(path);
                String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                ms = d == null ? 0 : Long.parseLong(d);
            } catch (Throwable ignored) {
            } finally {
                if (r != null) try {
                    r.release();
                } catch (Throwable ignored) {
                }
            }
            if (ms <= 0) return;
            final String text = String.format(Locale.US, "%d:%02d", ms / 60000, (ms / 1000) % 60);
            ui.post(() -> view.setText(text));
        });
    }

    private static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }
}
