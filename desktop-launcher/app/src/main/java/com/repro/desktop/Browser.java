package com.repro.desktop;

import android.app.DownloadManager;
import android.content.Intent;
import android.net.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;

/** Браузер на системном WebView: вкладки, закладки, загрузки, вид для компьютера. */
final class Browser extends App {
    private final List<WebView> tabs = new ArrayList<>(); private WebView cur; private final String first; private LinearLayout strip; private FrameLayout page; private EditText url; private ProgressBar bar; private String mobileUa; private boolean pc; private View full; private WebChromeClient.CustomViewCallback fullCb;
    static final String[][] SEARCH = {{"Google", "https://www.google.com/search?q="}, {"Яндекс", "https://yandex.ru/search/?text="}, {"DuckDuckGo", "https://duckduckgo.com/?q="}};
    Browser(String a) { first = a; }
    @Override float[] size() { return new float[]{760, 460}; }
    @Override View create() {
        pc = d.sp.getBoolean("pc", true); LinearLayout l = U.col(d); HorizontalScrollView hs = new HorizontalScrollView(d); hs.setHorizontalScrollBarEnabled(false); strip = U.row(d); strip.setPadding(U.d(6), U.d(4), U.d(6), 0); hs.addView(strip); l.addView(hs, U.lp(U.M, U.W));
        LinearLayout b = U.row(d); b.setPadding(U.d(6), U.d(4), U.d(6), U.d(4)); b.addView(U.iconBtn(d, "back", "Назад", this::back), U.lp(32, 32)); b.addView(U.iconBtn(d, "fwd", "Вперёд", () -> { if (cur != null) cur.goForward(); }), U.lp(32, 32)); b.addView(U.iconBtn(d, "reload", "Обновить", () -> { if (cur != null) cur.reload(); }), U.lp(32, 32)); b.addView(U.iconBtn(d, "home", "Домой", () -> home(cur)), U.lp(32, 32));
        url = U.edit(d, "Адрес или запрос"); url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI); url.setSelectAllOnFocus(true); b.addView(url, U.grow(U.W)); U.onEnter(url, () -> { d.hideKeyboard(); go(url.getText().toString()); if (cur != null) cur.requestFocus(); });
        b.addView(U.iconBtn(d, "star", "В закладки", this::mark), U.lp(32, 32)); ImageView m = U.iconBtn(d, "dots", "Меню", () -> { }); m.setOnClickListener(v -> menu(m)); b.addView(m, U.lp(32, 32)); l.addView(b, U.lp(U.M, U.W));
        bar = new ProgressBar(d, null, android.R.attr.progressBarStyleHorizontal); bar.setProgressTintList(android.content.res.ColorStateList.valueOf(U.accent)); l.addView(bar, U.lp(U.M, 3)); page = new FrameLayout(d); l.addView(page, U.fill()); return l;
    }
    @Override void opened() { tab(first); }
    @Override void closed() { for (WebView v : tabs) { page.removeView(v); v.destroy(); } tabs.clear(); cur = null; if (fullCb != null) fullCb.onCustomViewHidden(); }
    private WebView tab(String a) {
        WebView v; try { v = new WebView(d); } catch (RuntimeException e) { d.note("На телефоне отключён Android System WebView, браузер без него не работает"); return null; }
        WebSettings s = v.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false); s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true); s.setSupportMultipleWindows(true); s.setMediaPlaybackRequiresUserGesture(true); s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE); s.setAllowFileAccess(a != null && a.startsWith("/")); if (mobileUa == null) mobileUa = s.getUserAgentString(); ua(v);
        v.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView x, WebResourceRequest r) { String c = r.getUrl().getScheme(); if (c == null || U.in(c, "http https about data blob file")) return false;
                if (!r.hasGesture()) return true; try { Intent i = c.equals("intent") ? Intent.parseUri(r.getUrl().toString(), Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, r.getUrl()); i.addCategory(Intent.CATEGORY_BROWSABLE); i.setComponent(null); i.setSelector(null); d.go(i); } catch (java.net.URISyntaxException ignored) { } return true; }
            @Override public void onPageStarted(WebView x, String u, android.graphics.Bitmap i) { if (x == cur) addr(u); }
            @Override public void onPageFinished(WebView x, String u) { if (x == cur) addr(u); CookieManager.getInstance().flush(); strip(); }
            @Override public boolean onRenderProcessGone(WebView x, RenderProcessGoneDetail g) { int i = tabs.indexOf(x); if (i >= 0) { page.removeView(x); tabs.remove(i); x.destroy(); if (x == cur) { cur = null; if (tabs.isEmpty()) tab(null); else pick(tabs.get(0)); } d.note("Страница заняла слишком много памяти и закрылась"); } return true; }
        });
        v.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView x, int p) { if (x == cur) { bar.setProgress(p); bar.setVisibility(p > 99 ? View.INVISIBLE : View.VISIBLE); } }
            @Override public void onReceivedTitle(WebView x, String t) { strip(); if (x == cur) w.title(t); }
            @Override public boolean onCreateWindow(WebView x, boolean dlg, boolean user, Message m) { if (!user) return false; WebView n = tab("about:blank"); if (n == null) return false; ((WebView.WebViewTransport) m.obj).setWebView(n); m.sendToTarget(); return true; }
            @Override public void onCloseWindow(WebView x) { shut(x); }
            @Override public void onShowCustomView(View x, CustomViewCallback cb) { full = x; fullCb = cb; x.setBackgroundColor(0xFF000000); ((ViewGroup) d.getWindow().getDecorView()).addView(x, new FrameLayout.LayoutParams(U.M, U.M)); }
            @Override public void onHideCustomView() { if (full != null) ((ViewGroup) full.getParent()).removeView(full); full = null; fullCb = null; }
            @Override public boolean onShowFileChooser(WebView x, ValueCallback<Uri[]> cb, FileChooserParams p) { return choose(cb); }
        });
        v.setDownloadListener((u, ag, cd, mime, len) -> download(u, ag, cd, mime)); CookieManager.getInstance().setAcceptThirdPartyCookies(v, true); tabs.add(v); page.addView(v, new FrameLayout.LayoutParams(U.M, U.M)); pick(v); if (a == null) home(v); else if (!a.equals("about:blank")) go(a); return v;
    }
    /** Своё окно выбора: файлы из «Загрузок», «Фото» и «Документов» по имени пути. */
    private boolean choose(ValueCallback<Uri[]> cb) {
        EditText e = U.edit(d, ""); e.setText(Explorer.home().getPath() + "/Download/"); LinearLayout b = U.col(d); b.addView(U.text(d, "Полный путь к файлу. Его можно скопировать из проводника.", 13, U.FG2)); b.addView(e, U.lp(U.M, U.W, 0, 8, 0, 0)); boolean[] done = {false};
        b.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() { public void onViewAttachedToWindow(View v) { } public void onViewDetachedFromWindow(View v) { U.ui(() -> { if (!done[0]) { done[0] = true; cb.onReceiveValue(null); } }); } });
        d.dialog("Какой файл отправить?", b, "Отправить", (Runnable) () -> { java.io.File f = new java.io.File(e.getText().toString().trim()); done[0] = true; if (f.isFile()) cb.onReceiveValue(new Uri[]{Files.uri(f)}); else { cb.onReceiveValue(null); d.note("Такого файла нет"); } }, "Отмена", (Runnable) () -> { }); return true;
    }
    private void ua(WebView v) { v.getSettings().setUserAgentString(pc && mobileUa != null ? mobileUa.replaceFirst("\\(Linux; [^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile ", " ").replace("Version/4.0 ", "") : mobileUa); }
    private void download(String u, String ag, String cd, String mime) {
        if (!u.startsWith("http")) { d.note("Этот файл скачать так нельзя"); return; } String n = URLUtil.guessFileName(u, cd, mime);
        d.dialog("Скачать «" + n + "»?", U.text(d, "С сайта " + Uri.parse(u).getHost() + " в папку «Загрузки».", 13, U.FG2), "Скачать", (Runnable) () -> { try { DownloadManager.Request r = new DownloadManager.Request(Uri.parse(u)).setMimeType(mime).setTitle(n).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, n).addRequestHeader("User-Agent", ag); String c = CookieManager.getInstance().getCookie(u); if (c != null) r.addRequestHeader("Cookie", c); d.getSystemService(DownloadManager.class).enqueue(r); d.note("Скачивание началось: " + n); } catch (RuntimeException e) { d.note("Скачать не удалось"); } }, "Отмена", (Runnable) () -> { });
    }
    private void pick(WebView v) { cur = v; for (WebView x : tabs) { boolean on = x == v; x.setVisibility(on ? View.VISIBLE : View.GONE); if (on) x.onResume(); else x.onPause(); } addr(v.getUrl()); if (v.getTitle() != null) w.title(v.getTitle()); strip(); }
    private void shut(WebView v) { int i = tabs.indexOf(v); if (i < 0) return; tabs.remove(i); page.removeView(v); v.destroy(); if (tabs.isEmpty()) { cur = null; w.forceClose(); return; } if (v == cur) pick(tabs.get(Math.max(0, i - 1))); else strip(); }
    private void strip() {
        strip.removeAllViews(); for (WebView v : tabs) { LinearLayout t = U.row(d); t.setPadding(U.d(10), 0, 0, 0); t.setBackground(U.press(v == cur ? U.BG2 : 0, 6)); String n = v.getTitle(); t.addView(U.one(U.text(d, n == null || n.isEmpty() ? "Новая вкладка" : n, 12.5f, v == cur ? U.FG : U.FG2)), U.lp(110, U.W)); t.setOnClickListener(x -> pick(v)); ImageView c = U.iconBtn(d, "close", "Закрыть вкладку", () -> shut(v)); t.addView(c, U.lp(28, 28)); strip.addView(t, U.lp(U.W, 30, 0, 0, 4, 0)); }
        strip.addView(U.iconBtn(d, "plus", "Новая вкладка", () -> tab(null)), U.lp(30, 30));
    }
    private void addr(String u) { if (!url.hasFocus()) url.setText(u == null || u.startsWith("about:") || u.startsWith("data:") ? "" : u); }
    private void home(WebView v) {
        if (v == null) return; String bg = String.format("#%06x", U.BG & 0xFFFFFF), fg = String.format("#%06x", U.FG & 0xFFFFFF), b2 = String.format("#%06x", U.BG2 & 0xFFFFFF); StringBuilder s = new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Новая вкладка</title><style>body{background:" + bg + ";color:" + fg + ";font:16px sans-serif;margin:24px;max-width:900px}a{display:inline-block;margin:0 8px 8px 0;padding:12px 18px;border-radius:8px;background:" + b2 + ";color:" + fg + ";text-decoration:none}</style><h2>Закладки</h2>");
        for (String x : marks()) { String[] p = x.split("\t", 2); if (p.length == 2) s.append("<a href=\"").append(android.text.TextUtils.htmlEncode(p[1])).append("\">").append(android.text.TextUtils.htmlEncode(p[0])).append("</a>"); } v.loadDataWithBaseURL("about:blank", s.toString(), "text/html", "utf-8", null); if (v == cur) { url.setText(""); }
    }
    private List<String> marks() { return new ArrayList<>(Arrays.asList(d.sp.getString("marks", "YouTube\thttps://www.youtube.com\nGoogle\thttps://www.google.com\nВикипедия\thttps://ru.wikipedia.org\nЯндекс\thttps://ya.ru\nПочта Gmail\thttps://mail.google.com\nДокументы Google\thttps://docs.google.com").split("\n"))); }
    private void mark() { if (cur == null || cur.getUrl() == null || !cur.getUrl().startsWith("http")) { d.note("Сначала откройте страницу"); return; } List<String> m = marks(); String u = cur.getUrl(); boolean had = m.removeIf(x -> x.endsWith("\t" + u)); if (!had) m.add(String.valueOf(cur.getTitle()).replace("\t", " ").replace("\n", " ") + "\t" + u); d.sp.edit().putString("marks", String.join("\n", m)).apply(); d.note(had ? "Закладка удалена" : "Закладка добавлена"); }
    static String address(String q, String engine) {
        q = q.trim(); if (q.startsWith("/")) return "file://" + Uri.encode(q, "/"); if (q.matches("(?i)(https?|file)://.*")) return q;
        if (!q.contains(" ") && (q.matches("(?i)localhost(:\\d+)?(/.*)?") || q.matches("(?iu)[\\p{L}\\d-]+(\\.[\\p{L}\\d-]+)*\\.\\p{L}{2,}(:\\d+)?([/?#].*)?") || q.matches("\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?"))) return (q.matches("\\d.*|localhost.*") ? "http://" : "https://") + q; return engine + Uri.encode(q);
    }
    private void go(String q) { if (cur == null || q.trim().isEmpty()) return; String a = address(q, SEARCH[d.sp.getInt("search", 0)][1]); if (a.startsWith("file:")) cur.getSettings().setAllowFileAccess(true); url.clearFocus(); cur.loadUrl(a); }
    private void menu(View m) {
        int[] p = new int[2]; m.getLocationOnScreen(p); d.menu(p[0], p[1] + m.getHeight(), "Новая вкладка", (Runnable) () -> tab(null), pc ? "Вид для телефона" : "Вид для компьютера", (Runnable) () -> { pc = !pc; d.sp.edit().putBoolean("pc", pc).apply(); for (WebView v : tabs) ua(v); if (cur != null) cur.reload(); }, "Найти на странице", (Runnable) () -> d.ask("Найти на странице", "", s -> { if (cur != null) cur.findAllAsync(s); }), "Следующее совпадение", (Runnable) () -> { if (cur != null) cur.findNext(true); },
            "Загрузки", (Runnable) () -> d.open("explorer", Explorer.home() + "/Download"), "Открыть в другом браузере", (Runnable) () -> { if (cur != null && cur.getUrl() != null && cur.getUrl().startsWith("http")) d.go(new Intent(Intent.ACTION_VIEW, Uri.parse(cur.getUrl()))); }, "Очистить историю и вход на сайты", (Runnable) () -> d.dialog("Очистить данные браузера?", U.text(d, "Вы выйдете со всех сайтов. Закладки останутся.", 13, U.FG2), "Очистить", (Runnable) () -> { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData(); for (WebView v : tabs) { v.clearCache(true); v.clearHistory(); } d.note("Очищено"); }, "Отмена", (Runnable) () -> { }));
    }
    @Override boolean back() { if (full != null) { if (fullCb != null) fullCb.onCustomViewHidden(); return true; } if (cur != null && cur.canGoBack()) { cur.goBack(); return true; } return false; }
    @Override boolean key(int c, KeyEvent e) { if (c == KeyEvent.KEYCODE_F5) { if (cur != null) cur.reload(); return true; } if (c == KeyEvent.KEYCODE_ESCAPE && full != null) return back(); if (!e.isCtrlPressed() || e.isAltPressed()) return false; if (c == KeyEvent.KEYCODE_T) { tab(null); return true; } if (c == KeyEvent.KEYCODE_W && cur != null) { shut(cur); return true; } if (c == KeyEvent.KEYCODE_L) { url.requestFocus(); return true; } if (c == KeyEvent.KEYCODE_R && cur != null) { cur.reload(); return true; } return false; }
}
