package gg.tunneldeck.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.*;

/** 内置 WebView 面板：不再甩给外部浏览器，localhost 明文已按域名放行。 */
public class PanelActivity extends Activity {

    public static final String EXTRA_PATH = "path";
    private WebView web;
    private TextView tvMsg;
    private String url;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || path.isEmpty()) path = "/__bt/";
        url = "http://127.0.0.1:" + WebPanel.port(this) + path;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF3F6F8);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(26), dp(14), dp(14));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0E7E58, 0xFF17A673});
        g.setCornerRadii(new float[]{0, 0, 0, 0, dp(18), dp(18), dp(18), dp(18)});
        bar.setBackground(g);
        bar.setElevation(dp(5));
        TextView t = text("轻隧面板 · Web", 16, Color.WHITE, true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(t);
        Button back = smallBtn("返回");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        Button refresh = smallBtn("刷新");
        refresh.setOnClickListener(v -> load());
        bar.addView(refresh);
        root.addView(bar, lp(-1, -2));

        tvMsg = text("", 11, 0xFF8A99A5, false);
        tvMsg.setPadding(dp(14), dp(8), dp(14), dp(6));
        root.addView(tvMsg, lp(-1, -2));

        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView view, int code, String desc, String failing) {
                tvMsg.setText("页面加载失败：" + desc + " · 点「刷新」重试，或先到首页点「启动全部」");
            }
            @Override public void onPageFinished(WebView view, String u) {
                tvMsg.setText("已连接 " + u + " · 5 秒自动刷新");
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        load();
    }

    private void load() {
        tvMsg.setText("正在连接本机面板…");
        // 面板可能刚被前台服务拉起，失败时给一次自动重试
        if (!WebPanel.alive()) {
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(() -> web.loadUrl(url), 1200);
        } else {
            web.loadUrl(url);
        }
    }

    @Override protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    private Button smallBtn(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setPadding(dp(9), dp(6), dp(9), dp(6));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(0x33FFFFFF);
        b.setBackground(g);
        b.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams p = lp(-2, -2);
        p.setMargins(dp(6), 0, 0, 0);
        b.setLayoutParams(p);
        return b;
    }
    private TextView text(String s, int size, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(c);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
}
