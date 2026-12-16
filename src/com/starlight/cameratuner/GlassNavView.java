package com.starlight.cameratuner;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * 液态玻璃底部导航栏 + 右侧圆形 "+" 玻璃按钮 + 向上形变展开抽屉（Metal 物理折射 1:1 AGSL 移植版）
 *
 * - 双层真实折射：
 *     1) layer1：左侧底栏/抽屉玻璃板 + 右侧圆形 "+" 按钮（共享 SDF 玻璃体、精确法线折射、RGB 色散、顶部聚光/底部焦散、斜向高光边）
 *     2) lifted lens：按下/拖拽底栏时 240Hz 弹簧抬升放大镜胶囊，对整块 layer1 二次放大 + 三次方强折射 + 强 RGB 色散
 * - 抽屉形变：点击 "+" 按钮旋转 135° 变为 "×"，左侧底栏玻璃板弹性生长为 4 列网格液态玻璃抽屉（预留槽位，无白底卡片，图标+标签直接浮于玻璃）
 * - 纯 GPU 零拷贝：API 33+ 直接通过 RenderEffect.createRuntimeShaderEffect 挂载到内容容器，AABB 早退保护帧率
 * - API < 33 自动回退到 Canvas 轻量绘制
 */
public class GlassNavView extends View {

    public interface OnTabSelectedListener {
        void onTabSelected(int index, boolean fromDrag);
    }

    public interface OnProgressListener {
        void onProgressChanged(float offset);
    }

    public interface OnActionListener {
        void onActionClick(int actionIndex);
    }

    private static final int TAB_COUNT = 3;
    private static final int GRID_COLS = 4;
    private static final int GRID_ROWS = 2; // 预留 8 个槽位，后续扩展只需往数组追加
    private static final int MAX_TILES = GRID_COLS * GRID_ROWS;

    private static final float MARGIN_H_DP = 24f;
    private static final float MARGIN_BOTTOM_DP = 26f;
    private static final float BAR_H_DP = 54f;
    private static final float GAP_DP = 10f;
    private static final float TAB_PAD_DP = 5f;
    private static final float ICON_SIZE_DP = 22f;

    private static final float TILE_PAD_X_DP = 10f;
    private static final float PANEL_TOP_PAD_DP = 16f;
    private static final float ROW_H_DP = 60f;
    private static final float PANEL_H_DP = PANEL_TOP_PAD_DP + ROW_H_DP * GRID_ROWS + 8f;

    private static final int MODE_NONE = 0;
    private static final int MODE_BAR = 1;
    private static final int MODE_PLUS = 2;
    private static final int MODE_TILE = 3;
    private static final int MODE_OUTSIDE = 4;

    // ==================== 二阶弹簧物理 ====================
    private static final class Spring {
        double x;
        double v;
        double target;
        double k;
        double c;

        Spring(double x, double k, double c) {
            this.x = x;
            this.target = x;
            this.k = k;
            this.c = c;
        }

        void step(double dt) {
            double a = -k * (x - target) - c * v;
            v += a * dt;
            x += v * dt;
        }

        boolean isSettled() {
            return Math.abs(x - target) < 0.0005 && Math.abs(v) < 0.0005;
        }

        void snap() {
            x = target;
            v = 0.0;
        }
    }

    private final Spring sel = new Spring(0.0, 230.0, 22.0);
    private final Spring lift = new Spring(0.0, 340.0, 27.0);
    private final Spring open = new Spring(0.0, 150.0, 15.0);
    private final Spring plusPress = new Spring(0.0, 520.0, 30.0);
    private final Spring[] tilePress = new Spring[MAX_TILES];

    private int currentIndex = 0;
    private int pendingTarget = -1;
    private int lastHapticTab = 0;
    private boolean isOpen = false;

    // 触摸状态
    private int touchMode = MODE_NONE;
    private int pressedTile = -1;
    private boolean pointerDown = false;
    private boolean dragging = false;
    private float downX = 0f;
    private float dragTotalMove = 0f;

    // 布局（相对于 View / renderHost 的像素坐标，两者均为 MATCH_PARENT 重合）
    private final float density;
    private float viewW = 0f;
    private float viewH = 0f;
    private float barX = 0f;
    private float barY = 0f;
    private float barW = 0f;
    private float barH = 0f;
    private float plusCx = 0f;
    private float plusCy = 0f;
    private float plusR = 0f;
    private float panelH = 0f;

    // 回调与外部宿主
    private OnTabSelectedListener listener;
    private OnProgressListener progressListener;
    private OnActionListener actionListener;
    private View renderHost;
    private int[] tabIconResIds;
    private int[] actionIconResIds;
    private String[] actionLabels;
    private int[] actionColors;
    private int tileCount = 0;

    // API 33+ AGSL 着色器与纹理
    private Object runtimeShader;
    private Bitmap tabTexBmp;
    private BitmapShader tabTexShader;
    private Bitmap tileTexBmp;
    private BitmapShader tileTexShader;

