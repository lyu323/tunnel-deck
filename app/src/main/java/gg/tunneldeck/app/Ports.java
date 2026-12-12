package gg.tunneldeck.app;

import android.content.Context;

/** 端口与连接参数统一入口：全部可自定义，高位端口默认，读取时做范围校验。 */
public final class Ports {

    private Ports() {}

    public static int get(Context c, String key, int def) {
        String s = Store.get(c, key, "");
        try {
            int v = Integer.parseInt(s.trim());
            if (v >= 1024 && v <= 65535) return v;
        } catch (Exception ignored) {}
        return def;
    }

    /** 返回 null 表示合法并已写入；否则返回错误文案。 */
    public static String set(Context c, String key, String raw) {
        if (raw == null || raw.trim().isEmpty()) return "不能为空";
        try {
            int v = Integer.parseInt(raw.trim());
            if (v < 1024 || v > 65535) return "需 1024–65535";
            Store.set(c, key, String.valueOf(v));
            return null;
        } catch (Exception e) { return "需填数字"; }
    }

    public static int nginx(Context c)  { return get(c, "port_nginx", 8080); }
    public static int panel(Context c)  { return get(c, "port_panel", 8090); }
    public static int php(Context c)    { return get(c, "port_php", 9000); }
    public static int db(Context c)     { return get(c, "port_db", 3306); }
    /** 隧道转发目标端口（公网流量最终打到这里）。 */
    public static int local(Context c)  { return get(c, "port_local", 8080); }
    public static int nodePort(Context c){ return get(c, "node_port", 7000); }
    public static int httpPort(Context c){ return get(c, "http_port", 80); }

    public static String node(Context c) {
        String s = Store.get(c, "node", "");
        return s.isEmpty() ? "frp.mefrp.com" : s.trim();
    }
    public static String domain(Context c) { return Store.get(c, "domain", "").trim(); }
    public static String frpToken(Context c) { return Store.get(c, "frp_token", "").trim(); }

    public static String summary(Context c) {
        return nginx(c) + " / " + panel(c) + " / " + php(c) + " / " + db(c);
    }

    public static String localAddress(Context c) {
        return "127.0.0.1:" + local(c);
    }
}
