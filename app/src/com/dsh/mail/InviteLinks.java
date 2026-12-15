package com.dsh.mail;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Кликабельные ссылки-приглашения в тексте письма.
 *
 * Штатный Linkify не знает про devmail://, поэтому ссылка в пузыре выглядела
 * обычным текстом и не открывалась. Здесь свои шаблоны: devmail://invite…,
 * qmail://invite…, devmail:invite… (некоторые клиенты съедают «//») и обычные
 * http(s)-ссылки (в том числе на страницу релизов).
 */
final class InviteLinks {

    private static final Pattern LINK = Pattern.compile(
            "(?i)((?:devmail|qmail):(?://)?(?:invite|q|quick)\\?[^\\s<>\"']+|https?://[^\\s<>\"']+)");

    private InviteLinks() {
    }

    /** Размечает ссылки и включает переход по ним. Возвращает тот же текст. */
    static CharSequence apply(final Context ctx, final TextView tv, CharSequence text) {
        if (text == null) return "";
        SpannableStringBuilder sb;
        if (text instanceof Spannable) {
            sb = new SpannableStringBuilder(text);
        } else {
            sb = new SpannableStringBuilder(text.toString());
        }
        final int accent = Ui.attr(ctx, R.attr.c_accent);
        Matcher m = LINK.matcher(sb);
        boolean found = false;
        while (m.find()) {
            final String url = m.group(1);
            int start = m.start(1);
            int end = m.end(1);
            sb.setSpan(new ClickableSpan() {
                @Override
                public void onClick(View widget) {
                    open(ctx, url);
                }

                @Override
                public void updateDrawState(TextPaint ds) {
                    ds.setColor(accent);
                    ds.setUnderlineText(true);
                }
            }, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            found = true;
        }
        if (found) {
            tv.setMovementMethod(LinkMovementMethod.getInstance());
            tv.setHighlightColor(Color.TRANSPARENT);
        }
        return sb;
    }

    private static void open(Context ctx, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            Ui.copy(ctx, url);
            Toast.makeText(ctx, L.t("Ссылка скопирована — откройте её в DevMail"),
                    Toast.LENGTH_LONG).show();
        }
    }
}
