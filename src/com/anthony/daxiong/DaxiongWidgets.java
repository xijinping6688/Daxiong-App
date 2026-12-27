package com.anthony.daxiong;
import com.anthony.daxiong.v002.R;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.widget.RemoteViews;

import org.json.JSONObject;

/**
 * 桌面小组件（6 款，液态玻璃 + 熊爪）：
 * 1 开关 2 状态+节点 3 实时速度 4 订阅剩余 5 模式切换 6 在线面板/连接数。
 * 刷新策略不费电：状态变化（Core.broadcastState）即时刷；连接中由 VPN 通知
 * 速度循环顺带低频刷速度/连接数；断开不轮询（updatePeriodMillis=0）。
 */
public final class DaxiongWidgets {
    public static final String ACTION_TOGGLE = "com.anthony.daxiong.v002.WIDGET_TOGGLE";
    public static final String ACTION_MODE = "com.anthony.daxiong.v002.WIDGET_MODE";

    private DaxiongWidgets() {}

    static final Class<?>[] PROVIDERS = {
            WidgetToggle.class, WidgetStatus.class, WidgetSpeed.class,
            WidgetTraffic.class, WidgetMode.class, WidgetPanel.class
    };

    /** 6 款小组件的展示名与 provider，供工具页添加引导用。 */
    public static final String[] LABELS = {
            "大雄开关（2×2）", "大雄状态（4×2）", "大雄速度（4×2）",
            "大雄流量（2×2）", "大雄模式（4×2）", "大雄面板（4×3）"
    };

    private static int layoutFor(Class<?> cls) {
        if (cls == WidgetToggle.class) return R.layout.widget_toggle;
        if (cls == WidgetStatus.class) return R.layout.widget_status;
        if (cls == WidgetSpeed.class) return R.layout.widget_speed;
        if (cls == WidgetTraffic.class) return R.layout.widget_traffic;
        if (cls == WidgetMode.class) return R.layout.widget_mode;
        return R.layout.widget_panel;
    }

    private static String modeLabel(String mode) {
        if ("global".equals(mode)) return "全局";
        if ("direct".equals(mode)) return "直连";
        return "规则";
    }

    /** 全部小组件刷新（状态变化时）。traffic 为 null 时不查核心速度。 */
    public static void updateAll(Context c) { updateAll(c, null, -1); }

    private static volatile long lastSpeedUpdateAt = 0;

