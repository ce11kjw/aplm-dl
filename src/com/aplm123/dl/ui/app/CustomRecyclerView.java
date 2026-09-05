package com.aplm123.dl.ui.dyyds;

import android.content.Context;
import android.util.AttributeSet;
import androidx.recyclerview.widget.RecyclerView;

/**
 * 1:1 对应 Dyyds 的 com.android.app.CustomRecyclerView。
 *
 * Dyyds 侧：
 *   超类        Lyyds/ᛱᛸᛱᛵ;（混淆后的 androidx RecyclerView）
 *   实例字段 1  ᛴᲈᛳᛴ : I  —— maxHeight
 *   direct 2    两个构造器
 *   virtual 2   onMeasure(II) / setMaxHeight(I)
 *
 * 限高列表：内容少时按内容高，超阈值夹住并滚动。插眼列表条数不定，
 * 不限高会把整页顶出屏幕。
 */
public class CustomRecyclerView extends RecyclerView {

    /** 对应 Dyyds 的 ᛴᲈᛳᛴ : I。0 表示不限制。 */
    private int maxHeight;

    public CustomRecyclerView(Context context) { super(context); }
    public CustomRecyclerView(Context context, AttributeSet attrs) { super(context, attrs); }

    /** 对应 Dyyds setMaxHeight(I)V。 */
    public void setMaxHeight(int px) {
        if (maxHeight == px) return;
        maxHeight = px;
        requestLayout();
    }

    /** 对应 Dyyds onMeasure(II)V：先按原意测量，再夹到 maxHeight。 */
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
