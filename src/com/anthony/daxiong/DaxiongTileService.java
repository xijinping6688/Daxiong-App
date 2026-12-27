package com.anthony.daxiong;
import com.anthony.daxiong.v002.R;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * 快捷设置熊爪磁贴一键启停（借鉴 成熟客户端 的磁贴）。
 * 图标为单色熊爪矢量图，系统按磁贴状态着色；副标题显示模式与当前节点。
 * 状态变化由 Core.broadcastState 调 requestListeningState 触发刷新。
 */
public class DaxiongTileService extends TileService {

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        updateTile();
    }

    @Override
    public void onTileRemoved() {
        super.onTileRemoved();
        Core.log("熊爪磁贴已从快捷设置移除");
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    private String modeLabel() {
        String mode = Core.currentMode(this);
        if ("global".equals(mode)) return "全局";
        if ("direct".equals(mode)) return "直连";
        return "规则";
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean running = Core.isRunning(this);
        boolean starting = Core.isStarting(this);
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_paw));
        tile.setLabel("大雄");
        tile.setState((running || starting) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            if (starting && !running) {
                tile.setSubtitle("连接中…");
            } else if (running) {
                String node = Core.prefs(this).getString("node", "");
                tile.setSubtitle(node == null || node.isEmpty()
                        ? "已开启 · " + modeLabel()
                        : "已开启 · " + node);
            } else {
                tile.setSubtitle("已关闭");
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            tile.setStateDescription((running || starting) ? "已开启" : "已关闭");
        }
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (Core.isRunning(this) || Core.isStarting(this)) {
            Core.setRunning(this, false);
            Intent stop = new Intent(this, DaxiongVpnService.class)
                    .setAction(DaxiongVpnService.ACTION_STOP);
            startService(stop);
            Tile tile = getQsTile();
            if (tile != null) {
                tile.setState(Tile.STATE_INACTIVE);
                if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle("已关闭");
                tile.updateTile();
            }
            return;
        }
        if (Core.activeProfile(this) == null || VpnService.prepare(this) != null) {
            Intent open = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("autostart", true);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 2, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(open);
            }
            return;
        }
        Core.setStarting(this, true);
        Intent start = new Intent(this, DaxiongVpnService.class)
                .setAction(DaxiongVpnService.ACTION_START);
        startForegroundService(start);
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setState(Tile.STATE_ACTIVE);
            if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle("连接中…");
            tile.updateTile();
        }
    }
}
