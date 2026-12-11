package com.dsh.mail;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.MimeTypeMap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/** Полноэкранный просмотр картинок: свайп между фото, щипок и двойной тап. */
public class PhotoActivity extends Activity {

    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_PATHS = "paths";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_PEER = "peer";
    private static final int REQ_STORAGE = 35;

    private ImageView image;
    private TextView name;
    private TextView counter;
    private View closeBtn;
    private View shareBtn;
    private View saveBtn;
    private String peerEmail = "";
    private Runnable pendingStorageAction;

    private ArrayList<String> paths = new ArrayList<String>();
    private ArrayList<String> names = new ArrayList<String>();
    private int position;
    private int loadToken;
    private int enterDirection;
    private boolean chromeVisible = true;
    private boolean closing;
    private boolean hasName;

    private final Matrix matrix = new Matrix();
    private float fitScale = 1f;
    private float scale = 1f;
    private float tx;
    private float ty;
    private int drawableW;
    private int drawableH;
    private GestureDetector gestures;
    private ScaleGestureDetector pinch;
    private ValueAnimator animator;

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        ArrayList<String> extraPaths = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        ArrayList<String> extraNames = getIntent().getStringArrayListExtra(EXTRA_NAMES);
        if (extraPaths != null && !extraPaths.isEmpty()) {
            paths = extraPaths;
            if (extraNames != null) names = extraNames;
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

        FrameLayout root = new FrameLayout(this);
        root.setId(View.generateViewId());
        root.setBackgroundColor(Color.BLACK);

        image = new ImageView(this);
        image.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        image.setScaleType(ImageView.ScaleType.MATRIX);
        image.addOnLayoutChangeListener((v, left, top, right, bottom, oleft, otop, oright, obottom) -> {
            if (drawableW > 0 && drawableH > 0) fit();
        });
        root.addView(image);

        // Верхняя панель: закрыть слева, счётчик по центру, поделиться справа.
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
        closeBtn = close;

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
        shareBtn = share;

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

        name = new TextView(this);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        nlp.leftMargin = dp(14);
        nlp.bottomMargin = dp(20);
        nlp.rightMargin = dp(14);
        name.setLayoutParams(nlp);
        name.setTextSize(12);
        name.setTextColor(Color.WHITE);
        name.setBackgroundResource(R.drawable.chip_bg);
        name.setPadding(dp(10), dp(6), dp(10), dp(6));
        root.addView(name);

        setContentView(root);
        // Кнопки не должны залезать под прозрачный статус-бар Android 15.
        Ui.edgeToEdge(this, root.getId());
        setupGestures();
        showAt(position);
    }

