package com.aplm123.dl.ui.app;

import android.content.Context;
import android.util.AttributeSet;
import androidx.constraintlayout.widget.ConstraintLayout;

/**
 * 1:1 对应 参考实现的 com.android.app.CustomConstraintLayout。
 * 参考实现 侧超类 Lyyds/ᲀᛲᛱᲇ;（混淆后的 ConstraintLayout），同样只有两个构造器。
 */
public class CustomConstraintLayout extends ConstraintLayout {
    public CustomConstraintLayout(Context context) { super(context); }
    public CustomConstraintLayout(Context context, AttributeSet attrs) { super(context, attrs); }
}
