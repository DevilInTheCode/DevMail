package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Форматы служебных писем группового чата и общие операции. */
public final class GroupChat {

    public static final String INVITE_PREFIX = "@@DEVMAIL_GROUP_INVITE@@";
    public static final String MESSAGE_PREFIX = "@@DEVMAIL_GROUP@@";
    public static final String REACTION_PREFIX = "@@DEVMAIL_REACTION@@";
    /** Служебная строка-событие, которая хранится только локально и не уходит на сервер. */
    public static final String EVENT_PREFIX = "@@DEVMAIL_GROUP_EVENT@@";
    /** Личный протокол быстрого сопряжения (внутри письма, зашифрованного транспортным ключом). */
    public static final String PAIR_PREFIX = "@@DEVMAIL_PAIR@@";
    /** Умеренное сжатие фона группы: 1080 по длинной стороне и JPEG 82. */
    public static final int BG_MAX_SIDE = 1080;
    public static final int BG_JPEG_QUALITY = 82;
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

    /** Файл аватарки группы хранится в Avatars под этим псевдо-адресом. */
    public static String avatarKey(String groupId) {
        return "group:" + (groupId == null ? "" : groupId);
    }

    /** Личная аватарка участника именно в этом групповом чате. */
    public static String memberAvatarKey(String groupId, String email) {
        return "member:" + (groupId == null ? "" : groupId) + ":"
                + (email == null ? "" : email.trim().toLowerCase(Locale.ROOT));
    }

    /** Собственное отображаемое имя в группе (может отличаться от имени аккаунта). */
    public static String selfName(Db db, MailGroup g, Account self) {
        String me = self == null || self.email == null ? "" : self.email.trim();
        if (db != null && g != null && me.length() > 0) {
            for (MailGroup.Member m : db.groupMembers(g.threadKey)) {
                if (m != null && m.email != null && m.email.equalsIgnoreCase(me)
                        && m.name != null && m.name.trim().length() > 0) {
                    return m.name.trim();
                }
            }
        }
        if (self != null && self.title() != null && self.title().trim().length() > 0) {
            return self.title().trim();
        }
        return me;
    }

