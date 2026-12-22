package com.dsh.mail;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Локализация интерфейса: русский (по умолчанию) и английский.
 *
 * Тексты в коде оборачиваются в L.t(...), тексты из разметки переводятся
 * обходом дерева View сразу после setContentView (L.localize).
 */
public final class L {

    public static final String PREF = "ui";
    public static final String KEY_LANG = "lang";
    public static final String RU = "ru";
    public static final String EN = "en";

    private static volatile String lang = RU;
    private static final Map<String, String> DICT = new HashMap<String, String>();

    private L() {
    }

    static {
        DICT.put("Новые сообщения", "New messages");
        DICT.put("Непрочитанные", "Unread");
        DICT.put("Непрочитанные сообщения", "Unread messages");
        DICT.put("Аватарки из Gravatar", "Avatars from Gravatar");
        DICT.put("включены", "on");
        DICT.put("выключены", "off");
        DICT.put("Аватарки из Gravatar включены", "Avatars from Gravatar enabled");
        DICT.put("Аватарки из Gravatar выключены", "Avatars from Gravatar disabled");
        DICT.put("Поиск по чатам и письмам", "Search chats and messages");
        DICT.put("Закрепить", "Pin");
        DICT.put("Открепить", "Unpin");
        DICT.put("Без звука", "Mute");
        DICT.put("Включить звук", "Unmute");
        DICT.put("Чат закреплён", "Chat pinned");
        DICT.put("Чат откреплён", "Chat unpinned");
        DICT.put("Уведомления выключены", "Notifications muted");
        DICT.put("Уведомления включены", "Notifications unmuted");
        DICT.put("Экспорт переписки", "Export conversation");
        DICT.put("Очистить диалог", "Clear chat");
        DICT.put("Очистить диалог?", "Clear chat?");
        DICT.put("Сообщения этого диалога будут удалены на этом телефоне. Чат останется в списке, новые письма появятся здесь же.",
                "Messages in this chat will be deleted on this phone. The chat stays in the list and new mail will appear here.");
        DICT.put("Диалог очищен", "Chat cleared");
        DICT.put("Здесь пусто, сообщений пока нет.", "Nothing here, no messages yet.");
        DICT.put("Другие ящики", "Other accounts");
        DICT.put("Ответить", "Reply");
        DICT.put("Прочитано", "Mark read");
        DICT.put("Ответ из шторки", "Reply from notification");
        DICT.put("переписка с ", "conversation with ");
        DICT.put("Выгружено: ", "Exported: ");
        DICT.put("Тема: ", "Subject: ");
        DICT.put("Вложения: ", "Attachments: ");
        DICT.put("Переписка сохранена", "Conversation saved");
        DICT.put("Черновик: ", "Draft: ");
        DICT.put("Выбрано: ", "Selected: ");
        DICT.put("Отмечено прочитанным: ", "Marked read: ");
        DICT.put("Удалить выбранные чаты?", "Delete selected chats?");
        DICT.put("Будет удалено только на этом телефоне: ", "Will be deleted only on this phone: ");
        DICT.put(". На сервере письма остаются.", ". Messages stay on the server.");
        DICT.put("Перейти к дате", "Jump to date");
        DICT.put("Нет сообщений после этой даты", "No messages after this date");
        DICT.put("Поиск в переписке", "Search in conversation");
        DICT.put("Не удалось сохранить: ", "Could not save: ");
        DICT.put("Нет приложения для сохранения файла", "No app to save the file");
        DICT.put("Нечего искать", "Nothing to search");
        DICT.put("Входящие", "Inbox");
        DICT.put("Все", "All");
        DICT.put("Другое", "Other");
        DICT.put("Папка", "Folder");
        DICT.put("Ничего не найдено", "Nothing found");
        DICT.put("Попробуйте другой запрос.", "Try another query.");
        DICT.put("аккаунт не найден", "account not found");
        DICT.put("не известен адрес собеседника", "recipient address is unknown");
        DICT.put("опрос", "polling");
        DICT.put("Я", "Me");
        DICT.put("ошибка: ", "error: ");
        DICT.put(" · аккаунтов: ", " · accounts: ");
        DICT.put(" Б", " B");
        DICT.put(" КБ", " KB");
        DICT.put(" На сервере письма остаются; новые письма снова появятся в списке.", " Messages stay on the server; new mail will show up again.");
        DICT.put(" мин", " min");
        DICT.put(" писал(а):\n", " wrote:\n");
        DICT.put("%.1f МБ", "%.1f MB");
        DICT.put("(пустое сообщение)", "(empty message)");
        DICT.put("(сервер не отдал список папок)", "(server returned no folder list)");
        DICT.put(", не разобрано ", ", unparsed ");
        DICT.put(", новых ", ", new ");
        DICT.put(", отправленные ", ", sent ");
        DICT.put(", ошибок ", ", errors ");
        DICT.put(", папок: ", ", folders: ");
        DICT.put(", писем ", ", messages ");
        DICT.put(", писем: ", ", messages: ");
        DICT.put(", читаю ", ", reading ");
        DICT.put("--- причина ---", "--- reason ---");
        DICT.put(": новых ", ": new ");
        DICT.put(": писем ", ": messages ");
        DICT.put("IMAP — ВХОДЯЩИЕ", "IMAP — INCOMING");
        DICT.put("SMTP — ИСХОДЯЩИЕ", "SMTP — OUTGOING");
        DICT.put("\n  ошибка: ", "\n  error: ");
        DICT.put("\n\n---------- Пересланное сообщение ----------\n", "\n\n---------- Forwarded message ----------\n");
        DICT.put("» будет удалена только на этом телефоне.", "” will be deleted on this phone only.");
        DICT.put("АККАУНТЫ", "ACCOUNTS");
        DICT.put("Адрес почты", "Email address");
        DICT.put("Без темы", "No subject");
        DICT.put("ВХОД", "SIGN IN");
        DICT.put("Ваше сообщение", "Your message");
        DICT.put("Включите, если при проверке появляется ошибка вида «Trust anchor for certification path not found», «PKIX path building failed» или «certificate has expired». Соединение при этом остаётся зашифрованным, но приложение не проверяет, кому выдан сертификат.", "Turn on if the connection test fails with «Trust anchor for certification path not found», «PKIX path building failed» or «certificate has expired». The connection stays encrypted, but the app does not verify who the certificate was issued to.");
        DICT.put("Вложение: ", "Attachment: ");
        DICT.put("Вложения", "Attachments");
        DICT.put("Пока приложение запущено, почта проверяется в реальном времени независимо от выбранного пункта. Если система закроет приложение, проверка идёт по выбранному интервалу (Android — не чаще раза в 15 минут); после «Вручную» автопроверки нет.", "While the app is running, mail is checked in real time regardless of the selected option. If the system closes the app, checks follow the selected interval (Android runs them no more often than every 15 minutes); after choosing Manual there is no automatic check.");
        DICT.put("Входящие: ", "Inbox: ");
        DICT.put("Входящие: не найдены\n", "Inbox: not found\n");
        DICT.put("Вчера", "Yesterday");
        DICT.put("Вы", "You");
        DICT.put("Вы: ", "You: ");
        DICT.put("Где: ", "Where: ");
        DICT.put("Готовим фон…", "Preparing background…");
        DICT.put("День", "Day");
        DICT.put("Живое соединение", "Live connection");
        DICT.put("Журнал отладки", "Debug log");
        DICT.put("Уже выбран", "Already selected");
        DICT.put("Журнал пуст", "Log is empty");
        DICT.put("Загрузка вложения…", "Downloading attachment…");
        DICT.put("Загрузить", "Download");
        DICT.put("Автозагрузка сообщений", "Auto-download messages");
        DICT.put("Удалять из «Отправленных» на сервере", "Delete from Sent on server");
        DICT.put("Удалять с сервера все зашифрованные письма", "Delete all encrypted messages from the server");
        DICT.put("После получения или отправки в зашифрованных диалогах письма с сервера автоматически удаляются, все вложения любого размера автоматически загружаются в диалог.",
                "After receiving or sending in encrypted chats, messages are deleted from the server automatically; all attachments of any size are downloaded to the chat automatically.");
        DICT.put("Мои настройки", "My settings");
        DICT.put("Моя аватарка", "My avatar");
        DICT.put("Сменить мою аватарку", "Change my avatar");
        DICT.put("Убрать мою аватарку", "Remove my avatar");
        DICT.put("Моё имя в чате", "My name in chat");
        DICT.put("Введите имя", "Enter a name");
        DICT.put("Имя обновлено", "Name updated");
        DICT.put("Аватарка убрана", "Avatar removed");
        DICT.put("Выйти из группы", "Leave group");
        DICT.put("Выйти из группы?", "Leave group?");
        DICT.put("Выйти", "Leave");
        DICT.put("Вы будете удалены из группы у всех участников. Переписка на этом телефоне будет удалена.",
                "You will be removed from the group for all participants. The conversation on this phone will be deleted.");
        DICT.put("Вы вышли из группы", "You left the group");
        DICT.put("Не удалось выйти из группы. Проверьте соединение.",
                "Could not leave the group. Check your connection.");
        DICT.put("вкл", "on");
        DICT.put("выкл", "off");
        DICT.put("Камера", "Camera");
        DICT.put("Включить", "Enable");
        DICT.put("Отправленные", "Sent");
        DICT.put("Копия удалена с сервера: ", "Copy deleted from server: ");
        DICT.put("Не удалось удалить копию: ", "Could not delete the copy: ");
        DICT.put("После отправки письмо будет удалено из папки «Отправленные» на сервере. "
                + "В приложении копия останется. Если сервер не поддерживает удаление, "
                + "письмо останется в «Отправленных».", "After sending, the message will be deleted from the Sent folder on the server. "
                + "The copy in the app stays. If the server does not support deletion, "
                + "the message remains in Sent.");
        DICT.put("Подробный журнал писем", "Detailed mail log");
        DICT.put("вкл", "on");
        DICT.put("выкл", "off");
        DICT.put("Журнал писем: подробно", "Mail log: detailed");
        DICT.put("Журнал писем: кратко", "Mail log: brief");
        DICT.put("Обслуживание", "Maintenance");
        DICT.put("ЖУРНАЛ", "JOURNAL");
        DICT.put("ПАМЯТЬ", "MEMORY");
        DICT.put("Максимальный размер кеша", "Maximum cache size");
        DICT.put("Срок хранения файлов", "File retention");
        DICT.put("Без ограничений", "Unlimited");
        DICT.put("ГБ", "GB");
        DICT.put("1 день", "1 day");
        DICT.put("1 неделя", "1 week");
        DICT.put("1 месяц", "1 month");
        DICT.put("Сохранить на диск", "Save to disk");
        DICT.put("ТЕМА", "THEME");
        DICT.put("ЯЗЫК", "LANGUAGE");
        DICT.put("ПОЧТА", "MAIL");
        DICT.put("Открыть журнал отладки", "Open debug log");
        DICT.put("Очистить журнал", "Clear log");
        DICT.put("Очистить журнал?", "Clear the log?");
        DICT.put("Все записи журнала будут удалены. Письма и аккаунты не затрагиваются.",
                "All log entries will be deleted. Messages and accounts are not affected.");
        DICT.put("Журнал очищен", "Log cleared");
        DICT.put("Не удалось очистить журнал", "Could not clear the log");
        DICT.put("Писем с нераспознанным адресом: ", "Messages with unrecognized address: ");
        DICT.put(". Они собраны в ветки «Неизвестный отправитель» и «Скрытые получатели». Подробности — в новом журнале писем.",
                ". They are grouped into “Unknown sender” and “Hidden recipients” threads. See the new mail log for details.");
        DICT.put("Все", "All");
        DICT.put("Все аккаунты", "All accounts");
        DICT.put("Аккаунт", "Account");
        DICT.put("Мои аккаунты", "My accounts");
        DICT.put("Поделиться в DevMail", "Share with DevMail");
        DICT.put("КОМУ ОТПРАВИТЬ", "SEND TO");
        DICT.put("Новый адрес…", "New address…");
        DICT.put("Поиск контакта", "Search contact");
        DICT.put("Контактов пока нет — используйте «Новый адрес…»",
                "No contacts yet — use “New address…”");
        DICT.put("Нечего отправить", "Nothing to send");
        DICT.put("Файл: ", "File: ");
        DICT.put("Файлов: ", "Files: ");
        DICT.put("Неизвестный отправитель", "Unknown sender");
        DICT.put("Скрытые получатели", "Hidden recipients");
        DICT.put("Без имени", "No name");
        DICT.put("Отправитель не распознан", "Sender not recognized");
        DICT.put("Письмо", "Message");
        DICT.put("Письмо перечитано", "Message re-read");
        DICT.put("Пропущено письмо", "Message skipped");
        DICT.put("Удалено пустых писем без заголовков: ", "Removed empty messages without headers: ");
        DICT.put("пустые заголовки и текст", "empty headers and body");
        DICT.put("не удалось прочитать", "could not read it");
        DICT.put("  (raw не сохранён)", "  (raw not saved)");
        DICT.put(", исправлено ", ", repaired ");
        DICT.put("Нет адреса получателя", "No recipient address");
        DICT.put("Вложение: ", "Attachment: ");
        DICT.put("У этого письма нет адреса отправителя — ответить нельзя. Подробности в журнале отладки.",
                "This message has no sender address — you can't reply. See the debug log for details.");
        DICT.put("Готовим файл…", "Preparing file…");
        DICT.put("Аккаунтов пока нет.\nДобавьте ящик, чтобы получать почту.",
                "No accounts yet.\nAdd a mailbox to receive mail.");
        DICT.put("Очистить кеш вложений", "Clear attachment cache");
        DICT.put("Удалить все скачанные вложения из писем?", "Delete all downloaded attachments?");
        DICT.put("Кеш уже пуст", "Cache is already empty");
        DICT.put("Письма и переписка останутся на месте — вложения можно будет скачать заново.",
                "Mail and conversations stay in place — attachments can be downloaded again.");
        DICT.put("Очистить", "Clear");
        DICT.put("Освобождено", "Freed");
        DICT.put("Двойной тап или щипок — масштаб", "Double tap or pinch to zoom");
        DICT.put("Нажмите на фото, чтобы сменить", "Tap the photo to change it");
        DICT.put("Написать", "Message");
        DICT.put("Копировать адрес", "Copy address");
        DICT.put("Удалить фото", "Remove photo");
        DICT.put("Фото удалено", "Photo removed");
        DICT.put("Аватарка обновлена", "Avatar updated");
        DICT.put("Не удалось сохранить фото", "Could not save the photo");
        DICT.put("Не удалось открыть галерею", "Could not open the gallery");
        DICT.put("Адрес скопирован", "Address copied");
        DICT.put("Аккаунт", "Account");
        DICT.put("В этом аккаунте пока нет писем", "No messages in this account yet");
        DICT.put("До 160 КБ, изображения плохого качества", "Up to 160 KB, low quality images");
        DICT.put("До 640 КБ, изображения среднего качества", "Up to 640 KB, medium quality images");
        DICT.put("До 5 МБ", "Up to 5 MB");
        DICT.put("До 25 МБ", "Up to 25 MB");
        DICT.put("Вложение сохранено", "Attachment saved");
        DICT.put("Закрыть", "Close");
        DICT.put("Запись журнала", "Log entry");
        DICT.put("Запуск", "Launch");
        DICT.put("Изображение", "Image");
        DICT.put("Итог", "Result");
        DICT.put("Каждые ", "Every ");
        DICT.put("Каждые 15 минут", "Every 15 minutes");
        DICT.put("Каждые 30 минут", "Every 30 minutes");
        DICT.put("Каждые 5 минут", "Every 5 minutes");
        DICT.put("Каждые 60 минут", "Every 60 minutes");
        DICT.put("Киберпанк", "Cyberpunk");
        DICT.put("Класс: ", "Class: ");
        DICT.put("Кому: адрес", "To: address");
        DICT.put("Копировать", "Copy");
        DICT.put("Копировать текст", "Copy text");
        DICT.put("Логин (обычно адрес)", "Login (usually the address)");
        DICT.put("Мгновенно (постоянное соединение)", "Instant (persistent connection)");
        DICT.put("Меняется только на этом телефоне, письма и адрес не затрагиваются.", "Changes on this phone only; messages and the address are untouched.");
        DICT.put("Нажмите, чтобы выбрать", "Tap to choose");
        DICT.put("Название (например, Работа)", "Name (e.g. Work)");
        DICT.put("Название чата", "Chat name");
        DICT.put("Не удалось открыть выбор файла", "Could not open the file picker");
        DICT.put("Не удалось открыть: ", "Could not open: ");
        DICT.put("Не удалось подключиться", "Connection failed");
        DICT.put("Не удалось поставить фон: ", "Could not set the background: ");
        DICT.put("Не удалось прочитать файл", "Could not read the file");
        DICT.put("Не удалось сохранить аккаунт", "Could not save the account");
        DICT.put("Нет аккаунта", "No account");
        DICT.put("Нет приложения галереи", "No gallery app found");
        DICT.put("Нет приложения для этого файла", "No app can open this file");
        DICT.put("Нет приложения камеры", "No camera app found");
        DICT.put("Новая почта", "New mail");
        DICT.put("Новое письмо", "New message");
        DICT.put("Новых писем: ", "New messages: ");
        DICT.put("Письма по чатам: имя собеседника и текст сообщения", "Chat notifications: contact name and message text");
        DICT.put("Журнал отладки включён", "Debug log enabled");
        DICT.put("Журнал отладки выключен", "Debug log disabled");
        DICT.put("Ночь", "Night");
        DICT.put("Ок", "OK");
        DICT.put("От: ", "From: ");
        DICT.put("Отключить", "Turn off");
        DICT.put("Открыть с помощью", "Open with");
        DICT.put("Отмена", "Cancel");
        DICT.put("Отметить непрочитанным", "Mark as unread");
        DICT.put("Отметить прочитанным", "Mark as read");
        DICT.put("Отправка…", "Sending…");
        DICT.put("Отправленные: ", "Sent: ");
        DICT.put("Отправлено", "Sent");
        DICT.put("Отчёт о падении", "Crash report");
        DICT.put("Очистить", "Clear");
        DICT.put("Очистить журнал", "Clear log");
        DICT.put("Очистить журнал?", "Clear the log?");
        DICT.put("Ошибка", "Error");
        DICT.put("Ошибка письма", "Message error");
        DICT.put("Ошибка подключения", "Connection error");
        DICT.put("Ошибка синхронизации", "Sync error");
        DICT.put("Ошибка: ", "Error: ");
        DICT.put("ПРОВЕРКА ПОЧТЫ", "CHECKING MAIL");
        DICT.put("Падение", "Crash");
        DICT.put("Папка", "Folder");
        DICT.put("Папки: ", "Folders: ");
        DICT.put("Пароль", "Password");
        DICT.put("Переименовать", "Rename");
        DICT.put("Переименовать чат", "Rename chat");
        DICT.put("Переписка с «", "Chat with “");
        DICT.put("Переслать", "Forward");
        DICT.put("Письма этого аккаунта тоже будут удалены.", "Messages of this account will be deleted too.");
        DICT.put("Письмо не отправлено", "Message not sent");
        DICT.put("Подключение работает ✓", "Connection works ✓");
        DICT.put("Помечено непрочитанным", "Marked as unread");
        DICT.put("Почта проверяется в реальном времени", "Mail is checked in real time");
        DICT.put("Прикрепить", "Attach");
        DICT.put("Принимать все сертификаты", "Accept all certificates");
        DICT.put("Принимать сертификаты и повторить", "Accept certificates and retry");
        DICT.put("Проверить соединение", "Test connection");
        DICT.put("Проверка ок", "Test OK");
        DICT.put("Проверка почты", "Mail check");
        DICT.put("Проверяем соединение…", "Testing connection…");
        DICT.put("СЕРТИФИКАТ СЕРВЕРА", "SERVER CERTIFICATE");
        DICT.put("Сбой синхронизации", "Sync failure");
        DICT.put("Сбросить", "Reset");
        DICT.put("Сегодня", "Today");
        DICT.put("Синхронизация…", "Syncing…");
        DICT.put("Скопировано", "Copied");
        DICT.put("Скопировать", "Copy");
        DICT.put("Сначала добавьте аккаунт", "Add an account first");
        DICT.put("Соединение", "Connection");
        DICT.put("Сообщение: ", "Message: ");
        DICT.put("Сохранено", "Saved");
        DICT.put("Сохранить", "Save");
        DICT.put("Старт", "Start");
        DICT.put("ТЕМА", "THEME");
        DICT.put("Текст письма", "Message text");
        DICT.put("Тема", "Subject");
        DICT.put("Тема оформления", "Appearance");
        DICT.put("Новый контакт", "New contact");
        DICT.put("Принять контакт", "Accept contact");
        DICT.put("Заблокировать", "Block");
        DICT.put("Заблокировать контакт?", "Block this contact?");
        DICT.put("Чат исчезнет из списка, уведомления по нему приходить не будут.",
                "The chat will disappear from the list and notifications will stop.");
        DICT.put("Контакт принят", "Contact accepted");
        DICT.put("Контакт заблокирован", "Contact blocked");
        DICT.put("Фон списка", "Chat list background");
        DICT.put("Применить", "Apply");
        DICT.put("Повернуть", "Rotate");
        DICT.put("Затемнение", "Darken");
        DICT.put("Прикреплено: ", "Attached: ");
        DICT.put("Тяните за углы, чтобы обрезать. Затем можно повернуть, затемнить и применить.",
                "Drag the corners to crop. Then rotate, darken and apply.");
        DICT.put("Прозрачность плиток", "Tile transparency");
        DICT.put("Как в теме", "Follow theme");
        DICT.put("Графит", "Graphite");
        DICT.put("Чёрный", "Black");
        DICT.put("Тёмно-синий", "Dark blue");
        DICT.put("Тёмно-зелёный", "Dark green");
        DICT.put("Бордо", "Burgundy");
        DICT.put("Фиолетовый", "Purple");
        DICT.put("Заблокированные", "Blocked");
        DICT.put("Черный список", "Blacklist");
        DICT.put("Черный список пуст", "Blacklist is empty");
        DICT.put("Заблокированные контакты появятся здесь.", "Blocked contacts will appear here.");
        DICT.put("Разблокировать", "Unblock");
        DICT.put("Разблокировать контакт?", "Unblock this contact?");
        DICT.put("Контакт разблокирован", "Contact unblocked");
        DICT.put("Нет заблокированных контактов", "No blocked contacts");
        DICT.put("Выбрать изображение", "Choose image");
        DICT.put("изображение", "image");
        DICT.put("Разблокировать всех", "Unblock all");
        DICT.put("Разблокировать всех?", "Unblock all?");
        DICT.put("Будет разблокировано контактов: ", "Contacts to unblock: ");
        DICT.put("Контакты разблокированы", "Contacts unblocked");
        DICT.put("Только вручную", "Manual only");
        DICT.put("Убрать фон", "Remove background");
        DICT.put("Удалить", "Delete");
        DICT.put("Удалить (локально)", "Delete (locally)");
        DICT.put("Удалить аккаунт", "Delete account");
        DICT.put("Удалить аккаунт?", "Delete account?");
        DICT.put("Удалить все записи отладки. Письма в почте не затрагиваются.", "Delete all debug entries. Mail is not affected.");
        DICT.put("Удалить сообщение?", "Delete message?");
        DICT.put("Удалить чат локально", "Delete chat locally");
        DICT.put("Удалить чат?", "Delete chat?");
        DICT.put("Удаляется только на этом телефоне, на сервере письмо остаётся.", "Deleted on this phone only; the message stays on the server.");
        DICT.put("Укажите IMAP-сервер", "Enter the IMAP server");
        DICT.put("Укажите SMTP-сервер", "Enter the SMTP server");
        DICT.put("Укажите адрес получателя", "Enter the recipient address");
        DICT.put("Укажите адрес почты", "Enter the email address");
        DICT.put("Укажите логин", "Enter the login");
        DICT.put("Укажите пароль", "Enter the password");
        DICT.put("Фон убран", "Background removed");
        DICT.put("Фон установлен", "Background set");
        DICT.put("Фон чата установлен", "Chat background set");
        DICT.put("Голосовое сообщение", "Voice message");
        DICT.put("🎤  Голосовое сообщение", "🎤  Voice message");
        DICT.put("🎤 Голосовое сообщение", "🎤 Voice message");
        DICT.put("Стоп", "Stop");
        DICT.put("Отправить", "Send");
        DICT.put("Идёт запись. Нажмите «Стоп», затем «Отправить».",
                "Recording. Tap Stop, then Send.");
        DICT.put("Прослушайте и отправьте или отмените.", "Listen, then send or cancel.");
        DICT.put("Запись слишком короткая", "Recording is too short");
        DICT.put("Не удалось начать запись: ", "Could not start recording: ");
        DICT.put("Запись не получилась", "Recording failed");
        DICT.put("Голосовое прикреплено — нажмите «Отправить»",
                "Voice message attached — tap Send");
        DICT.put("Нет разрешения на микрофон", "No microphone permission");
        DICT.put("Фон чата", "Chat background");
        DICT.put("Фон чата из галереи", "Chat background from gallery");
        DICT.put("Цитата", "Quote");
        DICT.put("Чат удалён", "Chat deleted");
        DICT.put("ЯЩИК", "MAILBOX");
        DICT.put("вложение", "attachment");
        DICT.put("вложение не найдено в письме", "attachment not found in the message");
        DICT.put("вручную", "manual");
        DICT.put("входящие", "inbox");
        DICT.put("входящие (", "inbox (");
        DICT.put("вчера", "yesterday");
        DICT.put("исходящ", "outgoing");
        DICT.put("исходящие", "sent");
        DICT.put("каждые ", "every ");
        DICT.put("мгновенно", "instant");
        DICT.put("не задан IMAP-сервер", "IMAP server not set");
        DICT.put("не задан SMTP-сервер", "SMTP server not set");
        DICT.put("не нашёл папку входящих. Папки на сервере: ", "inbox folder not found. Folders on the server: ");
        DICT.put("не удалось получить папки: ", "could not get folders: ");
        DICT.put("не удалось прочитать изображение", "could not read the image");
        DICT.put("неверный логин или пароль", "invalid login or password");
        DICT.put("отправлен", "sent");
        DICT.put("отправленные", "sent");
        DICT.put("отправлено", "sent");
        DICT.put("ошибки синхронизации и подключения", "sync and connection errors");
        DICT.put("папка не найдена", "folder not found");
        DICT.put("письмо не сохранено целиком", "message not saved completely");
        DICT.put("синхронизация", "sync");
        DICT.put("черновик", "draft");
        DICT.put("это не картинка", "this is not an image");
        DICT.put("📄  Файл", "📄  File");
        DICT.put("📎 Прикрепить", "📎 Attach");
        DICT.put("📷  Снимок с камеры", "📷  Camera photo");
        DICT.put("🖼  Изображение из галереи", "🖼  Image from gallery");
        DICT.put("Чаты", "Chats");
        DICT.put("Настройки", "Settings");
        DICT.put("Пока пусто", "Nothing here yet");
        DICT.put("Добавьте аккаунт в настройках и обновите.", "Add an account in Settings and refresh.");
        DICT.put("+ Добавить аккаунт", "+ Add account");
        DICT.put("Сообщение", "Message");
        DICT.put("Аккаунт", "Account");
        DICT.put("ЯЗЫК", "LANGUAGE");
        // Сквозное шифрование
        DICT.put("Шифрование", "Encryption");
        DICT.put("Включить шифрование", "Turn encryption on");
        DICT.put("Выключить шифрование", "Turn encryption off");
        DICT.put("Шифрование включено", "Encryption on");
        DICT.put("Шифрование выключено", "Encryption off");
        DICT.put("Шифрование включено: письма в этом чате уходят только в зашифрованном виде.",
                "Encryption is on: messages in this chat are sent encrypted only.");
        DICT.put("Ключ есть, шифрование выключено — письма уходят как обычные.",
                "A key exists but encryption is off — messages are sent as plain mail.");
        DICT.put("Ключ не настроен. Покажите свой QR-код или отправьте ссылку — собеседник получит ключ и сможет открыть диалог.",
                "No key yet. Show your QR code or send the invite link so your contact gets the key and opens the chat.");
        DICT.put("Сначала обменяйтесь ключами: QR-код или ссылка",
                "Exchange keys first: QR code or invite link");
        DICT.put("Показать мой QR-код", "Show my QR code");
        // Шифрование вложений
        DICT.put("нет ключа шифрования", "no encryption key");
        DICT.put("файл не найден", "file not found");
        DICT.put("пустой файл", "empty file");
        DICT.put("Не удалось зашифровать письмо", "Could not encrypt the message");
        DICT.put("Вложения больше ", "Attachments are bigger than ");
        DICT.put(" МБ — сервер не пропустит письмо после шифрования и base64",
                " MB — the server will reject the message after encryption and base64");
        DICT.put("Слишком большие вложения для шифрования: ",
                "Attachments are too big to encrypt: ");
        DICT.put(" МБ, сервер примет не больше ", " MB, the server accepts at most ");
        DICT.put(" МБ (base64 добавляет треть)", " MB (base64 adds a third)");
        DICT.put("Файлы диалога", "Chat files");
        DICT.put("\uD83D\uDCBE  Сохранить все файлы", "\uD83D\uDCBE  Save all files");
        DICT.put("\u2197  Поделиться всеми файлами", "\u2197  Share all files");
        DICT.put("В этом чате нет файлов", "No files in this chat");
        DICT.put("Открыть", "Open");
        DICT.put("Сохранить на устройстве", "Save to device");
        DICT.put("Поделиться", "Share");
        DICT.put("Поделиться видео", "Share video");
        DICT.put("Загрузка…", "Loading…");
        DICT.put("Пауза", "Pause");
        DICT.put("Не удалось поделиться: ", "Could not share: ");
        DICT.put("Сохранить все", "Save all");
        DICT.put("Сохраняю файлы…", "Saving files…");
        DICT.put("Сохранено файлов: ", "Files saved: ");
        DICT.put("Не удалось сохранить: ", "Could not save: ");
        DICT.put("Сохранено в ", "Saved to ");
        DICT.put("Готовлю файлы…", "Preparing files…");
        DICT.put("Готовлю файл…", "Preparing file…");
        DICT.put("Не удалось подготовить файлы: ", "Could not prepare files: ");
        DICT.put("Поделиться файлами", "Share files");
        DICT.put("Поделиться файлом", "Share file");
        DICT.put("Нет приложения для отправки", "No app to share with");
        DICT.put("Нет разрешения на запись в память", "No permission to write to storage");
        DICT.put("Поделиться ссылкой", "Share invite link");
        DICT.put("Скопировать ключ шифрования", "Copy encryption key");
        DICT.put("Ключ шифрования скопирован", "Encryption key copied");
        DICT.put("Сканировать QR-код", "Scan QR code");
        DICT.put("Вставить из буфера", "Paste from clipboard");
        DICT.put("Сбросить ключ", "Reset key");
        DICT.put("Сбросить ключ шифрования?", "Reset encryption key?");
        DICT.put("Старые зашифрованные письма без ключа не прочитать. Новый ключ придётся заново передать собеседнику.",
                "Old encrypted messages can't be read without the key. You will need to share the new key again.");
        DICT.put("Ключ сброшен", "Key reset");
        DICT.put("Ключ создан — передайте его собеседнику",
                "Key created — pass it to your contact");
        DICT.put("Ключ принят — диалог зашифрован", "Key accepted — chat is encrypted");
        DICT.put("Мой QR-код", "My QR code");
        DICT.put("Собеседник сканирует код в DevMail — и диалог с вами становится зашифрованным. Тот же ключ можно отправить ссылкой.",
                "Your contact scans this code in DevMail and the chat becomes encrypted. The same key can be sent as a link.");
        DICT.put("Не удалось построить QR-код", "Could not build the QR code");
        DICT.put("Отправить ссылку", "Send link");
        DICT.put("Скопировать ссылку", "Copy link");
        DICT.put("Ссылка-приглашение скопирована", "Invite link copied");
        DICT.put("Ссылка-приглашение не распознана", "Invite link not recognized");
        DICT.put("Приглашение в зашифрованный диалог DevMail",
                "Invite to an encrypted DevMail chat");
        DICT.put("Ключ шифрования DevMail", "DevMail encryption key");
        DICT.put("Отправить ссылку-приглашение", "Send invite link");
        DICT.put("В буфере нет ссылки-приглашения", "No invite link in the clipboard");
        DICT.put("В буфере нет ссылки-приглашения или ключа", "No invite link or key in the clipboard");
        DICT.put("Зашифрованное сообщение", "Encrypted message");
        DICT.put("Наведите камеру на QR-код из DevMail", "Point the camera at a DevMail QR code");
        DICT.put("Наведите камеру на QR-код", "Point the camera at a QR code");
        DICT.put("Нет доступа к камере — можно выбрать картинку из галереи",
                "No camera access — you can pick an image from the gallery");
        DICT.put("Из галереи", "From gallery");
        DICT.put("Отмена", "Cancel");
        DICT.put("Не удалось распознать код", "Could not recognize the code");
        DICT.put("Распознаю код…", "Recognizing the code…");
        DICT.put("Не удалось открыть картинку", "Could not open the image");
        DICT.put("Нет приложения для выбора картинки", "No app to pick an image");
        DICT.put("Камера не найдена", "Camera not found");
        DICT.put("Камера недоступна", "Camera unavailable");
        DICT.put("Камера не поддерживает нужный режим", "Camera does not support the required mode");
        DICT.put("Не удалось включить камеру", "Could not start the camera");
        DICT.put("Закрыть", "Close");
        DICT.put("Сначала добавьте аккаунт", "Add an account first");
        DICT.put("Проверить обновления", "Check for updates");
        DICT.put("Сообщить о проблеме", "Report a problem");
        DICT.put("Передать привет", "Say hello");
        DICT.put("Изменить", "Edit");
        DICT.put("Редактирование", "Editing");
        DICT.put("изм.", "ed.");
        DICT.put("Сначала завершите редактирование", "Finish editing first");
        DICT.put("Сообщение не может быть пустым", "Message cannot be empty");
        DICT.put("Не удалось изменить сообщение", "Could not edit message");
        DICT.put("Удалить у собеседника", "Delete for the other person");
        DICT.put("Удалить у собеседника?", "Delete for the other person?");
        DICT.put("Сообщение исчезнет у собеседника. У вас оно останется полупрозрачным.",
                "The message will disappear for the other person. Yours will stay semi-transparent.");
        DICT.put("Запрос на удаление отправлен", "Delete request sent");
        DICT.put("Удаление у собеседника", "Delete for the other person");
        DICT.put("Не удалось отправить запрос на удаление: ", "Could not send delete request: ");
        DICT.put("Не удалось отправить запрос на удаление", "Could not send delete request");
        DICT.put("Очистить у собеседника", "Clear for the other person");
        DICT.put("Запрос на очистку отправлен", "Clear request sent");
        DICT.put("Очистка у собеседника", "Clear for the other person");
        DICT.put("Не удалось отправить запрос на очистку: ", "Could not send clear request: ");
        DICT.put("Не удалось отправить запрос на очистку", "Could not send clear request");
        DICT.put("Сообщить", "Report");
        DICT.put("Код скопирован. Сообщите о проблеме по ссылке.",
                "The code has been copied. Report the problem using the link.");
        DICT.put("Проверяю обновления…", "Checking for updates…");
        DICT.put("Проверяю обновления", "Checking for updates");
        DICT.put("Не удалось проверить обновления: ", "Could not check for updates: ");
        DICT.put("У вас последняя версия ", "You have the latest version ");
        DICT.put("Доступно обновление", "Update available");
        DICT.put("Текущая версия: ", "Current version: ");
        DICT.put("Новая версия: ", "New version: ");
        DICT.put("Установить поверх — переписка и настройки сохранятся.",
                "Install over the current version — chats and settings are kept.");
        DICT.put("Скачать", "Download");
        DICT.put("Позже", "Later");
        DICT.put("Ссылки-приглашения", "Invite links");
        DICT.put("Обработчик ссылок работает", "Link handler works");
        DICT.put("Система не открыла ссылку", "System did not open the link");
        DICT.put("Скопировать адрес", "Copy address");
        DICT.put("Использовать маскировку", "Use masking");
        DICT.put("Маскировать заголовки", "Mask headers");
        DICT.put("Русские рабочие фразы", "Russian work phrases");
        DICT.put("Русские фразы природа", "Russian nature phrases");
        DICT.put("English work words", "English work words");
        DICT.put("English nature words", "English nature words");
        DICT.put("Маскировка выключена", "Masking off");
        DICT.put("Маскировка: ", "Masking: ");
        DICT.put("Письма будут выглядеть как обычные фразы: «Инженер отправил новый отчёт». Команда маскировки уйдёт собеседнику автоматически, ключ менять не нужно.",
                "Messages will look like ordinary phrases. The masking command is sent to the other side automatically; the key stays the same.");
        DICT.put("Маскировка включена — команда отправляется собеседнику",
                "Masking on — the command is being sent to the other side");
        DICT.put("Маскировка выключена — команда отправляется собеседнику",
                "Masking off — the command is being sent to the other side");
        DICT.put("В ссылку также входит режим маскировки.",
                "The link also carries the masking mode.");
        DICT.put("Не удалось замаскировать письмо", "Could not mask the message");
        DICT.put("Ссылка скопирована — откройте её в DevMail",
                "Link copied — open it in DevMail");
        DICT.put("Ссылка скопирована", "Link copied");
        DICT.put("Новых писем нет", "No new mail");
        DICT.put("HTML-письмо с тепловой картой", "HTML email with heat map");
        DICT.put("Метки BEGIN/END заменяются случайными строками; текст остаётся зашифрованным AES-256-GCM.",
                "BEGIN/END markers are replaced with random lines; the text stays encrypted with AES-256-GCM.");
        DICT.put("Без маскировки: блок AES-256-GCM в классических метках BEGIN DEVMAIL MESSAGE / END DEVMAIL MESSAGE. Заголовки не шифруются — этот режим понимает ПК.",
                "No masking: an AES-256-GCM block with the classic BEGIN DEVMAIL MESSAGE / END DEVMAIL MESSAGE markers. Headers are not encrypted — this is the PC-compatible mode.");
        DICT.put("Письмо будет выглядеть как деловой отчёт с цветной тепловой картой. Ключ у собеседника уже есть — новая ссылка не нужна.",
                "The message will look like a business report with a colour heat map. The other side already has the key — no new link is needed.");
        DICT.put("Письмо не влезло в тепловую карту — отправлено обычным шифрованным блоком",
                "Message did not fit into the heat map — sent as a regular encrypted block");
        DICT.put("Не удалось замаскировать письмо", "Could not mask the message");
        DICT.put("Нет связи", "No connection");
        DICT.put("таймаут подключения", "connection timed out");
        DICT.put("сервер не найден", "server not found");
        DICT.put("соединение отклонено", "connection refused");
        DICT.put("нет связи", "no connection");
        DICT.put("Нет связи с почтовым сервером. Проверьте интернет или VPN.", "No connection to the mail server. Check your internet or VPN.");
        DICT.put("Выделить и копировать", "Select and copy");
        DICT.put("Просмотреть HTML", "View HTML");
        DICT.put("Текст скопирован", "Text copied");
        DICT.put("новых UID: ", "new UIDs: ");
        DICT.put("Фото", "Photo");
        DICT.put("Файл", "File");
        DICT.put("Галерея", "Gallery");
        DICT.put("Музыка", "Music");
        DICT.put("Голосовое", "Voice");
        DICT.put("Загружаю галерею…", "Loading gallery…");
        DICT.put("Загружаю музыку…", "Loading music…");
        DICT.put("На телефоне нет фотографий", "No photos on this phone");
        DICT.put("На телефоне нет музыки", "No music on this phone");
        DICT.put("Аудиофайл", "Audio file");
        DICT.put("Разрешите доступ к медиа, чтобы выбрать вложения.",
                "Allow media access to choose attachments.");
        DICT.put("Выберите файлы с телефона", "Choose files from this phone");
        DICT.put("Можно выбрать несколько документов сразу.", "You can pick several documents at once.");
        DICT.put("Открыть проводник", "Open file manager");
        DICT.put("Не удалось воспроизвести", "Could not play");
        DICT.put("Нет доступа к медиа. Разрешите его в настройках приложения.",
                "No media access. Allow it in the app settings.");
        DICT.put("Можно прикрепить не больше 10 файлов", "You can attach at most 10 files");
        DICT.put("Видео", "Video");
        DICT.put("Все изображения", "All images");
        DICT.put("Папки", "Folders");
        DICT.put("Загружаю видео…", "Loading videos…");
        DICT.put("На телефоне нет видео", "No videos on this phone");
        DICT.put("Видеофайл", "Video file");
        DICT.put("Воспроизвести", "Play");
        DICT.put("GIF играет в чате — нажмите Play", "GIF plays in chat — tap Play");
        DICT.put("Видео играет в чате — нажмите Play", "Video plays in chat — tap Play");
        DICT.put("ВИДЕОКРУЖКИ", "VIDEO NOTES");
        DICT.put("Видеокружок", "Video note");
        DICT.put("Камера видеокружков", "Video note camera");
        DICT.put("Качество видеокружков", "Video note quality");
        DICT.put("Низкое", "Low");
        DICT.put("Среднее", "Medium");
        DICT.put("Высокое", "High");
        DICT.put("Передняя", "Front");
        DICT.put("Задняя", "Back");
        DICT.put("Видеокружок играет в чате — нажмите Play", "Video note plays in chat — tap Play");
        DICT.put("Обычное сообщение", "Text message");
        DICT.put("Видеокружок прикреплён", "Video note attached");
        DICT.put("Не удалось открыть GIF", "Could not open GIF");
        DICT.put("Файл не найден", "File not found");
        DICT.put("Видео не найдено", "Video not found");
        DICT.put("Не удалось воспроизвести видео", "Could not play video");
        DICT.put("Камера не найдена", "Camera not found");
        DICT.put("Камера не запустилась", "Camera did not start");
        DICT.put("Не удалось записать видео: ", "Could not record video: ");
        DICT.put("Отпустите кнопку — кружок прикрепится", "Release the button to attach the video note");
        DICT.put("Не удалось открыть выбор видео", "Could not open video picker");
        DICT.put("Нужны разрешения на камеру и микрофон", "Camera and microphone permissions are required");
        DICT.put("Группа", "Group");
        DICT.put("Групповой чат", "Group chat");
        DICT.put("Новый чат", "New chat");
        DICT.put("Название чата", "Chat name");
        DICT.put("Например: Семья", "For example: Family");
        DICT.put("Аккаунт", "Account");
        DICT.put("Создать чат", "New group chat");
        DICT.put("Написать письмо", "New email");
        DICT.put("Участники", "Members");
        DICT.put("Добавить участников", "Add members");
        DICT.put("Разослать приглашение", "Resend invite");
        DICT.put("Приглашение в чат", "Group chat invite");
        DICT.put("Приглашение отправлено: ", "Invite sent: ");
        DICT.put("Отправляем приглашение участникам…", "Sending invites…");
        DICT.put("Участники добавлены", "Members added");
        DICT.put("Не удалось пригласить ", "Could not invite ");
        DICT.put("Пропущено приглашение (нет шифрования): ", "Invite skipped (no encryption): ");
        DICT.put("Нет диалогов с шифрованием", "No chats with encryption");
        DICT.put("Нет общего ключа группы", "Group key is missing");
        DICT.put("Групповой чат не настроен", "Group chat is not configured");
        DICT.put("В чате нет участников", "No members in this chat");
        DICT.put("Выберите хотя бы один диалог", "Select at least one chat");
        DICT.put("Введите название чата", "Enter a chat name");
        DICT.put("Выберите диалоги с настроенным шифрованием. В группу попадут только они.", "Pick chats with encryption enabled. Only they will join the group.");
        DICT.put("Выберите участников из диалогов. В группу попадут только контакты с шифрованием.", "Pick members from chats. Only contacts with encryption will join the group.");
        DICT.put("В группе шифрование обязательно", "Encryption is required in a group chat");
        DICT.put("Группа шифруется общим ключом. Новые участники получают его в приглашении.", "The group uses a shared key. New members receive it in the invite.");
        DICT.put("Маскировка общая для всей группы. После изменения участникам автоматически уходят новые приглашения.", "Masking is shared by the whole group. New invites are sent automatically after a change.");
        DICT.put("Маскировка обновлена — участникам отправляются приглашения", "Masking updated — sending invites to members");
        DICT.put("Нераспознанное групповое письмо", "Unrecognized group message");
        DICT.put("Новое название увидят все участники чата.", "The new name is visible to all members.");
        DICT.put("Маскировка", "Masking");
        DICT.put("Маскировка не подошла — отправлено ", "Masking failed — sent ");
        DICT.put("Участников: ", "Members: ");
        DICT.put("Чат создан", "Chat created");
        DICT.put("Реакция", "React");
        DICT.put("Убрать реакцию", "Remove reaction");
        DICT.put("Не удалось обновить состав: ", "Could not update members: ");
        DICT.put("Не удалось отправить реакцию: ", "Could not send reaction: ");
        DICT.put("Оформление группы", "Group appearance");
        DICT.put("Сменить аватарку", "Change photo");
        DICT.put("Сменить фон", "Change background");
        DICT.put("Аватарка группы", "Group photo");
        DICT.put("Аватарка обновлена", "Photo updated");
        DICT.put("Не удалось сохранить фото", "Could not save photo");
        DICT.put("Не удалось сохранить фон", "Could not save background");
        DICT.put("Изменения сохранены", "Changes saved");
        DICT.put("Создать зашифрованный диалог", "New encrypted chat");
        DICT.put("Поделитесь своей ссылкой или QR-кодом. Собеседник откроет её в DevMail — и вы получите зашифрованный диалог без ручной передачи ключа.",
                "Share your link or QR code. The other person opens it in DevMail and you get an encrypted chat without exchanging a key by hand.");
        DICT.put("Если такой же ссылкой поделились с вами, вставьте её из буфера обмена или отсканируйте QR-код собеседника.",
                "If someone shared a link like this with you, paste it from the clipboard or scan their QR code.");
        DICT.put("Отсканировать QR-код", "Scan QR code");
        DICT.put("Вставить ссылку из буфера", "Paste link from clipboard");
        DICT.put("Отправляем запрос на сопряжение…", "Sending pairing request…");
        DICT.put("Такой диалог уже есть", "This chat already exists");
        DICT.put("Запрос отправлен. Диалог готов.", "Request sent. Your chat is ready.");
        DICT.put("Диалог уже существует", "The chat already exists");
        DICT.put("Диалог создан по ссылке быстрого сопряжения.", "Chat created from a quick pairing link.");
        DICT.put("Диалог создан по ссылке быстрого сопряжения. Ключ шифрования отправлен собеседнику.",
                "Chat created from a quick pairing link. The encryption key has been sent.");
        DICT.put("Не удалось создать диалог", "Could not create the chat");
        DICT.put("Не удалось отправить запрос на сопряжение", "Could not send the pairing request");
        DICT.put("Контакт заблокирован", "This contact is blocked");
        DICT.put("Это ваша собственная ссылка", "This is your own link");
        DICT.put("Участник", "Participant");
        DICT.put("Название группы изменено на «%s» (%s)", "Group name changed to \"%s\" (%s)");
        DICT.put("Участник %s теперь называется «%s»", "%s is now called \"%s\"");
        DICT.put("Аватарка участника %s обновлена", "%s updated their photo");
        DICT.put("Участник %s убрал аватарку", "%s removed their photo");
        DICT.put("Аватарка группы обновлена (%s)", "Group photo updated (%s)");
        DICT.put("Аватарка группы убрана (%s)", "Group photo removed (%s)");
        DICT.put("Фон группы изменён (%s)", "Group background changed (%s)");
        DICT.put("Фон группы убран (%s)", "Group background removed (%s)");
        DICT.put("Участник %s добавил нового участника", "%s added a new participant");
        DICT.put("Участник %s добавил: %s", "%s added: %s");
        DICT.put("Участник %s вышел из группы", "%s left the group");
        DICT.put("Собеседник выключил маскировку", "The other side turned masking off");
        DICT.put("Собеседник включил или изменил маскировку", "The other side turned on or changed masking");
        DICT.put("Не удалось отправить команду маскировки: ", "Could not send the masking command: ");
        DICT.put("по умолчанию", "default");
        DICT.put("Вернуть стандартный фон", "Restore the default background");
        DICT.put("Стандартный фон восстановлен", "Default background restored");
        DICT.put("Повторить", "Retry");
        DICT.put("Доставлено: ", "Delivered: ");
        DICT.put("Прочитано: ", "Read: ");
        DICT.put("Отчёт ещё не получен", "No receipt yet");
        DICT.put("Прочтение", "Read receipt");
        DICT.put("Не удалось отправить отчёт о прочтении: ", "Could not send the read receipt: ");
        DICT.put("Отчёты о прочтении", "Read receipts");
        DICT.put("Отчёт о прочтении", "Read receipt");
        DICT.put("Всегда отчёты о прочтении", "Always send read receipts");
        DICT.put("Отчёты для этого контакта включены", "Receipts for this contact are on");
        DICT.put("Отчёты для этого контакта выключены", "Receipts for this contact are off");
        DICT.put("Собеседник видит, когда вы получили и прочитали письмо, если включена эта опция.", "The other side can see when you received and read a message when this option is on.");
        DICT.put("В личных зашифрованных диалогах приложение сообщает собеседнику, когда вы прочитали письмо. Выключите, чтобы не отправлять отчёт о прочтении.", "In encrypted one-to-one chats the app tells the other side when you have read a message. Turn this off to stop sending read receipts.");
        DICT.put("Вложение недоступно", "Attachment is unavailable");
        DICT.put("Доставка", "Delivery");
        DICT.put("Не удалось отправить подтверждение: ",
                "Could not send the delivery receipt: ");
        DICT.put("Отчёты о доставке", "Delivery receipts");
        DICT.put("В личных зашифрованных диалогах приложение автоматически отвечает техническим письмом. Выключите, чтобы не отправлять собеседнику подтверждение доставки.",
                "In encrypted one-to-one chats the app automatically replies with a technical receipt. Turn this off to stop sending delivery confirmations to the other side.");
    }

