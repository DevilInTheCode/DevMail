package com.dsh.mail;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Голосовое сообщение в пузыре чата: кнопка play/pause, полоса прогресса и время —
 * как в мессенджерах. Играет один файл за раз; при уходе из чата звук глушится.
 */
public class VoiceView extends LinearLayout {

    private static MediaPlayer player;
    private static VoiceView playing;
    private static final Handler H = new Handler(Looper.getMainLooper());

    private final String path;
    private final ImageView icon;
    private final SeekBar bar;
    private final TextView label;
    private int durationMs;
    private int pendingSeek;
    private boolean seeking;
    private boolean prepared;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (playing != VoiceView.this || player == null || seeking) return;
            try {
                int pos = player.getCurrentPosition();
                int dur = player.getDuration();
                if (dur > 0) {
                    if (durationMs <= 0) durationMs = dur;
                    bar.setMax(dur);
                    bar.setProgress(pos);
                    label.setText(fmt(pos) + " / " + fmt(dur));
                }
            } catch (Throwable ignored) {
            }
            H.postDelayed(this, 200);
        }
    };

    public VoiceView(Context c, String audioPath) {
        this(c, audioPath, null, null);
    }

    public VoiceView(Context c, String audioPath, String kindEmoji) {
        this(c, audioPath, kindEmoji, null);
    }

    public VoiceView(Context c, String audioPath, String kindEmoji, String title) {
        super(c);
        path = audioPath;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundResource(R.drawable.chip_bg);
        int p = Ui.dp(c, 8);
        setPadding(p, Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 6));

        icon = new ImageView(c);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, 34), Ui.dp(c, 34));
        icon.setLayoutParams(ilp);
        icon.setPadding(Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8), Ui.dp(c, 8));
        icon.setBackgroundResource(R.drawable.send_bg);
        icon.setImageResource(R.drawable.ic_play);
        icon.setImageTintList(ColorStateList.valueOf(Ui.attr(c, R.attr.c_on_accent)));
        addView(icon);

        if (kindEmoji != null && kindEmoji.length() > 0) {
            TextView kind = new TextView(c);
            kind.setText(kindEmoji);
            kind.setTextSize(17);
            kind.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                    Ui.dp(c, 24), LayoutParams.WRAP_CONTENT);
            klp.leftMargin = Ui.dp(c, 7);
            kind.setLayoutParams(klp);
            addView(kind);
        }

        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                LayoutParams.WRAP_CONTENT, 1f);
        mlp.leftMargin = Ui.dp(c, 8);
        mid.setLayoutParams(mlp);

        if (title != null && title.length() > 0) {
            TextView name = new TextView(c);
            name.setText(title);
            name.setTextSize(12);
            name.setTextColor(Ui.attr(c, R.attr.c_text));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(name);
        }

        label = new TextView(c);
        label.setTextSize(title != null && title.length() > 0 ? 10 : 12);
        label.setTextColor(Ui.attr(c, R.attr.c_text2));
        label.setText("0:00");
        mid.addView(label);

        bar = new SeekBar(c);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(c, 28));
        blp.topMargin = Ui.dp(c, 2);
        bar.setLayoutParams(blp);
        bar.setMax(100);
        bar.setProgress(0);
        // Ползунок в начале не должен обрезаться о край: оставляем ему место
        // слева и справа и поднимаем выше соседних элементов.
        bar.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        bar.setMinimumHeight(Ui.dp(c, 28));
        bar.setElevation(Ui.dp(c, 1));
        bar.setSplitTrack(false);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.attr(c, R.attr.c_accent)));
        bar.setThumbTintList(ColorStateList.valueOf(Ui.attr(c, R.attr.c_accent)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.attr(c, R.attr.c_divider)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                pendingSeek = progress;
                if (durationMs > 0) {
                    label.setText(fmt(progress) + " / " + fmt(durationMs));
                }
                if (player != null && playing == VoiceView.this) {
                    try {
                        player.seekTo(progress);
                    } catch (Throwable ignored) {
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                seeking = true;
                H.removeCallbacks(tick);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (playing == VoiceView.this) H.post(tick);
            }
        });
        mid.addView(bar);
        bar.bringToFront();
        addView(mid);

        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = Ui.dp(c, 8);
        icon.setOnClickListener(v -> toggle());
        setOnClickListener(v -> toggle());
        label.setLayoutParams(vlp);

        durationMs = readDuration(path);
        label.setText(fmt(durationMs));
    }

    private static int readDuration(String path) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) return Integer.parseInt(d);
        } catch (Throwable ignored) {
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    private static String fmt(int ms) {
        if (ms <= 0) return "0:00";
        int total = (ms + 500) / 1000;
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60);
    }

    private void toggle() {
        if (path == null || path.length() == 0) return;
        if (playing == this && player != null) {
            try {
                if (player.isPlaying()) {
                    player.pause();
                    icon.setImageResource(R.drawable.ic_play);
                    H.removeCallbacks(tick);
                } else {
                    player.start();
                    icon.setImageResource(R.drawable.ic_pause);
                    H.post(tick);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        stopAll();
        try {
            player = new MediaPlayer();
            player.setDataSource(path);
            player.setOnPreparedListener(mp -> {
                durationMs = mp.getDuration();
                bar.setMax(Math.max(1, durationMs));
                if (pendingSeek > 0) {
                    try {
                        mp.seekTo(pendingSeek);
                    } catch (Throwable ignored) {
                    }
                }
                mp.start();
                icon.setImageResource(R.drawable.ic_pause);
                playing = VoiceView.this;
                H.post(tick);
            });
            player.setOnCompletionListener(mp -> reset());
            player.setOnErrorListener((mp, what, extra) -> {
                reset();
                return true;
            });
            player.prepareAsync();
            // Пока готовится — показываем паузу, чтобы повторный тап не запускал второй файл.
            icon.setImageResource(R.drawable.ic_pause);
            playing = this;
        } catch (Throwable e) {
            reset();
        }
    }

    private void reset() {
        H.removeCallbacks(tick);
        try {
            if (player != null) {
                player.reset();
                player.release();
            }
        } catch (Throwable ignored) {
        }
        player = null;
        if (playing == this) playing = null;
        icon.setImageResource(R.drawable.ic_play);
        pendingSeek = 0;
        bar.setProgress(0);
        label.setText(fmt(durationMs));
    }

    private static void stopAll() {
        if (playing != null) playing.reset();
        playing = null;
        H.removeCallbacksAndMessages(null);
    }

    /** Останавливает воспроизведение (вызывается из ChatActivity.onDestroy). */
    public static void stop() {
        stopAll();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (playing == this) stopAll();
    }
}
