package com.dsh.mail;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentUris;
import android.content.ContentResolver;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Нижняя шторка вложений в духе Telegram: галерея с номерами выбора,
 * музыка и файлы. Без AndroidX — только стандартные View.
 */
public class AttachSheet {

    public static final int REQ_MEDIA = 0x51;

    public static class Item {
        public final Uri uri;
        public final String fallback;
        public final boolean image;
        public final String title;
        public final String subtitle;
        public final long duration;
        /** Папка MediaStore, к которой относится фото; null у музыки/видео. */
        public final String bucket;
        /** Элемент MediaStore.Video — для миниатюры в списке видео. */
        public final boolean video;

        public Item(Uri uri, String fallback, boolean image, String title, String subtitle, long duration) {
            this(uri, fallback, image, title, subtitle, duration, null, false);
        }

        public Item(Uri uri, String fallback, boolean image, String title, String subtitle,
                    long duration, String bucket) {
            this(uri, fallback, image, title, subtitle, duration, bucket, false);
        }

        public Item(Uri uri, String fallback, boolean image, String title, String subtitle,
                    long duration, String bucket, boolean video) {
            this.uri = uri;
            this.fallback = fallback;
            this.image = image;
            this.title = title;
            this.subtitle = subtitle;
            this.duration = duration;
            this.bucket = bucket;
            this.video = video;
        }
    }

    public interface Listener {
        void onAttach(List<Item> items);
        void onCamera();
        void onVoice();
        void onVideo();
        void onFile();
    }

    private static final int MAX_SELECTED = 10;

    /** Альбом (папка) MediaStore: id, имя и число фотографий. */
    private static final class Bucket {
        final String id;
        final String name;
        int count;

        Bucket(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }
    private static final int TAB_GALLERY = 0;
    private static final int TAB_FILE = 1;
    private static final int TAB_VIDEO = 2;
    private static final int TAB_MUSIC = 3;

    private final Activity a;
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };
    private final LinkedHashMap<String, Item> selected = new LinkedHashMap<String, Item>();
    private final List<Item> allGallery = new ArrayList<Item>();
    private final List<Item> gallery = new ArrayList<Item>();
    private final List<Item> music = new ArrayList<Item>();
    private final List<Item> videos = new ArrayList<Item>();
    private final List<Bucket> buckets = new ArrayList<Bucket>();
    private final Map<String, TextView> musicChecks = new LinkedHashMap<String, TextView>();
    private final Map<String, TextView> videoChecks = new LinkedHashMap<String, TextView>();

    private Listener listener;
    private Dialog dialog;
    private FrameLayout host;
    private FrameLayout content;
    private GridView grid;
    private LinearLayout tabs;
    private LinearLayout[] tabViews = new LinearLayout[4];
    private TextView status;
    private TextView fab;
    private TextView fabBadge;
    private FrameLayout fabWrap;
    private int current = TAB_GALLERY;
    private String requestedPerm;
    private MediaPlayer player;
    private Uri playing;
    private TextView playingBtn;
    private String folderId;
    private int heightPx;

    public AttachSheet(Activity a) {
        this.a = a;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    private int dp(float v) {
        return (int) (a.getResources().getDisplayMetrics().density * v + 0.5f);
    }

    public void show() {
        if (dialog != null && dialog.isShowing()) return;
        build();
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
            w.setDimAmount(0.45f);
        }
        host.setTranslationY(heightPx);
        host.animate().translationY(0).setDuration(230).start();
        loadTab();
    }

    public void dismiss() {
        stopPreview();
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        worker.shutdownNow();
    }

    private void stopPreview() {
        if (player != null) {
            try {
                player.release();
            } catch (Throwable ignored) {
            }
            player = null;
        }
        playing = null;
        playingBtn = null;
    }

    public void reload() {
        if (dialog != null && dialog.isShowing()) loadTab();
    }

