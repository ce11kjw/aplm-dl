package com.aplm123.dl.store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * 独立 App 侧的配置接收器（清单里静态声明，exported）。
 *
 * 只有两个动作，语义见 {@link ConfigBus}：
 *   CFG_SYNC  —— 宿主启动/打开设置面板时来要全量 → 把本 App 的配置推回去
 *   CFG_APPLY —— 宿主改了设置，把它的副本给我 → 落盘，让 App 界面跟着变
 *
 * 关键约束：**这里收到 APPLY 后绝对不能再 pushToHost**。
 * 否则宿主落盘 → 又推回 App → App 落盘 → 再推回宿主 …，两条广播互相追，
 * 电量与日志都会炸。同步只在"用户动手改设置"时发起，不在"收到别人的值"时发起。
 */
public final class CfgReceiver extends BroadcastReceiver {

    @Override public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (ConfigBus.ACTION_SYNC.equals(action)) {
            // 宿主处理器：它现在缺的是一份权威配置，直接整表推过去。
            ConfigBus.pushToHost(context);
        } else if (ConfigBus.ACTION_APPLY.equals(action)) {
            Bundle b = intent.getBundleExtra(ConfigBus.EXTRA_CFG);
            ConfigBus.applyOwn(context, b);
        }
    }
}
