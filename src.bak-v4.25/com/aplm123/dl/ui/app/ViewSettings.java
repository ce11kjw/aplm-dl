package com.aplm123.dl.ui.app;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;

import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.store.Config;

/**
 * 栏三：设置。
 *
 * 旧版这一页是「状态 + 外观 + 下载 + 功能适配 + 关于」五个分组堆在一个
 * 二级页里。现在它是一栏，结构不变（分组容器 + 内缩分隔线），
 * 但去掉了返回键和大标题 —— 底部 tabs 已经说明了「你在哪」。
 */
final class ViewSettings {

    private ViewSettings() { }

    static View build(final PanelActivity act, final AppSkin skin, final UiData data) {
        LinearLayout col = Ui.column(act, skin);

        // ---- 状态 ----
        col.addView(Ui.sectionLabel(act, skin, "状态"));
        Ui.addCard(col, skin, Ui.statCard(act, skin,
                data.hostReady() ? "模块已就绪" : "未检测到宿主",
                String.valueOf(data.hostsInstalled), "/ " + data.hostsTotal,
                data.hostLines.isEmpty()
                        ? "未检测到已安装的宿主"
                        : UiData.join(data.hostLines, "\n")), 0);

        // ---- 外观 ----
        col.addView(Ui.sectionLabel(act, skin, "外观"));
        LinearLayout look = Ui.group(act, skin);
        look.addView(themeRow(act, skin));
        Ui.addCard(col, skin, look, 0);

        // ---- 下载 ----
        col.addView(Ui.sectionLabel(act, skin, "下载"));
        LinearLayout dl = Ui.group(act, skin);
        dl.addView(switchRow(act, skin, "视频", Config.KEY_VIDEO, true));
        dl.addView(Ui.divider(act, skin, 16));
        dl.addView(switchRow(act, skin, "图片", Config.KEY_IMAGE, true));
        dl.addView(Ui.divider(act, skin, 16));
        dl.addView(switchRow(act, skin, "音频", Config.KEY_MUSIC, true));
        dl.addView(Ui.divider(act, skin, 16));
        dl.addView(switchRow(act, skin, "去水印", Config.KEY_DEWATERMARK, true));
        dl.addView(Ui.divider(act, skin, 16));
        dl.addView(tapRowStatic(act, skin, "画质",
                data.qualitySmall ? "省流 540p" : "高清 1080p"));
        Ui.addCard(col, skin, dl, 0);

        // ---- 功能适配 ----
        col.addView(Ui.sectionLabel(act, skin, "功能适配"));
        LinearLayout ft = Ui.group(act, skin);
        try {
            int i = 0;
            for (final FeatureRegistry.Feature f : FeatureRegistry.ALL) {
                if (i > 0) ft.addView(Ui.divider(act, skin, 16));
                // 可点：进该功能在各宿主上的适配详情。
                // 删掉旧 SettingsActivity 后，这里是功能详情页的唯一起点。
                ft.addView(Ui.tapRow(act, skin, f.name, f.summary, "›",
                        new android.view.View.OnClickListener() {
                            @Override public void onClick(android.view.View v) {
                                try {
                                    android.content.Intent it = new android.content.Intent(
                                            act, com.aplm123.dl.ui.FeatureDetailActivity.class);
                                    it.putExtra("id", f.id);
                                    act.startActivity(it);
                                } catch (Throwable ignored) { }
                            }
                        }));
                i++;
            }
        } catch (Throwable ignored) { }
        Ui.addCard(col, skin, ft, 0);

        // ---- 关于 ----
        col.addView(Ui.sectionLabel(act, skin, "关于"));
        LinearLayout about = Ui.group(act, skin);
        about.addView(Ui.row(act, skin, "版本", null, "v" + data.version));
        about.addView(Ui.divider(act, skin, 16));
        about.addView(Ui.row(act, skin, "插眼记录", null, data.wardTotal + " 条"));
        about.addView(Ui.divider(act, skin, 16));
        about.addView(Ui.row(act, skin, "宿主", null, data.hostSummary()));
        about.addView(Ui.divider(act, skin, 16));
        about.addView(Ui.row(act, skin, "下载目录", null, data.mediaDir));
        Ui.addCard(col, skin, about, 0);

        return col;
    }

    /** 只读行：有按压反馈但没有后续动作。 */
    private static View tapRowStatic(PanelActivity act, AppSkin skin,
                                     String title, String sub) {
        return Ui.row(act, skin, title, sub, null);
    }

    /**
     * 开关行。
     *
     * 写盘走 Config.setFlag，改完立刻刷新 —— 旧版这些开关是
     * 写死的（switchRow("分享面板保存按钮", true)），点了一点反应没有。
     */
    private static View switchRow(final PanelActivity act, final AppSkin skin,
                                  String label, final String key, boolean fallback) {
        final Switch sw = new Switch(act);
        boolean on = fallback;
        try { on = Config.flag(act, key, fallback); } catch (Throwable ignored) { }
        sw.setChecked(on);
        skin.tintSwitch(sw);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                try { Config.setFlag(act, key, checked); } catch (Throwable ignored) { }
            }
        });

        LinearLayout r = Ui.row(act, skin, label, null, null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        r.addView(sw, lp);
        return r;
    }

    /** 主题：跟随系统 -> 深色 -> 浅色 循环。 */
    private static View themeRow(final PanelActivity act, final AppSkin skin) {
        final android.widget.TextView value = new android.widget.TextView(act);
        value.setTextSize(AppSkin.T_LABEL);
        value.setTextColor(skin.textSub());
        value.setText(themeLabel(skin.themeMode()));

        LinearLayout r = Ui.tapRow(act, skin, "主题", null, null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int next = (skin.themeMode() + 1) % 3;
                        skin.setThemeMode(next);
                        value.setText(themeLabel(next));
                        act.recreate();
                    }
                });
        r.addView(value);
        return r;
    }

    private static String themeLabel(int mode) {
        if (mode == 1) return "深色";
        if (mode == 2) return "浅色";
        return "跟随系统";
    }
}
