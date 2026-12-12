package gg.tunneldeck.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        if (!"1".equals(Store.get(c, "autostart", "0"))) return;
        Intent s = new Intent(c, CoreService.class).setAction(CoreService.ACTION_START);
        c.startForegroundService(s);
    }
}
