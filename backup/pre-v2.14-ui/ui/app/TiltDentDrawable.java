package com.aplm123.dl.ui.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.aplm123.dl.ui.CardBg;

/**
 * v2.07 拟态玻璃卡片的"可变形"卡底。
 *
 * 三层叠加：
 *   A. 倾斜   按住卡片边缘时整卡做 3D 旋转，并让聚光中心在卡内反向移动
 *             （受光面转了，高光必须跟着走，否则像贴图没转）。
 *   B. 凹陷   按住中心区时以触点为圆心局部压暗 + 边缘亮环。
 *   C. 悬空   常态有卡外投影；按下时卡片下沉、投影收紧。
 *
 * 投影实现的关键取舍：
 *   不能用 View.setShadowLayer —— 硬件加速下它只对文字生效。
 *   不能用 saveLayer + 模糊 —— 卡片流滚动时反复分配离屏位图，必掉帧。
 *   这里用**预渲染一次**的模糊位图：首次 draw 时按卡尺寸生成一张带
 *   BlurMaskFilter 的圆角矩形阴影，之后每帧只 drawBitmap（可调 alpha
 *   与 matrix）。一次生成，长期复用。
 */
final class TiltDentDrawable extends Drawable {
    // v2.07c：阴影位图静态共享；余量按模糊半径严格推导。

    // ---- 凹陷 ----
    private static final float R_DP      = 90f;
    private static final float DARK_MAX  = 0.22f;
    private static final float DARK_LIFT = -0.10f;
    private static final float RING_R    = 0.92f;
    private static final float RING_W_DP = 1.2f;
    private static final float RING_MAX  = 0.50f;
    private static final float SPOT_R_DP = 26f;
    private static final float SPOT_MAX  = 0.07f;

    // ---- 倾斜 ----
    private static final float MAX_TILT      = 7f;
    private static final float EDGE_BAND     = 0.20f;
    private static final float LIGHT_SHIFT   = 0.18f;
    private static final float FAR_DIM       = 0.10f;
    private static final float NEAR_LIFT     = 0.06f;
    private static final float CAMERA_FACTOR = 8f;

    // ---- 悬空 ----
    private static final float SH_BLUR_DP   = 12f;
    private static final float SH_Y_DP      = 6f;
    private static final float SH_ALPHA     = 0.22f;
    private static final float SH_BLUR_OFF  = 8f;
    private static final float SH_Y_OFF     = 3.5f;
    private static final float SH_ALPHA_OFF = 0.16f;
    private static final float PRESS_SINK_DP = 3f;
    /**
     * v2.11a：阴影位图缩放。
     *
     * 位图是 (w + pad*2) x (h + pad*2 + offY) 的 ARGB_8888 —— 731x874 的卡
     * 就接近 3MB。它是静态共享的，但绘制时还要求硬件层把它当成纹理上传，
     * 部分 ROM/GPU 对超大位图会直接放弃，表现出来就是一条横贯卡片的亮弧
     * （软件层画了、硬件层没画）。
     *
     * 这里统一把位图按 0.5 分辨率生成，绘制时用 Matrix 放大 —— 阴影本来
     * 就是模糊的，降采样肉眼看不出，纹理尺寸降到 1/4。
     */
    private static final float SH_BMP_SCALE = 0.5f;

    /**
     * v2.11a：浅色主题的阴影要淡得多。
     *
     * 深色背景上 22% 黑是「浮起」，白背景上同一个 22% 会读成一条脏边 ——
     * 这是截图里卡片周围那圈灰弧难看的主因。
     */
    private static final float SH_ALPHA_LIGHT_K = 0.45f;

    private final Context ctx;
    private final float density;
    private final CardBg base;
    private final int color;
    private final boolean dark;

    private float touchX = -1f, touchY = -1f;
    private float depth = 0f;
    private float tiltX = 0f, tiltY = 0f;
    private float sizeFactor = 1f;
    private boolean active = false;

    private final Paint pDark   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRing   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSpot   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBmp    = new Paint(Paint.FILTER_BITMAP_FLAG);

