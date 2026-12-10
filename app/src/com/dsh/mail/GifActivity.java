package com.dsh.mail;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/** Полноэкранный GIF с кнопкой Play: анимация не стартует сама. */
public class GifActivity extends Activity {

    public static final String EXTRA_PATH = "path";

    private GifView gif;
    private TextView play;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || !new File(path).isFile()) {
            Toast.makeText(this, L.t("Файл не найден"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Window w = getWindow();
        w.setStatusBarColor(0xFF000000);
        w.setNavigationBarColor(0xFF000000);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);

        gif = new GifView(this);
        if (!gif.setSource(path)) {
            Toast.makeText(this, L.t("Не удалось открыть GIF"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        int sw = Math.max(1, gif.sourceWidth());
        int sh = Math.max(1, gif.sourceHeight());
        int maxW = getResources().getDisplayMetrics().widthPixels - dp(20);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.82f);
        float scale = Math.min(maxW / (float) sw, maxH / (float) sh);
        int width = Math.max(dp(120), (int) (sw * scale));
        int height = Math.max(dp(120), (int) (sh * scale));
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
        root.addView(gif, glp);

        play = new TextView(this);
        play.setText("▶");
        play.setTextSize(28);
        play.setTextColor(Color.WHITE);
        play.setGravity(Gravity.CENTER);
        GradientDrawable pb = new GradientDrawable();
        pb.setShape(GradientDrawable.OVAL);
        pb.setColor(0xAA000000);
        pb.setStroke(dp(1), 0x99FFFFFF);
        play.setBackground(pb);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER);
        play.setOnClickListener(v -> {
            if (gif.isPlaying()) {
                gif.pause();
                play.setVisibility(View.VISIBLE);
            } else {
                gif.play();
                play.setVisibility(View.GONE);
            }
        });
        root.addView(play, plp);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextSize(22);
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        close.setBackgroundColor(0x66000000);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(44), dp(44));
        clp.gravity = Gravity.TOP | Gravity.LEFT;
        clp.leftMargin = dp(10);
        clp.topMargin = dp(10);
        close.setOnClickListener(v -> finish());
        root.addView(close, clp);
    }

    @Override
    protected void onDestroy() {
        if (gif != null) gif.stop();
        super.onDestroy();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