    // Choreographer 帧循环
    private boolean animating = false;
    private long lastFrameNanos = 0L;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!animating) return;
            if (lastFrameNanos == 0L) {
                lastFrameNanos = frameTimeNanos;
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            double dt = (frameTimeNanos - lastFrameNanos) * 1e-9;
            lastFrameNanos = frameTimeNanos;
            if (dt > 0.0) {
                if (dt > 0.05) dt = 0.05;
                int steps = Math.max(1, (int) Math.ceil(dt * 240.0));
                double h = dt / steps;
                for (int i = 0; i < steps; i++) {
                    sel.step(h);
                    lift.step(h);
                    open.step(h);
                    plusPress.step(h);
                    for (int t = 0; t < MAX_TILES; t++) {
                        tilePress[t].step(h);
                    }
                }
            }

            boolean settled = !pointerDown && sel.isSettled() && lift.isSettled()
                    && open.isSettled() && plusPress.isSettled();
            if (settled) {
                for (int t = 0; t < MAX_TILES; t++) {
                    if (!tilePress[t].isSettled()) {
                        settled = false;
                        break;
                    }
                }
            }

            if (settled) {
                sel.snap();
                lift.snap();
                open.snap();
                plusPress.snap();
                for (int t = 0; t < MAX_TILES; t++) tilePress[t].snap();
                animating = false;
                lastFrameNanos = 0L;
                updateVisual();
                return;
            }

            updateVisual();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    // API < 33 降级画笔
    private final Paint fallbackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();

    // ==================== AGSL 着色器（1:1 移植自 Metal） ====================
    private static final String LIQUID_GLASS_AGSL =
            "uniform shader content;\n" +
            "uniform shader uTabTex;\n" +
            "uniform shader uTileTex;\n" +
            "uniform float4 uBar;\n" +       // minX, minY, w, h (px)
            "uniform float4 uPanel;\n" +     // cx, cy, hw, hh (px, 动态形变玻璃板)
            "uniform float4 uPanelP;\n" +    // rad, o, oc, tabA
            "uniform float4 uPlus;\n" +      // cx, cy, r, rot
            "uniform float4 uLens;\n" +      // cx, cy, hw, hh (px)
            "uniform float4 uLensP;\n" +     // la, mag, rest, selX
            "uniform float4 uPfull;\n" +     // minX, minY, w, h (完整展开抽屉矩形)
            "uniform float4 uTileG;\n" +     // padX, colW, topPad, rowH
            "uniform float4 uMisc;\n" +      // density, tabScale, plusPress, tabPadPx
            "uniform float4 uTp0;\n" +       // tilePress[0..3]
            "uniform float4 uTp1;\n" +       // tilePress[4..7]
            "uniform float uTileCount;\n" +
            "\n" +
            "float sdRR(float2 p, float2 c, float2 hs, float r) {\n" +
            "    r = min(r, min(hs.x, hs.y));\n" +
            "    float2 q = abs(p - c) - hs + r;\n" +
            "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "float sdGlass(float2 p) {\n" +
            "    float a = sdRR(p, uPanel.xy, uPanel.zw, uPanelP.x);\n" +
            "    float b = length(p - uPlus.xy) - uPlus.z;\n" +
            "    return min(a, b);\n" +
            "}\n" +
            "\n" +
            "float sdPlus(float2 q, float arm, float thick) {\n" +
            "    float2 qa = abs(q);\n" +
            "    float d1 = length(float2(max(qa.x - arm, 0.0), qa.y)) - thick;\n" +
            "    float d2 = length(float2(qa.x, max(qa.y - arm, 0.0))) - thick;\n" +
            "    return min(d1, d2);\n" +
            "}\n" +
            "\n" +
            "float aa(float d) {\n" +
            "    return clamp(0.5 - d, 0.0, 1.0);\n" +
            "}\n" +
            "\n" +
            "float3 feedBlur9(float2 p, float r) {\n" +
            "    float k1 = r * 0.78;\n" +
            "    float k2 = r * 1.48;\n" +
            "    float3 c = float3(content.eval(p).rgb) * 0.24;\n" +
            "    c += float3(content.eval(p + float2( k1,  k1 * 0.42)).rgb) * 0.11;\n" +
            "    c += float3(content.eval(p + float2(-k1 * 0.42,  k1)).rgb) * 0.11;\n" +
            "    c += float3(content.eval(p + float2(-k1, -k1 * 0.42)).rgb) * 0.11;\n" +
            "    c += float3(content.eval(p + float2( k1 * 0.42, -k1)).rgb) * 0.11;\n" +
            "    c += float3(content.eval(p + float2( k2 * 0.70, -k2 * 0.70)).rgb) * 0.08;\n" +
            "    c += float3(content.eval(p + float2(-k2 * 0.70, -k2 * 0.70)).rgb) * 0.08;\n" +
            "    c += float3(content.eval(p + float2(-k2 * 0.70,  k2 * 0.70)).rgb) * 0.08;\n" +
            "    c += float3(content.eval(p + float2( k2 * 0.70,  k2 * 0.70)).rgb) * 0.08;\n" +
            "    return c;\n" +
            "}\n" +
            "\n" +
            "float3 feedBlur5(float2 p, float r) {\n" +
            "    float k = r * 0.85;\n" +
            "    float3 c = float3(content.eval(p).rgb) * 0.28;\n" +
            "    c += float3(content.eval(p + float2( k,  k * 0.45)).rgb) * 0.18;\n" +
            "    c += float3(content.eval(p + float2(-k * 0.45,  k)).rgb) * 0.18;\n" +
            "    c += float3(content.eval(p + float2(-k, -k * 0.45)).rgb) * 0.18;\n" +
            "    c += float3(content.eval(p + float2( k * 0.45, -k)).rgb) * 0.18;\n" +
            "    return c;\n" +
            "}\n" +
            "\n" +
            "float getTilePress(int idx) {\n" +
            "    if (idx == 0) return uTp0.x;\n" +
            "    if (idx == 1) return uTp0.y;\n" +
            "    if (idx == 2) return uTp0.z;\n" +
            "    if (idx == 3) return uTp0.w;\n" +
            "    if (idx == 4) return uTp1.x;\n" +
            "    if (idx == 5) return uTp1.y;\n" +
            "    if (idx == 6) return uTp1.z;\n" +
            "    return uTp1.w;\n" +
            "}\n" +
            "\n" +
            "float3 layer1(float2 p, bool chroma) {\n" +
            "    float s = uMisc.x;\n" +
            "    float oc = uPanelP.z;\n" +
            "    float d = sdGlass(p);\n" +
            "    float3 outc = float3(0.0);\n" +
            "    if (d > -1.0) {\n" +
            "        outc = float3(content.eval(p).rgb);\n" +
            "        float ds = sdGlass(p - float2(0.0, 8.0 * s));\n" +
            "        float sh = 1.0 - smoothstep(-8.0 * s, 24.0 * s, ds);\n" +
            "        outc *= 1.0 - (0.24 + 0.08 * oc) * sh * sh;\n" +
            "        outc *= 1.0 - 0.11 * (1.0 - smoothstep(0.0, 2.5 * s, d));\n" +
            "    }\n" +
            "    if (d >= 1.0) return outc;\n" +
            "\n" +
            "    float2 e = float2(0.75 * s, 0.0);\n" +
            "    float2 n = float2(\n" +
            "        sdGlass(p + e.xy) - sdGlass(p - e.xy),\n" +
            "        sdGlass(p + e.yx) - sdGlass(p - e.yx));\n" +
            "    float nl = length(n);\n" +
            "    n = nl > 1e-4 ? n / nl : float2(0.0, -1.0);\n" +
            "\n" +
            "    float bev = 17.0 * s;\n" +
            "    float x = 1.0 - clamp(-d / bev, 0.0, 1.0);\n" +
            "    float f = x * x;\n" +
            "    float K = 17.0 * s;\n" +
            "    float r = (1.65 + 2.4 * oc) * s;\n" +
            "    float3 g;\n" +
            "    if (chroma) {\n" +
            "        g.r = feedBlur9(p - n * f * K * 0.82, r).r;\n" +
            "        g.g = feedBlur9(p - n * f * K, r).g;\n" +
            "        g.b = feedBlur9(p - n * f * K * 1.18, r).b;\n" +
            "    } else {\n" +
            "        g = feedBlur5(p - n * f * K, r);\n" +
            "    }\n" +
            "    // 玻璃体通透微白雾\n" +
            "    g = mix(g, float3(1.0), 0.15 + 0.22 * oc);\n" +
            "    // 厚度光影：顶部聚光 + 底部焦散暗边\n" +
            "    g += 0.16 * x * x * clamp(-n.y, 0.0, 1.0);\n" +
            "    g *= 1.0 - 0.14 * x * x * x * clamp(n.y, 0.0, 1.0);\n" +
            "    // 左上斜向镜面高光边\n" +
            "    float rim = smoothstep(-1.7 * s, -0.3 * s, d);\n" +
            "    float spec = pow(abs(dot(n, normalize(float2(-0.55, -0.83)))), 2.5);\n" +
            "    g += rim * (0.20 + 0.75 * spec);\n" +
            "    float rim2 = smoothstep(-4.5 * s, -1.2 * s, d) * (1.0 - rim);\n" +
            "    g += rim2 * 0.10 * spec;\n" +
            "    g = clamp(g, 0.0, 1.0);\n" +
            "\n" +
            "    float tabA = uPanelP.w;\n" +
            "\n" +
            "    // 静止态选中胶囊\n" +
            "    float rest = uLensP.z * tabA;\n" +
            "    if (rest > 0.01) {\n" +
            "        float dp = sdRR(p, uLens.xy, uLens.zw, 9999.0);\n" +
            "        float a = aa(dp) * rest;\n" +
            "        g = mix(g, float3(0.07, 0.08, 0.11), 0.04 * a);\n" +
            "        g = mix(g, float3(1.0, 0.94, 0.96), 0.40 * a);\n" +
            "        g += smoothstep(-1.3 * s, -0.2 * s, dp) * a * 0.25;\n" +
            "        g = min(g, float3(1.0));\n" +
            "    }\n" +
            "\n" +
            "    // Tab 图标\n" +
            "    if (tabA > 0.01) {\n" +
            "        float tabPad = uMisc.w;\n" +
            "        float tabW = (uBar.z - 2.0 * tabPad) / 3.0;\n" +
            "        float idx = clamp(floor((p.x - uBar.x - tabPad) / tabW), 0.0, 2.0);\n" +
            "        float2 ci = float2(uBar.x + tabPad + tabW * (idx + 0.5), uBar.y + uBar.w * 0.5);\n" +
            "        float near = clamp(1.0 - abs(uLensP.w - idx), 0.0, 1.0);\n" +
            "        float k = uMisc.y * (1.0 + 0.08 * near);\n" +
            "        float2 q = ci + (p - ci) / k;\n" +
            "        float2 loc = q - uBar.xy;\n" +
            "        if (abs(q.x - ci.x) < tabW * 0.49 && loc.y > 0.0 && loc.y < uBar.w) {\n" +
            "            float ia = float(uTabTex.eval(loc).a);\n" +
            "            if (ia > 0.004) {\n" +
            "                float3 idleCol = float3(0.36, 0.34, 0.40);\n" +
            "                float3 activeCol = float3(0.88, 0.34, 0.49);\n" +
            "                float3 ink = mix(idleCol, activeCol, near);\n" +
            "                g = mix(g, ink, ia * tabA * (0.78 + 0.22 * near));\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    // 4 列网格抽屉操作（无白底卡片，图标+标签直接浮于液态玻璃，支持错峰弹出与按压缩放）\n" +
            "    float o = uPanelP.y;\n" +
            "    if (o > 0.02) {\n" +
            "        float dpn = sdRR(p, uPanel.xy, uPanel.zw, uPanelP.x);\n" +
            "        float2 lp = p - uPfull.xy;\n" +
            "        float colf = floor((lp.x - uTileG.x) / uTileG.y);\n" +
            "        float rowf = floor((lp.y - uTileG.z + 3.0 * s) / uTileG.w);\n" +
            "        if (dpn < 0.0 && colf >= 0.0 && colf <= 3.0 && rowf >= 0.0 && rowf <= 1.0) {\n" +
            "            int idx = int(rowf) * 4 + int(colf);\n" +
            "            if (float(idx) < uTileCount) {\n" +
            "                float dl = ((1.0 - rowf) * 0.5 + (3.0 - colf) * 0.25) / 1.25;\n" +
            "                float local = clamp((o - dl * 0.32) / 0.68, 0.0, 1.25);\n" +
            "                float press = getTilePress(idx);\n" +
            "                float l1 = min(local, 1.0);\n" +
            "                float sc = (0.5 + 0.5 * local) * (1.0 - 0.12 * press);\n" +
            "                float2 c0 = uPfull.xy + float2(uTileG.x + uTileG.y * (colf + 0.5),\n" +
            "                                               uTileG.z + uTileG.w * rowf + 22.0 * s);\n" +
            "                float2 q = c0 + (p - c0 - float2(0.0, (1.0 - l1) * 14.0 * s)) / sc;\n" +
            "                float2 cmin = uPfull.xy + float2(uTileG.x + uTileG.y * colf,\n" +
            "                                                 uTileG.z + uTileG.w * rowf - 3.0 * s);\n" +
            "                if (q.x > cmin.x && q.x < cmin.x + uTileG.y && q.y > cmin.y && q.y < cmin.y + uTileG.w) {\n" +
            "                    float4 t = float4(uTileTex.eval(q - uPfull.xy));\n" +
            "                    float a = min(1.0, local * 1.25);\n" +
            "                    g = g * (1.0 - t.a * a) + t.rgb * a;\n" +
            "                }\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    // 右侧 + / x 解析 SDF 图标（旋转 135°，无限锐利）\n" +
            "    {\n" +
            "        float2 lp = p - uPlus.xy;\n" +
            "        float pp = uMisc.z;\n" +
            "        if (length(lp) < uPlus.z) {\n" +
            "            g = mix(g, float3(0.07, 0.08, 0.11), 0.08 * pp);\n" +
            "            float cr = cos(uPlus.w);\n" +
            "            float sr = sin(uPlus.w);\n" +
            "            float2 q = float2(lp.x * cr + lp.y * sr, -lp.x * sr + lp.y * cr) / (1.0 - 0.10 * pp);\n" +
            "            float dp = sdPlus(q, 7.6 * s, 1.25 * s);\n" +
            "            float pa = aa(dp);\n" +
            "            float3 plusCol = mix(float3(0.11, 0.11, 0.13), float3(0.88, 0.34, 0.49), oc);\n" +
            "            g = mix(g, plusCol, pa * 0.92);\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    return mix(outc, g, aa(d));\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 p) {\n" +
            "    float s = uMisc.x;\n" +
            "    float minX = uBar.x - 52.0 * s;\n" +
            "    float maxX = uPlus.x + uPlus.z + 36.0 * s;\n" +
            "    float minY = min(uBar.y, uPanel.y - uPanel.w) - 40.0 * s;\n" +
            "    float maxY = uBar.y + uBar.w + 44.0 * s;\n" +
            "    if (p.x < minX || p.x > maxX || p.y < minY || p.y > maxY) {\n" +
            "        return content.eval(p);\n" +
            "    }\n" +
            "\n" +
            "    float3 sc = layer1(p, true);\n" +
            "\n" +
            "    // 抬起的放大镜胶囊（lifted magnifier lens）\n" +
            "    float la = clamp(uLensP.x, 0.0, 1.0);\n" +
            "    if (la > 0.005) {\n" +
            "        float dl = sdRR(p, uLens.xy, uLens.zw, 9999.0);\n" +
            "        float dls = sdRR(p - float2(0.0, 7.0 * s), uLens.xy, uLens.zw, 9999.0);\n" +
            "        float sh = 1.0 - smoothstep(-9.0 * s, 17.0 * s, dls);\n" +
            "        float3 base = sc * (1.0 - 0.30 * la * sh * sh);\n" +
            "        if (dl < 1.0) {\n" +
            "            float2 e = float2(0.75 * s, 0.0);\n" +
            "            float2 n = float2(\n" +
            "                sdRR(p + e.xy, uLens.xy, uLens.zw, 9999.0) - sdRR(p - e.xy, uLens.xy, uLens.zw, 9999.0),\n" +
            "                sdRR(p + e.yx, uLens.xy, uLens.zw, 9999.0) - sdRR(p - e.yx, uLens.xy, uLens.zw, 9999.0));\n" +
            "            float nl = length(n);\n" +
            "            n = nl > 1e-4 ? n / nl : float2(0.0, -1.0);\n" +
            "            float bev = uLens.w * 0.80;\n" +
            "            float x = 1.0 - clamp(-dl / bev, 0.0, 1.0);\n" +
            "            float f = x * x * x;\n" +
            "            float K = uLens.w * 0.80 * la;\n" +
            "            float2 q0 = uLens.xy + (p - uLens.xy) / uLensP.y;\n" +
            "            float3 g;\n" +
            "            g.r = layer1(q0 - n * f * K * 0.76, false).r;\n" +
            "            g.g = layer1(q0 - n * f * K, false).g;\n" +
            "            g.b = layer1(q0 - n * f * K * 1.24, false).b;\n" +
            "            g = mix(g, float3(1.0), 0.04);\n" +
            "            g += 0.20 * x * x * clamp(-n.y, 0.0, 1.0);\n" +
            "            g *= 1.0 - 0.20 * x * x * x * clamp(n.y, 0.0, 1.0);\n" +
            "            float rim = smoothstep(-1.9 * s, -0.35 * s, dl);\n" +
            "            float spec = pow(abs(dot(n, normalize(float2(-0.55, -0.83)))), 2.0);\n" +
            "            g += rim * (0.26 + 0.74 * spec);\n" +
            "            float rim2 = smoothstep(-6.0 * s, -1.6 * s, dl) * (1.0 - rim);\n" +
            "            g += rim2 * 0.16 * spec;\n" +
            "            g = clamp(g, 0.0, 1.0);\n" +
            "            sc = mix(base, mix(sc, g, la), aa(dl));\n" +
            "        } else {\n" +
            "            sc = base;\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    return half4(half3(sc), 1.0);\n" +
            "}\n";

    public GlassNavView(Context c) {
        super(c);
        density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < MAX_TILES; i++) {
            tilePress[i] = new Spring(0.0, 420.0, 30.0);
        }
        setWillNotDraw(Build.VERSION.SDK_INT >= 33);
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                runtimeShader = new RuntimeShader(LIQUID_GLASS_AGSL);
            } catch (Throwable ignored) {
                runtimeShader = null;
                setWillNotDraw(false);
            }
        }
    }

    public void attachRenderHost(View host) {
        this.renderHost = host;
        updateVisual();
    }

    public void setTabIcons(int[] resIds) {
        this.tabIconResIds = resIds;
        rebuildTabTexture();
        updateVisual();
    }

    public void setDrawerActions(int[] iconResIds, String[] labels, int[] colors, OnActionListener l) {
        this.actionIconResIds = iconResIds;
        this.actionLabels = labels;
        this.actionColors = colors;
        this.actionListener = l;
        this.tileCount = (labels != null) ? Math.min(MAX_TILES, labels.length) : 0;
        rebuildTileTexture();
        updateVisual();
    }

    public void setOnTabSelectedListener(OnTabSelectedListener l) {
        this.listener = l;
    }

    public void setOnProgressListener(OnProgressListener l) {
        this.progressListener = l;
    }

    public boolean isDrawerOpen() {
        return isOpen;
    }

    public void closeDrawer() {
        if (isOpen) {
            setOpen(false);
        }
    }

    private void setOpen(boolean o) {
        isOpen = o;
        open.target = o ? 1.0 : 0.0;
        open.c = o ? 14.5 : 19.0;
        ensureLoop();
    }

    private float dp(float v) {
        return v * density;
    }

    private static double clamp01(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }

    private static double smooth(double v) {
        double t = clamp01(v);
        return t * t * (3.0 - 2.0 * t);
    }

    private float tabWidth() {
        float inner = barW - dp(TAB_PAD_DP) * 2f;
        return inner > 0f ? inner / TAB_COUNT : 0f;
    }

    private double tabIndexFromX(float x) {
        float tw = tabWidth();
        if (tw <= 0f) return 0.0;
        return (x - barX - dp(TAB_PAD_DP)) / tw - 0.5;
    }

    private float tileCenterX(int idx) {
        int col = idx % GRID_COLS;
        float padX = dp(TILE_PAD_X_DP);
        float colW = (barW - padX * 2f) / GRID_COLS;
        return barX + padX + colW * (col + 0.5f);
    }

    private float tileCenterY(int idx) {
        int row = idx / GRID_COLS;
        float pTop = barY + barH - panelH;
        return pTop + dp(PANEL_TOP_PAD_DP) + dp(ROW_H_DP) * row + dp(22f);
    }

    // ==================== 布局与纹理 ====================

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        float w = right - left;
        float h = bottom - top;
        boolean sizeChanged = (w != viewW || h != viewH);
        viewW = w;
        viewH = h;

        if (w > 0f && h > 0f) {
            float mH = dp(MARGIN_H_DP);
            float mB = dp(MARGIN_BOTTOM_DP);
            float bh = dp(BAR_H_DP);
            float gap = dp(GAP_DP);
            float maxTotalW = dp(342f);
            float totalW = Math.min(w - mH * 2f, maxTotalW);
            float startX = (w - totalW) * 0.5f;

            plusR = bh * 0.5f;
            plusCx = startX + totalW - plusR;
            plusCy = h - mB - plusR;

            barX = startX;
            barY = h - mB - bh;
            barW = Math.max(dp(180f), totalW - bh - gap);
            barH = bh;
            panelH = dp(PANEL_H_DP);

            if (sizeChanged) {
                rebuildTabTexture();
                rebuildTileTexture();
            }
            updateVisual();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (barW > 0f && barH > 0f) {
            if (tabTexBmp == null || tabTexBmp.isRecycled()) rebuildTabTexture();
            if (tileTexBmp == null || tileTexBmp.isRecycled()) rebuildTileTexture();
            updateVisual();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopLoop();
        if (Build.VERSION.SDK_INT >= 33 && renderHost != null) {
            renderHost.setRenderEffect(null);
        }
        if (tabTexBmp != null && !tabTexBmp.isRecycled()) {
            tabTexBmp.recycle();
            tabTexBmp = null;
            tabTexShader = null;
        }
        if (tileTexBmp != null && !tileTexBmp.isRecycled()) {
            tileTexBmp.recycle();
            tileTexBmp = null;
            tileTexShader = null;
        }
    }

    private void rebuildTabTexture() {
        if (barW <= 0f || barH <= 0f || tabIconResIds == null || tabIconResIds.length < TAB_COUNT) return;
        int pw = Math.max(1, Math.round(barW));
        int ph = Math.max(1, Math.round(barH));
        if (tabTexBmp != null && !tabTexBmp.isRecycled()) tabTexBmp.recycle();

        tabTexBmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tabTexBmp);
        c.drawColor(0, PorterDuff.Mode.CLEAR);

        float pad = dp(TAB_PAD_DP);
        float tw = (barW - pad * 2f) / TAB_COUNT;
        int iconPx = Math.round(dp(ICON_SIZE_DP));
        int half = iconPx / 2;
        int cy = Math.round(barH * 0.5f);

        for (int i = 0; i < TAB_COUNT; i++) {
            Drawable d = getContext().getDrawable(tabIconResIds[i]);
            if (d == null) continue;
            d = d.mutate();
            d.setTint(0xFFFFFFFF);
            int cx = Math.round(pad + tw * (i + 0.5f));
            d.setBounds(cx - half, cy - half, cx + half, cy + half);
            d.draw(c);
        }
        tabTexShader = new BitmapShader(tabTexBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    private void rebuildTileTexture() {
        if (barW <= 0f || panelH <= 0f) return;
        int pw = Math.max(1, Math.round(barW));
        int ph = Math.max(1, Math.round(panelH));
        if (tileTexBmp != null && !tileTexBmp.isRecycled()) tileTexBmp.recycle();

        tileTexBmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(tileTexBmp);
        c.drawColor(0, PorterDuff.Mode.CLEAR);

        float padX = dp(TILE_PAD_X_DP);
        float colW = (barW - padX * 2f) / GRID_COLS;
        float topPad = dp(PANEL_TOP_PAD_DP);
        float rowH = dp(ROW_H_DP);

        Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
        textP.setTextSize(dp(10.5f));
        textP.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        textP.setTextAlign(Paint.Align.CENTER);

        int iconPx = Math.round(dp(23f));
        int iconHalf = iconPx / 2;

        for (int i = 0; i < tileCount; i++) {
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            float cx = padX + colW * (col + 0.5f);
            float cy = topPad + rowH * row + dp(18f);

            int tintColor = (actionColors != null && i < actionColors.length)
                    ? actionColors[i] : 0xFF1C1C1E;

            // 纯净图标（无白底卡片，直接悬浮于液态玻璃）
            if (actionIconResIds != null && i < actionIconResIds.length) {
                Drawable d = getContext().getDrawable(actionIconResIds[i]);
                if (d != null) {
                    d = d.mutate();
                    d.setTint(tintColor);
                    int icx = Math.round(cx);
                    int icy = Math.round(cy);
                    d.setBounds(icx - iconHalf, icy - iconHalf, icx + iconHalf, icy + iconHalf);
                    d.draw(c);
                }
            }

            // 下方小字标签
            if (actionLabels != null && i < actionLabels.length) {
                textP.setColor(tintColor);
                c.drawText(actionLabels[i], cx, cy + dp(25f), textP);
            }
        }

        tileTexShader = new BitmapShader(tileTexBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    // ==================== 对外状态同步 ====================

    public void setCurrentIndex(int index, boolean animate) {
        if (index < 0 || index >= TAB_COUNT) return;
        currentIndex = index;
        pendingTarget = -1;
        sel.k = 230.0;
        sel.c = 22.0;
        sel.target = index;
        if (!animate) {
            sel.snap();
            updateVisual();
        } else {
            ensureLoop();
        }
    }

    public void setScrollOffset(float offset) {
        if (pointerDown || dragging) return;
        if (pendingTarget >= 0) {
            if (Math.abs(offset - pendingTarget) >= 0.02f) return;
            pendingTarget = -1;
        }
        if (offset < 0f) offset = 0f;
        if (offset > TAB_COUNT - 1) offset = TAB_COUNT - 1;
        currentIndex = Math.round(offset);
        sel.k = 280.0;
        sel.c = 28.0;
        sel.target = offset;
        ensureLoop();
    }

    public float getScrollOffset() {
        return (float) sel.x;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    // ==================== 帧循环与 RenderEffect 更新 ====================

    private void ensureLoop() {
        if (animating) return;
        animating = true;
        lastFrameNanos = 0L;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void stopLoop() {
        if (!animating) return;
        animating = false;
        lastFrameNanos = 0L;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    private void updateVisual() {
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null && renderHost != null
                && tabTexShader != null && tileTexShader != null && barW > 0f && barH > 0f) {
            applyRenderEffect();
        } else if (!willNotDraw()) {
            invalidate();
        }
    }

    private void applyRenderEffect() {
        if (Build.VERSION.SDK_INT < 33) return;
        RuntimeShader rs = (RuntimeShader) runtimeShader;
        float s = density;
        float pad = dp(TAB_PAD_DP);
        float tw = (barW - pad * 2f) / TAB_COUNT;

        double o = open.x;
        double oc = clamp01(o);
        float lf = (float) Math.max(0.0, Math.min(1.15, lift.x));
        float tabA = (float) (1.0 - smooth(o * 2.6));

        // 动态玻璃板（bar <-> drawer 弹性形变）
        float hgt = Math.max(barH * 0.86f, barH + (panelH - barH) * (float) o);
        float squash = (float) Math.min(0.0, o) * 10f * s;
        float grow = lf * 1.6f * s;
        float wob = (float) Math.max(-1.5, Math.min(1.5, open.v / 9.0)) * 2.2f * s;

        float pLeft = barX - grow + squash - wob;
        float pRight = barX + barW + grow - squash + wob;
        float pTop = (barY + barH - hgt) - grow * 0.6f;
        float pBottom = (barY + barH) + grow * 0.6f;
        float panelCx = (pLeft + pRight) * 0.5f;
        float panelCy = (pTop + pBottom) * 0.5f;
        float panelHw = (pRight - pLeft) * 0.5f;
        float panelHh = (pBottom - pTop) * 0.5f;
        float panelRad = Math.min(panelHh, barH * 0.5f + (31f * s - barH * 0.5f) * (float) smooth(oc * 1.8));

        // 透镜 / 选中胶囊（静止态为贴合 Tab 的胶囊，抬起态收敛为饱满圆润的水滴放大镜）
        double vel = sel.v;
        float stretch = 1f + (float) Math.min(0.45, Math.abs(vel) * 0.055);
        float squashY = 1f - (float) Math.min(0.14, Math.abs(vel) * 0.014);
        float restW = Math.min(tw - 6f * s, 74f * s);
        float restH = barH - 10f * s;
        float liftedH = restH * 1.52f;
        float liftedW = liftedH * 1.05f;
        float pw = (restW + (liftedW - restW) * lf) * stretch;
        float ph = (restH + (liftedH - restH) * lf) * squashY;
        float lead = (float) Math.max(-1.0, Math.min(1.0, vel * 0.02)) * 3f * s;
        float lensCx = barX + pad + tw * ((float) sel.x + 0.5f) + lead;
        float lensCy = barY + barH * 0.5f - lf * 1.5f * s;

        float mag = 1f + 0.30f * lf;
        float rest = Math.max(0f, 1f - lf);

        // 右侧 "+" 圆形按钮
        float pp = (float) plusPress.x;
        float pr = plusR * (1f - 0.11f * pp)
                * (1f + (float) Math.max(-0.6, Math.min(0.6, open.v / 12.0)) * 0.05f);
        float rot = (float) (Math.PI * 0.75 * o);

        float tilePadX = dp(TILE_PAD_X_DP);
        float colW = (barW - tilePadX * 2f) / GRID_COLS;

        rs.setInputShader("uTabTex", tabTexShader);
        rs.setInputShader("uTileTex", tileTexShader);
        rs.setFloatUniform("uBar", barX, barY, barW, barH);
        rs.setFloatUniform("uPanel", panelCx, panelCy, panelHw, panelHh);
        rs.setFloatUniform("uPanelP", panelRad, (float) o, (float) oc, tabA);
        rs.setFloatUniform("uPlus", plusCx, plusCy, pr, rot);
        rs.setFloatUniform("uLens", lensCx, lensCy, pw * 0.5f, ph * 0.5f);
        rs.setFloatUniform("uLensP", lf, mag, rest, (float) sel.x);
        rs.setFloatUniform("uPfull", barX, barY + barH - panelH, barW, panelH);
        rs.setFloatUniform("uTileG", tilePadX, colW, dp(PANEL_TOP_PAD_DP), dp(ROW_H_DP));
        rs.setFloatUniform("uMisc", s, 1f - 0.18f * (float) oc, pp, pad);
        rs.setFloatUniform("uTp0", (float) tilePress[0].x, (float) tilePress[1].x,
                (float) tilePress[2].x, (float) tilePress[3].x);
        rs.setFloatUniform("uTp1", (float) tilePress[4].x, (float) tilePress[5].x,
                (float) tilePress[6].x, (float) tilePress[7].x);
        rs.setFloatUniform("uTileCount", (float) tileCount);

        renderHost.setRenderEffect(RenderEffect.createRuntimeShaderEffect(rs, "content"));
    }

    // ==================== 触摸交互 ====================

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (barW <= 0f) return false;
        float x = ev.getX();
        float y = ev.getY();

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                // 1) 右侧 "+" / "×" 圆形按钮
                float dx = x - plusCx;
                float dy = y - plusCy;
                float hitR = plusR + dp(10f);
                if (dx * dx + dy * dy <= hitR * hitR) {
                    pointerDown = true;
                    touchMode = MODE_PLUS;
                    plusPress.target = 1.0;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    ensureLoop();
                    return true;
                }

                // 2) 抽屉已展开：命中网格图标或点外部收起
                if (isOpen) {
                    float pTop = barY + barH - panelH;
                    if (x >= barX && x <= barX + barW && y >= pTop && y <= barY + barH) {
                        int best = -1;
                        float bestDist = dp(32f);
                        for (int i = 0; i < tileCount; i++) {
                            float cx = tileCenterX(i);
                            float cy = tileCenterY(i);
                            float dist = (float) Math.hypot(x - cx, y - cy);
                            if (dist < bestDist) {
                                bestDist = dist;
                                best = i;
                            }
                        }
                        pointerDown = true;
                        if (best >= 0) {
                            touchMode = MODE_TILE;
                            pressedTile = best;
                            tilePress[best].target = 1.0;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            ensureLoop();
                        } else {
                            touchMode = MODE_NONE;
                        }
                        return true;
                    } else {
                        pointerDown = true;
                        touchMode = MODE_OUTSIDE;
                        return true;
                    }
                }

                // 3) 底栏 3 Tab（含轻度容错热区）
                if (x >= barX - dp(8f) && x <= barX + barW + dp(8f)
                        && y >= barY - dp(10f) && y <= barY + barH + dp(10f)) {
                    pointerDown = true;
                    touchMode = MODE_BAR;
                    dragging = false;
                    pendingTarget = -1;
                    downX = x;
                    dragTotalMove = 0f;

                    double target = Math.max(0.0, Math.min(TAB_COUNT - 1.0, tabIndexFromX(x)));
                    lift.target = 1.0;
                    sel.k = 420.0;
                    sel.c = 30.0;
                    sel.target = target;
                    lastHapticTab = (int) Math.round(target);
                    ensureLoop();
                    return true;
                }

                return false;
            }

            case MotionEvent.ACTION_MOVE: {
                if (!pointerDown) return false;
                if (touchMode == MODE_BAR) {
                    float total = Math.abs(x - downX);
                    if (total > dragTotalMove) dragTotalMove = total;
                    if (total > dp(4f)) dragging = true;

                    double target = Math.max(-0.15, Math.min(TAB_COUNT - 1.0 + 0.15, tabIndexFromX(x)));
                    sel.target = target;

                    int clampedTab = Math.max(0, Math.min(TAB_COUNT - 1, (int) Math.round(target)));
                    if (clampedTab != lastHapticTab) {
                        lastHapticTab = clampedTab;
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                    ensureLoop();
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!pointerDown) return false;
                boolean cancelled = (ev.getActionMasked() == MotionEvent.ACTION_CANCEL);
                pointerDown = false;
                int mode = touchMode;
                touchMode = MODE_NONE;

                switch (mode) {
                    case MODE_BAR: {
                        boolean wasDrag = dragging && dragTotalMove >= dp(6f);
                        dragging = false;
                        int nearest = Math.max(0, Math.min(TAB_COUNT - 1, (int) Math.round(sel.target)));
                        currentIndex = nearest;
                        pendingTarget = nearest;

                        lift.target = 0.0;
                        sel.k = 230.0;
                        sel.c = 22.0;
                        sel.target = nearest;
                        ensureLoop();

                        if (!cancelled && listener != null) {
                            final int targetIdx = nearest;
                            final boolean fromDrag = wasDrag;
                            post(new Runnable() {
                                public void run() {
                                    if (listener != null) listener.onTabSelected(targetIdx, fromDrag);
                                }
                            });
                        }
                        break;
                    }
                    case MODE_PLUS: {
                        plusPress.target = 0.0;
                        if (!cancelled) {
                            setOpen(!isOpen);
                        } else {
                            ensureLoop();
                        }
                        break;
                    }
                    case MODE_TILE: {
                        final int actionIdx = pressedTile;
                        pressedTile = -1;
                        if (actionIdx >= 0 && actionIdx < MAX_TILES) {
                            tilePress[actionIdx].target = 0.0;
                        }
                        setOpen(false);
                        if (!cancelled && actionIdx >= 0 && actionListener != null) {
                            post(new Runnable() {
                                public void run() {
                                    if (actionListener != null) actionListener.onActionClick(actionIdx);
                                }
                            });
                        }
                        break;
                    }
                    case MODE_OUTSIDE: {
                        if (!cancelled) {
                            setOpen(false);
                        }
                        break;
                    }
                }
                return true;
            }
        }
        return false;
    }

    // ==================== API < 33 轻量降级绘制 ====================

    @Override
    protected void onDraw(Canvas canvas) {
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) return;
        if (barW <= 0f || barH <= 0f) return;

        double o = open.x;
        double oc = clamp01(o);
        float hgt = Math.max(barH * 0.86f, barH + (panelH - barH) * (float) o);
        float pTop = barY + barH - hgt;
        float rad = Math.min(hgt * 0.5f, barH * 0.5f + (dp(31f) - barH * 0.5f) * (float) smooth(oc * 1.8));

        fallbackPaint.setStyle(Paint.Style.FILL);
        fallbackPaint.setShader(new LinearGradient(
                barX, pTop, barX + barW, barY + barH,
                new int[]{0xECFFFFFF, 0xD4F6F4F8, 0xE6FFFFFF},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        tmpRect.set(barX, pTop, barX + barW, barY + barH);
        canvas.drawRoundRect(tmpRect, rad, rad, fallbackPaint);
        fallbackPaint.setShader(null);

        fallbackPaint.setColor(0xE8FFFFFF);
        canvas.drawCircle(plusCx, plusCy, plusR, fallbackPaint);
        canvas.save();
        canvas.rotate((float) (135.0 * o), plusCx, plusCy);
        fallbackPaint.setColor(oc > 0.5 ? 0xFFE0567C : 0xFF1C1C1E);
        fallbackPaint.setStrokeWidth(dp(2.4f));
        fallbackPaint.setStrokeCap(Paint.Cap.ROUND);
        float arm = dp(7.6f);
        canvas.drawLine(plusCx - arm, plusCy, plusCx + arm, plusCy, fallbackPaint);
        canvas.drawLine(plusCx, plusCy - arm, plusCx, plusCy + arm, fallbackPaint);
        canvas.restore();

        if (oc < 0.5) {
            float pad = dp(TAB_PAD_DP);
            float tw = (barW - pad * 2f) / TAB_COUNT;
            float cx = barX + pad + tw * ((float) sel.x + 0.5f);
            float pw = tw - dp(4f);
            float ph = barH - dp(10f);
            fallbackPaint.setColor(0x66FFE8EF);
            tmpRect.set(cx - pw * 0.5f, barY + barH * 0.5f - ph * 0.5f,
                    cx + pw * 0.5f, barY + barH * 0.5f + ph * 0.5f);
            canvas.drawRoundRect(tmpRect, ph * 0.5f, ph * 0.5f, fallbackPaint);

            if (tabIconResIds != null) {
                int iconPx = Math.round(dp(ICON_SIZE_DP));
                int half = iconPx / 2;
                int cy = Math.round(barY + barH * 0.5f);
                for (int i = 0; i < Math.min(TAB_COUNT, tabIconResIds.length); i++) {
                    Drawable d = getContext().getDrawable(tabIconResIds[i]);
                    if (d == null) continue;
                    d = d.mutate();
                    d.setTint(i == currentIndex ? 0xFFE0567C : 0xFF6B6675);
                    int icx = Math.round(barX + pad + tw * (i + 0.5f));
                    d.setBounds(icx - half, cy - half, icx + half, cy + half);
                    d.draw(canvas);
                }
            }
        } else if (tileTexBmp != null && !tileTexBmp.isRecycled()) {
            canvas.drawBitmap(tileTexBmp, barX, barY + barH - panelH, null);
        }
    }
}
