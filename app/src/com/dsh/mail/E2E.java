package com.dsh.mail;

import android.graphics.Bitmap;
import android.net.Uri;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Сквозное шифрование переписки с отдельным контактом.
 *
 * Схема — AES-256-GCM на общем с собеседником ключе:
 *   * ключ 32 случайных байта (SecureRandom), хранится в привязке к чату;
 *   * на каждое письмо случайный IV 12 байт, тег 128 бит;
 *   * в письмо уходит base64url(IV || ciphertext || tag) между двумя
 *     метками-разделителями (BEGIN/END или случайными — см. ниже).
 *
 * В режиме без маскировки блок обрамляется классическими видимыми
 * строками {@code -----BEGIN DEVMAIL MESSAGE-----} и
 * {@code -----END DEVMAIL MESSAGE-----}; так письмо можно разобрать на ПК.
 * Если включена маскировка заголовков, для каждого диалога генерируются две
 * случайные метки (48 символов base64url, например {@code ~Xk3…9pQ~}),
 * которые запоминаются в базе у обоих собеседников. Тогда снаружи виден
 * только поток случайных символов, без слова BEGIN. Метки приходят вместе
 * с ключом в ссылке-приглашении и QR-коде; в интерфейсе мессенджера они
 * вырезаются.
 *
 * Ключ передаётся собеседнику по QR-коду или ссылке-приглашению
 * devmail://invite?email=...&key=...&mb=...&me=...
 *
 * Это симметричная схема «как в Telegram secret chat»: пара ключей не нужна,
 * оба участника используют один и тот же ключ, который один из них сгенерировал.
 * Совместимость: письма старых версий (3.20 и раньше) с фиксированными
 * маркерами -----BEGIN/END DEVMAIL MESSAGE----- по-прежнему читаются.
 */
public final class E2E {

    public static final String BEGIN = "-----BEGIN DEVMAIL MESSAGE-----";
    public static final String END = "-----END DEVMAIL MESSAGE-----";
    public static final String SCHEME = "devmail";
    public static final String HOST = "invite";
    /** Короткая ссылка быстрого сопряжения: devmail://q?e=...&k=... */
    public static final String QUICK_HOST = "q";

    /** Длина случайной метки в символах base64url. */
    public static final int MARKER_LEN = 48;
    private static final int MARKER_BYTES = 36;
    private static final Pattern MARKER_LINE =
            Pattern.compile("(?m)^~([A-Za-z0-9_-]{12,64})~[ \\t]*$");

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

    /** Новая случайная метка-разделитель (48 символов base64url). */
    public static String newMarker() {
        while (true) {
            byte[] r = new byte[MARKER_BYTES];
            new SecureRandom().nextBytes(r);
            String s = base64(r);
            if (s.length() == MARKER_LEN) return s;
        }
    }

    public static boolean isValidMarkers(String mb, String me) {
        if (mb == null || me == null) return false;
        String a = mb.trim();
        String b = me.trim();
        return a.length() >= 12 && a.length() <= 64
                && b.length() >= 12 && b.length() <= 64 && !a.equals(b);
    }

