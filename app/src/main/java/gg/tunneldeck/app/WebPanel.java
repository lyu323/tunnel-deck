package gg.tunneldeck.app;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 内置 HTTP 面板 + 只读文件服务。只接受 GET/HEAD，写方法一概 405。 */
public final class WebPanel {

    public static final int PORT = 8090;          // 兜底默认，实际以 Ports.panel 为准
    private static volatile int activePort = PORT;

    /** 已实际绑定的端口；服务未起时回落到配置值。 */
    public static int port(Context c) { return alive() ? activePort : Ports.panel(c); }
    private static volatile ServerSocket server;
    private static volatile Context app;
    private static final AtomicInteger HITS = new AtomicInteger();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(6);

    private WebPanel() {}

    private static File share(Context c) {
        File d = new File(c.getFilesDir(), "share");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static synchronized void start(Context c) {
        app = c.getApplicationContext();
        if (alive()) return;
        int p = Ports.panel(c);
        activePort = p;
        try {
            server = new ServerSocket(p, 64, java.net.InetAddress.getByName("0.0.0.0"));
            LogBus.i(c, "面板", "已启动 · 0.0.0.0:" + p + " · /__bt/");
            POOL.execute(() -> loop(c.getApplicationContext()));
        } catch (Exception e) {
            LogBus.w(c, "面板", "端口 " + p + " 被占用，可在「设置 → 端口」改后重启");
        }
    }

    private static void loop(Context c) {
        while (server != null && !server.isClosed()) {
            try {
                Socket s = server.accept();
                s.setSoTimeout(8000);
                POOL.execute(() -> handle(c, s));
            } catch (Exception e) {
                if (server == null || server.isClosed()) break;
            }
        }
    }

    public static synchronized void stop() {
        if (server != null) { try { server.close(); } catch (Exception ignored) {} server = null; }
    }

    public static boolean alive() { return server != null && !server.isClosed() && server.isBound(); }
    public static int hits() { return HITS.get(); }

    public static int fileCount(Context c) {
        String[] a = share(c).list();
        return a == null ? 0 : a.length;
    }

    public static int fileCount() {
        String[] a = (app == null) ? null : share(app).list();
        return a == null ? 0 : a.length;
    }

    private static void handle(Context c, Socket s) {
        try (Socket sock = s) {
            InputStream in = sock.getInputStream();
            byte[] head = new byte[8192];
            int n = in.read(head);
            if (n <= 0) return;
            String req = new String(head, 0, n, "UTF-8");
            String[] first = req.split("\r\n")[0].split(" ");
            String method = first.length > 0 ? first[0] : "GET";
            String path = first.length > 1 ? first[1] : "/";
            if (path.contains("?")) path = path.substring(0, path.indexOf('?'));

            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                String body = "{\"msg\":\"read only\",\"code\":405}";
                send(sock, 405, "application/json; charset=utf-8",
                        body.getBytes("UTF-8"), false, null);
                return;
            }
            HITS.incrementAndGet();
            if (path.startsWith("/__bt") || path.equals("/") || path.equals("/index.html")) {
                send(sock, 200, "text/html; charset=utf-8",
                        html(c).getBytes("UTF-8"), !"HEAD".equals(method), null);
            } else if (path.startsWith("/api/status") || path.equals("/__panel/api/status")) {
                send(sock, 200, "application/json; charset=utf-8",
                        CoreService.snapshot().toString().getBytes("UTF-8"),
                        !"HEAD".equals(method), null);
            } else if (path.startsWith("/api/logs")) {
                send(sock, 200, "text/plain; charset=utf-8",
                        LogBus.read(c).getBytes("UTF-8"), !"HEAD".equals(method), null);
            } else if (path.equals("/file/") || path.equals("/file")) {
                send(sock, 200, "text/html; charset=utf-8",
                        fileList(c).getBytes("UTF-8"), !"HEAD".equals(method), null);
            } else if (path.startsWith("/file/")) {
                serveFile(c, sock, path.substring(6));
            } else {
                send(sock, 404, "text/plain; charset=utf-8",
                        "404 页面不存在".getBytes("UTF-8"), true, null);
            }
        } catch (Exception ignored) {}
    }

