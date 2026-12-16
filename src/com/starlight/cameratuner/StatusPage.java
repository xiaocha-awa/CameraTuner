package com.starlight.cameratuner;

import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** 状态页 */
public class StatusPage {

    private final MainActivity a;

    StatusPage(MainActivity a) { this.a = a; }

    ScrollView build() {
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackgroundColor(0x00000000);
        sv.setClipToPadding(false);

        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(a.dp(16), a.getStatusBarHeight() + a.dp(8), a.dp(16), a.dp(110));

        c.addView(Ui.pageTitle(a, "Xiaomi CameraTuner"));

        // ===== 1) 第一行：左「模块运行状态」 | 右「版本号 + 更新状态」 =====
        String statusJson = readStatus();
        int hookCount = parseHookCount(statusJson);
        String lastTime = parseValue(statusJson, "time");
        boolean running = ModuleState.frameworkActive;

        LinearLayout topGrid = new LinearLayout(a);
        topGrid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topGrid.setLayoutParams(tgLp);

        // 左卡：模块运行状态（方形绿/红玻璃底色，一眼辨识）
        LinearLayout leftStatus = Ui.card(a);
        GradientDrawable stCardBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                running ? new int[]{0x3834C759, 0x1834C759, 0x26FFFFFF}
                        : new int[]{0x38FF3B30, 0x18FF3B30, 0x26FFFFFF});
        stCardBg.setCornerRadius(a.dp(20));
        stCardBg.setStroke(a.dp(1), running ? 0x8834C759 : 0x88FF3B30);
        leftStatus.setBackground(stCardBg);
        leftStatus.setPadding(a.dp(18), a.dp(18), a.dp(16), a.dp(18));
        leftStatus.setMinimumHeight(a.dp(156));
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lsLp.rightMargin = a.dp(5);
        leftStatus.setLayoutParams(lsLp);

        LinearLayout dotTitleRow = new LinearLayout(a);
        dotTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        dotTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(a);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(running ? MainActivity.C_GREEN : MainActivity.C_RED);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(a.dp(10), a.dp(10));
        dotLp.rightMargin = a.dp(8);
        dot.setLayoutParams(dotLp);
        dotTitleRow.addView(dot);

        TextView stTitle = new TextView(a);
        stTitle.setText(running ? "运行中" : "未运行");
        stTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        stTitle.setTextColor(running ? 0xFF1E8E3E : MainActivity.C_RED);
        stTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        dotTitleRow.addView(stTitle);
        leftStatus.addView(dotTitleRow);

        TextView stSub = new TextView(a);
        if (running) {
            if (hookCount > 0) {
                stSub.setText("已生效 " + hookCount + " 项 Hook" + (lastTime != null ? "\n" + lastTime : ""));
            } else {
                stSub.setText("框架已激活\n启动相机后生效");
            }
        } else {
            stSub.setText("请在管理器中激活并勾选作用域后重试");
        }
        stSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        stSub.setTextColor(MainActivity.C_TEXT_SUB);
        stSub.setPadding(0, a.dp(8), 0, 0);
        leftStatus.addView(stSub);
        topGrid.addView(leftStatus);

        // 右列：上下两张玻璃小卡（上：当前版本 | 下：版本更新）
        LinearLayout rightCol = new LinearLayout(a);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rcColLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rcColLp.leftMargin = a.dp(5);
        rightCol.setLayoutParams(rcColLp);

