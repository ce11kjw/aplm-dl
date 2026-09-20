package com.aplm123.dl.ui.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Scroller;
import android.widget.TextView;

/**
 * 首页卡片流：手写横向滚动 + 松手吸附。
 *
 * 为什么不用 RecyclerView（这是 v2.07/v2.08 反复失败的根因）：
 *   recyclerview 1.3.2 在 setAdapter 时会触发
 *   androidx.customview.poolingcontainer.PoolingContainer 类加载，
 *   而项目依赖里 customview 是 1.1.0（该类自 1.2.0 才引入）。
 *   结果是运行时 NoClassDefFoundError，且被 catch 吞掉 -> 界面空白。
 *
 *   MainActivity 里早有同类教训的注释：
 *   「RecyclerView 的构造会连带加载 ViewInfoStore -> androidx.collection.SimpleArrayMap」
 *
 *   首页只有 5 张卡，RecyclerView 的视图回收毫无价值，却带来一整条
 *   androidx 依赖链（recyclerview → customview → core → collection）。
 *   改用 HorizontalScrollView + Scroller，零额外依赖，行为完全可控。
 *
 * 吸附算法：找离屏幕中心最近的卡，滚过去。
 * ─────────────────────────────────────────────────────────
 * v2.11 修三处：
 *
 * 1) 横滑不动。卡片在 DOWN 时 requestDisallowInterceptTouchEvent(true)
 *    抢走了手势，等判定横滑再放开已经晚了（MOVE 的流向在事件序列开始时
 *    就定了）。这里新增 consumeDrag(MotionEvent)，让卡片在交还的同时
 *    把当前 MOVE 直接喂进来，本容器内部当成自己的 onTouchEvent 处理 ——
 *    滑动的第一帧起就不丢事件。
 *
 * 2) 指示点不跟随。原来只在 snapToNearest() 里回调，而吸附动画走
 *    Scroller + computeScroll，手指按着时 onTouchEvent 全程接管，
 *    computeScroll 根本不被调用。现在改在 scrollBy 里算「当前居中页」。
 *
 * 3) 承接卡片流里每个卡片「数值」的刷新（setCardValue），
 *    避免 MainActivity 去持有 HomeCardView 列表。
 * ─────────────────────────────────────────────────────────
 */
final class CardStrip extends HorizontalScrollView {

    /** 松手后判定吸附的等待时间（让惯性先停）。 */
    private static final int SETTLE_MS = 60;
    /** 吸附动画时长。 */
    private static final int SNAP_MS = 300;
    /** 已居中判定容差（px）。 */
    private static final int TOLERANCE = 2;

    private final Scroller scroller;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout row;
    private final int touchSlop;

    private int cardW;
    private int cardCount;

    /** 由外部设置：点击第 index 张卡。 */
    interface Listener { void onTap(int index); }
    private Listener listener;

    /** 当前居中卡变化时回调，用于更新指示点。 */
    interface PageListener { void onPage(int index); }
    private PageListener pageListener;
    private int lastPage = -1;

    private final Runnable settle = new Runnable() {
        @Override public void run() {
            snapToNearest();
        }
    };

