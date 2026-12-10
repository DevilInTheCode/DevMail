package com.dsh.mail;

import android.app.Activity;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

/** Полноэкранный проигрыватель видео и видеокружков без сторонних библиотек. */
public class VideoActivity extends Activity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_CIRCLE = "circle";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextureView texture;
    private MediaPlayer player;
    private Surface surface;
    private SeekBar seek;
    private TextView playBtn;
    private TextView time;
    private FrameLayout stage;
    private String path;
    private boolean circle;
    private boolean prepared;
    private int videoW;
    private int videoH;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (player != null && player.isPlaying()) ui.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        path = getIntent().getStringExtra(EXTRA_PATH);
        circle = getIntent().getBooleanExtra(EXTRA_CIRCLE, false);
        if (path == null || !new File(path).isFile()) {
            Toast.makeText(this, L.t("Видео не найдено"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Window w = getWindow();
        w.setStatusBarColor(0xFF000000);
        w.setNavigationBarColor(0xFF000000);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);

        stage = new FrameLayout(this);
        FrameLayout.LayoutParams slp;
        if (circle) {
            int side = Math.min(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            side = (int) (side * 0.82f);
            slp = new FrameLayout.LayoutParams(side, side, Gravity.CENTER);
        } else {
            slp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT);
        }
        root.addView(stage, slp);

        texture = new TextureView(this);
        if (circle) {
            texture.setClipToOutline(true);
            texture.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
        }
        stage.addView(texture, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextSize(22);
        close.setTextColor(0xFFFFFFFF);
        close.setGravity(Gravity.CENTER);
        close.setBackgroundColor(0x66000000);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(44), dp(44));
        clp.gravity = Gravity.TOP | Gravity.LEFT;
        clp.leftMargin = dp(10);
        clp.topMargin = dp(10);
        close.setOnClickListener(v -> finish());
        root.addView(close, clp);

        playBtn = new TextView(this);
        playBtn.setText("▶");
        playBtn.setTextSize(30);
        playBtn.setTextColor(0xFFFFFFFF);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setBackgroundColor(0x88000000);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER);
        playBtn.setOnClickListener(v -> toggle());
        root.addView(playBtn, plp);

        time = new TextView(this);
        time.setTextColor(0xFFFFFFFF);
        time.setTextSize(12);
        time.setPadding(dp(8), dp(3), dp(8), dp(3));
        time.setBackgroundColor(0x77000000);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        tlp.leftMargin = dp(14);
        tlp.bottomMargin = dp(22);
        root.addView(time, tlp);

        seek = new SeekBar(this);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(40));
        klp.gravity = Gravity.BOTTOM;
        klp.leftMargin = dp(8);
        klp.rightMargin = dp(8);
        klp.bottomMargin = dp(2);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && player != null && prepared) {
                    player.seekTo(progress);
                    updateProgress();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        root.addView(seek, klp);

        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                surface = new Surface(st);
                open(surface);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                applyTransform();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                release();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });
        texture.setOnClickListener(v -> toggle());
    }

    private void open(Surface s) {
        try {
            player = new MediaPlayer();
            player.setDataSource(this, Uri.fromFile(new File(path)));
            player.setSurface(s);
            player.setOnPreparedListener(mp -> {
                prepared = true;
                int dur = Math.max(1, mp.getDuration());
                seek.setMax(dur);
                mp.start();
                playBtn.setVisibility(View.GONE);
                ui.post(tick);
            });
            player.setOnVideoSizeChangedListener((mp, width, height) -> {
                videoW = width;
                videoH = height;
                applyTransform();
            });
            player.setOnCompletionListener(mp -> {
                prepared = true;
                playBtn.setText("▶");
                playBtn.setVisibility(View.VISIBLE);
                updateProgress();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(VideoActivity.this, L.t("Не удалось воспроизвести видео"),
                        Toast.LENGTH_SHORT).show();
                return true;
            });
            player.prepareAsync();
        } catch (Throwable e) {
            Toast.makeText(this, L.t("Не удалось воспроизвести видео"), Toast.LENGTH_SHORT).show();
        }
    }

    private void applyTransform() {
        if (texture == null || videoW <= 0 || videoH <= 0) return;
        int vw = texture.getWidth();
        int vh = texture.getHeight();
        if (vw <= 0 || vh <= 0) return;
        float scale = Math.max(vw / (float) videoW, vh / (float) videoH);
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((vw - videoW * scale) / 2f, (vh - videoH * scale) / 2f);
        texture.setTransform(m);
    }

    private void toggle() {
        if (player == null || !prepared) return;
        if (player.isPlaying()) {
            player.pause();
            playBtn.setText("▶");
            playBtn.setVisibility(View.VISIBLE);
            ui.removeCallbacks(tick);
        } else {
            int dur = player.getDuration();
            if (dur > 0 && player.getCurrentPosition() >= dur - 100) player.seekTo(0);
            player.start();
            playBtn.setVisibility(View.GONE);
            ui.post(tick);
        }
    }

    private void updateProgress() {
        if (player == null || !prepared) return;
        int pos = player.getCurrentPosition();
        int dur = Math.max(1, player.getDuration());
        seek.setProgress(Math.min(pos, dur));
        time.setText(fmt(pos) + " / " + fmt(dur));
    }

    private String fmt(int ms) {
        return String.format(Locale.US, "%d:%02d", ms / 60000, (ms / 1000) % 60);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && player.isPlaying()) {
            player.pause();
            playBtn.setText("▶");
            playBtn.setVisibility(View.VISIBLE);
        }
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        release();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void release() {
        try {
            if (player != null) {
                player.reset();
                player.release();
            }
        } catch (Throwable ignored) {
        }
        player = null;
        prepared = false;
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
