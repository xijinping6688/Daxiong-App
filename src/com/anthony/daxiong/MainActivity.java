package com.anthony.daxiong;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * 大雄 UI（v0.0.1）。
 *
 * 设计：深色近黑底 + 低透明度液态玻璃（1dp 高光边、22dp 圆角）+ 克制的
 * 青绿强调色。参考 成熟客户端 的层级与留白，文案只留短标签。
 * 不费电：1 秒 ticker 只在前台跑，退后台立即停；连接页 3 秒刷新同理。
 */
public class MainActivity extends Activity {
    private static final int REQ_VPN = 100, REQ_BG = 101, REQ_IMPORT = 102,
            REQ_EXPORT = 103, REQ_NOTIF = 104, REQ_BACKUP_OUT = 105, REQ_BACKUP_IN = 106,
            REQ_LOGO = 107;

    // ---- 色板（克制：近黑深蓝底、青绿强调、琥珀=连接中） ----
    static int TEXT = 0xFFF4F7FA;
    static int SUBTEXT = 0xA6D5DDE8;
    static int FAINT = 0x6EAFBAC9;
    static boolean LIGHT = false;
    static int ACCENT = 0xFF2DD4BF; // 主题色（外观子页可换，大雄式）
    static final int ACCENT_DARK = 0xFF04241E;
    static final int AMBER = 0xFFF5B544;
    static final int RED = 0xFFFF8585;
    static final int GREEN = 0xFF4ADE80;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout bgBox, contentBox;
    private LinearLayout navBox;
    private ScrollView scrollView;
    private View dimView;
    private ImageView bgImage;
    private View bgPresetView;
    private View appearancePreviewGlass;
    private int tab = 0;
    private boolean resumed = false;
    private boolean firstResume = true;
    private int tick = 0;

