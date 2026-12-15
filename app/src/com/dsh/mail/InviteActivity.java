package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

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
        final Account self = acc;
        final String invite = raw;
        new Thread(() -> {
            final QuickPair.Result r = QuickPair.accept(getApplicationContext(), db, self, invite);
            runOnUiThread(() -> {
                if (!r.ok) {
                    Toast.makeText(this, r.error.length() == 0
                            ? L.t("Ссылка-приглашение не распознана") : r.error,
                            Toast.LENGTH_LONG).show();
                    finish();
                    return;
                }
                Toast.makeText(this, r.existing
                                ? L.t("Диалог уже существует") : L.t("Ключ принят — диалог зашифрован"),
                        Toast.LENGTH_LONG).show();
                Intent chat = new Intent(this, ChatActivity.class);
                chat.putExtra("thread", r.threadKey);
                chat.putExtra("name", email);
                chat.putExtra("email", email);
                chat.putExtra("account", self.id);
                startActivity(chat);
                finish();
            });
        }, "quick-pair").start();
    }
}