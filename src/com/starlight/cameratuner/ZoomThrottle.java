package com.starlight.cameratuner;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 拖动变焦请求节流合并：
 *   HorizontalScaleZoomView 在手指拖动时每 ~8ms (120Hz) 调用一次
 *   ZoomManager.y0(ratio, action=3)，每次都会触发 consumePreference() +
 *   resumePreview() (setRepeatingRequest)，造成每秒 ~100 次完整 CaptureRequest 重建。
 *
 * 本 hook 在保留 UI 刻度盘 120Hz 跟手的同时，将 action==3 的高频连续更新
 * 合并为固定间隔（默认 33ms）下发给 HAL，并在间隔结束或松手时立刻补发
 * 最后一次精确倍率，确保停手焦段 100% 准确。
 */
public final class ZoomThrottle {

    private static final String TAG = "zoomthrottle";
    private static final String CLS_ZOOM_MGR = "i9.g";
    private static final int ACTION_DRAG_MOVE = 3;

    private static MainHook host;
    private static Handler mainHandler;
    private static long lastPassUptime = 0L;
    private static boolean hasPending = false;
    private static float pendingRatio = 0f;
    private static Object pendingSelf = null;
    private static boolean scheduled = false;
    private static boolean isFlushing = false;
    private static long intervalMs = 33L;

    private ZoomThrottle() {
    }

    public static int init(MainHook h, ClassLoader cl, boolean enable, long throttleMs) {
        host = h;
        if (!enable || cl == null) {
            return 0;
        }
        intervalMs = Math.max(8L, Math.min(100L, throttleMs));
        mainHandler = new Handler(Looper.getMainLooper());
        int ok = install(cl);
        log("拖动变焦节流: 已挂载 " + ok + " 个 hook（间隔=" + intervalMs + "ms）");
        return ok;
    }

    private static void log(String s) {
        if (host != null && !host.isLogEnabled()) {
            return;
        }
        XposedBridge.log("[CamTuner/ZoomThrottle] " + s);
        if (host != null) {
            try {
                host.logiTag(TAG, s);
            } catch (Throwable ignored) {
            }
        }
    }

    private static final Runnable FLUSH_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            if (!hasPending || pendingSelf == null) {
                return;
            }
            Object self = pendingSelf;
            float ratio = pendingRatio;
            hasPending = false;
            isFlushing = true;
            try {
                XposedHelpers.callMethod(self, "y0", ratio, ACTION_DRAG_MOVE);
            } catch (Throwable ignored) {
            } finally {
                isFlushing = false;
            }
            lastPassUptime = SystemClock.uptimeMillis();
        }
    };

    private static int install(ClassLoader cl) {
        Class<?> cls = XposedHelpers.findClassIfExists(CLS_ZOOM_MGR, cl);
        if (cls == null) {
            log("未找到 " + CLS_ZOOM_MGR + "，跳过");
            return 0;
        }
        try {
            XposedHelpers.findAndHookMethod(cls, "y0", float.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (isFlushing || SmoothZoomV2.isDriving()) {
                        return;
                    }
                    int action = (Integer) param.args[1];
                    long now = SystemClock.uptimeMillis();
                    if (action != ACTION_DRAG_MOVE) {
                        hasPending = false;
                        pendingSelf = null;
                        if (scheduled && mainHandler != null) {
                            mainHandler.removeCallbacks(FLUSH_RUNNABLE);
                            scheduled = false;
                        }
                        lastPassUptime = now;
                        return;
                    }
                    float ratio = (Float) param.args[0];
                    long elapsed = now - lastPassUptime;
                    if (elapsed >= intervalMs) {
                        hasPending = false;
                        if (scheduled && mainHandler != null) {
                            mainHandler.removeCallbacks(FLUSH_RUNNABLE);
                            scheduled = false;
                        }
                        lastPassUptime = now;
                        return;
                    }
                    pendingSelf = param.thisObject;
                    pendingRatio = ratio;
                    hasPending = true;
                    if (!scheduled && mainHandler != null) {
                        scheduled = true;
                        long delay = Math.max(1L, intervalMs - elapsed);
                        mainHandler.postDelayed(FLUSH_RUNNABLE, delay);
                    }
                    param.setResult(Boolean.TRUE);
                }
            });
            return 1;
        } catch (Throwable t) {
            log("hook i9.g.y0 失败: " + t);
            return 0;
        }
    }
}
