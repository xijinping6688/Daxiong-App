package com.anthony.daxiong;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** 桌面快捷方式钉住成功回调：只提示，不拉起 App。 */
public class ShortcutReceiver extends BroadcastReceiver {
    public static final String ACTION_PINNED = "com.anthony.daxiong.v002.SHORTCUT_PINNED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_PINNED.equals(intent.getAction())) {
            Core.log("已添加到桌面到桌面");
            Toast.makeText(context, "已添加到桌面", Toast.LENGTH_SHORT).show();
        }
    }
}
