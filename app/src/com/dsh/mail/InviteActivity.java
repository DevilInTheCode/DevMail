package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * Открытие ссылки-приглашения devmail://invite?email=...&key=...
 * (или qmail://invite?...). Сохраняет ключ и сразу открывает зашифрованный
 * диалог с тем, кто пригласил.
 */
public class InviteActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        Uri data = in == null ? null : in.getData();
        // Проверка из «Настройки → О приложении»: ничего не сохраняем.
        if (data != null && "1".equals(data.getQueryParameter("test"))) {
            Toast.makeText(this, L.t("Обработчик ссылок работает"), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String raw = data == null ? (in == null ? null : in.getStringExtra(Intent.EXTRA_TEXT)) : data.toString();
        String[] inv = E2E.parseInvite(raw);
        if (inv == null) {
            Toast.makeText(this, L.t("Ссылка-приглашение не распознана"), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        final String email = inv[0];
        final String key = inv[1];

        Db db = new Db(this);
        List<Account> accounts = db.accounts();
        if (accounts.isEmpty()) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        long accountId = getSharedPreferences("ui", MODE_PRIVATE).getLong("acct", -1);
        Account acc = db.account(accountId);
        if (acc == null) acc = accounts.get(0);
        String peer = email.trim().toLowerCase(Locale.ROOT);
        String threadKey = acc.id + "|" + peer;
        db.setChatKey(threadKey, key, true);
        if (inv[2] != null && inv[3] != null) {
            db.setChatMarkers(threadKey, inv[2], inv[3]);
        }
        int mask = 0;
        try {
            mask = Integer.parseInt(inv[4]);
        } catch (Exception ignored) {
        }
        db.setMask(threadKey, mask, inv[5]);
        AttachStore.repairNames(this, db, threadKey, key);
        db.setAccepted(threadKey, true);
        db.retryDecrypt(threadKey, key);

        Toast.makeText(this, L.t("Ключ принят — диалог зашифрован"), Toast.LENGTH_LONG).show();
        Intent chat = new Intent(this, ChatActivity.class);
        chat.putExtra("thread", threadKey);
        chat.putExtra("name", email);
        chat.putExtra("email", email);
        chat.putExtra("account", acc.id);
        startActivity(chat);
        finish();
    }
}
