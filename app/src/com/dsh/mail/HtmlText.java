package com.dsh.mail;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * HTML писем: вырезаем опасное и следящее, достаём чистый текст для превью,
 * а для просмотра собираем мобильную вёрстку под ширину экрана.
 */
public final class HtmlText {

    private HtmlText() {
    }

    private static final String TRACK_STYLE = "(?is).*(display\\s*:\\s*none|visibility\\s*:\\s*hidden|"
            + "opacity\\s*:\\s*0(\\.0+)?\\b|max-height\\s*:\\s*0\\b|width\\s*:\\s*[01]px|"
            + "height\\s*:\\s*[01]px).*";

    /** Убирает то, что не должно попадать в текст или исполняться. */
    public static String clean(String html) {
        if (html == null || html.length() == 0) return "";
        try {
            Document d = parseClean(html);
            // Цитаты из Gmail/Yahoo/Thunderbird: div с классом → blockquote, чтобы
            // Android-парсер дал QuoteSpan и Quoted.style подсветил цитируемый текст.
            for (Element e : d.select("div.gmail_quote, div.yahoo_quote, div.moz-cite-prefix")) {
                e.tagName("blockquote");
            }
            return layout(d.body().html());
        } catch (Throwable e) {
            return legacyClean(html);
        }
    }

    /** Чистый текст для превью в списке чатов и для уведомлений. */
    public static String text(String html) {
        if (html == null || html.length() == 0) return "";
        try {
            return parseClean(html).text().replace('\u00A0', ' ').trim();
        } catch (Throwable e) {
            return legacyClean(html).replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        }
    }

    /** HTML для WebView: без скриптов, следящих пикселей и с мобильной вёрсткой. */
    public static String mobile(String html) {
        if (html == null || html.length() == 0) return "";
        try {
            Document d = parseClean(html);
            for (Element img : d.select("img")) {
                img.removeAttr("width");
                img.removeAttr("height");
                img.attr("style", "max-width:100%!important;height:auto!important;"
                        + "display:block;margin:6px 0;");
            }
            for (Element t : d.select("table")) {
                t.removeAttr("width");
                t.removeAttr("height");
                t.attr("style", "max-width:100%!important;width:100%!important;"
                        + "border-collapse:collapse;table-layout:fixed;");
            }
            for (Element td : d.select("td,th")) {
                td.removeAttr("width");
                td.removeAttr("height");
                td.attr("style", "max-width:100%!important;word-wrap:break-word;overflow-wrap:anywhere;");
            }
            for (Element p : d.select("p,div,pre,blockquote")) {
                String st = p.attr("style");
                p.attr("style", (st.length() == 0 ? "" : st + ";")
                        + "max-width:100%!important;word-wrap:break-word;overflow-wrap:anywhere;");
            }
            // Фиксированные ширины в inline-стилях сильнее нашей таблицы стилей,
            // поэтому убираем их у блочных элементов, оставляя max-width.
            for (Element e : d.select("body,div,table,td,th,center")) {
                String st = e.attr("style");
                if (st.length() == 0) continue;
                st = st.replaceAll("(?i)(^|;)\\s*(?:min-)?width\\s*:[^;]*;?", "$1");
                e.attr("style", st);
            }
            d.select("meta[name=viewport]").remove();
            d.head().prependElement("meta").attr("name", "viewport")
                    .attr("content", "width=device-width, initial-scale=1, maximum-scale=3");
            d.head().appendElement("style").appendText(
                    "html,body{width:100%!important;max-width:100%!important;margin:0!important;"
                            + "padding:0!important;background:#fff;color:#111;overflow-x:hidden!important;}"
                            + "body{padding:10px 12px 24px!important;font:16px/1.45 -apple-system,"
                            + "Roboto,sans-serif!important;overflow-wrap:anywhere!important;"
                            + "word-wrap:break-word!important;}"
                            + "*,*::before,*::after{max-width:100%!important;box-sizing:border-box!important;}"
                            + "table,td,th,div,img,p,span{min-width:0!important;}"
                            + "table{width:100%!important;max-width:100%!important;table-layout:fixed!important;}"
                            + "td,th,div,p,span{white-space:normal!important;overflow-wrap:anywhere!important;"
                            + "word-wrap:break-word!important;}"
                            + "img{max-width:100%!important;height:auto!important;}"
                            + "pre{white-space:pre-wrap!important;word-wrap:break-word!important;}"
                            + "blockquote{margin:0 0 0 6px;padding-left:10px;border-left:3px solid #d0d0d0;"
                            + "color:#555;}"
                            + "a{color:#2b6cb0;overflow-wrap:anywhere;}");
            return d.outerHtml();
        } catch (Throwable e) {
            return legacyClean(html);
        }
    }

