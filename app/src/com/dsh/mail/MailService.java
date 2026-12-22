package com.dsh.mail;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import com.sun.mail.imap.IMAPSSLStore;
import com.sun.mail.imap.IMAPStore;
import com.sun.mail.smtp.SMTPSSLTransport;
import com.sun.mail.smtp.SMTPTransport;

import javax.mail.Address;
import javax.mail.FetchProfile;
import javax.mail.Flags;
import javax.mail.Folder;
import javax.mail.Message;
import javax.mail.Multipart;
import javax.mail.Part;
import javax.mail.Session;
import javax.mail.Store;
import javax.mail.Transport;
import javax.mail.UIDFolder;
import javax.mail.internet.ContentType;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import javax.mail.internet.MimeUtility;

/**
 * Вся сетевая работа: IMAP-синхронизация, отправка через SMTP, разбор MIME.
 */
public final class MailService {

    /**
     * Нейтральная тема для всех писем DevMail. Настоящие темы и имена чатов
     * остаются только внутри зашифрованного конверта и в локальной базе.
     */
    public static final String WIRE_SUBJECT = "Отчёт сервера";

    private static final String TAG = "Mail";
    /** Допуск на расхождение часов: письма не старше этого не считаем «до установки». */
    private static final long SYNC_SKEW_MS = 2L * 24 * 60 * 60 * 1000;

    private static final int MAX_FETCH = 25;
    /** Тип папки: от него зависит, считать письмо входящим или отправленным. */
    private static final int FOLDER_INBOX = 0;
    private static final int FOLDER_OTHER = 1;
    private static final int FOLDER_SENT = 2;
    /** Префы синхронизации: с какого момента аккаунт «живёт» (как в Delta Chat). */
    private static final String SYNC_PREFS = "sync";

    private MailService() {
    }

    // ---------------- подключение ----------------