        String myVer = "?";
        try {
            myVer = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {}

        LinearLayout verCard = Ui.card(a);
        verCard.setGravity(Gravity.CENTER_VERTICAL);
        verCard.setPadding(a.dp(16), a.dp(14), a.dp(14), a.dp(14));
        LinearLayout.LayoutParams vcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        vcLp.bottomMargin = a.dp(5);
        verCard.setLayoutParams(vcLp);
        TextView verLbl = new TextView(a);
        verLbl.setText("当前版本");
        verLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        verLbl.setTextColor(MainActivity.C_TEXT_SUB);
        verCard.addView(verLbl);
        TextView verTitle = new TextView(a);
        verTitle.setText("v" + myVer);
        verTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        verTitle.setTextColor(MainActivity.C_TEXT_MAIN);
        verTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        verTitle.setPadding(0, a.dp(2), 0, 0);
        verCard.addView(verTitle);
        rightCol.addView(verCard);

        LinearLayout updCard = Ui.card(a);
        updCard.setGravity(Gravity.CENTER_VERTICAL);
        updCard.setPadding(a.dp(16), a.dp(14), a.dp(14), a.dp(14));
        LinearLayout.LayoutParams ucLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        ucLp.topMargin = a.dp(5);
        updCard.setLayoutParams(ucLp);
        TextView updLbl = new TextView(a);
        updLbl.setText("版本更新");
        updLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        updLbl.setTextColor(MainActivity.C_TEXT_SUB);
        updCard.addView(updLbl);
        TextView verSub = new TextView(a);
        verSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        verSub.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        verSub.setPadding(0, a.dp(2), 0, 0);
        if (AutoUpdateCheck.hasUpdate) {
            verSub.setText("发现新版本 ›");
            verSub.setTextColor(MainActivity.C_ACCENT);
            updCard.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { AutoUpdateCheck.showUpdateDialog(a); }
            });
        } else if (AutoUpdateCheck.checked) {
            verSub.setText("已是最新版本");
            verSub.setTextColor(MainActivity.C_GREEN);
        } else {
            verSub.setText("检查更新中...");
            verSub.setTextColor(MainActivity.C_TEXT_SUB);
        }
        updCard.addView(verSub);
        rightCol.addView(updCard);

        topGrid.addView(rightCol);

        c.addView(topGrid);

        // ===== 2) 设备信息（统一在一个玻璃卡片内）=====
        TextView devLbl = Ui.sectionLabel(a, "设备信息");
        devLbl.setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(6));
        c.addView(devLbl);
        LinearLayout card1 = Ui.card(a);
        addRow(card1, getDeviceDisplayName(), Build.MODEL + " (" + Build.DEVICE + ")", 0);
        Ui.divider(a, card1);

        String inc = getProp("ro.build.version.incremental");
        String miOs = getProp("ro.mi.os.version.name");
        String rawOs = (inc != null && !inc.isEmpty()) ? inc : miOs;
        String sysVer = (rawOs != null && !rawOs.isEmpty()) ? rawOs : Build.DISPLAY;

        LinearLayout sysRow = new LinearLayout(a);
        sysRow.setOrientation(LinearLayout.HORIZONTAL);
        sysRow.setPadding(a.dp(20), a.dp(14), a.dp(20), a.dp(14));

        LinearLayout leftSys = new LinearLayout(a);
        leftSys.setOrientation(LinearLayout.VERTICAL);
        leftSys.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView osLbl = new TextView(a);
        osLbl.setText("系统版本");
        osLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        osLbl.setTextColor(MainActivity.C_TEXT_SUB);
        leftSys.addView(osLbl);
        TextView osVal = new TextView(a);
        osVal.setText(sysVer);
        osVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        osVal.setTextColor(MainActivity.C_TEXT_MAIN);
        osVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        osVal.setPadding(0, a.dp(3), a.dp(8), 0);
        leftSys.addView(osVal);
        sysRow.addView(leftSys);

        View vSep = new View(a);
        vSep.setBackgroundColor(MainActivity.C_DIVIDER);
        LinearLayout.LayoutParams vSepLp = new LinearLayout.LayoutParams(
                a.dp(1), ViewGroup.LayoutParams.MATCH_PARENT);
        vSepLp.rightMargin = a.dp(16);
        sysRow.addView(vSep, vSepLp);

        LinearLayout rightSys = new LinearLayout(a);
        rightSys.setOrientation(LinearLayout.VERTICAL);
        rightSys.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView andLbl = new TextView(a);
        andLbl.setText("Android");
        andLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        andLbl.setTextColor(MainActivity.C_TEXT_SUB);
        rightSys.addView(andLbl);
        TextView andVal = new TextView(a);
        andVal.setText(Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        andVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        andVal.setTextColor(MainActivity.C_TEXT_MAIN);
        andVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        andVal.setPadding(0, a.dp(3), 0, 0);
        rightSys.addView(andVal);
        sysRow.addView(rightSys);

        card1.addView(sysRow);
        c.addView(card1);

        // ===== 模块状态 =====
        TextView camLbl = Ui.sectionLabel(a, "模块状态");
        camLbl.setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(6));
        c.addView(camLbl);

        String ver = "未安装";
        boolean installed = false;
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(MainActivity.CAMERA_PKG, 0);
            ver = pi.versionName;
            installed = true;
        } catch (Throwable ignored) {}
        boolean verOk = installed && MainActivity.EXPECTED_VERSION.equals(ver);

        LinearLayout card2 = Ui.card(a);
        addPillRow(card2, "相机版本", ver,
                installed ? (verOk ? MainActivity.C_GREEN : MainActivity.C_ACCENT) : MainActivity.C_RED,
                !installed ? "未安装" : (verOk ? "已验证" : "未验证"));
        Ui.divider(a, card2);
        addPillRow(card2, "Root 权限", null,
                a.hasRoot() ? MainActivity.C_GREEN : MainActivity.C_RED,
                a.hasRoot() ? "已授权" : "未授权");
        Ui.divider(a, card2);
        addPillRow(card2, "文件访问", null,
                a.hasStoragePerm() ? MainActivity.C_GREEN : MainActivity.C_RED,
                a.hasStoragePerm() ? "已授权" : "需要授权");
        Ui.divider(a, card2);
        boolean confOk = new File(MainActivity.CONF_PATH).exists();
        addPillRow(card2, "配置文件", null,
                confOk ? MainActivity.C_GREEN : MainActivity.C_ACCENT,
                confOk ? "已生成" : "未生成");
        c.addView(card2);

        if (installed && !verOk) {
            TextView warn = new TextView(a);
            warn.setText("当前相机版本与已验证版本（" + MainActivity.EXPECTED_VERSION
                    + "）不同，部分功能可能无法生效。");
            warn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            warn.setTextColor(MainActivity.C_ACCENT);
            warn.setPadding(a.dp(8), a.dp(12), a.dp(8), 0);
            c.addView(warn);
        }

        TextView hint = new TextView(a);
        hint.setText("修改任何配置后，可点击右下角「+」重启或打开相机。");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        hint.setTextColor(MainActivity.C_TEXT_SUB);
        hint.setPadding(a.dp(8), a.dp(12), a.dp(8), 0);
        c.addView(hint);

        sv.addView(c);
        return sv;
    }

    private static final java.util.Map<String, String> DEVICE_NAMES = new java.util.HashMap<>();
    static {
        // 小米 10/11/12/13/14/15/17/18
        DEVICE_NAMES.put("umi", "Xiaomi 10");
        DEVICE_NAMES.put("cmi", "Xiaomi 10 Pro");
        DEVICE_NAMES.put("cas", "Xiaomi 10 至尊纪念版");
        DEVICE_NAMES.put("thyme", "Xiaomi 10S");
        DEVICE_NAMES.put("venus", "Xiaomi 11");
        DEVICE_NAMES.put("mars", "Xiaomi 11 Pro");
        DEVICE_NAMES.put("star", "Xiaomi 11 Ultra");
        DEVICE_NAMES.put("cupid", "Xiaomi 12");
        DEVICE_NAMES.put("zeus", "Xiaomi 12 Pro");
        DEVICE_NAMES.put("psyche", "Xiaomi 12X");
        DEVICE_NAMES.put("daumier", "Xiaomi 12 Pro 天玑版");
        DEVICE_NAMES.put("mayfly", "Xiaomi 12S");
        DEVICE_NAMES.put("unicorn", "Xiaomi 12S Pro");
        DEVICE_NAMES.put("thor", "Xiaomi 12S Ultra");
        DEVICE_NAMES.put("fuxi", "Xiaomi 13");
        DEVICE_NAMES.put("nuwa", "Xiaomi 13 Pro");
        DEVICE_NAMES.put("ishtar", "Xiaomi 13 Ultra");
        DEVICE_NAMES.put("houji", "Xiaomi 14");
        DEVICE_NAMES.put("shennong", "Xiaomi 14 Pro");
        DEVICE_NAMES.put("shennong_t", "Xiaomi 14 Pro 钛金属版");
        DEVICE_NAMES.put("aurora", "Xiaomi 14 Ultra");
        DEVICE_NAMES.put("dada", "Xiaomi 15");
        DEVICE_NAMES.put("haotian", "Xiaomi 15 Pro");
        DEVICE_NAMES.put("dijun", "Xiaomi 15S Pro");
        DEVICE_NAMES.put("xuanyuan", "Xiaomi 15 Ultra");
        DEVICE_NAMES.put("pudding", "Xiaomi 17");
        DEVICE_NAMES.put("pandora", "Xiaomi 17 Pro");
        DEVICE_NAMES.put("popsicle", "Xiaomi 17 Pro Max");
        DEVICE_NAMES.put("byron", "Xiaomi 17 Max");
        DEVICE_NAMES.put("chagall", "Xiaomi 17T");
        DEVICE_NAMES.put("warhol", "Xiaomi 17T Pro");
        DEVICE_NAMES.put("nezha", "Xiaomi 17 Ultra");
        DEVICE_NAMES.put("venice", "Xiaomi 18");
        DEVICE_NAMES.put("hongkong", "Xiaomi 18 Pro");
        DEVICE_NAMES.put("madrid", "Xiaomi 18 Pro Max");
        // MIX / Civi
        DEVICE_NAMES.put("cetus", "Xiaomi MIX Fold");
        DEVICE_NAMES.put("zizhan", "Xiaomi MIX Fold 2");
        DEVICE_NAMES.put("babylon", "Xiaomi MIX Fold 3");
        DEVICE_NAMES.put("goku", "Xiaomi MIX Fold 4");
        DEVICE_NAMES.put("ruyi", "Xiaomi MIX Flip");
        DEVICE_NAMES.put("bixi", "Xiaomi MIX Flip 2");
        DEVICE_NAMES.put("mona", "Xiaomi Civi");
        DEVICE_NAMES.put("zijin", "Xiaomi Civi 1S");
        DEVICE_NAMES.put("ziyi", "Xiaomi Civi 2");
        DEVICE_NAMES.put("yuechu", "Xiaomi Civi 3");
        DEVICE_NAMES.put("chenfeng", "Xiaomi Civi 4 Pro");
        DEVICE_NAMES.put("luming", "Xiaomi Civi 5 Pro");
        // 小米平板
        DEVICE_NAMES.put("nabu", "Xiaomi Pad 5");
        DEVICE_NAMES.put("elish", "Xiaomi Pad 5 Pro");
        DEVICE_NAMES.put("enuma", "Xiaomi Pad 5 Pro 5G");
        DEVICE_NAMES.put("dagu", "Xiaomi Pad 5 Pro 12.4");
        DEVICE_NAMES.put("pipa", "Xiaomi Pad 6");
        DEVICE_NAMES.put("liuqin", "Xiaomi Pad 6 Pro");
        DEVICE_NAMES.put("yudi", "Xiaomi Pad 6 Max 14");
        DEVICE_NAMES.put("sheng", "Xiaomi Pad 6S Pro 12.4");
        DEVICE_NAMES.put("uke", "Xiaomi Pad 7");
        DEVICE_NAMES.put("muyu", "Xiaomi Pad 7 Pro");
        DEVICE_NAMES.put("jinghu", "Xiaomi Pad 7 Ultra");
        DEVICE_NAMES.put("violin", "Xiaomi Pad 7S Pro 12.5");
        DEVICE_NAMES.put("yupei", "Xiaomi Pad 8");
        DEVICE_NAMES.put("piano", "Xiaomi Pad 8 Pro");
        DEVICE_NAMES.put("donghai", "Xiaomi Pad 9");
        DEVICE_NAMES.put("yupei_d", "Xiaomi Pad 9");
        DEVICE_NAMES.put("shuntian", "Xiaomi Pad 9 Pro");
        DEVICE_NAMES.put("yingtian", "Xiaomi Pad 9 Pro Max");
        // 红米 K 系列
        DEVICE_NAMES.put("alioth", "Redmi K40");
        DEVICE_NAMES.put("haydn", "Redmi K40 Pro(+)");
        DEVICE_NAMES.put("ares", "Redmi K40 游戏增强版");
        DEVICE_NAMES.put("munch", "Redmi K40S");
        DEVICE_NAMES.put("rubens", "Redmi K50");
        DEVICE_NAMES.put("matisse", "Redmi K50 Pro");
        DEVICE_NAMES.put("diting", "Redmi K50 至尊版");
        DEVICE_NAMES.put("ingres", "Redmi K50 电竞版");
        DEVICE_NAMES.put("rembrandt", "Redmi K60E");
        DEVICE_NAMES.put("mondrian", "Redmi K60");
        DEVICE_NAMES.put("socrates", "Redmi K60 Pro");
        DEVICE_NAMES.put("corot", "Redmi K60 至尊版");
        DEVICE_NAMES.put("duchamp", "Redmi K70E");
        DEVICE_NAMES.put("vermeer", "Redmi K70");
        DEVICE_NAMES.put("manet", "Redmi K70 Pro");
        DEVICE_NAMES.put("rothko", "Redmi K70 至尊版");
        DEVICE_NAMES.put("zorn", "Redmi K80");
        DEVICE_NAMES.put("miro", "Redmi K80 Pro");
        DEVICE_NAMES.put("dali", "Redmi K80 至尊版");
        DEVICE_NAMES.put("annibale", "Redmi K90");
        DEVICE_NAMES.put("myron", "Redmi K90 Pro Max");
        DEVICE_NAMES.put("prague", "Redmi K90 Max");
        DEVICE_NAMES.put("warsaw", "Redmi K90 至尊版");
        DEVICE_NAMES.put("athens", "Redmi K100 (Pro)");
        DEVICE_NAMES.put("songyuan", "Redmi K100 Pro Max");
        // 红米 Turbo / Note / 数字 / Pad
        DEVICE_NAMES.put("peridot", "Redmi Turbo 3");
        DEVICE_NAMES.put("rodin", "Redmi Turbo 4");
        DEVICE_NAMES.put("onyx", "Redmi Turbo 4 Pro");
        DEVICE_NAMES.put("klee", "Redmi Turbo 5");
        DEVICE_NAMES.put("dash", "Redmi Turbo 5 Max");
        DEVICE_NAMES.put("evergo", "Redmi Note 11 5G");
        DEVICE_NAMES.put("pissarro", "Redmi Note 11 Pro(+)");
        DEVICE_NAMES.put("veux", "Redmi Note 11E Pro");
        DEVICE_NAMES.put("lightcm", "Redmi Note 11R");
        DEVICE_NAMES.put("light", "Redmi Note 11E");
        DEVICE_NAMES.put("xaga", "Redmi Note 11T Pro(+)");
        DEVICE_NAMES.put("sunstone", "Redmi Note 12 5G / Note 12R Pro");
        DEVICE_NAMES.put("ruby", "Redmi Note 12 Pro");
        DEVICE_NAMES.put("redwood", "Redmi Note 12 Pro 极速版");
        DEVICE_NAMES.put("marble", "Redmi Note 12 Turbo");
        DEVICE_NAMES.put("pearl", "Redmi Note 12T Pro");
        DEVICE_NAMES.put("gold", "Redmi Note 13R Pro");
        DEVICE_NAMES.put("garnet", "Redmi Note 13 Pro");
        DEVICE_NAMES.put("zircon", "Redmi Note 13 Pro+");
        DEVICE_NAMES.put("breeze", "Redmi Note 13R");
        DEVICE_NAMES.put("beryl", "Redmi Note 14 5G");
        DEVICE_NAMES.put("malachite", "Redmi Note 14 Pro");
        DEVICE_NAMES.put("amethyst", "Redmi Note 14 Pro+");
        DEVICE_NAMES.put("kunzite", "Redmi Note 15");
        DEVICE_NAMES.put("lapis", "Redmi Note 15 Pro");
        DEVICE_NAMES.put("flourite", "Redmi Note 15 Pro+");
        DEVICE_NAMES.put("spring", "Redmi Note 15R");
        DEVICE_NAMES.put("mist", "Redmi Note 17");
        DEVICE_NAMES.put("iolite", "Redmi Note 17 Pro");
        DEVICE_NAMES.put("sky", "Redmi 12R");
        DEVICE_NAMES.put("air", "Redmi 13C / 13R");
        DEVICE_NAMES.put("flame", "Redmi 14R");
        DEVICE_NAMES.put("lake", "Redmi 14C / 17C");
        DEVICE_NAMES.put("tornado", "Redmi 15R");
        DEVICE_NAMES.put("somalia", "Redmi 17 5G");
        DEVICE_NAMES.put("steppe", "Redmi M100");
        DEVICE_NAMES.put("yunluo", "Redmi Pad");
        DEVICE_NAMES.put("xun", "Redmi Pad SE");
        DEVICE_NAMES.put("dizi", "Redmi Pad Pro");
        DEVICE_NAMES.put("ruan", "Redmi Pad Pro 5G");
        DEVICE_NAMES.put("turner", "Redmi K Pad");
        DEVICE_NAMES.put("taiko", "Redmi Pad 2");
        DEVICE_NAMES.put("flute", "Redmi Pad 2 Pro");
        DEVICE_NAMES.put("organ", "Redmi Pad 2 Pro 5G");
        DEVICE_NAMES.put("yili", "Redmi K Pad 2");
        DEVICE_NAMES.put("guitra", "Redmi Pad 2 SE");
        DEVICE_NAMES.put("erhu", "Redmi Pad 2 SE 4G");
    }

    private String getDeviceDisplayName() {
        String dev = Build.DEVICE == null ? "" : Build.DEVICE.toLowerCase();
        String name = DEVICE_NAMES.get(dev);
        if (name != null) return name;
        String market = getProp("ro.product.marketname");
        if (market != null && !market.isEmpty() && !market.equals(Build.MODEL)) return market;
        return "设备型号";
    }

    // ---------- 行组件 ----------

    private void addRow(LinearLayout card, String label, String value, int valueColor) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(15), a.dp(20), a.dp(15));

        TextView l = new TextView(a);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        l.setTextColor(MainActivity.C_TEXT_MAIN);
        l.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(l);

        TextView v = new TextView(a);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        v.setTextColor(valueColor == 0 ? MainActivity.C_TEXT_SUB : valueColor);
        row.addView(v);

        card.addView(row);
    }

    /** 带彩色胶囊的行 */
    private void addPillRow(LinearLayout card, String label, String extra,
                            int pillColor, String pillText) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(14), a.dp(20), a.dp(14));

        TextView l = new TextView(a);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        l.setTextColor(MainActivity.C_TEXT_MAIN);
        l.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(l);

        if (extra != null) {
            TextView ex = new TextView(a);
            ex.setText(extra);
            ex.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            ex.setTextColor(MainActivity.C_TEXT_SUB);
            ex.setPadding(0, 0, a.dp(10), 0);
            row.addView(ex);
        }

        TextView pill = new TextView(a);
        pill.setText(pillText);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pill.setTextColor(0xFFFFFFFF);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pillColor);
        bg.setCornerRadius(a.dp(10));
        pill.setBackground(bg);
        row.addView(pill);

        card.addView(row);
    }

    // ---------- 数据 ----------

    private String readStatus() {
        File f = new File(MainActivity.CONF_DIR + "/status.json");
        if (!f.exists()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private int parseHookCount(String json) {
        if (json == null) return 0;
        try {
            int i = json.indexOf("\"hooks\":");
            if (i < 0) return 0;
            int start = i + 8;
            int end = json.indexOf(',', start);
            if (end < 0) end = json.indexOf('}', start);
            return Integer.parseInt(json.substring(start, end).trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    private String parseValue(String json, String key) {
        if (json == null) return null;
        try {
            int i = json.indexOf("\"" + key + "\":");
            if (i < 0) return null;
            int q1 = json.indexOf('"', i + key.length() + 3);
            if (q1 < 0) return null;
            int q2 = json.indexOf('"', q1 + 1);
            if (q2 < 0) return null;
            return json.substring(q1 + 1, q2);
        } catch (Throwable t) {
            return null;
        }
    }

    private String getProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method m = sp.getMethod("get", String.class, String.class);
            return (String) m.invoke(null, key, "");
        } catch (Throwable t) {
            return "";
        }
    }
}
