package com.aplm123.dl.ui.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.aplm123.dl.PlatformRegistry;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.store.Config;
import com.aplm123.dl.store.Ward;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 首页「运行状态 + 诊断」卡。v6.4 新增。
 *
 * ===== 为什么抽成独立组件 =====
 * 原先这块是 MainActivity.build() 里内联堆出来的（状态药丸 + 宿主列表 + 插眼进度），
 * 加上运行状态网格、诊断折叠区、刷新按钮后会让 build() 再长 150 行，
 * 而 MainActivity 已经 731 行且字段数按 dexdump 对账过（见该类头部注释）。
 * 抽出来后 MainActivity 只多一个字段，其余字段直接指向本组件暴露的 TextView，
 * 原有 refreshStatus()/refreshWard() 的业务代码一行不用改。
 *
 * ===== 数据口径（重要，别在这里造假数据）=====
 * 本卡跑在**独立 App 进程**，与宿主进程（TikTok）不共享内存。
 * Diag 的那些字段（hook 命中数、接管状态、地址来源、最近解析耗时）
 * 只存在于宿主进程的静态变量里 —— Diag 类自己的注释就写明了这点：
 * 「要在模块 APP 里显示 hook 上了几个 getter，得走 sdcard 文件或 ContentProvider，
 *   代价不值得」。
 *
 * 所以这里**只显示本进程真能判定的东西**：宿主安装情况、配置项、插眼条数、模块版本。
 * hook 明细一律引导用户回宿主内长按圆形按钮 —— 宁可少显示，也不给一串编造的数字。
 * 用户拿到诊断摘要去反馈时，这些字段（版本 / 宿主版本 / 配置）恰好是最常缺的。
 */
public final class StatusCard {

    /** 运行状态网格的键，顺序即显示顺序。 */
    private static final String[] GRID_KEYS = {
            "主开关", "画质", "诊断球", "插眼", "宿主", "版本"
    };

    private final Context ctx;

    private final LinearLayout root;

    /** 状态药丸 / 宿主统计 / 宿主列表 / 插眼条数：对 MainActivity 暴露，让原有 refresh 方法继续可用。 */
    private final TextView statePill;
    private final TextView hostCount;
    private final TextView hostList;
    private final TextView wardCount;

    private final TextView updatedText;
    private final TextView refreshBtn;
    private final ProgressParticleView wardBar;

    /** 网格值，与 GRID_KEYS 一一对应。 */
    private final TextView[] gridValues = new TextView[GRID_KEYS.length];

    private final TextView diagToggle;
    private final LinearLayout diagPanel;
    private final TextView diagBody;
    private final TextView copyBtn;
    private final TextView hintBar;

    private boolean diagOpen;
    private boolean refreshing;
    private boolean hostMissing;

    public StatusCard(Context ctx) {
        this.ctx = ctx;

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        root.setPadding(pad, pad, pad, pad);

        // ---------- 顶部：状态药丸 · 更新时间 · 刷新 ----------
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        statePill = body("", 13, Palette.TEXT_MAIN, Integer.valueOf(Palette.ACCENT), true);
        // 带背景的药丸必须显式 WRAP_CONTENT：竖向 LinearLayout 默认 MATCH_PARENT，
        // 底色会横贯整行，看着像 banner 而不是标签。
        head.addView(statePill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        View spacer = new View(ctx);
        head.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));

        updatedText = body("— 未更新", 11, Palette.TEXT_DIM, null, false);
        head.addView(updatedText);

