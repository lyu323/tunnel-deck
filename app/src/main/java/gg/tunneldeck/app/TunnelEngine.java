package gg.tunneldeck.app;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;

/** 隧道内核（frpc 系）启停 + ME Frp 官方 API 同步 + 真实链路探活。 */
public final class TunnelEngine {

    private static final String API = "https://api.mefrp.com/api/";
    private static final String UA = "TunnelDeck/1.3.0 (contact: github.com/tvvocold)";

    private static volatile Process proc;
    private static volatile String status = "未运行";
    private static volatile String issue = "";       // 一句中文原因，供状态条展示
    private static volatile String domain = "";
    private static volatile String node = "";
    private static volatile boolean blocked = false; // 被服务端拒绝后不自动重启
    private static volatile int autoRestart = 0;

    private TunnelEngine() {}

    public static String issue() { return issue; }
    public static String node() { return node; }

    private static File bin(Context c) {
        File f = new File(c.getApplicationInfo().nativeLibraryDir, "libfrpc.so");
        return f.exists() && f.canExecute() ? f : null;
    }

    private static File cfg(Context c) {
        File d = new File(c.getFilesDir(), "tunnel");
        if (!d.exists()) d.mkdirs();
        return new File(d, "frpc.toml");
    }

    /** 无官方配置时的兜底：全部来自可自定义参数。 */
    private static String defaultToml(Context c) {
        return "serverAddr = \"" + Ports.node(c) + "\"\n" +
                "serverPort = " + Ports.nodePort(c) + "\n" +
                "auth.method = \"token\"\n" +
                "auth.token = \"" + Ports.frpToken(c) + "\"\n" +
                "[[proxies]]\n" +
                "name = \"tunneldeck-http\"\n" +
                "type = \"http\"\n" +
                "localIP = \"127.0.0.1\"\n" +
                "localPort = " + Ports.local(c) + "\n" +
                "customDomains = [\"" + Ports.domain(c) + "\"]\n";
    }

