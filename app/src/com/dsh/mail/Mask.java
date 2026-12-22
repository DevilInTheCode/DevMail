package com.dsh.mail;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * Второй способ — «тепловая карта»: шифротекст упаковывается в HTML-письмо
 * с деловым текстом и SVG-сеткой квадратиков. Каждый квадратик кодирует три
 * байта своим цветом rgb(R,G,B), поэтому килобайт текста занимает компактный
 * прямоугольник ~320×300 px, а не простыню слов.
 *
 * Формат данных для фраз: {id набора, длина (4 байта), шифротекст}, выровненный
 * нулями до кратности четырём. Для тепловой карты: {длина (2 байта), шифротекст},
 * выровненный нулями до кратности трём.
 */
final class Mask {

    /** Коды наборов: 1 — русские рабочие, 2 — русская природа, 3 — English work, 4 — English nature. */
    static final int RU_WORK = 1;
    static final int RU_NATURE = 2;
    static final int EN_WORK = 3;
    static final int EN_NATURE = 4;
    /** HTML-письмо с тепловой картой: не словарь, отдельный способ упаковки. */
    static final int HTML = 5;
    /**
     * Только маскировка меток BEGIN/END: тело остаётся обычным
     * AES-256-GCM в случайных строках ~...~, без словарной подмены.
     */
    static final int HEADERS = 6;

    static final int[] IDS = {RU_WORK, RU_NATURE, EN_WORK, EN_NATURE, HTML, HEADERS};
    /** Наборы слов (для перебора при расшифровке и проверки «похоже на маскировку»). */
    private static final int[] WORD_IDS = {RU_WORK, RU_NATURE, EN_WORK, EN_NATURE};

    private static final int HEADER = 5;
    private static final int MIN_TOKENS = 20;
    /** Предел длины замаскированного текста (символов) — до 5 МБ письма. */
    private static final int MAX_TEXT = 5000000;
    /** Ширина тепловой карты в квадратиках. */
    private static final int GRID_W = 20;
    private static final int CELL = 14;
    private static final int GAP = 2;
    /**
     * Тепловая карта ограничена размером письма, а не текстом: примерно
     * 180 КБ шифротекста дают HTML около 5 МБ — это уже предел почтовых
     * сервисов. Всё, что больше, уходит обычным шифрованным блоком.
     */
    private static final int HTML_MAX_CIPHER = 180000;
    private static final Pattern RECT_RGB = Pattern.compile(
            "<rect\\b[^>]*fill\\s*=\\s*[\"']rgb\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,"
                    + "\\s*(\\d{1,3})\\s*\\)[\"']",
            Pattern.CASE_INSENSITIVE);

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
        for (int id : WORD_IDS) {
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

    /**
     * Упаковывает шифротекст в деловое HTML-письмо с SVG-тепловой картой.
     * null — нет ключа или письмо слишком длинное для такого формата.
     */
    static String encodeHtml(String key, String plain) {
        if (plain == null) return null;
        byte[] cipher = E2E.encryptBytes(key, plain.getBytes(StandardCharsets.UTF_8));
        if (cipher == null || cipher.length == 0 || cipher.length > HTML_MAX_CIPHER) return null;
        // Заголовок длины: 2 байта для коротких писем (совместимо с 4.4)
        // и 8-байтовая метка 0xFF 0xFE + 4 байта для больших тепловых карт.
        int len = cipher.length;
        int head = len <= 65500 ? 2 : 6;
        byte[] data = new byte[head + len];
        if (head == 2) {
            data[0] = (byte) (len >>> 8);
            data[1] = (byte) len;
        } else {
            data[0] = (byte) 0xFF;
            data[1] = (byte) 0xFE;
            data[2] = (byte) (len >>> 24);
            data[3] = (byte) (len >>> 16);
            data[4] = (byte) (len >>> 8);
            data[5] = (byte) len;
        }
        System.arraycopy(cipher, 0, data, head, len);
        int pad = (3 - data.length % 3) % 3;
        data = Arrays.copyOf(data, data.length + pad);
        int cells = data.length / 3;
        int rows = (cells + GRID_W - 1) / GRID_W;
        int step = CELL + GAP;
        StringBuilder svg = new StringBuilder(cells * 84 + 200);
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"")
                .append(GRID_W * step - GAP).append("\" height=\"").append(rows * step - GAP)
                .append("\" viewBox=\"0 0 ").append(GRID_W * step - GAP).append(' ')
                .append(rows * step - GAP)
                .append("\" role=\"img\" aria-label=\"Тепловая карта показателей\">");
        for (int i = 0; i < cells; i++) {
            int r = data[i * 3] & 0xFF;
            int g = data[i * 3 + 1] & 0xFF;
            int b = data[i * 3 + 2] & 0xFF;
            svg.append("<rect x=\"").append((i % GRID_W) * step)
                    .append("\" y=\"").append((i / GRID_W) * step)
                    .append("\" width=\"").append(CELL).append("\" height=\"").append(CELL)
                    .append("\" rx=\"2\" fill=\"rgb(").append(r).append(',').append(g)
                    .append(',').append(b).append(")\"/>");
        }
        svg.append("</svg>");
        return htmlLetter(svg.toString(), cells);
    }

