package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Чёрный список: те же строки, что и на экране «Чаты», но только для
 * заблокированных контактов. Свайп вправо отмечает переписку прочитанной,
 * свайп влево убирает контакт из чёрного списка (письма не удаляются).
 */
public class BlacklistActivity extends Activity {

    private Db db;
    private ChatAdapter adapter;
    private ListView list;
    private View empty;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_blacklist);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        list = (ListView) findViewById(R.id.listChats);
        empty = findViewById(R.id.empty);
        ((TextView) findViewById(R.id.emptyTitle)).setText(L.t("Черный список пуст"));
        ((TextView) findViewById(R.id.emptySub)).setText(
                L.t("Заблокированные контакты появятся здесь."));

        adapter = new ChatAdapter(this);
        SharedPreferences p = getSharedPreferences("ui", MODE_PRIVATE);
        int transparency = Math.max(0, Math.min(90, p.getInt("row_transparency", 0)));
        adapter.setRowAlpha(1f - transparency / 100f);
        list.setAdapter(adapter);
        setupSwipe();
        list.setOnItemClickListener((parent, view, pos, id) -> {
            ChatItem it = adapter.item(pos);
            if (it == null) return;
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("thread", it.threadKey);
            i.putExtra("name", it.name);
            i.putExtra("email", it.email);
            i.putExtra("account", it.accountId);
            startActivity(i);
        });
        applyListBackground();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void setupSwipe() {
        final ListSwipe swipe = new ListSwipe(list, false, true,
                row -> row.findViewById(R.id.rowContent),
                (pos, dir) -> {
                    if (pos < 0 || pos >= adapter.getCount()) return;
                    ChatItem it = adapter.item(pos);
                    if (it == null) return;
                    if (dir > 0) {
                        if (it.unread == 0) return;
                        db.markThreadSeen(it.threadKey);
                        Notifier.cancelThread(BlacklistActivity.this, it.threadKey);
                        refresh();
                    } else {
                        unblock(it);
                    }
                });
        swipe.setReveal((row, dragging, dir, progress) -> {
            final View layer = row.findViewById(R.id.swipeLayer);
            if (layer == null) return;
            View read = row.findViewById(R.id.swipeRead);
            View delete = row.findViewById(R.id.swipeDelete);
            if (dragging) {
                layer.setVisibility(View.VISIBLE);
                if (read != null) {
                    boolean on = dir > 0;
                    read.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                    read.setAlpha(on ? progress : 0f);
                }
                if (delete != null) {
                    boolean on = dir < 0;
                    delete.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                    delete.setAlpha(on ? progress : 0f);
                }
            } else {
                layer.postDelayed(() -> layer.setVisibility(View.INVISIBLE), 170);
            }
        });
        swipe.attach();
    }

    private void unblock(ChatItem it) {
        db.setBlocked(it.threadKey, false);
        db.setAccepted(it.threadKey, true);
        Toast.makeText(this, L.t("Контакт разблокирован"), Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        List<ChatItem> chats = db.blockedChats();
        List<Account> accs = db.accounts();
        Map<Long, Integer> colors = new HashMap<Long, Integer>();
        for (int i = 0; i < accs.size(); i++) colors.put(accs.get(i).id, Ui.palette(i));
        adapter.setAccountColors(colors);
        Map<String, String> drafts = new HashMap<String, String>();
        adapter.setItems(chats, false, accs, accs.size() > 1, drafts);
        boolean nothing = chats.isEmpty();
        empty.setVisibility(nothing ? View.VISIBLE : View.GONE);
        list.setVisibility(nothing ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.title)).setText(L.t("Черный список"));
    }

    /** Фон списка берём из тех же настроек, что и на экране «Чаты». */
    private void applyListBackground() {
        String path = getSharedPreferences("ui", MODE_PRIVATE).getString("list_bg_image", null);
        Bitmap bmp = null;
        if (path != null && path.length() > 0 && new File(path).exists()) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, o);
                int w = o.outWidth;
                int h = o.outHeight;
                if (w > 0 && h > 0) {
                    int sw = Math.max(1, getResources().getDisplayMetrics().widthPixels);
                    int sh = Math.max(1, getResources().getDisplayMetrics().heightPixels);
                    int sample = 1;
                    while (w / (sample * 2) >= sw && h / (sample * 2) >= sh) sample *= 2;
                    o.inJustDecodeBounds = false;
                    o.inSampleSize = sample;
                    bmp = BitmapFactory.decodeFile(path, o);
                }
            } catch (Throwable ignored) {
            }
        }
        if (bmp == null) {
            int color = Ui.attr(this, R.attr.c_bg);
            list.setBackgroundColor(color);
            list.setCacheColorHint(color);
        } else {
            Drawable photo = new BitmapDrawable(getResources(), bmp);
            GradientDrawable scrim = new GradientDrawable();
            scrim.setColor(0x4D000000);
            list.setBackground(new LayerDrawable(new Drawable[]{photo, scrim}));
            list.setCacheColorHint(0);
        }
    }
}
