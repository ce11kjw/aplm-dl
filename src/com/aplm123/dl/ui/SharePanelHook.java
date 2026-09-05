package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Settings;

import java.util.HashSet;
import java.util.Locale;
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

    /** 抖音亮色面板配色。 */
    private static final int TEXT_PRIMARY = 0xff161823;
    private static final int TEXT_SECOND = 0xff8a8b91;
    private static final int DIVIDER = 0x14000000;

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
            group.addView(createSaveRow(group));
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

    private static View createSaveRow(final ViewGroup panel) {
        final Context context = panel.getContext();
        final Activity activity = findActivity(panel);
        final Context target = activity != null ? activity : context;

        LinearLayout row = new LinearLayout(context);
        row.setTag(MARK);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(panel, 18);
        row.setPadding(pad, dp(panel, 13), pad, dp(panel, 13));
        row.setClickable(true);
        row.setFocusable(true);
        row.setLongClickable(true);

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.TRANSPARENT);
        background.setStroke(dp(panel, 1), DIVIDER);
        background.setCornerRadius(dp(panel, 10));
        row.setBackground(background);

        ImageView icon = new ImageView(context);
        icon.setImageResource(android.R.drawable.stat_sys_download_done);
        icon.setColorFilter(TEXT_PRIMARY);
        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(dp(panel, 24), dp(panel, 24));
        iconParams.rightMargin = dp(panel, 14);
        row.addView(icon, iconParams);

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(context);
        title.setText("保存到相册");
        title.setTextSize(16);
        title.setTextColor(TEXT_PRIMARY);
        labels.addView(title);

        final TextView subtitle = new TextView(context);
        subtitle.setText(subtitleText(target));
        subtitle.setTextSize(11);
        subtitle.setTextColor(TEXT_SECOND);
        labels.addView(subtitle);

        row.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                AwemeHook.saveCurrent(target);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showDiagnostics(target, subtitle);
                return true;
            }
        });
        return row;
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
     * 长按出的菜单。三件事：看诊断、切画质、存音乐。
     * 放这里而不是模块 APP 里，因为这些状态只存在于宿主进程。
     */
    private static void showDiagnostics(final Context ctx, final TextView subtitle) {
        final String[] items = {
            "运行诊断",
            Settings.preferSmall(ctx) ? "画质：省流（点击切高清）" : "画质：高清（点击切省流）",
            "保存背景音乐",
            "复制诊断到剪贴板",
        };
        try {
            new AlertDialog.Builder(ctx)
                .setTitle("aplm下载")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        switch (which) {
                            case 0:
                                showReport(ctx);
                                break;
                            case 1:
                                boolean small = Settings.togglePreferSmall(ctx);
                                subtitle.setText(subtitleText(ctx));
                                toast(ctx, small ? "已切到省流画质" : "已切到高清画质");
                                break;
                            case 2:
                                AwemeHook.saveMusic(ctx);
                                break;
                            default:
                                copyReport(ctx);
                        }
                    }
                })
                .show();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": menu failed " + t);
        }
    }

    private static void showReport(Context ctx) {
        try {
            new AlertDialog.Builder(ctx)
                .setTitle("运行诊断")
                .setMessage(Diag.report())
                .setPositiveButton("关闭", null)
                .show();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": report failed " + t);
        }
    }

    private static void copyReport(Context ctx) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("aplm-dl", Diag.report()));
            toast(ctx, "诊断已复制");
        } catch (Throwable t) {
            toast(ctx, "复制失败：" + t.getMessage());
        }
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                android.widget.Toast.makeText(ctx, "aplm下载: " + msg,
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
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
