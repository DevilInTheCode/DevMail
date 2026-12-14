package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Состав группового чата: кто уже в группе и кого можно добавить. */
public class GroupInfoActivity extends Activity {

    private Db db;
    private String threadKey;
    private MailGroup group;
    private List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();
    private ListView list;
    private TextView count;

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
        ((TextView) findViewById(R.id.groupName)).setText(group.name);
        list.setAdapter(new MemberAdapter());
        findViewById(R.id.btnAdd).setOnClickListener(v -> {
            Intent i = new Intent(this, GroupCreateActivity.class);
            i.putExtra("add_thread", threadKey);
            startActivity(i);
        });
        findViewById(R.id.btnInvite).setOnClickListener(v -> {
            final Account a = db.account(group.accountId);
            Toast.makeText(this, L.t("Отправляем приглашение участникам…"), Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                final int n = GroupChat.sendInvites(GroupInfoActivity.this, db, a, group, true);
                runOnUiThread(() -> Toast.makeText(GroupInfoActivity.this,
                        L.t("Приглашение отправлено: ") + n, Toast.LENGTH_SHORT).show());
            }).start();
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
        list.setAdapter(new MemberAdapter());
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
