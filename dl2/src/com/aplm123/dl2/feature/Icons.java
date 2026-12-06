package com.aplm123.dl2.feature;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * 分享面板的矢量图标：直接用 Canvas 画，不走资源。
 *
 * ⚠️ 为什么不用 res/drawable：注入代码跑在宿主进程里，`R.drawable.xxx` 是本模块的
 * 资源 ID，交给宿主的 Resources 解析会找不到 ⇒ 圆形里什么都没有（实测过）。
 * 所以这里全部按 24 单位坐标系程序化绘制。
 */
final class Icons {

    static final int COVER = 0;
    static final int AVATAR = 1;
    static final int MUSIC = 2;
    static final int INFO = 3;
    static final int MORE = 4;
    /** ★ v2.6.9：分享面板的「下载」—— 与 INFO 换位，信息降级进「更多」。 */
    static final int DOWNLOAD = 5;

    private static final int SIZE_DP = 24;
    private static final int INK = 0xff161823;

    private static final Drawable[] CACHE = new Drawable[6];

    private Icons() { }

    static synchronized Drawable get(Context ctx, int which) {
        Drawable d = CACHE[which];
        if (d != null) return d;

        float density = ctx.getResources().getDisplayMetrics().density;
        int px = Math.round(SIZE_DP * density);

        Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float k = px / 24f;                 // 24 单位 → 像素
        c.scale(k, k);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(INK);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        switch (which) {
            case COVER:  drawCover(c, p); break;
            case AVATAR: drawAvatar(c, p); break;
            case MUSIC:  drawMusic(c, p); break;
            case INFO:     drawInfo(c, p); break;
            case DOWNLOAD: drawDownload(c, p); break;
            default:       drawMore(c, p); break;
        }

        d = new BitmapDrawable(ctx.getResources(), bmp);
        CACHE[which] = d;
        return d;
    }

    private static void drawCover(Canvas c, Paint p) {
        c.drawRect(new RectF(3.6f, 5.4f, 20.4f, 18.6f), p);
        Path hill = new Path();
        hill.moveTo(4f, 17.2f);
        hill.lineTo(8.8f, 12.4f);
        hill.lineTo(12.7f, 16.3f);
        hill.lineTo(15.6f, 13.4f);
        hill.lineTo(20f, 17.8f);
        c.drawPath(hill, p);
        c.drawCircle(8.4f, 8.6f, 1.5f, p);
    }

    private static void drawAvatar(Canvas c, Paint p) {
        c.drawCircle(12f, 8.6f, 3.4f, p);
        RectF body = new RectF(5.2f, 13.8f, 18.8f, 25.4f);
        Path shoulder = new Path();
        shoulder.addArc(body, 180f, 180f);
        c.drawPath(shoulder, p);
    }

    private static void drawMusic(Canvas c, Paint p) {
        c.drawCircle(9.2f, 16.6f, 2.1f, p);
        Path stem = new Path();
        stem.moveTo(11.3f, 16.6f);
        stem.lineTo(11.3f, 6.2f);
        stem.lineTo(17.9f, 4.8f);
        stem.lineTo(17.9f, 15.2f);
        c.drawPath(stem, p);
        c.drawCircle(15.8f, 15.2f, 2.1f, p);
    }

    private static void drawInfo(Canvas c, Paint p) {
        c.drawCircle(12f, 12f, 8.2f, p);
        c.drawLine(12f, 11.2f, 12f, 16.6f, p);
        Paint dot = new Paint(p);
        dot.setStyle(Paint.Style.FILL);
        dot.setStrokeCap(Paint.Cap.ROUND);
        dot.setStrokeWidth(2f);
        c.drawPoint(12f, 7.9f, dot);
    }

    /** 下载：向下的箭头 + 底座横线。与其它图标同为 24 单位、1.7 描边。 */
    private static void drawDownload(Canvas c, Paint p) {
        c.drawLine(12f, 4.2f, 12f, 15.2f, p);          // 竖干
        c.drawLine(8.2f, 11.4f, 12f, 15.4f, p);        // 左撇
        c.drawLine(15.8f, 11.4f, 12f, 15.4f, p);       // 右撇
        c.drawLine(7f, 19.4f, 17f, 19.4f, p);          // 底座
    }

    private static void drawMore(Canvas c, Paint p) {
        Paint fill = new Paint(p);
        fill.setStyle(Paint.Style.FILL);
        c.drawCircle(6f, 12f, 1.3f, fill);
        c.drawCircle(12f, 12f, 1.3f, fill);
        c.drawCircle(18f, 12f, 1.3f, fill);
    }
}