    private static void serveFile(Context c, Socket s, String name) {
        String safe = safeName(name);
        File f = new File(share(c), safe);
        if (!f.exists() || !f.isFile() || !f.getAbsolutePath().startsWith(share(c).getAbsolutePath())) {
            send(s, 404, "text/plain", "404".getBytes(), true, null);
            return;
        }
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            send(s, 200, "application/octet-stream", b, true,
                    "attachment; filename=\"" + safe + "\"");
            LogBus.i(c, "面板", "下载 " + safe + " · " + b.length + " 字节");
        } catch (Exception e) { send(s, 500, "text/plain", "500".getBytes(), true, null); }
    }

    private static void send(Socket s, int code, String mime, byte[] body,
                             boolean withBody, String extra) {
        try {
            OutputStream os = s.getOutputStream();
            String reason = code == 200 ? "OK" : code == 404 ? "Not Found"
                    : code == 405 ? "Method Not Allowed" : "Error";
            StringBuilder h = new StringBuilder();
            h.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
                    .append("Content-Type: ").append(mime).append("\r\n")
                    .append("Content-Length: ").append(body.length).append("\r\n")
                    .append("Cache-Control: no-store\r\n")
                    .append("X-Served-By: TunnelDeck\r\n");
            if (extra != null) h.append("Content-Disposition: ").append(extra).append("\r\n");
            h.append("Connection: close\r\n\r\n");
            os.write(h.toString().getBytes("UTF-8"));
            if (withBody) os.write(body);
            os.flush();
        } catch (Exception ignored) {}
    }

    private static String safeName(String n) {
        String s = n;
        try { s = java.net.URLDecoder.decode(n, "UTF-8"); } catch (Exception ignored) {}
        return new File(s).getName().replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
    }

    public static void clearFiles(Context c) {
        File[] fs = share(c).listFiles();
        if (fs != null) for (File f : fs) { try { java.nio.file.Files.delete(f.toPath()); } catch (Exception ignored) {} }
        LogBus.i(c, "面板", "已清空可下载文件");
    }

    public static int importUris(Context c, Intent data) {
        int ok = 0;
        java.util.List<Uri> uris = new java.util.ArrayList<>();
        if (data.getData() != null) uris.add(data.getData());
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        for (Uri u : uris) {
            try (InputStream is = c.getContentResolver().openInputStream(u);
                 FileOutputStream fo = new FileOutputStream(new File(share(c), safeName(u.getLastPathSegment() == null ? "file" : u.getLastPathSegment())))) {
                byte[] b = new byte[65536];
                int r;
                while ((r = is.read(b)) > 0) fo.write(b, 0, r);
                ok++;
            } catch (Exception e) { LogBus.w(c, "面板", "导入失败 " + u); }
        }
        LogBus.i(c, "面板", "放入可下载文件 · 成功 " + ok + " · 失败 " + (uris.size() - ok));
        return ok;
    }

    private static String fileList(Context c) {
        StringBuilder b = new StringBuilder("<!doctype html><meta charset=utf-8><title>文件</title>" +
                "<style>body{font-family:sans-serif;background:#f4f6f8;color:#243038;padding:24px}" +
                "a{color:#20a162;text-decoration:none}</style><h2>只读下载</h2>");
        File[] fs = share(c).listFiles();
        if (fs == null || fs.length == 0) b.append("<p>暂无文件</p>");
        else for (File f : fs) {
            b.append("<p><a href=\"/file/").append(safeName(f.getName())).append("\">")
                    .append(f.getName()).append("</a> · ").append(f.length()).append(" 字节</p>");
        }
        return b.append("<p><a href=\"/__bt/\">返回面板</a></p>").toString();
    }

    private static String html(Context c) {
        return "<!doctype html><html lang=zh><meta charset=utf-8>" +
                "<meta name=viewport content=\"width=device-width,initial-scale=1,viewport-fit=cover\">" +
                "<title>轻隧面板</title><style>" +
                "*{box-sizing:border-box}body{margin:0;font-family:-apple-system,BlinkMacSystemFont,'PingFang SC','Microsoft YaHei',sans-serif;background:#f3f6f8;color:#1f2d36}" +
                "header{background:linear-gradient(120deg,#0e7e58,#17a673);color:#fff;padding:16px 20px 18px;font-size:17px;font-weight:700;border-radius:0 0 20px 20px;box-shadow:0 6px 18px rgba(14,126,88,.18);display:flex;align-items:center;justify-content:space-between;gap:10px}" +
                "header small{display:block;font-size:11px;font-weight:400;color:#d6f2e7;margin-top:4px}" +
                ".pill{background:rgba(255,255,255,.18);border:1px solid rgba(255,255,255,.3);border-radius:20px;padding:6px 11px;font-size:11px;font-weight:600;white-space:nowrap}" +
                ".wrap{display:flex;min-height:100vh}nav{background:#1e272e;width:160px;padding:14px 10px;flex-shrink:0}" +
                "nav a{display:block;color:#c8d2d9;text-decoration:none;padding:10px 12px;border-radius:10px;font-size:13px;margin-bottom:4px;transition:.2s}" +
                "nav a:hover{background:#2b3943;color:#fff}nav a.on{background:linear-gradient(120deg,#17a673,#0e7e58);color:#fff;box-shadow:0 4px 10px rgba(23,166,115,.3)}" +
                "main{flex:1;padding:18px;min-width:0}h2{font-size:15px;margin:2px 0 12px}" +
                ".kpi{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:12px}" +
                ".card{background:#fff;border:1px solid #e9eff3;border-radius:16px;padding:15px;box-shadow:0 3px 12px rgba(31,45,54,.05)}" +
                ".k{font-size:11px;color:#8a99a5;display:flex;align-items:center;gap:6px}" +
                ".dot{width:8px;height:8px;border-radius:50%;display:inline-block}" +
                ".v{font-size:18px;font-weight:700;margin-top:8px;word-break:break-all}" +
                ".kpi .card:nth-child(1) .dot{background:#17a673}.kpi .card:nth-child(2) .dot{background:#2e8bd6}" +
                ".kpi .card:nth-child(3) .dot{background:#e58a2b}.kpi .card:nth-child(4) .dot{background:#8b62d6}" +
                "table{width:100%;border-collapse:collapse;font-size:12px}td,th{padding:10px 8px;border-bottom:1px solid #e9eff3;text-align:left}" +
                "th{color:#8a99a5;font-size:11px}td:last-child{font-weight:600;text-align:right}" +
                ".muted{font-size:11px;color:#8a99a5;margin-top:14px;line-height:1.7}" +
                ".rf{background:rgba(255,255,255,.18);border:1px solid rgba(255,255,255,.35);color:#fff;border-radius:20px;padding:7px 13px;font-size:12px;font-weight:600;cursor:pointer}" +
                ".rf:active{background:rgba(255,255,255,.32)}" +
                "@media(max-width:720px){nav{width:100%;display:grid;grid-template-columns:repeat(4,1fr);gap:4px;padding:10px}" +
                "nav a{text-align:center;padding:9px 4px;font-size:12px;margin:0}.wrap{flex-direction:column}" +
                "th{display:none}td{display:block;border:0;padding:6px 0}td:last-child{text-align:left}" +
                "td:before{content:attr(data-label);color:#8a99a5;margin-right:10px;font-weight:400}tr{border-bottom:1px solid #e9eff3;display:block;padding:8px 0}}" +
                "</style><header><div>轻隧面板<small>无 root · 内网穿透运维面板 · 真值展示</small></div><div style='display:flex;align-items:center;gap:8px'><button class=rf onclick='refresh()'>刷新</button><div class=pill id=st>● 运行中</div></div></header>" +
                "<div class=wrap><nav><a class=on href=/__bt/>首页</a><a href=/file/>文件</a><a href=/api/status>状态 API</a><a href=/api/logs>日志</a></nav>" +
                "<main><div class=kpi id=k></div><h2 style='margin-top:20px'>状态明细</h2>" +
                "<div class=card><table id=t><tr><th>项目</th><th>值</th></tr></table></div>" +
                "<p class=muted>数据来自本机真实状态，5 秒自动刷新。写接口一律 405，访客只能下载不能上传。<br>公网入口由隧道内核提供；面板端口仅本机/局域网可达。</p>" +
                "</main></div><script>" +
                "async function refresh(){try{const r=await fetch('/api/status',{cache:'no-store'});let o={};try{o=await r.json()}catch(e){}" +
                "const keys=['panel','nginx','php','db','tunnel','official','link','uptime','hits','ports'];" +
                "const names={panel:'面板服务',nginx:'Nginx',php:'PHP',db:'MariaDB',tunnel:'隧道进程',official:'官方状态',link:'公网链路',uptime:'运行时长',hits:'访问次数',ports:'本机端口'};" +
                "document.getElementById('st').textContent=(o.panel==='运行中'?'● 运行中':'○ 未运行');" +
                "document.getElementById('k').innerHTML=keys.slice(0,4).map(k=>'<div class=card><div class=k><span class=dot></span>'+names[k]+'</div><div class=v>'+(o[k]||'—')+'</div></div>').join('');" +
                "document.getElementById('t').innerHTML='<tr><th>项目</th><th>值</th></tr>'+keys.map(k=>'<tr><td data-label=项目>'+names[k]+'</td><td data-label=值>'+(o[k]||'—')+'</td></tr>').join('');" +
                "}catch(e){document.getElementById('k').innerHTML='<div class=card>面板服务未响应</div>';document.getElementById('st').textContent='○ 未连接'}}" +
                "refresh();setInterval(refresh,5000);</script></html>";
    }
}