    private static Properties props(Account a) {
        Properties p = new Properties();
        p.put("mail.mime.decodetext.strict", "false");
        p.put("mail.mime.charset", "UTF-8");
        p.put("mail.mime.address.strict", "false");

        p.put("mail.imap.connectiontimeout", "20000");
        p.put("mail.imap.timeout", "40000");
        p.put("mail.imaps.connectiontimeout", "20000");
        p.put("mail.imaps.timeout", "40000");
        p.put("mail.imaps.ssl.enable", "true");
        p.put("mail.imap.starttls.enable", "true");
        p.put("mail.imap.starttls.required", "false");

        p.put("mail.smtp.connectiontimeout", "20000");
        p.put("mail.smtp.timeout", "40000");
        p.put("mail.smtp.writetimeout", "40000");
        p.put("mail.smtp.auth", "true");
        if (a.trustAll) {
            // Принимать любые сертификаты: самоподписанные, корпоративные, просроченные.
            p.put("mail.imaps.ssl.trust", "*");
            p.put("mail.imap.ssl.trust", "*");
            p.put("mail.smtp.ssl.trust", "*");
            p.put("mail.smtps.ssl.trust", "*");
            p.put("mail.imaps.ssl.checkserveridentity", "false");
            p.put("mail.imap.ssl.checkserveridentity", "false");
            p.put("mail.smtp.ssl.checkserveridentity", "false");
            p.put("mail.smtps.ssl.checkserveridentity", "false");
            p.put("mail.imaps.socketFactory.class", TrustAllSocketFactory.class.getName());
            p.put("mail.imaps.socketFactory.port", String.valueOf(a.imapPort));
            p.put("mail.imaps.socketFactory.fallback", "false");
            p.put("mail.imaps.socketFactory.fallback", "false");
            if (a.smtpSsl) {
                p.put("mail.smtp.socketFactory.class", TrustAllSocketFactory.class.getName());
                p.put("mail.smtp.socketFactory.port", String.valueOf(a.smtpPort));
                p.put("mail.smtp.socketFactory.fallback", "false");
                p.put("mail.smtps.socketFactory.class", TrustAllSocketFactory.class.getName());
                p.put("mail.smtps.socketFactory.port", String.valueOf(a.smtpPort));
                p.put("mail.smtps.socketFactory.fallback", "false");
            }
        }
        if (a.smtpSsl) {
            p.put("mail.smtp.ssl.enable", "true");
        } else {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "false");
        }
        return p;
    }

    static Store openStore(Account a) throws Exception {
        if (a.imapHost == null || a.imapHost.trim().isEmpty()) {
            throw new Exception(L.t("не задан IMAP-сервер"));
        }
        try {
            return connectStore(a, a.imapPort, a.imapSsl);
        } catch (Exception e) {
            // Порт 993 иногда режет мобильный оператор или корпоративный
            // Wi-Fi. У Gmail и Mail.ru есть тот же IMAP на 143 со STARTTLS —
            // пробуем его, прежде чем показывать ошибку.
            if (a.imapSsl && a.imapPort == 993 && isNetworkError(e)) {
                try {
                    return connectStore(a, 143, false);
                } catch (Exception alt) {
                    e.addSuppressed(alt);
                }
            }
            throw e;
        }
    }

    private static Store connectStore(Account a, int port, boolean ssl) throws Exception {
        Session s = Session.getInstance(props(a));
        Store store;
        try {
            store = s.getStore(ssl ? "imaps" : "imap");
        } catch (javax.mail.NoSuchProviderException e) {
            store = ssl ? new IMAPSSLStore(s, null) : new IMAPStore(s, null);
        }
        store.connect(a.imapHost.trim(), port, a.username, a.password);
        return store;
    }

    /** Сетевые сбои: их не показываем простынёй стека, они лечатся повтором. */
    public static boolean isNetworkError(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.SocketTimeoutException
                    || c instanceof java.net.UnknownHostException
                    || c instanceof java.net.ConnectException
                    || c instanceof java.net.NoRouteToHostException
                    || c instanceof java.net.PortUnreachableException) {
                return true;
            }
            String n = c.getClass().getName();
            if ("com.sun.mail.util.MailConnectException".equals(n)) return true;
        }
        return false;
    }

    /** Короткая понятная причина вместо стека. */
    public static String netHint(Account a, Throwable t) {
        String why = L.t("нет связи");
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.SocketTimeoutException) {
                why = L.t("таймаут подключения");
            } else if (c instanceof java.net.UnknownHostException) {
                why = L.t("сервер не найден");
            } else if (c instanceof java.net.ConnectException
                    || c instanceof java.net.NoRouteToHostException) {
                why = L.t("соединение отклонено");
            }
        }
        return a.email + " (" + a.imapHost + ":" + a.imapPort + ") — " + why;
    }

    /** Проверка настроек: возвращает null при успехе, иначе текст ошибки. */
    public static String test(Account a) {
        try {
            Store store = openStore(a);
            store.close();
        } catch (Exception e) {
            return "IMAP: " + describe(e);
        }
        try {
            Session s = Session.getInstance(props(a));
            Transport t = transport(s, a);
            t.connect(a.smtpHost == null ? "" : a.smtpHost.trim(), a.smtpPort, a.username, a.password);
            t.close();
        } catch (Exception e) {
            return "SMTP: " + describe(e);
        }
        return null;
    }

    private static Transport transport(Session s, Account a) throws Exception {
        try {
            return s.getTransport("smtp");
        } catch (javax.mail.NoSuchProviderException e) {
            return a.smtpSsl ? new SMTPSSLTransport(s, null) : new SMTPTransport(s, null);
        }
    }

    private static String describe(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        if (e instanceof javax.mail.AuthenticationFailedException) return L.t("неверный логин или пароль");
        return m;
    }

    // ---------------- синхронизация ----------------

    /** Результат синхронизации одного ящика — для диагностики в интерфейсе. */
    public static class SyncResult {
        public int added;
        public String inbox = "";
        public int inboxTotal;
        public int failed;
        public int repaired;
        /** Служебные правки содержимого без нового письма (изм./удаление/очистка). */
        public int changed;
        public int oldSkipped;
        public String sent = "";
        public String error;
        public String sampleError = "";
        public String folders = "";
    }

    public static SyncResult syncAccount(Context ctx, Db db, Account a) throws Exception {
        return syncAccount(ctx, db, a, false);
    }

    /** quiet=true — не писать в журнал отладки (живое соединение проверяет часто). */
    private static final java.util.concurrent.ConcurrentHashMap<Long, Object> SYNC_LOCKS =
            new java.util.concurrent.ConcurrentHashMap<Long, Object>();
    private static final Object SYNC_PREFS_LOCK = new Object();

    private static Object lockFor(long accountId) {
        Long key = Long.valueOf(accountId);
        Object l = SYNC_LOCKS.get(key);
        if (l == null) {
            Object made = new Object();
            l = SYNC_LOCKS.putIfAbsent(key, made);
            if (l == null) l = made;
        }
        return l;
    }

    public static SyncResult syncAccount(Context ctx, Db db, Account a, boolean quiet) throws Exception {
        // Один аккаунт — одна синхронизация: параллельные запуски (жест + LiveSync)
        // ломали вычисление отсечки «старых» писем и журнал дублировался.
        synchronized (lockFor(a.id)) {
            return syncAccountLocked(ctx, db, a, quiet);
        }
    }

    private static SyncResult syncAccountLocked(Context ctx, Db db, Account a, boolean quiet) throws Exception {
        SyncResult r = new SyncResult();
        Store store = openStore(a);
        try {
            Folders found = Folders.discover(store);
            r.folders = found.describe();
            r.inbox = found.inbox;

            long since = syncSince(ctx, db, a);
            log(db, quiet, L.t("Старт"), a.email + " → " + found.inbox + L.t(", папок: ") + found.all.size());
            Folder opened = openAny(store, found.inboxCandidates(), true);
            if (opened == null) {
                r.error = L.t("не нашёл папку входящих. Папки на сервере: ") + found.describe();
                log(db, quiet, L.t("Ошибка"), r.error);
            } else {
                r.inbox = opened.getFullName();
                try {
                    syncFolder(ctx, db, a, opened, r, quiet, since, FOLDER_INBOX);
                } catch (Exception e) {
                    r.error = L.t("входящие (") + r.inbox + "): " + describe(e);
                } finally {
                    close(opened);
                }
            }

            log(db, quiet, L.t("Итог"), r.inbox + L.t(": писем ") + r.inboxTotal + L.t(", новых ") + r.added
                    + (r.repaired > 0 ? L.t(", исправлено ") + r.repaired : "")
                    + (r.oldSkipped > 0 ? L.t(", старых пропущено ") + r.oldSkipped : "")
                    + L.t(", ошибок ") + r.failed + (r.sampleError.length() > 0 ? " (" + r.sampleError + ")" : ""));
            if (r.error != null) log(db, quiet, L.t("Ошибка"), r.error);

            // Отправленные не тянем с сервера: в мессенджере остаются только
            // сообщения, отправленные из этого приложения (и локальные копии).
            r.sent = found.sent;
        } finally {
            try {
                store.close();
            } catch (Exception ignored) {
            }
        }
        // «Первый синк» проверяем по базе: объект Account в LiveSync живёт
        // с момента запуска приложения и его lastSync устаревает.
        if (db.lastSync(a.id) == 0) db.baselineUnseen();
        db.touchSync(a.id, System.currentTimeMillis());
        db.trimDebug(100);
        return r;
    }

    private static void log(Db db, boolean quiet, String tag, String text) {
        if (!quiet) db.log(tag, text);
    }

    private static void close(Folder f) {
        try {
            f.close(false);
        } catch (Exception ignored) {
        }
    }

    static Folder openAny(Store store, String[] candidates) {
        return openAny(store, candidates, false);
    }

    /**
     * Синхронизации нужна папка на запись: групповые письма после разбора
     * удаляются с сервера. Если сервер запрещает запись, работаем только на чтение.
     */
    static Folder openAny(Store store, String[] candidates, boolean readWrite) {
        for (String name : candidates) {
            if (name == null) continue;
            try {
                Folder f = store.getFolder(name);
                if (f == null) continue;
                if (readWrite) {
                    try {
                        f.open(Folder.READ_WRITE);
                        return f;
                    } catch (Exception rw) {
                        Log.w(TAG, "open rw " + name + ": " + rw);
                    }
                }
                f.open(Folder.READ_ONLY);
                return f;
            } catch (Exception e) {
                Log.w(TAG, "open " + name + ": " + e);
            }
        }
        return null;
    }

    /**
     * Момент, раньше которого письма не загружаем. Запоминается при первом запуске
     * аккаунта — история до установки не скачивается (поведение Delta Chat).
     * Если письма уже есть (обновление приложения), обрезания нет.
     */
    private static long syncSince(Context ctx, Db db, Account a) {
        synchronized (SYNC_PREFS_LOCK) {
            SharedPreferences p = ctx.getSharedPreferences(SYNC_PREFS, 0);
            String key = "since_" + a.id;
            long v = p.getLong(key, -1);
            if (v >= 0) return v;
            v = db.messageCount(a.id) > 0 ? 0 : System.currentTimeMillis();
            p.edit().putLong(key, v).commit();
            return v;
        }
    }

    private static boolean olderThan(Message m, long since) {
        try {
            Date d = m.getSentDate();
            return d != null && d.getTime() < since;
        } catch (Exception e) {
            return false;
        }
    }

    private static void syncFolder(Context ctx, Db db, Account a, Folder f, SyncResult r, boolean quiet, long since,
                                  int folderKind) throws Exception {
        String folderName = f.getFullName();
        int total = f.getMessageCount();
        if (folderName.equalsIgnoreCase(r.inbox)) r.inboxTotal = total;
        if (total <= 0) return;

        UIDFolder uf = (UIDFolder) f;
        // Инкрементальная синхронизация: помним последний UID папки и просим
        // только то, что пришло после него. Иначе каждый раз тянулись
        // конверты последних 25 писем — на медленной сети это и вешало ящик.
        long validity = 0;
        try {
            validity = uf.getUIDValidity();
        } catch (Exception ignored) {
        }
        SharedPreferences sp = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE);
        String prefUid = "uid:" + a.id + ":" + folderName;
        String prefVal = prefUid + ":v";
        long lastUid = sp.getLong(prefUid, 0);
        long savedVal = sp.getLong(prefVal, 0);
        if (validity != 0 && savedVal != 0 && validity != savedVal) lastUid = 0;
        boolean incremental = lastUid > 0;
        Message[] msgs;
        if (incremental) {
            msgs = uf.getMessagesByUID(lastUid + 1, UIDFolder.LASTUID);
        } else {
            int start = Math.max(1, total - MAX_FETCH + 1);
            msgs = f.getMessages(start, total);
        }
        FetchProfile fp = new FetchProfile();
        fp.add(FetchProfile.Item.ENVELOPE);
        fp.add(FetchProfile.Item.FLAGS);
        f.fetch(msgs, fp);
        log(db, quiet, L.t("Папка"), folderName + L.t(": писем ") + total
                + (incremental ? L.t(", новых UID: ") + msgs.length : L.t(", читаю ") + msgs.length));
        int logged = 0;
        boolean anyFail = false;
        boolean anyDeleted = false;
        long maxUid = lastUid;
        for (Message m : msgs) {
            long uid = 0;
            try {
                uid = uf.getUID(m);
            } catch (Exception ignored) {
            }
            if (uid <= 0) continue;
            if (uid > maxUid) maxUid = uid;
            long knownId = db.messageId(a.id, folderName, uid);
            if (knownId > 0 && !db.needsPeerRepair(knownId)) {
                // Ранее полученные групповые письма тоже убираем с сервера.
                if (folderKind == FOLDER_INBOX) {
                    boolean del = db.isGroupMessage(knownId);
                    if (!del && AttachStore.cleanupEncrypted(ctx)
                            && db.isDecodedEncryptedMessage(knownId)) {
                        // Настройка могла быть включена уже после получения:
                        // догружаем вложения и только потом удаляем письмо.
                        del = AttachStore.autoFetch(ctx, db, db.message(knownId), knownId);
                    }
                    if (del && markDeleted(m)) anyDeleted = true;
                }
                continue;
            }
            // Старые письма (до первого запуска) не качаем и не перечитываем:
            // иначе каждый синк заново тянул годовалые письма и забивал журнал.
            // Запас в двое суток: часы сервера и телефона расходятся, и свежее
            // письмо с чуть более ранней датой раньше навсегда пропадало.
            // Отсечку по времени применяем только к первичной загрузке.
            // Инкрементальный синк видит UID, которых раньше не было: письмо
            // могло быть отправлено давно, а доставлено только сейчас, и его
            // нельзя выбрасывать — оно должно встать в чат по времени отправки.
            if (!incremental && since > 0 && olderThan(m, since - SYNC_SKEW_MS)) {
                if (knownId == 0) r.oldSkipped++;
                continue;
            }
            boolean repair = knownId > 0;
            if (repair && r.repaired >= 30) continue;
            boolean[] groupMail = new boolean[]{false};
            boolean[] cleanupMail = new boolean[]{false};
            boolean[] changedMail = new boolean[]{false};
            try {
                if (storeMessage(ctx, db, a, m, folderName, uid, quiet, knownId, folderKind,
                        groupMail, cleanupMail, changedMail)) {
                    if (repair) r.repaired++;
                    else r.added++;
                } else if (changedMail[0]) {
                    r.changed++;
                }
                // Групповая переписка хранится только в приложении. Зашифрованные
                // личные письма убираем после расшифровки и загрузки вложений.
                if (folderKind == FOLDER_INBOX && groupMail[0] && markDeleted(m)) {
                    anyDeleted = true;
                } else if (folderKind == FOLDER_INBOX && cleanupMail[0] && markDeleted(m)) {
                    anyDeleted = true;
                }
                // Небольшая пауза между скачиваниями: почтовые сервисы
                // ограничивают частоту запросов, без неё синхронизация
                // упиралась в лимит и «висела».
                try {
                    Thread.sleep(220);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } catch (Exception e) {
                anyFail = true;
                r.failed++;
                if (r.sampleError.length() == 0) {
                    r.sampleError = e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                Log.w(TAG, "store message: " + e);
                if (logged < 10) {
                    logged++;
                    log(db, quiet, L.t("Ошибка письма"), "uid " + uid + ": " + e.getClass().getSimpleName()
                            + ": " + e.getMessage());
                }
            }
        }
        if (anyDeleted) {
            try {
                f.expunge();
            } catch (Exception e) {
                Log.w(TAG, "expunge group: " + e);
            }
        }
        if (!anyFail && maxUid > lastUid) {
            sp.edit().putLong(prefUid, maxUid).putLong(prefVal, validity).apply();
        } else if (validity != 0 && savedVal != validity) {
            sp.edit().putLong(prefVal, validity).apply();
        }
        log(db, quiet, L.t("Прочитано"), folderName + L.t(": новых ") + r.added
                + (r.repaired > 0 ? L.t(", исправлено ") + r.repaired : "")
                + L.t(", ошибок ") + r.failed);
    }

    /** Диагностика для кнопки «Проверить соединение»: какие папки видит сервер. */
    public static String folderInfo(Account a) {
        Store store = null;
        try {
            store = openStore(a);
            Folders f = Folders.discover(store);
            StringBuilder sb = new StringBuilder();
            Folder inbox = openAny(store, f.inboxCandidates());
            if (inbox == null) {
                sb.append(L.t("Входящие: не найдены\n"));
            } else {
                sb.append(L.t("Входящие: ")).append(inbox.getFullName())
                        .append(L.t(", писем: ")).append(inbox.getMessageCount()).append('\n');
                close(inbox);
            }
            if (f.sent != null) sb.append(L.t("Отправленные: ")).append(f.sent).append('\n');
            sb.append(L.t("Папки: ")).append(f.describe());
            return sb.toString();
        } catch (Exception e) {
            return L.t("не удалось получить папки: ") + describe(e);
        } finally {
            if (store != null) {
                try {
                    store.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static boolean voiceOnly(java.util.List<AttachmentInfo> atts) {
        return atts != null && atts.size() == 1 && atts.get(0) != null
                && atts.get(0).isVoice();
    }

    private static boolean markDeleted(Message m) {
        try {
            m.setFlag(Flags.Flag.DELETED, true);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "mark deleted: " + e);
            return false;
        }
    }

    private static boolean storeMessage(Context ctx, Db db, Account a, Message m, String folder, long uid,
                                       boolean quiet, long existingId, int folderKind,
                                       boolean[] groupMail, boolean[] cleanupMail,
                                       boolean[] changedMail) throws Exception {
        String msgid = null;
        try {
            String[] h = m.getHeader("Message-ID");
            if (h != null && h.length > 0) msgid = h[0];
        } catch (Exception ignored) {
        }

        String rawPath = null;
        File raw = null;
        File tmp = null;
        boolean rawFailed = false;
        try {
            File dir = new File(ctx.getFilesDir(), "raw");
            if (!dir.exists()) dir.mkdirs();
            raw = new File(dir, a.id + "_" + folder.replaceAll("[^A-Za-z0-9]", "_") + "_" + uid + ".eml");
            tmp = new File(dir, raw.getName() + ".part");
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                m.writeTo(fos);
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            int rawLevel = AttachStore.cleanupEncrypted(ctx)
                    ? AttachStore.ALL : AttachStore.level(ctx);
            if (tmp.length() > AttachStore.maxRaw(rawLevel)) {
                tmp.delete();
                rawFailed = true;
                raw = null;
            } else if (!tmp.renameTo(raw)) {
                tmp.delete();
                rawFailed = true;
                raw = null;
            } else {
                rawPath = raw.getAbsolutePath();
            }
        } catch (Exception e) {
            rawFailed = true;
            Log.w(TAG, "raw save: " + e);
            if (tmp != null) tmp.delete();
            if (raw != null && raw.length() == 0) raw.delete();
        }

        // Разбираем сохранённый raw: так размеры вложений и кодировки точные
        // (у IMAP-сообщения getSize() часто -1, пока не догрузишь часть).
        Message src = m;
        if (rawPath != null) {
            MimeMessage rm = null;
            FileInputStream fis = null;
            try {
                fis = new FileInputStream(rawPath);
                rm = new MimeMessage(Session.getInstance(new Properties()), fis);
            } catch (Exception e) {
                Log.w(TAG, "raw parse: " + e);
            } finally {
                if (fis != null) {
                    try {
                        fis.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            if (rm != null) src = rm;
        }

        // Свой идентификатор DevMail: некоторые серверы (например, Gmail)
        // переписывают Message-ID при отправке. Реакции ссылаются на это
        // значение, поэтому у отправителя и получателей оно должно совпадать.
        try {
            String[] mid = src.getHeader("X-DevMail-Mid");
            if (mid != null && mid.length > 0 && mid[0] != null
                    && mid[0].trim().length() > 0) {
                msgid = mid[0].trim();
            }
        } catch (Exception ignored) {
        }

        // Техническое подтверждение доставки не показываем в чате: помечаем
        // исходное письмо доставленным и убираем служебный конверт.
        String readReceiptFor = hdr(src, "X-DevMail-Read-Receipt").trim();
        String readRequestFor = hdr(src, "X-DevMail-Read-Request").trim();
        String deliveryReceiptFor = hdr(src, "X-DevMail-Delivery-Receipt").trim();
        String deliveryRequestFor = hdr(src, "X-DevMail-Delivery-Request").trim();
        if (readReceiptFor.length() > 0) {
            if (folderKind != FOLDER_SENT) {
                long receiptTime = realSentTime(src);
                db.markRead(readReceiptFor, receiptTime);
            }
            if (folderKind == FOLDER_INBOX) cleanupMail[0] = true;
            if (raw != null) raw.delete();
            return true;
        }
        if (deliveryReceiptFor.length() > 0) {
            if (folderKind != FOLDER_SENT) {
                long receiptTime = realSentTime(src);
                db.markDelivered(deliveryReceiptFor, receiptTime);
            }
            if (folderKind == FOLDER_INBOX) cleanupMail[0] = true;
            if (raw != null) raw.delete();
            return true;
        }

        // Тема на проводе всегда нейтральная, а в локальной базе сообщения
        // DevMail темы не хранят: название чата/собеседника живёт отдельно.
        String subject = "";

        String groupHeader = hdr(src, "Chat-Group-ID").trim();
        if (groupHeader.length() > 0) groupMail[0] = true;
        MailGroup headerGroup = groupHeader.length() > 0
                ? db.groupByGroupId(a.id, groupHeader) : null;
        String groupThread0 = groupHeader.length() > 0
                ? (headerGroup != null ? headerGroup.threadKey
                : GroupChat.threadKey(a.id, groupHeader)) : null;
        // После явного выхода из группы старые письма (в том числе ещё не
        // доставленные) не должны воскрешать чат или создавать ветку без
        // записи группы: открыть её всё равно нельзя.
        if (groupHeader.length() > 0
                && db.isGroupLeft(GroupChat.threadKey(a.id, groupHeader))) {
            groupMail[0] = true;
            if (raw != null) raw.delete();
            return true;
        }

        Address[] fromArr = null;
        try {
            fromArr = src.getFrom();
        } catch (Exception ignored) {
        }
        if (fromArr == null || fromArr.length == 0) {
            // Сырой разбор мог не дать From; у IMAP есть конверт, взятый при fetch.
            try {
                fromArr = m.getFrom();
            } catch (Exception ignored) {
            }
        }
        InternetAddress fromIA = pickAddress(fromArr, null);
        if (fromIA == null) fromIA = headerAddress(src, "Sender");
        if (fromIA == null) fromIA = headerAddress(src, "Reply-To");
        if (fromIA == null) fromIA = headerAddress(src, "Return-Path");

        String peerName = fromIA == null || fromIA.getPersonal() == null ? "" : fromIA.getPersonal();
        String peerEmail = fromIA == null || fromIA.getAddress() == null ? "" : fromIA.getAddress().trim();

        // Папка надёжнее адреса отправителя: письмо, отправленное самому себе
        // с другого клиента, приходит во «Входящие» и должно быть непрочитанным
        // входящим, а не нашим «отправленным».
        boolean fromSelf = peerEmail.equalsIgnoreCase(a.email) || mentions(fromArr, a.email);
        boolean outgoing = folderKind == FOLDER_SENT
                || (folderKind == FOLDER_OTHER && fromSelf);
        if (outgoing) {
            InternetAddress peer = null;
            try {
                peer = pickAddress(src.getRecipients(Message.RecipientType.TO), a.email);
            } catch (Exception ignored) {
            }
            if (peer == null) {
                try {
                    peer = pickAddress(src.getRecipients(Message.RecipientType.CC), a.email);
                } catch (Exception ignored) {
                }
            }
            if (peer == null) {
                try {
                    peer = pickAddress(src.getRecipients(Message.RecipientType.BCC), a.email);
                } catch (Exception ignored) {
                }
            }
            if (peer != null) {
                String e = peer.getAddress() == null ? "" : peer.getAddress().trim();
                if (e.length() > 0) {
                    peerEmail = e;
                    peerName = peer.getPersonal() == null ? "" : peer.getPersonal();
                }
            }
        }
        // Адрес без @ (MAILER-DAEMON, cron) — всё равно отправитель: лучше показать
        // его, чем чат «Неизвестный отправитель».
        if (peerEmail.length() == 0) {
            String token = senderToken(src);
            if (token.length() == 0) token = senderToken(m);
            if (token.length() > 0) {
                peerEmail = token;
                peerName = "";
            }
        }
        // Групповые адреса вида "hidden-recipients": ; — не адрес.
        boolean knownPeer = peerEmail.indexOf('@') > 0 || validLocalPeer(peerEmail);
        if (groupThread0 != null) knownPeer = true;
        if (!knownPeer) {
            peerEmail = "";
            peerName = "";
        }

        StringBuilder plain = new StringBuilder();
        StringBuilder html = new StringBuilder();
        List<AttachmentInfo> atts = new ArrayList<AttachmentInfo>();
        try {
            walk(src, new int[]{0}, plain, html, atts);
        } catch (Exception e) {
            Log.w(TAG, "walk: " + e);
        }

        String msgThread = groupThread0 != null ? groupThread0
                : (knownPeer ? a.id + "|" + peerEmail.toLowerCase(Locale.ROOT)
                : a.id + (outgoing ? "|?out" : "|?in"));
        String chatKey = db.chatKey(msgThread);
        if (groupThread0 != null && groupHeader.length() > 0) {
            applyHeaderMask(db, groupThread0, hdr(src, "X-DevMail-Mask"));
        }
        // Зашифрованные вложения приходят как file_<uuid>.bin; имя файла лежит
        // внутри контейнера. Достаём его для показа уже сейчас (без проверки
        // тега — только отображение; проверка будет при скачивании).
        if (chatKey != null && rawPath != null) {
            for (AttachmentInfo ai : atts) {
                String ln = ai.name == null ? "" : ai.name.toLowerCase(Locale.ROOT);
                if (!ln.endsWith(".bin")) continue;
                String nm = peekEncName(rawPath, ai.part, chatKey);
                if (nm != null && nm.length() > 0) {
                    ai.name = nm;
                    ai.mime = E2EAttach.mimeOf(nm);
                }
                ai.enc = true;
            }
        }

        String htmlSrc = html.toString();
        String body = plain.toString().trim();
        if (body.length() == 0) body = HtmlText.text(htmlSrc);
        boolean anyHeader = hdr(src, "From").length() > 0 || hdr(src, "To").length() > 0
                || hdr(src, "Subject").length() > 0;
        if (!anyHeader && body.length() == 0 && atts.isEmpty()) {
            // Сбой загрузки: ни заголовков, ни текста, ни вложений. Хранить нечего —
            // иначе в списке чатов появляется пустая ветка без отправителя.
            log(db, quiet, L.t("Пропущено письмо"), a.email + " " + folder + " #" + uid + " — "
                    + (rawFailed ? L.t("не удалось прочитать") : L.t("пустые заголовки и текст")));
            if (raw != null) raw.delete();
            return false;
        }
        if (body.length() == 0) {
            if (!atts.isEmpty()) {
                if (!voiceOnly(atts)) {
                    body = "\uD83D\uDCE4 " + atts.get(0).name;
                    if (atts.size() > 1) body += " +" + (atts.size() - 1);
                }
            } else {
                body = L.t("(пустое сообщение)");
            }
        }

        // Быстрое сопряжение: письмо зашифровано транспортным ключом из
        // короткой ссылки. Внутри — постоянный ключ нового диалога. Принимаем
        // его один раз, создаём чат и больше не показываем служебный JSON.
        if (chatKey == null && !outgoing && knownPeer && groupHeader.length() == 0
                && E2E.looksEncrypted(body) && !db.isBlocked(msgThread)) {
            QuickPair.Request qp = QuickPair.match(db, a.id, body);
            if (qp != null) {
                db.setChatKey(msgThread, qp.key, true);
                db.setChatMarkers(msgThread, qp.mb, qp.me);
                db.setMask(msgThread, 0, null);
                db.setAccepted(msgThread, true);
                db.retryDecrypt(msgThread, qp.key);
                if (qp.name != null && qp.name.trim().length() > 0) {
                    peerName = qp.name.trim();
                }
                db.addLocalEvent(a.id, msgThread,
                        L.t("Диалог создан по ссылке быстрого сопряжения."),
                        peerEmail, peerName, false, "pair:" + qp.key);
                if (AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;
                if (raw != null) raw.delete();
                return true;
            }
        }

        // Зашифрованное письмо: расшифровываем общим ключом чата. Если ключа ещё
        // нет (не обменялись), сырой блок сохраняем — после обмена ключом
        // письмо расшифруется само (Db.retryDecrypt).
        boolean enc = false;
        boolean decryptedOk = false;
        String encRaw = null;
        // Прямое письмо могло быть замаскировано с новым seed. Заголовок
        // содержит именно тот набор/seed, которым оно закодировано, поэтому
        // применяем его до расшифровки. Для групп это уже сделано выше.
        if (groupHeader.length() == 0 && chatKey != null
                && hdr(src, "X-DevMail-Mask").length() > 0) {
            applyHeaderMask(db, msgThread, hdr(src, "X-DevMail-Mask"));
        }
        // Маскировка под обычные фразы: в тексте нет ни base64, ни меток.
        // Пробуем снять её раньше, чем искать блок — иначе такие письма
        // выглядели бы как обычная переписка (что тоже допустимо).
        if (chatKey != null) {
            // Тепловая карта: байты лежат в атрибутах fill="rgb(...)" тегов <rect>,
            // поэтому разбираем именно HTML, а не текст после htmlToText.
            String maskedHtml = Mask.tryDecodeHtml(chatKey, htmlSrc);
            if (maskedHtml != null) {
                enc = true;
                decryptedOk = true;
                encRaw = htmlSrc;
                body = maskedHtml;
            } else {
                String masked = Mask.tryDecode(chatKey, db.maskSeed(msgThread), body);
                if (masked != null) {
                    enc = true;
                    decryptedOk = true;
                    encRaw = body;
                    body = masked;
                }
            }
            if (enc && decryptedOk && body.length() == 0) {
                // Письмо может состоять только из вложений: после снятия
                // маскировки у него нет текста, но вложения уже должны
                // расшифровываться. Показываем ту же подпись, что и для
                // обычного зашифрованного письма без текста.
                if (!atts.isEmpty()) {
                    if (!voiceOnly(atts)) {
                        body = "\uD83D\uDCE4 " + atts.get(0).name;
                        if (atts.size() > 1) body += " +" + (atts.size() - 1);
                    }
                } else {
                    body = L.t("(пустое сообщение)");
                }
            }
        }
        if (!enc && E2E.looksEncrypted(body)) {
            enc = true;
            String[] chatMarkers = chatKey == null ? null : db.chatMarkers(msgThread);
            String mk0 = chatMarkers == null ? null : chatMarkers[0];
            String mk1 = chatMarkers == null ? null : chatMarkers[1];
            E2E.Block blk = E2E.findBlock(body, mk0, mk1);
            String decoded = chatKey == null ? null : E2E.decryptBlock(chatKey, body, mk0, mk1);
            if (decoded != null) {
                // Собеседник сгенерировал метки сам — запоминаем их, чтобы
                // ответы уходили с тем же случайным обрамлением.
                if (chatMarkers == null && blk != null && blk.beginToken != null
                        && blk.endToken != null) {
                    db.setChatMarkers(msgThread, blk.beginToken, blk.endToken);
                }
                // Бывает пустое тело: письмо состояло только из вложения.
                decryptedOk = true;
                body = decoded;
                if (body.length() == 0) {
                    if (!atts.isEmpty()) {
                        if (!voiceOnly(atts)) {
                            body = "\uD83D\uDCE4 " + atts.get(0).name;
                            if (atts.size() > 1) body += " +" + (atts.size() - 1);
                        }
                    } else {
                        body = L.t("(пустое сообщение)");
                    }
                }
            } else {
                encRaw = body;
                body = "\uD83D\uDD12 " + L.t("Зашифрованное сообщение");
            }
        }
        if (!enc && encRaw == null && chatKey == null) {
            if (Mask.isMaskLike(body)) {
                // Ключа ещё нет, но текст целиком состоит из слов наших словарей.
                // Прячем его в enc_raw: после приглашения Db.retryDecrypt снимет
                // маскировку, а до тех пор письмо выглядит обычным текстом.
                encRaw = body;
            } else if (Mask.isHtmlMaskLike(htmlSrc)) {
                // То же для тепловой карты: рисунок запоминаем целиком.
                encRaw = htmlSrc;
            }
        }

        // Команда маскировки из уже установленного диалога. Приходит обычным
        // зашифрованным блоком, чтобы получатель смог её прочитать до смены
        // словаря, и применяется без новой ссылки и без смены ключа.
        if (MaskCommand.is(body) && enc && decryptedOk && chatKey != null
                && groupHeader.length() == 0) {
            MaskCommand.Cmd mc = MaskCommand.parse(body);
            if (mc != null) {
                MaskCommand.apply(db, msgThread, mc);
                String eventId = msgid != null && msgid.length() > 0
                        ? msgid : String.valueOf(body.hashCode());
                db.addLocalEvent(a.id, msgThread,
                        mc.dict == 0 ? L.t("Собеседник выключил маскировку")
                                : L.t("Собеседник включил или изменил маскировку"),
                        peerEmail, peerName, false, "mask:" + eventId);
                if (folderKind == FOLDER_INBOX && AttachStore.cleanupEncrypted(ctx)) {
                    cleanupMail[0] = true;
                }
                if (raw != null) raw.delete();
                return true;
            }
        }

        // Служебные запросы отправителя: удалить/изменить отправленное или
        // очистить весь диалог. У удаления/изменения идентификатор цели в
        // заголовке, у очистки — короткий X-DevMail-Clear: 1 и пустое тело.
        // Само служебное письмо в чате не показываем.
        String deleteFor = hdr(src, "X-DevMail-Delete-For").trim();
        String editFor = hdr(src, "X-DevMail-Edit-For").trim();
        String clearFor = hdr(src, "X-DevMail-Clear").trim();
        if (deleteFor.length() > 0 || editFor.length() > 0 || clearFor.length() > 0) {
            boolean keepRaw = false;
            boolean secured = enc && decryptedOk && chatKey != null;
            // Личный диалог без сквозного шифрования тоже поддерживаем: тогда
            // служебное письмо открытое, а защита — совпадение адреса автора.
            boolean plainDirect = groupHeader.length() == 0 && !db.encEnabled(msgThread);
            boolean applicable = !outgoing && (secured || plainDirect)
                    && peerEmail.length() > 0;
            if (applicable && groupHeader.length() > 0) {
                MailGroup svcGroup = db.group(msgThread);
                applicable = secured && svcGroup != null && db.isGroupMember(msgThread, peerEmail);
            }
            if (applicable) {
                if (clearFor.length() > 0) {
                    // Очистка всего диалога. clearChat() ставит отметку в
                    // cleared_chats, чтобы старые письма с сервера не вернулись.
                    db.clearChat(msgThread);
                    Notifier.cancelThread(ctx, msgThread);
                    changedMail[0] = true;
                } else {
                    final String targetId = deleteFor.length() > 0 ? deleteFor : editFor;
                    MailMessage target = db.messageByMsgid(msgThread, targetId);
                    // Изменять/удалять можно только входящее сообщение этого же
                    // отправителя. Чужое сообщение или сообщение из другого чата
                    // служебный запрос не тронет.
                    if (target != null && !target.outgoing
                            && peerEmail.equalsIgnoreCase(target.peerEmail == null ? "" : target.peerEmail)) {
                        if (deleteFor.length() > 0) {
                            db.deleteMessage(target.id);
                            changedMail[0] = true;
                        } else {
                            String sn = body.replace('\n', ' ').replace('\r', ' ')
                                    .replaceAll("\\s+", " ").trim();
                            if (sn.length() == 0 && voiceOnly(atts)) {
                                sn = "🎤 " + L.t("Голосовое сообщение");
                            }
                            if (sn.length() > 120) sn = sn.substring(0, 120) + "…";
                            long editedAt = realSentTime(src);
                            if (editedAt <= 0) editedAt = System.currentTimeMillis();
                            db.markEdited(target.id, body, sn, !atts.isEmpty(), editedAt);
                            db.deleteAttachmentsFor(target.id);
                            if (!atts.isEmpty()) {
                                // Новые вложения лежат в этом служебном письме. На время
                                // загрузки подменяем raw_path, чтобы AttachStore взял части
                                // именно из него; если всё скачалось, raw больше не нужен.
                                if (rawPath != null) db.setRawPath(target.id, rawPath);
                                target.rawPath = rawPath;
                                for (AttachmentInfo ai : atts) {
                                    ai.messageId = target.id;
                                    db.addAttachment(ai);
                                }
                                boolean allAtt = AttachStore.autoFetch(ctx, db, target, target.id);
                                if (!allAtt) {
                                    keepRaw = true;
                                } else {
                                    db.setRawPath(target.id, null);
                                    target.rawPath = null;
                                }
                            }
                            changedMail[0] = true;
                        }
                    }
                }
            }
            // Это техническое письмо: даже если обработать его не удалось,
            // в чате и во «Входящих» оно не должно оставаться. Возвращаем
            // false, чтобы его не посчитали новым письмом и не показали
            // уведомление о «новом» сообщении.
            if (folderKind == FOLDER_INBOX) cleanupMail[0] = true;
            if (raw != null && !keepRaw) raw.delete();
            return false;
        }

        // Групповые письма: заголовок Chat-Group-ID уже дал ветку группы.
        // Внутри шифрованного тела — состав, имя и текст/реакция.
        String groupQuoteAuthor = "";
        String groupQuoteText = "";
        // Некоторые серверы/клиенты теряют Chat-Group-ID, но тело письма
        // остаётся групповым конвертом. Если группа уже известна, возвращаем
        // письмо в её ветку, а не показываем JSON как обычный текст.
        if (groupHeader.length() == 0 && GroupChat.isGroupMessage(body)) {
            GroupChat.GroupMessage gm0 = GroupChat.parseMessage(body);
            if (gm0 != null) {
                String gt0 = GroupChat.threadKey(a.id, gm0.groupId);
                if (db.group(gt0) != null && db.chatKey(gt0) != null) {
                    groupHeader = gm0.groupId;
                    groupThread0 = gt0;
                    msgThread = gt0;
                    chatKey = db.chatKey(gt0);
                    groupMail[0] = true;
                    if (!enc) enc = true;
                }
            }
        }
        if (groupHeader.length() > 0) {
            GroupChat.GroupMessage gm = GroupChat.parseMessage(body);
            if (gm == null) {
                if (chatKey != null && (enc || Mask.isMaskLike(body)
                        || Mask.isHtmlMaskLike(htmlSrc))) {
                    // Ключ есть, а конверт не разобрался. Не показываем
                    // «простыню» из слов/HTML вместо текста чата.
                    log(db, quiet, L.t("Группа"), L.t("Нераспознанное групповое письмо") + " "
                            + a.email + " #" + uid);
                    return true;
                }
                // Ключа ещё нет: оставляем письмо зашифрованным в базе.
                // После приглашения retryGroupPending разберёт его.
            } else if (!enc || chatKey == null || !db.encEnabled(msgThread)) {
                log(db, quiet, L.t("Группа"), L.t("Нераспознанное групповое письмо") + " "
                        + a.email + " #" + uid);
                return true;
            } else {
                String gt = GroupChat.threadKey(a.id, gm.groupId);
                msgThread = gt;
                // Шифрование группы — не пользовательская опция. Если раньше
                // его выключили, включаем снова, иначе групповые письма
                // (в том числе реакции) молча отбрасывались.
                db.setEncEnabled(gt, true);
                MailGroup g = db.group(gt);
                if (g == null && db.isGroupLeft(gt)) {
                    return true;
                }
                if (g == null) {
                    db.saveGroup(gt, a.id, gm.groupId, gm.name);
                    g = db.group(gt);
                } else if (gm.name != null && gm.name.length() > 0) {
                    db.renameGroup(gt, gm.name);
                }
                if (gm.members != null && !gm.members.isEmpty()) {
                    db.addGroupMembers(gt, gm.members);
                }
                java.util.List<MailGroup.Member> meList = new ArrayList<MailGroup.Member>();
                meList.add(new MailGroup.Member(a.email, a.title(), true));
                db.addGroupMembers(gt, meList);
                GroupChat.applyMedia(ctx, db, gt, gm.avatar, gm.background,
                        gm.clearAvatar, gm.clearBackground);
                // Личное имя и аватарка автора — из группового конверта.
                GroupChat.applyMemberProfile(ctx, db, gt, gm.sender, gm.senderName,
                        gm.senderAvatar, gm.clearSenderAvatar);
                boolean senderWasMember = gm.sender.length() > 0
                        && db.isGroupMember(gt, gm.sender);
                if (gm.leaveEmail.length() > 0 && gm.sender.length() > 0
                        && gm.leaveEmail.equalsIgnoreCase(gm.sender)) {
                    db.removeGroupMember(gt, gm.leaveEmail);
                }
                // События группы видны, даже если это было сообщение о выходе.
                // Сторонний отправитель, который никогда не был в группе,
                // не может добавлять сюда уведомления.
                boolean senderMember = gm.sender.length() > 0
                        && db.isGroupMember(gt, gm.sender);
                if (!senderMember && !senderWasMember
                        && !gm.sender.equalsIgnoreCase(a.email)) {
                    return true;
                }
                GroupChat.addRemoteEvents(db, a.id, gt, gm);
                // Вышедший участник больше не должен присылать в группу.
                if (!senderMember && !gm.sender.equalsIgnoreCase(a.email)) {
                    return true;
                }
                if (gm.sender.length() > 0) peerEmail = gm.sender;
                if (gm.senderName.length() > 0) peerName = gm.senderName;
                else if (peerName.length() == 0) peerName = peerEmail;
                if (gm.reactionTarget.length() > 0) {
                    db.setReaction(a.id, gt, gm.reactionTarget, peerEmail, gm.reactionEmoji);
                    return true;
                }
                groupQuoteAuthor = gm.quoteAuthor == null ? "" : gm.quoteAuthor;
                groupQuoteText = gm.quoteText == null ? "" : gm.quoteText;
                body = gm.text == null ? "" : gm.text;
                if (body.length() == 0 && atts.isEmpty()) {
                    // Служебное обновление состава/названия — не показываем пузырь.
                    return true;
                }
            }
        }

        // Приглашение в группу приходит по обычному зашифрованному диалогу.
        if (GroupChat.isInvite(body)) {
            if (enc && chatKey != null && db.encEnabled(msgThread)) {
                GroupChat.Invite inv = GroupChat.parseInvite(body);
                if (inv != null) {
                    String gt = GroupChat.threadKey(a.id, inv.groupId);
                    db.clearGroupLeft(gt);
                    db.saveGroup(gt, a.id, inv.groupId, inv.name);
                    db.setChatKey(gt, inv.key, true);
                    if (inv.mb != null && inv.mb.length() >= 12
                            && inv.me != null && inv.me.length() >= 12
                            && !inv.mb.equals(inv.me)) {
                        db.setChatMarkers(gt, inv.mb, inv.me);
                    } else {
                        db.ensureMarkers(gt);
                    }
                    if (inv.maskDict >= 1 && inv.maskDict <= Mask.IDS.length
                            && Mask.validSeed(inv.maskSeed)) {
                        db.setMask(gt, inv.maskDict, inv.maskSeed);
                    } else {
                        db.setMask(gt, 0, null);
                    }
                    java.util.List<MailGroup.Member> list =
                            new ArrayList<MailGroup.Member>();
                    for (MailGroup.Member im : inv.members) {
                        if (im != null) list.add(new MailGroup.Member(im.email, im.name, true));
                    }
                    list.add(new MailGroup.Member(a.email, a.title(), true));
                    list.add(new MailGroup.Member(peerEmail, peerName, true));
                    db.addGroupMembers(gt, list);
                    GroupChat.applyMemberProfile(ctx, db, gt, peerEmail,
                            inv.inviterName, inv.inviterAvatar, false);
                    GroupChat.applyMedia(ctx, db, gt, inv.avatar, inv.background,
                            inv.clearAvatar, inv.clearBackground);
                    retryGroupPending(ctx, db, a, gt, inv.key);
                    AttachStore.repairNames(ctx, db, gt, inv.key);
                }
            }
            if (folderKind == FOLDER_INBOX && enc && decryptedOk && atts.isEmpty()
                    && AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;
            return true;
        }

        // Реакция в обычном диалоге (в группе она приходит внутри GROUP-конверта).
        if (GroupChat.isDirectReaction(body)) {
            GroupChat.DirectReaction r = GroupChat.parseDirectReaction(body);
            if (r != null) {
                String reactor = outgoing ? a.email : peerEmail;
                String target = resolveDirectReactionTarget(db, msgThread, r, outgoing, chatKey);
                db.setReaction(a.id, msgThread, target, reactor, r.emoji);
            }
            if (folderKind == FOLDER_INBOX && enc && decryptedOk && atts.isEmpty()
                    && AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;
            return true;
        }

        // Последний барьер: служебный конверт не должен стать текстом пузыря.
        // Если он всё же не разобран выше, вложения сохраняем, а JSON прячем.
        if (GroupChat.isProtocolBody(body)) {
            log(db, quiet, L.t("Группа"), L.t("Нераспознанное групповое письмо") + " "
                    + a.email + " #" + uid);
            body = "";
            if (atts.isEmpty()) {
                if (folderKind == FOLDER_INBOX && enc && decryptedOk
                        && AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;
                return true;
            }
        }

        String snippet = body.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ");
        if (snippet.trim().length() == 0 && voiceOnly(atts)) {
            snippet = "🎤 " + L.t("Голосовое сообщение");
        }
        if (snippet.length() > 120) snippet = snippet.substring(0, 120) + "…";

        // Время сообщения — момент отправки, а не момент получения сервером.
        // Новые клиенты кладут epoch UTC в X-DevMail-Sent; для старых писем
        // остаётся стандартный Date. Epoch одинаков во всех часовых поясах,
        // поэтому сортировка не зависит от настроек телефона.
        long date = realSentTime(src);
        if (date == 0) date = System.currentTimeMillis();

        boolean seen = false;
        try {
            seen = m.isSet(Flags.Flag.SEEN);
        } catch (Exception ignored) {
        }

        if (!knownPeer) {
            log(db, quiet, L.t("Отправитель не распознан"), a.email + " " + folder + " #" + uid
                    + "  From: " + hdr(src, "From") + "  To: " + hdr(src, "To")
                    + (rawPath == null ? L.t("  (raw не сохранён)") : ""));
        }
        boolean verbose = !quiet && ctx.getSharedPreferences(L.PREF, Context.MODE_PRIVATE)
                .getBoolean("mail_log", false);
        if (verbose) {
            StringBuilder attList = new StringBuilder();
            for (AttachmentInfo ai : atts) {
                if (attList.length() > 0) attList.append(", ");
                attList.append(ai.name).append(" (").append(ai.size).append(" b)");
            }
            log(db, quiet, L.t("Письмо"), folder + " #" + uid
                    + "\n  From: " + hdr(src, "From")
                    + "\n  To: " + hdr(src, "To")
                    + "\n  Cc: " + hdr(src, "Cc") + "   Bcc: " + hdr(src, "Bcc")
                    + "\n  Subject: " + subject
                    + "\n  Date: " + fmt(date)
                    + "\n  Peer: " + (knownPeer ? peerEmail : "(не распознан)")
                    + "\n  Thread: " + (knownPeer ? a.id + "|" + peerEmail.toLowerCase(Locale.ROOT)
                    : a.id + (outgoing ? "|?out" : "|?in"))
                    + "\n  Msg-ID: " + (msgid == null ? "" : msgid)
                    + "\n  Вложения: " + (atts.isEmpty() ? "-" : atts.size() + " [" + attList + "]")
                    + "\n  Текст: " + body.length() + " симв."
                    + (rawPath == null ? "" : "\n  raw: " + rawPath));
        }

        MailMessage mm = new MailMessage();
        mm.accountId = a.id;
        mm.folder = folder;
        mm.uid = uid;
        mm.msgid = msgid == null ? "" : msgid;
        mm.threadKey = msgThread;
        mm.enc = enc;
        mm.encRaw = encRaw == null ? "" : encRaw;
        mm.peerName = peerName;
        mm.peerEmail = peerEmail;
        mm.subject = subject;
        mm.quoteAuthor = groupQuoteAuthor;
        mm.quoteText = groupQuoteText;
        mm.date = date;
        mm.snippet = snippet;
        mm.body = body;
        mm.seen = seen;
        mm.outgoing = outgoing;
        mm.rawPath = rawPath;
        mm.hasAttach = !atts.isEmpty();
        mm.state = outgoing ? MailMessage.ST_SENT : 0;
        mm.readRequested = readRequestFor.length() > 0 && folderKind == FOLDER_INBOX
                && !outgoing && !fromSelf && groupHeader.length() == 0
                && chatKey != null && enc;
        // Зашифрованное письмо показываем расшифрованным текстом: исходный
        // HTML (например, обёртка тепловой карты) иначе перекрыл бы его
        // в пузыре чата и получатель видел бы только служебный отчёт.
        mm.html = enc ? "" : HtmlText.clean(htmlSrc);

        if (existingId > 0) {
            // Перечитываем письмо, у которого раньше не распознался отправитель.
            mm.id = existingId;
            if (!db.updateMessage(existingId, mm)) {
                if (raw != null) raw.delete();
                return false;
            }
            db.deleteAttachmentsFor(existingId);
            for (AttachmentInfo ai : atts) {
                ai.messageId = existingId;
                db.addAttachment(ai);
            }
            boolean allAtt = AttachStore.autoFetch(ctx, db, mm, existingId);
            if (folderKind == FOLDER_INBOX && enc && decryptedOk && allAtt
                    && AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;
            Log.d(TAG, "repaired " + a.email + " " + folder + " #" + uid + " -> " + peerEmail);
            if (raw != null && rawPath == null) raw.delete();
            return true;
        }

        if (db.isThreadDeleted(mm.threadKey, mm.date)) {
            if (raw != null) raw.delete();
            return false;
        }

        // Своё отправленное письмо уже лежит в базе локальной копией (uid<0).
        // Сервер (особенно Gmail) может переписать Message-ID, поэтому склеиваем
        // не по нему, а по аккаунту, ветке, теме и времени: иначе в чате два пузыря.
        if (outgoing) {
            long localId = db.findLocalSentByMsgid(a.id, mm.threadKey, mm.msgid);
            if (localId <= 0) {
                localId = db.findLocalSent(a.id, mm.threadKey, subject, date);
            }
            if (localId > 0) {
                db.adoptSent(localId, folder, uid, mm.msgid, date, rawPath);
                Log.d(TAG, "adopted " + a.email + " " + folder + " #" + uid + " -> " + localId);
                return false;
            }
        }

        long id = db.insertMessage(mm);
        if (id <= 0) {
            if (raw != null) raw.delete();
            return false;
        }
        for (AttachmentInfo ai : atts) {
            ai.messageId = id;
            db.addAttachment(ai);
        }
        mm.id = id;
        boolean allAtt = AttachStore.autoFetch(ctx, db, mm, id);
        if (folderKind == FOLDER_INBOX && enc && decryptedOk && allAtt
                && AttachStore.cleanupEncrypted(ctx)) cleanupMail[0] = true;

        // Подтверждаем доставку только в личном зашифрованном диалоге.
        // Ответ — служебное письмо с заголовком, в чате он не появляется.
        if (folderKind == FOLDER_INBOX && !outgoing && !fromSelf
                && deliveryRequestFor.length() > 0
                && groupHeader.length() == 0 && chatKey != null && enc
                && peerEmail.length() > 0 && receiptsEnabled(ctx, db, msgThread)) {
            final Account fa = a;
            final String fTo = peerEmail;
            final String fThread = msgThread;
            final String fKey = chatKey;
            String[] fm = db.chatMarkers(msgThread);
            final String fMb = fm == null ? null : fm[0];
            final String fMe = fm == null ? null : fm[1];
            final String fReceipt = deliveryRequestFor;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    sendDeliveryReceipt(ctx, db, fa, fTo, fThread, fKey, fMb, fMe, fReceipt);
                }
            }).start();
        }
        return true;
    }

    /** Загружает сохранённое письмо целиком из files/raw. */
    public static MimeMessage loadRaw(String rawPath) throws Exception {
        Session s = Session.getInstance(new Properties());
        FileInputStream fis = new FileInputStream(rawPath);
        try {
            return new MimeMessage(s, fis);
        } finally {
            fis.close();
        }
    }

    /**
     * Имя файла из первых байт шифрованного контейнера — без проверки тега
     * (значение показывается в чате; проверка будет при скачивании).
     */
    public static String peekEncName(String rawPath, int part, String key) {
        if (rawPath == null || key == null) return null;
        try {
            MimeMessage m = loadRaw(rawPath);
            Part p = findPart(m, new int[]{0}, part);
            if (p == null) return null;
            byte[] head = new byte[16384];
            int len = 0;
            InputStream in = p.getInputStream();
            try {
                int n;
                while (len < head.length && (n = in.read(head, len, head.length - len)) > 0) {
                    len += n;
                }
            } finally {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            return E2EAttach.peekName(head, key);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- разбор MIME ----------------

    /** Адрес-«локальная часть» без @: MAILER-DAEMON, cron, postmaster. */
    private static boolean validLocalPeer(String s) {
        if (s == null) return false;
        String v = s.trim();
        if (v.length() < 2 || v.length() > 64) return false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == '+';
            if (!ok) return false;
        }
        return true;
    }

    /** Последняя попытка вытащить отправителя: заголовки From/Sender/Return-Path. */
    private static String senderToken(Message m) {
        String[] names = {"From", "Sender", "Return-Path", "Reply-To"};
        for (String name : names) {
            String v = hdr(m, name).trim();
            if (v.length() == 0) continue;
            int cut = v.indexOf(',');
            if (cut >= 0) v = v.substring(0, cut);
            cut = v.indexOf(';');
            if (cut >= 0) v = v.substring(0, cut);
            v = v.trim();
            if (v.length() > 1 && v.charAt(0) == '<' && v.charAt(v.length() - 1) == '>') {
                v = v.substring(1, v.length() - 1).trim();
            }
            if (validLocalPeer(v)) return v;
        }
        return "";
    }

    /** Первый настоящий адрес: группы раскрываются, пустые и групповые строки пропускаются. */
    private static InternetAddress pickAddress(Address[] arr, String skip) {
        if (arr == null) return null;
        for (Address a : arr) {
            if (a == null) continue;
            InternetAddress ia = toAddress(a);
            if (ia == null) continue;
            if (ia.isGroup()) {
                InternetAddress[] members = null;
                try {
                    members = ia.getGroup(false);
                } catch (Exception ignored) {
                }
                if (members != null) {
                    InternetAddress m = pickAddress(members, skip);
                    if (m != null) return m;
                }
                continue;
            }
            String addr = ia.getAddress();
            if (addr == null) continue;
            addr = addr.trim();
            if (addr.indexOf('@') <= 0) continue;
            if (skip != null && addr.equalsIgnoreCase(skip)) continue;
            return ia;
        }
        return null;
    }

    private static InternetAddress headerAddress(Message m, String name) {
        try {
            String[] v = m.getHeader(name);
            if (v == null || v.length == 0) return null;
            StringBuilder sb = new StringBuilder();
            for (String s : v) {
                if (s == null) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(s);
            }
            if (sb.length() == 0) return null;
            return pickAddress(InternetAddress.parse(sb.toString(), false), null);
        } catch (Exception e) {
            return null;
        }
    }

    /** Точное совпадение адреса (в том числе внутри группы), без поиска подстроки. */
    private static boolean mentions(Address[] arr, String email) {
        if (arr == null || email == null || email.length() == 0) return false;
        for (Address a : arr) {
            if (a == null) continue;
            InternetAddress ia = toAddress(a);
            if (ia == null) continue;
            if (ia.isGroup()) {
                InternetAddress[] members = null;
                try {
                    members = ia.getGroup(false);
                } catch (Exception ignored) {
                }
                if (members != null && mentions(members, email)) return true;
                continue;
            }
            String addr = ia.getAddress();
            if (addr != null && addr.trim().equalsIgnoreCase(email)) return true;
        }
        return false;
    }

    /** Отправка технического подтверждения доставки в личном шифрованном диалоге. */
    private static void sendDeliveryReceipt(final Context ctx, final Db db, final Account a,
                                            final String to, final String threadKey,
                                            final String key, final String mb, final String me,
                                            final String receiptFor) {
        try {
            sendInternal(ctx, db, a, to, "", "", null, "", "", 1, threadKey, null,
                    key, mb, me, false, null, receiptFor, null, null, null, null);
        } catch (Exception e) {
            Log.w(TAG, "delivery receipt: " + e);
            try {
                db.log(L.t("Доставка"), L.t("Не удалось отправить подтверждение: ")
                        + describe(e));
            } catch (Exception ignored) {
            }
        }
    }

    /** Отправляет отчёт о прочтении, если собеседник попросил об этом. */
    private static void sendReadReceipt(final Context ctx, final Db db, final Account a,
                                        final String to, final String threadKey,
                                        final String key, final String mb, final String me,
                                        final String receiptFor) throws Exception {
        sendInternal(ctx, db, a, to, "", "", null, "", "", 1, threadKey, null,
                key, mb, me, false, null, null, receiptFor, null, null, null);
    }

    /**
     * Ответить на отложенные запросы прочтения в личном шифрованном чате.
     * Вызывается, когда пользователь действительно дочитал чат до конца.
     */
    public static void sendPendingReadReceipts(final Context ctx, final Db db,
                                               final long accountId, final String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return;
        if (threadKey.indexOf("|group:") >= 0) return;
        if (!receiptsEnabled(ctx, db, threadKey)) return;
        final List<MailMessage> pending = db.pendingReadReceipts(threadKey);
        if (pending.isEmpty()) return;
        final Account a = db.account(accountId);
        final String key = db.chatKey(threadKey);
        if (a == null || key == null) return;
        String[] fm = db.chatMarkers(threadKey);
        final String mb = fm == null ? null : fm[0];
        final String me = fm == null ? null : fm[1];
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (MailMessage mm : pending) {
                    if (mm == null || mm.msgid == null || mm.msgid.length() == 0
                            || mm.peerEmail == null || mm.peerEmail.trim().length() == 0) {
                        continue;
                    }
                    try {
                        sendReadReceipt(ctx, db, a, mm.peerEmail, threadKey, key, mb, me, mm.msgid);
                        db.clearReadRequest(mm.id);
                    } catch (Exception e) {
                        Log.w(TAG, "read receipt: " + e);
                        try {
                            db.log(L.t("Прочтение"), L.t("Не удалось отправить отчёт о прочтении: ")
                                    + describe(e));
                        } catch (Exception ignored) {
                        }
                        break;
                    }
                }
            }
        }).start();
    }

    /** В групповом письме seed маскировки мог прийти раньше приглашения. */
    private static void applyHeaderMask(Db db, String threadKey, String value) {
        if (db == null || threadKey == null || threadKey.length() == 0
                || value == null || value.trim().length() == 0) return;
        if (db.chatKey(threadKey) == null) return;
        String v = value.trim();
        int bar = v.indexOf('|');
        if (bar >= 0) v = v.substring(0, bar).trim();
        int colon = v.indexOf(':');
        String idPart = colon >= 0 ? v.substring(0, colon).trim() : v;
        String seed = colon >= 0 ? v.substring(colon + 1).trim() : "";
        int id;
        try {
            id = Integer.parseInt(idPart);
        } catch (Exception e) {
            return;
        }
        if (id == 0) {
            try {
                if (db.maskDict(threadKey) != 0) db.setMask(threadKey, 0, null);
            } catch (Exception ignored) {
            }
            return;
        }
        if (id < 1 || id > Mask.IDS.length || !Mask.validSeed(seed)) return;
        try {
            if (db.maskDict(threadKey) != id || !seed.equals(db.maskSeed(threadKey))) {
                db.setMask(threadKey, id, seed);
            }
        } catch (Exception ignored) {
        }
    }

    /** Реальное время отправки письма в epoch UTC (0 — не удалось определить). */
    private static long realSentTime(Message src) {
        if (src == null) return 0;
        try {
            String h = hdr(src, "X-DevMail-Sent").trim();
            if (h.length() > 0) {
                int sp = h.indexOf(' ');
                if (sp < 0) sp = h.indexOf(';');
                String epoch = sp > 0 ? h.substring(0, sp) : h;
                long v = Long.parseLong(epoch.trim());
                if (v > 0) return v;
            }
        } catch (Exception ignored) {
        }
        try {
            Date d = src.getSentDate();
            if (d != null) return d.getTime();
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static String hdr(Message m, String name) {
        try {
            String[] v = m.getHeader(name);
            if (v == null) return "";
            StringBuilder sb = new StringBuilder();
            for (String s : v) {
                if (s == null) continue;
                if (sb.length() > 0) sb.append(" | ");
                sb.append(s);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String fmt(long t) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date(t));
    }

    private static InternetAddress toAddress(Address a) {
        try {
            if (a instanceof InternetAddress) return (InternetAddress) a;
            return new InternetAddress(a.toString());
        } catch (Exception e) {
            return new InternetAddress();
        }
    }

    private static String decode(String s) {
        if (s == null) return "";
        try {
            return MimeUtility.decodeText(s);
        } catch (Exception e) {
            return s;
        }
    }

    private static String text(Part p) throws Exception {
        Object c = p.getContent();
        if (c instanceof String) return (String) c;
        if (c instanceof InputStream) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream in = (InputStream) c;
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            String cs = "UTF-8";
            try {
                ContentType ct = new ContentType(p.getContentType());
                String pcs = ct.getParameter("charset");
                if (pcs != null && pcs.trim().length() > 0) cs = pcs.trim();
            } catch (Exception ignored) {
            }
            try {
                return new String(bos.toByteArray(), cs);
            } catch (Exception e) {
                return new String(bos.toByteArray(), "UTF-8");
            }
        }
        return c == null ? "" : c.toString();
    }

    private static void walk(Part p, int[] counter, StringBuilder plain, StringBuilder html,
                             List<AttachmentInfo> atts) throws Exception {
        int idx = counter[0]++;
        String fname = null;
        try {
            fname = p.getFileName();
        } catch (Exception ignored) {
        }
        String disp = null;
        try {
            disp = p.getDisposition();
        } catch (Exception ignored) {
        }
        boolean attach = fname != null && fname.length() > 0
                || Part.ATTACHMENT.equalsIgnoreCase(disp);

        if (attach) {
            AttachmentInfo ai = new AttachmentInfo();
            ai.part = idx;
            ai.name = decode(fname);
            if (ai.name == null || ai.name.trim().length() == 0) ai.name = L.t("вложение");
            try {
                ai.mime = p.getContentType();
            } catch (Exception ignored) {
            }
            try {
                ai.size = p.getSize();
            } catch (Exception ignored) {
            }
            atts.add(ai);
            return;
        }
        if (p.isMimeType("text/plain")) {
            plain.append(text(p)).append('\n');
        } else if (p.isMimeType("text/html")) {
            html.append(text(p));
        }
        if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                walk(mp.getBodyPart(i), counter, plain, html, atts);
            }
        }
    }

    private static Part findPart(Part p, int[] counter, int target) throws Exception {
        int idx = counter[0]++;
        if (idx == target) return p;
        if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                Part found = findPart(mp.getBodyPart(i), counter, target);
                if (found != null) return found;
            }
        }
        return null;
    }

    static String htmlToText(String html) {
        return HtmlText.text(html);
    }

    /**
     * После получения приглашения расшифровываем групповые письма, которые
     * успели прийти раньше ключа. Служебные (без текста) и реакции убираем.
     */
    public static void retryGroupPending(Context ctx, Db db, Account a, String thread, String key) {
        if (ctx == null || db == null || a == null || thread == null || key == null) return;
        String[] mk = db.chatMarkers(thread);
        String seed = db.maskSeed(thread);
        for (MailMessage m : db.pendingEncrypted(thread)) {
            String raw = m.encRaw;
            if (raw == null || raw.length() == 0) continue;
            String plain = mk == null ? E2E.decryptBlock(key, raw)
                    : E2E.decryptBlock(key, raw, mk[0], mk[1]);
            if (plain == null || plain.length() == 0) {
                plain = Mask.tryDecodeHtml(key, raw);
            }
            if (plain == null || plain.length() == 0) {
                plain = Mask.tryDecode(key, seed, raw);
            }
            if (plain == null || plain.length() == 0) continue;
            GroupChat.GroupMessage gm = GroupChat.parseMessage(plain);
            if (gm == null) continue;
            if (gm.members != null && !gm.members.isEmpty()) {
                db.addGroupMembers(thread, gm.members);
            }
            if (gm.name != null && gm.name.length() > 0) db.renameGroup(thread, gm.name);
            java.util.List<MailGroup.Member> me = new ArrayList<MailGroup.Member>();
            me.add(new MailGroup.Member(a.email, a.title(), true));
            db.addGroupMembers(thread, me);
            GroupChat.applyMedia(ctx, db, thread, gm.avatar, gm.background,
                    gm.clearAvatar, gm.clearBackground);
            String sender = gm.sender == null || gm.sender.length() == 0
                    ? m.peerEmail : gm.sender;
            String senderName = gm.senderName == null || gm.senderName.length() == 0
                    ? m.peerName : gm.senderName;
            GroupChat.applyMemberProfile(ctx, db, thread, sender, senderName,
                    gm.senderAvatar, gm.clearSenderAvatar);
            if (gm.leaveEmail.length() > 0 && gm.sender.length() > 0
                    && gm.leaveEmail.equalsIgnoreCase(gm.sender)) {
                db.removeGroupMember(thread, gm.leaveEmail);
            }
            if (sender.length() > 0 && !sender.equalsIgnoreCase(a.email)
                    && !db.isGroupMember(thread, sender)) {
                db.deleteMessage(m.id);
                continue;
            }
            if (gm.reactionTarget != null && gm.reactionTarget.length() > 0) {
                db.setReaction(a.id, thread, gm.reactionTarget, sender, gm.reactionEmoji);
                db.deleteMessage(m.id);
                continue;
            }
            String body = gm.text == null ? "" : gm.text;
            if (body.length() == 0 && !m.hasAttach) {
                db.deleteMessage(m.id);
                continue;
            }
            String snip = body.replace('\n', ' ').replace('\r', ' ')
                    .replaceAll("\\s+", " ").trim();
            if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
            db.updateGroupDecrypted(m.id, body, snip, senderName, sender, "",
                    gm.quoteAuthor, gm.quoteText);
        }
    }

    /**
     * Старые реакции, отправленные до появления стабильного X-DevMail-Mid,
     * ссылались на локальный Message-ID отправителя. Сервер мог его
     * переписать, поэтому ищем сообщение в том же чате по времени, автору
     * и ключевому хешу первой строки. Точное совпадение всегда в приоритете.
     */
    private static String resolveDirectReactionTarget(Db db, String threadKey,
                                                      GroupChat.DirectReaction r,
                                                      boolean reactionOutgoing,
                                                      String chatKey) {
        if (r == null || r.target == null || r.target.length() == 0) return "";
        List<MailMessage> msgs = db.thread(threadKey);
        if (msgs == null || msgs.isEmpty()) return r.target;
        for (MailMessage m : msgs) {
            if (m.msgid != null && m.msgid.equals(r.target)) return r.target;
        }
        if (r.targetDate <= 0) return r.target;
        boolean wantOutgoing = reactionOutgoing ? r.targetOutgoing : !r.targetOutgoing;
        boolean haveHash = r.targetLineHash != null && r.targetLineHash.length() > 0
                && chatKey != null;
        long window = haveHash ? 24L * 60 * 60 * 1000 : 10L * 60 * 1000;
        MailMessage best = null;
        long bestDiff = Long.MAX_VALUE;
        for (MailMessage m : msgs) {
            if (m == null || m.outgoing != wantOutgoing) continue;
            if (m.msgid == null || m.msgid.length() == 0) continue;
            long diff = Math.abs(m.date - r.targetDate);
            if (diff > window) continue;
            if (haveHash && !r.targetLineHash.equals(E2E.lineDigest(
                    chatKey, GroupChat.reactionLine(m.body)))) {
                continue;
            }
            if (diff < bestDiff) {
                best = m;
                bestDiff = diff;
            }
        }
        return best == null ? r.target : best.msgid;
    }

    // ---------------- отправка ----------------

    public static void send(Context ctx, Db db, Account a, String to, String subject, String body,
                            File attach) throws Exception {
        send(ctx, db, a, to, subject, body, singleFile(attach), "", "", 0);
    }

    /** @return Message-ID отправленного письма (нужен для галочек в чате). */
    public static String send(Context ctx, Db db, Account a, String to, String subject, String body,
                              File attach, String quoteAuthor, String quoteText, long localId) throws Exception {
        return send(ctx, db, a, to, subject, body, singleFile(attach), quoteAuthor, quoteText, localId);
    }

    /** Несколько вложений без цитаты. */
    public static void send(Context ctx, Db db, Account a, String to, String subject, String body,
                            List<File> attach) throws Exception {
        send(ctx, db, a, to, subject, body, attach, "", "", 0);
    }

    /** То же, но с несколькими вложениями (например, «Поделиться» из галереи). */
    public static String send(Context ctx, Db db, Account a, String to, String subject, String body,
                              List<File> attach, String quoteAuthor, String quoteText, long localId) throws Exception {
        return sendInternal(ctx, db, a, to, subject, body, attach, quoteAuthor, quoteText,
                localId, null, null, null, null, null, true, null, null, null, null, null, null);
    }

    /**
     * Групповое письмо: шифруется общим ключом группы, несёт Chat-Group-ID.
     * Получатели — несколько адресов в To; копия у отправителя уже создана
     * вызывающим кодом (localId>0).
     */
    public static String sendGroup(Context ctx, Db db, Account a, String to, String subject,
                                   String body, List<File> attach, long localId,
                                   String cryptThread, String groupId) throws Exception {
        if (cryptThread == null || cryptThread.length() == 0) {
            throw new Exception(L.t("Групповой чат не настроен"));
        }
        if (db.chatKey(cryptThread) == null) {
            throw new Exception(L.t("Нет общего ключа группы"));
        }
        // В группе шифрование обязательно: выключить его нельзя.
        if (!db.encEnabled(cryptThread)) db.setEncEnabled(cryptThread, true);
        String groupThread = cryptThread;
        return sendInternal(ctx, db, a, to, subject, body, attach, "", "", localId,
                groupThread, groupId, null, null, null, true, null, null, null, null, null, null);
    }

    /** Служебное письмо: просим собеседника удалить сообщение с указанным Message-ID. */
    public static String sendDeleteFor(Context ctx, Db db, Account a, String to,
                                       String targetMsgid, long localId, String cryptThread,
                                       String groupId) throws Exception {
        return sendInternal(ctx, db, a, to, "", "", null, "", "", localId,
                cryptThread, groupId, null, null, null, false, null, null, null,
                targetMsgid, null, null);
    }

    /** Служебное письмо с новой версией отправленного сообщения и его вложениями. */
    public static String sendEditFor(Context ctx, Db db, Account a, String to, String body,
                                     List<File> attach, long localId, String cryptThread,
                                     String groupId, String targetMsgid) throws Exception {
        return sendInternal(ctx, db, a, to, "", body, attach, "", "", localId,
                cryptThread, groupId, null, null, null, false, null, null, null,
                null, targetMsgid, null);
    }

    /**
     * Короткое служебное письмо: просим собеседника очистить весь диалог.
     * Тело не задаём — вся команда в одном заголовке X-DevMail-Clear: 1.
     */
    public static String sendClearFor(Context ctx, Db db, Account a, String to,
                                      long localId, String cryptThread, String groupId) throws Exception {
        return sendInternal(ctx, db, a, to, "", "", null, "", "", localId,
                cryptThread, groupId, null, null, null, false, null, null, null,
                null, null, "1");
    }

    /**
     * Служебное письмо, зашифрованное явно переданным ключом. Нужно для
     * быстрого сопряжения: у получателя ещё нет постоянного ключа, но есть
     * транспортный ключ из ссылки. Локальная копия не создаётся.
     */
    public static String sendWithKey(Context ctx, Db db, Account a, String to, String body,
                                     String key, String mb, String me) throws Exception {
        return sendWithKey(ctx, db, a, to, body, key, mb, me, null);
    }

    /** То же, но с явным техническим заголовком маскировки (команда смены маски). */
    static String sendWithKey(Context ctx, Db db, Account a, String to, String body,
                              String key, String mb, String me, String maskHeader) throws Exception {
        if (key == null || !E2E.validKey(key)) throw new Exception(L.t("Нет ключа"));
        return sendInternal(ctx, db, a, to, "", body, null, "", "", 1, null, null,
                key, mb, me, false, maskHeader, null, null, null, null, null);
    }

    private static String sendInternal(Context ctx, Db db, Account a, String to, String subject,
                                       String body, List<File> attach, String quoteAuthor,
                                       String quoteText, long localId, String cryptThread,
                                       String groupId, String overrideKey, String overrideMb,
                                       String overrideMe, boolean requestDelivery,
                                       String maskHeader, String deliveryReceipt,
                                       String readReceipt, String deleteFor,
                                       String editFor, String clearFor) throws Exception {
        List<File> files = attach == null ? new ArrayList<File>() : attach;
        if (a.smtpHost == null || a.smtpHost.trim().isEmpty()) throw new Exception(L.t("не задан SMTP-сервер"));
        String text = body == null ? "" : body;
        String full = text;
        if (quoteText != null && quoteText.trim().length() > 0) {
            StringBuilder q = new StringBuilder("\n\n");
            if (quoteAuthor != null && quoteAuthor.trim().length() > 0) {
                q.append(quoteAuthor.trim()).append(L.t(" писал(а):\n"));
            }
            for (String line : quoteText.split("\n")) {
                q.append("> ").append(line).append('\n');
            }
            full = text + q;
        }

        // Сквозное шифрование: если с получателем согласован ключ и шифрование
        // включено, в письмо уходят только шифротексты — тело и все вложения
        // (вложения как .txt-контейнеры). Тема всегда заменяется нейтральной
        // обложкой WIRE_SUBJECT, поэтому название чата в неё не попадает.
        String peerForKey = to == null ? "" : to.trim();
        int ltKey = peerForKey.lastIndexOf('<');
        int gtKey = peerForKey.lastIndexOf('>');
        if (ltKey >= 0 && gtKey > ltKey) peerForKey = peerForKey.substring(ltKey + 1, gtKey).trim();
        String threadForKey = cryptThread != null ? cryptThread
                : a.id + "|" + peerForKey.toLowerCase(java.util.Locale.ROOT);
        String cryptKey = overrideKey != null ? overrideKey : db.chatKey(threadForKey);
        boolean enc = false;
        boolean htmlWire = false;
        String wire = full;
        List<File> wireFiles = new ArrayList<File>(files);
        List<File> tmpContainers = new ArrayList<File>();
        int usedMask = 0;
        String usedMaskSeed = "";
        int activeMaskId = 0;
        String activeMaskSeed = "";
        if (cryptKey != null && (overrideKey != null || db.encEnabled(threadForKey))) {
            long totalRaw = 0;
            for (File f : files) {
                if (f != null && f.exists()) totalRaw += f.length();
            }
            long limRaw = E2EAttach.maxRawFor(a.smtpHost);
            if (totalRaw > limRaw) {
                throw new Exception(L.t("Вложения больше ") + E2EAttach.mb(limRaw)
                        + L.t(" МБ — сервер не пропустит письмо после шифрования и base64"));
            }
            if (!files.isEmpty()) {
                File dir = new File(ctx.getCacheDir(), "enc");
                if (!dir.exists()) dir.mkdirs();
                wireFiles = new ArrayList<File>();
                for (File f : files) {
                    if (f == null || !f.exists()) continue;
                    File box = new File(dir, E2EAttach.containerName());
                    E2EAttach.seal(f, box, cryptKey, f.getName());
                    wireFiles.add(box);
                    tmpContainers.add(box);
                }
            }
            int maskId = overrideKey == null ? db.maskDict(threadForKey) : 0;
            String maskSeed = overrideKey == null ? db.maskSeed(threadForKey) : null;
            activeMaskId = maskId;
            activeMaskSeed = maskSeed == null ? "" : maskSeed;
            String masked = null;
            if (maskId == Mask.HTML) {
                masked = Mask.encodeHtml(cryptKey, full);
                if (masked != null) {
                    htmlWire = true;
                } else {
                    db.log(L.t("Маскировка"), L.t("Письмо не влезло в тепловую карту — "
                            + "отправлено обычным шифрованным блоком"));
                }
            } else if (maskId >= 1 && maskId <= Mask.IDS.length && maskSeed != null) {
                masked = Mask.encode(cryptKey, maskId, maskSeed, full);
                if (masked == null) {
                    db.log(L.t("Маскировка"), L.t("Маскировка не подошла — отправлено "
                            + "обычным шифрованным блоком"));
                }
            }
            if (masked != null) {
                wire = masked;
                usedMask = maskId;
                usedMaskSeed = maskSeed == null ? "" : maskSeed;
            } else {
                String[] mk = null;
                if (overrideKey != null) {
                    if (overrideMb != null && overrideMe != null
                            && E2E.isValidMarkers(overrideMb, overrideMe)) {
                        mk = new String[]{overrideMb, overrideMe};
                    }
                } else {
                    mk = db.chatMarkers(threadForKey);
                    if (mk == null) mk = db.ensureMarkers(threadForKey);
                }
                String block = mk == null ? E2E.encryptBlock(cryptKey, full)
                        : E2E.encryptBlock(cryptKey, full, mk[0], mk[1]);
                if (block == null) throw new Exception(L.t("Не удалось зашифровать письмо"));
                wire = block;
            }
            enc = true;
        }

        // Реальное время отправки фиксируем один раз. В письме оно уходит
        // техническим заголовком в UTC (epoch + ISO), чтобы получатель не
        // зависел от времени, когда сервер положил письмо в папку.
        long sentAt = System.currentTimeMillis();
        String msgid = "<" + sentAt + "." + Math.abs(a.id)
                + "@" + domain(a.email) + ">";
        try {
        Session s = Session.getInstance(props(a));
        MimeMessage m = new MimeMessage(s);
        m.setFrom(new InternetAddress(a.email));
        m.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to, false));
        m.setSubject(WIRE_SUBJECT, "UTF-8");
        m.setSentDate(new Date(sentAt));
        m.setHeader("Message-ID", msgid);
        m.setHeader("X-DevMail-Mid", msgid);
        m.setHeader("X-DevMail-Sent", sentAt + " "
                + java.time.Instant.ofEpochMilli(sentAt).toString());
        if (groupId != null && groupId.length() > 0) {
            m.setHeader("Chat-Group-ID", groupId);
        }
        // Маска может разойтись по времени с командой/приглашением. Кладём
        // использованный набор и seed в заголовок, чтобы получатель смог снять
        // маску именно этим письмом — и в группе, и в личном диалоге.
        // В личном зашифрованном диалоге сообщаем и текущее состояние (в том
        // числе «выключено»), чтобы смена маски доходила даже без команды.
        boolean direct = groupId == null || groupId.length() == 0;
        String maskValue = maskHeader;
        if (maskValue == null && usedMask >= 1 && usedMask <= Mask.IDS.length
                && Mask.validSeed(usedMaskSeed)) {
            maskValue = usedMask + ":" + usedMaskSeed;
        } else if (maskValue == null && requestDelivery && direct && enc) {
            if (activeMaskId >= 1 && activeMaskId <= Mask.IDS.length
                    && Mask.validSeed(activeMaskSeed)) {
                maskValue = activeMaskId + ":" + activeMaskSeed;
            } else {
                maskValue = "0";
            }
        }
        if (maskValue != null && maskValue.length() > 0) {
            m.setHeader("X-DevMail-Mask", maskValue);
        }
        // Запрос подтверждения доставки — только для зашифрованного
        // личного диалога. В группы и обычные письма его не добавляем.
        if (requestDelivery && direct && enc && groupId == null) {
            m.setHeader("X-DevMail-Delivery-Request", msgid);
            m.setHeader("X-DevMail-Read-Request", msgid);
        }
        if (deliveryReceipt != null && deliveryReceipt.length() > 0) {
            m.setHeader("X-DevMail-Delivery-Receipt", deliveryReceipt);
        }
        if (readReceipt != null && readReceipt.length() > 0) {
            m.setHeader("X-DevMail-Read-Receipt", readReceipt);
        }
        if (deleteFor != null && deleteFor.length() > 0) {
            m.setHeader("X-DevMail-Delete-For", deleteFor);
        }
        if (editFor != null && editFor.length() > 0) {
            m.setHeader("X-DevMail-Edit-For", editFor);
        }
        if (clearFor != null && clearFor.length() > 0) {
            m.setHeader("X-DevMail-Clear", clearFor);
        }

        if (!wireFiles.isEmpty()) {
            MimeBodyPart textPart = new MimeBodyPart();
            if (htmlWire) {
                textPart.setContent(wire, "text/html; charset=UTF-8");
            } else {
                textPart.setText(wire, "UTF-8");
            }
            Multipart mp = new MimeMultipart("mixed");
            mp.addBodyPart(textPart);
            for (File f : wireFiles) {
                if (f == null || !f.exists()) continue;
                MimeBodyPart filePart = new MimeBodyPart();
                filePart.attachFile(f);
                filePart.setFileName(f.getName());
                if (enc) {
                    // Контейнер: нейтральный тип и бессмысленное имя, чтобы
                    // сервер не видел ни настоящего типа, ни имени файла.
                    filePart.setHeader("Content-Type", E2EAttach.CONTAINER_MIME + "; name=\"" + f.getName() + "\"");
                    filePart.setDisposition(Part.ATTACHMENT);
                    // Имя нужно и в Content-Disposition: часть серверов/клиентов
                    // смотрит только туда и иначе показывает письмо без вложения.
                    filePart.setFileName(f.getName());
                    filePart.setHeader("Content-Transfer-Encoding", "base64");
                } else {
                    // Голосовые (.m4a и пр.) JavaMail по умолчанию отдаёт как
                    // application/octet-stream — ставим точный audio/* тип, чтобы
                    // другие клиенты показывали плеер, а не «файл».
                    String gn = f.getName().toLowerCase(java.util.Locale.ROOT);
                    int gd = gn.lastIndexOf('.');
                    if (gd > 0) {
                        String gmt = android.webkit.MimeTypeMap.getSingleton()
                                .getMimeTypeFromExtension(gn.substring(gd + 1));
                        if (gmt != null && gmt.startsWith("audio/")) {
                            filePart.setHeader("Content-Type", gmt);
                        }
                    }
                }
                mp.addBodyPart(filePart);
            }
            m.setContent(mp);
        } else if (htmlWire) {
            m.setContent(wire, "text/html; charset=UTF-8");
        } else {
            m.setText(wire, "UTF-8");
        }
        m.saveChanges();

        Transport t = transport(s, a);
        try {
            t.connect(a.smtpHost.trim(), a.smtpPort, a.username, a.password);
            t.sendMessage(m, m.getAllRecipients());
        } finally {
            try {
                t.close();
            } catch (Exception ignored) {
            }
        }
        } finally {
            for (File tf : tmpContainers) {
                try {
                    tf.delete();
                } catch (Exception ignored) {
                }
            }
        }

        // Из группового чата копия отправленного письма на сервере не нужна:
        // история живёт в приложении, а сервер не должен хранить переписку.
        if (deleteSentEnabled(ctx) || (groupId != null && groupId.length() > 0)
                || (enc && AttachStore.cleanupEncrypted(ctx))
                || (deliveryReceipt != null && deliveryReceipt.length() > 0)
                || (readReceipt != null && readReceipt.length() > 0)
                || (deleteFor != null && deleteFor.length() > 0)
                || (editFor != null && editFor.length() > 0)
                || (clearFor != null && clearFor.length() > 0)) {
            try {
                deleteSentFromServer(a, msgid);
                db.log(L.t("Отправленные"), L.t("Копия удалена с сервера: ") + msgid);
            } catch (Exception e) {
                // Письмо уже ушло; неудачное удаление не должно выглядеть как
                // ошибка отправки — просто оставляем копию на сервере.
                Log.w(TAG, "delete sent: " + e);
                db.log(L.t("Отправленные"), L.t("Не удалось удалить копию: ") + describe(e));
            }
        }

        if (localId <= 0 && groupId == null) {
            try {
                insertSent(ctx, db, a, to, subject, text, quoteAuthor, quoteText, files, msgid, enc);
            } catch (Exception e) {
                Log.w(TAG, "local copy: " + e);
            }
        }
        return msgid;
    }

    public static boolean deleteSentEnabled(Context ctx) {
        return ctx != null && ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
                .getBoolean("del_sent", false);
    }

    /**
     * Присылать ли отчёты о доставке/прочтении в личном шифрованном чате.
     * Общий переключатель можно переопределить для конкретного контакта.
     */
    private static boolean receiptsEnabled(Context ctx, Db db, String threadKey) {
        if (ctx == null) return false;
        try {
            if (db != null && threadKey != null && threadKey.length() > 0
                    && threadKey.indexOf("|group:") < 0
                    && db.isAlwaysReceipts(threadKey)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
                .getBoolean("receipts", true);
    }

    /**
     * Удаляет с сервера копию только что отправленного письма из «Отправленных».
     * Ищем по Message-ID, поэтому сервер должен его сохранять; если не нашёл —
     * ничего не трогаем. Best-effort: при любой ошибке копия просто остаётся.
     */
    private static void deleteSentFromServer(Account a, String msgid) throws Exception {
        if (msgid == null || msgid.length() == 0) return;
        Store store = openStore(a);
        try {
            Folders found = Folders.discover(store);
            if (found.sent == null || found.sent.length() == 0) return;
            Folder sf = store.getFolder(found.sent);
            if (sf == null) return;
            sf.open(Folder.READ_WRITE);
            try {
                Message[] hit = sf.search(new javax.mail.search.HeaderTerm("Message-ID", msgid));
                if (hit.length == 0) {
                    hit = sf.search(new javax.mail.search.HeaderTerm("X-DevMail-Mid", msgid));
                }
                if (hit.length == 0) return;
                for (Message m : hit) m.setFlag(Flags.Flag.DELETED, true);
                sf.expunge();
            } finally {
                close(sf);
            }
        } finally {
            try {
                store.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** Локальная копия отправленного письма (для чата и для склейки с папкой «Отправленные»). */
    private static void insertSent(Context ctx, Db db, Account a, String to, String subject, String body,
                                   String quoteAuthor, String quoteText, List<File> attach, String msgid,
                                   boolean enc) {
        String peer = to == null ? "" : to.trim();
        int lt = peer.lastIndexOf('<');
        int gt = peer.lastIndexOf('>');
        if (lt >= 0 && gt > lt) peer = peer.substring(lt + 1, gt).trim();
        if (peer.length() == 0) peer = to == null ? "" : to.trim();

        MailMessage m = new MailMessage();
        m.accountId = a.id;
        m.folder = "SENT";
        m.uid = -(System.currentTimeMillis());
        m.msgid = msgid;
        m.threadKey = a.id + "|" + peer.toLowerCase(java.util.Locale.ROOT);
        m.peerEmail = peer;
        m.subject = "";
        m.date = System.currentTimeMillis();
        String snip = body.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
        if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
        m.snippet = snip;
        m.body = body;
        m.seen = true;
        m.outgoing = true;
        m.hasAttach = attach != null && !attach.isEmpty();
        m.quoteAuthor = quoteAuthor == null ? "" : quoteAuthor;
        m.quoteText = quoteText == null ? "" : quoteText;
        m.enc = enc;
        m.state = MailMessage.ST_SENT;
        long id = db.insertMessage(m);
        if (id > 0 && attach != null) {
            for (File attachFile : attach) {
                if (attachFile == null) continue;
                AttachmentInfo ai = new AttachmentInfo();
                ai.messageId = id;
                ai.part = -1;
                ai.name = attachFile.getName();
                ai.size = attachFile.length();
                db.addAttachment(ai);
                try {
                    AttachStore.storeLocal(ctx, db, ai, attachFile);
                } catch (Exception e) {
                    Log.w(TAG, "local attach: " + e);
                }
            }
        }
    }

    private static List<File> singleFile(File f) {
        List<File> out = new ArrayList<File>();
        if (f != null) out.add(f);
        return out;
    }

    private static String domain(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        return at > 0 ? email.substring(at + 1) : "local";
    }

    // ---------------- вложения ----------------

    /**
     * Достаёт письмо с сервера по UID, если raw не сохранился (письмо больше лимита).
     * Нужно, чтобы вложение можно было скачать по нажатию в любой момент.
     */
    public static File refetchRaw(Context ctx, Db db, MailMessage msg) throws Exception {
        if (msg == null) throw new Exception(L.t("письмо не сохранено целиком"));
        if (msg.folder == null || msg.uid <= 0) {
            throw new Exception(L.t("письмо не сохранено целиком"));
        }
        Account a = db.account(msg.accountId);
        if (a == null) throw new Exception(L.t("аккаунт не найден"));
        Store store = null;
        Folder folder = null;
        try {
            store = openStore(a);
            folder = store.getFolder(msg.folder);
            if (folder == null) throw new Exception(L.t("папка не найдена"));
            folder.open(Folder.READ_ONLY);
            Message m = ((UIDFolder) folder).getMessageByUID(msg.uid);
            if (m == null) throw new Exception(L.t("письмо не найдено на сервере"));
            File dir = new File(ctx.getFilesDir(), "raw");
            if (!dir.exists()) dir.mkdirs();
            String fname = msg.accountId + "_" + msg.folder.replaceAll("[^A-Za-z0-9]", "_")
                    + "_" + msg.uid + ".eml";
            File raw = new File(dir, fname);
            FileOutputStream fos = new FileOutputStream(raw);
            try {
                m.writeTo(fos);
            } finally {
                fos.close();
            }
            msg.rawPath = raw.getAbsolutePath();
            db.setRawPath(msg.id, msg.rawPath);
            return raw;
        } finally {
            if (folder != null) close(folder);
            if (store != null) {
                try {
                    store.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Распаковывает MIME-часть вложения из сохранённого письма во временный файл. */
    public static File extractPart(Context ctx, MailMessage msg, AttachmentInfo att) throws Exception {
        if (msg.rawPath == null || !new File(msg.rawPath).exists()) {
            throw new Exception(L.t("письмо не сохранено целиком"));
        }
        Session s = Session.getInstance(new Properties());
        FileInputStream fis = new FileInputStream(msg.rawPath);
        MimeMessage m;
        try {
            m = new MimeMessage(s, fis);
        } finally {
            fis.close();
        }
        Part part = findPart(m, new int[]{0}, att.part);
        if (part == null) throw new Exception(L.t("вложение не найдено в письме"));

        File dir = new File(ctx.getCacheDir(), "out");
        if (!dir.exists()) dir.mkdirs();
        String name = att.name == null || att.name.trim().length() == 0 ? "file" : att.name;
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File out = new File(dir, name);
        InputStream in = part.getInputStream();
        OutputStream os = new FileOutputStream(out);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            os.close();
        }
        return out;
    }
}