    // 首页动态控件
    private PowerView powerView;
    private TextView statusView, statusDot, durationView;
    private TextView downSpeedView, upSpeedView, totalView, exitIpView;
    private TextView lanIpView, connCountHomeView, memView;
    private String lanIpCache = "—"; private long lanIpAt = 0;
    // 出口/公网 IP：仪表盘与在线面板共用一份结果
    private TextView exitIpLabelView, panelExitIpView;
    private String exitIpText = "点击查询";
    private String exitIpKey = "";      // 结果对应的状态（连接/模式/节点）
    private long exitIpAt = 0;
    private boolean exitIpQuerying = false;
    private int exitIpSeq = 0;
    private String exitIpPending = "";   // 同状态下待确认的新 IP（防负载均衡来回跳）
    private int exitIpPendingCount = 0;
    // 节点页
    private LinearLayout nodeListBox;
    private TextView testAllBtn, sortBtn, autoCheckView;
    private LinearLayout autoCard;
    private String nodeQuery = "";
    private String pendingExportYaml;
    private String cachedYaml;
    private List<Core.Node> cachedNodes;
    private boolean sortByDelay = false;
    private boolean testingAll = false;
    private ExecutorService testPool;
    private volatile boolean testCancelled = false;
    private FrameLayout rootBox;
    private TextView toastView;
    private boolean prevRunning = false;
    private boolean prevStarting = false;
    private final Map<String, Integer> delays = new HashMap<>();
    private final Map<String, TextView> delayViews = new HashMap<>();
    // 在线面板（Clash Mi 式）
    private TrafficChart chartView;
    private TextView panelSpeedView, panelTotalView, panelConnView, panelRuleView;
    private final java.util.ArrayDeque<Long> histDown = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Long> histUp = new java.util.ArrayDeque<>();
    private String pendingBackup;
    // 连接页
    private LinearLayout connListBox;
    private TextView connCountView;
    private boolean connRefreshing = false;
    // 分应用页
    private LinearLayout appListBox;
    private TextView appCountView;
    private String appQuery = "";
    private List<ApplicationInfo> launcherApps;
    private final Map<String, String> appLabels = new HashMap<>();
    private final Map<String, Bitmap> appIconCache = new HashMap<>();
    private ExecutorService iconPool;
    private final Runnable perAppReconnect = () -> {
        if (!Core.isRunning(this) && !Core.isStarting(this)) return;
        toast("分应用已改，正在重连生效");
        startService(new Intent(this, DaxiongVpnService.class)
                .setAction(DaxiongVpnService.ACTION_STOP));
        handler.postDelayed(() -> {
            if (!Core.isRunning(this) && !Core.isStarting(this)) startVpnService();
        }, 900);
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // 连接状态变化：出口 IP 自动重查（稍等核心/节点就绪）
            handler.postDelayed(MainActivity.this::maybeQueryExitIp, 1200);
            if (!resumed) return;
            if (tab == 0) showPage(0);
            else if (tab == 3) refreshConnections();
            else if (tab == 15) showPage(15);
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            tick++;
            if (tab == 0) updateHomeDynamic();
            if (tab == 3 && tick % 3 == 0) refreshConnections();
            if (tab == 15) updatePanelDynamic();
            handler.postDelayed(this, 1000);
        }
    };

    // ================= 基础工具 =================
    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    SharedPreferences prefs() { return Core.prefs(this); }
    /** 应用内提示：底部药丸，新的顶掉旧的不刷屏，不挡操作，2.4 秒自动消失。 */
    void toast(String s) {
        if (s == null || s.isEmpty()) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(() -> toast(s));
            return;
        }
        if (rootBox == null) {
            Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
            return;
        }
        if (toastView == null) {
            toastView = tv("", 14, TEXT, false);
            toastView.setGravity(Gravity.CENTER);
            toastView.setMaxLines(3);
            toastView.setEllipsize(TextUtils.TruncateAt.END);
            toastView.setPadding(dp(18), dp(11), dp(18), dp(11));
            toastView.setBackground(new GlassDrawable(dp(22), false, 170));
            toastView.setElevation(dp(10));
            FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            tp.setMargins(dp(24), 0, dp(24), dp(96));
            toastView.setLayoutParams(tp);
            rootBox.addView(toastView);
        }
        toastView.setText(s);
        toastView.setVisibility(View.VISIBLE);
        toastView.setAlpha(0f);
        toastView.animate().alpha(1f).setDuration(140).start();
        handler.removeCallbacksAndMessages(TOAST_TOKEN);
        handler.postAtTime(() -> {
            if (toastView != null) {
                toastView.animate().alpha(0f).setDuration(200)
                        .withEndAction(() -> toastView.setVisibility(View.GONE)).start();
            }
        }, TOAST_TOKEN, android.os.SystemClock.uptimeMillis() + 2400);
    }
    private static final Object TOAST_TOKEN = new Object();
    void haptic(View v) { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); }

    // ================= 液态玻璃底部面板（替代系统弹窗） =================
    /** 底部弹出面板：液态玻璃圆角、抓手、标题，与 App 风格一致。 */
    Dialog sheet(String title, View content, String primaryText, int primaryStyle,
                 Runnable onPrimary) {
        Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new GlassDrawable(dp(30), false, 185));
        panel.setElevation(dp(18));
        panel.setPadding(dp(20), dp(10), dp(20), dp(18));
        View handle = new View(this);
        handle.setBackground(rounded(Color.argb(90, 255, 255, 255), 3, 0));
        LinearLayout.LayoutParams handleLp = lp(dp(42), dp(5), 0);
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.setMargins(0, 0, 0, dp(14));
        handle.setLayoutParams(handleLp);
        panel.addView(handle);
        if (title != null && !title.isEmpty()) {
            TextView t = ellipsize(tv(title, 17, TEXT, true));
            t.setPadding(0, 0, 0, dp(12));
            panel.addView(t);
        }
        if (content != null) panel.addView(content);
        if (primaryText != null) {
            LinearLayout btnRow = hRow();
            btnRow.setPadding(0, dp(16), 0, 0);
            TextView cancel = btn("取消", BTN_GHOST, v -> d.dismiss());
            cancel.setLayoutParams(rowLp());
            btnRow.addView(cancel);
            TextView primary = btn(primaryText, primaryStyle, v -> {
                d.dismiss();
                if (onPrimary != null) onPrimary.run();
            });
            primary.setLayoutParams(rowLp());
            btnRow.addView(primary);
            panel.addView(btnRow);
        }
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(12), 0, dp(12), dp(12));
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.BOTTOM;
        wrap.addView(panel, panelLp);
        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setGravity(Gravity.BOTTOM);
        }
        panel.setTranslationY(dp(60));
        panel.setAlpha(0f);
        d.show();
        panel.animate().translationY(0).alpha(1f).setDuration(220).start();
        return d;
    }

    /** 操作菜单面板（长按触发）：标题 + 一列大按钮。 */
    void menuSheet(String title, String[] items, boolean[] danger,
                   java.util.function.IntConsumer onPick) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            if (i > 0) list.addView(rowDivider());
            TextView item = tv(items[i], 16,
                    danger != null && danger[i] ? RED : TEXT, false);
            item.setPadding(dp(6), dp(15), dp(6), dp(15));
            item.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                    rounded(Color.WHITE, 14, 0)));
            item.setClickable(true);
            item.setOnClickListener(v -> {
                haptic(v);
                if (holder[0] != null) holder[0].dismiss();
                onPick.accept(idx);
            });
            list.addView(item);
        }
        holder[0] = sheet(title, list, null, BTN_PRIMARY, null);
    }

    /** 确认面板。 */
    void confirmSheet(String title, String message, String primaryText,
                      int primaryStyle, Runnable onPrimary) {
        TextView msg = tv(message, 14, SUBTEXT, false);
        msg.setLineSpacing(dp(4), 1f);
        sheet(title, msg, primaryText, primaryStyle, onPrimary);
    }

    /** 单选底部面板：选项行 + 选中打勾（自动更新/协议栈/主题等共用）。 */
    void choiceSheet(String title, String[] options, int selected,
                     IntConsumer onPick) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            if (i > 0) list.addView(rowDivider());
            LinearLayout row = hRow();
            row.setPadding(dp(6), dp(15), dp(6), dp(15));
            TextView label = tv(options[i], 16,
                    idx == selected ? ACCENT : TEXT, idx == selected);
            label.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);
            if (idx == selected) row.addView(tv("✓", 16, ACCENT, true));
            row.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                    rounded(Color.WHITE, 14, 0)));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                haptic(v);
                if (holder[0] != null) holder[0].dismiss();
                onPick.accept(idx);
            });
            list.addView(row);
        }
        holder[0] = sheet(title, list, null, BTN_PRIMARY, null);
    }

    /** 主题模式：dark / light / system，实时切换整套色板。 */
    boolean isLightTheme() {
        String m = prefs().getString("themeMode", "dark");
        if ("light".equals(m)) return true;
        if ("system".equals(m)) {
            int night = getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            return night != Configuration.UI_MODE_NIGHT_YES;
        }
        return false;
    }
    void applyThemePalette() {
        LIGHT = isLightTheme();
        if (LIGHT) {
            TEXT = 0xFF101826; SUBTEXT = 0xB33D4A5C; FAINT = 0x8A5B6B7E;
        } else {
            TEXT = 0xFFF4F7FA; SUBTEXT = 0xA6D5DDE8; FAINT = 0x6EAFBAC9;
        }
        Window w = getWindow();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (LIGHT) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(flags);
    }
    String themeModeLabel() {
        String m = prefs().getString("themeMode", "dark");
        return "light".equals(m) ? "浅色" : "system".equals(m) ? "跟随系统" : "深色";
    }

    /** 玻璃不透明度：滑杆 0..100 -> alpha 42..142。底限保文字可读，不透穿。 */
    int glassAlpha() { return 16 + prefs().getInt("glass", 44) * 11 / 10; }
    /** 液态强度 0..100：越高边缘越透亮克制；低则接近毛玻璃。 */
    int liquidVal() { return prefs().getInt("liquid", 88); }
    /** 高光强度 0..100：只控制顶部细反光与边缘线，不再有光斑/光带。 */
    int specularVal() { return prefs().getInt("specular", 55); }

    GradientDrawable rounded(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    static int lighten(int c, float f) {
        return Color.rgb((int) (Color.red(c) + (255 - Color.red(c)) * f),
                (int) (Color.green(c) + (255 - Color.green(c)) * f),
                (int) (Color.blue(c) + (255 - Color.blue(c)) * f));
    }
    static int darken(int c, float f) {
        return Color.rgb((int) (Color.red(c) * (1 - f)),
                (int) (Color.green(c) * (1 - f)),
                (int) (Color.blue(c) * (1 - f)));
    }

    /** 液态玻璃背景：干净填充 + 顶部细反光 + 边缘高光线（见 GlassDrawable）。 */
    Drawable glassBg(float radiusDp, boolean selected) {
        return new GlassDrawable(dp(radiusDp), selected, glassAlpha());
    }

    /**
     * 凝胶液态：暗色半透明本体 + 边缘折射带 + 厚度内阴影 + 柔和高光。
     * 不是白亮玻璃片，也不是毛玻璃；亮度适中、文字可读。液态/高光由设置控制，
     * 构造时捕获（页面重建即生效），绘制只用渐变、无实时模糊，不卡不费电。
     */
    class GlassDrawable extends Drawable {
        private final float radius;
        private final boolean selected;
        private final int alpha;
        private final int liquid;
        private final int specular;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();

        GlassDrawable(float radiusPx, boolean selected, int alpha) {
            this.radius = radiusPx;
            this.selected = selected;
            this.alpha = alpha;
            this.liquid = liquidVal();
            this.specular = specularVal();
        }

        private int clamp255(int v) { return Math.max(0, Math.min(255, v)); }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            RectF r = new RectF(b.left + 0.5f, b.top + 0.5f,
                    b.right - 0.5f, b.bottom - 0.5f);
            float liq = liquid / 100f;          // 0 毛玻璃 .. 1 凝胶液态
            float spec = specular / 100f;
            // 凝胶液态：暗色半透明本体（不是白亮玻璃片），靠边缘折射、
            // 厚度内阴影和柔和高光出水滴感；亮度适中不刺眼。
            int fill = clamp255((int) (alpha * (1.30f - 0.35f * liq)));
            int ar = Color.red(ACCENT), ag = Color.green(ACCENT), ab = Color.blue(ACCENT);

            clip.reset();
            clip.addRoundRect(r, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            // 1) 凝胶本体：左上微亮深蓝灰 -> 中部深透 -> 右下更深，
            // 选中时右下带一点主题色；背景只柔和透出，不白亮
            int top, mid, bottom;
            if (LIGHT) {
                top = Color.argb(clamp255(fill + 70), 248, 251, 255);
                mid = Color.argb(clamp255(fill / 2 + 34), 226, 238, 250);
                bottom = selected ? Color.argb(clamp255(fill + 34), 186, 236, 226)
                        : Color.argb(clamp255(fill + 22), 198, 220, 244);
            } else {
                top = Color.argb(clamp255(fill + 16), 74, 104, 138);
                mid = selected ? Color.argb(clamp255(fill * 3 / 4 + 10),
                                ar / 4, ag / 4, ab / 4)
                        : Color.argb(clamp255(fill * 3 / 4 + 6), 22, 40, 64);
                bottom = selected ? Color.argb(clamp255(fill + 14),
                                ar / 5, ag / 5, ab / 5)
                        : Color.argb(clamp255(fill + 10), 10, 24, 44);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                    new int[]{top, mid, bottom},
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            // 2) 厚度感：中心透、边缘暗的径向压暗（内阴影/透镜感），
            // 让卡片像有厚度的凝胶而不是一张薄玻璃片
            if (!LIGHT) {
                int vig = clamp255((int) (26 + 44 * liq));
                paint.setShader(new RadialGradient(
                        r.centerX(), r.centerY(),
                        Math.max(r.width(), r.height()) * 0.72f,
                        Color.TRANSPARENT, Color.argb(vig, 0, 4, 12),
                        Shader.TileMode.CLAMP));
                canvas.drawRect(r, paint);
                // 底部内阴影带：下缘沉下去，厚度更明显
                float shH = Math.min(r.height() * 0.30f, dp(26));
                paint.setShader(new LinearGradient(0, r.bottom - shH, 0, r.bottom,
                        Color.TRANSPARENT,
                        Color.argb(clamp255((int) (30 + 38 * liq)), 0, 2, 10),
                        Shader.TileMode.CLAMP));
                canvas.drawRect(r.left, r.bottom - shH, r.right, r.bottom, paint);
            }
            // 3) 柔和高光：左上小片水滴反光，低 alpha 快速淡出，不糊文字、不刺眼
            int sheenA = clamp255((int) ((6 + 30 * liq) * (0.3f + 0.7f * spec)));
            if (sheenA > 2) {
                paint.setShader(new RadialGradient(
                        r.left + r.width() * 0.18f, r.top + r.height() * 0.06f,
                        Math.max(r.width(), r.height()) * 0.55f,
                        Color.argb(sheenA, 255, 255, 255), Color.TRANSPARENT,
                        Shader.TileMode.CLAMP));
                canvas.drawRect(r, paint);
            }
            // 4) 底部折射微光：光穿过凝胶下缘的一点主题色，克制
            int causA = clamp255((int) ((4 + 20 * liq) * (0.4f + 0.6f * spec)));
            if (causA > 2 && r.height() > dp(36)) {
                paint.setShader(new RadialGradient(
                        r.left + r.width() * 0.70f, r.bottom + r.height() * 0.22f,
                        r.width() * 0.70f,
                        Color.argb(causA, ar, ag, ab), Color.TRANSPARENT,
                        Shader.TileMode.CLAMP));
                canvas.drawRect(r, paint);
            }
            paint.setShader(null);
            canvas.restore();

            // 5) 边缘折射带：粗一点的渐变描边模拟光在凝胶边缘弯折——
            // 左上柔亮、右下转主题色/深色，弯曲感来自明暗过渡而非白线
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.8f));
            int edgeTop = selected ? clamp255((int) (120 + 70 * spec))
                    : clamp255((int) ((34 + 96 * liq) * (0.4f + 0.6f * spec)));
            int edgeBot = clamp255(edgeTop * 3 / 5);
            paint.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                    selected ? Color.argb(edgeTop, ar, ag, ab)
                            : Color.argb(edgeTop, 210, 232, 255),
                    selected ? Color.argb(edgeBot, ar / 2, ag / 2, ab / 2)
                            : Color.argb(edgeBot, 90, 140, 190),
                    Shader.TileMode.CLAMP));
            RectF edge = new RectF(r.left + dp(0.9f), r.top + dp(0.9f),
                    r.right - dp(0.9f), r.bottom - dp(0.9f));
            canvas.drawRoundRect(edge, Math.max(0, radius - dp(0.9f)),
                    Math.max(0, radius - dp(0.9f)), paint);
            // 6) 内折射缘：内缩一圈，上缘柔亮、下缘主题色微光，厚度双层感
            float inset = dp(3.2f);
            RectF inner = new RectF(r.left + inset, r.top + inset,
                    r.right - inset, r.bottom - inset);
            if (inner.width() > dp(10) && inner.height() > dp(10)) {
                paint.setStrokeWidth(dp(1.1f));
                int inTop = clamp255((int) (edgeTop * 0.42f));
                paint.setShader(new LinearGradient(0, inner.top, 0, inner.bottom,
                        Color.argb(inTop, 225, 240, 255),
                        selected ? Color.argb(clamp255(inTop * 3 / 4), ar, ag, ab)
                                : Color.argb(clamp255(inTop / 2), 110, 170, 220),
                        Shader.TileMode.CLAMP));
                float ir = Math.max(0, radius - inset);
                canvas.drawRoundRect(inner, ir, ir, paint);
            }
            paint.setShader(null);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 液态形变：按压轻微缩、松开弹回（iOS 26 式），不拦截点击。 */
    void liquidPress(View v) {
        v.setOnTouchListener((view, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.965f).scaleY(0.965f)
                            .setDuration(110).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(220)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
                            .start();
                    break;
            }
            return false;
        });
    }

    RippleDrawable ripple(Drawable bg, Drawable mask) {
        return new RippleDrawable(
                ColorStateList.valueOf(Color.argb(46, 255, 255, 255)), bg, mask);
    }

    LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }
    LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(dp(3), 0, dp(3), 0);
        return p;
    }
    LinearLayout.LayoutParams fullLp(int topDp) {
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        p.setMargins(0, dp(topDp), 0, 0);
        return p;
    }

    TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.DEFAULT);
        t.setIncludeFontPadding(false);
        return t;
    }
    TextView sub(String text) { return tv(text, 13, SUBTEXT, false); }
    TextView ellipsize(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    LinearLayout card() { return card(false); }
    LinearLayout card(boolean selected) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(glassBg(28, selected));
        c.setElevation(dp(4));
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        p.setMargins(dp(16), dp(7), dp(16), dp(7));
        c.setLayoutParams(p);
        return c;
    }

    TextView section(String text) {
        TextView t = tv(text, 12, FAINT, true);
        t.setPadding(dp(24), dp(24), dp(24), dp(8));
        t.setLetterSpacing(0.14f);
        return t;
    }

    /** 分组列表容器（设置页/配置列表）：一张卡、行间分隔线，大雄式。 */
    LinearLayout groupCard() {
        LinearLayout c = card();
        c.setPadding(dp(18), dp(3), dp(18), dp(3));
        return c;
    }

    View rowDivider() {
        View v = new View(this);
        v.setBackgroundColor(Color.argb(LIGHT ? 26 : 15, LIGHT ? 90 : 255, LIGHT ? 110 : 255, LIGHT ? 140 : 255));
        v.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1), 0));
        return v;
    }

    View divider(int verticalDp) {
        View v = new View(this);
        v.setBackgroundColor(Color.argb(LIGHT ? 28 : 16, LIGHT ? 90 : 255, LIGHT ? 110 : 255, LIGHT ? 140 : 255));
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1), 0);
        p.setMargins(0, dp(verticalDp), 0, dp(verticalDp));
        v.setLayoutParams(p);
        return v;
    }

    LinearLayout hRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static final int BTN_PRIMARY = 0, BTN_GHOST = 1, BTN_DANGER = 2, BTN_QUIET = 3;

    Drawable btnBg(int style, float radius) {
        switch (style) {
            case BTN_PRIMARY: {
                GradientDrawable g = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{lighten(ACCENT, 0.28f), ACCENT, darken(ACCENT, 0.14f)});
                g.setCornerRadius(dp(radius));
                g.setStroke(dp(1), Color.argb(150, 255, 255, 255));
                return g;
            }
            case BTN_DANGER:
                return rounded(Color.argb(30, 255, 110, 110), radius,
                        Color.argb(70, 255, 140, 140));
            case BTN_QUIET:
                return rounded(Color.TRANSPARENT, radius, 0);
            default:
                return glassBg(radius, false);
        }
    }

    TextView btn(String text, int style, View.OnClickListener click) {
        TextView b = tv(text, 14,
                style == BTN_PRIMARY ? ACCENT_DARK
                        : style == BTN_DANGER ? RED
                        : style == BTN_QUIET ? SUBTEXT : TEXT,
                style != BTN_QUIET);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setLetterSpacing(0.02f);
        b.setBackground(ripple(btnBg(style, 20), btnBg(style, 20)));
        b.setClickable(true);
        b.setFocusable(true);
        liquidPress(b);
        b.setOnClickListener(v -> { haptic(v); click.onClick(v); });
        return b;
    }

    /** 分段选择：深色凹槽 + 选中药丸，点击原地更新样式不重建页面。 */
    LinearLayout segmented(String[] options, int selected, IntConsumer onPick) {
        LinearLayout row = hRow();
        row.setBackground(new GlassDrawable(dp(19), false, 58));
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        final List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView chip = tv(options[i], 14, SUBTEXT, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(6), dp(9), dp(6), dp(9));
            chip.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            chip.setClickable(true);
            liquidPress(chip);
            chip.setOnClickListener(v -> {
                haptic(v);
                styleChips(chips, idx);
                onPick.accept(idx);
            });
            chips.add(chip);
            row.addView(chip);
        }
        styleChips(chips, selected);
        return row;
    }

    void styleChips(List<TextView> chips, int selected) {
        for (int i = 0; i < chips.size(); i++) {
            TextView chip = chips.get(i);
            boolean sel = i == selected;
            chip.setTextColor(sel ? TEXT : SUBTEXT);
            chip.setTypeface(sel ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    : Typeface.DEFAULT);
            chip.setBackground(sel
                    ? new GlassDrawable(dp(15), true, 150)
                    : rounded(Color.TRANSPARENT, 15, 0));
        }
    }

    EditText input(String hint, boolean multiline) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(FAINT);
        e.setTextColor(TEXT);
        e.setTextSize(14);
        e.setBackground(glassBg(20, false));
        e.setPadding(dp(16), dp(13), dp(16), dp(13));
        if (multiline) {
            e.setMinLines(5);
            e.setGravity(Gravity.TOP);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    /** 设置行：标题 + 右侧值/箭头。 */
    LinearLayout linkRow(String title, String value, View.OnClickListener click) {
        LinearLayout r = hRow();
        r.setPadding(0, dp(11), 0, dp(11));
        r.setMinimumHeight(dp(50));
        TextView t = tv(title, 15, TEXT, false);
        t.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(t);
        if (value != null) {
            TextView v = tv(value, 13, SUBTEXT, false);
            v.setPadding(0, 0, dp(6), 0);
            r.addView(v);
        }
        r.addView(tv("›", 17, FAINT, false));
        r.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                rounded(Color.WHITE, 14, 0)));
        r.setClickable(true);
        r.setOnClickListener(v -> { haptic(v); click.onClick(v); });
        return r;
    }

    LinearLayout switchRow(String title, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout r = hRow();
        r.setPadding(0, dp(6), 0, dp(6));
        r.setMinimumHeight(dp(50));
        TextView t = tv(title, 15, TEXT, false);
        t.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(t);
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setShowText(false);
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Color.argb(190, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)), Color.argb(70, 255, 255, 255)}));
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setOnCheckedChangeListener(listener);
        r.addView(sw);
        r.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return r;
    }

    // ================= 生命周期 =================
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 默认真液态玻璃，但要干净好看：旧默认（92/88/34）太透、光斑糊文字，
        // 一次性切到干净液态默认（78/45/52）；用户自己调过的值不覆盖。
        if (prefs().getInt("liquidStyleVersion", 0) < 4) {
            // 上一版太亮、光玻璃不液态：切到暗色凝胶液态默认（降亮度、
            // 边缘折射/厚度感）。只覆盖旧默认值，自己调过的不动；壁纸/主题不碰。
            boolean oldDefault = !prefs().contains("liquid")
                    || (prefs().getInt("liquid", 0) == 92
                        && prefs().getInt("specular", 0) == 88
                        && prefs().getInt("glass", 0) == 34)
                    || (prefs().getInt("liquid", 0) == 78
                        && prefs().getInt("specular", 0) == 45
                        && prefs().getInt("glass", 0) == 52)
                    || (prefs().getInt("liquid", 0) == 95
                        && prefs().getInt("specular", 0) == 85
                        && prefs().getInt("glass", 0) == 26);
            SharedPreferences.Editor e = prefs().edit()
                    .putInt("liquidStyleVersion", 4);
            if (oldDefault) {
                e.putInt("liquid", 88).putInt("specular", 55)
                        .putInt("glass", 44).putInt("bgBlur", 18);
                if (!prefs().contains("bgDim")
                        || prefs().getInt("bgDim", 0) == 30
                        || prefs().getInt("bgDim", 0) == 10) {
                    e.putInt("bgDim", 22);
                }
            }
            e.apply();
        }
        ACCENT = prefs().getInt("accentColor", 0xFF2DD4BF);
        applyThemePalette();
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        FrameLayout root = new FrameLayout(this);
        rootBox = root;
        bgBox = new FrameLayout(this);
        root.addView(bgBox, matchParent());
        contentBox = new FrameLayout(this);
        root.addView(contentBox, matchParent());
        navBox = new LinearLayout(this);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.gravity = Gravity.BOTTOM;
        navLp.setMargins(dp(16), 0, dp(16), dp(14));
        navBox.setLayoutParams(navLp);
        root.addView(navBox);
        // 刘海/手势条适配（target 35 边到边）
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            contentBox.setPadding(0, insets.getSystemWindowInsetTop(), 0, 0);
            FrameLayout.LayoutParams p =
                    (FrameLayout.LayoutParams) navBox.getLayoutParams();
            p.bottomMargin = insets.getSystemWindowInsetBottom() + dp(14);
            navBox.setLayoutParams(p);
            return insets;
        });
        setContentView(root);
        rebuildBackground();
        showPage(0);
        IntentFilter filter = new IntentFilter(Core.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }
        Core.scheduleAutoUpdate(this);
        new Thread(this::publishDynamicShortcuts, "daxiong-shortcuts").start();
        handleIntent(getIntent());
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyThemePalette();
        rebuildBackground();
        showPage(tab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String url = Core.deepLinkUrl(intent);
        if (url != null) {
            confirmSheet("导入订阅？", url, "导入", BTN_PRIMARY,
                    () -> doImportUrl(url));
            return;
        }
        String shortcut = intent.getStringExtra("shortcut");
        if (shortcut == null && "com.anthony.daxiong.SHORTCUT_TOGGLE".equals(intent.getAction()))
            shortcut = "toggle";
        if (shortcut == null && "com.anthony.daxiong.SHORTCUT_PANEL".equals(intent.getAction()))
            shortcut = "panel";
        if (shortcut == null && "com.anthony.daxiong.SHORTCUT_OPEN".equals(intent.getAction()))
            shortcut = "open";
        if ("open".equals(shortcut)) { intent.removeExtra("shortcut"); return; }
        if ("panel".equals(shortcut)) {
            intent.removeExtra("shortcut");
            handler.post(() -> showPage(15));
            return;
        }
        if ("toggle".equals(shortcut) || "start".equals(shortcut)
                || "stop".equals(shortcut)) {
            intent.removeExtra("shortcut");
            final String sc = shortcut;
            handler.postDelayed(() -> {
                boolean on = Core.isRunning(this) || Core.isStarting(this);
                if ("stop".equals(sc) && on) toggleVpn();
                else if ("start".equals(sc) && !on) toggleVpn();
                else if ("toggle".equals(sc)) toggleVpn();
            }, 400);
            return;
        }
        if (intent.getBooleanExtra("autostart", false)) {
            intent.removeExtra("autostart");
            handler.postDelayed(() -> {
                if (!Core.isRunning(this) && !Core.isStarting(this)) toggleVpn();
            }, 400);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (firstResume) firstResume = false;
        else showPage(tab);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(ticker); // 退后台停刷新，不费电
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    // ================= 背景 =================
    // 预设值与旧版一致（0深蓝 1紫夜 2青柠 3落日 4纯黑），只调整展示顺序。
    static final int[][] PRESETS = {
            {0xFF0B1B33, 0xFF071224, 0xFF2563EB}, // 0 深蓝
            {0xFF1B0F38, 0xFF0D0824, 0xFF7C3AED}, // 1 紫夜
            {0xFF06231A, 0xFF04150F, 0xFF65A30D}, // 2 青柠
            {0xFF2A1020, 0xFF160A18, 0xFFEA580C}, // 3 落日
            {0xFF05070C, 0xFF0B0F16, 0xFF475569}, // 4 纯黑
    };

    void rebuildBackground() {
        bgBox.removeAllViews();
        bgImage = null;
        bgPresetView = null;
        String bg = prefs().getString("bgPreset", "0");
        File custom = new File(getFilesDir(), "background.img");
        Bitmap bmp = "custom".equals(bg) && custom.exists()
                ? decodeDownsampled(custom) : null;
        if (bmp != null) {
            bgImage = new ImageView(this);
            bgImage.setImageBitmap(bmp);
            bgImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bgBox.addView(bgImage, matchParent());
            applyWallpaperTransform();
            applyBlur();
        } else {
            int idx = 0;
            try { idx = Integer.parseInt(bg); } catch (Exception ignored) {}
            if (idx < 0 || idx >= PRESETS.length) idx = 0;
            bgPresetView = new BgView(this, idx);
            bgBox.addView(bgPresetView, matchParent());
            applyBlur();
        }
        dimView = new View(this);
        updateDim();
        bgBox.addView(dimView, matchParent());
    }

    void updateDim() {
        if (dimView == null) return;
        int dim = prefs().getInt("bgDim", 22);
        dimView.setBackgroundColor(LIGHT
                ? Color.argb(dim * 255 / 100, 246, 249, 252)
                : Color.argb(dim * 255 / 100, 3, 6, 12));
    }

    /** 自定义壁纸缩放/位移（裁剪适配），滑杆实时生效。 */
    void applyWallpaperTransform() {
        if (bgImage == null) return;
        float scale = 1f + prefs().getInt("bgScale", 0) / 100f;
        bgImage.setScaleX(scale);
        bgImage.setScaleY(scale);
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        bgImage.setTranslationX(prefs().getInt("bgOffX", 0) * w / 200f);
        bgImage.setTranslationY(prefs().getInt("bgOffY", 0) * h / 200f);
    }

    void applyBlur() {
        View target = bgImage != null ? bgImage : bgPresetView;
        if (target == null || Build.VERSION.SDK_INT < 31) return;
        int blur = prefs().getInt("bgBlur", 18);
        if (blur > 0) {
            // 真液态要透视：液态强度越高，背景模糊自动越轻（毛玻璃才重模糊）
            float r = blur * 0.7f * (1f - liquidVal() / 100f * 0.45f);
            target.setRenderEffect(
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
        } else {
            target.setRenderEffect(null);
        }
    }

    private Bitmap decodeDownsampled(File f) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            int target = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= target
                    || bounds.outHeight / (sample * 2) >= target) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Exception e) {
            return null;
        }
    }

    /** 近黑纵向渐变 + 顶部一层极淡色晕，没有廉价光晕色块。 */
    static class BgView extends View {
        private final int[] colors;
        BgView(Context c, int preset) {
            super(c);
            int[][] light = {
                    {0xFFDCE9F7, 0xFFF2F6FB, 0xFF7FB2E5},
                    {0xFFE7DFF5, 0xFFF6F2FC, 0xFFB79CE8},
                    {0xFFDDF0DF, 0xFFF3FAF0, 0xFF8FCB7A},
                    {0xFFF7E3D3, 0xFFFCF4EC, 0xFFF0A868},
                    {0xFFF4F5F7, 0xFFFFFFFF, 0xFFB9C2CE},
            };
            colors = LIGHT ? light[preset] : PRESETS[preset];
        }
        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0, 0, 0, h, colors[0], colors[1],
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            int tint = colors[2];
            // 彩色光晕层：玻璃要透出色彩才液态，光晕必须够亮够多，
            // 分布在上/中/下，让每张卡背后都有色彩透视
            int a1 = LIGHT ? 42 : 54;
            p.setShader(new RadialGradient(w * 0.12f, -h * 0.04f, w * 1.0f,
                    Color.argb(a1, Color.red(tint), Color.green(tint), Color.blue(tint)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.95f, h * 0.20f, w * 0.78f,
                    Color.argb(LIGHT ? 36 : 46, Color.red(ACCENT),
                            Color.green(ACCENT), Color.blue(ACCENT)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.02f, h * 0.52f, w * 0.82f,
                    Color.argb(LIGHT ? 28 : 36, 139, 92, 246),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.92f, h * 0.74f, w * 0.80f,
                    Color.argb(LIGHT ? 26 : 32, 14, 165, 233),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w * 0.30f, h * 1.04f, w * 0.90f,
                    Color.argb(LIGHT ? 22 : 26, 236, 72, 153),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(new LinearGradient(0, h * 0.62f, 0, h,
                    Color.TRANSPARENT,
                    LIGHT ? Color.argb(50, 255, 255, 255) : Color.argb(80, 0, 0, 0),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
        }
    }

    // ================= 电源键 =================
    /** 大圆形玻璃电源键：未连灰、连接中琥珀呼吸、已连青绿发光。 */
    class PowerView extends View {
        PowerView(Context c) { super(c); setContentDescription("连接开关"); }
        @Override protected void onDraw(Canvas canvas) {
            boolean starting = Core.isStarting(getContext());
            boolean running = !starting && Core.isRunning(getContext());
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - dp(8);
            long now = System.currentTimeMillis();
            double phase = (now % 1600) / 1600.0;
            float breath = (float) (0.5 + 0.5 * Math.sin(phase * Math.PI * 2));
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // 柔和光晕（仅连接中/已连）
            if (running || starting) {
                int base = running ? ACCENT : AMBER;
                int alpha = running ? 54 : (int) (26 + 30 * breath);
                int glow = Color.argb(alpha, Color.red(base), Color.green(base),
                        Color.blue(base));
                p.setShader(new RadialGradient(cx, cy, r * 1.18f, glow,
                        Color.TRANSPARENT, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r * 1.18f, p);
                p.setShader(null);
            }
            // 连接中：向外扩散的呼吸环
            if (starting) {
                float ringR = r * (0.90f + 0.10f * (float) phase);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1.5f));
                p.setColor(Color.argb((int) (150 * (1 - phase)),
                        Color.red(AMBER), Color.green(AMBER), Color.blue(AMBER)));
                canvas.drawCircle(cx, cy, ringR, p);
                p.setStyle(Paint.Style.FILL);
            }
            // 液态玻璃圆盘（半透明，背景透出；连接中轻微呼吸缩放）
            float discR = r * 0.88f * (starting ? 1f + 0.018f * breath : 1f);
            // 液态玻璃球：左上透亮、右下主题色微染，背景光晕透出
            p.setShader(new RadialGradient(cx - discR * 0.42f, cy - discR * 0.48f,
                    discR * 1.9f,
                    new int[]{
                            running ? Color.argb(96, 150, 190, 215)
                                    : Color.argb(82, 96, 132, 172),
                            running ? Color.argb(64, Color.red(ACCENT) / 2,
                                            Color.green(ACCENT) / 2, Color.blue(ACCENT) / 2)
                                    : Color.argb(58, 30, 54, 88),
                            running ? Color.argb(92, Color.red(ACCENT) / 4,
                                            Color.green(ACCENT) / 4, Color.blue(ACCENT) / 4)
                                    : Color.argb(84, 10, 24, 46)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, discR, p);
            // 顶部镜面反光
            canvas.save();
            android.graphics.Path discClip = new android.graphics.Path();
            discClip.addCircle(cx, cy, discR, android.graphics.Path.Direction.CW);
            canvas.clipPath(discClip);
            p.setShader(new RadialGradient(cx - discR * 0.38f, cy - discR * 0.55f,
                    discR * 0.95f, Color.argb(
                            Math.min(64, 10 + liquidVal() * specularVal() / 110),
                            255, 255, 255),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, discR, p);
            // 底部折射微光
            p.setShader(new RadialGradient(cx + discR * 0.3f, cy + discR * 0.85f,
                    discR * 0.8f,
                    running ? Color.argb(42, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT))
                            : Color.argb(26, 120, 175, 230),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, discR, p);
            // 玻璃球镜面高光椭圆（左上）
            canvas.save();
            canvas.translate(cx - discR * 0.36f, cy - discR * 0.52f);
            canvas.rotate(-28);
            p.setShader(new RadialGradient(0, 0, discR * 0.42f,
                    Color.argb(72, 255, 255, 255), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            canvas.drawOval(new RectF(-discR * 0.42f, -discR * 0.20f,
                    discR * 0.42f, discR * 0.20f), p);
            canvas.restore();
            canvas.restore();
            p.setShader(null);
            // 渐变高光描边：左上亮、右下淡
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.6f));
            int edge = running ? ACCENT : starting ? AMBER : 0xFFFFFFFF;
            p.setShader(new LinearGradient(cx - discR, cy - discR,
                    cx + discR, cy + discR,
                    Color.argb(running || starting ? 210 : 130,
                            Color.red(edge), Color.green(edge), Color.blue(edge)),
                    Color.argb(28, Color.red(edge), Color.green(edge), Color.blue(edge)),
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, discR - dp(0.6f), p);
            p.setShader(null);
            // 内圈细高光
            p.setStrokeWidth(dp(0.8f));
            p.setColor(Color.argb(42, 220, 240, 255));
            canvas.drawCircle(cx, cy, discR - dp(3), p);
            // 电源符号
            p.setStrokeWidth(dp(4.5f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(running ? ACCENT : starting ? AMBER : 0xFFE2EAF4);
            if (running || starting) {
                int sc = running ? ACCENT : AMBER;
                p.setShadowLayer(dp(10), 0, 0,
                        Color.argb(190, Color.red(sc), Color.green(sc), Color.blue(sc)));
            }
            float pr = discR * 0.40f;
            canvas.drawArc(cx - pr, cy - pr + dp(5), cx + pr, cy + pr + dp(5),
                    -55, 290, false, p);
            canvas.drawLine(cx, cy - pr - dp(3), cx, cy + dp(2), p);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.FILL);

            if (starting && resumed && isAttachedToWindow()) {
                postInvalidateDelayed(16);
            }
        }
    }

    // ================= 导航与页眉 =================
    void showPage(int newTab) {
        int scrollY = (scrollView != null && tab == newTab) ? scrollView.getScrollY() : 0;
        tab = newTab;
        contentBox.removeAllViews();
        powerView = null;
        statusView = statusDot = durationView = null;
        downSpeedView = upSpeedView = totalView = exitIpView = null;
        exitIpLabelView = panelExitIpView = null;
        lanIpView = connCountHomeView = memView = null;
        nodeListBox = null; testAllBtn = sortBtn = autoCheckView = null; autoCard = null;
        connListBox = null; connCountView = null;
        chartView = null;
        panelSpeedView = panelTotalView = panelConnView = panelRuleView = null;
        appListBox = null;
        delayViews.clear();

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, dp(14), 0, dp(152));
        scrollView.addView(page);
        contentBox.addView(scrollView, matchParent());
        switch (tab) {
            case 0: buildHome(page); break;
            case 1: buildNodes(page); break;
            case 2: buildProfiles(page); break;
            case 3: buildConnections(page); break;
            case 4: buildSettings(page); break;
            case 10: buildLogs(page); break;
            case 11: buildPerApp(page); break;
            case 12: buildAbout(page); break;
            case 13: buildAppearance(page); break;
            case 14: buildGroups(page); break;
            case 15: buildPanel(page); break;
            case 16: buildCustomRules(page); break;
            case 17: buildChain(page); break;
            case 18: buildBackup(page); break;
            case 19: buildConfigEdit(page); break;
            case 20: buildRequests(page); break;
            case 21: buildResources(page); break;
            case 22: buildOverride(page); break;
            case 23: buildDisclaimer(page); break;
        }
        buildNav();
        if (scrollY > 0) {
            final ScrollView sv = scrollView;
            sv.post(() -> sv.scrollTo(0, scrollY));
        }
    }

    private void buildNav() {
        navBox.removeAllViews();
        navBox.setOrientation(LinearLayout.HORIZONTAL);
        navBox.setBackground(new GlassDrawable(dp(32), false, 215));
        navBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        navBox.setElevation(dp(12));
        // 四档结构：仪表盘 / 代理 / 配置 / 工具
        String[] names = {"仪表盘", "代理", "配置", "工具"};
        int[] tabs = {0, 1, 2, 4};
        for (int i = 0; i < 4; i++) {
            final int idx = tabs[i];
            boolean sel = tab == idx
                    || (idx == 1 && tab == 14)
                    || (idx == 2 && (tab == 18 || tab == 19))
                    || (idx == 4 && tab != 0 && tab != 1 && tab != 2
                            && tab != 14 && tab != 18 && tab != 19);
            TextView item = tv(names[i], 13.5f, sel ? ACCENT : SUBTEXT, sel);
            item.setGravity(Gravity.CENTER);
            item.setLetterSpacing(0.04f);
            item.setPadding(0, dp(11), 0, dp(11));
            if (sel) {
                item.setBackground(new GlassDrawable(dp(25), true, 175));
            }
            item.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            item.setClickable(true);
            liquidPress(item);
            item.setOnClickListener(v -> { haptic(v); if (tab != idx) showPage(idx); });
            navBox.addView(item);
        }
    }

    void header(LinearLayout page, String title) {
        TextView h = tv(title, 28, TEXT, true);
        h.setLetterSpacing(0.02f);
        h.setPadding(dp(22), dp(20), dp(22), dp(10));
        page.addView(h);
    }

    void subHeader(LinearLayout page, String title, int backTab) {
        TextView back = tv("‹  返回", 14, SUBTEXT, false);
        back.setPadding(dp(24), dp(12), dp(24), dp(0));
        back.setClickable(true);
        back.setOnClickListener(v -> { haptic(v); showPage(backTab); });
        page.addView(back);
        header(page, title);
    }

    // ================= 首页 =================
    private void buildHome(LinearLayout page) {
        JSONObject prof = Core.activeProfile(this);
        // 顶栏：大雄 + 当前配置（点去配置页）
        LinearLayout top = hRow();
        top.setPadding(dp(22), dp(18), dp(16), dp(2));
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brandCol = new LinearLayout(this);
        brandCol.setOrientation(LinearLayout.VERTICAL);
        brandCol.setPadding(0, 0, dp(8), 0);
        brandCol.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView logo = ellipsize(tv(displayName(), 26, TEXT, true));
        logo.setLetterSpacing(0.04f);
        brandCol.addView(logo);
        brandCol.setClickable(true);
        brandCol.setOnClickListener(v -> { haptic(v); editBrandSheet(); });
        top.addView(brandCol);
        if (prof != null) {
            TextView chip = ellipsize(tv(prof.optString("name"), 12, SUBTEXT, false));
            chip.setMaxWidth(dp(104));
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(ripple(glassBg(20, false), glassBg(20, false)));
            chip.setClickable(true);
            chip.setOnClickListener(v -> { haptic(v); showPage(2); });
            top.addView(chip);
        }
        page.addView(top);

        if (prof == null) {
            LinearLayout guide = card();
            guide.addView(tv("还没有配置", 16, TEXT, true));
            TextView go = btn("导入订阅", BTN_PRIMARY, v -> showPage(2));
            go.setLayoutParams(fullLp(14));
            guide.addView(go);
            page.addView(guide);
        }

        // 状态 + 电源键 + 时长
        LinearLayout statusRow = hRow();
        statusRow.setGravity(Gravity.CENTER);
        statusRow.setPadding(0, dp(18), 0, dp(2));
        statusDot = tv("●", 9, FAINT, false);
        statusDot.setPadding(0, 0, dp(7), 0);
        statusRow.addView(statusDot);
        statusView = tv("未连接", 15, SUBTEXT, true);
        statusRow.addView(statusView);
        page.addView(statusRow);

        powerView = new PowerView(this);
        LinearLayout.LayoutParams plp = lp(dp(198), dp(198), 0);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.setMargins(0, dp(8), 0, dp(4));
        powerView.setLayoutParams(plp);
        powerView.setClickable(true);
        powerView.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            toggleVpn();
        });
        page.addView(powerView);

        durationView = tv("", 13, FAINT, false);
        durationView.setGravity(Gravity.CENTER);
        durationView.setMinHeight(dp(18));
        page.addView(durationView);

        String lastError = prefs().getString("lastError", "");
        if (!Core.isRunning(this) && !Core.isStarting(this) && !lastError.isEmpty()) {
            TextView err = tv(lastError, 13, RED, false);
            err.setGravity(Gravity.CENTER);
            err.setPadding(dp(28), dp(8), dp(28), dp(2));
            page.addView(err);
        }

        // 当前节点 + 模式
        LinearLayout nodeCard = card();
        LinearLayout nodeRow = hRow();
        LinearLayout nodeLeft = new LinearLayout(this);
        nodeLeft.setOrientation(LinearLayout.VERTICAL);
        nodeLeft.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nodeLeft.addView(tv("当前节点", 12, FAINT, true));
        String node = prefs().getString("node", "");
        TextView nodeName = ellipsize(tv(node.isEmpty() ? "未选节点" : flagName(node),
                17, TEXT, true));
        nodeName.setPadding(0, dp(5), dp(8), 0);
        nodeLeft.addView(nodeName);
        nodeRow.addView(nodeLeft);
        nodeRow.addView(tv("›", 19, FAINT, false));
        nodeRow.setClickable(true);
        nodeRow.setOnClickListener(v -> { haptic(v); showPage(1); });
        nodeCard.addView(nodeRow);
        nodeCard.addView(divider(14));
        String[] modes = {"规则", "全局", "直连"};
        String[] modeKeys = {"rule", "global", "direct"};
        int sel = 0;
        for (int i = 0; i < 3; i++) {
            if (modeKeys[i].equals(prefs().getString("mode", "rule"))) sel = i;
        }
        String[] modeHints = {"国内直连 · 国外走节点", "全部走节点", "全部直连"};
        TextView modeHint = tv(modeHints[sel], 12, FAINT, false);
        modeHint.setGravity(Gravity.CENTER);
        modeHint.setPadding(0, dp(9), 0, 0);
        nodeCard.addView(segmented(modes, sel, idx -> {
            modeHint.setText(modeHints[idx]);
            toast(modes[idx] + "模式 · " + modeHints[idx]);
            new Thread(() -> {
                Core.setMode(this, modeKeys[idx]);
                handler.postDelayed(this::maybeQueryExitIp, 800);
            }).start();
        }));
        nodeCard.addView(modeHint);
        page.addView(nodeCard);

        // 速度 + 总量
        LinearLayout trafficCard = card();
        LinearLayout speedRow = hRow();
        speedRow.addView(speedColumn("↓ 下载", true));
        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.argb(22, 255, 255, 255));
        vDiv.setLayoutParams(lp(dp(1), dp(44), 0));
        speedRow.addView(vDiv);
        speedRow.addView(speedColumn("↑ 上传", false));
        trafficCard.addView(speedRow);
        trafficCard.addView(divider(14));
        totalView = tv("本次  ↓ — · ↑ —", 13, SUBTEXT, false);
        totalView.setGravity(Gravity.CENTER);
        trafficCard.addView(totalView);
        page.addView(trafficCard);

        // 内网 IP + 出口 IP（FlClash 仪表盘式信息卡）
        LinearLayout ipRow = hRow();
        LinearLayout lanCard = infoCard("内网 IP", lanIpText());
        lanIpView = (TextView) lanCard.getTag();
        lanCard.setLayoutParams(toolLp(true));
        lanCard.setClickable(true);
        lanCard.setOnClickListener(v -> {
            haptic(v); lanIpAt = 0; updateHomeDynamic();
            copyText("lan", lanIpCache); toast("已复制内网 IP");
        });
        ipRow.addView(lanCard);
        LinearLayout ipCard = infoCard(exitIpLabel(), exitIpText);
        exitIpView = (TextView) ipCard.getTag();
        exitIpLabelView = (TextView) ipCard.getChildAt(0);
        ipCard.setLayoutParams(toolLp(false));
        ipCard.setClickable(true);
        ipCard.setOnClickListener(v -> { haptic(v); queryExitIp(true); });
        ipRow.addView(ipCard);
        page.addView(ipRow);
        renderExitIp();
        maybeQueryExitIp();

        // 本地代理 + 连接数
        LinearLayout toolRow = hRow();
        LinearLayout proxyCard = infoCard("本地代理", "127.0.0.1:" + Core.MIXED_PORT);
        proxyCard.setLayoutParams(toolLp(true));
        proxyCard.setClickable(true);
        proxyCard.setOnClickListener(v -> {
            haptic(v);
            copyText("proxy", "127.0.0.1:" + Core.MIXED_PORT);
            toast("已复制");
        });
        toolRow.addView(proxyCard);
        LinearLayout connCard = infoCard("连接数", "—");
        connCountHomeView = (TextView) connCard.getTag();
        connCard.setLayoutParams(toolLp(false));
        connCard.setClickable(true);
        connCard.setOnClickListener(v -> { haptic(v); showPage(3); });
        toolRow.addView(connCard);
        page.addView(toolRow);

        // 订阅用量（剩余 / 到期）
        if (prof != null && prof.optLong("subTotal", -1) > 0) {
            long totalSub = prof.optLong("subTotal");
            long usedSub = Math.max(0, prof.optLong("subUpload"))
                    + Math.max(0, prof.optLong("subDownload"));
            LinearLayout subCard = card();
            LinearLayout subHead = hRow();
            TextView subTitle = tv("订阅剩余", 12, FAINT, true);
            subTitle.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            subHead.addView(subTitle);
            long expire = prof.optLong("subExpire", -1);
            if (expire > 0) {
                long days = Math.max(0,
                        (expire * 1000 - System.currentTimeMillis()) / 86400000L);
                subHead.addView(tv("到期 " + new SimpleDateFormat("yyyy-MM-dd",
                        Locale.CHINA).format(new Date(expire * 1000))
                        + " · 剩 " + days + " 天", 12, SUBTEXT, false));
            }
            subCard.addView(subHead);
            TextView subVal = tv(Core.fmtBytes(Math.max(0, totalSub - usedSub))
                    + "  /  " + Core.fmtBytes(totalSub), 17, TEXT, true);
            subVal.setPadding(0, dp(6), 0, 0);
            subCard.addView(subVal);
            ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress((int) Math.min(1000, usedSub * 1000 / totalSub));
            bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
            bar.setProgressBackgroundTintList(
                    ColorStateList.valueOf(Color.argb(40, 255, 255, 255)));
            LinearLayout.LayoutParams barLp = fullLp(9);
            barLp.height = dp(5);
            bar.setLayoutParams(barLp);
            subCard.addView(bar);
            page.addView(subCard);
        }

        // 信息一览：节点 / 策略组 / 规则 / 核心 / 内存 / 配置更新
        String yaml = Core.activeYaml(this);
        int nodeCount = 0, groupCount = 0, ruleCount = Core.customRules(this).size();
        if (yaml != null) {
            try { nodeCount = Core.parseNodes(yaml).size(); } catch (Exception ignored) {}
            try { groupCount = Core.parseGroups(yaml).size(); } catch (Exception ignored) {}
            boolean inRules = false;
            for (String line : yaml.split("\n")) {
                String t = line.trim();
                if (t.startsWith("rules:")) { inRules = true; continue; }
                if (inRules) {
                    if (t.startsWith("- ")) ruleCount++;
                    else if (!t.isEmpty() && !line.startsWith(" ")
                            && !line.startsWith("\t")) break;
                }
            }
        }
        LinearLayout info = card();
        info.addView(tv("一览", 12, FAINT, true));
        info.addView(infoGridRow("节点", nodeCount > 0 ? nodeCount + " 个" : "—",
                "策略组", groupCount > 0 ? groupCount + " 个" : "—"));
        info.addView(infoGridRow("规则", ruleCount > 0 ? ruleCount + " 条" : "—",
                "核心", Core.CORE_VERSION));
        LinearLayout memRow = infoGridRow("内存", memText(),
                "配置更新", prof != null && prof.optLong("updated") > 0
                        ? new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                                .format(new Date(prof.optLong("updated"))) : "—");
        memView = (TextView) memRow.getTag();
        info.addView(memRow);
        LinearLayout panelEntry = hRow();
        panelEntry.setPadding(0, dp(12), 0, 0);
        TextView panelBtn = btn("在线面板 ›", BTN_GHOST, v -> showPage(15));
        panelBtn.setLayoutParams(rowLp());
        panelEntry.addView(panelBtn);
        TextView connBtn = btn("连接列表 ›", BTN_GHOST, v -> showPage(3));
        connBtn.setLayoutParams(rowLp());
        panelEntry.addView(connBtn);
        info.addView(panelEntry);
        page.addView(info);

        updateHomeDynamic();
    }


    // ================= 自定义名称 / Logo =================
    String displayName() {
        String n = prefs().getString("customName", "").trim();
        return n.isEmpty() ? "大雄" : n;
    }

    File logoFile() { return new File(getFilesDir(), "logo.img"); }

    Bitmap customLogoBitmap() {
        File f = logoFile();
        if (!f.exists() || f.length() == 0) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Exception e) { return null; }
    }

    /** 精致默认熊爪：深色圆角底 + 主题色渐变爪印 + 高光描边。 */
    class PawDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            float radius = w * 0.30f;
            RectF r = new RectF(b.left + 0.5f, b.top + 0.5f,
                    b.right - 0.5f, b.bottom - 0.5f);
            Path clip = new Path();
            clip.addRoundRect(r, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    LIGHT ? 0xFF16233A : 0xFF0B1626,
                    LIGHT ? 0xFF0A1220 : 0xFF050A14, Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            int ar = Color.red(ACCENT), ag = Color.green(ACCENT),
                    ab = Color.blue(ACCENT);
            paint.setShader(new RadialGradient(b.left + w * 0.30f,
                    b.top + h * 0.18f, w * 0.85f,
                    Color.argb(90, ar, ag, ab), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            paint.setShader(null);
            // 爪印：主掌垫 + 四趾，主题色到天蓝渐变
            paint.setShader(new LinearGradient(b.left, b.top + h * 0.15f,
                    b.right, b.bottom,
                    ACCENT, 0xFF38BDF8, Shader.TileMode.CLAMP));
            float cx = b.left + w / 2f, cy = b.top + h / 2f;
            canvas.save();
            canvas.translate(cx, cy + h * 0.13f);
            canvas.rotate(-6);
            canvas.drawOval(new RectF(-w * 0.21f, -h * 0.15f,
                    w * 0.21f, h * 0.19f), paint);
            canvas.restore();
            float[][] toes = {
                    {-0.30f, -0.10f, -24}, {-0.11f, -0.24f, -8},
                    {0.11f, -0.24f, 8}, {0.30f, -0.10f, 24}};
            for (float[] t : toes) {
                canvas.save();
                canvas.translate(cx + w * t[0], cy + h * t[1]);
                canvas.rotate(t[2]);
                canvas.drawOval(new RectF(-w * 0.075f, -h * 0.115f,
                        w * 0.075f, h * 0.115f), paint);
                canvas.restore();
            }
            paint.setShader(null);
            // 顶部镜面反光
            paint.setShader(new LinearGradient(0, b.top, 0, b.top + h * 0.55f,
                    Color.argb(52, 255, 255, 255), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            paint.setShader(null);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, w * 0.022f));
            paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    Color.argb(190, ar, ag, ab),
                    Color.argb(50, ar, ag, ab), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, radius, radius, paint);
            paint.setShader(null);
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Logo 图：自定义图片优先，否则精致默认熊爪。 */
    ImageView logoView(int sizePx) {
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(lp(sizePx, sizePx, 0));
        Bitmap bmp = customLogoBitmap();
        if (bmp != null) {
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(),
                            v.getWidth() * 0.30f);
                }
            });
        } else {
            iv.setImageDrawable(new PawDrawable());
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
        }
        iv.setElevation(dp(5));
        return iv;
    }

    /** 点仪表盘标题/Logo：编辑显示名称、换 Logo、恢复默认。 */
    void editBrandSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout preview = hRow();
        preview.setGravity(Gravity.CENTER_VERTICAL);
        preview.addView(logoView(dp(56)));
        TextView cur = tv(displayName(), 20, TEXT, true);
        cur.setPadding(dp(13), 0, 0, 0);
        preview.addView(cur);
        box.addView(preview);
        EditText nameInput = input("显示名称", false);
        nameInput.setText(displayName());
        nameInput.setSelection(nameInput.getText().length());
        LinearLayout.LayoutParams inputLp = fullLp(16);
        nameInput.setLayoutParams(inputLp);
        box.addView(nameInput);
        final Dialog[] holder = new Dialog[1];
        LinearLayout btnRow = hRow();
        btnRow.setPadding(0, dp(14), 0, 0);
        TextView pick = btn("换 Logo", BTN_GHOST, v -> {
            if (holder[0] != null) holder[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_LOGO);
        });
        pick.setLayoutParams(rowLp());
        btnRow.addView(pick);
        TextView reset = btn("恢复默认", BTN_GHOST, v -> {
            if (holder[0] != null) holder[0].dismiss();
            prefs().edit().remove("customName").apply();
            File f = logoFile();
            if (f.exists()) f.delete();
            toast("已恢复默认");
            showPage(tab);
        });
        reset.setLayoutParams(rowLp());
        btnRow.addView(reset);
        box.addView(btnRow);
        holder[0] = sheet("自定义名称与 Logo", box, "保存", BTN_PRIMARY, () -> {
            String n = nameInput.getText().toString().trim();
            if (n.length() > 16) n = n.substring(0, 16);
            if (n.isEmpty() || "大雄".equals(n)) {
                prefs().edit().remove("customName").apply();
            } else {
                prefs().edit().putString("customName", n).apply();
            }
            toast("已保存");
            showPage(tab);
        });
    }

    // ================= 仪表盘信息卡 =================
    LinearLayout.LayoutParams toolLp(boolean left) {
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(left ? dp(16) : dp(5), dp(6), left ? dp(5) : dp(16), dp(6));
        return p;
    }

    /** 信息小卡：标签 + 值，值控件存 tag 方便动态刷新。 */
    LinearLayout infoCard(String label, String value) {
        LinearLayout c = card();
        c.setPadding(dp(14), dp(14), dp(12), dp(14));
        TextView lab = tv(label, 11.5f, FAINT, true);
        lab.setLetterSpacing(0.08f);
        c.addView(lab);
        TextView val = ellipsize(tv(value, 14.5f, TEXT, true));
        val.setPadding(0, dp(6), 0, 0);
        c.addView(val);
        c.setTag(val);
        return c;
    }

    /** 一览网格一行两格，第一格值控件存 tag。 */
    LinearLayout infoGridRow(String l1, String v1, String l2, String v2) {
        LinearLayout row = hRow();
        row.setPadding(0, dp(13), 0, 0);
        LinearLayout c1 = new LinearLayout(this);
        c1.setOrientation(LinearLayout.VERTICAL);
        c1.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c1.addView(tv(l1, 12, FAINT, false));
        TextView val1 = ellipsize(tv(v1, 14, TEXT, true));
        val1.setPadding(0, dp(3), dp(8), 0);
        c1.addView(val1);
        row.addView(c1);
        LinearLayout c2 = new LinearLayout(this);
        c2.setOrientation(LinearLayout.VERTICAL);
        c2.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c2.addView(tv(l2, 12, FAINT, false));
        TextView val2 = ellipsize(tv(v2, 14, TEXT, true));
        val2.setPadding(0, dp(3), 0, 0);
        c2.addView(val2);
        row.addView(c2);
        row.setTag(val1);
        return row;
    }

    String memText() {
        try {
            android.os.Debug.MemoryInfo mi = new android.os.Debug.MemoryInfo();
            android.os.Debug.getMemoryInfo(mi);
            return Core.fmtBytes((long) mi.getTotalPss() * 1024L);
        } catch (Exception e) { return "—"; }
    }

    /** 内网 IP：优先 WiFi，其次移动网络，排除 TUN 网段。 */
    String lanIpText() {
        long now = System.currentTimeMillis();
        if (now - lanIpAt < 5000) return lanIpCache;
        lanIpAt = now;
        String wifi = null, mobile = null, other = null;
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase();
                java.util.Enumeration<java.net.InetAddress> addrs =
                        ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (!(a instanceof java.net.Inet4Address) || a.isLoopbackAddress()) {
                        continue;
                    }
                    String ip = a.getHostAddress();
                    if (ip == null || ip.startsWith("172.19.") || ip.startsWith("169.254.")) {
                        continue;
                    }
                    if (name.startsWith("wlan")) wifi = ip;
                    else if (name.startsWith("rmnet") || name.startsWith("ccmni")
                            || name.startsWith("pdp")) mobile = ip;
                    else if (other == null && a.isSiteLocalAddress()) other = ip;
                }
            }
        } catch (Exception ignored) {}
        lanIpCache = wifi != null ? wifi : mobile != null ? mobile
                : other != null ? other : "—";
        return lanIpCache;
    }

    private LinearLayout speedColumn(String label, boolean down) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(tv(label, 12, FAINT, true));
        TextView val = ellipsize(tv("—", 20, TEXT, true));
        val.setPadding(dp(4), dp(6), dp(4), 0);
        col.addView(val);
        if (down) downSpeedView = val; else upSpeedView = val;
        return col;
    }

    String flagName(String name) {
        String flag = Core.flagFor(name);
        if (flag == null || flag.isEmpty()) return name;
        return flag.endsWith(" ") ? flag + name : flag + " " + name;
    }

    void copyText(String label, String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
    }

    /** 当前状态标识：结果只对这个状态有效，状态变了自动重查。 */
    private String exitIpStateKey() {
        if (!Core.isRunning(this)) return "off";
        return "on|" + prefs().getString("activeProfile", "")
                + "|" + prefs().getString("mode", "rule")
                + "|" + prefs().getString("node", "")
                + "|" + prefs().getLong("startedAt", 0);
    }

    /** 标注清楚查的是什么：连接时节点出口，未连接时本机公网。 */
    private String exitIpLabel() {
        if (!Core.isRunning(this)) return "公网 IP · 本机";
        return "direct".equals(prefs().getString("mode", "rule"))
                ? "出口 IP · 直连" : "出口 IP · 节点";
    }

    private static boolean isIpText(String t) {
        // 只认 IPv4：旧版留下的 IPv6 结果作废，自动重查
        return t != null && t.matches("\\d+\\.\\d+\\.\\d+\\.\\d+");
    }

    private void renderExitIp() {
        if (exitIpLabelView != null) exitIpLabelView.setText(exitIpLabel());
        if (exitIpView != null) {
            exitIpView.setText(exitIpText.contains(":") ? "查询中…" : exitIpText);
        }
        if (panelExitIpView != null) {
            panelExitIpView.setText(exitIpLabel() + "  "
                    + (exitIpText.contains(":") ? "查询中…" : exitIpText));
        }
    }

    /** 状态变了 / 结果过期（30 分钟）/ 还没查过时自动查；不频繁刷，免得 IP 来回变。 */
    private void maybeQueryExitIp() {
        if (Core.isStarting(this)) return; // 等连接结果广播后再查，免得标错
        boolean stale = !exitIpStateKey().equals(exitIpKey)
                || exitIpAt == 0
                || System.currentTimeMillis() - exitIpAt > 30 * 60 * 1000;
        if (stale) queryExitIp(false);
        else renderExitIp();
    }

    /**
     * 查出口/公网 IP：连接时经本地代理查节点出口，未连接直连查本机公网。
     * 后台线程多接口轮换（Core.queryPublicIp），不卡界面；查不到显示
     * 可点的「点击重试」。仪表盘与在线面板共用同一份结果。
     */
    private void queryExitIp(boolean force) {
        if (exitIpQuerying && !force) return;
        if (Core.isStarting(this)) {
            exitIpText = "查询中…";
            renderExitIp();
            handler.postDelayed(this::maybeQueryExitIp, 2000);
            return;
        }
        final boolean viaProxy = Core.isRunning(this);
        final String key = exitIpStateKey();
        final int seq = ++exitIpSeq;
        exitIpQuerying = true;
        if (!isIpText(exitIpText)) exitIpText = "查询中…"; // 有旧结果先留着，不闪
        renderExitIp();
        new Thread(() -> {
            String ip = Core.queryPublicIp(viaProxy);
            handler.post(() -> {
                if (seq != exitIpSeq) return; // 已有更新的查询，丢弃旧结果
                exitIpQuerying = false;
                if (viaProxy != Core.isRunning(this)) {
                    // 查询期间连接状态变了，结果作废，按新状态重查
                    exitIpKey = "";
                    maybeQueryExitIp();
                    return;
                }
                boolean sameState = key.equals(exitIpKey) && isIpText(exitIpText);
                exitIpKey = key;
                exitIpAt = System.currentTimeMillis();
                if (ip == null || ip.isEmpty()) {
                    if (!sameState) exitIpText = "点击重试"; // 查失败保留旧 IP
                } else if (!sameState || ip.equals(exitIpText) || force) {
                    exitIpText = ip;
                    exitIpPending = ""; exitIpPendingCount = 0;
                } else {
                    // 同一节点查出不同 IP（多出口/负载均衡）：连续两次
                    // 一致才换显示，单次不同先记着，不来回跳
                    if (ip.equals(exitIpPending)) exitIpPendingCount++;
                    else { exitIpPending = ip; exitIpPendingCount = 1; }
                    if (exitIpPendingCount >= 2) {
                        exitIpText = ip;
                        exitIpPending = ""; exitIpPendingCount = 0;
                    }
                }
                renderExitIp();
            });
        }, "daxiong-exitip").start();
    }

    private void updateHomeDynamic() {
        if (statusView == null) return;
        maybeQueryExitIp(); // 节点被自动切换等状态变化时跟上
        if (lanIpView != null) lanIpView.setText(lanIpText());
        if (memView != null && tick % 3 == 0) memView.setText(memText());
        if (connCountHomeView != null && tick % 3 == 0) {
            if (!Core.isRunning(this)) {
                connCountHomeView.setText("—");
            } else {
                new Thread(() -> {
                    int n = -1;
                    try { n = Core.connections(this).length(); } catch (Exception ignored) {}
                    final int count = n;
                    handler.post(() -> {
                        if (connCountHomeView != null && count >= 0) {
                            connCountHomeView.setText(count + " 条");
                        }
                    });
                }).start();
            }
        }
        boolean starting = Core.isStarting(this);
        boolean running = !starting && Core.isRunning(this);
        if (powerView != null) powerView.invalidate();
        statusView.setText(starting ? "连接中" : running ? "已连接" : "未连接");
        statusView.setTextColor(starting ? AMBER : running ? ACCENT : SUBTEXT);
        if (statusDot != null) {
            statusDot.setTextColor(starting ? AMBER : running ? ACCENT : FAINT);
        }
        if (running) {
            long[] t = Core.traffic();
            if (upSpeedView != null) upSpeedView.setText(Core.fmtSpeed(t[0]));
            if (downSpeedView != null) downSpeedView.setText(Core.fmtSpeed(t[1]));
            if (totalView != null) {
                totalView.setText("本次  ↓ " + Core.fmtBytes(t[3])
                        + " · ↑ " + Core.fmtBytes(t[2]));
            }
            long started = prefs().getLong("startedAt", 0);
            if (durationView != null && started > 0) {
                long sec = Math.max(0, (System.currentTimeMillis() - started) / 1000);
                durationView.setText(String.format(Locale.CHINA, "%02d:%02d:%02d",
                        sec / 3600, (sec % 3600) / 60, sec % 60));
            }
        } else {
            if (upSpeedView != null) upSpeedView.setText("—");
            if (downSpeedView != null) downSpeedView.setText("—");
            if (totalView != null) totalView.setText("本次  ↓ — · ↑ —");
            if (durationView != null) durationView.setText("");
        }
    }

    void toggleVpn() {
        if (Core.isRunning(this) || Core.isStarting(this)) {
            startService(new Intent(this, DaxiongVpnService.class)
                    .setAction(DaxiongVpnService.ACTION_STOP));
            return;
        }
        if (Core.activeProfile(this) == null) {
            toast("先导入订阅");
            showPage(2);
            return;
        }
        prefs().edit().remove("lastError").apply();
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) startActivityForResult(prepare, REQ_VPN);
        else startVpnService();
    }

    private void startVpnService() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIF);
        }
        startForegroundService(new Intent(this, DaxiongVpnService.class)
                .setAction(DaxiongVpnService.ACTION_START));
        if (tab == 0) updateHomeDynamic();
    }

    // ================= 节点页 =================
    private void buildNodes(LinearLayout page) {
        header(page, "代理");
        LinearLayout groupEntry = groupCard();
        groupEntry.addView(linkRow("策略组", null, v -> showPage(14)));
        page.addView(groupEntry);
        cachedYaml = Core.activeYaml(this);
        cachedNodes = cachedYaml == null ? null : Core.parseNodes(cachedYaml);
        if (cachedYaml == null) {
            LinearLayout c = card();
            c.addView(tv("还没有配置", 15, TEXT, true));
            TextView go = btn("导入订阅", BTN_PRIMARY, v -> showPage(2));
            go.setLayoutParams(fullLp(14));
            c.addView(go);
            page.addView(c);
            return;
        }
        LinearLayout tools = card();
        EditText search = input("搜索节点", false);
        search.setText(nodeQuery);
        search.setSelection(search.getText().length());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void afterTextChanged(Editable s) {
                nodeQuery = s.toString();
                rebuildNodeList();
            }
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });
        tools.addView(search);
        LinearLayout btnRow = hRow();
        btnRow.setPadding(0, dp(12), 0, 0);
        testAllBtn = btn(testingAll ? "测速中…" : "全部测速", BTN_PRIMARY,
                v -> testAllNodes());
        testAllBtn.setLayoutParams(rowLp());
        btnRow.addView(testAllBtn);
        sortBtn = btn(sortByDelay ? "延迟排序 ✓" : "延迟排序", BTN_GHOST, v -> {
            sortByDelay = !sortByDelay;
            sortBtn.setText(sortByDelay ? "延迟排序 ✓" : "延迟排序");
            rebuildNodeList();
        });
        sortBtn.setLayoutParams(rowLp());
        btnRow.addView(sortBtn);
        tools.addView(btnRow);
        page.addView(tools);

        if (cachedYaml.contains("自动选择")) {
            autoCard = card("自动选择".equals(prefs().getString("node", "")));
            autoCard.setOrientation(LinearLayout.HORIZONTAL);
            autoCard.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = tv("自动选择", 15, TEXT, true);
            name.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            autoCard.addView(name);
            autoCheckView = tv("✓", 16, ACCENT, true);
            autoCheckView.setVisibility(
                    "自动选择".equals(prefs().getString("node", ""))
                            ? View.VISIBLE : View.INVISIBLE);
            autoCard.addView(autoCheckView);
            autoCard.setClickable(true);
            autoCard.setOnClickListener(v -> { haptic(v); selectNode("自动选择"); });
            page.addView(autoCard);
        }
        nodeListBox = new LinearLayout(this);
        nodeListBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(nodeListBox);
        rebuildNodeList();
    }

    private void selectNode(String name) {
        // 点击时捕获配置 id：切机场后线程才执行也不会把节点串到新机场
        String profileId = prefs().getString("activeProfile", "");
        prefs().edit().putString("node", name).commit();
        new Thread(() -> {
            Core.selectNodeForProfile(this, profileId, name);
            // 切节点后出口 IP 自动刷新
            handler.postDelayed(this::maybeQueryExitIp, 800);
        }).start();
        toast("已选 " + name);
        if (tab == 1) {
            if (autoCard != null) {
                boolean sel = "自动选择".equals(name);
                autoCard.setBackground(glassBg(22, sel));
                if (autoCheckView != null) {
                    autoCheckView.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
                }
            }
            rebuildNodeList();
        }
    }

    private void styleDelay(TextView pill, Integer d) {
        if (d == null) {
            pill.setText("—");
            pill.setTextColor(FAINT);
            pill.setBackground(rounded(Color.argb(26, 255, 255, 255), 11, 0));
        } else if (d < 0) {
            pill.setText("超时");
            pill.setTextColor(RED);
            pill.setBackground(rounded(Color.argb(30, 255, 110, 110), 11, 0));
        } else {
            int color = d < 200 ? GREEN : d < 450 ? ACCENT : d < 800 ? AMBER : RED;
            pill.setText(d + " ms");
            pill.setTextColor(color);
            pill.setBackground(rounded(
                    Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)),
                    11, 0));
        }
    }

    private void rebuildNodeList() {
        if (nodeListBox == null || cachedNodes == null) return;
        nodeListBox.removeAllViews();
        delayViews.clear();
        List<Core.Node> nodes = new ArrayList<>(cachedNodes);
        if (sortByDelay) {
            Collections.sort(nodes, (a, b) -> {
                int da = delayRank(delays.get(a.name));
                int db = delayRank(delays.get(b.name));
                return Integer.compare(da, db);
            });
        }
        String query = nodeQuery.trim().toLowerCase(Locale.ROOT);
        String selected = prefs().getString("node", "");
        int shown = 0;
        for (Core.Node n : nodes) {
            if (!query.isEmpty()
                    && !n.name.toLowerCase(Locale.ROOT).contains(query)
                    && !(n.server != null
                            && n.server.toLowerCase(Locale.ROOT).contains(query))
                    && !(n.type != null
                            && n.type.toLowerCase(Locale.ROOT).contains(query))) {
                continue;
            }
            if (++shown > 300) {
                TextView more = sub("仅显示前 300 个，用搜索缩小范围");
                more.setPadding(dp(24), dp(10), dp(24), 0);
                nodeListBox.addView(more);
                break;
            }
            boolean sel = n.name.equals(selected);
            LinearLayout row = card(sel);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(13), dp(14), dp(13));
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            left.addView(ellipsize(tv(flagName(n.name), 15, TEXT, sel)));
            String meta = (n.type == null ? "" : n.type)
                    + (n.server == null || n.server.isEmpty() ? ""
                            : " · " + n.server + (n.port > 0 ? ":" + n.port : ""));
            if (!meta.isEmpty()) {
                TextView m = ellipsize(tv(meta, 12, FAINT, false));
                m.setPadding(0, dp(4), dp(8), 0);
                left.addView(m);
            }
            row.addView(left);
            if (sel) {
                TextView check = tv("✓", 16, ACCENT, true);
                check.setPadding(0, 0, dp(10), 0);
                row.addView(check);
            }
            TextView pill = tv("—", 12, FAINT, true);
            pill.setGravity(Gravity.CENTER);
            pill.setMinWidth(dp(58));
            pill.setPadding(dp(9), dp(5), dp(9), dp(5));
            styleDelay(pill, delays.get(n.name));
            delayViews.put(n.name, pill);
            pill.setClickable(true);
            pill.setOnClickListener(v -> { haptic(v); testOneNode(n, pill); });
            row.addView(pill);
            row.setClickable(true);
            row.setOnClickListener(v -> { haptic(v); selectNode(n.name); });
            row.setOnLongClickListener(v -> {
                haptic(v);
                menuSheet(flagName(n.name),
                        new String[]{"测速", "设为当前节点", "复制节点名", "复制服务器"},
                        null, idx -> {
                            if (idx == 0) testOneNode(n, pill);
                            else if (idx == 1) selectNode(n.name);
                            else if (idx == 2) {
                                copyText("node", n.name);
                                toast("已复制");
                            } else {
                                copyText("server", n.server
                                        + (n.port > 0 ? ":" + n.port : ""));
                                toast("已复制");
                            }
                        });
                return true;
            });
            nodeListBox.addView(row);
        }
        if (shown == 0) {
            TextView none = sub("没有匹配的节点");
            none.setPadding(dp(24), dp(14), dp(24), 0);
            nodeListBox.addView(none);
        }
    }

    private int delayRank(Integer d) {
        if (d == null) return Integer.MAX_VALUE;
        if (d < 0) return Integer.MAX_VALUE - 1;
        return d;
    }

    private void testOneNode(Core.Node n, TextView pill) {
        pill.setText("测速中");
        pill.setTextColor(SUBTEXT);
        new Thread(() -> {
            int ms = Core.testDelay(this, n);
            delays.put(n.name, ms);
            handler.post(() -> {
                if (tab != 1) return;
                if (sortByDelay) rebuildNodeList();
                else styleDelay(pill, ms);
                toast(ms > 0 ? n.name + " · " + ms + " ms"
                        : n.name + " · 超时");
            });
        }).start();
    }

    private void testAllNodes() {
        if (testingAll) {           // 测速中再点 = 取消
            testCancelled = true;
            if (testPool != null) testPool.shutdownNow();
            return;
        }
        if (cachedNodes == null || cachedNodes.isEmpty()) return;
        testingAll = true;
        testCancelled = false;
        final List<Core.Node> nodes = new ArrayList<>(cachedNodes);
        final int total = nodes.size();
        final AtomicInteger done = new AtomicInteger(0);
        final AtomicInteger okCount = new AtomicInteger(0);
        final AtomicInteger best = new AtomicInteger(Integer.MAX_VALUE);
        if (testAllBtn != null) testAllBtn.setText("停止测速 0/" + total);
        testPool = Executors.newFixedThreadPool(8);
        for (Core.Node n : nodes) {
            TextView pill = delayViews.get(n.name);
            if (pill != null) { pill.setText("…"); pill.setTextColor(SUBTEXT); }
            testPool.execute(() -> {
                if (testCancelled) return;
                int ms = Core.testDelay(this, n);
                if (testCancelled) return;
                delays.put(n.name, ms);
                if (ms > 0) {
                    okCount.incrementAndGet();
                    best.accumulateAndGet(ms, Math::min);
                }
                int finished = done.incrementAndGet();
                handler.post(() -> {
                    if (testCancelled) return;
                    if (tab == 1) {
                        TextView p = delayViews.get(n.name);
                        if (p != null) styleDelay(p, ms);
                        if (testAllBtn != null && finished < total) {
                            testAllBtn.setText("停止测速 " + finished + "/" + total);
                        }
                    }
                    if (finished == total) finishTestAll(okCount.get(), best.get());
                });
            });
        }
        testPool.shutdown();
        // 取消兜底：线程池停了但计数没满时，由检查线程收尾
        new Thread(() -> {
            while (testingAll && !testCancelled) {
                try { Thread.sleep(300); } catch (InterruptedException e) { return; }
            }
            if (testingAll && testCancelled) {
                handler.post(() -> {
                    if (!testingAll) return;
                    testingAll = false;
                    if (tab == 1) {
                        if (testAllBtn != null) testAllBtn.setText("全部测速");
                        rebuildNodeList();
                    }
                    toast("已停止测速");
                });
            }
        }).start();
    }

    private void finishTestAll(int ok, int bestMs) {
        testingAll = false;
        sortByDelay = true;
        if (tab == 1) {
            if (testAllBtn != null) testAllBtn.setText("全部测速");
            if (sortBtn != null) sortBtn.setText("延迟排序 ✓");
            rebuildNodeList();
        }
        toast(ok > 0
                ? "测速完成 · " + ok + " 个可用 · 最快 " + bestMs + " ms"
                : "测速完成 · 全部超时，换个订阅或检查网络");
    }

    // ================= 配置页 =================
    private void buildProfiles(LinearLayout page) {
        header(page, "配置");
        LinearLayout cfgTools = groupCard();
        cfgTools.addView(linkRow("备份与恢复", null, v -> showPage(18)));
        cfgTools.addView(rowDivider());
        cfgTools.addView(linkRow("配置查看 / 编辑", null, v -> showPage(19)));
        page.addView(cfgTools);
        JSONObject active = Core.activeProfile(this);
        if (active != null) {
            LinearLayout c = card(true);
            c.addView(tv("当前配置", 12, FAINT, true));
            LinearLayout nameRow = hRow();
            TextView name = ellipsize(tv(active.optString("name"), 18, TEXT, true));
            name.setPadding(0, dp(6), 0, 0);
            name.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            nameRow.addView(name);
            TextView editBtn = tv("✎ 改名", 13, ACCENT, true);
            editBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
            editBtn.setBackground(ripple(new GlassDrawable(dp(16), true, 110),
                    new GlassDrawable(dp(16), true, 110)));
            editBtn.setClickable(true);
            editBtn.setOnClickListener(v -> { haptic(v); renameDialog(active); });
            nameRow.addView(editBtn);
            c.addView(nameRow);
            c.setOnLongClickListener(v -> { haptic(v); profileMenu(active); return true; });
            StringBuilder meta = new StringBuilder();
            meta.append(active.optInt("nodeCount")).append(" 个节点");
            long updated = active.optLong("updated");
            if (updated > 0) {
                meta.append(" · ").append(new SimpleDateFormat("MM-dd HH:mm",
                        Locale.CHINA).format(new Date(updated)));
            }
            TextView metaView = sub(meta.toString());
            metaView.setPadding(0, dp(5), 0, 0);
            c.addView(metaView);

            long total = active.optLong("subTotal", -1);
            if (total > 0) {
                long used = Math.max(0, active.optLong("subUpload"))
                        + Math.max(0, active.optLong("subDownload"));
                c.addView(divider(14));
                LinearLayout usageRow = hRow();
                TextView usage = tv("已用 " + Core.fmtBytes(used) + " / "
                        + Core.fmtBytes(total), 13, SUBTEXT, false);
                usage.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                usageRow.addView(usage);
                usageRow.addView(tv("剩 " + Core.fmtBytes(Math.max(0, total - used)),
                        13, ACCENT, true));
                c.addView(usageRow);
                ProgressBar bar = new ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                bar.setMax(1000);
                bar.setProgress((int) Math.min(1000, used * 1000 / total));
                bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
                bar.setProgressBackgroundTintList(
                        ColorStateList.valueOf(Color.argb(40, 255, 255, 255)));
                LinearLayout.LayoutParams barLp = fullLp(8);
                barLp.height = dp(5);
                bar.setLayoutParams(barLp);
                c.addView(bar);
                long expire = active.optLong("subExpire", -1);
                if (expire > 0) {
                    TextView exp = sub("到期 " + new SimpleDateFormat("yyyy-MM-dd",
                            Locale.CHINA).format(new Date(expire * 1000)));
                    exp.setPadding(0, dp(8), 0, 0);
                    c.addView(exp);
                }
            }

            String url = active.optString("url");
            if (!url.isEmpty()) {
                TextView update = btn("↻  更新订阅", BTN_PRIMARY, v -> {});
                update.setTextSize(15);
                update.setPadding(dp(12), dp(13), dp(12), dp(13));
                update.setLayoutParams(fullLp(16));
                update.setOnClickListener(v -> {
                    haptic(v);
                    updateProfile(active, update);
                });
                c.addView(update);
            }
            LinearLayout btnRow = hRow();
            btnRow.setPadding(0, dp(10), 0, 0);
            TextView export = btn("导出", BTN_GHOST, v -> {
                String safe = active.optString("name").replaceAll("[\\\\/:*?\"<>|]", "_");
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("text/yaml")
                        .putExtra(Intent.EXTRA_TITLE, "daxiong-" + safe + ".yaml");
                startActivityForResult(i, REQ_EXPORT);
            });
            export.setLayoutParams(rowLp());
            btnRow.addView(export);
            TextView rename = btn("重命名", BTN_GHOST, v -> renameDialog(active));
            rename.setLayoutParams(rowLp());
            btnRow.addView(rename);
            TextView del = btn("删除", BTN_DANGER, v -> confirmDelete(active));
            del.setLayoutParams(rowLp());
            btnRow.addView(del);
            c.addView(btnRow);
            page.addView(c);
        }

        JSONArray arr = Core.profiles(this);
        if (arr.length() > 0) {
            page.addView(section("全部配置"));
            LinearLayout list = groupCard();
            String activeId = prefs().getString("activeProfile", "");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                if (i > 0) list.addView(rowDivider());
                boolean isActive = p.optString("id").equals(activeId);
                LinearLayout row = hRow();
                row.setPadding(0, dp(13), 0, dp(13));
                row.setMinimumHeight(dp(56));
                LinearLayout left = new LinearLayout(this);
                left.setOrientation(LinearLayout.VERTICAL);
                left.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                left.addView(ellipsize(tv(p.optString("name"), 15, TEXT, isActive)));
                String preNode = isActive ? prefs().getString("node", "")
                        : Core.savedNodeForProfile(this, p.optString("id"));
                TextView m = ellipsize(sub(p.optInt("nodeCount") + " 个节点 · "
                        + (p.optString("url").isEmpty() ? "本地" : "订阅")
                        + (preNode.isEmpty() ? "" : " · 节点 " + flagName(preNode))));
                m.setPadding(0, dp(4), dp(6), 0);
                left.addView(m);
                row.addView(left);
                TextView pick = tv("选节点", 12, ACCENT, true);
                pick.setGravity(Gravity.CENTER);
                pick.setPadding(dp(10), dp(8), dp(10), dp(8));
                pick.setBackground(ripple(
                        rounded(Color.argb(30, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)), 16, 0),
                        rounded(Color.WHITE, 16, 0)));
                pick.setClickable(true);
                pick.setOnClickListener(v -> { haptic(v); preselectNodeSheet(p, isActive); });
                row.addView(pick);
                if (isActive) {
                    TextView using = tv("使用中", 12, ACCENT, true);
                    using.setPadding(0, 0, dp(10), 0);
                    row.addView(using);
                }
                TextView edit = tv("✎", 17, SUBTEXT, true);
                edit.setGravity(Gravity.CENTER);
                edit.setLayoutParams(lp(dp(40), dp(40), 0));
                edit.setBackground(ripple(
                        rounded(Color.argb(24, 255, 255, 255), 20, 0),
                        rounded(Color.WHITE, 20, 0)));
                edit.setClickable(true);
                edit.setOnClickListener(v -> { haptic(v); renameDialog(p); });
                row.addView(edit);
                if (!p.optString("url").isEmpty()) {
                    TextView upd = tv("↻", 19, ACCENT, true);
                    upd.setGravity(Gravity.CENTER);
                    upd.setLayoutParams(lp(dp(40), dp(40), 0));
                    upd.setBackground(ripple(
                            rounded(Color.argb(30, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)), 20, 0),
                            rounded(Color.WHITE, 20, 0)));
                    upd.setClickable(true);
                    upd.setOnClickListener(v -> { haptic(v); updateProfile(p, upd); });
                    row.addView(upd);
                }
                row.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                        rounded(Color.WHITE, 14, 0)));
                row.setClickable(true);
                row.setOnClickListener(v -> { haptic(v); activateProfile(p, isActive); });
                row.setOnLongClickListener(v -> { haptic(v); profileMenu(p); return true; });
                list.addView(row);
            }
            page.addView(list);
        }

        page.addView(section("导入"));
        LinearLayout imp = card();
        EditText urlInput = input("订阅链接", false);
        imp.addView(urlInput);
        TextView importBtn = btn("导入", BTN_PRIMARY, v -> {
            String url = urlInput.getText().toString().trim();
            if (!url.startsWith("http")) { toast("链接不对"); return; }
            doImportUrl(url);
        });
        importBtn.setLayoutParams(fullLp(12));
        imp.addView(importBtn);
        LinearLayout btnRow = hRow();
        btnRow.setPadding(0, dp(10), 0, 0);
        TextView clip = btn("剪贴板", BTN_GHOST, v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            CharSequence text = cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip().getItemCount() > 0
                    ? cm.getPrimaryClip().getItemAt(0).coerceToText(this) : null;
            if (text == null || text.toString().trim().isEmpty()) {
                toast("剪贴板是空的");
                return;
            }
            String t = text.toString().trim();
            if (t.startsWith("http") && !t.contains("\n")) doImportUrl(t);
            else doImportContent(t, "剪贴板导入");
        });
        clip.setLayoutParams(rowLp());
        btnRow.addView(clip);
        TextView paste = btn("粘贴", BTN_GHOST, v -> {
            EditText text = input("粘贴配置或节点链接", true);
            sheet("粘贴导入", text, "导入", BTN_PRIMARY,
                    () -> doImportContent(text.getText().toString(), "粘贴导入"));
        });
        paste.setLayoutParams(rowLp());
        btnRow.addView(paste);
        TextView file = btn("文件", BTN_GHOST, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        });
        file.setLayoutParams(rowLp());
        btnRow.addView(file);
        imp.addView(btnRow);
        page.addView(imp);
    }

    /** 给配置预选节点（未切换/未连接也能选，切换后直接按这个节点生效）。 */
    private void preselectNodeSheet(JSONObject p, boolean isActive) {
        String yaml = Core.profileYaml(this, p.optString("id"));
        if (yaml == null) { toast("配置文件不存在"); return; }
        List<Core.Node> nodes = Core.parseNodes(yaml);
        if (nodes.isEmpty()) { toast("这个配置没有节点"); return; }
        String current = isActive ? prefs().getString("node", "")
                : Core.savedNodeForProfile(this, p.optString("id"));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < nodes.size(); i++) {
            Core.Node n = nodes.get(i);
            if (i > 0) list.addView(rowDivider());
            LinearLayout row = hRow();
            row.setPadding(dp(6), dp(13), dp(6), dp(13));
            boolean sel = n.name.equals(current);
            TextView label = ellipsize(tv(flagName(n.name), 15,
                    sel ? ACCENT : TEXT, sel));
            label.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);
            Integer d = delays.get(n.name);
            if (d != null) {
                TextView pill = tv(d > 0 ? d + " ms" : "超时", 12,
                        d > 0 ? GREEN : RED, true);
                pill.setPadding(0, 0, dp(8), 0);
                row.addView(pill);
            }
            if (sel) row.addView(tv("✓", 15, ACCENT, true));
            row.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                    rounded(Color.WHITE, 14, 0)));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                haptic(v);
                if (holder[0] != null) holder[0].dismiss();
                new Thread(() -> {
                    String err = Core.preselectNode(this, p.optString("id"), n.name);
                    handler.post(() -> {
                        toast(err != null ? err
                                : isActive ? "已选 " + n.name
                                        : "已预选 " + n.name + " · 切换后生效");
                        if (tab == 2) showPage(2);
                    });
                    if (err == null && isActive) {
                        handler.postDelayed(this::maybeQueryExitIp, 800);
                    }
                }).start();
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        scroll.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(460), 0));
        holder[0] = sheet(p.optString("name") + " · 选节点", scroll,
                null, BTN_PRIMARY, null);
    }

    private void activateProfile(JSONObject p, boolean isActive) {
        if (isActive) return;
        toast("切换中…");
        new Thread(() -> {
            String err = Core.activate(this, p.optString("id"));
            if (err == null && (Core.isRunning(this) || Core.isCoreSetup())) {
                err = Core.quickSetup(this);
            }
            final String e = err;
            handler.post(() -> {
                toast(e == null ? "已切换" : e);
                if (tab == 2) showPage(2);
            });
        }).start();
    }

    private void profileMenu(JSONObject p) {
        boolean hasUrl = !p.optString("url").isEmpty();
        String[] items = hasUrl
                ? new String[]{"预选节点", "更新订阅", "重命名", "导出配置", "删除"}
                : new String[]{"预选节点", "重命名", "导出配置", "删除"};
        boolean[] danger = hasUrl
                ? new boolean[]{false, false, false, false, true}
                : new boolean[]{false, false, false, true};
        menuSheet(p.optString("name"), items, danger, idx -> {
            if (idx == 0) {
                preselectNodeSheet(p,
                        p.optString("id").equals(prefs().getString("activeProfile", "")));
                return;
            }
            int action = hasUrl ? idx - 1 : idx;
            if (action == 0) {
                toast("更新中…");
                new Thread(() -> {
                    String message;
                    try {
                        Core.FetchResult fr = Core.fetchUrl(p.optString("url"));
                        String name = fr.title != null && !fr.title.isEmpty()
                                ? fr.title : hostOf(p.optString("url"));
                        Core.ImportResult r = Core.importContent(this, fr.body, name,
                                p.optString("url"), fr.subInfo, p.optString("id"));
                        message = r.error != null ? r.error
                                : "已更新 · " + r.nodeCount + " 个节点";
                        if (r.error == null
                                && (Core.isRunning(this) || Core.isCoreSetup())) {
                            String err = Core.quickSetup(this);
                            if (err != null) message = err;
                        }
                    } catch (Exception e) {
                        message = "更新失败：" + e.getMessage();
                    }
                    final String m = message;
                    handler.post(() -> { toast(m); showPage(tab); });
                }).start();
            } else if (action == 1) {
                renameDialog(p);
            } else if (action == 2) {
                exportProfile(p);
            } else {
                confirmDelete(p);
            }
        });
    }

    private void exportProfile(JSONObject p) {
        String yaml = Core.profileYaml(this, p.optString("id"));
        if (yaml == null) { toast("没有可导出的配置"); return; }
        pendingExportYaml = yaml;
        String safe = p.optString("name").replaceAll("[\\/:*?\"<>|]", "_");
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/yaml")
                .putExtra(Intent.EXTRA_TITLE, "daxiong-" + safe + ".yaml");
        startActivityForResult(i, REQ_EXPORT);
    }

    private void renameDialog(JSONObject p) {
        EditText text = input("配置名字", false);
        text.setText(p.optString("name"));
        text.setSelection(text.getText().length());
        sheet("重命名", text, "保存", BTN_PRIMARY, () -> {
            String name = text.getText().toString().trim();
            if (name.isEmpty()) { toast("名字不能为空"); return; }
            if (Core.renameProfile(this, p.optString("id"), name)) {
                toast("已改名");
                showPage(2);
            } else {
                toast("改名失败");
            }
        });
    }

    private void confirmDelete(JSONObject p) {
        confirmSheet("删除配置？", p.optString("name"), "删除", BTN_DANGER, () -> {
            Core.deleteProfile(this, p.optString("id"));
            toast("已删除");
            showPage(2);
        });
    }

    private Dialog progressDialog(String msg) {
        LinearLayout wrap = hRow();
        wrap.setGravity(Gravity.CENTER);
        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        wrap.addView(bar);
        wrap.setPadding(0, dp(16), 0, dp(16));
        Dialog d = sheet(msg, wrap, null, BTN_PRIMARY, null);
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);
        return d;
    }

    /** 更新订阅：按钮原地变「更新中…」，完成恢复并刷新页面，好找又有反馈。 */
    void updateProfile(JSONObject prof, TextView button) {
        String url = prof.optString("url");
        if (url.isEmpty() || !button.isEnabled()) return;
        String orig = button.getText().toString();
        button.setEnabled(false);
        button.setText(orig.length() > 2 ? "更新中…" : "…");
        button.setAlpha(0.55f);
        new Thread(() -> {
            String message;
            try {
                Core.FetchResult fr = Core.fetchUrl(url);
                String name = fr.title != null && !fr.title.isEmpty()
                        ? fr.title : hostOf(url);
                Core.ImportResult r = Core.importContent(
                        this, fr.body, name, url, fr.subInfo, prof.optString("id"));
                message = r.error != null ? r.error
                        : "已更新 · " + r.nodeCount + " 个节点";
                if (r.error == null && (Core.isRunning(this) || Core.isCoreSetup())) {
                    String err = Core.quickSetup(this);
                    if (err != null) message = err;
                }
            } catch (Exception e) {
                message = "更新失败：" + e.getMessage();
                Core.log(message);
            }
            final String m = message;
            handler.post(() -> {
                toast(m);
                if (!isFinishing()) showPage(tab);
            });
        }).start();
    }

    void doImportUrl(String url) { doImportUrl(url, null); }

    void doImportUrl(String url, String updateId) {
        Dialog progress = progressDialog("导入中…");
        new Thread(() -> {
            String message;
            try {
                Core.FetchResult fr = Core.fetchUrl(url);
                String name = fr.title != null && !fr.title.isEmpty()
                        ? fr.title : hostOf(url);
                Core.ImportResult r = Core.importContent(
                        this, fr.body, name, url, fr.subInfo, updateId);
                message = importMessage(r);
            } catch (Exception e) {
                message = "拉取失败：" + e.getMessage();
                Core.log(message);
            }
            finishImport(progress, message);
        }).start();
    }

    void doImportContent(String content, String name) {
        if (content == null || content.trim().isEmpty()) { toast("内容是空的"); return; }
        Dialog progress = progressDialog("导入中…");
        new Thread(() -> {
            Core.ImportResult r = Core.importContent(this, content, name, null, null, null);
            finishImport(progress, importMessage(r));
        }).start();
    }

    /** 导入成功且核心在跑时重新下发，让新配置立刻生效。后台线程调用。 */
    private String importMessage(Core.ImportResult r) {
        if (r.error != null) return r.error;
        if (Core.isRunning(this) || Core.isCoreSetup()) {
            String err = Core.quickSetup(this);
            if (err != null) return err;
        }
        return "导入成功 · " + r.nodeCount + " 个节点";
    }

    private void finishImport(Dialog progress, String message) {
        handler.post(() -> {
            if (!isFinishing() && progress.isShowing()) progress.dismiss();
            toast(message);
            showPage(tab);
        });
    }

    private String hostOf(String url) {
        try { return new java.net.URL(url).getHost(); }
        catch (Exception e) { return "我的订阅"; }
    }

    // ================= 连接页 =================
    private void buildConnections(LinearLayout page) {
        header(page, "连接");
        LinearLayout tools = card();
        LinearLayout btnRow = hRow();
        TextView refresh = btn("刷新", BTN_GHOST, v -> refreshConnections());
        refresh.setLayoutParams(rowLp());
        btnRow.addView(refresh);
        TextView closeAll = btn("断开全部", BTN_DANGER, v -> new Thread(() -> {
            Core.closeAllConnections(this);
            handler.postDelayed(this::refreshConnections, 300);
        }).start());
        closeAll.setLayoutParams(rowLp());
        btnRow.addView(closeAll);
        tools.addView(btnRow);
        page.addView(tools);
        connCountView = tv("", 12, FAINT, true);
        connCountView.setPadding(dp(24), dp(12), dp(24), dp(2));
        page.addView(connCountView);
        connListBox = new LinearLayout(this);
        connListBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(connListBox);
        refreshConnections();
    }

    private void refreshConnections() {
        if (connListBox == null || connRefreshing) return;
        if (!Core.isRunning(this) && !Core.isCoreSetup()) {
            renderConnections(null, "未连接");
            return;
        }
        connRefreshing = true;
        new Thread(() -> {
            JSONArray conns = null;
            try { conns = Core.connections(this); } catch (Exception ignored) {}
            final JSONArray list = conns;
            handler.post(() -> {
                connRefreshing = false;
                if (tab != 3 || connListBox == null) return;
                renderConnections(list, "暂无连接");
            });
        }).start();
    }

    private void renderConnections(JSONArray list, String emptyText) {
        if (connListBox == null) return;
        connListBox.removeAllViews();
        if (list == null || list.length() == 0) {
            if (connCountView != null) connCountView.setText("");
            LinearLayout c = card();
            c.addView(sub(emptyText));
            connListBox.addView(c);
            return;
        }
        if (connCountView != null) connCountView.setText(list.length() + " 条");
        for (int i = 0; i < Math.min(list.length(), 100); i++) {
            JSONObject conn = list.optJSONObject(i);
            if (conn == null) continue;
            JSONObject meta = conn.optJSONObject("metadata");
            String host = meta != null ? meta.optString("host") : "";
            if (host.isEmpty() && meta != null) host = meta.optString("destinationIP");
            String port = meta != null ? meta.optString("destinationPort") : "";
            String network = meta != null ? meta.optString("network") : "";
            JSONArray chains = conn.optJSONArray("chains");
            String outbound = chains != null && chains.length() > 0
                    ? chains.optString(0) : "";
            StringBuilder chainSb = new StringBuilder();
            if (chains != null) {
                for (int ci = chains.length() - 1; ci >= 0; ci--) {
                    if (chainSb.length() > 0) chainSb.append(" → ");
                    chainSb.append(chains.optString(ci));
                }
            }
            String chain = chainSb.toString();
            String rule = conn.optString("rule");
            String rulePayload = conn.optString("rulePayload");
            String flag = Core.flagFor(outbound);
            if (flag.isEmpty() && rule.toUpperCase(Locale.ROOT).contains("GEOIP")) {
                flag = Core.flagForCode(rulePayload);
            }
            if (flag.isEmpty() && "DIRECT".equalsIgnoreCase(outbound)) flag = "🇨🇳";
            if (flag.isEmpty()) flag = "🌐";

            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(13), dp(16), dp(13));
            TextView flagView = tv(flag, 22, TEXT, false);
            flagView.setGravity(Gravity.CENTER);
            flagView.setLayoutParams(lp(dp(38), ViewGroup.LayoutParams.WRAP_CONTENT, 0));
            row.addView(flagView);
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            left.addView(ellipsize(tv(host + (port.isEmpty() ? "" : ":" + port),
                    14, TEXT, true)));
            StringBuilder metaText = new StringBuilder();
            if (!network.isEmpty()) metaText.append(network.toUpperCase(Locale.ROOT));
            if (!chain.isEmpty()) {
                if (metaText.length() > 0) metaText.append(" · ");
                metaText.append(chain);
            }
            if (!rule.isEmpty()) {
                if (metaText.length() > 0) metaText.append(" · ");
                metaText.append(rule);
                if (!rulePayload.isEmpty()) metaText.append(",").append(rulePayload);
            }
            if (metaText.length() > 0) {
                TextView m = ellipsize(tv(metaText.toString(), 12, FAINT, false));
                m.setPadding(0, dp(4), dp(10), 0);
                left.addView(m);
            }
            row.addView(left);
            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            TextView down = tv("↓ " + Core.fmtBytes(conn.optLong("download")),
                    12, SUBTEXT, false);
            down.setTypeface(Typeface.MONOSPACE);
            right.addView(down);
            TextView up = tv("↑ " + Core.fmtBytes(conn.optLong("upload")),
                    12, FAINT, false);
            up.setTypeface(Typeface.MONOSPACE);
            up.setPadding(0, dp(3), 0, 0);
            right.addView(up);
            row.addView(right);
            final String target = host + (port.isEmpty() ? "" : ":" + port);
            final String flagFinal = flag;
            row.setOnLongClickListener(v -> {
                haptic(v);
                menuSheet(flagFinal + " " + target,
                        new String[]{"复制目标", "复制链路"}, null, idx -> {
                            copyText("conn", idx == 0 ? target : chain);
                            toast("已复制");
                        });
                return true;
            });
            connListBox.addView(row);
        }
    }

    // ================= 设置页（分组列表，大雄 式） =================
    private void buildSettings(LinearLayout page) {
        header(page, "工具");

        // 面板（Clash Mi 在线面板 / 策略组）
        page.addView(section("面板"));
        LinearLayout panel = groupCard();
        panel.addView(linkRow("在线面板", Core.isRunning(this) ? "已连接" : null,
                v -> showPage(15)));
        panel.addView(rowDivider());
        panel.addView(linkRow("策略组", null, v -> showPage(14)));
        panel.addView(rowDivider());
        panel.addView(linkRow("连接", null, v -> showPage(3)));
        panel.addView(rowDivider());
        panel.addView(linkRow("请求记录", null, v -> showPage(20)));
        panel.addView(rowDivider());
        panel.addView(linkRow("资源", null, v -> showPage(21)));
        page.addView(panel);

        // 通用：外观只占一行，细节在子页
        page.addView(section("通用"));
        LinearLayout general = groupCard();
        String[] bgNames = {"深蓝", "紫夜", "青柠", "落日", "纯黑"};
        String curBg = prefs().getString("bgPreset", "0");
        String bgLabel = "图片";
        try {
            int bi = Integer.parseInt(curBg);
            if (bi >= 0 && bi < bgNames.length) bgLabel = bgNames[bi];
        } catch (Exception ignored) {}
        String[] stacks = {"gvisor", "system", "mixed"};
        general.addView(linkRow("协议栈", prefs().getString("stack2", "gvisor"),
                v -> {
                    int sel = 0;
                    for (int i = 0; i < stacks.length; i++) {
                        if (stacks[i].equals(prefs().getString("stack2", "gvisor"))) sel = i;
                    }
                    choiceSheet("协议栈", stacks, sel, idx -> {
                        prefs().edit().putString("stack2", stacks[idx]).apply();
                        toast("下次连接生效");
                        showPage(4);
                    });
                }));
        general.addView(rowDivider());
        general.addView(switchRow("自动选最快", prefs().getBoolean("autoPick", false),
                (b, checked) -> prefs().edit().putBoolean("autoPick", checked).apply()));
        general.addView(rowDivider());
        general.addView(switchRow("IPv6", prefs().getBoolean("ipv6", true),
                (b, checked) -> prefs().edit().putBoolean("ipv6", checked).apply()));
        general.addView(rowDivider());
        general.addView(linkRow("分应用代理", perAppModeLabel(), v -> showPage(11)));
        general.addView(rowDivider());
        general.addView(switchRow("开机自动连接",
                prefs().getBoolean("bootAutoConnect", false),
                (b, checked) -> prefs().edit()
                        .putBoolean("bootAutoConnect", checked).apply()));
        general.addView(rowDivider());
        String[] testUrls = {"gstatic", "cloudflare", "apple"};
        general.addView(linkRow("测速地址",
                prefs().getString("testUrlName", "gstatic"), v -> {
                    int sel = 0;
                    for (int i = 0; i < testUrls.length; i++) {
                        if (testUrls[i].equals(
                                prefs().getString("testUrlName", "gstatic"))) sel = i;
                    }
                    choiceSheet("测速地址", testUrls, sel, idx -> {
                        prefs().edit().putString("testUrlName", testUrls[idx]).apply();
                        showPage(4);
                    });
                }));
        page.addView(general);

        // 订阅：自动更新单行选择，不占地方
        page.addView(section("订阅"));
        LinearLayout subCard = groupCard();
        JSONObject active = Core.activeProfile(this);
        if (active != null && !active.optString("url").isEmpty()) {
            LinearLayout updRow = hRow();
            updRow.setPadding(0, dp(10), 0, dp(10));
            updRow.setMinimumHeight(dp(52));
            LinearLayout updLeft = new LinearLayout(this);
            updLeft.setOrientation(LinearLayout.VERTICAL);
            updLeft.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            updLeft.addView(ellipsize(tv(active.optString("name"), 15, TEXT, false)));
            long updAt = active.optLong("updated");
            TextView updMeta = tv(updAt > 0
                    ? "上次更新 " + new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                            .format(new Date(updAt))
                    : "还没更新过", 12, FAINT, false);
            updMeta.setPadding(0, dp(3), 0, 0);
            updLeft.addView(updMeta);
            updRow.addView(updLeft);
            TextView updBtn = btn("↻ 更新", BTN_PRIMARY, v -> {});
            updBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
            updBtn.setOnClickListener(v -> { haptic(v); updateProfile(active, updBtn); });
            updRow.addView(updBtn);
            subCard.addView(updRow);
            subCard.addView(rowDivider());
        }
        String[] intervals = {"关闭", "6 小时", "12 小时", "24 小时"};
        int[] hours = {0, 6, 12, 24};
        int curHours = prefs().getInt("autoUpdateHours", 0);
        String autoLabel = "关闭";
        for (int i = 0; i < hours.length; i++) {
            if (hours[i] == curHours) autoLabel = intervals[i];
        }
        subCard.addView(linkRow("自动更新", autoLabel, v -> {
            int sel = 0;
            for (int i = 0; i < hours.length; i++) {
                if (hours[i] == prefs().getInt("autoUpdateHours", 0)) sel = i;
            }
            choiceSheet("自动更新", intervals, sel, idx -> {
                prefs().edit().putInt("autoUpdateHours", hours[idx]).apply();
                Core.scheduleAutoUpdate(this);
                showPage(4);
            });
        }));
        page.addView(subCard);

        // 工具（大雄 功能入口）
        page.addView(section("工具"));
        LinearLayout tools = groupCard();
        String[] bgNamesT = {"深蓝", "紫夜", "青柠", "落日", "纯黑"};
        String curBgT = prefs().getString("bgPreset", "0");
        String bgLabelT = "自定义壁纸";
        try {
            int bi = Integer.parseInt(curBgT);
            if (bi >= 0 && bi < bgNamesT.length) bgLabelT = bgNamesT[bi] + "壁纸";
        } catch (Exception ignored) {}
        tools.addView(linkRow("壁纸与主题", bgLabelT + " · " + themeModeLabel(),
                v -> showPage(13)));
        tools.addView(rowDivider());
        tools.addView(linkRow("名称与 Logo", displayName(),
                v -> editBrandSheet()));
        tools.addView(rowDivider());
        tools.addView(linkRow("自定义规则",
                Core.customRules(this).isEmpty() ? null
                        : Core.customRules(this).size() + " 条",
                v -> showPage(16)));
        tools.addView(rowDivider());
        tools.addView(linkRow("链式代理",
                prefs().getBoolean("chainEnabled", false) ? "已开" : null,
                v -> showPage(17)));
        tools.addView(rowDivider());
        tools.addView(linkRow("配置查看 / 编辑", null, v -> showPage(19)));
        tools.addView(rowDivider());
        tools.addView(linkRow("备份与恢复", null, v -> showPage(18)));
        tools.addView(rowDivider());
        tools.addView(linkRow("添加快捷磁贴", "熊爪", v -> requestAddTile()));
        tools.addView(rowDivider());
        tools.addView(linkRow("桌面快捷方式", null, v -> pinShortcut()));
        tools.addView(rowDivider());
        tools.addView(linkRow("桌面小组件", "6 款", v -> pinWidget()));
        tools.addView(rowDivider());
        tools.addView(linkRow("忽略电池优化", null, v -> requestBattery()));
        tools.addView(rowDivider());
        tools.addView(linkRow("覆写", null, v -> showPage(22)));
        tools.addView(rowDivider());
        tools.addView(linkRow("日志", null, v -> showPage(10)));
        tools.addView(rowDivider());
        tools.addView(linkRow("清除缓存", null, v -> clearCache()));
        page.addView(tools);

        // 其他
        page.addView(section("其他"));
        LinearLayout other = groupCard();
        other.addView(linkRow("检查更新", Core.APP_VERSION,
                v -> toast("当前 v" + Core.APP_VERSION + "，新版在官方频道发布")));
        other.addView(rowDivider());
        other.addView(linkRow("免责声明", null, v -> showPage(23)));
        other.addView(rowDivider());
        other.addView(linkRow("关于", null, v -> showPage(12)));
        other.addView(rowDivider());
        other.addView(linkRow("TG 主页", "@D6X88", v -> openUrl("https://t.me/D6X88")));
        other.addView(rowDivider());
        other.addView(linkRow("TG 频道", "t.me/xijinping5864",
                v -> openUrl("https://t.me/xijinping5864")));
        page.addView(other);
    }

    // ================= 桌面快捷方式 / 快捷磁贴 =================
    /** 熊爪位图图标：不用自适应图标资源——部分国产桌面 requestPinShortcut 会直接拒绝/抛异常。 */
    private Bitmap pawBitmap(int size, boolean darkBg) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        if (darkBg) c.drawColor(0xFF05070B);
        Bitmap fg = BitmapFactory.decodeResource(getResources(), R.mipmap.ic_launcher_foreground);
        if (fg != null) {
            c.drawBitmap(fg, null, new RectF(0, 0, size, size), new Paint(Paint.FILTER_BITMAP_FLAG));
        } else {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(ACCENT);
            c.drawCircle(size / 2f, size * 0.62f, size * 0.20f, paint);
            c.drawCircle(size * 0.28f, size * 0.38f, size * 0.09f, paint);
            c.drawCircle(size * 0.50f, size * 0.30f, size * 0.10f, paint);
            c.drawCircle(size * 0.72f, size * 0.38f, size * 0.09f, paint);
        }
        return bmp;
    }

    private Intent shortcutIntent(String kind) {
        String action = "panel".equals(kind) ? "com.anthony.daxiong.SHORTCUT_PANEL"
                : "open".equals(kind) ? "com.anthony.daxiong.SHORTCUT_OPEN"
                : "com.anthony.daxiong.SHORTCUT_TOGGLE";
        return new Intent(this, MainActivity.class)
                .setAction(action)
                .addCategory(Intent.CATEGORY_DEFAULT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("shortcut", kind);
    }

    /** 长按图标的动态快捷方式（与静态 shortcuts.xml 同名同义，图标换位图更兼容）。 */
    private void publishDynamicShortcuts() {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            android.content.pm.ShortcutManager sm =
                    getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) return;
            android.graphics.drawable.Icon icon = android.graphics.drawable.Icon
                    .createWithAdaptiveBitmap(pawBitmap(432, true));
            java.util.List<android.content.pm.ShortcutInfo> list = new ArrayList<>();
            list.add(new android.content.pm.ShortcutInfo.Builder(this, "toggle")
                    .setShortLabel("大雄开关").setLongLabel("大雄一键开关")
                    .setIcon(icon).setIntent(shortcutIntent("toggle")).build());
            list.add(new android.content.pm.ShortcutInfo.Builder(this, "panel")
                    .setShortLabel("在线面板").setLongLabel("大雄在线面板")
                    .setIcon(icon).setIntent(shortcutIntent("panel")).build());
            sm.setDynamicShortcuts(list);
        } catch (Exception e) {
            Core.log("动态快捷方式发布失败：" + e);
        }
    }

    /** 工具页「桌面快捷方式」：选一种钉到桌面。 */
    private void pinShortcut() {
        menuSheet("桌面快捷方式",
                new String[]{"大雄开关（点一下启停代理）", "打开大雄", "在线面板"},
                null, idx -> pinShortcutKind(idx == 0 ? "toggle" : idx == 1 ? "open" : "panel"));
    }

    private void pinShortcutKind(String kind) {
        String label = "panel".equals(kind) ? "在线面板"
                : "open".equals(kind) ? "大雄" : "大雄开关";
        String longLabel = "panel".equals(kind) ? "大雄在线面板"
                : "open".equals(kind) ? "打开大雄" : "大雄一键开关";
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                android.content.pm.ShortcutManager sm =
                        getSystemService(android.content.pm.ShortcutManager.class);
                if (sm != null && sm.isRequestPinShortcutSupported()) {
                    // id 与静态快捷方式分开，避免桌面把已存在的静态项当重复拒绝
                    android.content.pm.ShortcutInfo info =
                            new android.content.pm.ShortcutInfo.Builder(this, "pin_" + kind)
                                    .setShortLabel(label)
                                    .setLongLabel(longLabel)
                                    .setIcon(android.graphics.drawable.Icon
                                            .createWithAdaptiveBitmap(pawBitmap(432, true)))
                                    .setIntent(shortcutIntent(kind))
                                    .build();
                    Intent cb = new Intent(this, ShortcutReceiver.class)
                            .setAction(ShortcutReceiver.ACTION_PINNED);
                    android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(
                            this, kind.hashCode(), cb,
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    | android.app.PendingIntent.FLAG_IMMUTABLE);
                    boolean ok = sm.requestPinShortcut(info, pi.getIntentSender());
                    Core.log("requestPinShortcut(" + kind + ") 返回 " + ok);
                    if (ok) {
                        toast("在桌面弹窗里点添加");
                        return;
                    }
                } else {
                    Core.log("桌面不支持 requestPinShortcut，走旧广播兜底");
                }
            } catch (Exception e) {
                Core.log("requestPinShortcut 失败，走旧广播兜底：" + e);
            }
        }
        if (legacyInstallShortcut(kind, label)) {
            toast("已发送到桌面，没有出现就长按大雄图标拖快捷方式");
        } else {
            shortcutGuideSheet();
        }
    }

    /** 旧桌面兜底：INSTALL_SHORTCUT 广播（部分 vivo/国产桌面只认这个）。 */
    private boolean legacyInstallShortcut(String kind, String label) {
        try {
            Intent install = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            install.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            install.putExtra("duplicate", false);
            install.putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent(kind));
            install.putExtra(Intent.EXTRA_SHORTCUT_ICON, pawBitmap(192, true));
            sendBroadcast(install);
            Core.log("已发送 INSTALL_SHORTCUT 广播：" + kind);
            return true;
        } catch (Exception e) {
            Core.log("INSTALL_SHORTCUT 广播失败：" + e);
            return false;
        }
    }

    /** 工具页「桌面小组件」：6 款分别添加引导。 */
    private void pinWidget() {
        menuSheet("桌面小组件", DaxiongWidgets.LABELS, null, this::pinWidgetKind);
    }

    private void pinWidgetKind(int idx) {
        if (idx < 0 || idx >= DaxiongWidgets.PROVIDERS.length) return;
        Class<?> cls = DaxiongWidgets.PROVIDERS[idx];
        String label = DaxiongWidgets.LABELS[idx];
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                android.appwidget.AppWidgetManager mgr =
                        android.appwidget.AppWidgetManager.getInstance(this);
                if (mgr != null && mgr.isRequestPinAppWidgetSupported()) {
                    Intent cb = new Intent(this, ShortcutReceiver.class)
                            .setAction(ShortcutReceiver.ACTION_PINNED);
                    android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(
                            this, 8000 + idx, cb,
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    | android.app.PendingIntent.FLAG_IMMUTABLE);
                    boolean ok = mgr.requestPinAppWidget(
                            new android.content.ComponentName(this, cls), null, pi);
                    Core.log("requestPinAppWidget(" + label + ") 返回 " + ok);
                    if (ok) {
                        toast("在桌面弹窗里点添加");
                        return;
                    }
                } else {
                    Core.log("桌面不支持 requestPinAppWidget，走手动引导");
                }
            } catch (Exception e) {
                Core.log("requestPinAppWidget 失败，走手动引导：" + e);
            }
        }
        confirmSheet("手动添加桌面小组件",
                "桌面没接受自动添加。长按桌面空白处 → 小组件 / 窗口小工具 → 找到「大雄」→ 选「"
                        + label + "」拖到桌面即可。",
                "知道了", BTN_PRIMARY, null);
    }

    private void shortcutGuideSheet() {
        confirmSheet("手动添加桌面快捷方式",
                "桌面没接受自动添加。长按桌面上的大雄图标 → 出现「大雄开关 / 在线面板」→ 长按拖到桌面即可。",
                "知道了", BTN_PRIMARY, null);
    }

    // ================= 外观（工具页明显入口，壁纸+主题） =================
    private void buildAppearance(LinearLayout page) {
        subHeader(page, "壁纸与主题", 4);
        String curBg = prefs().getString("bgPreset", "0");
        boolean custom = "custom".equals(curBg);
        File bgFile = new File(getFilesDir(), "background.img");
        Bitmap customBmp = bgFile.exists() ? decodeDownsampled(bgFile) : null;

        // 顶部大预览卡：当前壁纸 + 玻璃小卡 + 电源点，所见即所得
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(glassBg(28, false));
        preview.setClipToOutline(true);
        preview.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(28));
            }
        });
        LinearLayout.LayoutParams pvLp = lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(196), 0);
        pvLp.setMargins(dp(16), dp(8), dp(16), dp(6));
        preview.setLayoutParams(pvLp);
        if (custom && customBmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(customBmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            preview.addView(iv, matchParent());
        } else {
            int idx = 0;
            try { idx = Integer.parseInt(curBg); } catch (Exception ignored) {}
            if (idx < 0 || idx >= PRESETS.length) idx = 0;
            preview.addView(new BgView(this, idx), matchParent());
        }
        View pvDim = new View(this);
        int dim = prefs().getInt("bgDim", 22);
        pvDim.setBackgroundColor(LIGHT
                ? Color.argb(dim * 255 / 100, 246, 249, 252)
                : Color.argb(dim * 255 / 100, 3, 6, 12));
        preview.addView(pvDim, matchParent());
        LinearLayout pvInner = new LinearLayout(this);
        pvInner.setOrientation(LinearLayout.VERTICAL);
        pvInner.setGravity(Gravity.CENTER);
        pvInner.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout pvBrand = hRow();
        pvBrand.setGravity(Gravity.CENTER);
        pvBrand.addView(logoView(dp(40)));
        TextView pvName = tv(displayName(), 21, TEXT, true);
        pvName.setPadding(dp(10), 0, 0, 0);
        pvBrand.addView(pvName);
        pvInner.addView(pvBrand);
        appearancePreviewGlass = new LinearLayout(this);
        ((LinearLayout) appearancePreviewGlass).setOrientation(LinearLayout.HORIZONTAL);
        ((LinearLayout) appearancePreviewGlass).setGravity(Gravity.CENTER);
        ((LinearLayout) appearancePreviewGlass).setPadding(dp(16), dp(10), dp(16), dp(10));
        appearancePreviewGlass.setBackground(glassBg(20, true));
        TextView pvDot = tv("●", 10, ACCENT, true);
        ((LinearLayout) appearancePreviewGlass).addView(pvDot);
        TextView pvTxt = tv("  已连接 · 规则 · ↓ 1.2 MB/s", 13, TEXT, true);
        ((LinearLayout) appearancePreviewGlass).addView(pvTxt);
        LinearLayout.LayoutParams pvGlassLp = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        pvGlassLp.gravity = Gravity.CENTER_HORIZONTAL;
        pvGlassLp.setMargins(0, dp(16), 0, 0);
        appearancePreviewGlass.setLayoutParams(pvGlassLp);
        pvInner.addView(appearancePreviewGlass);
        preview.addView(pvInner, matchParent());
        preview.setClickable(true);
        preview.setOnClickListener(v -> { haptic(v); pickBackground(); });
        page.addView(preview);

        LinearLayout actRow = hRow();
        actRow.setPadding(dp(16), dp(4), dp(16), 0);
        TextView pickBtn = btn("从相册换壁纸", BTN_PRIMARY, v -> pickBackground());
        pickBtn.setLayoutParams(rowLp());
        actRow.addView(pickBtn);
        TextView resetBtn = btn("恢复默认", BTN_GHOST, v -> {
            prefs().edit().putString("bgPreset", "0")
                    .putInt("bgBlur", 18).putInt("bgDim", 22).putInt("glass", 44)
                    .putInt("liquid", 88).putInt("specular", 55)
                    .putInt("bgScale", 0).putInt("bgOffX", 0).putInt("bgOffY", 0)
                    .putString("themeMode", "dark")
                    .putInt("accentColor", 0xFF2DD4BF).apply();
            ACCENT = 0xFF2DD4BF;
            applyThemePalette();
            rebuildBackground();
            toast("已恢复默认外观");
            showPage(13);
        });
        resetBtn.setLayoutParams(rowLp());
        actRow.addView(resetBtn);
        page.addView(actRow);

        // 预设壁纸
        page.addView(section("壁纸"));
        LinearLayout look = groupCard();
        String[] presetNames = {"深蓝", "纯黑", "紫夜", "青柠", "落日", "我的图片"};
        String[] presetValues = {"0", "4", "1", "2", "3", "custom"};
        int[] presetColors = {0xFF1D3557, 0xFF05070A, 0xFF3B2A5E,
                0xFF2E4A2A, 0xFF6B3428, 0xFF2A3342};
        int selBg = 0;
        for (int i = 0; i < presetValues.length; i++) {
            if (presetValues[i].equals(curBg)) selBg = i;
        }
        LinearLayout chipRow = hRow();
        chipRow.setPadding(0, dp(14), 0, dp(14));
        for (int i = 0; i < presetNames.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            FrameLayout sw = new FrameLayout(this);
            sw.setLayoutParams(lp(dp(46), dp(58), 0));
            if (idx == 5 && customBmp != null) {
                ImageView thumb = new ImageView(this);
                thumb.setImageBitmap(customBmp);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setClipToOutline(true);
                thumb.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14));
                    }
                });
                sw.addView(thumb, matchParent());
            } else {
                View fill = new View(this);
                fill.setBackground(rounded(presetColors[idx], 14, 0));
                sw.addView(fill, matchParent());
            }
            TextView check = tv(idx == selBg ? "✓" : (idx == 5 ? "＋" : ""),
                    15, Color.WHITE, true);
            check.setGravity(Gravity.CENTER);
            check.setShadowLayer(dp(3), 0, dp(1), Color.argb(160, 0, 0, 0));
            sw.addView(check, matchParent());
            if (idx == selBg) {
                View ring = new View(this);
                ring.setBackground(rounded(Color.TRANSPARENT, 14, ACCENT));
                sw.addView(ring, matchParent());
            }
            cell.addView(sw);
            TextView nm = tv(presetNames[idx], 11,
                    idx == selBg ? ACCENT : SUBTEXT, idx == selBg);
            nm.setPadding(0, dp(6), 0, 0);
            cell.addView(nm);
            cell.setClickable(true);
            cell.setOnClickListener(v -> {
                haptic(v);
                if ("custom".equals(presetValues[idx])) {
                    if (customBmp != null && !custom) {
                        prefs().edit().putString("bgPreset", "custom").apply();
                        rebuildBackground();
                        showPage(13);
                    } else {
                        pickBackground();
                    }
                } else {
                    prefs().edit().putString("bgPreset", presetValues[idx]).apply();
                    rebuildBackground();
                    showPage(13);
                }
            });
            chipRow.addView(cell);
        }
        look.addView(chipRow);
        look.addView(rowDivider());
        look.addView(sliderRow("压暗", "bgDim", 22, this::updateDim));
        if (custom) {
            look.addView(rowDivider());
            look.addView(sliderRowRange("壁纸缩放", "bgScale", 0, 0, 80, "%",
                    this::applyWallpaperTransform));
            look.addView(rowDivider());
            look.addView(sliderRowRange("左右位置", "bgOffX", 0, -50, 50, "",
                    this::applyWallpaperTransform));
            look.addView(rowDivider());
            look.addView(sliderRowRange("上下位置", "bgOffY", 0, -50, 50, "",
                    this::applyWallpaperTransform));
        }
        page.addView(look);

        // 液态玻璃：预设 + 强度/高光/不透明度/背景模糊，拖动实时预览
        page.addView(section("液态玻璃"));
        LinearLayout liquidCard = groupCard();
        LinearLayout presetLabRow = hRow();
        presetLabRow.setPadding(0, dp(14), 0, dp(2));
        presetLabRow.addView(tv("风格", 15, TEXT, false));
        liquidCard.addView(presetLabRow);
        String[] liquidNames = {"毛玻璃", "均衡", "真液态"};
        int[][] liquidPresets = {
                {15, 20, 72, 62},   // 液态, 高光, 不透明度, 背景模糊
                {60, 42, 54, 28},
                {88, 55, 44, 18}};
        int curLiquid = liquidVal();
        int selLiquid = curLiquid <= 35 ? 0 : curLiquid <= 78 ? 1 : 2;
        LinearLayout liquidSeg = segmented(liquidNames, selLiquid, idx -> {
            int[] v = liquidPresets[idx];
            prefs().edit().putInt("liquid", v[0]).putInt("specular", v[1])
                    .putInt("glass", v[2]).putInt("bgBlur", v[3]).apply();
            applyBlur();
            DaxiongWidgets.updateAll(this);
            showPage(13);
        });
        LinearLayout.LayoutParams liquidSegLp = fullLp(4);
        liquidSegLp.setMargins(0, dp(4), 0, dp(10));
        liquidSeg.setLayoutParams(liquidSegLp);
        liquidCard.addView(liquidSeg);
        liquidCard.addView(rowDivider());
        liquidCard.addView(sliderRow("液态强度", "liquid", 88, () -> showPage(13)));
        liquidCard.addView(rowDivider());
        liquidCard.addView(sliderRow("高光", "specular", 55, () -> showPage(13)));
        liquidCard.addView(rowDivider());
        liquidCard.addView(sliderRow("不透明度", "glass", 44, () -> showPage(13)));
        liquidCard.addView(rowDivider());
        liquidCard.addView(sliderRow("背景模糊", "bgBlur", 18, this::applyBlur));
        page.addView(liquidCard);

        // 主题：深浅模式 + 主题色 + 主题色
        page.addView(section("主题"));
        LinearLayout themeCard = groupCard();
        LinearLayout modeRow = hRow();
        modeRow.setPadding(0, dp(14), 0, dp(6));
        TextView modeLab = tv("深浅模式", 15, TEXT, false);
        modeLab.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeRow.addView(modeLab);
        themeCard.addView(modeRow);
        String[] modeNames = {"深色", "浅色", "跟随系统"};
        String[] modeKeys = {"dark", "light", "system"};
        int selMode = 0;
        for (int i = 0; i < modeKeys.length; i++) {
            if (modeKeys[i].equals(prefs().getString("themeMode", "dark"))) selMode = i;
        }
        LinearLayout seg = segmented(modeNames, selMode, idx -> {
            prefs().edit().putString("themeMode", modeKeys[idx]).apply();
            applyThemePalette();
            rebuildBackground();
            showPage(13);
        });
        LinearLayout.LayoutParams segLp = fullLp(4);
        segLp.setMargins(0, dp(4), 0, dp(12));
        seg.setLayoutParams(segLp);
        themeCard.addView(seg);
        themeCard.addView(rowDivider());
        LinearLayout colorLabRow = hRow();
        colorLabRow.setPadding(0, dp(14), 0, dp(2));
        colorLabRow.addView(tv("主题色", 15, TEXT, false));
        themeCard.addView(colorLabRow);
        String[] themeNames = {"青绿", "天蓝", "紫罗兰", "琥珀",
                "玫红", "薄荷", "珊瑚", "靛蓝"};
        int[] themeColors = {0xFF2DD4BF, 0xFF38BDF8, 0xFFA78BFA, 0xFFF5B544,
                0xFFFB7185, 0xFF4ADE80, 0xFFFF7A59, 0xFF818CF8};
        LinearLayout themeRow = hRow();
        themeRow.setPadding(0, dp(10), 0, dp(14));
        for (int i = 0; i < themeNames.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            boolean sel = ACCENT == themeColors[idx];
            TextView dot = tv(sel ? "✓" : "", 14, Color.WHITE, true);
            dot.setGravity(Gravity.CENTER);
            dot.setLayoutParams(lp(dp(36), dp(36), 0));
            dot.setBackground(rounded(themeColors[idx], 18,
                    sel ? (LIGHT ? 0xFF334155 : Color.WHITE)
                            : Color.argb(40, 128, 140, 160)));
            cell.addView(dot);
            TextView nm = tv(themeNames[idx], 10, sel ? ACCENT : SUBTEXT, sel);
            nm.setPadding(0, dp(5), 0, 0);
            cell.addView(nm);
            cell.setClickable(true);
            cell.setOnClickListener(v -> {
                haptic(v);
                ACCENT = themeColors[idx];
                prefs().edit().putInt("accentColor", ACCENT).apply();
                rebuildBackground();
                showPage(13);
            });
            themeRow.addView(cell);
        }
        themeCard.addView(themeRow);
        page.addView(themeCard);
    }

    void stylePresetChips(List<TextView> chips, int selected) {
        for (int i = 0; i < chips.size(); i++) {
            TextView chip = chips.get(i);
            boolean sel = i == selected;
            chip.setTextColor(sel ? ACCENT : SUBTEXT);
            chip.setTypeface(sel ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    : Typeface.DEFAULT);
            chip.setBackground(sel
                    ? rounded(Color.argb(38, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)), 14,
                            Color.argb(120, Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)))
                    : glassBg(14, false));
        }
    }

    String perAppModeLabel() {
        String mode = prefs().getString("perAppMode", "all");
        int n = prefs().getStringSet("perAppList", Collections.emptySet()).size();
        if ("only".equals(mode)) return "仅选中 · " + n + " 个";
        if ("bypass".equals(mode)) return "选中绕过 · " + n + " 个";
        return "全部";
    }

    private void requestBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                toast("请在系统设置里找电池优化");
            }
        }
    }

    /** 请求把熊爪磁贴加到下拉快捷设置（Android 13+ 弹窗；失败/低版本给明确手动引导）。 */
    private void requestAddTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                android.app.StatusBarManager sbm =
                        (android.app.StatusBarManager) getSystemService(STATUS_BAR_SERVICE);
                if (sbm != null) {
                    // 图标用位图：矢量图在部分国产 ROM 的添加弹窗里会被拒
                    Bitmap paw = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(paw);
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    paint.setColor(Color.WHITE);
                    c.drawOval(new RectF(24, 48, 72, 84), paint);
                    c.drawOval(new RectF(12, 30, 30, 52), paint);
                    c.drawOval(new RectF(39, 18, 57, 42), paint);
                    c.drawOval(new RectF(66, 30, 84, 52), paint);
                    sbm.requestAddTileService(
                            new android.content.ComponentName(this, DaxiongTileService.class),
                            "大雄",
                            android.graphics.drawable.Icon.createWithBitmap(paw),
                            getMainExecutor(),
                            result -> {
                                Core.log("requestAddTileService 结果=" + result);
                                if (result == android.app.StatusBarManager
                                        .TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                                    toast("熊爪磁贴已添加，下拉就能开关");
                                } else if (result == android.app.StatusBarManager
                                        .TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                    toast("熊爪磁贴已经在快捷设置里了");
                                } else if (result == android.app.StatusBarManager
                                        .TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS) {
                                    toast("正在添加，别重复点");
                                } else {
                                    tileGuideSheet();
                                }
                            });
                    return;
                }
            } catch (Exception e) {
                Core.log("requestAddTileService 失败：" + e);
            }
        }
        tileGuideSheet();
    }

    private void tileGuideSheet() {
        confirmSheet("手动添加熊爪磁贴",
                "系统没接受自动添加。下拉通知栏 → 点编辑（铅笔）→ 在全部磁贴里找「大雄」熊爪 → 拖到上方快捷设置区。",
                "再试一次", BTN_PRIMARY, this::requestAddTile);
    }

    private void pickBackground() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        startActivityForResult(i, REQ_BG);
    }

    /** 滑杆：拖动时实时生效（压暗/模糊不重建整页），玻璃松手后刷新。 */
    private LinearLayout sliderRow(String name, String prefKey, int def, Runnable onDone) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(13), 0, dp(11));
        LinearLayout labelRow = hRow();
        TextView lab = tv(name, 15, TEXT, false);
        lab.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        labelRow.addView(lab);
        TextView val = tv(String.valueOf(prefs().getInt(prefKey, def)), 13, SUBTEXT, false);
        labelRow.addView(val);
        row.addView(labelRow);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(prefs().getInt(prefKey, def));
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(
                ColorStateList.valueOf(Color.argb(48, 255, 255, 255)));
        bar.setPadding(dp(2), dp(10), dp(2), 0);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                val.setText(String.valueOf(p));
                prefs().edit().putInt(prefKey, p).apply();
                if ("bgDim".equals(prefKey)) updateDim();
                else if ("bgBlur".equals(prefKey)) applyBlur();
                else if (("glass".equals(prefKey) || "liquid".equals(prefKey)
                        || "specular".equals(prefKey))
                        && appearancePreviewGlass != null) {
                    appearancePreviewGlass.setBackground(glassBg(20, true));
                    if ("liquid".equals(prefKey)) applyBlur();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                if ("glass".equals(prefKey) || "liquid".equals(prefKey)
                        || "specular".equals(prefKey)) {
                    DaxiongWidgets.updateAll(MainActivity.this);
                    onDone.run();
                }
            }
        });
        row.addView(bar);
        return row;
    }

    /** 带范围的滑杆（壁纸缩放/位移），拖动实时生效。 */
    private LinearLayout sliderRowRange(String name, String prefKey, int def,
                                        int min, int max, String suffix,
                                        Runnable onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(13), 0, dp(11));
        LinearLayout labelRow = hRow();
        TextView lab = tv(name, 15, TEXT, false);
        lab.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        labelRow.addView(lab);
        int cur = Math.max(min, Math.min(max, prefs().getInt(prefKey, def)));
        TextView val = tv(cur + suffix, 13, SUBTEXT, false);
        labelRow.addView(val);
        row.addView(labelRow);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(cur - min);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(
                ColorStateList.valueOf(Color.argb(48, 128, 140, 160)));
        bar.setPadding(dp(2), dp(10), dp(2), 0);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int v = p + min;
                val.setText(v + suffix);
                prefs().edit().putInt(prefKey, v).apply();
                onChange.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        row.addView(bar);
        return row;
    }

    void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { toast("打不开链接"); }
    }

    // ================= 在线面板（Clash Mi 式） =================
    /** 流量曲线：下行主题色、上行琥珀，近 60 秒。 */
    class TrafficChart extends View {
        TrafficChart(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1));
            p.setColor(Color.argb(24, 255, 255, 255));
            for (int i = 1; i <= 3; i++) {
                float y = h * i / 4f;
                canvas.drawLine(0, y, w, y, p);
            }
            long max = 1024;
            for (Long v : histDown) max = Math.max(max, v);
            for (Long v : histUp) max = Math.max(max, v);
            drawLine(canvas, histDown, max, ACCENT, w, h);
            drawLine(canvas, histUp, max, AMBER, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(FAINT);
            p.setTextSize(dp(10));
            canvas.drawText("峰值 " + Core.fmtSpeed(max), dp(2), dp(12), p);
        }
        private void drawLine(Canvas canvas, java.util.ArrayDeque<Long> data,
                              long max, int color, int w, int h) {
            if (data.size() < 2) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(color);
            Path path = new Path();
            int i = 0;
            for (Long v : data) {
                float x = w * i / 59f;
                float y = h - dp(6) - (h - dp(24)) * (v / (float) max);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                i++;
            }
            // 曲线下淡填充
            Path fill = new Path(path);
            fill.lineTo(w * (i - 1) / 59f, h);
            fill.lineTo(0, h);
            fill.close();
            Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
            fp.setStyle(Paint.Style.FILL);
            fp.setColor(Color.argb(26, Color.red(color), Color.green(color),
                    Color.blue(color)));
            canvas.drawPath(fill, fp);
            canvas.drawPath(path, p);
        }
    }

    private void buildPanel(LinearLayout page) {
        subHeader(page, "在线面板", 4);
        boolean running = Core.isRunning(this);
        String mode = prefs().getString("mode", "rule");
        String modeLabel = "global".equals(mode) ? "全局"
                : "direct".equals(mode) ? "直连" : "规则";
        String node = prefs().getString("node", "");

        LinearLayout status = card(running);
        LinearLayout sRow = hRow();
        TextView dot = tv("●", 10, running ? ACCENT : FAINT, false);
        dot.setPadding(0, 0, dp(8), 0);
        sRow.addView(dot);
        TextView sText = tv(running ? "已连接" : "未连接", 16,
                running ? ACCENT : SUBTEXT, true);
        sText.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sRow.addView(sText);
        sRow.addView(tv(modeLabel + "模式", 13, SUBTEXT, false));
        status.addView(sRow);
        TextView nodeText = ellipsize(tv(node.isEmpty() ? "未选节点" : flagName(node),
                14, TEXT, false));
        nodeText.setPadding(0, dp(8), 0, 0);
        status.addView(nodeText);
        panelSpeedView = tv("↓ —   ↑ —", 15, TEXT, true);
        panelSpeedView.setPadding(0, dp(8), 0, 0);
        status.addView(panelSpeedView);
        panelTotalView = sub("本次 ↓ — · ↑ —");
        panelTotalView.setPadding(0, dp(5), 0, 0);
        status.addView(panelTotalView);
        // 出口/公网 IP：与仪表盘共用同一份结果，点按刷新
        panelExitIpView = ellipsize(tv(exitIpLabel() + "  " + exitIpText,
                14, TEXT, true));
        panelExitIpView.setPadding(0, dp(9), 0, dp(2));
        panelExitIpView.setClickable(true);
        panelExitIpView.setOnClickListener(v -> { haptic(v); queryExitIp(true); });
        status.addView(panelExitIpView);
        page.addView(status);
        renderExitIp();
        maybeQueryExitIp();

        LinearLayout chartCard = card();
        chartCard.addView(tv("流量", 13, SUBTEXT, true));
        chartView = new TrafficChart(this);
        LinearLayout.LayoutParams chartLp = fullLp(8);
        chartLp.height = dp(130);
        chartView.setLayoutParams(chartLp);
        chartCard.addView(chartView);
        page.addView(chartCard);

        // 订阅信息面板
        JSONObject active = Core.activeProfile(this);
        if (active != null) {
            LinearLayout sub = card();
            sub.addView(tv("订阅", 13, SUBTEXT, true));
            TextView nm = ellipsize(tv(active.optString("name"), 15, TEXT, true));
            nm.setPadding(0, dp(7), 0, 0);
            sub.addView(nm);
            long total = active.optLong("subTotal", -1);
            if (total > 0) {
                long used = Math.max(0, active.optLong("subUpload"))
                        + Math.max(0, active.optLong("subDownload"));
                TextView usage = sub("已用 " + Core.fmtBytes(used) + " / "
                        + Core.fmtBytes(total) + " · 剩 "
                        + Core.fmtBytes(Math.max(0, total - used)));
                usage.setPadding(0, dp(6), 0, 0);
                sub.addView(usage);
                ProgressBar bar = new ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                bar.setMax(1000);
                bar.setProgress((int) Math.min(1000, used * 1000 / total));
                bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
                bar.setProgressBackgroundTintList(
                        ColorStateList.valueOf(Color.argb(40, 255, 255, 255)));
                LinearLayout.LayoutParams barLp = fullLp(8);
                barLp.height = dp(5);
                bar.setLayoutParams(barLp);
                sub.addView(bar);
                long expire = active.optLong("subExpire", -1);
                if (expire > 0) {
                    TextView exp = sub("到期 " + new SimpleDateFormat("yyyy-MM-dd",
                            Locale.CHINA).format(new Date(expire * 1000)));
                    exp.setPadding(0, dp(7), 0, 0);
                    sub.addView(exp);
                }
            } else {
                TextView meta = sub(active.optInt("nodeCount") + " 个节点");
                meta.setPadding(0, dp(6), 0, 0);
                sub.addView(meta);
            }
            page.addView(sub);
        }

        LinearLayout stats = card();
        stats.addView(tv("连接与规则命中", 13, SUBTEXT, true));
        panelConnView = sub(running ? "读取中…" : "未连接");
        panelConnView.setPadding(0, dp(8), 0, 0);
        stats.addView(panelConnView);
        panelRuleView = sub("");
        panelRuleView.setPadding(0, dp(5), 0, 0);
        panelRuleView.setLineSpacing(dp(3), 1f);
        stats.addView(panelRuleView);
        LinearLayout btnRow = hRow();
        btnRow.setPadding(0, dp(12), 0, 0);
        TextView goConn = btn("连接列表", BTN_GHOST, v -> showPage(3));
        goConn.setLayoutParams(rowLp());
        btnRow.addView(goConn);
        TextView goGroups = btn("策略组", BTN_GHOST, v -> showPage(14));
        goGroups.setLayoutParams(rowLp());
        btnRow.addView(goGroups);
        stats.addView(btnRow);
        page.addView(stats);
        updatePanelDynamic();
        refreshPanelStats();
    }

    private void updatePanelDynamic() {
        if (tab != 15 || panelSpeedView == null) return;
        maybeQueryExitIp();
        if (Core.isRunning(this)) {
            long[] t = Core.traffic();
            histDown.addLast(t[1]);
            histUp.addLast(t[0]);
            while (histDown.size() > 60) histDown.removeFirst();
            while (histUp.size() > 60) histUp.removeFirst();
            panelSpeedView.setText("↓ " + Core.fmtSpeed(t[1])
                    + "   ↑ " + Core.fmtSpeed(t[0]));
            if (panelTotalView != null) {
                panelTotalView.setText("本次 ↓ " + Core.fmtBytes(t[3])
                        + " · ↑ " + Core.fmtBytes(t[2]));
            }
            if (tick % 3 == 0) refreshPanelStats();
        } else {
            panelSpeedView.setText("↓ —   ↑ —");
        }
        if (chartView != null) chartView.invalidate();
    }

    private void refreshPanelStats() {
        if (tab != 15 || panelConnView == null || !Core.isRunning(this)) return;
        new Thread(() -> {
            JSONArray conns = Core.connections(this);
            Map<String, Integer> rules = new HashMap<>();
            Map<String, Integer> outs = new HashMap<>();
            for (int i = 0; i < conns.length(); i++) {
                JSONObject conn = conns.optJSONObject(i);
                if (conn == null) continue;
                String rule = conn.optString("rule");
                if (!rule.isEmpty()) rules.put(rule, rules.getOrDefault(rule, 0) + 1);
                JSONArray chains = conn.optJSONArray("chains");
                if (chains != null && chains.length() > 0) {
                    String out = chains.optString(chains.length() - 1);
                    outs.put(out, outs.getOrDefault(out, 0) + 1);
                }
            }
            handler.post(() -> {
                if (tab != 15 || panelConnView == null) return;
                panelConnView.setText(conns.length() + " 条连接");
                StringBuilder sb = new StringBuilder();
                List<Map.Entry<String, Integer>> ruleList =
                        new ArrayList<>(rules.entrySet());
                ruleList.sort((a, b) -> b.getValue() - a.getValue());
                for (int i = 0; i < Math.min(4, ruleList.size()); i++) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(ruleList.get(i).getKey())
                            .append(" ×").append(ruleList.get(i).getValue());
                }
                List<Map.Entry<String, Integer>> outList =
                        new ArrayList<>(outs.entrySet());
                outList.sort((a, b) -> b.getValue() - a.getValue());
                for (int i = 0; i < Math.min(3, outList.size()); i++) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append("→ ").append(flagName(outList.get(i).getKey()))
                            .append(" ×").append(outList.get(i).getValue());
                }
                if (panelRuleView != null) panelRuleView.setText(sb.toString());
            });
        }).start();
    }

    // ================= 策略组（策略组视图） =================
    private void buildGroups(LinearLayout page) {
        subHeader(page, "策略组", 4);
        String yaml = Core.activeYaml(this);
        if (yaml == null) {
            LinearLayout c = card();
            c.addView(sub("还没有配置"));
            page.addView(c);
            return;
        }
        List<Core.Group> groups = Core.parseGroups(yaml);
        if (groups.isEmpty()) {
            LinearLayout c = card();
            c.addView(sub("这个配置没有策略组"));
            page.addView(c);
            return;
        }
        String main = Core.detectGroup(yaml);
        Map<String, TextView> nowViews = new HashMap<>();
        for (Core.Group g : groups) {
            boolean isMain = g.name.equals(main);
            LinearLayout row = card(isMain);
            LinearLayout top = hRow();
            TextView name = ellipsize(tv(g.name, 15, TEXT, true));
            name.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(name);
            top.addView(tv(groupTypeLabel(g.type), 12, ACCENT, true));
            row.addView(top);
            String manual = Core.groupSelection(this, g.name);
            String now = !manual.isEmpty() ? manual
                    : isMain && !prefs().getString("node", "").isEmpty()
                            ? prefs().getString("node", "")
                            : g.members.isEmpty() ? "—" : g.members.get(0);
            TextView nowView = ellipsize(tv("当前 " + flagName(now), 13, SUBTEXT, false));
            nowView.setPadding(0, dp(6), dp(8), 0);
            row.addView(nowView);
            nowViews.put(g.name, nowView);
            TextView meta = sub(g.members.size() + " 个成员"
                    + ("select".equalsIgnoreCase(g.type) ? " · 点选切换" : ""));
            meta.setPadding(0, dp(4), 0, 0);
            row.addView(meta);
            row.setClickable(true);
            row.setOnClickListener(v -> { haptic(v); groupMembersSheet(g); });
            page.addView(row);
        }
        // 核心已下发时用 getProxies 的 now 校正显示（真值）
        if (Core.isCoreSetup()) {
            new Thread(() -> {
                JSONObject proxies = Core.proxiesNow(this);
                handler.post(() -> {
                    if (tab != 14) return;
                    for (Map.Entry<String, TextView> e : nowViews.entrySet()) {
                        JSONObject info = proxies.optJSONObject(e.getKey());
                        if (info != null && !info.optString("now").isEmpty()) {
                            e.getValue().setText("当前 "
                                    + flagName(info.optString("now")));
                        }
                    }
                });
            }).start();
        }
    }

    private String groupTypeLabel(String type) {
        if (type == null) return "";
        switch (type.toLowerCase(Locale.ROOT)) {
            case "select": return "手动";
            case "url-test": return "自动测速";
            case "fallback": return "故障转移";
            case "load-balance": return "负载均衡";
            case "relay": return "链式中继";
            default: return type;
        }
    }

    private void groupMembersSheet(Core.Group g) {
        boolean selectable = "select".equalsIgnoreCase(g.type);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        String manual = Core.groupSelection(this, g.name);
        String node = prefs().getString("node", "");
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < g.members.size(); i++) {
            String member = g.members.get(i);
            if (i > 0) list.addView(rowDivider());
            LinearLayout row = hRow();
            row.setPadding(dp(6), dp(13), dp(6), dp(13));
            boolean sel = member.equals(manual) || member.equals(node);
            TextView label = ellipsize(tv(flagName(member), 15,
                    sel ? ACCENT : TEXT, sel));
            label.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label);
            Integer d = delays.get(member);
            if (d != null) {
                TextView pill = tv(d > 0 ? d + " ms" : "超时", 12,
                        d > 0 ? GREEN : RED, true);
                pill.setPadding(0, 0, dp(8), 0);
                row.addView(pill);
            }
            if (sel) row.addView(tv("✓", 15, ACCENT, true));
            if (selectable) {
                row.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                        rounded(Color.WHITE, 14, 0)));
                row.setClickable(true);
                row.setOnClickListener(v -> {
                    haptic(v);
                    if (holder[0] != null) holder[0].dismiss();
                    String profileId = prefs().getString("activeProfile", "");
                    new Thread(() -> {
                        Core.selectGroupMember(this, profileId, g.name, member);
                        handler.postDelayed(this::maybeQueryExitIp, 800);
                    }).start();
                    toast(g.name + " → " + member);
                    showPage(14);
                });
            }
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollLp = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(420), 0);
        scroll.setLayoutParams(scrollLp);
        holder[0] = sheet(g.name + " · " + groupTypeLabel(g.type), scroll,
                null, BTN_PRIMARY, null);
    }

    // ================= 自定义规则（Clash Mi 覆写） =================
    private void buildCustomRules(LinearLayout page) {
        subHeader(page, "自定义规则", 4);
        List<String> rules = Core.customRules(this);
        if (rules.isEmpty()) {
            LinearLayout c = card();
            c.addView(sub("还没有自定义规则，添加后优先于订阅规则"));
            page.addView(c);
        } else {
            LinearLayout list = groupCard();
            for (int i = 0; i < rules.size(); i++) {
                final int idx = i;
                String rule = rules.get(i);
                if (i > 0) list.addView(rowDivider());
                LinearLayout row = hRow();
                row.setPadding(0, dp(13), 0, dp(13));
                row.setMinimumHeight(dp(52));
                TextView label = ellipsize(tv(ruleLabel(rule), 14, TEXT, false));
                label.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(label);
                TextView del = tv("✕", 15, RED, true);
                del.setGravity(Gravity.CENTER);
                del.setLayoutParams(lp(dp(40), dp(40), 0));
                del.setClickable(true);
                del.setOnClickListener(v -> {
                    haptic(v);
                    List<String> next = Core.customRules(this);
                    if (idx < next.size()) next.remove(idx);
                    Core.saveCustomRules(this, next);
                    applyConfigChange("规则已删除");
                    showPage(16);
                });
                row.addView(del);
                list.addView(row);
            }
            page.addView(list);
        }
        TextView add = btn("＋ 添加规则", BTN_PRIMARY, v -> addRuleSheet());
        LinearLayout.LayoutParams addLp = fullLp(14);
        addLp.setMargins(dp(16), dp(14), dp(16), 0);
        add.setLayoutParams(addLp);
        page.addView(add);
    }

    private String ruleLabel(String rule) {
        String[] parts = rule.split(",", 3);
        if (parts.length < 3) return rule;
        String type = parts[0];
        String target = "DIRECT".equals(parts[2]) ? "直连"
                : "REJECT".equals(parts[2]) ? "拦截" : "走节点";
        String kind = type.contains("DOMAIN-SUFFIX") ? "域名后缀"
                : type.contains("DOMAIN-KEYWORD") ? "域名关键词"
                : type.contains("DOMAIN") ? "域名"
                : type.contains("IP-CIDR") ? "IP 段"
                : type.contains("GEOIP") ? "地区" : type;
        return kind + " " + parts[1] + " → " + target;
    }

    private void addRuleSheet() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        String[] types = {"域名后缀", "域名", "关键词", "IP 段"};
        String[] typeKeys = {"DOMAIN-SUFFIX", "DOMAIN", "DOMAIN-KEYWORD", "IP-CIDR"};
        final int[] typeSel = {0};
        form.addView(segmented(types, 0, idx -> typeSel[0] = idx));
        EditText value = input("example.com", false);
        value.setLayoutParams(fullLp(12));
        form.addView(value);
        String[] targets = {"走节点", "直连", "拦截"};
        final int[] targetSel = {0};
        LinearLayout targetRow = segmented(targets, 0, idx -> targetSel[0] = idx);
        targetRow.setLayoutParams(fullLp(12));
        form.addView(targetRow);
        sheet("添加规则", form, "添加", BTN_PRIMARY, () -> {
            String v = value.getText().toString().trim()
                    .replace(",", "").replace(" ", "");
            if (v.isEmpty()) { toast("先填域名或 IP 段"); return; }
            String type = typeKeys[typeSel[0]];
            if ("IP-CIDR".equals(type) && !v.contains("/")) v = v + "/32";
            String yaml = Core.activeYaml(this);
            String target = targetSel[0] == 1 ? "DIRECT"
                    : targetSel[0] == 2 ? "REJECT"
                    : yaml != null ? Core.detectGroup(yaml) : "GLOBAL";
            List<String> rules = Core.customRules(this);
            rules.add(0, type + "," + v + "," + target);
            Core.saveCustomRules(this, rules);
            applyConfigChange("规则已添加");
            showPage(16);
        });
    }

    /** 规则/链式/编辑配置后热重载核心。 */
    private void applyConfigChange(String okMsg) {
        new Thread(() -> {
            String err = Core.reloadIfSetup(this);
            handler.post(() -> toast(err == null ? okMsg : err));
        }).start();
    }

    // ================= 链式代理 =================
    private void buildChain(LinearLayout page) {
        subHeader(page, "链式代理", 4);
        String yaml = Core.activeYaml(this);
        LinearLayout c = groupCard();
        c.addView(switchRow("开启链式代理",
                prefs().getBoolean("chainEnabled", false), (b, checked) -> {
                    prefs().edit().putBoolean("chainEnabled", checked).apply();
                    applyConfigChange(checked ? "链式代理已开" : "链式代理已关");
                    showPage(17);
                }));
        c.addView(rowDivider());
        String front = prefs().getString("chainFront", "");
        String landing = prefs().getString("chainLanding", "");
        c.addView(linkRow("前置节点", front.isEmpty() ? "未选" : front,
                v -> pickNodeSheet("前置节点", yaml, name -> {
                    if (name.equals(prefs().getString("chainLanding", ""))) {
                        toast("前置和落地不能是同一个");
                        return;
                    }
                    prefs().edit().putString("chainFront", name).apply();
                    applyConfigChange("前置节点已设");
                    showPage(17);
                })));
        c.addView(rowDivider());
        c.addView(linkRow("落地节点", landing.isEmpty() ? "未选" : landing,
                v -> pickNodeSheet("落地节点", yaml, name -> {
                    if (name.equals(prefs().getString("chainFront", ""))) {
                        toast("前置和落地不能是同一个");
                        return;
                    }
                    // 落地节点不等于当前选中节点，不写 node，防串台
                    prefs().edit().putString("chainLanding", name).apply();
                    applyConfigChange("落地节点已设");
                    showPage(17);
                })));
        page.addView(c);
        TextView hint = sub("流量先经前置节点，再到落地节点出口");
        hint.setPadding(dp(20), dp(12), dp(20), 0);
        page.addView(hint);
    }

    private void pickNodeSheet(String title, String yaml,
                               java.util.function.Consumer<String> onPick) {
        if (yaml == null) { toast("还没有配置"); return; }
        List<Core.Node> nodes = Core.parseNodes(yaml);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < nodes.size(); i++) {
            Core.Node n = nodes.get(i);
            if (i > 0) list.addView(rowDivider());
            TextView row = ellipsize(tv(flagName(n.name), 15, TEXT, false));
            row.setPadding(dp(6), dp(13), dp(6), dp(13));
            row.setBackground(ripple(rounded(Color.TRANSPARENT, 14, 0),
                    rounded(Color.WHITE, 14, 0)));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                haptic(v);
                if (holder[0] != null) holder[0].dismiss();
                onPick.accept(n.name);
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        scroll.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(420), 0));
        holder[0] = sheet(title, scroll, null, BTN_PRIMARY, null);
    }

    // ================= 备份与恢复（大雄式） =================
    private void buildBackup(LinearLayout page) {
        subHeader(page, "备份与恢复", 4);
        LinearLayout c = groupCard();
        c.addView(linkRow("导出备份", Core.profiles(this).length() + " 个配置", v -> {
            pendingBackup = buildBackupJson();
            if (pendingBackup == null) { toast("备份失败"); return; }
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, "daxiong-backup.json");
            startActivityForResult(i, REQ_BACKUP_OUT);
        }));
        c.addView(rowDivider());
        c.addView(linkRow("从备份恢复", null, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, REQ_BACKUP_IN);
        }));
        page.addView(c);
        TextView hint = sub("备份含全部配置、订阅链接和设置，不含背景图");
        hint.setPadding(dp(20), dp(12), dp(20), 0);
        page.addView(hint);
        page.addView(section("WebDAV 同步"));
        LinearLayout dav = card();
        EditText davUrl = input("WebDAV 地址（如 https://dav.example.com/daxiong.json）",
                false);
        davUrl.setText(prefs().getString("webdavUrl", ""));
        EditText davUser = input("用户名", false);
        davUser.setText(prefs().getString("webdavUser", ""));
        davUser.setLayoutParams(fullLp(10));
        EditText davPass = input("密码", false);
        davPass.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        davPass.setText(prefs().getString("webdavPass", ""));
        davPass.setLayoutParams(fullLp(10));
        dav.addView(davUrl);
        dav.addView(davUser);
        dav.addView(davPass);
        LinearLayout davBtns = new LinearLayout(this);
        davBtns.setOrientation(LinearLayout.HORIZONTAL);
        davBtns.setPadding(0, dp(12), 0, 0);
        TextView up = btn("上传到 WebDAV", BTN_PRIMARY,
                v -> webdavTransfer(davUrl, davUser, davPass, true));
        up.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView down = btn("从 WebDAV 恢复", BTN_GHOST,
                v -> webdavTransfer(davUrl, davUser, davPass, false));
        LinearLayout.LayoutParams downLp =
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        downLp.setMargins(dp(10), 0, 0, 0);
        down.setLayoutParams(downLp);
        davBtns.addView(up);
        davBtns.addView(down);
        dav.addView(davBtns);
        page.addView(dav);
    }

    private void webdavTransfer(EditText urlIn, EditText userIn,
                                EditText passIn, boolean upload) {
        String url = urlIn.getText().toString().trim();
        String user = userIn.getText().toString().trim();
        String pass = passIn.getText().toString();
        if (!url.startsWith("http")) { toast("WebDAV 地址不对"); return; }
        prefs().edit().putString("webdavUrl", url)
                .putString("webdavUser", user)
                .putString("webdavPass", pass).apply();
        toast(upload ? "上传中…" : "下载中…");
        new Thread(() -> {
            String msg;
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        new java.net.URL(url).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                if (!user.isEmpty()) {
                    String auth = android.util.Base64.encodeToString(
                            (user + ":" + pass).getBytes(StandardCharsets.UTF_8),
                            android.util.Base64.NO_WRAP);
                    conn.setRequestProperty("Authorization", "Basic " + auth);
                }
                if (upload) {
                    String json = buildBackupJson();
                    if (json == null) throw new Exception("备份生成失败");
                    byte[] body = json.getBytes(StandardCharsets.UTF_8);
                    conn.setRequestMethod("PUT");
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setFixedLengthStreamingMode(body.length);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(body);
                    }
                    int code = conn.getResponseCode();
                    msg = (code >= 200 && code < 300)
                            ? "已上传到 WebDAV" : "上传失败（HTTP " + code + "）";
                } else {
                    conn.setRequestMethod("GET");
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        msg = "下载失败（HTTP " + code + "）";
                    } else {
                        String json;
                        try (InputStream in = conn.getInputStream()) {
                            json = new String(readAll(in), StandardCharsets.UTF_8);
                        }
                        handler.post(() -> confirmSheet("从 WebDAV 恢复",
                                "会覆盖当前配置和设置，确定吗？", "恢复",
                                BTN_PRIMARY, () -> restoreBackup(json)));
                        return;
                    }
                }
            } catch (Exception e) {
                msg = (upload ? "上传失败：" : "下载失败：") + e.getMessage();
            }
            String result = msg;
            handler.post(() -> toast(result));
        }, "daxiong-webdav").start();
    }

    private byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private String buildBackupJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "daxiong");
            root.put("version", Core.APP_VERSION);
            JSONArray profiles = new JSONArray();
            JSONArray arr = Core.profiles(this);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                JSONObject copy = new JSONObject(p.toString());
                String yaml = Core.profileYaml(this, p.optString("id"));
                copy.put("yaml", yaml == null ? "" : yaml);
                profiles.put(copy);
            }
            root.put("profiles", profiles);
            JSONObject settings = new JSONObject();
            String[] strKeys = {"activeProfile", "node", "group", "mode", "stack2",
                    "perAppMode", "bgPreset", "groupSelections", "profileNodes",
                    "groupSelectionsByProfile", "customRules",
                    "chainFront", "chainLanding"};
            for (String k : strKeys) {
                String v = prefs().getString(k, null);
                if (v != null) settings.put(k, v);
            }
            settings.put("autoUpdateHours", prefs().getInt("autoUpdateHours", 0));
            settings.put("bgBlur", prefs().getInt("bgBlur", 18));
            settings.put("bgDim", prefs().getInt("bgDim", 22));
            settings.put("glass", prefs().getInt("glass", 44));
            settings.put("liquid", prefs().getInt("liquid", 88));
            settings.put("specular", prefs().getInt("specular", 55));
            settings.put("themeMode", prefs().getString("themeMode", "dark"));
            settings.put("bgScale", prefs().getInt("bgScale", 0));
            settings.put("bgOffX", prefs().getInt("bgOffX", 0));
            settings.put("bgOffY", prefs().getInt("bgOffY", 0));
            settings.put("accentColor", prefs().getInt("accentColor", 0xFF2DD4BF));
            settings.put("ipv6", prefs().getBoolean("ipv6", true));
            settings.put("autoPick", prefs().getBoolean("autoPick", false));
            settings.put("chainEnabled", prefs().getBoolean("chainEnabled", false));
            JSONArray perApp = new JSONArray();
            for (String pkg : prefs().getStringSet("perAppList",
                    Collections.emptySet())) perApp.put(pkg);
            settings.put("perAppList", perApp);
            root.put("settings", settings);
            return root.toString();
        } catch (Exception e) {
            Core.log("备份失败：" + e.getMessage());
            return null;
        }
    }

    private void restoreBackup(String json) {
        new Thread(() -> {
            String message;
            try {
                JSONObject root = new JSONObject(json);
                if (!"daxiong".equals(root.optString("app"))) {
                    throw new Exception("不是大雄备份文件");
                }
                JSONArray profiles = root.optJSONArray("profiles");
                JSONArray meta = new JSONArray();
                if (profiles != null) {
                    for (int i = 0; i < profiles.length(); i++) {
                        JSONObject p = profiles.optJSONObject(i);
                        if (p == null) continue;
                        String yaml = p.optString("yaml");
                        p.remove("yaml");
                        Core.writeFile(Core.profileFile(this, p.optString("id")), yaml);
                        meta.put(p);
                    }
                }
                Core.saveProfiles(this, meta);
                JSONObject settings = root.optJSONObject("settings");
                if (settings != null) {
                    SharedPreferences.Editor e = prefs().edit();
                    String[] strKeys = {"activeProfile", "node", "group", "mode",
                            "stack2", "perAppMode", "bgPreset", "groupSelections",
                            "profileNodes", "groupSelectionsByProfile",
                            "customRules", "chainFront", "chainLanding"};
                    for (String k : strKeys) {
                        if (settings.has(k)) e.putString(k, settings.optString(k));
                    }
                    if (settings.has("autoUpdateHours"))
                        e.putInt("autoUpdateHours", settings.optInt("autoUpdateHours"));
                    if (settings.has("bgBlur")) e.putInt("bgBlur", settings.optInt("bgBlur"));
                    if (settings.has("bgDim")) e.putInt("bgDim", settings.optInt("bgDim"));
                    if (settings.has("glass")) e.putInt("glass", settings.optInt("glass"));
                    if (settings.has("themeMode"))
                        e.putString("themeMode", settings.optString("themeMode"));
                    if (settings.has("bgScale"))
                        e.putInt("bgScale", settings.optInt("bgScale"));
                    if (settings.has("bgOffX"))
                        e.putInt("bgOffX", settings.optInt("bgOffX"));
                    if (settings.has("bgOffY"))
                        e.putInt("bgOffY", settings.optInt("bgOffY"));
                    if (settings.has("accentColor"))
                        e.putInt("accentColor", settings.optInt("accentColor"));
                    if (settings.has("ipv6")) e.putBoolean("ipv6", settings.optBoolean("ipv6"));
                    if (settings.has("autoPick"))
                        e.putBoolean("autoPick", settings.optBoolean("autoPick"));
                    if (settings.has("chainEnabled"))
                        e.putBoolean("chainEnabled", settings.optBoolean("chainEnabled"));
                    JSONArray perApp = settings.optJSONArray("perAppList");
                    if (perApp != null) {
                        Set<String> set = new HashSet<>();
                        for (int i = 0; i < perApp.length(); i++) set.add(perApp.optString(i));
                        e.putStringSet("perAppList", set);
                    }
                    e.apply();
                }
                Core.scheduleAutoUpdate(this);
                String err = Core.reloadIfSetup(this);
                message = err == null ? "已恢复 " + meta.length() + " 个配置" : err;
            } catch (Exception e) {
                message = "恢复失败：" + e.getMessage();
            }
            final String m = message;
            handler.post(() -> {
                ACCENT = prefs().getInt("accentColor", 0xFF2DD4BF);
                applyThemePalette();
                rebuildBackground();
                rebuildBackground();
                toast(m);
                showPage(4);
            });
        }).start();
    }

    // ================= 配置查看 / 编辑（大雄式） =================
    private void buildConfigEdit(LinearLayout page) {
        subHeader(page, "配置", 4);
        JSONObject active = Core.activeProfile(this);
        String yaml = Core.activeYaml(this);
        if (active == null || yaml == null) {
            LinearLayout c = card();
            c.addView(sub("还没有配置"));
            page.addView(c);
            return;
        }
        LinearLayout c = card();
        TextView name = ellipsize(tv(active.optString("name"), 15, TEXT, true));
        c.addView(name);
        EditText editor = input("", true);
        editor.setText(yaml);
        editor.setTextSize(12);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setMinLines(18);
        editor.setLayoutParams(fullLp(12));
        c.addView(editor);
        LinearLayout btnRow = hRow();
        btnRow.setPadding(0, dp(12), 0, 0);
        TextView save = btn("保存并生效", BTN_PRIMARY, v -> {
            String text = editor.getText().toString();
            List<Core.Node> nodes = Core.parseNodes(text);
            if (nodes.isEmpty() && Core.parseGroups(text).isEmpty()) {
                toast("配置里没有节点，没保存");
                return;
            }
            new Thread(() -> {
                Core.writeFile(Core.profileFile(this, active.optString("id")), text);
                try {
                    JSONArray arr = Core.profiles(this);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject p = arr.optJSONObject(i);
                        if (p != null && p.optString("id")
                                .equals(active.optString("id"))) {
                            p.put("nodeCount", nodes.size());
                        }
                    }
                    Core.saveProfiles(this, arr);
                } catch (Exception ignored) {}
                String err = Core.reloadIfSetup(this);
                handler.post(() -> toast(err == null
                        ? "已保存 · " + nodes.size() + " 个节点" : err));
            }).start();
        });
        save.setLayoutParams(rowLp());
        btnRow.addView(save);
        TextView copy = btn("复制", BTN_GHOST, v -> {
            copyText("config", editor.getText().toString());
            toast("已复制");
        });
        copy.setLayoutParams(rowLp());
        btnRow.addView(copy);
        c.addView(btnRow);
        page.addView(c);
        TextView hint = sub("订阅更新会覆盖这里的手改");
        hint.setPadding(dp(20), dp(10), dp(20), 0);
        page.addView(hint);
    }

    // ================= 日志页 =================
    private void buildLogs(LinearLayout page) {
        subHeader(page, "日志", 4);
        LinearLayout tools = card();
        LinearLayout btnRow = hRow();
        TextView back = btn("返回", BTN_GHOST, v -> showPage(4));
        back.setLayoutParams(rowLp());
        btnRow.addView(back);
        TextView copy = btn("复制", BTN_GHOST, v -> {
            copyText("log", Core.logText());
            toast("已复制");
        });
        copy.setLayoutParams(rowLp());
        btnRow.addView(copy);
        TextView refreshLog = btn("刷新", BTN_GHOST, v -> showPage(10));
        refreshLog.setLayoutParams(rowLp());
        btnRow.addView(refreshLog);
        TextView clear = btn("清空", BTN_DANGER, v -> {
            Core.clearLogs();
            showPage(10);
        });
        clear.setLayoutParams(rowLp());
        btnRow.addView(clear);
        tools.addView(btnRow);
        page.addView(tools);
        LinearLayout c = card();
        String text = Core.logText();
        TextView logView = tv(text.isEmpty() ? "暂无日志" : text, 11,
                Color.argb(225, 225, 235, 245), false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(3), 1f);
        c.addView(logView);
        page.addView(c);
    }

    // ================= 免责声明 =================
    private void buildDisclaimer(LinearLayout page) {
        subHeader(page, "免责声明", 4);
        LinearLayout c = card();
        String text = "大雄是一款开源代理客户端工具，仅供学习与技术交流使用。\n\n"
                + "1. 本软件不提供任何代理节点、订阅或网络服务，用户使用的节点与订阅均由用户自行获取，与本软件无关。\n\n"
                + "2. 用户应遵守所在国家和地区的法律法规，合法、合规地使用本软件，不得用于任何违法违规用途。\n\n"
                + "3. 因使用本软件产生的一切后果，由用户自行承担；开发者不对使用本软件造成的任何直接或间接损失负责。\n\n"
                + "4. 本软件代理核心基于开源项目 mihomo，界面与功能借鉴了多款开源代理客户端的设计思路，相关开源许可证见项目仓库说明。\n\n"
                + "5. 下载、安装或使用本软件，即视为已阅读并同意本声明。";
        TextView body = tv(text, 14, SUBTEXT, false);
        body.setLineSpacing(dp(5), 1.15f);
        c.addView(body);
        page.addView(c);
    }

    // ================= 请求记录 =================
    private void buildRequests(LinearLayout page) {
        subHeader(page, "请求记录", 4);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        page.addView(box);
        TextView loading = sub("读取中…");
        loading.setPadding(dp(24), dp(14), dp(24), 0);
        box.addView(loading);
        new Thread(() -> {
            JSONArray conns = Core.connections(this);
            handler.post(() -> {
                if (tab != 20) return;
                box.removeAllViews();
                if (conns.length() == 0) {
                    LinearLayout c = card();
                    c.addView(sub(Core.isRunning(this) ? "暂无请求" : "未连接"));
                    box.addView(c);
                    return;
                }
                for (int i = 0; i < Math.min(conns.length(), 100); i++) {
                    JSONObject conn = conns.optJSONObject(i);
                    if (conn == null) continue;
                    JSONObject meta = conn.optJSONObject("metadata");
                    String host = meta != null ? meta.optString("host") : "";
                    if (host.isEmpty() && meta != null) {
                        host = meta.optString("destinationIP");
                    }
                    String rule = conn.optString("rule");
                    String payload = conn.optString("rulePayload");
                    JSONArray chains = conn.optJSONArray("chains");
                    String outbound = chains != null && chains.length() > 0
                            ? chains.optString(0) : "";
                    LinearLayout row = card();
                    row.setPadding(dp(16), dp(12), dp(16), dp(12));
                    row.addView(ellipsize(tv(host, 14, TEXT, true)));
                    TextView metaView = sub((rule.isEmpty() ? "" : rule
                            + (payload.isEmpty() ? "" : " · " + payload) + "  ")
                            + outbound + "  ↓" + Core.fmtBytes(conn.optLong("download"))
                            + " ↑" + Core.fmtBytes(conn.optLong("upload")));
                    metaView.setPadding(0, dp(4), 0, 0);
                    row.addView(metaView);
                    box.addView(row);
                }
            });
        }, "daxiong-requests").start();
    }

    // ================= 资源 =================
    private void buildResources(LinearLayout page) {
        subHeader(page, "资源", 4);
        LinearLayout info = groupCard();
        info.addView(linkRow("代理核心", Core.CORE_VERSION, v -> {}));
        info.addView(rowDivider());
        File mmdb = new File(getFilesDir(), "country.mmdb");
        File geosite = new File(getFilesDir(), "geosite.dat");
        info.addView(linkRow("GEO 数据库",
                (mmdb.exists() ? Core.fmtBytes(mmdb.length()) : "未预置")
                        + " / " + (geosite.exists()
                                ? Core.fmtBytes(geosite.length()) : "未预置"),
                v -> {}));
        info.addView(rowDivider());
        info.addView(linkRow("本地代理", "127.0.0.1:" + Core.MIXED_PORT, v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("proxy",
                        "127.0.0.1:" + Core.MIXED_PORT));
                toast("已复制");
            }
        }));
        page.addView(info);
        page.addView(section("订阅资源（providers）"));
        LinearLayout providers = groupCard();
        String yaml = Core.activeYaml(this);
        java.util.List<String[]> found = new ArrayList<>();
        if (yaml != null) {
            String sectionName = "";
            String curName = null;
            for (String raw : yaml.split("\n")) {
                String line = raw.replace("\r", "");
                java.util.regex.Matcher top = java.util.regex.Pattern
                        .compile("^([A-Za-z0-9_-]+):").matcher(line);
                if (top.find()) sectionName = top.group(1);
                if (!"proxy-providers".equals(sectionName)
                        && !"rule-providers".equals(sectionName)) continue;
                java.util.regex.Matcher nameM = java.util.regex.Pattern
                        .compile("^  ([^\\s][^:]*):\\s*$").matcher(line);
                if (nameM.find()) {
                    curName = nameM.group(1).trim();
                    found.add(new String[]{sectionName, curName, ""});
                    continue;
                }
                String t = line.trim();
                if (curName != null && t.startsWith("url:")
                        && !found.isEmpty()) {
                    found.get(found.size() - 1)[2] =
                            t.substring(4).trim().replaceAll("^['\"]|['\"]$", "");
                }
            }
        }
        if (found.isEmpty()) {
            providers.addView(linkRow("当前配置没有 providers", null, v -> {}));
        } else {
            for (int i = 0; i < found.size(); i++) {
                String[] f = found.get(i);
                if (i > 0) providers.addView(rowDivider());
                providers.addView(linkRow(
                        ("proxy-providers".equals(f[0]) ? "节点集 · " : "规则集 · ")
                                + f[1],
                        f[2].isEmpty() ? null : hostOf(f[2]), v -> {}));
            }
        }
        page.addView(providers);
    }

    // ================= 覆写 =================
    private void buildOverride(LinearLayout page) {
        subHeader(page, "覆写", 4);
        LinearLayout c = groupCard();
        c.addView(switchRow("允许局域网连接",
                prefs().getBoolean("overrideAllowLan", false), (b, checked) -> {
                    prefs().edit().putBoolean("overrideAllowLan", checked).apply();
                    applyOverride();
                }));
        c.addView(rowDivider());
        String[] dnsModes = {"fake-ip", "redir-host"};
        c.addView(linkRow("DNS 模式", prefs().getString("dnsMode", "fake-ip"), v -> {
            int sel = "redir-host".equals(prefs().getString("dnsMode", "fake-ip"))
                    ? 1 : 0;
            choiceSheet("DNS 模式", dnsModes, sel, idx -> {
                prefs().edit().putString("dnsMode", dnsModes[idx]).apply();
                applyOverride();
                showPage(22);
            });
        }));
        c.addView(rowDivider());
        c.addView(switchRow("域名嗅探", prefs().getBoolean("sniffer", true),
                (b, checked) -> {
                    prefs().edit().putBoolean("sniffer", checked).apply();
                    applyOverride();
                }));
        c.addView(rowDivider());
        String[] levels = {"info", "warning", "error", "debug"};
        c.addView(linkRow("日志级别", prefs().getString("logLevel", "info"), v -> {
            int sel = 0;
            for (int i = 0; i < levels.length; i++) {
                if (levels[i].equals(prefs().getString("logLevel", "info"))) sel = i;
            }
            choiceSheet("日志级别", levels, sel, idx -> {
                prefs().edit().putString("logLevel", levels[idx]).apply();
                applyOverride();
                showPage(22);
            });
        }));
        page.addView(c);
        TextView hint = sub("覆写只改大雄运行时配置，不动原始订阅");
        hint.setPadding(dp(20), dp(12), dp(20), 0);
        page.addView(hint);
    }

    private void applyOverride() {
        new Thread(() -> {
            String err = Core.reloadIfSetup(this);
            handler.post(() -> toast(err == null ? "覆写已生效" : err));
        }, "daxiong-override").start();
    }

    private void clearCache() {
        new Thread(() -> {
            deleteRecursive(getCacheDir());
            Core.clearLogs();
            appIconCache.clear();
            handler.post(() -> toast("缓存已清除"));
        }, "daxiong-clear").start();
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        if (!f.equals(getCacheDir())) f.delete();
    }

    // ================= 分应用页 =================
    /**
     * 分应用代理（v2rayNG/ClashMetaForAndroid 式）：
     * QUERY_ALL_PACKAGES 列全部已安装应用，真实图标+应用名+包名，搜索、
     * 已选置顶并标记、系统应用开关；三模式下发 VpnService，连接中修改自动重连生效。
     */
    private void buildPerApp(LinearLayout page) {
        subHeader(page, "分应用代理", 4);
        LinearLayout tools = card();
        String[] modes = {"全部走代理", "仅选中走", "选中绕过"};
        String[] keys = {"all", "only", "bypass"};
        int sel = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(prefs().getString("perAppMode", "all"))) sel = i;
        }
        tools.addView(segmented(modes, sel, idx -> {
            prefs().edit().putString("perAppMode", keys[idx]).apply();
            if ("only".equals(keys[idx]) && perAppSelected().isEmpty()) {
                toast("还没选应用，选几个才生效");
            }
            schedulePerAppReconnect();
            rebuildAppList();
        }));
        EditText search = input("搜索应用名或包名", false);
        search.setText(appQuery);
        search.setSelection(search.getText().length());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void afterTextChanged(Editable s) {
                appQuery = s.toString();
                rebuildAppList();
            }
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });
        search.setLayoutParams(fullLp(12));
        tools.addView(search);
        tools.addView(switchRow("显示系统应用",
                prefs().getBoolean("perAppShowSystem", false), (b, checked) -> {
                    prefs().edit().putBoolean("perAppShowSystem", checked).apply();
                    rebuildAppList();
                }));
        appCountView = sub("");
        appCountView.setPadding(0, dp(6), 0, 0);
        tools.addView(appCountView);
        // 大雄式快捷操作：全选 / 反选 / 清空（作用于当前搜索/显示范围）
        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setPadding(0, dp(10), 0, 0);
        String[] opNames = {"全选", "反选", "清空"};
        for (int i = 0; i < opNames.length; i++) {
            final int op = i;
            TextView b = btn(opNames[i], BTN_GHOST, v -> perAppBulk(op));
            LinearLayout.LayoutParams blp = lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) blp.setMargins(dp(10), 0, 0, 0);
            b.setLayoutParams(blp);
            ops.addView(b);
        }
        tools.addView(ops);
        page.addView(tools);
        appListBox = new LinearLayout(this);
        appListBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(appListBox);
        if (launcherApps == null) {
            TextView loading = sub("读取应用中…");
            loading.setPadding(dp(24), dp(14), dp(24), 0);
            appListBox.addView(loading);
            new Thread(() -> {
                PackageManager pm = getPackageManager();
                List<ApplicationInfo> apps = new ArrayList<>();
                for (ApplicationInfo app : pm.getInstalledApplications(0)) {
                    if (app.packageName.equals(getPackageName())) continue;
                    apps.add(app);
                    CharSequence label = app.loadLabel(pm);
                    appLabels.put(app.packageName,
                            label != null ? label.toString() : app.packageName);
                }
                launcherApps = apps;
                handler.post(this::rebuildAppList);
            }, "daxiong-apps").start();
        } else {
            rebuildAppList();
        }
    }

    private Set<String> perAppSelected() {
        return new HashSet<>(prefs().getStringSet("perAppList", Collections.emptySet()));
    }

    /** 连接中改分应用：防抖后自动重连，让新规则立即生效。 */
    private void schedulePerAppReconnect() {
        if (!Core.isRunning(this) && !Core.isStarting(this)) return;
        handler.removeCallbacks(perAppReconnect);
        handler.postDelayed(perAppReconnect, 1200);
    }

    /** 全选/反选/清空：只作用于当前显示（搜索+系统开关过滤后）的应用。 */
    private void perAppBulk(int op) {
        if (launcherApps == null) return;
        Set<String> set = perAppSelected();
        boolean showSystem = prefs().getBoolean("perAppShowSystem", false);
        String query = appQuery.trim().toLowerCase(Locale.ROOT);
        for (ApplicationInfo app : launcherApps) {
            boolean system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (system && !showSystem && !set.contains(app.packageName)) continue;
            String label = appLabels.get(app.packageName);
            if (label == null) label = app.packageName;
            if (!query.isEmpty()
                    && !label.toLowerCase(Locale.ROOT).contains(query)
                    && !app.packageName.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            if (op == 0) set.add(app.packageName);
            else if (op == 1) {
                if (set.contains(app.packageName)) set.remove(app.packageName);
                else set.add(app.packageName);
            } else set.remove(app.packageName);
        }
        prefs().edit().putStringSet("perAppList", set).apply();
        toast("已选 " + set.size() + " 个");
        if (!"all".equals(prefs().getString("perAppMode", "all"))) {
            schedulePerAppReconnect();
        }
        rebuildAppList();
    }

    private void rebuildAppList() {
        if (appListBox == null || tab != 11 || launcherApps == null) return;
        appListBox.removeAllViews();
        Set<String> selected = perAppSelected();
        boolean showSystem = prefs().getBoolean("perAppShowSystem", false);
        String query = appQuery.trim().toLowerCase(Locale.ROOT);
        List<ApplicationInfo> shownApps = new ArrayList<>();
        for (ApplicationInfo app : launcherApps) {
            boolean system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            // 已选的系统应用始终显示，方便取消勾选
            if (system && !showSystem && !selected.contains(app.packageName)) continue;
            String label = appLabels.get(app.packageName);
            if (label == null) label = app.packageName;
            if (!query.isEmpty()
                    && !label.toLowerCase(Locale.ROOT).contains(query)
                    && !app.packageName.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            shownApps.add(app);
        }
        // 已选置顶，其余按应用名排序
        Collections.sort(shownApps, (a, b) -> {
            boolean sa = selected.contains(a.packageName);
            boolean sb = selected.contains(b.packageName);
            if (sa != sb) return sa ? -1 : 1;
            String la = appLabels.get(a.packageName);
            String lb = appLabels.get(b.packageName);
            return (la != null ? la : a.packageName)
                    .compareTo(lb != null ? lb : b.packageName);
        });
        if (appCountView != null) {
            String mode = prefs().getString("perAppMode", "all");
            appCountView.setText("已选 " + selected.size() + " 个 · 显示 "
                    + shownApps.size() + " 个"
                    + ("all".equals(mode) ? " · 当前全部走代理，勾选在另两模式生效" : ""));
        }
        int shown = 0;
        for (ApplicationInfo app : shownApps) {
            if (++shown > 400) break;
            boolean isSel = selected.contains(app.packageName);
            boolean system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            String label = appLabels.get(app.packageName);
            if (label == null) label = app.packageName;
            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(11), dp(12), dp(11));
            if (isSel) {
                row.setBackground(rounded(Color.argb(26,
                        Color.red(ACCENT), Color.green(ACCENT), Color.blue(ACCENT)),
                        24, Color.argb(110, Color.red(ACCENT),
                                Color.green(ACCENT), Color.blue(ACCENT))));
            }
            ImageView icon = new ImageView(this);
            icon.setTag(app.packageName);
            icon.setBackground(glassBg(12, false));
            Bitmap cached = appIconCache.get(app.packageName);
            if (cached != null) icon.setImageBitmap(cached);
            else loadAppIconAsync(app, icon);
            LinearLayout.LayoutParams iconLp = lp(dp(42), dp(42), 0);
            iconLp.setMargins(0, 0, dp(12), 0);
            icon.setLayoutParams(iconLp);
            row.addView(icon);
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            left.addView(ellipsize(tv(label + (isSel ? "  ✓" : ""), 15,
                    isSel ? ACCENT : TEXT, isSel)));
            TextView pkg = ellipsize(tv(app.packageName
                    + (system ? " · 系统" : ""), 12, FAINT, false));
            pkg.setPadding(0, dp(3), dp(8), 0);
            left.addView(pkg);
            row.addView(left);
            CheckBox cb = new CheckBox(this);
            cb.setButtonTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{ACCENT, Color.argb(110, 255, 255, 255)}));
            cb.setChecked(isSel);
            cb.setOnCheckedChangeListener((b, checked) -> {
                Set<String> set = perAppSelected();
                if (checked) set.add(app.packageName);
                else set.remove(app.packageName);
                prefs().edit().putStringSet("perAppList", set).apply();
                if (!"all".equals(prefs().getString("perAppMode", "all"))) {
                    schedulePerAppReconnect();
                }
                // 只刷新计数与标记，不整表重排，避免列表跳动
                handler.post(this::rebuildAppList);
            });
            row.addView(cb);
            row.setClickable(true);
            row.setOnClickListener(v -> { haptic(v); cb.setChecked(!cb.isChecked()); });
            appListBox.addView(row);
        }
        if (shown == 0) {
            TextView none = sub("没有匹配的应用");
            none.setPadding(dp(24), dp(14), dp(24), 0);
            appListBox.addView(none);
        }
    }

    /** 图标后台加载+Bitmap 缓存，列表滚动不卡。 */
    private void loadAppIconAsync(ApplicationInfo app, ImageView icon) {
        if (iconPool == null) iconPool = Executors.newFixedThreadPool(4);
        String pkg = app.packageName;
        iconPool.execute(() -> {
            Bitmap bmp = appIconCache.get(pkg);
            if (bmp == null) {
                try {
                    Drawable d = app.loadIcon(getPackageManager());
                    int size = dp(42);
                    bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(bmp);
                    d.setBounds(0, 0, size, size);
                    d.draw(canvas);
                    appIconCache.put(pkg, bmp);
                } catch (Exception ignored) {}
            }
            if (bmp != null) {
                Bitmap result = bmp;
                handler.post(() -> {
                    if (pkg.equals(icon.getTag())) icon.setImageBitmap(result);
                });
            }
        });
    }

    // ================= 关于页 =================
    private void buildAbout(LinearLayout page) {
        subHeader(page, "关于", 4);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dp(36), 0, dp(28));
        ImageView mark = logoView(dp(84));
        LinearLayout.LayoutParams markLp = lp(dp(84), dp(84), 0);
        markLp.gravity = Gravity.CENTER_HORIZONTAL;
        mark.setLayoutParams(markLp);
        mark.setClickable(true);
        mark.setOnClickListener(v -> { haptic(v); editBrandSheet(); });
        hero.addView(mark);
        TextView name = tv(displayName(), 28, TEXT, true);
        name.setClickable(true);
        name.setOnClickListener(v -> { haptic(v); editBrandSheet(); });
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(18), 0, 0);
        hero.addView(name);
        TextView version = tv(displayName() + " " + Core.APP_VERSION, 13, FAINT, false);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(6), 0, 0);
        hero.addView(version);
        page.addView(hero);

        LinearLayout c = groupCard();
        c.addView(linkRow("TG 主页", "@D6X88", v -> openUrl("https://t.me/D6X88")));
        c.addView(rowDivider());
        c.addView(linkRow("TG 频道", "t.me/xijinping5864",
                v -> openUrl("https://t.me/xijinping5864")));
        c.addView(rowDivider());
        c.addView(linkRow("免责声明", null, v -> showPage(23)));
        page.addView(c);
        TextView back = btn("返回", BTN_GHOST, v -> showPage(4));
        LinearLayout.LayoutParams backLp = fullLp(14);
        backLp.setMargins(dp(16), dp(14), dp(16), 0);
        back.setLayoutParams(backLp);
        page.addView(back);
    }

    // ================= 系统回调 =================
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) startVpnService();
            else toast("没拿到 VPN 权限");
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_LOGO) {
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(logoFile())) {
                    Core.copyStream(in, out);
                    handler.post(() -> { toast("Logo 已换好"); showPage(tab); });
                } catch (Exception e) {
                    handler.post(() -> toast("读取失败：" + e.getMessage()));
                }
            }).start();
        } else if (requestCode == REQ_BG) {
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(
                             new File(getFilesDir(), "background.img"))) {
                    Core.copyStream(in, out);
                    prefs().edit().putString("bgPreset", "custom").apply();
                    handler.post(() -> {
                        rebuildBackground();
                        showPage(13);
                        toast("背景已换好");
                    });
                } catch (Exception e) {
                    handler.post(() -> toast("读取失败：" + e.getMessage()));
                }
            }).start();
        } else if (requestCode == REQ_IMPORT) {
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    String content = Core.readStream(in);
                    handler.post(() -> doImportContent(content, "文件导入"));
                } catch (Exception e) {
                    handler.post(() -> toast("读取失败：" + e.getMessage()));
                }
            }).start();
        } else if (requestCode == REQ_EXPORT) {
            String yaml = pendingExportYaml != null
                    ? pendingExportYaml : Core.activeYaml(this);
            pendingExportYaml = null;
            if (yaml == null) { toast("没有可导出的配置"); return; }
            new Thread(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(yaml.getBytes(StandardCharsets.UTF_8));
                    handler.post(() -> toast("已导出"));
                } catch (Exception e) {
                    handler.post(() -> toast("导出失败：" + e.getMessage()));
                }
            }).start();
        } else if (requestCode == REQ_BACKUP_OUT) {
            String json = pendingBackup;
            pendingBackup = null;
            if (json == null) { toast("没有可导出的备份"); return; }
            new Thread(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                    handler.post(() -> toast("备份已导出"));
                } catch (Exception e) {
                    handler.post(() -> toast("导出失败：" + e.getMessage()));
                }
            }).start();
        } else if (requestCode == REQ_BACKUP_IN) {
            new Thread(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    String json = Core.readStream(in);
                    handler.post(() -> confirmSheet("从备份恢复？",
                            "会覆盖现在的配置和设置", "恢复", BTN_PRIMARY,
                            () -> restoreBackup(json)));
                } catch (Exception e) {
                    handler.post(() -> toast("读取失败：" + e.getMessage()));
                }
            }).start();
        }
    }
}
