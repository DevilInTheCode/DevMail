package com.dsh.mail;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class Db extends SQLiteOpenHelper {

    private static final String NAME = "mail.db";
    private static final int VERSION = 25;

    private final Context appCtx;

    public Db(Context c) {
        super(c, NAME, null, VERSION);
        appCtx = c.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE accounts (id INTEGER PRIMARY KEY AUTOINCREMENT, label TEXT, email TEXT,"
                + " imap_host TEXT, imap_port INTEGER, imap_ssl INTEGER, smtp_host TEXT, smtp_port INTEGER,"
                + " smtp_ssl INTEGER, username TEXT, password TEXT, check_min INTEGER DEFAULT 15,"
                + " last_sync INTEGER DEFAULT 0, trust_all INTEGER DEFAULT 0)");
        d.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, account_id INTEGER,"
                + " folder TEXT, uid INTEGER, thread_key TEXT, peer_name TEXT, peer_email TEXT,"
                + " subject TEXT, date INTEGER, snippet TEXT, body TEXT, seen INTEGER DEFAULT 0,"
                + " outgoing INTEGER DEFAULT 0, raw_path TEXT, has_attach INTEGER DEFAULT 0, msgid TEXT,"
                + " quote_author TEXT, quote_text TEXT, state INTEGER DEFAULT 0, html TEXT,"
                + " enc INTEGER DEFAULT 0, enc_raw TEXT, delivered_at INTEGER DEFAULT 0,"
                + " read_at INTEGER DEFAULT 0, read_req INTEGER DEFAULT 0,"
                + " edited_at INTEGER DEFAULT 0, deleted_for_peer INTEGER DEFAULT 0)");
        d.execSQL("CREATE UNIQUE INDEX idx_msg ON messages(account_id, folder, uid)");
        d.execSQL("CREATE INDEX idx_thread ON messages(thread_key)");
        d.execSQL("CREATE UNIQUE INDEX idx_msgid ON messages(account_id, msgid)");
        d.execSQL("CREATE TABLE reads (thread_key TEXT PRIMARY KEY, ts INTEGER, last_id INTEGER DEFAULT 0)");
        d.execSQL("CREATE TABLE deleted_chats (thread_key TEXT PRIMARY KEY, ts INTEGER)");
        d.execSQL("CREATE TABLE cleared_chats (thread_key TEXT PRIMARY KEY, peer_email TEXT,"
                + " peer_name TEXT, account_id INTEGER, ts INTEGER)");
        d.execSQL("CREATE TABLE chat_names (thread_key TEXT PRIMARY KEY, name TEXT, bg TEXT)");
        d.execSQL("CREATE TABLE chat_flags (thread_key TEXT PRIMARY KEY, pinned INTEGER DEFAULT 0, muted INTEGER DEFAULT 0,"
                + " blocked INTEGER DEFAULT 0, accepted INTEGER DEFAULT 0, always_receipts INTEGER DEFAULT 0)");
        d.execSQL("CREATE TABLE attachments (id INTEGER PRIMARY KEY AUTOINCREMENT, message_id INTEGER,"
                + " part INTEGER, name TEXT, mime TEXT, size INTEGER, path TEXT,"
                + " state INTEGER DEFAULT 0, width INTEGER DEFAULT 0, height INTEGER DEFAULT 0,"
                + " enc INTEGER DEFAULT 0)");
        d.execSQL("CREATE TABLE crypto (thread_key TEXT PRIMARY KEY, key TEXT, peer_email TEXT,"
                + " enabled INTEGER DEFAULT 1, mb TEXT, me TEXT, mask_dict INTEGER DEFAULT 0,"
                + " mask_seed TEXT)");
        d.execSQL("CREATE TABLE groups (thread_key TEXT PRIMARY KEY, account_id INTEGER,"
                + " group_id TEXT, name TEXT, created INTEGER)");
        d.execSQL("CREATE TABLE group_members (thread_key TEXT, email TEXT, name TEXT,"
                + " invited INTEGER DEFAULT 0, added INTEGER, removed INTEGER DEFAULT 0,"
                + " PRIMARY KEY(thread_key, email))");
        d.execSQL("CREATE TABLE deleted_groups (thread_key TEXT PRIMARY KEY, ts INTEGER)");
        d.execSQL("CREATE TABLE reactions (thread_key TEXT, account_id INTEGER, target_msgid TEXT,"
                + " reactor TEXT, emoji TEXT, ts INTEGER, PRIMARY KEY(thread_key, target_msgid, reactor))");
        d.execSQL("CREATE TABLE quick_invites (account_id INTEGER PRIMARY KEY, key TEXT, created INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int oldV, int newV) {
        if (oldV < 19) {
            // Групповые чаты и реакции. Ключ группы хранится в crypto под
            // отдельным thread_key; здесь — только состав и название.
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS groups (thread_key TEXT PRIMARY KEY,"
                        + " account_id INTEGER, group_id TEXT, name TEXT, created INTEGER)");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS group_members (thread_key TEXT, email TEXT,"
                        + " name TEXT, invited INTEGER DEFAULT 0, added INTEGER,"
                        + " PRIMARY KEY(thread_key, email))");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS reactions (thread_key TEXT, account_id INTEGER,"
                        + " target_msgid TEXT, reactor TEXT, emoji TEXT, ts INTEGER,"
                        + " PRIMARY KEY(thread_key, target_msgid, reactor))");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 23) {
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN read_at INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN read_req INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 24) {
            try {
                d.execSQL("ALTER TABLE chat_flags ADD COLUMN always_receipts INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 25) {
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN edited_at INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN deleted_for_peer INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 22) {
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN delivered_at INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            // Раньше двойная галочка появлялась после копирования письма в
            // «Отправленные» на сервере. Это не доставка получателю: сбрасываем
            // старые такие отметки, оставляя только настоящие отчёты.
            try {
                d.execSQL("UPDATE messages SET state=3 WHERE outgoing=1 AND state=4"
                        + " AND (delivered_at IS NULL OR delivered_at=0)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 21) {
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS quick_invites (account_id INTEGER PRIMARY KEY,"
                        + " key TEXT, created INTEGER)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 20) {
            // Участник мог выйти из группы: помечаем его removed, чтобы старые
            // списки состава не могли вернуть контакт в получатели.
            try {
                d.execSQL("ALTER TABLE group_members ADD COLUMN removed INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS deleted_groups (thread_key TEXT PRIMARY KEY,"
                        + " ts INTEGER)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 18) {
            // Маскировка шифрованных писем под обычные фразы: набор слов и
            // seed перемешивания словаря живут в строке ключа диалога.
            try {
                d.execSQL("ALTER TABLE crypto ADD COLUMN mask_dict INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE crypto ADD COLUMN mask_seed TEXT");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 17) {
            // Очищенные диалоги: чат остаётся в списке с пустым состоянием.
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS cleared_chats (thread_key TEXT PRIMARY KEY,"
                        + " peer_email TEXT, peer_name TEXT, account_id INTEGER, ts INTEGER)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 16) {
            // Случайные метки-разделители шифрованного блока на каждый диалог.
            try {
                d.execSQL("ALTER TABLE crypto ADD COLUMN mb TEXT");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE crypto ADD COLUMN me TEXT");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 15) {
            // Шифрованные вложения: контейнер .bin, имя и тип внутри шифротекста.
            try {
                d.execSQL("ALTER TABLE attachments ADD COLUMN enc INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 14) {
            // Сквозное шифрование: признак «письмо зашифровано» и сырой блок
            // для повторной расшифровки после обмена ключом.
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN enc INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN enc_raw TEXT");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS crypto (thread_key TEXT PRIMARY KEY, key TEXT,"
                        + " peer_email TEXT, enabled INTEGER DEFAULT 1, mb TEXT, me TEXT)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 10) {
            // Групповые адреса вроде "hidden-recipients": ; попадали в peer_email
            // и превращались в отдельный чат с пустым именем. Такие письма
            // собираем в общую ветку «без собеседника».
            int bad = 0;
            try {
                Cursor c = d.rawQuery("SELECT COUNT(*) FROM messages WHERE thread_key<>'debug'"
                        + " AND (peer_email IS NULL OR peer_email NOT LIKE '%@%')", null);
                if (c.moveToFirst()) bad = c.getInt(0);
                c.close();
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("UPDATE messages SET peer_email='', peer_name='',"
                        + " thread_key = account_id || (CASE WHEN outgoing=1 THEN '|?out' ELSE '|?in' END)"
                        + " WHERE thread_key<>'debug' AND (peer_email IS NULL OR peer_email NOT LIKE '%@%')");
            } catch (Exception ignored) {
            }
            try {
                // Письма, где текст был пуст, а вложение есть, показываем именем файла.
                d.execSQL("UPDATE messages SET"
                        + " body = COALESCE((SELECT '📄 ' || a.name FROM attachments a"
                        + "   WHERE a.message_id=messages.id AND a.name IS NOT NULL AND a.name<>''"
                        + "   ORDER BY a.id LIMIT 1), body),"
                        + " snippet = COALESCE((SELECT '📄 ' || a.name FROM attachments a"
                        + "   WHERE a.message_id=messages.id AND a.name IS NOT NULL AND a.name<>''"
                        + "   ORDER BY a.id LIMIT 1), snippet)"
                        + " WHERE has_attach=1 AND (body IS NULL OR body=''"
                        + "   OR body LIKE '%пустое сообщение%'"
                        + "   OR body LIKE '%(empty message)%')");
            } catch (Exception ignored) {
            }
            if (bad > 0) {
                try {
                    appCtx.getSharedPreferences(L.PREF, Context.MODE_PRIVATE)
                            .edit().putInt("bad_peers", bad).apply();
                } catch (Exception ignored) {
                }
            }
        }
        if (oldV < 11) {
            // Совсем пустые письма без отправителя (сбой загрузки: ни заголовков,
            // ни текста, ни вложений) — это мусор, из-за него появлялись чаты
            // с пустым именем. Реальные письма не удаляем.
            int junk = 0;
            try {
                Cursor c = d.rawQuery("SELECT COUNT(*) FROM messages WHERE thread_key<>'debug'"
                        + " AND (peer_email IS NULL OR peer_email='')"
                        + " AND (subject IS NULL OR subject='')"
                        + " AND (body IS NULL OR body='' OR body LIKE '%пустое сообщение%'"
                        + "      OR body LIKE '%(empty message)%')"
                        + " AND has_attach=0 AND outgoing=0", null);
                if (c.moveToFirst()) junk = c.getInt(0);
                c.close();
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("DELETE FROM messages WHERE thread_key<>'debug'"
                        + " AND (peer_email IS NULL OR peer_email='')"
                        + " AND (subject IS NULL OR subject='')"
                        + " AND (body IS NULL OR body='' OR body LIKE '%пустое сообщение%'"
                        + "      OR body LIKE '%(empty message)%')"
                        + " AND has_attach=0 AND outgoing=0");
                d.execSQL("DELETE FROM attachments WHERE message_id NOT IN (SELECT id FROM messages)");
            } catch (Exception ignored) {
            }
            if (junk > 0) {
                try {
                    appCtx.getSharedPreferences(L.PREF, Context.MODE_PRIVATE)
                            .edit().putInt("empty_msgs", junk).apply();
                } catch (Exception ignored) {
                }
            }
        }
        if (oldV < 6) {
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS chat_names (thread_key TEXT PRIMARY KEY, name TEXT, bg TEXT)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 5) {
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN html TEXT");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 4) {
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS reads (thread_key TEXT PRIMARY KEY, ts INTEGER)");
                d.execSQL("CREATE TABLE IF NOT EXISTS deleted_chats (thread_key TEXT PRIMARY KEY, ts INTEGER)");
                d.execSQL("ALTER TABLE messages ADD COLUMN state INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("INSERT OR REPLACE INTO reads(thread_key, ts)"
                        + " SELECT thread_key, MAX(date) FROM messages GROUP BY thread_key");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 3) {
            try {
                d.execSQL("ALTER TABLE accounts ADD COLUMN trust_all INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 2) {
            try {
                d.execSQL("ALTER TABLE messages ADD COLUMN quote_author TEXT");
                d.execSQL("ALTER TABLE messages ADD COLUMN quote_text TEXT");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 8) {
            try {
                d.execSQL("CREATE TABLE IF NOT EXISTS chat_flags (thread_key TEXT PRIMARY KEY,"
                        + " pinned INTEGER DEFAULT 0, muted INTEGER DEFAULT 0)");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 9) {
            try {
                d.execSQL("ALTER TABLE attachments ADD COLUMN path TEXT");
                d.execSQL("ALTER TABLE attachments ADD COLUMN state INTEGER DEFAULT 0");
                d.execSQL("ALTER TABLE attachments ADD COLUMN width INTEGER DEFAULT 0");
                d.execSQL("ALTER TABLE attachments ADD COLUMN height INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 12) {
            try {
                d.execSQL("ALTER TABLE chat_flags ADD COLUMN blocked INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("ALTER TABLE chat_flags ADD COLUMN accepted INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
        }
        if (oldV < 13) {
            // Раньше «исходящим» считалось любое письмо с нашим адресом в From.
            // Письма, отправленные самому себе с другого клиента, приходили во
            // «Входящие», но выглядели как отправленные: без счётчика и без
            // разделителя непрочитанных. Возвращаем их во входящие и непрочитанные.
            List<String> keys = new ArrayList<String>();
            List<Long> mins = new ArrayList<Long>();
            try {
                Cursor c = d.rawQuery("SELECT thread_key, MIN(id) FROM messages"
                        + " WHERE outgoing=1 AND uid>0 AND upper(trim(folder))='INBOX'"
                        + " GROUP BY thread_key", null);
                while (c.moveToNext()) {
                    keys.add(c.getString(0));
                    mins.add(Long.valueOf(c.getLong(1)));
                }
                c.close();
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("UPDATE messages SET outgoing=0"
                        + " WHERE outgoing=1 AND uid>0 AND upper(trim(folder))='INBOX'");
            } catch (Exception ignored) {
            }
            for (int i = 0; i < keys.size(); i++) {
                String key = keys.get(i);
                long before = Math.max(0, mins.get(i).longValue() - 1);
                try {
                    ContentValues v = new ContentValues();
                    v.put("thread_key", key);
                    v.put("ts", 0);
                    v.put("last_id", before);
                    d.insertWithOnConflict("reads", null, v, SQLiteDatabase.CONFLICT_IGNORE);
                    d.execSQL("UPDATE reads SET last_id=? WHERE thread_key=? AND last_id>?",
                            new Object[]{Long.valueOf(before), key, Long.valueOf(before)});
                } catch (Exception ignored) {
                }
            }
        }
        if (oldV < 7) {
            // Счётчик «новых» теперь по id последнего просмотренного письма:
            // так он не зависит от чужого \Seen и от расхождения часов сервера.
            try {
                d.execSQL("ALTER TABLE reads ADD COLUMN last_id INTEGER DEFAULT 0");
            } catch (Exception ignored) {
            }
            try {
                d.execSQL("UPDATE reads SET last_id=COALESCE((SELECT MAX(m.id) FROM messages m"
                        + " WHERE m.thread_key=reads.thread_key AND m.date<=reads.ts),0)");
            } catch (Exception ignored) {
            }
        }
    }

    // ---------- accounts ----------

    public List<Account> accounts() {
        List<Account> out = new ArrayList<Account>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,label,email,imap_host,imap_port,imap_ssl,smtp_host,smtp_port,smtp_ssl,"
                        + "username,password,check_min,last_sync,trust_all FROM accounts ORDER BY id", null);
        try {
            while (c.moveToNext()) {
                Account a = new Account();
                a.id = c.getLong(0);
                a.label = c.getString(1);
                a.email = c.getString(2);
                a.imapHost = c.getString(3);
                a.imapPort = c.getInt(4);
                a.imapSsl = c.getInt(5) == 1;
                a.smtpHost = c.getString(6);
                a.smtpPort = c.getInt(7);
                a.smtpSsl = c.getInt(8) == 1;
                a.username = c.getString(9);
                a.password = Crypto.decrypt(c.getString(10));
                a.checkMin = c.getInt(11);
                a.lastSync = c.getLong(12);
                a.trustAll = c.getInt(13) == 1;
                out.add(a);
            }
        } finally {
            c.close();
        }
        return out;
    }

    public Account account(long id) {
        for (Account a : accounts()) if (a.id == id) return a;
        return null;
    }

    public long saveAccount(Account a) {
        ContentValues v = new ContentValues();
        v.put("label", a.label);
        v.put("email", a.email);
        v.put("imap_host", a.imapHost);
        v.put("imap_port", a.imapPort);
        v.put("imap_ssl", a.imapSsl ? 1 : 0);
        v.put("smtp_host", a.smtpHost);
        v.put("smtp_port", a.smtpPort);
        v.put("smtp_ssl", a.smtpSsl ? 1 : 0);
        v.put("username", a.username);
        v.put("password", Crypto.encrypt(a.password));
        v.put("check_min", a.checkMin);
        v.put("trust_all", a.trustAll ? 1 : 0);
        if (a.id > 0) {
            getWritableDatabase().update("accounts", v, "id=?", new String[]{String.valueOf(a.id)});
            return a.id;
        }
        return getWritableDatabase().insert("accounts", null, v);
    }

    /** Время последней успешной синхронизации аккаунта (0 — ещё не было). */
    public long lastSync(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT last_sync FROM accounts WHERE id=?", new String[]{String.valueOf(id)});
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } finally {
            c.close();
        }
        return 0;
    }

    public void deleteAccount(long id) {
        getWritableDatabase().delete("messages", "account_id=?", new String[]{String.valueOf(id)});
        getWritableDatabase().delete("accounts", "id=?", new String[]{String.valueOf(id)});
    }

    public void touchSync(long accountId, long ts) {
        ContentValues v = new ContentValues();
        v.put("last_sync", ts);
        getWritableDatabase().update("accounts", v, "id=?", new String[]{String.valueOf(accountId)});
    }

    // ---------- messages ----------

    /** Максимальный серверный UID в папке — точка отсчёта живого соединения. */
    public long maxUid(long accountId, String folder) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT MAX(uid) FROM messages WHERE account_id=? AND folder=? AND uid>0",
                new String[]{String.valueOf(accountId), folder});
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } finally {
            c.close();
        }
        return 0;
    }

    public boolean hasMessage(long accountId, String folder, long uid) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM messages WHERE account_id=? AND folder=? AND uid=? LIMIT 1",
                new String[]{String.valueOf(accountId), folder, String.valueOf(uid)});
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    /** id письма по (аккаунт, папка, uid) или 0. */
    public long messageId(long accountId, String folder, long uid) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id FROM messages WHERE account_id=? AND folder=? AND uid=? LIMIT 1",
                new String[]{String.valueOf(accountId), folder, String.valueOf(uid)});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    /**
     * Шифрованное письмо уже расшифровано (в том числе маскировка). Такие
     * письма можно убирать с сервера, не рискуя потерять ещё не открытый текст.
     */
    public boolean isDecodedEncryptedMessage(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT enc, body FROM messages WHERE id=? LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            if (c.moveToFirst()) {
                String body = c.isNull(1) ? "" : c.getString(1);
                return c.getInt(0) == 1 && body != null && !body.startsWith("\uD83D\uDD12");
            }
            return false;
        } catch (Exception ignored) {
            return false;
        } finally {
            c.close();
        }
    }

    /** Письмо относится к групповому чату: его можно убирать с сервера. */
    public boolean isGroupMessage(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thread_key FROM messages WHERE id=? LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return c.moveToFirst() && GroupChat.isGroupThread(c.getString(0));
        } catch (Exception ignored) {
            return false;
        } finally {
            c.close();
        }
    }

    /** У письма не распознан адрес отправителя — его надо перечитать с сервера. */
    public boolean peerMissing(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM messages WHERE id=? AND (peer_email IS NULL OR peer_email='') LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    /** Письмо входящее и без адреса отправителя — его стоит перечитать с сервера. */
    public boolean needsPeerRepair(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM messages WHERE id=? AND outgoing=0"
                        + " AND (peer_email IS NULL OR peer_email='') LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    /** Перечитывает письмо поверх старой записи, сохраняя её id и отметку «прочитано». */
    public boolean updateMessage(long id, MailMessage m) {
        ContentValues v = new ContentValues();
        v.put("thread_key", m.threadKey);
        v.put("peer_name", m.peerName);
        v.put("peer_email", m.peerEmail);
        v.put("subject", m.subject);
        v.put("date", m.date);
        v.put("snippet", m.snippet);
        v.put("body", m.body);
        v.put("seen", m.seen ? 1 : 0);
        v.put("outgoing", m.outgoing ? 1 : 0);
        v.put("raw_path", m.rawPath);
        v.put("has_attach", m.hasAttach ? 1 : 0);
        v.put("quote_author", m.quoteAuthor);
        v.put("quote_text", m.quoteText);
        v.put("state", m.state);
        v.put("html", m.html);
        v.put("enc", m.enc ? 1 : 0);
        v.put("enc_raw", m.encRaw == null || m.encRaw.length() == 0 ? null : m.encRaw);
        if (m.msgid != null && m.msgid.length() > 0) v.put("msgid", m.msgid);
        try {
            return getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(id)}) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Старые вложения перечитываемого письма: перед повторным разбором убираем. */
    public void deleteAttachmentsFor(long messageId) {
        try {
            getWritableDatabase().delete("attachments", "message_id=?",
                    new String[]{String.valueOf(messageId)});
        } catch (Exception ignored) {
        }
    }

    public long insertMessage(MailMessage m) {
        ContentValues v = new ContentValues();
        v.put("account_id", m.accountId);
        v.put("folder", m.folder);
        v.put("uid", m.uid);
        v.put("thread_key", m.threadKey);
        v.put("peer_name", m.peerName);
        v.put("peer_email", m.peerEmail);
        v.put("subject", m.subject);
        v.put("date", m.date);
        v.put("snippet", m.snippet);
        v.put("body", m.body);
        v.put("seen", m.seen ? 1 : 0);
        v.put("outgoing", m.outgoing ? 1 : 0);
        v.put("raw_path", m.rawPath);
        v.put("has_attach", m.hasAttach ? 1 : 0);
        v.put("quote_author", m.quoteAuthor);
        v.put("quote_text", m.quoteText);
        v.put("state", m.state);
        v.put("delivered_at", m.deliveredAt);
        v.put("read_at", m.readAt);
        v.put("read_req", m.readRequested ? 1 : 0);
        v.put("edited_at", m.editedAt);
        v.put("deleted_for_peer", m.deletedForPeer ? 1 : 0);
        v.put("html", m.html);
        v.put("enc", m.enc ? 1 : 0);
        if (m.encRaw != null && m.encRaw.length() > 0) v.put("enc_raw", m.encRaw);
        if (m.msgid != null && m.msgid.length() > 0) v.put("msgid", m.msgid);
        return getWritableDatabase().insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /**
     * Локальная системная запись в чате: смена имени/оформления группы,
     * вход/выход участника, быстрое сопряжение. На сервер не уходит.
     * msgid делает запись идемпотентной при повторной синхронизации.
     */
    public long addLocalEvent(long accountId, String threadKey, String text, String peerEmail,
                              String peerName, boolean seen, String msgid) {
        if (threadKey == null || threadKey.length() == 0) return -1;
        try {
            MailMessage m = new MailMessage();
            m.accountId = accountId;
            m.folder = "LOCAL";
            m.uid = -(Math.abs(System.nanoTime()) + 1);
            m.threadKey = threadKey;
            m.peerName = peerName == null ? "" : peerName;
            m.peerEmail = peerEmail == null ? "" : peerEmail;
            m.subject = "";
            m.date = System.currentTimeMillis();
            m.body = GroupChat.EVENT_PREFIX + (text == null ? "" : text);
            String snip = text == null ? "" : text.replace('\n', ' ').replace('\r', ' ')
                    .replaceAll("\\s+", " ").trim();
            if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
            m.snippet = snip;
            m.seen = seen;
            m.outgoing = false;
            m.hasAttach = false;
            m.state = 0;
            m.html = "";
            m.enc = false;
            m.msgid = msgid == null ? "" : msgid;
            return insertMessage(m);
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * Локальная копия отправленного письма (uid<0), которой ещё нет на сервере.
     * Нужна, чтобы синхронизация «Отправленных» не создавала второй пузырь:
     * Gmail, например, переписывает Message-ID, и по нему копии не склеить.
     */
    /** Та же локальная копия, но точное совпадение Message-ID (если сервер его сохранил). */
    public long findLocalSentByMsgid(long accountId, String threadKey, String msgid) {
        if (threadKey == null || msgid == null || msgid.trim().length() == 0) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id FROM messages WHERE account_id=? AND outgoing=1 AND uid<0"
                        + " AND folder=? AND thread_key=? AND msgid=? LIMIT 1",
                new String[]{String.valueOf(accountId), "SENT", threadKey, msgid.trim()});
        try {
            if (c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return 0;
    }

    public long findLocalSent(long accountId, String threadKey, String subject, long date) {
        if (threadKey == null || threadKey.length() == 0) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, date FROM messages WHERE account_id=? AND outgoing=1 AND uid<0"
                        + " AND folder=? AND thread_key=?"
                        + " AND TRIM(COALESCE(subject,''))=TRIM(?)"
                        + " ORDER BY ABS(date-?) ASC LIMIT 1",
                new String[]{String.valueOf(accountId), "SENT", threadKey,
                        subject == null ? "" : subject, String.valueOf(date)});
        try {
            if (c.moveToFirst()) {
                long diff = Math.abs(c.getLong(1) - date);
                if (diff <= 12L * 60L * 60L * 1000L) return c.getLong(0);
            }
        } finally {
            c.close();
        }
        return 0;
    }

    /** Серверная копия догнала локальную: переносим на неё папку, UID и Message-ID. */
    public void adoptSent(long id, String folder, long uid, String msgid, long date, String rawPath) {
        ContentValues v = new ContentValues();
        v.put("folder", folder);
        v.put("uid", uid);
        v.put("date", date);
        if (msgid != null && msgid.length() > 0) v.put("msgid", msgid);
        if (rawPath != null) v.put("raw_path", rawPath);
        try {
            getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    public List<MailMessage> thread(String key) {
        List<MailMessage> out = new ArrayList<MailMessage>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,account_id,folder,uid,thread_key,peer_name,peer_email,subject,date,snippet,"
                        + "body,seen,outgoing,raw_path,has_attach,quote_author,quote_text,state,html,enc,msgid,"
                        + "delivered_at,read_at,read_req,edited_at,deleted_for_peer"
                        + " FROM messages WHERE thread_key=? ORDER BY date ASC, id ASC",
                new String[]{key});
        try {
            while (c.moveToNext()) out.add(readMessage(c));
        } finally {
            c.close();
        }
        return out;
    }

    public MailMessage message(long id) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,account_id,folder,uid,thread_key,peer_name,peer_email,subject,date,snippet,"
                        + "body,seen,outgoing,raw_path,has_attach,quote_author,quote_text,state,html,enc,msgid,"
                        + "delivered_at,read_at,read_req,edited_at,deleted_for_peer"
                        + " FROM messages WHERE id=?",
                new String[]{String.valueOf(id)});
        try {
            if (c.moveToFirst()) return readMessage(c);
        } finally {
            c.close();
        }
        return null;
    }

    private MailMessage readMessage(Cursor c) {
        MailMessage m = new MailMessage();
        m.id = c.getLong(0);
        m.accountId = c.getLong(1);
        m.folder = c.getString(2);
        m.uid = c.getLong(3);
        m.threadKey = c.getString(4);
        m.peerName = c.getString(5);
        m.peerEmail = c.getString(6);
        m.subject = c.getString(7);
        m.date = c.getLong(8);
        m.snippet = c.getString(9);
        m.body = c.getString(10);
        m.seen = c.getInt(11) == 1;
        m.outgoing = c.getInt(12) == 1;
        m.rawPath = c.getString(13);
        m.hasAttach = c.getInt(14) == 1;
        if (m.peerName == null) m.peerName = "";
        if (m.peerEmail == null) m.peerEmail = "";
        if (m.subject == null) m.subject = "";
        if (m.snippet == null) m.snippet = "";
        if (m.body == null) m.body = "";
        m.quoteAuthor = c.getString(15);
        m.quoteText = c.getString(16);
        if (m.quoteAuthor == null) m.quoteAuthor = "";
        if (m.quoteText == null) m.quoteText = "";
        m.state = c.getInt(17);
        m.html = c.isNull(18) ? "" : c.getString(18);
        m.enc = c.getInt(19) == 1;
        m.msgid = c.isNull(20) ? "" : c.getString(20);
        m.deliveredAt = c.getLong(21);
        m.readAt = c.getLong(22);
        m.readRequested = c.getInt(23) == 1;
        m.editedAt = c.getLong(24);
        m.deletedForPeer = c.getInt(25) == 1;
        return m;
    }

    /** Письма чата, которые ждут ключ (не расшифрованы). */
    public List<MailMessage> pendingEncrypted(String threadKey) {
        List<MailMessage> out = new ArrayList<MailMessage>();
        if (threadKey == null) return out;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, enc_raw, peer_name, peer_email, subject, has_attach"
                        + " FROM messages WHERE thread_key=? AND enc_raw IS NOT NULL"
                        + " AND enc_raw<>''", new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                MailMessage m = new MailMessage();
                m.id = c.getLong(0);
                m.encRaw = c.getString(1) == null ? "" : c.getString(1);
                m.peerName = c.getString(2) == null ? "" : c.getString(2);
                m.peerEmail = c.getString(3) == null ? "" : c.getString(3);
                m.subject = c.getString(4) == null ? "" : c.getString(4);
                m.hasAttach = c.getInt(5) == 1;
                m.threadKey = threadKey;
                out.add(m);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    /** Письмо группы расшифровалось после приглашения. */
    public void updateGroupDecrypted(long id, String body, String snippet,
                                     String peerName, String peerEmail, String subject,
                                     String quoteAuthor, String quoteText) {
        ContentValues v = new ContentValues();
        v.put("body", body == null ? "" : body);
        v.put("snippet", snippet == null ? "" : snippet);
        v.put("peer_name", peerName == null ? "" : peerName);
        v.put("peer_email", peerEmail == null ? "" : peerEmail);
        v.put("subject", subject == null ? "" : subject);
        v.put("quote_author", quoteAuthor == null ? "" : quoteAuthor);
        v.put("quote_text", quoteText == null ? "" : quoteText);
        v.put("enc", 1);
        v.putNull("enc_raw");
        v.put("html", "");
        try {
            getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    public static final String DEBUG_THREAD = "debug";

    private static long logUid;

    /** Пишет строку в «Журнал отладки» (отдельный чат в списке). */
    public long log(String title, String text) {
        try {
            String body = text == null ? "" : text;
            String head = title == null ? "" : title.trim();
            if (head.length() > 0) body = body.length() == 0 ? head : head + ": " + body;
            MailMessage m = new MailMessage();
            m.accountId = 0;
            m.folder = "DEBUG";
            m.uid = System.currentTimeMillis() * 1000 + (logUid++ % 1000);
            m.threadKey = DEBUG_THREAD;
            m.peerName = L.t("Журнал отладки");
            m.peerEmail = "debug";
            m.subject = head;
            m.date = System.currentTimeMillis();
            m.body = body;
            String snip = body.replace('\n', ' ').replaceAll("\\s+", " ").trim();
            if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
            m.snippet = snip;
            m.seen = true;
            m.outgoing = false;
            return insertMessage(m);
        } catch (Throwable t) {
            return -1;
        }
    }

    public void clearDebug() {
        getWritableDatabase().delete("messages", "thread_key=?", new String[]{DEBUG_THREAD});
    }

    /** Сколько писем аккаунта уже сохранено (нужно, чтобы понять «первый запуск»). */
    public int messageCount(long accountId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM messages WHERE account_id=? AND thread_key<>?",
                new String[]{String.valueOf(accountId), DEBUG_THREAD});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    /** Журнал отладки не должен расти бесконечно: держим только последние keep строк. */
    public void trimDebug(int keep) {
        try {
            getWritableDatabase().execSQL(
                    "DELETE FROM messages WHERE thread_key=? AND id NOT IN"
                            + " (SELECT id FROM messages WHERE thread_key=? ORDER BY id DESC LIMIT ?)",
                    new Object[]{DEBUG_THREAD, DEBUG_THREAD, keep});
        } catch (Exception ignored) {
        }
    }

    private static final String CHAT_SELECT = "SELECT m.thread_key, m.peer_name, m.peer_email,"
            + " m.snippet, m.date, m.account_id, m.outgoing,"
            + " (SELECT COUNT(*) FROM messages x WHERE x.thread_key=m.thread_key AND x.outgoing=0"
            + " AND m.thread_key<>'debug'"
            + " AND x.id > COALESCE((SELECT r.last_id FROM reads r WHERE r.thread_key=m.thread_key),0)),"
            + " (SELECT email FROM accounts a WHERE a.id=m.account_id),"
            + " (SELECT x.snippet FROM messages x WHERE x.thread_key=m.thread_key AND x.outgoing=0"
            + " ORDER BY x.id DESC LIMIT 1),"
            + " (CASE WHEN EXISTS(SELECT 1 FROM crypto c WHERE c.thread_key=m.thread_key"
            + " AND c.enabled=1 AND c.key IS NOT NULL AND c.key<>'') THEN 1 ELSE 0 END)"
            + " FROM messages m"
            + " WHERE m.date = (SELECT MAX(y.date) FROM messages y WHERE y.thread_key=m.thread_key)"
            + " AND m.thread_key NOT IN (SELECT dc.thread_key FROM deleted_chats dc WHERE dc.ts >= m.date)";

    // ---------- групповые чаты и реакции ----------

    public MailGroup group(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT account_id, group_id, name, created FROM groups WHERE thread_key=?",
                new String[]{threadKey});
        try {
            if (c.moveToFirst()) {
                MailGroup g = new MailGroup();
                g.accountId = c.getLong(0);
                g.groupId = c.getString(1);
                g.name = c.getString(2);
                g.created = c.getLong(3);
                g.threadKey = threadKey;
                g.members = groupMemberCount(threadKey);
                if (g.groupId == null) g.groupId = "";
                if (g.name == null) g.name = "";
                return g;
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    public MailGroup groupByGroupId(long accountId, String groupId) {
        if (groupId == null || groupId.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thread_key FROM groups WHERE account_id=? AND group_id=? LIMIT 1",
                new String[]{String.valueOf(accountId), groupId});
        try {
            if (c.moveToFirst()) return group(c.getString(0));
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    public List<MailGroup> groups() {
        List<MailGroup> out = new ArrayList<MailGroup>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thread_key FROM groups ORDER BY created DESC", null);
        try {
            while (c.moveToNext()) {
                MailGroup g = group(c.getString(0));
                if (g != null) out.add(g);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    private Map<String, MailGroup> groupsByThread() {
        Map<String, MailGroup> out = new HashMap<String, MailGroup>();
        for (MailGroup g : groups()) out.put(g.threadKey, g);
        return out;
    }

    public void saveGroup(String threadKey, long accountId, String groupId, String name) {
        if (threadKey == null || threadKey.length() == 0 || groupId == null
                || groupId.length() == 0) return;
        ContentValues v = new ContentValues();
        v.put("thread_key", threadKey);
        v.put("account_id", accountId);
        v.put("group_id", groupId);
        v.put("name", name == null ? "" : name);
        v.put("created", System.currentTimeMillis());
        try {
            getWritableDatabase().insertWithOnConflict("groups", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    public void renameGroup(String threadKey, String name) {
        if (threadKey == null || name == null) return;
        try {
            getWritableDatabase().execSQL("UPDATE groups SET name=? WHERE thread_key=?",
                    new Object[]{name, threadKey});
        } catch (Exception ignored) {
        }
    }

    public void setGroupMembers(String threadKey, List<MailGroup.Member> members) {
        if (threadKey == null) return;
        try {
            getWritableDatabase().delete("group_members", "thread_key=?",
                    new String[]{threadKey});
        } catch (Exception ignored) {
        }
        addGroupMembers(threadKey, members);
    }

    public void addGroupMembers(String threadKey, List<MailGroup.Member> members) {
        if (threadKey == null || members == null) return;
        for (MailGroup.Member m : members) {
            if (m == null || m.email == null || m.email.trim().length() == 0) continue;
            ContentValues v = new ContentValues();
            v.put("thread_key", threadKey);
            v.put("email", m.email.trim().toLowerCase(Locale.ROOT));
            v.put("name", m.name == null ? "" : m.name.trim());
            v.put("invited", m.invited ? 1 : 0);
            v.put("added", System.currentTimeMillis());
            try {
                // Состав только растёт: не перетираем уже известные имена и
                // отметку «приглашение отправлено».
                getWritableDatabase().insertWithOnConflict("group_members", null, v,
                        SQLiteDatabase.CONFLICT_IGNORE);
            } catch (Exception ignored) {
            }
        }
    }

    /** Добавление участника вручную: пользователь может вернуть вышедшего контакта. */
    public void addGroupMembersExplicit(String threadKey, List<MailGroup.Member> members) {
        if (threadKey == null || members == null) return;
        for (MailGroup.Member m : members) {
            if (m == null || m.email == null || m.email.trim().length() == 0) continue;
            String email = m.email.trim().toLowerCase(Locale.ROOT);
            ContentValues v = new ContentValues();
            v.put("thread_key", threadKey);
            v.put("email", email);
            v.put("name", m.name == null ? "" : m.name.trim());
            v.put("invited", m.invited ? 1 : 0);
            v.put("added", System.currentTimeMillis());
            v.put("removed", 0);
            try {
                getWritableDatabase().insertWithOnConflict("group_members", null, v,
                        SQLiteDatabase.CONFLICT_IGNORE);
                getWritableDatabase().execSQL(
                        "UPDATE group_members SET name=?, invited=?, removed=0"
                                + " WHERE thread_key=? AND email=?",
                        new Object[]{m.name == null ? "" : m.name.trim(),
                                m.invited ? 1 : 0, threadKey, email});
            } catch (Exception ignored) {
            }
        }
    }

    /** Мягкое удаление участника: его старые сообщения и состав не возвращают его в получатели. */
    public void removeGroupMember(String threadKey, String email) {
        if (threadKey == null || email == null) return;
        try {
            getWritableDatabase().execSQL(
                    "UPDATE group_members SET removed=1 WHERE thread_key=? AND email=?",
                    new Object[]{threadKey, email.trim().toLowerCase(Locale.ROOT)});
        } catch (Exception ignored) {
        }
    }

    /** Имя участника группы (например, собственное отображаемое имя в чате). */
    public void setGroupMemberName(String threadKey, String email, String name) {
        if (threadKey == null || email == null || name == null) return;
        String e = email.trim().toLowerCase(Locale.ROOT);
        try {
            ContentValues v = new ContentValues();
            v.put("thread_key", threadKey);
            v.put("email", e);
            v.put("name", name.trim());
            v.put("invited", 1);
            v.put("added", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("group_members", null, v,
                    SQLiteDatabase.CONFLICT_IGNORE);
            getWritableDatabase().execSQL(
                    "UPDATE group_members SET name=? WHERE thread_key=? AND email=?",
                    new Object[]{name.trim(), threadKey, e});
        } catch (Exception ignored) {
        }
    }

    /** Обновляем имя автора в уже сохранённых групповых сообщениях. */
    public void updateGroupSenderName(String threadKey, String email, String name) {
        if (threadKey == null || email == null || name == null) return;
        try {
            getWritableDatabase().execSQL(
                    "UPDATE messages SET peer_name=? WHERE thread_key=? AND outgoing=0"
                            + " AND lower(peer_email)=lower(?)",
                    new Object[]{name.trim(), threadKey, email.trim()});
        } catch (Exception ignored) {
        }
    }

    public List<MailGroup.Member> groupMembers(String threadKey) {
        List<MailGroup.Member> out = new ArrayList<MailGroup.Member>();
        if (threadKey == null) return out;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT email, name, invited FROM group_members WHERE thread_key=?"
                        + " AND removed=0 ORDER BY email", new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                out.add(new MailGroup.Member(c.getString(0), c.getString(1),
                        c.getInt(2) == 1));
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    public int groupMemberCount(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM group_members WHERE thread_key=? AND removed=0",
                new String[]{threadKey});
        try {
            if (c.moveToFirst()) return c.getInt(0);
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return 0;
    }

    public boolean isGroupMember(String threadKey, String email) {
        if (threadKey == null || email == null) return false;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM group_members WHERE thread_key=? AND email=?"
                        + " AND removed=0 LIMIT 1",
                new String[]{threadKey, email.trim().toLowerCase(Locale.ROOT)});
        try {
            return c.moveToFirst();
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return false;
    }

    public void markMemberInvited(String threadKey, String email) {
        if (threadKey == null || email == null) return;
        try {
            getWritableDatabase().execSQL(
                    "UPDATE group_members SET invited=1 WHERE thread_key=? AND email=?"
                            + " AND removed=0",
                    new Object[]{threadKey, email.trim().toLowerCase(Locale.ROOT)});
        } catch (Exception ignored) {
        }
    }

    /** Группа, из которой пользователь вышел: новые письма не должны её воскрешать. */
    public boolean isGroupLeft(String threadKey) {
        if (threadKey == null) return false;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM deleted_groups WHERE thread_key=? LIMIT 1",
                new String[]{threadKey});
        try {
            return c.moveToFirst();
        } catch (Exception ignored) {
            return false;
        } finally {
            c.close();
        }
    }

    /**
     * Убирает переписку из групп, из которых пользователь уже вышел.
     * Нужна для веток, созданных поздними письмами до исправления: такие
     * сообщения после выхода больше не принимаются, а старые надо вычистить.
     */
    public void purgeLeftGroupChats() {
        List<String> keys = new ArrayList<>();
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery(
                    "SELECT dg.thread_key FROM deleted_groups dg"
                            + " WHERE EXISTS (SELECT 1 FROM messages m"
                            + " WHERE m.thread_key=dg.thread_key)", null);
            while (c.moveToNext()) keys.add(c.getString(0));
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        for (String key : keys) deleteChat(key);
    }

    /** Свежее приглашение возвращает группу в список. */
    public void clearGroupLeft(String threadKey) {
        if (threadKey == null) return;
        try {
            getWritableDatabase().delete("deleted_groups", "thread_key=?",
                    new String[]{threadKey});
        } catch (Exception ignored) {
        }
    }

    /** Выход: убираем переписку, состав, ключ и само пространство группы. */
    public void leaveGroup(String threadKey) {
        if (threadKey == null) return;
        deleteChat(threadKey);
        SQLiteDatabase d = getWritableDatabase();
        d.delete("groups", "thread_key=?", new String[]{threadKey});
        d.delete("group_members", "thread_key=?", new String[]{threadKey});
        d.delete("crypto", "thread_key=?", new String[]{threadKey});
        d.delete("chat_names", "thread_key=?", new String[]{threadKey});
        d.delete("chat_flags", "thread_key=?", new String[]{threadKey});
        ContentValues v = new ContentValues();
        v.put("thread_key", threadKey);
        v.put("ts", System.currentTimeMillis());
        d.insertWithOnConflict("deleted_groups", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Одна реакция автора на сообщение; пустой emoji удаляет её. */
    public void setReaction(long accountId, String threadKey, String targetMsgid,
                            String reactor, String emoji) {
        if (threadKey == null || targetMsgid == null || targetMsgid.length() == 0
                || reactor == null || reactor.trim().length() == 0) return;
        try {
            if (emoji == null || emoji.trim().length() == 0) {
                getWritableDatabase().delete("reactions",
                        "thread_key=? AND target_msgid=? AND reactor=?",
                        new String[]{threadKey, targetMsgid, reactor.trim().toLowerCase(Locale.ROOT)});
                return;
            }
            ContentValues v = new ContentValues();
            v.put("thread_key", threadKey);
            v.put("account_id", accountId);
            v.put("target_msgid", targetMsgid);
            v.put("reactor", reactor.trim().toLowerCase(Locale.ROOT));
            v.put("emoji", emoji.trim());
            v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("reactions", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    public String reaction(String threadKey, String targetMsgid, String reactor) {
        if (threadKey == null || targetMsgid == null || reactor == null) return "";
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT emoji FROM reactions WHERE thread_key=? AND target_msgid=? AND reactor=?",
                new String[]{threadKey, targetMsgid, reactor.trim().toLowerCase(Locale.ROOT)});
        try {
            if (c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return "";
    }

    public Map<String, List<Reaction>> reactions(String threadKey) {
        Map<String, List<Reaction>> out = new HashMap<String, List<Reaction>>();
        if (threadKey == null) return out;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT target_msgid, reactor, emoji, ts FROM reactions"
                        + " WHERE thread_key=? ORDER BY ts", new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                Reaction r = new Reaction();
                String target = c.getString(0);
                r.reactor = c.getString(1);
                r.emoji = c.getString(2);
                r.ts = c.getLong(3);
                if (target == null || r.emoji == null) continue;
                List<Reaction> list = out.get(target);
                if (list == null) {
                    list = new ArrayList<Reaction>();
                    out.put(target, list);
                }
                list.add(r);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    public List<ChatItem> chats() {
        return chatRows(null, null, 300, false, true);
    }

    /** Чаты только одного аккаунта (фильтр в SQL, чтобы лимит не съедал историю). */
    public List<ChatItem> chatsFor(long accountId) {
        return chatRows("m.account_id=?", new String[]{String.valueOf(accountId)}, 300, false, true);
    }

    /**
     * Заблокированные контакты в виде обычных строк списка чатов: последнее
     * сообщение, время, непрочитанные. Их письма продолжают приходить и
     * сохраняться, просто не показываются в основном списке.
     */
    public List<ChatItem> blockedChats() {
        java.util.Set<String> keys = blockedThreads();
        List<ChatItem> out = new ArrayList<ChatItem>();
        if (keys.isEmpty()) return out;
        StringBuilder cond = new StringBuilder("m.thread_key IN (");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) cond.append(',');
            cond.append('?');
        }
        cond.append(')');
        List<ChatItem> found = chatRows(cond.toString(),
                keys.toArray(new String[0]), 300, true);
        for (ChatItem it : found) {
            if (keys.contains(it.threadKey)) out.add(it);
        }
        // Контакт мог остаться заблокированным после очистки чата: показываем
        // его строкой без сообщений, чтобы из чёрного списка можно было выйти.
        Map<String, String> aliases = chatNames();
        Map<Long, String> accEmails = new HashMap<Long, String>();
        for (Account a : accounts()) accEmails.put(a.id, a.email);
        for (String key : keys) {
            boolean present = false;
            for (ChatItem it : out) {
                if (key.equals(it.threadKey)) {
                    present = true;
                    break;
                }
            }
            if (present) continue;
            ChatItem it = new ChatItem();
            it.threadKey = key;
            int bar = key.indexOf('|');
            if (bar >= 0) {
                try {
                    it.accountId = Long.parseLong(key.substring(0, bar));
                } catch (Exception ignored) {
                }
                String mail = key.substring(bar + 1);
                if (mail.indexOf('@') > 0) it.email = mail;
            }
            it.accountEmail = accEmails.get(it.accountId);
            it.name = aliases.get(key);
            if (it.name == null || it.name.trim().length() == 0) {
                it.name = it.email != null && it.email.trim().length() > 0
                        ? it.email : fallbackName(key);
            }
            it.snippet = L.t("Здесь пусто, сообщений пока нет.");
            int[] f = chatFlags().get(key);
            if (f != null) {
                it.pinned = f[0] == 1;
                it.muted = f[1] == 1;
            }
            out.add(it);
        }
        out.sort((a, b) -> {
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return Long.compare(b.date, a.date);
        });
        return out;
    }

    private List<ChatItem> chatRows(String cond, String[] args, int limit) {
        return chatRows(cond, args, limit, false, false);
    }

    private List<ChatItem> chatRows(String cond, String[] args, int limit, boolean keepBlocked) {
        return chatRows(cond, args, limit, keepBlocked, false);
    }

    private List<ChatItem> chatRows(String cond, String[] args, int limit, boolean keepBlocked,
                                    boolean emptyGroups) {
        List<ChatItem> out = new ArrayList<ChatItem>();
        String sql = CHAT_SELECT + (cond == null || cond.length() == 0 ? "" : " AND " + cond)
                + " GROUP BY m.thread_key ORDER BY (m.thread_key='debug') DESC, m.date DESC LIMIT " + limit;
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        try {
            while (c.moveToNext()) {
                ChatItem it = new ChatItem();
                it.threadKey = c.getString(0);
                it.name = c.getString(1);
                it.email = c.getString(2);
                it.snippet = c.getString(3);
                it.date = c.getLong(4);
                it.accountId = c.getLong(5);
                it.outgoing = c.getInt(6) == 1;
                it.unread = c.getInt(7);
                it.accountEmail = c.getString(8);
                it.inSnippet = c.getString(9);
                it.enc = c.getInt(10) == 1;
                if (it.name == null || it.name.trim().length() == 0) it.name = it.email == null ? "" : it.email;
                out.add(it);
            }
        } finally {
            c.close();
        }
        Long accFilter = null;
        if (cond != null && args != null && args.length == 1) {
            try {
                accFilter = Long.valueOf(args[0]);
            } catch (Exception ignored) {
            }
        }
        out.addAll(clearedRows(accFilter));
        Map<String, String> aliases = chatNames();
        Map<String, int[]> flags = chatFlags();
        Map<String, MailGroup> groups = groupsByThread();
        for (ChatItem it : out) {
            MailGroup g = groups.get(it.threadKey);
            if (g != null) {
                it.group = true;
                it.groupId = g.groupId;
                it.email = "";
                it.members = g.members;
                it.name = g.name;
            }
            String alias = aliases.get(it.threadKey);
            if (alias != null && alias.trim().length() > 0) it.name = alias;
            else if (DEBUG_THREAD.equals(it.threadKey)) it.name = L.t("Журнал отладки");
            int[] f = flags.get(it.threadKey);
            if (f != null) {
                it.pinned = f[0] == 1;
                it.muted = f[1] == 1;
            }
            if (it.name == null || it.name.trim().length() == 0) {
                it.name = fallbackName(it.threadKey);
            }
        }
        // Группа без единого письма всё равно должна быть в списке: иначе
        // созданный чат пропадает сразу после выхода из него.
        java.util.Set<String> present = new java.util.HashSet<String>();
        for (ChatItem it : out) present.add(it.threadKey);
        if (emptyGroups) for (MailGroup g : groups.values()) {
            if (g == null || present.contains(g.threadKey)) continue;
            if (accFilter != null && g.accountId != accFilter) continue;
            ChatItem it = new ChatItem();
            it.threadKey = g.threadKey;
            it.name = g.name == null || g.name.trim().length() == 0 ? L.t("Группа") : g.name;
            it.email = "";
            it.group = true;
            it.groupId = g.groupId;
            it.members = g.members;
            it.accountId = g.accountId;
            it.date = g.created;
            it.snippet = L.t("Чат создан");
            it.enc = chatKey(g.threadKey) != null && encEnabled(g.threadKey);
            int pos = 0;
            while (pos < out.size() && out.get(pos).date >= g.created) pos++;
            out.add(pos, it);
        }
        java.util.Set<String> blocked = blockedThreads();
        if (!keepBlocked && !blocked.isEmpty()) {
            for (int i = out.size() - 1; i >= 0; i--) {
                if (blocked.contains(out.get(i).threadKey)) out.remove(i);
            }
        }
        return out;
    }

    /** Имя ветки, у которой не осталось ни адреса, ни имени собеседника. */
    public static String fallbackName(String threadKey) {
        if (threadKey == null) return L.t("Без имени");
        if (threadKey.endsWith("|?in")) return L.t("Неизвестный отправитель");
        if (threadKey.endsWith("|?out")) return L.t("Скрытые получатели");
        if (threadKey.indexOf("|group:") > 0) return L.t("Группа");
        return L.t("Без имени");
    }

    /** Схлопывает любые пробелы (включая переводы строк) в один. */
    private static String norm(String v) {
        if (v == null) return null;
        StringBuilder b = new StringBuilder(v.length());
        boolean space = false;
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' || ch == '\u00A0') {
                space = true;
            } else {
                if (space && b.length() > 0) b.append(' ');
                space = false;
                b.append(ch);
            }
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    /** Поиск по имени, адресу, теме, сниппету и всему тексту письма (без учёта регистра). */
    public List<ChatItem> searchThreads(String q, int limit) {
        String s = q == null ? "" : q.trim();
        if (s.length() == 0) return new ArrayList<ChatItem>();
        final String needle = norm(s);
        if (needle == null || needle.length() == 0) return new ArrayList<ChatItem>();
        List<String> keys = new ArrayList<String>();
        // Раньше смотрели только последние 1500 писем — старые и «середина» длинной
        // переписки не находились. Теперь просматриваем все письма, но не дольше
        // 40 найденных веток.
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thread_key, peer_name, peer_email, subject, snippet, body FROM messages"
                        + " ORDER BY date DESC", null);
        try {
            while (c.moveToNext()) {
                if (keys.size() >= 40) break;
                String k = c.getString(0);
                if (k == null || keys.contains(k)) continue;
                boolean phrase = needle.indexOf(' ') >= 0;
                for (int i = 1; i <= 5; i++) {
                    // Тема письма больше не используется и не должна светиться
                    // в результатах поиска даже у старых записей.
                    if (i == 3) continue;
                    String raw = c.isNull(i) ? null : c.getString(i);
                    if (raw == null) continue;
                    boolean hit = raw.toLowerCase(Locale.ROOT).contains(needle);
                    if (!hit && phrase) {
                        String v = norm(raw);
                        hit = v != null && v.contains(needle);
                    }
                    if (hit) {
                        keys.add(k);
                        break;
                    }
                }
            }
        } finally {
            c.close();
        }
        if (keys.isEmpty()) return new ArrayList<ChatItem>();
        StringBuilder cond = new StringBuilder("m.thread_key IN (");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) cond.append(',');
            cond.append('?');
        }
        cond.append(')');
        return chatRows(cond.toString(), keys.toArray(new String[0]), limit);
    }

    /** Схлопывает пробелы, сохраняя регистр (для показа сниппета). */
    private static String flat(String v) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder(v.length());
        boolean space = false;
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' || ch == '\u00A0') {
                space = true;
            } else {
                if (space && b.length() > 0) b.append(' ');
                space = false;
                b.append(ch);
            }
        }
        return b.toString();
    }

    private static int indexOfIgnoreCase(String text, String lowerNeedle) {
        if (text == null || lowerNeedle == null || lowerNeedle.length() == 0) return -1;
        return text.toLowerCase(Locale.ROOT).indexOf(lowerNeedle);
    }

    /**
     * Поиск по письмам: возвращает сами найденные письма (а не ветки), чтобы
     * в списке показать строку с подсвеченным словом и перейти к этому письму.
     */
    public List<ChatItem> searchMessages(String q, int limit) {
        List<ChatItem> out = new ArrayList<ChatItem>();
        String s = q == null ? "" : q.trim();
        String needle = norm(s);
        if (needle == null || needle.length() == 0) return out;
        java.util.Set<String> blocked = blockedThreads();
        Map<String, MailGroup> groups = groupsByThread();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, thread_key, peer_name, peer_email, subject, snippet, body, date,"
                        + " account_id FROM messages ORDER BY date DESC", null);
        try {
            while (c.moveToNext()) {
                if (out.size() >= limit) break;
                long id = c.getLong(0);
                String threadKey = c.getString(1);
                if (threadKey == null) continue;
                if (blocked.contains(threadKey)) continue;
                String peerName = c.getString(2);
                String peerEmail = c.getString(3);
                String snippet = c.getString(5);
                String body = c.getString(6);
                String display = null;
                int hlStart = -1;
                int hlEnd = -1;
                String f = flat(body);
                int off = indexOfIgnoreCase(f, needle);
                if (off < 0) {
                    f = flat(snippet);
                    off = indexOfIgnoreCase(f, needle);
                }
                if (off < 0) continue;
                int start = Math.max(0, off - 50);
                int end = Math.min(f.length(), off + needle.length() + 90);
                String pre = start > 0 ? "…" : "";
                String post = end < f.length() ? "…" : "";
                display = pre + f.substring(start, end) + post;
                hlStart = pre.length() + (off - start);
                hlEnd = hlStart + needle.length();
                ChatItem it = new ChatItem();
                it.threadKey = threadKey;
                it.messageId = id;
                it.name = peerName == null || peerName.trim().length() == 0
                        ? fallbackName(threadKey) : peerName;
                it.email = peerEmail == null ? "" : peerEmail;
                it.snippet = display;
                it.date = c.getLong(7);
                it.accountId = c.getLong(8);
                MailGroup g = groups.get(threadKey);
                if (g != null) {
                    it.group = true;
                    it.groupId = g.groupId;
                    it.name = g.name == null || g.name.trim().length() == 0
                            ? fallbackName(threadKey) : g.name;
                    it.email = "";
                    it.members = g.members;
                }
                it.hlStart = hlStart;
                it.hlEnd = hlEnd;
                out.add(it);
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** Закреплённые и заглушённые чаты: ключ -> {pinned, muted}. */
    // ---------- сквозное шифрование (AES-256-GCM, ключ на контакт) ----------

    /** Ключ чата или null. В базе лежит зашифрованным ключом из Keystore. */
    public String chatKey(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT key FROM crypto WHERE thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst() && !c.isNull(0)) {
                String plain = Crypto.decrypt(c.getString(0));
                return plain.length() > 0 ? plain : null;
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    /** Режим маскировки: 0 — выключена, 1…5 — слова/HTML, 6 — только метки. */
    public int maskDict(String threadKey) {
        return cryptoInt(threadKey, "mask_dict");
    }

    /** Seed перемешивания словаря маскировки или null. */
    public String maskSeed(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT mask_seed FROM crypto WHERE thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst() && !c.isNull(0)) {
                String s = c.getString(0);
                return Mask.validSeed(s) ? s.trim() : null;
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    private int cryptoInt(String threadKey, String col) {
        if (threadKey == null || threadKey.length() == 0) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + col + " FROM crypto WHERE thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst()) return c.getInt(0);
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return 0;
    }

    /**
     * Включает/выключает маскировку и запоминает набор со seed.
     * При включении без seed генерирует его — иначе собеседник не соберёт словарь.
     */
    public String setMask(String threadKey, int dict, String seed) {
        if (threadKey == null || threadKey.length() == 0) return null;
        if (dict < 1 || dict > Mask.IDS.length) {
            try {
                getWritableDatabase().execSQL(
                        "UPDATE crypto SET mask_dict=0 WHERE thread_key=?", new Object[]{threadKey});
            } catch (Exception ignored) {
            }
            return null;
        }
        String s = Mask.validSeed(seed) ? seed.trim() : Mask.newSeed();
        try {
            getWritableDatabase().execSQL(
                    "UPDATE crypto SET mask_dict=?, mask_seed=? WHERE thread_key=?",
                    new Object[]{Integer.valueOf(dict), s, threadKey});
        } catch (Exception ignored) {
            return null;
        }
        return s;
    }

    /** Включено ли шифрование у чата (ключ при этом может отсутствовать). */
    public boolean encEnabled(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return false;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT enabled FROM crypto WHERE thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst()) return c.getInt(0) == 1;
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return false;
    }

    /** Сохраняет общий ключ (или перезаписывает существующий) и включает шифрование. */
    public void setChatKey(String threadKey, String key, boolean enabled) {
        if (threadKey == null || threadKey.length() == 0 || key == null || key.length() == 0) return;
        ContentValues v = new ContentValues();
        v.put("key", Crypto.encrypt(key));
        v.put("enabled", enabled ? 1 : 0);
        try {
            // UPDATE, а не REPLACE: REPLACE удаляет строку и вместе с ней
            // случайные метки-разделители уже существующего диалога.
            int rows = getWritableDatabase().update("crypto", v, "thread_key=?",
                    new String[]{threadKey});
            if (rows == 0) {
                v.put("thread_key", threadKey);
                getWritableDatabase().insertWithOnConflict("crypto", null, v,
                        SQLiteDatabase.CONFLICT_IGNORE);
            }
        } catch (Exception ignored) {
        }
    }

    /** Случайные метки блока {начало, конец} или null, если их ещё нет. */
    public String[] chatMarkers(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT mb, me FROM crypto WHERE thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst() && !c.isNull(0) && !c.isNull(1)) {
                String mb = c.getString(0);
                String me = c.getString(1);
                if (mb.length() >= 12 && me.length() >= 12 && !mb.equals(me)) {
                    return new String[]{mb, me};
                }
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    /** Сохраняет метки диалога (null очищает — диалог вернётся к старому формату). */
    public boolean setChatMarkers(String threadKey, String mb, String me) {
        if (threadKey == null || threadKey.length() == 0) return false;
        ContentValues v = new ContentValues();
        v.put("mb", mb);
        v.put("me", me);
        try {
            return getWritableDatabase().update("crypto", v, "thread_key=?",
                    new String[]{threadKey}) > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Метки диалога, а если их нет — генерирует и сохраняет.
     * Возвращает null, если ключа в диалоге нет (писать некуда).
     */
    public String[] ensureMarkers(String threadKey) {
        String[] m = chatMarkers(threadKey);
        if (m != null) return m;
        String[] n = E2E.newMarkers();
        return setChatMarkers(threadKey, n[0], n[1]) ? n : null;
    }

    /** Сколько всего вложений в диалоге. */
    public int attachmentCount(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM attachments a JOIN messages m ON m.id=a.message_id"
                        + " WHERE m.thread_key=?", new String[]{threadKey});
        try {
            if (c.moveToFirst()) return c.getInt(0);
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return 0;
    }

    public void setEncEnabled(String threadKey, boolean on) {
        if (threadKey == null || threadKey.length() == 0) return;
        try {
            getWritableDatabase().execSQL("UPDATE crypto SET enabled=? WHERE thread_key=?",
                    new Object[]{on ? 1 : 0, threadKey});
        } catch (Exception ignored) {
        }
    }

    public void clearChatKey(String threadKey) {
        if (threadKey == null || threadKey.length() == 0) return;
        try {
            getWritableDatabase().delete("crypto", "thread_key=?", new String[]{threadKey});
        } catch (Exception ignored) {
        }
    }

    /**
     * Пробует расшифровать письма чата, которые пришли раньше обмена ключом.
     * Возвращает число расшифрованных.
     */
    public int retryDecrypt(String threadKey, String key) {
        if (threadKey == null || threadKey.length() == 0 || key == null || key.length() == 0) return 0;
        int done = 0;
        List<Long> ids = new ArrayList<Long>();
        List<String> raws = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, enc_raw FROM messages WHERE thread_key=? AND enc_raw IS NOT NULL"
                        + " AND enc_raw<>''", new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                ids.add(Long.valueOf(c.getLong(0)));
                raws.add(c.getString(1));
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        String seed = maskSeed(threadKey);
        for (int i = 0; i < ids.size(); i++) {
            String plain = E2E.decryptBlock(key, raws.get(i));
            if (plain == null || plain.length() == 0) {
                // Письмо могло быть не в base64-блоке, а замаскировано
                // тепловой картой в HTML или фразами.
                plain = Mask.tryDecodeHtml(key, raws.get(i));
            }
            if (plain == null || plain.length() == 0) {
                plain = Mask.tryDecode(key, seed, raws.get(i));
            }
            if (plain == null || plain.length() == 0) continue;
            if (GroupChat.isDirectReaction(plain)) {
                // Реакция, пришедшая до обмена ключом: применяем её к
                // сообщению и убираем сам служебный конверт.
                MailMessage row = message(ids.get(i).longValue());
                GroupChat.DirectReaction dr = GroupChat.parseDirectReaction(plain);
                if (row != null && dr != null) {
                    String reactor = row.peerEmail;
                    if (row.outgoing) {
                        Account me = account(row.accountId);
                        if (me != null && me.email != null) reactor = me.email;
                    }
                    setReaction(row.accountId, row.threadKey, dr.target, reactor, dr.emoji);
                }
                if (row != null) clearProtocolRow(row.id, row.hasAttach);
                done++;
                continue;
            }
            // Групповые конверты разбирает отдельный обработчик;
            // здесь их нельзя показывать сырым JSON.
            if (GroupChat.isProtocolBody(plain)) continue;
            String snip = plain.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
            if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
            ContentValues v = new ContentValues();
            v.put("body", plain);
            v.put("snippet", snip);
            v.put("enc", 1);
            // В базе мог остаться HTML-перехватчик (обёртка тепловой карты):
            // после расшифровки показываем именно открытый текст.
            v.put("html", "");
            v.putNull("enc_raw");
            try {
                getWritableDatabase().update("messages", v, "id=?",
                        new String[]{String.valueOf(ids.get(i).longValue())});
                done++;
            } catch (Exception ignored) {
            }
        }
        return done;
    }

    private static class ProtocolRow {
        long id;
        long accountId;
        String thread;
        String peerEmail;
        String peerName;
        String subject;
        String quoteAuthor;
        String quoteText;
        boolean hasAttach;
        String body;
        boolean outgoing;
    }

    /**
     * До 6.8 некоторые служебные письма группы попадали в базу сырым JSON
     * (например, после досрочной расшифровки в обход группового разбора).
     * Убираем их из уже сохранённых сообщений: реальный текст достаём из
     * конверта, реакции применяем, пустые служебные пузыри удаляем.
     */
    public int sanitizeProtocolBodies() {
        List<ProtocolRow> rows = new ArrayList<ProtocolRow>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,account_id,thread_key,peer_email,peer_name,subject,quote_author,"
                        + "quote_text,has_attach,body,outgoing FROM messages"
                        + " WHERE body LIKE '@@DEVMAIL_GROUP@@%'"
                        + " OR body LIKE '@@DEVMAIL_GROUP_INVITE@@%'"
                        + " OR body LIKE '@@DEVMAIL_REACTION@@%'", null);
        try {
            while (c.moveToNext()) {
                ProtocolRow r = new ProtocolRow();
                r.id = c.getLong(0);
                r.accountId = c.getLong(1);
                r.thread = c.getString(2);
                r.peerEmail = c.getString(3) == null ? "" : c.getString(3);
                r.peerName = c.getString(4) == null ? "" : c.getString(4);
                r.subject = c.getString(5) == null ? "" : c.getString(5);
                r.quoteAuthor = c.getString(6) == null ? "" : c.getString(6);
                r.quoteText = c.getString(7) == null ? "" : c.getString(7);
                r.hasAttach = c.getInt(8) == 1;
                r.body = c.getString(9) == null ? "" : c.getString(9);
                r.outgoing = c.getInt(10) == 1;
                rows.add(r);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        int fixed = 0;
        for (ProtocolRow r : rows) {
            String body = r.body;
            if (GroupChat.isGroupMessage(body)) {
                GroupChat.GroupMessage gm = GroupChat.parseMessage(body);
                if (gm == null) {
                    clearProtocolRow(r);
                    fixed++;
                    continue;
                }
                if (gm.members != null && !gm.members.isEmpty()) {
                    addGroupMembers(r.thread, gm.members);
                }
                if (gm.name != null && gm.name.length() > 0) {
                    renameGroup(r.thread, gm.name);
                }
                String sender = gm.sender == null || gm.sender.length() == 0
                        ? r.peerEmail : gm.sender;
                String senderName = gm.senderName == null || gm.senderName.length() == 0
                        ? r.peerName : gm.senderName;
                if (gm.reactionTarget != null && gm.reactionTarget.length() > 0) {
                    setReaction(r.accountId, r.thread, gm.reactionTarget, sender,
                            gm.reactionEmoji);
                    clearProtocolRow(r);
                    fixed++;
                    continue;
                }
                String text = gm.text == null ? "" : gm.text;
                if (text.length() == 0 && !r.hasAttach) {
                    deleteMessage(r.id);
                    fixed++;
                    continue;
                }
                String snip = text.replace('\n', ' ').replace('\r', ' ')
                        .replaceAll("\\s+", " ").trim();
                if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
                updateGroupDecrypted(r.id, text, snip, senderName, sender, "",
                        gm.quoteAuthor, gm.quoteText);
                fixed++;
            } else if (GroupChat.isDirectReaction(body)) {
                GroupChat.DirectReaction dr = GroupChat.parseDirectReaction(body);
                if (dr != null) {
                    String reactor = r.peerEmail;
                    if (r.outgoing) {
                        Account me = account(r.accountId);
                        if (me != null && me.email != null) reactor = me.email;
                    }
                    setReaction(r.accountId, r.thread, dr.target, reactor, dr.emoji);
                }
                clearProtocolRow(r);
                fixed++;
            } else if (GroupChat.isInvite(body)) {
                clearProtocolRow(r);
                fixed++;
            }
        }
        return fixed;
    }

    /** Убирает сырой служебный текст; сообщение с вложением остаётся. */
    private void clearProtocolRow(ProtocolRow r) {
        if (r == null) return;
        clearProtocolRow(r.id, r.hasAttach);
    }

    private void clearProtocolRow(long id, boolean hasAttach) {
        if (!hasAttach) {
            deleteMessage(id);
            return;
        }
        ContentValues v = new ContentValues();
        v.put("body", "");
        v.put("snippet", "");
        v.put("html", "");
        v.putNull("enc_raw");
        try {
            getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    public Map<String, int[]> chatFlags() {
        Map<String, int[]> out = new HashMap<String, int[]>();
        Cursor c = getReadableDatabase().rawQuery("SELECT thread_key, pinned, muted FROM chat_flags", null);
        try {
            while (c.moveToNext()) {
                out.put(c.getString(0), new int[]{c.getInt(1), c.getInt(2)});
            }
        } finally {
            c.close();
        }
        return out;
    }

    private boolean flag(String key, String col) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + col + " FROM chat_flags WHERE thread_key=?", new String[]{key});
        try {
            if (c.moveToFirst()) return c.getInt(0) == 1;
        } finally {
            c.close();
        }
        return false;
    }

    public boolean isPinned(String key) {
        return flag(key, "pinned");
    }

    public boolean isMuted(String key) {
        return flag(key, "muted");
    }

    public void setPinned(String key, boolean on) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO chat_flags(thread_key, pinned, muted) VALUES(?,0,0)",
                new Object[]{key});
        getWritableDatabase().execSQL("UPDATE chat_flags SET pinned=? WHERE thread_key=?",
                new Object[]{on ? 1 : 0, key});
    }

    public void setMuted(String key, boolean on) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO chat_flags(thread_key, pinned, muted) VALUES(?,0,0)",
                new Object[]{key});
        getWritableDatabase().execSQL("UPDATE chat_flags SET muted=? WHERE thread_key=?",
                new Object[]{on ? 1 : 0, key});
    }

    /** Для этого контакта всегда отправлять отчёты о доставке и прочтении. */
    public boolean isAlwaysReceipts(String key) {
        return flag(key, "always_receipts");
    }

    public void setAlwaysReceipts(String key, boolean on) {
        setFlag(key, "always_receipts", on);
    }

    private void setFlag(String key, String col, boolean on) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO chat_flags(thread_key) VALUES(?)",
                new Object[]{key});
        getWritableDatabase().execSQL("UPDATE chat_flags SET " + col + "=? WHERE thread_key=?",
                new Object[]{on ? 1 : 0, key});
    }

    public boolean isBlocked(String key) {
        return flag(key, "blocked");
    }

    public void setBlocked(String key, boolean on) {
        setFlag(key, "blocked", on);
        if (on) {
            // Запоминаем, что контакт уже знаком: после разблокировки не показываем
            // снова плашку «Новый контакт» с кнопками принять/заблокировать.
            setFlag(key, "accepted", true);
        }
    }

    /**
     * Снимает блокировку со всех контактов. Возвращает число разблокированных.
     * История и флаги чатов остаются, поэтому после разблокировки переписки
     * сразу возвращаются в список.
     */
    public int unblockAll() {
        int n = 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM chat_flags WHERE blocked=1", null);
        try {
            if (c.moveToFirst()) n = c.getInt(0);
        } finally {
            c.close();
        }
        try {
            getWritableDatabase().execSQL(
                    "UPDATE chat_flags SET blocked=0, accepted=1 WHERE blocked=1");
        } catch (Exception ignored) {
        }
        return n;
    }

    public boolean isAccepted(String key) {
        return flag(key, "accepted");
    }

    public void setAccepted(String key, boolean on) {
        setFlag(key, "accepted", on);
    }

    /** Транспортный ключ короткой ссылки быстрого сопряжения для аккаунта. */
    public String quickInviteKey(long accountId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT key FROM quick_invites WHERE account_id=?",
                new String[]{String.valueOf(accountId)});
        try {
            if (c.moveToFirst()) {
                String k = Crypto.decrypt(c.getString(0));
                if (k != null && E2E.validKey(k)) return k;
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return null;
    }

    /** Запоминает транспортный ключ; ссылка остаётся рабочей после перезапуска. */
    public void setQuickInviteKey(long accountId, String key) {
        if (!E2E.validKey(key)) return;
        ContentValues v = new ContentValues();
        v.put("account_id", accountId);
        v.put("key", Crypto.encrypt(key.trim()));
        v.put("created", System.currentTimeMillis());
        try {
            getWritableDatabase().insertWithOnConflict("quick_invites", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    /** Все транспортные ключи аккаунта (сейчас один, но список оставлен запасным). */
    public List<String> quickInviteKeys(long accountId) {
        List<String> out = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT key FROM quick_invites WHERE account_id=? ORDER BY created DESC",
                new String[]{String.valueOf(accountId)});
        try {
            while (c.moveToNext()) {
                String k = Crypto.decrypt(c.getString(0));
                if (k != null && E2E.validKey(k)) out.add(k);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    /** Ключи заблокированных чатов: их не показываем в списке и не ищем по ним. */
    public java.util.Set<String> blockedThreads() {
        java.util.Set<String> out = new java.util.HashSet<String>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT thread_key FROM chat_flags WHERE blocked=1", null);
        try {
            while (c.moveToNext()) out.add(c.getString(0));
        } finally {
            c.close();
        }
        return out;
    }

    /** Есть ли в чате хотя бы одно отправленное письмо (контакт уже знаком). */
    public boolean hasOutgoing(String key) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM messages WHERE thread_key=? AND outgoing=1", new String[]{key});
        try {
            if (c.moveToFirst()) return c.getInt(0) > 0;
        } finally {
            c.close();
        }
        return false;
    }

    /** id последнего просмотренного письма в чате (для разделителя «Новые сообщения»). */
    public long lastSeenId(String key) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT last_id FROM reads WHERE thread_key=?", new String[]{key});
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } finally {
            c.close();
        }
        return 0;
    }

    /** id самого первого входящего письма в чате (0 — если входящих нет). */
    public long firstIncomingId(String key) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT MIN(id) FROM messages WHERE thread_key=? AND outgoing=0", new String[]{key});
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } finally {
            c.close();
        }
        return 0;
    }

    public Map<String, String> chatNames() {
        Map<String, String> map = new HashMap<String, String>();
        try {
            Cursor c = getReadableDatabase().rawQuery("SELECT thread_key, name FROM chat_names"
                    + " WHERE name IS NOT NULL AND name<>''", null);
            try {
                while (c.moveToNext()) map.put(c.getString(0), c.getString(1));
            } finally {
                c.close();
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    public String chatName(String key) {
        return chatNames().get(key);
    }

    /** Новое название чата; null или пустая строка — вернуть исходное. */
    public void setChatName(String key, String name) {
        String bg = chatBg(key);
        String clean = name == null ? "" : name.trim();
        if (clean.length() == 0) {
            if (bg == null) {
                getWritableDatabase().delete("chat_names", "thread_key=?", new String[]{key});
            } else {
                ContentValues v = new ContentValues();
                v.put("thread_key", key);
                v.putNull("name");
                v.put("bg", bg);
                getWritableDatabase().insertWithOnConflict("chat_names", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            }
            return;
        }
        ContentValues v = new ContentValues();
        v.put("thread_key", key);
        v.put("name", clean);
        if (bg == null) v.putNull("bg"); else v.put("bg", bg);
        getWritableDatabase().insertWithOnConflict("chat_names", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public String chatBg(String key) {
        try {
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT bg FROM chat_names WHERE thread_key=?", new String[]{key});
            try {
                if (c.moveToFirst() && !c.isNull(0)) {
                    String v = c.getString(0);
                    return v == null || v.trim().length() == 0 ? null : v;
                }
            } finally {
                c.close();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public void setChatBg(String key, String path) {
        String name = chatName(key);
        ContentValues v = new ContentValues();
        v.put("thread_key", key);
        if (name == null) v.putNull("name"); else v.put("name", name);
        if (path == null || path.trim().length() == 0) v.putNull("bg"); else v.put("bg", path);
        getWritableDatabase().insertWithOnConflict("chat_names", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void deleteMessage(long id) {
        getWritableDatabase().delete("attachments", "message_id=?", new String[]{String.valueOf(id)});
        getWritableDatabase().delete("messages", "id=?", new String[]{String.valueOf(id)});
    }

    /** Локальное удаление переписки: с сервера ничего не удаляется, чат скрывается до нового письма. */
    public void deleteChat(String key) {
        SQLiteDatabase d = getWritableDatabase();
        long cutoff = 0;
        try {
            Cursor c = d.rawQuery("SELECT raw_path, date FROM messages WHERE thread_key=?",
                    new String[]{key});
            while (c.moveToNext()) {
                String rp = c.isNull(0) ? null : c.getString(0);
                if (rp != null) {
                    try {
                        new java.io.File(rp).delete();
                    } catch (Exception ignored) {
                    }
                }
                cutoff = Math.max(cutoff, c.getLong(1));
            }
            c.close();
        } catch (Exception ignored) {
        }
        try {
            d.execSQL("DELETE FROM attachments WHERE message_id IN"
                    + " (SELECT id FROM messages WHERE thread_key=?)", new Object[]{key});
        } catch (Exception ignored) {
        }
        d.delete("messages", "thread_key=?", new String[]{key});
        d.delete("reads", "thread_key=?", new String[]{key});
        d.delete("reactions", "thread_key=?", new String[]{key});
        d.delete("cleared_chats", "thread_key=?", new String[]{key});
        ContentValues v = new ContentValues();
        v.put("thread_key", key);
        // Отсечка — время самого нового удалённого письма, а не часы телефона:
        // если часы убежали вперёд, письма, пришедшие после удаления, не должны
        // считаться «старыми» и пропадать.
        v.put("ts", cutoff > 0 ? cutoff : System.currentTimeMillis());
        d.insertWithOnConflict("deleted_chats", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * Очистка диалога: письма, вложения и файлы удаляются, но сам чат остаётся
     * в списке с пометкой «Здесь пусто, сообщений пока нет». Старые письма с
     * сервера не возвращаются: в deleted_chats лежит отметка времени, новые
     * письма после очистки приходят как обычно.
     */
    public void clearChat(String key) {
        String email = null;
        String name = null;
        long accountId = 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT peer_email, peer_name, account_id FROM messages WHERE thread_key=?"
                        + " ORDER BY id DESC LIMIT 1", new String[]{key});
        try {
            if (c.moveToFirst()) {
                email = c.isNull(0) ? null : c.getString(0);
                name = c.isNull(1) ? null : c.getString(1);
                accountId = c.getLong(2);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        if (email == null || email.trim().length() == 0) {
            int bar = key.indexOf('|');
            if (bar > 0) {
                try {
                    accountId = Long.parseLong(key.substring(0, bar));
                } catch (Exception ignored) {
                }
                email = key.substring(bar + 1);
            }
        }
        deleteChat(key);
        try {
            ContentValues v = new ContentValues();
            v.put("thread_key", key);
            v.put("peer_email", email);
            v.put("peer_name", name);
            v.put("account_id", accountId);
            v.put("ts", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("cleared_chats", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) {
        }
    }

    private List<ChatItem> clearedRows(Long accountFilter) {
        List<ChatItem> out = new ArrayList<ChatItem>();
        Cursor c;
        try {
            c = getReadableDatabase().rawQuery(
                    "SELECT c.thread_key, c.peer_name, c.peer_email, c.ts, c.account_id,"
                            + " (SELECT email FROM accounts a WHERE a.id=c.account_id),"
                            + " (CASE WHEN EXISTS(SELECT 1 FROM crypto k WHERE k.thread_key=c.thread_key"
                            + " AND k.enabled=1 AND k.key IS NOT NULL AND k.key<>'') THEN 1 ELSE 0 END)"
                            + " FROM cleared_chats c"
                            + " WHERE NOT EXISTS (SELECT 1 FROM messages m WHERE m.thread_key=c.thread_key)",
                    null);
        } catch (Exception e) {
            return out;
        }
        try {
            while (c.moveToNext()) {
                long accountId = c.getLong(4);
                if (accountFilter != null && accountId != accountFilter.longValue()) continue;
                ChatItem it = new ChatItem();
                it.threadKey = c.getString(0);
                it.name = c.getString(1);
                it.email = c.getString(2);
                it.date = c.getLong(3);
                it.accountId = accountId;
                it.accountEmail = c.getString(5);
                it.snippet = L.t("Здесь пусто, сообщений пока нет.");
                it.enc = c.getInt(6) == 1;
                if (it.name == null || it.name.trim().length() == 0) it.name = it.email;
                out.add(it);
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** Письмо пришло после локального удаления чата? Тогда его не сохраняем. */
    public boolean isThreadDeleted(String key, long date) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM deleted_chats WHERE thread_key=? AND ts>=? LIMIT 1",
                new String[]{key, String.valueOf(date)});
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    public void updateMessageState(long id, int state) {
        ContentValues v = new ContentValues();
        v.put("state", state);
        getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Отправленное сообщение изменили: заменяем текст, подпись и вложения. */
    public void markEdited(long id, String body, String snippet, boolean hasAttach, long editedAt) {
        ContentValues v = new ContentValues();
        v.put("body", body == null ? "" : body);
        v.put("snippet", snippet == null ? "" : snippet);
        v.put("has_attach", hasAttach ? 1 : 0);
        v.put("edited_at", editedAt > 0 ? editedAt : System.currentTimeMillis());
        try {
            getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    /** Запрос на удаление у собеседника отправлен. */
    public void markDeletedForPeer(long id) {
        ContentValues v = new ContentValues();
        v.put("deleted_for_peer", 1);
        try {
            getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    /** Ищет сообщение по Message-ID в конкретном диалоге (для обработки изм./удаления). */
    public MailMessage messageByMsgid(String threadKey, String msgid) {
        if (threadKey == null || msgid == null || msgid.trim().length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,account_id,folder,uid,thread_key,peer_name,peer_email,subject,date,snippet,"
                        + "body,seen,outgoing,raw_path,has_attach,quote_author,quote_text,state,html,enc,msgid,"
                        + "delivered_at,read_at,read_req,edited_at,deleted_for_peer"
                        + " FROM messages WHERE thread_key=? AND msgid=? LIMIT 1",
                new String[]{threadKey, msgid.trim()});
        try {
            if (c.moveToFirst()) return readMessage(c);
        } finally {
            c.close();
        }
        return null;
    }

    /** Отправка завершилась: проставляем Message-ID и статус «отправлено». */
    public void finishSend(long id, String msgid, int state) {
        ContentValues v = new ContentValues();
        v.put("state", state);
        if (msgid != null && msgid.length() > 0) {
            v.put("msgid", msgid);
            // Message-ID начинается с epoch реальной отправки. Берем его,
            // чтобы локальный пузырь и копия у получателя имели одно время.
            try {
                if (msgid.startsWith("<")) {
                    int dot = msgid.indexOf('.', 1);
                    if (dot > 1) {
                        long sentAt = Long.parseLong(msgid.substring(1, dot));
                        if (sentAt > 0) v.put("date", sentAt);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        try {
            getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(id)});
        } catch (Exception ignored) {
        }
    }

    /** Пришло техническое подтверждение доставки: двойная галочка и время. */
    public void markDelivered(String msgid) {
        markDelivered(msgid, System.currentTimeMillis());
    }

    public void markDelivered(String msgid, long when) {
        if (msgid == null || msgid.length() == 0) return;
        if (when <= 0) when = System.currentTimeMillis();
        try {
            getWritableDatabase().execSQL(
                    "UPDATE messages SET state=?, delivered_at=CASE"
                            + " WHEN delivered_at IS NULL OR delivered_at=0 OR delivered_at>?"
                            + " THEN ? ELSE delivered_at END"
                            + " WHERE msgid=? AND outgoing=1 AND state>=?",
                    new Object[]{MailMessage.ST_DELIVERED, when, when, msgid,
                            MailMessage.ST_SENT});
        } catch (Exception ignored) {
        }
    }

    /** Пришло подтверждение прочтения: время прочтения (и доставки, если её не было). */
    public void markRead(String msgid, long when) {
        if (msgid == null || msgid.length() == 0) return;
        if (when <= 0) when = System.currentTimeMillis();
        try {
            getWritableDatabase().execSQL(
                    "UPDATE messages SET state=?,"
                            + " delivered_at=CASE WHEN delivered_at IS NULL OR delivered_at=0"
                            + " OR delivered_at>? THEN ? ELSE delivered_at END,"
                            + " read_at=CASE WHEN read_at IS NULL OR read_at=0 OR read_at>?"
                            + " THEN ? ELSE read_at END"
                            + " WHERE msgid=? AND outgoing=1 AND state>=?",
                    new Object[]{MailMessage.ST_DELIVERED, when, when, when, when,
                            msgid, MailMessage.ST_SENT});
        } catch (Exception ignored) {
        }
    }

    /** Входящие письма, которые просят отчёт о прочтении и ещё не отчитались. */
    public List<MailMessage> pendingReadReceipts(String threadKey) {
        List<MailMessage> out = new ArrayList<MailMessage>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,account_id,folder,uid,thread_key,peer_name,peer_email,subject,date,snippet,"
                        + "body,seen,outgoing,raw_path,has_attach,quote_author,quote_text,state,html,enc,msgid,"
                        + "delivered_at,read_at,read_req,edited_at,deleted_for_peer"
                        + " FROM messages WHERE thread_key=? AND outgoing=0 AND enc=1"
                        + " AND read_req=1 AND msgid IS NOT NULL AND msgid<>''"
                        + " ORDER BY date ASC",
                new String[]{threadKey});
        try {
            while (c.moveToNext()) out.add(readMessage(c));
        } finally {
            c.close();
        }
        return out;
    }

    public void clearReadRequest(long messageId) {
        ContentValues v = new ContentValues();
        v.put("read_req", 0);
        try {
            getWritableDatabase().update("messages", v, "id=?",
                    new String[]{String.valueOf(messageId)});
        } catch (Exception ignored) {
        }
    }

    public void markUnread(long id) {
        ContentValues v = new ContentValues();
        v.put("seen", 0);
        getWritableDatabase().update("messages", v, "id=? AND outgoing=0", new String[]{String.valueOf(id)});
        MailMessage m = message(id);
        if (m != null) {
            ContentValues r = new ContentValues();
            r.put("thread_key", m.threadKey);
            r.put("ts", Math.max(0, m.date - 1));
            long lastBefore = 0;
            try {
                Cursor c = getReadableDatabase().rawQuery(
                        "SELECT MAX(id) FROM messages WHERE thread_key=? AND id<?",
                        new String[]{m.threadKey, String.valueOf(m.id)});
                if (c.moveToFirst() && !c.isNull(0)) lastBefore = c.getLong(0);
                c.close();
            } catch (Exception ignored) {
            }
            r.put("last_id", lastBefore);
            getWritableDatabase().insertWithOnConflict("reads", null, r, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public void markThreadSeen(String key) {
        ContentValues v = new ContentValues();
        v.put("seen", 1);
        getWritableDatabase().update("messages", v, "thread_key=? AND outgoing=0", new String[]{key});
        long ts = System.currentTimeMillis();
        try {
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT MAX(date) FROM messages WHERE thread_key=?", new String[]{key});
            if (c.moveToFirst() && !c.isNull(0)) ts = c.getLong(0);
            c.close();
        } catch (Exception ignored) {
        }
        long last = 0;
        try {
            Cursor mc = getReadableDatabase().rawQuery(
                    "SELECT MAX(id) FROM messages WHERE thread_key=?", new String[]{key});
            if (mc.moveToFirst() && !mc.isNull(0)) last = mc.getLong(0);
            mc.close();
        } catch (Exception ignored) {
        }
        ContentValues r = new ContentValues();
        r.put("thread_key", key);
        r.put("ts", ts);
        r.put("last_id", last);
        getWritableDatabase().insertWithOnConflict("reads", null, r, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public String lastSubject(String key) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT subject FROM messages WHERE thread_key=? AND subject IS NOT NULL AND subject<>''"
                        + " ORDER BY date DESC LIMIT 1", new String[]{key});
        try {
            if (c.moveToFirst()) return c.getString(0);
        } finally {
            c.close();
        }
        return "";
    }

    /**
     * Первая синхронизация аккаунта: вся уже загруженная история считается
     * просмотренной, иначе счётчик «новых» показал бы весь ящик.
     */
    public void baselineUnseen() {
        try {
            getWritableDatabase().execSQL("INSERT OR IGNORE INTO reads(thread_key, ts, last_id)"
                    + " SELECT m.thread_key, MAX(m.date), MAX(m.id) FROM messages m"
                    + " WHERE m.thread_key<>'debug'"
                    + " AND m.thread_key NOT IN (SELECT thread_key FROM reads)"
                    + " GROUP BY m.thread_key");
        } catch (Exception ignored) {
        }
    }

    public int unreadTotal() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM messages m WHERE m.outgoing=0 AND m.thread_key<>'debug'"
                        + " AND m.thread_key NOT IN"
                        + " (SELECT thread_key FROM chat_flags WHERE blocked=1)"
                        + " AND m.id > COALESCE((SELECT r.last_id FROM reads r"
                        + " WHERE r.thread_key=m.thread_key),0)", null);
        try {
            if (c.moveToFirst()) return c.getInt(0);
        } finally {
            c.close();
        }
        return 0;
    }

    // ---------- attachments ----------

    public void addAttachment(AttachmentInfo a) {
        ContentValues v = new ContentValues();
        v.put("message_id", a.messageId);
        v.put("part", a.part);
        v.put("name", a.name);
        v.put("mime", a.mime);
        v.put("size", a.size);
        v.put("path", a.path);
        v.put("state", a.state);
        v.put("width", a.width);
        v.put("height", a.height);
        v.put("enc", a.enc ? 1 : 0);
        a.id = getWritableDatabase().insert("attachments", null, v);
    }

    /** Запоминает путь к сохранённому письму (после догрузки с сервера). */
    public void setRawPath(long messageId, String path) {
        ContentValues v = new ContentValues();
        v.put("raw_path", path);
        getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(messageId)});
    }

    /** Забывает только те вложения, чьи файлы удалила политика кеша. */
    public void forgetAttachments(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        ContentValues v = new ContentValues();
        v.putNull("path");
        v.put("state", 0);
        v.put("width", 0);
        v.put("height", 0);
        for (int from = 0; from < paths.size(); from += 400) {
            int to = Math.min(paths.size(), from + 400);
            StringBuilder ph = new StringBuilder();
            String[] args = new String[to - from];
            for (int i = from; i < to; i++) {
                if (i > from) ph.append(',');
                ph.append('?');
                args[i - from] = paths.get(i);
            }
            getWritableDatabase().update("attachments", v,
                    "path IN (" + ph + ")", args);
        }
    }

    /** Сбрасывает пути вложений после очистки кеша: файлов больше нет. */
    public void clearAttachments() {
        ContentValues v = new ContentValues();
        v.putNull("path");
        v.put("state", 0);
        v.put("width", 0);
        v.put("height", 0);
        getWritableDatabase().update("attachments", v, null, null);
    }

    /** Вложения-контейнеры (.dat/.bin) переписки: после обмена ключом им можно вернуть имена. */
    public List<AttachmentInfo> encryptedAttachments(String threadKey) {
        List<AttachmentInfo> out = new ArrayList<AttachmentInfo>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT a.id,a.message_id,a.part,a.name,a.mime,a.size,a.path,a.state,"
                        + " a.width,a.height,a.enc,m.raw_path"
                        + " FROM attachments a JOIN messages m ON a.message_id=m.id"
                        + " WHERE m.thread_key=? AND a.state=0"
                        + " AND (a.name LIKE '%.txt' OR a.name LIKE '%.dat' OR a.name LIKE '%.bin')",
                new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                AttachmentInfo a = new AttachmentInfo();
                a.id = c.getLong(0);
                a.messageId = c.getLong(1);
                a.part = c.getInt(2);
                a.name = c.getString(3);
                a.mime = c.getString(4);
                a.size = c.getLong(5);
                a.path = c.getString(6);
                a.state = c.getInt(7);
                a.width = c.getInt(8);
                a.height = c.getInt(9);
                a.enc = c.getInt(10) == 1;
                a.rawPath = c.getString(11);
                out.add(a);
            }
        } catch (Exception ignored) {
        } finally {
            c.close();
        }
        return out;
    }

    /** Ставит вложению новое имя/тип (после расшифровки контейнера). */
    public void renameAttachment(long id, String name, String mime, long size, boolean enc) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("mime", mime);
        if (size > 0) v.put("size", size);
        v.put("enc", enc ? 1 : 0);
        getWritableDatabase().update("attachments", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Пути всех скачанных вложений переписки. */
    public List<String> attachmentPaths(String threadKey) {
        List<String> out = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT a.path FROM attachments a JOIN messages m ON a.message_id=m.id"
                        + " WHERE m.thread_key=? AND a.path IS NOT NULL", new String[]{threadKey});
        try {
            while (c.moveToNext()) {
                String p = c.getString(0);
                if (p != null && p.length() > 0) out.add(p);
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** Обновляет путь/размер картинки после скачивания или сжатия. */
    public void updateAttachment(AttachmentInfo a) {
        ContentValues v = new ContentValues();
        v.put("name", a.name);
        v.put("enc", a.enc ? 1 : 0);
        v.put("path", a.path);
        v.put("state", a.state);
        v.put("size", a.size);
        v.put("mime", a.mime);
        v.put("width", a.width);
        v.put("height", a.height);
        getWritableDatabase().update("attachments", v, "id=?",
                new String[]{String.valueOf(a.id)});
    }

    public List<AttachmentInfo> attachments(long messageId) {
        List<AttachmentInfo> out = new ArrayList<AttachmentInfo>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,message_id,part,name,mime,size,path,state,width,height,enc"
                        + " FROM attachments WHERE message_id=? ORDER BY id",
                new String[]{String.valueOf(messageId)});
        try {
            while (c.moveToNext()) {
                AttachmentInfo a = new AttachmentInfo();
                a.id = c.getLong(0);
                a.messageId = c.getLong(1);
                a.part = c.getInt(2);
                a.name = c.getString(3);
                a.mime = c.getString(4);
                a.size = c.getLong(5);
                a.path = c.getString(6);
                a.state = c.getInt(7);
                a.width = c.getInt(8);
                a.height = c.getInt(9);
                a.enc = c.getInt(10) == 1;
                out.add(a);
            }
        } finally {
            c.close();
        }
        return out;
    }
}
