package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Создание группового чата и добавление в него контактов. */
public class GroupCreateActivity extends Activity {

    private static final int REQ_GROUP_AVATAR = 36;
    private static final int REQ_GROUP_BG = 37;

    private Db db;
    private boolean addMode;
    private MailGroup group;
    private long accountId;
    private List<Account> accounts = new ArrayList<Account>();
    private List<ChatItem> eligible = new ArrayList<ChatItem>();
    private boolean[] checked = new boolean[0];
    private Spinner spinner;
    private EditText name;
    private ListView list;
    private TextView count;
    private int selectedAccount;
    private View appearanceBox;
    private ImageView groupAvatarPreview;
    private TextView groupAvatarLetter;
    private TextView btnGroupBgClear;
    private boolean avatarChanged;
    private boolean bgChanged;
    private boolean bgCleared;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_group_create);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);

        String addThread = getIntent().getStringExtra("add_thread");
        addMode = addThread != null && addThread.length() > 0;
        if (addMode) {
            group = db.group(addThread);
            if (group == null) {
                finish();
                return;
            }
            accountId = group.accountId;
        }

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        name = (EditText) findViewById(R.id.groupName);
        spinner = (Spinner) findViewById(R.id.spinnerAccount);
        list = (ListView) findViewById(R.id.memberList);
        count = (TextView) findViewById(R.id.count);
        TextView title = (TextView) findViewById(R.id.title);
        View nameBox = findViewById(R.id.nameBox);
        View accountBox = findViewById(R.id.accountBox);
        TextView hint = (TextView) findViewById(R.id.hint);

        if (addMode) {
            title.setText(L.t("Добавить участников"));
            nameBox.setVisibility(View.VISIBLE);
            accountBox.setVisibility(View.GONE);
            name.setText(group.name == null ? "" : group.name);
            hint.setText(L.t("Выберите диалоги с настроенным шифрованием. В группу попадут только они."));
            appearanceBox = findViewById(R.id.appearanceBox);
            appearanceBox.setVisibility(View.VISIBLE);
            groupAvatarPreview = (ImageView) findViewById(R.id.groupAvatarPreview);
            groupAvatarLetter = (TextView) findViewById(R.id.groupAvatarLetter);
            btnGroupBgClear = (TextView) findViewById(R.id.btnGroupBgClear);
            findViewById(R.id.btnGroupAvatar).setOnClickListener(v -> pickGroupAvatar());
            findViewById(R.id.btnGroupBg).setOnClickListener(v -> pickGroupBg());
            btnGroupBgClear.setOnClickListener(v -> {
                GroupChat.clearBackground(this, db, group.threadKey);
                bgChanged = false;
                bgCleared = true;
                refreshAppearance();
            });
            refreshAppearance();
        } else {
            title.setText(L.t("Новый чат"));
            hint.setText(L.t("Выберите участников из диалогов. В группу попадут только контакты с шифрованием."));
            accounts = db.accounts();
            if (accounts.isEmpty()) {
                Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
                startActivity(new Intent(this, AccountEditActivity.class));
                finish();
                return;
            }
            List<String> labels = new ArrayList<String>();
            for (Account a : accounts) labels.add(a.title());
            ArrayAdapter<String> ad = new ArrayAdapter<String>(this,
                    android.R.layout.simple_spinner_item, labels);
            ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spinner.setAdapter(ad);
            long want = getIntent().getLongExtra("account", -1);
            selectedAccount = 0;
            for (int i = 0; i < accounts.size(); i++) {
                if (accounts.get(i).id == want) {
                    selectedAccount = i;
                    break;
                }
            }
            spinner.setSelection(selectedAccount, false);
            spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                           int position, long id) {
                    selectedAccount = position;
                    if (position >= 0 && position < accounts.size()) {
                        accountId = accounts.get(position).id;
                    }
                    reload();
                }

                @Override
                public void onNothingSelected(android.widget.AdapterView<?> parent) {
                }
            });
            if (accounts.size() > 0) accountId = accounts.get(selectedAccount).id;
        }

        list.setAdapter(new PickAdapter());
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= checked.length) return;
            checked[position] = !checked[position];
            ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
            updateCount();
        });

        findViewById(R.id.btnCreate).setOnClickListener(v -> commit());
        reload();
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
            startActivityForResult(Intent.createChooser(i, L.t("Фон чата")), REQ_GROUP_BG);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null || group == null) return;
        if (req == REQ_GROUP_AVATAR) {
            boolean ok = Avatars.saveSquare(this, GroupChat.avatarKey(group.groupId),
                    data.getData(), 192);
            if (ok) {
                avatarChanged = true;
                refreshAppearance();
                Toast.makeText(this, L.t("Аватарка обновлена"), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, L.t("Не удалось сохранить фото"), Toast.LENGTH_SHORT).show();
            }
        } else if (req == REQ_GROUP_BG) {
            boolean ok = GroupChat.saveBackgroundUri(this, db, group.threadKey, data.getData());
            if (ok) {
                bgChanged = true;
                bgCleared = false;
                refreshAppearance();
                Toast.makeText(this, L.t("Фон чата установлен"), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, L.t("Не удалось сохранить фон"), Toast.LENGTH_SHORT).show();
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
        String bg = db.chatBg(group.threadKey);
        boolean hasBg = bg != null && new File(bg).exists();
        btnGroupBgClear.setVisibility(hasBg ? View.VISIBLE : View.GONE);
    }

    private void reload() {
        eligible = new ArrayList<ChatItem>();
        Set<String> existing = new HashSet<String>();
        if (addMode && group != null) {
            for (MailGroup.Member m : db.groupMembers(group.threadKey)) {
                existing.add(m.email.toLowerCase(java.util.Locale.ROOT));
            }
        }
        String me = "";
        Account self = db.account(accountId);
        if (self != null && self.email != null) me = self.email.trim();
        List<ChatItem> all = accountId > 0 ? db.chatsFor(accountId) : new ArrayList<ChatItem>();
        for (ChatItem it : all) {
            if (it == null || it.group || Db.DEBUG_THREAD.equals(it.threadKey)) continue;
            if (it.email == null || it.email.indexOf('@') <= 0) continue;
            if (me.length() > 0 && it.email.equalsIgnoreCase(me)) continue;
            if (existing.contains(it.email.toLowerCase(java.util.Locale.ROOT))) continue;
            if (db.chatKey(it.threadKey) == null || !db.encEnabled(it.threadKey)) continue;
            eligible.add(it);
        }
        checked = new boolean[eligible.size()];
        list.setAdapter(new PickAdapter());
        updateCount();
    }

    private void updateCount() {
        int n = 0;
        for (boolean b : checked) if (b) n++;
        if (eligible.isEmpty()) {
            count.setText(L.t("Нет диалогов с шифрованием"));
        } else {
            count.setText(L.t("Выбрано: ") + n);
        }
    }

    private class PickAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return eligible.size();
        }

        @Override
        public Object getItem(int position) {
            return eligible.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            View v = convert;
            if (v == null) {
                v = LayoutInflater.from(GroupCreateActivity.this)
                        .inflate(R.layout.item_pick, parent, false);
            }
            ChatItem it = eligible.get(position);
            CheckBox cb = (CheckBox) v.findViewById(R.id.check);
            cb.setChecked(position < checked.length && checked[position]);
            ((TextView) v.findViewById(R.id.name)).setText(it.name);
            ((TextView) v.findViewById(R.id.email)).setText(it.email);
            return v;
        }
    }

    private List<ChatItem> selected() {
        List<ChatItem> out = new ArrayList<ChatItem>();
        for (int i = 0; i < eligible.size() && i < checked.length; i++) {
            if (checked[i]) out.add(eligible.get(i));
        }
        return out;
    }

    private void commit() {
        List<ChatItem> sel = selected();
        if (addMode) {
            String oldName = group.name == null ? "" : group.name.trim();
            String newName = name == null ? "" : name.getText().toString().trim();
            boolean nameChanged = !newName.equals(oldName);
            if (nameChanged && newName.length() == 0) {
                Toast.makeText(this, L.t("Введите название чата"), Toast.LENGTH_SHORT).show();
                return;
            }
            boolean hasChanges = !sel.isEmpty() || nameChanged || avatarChanged || bgChanged || bgCleared;
            if (!hasChanges) {
                Toast.makeText(this, L.t("Выберите хотя бы один диалог"), Toast.LENGTH_SHORT).show();
                return;
            }
            if (!sel.isEmpty()) {
                List<MailGroup.Member> add = new ArrayList<MailGroup.Member>();
                for (ChatItem it : sel) {
                    add.add(new MailGroup.Member(it.email, it.name, false));
                }
                db.addGroupMembers(group.threadKey, add);
            }
            if (nameChanged) db.renameGroup(group.threadKey, newName);
            final Account a = db.account(group.accountId);
            final MailGroup g = db.group(group.threadKey);
            final boolean fa = avatarChanged;
            final boolean fb = bgChanged;
            final boolean fbc = bgCleared;
            new Thread(() -> GroupChat.sendMembership(GroupCreateActivity.this, db, a, g,
                    fa, fb, false, fbc)).start();
            Toast.makeText(this, L.t("Изменения сохранены"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (sel.isEmpty()) {
            Toast.makeText(this, L.t("Выберите хотя бы один диалог"), Toast.LENGTH_SHORT).show();
            return;
        }
        String title = name == null ? "" : name.getText().toString().trim();
        if (title.length() == 0) {
            Toast.makeText(this, L.t("Введите название чата"), Toast.LENGTH_SHORT).show();
            return;
        }
        Account a = accounts.get(Math.max(0, Math.min(selectedAccount, accounts.size() - 1)));
        String gid = GroupChat.newGroupId();
        String thread = GroupChat.threadKey(a.id, gid);
        String key = E2E.newKey();
        db.saveGroup(thread, a.id, gid, title);
        db.setChatKey(thread, key, true);
        db.ensureMarkers(thread);
        db.setMask(thread, 0, null);
        List<MailGroup.Member> members = new ArrayList<MailGroup.Member>();
        members.add(new MailGroup.Member(a.email, a.title(), true));
        for (ChatItem it : sel) {
            members.add(new MailGroup.Member(it.email, it.name, false));
        }
        db.setGroupMembers(thread, members);
        final MailGroup g = db.group(thread);
        new Thread(() -> GroupChat.sendInvites(GroupCreateActivity.this, db, a, g, false)).start();
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("thread", thread);
        i.putExtra("name", title);
        i.putExtra("email", "");
        i.putExtra("account", a.id);
        startActivity(i);
        finish();
    }
}
