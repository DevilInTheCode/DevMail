package com.dsh.mail;

import java.util.Locale;

public class AttachmentInfo {
    public long id;
    public long messageId;
    public int part;
    public String name = "";
    public String mime = "";
    public long size;
    /** Куда сохранён файл (null — ещё не скачивали). */
    public String path;
    /** 1 — файл уже лежит на телефоне. */
    public int state;
    public int width;
    public int height;
    /** true — файл пришёл зашифрованным контейнером .bin и ещё не расшифрован. */
    public boolean enc;
    /** Путь к сырому письму (только для восстановления имён, в БД не хранится). */
    public String rawPath;

    public boolean downloaded() {
        return state == 1 && path != null && path.length() > 0
                && new java.io.File(path).exists();
    }

    public boolean isImage() {
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/")) return true;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                || n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".bmp")
                || n.endsWith(".heic") || n.endsWith(".heif");
    }

    public boolean isGif() {
        if (mime != null && "image/gif".equalsIgnoreCase(mime.split(";")[0].trim())) return true;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".gif");
    }

    /** Видеофайл, включая видеокружок. */
    public boolean isVideo() {
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("video/")) return true;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".mp4") || n.endsWith(".3gp") || n.endsWith(".3gpp")
                || n.endsWith(".webm") || n.endsWith(".mkv") || n.endsWith(".mov")
                || n.endsWith(".m4v") || n.endsWith(".avi");
    }

    /** Кружок: имя файла начинается с circle_ (так его создаёт кнопка отправки). */
    public boolean isVideoCircle() {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return isVideo() && (n.startsWith("circle_") || n.contains("circle_"));
    }

    public boolean isAudio() {
        if (mime != null) {
            String m = mime.toLowerCase(Locale.ROOT);
            if (m.startsWith("audio/")) return true;
        }
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".mp3")
                || n.endsWith(".ogg") || n.endsWith(".opus") || n.endsWith(".amr")
                || n.endsWith(".wav") || n.endsWith(".3gp");
    }


    /** Эмодзи для строки вложения: фото, музыка, голосовое или обычный файл. */
    public String emoji() {
        if (enc) return "🔒";
        if (isGif()) return "🎞";
        if (isVideo()) return isVideoCircle() ? "⏺" : "🎬";
        if (isImage()) return "🖼";
        if (isAudio()) return isVoice() ? "🎤" : "🔊";
        return "📎";
    }

    /** Голосовое, а не музыкальный файл. Имя voice_*, Voice Message или формат диктофона. */
    public boolean isVoice() {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.contains("voice") || n.contains("голос") || n.contains("recording")
                || n.contains("запис")) return true;
        String ext = "";
        int dot = n.lastIndexOf('.');
        if (dot >= 0) ext = n.substring(dot + 1);
        if ("mp3".equals(ext) || "wav".equals(ext) || "flac".equals(ext)
                || "m4b".equals(ext)) return false;
        return "m4a".equals(ext) || "aac".equals(ext) || "amr".equals(ext)
                || "opus".equals(ext) || "ogg".equals(ext);
    }

    public String prettySize() {
        if (size <= 0) return "";
        if (size < 1024) return size + L.t(" Б");
        if (size < 1024 * 1024) return (size / 1024) + L.t(" КБ");
        return String.format(L.t("%.1f МБ"), size / 1048576.0);
    }
}
