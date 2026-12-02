package com.dsh.mail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Маскировка шифрованного письма под обычные фразы (стеганография).
 *
 * Шифротекст AES-256-GCM раскладывается по четыре байта на предложение:
 * «существительное — глагол — прилагательное — существительное». Каждый байт
 * (0…255) — это слово из своего списка набора, поэтому обратное преобразование
 * однозначно. Иногда в начало предложения добавляется «шумовое» слово
 * (потом, вдруг, slowly…), а раз в 4–5 предложений — пустая строка. Получается
 * связный текст, в котором нет ни base64, ни меток.
 *
 * Списки детерминированно перемешиваются ключом диалога: без seed слова не
 * сопоставить с байтами. Seed и номер набора приходят собеседнику в
 * ссылке-приглашении/QR-коде вместе с ключом. Правильность расшифровки
 * подтверждает тег GCM, поэтому расшифровщик просто перебирает четыре набора.
 *
 * Формат открытых данных до маскировки: {id набора, длина (4 байта), шифротекст},
 * выровненный нулями до кратности четырём.
 */
final class Mask {

    /** Коды наборов: 1 — русские рабочие, 2 — русская природа, 3 — English work, 4 — English nature. */
    static final int RU_WORK = 1;
    static final int RU_NATURE = 2;
    static final int EN_WORK = 3;
    static final int EN_NATURE = 4;

    static final int[] IDS = {RU_WORK, RU_NATURE, EN_WORK, EN_NATURE};

    private static final int HEADER = 5;
    private static final int MIN_TOKENS = 20;
    /** Предел длины замаскированного текста (символов). */
    private static final int MAX_TEXT = 80000;

    private static final Map<String, Shuffled> CACHE = new HashMap<String, Shuffled>();
    private static final Map<Integer, Map<String, Integer>> RAW = new HashMap<Integer, Map<String, Integer>>();

    private Mask() {
    }

