package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Коллаж фотографий по геометрии Telegram: 1 — целиком, 2–10 — плитки
 * с учётом пропорций, причёсанные в общий прямоугольник. Одиночное фото
 * не обрезается; несколько фото заполняют ячейки по центру.
 */
public class PhotoCollage extends View {

    public interface OnOpen {
        void onOpen(int index);
    }

    private static final int MAX_TILES = 10;

    private final List<AttachmentInfo> photos = new ArrayList<AttachmentInfo>();
    private final List<Bitmap> bitmaps = new ArrayList<Bitmap>();
    private final List<Future<?>> jobs = new ArrayList<Future<?>>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final RectF dst = new RectF();
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private OnOpen onOpen;
    private float totalHeightRatio = 1f;
    private int gap;
    private int radius;
    private boolean[] loading = new boolean[0];
    private boolean[] failed = new boolean[0];
    private int generation;
    private static ExecutorService thumbPool;

    public PhotoCollage(Context c) {
        super(c);
        gap = Ui.dp(c, 2);
        radius = Ui.dp(c, 14);
        fill.setColor(0xFF20242A);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setPhotos(List<AttachmentInfo> list, OnOpen open) {
        for (Future<?> f : jobs) f.cancel(true);
        jobs.clear();
        photos.clear();
        bitmaps.clear();
        if (list != null) photos.addAll(list);
        final int count = photos.size();
        loading = new boolean[count];
        failed = new boolean[count];
        final int screen = getResources().getDisplayMetrics().widthPixels;
        final int thumb = count == 1
                ? Math.max(Ui.dp(getContext(), 320), screen)
                : Ui.dp(getContext(), 360);
        generation++;
        final int gen = generation;
        for (int i = 0; i < count; i++) {
            AttachmentInfo a = photos.get(i);
            Bitmap cached = a.downloaded() ? AttachStore.cachedThumb(a, thumb) : null;
            bitmaps.add(cached);
            if (cached == null && a.downloaded()) {
                loading[i] = true;
                loadThumbAsync(a, i, thumb, gen);
            } else if (cached == null) {
                failed[i] = true;
            }
        }
        onOpen = open;
        calculate();
        requestLayout();
        invalidate();
    }

    private static synchronized ExecutorService pool() {
        if (thumbPool == null) {
            thumbPool = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "collage-thumb");
                t.setDaemon(true);
                return t;
            });
        }
        return thumbPool;
    }

    private void loadThumbAsync(final AttachmentInfo a, final int index,
                                final int thumbPx, final int gen) {
        Future<?> job = pool().submit(() -> {
            Bitmap bm = null;
            try {
                bm = AttachStore.thumb(a, thumbPx);
            } catch (Throwable ignored) {
            }
            final Bitmap out = bm;
            post(() -> {
                if (gen != generation || index >= bitmaps.size()) return;
                loading[index] = false;
                if (out != null && !out.isRecycled()) {
                    bitmaps.set(index, out);
                } else {
                    failed[index] = true;
                }
                calculate();
                requestLayout();
                invalidate();
            });
        });
        jobs.add(job);
    }

    /** Пропорции фото: сначала по уже загруженному превью, потом по данным вложения. */
    private float aspectFor(int index) {
        Bitmap b = index < bitmaps.size() ? bitmaps.get(index) : null;
        if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
            return b.getWidth() / (float) b.getHeight();
        }
        AttachmentInfo a = index < photos.size() ? photos.get(index) : null;
        if (a != null && a.width > 0 && a.height > 0) {
            return a.width / (float) a.height;
        }
        return 1f;
    }

    private int heightFor(int w) {
        int n = photos.size();
        if (n == 0) return 0;
        if (n == 1) {
            float ar = aspectFor(0);
            float ratio = ar > 0.01f ? 1f / ar : 0.72f;
            return Math.max(Ui.dp(getContext(), 80), Math.round(w * ratio));
        }
        int h = Math.round(w * totalHeightRatio);
        return Math.max(Ui.dp(getContext(), 120), h);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (w <= 0) w = Ui.dp(getContext(), 260);
        setMeasuredDimension(w, heightFor(w));
    }

    // =====================================================================
    // Геометрия (адаптация MessageObject.GroupedMessages / GroupedMessageLayout)
    // =====================================================================

    private static class Tile {
        int minX, maxX, minY, maxY;
        float w, h;
        float left, top;
        boolean leftEdge, rightEdge, topEdge, bottomEdge;
    }

    private static class Attempt {
        final int[] lines;
        final float[] heights;

        Attempt(int[] lines, float[] heights) {
            this.lines = lines;
            this.heights = heights;
        }
    }

    private static float round3(float v) {
        return Math.round(v * 1000f) / 1000f;
    }

    private static float multiHeight(float[] ratios, int start, int end) {
        float sum = 0;
        for (int i = start; i < end; i++) sum += ratios[i];
        return 1f / Math.max(0.001f, sum);
    }

    private void calculate() {
        int n = Math.min(photos.size(), MAX_TILES);
        if (n == 0) return;
        if (n == 1) {
            totalHeightRatio = 0.72f;
            return;
        }

        float maxAspect = 1f;
        float average = 1f;
        float[] ratios = new float[n];
        StringBuilder kinds = new StringBuilder();
        boolean force = false;
        for (int i = 0; i < n; i++) {
            float ar = aspectFor(i);
            ratios[i] = ar;
            maxAspect = Math.max(maxAspect, ar);
            average += ar;
            if (ar > 2f) force = true;
            if (ar > 1.2f) kinds.append('w');
            else if (ar < 0.8f) kinds.append('n');
            else kinds.append('q');
        }
        average /= n;

        Tile[] p = new Tile[n];
        for (int i = 0; i < n; i++) p[i] = new Tile();
        float minH = 1f / 3f;

        if (!force && (n == 2 || n == 3 || n == 4)) {
            String k = kinds.toString();
            if (n == 2) {
                if (k.equals("ww") && average > 1.4f * maxAspect
                        && Math.abs(ratios[1] - ratios[0]) < 0.2f) {
                    float h = round3(Math.min(1f / ratios[0],
                            Math.min(1f / ratios[1], maxAspect / 2f)));
                    set(p[0], 0, 0, 0, 0, 1f, h);
                    set(p[1], 0, 0, 1, 1, 1f, h);
                } else if (k.equals("ww") || k.equals("qq")) {
                    float w = 0.5f;
                    float h = round3(Math.min(w / ratios[0],
                            Math.min(w / ratios[1], maxAspect)));
                    set(p[0], 0, 0, 0, 0, w, h);
                    set(p[1], 1, 1, 0, 0, w, h);
                } else {
                    float w0 = Math.max(0.4f, round3(0.5f / ratios[1] * ratios[0]));
                    float w1 = 1f - w0;
                    if (w1 < 0.4f) {
                        w1 = 0.4f;
                        w0 = 0.6f;
                    }
                    float h = round3(Math.min(w0 / ratios[0],
                            Math.min(w1 / ratios[1], maxAspect)));
                    set(p[0], 0, 0, 0, 0, w0, h);
                    set(p[1], 1, 1, 0, 0, w1, h);
                }
            } else if (n == 3) {
                if (k.startsWith("n")) {
                    float w1 = Math.max(minH, Math.min(0.5f, round3(maxAspect * ratios[1])));
                    float h1 = round3(Math.min(maxAspect,
                            Math.min(w1 / ratios[1], w1 / ratios[2])));
                    // Высокая плитка слева должна ровно закрыть две правые:
                    // иначе под ней остаётся пустая полоса.
                    float h0 = h1 * 2f;
                    float w0 = 1f - w1;
                    set(p[0], 0, 0, 0, 1, w0, h0);
                    set(p[1], 1, 1, 0, 0, w1, h1);
                    set(p[2], 1, 1, 1, 1, w1, h1);
                } else {
                    float h0 = round3(Math.min(1f / ratios[0], maxAspect * 0.66f));
                    set(p[0], 0, 1, 0, 0, 1f, h0);
                    float w1 = 0.5f;
                    float h1 = Math.min(maxAspect - h0,
                            round3(Math.min(w1 / ratios[1], w1 / ratios[2])));
                    if (h1 < minH) h1 = minH;
                    set(p[1], 0, 0, 1, 1, w1, h1);
                    set(p[2], 1, 1, 1, 1, w1, h1);
                }
            } else {
                if (k.equals("wwww") || k.startsWith("w")) {
                    float h0 = round3(Math.min(1f / ratios[0], maxAspect * 0.66f));
                    set(p[0], 0, 2, 0, 0, 1f, h0);
                    float h1 = round3(1f / (ratios[1] + ratios[2] + ratios[3]));
                    h1 = Math.max(minH, Math.min(maxAspect - h0, h1));
                    float w1 = Math.max(0.25f, round3(h1 * ratios[1]));
                    float w2 = Math.max(0.25f, round3(h1 * ratios[2]));
                    // Три широких фото не должны суммарно вылезти за ширину:
                    // оставляем третьей плите минимум 0.25 и ужимаем первые две.
                    if (w1 + w2 > 0.75f) {
                        float sum = w1 + w2;
                        w1 = 0.75f * w1 / sum;
                        w2 = 0.75f * w2 / sum;
                    }
                    float w3 = 1f - w1 - w2;
                    set(p[1], 0, 0, 1, 1, w1, h1);
                    set(p[2], 1, 1, 1, 1, w2, h1);
                    set(p[3], 2, 2, 1, 1, w3, h1);
                } else {
                    float w0 = Math.max(0.4f, round3(maxAspect * ratios[0]));
                    float w1 = 1f - w0;
                    float h1 = Math.max(minH, round3(w1 / ratios[1]));
                    float h2 = Math.max(minH, round3(w1 / ratios[2]));
                    float h3 = Math.max(minH, round3(w1 / ratios[3]));
                    float total = h1 + h2 + h3;
                    set(p[0], 0, 0, 0, 2, w0, total);
                    set(p[1], 1, 1, 0, 0, w1, h1);
                    set(p[2], 1, 1, 1, 1, w1, h2);
                    set(p[3], 1, 1, 2, 2, w1, h3);
                }
            }
        } else {
            float[] cropped = new float[n];
            for (int i = 0; i < n; i++) {
                cropped[i] = average > 1.1f ? Math.max(1f, ratios[i]) : Math.min(1f, ratios[i]);
                cropped[i] = Math.max(0.66667f, Math.min(1.7f, cropped[i]));
            }
            List<Attempt> attempts = new ArrayList<Attempt>();
            for (int a = 1; a < n; a++) {
                int b = n - a;
                if (a > 3 || b > 3) continue;
                attempts.add(new Attempt(new int[]{a, b},
                        new float[]{multiHeight(cropped, 0, a),
                                multiHeight(cropped, a, n)}));
            }
            for (int a = 1; a < n - 1; a++) {
                for (int b = 1; b < n - a; b++) {
                    int c = n - a - b;
                    if (a > 3 || b > 3 || c > 3) continue;
                    attempts.add(new Attempt(new int[]{a, b, c},
                            new float[]{multiHeight(cropped, 0, a),
                                    multiHeight(cropped, a, a + b),
                                    multiHeight(cropped, a + b, n)}));
                }
            }
            for (int a = 1; a < n - 2; a++) {
                for (int b = 1; b < n - a; b++) {
                    for (int c = 1; c < n - a - b; c++) {
                        int d = n - a - b - c;
                        if (a > 3 || b > 3 || c > 3 || d > 3) continue;
                        attempts.add(new Attempt(new int[]{a, b, c, d},
                                new float[]{multiHeight(cropped, 0, a),
                                        multiHeight(cropped, a, a + b),
                                        multiHeight(cropped, a + b, a + b + c),
                                        multiHeight(cropped, a + b + c, n)}));
                    }
                }
            }
            Attempt best = null;
            float bestDiff = 0f;
            float maxHeight = maxAspect * 4f / 3f;
            for (Attempt at : attempts) {
                float total = 0;
                float minLine = Float.MAX_VALUE;
                for (float h : at.heights) {
                    total += h;
                    minLine = Math.min(minLine, h);
                }
                float diff = Math.abs(total - maxHeight);
                if (at.lines.length > 1 && at.lines[0] > at.lines[1]) diff *= 1.5f;
                if (at.lines.length > 2 && at.lines[1] > at.lines[2]) diff *= 1.5f;
                if (at.lines.length > 3 && at.lines[2] > at.lines[3]) diff *= 1.5f;
                if (minLine < minH) diff *= 1.5f;
                if (best == null || diff < bestDiff) {
                    best = at;
                    bestDiff = diff;
                }
            }
            if (best != null) {
                int index = 0;
                for (int row = 0; row < best.lines.length; row++) {
                    int count = best.lines[row];
                    float h = best.heights[row];
                    float rest = 1f;
                    for (int c = 0; c < count; c++) {
                        float w = cropped[index] * h;
                        rest -= w;
                        if (c == count - 1) w += rest;
                        set(p[index], c, c, row, row, w, h);
                        index++;
                    }
                }
            }
        }

        int maxRow = 0;
        for (Tile t : p) maxRow = Math.max(maxRow, t.maxY);
        totalHeightRatio = 0f;
        for (int i = 0; i < n; i++) {
            Tile cur = p[i];
            float left = 0f;
            float top = 0f;
            for (int j = 0; j < i; j++) {
                Tile prev = p[j];
                if (prev.minY <= cur.minY && prev.maxY >= cur.minY
                        && prev.maxX < cur.minX) left += prev.w;
            }
            // Высота над плиткой — сумма высот строк выше. В строке может
            // быть несколько плиток одной высоты, поэтому берём высоту один
            // раз; для «высокой» плитки слева (3n/4n) строку задаёт соседняя
            // обычная плитка, а не её удвоенная высота.
            for (int row = 0; row < cur.minY; row++) {
                float rowH = -1f;
                for (Tile prev : p) {
                    if (prev.minY == row && prev.maxY == row) {
                        rowH = prev.h;
                        break;
                    }
                }
                if (rowH <= 0f) {
                    for (Tile prev : p) {
                        if (prev.minY == row) {
                            rowH = prev.h;
                            break;
                        }
                    }
                }
                if (rowH > 0f) top += rowH;
            }
            cur.left = left;
            cur.top = top;
            totalHeightRatio = Math.max(totalHeightRatio, top + cur.h);
            cur.leftEdge = cur.left <= 0.005f;
            cur.rightEdge = cur.left + cur.w >= 0.995f;
            cur.topEdge = cur.minY == 0;
            cur.bottomEdge = cur.maxY == maxRow;
        }
        this.tilesNormalized = p;
        if (totalHeightRatio <= 0f) totalHeightRatio = 1f;
    }

    private Tile[] tilesNormalized = new Tile[0];

    private void set(Tile t, int minX, int maxX, int minY, int maxY, float w, float h) {
        t.minX = minX;
        t.maxX = maxX;
        t.minY = minY;
        t.maxY = maxY;
        t.w = w;
        t.h = h;
    }

    private RectF[] buildRects(int w, int h) {
        int n = photos.size();
        RectF[] out = new RectF[Math.min(n, MAX_TILES)];
        if (n == 1) {
            out[0] = new RectF(0, 0, w, h);
            return out;
        }
        if (tilesNormalized.length == 0) return out;
        int half = gap / 2;
        // По вертикали раскладываем по реальной высоте вью, а не по ширине:
        // иначе при округлении или минимальной высоте внизу остаётся полоса,
        // и плитки выглядят «не растянутыми на 100%».
        float yScale = h / Math.max(0.001f, totalHeightRatio);
        for (int i = 0; i < out.length; i++) {
            Tile t = tilesNormalized[i];
            int x = Math.round(w * t.left) + (t.leftEdge ? 0 : half);
            int y = Math.round(yScale * t.top) + (t.topEdge ? 0 : half);
            int rw = Math.round(w * t.w) - (t.leftEdge ? 0 : half) - (t.rightEdge ? 0 : half);
            int rh = Math.round(yScale * t.h) - (t.topEdge ? 0 : half) - (t.bottomEdge ? 0 : half);
            out[i] = new RectF(x, y, x + Math.max(1, rw), y + Math.max(1, rh));
        }
        return out;
    }

    /** Чёрная плитка с песочными часами, пока превью декодируется. */
    private void drawPlaceholder(Canvas c, RectF r, int index) {
        placeholderPaint.setStyle(Paint.Style.FILL);
        placeholderPaint.setColor(0xFF0E1013);
        c.drawRect(r, placeholderPaint);

        float s = Math.min(r.width(), r.height()) * 0.17f;
        s = Math.max(Ui.dp(getContext(), 7), Math.min(s, Ui.dp(getContext(), 24)));
        float cx = r.centerX();
        float cy = r.centerY();
        boolean bad = index < failed.length && failed[index];
        if (bad) {
            placeholderPaint.setStyle(Paint.Style.FILL);
            placeholderPaint.setColor(0xFFB56A5A);
            placeholderPaint.setTextAlign(Paint.Align.CENTER);
            placeholderPaint.setTextSize(s * 1.6f);
            Paint.FontMetrics fm = placeholderPaint.getFontMetrics();
            c.drawText("!", cx, cy - (fm.ascent + fm.descent) / 2f, placeholderPaint);
            return;
        }
        placeholderPaint.setStyle(Paint.Style.STROKE);
        placeholderPaint.setStrokeWidth(Math.max(Ui.dp(getContext(), 1f), s * 0.13f));
        placeholderPaint.setStrokeCap(Paint.Cap.ROUND);
        placeholderPaint.setColor(0xFFD8B46A);
        // Песочные часы: две горизонтальные крышки и перекрещенные стенки.
        c.drawLine(cx - s, cy - s, cx + s, cy - s, placeholderPaint);
        c.drawLine(cx - s, cy + s, cx + s, cy + s, placeholderPaint);
        c.drawLine(cx - s, cy - s, cx + s, cy + s, placeholderPaint);
        c.drawLine(cx + s, cy - s, cx - s, cy + s, placeholderPaint);
        placeholderPaint.setStyle(Paint.Style.FILL);
    }

    private void drawTile(Canvas c, RectF r, Bitmap b, boolean single) {
        if (b == null || b.isRecycled() || r.width() <= 0 || r.height() <= 0) return;
        float scale = single
                ? Math.min(r.width() / b.getWidth(), r.height() / b.getHeight())
                : Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
        float dw = b.getWidth() * scale;
        float dh = b.getHeight() * scale;
        float dx = r.left + (r.width() - dw) / 2f;
        float dy = r.top + (r.height() - dh) / 2f;
        dst.set(dx, dy, dx + dw, dy + dh);
        c.save();
        c.clipRect(r);
        // Важно: drawBitmap(b, x, y, paint) рисует картинку в натуральную
        // величину. Маленькое фото 244×206 оказывалось в уголке плитки.
        // Масштабируем через dst-прямоугольник.
        c.drawBitmap(b, null, dst, paint);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        RectF[] rects = buildRects(w, h);
        rect.set(0, 0, w, h);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(fill.getColor());
        boolean single = photos.size() == 1;
        for (int i = 0; i < rects.length; i++) {
            if (rects[i] == null) continue;
            Bitmap b = i < bitmaps.size() ? bitmaps.get(i) : null;
            if (b == null || b.isRecycled()) drawPlaceholder(c, rects[i], i);
            else drawTile(c, rects[i], b, single);
        }
        c.restore();
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Ui.dp(getContext(), 0.5f));
        borderPaint.setColor(0x22000000);
        c.drawRoundRect(rect, radius, radius, borderPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            RectF[] rects = buildRects(getWidth(), getHeight());
            for (int i = 0; i < rects.length; i++) {
                RectF r = rects[i];
                if (r != null && r.contains(e.getX(), e.getY())) {
                    performClick();
                    if (onOpen != null) onOpen.onOpen(i);
                    return true;
                }
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
