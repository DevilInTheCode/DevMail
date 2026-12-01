package com.dsh.mail;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Аватарки по адресу почты из Gravatar (сервис отдаёт картинку для md5-хеша e-mail).
 * Ручная картинка контакта всегда важнее: если она сохранена, Gravatar не трогаем.
 * Скачанное лежит отдельно от ручных аватарок, 404 запоминаем на неделю.
 */
public final class Gravatar {

    private static final long MISS_TTL = 7L * 24 * 3600 * 1000;
    private static final Set<String> INFLIGHT =
            Collections.synchronizedSet(new HashSet<String>());
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private Gravatar() {
    }

    public static boolean enabled(Context c) {
        return c.getSharedPreferences("devmail", Context.MODE_PRIVATE)
                .getBoolean("gravatar_on", true);
    }

    public static void setEnabled(Context c, boolean on) {
        SharedPreferences p = c.getSharedPreferences("devmail", Context.MODE_PRIVATE);
        p.edit().putBoolean("gravatar_on", on).apply();
        if (!on) clear(c);
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "gravatar");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File cacheFile(Context c, String email) {
        return new File(dir(c), md5(email) + ".img");
    }

    private static File missFile(Context c, String email) {
        return new File(dir(c), md5(email) + ".none");
    }

    /** Убирает скачанные аватарки (ручные фото контактов не затрагивает). */
    public static void clear(Context c) {
        File d = new File(c.getFilesDir(), "gravatar");
        File[] files = d.listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        Avatars.clearMemory();
    }

    /** Качает недостающие аватарки в фоне; onNew — обновить список после загрузки. */
    public static void ensure(final Context activityContext, final List<String> emails,
                              final Runnable onNew) {
        if (activityContext == null || emails == null || emails.isEmpty()) return;
        if (!enabled(activityContext)) return;
        final Context ctx = activityContext.getApplicationContext();
        new Thread(() -> {
            boolean any = false;
            for (String email : emails) {
                if (email == null) continue;
                final String key = email.trim().toLowerCase();
                if (key.length() == 0 || INFLIGHT.contains(key)) continue;
                if (Avatars.has(ctx, key)) continue;
                File cached = cacheFile(ctx, key);
                if (cached.exists() && cached.length() > 0) continue;
                File miss = missFile(ctx, key);
                if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < MISS_TTL) {
                    continue;
                }
                INFLIGHT.add(key);
                try {
                    if (fetch(ctx, key)) any = true;
                } catch (Throwable ignored) {
                } finally {
                    INFLIGHT.remove(key);
                }
            }
            if (any) {
                Avatars.clearMemory();
                if (onNew != null) UI.post(onNew);
            }
        }, "gravatar").start();
    }

    private static boolean fetch(Context c, String email) throws Exception {
        HttpURLConnection con = null;
        try {
            URL url = new URL("https://www.gravatar.com/avatar/" + md5(email) + "?d=404&s=256");
            con = (HttpURLConnection) url.openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(8000);
            con.setInstanceFollowRedirects(true);
            con.setRequestProperty("User-Agent", "DevMail/" + App.version());
            int code = con.getResponseCode();
            if (code == 404) {
                File miss = missFile(c, email);
                //noinspection ResultOfMethodCallIgnored
                miss.createNewFile();
                return false;
            }
            if (code != 200) return false;
            InputStream in = con.getInputStream();
            Bitmap bm = BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return false;
            int side = Math.min(bm.getWidth(), bm.getHeight());
            if (side > 256) {
                Bitmap scaled = Bitmap.createBitmap(bm,
                        (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2, side, side);
                if (scaled != bm) bm.recycle();
                bm = Bitmap.createScaledBitmap(scaled, 256, 256, true);
                if (bm != scaled) scaled.recycle();
            }
            File out = cacheFile(c, email);
            FileOutputStream fos = new FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.PNG, 90, fos);
            fos.flush();
            fos.close();
            bm.recycle();
            File miss = missFile(c, email);
            if (miss.exists()) {
                //noinspection ResultOfMethodCallIgnored
                miss.delete();
            }
            return out.length() > 0;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] raw = md.digest((s == null ? "" : s.trim().toLowerCase()).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                int v = b & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s == null ? 0 : s.hashCode());
        }
    }
}
