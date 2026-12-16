package com.starlight.cameratuner;

import android.util.TypedValue;
import android.view.View;
import android.widget.Toast;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;

/** 功能页：功能开关 / 模式开关 / 高级 / 可见性编辑 */
public class FunctionPage {

    private final MainActivity a;
    final Map<String, CapsuleSwitch> switches = new LinkedHashMap<>();
    final Map<String, CapsuleSwitch> modeSwitches = new LinkedHashMap<>();
    final Map<String, android.widget.EditText> edits = new LinkedHashMap<>();
    private TextView legendFocalDescView;

    FunctionPage(MainActivity a) { this.a = a; }

    ScrollView build() {
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackgroundColor(0x00000000);
        sv.setClipToPadding(false);

        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(a.dp(16), a.getStatusBarHeight() + a.dp(8), a.dp(16), a.dp(100));

        c.addView(Ui.pageTitle(a, "功能"));

        // 搜索框（玻璃胶囊）
        final LinearLayout searchBox = new LinearLayout(a);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable searchBg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0x78FFFFFF, 0x48FFFFFF, 0x5EFFFFFF});
        searchBg.setCornerRadius(a.dp(16));
        searchBg.setStroke(a.dp(1), 0xE8FFFFFF);
        searchBox.setBackground(searchBg);
        searchBox.setPadding(a.dp(14), a.dp(4), a.dp(10), a.dp(4));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, a.dp(42));
        sblp.bottomMargin = a.dp(8);
        searchBox.setLayoutParams(sblp);

        android.widget.ImageView searchIcon = new android.widget.ImageView(a);
        searchIcon.setImageResource(R.drawable.ic_search);
        searchIcon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(a.dp(18), a.dp(18));
        silp.rightMargin = a.dp(8);
        searchBox.addView(searchIcon, silp);

        final android.widget.EditText searchEt = new android.widget.EditText(a);
        searchEt.setHint("搜索功能名称或说明...");
        searchEt.setHintTextColor(0x88666677);
        searchEt.setTextColor(0xFF1A1A24);
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchEt.setBackground(null);
        searchEt.setSingleLine(true);
        searchEt.setPadding(0, 0, 0, 0);
        searchBox.addView(searchEt, new LinearLayout.LayoutParams(
                0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final TextView clearBtn = new TextView(a);
        clearBtn.setText("✕");
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        clearBtn.setTextColor(MainActivity.C_TEXT_SUB);
        clearBtn.setPadding(a.dp(8), a.dp(4), a.dp(6), a.dp(4));
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { searchEt.setText(""); }
        });
        searchBox.addView(clearBtn);
        c.addView(searchBox);

        final TextView emptyHint = new TextView(a);
        emptyHint.setText("没有找到匹配的功能");
        emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyHint.setTextColor(MainActivity.C_TEXT_SUB);
        emptyHint.setGravity(android.view.Gravity.CENTER);
        emptyHint.setPadding(0, a.dp(36), 0, a.dp(36));
        emptyHint.setVisibility(View.GONE);

        // 核心功能
        c.addView(Ui.firstSectionLabel(a, "核心功能"));
        LinearLayout card1 = Ui.card(a);
        addZoomPresetRow(a, card1);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "fake.enable", "机型伪装",
                "让相机认为自己是 18 Pro Max (madrid)", R.drawable.ic_phone, switches);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "cvtype.natural", "原色风格",
                "启用原色风格，使用小米原生管线", R.drawable.ic_camera, switches);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "opengate.enable", "片门全开",
                "专业录像可输出 4096×3072 全画幅", R.drawable.ic_film, switches);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "pixel.fix", "2亿像素闪退修复",
                "开启后 2 亿像素模式按快门不再闪退（默认开）", R.drawable.ic_pixel, switches);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "tone.fix", "调色盘成片修复",
                "让调色盘效果应用到成片,不再是预览生效",
                R.drawable.ic_tone, switches);
        Ui.divider(a, card1);
        Ui.switchRow(a, card1, "flash.fix", "闪光灯修复",
                "修复闪光灯无法正常使用",
                R.drawable.ic_flash, switches);
        c.addView(card1);

        // 特色功能
        c.addView(Ui.sectionLabel(a, "特色功能"));
        LinearLayout cardFeat = Ui.card(a);
        Ui.switchRow(a, cardFeat, "live.supertele", "动态照片 + 超级长焦",
                "开着超级长焦也能拍动态照片，两者不再互斥", R.drawable.ic_livephoto, switches);
        Ui.divider(a, cardFeat);
        Ui.switchRow(a, cardFeat, "tilt.switch", "移轴开关",
                "在相机左上角显示移轴悬浮开关（圆形/平行）", R.drawable.ic_tilt, switches);
        Ui.divider(a, cardFeat);
        Ui.switchRow(a, cardFeat, "hdr.force", "启用HDR强制开启",
                "解锁 HDR 三态切换（关 / 自动 / 强制开启）", R.drawable.ic_hdr, switches);
        Ui.divider(a, cardFeat);
        Ui.switchRow(a, cardFeat, "zoom.sound.mute", "禁用变焦刻度音效",
                "静音轮盘变焦滑动时的哒哒哒刻度声，不影响其他相机音效", R.drawable.ic_zoom_mute, switches);
        c.addView(cardFeat);

        // 传奇一瞬
        c.addView(Ui.sectionLabel(a, "传奇一瞬"));
        LinearLayout cardColor = Ui.card(a);
        Ui.switchRow(a, cardColor, "legend.color", "色彩模拟",
                "让传奇一瞬正常出片", R.drawable.ic_color, switches);
        Ui.divider(a, cardColor);
        addLegendFilterRows(a, cardColor);
        c.addView(cardColor);

        // 水印
        c.addView(Ui.sectionLabel(a, "水印"));
        LinearLayout cardWm = Ui.card(a);
        Ui.switchRow(a, cardWm, "watermark.enable", "自定义水印",
                "决定水印上的品牌与机型", R.drawable.ic_watermark, switches);
        Ui.divider(a, cardWm);
        final TextView[] brandHolder = new TextView[1];
        brandHolder[0] = Ui.choiceRow(a, cardWm, 0,
                "品牌标识", "决定水印左边的品牌（小米 / 红米 / POCO）",
                brandShort(a), null,
                new Runnable() {
                    public void run() { showBrandPicker(a, brandHolder[0]); }
                });
        Ui.divider(a, cardWm);
        Ui.editRow(a, cardWm, "watermark.name", "机型文字",
                "决定水印右侧的机型文字，如 18 Pro Max", edits);
        c.addView(cardWm);

        // 模式开关
        c.addView(Ui.sectionLabel(a, "模式"));
        LinearLayout card2 = Ui.card(a);
        int[] icons = {R.drawable.ic_ai, R.drawable.ic_water, R.drawable.ic_clapper,
                R.drawable.ic_moon, R.drawable.ic_night};
        for (int i = 0; i < MainActivity.MODE_PRESETS.length; i++) {
            String[] p = MainActivity.MODE_PRESETS[i];
            if (p[1].endsWith("MasterLiveModuleEntry")) continue;
            if (card2.getChildCount() > 0) Ui.divider(a, card2);
            int iconRes = (i < icons.length) ? icons[i] : R.drawable.ic_star;
            Ui.switchRow(a, card2, "mode:" + p[1], p[0], p[2],
                    iconRes, modeSwitches);
        }
        c.addView(card2);

        // 焦段
        c.addView(Ui.sectionLabel(a, "焦段"));
        LinearLayout cardZ = Ui.card(a);
        // ── 重映射组 ──
        Ui.switchRow(a, cardZ, "zoom.enable", "焦段重映射",
                "按机型自动修正焦段档位，可手动微调", R.drawable.ic_zoom, switches);
        Ui.divider(a, cardZ);
        Ui.editRow(a, cardZ, "zoom_remap", "档位重映射",
                "格式：旧:新，逗号分隔。例：0.7:0.6,3.2:5,6.4:10", edits);
        Ui.divider(a, cardZ);
        Ui.editRow(a, cardZ, "zoom_drop", "档位剔除",
                "需开启焦段重映射。格式：逗号分隔。例：4.3", edits);
        // ── 循环组 ──
        Ui.divider(a, cardZ);
        Ui.switchRow(a, cardZ, "legend.zoomcycle", "档位循环修正",
                "修复到最大档位后继续点击会乱跳的问题", R.drawable.ic_loop, switches);
        Ui.divider(a, cardZ);
        Ui.editRow(a, cardZ, "legend.zoomcycle_stops", "循环档位表",
                "格式：逗号分隔。例：5,10,20", edits);
        Ui.divider(a, cardZ);
        Ui.editRow(a, cardZ, "legend.zoomcycle_min", "最低干预倍率",
                "低于此倍率不做循环修正。例：1.5", edits);

        // ── 长焦组 ──
        Ui.divider(a, cardZ);
        Ui.switchRow(a, cardZ, "legend.prolens", "专业模式长焦修复",
                "修复专业模式点 5x 无法调用长焦的问题", R.drawable.ic_tele, switches);
        Ui.divider(a, cardZ);
        Ui.editRow(a, cardZ, "legend.prolens_modes", "生效模式",
                "默认 167（专业模式），一般无需修改", edits);
        c.addView(cardZ);

        // 实用性功能 - 不稳定谨慎使用
        c.addView(Ui.sectionLabel(a, "实用性功能 - 不稳定谨慎使用"));
        LinearLayout cardExp = Ui.card(a);
        Ui.switchRow(a, cardExp, "caps.force", "传奇一瞬镜头效果",
                "解锁 23/35/50/75/120mm 五档双摄虚化与光圈调节 - 该功能目前仅适配 15 Pro", R.drawable.ic_lens_bokeh, switches);
        Ui.divider(a, cardExp);
        addLegendFocalRow(a, cardExp);
        Ui.divider(a, cardExp);
        Ui.switchRow(a, cardExp, "legend.bokeh.pipeline", "启用人像双摄管线",
                "开启后走 15 Pro 人像双摄虚化；关闭后仅保留 UI 面板，底层交由原生或其他模块接管", R.drawable.ic_dual_pipeline, switches);
        Ui.divider(a, cardExp);
        Ui.switchRow(a, cardExp, "smart.scene", "智能场景面板",
                "解锁拍照/录像模式场景面板（剪影/舞台/烟花/烟火）", R.drawable.ic_smart_scene, switches);
        Ui.divider(a, cardExp);
        for (String[] p : MainActivity.MODE_PRESETS) {
            if (p[1].endsWith("MasterLiveModuleEntry")) {
                Ui.switchRow(a, cardExp, "mode:" + p[1], p[0], p[2],
                        R.drawable.ic_motion, modeSwitches);
                break;
            }
        }
        c.addView(cardExp);

        // 可见性编辑
        c.addView(Ui.sectionLabel(a, "模式可见性编辑"));
        LinearLayout card4 = Ui.card(a);
        Ui.clickRow(a, card4, "自定义显示模式", "手动填写 enable_mode 列表", new Runnable() {
            public void run() { editList("enable_mode"); }
        });
        Ui.divider(a, card4);
        Ui.clickRow(a, card4, "自定义隐藏模式", "手动填写 disable_mode 列表", new Runnable() {
            public void run() { editList("disable_mode"); }
        });
        c.addView(card4);

        // ===== 高级参数（置底）=====
        // 高级参数（置底）
        c.addView(Ui.sectionLabel(a, "高级参数"));
        LinearLayout cardAdv = Ui.card(a);
        Ui.editRow(a, cardAdv, "level", "传奇一瞬设备等级",
                "模拟的设备等级，2 为最高。影响传奇一瞬模式可用性，一般无需修改。", edits);
        Ui.divider(a, cardAdv);
        Ui.editRow(a, cardAdv, "raw.type", "RAW 回调类型",
                "0x10 为默认输出，0x11 为 MultiRawHdr。改错可能导致传奇一瞬无法拍照。", edits);
        Ui.divider(a, cardAdv);
        Ui.editRow(a, cardAdv, "prolens.idx_tele", "长焦镜头索引",
                "专业模式长焦的 roleId。4 = ultraTele（5x 潜望），一般无需修改。", edits);
        Ui.divider(a, cardAdv);
        Ui.editRow(a, cardAdv, "prolens.idx_wide", "主摄镜头索引",
                "主摄默认 1。一般无需修改。", edits);
        Ui.divider(a, cardAdv);
        Ui.editRow(a, cardAdv, "prolens.idx_ultra", "超广角镜头索引",
                "超广角默认 0。一般无需修改。", edits);

        c.addView(cardAdv);
        c.addView(emptyHint);

        final LinearLayout containerRef = c;
        searchEt.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) {
                String q = s == null ? "" : s.toString().trim().toLowerCase();
                clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                filterContent(containerRef, searchBox, emptyHint, q);
            }
        });

        sv.addView(c);
        applyValues();
        return sv;
    }

    private void filterContent(LinearLayout container, View searchBox, TextView emptyHint, String q) {
        int visibleCards = 0;
        View pendingLabel = null;
        int n = container.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = container.getChildAt(i);
            if (i == 0 || child == searchBox || child == emptyHint) continue;
            if (child instanceof TextView) {
                pendingLabel = child;
                continue;
            }
            if (child instanceof LinearLayout) {
                LinearLayout card = (LinearLayout) child;
                boolean cardVisible = filterCard(card, q);
                card.setVisibility(cardVisible ? View.VISIBLE : View.GONE);
                if (pendingLabel != null) {
                    pendingLabel.setVisibility(cardVisible ? View.VISIBLE : View.GONE);
                    pendingLabel = null;
                }
                if (cardVisible) visibleCards++;
            }
        }
        emptyHint.setVisibility(!q.isEmpty() && visibleCards == 0 ? View.VISIBLE : View.GONE);
    }

    private boolean filterCard(LinearLayout card, String q) {
        int count = card.getChildCount();
        int visibleRows = 0;
        View lastVisibleRow = null;
        View pendingDivider = null;
        for (int i = 0; i < count; i++) {
            View child = card.getChildAt(i);
            boolean isDivider = !(child instanceof android.view.ViewGroup)
                    && child.getLayoutParams() != null
                    && child.getLayoutParams().height <= a.dp(2);
            if (isDivider) {
                child.setVisibility(View.GONE);
                pendingDivider = child;
                continue;
            }
            boolean match = q.isEmpty() || containsText(child, q);
            child.setVisibility(match ? View.VISIBLE : View.GONE);
            if (match) {
                if (lastVisibleRow != null && pendingDivider != null) {
                    pendingDivider.setVisibility(View.VISIBLE);
                }
                lastVisibleRow = child;
                pendingDivider = null;
                visibleRows++;
            }
        }
        return visibleRows > 0;
    }

    private boolean containsText(View v, String q) {
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.toString().toLowerCase().contains(q)) return true;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (containsText(vg.getChildAt(i), q)) return true;
            }
        }
        return false;
    }

    void applyValues() {
        Map<String, String> conf = a.readConfig();
        for (Map.Entry<String, CapsuleSwitch> e : switches.entrySet()) {
            final String key = e.getKey();
            final CapsuleSwitch sw = e.getValue();
            String v = conf.get(key);
            // 新增功能默认关闭：键缺失时视为「关」，避免升级用户被强推
            boolean on;
            if ("live.supertele".equals(key) || "tilt.switch".equals(key)
                    || "caps.force".equals(key) || "smart.scene".equals(key)
                    || "zoom.sound.mute".equals(key)) {
                on = v != null && ("1".equals(v) || "true".equalsIgnoreCase(v));
            } else {
                on = v == null || "1".equals(v) || "true".equalsIgnoreCase(v);
            }
            sw.setCheckedImmediate(on);
            sw.setOnCheckedChangeListener(new CapsuleSwitch.OnCheckedChangeListener() {
                public void onCheckedChanged(CapsuleSwitch s, boolean checked) {
                    a.writeConfig(key, checked ? "1" : "0");
                    if ("legend.bokeh.pipeline".equals(key)) {
                        applyHalDualBokehMount(checked);
                    }
                }
            });
        }

        String enableRaw = a.readRawConfig("enable_mode");
        for (Map.Entry<String, CapsuleSwitch> e : modeSwitches.entrySet()) {
            final String key = e.getKey();
            final String cls = key.startsWith("mode:") ? key.substring(5) : key;
            final CapsuleSwitch sw = e.getValue();
            sw.setCheckedImmediate(enableRaw.contains(cls));
            sw.setOnCheckedChangeListener(new CapsuleSwitch.OnCheckedChangeListener() {
                public void onCheckedChanged(CapsuleSwitch s, boolean checked) {
                    a.setEnableMode(cls, checked);
                }
            });
        }

        // 刷新编辑行的"当前值"显示
        refreshValueLabels(conf);
        refreshLegendFocalDesc(conf);
    }

    private void applyHalDualBokehMount(final boolean enable) {
        final String inner;
        if (enable) {
            inner = "MOD=/data/adb/modules/cameratuner_hal; "
                    + "[ -d \"$MOD\" ] && rm -f \"$MOD/disable_dualbokeh\"; "
                    + "am force-stop " + MainActivity.CAMERA_PKG + " 2>/dev/null; "
                    + "killall -9 vendor.qti.camera.provider-service_64 camerahalserver 2>/dev/null; "
                    + "for f in dualbokehpreview.json dualbokehsnapshot.json; do "
                    + "SRC=\"$MOD/odm/etc/camera/xiaomi/$f\"; "
                    + "DST=\"/odm/etc/camera/xiaomi/$f\"; "
                    + "if [ -f \"$SRC\" ] && [ -f \"$DST\" ]; then "
                    + "chmod 0644 \"$SRC\"; "
                    + "chcon u:object_r:vendor_configs_file:s0 \"$SRC\" 2>/dev/null; "
                    + "umount -l \"$DST\" 2>/dev/null; "
                    + "mount --bind \"$SRC\" \"$DST\"; "
                    + "fi; done; "
                    + "killall -9 vendor.qti.camera.provider-service_64 camerahalserver 2>/dev/null; true";
        } else {
            inner = "MOD=/data/adb/modules/cameratuner_hal; "
                    + "[ -d \"$MOD\" ] && touch \"$MOD/disable_dualbokeh\"; "
                    + "am force-stop " + MainActivity.CAMERA_PKG + " 2>/dev/null; "
                    + "killall -9 vendor.qti.camera.provider-service_64 camerahalserver 2>/dev/null; "
                    + "umount -l /odm/etc/camera/xiaomi/dualbokehpreview.json 2>/dev/null; "
                    + "umount -l /odm/etc/camera/xiaomi/dualbokehsnapshot.json 2>/dev/null; "
                    + "killall -9 vendor.qti.camera.provider-service_64 camerahalserver 2>/dev/null; true";
        }
        // 切入全局根挂载命名空间 (PID 1)，确保对相机 HAL 进程生效
        final String cmd = "nsenter -t 1 -m -- sh -c '" + inner + "'";
        a.execRootAsync(cmd, new Runnable() {
            public void run() {
                android.widget.Toast.makeText(a,
                        enable ? "人像双摄管线与 HAL 节点已热启用" : "人像双摄管线与 HAL 节点已热卸载",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static final int[] LEGEND_FOCALS = new int[] { 23, 35, 50, 75, 120 };
    private static final String[] LEGEND_FOCAL_NAMES = new String[] {
            "23mm · 广角", "35mm · 人文", "50mm · 经典", "75mm · 肖像", "120mm · 长焦"
    };
    private static final String[] LEGEND_FOCAL_SUBS = new String[] {
            "F2.0 主摄无裁切（1.00x）",
            "F2.0 主摄裁切（1.48x · 原生默认）",
            "F1.4 主摄裁切（2.12x）",
            "F1.4 主摄裁切（3.18x · 原生默认）",
            "F2.0 5x 潜望长焦（4.97x）"
    };

    private java.util.Set<Integer> parseEnabledLegendFocals(String raw) {
        java.util.LinkedHashSet<Integer> set = new java.util.LinkedHashSet<>();
        if (raw != null && !raw.trim().isEmpty()) {
            for (String p : raw.split(",")) {
                try {
                    int f = Integer.parseInt(p.trim());
                    for (int k : LEGEND_FOCALS) {
                        if (k == f) set.add(f);
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (set.isEmpty()) {
            for (int k : LEGEND_FOCALS) set.add(k);
        }
        return set;
    }

    private String formatLegendFocalSummary(java.util.Set<Integer> set) {
        StringBuilder sb = new StringBuilder("已启用：");
        boolean first = true;
        for (int k : LEGEND_FOCALS) {
            if (set.contains(k)) {
                if (!first) sb.append(" / ");
                sb.append(k);
                first = false;
            }
        }
        sb.append("mm（点击自选）");
        return sb.toString();
    }

    private void refreshLegendFocalDesc(Map<String, String> conf) {
        if (legendFocalDescView == null) return;
        java.util.Set<Integer> set = parseEnabledLegendFocals(conf != null ? conf.get("legend.bokeh.lenses") : null);
        legendFocalDescView.setText(formatLegendFocalSummary(set));
    }

    private void addLegendFocalRow(final MainActivity a, LinearLayout card) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(15), a.dp(16), a.dp(15));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showLegendFocalDialog(); }
        });

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText("传奇一瞬启用焦段");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        TextView d = new TextView(a);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        d.setTextColor(MainActivity.C_TEXT_SUB);
        d.setPadding(0, a.dp(3), 0, 0);
        legendFocalDescView = d;
        refreshLegendFocalDesc(a.readConfig());
        col.addView(d);
        row.addView(col);

        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setPadding(a.dp(8), 0, 0, 0);
        row.addView(arrow);

        card.addView(row);
    }

    private void showLegendFocalDialog() {
        Map<String, String> conf = a.readConfig();
        java.util.Set<Integer> cur = parseEnabledLegendFocals(conf.get("legend.bokeh.lenses"));
        final CapsuleSwitch[] swList = new CapsuleSwitch[LEGEND_FOCALS.length];

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);

        // 顶部快捷预设胶囊（全选五档 / 原生 35·75），不挤占底部「取消 / 保存」按钮宽度
        LinearLayout presetRow = new LinearLayout(a);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = a.dp(8);
        presetRow.setLayoutParams(prLp);

        String[] presetLabels = new String[] { "全选五档", "原生 35 · 75mm" };
        for (int p = 0; p < 2; p++) {
            final boolean fullFive = (p == 0);
            TextView chip = new TextView(a);
            chip.setText(presetLabels[p]);
            chip.setSingleLine(true);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            chip.setTextColor(MainActivity.C_ACCENT);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(6));
            android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
            cbg.setColor(0x1AE0567C);
            cbg.setCornerRadius(a.dp(12));
            chip.setBackground(cbg);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (p > 0) clp.leftMargin = a.dp(8);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    // 先打开目标项再关闭多余项，避免触发"至少保留一项"防呆拦截
                    for (int i = 0; i < LEGEND_FOCALS.length; i++) {
                        int f = LEGEND_FOCALS[i];
                        boolean target = fullFive || (f == 35 || f == 75);
                        if (target) swList[i].setChecked(true);
                    }
                    for (int i = 0; i < LEGEND_FOCALS.length; i++) {
                        int f = LEGEND_FOCALS[i];
                        boolean target = fullFive || (f == 35 || f == 75);
                        if (!target) swList[i].setChecked(false);
                    }
                }
            });
            presetRow.addView(chip);
        }
        box.addView(presetRow);

        for (int i = 0; i < LEGEND_FOCALS.length; i++) {
            final int idx = i;
            if (i > 0) {
                View div = new View(a);
                div.setBackgroundColor(0x0F000000);
                box.addView(div, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, a.dp(1)));
            }
            LinearLayout item = new LinearLayout(a);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(android.view.Gravity.CENTER_VERTICAL);
            item.setPadding(a.dp(4), a.dp(11), a.dp(4), a.dp(11));

            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvName = new TextView(a);
            tvName.setText(LEGEND_FOCAL_NAMES[i]);
            tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvName.setTextColor(MainActivity.C_TEXT_MAIN);
            col.addView(tvName);

            TextView tvSub = new TextView(a);
            tvSub.setText(LEGEND_FOCAL_SUBS[i]);
            tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tvSub.setTextColor(MainActivity.C_TEXT_SUB);
            tvSub.setPadding(0, a.dp(2), 0, 0);
            col.addView(tvSub);
            item.addView(col);

            final CapsuleSwitch sw = new CapsuleSwitch(a);
            sw.setAccentColor(MainActivity.C_ACCENT);
            sw.setLayoutParams(new LinearLayout.LayoutParams(a.dp(52), a.dp(32)));
            sw.setCheckedImmediate(cur.contains(LEGEND_FOCALS[i]));
            sw.setOnCheckedChangeListener(new CapsuleSwitch.OnCheckedChangeListener() {
                public void onCheckedChanged(CapsuleSwitch s, boolean checked) {
                    if (!checked) {
                        int count = 0;
                        for (CapsuleSwitch other : swList) {
                            if (other != null && other.isChecked()) count++;
                        }
                        if (count == 0) {
                            s.setChecked(true);
                            Toast.makeText(a, "请至少保留一个启用焦段", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            });
            swList[i] = sw;
            item.addView(sw);

            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    CapsuleSwitch s = swList[idx];
                    boolean next = !s.isChecked();
                    if (!next) {
                        int count = 0;
                        for (CapsuleSwitch other : swList) {
                            if (other != null && other.isChecked()) count++;
                        }
                        if (count <= 1) {
                            Toast.makeText(a, "请至少保留一个启用焦段", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                    s.setChecked(next);
                }
            });
            box.addView(item);
        }

        TunerDialog.create(a)
                .title("选择启用焦段")
                .customView(box)
                .negative("取消", null)
                .positive("保存", new TunerDialog.OnAction() {
                    public void onClick(TunerDialog d) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < LEGEND_FOCALS.length; i++) {
                            if (swList[i].isChecked()) {
                                if (sb.length() > 0) sb.append(",");
                                sb.append(LEGEND_FOCALS[i]);
                            }
                        }
                        if (sb.length() == 0) sb.append("35,75");
                        a.writeConfig("legend.bokeh.lenses", sb.toString());
                        refreshLegendFocalDesc(a.readConfig());
                        Toast.makeText(a, "已保存，重启相机生效", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    /** 遍历视图树，刷新 tag=value:xxx 的 TextView */
    void refreshValueLabels(final Map<String, String> conf) {
        // 通过 Activity 的 contentArea 遍历
        android.view.ViewGroup content = a.getContentRoot();
        if (content == null) return;
        java.util.List<android.view.View> all = new java.util.ArrayList<>();
        collectViews(content, all);
        for (android.view.View v : all) {
            Object tag = v.getTag();
            if (tag instanceof String && ((String) tag).startsWith("value:")) {
                String key = ((String) tag).substring(6);
                String val = conf.get(key);
                ((android.widget.TextView) v).setText(val == null ? "未设置" : val);
            }
        }
    }

    private void collectViews(android.view.View v, java.util.List<android.view.View> out) {
        out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectViews(g.getChildAt(i), out);
        }
    }

    void editList(final String key) {
        final android.widget.EditText et = new android.widget.EditText(a);
        et.setHint("每行一个类全名");
        et.setMinLines(6);
        et.setGravity(android.view.Gravity.TOP);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        et.setText(a.readRawConfig(key));

        final String key2 = key;
        TunerDialog td = TunerDialog.create(a)
                .title(key2)
                .editable(a.readRawConfig(key2))
                .negative("取消", null)
                .positive("保存", new TunerDialog.OnAction() {
                    public void onClick(TunerDialog d) {
                        android.widget.EditText e = d.getEditText();
                        saveList(key2, (e == null ? "" : e.getText().toString()).split("\n"));
                    }
                });
        td.show();
    }

    void saveList(String key, String[] values) {
        java.io.File dir = new java.io.File(MainActivity.CONF_DIR);
        if (!dir.exists()) dir.mkdirs();
        java.io.File f = new java.io.File(MainActivity.CONF_PATH);
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (f.exists()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (!t.startsWith(key + "=")) lines.add(line);
                }
            } catch (Throwable ignored) {}
        }
        for (String v : values) {
            v = v.trim();
            if (!v.isEmpty()) lines.add(key + "=" + v);
        }
        try (java.io.FileWriter fw = new java.io.FileWriter(f)) {
            for (String l : lines) { fw.write(l); fw.write("\n"); }
            android.widget.Toast.makeText(a, "已保存", android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            android.widget.Toast.makeText(a, "保存失败：" + t, android.widget.Toast.LENGTH_LONG).show();
        }
    }




    /** 焦段预设选择行：一键填入对应机型的 zoom_remap（带右侧绿色状态胶囊） */
    private void addZoomPresetRow(final MainActivity a, LinearLayout card) {
        final java.util.Map<String, String> conf = a.readConfig();
        final String curRemap = conf.get("zoom_remap");
        final ZoomPresets.Preset detected = ZoomPresets.current();

        // 判断当前已套用的是哪个预设：优先读 zoom.preset（设备代号），
        // 老配置没有这个键时回退到按焦段值匹配。
        final String curDrop = conf.get("zoom_drop");
        ZoomPresets.Preset applied = ZoomPresets.byDevice(conf.get("zoom.preset"));
        // 用户手动改过 zoom_remap 的话，记的预设就失效了
        if (applied != null && !ZoomPresets.matchesBoth(curRemap, curDrop, applied)) {
            applied = null;
        }
        if (applied == null && curRemap != null && !curRemap.trim().isEmpty()) {
            for (ZoomPresets.Preset p : ZoomPresets.ALL) {
                if (ZoomPresets.matchesBoth(curRemap, curDrop, p)) { applied = p; break; }
            }
        }

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(16), a.dp(16), a.dp(16));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText("机型预设");
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        TextView d = new TextView(a);
        String desc;
        if (applied != null) {
            desc = "已套用 " + applied.display + "，点击更换";
        } else if (curRemap != null && !curRemap.trim().isEmpty()) {
            desc = "当前为自定义焦段，点击选择预设";
        } else if (detected != null) {
            desc = "检测到 " + detected.display + "，点击套用";
        } else {
            desc = "选择机型，一键填入焦段映射";
        }
        d.setText(desc);
        d.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        d.setTextColor(MainActivity.C_TEXT_SUB);
        d.setPadding(0, a.dp(3), 0, 0);
        col.addView(d);

        row.addView(col);

        // 右侧绿色状态胶囊
        if (applied != null || detected != null) {
            ZoomPresets.Preset show = (applied != null) ? applied : detected;
            boolean isApplied = (applied != null);

            TextView chip = new TextView(a);
            chip.setText(isApplied ? ("\u2713 " + show.display) : show.display);
            chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11);
            android.graphics.drawable.GradientDrawable cb =
                    new android.graphics.drawable.GradientDrawable();
            if (isApplied) {
                cb.setColor(0x1A34C759);       // 浅绿底
                chip.setTextColor(0xFF1A9E45); // 绿字
            } else {
                cb.setColor(0x0D000000);       // 极淡灰底
                chip.setTextColor(0xFF9A9A9E); // 灰字
            }
            cb.setCornerRadius(a.dp(9));
            chip.setBackground(cb);
            chip.setPadding(a.dp(9), a.dp(3), a.dp(9), a.dp(3));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = a.dp(10);
            chip.setLayoutParams(lp);
            row.addView(chip);
        }

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showPresetDialog(a, detected);
            }
        });

        card.addView(row);
    }


    /** 弹出预设选择列表（自绘，紧凑样式） */
    private void showPresetDialog(final MainActivity a, final ZoomPresets.Preset detected) {
        // 先算出当前配置实际套用的是哪个预设（优先 zoom.preset）
        final java.util.Map<String, String> c0 = a.readConfig();
        final String curRemap = c0.get("zoom_remap");
        final String curDrop = c0.get("zoom_drop");
        ZoomPresets.Preset applied = ZoomPresets.byDevice(c0.get("zoom.preset"));
        if (applied != null && !ZoomPresets.matchesBoth(curRemap, curDrop, applied)) {
            applied = null;
        }
        if (applied == null && curRemap != null && !curRemap.trim().isEmpty()) {
            for (ZoomPresets.Preset p : ZoomPresets.ALL) {
                if (ZoomPresets.matchesBoth(curRemap, curDrop, p)) { applied = p; break; }
            }
        }
        final ZoomPresets.Preset appliedFinal = applied;

        final android.app.Dialog dlg = new android.app.Dialog(a,
                android.R.style.Theme_Translucent_NoTitleBar);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        final int dp = a.dp(1);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(a.dp(8), a.dp(18), a.dp(8), a.dp(10));

        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(a.dp(22));
        root.setBackground(bg);

        // 标题
        TextView t = new TextView(a);
        t.setText("选择机型预设");
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTextColor(0xFF1C1C1E);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                android.graphics.Typeface.NORMAL));
        t.setPadding(a.dp(14), 0, a.dp(14), a.dp(10));
        root.addView(t);

        // 提示
        TextView hint = new TextView(a);
        hint.setText("选中后自动填入焦段映射，可再手动修改");
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setTextColor(0xFF8E8E93);
        hint.setPadding(a.dp(14), 0, a.dp(14), a.dp(8));
        root.addView(hint);

        // 滚动列表
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, a.dp(2), 0, a.dp(2));

        for (int k = 0; k < ZoomPresets.ALL.length; k++) {
            final ZoomPresets.Preset p = ZoomPresets.ALL[k];
            final boolean isCur = (detected != null && detected == p);
            final boolean isApplied = (appliedFinal != null && appliedFinal == p);

            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(a.dp(14), a.dp(13), a.dp(14), a.dp(13));

            // 圆角背景：使用中 > 当前设备
            android.graphics.drawable.GradientDrawable rbg =
                    new android.graphics.drawable.GradientDrawable();
            if (isApplied) {
                rbg.setColor(0x1434C759);
            } else if (isCur) {
                rbg.setColor(0x14FF6B00);
            } else {
                rbg.setColor(0x00000000);
            }
            rbg.setCornerRadius(a.dp(12));
            row.setBackground(rbg);

            TextView name = new TextView(a);
            name.setText(p.display);
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
            if (isApplied) {
                name.setTextColor(0xFF1A9E45);
                name.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                        android.graphics.Typeface.NORMAL));
            } else if (isCur) {
                name.setTextColor(0xFFE85D00);
                name.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                        android.graphics.Typeface.NORMAL));
            } else {
                name.setTextColor(0xFF1C1C1E);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            name.setLayoutParams(lp);
            row.addView(name);

            // 右侧标记区（可能两个都有）
            LinearLayout tags = new LinearLayout(a);
            tags.setOrientation(LinearLayout.HORIZONTAL);
            tags.setGravity(android.view.Gravity.CENTER_VERTICAL);

            if (isCur) {
                TextView c = new TextView(a);
                c.setText("当前设备");
                c.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10);
                c.setTextColor(0xFFE85D00);
                android.graphics.drawable.GradientDrawable cb1 =
                        new android.graphics.drawable.GradientDrawable();
                cb1.setColor(0x1AE85D00);
                cb1.setCornerRadius(a.dp(8));
                c.setBackground(cb1);
                c.setPadding(a.dp(7), a.dp(2), a.dp(7), a.dp(2));
                tags.addView(c);
            }

            if (isApplied) {
                TextView c2 = new TextView(a);
                c2.setText("\u2713 使用中");
                c2.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10);
                c2.setTextColor(0xFF1A9E45);
                android.graphics.drawable.GradientDrawable cb2 =
                        new android.graphics.drawable.GradientDrawable();
                cb2.setColor(0x1A34C759);
                cb2.setCornerRadius(a.dp(8));
                c2.setBackground(cb2);
                c2.setPadding(a.dp(7), a.dp(2), a.dp(7), a.dp(2));
                LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                c2lp.leftMargin = a.dp(6);
                c2.setLayoutParams(c2lp);
                tags.addView(c2);
            }

            if (!isCur && !isApplied) {
                // 都没标：显示焦段值
                TextView tail = new TextView(a);
                tail.setText(joinFloats(p.target));
                tail.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11);
                tail.setTextColor(0xFFAEAEB2);
                tags.addView(tail);
            }

            row.addView(tags);

            final int idx = k;
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dlg.dismiss();
                    ZoomPresets.Preset sel = ZoomPresets.ALL[idx];
                    a.writeConfig("zoom_remap", sel.toRemapString());
                    a.writeConfig("zoom_drop", sel.toDropString());
                    a.writeConfig("legend.zoomcycle_stops", sel.toCycleString());
                    a.writeConfig("zoom.preset", sel.device);
                    a.refreshCurrentPage();
                    android.widget.Toast.makeText(a,
                            "已套用 " + sel.display + " 焦段",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            list.addView(row);
        }

        // 分隔 + 自定义
        View line = new View(a);
        line.setBackgroundColor(0x1A000000);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, a.dp(1));
        llp.leftMargin = a.dp(14);
        llp.rightMargin = a.dp(14);
        llp.topMargin = a.dp(6);
        llp.bottomMargin = a.dp(6);
        line.setLayoutParams(llp);
        list.addView(line);

        LinearLayout custom = new LinearLayout(a);
        custom.setOrientation(LinearLayout.VERTICAL);
        custom.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        TextView cn = new TextView(a);
        cn.setText("自定义");
        cn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        cn.setTextColor(0xFF1C1C1E);
        custom.addView(cn);
        TextView cd = new TextView(a);
        cd.setText("手动填写下方「档位重映射」，此处不改动");
        cd.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11);
        cd.setTextColor(0xFF8E8E93);
        custom.addView(cd);
        custom.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dlg.dismiss(); }
        });
        list.addView(custom);

        sv.addView(list);
        root.addView(sv);

        dlg.setContentView(root);

        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            // 背景遮罩（Translucent 主题不会自动加）
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams wlp = w.getAttributes();
            wlp.dimAmount = 0.5f;
            wlp.width = a.getResources().getDisplayMetrics().widthPixels - a.dp(48);
            wlp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(wlp);
            w.setDimAmount(0.5f);
        }
        dlg.show();
    }

    /** 把焦段数组拼成 "0.6 / 1 / 2 / 5 / 10" */
    private static String joinFloats(float[] arr) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(" / ");
            float v = arr[i];
            if (Math.abs(v - Math.round(v)) < 0.0001f) {
                sb.append((int) Math.round(v));
            } else {
                sb.append(v);
            }
        }
        return sb.toString();
    }


    /** 传奇一瞬三种风格对应的滤镜选择行 */
    private void addLegendFilterRows(final MainActivity a, LinearLayout card) {
        final java.util.Map<String, String> conf = a.readConfig();

        // 注意：相机里 UI 第 2 档绑定的是 m10r、第 3 档绑定的是 m9，
        // 这里按相机实际顺序排列，避免改一档影响到另一档。
        String[] keys = {"legend.filter.m3", "legend.filter.m10r", "legend.filter.m9"};
        String[] titles = {"黑白胶片", "当代经典", "传奇 CCD"};
        int[] defaults = {86, 73, 84};

        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            final int def = defaults[i];
            String raw = conf.get(key);
            int id = def;
            if (raw != null && !raw.isEmpty()) {
                try {
                    id = Integer.parseInt(raw.trim());
                } catch (Throwable ignored) {
                }
            }
            final int cur = id;
            Ui.clickRow(a, card, titles[i],
                    "当前：" + FilterPicker.nameOf(cur) + "（点击更换）",
                    new Runnable() {
                        public void run() {
                            FilterPicker.show(a, key, cur);
                        }
                    });
            if (i < keys.length - 1) {
                Ui.divider(a, card);
            }
        }
        Ui.divider(a, card);
        Ui.clickRow(a, card, "恢复默认滤镜",
                "三个风格恢复成 黑白400 / 自然 / 柯达64",
                new Runnable() {
                    public void run() {
                        a.writeConfig(FilterPicker.KEY_M3, String.valueOf(FilterPicker.DEF_M3));
                        a.writeConfig(FilterPicker.KEY_M9, String.valueOf(FilterPicker.DEF_M9));
                        a.writeConfig(FilterPicker.KEY_M10R, String.valueOf(FilterPicker.DEF_M10R));
                        a.refreshCurrentPage();
                        android.widget.Toast.makeText(a, "已恢复默认滤镜",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                });
    }

    /** 品牌 logo 简短值（用于行右侧显示） */
    private String brandShort(MainActivity a) {
        String v = a.readRawConfig("watermark.brand");
        if (v == null || v.trim().isEmpty()) return "跟随原生";
        return v.trim();
    }

    /** 品牌 logo 选择弹窗（自绘列表，单选即保存） */
    private void showBrandPicker(final MainActivity a, final TextView descView) {
        final String[] values = {"", "XIAOMI", "Redmi", "POCO"};
        final String[] labels = {
                "跟随相机原生", "XIAOMI（小米）",
                "Redmi（红米）", "POCO"
        };
        final String[] descs = {
                "不改动，logo 用相机原生品牌",
                "小米品牌图",
                "红米品牌图",
                "POCO 品牌图"
        };
        String cur = a.readRawConfig("watermark.brand");
        int sel = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(cur == null ? "" : cur.trim())) { sel = i; break; }
        }

        final TunerDialog[] dlgRef = new TunerDialog[1];
        final TextView[] boxes = new TextView[values.length];
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < values.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(a.dp(4), a.dp(11), a.dp(4), a.dp(11));

            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView label = new TextView(a);
            label.setText(labels[i]);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14.5f);
            label.setTextColor(MainActivity.C_TEXT_MAIN);
            col.addView(label);

            TextView sub = new TextView(a);
            sub.setText(descs[i]);
            sub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11.5f);
            sub.setTextColor(MainActivity.C_TEXT_SUB);
            sub.setPadding(0, a.dp(3), 0, 0);
            col.addView(sub);

            row.addView(col);

            final TextView box = new TextView(a);
            box.setGravity(android.view.Gravity.CENTER);
            box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
            box.setTextColor(0xFFFFFFFF);
            box.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            box.setIncludeFontPadding(false);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(a.dp(22), a.dp(22));
            bp.leftMargin = a.dp(10);
            box.setLayoutParams(bp);
            applyBrandBox(a, box, i == sel);
            boxes[i] = box;
            row.addView(box);

            row.setOnClickListener(new android.view.View.OnClickListener() {
                public void onClick(android.view.View v) {
                    a.writeConfig("watermark.brand", values[idx]);
                    descView.setText(values[idx].isEmpty() ? "跟随原生" : values[idx]);
                    android.widget.Toast.makeText(a,
                            "已保存，重启相机后生效",
                            android.widget.Toast.LENGTH_SHORT).show();
                    if (dlgRef[0] != null) dlgRef[0].dismiss();
                }
            });
            list.addView(row);

            if (i < values.length - 1) {
                android.view.View line = new android.view.View(a);
                line.setBackgroundColor(0x0C000000);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, a.dp(1));
                lp.leftMargin = a.dp(4);
                lp.rightMargin = a.dp(4);
                list.addView(line, lp);
            }
        }

        dlgRef[0] = TunerDialog.create(a)
                .title("品牌标识")
                .customView(list)
                .negative("取消", null);
        dlgRef[0].show();
    }

    /** 品牌选项右侧勾选框样式 */
    private void applyBrandBox(MainActivity a, TextView box, boolean on) {
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(a.dp(7));
        if (on) {
            bg.setColor(MainActivity.C_ACCENT);
            box.setText("✓");
        } else {
            bg.setColor(0x00000000);
            bg.setStroke((int) (a.dp(1) * 1.5f), 0x33000000);
            box.setText("");
        }
        box.setBackground(bg);
    }
}
