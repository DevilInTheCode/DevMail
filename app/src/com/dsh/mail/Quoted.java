package com.dsh.mail;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.QuoteSpan;
import android.text.style.StyleSpan;

import java.util.ArrayList;
import java.util.List;

/**
 * Оформление цитат в письме: ответы «> текст», блок «On ... wrote:» и HTML &lt;blockquote&gt;
 * получают серый фон, наклонный шрифт и цветную полоску слева — видно, что это цитата,
 * а не отдельное сообщение.
 */
public final class Quoted {

    private Quoted() {
    }

    public static CharSequence style(Context ctx, CharSequence in) {
        if (in == null || in.length() == 0) return in;
        SpannableStringBuilder sb;
        int quoteColor = Ui.attr(ctx, R.attr.c_accent);
        int text2 = Ui.attr(ctx, R.attr.c_text2);
        int bar = Ui.dp(ctx, 3);
        int gap = Ui.dp(ctx, 10);
        if (in instanceof Spanned) {
            sb = new SpannableStringBuilder(in);
            QuoteSpan[] existing = sb.getSpans(0, sb.length(), QuoteSpan.class);
            if (existing.length > 0) {
                for (QuoteSpan q : existing) {
                    int start = sb.getSpanStart(q);
                    int end = sb.getSpanEnd(q);
                    if (start < 0 || end <= start) continue;
                    sb.removeSpan(q);
                    sb.setSpan(new QuoteLineSpan(quoteColor, bar, gap), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new ForegroundColorSpan(text2), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new BackgroundColorSpan(0x14000000), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                return sb;
            }
        }
        sb = new SpannableStringBuilder(in);
        String text = in.toString();
        List<int[]> ranges = plainRanges(text);
        if (ranges.isEmpty()) return in;
        for (int[] r : ranges) {
            if (r[1] <= r[0]) continue;
            sb.setSpan(new QuoteLineSpan(quoteColor, bar, gap), r[0], r[1],
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(text2), r[0], r[1],
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new BackgroundColorSpan(0x14000000), r[0], r[1],
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.ITALIC), r[0], r[1],
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** Диапазоны цитат в обычном тексте: строки с «>» и всё после «... wrote:». */
    private static List<int[]> plainRanges(String t) {
        List<int[]> out = new ArrayList<int[]>();
        int n = t.length();
        int pos = 0;
        int quoteStart = -1;
        while (pos <= n) {
            int nl = t.indexOf('\n', pos);
            int lineEnd = nl < 0 ? n : nl;
            String line = t.substring(pos, lineEnd);
            String tr = line.trim();
            boolean header = isQuoteHeader(tr);
            boolean gt = tr.startsWith(">");
            if (header) {
                if (quoteStart < 0) quoteStart = pos;
            } else if (gt) {
                if (quoteStart < 0) quoteStart = pos;
            } else if (quoteStart >= 0) {
                // Пустая строка внутри цитаты — ещё цитата; обычный текст закрывает блок.
                if (tr.length() > 0) {
                    out.add(new int[]{quoteStart, pos});
                    quoteStart = -1;
                }
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        if (quoteStart >= 0 && quoteStart < n) out.add(new int[]{quoteStart, n});
        return out;
    }

    private static boolean isQuoteHeader(String line) {
        if (line.length() == 0) return false;
        String low = line.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("-----original message-----")
                || low.startsWith("-----исходное сообщение-----")
                || low.startsWith("-----пересылаемое сообщение-----")
                || low.startsWith("---------- пересылаемое")) return true;
        if (low.contains("wrote:") || low.contains("написал:") || low.contains("написала:")) {
            return line.length() < 400;
        }
        return false;
    }
}