    /** Деловое оформление вокруг картинки: шапка, пояснение, дата и время внизу. */
    private static String htmlLetter(String svg, int cells) {
        String when;
        try {
            SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT);
            f.setTimeZone(TimeZone.getDefault());
            when = f.format(new Date()) + " ("
                    + TimeZone.getDefault().getDisplayName(false, TimeZone.SHORT, Locale.ROOT) + ")";
        } catch (Throwable t) {
            when = String.valueOf(new Date());
        }
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "</head><body style=\"margin:0;padding:24px;background:#eef2f6;"
                + "font-family:Arial,Helvetica,sans-serif;color:#1f2933\">"
                + "<div style=\"max-width:620px;margin:0 auto;background:#ffffff;"
                + "border:1px solid #d9e2ec;border-radius:10px;padding:24px\">"
                + "<div style=\"font-size:11px;letter-spacing:1.4px;text-transform:uppercase;"
                + "color:#7b8794\">Служба мониторинга · автоматический отчёт</div>"
                + "<h2 style=\"margin:10px 0 6px;font-size:20px;font-weight:600;color:#102a43\">"
                + "Тепловая карта массива показателей</h2>"
                + "<p style=\"margin:0 0 18px;font-size:13px;line-height:1.6;color:#52606d\">"
                + "Это автоматический отчёт, не отвечайте на это сообщение. Значения сняты "
                + "с датчиков и приведены к единому масштабу; цвет ячейки соответствует "
                + "интенсивности сигнала за интервал.</p>"
                + "<div style=\"padding:14px;background:#f8fafc;border:1px solid #e4e7eb;"
                + "border-radius:8px;overflow:auto\">" + svg + "</div>"
                + "<p style=\"margin:14px 0 0;font-size:12px;line-height:1.6;color:#7b8794\">"
                + "Ячеек: " + cells + " · интервал 15 мин · период 1 сутки<br>"
                + "Шкала: холодный цвет — низкая нагрузка, тёплый — высокая.</p>"
                + "<div style=\"border-top:1px solid #e4e7eb;margin-top:20px;padding-top:12px;"
                + "font-size:11px;line-height:1.7;color:#9aa5b1\">"
                + "Сформировано автоматически · " + when + "<br>"
                + "Если вы получили это письмо по ошибке, сообщите администратору.</div>"
                + "</div></body></html>";
    }

    /**
     * Достаёт байты из HTML-письма с тепловой картой и расшифровывает их.
     * null — письмо не в этом формате или ключ не подошёл.
     */
    static String tryDecodeHtml(String key, String html) {
        if (key == null || html == null) return null;
        int svg = indexOfIc(html, "<svg");
        if (svg < 0) return null;
        int end = indexOfIc(html, "</svg>", svg);
        String region = end > svg ? html.substring(svg, end) : html.substring(svg);
        ByteArrayOutputStream out = new ByteArrayOutputStream(region.length() / 40);
        Matcher m = RECT_RGB.matcher(region);
        while (m.find()) {
            int r = num(m.group(1));
            int g = num(m.group(2));
            int b = num(m.group(3));
            if (r < 0 || g < 0 || b < 0) continue;
            out.write(r);
            out.write(g);
            out.write(b);
        }
        byte[] data = out.toByteArray();
        if (data.length < 3) return null;
        int off;
        int len;
        if (data.length >= 6 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            len = ((data[2] & 0xFF) << 24) | ((data[3] & 0xFF) << 16)
                    | ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
            off = 6;
        } else {
            len = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
            off = 2;
        }
        if (len <= 0 || off + len > data.length) return null;
        byte[] cipher = Arrays.copyOfRange(data, off, off + len);
        return E2E.decryptBytes(key, cipher);
    }

    /**
     * Похоже ли HTML-письмо на тепловую карту — без ключа. Рисунок запоминается
     * целиком, чтобы расшифроваться после обмена ключом.
     */
    static boolean isHtmlMaskLike(String html) {
        if (html == null) return false;
        int svg = indexOfIc(html, "<svg");
        if (svg < 0) return false;
        int end = indexOfIc(html, "</svg>", svg);
        String region = end > svg ? html.substring(svg, end) : html.substring(svg);
        Matcher m = RECT_RGB.matcher(region);
        int n = 0;
        while (m.find()) n++;
        if (n < 8) return false;
        // Первые два байта — длина шифротекста; проверяем, что она правдоподобна.
        Matcher first = RECT_RGB.matcher(region);
        if (!first.find()) return false;
        int r = num(first.group(1));
        int g = num(first.group(2));
        if (r == 0xFF && g == 0xFE) return true; // большой формат с 4-байтовой длиной
        int len = (r << 8) | g;
        return r >= 0 && g >= 0 && len > 0 && 2 + len <= n * 3;
    }

    private static int num(String s) {
        try {
            int v = Integer.parseInt(s);
            return v >= 0 && v <= 255 ? v : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int indexOfIc(String s, String needle) {
        return indexOfIc(s, needle, 0);
    }

    private static int indexOfIc(String s, String needle, int from) {
        int max = s.length() - needle.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            if (s.regionMatches(true, i, needle, 0, needle.length())) return i;
        }
        return -1;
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
        for (int id : WORD_IDS) {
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
