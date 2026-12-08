package com.dsh.mail;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ComposeActivity extends Activity {

    private static final int REQ_ATTACH = 22;
    private static final int MAX_ATTACH = 10;
    private static final long MAX_ATTACH_BYTES = 25L * 1024L * 1024L;

    private Db db;
    private List<Account> accounts = new ArrayList<Account>();
    private Spinner spinner;
    private EditText to;
    private EditText subject;
    private EditText body;
    private TextView attachName;
    private LinearLayout attachBox;
    private final List<File> pendingAttach = new ArrayList<File>();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_compose);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);
        accounts = db.accounts();
        if (accounts.isEmpty()) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        spinner = (Spinner) findViewById(R.id.spinnerAccount);
        to = (EditText) findViewById(R.id.to);
        subject = (EditText) findViewById(R.id.subject);
        body = (EditText) findViewById(R.id.body);
        attachName = (TextView) findViewById(R.id.attachName);
        attachBox = (LinearLayout) findViewById(R.id.attachBox);

        List<String> labels = new ArrayList<String>();
        for (Account a : accounts) labels.add(a.email);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, R.layout.spinner_item, labels);
        ad.setDropDownViewResource(R.layout.spinner_dropdown_item);
        spinner.setAdapter(ad);

        // Из списка чатов приходит выбранный ящик — не подставляем молча первый.
        long wantAccount = getIntent().getLongExtra("account", 0);
        if (wantAccount != 0) {
            for (int i = 0; i < accounts.size(); i++) {
                if (accounts.get(i).id == wantAccount) {
                    spinner.setSelection(i);
                    break;
                }
            }
        }

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnAttach).setOnClickListener(v -> pick());

        ArrayList<String> presetPaths = getIntent().getStringArrayListExtra("attach_paths");
        if (presetPaths != null) {
            for (String p : presetPaths) {
                if (p == null || p.length() == 0) continue;
                File f = new File(p);
                if (f.exists() && f.length() > 0) addAttach(f);
            }
            showAttachNames();
        }
        String presetBody = getIntent().getStringExtra("body");
        if (presetBody != null && presetBody.length() > 0) body.setText(presetBody);
        String presetTo = getIntent().getStringExtra("to");
        if (presetTo != null && presetTo.length() > 0) to.setText(presetTo);
        String presetSubject = getIntent().getStringExtra("subject");
        if (presetSubject != null && presetSubject.length() > 0) subject.setText(presetSubject);

        String fwdBody = getIntent().getStringExtra("fwd_body");
        if (fwdBody != null) {
            String fwdSubject = getIntent().getStringExtra("fwd_subject");
            String fwdFrom = getIntent().getStringExtra("fwd_from");
            StringBuilder sb = new StringBuilder(L.t("\n\n---------- Пересланное сообщение ----------\n"));
            if (fwdFrom != null) sb.append(L.t("От: ")).append(fwdFrom).append('\n');
            if (fwdSubject != null) sb.append(L.t("Тема: ")).append(fwdSubject).append('\n');
            sb.append('\n').append(fwdBody);
            body.setText(sb.toString());
            body.setSelection(0);
            if (fwdSubject != null && fwdSubject.length() > 0) {
                subject.setText(fwdSubject.toLowerCase().startsWith("fwd:")
                        ? fwdSubject : "Fwd: " + fwdSubject);
            }
        }
    }

    private long attachBytes() {
        long n = 0;
        for (File f : pendingAttach) n += Math.max(0, f.length());
        return n;
    }

    private boolean addAttach(File f) {
        if (f == null || !f.exists() || f.length() <= 0) return false;
        if (pendingAttach.size() >= MAX_ATTACH) {
            Toast.makeText(this, L.t("Максимум 10 вложений"), Toast.LENGTH_SHORT).show();
            return false;
        }
        if (attachBytes() + f.length() > MAX_ATTACH_BYTES) {
            Toast.makeText(this, L.t("Общий размер вложений — не больше 25 МБ"),
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        pendingAttach.add(f);
        return true;
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_ATTACH);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось открыть выбор файла"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ATTACH || res != RESULT_OK || data == null) return;
        if (data.getClipData() != null && data.getClipData().getItemCount() > 1) {
            ClipData clip = data.getClipData();
            for (int i = 0; i < clip.getItemCount(); i++) {
                if (pendingAttach.size() >= MAX_ATTACH) break;
                File copied = Util.copyToCache(this, clip.getItemAt(i).getUri(), "send");
                if (copied != null && !addAttach(copied)) copied.delete();
            }
            showAttachNames();
            return;
        }
        if (data.getData() == null) return;
        File copied = Util.copyToCache(this, data.getData(), "send");
        if (copied == null) {
            Toast.makeText(this, L.t("Не удалось прочитать файл"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (!addAttach(copied)) {
            copied.delete();
            return;
        }
        showAttachNames();
    }

    /** Список прикреплённых файлов: имя, размер и крестик для удаления. */
    private void showAttachNames() {
        if (attachName == null || attachBox == null) return;
        attachBox.removeAllViews();
        if (pendingAttach.isEmpty()) {
            attachBox.setVisibility(View.GONE);
            attachName.setText("");
            return;
        }
        long total = 0;
        for (int i = 0; i < pendingAttach.size(); i++) {
            final File f = pendingAttach.get(i);
            total += f.length();
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));

            TextView name = new TextView(this);
            name.setText("\uD83D\uDCCE " + f.getName() + "  ·  " + fmtSize(f.length()));
            name.setTextSize(13);
            name.setTextColor(Ui.attr(this, R.attr.c_text));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            ImageView del = new ImageView(this);
            del.setImageResource(R.drawable.ic_close);
            del.setColorFilter(Ui.attr(this, R.attr.c_danger));
            del.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
            del.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
            del.setOnClickListener(v -> {
                pendingAttach.remove(f);
                if (!f.getAbsolutePath().startsWith(getCacheDir().getAbsolutePath())) {
                    // Файл выбран из общего хранилища — оригинал не трогаем.
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
                showAttachNames();
            });

            row.addView(name);
            row.addView(del);
            attachBox.addView(row);
        }
        attachBox.setVisibility(View.VISIBLE);
        attachName.setText(L.t("Прикреплено: ") + pendingAttach.size() + "  ·  " + fmtSize(total));
    }

    private String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f КБ", kb);
        double mb = kb / 1024.0;
        return String.format(Locale.US, "%.1f МБ", mb).replace('.', ',');
    }

    private void send() {
        String addr = to.getText().toString().trim();
        if (addr.length() == 0 || addr.indexOf('@') < 0) {
            Toast.makeText(this, L.t("Укажите адрес получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        int pos = spinner.getSelectedItemPosition();
        if (pos < 0 || pos >= accounts.size()) pos = 0;
        final Account acc = accounts.get(pos);
        final String fTo = addr;
        final String fSubject = subject.getText().toString().trim();
        final String fBody = body.getText().toString();
        final List<File> fAtt = new ArrayList<File>(pendingAttach);
        Toast.makeText(this, L.t("Отправка…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                MailService.send(ComposeActivity.this, db, acc, fTo, fSubject, fBody, fAtt);
                ui.post(() -> {
                    Toast.makeText(ComposeActivity.this, L.t("Отправлено"), Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (final Exception e) {
                ui.post(() -> Toast.makeText(ComposeActivity.this,
                        L.t("Ошибка: ") + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
