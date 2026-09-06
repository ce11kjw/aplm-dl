package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.util.FloatBall;

import android.graphics.Bitmap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 往抖音原生分享面板底部插一行「保存到相册」。
 *
 * 为什么这样定位：抖音的 resource id 是 aapt 生成的短名（qbw / wqm），每版都变，
 * 硬编码等于每次升级都失效。这里只看 View 树的结构特征 —— 类名、文案、子控件类型、
 * 屏幕位置，这些跨版本稳定得多。做法参考 dou-plus（github.com/ldykxmm/dou-plus），
 * 但判定条件收紧了：它只要"可点击子项 ≥3 且位于屏幕 40% 以下"就算分享面板，
 * 抖音底部任何多按钮容器都会误中。
 *
 * 长按这一行出诊断菜单 —— 模块跑在宿主进程，独立 APP 在另一个进程，
 * 两边不共享内存；要看"hook 上了几个 getter"只能在宿主内展示。
 */
public final class SharePanelHook {
    private static final String TAG = "aplm-dl/share";
    private static final String MARK = "aplm-dl-share-save";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean installed;

    /**
     * 已插过按钮的窗口。
     *
     * 真机日志显示同一个面板会被插 4 行：面板打开后子 View 也会触发
     * onAttachedToWindow，而它们的子树同样含分享词、同样在屏幕下方、
     * 同样有 RecyclerView，于是重复命中：
     *   WrapSizeLinearLayout      ← 真面板
     *   ConstraintLayout          ← 子容器
     *   LinearLayoutCompat        ← 子容器
     *   RecyclerView              ← 子容器
     * 按 getRootView() 去重 —— 同一 Dialog 的所有 View 共享一个 rootView，
     * 而父 View 先 attach，所以留下的是最外层那个正确容器。
     * WeakHashMap 保证窗口销毁后自动清除，下次打开能重新插。
     */
    private static final WeakHashMap<View, Boolean> DONE = new WeakHashMap<>();

    /**
     * 面板配色。两套——
     * 拖到底部的分享面板在亮色与深色主题下背景差很大，
     * 写死近黑色文字在深色面板上基本看不见。运行时采样背景后选。
     */
    private static final int LIGHT_PRIMARY = 0xff161823;
    private static final int LIGHT_SECOND = 0xff8a8b91;
    private static final int LIGHT_DIVIDER = 0x14000000;
    private static final int DARK_PRIMARY = 0xffe8e8ec;
    private static final int DARK_SECOND = 0xff9a9aa2;
    private static final int DARK_DIVIDER = 0x1fffffff;

