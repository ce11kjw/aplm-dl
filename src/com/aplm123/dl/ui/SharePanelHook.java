package com.aplm123.dl.ui;

import android.app.Activity;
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

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Adds one native-looking save row at the bottom of Douyin's share panel. */
public final class SharePanelHook {
    private static final String TAG = "aplm-dl/share";
    private static final String MARK = "aplm-dl-share-save";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean installed;

    private SharePanelHook() {}

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        XposedBridge.hookAllMethods(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.thisObject instanceof ViewGroup)) return;
                final ViewGroup group = (ViewGroup) param.thisObject;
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
        if (!isSharePanel(group)) return;

        try {
            group.addView(createSaveRow(group));
            XposedBridge.log(TAG + ": save row added to " + group.getClass().getName());
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": add row failed " + t);
        }
    }

    /** Requires a strong share class name or multiple independent share signals. */
    private static boolean isSharePanel(ViewGroup group) {
        String className = group.getClass().getName().toLowerCase(Locale.ROOT);
        boolean namedShare = className.contains("share") &&
                (className.contains("panel") || className.contains("dialog") ||
                 className.contains("sheet") || className.contains("board"));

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
        final Set<String> words = new HashSet<>();
        int clickable;
        boolean listLike;
    }

    private static void collect(View view, Signals out, int depth) {
        if (view == null || depth > 5) return;
        if (view.isClickable()) out.clickable++;
        String className = view.getClass().getName().toLowerCase(Locale.ROOT);
        if (className.contains("recycler") || className.contains("grid") ||
                className.contains("viewpager")) out.listLike = true;

        if (view instanceof TextView) {
            String text = String.valueOf(((TextView) view).getText());
            String[] keys = {"分享", "转发", "复制链接", "私信", "微信", "朋友圈", "保存本地"};
            for (String key : keys) if (text.contains(key)) out.words.add(key);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int limit = Math.min(group.getChildCount(), 24);
            for (int i = 0; i < limit; i++) collect(group.getChildAt(i), out, depth + 1);
        }
    }

    private static View createSaveRow(final ViewGroup panel) {
        final Activity activity = findActivity(panel);
        LinearLayout row = new LinearLayout(panel.getContext());
        row.setTag(MARK);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = dp(panel, 18);
        row.setPadding(horizontal, dp(panel, 12), horizontal, dp(panel, 12));
        row.setClickable(true);
        row.setFocusable(true);

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.TRANSPARENT);
        background.setStroke(dp(panel, 1), 0x1f000000);
        background.setCornerRadius(dp(panel, 10));
        row.setBackground(background);

        ImageView icon = new ImageView(panel.getContext());
        icon.setImageResource(android.R.drawable.stat_sys_download_done);
        icon.setColorFilter(0xff161823);
        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(dp(panel, 24), dp(panel, 24));
        iconParams.rightMargin = dp(panel, 14);
        row.addView(icon, iconParams);

        LinearLayout labels = new LinearLayout(panel.getContext());
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(panel.getContext());
        title.setText("保存到相册");
        title.setTextSize(16);
        title.setTextColor(0xff161823);
        labels.addView(title);
        TextView subtitle = new TextView(panel.getContext());
        subtitle.setText("自动保存视频、图集或实况");
        subtitle.setTextSize(11);
        subtitle.setTextColor(0xff8a8b91);
        labels.addView(subtitle);
        row.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                AwemeHook.saveCurrent(activity != null ? activity : panel.getContext());
            }
        });
        return row;
    }

    private static Activity findActivity(View view) {
        android.content.Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static int dp(View view, float value) {
        return (int) (value * view.getResources().getDisplayMetrics().density + 0.5f);
    }
}
