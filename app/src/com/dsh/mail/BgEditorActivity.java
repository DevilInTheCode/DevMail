package com.dsh.mail;

import android.app.Activity;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Мини-редактор фона списка: обрезка рамкой, поворот, затемнение. */
public class BgEditorActivity extends Activity {

    /** Куда сохранить готовый фон; по умолчанию — фон списка чатов. */
    public static final String EXTRA_OUT = "out";
    /** Пропорции рамки обрезки (ширина/высота) — размер экрана. */
    public static final String EXTRA_ASPECT = "aspect";
    /** Максимальная длинная сторона готового файла (по умолчанию 2000). */
    public static final String EXTRA_MAX_SIDE = "max_side";
    /** Качество JPEG (по умолчанию 90). */
    public static final String EXTRA_QUALITY = "quality";

    private CropView crop;
    private TextView lblDark;
    private int dark;
    private Bitmap source;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_bg_editor);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);

        crop = (CropView) findViewById(R.id.cropView);
        lblDark = (TextView) findViewById(R.id.lblDark);
        TextView seekLabel = lblDark;

        findViewById(R.id.btnCancel).setOnClickListener(v -> finish());
        findViewById(R.id.btnRotate).setOnClickListener(v -> {
            if (crop.getBitmap() != null) crop.rotate();
        });
        findViewById(R.id.btnApply).setOnClickListener(v -> apply());

        SeekBar seek = (SeekBar) findViewById(R.id.seekDark);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                dark = progress;
                lblDark.setText(L.t("Затемнение") + ": " + progress + "%");
                crop.setDarken(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        lblDark.setText(L.t("Затемнение") + ": 0%");

        if (getIntent() != null) {
            crop.setAspect(getIntent().getFloatExtra(EXTRA_ASPECT, 0f));
        }
        Uri uri = getIntent() == null ? null : getIntent().getData();
        if (uri == null) {
            Toast.makeText(this, L.t("Не удалось прочитать изображение"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        load(uri);
    }

    private void load(final Uri uri) {
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                bmp = decode(uri, 2200);
            } catch (Throwable ignored) {
            }
            final Bitmap ready = bmp;
            runOnUiThread(() -> {
                if (ready == null) {
                    Toast.makeText(this, L.t("Не удалось прочитать изображение"),
                            Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                source = ready;
                crop.setBitmap(ready);
            });
        }).start();
    }

    private Bitmap decode(Uri uri, int maxSide) throws Exception {
        ContentResolver cr = getContentResolver();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream probe = cr.openInputStream(uri);
        if (probe == null) return null;
        BitmapFactory.decodeStream(probe, null, o);
        probe.close();
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        int longSide = Math.max(o.outWidth, o.outHeight);
        while (longSide / (sample * 2) >= maxSide) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        InputStream in = cr.openInputStream(uri);
        if (in == null) return null;
        Bitmap bmp = BitmapFactory.decodeStream(in, null, o);
        in.close();
        return bmp;
    }

    private void apply() {
        if (crop.getBitmap() == null) return;
        final View applyBtn = findViewById(R.id.btnApply);
        applyBtn.setEnabled(false);
        Toast.makeText(this, L.t("Готовим фон…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Bitmap out = crop.result();
                if (out == null) throw new Exception(L.t("не удалось обрезать"));
                int max = getIntent() == null ? 2000
                        : getIntent().getIntExtra(EXTRA_MAX_SIDE, 2000);
                if (max < 64) max = 64;
                int quality = getIntent() == null ? 90
                        : getIntent().getIntExtra(EXTRA_QUALITY, 90);
                if (quality < 55) quality = 55;
                if (quality > 95) quality = 95;
                int longSide = Math.max(out.getWidth(), out.getHeight());
                if (longSide > max) {
                    float k = max / (float) longSide;
                    Bitmap scaled = Bitmap.createScaledBitmap(out,
                            Math.max(1, Math.round(out.getWidth() * k)),
                            Math.max(1, Math.round(out.getHeight() * k)), true);
                    out.recycle();
                    out = scaled;
                }
                String outPath = getIntent() == null ? null
                        : getIntent().getStringExtra(EXTRA_OUT);
                if (outPath == null || outPath.trim().length() == 0) {
                    outPath = new File(getFilesDir(), "list_bg.jpg").getAbsolutePath();
                }
                File f = new File(outPath);
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                FileOutputStream fos = new FileOutputStream(f);
                out.compress(Bitmap.CompressFormat.JPEG, quality, fos);
                fos.close();
                out.recycle();
                runOnUiThread(() -> {
                    setResult(RESULT_OK);
                    finish();
                });
            } catch (final Throwable e) {
                runOnUiThread(() -> {
                    applyBtn.setEnabled(true);
                    Toast.makeText(this, L.t("Не удалось поставить фон: ") + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (source != null) {
            source.recycle();
            source = null;
        }
    }
}
