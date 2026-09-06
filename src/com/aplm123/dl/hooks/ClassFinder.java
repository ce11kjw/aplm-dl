package com.aplm123.dl.hooks;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.ClassDataList;

/**
 * 找宿主的数据模型类。三级回落，越靠前越快：
 *
 *   1. 缓存    —— SharedPreferences 里上次找到的类名，命中即返回（宿主版本变了才失效）
 *   2. 已知名  —— 真机 40.2.0 dexdump 实测的类名。
 *                knownNames 全是 com.ss.android.ugc.aweme.* 条目（字节 aweme 代码库命名），TikTok 直接复用。
 *                TikTok 沿用字节 aweme 代码库，类名通用性已由真机验证 ——
 *                此前注释写"TikTok 46.6.3 实测"是不实的，那只是同源推断。
 *                所以 TikTok 上这一级很可能全落空，DexKit 才是主力通路。
 *   3. DexKit  —— 按 @SerializedName 特征串搜索，宿主改类名/改包也能找到
 *
 * 为什么需要第 3 级：模型类本身不混淆（Gson 要 keep 字段名），但**包路径会变**。
 * 宿主曾把 Music 从 music.model 挪走，硬编码类名就断。DexKit 搜的是
 * 类里出现的字符串常量（strong_beat_url 这种 @SerializedName 值），跟包路径无关。
 *
 * DexKit 扫宿主 56 块 dex 约 483MB，冷启动实测秒级，所以结果必须缓存。
 */
public final class ClassFinder {
    private static final String TAG = "aplm-dl/finder";
    private static final String PREFS = "aplm_dl_classes";
    /** 缓存随宿主版本失效：升级后包路径可能变，旧类名不能再信。 */
    private static final String KEY_VERSION = "host_version";

    /** 一个待查找的模型：已知类名 + DexKit 兜底用的特征串。 */
    public enum Model {
        AWEME("aweme",
              new String[]{"com.ss.android.ugc.aweme.feed.model.Aweme", "com.ss.ugc.aweme.Aweme"},
              new String[]{"aweme_id", "aweme_type"}),
        VIDEO("video",
              new String[]{"com.ss.android.ugc.aweme.feed.model.Video"},
              new String[]{"play_addr_h264", "play_addr_lowbr"}),
        MUSIC("music",
              new String[]{"com.ss.android.ugc.aweme.music.model.Music"},
              // strong_beat_url 是 Music 独有的 @SerializedName，实测存在于 classes52
              new String[]{"strong_beat_url", "music_name"}),
        USER("user",
              new String[]{"com.ss.android.ugc.aweme.profile.model.User"},
              new String[]{"avatar_larger", "sec_uid"}),
        COMMENT("comment",
                new String[]{"com.ss.android.ugc.aweme.comment.model.Comment"},
                new String[]{"comment_id", "reply_comment_total"}),
        COMMENT_IMAGE("comment_image",
                new String[]{"com.ss.android.ugc.aweme.comment.model.CommentImageStruct"},
                new String[]{"crop_url", "origin_url"});

        final String key;
        final String[] knownNames;
        final String[] signature;

        Model(String key, String[] knownNames, String[] signature) {
            this.key = key;
            this.knownNames = knownNames;
            this.signature = signature;
        }
    }

    private static final Map<Model, Class<?>> RESOLVED = new HashMap<>();
    private static ClassLoader loader;
    private static SharedPreferences prefs;

    private ClassFinder() {}

    /** Package load 阶段先提供宿主 ClassLoader；此时还没有 Context。 */
    public static synchronized void prepare(ClassLoader cl) {
        if (loader != cl) {
            loader = cl;
            RESOLVED.clear();
            prefs = null;
        }
    }

    /** 注入时调一次。ctx 用宿主 Context，缓存落在宿主私有目录。 */
    public static synchronized void init(Context ctx, ClassLoader cl, String hostVersion) {
        prepare(cl);
        try {
            prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String cached = prefs.getString(KEY_VERSION, null);
            if (!hostVersion.equals(cached)) {
                // 宿主升级了，上次找到的类名可能已失效
                RESOLVED.clear();
                prefs.edit().clear().putString(KEY_VERSION, hostVersion).apply();
                XposedBridge.log(TAG + ": host version changed to " + hostVersion + ", cache cleared");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": prefs unavailable, running without cache: " + t);
        }
    }

    /** 找类；找不到返回 null，调用方静默降级，不崩宿主。 */
    public static synchronized Class<?> find(Model m) {
        if (loader == null) {
            XposedBridge.log(TAG + ": classloader unavailable for " + m.key);
            return null;
        }
        Class<?> hit = RESOLVED.get(m);
        if (hit != null) return hit;

        String source = null;
        hit = fromCache(m);
        if (hit != null) source = "cache";
        if (hit == null) {
            hit = fromKnownNames(m);
            if (hit != null) source = "known";
        }
        if (hit == null) {
            hit = fromDexKit(m);
            if (hit != null) source = "dexkit";
        }

        if (hit != null) {
            RESOLVED.put(m, hit);
            remember(m, hit.getName());
            if (m == Model.AWEME) {
                Diag.awemeClass = hit.getName();
                Diag.awemeSource = source;
            }
        } else {
            XposedBridge.log(TAG + ": " + m.key + " not found by any strategy");
            if (m == Model.AWEME) Diag.error("finder", m.key + " 三级策略全部失败");
        }
        return hit;
    }

    private static Class<?> fromCache(Model m) {
        if (prefs == null) return null;
        String name = prefs.getString(m.key, null);
        return name == null ? null : load(name);
    }

    private static Class<?> fromKnownNames(Model m) {
        for (String name : m.knownNames) {
            Class<?> c = load(name);
            if (c != null) return c;
        }
        return null;
    }

    /**
     * DexKit 按特征串搜索。只在前两级都失败时走这里 —— 扫全部 dex 有秒级开销。
     * 结果由 find() 统一写缓存，下次冷启动直接命中第 1 级。
     */
    private static Class<?> fromDexKit(Model m) {
        DexKitBridge bridge = null;
        try {
            System.loadLibrary("dexkit");
            bridge = DexKitBridge.create(loader, true);
            if (bridge == null) return null;

            ClassDataList found = bridge.findClass(
                    FindClass.create().matcher(
                            ClassMatcher.create().usingStrings(m.signature)));
            if (found == null || found.isEmpty()) return null;

            // 特征串可能匹配到多个类（例如同名副本），取第一个能加载的
            for (ClassData cd : found) {
                Class<?> c = load(cd.getName());
                if (c != null) {
                    XposedBridge.log(TAG + ": dexkit resolved " + m.key + " = " + cd.getName());
                    return c;
                }
            }
            return null;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": dexkit failed for " + m.key + ": " + t);
            return null;
        } finally {
            if (bridge != null) {
                try { bridge.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static Class<?> load(String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void remember(Model m, String className) {
        if (prefs == null) return;
        try { prefs.edit().putString(m.key, className).apply(); } catch (Throwable ignored) {}
    }

    /** 诊断用：已解析出的类名，给状态页显示。 */
    public static synchronized Map<String, String> resolvedNames() {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<Model, Class<?>> e : RESOLVED.entrySet()) {
            out.put(e.getKey().key, e.getValue().getName());
        }
        return out;
    }
}
