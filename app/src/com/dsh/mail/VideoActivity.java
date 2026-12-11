package com.dsh.mail;

import android.app.Activity;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Полноэкранный видеоплеер в оформлении просмотрщика картинок:
 * крест и «Поделиться» сверху, номер ролика по центру, имя файла снизу,
 * свайп влево/вправо между видео, play/pause и перемотка.
 */
public class VideoActivity extends Activity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_PATHS = "paths";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_PEER = "peer";
    private static final int REQ_STORAGE = 36;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayList<String> paths = new ArrayList<String>();
    private final ArrayList<String> names = new ArrayList<String>();

    private TextureView texture;
    private MediaPlayer player;
    private Surface surface;
    private SeekBar seek;
    private ImageView playPause;
    private ImageView centerPlay;
    private TextView time;
    private TextView name;
    private TextView counter;
    private TextView loading;
    private View saveBtn;
    private String peerEmail = "";
    private Runnable pendingStorageAction;
    private GestureDetector gestures;

    private int position;
    private int videoW;
    private int videoH;
    private boolean prepared;
    private boolean completed;
    private boolean seeking;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player == null || !prepared) return;
            if (!seeking) updateProgress();
            if (player.isPlaying()) ui.postDelayed(this, 300);
        }
    };

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        ArrayList<String> extraPaths = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        ArrayList<String> extraNames = getIntent().getStringArrayListExtra(EXTRA_NAMES);
        if (extraPaths != null && !extraPaths.isEmpty()) {
            paths.addAll(extraPaths);
            if (extraNames != null) names.addAll(extraNames);
        } else {
            String path = getIntent().getStringExtra(EXTRA_PATH);
            if (path != null) paths.add(path);
            String title = getIntent().getStringExtra(EXTRA_NAME);
            if (title != null) names.add(title);
        }
        position = getIntent().getIntExtra(EXTRA_INDEX, 0);
        if (position < 0 || position >= paths.size()) position = 0;
        peerEmail = getIntent().getStringExtra(EXTRA_PEER);
        if (peerEmail == null) peerEmail = "";
        if (paths.isEmpty()) {
            Toast.makeText(this, L.t("Видео не найдено"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setId(View.generateViewId());
        root.setBackgroundColor(Color.BLACK);

        texture = new TextureView(this);
        texture.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                if (surface == null) surface = new Surface(st);
                if (player == null) open();
                applyTransform();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                applyTransform();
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
        root.addView(texture);
        // После поворота/смены размера окна пересчитываем вписывание в экран.
        // Слушатель на root важен: TextureView после подгонки становится
        // меньше экрана и сам по себе уже не меняет размеров при повороте.
        root.addOnLayoutChangeListener((v, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) ->
                applyTransform());
        texture.addOnLayoutChangeListener((v, left, top, right, bottom,
                                           oldLeft, oldTop, oldRight, oldBottom) ->
                applyTransform());

        loading = new TextView(this);
        loading.setText(L.t("Загрузка…"));
        loading.setTextSize(13);
        loading.setTextColor(Color.WHITE);
        loading.setGravity(Gravity.CENTER);
        loading.setBackgroundResource(R.drawable.chip_bg);
        loading.setPadding(dp(14), dp(8), dp(14), dp(8));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        root.addView(loading, llp);

        int top = dp(12);

        TextView close = new TextView(this);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(44), dp(44));
        clp.gravity = Gravity.TOP | Gravity.LEFT;
        clp.leftMargin = dp(12);
        clp.topMargin = top;
        close.setLayoutParams(clp);
        close.setText("✕");
        close.setTextSize(18);
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        close.setBackgroundResource(R.drawable.chip_bg);
        close.setOnClickListener(v -> finish());
        root.addView(close);

        TextView save = new TextView(this);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(44), dp(44));
        dlp.gravity = Gravity.TOP | Gravity.RIGHT;
        dlp.rightMargin = dp(64);
        dlp.topMargin = top;
        save.setLayoutParams(dlp);
        save.setText("⤓");
        save.setTextSize(20);
        save.setTextColor(Color.WHITE);
        save.setGravity(Gravity.CENTER);
        save.setBackgroundResource(R.drawable.chip_bg);
        save.setContentDescription(L.t("Сохранить на диск"));
        save.setOnClickListener(v -> saveCurrent());
        root.addView(save);
        saveBtn = save;

        TextView share = new TextView(this);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(44), dp(44));
        slp.gravity = Gravity.TOP | Gravity.RIGHT;
        slp.rightMargin = dp(12);
        slp.topMargin = top;
        share.setLayoutParams(slp);
        share.setText("⤴");
        share.setTextSize(18);
        share.setTextColor(Color.WHITE);
        share.setGravity(Gravity.CENTER);
        share.setBackgroundResource(R.drawable.chip_bg);
        share.setContentDescription(L.t("Поделиться"));
        share.setOnClickListener(v -> shareCurrent());
        root.addView(share);

        counter = new TextView(this);
        FrameLayout.LayoutParams clp2 = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        clp2.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        clp2.topMargin = top;
        counter.setLayoutParams(clp2);
        counter.setTextSize(13);
        counter.setTextColor(Color.WHITE);
        counter.setGravity(Gravity.CENTER);
        counter.setBackgroundResource(R.drawable.chip_bg);
        counter.setPadding(dp(12), 0, dp(12), 0);
        root.addView(counter);

        centerPlay = Ui.playButton(this, dp(64));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER);
        centerPlay.setOnClickListener(v -> togglePlay());
        root.addView(centerPlay, plp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setCornerRadius(dp(16));
        bottom.setBackground(bg);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        blp.leftMargin = dp(8);
        blp.rightMargin = dp(8);
        blp.bottomMargin = dp(8);
        root.addView(bottom, blp);

        name = new TextView(this);
        name.setTextSize(12);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setPadding(dp(8), dp(4), dp(8), dp(4));
        name.setBackgroundResource(R.drawable.chip_bg);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.bottomMargin = dp(5);
        bottom.addView(name, nlp);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        bottom.addView(controls, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        playPause = new ImageView(this);
        playPause.setImageResource(R.drawable.ic_pause);
        playPause.setColorFilter(Color.WHITE);
        playPause.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        playPause.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable pb = new GradientDrawable();
        pb.setShape(GradientDrawable.OVAL);
        pb.setColor(0x44FFFFFF);
        playPause.setBackground(pb);
        playPause.setContentDescription(L.t("Пауза"));
        playPause.setOnClickListener(v -> togglePlay());
        controls.addView(playPause, new LinearLayout.LayoutParams(dp(40), dp(40)));

        seek = new SeekBar(this);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        klp.leftMargin = dp(8);
        klp.rightMargin = dp(8);
        seek.setLayoutParams(klp);
        seek.setPadding(dp(10), 0, dp(10), 0);
        seek.setProgressTintList(ColorStateList.valueOf(0xFFFFFFFF));
        seek.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x66FFFFFF));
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
                seeking = true;
                ui.removeCallbacks(tick);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                if (player != null && player.isPlaying()) ui.post(tick);
            }
        });
        controls.addView(seek);

        time = new TextView(this);
        time.setTextSize(11);
        time.setTextColor(Color.WHITE);
        time.setSingleLine(true);
        controls.addView(time);

        setContentView(root);
        Ui.edgeToEdge(this, root.getId());

        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                togglePlay();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < dp(58) || Math.abs(dx) < Math.abs(dy) * 1.4f) return false;
                if (Math.abs(vx) < dp(110)) return false;
                if (dx < 0) showAt(position + 1);
                else showAt(position - 1);
                return true;
            }
        });
        texture.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                gestures.onTouchEvent(event);
                return true;
            }
        });

        showAt(position);
    }

    private String pathAt(int index) {
        return index >= 0 && index < paths.size() ? paths.get(index) : null;
    }

    private String nameAt(int index) {
        if (index < 0 || index >= names.size()) return "";
        String n = names.get(index);
        return n == null ? "" : n;
    }

    private void showAt(int index) {
        if (index < 0 || index >= paths.size()) return;
        position = index;
        prepared = false;
        completed = false;
        seeking = false;
        videoW = 0;
        videoH = 0;
        releasePlayer();
        texture.setTransform(new Matrix());
        texture.setAlpha(0f);
        texture.setVisibility(View.VISIBLE);
        playPause.setVisibility(View.GONE);
        centerPlay.setVisibility(View.GONE);
        seek.setProgress(0);
        seek.setEnabled(false);
        time.setText("0:00 / 0:00");
        loading.setVisibility(View.VISIBLE);

        String title = nameAt(position);
        if (title.length() == 0) {
            String p = pathAt(position);
            if (p != null) title = new File(p).getName();
        }
        if (title.length() == 0) title = L.t("Видео");
        name.setText(title);
        name.setVisibility(View.VISIBLE);
        counter.setText((position + 1) + " / " + paths.size());
        counter.setVisibility(View.VISIBLE);

        final String path = pathAt(position);
        if (path == null || !new File(path).isFile()) {
            loading.setText(L.t("Видео не найдено"));
            return;
        }
        loading.setText(L.t("Загрузка…"));
        open();
    }

    private void open() {
        if (player != null) return;
        String path = pathAt(position);
        if (path == null || !new File(path).isFile()) return;
        if (surface == null) {
            SurfaceTexture st = texture.getSurfaceTexture();
            if (st == null) return;
            surface = new Surface(st);
        }
        loading.setVisibility(View.VISIBLE);
        try {
            final MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setDataSource(path);
            mp.setSurface(surface);
            mp.setOnVideoSizeChangedListener((m, w, h) -> {
                if (player != m) return;
                videoW = w;
                videoH = h;
                texture.post(VideoActivity.this::applyTransform);
            });
            mp.setOnPreparedListener(m -> {
                if (player != m) return;
                prepared = true;
                completed = false;
                // На некоторых прошивках onVideoSizeChanged приходит позже
                // onPrepared — берём размеры прямо у плеера и пересчитываем кадр.
                int vw = m.getVideoWidth();
                int vh = m.getVideoHeight();
                if (vw > 0 && vh > 0) {
                    videoW = vw;
                    videoH = vh;
                }
                texture.post(VideoActivity.this::applyTransform);
                int dur = Math.max(1, m.getDuration());
                seek.setMax(dur);
                seek.setEnabled(true);
                seek.setProgress(0);
                loading.setVisibility(View.GONE);
                applyTransform();
                texture.setAlpha(1f);
                m.start();
                playPause.setImageResource(R.drawable.ic_pause);
                playPause.setContentDescription(L.t("Пауза"));
                playPause.setVisibility(View.VISIBLE);
                centerPlay.setVisibility(View.GONE);
                updateProgress();
                ui.removeCallbacks(tick);
                ui.post(tick);
            });
            mp.setOnCompletionListener(m -> {
                if (player != m) return;
                completed = true;
                playPause.setImageResource(R.drawable.ic_play);
                playPause.setContentDescription(L.t("Воспроизвести"));
                centerPlay.setVisibility(View.VISIBLE);
                ui.removeCallbacks(tick);
                seek.setProgress(seek.getMax());
                updateProgress();
            });
            mp.setOnErrorListener((m, what, extra) -> {
                if (player == m) {
                    loading.setText(L.t("Не удалось воспроизвести видео"));
                    loading.setVisibility(View.VISIBLE);
                    playPause.setVisibility(View.GONE);
                    centerPlay.setVisibility(View.GONE);
                }
                return true;
            });
            mp.prepareAsync();
        } catch (Throwable e) {
            releasePlayer();
            loading.setText(L.t("Не удалось воспроизвести видео"));
            loading.setVisibility(View.VISIBLE);
        }
    }

    private void togglePlay() {
        if (player == null || !prepared) {
            if (player == null) open();
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                playPause.setImageResource(R.drawable.ic_play);
                playPause.setContentDescription(L.t("Воспроизвести"));
                centerPlay.setVisibility(View.VISIBLE);
                ui.removeCallbacks(tick);
            } else {
                if (completed) {
                    player.seekTo(0);
                    completed = false;
                }
                player.start();
                playPause.setImageResource(R.drawable.ic_pause);
                playPause.setContentDescription(L.t("Пауза"));
                centerPlay.setVisibility(View.GONE);
                ui.removeCallbacks(tick);
                ui.post(tick);
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateProgress() {
        if (player == null || !prepared) return;
        int dur = Math.max(1, player.getDuration());
        int pos = Math.max(0, Math.min(player.getCurrentPosition(), dur));
        seek.setMax(dur);
        seek.setProgress(pos);
        time.setText(fmt(pos) + " / " + fmt(dur));
        if (pos >= dur - 100 && !player.isPlaying()) {
            playPause.setImageResource(R.drawable.ic_play);
            centerPlay.setVisibility(View.VISIBLE);
        }
    }

    private String fmt(int ms) {
        int total = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60);
    }

    private void applyTransform() {
        if (texture == null || videoW <= 0 || videoH <= 0) return;
        View parent = (View) texture.getParent();
        if (parent == null) return;
        // Считаем именно свободную площадь контейнера без системных отступов.
        int vw = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        int vh = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom();
        if (vw <= 0 || vh <= 0) return;
        // Вписываем ролик целиком с сохранением пропорций: меньший из
        // масштабов по ширине и высоте. Никакого исходного разрешения 1:1 —
        // TextureView получает точный прямоугольник и центрируется в нём.
        float scale = Math.min(vw / (float) videoW, vh / (float) videoH);
        if (!(scale > 0f) || Float.isInfinite(scale) || Float.isNaN(scale)) return;
        int tw = Math.max(1, Math.round(videoW * scale));
        int th = Math.max(1, Math.round(videoH * scale));
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) texture.getLayoutParams();
        if (lp != null && lp.width == tw && lp.height == th
                && lp.gravity == Gravity.CENTER) return;
        texture.setLayoutParams(new FrameLayout.LayoutParams(tw, th, Gravity.CENTER));
        // Сбрасываем старую матрицу: размер уже точный, растягивать нечего.
        texture.setTransform(new Matrix());
    }

    private void saveCurrent() {
        String path = pathAt(position);
        if (path == null) return;
        final File f = new File(path);
        if (!f.isFile()) {
            Toast.makeText(this, L.t("Файл не найден"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String display = names.size() > position ? names.get(position) : f.getName();
        ensureStorage(() -> new Thread(() -> {
            String saved = null;
            String err = null;
            try {
                saved = DownloadSaver.save(VideoActivity.this, peerEmail, f, display);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String ok = saved;
            final String bad = err;
            runOnUiThread(() -> {
                if (ok != null) {
                    Toast.makeText(this, L.t("Сохранено в ") + ok, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, L.t("Не удалось сохранить: ")
                            + (bad == null ? "" : bad), Toast.LENGTH_LONG).show();
                }
            });
        }).start());
    }

    /** Разрешение на запись в общую память нужно только на Android 8–9. */
    private void ensureStorage(final Runnable action) {
        if (!DownloadSaver.needsStoragePermission()
                || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED) {
            action.run();
            return;
        }
        pendingStorageAction = action;
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_STORAGE) return;
        Runnable action = pendingStorageAction;
        pendingStorageAction = null;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
            if (action != null) action.run();
        } else {
            Toast.makeText(this, L.t("Нет разрешения на запись в память"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void shareCurrent() {
        String path = pathAt(position);
        if (path == null) return;
        File f = new File(path);
        if (!f.exists()) {
            Toast.makeText(this, L.t("Файл не найден"), Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = shareUri(f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("video/*");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, L.t("Поделиться видео")));
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось поделиться: ") + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private Uri shareUri(File f) throws Exception {
        File attDir = new File(getFilesDir(), "att");
        File parent = f.getParentFile();
        if (parent != null && parent.getAbsolutePath().equals(attDir.getAbsolutePath())) {
            return Uri.parse("content://" + AttachProvider.AUTHORITY + "/att/"
                    + Uri.encode(f.getName()));
        }
        File shareDir = new File(getCacheDir(), "share");
        if (!shareDir.exists()) shareDir.mkdirs();
        File copy = new File(shareDir, f.getName());
        if (!copy.exists() || copy.length() != f.length()) {
            try (InputStream in = new FileInputStream(f);
                 OutputStream out = new FileOutputStream(copy)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
        return Uri.parse("content://" + AttachProvider.AUTHORITY + "/share/"
                + Uri.encode(copy.getName()));
    }

    private void releasePlayer() {
        ui.removeCallbacks(tick);
        MediaPlayer p = player;
        player = null;
        prepared = false;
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
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && prepared && player.isPlaying()) {
            player.pause();
            playPause.setImageResource(R.drawable.ic_play);
            playPause.setContentDescription(L.t("Воспроизвести"));
            centerPlay.setVisibility(View.VISIBLE);
        }
        ui.removeCallbacks(tick);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Экран повернули: размер TextureView ещё может быть старым,
        // поэтому пересчитываем после раскладки.
        if (texture != null) texture.post(this::applyTransform);
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
