package com.dsh.mail;

import android.content.Context;
import org.json.JSONObject;

/**
 * Служебная команда «применить эту маскировку» для уже установленного
 * зашифрованного диалога. Она зашифрована текущим ключом чата и не требует
 * новой ссылки или повторного обмена ключами.
 */
final class MaskCommand {

    static final String PREFIX = "@@DEVMAIL_MASK@@";

    static final class Cmd {
        int dict;
        String seed;
    }

    private MaskCommand() {
    }

    static boolean is(String body) {
        return body != null && body.trim().startsWith(PREFIX);
    }

    static String encode(int dict, String seed) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("d", dict);
            o.put("s", seed == null ? "" : seed);
            return PREFIX + o.toString();
        } catch (Exception e) {
            return null;
        }
    }

    static Cmd parse(String body) {
        if (!is(body)) return null;
        try {
            JSONObject o = new JSONObject(body.trim().substring(PREFIX.length()));
            Cmd c = new Cmd();
            c.dict = o.optInt("d", 0);
            c.seed = o.optString("s", "");
            if (c.dict < 0 || c.dict > Mask.IDS.length) return null;
            if (c.dict == 0) {
                c.seed = "";
            } else if (!Mask.validSeed(c.seed)) {
                return null;
            }
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    static void apply(Db db, String threadKey, Cmd c) {
        if (db == null || threadKey == null || c == null) return;
        db.setMask(threadKey, c.dict, c.dict == 0 ? null : c.seed);
    }

    /**
     * Отправляет команду текущим ключом и текущими метками. Служебное письмо
     * намеренно не маскируется: иначе получатель не смог бы его прочитать,
     * пока не применит новую маску.
     */
    static boolean send(Context ctx, Db db, Account a, String threadKey, String to) throws Exception {
        if (ctx == null || db == null || a == null || threadKey == null || threadKey.length() == 0
                || to == null || to.trim().length() == 0) return false;
        String key = db.chatKey(threadKey);
        if (key == null) return false;
        int dict = db.maskDict(threadKey);
        String seed = dict >= 1 ? db.maskSeed(threadKey) : "";
        if (dict >= 1 && !Mask.validSeed(seed)) return false;
        String[] mk = db.chatMarkers(threadKey);
        if (mk == null) mk = db.ensureMarkers(threadKey);
        if (mk == null || mk[0] == null || mk[1] == null) return false;
        String body = encode(dict, seed);
        if (body == null) return false;
        String maskHeader = dict == 0 ? "0" : dict + ":" + seed;
        MailService.sendWithKey(ctx, db, a, to.trim(), body, key, mk[0], mk[1],
                maskHeader);
        return true;
    }
}
