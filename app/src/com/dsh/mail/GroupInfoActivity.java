package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Состав группового чата: кто уже в группе и кого можно добавить. */
public class GroupInfoActivity extends Activity {

    private static final int REQ_GROUP_AVATAR = 36;
    private static final int REQ_GROUP_BG_PICK = 37;
    private static final int REQ_GROUP_BG_EDIT = 38;

    private Db db;
    private String threadKey;
    private MailGroup group;
    private List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();
    private ListView list;
    private TextView count;
    private ImageView groupAvatarPreview;
    private TextView groupAvatarLetter;
    private TextView btnGroupBgClear;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_group_info);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);
        threadKey = getIntent().getStringExtra("thread");
        group = db.group(threadKey);
        if (group == null) {
            finish();
            return;
        }
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        list = (ListView) findViewById(R.id.memberList);
        count = (TextView) findViewById(R.id.count);
        groupAvatarPreview = (ImageView) findViewById(R.id.groupAvatarPreview);
        groupAvatarLetter = (TextView) findViewById(R.id.groupAvatarLetter);
        btnGroupBgClear = (TextView) findViewById(R.id.btnGroupBgClear);
        findViewById(R.id.btnGroupAvatar).setOnClickListener(v -> pickGroupAvatar());
        findViewById(R.id.btnGroupBg).setOnClickListener(v -> pickGroupBg());
        btnGroupBgClear.setOnClickListener(v -> {
            GroupChat.clearBackground(this, db, threadKey);
            refreshAppearance();
            sendAppearance(false, false, false, true);
            Toast.makeText(this, L.t("Фон убран"), Toast.LENGTH_SHORT).show();
        });
        list.setAdapter(new MemberAdapter());
        findViewById(R.id.btnAdd).setOnClickListener(v -> {
            Intent i = new Intent(this, GroupCreateActivity.class);
            i.putExtra("add_thread", threadKey);
            startActivity(i);
        });
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (db != null && group != null) reload();
    }

    private void reload() {
        if (group == null) return;
        group = db.group(threadKey);
        if (group == null) {
            finish();
            return;
        }
        members = db.groupMembers(threadKey);
        ((TextView) findViewById(R.id.groupName)).setText(group.name);
        count.setText(L.t("Участников: ") + members.size());
        refreshAppearance();
        list.setAdapter(new MemberAdapter());
    }

    private void pickGroupAvatar() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, L.t("Аватарка группы")),
                    REQ_GROUP_AVATAR);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    private void pickGroupBg() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, L.t("Фон чата")),
                    REQ_GROUP_BG_PICK);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_GROUP_AVATAR) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                boolean ok = Avatars.saveSquare(this, GroupChat.avatarKey(group.groupId),
                        data.getData(), 192);
                if (ok) {
                    refreshAppearance();
                    sendAppearance(true, false, false, false);
                    Toast.makeText(this, L.t("Аватарка обновлена"), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, L.t("Не удалось сохранить фото"), Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }
        if (req == REQ_GROUP_BG_PICK) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                Intent ed = new Intent(this, BgEditorActivity.class);
                ed.setData(data.getData());
                ed.putExtra(BgEditorActivity.EXTRA_OUT,
                        new File(getCacheDir(), "group_bg_edit.jpg").getAbsolutePath());
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                ed.putExtra(BgEditorActivity.EXTRA_ASPECT,
                        dm.widthPixels / (float) Math.max(1, dm.heightPixels));
                ed.putExtra(BgEditorActivity.EXTRA_MAX_SIDE, GroupChat.BG_MAX_SIDE);
                ed.putExtra(BgEditorActivity.EXTRA_QUALITY, GroupChat.BG_JPEG_QUALITY);
                startActivityForResult(ed, REQ_GROUP_BG_EDIT);
            }
            return;
        }
        if (req == REQ_GROUP_BG_EDIT) {
            File tmp = new File(getCacheDir(), "group_bg_edit.jpg");
            if (res == RESULT_OK) {
                boolean ok = GroupChat.saveBackgroundFile(this, db, threadKey, tmp);
                tmp.delete();
                if (ok) {
                    refreshAppearance();
                    sendAppearance(false, true, false, false);
                    Toast.makeText(this, L.t("Фон чата установлен"), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, L.t("Не удалось сохранить фон"), Toast.LENGTH_SHORT).show();
                }
            } else {
                tmp.delete();
            }
        }
    }

    private void refreshAppearance() {
        if (group == null || groupAvatarPreview == null) return;
        Bitmap bm = Avatars.load(this, GroupChat.avatarKey(group.groupId), Ui.dp(this, 64));
        if (bm != null) {
            groupAvatarPreview.setImageBitmap(bm);
            groupAvatarPreview.setVisibility(View.VISIBLE);
            groupAvatarLetter.setVisibility(View.GONE);
        } else {
            groupAvatarPreview.setImageDrawable(null);
            groupAvatarPreview.setVisibility(View.GONE);
            groupAvatarLetter.setVisibility(View.VISIBLE);
        }
        String bg = db.chatBg(threadKey);
        boolean hasBg = bg != null && new File(bg).exists();
        btnGroupBgClear.setVisibility(hasBg ? View.VISIBLE : View.GONE);
    }

    private void sendAppearance(final boolean withAvatar, final boolean withBackground,
                                final boolean clearAvatar, final boolean clearBackground) {
        final MailGroup g = db.group(threadKey);
        final Account a = g == null ? null : db.account(g.accountId);
        if (g == null || a == null) return;
        new Thread(() -> GroupChat.sendAppearance(GroupInfoActivity.this, db, a, g,
                withAvatar, withBackground, clearAvatar, clearBackground)).start();
    }

    private class MemberAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return members.size();
        }

        @Override
        public Object getItem(int position) {
            return members.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(GroupInfoActivity.this)
                        .inflate(R.layout.item_member, parent, false);
            }
            MailGroup.Member m = members.get(position);
            TextView avatar = (TextView) v.findViewById(R.id.avatar);
            avatar.setText(Ui.initials(m.name, m.email));
            avatar.setBackground(Ui.circle(Ui.avatarColor(m.email)));
            ((TextView) v.findViewById(R.id.name)).setText(
                    m.name == null || m.name.trim().length() == 0 ? m.email : m.name);
            ((TextView) v.findViewById(R.id.email)).setText(m.email);
            return v;
        }
    }
}
