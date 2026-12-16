package com.starlight.cameratuner;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 传奇一瞬 (mode 256 / 0x100) 双摄虚化 (DUAL_BOKEH 0x9000) 完整适配：
 *
 * 1. 补齐 LegendBokehCapsInfo (l9.g.o() -> sh.a.i)：
 *    15 Pro HAL 原生提供人像 sh.a，但缺失 18PM 新增的传奇虚化列表 sh.a.i (ArrayList<sh.b>)。
 *    注入关闭(1000) / 35mm F2.0(7, 1.5x) / 75mm F1.4(3, 3.2x) 三项后，
 *    v2.x (ComponentRunningCvLens) / L4.n / t9.a 自动渲染原生 35mm & 75mm UI 面板，
 *    F.H() 随用户选择自动开关，k6.f.j0() 自动填充对应焦段与光圈的 BokehRequestInfo。
 *
 * 2. 补齐 15 Pro DUAL_BOKEH 会话参数 (T3.c.d / T3.c.B)：
 *    当且仅当 F.H() == true（选中 35mm/75mm 虚化档）时，补齐 PortraitModuleDevice 写入的
 *    BOKEH_ROLE=61 (ia.z0.G)、MULTI_BOKEH_MODE (ia.z0.H)、SESSIONKEY_BOKEH_CV_LENS (ia.z0.L)
 *    以及 extendedSceneMode=2 (T3.c.B)，避免 15 Pro HAL 落入 AlgoDual 错误分支导致 StreamOn 超时。
 *
 * config.conf 开关（默认关闭）：
 *   legend.bokeh.enable=1     一键开启完整传奇一瞬 35mm/75mm 虚化（推荐，含 caps 注入 + 动态 session 适配）
 *   legend.bokeh.caps=1       仅注入 sh.a.i (LegendBokehCapsInfo)
 *   legend.bokeh.session=1    在 T3.c.d 后补齐 BOKEH_ROLE=61 等会话参数
 *   legend.bokeh.fh=1         强制 F.H() -> true（仅调试用，开启 legend.bokeh.enable 时无需开启）
 *   legend.bokeh.fixreq=1     兜底修正 sh.c.b() 中非法默认值 (1.0, 0.0, 1000) -> (1.5, 2.0, 7)
 *   legend.bokeh.dump=1       打印 T3.c.d 会话参数与 sh.a.i 注入日志
 */
public final class LegendBokehFix {

    private static final String TAG = "CameraTuner[LegendBokeh] ";
    private static final String CONF_PATH = "/storage/emulated/0/CameraTuner/config.conf";

    private static boolean cfgCaps = false;
    private static boolean cfgFh = false;
    private static boolean cfgSession = false;
    private static boolean cfgFixReq = false;
    private static boolean cfgDump = false;
    private static final Set<Integer> sEnabledFocals = new LinkedHashSet<>(Arrays.asList(23, 35, 50, 75, 120));

