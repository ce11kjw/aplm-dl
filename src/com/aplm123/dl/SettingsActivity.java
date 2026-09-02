package com.aplm123.dl;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.TextView;

public class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView tv = new TextView(this);
        tv.setText("aplm下载 模块已安装\n在 LSPosed 中启用并勾选目标 App 作用域");
        tv.setTextColor(Color.WHITE);
        tv.setBackgroundColor(Color.parseColor("#0d1220"));
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(16);
        setContentView(tv);
    }
}
