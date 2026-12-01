package com.dsh.mail;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Сохранение вложений в общую папку «Загрузки»:
 * Downloads/DevMail/&lt;адрес собеседника&gt;/&lt;имя файла&gt;.
 *
 * Android 10+ пишет через MediaStore (без разрешений, папка видна в «Загрузках»
 * и файловых менеджерах). Android 8–9 пишет напрямую во внешнюю память —
 * там нужно разрешение WRITE_EXTERNAL_STORAGE, его спрашивает ChatActivity.
 */
public final class DownloadSaver {

    private DownloadSaver() {
    }

    /** На Android 8–9 нужно разрешение на запись в общую память. */
    public static boolean needsStoragePermission() {
        return Build.VERSION.SDK_INT < 29;
    }

    /** Папка в том виде, как её увидит пользователь. */
    public static String displayFolder(String peerEmail) {
        return SavePath.displayFolder(peerEmail);
    }

    /**
     * Копирует файл в загрузки. Возвращает путь для показа пользователю.
     * Бросает исключение, если сохранить не удалось.
     */
    public static String save(Context ctx, String peerEmail, File src, String displayName)
            throws Exception {
        if (src == null || !src.isFile()) throw new IOException("no source file");
        String name = SavePath.fileName(displayName, src.getName());
        String folder = SavePath.peerFolder(peerEmail);
        if (Build.VERSION.SDK_INT >= 29) {
            return saveViaMediaStore(ctx, folder, name, src);
        }
        return saveLegacy(ctx, folder, name, src);
    }

    private static String saveViaMediaStore(Context ctx, String folder, String name, File src)
            throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime(name));
        v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + SavePath.ROOT + "/" + folder);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri item = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (item == null) throw new IOException("insert failed");
        try {
            OutputStream out = cr.openOutputStream(item);
            if (out == null) throw new IOException("open failed");
            try {
                copy(src, out);
            } finally {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(item, done, null, null);
        } catch (Exception e) {
            try {
                cr.delete(item, null, null);
            } catch (Exception ignored) {
            }
            throw e;
        }
        return "Downloads/" + SavePath.ROOT + "/" + folder + "/" + name;
    }

    private static String saveLegacy(Context ctx, String folder, String name, File src)
            throws Exception {
        File base = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File dir = new File(base, SavePath.ROOT + "/" + folder);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("mkdir failed");
        File dst = unique(dir, name);
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(dst);
            copy(in, out);
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
        }
        try {
            MediaScannerConnection.scanFile(ctx,
                    new String[]{dst.getAbsolutePath()}, null, null);
        } catch (Exception ignored) {
        }
        return "Downloads/" + SavePath.ROOT + "/" + folder + "/" + dst.getName();
    }

    /** Свободное имя в папке: file.txt, file (2).txt, file (3).txt … */
    private static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 12) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 2; i < 1000; i++) {
            File c = new File(dir, base + " (" + i + ")" + ext);
            if (!c.exists()) return c;
        }
        return new File(dir, System.currentTimeMillis() + "_" + name);
    }

    private static String mime(String name) {
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot + 1 < name.length()) {
            String ext = name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
            try {
                String m = android.webkit.MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(ext);
                if (m != null && m.length() > 0) return m;
            } catch (Exception ignored) {
            }
        }
        return "application/octet-stream";
    }

    private static void copy(File src, OutputStream out) throws IOException {
        FileInputStream in = new FileInputStream(src);
        try {
            copy(in, out);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }
}
