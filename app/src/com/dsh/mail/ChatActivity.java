package com.dsh.mail;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.PackageManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.media.MediaRecorder;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.MimeTypeMap;
import android.widget.AbsListView;
import android.content.res.ColorStateList;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ChatActivity extends Activity {

    private static final int REQ_FILE = 21;
    private static final int REQ_GALLERY = 22;
    private static final int REQ_CAMERA = 23;
    /** Камера без EXTRA_OUTPUT: некоторые прошивки не принимают наш content://. */
    private static final int REQ_CAMERA_PLAIN = 24;
    private static final int REQ_VIDEO = 28;
    private static final int REQ_BG = 29;
    private static final int REQ_EXPORT = 25;
    private static final int REQ_AVATAR = 26;
    private static final int REQ_BG_EDIT = 27;
    private static final int REQ_MIC = 30;
    private static final int REQ_SCAN = 33;
    private static final int REQ_STORAGE = 34;
    private static final int REQ_VIDEO_PERM = 35;

    private static final int MODE_VOICE = 1;
    private static final int MODE_VIDEO = 2;

    private Db db;
    private String threadKey;
    private String peerName;
    private String peerEmail;
    private long accountId;
    private boolean groupChat;
    private MailGroup group;

    private MsgAdapter adapter;
    private ListView list;
    /** Подсказка в пустом диалоге (после очистки или до первого письма). */
    private TextView chatEmpty;
    private EditText input;
    private ImageView btnAttach;
    private AttachSheet attachSheet;
    private static final int MAX_ATTACH = 10;
    private static final long MAX_ATTACH_BYTES = 25L * 1024L * 1024L;
    private final List<File> pendingAttach = new ArrayList<File>();
    private MediaRecorder recorder;
    private File voiceFile;
    private boolean voiceRunning;
    private long voiceStart;
    private AlertDialog voiceDialog;
    private Dialog holdOverlay;
    private TextView holdTimer;
    private TextView holdHint;
    private TextView sendEmoji;
    private ImageView btnSendIcon;
    private TextView btnSendMode;
    private int sendMode = MODE_VOICE;
    private boolean holdRecording;
    private boolean sendDown;
    private boolean sendLong;
    private boolean pendingHoldPermission;
    private VideoNoteRecorder videoRecorder;
    private final Runnable sendHoldRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sendDown) return;
            sendLong = true;
            if (sendMode == MODE_VIDEO) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED
                        || checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
                    pendingHoldPermission = true;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.CAMERA}, REQ_VIDEO_PERM);
                    return;
                }
                beginVideoNote();
                return;
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingHoldPermission = true;
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            }
            beginVoiceHold();
        }
    };
    private AlertDialog encDialog;
    /** Что выполнить после выдачи разрешения на запись в память (Android 8–9). */
    private Runnable pendingStorageAction;
    private Runnable voiceTicker;
    private LinearLayout attachBox;
    private File cameraFile;
    private boolean debugChat;
    private long newMark;
    /** С какого id считаются непрочитанные: счётчик внизу и подсветка входящих. */
    private long readMark;
    /** Первая раскладка списка: не отмечаем прочитанное, пока пользователь не увидел подсветку. */
    private boolean skipMark;
    /** Открыли чат сразу на разделителе непрочитанных: не гасим его до прокрутки/ухода. */
    private boolean holdSeen;
    private TextView avatarView;
    private ImageView avatarImg;
    private AlertDialog contactDialog;
    private String originalName;
    private TextView peerNameView;
    private MailMessage replyMsg;
    /** Редактируемое отправленное сообщение (null — обычный набор). */
    private MailMessage editMsg;
    private boolean editSending;
    private String editDraftText = "";
    private final List<File> editDraftAttach = new ArrayList<File>();
    private MailMessage editDraftReply;
    private View replyBar;
    private TextView replyAuthor;
    private TextView replyText;
    private View floatDate;
    private TextView floatDateText;
    private View unreadBar;
    private View btnDown;
    private TextView btnDownCount;
    private View chatSearchBar;
    private EditText chatSearchInput;
    private TextView chatSearchCount;
    private List<MailMessage> searchMatches;
    private int searchIdx = -1;
    private boolean searching;
    /** id письма, к которому надо прокрутить (из результатов поиска в списке). */
    private long pendingJump;
    private String searchWord = "";
    private boolean floatShown;
    private boolean initialScrollDone;
    private ListSwipe swipe;
    private boolean pendingBottom;
    /** Первый тап по стрелке прыгнул к непрочитанным; второй — в самый низ. */
    private long unreadJumpAt;
    private int unreadJumpPos = -1;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_chat);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);
        db = new Db(this);
        threadKey = getIntent().getStringExtra("thread");
        peerName = getIntent().getStringExtra("name");
        peerEmail = getIntent().getStringExtra("email");
        accountId = getIntent().getLongExtra("account", 0);
        pendingJump = getIntent().getLongExtra("msg", 0);
        String q = getIntent().getStringExtra("q");
        searchWord = q == null ? "" : q.trim();
        if (peerEmail == null) peerEmail = "";
        if (peerEmail.indexOf('@') <= 0) peerEmail = "";
        if (peerName == null || peerName.trim().isEmpty()) peerName = peerEmail;
        if (peerName == null || peerName.trim().isEmpty()) peerName = Db.fallbackName(threadKey);

        groupChat = GroupChat.isGroupThread(threadKey);
        group = groupChat ? db.group(threadKey) : null;
        // В группе шифрование не отключается: это свойство самой беседы.
        if (groupChat) db.setEncEnabled(threadKey, true);
        if (groupChat && group != null && group.name != null && group.name.trim().length() > 0) {
            peerName = group.name;
        }
        originalName = peerName;
        String alias = db.chatName(threadKey);
        if (alias != null && alias.trim().length() > 0) peerName = alias;

        avatarView = (TextView) findViewById(R.id.avatar);
        peerNameView = (TextView) findViewById(R.id.peerName);
        if (groupChat) {
            avatarView.setText("👥");
            avatarView.setBackground(Ui.circle(Ui.attr(this, R.attr.c_accent)));
        } else {
            avatarView.setText(Ui.initials(peerName, peerEmail));
            avatarView.setBackground(Ui.circle(Ui.avatarColor(peerEmail)));
        }
        avatarImg = (ImageView) findViewById(R.id.avatarImg);
        findViewById(R.id.avatarBox).setOnClickListener(v -> showContactCard());
        findViewById(R.id.peerInfo).setOnClickListener(v -> showContactCard());
        applyAvatar();
        if (!groupChat && !Db.DEBUG_THREAD.equals(threadKey) && peerEmail.length() > 0) {
            List<String> avatars = new ArrayList<String>();
            avatars.add(peerEmail);
            Gravatar.ensure(this, avatars, () -> {
                if (!isFinishing()) applyAvatar();
            });
        }
        peerNameView.setText(peerName);
        ((TextView) findViewById(R.id.peerEmail)).setText(groupChat ? groupSubtitle() : peerEmail);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnChatMenu).setOnClickListener(v -> showChatMenu());

        debugChat = Db.DEBUG_THREAD.equals(threadKey);
        if (debugChat) {
            findViewById(R.id.composerRow).setVisibility(View.GONE);
            findViewById(R.id.replyBar).setVisibility(View.GONE);
            findViewById(R.id.btnChatMenu).setVisibility(View.GONE);
            findViewById(R.id.btnChatSearch).setVisibility(View.GONE);
            peerNameView.setText(L.t("Журнал отладки"));
            ((TextView) findViewById(R.id.peerEmail)).setText(L.t("ошибки синхронизации и подключения"));
            View copyAll = findViewById(R.id.btnCopyAll);
            copyAll.setVisibility(View.VISIBLE);
            copyAll.setOnClickListener(v -> copyAll());
            copyAll.setOnLongClickListener(v -> {
                confirmClearLog();
                return true;
            });
        }

        list = (ListView) findViewById(R.id.listMessages);
        list.setCacheColorHint(0);
        chatEmpty = (TextView) findViewById(R.id.chatEmpty);
        if (chatEmpty != null) chatEmpty.setText(L.t("Здесь пусто, сообщений пока нет."));
        adapter = new MsgAdapter(this);
        adapter.setOnAttach((mm, aa) -> onAttachmentTap(mm, aa));
        adapter.setOnFile((mm, aa) -> showFileActions(mm, aa));
        adapter.setOnVideo((mm, aa) -> openVideo(mm, aa));
        adapter.setOnLongPress(mm -> {
            if (swipe != null && swipe.isActive()) return;
            showActions(mm);
        });
        adapter.setOnReaction(mm -> showReactionPicker(mm));
        adapter.setOnDoubleTap(mm -> showReactionPicker(mm));
        adapter.setOnRetry(mm -> retry(mm));
        list.setAdapter(adapter);
        swipe = new ListSwipe(list, true, row -> row, (pos, dir) -> {
            MailMessage m = adapter.messageAt(pos);
            if (m != null && !debugChat) startReply(m);
        });
        swipe.attach();
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (adapter.isNewDivider(pos)) jumpTo(pos, Ui.dp(this, 8));
        });

        floatDate = findViewById(R.id.floatDate);
        floatDateText = (TextView) floatDate;
        unreadBar = findViewById(R.id.unreadBar);
        if (unreadBar != null) {
            unreadBar.setOnClickListener(v -> scrollDownAction());
        }
        btnDown = findViewById(R.id.btnDown);
        btnDownCount = (TextView) findViewById(R.id.btnDownCount);
        floatDate.setOnClickListener(v -> showDatePicker());
        btnDown.setOnClickListener(v -> scrollDownAction());
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
                if (state == SCROLL_STATE_IDLE) {
                    ui.removeCallbacks(autoHideFloat);
                    ui.postDelayed(autoHideFloat, 1200);
                } else {
                    ui.removeCallbacks(autoHideFloat);
                    animateFloat(true);
                }
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                updateScrollUi();
            }
        });
        // Любое касание списка — уже осознанная прокрутка: разрешаем отметку прочтения.
        list.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) holdSeen = false;
            return false;
        });

        chatSearchBar = findViewById(R.id.chatSearchBar);
        chatSearchInput = (EditText) findViewById(R.id.chatSearchInput);
        chatSearchCount = (TextView) findViewById(R.id.chatSearchCount);
        findViewById(R.id.btnChatSearch).setOnClickListener(v -> toggleChatSearch());
        findViewById(R.id.btnSearchClose).setOnClickListener(v -> closeSearch());
        findViewById(R.id.btnSearchPrev).setOnClickListener(v -> stepMatch(-1));
        findViewById(R.id.btnSearchNext).setOnClickListener(v -> stepMatch(1));
        chatSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                if (!searching) return;
                if (e.toString().trim().length() == 0) {
                    searchMatches = null;
                    searchIdx = -1;
                    adapter.setHighlight(0);
                    chatSearchCount.setText("");
                    load();
                } else {
                    renderSearch();
                }
            }
        });

        input = (EditText) findViewById(R.id.input);
        attachBox = (LinearLayout) findViewById(R.id.attachBox);
        btnAttach = (ImageView) findViewById(R.id.btnAttach);
        btnAttach.setOnClickListener(v -> showAttachMenu());
        btnSendIcon = (ImageView) findViewById(R.id.btnSend);
        sendEmoji = (TextView) findViewById(R.id.sendEmoji);
        btnSendMode = (TextView) findViewById(R.id.btnSendMode);
        sendMode = getSharedPreferences("ui", MODE_PRIVATE).getInt("send_mode", MODE_VOICE);
        if (sendMode != MODE_VOICE && sendMode != MODE_VIDEO) sendMode = MODE_VOICE;
        if (btnSendMode != null) {
            btnSendMode.setOnClickListener(v -> cycleSendMode());
            btnSendMode.setOnTouchListener((v, e) -> onModeTouch(e));
        }
        updateSendModeIcon();
        // Отправка — обычный тап по кнопке; запись живёт на кнопке режима.
        View sendBox = findViewById(R.id.sendBox);
        if (sendBox != null) sendBox.setOnClickListener(v -> send());

        replyBar = findViewById(R.id.replyBar);
        replyAuthor = (TextView) findViewById(R.id.replyAuthor);
        replyText = (TextView) findViewById(R.id.replyText);
        findViewById(R.id.btnCancelReply).setOnClickListener(v -> {
            if (editMsg != null) cancelEdit();
            else clearReply();
        });

        String draft = drafts().getString(threadKey, "");
        if (draft.length() > 0) input.setText(draft);

        newMark = -1;
        long seen = 0;
        if (!debugChat) {
            seen = db.lastSeenId(threadKey);
            newMark = seen;
            // Чат ещё ни разу не открывали: все входящие считаются непрочитанными,
            // значит разделитель ставим перед самым первым входящим письмом.
            if (seen <= 0) {
                long firstIn = db.firstIncomingId(threadKey);
                newMark = firstIn > 0 ? firstIn - 1 : -1;
            }
        }
        // Отметка прочтения остаётся 0 (а не «первое входящее - 1»), чтобы
        // счётчик непрочитанных считал все входящие, включая самое первое.
        readMark = seen;
        // До первой раскладки списка не отмечаем чат прочитанным: иначе ListView
        // с прижатым вниз содержимым успевал вызвать onScroll до прыжка к разделителю,
        // и новые письма гасились ещё до того, как их увидели.
        if (!debugChat) holdSeen = true;
        load();
        applyChatBg();
        setupContactBar();
        if (!debugChat) {
            // Письма, пришедшие до обмена ключом, расшифровываем, как только ключ
            // появился; заодно ставим замочек в шапке, если шифрование включено.
            String ck = db.chatKey(threadKey);
            if (ck != null) {
                AttachStore.repairNames(this, db, threadKey, ck);
                MailGroup grp = db.group(threadKey);
                if (grp != null) {
                    // Групповые конверты нельзя расшифровывать «как обычный
                    // текст»: их разбирает отдельный обработчик.
                    MailService.retryGroupPending(this, db, db.account(grp.accountId),
                            threadKey, ck);
                } else {
                    db.retryDecrypt(threadKey, ck);
                }
                load();
            }
            applyEncUi();
        }
    }

    /** Плашка «Новый контакт» и кнопка разблокировки в заблокированном чате. */
    private void setupContactBar() {
        final View bar = findViewById(R.id.contactBar);
        if (bar == null) return;
        if (debugChat) {
            bar.setVisibility(View.GONE);
            return;
        }
        final TextView title = (TextView) findViewById(R.id.contactBarTitle);
        final View accept = findViewById(R.id.btnAcceptContact);
        final View block = findViewById(R.id.btnBlockContact);
        final View unblock = findViewById(R.id.btnUnblockContact);
        if (db.isBlocked(threadKey)) {
            bar.setVisibility(View.VISIBLE);
            title.setText(L.t("Контакт заблокирован"));
            accept.setVisibility(View.GONE);
            block.setVisibility(View.GONE);
            unblock.setVisibility(View.VISIBLE);
            unblock.setOnClickListener(v -> {
                db.setBlocked(threadKey, false);
                db.setAccepted(threadKey, true);
                bar.setVisibility(View.GONE);
                Toast.makeText(this, L.t("Контакт разблокирован"), Toast.LENGTH_SHORT).show();
            });
            return;
        }
        if (db.isAccepted(threadKey) || db.hasOutgoing(threadKey)) {
            bar.setVisibility(View.GONE);
            return;
        }
        bar.setVisibility(View.VISIBLE);
        title.setText(L.t("Новый контакт"));
        accept.setVisibility(View.VISIBLE);
        block.setVisibility(View.VISIBLE);
        unblock.setVisibility(View.GONE);
        accept.setOnClickListener(v -> {
            db.setAccepted(threadKey, true);
            bar.setVisibility(View.GONE);
            Toast.makeText(this, L.t("Контакт принят"), Toast.LENGTH_SHORT).show();
        });
        block.setOnClickListener(v -> confirmBlock());
    }

    private void confirmBlock() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Заблокировать контакт?"))
                .setMessage(L.t("Чат исчезнет из списка, уведомления по нему приходить не будут."))
                .setPositiveButton(L.t("Заблокировать"), (d, w) -> {
                    db.setBlocked(threadKey, true);
                    Notifier.cancelThread(this, threadKey);
                    Toast.makeText(this, L.t("Контакт заблокирован"), Toast.LENGTH_SHORT).show();
                    finish();
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Убираем письма из чата, но сам диалог оставляем в списке пустым. */
    private void confirmClearChat() {
        // Своя разметка, а не setMultiChoiceItems: на некоторых прошивках
        // список с одним пунктом не показывается рядом с сообщением.
        final CheckBox peerClear = new CheckBox(this);
        peerClear.setText(L.t("Очистить у собеседника"));
        peerClear.setChecked(false);
        TextView hint = new TextView(this);
        hint.setText(L.t("Сообщения этого диалога будут удалены на этом телефоне. Чат останется в списке, новые письма появятся здесь же."));
        hint.setPadding(0, Ui.dp(this, 4), 0, 0);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, Ui.dp(this, 8), pad, Ui.dp(this, 4));
        box.addView(peerClear);
        box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle(L.t("Очистить диалог?"))
                .setView(box)
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Очистить"), (d, w) -> {
                    final boolean askPeer = peerClear.isChecked();
                    drafts().edit().remove(threadKey).apply();
                    input.setText("");
                    pendingAttach.clear();
                    db.clearChat(threadKey);
                    newMark = 0;
                    readMark = 0;
                    Toast.makeText(this, L.t("Диалог очищен"), Toast.LENGTH_SHORT).show();
                    adapter.setSearchNeedle(null);
                    load();
                    if (askPeer) sendClearForPeer();
                })
                .show();
    }

    /** Отправляет короткий запрос на очистку всего диалога у собеседника. */
    private void sendClearForPeer() {
        final Account a = currentAccount();
        if (a == null) {
            Toast.makeText(this, L.t("Нет аккаунта"), Toast.LENGTH_SHORT).show();
            return;
        }
        final MailGroup g = groupChat ? db.group(threadKey) : null;
        if (groupChat && g == null) {
            Toast.makeText(this, L.t("Групповой чат не настроен"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String to = groupChat ? GroupChat.join(GroupChat.recipients(db, a, g)) : peerEmail;
        if (to == null || to.trim().length() == 0) {
            Toast.makeText(this, L.t("Нет адреса получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        LiveSync.hurry(this, accountId);
        new Thread(() -> {
            try {
                if (g != null) {
                    MailService.sendClearFor(ChatActivity.this, db, a, to,
                            1, threadKey, g.groupId);
                } else {
                    MailService.sendClearFor(ChatActivity.this, db, a, to,
                            1, threadKey, null);
                }
                ui.post(() -> Toast.makeText(ChatActivity.this,
                        L.t("Запрос на очистку отправлен"), Toast.LENGTH_SHORT).show());
            } catch (final Throwable e) {
                db.log(L.t("Очистка у собеседника"),
                        L.t("Не удалось отправить запрос на очистку: ") + e);
                ui.post(() -> Toast.makeText(ChatActivity.this,
                        L.t("Не удалось отправить запрос на очистку"),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void showChatMenu() {
        final boolean pinned = db.isPinned(threadKey);
        final boolean muted = db.isMuted(threadKey);
        final boolean blocked = db.isBlocked(threadKey);
        final boolean alwaysReceipts = !groupChat && db.isAlwaysReceipts(threadKey);
        final List<String> items = new ArrayList<String>();
        final List<String> actions = new ArrayList<String>();
        if (groupChat) {
            items.add(L.t("Участники"));
            actions.add("info");
        }
        items.add(pinned ? L.t("Открепить") : L.t("Закрепить"));
        actions.add("pin");
        items.add(muted ? L.t("Включить звук") : L.t("Без звука"));
        actions.add("mute");
        items.add(L.t("Переименовать чат"));
        actions.add("rename");
        items.add(L.t("Фон чата из галереи"));
        actions.add("bg");
        items.add(L.t("Убрать фон"));
        actions.add("clearbg");
        if (!groupChat) {
            items.add(L.t("Всегда отчёты о прочтении") + (alwaysReceipts ? " ✓" : ""));
            actions.add("always_receipts");
            items.add(blocked ? L.t("Разблокировать") : L.t("Заблокировать"));
            actions.add("block");
        }
        items.add(L.t("Очистить диалог"));
        actions.add("clear");
        if (!groupChat) {
            items.add(L.t("Экспорт переписки"));
            actions.add("export");
        }
        if (groupChat) {
            items.add(L.t("Маскировка"));
            actions.add("enc");
        } else {
            items.add(L.t("Шифрование") + (encOn() ? " 🔒" : ""));
            actions.add("enc");
        }
        new AlertDialog.Builder(this)
                .setTitle(peerName)
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String act = actions.get(w);
                    if ("info".equals(act)) {
                        showContactCard();
                    } else if ("pin".equals(act)) {
                        db.setPinned(threadKey, !pinned);
                        Toast.makeText(this, L.t(!pinned ? "Чат закреплён" : "Чат откреплён"),
                                Toast.LENGTH_SHORT).show();
                    } else if ("mute".equals(act)) {
                        db.setMuted(threadKey, !muted);
                        Toast.makeText(this, L.t(!muted ? "Уведомления выключены" : "Уведомления включены"),
                                Toast.LENGTH_SHORT).show();
                    } else if ("rename".equals(act)) {
                        renameChat();
                    } else if ("bg".equals(act)) {
                        pickBg();
                    } else if ("clearbg".equals(act)) {
                        clearBg();
                    } else if ("always_receipts".equals(act)) {
                        db.setAlwaysReceipts(threadKey, !alwaysReceipts);
                        if (!alwaysReceipts) {
                            MailService.sendPendingReadReceipts(this, db, accountId, threadKey);
                        }
                        Toast.makeText(this, L.t(!alwaysReceipts
                                ? "Отчёты для этого контакта включены"
                                : "Отчёты для этого контакта выключены"), Toast.LENGTH_SHORT).show();
                    } else if ("block".equals(act)) {
                        if (blocked) {
                            db.setBlocked(threadKey, false);
                            db.setAccepted(threadKey, true);
                            setupContactBar();
                            Toast.makeText(this, L.t("Контакт разблокирован"),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            confirmBlock();
                        }
                    } else if ("clear".equals(act)) {
                        confirmClearChat();
                    } else if ("export".equals(act)) {
                        exportChat();
                    } else {
                        showEncMenu();
                    }
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    // ---------- сквозное шифрование ----------

    /** Шифрование реально работает: ключ есть и тумблер включён. */
    private boolean encOn() {
        return !debugChat && db.chatKey(threadKey) != null && db.encEnabled(threadKey);
    }

    private void applyEncUi() {
        applyPeerName();
        try {
            updateScrollUi();
        } catch (Exception ignored) {
        }
    }

    /** Моя почта, от имени которой уходит приглашение. */
    private String myEmail() {
        Account a = db.account(accountId);
        if (a == null || a.email == null || a.email.trim().length() == 0) {
            List<Account> all = db.accounts();
            if (!all.isEmpty() && all.get(0).email != null) return all.get(0).email.trim();
            return "";
        }
        return a.email.trim();
    }

    /** Существующий ключ чата или новый (сразу сохранённый и включённый). */
    private String ensureKey() {
        String k = db.chatKey(threadKey);
        if (k != null) return k;
        k = E2E.newKey();
        db.setChatKey(threadKey, k, true);
        // Случайные метки-разделители для этого диалога: уйдут собеседнику
        // вместе с ключом в QR-коде и ссылке-приглашении.
        db.ensureMarkers(threadKey);
        Toast.makeText(this, L.t("Ключ создан — передайте его собеседнику"), Toast.LENGTH_LONG).show();
        applyEncUi();
        return k;
    }

    private void showEncMenu() {
        final String key = db.chatKey(threadKey);
        final boolean on = key != null && (groupChat || db.encEnabled(threadKey));
        View v = getLayoutInflater().inflate(R.layout.dialog_enc, null);
        final android.widget.Switch sw = (android.widget.Switch) v.findViewById(R.id.encSwitch);
        sw.setText(L.t("Шифрование"));
        sw.setChecked(on);
        // В группе шифрование является свойством беседы, а не переключателем:
        // убрать его нельзя, доступна только смена маскировки.
        sw.setVisibility(groupChat ? View.GONE : View.VISIBLE);
        sw.setOnCheckedChangeListener((btn, checked) -> {
            String k = db.chatKey(threadKey);
            if (k == null) {
                btn.setChecked(false);
                Toast.makeText(this, L.t("Сначала обменяйтесь ключами: QR-код или ссылка"),
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (groupChat && !checked) {
                btn.setChecked(true);
                Toast.makeText(this, L.t("В группе шифрование обязательно"),
                        Toast.LENGTH_LONG).show();
                return;
            }
            db.setEncEnabled(threadKey, checked);
            applyEncUi();
            load();
            Toast.makeText(this, L.t(checked ? "Шифрование включено" : "Шифрование выключено"),
                    Toast.LENGTH_SHORT).show();
        });

        TextView status = (TextView) v.findViewById(R.id.encStatus);
        if (key == null) {
            status.setText(L.t("Ключ не настроен. Покажите свой QR-код или отправьте ссылку — собеседник получит ключ и сможет открыть диалог."));
        } else if (groupChat && on) {
            status.setText(L.t("Группа шифруется общим ключом. Новые участники получают его в приглашении."));
        } else if (on) {
            status.setText(L.t("Шифрование включено: письма в этом чате уходят только в зашифрованном виде."));
        } else {
            status.setText(L.t("Ключ есть, шифрование выключено — письма уходят как обычные."));
        }

        // Маскировка: раскрывающийся список наборов слов. Включённая
        // маскировка работает только вместе с шифрованием, а собеседнику
        // нужна свежая ссылка — в ней едут номер набора и seed.
        final android.widget.Switch maskSw =
                (android.widget.Switch) v.findViewById(R.id.encMaskSwitch);
        final android.widget.Spinner maskSpin =
                (android.widget.Spinner) v.findViewById(R.id.encMaskDict);
        final TextView maskHint = (TextView) v.findViewById(R.id.encMaskHint);
        final int[] maskIds = {Mask.HEADERS, Mask.RU_WORK, Mask.RU_NATURE,
                Mask.EN_WORK, Mask.EN_NATURE, Mask.HTML};
        final String[] maskNames = {
                L.t("Маскировать заголовки"),
                L.t("Русские рабочие фразы"),
                L.t("Русские фразы природа"),
                L.t("English work words"),
                L.t("English nature words"),
                L.t("HTML-письмо с тепловой картой")};
        maskSw.setText(L.t("Использовать маскировку"));
        android.widget.ArrayAdapter<String> maskAd = new android.widget.ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, maskNames);
        maskAd.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        maskSpin.setAdapter(maskAd);
        final int maskNow = db.maskDict(threadKey);
        maskSw.setChecked(maskNow >= 1);
        maskSpin.setVisibility(maskNow >= 1 ? View.VISIBLE : View.GONE);
        maskHint.setVisibility(View.VISIBLE);
        int maskSel = 0;
        for (int mi = 0; mi < maskIds.length; mi++) {
            if (maskIds[mi] == maskNow) {
                maskSel = mi;
                break;
            }
        }
        if (maskNow >= 1) maskSpin.setSelection(maskSel, false);
        maskHint.setText(maskHintText(maskNow));
        if (maskNow >= 1) {
            status.setText(status.getText() + "\n" + L.t("Маскировка: ") + maskNames[maskSel]);
        }
        maskSw.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) {
                if (db.chatKey(threadKey) == null) {
                    btn.setChecked(false);
                    Toast.makeText(this, L.t("Сначала обменяйтесь ключами: QR-код или ссылка"),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                int pos = maskSpin.getSelectedItemPosition();
                if (pos < 0 || pos >= maskIds.length) pos = 0;
                int pick = maskIds[pos];
                db.setMask(threadKey, pick, null);
                maskSpin.setVisibility(View.VISIBLE);
                maskHint.setVisibility(View.VISIBLE);
                maskHint.setText(maskHintText(pick));
                if (groupChat) {
                    resendGroupInvites();
                    Toast.makeText(this, L.t("Маскировка обновлена — участникам отправляются приглашения"),
                            Toast.LENGTH_LONG).show();
                } else {
                    sendMaskCommand();
                    Toast.makeText(this, L.t("Маскировка включена — команда отправляется собеседнику"),
                            Toast.LENGTH_LONG).show();
                }
            } else {
                db.setMask(threadKey, 0, null);
                maskSpin.setVisibility(View.GONE);
                maskHint.setVisibility(View.VISIBLE);
                maskHint.setText(maskHintText(0));
                if (groupChat) resendGroupInvites();
                else sendMaskCommand();
                Toast.makeText(this, L.t("Маскировка выключена — команда отправляется собеседнику"),
                        Toast.LENGTH_SHORT).show();
            }
            applyEncUi();
        });
        maskSpin.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                // Программный setSelection не должен перегенерировать seed:
                // иначе уже отправленная ссылка перестанет подходить.
                int picked = position >= 0 && position < maskIds.length
                        ? maskIds[position] : Mask.HEADERS;
                if (maskSw.isChecked() && db.maskDict(threadKey) != picked) {
                    db.setMask(threadKey, picked, null);
                    maskHint.setText(maskHintText(picked));
                    if (groupChat) resendGroupInvites();
                    else sendMaskCommand();
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        TextView qr = (TextView) v.findViewById(R.id.encQr);
        if (groupChat) qr.setVisibility(View.GONE);
        qr.setText(L.t("Показать мой QR-код"));
        qr.setOnClickListener(x -> {
            encDialog.dismiss();
            showMyQr();
        });

        TextView share = (TextView) v.findViewById(R.id.encShare);
        if (groupChat) share.setVisibility(View.GONE);
        share.setText(L.t("Поделиться ссылкой"));
        share.setOnClickListener(x -> {
            encDialog.dismiss();
            shareInvite();
        });

        TextView copyKey = (TextView) v.findViewById(R.id.encCopyKey);
        if (groupChat) copyKey.setVisibility(View.GONE);
        copyKey.setText(L.t("Скопировать ключ шифрования"));
        copyKey.setOnClickListener(x -> {
            String k = db.chatKey(threadKey);
            if (k == null) k = ensureKey();
            Ui.copy(this, k);
            Toast.makeText(this, L.t("Ключ шифрования скопирован"), Toast.LENGTH_SHORT).show();
        });

        TextView scan = (TextView) v.findViewById(R.id.encScan);
        if (groupChat) scan.setVisibility(View.GONE);
        scan.setText(L.t("Сканировать QR-код"));
        scan.setOnClickListener(x -> {
            encDialog.dismiss();
            startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
        });

        TextView paste = (TextView) v.findViewById(R.id.encPaste);
        if (groupChat) paste.setVisibility(View.GONE);
        paste.setText(L.t("Вставить из буфера"));
        paste.setOnClickListener(x -> {
            encDialog.dismiss();
            pasteKey();
        });

        TextView reset = (TextView) v.findViewById(R.id.encReset);
        if (groupChat) reset.setVisibility(View.GONE);
        reset.setText(L.t("Сбросить ключ"));
        reset.setVisibility(groupChat || key == null ? View.GONE : View.VISIBLE);
        reset.setOnClickListener(x -> {
            encDialog.dismiss();
            confirmResetKey();
        });

        encDialog = new AlertDialog.Builder(this)
                .setTitle(L.t(groupChat ? "Маскировка" : "Шифрование"))
                .setView(v)
                .setNegativeButton(L.t("Закрыть"), null)
                .create();
        encDialog.show();
    }

    /** После смены маскировки группа должна разослать новый набор участникам. */
    private void resendGroupInvites() {
        if (!groupChat) return;
        final MailGroup g = db.group(threadKey);
        if (g == null) return;
        final Account a = db.account(g.accountId);
        if (a == null) return;
        new Thread(() -> GroupChat.sendInvites(ChatActivity.this, db, a, g, true)).start();
    }

    /** Подсказка под списком маскировки зависит от выбранного способа. */
    private String maskHintText(int dict) {
        String base;
        if (dict == Mask.HEADERS) {
            base = L.t("Метки BEGIN/END заменяются случайными строками; текст остаётся зашифрованным AES-256-GCM.");
        } else if (dict == 0) {
            base = L.t("Без маскировки: блок AES-256-GCM в классических метках BEGIN DEVMAIL MESSAGE / END DEVMAIL MESSAGE. Заголовки не шифруются — этот режим понимает ПК.");
        } else if (dict == Mask.HTML) {
            base = L.t("Письмо будет выглядеть как деловой отчёт с цветной тепловой "
                    + "картой. Ключ у собеседника уже есть — новая ссылка не нужна.");
        } else {
            base = L.t("Письма будут выглядеть как обычные фразы: «Инженер отправил новый "
                    + "отчёт». Команда маскировки уйдёт собеседнику автоматически, ключ менять "
                    + "не нужно.");
        }
        if (groupChat) {
            return L.t("Маскировка общая для всей группы. После изменения участникам автоматически уходят новые приглашения.")
                    + "\n" + base;
        }
        return base;
    }

    /** Отправляет команду маскировки текущим ключом, без новой ссылки. */
    private void sendMaskCommand() {
        if (groupChat) return;
        final String to = peerEmail;
        final String th = threadKey;
        final long acc = accountId;
        final Context app = getApplicationContext();
        if (to == null || to.trim().length() == 0) return;
        new Thread(() -> {
            try {
                Account a = db.account(acc);
                if (a != null) MaskCommand.send(app, db, a, th, to);
            } catch (Throwable e) {
                db.log(L.t("Маскировка"), L.t("Не удалось отправить команду маскировки: ") + e);
            }
        }).start();
    }

    private void showMyQr() {
        String email = myEmail();
        if (email.length() == 0) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            return;
        }
        String key = ensureKey();
        String[] mk = db.ensureMarkers(threadKey);
        Intent i = new Intent(this, QrActivity.class);
        i.putExtra("email", email);
        i.putExtra("key", key);
        i.putExtra("name", peerName);
        i.putExtra("mask", db.maskDict(threadKey));
        i.putExtra("seed", db.maskSeed(threadKey));
        if (mk != null) {
            i.putExtra("mb", mk[0]);
            i.putExtra("me", mk[1]);
        }
        startActivity(i);
    }

    private void shareInvite() {
        String email = myEmail();
        if (email.length() == 0) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            return;
        }
        String key = ensureKey();
        String[] mk = db.ensureMarkers(threadKey);
        int maskId = db.maskDict(threadKey);
        String maskSeed = db.maskSeed(threadKey);
        String link = mk == null ? E2E.inviteUri(email, key)
                : E2E.inviteUri(email, key, mk[0], mk[1]);
        if (maskId >= 1 && maskSeed != null) {
            link = E2E.inviteUri(email, key, mk == null ? null : mk[0],
                    mk == null ? null : mk[1], maskId, maskSeed);
        }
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

    private void pasteKey() {
        String fail = L.t("В буфере нет ссылки-приглашения или ключа");
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) {
                Toast.makeText(this, fail, Toast.LENGTH_SHORT).show();
                return;
            }
            String text = String.valueOf(cm.getPrimaryClip().getItemAt(0).coerceToText(this));
            if (!applyInviteText(text) && !applyRawKey(text)) {
                Toast.makeText(this, fail, Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, fail, Toast.LENGTH_SHORT).show();
        }
    }

    /** Принимает просто ключ шифрования (base64url), например скопированный с ПК. */
    private boolean applyRawKey(String raw) {
        String key = raw == null ? "" : raw.replaceAll("\\s+", "");
        if (!E2E.validKey(key)) return false;
        db.setChatKey(threadKey, key, true);
        db.ensureMarkers(threadKey);
        db.setAccepted(threadKey, true);
        AttachStore.repairNames(this, db, threadKey, key);
        db.retryDecrypt(threadKey, key);
        applyEncUi();
        load();
        Toast.makeText(this, L.t("Ключ принят — диалог зашифрован"), Toast.LENGTH_LONG).show();
        return true;
    }

    private void confirmResetKey() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Сбросить ключ шифрования?"))
                .setMessage(L.t("Старые зашифрованные письма без ключа не прочитать. Новый ключ придётся заново передать собеседнику."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Сбросить"), (d, w) -> {
                    db.clearChatKey(threadKey);
                    applyEncUi();
                    load();
                    Toast.makeText(this, L.t("Ключ сброшен"), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** Применяет текст ссылки-приглашения: сохраняет ключ и включает шифрование. */
    private boolean applyInviteText(String raw) {
        String[] inv = E2E.parseInvite(raw);
        if (inv == null) return false;
        final String email = inv[0];
        final String key = inv[1];
        String peer = email.trim().toLowerCase(Locale.ROOT);
        String thk = accountId + "|" + peer;
        if (thk.equals(threadKey) || peer.equals(peerEmail.toLowerCase(Locale.ROOT))) {
            db.setChatKey(threadKey, key, true);
            applyInviteMarkers(threadKey, inv);
            db.setAccepted(threadKey, true);
            AttachStore.repairNames(this, db, threadKey, key);
            db.retryDecrypt(threadKey, key);
            applyEncUi();
            load();
            Toast.makeText(this, L.t("Ключ принят — диалог зашифрован"), Toast.LENGTH_LONG).show();
            return true;
        }
        // Приглашение от другого контакта: открываем отдельный зашифрованный чат.
        long accId = accountId;
        if (db.account(accId) == null) {
            List<Account> all = db.accounts();
            if (all.isEmpty()) return false;
            accId = all.get(0).id;
        }
        String other = accId + "|" + peer;
        db.setChatKey(other, key, true);
        applyInviteMarkers(other, inv);
        db.setAccepted(other, true);
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("thread", other);
        i.putExtra("name", email);
        i.putExtra("email", email);
        i.putExtra("account", accId);
        startActivity(i);
        Toast.makeText(this, L.t("Ключ принят — диалог зашифрован"), Toast.LENGTH_LONG).show();
        return true;
    }

    /** Выгрузка переписки в .txt через системный выбор файла. */
    private void exportChat() {
        String safe = peerName.replaceAll("[^\\p{L}\\p{N}_-]+", "_");
        if (safe.length() == 0) safe = "chat";
        String name = safe + "-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                .format(new java.util.Date()) + ".txt";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения для сохранения файла"), Toast.LENGTH_SHORT).show();
        }
    }

    private String dumpThread() {
        StringBuilder sb = new StringBuilder();
        sb.append("DevMail — ").append(L.t("переписка с ")).append(peerName)
                .append(" <").append(peerEmail).append(">\n");
        sb.append(L.t("Выгружено: "))
                .append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                        .format(new java.util.Date())).append("\n\n");
        java.util.List<MailMessage> msgs = db.thread(threadKey);
        for (MailMessage m : msgs) {
            sb.append("=== ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",
                    java.util.Locale.US).format(new java.util.Date(m.date))).append("\n");
            String from = m.outgoing ? L.t("Я") : (m.peerName == null || m.peerName.length() == 0
                    ? peerName : m.peerName);
            sb.append(from).append(" <").append(m.outgoing ? "me" : peerEmail).append(">\n");
            if (m.quoteAuthor != null && m.quoteAuthor.length() > 0) {
                sb.append('>').append(m.quoteAuthor).append(": ")
                        .append(m.quoteText == null ? "" : m.quoteText).append('\n');
            }
            sb.append('\n').append(m.body == null ? "" : m.body).append("\n");
            java.util.List<AttachmentInfo> atts = db.attachments(m.id);
            if (atts != null && !atts.isEmpty()) {
                sb.append(L.t("Вложения: "));
                for (int k = 0; k < atts.size(); k++) {
                    if (k > 0) sb.append(", ");
                    sb.append(atts.get(k).name);
                }
                sb.append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private void renameChat() {
        final EditText e = new EditText(this);
        String alias = db.chatName(threadKey);
        e.setText(groupChat ? peerName : (alias == null ? peerName : alias));
        e.setSelection(e.getText().length());
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        e.setPadding(pad, pad, pad, pad);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(L.t("Название чата"))
                .setMessage(L.t(groupChat
                        ? "Новое название увидят все участники чата."
                        : "Меняется только на этом телефоне, письма и адрес не затрагиваются."))
                .setView(e)
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Сохранить"), (d, w) -> {
                    String title = e.getText().toString().trim();
                    if (title.length() == 0) {
                        Toast.makeText(this, L.t("Введите название чата"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (groupChat) {
                        db.renameGroup(threadKey, title);
                        MailGroup g = db.group(threadKey);
                        if (g != null) {
                            Account a = db.account(g.accountId);
                            List<GroupChat.Event> events = new ArrayList<GroupChat.Event>();
                            events.add(GroupChat.Event.rename(title));
                            new Thread(() -> GroupChat.sendMembership(
                                    ChatActivity.this, db, a, g,
                                    false, false, false, false, false, events)).start();
                        }
                        applyPeerName();
                    } else {
                        db.setChatName(threadKey, title);
                        applyPeerName();
                    }
                });
        if (!groupChat) {
            b.setNeutralButton(L.t("Сбросить"), (d, w) -> {
                db.setChatName(threadKey, null);
                applyPeerName();
            });
        }
        b.show();
    }

    private void applyPeerName() {
        if (groupChat) {
            group = db.group(threadKey);
            if (group != null && group.name != null && group.name.trim().length() > 0) {
                originalName = group.name;
                peerName = group.name;
            }
        }
        String alias = db.chatName(threadKey);
        if (alias == null || alias.trim().length() == 0) {
            peerName = originalName == null || originalName.trim().length() == 0 ? peerEmail : originalName;
        } else if (!groupChat) {
            peerName = alias;
        }
        peerNameView.setText(peerName + (encOn() ? " 🔒" : ""));
        avatarView.setText(groupChat ? "👥" : Ui.initials(peerName, peerEmail));
        TextView sub = (TextView) findViewById(R.id.peerEmail);
        if (sub != null) sub.setText(groupChat ? groupSubtitle() : peerEmail);
    }

    private String groupSubtitle() {
        int n = db.groupMemberCount(threadKey);
        return L.t("Участников: ") + n;
    }

    private void pickBg() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, L.t("Фон чата")), REQ_BG);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    /** Открывает редактор фона чата: рамка сразу под пропорции экрана. */
    private void startBgEditor(Uri uri) {
        Intent ed = new Intent(this, BgEditorActivity.class);
        ed.setData(uri);
        ed.putExtra(BgEditorActivity.EXTRA_OUT, bgFile().getAbsolutePath());
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        ed.putExtra(BgEditorActivity.EXTRA_ASPECT,
                dm.widthPixels / (float) Math.max(1, dm.heightPixels));
        startActivityForResult(ed, REQ_BG_EDIT);
    }

    private File bgFile() {
        return GroupChat.bgFile(this, threadKey);
    }

    private void clearBg() {
        GroupChat.clearBackground(this, db, threadKey);
        applyChatBg();
        Toast.makeText(this, L.t("Фон убран"), Toast.LENGTH_SHORT).show();
        if (groupChat) {
            final MailGroup g = db.group(threadKey);
            final Account a = db.account(accountId);
            if (g != null && a != null) {
                List<GroupChat.Event> events = new ArrayList<GroupChat.Event>();
                events.add(GroupChat.Event.of("groupbg_clear"));
                new Thread(() -> GroupChat.sendAppearance(ChatActivity.this, db, a, g,
                        false, false, false, true, events)).start();
            }
        }
    }

    private void applyChatBg() {
        if (list == null) return;
        String path = db.chatBg(threadKey);
        if (path == null || !new File(path).exists()) {
            list.setBackground(null);
            return;
        }
        try {
            Bitmap bmp = decodeCrop(path,
                    getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            if (bmp == null) {
                list.setBackground(null);
                return;
            }
            Drawable photo = new BitmapDrawable(getResources(), bmp);
            GradientDrawable scrim = new GradientDrawable();
            scrim.setColor(0x33000000);
            list.setBackground(new LayerDrawable(new Drawable[]{photo, scrim}));
        } catch (Throwable ignored) {
            list.setBackground(null);
        }
    }

    private static Bitmap decodeCrop(String path, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        Bitmap src = BitmapFactory.decodeFile(path, o);
        if (src == null) return null;
        float scale = Math.max((float) w / src.getWidth(), (float) h / src.getHeight());
        int nw = Math.max(w, Math.round(src.getWidth() * scale));
        int nh = Math.max(h, Math.round(src.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
        if (scaled != src) src.recycle();
        int left = Math.max(0, (nw - w) / 2);
        int top = Math.max(0, (nh - h) / 2);
        return Bitmap.createBitmap(scaled, left, top, Math.min(w, nw), Math.min(h, nh));
    }

    @Override
    protected void onStart() {
        super.onStart();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (videoRecorder != null) {
            videoRecorder.cancel();
            videoRecorder = null;
            holdRecording = false;
            showRecordingIcon(false);
        }
    }

    private void onLiveMail() {
        if (!isFinishing()) {
            LiveSync.hurry(this, accountId);
            load();
            applyChatBg();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Если чат удалили (например, вышли из группы), не показываем его снова.
        if (groupChat && db.group(threadKey) == null) {
            finish();
            return;
        }
        LiveSync.setListener(this::onLiveMail);
        // Открытый диалог — активная переписка: минуту проверяем этот ящик чаще.
        LiveSync.hurry(this, accountId);
        LiveSync.poke();
        load();
        applyChatBg();
        applyAvatar();
        if (groupChat) applyPeerName();
    }

    /** Аватарка контакта (если задана вручную) поверх кружка с инициалами. */
    private void applyAvatar() {
        if (avatarImg == null) return;
        String key = peerEmail;
        if (groupChat) {
            group = db.group(threadKey);
            if (group == null) {
                avatarImg.setImageDrawable(null);
                avatarImg.setVisibility(View.GONE);
                return;
            }
            key = GroupChat.avatarKey(group.groupId);
        }
        Bitmap bm = Avatars.load(this, key, Ui.dp(this, 40));
        if (bm != null) {
            avatarImg.setImageBitmap(bm);
            avatarImg.setVisibility(View.VISIBLE);
        } else {
            avatarImg.setImageDrawable(null);
            avatarImg.setVisibility(View.GONE);
        }
    }

    /** Карточка собеседника: фото, имя, адрес и быстрые действия. */
    private void showContactCard() {
        if (debugChat) return;
        if (groupChat) {
            Intent gi = new Intent(this, GroupInfoActivity.class);
            gi.putExtra("thread", threadKey);
            startActivity(gi);
            return;
        }
        if (peerEmail.length() == 0) {
            new AlertDialog.Builder(this)
                    .setTitle(peerName)
                    .setMessage(L.t("У этого письма нет адреса отправителя — ответить нельзя. Подробности в журнале отладки."))
                    .setPositiveButton(L.t("Закрыть"), null)
                    .show();
            return;
        }
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 22);
        col.setPadding(pad, Ui.dp(this, 6), pad, pad);

        final int photoSize = Ui.dp(this, 96);
        final ImageView photo = new ImageView(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(photoSize, photoSize);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        photo.setLayoutParams(plp);
        Bitmap bm = Avatars.load(this, peerEmail, photoSize);
        if (bm != null) {
            photo.setImageBitmap(bm);
        } else {
            photo.setImageBitmap(Ui.letterBitmap(Ui.initials(peerName, peerEmail),
                    Ui.avatarColor(peerEmail), photoSize));
        }
        photo.setOnClickListener(v -> pickAvatar());
        col.addView(photo);

        TextView hint = new TextView(this);
        hint.setText(L.t("Нажмите на фото, чтобы сменить"));
        hint.setTextSize(11);
        hint.setGravity(Gravity.CENTER);
        hint.setTextColor(Ui.attr(this, R.attr.c_text2));
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(hint);

        TextView nameView = new TextView(this);
        nameView.setText(peerName);
        nameView.setTextSize(20);
        nameView.setTypeface(null, android.graphics.Typeface.BOLD);
        nameView.setGravity(Gravity.CENTER);
        nameView.setTextColor(Ui.attr(this, R.attr.c_text));
        nameView.setPadding(0, Ui.dp(this, 12), 0, 0);
        col.addView(nameView);

        TextView emailView = new TextView(this);
        emailView.setText(peerEmail);
        emailView.setTextSize(13);
        emailView.setGravity(Gravity.CENTER);
        emailView.setTextColor(Ui.attr(this, R.attr.c_text2));
        emailView.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        col.addView(emailView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        TextView write = cardButton(L.t("Написать"), true);
        write.setOnClickListener(v -> {
            Intent i = new Intent(this, ComposeActivity.class);
            i.putExtra("to", peerEmail);
            startActivity(i);
        });
        TextView copy = cardButton(L.t("Копировать адрес"), false);
        copy.setOnClickListener(v -> {
            Ui.copy(this, peerEmail);
            Toast.makeText(this, L.t("Адрес скопирован"), Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(write, blp);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        blp2.leftMargin = Ui.dp(this, 8);
        row.addView(copy, blp2);
        col.addView(row);

        if (Avatars.has(this, peerEmail)) {
            TextView remove = cardButton(L.t("Удалить фото"), false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 8);
            remove.setLayoutParams(rlp);
            remove.setOnClickListener(v -> {
                Avatars.remove(this, peerEmail);
                applyAvatar();
                Toast.makeText(this, L.t("Фото удалено"), Toast.LENGTH_SHORT).show();
                reopenContactCard();
            });
            col.addView(remove);
        }

        contactDialog = new AlertDialog.Builder(this)
                .setView(col)
                .setPositiveButton(L.t("Закрыть"), null)
                .show();
    }

    private void reopenContactCard() {
        if (contactDialog != null) {
            contactDialog.dismiss();
            contactDialog = null;
        }
        showContactCard();
    }

    private TextView cardButton(String text, boolean accent) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12));
        b.setBackgroundResource(accent ? R.drawable.btn_accent : R.drawable.icon_btn_bg);
        b.setTextColor(accent ? Ui.attr(this, R.attr.c_on_accent)
                : Ui.attr(this, R.attr.c_text));
        return b;
    }

    private void pickAvatar() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_AVATAR);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось открыть галерею"), Toast.LENGTH_SHORT).show();
        }
    }

    private void copyAll() {
        String text = adapter.dumpText();
        if (text.length() == 0) {
            Toast.makeText(this, L.t("Журнал пуст"), Toast.LENGTH_SHORT).show();
            return;
        }
        Ui.copy(this, text);
    }

    private void confirmClearLog() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Очистить журнал?"))
                .setMessage(L.t("Удалить все записи отладки. Письма в почте не затрагиваются."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Очистить"), (d, w) -> {
                    db.clearDebug();
                    load();
                })
                .show();
    }

    private Map<String, String> reactionNameMap() {
        Map<String, String> names = new HashMap<String, String>();
        Account acc = db.account(accountId);
        String selfName = acc == null ? "" : acc.label;
        if (group != null) {
            for (MailGroup.Member mem : db.groupMembers(threadKey)) {
                if (mem == null || mem.email == null || mem.email.trim().length() == 0) continue;
                String nm = mem.name == null ? "" : mem.name.trim();
                names.put(mem.email.trim().toLowerCase(Locale.ROOT),
                        nm.length() > 0 ? nm : mem.email.trim());
                if (acc != null && mem.email.trim().equalsIgnoreCase(acc.email)) selfName = nm;
            }
        }
        if (acc != null && acc.email != null && acc.email.trim().length() > 0) {
            names.put(acc.email.trim().toLowerCase(Locale.ROOT),
                    selfName == null ? "" : selfName.trim());
        }
        if (!groupChat && peerEmail != null && peerEmail.trim().length() > 0) {
            names.put(peerEmail.trim().toLowerCase(Locale.ROOT),
                    peerName == null ? peerEmail.trim() : peerName.trim());
        }
        return names;
    }

    private void load() {
        if (searching && chatSearchInput != null
                && chatSearchInput.getText().toString().trim().length() > 0) {
            renderSearch();
            return;
        }
        renderThread();
    }

    private void renderThread() {
        if (groupChat) applyPeerName();
        applyAvatar();
        List<MailMessage> msgs = db.thread(threadKey);
        if (chatEmpty != null) chatEmpty.setVisibility(msgs.isEmpty() ? View.VISIBLE : View.GONE);
        Map<Long, List<AttachmentInfo>> map = new HashMap<Long, List<AttachmentInfo>>();
        for (MailMessage m : msgs) {
            if (m.hasAttach) map.put(m.id, db.attachments(m.id));
        }
        final int anchorFirst = list.getFirstVisiblePosition();
        final int anchorTop = list.getChildAt(0) == null ? 0 : list.getChildAt(0).getTop();
        final boolean atBottom = isAtBottom();
        final boolean first = !initialScrollDone;
        adapter.setSearchNeedle(searchWord);
        adapter.setHighlight(0);
        adapter.setReadMark(readMark);
        adapter.setReactions(db.reactions(threadKey));
        adapter.setReactionNames(reactionNameMap());
        adapter.setMessages(msgs, map, newMark);
        list.post(new Runnable() {
            @Override
            public void run() {
                if (pendingJump > 0) {
                    int pos = adapter.positionOfMessage(pendingJump);
                    pendingJump = 0;
                    initialScrollDone = true;
                    if (pos >= 0) {
                        jumpTo(pos, Ui.dp(ChatActivity.this, 70));
                        updateScrollUi();
                        return;
                    }
                }
                if (first) {
                    initialScrollDone = true;
                    skipMark = true;
                    int div = adapter.newDividerPos();
                    if (div >= 0) {
                        holdSeen = true;
                        jumpTo(div, Ui.dp(ChatActivity.this, 10));
                        updateScrollUi();
                        skipMark = false;
                        return;
                    }
                    long[] saved = readScroll();
                    if (saved != null) {
                        int pos = adapter.positionOfMessage(saved[0]);
                        if (pos >= 0) {
                            jumpTo(pos, (int) saved[1]);
                            updateScrollUi();
                            skipMark = false;
                            return;
                        }
                    }
                    scrollToBottom();
                    updateScrollUi();
                    skipMark = false;
                    return;
                } else if (atBottom || pendingBottom) {
                    pendingBottom = false;
                    scrollToBottom();
                } else if (anchorFirst >= 0 && anchorFirst < adapter.getCount()) {
                    list.setSelectionFromTop(anchorFirst, anchorTop);
                }
                updateScrollUi();
            }
        });
    }

    /** Прыжок к строке списка; если позиционирование не сработало — хотя бы выделяем её. */
    private void jumpTo(final int pos, final int offset) {
        if (pos < 0) return;
        list.setSelectionFromTop(pos, offset);
        list.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (pos < list.getFirstVisiblePosition() || pos > list.getLastVisiblePosition()) {
                    list.setSelection(pos);
                }
            }
        }, 100);
    }

    /** Плавающая дата и кнопка «вниз» со счётчиком. */
    private void updateScrollUi() {
        if (adapter == null) return;
        if (adapter.getCount() == 0) {
            animateFloat(false);
            setDownVisible(false);
            return;
        }
        int firstPos = Math.max(0, list.getFirstVisiblePosition());
        long ts = adapter.dateAt(firstPos);
        if (ts <= 0) ts = adapter.dateAt(firstPos + 1);
        if (ts > 0) floatDateText.setText(Ui.dayLabel(ts));
        int last = list.getLastVisiblePosition();
        if (last >= adapter.getCount() - 1) markSeenAtBottom();
        int unread = adapter.unreadAfter(last, readMark);
        btnDownCount.setText(unread > 99 ? "99+" : String.valueOf(unread));
        btnDownCount.setVisibility(unread > 0 ? View.VISIBLE : View.GONE);
        updateUnreadBar(last);
        setDownVisible(adapter.hasMessagesAfter(last));
    }

    /**
     * Пользователь дошёл до последнего письма: только теперь чат считается прочитанным.
     * Раньше отметка ставилась сразу при открытии, из-за этого счётчик непрочитанных
     * внизу всегда показывал 0.
     */
    private void markSeenAtBottom() {
        markSeenAtBottom(false);
    }

    private void markSeenAtBottom(boolean force) {
        if (skipMark) return;
        if (holdSeen && !force) return;
        if (adapter == null || adapter.getCount() == 0) return;
        if (list.getLastVisiblePosition() < adapter.getCount() - 1) return;
        long max = adapter.maxId();
        if (max <= 0) return;
        Notifier.cancelThread(this, threadKey);
        if (readMark >= max) return;
        readMark = max;
        adapter.setReadMark(readMark);
        db.markThreadSeen(threadKey);
        MailService.sendPendingReadReceipts(this, db, accountId, threadKey);
        adapter.notifyDataSetChanged();
        // Разделитель «Непрочитанные» не убираем: он остаётся меткой до конца
        // просмотра чата, как в Telegram. При следующем открытии его уже не будет.
    }

    /** Плашка «Непрочитанные сообщения» над списком: видна, пока разделитель ниже экрана. */
    private void updateUnreadBar(int lastVisible) {
        if (unreadBar == null) return;
        int div = adapter.newDividerPos();
        boolean show = div >= 0 && div > lastVisible && adapter.getCount() > 0;
        unreadBar.setVisibility(show ? View.VISIBLE : View.GONE);
        // Плавающая дата не должна наезжать на плашку «Непрочитанные сообщения».
        if (floatDate != null) {
            ViewGroup.LayoutParams lp = floatDate.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                int want = show ? Ui.dp(this, 52) : Ui.dp(this, 8);
                if (mlp.topMargin != want) {
                    mlp.topMargin = want;
                    floatDate.setLayoutParams(mlp);
                }
            }
        }
    }

    private void setDownVisible(boolean show) {
        if (show) {
            if (btnDown.getVisibility() != View.VISIBLE) {
                btnDown.setVisibility(View.VISIBLE);
                btnDown.animate().alpha(1f).translationY(0).setDuration(150).start();
            }
        } else if (btnDown.getVisibility() == View.VISIBLE) {
            btnDown.animate().alpha(0f).translationY(Ui.dp(this, 12)).setDuration(120)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            btnDown.setVisibility(View.INVISIBLE);
                        }
                    }).start();
        }
    }

    private final Runnable autoHideFloat = new Runnable() {
        @Override
        public void run() {
            animateFloat(false);
        }
    };

    private void animateFloat(boolean show) {
        if (floatShown == show) return;
        floatShown = show;
        floatDate.setEnabled(show);
        floatDate.animate().alpha(show ? 1f : 0f)
                .translationY(show ? 0 : -Ui.dp(this, 6)).setDuration(150).start();
    }

    /** Стрелка вниз: к первому непрочитанному, а если новых нет — в конец переписки. */
    private void scrollDownAction() {
        long now = SystemClock.uptimeMillis();
        // Двойной тап: первый подводит к первому непрочитанному, второй — в конец.
        // Проверяем и позицию: если список всё ещё у разделителя, повторное
        // нажатие должно вести вниз даже спустя пару секунд.
        int firstVisible = list.getFirstVisiblePosition();
        boolean stillAtUnread = unreadJumpPos >= 0
                && Math.abs(firstVisible - unreadJumpPos) <= 2;
        if (unreadJumpPos >= 0 && (stillAtUnread
                || (unreadJumpAt > 0 && now - unreadJumpAt < 2500))) {
            unreadJumpAt = 0;
            unreadJumpPos = -1;
            scrollToBottomAnimated();
            updateScrollUi();
            return;
        }
        int target = -1;
        int offset = Ui.dp(this, 10);
        if (adapter != null) {
            int div = adapter.newDividerPos();
            if (div >= 0) {
                target = div;
            } else {
                // Разделитель могли уже убрать (данные перечитались) — всё равно ищем
                // первое непрочитанное входящее по отметке прочтения.
                long firstUnread = adapter.firstUnreadId(readMark);
                if (firstUnread > 0) {
                    int pos = adapter.positionOfMessage(firstUnread);
                    if (pos >= 0) {
                        target = pos;
                        offset = Ui.dp(this, 70);
                    }
                }
            }
        }
        if (target >= 0) {
            jumpTo(target, offset);
            unreadJumpAt = now;
            unreadJumpPos = target;
            updateScrollUi();
            return;
        }
        unreadJumpAt = 0;
        unreadJumpPos = -1;
        scrollToBottom();
    }

    private void scrollToBottom() {
        scrollToBottom(false);
    }

    private void scrollToBottomAnimated() {
        scrollToBottom(true);
    }

    /**
     * Прокрутка в самый конец: setSelection ставит последнее сообщение к верхней
     * границе, поэтому дополнительно доводим его низ до низа списка.
     */
    private void scrollToBottom(final boolean animate) {
        if (adapter == null || adapter.getCount() == 0) return;
        final int last = adapter.getCount() - 1;
        if (animate) {
            // Без мгновенного setSelection: список плавно доезжает до последнего
            // сообщения, а correction ниже доводит его низ до низа экрана.
            list.smoothScrollToPosition(last);
        } else {
            list.setSelection(last);
        }
        correctBottom(last, animate, 0);
        setDownVisible(false);
    }

    private void correctBottom(final int last, final boolean animate, final int attempt) {
        Runnable r = new Runnable() {
            @Override
            public void run() {
                if (adapter == null || adapter.getCount() != last + 1) return;
                int n = list.getChildCount();
                if (n == 0 || list.getLastVisiblePosition() < last) {
                    if (attempt < 10) list.postDelayed(() -> correctBottom(last, animate, attempt + 1), 60);
                    return;
                }
                View v = list.getChildAt(n - 1);
                if (v == null) return;
                int delta = v.getBottom() - (list.getHeight() - list.getPaddingBottom());
                if (delta <= 0) return;
                if (animate) list.smoothScrollBy(delta, 180);
                else list.scrollListBy(delta);
            }
        };
        if (animate && attempt == 0) list.postDelayed(r, 310);
        else list.post(r);
    }

    private boolean isAtBottom() {
        if (adapter == null || adapter.getCount() == 0) return true;
        int last = list.getLastVisiblePosition();
        if (last < adapter.getCount() - 1) return false;
        View v = list.getChildAt(list.getChildCount() - 1);
        return v == null || v.getBottom() <= list.getHeight() + Ui.dp(this, 8);
    }

    /** Тап по плавающей дате — календарь и переход к нужному дню. */
    private void showDatePicker() {
        long ts = adapter.dateAt(list.getFirstVisiblePosition());
        if (ts <= 0) ts = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        DatePickerDialog d = new DatePickerDialog(this, (view, year, month, day) -> {
            Calendar t = Calendar.getInstance();
            t.set(year, month, day, 0, 0, 0);
            t.set(Calendar.MILLISECOND, 0);
            int pos = adapter.positionForDay(t.getTimeInMillis());
            if (pos >= 0) {
                jumpTo(pos, Ui.dp(this, 8));
            } else {
                Toast.makeText(this, L.t("Нет сообщений после этой даты"), Toast.LENGTH_SHORT).show();
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        d.setTitle(L.t("Перейти к дате"));
        d.show();
    }

    private long[] readScroll() {
        try {
            String s = getSharedPreferences("ui", MODE_PRIVATE).getString("scroll_" + threadKey, null);
            if (s == null) return null;
            int c = s.indexOf(',');
            if (c <= 0) return null;
            return new long[]{Long.parseLong(s.substring(0, c)), Long.parseLong(s.substring(c + 1))};
        } catch (Throwable e) {
            return null;
        }
    }

    private void saveScroll() {
        try {
            SharedPreferences p = getSharedPreferences("ui", MODE_PRIVATE);
            if (searching || adapter.getCount() == 0 || isAtBottom()) {
                p.edit().remove("scroll_" + threadKey).apply();
                return;
            }
            MailMessage m = adapter.messageNear(list.getFirstVisiblePosition());
            if (m == null) return;
            int top = list.getChildAt(0) == null ? 0 : list.getChildAt(0).getTop();
            p.edit().putString("scroll_" + threadKey, m.id + "," + top).apply();
        } catch (Throwable ignored) {
        }
    }

    /** Поиск по переписке: список сужается до совпадений, ↑/↓ переключают их. */
    private void toggleChatSearch() {
        if (searching) {
            closeSearch();
            return;
        }
        searching = true;
        chatSearchBar.setVisibility(View.VISIBLE);
        chatSearchInput.setText("");
        chatSearchCount.setText("");
        chatSearchInput.requestFocus();
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(chatSearchInput, 0);
    }

    @Override
    public void onBackPressed() {
        if (searching) {
            closeSearch();
            return;
        }
        super.onBackPressed();
    }

    private void closeSearch() {
        searching = false;
        chatSearchBar.setVisibility(View.GONE);
        chatSearchInput.setText("");
        chatSearchCount.setText("");
        searchMatches = null;
        searchIdx = -1;
        adapter.setSearchNeedle("");
        adapter.setHighlight(0);
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(chatSearchInput.getWindowToken(), 0);
        load();
    }

    private boolean hasText(String s, String needle) {
        if (s == null) return false;
        String text = s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return text.contains(needle);
    }

    private void renderSearch() {
        String q = chatSearchInput.getText().toString().trim();
        if (q.length() == 0) {
            load();
            return;
        }
        String needle = q.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        List<MailMessage> all = db.thread(threadKey);
        List<MailMessage> hits = new ArrayList<MailMessage>();
        for (MailMessage m : all) {
            if (hits.size() >= 300) break;
            if (hasText(m.body, needle) || hasText(m.snippet, needle)
                    || hasText(m.quoteText, needle)) {
                hits.add(m);
            }
        }
        int before = searchMatches == null ? -1 : searchMatches.size();
        searchMatches = hits;
        if (searchIdx >= hits.size() - 1 || before != hits.size()) {
            searchIdx = hits.isEmpty() ? -1 : hits.size() - 1;
        }
        Map<Long, List<AttachmentInfo>> map = new HashMap<Long, List<AttachmentInfo>>();
        for (MailMessage m : hits) {
            if (m.hasAttach) map.put(m.id, db.attachments(m.id));
        }
        adapter.setSearchNeedle(needle);
        if (chatEmpty != null) chatEmpty.setVisibility(View.GONE);
        // В результатах поиска разделитель «Непрочитанные» не нужен.
        adapter.setMessages(hits, map, -1);
        chatSearchCount.setText(hits.isEmpty() ? "0/0" : (searchIdx + 1) + "/" + hits.size());
        if (searchIdx >= 0) {
            MailMessage m = hits.get(searchIdx);
            adapter.setHighlight(m.id);
            int pos = adapter.positionOfMessage(m.id);
            if (pos >= 0) jumpTo(pos, Ui.dp(this, 70));
        }
    }

    private void stepMatch(int dir) {
        if (searchMatches == null || searchMatches.isEmpty()) return;
        searchIdx = (searchIdx + dir + searchMatches.size()) % searchMatches.size();
        MailMessage m = searchMatches.get(searchIdx);
        adapter.setHighlight(m.id);
        chatSearchCount.setText((searchIdx + 1) + "/" + searchMatches.size());
        int pos = adapter.positionOfMessage(m.id);
        if (pos >= 0) jumpTo(pos, Ui.dp(this, 70));
    }

    /** Вложения одного сообщения: список и «Сохранить все». */
    private void showMessageAttachments(final MailMessage m) {
        final List<AttachmentInfo> atts = db.attachments(m.id);
        if (atts.isEmpty()) return;
        final String[] names = new String[atts.size()];
        for (int i = 0; i < atts.size(); i++) {
            AttachmentInfo a = atts.get(i);
            names[i] = a.name + (a.prettySize().length() > 0 ? "  (" + a.prettySize() + ")" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Вложения") + " · " + atts.size())
                .setItems(names, (d, which) -> showSaveShare(m, atts.get(which)))
                .setPositiveButton(L.t("Сохранить все"), (d, w) -> {
                    List<MailMessage> owners = new ArrayList<MailMessage>();
                    for (int i = 0; i < atts.size(); i++) owners.add(m);
                    saveAllFiles(owners, atts);
                })
                .setNegativeButton(L.t("Закрыть"), null)
                .show();
    }

    /** Сохранить или поделиться одним вложением из меню сообщения. */
    private void showSaveShare(final MailMessage msg, final AttachmentInfo a) {
        new AlertDialog.Builder(this)
                .setTitle(a.name)
                .setItems(new String[]{L.t("Сохранить на устройстве"), L.t("Поделиться")},
                        (d, w) -> {
                            if (w == 0) saveOneFile(msg, a);
                            else shareOneFile(msg, a);
                        })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Тап по вложению: если ещё не скачано — достаём из письма, потом открываем. */
    private void onAttachmentTap(final MailMessage msg, final AttachmentInfo att) {
        if (att.downloaded()) {
            openDownloaded(msg, att);
            return;
        }
        Toast.makeText(this, L.t("Загрузка вложения…"), Toast.LENGTH_SHORT).show();
        if (adapter != null) adapter.startDownload(att.id);
        new Thread(() -> {
            try {
                AttachStore.fetch(ChatActivity.this, db, msg, att, percent ->
                        ui.post(() -> {
                            if (adapter != null) adapter.updateDownload(att.id, percent);
                        }));
                ui.post(() -> {
                    if (adapter != null) adapter.finishDownload(att.id);
                    load();
                    if (att.isGif()) {
                        Toast.makeText(ChatActivity.this,
                                L.t("GIF играет в чате — нажмите Play"),
                                Toast.LENGTH_SHORT).show();
                    } else if (att.isVideoCircle()) {
                        Toast.makeText(ChatActivity.this,
                                L.t("Видеокружок играет в чате — нажмите Play"),
                                Toast.LENGTH_SHORT).show();
                    } else if (att.isVideo()) {
                        openVideo(msg, att);
                    } else {
                        openDownloaded(msg, att);
                    }
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (adapter != null) adapter.finishDownload(att.id);
                    Toast.makeText(ChatActivity.this,
                            L.t("Не удалось открыть: ") + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void openDownloaded(MailMessage msg, AttachmentInfo att) {
        if (att.path == null || !new File(att.path).exists()) return;
        if (att.isGif() || att.isVideoCircle()) {
            // GIF и кружок остаются в пузыре — как и раньше.
            load();
            Toast.makeText(this, L.t(att.isGif()
                            ? "GIF играет в чате — нажмите Play"
                            : "Видеокружок играет в чате — нажмите Play"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (att.isVideo()) {
            openVideo(msg, att);
            return;
        }
        if (att.isImage()) {
            // Все уже скачанные картинки этого письма — для листания свайпами.
            ArrayList<String> paths = new ArrayList<String>();
            ArrayList<String> names = new ArrayList<String>();
            int index = 0;
            if (msg != null) {
                for (AttachmentInfo a : db.attachments(msg.id)) {
                    if (!a.isImage() || !a.downloaded()) continue;
                    if (a.id == att.id) index = paths.size();
                    paths.add(a.path);
                    names.add(a.name == null ? "" : a.name);
                }
            }
            if (paths.isEmpty()) {
                paths.add(att.path);
                names.add(att.name == null ? "" : att.name);
            }
            Intent i = new Intent(this, PhotoActivity.class);
            i.putStringArrayListExtra(PhotoActivity.EXTRA_PATHS, paths);
            i.putStringArrayListExtra(PhotoActivity.EXTRA_NAMES, names);
            i.putExtra(PhotoActivity.EXTRA_INDEX, index);
            i.putExtra(PhotoActivity.EXTRA_PEER, peerEmail);
            try {
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, L.t("Не удалось открыть: ") + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        openFile(new File(att.path), att.mime);
    }

    /** Полноэкранный плеер со свайпом по всем обычным видео этого письма. */
    private void openVideo(MailMessage msg, AttachmentInfo att) {
        if (att == null || att.path == null || !new File(att.path).exists()) return;
        ArrayList<String> paths = new ArrayList<String>();
        ArrayList<String> names = new ArrayList<String>();
        int index = -1;
        if (msg != null) {
            for (AttachmentInfo a : db.attachments(msg.id)) {
                if (!a.isVideo() || a.isVideoCircle() || !a.downloaded()) continue;
                if (a.id == att.id || (a.path != null && a.path.equals(att.path))) {
                    index = paths.size();
                }
                paths.add(a.path);
                names.add(a.name == null ? "" : a.name);
            }
        }
        if (paths.isEmpty()) {
            paths.add(att.path);
            names.add(att.name == null ? "" : att.name);
            index = 0;
        } else if (index < 0) {
            // Текущее видео почему-то не попало в список — ставим его первым.
            paths.add(0, att.path);
            names.add(0, att.name == null ? "" : att.name);
            index = 0;
        }
        Intent i = new Intent(this, VideoActivity.class);
        i.putStringArrayListExtra(VideoActivity.EXTRA_PATHS, paths);
        i.putStringArrayListExtra(VideoActivity.EXTRA_NAMES, names);
        i.putExtra(VideoActivity.EXTRA_INDEX, index);
        i.putExtra(VideoActivity.EXTRA_PEER, peerEmail);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось открыть: ") + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private Uri uriFor(File f) {
        try {
            File attDir = new File(getFilesDir(), "att");
            File parent = f.getParentFile();
            if (parent != null && parent.getAbsolutePath().equals(attDir.getAbsolutePath())) {
                return Uri.parse("content://" + AttachProvider.AUTHORITY + "/att/"
                        + Uri.encode(f.getName()));
            }
        } catch (Exception ignored) {
        }
        return Uri.parse("content://" + AttachProvider.AUTHORITY + "/out/" + Uri.encode(f.getName()));
    }

    private void openFile(File f, String mime) {
        String type = mime == null ? null : mime.split(";")[0].trim();
        if (type == null || type.indexOf('/') < 0) {
            String ext = f.getName();
            int dot = ext.lastIndexOf('.');
            ext = dot > 0 ? ext.substring(dot + 1) : "";
            type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase());
        }
        if (type == null) type = "*/*";
        Uri uri = uriFor(f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, type);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, L.t("Открыть с помощью")));
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения для этого файла"), Toast.LENGTH_SHORT).show();
        }
    }

    /** Метки из ссылки-приглашения; старое приглашение без них — диалог в старом формате. */
    private void applyInviteMarkers(String thk, String[] inv) {
        if (inv != null && inv.length > 3 && inv[2] != null && inv[3] != null) {
            db.setChatMarkers(thk, inv[2], inv[3]);
        } else {
            db.setChatMarkers(thk, null, null);
        }
        // Набор слов и seed маскировки приходят в той же ссылке. Старое
        // приглашение без них выключает маскировку: иначе свой словарь
        // не совпадёт с чужим и письма будут выглядеть мусором.
        int mask = 0;
        String seed = null;
        if (inv != null && inv.length > 5 && inv[4] != null) {
            try {
                mask = Integer.parseInt(inv[4].trim());
            } catch (Exception ignored) {
            }
            seed = inv[5];
        }
        db.setMask(thk, mask, seed);
    }

    // ---------- файлы диалога: сохранить в Downloads и поделиться ----------

    private void showFileActions(final MailMessage msg, final AttachmentInfo a) {
        final String[] items = {L.t("Открыть"), L.t("Сохранить на устройстве"),
                L.t("Поделиться")};
        new AlertDialog.Builder(this)
                .setTitle(a.name)
                .setItems(items, (d, w) -> {
                    if (w == 0) onAttachmentTap(msg, a);
                    else if (w == 1) saveOneFile(msg, a);
                    else shareOneFile(msg, a);
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Разрешение на запись в память нужно только на Android 8–9. */
    private void ensureStorage(final Runnable action) {
        if (!DownloadSaver.needsStoragePermission()
                || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED) {
            action.run();
            return;
        }
        pendingStorageAction = action;
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
    }

    /** Файл на диске: при необходимости догружаем и расшифровываем. */
    private File fileOnDisk(MailMessage msg, AttachmentInfo a) throws Exception {
        if (a.path != null) {
            File have = new File(a.path);
            if (have.isFile() && have.length() > 0) return have;
        }
        AttachStore.fetch(this, db, msg, a);
        if (a.path == null || !new File(a.path).isFile()) {
            throw new Exception(L.t("файл не найден"));
        }
        return new File(a.path);
    }

    private void saveAllFiles(final List<MailMessage> owners, final List<AttachmentInfo> files) {
        ensureStorage(() -> {
            Toast.makeText(this, L.t("Сохраняю файлы…"), Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                int ok = 0;
                String lastErr = null;
                for (int i = 0; i < files.size(); i++) {
                    try {
                        File f = fileOnDisk(owners.get(i), files.get(i));
                        DownloadSaver.save(ChatActivity.this, peerEmail, f, files.get(i).name);
                        ok++;
                    } catch (Exception e) {
                        lastErr = e.getMessage();
                    }
                }
                final int done = ok;
                final String err = lastErr;
                ui.post(() -> {
                    if (done > 0) {
                        Toast.makeText(ChatActivity.this, L.t("Сохранено файлов: ") + done
                                + "\n" + DownloadSaver.displayFolder(peerEmail) + "/",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(ChatActivity.this, L.t("Не удалось сохранить: ")
                                + (err == null ? "" : err), Toast.LENGTH_LONG).show();
                    }
                    load();
                });
            }).start();
        });
    }

    private void saveOneFile(final MailMessage msg, final AttachmentInfo a) {
        ensureStorage(() -> new Thread(() -> {
            String path = null;
            String err = null;
            try {
                File f = fileOnDisk(msg, a);
                path = DownloadSaver.save(ChatActivity.this, peerEmail, f, a.name);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String okPath = path;
            final String bad = err;
            ui.post(() -> {
                load();
                if (okPath != null) {
                    Toast.makeText(ChatActivity.this, L.t("Сохранено в ") + okPath,
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(ChatActivity.this, L.t("Не удалось сохранить: ")
                            + (bad == null ? "" : bad), Toast.LENGTH_LONG).show();
                }
            });
        }).start());
    }

    private void shareOneFile(final MailMessage msg, final AttachmentInfo a) {
        Toast.makeText(this, L.t("Готовлю файл…"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uri uri = null;
            String err = null;
            try {
                uri = uriFor(fileOnDisk(msg, a));
            } catch (Exception e) {
                err = e.getMessage();
            }
            final Uri u = uri;
            final String bad = err;
            ui.post(() -> {
                load();
                if (u == null) {
                    Toast.makeText(ChatActivity.this, L.t("Не удалось подготовить файлы: ")
                            + (bad == null ? "" : bad), Toast.LENGTH_LONG).show();
                    return;
                }
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("*/*");
                send.putExtra(Intent.EXTRA_STREAM, u);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, L.t("Поделиться файлом")));
                } catch (Exception e) {
                    Toast.makeText(ChatActivity.this, L.t("Нет приложения для отправки"),
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void showAttachMenu() {
        if (attachSheet != null) attachSheet.dismiss();
        attachSheet = new AttachSheet(this);
        attachSheet.setListener(new AttachSheet.Listener() {
            @Override
            public void onAttach(java.util.List<AttachSheet.Item> items) {
                for (AttachSheet.Item it : items) {
                    if (pendingAttach.size() >= MAX_ATTACH) break;
                    attachFromUri(it.uri, it.fallback);
                }
            }

            @Override
            public void onCamera() {
                takePhoto();
            }

            @Override
            public void onVoice() {
                startVoiceMessage();
            }

            @Override
            public void onVideo() {
                pickVideo();
            }

            @Override
            public void onFile() {
                pickFile();
            }
        });
        attachSheet.show();
    }

    /**
     * Кнопка режима: тап — переключить голосовое/кружок,
     * удержание 1 секунду — записать выбранный формат.
     */
    private boolean onModeTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            sendDown = true;
            sendLong = false;
            ui.removeCallbacks(sendHoldRunnable);
            ui.postDelayed(sendHoldRunnable, 1000);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            sendDown = false;
            ui.removeCallbacks(sendHoldRunnable);
            if (holdRecording) {
                finishHoldRecording();
            } else if (action == MotionEvent.ACTION_UP && !sendLong) {
                cycleSendMode();
            }
            sendLong = false;
            return true;
        }
        return true;
    }

    /** Вторая кнопка: только голосовое ↔ видеокружок. Отправка — всегда сообщением. */
    private void cycleSendMode() {
        if (holdRecording || videoRecorder != null) return;
        sendMode = sendMode == MODE_VIDEO ? MODE_VOICE : MODE_VIDEO;
        getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("send_mode", sendMode).apply();
        updateSendModeIcon();
        Toast.makeText(this, L.t(sendMode == MODE_VOICE ? "Голосовое" : "Видеокружок"),
                Toast.LENGTH_SHORT).show();
    }

    private void updateSendModeIcon() {
        if (btnSendMode != null) {
            btnSendMode.setText(sendMode == MODE_VOICE ? "🎤" : "🎥");
        }
        if (sendEmoji == null || btnSendIcon == null) return;
        sendEmoji.setVisibility(View.GONE);
        btnSendIcon.setVisibility(View.VISIBLE);
    }

    private void beginVoiceHold() {
        if (voiceRunning) return;
        vibrate();
        holdRecording = true;
        showHoldOverlay();
        startRecording(holdTimer, holdHint);
        if (!voiceRunning) {
            hideHoldOverlay();
            return;
        }
        showRecordingIcon(true);
    }

    private void beginVideoNote() {
        if (videoRecorder != null) return;
        vibrate();
        holdRecording = true;
        showRecordingIcon(true);
        boolean front = getSharedPreferences("ui", MODE_PRIVATE)
                .getInt("circle_camera", 0) == 0;
        int quality = getSharedPreferences("ui", MODE_PRIVATE)
                .getInt("circle_quality", VideoNoteRecorder.QUALITY_HIGH);
        VideoNoteRecorder vr = new VideoNoteRecorder(this, front, quality,
                new VideoNoteRecorder.Listener() {
            @Override
            public void onStarted() {
            }

            @Override
            public void onFinished(File file) {
                videoRecorder = null;
                holdRecording = false;
                showRecordingIcon(false);
                if (file == null || !file.exists()) return;
                if (addPending(file)) {
                    renderAttachList();
                    Toast.makeText(ChatActivity.this, L.t("Видеокружок прикреплён"),
                            Toast.LENGTH_SHORT).show();
                } else {
                    file.delete();
                }
            }

            @Override
            public void onError(String message) {
                videoRecorder = null;
                holdRecording = false;
                showRecordingIcon(false);
                Toast.makeText(ChatActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
        videoRecorder = vr;
        vr.start();
    }

    private void finishHoldRecording() {
        if (videoRecorder != null) {
            holdRecording = false;
            videoRecorder.stop();
            return;
        }
        if (!voiceRunning) {
            hideHoldOverlay();
            return;
        }
        stopRecording();
        hideHoldOverlay();
        File vf = voiceFile;
        voiceFile = null;
        if (vf == null || !vf.exists() || vf.length() < 256) {
            if (vf != null) vf.delete();
            Toast.makeText(this, L.t("Запись слишком короткая"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (addPending(vf)) {
            renderAttachList();
            Toast.makeText(this, L.t("Голосовое прикреплено"), Toast.LENGTH_SHORT).show();
        } else {
            vf.delete();
        }
    }

    private void vibrate() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(35);
            }
        } catch (Throwable ignored) {
        }
    }

    private void showRecordingIcon(boolean on) {
        if (on) {
            if (sendEmoji != null) {
                sendEmoji.setText("⏺");
                sendEmoji.setVisibility(View.VISIBLE);
            }
            if (btnSendIcon != null) btnSendIcon.setVisibility(View.INVISIBLE);
            // Кнопку режима не прячем: палец всё ещё держит именно её.
            if (btnSendMode != null) btnSendMode.setAlpha(0.55f);
        } else {
            if (btnSendMode != null) btnSendMode.setAlpha(1f);
            if (btnSendMode != null) btnSendMode.setVisibility(View.VISIBLE);
            updateSendModeIcon();
        }
    }

    private void showHoldOverlay() {
        holdOverlay = new Dialog(this);
        holdOverlay.requestWindowFeature(Window.FEATURE_NO_TITLE);
        holdOverlay.setCancelable(false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = Ui.dp(this, 22);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21C1C1E);
        bg.setCornerRadius(Ui.dp(this, 20));
        box.setBackground(bg);

        TextView icon = new TextView(this);
        icon.setText("🎙️");
        icon.setTextSize(42);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);

        holdTimer = new TextView(this);
        holdTimer.setText("0:00");
        holdTimer.setTextSize(28);
        holdTimer.setTypeface(holdTimer.getTypeface(), android.graphics.Typeface.BOLD);
        holdTimer.setTextColor(Color.WHITE);
        holdTimer.setGravity(Gravity.CENTER);
        holdTimer.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        box.addView(holdTimer);

        holdHint = new TextView(this);
        holdHint.setText(L.t("Идёт запись. Отпустите — прикрепится."));
        holdHint.setTextSize(12);
        holdHint.setTextColor(0xCCFFFFFF);
        holdHint.setGravity(Gravity.CENTER);
        box.addView(holdHint);

        holdOverlay.setContentView(box);
        Window w = holdOverlay.getWindow();
        if (w != null) {
            // Флаги ставим до show(), иначе окно успеет забрать фокус и оборвать жест.
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // Оверлей не должен забирать палец у кнопки: запись идёт, пока её держат.
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            w.setAttributes(lp);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.72f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        holdOverlay.show();
    }

    private void hideHoldOverlay() {
        if (holdOverlay != null) {
            try {
                holdOverlay.dismiss();
            } catch (Throwable ignored) {
            }
            holdOverlay = null;
        }
        holdTimer = null;
        holdHint = null;
        holdRecording = false;
        showRecordingIcon(false);
    }

    /** Голосовое сообщение: запись с микрофона, затем отправка вложением. */
    private void startVoiceMessage() {
        pendingHoldPermission = false;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        showVoiceDialog();
    }

    private void showVoiceDialog() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(L.t("Голосовое сообщение"));
        title.setTextSize(17);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.attr(this, R.attr.c_text));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        final TextView timer = new TextView(this);
        timer.setText("0:00");
        timer.setTextSize(32);
        timer.setTypeface(timer.getTypeface(), android.graphics.Typeface.BOLD);
        timer.setTextColor(Ui.attr(this, R.attr.c_accent));
        timer.setGravity(Gravity.CENTER);
        timer.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 10));
        box.addView(timer);

        final TextView hint = new TextView(this);
        hint.setText(L.t("Идёт запись. Нажмите «Стоп», затем «Отправить»."));
        hint.setTextSize(12);
        hint.setTextColor(Ui.attr(this, R.attr.c_text2));
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);

        voiceDialog = new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton(L.t("Стоп"), null)
                .setNegativeButton(L.t("Отмена"), null)
                .create();
        voiceDialog.setOnShowListener(d -> {
            voiceDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (voiceRunning) {
                    stopRecording();
                    if (voiceFile == null || voiceFile.length() < 256) {
                        cancelRecording();
                        voiceDialog.dismiss();
                        Toast.makeText(this, L.t("Запись слишком короткая"),
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    voiceDialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(L.t("Отправить"));
                    hint.setText(L.t("Прослушайте и отправьте или отмените."));
                } else {
                    sendVoiceAttachment();
                }
            });
            voiceDialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                    .setOnClickListener(v -> {
                        cancelRecording();
                        voiceDialog.dismiss();
                    });
        });
        voiceDialog.setOnDismissListener(d -> {
            if (voiceRunning) cancelRecording();
            voiceDialog = null;
        });
        voiceDialog.show();
        startRecording(timer, hint);
    }

    private void startRecording(final TextView timer, final TextView hint) {
        try {
            File dir = new File(getCacheDir(), "send");
            if (!dir.exists()) dir.mkdirs();
            voiceFile = new File(dir, "voice_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            voiceRunning = true;
            voiceStart = System.currentTimeMillis();
            voiceTicker = new Runnable() {
                @Override
                public void run() {
                    if (!voiceRunning) return;
                    long sec = (System.currentTimeMillis() - voiceStart) / 1000;
                    timer.setText(String.format(Locale.US, "%d:%02d", sec / 60, sec % 60));
                    ui.postDelayed(this, 300);
                }
            };
            ui.post(voiceTicker);
        } catch (Throwable e) {
            safeStopRecorder();
            if (voiceFile != null) voiceFile.delete();
            voiceFile = null;
            Toast.makeText(this, L.t("Не удалось начать запись: ") + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            if (voiceDialog != null) voiceDialog.dismiss();
            hideHoldOverlay();
        }
    }

    private void stopRecording() {
        if (!voiceRunning) return;
        voiceRunning = false;
        if (voiceTicker != null) ui.removeCallbacks(voiceTicker);
        safeStopRecorder();
    }

    private void safeStopRecorder() {
        if (recorder == null) return;
        try {
            recorder.stop();
        } catch (Throwable ignored) {
        }
        try {
            recorder.release();
        } catch (Throwable ignored) {
        }
        recorder = null;
    }

    private void cancelRecording() {
        stopRecording();
        if (voiceFile != null) {
            voiceFile.delete();
            voiceFile = null;
        }
        if (videoRecorder != null) {
            videoRecorder.cancel();
            videoRecorder = null;
        }
        holdRecording = false;
        showRecordingIcon(false);
        hideHoldOverlay();
    }

    private void sendVoiceAttachment() {
        stopRecording();
        if (voiceFile == null || !voiceFile.exists() || voiceFile.length() == 0) {
            Toast.makeText(this, L.t("Запись не получилась"), Toast.LENGTH_SHORT).show();
            return;
        }
        File vf = voiceFile;
        voiceFile = null;
        if (addPending(vf)) renderAttachList();
        else if (vf != null) vf.delete();
        Toast.makeText(this, L.t("Голосовое прикреплено — нажмите «Отправить»"),
                Toast.LENGTH_SHORT).show();
        if (voiceDialog != null) voiceDialog.dismiss();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == AttachSheet.REQ_MEDIA) {
            if (attachSheet != null) attachSheet.reload();
            return;
        }
        if (req == REQ_STORAGE) {
            Runnable r = pendingStorageAction;
            pendingStorageAction = null;
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                if (r != null) r.run();
            } else {
                Toast.makeText(this, L.t("Нет разрешения на запись в память"),
                        Toast.LENGTH_SHORT).show();
            }
        }
        if (req == REQ_MIC) {
            boolean hold = pendingHoldPermission;
            pendingHoldPermission = false;
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                if (hold) {
                    if (sendDown) {
                        beginVoiceHold();
                    } else {
                        sendLong = false;
                        Toast.makeText(this, L.t("Удерживайте кнопку снова"),
                                Toast.LENGTH_SHORT).show();
                    }
                } else {
                    showVoiceDialog();
                }
            } else {
                sendLong = false;
                Toast.makeText(this, L.t("Нет разрешения на микрофон"),
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (req == REQ_VIDEO_PERM) {
            boolean hold = pendingHoldPermission;
            pendingHoldPermission = false;
            boolean ok = res.length >= 2
                    && res[0] == PackageManager.PERMISSION_GRANTED
                    && res[1] == PackageManager.PERMISSION_GRANTED;
            if (ok) {
                if (hold) {
                    if (sendDown) {
                        beginVideoNote();
                    } else {
                        sendLong = false;
                        Toast.makeText(this, L.t("Удерживайте кнопку снова"),
                                Toast.LENGTH_SHORT).show();
                    }
                }
            } else {
                sendLong = false;
                Toast.makeText(this, L.t("Нужны разрешения на камеру и микрофон"),
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
    }

    private void pickGallery() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_GALLERY);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения галереи"), Toast.LENGTH_SHORT).show();
        }
    }

    private void takePhoto() {
        try {
            File dir = new File(getCacheDir(), "send");
            if (!dir.exists()) dir.mkdirs();
            cameraFile = new File(dir, "cam_" + System.currentTimeMillis() + ".jpg");
            Uri out = Uri.parse("content://" + AttachProvider.AUTHORITY + "/send/"
                    + Uri.encode(cameraFile.getName()));
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, out);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Явно показываем системный выбор камеры: на Samsung и в рабочих
            // профилях прямой запуск иногда не находит обработчик.
            List<android.content.pm.ResolveInfo> apps = getPackageManager()
                    .queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (apps.isEmpty()) {
                startPlainCamera();
                return;
            }
            Intent launch = Intent.createChooser(i, L.t("Камера"));
            try {
                startActivityForResult(launch, REQ_CAMERA);
            } catch (Exception e) {
                startPlainCamera();
            }
        } catch (Exception e) {
            startPlainCamera();
        }
    }

    /** Резерв: камера без файла, снимок вернётся миниатюрой в data. */
    private void startPlainCamera() {
        try {
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            startActivityForResult(Intent.createChooser(i, L.t("Камера")), REQ_CAMERA_PLAIN);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Нет приложения камеры"), Toast.LENGTH_SHORT).show();
        }
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_FILE);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось открыть выбор файла"), Toast.LENGTH_SHORT).show();
        }
    }

    /** Видео из галереи/файлов: обычное вложение, проигрывается в пузыре. */
    private void pickVideo() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, REQ_VIDEO);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось открыть выбор видео"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SCAN) {
            if (res == RESULT_OK && data != null) {
                String text = data.getStringExtra("uri");
                if (text == null || !applyInviteText(text)) {
                    Toast.makeText(this, L.t("Не удалось распознать код"), Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }
        if (req == REQ_AVATAR) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                boolean ok = Avatars.save(this, peerEmail, data.getData());
                applyAvatar();
                Toast.makeText(this, L.t(ok ? "Аватарка обновлена" : "Не удалось сохранить фото"),
                        Toast.LENGTH_SHORT).show();
                if (ok && contactDialog != null && contactDialog.isShowing()) reopenContactCard();
            }
            return;
        }
        if (req == REQ_CAMERA) {
            File shot = cameraFile;
            cameraFile = null;
            if (res == RESULT_OK && shot != null && shot.length() > 0) {
                if (addPending(shot)) renderAttachList();
                else shot.delete();
            } else if (shot != null) {
                shot.delete();
            }
            return;
        }
        if (req == REQ_CAMERA_PLAIN) {
            File shot = cameraFile;
            cameraFile = null;
            boolean saved = false;
            if (res == RESULT_OK && data != null && data.getExtras() != null) {
                Object bmp = data.getExtras().get("data");
                if (bmp instanceof Bitmap && shot != null) {
                    FileOutputStream fo = null;
                    try {
                        fo = new FileOutputStream(shot);
                        ((Bitmap) bmp).compress(Bitmap.CompressFormat.JPEG, 92, fo);
                        fo.flush();
                        saved = shot.length() > 0;
                    } catch (Throwable ignored) {
                    } finally {
                        if (fo != null) try {
                            fo.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            if (saved && shot != null) {
                if (addPending(shot)) renderAttachList();
                else shot.delete();
            } else if (shot != null) {
                shot.delete();
            }
            return;
        }
        if (req == REQ_BG_EDIT) {
            if (res == RESULT_OK) {
                db.setChatBg(threadKey, bgFile().getAbsolutePath());
                applyChatBg();
                Toast.makeText(this, L.t("Фон чата установлен"), Toast.LENGTH_SHORT).show();
                if (groupChat) {
                    final MailGroup g = db.group(threadKey);
                    final Account a = db.account(accountId);
                    if (g != null && a != null) {
                        List<GroupChat.Event> events = new ArrayList<GroupChat.Event>();
                        events.add(GroupChat.Event.of("groupbg"));
                        new Thread(() -> GroupChat.sendAppearance(ChatActivity.this, db, a, g,
                                false, true, false, false, events)).start();
                    }
                }
            }
            return;
        }
        if (res != RESULT_OK) return;
        Uri uri = data == null ? null : data.getData();
        if (req == REQ_EXPORT) {
            if (uri == null) return;
            saveExport(uri);
            return;
        }
        if ((req == REQ_FILE || req == REQ_GALLERY || req == REQ_VIDEO) && data != null
                && data.getClipData() != null
                && (data.getClipData().getItemCount() > 1 || data.getData() == null)) {
            ClipData clip = data.getClipData();
            for (int i = 0; i < clip.getItemCount(); i++) {
                if (pendingAttach.size() >= MAX_ATTACH) break;
                attachFromUri(clip.getItemAt(i).getUri(),
                        req == REQ_GALLERY ? "photo.jpg"
                                : req == REQ_VIDEO ? "video.mp4" : "file");
            }
            return;
        }
        if (uri == null) return;
        if (req == REQ_FILE) {
            attachFromUri(uri, "file");
        } else if (req == REQ_GALLERY) {
            attachFromUri(uri, "photo.jpg");
        } else if (req == REQ_VIDEO) {
            attachFromUri(uri, "video.mp4");
        } else if (req == REQ_BG) {
            startBgEditor(uri);
        }
    }

    private void saveExport(Uri uri) {
        java.io.OutputStream os = null;
        try {
            os = getContentResolver().openOutputStream(uri);
            if (os == null) throw new java.io.IOException("no stream");
            os.write(dumpThread().getBytes("UTF-8"));
            os.flush();
            Toast.makeText(this, L.t("Переписка сохранена"), Toast.LENGTH_SHORT).show();
        } catch (Throwable e) {
            db.log(L.t("Экспорт"), L.t("ошибка: ") + e);
            Toast.makeText(this, L.t("Не удалось сохранить: ") + e, Toast.LENGTH_LONG).show();
        } finally {
            if (os != null) try {
                os.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private long pendingBytes() {
        long n = 0;
        for (File f : pendingAttach) n += Math.max(0, f.length());
        return n;
    }

    /** Общие лимиты: не больше 10 файлов и 25 МБ суммарно. */
    private boolean addPending(File f) {
        if (f == null || !f.exists() || f.length() <= 0) return false;
        if (pendingAttach.size() >= MAX_ATTACH) {
            Toast.makeText(this, L.t("Максимум 10 вложений"), Toast.LENGTH_SHORT).show();
            return false;
        }
        if (pendingBytes() + f.length() > MAX_ATTACH_BYTES) {
            Toast.makeText(this, L.t("Общий размер вложений — не больше 25 МБ"),
                    Toast.LENGTH_SHORT).show();
            return false;
        }
        pendingAttach.add(f);
        return true;
    }

    /** Список прикреплённых файлов над полем ввода: имя, размер и крестик удаления. */
    private void renderAttachList() {
        if (attachBox == null) return;
        attachBox.removeAllViews();
        setAttachTint(!pendingAttach.isEmpty());
        if (pendingAttach.isEmpty()) {
            attachBox.setVisibility(View.GONE);
            return;
        }
        attachBox.setVisibility(View.VISIBLE);
        for (int i = 0; i < pendingAttach.size(); i++) {
            final File f = pendingAttach.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));

            TextView name = new TextView(this);
            // Подпись — реальное имя файла, как его увидит получатель.
            // Тип уже понятен по иконке (микрофон, видео, скрепка).
            String shown = f.getName();
            name.setText(fileEmoji(f) + " " + shown + "  ·  " + attachSize(f.length()));
            name.setTextSize(13);
            name.setTextColor(Ui.attr(this, R.attr.c_text));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            ImageView del = new ImageView(this);
            del.setImageResource(R.drawable.ic_close);
            del.setColorFilter(Ui.attr(this, R.attr.c_danger));
            del.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
            del.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
            del.setOnClickListener(v -> {
                pendingAttach.remove(f);
                if (f.getAbsolutePath().startsWith(getCacheDir().getAbsolutePath())) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
                renderAttachList();
            });

            row.addView(name);
            row.addView(del);
            attachBox.addView(row);
        }
    }

    private String attachNames(List<File> files) {
        if (files == null || files.isEmpty()) return L.t("вложение");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < files.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(files.get(i).getName());
        }
        return sb.toString();
    }

    private boolean looksVoice(File f) {
        if (f == null) return false;
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.contains("voice") || n.contains("голос") || n.contains("recording")
                || n.contains("запис")) return true;
        String ext = "";
        int dot = n.lastIndexOf('.');
        if (dot >= 0) ext = n.substring(dot + 1);
        if ("mp3".equals(ext) || "wav".equals(ext) || "flac".equals(ext)
                || "m4b".equals(ext)) return false;
        return "m4a".equals(ext) || "aac".equals(ext) || "amr".equals(ext)
                || "opus".equals(ext) || "ogg".equals(ext);
    }

    private String fileEmoji(File f) {
        if (f == null) return "📎";
        String n = f.getName().toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        if ("gif".equals(ext)) return "🎞";
        if ("mp4".equals(ext) || "3gp".equals(ext) || "3gpp".equals(ext)
                || "webm".equals(ext) || "mkv".equals(ext) || "mov".equals(ext)
                || "m4v".equals(ext) || "avi".equals(ext)) {
            return looksCircle(f) ? "⏺" : "🎬";
        }
        if ("jpg".equals(ext) || "jpeg".equals(ext) || "png".equals(ext)
                || "webp".equals(ext) || "bmp".equals(ext)
                || "heic".equals(ext) || "heif".equals(ext)) return "🖼";
        if ("m4a".equals(ext) || "aac".equals(ext) || "mp3".equals(ext)
                || "ogg".equals(ext) || "opus".equals(ext) || "amr".equals(ext)
                || "wav".equals(ext) || "flac".equals(ext)) {
            return looksVoice(f) ? "🎤" : "🔊";
        }
        return "📎";
    }

    private boolean looksCircle(File f) {
        if (f == null) return false;
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.startsWith("circle_") || n.contains("circle_");
    }

    private boolean allVoice(List<File> files) {
        if (files == null || files.isEmpty()) return false;
        for (File f : files) {
            if (!looksVoice(f)) return false;
        }
        return true;
    }

    private String attachSize(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f КБ", kb);
        double mb = kb / 1024.0;
        return String.format(Locale.US, "%.1f МБ", mb).replace('.', ',');
    }

    /** Подсвечивает скрепку, когда вложение уже прикреплено. */
    private void setAttachTint(boolean has) {
        if (btnAttach == null) return;
        int color = Ui.attr(this, has ? R.attr.c_accent : R.attr.c_text2);
        btnAttach.setImageTintList(ColorStateList.valueOf(color));
    }

    private void attachFromUri(final Uri uri, String fallback) {
        String name = fallback;
        try {
            Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (c.moveToFirst() && idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && n.trim().length() > 0) name = n;
                }
                c.close();
            }
        } catch (Exception ignored) {
        }
        name = name == null || name.trim().isEmpty() ? fallback : name.replaceAll("[\\/:*?\"<>|]", "_");
        try {
            File dir = new File(getCacheDir(), "send");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, name);
            int seq = 1;
            while (out.exists()) {
                out = new File(dir, seq + "_" + name);
                seq++;
            }
            InputStream in = getContentResolver().openInputStream(uri);
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            in.close();
            fos.close();
            if (!addPending(out)) {
                out.delete();
                return;
            }
            renderAttachList();
        } catch (Exception e) {
            Toast.makeText(this, L.t("Не удалось прочитать файл"), Toast.LENGTH_SHORT).show();
        }
    }

    private SharedPreferences drafts() {
        return getSharedPreferences("drafts", Context.MODE_PRIVATE);
    }

    @Override
    protected void onPause() {
        LiveSync.setListener(null);
        if (!debugChat && adapter != null && isAtBottom()) markSeenAtBottom(true);
        super.onPause();
        saveScroll();
        if (debugChat) return;
        // Пока идёт редактирование, не перезаписываем сохранённый черновик.
        if (editMsg != null) return;
        String t = input.getText().toString();
        if (t.trim().isEmpty()) {
            drafts().edit().remove(threadKey).apply();
        } else {
            drafts().edit().putString(threadKey, t).apply();
        }
    }

    private void clearReply() {
        replyMsg = null;
        replyBar.setVisibility(View.GONE);
    }

    private void startReply(MailMessage m) {
        if (editMsg != null) cancelEdit();
        replyMsg = m;
        String who = m.outgoing ? L.t("Вы") : (m.peerName != null && m.peerName.length() > 0
                ? m.peerName : m.peerEmail);
        replyAuthor.setText(who);
        String body = m.body == null ? "" : m.body.replace('\n', ' ').trim();
        if (body.length() > 140) body = body.substring(0, 140) + "…";
        replyText.setText(body);
        replyBar.setVisibility(View.VISIBLE);
        input.requestFocus();
    }

    private void showActions(final MailMessage m) {
        if (debugChat) {
            new AlertDialog.Builder(this)
                    .setTitle(L.t("Запись журнала"))
                    .setItems(new String[]{L.t("Копировать"), L.t("Удалить")}, (d, which) -> {
                        if (which == 0) {
                            Ui.copy(this, m.body == null ? "" : m.body);
                        } else {
                            db.deleteMessage(m.id);
                            load();
                        }
                    })
                    .setNegativeButton(L.t("Отмена"), null)
                    .show();
            return;
        }
        final java.util.ArrayList<String> labels = new java.util.ArrayList<String>();
        final java.util.ArrayList<Integer> ids = new java.util.ArrayList<Integer>();
        labels.add(L.t("Ответить")); ids.add(0);
        if (m.msgid != null && m.msgid.length() > 0) {
            labels.add(L.t("Реакция")); ids.add(8);
        }
        labels.add(L.t("Переслать")); ids.add(1);
        labels.add(L.t("Копировать текст")); ids.add(2);
        labels.add(L.t("Выделить и копировать")); ids.add(6);
        if (m.html != null && m.html.trim().length() > 0) {
            labels.add(L.t("Просмотреть HTML")); ids.add(7);
        }
        if (!m.outgoing) { labels.add(L.t("Отметить непрочитанным")); ids.add(3); }
        final boolean withAtts = m.hasAttach && !db.attachments(m.id).isEmpty();
        if (withAtts) { labels.add(L.t("Вложения")); ids.add(5); }
        if (m.outgoing && (m.deliveredAt > 0 || m.readAt > 0)) {
            labels.add(L.t("Отчёт о прочтении")); ids.add(9);
        }
        if (m.outgoing && m.msgid != null && m.msgid.length() > 0 && !m.deletedForPeer) {
            labels.add(L.t("Изменить")); ids.add(10);
            labels.add(L.t("Удалить у собеседника")); ids.add(11);
        }
        labels.add(L.t("Удалить (локально)")); ids.add(4);

        new AlertDialog.Builder(this)
                .setTitle(m.outgoing ? L.t("Ваше сообщение") : (m.peerName.length() > 0 ? m.peerName : m.peerEmail))
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    switch (ids.get(which)) {
                        case 0:
                            startReply(m);
                            break;
                        case 1:
                            forward(m);
                            break;
                        case 2:
                            copy(m.body);
                            break;
                        case 3:
                            db.markUnread(m.id);
                            load();
                            Toast.makeText(this, L.t("Помечено непрочитанным"), Toast.LENGTH_SHORT).show();
                            break;
                        case 4:
                            confirmDelete(m);
                            break;
                        case 5:
                            showMessageAttachments(m);
                            break;
                        case 6:
                            openViewer(m, false);
                            break;
                        case 7:
                            openViewer(m, true);
                            break;
                        case 8:
                            showReactionPicker(m);
                            break;
                        case 9:
                            showReceiptInfo(m);
                            break;
                        case 10:
                            startEdit(m);
                            break;
                        case 11:
                            confirmDeleteForPeer(m);
                            break;
                    }
                })
                .setNegativeButton(L.t("Отмена"), null)
                .show();
    }

    /** Отдельное окно с временем доставки и прочтения сообщения. */
    private void showReceiptInfo(MailMessage m) {
        StringBuilder st = new StringBuilder();
        if (m.deliveredAt > 0) {
            st.append(L.t("Доставлено: ")).append(Ui.dateShort(m.deliveredAt)).append(" ")
                    .append(Ui.timeShort(m.deliveredAt));
        }
        if (m.readAt > 0) {
            if (st.length() > 0) st.append("\n");
            st.append(L.t("Прочитано: ")).append(Ui.dateShort(m.readAt)).append(" ")
                    .append(Ui.timeShort(m.readAt));
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Отчёт о прочтении"))
                .setMessage(st.length() > 0 ? st.toString() : L.t("Отчёт ещё не получен"))
                .setPositiveButton(L.t("Ок"), null)
                .show();
    }

    private void copy(String text) {
        Ui.copy(this, text);
    }

    /** Текст целиком — выделяемым текстом, HTML — оригинальной разметкой. */
    private void openViewer(MailMessage m, boolean asHtml) {
        Intent i = new Intent(this, ViewerActivity.class);
        String title = peerName == null || peerName.trim().isEmpty() ? L.t("Сообщение") : peerName;
        i.putExtra("title", title);
        i.putExtra("text", m.body == null ? "" : m.body);
        if (asHtml) i.putExtra("html", m.html);
        startActivity(i);
    }

    private void forward(MailMessage m) {
        Intent i = new Intent(this, ComposeActivity.class);
        i.putExtra("fwd_body", m.body);
        i.putExtra("fwd_from", m.outgoing ? L.t("Вы") : (m.peerName.length() > 0 ? m.peerName : m.peerEmail));
        startActivity(i);
    }

    /** Поставить/убрать обычную эмодзи-реакцию и разослать её как служебное письмо. */
    private void showReactionPicker(final MailMessage m) {
        if (m.msgid == null || m.msgid.length() == 0) return;
        final Account a = db.account(accountId);
        if (a == null || a.email == null || a.email.trim().length() == 0) {
            Toast.makeText(this, L.t("Сначала добавьте аккаунт"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String self = a.email.trim();
        final String current = db.reaction(threadKey, m.msgid, self);
        final String[] emojis = {"👍", "❤️", "😂", "😮", "😢", "😡", "🎉", "👌", "🔥", "💯"};
        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 4));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        grid.setUseDefaultMargins(false);
        int cell = Ui.dp(this, 48);
        for (final String e : emojis) {
            TextView b = new TextView(this);
            b.setText(e);
            b.setTextSize(26);
            b.setGravity(Gravity.CENTER);
            b.setClickable(true);
            b.setLayoutParams(new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)));
            b.getLayoutParams().width = cell;
            b.getLayoutParams().height = cell;
            b.setOnClickListener(x -> {
                String emoji = e.equals(current) ? "" : e;
                if (holder[0] != null) holder[0].dismiss();
                db.setReaction(a.id, threadKey, m.msgid, self, emoji);
                load();
                sendReaction(a, m, emoji);
            });
            grid.addView(b);
        }
        box.addView(grid);
        if (current != null && current.length() > 0) {
            TextView remove = new TextView(this);
            remove.setText(L.t("Убрать реакцию"));
            remove.setTextSize(14);
            remove.setGravity(Gravity.CENTER);
            remove.setTextColor(Ui.attr(this, R.attr.c_text2));
            remove.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
            remove.setOnClickListener(x -> {
                if (holder[0] != null) holder[0].dismiss();
                db.setReaction(a.id, threadKey, m.msgid, self, "");
                load();
                sendReaction(a, m, "");
            });
            box.addView(remove);
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(L.t("Реакция"))
                .setView(box)
                .setNegativeButton(L.t("Отмена"), null)
                .create();
        holder[0] = d;
        d.show();
    }

    private void sendReaction(final Account a, final MailMessage targetMsg, final String emoji) {
        if (targetMsg == null || targetMsg.msgid == null || targetMsg.msgid.length() == 0) return;
        final String target = targetMsg.msgid;
        final String to;
        final String subject = "";
        final String body;
        if (groupChat) {
            final MailGroup g = db.group(threadKey);
            if (g == null) return;
            to = GroupChat.join(GroupChat.recipients(db, a, g));
            if (to.length() == 0) return;
            body = GroupChat.messageBody(db, g, a, "", target, emoji);
            new Thread(() -> {
                try {
                    GroupChat.sendInvites(ChatActivity.this, db, a, g, false);
                    MailService.sendGroup(ChatActivity.this, db, a, to, subject, body, null, 1,
                            threadKey, g.groupId);
                } catch (Throwable e) {
                    db.log(L.t("Группа"), L.t("Не удалось отправить реакцию: ") + e);
                }
            }).start();
        } else {
            to = peerEmail;
            // Контекст реакции помогает найти старое сообщение, если сервер
            // переписал Message-ID. Хеш первой строки считается с ключом чата
            // и не раскрывает текст письма администратору сервера.
            String lineHash = "";
            String key = db.chatKey(threadKey);
            if (key != null) {
                lineHash = E2E.lineDigest(key, GroupChat.reactionLine(targetMsg.body));
            }
            body = GroupChat.reactionBody(target, emoji, targetMsg.date,
                    targetMsg.outgoing, lineHash);
            new Thread(() -> {
                try {
                    MailService.send(ChatActivity.this, db, a, to, subject, body,
                            (java.util.List<java.io.File>) null, "", "", 1);
                } catch (Throwable e) {
                    db.log(L.t("Реакция"), L.t("Не удалось отправить реакцию: ") + e);
                }
            }).start();
        }
    }

    private void confirmDelete(final MailMessage m) {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Удалить сообщение?"))
                .setMessage(L.t("Удаляется только на этом телефоне, на сервере письмо остаётся."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Удалить"), (d, w) -> {
                    db.deleteMessage(m.id);
                    load();
                })
                .show();
    }

    /** Аккаунт текущего диалога — по ключу ветки, а не по extra из уведомления. */
    private Account currentAccount() {
        Account acc = null;
        if (threadKey != null) {
            int bar = threadKey.indexOf('|');
            if (bar > 0) {
                try {
                    acc = db.account(Long.parseLong(threadKey.substring(0, bar)));
                } catch (Exception ignored) {
                }
            }
        }
        if (acc == null) acc = db.account(accountId);
        if (acc == null) {
            List<Account> all = db.accounts();
            if (!all.isEmpty()) acc = all.get(0);
        }
        return acc;
    }

    /** Вход в редактирование отправленного сообщения. */
    private void startEdit(final MailMessage m) {
        if (m == null || !m.outgoing || m.msgid == null || m.msgid.length() == 0) return;
        if (editMsg != null) {
            Toast.makeText(this, L.t("Сначала завершите редактирование"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final List<File> old = new ArrayList<File>();
        List<AttachmentInfo> infos = db.attachments(m.id);
        for (AttachmentInfo ai : infos) {
            if (ai == null) continue;
            if (ai.path == null || ai.path.length() == 0
                    || !new File(ai.path).exists()) {
                Toast.makeText(this, L.t("Вложение недоступно"), Toast.LENGTH_SHORT).show();
                return;
            }
            old.add(new File(ai.path));
        }
        if (m.hasAttach && old.isEmpty()) {
            Toast.makeText(this, L.t("Вложение недоступно"), Toast.LENGTH_SHORT).show();
            return;
        }
        // Сохраняем текущий черновик, чтобы вернуть его после редактирования
        // или отмены. Сам редактируемый текст и вложения занимают композер.
        editDraftText = input.getText().toString();
        editDraftAttach.clear();
        editDraftAttach.addAll(pendingAttach);
        editDraftReply = replyMsg;
        pendingAttach.clear();
        pendingAttach.addAll(old);
        editMsg = m;
        editSending = false;
        clearReply();
        input.setText(retryText(m, old));
        input.setSelection(input.getText().length());
        replyAuthor.setText(L.t("Редактирование"));
        String preview = m.body == null ? "" : m.body.replace('\n', ' ').trim();
        if (preview.length() > 140) preview = preview.substring(0, 140) + "…";
        replyText.setText(preview);
        replyBar.setVisibility(View.VISIBLE);
        renderAttachList();
        setAttachTint(!pendingAttach.isEmpty());
        input.requestFocus();
    }

    private void cancelEdit() {
        if (editMsg == null) return;
        finishEdit(true);
    }

    /**
     * Выход из редактирования. Черновик, который был в композере до входа,
     * возвращается на место; текущие вложения редактируемого письма уже
     * скопированы в базу, поэтому список просто очищаем.
     */
    private void finishEdit(boolean restoreDraft) {
        editMsg = null;
        editSending = false;
        pendingAttach.clear();
        if (restoreDraft) {
            input.setText(editDraftText);
            pendingAttach.addAll(editDraftAttach);
            renderAttachList();
            setAttachTint(!pendingAttach.isEmpty());
            if (editDraftReply != null) startReply(editDraftReply);
            else clearReply();
        } else {
            input.setText("");
            renderAttachList();
            setAttachTint(false);
            clearReply();
        }
        editDraftAttach.clear();
        editDraftText = "";
        editDraftReply = null;
    }

    private void confirmDeleteForPeer(final MailMessage m) {
        if (m == null || !m.outgoing || m.msgid == null || m.msgid.length() == 0) return;
        new AlertDialog.Builder(this)
                .setTitle(L.t("Удалить у собеседника?"))
                .setMessage(L.t("Сообщение исчезнет у собеседника. У вас оно останется полупрозрачным."))
                .setNegativeButton(L.t("Отмена"), null)
                .setPositiveButton(L.t("Удалить"), (d, w) -> sendDeleteForPeer(m))
                .show();
    }

    private void sendDeleteForPeer(final MailMessage m) {
        final Account a = currentAccount();
        if (a == null) {
            Toast.makeText(this, L.t("Нет аккаунта"), Toast.LENGTH_SHORT).show();
            return;
        }
        final MailGroup g = groupChat ? db.group(threadKey) : null;
        if (groupChat && g == null) {
            Toast.makeText(this, L.t("Групповой чат не настроен"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String to = groupChat ? GroupChat.join(GroupChat.recipients(db, a, g)) : peerEmail;
        if (to == null || to.trim().length() == 0) {
            Toast.makeText(this, L.t("Нет адреса получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String targetMsgid = m.msgid;
        final long targetId = m.id;
        LiveSync.hurry(this, accountId);
        new Thread(() -> {
            try {
                if (g != null) {
                    MailService.sendDeleteFor(ChatActivity.this, db, a, to, targetMsgid,
                            1, threadKey, g.groupId);
                } else {
                    MailService.sendDeleteFor(ChatActivity.this, db, a, to, targetMsgid,
                            1, threadKey, null);
                }
                ui.post(() -> {
                    db.markDeletedForPeer(targetId);
                    load();
                    Toast.makeText(ChatActivity.this,
                            L.t("Запрос на удаление отправлен"), Toast.LENGTH_SHORT).show();
                });
            } catch (final Throwable e) {
                db.log(L.t("Удаление у собеседника"),
                        L.t("Не удалось отправить запрос на удаление: ") + e);
                ui.post(() -> Toast.makeText(ChatActivity.this,
                        L.t("Не удалось отправить запрос на удаление"),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /**
     * Отправляет новую версию уже отправленного сообщения. Пока сервер не
     * принял служебное письмо, исходный пузырь и его вложения не меняются.
     */
    private void sendEdit() {
        if (editMsg == null || editSending) return;
        final MailMessage target = editMsg;
        if (target.msgid == null || target.msgid.length() == 0) return;
        final String fText = input.getText().toString().trim();
        final List<File> fAtts = new ArrayList<File>(pendingAttach);
        if (fText.isEmpty() && fAtts.isEmpty()) {
            Toast.makeText(this, L.t("Сообщение не может быть пустым"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final Account acc = currentAccount();
        if (acc == null) {
            Toast.makeText(this, L.t("Нет аккаунта"), Toast.LENGTH_SHORT).show();
            return;
        }
        final MailGroup g = groupChat ? db.group(threadKey) : null;
        if (groupChat && g == null) {
            Toast.makeText(this, L.t("Групповой чат не настроен"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String to = groupChat ? GroupChat.join(GroupChat.recipients(db, acc, g)) : peerEmail;
        if (to == null || to.trim().length() == 0) {
            Toast.makeText(this, L.t("Нет адреса получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (encOn()) {
            long total = 0;
            for (File f : fAtts) {
                if (f != null && f.exists()) total += f.length();
            }
            long limit = E2EAttach.maxRawFor(acc.smtpHost);
            if (total > limit) {
                Toast.makeText(this, L.t("Слишком большие вложения для шифрования: ")
                        + E2EAttach.mb(total) + L.t(" МБ, сервер примет не больше ")
                        + E2EAttach.mb(limit) + L.t(" МБ (base64 добавляет треть)"),
                        Toast.LENGTH_LONG).show();
                return;
            }
        }
        // Имя файла в текст сообщения не подставляем: вложения показываются
        // отдельными карточками, а подпись с именем ломалась при маскировке.
        String displayBody = fText;
        boolean voiceOnly = fAtts.size() == 1 && looksVoice(fAtts.get(0));
        String snip = displayBody.replace('\n', ' ').replace('\r', ' ')
                .replaceAll("\\s+", " ").trim();
        if (snip.length() == 0 && voiceOnly) snip = "🎤 " + L.t("Голосовое сообщение");
        if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
        final String finalBody = displayBody;
        final String finalSnippet = snip;
        editSending = true;
        LiveSync.hurry(this, accountId);
        new Thread(() -> {
            try {
                if (g != null) {
                    GroupChat.sendInvites(ChatActivity.this, db, acc, g, false);
                    MailService.sendEditFor(ChatActivity.this, db, acc, to, fText, fAtts,
                            1, threadKey, g.groupId, target.msgid);
                } else {
                    MailService.sendEditFor(ChatActivity.this, db, acc, to, fText, fAtts,
                            1, threadKey, null, target.msgid);
                }
                ui.post(() -> {
                    db.markEdited(target.id, finalBody, finalSnippet,
                            !fAtts.isEmpty(), System.currentTimeMillis());
                    replaceMessageAttachments(target.id, fAtts);
                    // Пока шло письмо, пользователь мог отменить редактирование
                    // или начать новое. Не трогаем уже другой композер.
                    if (editMsg == target) finishEdit(true);
                    load();
                });
            } catch (final Throwable e) {
                ui.post(() -> {
                    if (editMsg == target) {
                        editSending = false;
                        String msg = String.valueOf(e.getMessage());
                        new AlertDialog.Builder(ChatActivity.this)
                                .setTitle(L.t("Не удалось изменить сообщение"))
                                .setMessage(msg)
                                .setPositiveButton(L.t("Ок"), null)
                                .setNeutralButton(L.t("Скопировать"), (d, w) -> Ui.copy(ChatActivity.this, msg))
                                .show();
                    }
                });
            }
        }).start();
    }

    /** Заменяет вложения сообщения новым набором (после успешного изменения). */
    private void replaceMessageAttachments(long messageId, List<File> files) {
        db.deleteAttachmentsFor(messageId);
        if (files == null) return;
        for (File f : files) {
            if (f == null || !f.exists()) continue;
            AttachmentInfo ai = new AttachmentInfo();
            ai.messageId = messageId;
            ai.part = -1;
            ai.name = f.getName();
            ai.size = f.length();
            String n = f.getName().toLowerCase(Locale.ROOT);
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot + 1) : "";
            String mt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            ai.mime = mt == null ? "application/octet-stream" : mt;
            db.addAttachment(ai);
            try {
                AttachStore.storeLocal(this, db, ai, f);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Повторная отправка неотправленного сообщения по кнопке на пузыре. */
    private void retry(final MailMessage m) {
        if (m == null || m.id <= 0 || m.state != MailMessage.ST_FAILED) return;
        final Account acc = db.account(m.accountId);
        if (acc == null) {
            Toast.makeText(this, L.t("Нет аккаунта"), Toast.LENGTH_SHORT).show();
            return;
        }
        final MailGroup g = m.isGroup() ? db.group(m.threadKey) : null;
        if (m.isGroup() && g == null) {
            Toast.makeText(this, L.t("Групповой чат не настроен"), Toast.LENGTH_SHORT).show();
            return;
        }
        final List<File> files = new ArrayList<File>();
        List<AttachmentInfo> infos = db.attachments(m.id);
        boolean missing = false;
        for (AttachmentInfo ai : infos) {
            if (ai == null) continue;
            if (ai.path == null || ai.path.length() == 0
                    || !new File(ai.path).exists()) {
                missing = true;
                break;
            }
            files.add(new File(ai.path));
        }
        if (missing || (m.hasAttach && files.isEmpty())) {
            Toast.makeText(this, L.t("Вложение недоступно"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String text = retryText(m, files);
        final String to = m.isGroup()
                ? GroupChat.join(GroupChat.recipients(db, acc, g)) : m.peerEmail;
        if (to == null || to.trim().length() == 0) {
            Toast.makeText(this, L.t("Нет адреса получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String groupBody = m.isGroup()
                ? GroupChat.messageBody(this, db, g, acc, text, null, null,
                m.quoteAuthor, m.quoteText) : "";
        db.updateMessageState(m.id, MailMessage.ST_SENDING);
        load();
        final long id = m.id;
        new Thread(() -> {
            try {
                final String msgid;
                if (g != null) {
                    msgid = MailService.sendGroup(ChatActivity.this, db, acc, to, "",
                            groupBody, files, id, m.threadKey, g.groupId);
                } else {
                    msgid = MailService.send(ChatActivity.this, db, acc, to, "",
                            text, files, m.quoteAuthor, m.quoteText, id);
                }
                ui.post(() -> {
                    db.finishSend(id, msgid, MailMessage.ST_SENT);
                    load();
                });
            } catch (final Throwable e) {
                ui.post(() -> {
                    db.updateMessageState(id, MailMessage.ST_FAILED);
                    load();
                    Toast.makeText(ChatActivity.this,
                            L.t("Письмо не отправлено"), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    /** Старые версии подставляли в текст имя файла; для повтора это не текст. */
    private boolean isAutoFilenameCaption(String text, List<File> files) {
        if (text == null || files == null || files.isEmpty()) return false;
        String s = text.trim();
        if (s.length() == 0) return false;
        String names = attachNames(files);
        if (names.length() > 0
                && (s.equals("📎 " + names) || s.equals("📤 " + names))) return true;
        File first = files.get(0);
        if (first != null
                && s.equals("📤 " + first.getName() + " +" + (files.size() - 1))) return true;
        if (files.size() == 1 && first != null) {
            String n = first.getName();
            if (n.length() > 0 && s.endsWith(" " + n)) {
                String prefix = s.substring(0, s.length() - n.length() - 1).trim();
                if (prefix.equals(fileEmoji(first)) || prefix.equals("📤")) return true;
            }
        }
        return false;
    }

    private String retryText(MailMessage m, List<File> files) {
        String text = m.body == null ? "" : m.body;
        if (files.isEmpty()) return text;
        return isAutoFilenameCaption(text, files) ? "" : text;
    }

    private void send() {
        if (debugChat || holdRecording) return;
        if (editMsg != null) {
            sendEdit();
            return;
        }
        LiveSync.hurry(this, accountId);
        if (!groupChat && peerEmail.length() == 0) {
            Toast.makeText(this, L.t("Нет адреса получателя"), Toast.LENGTH_SHORT).show();
            return;
        }
        final String text = input.getText().toString().trim();
        if (text.isEmpty() && pendingAttach.isEmpty()) return;
        // Аккаунт берём из ключа ветки: <id>|<почта>. Это надёжнее extra из
        // уведомления/поиска — иначе письмо может уйти из чужого ящика.
        Account acc = null;
        if (threadKey != null) {
            int bar = threadKey.indexOf('|');
            if (bar > 0) {
                try {
                    acc = db.account(Long.parseLong(threadKey.substring(0, bar)));
                } catch (Exception ignored) {
                }
            }
        }
        if (acc == null) acc = db.account(accountId);
        if (acc == null) {
            List<Account> all = db.accounts();
            if (all.isEmpty()) {
                Toast.makeText(this, L.t("Нет аккаунта"), Toast.LENGTH_SHORT).show();
                return;
            }
            acc = all.get(0);
        }
        accountId = acc.id;
        if (groupChat) {
            group = db.group(threadKey);
            if (group == null) {
                Toast.makeText(this, L.t("Групповой чат не настроен"), Toast.LENGTH_SHORT).show();
                return;
            }
        }
        // Тема письма в DevMail не используется: на сервер уходит нейтральная
        // обложка, а в локальной истории тема не хранится.
        final String subject = "";

        final Account fAcc = acc;
        final String fSubject = subject;
        final String fText = text;
        final List<File> fAtts = new ArrayList<File>(pendingAttach);
        final String fTo = groupChat ? GroupChat.join(GroupChat.recipients(db, acc, group)) : peerEmail;
        if (groupChat && fTo.trim().length() == 0) {
            Toast.makeText(this, L.t("В чате нет участников"), Toast.LENGTH_SHORT).show();
            return;
        }
        final MailGroup fGroup = group;
        final String qAuthor;
        final String qText;
        if (replyMsg != null) {
            qAuthor = replyMsg.outgoing ? L.t("Вы")
                    : (replyMsg.peerName.length() > 0 ? replyMsg.peerName : replyMsg.peerEmail);
            qText = replyMsg.body == null ? "" : replyMsg.body;
        } else {
            qAuthor = "";
            qText = "";
        }
        final String fGroupBody = groupChat
                ? GroupChat.messageBody(ChatActivity.this, db, group, acc, text, null, null, qAuthor, qText) : "";

        // Шифрованные вложения после base64 «толстеют» на треть, а сервер режет
        // письмо по своему лимиту (25 МБ mail.ru/gmail/yandex, 20 МБ outlook).
        // Проверяем до очистки поля, чтобы текст не пропал.
        if (encOn()) {
            long total = 0;
            for (File f : fAtts) {
                if (f != null && f.exists()) total += f.length();
            }
            long limit = E2EAttach.maxRawFor(fAcc.smtpHost);
            if (total > limit) {
                Toast.makeText(this, L.t("Слишком большие вложения для шифрования: ")
                        + E2EAttach.mb(total) + L.t(" МБ, сервер примет не больше ")
                        + E2EAttach.mb(limit) + L.t(" МБ (base64 добавляет треть)"),
                        Toast.LENGTH_LONG).show();
                return;
            }
        }

        input.setText("");
        pendingAttach.clear();
        renderAttachList();
        holdSeen = false;
        setAttachTint(false);
        clearReply();

        // Сразу показываем пузырь с часами, потом обновляем галочки.
        MailMessage loc = new MailMessage();
        loc.accountId = acc.id;
        loc.folder = "SENT";
        loc.uid = -(System.currentTimeMillis());
        loc.threadKey = threadKey;
        loc.peerName = peerName;
        loc.peerEmail = groupChat ? acc.email : fTo;
        loc.subject = "";
        loc.date = System.currentTimeMillis();
        // Тело пузыря — только набранный текст. Вложения идут карточками,
        // их имена в тело не попадают.
        String body = fText;
        boolean voiceOnly = fAtts.size() == 1 && looksVoice(fAtts.get(0));
        loc.body = body;
        String snip = body.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " ").trim();
        if (snip.length() == 0 && voiceOnly) {
            snip = "🎤 " + L.t("Голосовое сообщение");
        }
        if (snip.length() > 120) snip = snip.substring(0, 120) + "…";
        loc.snippet = snip;
        loc.seen = true;
        loc.outgoing = true;
        loc.hasAttach = !fAtts.isEmpty();
        loc.quoteAuthor = qAuthor;
        loc.quoteText = qText;
        loc.state = MailMessage.ST_SENDING;
        // При включённом шифровании шифруется всё письмо: тело (даже пустое)
        // и вложения — контейнерами .bin.
        loc.enc = encOn();
        final long localId = db.insertMessage(loc);
        if (localId > 0 && !fAtts.isEmpty()) {
            // Сохраняем копии вложений локально: пузырь сразу показывает картинку
            // или голосовое с плеером, не дожидаясь синхронизации «Отправленных».
            for (File f : fAtts) {
                if (f == null || !f.exists()) continue;
                AttachmentInfo ai = new AttachmentInfo();
                ai.messageId = localId;
                ai.part = -1;
                ai.name = f.getName();
                ai.size = f.length();
                String n = f.getName().toLowerCase(Locale.ROOT);
                int dot = n.lastIndexOf('.');
                String ext = dot > 0 ? n.substring(dot + 1) : "";
                String mt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                ai.mime = mt == null ? "application/octet-stream" : mt;
                db.addAttachment(ai);
                try {
                    AttachStore.storeLocal(this, db, ai, f);
                } catch (Throwable ignored) {
                }
            }
        }
        pendingBottom = true;
        load();

        new Thread(() -> {
            try {
                final String msgid;
                if (groupChat) {
                    GroupChat.sendInvites(ChatActivity.this, db, fAcc, fGroup, false);
                    msgid = MailService.sendGroup(ChatActivity.this, db, fAcc, fTo, fSubject,
                            fGroupBody, fAtts, localId, threadKey, fGroup.groupId);
                } else {
                    msgid = MailService.send(ChatActivity.this, db, fAcc, fTo, fSubject,
                            fText, fAtts, qAuthor, qText, localId);
                }
                ui.post(() -> {
                    db.finishSend(localId, msgid, MailMessage.ST_SENT);
                    load();
                });
            } catch (final Throwable e) {
                ui.post(() -> {
                    db.updateMessageState(localId, MailMessage.ST_FAILED);
                    load();
                    String msg = String.valueOf(e.getMessage());
                    new AlertDialog.Builder(ChatActivity.this)
                            .setTitle(L.t("Письмо не отправлено"))
                            .setMessage(msg)
                            .setPositiveButton(L.t("Ок"), null)
                            .setNeutralButton(L.t("Скопировать"), (d, w) -> Ui.copy(ChatActivity.this, msg))
                            .show();
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        if (attachSheet != null) {
            attachSheet.dismiss();
            attachSheet = null;
        }
        super.onDestroy();
        VoiceView.stop();
        cancelRecording();
    }
}
