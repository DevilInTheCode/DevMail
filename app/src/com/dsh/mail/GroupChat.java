package com.dsh.mail;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Форматы служебных писем группового чата и общие операции. */
public final class GroupChat {

    public static final String INVITE_PREFIX = "@@DEVMAIL_GROUP_INVITE@@";
    public static final String MESSAGE_PREFIX = "@@DEVMAIL_GROUP@@";
    public static final String REACTION_PREFIX = "@@DEVMAIL_REACTION@@";
    private static final Object LOCK = new Object();

    private GroupChat() {
    }

    public static String threadKey(long accountId, String groupId) {
        return accountId + "|group:" + groupId;
    }

    public static boolean isGroupThread(String threadKey) {
        return threadKey != null && threadKey.indexOf("|group:") > 0;
    }

    public static String groupIdFromThread(String threadKey) {
        if (!isGroupThread(threadKey)) return "";
        return threadKey.substring(threadKey.indexOf("|group:") + 7);
    }

    public static String newGroupId() {
        return java.util.UUID.randomUUID().toString().replace("-", "");
    }

    /** Текущий ключ группы или null. */
    public static String key(Db db, MailGroup g) {
        return g == null ? null : db.chatKey(g.threadKey);
    }

    public static List<String> recipients(Db db, Account self, MailGroup g) {
        List<String> out = new ArrayList<String>();
        if (g == null) return out;
        String me = self == null || self.email == null ? "" : self.email.trim();
        for (MailGroup.Member m : db.groupMembers(g.threadKey)) {
            if (m == null || m.email == null || m.email.trim().length() == 0) continue;
            if (me.length() > 0 && m.email.equalsIgnoreCase(me)) continue;
            out.add(m.email.trim());
        }
        return out;
    }

