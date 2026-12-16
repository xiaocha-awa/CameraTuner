package com.starlight.cameratuner;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** UI 工具方法 */
public class Ui {

    // ---------- 页面框架 ----------

    static LinearLayout pageTitle(final MainActivity a, final String text) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(a.dp(8), a.dp(20), a.dp(8), a.dp(18));

        final TextView t = new TextView(a) {
            private android.graphics.LinearGradient gradient;

            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                if (w > 0) {
                    // 玫红 -> 紫 -> 蓝（对应 HTML 预览的 100deg 渐变）   #修改
                    gradient = new android.graphics.LinearGradient(
                            0, 0, w, 0,
                            new int[]{0xFFE0567C, 0xFFB96FD6, 0xFF6E9BE8},
                            new float[]{0f, 0.52f, 1f},
                            android.graphics.Shader.TileMode.CLAMP);
                    getPaint().setShader(gradient);
                    invalidate();
                }
            }

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                if (gradient != null) getPaint().setShader(gradient);
                super.onDraw(c);
            }
        };
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        t.setTextColor(0xFFE0567C);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        wrap.addView(t);
        return wrap;
    }

    static TextView sectionLabel(MainActivity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(MainActivity.C_TEXT_SUB);
        t.setPadding(a.dp(10), a.dp(22), 0, a.dp(10));
        return t;
    }

    /** 页面第一个分组标签：顶部间距更小，避免标题下方出现大片空白 */
    static TextView firstSectionLabel(MainActivity a, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(MainActivity.C_TEXT_SUB);
        t.setPadding(a.dp(10), a.dp(6), 0, a.dp(10));
        return t;
    }

    /** 应用统一的细玫红滚动条，替换系统默认样式 */
    static void customScrollbar(MainActivity a, ScrollView sv) {
        GradientDrawable thumb = new GradientDrawable();
        thumb.setColor(0x45E0567C);
        thumb.setCornerRadius(a.dp(4));
        thumb.setSize(a.dp(3), a.dp(36));
        sv.setVerticalScrollbarThumbDrawable(thumb);
        sv.setScrollbarFadingEnabled(false);
        sv.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
    }

    static ScrollView wrap(ScrollView sv) {
        return sv;
    }

    // ---------- 卡片 ----------

    /**
     * 玻璃卡片   #修改 2026-10-26
     * 62% 半透明白 + 1dp 白色描边 + 淡阴影，让背景光斑透出来形成玻璃感。
     * Java 里没有 backdrop-filter，这里用「半透明 + 描边 + 背景透出」模拟。
     */
    static LinearLayout card(MainActivity a) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);

        GradientDrawable glass = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x8AFFFFFF, 0x62F6F7FB, 0x78FFFFFF});
        glass.setCornerRadius(a.dp(20));
        glass.setStroke(a.dp(1), 0xB8FFFFFF);

        card.setBackground(glass);
        card.setClipToOutline(true);
        return card;
    }

    /** 物理弹簧按压反馈：按下微缩，松手带阻尼回弹（不拦截点击事件） */
    static void springTap(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, android.view.MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        view.animate().scaleX(0.965f).scaleY(0.965f).setDuration(90)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                        break;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f).setDuration(260)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(1.8f)).start();
                        break;
                }
                return false;
            }
        });
    }

    /** 强调卡片：带一层极淡的玫红到紫的渐变底（机型预设用）   #新增 */
    static LinearLayout accentCard(MainActivity a) {
        LinearLayout card = card(a);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x2CE0567C, 0x1AB96FD6, 0x22FFFFFF});
        g.setCornerRadius(a.dp(20));
        g.setStroke(a.dp(1), 0xDCFFFFFF);
        card.setBackground(g);
        return card;
    }

    static void divider(MainActivity a, LinearLayout card) {
        View v = new View(a);
        v.setBackgroundColor(MainActivity.C_DIVIDER);  // #修改 半透明黑
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(1));
        lp.leftMargin = a.dp(20);
        lp.rightMargin = a.dp(20);
        card.addView(v, lp);
    }

    // ---------- 行 ----------

    /** 信息行：左标签 右值 */
    static void infoRow(MainActivity a, LinearLayout card, String label, String value) {
        infoRow(a, card, label, value, MainActivity.C_TEXT_SUB);
    }

    static void infoRow(MainActivity a, LinearLayout card, String label, String value, int valueColor) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(17), a.dp(20), a.dp(17));

        TextView l = new TextView(a);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        l.setTextColor(MainActivity.C_TEXT_MAIN);
        l.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(l);

        TextView v = new TextView(a);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        v.setTextColor(valueColor);
        row.addView(v);

        card.addView(row);
    }

    /** 可点击行（带右箭头） */
    static void clickRow(MainActivity a, LinearLayout card, String title, String desc, final Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(16), a.dp(16), a.dp(16));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onClick.run(); }
        });

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(a);
            d.setText(desc);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            d.setTextColor(MainActivity.C_TEXT_SUB);
            d.setPadding(0, a.dp(3), 0, 0);
            col.addView(d);
        }
        row.addView(col);

        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setPadding(a.dp(8), 0, 0, 0);
        row.addView(arrow);

        card.addView(row);
    }

    /**
     * 开关行   #修改 2026-10-26
     * 图标默认灰紫，开关打开时才变玫红（原来全橙，一片糊）。
     * 也用于「机型伪装」这种图标 + 开关的行。
     */
    private static final String[] WARN_KEYS = {
            "请勿", "卡死", "风险", "警告", "⚠", "失效", "崩溃"
    };

    /** 判断说明文字是否属于风险提示，命中则用警示色渲染 */
    static boolean isWarningText(String desc) {
        if (desc == null) return false;
        for (String k : WARN_KEYS) {
            if (desc.contains(k)) return true;
        }
        return false;
    }


    static void switchRow(MainActivity a, LinearLayout card, final String key,
                          String title, String desc, int iconRes,
                          final java.util.Map<String, CapsuleSwitch> registry) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(14), a.dp(14), a.dp(14));

        final ImageView iv;
        if (iconRes != 0) {
            iv = new ImageView(a);
            iv.setImageResource(iconRes);
            iv.setColorFilter(MainActivity.C_ACCENT);   // 图标常驻玫红
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(a.dp(22), a.dp(22));
            ip.rightMargin = a.dp(14);
            iv.setLayoutParams(ip);
            row.addView(iv);
        } else {
            iv = null;
        }

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(a);
            d.setText(desc);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            // 风险提示用警示橙：命中关键词即变色（不再用主色，避免和主色混淆）
            d.setTextColor(isWarningText(desc) ? MainActivity.C_ORANGE : MainActivity.C_TEXT_SUB);
            d.setPadding(0, a.dp(4), 0, 0);
            col.addView(d);
        }
        row.addView(col);

        CapsuleSwitch sw = new CapsuleSwitch(a);
        sw.setAccentColor(MainActivity.C_ACCENT);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(a.dp(52), a.dp(32));
        sw.setLayoutParams(sp);

        row.addView(sw);
        if (registry != null) registry.put(key, sw);

        card.addView(row);
    }

    /** 可点击编辑行：点击弹窗编辑 */
    static void editRow(final MainActivity a, LinearLayout card, final String key,
                        String title, String desc,
                        java.util.Map<String, android.widget.EditText> registry) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(16), a.dp(16),
                desc != null && !desc.isEmpty() ? a.dp(6) : a.dp(16));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(a);
            d.setText(desc);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            d.setTextColor(MainActivity.C_TEXT_SUB);
            d.setPadding(0, a.dp(4), 0, 0);
            col.addView(d);
        }
        row.addView(col);

        TextView valueView = new TextView(a);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        valueView.setTextColor(MainActivity.C_TEXT_SUB);
        valueView.setPadding(a.dp(8), 0, 0, 0);
        valueView.setTag("value:" + key);
        row.addView(valueView);

        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setPadding(a.dp(6), 0, 0, 0);
        row.addView(arrow);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String cur = a.readConfig().get(key);
                showEditDialog(a, key, cur == null ? "" : cur, registry);
            }
        });

        card.addView(row);
    }

    /** 弹出编辑对话框 */
    static void showEditDialog(final MainActivity a, final String key, String current,
                               final java.util.Map<String, android.widget.EditText> registry) {
        final String k = key;
        TunerDialog td = TunerDialog.create(a)
                .title(k)
                .editable(current)
                .singleLine()
                .negative("取消", null)
                .positive("保存", new TunerDialog.OnAction() {
                    public void onClick(TunerDialog d) {
                        android.widget.EditText e = d.getEditText();
                        if (e != null) {
                            a.writeConfig(k, e.getText().toString().trim());
                            a.refreshCurrentPage();
                        }
                    }
                });
        td.show();
    }

    /**
     * 可点击选择行：图标 + 标题 + 副标题 + 右侧当前值 + 箭头。
     * 点击整行触发 onClick。
     *
     * @param valueTag 非空时写入 setTag("value:"+valueTag)，可被 refreshValueLabels 自动刷新
     * @return 右侧显示值的 TextView（供调用方手动更新）
     */
    static TextView choiceRow(MainActivity a, LinearLayout card, int iconRes,
                              String title, String desc, String value, String valueTag,
                              final Runnable onClick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(20), a.dp(14), a.dp(14), a.dp(14));

        if (iconRes != 0) {
            ImageView iv = new ImageView(a);
            iv.setImageResource(iconRes);
            iv.setColorFilter(MainActivity.C_ACCENT);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(a.dp(22), a.dp(22));
            ip.rightMargin = a.dp(14);
            iv.setLayoutParams(ip);
            row.addView(iv);
        }

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(MainActivity.C_TEXT_MAIN);
        col.addView(t);

        if (desc != null && !desc.isEmpty()) {
            TextView d = new TextView(a);
            d.setText(desc);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            d.setTextColor(isWarningText(desc) ? MainActivity.C_ORANGE : MainActivity.C_TEXT_SUB);
            d.setPadding(0, a.dp(4), 0, 0);
            col.addView(d);
        }
        row.addView(col);

        TextView valueView = new TextView(a);
        valueView.setText(value == null ? "" : value);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        valueView.setTextColor(MainActivity.C_ACCENT);
        valueView.setPadding(a.dp(8), 0, 0, 0);
        if (valueTag != null && !valueTag.isEmpty()) {
            valueView.setTag("value:" + valueTag);
        }
        row.addView(valueView);

        TextView arrow = new TextView(a);
        arrow.setText("\u203a");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        arrow.setTextColor(0xFFC7C7CC);
        arrow.setPadding(a.dp(6), 0, 0, 0);
        row.addView(arrow);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onClick.run(); }
        });

        card.addView(row);
        return valueView;
    }
}