    private void setupGestures() {
        gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (scale > fitScale * 1.001f) {
                    tx -= dx;
                    ty -= dy;
                    clampPan();
                    applyMatrix();
                    return true;
                }
                // Свайп вниз при обычном масштабе закрывает просмотр.
                if (e1 != null && e2 != null && !closing
                        && e2.getY() - e1.getY() > dp(80)
                        && Math.abs(e2.getY() - e1.getY()) > Math.abs(e2.getX() - e1.getX())) {
                    closing = true;
                    finish();
                    return true;
                }
                return false;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                toggleChrome();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (scale > fitScale * 1.05f) {
                    animateTo(fitScale, image.getWidth() / 2f, image.getHeight() / 2f);
                } else {
                    animateTo(fitScale * 2.6f, e.getX(), e.getY());
                }
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                if (scale > fitScale * 1.01f) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (!closing && dy > dp(70)
                        && Math.abs(dy) > Math.abs(dx) * 1.2f) {
                    closing = true;
                    finish();
                    return true;
                }
                if (Math.abs(dx) < dp(55) || Math.abs(dx) < Math.abs(dy) * 1.4f) return false;
                if (Math.abs(vx) < dp(120)) return false;
                if (dx < 0) showAt(position + 1, 1);
                else showAt(position - 1, -1);
                return true;
            }
        });
        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if (animator != null) animator.cancel();
                float next = scale * d.getScaleFactor();
                float min = fitScale;
                float max = fitScale * 8f;
                if (next < min) next = min;
                if (next > max) next = max;
                float k = next / scale;
                tx = d.getFocusX() - (d.getFocusX() - tx) * k;
                ty = d.getFocusY() - (d.getFocusY() - ty) * k;
                scale = next;
                clampPan();
                applyMatrix();
                return true;
            }
        });
        image.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                pinch.onTouchEvent(e);
                gestures.onTouchEvent(e);
                return true;
            }
        });
    }

    private void toggleChrome() {
        chromeVisible = !chromeVisible;
        fadeChrome(closeBtn, chromeVisible);
        fadeChrome(saveBtn, chromeVisible);
        fadeChrome(shareBtn, chromeVisible);
        if (hasName) fadeChrome(name, chromeVisible);
        if (paths.size() > 1) fadeChrome(counter, chromeVisible);
    }

    private void fadeChrome(View v, boolean show) {
        if (v == null) return;
        v.animate().cancel();
        if (show) {
            v.setVisibility(View.VISIBLE);
            v.setAlpha(0f);
            v.animate().alpha(1f).setDuration(150).start();
        } else {
            v.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
                @Override
                public void run() {
                    v.setVisibility(View.GONE);
                }
            }).start();
        }
    }

    private void showAt(int index) {
        showAt(index, 0);
    }

    private void showAt(final int index, final int direction) {
        if (paths.isEmpty() || index < 0 || index >= paths.size()) return;
        if (index == position && drawableW > 0) return;
        if (direction != 0 && image.getWidth() > 0) {
            // Сначала легко уводим старое фото, затем новое въезжает с другой стороны.
            image.animate().cancel();
            image.animate().translationX(-direction * image.getWidth() * 0.14f)
                    .alpha(0.25f).setDuration(100)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            prepareAt(index, direction);
                        }
                    }).start();
        } else {
            prepareAt(index, direction);
        }
    }

    private void prepareAt(final int index, final int direction) {
        if (index < 0 || index >= paths.size()) return;
        position = index;
        enterDirection = direction;
        loadToken++;
        drawableW = 0;
        drawableH = 0;
        scale = 1f;
        fitScale = 1f;
        tx = 0;
        ty = 0;
        matrix.reset();
        image.animate().cancel();
        image.setImageDrawable(null);
        image.setImageMatrix(matrix);
        image.setTranslationX(direction * image.getWidth() * 0.12f);
        image.setAlpha(direction == 0 ? 1f : 0.35f);
        String title = names.size() > position ? names.get(position) : "";
        hasName = title != null && title.length() > 0;
        name.setText(hasName ? title : "");
        name.setVisibility(hasName && chromeVisible ? View.VISIBLE : View.GONE);
        name.setAlpha(chromeVisible ? 1f : 0f);
        counter.setText((position + 1) + " / " + paths.size());
        counter.setVisibility(paths.size() > 1 && chromeVisible ? View.VISIBLE : View.GONE);
        counter.setAlpha(chromeVisible ? 1f : 0f);
        load(paths.get(position), loadToken);
    }

    private void saveCurrent() {
        if (position < 0 || position >= paths.size()) return;
        final String path = paths.get(position);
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
                saved = DownloadSaver.save(PhotoActivity.this, peerEmail, f, display);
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
        if (position < 0 || position >= paths.size()) return;
        File f = new File(paths.get(position));
        if (!f.exists()) {
            Toast.makeText(this, L.t("Файл не найден"), Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = shareUri(f);
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f.getName()));
            if (mime == null || !mime.startsWith("image/")) mime = "image/*";
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, L.t("Поделиться изображением")));
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось поделиться: ") + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private String ext(String s) {
        int dot = s.lastIndexOf('.');
        return dot < 0 ? "" : s.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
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

    private void applyMatrix() {
        matrix.setScale(scale, scale);
        matrix.postTranslate(tx, ty);
        image.setImageMatrix(matrix);
    }

    private void clampPan() {
        int vw = image.getWidth();
        int vh = image.getHeight();
        float cw = drawableW * scale;
        float ch = drawableH * scale;
        if (cw <= vw) tx = (vw - cw) / 2f;
        else tx = Math.max(vw - cw, Math.min(0f, tx));
        if (ch <= vh) ty = (vh - ch) / 2f;
        else ty = Math.max(vh - ch, Math.min(0f, ty));
    }

    private void fit() {
        int vw = image.getWidth();
        int vh = image.getHeight();
        if (vw <= 0 || vh <= 0 || drawableW <= 0 || drawableH <= 0) return;
        fitScale = Math.min(vw / (float) drawableW, vh / (float) drawableH);
        scale = fitScale;
        tx = (vw - drawableW * scale) / 2f;
        ty = (vh - drawableH * scale) / 2f;
        applyMatrix();
    }

    private void animateTo(final float targetScale, final float fx, final float fy) {
        final float startScale = scale;
        if (startScale <= 0) return;
        final float startTx = tx;
        final float startTy = ty;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                float s = startScale + (targetScale - startScale) * f;
                float k = s / startScale;
                scale = s;
                tx = fx - (fx - startTx) * k;
                ty = fy - (fy - startTy) * k;
                clampPan();
                applyMatrix();
            }
        });
        animator.start();
    }

    private void load(final String path, final int token) {
        if (path == null) return;
        final int w = getResources().getDisplayMetrics().widthPixels;
        final int h = getResources().getDisplayMetrics().heightPixels;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, bounds);
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= w * 2
                            && bounds.outHeight / (sample * 2) >= h * 2) {
                        sample *= 2;
                    }
                    BitmapFactory.Options opt = new BitmapFactory.Options();
                    opt.inSampleSize = sample;
                    bm = BitmapFactory.decodeFile(path, opt);
                } catch (Throwable ignored) {
                }
                final Bitmap out = bm;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (token != loadToken) {
                            if (out != null) out.recycle();
                            return;
                        }
                        if (out != null) {
                            image.setImageBitmap(out);
                            drawableW = out.getWidth();
                            drawableH = out.getHeight();
                            if (enterDirection != 0) {
                                image.animate().translationX(0).alpha(1f)
                                        .setDuration(180).start();
                            } else {
                                image.setTranslationX(0);
                                image.setAlpha(1f);
                            }
                            image.post(new Runnable() {
                                @Override
                                public void run() {
                                    fit();
                                }
                            });
                        } else {
                            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            image.setImageResource(android.R.drawable.ic_menu_gallery);
                            image.setTranslationX(0);
                            image.animate().alpha(1f).setDuration(150).start();
                        }
                    }
                });
            }
        }).start();
    }
}
