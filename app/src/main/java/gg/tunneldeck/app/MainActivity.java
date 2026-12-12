package gg.tunneldeck.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import org.json.JSONObject;

/** 面板式主界面：渐变顶栏 + 胶囊导航 + 卡片 KPI + 底部 Dock。纯代码构建，无 AndroidX。 */
public class MainActivity extends Activity {

    private static final String[] NAV = {
            "首页", "网站", "隧道", "文件", "监控", "日志", "终端", "设置"
    };
    private static final String[] NAV_ICON = {
            "\u25C9", "\u25A6", "\u21C4", "\u2637", "\u25B1", "\u2630", "\u276E", "\u2699"
    };
    private static final int GREEN = 0xFF17A673;
    private static final int GREEN_DARK = 0xFF0E7E58;
    private static final int INK = 0xFF1F2D36;
    private static final int MUTED = 0xFF8A99A5;
    private static final int BG = 0xFFF3F6F8;
    private static final int LINE = 0xFFE9EFF3;

    private LinearLayout navRow, content, dock;
    private TextView tvStatus;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int current = 0;

    private final Runnable ticker = new Runnable() {
        @Override public void run() { refreshStatus(); ui.postDelayed(this, 2000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        root.addView(header(), lp(-1, -2));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setPadding(dp(14), dp(12), dp(14), dp(4));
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
        refreshStatus();
    }

    @Override protected void onResume() { super.onResume(); ui.post(ticker); }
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

    private void refreshStatus() {
        if (tvStatus == null) return;
        JSONObject s = CoreService.snapshot();
        boolean on = "运行中".equals(s.optString("panel"));
        tvStatus.setText(on ? "● 运行中" : "○ 未运行");
        tvStatus.setTextColor(on ? 0xFFE8FFF4 : 0xFFECEFF1);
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
        if (on) {
            g.setColors(new int[]{GREEN, GREEN_DARK});
            g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            t.setElevation(dp(4));
        } else {
            g.setColor(Color.WHITE);
            g.setStroke(1, LINE);
        }
        t.setBackground(g);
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
        int[] pages = {0, 1, 2, 4, 7};
        for (int pi : pages) {
            final int idx = pi;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(4), dp(4), dp(2));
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

    private void syncNav(int idx) {
        buildNav();
        for (int i = 0; i < dock.getChildCount(); i++) {
            LinearLayout it = (LinearLayout) dock.getChildAt(i);
            boolean on = ((int[]) new int[]{0, 1, 2, 4, 7})[i] == idx;
            ((TextView) it.getChildAt(0)).setTextColor(on ? GREEN : MUTED);
            ((TextView) it.getChildAt(1)).setTextColor(on ? GREEN : MUTED);
        }
    }

    // ---------------- 页面 ----------------
    private void render(int idx) {
        current = idx;
        syncNav(idx);
        content.removeAllViews();
        content.addView(sectionTitle(NAV_ICON[idx] + "  " + NAV[idx],
                "本机服务 + 隧道，所有数据均为真值"));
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
        View spacer = new View(this);
        content.addView(spacer, lp(-1, dp(8)));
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
                        () -> copy("http://127.0.0.1:" + WebPanel.PORT + "/__bt/")
                }));
        content.addView(card("这是什么",
                "无 root 的安卓「隧道运维面板」：把本机高位端口上的服务，通过内网穿透内核映射到公网。\n" +
                "可执行文件随 APK 装进 nativeLibraryDir（绕过 Android 10+ 的 W^X 限制），全部绑高位端口，不碰系统目录。",
                "\u25C9", "#17A673"));
        content.addView(rowsCard("运行明细", new String[][]{
                {"已运行时长", s.optString("uptime", "—")},
                {"公网链路", s.optString("link", "未探测")},
                {"官方状态", s.optString("official", "未同步")},
                {"本机端口", s.optString("ports", "8080 / 8090 / 9000 / 3306")}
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
                {"Nginx 静态 / 反代", "127.0.0.1:8080"},
                {"面板 Web /__bt/", "127.0.0.1:8090"},
                {"PHP FastCGI", "127.0.0.1:9000"},
                {"MariaDB", "127.0.0.1:3306"},
                {"网页根目录", "filesDir/www"},
                {"Nginx 状态", s.optString("nginx", "停止")}
        }, "\u25A6", "#2E8BD6"));
        content.addView(card("公网入口",
                "隧道把公网域名的请求转发到本机 8080，由 Nginx 决定交给静态目录还是 PHP-FastCGI。面板 8090 只对本机/局域网开放。",
                "\u21C4", "#E58A2B"));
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
                {"内核", "libfrpc.so（nativeLibraryDir）"},
                {"配置", "filesDir/tunnel/frpc.toml"},
                {"本地地址", "127.0.0.1:8080"},
                {"进程状态", s.optString("tunnel", "未运行")},
                {"官方面板", s.optString("official", "未同步")},
                {"链路探活", s.optString("link", "未探测")}
        }, "\u21C4", "#E58A2B"));
        content.addView(inputCard("ME Frp 访问密钥", "粘贴后自动拉取官方配置并启动", "Bearer Token",
                v -> { Store.set(this, "me_token", v); toast("已保存密钥"); }));
    }

    private void files(JSONObject s) {
        content.addView(actions(new String[]{"\u229E 选择文件", "\u2716 清空", "\u2398 复制地址"},
                new Runnable[]{
                        () -> pickFile(),
                        () -> { WebPanel.clearFiles(this); toast("已清空"); },
                        () -> copy("http://127.0.0.1:" + WebPanel.PORT + "/file/")
                }));
        content.addView(rowsCard("文件（只读下载）", new String[][]{
                {"目录", "filesDir/share"},
                {"上传接口", "不提供（GET/HEAD 外一律 405）"},
                {"路径校验", "已开启（防穿越）"}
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
                {"公网链路", s.optString("link", "未探测")},
                {"访问次数", s.optString("hits", "0")},
                {"运行时长", s.optString("uptime", "—")}
        }, "\u25B1", "#17A673"));
        content.addView(card("数据来源",
                "全部来自本机真实状态：进程存活、裸 Socket 探活、内核输出与官方 API 回查，没有占位值。",
                "\u2630", "#2E8BD6"));
    }

    private void logs() {
        content.addView(actions(new String[]{"\u2716 清空", "\u2398 复制", "\u2193 导出"},
                new Runnable[]{
                        () -> { LogBus.clear(this); render(5); },
                        () -> copy(LogBus.read(this)),
                        () -> copy(LogBus.read(this))
                }));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tv = text(LogBus.read(this), 10, 0xFF3A4A55, false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(dp(2), 1f);
        box.addView(tv);
        content.addView(wrapCard(box, "运行日志", "\u2630", "#2E8BD6"));
    }

    private void terminal() {
        content.addView(card("终端（白名单）",
                "不执行任意 shell。仅允许状态查询类指令，避免无 root 环境下的注入与风控问题。",
                "\u276E", "#E58A2B"));
        content.addView(inputCard("输入指令", "status / ports / nginx / tunnel / help", "status",
                v -> toast(TunnelEngine.whitelist(v, CoreService.snapshot()))));
    }

    private void settings() {
        content.addView(rowsCard("版本与环境", new String[][]{
                {"版本", "1.0.0"}, {"min / target", "26 / 35"},
                {"页面对齐", "16KB（zipalign -P 16）"},
                {"执行策略", "nativeLibraryDir / PIE / W^X 合规"},
                {"明文 HTTP", "仅环回与局域网"},
                {"凭据", "仅存 App 私有目录"}
        }, "\u2699", "#8B62D6"));
        content.addView(actions(new String[]{"\u26A1 电池白名单", "\u2699 厂商设置", "\u263A 通知"},
                new Runnable[]{ () -> act(CoreService.ACTION_BATTERY),
                        () -> act(CoreService.ACTION_ROM_SETTINGS),
                        () -> act(CoreService.ACTION_NOTIF_SETTINGS) }));
        content.addView(card("边界",
                "关机、进程被杀或隧道掉线会导致公网入口中断；国产 ROM 的深度清理建议手动加白名单。",
                "\u26A0", "#E58A2B"));
    }

    // ---------------- UI 组件 ----------------
    private View sectionTitle(String title, String sub) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(2), dp(8), dp(2), dp(10));
        b.addView(text(title, 19, Color.parseColor("#1F2D36"), true));
        TextView s = text(sub, 11, Color.parseColor("#8A99A5"), false);
        s.setPadding(0, dp(3), 0, 0);
        b.addView(s);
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
                TextView ic = text(it[2], 15, Color.parseColor(it[3]), true);
                c.addView(ic);
                TextView k = text(it[0], 11, MUTED, false);
                k.setPadding(0, dp(3), 0, 0);
                c.addView(k);
                TextView v = text(it[1], 14, Color.parseColor("#1F2D36"), true);
                v.setSingleLine(true);
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                v.setPadding(0, dp(2), 0, 0);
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
        Button ok = button("保存", true);
        ok.setOnClickListener(v -> cb.accept(et.getText().toString().trim()));
        box.addView(ok);
        return wrapCard(box, title, "\u2699", "#8B62D6");
    }

    /** 统一卡片外壳：标题行带彩色圆形徽标，内容可任意。 */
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
        TextView h = text("  " + title, 14, Color.parseColor("#1F2D36"), true);
        head.addView(h);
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
            b.setOnClickListener(v -> { r.run(); render(current); });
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
        if (primary) {
            g.setColors(new int[]{GREEN, GREEN_DARK});
            g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            b.setElevation(dp(3));
        } else {
            g.setColor(0xFFEAF1F4);
        }
        b.setBackground(g);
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
        toast("已请求：" + a);
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private void copy(String s) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("tunneldeck", s));
        toast("已复制");
    }
    private void openPanel() {
        Intent i = new Intent(Intent.ACTION_VIEW,
                android.net.Uri.parse("http://127.0.0.1:" + WebPanel.PORT + "/__bt/"));
        try { startActivity(i); } catch (Exception e) { toast("无可用浏览器"); }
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
