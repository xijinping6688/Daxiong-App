package com.anthony.daxiong;
import com.anthony.daxiong.v002.R;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.oviron.libmihomo.Clash;
import io.github.oviron.libmihomo.TunInterface;

/**
 * 大雄 VPN 服务（v0.0.1 重写）。
 *
 * 底子流程（ClashMetaForAndroid 久经验证的做法）：
 * quickSetup 下发配置 -> Builder 建 TUN（172.19.0.1/30 + IPv6 fdfe:dcba:9876::1/126，
 * 全路由，DNS 指向 TUN 内地址）-> detachFd 交核心 sing-tun -> protect 防回环。
 * DNS 劫持传 0.0.0.0 全劫持（不只劫持 TUN 内 DNS，防 App 自带 DNS 绕过 fake-ip）。
 * 默认协议栈 gvisor（Android 上最稳）；MTU 9000 与核心一致。
 * 不调用核心 suspended——那会让 tunnel 丢弃全部流量（旧版无流量嫌疑之一）。
 */
public class DaxiongVpnService extends VpnService {
    public static final String ACTION_START = "com.anthony.daxiong.v002.START";
    public static final String ACTION_STOP = "com.anthony.daxiong.v002.STOP";
    private static final String CHANNEL = "daxiong_vpn";
    private static final int NOTIF_ID = 1;
    private static final int MTU = 9000;
    private static final String ADDR4 = "172.19.0.1";
    private static final String DNS4 = "172.19.0.2";
    private static final String ADDR6 = "fdfe:dcba:9876::1";
    private static final String DNS6 = "fdfe:dcba:9876::2";

    private final AtomicBoolean starting = new AtomicBoolean(false);
    private final AtomicInteger protectCount = new AtomicInteger(0);

    // TunInterface.protect 返回 void，与 VpnService.protect(boolean) 冲突，故用委托对象
    private final TunInterface tunInterface = new TunInterface() {
        @Override public void protect(int fd) {
            boolean ok = DaxiongVpnService.this.protect(fd);
            if (protectCount.incrementAndGet() == 1) {
                Core.log("protect 已生效（首个出站 socket，ok=" + ok + "）");
            }
        }
        @Override public String resolverProcess(int protocol, String source, String target, int uid) {
            return "";
        }
    };