    public static void updateAll(Context c, long[] traffic, int connCount) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            if (mgr == null) return;
            // 先数有没有小组件：桌面没放就零开销直接返回，不查核心、不建 RemoteViews
            int[][] allIds = new int[PROVIDERS.length][];
            boolean any = false, needTraffic = false;
            for (int i = 0; i < PROVIDERS.length; i++) {
                allIds[i] = mgr.getAppWidgetIds(new ComponentName(c, PROVIDERS[i]));
                if (allIds[i] != null && allIds[i].length > 0) {
                    any = true;
                    Class<?> cls = PROVIDERS[i];
                    if (cls == WidgetSpeed.class || cls == WidgetTraffic.class
                            || cls == WidgetPanel.class) needTraffic = true;
                }
            }
            if (!any) return;
            // 速度类刷新节流：3 秒内只刷一次，防频繁唤醒桌面/耗电（状态变化走无 traffic 路径不节流）
            if (traffic != null) {
                long now = System.currentTimeMillis();
                if (now - lastSpeedUpdateAt < 2500) return;
                lastSpeedUpdateAt = now;
            }
            long[] t = traffic;
            if (t == null && needTraffic && Core.isRunning(c)) {
                try { t = Core.traffic(); } catch (Exception ignored) {}
            }
            for (int i = 0; i < PROVIDERS.length; i++) {
                if (allIds[i] == null || allIds[i].length == 0) continue;
                RemoteViews rv = build(c, PROVIDERS[i], t, connCount);
                for (int id : allIds[i]) mgr.updateAppWidget(id, rv);
            }
        } catch (Exception e) {
            Core.log("小组件刷新失败：" + e);
        }
    }

    static void updateIds(Context c, AppWidgetManager mgr, Class<?> cls, int[] ids) {
        RemoteViews rv = build(c, cls, null, -1);
        for (int id : ids) mgr.updateAppWidget(id, rv);
    }

    private static PendingIntent togglePi(Context c, Class<?> cls) {
        Intent i = new Intent(c, cls).setAction(ACTION_TOGGLE);
        return PendingIntent.getBroadcast(c, cls.getName().hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent modePi(Context c, String mode) {
        Intent i = new Intent(c, WidgetMode.class).setAction(ACTION_MODE)
                .putExtra("mode", mode);
        return PendingIntent.getBroadcast(c, 7000 + mode.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openPi(Context c, boolean panel) {
        Intent i = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (panel) i.putExtra("shortcut", "panel");
        return PendingIntent.getActivity(c, panel ? 7101 : 7100, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static RemoteViews build(Context c, Class<?> cls, long[] traffic, int connCount) {
        boolean running = Core.isRunning(c);
        boolean starting = Core.isStarting(c);
        String node = Core.prefs(c).getString("node", "");
        String mode = Core.currentMode(c);
        String status = starting && !running ? "连接中…"
                : running ? "已连接" : "未连接";

        RemoteViews rv = new RemoteViews(c.getPackageName(), layoutFor(cls));
        // 小组件跟随液态玻璃设置：液态强度低用毛玻璃款，高用真液态款
        boolean frosted = Core.prefs(c).getInt("liquid", 88) <= 35;
        rv.setInt(R.id.w_root, "setBackgroundResource",
                running || starting
                        ? (frosted ? R.drawable.widget_glass_frosted_on
                                   : R.drawable.widget_glass_on)
                        : (frosted ? R.drawable.widget_glass_frosted
                                   : R.drawable.widget_glass));
        rv.setTextViewText(R.id.w_status,
                cls == WidgetTraffic.class ? "订阅剩余" : status);
        rv.setTextViewText(R.id.w_node,
                node == null || node.isEmpty() ? "大雄" : node);
        rv.setTextViewText(R.id.w_mode, modeLabel(mode) + "模式");
        // 电源钮（有此控件的款式才生效，RemoteViews 对不存在的 id 静默忽略）
        rv.setInt(R.id.w_power_btn, "setBackgroundResource",
                running || starting ? R.drawable.widget_power_on : R.drawable.widget_power_off);
        rv.setTextColor(R.id.w_power, running || starting ? 0xFF06283D : 0xFFFFFFFF);
        rv.setOnClickPendingIntent(R.id.w_power_btn, togglePi(c, cls));
        rv.setOnClickPendingIntent(R.id.w_root,
                cls == WidgetToggle.class ? togglePi(c, cls)
                        : openPi(c, cls == WidgetPanel.class));
        rv.setOnClickPendingIntent(R.id.w_open_area, openPi(c, cls == WidgetPanel.class));

        // 速度 / 流量（连接中由通知循环传入；没传且连接中则现查一次）
        long[] t = traffic;
        long upSpeed = t != null ? t[0] : 0, downSpeed = t != null ? t[1] : 0;
        long upTotal = t != null ? t[2] : 0, downTotal = t != null ? t[3] : 0;
        if (cls == WidgetTraffic.class) {
            rv.setTextViewText(R.id.w_sub_info, running
                    ? "本次 ↓ " + Core.fmtBytes(downTotal) + " · ↑ " + Core.fmtBytes(upTotal)
                    : "未连接");
        } else {
            rv.setTextViewText(R.id.w_down, "↓ " + Core.fmtSpeed(downSpeed));
            rv.setTextViewText(R.id.w_up, "↑ " + Core.fmtSpeed(upSpeed));
            rv.setTextViewText(R.id.w_total,
                    "本次 ↓ " + Core.fmtBytes(downTotal) + " · ↑ " + Core.fmtBytes(upTotal));
        }

        if (cls == WidgetTraffic.class) {
            JSONObject prof = Core.activeProfile(c);
            long total = prof != null ? prof.optLong("subTotal") : 0;
            long used = prof != null
                    ? Math.max(0, prof.optLong("subUpload")) + Math.max(0, prof.optLong("subDownload"))
                    : 0;
            if (total > 0) {
                rv.setTextViewText(R.id.w_sub_left, Core.fmtBytes(Math.max(0, total - used)));
                rv.setProgressBar(R.id.w_progress, 1000,
                        (int) Math.min(1000, used * 1000 / total), false);
                long expire = prof.optLong("subExpire", -1);
                String extra = "共 " + Core.fmtBytes(total);
                if (expire > 0) {
                    long days = Math.max(0,
                            (expire * 1000 - System.currentTimeMillis()) / 86400000L);
                    extra += " · 剩 " + days + " 天";
                }
                String cur = running
                        ? "本次 ↓ " + Core.fmtBytes(downTotal) + " · ↑ " + Core.fmtBytes(upTotal)
                        : "未连接";
                rv.setTextViewText(R.id.w_sub_info, extra + "\n" + cur);
            } else {
                rv.setTextViewText(R.id.w_sub_left, "--");
                rv.setProgressBar(R.id.w_progress, 1000, 0, false);
            }
        }

        if (cls == WidgetMode.class) {
            int[] btns = {R.id.w_mode_rule, R.id.w_mode_global, R.id.w_mode_direct};
            String[] modes = {"rule", "global", "direct"};
            for (int i = 0; i < 3; i++) {
                boolean sel = modes[i].equals(mode);
                rv.setInt(btns[i], "setBackgroundResource",
                        sel ? R.drawable.widget_power_on : R.drawable.widget_chip);
                rv.setTextColor(btns[i], sel ? 0xFF06283D : 0xFFFFFFFF);
                rv.setOnClickPendingIntent(btns[i], modePi(c, modes[i]));
            }
            rv.setTextViewText(R.id.w_status, status + " · " + modeLabel(mode));
        }

        if (cls == WidgetPanel.class) {
            int conn = connCount >= 0 ? connCount
                    : Core.prefs(c).getInt("widgetConnCount", 0);
            rv.setTextViewText(R.id.w_conn, running ? "连接 " + conn + " 条" : "连接 0 条");
        }
        return rv;
    }

    /** 点电源钮开关代理（与磁贴同逻辑：无配置/无 VPN 权限时打开 App 处理）。 */
    static void toggle(Context c) {
        if (Core.isRunning(c) || Core.isStarting(c)) {
            c.startService(new Intent(c, DaxiongVpnService.class)
                    .setAction(DaxiongVpnService.ACTION_STOP));
            return;
        }
        if (Core.activeProfile(c) == null || VpnService.prepare(c) != null) {
            Intent open = new Intent(c, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("autostart", true);
            c.startActivity(open);
            return;
        }
        c.startForegroundService(new Intent(c, DaxiongVpnService.class)
                .setAction(DaxiongVpnService.ACTION_START));
    }

    /** 模式小组件点按：后台切模式（断旧连接等逻辑在 Core.setMode），再刷全部小组件。 */
    static void switchMode(final Context c, final String mode) {
        new Thread(() -> {
            Core.setMode(c, mode);
            Intent i = new Intent(Core.ACTION_STATE).setPackage(c.getPackageName());
            c.sendBroadcast(i);
            updateAll(c);
        }, "daxiong-widget-mode").start();
        // 先乐观刷新选中态，手感跟手
        Core.prefs(c).edit().putString("mode", mode).apply();
        updateAll(c);
    }

    /** 6 款共用基类：处理开关/模式点按与系统更新。 */
    public static abstract class Base extends AppWidgetProvider {
        @Override
        public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
            updateIds(c, mgr, getClass(), ids);
        }

        @Override
        public void onAppWidgetOptionsChanged(Context c, AppWidgetManager mgr,
                                              int id, Bundle opts) {
            updateIds(c, mgr, getClass(), new int[]{id});
        }

        @Override
        public void onReceive(Context c, Intent intent) {
            String a = intent != null ? intent.getAction() : null;
            if (ACTION_TOGGLE.equals(a)) {
                toggle(c);
                updateAll(c);
                return;
            }
            if (ACTION_MODE.equals(a)) {
                String mode = intent.getStringExtra("mode");
                if (mode != null) switchMode(c, mode);
                return;
            }
            super.onReceive(c, intent);
        }
    }
}
