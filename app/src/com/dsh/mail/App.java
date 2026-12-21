package com.dsh.mail;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Bundle;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Date;

/**
 * Перехват падений: стек пишется в файл, а при следующем запуске
 * копируется в буфер обмена и показывается тост — так отчёт можно
 * просто прислать, не подключая телефон к компьютеру.
 */
public class App extends Application {

    private static Context appContext;
    private static final String CRASH_FILE = "last_crash.txt";
    private static final String CRASH_SEEN = "last_crash_seen.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        appContext = this;
        L.init(this);
        migrateReceiptSettings();
        installHandler();
        // Поднимаем живое IMAP-соединение при старте любого экрана. Дальше оно
        // живёт, пока жив процесс приложения, даже если экран свернули: после
        // убийства процесса остаётся только плановая проверка по настройке.
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { LiveSync.acquire(a); }
            @Override public void onActivityResumed(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) { LiveSync.release(); }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
        // Чистим старые сырые групповые конверты, попавшие в базу до 6.8.
        // Делаем это в фоне, чтобы не тормозить запуск.
        new Thread(() -> {
            try {
                Db db = new Db(App.this);
                db.sanitizeProtocolBodies();
                db.purgeLeftGroupChats();
            } catch (Throwable ignored) {
            }
        }).start();
    }

    /** До 7.5 отчёты о доставке и прочтении включались раздельно; теперь один переключатель. */
    private void migrateReceiptSettings() {
        try {
            SharedPreferences sp = getSharedPreferences("ui", MODE_PRIVATE);
            if (sp.contains("receipts")) return;
            boolean delivery = sp.getBoolean("delivery_receipts", true);
            boolean read = sp.getBoolean("read_receipts", true);
            sp.edit().putBoolean("receipts", delivery && read).apply();
        } catch (Throwable ignored) {
        }
    }

    private void installHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                String text = buildReport(thread, error);
                FileOutputStream fos = new FileOutputStream(new File(getFilesDir(), CRASH_FILE));
                try {
                    fos.write(text.getBytes("UTF-8"));
                } finally {
                    fos.close();
                }
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    private static String buildReport(Thread thread, Throwable error) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("DevMail crash at " + new Date());
        pw.println("thread: " + thread.getName());
        pw.println("version: " + version());
        error.printStackTrace(pw);
        Throwable cause = error.getCause();
        int depth = 0;
        while (cause != null && depth < 3) {
            pw.println("--- cause ---");
            cause.printStackTrace(pw);
            cause = cause.getCause();
            depth++;
        }
        pw.flush();
        String text = sw.toString();
        return text.length() > 20000 ? text.substring(0, 20000) : text;
    }

    public static String version() {
        Context c = appContext;
        if (c != null) {
            try {
                PackageInfo pi = c.getPackageManager()
                        .getPackageInfo(c.getPackageName(), 0);
                if (pi != null && pi.versionName != null) return pi.versionName;
            } catch (Throwable ignored) {
            }
        }
        return "6.8";
    }

    /** Отчёт о прошлом падении, если он ещё не показан. */
    public static String pendingCrash(Context c) {
        try {
            File crash = new File(c.getFilesDir(), CRASH_FILE);
            if (!crash.exists()) return null;
            String text = read(crash);
            String seen = read(new File(c.getFilesDir(), CRASH_SEEN));
            if (text.trim().length() == 0 || text.equals(seen)) return null;
            return text;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Помечает отчёт показанным, чтобы диалог не всплывал каждый раз. */
    public static void markCrashSeen(Context c, String text) {
        try {
            FileOutputStream fos = new FileOutputStream(new File(c.getFilesDir(), CRASH_SEEN));
            try {
                fos.write(text.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String read(File f) {
        if (!f.exists()) return "";
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[(int) f.length()];
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return "";
        }
    }
}
