package com.starlight.cameratuner;

import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.XposedBridge;
import android.app.AndroidAppHelper;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 传奇一瞬解锁 + 机型伪装
 *
 * 作用域：com.android.camera
 *
 * 【三道关卡】
 * 1) 机型伪装：让相机以为自己是 18 Pro Max（madrid）
 * 2) LegendBokehCapsInfo：hook l9.h.m2(l9.g) 强制 true
 * 3) RAW 回调类型：hook Camera2Module.getRawCallbackType()，
 *    在传奇一瞬模块下返回非 0，让相机请求 RAW 流
 *
 * 【2026-10-18 新增】AI水印闸门
 * 崩溃链：AIWaterModule.getAIWatermarkItem -> N1/q.a() 取空列表第0项 -> IndexOutOfBounds
 *        空列表来源：LM1/b.c(int) 里三道门 j / Pe.b.h2() / S3() 全 false 时直接 return 空。
 * 本 hook：强制 Pe.b.h2() 返回 true，让水印数据正常构建。
 * 配置：aiwm.enable=1 开启，aiwm.enable=0 关闭
 *
 * 配置文件：/storage/emulated/0/CameraTuner/config.conf
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "CameraTuner";
    private static final String CAMERA_PKG = "com.android.camera";
    /** 光圈兜底值（15 Pro 实际单档光圈 1.44，仅用于避开 parseFloat(null) 崩溃） */
    private static final String BOKEH_FALLBACK = "1.44";
    private static final String CONF_PATH = "/storage/emulated/0/CameraTuner/config.conf";
    private static final String STATUS_PATH = "/storage/emulated/0/CameraTuner/status.json";
    private int hookCount = 0;

    // 配置默认值
    private int cfgLevel = 2;
    private boolean cfgLog = true;
    private boolean cfgBlockMsg = true;
    private final Set<Integer> blockMsgSet = new HashSet<>();
    { blockMsgSet.add(11); }
    private String cfgWatermarkName = "";
    /** 水印品牌 logo（watermark.brand）：空=跟随相机原生，XIAOMI/Redmi/POCO 为相机内置资源名 */
    private String cfgWatermarkBrand = "";
    private boolean cfgWatermarkEnable = false;
    private boolean cfgFake = true;
    private boolean cfgForceCaps = false;
    /** 原色风格：抬 l9.h.E2 闸门，让顶栏风格列表从 2 档变 3 档 */
    private boolean cfgCvNatural = false;
    /** 实况运镜 setMutexMode 拦截（lock.mutex，默认开）：跳过超清互斥，避免 mode 231 流配置被拒 */
    private boolean cfgLockMutex = false;
    /** 实况运镜 120fps 上限（fps.cap，默认开）：5x 长焦跑不了 120fps，压到指定上限 */
    private boolean cfgFpsCap = false;
    /** 帧率上限值，默认 30 */
    private int cfgFpsCapValue = 30;
    /** 实况运镜 尺寸固定（size.fix，默认开）：避免 D2 反复把宽高对调导致 ImageReader 重建泄漏 */
    private boolean cfgSizeFix = false;
    /** c6 诊断（c6.dbg，默认开）：记录流重建的时间/线程/间隔 */
    private boolean cfgC6Dbg = true;
    private long lastC6Time = 0L;
    private int c6Count = 0;
    /** 编码器诊断（enc.dbg，默认开）：监控 Gm.o.run() 执行耗时与异常 */
    private boolean cfgEncDbg = true;
    /** 编码器任务限频（enc.rate），默认开 */
    private boolean cfgEncRate = true;
    private long cfgEncRateMs = 1000L;
    private long lastEncRun = 0L;
    /** d1 限频（d1.block），默认开 */
    private boolean cfgD1Block = true;
    private int cfgD1Pass = 3;
    private int d1Count = 0;
    private long d1Last = 0L;
    private int encCount = 0;
    /** consumePreference 诊断（pref.dbg，默认开） */
    private boolean cfgPrefDbg = true;
    private long lastPrefTime = 0L;
    private int prefCount = 0;
    /** trampoline 堆栈诊断 */
    private boolean cfgTramDbg = true;
    private int tramCount = 0;
    /** 拦截 pref 49（block49，默认开）：阻止每 2 秒重建 ImageReader */
    private boolean cfgBlock49 = false;
    /** 49 允许的最小间隔（ms），小于此值则拦截 */
    private long cfg49MinGap = 500L;
    private long last49Allow = 0L;
    private boolean pass49Once = false;
    /** key=49 调用计数（进入模式时重置） */
    private int key49Count = 0;
    private long key49Last = 0L;
    /** 每个模式允许放行的次数 */
    private int cfg49PassCount = 1;
    /** Handler what=2 监控 */
    private boolean cfgHandlerDbg = true;
    private int handlerCount = 0;
    /** isDoingAction 超时解锁 */
    private boolean cfgUnlockAction = true;
    private long doingSince = 0L;
    private int cfgUnlockTimeout = 1000;
    private static ClassLoader sCl = null;
    /**
     * 调色盘成片修复（tone.fix，默认开）
     *
     * 【问题】原图档拖色盘，预览正常、成片无效。
     *
     * 【根因链】
     * 1) 色盘只把 contrast/sat 等写进 EffectController 的 float 字段（P/L/M/O/N/K/I）；
     * 2) 预览走 CandySDK 的 StyleAdjustEffect，直接读这些 float -> 正常；
     * 3) 主图走 MIVIRenderTag -> 读 mToneEffectId / mToneDegree；
     * 4) 但这两个值来自 EffectController.j / x，而它们只在 u0() 里被设置；
     * 5) 色盘从不调 u0() -> j 保持默认无效值(0x2000200)、x=0
     *    -> mToneDegree=0 -> 主图不渲染调色。
     *
     * 【修法】两个 hook：
     * A. l9.h.z2(l9.g)Z 强制 true —— 15 Pro 的 HAL 无 isSupportCustomQuality，
     *    否则 A2.a$a 里 H0.M=false，EffectController.c() 会把参数全部清零。
     * B. MIVIRenderTag 构造前，用 EffectController.L(影调 contrast) 反推滑块值，
     *    替相机调一次 u0()，让 j / x 被正确设置。
     *
     * 验证：toneId 33555712(无效) -> 917602(0xE0062)，toneDeg 0 -> 100，
     *       mType 0x200 -> 0x204（多出 TONE_FILTER_BINARY=0x4），成片正常出效果。
     */
    private boolean cfgToneFix = true;
    private static int sLastQVal = 9999;
    private boolean cfgTiltSwitch = false;     // 移轴悬浮开关（默认关）
    /**
     * 闪光灯修复（实验性，默认关闭）
     *
     * 已知问题：18PM 相机在拍照时只发一轮 capture 请求，依赖 madrid 的 HAL
     * 在同一轮里完成「预闪→测光→主闪」。15 Pro 的 HAL 不走这套，
     * 结果是灯在曝光前就闪完，成片全黑。
     *
     * 已尝试均无效：改 FLASH_MODE / AE_MODE / vendor tag / 旁路 E1 / PRECAPTURE /
     * setTorchMode 手动点灯（相机占用中报 MAX_CAMERAS_IN_USE）。
     *
     * 真正可行的方向需要接管拍照流程、手动发两轮请求（预闪 + 主闪），
     * 超出模块能力范围，暂不实现。详细结论见 README。
     */
    private boolean cfgFlashFix = true;
    private boolean cfgHdrForce = true;
    /** 智能场景面板（smart.scene，默认关）：强制抬高 l9.g.R() 位掩码，解锁拍照/录像剪影/舞台/烟花/烟火面板 */
    private boolean cfgSmartScene = false;
    /** 禁用变焦刻度音效（zoom.sound.mute，默认关）：拦截 MiuiCameraSound soundId=8 */
    private boolean cfgZoomSoundMute = false;
    /** 动态照片 x 超级长焦 共存（1=开启，默认 0） */
    private boolean cfgLiveSupTele = false;
    /** 2 亿像素按快门闪退修复（1=开启，默认 1；根治 mPixelManager 空指针） */
    private boolean cfgPixelFix = true;
    /** 变焦盘阻尼模式强制 DYNAMIC（1=开启，默认 1） */
    private boolean cfgZoomDamp = true;
    private boolean cfgZoomThrottle = true;
    private long cfgZoomThrottleMs = 33L;
    private int cfgPhotoPreviewMaxW = 0;
    private boolean cfgSmoothZoomV2 = true;
    private boolean cfgZoomBoostFps = false;
    private boolean cfgPhotoLock30 = true;

    boolean isLogEnabled() { return cfgLog; }
    /** 日志过滤：为空=全部输出，否则只输出这些标签（如 tilt,zoom） */
    private final Set<String> logFilter = new HashSet<>();
    private boolean cfgAiWm = true;         // AI水印闸门
    private boolean cfgOpenGate = true;     // 片门全开解锁
    private int cfgRawType = 0x10;          // RAW 回调类型：0=关闭, 0x11=启用MultiRawHdr
    private int cfgOpMode = 0;              // 强制 operation mode（0=不强制）
    private int cfgRawW = 4096;             // RAW 宽度
    private int cfgRawH = 3072;             // RAW 高度
    private final Set<String> enableModes = new HashSet<>();
    private final Set<String> disableModes = new HashSet<>();
    // 焦段重映射：旧值 -> 新值
    private boolean cfgZoom = true;      // 焦段重映射总开关
    private boolean cfgZoomCycle = true;  // 档位循环修正
    private boolean cfgProLens = true;    // 专业模式长焦修复
    private final Set<Integer> proLensModes = new HashSet<>();
    private int idxUltra = 0;   // 超广角索引
    private int idxWide = 1;    // 主摄索引
    private int idxMid = -1;    // 中焦索引（-1=不用）
    private int idxTele = 4;    // 长焦索引
    private float zoomMidFrom = 1.8f;   // 中焦起始倍率
    private float zoomTeleFrom = 3.0f;  // 长焦起始倍率
    { proLensModes.add(167); }
    private float zoomCycleMin = 1.5f;    // 低于此倍率不干预
    private final Set<Integer> zoomCycleModes = new HashSet<>();
    private final List<Float> zoomCycleStops = new ArrayList<>();
    private final Map<Float, Float> zoomRemap = new LinkedHashMap<>();
    // 焦段剔除
    private final List<Float> zoomDrop = new ArrayList<>();
    private String fakeDevice = "madrid";
    private String fakeModel = "2611FPNFAG";
    private String fakeProduct = "madrid";

    /** 本模块自身包名（LSPosed「始终在作用域内」会注入到这里） */
    private static final String SELF_PKG = "com.starlight.cameratuner";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (lp == null) return;

        // 被框架注入到自己的 App 进程 → 通过 lp.classLoader 写入 App 进程侧的 ModuleState
        if (SELF_PKG.equals(lp.packageName)) {
            try {
                Class<?> appState = XposedHelpers.findClass(
                        "com.starlight.cameratuner.ModuleState", lp.classLoader);
                XposedHelpers.callStaticMethod(appState, "onInjectedIntoApp");
            } catch (Throwable t) {
                XposedBridge.log("CameraTuner: 自注入失败: " + t);
            }
            XposedBridge.log("CameraTuner: 已注入自身 App 进程，框架启用确认");
            return;
        }

        if (!CAMERA_PKG.equals(lp.packageName)) return;

        loadConfig();

        // 1. 机身伪装
        if (cfgFake) {
            hookBuildFields(lp.classLoader);
            hookSystemProperties(lp.classLoader);
        }

        // 2. 强制 LegendBokehCapsInfo 支持
        if (cfgForceCaps) {
            hookLegendBokehCaps(lp.classLoader);
        }

        // 2.5 原色风格（顶栏第三档）
        if (cfgCvNatural) {
            hookCvTypeNatural(lp.classLoader);
        }

        // 2.6 调色盘成片修复（能力门 + u0 注入）
        if (cfgToneFix) {
            hookToneFix(lp.classLoader);
            hookToneInject(lp.classLoader);
        }

        // 3. RAW 回调类型
        if (cfgRawType != 0) {
            hookRawCallbackType(lp.classLoader);
            hookForceRawField(lp.classLoader);
        }

        // 4. 传奇一瞬设备等级
        hookLegendaryDevice(lp.classLoader);

        // 5. AI水印闸门（2026-10-18）
        if (cfgAiWm) {
            hookAiWatermark(lp.classLoader);
        }


        // 7. 片门全开（OpenGate）解锁（2026-10-18）
        if (cfgOpenGate) {
            hookOpenGate(lp.classLoader);
        }

        // 7.5 拦截退出消息（block.msg）
        if (cfgBlockMsg && !blockMsgSet.isEmpty()) {
            hookBlockMsg(lp.classLoader);
        }

        // 7.6 自定义水印机型
        if (cfgWatermarkEnable && cfgWatermarkName != null && !cfgWatermarkName.isEmpty()) {
            hookWatermarkName(lp.classLoader);
        }

        // 7.7 水印品牌 logo
        if (cfgWatermarkEnable) {
            hookWatermarkBrand(lp.classLoader);
        }

        // 8. 模式可见性（enable_mode / disable_mode）
        hookModeVisibility(lp.classLoader);

        // 9. 焦段重映射
        if (cfgZoom) {
            hookZoomRemap(lp.classLoader);
        }

        // 10. 档位循环修正
        if (cfgZoomCycle && !zoomCycleStops.isEmpty()) {
            hookZoomCycle(lp.classLoader);
        }

        // 11. 专业模式长焦修复
        if (cfgProLens) {
            hookProLensFix(lp.classLoader);
        }

        // 11.5 闪光灯修复（拍照 TORCH→SINGLE）
        if (cfgFlashFix) {
            hookFlashFix(lp.classLoader);
        }
        hookMasterLiveFilter(lp.classLoader);
        if (cfgHdrForce) {
            hookHdrOn(lp.classLoader);
        }
        if (cfgSmartScene) {
            hookSmartScene(lp.classLoader);
        }
        if (cfgZoomSoundMute) {
            hookZoomSoundMute(lp.classLoader);
        }

        // 写入状态文件（供 App 读取）
        writeStatus();

        // 11b. 智能构图 V3 门（独立验证：无条件抬 l9.h.V3）
        try {
            SmartCompV3.init(lp);
        } catch (Throwable t) {
            loge("SmartCompV3 init 失败: " + t);
        }

        // 11c. 智能构图 V2 门（抬 l9.h.U3，走云端 AI 分支）
        try {
            SmartCompV2.init(lp.classLoader);
        } catch (Throwable t) {
            loge("SmartCompV2 init 失败: " + t);
        }

        // 11d. 智能构图 Fragment 替换（V1 构图小窗 -> V2 智能构图）
        try {
            SmartCompFrag.init(lp.classLoader);
        } catch (Throwable t) {
            loge("SmartCompFrag init 失败: " + t);
        }

        // 11e. 智能构图挂起原因探针（纯日志）
        try {
            SmartCompProbe2.init(lp.classLoader);
        } catch (Throwable t) {
            loge("SmartCompProbe2 init 失败: " + t);
        }

        // 11f. ASD 拦截器链探针（查 emitter 为什么是 null）
        try {
            AsdChainProbe.init(lp.classLoader);
        } catch (Throwable t) {
            loge("AsdChainProbe init 失败: " + t);
        }

        // 12. 智能构图修复（移植自 XiaomiCamPort SmartCompFix）
        try {
            SmartCompFix.init(lp);
        } catch (Throwable t) {
            loge("SmartCompFix init 失败: " + t);
        }

        // 12b. 智能构图 V1 显示链路探针（纯日志）
        try {
            SmartCompProbe.setLogEnabled(cfgLog);
            SmartCompProbe.init(lp.classLoader);
        } catch (Throwable t) {
            loge("SmartCompProbe init 失败: " + t);
        }

        // 13. 传奇一瞬色彩模拟（移植自 XiaomiCamPort LegendaryColor）
        try {
            LegendaryColor.init(lp);
        } catch (Throwable t) {
            loge("LegendaryColor init 失败: " + t);
        }

        // 14. 移轴悬浮开关
        try {
            TiltSwitch.init(lp, cfgTiltSwitch, this);
        } catch (Throwable t) {
            loge("TiltSwitch init 失败: " + t);
        }

        // 15. 动态照片 x 超级长焦 共存
        if (cfgLiveSupTele) {
            try {
                LiveSupTeleFix fix = new LiveSupTeleFix(this);
                if (fix.install(lp.classLoader)) {
                    countHook();

                }
            } catch (Throwable t) {
                loge("LiveSupTeleFix init 失败: " + t);
            }
        }

        // 16. 2 亿像素按快门闪退修复（移植自 XiaomiCamPort PixelFix）
        try {
            if (PixelFix.init(this, lp.classLoader, cfgPixelFix) > 0) {
                countHook();

            }
        } catch (Throwable t) {
            loge("PixelFix init 失败: " + t);
        }

        // 17d. 18PM smoothZoomV2 16点非线性曲线
        if (cfgSmoothZoomV2) {
            try {
                if (SmoothZoomV2.init(this, lp.classLoader, true, cfgZoomBoostFps, cfgPhotoLock30) > 0) {
                    countHook();

                }
            } catch (Throwable t) {
                loge("SmoothZoomV2 init 失败: " + t);
            }
        }

        // 17c. 拍照预览分辨率上限
        if (cfgPhotoPreviewMaxW > 0) {
            try {
                if (PreviewSizeCap.init(this, lp.classLoader, cfgPhotoPreviewMaxW) > 0) {
                    countHook();

                }
            } catch (Throwable t) {
                loge("PreviewSizeCap init 失败: " + t);
            }
        }

        // 17b. 拖动变焦请求节流合并
        if (cfgZoomThrottle) {
            try {
                if (ZoomThrottle.init(this, lp.classLoader, true, cfgZoomThrottleMs) > 0) {
                    countHook();

                }
            } catch (Throwable t) {
                loge("ZoomThrottle init 失败: " + t);
            }
        }

        // 17. 变焦盘阻尼模式强制 DYNAMIC
        if (cfgZoomDamp) {
            try {
                if (ZoomDamping.init(this, lp.classLoader, true) > 0) {
                    countHook();

                }
            } catch (Throwable t) {
                loge("ZoomDamping init 失败: " + t);
            }
        }

        // 18. 传奇一瞬双摄虚化诊断与适配（默认关闭，按 config.conf 开关启用）
        try {
            LegendBokehFix.init(lp.classLoader);
        } catch (Throwable t) {
            loge("LegendBokehFix init 失败: " + t);
        }
    }

    // ==================== 焦段重映射 ====================

    /**
     * 相机底部焦段档位由 v2.y0 实例字段 d (float[]) 保存。
     * A(int) / B(L0$a) 是重新计算该字段的方法。
     *
     * 做法：hook 这两个方法，在它们执行后读取 this.d，
     *       应用重映射 + 剔除，再写回。
     */
    private void hookZoomRemap(ClassLoader cl) {
        if (zoomRemap.isEmpty() && zoomDrop.isEmpty()) {
            logi("[zoom] 未配置 zoom_remap / zoom_drop，跳过");
            return;
        }
        try {
            Class<?> c;
            try {
                c = XposedHelpers.findClass("v2.y0", cl);
            } catch (Throwable e) {
                loge("[zoom] v2.y0 类加载失败: " + e);
                return;
            }

            final XC_MethodHook fieldHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object self = param.thisObject;
                        if (self == null) return;
                        java.lang.reflect.Field f = null;
                        Class<?> k = self.getClass();
                        while (k != null && f == null) {
                            try { f = k.getDeclaredField("d"); }
                            catch (NoSuchFieldException e) { k = k.getSuperclass(); }
                        }
                        if (f == null) return;
                        f.setAccessible(true);
                        Object v = f.get(self);
                        if (!(v instanceof float[])) return;
                        float[] arr = (float[]) v;
                        float[] out = applyZoomRules(arr);
                        if (out != null) f.set(self, out);
                    } catch (Throwable t) {
                        loge("[zoom] 字段写入失败: " + t);
                    }
                }
            };

            int hooked = 0;

            // ★★ 最优先：hook com.android.camera.data.data.i.V(int, boolean)[F
            //    这是档位数组的最终来源（v2.y0.A() 里也是调它）
            try {
                Class<?> iCls = XposedHelpers.findClass("com.android.camera.data.data.i", cl);
                XposedHelpers.findAndHookMethod(iCls, "V", int.class, boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object r = param.getResult();
                                if (!(r instanceof float[])) return;
                                float[] out = applyZoomRules((float[]) r);
                                if (out != null) param.setResult(out);
                            }
                });
                countHook();

                logi("[zoom] 已 hook i.V(int,boolean)[F（最终源头）");
                hooked++;
            } catch (Throwable t) {
                loge("[zoom] i.V hook 失败: " + t);
            }

            // ★ 优先 hook com.android.camera.data.data.F.k()[F —— 档位数组的真正源头
            try {
                Class<?> fCls = XposedHelpers.findClass("com.android.camera.data.data.F", cl);
                XposedHelpers.findAndHookMethod(fCls, "k",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object r = param.getResult();
                                if (!(r instanceof float[])) return;
                                float[] out = applyZoomRules((float[]) r);
                                if (out != null) param.setResult(out);
                            }
                });
                logi("[zoom] 已 hook F.k()[F（源头）");
                hooked++;
            } catch (Throwable t) {
                loge("[zoom] F.k() hook 失败: " + t);
            }

            // hook A(int)
            try {
                XposedHelpers.findAndHookMethod(c, "A", int.class, fieldHook);
                logi("[zoom] 已 hook v2.y0.A(int)");
                hooked++;
            } catch (Throwable t) {
                logi("[zoom] A(int) hook 失败: " + t);
            }
            // hook B(Lv2/L0$a)
            try {
                Class<?> l0a = XposedHelpers.findClass("v2.L0$a", cl);
                XposedHelpers.findAndHookMethod(c, "B", l0a, fieldHook);
                logi("[zoom] 已 hook v2.y0.B(L0$a)");
                hooked++;
            } catch (Throwable t) {
                logi("[zoom] B(L0$a) hook 失败: " + t);
            }

            // 兜底：hookAllMethods 覆盖所有同名方法
            if (hooked == 0) {
                try {
                    java.util.Set<XC_MethodHook.Unhook> s1 =
                            XposedBridge.hookAllMethods(c, "A", fieldHook);
                    java.util.Set<XC_MethodHook.Unhook> s2 =
                            XposedBridge.hookAllMethods(c, "B", fieldHook);
                    hooked = (s1 == null ? 0 : s1.size()) + (s2 == null ? 0 : s2.size());
                    logi("[zoom] 兜底 hookAllMethods: " + hooked + " 个");
                } catch (Throwable t) {
                    loge("[zoom] 兜底 hook 失败: " + t);
                }
            }

            if (hooked == 0) {
                loge("[zoom] v2.y0.A/B 全部 hook 失败");
            }
        } catch (Throwable t) {
            loge("[zoom] hook 失败: " + t);
        }

        // 快捷焦段条（ZoomRatioToggleView）单独一套数据，必须额外处理
        hookZoomToggleView(cl);

        // 其他档位数据源（对照 XiaomiCamPort ZoomProbe 的 hook 点）
        hookZoomExtraSources(cl);
    }

    /**
     * 补齐其他档位数据源。
     *
     * 依据 XiaomiCamPort 0.11.6 的 ZoomProbe，除 data.i.V 之外还有：
     *   data.i.T(I,Z)[F        —— 真正的档位源（内部调 S(I) 取原始表）
     *   A3.g.h                 —— 档位源变体
     *   Il.d.d / Il.d          —— 档位源变体
     *   xiaomi...ZoomRatioToggleView.setZoomArray —— 小米版快捷条
     *
     * 注意：camport 里还有一个 pl.c.d()，但该类在 6.8.002090.2 中已不存在（类名漂移）。
     */
    private void hookZoomExtraSources(ClassLoader cl) {
        int ok = 0;

        // ── data.i.T(I,Z)[F ：真正的档位源，改返回值 ──
        try {
            Class<?> iCls = XposedHelpers.findClassIfExists(
                    "com.android.camera.data.data.i", cl);
            if (iCls != null) {
                XposedHelpers.findAndHookMethod(iCls, "T", int.class, boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object r = param.getResult();
                                if (!(r instanceof float[])) return;
                                float[] out = applyZoomRules((float[]) r);
                                if (out != null) param.setResult(out);
                            }
                });
                logi("[zoom] 已 hook i.T(I,Z)[F（真正档位源）");
                ok++;
            }
        } catch (Throwable t) {
            loge("[zoom] i.T hook 失败: " + t);
        }

        // ── 小米版快捷条 setZoomArray ──
        try {
            Class<?> miCls = XposedHelpers.findClassIfExists(
                    "com.xiaomi.camera.features.zoom.ui.view.toggle.ZoomRatioToggleView", cl);
            if (miCls != null) {
                for (final Method m : miCls.getDeclaredMethods()) {
                    if (!"setZoomArray".equals(m.getName())) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length != 1 || pts[0] != float[].class) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            mapArrayArg(param, 0);
                        }
                });
                    logi("[zoom] 已 hook 小米版 ZoomRatioToggleView.setZoomArray([F)");
                    ok++;
                    break;
                }
            }
        } catch (Throwable t) {
            loge("[zoom] setZoomArray hook 失败: " + t);
        }

        // ── A3.g.h ：档位源变体 ──
        ok += hookZoomSrcByScan(cl, "A3.g", "h");

        // ── Il.d ：档位源变体 ──
        ok += hookZoomSrcByScan(cl, "Il.d", "d");

        if (ok > 0) {
            hookCount += ok;
        }
        logi("[zoom] 额外档位源: 成功 " + ok + " 个");
    }

    /**
     * 通用：在指定类里找「无参/单参 + 返回 float[]」的方法并 hook 返回值。
     * 用于 A3.g.h、Il.d.d 这类混淆方法名。
     */
    private int hookZoomSrcByScan(ClassLoader cl, String className, String methodName) {
        int n = 0;
        try {
            Class<?> c = XposedHelpers.findClassIfExists(className, cl);
            if (c == null) {
                logi("[zoom] 类不存在，跳过: " + className);
                return 0;
            }
            for (final Method m : c.getDeclaredMethods()) {
                if (!methodName.equals(m.getName())) continue;
                if (m.getReturnType() != float[].class) continue;
                if (m.getParameterTypes().length > 2) continue;

                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (!(r instanceof float[])) return;
                        float[] out = applyZoomRules((float[]) r);
                        if (out != null) param.setResult(out);
                    }
                });
                logi("[zoom] 已 hook " + className + "." + methodName
                        + "(" + m.getParameterTypes().length + "参)[F");
                n++;
            }
        } catch (Throwable t) {
            loge("[zoom] " + className + "." + methodName + " hook 失败: " + t);
        }
        return n;
    }

    /**
     * 快捷焦段条（展开轮盘下方的 0.7 / 1 / 3.2 / 6.4 那一排）。
     *
     * 这个 View 不直接从 i.V() 取数，数组是从外部方法参数传进来的，
     * 所以只 hook i.V()/F.k() 时，收起状态的胶囊正常，展开后的快捷条仍是原值。
     *
     * 做法：在所有接收/返回 float[] 的入口上，对数组元素套用同一套
     *       重映射规则（applyZoomRules）。
     *
     * 参考点来自 XiaomiCamPort 0.11.6 的 ZoomProbe：
     *   u([FZZZ)[F            -> 返回
     *   v([FZZZZ)V            -> 参数0
     *   V([FZZZLFrameLayout;I)V -> 参数0
     *   g([F)V                -> 参数0（注意：此方法会反转数组，改完后不破坏其逻辑）
     *   m(IIZZ)F              -> 返回值（按下标取倍率）
     */
    private void hookZoomToggleView(ClassLoader cl) {
        try {
            final Class<?> cls = XposedHelpers.findClassIfExists(
                    "com.android.camera.ui.zoom.ZoomRatioToggleView", cl);
            if (cls == null) {
                loge("[zoom] 找不到 ZoomRatioToggleView，快捷条无法重映射");
                return;
            }

            int ok = 0;

            // ── u([FZZZ)[F ：返回数组 ──
            try {
                XposedHelpers.findAndHookMethod(cls, "u",
                        float[].class, boolean.class, boolean.class, boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object r = param.getResult();
                                if (!(r instanceof float[])) return;
                                float[] out = applyZoomRules((float[]) r);
                                if (out != null) param.setResult(out);
                            }
                });
                logi("[zoom] 已 hook ZoomRatioToggleView.u([FZZZ)[F");
                ok++;
            } catch (Throwable t) {
                loge("[zoom] u hook 失败: " + t);
            }

            // ── v([FZZZZ)V ：参数0 ──
            try {
                XposedHelpers.findAndHookMethod(cls, "v",
                        float[].class, boolean.class, boolean.class,
                        boolean.class, boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                mapArrayArg(param, 0);
                            }
                });
                logi("[zoom] 已 hook ZoomRatioToggleView.v([FZZZZ)V");
                ok++;
            } catch (Throwable t) {
                loge("[zoom] v hook 失败: " + t);
            }

            // ── V([FZZZLandroid/widget/FrameLayout;I)V ：参数0 ──
            try {
                XposedHelpers.findAndHookMethod(cls, "V",
                        float[].class, boolean.class, boolean.class,
                        boolean.class, android.widget.FrameLayout.class, int.class,
                        new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                mapArrayArg(param, 0);
                            }
                });
                logi("[zoom] 已 hook ZoomRatioToggleView.V([FZZZLFrameLayout;I)V");
                ok++;
            } catch (Throwable t) {
                loge("[zoom] V hook 失败: " + t);
            }

            // ── g([F)V ：参数0（静态方法，内部会反转数组）──
            try {
                XposedHelpers.findAndHookMethod(cls, "g",
                        float[].class,
                        new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                mapArrayArg(param, 0);
                            }
                });
                logi("[zoom] 已 hook ZoomRatioToggleView.g([F)V");
                ok++;
            } catch (Throwable t) {
                loge("[zoom] g hook 失败: " + t);
            }

            // ── m(IIZZ)F ：返回倍率，按最终表取档 ──
            try {
                XposedHelpers.findAndHookMethod(cls, "m",
                        int.class, int.class, boolean.class, boolean.class,
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    Object r = param.getResult();
                                    if (!(r instanceof Float)) return;
                                    float v = (Float) r;
                                    Float nv = zoomRemap.get(v);
                                    if (nv != null && Math.abs(nv - v) > 0.0001f) {
                                        param.setResult(nv);
                                        logi("[zoom] 快捷条倍率 " + v + " -> " + nv);
                                    }
                                } catch (Throwable t) {
                                    loge("[zoom] m 处理失败: " + t);
                                }
                            }
                });
                logi("[zoom] 已 hook ZoomRatioToggleView.m(IIZZ)F");
                ok++;
            } catch (Throwable t) {
                loge("[zoom] m hook 失败: " + t);
            }

            hookCount += ok;
            logi("[zoom] 快捷焦段条: 成功 " + ok + "/5");
        } catch (Throwable t) {
            loge("[zoom] hookZoomToggleView 失败: " + t);
        }
    }

    /**
     * 就地把第 idx 个参数（float[]）按 zoomRemap 改写。
     * 注意：直接修改原数组，不换引用，避免与调用方共享引用时的意外。
     */
    private void mapArrayArg(XC_MethodHook.MethodHookParam param, int idx) {
        try {
            if (param.args.length <= idx) return;
            Object a = param.args[idx];
            if (!(a instanceof float[])) return;

            float[] src = (float[]) a;
            float[] out = applyZoomRules(src);
            if (out == null) return;          // 无变化

            // 长度不同说明有剔除，直接换引用
            if (out.length != src.length) {
                param.args[idx] = out;
            } else {
                System.arraycopy(out, 0, src, 0, out.length);
            }
        } catch (Throwable t) {
            loge("[zoom] mapArrayArg 失败: " + t);
        }
    }

    // ==================== 档位循环修正 ====================

    /**
     * 修复"到最大档后继续点击，会在错误档位间乱跳"的问题。
     *
     * 原理：hook v2.y0.n(int)（返回当前倍率字符串），
     * 在 after 里用 zoomcycle_stops 计算"下一档"，替换返回值。
     *
     * 配置：
     *   legend.zoomcycle=1
     *   legend.zoomcycle_min=1.5
     *   legend.zoomcycle_modes=163
     *   legend.zoomcycle_stops=5,10,20
     */
    private void hookZoomCycle(ClassLoader cl) {
        try {
            Class<?> c;
            try {
                c = XposedHelpers.findClass("v2.y0", cl);
            } catch (Throwable e) {
                loge("[cycle] v2.y0 加载失败: " + e);
                return;
            }
            XposedHelpers.findAndHookMethod(c, "n", int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                int mode = (Integer) param.args[0];
                                if (!zoomCycleModes.isEmpty() && !zoomCycleModes.contains(mode)) return;

                                // 当前倍率
                                Object curObj = XposedHelpers.callMethod(
                                        param.thisObject, "getComponentValue", mode);
                                if (!(curObj instanceof String)) return;
                                float cur;
                                try {
                                    cur = Float.parseFloat(((String) curObj).trim());
                                } catch (Throwable t) { return; }
                                if (cur < zoomCycleMin) return;

                                // 下一档
                                float next = nextStop(cur);
                                if (next < 0) return;

                                String nextStr = fmtFloat(next);
                                String curStr = ((String) curObj).trim();
                                if (nextStr.equals(curStr)) return;

                                Object orig = param.getResult();
                                String origStr = orig == null ? "null" : String.valueOf(orig);
                                if (nextStr.equals(origStr)) return;

                                param.setResult(nextStr);
                                logi("[cycle] mode=" + mode + " cur=" + curStr
                                        + " orig=" + origStr + " -> " + nextStr);
                            } catch (Throwable t) {
                                loge("[cycle] 处理失败: " + t);
                            }
                        }
                });
            countHook();

            logi("[cycle] 已 hook v2.y0.n(int)，stops=" + zoomCycleStops);
        } catch (Throwable t) {
            loge("[cycle] hook 失败: " + t);
        }
    }

    /** 找列表里第一个比 cur 大的档位；没有则回到第一个 */
    private float nextStop(float cur) {
        for (float s : zoomCycleStops) {
            if (s > cur + 0.0001f) return s;
        }
        return zoomCycleStops.isEmpty() ? -1f : zoomCycleStops.get(0);
    }

    /** 浮点转字符串：整数不带小数点 */
    private String fmtFloat(float v) {
        if (Math.abs(v - Math.round(v)) < 0.0001f) {
            return String.valueOf((int) Math.round(v));
        }
        return String.valueOf(v);
    }

    // ==================== 专业模式长焦修复 ====================

    /**
     * 专业模式长焦修复（照抄 XiaomiCamPort 的 telefix）
     *
     * hook v6.f.q()I —— 返回 roleId。
     * 当返回 -1（找不到长焦）时，调对象自身的 K() 拿正确值替换。
     * 日志里 XiaomiCamPort 称之为 "(roleId23 ultraTele 5x)"。
     */
    private void hookProLensFix(ClassLoader cl) {
        try {
            Class<?> c;
            try {
                c = XposedHelpers.findClass("v6.e", cl);
            } catch (Throwable e) {
                loge("[telefix] 找不到 v6.e: " + e);
                return;
            }
            XposedHelpers.findAndHookMethod(c, "q",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object r = param.getResult();
                                int old = (r instanceof Number) ? ((Number) r).intValue() : -1;
                                if (old >= 0) return;   // 正常，不干预

                                Object self = param.thisObject;
                                if (self == null) return;

                                Object k = XposedHelpers.callMethod(self, "K");
                                if (!(k instanceof Number)) return;
                                int nv = ((Number) k).intValue();
                                if (nv < 0) return;

                                param.setResult(nv);
                                logi("[telefix] roleId " + old + " -> " + nv
                                        + " (ultraTele)");
                            } catch (Throwable t) {
                                loge("[telefix] 处理失败: " + t);
                            }
                        }
                });
            countHook();

            logi("[telefix] 已 hook v6.e.q()I（roleId 修正）");
        } catch (Throwable t) {
            loge("[telefix] hook 失败: " + t);
        }
    }

    /**
     * 闪光灯修复（flash.fix）
     *
     * 问题：18PM 相机在拍照（applyType=3/6）时，applyFlashMode 会把 final flashMode
     *      无条件改成 2（FLASH_MODE_TORCH 常亮），依赖 HAL 自己在曝光瞬间转成闪光脉冲。
     *      18 Pro Max 的 HAL 会转，15 Pro 的 HAL 不会 → 只闪一下、曝光时灯已灭。
     *
     * 修法：hook l9.z0.E1(int applyType, CaptureRequest.Builder) 的 after，
     *      当 applyType 是 3/6 且用户确实选了「开(3)」时，把 Builder 里的
     *      FLASH_MODE 从 TORCH(2) 改回 SINGLE(1)。
     *
     * 只改最终请求，不动相机内部状态，出错也只影响这一帧。
     */
    private static volatile android.hardware.camera2.CameraManager sCamMgr;
    private static volatile String sCamId;
    private static volatile long sTorchOffAt;

    private static volatile boolean sHdrU1Hooked = false;
    private static volatile long sLastHdrSetMs = 0L;
    private static volatile String sLastHdrVal = "off";
    private static volatile int sHdrAutoIconId = 0x7f08081d;
    private static volatile int sHdrAutoLabelId = 0x7f0806ec;
    private static volatile int sHdrNormalIconId = 0x7f0806ef;

    private void hookSmartScene(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("l9.g", cl, "R", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object res = param.getResult();
                    if (!(res instanceof Integer) || ((Integer) res) == 0) {
                        // 0x1 = 拍照智能场景, 0x4 = 录像智能场景
                        param.setResult(5);
                    }
                }
            });
            countHook();
            logi("[smart.scene] 已 hook l9.g.R() -> 5 (拍照+录像智能场景)");
        } catch (Throwable t) {
            loge("[smart.scene] hook l9.g.R() 失败: " + t);
        }
    }

    private void hookZoomSoundMute(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("E1.m4", cl, "h", float.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object idObj = param.args[1];
                    if (idObj instanceof Integer && ((Integer) idObj) == 8) {
                        param.setResult(null);
                    }
                }
            });
            countHook();
            logi("[zoom.sound.mute] 已拦截 E1.m4.h(float, int) soundId=8 (轮盘变焦刻度音效)");
        } catch (Throwable t) {
            loge("[zoom.sound.mute] hook E1.m4.h 失败: " + t);
        }
    }

    private void hookHdrOn(ClassLoader cl) {
        try {
            Class<?> hdrCls = XposedHelpers.findClass("r2.A", cl);
            de.robv.android.xposed.XposedBridge.hookAllConstructors(hdrCls, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sHdrU1Hooked) return;
                    sHdrU1Hooked = true;
                    try {
                        Class<?> peBHolder = XposedHelpers.findClass("Pe.b$b", cl);
                        Object inst = XposedHelpers.getStaticObjectField(peBHolder, "a");
                        Object feat = XposedHelpers.getObjectField(inst, "e");
                        if (feat != null) {
                            Class<?> c = feat.getClass();
                            java.lang.reflect.Method m = null;
                            while (c != null && m == null) {
                                try { m = c.getDeclaredMethod("U1"); } catch (NoSuchMethodException ignored) { c = c.getSuperclass(); }
                            }
                            if (m != null) {
                                de.robv.android.xposed.XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(Boolean.FALSE));
                                loge("[hdr] 已 hook " + c.getName() + ".U1() -> false");
                            } else {
                                loge("[hdr] 未找到 U1()");
                            }
                        }
                    } catch (Throwable t) {
                        loge("[hdr] hook U1 失败: " + t);
                    }
                }
            });
            countHook();

            loge("[hdr] 已 hook r2.A ctor (延迟 hook U1)");
            XposedHelpers.findAndHookMethod(hdrCls, "setComponentValue", int.class, String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                int mode = (Integer) param.args[0];
                                String next = (String) param.args[1];
                                String cur = (String) XposedHelpers.callMethod(param.thisObject, "getComponentValue", mode);
                                long now = System.currentTimeMillis();
                                if (now - sLastHdrSetMs < 80L) {
                                    param.args[1] = cur;
                                    return;
                                }
                                sLastHdrSetMs = now;
                                if ("auto".equals(cur) && "off".equals(next)) {
                                    param.args[1] = "normal";
                                } else if ("normal".equals(cur)) {
                                    param.args[1] = "off";
                                }
                                loge("[hdr] setComponentValue mode=" + mode + " " + cur + " -> " + param.args[1]);
                                sLastHdrVal = String.valueOf(param.args[1]);
                            } catch (Throwable t) {
                                loge("[hdr] setComponentValue err: " + t);
                            }
                        }
                });
            countHook();

            loge("[hdr] 已 hook r2.A.setComponentValue 三态循环");
            XposedHelpers.findAndHookMethod(hdrCls, "getValueSelectedShadowDrawable", int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                int mode = (Integer) param.args[0];
                                String cur = (String) XposedHelpers.callMethod(param.thisObject, "getComponentValue", mode);
                                if (!"normal".equals(cur) && !"on".equals(cur)) return;
                                android.app.Application app = android.app.AndroidAppHelper.currentApplication();
                                if (app == null) return;
                                android.content.res.Resources res = app.getResources();
                                int id = res.getIdentifier("ic_new_config_hdr_normal", "drawable", "com.android.camera");
                                if (id == 0) id = res.getIdentifier("ic_config_hdr_normal", "drawable", "com.android.camera");
                                if (id == 0) id = res.getIdentifier("ic_new_config_hdr_on", "drawable", "com.android.camera");
                                if (id != 0) param.setResult(id);
                            } catch (Throwable ignored) {}
                        }
                });
            countHook();


            Class<?> gCls = XposedHelpers.findClass("l9.g", cl);
            XposedHelpers.findAndHookMethod(hdrCls, "t", int.class, java.util.ArrayList.class, gCls,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                @SuppressWarnings("unchecked")
                                java.util.ArrayList<Object> list = (java.util.ArrayList<Object>) param.args[1];
                                if (list == null) return;
                                Object autoItem = null;
                                for (Object item : list) {
                                    if (item == null) continue;
                                    Object r = XposedHelpers.getObjectField(item, "r");
                                    if ("normal".equals(r) || "on".equals(r)) return;
                                    if ("auto".equals(r)) autoItem = item;
                                }
                                if (autoItem == null) return;
                                Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
                                java.lang.reflect.Field uf = unsafeCls.getDeclaredField("theUnsafe");
                                uf.setAccessible(true);
                                Object unsafe = uf.get(null);
                                Object onItem = unsafeCls.getMethod("allocateInstance", Class.class).invoke(unsafe, autoItem.getClass());
                                for (java.lang.reflect.Field f : autoItem.getClass().getDeclaredFields()) {
                                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                                    f.setAccessible(true);
                                    f.set(onItem, f.get(autoItem));
                                }
                                XposedHelpers.setObjectField(onItem, "r", "normal");
                                android.app.Application app = android.app.AndroidAppHelper.currentApplication();
                                if (app != null) {
                                    android.content.res.Resources res = app.getResources();
                                    int iconId = res.getIdentifier("ic_new_config_hdr_normal", "drawable", "com.android.camera");
                                    if (iconId == 0) iconId = res.getIdentifier("ic_config_hdr_normal", "drawable", "com.android.camera");
                                    if (iconId == 0) iconId = res.getIdentifier("ic_new_config_hdr_on", "drawable", "com.android.camera");
                                    if (iconId != 0) {
                                        XposedHelpers.setIntField(onItem, "c", iconId);
                                        XposedHelpers.setIntField(onItem, "f", iconId);
                                        XposedHelpers.setIntField(onItem, "g", iconId);
                                        XposedHelpers.setIntField(onItem, "h", iconId);
                                        XposedHelpers.setIntField(onItem, "k", iconId);
                                    }
                                    int strId = res.getIdentifier("pref_camera_hdr_entry_normal", "string", "com.android.camera");
                                    if (strId == 0) strId = res.getIdentifier("pref_camera_hdr_entry_on", "string", "com.android.camera");
                                    if (strId == 0) strId = res.getIdentifier("accessibility_hdr_on", "string", "com.android.camera");
                                    if (strId != 0) {
                                        XposedHelpers.setIntField(onItem, "l", strId);
                                    }
                                }
                                list.add(onItem);
                            } catch (Throwable t) {
                                loge("[hdr] t() err: " + t);
                            }
                        }
                });
            countHook();
            XposedHelpers.findAndHookMethod(android.widget.TextView.class, "setText",
                    CharSequence.class, android.widget.TextView.BufferType.class,
                    boolean.class, int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!"normal".equals(sLastHdrVal) && !"on".equals(sLastHdrVal)) return;
                            CharSequence cs = (CharSequence) param.args[0];
                            if (cs == null) return;
                            String s = cs.toString();
                            if (s.contains("HDR") && s.contains("自动")) {
                                param.args[0] = s.replace("自动", "强制开启");
                            }
                        }
                });
            countHook();
            XposedHelpers.findAndHookMethod(android.content.res.Resources.class, "getDrawable",
                    int.class, android.content.res.Resources.Theme.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!"normal".equals(sLastHdrVal) && !"on".equals(sLastHdrVal)) return;
                            int resId = (Integer) param.args[0];
                            if (resId == 0x7f0806ec) {
                                param.setResult(new android.graphics.drawable.ColorDrawable(0));
                            } else if (resId == 0x7f08081d) {
                                param.args[0] = 0x7f0806ef;
                            }
                        }
                });
            countHook();
        } catch (Throwable t) {
            loge("[hdr] hook 失败: " + t);
        }
    }

    private void hookMasterLiveFilter(ClassLoader cl) {
        try {
            Class<?> g0 = XposedHelpers.findClass("v2.g0", cl);
            XposedHelpers.findAndHookMethod(g0, "getItems", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        @SuppressWarnings("unchecked")
                        java.util.List<Object> list = (java.util.List<Object>) param.getResult();
                        if (list == null || list.isEmpty()) return;
                        java.util.List<Object> filtered = new java.util.ArrayList<>(list.size());
                        for (Object item : list) {
                            if (item == null) continue;
                            String s = String.valueOf(item);
                            Object val = null;
                            try { val = XposedHelpers.getObjectField(item, "p"); } catch (Throwable ignored) {}
                            String vs = val != null ? String.valueOf(val) : "";
                            if (s.contains("red_carpet") || vs.contains("red_carpet") || s.contains("红毯")) {
                                continue;
                            }
                            filtered.add(item);
                        }
                        if (filtered.size() != list.size()) {
                            param.setResult(filtered);
                        }
                    } catch (Throwable t) {
                        loge("[masterlive] filter err: " + t);
                    }
                }
            });
            countHook();

            loge("[masterlive] 已 hook v2.g0.getItems() 过滤红毯");
        } catch (Throwable t) {
            loge("[masterlive] hook 失败: " + t);
        }
    }

    private void hookLive4k(ClassLoader cl) {
        try {
            Class<?> c2m = XposedHelpers.findClass("com.android.camera.module.Camera2Module", cl);
            Class<?> obCls = XposedHelpers.findClass("m6.o$b", cl);
            final Object keyS = XposedHelpers.getStaticObjectField(obCls, "S");
            XposedHelpers.findAndHookMethod(c2m, "updateSizeResult", java.util.Map.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                @SuppressWarnings("unchecked")
                                java.util.Map<Object, android.util.Size> map =
                                        (java.util.Map<Object, android.util.Size>) param.args[0];
                                if (map == null) return;
                                android.util.Size orig = map.get(keyS);
                                if (orig == null || orig.getHeight() <= 0) return;
                                int w = orig.getWidth();
                                int h = orig.getHeight();
                                if (Math.max(w, h) >= 3840) return;
                                boolean port = w < h;
                                int lw = port ? h : w;
                                int lh = port ? w : h;
                                float r = (float) lw / (float) lh;
                                int tw, th;
                                if (Math.abs(r - (4f / 3f)) < 0.08f) {
                                    tw = 3840; th = 2880;
                                } else if (Math.abs(r - (16f / 9f)) < 0.08f) {
                                    tw = 3840; th = 2160;
                                } else if (Math.abs(r - 1f) < 0.08f) {
                                    tw = 2880; th = 2880;
                                } else {
                                    tw = 3840;
                                    th = Math.max(Math.round(3840f / r) & ~1, 2);
                                }
                                android.util.Size target = port ? new android.util.Size(th, tw) : new android.util.Size(tw, th);
                                map.put(keyS, target);
                                loge("[live4k] updateSizeResult S: " + orig + " -> " + target);
                            } catch (Throwable t) {
                                loge("[live4k] err: " + t);
                            }
                        }
                });
            countHook();

            loge("[live4k] 已 hook Camera2Module.updateSizeResult");
        } catch (Throwable t) {
            loge("[live4k] hook 失败: " + t);
        }
    }

    private void hookFlashFix(ClassLoader cl) {
        try {
            Class<?> z0 = XposedHelpers.findClass("l9.z0", cl);
            XposedHelpers.findAndHookMethod(z0, "y2",
                    XC_MethodReplacement.returnConstant(Boolean.FALSE));
            countHook();

            loge("[flash] 已 hook l9.z0.y2() -> false");
        } catch (Throwable t) {
            loge("[flash] hook y2 失败: " + t);
        }
    }


    /** 自己创建 CameraManager；cameraId 依次试 0/1/2 */
    private void ensureCamMgr(Object self) {
        if (sCamMgr != null) return;
        try {
            android.content.Context ctx = AndroidAppHelper.currentApplication();
            if (ctx == null) {
                loge("[flash] currentApplication 为 null");
                return;
            }
            sCamMgr = (android.hardware.camera2.CameraManager)
                    ctx.getSystemService(android.content.Context.CAMERA_SERVICE);
            if (sCamMgr != null) {
                try {
                    sCamId = sCamMgr.getCameraIdList()[0];
                } catch (Throwable t) {
                    sCamId = "0";
                }
            }
            loge("[flash] CameraManager=" + (sCamMgr != null) + " cameraId=" + sCamId);
        } catch (Throwable t) {
            loge("[flash] ensureCamMgr 失败: " + t);
        }
    }









    /** 对档位数组应用重映射 + 剔除 */
    private float[] applyZoomRules(float[] src) {
        List<Float> list = new ArrayList<>();
        for (float v : src) {
            Float nv = zoomRemap.get(v);
            float val = (nv != null) ? nv : v;
            if (zoomDrop.contains(val)) continue;
            list.add(val);
        }
        // 安全阀：全剔光了就放弃
        if (list.isEmpty()) {
            loge("[zoom] 剔除后为空，放弃本次修改");
            return null;
        }
        // 与原数组一致则不改
        if (list.size() == src.length) {
            boolean same = true;
            for (int i = 0; i < src.length; i++) {
                if (Math.abs(src[i] - list.get(i)) > 0.0001f) { same = false; break; }
            }
            if (same) return null;
        }
        float[] out = new float[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        StringBuilder sb = new StringBuilder("[zoom] 档位: ");
        for (float v : src) sb.append(v).append(" ");
        sb.append("-> ");
        for (float v : out) sb.append(v).append(" ");
        logi(sb.toString());
        return out;
    }

    // ==================== 拦截退出消息 ====================

    /**
     * 相机在「APK 版本与机型不匹配」时会向 ActivityBase 的 Handler 发送
     * msg.what == 11，挂上 CameraExitHint 并在 3 秒后 finish()。
     *
     * 本 hook 拦截这些 what 值，直接跳过处理，退出链路就断了。
     */
    private void hookBlockMsg(ClassLoader cl) {
        try {
            Class<?> c;
            try {
                c = XposedHelpers.findClass("com.android.camera.a$c", cl);
            } catch (Throwable e) {
                loge("[blockmsg] 找不到 a$c: " + e);
                return;
            }
            XposedHelpers.findAndHookMethod(c, "handleMessage",
                    android.os.Message.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                android.os.Message msg = (android.os.Message) param.args[0];
                                if (msg == null) return;
                                if (blockMsgSet.contains(msg.what)) {
                                    param.setResult(null);   // 直接吞掉
                                    logi("[blockmsg] 已拦截 msg.what=" + msg.what);
                                }
                            } catch (Throwable t) {
                                loge("[blockmsg] 处理失败: " + t);
                            }
                        }
                });
            countHook();

            logi("[blockmsg] 已 hook a$c.handleMessage，拦截 " + blockMsgSet);
        } catch (Throwable t) {
            loge("[blockmsg] hook 失败: " + t);
        }
    }

    // ==================== 自定义水印机型 ====================

    /**
     * 水印机型名的真实来源：
     *   WmGalleryPreference 构造时：
     *     w0 (deviceLogo) = Pe.b.z()
     *     x0 (deviceName) = Pe.b.A()
     *   然后 L4.g 调 watermark/a.J0(w0, x0, Pe.c.b())
     *   最终渲染进水印。
     *
     * Pe.b.A() 内部是 return x()[1]，x() 根据 Pe.c.a（设备标识）选配置。
     * 所以直接 hook A() 最干净。
     */
    private void hookWatermarkName(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("Pe.b", cl);
            XposedHelpers.findAndHookMethod(c, "A", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (cfgWatermarkName != null && !cfgWatermarkName.isEmpty()) {
                        if (!cfgWatermarkName.equals(param.getResult())) {
                            logi("[wm] 机型名 " + param.getResult() + " -> " + cfgWatermarkName);
                            param.setResult(cfgWatermarkName);
                        }
                    }
                }
            });
            countHook();

            logi("[wm] 已 hook Pe.b.A()，机型 = " + cfgWatermarkName);
        } catch (Throwable t) {
            loge("[wm] hook 失败: " + t);
        }
    }

    /**
     * 水印品牌 logo：Pe.b.z() 返回 String（内部取 x()[0]），
     * 该值被作为 deviceLogo 传给 watermark/a.J0(w0, x0, ...)，
     * 相机据此查找对应的品牌图。填错或不存在会查不到图。
     * 可选值即相机内置资源名：XIAOMI / Redmi / POCO
     *
     * 配置：watermark.brand（留空 = 不改动，用相机原生品牌）
     */
    private void hookWatermarkBrand(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("Pe.b", cl);
            XposedHelpers.findAndHookMethod(c, "z", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (cfgWatermarkBrand != null && !cfgWatermarkBrand.isEmpty()) {
                        if (!cfgWatermarkBrand.equals(param.getResult())) {
                            logi("[wm] 品牌 [" + param.getResult() + "] -> [" + cfgWatermarkBrand + "]");
                            param.setResult(cfgWatermarkBrand);
                        }
                    }
                }
            });
            countHook();

            logi("[wm] 已 hook Pe.b.z()，品牌 = " + cfgWatermarkBrand);
        } catch (Throwable t) {
            loge("[wm] 品牌 hook 失败: " + t);
        }
    }

    // ==================== 模式可见性（enable_mode / disable_mode） ====================

    /**
     * 强制显示 / 隐藏相机模式。
     *
     * 原理：每个模式类（*ModuleEntry）都有 support() 方法，相机用它决定
     * 是否在菜单里展示该模式。把 support() 强制返回 true/false 即可。
     *
     * 配置（可在 config.conf 中写多行）：
     *   enable_mode=com.android.camera.features.mode.xxx.XxxModuleEntry
     *   disable_mode=com.android.camera.features.mode.yyy.YyyModuleEntry
     */
    private void hookModeVisibility(ClassLoader cl) {
        if (enableModes.isEmpty() && disableModes.isEmpty()) {
            logi("[mode] 未配置 enable_mode / disable_mode，跳过");
            return;
        }
        int ok = 0, bad = 0;
        for (final String cls : enableModes) {
            if (hookOneMode(cl, cls, true)) ok++; else bad++;
        }
        for (final String cls : disableModes) {
            if (hookOneMode(cl, cls, false)) ok++; else bad++;
        }
        hookCount += ok;
        logi("[mode] 模式可见性: 成功 " + ok + " 个 / 失败 " + bad + " 个（共 "
                + (enableModes.size() + disableModes.size()) + "）");
    }

    private boolean hookOneMode(ClassLoader cl, final String className, final boolean forceShow) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(className, cl);
            if (c == null) {
                loge("[mode] 类不存在: " + className);
                return false;
            }
            XposedHelpers.findAndHookMethod(c, "support",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            param.setResult(forceShow);
                        }
                });
            logi("[mode] " + (forceShow ? "强制显示" : "强制隐藏") + " "
                    + shortName(className) + " -> " + forceShow);
            return true;
        } catch (Throwable t) {
            loge("[mode] hook 失败 " + className + ": " + t);
            return false;
        }
    }

    private String shortName(String cls) {
        int i = cls.lastIndexOf('.');
        return i >= 0 ? cls.substring(i + 1) : cls;
    }

    // ==================== 片门全开（OpenGate）解锁 ====================

    /**
     * OpenGate 即"片门全开"：全传感器读出 4096x3072 录像，不做裁切。
     *
     * 菜单选项由 r2.T 构建，条件为 l9.h.L4(l9.g) 返回 true。
     * L4 内部读相机特性（HAL），本机返回 false => 选项不出现。
     *
     * 本 hook 强制 L4 为 true，让 open_gate 选项出现在画幅菜单里。
     * 注意：选项出现不代表 HAL 能真出 4096x3072 视频流，需实测。
     */
    private void hookOpenGate(ClassLoader cl) {
        String[] candidates = {"l9.h", "l9.1.h.1"};
        for (String cn : candidates) {
            try {
                Class<?> c = XposedHelpers.findClassIfExists(cn, cl);
                if (c == null) continue;
                int n = 0;
                for (final Method m : c.getDeclaredMethods()) {
                    if (!"L4".equals(m.getName())) continue;
                    if (m.getReturnType() != boolean.class) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length != 1) continue;
                    XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(MethodHookParam param) {
                            return true;
                        }
                });
                    countHook();

                    logi("[og] 已 hook " + cn + ".L4(" + pts[0].getName() + ")Z -> true");
                    n++;
                }
                if (n > 0) return;
            } catch (Throwable t) {
                loge("[og] hook " + cn + " 失败: " + t);
            }
        }
        loge("[og] 所有候选类都没 hook 上 L4");
    }

    // ==================== AI水印闸门 ====================

    /**
     * 强制 Pe.b.h2() 返回 true。
     *
     * 原逻辑（LM1/b.c(int) 开头）：
     *   if (!Pe.b.j) {
     *       if (!Pe.b.h2()) {
     *           if (!xxx.S3()) return 空列表;   // <- 崩在这之后
     *       }
     *   }
     *
     * h2() 内部：T4()（混淆类里的机型判断）+ 地区判断（IN/CN）。
     * 直接改返回值，绕开机型白名单。
     */
    private void hookAiWatermark(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("Pe.b", cl);
            if (c == null) {
                loge("[aiwm] 找不到 Pe.b");
                return;
            }
            int count = 0;
            for (final Method m : c.getDeclaredMethods()) {
                if (!"h2".equals(m.getName())) continue;
                if (m.getReturnType() != boolean.class) continue;
                if (m.getParameterTypes().length != 0) continue;

                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object old = param.getResult();
                        param.setResult(true);
                        if (!Boolean.TRUE.equals(old)) {
                            logi("[aiwm] Pe.b.h2(): " + old + " -> true");
                        }
                    }
                });
                countHook();

                logi("[aiwm] 已 hook Pe.b.h2() -> true");
                count++;
            }
            if (count == 0) {
                loge("[aiwm] Pe.b.h2() 未找到");
            }

            // 诊断：观察水印列表构建结果
            hookWatermarkListDiagnose(cl);

        } catch (Throwable t) {
            loge("[aiwm] hook 失败: " + t);
        }
    }

    /** 诊断用：记录 LM1.b.c(int) 返回的列表大小 */
    private void hookWatermarkListDiagnose(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("M1.b", cl);
            if (c == null) {
                logi("[aiwm] 找不到 M1.b（诊断跳过）");
                return;
            }
            for (final Method m : c.getDeclaredMethods()) {
                if (!"c".equals(m.getName())) continue;
                if (m.getParameterTypes().length != 1) continue;
                if (m.getParameterTypes()[0] != int.class) continue;
                if (!java.util.ArrayList.class.isAssignableFrom(m.getReturnType())) continue;

                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        int size = -1;
                        try {
                            size = (Integer) r.getClass().getMethod("size").invoke(r);
                        } catch (Throwable ignored) {}
                        logi("[aiwm] getWatermarkByType(" + param.args[0] + ") size=" + size);
                    }
                });
                logi("[aiwm] 已挂诊断 M1.b.c(int)");
                return;
            }
        } catch (Throwable t) {
            logi("[aiwm] 诊断 hook 失败: " + t);
        }
    }

    // ==================== d1 Surface 重建限次 ====================

    /**
     * 症状：红毯运镜卡死（buffer 耗尽）、按快门 onCameraException(0x101)。
     * 根因：U5() → t$a.run() → l9.z0.d1() 每次重建 Surface/ImageReader，
     *       每 2 秒一次，导致 buffer 耗尽 + setRepeatingBurst 时 Surface 不在会话里。
     * 修法：限制 d1 调用次数，前 N 次放行（初始化），之后跳过。
     */
    private void hookD1(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("l9.z0", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [D1] 找不到 l9.z0");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if (!"d1".equals(mm.getName())) continue;
                Class<?>[] pt = mm.getParameterTypes();
                if (pt.length == 3
                        && pt[0].getName().equals("android.view.Surface")) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [D1] 找不到 l9.z0.d1(Surface,Gm/u,Handler)");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        long now = System.currentTimeMillis();
                        if (now - d1Last > 10000L) d1Count = 0;
                        d1Last = now;
                        d1Count++;
                        if (d1Count > cfgD1Pass) {
                            param.setResult(null);
                            XposedBridge.log(TAG + " [D1] 第" + d1Count + "次，跳过 d1");
                        } else {
                            XposedBridge.log(TAG + " [D1] 第" + d1Count + "次，放行 d1");
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [D1] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [D1] 已 hook l9.z0.d1，前 " + cfgD1Pass + " 次放行");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [D1] hook 失败: " + t);
        }
    }

    // ==================== isDoingAction 超时解锁 ====================

    /**
     * 症状：按快门后卡死，全部按钮失效，但预览 60fps、旋转正常。
     * 原因：CameraSnapView 按下时 sendEmptyMessageDelayed(2, 600ms)，
     *       抬起/结束后本该 removeMessages(2)，但没撤掉，
     *       导致 hasMessages(2) 永远 true → isDoingAction() 永远 true → 界面锁死。
     * 修法：isDoingAction() 连续返回 true 超过 1 秒后，强制返回 false 解锁。
     */
    private void hookIsDoingAction(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.camera.features.mode.masterlive.MasterLiveModule", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [UNLOCK] 找不到 MasterLiveModule");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("isDoingAction".equals(mm.getName())
                        && mm.getParameterTypes().length == 0
                        && mm.getReturnType() == boolean.class) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [UNLOCK] 找不到 isDoingAction()Z");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        boolean r = (Boolean) param.getResult();
                        if (!r) {
                            doingSince = 0L;
                            return;
                        }
                        long now = System.currentTimeMillis();
                        if (doingSince == 0L) {
                            doingSince = now;
                        } else if (now - doingSince > cfgUnlockTimeout) {
                            param.setResult(false);
                            XposedBridge.log(TAG + " [UNLOCK] isDoingAction 超过 "
                                    + (now - doingSince) + "ms，强制返回 false");
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [UNLOCK] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [UNLOCK] 已 hook isDoingAction");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [UNLOCK] hook 失败: " + t);
        }
    }

    // ==================== Handler what=2 监控 ====================

    /** 监控 Handler.sendEmptyMessageDelayed，记录 what=2 的调用堆栈与延迟 */
    private void hookHandlerMsg(ClassLoader cl) {
        try {
            Class<?> c = Class.forName("android.os.Handler", false, cl);
            Method m = c.getDeclaredMethod("sendEmptyMessageDelayed", int.class, long.class);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        int what = (Integer) param.args[0];
                        long delay = (Long) param.args[1];
                        // 只关心小 what 值且 delay 在 0-10000ms 之间（录像定时器特征）
                        if (what > 16) return;
                        if (delay < 0 || delay > 15000) return;
                        handlerCount++;
                        StringBuilder sb = new StringBuilder();
                        sb.append("[HDBG] #").append(handlerCount)
                          .append(" what=").append(what)
                          .append(" delay=").append(delay).append("ms")
                          .append(" main=").append(android.os.Looper.myLooper()
                                  == android.os.Looper.getMainLooper());
                        StackTraceElement[] st = Thread.currentThread().getStackTrace();
                        int limit = Math.min(st.length, 16);
                        for (int i = 4; i < limit; i++) {
                            sb.append(" | ").append(st[i].getClassName())
                              .append(".").append(st[i].getMethodName())
                              .append(":").append(st[i].getLineNumber());
                        }
                        XposedBridge.log(TAG + " " + sb);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [HDBG] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [HDBG] 已 hook Handler.sendEmptyMessageDelayed");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [HDBG] hook 失败: " + t);
        }
    }

    // ==================== trampoline 堆栈诊断 ====================

    /** hook updatePreferenceTrampoline(int[])，包含 49 时打印调用堆栈 */
    private void hookPrefTrampoline(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("com.android.camera.module.t", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [TRAMDBG] 找不到 module.t");
                return;
            }
            int n = 0;
            for (Method mm : c.getDeclaredMethods()) {
                if (!"updateParameters".equals(mm.getName())) continue;
                XposedBridge.hookMethod(mm, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            boolean has49 = false;
                            for (Object a : param.args) {
                                if (a instanceof int[]) {
                                    for (int v : (int[]) a) {
                                        if (v == 49) { has49 = true; break; }
                                    }
                                }
                            }
                            if (!has49) return;
                            tramCount++;
                            StringBuilder sb = new StringBuilder();
                            sb.append("[TRAMDBG] #").append(tramCount)
                              .append(" 含49 线程=").append(Thread.currentThread().getName())
                              .append(" main=").append(android.os.Looper.myLooper()
                                      == android.os.Looper.getMainLooper());
                            StackTraceElement[] st = Thread.currentThread().getStackTrace();
                            int limit = Math.min(st.length, 22);
                            for (int i = 3; i < limit; i++) {
                                sb.append(" | ").append(st[i].getClassName())
                                  .append(".").append(st[i].getMethodName())
                                  .append(":").append(st[i].getLineNumber());
                            }
                            XposedBridge.log(TAG + " " + sb);
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + " [TRAMDBG] err " + t);
                        }
                    }
                });
                n++;
            }
            if (n == 0) XposedBridge.log(TAG + " [TRAMDBG] 找不到 updateParameters");
            else {
                hookCount++;
                XposedBridge.log(TAG + " [TRAMDBG] 已 hook " + n + " 个 updateParameters");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [TRAMDBG] hook 失败: " + t);
        }
    }

    // ==================== consumePreference 诊断 ====================

    /** 记录 MasterLiveModule.consumePreference(int) 收到的 key 和间隔 */
    private void hookConsumePref(ClassLoader cl) {
        sCl = cl;
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.camera.features.mode.masterlive.MasterLiveModule", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [PREFDBG] 找不到 MasterLiveModule");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("consumePreference".equals(mm.getName())
                        && mm.getParameterTypes().length == 1
                        && mm.getParameterTypes()[0] == int.class) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [PREFDBG] 找不到 consumePreference(I)");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        int key = (Integer) param.args[0];
                        long now = System.currentTimeMillis();
                        long gap = (lastPrefTime == 0L) ? 0L : (now - lastPrefTime);
                        lastPrefTime = now;
                        prefCount++;
                        boolean main = (android.os.Looper.myLooper()
                                == android.os.Looper.getMainLooper());
                        XposedBridge.log(TAG + " [PREFDBG] #" + prefCount
                                + " key=" + key + "(0x" + Integer.toHexString(key) + ")"
                                + " gap=" + gap + "ms main=" + main);
                        if (key == 49) {
                            String tp = "?";
                            try {
                                Object self = param.thisObject;
                                Object comp = XposedHelpers.callStaticMethod(
                                        XposedHelpers.findClass("g2.a", sCl), "j");
                                Object g0 = XposedHelpers.callMethod(comp, "x",
                                        XposedHelpers.findClass("v2.g0", sCl));
                                Object t = XposedHelpers.getObjectField(g0, "e");
                                if (t != null) tp = String.valueOf(t);
                            } catch (Throwable ignored) {}
                            XposedBridge.log(TAG + " [PREFDBG] key=49 触发 type=" + tp
                                    + " block49=" + cfgBlock49);
                            long now49 = System.currentTimeMillis();
                            if (now49 - key49Last > 10000L) {
                                key49Count = 0;
                                XposedBridge.log(TAG + " [PREFDBG] 距上次 >10s，重置 key49 计数");
                            }
                            key49Last = now49;
                            key49Count++;
                            if (cfgBlock49) {
                                if (key49Count <= cfg49PassCount) {
                                    XposedBridge.log(TAG + " [PREFDBG] 第" + key49Count
                                            + "次放行 key=49 (type=" + tp + ")");
                                } else {
                                    param.setResult(Boolean.TRUE);
                                    XposedBridge.log(TAG + " [PREFDBG] 第" + key49Count
                                            + "次拦截 key=49 (type=" + tp + ")");
                                }
                            }
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [PREFDBG] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [PREFDBG] 已 hook MasterLiveModule.consumePreference");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [PREFDBG] hook 失败: " + t);
        }
    }

    // ==================== 编码器诊断 ====================

    /** 监控 Gm.o.run()（编码器构建任务），记录耗时、异常、结果 */
    private void hookEncoderDebug(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("Gm.o", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [ENCDBG] 找不到 Gm.o");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("run".equals(mm.getName()) && mm.getParameterTypes().length == 0) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [ENCDBG] 找不到 Gm.o.run()");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                private final ThreadLocal<Long> t0 = new ThreadLocal<>();
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    t0.set(System.currentTimeMillis());
                    if (cfgEncRate) {
                        long now = System.currentTimeMillis();
                        long d = now - lastEncRun;
                        if (d < cfgEncRateMs) {
                            param.setResult(null);
                            XposedBridge.log(TAG + " [ENCDBG] 限频跳过 run() (距上次 " + d + "ms)");
                            return;
                        }
                        lastEncRun = now;
                    }
                }
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Long st = t0.get();
                        long dur = (st == null) ? -1 : (System.currentTimeMillis() - st);
                        encCount++;
                        Throwable th = param.getThrowable();
                        XposedBridge.log(TAG + " [ENCDBG] #" + encCount
                                + " run() 耗时=" + dur + "ms"
                                + (th != null ? (" 抛异常=" + th) : " 正常返回"));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [ENCDBG] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [ENCDBG] 已 hook Gm.o.run()");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [ENCDBG] hook 失败: " + t);
        }
    }

    // ==================== c6 诊断 ====================

    /** 只记录 Gm.t.c6(Sh.t) 的调用时间/线程/间隔，不改变行为 */
    private void hookC6Debug(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("Gm.t", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [C6DBG] 找不到 Gm.t");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("c6".equals(mm.getName()) && mm.getParameterTypes().length == 1) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [C6DBG] 找不到 Gm.t.c6(1参)");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        long now = System.currentTimeMillis();
                        long gap = (lastC6Time == 0L) ? 0L : (now - lastC6Time);
                        lastC6Time = now;
                        c6Count++;
                        boolean main = (android.os.Looper.myLooper()
                                == android.os.Looper.getMainLooper());
                        XposedBridge.log(TAG + " [C6DBG] #" + c6Count
                                + " gap=" + gap + "ms"
                                + " thread=" + Thread.currentThread().getName()
                                + " main=" + main);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [C6DBG] err " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [C6DBG] 已 hook Gm.t.c6");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [C6DBG] hook 失败: " + t);
        }
    }

    // ==================== 实况运镜 尺寸固定 ====================

    /**
     * 症状：进入红毯运镜后，日志每 2 秒出现一次
     *   createImageReader eis 1792x1008, maxImages = 34
     * 且 srcSize 在 1920x1080 / 1080x1920 之间反复横跳 → 每次重建泄漏 34 个 buffer
     * → ImageReader_JNI: Unable to acquire a buffer item → 出帧 0.96fps
     *
     * 根因（cam2090 反编译 smali_classes8/Gm/t.smali）：
     *   .method public final D2()Landroid/util/Size;
     *     ... mLoadStreamSizeBase.F.get(Lm6/o$b;->S) 取到 Size
     *     new-instance Size
     *     invoke-virtual getHeight()   ← 先取高
     *     invoke-virtual getWidth()    ← 再取宽  → 宽高对调，变竖屏
     *
     * 修法：hook D2()，执行后把返回的 Size 宽高换回来（保持横屏），尺寸就稳定了。
     */
    private void hookLiveShotSize(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("Gm.t", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [SIZEDBG] 找不到 Gm.t");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("D2".equals(mm.getName())
                        && mm.getParameterTypes().length == 0
                        && mm.getReturnType().getName().equals("android.util.Size")) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                XposedBridge.log(TAG + " [SIZEDBG] 找不到 Gm.t.D2()Size");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object r = param.getResult();
                        if (!(r instanceof android.util.Size)) return;
                        android.util.Size sz = (android.util.Size) r;
                        if (sz.getWidth() >= sz.getHeight()) return; // 已经是横屏
                        android.util.Size fixed = new android.util.Size(sz.getHeight(), sz.getWidth());
                        param.setResult(fixed);
                        XposedBridge.log(TAG + " [SIZEDBG] D2 转回横屏 " + sz + " -> " + fixed);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " [SIZEDBG] D2 异常: " + t);
                    }
                }
            });
            hookCount++;
            XposedBridge.log(TAG + " [SIZEDBG] 已 hook Gm.t.D2()");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [SIZEDBG] hook 失败: " + t);
        }
    }

    // ==================== 实况运镜 帧率上限 ====================

    /**
     * 红毯运镜需要 120fps，但实际出帧只有 0.96fps。
     * 在 CaptureRequest 构建阶段把 CONTROL_AE_TARGET_FPS_RANGE 压到 30fps。
     *
     * 依据（cam2090 反编译，smali_classes3/l9.1/n0.1.smali）：
     *   .method public static d0(Landroid/hardware/camera2/CaptureRequest$Builder;Ll9/j0;)V
     *     iget-object p1, p1, Ll9/j0;->f:Landroid/util/Range;   // 读出 fpsRange
     *     log "applyFpsRange: fpsRange = "
     *     invoke-static {p0, CONTROL_AE_TARGET_FPS_RANGE, p1, v1}, Lia/D0;->c(...)
     *   所以 hook d0，把 j0.f 换成 [30,30] 即可。
     */
    private void hookFpsRange(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("l9.n0", cl);
            if (c == null) {
                XposedBridge.log(TAG + " [FPSDBG] " + "找不到 l9.n0");
                return;
            }
            int n = 0;
            for (Method mm : c.getDeclaredMethods()) {
                if (!"d0".equals(mm.getName())) continue;
                Class<?>[] pt = mm.getParameterTypes();
                if (pt.length != 2
                        || !pt[0].getName().equals("android.hardware.camera2.CaptureRequest$Builder")) continue;
                final Class<?> cfgCls = pt[1];
                XposedBridge.hookMethod(mm, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object cfg = param.args[1];
                            if (cfg == null) return;
                            Object r = XposedHelpers.getObjectField(cfg, "f");
                            if (!(r instanceof android.util.Range)) return;
                            android.util.Range<?> rg = (android.util.Range<?>) r;
                            int up = ((Number) rg.getUpper()).intValue();
                            int low = ((Number) rg.getLower()).intValue();
                            if (up <= cfgFpsCapValue) return;
                            android.util.Range<Integer> nr =
                                    new android.util.Range<>(Math.min(low, cfgFpsCapValue), cfgFpsCapValue);
                            XposedHelpers.setObjectField(cfg, "f", nr);
                            XposedBridge.log(TAG + " [FPSDBG] " + "d0 压帧率 " + rg + " -> " + nr);
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + " [FPSDBG] " + "d0 异常: " + t);
                        }
                    }
                });
                n++;
                XposedBridge.log(TAG + " [FPSDBG] " + "已 hook l9.n0.d0 参数=" + pt[0].getSimpleName() + "," + pt[1].getName());
            }
            if (n == 0) XposedBridge.log(TAG + " [FPSDBG] " + "没找到 l9.n0.d0");
            else hookCount++;
        } catch (Throwable t) {
            XposedBridge.log(TAG + " [FPSDBG] " + "hook 失败: " + t);
        }
    }

    // ==================== 实况运镜 超清互斥拦截 ====================

    /**
     * 实况运镜（mode 231）进入时，Camera2Module.updateSuperResolution() 会触发
     * MutexModeManager.e(2)（打印 "setMutexMode 2"），紧接着 HAL 抛 onCameraException
     * -> 首次进入崩溃 / 二次进入卡死且拍不了。
     * 这里在 mode 231 时直接跳过 updateSuperResolution()，从源头断开超清互斥。
     *
     * 依据（cam2090 反编译）：
     *   E1/n4.1.smali .method e(I)V  -> 打印 "setMutexMode " + mode
     *   Camera2Module.smali .method public updateSuperResolution()V -> 调用它
     */
    private void hookMutexMode(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.camera.module.Camera2Module", cl);
            if (c == null) {
                loge("[lockmutex] 找不到 Camera2Module");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("updateSuperResolution".equals(mm.getName())
                        && mm.getParameterTypes().length == 0) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                loge("[lockmutex] 找不到 updateSuperResolution()");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object self = param.thisObject;
                    if (self == null) return;
                    int mode = -1;
                    try {
                        Object mo = XposedHelpers.callMethod(self, "getModuleIndex");
                        if (mo instanceof Integer) mode = (Integer) mo;
                    } catch (Throwable ignored) {}
                    if (mode != 231) return;
                    logiTag("lockmutex", "mode231 跳过 updateSuperResolution: " + self.getClass().getName());
                    param.setResult(null);
                }
            });
            hookCount++;
            logi("[lockmutex] 已 hook Camera2Module.updateSuperResolution()");
        } catch (Throwable t) {
            loge("[lockmutex] hook 失败: " + t);
        }
    }

    // ==================== RAW 回调类型 ====================

    private void hookRawCallbackType(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.camera.module.Camera2Module", cl);
            if (c == null) {
                loge("[raw] 找不到 Camera2Module");
                return;
            }
            Method m = null;
            for (Method mm : c.getDeclaredMethods()) {
                if ("getRawCallbackType".equals(mm.getName())
                        && mm.getParameterTypes().length == 0
                        && mm.getReturnType() == int.class) {
                    m = mm;
                    break;
                }
            }
            if (m == null) {
                loge("[raw] 找不到 getRawCallbackType()I");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object self = param.thisObject;
                    if (self == null) {
                        logi("[raw] getRawCallbackType 被调用(this=null)");
                        return;
                    }
                    String cls = self.getClass().getName();
                    logi("[raw] getRawCallbackType 调用者=" + cls + " 原值=" + param.getResult());
                    // 诊断模式：记录所有调用，并对传奇一瞬强制设置
                    if (cls.toLowerCase().contains("legendary")) {
                        param.setResult(cfgRawType);
                        logi("[raw]   -> 强制设为 0x" + Integer.toHexString(cfgRawType));
                    }
                }
            });
            logi("[raw] 已 hook Camera2Module.getRawCallbackType()，传奇一瞬返回 0x"
                    + Integer.toHexString(cfgRawType));
        } catch (Throwable t) {
            loge("[raw] hook 失败: " + t);
        }
    }

    /**
     * 绕过 updateCameraConfig() 里的强制归零：
     * 当 mLoadStreamSizeBase.y == null 时，相机把 mRawCallbackType 抹回 0。
     * 这里在 updateCameraConfig() 执行后，以及 startPreview() 执行前，
     * 直接把字段写回你想要的值。
     */
    private void hookForceRawField(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.camera.module.Camera2Module", cl);
            if (c == null) {
                loge("[rawfield] 找不到 Camera2Module");
                return;
            }

            XC_MethodHook setter = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    forceRawField(param.thisObject);
                }
            };

            // updateCameraConfig 是私有方法，执行完立刻写回
            try {
                Method upd = c.getDeclaredMethod("updateCameraConfig");
                upd.setAccessible(true);
                XposedBridge.hookMethod(upd, setter);
                logi("[rawfield] 已 hook updateCameraConfig()");
            } catch (Throwable t) {
                loge("[rawfield] updateCameraConfig hook 失败: " + t);
            }

            // startPreview 之前再补一次
            try {
                Method sp = c.getDeclaredMethod("startPreview");
                sp.setAccessible(true);
                XposedBridge.hookMethod(sp, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        forceRawField(param.thisObject);
                    }
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        forceRawField(param.thisObject);
                    }
                });
                logi("[rawfield] 已 hook startPreview()");
            } catch (Throwable t) {
                loge("[rawfield] startPreview hook 失败: " + t);
            }
        } catch (Throwable t) {
            loge("[rawfield] 初始化失败: " + t);
        }
    }

    /** 把实例的 mRawCallbackType 强制写成 cfgRawType，并补上 RAW 尺寸 */
    private void forceRawField(Object module) {
        if (module == null) return;
        String cls = module.getClass().getName();
        if (!cls.toLowerCase().contains("legendary")) return;

        // 先补 RAW 尺寸（mLoadStreamSizeBase.y），否则 HAL 会 abort
        fillRawSize(module);

        // 强制 operation mode（测试 HAL 白名单）
        if (cfgOpMode != 0) {
            forceOpMode(module);
        }

        try {
            java.lang.reflect.Field f = null;
            Class<?> k = module.getClass();
            while (k != null && f == null) {
                try {
                    f = k.getDeclaredField("mRawCallbackType");
                } catch (NoSuchFieldException ignore) {
                    k = k.getSuperclass();
                }
            }
            if (f == null) {
                loge("[rawfield] 找不到 mRawCallbackType 字段");
                return;
            }
            f.setAccessible(true);
            int old = f.getInt(module);
            if (old != cfgRawType) {
                f.setInt(module, cfgRawType);
                logi("[rawfield] mRawCallbackType: " + old + " -> " + cfgRawType
                        + " (" + cls + ")");
            }
        } catch (Throwable t) {
            loge("[rawfield] 写字段失败: " + t);
        }
    }

    /** 强制 mOperatingMode（测试 HAL 的 mode 白名单） */
    private void forceOpMode(Object module) {
        try {
            java.lang.reflect.Field f = null;
            Class<?> k = module.getClass();
            while (k != null && f == null) {
                try { f = k.getDeclaredField("mOperatingMode"); }
                catch (NoSuchFieldException ignore) { k = k.getSuperclass(); }
            }
            if (f == null) { loge("[opmode] 找不到 mOperatingMode"); return; }
            f.setAccessible(true);
            int old = f.getInt(module);
            if (old != cfgOpMode) {
                f.setInt(module, cfgOpMode);
                logi("[opmode] mOperatingMode: 0x" + Integer.toHexString(old)
                        + " -> 0x" + Integer.toHexString(cfgOpMode));
            }
        } catch (Throwable t) {
            loge("[opmode] 失败: " + t);
        }
    }

    /** 补齐 mLoadStreamSizeBase.y（RAW 尺寸），否则相机/ HAL 会拒绝 RAW 流 */
    private void fillRawSize(Object module) {
        try {
            java.lang.reflect.Field baseF = null;
            Class<?> k = module.getClass();
            while (k != null && baseF == null) {
                try {
                    baseF = k.getDeclaredField("mLoadStreamSizeBase");
                } catch (NoSuchFieldException ignore) {
                    k = k.getSuperclass();
                }
            }
            if (baseF == null) {
                loge("[rawsize] 找不到 mLoadStreamSizeBase");
                return;
            }
            baseF.setAccessible(true);
            Object base = baseF.get(module);
            if (base == null) {
                loge("[rawsize] mLoadStreamSizeBase 为 null");
                return;
            }
            // 沿继承链查找 y 字段（运行时实际类型可能是 m6.o 等子类）
            java.lang.reflect.Field yF = null;
            Class<?> bc = base.getClass();
            while (bc != null && yF == null) {
                try {
                    yF = bc.getDeclaredField("y");
                } catch (NoSuchFieldException ignore) {
                    bc = bc.getSuperclass();
                }
            }
            if (yF == null) {
                loge("[rawsize] 继承链上也找不到 y 字段, 实际类=" + base.getClass().getName());
                return;
            }
            yF.setAccessible(true);
            Object cur = yF.get(base);
            logi("[rawsize] 当前 y = " + cur + " (实际类=" + base.getClass().getName() + ")");
            if (cur == null) {
                yF.set(base, new android.util.Size(cfgRawW, cfgRawH));
                logi("[rawsize] mLoadStreamSizeBase.y: null -> " + cfgRawW + "x" + cfgRawH);
            }
        } catch (Throwable t) {
            loge("[rawsize] 补尺寸失败: " + t);
        }

        // 同时补 l9.m0.n（RawImageReader 实际使用的尺寸）
        fillM0Size(module);
    }

    /** 补齐 Ll9/m0;->n（RAW ImageReader 实际使用的尺寸） */
    private void fillM0Size(Object module) {
        try {
            // 从 mCameraManager 拿 l9.l0，再取 m0
            java.lang.reflect.Field cmF = null;
            Class<?> k = module.getClass();
            while (k != null && cmF == null) {
                try { cmF = k.getDeclaredField("mCameraManager"); }
                catch (NoSuchFieldException ignore) { k = k.getSuperclass(); }
            }
            if (cmF == null) { loge("[rawsize] 找不到 mCameraManager"); return; }
            cmF.setAccessible(true);
            Object cm = cmF.get(module);
            if (cm == null) { loge("[rawsize] mCameraManager 为 null"); return; }

            Object l0 = cm.getClass().getMethod("K0").invoke(cm);
            if (l0 == null) { loge("[rawsize] l0 为 null"); return; }

            java.lang.reflect.Field aF = l0.getClass().getDeclaredField("a");
            aF.setAccessible(true);
            Object m0 = aF.get(l0);
            if (m0 == null) { loge("[rawsize] m0 为 null"); return; }

            java.lang.reflect.Field nF = null;
            Class<?> mk = m0.getClass();
            while (mk != null && nF == null) {
                try { nF = mk.getDeclaredField("n"); }
                catch (NoSuchFieldException ignore) { mk = mk.getSuperclass(); }
            }
            if (nF == null) { loge("[rawsize] 找不到 m0.n"); return; }
            nF.setAccessible(true);
            Object cur = nF.get(m0);
            logi("[rawsize] m0.n 当前 = " + cur);
            if (cur == null) {
                nF.set(m0, new android.util.Size(cfgRawW, cfgRawH));
                logi("[rawsize] m0.n: null -> " + cfgRawW + "x" + cfgRawH);
            }
        } catch (Throwable t) {
            loge("[rawsize] 补 m0.n 失败: " + t);
        }
    }

    // ==================== 关键：LegendBokehCapsInfo ====================

    /**
     * 原色风格：抬 l9.h.E2(l9.g) 闸门（等价于位掩码 l9.g.J0(3) 的第 3 位）。
     * 强制 true 后，顶栏风格列表从 [生动/经典] 变成 [原色/生动/经典]。
     * 三档对应的 updateCvType 值：0=原色 1=生动 2=经典。
     */
    /**
     * 调色盘修复：抬 l9.h.z2(l9.g)Z 能力门。
     *
     * 链：z2 -> false  =>  H0.M=false  =>  EffectController.c() 清零
     *     =>  MIVIRenderTag 不生成 StyleAdjustEffect  =>  成片无调色
     * 强制 true 后参数会照常下发到 HAL。
     *
     * 注意类名漂移：源码里叫 l9.h，2090 里实际是 l9.1.h.1。
     */
    private void hookToneFix(ClassLoader cl) {
        String[] candidates = {"l9.h", "l9.1.h.1"};
        for (String cn : candidates) {
            if (hookCapsMethod(cn, "z2", cl)) {
                loge("[tone] " + cn + ".z2 -> true（调色盘成片已解锁）");
                return;
            }
        }
        loge("[tone] l9.h.z2 全部候选类都没 hook 上");
    }

    /**
     * 替相机补调 u0()：色盘只写 float 参数，从不调 u0，
     * 导致 j(影调id) 和 x(影调degree) 一直是默认/0，
     * MIVIRenderTag 拿到的 mToneEffectId 无效、mToneDegree=0，主图就不出效果。
     *
     * 这里在 MIVIRenderTag 构造前，用 EffectController.L(contrast) 反推影调值，
     * 主动调一次 u0()，让相机自己把 id/degree 算对。
     */
    private void hookToneInject(ClassLoader cl) {
        try {
            final Class<?> tagCls = XposedHelpers.findClassIfExists(
                    "com.xiaomi.camera.mivi.filter.MIVIRenderTag", cl);
            if (tagCls == null) {
                loge("[tone] 找不到 MIVIRenderTag");
                return;
            }
            // 在构造函数之前补调 u0
            for (java.lang.reflect.Constructor<?> ctor : tagCls.getDeclaredConstructors()) {
                XposedBridge.hookMethod(ctor, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Object ec = XposedHelpers.callStaticMethod(
                                    XposedHelpers.findClass(
                                            "com.xiaomi.camera.effect.EffectController", cl),
                                    "u");
                            if (ec == null) return;
                            float contrast = XposedHelpers.getFloatField(ec, "L");
                            if (Math.abs(contrast) < 0.001f) return;
                            int toneVal = Math.round(contrast * 100f);
                            XposedHelpers.callMethod(ec, "u0", toneVal);
                            int jv = XposedHelpers.getIntField(ec, "j");
                            int xv = XposedHelpers.getIntField(ec, "x");
                            loge("[tone] inject u0(" + toneVal + ") contrast=" + contrast
                                    + " -> j=0x" + Integer.toHexString(jv)
                                    + " x=" + xv);
                        } catch (Throwable t) {
                            loge("[tone] inject 失败: " + t);
                        }
                    }
                });
            }
            loge("[tone] 影调注入已挂载");
        } catch (Throwable t) {
            loge("[tone] hookToneInject 失败: " + t);
        }
    }

    private void hookCvTypeNatural(ClassLoader cl) {
        if (hookCapsMethod("l9.h", "E2", cl)) {
            logi("[cvtype] l9.h.E2 -> true（原色风格已解锁）");
        } else {
            logi("[cvtype] l9.h.E2 未找到，原色风格解锁失败");
        }
    }

    private void hookLegendBokehCaps(ClassLoader cl) {
        boolean ok = hookCapsMethod("l9.h", "m2", cl);
        if (!ok) {
            logi("[caps] l9.h.m2 未找到");
        } else {
            hookBokehFallback(cl);
        }
    }

    /**
     * 光圈兜底（跟传奇一瞬能力门绑定，无独立开关）
     *
     * 【问题】caps.force=1 让 l9.h.m2 返回 true 后，相机认为本机有传奇虚化能力，
     *        拍照模式 UI 更新时会去读光圈值：
     *        updateView4Normal -> L4.u.b() -> v2.I.p(0xab=171)
     *        -> getComponentValue(171) 返回 null -> Float.parseFloat("null")
     *        -> NumberFormatException，进程直接崩。
     *
     * 【原因】15 Pro 是单档光圈（1.44），18PM 是多档可变光圈。
     *        光圈值从未初始化，super.getComponentValue() 返回 null。
     *
     * 【修法】hook v2.I.getComponentValue(I)String 的 after：
     *        返回 null 或空串时补 "1.44"。
     *        已验证所有调用点都是先判空再转 Float，无字符串精确匹配，
     *        因此填任意正数均安全。
     */
    private void hookBokehFallback(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists("v2.I", cl);
            if (c == null) {
                logi("[bokeh] 类 v2.I 不存在，光圈兜底跳过");
                return;
            }
            XposedBridge.hookAllMethods(c, "p", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (p.getThrowable() != null) {
                        p.setThrowable(null);
                        Class<?> rt = ((java.lang.reflect.Method) p.method).getReturnType();
                        if (rt == float.class || rt == Float.class) p.setResult(1.44f);
                        else if (rt == boolean.class || rt == Boolean.class) p.setResult(false);
                        else if (rt == int.class || rt == Integer.class) p.setResult(0);
                        else p.setResult(null);
                    }
                }
            });
            java.lang.reflect.Method target = null;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!"p".equals(m.getName())) continue;
                if (m.getReturnType() != boolean.class) continue;
                if (m.getParameterTypes().length != 1) continue;
                if (m.getParameterTypes()[0] != int.class) continue;
                target = m;
                break;
            }
            if (target == null) {
                logi("[bokeh] v2.I.p(I)Z 未找到");
                return;
            }
            final java.lang.reflect.Method getVal = findComponentValue(c);
            if (getVal == null) {
                logi("[bokeh] v2.I.getComponentValue(I)String 未找到");
                return;
            }
            XposedBridge.hookMethod(target, new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    Object self = param.thisObject;
                    int mode = (Integer) param.args[0];
                    String v;
                    try {
                        v = (String) getVal.invoke(self, mode);
                    } catch (Throwable t) {
                        v = null;
                    }
                    if (v == null || v.isEmpty()) {
                        v = BOKEH_FALLBACK;
                        logi("[bokeh] mode=" + mode + " 光圈值缺失，回退 " + BOKEH_FALLBACK);
                    }
                    float f;
                    try {
                        f = Float.parseFloat(v);
                    } catch (Throwable t) {
                        logi("[bokeh] mode=" + mode + " 解析失败(" + v + ")，回退 " + BOKEH_FALLBACK);
                        f = Float.parseFloat(BOKEH_FALLBACK);
                    }
                    return f < 0f;
                }
            });
            countHook();

            logi("[bokeh] v2.I.p 已替换，缺失回退 " + BOKEH_FALLBACK);
        } catch (Throwable t) {
            loge("[bokeh] 光圈兜底挂载失败: " + t);
        }
    }

    /** 在 v2.I 上查找 getComponentValue(I)String */
    private java.lang.reflect.Method findComponentValue(Class<?> c) {
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if (!"getComponentValue".equals(m.getName())) continue;
            if (m.getReturnType() != String.class) continue;
            if (m.getParameterTypes().length != 1) continue;
            if (m.getParameterTypes()[0] != int.class) continue;
            m.setAccessible(true);
            return m;
        }
        return null;
    }

    private boolean hookCapsMethod(String className, String methodName, ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(className, cl);
            if (c == null) {
                logi("[caps] 类不存在：" + className);
                return false;
            }
            int count = 0;
            for (final Method m : c.getDeclaredMethods()) {
                if (!methodName.equals(m.getName())) continue;
                if (m.getReturnType() != boolean.class) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length != 1) continue;

                XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                    @Override
                    protected Object replaceHookedMethod(MethodHookParam param) {
                        return true;
                    }
                });
                logi("[caps] 已 hook " + className + "." + methodName
                        + "(" + pts[0].getName() + ")Z -> true");
                count++;
            }
            return count > 0;
        } catch (Throwable t) {
            loge("[caps] hook " + className + " 失败: " + t);
            return false;
        }
    }

    // ==================== 机型伪装 ====================

    private void hookBuildFields(ClassLoader cl) {
        try {
            Class<?> buildCls = XposedHelpers.findClassIfExists("android.os.Build", cl);
            if (buildCls == null) {
                loge("找不到 android.os.Build");
                return;
            }
            setStaticField(buildCls, "DEVICE", fakeDevice);
            setStaticField(buildCls, "PRODUCT", fakeProduct);
            setStaticField(buildCls, "MODEL", fakeModel);
            logi("Build 伪装完成: DEVICE=" + fakeDevice + " MODEL=" + fakeModel);
        } catch (Throwable t) {
            loge("hook Build 失败: " + t);
        }
    }

    private void setStaticField(Class<?> cls, String name, String value) {
        try {
            java.lang.reflect.Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            Object old = f.get(null);
            f.set(null, value);
            logi("  Build." + name + ": " + old + " -> " + value);
        } catch (Throwable t) {
            loge("  改 Build." + name + " 失败: " + t);
        }
    }

    private void hookSystemProperties(ClassLoader cl) {
        try {
            Class<?> sp = XposedHelpers.findClassIfExists("android.os.SystemProperties", cl);
            if (sp == null) {
                loge("找不到 SystemProperties");
                return;
            }
            String[] methods = {"get", "getInt", "getLong", "getBoolean"};
            for (String m : methods) {
                for (Method method : sp.getDeclaredMethods()) {
                    if (!method.getName().equals(m)) continue;
                    Class<?>[] pts = method.getParameterTypes();
                    if (pts.length == 0 || pts[0] != String.class) continue;

                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object arg0 = param.args[0];
                            if (!(arg0 instanceof String)) return;
                            String fake = mapKey((String) arg0);
                            if (fake != null) param.args[0] = fake;
                        }
                });
                }
            }
            logi("SystemProperties.get 已拦截");
        } catch (Throwable t) {
            loge("hook SystemProperties 失败: " + t);
        }
    }

    private String mapKey(String key) {
        switch (key) {
            case "ro.product.device":
            case "ro.product.name":
            case "ro.build.product":
            case "ro.product.mod_device":
            case "ro.boot.product.hardware.sku":
                return fakeDevice;
            case "ro.product.model":
                return fakeModel;
            case "ro.product.marketname":
                if (cfgWatermarkName != null && !cfgWatermarkName.isEmpty()) {
                    return cfgWatermarkName;
                }
                return null;
            default:
                return null;
        }
    }

    // ==================== 传奇一瞬等级 ====================

    private void hookLegendaryDevice(ClassLoader cl) {
        String[] candidates = {"T3.c", "y3.a", "y3.f"};
        for (String cn : candidates) {
            if (hookLevelMethod(cn, cl)) return;
        }
        loge("传奇设备等级：所有候选类都没 hook 上");
    }

    private boolean hookLevelMethod(String className, ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(className, cl);
            if (c == null) {
                logi("[level] 类不存在：" + className);
                return false;
            }
            int count = 0;
            for (final Method m : c.getDeclaredMethods()) {
                if (!"i".equals(m.getName())) continue;
                if (m.getParameterTypes().length != 0) continue;

                XposedBridge.hookMethod(m, new XC_MethodReplacement() {
                    @Override
                    protected Object replaceHookedMethod(MethodHookParam param) {
                        Class<?> rt = ((Method) param.method).getReturnType();
                        if (rt == int.class) return cfgLevel;
                        if (rt == boolean.class) return cfgLevel != 0;
                        try {
                            java.lang.reflect.Constructor<?> ctor = rt.getDeclaredConstructor();
                            ctor.setAccessible(true);
                            return ctor.newInstance();
                        } catch (Throwable t) {
                            return null;
                        }
                    }
                });
                logi("[level] 已 hook " + className + "#i() 返回类型=" + m.getReturnType().getName());
                count++;
            }
            return count > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    // ==================== 配置 ====================

    /** 写运行状态文件，供 App 界面显示 */
    private void writeStatus() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n");
            sb.append("  \"time\": \"").append(fmtTime()).append("\",\n");
            sb.append("  \"pid\": ").append(android.os.Process.myPid()).append(",\n");
            sb.append("  \"hooks\": ").append(hookCount).append(",\n");
            sb.append("  \"fake\": ").append(cfgFake).append(",\n");
            sb.append("  \"caps\": ").append(cfgForceCaps).append(",\n");
            sb.append("  \"aiwm\": ").append(cfgAiWm).append(",\n");
            sb.append("  \"opengate\": ").append(cfgOpenGate).append(",\n");
            sb.append("  \"zoom\": ").append(cfgZoom && !zoomRemap.isEmpty()).append(",\n");
            sb.append("  \"zoomcycle\": ").append(cfgZoomCycle && !zoomCycleStops.isEmpty()).append(",\n");
            sb.append("  \"modes\": ").append(enableModes.size() + disableModes.size()).append(",\n");
            sb.append("  \"version\": \"1.3\"\n");
            sb.append("}\n");

            java.io.FileWriter fw = new java.io.FileWriter(STATUS_PATH);
            fw.write(sb.toString());
            fw.close();
        } catch (Throwable t) {
            loge("写状态文件失败: " + t);
        }
    }

    private String fmtTime() {
        java.text.SimpleDateFormat sdf =
                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault());
        return sdf.format(new java.util.Date());
    }

    /** 首次运行时生成完整配置文件 */
    private void ensureConfigExists(File f) {
        try {
            File dir = f.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            String template =
                    "# Xiaomi CameraTuner 配置文件\n"
                  + "# 修改后需重启相机进程才能生效\n"
                  + "#\n"
                  + "# log: 0=关 1=基本日志\n"
                  + "log=1\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 机型伪装\n"

                  + "# 让相机认为自己是 18 Pro Max (madrid)\n"
                  + "fake.enable=1\n"
                  + "# 自定义水印机型（开关打开后生效，名称留空则用默认）\n"
                  + "watermark.enable=0\n"

                  + "watermark.name=\n"
                  + "fake.device=madrid\n"
                  + "fake.model=2611FPNFAG\n"
                  + "fake.product=madrid\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 传奇一瞬\n"

                  + "caps.force=0\n"
                  + "# 原色风格：解锁顶栏第三档「原色」（0=关 1=开）\n"
                  + "cvtype.natural=0\n"
                  + "# 调色盘成片修复（1=开 0=关）\n"
                  + "# 让「原图」档的色盘/参数真正作用到成片。\n"
                  + "# 原理：①抬 l9.h.z2 能力门（15 Pro HAL 无 isSupportCustomQuality，\n"
                  + "#          否则 EffectController 会把调色参数清零，只有预览生效）；\n"
                  + "#       ②拍照前替相机调 u0()，补齐影调 id/强度（色盘自己不调）。\n"
                  + "tone.fix=1\n"
                  + "\n"
                  + "# 移轴悬浮开关（1=显示左上角悬浮开关，0=不显示）\n"
                  + "tilt.switch=0\n"
                  + "\n"
                  + "# 闪光灯修复【实验性·已知无效，默认关闭】\n"
                  + "# 18PM 相机一轮请求里完成全部闪光逻辑，15 Pro 的 HAL 需要两轮，\n"
                  + "# 结果是闪完才曝光 → 成片黑。此开关的几种尝试均未解决，仅作记录。\n"
                  + "# 0=关（默认）  1=开（实验）\n"
                  + "flash.fix=1\n"
                  + "\n"
                  + "# 动态照片 x 超级长焦 共存\n"
                  + "# 18PM 相机默认让超级长焦临时互斥掉动态照片（按钮变灰）。\n"
                  + "# 开启后按钮保持可用，两路流在 HAL 层是否冲突需实拍验证。\n"
                  + "# 0=关（默认）  1=开\n"
                  + "live.supertele=0\n"
                  + "\n"
                  + "# 强制开启 HDR（1=解锁 关/自动/强制开启 三态循环，0=恢复原生）\n"
                  + "hdr.force=1\n"
                  + "\n"
                  + "# 智能场景面板（1=强制解锁剪影/舞台/烟花/烟火面板，0=恢复原生）\n"
                  + "smart.scene=0\n"
                  + "\n"
                  + "# 传奇一瞬启用焦段（逗号分隔，可选 23,35,50,75,120）\n"
                  + "legend.bokeh.lenses=23,35,50,75,120\n"
                  + "\n"
                  + "# 日志过滤：留空=全部输出；填标签则只输出这些（逗号分隔）\n"
                  + "# 可用标签: tilt, zoom, cycle, telefix, caps, cvtype, aiwm, og,\n"
                  + "#           raw, rawfield, rawsize, opmode, mode, blockmsg, wm, level, live\n"
                  + "log.filter=\n"
                  + "level=2\n"
                  + "raw.type=0x10\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# AI 水印\n"

                  + "# 绕过机型限制，让 AI 水印不崩\n"
                  + "aiwm.enable=1\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 片门全开\n"

                  + "# 专业录像可输出 4096x3072 全画幅\n"
                  + "opengate.enable=1\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 焦段重映射\n"

                  + "# 若已安装 XiaomiCamPort，请设为 0 以免冲突\n"
                  + "zoom.enable=1\n"
                  + "# 格式：旧:新，逗号分隔\n"
                  + "# 15 Pro (haotian) 推荐值：\n"
                  + "zoom_remap=0.7:0.6,3.2:5.0,6.4:10.0\n"
                  + "# 记忆当前套用的机型预设（设备代号，如 haotian），空=自定义。\n"
                  + "# 同焦段的机型靠这个区分，一般不手动改。\n"
                  + "zoom.preset=\n"
                  + "# 档位剔除（这些档位会被移除，逗号分隔）\n"
                  + "zoom_drop=4.3\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 档位循环修正\n"

                  + "# 修复「到最大档后继续点击会乱跳」的问题\n"
                  + "legend.zoomcycle=1\n"
                  + "# 低于此倍率不干预\n"
                  + "legend.zoomcycle_min=1.5\n"
                  + "# 生效模式（163=拍照）\n"
                  + "legend.zoomcycle_modes=163\n"
                  + "# 循环档位表\n"
                  + "legend.zoomcycle_stops=5,10,20\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 专业模式长焦修复\n"

                  + "# 修专业模式(167)点 5x 调用不到长焦的问题\n"
                  + "legend.prolens=1\n"
                  + "legend.prolens_modes=167\n"
                  + "# 镜头 roleId（一般无需修改，修改后需重启相机）\n"
                  + "prolens.idx_tele=4\n"
                  + "prolens.idx_wide=1\n"
                  + "prolens.idx_ultra=0\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 模式可见性\n"

                  + "# 可写多行\n"
                  + "# 默认解锁 AI 帮拍（需联网）\n"
                  + "enable_mode=com.android.camera.features.mode.ai.AiModuleEntry\n"
                  + "# enable_mode=com.android.camera.features.mode.cinemaster.CinemasterModuleEntry\n"
                  + "# disable_mode=com.android.camera.features.mode.cosmeticmirror.CosmeticMirrorModuleEntry\n"
                  + "# 实况运镜在 15 Pro 上部分功能不可用（红毯拍不了、视频只有 1/4），默认隐藏防误触\n"
                  + "# 想试用就删掉下面这行\n"
                  + "disable_mode=com.android.camera.features.mode.masterlive.MasterLiveModuleEntry\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 智能构图（AI帮拍里那个点了没反应的按钮）\n"
                  + "# 0=关  1=抬U3  2=+比例门  3=+下发门  4=+兜底门\n"
                  + "# 5=只抬V3走v1  6=+F.w/isSwitchOn  7=+补齐v1三门\n"
                  + "# 推荐 7（真实数据通路；HAL 不出数据时走合成后门）\n"
                  + "ai.smartcomp=7\n"
                  + "# submitAiComposition 是否放行（v1 需要它下发，默认 1）\n"
                  + "ai.smartcomp.submit=1\n"
                  + "# 合成数据索引 1..48\n"
                  + "ai.smartcomp.dbgindex=1\n"
                  + "# 每次合成后索引自增（演示轮播）\n"
                  + "ai.smartcomp.cycle=0\n"
                  + "# fragment debug TextView 放行（有 NPE 风险，默认关）\n"
                  + "ai.smartcomp.dbgfrag=0\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 传奇一瞬色彩模拟（让传奇一瞬正常出片）\n"
                  + "# 18PM 的传奇色彩在 HAL 里，本机 HAL 没有，\n"
                  + "# 所以映射到相机自带的 CubeLut 滤镜管线\n"
                  + "legend.color=1\n"
                  + "# 三种风格对应的滤镜 id（可写数字或 LUT 名）\n"
                  + "#   M3  默认 86 = H_400 黑白400\n"
                  + "legend.filter.m3=86\n"
                  + "#   M9  默认 83 = F_50 富士50\n"
                  + "legend.filter.m9=84\n"
                  + "#   M10R 默认 71 = FILM 胶片\n"
                  + "legend.filter.m10r=73\n"
                  + "# 滤镜强度 0-100\n"
                  + "legend.degree=100\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 实况运镜（MasterLive / mode 231）\n"
                  + "# 用于解决红毯运镜卡死 / 界面锁死 / ImageReader 反复重建\n"
                  + "# 默认值已调好，一般不用改\n"
                  + "masterlive.unlock=1\n"
                  + "masterlive.unlock.timeout=1000\n"
                  + "masterlive.lockmutex=1\n"
                  + "masterlive.fpscap=1\n"
                  + "masterlive.fpscap.value=30\n"
                  + "masterlive.sizefix=1\n"
                  + "masterlive.block49=0\n"
                  + "masterlive.pass49=1\n"
                  + "masterlive.encrate=1\n"
                  + "masterlive.encrate.ms=1000\n"
                  + "masterlive.d1block=1\n"
                  + "masterlive.d1pass=0\n"
                  + "\n"
                  + "# ------------------------------------\n"
                  + "# 变焦手感与非线性曲线（18PM 复刻）\n"
                  + "# 点击倍率切换时使用 16 点非线性平滑曲线（1m 内需配合 CameraTuner HAL 模块）\n"
                  + "zoom.smoothv2=1\n"
                  + "# 变焦动画期间临时抬高预览帧率上限到 60fps（实验，默认 0 关闭）\n"
                  + "zoom.boostfps=0\n"
                  + "# 拍照取景框锁 30fps（仅拍照模式 163 生效，防止暗光掉到 15fps，默认 1）\n"
                  + "photo.lock30=1\n"
                  + "# 变焦盘阻尼模式强制 DYNAMIC（1=开启，默认 1）\n"
                  + "zoom.damp=1\n"
                  + "# 滑动变焦节流合并（1=开启，默认 1；间隔毫秒默认 33）\n"
                  + "zoom.throttle=1\n"
                  + "zoom.throttle.ms=33\n"
                  + "# 拍照预览流最大宽度限制（0=不限制，默认 0）\n"
                  + "photo.preview.maxw=0\n";

            java.io.FileWriter fw = new java.io.FileWriter(f);
            fw.write(template);
            fw.close();
            logi("已生成默认配置文件: " + CONF_PATH);
        } catch (Throwable t) {
            loge("生成配置文件失败: " + t);
        }
    }

    /** 老版本配置文件补齐 masterlive 段（只追加缺失的键，不动已有值） */
    private void ensureMasterLiveKeys(File f) {
        try {
            String content = "";
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
            br.close();
            content = sb.toString();
            if (content.contains("masterlive.unlock=")) return; // 已有，不处理

            StringBuilder add = new StringBuilder();
            add.append("\n# ------------------------------------\n");
            add.append("# 实况运镜（MasterLive / mode 231）\n");
            add.append("# 用于解决红毯运镜卡死 / 界面锁死 / ImageReader 反复重建\n");
            add.append("masterlive.unlock=1\n");
            add.append("masterlive.unlock.timeout=1000\n");
            add.append("masterlive.lockmutex=1\n");
            add.append("masterlive.fpscap=1\n");
            add.append("masterlive.fpscap.value=30\n");
            add.append("masterlive.sizefix=1\n");
            add.append("masterlive.block49=0\n");
            add.append("masterlive.pass49=1\n");
            add.append("masterlive.encrate=1\n");
            add.append("masterlive.encrate.ms=1000\n");
            add.append("masterlive.d1block=1\n");
            add.append("masterlive.d1pass=0\n");

            java.io.FileWriter fw = new java.io.FileWriter(f, true);
            fw.write(add.toString());
            fw.close();
            logi("已为旧配置补齐 masterlive 段");
        } catch (Throwable t) {
            loge("补齐 masterlive 配置失败: " + t);
        }
    }

    /** 老版本配置文件补齐「实况运镜默认隐藏」（只追加，不动已有值） */
    private void ensureMasterLiveHidden(File f) {
        try {
            StringBuilder sb = new StringBuilder();
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
            br.close();
            String content = sb.toString();
            if (content.contains("MasterLiveModuleEntry")) return; // 已有相关配置，不处理

            StringBuilder add = new StringBuilder();
            add.append("\n# ------------------------------------\n");
            add.append("# 实况运镜在 15 Pro 上部分功能不可用（红毯拍不了、视频只有 1/4）\n");
            add.append("# 默认隐藏防误触。想试用就删掉下面这行\n");
            add.append("disable_mode=com.android.camera.features.mode.masterlive.MasterLiveModuleEntry\n");

            java.io.FileWriter fw = new java.io.FileWriter(f, true);
            fw.write(add.toString());
            fw.close();
            logi("已为旧配置补齐「实况运镜默认隐藏」");
        } catch (Throwable t) {
            loge("补齐 disable_mode 失败: " + t);
        }
    }

    private void loadConfig() {
        File f = new File(CONF_PATH);
        if (!f.exists()) {
            ensureConfigExists(f);
        }
        if (f.exists()) {
            ensureMasterLiveKeys(f);
            ensureMasterLiveHidden(f);
        }
        if (!f.exists()) {
            logi("配置文件不存在且创建失败，使用默认值");
            return;
        }
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                switch (k) {
                    case "level":
                        try { cfgLevel = Integer.parseInt(v); } catch (Exception ignored) {}
                        break;
                    case "log":
                        cfgLog = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "fake.enable":
                        cfgFake = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "watermark.name":
                        cfgWatermarkName = v;
                        break;
                    case "watermark.brand":
                        cfgWatermarkBrand = v;
                        break;
                    case "watermark.enable":
                        cfgWatermarkEnable = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "block.msg":
                        if (!v.isEmpty()) {
                            blockMsgSet.clear();
                            for (String x : v.split(",")) {
                                try { blockMsgSet.add(Integer.parseInt(x.trim())); }
                                catch (Exception ignored) {}
                            }
                        }
                        break;
                    case "caps.force":
                        cfgForceCaps = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "cvtype.natural":
                        cfgCvNatural = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "tone.fix":
                        cfgToneFix = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "tilt.switch":
                        cfgTiltSwitch = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.unlock":
                        cfgUnlockAction = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.lockmutex":
                        cfgLockMutex = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.fpscap":
                        cfgFpsCap = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.sizefix":
                        cfgSizeFix = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.block49":
                        cfgBlock49 = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.pass49":
                        try { cfg49PassCount = Integer.parseInt(v); } catch (Throwable ignored) {}
                        break;
                    case "masterlive.encrate":
                        cfgEncRate = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.encrate.ms":
                        try { cfgEncRateMs = Long.parseLong(v); } catch (Throwable ignored) {}
                        break;
                    case "masterlive.d1block":
                        cfgD1Block = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "masterlive.d1pass":
                        try { cfgD1Pass = Integer.parseInt(v); } catch (Throwable ignored) {}
                        break;
                    case "masterlive.fpscap.value":
                        try { cfgFpsCapValue = Integer.parseInt(v); } catch (Throwable ignored) {}
                        break;
                    case "masterlive.unlock.timeout":
                        try { cfgUnlockTimeout = Integer.parseInt(v); } catch (Throwable ignored) {}
                        break;
                    case "flash.fix":
                        cfgFlashFix = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "live.supertele":
                        cfgLiveSupTele = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "hdr.force":
                        cfgHdrForce = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "smart.scene":
                        cfgSmartScene = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "zoom.sound.mute":
                        cfgZoomSoundMute = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "pixel.fix":
                        cfgPixelFix = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "zoom.damp":
                        cfgZoomDamp = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "zoom.throttle":
                        cfgZoomThrottle = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "zoom.throttle.ms":
                        try { cfgZoomThrottleMs = Long.parseLong(v); } catch (Throwable ignored) {}
                        break;
                    case "photo.preview.maxw":
                        try { cfgPhotoPreviewMaxW = Integer.parseInt(v); } catch (Throwable ignored) {}
                        break;
                    case "zoom.smoothv2":
                        cfgSmoothZoomV2 = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "zoom.boostfps":
                        cfgZoomBoostFps = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "photo.lock30":
                        cfgPhotoLock30 = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "log.filter":
                        logFilter.clear();
                        for (String x : v.split(",")) {
                            String t = x.trim();
                            if (!t.isEmpty()) logFilter.add(t);
                        }
                        break;
                    case "aiwm.enable":
                        cfgAiWm = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "opengate.enable":
                        cfgOpenGate = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "opmode.force":
                        try {
                            if (v.startsWith("0x") || v.startsWith("0X")) {
                                cfgOpMode = Integer.parseInt(v.substring(2), 16);
                            } else {
                                cfgOpMode = Integer.parseInt(v);
                            }
                        } catch (Exception ignored) {}
                        break;
                    case "raw.size":
                        try {
                            String[] wh = v.toLowerCase().split("x");
                            cfgRawW = Integer.parseInt(wh[0].trim());
                            cfgRawH = Integer.parseInt(wh[1].trim());
                        } catch (Exception ignored) {}
                        break;
                    case "raw.type":
                        try {
                            // 支持 16 / 0x10 两种写法
                            if (v.startsWith("0x") || v.startsWith("0X")) {
                                cfgRawType = Integer.parseInt(v.substring(2), 16);
                            } else {
                                cfgRawType = Integer.parseInt(v);
                            }
                        } catch (Exception ignored) {}
                        break;
                    case "zoom.enable":
                        cfgZoom = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "legend.prolens":
                        cfgProLens = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "prolens.idx_ultra":
                        try { idxUltra = Integer.parseInt(v); } catch (Exception ignored) {}
                        break;
                    case "prolens.idx_wide":
                        try { idxWide = Integer.parseInt(v); } catch (Exception ignored) {}
                        break;
                    case "prolens.idx_mid":
                        try { idxMid = Integer.parseInt(v); } catch (Exception ignored) {}
                        break;
                    case "prolens.idx_tele":
                        try { idxTele = Integer.parseInt(v); } catch (Exception ignored) {}
                        break;
                    case "prolens.zoom_mid":
                        try { zoomMidFrom = Float.parseFloat(v); } catch (Exception ignored) {}
                        break;
                    case "prolens.zoom_tele":
                        try { zoomTeleFrom = Float.parseFloat(v); } catch (Exception ignored) {}
                        break;
                    case "legend.prolens_modes":
                        proLensModes.clear();
                        for (String m : v.split(",")) {
                            try { proLensModes.add(Integer.parseInt(m.trim())); }
                            catch (Exception ignored) {}
                        }
                        break;
                    case "legend.zoomcycle":
                        cfgZoomCycle = "1".equals(v) || "true".equalsIgnoreCase(v);
                        break;
                    case "legend.zoomcycle_min":
                        try { zoomCycleMin = Float.parseFloat(v); } catch (Exception ignored) {}
                        break;
                    case "legend.zoomcycle_modes":
                        for (String m : v.split(",")) {
                            try { zoomCycleModes.add(Integer.parseInt(m.trim())); }
                            catch (Exception ignored) {}
                        }
                        break;
                    case "legend.zoomcycle_stops":
                        for (String m : v.split(",")) {
                            try { zoomCycleStops.add(Float.parseFloat(m.trim())); }
                            catch (Exception ignored) {}
                        }
                        break;
                    case "zoom_remap":
                        for (String pair : v.split(",")) {
                            String[] kv = pair.trim().split(":");
                            if (kv.length == 2) {
                                try {
                                    zoomRemap.put(Float.parseFloat(kv[0].trim()),
                                            Float.parseFloat(kv[1].trim()));
                                } catch (Exception ignored) {}
                            }
                        }
                        break;
                    case "zoom_drop":
                        for (String d : v.split(",")) {
                            try { zoomDrop.add(Float.parseFloat(d.trim())); }
                            catch (Exception ignored) {}
                        }
                        break;
                    case "enable_mode":
                        if (!v.isEmpty()) enableModes.add(v);
                        break;
                    case "disable_mode":
                        if (!v.isEmpty()) disableModes.add(v);
                        break;
                    case "fake.device":
                        fakeDevice = v;
                        break;
                    case "fake.model":
                        fakeModel = v;
                        break;
                    case "fake.product":
                        fakeProduct = v;
                        break;
                }
            }
        } catch (Throwable t) {
            loge("读取配置失败: " + t);
        }
        ensureLegendKeys(f);
        logi("配置: level=" + cfgLevel + " fake=" + cfgFake + " caps=" + cfgForceCaps
                + " aiwm=" + cfgAiWm + " cvnat=" + cfgCvNatural
                + " rawType=0x" + Integer.toHexString(cfgRawType) + " rawSize=" + cfgRawW + "x" + cfgRawH + " opMode=0x" + Integer.toHexString(cfgOpMode)
                + " device=" + fakeDevice + " model=" + fakeModel
                + " zoomRemap=" + zoomRemap.size()
                + " zoomDrop=" + zoomDrop.size()
                + " enableModes=" + enableModes.size()
                + " disableModes=" + disableModes.size());
    }

    /**
     * 补齐缺失的传奇色彩配置键（旧版本升级场景）。
     * 只在文件里完全没有该键时才追加，已有值一概不动。
     */
    private void ensureLegendKeys(java.io.File f) {
        if (f == null || !f.exists()) {
            return;
        }

        // 补齐项：键、默认值、所属分组、说明
        // 注意：enable_mode 这类"用户主动选择"的键不在补齐范围内——
        // 程序不应替用户决定要显示哪个模式。
        final String[] keys = {
                "legend.color", "legend.filter.m3", "legend.filter.m9",
                "legend.filter.m10r", "legend.degree", "ai.smartcomp",
                "ai.smartcomp.submit", "ai.smartcomp.dbgindex",
                "ai.smartcomp.cycle", "ai.smartcomp.dbgfrag", "cvtype.natural",
                "tone.fix"};
        final String[] vals = {
                "1", "86", "84", "73", "100", "7", "1", "1", "0", "0", "0",
                "1"};
        final String[] groups = {
                "传奇色彩", "传奇色彩", "传奇色彩",
                "传奇色彩", "传奇色彩", "智能构图",
                "智能构图", "智能构图",
                "智能构图", "智能构图", "核心功能",
                "核心功能"};
        final String[] notes = {
                "传奇一瞬色彩模拟开关", "黑白胶片默认滤镜", "传奇CCD默认滤镜",
                "当代经典默认滤镜", "滤镜强度 0-100", "智能构图档位 0-7",
                "submitAiComposition 是否放行", "合成数据索引 1-48",
                "每次合成后索引自增", "debug TextView 放行（有 NPE 风险）",
                "原色风格：顶栏多一档「原色」",
                "调色盘成片修复：让「原图」档的色盘参数真正作用到成片"};

        boolean[] present = new boolean[keys.length];
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                int eq = t.indexOf('=');
                if (eq < 0) continue;
                String k = t.substring(0, eq).trim();
                for (int i = 0; i < keys.length; i++) {
                    if (keys[i].equals(k)) present[i] = true;
                }
            }
        } catch (Throwable t) {
            loge("检查配置键失败: " + t);
            return;
        }

        // 按分组整理待补内容
        StringBuilder add = new StringBuilder();
        String lastGroup = null;
        int added = 0;
        for (int i = 0; i < keys.length; i++) {
            if (present[i]) continue;
            if (!groups[i].equals(lastGroup)) {
                add.append("\n# ------------------------------------\n");
                add.append("# ").append(groups[i]).append("\n");
                lastGroup = groups[i];
            }
            add.append("# ").append(notes[i]).append("\n");
            add.append(keys[i]).append('=').append(vals[i]).append("\n");
            added++;
        }
        if (added == 0) {
            return;
        }
        try (java.io.FileWriter fw = new java.io.FileWriter(f, true)) {
            fw.write("\n");
            fw.write(add.toString());
            logi("已补齐 " + added + " 个缺失配置键（带分组与说明）");
        } catch (Throwable t) {
            loge("补写配置失败: " + t);
        }
    }

    private void countHook() { hookCount++; }

    private void logi(String s) {
        if (!cfgLog) return;
        if (!passFilter(s)) return;
        Log.i(TAG, s);
        XposedBridge.log(TAG + ": " + s);
    }

    /** 按 [tag] 前缀过滤日志；logFilter 为空则全部通过 */
    private boolean passFilter(String s) {
        if (logFilter.isEmpty()) return true;
        if (s == null) return false;
        int l = s.indexOf('[');
        if (l != 0) return false;
        int r = s.indexOf(']', l);
        if (r < 0) return false;
        return logFilter.contains(s.substring(l + 1, r));
    }

    /** 供 TiltSwitch 复用的过滤判断 */
    boolean logAllowed(String tag) {
        return logFilter.isEmpty() || logFilter.contains(tag);
    }

    /** 供扩展模块输出带标签的日志，走统一过滤 */
    void logiTag(String tag, String msg) {
        if (!cfgLog) return;
        if (!logAllowed(tag)) return;
        String line = "[" + tag + "] " + msg;
        Log.i(TAG, line);
        XposedBridge.log(TAG + ": " + line);
    }

    private void loge(String s) {
        Log.e(TAG, s);
        XposedBridge.log(TAG + " [E]: " + s);
    }
}
