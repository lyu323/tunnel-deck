package gg.tunneldeck.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import org.json.JSONObject;

/** 面板式主界面：渐变顶栏 + 状态横幅 + 胶囊导航 + 卡片 KPI + 底部 Dock。 */
public class MainActivity extends Activity {

    private static final String[] NAV = {
            "首页", "网站", "隧道", "文件", "监控", "日志", "终端", "设置"
    };
    private static final String[] NAV_ICON = {
            "\u25C9", "\u25A6", "\u21C4", "\u2637", "\u25B1", "\u2630", "\u276E", "\u2699"
    };
    private static final int[] DOCK_PAGES = {0, 1, 2, 4, 7};
    private static final int GREEN = 0xFF17A673;
    private static final int GREEN_DARK = 0xFF0E7E58;
    private static final int INK = 0xFF1F2D36;
    private static final int MUTED = 0xFF8A99A5;
    private static final int BG = 0xFFF3F6F8;
    private static final int LINE = 0xFFE9EFF3;

    private LinearLayout navRow, content, dock;
    private TextView tvStatus, tvBanner, tvDiag;
    private LinearLayout bannerBox;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int current = 0;
    private String lastSig = "";

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            JSONObject s = CoreService.snapshot();
            String sig = s.optString("panel") + "|" + s.optString("nginx") + "|" +
                    s.optString("php") + "|" + s.optString("db") + "|" +
                    s.optString("tunnel") + "|" + s.optString("official") + "|" +
                    s.optString("link") + "|" + s.optString("hits");
            refreshStatus(s);
            // 只在真实状态变化时重绘，避免每 2 秒闪烁、丢滚动位置
            if (!sig.equals(lastSig)) { lastSig = sig; render(current); }
            ui.postDelayed(this, 2000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        root.addView(header(), lp(-1, -2));
        root.addView(statusBanner(), lp(-1, -2));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setPadding(dp(14), dp(12), dp(14), dp(2));
        navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(navRow, new HorizontalScrollView.LayoutParams(-2, -2));
        root.addView(hs, lp(-1, -2));
        buildNav();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(6), dp(14), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        dock = buildDock();
        root.addView(dock, lp(-1, -2));
        setContentView(root);

        Intent svc = new Intent(this, CoreService.class).setAction(CoreService.ACTION_START);
        startForegroundService(svc);
        render(0);
        ui.post(ticker);
    }

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(ticker); ui.post(ticker); }
    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(ticker); }

    // ---------------- 顶部 ----------------
    private View header() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(18), dp(30), dp(16), dp(18));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{GREEN_DARK, GREEN});
        g.setCornerRadii(new float[]{0, 0, 0, 0, dp(20), dp(20), dp(20), dp(20)});
        box.setBackground(g);
        box.setElevation(dp(6));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = text("轻隧面板", 20, Color.WHITE, true);
        TextView s = text("无 root · 内网穿透运维面板", 11, 0xFFD6F2E7, false);
        s.setPadding(0, dp(3), 0, 0);
        txt.addView(t); txt.addView(s);
        box.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

        tvStatus = text("● 启动中", 11, Color.WHITE, true);
        tvStatus.setPadding(dp(11), dp(7), dp(11), dp(7));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setColor(0x33FFFFFF);
        pill.setStroke(1, 0x55FFFFFF);
        tvStatus.setBackground(pill);
        box.addView(tvStatus);
        return box;
    }

    /** 常驻状态横幅：开始时刻 / 已运行 / 最近诊断，不随切页消失。 */
    private View statusBanner() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(11));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFF0FAF6);
        g.setCornerRadius(dp(16));
        g.setStroke(1, 0xFFCDEBDD);
        c.setBackground(g);
        c.setElevation(dp(3));
        bannerBox = c;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = text("\u25CF", 12, GREEN, true);
        dot.setPadding(0, 0, dp(8), 0);
        row.addView(dot);
        tvBanner = text("○ 未运行", 13, 0xFF2C4A3E, true);
        tvBanner.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(tvBanner);
        c.addView(row);

        tvDiag = text("", 11, 0xFFC0632B, true);
        tvDiag.setPadding(0, dp(5), 0, 0);
        tvDiag.setSingleLine(true);
        tvDiag.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.addView(tvDiag);
        return c;
    }

    private void refreshStatus(JSONObject s) {
        if (tvStatus == null || tvBanner == null) return;
        boolean on = "运行中".equals(s.optString("panel"));
        tvStatus.setText(on ? "● 运行中" : "○ 未运行");
        tvStatus.setTextColor(on ? 0xFFE8FFF4 : 0xFFECEFF1);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(on ? 0xFFF0FAF6 : 0xFFFFF6EC);
        bg.setStroke(1, on ? 0xFFCDEBDD : 0xFFF3DCC0);
        bannerBox.setBackground(bg);
        String up = s.optString("uptime", "—");
        tvBanner.setText(on ? "● 运行中 · " + up : "○ 未运行");

        String problem = s.optString("issue", "");
        if (problem.isEmpty()) {
            tvDiag.setVisibility(View.GONE);
        } else {
            tvDiag.setVisibility(View.VISIBLE);
            tvDiag.setText("\u26A0 " + (problem.length() > 40 ? problem.substring(0, 40) : problem));
        }
    }

    private void buildNav() {
        navRow.removeAllViews();
        for (int i = 0; i < NAV.length; i++) {
            final int idx = i;
            TextView c = chip(NAV_ICON[i] + "  " + NAV[i], i == current);
            c.setOnClickListener(v -> render(idx));
            LinearLayout.LayoutParams p = lp(-2, -2);
            p.setMargins(0, 0, dp(8), 0);
            navRow.addView(c, p);
        }
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(s, 12, on ? Color.WHITE : 0xFF5D6E79, on);
        t.setPadding(dp(13), dp(9), dp(13), dp(9));
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(20));
        GradientDrawable gp = new GradientDrawable();
        gp.setCornerRadius(dp(20));
        if (on) {
            g.setColors(new int[]{GREEN, GREEN_DARK});
            gp.setColors(new int[]{GREEN_DARK, 0xFF0A6849});
            g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            gp.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            t.setElevation(dp(4));
        } else {
            g.setColor(Color.WHITE);
            g.setStroke(1, LINE);
            gp.setColor(0xFFE7F1F4);
            gp.setStroke(1, 0xFFC9DCE3);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, gp);
        states.addState(new int[]{}, g);
        t.setBackground(states);
        return t;
    }

    private LinearLayout buildDock() {
        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.HORIZONTAL);
        d.setPadding(dp(10), dp(9), dp(10), dp(18));
        d.setElevation(dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadii(new float[]{dp(18), dp(18), dp(18), dp(18), 0, 0, 0, 0});
        g.setStroke(1, LINE);
        d.setBackground(g);
        for (int pi : DOCK_PAGES) {
            final int idx = pi;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(5), dp(4), dp(3));
            item.setBackground(dockBg(false));
            TextView ic = text(NAV_ICON[pi], 16, idx == 0 ? GREEN : MUTED, true);
            ic.setGravity(Gravity.CENTER);
            TextView lb = text(NAV[pi], 10, idx == 0 ? GREEN : MUTED, idx == 0);
            lb.setGravity(Gravity.CENTER);
            item.addView(ic); item.addView(lb);
            item.setOnClickListener(v -> render(idx));
            d.addView(item, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return d;
    }

    private GradientDrawable dockBg(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(on ? 0xFFE7F7F0 : Color.TRANSPARENT);
        return g;
    }

    private void syncNav(int idx) {
        buildNav();
        for (int i = 0; i < dock.getChildCount(); i++) {
            LinearLayout it = (LinearLayout) dock.getChildAt(i);
            boolean on = DOCK_PAGES[i] == idx;
            it.setBackground(dockBg(on));
            ((TextView) it.getChildAt(0)).setTextColor(on ? GREEN : MUTED);
            ((TextView) it.getChildAt(1)).setTextColor(on ? GREEN : MUTED);
        }
    }

    // ---------------- 页面 ----------------
    private void render(int idx) {
        current = idx;
        syncNav(idx);
        content.removeAllViews();
        content.addView(sectionTitle(NAV_ICON[idx] + "  " + NAV[idx]));
        JSONObject s = CoreService.snapshot();
        switch (idx) {
            case 0: home(s); break;
            case 1: sites(s); break;
            case 2: tunnels(s); break;
            case 3: files(s); break;
            case 4: monitor(s); break;
            case 5: logs(); break;
            case 6: terminal(); break;
            default: settings();
        }
        content.addView(new View(this), lp(-1, dp(8)));
    }

    private void home(JSONObject s) {
        content.addView(kpiGrid(new String[][]{
                {"面板服务", s.optString("panel", "停止"), "\u25C9", "#17A673"},
                {"Nginx", s.optString("nginx", "未内置"), "\u25A6", "#2E8BD6"},
                {"隧道进程", s.optString("tunnel", "未运行"), "\u21C4", "#E58A2B"},
                {"访问次数", s.optString("hits", "0"), "\u25B1", "#8B62D6"}
        }));
        content.addView(actions(new String[]{"\u25B6 启动全部", "\u25A0 停止全部", "\u29C9 打开面板", "\u2398 复制地址"},
                new Runnable[]{
                        () -> act(CoreService.ACTION_START_ALL),
                        () -> act(CoreService.ACTION_STOP_ALL),
                        () -> openPanel(),
                        () -> copy("http://127.0.0.1:" + WebPanel.port(this) + "/__bt/")
                }));
        content.addView(rowsCard("运行明细", new String[][]{
                {"公网链路", s.optString("link", "未探测")},
                {"官方状态", s.optString("official", "未同步")},
                {"节点", s.optString("node", "—")},
                {"本机端口", s.optString("ports", "—")}
        }, "\u2630", "#2E8BD6"));
    }

    private void sites(JSONObject s) {
        content.addView(actions(new String[]{"\u25B6 启动站点", "\u25A0 停止站点", "\u21BB 重载", "\u229E 批量绑定"},
                new Runnable[]{
                        () -> act(CoreService.ACTION_START_STACK),
                        () -> act(CoreService.ACTION_STOP_STACK),
                        () -> act(CoreService.ACTION_RELOAD_NGINX),
                        () -> act(CoreService.ACTION_BIND_ALL)
                }));
        content.addView(rowsCard("站点与端口", new String[][]{
                {"Nginx", "127.0.0.1:" + Ports.nginx(this)},
                {"面板 /__bt/", "127.0.0.1:" + Ports.panel(this)},
                {"PHP FastCGI", "127.0.0.1:" + Ports.php(this)},
                {"MariaDB", "127.0.0.1:" + Ports.db(this)},
                {"Nginx 状态", s.optString("nginx", "停止")}
        }, "\u25A6", "#2E8BD6"));
    }

    private void tunnels(JSONObject s) {
        content.addView(actions(new String[]{"\u25B6 启动", "\u25A0 停止", "\u2193 拉配置", "\u21BB 校准"},
                new Runnable[]{
                        () -> act(CoreService.ACTION_START_TUNNEL),
                        () -> act(CoreService.ACTION_STOP_TUNNEL),
                        () -> act(CoreService.ACTION_PULL_CONFIG),
                        () -> act(CoreService.ACTION_RECHECK)
                }));
        content.addView(rowsCard("隧道引擎", new String[][]{
                {"状态", s.optString("tunnel", "未运行")},
                {"节点", s.optString("node", "—")},
                {"本地地址", s.optString("local", "—")},
                {"域名", s.optString("domain", "未配置")},
                {"链路", s.optString("link", "未探测")}
        }, "\u21C4", "#E58A2B"));
        content.addView(inputCard("ME Frp 访问密钥", "Bearer Token", "粘贴访问密钥",
                v -> { Store.set(this, "me_token", v); act(CoreService.ACTION_PULL_CONFIG); }));
        content.addView(inputCard("隧道 ID", "留空自动选择", "例如 212522",
                v -> { Store.set(this, "proxy_id", v); toast("已保存"); }));
    }

    private void files(JSONObject s) {
        content.addView(actions(new String[]{"\u229E 选择文件", "\u2716 清空", "\u29C9 打开下载页"},
                new Runnable[]{
                        () -> pickFile(),
                        () -> { WebPanel.clearFiles(this); toast("已清空"); render(current); },
                        () -> openPath("/file/")
                }));
        content.addView(rowsCard("只读下载", new String[][]{
                {"文件数", s.optString("files", "0")},
                {"目录", "filesDir/share"}
        }, "\u2637", "#8B62D6"));
    }

    private void monitor(JSONObject s) {
        content.addView(kpiGrid(new String[][]{
                {"Nginx", s.optString("nginx", "未内置"), "\u25A6", "#2E8BD6"},
                {"PHP", s.optString("php", "未内置"), "\u2665", "#8B62D6"},
                {"MariaDB", s.optString("db", "未内置"), "\u26C3", "#E58A2B"},
                {"隧道", s.optString("tunnel", "未运行"), "\u21C4", "#17A673"}
        }));
        content.addView(rowsCard("实时明细", new String[][]{
                {"面板", s.optString("panel", "停止")},
                {"链路", s.optString("link", "未探测")},
                {"访问", s.optString("hits", "0")}
        }, "\u25B1", "#17A673"));
    }

    private void logs() {
        content.addView(actions(new String[]{"\u2716 清空", "\u2398 复制", "\u21BB 刷新"},
                new Runnable[]{
                        () -> { LogBus.clear(this); render(5); },
                        () -> copy(LogBus.read(this)),
                        () -> render(5)
                }));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tv = text(LogBus.read(this), 10, 0xFF3A4A55, false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(dp(2), 1f);
        box.addView(tv);
        content.addView(wrapCard(box, "运行日志（含原因与建议）", "\u2630", "#2E8BD6"));
    }

    private TextView termOut;
    private void terminal() {
        content.addView(card("终端（白名单）",
                "不执行任意 shell。仅允许状态查询类指令，避免无 root 环境下的注入与风控问题。\n" +
                "可用：status / ports / nginx / tunnel / help",
                "\u276E", "#E58A2B"));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text("输入指令", 11, MUTED, false));
        EditText et = new EditText(this);
        et.setHint("status");
        et.setSingleLine(true);
        et.setTextSize(12);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable eg = new GradientDrawable();
        eg.setCornerRadius(dp(10));
        eg.setColor(0xFFF6F9FB);
        eg.setStroke(1, LINE);
        et.setBackground(eg);
        box.addView(et, lp(-1, -2, 0, dp(9), 0, dp(9)));
        Button ok = button("执行", true);
        termOut = text("等待输入…", 10, 0xFF3A4A55, false);
        termOut.setTypeface(Typeface.MONOSPACE);
        termOut.setPadding(0, dp(10), 0, 0);
        termOut.setLineSpacing(dp(2), 1f);
        ok.setOnClickListener(v -> {
            String r = TunnelEngine.whitelist(this, et.getText().toString().trim(), CoreService.snapshot());
            termOut.setText(r);
        });
        box.addView(ok);
        box.addView(termOut);
        content.addView(wrapCard(box, "终端输出", "\u276E", "#E58A2B"));
    }

    private void settings() {
        content.addView(portsCard());
        content.addView(rowsCard("关于", new String[][]{
                {"版本", "1.3.0"},
                {"签名证书", certFingerprint()}
        }, "\u2699", "#8B62D6"));
        content.addView(actions(new String[]{"\u21E7 导出", "\u21E9 导入", "\u26A1 电池", "\u2699 厂商", "\u263A 通知"},
                new Runnable[]{
                        () -> { copy(Store.exportConfig(this)); toast("已复制配置"); },
                        () -> importConfig(),
                        () -> act(CoreService.ACTION_BATTERY),
                        () -> act(CoreService.ACTION_ROM_SETTINGS),
                        () -> act(CoreService.ACTION_NOTIF_SETTINGS)
                }));
    }

    /** 端口与连接参数：全部可自定义，保存后重启服务栈与隧道生效。 */
    private View portsCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout g1 = new LinearLayout(this);
        g1.setOrientation(LinearLayout.HORIZONTAL);
        final EditText eNginx = numField("Nginx", Ports.nginx(this));
        final EditText ePanel = numField("面板", Ports.panel(this));
        g1.addView(eNginx.first); g1.addView(ePanel.first);
        box.addView(g1, lp(-1, -2));

        LinearLayout g2 = new LinearLayout(this);
        g2.setOrientation(LinearLayout.HORIZONTAL);
        final EditText ePhp = numField("PHP", Ports.php(this));
        final EditText eDb = numField("数据库", Ports.db(this));
        g2.addView(ePhp.first); g2.addView(eDb.first);
        box.addView(g2, lp(-1, -2, 0, dp(8), 0, 0));

        LinearLayout g3 = new LinearLayout(this);
        g3.setOrientation(LinearLayout.HORIZONTAL);
        final EditText eLocal = numField("隧道目标", Ports.local(this));
        final EditText eNodePort = numField("节点端口", Ports.nodePort(this));
        g3.addView(eLocal.first); g3.addView(eNodePort.first);
        box.addView(g3, lp(-1, -2, 0, dp(8), 0, 0));

        LinearLayout g4 = new LinearLayout(this);
        g4.setOrientation(LinearLayout.HORIZONTAL);
        final EditText eHttp = numField("公网 HTTP 端口", Ports.httpPort(this));
        g4.addView(eHttp.first);
        box.addView(g4, lp(-1, -2, 0, dp(8), 0, 0));

        final EditText eNode = textField("节点地址", Ports.node(this));
        box.addView(eNode.first, lp(-1, -2, 0, dp(8), 0, 0));
        final EditText eDomain = textField("公网域名", Ports.domain(this));
        box.addView(eDomain.first, lp(-1, -2, 0, dp(8), 0, dp(10)));

        Button save = button("保存并重启", true);
        save.setOnClickListener(v -> {
            String e = Ports.set(this, "port_nginx", eNginx.second);
            if (e == null) e = Ports.set(this, "port_panel", ePanel.second);
            if (e == null) e = Ports.set(this, "port_php", ePhp.second);
            if (e == null) e = Ports.set(this, "port_db", eDb.second);
            if (e == null) e = Ports.set(this, "port_local", eLocal.second);
            if (e == null) e = Ports.set(this, "node_port", eNodePort.second);
            if (e == null) e = Ports.set(this, "http_port", eHttp.second);
            if (e != null) { toast("端口填错了：" + e); return; }
            Store.set(this, "node", eNode.second);
            Store.set(this, "domain", eDomain.second);
            act(CoreService.ACTION_STOP_ALL);
            ui.postDelayed(() -> {
                act(CoreService.ACTION_START_ALL);
                act(CoreService.ACTION_PULL_CONFIG);
                render(current);
            }, 900);
            toast("已保存，正在按新端口重启");
        });
        box.addView(save);
        return wrapCard(box, "端口与连接", "\u2699", "#8B62D6");
    }

    /** 返回 {包装 View, EditText}，用 first()/second() 语义见 Pair。 */
    private android.util.Pair<LinearLayout, EditText> numField(String label, int val) {
        return field(label, String.valueOf(val), InputType.TYPE_CLASS_NUMBER);
    }
    private android.util.Pair<LinearLayout, EditText> textField(String label, String val) {
        return field(label, val, InputType.TYPE_CLASS_TEXT);
    }
    private android.util.Pair<LinearLayout, EditText> field(String label, String val, int type) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.addView(text(label, 10, MUTED, false));
        EditText et = new EditText(this);
        et.setText(val);
        et.setSingleLine(true);
        et.setTextSize(12);
        et.setInputType(type);
        et.setPadding(dp(9), dp(7), dp(9), dp(7));
        GradientDrawable eg = new GradientDrawable();
        eg.setCornerRadius(dp(10));
        eg.setColor(0xFFF6F9FB);
        eg.setStroke(1, LINE);
        et.setBackground(eg);
        b.addView(et, lp(-1, -2, 0, dp(3), 0, 0));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        p.setMargins(0, 0, dp(8), 0);
        b.setLayoutParams(p);
        return new android.util.Pair<>(b, et);
    }

    /** 本机签名证书指纹，方便核对是否同一张证书。 */
    private String certFingerprint() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(
                    getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.Signature[] arr = pi.signingInfo != null
                    ? pi.signingInfo.getApkContentsSigners() : pi.signatures;
            if (arr == null || arr.length == 0) return "未知";
            byte[] b = java.security.MessageDigest.getInstance("SHA-256").digest(arr[0].toByteArray());
            StringBuilder o = new StringBuilder();
            for (int i = 0; i < 4; i++) { if (i > 0) o.append(':'); o.append(String.format("%02X", b[i])); }
            return o.toString();
        } catch (Exception e) { return "未知"; }
    }

    private void importConfig() {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        android.content.ClipData cd = cm.getPrimaryClip();
        if (cd == null || cd.getItemCount() == 0) { toast("剪贴板为空，请先复制配置"); return; }
        CharSequence cs = cd.getItemAt(0).getText();
        String r = Store.importConfig(this, cs == null ? "" : cs.toString());
        toast(r);
        if (r.startsWith("已恢复")) act(CoreService.ACTION_PULL_CONFIG);
    }

    // ---------------- UI 组件 ----------------
    private View sectionTitle(String title) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(2), dp(8), dp(2), dp(10));
        View accent = new View(this);
        GradientDrawable ag = new GradientDrawable();
        ag.setCornerRadius(dp(3));
        ag.setColors(new int[]{GREEN, 0xFF8FD9BE});
        ag.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        accent.setBackground(ag);
        b.addView(accent, lp(dp(28), dp(3), 0, 0, 0, dp(7)));
        b.addView(text(title, 19, Color.parseColor("#1F2D36"), true));
        return b;
    }

    private View kpiGrid(String[][] items) {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < items.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < 2 && i + j < items.length; j++) {
                String[] it = items[i + j];
                LinearLayout c = new LinearLayout(this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setPadding(dp(13), dp(12), dp(13), dp(12));
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(14));
                g.setColor(Color.WHITE);
                g.setStroke(1, LINE);
                c.setBackground(g);
                c.setElevation(dp(2));
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(text(it[2], 14, Color.parseColor(it[3]), true));
                TextView k = text("  " + it[0], 11, MUTED, false);
                head.addView(k);
                c.addView(head);
                int vc = 0xFF1F2D36;
                String raw = it[1];
                if (raw.contains("运行中") || raw.contains("已内置") || raw.contains("✓")) vc = GREEN;
                else if (raw.contains("未内置") || raw.contains("失败") || raw.contains("无响应")) vc = 0xFFC0632B;
                TextView v = text(raw, 15, vc, true);
                v.setSingleLine(true);
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                v.setPadding(0, dp(6), 0, 0);
                c.addView(v);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
                p.setMargins(0, 0, j == 0 ? dp(10) : 0, dp(10));
                row.addView(c, p);
            }
            grid.addView(row, lp(-1, -2));
        }
        return grid;
    }

    private View rowsCard(String title, String[][] rows, String icon, String color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (String[] r : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setPadding(0, dp(8), 0, dp(8));
            TextView k = text(r[0], 12, MUTED, false);
            k.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = text(r[1], 12, Color.parseColor("#1F2D36"), true);
            v.setGravity(Gravity.END);
            v.setSingleLine(true);
            v.setEllipsize(android.text.TextUtils.TruncateAt.END);
            v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1.35f));
            line.addView(k); line.addView(v);
            box.addView(line);
            if (r != rows[rows.length - 1]) {
                View hr = new View(this);
                hr.setBackgroundColor(LINE);
                box.addView(hr, new LinearLayout.LayoutParams(-1, 1));
            }
        }
        return wrapCard(box, title, icon, color);
    }

    private View card(String title, String body, String icon, String color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(body, 12, 0xFF54636E, false);
        t.setLineSpacing(dp(3), 1f);
        box.addView(t);
        return wrapCard(box, title, icon, color);
    }

    private View inputCard(String title, String hint, String ph, java.util.function.Consumer<String> cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(text(hint, 11, MUTED, false));
        EditText et = new EditText(this);
        et.setHint(ph);
        et.setSingleLine(true);
        et.setTextSize(12);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable eg = new GradientDrawable();
        eg.setCornerRadius(dp(10));
        eg.setColor(0xFFF6F9FB);
        eg.setStroke(1, LINE);
        et.setBackground(eg);
        box.addView(et, lp(-1, -2, 0, dp(9), 0, dp(9)));
        Button ok = button("保存并生效", true);
        ok.setOnClickListener(v -> {
            String s = et.getText().toString().trim();
            if (s.isEmpty()) { toast("请先输入内容"); return; }
            cb.accept(s);
        });
        box.addView(ok);
        return wrapCard(box, title, "\u2699", "#8B62D6");
    }

    private View wrapCard(View inner, String title, String icon, String color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(16));
        g.setStroke(1, LINE);
        c.setBackground(g);
        c.setElevation(dp(3));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView ic = text(icon, 13, Color.WHITE, true);
        ic.setGravity(Gravity.CENTER);
        GradientDrawable ig = new GradientDrawable();
        ig.setCornerRadius(dp(20));
        ig.setColor(Color.parseColor(color));
        ic.setBackground(ig);
        head.addView(ic, new LinearLayout.LayoutParams(dp(26), dp(26)));
        head.addView(text("  " + title, 14, Color.parseColor("#1F2D36"), true));
        c.addView(head);
        View hr = new View(this);
        hr.setBackgroundColor(LINE);
        c.addView(hr, lp(-1, 1, 0, dp(10), 0, dp(10)));
        c.addView(inner, lp(-1, -2));
        content.addView(c, lp(-1, -2, 0, 0, 0, dp(12)));
        return new View(this);
    }

    private View actions(String[] names, Runnable[] acts) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(12));
        for (int i = 0; i < names.length; i++) {
            Button b = button(names[i], i == 0);
            final Runnable r = acts[i];
            b.setOnClickListener(v -> {
                r.run();
                // 服务是异步的，延迟刷新才能看到真实状态，不再「点了像没反应」
                ui.postDelayed(() -> render(current), 900);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
            p.setMargins(0, 0, dp(6), 0);
            row.addView(b, p);
        }
        return row;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setSingleLine(true);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(11));
        GradientDrawable gp = new GradientDrawable();
        gp.setCornerRadius(dp(11));
        if (primary) {
            g.setColors(new int[]{GREEN, GREEN_DARK});
            gp.setColors(new int[]{GREEN_DARK, 0xFF0A6849});
            g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            gp.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            b.setElevation(dp(3));
        } else {
            g.setColor(0xFFEAF1F4);
            gp.setColor(0xFFD8E6EB);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, gp);
        states.addState(new int[]{}, g);
        b.setBackground(states);
        b.setTextColor(primary ? Color.WHITE : 0xFF41535F);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout.LayoutParams lp(int w, int h, int... m) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        if (m.length == 4) p.setMargins(m[0], m[1], m[2], m[3]);
        return p;
    }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void act(String a) {
        Intent i = new Intent(this, CoreService.class).setAction(a);
        startForegroundService(i);
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private void copy(String s) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("tunneldeck", s));
        toast("已复制");
    }
    private void openPanel() { openPath("/__bt/"); }
    private void openPath(String path) {
        Intent i = new Intent(this, PanelActivity.class);
        i.putExtra(PanelActivity.EXTRA_PATH, path);
        if (!WebPanel.alive()) {
            act(CoreService.ACTION_START);
            toast("正在拉起本机面板…");
            ui.postDelayed(() -> startActivity(i), 1100);
        } else {
            startActivity(i);
        }
    }
    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, 77); } catch (Exception e) { toast("无文件选择器"); }
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null) {
            int n = WebPanel.importUris(this, data);
            toast("已放入 " + n + " 个文件");
            render(current);
        }
    }
}