    public static void init(Context c) {
        try {
            lang = c.getSharedPreferences(PREF, 0).getString(KEY_LANG, RU);
        } catch (Throwable t) {
            lang = RU;
        }
        applyLocale();
    }

    public static String lang() {
        return lang;
    }

    public static boolean isEn() {
        return EN.equals(lang);
    }

    public static void setLang(Context c, String code) {
        lang = EN.equals(code) ? EN : RU;
        try {
            SharedPreferences p = c.getSharedPreferences(PREF, 0);
            p.edit().putString(KEY_LANG, lang).apply();
        } catch (Throwable ignored) {
        }
        applyLocale();
    }

    /** Системные даты и форматы — на языке интерфейса. */
    public static void applyLocale() {
        try {
            Locale.setDefault(isEn() ? Locale.US : new Locale("ru", "RU"));
        } catch (Throwable ignored) {
        }
    }

    /** Перевод строки на выбранный язык. */
    public static String t(String ru) {
        if (ru == null) return null;
        if (!isEn()) return ru;
        String v = DICT.get(ru);
        return v == null ? ru : v;
    }

    /** Перевод подписей, заданных в разметке (text/hint). */
    public static void localize(View root) {
        if (root == null) return;
        try {
            if (root instanceof EditText) {
                CharSequence h = ((EditText) root).getHint();
                if (h != null) {
                    String tr = t(h.toString());
                    if (!tr.equals(h.toString())) ((EditText) root).setHint(tr);
                }
            }
            if (root instanceof TextView) {
                CharSequence tx = ((TextView) root).getText();
                if (tx != null) {
                    String tr = t(tx.toString());
                    if (!tr.equals(tx.toString())) ((TextView) root).setText(tr);
                }
            }
            if (root instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) root;
                for (int i = 0; i < g.getChildCount(); i++) localize(g.getChildAt(i));
            }
        } catch (Throwable ignored) {
        }
    }
}
