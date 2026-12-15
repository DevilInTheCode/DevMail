package com.dsh.mail;

import android.content.Context;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * Быстрое сопряжение с человеком, которого ещё нет в чатах.
 *
 * Ссылка devmail://q?e=...&k=... несёт только транспортный ключ k.
 * Получатель генерирует свой постоянный ключ диалога и присылает его
 * отправителю ссылки в зашифрованном служебном письме. Так у каждого
 * нового контакта свой ключ, а ссылку можно безопасно отдавать нескольким.
 */
public final class QuickPair {

    private QuickPair() {
    }

    /** Результат обработки ссылки. */
    public static final class Result {
        public boolean ok;
        public boolean existing;
        public String threadKey = "";
        public String email = "";
        public String error = "";
    }

    /** Разобранный запрос на сопряжение, пришедший в зашифрованном письме. */
    public static final class Request {
        public String key = "";
        public String mb = "";
        public String me = "";
        public String name = "";
    }

    /** Постоянная короткая ссылка аккаунта; транспортный ключ создаётся один раз. */
    public static String ownLink(Db db, Account acc) {
        if (db == null || acc == null) return "";
        String key = db.quickInviteKey(acc.id);
        if (key == null || !E2E.validKey(key)) {
            key = E2E.newKey();
            db.setQuickInviteKey(acc.id, key);
        }
        return E2E.quickInviteUri(acc.email, key);
    }

    /** Обрабатывает ссылку любого формата. Короткую — через рукопожатие, старую — напрямую. */
    public static Result accept(Context ctx, Db db, Account acc, String raw) {
        Result r = new Result();
        String[] inv = E2E.parseInvite(raw);
        if (inv == null) {
            r.error = L.t("Ссылка-приглашение не распознана");
            return r;
        }
        r.email = inv[0] == null ? "" : inv[0].trim();
        r.threadKey = acc.id + "|" + r.email.toLowerCase(Locale.ROOT);
        if (r.email.length() == 0 || r.email.equalsIgnoreCase(acc.email == null ? "" : acc.email)) {
            r.error = L.t("Это ваша собственная ссылка");
            return r;
        }
        boolean quick = "1".equals(inv[6]);
        if (quick && db.chatKey(r.threadKey) != null) {
            r.ok = true;
            r.existing = true;
            return r;
        }
        if (db.isBlocked(r.threadKey)) {
            r.error = L.t("Контакт заблокирован");
            return r;
        }
        if (quick) {
            return acceptQuick(ctx, db, acc, r, inv);
        }
        return acceptClassic(ctx, db, r, inv);
    }

    private static Result acceptClassic(Context ctx, Db db, Result r, String[] inv) {
        db.setChatKey(r.threadKey, inv[1], true);
        if (inv[2] != null && inv[3] != null) db.setChatMarkers(r.threadKey, inv[2], inv[3]);
        int mask = 0;
        try {
            mask = Integer.parseInt(inv[4]);
        } catch (Exception ignored) {
        }
        if (mask >= 1 && mask <= Mask.IDS.length) db.setMask(r.threadKey, mask, inv[5]);
        db.setAccepted(r.threadKey, true);
        AttachStore.repairNames(ctx, db, r.threadKey, inv[1]);
        db.retryDecrypt(r.threadKey, inv[1]);
        r.ok = true;
        r.existing = false;
        return r;
    }

    private static Result acceptQuick(Context ctx, Db db, Account acc, Result r, String[] inv) {
        String transport = inv[1];
        String key = E2E.newKey();
        String[] mk = E2E.newMarkers();
        db.setChatKey(r.threadKey, key, true);
        db.setChatMarkers(r.threadKey, mk[0], mk[1]);
        db.setMask(r.threadKey, 0, null);
        db.setAccepted(r.threadKey, true);
        String name = GroupChat.selfName(db, null, acc);
        String payload;
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("k", key);
            o.put("b", mk[0]);
            o.put("e", mk[1]);
            o.put("n", name == null ? "" : name);
            payload = GroupChat.PAIR_PREFIX + o.toString();
        } catch (Exception e) {
            rollback(db, r.threadKey);
            r.error = L.t("Не удалось создать диалог");
            return r;
        }
        try {
            String[] outer = E2E.newMarkers();
            MailService.sendWithKey(ctx, db, acc, r.email, payload, transport,
                    outer[0], outer[1]);
        } catch (Throwable e) {
            rollback(db, r.threadKey);
            r.error = L.t("Не удалось отправить запрос на сопряжение");
            return r;
        }
        String text = L.t("Диалог создан по ссылке быстрого сопряжения. Ключ шифрования отправлен собеседнику.");
        db.addLocalEvent(acc.id, r.threadKey, text, r.email, r.email, true,
                "pair:" + key);
        r.ok = true;
        return r;
    }

    private static void rollback(Db db, String threadKey) {
        try {
            db.clearChatKey(threadKey);
            db.setAccepted(threadKey, false);
        } catch (Exception ignored) {
        }
    }

    /**
     * Ищет в письме запрос быстрого сопряжения, расшифрованный одним из
     * транспортных ключей аккаунта. Возвращает null, если это не запрос.
     */
    public static Request match(Db db, long accountId, String body) {
        if (db == null || body == null) return null;
        List<String> keys = db.quickInviteKeys(accountId);
        for (String transport : keys) {
            String plain = E2E.decryptBlock(transport, body, null, null);
            if (plain == null || !GroupChat.isPair(plain)) continue;
            Request q = parseRequest(plain);
            if (q != null) return q;
        }
        return null;
    }

    public static Request parseRequest(String plain) {
        if (plain == null || !GroupChat.isPair(plain)) return null;
        try {
            JSONObject o = new JSONObject(plain.substring(GroupChat.PAIR_PREFIX.length()));
            Request q = new Request();
            q.key = o.optString("k", "").trim();
            q.mb = o.optString("b", "").trim();
            q.me = o.optString("e", "").trim();
            q.name = o.optString("n", "").trim();
            if (!E2E.validKey(q.key)) return null;
            if (!E2E.isValidMarkers(q.mb, q.me)) return null;
            return q;
        } catch (Exception e) {
            return null;
        }
    }
}
