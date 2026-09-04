package com.aplm123.dl.ui.dyyds;

import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.app.AlertDialog;
import com.aplm123.dl.FeatureRegistry;
import com.aplm123.dl.ui.FeatureDetailActivity;

/**
 * 1:1 仿 Dyyds 卡片回调：弹窗概要 → 跳详情。
 * 类名/方法名 aplm-dl 自己命名。
 */
public final class CardCallback {
    public final String id;

    public CardCallback(String id) { this.id = id; }

    public void onClick(final Context ctx) {
        FeatureRegistry.Feature f = FeatureRegistry.byId(id);
        if (f == null) return;
        new AlertDialog.Builder(ctx)
            .setTitle(f.name)
            .setMessage(f.summary)
            .setPositiveButton("查看状态", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    Intent i = new Intent(ctx, FeatureDetailActivity.class);
                    i.putExtra("id", id);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                }
            })
            .setNegativeButton("关闭", null)
            .show();
    }
}