    /**
     * Файл фона группы. Путь должен совпадать с тем, что использует
     * ChatActivity, иначе локальный фон и фон, пришедший с сервера, разъедутся.
     */
    public static File bgFile(Context ctx, String threadKey) {
        File dir = new File(ctx.getFilesDir(), "bg");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "bg_" + Integer.toHexString(threadKey.hashCode()) + ".jpg");
    }

    private static byte[] readFileBytes(File f, int maxBytes) {
        if (f == null || !f.exists() || f.length() <= 0 || f.length() > maxBytes) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Throwable e) {
            return null;
        } finally {
            if (in != null) try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String imageBase64(File f, int maxBytes) {
        byte[] raw = readFileBytes(f, maxBytes);
        return raw == null ? "" : Base64.encodeToString(raw, Base64.NO_WRAP);
    }

    private static byte[] readUriBytes(Context ctx, Uri uri) {
        if (ctx == null || uri == null) return null;
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Throwable e) {
            return null;
        } finally {
            if (in != null) try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean saveBackgroundBytes(Context ctx, Db db, String threadKey, byte[] data) {
        if (ctx == null || db == null || threadKey == null || data == null || data.length == 0) {
            return false;
        }
        Bitmap bm = null;
        try {
            bm = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bm == null) return false;
            int w = bm.getWidth();
            int h = bm.getHeight();
            int max = Math.max(w, h);
            if (max > BG_MAX_SIDE) {
                float k = BG_MAX_SIDE / (float) max;
                Bitmap scaled = Bitmap.createScaledBitmap(bm,
                        Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
                if (scaled != bm) bm.recycle();
                bm = scaled;
            }
            File out = bgFile(ctx, threadKey);
            FileOutputStream fos = new FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.JPEG, BG_JPEG_QUALITY, fos);
            fos.flush();
            fos.close();
            db.setChatBg(threadKey, out.getAbsolutePath());
            return out.length() > 0;
        } catch (Throwable e) {
            return false;
        } finally {
            if (bm != null && !bm.isRecycled()) bm.recycle();
        }
    }

    /** Сохраняет выбранный пользователем фон группы в общий файл. */
    public static boolean saveBackgroundUri(Context ctx, Db db, String threadKey, Uri uri) {
        return saveBackgroundBytes(ctx, db, threadKey, readUriBytes(ctx, uri));
    }

    /**
     * Принимает уже обрезанный и сжатый редактором файл без повторной
     * перекодировки (иначе картинка деградировала бы дважды).
     */
    public static boolean saveBackgroundFile(Context ctx, Db db, String threadKey, File src) {
        if (ctx == null || db == null || threadKey == null
                || src == null || !src.exists() || src.length() == 0) {
            return false;
        }
        InputStream in = null;
        FileOutputStream out = null;
        try {
            File dst = bgFile(ctx, threadKey);
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            in = new FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            in.close();
            in = null;
            out.close();
            out = null;
            if (dst.length() <= 0) return false;
            db.setChatBg(threadKey, dst.getAbsolutePath());
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            if (in != null) try {
                in.close();
            } catch (Exception ignored) {
            }
            if (out != null) try {
                out.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static void clearBackground(Context ctx, Db db, String threadKey) {
        if (ctx == null || db == null || threadKey == null) return;
        File f = bgFile(ctx, threadKey);
        if (f.exists()) f.delete();
        String old = db.chatBg(threadKey);
        if (old != null && old.length() > 0) {
            File oldFile = new File(old);
            if (!oldFile.getAbsolutePath().equals(f.getAbsolutePath())) oldFile.delete();
        }
        db.setChatBg(threadKey, null);
    }

    /**
     * Применяет аватарку/фон, пришедшие в приглашении или служебном письме.
     * Пустые строки означают «не менять», для очистки есть отдельные флаги.
     */
    public static void applyMedia(Context ctx, Db db, String threadKey, String avatarB64,
                                  String backgroundB64, boolean clearAvatar, boolean clearBg) {
        if (ctx == null || db == null || threadKey == null) return;
        String gid = groupIdFromThread(threadKey);
        if (clearAvatar) {
            Avatars.remove(ctx, avatarKey(gid));
        } else if (avatarB64 != null && avatarB64.length() > 0) {
            try {
                Avatars.saveSquareBytes(ctx, avatarKey(gid),
                        Base64.decode(avatarB64, Base64.DEFAULT), 192);
            } catch (Throwable ignored) {
            }
        }
        if (clearBg) {
            clearBackground(ctx, db, threadKey);
        } else if (backgroundB64 != null && backgroundB64.length() > 0) {
            try {
                saveBackgroundBytes(ctx, db, threadKey,
                        Base64.decode(backgroundB64, Base64.DEFAULT));
            } catch (Throwable ignored) {
            }
        }
    }

    /** Применяет имя/аватар участника, пришедшие в групповом конверте. */
    public static void applyMemberProfile(Context ctx, Db db, String threadKey,
                                          String email, String name, String avatarB64,
                                          boolean clearAvatar) {
        if (ctx == null || db == null || threadKey == null || email == null
                || email.trim().length() == 0) return;
        String e = email.trim();
        if (name != null && name.trim().length() > 0) {
            db.setGroupMemberName(threadKey, e, name.trim());
            db.updateGroupSenderName(threadKey, e, name.trim());
        }
        String key = memberAvatarKey(groupIdFromThread(threadKey), e);
        if (clearAvatar) {
            Avatars.remove(ctx, key);
        } else if (avatarB64 != null && avatarB64.length() > 0) {
            try {
                Avatars.saveSquareBytes(ctx, key,
                        Base64.decode(avatarB64, Base64.DEFAULT), 128);
            } catch (Throwable ignored) {
            }
        }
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

    public static String inviteBody(Context ctx, Db db, MailGroup g, Account self) {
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
            String me = self == null || self.email == null ? "" : self.email.trim();
            o.put("sn", selfName(db, g, self));
            // Своя аватарка приглашающего: по ней новый участник поймёт, кто его позвал.
            if (ctx != null && me.length() > 0) {
                File pa = Avatars.file(ctx, memberAvatarKey(g.groupId, me));
                if (pa.exists() && pa.length() > 0) {
                    String pav = imageBase64(pa, 512 * 1024);
                    if (pav.length() > 0) o.put("pa", pav);
                }
            }
            // Оформление группы: фото и фон едут вместе с приглашением, чтобы
            // новый участник сразу увидел тот же вид, что и остальные.
            if (ctx != null) {
                File af = Avatars.file(ctx, avatarKey(g.groupId));
                if (af.exists() && af.length() > 0) {
                    String av = imageBase64(af, 512 * 1024);
                    if (av.length() > 0) o.put("av", av);
                } else {
                    o.put("ac", true);
                }
                String bgPath = db.chatBg(g.threadKey);
                File bf = bgPath != null && bgPath.length() > 0
                        ? new File(bgPath) : bgFile(ctx, g.threadKey);
                if (bf.exists() && bf.length() > 0) {
                    String bg = imageBase64(bf, 4 * 1024 * 1024);
                    if (bg.length() > 0) o.put("bg", bg);
                } else {
                    o.put("bc", true);
                }
            }
            return INVITE_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Тело группового письма (текст, либо служебная реакция). */
    public static String messageBody(Db db, MailGroup g, Account self, String text,
                                     String reactionTarget, String emoji) {
        return messageBody(null, db, g, self, text, reactionTarget, emoji, "", "");
    }

    /** То же, но с контекстом: тогда к письму прикладывается аватарка автора. */
    public static String messageBody(Context ctx, Db db, MailGroup g, Account self,
                                     String text, String reactionTarget, String emoji) {
        return messageBody(ctx, db, g, self, text, reactionTarget, emoji, "", "");
    }

    /** Тело группового письма с цитатой (ответ на конкретное сообщение). */
    public static String messageBody(Db db, MailGroup g, Account self, String text,
                                     String reactionTarget, String emoji,
                                     String quoteAuthor, String quoteText) {
        return messageBody(null, db, g, self, text, reactionTarget, emoji,
                quoteAuthor, quoteText);
    }

    /** То же, но с контекстом: аватарка автора едет вместе с репликой. */
    public static String messageBody(Context ctx, Db db, MailGroup g, Account self,
                                     String text, String reactionTarget, String emoji,
                                     String quoteAuthor, String quoteText) {
        return envelopeBody(ctx, db, g, self, text, reactionTarget, emoji,
                quoteAuthor, quoteText, false, false, false, false, false, null, null);
    }

    /** Служебное письмо с текущим оформлением (аватарка и/или фон). */
    public static String stateBody(Context ctx, Db db, MailGroup g, Account self,
                                   boolean withAvatar, boolean withBackground,
                                   boolean clearAvatar, boolean clearBackground) {
        return stateBody(ctx, db, g, self, withAvatar, withBackground, clearAvatar,
                clearBackground, false);
    }

    public static String stateBody(Context ctx, Db db, MailGroup g, Account self,
                                   boolean withAvatar, boolean withBackground,
                                   boolean clearAvatar, boolean clearBackground,
                                   boolean clearSenderAvatar) {
        return stateBody(ctx, db, g, self, withAvatar, withBackground, clearAvatar,
                clearBackground, clearSenderAvatar, null);
    }

    /** То же, плюс события группы, которые увидят все участники. */
    public static String stateBody(Context ctx, Db db, MailGroup g, Account self,
                                   boolean withAvatar, boolean withBackground,
                                   boolean clearAvatar, boolean clearBackground,
                                   boolean clearSenderAvatar, List<Event> events) {
        return envelopeBody(ctx, db, g, self, "", null, null, "", "",
                withAvatar, withBackground, clearAvatar, clearBackground,
                clearSenderAvatar, null, events);
    }

    private static String envelopeBody(Context ctx, Db db, MailGroup g, Account self,
                                       String text, String reactionTarget, String emoji,
                                       String quoteAuthor, String quoteText,
                                       boolean withAvatar, boolean withBackground,
                                       boolean clearAvatar, boolean clearBackground,
                                       boolean clearSenderAvatar, String leaveEmail,
                                       List<Event> events) {
        if (g == null) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("g", g.groupId);
            o.put("n", g.name == null ? "" : g.name);
            o.put("m", memberJson(db.groupMembers(g.threadKey)));
            String me = self == null || self.email == null ? "" : self.email.trim();
            o.put("s", me);
            o.put("sn", selfName(db, g, self));
            o.put("b", text == null ? "" : text);
            if (reactionTarget != null && reactionTarget.length() > 0) {
                o.put("r", reactionTarget);
                o.put("e", emoji == null ? "" : emoji);
            }
            if (quoteAuthor != null && quoteAuthor.trim().length() > 0) {
                o.put("qa", quoteAuthor.trim());
                o.put("qt", quoteText == null ? "" : quoteText);
            }
            if (clearAvatar) o.put("ac", true);
            if (clearBackground) o.put("bc", true);
            if (clearSenderAvatar) o.put("sac", true);
            if (leaveEmail != null && leaveEmail.trim().length() > 0) {
                // Выход из группы: получатели должны убрать этот адрес из состава
                // и больше не отправлять ему групповые письма.
                o.put("lv", leaveEmail.trim());
            }
            if (events != null && !events.isEmpty()) o.put("evs", eventJson(events));
            if (ctx != null && !clearSenderAvatar && me.length() > 0) {
                File sa = Avatars.file(ctx, memberAvatarKey(g.groupId, me));
                String sav = imageBase64(sa, 512 * 1024);
                if (sav.length() > 0) o.put("sa", sav);
            }
            if (ctx != null && !clearAvatar && withAvatar) {
                File af = Avatars.file(ctx, avatarKey(g.groupId));
                String av = imageBase64(af, 512 * 1024);
                if (av.length() > 0) o.put("av", av);
            }
            if (ctx != null && !clearBackground && withBackground) {
                String bgPath = db.chatBg(g.threadKey);
                File bf = bgPath != null && bgPath.length() > 0
                        ? new File(bgPath) : bgFile(ctx, g.threadKey);
                String bg = imageBase64(bf, 4 * 1024 * 1024);
                if (bg.length() > 0) o.put("bg", bg);
            }
            return MESSAGE_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String reactionBody(String targetMsgid, String emoji) {
        return reactionBody(targetMsgid, emoji, 0, false, "");
    }

    /**
     * Реакция с контекстом исходного сообщения. Серверы (например, Gmail)
     * умеют переписывать Message-ID, поэтому для старых писем получатель
     * может найти цель по времени, автору и ключевому хешу первой строки.
     * Старые версии просто игнорируют новые поля.
     */
    public static String reactionBody(String targetMsgid, String emoji,
                                       long targetDate, boolean targetOutgoing,
                                       String lineDigest) {
        try {
            JSONObject o = new JSONObject();
            o.put("r", targetMsgid == null ? "" : targetMsgid);
            o.put("e", emoji == null ? "" : emoji);
            if (targetDate > 0) {
                o.put("d", targetDate);
                o.put("o", targetOutgoing);
            }
            if (lineDigest != null && lineDigest.length() > 0) {
                o.put("h", lineDigest);
            }
            return REACTION_PREFIX + o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Первая строка текста — устойчивая подсказка для старых реакций. */
    public static String reactionLine(String body) {
        if (body == null) return "";
        String s = body.replace("\r\n", "\n").replace('\r', '\n');
        int nl = s.indexOf('\n');
        if (nl >= 0) s = s.substring(0, nl);
        return s.trim();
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

    public static boolean isPair(String body) {
        return body != null && body.startsWith(PAIR_PREFIX);
    }

    /** Любой внутренний служебный префикс — такое письмо нельзя показывать текстом. */
    public static boolean isProtocolBody(String body) {
        return isGroupMessage(body) || isInvite(body) || isDirectReaction(body)
                || isPair(body) || MaskCommand.is(body);
    }

    private static JSONArray eventJson(List<Event> events) {
        JSONArray out = new JSONArray();
        if (events == null) return out;
        for (Event e : events) {
            if (e == null || e.code == null || e.code.trim().length() == 0) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("i", e.id == null || e.id.length() == 0
                        ? java.util.UUID.randomUUID().toString().replace("-", "") : e.id);
                o.put("c", e.code.trim());
                o.put("n", e.name == null ? "" : e.name.trim());
                if (e.oldName != null && e.oldName.trim().length() > 0) {
                    o.put("p", e.oldName.trim());
                }
                if (e.members != null && !e.members.isEmpty()) o.put("l", memberJson(e.members));
                out.put(o);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private static List<Event> parseEvents(JSONArray a) {
        List<Event> out = new ArrayList<Event>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Event e = new Event();
            e.id = o.optString("i", "");
            e.code = o.optString("c", "");
            e.name = o.optString("n", "");
            e.oldName = o.optString("p", "");
            e.members = parseMembers(o.optJSONArray("l"));
            if (e.code.length() > 0) out.add(e);
        }
        return out;
    }

    /** Человекочитаемый текст события на языке получателя. */
    public static String eventText(Event e, String actor, String targets) {
        if (e == null) return "";
        String a = actor == null ? "" : actor.trim();
        if (a.length() == 0) a = L.t("Участник");
        String t = targets == null ? "" : targets.trim();
        String code = e.code == null ? "" : e.code;
        if ("rename".equals(code)) {
            return String.format(L.t("Название группы изменено на «%s» (%s)"),
                    e.name == null ? "" : e.name.trim(), a);
        }
        if ("selfname".equals(code)) {
            String who = e.oldName == null ? "" : e.oldName.trim();
            if (who.length() == 0) who = a;
            return String.format(L.t("Участник %s теперь называется «%s»"),
                    who, e.name == null ? "" : e.name.trim());
        }
        if ("selfavatar".equals(code)) {
            return String.format(L.t("Аватарка участника %s обновлена"), a);
        }
        if ("selfavatar_clear".equals(code)) {
            return String.format(L.t("Участник %s убрал аватарку"), a);
        }
        if ("groupavatar".equals(code)) {
            return String.format(L.t("Аватарка группы обновлена (%s)"), a);
        }
        if ("groupavatar_clear".equals(code)) {
            return String.format(L.t("Аватарка группы убрана (%s)"), a);
        }
        if ("groupbg".equals(code)) {
            return String.format(L.t("Фон группы изменён (%s)"), a);
        }
        if ("groupbg_clear".equals(code)) {
            return String.format(L.t("Фон группы убран (%s)"), a);
        }
        if ("add".equals(code)) {
            return t.length() == 0
                    ? String.format(L.t("Участник %s добавил нового участника"), a)
                    : String.format(L.t("Участник %s добавил: %s"), a, t);
        }
        if ("leave".equals(code)) {
            return String.format(L.t("Участник %s вышел из группы"), a);
        }
        return "";
    }

    /** Вставляет события в локальный чат отправителя (он тоже должен их видеть). */
    public static void addLocalEvents(Db db, MailGroup g, Account self, List<Event> events) {
        if (db == null || g == null || events == null || events.isEmpty()) return;
        String email = self == null || self.email == null ? "" : self.email.trim();
        String actor = selfName(db, g, self);
        for (Event e : events) {
            String text = eventText(e, actor, e.target());
            if (text.length() == 0) continue;
            String id = e.id == null || e.id.length() == 0
                    ? java.util.UUID.randomUUID().toString().replace("-", "") : e.id;
            db.addLocalEvent(g.accountId, g.threadKey, text, email, actor, true,
                    "ev:" + id);
        }
    }

    /** Вставляет события, пришедшие от другого участника. */
    public static void addRemoteEvents(Db db, long accountId, String threadKey,
                                       GroupMessage gm) {
        if (db == null || gm == null || gm.events == null || gm.events.isEmpty()) return;
        String email = gm.sender == null ? "" : gm.sender.trim();
        String actor = gm.senderName == null ? "" : gm.senderName.trim();
        if (actor.length() == 0) actor = email;
        for (Event e : gm.events) {
            String text = eventText(e, actor, e.target());
            if (text.length() == 0) continue;
            String id = e.id == null || e.id.length() == 0
                    ? java.util.UUID.randomUUID().toString().replace("-", "") : e.id;
            db.addLocalEvent(accountId, threadKey, text, email, actor, false,
                    "ev:" + id);
        }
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
            v.avatar = o.optString("av", "");
            v.background = o.optString("bg", "");
            v.clearAvatar = o.optBoolean("ac", false);
            v.clearBackground = o.optBoolean("bc", false);
            v.inviterName = o.optString("sn", "");
            v.inviterAvatar = o.optString("pa", "");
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
            m.avatar = o.optString("av", "");
            m.background = o.optString("bg", "");
            m.clearAvatar = o.optBoolean("ac", false);
            m.clearBackground = o.optBoolean("bc", false);
            m.senderAvatar = o.optString("sa", "");
            m.clearSenderAvatar = o.optBoolean("sac", false);
            m.leaveEmail = o.optString("lv", "");
            m.events = parseEvents(o.optJSONArray("evs"));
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
            r.targetDate = o.optLong("d", 0);
            r.targetOutgoing = o.optBoolean("o", false);
            r.targetLineHash = o.optString("h", "");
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
                String body = inviteBody(ctx, db, g, a);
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
        return sendMembership(ctx, db, a, g, false, false, false, false, false);
    }

    /**
     * Рассылает служебное обновление состава/названия/оформления. Пузырь не
     * показывается: текст пустой. Через те же флаги уходит новая аватарка/фон.
     */
    public static boolean sendMembership(Context ctx, Db db, Account a, MailGroup g,
                                         boolean withAvatar, boolean withBackground,
                                         boolean clearAvatar, boolean clearBackground) {
        return sendMembership(ctx, db, a, g, withAvatar, withBackground, clearAvatar,
                clearBackground, false);
    }

    /**
     * То же плюс сброс личной аватарки отправителя (clearSenderAvatar).
     * Имя и новая личная аватарка уходят в каждом служебном обновлении.
     */
    public static boolean sendMembership(Context ctx, Db db, Account a, MailGroup g,
                                         boolean withAvatar, boolean withBackground,
                                         boolean clearAvatar, boolean clearBackground,
                                         boolean clearSenderAvatar) {
        return sendMembership(ctx, db, a, g, withAvatar, withBackground, clearAvatar,
                clearBackground, clearSenderAvatar, null);
    }

    /**
     * То же, плюс список событий. Получатели покажут их как системные строки
     * в чате; отправитель увидит их локально.
     */
    public static boolean sendMembership(Context ctx, Db db, Account a, MailGroup g,
                                         boolean withAvatar, boolean withBackground,
                                         boolean clearAvatar, boolean clearBackground,
                                         boolean clearSenderAvatar, List<Event> events) {
        if (ctx == null || db == null || a == null || g == null) return false;
        // Локальные события видны сразу, даже если писем пока некому слать.
        addLocalEvents(db, g, a, events);
        sendInvites(ctx, db, a, g, false);
        String to = join(recipients(db, a, g));
        if (to.length() == 0) return false;
        String body = stateBody(ctx, db, g, a, withAvatar, withBackground,
                clearAvatar, clearBackground, clearSenderAvatar, events);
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

    /** Отправляет всем участникам своё групповое имя и аватарку. */
    public static boolean sendMyProfile(Context ctx, Db db, Account a, MailGroup g,
                                        boolean clearAvatar) {
        return sendMyProfile(ctx, db, a, g, clearAvatar, null);
    }

    public static boolean sendMyProfile(Context ctx, Db db, Account a, MailGroup g,
                                        boolean clearAvatar, List<Event> events) {
        return sendMembership(ctx, db, a, g, false, false, false, false,
                clearAvatar, events);
    }

    /** Уведомляет участников о выходе и сообщает, чей адрес нужно убрать. */
    public static boolean sendLeave(Context ctx, Db db, Account a, MailGroup g) {
        if (ctx == null || db == null || a == null || g == null) return false;
        String to = join(recipients(db, a, g));
        if (to.length() == 0) return true;
        String me = a.email == null ? "" : a.email.trim();
        if (me.length() == 0) return false;
        List<Event> events = new ArrayList<Event>();
        events.add(Event.of("leave"));
        String body = envelopeBody(ctx, db, g, a, "", null, null, "", "",
                false, false, false, false, false, me, events);
        if (body.length() == 0) return false;
        try {
            MailService.sendGroup(ctx, db, a, to, g.name, body, null, 1,
                    g.threadKey, g.groupId);
            return true;
        } catch (Throwable e) {
            db.log(L.t("Группа"), L.t("Не удалось выйти из группы: ") + e);
            return false;
        }
    }

    /** Рассылает изменившееся оформление группы всем участникам. */
    public static boolean sendAppearance(Context ctx, Db db, Account a, MailGroup g,
                                         boolean withAvatar, boolean withBackground,
                                         boolean clearAvatar, boolean clearBackground) {
        return sendAppearance(ctx, db, a, g, withAvatar, withBackground,
                clearAvatar, clearBackground, null);
    }

    public static boolean sendAppearance(Context ctx, Db db, Account a, MailGroup g,
                                         boolean withAvatar, boolean withBackground,
                                         boolean clearAvatar, boolean clearBackground,
                                         List<Event> events) {
        return sendMembership(ctx, db, a, g, withAvatar, withBackground,
                clearAvatar, clearBackground, false, events);
    }

    /** Событие группы для показа участникам: кто, что и когда изменил. */
    public static class Event {
        public String id = "";
        public String code = "";
        public String name = "";
        public String oldName = "";
        public List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();

        public static Event rename(String title) {
            Event e = new Event();
            e.id = java.util.UUID.randomUUID().toString().replace("-", "");
            e.code = "rename";
            e.name = title == null ? "" : title.trim();
            return e;
        }

        public static Event selfName(String name) {
            return selfName("", name);
        }

        public static Event selfName(String oldName, String name) {
            Event e = new Event();
            e.id = java.util.UUID.randomUUID().toString().replace("-", "");
            e.code = "selfname";
            e.oldName = oldName == null ? "" : oldName.trim();
            e.name = name == null ? "" : name.trim();
            return e;
        }

        public static Event of(String code) {
            Event e = new Event();
            e.id = java.util.UUID.randomUUID().toString().replace("-", "");
            e.code = code == null ? "" : code;
            return e;
        }

        public static Event add(List<MailGroup.Member> added) {
            Event e = of("add");
            if (added != null) {
                for (MailGroup.Member m : added) {
                    if (m != null && m.email != null && m.email.trim().length() > 0) {
                        e.members.add(new MailGroup.Member(m.email.trim(),
                                m.name == null ? "" : m.name.trim(), m.invited));
                    }
                }
            }
            return e;
        }

        public String target() {
            StringBuilder sb = new StringBuilder();
            for (MailGroup.Member m : members) {
                if (m == null || m.email == null || m.email.trim().length() == 0) continue;
                if (sb.length() > 0) sb.append(", ");
                String n = m.name == null ? "" : m.name.trim();
                sb.append(n.length() > 0 ? n : m.email.trim());
            }
            return sb.toString();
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
        public String avatar = "";
        public String background = "";
        public boolean clearAvatar;
        public boolean clearBackground;
        public String inviterName = "";
        public String inviterAvatar = "";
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
        public String avatar = "";
        public String background = "";
        public String senderAvatar = "";
        public boolean clearAvatar;
        public boolean clearBackground;
        public boolean clearSenderAvatar;
        public String leaveEmail = "";
        public List<Event> events = new ArrayList<Event>();
    }

    public static class DirectReaction {
        public String target = "";
        public String emoji = "";
        /** Контекст цели для совместимости со старыми Message-ID. */
        public long targetDate;
        public boolean targetOutgoing;
        public String targetLineHash = "";
    }
}
