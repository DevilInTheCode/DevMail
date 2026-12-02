package com.dsh.mail;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Мой QR-код с приглашением в зашифрованный диалог.
 * Внутри — ссылка devmail://invite?email=...&key=...&mb=...&me=..., её же можно
 * отправить текстом из мессенджера. mb/me — случайные метки шифрованного блока.
 */
public class QrActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_qr);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);

        String email = getIntent().getStringExtra("email");
        String key = getIntent().getStringExtra("key");
        if (email == null) email = "";
        if (key == null) key = "";
        String mb = getIntent().getStringExtra("mb");
        String me = getIntent().getStringExtra("me");
        int mask = getIntent().getIntExtra("mask", 0);
        String seed = getIntent().getStringExtra("seed");
        final String link = E2E.inviteUri(email, key, mb, me, mask, seed);

        ((TextView) findViewById(R.id.qrTitle)).setText(L.t("Мой QR-код"));
        ((TextView) findViewById(R.id.qrHint)).setText(L.t(
                "Собеседник сканирует код в DevMail — и диалог с вами становится зашифрованным. "
                        + "Тот же ключ можно отправить ссылкой.")
                + (mask >= 1 ? "\n" + L.t("В ссылку также входит набор слов для маскировки.") : ""));
        ((TextView) findViewById(R.id.qrEmail)).setText(email);
        ((TextView) findViewById(R.id.qrLink)).setText(link);

        ImageView iv = (ImageView) findViewById(R.id.qrImage);
        Bitmap bmp = E2E.qr(link, 720);
        if (bmp != null) {
            iv.setImageBitmap(bmp);
        } else {
            Toast.makeText(this, L.t("Не удалось построить QR-код"), Toast.LENGTH_SHORT).show();
        }

        TextView share = (TextView) findViewById(R.id.btnShareQr);
        share.setText(L.t("Отправить ссылку"));
        share.setOnClickListener(v -> shareLink(link));

        TextView copy = (TextView) findViewById(R.id.btnCopyQr);
        copy.setText(L.t("Скопировать ссылку"));
        copy.setOnClickListener(v -> {
            Ui.copy(this, link);
            Toast.makeText(this, L.t("Ссылка-приглашение скопирована"), Toast.LENGTH_SHORT).show();
        });

        View back = findViewById(R.id.btnBack);
        if (back != null) back.setOnClickListener(v -> finish());
    }

    private void shareLink(String link) {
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
}
