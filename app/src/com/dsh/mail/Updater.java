package com.dsh.mail;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Проверка новой версии на GitHub.
 *
 * Спрашиваем releases/latest у репозитория DevMail, сравниваем tag_name
 * («4.3») с версией приложения. Если новее — предлагаем скачать APK
 * с той же страницы релиза. При запуске проверка тихая и не чаще раза
 * в 12 часов, из настроек — по кнопке и с сообщением, если всё свежее.
 */
final class Updater {

    private static final String API =
            "https://api.github.com/repos/DevilInTheCode/DevMail/releases/latest";
    private static final String PREFS = "updates";
    private static final long CHECK_EVERY_MS = 12L * 60 * 60 * 1000;
    private static final long OFFER_EVERY_MS = 24L * 60 * 60 * 1000;

    private static volatile boolean busy;

    private Updater() {
    }

    /** Версия приложения без номера сборки: «54/4.2» → «4.2». */
    static String currentVersion() {
        String raw = App.version();
        int slash = raw.indexOf('/');
        return slash >= 0 ? raw.substring(slash + 1) : raw;
    }

    /** Тихая проверка при запуске (не чаще раза в 12 часов). */
    static void checkOnLaunch(Activity act) {
        SharedPreferences p = act.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        long last = p.getLong("checked", 0);
        if (System.currentTimeMillis() - last < CHECK_EVERY_MS) return;
        check(act, true);
    }

    /** Ручная или тихая проверка. */
    static void check(final Activity act, final boolean silent) {
        if (busy) {
            if (!silent) Toast.makeText(act, L.t("Проверяю обновления…"), Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        if (!silent) Toast.makeText(act, L.t("Проверяю обновления…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String version = null;
            String apkUrl = null;
            String pageUrl = null;
            String notes = "";
            String error = null;
            try {
                JSONObject json = new JSONObject(fetch(API));
                version = json.optString("tag_name", "").trim();
                pageUrl = json.optString("html_url", "").trim();
                notes = json.optString("body", "");
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        String name = a.optString("name", "");
                        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url", "");
                            break;
                        }
                    }
                }
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            final String fVersion = version;
            final String fApk = apkUrl;
            final String fPage = pageUrl;
            final String fNotes = notes;
            final String fError = error;
            act.runOnUiThread(() -> {
                busy = false;
                if (act.isFinishing()) return;
                act.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                        .putLong("checked", System.currentTimeMillis()).apply();
                if (fError != null) {
                    if (!silent) {
                        Toast.makeText(act, L.t("Не удалось проверить обновления: ") + fError,
                                Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                if (!isNewer(fVersion, currentVersion())) {
                    if (!silent) {
                        Toast.makeText(act, L.t("У вас последняя версия ") + currentVersion(),
                                Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                SharedPreferences p = act.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
                if (silent) {
                    String offered = p.getString("offered", "");
                    long when = p.getLong("offered_at", 0);
                    if (fVersion.equals(offered)
                            && System.currentTimeMillis() - when < OFFER_EVERY_MS) return;
                }
                p.edit().putString("offered", fVersion)
                        .putLong("offered_at", System.currentTimeMillis()).apply();
                show(act, fVersion, fApk == null ? fPage : fApk, fNotes);
            });
        }, "update-check").start();
    }

    private static void show(final Activity act, String version, final String url, String notes) {
        StringBuilder msg = new StringBuilder();
        msg.append(L.t("Текущая версия: ")).append(currentVersion())
                .append('\n').append(L.t("Новая версия: ")).append(version);
        String body = notes == null ? "" : notes.trim();
        if (body.length() > 0) {
            if (body.length() > 700) body = body.substring(0, 700) + "…";
            msg.append("\n\n").append(body);
        }
        msg.append("\n\n").append(L.t("Установить поверх — переписка и настройки сохранятся."));
        new AlertDialog.Builder(act)
                .setTitle(L.t("Доступно обновление"))
                .setMessage(msg.toString())
                .setPositiveButton(L.t("Скачать"), (d, w) -> {
                    try {
                        act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        Ui.copy(act, url);
                        Toast.makeText(act, L.t("Ссылка скопирована"), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(L.t("Позже"), null)
                .show();
    }

    /** Сравнение «4.10» > «4.9» по числовым частям. */
    static boolean isNewer(String remote, String local) {
        if (remote == null || remote.trim().length() == 0) return false;
        int[] r = parts(remote);
        int[] l = parts(local);
        int n = Math.max(r.length, l.length);
        for (int i = 0; i < n; i++) {
            int a = i < r.length ? r[i] : 0;
            int b = i < l.length ? l[i] : 0;
            if (a != b) return a > b;
        }
        return false;
    }

    private static int[] parts(String v) {
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        String[] bits = s.split("[^0-9]+");
        int count = 0;
        for (String b : bits) if (b.length() > 0) count++;
        int[] out = new int[count];
        int k = 0;
        for (String b : bits) {
            if (b.length() == 0) continue;
            try {
                out[k++] = Integer.parseInt(b);
            } catch (Exception e) {
                out[k++] = 0;
            }
        }
        return out;
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "DevMail/" + currentVersion());
            c.setRequestProperty("Accept", "application/vnd.github+json");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }
}
