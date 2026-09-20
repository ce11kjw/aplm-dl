package com.aplm123.dl.ui.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.OverScroller;

/**
 * 首页卡片流：手写横向滚动 + 惯性 + 吸附（v2.17 重写手势层）。
 *
 * 为什么不用 RecyclerView：见历史注释（customview 1.1.0 缺 PoolingContainer，
 * 运行时 NoClassDefFoundError 会让首页空白）。首页只有 5 张卡，
 * 视图回收没有价值，HorizontalScrollView + 自绘惯性完全可控。
 *
 * ══════ v2.17 修的三件事（用户反馈"松手立马停、太僵硬"）══════
 *
 * 1) 松手立即停。旧版 UP 时 postDelayed(settle, 60)，60ms 后无条件
 *    snapToNearest() —— 不管速度多大都被"押"回最近一张卡，动量感被抹平。
 *    现在 UP 时读 VelocityTracker：够快就走惯性，慢则按方向投下一张。
 *
 * 2) 落位是"撞"上去的。旧版 Scroller 定长 300ms 匀减速。
 *    现在改用 OverScroller，吸附与惯性共用同一条系统滚动曲线。
 *
 * 3) 首帧跟手有延迟。卡片交还手势的同时把当前 MOVE 喂进来
 *    （consumeDrag），从第一帧起就不丢事件。
 *
 * 保留不动：点卡进页（500ms 防抖在 MainActivity）、指示点跟随、
 * 吸附口径 = 离屏幕中心最近的卡。
 * ═══════════════════════════════════════════════════════
 */
final class CardStrip extends HorizontalScrollView {

    /** 无惯性时的吸附时长。 */
    private static final int SNAP_MS = 260;
    /** 判定为"滑了一下"的最小速度（px/s）。 */
    private static final int MIN_FLING = 900;
    /** 速度上限，防止一滑到底。 */
    private static final int MAX_FLING = 7600;
    /** 已居中判定容差（px）。 */
    private static final int TOLERANCE = 2;
    /** 惯性滑行段时长。 */
    private static final int GLIDE_MS = 200;

    private final OverScroller scroller;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout row;
    private final int touchSlop;

    private VelocityTracker tracker;

    private int cardW;
    private int cardCount;
    private int maxScroll = 0;

    private boolean dragging;
    private float downX;

    interface Listener { void onTap(int index); }
    private Listener listener;

    interface PageListener { void onPage(int index); }
    private PageListener pageListener;
    private int lastPage = -1;

    private final Runnable snapBack = new Runnable() {
        @Override public void run() { glideToNearest(); }
    };

    CardStrip(Context ctx) {
        super(ctx);
        scroller = new OverScroller(ctx);
        touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(false);
        setMotionEventSplittingEnabled(false);

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    void setListener(Listener l) { this.listener = l; }
    void setPageListener(PageListener l) { this.pageListener = l; }

    void setCardValue(int index, String value) {
        if (index < 0 || index >= row.getChildCount()) return;
        View c = row.getChildAt(index);
        if (c instanceof HomeCardView) ((HomeCardView) c).setValue(value);
    }

    void addCard(HomeCardView card, int cardW, int cardH, int gap, int sidePad) {
        row.setPadding(sidePad, 0, sidePad, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
        lp.rightMargin = gap;
        card.setLayoutParams(lp);
        row.addView(card);
    }

    void finishCards() {
        cardCount = row.getChildCount();
        if (cardCount > 0) cardW = row.getChildAt(0).getWidth();
        notifyPage(0);
    }

    void setCardSize(int w) { this.cardW = w; }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int content = row.getWidth();
        int vw = getWidth();
        if (content > 0 && vw > 0) maxScroll = Math.max(0, content - vw);
    }

    // ================= 页码 =================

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
        if (x < 0) x = 0;
        if (maxScroll > 0 && x > maxScroll) x = maxScroll;
        super.scrollTo(x, y);
        notifyPage(centerIndex());
    }

    // ================= 吸附 / 惯性 =================

    void snapToNearest() {
        if (cardCount == 0) return;
        smoothTo(centerOf(centerIndex()), SNAP_MS);
    }

    /** 惯性滑行结束后回吸到最近卡（留一点滑动余韵）。 */
    private void glideToNearest() {
        if (cardCount == 0) return;
        int want = centerOf(centerIndex());
        int dx = want - getScrollX();
        if (Math.abs(dx) <= TOLERANCE) return;
        // 用很短的一段滚动把"过冲"收回来，速度感比 snapToNearest 更自然
        scroller.startScroll(getScrollX(), 0, dx, 0, Math.min(220, 90 + Math.abs(dx) / 3));
        postInvalidateOnAnimation();
    }

