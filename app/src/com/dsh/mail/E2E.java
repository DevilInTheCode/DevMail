package com.dsh.mail;

import android.graphics.Bitmap;
import android.net.Uri;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Сквозное шифрование переписки с отдельным контактом.
 *
 * Схема — AES-256-GCM на общем с собеседником ключе:
 *   * ключ 32 случайных байта (SecureRandom), хранится в привязке к чату;
 *   * на каждое письмо случайный IV 12 байт, тег 128 бит;
 *   * в письмо уходит base64(IV || ciphertext || tag) между маркерами.
 * Ключ передаётся собеседнику по QR-коду или ссылке-приглашению
 * devmail://invite?email=...&key=...
 *
 * Это симметричная схема «как в Telegram secret chat»: пара ключей не нужна,
 * оба участника используют один и тот же ключ, который один из них сгенерировал.
 */
public final class E2E {

    public static final String BEGIN = "-----BEGIN DEVMAIL MESSAGE-----";
    public static final String END = "-----END DEVMAIL MESSAGE-----";
    public static final String SCHEME = "devmail";
    public static final String HOST = "invite";

    private static final int KEY_LEN = 32;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private E2E() {
    }

    /** Новый случайный ключ в base64url без выравнивания (43 символа). */
    public static String newKey() {
        byte[] k = new byte[KEY_LEN];
        new SecureRandom().nextBytes(k);
        return base64(k);
    }

    /** Сырые 32 байта ключа или null. */
    public static byte[] rawKey(String key) {
        return decodeKey(key);
    }

    public static boolean validKey(String key) {
        return decodeKey(key) != null;
    }

    private static byte[] decodeKey(String key) {
        if (key == null) return null;
        try {
            byte[] b = android.util.Base64.decode(key.trim(),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
            return b != null && b.length == KEY_LEN ? b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String base64(byte[] b) {
        return android.util.Base64.encodeToString(b,
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                        | android.util.Base64.NO_PADDING);
    }

    /** Шифрует текст и заворачивает в маркеры. null — если ключ/текст не годятся. */
    public static String encryptBlock(String key, String plain) {
        byte[] k = decodeKey(key);
        if (k == null || plain == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return BEGIN + "\n" + base64(all) + "\n" + END;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean looksEncrypted(String body) {
        if (body == null) return false;
        return body.indexOf(BEGIN) >= 0 && body.indexOf(END) > 0;
    }

    /**
     * Достаёт из письма блок и расшифровывает. null — ключ не тот, блок битый
     * или письмо не зашифровано.
     */
    public static String decryptBlock(String key, String body) {
        byte[] k = decodeKey(key);
        if (k == null || body == null) return null;
        int from = body.indexOf(BEGIN);
        int to = body.indexOf(END, from + 1);
        if (from < 0 || to < 0) return null;
        String payload = body.substring(from + BEGIN.length(), to);
        payload = payload.replaceAll("\\s+", "");
        if (payload.length() == 0) return null;
        try {
            byte[] all = android.util.Base64.decode(payload,
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
            if (all == null || all.length <= IV_LEN) return null;
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] pt = c.doFinal(all, IV_LEN, all.length - IV_LEN);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Ссылка-приглашение: другой человек открывает её и получает наш ключ. */
    public static String inviteUri(String email, String key) {
        return SCHEME + "://" + HOST + "?email=" + Uri.encode(email == null ? "" : email.trim())
                + "&key=" + (key == null ? "" : key.trim());
    }

    /**
     * Разбирает ссылку-приглашение из любого текста (сообщение, буфер обмена,
     * результат сканирования QR). Возвращает {email, key} или null.
     */
    public static String[] parseInvite(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        int at = s.indexOf(SCHEME + "://");
        if (at < 0) at = s.indexOf("qmail://");
        if (at >= 0) s = s.substring(at);
        int q = s.indexOf('?');
        if (q < 0) q = s.indexOf('#');
        if (q < 0) return null;
        String query = s.substring(q + 1);
        int end = query.indexOf('\n');
        if (end >= 0) query = query.substring(0, end);
        String email = null;
        String key = null;
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String n = part.substring(0, eq).trim();
            String v = Uri.decode(part.substring(eq + 1).trim());
            if ("email".equals(n)) email = v == null ? null : v.trim();
            else if ("key".equals(n)) key = v == null ? null : v.trim();
        }
        if (email == null || email.indexOf('@') <= 0) return null;
        if (!validKey(key)) return null;
        return new String[]{email, key};
    }

    /** QR-код со ссылкой-приглашением (чёрное на белом, чтобы читалось любым сканером). */
    public static Bitmap qr(String text, int size) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<EncodeHintType, Object>();
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 2);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int w = m.getWidth();
            int h = m.getHeight();
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    px[y * w + x] = m.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            return null;
        }
    }
}
