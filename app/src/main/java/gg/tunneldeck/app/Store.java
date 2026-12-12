package gg.tunneldeck.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** 面板内部数据：站点、键值凭据。凭据只落 App 私有目录。 */
public final class Store extends SQLiteOpenHelper {
    private static Store self;
    private static final String[] KEYS = {
            "me_token", "proxy_id", "frp_token", "domain", "node",
            "port_nginx", "port_panel", "port_php", "port_db", "port_local",
            "node_port", "http_port", "db_enabled"
    };

    private Store(Context c) { super(c, "tunneldeck.db", null, 1); }

    public static synchronized void init(Context c) {
        if (self == null) self = new Store(c.getApplicationContext());
        self.getWritableDatabase();
    }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS sites(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, port INTEGER, " +
                "local_ip TEXT, tunnel TEXT, running INTEGER DEFAULT 0, created_at INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) {}

    private static SQLiteDatabase db() {
        return self.getWritableDatabase();
    }

    public static void set(Context c, String k, String v) {
        init(c);
        ContentValues cv = new ContentValues();
        cv.put("k", k); cv.put("v", v);
        db().insertWithOnConflict("kv", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static String get(Context c, String k, String def) {
        init(c);
        Cursor cur = db().query("kv", new String[]{"v"}, "k=?", new String[]{k}, null, null, null);
        String r = def;
        if (cur != null) {
            if (cur.moveToFirst()) r = cur.getString(0);
            cur.close();
        }
        return r;
    }

    public static long addSite(Context c, String name, int port, String ip, String tunnel) {
        init(c);
        ContentValues cv = new ContentValues();
        cv.put("name", name); cv.put("port", port); cv.put("local_ip", ip);
        cv.put("tunnel", tunnel); cv.put("running", 0);
        cv.put("created_at", System.currentTimeMillis());
        return db().insert("sites", null, cv);
    }

    public static int siteCount(Context c) {
        init(c);
        Cursor cur = db().rawQuery("SELECT COUNT(*) FROM sites", null);
        int n = 0;
        if (cur != null) { if (cur.moveToFirst()) n = cur.getInt(0); cur.close(); }
        return n;
    }

    /** 导出机主配置（含密钥，仅供本人备份；换证书需卸载重装时用它恢复）。 */
    public static String exportConfig(Context c) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("app", "tunneldeck");
            o.put("v", 1);
            for (String k : KEYS) o.put(k, get(c, k, ""));
            return o.toString();
        } catch (Exception e) { return ""; }
    }

    /** 导入配置，返回人类可读结果。 */
    public static String importConfig(Context c, String s) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(s);
            if (!"tunneldeck".equals(o.optString("app"))) return "不是轻隧面板的配置";
            int n = 0;
            for (String k : KEYS) {
                String v = o.optString(k, "");
                if (!v.isEmpty()) { set(c, k, v); n++; }
            }
            return "已恢复 " + n + " 项配置";
        } catch (Exception e) { return "配置解析失败，请确认复制完整"; }
    }

    /** 官方 API 签名：request_token = md5(request_time + md5(api_sk)) */
    public static String btToken(String sk, long t) {
        return md5(String.valueOf(t) + md5(sk));
    }

    public static String md5(String s) {
        try {
            byte[] b = java.security.MessageDigest.getInstance("MD5")
                    .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder o = new StringBuilder();
            for (byte x : b) o.append(String.format("%02x", x & 0xff));
            return o.toString();
        } catch (Exception e) { return ""; }
    }
}
