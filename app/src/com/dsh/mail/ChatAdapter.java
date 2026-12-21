package com.dsh.mail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChatAdapter extends BaseAdapter {

    private final Context ctx;
    private final List<ChatItem> items = new ArrayList<ChatItem>();
    /** Строки списка: либо чат (ChatItem), либо заголовок-спойлер аккаунта (Group). */
    private final List<Object> rows = new ArrayList<Object>();
    private List<Account> accounts = new ArrayList<Account>();
    private Map<Long, Integer> accColors = new HashMap<Long, Integer>();
    /** Состояние синхронизации ящика: 1 — идёт обновление, 2 — ошибка. */
    private Map<Long, Integer> accState = new HashMap<Long, Integer>();

    public static final int STATE_SYNC = 1;
    public static final int STATE_ERROR = 2;

    public void setAccountState(Map<Long, Integer> states) {
        accState = states == null ? new HashMap<Long, Integer>() : states;
        notifyDataSetChanged();
    }

    private int stateOf(long accountId) {
        Integer v = accState.get(accountId);
        return v == null ? 0 : v.intValue();
    }

    /** Цвета аккаунтов: один и тот же в шапке и в метках чатов. */
    public void setAccountColors(Map<Long, Integer> colors) {
        accColors = colors == null ? new HashMap<Long, Integer>() : colors;
    }

    private Map<String, String> drafts = new HashMap<String, String>();
    /** 1 — плитки непрозрачные, меньше — сквозь них виден фон списка. */
    private float rowAlpha = 1f;

    public void setRowAlpha(float a) {
        rowAlpha = Math.max(0.1f, Math.min(1f, a));
    }

    private final Set<String> selected = new HashSet<String>();
    /** Свёрнутые спойлеры аккаунтов (по id). */
    private final Set<Long> collapsed = new HashSet<Long>();
    private static final String PREF = "ui";
    private static final String PREF_COLLAPSED = "spoiler_collapsed";
    private boolean grouped;
    private boolean showAccountTags;

    private static class Group {
        long accountId;
        String title;
        int chats;
        int unread;

        Group(long id, String t, int chats, int unread) {
            accountId = id;
            title = t;
            this.chats = chats;
            this.unread = unread;
        }
    }

    public ChatAdapter(Context c) {
        ctx = c;
        loadCollapsed();
    }

    public void setItems(List<ChatItem> list, boolean groupedMode, List<Account> accountList,
                         boolean accountTags, Map<String, String> draftMap) {
        items.clear();
        items.addAll(list);
        grouped = groupedMode;
        accounts = accountList == null ? new ArrayList<Account>() : accountList;
        showAccountTags = accountTags;
        drafts = draftMap == null ? new HashMap<String, String>() : draftMap;
        rebuild();
    }

    /** Свёрнутые аккаунты хранятся между перезапусками. */
    private void loadCollapsed() {
        collapsed.clear();
        try {
            String s = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getString(PREF_COLLAPSED, "");
            if (s == null) return;
            for (String p : s.split(",")) {
                p = p.trim();
                if (p.length() == 0) continue;
                try {
                    collapsed.add(Long.parseLong(p));
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void saveCollapsed() {
        StringBuilder sb = new StringBuilder();
        for (Long id : collapsed) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id.longValue());
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(PREF_COLLAPSED, sb.toString()).apply();
    }

    private void rebuild() {
        rows.clear();
        if (!grouped) {
            rows.addAll(items);
            notifyDataSetChanged();
            return;
        }
        // Журнал отладки показываем без спойлера.
        for (ChatItem it : items) {
            if (Db.DEBUG_THREAD.equals(it.threadKey)) rows.add(it);
        }
        Set<Long> seen = new HashSet<Long>();
        for (Account a : accounts) {
            List<ChatItem> mine = new ArrayList<ChatItem>();
            for (ChatItem it : items) {
                if (Db.DEBUG_THREAD.equals(it.threadKey)) continue;
                if (it.accountId == a.id) mine.add(it);
            }
            if (mine.isEmpty()) continue;
            seen.add(a.id);
            int unread = 0;
            for (ChatItem it : mine) unread += it.unread;
            rows.add(new Group(a.id, a.title(), mine.size(), unread));
            if (!collapsed.contains(a.id)) rows.addAll(mine);
        }
        List<ChatItem> rest = new ArrayList<ChatItem>();
        for (ChatItem it : items) {
            if (Db.DEBUG_THREAD.equals(it.threadKey) || seen.contains(it.accountId)) continue;
            rest.add(it);
        }
        if (!rest.isEmpty()) {
            int unread = 0;
            for (ChatItem it : rest) unread += it.unread;
            rows.add(new Group(-1L, L.t("Другие ящики"), rest.size(), unread));
            if (!collapsed.contains(-1L)) rows.addAll(rest);
        }
        notifyDataSetChanged();
    }

    private void toggleGroup(long accountId) {
        if (!collapsed.remove(accountId)) collapsed.add(accountId);
        saveCollapsed();
        rebuild();
    }

    public void setSelected(Set<String> keys) {
        selected.clear();
        if (keys != null) selected.addAll(keys);
        notifyDataSetChanged();
    }

    /** Чат по позиции; для заголовка-спойлера — null. */
    public ChatItem item(int pos) {
        if (pos < 0 || pos >= rows.size()) return null;
        Object o = rows.get(pos);
        return o instanceof ChatItem ? (ChatItem) o : null;
    }

    /** Заголовок-спойлер аккаунта? */
    public boolean isHeader(int pos) {
        return pos >= 0 && pos < rows.size() && rows.get(pos) instanceof Group;
    }

    /** Нажатие на заголовок аккаунта: свернуть или раскрыть его чаты. */
    public void toggleHeaderAt(int pos) {
        if (pos < 0 || pos >= rows.size()) return;
        Object o = rows.get(pos);
        if (o instanceof Group) toggleGroup(((Group) o).accountId);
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
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position) instanceof Group ? 0 : 1;
    }

    @Override
    public View getView(int position, View convert, ViewGroup parent) {
        Object row = rows.get(position);
        if (row instanceof Group) {
            return groupView((Group) row, convert, parent);
        }
        View v = convert;
        if (v == null) {
            v = LayoutInflater.from(ctx).inflate(R.layout.item_chat, parent, false);
        }
        v.setTag(null);
        final ChatItem it = (ChatItem) row;
        ((TextView) v.findViewById(R.id.swipeReadLabel)).setText(L.t("Прочитано"));
        ((TextView) v.findViewById(R.id.swipeDeleteLabel)).setText(L.t("Удалить"));

        View content = v.findViewById(R.id.rowContent);
        content.setTranslationX(0);
        content.setAlpha(1f);
        View swipeLayer = v.findViewById(R.id.swipeLayer);
        if (swipeLayer != null) swipeLayer.setVisibility(View.INVISIBLE);
        View swipeRead = v.findViewById(R.id.swipeRead);
        if (swipeRead != null) {
            swipeRead.setVisibility(View.VISIBLE);
            swipeRead.setAlpha(0f);
        }
        View swipeDelete = v.findViewById(R.id.swipeDelete);
        if (swipeDelete != null) {
            swipeDelete.setVisibility(View.VISIBLE);
            swipeDelete.setAlpha(0f);
        }
        boolean sel = selected.contains(it.threadKey);
        if (rowAlpha < 0.999f) {
            // Прозрачность задаём собственным фоном (RippleDrawable не гарантирует
            // применение alpha к заливке), текст поверх остаётся полностью видимым.
            GradientDrawable gd = new GradientDrawable();
            int base = Ui.attr(ctx, sel ? R.attr.c_chip : R.attr.c_bar);
            int alpha = Math.round(rowAlpha * 255f);
            gd.setColor((base & 0x00FFFFFF) | (alpha << 24));
            gd.setCornerRadius(Ui.dp(ctx, 18));
            gd.setStroke(Ui.dp(ctx, sel ? 2 : 1),
                    Ui.attr(ctx, sel ? R.attr.c_accent : R.attr.c_divider));
            content.setBackground(gd);
        } else {
            content.setBackgroundResource(sel ? R.drawable.row_chat_sel : R.drawable.row_chat);
        }

        View groupIcon = v.findViewById(R.id.groupIcon);
        if (groupIcon != null) groupIcon.setVisibility(it.group ? View.VISIBLE : View.GONE);
        TextView avatar = (TextView) v.findViewById(R.id.avatar);
        if (it.group) {
            avatar.setText("👥");
            avatar.setBackground(Ui.circle(Ui.attr(ctx, R.attr.c_accent)));
        } else {
            avatar.setText(Ui.initials(it.name, it.email));
            avatar.setBackground(Ui.circle(Ui.avatarColor(it.email)));
        }
        ImageView avatarImg = (ImageView) v.findViewById(R.id.avatarImg);
        String avatarKey = it.group ? GroupChat.avatarKey(it.groupId) : it.email;
        Bitmap photo = Avatars.load(ctx, avatarKey, Ui.dp(ctx, 46));
        if (photo != null) {
            avatarImg.setImageBitmap(photo);
            avatarImg.setVisibility(View.VISIBLE);
        } else {
            avatarImg.setImageDrawable(null);
            avatarImg.setVisibility(View.GONE);
        }

        TextView name = (TextView) v.findViewById(R.id.name);
        int chatAccState = stateOf(it.accountId);
        name.setText((it.pinned ? "📌 " : "") + it.name + (it.enc ? "  🔒" : "")
                + (it.muted ? "  🔕" : ""));

        TextView time = (TextView) v.findViewById(R.id.time);
        time.setText(Ui.chatTime(it.date));

        TextView snippet = (TextView) v.findViewById(R.id.snippet);
        String draft = it.messageId > 0 ? null : drafts.get(it.threadKey);
        if (draft != null && draft.trim().length() > 0) {
            String flat = draft.replace('\n', ' ').replace('\r', ' ').trim();
            snippet.setText(L.t("Черновик: ") + flat);
            snippet.setTextColor(Ui.attr(ctx, R.attr.c_accent));
            snippet.setTypeface(null, Typeface.ITALIC);
        } else {
            String shortText = it.snippet == null ? "" : it.snippet;
            if (GroupChat.isProtocolBody(shortText)) shortText = "";
            snippet.setText(it.outgoing ? L.t("Вы: ") + shortText : shortText);
            snippet.setTextColor(it.unread > 0 ? Ui.attr(ctx, R.attr.c_text)
                    : Ui.attr(ctx, R.attr.c_text2));
            snippet.setTypeface(null, it.unread > 0 ? Typeface.BOLD : Typeface.NORMAL);
            if (it.hlStart >= 0 && it.hlEnd > it.hlStart) {
                CharSequence base = snippet.getText();
                if (it.hlEnd <= base.length()) {
                    SpannableStringBuilder sb = new SpannableStringBuilder(base);
                    int accent = Ui.attr(ctx, R.attr.c_accent);
                    int bg = (accent & 0x00FFFFFF) | 0x66000000;
                    sb.setSpan(new BackgroundColorSpan(bg), it.hlStart, it.hlEnd,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new StyleSpan(Typeface.BOLD), it.hlStart, it.hlEnd,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    snippet.setText(sb);
                }
            }
        }

        TextView badge = (TextView) v.findViewById(R.id.badge);
        if (it.unread > 0) {
            badge.setVisibility(View.VISIBLE);
            badge.setText(it.unread > 99 ? "99+" : String.valueOf(it.unread));
            badge.setBackgroundResource(it.muted ? R.drawable.chip_bg : R.drawable.badge_bg);
            badge.setTextColor(it.muted ? Ui.attr(ctx, R.attr.c_text2)
                    : Ui.attr(ctx, R.attr.c_on_accent));
        } else {
            badge.setVisibility(View.GONE);
        }

        TextView tag = (TextView) v.findViewById(R.id.accountTag);
        if (showAccountTags && !grouped && it.accountEmail != null) {
            tag.setVisibility(View.VISIBLE);
            tag.setText(it.accountEmail + (chatAccState == STATE_SYNC ? " 🔄"
                    : chatAccState == STATE_ERROR ? " 🛑" : ""));
            Integer col = accColors.get(it.accountId);
            tag.setTextColor(col != null ? col : Ui.attr(ctx, R.attr.c_accent));
        } else {
            tag.setVisibility(View.GONE);
        }
        return v;
    }

    /** Заголовок спойлера: «>» свёрнут, «v» раскрыт + имя ящика и счётчик. */
    private View groupView(final Group g, View convert, ViewGroup parent) {
        View v = convert;
        if (v == null) {
            v = LayoutInflater.from(ctx).inflate(R.layout.item_group, parent, false);
        }
        v.setTag("header");
        boolean closed = collapsed.contains(g.accountId);
        TextView arrow = (TextView) v.findViewById(R.id.groupArrow);
        arrow.setText(closed ? ">" : "v");
        arrow.setTextColor(Ui.attr(ctx, R.attr.c_text2));
        TextView nameView = (TextView) v.findViewById(R.id.groupName);
        nameView.setText(g.title);
        nameView.setTextColor(Ui.attr(ctx, R.attr.c_text2));
        TextView count = (TextView) v.findViewById(R.id.groupCount);
        count.setText(g.unread > 0 ? g.chats + " · " + g.unread : String.valueOf(g.chats));
        count.setTextColor(Ui.attr(ctx, R.attr.c_text2));
        TextView state = (TextView) v.findViewById(R.id.groupState);
        if (state != null) {
            int st = g.accountId < 0 ? 0 : stateOf(g.accountId);
            state.setText(st == STATE_SYNC ? "🔄" : st == STATE_ERROR ? "🛑" : "");
            state.setVisibility(st == 0 ? View.GONE : View.VISIBLE);
        }
        return v;
    }
}
