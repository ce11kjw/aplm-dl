package com.aplm123.dl2.feature;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.aplm123.dl2.core.Compat;
import com.aplm123.dl2.core.Feature;
import com.aplm123.dl2.core.Store;
import com.aplm123.dl2.core.L;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 分享面板注入：往原生分享面板底部加一行「存封面 / 存头像」。
 *
 * ===== 定位方式（复用 v1 经验，不依赖 resource id）=====
 * 宿主的 resource id 是 aapt 生成的短名（qbw / wqm），每版都变，硬编码必然失效。
 * 这里只看 View 树的结构特征：
 *   ① 类名含 share 且含 panel/dialog/sheet/board，且可点击子项 >= 2
 *   ② 或：位于屏幕 70% 以下 + 文案命中 >= 2 个分享词 + 存在列表类容器
 * 分享词：分享 / 转发 / 复制链接 / 私信 / 微信 / 朋友圈 / 保存本地 / 举报
 *
 * 判定收紧过：v1 原版只要「可点击 >=3 且在屏下 40%」就算，底部任何多按钮容器都会误中。
 */
public final class SharePanel implements Feature {

    private static final String TAG = "share";
    /** 落点配置：0 跟随末尾 / 1 钉在尾部按钮之前 / 2 最顶部（★ v2.7.0）。 */
    private static final String K_ROW_POS = "row_pos";
    private static final String MARK = "aplm-dl2-share-row";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<View, Boolean>();
    private static volatile boolean installed;

    public static volatile int injected;
    public static volatile String lastPanel = "-";

    private static volatile State state = State.IDLE;
    private static volatile String note = "未安装";

    @Override public String id() { return "share_panel"; }
    @Override public String title() { return "分享面板按钮"; }
    @Override public State state() { return state; }
    @Override public String statusText() { return note; }

