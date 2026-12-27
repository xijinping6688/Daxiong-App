package com.anthony.daxiong;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.oviron.libmihomo.Clash;
import io.github.oviron.libmihomo.InvokeInterface;

/**
 * 大雄核心层（v0.0.1 重写）。
 *
 * 底子：ClashMetaForAndroid 久经验证的 Android 接入流程——quickSetup 下发配置、
 * VpnService 建 TUN、detachFd 交核心、protect 防回环、DNS 全劫持 + fake-ip。
 * 删掉的坏处：旧版退后台调用核心 suspended（会让 tunnel 进入 Suspend 丢弃全部
 * 流量）、同配置跳过重加载（选中节点/模式可能不生效）、只劫持单个 DNS 地址、
 * 只建 IPv4 TUN（IPv6 流量绕过/卡住）、连接数据解析类型错误（连接页永远空）。
 * 续上的优点：多订阅管理与自动更新（Clash Mi）、连接/规则命中页（sing-box/
 * Clash Mi）、剪贴板/深链/链接导入与分应用（v2rayNG/NekoBox）、订阅用量展示
 * 与一键首页（Hiddify/Happ）、节点卡片与地区标识（Stash/Shadowrocket）、
 * 快捷磁贴与通知（/ClashMetaForAndroid）。
 */
public final class Core {
    private Core() {}

    public static final String TAG = "Daxiong";
    public static final String PREFS = "daxiong";
    public static final String ACTION_STATE = "com.anthony.daxiong.v002.STATE";
    public static final String ACTION_AUTO_UPDATE = "com.anthony.daxiong.v002.AUTO_UPDATE";
    public static final int MIXED_PORT = 7890;
    public static final String APP_VERSION = "0.02";
    public static final String CORE_VERSION = "mihomo v1.19.36";

