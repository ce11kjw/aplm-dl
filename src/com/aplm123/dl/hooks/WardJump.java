package com.aplm123.dl.hooks;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import de.robv.android.xposed.XposedBridge;

/**
 * 跳转到作品 / 作者主页（v1.60b）。
 *
 * ═══ 为什么不能硬编码 Activity ═══
 * 反编译核对过 TikTok 46.8.3 / 47.0.15 的 AndroidManifest：
 *   - `com.ss.android.ugc.aweme.detail.ui.DetailActivity` **存在但无 intent-filter**
 *     （只能用内部 Intent extras 启动，extras 的 key 随版本变）
 *   - 用户主页 Activity 的名字**各版本不一致**（46.x 有 UserProfileActivity，
 *     47.x 名单里已经没有，改为 profile.business.* 下的多个页面）
 *   - 真正能用 scheme 直达的只有支付类（pipopay）等 SDK 回调
 *
 * 所以硬编码任何一个类名/extra key 都注定在某次宿主升级后失效 ——
 * 与 `ClassFinder` 注释里纠正过的"把同源推断当实测"是同一类错误。
 *
 * ═══ 采用的分层策略 ═══
 * 按"成功率 × 稳定性"从高到低依次尝试，任一成功就返回：
 *
 *   ① **深链 URL**（最稳）：`snssdk1233://aweme/detail/<aid>` 与
 *      `snssdk1233://user/profile/<uid>`。TikTok 自带一个通配 router
 *      （manifest 里 `android:scheme="*"`），会把这些转成内部 Intent。
 *      scheme 用 `snssdk1233`（美区）与 `musically` 兜底。
 *
 *   ② **显式 Activity + extras**（次稳）：DetailActivity 的常见 extra key
 *      按候选依次试。列了反编译里出现过的名字，不猜单一个。
 *
 *   ③ 全都失败 → 明确告知用户"宿主版本不支持跳转"，**不静默失败**。
 *
 * ⚠️ 全程 try/catch：跳转失败绝不能影响下载/插眼等主功能。
 */
public final class WardJump {

    private static final String TAG = "aplm-dl/jump";

    /** TikTok 的 deep-link schemes。1233 = 国际版，musically 是历史遗留别名。 */
    private static final String[] SCHEMES = {"snssdk1233", "musically", "snssdk1180"};

    /** DetailActivity 的 aid extra 候选名（反编译见到的几种写法）。 */
    private static final String[] AID_KEYS = {
            "aweme_id", "aid", "id", "awemeId", "video_id",
    };

    private static final String DETAIL_ACTIVITY =
            "com.ss.android.ugc.aweme.detail.ui.DetailActivity";

    private WardJump() {}

    /** 跳转结果，供调用方决定怎么提示。 */
    public enum Result {
        /** 已用深链成功发起。 */
        OK_DEEPLINK,
        /** 已用显式 Activity 发起。 */
        OK_ACTIVITY,
        /** 宿主不是 TikTok（包名不匹配），没尝试。 */
        NO_HOST,
        /** 所有方式都失败。 */
        FAILED
    }

    /**
     * 跳到作品详情。
     *
     * @param ctx 任意 Context（内部解析 Activity）
     * @param aid awemeId（19 位数字）
     */
    public static Result openVideo(Context ctx, String aid) {
        if (aid == null || aid.isEmpty()) return Result.FAILED;
        Activity act = activityOf(ctx);
        if (act == null) return Result.FAILED;

        // ① 深链：把 https 分享链改写成 snssdk scheme
        for (String scheme : SCHEMES) {
            if (fire(act, Uri.parse(scheme + "://aweme/detail/" + aid))) {
                return Result.OK_DEEPLINK;
            }
        }

        // ② 显式 Activity + 多种 extra key（逐个试，只要一个能过就行）
        for (String key : AID_KEYS) {
            try {
                Intent i = new Intent();
                i.setClassName(act.getPackageName(), DETAIL_ACTIVITY);
                i.putExtra(key, aid);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(i);
                return Result.OK_ACTIVITY;
            } catch (Throwable t) {
                // 换下一个 key
            }
        }
        XposedBridge.log(TAG + ": openVideo 全部失败 aid=" + aid);
        return Result.FAILED;
    }

    /**
     * 跳到作者主页。
     *
     * @param uid 作者 uid（19 位数字）
     */
    public static Result openAuthor(Context ctx, String uid) {
        if (uid == null || uid.isEmpty()) return Result.FAILED;
        Activity act = activityOf(ctx);
        if (act == null) return Result.FAILED;

        for (String scheme : SCHEMES) {
            if (fire(act, Uri.parse(scheme + "://user/profile/" + uid))) {
                return Result.OK_DEEPLINK;
            }
        }
        // 主页没有稳定的 Activity 类名（各版本不同），不做 ② 层
        XposedBridge.log(TAG + ": openAuthor 深链失败 uid=" + uid);
        return Result.FAILED;
    }

    /**
     * 发起一个 view Intent，返回「是否有 Activity 接住」。
     *
     * 关键点：**必须用 resolveActivity 先探**，不能再靠 try/catch startActivity ——
     * ActivityNotFoundException 是在 startActivity 时才抛，
     * 而那时可能已经留下了半启动的窗口。先探则干净利落。
     */
    private static boolean fire(Activity act, Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(act.getPackageManager()) == null) return false;
            act.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 从任意 Context 解析 Activity。
     * 与 AwemeHook.activityOf 同逻辑 —— 分享面板的 View context 是
     * ContextThemeWrapper，`instanceof Activity` 为 false，必须逐层剥。
     */
    private static Activity activityOf(Context c) {
        while (c instanceof android.content.ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            Context base = ((android.content.ContextWrapper) c).getBaseContext();
            if (base == c) break;
            c = base;
        }
        return null;
    }
}