    private static void parseLenses(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        LinkedHashSet<Integer> parsed = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            try {
                int f = Integer.parseInt(part.trim());
                if (f == 23 || f == 35 || f == 50 || f == 75 || f == 120) {
                    parsed.add(f);
                }
            } catch (Throwable ignored) {}
        }
        if (!parsed.isEmpty()) {
            sEnabledFocals.clear();
            sEnabledFocals.addAll(parsed);
        }
    }

    private static void log(String msg) {
        XposedBridge.log(TAG + msg);
    }

    private static void loadConf() {
        File f = new File(CONF_PATH);
        if (!f.exists()) return;
        Boolean capsForce = null;
        boolean legacyEnable = false;
        boolean pipelineOn = true; // 默认启用人像双摄管线
        Boolean explicitSession = null;
        Boolean explicitFixReq = null;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                boolean on = "1".equals(v) || "true".equalsIgnoreCase(v);
                switch (k) {
                    case "caps.force":
                        capsForce = on;
                        break;
                    case "legend.bokeh.enable":
                        legacyEnable = on;
                        break;
                    case "legend.bokeh.pipeline":
                        pipelineOn = on;
                        break;
                    case "legend.bokeh.caps":
                        cfgCaps = on;
                        break;
                    case "legend.bokeh.fh":
                        cfgFh = on;
                        break;
                    case "legend.bokeh.session":
                        explicitSession = on;
                        break;
                    case "legend.bokeh.fixreq":
                        explicitFixReq = on;
                        break;
                    case "legend.bokeh.dump":
                        cfgDump = on;
                        break;
                    case "legend.bokeh.lenses":
                        parseLenses(v);
                        break;
                }
            }
        } catch (Throwable t) {
            log("loadConf err: " + t);
        }
        boolean masterOn = (capsForce != null) ? capsForce : legacyEnable;
        if (masterOn) {
            cfgCaps = true;
            cfgSession = (explicitSession != null) ? explicitSession : pipelineOn;
            cfgFixReq = (explicitFixReq != null) ? explicitFixReq : pipelineOn;
        } else {
            cfgCaps = false;
            cfgSession = false;
            cfgFixReq = false;
        }
    }

    public static void init(final ClassLoader cl) {
        loadConf();
        if (!cfgCaps && !cfgFh && !cfgSession && !cfgFixReq && !cfgDump) {
            return;
        }
        log("init: caps=" + cfgCaps + " fh=" + cfgFh + " session=" + cfgSession
                + " fixreq=" + cfgFixReq + " dump=" + cfgDump);

        if (cfgCaps) {
            hookLegendBokehCapsInfo(cl);
            hookCvLens120mmUi(cl);
        }
        if (cfgFh) {
            hookForceFh(cl);
        }
        if (cfgFixReq) {
            hookBokehRequestInfo(cl);
        }
        if (cfgSession || cfgDump) {
            hookLegendaryModuleDevice(cl);
        }
    }

    /**
     * 补齐 l9.g.o() 返回的 sh.a.i (ArrayList<sh.b>)：
     *   [0] 关闭:      zoom=0.0f, madridModeList=[1000]
     *   [1] 35mm F2.0: zoom=1.5f, eqFocal=35f, madridModeList=[7], apertures=[2.0f], default={7:2.0f}
     *   [2] 75mm F1.4: zoom=3.2f, eqFocal=75f, madridModeList=[3], apertures=[1.4f], default={3:1.4f}
     */
    private static void hookLegendBokehCapsInfo(final ClassLoader cl) {
        try {
            Class<?> l9g = XposedHelpers.findClassIfExists("l9.g", cl);
            final Class<?> shbCls = XposedHelpers.findClassIfExists("sh.b", cl);
            if (l9g == null || shbCls == null) {
                log("l9.g or sh.b not found");
                return;
            }
            XposedHelpers.findAndHookMethod(l9g, "o", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object sha = param.getResult();
                    if (sha == null) return;
                    try {
                        @SuppressWarnings("unchecked")
                        ArrayList<Object> list = (ArrayList<Object>) XposedHelpers.getObjectField(sha, "i");
                        if (list != null && !list.isEmpty()) return;

                        ArrayList<Object> injected = new ArrayList<>(6);
                        // 0: CLOSE (1000), a=0.0f 会被 v2.x.j() 自动跳过并在首位补 1.0f
                        injected.add(makeBokehInfo(shbCls, 0.0f, 0.0f, 0.0f, 1000, 0.0f));
                        // 按用户勾选的焦段按序注入
                        if (sEnabledFocals.contains(23)) {
                            injected.add(makeBokehInfo(shbCls, 1.00f, 1.00f, 23.0f, 5, 2.0f));
                        }
                        if (sEnabledFocals.contains(35)) {
                            injected.add(makeBokehInfo(shbCls, 1.48f, 1.48f, 35.0f, 7, 2.0f));
                        }
                        if (sEnabledFocals.contains(50)) {
                            injected.add(makeBokehInfo(shbCls, 2.12f, 2.12f, 50.0f, 2, 1.4f));
                        }
                        if (sEnabledFocals.contains(75)) {
                            injected.add(makeBokehInfo(shbCls, 3.18f, 3.18f, 75.0f, 3, 1.4f));
                        }
                        if (sEnabledFocals.contains(120)) {
                            injected.add(makeBokehInfo(shbCls, 4.97f, 4.97f, 120.0f, 4, 2.0f));
                        }

                        XposedHelpers.setObjectField(sha, "i", injected);
                        if (cfgDump) {
                            log("l9.g.o() injected sh.a.i (1000 / 23 / 35 / 50 / 75 / 120mm)");
                        }
                    } catch (Throwable t) {
                        log("inject sh.a.i err: " + t);
                    }
                }
            });
            log("hook l9.g.o() -> sh.a.i ok");
        } catch (Throwable t) {
            log("hook l9.g.o() err: " + t);
        }
    }

    private static final float[] BOKEH_APERTURES = new float[] {
            1.4f, 1.6f, 1.8f, 2.0f, 2.2f, 2.5f, 2.8f, 3.2f, 3.5f, 4.0f,
            4.5f, 5.0f, 5.6f, 6.3f, 7.1f, 8.0f, 9.0f, 10.0f, 11.0f, 13.0f, 14.0f, 16.0f
    };

    private static Object makeBokehInfo(Class<?> shbCls, float zoomStart, float zoomEnd,
                                        float eqFocal, int madridMode, float aperture) throws Throwable {
        Object info = XposedHelpers.newInstance(shbCls);
        XposedHelpers.setFloatField(info, "a", zoomStart);
        XposedHelpers.setFloatField(info, "b", zoomEnd);
        XposedHelpers.setFloatField(info, "c", eqFocal);
        XposedHelpers.setIntField(info, "e", 0);

        ArrayList<Integer> modes = new ArrayList<>(1);
        modes.add(madridMode);
        XposedHelpers.setObjectField(info, "f", modes);
        XposedHelpers.setIntField(info, "g", madridMode);

        ArrayList<Float> apertures = new ArrayList<>();
        HashMap<Integer, Float> defMap = new HashMap<>();
        if (aperture > 0.0f) {
            for (float f : BOKEH_APERTURES) {
                apertures.add(f);
            }
            defMap.put(madridMode, aperture);
        }
        XposedHelpers.setObjectField(info, "h", apertures);
        XposedHelpers.setObjectField(info, "i", defMap);
        return info;
    }

    /**
     * 为传奇一瞬 (mode 256) 的镜头效果面板追加 120mm ("4") 卡片：
     * - Cw.B.b(256, cvLensList) 原生只认 "1000" / "7" / "3"，当列表含 "4" 时克隆 "3" 卡片并改为 "4"
     * - L4.l.a(L4.l, data.d) 与 Cw.B.a(Context, String) 将 "4" 的展示名改为 "120mm"
     */
    private static Object allocateInstance(Class<?> cls) throws Throwable {
        Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field f = unsafeCls.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        Method m = unsafeCls.getMethod("allocateInstance", Class.class);
        return m.invoke(unsafe, cls);
    }

    private static final int LEGEND_MODE = 256;
    private static Class<?> sClsRepo;
    private static Class<?> sClsY;
    private static Method sMethodD;

    /** 严格判定当前是否为传奇一瞬模式 (0x100 = 256)，避免污染共用 t9.a / L4.l / r9.o 的人像与延时摄影卡片 */
    private static boolean isLegendMode(ClassLoader cl) {
        try {
            if (sClsRepo == null) sClsRepo = XposedHelpers.findClass("g2.a", cl);
            if (sClsY == null) sClsY = XposedHelpers.findClass("u2.W", cl);
            if (sMethodD == null) sMethodD = sClsY.getDeclaredMethod("D", Integer.TYPE);
            Object y = XposedHelpers.callStaticMethod(sClsRepo, "g");
            if (y == null) return false;
            int idx = XposedHelpers.getIntField(y, "u");
            Object mode = sMethodD.invoke(y, Integer.valueOf(idx));
            return mode instanceof Integer && ((Integer) mode).intValue() == LEGEND_MODE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String customFocalNum(String id) {
        if ("5".equals(id)) return "23";
        if ("2".equals(id)) return "50";
        if ("4".equals(id)) return "120";
        return null;
    }

    private static String customTitle(String id) {
        if ("5".equals(id)) return "广角";
        if ("2".equals(id)) return "经典";
        if ("4".equals(id)) return "长焦";
        return null;
    }

    private static String customAssetPath(String id) {
        if ("5".equals(id)) return "/assets/ic_legendary_23mm.png";
        if ("2".equals(id)) return "/assets/ic_legendary_50mm.png";
        if ("4".equals(id)) return "/assets/ic_legendary_120mm.png";
        return null;
    }

    private static Object cloneDataItem(Class<?> dataDCls, Object template, String id, String label) throws Throwable {
        Object item = allocateInstance(dataDCls);
        for (String f : new String[] { "c", "d", "e", "f", "g", "h", "i", "k", "l", "m", "n", "A" }) {
            XposedHelpers.setIntField(item, f, XposedHelpers.getIntField(template, f));
        }
        XposedHelpers.setBooleanField(item, "s", XposedHelpers.getBooleanField(template, "s"));
        XposedHelpers.setObjectField(item, "r", id);
        XposedHelpers.setObjectField(item, "o", label);
        return item;
    }

    private static void hookCvLens120mmUi(final ClassLoader cl) {
        try {
            final Class<?> dataDCls = XposedHelpers.findClassIfExists("com.android.camera.data.data.d", cl);
            if (dataDCls == null) return;

            for (final String factoryName : new String[] { "Cw.B", "Mz.d" }) {
                Class<?> facCls = XposedHelpers.findClassIfExists(factoryName, cl);
                if (facCls == null) continue;
                XposedHelpers.findAndHookMethod(facCls, "b", int.class, String[].class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        int mode = (Integer) param.args[0];
                        if (mode != 256) return;
                        String[] list = (String[]) param.args[1];
                        if (list == null) return;
                        param.setObjectExtra("origList", list);
                        boolean has3 = false;
                        for (String s : list) {
                            if ("3".equals(s)) { has3 = true; break; }
                        }
                        if (!has3) {
                            // 临时附带 "3" 让原厂方法构造合法卡片模板，afterHookedMethod 按 origList 过滤掉
                            String[] withTpl = Arrays.copyOf(list, list.length + 1);
                            withTpl[list.length] = "3";
                            param.args[1] = withTpl;
                        }
                    }

                    @Override
                    @SuppressWarnings("unchecked")
                    protected void afterHookedMethod(MethodHookParam param) {
                        int mode = (Integer) param.args[0];
                        if (mode != 256) return;
                        String[] list = (String[]) param.getObjectExtra("origList");
                        if (list == null) list = (String[]) param.args[1];
                        ArrayList<Object> origItems = (ArrayList<Object>) param.getResult();
                        if (list == null || origItems == null) return;

                        HashMap<String, Object> existing = new HashMap<>();
                        Object template = null;
                        for (Object it : origItems) {
                            String val = (String) XposedHelpers.getObjectField(it, "r");
                            if (val != null) existing.put(val, it);
                            if ("3".equals(val)) template = it;
                        }
                        if (template == null) return;

                        ArrayList<Object> ordered = new ArrayList<>(list.length);
                        for (String id : list) {
                            Object it = existing.get(id);
                            if (it != null) {
                                ordered.add(it);
                            } else {
                                String num = customFocalNum(id);
                                if (num != null) {
                                    try {
                                        ordered.add(cloneDataItem(dataDCls, template, id, num + "mm"));
                                    } catch (Throwable t) {
                                        log("build " + num + "mm item err (" + factoryName + "): " + t);
                                    }
                                }
                            }
                        }
                        if (!ordered.isEmpty()) {
                            param.setResult(ordered);
                        }
                    }
                });

                try {
                    XposedHelpers.findAndHookMethod(facCls, "a", android.content.Context.class, String.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!isLegendMode(cl)) return;
                            String num = customFocalNum((String) param.args[1]);
                            if (num != null) {
                                param.setResult(num + "mm");
                            }
                        }
                    });
                } catch (Throwable ignored) {}
                log("hook " + factoryName + " (23/50/120mm UI) ok");
            }

            Class<?> l4lCls = XposedHelpers.findClassIfExists("L4.l", cl);
            if (l4lCls != null) {
                XposedHelpers.findAndHookMethod(l4lCls, "a", l4lCls, dataDCls, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!isLegendMode(cl)) return;
                        Object d = param.args[1];
                        if (d != null) {
                            String num = customFocalNum((String) XposedHelpers.getObjectField(d, "r"));
                            if (num != null) {
                                param.setResult(num + "mm");
                            }
                        }
                    }
                });
                log("hook L4.l.a (23/50/120mm label) ok");
            }

            Class<?> t9aaCls = XposedHelpers.findClassIfExists("t9.a$a", cl);
            if (t9aaCls != null) {
                XposedHelpers.findAndHookMethod(t9aaCls, "i", int.class, dataDCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!isLegendMode(cl)) return;
                        Object d = param.args[1];
                        if (d == null) return;
                        String id = (String) XposedHelpers.getObjectField(d, "r");
                        String num = customFocalNum(id);
                        if (num == null) return;
                        try {
                            String title = customTitle(id);
                            Object tvTitle = XposedHelpers.getObjectField(param.thisObject, "d");
                            if (tvTitle instanceof android.widget.TextView && title != null) {
                                try {
                                    XposedHelpers.callMethod(tvTitle, "setCustomText", title);
                                } catch (Throwable ignored) {
                                    ((android.widget.TextView) tvTitle).setText(title);
                                }
                            }
                            Object tvFocal = XposedHelpers.getObjectField(param.thisObject, "e");
                            if (tvFocal instanceof android.widget.TextView) {
                                android.widget.TextView tv = (android.widget.TextView) tvFocal;
                                CharSequence orig = tv.getText();
                                char sep = (orig != null && orig.length() > 2) ? orig.charAt(2) : '\n';
                                int nLen = num.length();
                                android.text.SpannableString sp = new android.text.SpannableString(num + sep + "mm");
                                sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, nLen, 33);
                                sp.setSpan(new android.text.style.AbsoluteSizeSpan(15, true), 0, nLen, 33);
                                sp.setSpan(new android.text.style.AbsoluteSizeSpan(10, true), nLen + 1, nLen + 3, 33);
                                tv.setText(sp);
                            }
                            Object ivObj = XposedHelpers.getObjectField(param.thisObject, "c");
                            if (ivObj instanceof android.widget.ImageView) {
                                android.widget.ImageView iv = (android.widget.ImageView) ivObj;
                                android.graphics.Bitmap lensBmp = getOrLoadLensBitmap(id, iv.getResources());
                                if (lensBmp != null) {
                                    iv.setImageDrawable(new android.graphics.drawable.BitmapDrawable(iv.getResources(), lensBmp));
                                }
                            }
                        } catch (Throwable t) {
                            log("render " + num + "mm card err: " + t);
                        }
                    }
                });
                log("hook t9.a$a.i (23/50/120mm cards) ok");
            }
            Class<?> r9oCls = XposedHelpers.findClassIfExists("r9.o", cl);
            if (r9oCls != null) {
                XposedHelpers.findAndHookMethod(r9oCls, "m",
                        android.content.Context.class,
                        android.widget.ImageView.class,
                        android.widget.ImageView.class,
                        boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                if (!isLegendMode(cl)) return;
                                boolean off = (Boolean) param.args[3];
                                if (off) return;
                                try {
                                    Class<?> dataF = XposedHelpers.findClassIfExists("com.android.camera.data.data.F", cl);
                                    if (dataF == null) return;
                                    String cvStr = (String) XposedHelpers.callStaticMethod(dataF, "d");
                                    String num = customFocalNum(cvStr);
                                    if (num == null) return;
                                    android.widget.ImageView textImage = (android.widget.ImageView) param.args[2];
                                    if (textImage == null) return;
                                    android.graphics.drawable.Drawable orig = textImage.getDrawable();
                                    int origW = (orig != null && orig.getIntrinsicWidth() > 0) ? orig.getIntrinsicWidth() : 48;
                                    int origH = (orig != null && orig.getIntrinsicHeight() > 0) ? orig.getIntrinsicHeight() : 48;
                                    android.graphics.Bitmap bmp = getOrCreateFocalBadge(num, origW, origH);
                                    textImage.setImageDrawable(new android.graphics.drawable.BitmapDrawable(textImage.getResources(), bmp));
                                } catch (Throwable t) {
                                    log("render focal badge err: " + t);
                                }
                            }
                        });
                log("hook r9.o.m (23/50/120 badge) ok");
            }
        } catch (Throwable t) {
            log("hookCvLens120mmUi err: " + t);
        }
    }

    private static final HashMap<String, android.graphics.Bitmap> sLensBmps = new HashMap<>();

    private static android.graphics.Bitmap getOrLoadLensBitmap(String id, android.content.res.Resources res) {
        android.graphics.Bitmap cached = sLensBmps.get(id);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        String assetPath = customAssetPath(id);
        if (assetPath == null) return null;
        try (java.io.InputStream is = LegendBokehFix.class.getResourceAsStream(assetPath)) {
            if (is == null) {
                log("asset not found: " + assetPath);
                return null;
            }
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inDensity = 320;
            opts.inTargetDensity = res.getDisplayMetrics().densityDpi;
            opts.inScaled = true;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is, null, opts);
            if (bmp != null) {
                sLensBmps.put(id, bmp);
            }
            return bmp;
        } catch (Throwable t) {
            log("load " + assetPath + " err: " + t);
            return null;
        }
    }

    private static final HashMap<String, android.graphics.Bitmap> sBadges = new HashMap<>();

    private static android.graphics.Bitmap getOrCreateFocalBadge(String num, int w, int h) {
        String key = num + ":" + w + "x" + h;
        android.graphics.Bitmap cached = sBadges.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);

        android.graphics.Paint pNum = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pNum.setColor(android.graphics.Color.WHITE);
        pNum.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        pNum.setTextAlign(android.graphics.Paint.Align.CENTER);
        pNum.setTextSize(h * 0.44f);
        float twNum = pNum.measureText(num);
        if (twNum > w * 0.96f) {
            pNum.setTextSize(pNum.getTextSize() * (w * 0.96f / twNum));
        }

        android.graphics.Paint pUnit = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pUnit.setColor(android.graphics.Color.WHITE);
        pUnit.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        pUnit.setTextAlign(android.graphics.Paint.Align.CENTER);
        pUnit.setTextSize(h * 0.31f);
        float twUnit = pUnit.measureText("mm");
        if (twUnit > w * 0.86f) {
            pUnit.setTextSize(pUnit.getTextSize() * (w * 0.86f / twUnit));
        }

        android.graphics.Rect bNum = new android.graphics.Rect();
        pNum.getTextBounds(num, 0, num.length(), bNum);
        android.graphics.Rect bUnit = new android.graphics.Rect();
        pUnit.getTextBounds("mm", 0, 2, bUnit);

        float gap = h * 0.06f;
        float totalH = bNum.height() + gap + bUnit.height();
        float topY = (h - totalH) * 0.5f;
        float yNum = topY + bNum.height();
        float yUnit = yNum + gap + bUnit.height();

        canvas.drawText(num, w * 0.5f, yNum, pNum);
        canvas.drawText("mm", w * 0.5f, yUnit, pUnit);

        sBadges.put(key, bmp);
        return bmp;
    }

    private static void hookForceFh(ClassLoader cl) {
        try {
            Class<?> fCls = XposedHelpers.findClassIfExists("com.android.camera.data.data.F", cl);
            if (fCls != null) {
                XposedHelpers.findAndHookMethod(fCls, "H", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(Boolean.TRUE);
                    }
                });
                log("hook F.H -> true ok");
            }
        } catch (Throwable t) {
            log("hook F.H err: " + t);
        }
    }

    private static boolean isBokehActive(ClassLoader cl) {
        if (!isLegendMode(cl)) return false;
        if (cfgFh) return true;
        try {
            Class<?> fCls = XposedHelpers.findClassIfExists("com.android.camera.data.data.F", cl);
            if (fCls != null) {
                return Boolean.TRUE.equals(XposedHelpers.callStaticMethod(fCls, "H"));
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void hookBokehRequestInfo(final ClassLoader cl) {
        try {
            Class<?> shc = XposedHelpers.findClassIfExists("sh.c", cl);
            if (shc == null) {
                log("sh.c not found");
                return;
            }
            XposedHelpers.findAndHookMethod(shc, "b", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!isBokehActive(cl)) return;
                    Object info = param.thisObject;
                    float zoomFocal = XposedHelpers.getFloatField(info, "f");
                    float aperture = XposedHelpers.getFloatField(info, "g");
                    int madridMode = XposedHelpers.getIntField(info, "h");
                    if (madridMode == 1000 || aperture <= 0.01f) {
                        // 仅当出现非法默认值时兜底修正，使用 15 Pro 原生 bokehCaps 校准倍率
                        if (madridMode == 5) {
                            XposedHelpers.setFloatField(info, "f", 1.00f);
                            XposedHelpers.setFloatField(info, "g", 2.0f);
                        } else if (madridMode == 2) {
                            XposedHelpers.setFloatField(info, "f", 2.12f);
                            XposedHelpers.setFloatField(info, "g", 1.4f);
                        } else if (madridMode == 4) {
                            XposedHelpers.setFloatField(info, "f", 4.97f);
                            XposedHelpers.setFloatField(info, "g", 2.0f);
                        } else if (madridMode == 3) {
                            XposedHelpers.setFloatField(info, "f", 3.18f);
                            XposedHelpers.setFloatField(info, "g", 1.4f);
                        } else {
                            int first = sEnabledFocals.isEmpty() ? 35 : sEnabledFocals.iterator().next();
                            if (first == 23) {
                                XposedHelpers.setFloatField(info, "f", 1.00f);
                                XposedHelpers.setFloatField(info, "g", 2.0f);
                                XposedHelpers.setIntField(info, "h", 5);
                            } else if (first == 50) {
                                XposedHelpers.setFloatField(info, "f", 2.12f);
                                XposedHelpers.setFloatField(info, "g", 1.4f);
                                XposedHelpers.setIntField(info, "h", 2);
                            } else if (first == 75) {
                                XposedHelpers.setFloatField(info, "f", 3.18f);
                                XposedHelpers.setFloatField(info, "g", 1.4f);
                                XposedHelpers.setIntField(info, "h", 3);
                            } else if (first == 120) {
                                XposedHelpers.setFloatField(info, "f", 4.97f);
                                XposedHelpers.setFloatField(info, "g", 2.0f);
                                XposedHelpers.setIntField(info, "h", 4);
                            } else {
                                XposedHelpers.setFloatField(info, "f", 1.48f);
                                XposedHelpers.setFloatField(info, "g", 2.0f);
                                XposedHelpers.setIntField(info, "h", 7);
                            }
                        }
                        if (cfgDump) {
                            log("sh.c.b(" + param.args[0] + ") fallback patched from ("
                                    + zoomFocal + "," + aperture + "," + madridMode + ")");
                        }
                    }
                }
            });
            log("hook sh.c.b ok");
        } catch (Throwable t) {
            log("hook sh.c.b err: " + t);
        }
    }

    private static void hookLegendaryModuleDevice(final ClassLoader cl) {
        try {
            Class<?> t3c = XposedHelpers.findClassIfExists("T3.c", cl);
            if (t3c == null) {
                log("T3.c not found");
                return;
            }

            if (cfgSession) {
                try {
                    XposedHelpers.findAndHookMethod(t3c, "B", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (isBokehActive(cl)) {
                                param.setResult(2);
                            }
                        }
                    });
                    log("hook T3.c.B ok");
                } catch (Throwable t) {
                    log("hook T3.c.B err: " + t);
                }
            }

            XposedBridge.hookAllMethods(t3c, "d", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length < 1 || param.args[0] == null) return;
                    try {
                        patchSessionParams(cl, param.args[0]);
                    } catch (Throwable t) {
                        log("patchSessionParams err: " + t);
                    }
                }
            });
            log("hook T3.c.d ok");
        } catch (Throwable t) {
            log("hook T3.c err: " + t);
        }
    }

    @SuppressWarnings("unchecked")
    private static void patchSessionParams(ClassLoader cl, Object k6l) throws Throwable {
        Object i0 = XposedHelpers.callMethod(k6l, "K0");
        if (i0 == null) return;
        Object a1 = XposedHelpers.getObjectField(i0, "b");
        Object j0 = XposedHelpers.getObjectField(i0, "a");
        Object g = XposedHelpers.callMethod(k6l, "c");
        if (a1 == null) return;

        boolean bokehOn = isBokehActive(cl);
        if (cfgSession && bokehOn) {
            Class<?> iaZ0 = XposedHelpers.findClassIfExists("ia.z0", cl);
            Class<?> l9h = XposedHelpers.findClassIfExists("l9.h", cl);
            Method putMethod = null;
            for (Method m : a1.getClass().getDeclaredMethods()) {
                if ("a".equals(m.getName()) && m.getParameterTypes().length == 2) {
                    putMethod = m;
                    putMethod.setAccessible(true);
                    break;
                }
            }
            if (putMethod != null && iaZ0 != null && j0 != null) {
                Object keyBokehRole = XposedHelpers.getStaticObjectField(iaZ0, "G");
                int bokehRole = XposedHelpers.getIntField(j0, "z2");
                if (bokehRole <= 0) bokehRole = 61;
                putMethod.invoke(a1, keyBokehRole, Integer.valueOf(bokehRole));

                if (l9h != null && g != null) {
                    try {
                        boolean z3 = (Boolean) XposedHelpers.callStaticMethod(l9h, "z3", g);
                        if (z3) {
                            Object keyMultiBokeh = XposedHelpers.getStaticObjectField(iaZ0, "H");
                            int multiBokeh = XposedHelpers.getIntField(j0, "A2");
                            putMethod.invoke(a1, keyMultiBokeh, Integer.valueOf(multiBokeh));
                        }
                    } catch (Throwable ignored) {}
                }

                try {
                    Class<?> dataF = XposedHelpers.findClassIfExists("com.android.camera.data.data.F", cl);
                    if (dataF != null) {
                        String cvStr = (String) XposedHelpers.callStaticMethod(dataF, "d");
                        byte cvVal = (byte) Integer.parseInt(cvStr);
                        Object keyCvLens = XposedHelpers.getStaticObjectField(iaZ0, "L");
                        putMethod.invoke(a1, keyCvLens, Byte.valueOf(cvVal));
                    }
                } catch (Throwable ignored) {}

                if (cfgDump) {
                    log("session patched (bokehOn=true): BOKEH_ROLE=" + bokehRole);
                }
            }
        }

        if (cfgDump) {
            HashMap<Object, Object> map = (HashMap<Object, Object>) XposedHelpers.getObjectField(a1, "b");
            if (map != null) {
                StringBuilder sb = new StringBuilder("sessionParams(bokehOn=" + bokehOn + ", n=" + map.size() + "): ");
                for (Map.Entry<Object, Object> e : map.entrySet()) {
                    String kn;
                    try {
                        kn = (e.getKey() instanceof String)
                                ? (String) e.getKey()
                                : String.valueOf(XposedHelpers.callMethod(e.getKey(), "b"));
                    } catch (Throwable t) {
                        kn = String.valueOf(e.getKey());
                    }
                    Object val = e.getValue();
                    String vs = (val instanceof byte[]) ? ("byte[" + ((byte[]) val).length + "]") : String.valueOf(val);
                    sb.append(kn).append("=").append(vs).append("; ");
                }
                log(sb.toString());
            }
        }
    }
}