    public static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (s == null || s.trim().length() == 0) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(s.trim());
        }
        return sb.toString();
    }

    private static JSONArray memberJson(List<MailGroup.Member> members) {
        JSONArray a = new JSONArray();
        if (members == null) return a;
        for (MailGroup.Member m : members) {
            if (m == null || m.email == null || m.email.trim().length() == 0) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("e", m.email.trim());
                o.put("n", m.name == null ? "" : m.name.trim());
                a.put(o);
            } catch (Exception ignored) {
            }
        }
        return a;
    }

    private static List<MailGroup.Member> parseMembers(JSONArray a) {
        List<MailGroup.Member> out = new ArrayList<MailGroup.Member>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String e = o.optString("e", "").trim();
            if (e.length() == 0) continue;
            out.add(new MailGroup.Member(e, o.optString("n", ""), true));
        }
        return out;
    }

    public static String inviteBody(Db db, MailGroup g) {
        if (g == null) return "";
        String key = db.chatKey(g.threadKey);
        if (key == null || key.length() == 0) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("g", g.groupId);
            o.put("n", g.name == null ? "" : g.name);
            o.put("k", key);
            String[] mk = db.chatMarkers(g.threadKey);
            if (mk == null) mk = db.ensureMarkers(g.threadKey);
            o.put("mb", mk == null ? "" : mk[0]);
            o.put("me", mk == null ? "" : mk[1]);
            o.put("md", db.maskDict(g.threadKey));
            String seed = db.maskSeed(g.threadKey);
            o.put("ms", seed == null ? "" : seed);
            o.put("m", memberJson(db.groupMembers(g.threadKey)));
            return INVITE_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Тело группового письма (текст, либо служебная реакция). */
    public static String messageBody(Db db, MailGroup g, Account self, String text,
                                     String reactionTarget, String emoji) {
        return messageBody(db, g, self, text, reactionTarget, emoji, "", "");
    }

    /** Тело группового письма с цитатой (ответ на конкретное сообщение). */
    public static String messageBody(Db db, MailGroup g, Account self, String text,
                                     String reactionTarget, String emoji,
                                     String quoteAuthor, String quoteText) {
        if (g == null) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("g", g.groupId);
            o.put("n", g.name == null ? "" : g.name);
            o.put("m", memberJson(db.groupMembers(g.threadKey)));
            String me = self == null || self.email == null ? "" : self.email.trim();
            o.put("s", me);
            o.put("sn", self == null || self.title() == null ? me : self.title());
            o.put("b", text == null ? "" : text);
            if (reactionTarget != null && reactionTarget.length() > 0) {
                o.put("r", reactionTarget);
                o.put("e", emoji == null ? "" : emoji);
            }
            if (quoteAuthor != null && quoteAuthor.trim().length() > 0) {
                o.put("qa", quoteAuthor.trim());
                o.put("qt", quoteText == null ? "" : quoteText);
            }
            return MESSAGE_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String reactionBody(String targetMsgid, String emoji) {
        try {
            JSONObject o = new JSONObject();
            o.put("r", targetMsgid == null ? "" : targetMsgid);
            o.put("e", emoji == null ? "" : emoji);
            return REACTION_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isInvite(String body) {
        return body != null && body.startsWith(INVITE_PREFIX);
    }

    public static boolean isGroupMessage(String body) {
        return body != null && body.startsWith(MESSAGE_PREFIX);
    }

    public static boolean isDirectReaction(String body) {
        return body != null && body.startsWith(REACTION_PREFIX);
    }

    public static Invite parseInvite(String body) {
        if (!isInvite(body)) return null;
        try {
            JSONObject o = new JSONObject(body.substring(INVITE_PREFIX.length()));
            Invite v = new Invite();
            v.groupId = o.optString("g", "");
            v.name = o.optString("n", "");
            v.key = o.optString("k", "");
            v.mb = o.optString("mb", "");
            v.me = o.optString("me", "");
            v.maskDict = o.optInt("md", 0);
            v.maskSeed = o.optString("ms", "");
            v.members = parseMembers(o.optJSONArray("m"));
            if (v.groupId.length() == 0 || v.key.length() == 0) return null;
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    public static GroupMessage parseMessage(String body) {
        if (!isGroupMessage(body)) return null;
        try {
            JSONObject o = new JSONObject(body.substring(MESSAGE_PREFIX.length()));
            GroupMessage m = new GroupMessage();
            m.groupId = o.optString("g", "");
            m.name = o.optString("n", "");
            m.members = parseMembers(o.optJSONArray("m"));
            m.sender = o.optString("s", "");
            m.senderName = o.optString("sn", "");
            m.text = o.optString("b", "");
            m.reactionTarget = o.optString("r", "");
            m.reactionEmoji = o.optString("e", "");
            m.quoteAuthor = o.optString("qa", "");
            m.quoteText = o.optString("qt", "");
            if (m.groupId.length() == 0) return null;
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    public static DirectReaction parseDirectReaction(String body) {
        if (!isDirectReaction(body)) return null;
        try {
            JSONObject o = new JSONObject(body.substring(REACTION_PREFIX.length()));
            DirectReaction r = new DirectReaction();
            r.target = o.optString("r", "");
            r.emoji = o.optString("e", "");
            if (r.target.length() == 0) return null;
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Досылает приглашения участникам. force=true — всем, даже если уже
     * отправляли (нужно после смены маскировки).
     */
    public static int sendInvites(Context ctx, Db db, Account a, MailGroup g, boolean force) {
        if (ctx == null || db == null || a == null || g == null) return 0;
        synchronized (LOCK) {
            String key = db.chatKey(g.threadKey);
            if (key == null || key.length() == 0) return 0;
            String me = a.email == null ? "" : a.email.trim();
            int sent = 0;
            for (MailGroup.Member m : db.groupMembers(g.threadKey)) {
                if (m == null || m.email == null || m.email.trim().length() == 0) continue;
                if (me.length() > 0 && m.email.equalsIgnoreCase(me)) continue;
                if (!force && m.invited) continue;
                String direct = a.id + "|" + m.email.trim().toLowerCase(Locale.ROOT);
                if (db.chatKey(direct) == null || !db.encEnabled(direct)) {
                    db.log(L.t("Группа"), L.t("Пропущено приглашение (нет шифрования): ") + m.email);
                    continue;
                }
                String body = inviteBody(db, g);
                if (body.length() == 0) continue;
                try {
                    // localId>0 — служебное письмо не показываем отдельным пузырём.
                    MailService.send(ctx, db, a, m.email, L.t("Приглашение в чат"), body,
                            (File) null, "", "", 1);
                    db.markMemberInvited(g.threadKey, m.email);
                    sent++;
                } catch (Throwable e) {
                    db.log(L.t("Группа"), L.t("Не удалось пригласить ") + m.email + ": " + e);
                }
            }
            return sent;
        }
    }

    /** Рассылает служебное обновление состава/названия без видимого пузыря. */
    public static boolean sendMembership(Context ctx, Db db, Account a, MailGroup g) {
        if (ctx == null || db == null || a == null || g == null) return false;
        sendInvites(ctx, db, a, g, false);
        String to = join(recipients(db, a, g));
        if (to.length() == 0) return false;
        String body = messageBody(db, g, a, "", null, null);
        if (body.length() == 0) return false;
        try {
            MailService.sendGroup(ctx, db, a, to, g.name, body, null, 1,
                    g.threadKey, g.groupId);
            return true;
        } catch (Throwable e) {
            db.log(L.t("Группа"), L.t("Не удалось обновить состав: ") + e);
            return false;
        }
    }

    public static class Invite {
        public String groupId = "";
        public String name = "";
        public String key = "";
        public String mb = "";
        public String me = "";
        public int maskDict;
        public String maskSeed = "";
        public List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();
    }

    public static class GroupMessage {
        public String groupId = "";
        public String name = "";
        public List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();
        public String sender = "";
        public String senderName = "";
        public String text = "";
        public String reactionTarget = "";
        public String reactionEmoji = "";
        public String quoteAuthor = "";
        public String quoteText = "";
    }

    public static class DirectReaction {
        public String target = "";
        public String emoji = "";
    }
}
