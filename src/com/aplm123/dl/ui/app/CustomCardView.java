package com.aplm123.dl.ui.dyyds;

import android.content.Context;
import android.util.AttributeSet;
import androidx.cardview.widget.CardView;

/**
 * 1:1 对应 Dyyds 的 com.android.app.CustomCardView。
 * Dyyds 侧：超类 androidx/cardview/widget/CardView，仅两个构造器，无字段无方法。
 * 存在意义是给 XML 一个自有类名，行为完全继承。
 */
public class CustomCardView extends CardView {
    public CustomCardView(Context context) { super(context); }
    public CustomCardView(Context context, AttributeSet attrs) { super(context, attrs); }
}
