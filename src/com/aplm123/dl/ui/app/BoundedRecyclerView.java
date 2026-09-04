package com.aplm123.dl.ui.dyyds;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * 1:1 对应 Dyyds 的 com.android.app.CustomRecyclerView。
 *
 * Dyyds 侧：
 *   Superclass    : Lyyds/ᛱᛸᛱᛵ;（混淆后的 androidx RecyclerView）
 *   Instance field: ᛴᲈᛳᛴ : I        —— maxHeight
 *   <init>(Context) / <init>(Context, AttributeSet)
 *   onMeasure(II)                    —— 超过 maxHeight 就夹住
 *   setMaxHeight(I)
 *
 * aplm-dl 不打包 androidx.recyclerview（模块 APK 要尽量小），
 * 所以父类换成 FrameLayout —— 唯一用途是「限高容器」，
 * onMeasure 夹高的逻辑与 Dyyds 完全一致，插眼列表/图集列表放里面即可滚动。
 */
public final class BoundedRecyclerView extends FrameLayout {
    /** 对应 Dyyds 的 ᛴᲈᛳᛴ : I。0 表示不限制。 */
    private int maxHeight;

    public BoundedRecyclerView(Context context) {
        this(context, null);
    }

    public BoundedRecyclerView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 对应 Dyyds setMaxHeight(I)V。 */
    public void setMaxHeight(int px) {
        if (maxHeight == px) return;
        maxHeight = px;
        requestLayout();
    }

    public int getMaxHeight() { return maxHeight; }

    /** 对应 Dyyds onMeasure(II)V：先按原意测，再夹到 maxHeight。 */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int spec = heightSpec;
        if (maxHeight > 0) {
            int mode = MeasureSpec.getMode(heightSpec);
            int size = MeasureSpec.getSize(heightSpec);
            if (mode == MeasureSpec.UNSPECIFIED || size > maxHeight) {
                spec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST);
            }
        }
        super.onMeasure(widthSpec, spec);
    }
}
