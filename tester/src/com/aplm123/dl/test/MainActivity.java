package com.aplm123.dl.test;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 说明页。
 *
 * 这里不显示采集条数 —— 上一版试图显示，但读的是本 App 自己的私有目录，
 * 而数据写在各宿主的私有目录里，两者永不相交，所以永远显示 0，误导性极强。
 *
 * Android 11+ 起本 App 无法读取其他 App 的 Android/data 目录，
 * 报告只能由 root 侧拉取。所以这页只负责把路径讲清楚。
 */
public final class MainActivity extends Activity {

    private static final String[] HOSTS = {
        "com.ss.android.ugc.aweme",
        "com.ss.android.ugc.aweme.lite",
        "com.ss.android.ugc.aweme.mobile",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101923);
        root.setPadding(dp(20), dp(28), dp(20), dp(24));

        root.addView(t("aplm-dl 采集版", 26, Color.WHITE, true));
        root.addView(t("v0.2.0 · 只读采集，不修改宿主界面", 13, 0xff9fb0c4, false));

        root.addView(head("使用步骤"));
        root.addView(t("1. LSPosed 里启用本模块，勾选要采集的宿主\n"
                + "2. 强制停止该宿主后重新打开\n"
                + "3. 依次操作：长按视频 / 三点菜单 / 评论区 / 作者主页 / 侧栏\n"
                + "4. 由 root 侧拉取报告（本页无法读取宿主目录）",
                14, 0xffe5edf5, false));

        root.addView(head("报告位置"));
        root.addView(t("/sdcard/Android/data/<宿主包名>/files/aplm-dump/", 13, 0xff45d6a8, false));
        StringBuilder paths = new StringBuilder();
        for (String h : HOSTS) {
            paths.append("/sdcard/Android/data/").append(h).append("/files/aplm-dump/\n");
        }
        root.addView(t(paths.toString().trim(), 11, 0xff8fa5b8, false));

        root.addView(head("采集内容"));
        root.addView(t("ui.jsonl        窗口/面板完整 View 树，含监听器标记\n"
                + "events.jsonl    点击与长按，含父容器链\n"
                + "panel.jsonl     Dialog / PopupWindow / addView 弹出时机\n"
                + "models.jsonl    模型字段名+类型+值形状\n"
                + "lifecycle.jsonl Activity 生命周期与宿主版本\n"
                + "hooks.jsonl     已挂上的模型构造函数数量\n"
                + "errors.jsonl    找不到的类",
                12, 0xffe5edf5, false));

        root.addView(head("不采集"));
        root.addView(t("Cookie、Token、Authorization、私信正文、完整媒体 URL 的 query。\n"
                + "URL 只保留 host 与 path（去水印判据在 path 上）。",
                12, 0xffb8c7d6, false));

        Button copy = new Button(this);
        copy.setText("复制报告路径");
        copy.setAllCaps(false);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("aplm-dump", paths()));
            }
        });
        root.addView(copy);

        root.addView(t("排查：若报告目录不存在，用 logcat 过滤 aplm-dump 看 sink 行，"
                + "它会打印实际选中的写入路径；完全没有 attached 行说明作用域没勾。",
                11, 0xff6f8298, false));

        ScrollView s = new ScrollView(this);
        s.addView(root);
        return s;
    }

    private String paths() {
        StringBuilder sb = new StringBuilder();
        for (String h : HOSTS) {
            sb.append("/sdcard/Android/data/").append(h).append("/files/aplm-dump/\n");
        }
        return sb.toString();
    }

    private TextView head(String s) {
        TextView v = t(s, 17, Color.WHITE, true);
        v.setPadding(0, dp(18), 0, dp(4));
        return v;
    }

    private TextView t(String s, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.MONOSPACE);
        v.setGravity(Gravity.START);
        v.setPadding(0, dp(3), 0, dp(3));
        return v;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }
}
