package com.aplm123.dl2.feature;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.L;

import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 评论图片查看器：点开评论里的图片时，右上角出现「保存评论图」。
 *
 * 定位方式（不依赖 resource id）：
 *   全屏（宽高 >= 屏幕 90%）+ 含 ImageView + **不含 SurfaceView**
 *   排除 SurfaceView 是为了不误伤视频全屏播放。
 */
public final class PhotoViewer implements Feature {

    private static final String TAG = "photoviewer";
    private static final String MARK = "aplm-dl2-photo-btn";
    /** SharePanel 注入行的 tag，用来认出分享面板。 */
    private static final String SHARE_ROW_TAG = "aplm-dl2-share-row";
    /** 分享词：命中就认为是分享面板，绝不注入。 */
    private static final String[] SHARE_WORDS = {
            "分享", "转发", "复制链接", "私信", "微信",
            "朋友圈", "保存本地", "举报", "下载", "关注"
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<View, Boolean>();
    private static volatile boolean installed;

    public static volatile int injected;
    public static volatile String lastView = "-";

    private volatile static State state = State.IDLE;
    private volatile static String note = "未安装";

    @Override public String id() { return "photo_viewer"; }
    @Override public String title() { return "评论图保存入口"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (installed) { state = State.OK; return true; }
        try {
            XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!(p.thisObject instanceof ViewGroup)) return;
                    final ViewGroup g = (ViewGroup) p.thisObject;
                    MAIN.post(new Runnable() { @Override public void run() { inspect(g); } });
                    MAIN.postDelayed(new Runnable() { @Override public void run() { inspect(g); } }, 220L);
                }
            });
            installed = true;
            state = State.OK;
            note = "已监听全屏图片界面";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装异常: " + t;
            L.e(TAG, "install", t);
            return false;
        }
    }

    private static void inspect(ViewGroup g) {
        try {
            if (!g.isShown() || g.getWidth() == 0 || g.getHeight() == 0) return;
            if (g.findViewWithTag(MARK) != null) return;
            // ① 没缓存到评论图时完全不注入（按钮本来也没东西可存）
            if (CommentImages.count() <= 0) return;
            // ② 分享面板：绝不注入（曾经把面板布局挤乱，整块点不动）
            if (g.findViewWithTag(SHARE_ROW_TAG) != null) return;
            if (looksLikeSharePanel(g)) return;
            View root = g.getRootView();
            synchronized (DONE) {
                if (root != null && DONE.containsKey(root)) return;
            }
            if (!isPhotoViewer(g)) return;
            // ③ 只认自定义容器：之前往 DecorView / 普通 LinearLayout/FrameLayout 里也塞过
            //   浮层（截图里「存评论图」跑到视频页右上角就是这个）。
            if (isGenericContainer(g)) return;

            lastView = g.getClass().getName();
            if (inject(g)) {
                synchronized (DONE) { if (root != null) DONE.put(root, Boolean.TRUE); }
                injected++;
                state = State.OK;
                note = "已注入 " + injected + " 次";
                L.i(TAG, "图片界面注入成功: " + lastView);
            }
        } catch (Throwable t) {
            L.e(TAG, "inspect", t);
        }
    }

    /** 系统通用容器（不能当图片查看器）。 */
    private static boolean isGenericContainer(View v) {
        String n = v.getClass().getName();
        return n.equals("android.widget.LinearLayout")
                || n.equals("android.widget.FrameLayout")
                || n.equals("android.widget.RelativeLayout")
                || n.equals("android.widget.FrameLayout$LayoutParams")
                || n.contains("policy.DecorView")
                || n.contains("PopupWindow$PopupDecorView");
    }

    /** 快速识别分享面板：整棵子树里命中 >= 2 个不同分享词就算。限深 4 层，代价很小。 */
    private static boolean looksLikeSharePanel(View v) {
        java.util.HashSet<String> hits = new java.util.HashSet<String>();
        collectShareWords(v, 0, hits);
        return hits.size() >= 2;
    }

    private static void collectShareWords(View v, int depth, java.util.Set<String> hits) {
        if (v == null || depth > 4 || hits.size() >= 2) return;
        if (v instanceof TextView) {
            String t = String.valueOf(((TextView) v).getText());
            for (String w : SHARE_WORDS) {
                if (t.contains(w)) hits.add(w);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), 20);
            for (int i = 0; i < n; i++) {
                collectShareWords(g.getChildAt(i), depth + 1, hits);
                if (hits.size() >= 2) return;
            }
        }
    }

    /** 全屏 + 有 ImageView + 没有 SurfaceView。 */
    private static boolean isPhotoViewer(ViewGroup g) {
        DisplayMetrics dm = g.getResources().getDisplayMetrics();
        boolean full = g.getWidth() >= dm.widthPixels * 0.9f && g.getHeight() >= dm.heightPixels * 0.9f;
        if (!full) return false;
        int[] st = new int[3];
        scan(g, st, 0);
        return st[0] > 0 && st[1] == 0;
    }

    /** st[0]=ImageView 数, st[1]=SurfaceView 数, st[2]=深度保护。 */
    private static void scan(View v, int[] st, int depth) {
        if (v == null || depth > 8) return;
        String cn = v.getClass().getName();
        if (v instanceof ImageView) st[0]++;
        if (cn.contains("SurfaceView") || cn.contains("TextureView")) st[1]++;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = Math.min(g.getChildCount(), 32);
            for (int i = 0; i < n; i++) scan(g.getChildAt(i), st, depth + 1);
        }
    }

    private static boolean inject(ViewGroup g) {
        try {
            final Context ctx = g.getContext();
            int n = CommentImages.count();

            TextView btn = new TextView(ctx);
            btn.setText(n > 0 ? ("存评论图 " + n) : "存评论图");
            btn.setTextSize(13f);
            btn.setTextColor(Color.WHITE);
            btn.setGravity(Gravity.CENTER);
            btn.setTag(MARK);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(ctx, 18));
            bg.setColor(0xCC1F2937);
            bg.setStroke(dp(ctx, 1), 0xFF4B5563);
            btn.setBackground(bg);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int c = CommentImages.count();
                    if (c == 0) { toast(ctx, "还没缓存到评论图"); return; }
                    CommentImages.saveAll();
                    toast(ctx, "正在保存 " + c + " 张…");
                }
            });

            try {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(ctx, 96), dp(ctx, 36));
                lp.gravity = Gravity.TOP | Gravity.END;
                lp.topMargin = dp(ctx, 76);
                lp.rightMargin = dp(ctx, 14);
                g.addView(btn, lp);
            } catch (Throwable t) {
                g.addView(btn);
            }
            return true;
        } catch (Throwable t) {
            L.e(TAG, "inject", t);
            return false;
        }
    }

    private static int dp(Context ctx, int v) {
        try { return Math.round(v * ctx.getResources().getDisplayMetrics().density); }
        catch (Throwable t) { return v * 3; }
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                try { android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show(); }
                catch (Throwable ignored) { }
            }
        });
    }
}
