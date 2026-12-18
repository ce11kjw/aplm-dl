package com.aplm123.dl2.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * 一套 Canvas 线性图标：24 单位网格、统一 1.75 描边、圆头圆角。
 * 不引 res、不引第三方库；颜色随调用方传入（选中态用 ACCENT，其余用 DIM/FAINT）。
 */
public final class Icons {

    private Icons() { }

    // 底栏
    public static final int PLAY = 1, X = 2, LOG = 3, SET = 4;
    // 功能开关
    public static final int SAVE = 10, ALBUM = 11, SHARE = 12, PURIFY = 13, GLOBE = 14;
    public static final int DL = 15, EYE = 16, LINK = 17, UNLOCK = 18, BLOCK = 19;
    // 小件
    public static final int CHEV = 20, COPY = 21;

    private static final float STROKE = 1.75f;

    public static void draw(Canvas c, int kind, int color, int w, int h) {
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h) / 24f;
        float tx = (w - 24f * s) / 2f, ty = (h - 24f * s) / 2f;
        c.save();
        c.translate(tx, ty);
        c.scale(s, s);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        switch (kind) {
            case PLAY: {
                c.drawRoundRect(new RectF(3, 5, 21, 19), 2.5f, 2.5f, p);
                Path t = new Path();
                t.moveTo(10, 9); t.lineTo(15, 12); t.lineTo(10, 15); t.close();
                c.drawPath(t, p);
                break;
            }
            case X: {
                c.drawLine(5, 5, 19, 19, p);
                c.drawLine(19, 5, 5, 19, p);
                break;
            }
            case LOG: {
                c.drawLine(5, 7, 19, 7, p);
                c.drawLine(5, 12, 14, 12, p);
                c.drawLine(5, 17, 17, 17, p);
                break;
            }
            case SET: {
                slider(c, p, 7, 9);
                slider(c, p, 12, 15);
                slider(c, p, 17, 8);
                break;
            }
            case SAVE: {
                c.drawLine(12, 4, 12, 14, p);
                Path a = new Path();
                a.moveTo(8, 10); a.lineTo(12, 14); a.lineTo(16, 10);
                c.drawPath(a, p);
                c.drawLine(4, 15, 4, 19, p);
                c.drawLine(4, 19, 20, 19, p);
                c.drawLine(20, 19, 20, 15, p);
                break;
            }
            case ALBUM: {
                c.drawRoundRect(new RectF(3, 5, 21, 19), 2.5f, 2.5f, p);
                c.drawCircle(8.5f, 10, 1.5f, p);
                Path m = new Path();
                m.moveTo(4.5f, 17.5f); m.lineTo(9.5f, 12.5f); m.lineTo(12.5f, 15.5f);
                m.lineTo(15.5f, 12.5f); m.lineTo(19.5f, 16.5f);
                c.drawPath(m, p);
                break;
            }
            case SHARE: {
                c.drawCircle(6, 12, 1.9f, p);
                c.drawCircle(17.5f, 6, 1.9f, p);
                c.drawCircle(17.5f, 18, 1.9f, p);
                c.drawLine(7.8f, 11.1f, 15.7f, 6.9f, p);
                c.drawLine(7.8f, 12.9f, 15.7f, 17.1f, p);
                break;
            }
            case PURIFY: {
                Path s4 = new Path();
                s4.moveTo(12, 3); s4.lineTo(13.9f, 10.1f); s4.lineTo(21, 12);
                s4.lineTo(13.9f, 13.9f); s4.lineTo(12, 21); s4.lineTo(10.1f, 13.9f);
                s4.lineTo(3, 12); s4.lineTo(10.1f, 10.1f); s4.close();
                c.drawPath(s4, p);
                break;
            }
            case GLOBE: {
                c.drawCircle(12, 12, 8, p);
                c.drawOval(new RectF(8.2f, 4f, 15.8f, 20f), p);
                c.drawLine(4, 12, 20, 12, p);
                break;
            }
            case DL: {
                c.drawLine(12, 3, 12, 15, p);
                Path a = new Path();
                a.moveTo(7, 10); a.lineTo(12, 15); a.lineTo(17, 10);
                c.drawPath(a, p);
                c.drawLine(5, 20, 19, 20, p);
                break;
            }
            case EYE: {
                Path e = new Path();
                e.moveTo(2.5f, 12);
                e.quadTo(12, 4.5f, 21.5f, 12);
                e.quadTo(12, 19.5f, 2.5f, 12);
                e.close();
                c.drawPath(e, p);
                c.drawCircle(12, 12, 2.6f, p);
                break;
            }
            case LINK: {
                c.save();
                c.rotate(-45, 12, 12);
                c.drawRoundRect(new RectF(1.5f, 9.3f, 11, 14.7f), 2.7f, 2.7f, p);
                c.drawRoundRect(new RectF(13, 9.3f, 22.5f, 14.7f), 2.7f, 2.7f, p);
                c.restore();
                break;
            }
            case UNLOCK: {
                c.drawRoundRect(new RectF(5, 11, 19, 20), 2.2f, 2.2f, p);
                Path sh = new Path();
                sh.moveTo(8, 11); sh.lineTo(8, 8);
                sh.quadTo(8, 4.5f, 12, 4.5f);
                sh.quadTo(16, 4.5f, 16, 8);
                c.drawPath(sh, p);
                c.drawCircle(12, 15.5f, 1.2f, p);
                break;
            }
            case BLOCK: {
                c.drawCircle(12, 12, 8, p);
                c.drawLine(6.4f, 6.4f, 17.6f, 17.6f, p);
                break;
            }
            case CHEV: {
                Path v = new Path();
                v.moveTo(9, 5); v.lineTo(15, 12); v.lineTo(9, 19);
                c.drawPath(v, p);
                break;
            }
            case COPY: {
                c.drawRoundRect(new RectF(4, 4, 16, 16), 2f, 2f, p);
                c.drawRoundRect(new RectF(8, 8, 20, 20), 2f, 2f, p);
                break;
            }
            default:
                break;
        }
        c.restore();
    }

    /** 一条滑杆：左右两段 + 中间圆钮。 */
    private static void slider(Canvas c, Paint p, float y, float knobX) {
        c.drawLine(4, y, knobX - 2.4f, y, p);
        c.drawLine(knobX + 2.4f, y, 20, y, p);
        c.drawCircle(knobX, y, 2.2f, p);
    }

    /** 可直接塞进布局的图标 View。 */
    public static final class IconView extends View {
        private final int kind;
        private int color;

        public IconView(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        public void setColor(int c) {
            if (color == c) return;
            color = c;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            Icons.draw(c, kind, color, getWidth(), getHeight());
        }
    }
}