    private int centerOf(int i) {
        View c = row.getChildAt(i);
        if (c == null) return getScrollX();
        return c.getLeft() + c.getWidth() / 2 - getWidth() / 2;
    }

    private void smoothTo(int x, int dur) {
        if (x < 0) x = 0;
        if (maxScroll > 0 && x > maxScroll) x = maxScroll;
        int dx = x - getScrollX();
        if (Math.abs(dx) <= TOLERANCE) return;
        scroller.startScroll(getScrollX(), 0, dx, 0, dur);
        postInvalidateOnAnimation();
    }

    /**
     * 放手后的落位决策 —— 手感的核心。
     *
     *   快滑 → 顺着方向越过 1~3 张，过冲一段再回吸
     *   慢滑 → 按位移方向投到相邻一张；位移太小退回当前卡
     */
    private void settle(int velocityX) {
        if (cardCount == 0) return;

        final int page = cardW + gapPx();
        final int dir = velocityX > 0 ? 1 : (velocityX < 0 ? -1 : 0);
        final int v = Math.abs(velocityX);
        final int from = centerIndex();

        if (v >= MIN_FLING && dir != 0 && page > 0) {
            float ratio = Math.min(2.4f, v / (float) MIN_FLING);
            int pages = Math.max(1, (int) Math.floor(ratio));
            int to = from + dir * pages;
            if (to < 0) to = 0;
            if (to > cardCount - 1) to = cardCount - 1;

            int overshoot = page / 5;
            int want = centerOf(to) + dir * overshoot;
            if (want < 0) want = 0;
            if (maxScroll > 0 && want > maxScroll) want = maxScroll;

            int dx = want - getScrollX();
            if (Math.abs(dx) > TOLERANCE) {
                scroller.startScroll(getScrollX(), 0, dx, 0, GLIDE_MS);
                postInvalidateOnAnimation();
            }
            handler.removeCallbacks(snapBack);
            handler.postDelayed(snapBack, GLIDE_MS + 30);
            return;
        }

        int to;
        if (dir != 0) {
            int scrolled = Math.abs(getScrollX() - centerOf(from));
            if (scrolled > page * 0.55f || v > 220) {
                to = from + dir;
                if (to < 0) to = 0;
                if (to > cardCount - 1) to = cardCount - 1;
            } else {
                to = from;
            }
        } else {
            to = from;
        }
        smoothTo(centerOf(to), SNAP_MS);
    }

    private int gapPx() {
        if (row.getChildCount() < 2) return 0;
        View a = row.getChildAt(0), b = row.getChildAt(1);
        return b.getLeft() - a.getRight();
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
                handler.removeCallbacks(snapBack);
                if (!scroller.isFinished()) scroller.abortAnimation();
                obtainTracker();
                tracker.addMovement(e);
                downX = e.getX();
                dragging = false;
                break;

            case MotionEvent.ACTION_MOVE:
                if (tracker != null) tracker.addMovement(e);
                if (!dragging && Math.abs(e.getX() - downX) > touchSlop) dragging = true;
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int vx = 0;
                if (tracker != null) {
                    tracker.addMovement(e);
                    try {
                        tracker.computeCurrentVelocity(1000, MAX_FLING);
                        vx = (int) tracker.getXVelocity();
                    } catch (Throwable ignored) { }
                    releaseTracker();
                }
                handler.removeCallbacks(snapBack);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) settle(vx);
                break;
            }
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    /**
     * 卡片判定为横滑后，把当前 MOVE 交进来（v2.11 的老问题）：
     * 卡片在 DOWN 时抢了手势，等超过 touchSlop 才交还，但事件流向在
     * DOWN 时就定了，父容器本次序列拿不到 MOVE —— 于是"松手才放开"
     * 等于"从来没放开"。这里由卡片主动把该帧 MOVE 喂进来。
     */
    void consumeDrag(MotionEvent e) {
        handler.removeCallbacks(snapBack);
        if (!scroller.isFinished()) scroller.abortAnimation();
        obtainTracker();
        tracker.addMovement(e);
        downX = e.getX();
        dragging = true;
        super.onTouchEvent(e);
    }

    private void obtainTracker() {
        if (tracker == null) tracker = VelocityTracker.obtain();
        else tracker.clear();
    }

    private void releaseTracker() {
        if (tracker != null) {
            tracker.recycle();
            tracker = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(snapBack);
        if (scroller != null) scroller.abortAnimation();
        releaseTracker();
        super.onDetachedFromWindow();
    }

    static int slopOf(Context ctx) {
        return ViewConfiguration.get(ctx).getScaledTouchSlop();
    }
}