    private volatile String exitIp = "";
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile boolean firstNetwork = true;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopVpn("用户停止");
            return START_NOT_STICKY;
        }
        if (Core.isRunning(this) || !starting.compareAndSet(false, true)) {
            Core.refreshTile(this);
            return START_NOT_STICKY;
        }
        Core.setStarting(this, true);
        startForegroundWithNotification("正在连接…");
        new Thread(this::startVpn, "daxiong-start").start();
        return START_NOT_STICKY;
    }

    private void startVpn() {
        try {
            // 1) 下发配置（每次都完整下发，选中节点/模式/Running 状态都刷新）
            String err = Core.quickSetup(this);
            if (err != null) { fail(err); return; }

            // 2) 建 TUN
            boolean ipv6 = Core.prefs(this).getBoolean("ipv6", true);
            Builder builder = new Builder();
            builder.setSession("大雄");
            builder.setMtu(MTU);
            builder.addAddress(ADDR4, 30);
            builder.addRoute("0.0.0.0", 0);
            builder.addDnsServer(DNS4);
            if (ipv6) {
                try {
                    builder.addAddress(ADDR6, 126);
                    builder.addRoute("::", 0);
                    builder.addDnsServer(DNS6);
                } catch (Exception e) {
                    ipv6 = false;
                    Core.log("IPv6 TUN 不可用，降级 IPv4：" + e.getMessage());
                }
            }
            builder.setBlocking(false);
            if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false);
            applyPerApp(builder);

            ParcelFileDescriptor pfd = builder.establish();
            if (pfd == null) {
                fail("VPN 通道建立失败（权限被收回或被其他 VPN 占用）");
                return;
            }

            // 3) fd 交核心，DNS 全劫持
            String stack = Core.prefs(this).getString("stack2", "gvisor");
            String address = ADDR4 + "/30" + (ipv6 ? "," + ADDR6 + "/126" : "");
            int fd = pfd.detachFd();
            String tunErr = Clash.INSTANCE.startTUN(fd, tunInterface, "daxiong", stack,
                    address, "0.0.0.0", MTU);
            if (tunErr != null && !tunErr.isEmpty()) {
                fail("TUN 启动失败：" + tunErr);
                return;
            }

            protectCount.set(0);
            Core.prefs(this).edit().remove("lastError").apply();
            Core.setRunning(this, true);
            String node = Core.prefs(this).getString("node", "");
            String mode = modeLabel(Core.prefs(this).getString("mode", "rule"));
            exitIp = "";
            lastDownSpeed = 0;
            lastUpSpeed = 0;
            updateNotification();
            Core.log("VPN 已连接 stack=" + stack + " ipv6=" + ipv6 + " 模式=" + mode + " 节点=" + node);
            registerNetworkCallback();

            // 4) 连通性自检 + 可选自动选最快
            new Thread(this::selfCheck, "daxiong-check").start();
            new Thread(this::notifSpeedLoop, "daxiong-notif").start();
            if (Core.prefs(this).getBoolean("autoPick", false)) {
                new Thread(this::autoPickFastest, "daxiong-autopick").start();
            }
        } catch (Throwable t) {
            fail("启动失败：" + t.getMessage());
        } finally {
            starting.set(false);
            if (!Core.isRunning(this)) Core.setStarting(this, false);
        }
    }

    /** 已连接时长 01:23:45（超过一天显示 1天 01:23:45）。 */
    private String connectedDuration() {
        long started = Core.prefs(this).getLong("startedAt", 0);
        if (started <= 0) return "";
        long sec = Math.max(0, (System.currentTimeMillis() - started) / 1000);
        long d = sec / 86400;
        String hms = String.format(java.util.Locale.CHINA, "%02d:%02d:%02d",
                (sec % 86400) / 3600, (sec % 3600) / 60, sec % 60);
        return d > 0 ? d + "天 " + hms : hms;
    }

    /** 通知文案一行：节点 · 模式 · 已连接时长。不堆叠、不写吓人的话。 */
    private String notifText() {
        String node = Core.prefs(this).getString("node", "");
        String mode = modeLabel(Core.prefs(this).getString("mode", "rule"));
        StringBuilder sb = new StringBuilder();
        if (!node.isEmpty()) sb.append(node).append(" · ");
        sb.append(mode).append("模式");
        String dur = connectedDuration();
        if (!dur.isEmpty()) sb.append(" · 已连接 ").append(dur);
        return sb.toString();
    }

    /**
     * 连接后自检（只记日志，绝不误报吓用户）：
     * 延迟 3 秒开始、多端点重试 3 轮；期间核心有实际下行流量也算通。
     * 探活全失败只写日志，通知保持「已连接 · 模式 · 节点」。
     */
    private void selfCheck() {
        try {
            Thread.sleep(3000);
            long down0 = Core.traffic()[3];
            for (int round = 0; round < 3; round++) {
                if (!Core.isRunning(this)) return;
                int ms = Core.probeConnectivity();
                long down1 = Core.traffic()[3];
                if (ms >= 0 || down1 - down0 > 20 * 1024) {
                    exitIp = Core.queryExitIp();
                    Core.log("自检通过：连通" + (ms >= 0 ? " " + ms + "ms" : "（有实际流量）")
                            + (exitIp.isEmpty() ? "" : "，出口 " + exitIp));
                    if (Core.isRunning(this)) updateNotification();
                    return;
                }
                if (round < 2) Thread.sleep(4000);
            }
            Core.log("自检未通：多端点探活均失败（仅记录，不影响使用；若确实上不了网换个节点）");
        } catch (Exception ignored) {}
    }

    private volatile long lastDownSpeed = 0;
    private volatile long lastUpSpeed = 0;

    /** 通知速度：连接中 1.5 秒刷新标题里的 ↓/↑ 速度，断开自动停，不费电。 */
    private void notifSpeedLoop() {
        try {
            int cycle = 0;
            while (Core.isRunning(this)) {
                Thread.sleep(1500);
                if (!Core.isRunning(this)) return;
                long[] t = Core.traffic();
                lastUpSpeed = t[0];
                lastDownSpeed = t[1];
                updateNotification();
                // 小组件低频刷新：约 3 秒刷速度、约 6 秒带连接数；断开循环即停，不轮询
                cycle++;
                if (cycle % 4 == 0) Core.refreshTile(this);
                if (cycle % 2 == 0) {
                    int conn = -1;
                    if (cycle % 4 == 0) {
                        try {
                            conn = Core.connections(this).length();
                            Core.prefs(this).edit().putInt("widgetConnCount", conn).apply();
                        } catch (Exception ignored) {}
                    }
                    DaxiongWidgets.updateAll(this, t, conn);
                }
            }
        } catch (Exception ignored) {}
    }

    /**
     * 分应用代理（v2rayNG/ClashMetaForAndroid 式）真正下发到 TUN：
     * 全部=除大雄自身外全走；仅选中=addAllowedApplication 白名单；
     * 选中绕过=addDisallowedApplication 黑名单。连接中修改由界面自动重连生效。
     */
    private void applyPerApp(Builder builder) {
        SharedPreferences p = Core.prefs(this);
        String mode = p.getString("perAppMode", "all");
        Set<String> apps = p.getStringSet("perAppList", null);
        int applied = 0;
        try {
            if ("only".equals(mode) && apps != null && !apps.isEmpty()) {
                for (String pkg : apps) {
                    if (!pkg.equals(getPackageName())) {
                        try { builder.addAllowedApplication(pkg); applied++; }
                        catch (PackageManager.NameNotFoundException ignored) {}
                    }
                }
                Core.log("分应用：仅选中 " + applied + " 个应用走代理");
            } else {
                if ("only".equals(mode)) {
                    Core.log("分应用：仅选中模式但未选应用，暂按全部走代理");
                }
                builder.addDisallowedApplication(getPackageName());
                if ("bypass".equals(mode) && apps != null) {
                    for (String pkg : apps) {
                        if (pkg.equals(getPackageName())) continue;
                        try { builder.addDisallowedApplication(pkg); applied++; }
                        catch (PackageManager.NameNotFoundException ignored) {}
                    }
                    Core.log("分应用：选中绕过 " + applied + " 个应用直连");
                }
            }
        } catch (Exception e) {
            Core.log("分应用设置失败：" + e);
        }
    }

    private void autoPickFastest() {
        try {
            String profileId = Core.prefs(this).getString("activeProfile", "");
            String nodeAtStart = Core.prefs(this).getString("node", "");
            String yaml = Core.activeYaml(this);
            if (yaml == null) return;
            java.util.List<Core.Node> nodes = Core.parseNodes(yaml);
            if (nodes.isEmpty() || nodes.size() > 80) return;
            Core.Node best = null;
            int bestMs = Integer.MAX_VALUE;
            for (Core.Node n : nodes) {
                int ms = Core.testDelay(this, n);
                if (ms > 0 && ms < bestMs) { bestMs = ms; best = n; }
            }
            // 测速期间用户切了机场或手动选了节点：放弃自动选择，不覆盖
            if (best != null && Core.isRunning(this)
                    && profileId.equals(Core.prefs(this).getString("activeProfile", ""))
                    && nodeAtStart.equals(Core.prefs(this).getString("node", ""))) {
                Core.selectNodeForProfile(this, profileId, best.name);
                Core.closeAllConnections(this);
                Core.log("自动选择最优节点：" + best.name + "（" + bestMs + "ms）");
                updateNotification();
            }
        } catch (Exception e) {
            Core.log("自动选节点失败：" + e);
        }
    }

    /** 网络切换（Wi-Fi/流量）后重置核心连接，避免旧连接卡死。 */
    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm == null || networkCallback != null) return;
            firstNetwork = true;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    if (firstNetwork) { firstNetwork = false; return; }
                    if (Core.isRunning(DaxiongVpnService.this)) {
                        Core.log("网络已切换，重置连接");
                        new Thread(() -> Core.resetConnections(DaxiongVpnService.this)).start();
                    }
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception ignored) {}
    }

    private void unregisterNetworkCallback() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null && networkCallback != null) {
                cm.unregisterNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {}
        networkCallback = null;
    }

    private void fail(String msg) {
        if (!msg.contains("[核心]")) {
            String tail = Core.lastCoreLogs(4);
            if (!tail.isEmpty()) msg = msg + "\n" + tail;
        }
        Core.log(msg);
        Core.prefs(this).edit().putString("lastError", msg).apply();
        Core.setRunning(this, false);
        unregisterNetworkCallback();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void stopVpn(String reason) {
        try { Clash.INSTANCE.stopTun(); } catch (Throwable ignored) {}
        Core.setRunning(this, false);
        Core.log("VPN 已停止（" + reason + "）");
        unregisterNetworkCallback();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onRevoke() {
        stopVpn("系统撤销 VPN 权限");
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        if (Core.isRunning(this)) {
            try { Clash.INSTANCE.stopTun(); } catch (Throwable ignored) {}
            Core.setRunning(this, false);
        }
        unregisterNetworkCallback();
        super.onDestroy();
    }

    static String modeLabel(String mode) {
        if ("global".equals(mode)) return "全局";
        if ("direct".equals(mode)) return "直连";
        return "规则";
    }

    // ---------- 通知（只保留一条） ----------
    private void startForegroundWithNotification(String text) {
        Notification n = buildNotification(text);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    /** 已连接通知：标题实时速度，正文节点·模式·已连接时长，展开看出口。 */
    private void updateNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        String title = "大雄  ↓ " + Core.fmtSpeed(lastDownSpeed)
                + "  ↑ " + Core.fmtSpeed(lastUpSpeed);
        String text = notifText();
        String big = text + "\n↓ 下载 " + Core.fmtSpeed(lastDownSpeed)
                + " · ↑ 上传 " + Core.fmtSpeed(lastUpSpeed)
                + (exitIp.isEmpty() ? "" : "\n出口 IP " + exitIp);
        nm.notify(NOTIF_ID, buildNotification(title, text, big));
    }

    private Notification buildNotification(String text) {
        return buildNotification("大雄", text, null);
    }

    private Notification buildNotification(String title, String text, String bigText) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "大雄连接状态",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, DaxiongVpnService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tile_paw)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(Core.isRunning(this)
                        && Core.prefs(this).getLong("startedAt", 0) > 0)
                .setWhen(Core.prefs(this).getLong("startedAt",
                        System.currentTimeMillis()))
                .setUsesChronometer(Core.isRunning(this))
                .addAction(new Notification.Action.Builder(null, "停止", stopPi).build());
        if (bigText != null) {
            b.setStyle(new Notification.BigTextStyle().bigText(bigText));
        }
        return b.build();
    }
}
