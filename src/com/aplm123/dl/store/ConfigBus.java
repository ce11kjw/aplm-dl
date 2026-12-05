package com.aplm123.dl.store;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;

import com.aplm123.dl.hooks.Diag;
import com.aplm123.dl.hooks.Hosts;
import com.aplm123.dl.hooks.Settings;

import java.util.Map;

/**
 * 跨进程配置下发（★ v6.5 新增）。
 *
 * ===== 为什么非要有这一层 =====
 * hook 跑在宿主进程（TikTok），独立 App 在另一个进程，两边各自持有
 * `SharedPreferences("aplm_dl_cfg")` —— **同名但是两个不同的物理文件**
 * （分别在两个 app 的私有目录下）。于是：
 *
 *   · App 里点「主开关」，写的是 App 的那份 → 宿主读不到，面板照旧注入；
 *   · 宿主里点「省流画质」，写的是宿主的那份 → App 界面仍是旧值。
 *
 * 把两边的类合并（Config 门面化）只解决了"同进程内两套键空间"的问题，
 * **跨进程这堵墙合并类合不掉**，必须有一条真实的传输通道。这里用广播。
 *
 * ===== 谁是真相 =====
 * 独立 App 的那份持久配置是**真相**（用户设置的地方），宿主那份是**实时副本**。
 *   · 宿主启动 → 向 App 要一次全量（{@link #requestSync}）→ 冷启动也不会用旧值；
 *   · 任一边改完 → 向另一边推一次全量（{@link #APPLY}）；
 *   · 收到 APPLY 的一方**只落盘、不再回推** —— 这是防广播乒乓的唯一约束。
 *
 * ===== 为什么不用别的办法 =====
 *   · `createPackageContext` 读模块自己的 prefs：Android 11+ 包可见性下会抛
 *     NameNotFoundException（见 HostVersions 里同一条踩坑记录），不可靠；
 *   · 世界可读 sdcard 文件（Config 旧注释里许诺过）：Android 10+ 作用域存储
 *     下宿主读不到另一个 App 的目录，从来就没实现过；
 *   · ContentProvider：要在清单里声明并自己做权限模型，为一个几十字节的
 *     配置表引入 provider 属于过度设计。
 *
 * ===== 安全边界（明确写出来，别假装没有）=====
 * 宿主侧接收器必须以 EXPORTED 注册（否则别的包发不进来），App 侧接收器也
 * 必须 exported="true"（否则宿主唤不醒它）。所以理论上同机的任意应用可以
 * 伪造一条 APPLY 广播，改掉**本模块自己的**开关值。
 * 影响面限于"下载画质 / 面板开关 / 净化开关"这类偏好，不涉及数据外泄、
 * 不提权、不落任何文件路径，故接受；真要做鉴权得引入 uid↔包名映射，
 * 而那恰恰又是包可见性禁止的。
 */
public final class ConfigBus {

    /** 模块自己的包名 —— App 侧收广播、宿主侧发广播都要用。 */
    public static final String MODULE_PKG = "com.aplm123.dl";

    /** App 侧接收器（清单里静态声明，宿主发显式广播把它唤起来）。 */
    private static final String RECEIVER_CLS = "com.aplm123.dl.store.CfgReceiver";

    /** 宿主 → App：把你的全量配置推给我（宿主每次启动要一次）。 */
    public static final String ACTION_SYNC = "com.aplm123.dl.action.CFG_SYNC";

    /** 双向：这是我的全量配置，落盘。收到方不得再回推。 */
    public static final String ACTION_APPLY = "com.aplm123.dl.action.CFG_APPLY";

    /** 全量配置快照，值类型只允许 Boolean / Integer / Long / Float / String。 */
    public static final String EXTRA_CFG = "cfg";

    /** 本进程是否已注册宿主接收器（hook 类静态字段，天然按进程隔离）。 */
    private static volatile boolean hostRegistered;
    /** 本进程是否已发过同步请求。 */
    private static volatile boolean syncRequested;

    private ConfigBus() {}

    // ══════════════════ 快照 / 回填（两边共用）══════════════════

