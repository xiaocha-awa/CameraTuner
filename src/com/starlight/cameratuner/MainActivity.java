package com.starlight.cameratuner;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    static final String CONF_DIR = "/storage/emulated/0/CameraTuner";
    static final String CONF_PATH = CONF_DIR + "/config.conf";
    static final String CAMERA_PKG = "com.android.camera";
    static final String EXPECTED_VERSION = "6.8.002090.2";
    static final String AUTHOR_KA_URL = "https://www.coolapk.com/u/16215423";

    // ===== 配色：粉色系 · 2026-10-26 改版 =====
    static final int C_BG        = 0xFFFFF6F9; // 背景兜底色（实际由 GlassBackground 绘制）
    static final int C_CARD      = 0xE6FFFFFF; // 卡片：90% 白（下一步骤再降到 62% 玻璃）#修改
    static final int C_TEXT_MAIN = 0xFF1C1C1E; // 主文字
    static final int C_TEXT_SUB  = 0xFF8E8A94; // 次要文字（偏紫的灰）
    static final int C_ACCENT    = 0xFFE0567C; // 主强调色：玫红
    static final int C_ACCENT_DK = 0xFFC94268; // 强调色深版（文字用）
    static final int C_ICON_IDLE = 0xFFA9A4B0; // 图标默认色（中性灰紫）
    static final int C_PINK_SOFT = 0xFFFFE8EF; // 浅粉（选中胶囊底）
    static final int C_PINK_TINT = 0x1FE0567C; // 12% 玫红（标签底）
    static final int C_GLASS     = 0x85FFFFFF; // 玻璃卡片（52% 白）
    static final int C_GLASS_HI  = 0xD9FFFFFF; // 高亮玻璃（85% 白）
    static final int C_GLASS_EDGE= 0xD9FFFFFF; // 玻璃描边
    static final int C_DIVIDER   = 0x0C000000; // 分隔线（4.7% 黑）
    static final int C_GREEN     = 0xFF34C759;
    static final int C_ORANGE    = 0xFFFF9F0A; // 警示橙（只用于风险提示）
    static final int C_RED       = 0xFFFF3B30;

    static final String[][] MODE_PRESETS = {
            {"AI 帮拍", "com.android.camera.features.mode.ai.AiModuleEntry",
                    "AI 拍摄助手，需联网"},
            {"AI 水印", "com.android.camera.features.mode.aiwatermark.AIWaterModuleEntry",
                    "在功能菜单中显示 AI 水印入口"},
            {"导演模式", "com.android.camera.features.mode.cinemaster.CinemasterModuleEntry",
                    "目前仅可进入录制视频，不可修改参数"},
            {"超级月亮", "com.android.camera.features.mode.moon.MoonModuleEntry",
                    "在菜单中选择月亮模式，自动识别并增强月球细节"},
            {"夜景", "com.android.camera.features.mode.night.photo.NightModuleEntry",
                    "在菜单中选择夜景模式，长曝光合成，适合暗光环境"},
            {"电影模式", "com.android.camera.features.mode.cinematic.CinematicModuleEntry",
                    "解锁电影模式入口，可拍摄电影风格视频"},
            {"实况运镜", "com.android.camera.features.mode.masterlive.MasterLiveModuleEntry",
                    "⚠️ 打开后进入该模式会卡死，建议保持关闭"},
    };

    static final String[] TAB_TITLES = {"状态", "功能", "关于"};
    static final int[] TAB_ICONS = {
            R.drawable.ic_tab_status, R.drawable.ic_tab_func, R.drawable.ic_tab_about
    };

    SwipePager pager;
    GlassNavView navBar;
    boolean drivingPager = false;
    LinearLayout[] navItems = new LinearLayout[3];
    ImageView[] navIcons = new ImageView[3];
    TextView[] navLabels = new TextView[3];
    ScrollView[] pages = new ScrollView[3];
    int currentTab = 0;

    final Map<String, CapsuleSwitch> switches = new LinkedHashMap<>();
    final Map<String, CapsuleSwitch> modeSwitches = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 状态栏/导航栏透明，让渐变背景透上去
        getWindow().setBackgroundDrawable(null);
        // 内容延伸到状态栏 / 导航栏下面（解决上下白条）
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(0x00000000);
            getWindow().setNavigationBarColor(0x00000000);
        }
        // 浅色背景 → 状态栏图标用深色
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } catch (Throwable ignored) {}
        buildUi();
        switchTab(0, false);
        requestStoragePermissionIfNeeded();
        AutoUpdateCheck.run(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 记住当前页的滚动位置，重建后恢复。
        // 否则切到后台再回来会跳回页面顶部，像是"重新打开了"。
        final int savedY = pages[currentTab] != null ? pages[currentTab].getScrollY() : 0;

        rebuildPages();

        // 只在确实不在目标页时才切页。避免初始化阶段无谓的 setCurrentItem
        // 把用户刚滑到的页面拉回去。
        int w = pager.getWidth();
        boolean needJump = true;
        if (w > 0) {
            int cur = Math.round((float) pager.getScrollX() / w);
            needJump = cur != currentTab;
        }
        if (needJump) {
            pager.setCurrentItem(currentTab, false);
        }

        // setCurrentItem(smooth=false) 是直接 scrollTo，不产生滚动回调，
        // 所以导航栏胶囊不会自动跟上。这里主动同步一次。
        if (navBar != null) navBar.setScrollOffset(currentTab);

        if (savedY > 0 && pages[currentTab] != null) {
            final ScrollView sv = pages[currentTab];
            sv.post(new Runnable() {
                public void run() {
                    sv.scrollTo(0, savedY);
                }
            });
        }
    }

    // ==================== 主框架 ====================

    void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        // ---- 1+2) 内容宿主层（背景 + 页面，API 33+ 作为液态玻璃 RenderEffect 的零拷贝折射源）----
        FrameLayout contentHost = new FrameLayout(this);
        contentHost.setClipChildren(false);
        contentHost.setClipToPadding(false);

        GlassBackground bgView = new GlassBackground(this);
        contentHost.addView(bgView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        pager = new SwipePager(this);
        pager.setBackgroundColor(0x00000000);
        pager.setPageListener(new SwipePager.OnPageListener() {
            public void onPageSelected(int index) {
                // 关键：手指滑页时也要更新 currentTab。
                // 否则 currentTab 停在旧值，任何 onResume（权限弹窗、切后台）
                // 都会执行 setCurrentItem(旧值)，把用户拉回原来的页。
                currentTab = index;
                updateNav(index);
            }
        });
        // 页面滚动时实时驱动胶囊
        pager.setOnProgressListener(new SwipePager.OnProgressListener() {
            public void onScrollProgress(float offset) {
                // 胶囊正在驱动页面时，不要回流，避免来回抖
                if (drivingPager) return;
                if (navBar != null) navBar.setScrollOffset(offset);
            }
        });
        final int statusH = getStatusBarHeight();
        final int fadeH = statusH + dp(44);
        FrameLayout pagerWrap = new FrameLayout(this) {
            private final android.graphics.Paint fadePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            {
                fadePaint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
                float r = Math.min(0.85f, (float) statusH / fadeH);
                fadePaint.setShader(new android.graphics.LinearGradient(
                        0, 0, 0, fadeH,
                        new int[]{0xFF000000, 0xCC000000, 0x00000000},
                        new float[]{0f, r, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
            }
            @Override
            protected void dispatchDraw(android.graphics.Canvas canvas) {
                int save = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
                super.dispatchDraw(canvas);
                canvas.drawRect(0, 0, getWidth(), fadeH, fadePaint);
                canvas.restoreToCount(save);
            }
        };
        pagerWrap.addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentHost.addView(pagerWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(contentHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 3) 液态玻璃导航栏 + "+" 快捷操作抽屉（双层物理折射 + 240Hz 弹簧）----
        GlassNavView nav = new GlassNavView(this);
        nav.setTabIcons(TAB_ICONS);
        nav.setDrawerActions(
                new int[]{R.drawable.ic_loop, R.drawable.ic_camera},
                new String[]{"重启相机", "打开相机"},
                new int[]{C_TEXT_MAIN, C_ACCENT},
                new GlassNavView.OnActionListener() {
                    public void onActionClick(int actionIndex) {
                        if (actionIndex == 0) {
                            confirmRestartCamera();
                        } else if (actionIndex == 1) {
                            launchCamera();
                        }
                    }
                });
        nav.attachRenderHost(contentHost);
        nav.setOnTabSelectedListener(new GlassNavView.OnTabSelectedListener() {
            public void onTabSelected(int index, boolean fromDrag) {
                if (index != currentTab) {
                    switchTab(index, true);
                } else {
                    updateNav(index);
                    if (navBar != null) navBar.setCurrentIndex(index, true);
                }
            }
        });
        nav.setOnProgressListener(new GlassNavView.OnProgressListener() {
            public void onProgressChanged(float offset) {
                if (pager == null || pager.getWidth() <= 0) return;
                drivingPager = true;
                pager.scrollTo(Math.round(offset * pager.getWidth()), 0);
                drivingPager = false;
            }
        });

        root.addView(nav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        navBar = nav;

        setContentView(root);
    }

    @Override
    public void onBackPressed() {
        if (navBar != null && navBar.isDrawerOpen()) {
            navBar.closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    void confirmRestartCamera() {
        TunerDialog.create(this)
                .title("重启相机")
                .message("将强制结束相机进程，运行中的拍摄会中断。继续？")
                .negative("取消", null)
                .positive("重启", new TunerDialog.OnAction() {
                    public void onClick(TunerDialog d) {
                        execRootAsync("am force-stop " + CAMERA_PKG, new Runnable() {
                            public void run() {
                                Toast.makeText(MainActivity.this, "相机已结束",
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                })
                .show();
    }

    void launchCamera() {
        try {
            Intent it = getPackageManager().getLaunchIntentForPackage(CAMERA_PKG);
            if (it != null) startActivity(it);
        } catch (Throwable ignored) {}
    }

    int getSystemBarHeight(String name) {
        try {
            int resId = getResources().getIdentifier(name, "dimen", "android");
            if (resId > 0) return getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return dp(24);
    }

    /** 状态栏高度，用于页面顶部留白 */
    int getStatusBarHeight() {
        return getSystemBarHeight("status_bar_height");
    }

    void rebuildPages() {
        pages[0] = buildStatusPage();
        pages[1] = buildFunctionPage();
        pages[2] = buildAboutPage();
        pager.setPages(pages);
    }

    android.view.ViewGroup getContentRoot() { return pager; }

    /** 重新构建当前页（编辑保存后刷新显示值），并保留滚动位置 */
    void refreshCurrentPage() {
        // 先记录当前滚动位置，重建后恢复，避免跳回顶部
        final int savedY;
        if (pages[currentTab] != null) {
            savedY = pages[currentTab].getScrollY();
        } else {
            savedY = 0;
        }

        rebuildPages();
        pager.setCurrentItem(currentTab, false);

        if (savedY > 0 && pages[currentTab] != null) {
            final ScrollView sv = pages[currentTab];
            sv.post(new Runnable() {
                public void run() {
                    sv.scrollTo(0, savedY);
                }
            });
        }
    }

    void switchTab(int idx, boolean animate) {
        currentTab = idx;
        // 不在这里 rebuildPages()：
        // 重建会 removeAllViews → scrollX 归零（页面跳回第 0 页），
        // 还会打断正在进行的滚动动画。
        // 页面内容没变，切页不需要重建。
        updateNav(idx);
        pager.setCurrentItem(idx, animate);
        // 无动画 = 直接 scrollTo，不会产生滚动回调，
        // 导航栏胶囊需要手动同步，否则会停在旧位置。
        if (!animate && navBar != null) {
            navBar.setScrollOffset(idx);
        }
    }

    void updateNav(int idx) {
        for (int i = 0; i < 3; i++) {
            boolean sel = (i == idx);
            if (navIcons[i] != null) {
                navIcons[i].setColorFilter(C_TEXT_SUB);
                navIcons[i].animate().scaleX(sel ? 1.12f : 0.94f).scaleY(sel ? 1.12f : 0.94f)
                        .alpha(sel ? 1.0f : 0.65f).setDuration(180).start();
            }
            if (navLabels[i] != null) {
                navLabels[i].setTextColor(sel ? C_ACCENT_DK : C_TEXT_SUB);
                navLabels[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
            if (navItems[i] != null) {
                navItems[i].setBackground(null);
            }
        }
    }

    // ==================== 页面 ====================

    ScrollView buildStatusPage() { return new StatusPage(this).build(); }
    ScrollView buildFunctionPage() { return new FunctionPage(this).build(); }
    ScrollView buildAboutPage() { return new AboutPage(this).build(); }

    // ==================== 通用组件 ====================

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    boolean hasRoot() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            BufferedReader br = new BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            String line = br.readLine();
            return line != null && line.contains("uid=0");
        } catch (Throwable t) { return false; }
    }

    boolean hasStoragePerm() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return true;
    }

    void requestStoragePermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            new AlertDialog.Builder(this)
                    .setTitle("需要文件访问权限")
                    .setMessage("为了读写配置文件，需要授予「所有文件访问权限」。")
                    .setPositiveButton("去授权", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) {
                            try {
                                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                                i.setData(Uri.parse("package:" + getPackageName()));
                                startActivity(i);
                            } catch (Throwable t) {
                                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                            }
                        }
                    })
                    .setNegativeButton("稍后", null)
                    .show();
        }
    }

    // ==================== 配置读写 ====================

    Map<String, String> readConfig() {
        Map<String, String> map = new LinkedHashMap<>();
        File f = new File(CONF_PATH);
        if (!f.exists()) return map;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (Throwable ignored) {}
        return map;
    }

    String readRawConfig(String key) {
        StringBuilder sb = new StringBuilder();
        File f = new File(CONF_PATH);
        if (!f.exists()) return "";
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.startsWith(key + "=")) sb.append(t.substring(key.length() + 1)).append("\n");
            }
        } catch (Throwable ignored) {}
        return sb.toString();
    }

    void writeConfig(String key, String value) {
        File dir = new File(CONF_DIR);
        if (!dir.exists()) dir.mkdirs();
        File f = new File(CONF_PATH);
        List<String> lines = new ArrayList<>();
        boolean found = false;
        if (f.exists()) {
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (t.startsWith(key + "=")) { lines.add(key + "=" + value); found = true; }
                    else lines.add(line);
                }
            } catch (Throwable ignored) {}
        }
        if (!found) lines.add(key + "=" + value);
        try (FileWriter fw = new FileWriter(f)) {
            for (String l : lines) { fw.write(l); fw.write("\n"); }
        } catch (Throwable t) {
            Toast.makeText(this, "保存失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 切换某个模式的可见性。
     *
     * 写入规则（2026-10-21 调整）：
     *   1) 追加时带注释，说明是什么功能；
     *   2) 插到「模式可见性」段落里（最后一个 enable_mode 之后），不再甩到文件末尾；
     *   3) 关闭时不删除整行，改成注释掉，保留记录；
     *   4) 已存在注释形式的同一条目时，开启会自动复用该行。
     */
    void setEnableMode(String className, boolean enable) {
        File dir = new File(CONF_DIR);
        if (!dir.exists()) dir.mkdirs();
        File f = new File(CONF_PATH);

        String entry = "enable_mode=" + className;
        String commented = "# enable_mode=" + className;
        String note = "# " + shortName(className);

        List<String> lines = new ArrayList<>();
        boolean foundActive = false;
        if (f.exists()) {
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (t.equals(entry)) {
                        foundActive = true;
                        // 开启：保留；关闭：改成注释（紧跟一行说明）
                        if (enable) {
                            lines.add(line);
                        } else {
                            lines.add(commented);
                        }
                    } else if (t.equals(commented)) {
                        // 已注释的同一条目
                        if (enable) {
                            foundActive = true;
                            lines.add(entry);
                        } else {
                            lines.add(line);
                        }
                    } else {
                        lines.add(line);
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 之前没有这一条，且要开启 → 插入到模式可见性段落
        if (enable && !foundActive) {
            int insertAt = -1;
            for (int i = 0; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("enable_mode=") || t.startsWith("# enable_mode=")) {
                    insertAt = i;
                }
            }
            if (insertAt >= 0) {
                lines.add(insertAt + 1, entry);
            } else {
                // 没有现成段落 → 新建
                lines.add("");
                lines.add("# ------------------------------------");
                lines.add("# 模式可见性");
                lines.add("# 每行一个模式类名，写 enable_mode= 表示显示");
                lines.add("# " + entry.substring(entry.lastIndexOf('.') + 1));
                lines.add(entry);
            }
        }

        try (FileWriter fw = new FileWriter(f)) {
            for (String l : lines) { fw.write(l); fw.write("\n"); }
            Toast.makeText(this, (enable ? "已显示：" : "已隐藏：") + shortName(className),
                    Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "保存失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    static String shortName(String cls) {
        int i = cls.lastIndexOf('.');
        return i >= 0 ? cls.substring(i + 1) : cls;
    }

    void execRootAsync(String cmd, final Runnable after) {
        final boolean[] ok = {false};
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            p.waitFor();
            ok[0] = true;
        } catch (Throwable ignored) {}
        runOnUiThread(new Runnable() {
            public void run() { if (after != null) after.run(); }
        });
    }
}