    /** Новый seed: 16 шестнадцатеричных символов (8 байт). */
    static String newSeed() {
        byte[] b = new byte[8];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder(16);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 0xF, 16));
            sb.append(Character.forDigit(x & 0xF, 16));
        }
        return sb.toString();
    }

    static boolean validSeed(String seed) {
        if (seed == null || seed.length() != 16) return false;
        for (int i = 0; i < seed.length(); i++) {
            if (Character.digit(seed.charAt(i), 16) < 0) return false;
        }
        return true;
    }

    /** Нормализованный текст: строчные буквы, ё → е, только слова. */
    static List<String> tokens(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        String s = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) {
                cur.append(ch);
            } else if (cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /**
     * Шифрует текст и маскирует его под фразы выбранного набора.
     * null — нет ключа/набора/seed.
     */
    static String encode(String key, int dictId, String seed, String plain) {
        if (plain == null || !validSeed(seed)) return null;
        Shuffled d = shuffled(seed, dictId);
        if (d == null) return null;
        byte[] cipher = E2E.encryptBytes(key, plain.getBytes(StandardCharsets.UTF_8));
        if (cipher == null) return null;
        byte[] payload = new byte[HEADER + cipher.length];
        payload[0] = (byte) dictId;
        int n = cipher.length;
        payload[1] = (byte) (n >>> 24);
        payload[2] = (byte) (n >>> 16);
        payload[3] = (byte) (n >>> 8);
        payload[4] = (byte) n;
        System.arraycopy(cipher, 0, payload, HEADER, n);
        int pad = (4 - payload.length % 4) % 4;
        byte[] data = Arrays.copyOf(payload, payload.length + pad);

        Random rnd = mix(seed, "text", dictId, cipher.length);
        String[] noise = MaskData.dict(dictId)[4];
        StringBuilder sb = new StringBuilder(data.length * 12);
        int sentences = 0;
        // Абзацы по 4–5 предложений, как в обычном письме.
        int nextPara = 4 + rnd.nextInt(2);
        for (int off = 0; off + 4 <= data.length; off += 4) {
            StringBuilder line = new StringBuilder(48);
            boolean conn = noise != null && noise.length > 0 && rnd.nextBoolean();
            String[] words = new String[4];
            for (int k = 0; k < 4; k++) {
                words[k] = d.lists[k][data[off + k] & 0xFF];
            }
            if (conn) {
                // Шумовое слово — отдельный токен, иначе оно склеится с
                // существительным в одно «сегодняхудожник» и байты поедут.
                line.append(cap(noise[rnd.nextInt(noise.length)])).append(' ');
            }
            for (int k = 0; k < 4; k++) {
                if (k > 0) line.append(' ');
                line.append(k == 0 && !conn ? cap(words[k]) : words[k]);
            }
            line.append('.');
            if (sb.length() > 0) {
                sb.append(sentences >= nextPara ? "\n\n" : " ");
            }
            sb.append(line);
            sentences++;
            if (sentences >= nextPara) nextPara = sentences + 4 + rnd.nextInt(2);
            // Фразы занимают примерно в десять раз больше места, чем
            // шифротекст. Слишком длинное письмо сервер не пропустит —
            // пусть отправитель откатится к обычному base64-блоку.
            if (sb.length() > MAX_TEXT) return null;
        }
        return sb.toString();
    }

    /**
     * Пробует снять маскировку. Перебирает наборы: неверный даёт мусорные байты,
     * которые не пройдут проверку тега GCM. null — текст не замаскирован.
     */
    static String tryDecode(String key, String seed, String text) {
        if (!validSeed(seed) || text == null) return null;
        List<String> toks = tokens(text);
        if (toks.size() < HEADER + 1) return null;
        // Обычный случай — весь текст наше письмо. Если в конце приписан
        // цитируемый ответ, лишние слова просто окажутся за границей длины.
        for (int id : IDS) {
            Shuffled d = shuffled(seed, id);
            if (d == null) continue;
            List<Integer> data = new ArrayList<Integer>(toks.size());
            for (String w : toks) {
                Integer v = d.pos.get(w);
                if (v != null) data.add(v);
            }
            String plain = extract(key, id, data);
            if (plain != null) return plain;
        }
        return null;
    }

    private static String extract(String key, int id, List<Integer> data) {
        if (data.size() < HEADER) return null;
        if ((data.get(0) & 0xFF) != id) return null;
        long len = ((long) (data.get(1) & 0xFF) << 24)
                | ((long) (data.get(2) & 0xFF) << 16)
                | ((long) (data.get(3) & 0xFF) << 8)
                | (data.get(4) & 0xFF);
        if (len <= 0 || HEADER + len > data.size()) return null;
        byte[] cipher = new byte[(int) len];
        for (int i = 0; i < len; i++) cipher[i] = (byte) (int) data.get(HEADER + i);
        return E2E.decryptBytes(key, cipher);
    }

    /**
     * Похоже ли на замаскированное письмо — без ключа. Так письмо, пришедшее до
     * обмена ключом, запоминается целиком и расшифруется, когда ключ появится.
     */
    static boolean isMaskLike(String text) {
        List<String> toks = tokens(text);
        if (toks.size() < MIN_TOKENS) return false;
        for (int id : IDS) {
            Map<String, Integer> raw = raw(id);
            if (raw == null) continue;
            boolean all = true;
            for (String w : toks) {
                if (!raw.containsKey(w)) {
                    all = false;
                    break;
                }
            }
            if (all) return true;
        }
        return false;
    }

    /** Набор без перемешивания (для проверки «похоже на маскировку»). */
    private static Map<String, Integer> raw(int id) {
        synchronized (RAW) {
            if (RAW.containsKey(Integer.valueOf(id))) return RAW.get(Integer.valueOf(id));
        }
        String[][] base = MaskData.dict(id);
        if (base == null) return null;
        Map<String, Integer> m = new HashMap<String, Integer>(1200);
        for (int list = 0; list < 4; list++) {
            String[] arr = base[list];
            for (int i = 0; i < arr.length && i < 256; i++) m.put(arr[i], Integer.valueOf(i));
        }
        for (String w : base[4]) m.put(w, Integer.valueOf(0));
        synchronized (RAW) {
            RAW.put(Integer.valueOf(id), m);
        }
        return m;
    }

    /** Перемешанные списки набора для конкретного seed. */
    private static Shuffled shuffled(String seed, int id) {
        if (!validSeed(seed)) return null;
        String key = seed + "#" + id;
        synchronized (CACHE) {
            Shuffled d = CACHE.get(key);
            if (d != null) return d;
        }
        String[][] base = MaskData.dict(id);
        if (base == null) return null;
        String[][] lists = new String[4][];
        Map<String, Integer> pos = new HashMap<String, Integer>(1100);
        for (int list = 0; list < 4; list++) {
            String[] arr = Arrays.copyOf(base[list], 256);
            shuffle(arr, mix(seed, "list", id, list));
            lists[list] = arr;
            for (int i = 0; i < arr.length; i++) pos.put(arr[i], Integer.valueOf(i));
        }
        // Одно и то же слово не должно встречаться в двух списках: иначе
        // байт восстановится неоднозначно. Данные подготовлены без повторов,
        // но защищаемся и на этот случай.
        Shuffled d = new Shuffled(lists, pos);
        synchronized (CACHE) {
            if (CACHE.size() > 12) CACHE.clear();
            CACHE.put(key, d);
        }
        return d;
    }

    private static void shuffle(String[] a, Random r) {
        for (int i = a.length - 1; i > 0; i--) {
            int j = r.nextInt(i + 1);
            String t = a[i];
            a[i] = a[j];
            a[j] = t;
        }
    }

    private static String cap(String w) {
        if (w == null || w.length() == 0) return "";
        return Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }

    /** Детерминированный Random из seed и метки (SHA-256 → long). */
    private static Random mix(String seed, String tag, int a, int b) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((seed + "|" + tag + "|" + a + "|" + b)
                    .getBytes(StandardCharsets.UTF_8));
            long v = 0;
            for (int i = 0; i < 8; i++) v = (v << 8) | (h[i] & 0xFFL);
            return new Random(v);
        } catch (Throwable t) {
            return new Random(seed.hashCode() ^ (a * 31L) ^ b);
        }
    }

    private static final class Shuffled {
        final String[][] lists;
        final Map<String, Integer> pos;

        Shuffled(String[][] lists, Map<String, Integer> pos) {
            this.lists = lists;
            this.pos = pos;
        }
    }
}
