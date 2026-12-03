package com.dsh.mail;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Шифрованные вложения: файл упаковывается в контейнер {@code file_<uuid>.txt}.
 *
 * Внутри (после расшифровки) лежит:
 * <pre>
 *   [длина имени: 2 байта big-endian] [имя в UTF-8] [байты файла]
 * </pre>
 * На провод уходит: {@code [IV 12 байт] [AES-GCM(поток)] [тег 16 байт]}.
 * Имя и тип файла серверу не видны, MIME контейнера — application/octet-stream.
 *
 * Всё читается/пишется потоками по 8 КБ: файлы до 18 МБ не поднимают в память
 * целиком и не роняют приложение с OutOfMemoryError.
 */
public final class E2EAttach {

    /**
     * Контейнер выглядит как обычный текстовый файл: Mail.ru вырезает .bin и
     * .dat, а .txt пропускает. Внутри всё равно шифротекст, просто с «безобидным»
     * именем и типом.
     */
    public static final String EXT = ".txt";
    /** Настоящий MIME контейнера (только для письма; после расшифровки ставим свой). */
    public static final String CONTAINER_MIME = "text/plain";
    /** Старые письма до 4.9 пришли с .dat и .bin — их тоже надо узнавать. */
    private static final java.util.regex.Pattern CONTAINER_NAME =
            java.util.regex.Pattern.compile("^file_[0-9a-f]{32}\\.(txt|dat|bin)$",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Наш ли это шифрованный контейнер (новый или старый), а не обычный .txt. */
    public static boolean isContainer(String name) {
        return name != null && CONTAINER_NAME.matcher(name.trim()).matches();
    }
    public static final String MIME = "application/octet-stream";
    /** Больше этого имени в контейнере не бывает; защита от битых заголовков. */
    private static final int MAX_NAME = 4096;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final int BUF = 8192;

    /** Потолок исходного файла, который мы готовы шифровать (18 МБ по заданию). */
    public static final long MAX_RAW = 18L * 1024L * 1024L;

    private E2EAttach() {
    }

    public static final class Result {
        public final String name;
        public final File file;

        Result(String name, File file) {
            this.name = name;
            this.file = file;
        }
    }

    /** Имя контейнера, которое видит почтовый сервер: file_<uuid>.txt. */
    public static String containerName() {
        return "file_" + UUID.randomUUID().toString().replace("-", "") + EXT;
    }

    /** Чистит имя от каталогов, управляющих символов и слишком длинных хвостов. */
    public static String safeName(String raw) {
        String n = raw == null ? "" : raw.trim();
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.replaceAll("[\\x00-\\x1f\\x7f]", "").trim();
        if (n.length() == 0) n = "file";
        while (n.getBytes(StandardCharsets.UTF_8).length > 200 && n.length() > 1) {
            n = n.substring(0, n.length() - 1);
        }
        n = n.replace(':', '_').replace('|', '_').replace('?', '_').replace('*', '_')
                .replace('<', '_').replace('>', '_').replace('"', '_');
        return n.length() == 0 ? "file" : n;
    }

    /** MIME по расширению восстановленного имени. */
    public static String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        if (dot <= 0 || dot == n.length() - 1) return MIME;
        String ext = n.substring(dot + 1);
        String t = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return t == null || t.length() == 0 ? MIME : t;
    }

    /**
     * Зашифровывает файл в контейнер. Ключ — строка base64url из {@link E2E}.
     * Возвращает контейнер или бросает исключение (нет места, нет ключа, IO).
     */
    public static File seal(File src, File dst, String key, String origName) throws Exception {
        byte[] k = E2E.rawKey(key);
        if (k == null) throw new Exception(L.t("нет ключа шифрования"));
        if (src == null || !src.exists()) throw new Exception(L.t("файл не найден"));
        byte[] iv = new byte[IV_LEN];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(TAG_BITS, iv));

        byte[] name = safeName(origName).getBytes(StandardCharsets.UTF_8);
        if (name.length > MAX_NAME) {
            byte[] cut = new byte[MAX_NAME];
            System.arraycopy(name, 0, cut, 0, MAX_NAME);
            name = cut;
        }
        byte[] header = new byte[2 + name.length];
        header[0] = (byte) ((name.length >> 8) & 0xFF);
        header[1] = (byte) (name.length & 0xFF);
        System.arraycopy(name, 0, header, 2, name.length);

