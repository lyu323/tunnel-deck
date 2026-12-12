package gg.tunneldeck.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** 面板内部数据：站点、键值凭据。凭据只落 App 私有目录。 */
public final class Store extends SQLiteOpenHelper {
    private static Store self;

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