    CardStrip(Context ctx) {
        super(ctx);
        scroller = new Scroller(ctx);
        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(false);

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    void setListener(Listener l) { this.listener = l; }

    void setPageListener(PageListener l) { this.pageListener = l; }

    /**
     * 给第 index 张卡设置右侧数值。MainActivity 用它填真实数据，
     * 不必自行持有 HomeCardView 引用。
     */
    void setCardValue(int index, String value) {
        if (index < 0 || index >= row.getChildCount()) return;
        View c = row.getChildAt(index);
        if (c instanceof HomeCardView) {
            ((HomeCardView) c).setValue(value);
        }
    }

    void addCard(HomeCardView card, int cardW, int cardH, int gap, int sidePad) {
        row.setPadding(sidePad, 0, sidePad, 0);
        // 间距用 margin 实现：最后一张不加右边距，否则末尾会多出一截空白
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(cardW, cardH);
        lp.rightMargin = gap;
        card.setLayoutParams(lp);
        row.addView(card);
    }

    void finishCards() {
        cardCount = row.getChildCount();
        if (cardCount > 0) {
            View first = row.getChildAt(0);
            cardW = first.getWidth();
        }
        // 首卡摆好后立刻把指示点钉在第 0 页
        notifyPage(0);
    }

    void setCardSize(int w) { this.cardW = w; }

    // ================= 页码 =================

    /**
     * v2.11：滚动过程中实时回调页码。
     *
     * 判定口径与 snapToNearest() 完全一致（离屏幕中心最近），
     * 否则滑动时指示点和最终落位会打架。
     */
    private void notifyPage(int index) {
        if (index < 0 || index >= cardCount) return;
        if (index == lastPage) return;
        lastPage = index;
        if (pageListener != null) pageListener.onPage(index);
    }

    /** 按当前 scrollX 算「离屏幕中心最近」的卡序号。 */
    private int centerIndex() {
        if (cardCount == 0) return 0;
        final int center = getWidth() / 2;
        final int scrollX = getScrollX();
        int bestIndex = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < cardCount; i++) {
            View c = row.getChildAt(i);
            if (c == null) continue;
            int cc = c.getLeft() + c.getWidth() / 2;
            int d = Math.abs(cc - (scrollX + center));
            if (d < bestDist) { bestDist = d; bestIndex = i; }
        }
        return bestIndex;
    }

    @Override
    public void scrollTo(int x, int y) {
        super.scrollTo(x, y);
        // v2.11：手指拖动、fling、吸附动画三条路最终都汇到这里
        notifyPage(centerIndex());
    }

    // ================= 吸附 =================

    /** 找离屏幕中心最近的卡，滚到它居中。 */
    void snapToNearest() {
        if (cardCount == 0 || cardW <= 0) return;

        final int center = getWidth() / 2;
        final int scrollX = getScrollX();

        int bestIndex = centerIndex();

        View target = row.getChildAt(bestIndex);
        if (target == null) return;

        int targetCenter = target.getLeft() + target.getWidth() / 2;
        int want = targetCenter - center;

        if (Math.abs(want - scrollX) <= TOLERANCE) return;   // 已经居中
        smoothScrollToX(want);
    }

    private void smoothScrollToX(int x) {
        scroller.startScroll(getScrollX(), 0, x - getScrollX(), 0, SNAP_MS);
        invalidate();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            postInvalidateOnAnimation();
        }
    }

    // ================= 触摸 =================

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handler.removeCallbacks(settle);
                scroller.forceFinished(true);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // 手指抬起后等一小会儿让惯性跑完，再吸附
                handler.removeCallbacks(settle);
                handler.postDelayed(settle, SETTLE_MS);
                break;
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    /**
     * v2.11：卡片判定为横滑后，把当前 MOVE 交进来。
     *
     * 为什么需要它：HomeCardView 在 DOWN 时抢了手势，等像素位移超过
     * touchSlop 才 requestDisallowInterceptTouchEvent(false)。但
     * ViewGroup 的事件分发一旦在某次 DOWN 时决定了目标，父容器在本次
     * 手势序列中拿不到 MOVE —— 于是"松手才放开"等于"从来没放开"，
     * 卡片流永远不滚。
     *
     * 这里由卡片主动把这一帧 MOVE 转进来，本容器当作自己的手势继续处理。
     * 不 return 结果给调用方（调用方只是丢掉这一帧）。
     */
    void consumeDrag(MotionEvent e) {
        handler.removeCallbacks(settle);
        scroller.forceFinished(true);
        super.onTouchEvent(e);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(settle);
        scroller.forceFinished(true);
        super.onDetachedFromWindow();
    }

    /** 供卡片在判定为"滑动"时调用：把事件交还给本容器。 */
    static int slopOf(Context ctx) {
        return ViewConfiguration.get(ctx).getScaledTouchSlop();
    }
}
