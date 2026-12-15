package com.dsh.mail;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Быстрое создание зашифрованного диалога с новым человеком.
 * Показывает свою короткую ссылку/QR и принимает чужую ссылку или QR.
 */
public class QuickPairActivity extends Activity {

    private static final int REQ_SCAN = 51;

    private Db db;
    private List<Account> accounts = new ArrayList<Account>();
    private Account self;
    private Spinner spinner;
    private boolean initializing;
    private boolean busy;
    private String link = "";

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_quick_pair);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);

        db = new Db(this);
        accounts = db.accounts();
        if (accounts.isEmpty()) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        ((TextView) findViewById(R.id.qpTitle)).setText(L.t("Создать зашифрованный диалог"));
        ((TextView) findViewById(R.id.qpHint)).setText(L.t(
                "Поделитесь своей ссылкой или QR-кодом. Собеседник откроет её в DevMail — "
                        + "и вы получите зашифрованный диалог без ручной передачи ключа."));
        ((TextView) findViewById(R.id.qpOtherHint)).setText(L.t(
                "Если такой же ссылкой поделились с вами, вставьте её из буфера обмена "
                        + "или отсканируйте QR-код собеседника."));
        ((TextView) findViewById(R.id.qpShare)).setText(L.t("Поделиться ссылкой"));
        ((TextView) findViewById(R.id.qpCopy)).setText(L.t("Скопировать ссылку"));
        ((TextView) findViewById(R.id.qpPaste)).setText(L.t("Вставить ссылку из буфера"));
        ((TextView) findViewById(R.id.qpScan)).setText(L.t("Отсканировать QR-код"));

        long want = getIntent().getLongExtra("account", -1);
        if (want <= 0) want = getSharedPreferences("ui", MODE_PRIVATE).getLong("acct", -1);
        int selected = 0;
        for (int i = 0; i < accounts.size(); i++) {
            if (accounts.get(i).id == want) selected = i;
        }
        self = accounts.get(selected);

        spinner = (Spinner) findViewById(R.id.qpAccount);
        List<String> labels = new ArrayList<String>();
        for (Account a : accounts) labels.add(a.title());
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, labels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(ad);
        initializing = true;
        spinner.setSelection(selected, false);
        initializing = false;
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (initializing || pos < 0 || pos >= accounts.size()) return;
                self = accounts.get(pos);
                showOwn();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });

        showOwn();

        ((TextView) findViewById(R.id.qpShare)).setOnClickListener(v -> shareLink());
        ((TextView) findViewById(R.id.qpCopy)).setOnClickListener(v -> {
            Ui.copy(this, link);
            Toast.makeText(this, L.t("Ссылка-приглашение скопирована"), Toast.LENGTH_SHORT).show();
        });
        ((TextView) findViewById(R.id.qpPaste)).setOnClickListener(v -> pasteLink());
        ((TextView) findViewById(R.id.qpScan)).setOnClickListener(v ->
                startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN));

        View back = findViewById(R.id.btnBack);
        if (back != null) back.setOnClickListener(v -> finish());
    }

    private void showOwn() {
        if (self == null) return;
        link = QuickPair.ownLink(db, self);
        ((TextView) findViewById(R.id.qpEmail)).setText(self.email == null ? "" : self.email);
        ((TextView) findViewById(R.id.qpLink)).setText(link);
        ImageView iv = (ImageView) findViewById(R.id.qpQr);
        Bitmap bmp = E2E.qr(link, 720);
        if (bmp != null) iv.setImageBitmap(bmp);
        else Toast.makeText(this, L.t("Не удалось построить QR-код"), Toast.LENGTH_SHORT).show();
    }

    private void shareLink() {
        if (link == null || link.length() == 0) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, L.t("Ключ шифрования DevMail"));
        send.putExtra(Intent.EXTRA_TEXT, L.t("Приглашение в зашифрованный диалог DevMail")
                + "\n" + link);
        try {
            startActivity(Intent.createChooser(send, L.t("Отправить ссылку-приглашение")));
        } catch (Exception e) {
            Ui.copy(this, link);
            Toast.makeText(this, L.t("Ссылка-приглашение скопирована"), Toast.LENGTH_SHORT).show();
        }
    }

    private void pasteLink() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || cm.getPrimaryClip() == null
                    || cm.getPrimaryClip().getItemCount() == 0) {
                Toast.makeText(this, L.t("В буфере нет ссылки-приглашения"), Toast.LENGTH_SHORT).show();
                return;
            }
            String text = String.valueOf(cm.getPrimaryClip().getItemAt(0).coerceToText(this));
            accept(text);
        } catch (Exception e) {
            Toast.makeText(this, L.t("В буфере нет ссылки-приглашения"), Toast.LENGTH_SHORT).show();
        }
    }

    private void accept(String text) {
        if (busy) return;
        if (self == null || E2E.parseInvite(text) == null) {
            Toast.makeText(this, L.t("Ссылка-приглашение не распознана"), Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        final String raw = text;
        final Account acc = self;
        ((TextView) findViewById(R.id.qpStatus)).setText(
                L.t("Отправляем запрос на сопряжение…"));
        new Thread(() -> {
            final QuickPair.Result r = QuickPair.accept(getApplicationContext(), db, acc, raw);
            runOnUiThread(() -> {
                busy = false;
                TextView st = (TextView) findViewById(R.id.qpStatus);
                if (!r.ok) {
                    st.setText("");
                    Toast.makeText(this, r.error.length() == 0
                            ? L.t("Ссылка-приглашение не распознана") : r.error,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (r.existing) {
                    st.setText(L.t("Такой диалог уже есть"));
                } else {
                    st.setText(L.t("Запрос отправлен. Диалог готов."));
                }
                Intent chat = new Intent(this, ChatActivity.class);
                chat.putExtra("thread", r.threadKey);
                chat.putExtra("name", r.email);
                chat.putExtra("email", r.email);
                chat.putExtra("account", acc.id);
                startActivity(chat);
                finish();
            });
        }, "quick-pair").start();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SCAN) {
            if (res == RESULT_OK && data != null) {
                String text = data.getStringExtra("uri");
                if (text == null) {
                    Toast.makeText(this, L.t("Не удалось распознать код"), Toast.LENGTH_SHORT).show();
                } else {
                    accept(text);
                }
            }
        }
    }
}