    /** Пара согласованных меток — начало и конец блока. */
    public static String[] newMarkers() {
        String a = newMarker();
        String b = newMarker();
        while (b.equals(a)) b = newMarker();
        return new String[]{a, b};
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

    /** Найденный в тексте зашифрованный блок. */
    public static final class Block {
        public final String beginToken;
        public final String endToken;
        public final String payload;

        Block(String beginToken, String endToken, String payload) {
            this.beginToken = beginToken;
            this.endToken = endToken;
            this.payload = payload;
        }
    }

    private static String line(String token) {
        return "~" + token + "~";
    }

    /**
     * Ищет зашифрованный блок: сначала по известным меткам диалога, потом по
     * любой паре случайных меток (если собеседник сгенерировал их сам),
     * в конце — по старым фиксированным маркерам 3.20 и раньше.
     */
    public static Block findBlock(String body, String mb, String me) {
        if (body == null || body.length() == 0) return null;
        String b = mb == null ? "" : mb.trim();
        String e = me == null ? "" : me.trim();
        if (b.length() >= 12 && e.length() >= 12) {
            int from = body.indexOf(line(b));
            if (from >= 0) {
                int to = body.indexOf(line(e), from + b.length() + 2);
                if (to > from) {
                    return new Block(b, e,
                            body.substring(from + b.length() + 2, to));
                }
            }
        }
        Matcher m = MARKER_LINE.matcher(body);
        String first = null;
        int firstEnd = -1;
        while (m.find()) {
            String tok = m.group(1);
            if (first == null) {
                first = tok;
                firstEnd = m.end();
                continue;
            }
            if (tok.equals(first)) continue;
            return new Block(first, tok, body.substring(firstEnd, m.start()));
        }
        int from = body.indexOf(BEGIN);
        if (from >= 0) {
            int to = body.indexOf(END, from + BEGIN.length());
            if (to > from) {
                return new Block(null, null,
                        body.substring(from + BEGIN.length(), to));
            }
        }
        return null;
    }

    /** Есть ли в тексте зашифрованный блок (по любому из форматов). */
    public static boolean looksEncrypted(String body) {
        return findBlock(body, null, null) != null;
    }

    /** Убирает метки и фиксированные маркеры из текста для показа в интерфейсе. */
    public static String stripBlocks(String text) {
        if (text == null) return null;
        String s = MARKER_LINE.matcher(text).replaceAll("");
        s = s.replace(BEGIN, "").replace(END, "");
        return s;
    }

    /**
     * Шифрует произвольные байты: IV (12) || ciphertext || tag (16).
     * Нужно маскировке, которой важна не base64, а сами байты.
     */
    public static byte[] encryptBytes(String key, byte[] plain) {
        byte[] k = decodeKey(key);
        if (k == null || plain == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain);
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            return all;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Расшифровывает байты из {@link #encryptBytes}; null — ключ не тот или блок битый. */
    public static String decryptBytes(String key, byte[] all) {
        byte[] k = decodeKey(key);
        if (k == null || all == null || all.length < IV_LEN + 16) return null;
        try {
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

    /** Шифрует текст и заворачивает в случайные метки диалога. */
    public static String encryptBlock(String key, String plain, String mb, String me) {
        byte[] all = encryptBytes(key, plain == null ? null
                : plain.getBytes(StandardCharsets.UTF_8));
        if (all == null) return null;
        try {
            String payload = base64(all);
            String b = mb == null ? "" : mb.trim();
            String e = me == null ? "" : me.trim();
            if (b.length() < 12 || e.length() < 12) {
                return BEGIN + "\n" + payload + "\n" + END;
            }
            StringBuilder sb = new StringBuilder(payload.length() + 128);
            sb.append(line(b)).append('\n');
            for (int i = 0; i < payload.length(); i += 64) {
                sb.append(payload, i, Math.min(payload.length(), i + 64)).append('\n');
            }
            sb.append(line(e));
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Шифрует старым форматом (для совместимости со старыми версиями). */
    public static String encryptBlock(String key, String plain) {
        return encryptBlock(key, plain, null, null);
    }

    /**
     * Ключевой хеш первой строки сообщения. Нужен только для привязки
     * старых реакций, когда сервер переписал Message-ID. Ключ деривируется
     * отдельно от AES-ключа (доменное разделение), сам текст не передаётся.
     */
    public static String lineDigest(String key, String line) {
        byte[] k = decodeKey(key);
        if (k == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update("DevMail reaction line\u0000".getBytes(StandardCharsets.UTF_8));
            byte[] hk = md.digest(k);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hk, "HmacSHA256"));
            byte[] out = mac.doFinal((line == null ? "" : line).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Достаёт из письма блок и расшифровывает. null — ключ не тот, блок битый
     * или письмо не зашифровано.
     */
    public static String decryptBlock(String key, String body, String mb, String me) {
        byte[] k = decodeKey(key);
        if (k == null || body == null) return null;
        Block bl = findBlock(body, mb, me);
        if (bl == null) return null;
        String payload = bl.payload.replaceAll("\\s+", "");
        if (payload.length() == 0) return null;
        try {
            byte[] all = android.util.Base64.decode(payload,
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
            if (all == null || all.length < IV_LEN + 16) return null;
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

    /** Расшифровка с автоопределением формата (старый/новый, любые метки). */
    public static String decryptBlock(String key, String body) {
        return decryptBlock(key, body, null, null);
    }

    /** Ссылка-приглашение: другой человек открывает её и получает наш ключ и метки. */
    public static String inviteUri(String email, String key, String mb, String me) {
        StringBuilder sb = new StringBuilder(160);
        sb.append(SCHEME).append("://").append(HOST)
                .append("?email=").append(Uri.encode(email == null ? "" : email.trim()))
                .append("&key=").append(key == null ? "" : key.trim());
        String b = mb == null ? "" : mb.trim();
        String e = me == null ? "" : me.trim();
        if (b.length() >= 12 && e.length() >= 12) {
            sb.append("&mb=").append(Uri.encode(b)).append("&me=").append(Uri.encode(e));
        }
        return sb.toString();
    }

    /**
     * Ссылка-приглашение с маскировкой: mask — режим (1…5 — слова/HTML,
     * 6 — только метки), seed — ключ перемешивания словарей. Без них
     * собеседник прочитает только обычные (base64-в-метках) письма.
     */
    public static String inviteUri(String email, String key, String mb, String me,
                                   int mask, String seed) {
        String base = inviteUri(email, key, mb, me);
        if (mask < 1 || mask > Mask.IDS.length || !Mask.validSeed(seed)) return base;
        return base + "&mask=" + mask + "&seed=" + seed.trim();
    }

    /** Ссылка без случайных меток (старый формат, для совместимости). */
    public static String inviteUri(String email, String key) {
        return inviteUri(email, key, null, null);
    }

    /**
     * Короткая ссылка быстрого сопряжения. Ключ в ней — только транспортный:
     * получатель по нему присылает свой постоянный ключ диалога.
     */
    public static String quickInviteUri(String email, String key) {
        return SCHEME + "://" + QUICK_HOST
                + "?e=" + Uri.encode(email == null ? "" : email.trim())
                + "&k=" + (key == null ? "" : key.trim());
    }

    /** Короткая ссылка быстрого сопряжения (хост q/quick). */
    public static boolean isQuickInvite(String raw) {
        if (raw == null) return false;
        String s = raw.toLowerCase(java.util.Locale.ROOT);
        int at = s.indexOf(SCHEME + "://");
        if (at < 0) at = s.indexOf("qmail://");
        if (at < 0) return false;
        int begin = s.indexOf("://", at) + 3;
        int q = s.indexOf('?', begin);
        if (q < 0) q = s.indexOf('#', begin);
        if (q < 0) return false;
        String host = s.substring(begin, q);
        return host.equals("q") || host.equals("quick") || host.endsWith("/q")
                || host.endsWith("/quick");
    }

    /**
     * Разбирает ссылку-приглашение из любого текста (сообщение, буфер обмена,
     * результат сканирования QR). Возвращает {email, key, mb, me} или null;
     * mb/me равны null, если приглашение старое (без случайных меток).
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
        boolean quick = isQuickInvite(s);
        String email = null;
        String key = null;
        String mb = null;
        String me = null;
        String maskRaw = null;
        String seed = null;
        String quickFlag = null;
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String n = part.substring(0, eq).trim();
            String v = Uri.decode(part.substring(eq + 1).trim());
            if ("email".equals(n) || "e".equals(n)) email = v == null ? null : v.trim();
            else if ("key".equals(n) || "k".equals(n)) key = v == null ? null : v.trim();
            else if ("mb".equals(n) || "b".equals(n)) mb = v == null ? null : v.trim();
            else if ("me".equals(n) || "m".equals(n)) me = v == null ? null : v.trim();
            else if ("mask".equals(n)) maskRaw = v == null ? null : v.trim();
            else if ("seed".equals(n)) seed = v == null ? null : v.trim();
            else if ("q".equals(n)) quickFlag = v == null ? null : v.trim();
        }
        if (email == null || email.indexOf('@') <= 0) return null;
        if (!validKey(key)) return null;
        if (mb != null && (mb.length() < 12 || mb.length() > 64)) mb = null;
        if (me != null && (me.length() < 12 || me.length() > 64)) me = null;
        if (mb == null || me == null || mb.equals(me)) {
            mb = null;
            me = null;
        }
        int mask = 0;
        try {
            mask = Integer.parseInt(maskRaw == null ? "" : maskRaw);
        } catch (Exception ignored) {
        }
        if (mask < 1 || mask > Mask.IDS.length || !Mask.validSeed(seed)) {
            mask = 0;
            seed = null;
        }
        // {email, key, mb, me, mask, seed, quick} — первые шесть полей те же.
        return new String[]{email, key, mb, me, String.valueOf(mask), seed,
                quick || "1".equals(quickFlag) ? "1" : "0"};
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
