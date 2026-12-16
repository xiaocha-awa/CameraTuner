package com.starlight.cameratuner;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 变焦阻尼模式强制开关（最小验证版）
 *
 * 背景：
 *   相机变焦盘 ScaleZoomPanelView 有 DampingMode 两档：
 *     NORMAL  ($b->a) = 普通，硬、直、吸附档位
 *     DYNAMIC ($b->b) = 动态阻尼，速度够大时不吸附、按惯性滑过去
 *   原厂逻辑：只有 (recording && support) 时才切 DYNAMIC，拍照一律 NORMAL。
 *
 * 本 hook：
 *   hook ScaleZoomPanelView.setDampingMode(DampingMode)，
 *   在 before 阶段把参数强制替换为 DYNAMIC 枚举实例，从而让所有场景
 *   （包括拍照）都吃动态阻尼。
 *
 * 注意：
 *   这是【最小验证】，只改这一处。若 support 门本身是 false，可能没效果；
 *   若 DYNAMIC 分支依赖别的未初始化状态，可能崩 —— 崩了关开关即可。
 */
public final class ZoomDamping {

    private static final String TAG = "zoomdamp";

    private static final String CLS_VIEW =
            "com.xiaomi.camera.features.zoompanel.ui.view.ScaleZoomPanelView";
    private static final String CLS_MODE = CLS_VIEW + "$b";

    private static MainHook host;
    private static boolean logged = false;

    private ZoomDamping() {
    }

    /**
     * @param h     MainHook 实例，用于统一日志过滤
     * @param cl    相机进程 ClassLoader
     * @param force true = 强制 DYNAMIC；false = 不干预（仅观察一次当前模式）
     * @return 成功挂载的 hook 数
     */
    public static int init(MainHook h, ClassLoader cl, boolean force) {
        host = h;
        int n = install(cl, force);
        log("变焦阻尼: 已挂载 " + n + " 个 hook（强制DYNAMIC=" + (force ? "开" : "关") + "）");
        return n;
    }

    private static void log(String s) {
        XposedBridge.log("[CamTuner/ZoomDamping] " + s);
        if (host != null) {
            try {
                host.logiTag(TAG, s);
            } catch (Throwable ignored) {
            }
        }
    }

    public static int install(ClassLoader cl, final boolean force) {
        if (cl == null) {
            XposedBridge.log("[CamTuner/ZoomDamping] classLoader 为 null，放弃");
            return 0;
        }
        int ok = 0;

        // 先拿到 DYNAMIC 枚举实例（$b->b 是静态字段 DYNAMIC）
        Object dynamicEnum = null;
        try {
            Class<?> modeCls = XposedHelpers.findClass(CLS_MODE, cl);
            dynamicEnum = XposedHelpers.getStaticObjectField(modeCls, "b");
            log("变焦阻尼: 已取到 DYNAMIC 枚举 = " + dynamicEnum);
        } catch (Throwable t) {
            log("变焦阻尼: 取 DYNAMIC 枚举失败（$b->b），放弃强制 " + t);
        }

        final Object dyn = dynamicEnum;

        // hook setDampingMode
        try {
            Class<?> viewCls = XposedHelpers.findClass(CLS_VIEW, cl);
            XposedBridge.hookAllMethods(viewCls, "setDampingMode", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!force || dyn == null) return;
                    if (p.args.length > 0) {
                        Object old = p.args[0];
                        p.args[0] = dyn;   // 强制改成 DYNAMIC
                        if (!logged) {
                            logged = true;
                            log("变焦阻尼【已强制 DYNAMIC】原模式=" + old + " -> " + dyn);
                        }
                    }
                }
            });
            ok++;
            log("变焦阻尼: setDampingMode 已挂");
        } catch (Throwable t) {
            log("变焦阻尼: setDampingMode hook 失败 " + t);
        }

        return ok;
    }
}
