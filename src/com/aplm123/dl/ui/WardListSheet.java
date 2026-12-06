package com.aplm123.dl.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.aplm123.dl.hooks.AwemeHook;
import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.hooks.WardJump;
import com.aplm123.dl.store.WardEntity;
import com.aplm123.dl.store.WardQuery;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;

/**
 * 插眼列表面板 —— v1.60 重做：卡片化 + 搜索 + 类型筛选 + 条目操作。
 *
 * ═══ 为什么要重做 ═══
 * 旧版是**等宽字体的纯文本块**（`setTypeface(MONOSPACE)` + 一段 listText()），
 * 用户反馈「难看得要死」。对照 yyds 模块（com.ss.android.ugc.aweme.yyds）
 * 逆向出的 ward_list_dialog_layout.xml，人家的列表有：搜索框、类型 chip
 * （全部/视频/评论/主页）、动态分类 chip、计数、排序、卡片条目（类型徽章 +
 * 分类标签 + 时间 + 备注块 + 编辑/删除/分享/查看）、统计页、空态。
 *
 * 本次按优先级实现其中 1~3 项：
 *   ① 条目卡片化（最直接解决"难看"）
 *   ② 搜索 + 类型筛选 chip
 *   ③ 条目操作（编辑备注 / 删除 / 查看）
 * 分类管理与统计页（第 4 项）暂不做 —— 参考实现有独立分类表，
 * 我们改为从备注里抽 `#标签` 当动态分类，零额外存储。
 *
 * ═══ 视觉规范（照抄 yyds 的 token，见 ward_item_layout.xml）═══
 *   卡片   白/深底 + 圆角 12dp + elevation 风格描边
 *   类型徽章 视频=橙渐变 #ff6b35→#ff8c42，主页=品牌色；白字 11sp 粗体，圆角 12dp
 *   正文   15sp，最多 4 行
 *   备注块 #f7f8fa(surface_bg) 底 + 1dp 描边 + 圆角 10dp
 *   操作   32dp 圆形按钮（surface_bg 底）
 *   分色   primary #1f2329 / secondary #86909c / hint #c9cdd4
 */
public final class WardListSheet {
    private static final String TAG = "aplm-dl/ward";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 是否开启刷屏日志。 */
    private static final boolean DEBUG = false;

    /**
     * ★ v1.60b：老记录补头像只做一次/会话。
     * 每次打开列表都扫全表没必要，而这是个"后台补数据"的顺带动作。
     */
    private static volatile boolean backfillDone;

    private WardListSheet() {}

