package com.starlight.cameratuner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 背景层：斜向渐变 + 六个全屏无极漫游的预渲染模糊光斑（永不重置、GPU 贴图零卡顿）。
 */
public class GlassBackground extends View {

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private static final int BLOB_COUNT = 6;
    private final Bitmap[] blobs = new Bitmap[BLOB_COUNT];
    private final float[] halfSize = new float[BLOB_COUNT];
    private long startNs = 0L;
    private ValueAnimator anim;

    private static final float[] FREQ_X = {0.42f, 0.35f, 0.51f, 0.39f, 0.46f, 0.33f};
    private static final float[] FREQ_Y = {0.34f, 0.48f, 0.31f, 0.44f, 0.37f, 0.50f};
    private static final float[] PH_X   = {0.4f, 2.1f, 1.0f, 3.8f, 5.0f, 2.7f};
    private static final float[] PH_Y   = {3.14f, 2.8f, 1.5f, 1.8f, 0.0f, 0.4f};

    private static final int C_BLOB_PINK   = 0xB8FF9EC0;
    private static final int C_BLOB_PURPLE = 0xA0B8A0FF;
    private static final int C_BLOB_BLUE   = 0x988EC8FF;
    private static final int C_BLOB_ORANGE = 0x90FFC299;
    private static final int C_BLOB_CYAN   = 0x8899E6FF;
    private static final int C_BLOB_ROSE   = 0x98FFA8D8;

    private static final int C_BG_TOP    = 0xFFECE9EE;
    private static final int C_BG_MID    = 0xFFE8E5EC;
    private static final int C_BG_BOTTOM = 0xFFE2E6F0;

    public GlassBackground(Context c) {
        super(c);
        setWillNotDraw(false);
        blobPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (startNs == 0L) startNs = System.nanoTime();
        if (anim == null) {
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(1000L);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    invalidate();
                }
            });
        }
        if (!anim.isStarted()) anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;

        basePaint.setShader(new LinearGradient(
                0, 0, w * 0.75f, h * 0.55f,
                new int[]{C_BG_TOP, C_BG_MID, C_BG_BOTTOM},
                new float[]{0f, 0.38f, 1f},
                Shader.TileMode.CLAMP));

        float d = getResources().getDisplayMetrics().density;
        float blur = 46f * d;

        float[] rad = {160f * d, 145f * d, 135f * d, 140f * d, 175f * d, 135f * d};
        float[] blr = {blur, blur * 0.95f, blur * 0.9f, blur * 0.95f, blur * 1.05f, blur * 0.9f};
        int[] col = {C_BLOB_PINK, C_BLOB_PURPLE, C_BLOB_CYAN, C_BLOB_ROSE, C_BLOB_BLUE, C_BLOB_ORANGE};

        for (int i = 0; i < BLOB_COUNT; i++) {
            if (blobs[i] != null && !blobs[i].isRecycled()) blobs[i].recycle();
            int pad = (int) Math.ceil(rad[i] + blr[i] * 1.6f);
            int size = Math.max(pad * 2, 4);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            blobPaint.setColor(col[i]);
            blobPaint.setMaskFilter(new BlurMaskFilter(blr[i], BlurMaskFilter.Blur.NORMAL));
            c.drawCircle(pad, pad, rad[i], blobPaint);
            blobPaint.setMaskFilter(null);
            blobs[i] = bmp;
            halfSize[i] = pad;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.drawRect(0, 0, w, h, basePaint);
        double t = (System.nanoTime() - startNs) * 1e-9;
        for (int i = 0; i < BLOB_COUNT; i++) {
            Bitmap b = blobs[i];
            if (b != null && !b.isRecycled()) {
                float amp = (i < 2) ? 0.28f : 0.38f;
                float cx = w * (0.5f + amp * (float) Math.sin(t * FREQ_X[i] + PH_X[i]));
                float cy = h * (0.5f + amp * (float) Math.cos(t * FREQ_Y[i] + PH_Y[i]));
                canvas.drawBitmap(b, cx - halfSize[i], cy - halfSize[i], bitmapPaint);
            }
        }
    }
}