    public static synchronized void start(Context c) {
        File b = bin(c);
        if (b == null) {
            status = "无内核"; issue = "缺少 frpc 内核";
            LogBus.w(c, "隧道", issue);
            return;
        }
        File f = cfg(c);
        if (!f.exists() || f.length() < 20) writeConf(c, defaultToml(c));
        stopProc();
        blocked = false;
        issue = "";
        try {
            ProcessBuilder pb = new ProcessBuilder(b.getAbsolutePath(), "-c", f.getAbsolutePath());
            pb.environment().put("LD_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir);
            pb.redirectErrorStream(true);
            proc = pb.start();
            status = "连接中";
            node = Ports.node(c);
            LogBus.i(c, "隧道", "启动 · 节点 " + node + " · 本地 " + Ports.localAddress(c));
            pump(c, proc);
        } catch (Exception e) {
            status = "启动失败"; issue = shortReason(e.getMessage());
            LogBus.w(c, "隧道", "启动失败：" + issue);
        }
    }

    /** 解析内核输出，把「进程活着」和「隧道真的在线」分开。 */
    private static void pump(Context c, Process p) {
        new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n++ < 600) {
                    String s = clean(line);
                    String low = s.toLowerCase();
                    if (low.contains("start error")) {
                        String why = s.substring(low.indexOf("start error") + 11).replaceAll("^[:：\\s]+", "");
                        status = "启动被拒";
                        issue = translate(why);
                        blocked = true;
                        LogBus.w(c, "隧道", issue);
                        stopProc();
                        return;
                    } else if (low.contains("login to server failed") || low.contains("connect to server")) {
                        status = "节点失败";
                        issue = translate(s);
                        blocked = true;
                        LogBus.w(c, "隧道", issue);
                        stopProc();
                        return;
                    } else if (low.contains("start success") || low.contains("proxy started")) {
                        status = "在线"; issue = ""; autoRestart = 0;
                        LogBus.i(c, "隧道", "隧道已在线");
                    } else if (low.contains("login to server succeeded")) {
                        if ("连接中".equals(status)) status = "已连节点";
                    } else if (n < 12 && !s.trim().isEmpty()) {
                        LogBus.i(c, "内核", s.length() > 160 ? s.substring(0, 160) : s);
                    }
                }
            } catch (Exception ignored) {}
            if (!blocked && proc == p) {
                status = "已退出";
                if (issue.isEmpty()) issue = "内核意外退出";
                LogBus.w(c, "隧道", issue);
            }
        }, "frpc-log").start();
    }

    private static void stopProc() {
        if (proc != null) { try { proc.destroy(); } catch (Exception ignored) {} proc = null; }
    }

    /** 去掉 ANSI 颜色码，翻译常见英文原因为短中文。 */
    private static String clean(String s) {
        return s.replaceAll("\u001B\\[[0-9;]*m", "")
                .replaceAll("\\[[0-9;]*m", "").trim();
    }
    private static String shortReason(String s) {
        if (s == null) return "未知错误";
        String c = clean(s);
        return c.length() > 60 ? c.substring(0, 60) : c;
    }
    private static String translate(String s) {
        String low = s.toLowerCase();
        if (low.contains("已在") || low.contains("already") || low.contains("exist") ||
            low.contains("其他客户端") || low.contains("another client"))
            return "隧道已在别的客户端运行，先停掉那边再启动";
        if (low.contains("封禁") || low.contains("banned") || low.contains("disabled"))
            return "隧道被禁用或封禁，请到官方面板查看";
        if (low.contains("域名") || low.contains("domain") || low.contains("vhost"))
            return "域名未命中或被占用，核对官方面板域名";
        if (low.contains("auth") || low.contains("token") || low.contains("login") || low.contains("密钥"))
            return "节点鉴权失败，检查密钥与节点地址";
        if (low.contains("timeout") || low.contains("refused") || low.contains("no such host"))
            return "连不上节点，检查网络与节点端口";
        String c = clean(s);
        return c.isEmpty() ? "启动被节点拒绝" : (c.length() > 46 ? c.substring(0, 46) : c);
    }

    public static synchronized void stop(Context c) {
        blocked = true;
        stopProc();
        status = "已停止"; issue = "";
        LogBus.i(c, "隧道", "已停止");
    }

    public static synchronized void probe(Context c) {
        if (blocked) return;
        if (proc == null) return;
        boolean alive;
        try { alive = proc.isAlive(); } catch (Exception e) { alive = false; }
        if (!alive && autoRestart < 3) {
            autoRestart++;
            status = "重连中";
            LogBus.w(c, "隧道", "内核退出，自动重连（" + autoRestart + "/3）");
            start(c);
        }
    }

    public static String status() { return status; }

    /** 官方 /auth/proxy/list 里自动挑一条隧道，省得手填 ID。 */
    private static String pickProxyId(Context c, String token) {
        try {
            String r = get(c, "auth/proxy/list", token);
            org.json.JSONObject o = new org.json.JSONObject(r);
            org.json.JSONObject data = o.optJSONObject("data");
            if (data == null) return "";
            org.json.JSONArray arr = data.optJSONArray("proxies");
            if (arr == null || arr.length() == 0) return "";
            org.json.JSONObject pick = null;
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                if (pick == null || p.optBoolean("isOnline")) pick = p;
                if (p.optBoolean("isOnline")) break;
            }
            if (pick == null) return "";
            String id = String.valueOf(pick.opt("proxyId"));
            String d = pick.optString("domain", "");
            if (d.isEmpty()) d = pick.optString("subdomain", "");
            if (!d.isEmpty()) { domain = d; Store.set(c, "domain", d); }
            return id;
        } catch (Exception e) { return ""; }
    }

    /** 从 ME Frp 官方 API 拉取当前隧道的启动配置（TOML），并按本机端口覆盖。 */
    public static synchronized void pullOfficial(Context c) {
        final String token = Store.get(c, "me_token", "");
        if (token.isEmpty()) {
            CoreService.setOfficial("未登录");
            issue = "未填写访问密钥";
            LogBus.w(c, "官方", issue);
            return;
        }
        new Thread(() -> {
            try {
                String pid = Store.get(c, "proxy_id", "");
                if (pid.isEmpty() || "0".equals(pid)) {
                    pid = pickProxyId(c, token);
                    if (!pid.isEmpty()) { Store.set(c, "proxy_id", pid); CoreService.setOfficial("已选隧道"); }
                }
                String body = "{\"proxyId\":" + (pid.isEmpty() ? "0" : pid) + ",\"format\":\"toml\"}";
                String r = post(c, "auth/proxy/config", token, body);
                org.json.JSONObject o = new org.json.JSONObject(r);
                if (o.optInt("code", -1) == 200 && o.optJSONObject("data") != null) {
                    String conf = o.getJSONObject("data").optString("config", "");
                    if (conf.length() > 20) {
                        conf = applyLocal(conf, c);
                        writeConf(c, conf);
                        String d = Ports.domain(c);
                        if (!d.isEmpty()) domain = d;
                        node = parseServer(conf, c);
                        CoreService.setOfficial("已同步");
                        LogBus.i(c, "官方", "配置就绪 · 隧道 " + pid + " · 节点 " + node);
                        start(c);
                    } else {
                        CoreService.setOfficial("配置为空");
                        issue = "节点未返回配置";
                        LogBus.w(c, "官方", issue);
                    }
                } else {
                    CoreService.setOfficial("被拒绝");
                    issue = "密钥无效或隧道 ID 不对";
                    LogBus.w(c, "官方", issue + " · " + shortReason(o.optString("message", "")));
                }
            } catch (Exception e) {
                CoreService.setOfficial("失败");
                issue = "连不上官方接口";
                LogBus.w(c, "官方", issue + " · " + shortReason(e.getMessage()));
            }
        }, "official-pull").start();
    }

    /** 官方 TOML 按用户自定义的本机端口/节点参数覆盖，解决「不能自定义端口」。 */
    private static String applyLocal(String toml, Context c) {
        String s = toml;
        s = s.replaceAll("(?m)^\\s*localPort\\s*=.*$", "localPort = " + Ports.local(c));
        s = s.replaceAll("(?m)^\\s*localIP\\s*=.*$", "localIP = \"127.0.0.1\"");
        if (!"frp.mefrp.com".equals(Ports.node(c)))
            s = s.replaceAll("(?m)^\\s*serverAddr\\s*=.*$", "serverAddr = \"" + Ports.node(c) + "\"");
        if (Ports.nodePort(c) != 7000)
            s = s.replaceAll("(?m)^\\s*serverPort\\s*=.*$", "serverPort = " + Ports.nodePort(c));
        if (!Ports.frpToken(c).isEmpty())
            s = s.replaceAll("(?m)^\\s*token\\s*=.*$", "token = \"" + Ports.frpToken(c) + "\"");
        return s;
    }

    private static String parseServer(String toml, Context c) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("serverAddr\\s*=\\s*\"([^\"]+)\"").matcher(toml);
        return m.find() ? m.group(1) : Ports.node(c);
    }

    public static String recheck(Context c) {
        String token = Store.get(c, "me_token", "");
        if (token.isEmpty()) return "未登录";
        try {
            String r = get(c, "auth/proxy/list", token);
            org.json.JSONObject o = new org.json.JSONObject(r);
            String s = o.optInt("code", -1) == 200 ? "已在线" : "失败";
            CoreService.setOfficial(s);
            return s;
        } catch (Exception e) { return "失败"; }
    }

    /** 裸 Socket 手写 HTTP/1.1：区分「本机没起」「隧道离线」「域名不对」。 */
    public static String linkProbe(Context c) {
        String d = Ports.domain(c);
        if (d.isEmpty()) return "未设域名";
        if (d.contains("://")) d = d.substring(d.indexOf("://") + 3);
        if (d.contains("/")) d = d.substring(0, d.indexOf("/"));

        // 先探本机服务：本机都没起，公网必然 503
        if (!localAlive(c)) return "本机服务未响应";

        int[] ports = {Ports.httpPort(c), 443, 80};
        String last = "探测超时";
        for (int p : ports) {
            if (p <= 0) continue;
            String s = probeHost(c, d, p);
            if (!"探测超时".equals(s)) { last = s; break; }
            last = s;
        }
        return last;
    }

    private static boolean localAlive(Context c) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress("127.0.0.1", Ports.local(c)), 1200);
            return true;
        } catch (Exception e) { return false; }
        finally { try { s.close(); } catch (Exception ignored) {} }
    }

    private static String probeHost(Context c, String d, int p) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(d, p), 3500);
            s.setSoTimeout(3500);
            OutputStream os = s.getOutputStream();
            os.write(("GET /__panel/api/status HTTP/1.1\r\nHost: " + d +
                    "\r\nUser-Agent: " + UA + "\r\nConnection: close\r\n\r\n")
                    .getBytes("UTF-8"));
            os.flush();
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
            String line = r.readLine();
            if (line == null) return "无响应";
            String body = "";
            String l;
            int n = 0;
            while ((l = r.readLine()) != null && n++ < 60) {
                if (l.toLowerCase().contains("tunneldeck")) body = "命中本机";
                if (l.length() > 400) break;
            }
            if (line.contains(" 503")) return "隧道离线(503)";
            if (line.contains(" 404")) return "域名未命中";
            if (line.contains(" 200")) return "可访问" + (body.isEmpty() ? "" : " · " + body);
            return line.replace("HTTP/1.1", "").trim();
        } catch (Exception e) {
            return "探测超时";
        } finally { try { s.close(); } catch (Exception ignored) {} }
    }

    public static void bindAll(Context c) {
        int n = Store.siteCount(c);
        if (n == 0) {
            Store.addSite(c, "默认站点", Ports.local(c), "127.0.0.1", "tunneldeck-http");
            LogBus.i(c, "绑定", "已创建默认站点 · " + Ports.localAddress(c));
        } else {
            LogBus.i(c, "绑定", "站点 " + n + " 个");
        }
    }

    public static String whitelist(Context ctx, String cmd, org.json.JSONObject s) {
        String c = cmd == null ? "" : cmd.trim().toLowerCase();
        switch (c) {
            case "status": case "help": return s.toString();
            case "ports": return Ports.summary(ctx);
            case "nginx": return "Nginx " + NativeStack.status("nginx");
            case "tunnel": return "隧道 " + status;
            default: return "仅支持：status / ports / nginx / tunnel / help";
        }
    }

    private static String get(Context c, String path, String token) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(API + path).openConnection();
        cn.setRequestProperty("Authorization", "Bearer " + token);
        cn.setRequestProperty("User-Agent", UA);
        cn.setConnectTimeout(8000); cn.setReadTimeout(8000);
        return read(cn);
    }

    private static String post(Context c, String path, String token, String body) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(API + path).openConnection();
        cn.setRequestMethod("POST");
        cn.setRequestProperty("Authorization", "Bearer " + token);
        cn.setRequestProperty("User-Agent", UA);
        cn.setRequestProperty("Content-Type", "application/json");
        cn.setConnectTimeout(8000); cn.setReadTimeout(8000);
        cn.setDoOutput(true);
        cn.getOutputStream().write(body.getBytes("UTF-8"));
        return read(cn);
    }

    private static String read(HttpURLConnection cn) throws Exception {
        int code = cn.getResponseCode();
        java.io.InputStream in = code >= 400 ? cn.getErrorStream() : cn.getInputStream();
        if (in == null) throw new Exception("HTTP " + code + " 无响应体");
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder b = new StringBuilder();
        String l;
        while ((l = r.readLine()) != null) b.append(l);
        r.close(); cn.disconnect();
        String s = b.toString();
        if (s.trim().startsWith("<")) throw new Exception("被 CDN/WAF 拦截（UA 或频率）");
        return s;
    }

    private static void writeConf(Context c, String s) {
        try (FileWriter w = new FileWriter(cfg(c), false)) { w.write(s); }
        catch (Exception e) { LogBus.w(c, "隧道", "写配置失败"); }
    }
}