    private final Camera camera = new Camera();
    private final Matrix mtx = new Matrix();
    private final Matrix shMtx = new Matrix();
    private final Path pClipPath = new Path();
    private final RectF rf = new RectF();

    /**
     * v2.07c：阴影位图**静态共享**。
     *
     * 之前每张卡各持一张：5 张卡 × (731×874 px × 4B) ≈ 12.5MB。
     * 首页 5 张卡尺寸完全相同，没必要各存一份。
     * 共享后只留一张，约 2.5MB；尺寸变化（如旋转屏）时自动重建。
     *
     * 用 static 是因为这些 Drawable 同属一个进程内的首页，
     * 生命周期一致；不持有 Context，不会泄漏。
     */
    private static Bitmap sShadowBmp;
    private static int sShadowW, sShadowH;
    /** 生成位图时用的缩放比例（尺寸变化会重建）。 */
    private static float sShadowScale = SH_BMP_SCALE;

    /** 阴影位图内存回收（页面销毁时可调，当前不强制）。 */
    static void recycleShadow() {
        if (sShadowBmp != null && !sShadowBmp.isRecycled()) {
            sShadowBmp.recycle();
        }
        sShadowBmp = null;
        sShadowW = 0;
        sShadowH = 0;
    }

    TiltDentDrawable(Context ctx, int color) {
        this.ctx = ctx;
        this.color = color;
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.base = new CardBg(ctx, color, AppSkin.R_CARD);
        this.dark = luminance(color) < 0.5f;

        pDark.setStyle(Paint.Style.FILL);
        pRing.setStyle(Paint.Style.STROKE);
        pRing.setStrokeWidth(Math.max(1f, dp(RING_W_DP)));
        pRing.setColor(dark ? 0x2effffff : 0x6bffffff);
        pSpot.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) { return v * density; }

