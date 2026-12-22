package com.dsh.mail;

public class MailMessage {

    public String html = "";

    public static final int ST_SENDING = 1;
    public static final int ST_FAILED = 2;
    public static final int ST_SENT = 3;
    public static final int ST_DELIVERED = 4;

    /** 0 — обычное письмо, 1..4 — статус исходящего. */
    public int state;
    /** Время, когда пришло подтверждение доставки (0 — отчёта ещё не было). */
    public long deliveredAt;
    /** Время, когда собеседник прочитал сообщение (0 — отчёта ещё не было). */
    public long readAt;
    /** Входящее письмо просит прислать отчёт о прочтении. */
    public boolean readRequested;
    /** Время последнего изменения отправленного сообщения (0 — не менялось). */
    public long editedAt;
    /** Сообщение запрошено удалить у собеседника; пузырь рисуем полупрозрачным. */
    public boolean deletedForPeer;
    public long id;
    public long accountId;
    public String folder = "";
    public long uid;
    public String threadKey = "";
    public String peerName = "";
    public String peerEmail = "";
    public String subject = "";
    public long date;
    public String snippet = "";
    public String body = "";
    public boolean seen;
    public boolean outgoing;
    public String rawPath;
    public boolean hasAttach;
    public String msgid = "";
    public String quoteAuthor = "";
    public String quoteText = "";
    /** Письмо было зашифровано сквозным ключом (рисуем зелёную рамку). */
    public boolean enc;
    /** Сырой блок шифротекста, если расшифровать сразу не удалось. */
    public String encRaw = "";

    public boolean isGroup() {
        return GroupChat.isGroupThread(threadKey);
    }
}
