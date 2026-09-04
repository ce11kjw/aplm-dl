package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.HostIds;
import com.aplm123.dl.hooks.Hosts;

/**
 * 向抖音已有面板增量插入功能项，不替换宿主界面。
 *
 * 定位方式由文字匹配改为 resource id + 类名（真机 40.2.0 采集确认）：
 *   视频长按层  id/qbw                          -> 下载/音乐/信息/插眼
 *   作者主页    profile.panda.titlebar.MoleCommonView -> 插眼/背景图/批量
 *   侧栏卡片    sidebar.panel...CardModuleView   -> 模块设置/插眼列表
 *
 * 文案会随 AB 实验变，id 与类名不会；这是这一版最主要的改动。
 */
public final class AwemePanel {
    private static final String OBSERVED = "aplm-dl-observed";
    private static final String MARK_VIDEO = "aplm-video";
    private static final String MARK_PROFILE = "aplm-profile";
    private static final String MARK_SIDEBAR = "aplm-sidebar";

    private AwemePanel() {}

    public static void observe(final Activity a) {
        final View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
        if (decor == null || OBSERVED.equals(decor.getTag())) return;
        decor.setTag(OBSERVED);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    public void onGlobalLayout() {
                        try { scan(a, decor); } catch (Throwable ignored) {}
                    }
                });
    }

    private static void scan(Activity a, View root) {
        View longPress = HostIds.anchor(root,
                HostIds.CLS_VIDEO_LONG_PRESS, HostIds.ID_VIDEO_LONG_PRESS);
        if (longPress != null) injectVideo(a, longPress);

        View titleBar = HostIds.byClass(root, HostIds.CLS_PROFILE_TITLEBAR);
        if (HostIds.onScreen(titleBar)) injectProfile(a, titleBar);

        View card = HostIds.byClass(root, HostIds.CLS_SIDEBAR_CARD);
        if (HostIds.onScreen(card)) injectSidebar(a, card);
    }

    /** 视频长按面板：下载、音乐、信息、插眼。 */
    private static void injectVideo(final Activity a, View anchor) {
        ViewGroup box = groupAbove(anchor, 1);
        if (box == null || marked(box, MARK_VIDEO)) return;
        LinearLayout row = row(a, MARK_VIDEO);
        add(row, a, "保存作品", new Runnable() { public void run() { AwemeHook.saveCurrent(a); } });
        add(row, a, "下载音乐", new Runnable() { public void run() { AwemeHook.saveMusic(a); } });
        add(row, a, "作品信息", new Runnable() { public void run() { dialog(a, "作品信息", AwemeHook.currentInfo()); } });
        add(row, a, "视频插眼", new Runnable() { public void run() { AwemeHook.pickVideo(a); } });
        box.addView(row, 0);
    }

    /** 作者主页标题栏下方：插眼、背景图、插眼列表。 */
    private static void injectProfile(final Activity a, View anchor) {
        ViewGroup box = groupAbove(anchor, 1);
        if (box == null || marked(box, MARK_PROFILE)) return;
        LinearLayout row = row(a, MARK_PROFILE);
        add(row, a, "主页插眼", new Runnable() { public void run() { AwemeHook.pickAuthor(a); } });
        add(row, a, "背景图", new Runnable() { public void run() { AwemeHook.saveAuthorCover(a); } });
        add(row, a, "设置备注", new Runnable() { public void run() { noteDialog(a); } });
        add(row, a, "插眼列表", new Runnable() { public void run() { dialog(a, "插眼列表", AwemeHook.pickListText(a)); } });
        box.addView(row);
    }

    /** 侧栏常用功能卡片：模块状态入口 + 插眼列表。 */
    private static void injectSidebar(final Activity a, View card) {
        ViewGroup box = groupAbove(card, 1);
        if (box == null || marked(box, MARK_SIDEBAR)) return;
        LinearLayout row = row(a, MARK_SIDEBAR);
        add(row, a, Hosts.current().name, new Runnable() { public void run() { dialog(a, "aplm-dl", AwemeHook.currentInfo()); } });
        add(row, a, "插眼列表", new Runnable() { public void run() { dialog(a, "插眼列表", AwemeHook.pickListText(a)); } });
        box.addView(row, 0);
    }

    private static boolean marked(ViewGroup box, String mark) {
        for (int i = 0; i < box.getChildCount(); i++) {
            if (mark.equals(box.getChildAt(i).getTag())) return true;
        }
        return false;
    }

    /** 往上找 n 层可插入的 ViewGroup。 */
    private static ViewGroup groupAbove(View v, int levels) {
        View x = v;
        for (int i = 0; i < levels && x != null; i++) {
            ViewParent p = x.getParent();
            if (!(p instanceof ViewGroup)) return null;
            x = (View) p;
        }
        return x instanceof ViewGroup ? (ViewGroup) x : null;
    }

    private static LinearLayout row(Activity a, String mark) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setTag(mark);
        int pad = dp(a, 6);
        r.setPadding(pad, pad, pad, pad);
        return r;
    }

    private static void add(LinearLayout row, Activity a, String label, final Runnable action) {
        Button b = new Button(a);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setBackground(rounded(a, 0xff1f6f5c));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try { action.run(); } catch (Throwable ignored) {}
            }
        });
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(0, dp(a, 40), 1f);
        lp.setMargins(dp(a, 3), 0, dp(a, 3), 0);
        row.addView(b, lp);
    }

    /** 设置备注：1:1 对应 Dyyds 作者菜单里的「设置备注」，写入 WardDatabase。 */
    private static void noteDialog(final Activity a) {
        final android.widget.EditText input = new android.widget.EditText(a);
        input.setHint("给这个作者写个备注");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xff8fa5b8);
        String exist = AwemeHook.currentAuthorNote(a);
        if (exist != null) input.setText(exist);
        new AlertDialog.Builder(a)
                .setTitle("设置备注")
                .setView(input)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        AwemeHook.setAuthorNote(a, input.getText().toString().trim());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void dialog(Activity a, String title, String message) {
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("确定", null)
                .show();
    }

    private static GradientDrawable rounded(Activity a, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(a, 10));
        return g;
    }

    private static int dp(Activity a, float v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + .5f);
    }
}
