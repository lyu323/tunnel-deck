package gg.tunneldeck.app;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 轻量日志：内存环形 + 私有文件追加，带原因与建议字段。 */
public final class LogBus {
    private static final StringBuilder MEM = new StringBuilder();
    private static final int MAX = 200_000;

    private LogBus() {}

    private static synchronized void append(Context c, String lv, String tag, String msg) {
        String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String line = ts + "  " + lv + "  " + tag + "  " + msg + "\n";
        MEM.append(line);
        if (MEM.length() > MAX) MEM.delete(0, MEM.length() - MAX);
        File f = new File(c.getFilesDir(), "runtime.log");
        try (FileWriter w = new FileWriter(f, true)) { w.write(line); }
        catch (Exception ignored) {}
    }

    public static void i(Context c, String tag, String msg) { append(c, "I", tag, msg); }
    public static void w(Context c, String tag, String msg) { append(c, "W", tag, msg); }
    public static void e(Context c, String tag, String msg) { append(c, "E", tag, msg); }
    public static void reason(Context c, String tag, String reason, String advice) {
        append(c, "E", tag, "原因：" + reason + " · 建议：" + advice);
    }

    public static synchronized String read(Context c) {
        File f = new File(c.getFilesDir(), "runtime.log");
        if (f.exists()) {
            try {
                byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
                return new String(b, java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        return MEM.toString();
    }

    /** 最后一条告警/错误，供状态横幅与诊断卡显示。 */
    public static synchronized String lastProblem(Context c) {
        String all = read(c);
        String[] lines = all.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i];
            if (l.contains("  E  ") || l.contains("  W  ")) {
                String s = l.length() > 150 ? l.substring(0, 150) : l;
                return s.trim();
            }
        }
        return "";
    }

    public static void clear(Context c) {
        MEM.setLength(0);
        File f = new File(c.getFilesDir(), "runtime.log");
        if (f.exists()) { try { java.nio.file.Files.delete(f.toPath()); } catch (Exception ignored) {} }
        i(c, "日志", "日志已清空");
    }
}
