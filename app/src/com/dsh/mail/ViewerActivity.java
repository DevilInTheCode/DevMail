package com.dsh.mail;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebViewClient;
import android.webkit.WebView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Просмотр сообщения целиком: обычный текст — выделяемый TextView,
 * HTML-письмо — WebView с оригинальной разметкой. Нужен, чтобы можно было
 * выделить и скопировать часть письма, а не только весь текст сразу.
 */
public class ViewerActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_viewer);
        L.localize(findViewById(android.R.id.content));
        Ui.edgeToEdge(this, R.id.root);

        String title = getIntent().getStringExtra("title");
        String html = getIntent().getStringExtra("html");
        String text = getIntent().getStringExtra("text");
        if (text == null) text = "";
        if (title == null || title.trim().isEmpty()) title = L.t("Сообщение");

        ((TextView) findViewById(R.id.viewerTitle)).setText(title);
        TextView tv = (TextView) findViewById(R.id.viewerText);
        ScrollView scroll = (ScrollView) findViewById(R.id.viewerScroll);
        WebView web = (WebView) findViewById(R.id.viewerWeb);

        if (html != null && html.trim().length() > 0) {
            scroll.setVisibility(View.GONE);
            web.setVisibility(View.VISIBLE);
            final WebSettings s = web.getSettings();
            // Скрипты, фреймы и пиксели слежения вырезаны Jsoup, картинки
            // сжимаются по ширине экрана — телефонная вёрстка без горизонтального скролла.
            s.setJavaScriptEnabled(false);
            s.setBlockNetworkLoads(true);
            s.setAllowFileAccess(false);
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            web.setBackgroundColor(0xFFFFFFFF);
            web.setWebViewClient(new WebViewClient());
            final String clean = HtmlText.mobile(html);
            web.loadDataWithBaseURL(null, clean, "text/html", "UTF-8", null);

            // Внешние картинки по умолчанию не грузятся: письмо не должно
            // сообщать отправителю, что его открыли. Кнопка включает их вручную.
            final View images = findViewById(R.id.btnViewerImages);
            if (clean.toLowerCase(java.util.Locale.ROOT).contains("<img")) {
                ((TextView) images).setText("🖼  " + L.t("Загрузить изображения из письма"));
                images.setVisibility(View.VISIBLE);
                images.setOnClickListener(v -> {
                    images.setVisibility(View.GONE);
                    s.setBlockNetworkLoads(false);
                    web.loadDataWithBaseURL(null, clean, "text/html", "UTF-8", null);
                });
            }
        } else {
            tv.setText(text);
        }

        final String copyText = text;
        findViewById(R.id.btnViewerCopy).setOnClickListener(v -> {
            Ui.copy(this, copyText);
            Toast.makeText(this, L.t("Текст скопирован"), Toast.LENGTH_SHORT).show();
        });
        View back = findViewById(R.id.btnBack);
        if (back != null) back.setOnClickListener(v -> finish());
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
