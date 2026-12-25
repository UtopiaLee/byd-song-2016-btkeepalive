package com.byd.btkeepalive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 车机通电启动 / 唤醒后自动拉起蓝牙常开服务
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Prefs.isAutoBoot(context) || !Prefs.isServiceEnabled(context)) {
            return;
        }
        Intent serviceIntent = new Intent(context, BtKeepAliveService.class);
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent != null ? intent.getAction() : null)
                && Prefs.isBootKickstartBt(context)) {
            serviceIntent.setAction(BtKeepAliveService.ACTION_KICKSTART_BT_APP);
        }
        try {
            context.startService(serviceIntent);
        } catch (Throwable ignored) {
        }
    }
}