        refreshBtn = body("刷新", 11, Palette.ACCENT, null, false);
        refreshBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        refreshBtn.setClickable(true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = dp(8);
        head.addView(refreshBtn, rlp);

        root.addView(head, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // ---------- 宿主 ----------
        hostCount = body("", 13, Palette.TEXT_SUB, null, false);
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hclp.topMargin = dp(8);
        root.addView(hostCount, hclp);

        hostList = body("", 12, Palette.TEXT_SUB, null, false);
        root.addView(hostList);

        root.addView(divider(), divLp());

        // ---------- 插眼 ----------
        wardCount = body("", 13, Palette.TEXT_SUB, null, false);
        root.addView(wardCount);
        wardBar = new ProgressParticleView(ctx);
        root.addView(wardBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));

        root.addView(divider(), divLp());

        // ---------- 运行状态网格 ----------
        root.addView(sectionLabel("运行状态"));
        LinearLayout gridWrap = new LinearLayout(ctx);
        gridWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gwlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gwlp.topMargin = dp(6);
        root.addView(gridWrap, gwlp);

        for (int i = 0; i < GRID_KEYS.length; i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = dp(8);
            gridWrap.addView(row, rowLp);

            row.addView(cell(GRID_KEYS[i], i), new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if (i + 1 < GRID_KEYS.length) {
                // 右格留半个间距，否则两格数字贴着中间，读起来像一串
                LinearLayout.LayoutParams gapp = new LinearLayout.LayoutParams(dp(10), dp(1));
                View gap = new View(ctx);
                row.addView(gap, gapp);
                row.addView(cell(GRID_KEYS[i + 1], i + 1), new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                // 奇数个时补一个空占位，保证左列宽度与上面几行一致
                View filler = new View(ctx);
                row.addView(filler, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            }
        }

        root.addView(divider(), divLp());

        // ---------- 诊断报告（折叠） ----------
        diagToggle = body("诊断报告  ▸", 13, Palette.TEXT_MAIN, null, false);
        diagToggle.setClickable(true);
        diagToggle.setPadding(0, dp(6), 0, dp(6));
        root.addView(diagToggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        diagPanel = new LinearLayout(ctx);
        diagPanel.setOrientation(LinearLayout.VERTICAL);
        diagPanel.setVisibility(View.GONE);

        diagBody = body("", 11, Palette.TEXT_SUB, null, false);
        diagBody.setLineSpacing(dp(3), 1f);
        // 诊断文本是等宽对齐的多行结构，用 MONOSPACE 让 key/value 列能对齐
        diagBody.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        diagPanel.addView(diagBody);

        copyBtn = body("复制诊断摘要", 11, Palette.ACCENT, null, false);
        copyBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        copyBtn.setClickable(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        diagPanel.addView(copyBtn, clp);

        root.addView(diagPanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // ---------- 提示条（降级 / 空态 / 错误共用）----------
        // 用户明确要求：降级态用灰色，不要橙色。橙色在这套深色玻璃里会像"警告弹窗"，
        // 而这里要表达的往往只是"还没装上宿主"这种正常状态。
        hintBar = body("", 11, 0xa0e9f0f2, null, false);
        hintBar.setPadding(dp(10), dp(7), dp(10), dp(7));
        hintBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        root.addView(hintBar, hlp);

        wire();
    }

    // ───────────────────────── 对外 ─────────────────────────

    public View root() { return root; }

    public TextView statePill() { return statePill; }

    public TextView hostCount() { return hostCount; }

    public TextView hostList() { return hostList; }

    public TextView wardCount() { return wardCount; }

    public ProgressParticleView wardBar() { return wardBar; }

    /**
     * 绑定本进程能拿到的全部运行态数据。
     * 任何一项失败都单独降级，绝不因为读不到画质就整卡空白。
     */
    public void refreshRuntime() {
        List<Hosts.Profile> installed = null;
        try {
            installed = PlatformRegistry.installedHosts(ctx);
        } catch (Throwable ignored) { /* 下面按 0 处理 */ }

        hostMissing = installed == null || installed.isEmpty();

        int installedCount = installed == null ? 0 : installed.size();
        int total = 0;
        try { total = Hosts.all().length; } catch (Throwable ignored) { }

        setText(gridValues[0], safe(new Call() { public String get() {
            return Config.panelRow(ctx) ? "开" : "关"; } }));

        setText(gridValues[1], safe(new Call() { public String get() {
            return Config.preferSmall(ctx) ? "省流 540p" : "高清 1080p"; } }));

        setText(gridValues[2], safe(new Call() { public String get() {
            return Config.diagBall(ctx) ? "开" : "关"; } }));

        int wards = 0;
        try { wards = Ward.dao(ctx).count(); } catch (Throwable ignored) { }
        setText(gridValues[3], wards + " 条");

        setText(gridValues[4], installedCount + " / " + total);

        String ver = "-";
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && pi.versionName != null) ver = pi.versionName;
        } catch (Throwable ignored) { }
        setText(gridValues[5], ver);

        if (wardBar != null) {
            wardBar.setProgress(wards <= 0 ? 0f : Math.min(1f, wards / 50f), true);
        }

        updatedText.setText(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()) + " 更新");

        // 提示条：空态时给出可执行的一句话，而不是只说"没有"
        if (hostMissing) {
            showHint("未检测到宿主。请先在 LSPosed 里启用模块并勾选 TikTok，"
                    + "然后强停 TikTok 再打开。");
        } else {
            hideHint();
        }

        if (diagOpen) diagBody.setText(buildReport(installed, installedCount, total, wards, ver));
    }

    /** 刷新按钮的忙碌态。文本变化比转圈动画更稳（低端机不必为 200ms 的过渡付代价）。 */
    public void setRefreshing(boolean busy) {
        refreshing = busy;
        refreshBtn.setText(busy ? "刷新中…" : "刷新");
        refreshBtn.setAlpha(busy ? 0.5f : 1f);
        refreshBtn.setClickable(!busy);
    }

    /** 读取失败时用：显示错误提示条但不吞掉其它内容。 */
    public void showError(String message) {
        showHint(TextUtils.isEmpty(message) ? "读取状态失败" : message);
    }

    // ───────────────────────── 内部 ─────────────────────────

    private void wire() {
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onRefreshClicked(); }
        });

        diagToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                diagOpen = !diagOpen;
                diagPanel.setVisibility(diagOpen ? View.VISIBLE : View.GONE);
                diagToggle.setText(diagOpen ? "诊断报告  ▾" : "诊断报告  ▸");
                if (diagOpen) refreshRuntime();
            }
        });

        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copyReport(); }
        });
    }

    /** 刷新按钮：交给 MainActivity 处理（它持有全部 refresh 方法），这里只管忙碌态。 */
    private void onRefreshClicked() {
        if (refreshing) return;
        setRefreshing(true);
        if (ctx instanceof MainActivity) {
            ((MainActivity) ctx).requestRefreshFromUi();
        } else {
            setRefreshing(false);
        }
    }

    private void copyReport() {
        try {
            ClipboardManager cm = (ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("aplm-dl 诊断摘要", diagBody.getText()));
                Toast.makeText(ctx, "诊断摘要已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(ctx, "复制失败：" + t, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 诊断摘要文本。
     *
     * 刻意用 key/value 单行对齐的纯文本，而不是 JSON ——
     * 用户把它粘到聊天里反馈时，纯文本在手机上可读，JSON 会被折叠成一坨。
     */
    private String buildReport(List<Hosts.Profile> installed, int installedCount,
                               int total, int wards, String ver) {
        StringBuilder b = new StringBuilder();
        b.append("aplm-dl 诊断摘要\n");
        b.append("模块    ").append(ver).append(" · ").append(ctx.getPackageName()).append('\n');
        b.append("页面    独立 App（非宿主进程）\n');
        b.append("宿主    ").append(installedCount).append(" / ").append(total);
        if (installed != null) {
            for (Hosts.Profile p : installed) {
                String v = null;
                try { v = PlatformRegistry.version(ctx, p.pkg); } catch (Throwable ignored) { }
                b.append("\n        · ").append(p.name).append(v == null ? "" : " " + v);
            }
        }
        b.append('\n');
        b.append("配置    ").append(safe(new Call() { public String get() {
            return Config.panelRow(ctx) ? "主开关开" : "主开关关"; } }))
                .append(" · ").append(safe(new Call() { public String get() {
            return Config.preferSmall(ctx) ? "省流 540p" : "高清 1080p"; } }))
                .append(" · ").append(safe(new Call() { public String get() {
            return Config.diagBall(ctx) ? "诊断球开" : "诊断球关"; } }))
                .append('\n');
        b.append("插眼    ").append(wards).append(" 条\n");
        b.append("日志    Download/aplm-dl/\n");
        b.append('\n');
        // 这一行必须写清楚，否则用户会以为"首页没显示 hook 命中 = hook 没生效"
        b.append("hook 命中 / 接管状态 / 地址来源\n");
        b.append("只存在于宿主进程，本页读不到。\n");
        b.append("请回 TikTok 长按圆形按钮查看完整诊断。");
        return b.toString();
    }

    /** 运行状态网格中的一格：小标题 + 加粗值。值 TextView 登记进 gridValues 供刷新。 */
    private View cell(String key, int index) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(body(key, 11, Palette.TEXT_DIM, null, false));

        TextView v = body("—", 15, Palette.TEXT_MAIN, null, false);
        v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(v);
        gridValues[index] = v;

        return box;
    }

    private TextView sectionLabel(String text) {
        TextView t = body(text, 11, Palette.TEXT_DIM, null, false);
        return t;
    }

    private void showHint(String text) {
        hintBar.setText(text);
        // 灰色底：0x0fffffff ≈ 6% 白，比卡面玻璃再淡一层，只做"垫底"不抢内容
        hintBar.setBackground(MainActivity.rounded(0x14ffffff, dpf(10), null, 0));
        hintBar.setVisibility(View.VISIBLE);
    }

    private void hideHint() {
        hintBar.setVisibility(View.GONE);
    }

    private View divider() {
        View v = new View(ctx);
        v.setBackground(MainActivity.rounded(Palette.DIVIDER, dpf(1), null, 0));
        return v;
    }

    private LinearLayout.LayoutParams divLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private TextView body(String text, int size, int color, Integer background, boolean center) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(size);
        if (background != null) {
            t.setBackground(MainActivity.rounded(background.intValue(), dpf(10), null, 0));
            t.setTextColor(color);
            t.setPadding(dp(8), dp(4), dp(8), dp(4));
        } else {
            t.setTextColor(color);
        }
        t.setGravity(center ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        return t;
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    private float dpf(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    private void setText(TextView t, String s) {
        if (t != null) t.setText(s == null ? "—" : s);
    }

    // ───────────────────────── 小工具 ─────────────────────────

    /** 每一项数据独立兜异常：某一项读不到不该让整卡停在半截。 */
    private interface Call {
        String get();
    }

    private String safe(Call c) {
        try {
            String s = c.get();
            return s == null ? "—" : s;
        } catch (Throwable t) {
            return "—";
        }
    }
}
