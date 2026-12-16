package com.starlight.cameratuner;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.util.Range;
import android.view.animation.LinearInterpolator;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 复刻 18PM (madrid) satsettings.json 中的 smoothZoomV2 16点非线性变焦曲线：
 *   - 放大 (Zoom In):  495ms, 14点非均匀查表曲线 (前 1/3 走完 ~67%，后 2/3 物理缓停)
 *   - 缩小 (Zoom Out): 429ms, 15点非均匀查表曲线
 *   - 拦截 ZoomManager.y0(targetRatio, action=2) 点击切换倍率事件，
 *     按对数光学空间 (start * (target/start)^p) 平滑驱动中间帧，用户新操作随时打断。
 *
 * 配置键：zoom.smoothv2=1（默认 0=关闭）
 */
public final class SmoothZoomV2 {

    private static final String TAG = "smoothv2";
    private static final String CLS_ZOOM_MGR = "i9.g";
    private static final int ACTION_CLICK_ZOOM = 2;
    private static final int ACTION_DRAG_MOVE = 3;

    // 18PM OS4.0.31.0 satsettings.json -> smoothZoomV2.defaultZoomInCurve (495ms)
    private static final float[] IN_CURVE = {
            0.0f,
            0.096952f, 0.250322f, 0.410400f, 0.554030f, 0.672803f,
            0.765965f, 0.832890f, 0.887790f, 0.924591f, 0.950294f,
            0.979701f, 0.992495f, 0.995663f, 1.0f
    };

    // 18PM OS4.0.31.0 satsettings.json -> smoothZoomV2.defaultZoomOutCurve (429ms)
    private static final float[] OUT_CURVE = {
            0.0f,
            0.138220f, 0.337774f, 0.526194f, 0.678156f, 0.790388f,
            0.868467f, 0.920337f, 0.953474f, 0.973896f, 0.986041f,
            0.992996f, 0.996809f, 0.998788f, 0.999740f, 1.0f
    };

    private static final long IN_DURATION_MS = 495L;
    private static final long OUT_DURATION_MS = 429L;

    private static final Range<Integer> CAPTURE_RANGE = Range.create(30, 30);
    private static final Range<Integer> BOOST_RANGE = Range.create(30, 60);

    private static MainHook host;
    private static ValueAnimator activeAnim;
    private static volatile boolean driving = false;
    private static volatile boolean boostFpsEnabled = false;
    private static volatile boolean lock30Enabled = false;
    private static volatile boolean boostActive = false;
    private static volatile int currentMode = -1;
    private static long lastStepMs = 0L;

    private SmoothZoomV2() {
    }

    static boolean isDriving() {
        return driving;
    }

    public static int init(MainHook h, ClassLoader cl, boolean enable, boolean boostFps, boolean lock30) {
        host = h;
        boostFpsEnabled = boostFps;
        lock30Enabled = lock30;
        if (!enable || cl == null) {
            return 0;
        }
        if (boostFpsEnabled || lock30Enabled) {
            final Range<Integer> targetRange = boostFpsEnabled ? BOOST_RANGE : CAPTURE_RANGE;
            try {
                Class<?> n0Cls = XposedHelpers.findClassIfExists("l9.n0", cl);
                if (n0Cls != null) {
                    XposedBridge.hookAllMethods(n0Cls, "d0", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args.length < 2 || param.args[1] == null) {
                                    return;
                                }
                                if (!boostFpsEnabled && currentMode != 163) {
                                    return;
                                }
                                Object cur = XposedHelpers.getObjectField(param.args[1], "f");
                                if (cur == null) {
                                    XposedHelpers.setObjectField(param.args[1], "f", targetRange);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
                log("SmoothZoomV2 j0.f=" + targetRange + " 已挂载");
            } catch (Throwable t) {
                log("hook FPS 失败: " + t);
            }
        }
        Class<?> cls = XposedHelpers.findClassIfExists(CLS_ZOOM_MGR, cl);
        if (cls == null) {
            log("未找到 " + CLS_ZOOM_MGR + "，跳过");
            return 0;
        }
        try {
            XposedBridge.hookAllConstructors(cls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        currentMode = XposedHelpers.getIntField(param.thisObject, "c");
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(cls, "y0", float.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (driving) {
                        return;
                    }
                    int action = (Integer) param.args[1];
                    if (action != ACTION_CLICK_ZOOM) {
                        // 用户开始拖动或其它操作时立刻让位
                        if (activeAnim != null && activeAnim.isRunning()) {
                            activeAnim.cancel();
                        }
                        return;
                    }
                    final Object self = param.thisObject;
                    final float target = (Float) param.args[0];
                    float start;
                    try {
                        start = XposedHelpers.getFloatField(self, "l");
                    } catch (Throwable t) {
                        return;
                    }
                    if (start <= 0f || target <= 0f || Math.abs(target - start) < 0.02f) {
                        return;
                    }
                    if (activeAnim != null && activeAnim.isRunning()) {
                        activeAnim.cancel();
                    }
                    final boolean zoomIn = target > start;
                    final float[] curve = zoomIn ? IN_CURVE : OUT_CURVE;
                    final long dur = zoomIn ? IN_DURATION_MS : OUT_DURATION_MS;
                    final float startVal = start;

                    ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
                    anim.setDuration(dur);
                    anim.setInterpolator(new LinearInterpolator());
                    lastStepMs = 0L;
                    boostActive = boostFpsEnabled;
                    anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override
                        public void onAnimationUpdate(ValueAnimator a) {
                            float t = (Float) a.getAnimatedValue();
                            long now = android.os.SystemClock.uptimeMillis();
                            long stepMs = boostFpsEnabled ? 16L : 32L;
                            if (t < 1.0f && (now - lastStepMs) < stepMs) {
                                return;
                            }
                            lastStepMs = now;
                            float p = evalCurve(curve, t);
                            float cur = (float) (startVal * Math.pow(target / startVal, p));
                            driving = true;
                            try {
                                XposedHelpers.callMethod(self, "y0", cur, ACTION_DRAG_MOVE);
                            } catch (Throwable ignored) {
                            } finally {
                                driving = false;
                            }
                        }
                    });
                    anim.addListener(new AnimatorListenerAdapter() {
                        private boolean cancelled = false;

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            cancelled = true;
                            boostActive = false;
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            boostActive = false;
                            if (cancelled) {
                                return;
                            }
                            driving = true;
                            try {
                                XposedHelpers.callMethod(self, "y0", target, ACTION_CLICK_ZOOM);
                            } catch (Throwable ignored) {
                            } finally {
                                driving = false;
                            }
                        }
                    });
                    activeAnim = anim;
                    anim.start();
                    param.setResult(Boolean.TRUE);
                }
            });
            log("SmoothZoomV2 16点非线性曲线已挂载");
            return 1;
        } catch (Throwable t) {
            log("hook i9.g.y0 失败: " + t);
            return 0;
        }
    }

    private static float evalCurve(float[] curve, float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        int n = curve.length - 1;
        float pos = t * n;
        int idx = (int) pos;
        if (idx >= n) return 1f;
        float frac = pos - idx;
        return curve[idx] + (curve[idx + 1] - curve[idx]) * frac;
    }

    private static void log(String s) {
        if (host != null && !host.isLogEnabled()) {
            return;
        }
        XposedBridge.log("[CamTuner/SmoothV2] " + s);
        if (host != null) {
            try {
                host.logiTag(TAG, s);
            } catch (Throwable ignored) {
            }
        }
    }
}