    private SharePanelHook() {}

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof ViewGroup)) return;
                final ViewGroup group = (ViewGroup) param.thisObject;
                // 面板内容常常是异步填充的，attach 当时子树还是空的，
                // 所以立刻查一次 + 延迟再查一次。
                MAIN.post(new Runnable() {
                    @Override public void run() { inspect(group); }
                });
                MAIN.postDelayed(new Runnable() {
                    @Override public void run() { inspect(group); }
                }, 180L);
            }
        });
        XposedBridge.log(TAG + ": observer installed");
    }

    private static void inspect(ViewGroup group) {
        if (!group.isShown() || group.getWidth() == 0 || group.getHeight() == 0) return;
        if (group.getChildCount() < 2 || group.findViewWithTag(MARK) != null) return;

        View root = group.getRootView();
        synchronized (DONE) {
            if (root != null && DONE.containsKey(root)) return;
        }

        Diag.panelInspected();
        if (!isSharePanel(group)) return;
        Diag.panelMatched(group.getClass().getName());

        try {
            // v1.36：接管原生「下载 / Save video / 保存至相册」按钮 ——
            // 文字图标位置全不动，只换点击：走统一入口
            //（视频→球进度；多图→先弹选择照片）。
            Diag.nativeHooked = hijackNativeDownload(group);

            addRow(group, createSaveRow(group));
            synchronized (DONE) {
                if (root != null) DONE.put(root, Boolean.TRUE);
            }
            Diag.rowInjected();
            XposedBridge.log(TAG + ": save row added to " + group.getClass().getName());
        } catch (Throwable t) {
            Diag.error("inject", t);
            XposedBridge.log(TAG + ": add row failed " + t);
        }
    }

    /**
     * 按容器类型选插入方式。
     *
     * 原先无条件 group.addView(row)，在三类容器上都会错位：
     *   FrameLayout        —— child 默认堆在左上角，直接盖住面板内容
     *   RelativeLayout     —— 无规则时同样堆左上角
     *   横向 LinearLayout  —— 整行被当成一列挤进去，挤窄原有按钮
     * 抖音面板外层常是 WrapSizeLinearLayout（竖向），但匹配也会
     * 命中 ConstraintLayout / FrameLayout 子容器，必须分型处理。
     */
    private static void addRow(ViewGroup group, View row) {
        int margin = dp(group, 12);

        // ConstraintLayout 必须最先判，而且不能用 instanceof（详见 isConstraint 的注释）。
        if (isConstraint(group)) {
            if (addToConstraint(group, row, margin)) return;
            // 反射失败才往下走兼容路径
        }

        if (group instanceof LinearLayout) {
            LinearLayout parent = (LinearLayout) group;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (parent.getOrientation() == LinearLayout.HORIZONTAL) {
                // 横向容器塞不下一整行，改插到它的竖向祖先上。
                ViewGroup column = findVerticalAncestor(parent);
                if (column != null) { addRow(column, row); return; }
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                Diag.lastInjectMode = "横向 LinearLayout（降级为一列）";
            } else {
                Diag.lastInjectMode = "竖向 LinearLayout（append）";
            }
            lp.leftMargin = lp.rightMargin = margin;
            lp.topMargin = dp(group, 6);
            lp.bottomMargin = margin;
            parent.addView(row, lp);
            return;
        }

        if (group instanceof RelativeLayout) {
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            lp.leftMargin = lp.rightMargin = lp.bottomMargin = margin;
            Diag.lastInjectMode = "RelativeLayout（靠底）";
            group.addView(row, lp);
            return;
        }

        // FrameLayout 及其子类：靠 gravity 钉到底部。
        ViewGroup column = findVerticalAncestor(group);
        if (column != null) { addRow(column, row); return; }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = lp.rightMargin = lp.bottomMargin = margin;
        Diag.lastInjectMode = "Gravity.BOTTOM 钉底 (" + group.getClass().getSimpleName() + ")";
        group.addView(row, lp);
    }

    /**
     * 是不是 ConstraintLayout —— 按**类名字符串**判，不用 instanceof。
     *
     * ❌ v1.6 用 `group instanceof ConstraintLayout` 永远为 false，真机日志已证实：
     * 命中容器是 ConstraintLayout，但落点仍报“Gravity.BOTTOM 钉底”。
     *
     * 原因是跳不过去的 Xposed 坑：**同名类跳 ClassLoader 不是同一个类**。
     * group 是宿主拖音的实例，其 ConstraintLayout 由宿主 ClassLoader 加载；
     * 而模块代码里写的 ConstraintLayout 解析到模块自己打包的那个 androidx 类，
     * 由模块 ClassLoader 加载。两个 Class 对象身份不同，instanceof 必然 false。
     *
     * 对比：LinearLayout / RelativeLayout / FrameLayout 是 android.widget.*，
     * 由 BootClassLoader 加载，模块与宿主共享同一 Class，所以那几支 instanceof 有效。
     * 只有 androidx 这种打包进 APK 的库才踩这个坑。
     */
    private static boolean isConstraint(View v) {
        for (Class<?> c = v.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (CL_NAME.equals(c.getName())) return true;
        }
        return false;
    }

    private static final String CL_NAME = "androidx.constraintlayout.widget.ConstraintLayout";

    /**
     * ConstraintLayout 专用分支。全程反射 —— 必须用**宿主那个**
     * ConstraintLayout$LayoutParams，用模块自带的会在 addView 时被
     * checkLayoutParams() 判为不兼容，转成无约束的默认值。
     *
     * androidx 不混淆（它是库，宿主 R8 不改其公开字段名），所以字段名稳定。
     * PARENT_ID 常量值是 0。
     *
     * @return 是否成功。false 时调用方走兼容路径。
     */
    private static boolean addToConstraint(ViewGroup parent, View row, int margin) {
        try {
            Class<?> lpClass = parent.getClass().getClassLoader()
                    .loadClass(CL_NAME + "$LayoutParams");
            Object lp = lpClass.getConstructor(int.class, int.class)
                    .newInstance(ViewGroup.LayoutParams.MATCH_PARENT,
                                 ViewGroup.LayoutParams.WRAP_CONTENT);

            setInt(lp, "leftToLeft", 0);      // 0 == PARENT_ID
            setInt(lp, "rightToRight", 0);
            setInt(lp, "leftMargin", margin);
            setInt(lp, "rightMargin", margin);

            int mode = Config.rowPosition(parent.getContext());
            if (mode == Config.POS_TOP) {
                setInt(lp, "topToTop", 0);
                setInt(lp, "topMargin", margin);
                Diag.lastInjectMode = "CL 顶部（反射）";
            } else if (mode == Config.POS_BOTTOM) {
                setInt(lp, "bottomToBottom", 0);
                setInt(lp, "bottomMargin", margin);
                Diag.lastInjectMode = "CL 钉底（反射）";
            } else {
                View anchor = lowestChild(parent);
                if (anchor != null) {
                    if (anchor.getId() == View.NO_ID) anchor.setId(View.generateViewId());
                    setInt(lp, "topToBottom", anchor.getId());
                    setInt(lp, "topMargin", dp(parent, 6));
                    setInt(lp, "bottomMargin", margin);
                    Diag.lastInjectMode = "CL 跟随最后一行（反射，锚点 "
                            + anchor.getClass().getSimpleName() + "）";
                } else {
                    setInt(lp, "bottomToBottom", 0);
                    setInt(lp, "bottomMargin", margin);
                    Diag.lastInjectMode = "CL 钉底（反射，无锚点）";
                }
            }
            parent.addView(row, (ViewGroup.LayoutParams) lp);
            return true;
        } catch (Throwable t) {
            Diag.error("clInject", t);
            Diag.lastInjectMode = "CL 反射失败，走兼容路径: " + t;
            return false;
        }
    }

    /** 沿继承链找字段并赋 int。 */
    private static void setInt(Object obj, String name, int value) throws Exception {
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.setInt(obj, value);
                return;
            } catch (NoSuchFieldException ignored) {
                // 换父类
            }
        }
        throw new NoSuchFieldException(name + " 不在 " + obj.getClass().getName() + " 的继承链上");
    }

    /** 面板内底边最低的可见 child，作为约束锚点。跳过自己。 */
    private static View lowestChild(ViewGroup parent) {
        View best = null;
        int bestBottom = -1;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c == null || MARK.equals(c.getTag())) continue;
            if (c.getVisibility() != View.VISIBLE || c.getHeight() == 0) continue;
            int bottom = c.getBottom();
            if (bottom > bestBottom) { bestBottom = bottom; best = c; }
        }
        return best;
    }

    /**
     * 向上找最近的竖向 LinearLayout（不越过 Dialog 根）。
     * 找到就把整行 append 到底部，这是唯一不会遮挡原有内容的位置。
     */
    private static ViewGroup findVerticalAncestor(View from) {
        ViewParent p = from.getParent();
        for (int i = 0; i < 4 && p instanceof ViewGroup; i++) {
            ViewGroup g = (ViewGroup) p;
            if (g instanceof LinearLayout
                    && ((LinearLayout) g).getOrientation() == LinearLayout.VERTICAL
                    && g.findViewWithTag(MARK) == null) {
                return g;
            }
            if (g instanceof AdapterView) return null;   // 列表项不能动
            p = g.getParent();
        }
        return null;
    }

    /**
     * 两条独立通路，任一成立即认为是分享面板：
     *   1. 类名明确（share + panel/dialog/sheet/board），且有可点击子项
     *   2. 位于屏幕下三成 + 去重后 ≥2 个分享词 + 含列表型子控件
     * 第 2 条的三个条件缺一不可 —— 只满足位置或只满足文案都容易误判。
     */
    private static boolean isSharePanel(ViewGroup group) {
        String className = group.getClass().getName().toLowerCase(Locale.ROOT);
        boolean namedShare = className.contains("share")
                && (className.contains("panel") || className.contains("dialog")
                    || className.contains("sheet") || className.contains("board"));

        int[] location = new int[2];
        group.getLocationOnScreen(location);
        int screenHeight = group.getResources().getDisplayMetrics().heightPixels;
        boolean inLowerScreen = location[1] + group.getHeight() > screenHeight * 0.70f;

        Signals signals = new Signals();
        collect(group, signals, 0);

        if (namedShare && signals.clickable >= 2) return true;
        return inLowerScreen && signals.words.size() >= 2 && signals.listLike;
    }

    private static final class Signals {
        /** 用 Set 去重：同一个词出现多次不该凑够数。 */
        final Set<String> words = new HashSet<>();
        int clickable;
        boolean listLike;
    }

    private static final String[] SHARE_WORDS = {
        "分享", "转发", "复制链接", "私信", "微信", "朋友圈", "保存本地", "举报"
    };

    private static void collect(View view, Signals out, int depth) {
        if (view == null || depth > 5) return;
        if (view.isClickable()) out.clickable++;

        String className = view.getClass().getName().toLowerCase(Locale.ROOT);
        if (className.contains("recycler") || className.contains("grid")
                || className.contains("viewpager")) {
            out.listLike = true;
        }

        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            for (String word : SHARE_WORDS) {
                if (text.contains(word)) out.words.add(word);
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int limit = Math.min(group.getChildCount(), 24);
            for (int i = 0; i < limit; i++) collect(group.getChildAt(i), out, depth + 1);
        }
    }

    /**
     * 我们功能名 → 原生行文案的语义映射。抓不到返回 null（调用方手绘兜底）。
     * 键是原生 TextView 的文本，故用 contains 匹配（繁简/英文都可能）。
     */
    private static Bitmap pickIcon(Map<String, Bitmap> icons, String ourLabel) {
        if (ourLabel == null) return null;
        String[] want;
        if (ourLabel.contains("下载视频")) {
            want = new String[]{"下载", "保存至相册", "保存本地", "Save video", "Save"};
        } else if (ourLabel.contains("下载音乐")) {
            want = new String[]{"音乐", "声音", "Sound", "Audio", "Music"};
        } else if (ourLabel.contains("视频信息")) {
            want = new String[]{"详情", "信息", "Details", "Info"};
        } else if (ourLabel.contains("模块设置")) {
            want = new String[]{"设置", "Settings"};
        } else if (ourLabel.contains("插眼列表")) {
            want = new String[]{"收藏列表", "列表"};
        } else if (ourLabel.contains("插眼")) {
            want = new String[]{"收藏", "Favorite"};
        } else if (ourLabel.contains("画质")) {
            want = new String[]{"清晰度", "画质", "Quality"};
        } else {
            return null;
        }
        for (String w : want) {
            for (Map.Entry<String, Bitmap> e : icons.entrySet()) {
                if (e.getKey().contains(w)) return e.getValue();
            }
        }
        return null;
    }

    private static String keysOf(Map<String, Bitmap> icons) {
        if (icons.isEmpty()) return "（无）";
        StringBuilder b = new StringBuilder();
        for (String k : icons.keySet()) {
            if (b.length() > 0) b.append("、");
            b.append(k);
            if (b.length() > 120) { b.append(" …"); break; }
        }
        return b.toString();
    }

    /**
     * 接管原生下载按钮：找文本命中的 TextView → 沿 parent 链向上找最近
     * 可点击容器 → 换 onClick。真机日志证实 TikTok 长按面板下载项叫
     * 「保存至相册」、文字在 TuxTextView 里而可点击在外层容器 ——
     * 所以必须向上找，不能只判 TextView 自身 clickable。
     */
    private static int hijackNativeDownload(ViewGroup root) {
        java.util.Set<View> seen = new java.util.HashSet<>();
        int[] n = {0};
        hijack(root, seen, n, 0);
        return n[0];
    }

    private static final String[] DL_WORDS = {
        "下载", "Save video", "保存至相册", "保存本地",
    };

    private static void hijack(ViewGroup g, java.util.Set<View> seen, int[] n, int depth) {
        if (depth > 8) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null || !seen.add(c)) continue;
            if (c instanceof TextView) {
                String t = String.valueOf(((TextView) c).getText()).trim();
                boolean hit = false;
                for (String w : DL_WORDS) if (t.equals(w) || t.contains(w)) { hit = true; break; }
                if (hit) {
                    View target = clickableUp(c);
                    if (target != null && target.findViewWithTag(MARK) == null
                            && !MARK.equals(target.getTag())) {
                        target.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                AwemeHook.saveCurrentUnified(v.getContext());
                            }
                        });
                        n[0]++;
                    }
                    continue;
                }
            }
            if (c instanceof ViewGroup) hijack((ViewGroup) c, seen, n, depth + 1);
        }
    }

    private static View clickableUp(View from) {
        View v = from;
        for (int i = 0; i < 4 && v != null; i++) {
            if (v.isClickable()) return v;
            ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        return from.isClickable() ? from : null;
    }

    private static View createSaveRow(final ViewGroup panel) {
        final Context context = panel.getContext();
        final Activity activity = findActivity(panel);
        final Context target = activity != null ? activity : context;

        // 先定色：抖音分享面板跟系统主题变亮/深色，
        // 写死近黑色文字在深色面板上看不见。
        boolean dark = isDarkPanel(panel);
        // colorPrimary 随长条一起去掉了 —— 圆形格子的配色由 PanelKit 内部按 dark 定，
        // 这里只剩状态小字和分隔线需要颜色。
        int colorSecond = dark ? DARK_SECOND : LIGHT_SECOND;
        int colorDivider = dark ? DARK_DIVIDER : LIGHT_DIVIDER;

        // Dyyds 截图 3 的样式：抖音原生同款圆形图标横排，不再是长方形整行。
        //
        // 圆形格子由 PanelKit.circleItem 出，七项功能清单从 Actions.aweme 取 ——
        // 这两处 v1.9 就写好了，但 **Actions 从未被任何地方调用**
        //（grep 全仓 "Actions." 结果为空），所以面板上一直只有一个
        // "保存到相册" 长条，写好的七项功能一个都没露出来。这版把它接上。
        LinearLayout wrap = new LinearLayout(context);
        wrap.setTag(MARK);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(panel, 6), 0, dp(panel, 6));

        // 与原生分组之间留一条细线，否则圆圈会像是宿主自己的东西
        View divider = new View(context);
        divider.setBackgroundColor(colorDivider);
        wrap.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(panel, 0.5f))));

        // 状态行保留。原副标题会讲 "尚未读到作品数据，滑动一下再试"；
        // 换成纯图标后这提示没了地方，用户只能点下去才发现取不到数据 ——
        // 那正是旧注释里 "别让用户点了才发现" 要避免的。所以留一行小字。
        final TextView subtitle = new TextView(context);
        subtitle.setText(subtitleText(target));
        subtitle.setTextSize(11);
        subtitle.setTextColor(colorSecond);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int sidePad = dp(panel, 16);
        subtitle.setPadding(sidePad, dp(panel, 8), sidePad, dp(panel, 2));
        wrap.addView(subtitle);

        // 七项一屏放不下，横向可滚 —— 强行等分会把 emoji 和标签挤成两行。
        HorizontalScrollView scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout strip = new LinearLayout(context);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(panel, 8), dp(panel, 2), dp(panel, 8), dp(panel, 2));

        final View.OnLongClickListener longMenu = new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showDiagnostics(target, subtitle);
                return true;
            }
        };

        int added = 0;
        // v1.34：质感复刻 —— 注入前先把原生图标 View 渲染成 Bitmap、
        // 量下原生行的尺寸/字号/字色。抓不到的（我们独有的功能）用手绘线条图标。
        final Map<String, Bitmap> icons = NativeCapture.grabIcons(panel);
        final NativeCapture.Style st = NativeCapture.sample(panel);
        final int tint = NativeCapture.tintOf(icons);
        Diag.nativeIconCount = icons.size();
        Diag.nativeIconKeys = keysOf(icons);
        Diag.nativeStyle = st.ok
                ? ("图标" + st.iconSizePx + "px 字" + (st.labelPx / Math.max(1f, context.getResources().getDisplayMetrics().scaledDensity)) + "sp 色#"
                   + Integer.toHexString(st.labelColor))
                : "未量到（用默认值）";

        for (Actions.Item item : Actions.aweme(target)) {
            // v1.37：icon 传 null —— 七个按钮一律自绘，深浅固定
            View cell = PanelKit.circleItemNative(context, null,
                    item.emoji, item.label, dark, st, tint, item.action);
            // 长按每个格子都出诊断菜单。挂在格子上而非只挂容器：
            // 格子自身 clickable，触摸被它消费，长按不会冒泡到父容器 ——
            // 只挂容器的话得正好戳到格子之间的缝隙才触发。
            cell.setLongClickable(true);
            cell.setOnLongClickListener(longMenu);
            strip.addView(cell);
            added++;
        }
        Diag.panelItems = added;

        scroller.addView(strip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(scroller, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    /**
     * 面板是否深色。从自身往上找第一个不透明的纯色背景取亮度；
     * 都拿不到就看系统夜间模式配置（抖音面板跟系统）。
     */
    private static boolean isDarkPanel(View from) {
        View v = from;
        for (int i = 0; i < 5 && v != null; i++) {
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable) {
                int c = ((ColorDrawable) bg).getColor();
                if (Color.alpha(c) > 0x60) {
                    return (0.299d * Color.red(c) + 0.587d * Color.green(c)
                            + 0.114d * Color.blue(c)) < 128d;
                }
            }
            ViewParent p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        try {
            int mode = from.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 副标题反映当前状态：拿不到作品要直说，别让用户点了才发现。 */
    private static String subtitleText(Context ctx) {
        if (!AwemeHook.hasCurrent()) return "尚未读到作品数据，滑动一下再试";
        String quality = Settings.preferSmall(ctx) ? "省流" : "高清";
        return AwemeHook.currentHasImages()
                ? ("图集 · 实况合成 Motion Photo · " + quality)
                : ("视频 · 无水印 · " + quality);
    }

    /**
     * 长按出的菜单。四件事：看诊断、切画质、存音乐、切悬浮球。
     * 放这里而不是模块 APP 里，因为这些状态只存在于宿主进程。
     * 诊断展示走 DiagUi —— 悬浮球也用同一套，不重复实现。
     */
    private static void showDiagnostics(final Context ctx, final TextView subtitle) {
        final String[] items = {
            "运行诊断",
            Settings.preferSmall(ctx) ? "画质：省流（点击切高清）" : "画质：高清（点击切省流）",
            "保存背景音乐",
            Settings.diagBall(ctx) ? "诊断悬浮球：开（点击关）" : "诊断悬浮球：关（点击开）",
            "按钮位置：" + Config.rowPositionText(Config.rowPosition(ctx)) + "（点击切换）",
            "复制诊断到剪贴板",
        };
        try {
            new AlertDialog.Builder(ctx)
                .setTitle("aplm下载")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        switch (which) {
                            case 0:
                                DiagUi.showReport(ctx);
                                break;
                            case 1:
                                boolean small = Settings.togglePreferSmall(ctx);
                                subtitle.setText(subtitleText(ctx));
                                DiagUi.toast(ctx, small ? "已切到省流画质" : "已切到高清画质");
                                break;
                            case 2:
                                AwemeHook.saveMusic(ctx);
                                break;
                            case 3:
                                boolean on = Settings.toggleDiagBall(ctx);
                                applyBall(ctx, on);
                                DiagUi.toast(ctx, on
                                        ? "悬浮球已开（单击看诊断，长按复制）"
                                        : "悬浮球已关");
                                break;
                            case 4: {
                                int pos = Config.cycleRowPosition(ctx);
                                // 拆掉已注入的行并清除去重标记，下次开面板重新按新位置插。
                                // 不就地改 LayoutParams —— 三档用的是不同约束组合，重建比打补丁可靠。
                                dropInjectedRow(ctx);
                                DiagUi.toast(ctx, "按钮位置：" + Config.rowPositionText(pos)
                                        + "，重新打开分享面板生效");
                                break;
                            }
                            default:
                                DiagUi.copyReport(ctx);
                        }
                    }
                })
                .show();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": menu failed " + t);
        }
    }

    /**
     * 拆掉已注入的行，并从 DONE 里移除对应窗口。
     * 切位置后要能重插，不清 DONE 就会被去重拦住。
     */
    private static void dropInjectedRow(Context ctx) {
        if (!(ctx instanceof Activity)) return;
        try {
            View decor = ((Activity) ctx).getWindow().getDecorView();
            View row = decor.findViewWithTag(MARK);
            if (row != null && row.getParent() instanceof ViewGroup) {
                ((ViewGroup) row.getParent()).removeView(row);
            }
            synchronized (DONE) { DONE.clear(); }
        } catch (Throwable t) {
            Diag.error("dropRow", t);
        }
    }

    /**
     * 菜单里切完开关后立即生效。
     * 不等下一次 onResume —— 用户关了还看得见会以为没生效。
     */
    private static void applyBall(Context ctx, boolean on) {
        if (!(ctx instanceof Activity)) return;
        final Activity act = (Activity) ctx;
        try {
            if (on) {
                FloatBall.attach(act,
                        new Runnable() {
                            @Override public void run() { DiagUi.showReport(act); }
                        },
                        new Runnable() {
                            @Override public void run() { DiagUi.copyReport(act); }
                        });
            } else {
                FloatBall.detach(act);
            }
        } catch (Throwable t) {
            Diag.error("ballToggle", t);
        }
    }

    /** AlertDialog 需要 Activity Context，面板的 Context 可能是 ContextThemeWrapper。 */
    private static Activity findActivity(View view) {
        Context context = view.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static int dp(View view, float value) {
        return (int) (value * view.getResources().getDisplayMetrics().density + 0.5f);
    }
}