    // ---------- 日志（内存环形 500 行，不写盘） ----------
    private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
    public static void log(String msg) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date()) + " " + msg;
        synchronized (LOGS) {
            LOGS.addLast(line);
            while (LOGS.size() > 500) LOGS.removeFirst();
        }
        Log.i(TAG, msg);
    }
    public static String logText() {
        synchronized (LOGS) { return String.join("\n", LOGS); }
    }
    public static String lastCoreLogs(int n) {
        synchronized (LOGS) {
            List<String> core = new ArrayList<>();
            for (String line : LOGS) if (line.contains("[核心]")) core.add(line);
            int from = Math.max(0, core.size() - n);
            return String.join("\n", core.subList(from, core.size()));
        }
    }
    public static void clearLogs() { synchronized (LOGS) { LOGS.clear(); } }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 节点/配置选择互斥锁：选节点、切机场、预选串行执行，防竞态串台。 */
    private static final Object SELECT_LOCK = new Object();

    /** 关键选择同步落盘（commit）：重启/杀进程也不丢，apply 异步写可能被杀掉。 */
    private static void commit(SharedPreferences.Editor e) { e.commit(); }

    // ---------- 运行状态 ----------
    // 内存态为真值：VPN 前台服务活着进程就在，进程死了 VPN 也死了；
    // 只靠 prefs 会在进程被杀后留下假的 running=true，磁贴假亮。
    private static volatile Boolean memRunning = null;
    private static volatile Boolean memStarting = null;
    public static boolean isRunning(Context c) {
        Boolean m = memRunning;
        return m != null ? m : prefs(c).getBoolean("running", false);
    }
    public static boolean isStarting(Context c) {
        Boolean m = memStarting;
        return m != null ? m : prefs(c).getBoolean("starting", false);
    }

    public static void setStarting(Context c, boolean starting) {
        memStarting = starting;
        // commit 同步落盘：磁贴服务随即被系统拉起读状态，不能读到 apply 未刷的旧值
        prefs(c).edit().putBoolean("starting", starting).commit();
        broadcastState(c);
    }

    public static void setRunning(Context c, boolean running) {
        memRunning = running;
        memStarting = false;
        SharedPreferences.Editor e = prefs(c).edit()
                .putBoolean("running", running)
                .putBoolean("starting", false);
        if (running) e.putLong("startedAt", System.currentTimeMillis());
        e.commit();
        if (!running) resetTrafficBaseline();
        broadcastState(c);
    }

    /** 主动让系统刷新快捷磁贴（下拉打开、回到 App、状态变化时都可调）。 */
    public static void refreshTile(Context c) {
        try {
            android.service.quicksettings.TileService.requestListeningState(c,
                    new android.content.ComponentName(c.getPackageName(),
                            DaxiongTileService.class.getName()));
        } catch (Exception ignored) {}
    }

    private static void broadcastState(Context c) {
        Intent i = new Intent(ACTION_STATE).setPackage(c.getPackageName());
        c.sendBroadcast(i);
        DaxiongWidgets.updateAll(c);
        refreshTile(c);
        // 部分 ROM（vivo 等）QS 面板会缓存磁贴状态，单次请求可能被吞：
        // 延迟再请求两次，确保磁贴最终与真实开关一致。
        try {
            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            final Context app = c.getApplicationContext();
            h.postDelayed(() -> refreshTile(app), 350);
            h.postDelayed(() -> refreshTile(app), 1200);
        } catch (Exception ignored) {}
    }

    // ---------- 核心加载与 action 调用 ----------
    private static volatile boolean coreLoaded = false;
    private static volatile boolean coreSetupDone = false;
    public static boolean isCoreSetup() { return coreSetupDone; }

    public static synchronized String loadCore(Context c) {
        if (coreLoaded) return null;
        try {
            Clash.INSTANCE.load(c.getApplicationInfo().nativeLibraryDir);
            int abi = Clash.INSTANCE.bridgeABI();
            if (abi != Clash.EXPECTED_BRIDGE_ABI) {
                return "核心 ABI 不匹配：" + abi + "，期望 " + Clash.EXPECTED_BRIDGE_ABI;
            }
            Clash.INSTANCE.setEventListener(new InvokeInterface() {
                @Override public void onResult(String event) { handleEvent(event); }
            });
            coreLoaded = true;
            log("核心已加载 " + CORE_VERSION);
            return null;
        } catch (Throwable t) {
            log("核心加载失败：" + t);
            return "核心加载失败：" + t.getMessage();
        }
    }

    private static void handleEvent(String event) {
        try {
            JSONObject env = new JSONObject(event);
            JSONObject data = env.optJSONObject("data");
            if (data == null) return;
            if ("log".equals(data.optString("type"))) {
                Object d = data.opt("data");
                if (d instanceof JSONObject) {
                    log("[核心] " + ((JSONObject) d).optString("payload", d.toString()));
                } else if (d != null) {
                    log("[核心] " + d);
                }
            }
        } catch (Exception ignored) {}
    }

    /** 同步调用核心 action。成功返回 data（String/Number/JSONObject/JSONArray），失败 null。 */
    public static Object invokeSync(Context c, String method, Object data, long timeoutMs) {
        String err = loadCore(c);
        if (err != null) { log(err); return null; }
        final Object[] out = new Object[1];
        final boolean[] ok = new boolean[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            JSONObject req = new JSONObject();
            req.put("id", UUID.randomUUID().toString());
            req.put("method", method);
            if (data != null) req.put("data", data);
            Clash.INSTANCE.invokeAction(req.toString(), new InvokeInterface() {
                @Override public void onResult(String result) {
                    try {
                        JSONObject env = new JSONObject(result);
                        if (env.optInt("code", -1) == 0) {
                            out[0] = env.opt("data");
                            ok[0] = true;
                        } else {
                            log("核心 " + method + " 失败：" + env.opt("data"));
                        }
                    } catch (Exception e) {
                        log("核心 " + method + " 返回无法解析");
                    }
                    latch.countDown();
                }
            });
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                log("核心 " + method + " 超时");
                return null;
            }
        } catch (Exception e) {
            log("核心 " + method + " 异常：" + e);
            return null;
        }
        return ok[0] ? out[0] : null;
    }

    // ---------- 配置下发 ----------
    /** GEO 数据库以 xz 预压缩存放在 assets（瘦身），首次连接解压一次，之后直接用。 */
    public static void installGeoAssets(Context c) {
        String[][] files = {{"geo/country.mmdb.xz", "country.mmdb"},
                {"geo/geosite.dat.xz", "geosite.dat"}};
        for (String[] f : files) {
            File dst = new File(c.getFilesDir(), f[1]);
            if (dst.exists() && dst.length() > 1024 * 1024) continue;
            File tmp = new File(c.getFilesDir(), f[1] + ".tmp");
            try (InputStream in = new org.tukaani.xz.XZInputStream(
                        c.getAssets().open(f[0]));
                 OutputStream out = new FileOutputStream(tmp)) {
                copyStream(in, out);
                out.flush();
                if (tmp.length() <= 1024 * 1024) {
                    throw new java.io.IOException("解压后文件异常 " + tmp.length());
                }
                if (!tmp.renameTo(dst)) {
                    try (InputStream tin = new java.io.FileInputStream(tmp);
                         OutputStream dout = new FileOutputStream(dst)) {
                        copyStream(tin, dout);
                    }
                    tmp.delete();
                }
                log("已预置 GEO 数据库 " + f[1]);
            } catch (Exception e) {
                tmp.delete();
                log("预置 GEO 数据库失败 " + f[1] + "：" + e);
            }
        }
    }

    /**
     * 订阅 YAML -> 运行时配置（原始订阅不动）：
     * - GEO 库预置 + 关自动下载，启动不联网卡死；
     * - TUN 由 App 建立，去掉订阅的 tun/控制器等桌面字段；
     * - DNS 统一 fake-ip：节点域名国内 DNS 直连解析，国外域名 fallback DoH；
     * - 开嗅探，IP 直连的连接也能命中域名规则；
     * - 去掉 IP-ASN 规则（需额外库会触发下载）。
     */
    public static String sanitizeConfig(Context c, String yaml) {
        if (yaml == null) return null;
        String mode = prefs(c).getString("mode", "rule");
        boolean ipv6 = prefs(c).getBoolean("ipv6", true);
        Map<String, String> top = new LinkedHashMap<>();
        top.put("mixed-port", String.valueOf(MIXED_PORT));
        top.put("allow-lan", String.valueOf(prefs(c).getBoolean("overrideAllowLan", false)));
        top.put("mode", mode);
        top.put("log-level", prefs(c).getString("logLevel", "info"));
        top.put("ipv6", String.valueOf(ipv6));
        top.put("unified-delay", "true");
        top.put("tcp-concurrent", "true");
        top.put("geodata-mode", "false");
        top.put("geo-auto-update", "false");
        top.put("find-process-mode", "off");
        Set<String> drop = new HashSet<>(java.util.Arrays.asList(
                "tun", "dns", "sniffer", "profile", "geox-url", "external-controller", "external-ui",
                "external-ui-url", "secret", "port", "socks-port", "redir-port",
                "tproxy-port", "geo-update-interval"));
        StringBuilder out = new StringBuilder();
        out.append("# 大雄运行时配置（自动生成，勿手改）\n");
        for (Map.Entry<String, String> e : top.entrySet()) {
            out.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        }
        out.append("dns:\n");
        out.append("  enable: true\n  listen: 127.0.0.1:1053\n  ipv6: false\n");
        boolean fakeIp = !"redir-host".equals(prefs(c).getString("dnsMode", "fake-ip"));
        out.append("  enhanced-mode: ").append(fakeIp ? "fake-ip" : "redir-host").append("\n");
        if (fakeIp) out.append("  fake-ip-range: 198.18.0.1/16\n");
        out.append("  fake-ip-filter: ['*.lan', '*.local', 'localhost.ptlogin2.qq.com', 'dns.msftncsi.com']\n");
        out.append("  default-nameserver: [223.5.5.5, 119.29.29.29]\n");
        out.append("  proxy-server-nameserver: [223.5.5.5, 119.29.29.29]\n");
        out.append("  direct-nameserver: [223.5.5.5, 119.29.29.29]\n");
        out.append("  nameserver: [223.5.5.5, 119.29.29.29]\n");
        out.append("  fallback: ['https://1.1.1.1/dns-query', 'https://8.8.8.8/dns-query']\n");
        out.append("  fallback-filter: {geoip: true, geoip-code: CN, ipcidr: [240.0.0.0/4]}\n");
        // 不持久化策略组选中：旧版把所有组都指向所选节点并被 cache.db 记住，
        // 规则分流（国内直连/广告拦截等组）会被污染成变相全局。关掉后每次
        // 加载回到订阅默认选中，再由 App 只下发主组/GLOBAL。
        out.append("profile:\n  store-selected: false\n  store-fake-ip: false\n");
        out.append("sniffer:\n  enable: ").append(prefs(c).getBoolean("sniffer", true)).append("\n  override-destination: false\n  sniff:\n");
        out.append("    HTTP: {ports: [80, 8080-8880]}\n    TLS: {ports: [443, 8443]}\n    QUIC: {ports: [443, 8443]}\n");
        String section = "";
        List<String> custom = customRules(c);
        boolean rulesInjected = false;
        for (String raw : applyChainProxy(c, yaml).split("\n")) {
            String line = raw.replace("\r", "");
            Matcher m = Pattern.compile("^([A-Za-z0-9_-]+):").matcher(line);
            if (m.find()) section = m.group(1);
            if (top.containsKey(section) || drop.contains(section)) continue;
            if ("rules".equals(section)) {
                String t = line.trim().toUpperCase(Locale.ROOT);
                if (t.startsWith("- IP-ASN,") || t.startsWith("- SRC-IP-ASN,")) continue;
            }
            out.append(line).append("\n");
            // 自定义规则（Clash Mi 覆写式）插到 rules 最前面，优先于订阅规则
            if ("rules".equals(section) && !rulesInjected
                    && line.trim().startsWith("rules:")) {
                rulesInjected = true;
                for (String r : custom) out.append("  - ").append(r).append("\n");
            }
        }
        if (!custom.isEmpty() && !rulesInjected) {
            out.append("rules:\n");
            for (String r : custom) out.append("  - ").append(r).append("\n");
            out.append("  - MATCH,").append(detectGroup(yaml)).append("\n");
        }
        return out.toString();
    }

    // ---------- 自定义规则 / 链式代理（Clash Mi 覆写与链式） ----------
    /** 自定义规则列表，每条形如 DOMAIN-SUFFIX,example.com,DIRECT。 */
    public static List<String> customRules(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("customRules", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String r = arr.optString(i).trim();
                if (!r.isEmpty()) out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void saveCustomRules(Context c, List<String> rules) {
        JSONArray arr = new JSONArray();
        for (String r : rules) arr.put(r);
        prefs(c).edit().putString("customRules", arr.toString()).apply();
    }

    /**
     * 链式代理：给落地节点注入 dialer-proxy=前置节点，流量先经前置再到落地。
     * 只改运行时配置，原始订阅不动；块式与流式节点都处理。
     */
    static String applyChainProxy(Context c, String yaml) {
        if (yaml == null || !prefs(c).getBoolean("chainEnabled", false)) return yaml;
        String front = prefs(c).getString("chainFront", "");
        String landing = prefs(c).getString("chainLanding", "");
        if (front.isEmpty() || landing.isEmpty() || front.equals(landing)) return yaml;
        StringBuilder out = new StringBuilder();
        String section = "";
        boolean done = false;
        for (String raw : yaml.split("\n")) {
            String line = raw.replace("\r", "");
            Matcher m = Pattern.compile("^([A-Za-z0-9_-]+):").matcher(line);
            if (m.find()) section = m.group(1);
            String t = line.trim();
            if (!done && "proxies".equals(section)) {
                if (t.startsWith("- {") && landing.equals(flowVal(t, "name"))
                        && !t.contains("dialer-proxy")) {
                    int close = line.lastIndexOf('}');
                    if (close > 0) {
                        line = line.substring(0, close)
                                + ", dialer-proxy: " + yq(front)
                                + line.substring(close);
                        done = true;
                    }
                }
            }
            out.append(line).append("\n");
            if (!done && "proxies".equals(section)
                    && (t.startsWith("- name:") || t.startsWith("name:"))) {
                String name = unquote(t.substring(t.indexOf(':') + 1));
                if (landing.equals(name)) {
                    int indent = line.length() - line.replaceFirst("^\\s+", "").length();
                    if (t.startsWith("- ")) indent += 2;
                    StringBuilder pad = new StringBuilder();
                    for (int i = 0; i < indent; i++) pad.append(' ');
                    out.append(pad).append("dialer-proxy: ").append(yq(front)).append("\n");
                    done = true;
                }
            }
        }
        if (done) log("链式代理：" + front + " → " + landing);
        return out.toString();
    }

    /** 配置已下发时热重载（自定义规则/链式/编辑配置后生效）。后台线程调用。 */
    public static String reloadIfSetup(Context c) {
        if (!coreSetupDone) return null;
        return quickSetup(c);
    }

    /**
     * 把当前配置完整下发给核心（每次连接都重新下发，不跳过——保证 tunnel 处于
     * Running、选中节点与模式真正生效）。返回 null=成功。
     */
    public static synchronized String quickSetup(Context c) {
        String err = loadCore(c);
        if (err != null) return err;
        String yaml = activeYaml(c);
        if (yaml == null) return "还没有配置，请先导入订阅";
        restoreSelection(c, yaml);
        String runtime = sanitizeConfig(c, yaml);
        installGeoAssets(c);
        // 清掉旧版遗留的 cache.db（里面记着被污染的组选中），只清一次
        if (!prefs(c).getBoolean("cacheCleared002", false)) {
            new File(c.getFilesDir(), "cache.db").delete();
            prefs(c).edit().putBoolean("cacheCleared002", true).apply();
        }
        writeFile(new File(c.getFilesDir(), "config.yaml"), runtime);
        try {
            invokeSync(c, "startLog", null, 3000);
            JSONObject init = new JSONObject();
            init.put("home-dir", c.getFilesDir().getAbsolutePath());
            init.put("version", Build.VERSION.SDK_INT);
            JSONObject setup = new JSONObject();
            setup.put("selected-map", selectedMapJson(c, yaml));
            final String[] result = new String[1];
            final CountDownLatch latch = new CountDownLatch(1);
            long t0 = System.currentTimeMillis();
            Clash.INSTANCE.quickSetup(init.toString(), setup.toString(), new InvokeInterface() {
                @Override public void onResult(String r) { result[0] = r; latch.countDown(); }
            });
            if (!latch.await(60, TimeUnit.SECONDS)) {
                coreSetupDone = false;
                String tail = lastCoreLogs(6);
                return "核心启动超时（等了 60 秒）"
                        + (tail.isEmpty() ? "" : "\n" + tail);
            }
            if (result[0] != null && !result[0].isEmpty()) {
                coreSetupDone = false;
                log("quickSetup 失败：" + result[0]);
                String tail = lastCoreLogs(4);
                return "配置加载失败：" + result[0] + (tail.isEmpty() ? "" : "\n" + tail);
            }
            coreSetupDone = true;
            applyModeAndPort(c);
            reapplySelection(c, yaml);
            log("配置已下发核心（" + (System.currentTimeMillis() - t0) + "ms），模式="
                    + prefs(c).getString("mode", "rule")
                    + "，节点=" + prefs(c).getString("node", ""));
            return null;
        } catch (Exception e) {
            return "配置加载异常：" + e.getMessage();
        }
    }

    /** 测速等场景：核心没准备好才下发，已下发不重复。 */
    public static String ensureSetup(Context c) {
        if (coreSetupDone) return null;
        return quickSetup(c);
    }

    public static void applyModeAndPort(Context c) {
        if (!coreSetupDone) return;
        try {
            JSONObject p = new JSONObject();
            p.put("mode", prefs(c).getString("mode", "rule"));
            p.put("mixed-port", MIXED_PORT);
            p.put("allow-lan", prefs(c).getBoolean("overrideAllowLan", false));
            p.put("sniffing", true);
            invokeSync(c, "updateConfig", p.toString(), 5000);
        } catch (Exception ignored) {}
    }

    /** 模式切换后断开旧连接，让新模式立刻生效。 */
    public static void closeAllConnections(Context c) {
        invokeSync(c, "closeAllConnections", null, 5000);
    }

    public static void resetConnections(Context c) {
        invokeSync(c, "resetConnections", null, 5000);
    }

    // ---------- 节点与策略组 ----------
    public static final class Node {
        public String name = "", type = "", server = "";
        public int port = 0;
        public Node() {}
        public Node(String n, String t, String s, int p) { name = n; type = t; server = s; port = p; }
    }
    public static final class Group {
        public String name = "", type = "";
        public final List<String> members = new ArrayList<>();
    }

    private static String unquote(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 2 && ((s.startsWith("'") && s.endsWith("'"))
                || (s.startsWith("\"") && s.endsWith("\"")))) {
            s = s.substring(1, s.length() - 1).replace("''", "'");
        }
        return s.trim();
    }

    private static String flowVal(String s, String key) {
        Matcher m = Pattern.compile("(?:^|[,{]\\s*)" + key
                + "\\s*:\\s*('(?:[^']|'')*'|\"[^\"]*\"|[^,}]+)").matcher(s);
        return m.find() ? unquote(m.group(1)) : "";
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    /** 解析 proxies 段（块式与流式）。 */
    public static List<Node> parseNodes(String yaml) {
        List<Node> out = new ArrayList<>();
        if (yaml == null) return out;
        boolean in = false;
        Node cur = null;
        for (String raw : yaml.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.matches("^[A-Za-z0-9_-]+:.*")) {
                in = line.startsWith("proxies:");
                cur = null;
                continue;
            }
            if (!in) continue;
            String t = line.trim();
            if (t.startsWith("- ") || t.equals("-")) {
                String rest = t.length() > 1 ? t.substring(2).trim() : "";
                cur = new Node();
                out.add(cur);
                if (rest.startsWith("{")) {
                    cur.name = flowVal(rest, "name");
                    cur.type = flowVal(rest, "type");
                    cur.server = flowVal(rest, "server");
                    cur.port = parseInt(flowVal(rest, "port"));
                    cur = null;
                } else if (!rest.isEmpty()) {
                    applyNodeKv(cur, rest);
                }
            } else if (cur != null && t.contains(":")) {
                applyNodeKv(cur, t);
            }
        }
        out.removeIf(n -> n.name.isEmpty());
        return out;
    }

    private static void applyNodeKv(Node n, String kv) {
        int i = kv.indexOf(':');
        if (i < 0) return;
        String k = kv.substring(0, i).trim();
        String v = unquote(kv.substring(i + 1));
        switch (k) {
            case "name": if (n.name.isEmpty()) n.name = v; break;
            case "type": if (n.type.isEmpty()) n.type = v; break;
            case "server": if (n.server.isEmpty()) n.server = v; break;
            case "port": if (n.port == 0) n.port = parseInt(v); break;
        }
    }

    /** 解析 proxy-groups 段（含成员列表，块式与流式）。 */
    public static List<Group> parseGroups(String yaml) {
        List<Group> out = new ArrayList<>();
        if (yaml == null) return out;
        boolean in = false;
        Group cur = null;
        boolean inMembers = false;
        int memberIndent = -1;
        for (String raw : yaml.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.matches("^[A-Za-z0-9_-]+:.*")) {
                in = line.startsWith("proxy-groups:");
                cur = null;
                inMembers = false;
                continue;
            }
            if (!in) continue;
            String t = line.trim();
            int indent = line.length() - line.replaceFirst("^\\s+", "").length();
            if (t.startsWith("- ") || t.equals("-")) {
                String rest = t.length() > 1 ? t.substring(2).trim() : "";
                if (inMembers && cur != null && indent >= memberIndent
                        && !isGroupKeyLine(rest)) {
                    // 成员与 proxies: 同缩进也是合法 YAML（很多机场这么写），
                    // 旧版要求成员缩进更深，这类配置成员全丢、选中映射为空，
                    // 核心只能用默认节点——表现为「记不住上次选的节点」。
                    String member = unquote(rest);
                    if (!member.isEmpty()) cur.members.add(member);
                    continue;
                }
                cur = new Group();
                out.add(cur);
                inMembers = false;
                if (rest.startsWith("{")) {
                    cur.name = flowVal(rest, "name");
                    cur.type = flowVal(rest, "type");
                    String proxies = flowList(rest, "proxies");
                    if (proxies != null) {
                        for (String p : splitFlow(proxies)) {
                            String member = unquote(p);
                            if (!member.isEmpty()) cur.members.add(member);
                        }
                    }
                    cur = null;
                } else if (!rest.isEmpty()) {
                    applyGroupKv(cur, rest);
                    if (rest.startsWith("proxies:")) {
                        inMembers = true;
                        memberIndent = indent;
                        addFlowMembers(cur, rest.substring("proxies:".length()));
                    }
                }
            } else if (cur != null) {
                if (t.startsWith("proxies:")) {
                    inMembers = true;
                    memberIndent = indent;
                    addFlowMembers(cur, t.substring("proxies:".length()));
                } else {
                    if (indent <= memberIndent) inMembers = false;
                    applyGroupKv(cur, t);
                }
            }
        }
        out.removeIf(g -> g.name.isEmpty());
        return out;
    }

    private static void applyGroupKv(Group g, String kv) {
        int i = kv.indexOf(':');
        if (i < 0) return;
        String k = kv.substring(0, i).trim();
        String v = unquote(kv.substring(i + 1));
        if ("name".equals(k) && g.name.isEmpty()) g.name = v;
        else if ("type".equals(k) && g.type.isEmpty()) g.type = v;
    }

    private static String flowList(String s, String key) {
        Matcher m = Pattern.compile(key + "\\s*:\\s*\\[([^\\]]*)\\]").matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static void addFlowMembers(Group g, String rest) {
        rest = rest.trim();
        if (rest.startsWith("[") && rest.endsWith("]")) {
            for (String p : splitFlow(rest.substring(1, rest.length() - 1))) {
                String member = unquote(p);
                if (!member.isEmpty()) g.members.add(member);
            }
        }
    }

    /** "- name: x" 这类组定义行（与成员行区分，节点名可含冒号）。 */
    private static boolean isGroupKeyLine(String rest) {
        Matcher m = Pattern.compile("^([A-Za-z][A-Za-z0-9_-]*)\\s*:").matcher(rest);
        if (!m.find()) return false;
        switch (m.group(1)) {
            case "name": case "type": case "proxies": case "use": case "url":
            case "interval": case "timeout": case "lazy": case "tolerance":
            case "filter": case "exclude-filter": case "exclude-type":
            case "expected-status": case "max-failed-times": case "hidden":
            case "icon": case "disable-udp": case "include-all":
            case "include-all-proxies": case "include-all-providers":
                return true;
            default:
                return false;
        }
    }

    /** 流式列表按逗号拆分，尊重引号（节点名可含逗号）。 */
    private static List<String> splitFlow(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                cur.append(ch);
                if (ch == quote) quote = 0;
            } else if (ch == '\'' || ch == '"') {
                quote = ch;
                cur.append(ch);
            } else if (ch == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else cur.append(ch);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** 主策略组：MATCH 规则指向的组优先，其次第一个 select 组。 */
    public static String detectGroup(String yaml) {
        List<Group> gs = parseGroups(yaml);
        if (yaml != null) {
            Matcher m = Pattern.compile("(?m)^\\s*-\\s*MATCH\\s*,\\s*(.+?)\\s*$").matcher(yaml);
            if (m.find()) {
                String target = unquote(m.group(1).split("\\s+#")[0].trim());
                for (Group g : gs) if (g.name.equals(target)) return target;
            }
        }
        for (Group g : gs) if ("select".equalsIgnoreCase(g.type)) return g.name;
        if (!gs.isEmpty()) return gs.get(0).name;
        return "GLOBAL";
    }

    /**
     * 选中映射（按模式下发，v0.01 修「规则像全局」）：
     * - 规则模式：只设置主策略组（MATCH 指向的组）到所选节点/组，订阅原有
     *   分流组（国内直连、广告拦截、流媒体等）保持订阅默认选择，规则真正分流。
     *   旧版把所有含该节点的 select 组都强行指向节点，等于变相全局，已废弃。
     * - 全局模式：只设置 GLOBAL = 所选节点，全部流量走节点。
     * - 直连模式：不下发任何选中，mode=direct 全部直连。
     */
    public static Map<String, String> selectionMap(String yaml, String node, String mode) {
        Map<String, String> map = new LinkedHashMap<>();
        if (yaml == null || node == null || node.isEmpty()) return map;
        if ("direct".equals(mode)) return map;
        if ("global".equals(mode)) {
            map.put("GLOBAL", node);
            return map;
        }
        // 规则模式
        List<Group> gs = parseGroups(yaml);
        String main = detectGroup(yaml);
        Group mainGroup = null;
        for (Group g : gs) if (g.name.equals(main)) mainGroup = g;
        if (mainGroup == null) {           // 无策略组：规则直接指向节点/GLOBAL
            map.put("GLOBAL", node);
            return map;
        }
        if (mainGroup.members.contains(node)) {
            map.put(main, node);
            return map;
        }
        // 节点不在主组直属成员里：沿 select 子组找一条到节点的路径
        // （主组 -> 子组 -> ... -> 节点），逐级选中；其余分流组不动。
        Map<String, Group> byName = new LinkedHashMap<>();
        for (Group g : gs) byName.put(g.name, g);
        Map<String, String> parent = new LinkedHashMap<>(); // 组 -> 上级组
        java.util.ArrayDeque<Group> queue = new java.util.ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        queue.add(mainGroup);
        seen.add(main);
        while (!queue.isEmpty()) {
            Group g = queue.poll();
            if (g.members.contains(node)) {
                map.put(g.name, node);
                String child = g.name;
                while (parent.containsKey(child)) {
                    String par = parent.get(child);
                    map.put(par, child);
                    child = par;
                }
                return map;
            }
            for (String member : g.members) {
                Group sub = byName.get(member);
                if (sub != null && "select".equalsIgnoreCase(sub.type)
                        && seen.add(sub.name)) {
                    parent.put(sub.name, g.name);
                    queue.add(sub);
                }
            }
        }
        // 兜底：第一个含该节点的 select 组（仍只动一个组，不污染其他分流组）
        for (Group g : gs) {
            if ("select".equalsIgnoreCase(g.type) && g.members.contains(node)) {
                map.put(g.name, node);
                return map;
            }
        }
        log("选中节点 " + node + " 不在任何可选手选组里，无法下发（主组 " + main + "）");
        return map;
    }

    public static String currentMode(Context c) {
        return prefs(c).getString("mode", "rule");
    }

    /**
     * 切模式并立即生效：保存 -> 下发 mode -> 按新模式重申选中 -> 断开旧连接。
     * 未连接时只保存，连接时 quickSetup 会按保存的模式下发。后台线程调用。
     */
    public static void setMode(Context c, String mode) {
        commit(prefs(c).edit().putString("mode", mode));
        log("切换模式：" + mode);
        if (!coreSetupDone) return;
        applyModeAndPort(c);
        String yaml = activeYaml(c);
        if (yaml != null) reapplySelection(c, yaml);
        if (isRunning(c)) closeAllConnections(c);
    }

    // ---------- 每配置一份选中（FlClash 式：未连接/切换前可选，切换后按已选生效） ----------
    private static JSONObject profileNodes(Context c) {
        try { return new JSONObject(prefs(c).getString("profileNodes", "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    /** 某配置预选/记住的节点（切换前就能选，切换后直接用它，不被默认节点覆盖）。 */
    public static String savedNodeForProfile(Context c, String id) {
        if (id == null || id.isEmpty()) return "";
        return profileNodes(c).optString(id, "");
    }

    public static void saveNodeForProfile(Context c, String id, String node) {
        if (id == null || id.isEmpty() || node == null || node.isEmpty()) return;
        try {
            JSONObject all = profileNodes(c);
            all.put(id, node);
            commit(prefs(c).edit().putString("profileNodes", all.toString()));
        } catch (Exception ignored) {}
    }

    private static String activeProfileId(Context c) {
        JSONObject p = activeProfile(c);
        return p != null ? p.optString("id") : prefs(c).getString("activeProfile", "");
    }

    private static boolean nodeExists(String yaml, String node) {
        if (yaml == null || node == null || node.isEmpty()) return false;
        for (Node n : parseNodes(yaml)) if (n.name.equals(node)) return true;
        for (Group g : parseGroups(yaml)) if (g.name.equals(node)) return true;
        return false;
    }

    /**
     * 给任意配置预选节点（包括还没切换过去的配置，FlClash 式）。
     * 正在用的配置：同步当前节点并立即下发；未激活的只持久保存，切换时生效。
     * 返回 null=成功。后台线程调用。
     */
    public static String preselectNode(Context c, String profileId, String node) {
      synchronized (SELECT_LOCK) { return preselectNodeLocked(c, profileId, node); }
    }

    private static String preselectNodeLocked(Context c, String profileId, String node) {
        String yaml = profileYaml(c, profileId);
        if (yaml == null) return "配置文件不存在";
        if (!nodeExists(yaml, node)) return "这个配置里没有该节点";
        saveNodeForProfile(c, profileId, node);
        if (profileId.equals(activeProfileId(c))) {
            selectNode(c, node);
        } else {
            log("已为配置预选节点：" + node + "（切换后生效）");
        }
        return null;
    }

    /** 用户在策略组页手动选的组选中，按配置分开存（切换配置不串）。 */
    public static JSONObject groupSelections(Context c) {
        try {
            JSONObject byProfile = new JSONObject(
                    prefs(c).getString("groupSelectionsByProfile", "{}"));
            String id = activeProfileId(c);
            JSONObject mine = byProfile.optJSONObject(id);
            if (mine != null) return mine;
            // 旧版全局一份：首次迁移给当前配置，之后各配置独立
            JSONObject legacy = new JSONObject(prefs(c).getString("groupSelections", "{}"));
            if (legacy.length() > 0 && !id.isEmpty()) {
                byProfile.put(id, legacy);
                commit(prefs(c).edit()
                        .putString("groupSelectionsByProfile", byProfile.toString())
                        .remove("groupSelections"));
                return legacy;
            }
            return new JSONObject();
        } catch (Exception e) { return new JSONObject(); }
    }

    private static void saveGroupSelections(Context c, JSONObject sel) {
        saveGroupSelectionsFor(c, activeProfileId(c), sel);
    }

    private static JSONObject groupSelectionsFor(Context c, String id) {
        try {
            JSONObject byProfile = new JSONObject(
                    prefs(c).getString("groupSelectionsByProfile", "{}"));
            JSONObject mine = byProfile.optJSONObject(id);
            return mine != null ? mine : new JSONObject();
        } catch (Exception e) { return new JSONObject(); }
    }

    private static void saveGroupSelectionsFor(Context c, String id, JSONObject sel) {
        try {
            JSONObject byProfile = new JSONObject(
                    prefs(c).getString("groupSelectionsByProfile", "{}"));
            byProfile.put(id, sel);
            commit(prefs(c).edit()
                    .putString("groupSelectionsByProfile", byProfile.toString()));
        } catch (Exception ignored) {}
    }

    public static String groupSelection(Context c, String group) {
        return groupSelections(c).optString(group, "");
    }

    /** 在策略组里选成员：保存 + 下发核心；主组选到节点时同步当前节点。后台线程调用。 */
    public static void selectGroupMember(Context c, String group, String member) {
        selectGroupMember(c, activeProfileId(c), group, member);
    }

    /**
     * 带配置 id 的组选中：点击时捕获 id，线程执行时若已切到别的机场，
     * 只存进原机场自己的记录，绝不串到新机场、也不动当前节点。
     */
    public static void selectGroupMember(Context c, String profileId,
                                         String group, String member) {
      synchronized (SELECT_LOCK) {
        try {
            JSONObject sel = groupSelectionsFor(c, profileId);
            sel.put(group, member);
            saveGroupSelectionsFor(c, profileId, sel);
        } catch (Exception ignored) {}
        if (!profileId.equals(activeProfileId(c))) {
            log("策略组选中已存入原配置（已切走，不串台）：" + group + " -> " + member);
            return;
        }
        String yaml = activeYaml(c);
        if (yaml != null && group.equals(detectGroup(yaml))) {
            for (Node n : parseNodes(yaml)) {
                if (n.name.equals(member)) {
                    commit(prefs(c).edit().putString("node", member));
                    saveNodeForProfile(c, profileId, member);
                    break;
                }
            }
        }
        if (coreSetupDone && !"direct".equals(currentMode(c))) {
            Map<String, String> map = new LinkedHashMap<>();
            map.put(group, member);
            applySelectionMap(c, map);
        }
        log("策略组 " + group + " -> " + member);
      }
    }

    /** 全部选中映射：手动组选中打底，预选节点最后覆盖（节点选择优先，不被旧组选中盖掉）。 */
    private static Map<String, String> fullSelectionMap(Context c, String yaml) {
        Map<String, String> map = new LinkedHashMap<>();
        if ("direct".equals(currentMode(c))) return map;
        JSONObject manual = groupSelections(c);
        java.util.Iterator<String> keys = manual.keys();
        while (keys.hasNext()) {
            String g = keys.next();
            String member = manual.optString(g);
            // 只保留当前配置里真实存在的组/成员，旧配置残留不下发
            for (Group gr : parseGroups(yaml)) {
                if (gr.name.equals(g) && gr.members.contains(member)) {
                    map.put(g, member);
                    break;
                }
            }
        }
        map.putAll(selectionMap(yaml, currentNode(c, yaml), currentMode(c)));
        return map;
    }

    private static JSONObject selectedMapJson(Context c, String yaml) {
        JSONObject json = new JSONObject();
        try {
            for (Map.Entry<String, String> e : fullSelectionMap(c, yaml).entrySet()) {
                json.put(e.getKey(), e.getValue());
            }
        } catch (Exception ignored) {}
        return json;
    }

    /** 选节点：存 prefs + 按当前模式下发（规则只动主组，全局只动 GLOBAL）。后台线程调用。 */
    public static void selectNode(Context c, String node) {
        selectNodeForProfile(c, activeProfileId(c), node);
    }

    /**
     * 带配置 id 选节点（点击时捕获 id）：每个机场记住自己上次选的节点；
     * 线程执行时若已切到别的机场，只更新原机场的记忆，不串台、
     * 不改当前机场的节点。同步落盘，重启/断开重连/切模式后仍是它。
     */
    public static void selectNodeForProfile(Context c, String profileId, String node) {
      synchronized (SELECT_LOCK) {
        saveNodeForProfile(c, profileId, node);
        if (!profileId.equals(activeProfileId(c))) {
            log("节点已存入原配置（已切走，不串台）：" + node);
            return;
        }
        String yaml = activeYaml(c);
        String main = yaml != null ? detectGroup(yaml) : "GLOBAL";
        commit(prefs(c).edit().putString("node", node).putString("group", main));
        try {
            // 清掉会盖住预选节点的旧手动组选中（主组/子组/GLOBAL，两种模式都清）
            JSONObject sel = groupSelections(c);
            boolean changed = false;
            for (String mode : new String[]{"rule", "global"}) {
                for (String g : selectionMap(yaml, node, mode).keySet()) {
                    if (sel.has(g)) { sel.remove(g); changed = true; }
                }
            }
            if (sel.has(main)) { sel.remove(main); changed = true; }
            if (changed) saveGroupSelections(c, sel);
        } catch (Exception ignored) {}
        if (!coreSetupDone || yaml == null) return;
        applySelectionMap(c, selectionMap(yaml, node, currentMode(c)));
        log("已选节点：" + node);
      }
    }

    /** 当前机场应生效的节点：本机场记住的优先，其次全局记录，最后默认。 */
    public static String currentNode(Context c) {
        return currentNode(c, activeYaml(c));
    }

    private static String currentNode(Context c, String yaml) {
        String saved = savedNodeForProfile(c, activeProfileId(c));
        if (nodeExists(yaml, saved)) return saved;
        String global = prefs(c).getString("node", "");
        if (nodeExists(yaml, global)) return global;
        return defaultNode(yaml);
    }

    /** 默认节点：主组第一个非 DIRECT/REJECT 成员，否则第一个节点。 */
    private static String defaultNode(String yaml) {
        if (yaml == null) return "";
        String main = detectGroup(yaml);
        for (Group g : parseGroups(yaml)) {
            if (g.name.equals(main)) {
                for (String m : g.members) {
                    if (!"DIRECT".equals(m) && !"REJECT".equals(m)
                            && nodeExists(yaml, m)) return m;
                }
            }
        }
        List<Node> nodes = parseNodes(yaml);
        return nodes.isEmpty() ? "" : nodes.get(0).name;
    }

    /**
     * 下发前校正当前节点：以本机场记住的节点为准写回全局记录，
     * 防止切机场/订阅更新/旧版残留把节点冲成别的机场的或默认的。
     * 记住的节点已不存在（订阅改名）才回退默认，且不覆盖原记忆，
     * 节点回来时还能恢复。
     */
    private static void restoreSelection(Context c, String yaml) {
        String id = activeProfileId(c);
        String saved = savedNodeForProfile(c, id);
        String node = currentNode(c, yaml);
        if (!node.equals(prefs(c).getString("node", ""))) {
            commit(prefs(c).edit().putString("node", node)
                    .putString("group", detectGroup(yaml)));
        }
        log("恢复选中节点：" + node + (saved.equals(node) ? "（本配置记忆）"
                : saved.isEmpty() ? "（无记忆，用默认）"
                : "（记忆节点 " + saved + " 已不存在，暂用默认）"));
    }

    private static void reapplySelection(Context c, String yaml) {
        applySelectionMap(c, fullSelectionMap(c, yaml));
    }

    /** 核心当前代理快照（策略组 now/all/type），未下发返回空。后台线程调用。 */
    public static JSONObject proxiesNow(Context c) {
        if (!coreSetupDone) return new JSONObject();
        try {
            Object r = invokeSync(c, "getProxies", null, 8000);
            JSONObject o = null;
            if (r instanceof String) o = new JSONObject((String) r);
            else if (r instanceof JSONObject) o = (JSONObject) r;
            if (o != null) {
                JSONObject proxies = o.optJSONObject("proxies");
                if (proxies != null) return proxies;
            }
        } catch (Exception e) {
            log("读取策略组失败：" + e.getMessage());
        }
        return new JSONObject();
    }

    private static void applySelectionMap(Context c, Map<String, String> map) {
        for (Map.Entry<String, String> e : map.entrySet()) {
            try {
                JSONObject p = new JSONObject();
                p.put("group-name", e.getKey());
                p.put("proxy-name", e.getValue());
                Object r = invokeSync(c, "changeProxy", p.toString(), 5000);
                if (r == null) log("切换组 " + e.getKey() + " -> " + e.getValue() + " 失败");
            } catch (Exception ignored) {}
        }
    }

    /** 核心真延迟（经节点请求 generate_204）。返回 ms，-1=失败。后台线程调用。 */
    public static int testDelay(Context c, Node node) {
        if (ensureSetup(c) == null && coreSetupDone) {
            try {
                JSONObject p = new JSONObject();
                p.put("proxy-name", node.name);
                String testUrlName = prefs(c).getString("testUrlName", "gstatic");
                p.put("test-url", "cloudflare".equals(testUrlName)
                        ? "https://cp.cloudflare.com/generate_204"
                        : "apple".equals(testUrlName)
                                ? "https://captive.apple.com"
                                : "https://www.gstatic.com/generate_204");
                p.put("timeout", 5000);
                Object r = invokeSync(c, "testDelay", p.toString(), 8000);
                if (r instanceof Number && ((Number) r).intValue() > 0) {
                    return ((Number) r).intValue();
                }
            } catch (Exception ignored) {}
            return -1;
        }
        // 核心起不来时的兜底：TCP 计时两次取最小
        if (node.server == null || node.server.isEmpty() || node.port <= 0) return -1;
        int best = -1;
        try {
            java.net.InetAddress addr = java.net.InetAddress.getByName(node.server);
            for (int i = 0; i < 2; i++) {
                long t0 = System.currentTimeMillis();
                try (Socket s = new Socket()) {
                    s.connect(new InetSocketAddress(addr, node.port), 4000);
                    int ms = (int) (System.currentTimeMillis() - t0);
                    if (best < 0 || ms < best) best = ms;
                } catch (Exception e) { break; }
            }
        } catch (Exception ignored) {}
        return best;
    }

    // ---------- 流量（总流量差分算速度，准确不抖） ----------
    private static long lastUpTotal = -1, lastDownTotal = -1, lastTrafficAt = 0;
    private static long lastUpSpeed = 0, lastDownSpeed = 0;

    private static synchronized void resetTrafficBaseline() {
        lastUpTotal = lastDownTotal = -1;
        lastUpSpeed = lastDownSpeed = 0;
        lastTrafficAt = 0;
    }

    /** 返回 {上行速度, 下行速度, 上行总计, 下行总计}（字节/秒、字节）。 */
    public static synchronized long[] traffic() {
        try {
            JSONObject tot = new JSONObject(Clash.INSTANCE.getTotalTraffic());
            long up = tot.optLong("up"), down = tot.optLong("down");
            long now = System.currentTimeMillis();
            if (lastUpTotal >= 0 && now > lastTrafficAt) {
                double dt = (now - lastTrafficAt) / 1000.0;
                if (dt >= 0.3) {
                    lastUpSpeed = Math.max(0, (long) ((up - lastUpTotal) / dt));
                    lastDownSpeed = Math.max(0, (long) ((down - lastDownTotal) / dt));
                    lastUpTotal = up;
                    lastDownTotal = down;
                    lastTrafficAt = now;
                }
            } else {
                lastUpTotal = up;
                lastDownTotal = down;
                lastTrafficAt = now;
            }
            return new long[]{lastUpSpeed, lastDownSpeed, up, down};
        } catch (Throwable e) {
            return new long[]{0, 0, 0, 0};
        }
    }

    /** 当前连接列表（核心返回 JSON 字符串，这里正确解析）。后台线程调用。 */
    public static JSONArray connections(Context c) {
        try {
            JSONObject params = new JSONObject();
            params.put("limit", 100);
            Object r = invokeSync(c, "getConnections", params, 8000);
            JSONObject o = null;
            if (r instanceof String) o = new JSONObject((String) r);
            else if (r instanceof JSONObject) o = (JSONObject) r;
            if (o != null) {
                JSONArray arr = o.optJSONArray("connections");
                if (arr != null) return arr;
            }
        } catch (Exception e) {
            log("读取连接失败：" + e.getMessage());
        }
        return new JSONArray();
    }

    // ---------- 多配置存储（Clash Mi 式多订阅；prefs 键与旧版兼容） ----------
    public static JSONArray profiles(Context c) {
        try { return new JSONArray(prefs(c).getString("profiles", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    public static void saveProfiles(Context c, JSONArray arr) {
        prefs(c).edit().putString("profiles", arr.toString()).apply();
    }
    public static File profileFile(Context c, String id) {
        File dir = new File(c.getFilesDir(), "profiles");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, id + ".yaml");
    }
    public static JSONObject activeProfile(Context c) {
        String id = prefs(c).getString("activeProfile", "");
        JSONArray arr = profiles(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && id.equals(p.optString("id"))) return p;
        }
        return arr.length() > 0 ? arr.optJSONObject(0) : null;
    }
    public static String profileYaml(Context c, String id) {
        return readFile(profileFile(c, id));
    }
    public static String activeYaml(Context c) {
        JSONObject p = activeProfile(c);
        if (p == null) return null;
        return readFile(profileFile(c, p.optString("id")));
    }

    /**
     * 切换激活配置：用这个机场自己记住的节点，绝不继承别的机场的节点，
     * 也不把回退的默认节点写进它的记忆（旧版两样都做，切机场就串台/
     * 变默认，用户原话「一切换到其他的机场，节点就跑到其他地方了」）。
     * 记住的节点不存在才暂用默认，原记忆保留。
     */
    public static String activate(Context c, String id) {
      synchronized (SELECT_LOCK) {
        String yaml = readFile(profileFile(c, id));
        if (yaml == null) return "配置文件不存在";
        List<Node> nodes = parseNodes(yaml);
        String group = detectGroup(yaml);
        String saved = savedNodeForProfile(c, id);
        String node = nodeExists(yaml, saved) ? saved : defaultNode(yaml);
        commit(prefs(c).edit().putString("activeProfile", id)
                .putString("group", group).putString("node", node));
        log("已切换配置，节点 " + nodes.size() + " 个，主组 " + group
                + "，当前节点 " + node
                + (saved.equals(node) ? "（本配置记忆）" : "（默认）"));
        return null;
      }
    }

    public static boolean renameProfile(Context c, String id, String name) {
        if (name == null || name.trim().isEmpty()) return false;
        JSONArray arr = profiles(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && id.equals(p.optString("id"))) {
                try { p.put("name", name.trim()); } catch (Exception ignored) {}
                saveProfiles(c, arr);
                return true;
            }
        }
        return false;
    }

    public static void deleteProfile(Context c, String id) {
        JSONArray arr = profiles(c);
        JSONArray keep = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && !id.equals(p.optString("id"))) keep.put(p);
        }
        saveProfiles(c, keep);
        profileFile(c, id).delete();
        try {
            JSONObject pn = profileNodes(c);
            pn.remove(id);
            JSONObject byProfile = new JSONObject(
                    prefs(c).getString("groupSelectionsByProfile", "{}"));
            byProfile.remove(id);
            prefs(c).edit().putString("profileNodes", pn.toString())
                    .putString("groupSelectionsByProfile", byProfile.toString()).apply();
        } catch (Exception ignored) {}
        if (id.equals(prefs(c).getString("activeProfile", ""))) {
            if (keep.length() > 0) activate(c, keep.optJSONObject(0).optString("id"));
            else prefs(c).edit().remove("activeProfile").remove("node").remove("group").apply();
        }
    }

    // ---------- 导入（订阅/剪贴板/粘贴/文件/深链统一入口） ----------
    public static final class ImportResult {
        public String error;
        public String profileId;
        public int nodeCount;
    }
    public static final class FetchResult {
        public String body, title, subInfo;
    }

    public static FetchResult fetchUrl(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "clash.meta");
        conn.setRequestProperty("Accept", "*/*");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 400) throw new Exception("订阅服务器返回 HTTP " + code);
        FetchResult r = new FetchResult();
        r.subInfo = conn.getHeaderField("subscription-userinfo");
        String title = conn.getHeaderField("profile-title");
        if (title != null && title.startsWith("base64:")) {
            try {
                title = new String(Base64.decode(title.substring(7), Base64.DEFAULT),
                        StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        r.title = title;
        r.body = readStream(conn.getInputStream());
        conn.disconnect();
        return r;
    }

    /** subscription-userinfo: upload/download/total/expire（Hiddify/Happ 式用量展示）。 */
    public static long[] parseSubInfo(String header) {
        long[] v = new long[]{-1, -1, -1, -1};
        if (header == null) return v;
        for (String part : header.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) continue;
            try {
                long n = Long.parseLong(kv[1].trim());
                switch (kv[0].trim()) {
                    case "upload": v[0] = n; break;
                    case "download": v[1] = n; break;
                    case "total": v[2] = n; break;
                    case "expire": v[3] = n; break;
                }
            } catch (Exception ignored) {}
        }
        return v;
    }

    public static ImportResult importContent(Context c, String content, String name, String url,
                                             String subInfo, String updateId) {
        ImportResult r = new ImportResult();
        if (content == null || content.trim().isEmpty()) { r.error = "内容是空的"; return r; }
        String yaml = toYaml(content.trim());
        if (yaml == null) { r.error = "没认出来：请粘贴订阅链接、Clash 配置或节点链接"; return r; }
        List<Node> nodes = parseNodes(yaml);
        if (nodes.isEmpty()) { r.error = "配置里没找到节点"; return r; }
        // 用将要下发的运行时配置做校验，坏配置不入库
        if (loadCore(c) == null) {
            File tmp = new File(c.getCacheDir(), "validate.yaml");
            writeFile(tmp, sanitizeConfig(c, yaml));
            Object v = invokeSync(c, "validateConfig", tmp.getAbsolutePath(), 10000);
            if (v instanceof String && !((String) v).isEmpty()) {
                r.error = "配置校验没通过：" + v;
                return r;
            }
        }
        String id = updateId != null ? updateId : UUID.randomUUID().toString().substring(0, 8);
        writeFile(profileFile(c, id), yaml);
        JSONArray arr = profiles(c);
        JSONObject prof = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && id.equals(p.optString("id"))) { prof = p; break; }
        }
        try {
            if (prof == null) { prof = new JSONObject(); prof.put("id", id); arr.put(prof); }
            // 更新订阅不覆盖用户改过的名字（大雄式重命名保留）
            if (updateId == null && name != null && !name.isEmpty()) prof.put("name", name);
            else if (prof.optString("name").isEmpty()) {
                prof.put("name", name != null && !name.isEmpty() ? name : "我的订阅");
            }
            if (url != null) prof.put("url", url);
            prof.put("updated", System.currentTimeMillis());
            prof.put("nodeCount", nodes.size());
            long[] si = parseSubInfo(subInfo);
            if (si[2] >= 0) {
                prof.put("subUpload", si[0]); prof.put("subDownload", si[1]);
                prof.put("subTotal", si[2]); prof.put("subExpire", si[3]);
            }
        } catch (Exception ignored) {}
        saveProfiles(c, arr);
        r.profileId = id;
        r.nodeCount = nodes.size();
        if (updateId == null || id.equals(prefs(c).getString("activeProfile", ""))) {
            activate(c, id);
            if (isRunning(c) || coreSetupDone) {
                String e = quickSetup(c);
                if (e != null) r.error = "已导入，但应用到核心失败：" + e;
            }
        }
        log("导入配置成功：" + nodes.size() + " 个节点");
        return r;
    }

    /** 内容 -> Clash YAML：YAML 原样 / base64 订阅 / 节点链接列表生成配置。 */
    public static String toYaml(String content) {
        if (content.contains("proxies:")) return content;
        String compact = content.replaceAll("\\s", "");
        if (compact.length() > 40 && compact.matches("^[A-Za-z0-9+/=_-]+$")) {
            try {
                String decoded = new String(Base64.decode(compact,
                        Base64.DEFAULT | Base64.URL_SAFE), StandardCharsets.UTF_8);
                if (decoded.contains("://") || decoded.contains("proxies:")) {
                    return toYaml(decoded.trim());
                }
            } catch (Exception ignored) {}
        }
        List<String> blocks = new ArrayList<>();
        List<Node> nodes = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (String line : content.split("\\s+")) {
            String link = line.trim();
            if (!link.contains("://")) continue;
            try {
                String[] parsed = linkToProxy(link, used);
                if (parsed != null) {
                    blocks.add(parsed[0]);
                    nodes.add(new Node(parsed[1], parsed[2], parsed[3], parseInt(parsed[4])));
                }
            } catch (Exception e) {
                log("节点链接解析失败，已跳过：" + e.getMessage());
            }
        }
        if (blocks.isEmpty()) return null;
        return generateConfig(blocks, nodes);
    }

    /** 节点链接 -> 完整配置：节点选择(select) + 自动选择(url-test) + 私有网段直连 + MATCH。 */
    public static String generateConfig(List<String> proxyBlocks, List<Node> nodes) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 由大雄根据节点链接生成\nproxies:\n");
        for (String b : proxyBlocks) sb.append(b);
        sb.append("proxy-groups:\n");
        sb.append("  - name: '节点选择'\n    type: select\n    proxies:\n      - '自动选择'\n");
        for (Node n : nodes) sb.append("      - ").append(yq(n.name)).append("\n");
        sb.append("      - DIRECT\n");
        sb.append("  - name: '自动选择'\n    type: url-test\n");
        sb.append("    url: 'https://www.gstatic.com/generate_204'\n    interval: 300\n    tolerance: 50\n    proxies:\n");
        for (Node n : nodes) sb.append("      - ").append(yq(n.name)).append("\n");
        sb.append("rules:\n");
        sb.append("  - IP-CIDR,127.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,10.0.0.0/8,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,172.16.0.0/12,DIRECT,no-resolve\n");
        sb.append("  - IP-CIDR,192.168.0.0/16,DIRECT,no-resolve\n");
        sb.append("  - MATCH,节点选择\n");
        return sb.toString();
    }

    public static String yq(String s) {
        return "'" + (s == null ? "" : s.replace("'", "''")) + "'";
    }
    // ---------- 分享链接解析（借鉴 v2rayNG / NekoBox 的导入方式） ----------
    /** 返回 {yamlBlock, name, type, server, port}，失败返回 null。 */
    public static String[] linkToProxy(String link, Set<String> usedNames) throws Exception {
        int schemeEnd = link.indexOf("://");
        String scheme = link.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
        String rest = link.substring(schemeEnd + 3);
        String name = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            name = URLDecoder.decode(rest.substring(hash + 1), "UTF-8");
            rest = rest.substring(0, hash);
        }
        Map<String, String> q = new LinkedHashMap<>();
        int qm = rest.indexOf('?');
        if (qm >= 0) {
            for (String pair : rest.substring(qm + 1).split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2) q.put(kv[0], URLDecoder.decode(kv[1], "UTF-8"));
            }
            rest = rest.substring(0, qm);
        }
        StringBuilder b = new StringBuilder();
        String type = scheme, server = "";
        int port = 0;

        switch (scheme) {
            case "ss": {
                String userInfo, hostPort;
                int at = rest.lastIndexOf('@');
                if (at >= 0) {
                    userInfo = b64decode(rest.substring(0, at));
                    hostPort = rest.substring(at + 1);
                } else {
                    String all = b64decode(rest);
                    int at2 = all.lastIndexOf('@');
                    userInfo = all.substring(0, at2);
                    hostPort = all.substring(at2 + 1);
                }
                int colon = userInfo.indexOf(':');
                String cipher = userInfo.substring(0, colon);
                String password = userInfo.substring(colon + 1);
                String[] hp = splitHostPort(hostPort);
                server = hp[0]; port = parseInt(hp[1]);
                if (name.isEmpty()) name = server;
                name = uniq(name, usedNames);
                b.append("  - name: ").append(yq(name)).append("\n    type: ss\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                b.append("    cipher: ").append(yq(cipher)).append("\n    password: ").append(yq(password)).append("\n");
                b.append("    udp: true\n");
                break;
            }
            case "vmess": {
                JSONObject j = new JSONObject(b64decode(rest));
                server = j.optString("add"); port = j.optInt("port");
                if (name.isEmpty()) name = j.optString("ps", server);
                name = uniq(name, usedNames);
                type = "vmess";
                b.append("  - name: ").append(yq(name)).append("\n    type: vmess\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                b.append("    uuid: ").append(yq(j.optString("id"))).append("\n");
                b.append("    alterId: ").append(j.optInt("aid")).append("\n");
                b.append("    cipher: ").append(yq(j.optString("scy", "auto"))).append("\n    udp: true\n");
                String net = j.optString("net", "tcp");
                boolean tls = "tls".equals(j.optString("tls"));
                appendTransport(b, net, j.optString("host"), j.optString("path"),
                        tls, j.optString("sni", j.optString("host")), q);
                break;
            }
            case "vless":
            case "trojan": {
                int at = rest.lastIndexOf('@');
                String credential = URLDecoder.decode(rest.substring(0, at), "UTF-8");
                String[] hp = splitHostPort(rest.substring(at + 1));
                server = hp[0]; port = parseInt(hp[1]);
                if (name.isEmpty()) name = server;
                name = uniq(name, usedNames);
                b.append("  - name: ").append(yq(name)).append("\n    type: ").append(scheme).append("\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                if ("vless".equals(scheme)) b.append("    uuid: ").append(yq(credential)).append("\n");
                else b.append("    password: ").append(yq(credential)).append("\n");
                b.append("    udp: true\n");
                if (q.containsKey("flow")) b.append("    flow: ").append(yq(q.get("flow"))).append("\n");
                String security = q.getOrDefault("security", "trojan".equals(scheme) ? "tls" : "none");
                boolean tls = "tls".equals(security) || "reality".equals(security) || "trojan".equals(scheme);
                appendTransport(b, q.getOrDefault("type", "tcp"), q.getOrDefault("host", ""),
                        q.getOrDefault("path", ""), tls, q.getOrDefault("sni", q.getOrDefault("host", "")), q);
                if ("reality".equals(security)) {
                    b.append("    reality-opts:\n");
                    b.append("      public-key: ").append(yq(q.getOrDefault("pbk", ""))).append("\n");
                    if (q.containsKey("sid")) b.append("      short-id: ").append(yq(q.get("sid"))).append("\n");
                }
                break;
            }
            case "hysteria2":
            case "hy2": {
                int at = rest.lastIndexOf('@');
                String password = URLDecoder.decode(rest.substring(0, at), "UTF-8");
                String[] hp = splitHostPort(rest.substring(at + 1).split("/")[0]);
                server = hp[0]; port = parseInt(hp[1]);
                if (name.isEmpty()) name = server;
                name = uniq(name, usedNames);
                type = "hysteria2";
                b.append("  - name: ").append(yq(name)).append("\n    type: hysteria2\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                b.append("    password: ").append(yq(password)).append("\n");
                if (q.containsKey("sni")) b.append("    sni: ").append(yq(q.get("sni"))).append("\n");
                if ("1".equals(q.get("insecure"))) b.append("    skip-cert-verify: true\n");
                if (q.containsKey("obfs")) {
                    b.append("    obfs: ").append(yq(q.get("obfs"))).append("\n");
                    if (q.containsKey("obfs-password"))
                        b.append("    obfs-password: ").append(yq(q.get("obfs-password"))).append("\n");
                }
                break;
            }
            case "socks":
            case "socks5":
            case "http":
            case "https": {
                String user = "", pass = "", hostPort = rest;
                int at = rest.lastIndexOf('@');
                if (at >= 0) {
                    String ui = URLDecoder.decode(rest.substring(0, at), "UTF-8");
                    int colon = ui.indexOf(':');
                    if (colon >= 0) { user = ui.substring(0, colon); pass = ui.substring(colon + 1); }
                    else user = ui;
                    hostPort = rest.substring(at + 1);
                }
                String[] hp = splitHostPort(hostPort.split("/")[0]);
                server = hp[0]; port = parseInt(hp[1]);
                if (name.isEmpty()) name = server;
                name = uniq(name, usedNames);
                type = scheme.startsWith("socks") ? "socks5" : "http";
                b.append("  - name: ").append(yq(name)).append("\n    type: ").append(type).append("\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                if (!user.isEmpty()) b.append("    username: ").append(yq(user)).append("\n");
                if (!pass.isEmpty()) b.append("    password: ").append(yq(pass)).append("\n");
                if ("https".equals(scheme)) b.append("    tls: true\n    skip-cert-verify: true\n");
                b.append("    udp: true\n");
                break;
            }
            case "tuic": {
                int at = rest.lastIndexOf('@');
                String ui = URLDecoder.decode(rest.substring(0, at), "UTF-8");
                String[] hp = splitHostPort(rest.substring(at + 1).split("/")[0]);
                server = hp[0]; port = parseInt(hp[1]);
                if (name.isEmpty()) name = server;
                name = uniq(name, usedNames);
                type = "tuic";
                String uuid = ui, password = "";
                int colon = ui.indexOf(':');
                if (colon >= 0) { uuid = ui.substring(0, colon); password = ui.substring(colon + 1); }
                b.append("  - name: ").append(yq(name)).append("\n    type: tuic\n");
                b.append("    server: ").append(yq(server)).append("\n    port: ").append(port).append("\n");
                b.append("    uuid: ").append(yq(uuid)).append("\n");
                b.append("    password: ").append(yq(password)).append("\n");
                if (q.containsKey("sni")) b.append("    sni: ").append(yq(q.get("sni"))).append("\n");
                if (q.containsKey("congestion_control"))
                    b.append("    congestion-controller: ").append(yq(q.get("congestion_control"))).append("\n");
                if (q.containsKey("alpn"))
                    b.append("    alpn: [").append(yq(q.get("alpn"))).append("]\n");
                if ("1".equals(q.get("allow_insecure")) || "1".equals(q.get("insecure")))
                    b.append("    skip-cert-verify: true\n");
                b.append("    udp-relay-mode: native\n");
                break;
            }
            default:
                return null;
        }
        if (server.isEmpty() || port <= 0) return null;
        return new String[]{b.toString(), name, type, server, String.valueOf(port)};
    }

    private static void appendTransport(StringBuilder b, String net, String host, String path,
                                        boolean tls, String sni, Map<String, String> q) {
        if (tls) {
            b.append("    tls: true\n");
            if (sni != null && !sni.isEmpty()) b.append("    servername: ").append(yq(sni)).append("\n");
            if (q.containsKey("fp")) b.append("    client-fingerprint: ").append(yq(q.get("fp"))).append("\n");
            if ("1".equals(q.get("allowInsecure")) || "1".equals(q.get("insecure")))
                b.append("    skip-cert-verify: true\n");
        }
        if (net == null) net = "tcp";
        switch (net) {
            case "ws":
                b.append("    network: ws\n    ws-opts:\n");
                b.append("      path: ").append(yq(path == null || path.isEmpty() ? "/" : path)).append("\n");
                if (host != null && !host.isEmpty())
                    b.append("      headers:\n        Host: ").append(yq(host)).append("\n");
                break;
            case "grpc":
                b.append("    network: grpc\n    grpc-opts:\n");
                b.append("      grpc-service-name: ").append(yq(q.getOrDefault("serviceName", path == null ? "" : path))).append("\n");
                break;
            case "h2":
            case "http":
                b.append("    network: h2\n    h2-opts:\n");
                b.append("      path: ").append(yq(path == null || path.isEmpty() ? "/" : path)).append("\n");
                if (host != null && !host.isEmpty())
                    b.append("      host: [").append(yq(host)).append("]\n");
                break;
            default:
                break; // tcp
        }
    }

    private static String uniq(String name, Set<String> used) {
        String base = name.trim().isEmpty() ? "节点" : name.trim();
        String n = base;
        int i = 2;
        while (!used.add(n)) n = base + " " + (i++);
        return n;
    }

    private static String[] splitHostPort(String hp) {
        hp = hp.trim();
        if (hp.startsWith("[")) { // IPv6
            int end = hp.indexOf(']');
            String host = hp.substring(1, end);
            String port = hp.length() > end + 2 ? hp.substring(end + 2) : "";
            return new String[]{host, port};
        }
        int colon = hp.lastIndexOf(':');
        if (colon < 0) return new String[]{hp, ""};
        return new String[]{hp.substring(0, colon), hp.substring(colon + 1)};
    }

    public static String b64decode(String s) {
        String t = s.trim().replace('-', '+').replace('_', '/');
        while (t.length() % 4 != 0) t += "=";
        return new String(Base64.decode(t, Base64.DEFAULT), StandardCharsets.UTF_8);
    }


    // ---------- 订阅自动更新（Clash Mi 式，低频非唤醒闹钟，可关） ----------
    public static void scheduleAutoUpdate(Context c) {
        int hours = prefs(c).getInt("autoUpdateHours", 0);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(c, UpdateReceiver.class).setAction(ACTION_AUTO_UPDATE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (am == null) return;
        if (hours <= 0) { am.cancel(pi); return; }
        long interval = hours * 3600_000L;
        am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + interval, interval, pi);
        log("订阅自动更新：每 " + hours + " 小时");
    }

    public static int updateAllSubscriptions(Context c) {
        int ok = 0;
        JSONArray arr = profiles(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            String url = p.optString("url");
            if (url.isEmpty()) continue;
            try {
                FetchResult fr = fetchUrl(url);
                ImportResult r = importContent(c, fr.body,
                        fr.title != null && !fr.title.isEmpty() ? fr.title : p.optString("name"),
                        url, fr.subInfo, p.optString("id"));
                if (r.error == null) ok++;
                else log("订阅更新失败（" + p.optString("name") + "）：" + r.error);
            } catch (Exception e) {
                log("订阅更新失败（" + p.optString("name") + "）：" + e.getMessage());
            }
        }
        return ok;
    }

    // ---------- 连通性自检 / 出口 IP（走本地 mixed 代理） ----------
    /** 经代理请求 generate_204，返回耗时 ms，-1=不通。连接后自检用。 */
    /**
     * 连通性探活：多端点依次重试，任一成功即通（单端点 gstatic 容易误报：
     * 节点首包慢、规则分流、DNS 未就绪都会让它失败而实际能用）。
     */
    public static int probeConnectivity() {
        String[] urls = {
                "https://www.gstatic.com/generate_204",
                "https://www.google.com/generate_204",
                "https://cp.cloudflare.com/generate_204",
                "https://api.ipify.org?format=json",
        };
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", MIXED_PORT));
        for (String url : urls) {
            long t0 = System.currentTimeMillis();
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection(proxy);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setInstanceFollowRedirects(false);
                int code = conn.getResponseCode();
                conn.disconnect();
                if (code >= 200 && code < 400) {
                    return (int) (System.currentTimeMillis() - t0);
                }
            } catch (Exception ignored) {}
        }
        return -1;
    }

    /**
     * 出口 / 公网 IP 查询（多接口轮换，失败自动换下一个，两轮重试）。
     *
     * viaProxy=true：经本地 mixed 代理查询，得到的是节点出口 IP（连接时用）。
     * 此时只用境外接口——国内接口在规则模式下多半被判直连，查到的会是
     * 本机真实 IP，冒充节点出口比查不到更糟；全失败就返回空，绝不直连兜底。
     * viaProxy=false：直连查询本机公网 IP（未连接时用），接口表里额外带
     * 国内可达的接口兜底，境外接口被墙时也能查到。
     *
     * 旧版只查 api.ipify.org 一个接口、且未连接时也走 127.0.0.1 代理端口
     * （端口没监听必然失败），所以经常「没查到」。
     * 必须在后台线程调用。
     */
    // 只用 IPv4 接口：节点有 IPv6 出口时 cloudflare trace / ip.sb
    // 会返回 IPv6，长串截断又难看，用户只要 IPv4。
    private static final String[] EXIT_IP_URLS_PROXY = {
            "https://api.ipify.org?format=json",
            "https://api-ipv4.ip.sb/ip",
            "https://ipv4.icanhazip.com",
            "https://ipinfo.io/ip",
            "https://checkip.amazonaws.com",
            "https://api4.ipify.org?format=json",
    };
    private static final String[] EXIT_IP_URLS_DIRECT = {
            "https://api.ipify.org?format=json",
            "https://myip.ipip.net",
            "https://ip.3322.net",
            "https://api-ipv4.ip.sb/ip",
            "https://ipv4.icanhazip.com",
            "https://ipinfo.io/ip",
            "https://checkip.amazonaws.com",
    };
    private static int exitIpRotate = 0;

    /** 连接时查节点出口（经本地代理）。 */
    public static String queryExitIp() {
        return queryPublicIp(true);
    }

    public static String queryPublicIp(boolean viaProxy) {
        String[] urls = viaProxy ? EXIT_IP_URLS_PROXY : EXIT_IP_URLS_DIRECT;
        Proxy proxy = viaProxy
                ? new Proxy(Proxy.Type.HTTP,
                        new InetSocketAddress("127.0.0.1", MIXED_PORT))
                : Proxy.NO_PROXY;
        // 稳定显示：固定接口顺序（不再轮换起点）、多接口多数表决。
        // 节点多出口/负载均衡时每个接口可能返回不同 IP，单查一次就
        // 一会儿一变；查到两个一致就定版，分歧时第三个裁决，
        // 仍无多数就用第一个（不来回跳）。规则模式下个别接口被判
        // 直连返回本机 IP 时，多数表决也能把它压下去。
        java.util.List<String> got = new java.util.ArrayList<>();
        for (int i = 0; i < urls.length && got.size() < 3; i++) {
            String ip = fetchIpFrom(urls[i], proxy, 3000);
            if (ip.isEmpty()) continue;
            got.add(ip);
            if (got.size() == 2 && got.get(0).equals(got.get(1))) break;
        }
        if (got.isEmpty()) {
            // 一轮全失败：隔一会儿只重试第一个接口
            try { Thread.sleep(600); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "";
            }
            String ip = fetchIpFrom(urls[0], proxy, 5000);
            if (!ip.isEmpty()) got.add(ip);
        }
        if (got.isEmpty()) {
            log((viaProxy ? "出口 IP" : "公网 IP") + "查询失败：多接口均未查到");
            return "";
        }
        String pick = got.get(0);
        for (String ip : got) {
            int n = 0;
            for (String o : got) if (o.equals(ip)) n++;
            if (n >= 2) { pick = ip; break; }
        }
        log((viaProxy ? "出口 IP " : "公网 IP ") + pick
                + (got.size() > 1 ? "（" + got.size() + " 接口表决 " + got + "）" : ""));
        return pick;
    }

    private static String fetchIpFrom(String url, Proxy proxy, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection(proxy);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "Daxiong/0.02");
            conn.setRequestProperty("Accept", "text/plain, application/json");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return "";
            return extractIp(readStream(conn.getInputStream()));
        } catch (Exception e) {
            return "";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String hostOf(String url) {
        try { return new URL(url).getHost(); } catch (Exception e) { return url; }
    }

    /** 从 JSON / trace 的 ip= 行 / 纯文本 / 中文页里提取并校验 IP。 */
    static String extractIp(String body) {
        if (body == null || body.isEmpty()) return "";
        Matcher m = Pattern.compile(
                "\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b").matcher(body);
        while (m.find()) {
            String ip = m.group();
            boolean ok = true;
            for (String part : ip.split("\\.")) {
                if (Integer.parseInt(part) > 255) { ok = false; break; }
            }
            if (ok && !"0.0.0.0".equals(ip)) return ip;
        }
        // 只认 IPv4：接口返回 IPv6 时当没查到，换下一个接口
        return "";
    }

    // ---------- 工具 ----------
    public static String readFile(File f) {
        try (FileInputStream in = new FileInputStream(f)) { return readStream(in); }
        catch (Exception e) { return null; }
    }
    public static void writeFile(File f, String content) {
        try {
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) { log("写文件失败 " + f + "：" + e); }
    }
    public static String readStream(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }
    public static void copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    public static String fmtBytes(long bytes) {
        if (bytes < 0) return "—";
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
        return String.format(Locale.CHINA, v >= 100 ? "%.0f %s" : "%.1f %s", v, units[i]);
    }
    public static String fmtSpeed(long bps) { return fmtBytes(bps) + "/s"; }

    /** 节点地区标识（Stash/Shadowrocket 式国旗）：从节点名识别地区。 */
    public static String flagFor(String name) {
        if (name == null || name.isEmpty()) return "";
        // 名字里已有国旗 emoji 就不重复加
        for (int i = 0; i < name.length(); i++) {
            int cp = name.codePointAt(i);
            if (cp >= 0x1F1E6 && cp <= 0x1F1FF) return "";
        }
        String n = name.toLowerCase(Locale.ROOT);
        String[][] map = {
                {"香港", "HK"}, {"hong kong", "HK"}, {"澳门", "MO"}, {"macau", "MO"},
                {"台湾", "TW"}, {"taiwan", "TW"}, {"taipei", "TW"}, {"台北", "TW"},
                {"日本", "JP"}, {"japan", "JP"}, {"tokyo", "JP"}, {"osaka", "JP"},
                {"东京", "JP"}, {"大阪", "JP"},
                {"新加坡", "SG"}, {"singapore", "SG"}, {"狮城", "SG"},
                {"美国", "US"}, {"united states", "US"}, {"los angeles", "US"},
                {"san jose", "US"}, {"new york", "US"}, {"seattle", "US"},
                {"chicago", "US"}, {"dallas", "US"}, {"洛杉矶", "US"}, {"纽约", "US"},
                {"韩国", "KR"}, {"korea", "KR"}, {"seoul", "KR"}, {"首尔", "KR"},
                {"英国", "GB"}, {"london", "GB"}, {"伦敦", "GB"},
                {"德国", "DE"}, {"frankfurt", "DE"}, {"germany", "DE"}, {"法兰克福", "DE"},
                {"法国", "FR"}, {"paris", "FR"}, {"france", "FR"}, {"巴黎", "FR"},
                {"荷兰", "NL"}, {"amsterdam", "NL"}, {"netherlands", "NL"},
                {"加拿大", "CA"}, {"canada", "CA"}, {"toronto", "CA"}, {"vancouver", "CA"},
                {"澳大利亚", "AU"}, {"australia", "AU"}, {"sydney", "AU"}, {"悉尼", "AU"},
                {"新西兰", "NZ"}, {"印度", "IN"}, {"india", "IN"}, {"mumbai", "IN"},
                {"泰国", "TH"}, {"bangkok", "TH"}, {"曼谷", "TH"},
                {"马来西亚", "MY"}, {"malaysia", "MY"}, {"kuala lumpur", "MY"},
                {"菲律宾", "PH"}, {"philippines", "PH"}, {"manila", "PH"},
                {"越南", "VN"}, {"vietnam", "VN"}, {"印度尼西亚", "ID"},
                {"indonesia", "ID"}, {"jakarta", "ID"},
                {"土耳其", "TR"}, {"turkey", "TR"}, {"istanbul", "TR"},
                {"俄罗斯", "RU"}, {"russia", "RU"}, {"moscow", "RU"},
                {"巴西", "BR"}, {"brazil", "BR"}, {"墨西哥", "MX"}, {"mexico", "MX"},
                {"阿联酋", "AE"}, {"dubai", "AE"}, {"迪拜", "AE"},
                {"瑞士", "CH"}, {"switzerland", "CH"}, {"zurich", "CH"},
                {"瑞典", "SE"}, {"sweden", "SE"}, {"stockholm", "SE"},
                {"西班牙", "ES"}, {"spain", "ES"}, {"意大利", "IT"}, {"italy", "IT"},
                {"波兰", "PL"}, {"poland", "PL"}, {"乌克兰", "UA"}, {"ukraine", "UA"},
                {"以色列", "IL"}, {"沙特", "SA"}, {"卡塔尔", "QA"}, {"埃及", "EG"},
                {"南非", "ZA"}, {"阿根廷", "AR"}, {"智利", "CL"},
                {"中国", "CN"}, {"大陆", "CN"}, {"回国", "CN"}, {"china", "CN"},
        };
        for (String[] e : map) if (n.contains(e[0])) return flagForCode(e[1]) + " ";
        // 国家代码独立成词时识别（HK-01 / [JP] / US_2 等）
        String[] codes = {"HK", "TW", "JP", "SG", "US", "KR", "GB", "UK", "DE", "FR",
                "NL", "CA", "AU", "IN", "TH", "MY", "PH", "VN", "ID", "TR", "RU",
                "BR", "AE", "CH", "SE", "CN", "MO"};
        for (String token : n.split("[^a-z]+")) {
            for (String code : codes) {
                if (token.equals(code.toLowerCase(Locale.ROOT))) {
                    return flagForCode("UK".equals(code) ? "GB" : code) + " ";
                }
            }
        }
        return "";
    }

    /** ISO 国家代码 -> 国旗 emoji。 */
    public static String flagForCode(String code) {
        if (code == null) return "";
        String c = code.trim().toUpperCase(Locale.ROOT);
        if (c.length() != 2) return "";
        if ("UK".equals(c)) c = "GB";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2; i++) {
            char ch = c.charAt(i);
            if (ch < 'A' || ch > 'Z') return "";
            sb.appendCodePoint(0x1F1E6 + (ch - 'A'));
        }
        return sb.toString();
    }

    /** 深链：clash://install-config?url= / daxiong://import?url=（v2rayNG 式导入）。 */
    public static String deepLinkUrl(Intent intent) {
        if (intent == null || intent.getData() == null) return null;
        Uri uri = intent.getData();
        String url = uri.getQueryParameter("url");
        return url != null && (url.startsWith("http://") || url.startsWith("https://")) ? url : null;
    }
}