    private static float luminance(int c) {
        return (float) (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255f;
    }

    /** 按比例缩放 RGB 近似 HLS 明度偏移。 */
    private static int shiftL(int c, float dl) {
        double rr = Color.red(c) / 255.0, gg = Color.green(c) / 255.0, bb = Color.blue(c) / 255.0;
        double max = Math.max(rr, Math.max(gg, bb)), min = Math.min(rr, Math.min(gg, bb));
        double l = (max + min) / 2.0;
        double nl = Math.max(0, Math.min(1, l + dl));
        double k = l > 0.0001 ? nl / l : 1;
        int nr = (int) Math.max(0, Math.min(255, rr * k * 255));
        int ng = (int) Math.max(0, Math.min(255, gg * k * 255));
        int nb = (int) Math.max(0, Math.min(255, bb * k * 255));
        return (c & 0xff000000) | (nr << 16) | (ng << 8) | nb;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ================= 状态入口 =================

    /** 按下/移动。返回 true 表示落在边缘区（触发倾斜）。 */
    boolean press(float x, float y, float contactSize, float pressure) {
        touchX = x; touchY = y;
        active = true;

        float sf = 1f;
        if (contactSize > 0f) sf = 0.75f + 0.5f * Math.min(1f, contactSize * 4f);
        sizeFactor = sf;

        float w = getBounds().width(), h = getBounds().height();
        if (w <= 0 || h <= 0) return false;

        float ex = Math.min(x, w - x) / (w * 0.5f);
        float ey = Math.min(y, h - y) / (h * 0.5f);
        float near = Math.min(ex, ey);

        if (near < EDGE_BAND) {
            float strength = 1f - near / EDGE_BAND;
            float pf = 0.6f + 0.4f * Math.max(0f, Math.min(1f, pressure));
            float amt = strength * pf;

            float nx = (x - w * 0.5f) / (w * 0.5f);
            float ny = (y - h * 0.5f) / (h * 0.5f);

            tiltY = -clamp(nx, -1f, 1f) * MAX_TILT * amt;
            tiltX =  clamp(ny, -1f, 1f) * MAX_TILT * amt;

            if (depth < 0.3f) depth = 0.3f;
            applyLight();
            invalidateSelf();
            return true;
        }

        tiltX = 0f; tiltY = 0f;
        if (depth < 0.15f) depth = 0.15f;
        applyLight();
        invalidateSelf();
        return false;
    }

    /**
     * 倾斜 → 光照。受光面转了，聚光中心必须在卡内反向移动。
     * 例：卡片右倾（tiltY < 0），左侧翘起更朝向光源 → 光往左移。
     */
    private void applyLight() {
        if (tiltX == 0f && tiltY == 0f) {
            base.resetLightShift();
            return;
        }
        float k = 1f / MAX_TILT;
        // v2.11：基准光源跟随 CardBg.SPOT_CX/CY（0.72/0.14，右上）。
        // 之前这里写死 0.24/0.10，与 CardBg 的新光源脱节，倾斜时
        // 光照会突然跳到卡片左侧。两处必须同源。
        float cx = 0.72f + (-tiltY * k) * LIGHT_SHIFT;
        float cy = 0.14f + ( tiltX * k) * LIGHT_SHIFT;
        float mag = Math.min(1f, (Math.abs(tiltX) + Math.abs(tiltY)) * k * 0.5f);
        base.setLightShift(clamp(cx, 0.02f, 0.98f), clamp(cy, 0.02f, 0.98f),
                FAR_DIM * mag, NEAR_LIFT * mag);
    }

    void setDepth(float d) {
        depth = clamp(d, 0f, 1f);
        invalidateSelf();
    }

    void release() {
        active = false;
        tiltX = 0f; tiltY = 0f;
        touchX = -1f; touchY = -1f;
        base.resetLightShift();
        invalidateSelf();
    }

    float depth() { return depth; }
    boolean isActive() { return active; }

    // ================= 绘制 =================

    @Override
    public void draw(Canvas c) {
        final RectF b = rf;
        b.set(getBounds());
        final int w = (int) b.width(), h = (int) b.height();
        if (w <= 0 || h <= 0) return;

        final float rad = dp(AppSkin.R_CARD);
        final int save = c.save();

        drawShadow(c, b, rad, w, h);

        if (tiltX != 0f || tiltY != 0f) {
            final float cx = b.centerX(), cy = b.centerY();
            camera.save();
            camera.rotateX(tiltX);
            camera.rotateY(tiltY);
            camera.setLocation(0f, 0f, -CAMERA_FACTOR * density * 100f);
            camera.getMatrix(mtx);
            camera.restore();
            mtx.preTranslate(-cx, -cy);
            mtx.postTranslate(cx, cy);
            c.concat(mtx);
        } else if (active) {
            c.translate(0f, PRESS_SINK_DP * depth * density);
        }

        pClipPath.reset();
        pClipPath.addRoundRect(b, rad, rad, Path.Direction.CW);
        c.clipPath(pClipPath);

        base.setBounds((int) b.left, (int) b.top, (int) b.right, (int) b.bottom);
        base.draw(c);

        if (active && touchX >= 0f && depth > 0.01f) {
            drawDent(c, b);
        }

        c.restoreToCount(save);
    }

    /**
     * 卡外投影。用预渲染的模糊位图，避免每帧 saveLayer。
     * 阴影位图尺寸 = 卡尺寸 + 左右各 blur，高度额外加 blur 容纳下移。
     */
    private void drawShadow(Canvas c, RectF b, float rad, int w, int h) {
        final float dy = active ? dp(SH_Y_OFF) : dp(SH_Y_DP);
        final float al = active ? SH_ALPHA_OFF : SH_ALPHA;

        // v2.07c：余量严格按模糊半径推导。
        // 位图里矩形相对位图左上角位于 (pad, pad + SH_Y_DP)，
        // 模糊会向四周扩散 blurPx，所以 pad 必须 >= blurPx，
        // 底部还要多留 SH_Y_DP + blurPx。之前只加固定 +2，是靠巧合够用。
        final float blurPx = dp(SH_BLUR_DP) * 0.6f;
        final int pad = (int) Math.ceil(Math.max(dp(SH_BLUR_DP), blurPx)) + 2;
        final int offY = (int) Math.ceil(dp(SH_Y_DP));
        final int fw = w + pad * 2;
        final int fh = h + pad * 2 + offY;

        final float sc = SH_BMP_SCALE;
        final int lw = Math.max(1, (int) (fw * sc));
        final int lh = Math.max(1, (int) (fh * sc));
        if (sShadowBmp == null || sShadowW != lw || sShadowH != lh
                || Math.abs(sShadowScale - sc) > 0.001f || sShadowBmp.isRecycled()) {
            sShadowBmp = makeShadow(lw, lh, fw, fh, sc, rad);
            sShadowW = lw; sShadowH = lh; sShadowScale = sc;
        }
        if (sShadowBmp == null) return;

        // 浅色主题整体减淡，否则白底上是一圈脏灰
        final float alpha = dark ? al : al * SH_ALPHA_LIGHT_K;
        pBmp.setAlpha((int) (alpha * 255));
        pBmp.setColorFilter(null);
        // 位图内矩形左上角 = (pad, pad + SH_Y_DP)。要让矩形对齐卡片的 b.top，
        // 需要把位图向上移 (pad + SH_Y_DP)，再叠加按下的 dy 收缩。
        shMtx.reset();
        // 位图是 fw x fh 的 sc 倍缩小版，先放大回原尺寸再平移对齐
        shMtx.setScale(1f / sc, 1f / sc);
        shMtx.postTranslate(b.left - pad, b.top - pad - dp(SH_Y_DP) + dy);
        c.drawBitmap(sShadowBmp, shMtx, pBmp);
    }

    /** 一次性生成：模糊的圆角矩形（黑）。 */
    private Bitmap makeShadow(int bw, int bh, int fw, int fh, float sc, float rad) {
        try {
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas cc = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.BLACK);
            float blurPx = dp(SH_BLUR_DP) * 0.6f * sc;
            if (blurPx > 0.1f) {
                p.setMaskFilter(new BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL));
            }
            // v2.11a：在位图自己的坐标系里按 sc 缩放绘制。
            // 原来传的是位图尺寸，矩形却按原始像素画 —— 一旦缩小位图，
            // 矩形会被裁到只剩一角。
            cc.scale(sc, sc);
            final float left = (bw / sc - fw) / 2f;
            final float top  = (bh / sc - fh) / 2f;
            RectF rr = new RectF(left, top, left + fw, top + fh);
            cc.drawRoundRect(rr, rad, rad, p);
            return bmp;
        } catch (Throwable t) {
            // 极端情况（内存不足 / 硬件不支持）就放弃阴影，不影响卡片本体
            return null;
        }
    }

    private void drawDent(Canvas c, RectF b) {
        final float R = dp(R_DP) * sizeFactor;
        final float t = depth;

        int darkCol = shiftL(color, DARK_LIFT);
        int aDark = (int) (DARK_MAX * 255 * t);
        pDark.setShader(new RadialGradient(touchX, touchY, R,
                new int[]{(aDark << 24) | (darkCol & 0x00ffffff), 0},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(touchX, touchY, R, pDark);
        pDark.setShader(null);

        float dx = touchX - b.centerX(), dy = touchY - b.centerY();
        double ang = Math.toDegrees(Math.atan2(dy, dx));
        double vis = 0.35 + 0.65 * Math.max(0, Math.cos(Math.toRadians(ang - 225)));
        pRing.setAlpha((int) (RING_MAX * 255 * t * vis));
        c.drawCircle(touchX, touchY, R * RING_R, pRing);

        int aSpot = (int) (SPOT_MAX * 255 * t);
        pSpot.setShader(new RadialGradient(touchX, touchY, dp(SPOT_R_DP),
                new int[]{(aSpot << 24) | 0x00ffffff, 0},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(touchX, touchY, dp(SPOT_R_DP), pSpot);
        pSpot.setShader(null);
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