    public static void show(final Context ctx) {
        if (!(ctx instanceof Activity)) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                try {
                    build((Activity) ctx);
                } catch (Throwable t) {
                    Diag.error("wardSheet", t);
                    XposedBridge.log(TAG + ": show failed " + t);
                    DiagUi.toast(ctx, "插眼列表打开失败：" + t);
                }
            }
        });
    }

    /** 面板内共享的可变状态。用一个小类装，避免一堆 static 变互相干扰。 */
    private static final class State {
        String kind = WardQuery.KindFilter.ALL;   // null = 全部
        String tag;                               // 动态分类；null = 不限
        /** ★ v1.60b：从统计页点「查看」带过来的作者筛选；null = 不限。 */
        String user;
        String search = "";
        int sort = WardQuery.SORT_TIME_DESC;
        int tab = 0;                              // 0 = 列表，1 = 统计
        List<WardEntity> rows;
    }

    private static void build(final Activity act) {
        final float d = act.getResources().getDisplayMetrics().density;
        final boolean dark = PanelKit.isDark(act.getWindow().getDecorView());
        final Theme th = Theme.forDark(dark);
        final State st = new State();

        // ---- 根：窗口皮肤由 applySheetWindow 负责，这里只排内容 ----
        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        root.setPadding(pad, (int) (10 * d), pad, (int) (12 * d));
        th.applyPanelBg(root, act);

        // ---- 顶栏：handle + 标题 + 操作 ----
        root.addView(handle(act, dark, d));

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(act);
        title.setText("我的插眼");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(th.text);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 统计 / 分类管理 / 关闭
        // ★ v1.60b：统计按钮的点击在下方绑定 —— 它要把筛选条件回传本页，
        // 而 reloadRef 在下面才声明，这里先用占位，稍后覆盖 listener。
        final TextView statsBtn = iconBtn(act, th, "◔", null);
        bar.addView(statsBtn);
        final TextView tagBtn = iconBtn(act, th, "🏷", null);
        bar.addView(tagBtn);
        bar.addView(iconBtn(act, th, "✕", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { ((Dialog) v.getTag()).dismiss(); } catch (Throwable ignored) { }
            }
        }));
        root.addView(bar);

        // ---- 搜索框 ----
        final EditText search = new EditText(act);
        search.setHint("搜索备注、标题、id");
        search.setHintTextColor(th.text3);
        search.setTextColor(th.text);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(round(th.surfaceAlt, 18 * d, th.hair, d));
        int sp = (int) (12 * d);
        search.setPadding(sp, (int) (7 * d), sp, (int) (7 * d));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = (int) (10 * d);
        root.addView(search, sLp);

        // ---- 类型筛选 chip 行 ----
        final LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = (int) (10 * d);
        root.addView(chips, cLp);

        // ---- 动态分类 chip 行（可横滚） ----
        final LinearLayout tagRow = new LinearLayout(act);
        tagRow.setOrientation(LinearLayout.HORIZONTAL);
        tagRow.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView tagScroll = new HorizontalScrollView(act);
        tagScroll.setHorizontalScrollBarEnabled(false);
        tagScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tagScroll.addView(tagRow);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (8 * d);
        root.addView(tagScroll, tLp);

        // ---- 计数 + 排序 ----
        LinearLayout metaRow = new LinearLayout(act);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView countView = new TextView(act);
        countView.setTextSize(12);
        countView.setTextColor(th.text3);
        metaRow.addView(countView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView sortView = new TextView(act);
        sortView.setTextSize(12);
        sortView.setTextColor(th.text2);
        sortView.setPadding((int) (10 * d), (int) (5 * d), (int) (10 * d), (int) (5 * d));
        sortView.setBackground(round(th.surfaceAlt, 13 * d, th.hair, d));
        sortView.setClickable(true);
        metaRow.addView(sortView);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = (int) (10 * d);
        root.addView(metaRow, mLp);

        // ---- 列表容器（可滚动） ----
        final LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        final ScrollView listScroll = new ScrollView(act);
        listScroll.addView(list);
        // ⚠️ weight=1f 让列表占满剩余高度 → 窗口必须用**固定高度**
        //   （applySheetWindow 第四个参数传 false），否则布局塌成一条。
        root.addView(listScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 弹窗 ----
        Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(root);
        Window w = dlg.getWindow();
        Motion.applySheetWindow(act, w, th.bg, false);   // false = 固定 78% 高
        dlg.show();
        Motion.inStaggered(root, w);

        // 关闭按钮需要 dialog 引用，这里回填（避免 lambda 里引用未初始化变量）
        for (int i = 0; i < bar.getChildCount(); i++) {
            View v = bar.getChildAt(i);
            if (v instanceof TextView && "✕".contentEquals(((TextView) v).getText())) {
                v.setTag(dlg);
            }
        }

        // ---- 数据装载与刷新 ----
        // ⚠️ reload 内部要引用自身（chip 点击后重刷），Java 不允许直接自引用，
        // 所以用一个单元素数组做转发（数组在 lambda 里是 effectively final）。
        final Runnable[] reloadRef = new Runnable[1];
        final Runnable reload = new Runnable() {
            @Override public void run() {
                try {
                    st.rows = WardQuery.query(act, st.kind, st.search, st.sort);
                } catch (Throwable t) {
                    st.rows = null;
                    Diag.error("wardQuery", t);
                }
                renderChips(act, th, dark, d, chips, st, reloadRef[0], dlg);
                renderTags(act, th, dark, d, tagRow, st, reloadRef[0]);
                renderCount(countView, sortView, st);
                renderList(act, th, dark, d, list, st, reloadRef[0], dlg);
            }
        };
        reloadRef[0] = reload;

        // ★ v1.60b：分类管理入口 —— 改完标签后重刷列表
        tagBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                WardTagSheet.show(act, new Runnable() {
                    @Override public void run() { reloadRef[0].run(); }
                });
            }
        });

        // ★ v6.3（C4/C7）：长按「统计」出导入导出与重试队列菜单。
        // 放长按而不是新增按钮：顶部已经有搜索/排序/分类/统计四个入口，
        // 再加按钮会把已经很紧的顶栏挤到换行。
        statsBtn.setLongClickable(true);
        statsBtn.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showToolsMenu(act, reloadRef[0]);
                return true;
            }
        });

        // ★ v1.60b：统计按钮 —— 点「查看」把筛选条件带回本页。
        statsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                WardStatsSheet.show(act, new WardStatsSheet.Filter() {
                    @Override public void onFilter(String kind, String value) {
                        // 统计页已自行关闭；这里只更新筛选并重刷列表
                        if ("user".equals(kind)) {
                            st.user = value;
                            st.tag = null;
                        } else {
                            st.tag = value;
                            st.user = null;
                        }
                        st.kind = WardQuery.KindFilter.ALL;   // 换维度时清掉类型筛选
                        reloadRef[0].run();
                    }
                });
            }
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                st.search = e == null ? "" : e.toString();
                reload.run();
            }
        });

        sortView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // 三档循环：时间新→旧 → 时间旧→新 → 标题
                st.sort = (st.sort + 1) % 3;
                reload.run();
            }
        });

        // 先画一次（此时 rows 还是 null，会显示"读取中"占位）
        renderChips(act, th, dark, d, chips, st, null, dlg);
        renderCount(countView, sortView, st);
        // ★ v1.60b：顺手给老记录补头像/昵称（v1 时期的记录这两列是 NULL）。
        // 只在当前作品命中库里某条且该条缺头像时才写，代价极小；
        // 单次会话只跑一回，避免滑动时反复扫表。
        if (!backfillDone) {
            backfillDone = true;
            new Thread(new Runnable() {
                @Override public void run() {
                    try { AwemeHook.backfillProfile(act); } catch (Throwable ignored) { }
                }
            }, "aplm-dl-backfill").start();
        }
        // 数据查询走后台线程（DB 是同步的，别卡 UI）
        new Thread(new Runnable() {
            @Override public void run() {
                List<WardEntity> r;
                try {
                    r = WardQuery.query(act, st.kind, st.search, st.sort);
                } catch (Throwable t) {
                    r = null;
                }
                final List<WardEntity> rows = r;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        st.rows = rows;
                        reload.run();
                    }
                });
            }
        }, "aplm-dl-wardload").start();

        // ---- 点外部收起 + 退场动效（与其他面板一致） ----
        final LinearLayout rootRef = root;
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface d) {
                Motion.out(rootRef, null, w, new Runnable() {
                    @Override public void run() {
                        try { dlg.dismiss(); } catch (Throwable ignored) { }
                    }
                });
            }
        });
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                try {
                    rootRef.setAlpha(1f);
                    rootRef.setScaleX(1f);
                    rootRef.setScaleY(1f);
                } catch (Throwable ignored) { }
            }
        });
    }

    // ══════════════════ 渲染 ══════════════════

    /** 类型 chip：全部 / 视频 / 主页，各带条数。 */
    private static void renderChips(final Activity act, final Theme th, final boolean dark,
                                    float d, LinearLayout chips, final State st,
                                    final Runnable reload, final Dialog dlg) {
        chips.removeAllViews();
        Map<String, Integer> counts = WardQuery.counts(act);

        addChip(act, th, d, chips, "全部", counts.get("全部"),
                st.kind == WardQuery.KindFilter.ALL, new Runnable() {
                    @Override public void run() {
                        st.kind = WardQuery.KindFilter.ALL;
                        if (reload != null) reload.run();
                    }
                });
        addChip(act, th, d, chips, "视频", counts.get("视频"),
                WardEntity.KIND_VIDEO.equals(st.kind), new Runnable() {
                    @Override public void run() {
                        st.kind = WardEntity.KIND_VIDEO;
                        if (reload != null) reload.run();
                    }
                });
        addChip(act, th, d, chips, "主页", counts.get("主页"),
                WardEntity.KIND_AUTHOR.equals(st.kind), new Runnable() {
                    @Override public void run() {
                        st.kind = WardEntity.KIND_AUTHOR;
                        if (reload != null) reload.run();
                    }
                });
    }

    private static void addChip(final Activity act, final Theme th, float d,
                                LinearLayout parent, String label, Integer count,
                                boolean selected, final Runnable onClick) {
        String text = count == null ? label : label + " " + count;
        TextView c = new TextView(act);
        c.setText(text);
        c.setTextSize(13);
        c.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        c.setTextColor(selected ? Theme.ACCENT : th.text2);
        int px = (int) (13 * d), py = (int) (5 * d);
        c.setPadding(px, py, px, py);
        c.setBackground(round(selected ? withAlpha(Theme.ACCENT, 0x1f) : th.surfaceAlt,
                13 * d, selected ? Theme.ACCENT : th.hair, d));
        c.setClickable(true);
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = (int) (8 * d);
        parent.addView(c, lp);
    }

    /** 动态分类 chip：从备注里抽的 `#标签`。 */
    private static void renderTags(final Activity act, final Theme th, final boolean dark,
                                   float d, LinearLayout tagRow, final State st,
                                   final Runnable reload) {
        tagRow.removeAllViews();
        List<String> tags;
        try {
            tags = WardQuery.tags(act);
        } catch (Throwable t) {
            tags = java.util.Collections.emptyList();
        }
        if (tags.isEmpty()) return;

        addTagChip(act, th, d, tagRow, "不限", st.tag == null, new Runnable() {
            @Override public void run() { st.tag = null; reload.run(); }
        });
        for (final String t : tags) {
            addTagChip(act, th, d, tagRow, "#" + t, t.equals(st.tag), new Runnable() {
                @Override public void run() { st.tag = t; reload.run(); }
            });
        }
    }

    private static void addTagChip(final Activity act, final Theme th, float d,
                                   LinearLayout parent, String label, boolean selected,
                                   final Runnable onClick) {
        TextView c = new TextView(act);
        c.setText(label);
        c.setTextSize(12);
        c.setTextColor(selected ? Color.WHITE : th.text2);
        int px = (int) (10 * d), py = (int) (4 * d);
        c.setPadding(px, py, px, py);
        c.setBackground(round(selected ? Theme.ACCENT : th.chip, 11 * d, null, d));
        c.setClickable(true);
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = (int) (6 * d);
        parent.addView(c, lp);
    }

    private static void renderCount(TextView countView, TextView sortView, State st) {
        int n = st.rows == null ? 0 : st.rows.size();
        StringBuilder b = new StringBuilder();
        if (st.tag != null) b.append("#").append(st.tag).append(" · ");
        if (st.user != null) b.append("@").append(st.user).append(" · ");
        b.append(n).append(" 条插眼");
        countView.setText(b.toString());
        sortView.setText(st.sort == WardQuery.SORT_TIME_DESC ? "保存时间 ↓"
                        : st.sort == WardQuery.SORT_TIME_ASC ? "保存时间 ↑"
                        : "标题 A-Z");
    }

    /** 列表主体：卡片条目 / 空态。 */
    private static void renderList(final Activity act, final Theme th, final boolean dark,
                                   float d, LinearLayout list, final State st,
                                   final Runnable reload, final Dialog dlg) {
        list.removeAllViews();

        if (st.rows == null) {
            list.addView(emptyView(act, th, d, "⏳", "读取中…", null));
            return;
        }
        // 标签 / 作者筛选（两者互斥，见统计页回调）
        List<WardEntity> show = new java.util.ArrayList<>();
        for (WardEntity e : st.rows) {
            if (st.tag != null) {
                if (!WardQuery.extractTags(e.note).contains(st.tag)) continue;
            }
            if (st.user != null) {
                if (!st.user.equals(e.userKey())) continue;
            }
            show.add(e);
        }

        if (show.isEmpty()) {
            boolean filtered = (st.search != null && !st.search.isEmpty())
                    || st.tag != null || st.user != null;
            list.addView(emptyView(act, th, d, "📌",
                    filtered ? "没有匹配的插眼" : "还没有插眼哦",
                    filtered ? "换个关键词或筛选条件试试" : "在分享面板或长按菜单里点「视频插眼」即可添加"));
            return;
        }

        for (final WardEntity e : show) {
            list.addView(card(act, th, dark, d, e, reload, list));
        }
    }

    /** 空态：emoji + 主副标题。 */
    private static View emptyView(Activity act, Theme th, float d,
                                  String emoji, String title, String sub) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(0, (int) (40 * d), 0, (int) (40 * d));

        TextView em = new TextView(act);
        em.setText(emoji);
        em.setTextSize(40);
        em.setGravity(Gravity.CENTER);
        col.addView(em);

        TextView t = new TextView(act);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(th.text2);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = (int) (14 * d);
        col.addView(t, tLp);

        if (sub != null) {
            TextView s = new TextView(act);
            s.setText(sub);
            s.setTextSize(12);
            s.setTextColor(th.text3);
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = (int) (6 * d);
            col.addView(s, sLp);
        }
        return col;
    }

    /** 单条卡片。结构照 yyds 的 ward_item_layout.xml。 */
    private static View card(final Activity act, final Theme th, final boolean dark,
                             float d, final WardEntity e, final Runnable reload,
                             final LinearLayout listParent) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int px = (int) (14 * d), py = (int) (12 * d);
        card.setPadding(px, py, px, py);
        card.setBackground(round(th.surface, 12 * d, th.hair, d));

        // ---- 标签行：头像 + 类型徽章 + 备注标签 + 时间 ----
        LinearLayout tagRow = new LinearLayout(act);
        tagRow.setOrientation(LinearLayout.HORIZONTAL);
        tagRow.setGravity(Gravity.CENTER_VERTICAL);

        // ★ v1.60b：作者头像（有才加，没有跳过不留空位）
        if (e.avatar != null && !e.avatar.isEmpty()) {
            ImageView av = new ImageView(act);
            av.setScaleType(ImageView.ScaleType.CENTER_CROP);
            av.setBackground(PanelKit.placeholder(act, dark, 999f));
            int side = (int) (24 * d);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(side, side);
            aLp.rightMargin = (int) (8 * d);
            av.setLayoutParams(aLp);
            PanelKit.loadThumb(av, e.avatar, Hosts.current().referer, side);
            tagRow.addView(av);
        }

        TextView kind = new TextView(act);
        kind.setText(e.isVideo() ? "视频" : "主页");
        kind.setTextSize(11);
        kind.setTypeface(Typeface.DEFAULT_BOLD);
        kind.setTextColor(Color.WHITE);
        kind.setPadding((int) (10 * d), (int) (3 * d), (int) (10 * d), (int) (3 * d));
        // 视频=橙渐变，主页=品牌色（照 yyds 的 bg_ward_type_video.xml）
        // v6.1：橙渐变改走 ColorOS 色板（COUI_ORANGE 系），徽章圆角统一用 R_NOTIF(16)
        kind.setBackground(e.isVideo()
                ? grad(Theme.COUI_ORANGE, 0xffff8c42, Theme.dp(act, Theme.R_NOTIF))
                : round(Theme.ACCENT, Theme.dp(act, Theme.R_NOTIF), null, d));
        tagRow.addView(kind);

        // 备注里的 #标签以小 chip 展示（最多 2 个，多了挤）
        List<String> tags = WardQuery.extractTags(e.note);
        for (int i = 0; i < tags.size() && i < 2; i++) {
            TextView tg = new TextView(act);
            tg.setText("#" + tags.get(i));
            tg.setTextSize(11);
            tg.setTextColor(Theme.ACCENT);
            tg.setPadding((int) (8 * d), (int) (3 * d), (int) (8 * d), (int) (3 * d));
            tg.setBackground(round(withAlpha(Theme.ACCENT, 0x14), 10 * d, withAlpha(Theme.ACCENT, 0x66), d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = (int) (6 * d);
            tagRow.addView(tg, lp);
        }
        tagRow.addView(new View(act), new LinearLayout.LayoutParams(
                0, 1, 1f));

        TextView time = new TextView(act);
        time.setTextSize(11);
        time.setTextColor(th.text3);
        time.setText(fmt(e.createdAt));
        tagRow.addView(time);
        card.addView(tagRow);

        // ---- 正文：备注优先，其次标题 ----
        TextView body = new TextView(act);
        body.setText(e.display());
        body.setTextSize(15);
        body.setTextColor(th.text);
        body.setMaxLines(4);
        body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        body.setLineSpacing(0f, 1.25f);
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = (int) (10 * d);
        card.addView(body, bLp);

        // ---- 备注块（备注与正文不同时才显示，避免重复）----
        if (e.note != null && !e.note.isEmpty()
                && e.title != null && !e.title.isEmpty()
                && !e.note.equals(e.title)) {
            LinearLayout noteBox = new LinearLayout(act);
            noteBox.setOrientation(LinearLayout.HORIZONTAL);
            noteBox.setGravity(Gravity.TOP);
            int npx = (int) (10 * d), npy = (int) (7 * d);
            noteBox.setPadding(npx, npy, npx, npy);
            noteBox.setBackground(round(th.surfaceAlt, 10 * d, th.hair, d));

            TextView ico = new TextView(act);
            ico.setText("📝");
            ico.setTextSize(13);
            noteBox.addView(ico);

            TextView nt = new TextView(act);
            nt.setText(e.title);
            nt.setTextSize(13);
            nt.setTextColor(th.text2);
            nt.setMaxLines(2);
            nt.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nLp.leftMargin = (int) (6 * d);
            noteBox.addView(nt, nLp);

            LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nbLp.topMargin = (int) (10 * d);
            card.addView(noteBox, nbLp);
        }

        // ---- 底部：id + 操作 ----
        LinearLayout foot = new LinearLayout(act);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);

        TextView idView = new TextView(act);
        idView.setText(e.targetId);
        idView.setTextSize(11);
        idView.setTextColor(th.text3);
        idView.setMaxLines(1);
        idView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        foot.addView(idView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        foot.addView(smallBtn(act, th, d, "✏️", new View.OnClickListener() {
            @Override public void onClick(View v) { editNote(act, th, e, reload); }
        }));
        foot.addView(smallBtn(act, th, d, "🗑️", new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(act, th, e, reload); }
        }));
        foot.addView(smallBtn(act, th, d, "🔗", new View.OnClickListener() {
            @Override public void onClick(View v) { share(act, e); }
        }));
        // ★ v1.60b：「查看」——跳回宿主对应页面。
        // 深链在部分宿主版本会被拒，失败时明确提示 + 复制 id（不静默失败）。
        foot.addView(jumpBtn(act, th, d, new View.OnClickListener() {
            @Override public void onClick(View v) { jump(act, e); }
        }));

        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = (int) (10 * d);
        card.addView(foot, fLp);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = (int) (8 * d);
        card.setLayoutParams(cLp);
        return card;
    }

    // ══════════════════ 操作 ══════════════════

    /** 编辑备注：弹输入框，写入后回调刷新。 */
    private static void editNote(final Activity act, final Theme th,
                                 final WardEntity e, final Runnable reload) {
        final EditText input = new EditText(act);
        input.setText(e.note == null ? "" : e.note);
        input.setHint("备注（可用 #标签 分类）");
        input.setTextSize(15);
        input.setHintTextColor(th.text3);
        input.setTextColor(th.text);
        input.setMaxLines(3);
        int p = (int) (14 * act.getResources().getDisplayMetrics().density);
        input.setPadding(p, p, p, p);

        new AlertDialog.Builder(act)
                .setTitle("备注")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final String note = input.getText() == null
                                ? "" : input.getText().toString().trim();
                        // DB 写操作放后台，写完回主线程刷新
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = WardQuery.updateNote(act, e, note);
                                MAIN.post(new Runnable() {
                                    @Override public void run() {
                                        DiagUi.toast(act, ok ? "备注已保存" : "备注保存失败");
                                        reload.run();
                                    }
                                });
                            }
                        }, "aplm-dl-wardnote").start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 删除：二次确认。 */
    /**
     * ★ v6.3（C4 / C7）：工具菜单 —— 导出、导入、重试队列。
     */
    private static void showToolsMenu(final Activity act, final Runnable reload) {
        final int pending = com.aplm123.dl.util.RetryQueue.count(act);
        final String[] items = new String[]{
                "导出插眼与备注（JSON）",
                "从 JSON 导入（合并）",
                pending > 0 ? "重试队列（" + pending + " 条待重试）"
                            : "重试队列（空）",
                "从剪贴板链接解析作品 ID",
                "清空全部插眼（不可恢复）",
        };
        new AlertDialog.Builder(act)
            .setTitle("插眼工具")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    switch (which) {
                        case 0: doExport(act); break;
                        case 1: doImport(act, reload); break;
                        case 2: showRetryQueue(act, reload); break;
                        case 3: doResolveLink(act); break;
                        default: doClearAll(act, reload); break;
                    }
                }
            })
            .show();
    }

    /**
     * 清空全部插眼（★ v6.6）。
     *
     * 此前只能逐条删除 —— `WardQuery.clearAll` 早就写好了却没有任何调用点，
     * 记录攒到几百条时用户只能一条条点。
     *
     * 清空不可恢复，所以这里做三件事：报出条数、明确写"不可恢复"、
     * 提醒同菜单里就能先导出备份。二次确认不是形式，是这条路径唯一的护栏。
     */
    private static void doClearAll(final Activity act, final Runnable reload) {
        int n = 0;
        try { n = com.aplm123.dl.store.Ward.dao(act).count(); } catch (Throwable ignored) { }
        if (n <= 0) {
            DiagUi.toast(act, "还没有插眼记录");
            return;
        }
        new AlertDialog.Builder(act)
            .setTitle("清空全部插眼")
            .setMessage("将删除全部 " + n + " 条记录（含备注），不可恢复。\n"
                    + "建议先用「导出插眼与备注（JSON）」备份。")
            .setNegativeButton("取消", null)
            .setPositiveButton("全部删除", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    boolean ok = false;
                    try { ok = WardQuery.clearAll(act); } catch (Throwable ignored) { }
                    DiagUi.toast(act, ok ? "已清空全部插眼" : "清空失败");
                    if (ok && reload != null) {
                        try { reload.run(); } catch (Throwable ignored) { }
                    }
                }
            })
            .show();
    }

    /** 导出：落盘到 Download/aplm-dl/（可被文件管理器看到），同时复制到剪贴板。 */
    private static void doExport(final Activity act) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String json = com.aplm123.dl.store.WardIO.export(act);
                String path = null;
                if (json != null) {
                    try {
                        String name = "ward-" + new java.text.SimpleDateFormat(
                                "yyyyMMdd-HHmmss", java.util.Locale.US)
                                .format(new java.util.Date()) + ".json";
                        java.io.File dir = new java.io.File(
                                android.os.Environment.getExternalStoragePublicDirectory(
                                        android.os.Environment.DIRECTORY_DOWNLOADS), "aplm-dl");
                        if (!dir.exists()) dir.mkdirs();
                        java.io.File f = new java.io.File(dir, name);
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                        fo.write(json.getBytes("UTF-8"));
                        fo.close();
                        path = f.getAbsolutePath();
                    } catch (Throwable t) {
                        Diag.error("wardExportFile", t);
                    }
                }
                final String p = path;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (json == null) {
                            DiagUi.toast(act, "导出失败");
                            return;
                        }
                        // 顺手入剪贴板：方便直接发给别人
                        try {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) act.getSystemService(
                                            android.content.Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                    "aplm 插眼", json));
                        } catch (Throwable ignored) { }
                        DiagUi.toast(act, p != null
                                ? "已导出：" + p + "（已复制到剪贴板）"
                                : "已复制到剪贴板");
                    }
                });
            }
        }, "aplm-dl-wardexport").start();
    }

    /** 导入：从剪贴板读。没用系统文件选择器 —— 宿主进程里拉 SAF 会把活动栈搞乱。 */
    private static void doImport(final Activity act, final Runnable reload) {
        String text = null;
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) act.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(act);
                text = cs == null ? null : cs.toString();
            }
        } catch (Throwable t) {
            Diag.error("wardImportClip", t);
        }
        final String json = text;
        if (json == null || !json.trim().startsWith("{")) {
            DiagUi.toast(act, "剪贴板里没有可导入的 JSON");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final com.aplm123.dl.store.WardIO.Result r =
                        com.aplm123.dl.store.WardIO.importJson(act, json);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        DiagUi.toast(act, r.summary());
                        if (reload != null) reload.run();
                    }
                });
            }
        }, "aplm-dl-wardimport").start();
    }

    /**
     * ★ v6.3（C7）：重试队列。
     *列出失败项，点一条重新下载。
     *重下走 AwemeHook.saveCurrent —— 会重新解析当前作品，
     * 而不是死磕已过期的旧地址（TikTok 播放地址带 expire）。
     */
    private static void showRetryQueue(final Activity act, final Runnable reload) {
        final java.util.List<com.aplm123.dl.util.RetryQueue.Entry> list =
                com.aplm123.dl.util.RetryQueue.all(act);
        if (list.isEmpty()) {
            DiagUi.toast(act, "无待重试项");
            return;
        }
        final String[] items = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            com.aplm123.dl.util.RetryQueue.Entry e = list.get(i);
            items[i] = "[" + e.kind + "] " + e.label()
                    + (e.reason != null && !e.reason.isEmpty() ? "  · " + e.reason : "");
        }
        items[list.size()] = "清空队列";

        new AlertDialog.Builder(act)
            .setTitle("重试队列")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == list.size()) {
                        com.aplm123.dl.util.RetryQueue.clear(act);
                        DiagUi.toast(act, "队列已清空");
                        if (reload != null) reload.run();
                        return;
                    }
                    com.aplm123.dl.util.RetryQueue.Entry e = list.get(which);
                    DiagUi.toast(act, "正在重试…");
                    // 重解析当前作品再下；成功后 AwemeHook 会自动出队
                    com.aplm123.dl.hooks.AwemeHook.saveCurrent(act);
                    if (reload != null) reload.run();
                }
            })
            .show();
    }

    /**
     * ★ v6.3（C6）：从剪贴板链接解析作品 ID。
     *
     * 能做的：短链（vm/vt.tiktok.com）跟随 302 拿到 awemeId，
     *         并把标准播放地址写进剪贴板，方便在浏览器里打开。
     *
     * 不能做的：直接下载。取地址靠的是宿主内已加载的 Aweme 对象（UrlFinder
     * 按类型+内容特征打分），纯链接拿不到带签名的播放流。
     * 这个限制必须在 UI 上说明，否则用户会以为功能坏了。
     */
    private static void doResolveLink(final Activity act) {
        String text = null;
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) act.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(act);
                text = cs == null ? null : cs.toString();
            }
        } catch (Throwable t) {
            Diag.error("resolveClip", t);
        }
        final String clip = text;
        if (clip == null || !com.aplm123.dl.hooks.LinkResolver.looksLikeTikTok(clip)) {
            DiagUi.toast(act, "剪贴板里没有 TikTok 链接");
            return;
        }
        DiagUi.toast(act, "正在解析链接…");
        new Thread(new Runnable() {
            @Override public void run() {
                final String id = com.aplm123.dl.hooks.LinkResolver.resolveId(clip);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (id == null) {
                            DiagUi.toast(act, "解析失败：链接里找不到作品 ID");
                            return;
                        }
                        new AlertDialog.Builder(act)
                            .setTitle("解析成功")
                            .setMessage("作品 ID：" + id
                                    + "\n\n要下载这条，请在 TikTok 里打开它，"
                                    + "\n再点分享面板里的下载按钮。"
                                    + "\n\n（直接用链接下载需要签名参数，"
                                    + "\n本模块走的是宿主内取址路径）")
                            .setPositiveButton("复制链接", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    try {
                                        android.content.ClipboardManager cm =
                                                (android.content.ClipboardManager) act.getSystemService(
                                                        android.content.Context.CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                                "tiktok", "https://www.tiktok.com/@i/video/" + id));
                                        DiagUi.toast(act, "已复制标准链接");
                                    } catch (Throwable ignored) { }
                                }
                            })
                            .setNegativeButton("关闭", null)
                            .show();
                    }
                });
            }
        }, "aplm-dl-resolve").start();
    }

    private static void confirmDelete(final Activity act, final Theme th,
                                      final WardEntity e, final Runnable reload) {
        new AlertDialog.Builder(act)
                .setTitle("删除插眼")
                .setMessage(e.display())
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final boolean ok = WardQuery.delete(act, e);
                                MAIN.post(new Runnable() {
                                    @Override public void run() {
                                        DiagUi.toast(act, ok ? "已删除" : "删除失败");
                                        reload.run();
                                    }
                                });
                            }
                        }, "aplm-dl-warddel").start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 分享：把单条内容复制到剪贴板（模块内不引 Intent，最稳）。 */
    private static void share(Activity act, WardEntity e) {
        String txt = (e.isVideo() ? "[视频] " : "[主页] ") + e.display()
                + "\nid: " + e.targetId;
        DiagUi.copyText(act, txt, "已复制到剪贴板");
    }

    /**
     * ★ v1.60b：「查看」——跳回宿主对应页面。
     *
     * 跳转本身的分层策略在 WardJump 里（深链 → 显式 Activity）。
     * 这里只负责**把结果翻译成人话**：
     *   - 成功 → 静默（宿主已经切过去了，再弹 toast 反而吵）
     *   - 失败 → 明确告知 + 把 id 复制到剪贴板，用户可自己粘贴搜索
     *
     * 为什么失败也要有出口：验证过 `DetailActivity` 在 manifest 里
     * **没有 intent-filter**，而用户主页 Activity 的名字各版本不同
     * （46.x 有 UserProfileActivity，47.x 名单里已经没有了）。
     * 所以深链有失败的可能 —— 静默失败会让用户以为"按钮坏了"。
     */
    private static void jump(Activity act, WardEntity e) {
        WardJump.Result r;
        try {
            r = e.isVideo()
                    ? WardJump.openVideo(act, e.targetId)
                    : WardJump.openAuthor(act, e.targetId);
        } catch (Throwable t) {
            Diag.error("wardJump", t);
            r = WardJump.Result.FAILED;
        }
        if (r == WardJump.Result.OK_DEEPLINK || r == WardJump.Result.OK_ACTIVITY) {
            return;   // 已跳转，不打扰
        }
        if (r == WardJump.Result.NO_HOST) {
            DiagUi.toast(act, "当前不在宿主内，无法跳转");
            return;
        }
        // FAILED：给出口 —— 复制 id，用户可自己搜索
        DiagUi.copyText(act, e.targetId,
                "宿主不支持跳转，id 已复制（可粘贴搜索）");
    }

    // ══════════════════ 小部件 ══════════════════

    private static View handle(Activity act, boolean dark, float d) {
        View v = new View(act);
        GradientDrawable g = new GradientDrawable();
        // v6.1：改用 Theme token（三处 Ward*Sheet 此前各自硬编码了同一个值）
        g.setColor(dark ? Theme.COUI_HANDLE_DARK : Theme.COUI_HANDLE_LIGHT);
        g.setCornerRadius(3 * d);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                (int) (36 * d), (int) (4 * d));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = (int) (10 * d);
        v.setLayoutParams(lp);
        return v;
    }

    /** 顶栏图标按钮。 */
    private static TextView iconBtn(Activity act, Theme th, String glyph,
                                    View.OnClickListener l) {
        float d = act.getResources().getDisplayMetrics().density;
        TextView t = new TextView(act);
        t.setText(glyph);
        t.setTextSize(15);
        t.setTextColor(th.text2);
        t.setGravity(Gravity.CENTER);
        int s = (int) (30 * d);
        t.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    /** 条目底部的 32dp 圆形操作按钮。 */
    private static TextView smallBtn(Activity act, Theme th, float d, String glyph,
                                     View.OnClickListener l) {
        TextView t = new TextView(act);
        t.setText(glyph);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        int s = (int) (30 * d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.leftMargin = (int) (6 * d);
        t.setLayoutParams(lp);
        t.setBackground(round(th.surfaceAlt, 999f, null, d));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    /**
     * ★ v1.60b：「查看」按钮 —— 品牌色实心胶囊。
     *
     * 照 yyds 的 `bg_ward_jump_button_modern`：白字、高 32dp、
     * 最小宽度 68dp、左右各 16dp 内边距、全圆角。
     * 用实心品牌色而不是圆形图标，是因为它是**主操作**
     * （编辑/删除/复制都是次要的图标按钮）。
     */
    private static TextView jumpBtn(Activity act, Theme th, float d,
                                    View.OnClickListener l) {
        TextView t = new TextView(act);
        t.setText("查看");
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, (int) (32 * d));
        lp.leftMargin = (int) (6 * d);
        t.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.ACCENT);
        bg.setCornerRadius(999f);
        t.setBackground(bg);
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }
    private static GradientDrawable round(int color, float radiusPx, Integer stroke, float d) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (stroke != null) g.setStroke(Math.max(1, (int) (0.6f * d)), stroke);
        return g;
    }

    private static GradientDrawable grad(int from, int to, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{from, to});
        g.setCornerRadius(radiusPx);
        return g;
    }

    private static int withAlpha(int color, int alpha) {
        return ((alpha & 0xff) << 24) | (color & 0x00ffffff);
    }

    private static String fmt(long ms) {
        if (ms <= 0) return "-";
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ms));
        } catch (Throwable t) {
            return "-";
        }
    }
}