    /**
     * 整表快照。
     *
     * 只搬四种基本类型 —— SharedPreferences 里可能还有 StringSet，
     * 当前没有任何键用它，混进 Bundle 反而多一类要校验的类型。
     */
    static Bundle snapshot(Context ctx) {
        Bundle b = new Bundle();
        try {
            SharedPreferences p = Settings.raw(ctx);
            if (p == null) return b;
            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                if (e == null || e.getKey() == null) continue;
                String k = e.getKey();
                Object v = e.getValue();
                if (v instanceof Boolean) b.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) b.putInt(k, (Integer) v);
                else if (v instanceof Long) b.putLong(k, (Long) v);
                else if (v instanceof Float) b.putFloat(k, (Float) v);
                else if (v instanceof String) b.putString(k, (String) v);
            }
        } catch (Throwable t) {
            Diag.error("cfgSnapshot", t);
        }
        return b;
    }

    /**
     * 把快照写进**当前进程**的 prefs。
     *
     * 类型必须按 Bundle 里真实的类型写回：画质是 int、落点是 int、开关是
     * boolean，用错类型写会 getInt 抛 ClassCastException（而且是在宿主里抛，
     * 堆栈对用户毫无意义）。
     *
     * @return 实际写入的键数
     */
    static int applyOwn(Context ctx, Bundle b) {
        if (b == null) return 0;
        try {
            SharedPreferences p = Settings.raw(ctx);
            if (p == null) return 0;
            SharedPreferences.Editor ed = p.edit();
            int n = 0;
            for (String k : b.keySet()) {
                if (k == null) continue;
                Object v = b.get(k);
                if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                else if (v instanceof Long) ed.putLong(k, (Long) v);
                else if (v instanceof Float) ed.putFloat(k, (Float) v);
                else if (v instanceof String) ed.putString(k, (String) v);
                else continue;
                n++;
            }
            if (n > 0) ed.apply();
            return n;
        } catch (Throwable t) {
            Diag.error("cfgApply", t);
            return 0;
        }
    }

    // ══════════════════ App 侧 ══════════════════

    /**
     * App 侧改完设置后调用：把全量配置推给所有宿主。
     *
     * 宿主没装 / 没运行都无所谓 —— 广播发出去没人收就算了；
     * 宿主下次启动会主动要一次全量（{@link #requestSync}），不会漏。
     */
    public static void pushToHost(Context ctx) {
        if (ctx == null) return;
        try {
            Bundle snap = snapshot(ctx);
            Intent i = new Intent(ACTION_APPLY).putExtra(EXTRA_CFG, snap);
            for (Hosts.Profile prof : Hosts.all()) {
                try {
                    Intent one = new Intent(i);
                    // setPackage 而不是 setComponent：宿主的接收器是**动态注册**的，
                    // 没有类名可指，只能按包名投递。
                    one.setPackage(prof.pkg);
                    ctx.sendBroadcast(one);
                } catch (Throwable t) {
                    Diag.error("cfgPush", t);
                }
            }
        } catch (Throwable t) {
            Diag.error("cfgPush", t);
        }
    }

    // ══════════════════ 宿主侧 ══════════════════

    /**
     * 在宿主进程里注册接收器。幂等，可反复调。
     *
     * 用 **Application Context** 注册：Activity 被销毁时不会自动反注册，
     * 挂 Activity 上会留 IntentReceiverLeaked。接收器生命周期 = 宿主进程，
     * 正是我们要的。
     */
    public static void registerHostReceiver(Context ctx) {
        if (ctx == null || hostRegistered) return;
        synchronized (ConfigBus.class) {
            if (hostRegistered) return;
            Context app = ctx.getApplicationContext();
            if (app == null) app = ctx;
            try {
                IntentFilter f = new IntentFilter(ACTION_APPLY);
                BroadcastReceiver r = new HostReceiver();
                if (Build.VERSION.SDK_INT >= 33) {
                    // Android 13+ 强制要求显式声明导出性，否则注册直接抛异常。
                    // 我们**必须**收别的包（模块 App）发来的广播，故 EXPORTED。
                    app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
                } else {
                    app.registerReceiver(r, f);
                }
                hostRegistered = true;
            } catch (Throwable t) {
                Diag.error("cfgReceiver", t);
            }
        }
    }

    /**
     * 宿主启动时向 App 要一次全量配置（每进程只发一次）。
     *
     * 为什么必须有：用户在 App 里改完设置、**完全退出 TikTok 之后**才重新打开，
     * 这期间没有任何推送能到达宿主进程 —— 不主动拉一次，宿主就一直用旧值。
     */
    public static void requestSync(Context ctx) {
        if (syncRequested) return;
        syncRequested = true;
        sendSync(ctx);
    }

    private static void sendSync(Context ctx) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(ACTION_SYNC);
            // 显式 ComponentName：Android 8+ 禁止隐式广播唤静态接收器，
            // 只有显式指定组件才能把**没在运行**的 App 进程拉起来。
            i.setComponent(new ComponentName(MODULE_PKG, RECEIVER_CLS));
            ctx.sendBroadcast(i);
        } catch (Throwable t) {
            Diag.error("cfgSync", t);
        }
    }

    /**
     * 宿主侧改完设置后调用：把宿主副本推给 App，让独立 App 的界面跟着变。
     *
     * 少了这一步，用户在宿主设置面板把画质改成「省流」，独立 App 仍显示
     * 「高清」—— 两个界面各说一套，比只有一个界面更糟。
     */
    public static void publishToApp(Context ctx) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(ACTION_APPLY);
            i.setComponent(new ComponentName(MODULE_PKG, RECEIVER_CLS));
            i.putExtra(EXTRA_CFG, snapshot(ctx));
            ctx.sendBroadcast(i);
        } catch (Throwable t) {
            Diag.error("cfgPublish", t);
        }
    }

    /** 宿主进程内的接收器：收到 App 推来的全量配置，落盘。 */
    private static final class HostReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (context == null || intent == null) return;
            if (!ACTION_APPLY.equals(intent.getAction())) return;
            try {
                Bundle b = intent.getBundleExtra(EXTRA_CFG);
                int n = applyOwn(context, b);
                if (n > 0) Diag.cfgSynced(n);
            } catch (Throwable t) {
                Diag.error("cfgReceive", t);
            }
        }
    }
}
