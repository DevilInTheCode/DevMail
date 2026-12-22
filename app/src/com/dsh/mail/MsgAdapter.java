package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Html;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.text.method.LinkMovementMethod;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MsgAdapter extends BaseAdapter {

    private static final int T_DATE = 0;
    private static final int T_IN = 1;
    private static final int T_OUT = 2;
    private static final int T_NEW = 3;
    private static final int T_SYSTEM = 4;

    private static class Row {
        int type;
        MailMessage msg;
        String label;
        long date;
    }

    /** Нажатие на вложение в пузыре: скачать / открыть. */
    public interface OnAttach {
        void onAttach(MailMessage m, AttachmentInfo a);
    }

    /** Нажатие на файл (не картинку и не голосовое): меню «Открыть / Сохранить / Поделиться». */
    public interface OnFile {
        void onFile(MailMessage m, AttachmentInfo a);
    }

    /** Обычное видео: открыть полноэкранный плеер со списком видео этого письма. */
    public interface OnVideo {
        void onVideo(MailMessage m, AttachmentInfo a);
    }

    /** Долгое нажатие в любом месте пузыря (не только по тексту). */
    public interface OnLongPress {
        void onLongPress(MailMessage m);
    }

    /** Тап по уже поставленной реакции: открыть выбор эмодзи. */
    public interface OnReaction {
        void onReaction(MailMessage m);
    }

    /** Двойной тап по сообщению: быстро выбрать реакцию. */
    public interface OnDoubleTap {
        void onDoubleTap(MailMessage m);
    }

    /** Кнопка «Повторить» на неотправленном сообщении. */
    public interface OnRetry {
        void onRetry(MailMessage m);
    }

    private final Context ctx;
    private final List<Row> rows = new ArrayList<Row>();
    private OnAttach onAttach;
    private OnFile onFile;
    private OnVideo onVideo;
    private OnLongPress onLongPress;
    private OnReaction onReaction;
    private OnDoubleTap onDoubleTap;
    private OnRetry onRetry;
    private Map<Long, List<AttachmentInfo>> atts = new HashMap<Long, List<AttachmentInfo>>();
    private Map<String, List<Reaction>> reactions = new HashMap<String, List<Reaction>>();
    /** Имена участников для подписей у аватарок реакций. */
    private Map<String, String> reactionNames = new HashMap<String, String>();
    private final Set<Long> downloading = new HashSet<Long>();
    private final Map<Long, Integer> downloadPercent = new HashMap<Long, Integer>();
    private long highlightId;
    /** id, до которого всё прочитано: более новые входящие подсвечиваются. */
    private long readMark;
    /** Слово поиска: подсвечиваем именно его в тексте письма. */
    private String needle = "";

    public MsgAdapter(Context c) {
        ctx = c;
    }

    public void setOnAttach(OnAttach l) {
        onAttach = l;
    }

    public void setOnFile(OnFile l) {
        onFile = l;
    }

    public void setOnVideo(OnVideo l) {
        onVideo = l;
    }

    public void setOnLongPress(OnLongPress l) {
        onLongPress = l;
    }

    public void setOnReaction(OnReaction l) {
        onReaction = l;
    }

    public void setOnDoubleTap(OnDoubleTap l) {
        onDoubleTap = l;
    }

    public void setOnRetry(OnRetry l) {
        onRetry = l;
    }

    public void setReactions(Map<String, List<Reaction>> map) {
        reactions = map == null ? new HashMap<String, List<Reaction>>() : map;
    }

    public void setReactionNames(Map<String, String> map) {
        reactionNames = new HashMap<String, String>();
        if (map == null) return;
        for (Map.Entry<String, String> en : map.entrySet()) {
            if (en.getKey() == null) continue;
            reactionNames.put(en.getKey().trim().toLowerCase(java.util.Locale.ROOT),
                    en.getValue() == null ? "" : en.getValue());
        }
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Кнопки/превью вложений под текстом пузыря. */
    private void bindAttachments(final View v, final MailMessage m) {
        LinearLayout box = (LinearLayout) v.findViewById(R.id.attBox);
        LinearLayout media = (LinearLayout) v.findViewById(R.id.mediaBox);
        if (box == null || media == null) return;
        box.removeAllViews();
        media.removeAllViews();
        List<AttachmentInfo> list = atts.get(m.id);
        if (list == null || list.isEmpty()) {
            box.setVisibility(View.GONE);
            media.setVisibility(View.GONE);
            return;
        }
        // Скачанные фото собираем в один коллаж над текстом (как в Telegram),
        // GIF и видео показываем отдельными превью с кнопкой Play.
        final List<AttachmentInfo> photos = new ArrayList<AttachmentInfo>();
        for (AttachmentInfo a : list) {
            if (a.isImage() && !a.isGif() && a.downloaded()) photos.add(a);
        }
        if (!photos.isEmpty()) {
            int screen = ctx.getResources().getDisplayMetrics().widthPixels;
            int available = screen - dp(84); // отступы пузыря и внешние поля
            int width = Math.min(available, dp(360));
            if (width < dp(160)) width = dp(160);
            PhotoCollage pc = new PhotoCollage(ctx);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    width, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = dp(4);
            plp.bottomMargin = dp(3);
            pc.setLayoutParams(plp);
            pc.setPhotos(photos, index -> {
                if (onAttach != null && index >= 0 && index < photos.size()) {
                    onAttach.onAttach(m, photos.get(index));
                }
            });
            media.addView(pc);
            media.setVisibility(View.VISIBLE);
        }
        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        int mediaWidth = Math.min(screen - dp(84), dp(320));
        if (mediaWidth < dp(160)) mediaWidth = dp(160);
        box.setVisibility(View.VISIBLE);
        for (final AttachmentInfo a : list) {
            if (photos.contains(a)) continue;
            if (a.isGif() && a.downloaded()) {
                addGifPreview(media, box, m, a, mediaWidth);
                continue;
            }
            if (a.isVideo() && a.downloaded()) {
                addVideoPreview(media, m, a, mediaWidth);
                continue;
            }
            if (a.isAudio()) {
                if (a.downloaded()) {
                    // У голосового имя файла — техническое, пользователю оно не нужно.
                    VoiceView vv = new VoiceView(ctx, a.path, a.emoji(),
                            a.isVoice() ? null : a.name);
                    LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                            dp(230), ViewGroup.LayoutParams.WRAP_CONTENT);
                    vlp.topMargin = dp(4);
                    vv.setLayoutParams(vlp);
                    box.addView(vv);
                } else {
                    addFileCard(box, m, a);
                }
                continue;
            }
            addFileCard(box, m, a);
        }
    }

    /** GIF с ручным запуском: первый кадр и кнопка Play. */
    private void addGifPreview(LinearLayout media, LinearLayout box, final MailMessage m,
                               final AttachmentInfo a, int width) {
        final FrameLayout wrap = new FrameLayout(ctx);
        final GifView gif = new GifView(ctx);
        if (!gif.setSource(a.path)) {
            addFileCard(box, m, a);
            return;
        }
        int sw = Math.max(1, gif.sourceWidth());
        int sh = Math.max(1, gif.sourceHeight());
        int height = Math.max(dp(120), Math.min(dp(320), width * sh / sw));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(3);
        wrap.setLayoutParams(lp);
        wrap.addView(gif, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ImageView play = Ui.playButton(ctx, dp(54));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(54), dp(54));
        plp.gravity = Gravity.CENTER;
        wrap.addView(play, plp);

        TextView badge = new TextView(ctx);
        badge.setText("GIF");
        badge.setTextSize(10);
        badge.setTextColor(Color.WHITE);
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable gb = new GradientDrawable();
        gb.setColor(0x99000000);
        gb.setCornerRadius(dp(8));
        badge.setBackground(gb);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        blp.leftMargin = dp(7);
        blp.bottomMargin = dp(7);
        wrap.addView(badge, blp);

        wrap.setOnClickListener(x -> {
            if (gif.isPlaying()) {
                gif.pause();
                play.setVisibility(View.VISIBLE);
            } else {
                gif.play();
                play.setVisibility(View.GONE);
            }
        });
        media.addView(wrap);
        media.setVisibility(View.VISIBLE);
    }

    /** Видео и кружок: встроенный плеер с кадром и кнопкой Play, без отдельного экрана. */
    private void addVideoPreview(LinearLayout media, final MailMessage m,
                                 final AttachmentInfo a, int width) {
        boolean circle = a.isVideoCircle();
        int w = circle ? Math.min(dp(210), width) : width;
        int h = circle ? w : Math.max(dp(150), Math.min(dp(300), w * 9 / 16));
        VideoPreview vp = new VideoPreview(ctx, a, circle, w, h);
        if (!circle) {
            vp.setOpenAction(() -> {
                if (onVideo != null) onVideo.onVideo(m, a);
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(3);
        vp.setLayoutParams(lp);
        media.addView(vp);
        media.setVisibility(View.VISIBLE);
    }

    /** Карточка файла: иконка типа, имя, размер и действие — вместо простой строки. */
    private void addFileCard(LinearLayout box, final MailMessage m, final AttachmentInfo a) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(8), dp(7), dp(10), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.attr(ctx, R.attr.c_chip));
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);

        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(dp(252), Math.max(dp(176), screen - dp(112)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        card.setLayoutParams(lp);

        TextView icon = new TextView(ctx);
        icon.setText(fileIcon(a));
        icon.setTextSize(18);
        icon.setTextColor(Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(fileColor(a));
        ib.setCornerRadius(dp(12));
        icon.setBackground(ib);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(42), dp(42));
        ilp.rightMargin = dp(10);
        card.addView(icon, ilp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        card.addView(texts, tlp);

        TextView title = new TextView(ctx);
        title.setTextSize(13);
        title.setTextColor(Ui.attr(ctx, R.attr.c_text));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        if (a.isVoice()) {
            title.setText(L.t("Голосовое сообщение"));
        } else {
            // У остальных вложений подпись — имя файла.
            title.setText(a.name == null || a.name.length() == 0 ? L.t("Файл") : a.name);
        }
        texts.addView(title);

        String size = a.prettySize();
        StringBuilder sub = new StringBuilder();
        if (size.length() > 0) sub.append(size);
        if (!a.downloaded()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("⬇ ").append(L.t("Загрузить"));
        }
        if (sub.length() > 0) {
            TextView subText = new TextView(ctx);
            subText.setTextSize(11);
            subText.setTextColor(Ui.attr(ctx, R.attr.c_text2));
            subText.setSingleLine(true);
            subText.setEllipsize(TextUtils.TruncateAt.END);
            subText.setText(sub.toString());
            subText.setPadding(0, dp(2), 0, 0);
            texts.addView(subText);
        }
        if (!a.downloaded() && downloading.contains(a.id)) {
            ProgressBar pb = new ProgressBar(ctx, null,
                    android.R.attr.progressBarStyleHorizontal);
            pb.setMinimumHeight(0);
            pb.setPadding(0, 0, 0, 0);
            pb.setMax(100);
            Integer pct = downloadPercent.get(a.id);
            if (pct == null || pct < 0) {
                pb.setIndeterminate(true);
            } else {
                pb.setProgress(pct);
            }
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(
                    Ui.attr(ctx, R.attr.c_accent)));
            pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    Ui.attr(ctx, R.attr.c_divider)));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
            plp.topMargin = dp(4);
            texts.addView(pb, plp);
        }

        TextView action = new TextView(ctx);
        action.setText(a.downloaded() ? "›" : "⬇");
        action.setTextSize(a.downloaded() ? 20 : 16);
        action.setTextColor(a.downloaded()
                ? Ui.attr(ctx, R.attr.c_text2) : Ui.attr(ctx, R.attr.c_accent));
        action.setGravity(Gravity.CENTER);
        action.setPadding(dp(8), 0, 0, 0);
        card.addView(action);

        card.setOnClickListener(x -> {
            // Всё, что ещё не скачано, сначала тянем с прогрессом.
            if (!a.downloaded() || a.isImage()) {
                if (onAttach != null) onAttach.onAttach(m, a);
            } else if (onFile != null) {
                onFile.onFile(m, a);
            } else if (onAttach != null) {
                onAttach.onAttach(m, a);
            }
        });
        box.addView(card);
    }

    /** Показывает прогресс скачивания вложения под его карточкой. */
    public void startDownload(long attachmentId) {
        downloading.add(attachmentId);
        downloadPercent.put(attachmentId, -1);
        notifyDataSetChanged();
    }

    public void updateDownload(long attachmentId, int percent) {
        if (!downloading.contains(attachmentId)) return;
        downloadPercent.put(attachmentId, percent);
        notifyDataSetChanged();
    }

    public void finishDownload(long attachmentId) {
        downloading.remove(attachmentId);
        downloadPercent.remove(attachmentId);
        notifyDataSetChanged();
    }

    /** Старые версии подставляли в текст имя файла; в пузыре это лишнее. */
    private boolean isFilenameCaption(String text, List<AttachmentInfo> list) {
        if (text == null || list == null || list.isEmpty()) return false;
        String s = text.trim();
        if (s.length() == 0) return false;
        StringBuilder names = new StringBuilder();
        String first = null;
        for (AttachmentInfo a : list) {
            if (a == null) continue;
            String n = a.name == null ? "" : a.name.trim();
            if (n.length() == 0) continue;
            if (first == null) first = n;
            if (names.length() > 0) names.append(", ");
            names.append(n);
        }
        if (names.length() > 0) {
            String joined = names.toString();
            if (s.equals("📎 " + joined) || s.equals("📤 " + joined)) return true;
            if (first != null
                    && s.equals("📤 " + first + " +" + (list.size() - 1))) return true;
        }
        if (list.size() == 1) {
            AttachmentInfo a = list.get(0);
            String n = a == null || a.name == null ? "" : a.name.trim();
            if (n.length() > 0 && s.endsWith(" " + n)) {
                String prefix = s.substring(0, s.length() - n.length() - 1).trim();
                if (prefix.equals(fileIcon(a)) || prefix.equals("📤")
                        || prefix.equals("⏺")) return true;
            }
        }
        return false;
    }

    private String fileIcon(AttachmentInfo a) {
        if (a.isGif()) return "🎞";
        if (a.isVideo()) return "🎬";
        if (a.isImage()) return "🖼";
        if (a.isAudio()) return a.isVoice() ? "🎤" : "🔊";
        String n = a.name == null ? "" : a.name.toLowerCase(java.util.Locale.ROOT);
        if (n.endsWith(".pdf")) return "📕";
        if (n.endsWith(".doc") || n.endsWith(".docx") || n.endsWith(".rtf")) return "📄";
        if (n.endsWith(".xls") || n.endsWith(".xlsx") || n.endsWith(".csv")) return "📊";
        if (n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z")
                || n.endsWith(".gz") || n.endsWith(".tar")) return "🗜";
        if (n.endsWith(".apk")) return "📦";
        return "📎";
    }

    private int fileColor(AttachmentInfo a) {
        if (a.isGif()) return 0xFFB45CE0;
        if (a.isVideo()) return 0xFF7A5AF8;
        if (a.isImage()) return 0xFF2B92F6;
        if (a.isAudio()) return 0xFFF58E36;
        String n = a.name == null ? "" : a.name.toLowerCase(java.util.Locale.ROOT);
        if (n.endsWith(".pdf")) return 0xFFE05A5A;
        if (n.endsWith(".xls") || n.endsWith(".xlsx") || n.endsWith(".csv")) return 0xFF2E9E6B;
        if (n.endsWith(".zip") || n.endsWith(".rar") || n.endsWith(".7z")
                || n.endsWith(".gz") || n.endsWith(".tar")) return 0xFF8A6BE8;
        if (n.endsWith(".doc") || n.endsWith(".docx") || n.endsWith(".rtf")) return 0xFF3A7BD5;
        return 0xFF24B3E7;
    }

    public void setSearchNeedle(String q) {
        needle = q == null ? "" : q.trim();
    }

    public void setHighlight(long messageId) {
        highlightId = messageId;
        notifyDataSetChanged();
    }

    public void setReadMark(long id) {
        readMark = id;
    }

    /** Убирает разделитель «Новые сообщения»: пользователь дочитал до конца. */
    public void clearNewDivider() {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).type == T_NEW) rows.remove(i);
        }
    }

    public void setMessages(List<MailMessage> list, Map<Long, List<AttachmentInfo>> attachments) {
        setMessages(list, attachments, -1);
    }

    /**
     * @param newMark id последнего просмотренного письма: перед первым более новым
     *                входящим вставляется разделитель «Непрочитанные». -1 — не вставлять.
     */
    public void setMessages(List<MailMessage> list, Map<Long, List<AttachmentInfo>> attachments, long newMark) {
        rows.clear();
        atts = attachments;
        long lastDay = -1;
        boolean marked = false;
        for (MailMessage m : list) {
            if (lastDay < 0 || !Ui.sameDay(lastDay, m.date)) {
                Row r = new Row();
                r.type = T_DATE;
                r.label = Ui.dayLabel(m.date);
                r.date = m.date;
                rows.add(r);
                lastDay = m.date;
            }
            if (!marked && newMark >= 0 && !m.outgoing && m.id > newMark) {
                Row nr = new Row();
                nr.type = T_NEW;
                nr.label = L.t("Непрочитанные");
                rows.add(nr);
                marked = true;
            }
            Row r = new Row();
            if (m.body != null && m.body.startsWith(GroupChat.EVENT_PREFIX)) {
                r.type = T_SYSTEM;
                r.label = m.body.substring(GroupChat.EVENT_PREFIX.length());
            } else {
                r.type = m.outgoing ? T_OUT : T_IN;
            }
            r.msg = m;
            r.date = m.date;
            rows.add(r);
        }
        notifyDataSetChanged();
    }

    /** Весь текст переписки — для кнопки «Скопировать журнал». */
    public String dumpText() {
        StringBuilder sb = new StringBuilder();
        for (Row r : rows) {
            if (r.msg == null) continue;
            String text = r.msg.body == null ? "" : r.msg.body;
            if (text.startsWith(GroupChat.EVENT_PREFIX)) {
                text = text.substring(GroupChat.EVENT_PREFIX.length());
            }
            sb.append(Ui.timeShort(r.msg.date)).append(' ')
                    .append(Ui.dayLabel(r.msg.date)).append('\n')
                    .append(text).append("\n\n");
        }
        return sb.toString().trim();
    }

    public MailMessage messageAt(int pos) {
        if (pos < 0 || pos >= rows.size()) return null;
        return rows.get(pos).msg;
    }

    public boolean isNewDivider(int pos) {
        return pos >= 0 && pos < rows.size() && rows.get(pos).type == T_NEW;
    }

    /** Дата, к которой относится строка: для разделителя — его день, для письма — дата письма. */
    public long dateAt(int pos) {
        if (pos < 0 || pos >= rows.size()) return -1;
        Row r = rows.get(pos);
        if (r.type == T_NEW) return -1;
        return r.date;
    }

    /** Позиция разделителя «Новые сообщения», иначе -1. */
    public int newDividerPos() {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).type == T_NEW) return i;
        }
        return -1;
    }

    /** id первого непрочитанного входящего письма после отметки mark (0 — нет). */
    public long firstUnreadId(long mark) {
        long best = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.msg == null || r.msg.outgoing) continue;
            if (r.msg.id > mark && (best == 0 || r.msg.id < best)) best = r.msg.id;
        }
        return best;
    }

    public int positionOfMessage(long id) {
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.msg != null && r.msg.id == id) return i;
        }
        return -1;
    }

    /** Первое письмо на позиции pos или ниже (пропускаем разделители дней). */
    public MailMessage messageNear(int pos) {
        for (int i = Math.max(0, pos); i < rows.size() && i < pos + 4; i++) {
            if (rows.get(i).msg != null) return rows.get(i).msg;
        }
        return null;
    }

    /** Сколько писем (не разделителей) находится ниже позиции pos. */
    /** Есть ли строки ниже позиции (для кнопки «вниз»). */
    public boolean hasMessagesAfter(int pos) {
        for (int i = Math.max(0, pos) + 1; i < rows.size(); i++) {
            if (rows.get(i).msg != null) return true;
        }
        return false;
    }

    /** Непрочитанные входящие ниже позиции: всё, что новее отметки просмотра. */
    public int unreadAfter(int pos, long seenMark) {
        int n = 0;
        for (int i = Math.max(0, pos) + 1; i < rows.size(); i++) {
            MailMessage m = rows.get(i).msg;
            if (m != null && !m.outgoing && m.id > seenMark) n++;
        }
        return n;
    }

    /** id последнего письма в списке. */
    public long maxId() {
        long id = 0;
        for (Row r : rows) {
            if (r.msg != null && r.msg.id > id) id = r.msg.id;
        }
        return id;
    }

    /** Первая строка, дата которой не раньше midnight; -1 — таких нет. */
    public int positionForDay(long midnight) {
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.type == T_NEW) continue;
            if (r.date >= midnight) return i;
        }
        return -1;
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Object getItem(int position) {
        return rows.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 5;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public boolean isEnabled(int position) {
        int t = rows.get(position).type;
        return t != T_DATE && t != T_SYSTEM;
    }

    private boolean sameSide(int position, boolean out) {
        if (position < 0 || position >= rows.size()) return false;
        Row r = rows.get(position);
        return r.type == (out ? T_OUT : T_IN);
    }

    /**
     * Аватарка автора в группе. Сначала личная аватарка участника именно
     * этого группового чата, затем обычная аватарка контакта.
     */
    private Bitmap groupAvatarFor(MailMessage m, String email, int size) {
        String key = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        if (key.length() == 0) return null;
        if (m != null && m.isGroup()) {
            String gid = GroupChat.groupIdFromThread(m.threadKey);
            if (gid.length() > 0) {
                Bitmap b = Avatars.load(ctx, GroupChat.memberAvatarKey(gid, key), size);
                if (b != null) return b;
            }
        }
        return Avatars.load(ctx, key, size);
    }

    private String senderKey(MailMessage m) {
        if (m == null) return "";
        String s = m.peerEmail == null ? "" : m.peerEmail.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.length() == 0 && m.peerName != null) s = m.peerName.trim().toLowerCase(java.util.Locale.ROOT);
        return s;
    }

    /** Соседние пузыри соединяем полосой только у одного и того же автора. */
    private boolean sameAuthor(int position, MailMessage current, boolean out) {
        if (position < 0 || position >= rows.size()) return false;
        Row r = rows.get(position);
        if (r.type != (out ? T_OUT : T_IN) || r.msg == null) return false;
        if (out) return true;
        if (current == null || !current.isGroup()) return true;
        return senderKey(r.msg).equals(senderKey(current));
    }

    @Override
    public View getView(int position, View convert, ViewGroup parent) {
        Row r = rows.get(position);
        if (r.type == T_NEW) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(ctx).inflate(R.layout.item_new, parent, false);
            }
            ((TextView) v.findViewById(R.id.newChip)).setText(r.label);
            return v;
        }
        if (r.type == T_DATE) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(ctx).inflate(R.layout.item_date, parent, false);
            }
            ((TextView) v.findViewById(R.id.chip)).setText(r.label);
            return v;
        }
        if (r.type == T_SYSTEM) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(ctx).inflate(R.layout.item_system_event, parent, false);
            }
            ((TextView) v.findViewById(R.id.eventChip)).setText(r.label);
            return v;
        }
        boolean out = r.type == T_OUT;
        View v = convert;
        if (v == null) {
            v = LayoutInflater.from(ctx).inflate(
                    out ? R.layout.item_msg_out : R.layout.item_msg_in, parent, false);
        }
        final MailMessage m = r.msg;
        v.setTranslationX(0);
        // Зашифрованные письма обводим тонкой зелёной рамкой.
        boolean unread = !out && readMark > 0 && m.id > readMark;
        int bubbleBg;
        if (out) {
            bubbleBg = m.enc ? R.drawable.bubble_out_enc : R.drawable.bubble_out;
        } else {
            bubbleBg = m.enc ? (unread ? R.drawable.bubble_in_unread_enc : R.drawable.bubble_in_enc)
                    : (unread ? R.drawable.bubble_in_unread : R.drawable.bubble_in);
        }
        View bubbleView = v.findViewById(R.id.bubble);
        bubbleView.setBackground(ctx.getResources().getDrawable(bubbleBg, ctx.getTheme()));
        // Сообщение, удаление у собеседника которого уже запрошено, остаётся
        // в истории, но становится полупрозрачным.
        bubbleView.setAlpha(m.deletedForPeer ? 0.42f : 1f);
        TextView sender = (TextView) v.findViewById(R.id.sender);
        String who = m.peerName != null && m.peerName.trim().length() > 0
                ? m.peerName : m.peerEmail;
        String authorKey = senderKey(m);
        int authorColor = Ui.avatarColor(authorKey);
        if (sender != null) {
            if (!out && m.isGroup()) {
                sender.setText(who);
                sender.setTextColor(authorColor);
                sender.setVisibility(who == null || who.length() == 0 ? View.GONE : View.VISIBLE);
            } else {
                sender.setVisibility(View.GONE);
            }
        }
        ImageView senderAvatar = (ImageView) v.findViewById(R.id.senderAvatar);
        if (senderAvatar != null) {
            // Аватарка собеседника нужна только в группе, где по ней видно
            // автора. В личном диалоге это лишний шум: там всего два человека.
            if (!out && m.isGroup() && authorKey.length() > 0) {
                Bitmap photo = groupAvatarFor(m, authorKey, dp(30));
                if (photo == null) {
                    photo = Ui.letterBitmap(Ui.initials(who, authorKey), authorColor, dp(30));
                }
                senderAvatar.setImageBitmap(photo);
                senderAvatar.setVisibility(View.VISIBLE);
            } else {
                senderAvatar.setImageDrawable(null);
                senderAvatar.setVisibility(View.GONE);
            }
        }
        // Полоса идёт по краю экрана и объединяет соседние пузыри одного автора.
        // У входящих она слева, у моих — справа; дата/разделитель разрывают группу.
        boolean prevSame = sameAuthor(position - 1, m, out);
        boolean nextSame = sameAuthor(position + 1, m, out);
        int railColor = out ? Ui.attr(ctx, R.attr.c_accent)
                : (m.isGroup() ? authorColor : 0xFF4C8DFF);
        v.setBackground(new GroupRailDrawable(railColor, out, dp(3),
                !prevSame, !nextSame));
        View quoteBox = v.findViewById(R.id.quoteBox);
        if (m.quoteText != null && m.quoteText.trim().length() > 0) {
            quoteBox.setVisibility(View.VISIBLE);
            ((TextView) v.findViewById(R.id.quoteAuthor)).setText(
                    m.quoteAuthor != null && m.quoteAuthor.length() > 0 ? m.quoteAuthor : L.t("Цитата"));
            ((TextView) v.findViewById(R.id.quoteText)).setText(m.quoteText);
        } else {
            quoteBox.setVisibility(View.GONE);
        }
        TextView body = (TextView) v.findViewById(R.id.body);
        CharSequence text = m.body == null ? "" : m.body;
        if (!out && !m.enc && m.html != null && m.html.trim().length() > 0) {
            try {
                CharSequence rich = Html.fromHtml(HtmlText.clean(m.html), Html.FROM_HTML_MODE_LEGACY);
                if (rich != null && rich.length() > 0) text = rich;
            } catch (Throwable ignored) {
            }
        }
        text = Quoted.style(ctx, text);
        // Ссылки-приглашения devmail:// штатный Linkify не распознаёт —
        // размечаем их сами, иначе тап по ссылке ничего не делает.
        text = InviteLinks.apply(ctx, body, text);
        body.setText(text);
        if (needle.length() > 0) highlightWord(body);
        boolean hasAtts = atts.get(m.id) != null && !atts.get(m.id).isEmpty();
        String empty = L.t("(пустое сообщение)");
        boolean protocol = GroupChat.isProtocolBody(m.body == null ? "" : m.body);
        boolean filenameCaption = isFilenameCaption(text.toString(), atts.get(m.id));
        body.setVisibility(protocol || filenameCaption || (hasAtts
                && (text.length() == 0 || empty.equals(text.toString())))
                ? View.GONE : View.VISIBLE);
        body.setBackgroundResource(needle.length() == 0 && highlightId != 0 && m.id == highlightId
                ? R.drawable.hl_bg : 0);
        body.setMovementMethod(body.getMovementMethod() != null ? body.getMovementMethod()
                : (text instanceof Spanned ? LinkMovementMethod.getInstance() : null));
        // Долгое нажатие вешаем на весь пузырь, а не только на TextView:
        // иначе поля вокруг текста и область вложений не открывали меню.
        View.OnLongClickListener press = x -> {
            if (onLongPress != null) {
                onLongPress.onLongPress(m);
                return true;
            }
            return false;
        };
        v.setOnLongClickListener(press);
        View bubble = v.findViewById(R.id.bubble);
        if (bubble != null) bubble.setOnLongClickListener(press);
        body.setOnLongClickListener(press);
        bindAttachments(v, m);
        TextView editedMark = (TextView) v.findViewById(R.id.editedMark);
        if (editedMark != null) {
            editedMark.setText(L.t("изм."));
            editedMark.setVisibility(m.editedAt > 0 ? View.VISIBLE : View.GONE);
        }
        TextView meta = (TextView) v.findViewById(R.id.meta);
        meta.setText(Ui.timeShort(m.date));
        TextView dateMeta = (TextView) v.findViewById(R.id.dateMeta);
        if (dateMeta != null) {
            boolean today = Ui.sameDay(System.currentTimeMillis(), m.date);
            dateMeta.setText(today ? "" : Ui.dateShort(m.date));
            dateMeta.setVisibility(today ? View.GONE : View.VISIBLE);
        }

        TextView state = (TextView) v.findViewById(R.id.state);
        if (state != null) {
            String mark = "";
            float alpha = 1f;
            boolean bold = false;
            if (m.outgoing) {
                if (m.state == MailMessage.ST_SENDING) mark = "🕓";
                else if (m.state == MailMessage.ST_FAILED) mark = "⚠";
                else if (m.state == MailMessage.ST_SENT) {
                    mark = "✓";
                    alpha = 0.5f;
                } else if (m.state == MailMessage.ST_DELIVERED) {
                    mark = "✓✓";
                    alpha = 0.5f;
                }
                // Прочитано — единственный случай, когда галочки видны полностью.
                if (m.readAt > 0) {
                    mark = "✔✔";
                    alpha = 1f;
                    bold = true;
                }
            }
            state.setText(mark);
            state.setVisibility(mark.length() == 0 ? View.GONE : View.VISIBLE);
            state.setAlpha(alpha);
            state.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
            if (m.state == MailMessage.ST_FAILED) {
                state.setTextColor(0xFFFF5252);
            } else {
                state.setTextColor(Ui.attr(ctx, R.attr.c_text2));
            }
        }
        View retryOverlay = v.findViewById(R.id.retryOverlay);
        TextView btnRetry = (TextView) v.findViewById(R.id.btnRetry);
        if (retryOverlay != null && btnRetry != null) {
            boolean failed = out && m.state == MailMessage.ST_FAILED;
            retryOverlay.setVisibility(failed ? View.VISIBLE : View.GONE);
            if (failed) {
                btnRetry.setText(L.t("Повторить"));
                btnRetry.setOnClickListener(x -> {
                    if (onRetry != null) onRetry.onRetry(m);
                });
            } else {
                btnRetry.setOnClickListener(null);
            }
        }
        bindReactions(v, m);
        GestureDetector gd = new GestureDetector(ctx,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        // GestureDetector должен видеть весь жест, иначе
                        // двойной тап не собирается из двух коротких касаний.
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (onDoubleTap != null) onDoubleTap.onDoubleTap(m);
                        return true;
                    }
                });
        View.OnTouchListener tap = (view, event) -> {
            gd.onTouchEvent(event);
            // Возвращаем false: иначе перехватим долгое нажатие и ссылки,
            // которые обрабатывает сам пузырь.
            return false;
        };
        if (bubble != null) bubble.setOnTouchListener(tap);
        if (body != null) body.setOnTouchListener(tap);
        return v;
    }

    /** Реакции: в одной строке со временем сообщения, аватарки при 1–3 реакциях. */
    private void bindReactions(View v, MailMessage m) {
        LinearLayout box = (LinearLayout) v.findViewById(R.id.reactions);
        if (box == null) return;
        box.removeAllViews();
        List<Reaction> rs = m.msgid == null || m.msgid.length() == 0
                ? null : reactions.get(m.msgid);
        if (rs == null || rs.isEmpty()) {
            box.setVisibility(View.GONE);
            return;
        }
        LinkedHashMap<String, List<Reaction>> groups =
                new LinkedHashMap<String, List<Reaction>>();
        int total = 0;
        for (Reaction r : rs) {
            if (r == null || r.emoji == null || r.emoji.length() == 0) continue;
            List<Reaction> list = groups.get(r.emoji);
            if (list == null) {
                list = new ArrayList<Reaction>();
                groups.put(r.emoji, list);
            }
            list.add(r);
            total++;
        }
        if (total == 0) {
            box.setVisibility(View.GONE);
            return;
        }
        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        // Реакции теперь стоят в одной строке со временем: прикидываем их
        // максимальную ширину, оставляя место на дату и время, чтобы правый
        // край пузыря не обрезался.
        int maxW = Math.min(screen - dp(180), dp(240));
        if (maxW < dp(120)) maxW = dp(120);
        LinearLayout row = null;
        int rowW = 0;
        for (Map.Entry<String, List<Reaction>> en : groups.entrySet()) {
            final List<Reaction> reactors = en.getValue();
            View pill = total <= 3
                    ? avatarPill(en.getKey(), reactors, m)
                    : countPill(en.getKey(), reactors.size());
            pill.setOnClickListener(x -> {
                if (onReaction != null) onReaction.onReaction(m);
            });
            pill.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int w = pill.getMeasuredWidth();
            if (row == null || (row.getChildCount() > 0 && rowW + w + dp(4) > maxW)) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(3);
                box.addView(row, rlp);
                rowW = 0;
            }
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = dp(4);
            row.addView(pill, plp);
            rowW += w + dp(4);
        }
        box.setVisibility(View.VISIBLE);
    }

    private View basePill() {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.reaction_bg);
        pill.setMinimumHeight(dp(24));
        pill.setPadding(dp(6), dp(2), dp(7), dp(2));
        pill.setClickable(true);
        return pill;
    }

    private View countPill(String emoji, int count) {
        TextView pill = new TextView(ctx);
        pill.setText(emoji + " " + count);
        pill.setTextSize(13);
        pill.setTextColor(Ui.attr(ctx, R.attr.c_text));
        pill.setGravity(Gravity.CENTER);
        pill.setBackgroundResource(R.drawable.reaction_bg);
        pill.setMinimumHeight(dp(24));
        pill.setPadding(dp(6), dp(2), dp(7), dp(2));
        pill.setClickable(true);
        return pill;
    }

    private View avatarPill(final String emoji, List<Reaction> reactors, MailMessage m) {
        final LinearLayout pill = (LinearLayout) basePill();
        TextView e = new TextView(ctx);
        e.setText(emoji);
        e.setTextSize(13);
        e.setTextColor(Ui.attr(ctx, R.attr.c_text));
        pill.addView(e);
        int n = Math.min(3, reactors.size());
        if (n > 0) {
            FrameLayout stack = new FrameLayout(ctx);
            int step = dp(13);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    dp(20) + (n - 1) * step, dp(20));
            slp.leftMargin = dp(4);
            pill.addView(stack, slp);
            for (int i = 0; i < n; i++) {
                Reaction rr = reactors.get(i);
                View av = reactionAvatar(rr == null ? "" : rr.reactor, m);
                FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(20), dp(20));
                alp.leftMargin = i * step;
                stack.addView(av, alp);
            }
        }
        return pill;
    }

    private View reactionAvatar(String email, MailMessage m) {
        String key = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        String name = reactionNames.get(key);
        String label = name != null && name.trim().length() > 0 ? name : email;
        Bitmap bm = groupAvatarFor(m, key, dp(20));
        if (bm != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageBitmap(bm);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.circle(Ui.attr(ctx, R.attr.c_chip)));
            iv.setPadding(dp(1), dp(1), dp(1), dp(1));
            iv.setContentDescription(label);
            return iv;
        }
        TextView tv = new TextView(ctx);
        String ini = Ui.initials(name, email);
        tv.setText(ini.length() > 0 ? ini.substring(0, 1) : "?");
        tv.setTextSize(9);
        tv.setTextColor(Color.WHITE);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(Ui.circle(Ui.avatarColor(email)));
        tv.setContentDescription(label);
        return tv;
    }

    /** Подсветка найденного слова внутри текста пузыря (не всего сообщения). */
    private void highlightWord(TextView body) {
        CharSequence base = body.getText();
        if (base == null || base.length() == 0) return;
        String low = base.toString().toLowerCase(java.util.Locale.ROOT);
        String n = needle.toLowerCase(java.util.Locale.ROOT);
        int idx = low.indexOf(n);
        if (idx < 0) return;
        SpannableStringBuilder sb = new SpannableStringBuilder(base);
        int accent = Ui.attr(ctx, R.attr.c_accent);
        int bg = (accent & 0x00FFFFFF) | 0x66000000;
        int guard = 0;
        while (idx >= 0 && guard++ < 200) {
            sb.setSpan(new BackgroundColorSpan(bg), idx, idx + n.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), idx, idx + n.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            idx = low.indexOf(n, idx + n.length());
        }
        body.setText(sb);
    }
}
