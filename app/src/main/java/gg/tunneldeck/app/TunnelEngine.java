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
    private static final String UA = "TunnelDeck/1.0.0 (contact: github.com/tvvocold)";

    private static volatile Process proc;
    private static volatile String status = "未运行";
    private static volatile String domain = "";

    private TunnelEngine() {}

    private static File bin(Context c) {
        File f = new File(c.getApplicationInfo().nativeLibraryDir, "libfrpc.so");
        return f.exists() && f.canExecute() ? f : null;
    }

    private static File cfg(Context c) {
        File d = new File(c.getFilesDir(), "tunnel");
        if (!d.exists()) d.mkdirs();
        return new File(d, "frpc.toml");
    }

    private static String defaultToml(Context c) {
        return "serverAddr = \"" + Store.get(c, "node", "frp.mefrp.com") + "\"\n" +
                "serverPort = 7000\n" +
                "auth.method = \"token\"\n" +
                "auth.token = \"" + Store.get(c, "frp_token", "") + "\"\n" +
                "[[proxies]]\n" +
                "name = \"tunneldeck-http\"\n" +
                "type = \"http\"\n" +
                "localIP = \"127.0.0.1\"\n" +
                "localPort = 8080\n" +
                "customDomains = [\"" + Store.get(c, "domain", "") + "\"]\n";
    }

    public static synchronized void start(Context c) {
        File b = bin(c);
        if (b == null) {
            status = "无内核";
            LogBus.reason(c, "隧道", "未找到 libfrpc.so",
                    "把 frpc 交叉编译产物放进 app/src/main/jniLibs/<abi>/ 后重打包");
            return;
        }
        File f = cfg(c);
        if (!f.exists() || f.length() < 20) writeConf(c, defaultToml(c));
        if (Store.get(c, "me_token", "").isEmpty()) {
            LogBus.reason(c, "隧道", "尚未保存 ME Frp 访问密钥，兜底配置里的 token 为空",
                    "到「隧道」页粘贴访问密钥并填写隧道 ID，再点「拉配置」");
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(b.getAbsolutePath(), "-c", f.getAbsolutePath());
            pb.environment().put("LD_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir);
            pb.redirectErrorStream(true);
            proc = pb.start();
            status = "运行中";
            LogBus.i(c, "隧道", "已启动 · 配置 " + f.getName() + " · 本地 127.0.0.1:8080");
            pump(c, proc);
        } catch (Exception e) {
            status = "启动失败";
            LogBus.reason(c, "隧道", e.getMessage(), "检查内核 ABI、PIE 与配置格式（toml/ini）");
        }
    }

    private static void pump(Context c, Process p) {
        new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n++ < 500) {
                    String s = line.length() > 220 ? line.substring(0, 220) : line;
                    if (s.toLowerCase().contains("error") || s.toLowerCase().contains("fail")) {
                        LogBus.reason(c, "内核", s, "核对节点地址、token、域名与本地端口");
                    } else {
                        LogBus.i(c, "内核", s);
                    }
                }
            } catch (Exception ignored) {}
            LogBus.w(c, "隧道", "内核进程退出");
        }, "frpc-log").start();
    }

    public static synchronized void stop(Context c) {
        if (proc != null) { try { proc.destroy(); } catch (Exception ignored) {} proc = null; }
        status = "已停止";
        LogBus.i(c, "隧道", "已停止隧道");
    }

    public static synchronized void probe(Context c) {
        if (proc == null) return;
        boolean alive;
        try { alive = proc.isAlive(); } catch (Exception e) { alive = false; }
        if (!alive) {
            status = "已退出";
            LogBus.w(c, "隧道", "内核退出，自动重新拉起");
            start(c);
        }
    }

    public static String status() { return status; }

    /** 从 ME Frp 官方 API 拉取当前隧道的启动配置（TOML）。 */
    public static synchronized void pullOfficial(Context c) {
        String token = Store.get(c, "me_token", "");
        if (token.isEmpty()) {
            CoreService.setOfficial("未登录");
            LogBus.reason(c, "官方", "缺少访问密钥", "在「隧道」页粘贴 ME Frp 访问密钥");
            return;
        }
        new Thread(() -> {
            try {
                String body = "{\"proxyId\":" + Store.get(c, "proxy_id", "0") +
                        ",\"format\":\"toml\"}";
                String r = post(c, "auth/proxy/config", token, body);
                org.json.JSONObject o = new org.json.JSONObject(r);
                if (o.optInt("code", -1) == 200 && o.optJSONObject("data") != null) {
                    String conf = o.getJSONObject("data").optString("config", "");
                    if (conf.length() > 20) {
                        writeConf(c, conf);
                        domain = firstDomain(conf);
                        Store.set(c, "domain", domain);
                        CoreService.setOfficial("配置已同步");
                        LogBus.i(c, "官方", "配置已就绪 · 域名 " + (domain.isEmpty() ? "无" : domain));
                        start(c);
                    } else {
                        CoreService.setOfficial("配置为空");
                        LogBus.reason(c, "官方", "节点未返回配置内容", "检查隧道 ID 与节点状态");
                    }
                } else {
                    CoreService.setOfficial("官方拒绝");
                    LogBus.reason(c, "官方", o.optString("message", "HTTP " + o.optInt("code", -1)),
                            "确认访问密钥有效且未开启额外验证");
                }
            } catch (Exception e) {
                CoreService.setOfficial("同步失败");
                LogBus.reason(c, "官方", String.valueOf(e.getMessage()),
                        "检查网络、合规 User-Agent 与系统时间");
            }
        }, "official-pull").start();
    }

    public static String recheck(Context c) {
        String token = Store.get(c, "me_token", "");
        if (token.isEmpty()) return "未登录";
        try {
            String r = get(c, "auth/proxy/list", token);
            org.json.JSONObject o = new org.json.JSONObject(r);
            String s = o.optInt("code", -1) == 200 ? "已在线" : "同步失败";
            CoreService.setOfficial(s);
            LogBus.i(c, "官方", "回查隧道列表 · " + s);
            return s;
        } catch (Exception e) { return "回查失败"; }
    }

    /** 裸 Socket 手写 HTTP/1.1，绕开 targetSdk 35 的明文策略做真实探活。 */
    public static String linkProbe(Context c) {
        String d = Store.get(c, "domain", domain);
        if (d.isEmpty()) return "未配置域名";
        if (d.contains("://")) d = d.substring(d.indexOf("://") + 3);
        if (d.contains("/")) d = d.substring(0, d.indexOf("/"));
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(d, 80), 4000);
            s.setSoTimeout(4000);
            OutputStream os = s.getOutputStream();
            os.write(("GET /__panel/api/status HTTP/1.1\r\nHost: " + d +
                    "\r\nUser-Agent: " + UA + "\r\nConnection: close\r\n\r\n")
                    .getBytes("UTF-8"));
            os.flush();
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
            String line = r.readLine();
            String body = "";
            String l;
            while ((l = r.readLine()) != null) {
                if (l.toLowerCase().contains("tunneldeck")) body = "命中本机";
                if (l.length() > 400) break;
            }
            if (line != null && line.contains("404")) {
                LogBus.w(c, "链路", "节点返回 404 · vhost 未命中，检查 customDomains");
                return "请求未命中本机";
            }
            return line == null ? "无响应" : ("可访问" + (body.isEmpty() ? "" : " · " + body));
        } catch (Exception e) {
            return "探测超时";
        } finally { try { s.close(); } catch (Exception ignored) {} }
    }

    public static void bindAll(Context c) {
        int n = Store.siteCount(c);
        if (n == 0) {
            long id = Store.addSite(c, "默认站点", 8080, "127.0.0.1", "tunneldeck-http");
            LogBus.i(c, "绑定", "已创建默认站点 #" + id + " · 本地 127.0.0.1:8080");
        } else {
            LogBus.i(c, "绑定", "站点 " + n + " 个 · 批量绑定隧道 " + Store.get(c, "domain", "未配置域名"));
        }
    }

    public static String whitelist(String cmd, org.json.JSONObject s) {
        String c = cmd == null ? "" : cmd.trim().toLowerCase();
        switch (c) {
            case "status": case "help": return s.toString();
            case "ports": return "8080 nginx / 8090 panel / 9000 php / 3306 db";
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
        // WAF 拦截页是 HTML，不当 JSON 解析
        String s = b.toString();
        if (s.trim().startsWith("<")) throw new Exception("被 CDN/WAF 拦截（UA 或频率）");
        return s;
    }

    private static void writeConf(Context c, String s) {
        try (FileWriter w = new FileWriter(cfg(c), false)) { w.write(s); }
        catch (Exception e) { LogBus.e(c, "隧道", "写配置失败：" + e.getMessage()); }
    }

    private static String firstDomain(String toml) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("customDomains\\s*=\\s*\\[\\s*\"([^\"]+)\"").matcher(toml);
        return m.find() ? m.group(1) : "";
    }
}