    private void build() {
        int screen = a.getResources().getDisplayMetrics().heightPixels;
        heightPx = Math.round(screen * 0.72f);

        host = new FrameLayout(a);
        host.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.attr(a, R.attr.c_bar));
        int r = dp(18);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        column.setBackground(bg);
        host.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View handle = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(0x88FFFFFF);
        hb.setCornerRadius(dp(2));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = dp(8);
        hlp.bottomMargin = dp(5);
        column.addView(handle, hlp);

        // Быстрые действия, которые в Telegram живут отдельно от шторки.
        LinearLayout quick = new LinearLayout(a);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        quick.setPadding(dp(10), dp(2), dp(10), dp(8));
        column.addView(quick, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView camera = chip("📷  " + L.t("Камера"), v -> {
            dismiss();
            if (listener != null) listener.onCamera();
        });
        camera.setTextSize(13);
        quick.addView(camera, new LinearLayout.LayoutParams(0, dp(48), 1f));
        View spacer = new View(a);
        quick.addView(spacer, new LinearLayout.LayoutParams(dp(6), 1));
        TextView voice = chip("🎤  " + L.t("Голосовое"), v -> {
            dismiss();
            if (listener != null) listener.onVoice();
        });
        voice.setTextSize(13);
        quick.addView(voice, new LinearLayout.LayoutParams(0, dp(48), 1f));
        content = new FrameLayout(a);
        column.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        status = new TextView(a);
        status.setTextSize(13);
        status.setTextColor(Ui.attr(a, R.attr.c_text2));
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(18), dp(18), dp(18), dp(18));
        status.setVisibility(View.GONE);
        content.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        tabs = new LinearLayout(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER);
        tabs.setBackgroundColor(Ui.attr(a, R.attr.c_bar));
        int nav = navHeight();
        int tabsH = dp(66) + nav;
        column.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, tabsH));
        tabs.setPadding(0, 0, 0, nav);
        addTab(0, "🖼", L.t("Галерея"), 0xFF2B92F6);
        addTab(1, "📄", L.t("Файл"), 0xFF24B3E7);
        addTab(2, "🎬", L.t("Видео"), 0xFF7A5AF8);
        addTab(3, "🎵", L.t("Музыка"), 0xFFF58E36);

        fabWrap = new FrameLayout(a);
        FrameLayout.LayoutParams fwp = new FrameLayout.LayoutParams(dp(66), dp(66));
        fwp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        fwp.rightMargin = dp(16);
        fwp.bottomMargin = tabsH + dp(10);
        host.addView(fabWrap, fwp);

        fab = new TextView(a);
        GradientDrawable fb = new GradientDrawable();
        fb.setShape(GradientDrawable.OVAL);
        fb.setColor(Ui.attr(a, R.attr.c_accent));
        fab.setBackground(fb);
        fab.setText("➤");
        fab.setTextSize(22);
        fab.setTextColor(Ui.attr(a, R.attr.c_on_accent));
        fab.setGravity(Gravity.CENTER);
        fab.setOnClickListener(v -> sendSelected());
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(56), dp(56));
        flp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        fabWrap.addView(fab, flp);

        fabBadge = new TextView(a);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(Ui.attr(a, R.attr.c_accent2));
        fabBadge.setBackground(bb);
        fabBadge.setTextColor(Color.WHITE);
        fabBadge.setTextSize(10);
        fabBadge.setGravity(Gravity.CENTER);
        fabBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(22), dp(22));
        blp.gravity = Gravity.TOP | Gravity.RIGHT;
        fabWrap.addView(fabBadge, blp);
        fabWrap.setAlpha(0f);
        fabWrap.setVisibility(View.GONE);

        dialog = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(host);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> {
            stopPreview();
            worker.shutdownNow();
        });
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManagerLayoutParams.FLAG_DIM_BEHIND);
        }
    }

    // WindowManager.LayoutParams без лишнего импорта, чтобы не путать с ViewGroup.
    private static final class WindowManagerLayoutParams {
        static final int FLAG_DIM_BEHIND = android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND;
    }

    private int navHeight() {
        int id = a.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? a.getResources().getDimensionPixelSize(id) : 0;
    }

    private TextView chip(String text, View.OnClickListener click) {
        TextView v = new TextView(a);
        v.setText(text);
        v.setTextSize(13);
        v.setTextColor(Ui.attr(a, R.attr.c_text));
        v.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.attr(a, R.attr.c_chip));
        bg.setCornerRadius(dp(24));
        v.setBackground(bg);
        v.setOnClickListener(click);
        return v;
    }

    private void addTab(final int index, String icon, String label, int color) {
        LinearLayout tab = new LinearLayout(a);
        tab.setOrientation(LinearLayout.VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(0, dp(6), 0, 0);
        tab.setOnClickListener(v -> switchTab(index));

        TextView iv = new TextView(a);
        iv.setText(icon);
        iv.setTextSize(17);
        iv.setGravity(Gravity.CENTER);
        GradientDrawable b = new GradientDrawable();
        b.setShape(GradientDrawable.OVAL);
        b.setColor(color);
        iv.setBackground(b);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
        tab.addView(iv, ilp);

        TextView tv = new TextView(a);
        tv.setText(label);
        tv.setTextSize(10);
        tv.setTextColor(Ui.attr(a, R.attr.c_text2));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(2), 0, 0);
        tab.addView(tv);

        tabs.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tabViews[index] = tab;
    }

    private void updateTabs() {
        for (int i = 0; i < tabViews.length; i++) {
            if (tabViews[i] == null) continue;
            tabViews[i].setAlpha(i == current ? 1f : 0.55f);
            TextView label = (TextView) tabViews[i].getChildAt(1);
            label.setTextColor(i == current ? Ui.attr(a, R.attr.c_accent) : Ui.attr(a, R.attr.c_text2));
        }
    }

    private void switchTab(int tab) {
        if (tab == TAB_FILE) {
            // Вкладка «Файл» — это сразу системный выбор документов, как в Telegram.
            dismiss();
            if (listener != null) listener.onFile();
            return;
        }
        if (tab == TAB_VIDEO) {
            // «Видео» внизу — системный выбор видеофайлов, а не встроенный список.
            dismiss();
            if (listener != null) listener.onVideo();
            return;
        }
        if (current == tab) return;
        if (current == TAB_MUSIC) stopPreview();
        current = tab;
        updateTabs();
        loadTab();
    }

    private void loadTab() {
        if (content == null) return;
        updateTabs();
        if (current == TAB_GALLERY) loadGallery();
        else if (current == TAB_MUSIC) loadMusic();
        else if (current == TAB_VIDEO) loadVideos();
        else showFiles();
    }

    private boolean granted(String p) {
        if (Build.VERSION.SDK_INT < 23) return true;
        if (a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
        // Android 14+ может выдать не полный доступ к галерее, а «выбранные
        // фото и видео». Этого достаточно, чтобы показать выбранное.
        if (Build.VERSION.SDK_INT >= 34
                && (p.equals("android.permission.READ_MEDIA_IMAGES")
                || p.equals("android.permission.READ_MEDIA_VIDEO"))) {
            return a.checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return false;
    }

    private String mediaPermission(boolean images) {
        if (Build.VERSION.SDK_INT >= 33) {
            return images ? "android.permission.READ_MEDIA_IMAGES"
                    : "android.permission.READ_MEDIA_AUDIO";
        }
        return "android.permission.READ_EXTERNAL_STORAGE";
    }

    private String videoPermission() {
        if (Build.VERSION.SDK_INT >= 33) return "android.permission.READ_MEDIA_VIDEO";
        return "android.permission.READ_EXTERNAL_STORAGE";
    }

    private boolean ensureMedia(boolean images) {
        return ensurePermission(mediaPermission(images));
    }

    private boolean ensureVideo() {
        return ensurePermission(videoPermission());
    }

    private boolean ensurePermission(String p) {
        if (granted(p)) {
            requestedPerm = null;
            return true;
        }
        if (!p.equals(requestedPerm)) {
            requestedPerm = p;
            a.requestPermissions(new String[]{p}, REQ_MEDIA);
            showStatus(L.t("Разрешите доступ к медиа, чтобы выбрать вложения."));
        } else {
            // Повторно не дёргаем системный диалог: иначе отказ зацикливает
            // requestPermissions → onRequestPermissionsResult → reload.
            showStatus(L.t("Нет доступа к медиа. Разрешите его в настройках приложения."));
        }
        return false;
    }

    private void showStatus(String text) {
        if (content == null) return;
        content.removeAllViews();
        status = new TextView(a);
        status.setText(text);
        status.setTextSize(13);
        status.setTextColor(Ui.attr(a, R.attr.c_text2));
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(24), dp(24), dp(24));
        content.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
    }

    private void showGrid() {
        if (grid == null) {
            grid = new GridView(a);
            grid.setNumColumns(3);
            grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setHorizontalSpacing(dp(2));
            grid.setVerticalSpacing(dp(2));
            grid.setClipToPadding(false);
            grid.setVerticalScrollBarEnabled(false);
            grid.setAdapter(new GalleryAdapter());
        }
        content.removeAllViews();
        // Папки больше не занимают целую строку чипов: сверху один выпадающий
        // список, по умолчанию «Все изображения».
        TextView folder = new TextView(a);
        folder.setText(folderName() + "  ▾");
        folder.setTextSize(13);
        folder.setTextColor(Ui.attr(a, R.attr.c_text));
        folder.setGravity(Gravity.CENTER_VERTICAL);
        folder.setSingleLine(true);
        folder.setPadding(dp(14), 0, dp(12), 0);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setColor(Ui.attr(a, R.attr.c_chip));
        fbg.setCornerRadius(dp(14));
        folder.setBackground(fbg);
        folder.setOnClickListener(v -> showFolderMenu());
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38), Gravity.TOP);
        flp.leftMargin = dp(8);
        flp.rightMargin = dp(8);
        flp.topMargin = dp(4);
        content.addView(folder, flp);

        grid.setPadding(dp(2), dp(48), dp(2), dp(2));
        content.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // GridView добавляется вторым и иначе перехватывает нажатия на строку
        // с названием папки — поднимаем выпадающий список выше сетки.
        folder.bringToFront();
        if (grid.getAdapter() != null) ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
    }

    private String folderName() {
        if (folderId == null) return L.t("Все изображения");
        for (Bucket b : buckets) {
            if (b.id.equals(folderId)) return b.name;
        }
        return L.t("Все изображения");
    }

    private void showFolderMenu() {
        final List<String> labels = new ArrayList<String>();
        final List<String> ids = new ArrayList<String>();
        labels.add(L.t("Все изображения") + "  " + allGallery.size());
        ids.add(null);
        int checked = 0;
        for (int i = 0; i < buckets.size(); i++) {
            Bucket b = buckets.get(i);
            labels.add(b.name + "  " + b.count);
            ids.add(b.id);
            if (b.id.equals(folderId)) checked = i + 1;
        }
        new AlertDialog.Builder(a)
                .setTitle(L.t("Папки"))
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, w) -> {
                    selectFolder(ids.get(w));
                    d.dismiss();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void selectFolder(String id) {
        if (id == null ? folderId == null : id.equals(folderId)) return;
        folderId = id;
        applyFolder();
        if (grid != null) grid.setSelection(0);
        showGrid();
    }

    private void applyFolder() {
        gallery.clear();
        for (Item it : allGallery) {
            if (folderId == null || folderId.equals(it.bucket)) gallery.add(it);
        }
    }

    private void loadGallery() {
        if (!ensureMedia(true)) return;
        if (!allGallery.isEmpty()) {
            showGrid();
            return;
        }
        showStatus(L.t("Загружаю галерею…"));
        worker.execute(() -> {
            final List<Item> out = new ArrayList<Item>();
            final List<Bucket> found = new ArrayList<Bucket>();
            final LinkedHashMap<String, Bucket> byId = new LinkedHashMap<String, Bucket>();
            Cursor c = null;
            try {
                c = a.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                                MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME},
                        null, null, MediaStore.Images.Media.DATE_ADDED + " DESC");
                while (c != null && c.moveToNext() && out.size() < 2000) {
                    long id = c.getLong(0);
                    String name = c.getString(1);
                    if (name == null || name.length() == 0) name = "photo_" + id + ".jpg";
                    String bucketId = c.getString(2);
                    if (bucketId == null || bucketId.length() == 0) bucketId = "other";
                    String bucketName = c.getString(3);
                    if (bucketName == null || bucketName.trim().length() == 0) {
                        bucketName = bucketId.equals("other")
                                ? L.t("Другое") : L.t("Папка") + " " + bucketId;
                    }
                    Item item = new Item(ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            name, true, name, "", 0, bucketId);
                    out.add(item);
                    Bucket b = byId.get(bucketId);
                    if (b == null) {
                        b = new Bucket(bucketId, bucketName);
                        byId.put(bucketId, b);
                        found.add(b);
                    }
                    b.count++;
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
            a.runOnUiThread(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                allGallery.clear();
                allGallery.addAll(out);
                buckets.clear();
                buckets.addAll(found);
                folderId = null;
                applyFolder();
                if (allGallery.isEmpty()) showStatus(L.t("На телефоне нет фотографий"));
                else showGrid();
            });
        });
    }

    private class GalleryAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return gallery.size();
        }

        @Override
        public Item getItem(int position) {
            return gallery.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            FrameLayout cell = (FrameLayout) convertView;
            if (cell == null) {
                cell = new FrameLayout(a);
                cell.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(0xFF20242A);
                iv.setId(101);
                cell.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                TextView check = new TextView(a);
                check.setId(102);
                check.setTextSize(11);
                check.setTextColor(Color.WHITE);
                check.setGravity(Gravity.CENTER);
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(24), dp(24));
                clp.gravity = Gravity.TOP | Gravity.RIGHT;
                clp.topMargin = dp(4);
                clp.rightMargin = dp(4);
                cell.addView(check, clp);
            }
            Item it = getItem(position);
            ImageView iv = (ImageView) cell.findViewById(101);
            TextView check = (TextView) cell.findViewById(102);
            String key = it.uri.toString();
            iv.setTag(key);
            Bitmap b = thumbs.get(key);
            if (b != null) iv.setImageBitmap(b);
            else {
                iv.setImageDrawable(null);
                loadThumb(it, iv);
            }
            int num = selectedNumber(key);
            check.setText(num > 0 ? String.valueOf(num) : "");
            check.setBackground(circle(num > 0));
            check.setVisibility(View.VISIBLE);
            cell.setOnClickListener(v -> {
                toggle(it);
                notifyDataSetChanged();
            });
            return cell;
        }
    }

    private GradientDrawable circle(boolean on) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(on ? Ui.attr(a, R.attr.c_accent) : 0x55000000);
        d.setStroke(dp(1), on ? Color.WHITE : 0xCCFFFFFF);
        return d;
    }

    private int selectedNumber(String key) {
        int i = 1;
        for (String k : selected.keySet()) {
            if (k.equals(key)) return i;
            i++;
        }
        return 0;
    }

    private void toggle(Item it) {
        String key = it.uri.toString();
        if (selected.containsKey(key)) {
            selected.remove(key);
        } else {
            if (selected.size() >= MAX_SELECTED) {
                Toast.makeText(a, L.t("Можно прикрепить не больше 10 файлов"),
                        Toast.LENGTH_SHORT).show();
                return;
            }
            selected.put(key, it);
        }
        updateSelection();
    }

    private void loadThumb(final Item it, final ImageView iv) {
        final String key = it.uri.toString();
        worker.execute(() -> {
            Bitmap bm = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    bm = a.getContentResolver().loadThumbnail(it.uri,
                            new Size(dp(220), dp(220)), null);
                } else if (it.video) {
                    long id = ContentUris.parseId(it.uri);
                    bm = MediaStore.Video.Thumbnails.getThumbnail(
                            a.getContentResolver(), id,
                            MediaStore.Video.Thumbnails.MINI_KIND, null);
                } else {
                    long id = ContentUris.parseId(it.uri);
                    bm = MediaStore.Images.Thumbnails.getThumbnail(
                            a.getContentResolver(), id, MediaStore.Images.Thumbnails.MINI_KIND, null);
                }
            } catch (Throwable ignored) {
            }
            if (bm != null) thumbs.put(key, bm);
            final Bitmap out = bm;
            a.runOnUiThread(() -> {
                if (out == null || !key.equals(iv.getTag())) return;
                iv.setImageBitmap(out);
            });
        });
    }

    private void loadMusic() {
        if (!ensureMedia(false)) return;
        if (!music.isEmpty()) {
            showMusic();
            return;
        }
        showStatus(L.t("Загружаю музыку…"));
        worker.execute(() -> {
            final List<Item> out = new ArrayList<Item>();
            Cursor c = null;
            try {
                c = a.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION},
                        MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
                        MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
                while (c != null && c.moveToNext() && out.size() < 300) {
                    long id = c.getLong(0);
                    String title = c.getString(1);
                    String artist = c.getString(2);
                    long dur = c.getLong(3);
                    if (title == null || title.length() == 0) title = L.t("Аудиофайл");
                    if (artist == null || artist.equals("<unknown>")) artist = "";
                    out.add(new Item(ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                            title + ".mp3", false, title, artist, dur));
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
            a.runOnUiThread(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                music.clear();
                music.addAll(out);
                if (music.isEmpty()) showStatus(L.t("На телефоне нет музыки"));
                else showMusic();
            });
        });
    }

    private void loadVideos() {
        if (!ensureVideo()) return;
        if (!videos.isEmpty()) {
            showVideos();
            return;
        }
        showStatus(L.t("Загружаю видео…"));
        worker.execute(() -> {
            final List<Item> out = new ArrayList<Item>();
            Cursor c = null;
            try {
                c = a.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Video.Media._ID,
                                MediaStore.Video.Media.DISPLAY_NAME,
                                MediaStore.Video.Media.TITLE,
                                MediaStore.Video.Media.DURATION},
                        null, null, MediaStore.Video.Media.DATE_ADDED + " DESC");
                while (c != null && c.moveToNext() && out.size() < 1000) {
                    long id = c.getLong(0);
                    String name = c.getString(1);
                    String title = c.getString(2);
                    long dur = c.getLong(3);
                    if (name == null || name.length() == 0) name = "video_" + id + ".mp4";
                    if (title == null || title.trim().length() == 0) {
                        title = name;
                        int dot = title.lastIndexOf('.');
                        if (dot > 0) title = title.substring(0, dot);
                    }
                    out.add(new Item(ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                            name, false, title, "", dur, null, true));
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try {
                    c.close();
                } catch (Throwable ignored) {
                }
            }
            a.runOnUiThread(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                videos.clear();
                videos.addAll(out);
                if (videos.isEmpty()) showStatus(L.t("На телефоне нет видео"));
                else showVideos();
            });
        });
    }

    private void showVideos() {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        android.widget.ScrollView sc = new android.widget.ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(box);
        content.addView(sc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        videoChecks.clear();
        for (final Item it : videos) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(4), dp(12), dp(4));

            FrameLayout thumbWrap = new FrameLayout(a);
            ImageView thumb = new ImageView(a);
            thumb.setId(201);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackgroundColor(0xFF20242A);
            thumbWrap.addView(thumb, new FrameLayout.LayoutParams(dp(56), dp(56)));
            ImageView badge = Ui.playButton(a, dp(22));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(22), dp(22));
            blp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
            thumbWrap.addView(badge, blp);
            row.addView(thumbWrap, new LinearLayout.LayoutParams(dp(58), dp(58)));

            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mlp.leftMargin = dp(11);
            row.addView(mid, mlp);

            TextView title = new TextView(a);
            title.setText(it.title);
            title.setTextSize(14);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setTextColor(Ui.attr(a, R.attr.c_text));
            mid.addView(title);

            TextView sub = new TextView(a);
            sub.setText(fmt(it.duration));
            sub.setTextSize(11);
            sub.setTextColor(Ui.attr(a, R.attr.c_text2));
            mid.addView(sub);

            final TextView check = new TextView(a);
            check.setText(selected.containsKey(it.uri.toString()) ? "✓" : "");
            check.setTextSize(14);
            check.setGravity(Gravity.CENTER);
            check.setTextColor(Color.WHITE);
            check.setBackground(circle(selected.containsKey(it.uri.toString())));
            row.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));
            videoChecks.put(it.uri.toString(), check);

            row.setOnClickListener(v -> {
                toggle(it);
                check.setText(selected.containsKey(it.uri.toString()) ? "✓" : "");
                check.setBackground(circle(selected.containsKey(it.uri.toString())));
            });
            String key = it.uri.toString();
            thumb.setTag(key);
            Bitmap cached = thumbs.get(key);
            if (cached != null) thumb.setImageBitmap(cached);
            else loadThumb(it, thumb);
            box.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(62)));
            View line = new View(a);
            line.setBackgroundColor(Ui.attr(a, R.attr.c_divider));
            box.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        box.setPadding(0, dp(2), 0, dp(74));
    }

    private void showMusic() {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        android.widget.ScrollView sc = new android.widget.ScrollView(a);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(box);
        content.addView(sc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        musicChecks.clear();
        playingBtn = null;
        for (final Item it : music) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(4), dp(10), dp(4));

            final TextView play = new TextView(a);
            boolean currentTrack = playing != null && playing.equals(it.uri);
            play.setText(currentTrack && player != null && player.isPlaying() ? "⏸" : "▶");
            if (currentTrack) playingBtn = play;
            play.setTextSize(16);
            play.setGravity(Gravity.CENTER);
            GradientDrawable pb = new GradientDrawable();
            pb.setShape(GradientDrawable.OVAL);
            pb.setColor(Ui.attr(a, R.attr.c_chip));
            play.setBackground(pb);
            row.addView(play, new LinearLayout.LayoutParams(dp(36), dp(36)));

            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mlp.leftMargin = dp(10);
            row.addView(mid, mlp);

            TextView title = new TextView(a);
            title.setText(it.title);
            title.setTextSize(14);
            title.setSingleLine(true);
            title.setTextColor(Ui.attr(a, R.attr.c_text));
            mid.addView(title);

            TextView sub = new TextView(a);
            sub.setText((it.subtitle.length() > 0 ? it.subtitle + " · " : "") + fmt(it.duration));
            sub.setTextSize(11);
            sub.setTextColor(Ui.attr(a, R.attr.c_text2));
            mid.addView(sub);

            final TextView check = new TextView(a);
            check.setText(selected.containsKey(it.uri.toString()) ? "✓" : "");
            check.setTextSize(14);
            check.setGravity(Gravity.CENTER);
            check.setTextColor(Color.WHITE);
            check.setBackground(circle(selected.containsKey(it.uri.toString())));
            row.addView(check, new LinearLayout.LayoutParams(dp(24), dp(24)));
            musicChecks.put(it.uri.toString(), check);

            row.setOnClickListener(v -> {
                toggle(it);
                check.setText(selected.containsKey(it.uri.toString()) ? "✓" : "");
                check.setBackground(circle(selected.containsKey(it.uri.toString())));
            });
            play.setOnClickListener(v -> preview(it, play));
            box.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));
            View line = new View(a);
            line.setBackgroundColor(Ui.attr(a, R.attr.c_divider));
            box.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        box.setPadding(0, dp(2), 0, dp(74));
    }

    private String fmt(long ms) {
        if (ms <= 0) return "0:00";
        long s = (ms + 500) / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void preview(Item it, TextView btn) {
        try {
            if (player != null && it.uri.equals(playing)) {
                if (player.isPlaying()) {
                    player.pause();
                    btn.setText("▶");
                } else {
                    player.start();
                    btn.setText("⏸");
                }
                return;
            }
            if (playingBtn != null && playingBtn != btn) playingBtn.setText("▶");
            if (player != null) player.release();
            player = new MediaPlayer();
            player.setDataSource(a, it.uri);
            player.setOnPreparedListener(mp -> {
                mp.start();
                if (playingBtn == btn) btn.setText("⏸");
            });
            player.setOnCompletionListener(mp -> {
                if (playingBtn == btn) btn.setText("▶");
            });
            player.setOnErrorListener((mp, w, e) -> {
                if (playingBtn == btn) btn.setText("▶");
                return true;
            });
            playing = it.uri;
            playingBtn = btn;
            player.prepareAsync();
        } catch (Throwable e) {
            Toast.makeText(a, L.t("Не удалось воспроизвести"), Toast.LENGTH_SHORT).show();
        }
    }

    private void showFiles() {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(26), dp(26), dp(26), dp(26));

        TextView icon = new TextView(a);
        icon.setText("📄");
        icon.setTextSize(38);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);

        TextView title = new TextView(a);
        title.setText(L.t("Выберите файлы с телефона"));
        title.setTextSize(15);
        title.setTextColor(Ui.attr(a, R.attr.c_text));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(8), 0, dp(4));
        box.addView(title);

        TextView hint = new TextView(a);
        hint.setText(L.t("Можно выбрать несколько документов сразу."));
        hint.setTextSize(12);
        hint.setTextColor(Ui.attr(a, R.attr.c_text2));
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);

        TextView button = chip("📂  " + L.t("Открыть проводник"), v -> {
            dismiss();
            if (listener != null) listener.onFile();
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(210), dp(42));
        blp.topMargin = dp(16);
        box.addView(button, blp);

        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
    }

    private void updateSelection() {
        int n = selected.size();
        if (fabWrap == null) return;
        if (n == 0) {
            fabWrap.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(120)
                    .withEndAction(() -> fabWrap.setVisibility(View.GONE)).start();
        } else {
            fabBadge.setText(n > 99 ? "99+" : String.valueOf(n));
            fabBadge.setVisibility(View.VISIBLE);
            if (fabWrap.getVisibility() != View.VISIBLE) {
                fabWrap.setVisibility(View.VISIBLE);
                fabWrap.setAlpha(0f);
                fabWrap.setScaleX(0.8f);
                fabWrap.setScaleY(0.8f);
            }
            fabWrap.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
        }
        if (current == TAB_MUSIC) {
            for (Map.Entry<String, TextView> e : musicChecks.entrySet()) {
                boolean on = selected.containsKey(e.getKey());
                e.getValue().setText(on ? "✓" : "");
                e.getValue().setBackground(circle(on));
            }
        } else if (current == TAB_VIDEO) {
            for (Map.Entry<String, TextView> e : videoChecks.entrySet()) {
                boolean on = selected.containsKey(e.getKey());
                e.getValue().setText(on ? "✓" : "");
                e.getValue().setBackground(circle(on));
            }
        }
    }

    private void sendSelected() {
        if (selected.isEmpty()) return;
        List<Item> out = new ArrayList<Item>(selected.values());
        dismiss();
        if (listener != null) listener.onAttach(out);
    }
}
