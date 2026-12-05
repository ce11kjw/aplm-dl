package com.aplm123.dl.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.FeatureRegistry.Feature;
import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.ui.app.GlassKit;
import com.aplm123.dl.ui.app.PageGlowView;
import com.aplm123.dl.ui.app.Palette;

/**
 * 功能在各宿主上的适配状态页（v1.57-UI 重写：玻璃拟态 + 动效）。
 *
 * ===== 这次改了什么 =====
 * 旧版是各页面里唯一没跟上改版的：配色全是硬编码的旧值
 *   root.setBackgroundColor(0xff0d1622)   旧深蓝
 *   r.setBackgroundColor(0xff18283a)      旧实灰卡
 *   Color.WHITE / 0xff45d6a8 / 0xff9fb0c4  旧文字色
 * 首页已经是玻璃拟态，点进来却"原样" —— 这页就是那个断层。
 *
 * 现在与首页同一套：Palette 取色、GlassKit 出玻璃、PageGlowView 铺底光。
 *
 * ===== 动效（Emil / Apple 原则）=====
 *   · 进场：每行从"稍小 + 透明 + 下移 8dp"错峰 40ms 浮上来，150~200ms 内走完
 *   · 按压：可点行 scale 0.97、120ms 强 ease-out（能中断、可反向）
 *   · 一律用 View.animate 而非 Animation —— 后者一旦开始不可打断
 *
 * ⚠️ 纯 UI。状态数据仍来自 FeatureRegistry，与宿主适配判定无关。
 *
 * ===== 当前入口状态（v6.4 备注）=====
 * 本页唯一的入点是 MainActivity.onCardClicked()，而功能列表卡在 v6.3 已被移出首页
 * （refreshList() 里 listColumn 直接 GONE），所以**目前无路可达**。
 * 保留而不删的原因：它不对外暴露（清单里 exported=false），
 * 且 MainActivity 为对齐参考实现的 dexdump 签名表仍保留 cards()/flatten()/onCardClicked 这一组方法，
 * 删本类就要连带拆那套结构。等确认这套结构不再需要时一并清理。
 */
public final class FeatureDetailActivity extends Activity {

    /** 进场动画的错峰计数（每行 +1）。 */
    private int enterIndex;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            setContentView(build());
        } catch (Throwable t) {
            // 绘制异常不该让页面打不开 —— 退回一个纯文字兜底
            TextView tv = new TextView(this);
            tv.setText("功能详情加载失败：" + t);
            tv.setTextColor(Palette.TEXT_MAIN);
            tv.setPadding(dp(20), dp(28), dp(20), dp(20));
            setContentView(tv);
        }
    }

    private View build() {
        Feature f = FeatureRegistry.byId(getIntent().getStringExtra("id"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0x00000000);          // 底交给光晕层
        root.setPadding(dp(18), dp(26), dp(18), dp(24));

        // ---- 标题区 ----
        View bar = new View(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        barLp.bottomMargin = dp(12);
        bar.setBackground(GlassKit.track(dpf(999)));
        bar.setBackgroundColor(Palette.ACCENT);
        root.addView(bar, barLp);

        TextView title = text(f == null ? "功能" : f.name, 26, Palette.TEXT_MAIN, true);
        root.addView(title);
        enterLater(title);

        if (f != null) {
            TextView group = text(f.group, 13, Palette.ACCENT, false);
            group.setPadding(0, dp(4), 0, dp(2));
            root.addView(group);
            enterLater(group);

            TextView sum = text(f.summary, 14, Palette.TEXT_SUB, false);
            sum.setPadding(0, dp(4), 0, dp(10));
            root.addView(sum);
            enterLater(sum);
        }

        // ---- 宿主适配卡片 ----
        View divider = new View(this);
        divider.setBackground(GlassKit.divider());
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(-1, dp(1));
        dLp.topMargin = dp(6); dLp.bottomMargin = dp(14);
        root.addView(divider, dLp);

        for (Hosts.Profile p : Hosts.all()) {
            boolean installed = PlatformRegistry.installed(this, p.pkg);
            String state = f == null ? FeatureRegistry.UNKNOWN
                    : FeatureRegistry.stateOf(f, p, installed);
            root.addView(hostCard(p, state, installed));
        }

        // ---- 脚注 ----
        TextView foot = text("状态来自代码内已验证记录，不代表实时探测结果。",
                12, Palette.TEXT_DIM, false);
        foot.setPadding(0, dp(14), 0, 0);
        root.addView(foot);
        enterLater(foot);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(root);

        // ---- 底光 + 内容 两层（与首页同构）----
        FrameLayout stage = new FrameLayout(this);
        stage.addView(new PageGlowView(this), new FrameLayout.LayoutParams(-1, -1));
        stage.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        return stage;
    }

    /** 一张宿主卡：玻璃面 + 名称/包名/版本/状态。 */
    private View hostCard(Hosts.Profile p, String state, boolean installed) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        card.setPadding(pad, dp(14), pad, dp(14));
        card.setBackground(GlassKit.glassPanel(dpf(20)));
        card.setClickable(true);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);

        TextView name = text(p.name, 16, Palette.TEXT_MAIN, true);
        card.addView(name);
        card.addView(text(p.pkg, 11, Palette.TEXT_DIM, false));

        String ver = installed ? PlatformRegistry.version(this, p.pkg) : null;
        TextView inst = text(installed ? ("已安装 " + (ver == null ? "" : ver)) : "未安装",
                12, installed ? Palette.ACCENT : Palette.TEXT_DIM, false);
        inst.setPadding(0, dp(6), 0, dp(4));
        card.addView(inst);

        card.addView(text(state, 13, stateColor(state), true));

        // 按压缩放（可中断、能从当前位置反向）
        card.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:    GlassKit.press(v, true);  break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:  GlassKit.press(v, false); break;
                    default: break;
                }
                return false;   // 不消费事件，保持原有行为
            }
        });
        enterLater(card);
        return card;
    }

    /** 错峰进场：稍小 + 透明 + 下移 → 正常。 */
    private void enterLater(View v) {
        GlassKit.enter(v, enterIndex++, 8f);
    }

    private int stateColor(String s) {
        if (s == null) return Palette.TEXT_DIM;
        if (s.startsWith(FeatureRegistry.OK)) return Palette.ACCENT;
        if (s.startsWith(FeatureRegistry.PARTIAL)) return Palette.WARN;
        if (s.startsWith(FeatureRegistry.UNKNOWN)) return Palette.TEXT_SUB;
        return Palette.TEXT_DIM;
    }

    private TextView text(String s, float size, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s == null ? "" : s);
        t.setTextSize(size);
        t.setTextColor(c);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }
    private float dpf(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
