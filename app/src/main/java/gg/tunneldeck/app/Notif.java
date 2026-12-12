package gg.tunneldeck.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 前台通知：开始时刻 + 实时运行时长，秒级刷新。 */
public final class Notif {
    public static final String CH = "tunneldeck_runtime";
    public static final int ID = 1;

    private Notif() {}

    public static void ensure(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(CH, "运行环境",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("面板、Nginx 与隧道的运行状态");
            nm.createNotificationChannel(ch);
        }
    }

    public static Notification build(Context c, String state, long startedAt, int hits) {
        ensure(c);
        String up = CoreService.duration(startedAt);
        String begin = CoreService.clock(startedAt);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(c, CH);
        } else {
            b = new Notification.Builder(c);
        }
        Intent open = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop = new Intent(c, CoreService.class).setAction(CoreService.ACTION_STOP_ALL);
        PendingIntent ps = PendingIntent.getService(c, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("轻隧面板 · " + state)
                .setContentText("开始 " + begin + " · 已运行 " + up)
                .setStyle(new Notification.BigTextStyle().bigText(
                        "开始 " + begin + " · 已运行 " + up + "\n" +
                        "本机 " + Ports.localAddress(c) + " · 面板 " + Ports.panel(c) + "\n" +
                        "隧道 " + TunnelEngine.status() +
                        (TunnelEngine.issue().isEmpty() ? "" : " · " + TunnelEngine.issue())))
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_media_pause, "停止全部", ps)
                .build();
    }
}
