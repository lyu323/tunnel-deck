package gg.tunneldeck.app;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;

import org.json.JSONObject;

/** 常驻前台服务：持有内置面板、Nginx/PHP/DB 与隧道进程，定时探活并自动恢复。 */
public class CoreService extends Service {

    public static final String ACTION_START = "td.start";
    public static final String ACTION_STOP_ALL = "td.stop_all";
    public static final String ACTION_START_ALL = "td.start_all";
    public static final String ACTION_START_STACK = "td.start_stack";
    public static final String ACTION_STOP_STACK = "td.stop_stack";
    public static final String ACTION_RELOAD_NGINX = "td.reload_nginx";
    public static final String ACTION_BIND_ALL = "td.bind_all";
    public static final String ACTION_START_TUNNEL = "td.start_tunnel";
    public static final String ACTION_STOP_TUNNEL = "td.stop_tunnel";
    public static final String ACTION_PULL_CONFIG = "td.pull_config";
    public static final String ACTION_RECHECK = "td.recheck";
    public static final String ACTION_BATTERY = "td.battery";
    public static final String ACTION_ROM_SETTINGS = "td.rom";
    public static final String ACTION_NOTIF_SETTINGS = "td.notif";

    private static volatile Context appCtx;
    private static volatile long startedAt = 0L;
    private static volatile String state = "停止";
    private static volatile String linkState = "未探测";
    private static volatile String official = "未同步";
    private static volatile boolean running = false;

    // 必须跑在后台线程：Socket / HttpURLConnection 在主线程会被
    // NetworkOnMainThreadException 掐断，表现为「探测超时」「回查失败」假故障。
    private HandlerThread worker;
    private Handler h;
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private int ticks = 0;

    private final Runnable probe = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!WebPanel.alive()) WebPanel.start(CoreService.this);
            NativeStack.probe(CoreService.this);
            TunnelEngine.probe(CoreService.this);
            // 公网探活每 5 轮（15 秒）一次，别刷屏也别拖慢前台
            if (ticks++ % 5 == 0) linkState = TunnelEngine.linkProbe(CoreService.this);
            refreshNotif();
            h.postDelayed(this, 3000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        appCtx = getApplicationContext();
        worker = new HandlerThread("td-worker");
        worker.start();
        h = new Handler(worker.getLooper());
        Store.init(this);
        Notif.ensure(this);
        LogBus.i(this, "服务", "前台服务已创建");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? ACTION_START : intent.getAction();
        if (a == null) a = ACTION_START;
        if (!running) boot();
        dispatch(a);
        return START_STICKY;
    }

    private void boot() {
        running = true;
        if (startedAt == 0L) startedAt = System.currentTimeMillis();
        startForeground(Notif.ID, Notif.build(this, "启动中", startedAt, WebPanel.hits()));
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tunneldeck:runtime");
            wake.acquire();
        } catch (Throwable t) { LogBus.w(this, "保活", "唤醒锁不可用，已忽略"); }
        WebPanel.start(this);
        state = "运行中";
        refreshNotif();
        h.postDelayed(probe, 3000);
    }

    private void dispatch(String a) {
        switch (a) {
            case ACTION_START_ALL:
                NativeStack.start(this);
                TunnelEngine.start(this);
                break;
            case ACTION_START_STACK: NativeStack.start(this); break;
            case ACTION_STOP_STACK: NativeStack.stop(this); break;
            case ACTION_RELOAD_NGINX: NativeStack.reload(this); break;
            case ACTION_BIND_ALL: TunnelEngine.bindAll(this); break;
            case ACTION_START_TUNNEL: TunnelEngine.start(this); break;
            case ACTION_STOP_TUNNEL: TunnelEngine.stop(this); break;
            case ACTION_PULL_CONFIG: TunnelEngine.pullOfficial(this); break;
            case ACTION_RECHECK:
                h.post(() -> {
                    official = TunnelEngine.recheck(this);
                    linkState = TunnelEngine.linkProbe(this);
                    refreshNotif();
                });
                break;
            case ACTION_BATTERY: case ACTION_ROM_SETTINGS: case ACTION_NOTIF_SETTINGS:
                main.post(() -> openSettings(a));
                break;
            case ACTION_STOP_ALL:
                shutdown();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                return;               // 已停止，不能再发一条「已停止」通知
            default: break;
        }
        refreshNotif();
    }

    private void openSettings(String a) {
        try {
            Intent i;
            if (ACTION_BATTERY.equals(a)) {
                i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
            } else if (ACTION_ROM_SETTINGS.equals(a)) {
                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + getPackageName()));
            } else {
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { LogBus.w(this, "设置", "系统设置页不可打开"); }
    }

    private void shutdown() {
        running = false;
        h.removeCallbacks(probe);
        TunnelEngine.stop(this);
        NativeStack.stop(this);
        WebPanel.stop();
        if (wake != null && wake.isHeld()) wake.release();
        state = "已停止";
        startedAt = 0L;
        LogBus.i(this, "服务", "已停止全部");
    }

    private void refreshNotif() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(Notif.ID, Notif.build(this, state, startedAt, WebPanel.hits()));
    }

    @Override public void onDestroy() {
        shutdown();
        if (worker != null) { worker.quitSafely(); worker = null; }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i) { return null; }

    public static JSONObject snapshot() {
        JSONObject o = new JSONObject();
        try {
            o.put("panel", running ? "运行中" : "停止");
            o.put("nginx", NativeStack.status("nginx"));
            o.put("php", NativeStack.status("php"));
            o.put("db", NativeStack.status("db"));
            o.put("tunnel", TunnelEngine.status());
            o.put("official", official);
            o.put("link", linkState);
            o.put("uptime", duration(startedAt));
            o.put("clock", clock(startedAt));
            o.put("hits", String.valueOf(WebPanel.hits()));
            o.put("files", String.valueOf(WebPanel.fileCount()));
            o.put("sites", appCtx == null ? "0" : String.valueOf(Store.siteCount(appCtx)));
            String d = appCtx == null ? "" : Store.get(appCtx, "domain", "");
            o.put("domain", d.isEmpty() ? "未配置" : d);
            o.put("ports", appCtx == null ? "—" : Ports.summary(appCtx));
            o.put("local", appCtx == null ? "—" : Ports.localAddress(appCtx));
            o.put("node", appCtx == null ? "—" : Ports.node(appCtx) + ":" + Ports.nodePort(appCtx));
            o.put("issue", TunnelEngine.issue());
        } catch (Exception ignored) {}
        return o;
    }

    public static String duration(long start) {
        if (start <= 0) return "—";
        long s = (System.currentTimeMillis() - start) / 1000;
        return String.format(java.util.Locale.CHINA, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
    }

    public static String clock(long start) {
        if (start <= 0) return "—";
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA)
                .format(new java.util.Date(start));
    }

    static void setOfficial(String s) { official = s; }
    static void setState(String s) { state = s; }
    static boolean isRunning() { return running; }
    static long started() { return startedAt; }
}
