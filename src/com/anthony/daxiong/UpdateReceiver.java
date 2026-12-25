package com.anthony.daxiong;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 订阅定时自动更新 + 开机恢复调度（低频、非唤醒闹钟，不费电）。 */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            Core.scheduleAutoUpdate(context);
            // 开机自动连接（工具页开关）：已有配置且 VPN 已授权时直接拉起
            try {
                if (Core.prefs(context).getBoolean("bootAutoConnect", false)
                        && Core.activeProfile(context) != null
                        && android.net.VpnService.prepare(context) == null) {
                    Intent start = new Intent(context, DaxiongVpnService.class)
                            .setAction(DaxiongVpnService.ACTION_START);
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        context.startForegroundService(start);
                    } else {
                        context.startService(start);
                    }
                    Core.log("开机自动连接已拉起");
                }
            } catch (Exception e) {
                Core.log("开机自动连接失败：" + e.getMessage());
            }
            return;
        }
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                int ok = Core.updateAllSubscriptions(app);
                Core.log("订阅自动更新完成，成功 " + ok + " 个");
            } finally {
                pending.finish();
            }
        }, "daxiong-autoupdate").start();
    }
}
