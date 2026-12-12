package gg.tunneldeck.app;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.util.HashMap;
import java.util.Map;

/**
 * 无 root 的本地服务栈。
 * 关键：二进制必须随 APK 装进 nativeLibraryDir（apk_data_file），
 * Android 10+ 的 SELinux W^X 禁止执行 filesDir 内文件。
 * 全部绑高位端口：nginx 8080 / php-cgi 9000 / mariadbd 3306。
 */
public final class NativeStack {

    private static final Map<String, Process> PROCS = new HashMap<>();
    private static final Map<String, String> STATUS = new HashMap<>();
    private static volatile int restarts = 0;

    static { STATUS.put("nginx", "未内置"); STATUS.put("php", "未内置"); STATUS.put("db", "未内置"); }

    private NativeStack() {}

    private static File so(Context c, String soName) {
        File f = new File(c.getApplicationInfo().nativeLibraryDir, soName);
        return f.exists() && f.canExecute() ? f : null;
    }

    private static File conf(Context c, String name, String body) {
        File dir = new File(c.getFilesDir(), "stack");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, name);
        try (FileWriter w = new FileWriter(f, false)) { w.write(body); }
        catch (Exception e) { LogBus.e(c, "栈", "写配置失败 " + name); }
        return f;
    }

    private static String base(Context c) { return c.getFilesDir().getAbsolutePath(); }

    public static synchronized void start(Context c) {
        int pNginx = Ports.nginx(c), pPhp = Ports.php(c), pDb = Ports.db(c), pPanel = Ports.panel(c);
        File www = new File(c.getFilesDir(), "www");
        if (!www.exists()) www.mkdirs();
        File idx = new File(www, "index.html");
        if (!idx.exists()) {
            write(idx, "<!doctype html><meta charset=utf-8><title>轻隧面板</title>" +
                    "<h1>轻隧面板 · Nginx 已就绪</h1><p>本机 127.0.0.1:" + pNginx + "，公网入口由隧道提供。</p>");
        }
        File run = new File(c.getFilesDir(), "stack/run");
        if (!run.exists()) run.mkdirs();

        File nginx = so(c, "libnginx.so");
        if (nginx != null) {
            String cfg = "daemon off;\nmaster_process off;\n" +
                    "pid " + base(c) + "/stack/run/nginx.pid;\n" +
                    "error_log " + base(c) + "/stack/run/nginx.err warn;\n" +
                    "events { worker_connections 128; }\n" +
                    "http {\n" +
                    "  include mime.types;\n" +
                    "  client_body_temp_path " + base(c) + "/stack/run/body;\n" +
                    "  proxy_temp_path " + base(c) + "/stack/run/proxy;\n" +
                    "  fastcgi_temp_path " + base(c) + "/stack/run/fcgi;\n" +
                    "  server {\n" +
                    "    listen 127.0.0.1:" + pNginx + ";\n" +
                    "    server_name localhost;\n" +
                    "    root " + www.getAbsolutePath() + ";\n" +
                    "    index index.html index.php;\n" +
                    "    location / { try_files $uri $uri/ =404; }\n" +
                    "    location ~ \\.php$ {\n" +
                    "      fastcgi_pass 127.0.0.1:" + pPhp + ";\n" +
                    "      include fastcgi_params;\n" +
                    "      fastcgi_param SCRIPT_FILENAME $document_root$fastcgi_script_name;\n" +
                    "    }\n" +
                    "    location /__panel/ { proxy_pass http://127.0.0.1:" + pPanel + "/; }\n" +
                    "  }\n}\n";
            File nc = conf(c, "nginx.conf", cfg);
            write(new File(c.getFilesDir(), "stack/mime.types"),
                    "types { text/html html htm; text/css css; application/javascript js; " +
                    "image/png png; image/jpeg jpg; application/json json; text/plain txt; }\n");
            write(new File(c.getFilesDir(), "stack/fastcgi_params"),
                    "fastcgi_param QUERY_STRING $query_string;\n" +
                    "fastcgi_param REQUEST_METHOD $request_method;\n" +
                    "fastcgi_param CONTENT_TYPE $content_type;\n" +
                    "fastcgi_param CONTENT_LENGTH $content_length;\n" +
                    "fastcgi_param SCRIPT_NAME $fastcgi_script_name;\n" +
                    "fastcgi_param REQUEST_URI $request_uri;\n" +
                    "fastcgi_param DOCUMENT_URI $document_uri;\n" +
                    "fastcgi_param SERVER_PROTOCOL $server_protocol;\n" +
                    "fastcgi_param GATEWAY_INTERFACE CGI/1.1;\n" +
                    "fastcgi_param SERVER_SOFTWARE nginx;\n" +
                    "fastcgi_param REMOTE_ADDR $remote_addr;\n" +
                    "fastcgi_param SERVER_ADDR $server_addr;\n" +
                    "fastcgi_param SERVER_PORT $server_port;\n" +
                    "fastcgi_param SERVER_NAME $server_name;\n" +
                    "fastcgi_param HTTPS $https if_not_empty;\n" +
                    "fastcgi_param REDIRECT_STATUS 200;\n");
            spawn(c, "nginx", nginx, "-p", base(c) + "/stack", "-c", nc.getAbsolutePath());
        } else {
            STATUS.put("nginx", "未内置");
            LogBus.w(c, "栈", "未找到 libnginx.so，跳过 Nginx（JDK/CI 未注入内核）");
        }

        File php = so(c, "libphpcgi.so");
        if (php != null) {
            spawn(c, "php", php, "-b", "127.0.0.1:" + pPhp, "-c", base(c) + "/stack");
        } else {
            STATUS.put("php", "未内置");
        }

        // 数据目录未初始化时硬启动 mariadbd 必然立刻退出，probe 又会把整个栈重启一遍，
        // 造成「db 进程已退出」刷屏。改为：未初始化 → 不启动、不参与探活，状态明确。
        File db = so(c, "libmariadbd.so");
        if (db == null) {
            STATUS.put("db", "未内置");
        } else if (!"1".equals(Store.get(c, "db_enabled", "0"))) {
            STATUS.put("db", "未启用");
        } else {
            File data = new File(c.getFilesDir(), "stack/db");
            if (!data.exists()) data.mkdirs();
            if (!new File(data, "mysql").exists()) {
                STATUS.put("db", "待初始化");
                LogBus.w(c, "栈", "db 数据目录未初始化，已跳过启动（不参与探活）");
            } else {
                spawn(c, "db", db,
                        "--datadir=" + data.getAbsolutePath(),
                        "--socket=" + base(c) + "/stack/run/mysql.sock",
                        "--port=" + pDb,
                        "--bind-address=127.0.0.1",
                        "--pid-file=" + base(c) + "/stack/run/mariadb.pid",
                        "--skip-networking=0",
                        "--user=root");
            }
        }
        LogBus.i(c, "栈", "本地服务栈启动请求完成");
    }

    private static void spawn(Context c, String key, File bin, String... args) {
        Process old = PROCS.get(key);
        if (old != null) { try { if (old.isAlive()) return; } catch (Exception ignored) {} }
        try {
            ProcessBuilder pb = new ProcessBuilder();
            java.util.List<String> cmd = new java.util.ArrayList<>();
            cmd.add(bin.getAbsolutePath());
            java.util.Collections.addAll(cmd, args);
            pb.command(cmd);
            pb.directory(new File(c.getFilesDir(), "stack"));
            pb.environment().put("LD_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir);
            pb.environment().put("TMPDIR", new File(c.getFilesDir(), "stack/run").getAbsolutePath());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            PROCS.put(key, p);
            STATUS.put(key, "运行中");
            LogBus.i(c, "栈", key + " 已启动 · pid 由 Process 持有 · 参数 " + join(args));
            pump(c, key, p);
        } catch (Exception e) {
            STATUS.put(key, "启动失败");
            LogBus.reason(c, "栈", key + " 启动失败：" + e.getMessage(),
                    "确认二进制为 PIE、16KB 对齐且随 APK 装入 jniLibs");
        }
    }

    private static void pump(Context c, String key, Process p) {
        new Thread(() -> {
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()))) {
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n++ < 400) {
                    String s = line.length() > 220 ? line.substring(0, 220) : line;
                    String low = s.toLowerCase();
                    if (low.contains("not found") || low.contains("cannot link") ||
                        low.contains("error=") || low.contains("permission denied")) {
                        LogBus.reason(c, key, s,
                                "依赖库缺失或内核不兼容；查看日志页确认 lib*.so 是否齐全");
                    } else if (low.contains("error") || low.contains("failed")) {
                        LogBus.reason(c, key, s, "检查配置路径、端口占用与数据目录权限");
                    } else {
                        LogBus.i(c, key, s);
                    }
                }
            } catch (Exception ignored) {}
            LogBus.w(c, "栈", key + " 进程已退出");
        }, "stack-log-" + key).start();
    }

    public static synchronized void probe(Context c) {
        if (restarts > 3) return;
        for (String k : new String[]{"nginx", "php", "db"}) {
            Process p = PROCS.get(k);
            if (p == null) continue;
            boolean dead;
            try { dead = !p.isAlive(); } catch (Exception e) { dead = true; }
            if (dead) {
                PROCS.remove(k);
                STATUS.put(k, "已退出");
                restarts++;
                LogBus.w(c, "栈", k + " 异常退出，自动重拉（" + restarts + "/4）");
                start(c);
                return;
            }
        }
    }

    public static synchronized void reload(Context c) {
        File nginx = so(c, "libnginx.so");
        if (nginx == null) { LogBus.w(c, "栈", "无 Nginx 内核，无法重载"); return; }
        try {
            ProcessBuilder pb = new ProcessBuilder(nginx.getAbsolutePath(), "-p",
                    base(c) + "/stack", "-c", base(c) + "/stack/nginx.conf", "-s", "reload");
            pb.redirectErrorStream(true);
            pb.start();
            LogBus.i(c, "栈", "Nginx 已重载配置");
        } catch (Exception e) { LogBus.e(c, "栈", "重载失败：" + e.getMessage()); }
    }

    public static synchronized void stop(Context c) {
        for (Map.Entry<String, Process> e : PROCS.entrySet()) {
            try { e.getValue().destroy(); } catch (Exception ignored) {}
            STATUS.put(e.getKey(), "已停止");
        }
        PROCS.clear();
        restarts = 0;
        LogBus.i(c, "栈", "本地服务栈已停止");
    }

    public static String status(String k) {
        String s = STATUS.get(k);
        return s == null ? "未内置" : s;
    }

    private static void write(File f, String s) {
        try (FileWriter w = new FileWriter(f, false)) { w.write(s); } catch (Exception ignored) {}
    }
    private static String join(String[] a) {
        StringBuilder b = new StringBuilder();
        for (String x : a) b.append(x).append(' ');
        return b.toString().trim();
    }
}