    @Override
    public boolean install(ClassLoader cl) {
        if (installed) { state = State.OK; return true; }
        try {
            XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!(p.thisObject instanceof ViewGroup)) return;
                    final ViewGroup group = (ViewGroup) p.thisObject;
                    MAIN.post(new Runnable() { @Override public void run() { inspect(group); } });
                    MAIN.postDelayed(new Runnable() { @Override public void run() { inspect(group); } }, 180L);
                }
            });
            installed = true;
            state = State.OK;
            note = "已监听 View 树";
            L.i(TAG, note);
            return true;
        } catch (Throwable t) {
            state = State.FAILED;
            note = "安装异常: " + t;
            L.e(TAG, "install", t);
            return false;
        }
    }

    private static void inspect(ViewGroup group) {
        try {
            if (!group.isShown() || group.getWidth() == 0 || group.getHeight() == 0) return;
            if (group.getChildCount() < 2) return;
            if (group.findViewWithTag(MARK) != null) return;

            View root = group.getRootView();
            synchronized (DONE) {
                if (root != null && DONE.containsKey(root)) return;
            }
            if (!isSharePanel(group)) return;

            lastPanel = group.getClass().getName();
            View inner = createRow(group.getContext());
            if (inner == null) return;

            // 按钮行 + 版本徽标一起注入：徽标必须和按钮同属一个块，
            // 否则会被当成面板的另一个子项，插到不相邻的位置。
            LinearLayout wrap = new LinearLayout(group.getContext());
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.addView(inner, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.addView(versionBadge(group.getContext()), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View row = wrap;
            row.setTag(MARK);
            if (!addRow(group, row)) return;

            synchronized (DONE) {
                if (root != null) DONE.put(root, Boolean.TRUE);
            }
            injected++;
            state = State.OK;
            note = "已注入 " + injected + " 次";
            L.i(TAG, "分享面板注入成功: " + lastPanel);
        } catch (Throwable t) {
            L.e(TAG, "inspect", t);
        }
    }

    /** 复用 v1 收紧后的判据。 */
    private static boolean isSharePanel(ViewGroup group) {
        String className = group.getClass().getName().toLowerCase(Locale.ROOT);
        boolean namedShare = className.contains("share")
                && (className.contains("panel") || className.contains("dialog")
                    || className.contains("sheet") || className.contains("board"));

        int[] location = new int[2];
        group.getLocationOnScreen(location);
        int screenHeight = group.getResources().getDisplayMetrics().heightPixels;
        boolean inLowerScreen = location[1] + group.getHeight() > screenHeight * 0.70f;

        Signals s = new Signals();
        collect(group, s, 0);

        if (namedShare && s.clickable >= 2) return true;
        return inLowerScreen && s.words.size() >= 2 && s.listLike;
    }

    private static final class Signals {
        final Set<String> words = new HashSet<String>();
        int clickable;
        boolean listLike;
    }

    private static final String[] SHARE_WORDS = {
        "分享", "转发", "复制链接", "私信", "微信", "朋友圈", "保存本地", "举报"
    };

    private static void collect(View view, Signals out, int depth) {
        if (view == null || depth > 5) return;
        if (view.isClickable()) out.clickable++;

        String cn = view.getClass().getName().toLowerCase(Locale.ROOT);
        if (cn.contains("recycler") || cn.contains("grid") || cn.contains("viewpager")) {
            out.listLike = true;
        }
        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            for (String w : SHARE_WORDS) {
                if (text.contains(w)) out.words.add(w);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            int limit = Math.min(g.getChildCount(), 24);
            for (int i = 0; i < limit; i++) collect(g.getChildAt(i), out, depth + 1);
        }
    }

    /** 分享面板底部：按宿主原生的样子做「圆形图标 + 下方文字」，一行五个。 */
    private static View createRow(Context ctx) {
        try {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = dp(ctx, 8);
            row.setPadding(pad, pad, pad, pad);

            row.addView(nativeItem(ctx, Icons.COVER, "\u5b58\u5c01\u9762", new View.OnClickListener() {
                @Override public void onClick(View v) { doSave(v.getContext(), true); }
            }));
            row.addView(nativeItem(ctx, Icons.AVATAR, "\u5b58\u5934\u50cf", new View.OnClickListener() {
                @Override public void onClick(View v) { doSave(v.getContext(), false); }
            }));
            row.addView(nativeItem(ctx, Icons.MUSIC, "\u97f3\u4e50", new View.OnClickListener() {
                @Override public void onClick(View v) { doMusic(v.getContext()); }
            }));
            // ★ v2.6.9：这一格原本是「信息」（低频），换成「下载」（最高频）。
            // 不新增第 6 格 —— 360dp 屏上 6 × 52dp 圆圈会贴死；
            // 而「信息」降级进「更多」，那里本来就是低频动作的集合。
            View dl = nativeItem(ctx, Icons.DOWNLOAD, "\u4e0b\u8f7d", new View.OnClickListener() {
                @Override public void onClick(View v) { doVideo(v.getContext()); }
            });
            // 长按选画质：面板一格放不下两档，长按是唯一不占位置的入口
            dl.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(final View v) {
                    final Object aweme = AwemeTracker.last();
                    if (aweme == null) { toast(v.getContext(), "还没读到作品，滑动一下再试"); return true; }
                    UiKit.menu(v.getContext(), "下载画质",
                            new String[]{"原画（无水印）", "省流（低码率）"}, new UiKit.Pick() {
                        @Override public void onPick(int which) {
                            boolean ok = ShareExtras.saveVideo(v.getContext(), aweme, which == 1);
                            toast(v.getContext(), ok ? "已开始下载，进度见通知栏" : "没找到视频地址");
                        }
                    });
                    return true;
                }
            });
            row.addView(dl);
            row.addView(nativeItem(ctx, Icons.MORE, "\u66f4\u591a", new View.OnClickListener() {
                @Override public void onClick(View v) { doMore(v.getContext()); }
            }));
            return row;
        } catch (Throwable t) {
            L.e(TAG, "createRow", t);
            return null;
        }
    }

    /**
     * 宿主版本徽标（★ v2.7.1）：版本号 + 适配状态，**两行**，颜色随状态变。
     *
     * 为什么值得占两行：hook 吃的是混淆名，宿主一升级就整批失效，
     * 而失效的表现是"按钮还在、点了没反应"。绿/红是最快的一眼判断，
     * 比让用户去翻日志或问"为什么没用"便宜得多。
     */
    private static View versionBadge(Context ctx) {
        String ver = null;
        int code = 0;
        try {
            ver = Compat.hostVersion(ctx);
            code = Compat.hostVersionCode(ctx);
        } catch (Throwable ignored) { }

        boolean known = ver != null && ver.length() > 0;
        boolean ok = known && Compat.adapted(ver);

        // 配色：浅色面板底上用中深度的绿/红，都能过对比度
        final int green = 0xff12a150;
        final int red = 0xffe03b32;
        final int grey = 0xff8b95a7;
        int color = !known ? grey : (ok ? green : red);

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(ctx, 2), 0, dp(ctx, 8));

        TextView line1 = new TextView(ctx);
        line1.setText(!known ? "宿主版本未知"
                : "TikTok " + ver + (code > 0 ? "  (" + code + ")" : ""));
        line1.setTextSize(11f);
        line1.setTextColor(color);
        line1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        line1.setGravity(Gravity.CENTER);
        line1.setSingleLine(true);
        box.addView(line1);

        TextView line2 = new TextView(ctx);
        line2.setText(!known ? "无法判断适配状态" : (ok ? "已适配" : "未适配"));
        line2.setTextSize(10f);
        line2.setTextColor(color);
        line2.setGravity(Gravity.CENTER);
        line2.setSingleLine(true);
        box.addView(line2);

        // 未适配时把"适配哪些版本"也写出来 —— 用户能立刻判断要不要降级
        if (known && !ok) {
            TextView line3 = new TextView(ctx);
            line3.setText("适配版本：" + Compat.supportedList());
            line3.setTextSize(9f);
            line3.setTextColor(grey);
            line3.setGravity(Gravity.CENTER);
            box.addView(line3);
        }
        return box;
    }

    /**
     * 单个原生风格分享项：浅色圆形底 + 居中符号 + 下方文字。
     * 尺寸参考宿主：图标 52dp、文字 11sp、各项等宽。
     */
    private static View nativeItem(Context ctx, final int which, String label, View.OnClickListener l) {
        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setPadding(0, dp(ctx, 4), 0, dp(ctx, 4));

        // 圆底 + 符号
        FrameLayout circle = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xfff1f2f4);            // 宿主第二排图标的浅灰底
        circle.setBackground(bg);

        ImageView icon = new ImageView(ctx);
        // 注意：不能用 setImageResource(R.drawable.x) —— 注入环境里那会去宿主的资源表找，
        // 本模块的资源 ID 在宿主里不存在，结果就是空圆。所以图标由 Icons 现画。
        icon.setImageDrawable(Icons.get(ctx, which));
        circle.addView(icon, new FrameLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24), Gravity.CENTER));

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 52));
        item.addView(circle, clp);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(11f);
        tv.setTextColor(0xff161823);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(ctx, 6);
        item.addView(tv, tlp);

        item.setClickable(true);
        item.setOnClickListener(l);

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        item.setLayoutParams(ilp);
        return item;
    }

    /** 存封面 / 存头像。 */
    private static void doSave(Context ctx, boolean cover) {
        Object aweme = AwemeTracker.last();
        if (aweme == null) { toast(ctx, "还没读到作品，滑动一下再试"); return; }
        if (cover) {
            ExtraAssets.saveCoverOnly(aweme);
            toast(ctx, "正在保存封面…");
        } else {
            ExtraAssets.saveAvatarOnly(aweme);
            toast(ctx, "正在保存头像…");
        }
        L.i(TAG, (cover ? "存封面" : "存头像") + " 触发");
    }

    /** 下载背景音乐到 Music/aplm-dl。 */
    private static void doMusic(Context ctx) {
        Object aweme = AwemeTracker.last();
        if (aweme == null) { toast(ctx, "还没读到作品，滑动一下再试"); return; }
        boolean ok = ShareExtras.saveMusic(ctx, aweme);
        toast(ctx, ok ? "正在下载音乐…" : "这条作品没有音乐地址");
        L.i(TAG, "下载音乐 " + (ok ? "已触发" : "失败"));
    }

    /**
     * 下载无水印视频（★ v2.6.9 起在面板上，v2.7.0 补去重）。
     *
     * 去重不是"防呆"，是防相册堆垃圾：同一条刷到两次、手滑点两次，
     * 相册里就是两份同样的 mp4，文件名不同还看不出来是重复的。
     * 记过的先问一句，用户说再来一份就照下。
     */
    private static void doVideo(final Context ctx) {
        final Object aweme = AwemeTracker.last();
        if (aweme == null) { toast(ctx, "还没读到作品，滑动一下再试"); return; }
        final String id = ShareExtras.awemeId(aweme);
        if (DoneLog.has(id)) {
            UiKit.menu(ctx, "这条已经存过", new String[]{"仍然再存一份", "取消"}, new UiKit.Pick() {
                @Override public void onPick(int which) {
                    if (which == 0) startVideo(ctx, aweme);
                }
            });
            return;
        }
        startVideo(ctx, aweme);
    }

    private static void startVideo(Context ctx, Object aweme) {
        boolean ok = ShareExtras.saveVideo(ctx, aweme);
        // 进度改走通知栏，别再用"正在下载…"这种没有下文的提示
        toast(ctx, ok ? "已开始下载，进度见通知栏" : "没找到视频地址");
        L.i(TAG, "下载视频 " + (ok ? "已触发" : "失败"));
    }

    /** 作品信息卡。带一键复制无水印直链（★ v2.7.0）。 */
    private static void doInfo(final Context ctx) {
        final Object aweme = AwemeTracker.last();
        if (aweme == null) { toast(ctx, "还没读到作品，滑动一下再试"); return; }
        final String direct = ShareExtras.videoDirectUrl(aweme);
        if (direct == null) {
            UiKit.info(ctx, "视频信息", ShareExtras.infoText(aweme));
            return;
        }
        UiKit.info(ctx, "视频信息", ShareExtras.infoText(aweme), "复制直链", new Runnable() {
            @Override public void run() { copyText(ctx, direct, "无水印直链已复制"); }
        });
    }

    /** 复制到剪贴板。UiKit 里那份是私有的，这里只要一行。 */
    private static void copyText(Context ctx, String text, String msg) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return;
            cm.setPrimaryClip(android.content.ClipData.newPlainText("墨存", text));
            toast(ctx, msg);
        } catch (Throwable t) {
            toast(ctx, "复制失败");
        }
    }

    /** 更多：信息 / 图集 / 插眼 / 列表 / 历史 / 诊断 / 评论图 / 设置 / 落点。 */
    private static void doMore(final Context ctx) {
        final Object aweme = AwemeTracker.last();
        final int pos = Store.getInt(K_ROW_POS, 0);
        final String[] items = {
                "视频信息",
                "图集全部保存",
                "视频插眼",
                "插眼列表",
                "下载历史",
                "画质诊断",
                "存评论图",
                "模块设置",
                "按钮位置：" + posName(pos),
        };
        UiKit.menu(ctx, "墨存", items, new UiKit.Pick() {
            @Override public void onPick(int which) {
                switch (which) {
                    case 0:
                        doInfo(ctx);
                        break;
                    case 1: {
                        if (aweme == null) { toast(ctx, "还没读到作品"); break; }
                        int n = ShareExtras.saveAlbum(ctx, aweme);
                        toast(ctx, n > 0 ? "正在保存 " + n + " 张原图…" : "这条不是图集，或读不到图片");
                        break;
                    }
                    case 2:
                        if (aweme == null) { toast(ctx, "还没读到作品"); break; }
                        toast(ctx, ShareExtras.pin(aweme) ? "已插眼" : "插眼失败");
                        break;
                    case 3:
                        UiKit.info(ctx, "插眼列表", ShareExtras.pinsText());
                        break;
                    case 4:
                        UiKit.info(ctx, "下载历史", HistoryLog.text());
                        break;
                    case 5:
                        if (aweme == null) { toast(ctx, "还没读到作品"); break; }
                        UiKit.info(ctx, "画质诊断", ShareExtras.diagnoseText(aweme));
                        break;
                    case 6: {
                        int c = CommentImages.count();
                        if (c == 0) { toast(ctx, "还没缓存到评论图"); break; }
                        CommentImages.saveAll();
                        toast(ctx, "正在保存 " + c + " 张…");
                        break;
                    }
                    case 7:
                        if (!ShareExtras.openSettings(ctx)) toast(ctx, "打不开模块 App");
                        break;
                    case 8:
                        // 已注入的那一行不会重排 —— 位置在注入那一刻才被读取
                        Store.setStr(K_ROW_POS, String.valueOf((pos + 1) % 3));
                        toast(ctx, "已切换，下次打开分享面板生效");
                        break;
                    default: break;
                }
            }
        });
    }

    private static String posName(int p) {
        if (p == 1) return "钉在底部按钮之上";
        if (p == 2) return "插到最顶部";
        return "跟随最后一行";
    }

    private static int dp(Context ctx, int v) {
        try {
            return Math.round(v * ctx.getResources().getDisplayMetrics().density);
        } catch (Throwable t) {
            return v * 3;
        }
    }

    /** 按容器类型选插入方式；失败返回 false。 */
    private static boolean addRow(ViewGroup group, View row) {
        try {
            if (group instanceof LinearLayout) {
                LinearLayout ll = (LinearLayout) group;
                if (ll.getOrientation() == LinearLayout.VERTICAL) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    // 落点可配（★ v2.7.0）：面板底部常驻"取消/举报"，插在它们下面会很怪
                    int pos = Store.getInt(K_ROW_POS, 0);
                    int n = ll.getChildCount();
                    if (pos == 2) ll.addView(row, 0, lp);
                    else if (pos == 1 && n > 1) ll.addView(row, n - 1, lp);
                    else ll.addView(row, lp);
                    return true;
                }
                return false;
            }
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.gravity = Store.getInt(K_ROW_POS, 0) == 2 ? Gravity.TOP : Gravity.BOTTOM;
            group.addView(row, flp);
            return true;
        } catch (Throwable t) {
            L.e(TAG, "addRow", t);
            return false;
        }
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) { }
            }
        });
    }
}