        InputStream in = null;
        OutputStream os = null;
        try {
            in = new BufferedInputStream(new FileInputStream(src), BUF);
            os = new BufferedOutputStream(new FileOutputStream(dst), BUF);
            os.write(iv);
            byte[] out = c.update(header);
            if (out != null) os.write(out);
            byte[] buf = new byte[BUF];
            int n;
            while ((n = in.read(buf)) > 0) {
                out = c.update(buf, 0, n);
                if (out != null && out.length > 0) os.write(out);
            }
            out = c.doFinal();
            if (out != null && out.length > 0) os.write(out);
            os.flush();
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            try {
                if (os != null) os.close();
            } catch (Exception ignored) {
            }
        }
        // Проверка, что тег записался (GCM всегда даёт 16 байт тега).
        if (dst.length() <= IV_LEN + 16) throw new Exception(L.t("пустой файл"));
        return dst;
    }

    /**
     * Расшифровывает контейнер в отдельный файл с восстановленным именем.
     * null — если это не наш контейнер, ключ не тот или файл повреждён
     * (тег GCM не сошёлся). В этом случае вызывающий показывает файл как .txt.
     *
     * @param dstDir каталог, куда положить расшифрованные байты
     */
    public static Result open(File container, File dstDir, String key) {
        byte[] k = E2E.rawKey(key);
        if (k == null || container == null || !container.exists()) return null;
        File payload = new File(dstDir, "pl_" + UUID.randomUUID().toString().replace("-", "") + ".tmp");
        InputStream in = null;
        OutputStream os = null;
        boolean ok = false;
        String name = null;
        try {
            in = new BufferedInputStream(new FileInputStream(container), BUF);
            byte[] iv = new byte[IV_LEN];
            int got = 0;
            while (got < IV_LEN) {
                int n = in.read(iv, got, IV_LEN - got);
                if (n <= 0) throw new Exception("short container");
                got += n;
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            os = new BufferedOutputStream(new FileOutputStream(payload), BUF);

            Sink sink = new Sink(os);
            byte[] buf = new byte[BUF];
            int n;
            while ((n = in.read(buf)) > 0) {
                byte[] out = c.update(buf, 0, n);
                if (out != null && out.length > 0) sink.feed(out);
            }
            byte[] fin = c.doFinal();
            if (fin != null && fin.length > 0) sink.feed(fin);
            if (!sink.done) throw new Exception("no header");
            name = sink.name;
            os.flush();
            ok = true;
        } catch (Throwable t) {
            ok = false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            try {
                if (os != null) os.close();
            } catch (Exception ignored) {
            }
        }
        if (!ok) {
            payload.delete();
            return null;
        }
        return new Result(safeName(name), payload);
    }

    /**
     * Разбирает расшифрованный поток: сначала 2 байта длины и имя, остальное —
     * содержимое файла. Умеет и потоковую выдачу (Android/Conscrypt), и
     * «всё сразу в doFinal» (SunJCE на десктопе) — память под заголовок
     * ограничена MAX_NAME, поэтому 18 МБ файл не поднимается в heap целиком
     * на телефоне.
     */
    private static final class Sink {
        private final byte[] head = new byte[MAX_NAME + 2];
        private int headLen;
        boolean done;
        String name;
        private final OutputStream os;

        Sink(OutputStream os) {
            this.os = os;
        }

        void feed(byte[] out) throws Exception {
            if (out == null || out.length == 0) return;
            if (done) {
                os.write(out);
                return;
            }
            int pos = 0;
            while (pos < out.length && !done) {
                int take = Math.min(head.length - headLen, out.length - pos);
                if (take <= 0) throw new Exception("header too long");
                System.arraycopy(out, pos, head, headLen, take);
                headLen += take;
                pos += take;
                if (headLen < 2) continue;
                int nl = ((head[0] & 0xFF) << 8) | (head[1] & 0xFF);
                if (nl <= 0 || nl > MAX_NAME) throw new Exception("bad name length");
                if (headLen < 2 + nl) continue;
                name = new String(head, 2, nl, StandardCharsets.UTF_8);
                done = true;
                if (headLen > 2 + nl) os.write(head, 2 + nl, headLen - (2 + nl));
                if (pos < out.length) os.write(out, pos, out.length - pos);
            }
        }
    }

    /**
     * Достаёт только имя файла из первых байт контейнера — без проверки тега
     * (для показа в чате до скачивания). null — если не разобралось.
     */
    public static String peekName(byte[] head, String key) {
        byte[] k = E2E.rawKey(key);
        if (k == null || head == null || head.length <= IV_LEN + 16) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(head, 0, iv, 0, IV_LEN);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] out = c.update(head, IV_LEN, head.length - IV_LEN);
            if (out == null || out.length < 2) return null;
            int nl = ((out[0] & 0xFF) << 8) | (out[1] & 0xFF);
            if (nl <= 0 || nl > MAX_NAME || out.length < 2 + nl) return null;
            return safeName(new String(out, 2, nl, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return null;
        }
    }

    /** mail.ru, gmail, yandex, yahoo, rambler… — 25 МБ; outlook/hotmail — 20 МБ. */
    public static long messageLimit(String smtpHost) {
        String h = smtpHost == null ? "" : smtpHost.trim().toLowerCase(Locale.ROOT);
        if (h.contains("outlook") || h.contains("hotmail") || h.contains("live.")
                || h.contains("msn.")) {
            return 20L * 1000L * 1000L;
        }
        return 25L * 1000L * 1000L;
    }

    /**
     * Сколько байт исходного файла можно зашифровать, чтобы после base64 (+33 %)
     * и заголовков письмо влезло в лимит сервера. Не больше {@link #MAX_RAW}.
     */
    public static long maxRawFor(String smtpHost) {
        long msg = messageLimit(smtpHost);
        long bodyAndHeaders = 256L * 1024L;
        long payload = Math.max(0, msg - bodyAndHeaders);
        long raw = payload * 3 / 4;
        return Math.min(raw, MAX_RAW);
    }

    public static String mb(long bytes) {
        if (bytes <= 0) return "0";
        double v = bytes / (1000.0 * 1000.0);
        if (v < 20) return String.format(Locale.US, "%.1f", v);
        return String.valueOf(Math.round(v));
    }
}
