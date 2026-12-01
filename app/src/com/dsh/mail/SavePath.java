package com.dsh.mail;

import java.io.File;
import java.util.Locale;

/**
 * Имена папок и файлов для сохранения вложений в Downloads/DevMail/.
 *
 * В именах папок из адреса почты допустимы почти все символы (включая @ . - _ +),
 * но нельзя использовать разделители пути и служебные символы файловых систем:
 * \ / : * ? " < > | и управляющие байты. Их заменяем на «_», обрезаем точки и
 * пробелы по краям (их не любят FAT/Windows), длинные адреса сокращаем и
 * добавляем короткий хеш, чтобы две разные почты не слились в одну папку.
 *
 * Класс намеренно не зависит от Android — его можно тестировать на JVM.
 */
public final class SavePath {

    public static final String ROOT = "DevMail";
    public static final String UNKNOWN = "unknown";

    private static final int MAX_FOLDER = 64;
    private static final int MAX_FILE = 120;
    private static final String BAD = "\\/:*?\"<>|";

    private SavePath() {
    }

    /** Папка диалога по адресу собеседника (mail@host -> mail@host). */
    public static String peerFolder(String email) {
        String src = email == null ? "" : email.trim();
        if (src.length() == 0) return UNKNOWN;
        String s = clean(src.toLowerCase(Locale.ROOT), false);
        if (s.length() == 0 || s.equals(".") || s.equals("..")) return UNKNOWN;
        if (s.length() > MAX_FOLDER) {
            s = s.substring(0, MAX_FOLDER - 9) + "_" + hash(src);
        }
        return s;
    }

    /** Безопасное имя файла; пустое заменяется на fallback. */
    public static String fileName(String name, String fallback) {
        String s = clean(name == null ? "" : name.trim(), true);
        if (s.length() == 0 || s.equals(".") || s.equals("..")) {
            s = clean(fallback == null ? "" : fallback.trim(), true);
        }
        if (s.length() == 0) s = "file";
        if (s.length() > MAX_FILE) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 12 ? s.substring(dot) : "";
            String base = ext.length() > 0 ? s.substring(0, dot) : s;
            s = base.substring(0, Math.max(1, MAX_FILE - ext.length())) + ext;
        }
        return s;
    }

    /**
     * Чистит строку: запрещённые символы -> «_», обрезает точки и пробелы
     * по краям.
     */
    private static String clean(String src, boolean allowInnerDots) {
        StringBuilder b = new StringBuilder(src.length());
        for (int i = 0; i < src.length(); i++) {
            char ch = src.charAt(i);
            if (ch < 0x20 || ch == 0x7f) {
                b.append('_');
            } else if (BAD.indexOf(ch) >= 0) {
                b.append('_');
            } else {
                b.append(ch);
            }
        }
        String s = b.toString();
        int start = 0;
        int end = s.length();
        while (start < end && (s.charAt(start) == '.' || s.charAt(start) == ' ')) start++;
        while (end > start && (s.charAt(end - 1) == '.' || s.charAt(end - 1) == ' ')) end--;
        s = s.substring(start, end);
        if (!allowInnerDots) {
            // В папках точки внутри адреса допустимы, но ведущие уже срезаны.
            s = s.replace("..", ".");
        }
        return s;
    }

    private static String hash(String s) {
        long h = 1125899906842597L;
        for (int i = 0; i < s.length(); i++) h = 31 * h + s.charAt(i);
        String hex = Long.toHexString(h & 0xfffffffffffffffL);
        return hex.length() > 8 ? hex.substring(hex.length() - 8) : hex;
    }

    /** Полный путь папки в том виде, как его увидит пользователь. */
    public static String displayFolder(String peerEmail) {
        return "Downloads/" + ROOT + "/" + peerFolder(peerEmail);
    }

    /** Имя файла без пути — для подписи в диалогах. */
    public static String baseName(File f) {
        return f == null ? "" : f.getName();
    }
}
