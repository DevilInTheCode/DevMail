package com.dsh.mail;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Вложения: автозагрузка по лимиту из настроек, сжатие картинок и превью в чате.
 *
 * Файл письма целиком лежит в files/raw/*.eml, поэтому «скачивание» — это распаковка
 * нужной MIME-части из него (без обращения к серверу) с сохранением в files/att/.
 */
public class AttachStore {

    /** Уровни настройки «Автозагрузка сообщений». */
    public static final int ALL = 0;
    public static final int K160 = 1;
    public static final int K640 = 2;
    public static final int M5 = 3;
    public static final int M25 = 4;

    private static final long KB = 1024L;
    private static final long MB = 1024L * 1024L;
    private static final long GB = 1024L * MB;
    private static final long RECENT_MS = 5L * 60L * 1000L;
    private static LruCache<String, Bitmap> cache;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ui", Context.MODE_PRIVATE);
    }

    public static int level(Context c) {
        int v = prefs(c).getInt("auto_dl", K640);
        return v < 0 || v > M25 ? K640 : v;
    }

    public static void setLevel(Context c, int lv) {
        prefs(c).edit().putInt("auto_dl", lv).apply();
        clearCache();
    }

    /** Автоудаление шифрованных писем с сервера; по умолчанию включено. */
    public static boolean cleanupEncrypted(Context c) {
        return c != null && prefs(c).getBoolean("del_enc", true);
    }

    public static String[] labels() {
        return new String[]{
                L.t("Все"),
                L.t("До 160 КБ, изображения плохого качества"),
                L.t("До 640 КБ, изображения среднего качества"),
                L.t("До 5 МБ"),
                L.t("До 25 МБ")};
    }

    /** Квота кеша в гигабайтах; 0 — без ограничений. */
    public static int quotaGb(Context c) {
        int v = prefs(c).getInt("cache_quota_gb", 0);
        return v < 0 || v > 200 ? 0 : v;
    }

    public static void setQuotaGb(Context c, int gb) {
        prefs(c).edit().putInt("cache_quota_gb", Math.max(0, gb)).apply();
        clearCache();
    }

    /** Срок хранения файлов в днях; 0 — без ограничений. */
    public static int keepDays(Context c) {
        int v = prefs(c).getInt("cache_keep_days", 0);
        return v == 1 || v == 7 || v == 30 ? v : 0;
    }

    public static void setKeepDays(Context c, int days) {
        prefs(c).edit().putInt("cache_keep_days",
                days == 1 || days == 7 || days == 30 ? days : 0).apply();
        clearCache();
    }

    /** Человеческая подпись квоты. */
    public static String quotaLabel(Context c) {
        int gb = quotaGb(c);
        return gb <= 0 ? L.t("Без ограничений") : gb + " " + L.t("ГБ");
    }

    /** Человеческая подпись срока хранения. */
    public static String keepLabel(Context c) {
        switch (keepDays(c)) {
            case 1: return L.t("1 день");
            case 7: return L.t("1 неделя");
            case 30: return L.t("1 месяц");
            default: return L.t("Без ограничений");
        }
    }

    public static long limitBytes(int lv) {
        switch (lv) {
            case K160: return 160 * KB;
            case K640: return 640 * KB;
            case M5: return 5 * MB;
            case M25: return 25 * MB;
            default: return Long.MAX_VALUE;
        }
    }

    /** Сколько максимум держать на диске сырое письмо ради вложений. */
    public static long maxRaw(int lv) {
        if (lv == ALL) return 48 * MB;
        long need = limitBytes(lv) * 4 / 3 + 3 * MB;
        return Math.min(48 * MB, Math.max(12 * MB, need));
    }

    private static boolean lowQuality(int lv) {
        return lv == K160;
    }

    private static int targetBytes(int lv) {
        if (lv == K160) return (int) (160 * KB);
        if (lv == K640) return (int) (640 * KB);
        return 0;
    }

    private static int maxDim(int lv) {
        if (lv == K160) return 720;
        if (lv == K640) return 1280;
        if (lv == M5 || lv == M25) return 2560;
        return 0;
    }

    private static int firstQuality(int lv) {
        if (lv == K160) return 55;
        if (lv == K640) return 72;
        return 85;
    }

    /** Нужно ли тянуть вложение сразу после синхронизации. */
    public static boolean shouldAuto(Context c, AttachmentInfo a) {
        int lv = level(c);
        long lim = limitBytes(lv);
        if (lim == Long.MAX_VALUE) return true;
        // Строго по лимиту из настроек, без исключения для картинок:
        // большие файлы не должны скачиваться сами, их тянем по нажатию.
        return a.size > 0 && a.size <= lim;
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "att");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static String safeName(String name) {
        String n = name == null || name.trim().length() == 0 ? "file" : name.trim();
        return n.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    // ---------------- скачивание ----------------

    /**
     * Достаёт вложение из сохранённого письма, при необходимости сжимает картинку
     * и запоминает путь в базе. Вызывать не из UI-потока.
     */
    public interface Progress {
        /** -1 — точный размер пока неизвестен, 0..100 — проценты. */
        void onProgress(int percent);
    }

    public static AttachmentInfo fetch(Context c, Db db, MailMessage msg, AttachmentInfo a)
            throws Exception {
        return fetch(c, db, msg, a, null);
    }

    public static AttachmentInfo fetch(Context c, Db db, MailMessage msg, AttachmentInfo a,
                                       Progress progress) throws Exception {
        if (a.downloaded()) {
            if (progress != null) progress.onProgress(100);
            return a;
        }
        if (progress != null) progress.onProgress(-1);
        if (a.part < 0) throw new Exception(L.t("вложение не найдено в письме"));
        if (msg.rawPath == null || !new File(msg.rawPath).exists()) {
            MailService.refetchRaw(c, db, msg);
        }
        File src = MailService.extractPart(c, msg, a);
        // Шифрованное вложение: байты — контейнер file_<uuid>.txt (старые .dat и .bin).
        // Расшифровываем и возвращаем настоящее имя/тип. Тег GCM проверяется на
        // doFinal(): не сошлось — файл чужой или битый, отдаём как обычный файл.
        String chatKey = db.chatKey(msg.threadKey);
        boolean container = chatKey != null && (a.enc
                || E2EAttach.isContainer(a.name));
        if (container) {
            E2EAttach.Result r = E2EAttach.open(src, c.getCacheDir(), chatKey);
            if (r != null) {
                try {
                    src.delete();
                } catch (Exception ignored) {
                }
                src = r.file;
                a.name = r.name;
                a.mime = E2EAttach.mimeOf(r.name);
                a.enc = false;
                a.size = src.length();
                if (a.id > 0) db.renameAttachment(a.id, a.name, a.mime, a.size, false);
            } else {
                a.enc = false;
            }
        }
        File out;
        int lv = level(c);
        // GIF нельзя перекодировать в WebP/JPEG: анимация потеряется.
        if (a.isImage() && !a.isGif() && (lv == K160 || lv == K640)) {
            if (progress != null) progress.onProgress(-1);
            out = compress(c, src, a, lv);
            if (out == null) out = copy(c, src, a, progress);
        } else {
            out = copy(c, src, a, progress);
        }
        try {
            src.delete();
        } catch (Exception ignored) {
        }
        a.path = out.getAbsolutePath();
        a.state = 1;
        a.size = out.length();
        if (a.width <= 0 || a.height <= 0) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try {
                BitmapFactory.decodeFile(a.path, o);
                a.width = o.outWidth;
                a.height = o.outHeight;
            } catch (Throwable ignored) {
            }
        }
        db.updateAttachment(a);
        if (progress != null) progress.onProgress(100);
        return a;
    }

    /**
     * Возвращает имена шифрованным вложениям переписки после обмена ключом:
     * до этого они видны как file_<uuid>.txt.
     */
    public static void repairNames(Context c, Db db, String threadKey, String key) {
        if (key == null || threadKey == null) return;
        try {
            for (AttachmentInfo a : db.encryptedAttachments(threadKey)) {
                if (a.rawPath == null) continue;
                String nm = MailService.peekEncName(a.rawPath, a.part, key);
                if (nm != null && nm.length() > 0
                        && !E2EAttach.isContainer(nm)) {
                    db.renameAttachment(a.id, nm, E2EAttach.mimeOf(nm), a.size, true);
                }
            }
        } catch (Throwable e) {
            Log.w("AttachStore", "repairNames: " + e);
        }
    }

    /** Сохраняет файл, который уже есть на телефоне (например, только что отправленный). */
    public static AttachmentInfo storeLocal(Context c, Db db, AttachmentInfo a, File src) throws Exception {
        File out = copy(c, src, a);
        a.path = out.getAbsolutePath();
        a.state = 1;
        a.size = out.length();
        if (a.mime == null || a.mime.length() == 0) {
            String n = a.name == null ? "" : a.name.toLowerCase(Locale.ROOT);
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot + 1) : "";
            String t = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (t != null) a.mime = t;
        }
        if (a.isImage()) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try {
                BitmapFactory.decodeFile(a.path, o);
                a.width = o.outWidth;
                a.height = o.outHeight;
            } catch (Throwable ignored) {
            }
        }
        db.updateAttachment(a);
        return a;
    }

    private static File copy(Context c, File src, AttachmentInfo a) throws Exception {
        return copy(c, src, a, null);
    }

    private static File copy(Context c, File src, AttachmentInfo a, Progress progress)
            throws Exception {
        File out = new File(dir(c), "att" + a.id + "_" + safeName(a.name));
        InputStream in = new java.io.FileInputStream(src);
        OutputStream os = new FileOutputStream(out);
        long total = Math.max(1, src.length());
        long done = 0;
        int last = -1;
        try {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                done += n;
                int pct = (int) Math.min(99, done * 100 / total);
                if (pct != last) {
                    last = pct;
                    if (progress != null) progress.onProgress(pct);
                }
            }
            if (progress != null) progress.onProgress(100);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            os.close();
        }
        return out;
    }

    /** Сжимает картинку под лимит уровня. null — если не получилось. */
    private static File compress(Context c, File src, AttachmentInfo a, int lv) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int dim = maxDim(lv);
            int sample = 1;
            if (dim > 0) {
                while (bounds.outWidth / (sample * 2) >= dim
                        && bounds.outHeight / (sample * 2) >= dim) {
                    sample *= 2;
                }
            }
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(src.getAbsolutePath(), opt);
            if (bm == null) return null;

            if (dim > 0) {
                int w = bm.getWidth();
                int h = bm.getHeight();
                int big = Math.max(w, h);
                if (big > dim) {
                    float k = (float) dim / big;
                    Bitmap scaled = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(w * k)),
                            Math.max(1, Math.round(h * k)), true);
                    if (scaled != bm) bm.recycle();
                    bm = scaled;
                }
            }

            boolean alpha = bm.hasAlpha();
            boolean webp = alpha || (a.mime != null && a.mime.toLowerCase(Locale.ROOT).contains("png"));
            Bitmap.CompressFormat fmt = webp ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.JPEG;
            String ext = webp ? ".webp" : ".jpg";

            int target = targetBytes(lv);
            int q = firstQuality(lv);
            byte[] data = null;
            while (true) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bm.compress(fmt, Math.max(30, q), bos);
                data = bos.toByteArray();
                if (target <= 0 || data.length <= target || q <= 32) break;
                q -= 8;
            }
            int w = bm.getWidth();
            int h = bm.getHeight();
            bm.recycle();

            // Если «сжатие» вышло больше исходника — оставляем исходник как есть.
            if (data == null || (target <= 0 && data.length >= src.length())) return null;

            File out = new File(dir(c), "att" + a.id + ext);
            FileOutputStream fos = new FileOutputStream(out);
            try {
                fos.write(data);
            } finally {
                fos.close();
            }
            a.width = w;
            a.height = h;
            a.mime = webp ? "image/webp" : "image/jpeg";
            return out;
        } catch (Throwable e) {
            Log.w("AttachStore", "compress: " + e);
            return null;
        }
    }

    /**
     * Автозагрузка вложений письма (вызывать из фонового потока).
     * Возвращает true, если все вложения письма уже лежат на телефоне.
     */
    public static boolean autoFetch(Context c, Db db, MailMessage msg, long msgId) {
        if (msg == null) return false;
        try {
            List<AttachmentInfo> list = db.attachments(msgId);
            if (list.isEmpty()) return true;
            if (msg.rawPath == null) return false;
            boolean forceAll = cleanupEncrypted(c) && msg.enc;
            boolean all = true;
            for (AttachmentInfo a : list) {
                if (a.downloaded()) continue;
                if (!forceAll && !shouldAuto(c, a)) {
                    all = false;
                    continue;
                }
                try {
                    fetch(c, db, msg, a);
                    if (!a.downloaded()) all = false;
                } catch (Exception e) {
                    all = false;
                    Log.w("AttachStore", "auto " + a.name + ": " + e);
                }
            }
            return all;
        } catch (Throwable e) {
            Log.w("AttachStore", "autoFetch: " + e);
            return false;
        }
    }

    // ---------------- превью ----------------

    private static LruCache<String, Bitmap> cache() {
        if (cache == null) {
            cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    return b == null ? 0 : b.getByteCount();
                }
            };
        }
        return cache;
    }

    public static void clearCache() {
        if (cache != null) {
            cache.evictAll();
        }
    }

    /** Уже декодированная миниатюра из памяти; null — надо декодировать. */
    public static Bitmap cachedThumb(AttachmentInfo a, int maxPx) {
        if (a == null || a.path == null) return null;
        return cache().get(a.path + "@" + maxPx);
    }

    /** Миниатюра для пузыря; null — файла нет или это не картинка. */
    public static Bitmap thumb(AttachmentInfo a, int maxPx) {
        if (a == null || !a.downloaded()) return null;
        String key = a.path + "@" + maxPx;
        Bitmap b = cache().get(key);
        if (b != null) return b;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(a.path, bounds);
            if (bounds.outWidth <= 0) return null;
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= maxPx
                    && bounds.outHeight / (sample * 2) >= maxPx) {
                sample *= 2;
            }
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(a.path, opt);
            if (bm != null) cache().put(key, bm);
            return bm;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Удаляет скачанные файлы переписки (при удалении чата). */
    /** Сколько занимают скачанные вложения и временные файлы. */
    public static long cacheSize(Context c) {
        long total = sizeOf(dir(c));
        total += sizeOf(new File(c.getFilesDir(), "out"));
        total += sizeOf(c.getCacheDir());
        return total;
    }

    private static long sizeOf(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        File[] kids = f.listFiles();
        if (kids == null) return 0;
        long total = 0;
        for (File k : kids) total += sizeOf(k);
        return total;
    }

    private static void wipe(File f) {
        if (f == null || !f.exists()) return;
        if (f.isFile()) {
            f.delete();
            return;
        }
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) wipe(k);
        }
    }

    /**
     * Чистит кеш приложения: все скачанные вложения, копии для «поделиться» и
     * временные файлы. Сами письма (files/raw) и аватарки остаются, поэтому
     * вложение можно скачать заново из сохранённого письма.
     */
    public static long clearAll(Context c, Db db) {
        long freed = cacheSize(c);
        wipe(dir(c));
        wipe(new File(c.getFilesDir(), "out"));
        wipe(c.getCacheDir());
        clearCache();
        if (db != null) db.clearAttachments();
        return freed;
    }

    /**
     * Политика кеша: удаляет файлы старше выбранного срока и самые старые
     * файлы сверх квоты. Свежие файлы (последние 5 минут) не трогаем, чтобы
     * не выдернуть открытую картинку или текущую загрузку.
     *
     * @return сколько байт освобождено
     */
    public static long enforceCachePolicy(Context c, Db db) {
        int gb = quotaGb(c);
        int days = keepDays(c);
        if (gb <= 0 && days <= 0) return 0;

        long now = System.currentTimeMillis();
        long max = gb > 0 ? gb * GB : Long.MAX_VALUE;
        long cutoff = days > 0 ? now - days * 24L * 60L * 60L * 1000L : 0L;
        File attDir = dir(c);
        List<File> files = new ArrayList<File>();
        collectFiles(attDir, files);
        collectFiles(new File(c.getFilesDir(), "out"), files);
        collectFiles(c.getCacheDir(), files);

        long freed = 0;
        List<String> gone = new ArrayList<String>();
        for (File f : files) {
            if (!f.isFile() || f.lastModified() > now - RECENT_MS) continue;
            if (cutoff > 0 && f.lastModified() < cutoff) {
                long len = f.length();
                if (f.delete()) {
                    freed += len;
                    remember(gone, attDir, f);
                }
            }
        }

        long total = 0;
        for (File f : files) {
            if (f.isFile()) total += f.length();
        }
        if (total > max) {
            Collections.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (File f : files) {
                if (total <= max) break;
                if (!f.isFile() || f.lastModified() > now - RECENT_MS) continue;
                long len = f.length();
                if (f.delete()) {
                    total -= len;
                    freed += len;
                    remember(gone, attDir, f);
                }
            }
        }

        if (freed > 0) {
            clearCache();
            if (db != null && !gone.isEmpty()) db.forgetAttachments(gone);
        }
        return freed;
    }

    private static void collectFiles(File f, List<File> out) {
        if (f == null || !f.exists()) return;
        if (f.isFile()) {
            out.add(f);
            return;
        }
        File[] kids = f.listFiles();
        if (kids == null) return;
        for (File k : kids) collectFiles(k, out);
    }

    private static void remember(List<String> gone, File attDir, File f) {
        try {
            String dir = attDir.getAbsolutePath();
            String path = f.getAbsolutePath();
            if (path.startsWith(dir + File.separator)) gone.add(path);
        } catch (Throwable ignored) {
        }
    }

    public static void deleteThread(Db db, String threadKey) {
        try {
            List<String> paths = db.attachmentPaths(threadKey);
            for (String p : paths) {
                if (p == null || p.length() == 0) continue;
                try {
                    new File(p).delete();
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        clearCache();
    }

    /** Размер файла на диске, если он есть. */
    public static long localSize(AttachmentInfo a) {
        try {
            return a.downloaded() ? new File(a.path).length() : 0;
        } catch (Throwable e) {
            return 0;
        }
    }
}
