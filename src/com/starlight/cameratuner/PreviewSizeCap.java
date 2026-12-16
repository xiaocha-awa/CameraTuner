package com.starlight.cameratuner;

import android.util.Size;

import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 拍照模式预览分辨率上限（仅影响取景框预览流，不影响拍照成片）。
 * 配置键：photo.preview.maxw（默认 0=不干预；例如 1280 -> 1280x960，960 -> 960x720）
 */
public final class PreviewSizeCap {

    private static final String TAG = "previewcap";
    private static final String CLS_MODULE = "com.android.camera.module.Camera2Module";
    private static final int MODE_PHOTO = 163;

    private static MainHook host;
    private static int maxWidth = 0;

    private PreviewSizeCap() {
    }

    public static int init(MainHook h, ClassLoader cl, int maxW) {
        host = h;
        maxWidth = maxW;
        if (maxW <= 0 || cl == null) {
            return 0;
        }
        Class<?> cls = XposedHelpers.findClassIfExists(CLS_MODULE, cl);
        if (cls == null) {
            return 0;
        }
        try {
            XposedHelpers.findAndHookMethod(cls, "updateSizeResult", Map.class, new XC_MethodHook() {
                @Override
                @SuppressWarnings("unchecked")
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (maxWidth <= 0 || param.args[0] == null) {
                        return;
                    }
                    try {
                        int mode = (Integer) XposedHelpers.callMethod(param.thisObject, "getModuleIndex");
                        if (mode != MODE_PHOTO) {
                            return;
                        }
                    } catch (Throwable t) {
                        return;
                    }
                    Map<Object, Object> map = (Map<Object, Object>) param.args[0];
                    for (Map.Entry<Object, Object> e : map.entrySet()) {
                        Object k = e.getKey();
                        Object v = e.getValue();
                        if (k == null || !(v instanceof Size)) {
                            continue;
                        }
                        String name = k.toString();
                        if (!"PreviewSize".equals(name) && !"AlgorithmPreviewSize".equals(name)) {
                            continue;
                        }
                        Size orig = (Size) v;
                        int ow = orig.getWidth();
                        int oh = orig.getHeight();
                        if (ow > maxWidth && ow > 0 && oh > 0) {
                            int nw = maxWidth;
                            int nh = (Math.round((float) nw * oh / (float) ow) + 1) & ~1;
                            Size capped = new Size(nw, nh);
                            e.setValue(capped);
                            log(name + ": " + ow + "x" + oh + " -> " + nw + "x" + nh);
                        }
                    }
                }
            });
            log("拍照预览上限已挂载 (maxW=" + maxWidth + ")");
            return 1;
        } catch (Throwable t) {
            log("hook updateSizeResult 失败: " + t);
            return 0;
        }
    }

    private static void log(String s) {
        if (host != null && !host.isLogEnabled()) {
            return;
        }
        XposedBridge.log("[CamTuner/PreviewCap] " + s);
        if (host != null) {
            try {
                host.logiTag(TAG, s);
            } catch (Throwable ignored) {
            }
        }
    }
}