    private static Document parseClean(String html) {
        Document d = Jsoup.parse(html == null ? "" : html);
        // Скрипты, фреймы, формы и служебные узлы не нужны ни в тексте, ни в WebView.
        d.select("script,style,head,title,iframe,frame,frameset,object,embed,applet,form,input,"
                + "button,select,textarea,link,base,svg,canvas,noscript").remove();
        removeTrackers(d);
        for (Element e : d.getAllElements()) {
            for (Attribute attr : new java.util.ArrayList<Attribute>(e.attributes().asList())) {
                String key = attr.getKey().toLowerCase(java.util.Locale.ROOT);
                if (key.startsWith("on")) e.removeAttr(attr.getKey());
            }
            String href = e.attr("href");
            if (href != null && href.trim().toLowerCase(java.util.Locale.ROOT).startsWith("javascript:")) {
                e.removeAttr("href");
            }
        }
        return d;
    }

    /** Скрытые элементы и пиксели отслеживания (1×1, display:none, opacity:0). */
    private static void removeTrackers(Document d) {
        Elements imgs = d.select("img");
        for (Element img : imgs) {
            String style = img.attr("style");
            String w = img.attr("width").trim();
            String h = img.attr("height").trim();
            boolean tiny = ("1".equals(w) || "0".equals(w) || "1".equals(h) || "0".equals(h))
                    || (isNumeric(w) && smallNumber(w))
                    || (isNumeric(h) && smallNumber(h));
            if (tiny || (style.length() > 0 && style.matches(TRACK_STYLE))) {
                img.remove();
            }
        }
        for (Element e : d.select("[style]")) {
            if (!e.tagName().equals("img") && e.attr("style").matches(TRACK_STYLE)
                    && e.select("img").isEmpty()) {
                e.remove();
            }
        }
    }

    private static boolean smallNumber(String s) {
        try {
            return Long.parseLong(s) <= 2;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isNumeric(String s) {
        if (s == null || s.length() == 0) return false;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return false;
        }
        return true;
    }

    /**
     * Возвращает блочную разметку в текст с переносами: Android-парсер HTML не делает
     * переводов строк для таблиц и div, поэтому чек/квитанция превращалась в одну строку.
     */
    public static String layout(String html) {
        if (html == null || html.length() == 0) return "";
        String s = html;
        s = s.replaceAll("(?is)<br\\s*/?>", "<br>");
        s = s.replaceAll("(?is)</t[dh]\\s*>", " ");
        s = s.replaceAll("(?is)</tr\\s*>", "<br>");
        s = s.replaceAll("(?is)</(div|p|li|ul|ol|h[1-6]|header|footer|section|article|table)\\s*>", "<br>");
        // Закрывающий blockquote сохраняем (с переносом), чтобы цитата не «съедала»
        // весь остаток письма: QuoteSpan должен закончиться на своей границе.
        s = s.replaceAll("(?is)</blockquote\\s*>", "<br></blockquote>");
        s = s.replaceAll("(?is)(<br>\\s*){3,}", "<br><br>");
        return s;
    }

    /** Старая regex-чистка: аварийный путь, если Jsoup почему-то не смог разобрать письмо. */
    private static String legacyClean(String html) {
        String s = html;
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?is)<head\\b[^>]*>.*?</head\\s*>", " ");
        s = s.replaceAll("(?is)<(style|script|title)\\b[^>]*>.*?</\\1\\s*>", " ");
        s = s.replaceAll("(?is)<(style|script)\\b[^>]*>.*$", " ");
        s = s.replaceAll("(?is)</?(style|script|head)\\b[^>]*>", " ");
        s = s.replaceAll("(?is)<div[^>]*class=\"[^\"]*(gmail_quote|yahoo_quote|moz-cite-prefix)[^\"]*\"[^>]*>",
                "<blockquote>");
        return layout(s);
    }
}
