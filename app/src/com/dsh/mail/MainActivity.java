package com.dsh.mail;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private int verTaps;
    private long lastVerTap;

    private static final String STATE_TAB = "tab";

    private Db db;
    private ChatAdapter chatAdapter;
    private ListView listChats;
    private View pullBar;
    private TextView pullText;
    private View settingsPanel;
    private View empty;
    private TextView title;
    private TextView tabChats;
    private TextView tabSettings;
    private int tab;
    private boolean syncing;
    /** Статус синхронизации по id ящика: 1 — обновляется, 2 — ошибка. */
    private final Map<Long, Integer> accStates = new HashMap<Long, Integer>();
    private long lastNetWarn;
    /** Свайп пришёл во время синхронизации — повторить после неё. */
    private boolean pendingSync;
    private View searchBar;
    private EditText searchInput;
    private String query = "";
    private boolean selMode;
    private ListSwipe swipe;
    private final Set<String> selected = new LinkedHashSet<String>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable searchTick = new Runnable() {
        @Override
        public void run() {
            reload();
        }
    };
    /** Выбранный аккаунт для списка чатов: -1 — все аккаунты. */
    private long selAccount = -1;
    private TextView btnAccount;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            db.log(L.t("Запуск"), "DevMail " + vn + " · Android " + Build.VERSION.RELEASE
                    + L.t(" · аккаунтов: ") + db.accounts().size());
        } catch (Throwable ignored) {
        }

        title = (TextView) findViewById(R.id.title);
        btnAccount = (TextView) findViewById(R.id.btnAccount);
        selAccount = getSharedPreferences("ui", MODE_PRIVATE).getLong("acct", -1);
        if (btnAccount != null) btnAccount.setOnClickListener(v -> showAccountPicker());
        empty = findViewById(R.id.empty);
        settingsPanel = findViewById(R.id.settingsPanel);
        searchBar = findViewById(R.id.searchBar);
        searchInput = (EditText) findViewById(R.id.searchInput);
        findViewById(R.id.btnSearch).setOnClickListener(v -> toggleSearch());
        findViewById(R.id.btnSearchClear).setOnClickListener(v -> {
            searchInput.setText("");
            toggleSearch();
        });
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                query = e.toString().trim();
                searchHandler.removeCallbacks(searchTick);
                searchHandler.postDelayed(searchTick, 220);
            }
        });

        listChats = (ListView) findViewById(R.id.listChats);
        pullBar = findViewById(R.id.pullBar);
        pullText = (TextView) findViewById(R.id.pullText);
        if (pullText != null) pullText.setText(L.t("Обновление…"));
        if (listChats instanceof PullListView) {
            ((PullListView) listChats).setOnPull(new PullListView.OnPull() {
                @Override
                public void onPullProgress(float dy) {
                    pullBar.setAlpha(Math.min(1f, dy / Math.max(1, Ui.dp(MainActivity.this, 32))));
                    pullBar.setTranslationY(dy - Ui.dp(MainActivity.this, 48));
                }

                @Override
                public void onRefresh() {
                    pullBar.setAlpha(1f);
                    pullBar.setTranslationY(0);
                    // Подпись «Обновление…» уже показалась — экран возвращаем
                    // сразу, не дожидаясь отпускания пальца.
                    pullBar.postDelayed(() -> pullBar.animate().alpha(0f)
                            .translationY(-Ui.dp(MainActivity.this, 48))
                            .setDuration(180).start(), 700);
                    syncNow(true);
                }

                @Override
                public void onPullCancel() {
                    pullBar.animate().alpha(0f).translationY(-Ui.dp(MainActivity.this, 48))
                            .setDuration(150).start();
                }
            });
        }
        chatAdapter = new ChatAdapter(this);
        listChats.setAdapter(chatAdapter);
        swipe = new ListSwipe(listChats, false, true,
                row -> {
                    if ("header".equals(row.getTag())) return null;
                    return row instanceof android.view.ViewGroup
                            && ((android.view.ViewGroup) row).getChildCount() > 1
                            ? ((android.view.ViewGroup) row).getChildAt(1) : row;
                },
                (pos, dir) -> {
                    if (selMode || pos < 0 || pos >= chatAdapter.getCount()) return;
                    ChatItem it = chatAdapter.item(pos);
                    if (it == null) return;
                    if (dir > 0) {
                        if (it.unread == 0) return;
                        db.markThreadSeen(it.threadKey);
                        Notifier.cancelThread(MainActivity.this, it.threadKey);
                        reload();
                    } else {
                        confirmDeleteChat(it);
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
                layer.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        layer.setVisibility(View.INVISIBLE);
                    }
                }, 170);
            }
        });
        swipe.attach();
        listChats.setOnItemClickListener((p, v, pos, id) -> {
            if (chatAdapter.isHeader(pos)) {
                if (!selMode) chatAdapter.toggleHeaderAt(pos);
                return;
            }
            ChatItem it = chatAdapter.item(pos);
            if (it == null) return;
            if (selMode) {
                toggleSelection(it);
                return;
            }
            Intent i = new Intent(MainActivity.this, ChatActivity.class);
            i.putExtra("thread", it.threadKey);
            i.putExtra("name", it.name);
            i.putExtra("email", it.email);
            i.putExtra("account", it.accountId);
            if (it.messageId > 0) {
                i.putExtra("msg", it.messageId);
                i.putExtra("q", query);
            }
            startActivity(i);
        });

        listChats.setOnItemLongClickListener((p, v, pos, id) -> {
            if (swipe != null && swipe.isActive()) return true;
            if (chatAdapter.isHeader(pos)) return true;
            ChatItem item = chatAdapter.item(pos);
            if (item == null) return true;
            if (!selMode && query.length() > 0) {
                showChatMenu(item);
                return true;
            }
            toggleSelection(item);
            return true;
        });

        findViewById(R.id.btnSelRead).setOnClickListener(v -> markSelectedRead());
        findViewById(R.id.btnSelDelete).setOnClickListener(v -> deleteSelected());
        findViewById(R.id.btnSelCancel).setOnClickListener(v -> exitSelection());
        findViewById(R.id.btnSelMenu).setOnClickListener(v -> openSelectedMenu());

        findViewById(R.id.btnAccounts).setOnClickListener(v ->
                startActivity(new Intent(this, AccountsActivity.class)));
        findViewById(R.id.btnClearCache).setOnClickListener(v -> confirmClearCache());
        findViewById(R.id.btnCacheQuota).setOnClickListener(v -> showCacheQuotaDialog());
        findViewById(R.id.btnCacheAge).setOnClickListener(v -> showCacheAgeDialog());
        findViewById(R.id.btnCircleCamera).setOnClickListener(v -> showCircleCameraDialog());
        findViewById(R.id.btnCircleQuality).setOnClickListener(v -> showCircleQualityDialog());

        findViewById(R.id.btnNew).setOnClickListener(v -> {
            if (db.accounts().isEmpty()) {
                startActivity(new Intent(this, AccountEditActivity.class));
                return;
            }
            final String[] items = {L.t("Создать зашифрованный диалог"),
                    L.t("Создать чат"), L.t("Написать письмо")};
            new AlertDialog.Builder(this)
                    .setItems(items, (d, w) -> {
                        if (w == 0) {
                            Intent pair = new Intent(this, QuickPairActivity.class);
                            if (selAccount != -1) pair.putExtra("account", selAccount);
                            startActivity(pair);
                        } else if (w == 1) {
                            Intent chat = new Intent(this, GroupCreateActivity.class);
                            if (selAccount != -1) chat.putExtra("account", selAccount);
                            startActivity(chat);
                        } else {
                            Intent compose = new Intent(this, ComposeActivity.class);
                            if (selAccount != -1) compose.putExtra("account", selAccount);
                            startActivity(compose);
                        }
                    })
                    .show();
        });
        findViewById(R.id.btnAddAccount).setOnClickListener(v ->
                startActivity(new Intent(this, AccountEditActivity.class)));
        TextView upd = (TextView) findViewById(R.id.btnCheckUpdates);
        upd.setText(L.t("Проверить обновления"));
        upd.setOnClickListener(v -> Updater.check(this, false));

        TextView report = (TextView) findViewById(R.id.btnReportProblem);
        if (report != null) {
            report.setText(L.t("Сообщить о проблеме"));
            report.setOnClickListener(v -> Ui.openUrl(this, Ui.PROBLEM_URL));
        }

        tabChats = (TextView) findViewById(R.id.tabChats);
        tabSettings = (TextView) findViewById(R.id.tabSettings);
        tabChats.setOnClickListener(v -> showTab(0));
        tabSettings.setOnClickListener(v -> showTab(1));

        findViewById(R.id.btnLangRu).setOnClickListener(v -> pickLang(L.RU));
        findViewById(R.id.btnLangEn).setOnClickListener(v -> pickLang(L.EN));

        findViewById(R.id.btnTheme).setOnClickListener(v -> showThemeList());
        findViewById(R.id.btnListBg).setOnClickListener(v -> showListBgMenu());
        findViewById(R.id.btnGravatar).setOnClickListener(v -> toggleGravatar());
        findViewById(R.id.btnBlacklist).setOnClickListener(v ->
                startActivity(new Intent(this, BlacklistActivity.class)));
        SeekBar seek = (SeekBar) findViewById(R.id.seekRowAlpha);
        seek.setMax(90);
        seek.setProgress(appPrefs().getInt("row_transparency", 0));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                appPrefs().edit().putInt("row_transparency", progress).apply();
                applyRowAlpha();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
                }
            } catch (Exception ignored) {
            }
        }

        tab = b == null ? 0 : b.getInt(STATE_TAB, 0);
        showTab(tab);
        reload();
        applyThemeChips();
        applyListStyle();
        applyGravatarRow();
        applyLangChips();
        applyAutoDl();
        applyDeleteSent();
        applyDeliveryReceipts();
        applyReadReceipts();
        applyDeleteEncrypted();
        applyCircleCamera();
        applyCircleQuality();
        applyCacheSettings();
        applyJournal();
        reportMigration();
        setupVersion();
        Updater.checkOnLaunch(this);
        Schedule.reschedule(this);
        if (!db.accounts().isEmpty() && b == null) syncNow();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_TAB, tab);
    }

    @Override
    protected void onStart() {
        super.onStart();
        LiveSync.acquire(this);
        startLiveService();
    }

    private void startLiveService() {
        LiveService.apply(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        LiveSync.release();
    }

    @Override
    protected void onPause() {
        LiveSync.setListener(null);
        super.onPause();
    }

    private void onLiveMail() {
        if (!isFinishing()) reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        LiveSync.setListener(this::onLiveMail);
        Notifier.cancelAll(this);
        LiveSync.poke();
        reload();
        maybeSync();
        cleanupCache(false);
        showCrashReport();
    }

    /** Показываем отчёт о прошлом падении с кнопкой «Скопировать». */
    private void showCrashReport() {
        final String text = App.pendingCrash(this);
        if (text == null) return;
        App.markCrashSeen(this, text);
        db.log(L.t("Падение"), text);
        if (isFinishing()) return;
        String shown = text.length() > 6000 ? text.substring(0, 6000) + "\n…" : text;
        Ui.copy(this, text);
        new AlertDialog.Builder(this)
                .setTitle(L.t("Отчёт о падении"))
                .setMessage(shown + "\n\n" + L.t("Код скопирован. Сообщите о проблеме по ссылке."))
                .setPositiveButton(L.t("Сообщить"), (d, w) -> Ui.openUrl(this, Ui.PROBLEM_URL))
                .setNegativeButton(L.t("Закрыть"), null)
                .show();
    }

    /** Проверяем почту при возврате в приложение, если прошлая синхронизация была давно. */
    /** Полный текст ошибки: класс, сообщение, стек и цепочка причин. */
    static String crashReport(String where, Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        pw.println(L.t("Где: ") + where);
        pw.println(L.t("Класс: ") + t.getClass().getName());
        pw.println(L.t("Сообщение: ") + t.getMessage());
        t.printStackTrace(pw);
        Throwable c = t.getCause();
        int depth = 0;
        while (c != null && depth < 5) {
            pw.println(L.t("--- причина ---"));
            c.printStackTrace(pw);
            c = c.getCause();
            depth++;
        }
        pw.flush();
        String text = sw.toString();
        return text.length() > 20000 ? text.substring(0, 20000) : text;
    }

    private void maybeSync() {
        if (syncing) return;
        List<Account> accs = db.accounts();
        if (accs.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Account a : accs) {
            if (a.lastSync == 0 || now - a.lastSync > 60000) {
                syncNow();
                return;
            }
        }
    }

    /** Низ настроек: версия; три тапа по ней — журнал отладки туда-обратно. */
    private void applyAutoDl() {
        TextView t = (TextView) findViewById(R.id.btnAutoDl);
        if (t == null) return;
        t.setText(L.t("Автозагрузка сообщений") + ": "
                + AttachStore.labels()[AttachStore.level(this)]);
        t.setOnClickListener(v -> showAutoDlDialog());
    }

    /** Камера для видеокружков: передняя или задняя. */
    private void applyCircleCamera() {
        TextView t = (TextView) findViewById(R.id.btnCircleCamera);
        if (t == null) return;
        boolean front = getSharedPreferences("ui", MODE_PRIVATE)
                .getInt("circle_camera", 0) == 0;
        t.setText(L.t("Камера видеокружков") + ": "
                + L.t(front ? "Передняя" : "Задняя"));
        t.setOnClickListener(v -> showCircleCameraDialog());
    }

    /** Качество записи видеокружков: низкое, среднее или высокое. */
    private void applyCircleQuality() {
        TextView t = (TextView) findViewById(R.id.btnCircleQuality);
        if (t == null) return;
        int q = circleQuality();
        t.setText(L.t("Качество видеокружков") + ": " + L.t(circleQualityLabel(q)));
        t.setOnClickListener(v -> showCircleQualityDialog());
    }

    private int circleQuality() {
        int q = getSharedPreferences("ui", MODE_PRIVATE)
                .getInt("circle_quality", VideoNoteRecorder.QUALITY_HIGH);
        return q >= VideoNoteRecorder.QUALITY_LOW && q <= VideoNoteRecorder.QUALITY_HIGH
                ? q : VideoNoteRecorder.QUALITY_HIGH;
    }

    private String circleQualityLabel(int q) {
        if (q == VideoNoteRecorder.QUALITY_LOW) return "Низкое";
        if (q == VideoNoteRecorder.QUALITY_MEDIUM) return "Среднее";
        return "Высокое";
    }

    private void showCircleQualityDialog() {
        final String[] items = new String[]{
                L.t("Низкое"), L.t("Среднее"), L.t("Высокое")};
        new AlertDialog.Builder(this)
                .setTitle(L.t("Качество видеокружков"))
                .setSingleChoiceItems(items, circleQuality(), (d, w) -> {
                    getSharedPreferences("ui", MODE_PRIVATE).edit()
                            .putInt("circle_quality", w).apply();
                    applyCircleQuality();
                    d.dismiss();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void showCircleCameraDialog() {
        final String[] items = new String[]{L.t("Передняя"), L.t("Задняя")};
        int current = getSharedPreferences("ui", MODE_PRIVATE)
                .getInt("circle_camera", 0) == 0 ? 0 : 1;
        new AlertDialog.Builder(this)
                .setTitle(L.t("Камера видеокружков"))
                .setSingleChoiceItems(items, current, (d, w) -> {
                    getSharedPreferences("ui", MODE_PRIVATE).edit()
                            .putInt("circle_camera", w == 0 ? 0 : 1).apply();
                    applyCircleCamera();
                    d.dismiss();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Удалять копию отправленного письма из папки «Отправленные» на сервере. */
    private void applyDeleteSent() {
        TextView t = (TextView) findViewById(R.id.btnDeleteSent);
        if (t == null) return;
        boolean on = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("del_sent", false);
        t.setText(L.t("Удалять из «Отправленных» на сервере") + ": "
                + L.t(on ? "вкл" : "выкл"));
        t.setOnClickListener(v -> {
            boolean now = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("del_sent", false);
            if (now) {
                getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("del_sent", false).apply();
                applyDeleteSent();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(L.t("Удалять из «Отправленных» на сервере"))
                    .setMessage(L.t("После отправки письмо будет удалено из папки «Отправленные» на сервере. "
                            + "В приложении копия останется. Если сервер не поддерживает удаление, "
                            + "письмо останется в «Отправленных»."))
                    .setNegativeButton(L.t("Отмена"), null)
                    .setPositiveButton(L.t("Включить"), (d, w) -> {
                        getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("del_sent", true).apply();
                        applyDeleteSent();
                    })
                    .show();
        });
    }

    /** Технические подтверждения доставки в личных зашифрованных диалогах. */
    private void applyDeliveryReceipts() {
        TextView t = (TextView) findViewById(R.id.btnDeliveryReceipts);
        if (t == null) return;
        final boolean on = getSharedPreferences("ui", MODE_PRIVATE)
                .getBoolean("delivery_receipts", true);
        t.setText(L.t("Отчёты о доставке") + ": " + L.t(on ? "вкл" : "выкл"));
        t.setOnClickListener(v -> {
            boolean now = getSharedPreferences("ui", MODE_PRIVATE)
                    .getBoolean("delivery_receipts", true);
            getSharedPreferences("ui", MODE_PRIVATE).edit()
                    .putBoolean("delivery_receipts", !now).apply();
            applyDeliveryReceipts();
        });
    }

    /** Отчёты о прочтении в личных зашифрованных диалогах. */
    private void applyReadReceipts() {
        TextView t = (TextView) findViewById(R.id.btnReadReceipts);
        if (t == null) return;
        final boolean on = getSharedPreferences("ui", MODE_PRIVATE)
                .getBoolean("read_receipts", true);
        t.setText(L.t("Отчёты о прочтении") + ": " + L.t(on ? "вкл" : "выкл"));
        t.setOnClickListener(v -> {
            boolean now = getSharedPreferences("ui", MODE_PRIVATE)
                    .getBoolean("read_receipts", true);
            getSharedPreferences("ui", MODE_PRIVATE).edit()
                    .putBoolean("read_receipts", !now).apply();
            applyReadReceipts();
        });
    }

    /** Удалять зашифрованные письма с сервера после получения/отправки. */
    private void applyDeleteEncrypted() {
        TextView t = (TextView) findViewById(R.id.btnDeleteEncrypted);
        if (t == null) return;
        final String label = L.t("Удалять с сервера все зашифрованные письма");
        final String hintText = L.t("После получения или отправки в зашифрованных диалогах "
                + "письма с сервера автоматически удаляются, все вложения любого размера "
                + "автоматически загружаются в диалог.");
        boolean on = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("del_enc", true);
        t.setText(label + ": " + L.t(on ? "вкл" : "выкл"));
        TextView hint = (TextView) findViewById(R.id.deleteEncryptedHint);
        if (hint != null) hint.setText(hintText);
        t.setOnClickListener(v -> {
            boolean now = getSharedPreferences("ui", MODE_PRIVATE)
                    .getBoolean("del_enc", true);
            if (now) {
                getSharedPreferences("ui", MODE_PRIVATE).edit()
                        .putBoolean("del_enc", false).apply();
                applyDeleteEncrypted();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(label)
                    .setMessage(hintText)
                    .setNegativeButton(L.t("Отмена"), null)
                    .setPositiveButton(L.t("Включить"), (d, w) -> {
                        getSharedPreferences("ui", MODE_PRIVATE).edit()
                                .putBoolean("del_enc", true).apply();
                        applyDeleteEncrypted();
                    })
                    .show();
        });
    }

    /** Раздел «Журнал» в настройках виден только когда журнал включён тройным тапом. */
    private void applyJournal() {
        boolean on = debugChatVisible();
        View box = findViewById(R.id.journalBox);
        if (box != null) box.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        TextView open = (TextView) findViewById(R.id.btnOpenJournal);
        if (open != null) {
            open.setText(L.t("Открыть журнал отладки"));
            open.setOnClickListener(v -> openJournal());
        }
        TextView clear = (TextView) findViewById(R.id.btnClearJournal);
        if (clear != null) {
            clear.setText(L.t("Очистить журнал"));
            clear.setOnClickListener(v -> confirmClearJournal());
        }
        applyMailLog();
    }

    private void openJournal() {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("thread", "debug");
        i.putExtra("name", L.t("Журнал отладки"));
        i.putExtra("email", "debug");
        i.putExtra("account", 0L);
        startActivity(i);
    }

    private void confirmClearJournal() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Очистить журнал?"))
                .setMessage(L.t("Все записи журнала будут удалены. Письма и аккаунты не затрагиваются."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Очистить"), (d, w) -> {
                    try {
                        db.clearDebug();
                        Toast.makeText(this, L.t("Журнал очищен"), Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, L.t("Не удалось очистить журнал"), Toast.LENGTH_SHORT).show();
                    }
                    reload();
                })
                .show();
    }

    /** Строка «Подробный журнал писем»: включает запись заголовков каждого письма. */
    private void applyMailLog() {
        TextView t = (TextView) findViewById(R.id.btnMailLog);
        if (t == null) return;
        boolean on = getSharedPreferences(L.PREF, MODE_PRIVATE).getBoolean("mail_log", false);
        t.setText(L.t("Подробный журнал писем") + ": " + L.t(on ? "вкл" : "выкл"));
        t.setOnClickListener(v -> {
            boolean now = !getSharedPreferences(L.PREF, MODE_PRIVATE).getBoolean("mail_log", false);
            getSharedPreferences(L.PREF, MODE_PRIVATE).edit().putBoolean("mail_log", now).apply();
            applyMailLog();
            Toast.makeText(this, L.t(now ? "Журнал писем: подробно" : "Журнал писем: кратко"),
                    Toast.LENGTH_SHORT).show();
        });
    }

    /** Отчёт миграции: сколько старых писем потеряли адрес и куда они переехали. */
    private void reportMigration() {
        android.content.SharedPreferences sp = getSharedPreferences(L.PREF, MODE_PRIVATE);
        int n = sp.getInt("bad_peers", 0);
        int junk = sp.getInt("empty_msgs", 0);
        if (n <= 0 && junk <= 0) return;
        android.content.SharedPreferences.Editor ed = sp.edit();
        if (n > 0) ed.remove("bad_peers");
        if (junk > 0) ed.remove("empty_msgs");
        ed.apply();
        if (n > 0) {
            db.log(L.t("Обслуживание"), L.t("Писем с нераспознанным адресом: ") + n
                    + L.t(". Они собраны в ветки «Неизвестный отправитель» и «Скрытые получатели»."
                    + " Подробности — в новом журнале писем."));
        }
        if (junk > 0) {
            db.log(L.t("Обслуживание"), L.t("Удалено пустых писем без заголовков: ") + junk);
        }
    }

    private void showAutoDlDialog() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Автозагрузка сообщений"))
                .setSingleChoiceItems(AttachStore.labels(), AttachStore.level(this),
                        (d, which) -> {
                            AttachStore.setLevel(this, which);
                            applyAutoDl();
                            d.dismiss();
                        })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void setupVersion() {
        TextView v = (TextView) findViewById(R.id.appVersion);
        v.setText("DevMail " + App.version());
        v.setOnClickListener(x -> {
            long now = System.currentTimeMillis();
            if (now - lastVerTap > 1200) verTaps = 0;
            lastVerTap = now;
            verTaps++;
            if (verTaps >= 3) {
                verTaps = 0;
                toggleDebugChat();
            }
        });
    }

    private boolean debugChatVisible() {
        // По умолчанию отладка выключена: включается только тройным тапом по версии.
        return getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("debug_chat", false);
    }

    private void toggleDebugChat() {
        boolean on = !debugChatVisible();
        getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("debug_chat", on).apply();
        if (on) {
            // чтобы чат появился сразу, даже если журнал ещё пуст
            db.log(L.t("Отладка"), L.t("Журнал отладки включён"));
        } else {
            Notifier.cancelThread(this, "debug");
            getSharedPreferences("ui", Context.MODE_PRIVATE).edit().remove("mail_log").apply();
        }
        applyJournal();
        Toast.makeText(this, L.t(on ? "Журнал отладки включён" : "Журнал отладки выключен"), Toast.LENGTH_SHORT).show();
        reload();
    }

    /** Строки настроек: сколько аккаунтов и сколько занимает кеш вложений. */
    private void updateAccountRows(List<Account> accs) {
        TextView acc = (TextView) findViewById(R.id.btnAccounts);
        if (acc != null) {
            acc.setText(L.t("Мои аккаунты") + " · " + accs.size());
        }
        refreshCacheLabel();
    }

    /** Размер кеша считаем в фоне, чтобы не тормозить список чатов. */
    private void refreshCacheLabel() {
        final TextView clr = (TextView) findViewById(R.id.btnClearCache);
        if (clr == null) return;
        clr.setText(L.t("Очистить кеш вложений"));
        new Thread(() -> {
            final long sz = AttachStore.cacheSize(this);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                TextView t = (TextView) findViewById(R.id.btnClearCache);
                if (t != null && sz > 0) {
                    t.setText(L.t("Очистить кеш вложений") + " · " + Ui.size(sz));
                }
            });
        }).start();
    }

    /** Квота кеша и срок хранения: подписи и диалоги. */
    private void applyCacheSettings() {
        TextView quota = (TextView) findViewById(R.id.btnCacheQuota);
        if (quota != null) {
            quota.setText(L.t("Максимальный размер кеша") + ": "
                    + AttachStore.quotaLabel(this));
            quota.setOnClickListener(v -> showCacheQuotaDialog());
        }
        TextView age = (TextView) findViewById(R.id.btnCacheAge);
        if (age != null) {
            age.setText(L.t("Срок хранения файлов") + ": "
                    + AttachStore.keepLabel(this));
            age.setOnClickListener(v -> showCacheAgeDialog());
        }
    }

    private void showCacheQuotaDialog() {
        final int[] values = {1, 2, 5, 10, 20, 50, 0};
        String[] labels = new String[values.length];
        int checked = values.length - 1;
        int cur = AttachStore.quotaGb(this);
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i] == 0 ? L.t("Без ограничений")
                    : values[i] + " " + L.t("ГБ");
            if (values[i] == cur) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Максимальный размер кеша"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    AttachStore.setQuotaGb(this, values[which]);
                    applyCacheSettings();
                    d.dismiss();
                    cleanupCache(true);
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void showCacheAgeDialog() {
        final int[] values = {1, 7, 30, 0};
        String[] labels = {
                L.t("1 день"), L.t("1 неделя"), L.t("1 месяц"), L.t("Без ограничений")};
        int checked = values.length - 1;
        int cur = AttachStore.keepDays(this);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == cur) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Срок хранения файлов"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    AttachStore.setKeepDays(this, values[which]);
                    applyCacheSettings();
                    d.dismiss();
                    cleanupCache(true);
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Чистим кеш по выбранной политике, не блокируя список чатов. */
    private void cleanupCache(final boolean report) {
        new Thread(() -> {
            final long freed = AttachStore.enforceCachePolicy(MainActivity.this, db);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                refreshCacheLabel();
                if (report && freed > 0) {
                    Toast.makeText(this, L.t("Освобождено") + " " + Ui.size(freed),
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void confirmClearCache() {
        final long sz = AttachStore.cacheSize(this);
        new AlertDialog.Builder(this)
                .setTitle(L.t("Очистить кеш вложений"))
                .setMessage(L.t("Удалить все скачанные вложения из писем?") + "\n\n"
                        + (sz > 0 ? Ui.size(sz) : L.t("Кеш уже пуст"))
                        + "\n\n" + L.t("Письма и переписка останутся на месте — вложения можно будет скачать заново."))
                .setPositiveButton(L.t("Очистить"), (d, w) -> new Thread(() -> {
                    final long freed = AttachStore.clearAll(MainActivity.this, db);
                    runOnUiThread(() -> {
                        Toast.makeText(this, L.t("Освобождено") + " " + Ui.size(freed),
                                Toast.LENGTH_SHORT).show();
                        reload();
                    });
                }).start())
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void applyLangChips() {
        int accent = Ui.attr(this, R.attr.c_accent);
        int text2 = Ui.attr(this, R.attr.c_text2);
        boolean en = L.isEn();
        int[] ids = {R.id.btnLangRu, R.id.btnLangEn};
        for (int i = 0; i < ids.length; i++) {
            TextView t = (TextView) findViewById(ids[i]);
            boolean on = (i == 1) == en;
            t.setBackgroundResource(on ? R.drawable.btn_accent : R.drawable.chip_bg);
            t.setTextColor(on ? Ui.attr(this, R.attr.c_on_accent) : text2);
            t.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void pickTheme(int theme) {
        if (Themes.current(this) == theme) return;
        Themes.set(this, theme);
        recreate();
    }

    private void showThemeList() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Тема оформления"))
                .setItems(Themes.names(this), (d, which) -> pickTheme(which))
                .show();
    }

    private void applyGravatarRow() {
        TextView t = (TextView) findViewById(R.id.btnGravatar);
        if (t == null) return;
        t.setText(L.t("Аватарки из Gravatar") + ": "
                + L.t(Gravatar.enabled(this) ? "включены" : "выключены"));
    }

    private void toggleGravatar() {
        boolean on = !Gravatar.enabled(this);
        Gravatar.setEnabled(this, on);
        applyGravatarRow();
        if (on && chatAdapter != null) {
            List<String> emails = new ArrayList<String>();
            for (int i = 0; i < chatAdapter.getCount(); i++) {
                ChatItem c = chatAdapter.item(i);
                if (c != null && c.email != null) emails.add(c.email);
            }
            Gravatar.ensure(this, emails, () -> {
                if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
            });
        } else if (chatAdapter != null) {
            chatAdapter.notifyDataSetChanged();
        }
        Toast.makeText(this, L.t(on ? "Аватарки из Gravatar включены"
                : "Аватарки из Gravatar выключены"), Toast.LENGTH_SHORT).show();
    }

    private void applyThemeChips() {
        TextView t = (TextView) findViewById(R.id.btnTheme);
        t.setText(L.t("Тема оформления") + ": " + Themes.name(this, Themes.current(this)));
    }

    private SharedPreferences appPrefs() {
        return getSharedPreferences("devmail", MODE_PRIVATE);
    }

    private static final int REQ_PICK_BG = 31;
    private static final int REQ_EDIT_BG = 32;

    private File listBgFile() {
        return new File(getFilesDir(), "list_bg.jpg");
    }

    private String listBgPath() {
        String path = appPrefs().getString("list_bg_image", null);
        if (path == null || path.length() == 0) return null;
        return new File(path).exists() ? path : null;
    }

    private void showListBgMenu() {
        final boolean has = listBgPath() != null;
        String[] items = has
                ? new String[]{L.t("Выбрать изображение"), L.t("Вернуть стандартный фон")}
                : new String[]{L.t("Выбрать изображение")};
        new AlertDialog.Builder(this)
                .setTitle(L.t("Фон списка"))
                .setItems(items, (d, w) -> {
                    if (w == 0) pickListBg();
                    else clearListBg();
                })
                .show();
    }

    private void pickListBg() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, L.t("Фон списка")), REQ_PICK_BG);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK_BG) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                Intent ed = new Intent(this, BgEditorActivity.class);
                ed.setData(data.getData());
                ed.putExtra(BgEditorActivity.EXTRA_OUT, listBgFile().getAbsolutePath());
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                ed.putExtra(BgEditorActivity.EXTRA_ASPECT,
                        dm.widthPixels / (float) Math.max(1, dm.heightPixels));
                startActivityForResult(ed, REQ_EDIT_BG);
            }
            return;
        }
        if (req == REQ_EDIT_BG) {
            if (res == RESULT_OK) {
                appPrefs().edit().putString("list_bg_image",
                        listBgFile().getAbsolutePath()).apply();
                applyListStyle();
                Toast.makeText(this, L.t("Фон установлен"), Toast.LENGTH_SHORT).show();
            }
            return;
        }
    }

    private void clearListBg() {
        String path = appPrefs().getString("list_bg_image", null);
        if (path != null) {
            try {
                new File(path).delete();
            } catch (Exception ignored) {
            }
        }
        appPrefs().edit().remove("list_bg_image").apply();
        applyListStyle();
        Toast.makeText(this, L.t("Стандартный фон восстановлен"), Toast.LENGTH_SHORT).show();
    }

    /**
     * Фон списка: стандартная картинка из ресурса или выбранный пользователем
     * файл. Масштабируем по высоте экрана и обрезаем края по центру, чтобы
     * заполнить весь экран и не искажать пропорции изображения.
     */
    private Bitmap loadListBg(String path) {
        int sw = Math.max(1, getResources().getDisplayMetrics().widthPixels);
        int sh = Math.max(1, getResources().getDisplayMetrics().heightPixels);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        if (path == null) {
            BitmapFactory.decodeResource(getResources(), R.drawable.list_bg_default, o);
        } else {
            BitmapFactory.decodeFile(path, o);
        }
        int w = o.outWidth;
        int h = o.outHeight;
        if (w <= 0 || h <= 0) return null;
        int sample = 1;
        while (w / (sample * 2) >= sw && h / (sample * 2) >= sh) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        Bitmap src = path == null
                ? BitmapFactory.decodeResource(getResources(), R.drawable.list_bg_default, o)
                : BitmapFactory.decodeFile(path, o);
        if (src == null) return null;
        float scale = Math.max((float) sw / src.getWidth(), (float) sh / src.getHeight());
        int nw = Math.max(sw, Math.round(src.getWidth() * scale));
        int nh = Math.max(sh, Math.round(src.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
        if (scaled != src) src.recycle();
        int left = Math.max(0, (nw - sw) / 2);
        int top = Math.max(0, (nh - sh) / 2);
        Bitmap out = Bitmap.createBitmap(scaled, left, top,
                Math.min(sw, nw), Math.min(sh, nh));
        if (out != scaled) scaled.recycle();
        return out;
    }

    private void applyListStyle() {
        if (listChats != null) {
            String path = listBgPath();
            Bitmap bmp = null;
            try {
                bmp = loadListBg(path);
            } catch (Throwable ignored) {
            }
            if (bmp == null) {
                int color = Ui.attr(this, R.attr.c_bg);
                listChats.setBackgroundColor(color);
                listChats.setCacheColorHint(color);
            } else {
                BitmapDrawable photo = new BitmapDrawable(getResources(), bmp);
                photo.setGravity(Gravity.CENTER);
                GradientDrawable scrim = new GradientDrawable();
                scrim.setColor(0x4D000000);
                listChats.setBackground(new LayerDrawable(new Drawable[]{photo, scrim}));
                listChats.setCacheColorHint(0);
            }
        }
        TextView b = (TextView) findViewById(R.id.btnListBg);
        if (b != null) {
            b.setText(L.t("Фон списка") + ": "
                    + (listBgPath() == null ? L.t("по умолчанию") : L.t("изображение")));
        }
        applyRowAlpha();
        applyBlacklistRow();
    }

    private void applyBlacklistRow() {
        TextView t = (TextView) findViewById(R.id.btnBlacklist);
        if (t == null) return;
        t.setText(L.t("Черный список"));
    }

    private void applyRowAlpha() {
        int t = Math.max(0, Math.min(90, appPrefs().getInt("row_transparency", 0)));
        if (chatAdapter != null) {
            chatAdapter.setRowAlpha(1f - t / 100f);
            chatAdapter.notifyDataSetChanged();
        }
        TextView l = (TextView) findViewById(R.id.lblRowAlpha);
        if (l != null) l.setText(L.t("Прозрачность плиток") + ": " + t + "%");
    }

    private void showChatMenu(final ChatItem it) {
        final boolean debug = Db.DEBUG_THREAD.equals(it.threadKey);
        final boolean pinned = db.isPinned(it.threadKey);
        final boolean muted = db.isMuted(it.threadKey);
        if (debug) {
            new AlertDialog.Builder(this)
                    .setTitle(it.name)
                    .setItems(new String[]{L.t("Очистить журнал"), L.t("Удалить чат локально")}, (d, w) -> {
                        if (w == 0) db.clearDebug();
                        else confirmDeleteChat(it);
                        reload();
                    })
                    .setNegativeButton(L.t("Отмена"), null)
                    .show();
            return;
        }
        final String[] items = {
                pinned ? L.t("Открепить") : L.t("Закрепить"),
                muted ? L.t("Включить звук") : L.t("Без звука"),
                L.t("Переименовать"),
                L.t("Отметить прочитанным"),
                L.t("Удалить чат локально")};
        new AlertDialog.Builder(this)
                .setTitle(it.name)
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        db.setPinned(it.threadKey, !pinned);
                    } else if (w == 1) {
                        db.setMuted(it.threadKey, !muted);
                    } else if (w == 2) {
                        renameChat(it);
                        return;
                    } else if (w == 3) {
                        db.markThreadSeen(it.threadKey);
                    } else {
                        confirmDeleteChat(it);
                        return;
                    }
                    reload();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    private void renameChat(final ChatItem it) {
        final EditText e = new EditText(this);
        String alias = db.chatName(it.threadKey);
        e.setText(alias == null ? it.name : alias);
        e.setSelection(e.getText().length());
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        e.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle(L.t("Название чата"))
                .setMessage(L.t("Меняется только на этом телефоне, письма и адрес не затрагиваются."))
                .setView(e)
                .setNeutralButton(L.t("Сбросить"), (d, w) -> {
                    db.setChatName(it.threadKey, null);
                    reload();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Сохранить"), (d, w) -> {
                    db.setChatName(it.threadKey, e.getText().toString());
                    reload();
                })
                .show();
    }

    private void confirmDeleteChat(final ChatItem it) {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Удалить чат?"))
                .setMessage(L.t("Переписка с «") + it.name + L.t("» будет удалена только на этом телефоне.")
                        + L.t(" На сервере письма остаются; новые письма снова появятся в списке."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Удалить"), (d, w) -> {
                    AttachStore.deleteThread(db, it.threadKey);
                    db.deleteChat(it.threadKey);
                    Notifier.cancelThread(this, it.threadKey);
                    reload();
                    Toast.makeText(this, L.t("Чат удалён"), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** Долгое нажатие — режим выбора нескольких чатов. */
    private void toggleSelection(ChatItem it) {
        if (!selMode) {
            selMode = true;
            selected.clear();
        }
        if (!selected.add(it.threadKey)) selected.remove(it.threadKey);
        if (selected.isEmpty()) selMode = false;
        chatAdapter.setSelected(selected);
        applySelectionUi();
    }

    private void exitSelection() {
        selMode = false;
        selected.clear();
        chatAdapter.setSelected(selected);
        applySelectionUi();
    }

    private void applySelectionUi() {
        View search = findViewById(R.id.btnSearch);
        View create = findViewById(R.id.btnNew);
        View selRead = findViewById(R.id.btnSelRead);
        View selDelete = findViewById(R.id.btnSelDelete);
        View selCancel = findViewById(R.id.btnSelCancel);
        View selMenu = findViewById(R.id.btnSelMenu);
        if (selMode) {
            title.setText(L.t("Выбрано: ") + selected.size());
            search.setVisibility(View.GONE);
            create.setVisibility(View.GONE);
            searchBar.setVisibility(View.GONE);
            selRead.setVisibility(View.VISIBLE);
            selDelete.setVisibility(View.VISIBLE);
            selCancel.setVisibility(View.VISIBLE);
            selMenu.setVisibility(selected.size() == 1 ? View.VISIBLE : View.GONE);
            if (btnAccount != null) btnAccount.setVisibility(View.GONE);
        } else {
            boolean chats = tab == 0;
            title.setText(L.t(getString(chats ? R.string.title_chats : R.string.title_settings)));
            search.setVisibility(chats ? View.VISIBLE : View.GONE);
            create.setVisibility(chats ? View.VISIBLE : View.GONE);
            selRead.setVisibility(View.GONE);
            selDelete.setVisibility(View.GONE);
            selCancel.setVisibility(View.GONE);
            selMenu.setVisibility(View.GONE);
            if (!chats) searchBar.setVisibility(View.GONE);
            if (btnAccount != null) btnAccount.setVisibility(chats ? View.VISIBLE : View.GONE);
            else if (query.length() > 0) searchBar.setVisibility(View.VISIBLE);
        }
    }

    private ChatItem findByKey(String key) {
        for (int i = 0; i < chatAdapter.getCount(); i++) {
            ChatItem it = chatAdapter.item(i);
            if (it != null && it.threadKey.equals(key)) return it;
        }
        return null;
    }

    private void markSelectedRead() {
        final int n = selected.size();
        for (String k : new ArrayList<String>(selected)) {
            db.markThreadSeen(k);
            Notifier.cancelThread(this, k);
        }
        exitSelection();
        reload();
        Toast.makeText(this, L.t("Отмечено прочитанным: ") + n, Toast.LENGTH_SHORT).show();
    }

    private void deleteSelected() {
        final int n = selected.size();
        if (n == 0) return;
        new AlertDialog.Builder(this)
                .setTitle(L.t("Удалить выбранные чаты?"))
                .setMessage(L.t("Будет удалено только на этом телефоне: ") + n
                        + L.t(". На сервере письма остаются."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Удалить"), (d, w) -> {
                    for (String k : new ArrayList<String>(selected)) {
                        AttachStore.deleteThread(db, k);
                        db.deleteChat(k);
                        Notifier.cancelThread(this, k);
                    }
                    selMode = false;
                    selected.clear();
                    chatAdapter.setSelected(selected);
                    reload();
                    applySelectionUi();
                    Toast.makeText(this, L.t("Чат удалён"), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void openSelectedMenu() {
        for (String k : selected) {
            ChatItem it = findByKey(k);
            if (it != null) {
                showChatMenu(it);
                return;
            }
        }
    }

    private void pickLang(String code) {
        if (code.equals(L.lang())) {
            Toast.makeText(this, L.t("Уже выбран"), Toast.LENGTH_SHORT).show();
            return;
        }
        L.setLang(this, code);
        recreate();
    }

    private void toggleSearch() {
        boolean show = searchBar.getVisibility() != View.VISIBLE;
        if (show && tab != 0) showTab(0);
        searchBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            searchInput.requestFocus();
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(searchInput, 0);
        } else {
            searchInput.setText("");
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            query = "";
            reload();
        }
    }

    private void showTab(int which) {
        tab = which;
        boolean chats = which == 0;
        if (!chats && selMode) {
            selMode = false;
            selected.clear();
            chatAdapter.setSelected(selected);
        }
        settingsPanel.setVisibility(chats ? View.GONE : View.VISIBLE);
        listChats.setVisibility(chats ? View.VISIBLE : View.GONE);
        if (!chats) empty.setVisibility(View.GONE);
        applySelectionUi();
        int text2 = Ui.attr(this, R.attr.c_text2);
        int onAccent = Ui.attr(this, R.attr.c_on_accent);
        tabChats.setBackgroundResource(chats ? R.drawable.tab_on : 0);
        tabSettings.setBackgroundResource(chats ? 0 : R.drawable.tab_on);
        tabChats.setTextColor(chats ? onAccent : text2);
        tabSettings.setTextColor(chats ? text2 : onAccent);
        tabChats.setTypeface(null, Typeface.BOLD);
        tabSettings.setTypeface(null, Typeface.BOLD);
    }

    /** Кружок слева в шапке: буква аккаунта и его цвет либо «все аккаунты». */
    private void applyAccountUi(List<Account> accs) {
        if (btnAccount == null) return;
        int idx = -1;
        for (int i = 0; i < accs.size(); i++) {
            if (accs.get(i).id == selAccount) idx = i;
        }
        if (selAccount == -1 || idx < 0) {
            btnAccount.setText("@");
            btnAccount.setTextSize(16);
            int accent = Ui.attr(this, R.attr.c_accent);
            btnAccount.setBackground(Ui.ring(0x00000000, accent, Ui.dp(this, 1.6f)));
            btnAccount.setTextColor(accent);
        } else {
            String email = accs.get(idx).email == null ? "" : accs.get(idx).email;
            btnAccount.setText(email.length() == 0 ? "?" : email.substring(0, 1).toUpperCase());
            btnAccount.setTextSize(15);
            btnAccount.setBackground(Ui.circle(Ui.palette(idx)));
            btnAccount.setTextColor(0xFFFFFFFF);
        }
    }

    private void showAccountPicker() {
        final List<Account> accs = db.accounts();
        if (accs.isEmpty()) {
            startActivity(new Intent(this, AccountEditActivity.class));
            return;
        }
        final String[] names = new String[accs.size() + 1];
        final int[] colors = new int[names.length];
        names[0] = L.t("Все аккаунты");
        colors[0] = Ui.attr(this, R.attr.c_chip);
        int checked = 0;
        for (int i = 0; i < accs.size(); i++) {
            names[i + 1] = accs.get(i).email;
            colors[i + 1] = Ui.palette(i);
            if (accs.get(i).id == selAccount) checked = i + 1;
        }
        final int chosen = checked;
        android.widget.BaseAdapter rows = new android.widget.BaseAdapter() {
            @Override
            public int getCount() {
                return names.length;
            }

            @Override
            public Object getItem(int i) {
                return names[i];
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View cv, android.view.ViewGroup parent) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(Ui.dp(MainActivity.this, 52));
                int padH = Ui.dp(MainActivity.this, 20);
                int padV = Ui.dp(MainActivity.this, 8);
                row.setPadding(padH, padV, padH, padV);

                TextView dot = new TextView(MainActivity.this);
                int sz = Ui.dp(MainActivity.this, 32);
                dot.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
                dot.setGravity(android.view.Gravity.CENTER);
                dot.setTextSize(14);
                dot.setTypeface(null, Typeface.BOLD);
                dot.setTextColor(0xFFFFFFFF);
                if (i == 0) {
                    int accent = Ui.attr(MainActivity.this, R.attr.c_accent);
                    dot.setBackground(Ui.ring(0x00000000, accent, Ui.dp(MainActivity.this, 1.4f)));
                    dot.setTextColor(accent);
                    dot.setText("@");
                } else {
                    dot.setBackground(Ui.circle(colors[i]));
                    dot.setTextColor(0xFFFFFFFF);
                    dot.setText(names[i].length() == 0 ? "?"
                            : names[i].substring(0, 1).toUpperCase());
                }
                row.addView(dot);

                TextView tv = new TextView(MainActivity.this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp.leftMargin = Ui.dp(MainActivity.this, 14);
                tv.setLayoutParams(lp);
                tv.setText(names[i]);
                tv.setTextSize(15);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                tv.setTextColor(Ui.attr(MainActivity.this, R.attr.c_text));
                row.addView(tv);

                TextView mark = new TextView(MainActivity.this);
                mark.setText("✓");
                mark.setTextSize(16);
                mark.setTextColor(Ui.attr(MainActivity.this, R.attr.c_accent));
                mark.setVisibility(chosen == i ? View.VISIBLE : View.INVISIBLE);
                row.addView(mark);
                return row;
            }
        };
        new AlertDialog.Builder(this)
                .setTitle(L.t("Аккаунт"))
                .setAdapter(rows, (d, which) -> {
                    d.dismiss();
                    selAccount = which == 0 ? -1 : accs.get(which - 1).id;
                    getSharedPreferences("ui", MODE_PRIVATE).edit()
                            .putLong("acct", selAccount).apply();
                    removeSearch();
                    reload();
                })
                .setNegativeButton(L.t("Закрыть"), null)
                .show();
    }

    /** Сброс поиска, чтобы список не оставался пустым после смены аккаунта. */
    private void removeSearch() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) toggleSearch();
    }

    private void reload() {
        db.trimDebug(100);
        List<Account> accs = db.accounts();
        boolean known = false;
        for (Account a : accs) {
            if (a.id == selAccount) known = true;
        }
        if (selAccount != -1 && !known) {
            selAccount = -1;
            getSharedPreferences("ui", MODE_PRIVATE).edit().putLong("acct", selAccount).apply();
        }
        applyAccountUi(accs);
        List<ChatItem> chats = query.length() == 0
                ? (selAccount == -1 ? db.chats() : db.chatsFor(selAccount))
                : db.searchMessages(query, 80);
        if (selAccount != -1) {
            for (int i = chats.size() - 1; i >= 0; i--) {
                if (chats.get(i).accountId != selAccount) chats.remove(i);
            }
        }
        if (!debugChatVisible()) {
            for (int i = chats.size() - 1; i >= 0; i--) {
                if ("debug".equals(chats.get(i).threadKey)) chats.remove(i);
            }
        }
        chats.sort((a, b) -> {
            boolean ad = Db.DEBUG_THREAD.equals(a.threadKey);
            boolean bd = Db.DEBUG_THREAD.equals(b.threadKey);
            if (ad != bd) return ad ? -1 : 1;
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return Long.compare(b.date, a.date);
        });
        Map<Long, Integer> accColors = new HashMap<Long, Integer>();
        for (int i = 0; i < accs.size(); i++) accColors.put(accs.get(i).id, Ui.palette(i));
        chatAdapter.setAccountColors(accColors);
        boolean groupedChats = accs.size() > 1 && selAccount == -1 && query.length() == 0;
        chatAdapter.setItems(chats, groupedChats, accs,
                accs.size() > 1 && selAccount == -1 && !groupedChats, drafts());
        List<String> peerEmails = new ArrayList<String>();
        for (ChatItem c : chats) {
            if (c.email != null && !"debug".equals(c.threadKey)) peerEmails.add(c.email);
        }
        Gravatar.ensure(this, peerEmails, () -> {
            if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
        });
        if (selMode) {
            Set<String> present = new HashSet<String>();
            for (ChatItem c : chats) present.add(c.threadKey);
            selected.retainAll(present);
            if (selected.isEmpty()) selMode = false;
        }
        chatAdapter.setSelected(selected);
        applySelectionUi();
        Shortcuts.update(this, chats);
        updateAccountRows(accs);
        int unread = 0;
        for (ChatItem c : chats) unread += c.unread;
        String chatsLabel = L.t(getString(R.string.title_chats));
        tabChats.setText(unread > 0 ? chatsLabel + " · " + unread : chatsLabel);
        if (tab == 0) {
            boolean nothing = chats.isEmpty();
            empty.setVisibility(nothing ? View.VISIBLE : View.GONE);
            listChats.setVisibility(nothing ? View.GONE : View.VISIBLE);
            TextView et = (TextView) findViewById(R.id.emptyTitle);
            TextView es = (TextView) findViewById(R.id.emptySub);
            if (query.length() > 0) {
                if (et != null) et.setText(L.t("Ничего не найдено"));
                if (es != null) es.setText(L.t("Попробуйте другой запрос."));
            } else {
                if (et != null) et.setText(L.t(getString(R.string.empty_title)));
                if (es != null) {
                    es.setText(L.t(selAccount == -1 ? getString(R.string.empty_chats)
                            : "В этом аккаунте пока нет писем"));
                }
            }
        }
    }

    private Map<String, String> drafts() {
        Map<String, String> out = new HashMap<String, String>();
        try {
            for (Map.Entry<String, ?> e : getSharedPreferences("drafts", Context.MODE_PRIVATE)
                    .getAll().entrySet()) {
                Object v = e.getValue();
                if (v instanceof String && ((String) v).trim().length() > 0) {
                    out.put(e.getKey(), (String) v);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.getVisibility() == View.VISIBLE) {
            toggleSearch();
            return;
        }
        if (tab != 0) {
            showTab(0);
            return;
        }
        if (selMode) {
            exitSelection();
            return;
        }
        super.onBackPressed();
    }

    private void syncNow() {
        syncNow(false);
    }

    /** Возвращает список чатов на место и прячет подпись «Обновление…». */
    private void finishPullRefresh() {
        if (listChats instanceof PullListView) ((PullListView) listChats).finishRefresh();
        if (pullBar != null) {
            pullBar.animate().alpha(0f).translationY(-Ui.dp(this, 48)).setDuration(150).start();
        }
    }

    /** Обновляет значок у названия ящика в списке чатов. */
    private void setAccState(final long accountId, final int state) {
        ui.post(() -> {
            if (state == 0) accStates.remove(accountId);
            else accStates.put(accountId, state);
            if (chatAdapter != null) chatAdapter.setAccountState(accStates);
        });
    }

    private void syncNow(boolean fromPull) {
        if (syncing) {
            // Свайп во время фоновой синхронизации не должен «проглатываться»:
            // запоминаем просьбу и повторим её сразу после текущей.
            if (fromPull) pendingSync = true;
            return;
        }
        final List<Account> accs = db.accounts();
        if (accs.isEmpty()) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            if (fromPull) finishPullRefresh();
            return;
        }
        syncing = true;
        // Все ящики, которые собираемся обновлять, помечаем сразу: видно,
        // что синхронизация идёт, даже пока очередь не дошла до аккаунта.
        for (Account a : accs) accStates.put(a.id, ChatAdapter.STATE_SYNC);
        if (chatAdapter != null) chatAdapter.setAccountState(accStates);
        if (!fromPull) {
            Toast.makeText(this, L.t("Синхронизация…"), Toast.LENGTH_SHORT).show();
        }
        new Thread(() -> {
            try {
            final StringBuilder errors = new StringBuilder();
            final StringBuilder net = new StringBuilder();
            final StringBuilder details = new StringBuilder();
            int added = 0;
            for (Account a : accs) {
                try {
                    setAccState(a.id, ChatAdapter.STATE_SYNC);
                    MailService.SyncResult r = MailService.syncAccount(MainActivity.this, db, a);
                    // Ошибка входящих (нет папки, сервер не отдал письма) —
                    // оставляем 🛑 до следующего успешного обновления.
                    setAccState(a.id, r.error == null ? 0 : ChatAdapter.STATE_ERROR);
                    added += r.added;
                    details.append(a.email).append(": ")
                            .append(r.inbox.length() == 0 ? L.t("папка не найдена") : r.inbox)
                            .append(L.t(", писем ")).append(r.inboxTotal)
                            .append(L.t(", новых ")).append(r.added);
                    if (r.sent.length() > 0) details.append(L.t(", отправленные ")).append(r.sent);
                    if (r.failed > 0) {
                        details.append(L.t(", не разобрано ")).append(r.failed)
                                .append(" (").append(r.sampleError).append(')');
                    }
                    if (r.error != null) details.append(L.t("\n  ошибка: ")).append(r.error);
                    details.append('\n');
                    // Показываем новые письма сразу после каждого ящика,
                    // не дожидаясь остальных: иначе свайп «тормозит».
                    ui.post(() -> {
                        if (!isFinishing()) reload();
                    });
                } catch (Throwable e) {
                    setAccState(a.id, ChatAdapter.STATE_ERROR);
                    if (MailService.isNetworkError(e)) {
                        // Сеть/порт недоступны — это не падение и не повод
                        // показывать простыню стека: короткая строка в журнал
                        // и одно ненавязчивое предупреждение.
                        String line = MailService.netHint(a, e);
                        net.append(line).append('\n');
                        db.log(L.t("Нет связи"), line);
                    } else {
                        final String report = crashReport(a.email, e);
                        db.log(L.t("Сбой синхронизации"), report);
                        errors.append(report).append('\n');
                    }
                }
            }
            final int fAdded = added;
            ui.post(() -> {
                syncing = false;
                if (pendingSync) {
                    pendingSync = false;
                    syncNow(true);
                    return;
                }
                finishPullRefresh();
                if (isFinishing()) return;
                reload();
                LiveSync.poke();
                if (errors.length() > 0) {
                    final String report = (errors.toString() + "\n" + details.toString()).trim();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(L.t("Ошибка синхронизации"))
                            .setMessage(report)
                            .setPositiveButton(L.t("Ок"), null)
                            .setNeutralButton(L.t("Скопировать"), (d, w) -> Ui.copy(MainActivity.this, report))
                            .show();
                } else if (net.length() > 0) {
                    // Не чаще раза в 5 минут, иначе автосинхронизация будет
                    // повторять тост при каждом заходе в приложение.
                    long now = System.currentTimeMillis();
                    if (now - lastNetWarn > 5 * 60 * 1000L) {
                        lastNetWarn = now;
                        Toast.makeText(MainActivity.this,
                                L.t("Нет связи с почтовым сервером. Проверьте интернет или VPN."),
                                Toast.LENGTH_LONG).show();
                    }
                } else if (fAdded > 0) {
                    Toast.makeText(MainActivity.this, L.t("Новых писем: ") + fAdded, Toast.LENGTH_SHORT).show();
                } else if (fromPull) {
                    Toast.makeText(MainActivity.this, L.t("Новых писем нет"), Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Throwable t) {
            final String report = crashReport(L.t("синхронизация"), t);
            db.log(L.t("Сбой синхронизации"), report);
            ui.post(() -> {
                syncing = false;
                finishPullRefresh();
                if (isFinishing()) return;
                Ui.copy(MainActivity.this, report);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(L.t("Сбой синхронизации"))
                        .setMessage(report)
                        .setPositiveButton(L.t("Ок"), null)
                        .setNeutralButton(L.t("Скопировать"), (d, w) -> Ui.copy(MainActivity.this, report))
                        .show();
            });
        }
        }).start();
    }
}
