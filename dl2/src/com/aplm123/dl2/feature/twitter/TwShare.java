package com.aplm123.dl2.feature.twitter;

import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.Store;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 把「保存视频」内置到 X 的分享面板。
 *
 * ===== 面板长什么样 =====
 * X 12.51.0 的分享面板是一个 Compose sheet，入口在
 *   com.x.ui.immersive.chrome.speedhold.p#c(List items, …)
 * items 是一组 com.x.urt.items.post.media.p 的实现：
 *   d = 复制链接（持 b5 媒体模型）
 *   g = 保存（持 b5）   ← 就是它
 *   c = 添加到离线视频 …
 * 面板按 item 的类型映射成一行行按钮，所以**不用改任何渲染代码**，
 * 只要往列表里塞一个 g 实例，就多出一行「保存视频」。
 *
 * ===== 点击后发生什么（4.3.5）=====
 * X 原生「保存」项点击会走原生离线保存分发，非 Premium 直接跳付费墙。
 * 所以 hook #c 时把第 4 参点击回调（kotlin Function1）包一层代理：
 *   点击到本模块插入的 g 实例 → g.a() 媒体模型 → TwDownload.downloadShareMedia()
 *   → 取 t3.e() variants → TwMedia.pickBest() → 本地下载（不进 X 保存链）。
 * 其它项（复制链接等）、照片或选不出 mp4 的项仍交回原回调；原生 g 不受影响。
 *
 * ===== 为什么用 WeakHashMap 缓存 =====
 * Compose 每次重组都会调 c()；如果每次都换一个新 list 实例，
 * 参数不稳定会导致无限重组。缓存「原 list → 新 list」后，
 * 同一份原列表永远拿到同一个新列表。
 */
public final class TwShare {

    private static final String TAG = "twshare";
    /** 分享面板入口：12.52 在 media.u#c，≤12.51 在 speedhold.p#c */
    private static final String[] CLS_SHEETS = {
            "com.x.urt.items.post.media.v",   // 12.53
            "com.x.urt.items.post.media.u",   // 12.52
            "com.x.ui.immersive.chrome.speedhold.p",
    };
    private static final String CLS_ITEM_P = "com.x.urt.items.post.media.p";
    private static final String CLS_ITEM_D = "com.x.urt.items.post.media.d";   // 复制链接
    private static final String CLS_ITEM_G = "com.x.urt.items.post.media.g";   // 保存
    private static final String CLS_ITEM_F = "com.x.urt.items.post.media.f";   // 保存 4K
    private static final String CLS_VIDEO = "com.x.models.x4";                 // 12.51 视频模型
    private static final String CLS_VIDEO_OLD = "com.x.models.y4";             // 12.50 视频模型

    private static final Map<Object, Object> CACHE =
            Collections.synchronizedMap(new WeakHashMap<Object, Object>());
    private static final AtomicBoolean logged = new AtomicBoolean();
    private static final AtomicBoolean logBuildFail = new AtomicBoolean();
    /** 宿主 ClassLoader：kotlinx 在宿主里，不能用模块自己的 loader 去 Class.forName。 */
    private static volatile ClassLoader hostCl;
    /** 分享面板 #c 首参的 immutable list 类型（12.51/12.52 都是 immutableList.a）。 */
    private static volatile Class<?> listType;
    /** 本模块插入的 g 项（按身份识别）；只有它们点击才走本地下载，原生项保持原样。 */
    private static final Set<Object> INSERTED =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<Object, Boolean>()));
    /** #c 第 4 个参数的点击回调类型（kotlin Function1）；把参数重包 → 点击先经过我们。 */
    private static volatile Class<?> clickType;
    /** 原回调 → 代理，避免 Compose 重组时反复新建 lambda 导致 UI 抖动。 */
    private static final Map<Object, Object> CLICK_WRAP =
            Collections.synchronizedMap(new WeakHashMap<Object, Object>());

    private TwShare() {}

    public static void install(ClassLoader cl) {
        hostCl = cl;
        try {
            Method target = null;
            String sheetName = null;
            for (String cn : CLS_SHEETS) {
                try {
                    Class<?> sheet = XposedHelpers.findClass(cn, cl);
                    for (Method m : sheet.getDeclaredMethods()) {
                        Class<?>[] pt = m.getParameterTypes();
                        if (!"c".equals(m.getName()) || pt.length < 6) continue;
                        if (!pt[0].getName().contains("immutableList")) continue;
                        target = m;
                        sheetName = cn;
                        break;
                    }
                    if (target != null) break;
                } catch (Throwable ignored) { }
            }
            if (target == null) {
                L.w(TAG, "分享面板入口没找到（media.u#c / speedhold.p#c 签名变了？）");
                return;
            }
            listType = target.getParameterTypes()[0];
            try {
                Class<?> ct = target.getParameterTypes()[3];
                if (ct != null && ct.isInterface() && ct.getName().contains("Function1")) clickType = ct;
            } catch (Throwable ignored) { }
            final String sheetForLog = sheetName;
            final boolean newLayout = "com.x.urt.items.post.media.v".equals(sheetName);
            final String saveCls = newLayout ? "com.x.urt.items.post.media.h" : CLS_ITEM_G;
            final String copyCls = newLayout ? "com.x.urt.items.post.media.e" : CLS_ITEM_D;
            final String baseCls = newLayout ? "com.x.models.d5" : "com.x.models.b5";
            XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (!Store.getBool(Store.K_TW_DOWNLOAD, true)) return;
                        // 点击回调也过一遍：插进去的「保存」项点击时直接本地下载，不进 X 的离线保存/付费墙。
                        if (clickType != null && p.args.length > 3 && p.args[3] != null
                                && clickType.isInstance(p.args[3])) {
                            Object clicked = wrapClick(p.args[3]);
                            if (clicked != null) p.args[3] = clicked;
                        }
                        Object raw = p.args[0];
                        if (!(raw instanceof List)) return;

                        Object cached = CACHE.get(raw);
                        if (cached != null) { p.args[0] = cached; return; }

                        List<Object> items = new ArrayList<Object>((List<?>) raw);
                        Object model = null;
                        boolean has = false;
                        for (Object it : items) {
                            if (it == null) continue;
                            String cn = it.getClass().getName();
                            if (saveCls.equals(cn) || (!newLayout && CLS_ITEM_F.equals(cn))) { has = true; break; }
                            if (copyCls.equals(cn) && model == null) {
                                try {
                                    Method a = it.getClass().getMethod("a");
                                    model = a.invoke(it);
                                } catch (Throwable ignored) { }
                            }
                        }
                        if (has || model == null) return;

                        // 视频 / 图片 / GIF 都插「保存」项：X 的 g 项自己会按模型类型
                        // 选文案（save_video / save_photo / save），这里只认 b5 基类。
                        Class<?> baseModel = XposedHelpers.findClass(baseCls, model.getClass().getClassLoader());
                        if (!baseModel.isInstance(model)) return;

                        Class<?> gCls = XposedHelpers.findClass(saveCls, model.getClass().getClassLoader());
                        Object g = XposedHelpers.newInstance(gCls, model);
                        INSERTED.add(g);

                        // 插在「复制链接」后面，位置和原生菜单一致
                        int pos = items.size();
                        for (int i = 0; i < items.size(); i++) {
                            Object it = items.get(i);
                            if (it != null && CLS_ITEM_D.equals(it.getClass().getName())) { pos = i + 1; break; }
                        }
                        items.add(pos, g);

                        Object newList = buildImmutable(items);
                        if (newList == null) return;
                        CACHE.put(raw, newList);
                        p.args[0] = newList;
                        if (logged.compareAndSet(false, true)) {
                            L.i(TAG, "分享面板已插入「保存视频」项（" + items.size() + " 项）");
                        }
                    } catch (Throwable t) {
                        L.w(TAG, "分享面板插入失败: " + t);
                    }
                }
            });
            L.i(TAG, "分享面板 hook 已装 " + sheetForLog + "#c" + (newLayout ? "（12.53 布局）" : ""));
        } catch (Throwable t) {
            L.w(TAG, "分享面板 hook 没装上: " + t);
        }
    }

    /**
     * kotlinx.collections.immutable 的「Collection → PersistentList」转换函数。
     *
     * 函数名每版 R8 重排：12.51 是 a.T(Iterable)->immutableList.a / O(Iterable)->d，
     * 12.52 变成了 a.V(Iterable)->immutableList.a（O 已是无关函数）。
     * 所以按签名找：静态、1 参、参数能接 List、返回值能赋给 #c 的首参类型。
     */
    private static Object buildImmutable(List<Object> items) {
        try {
            Class<?> ext = Class.forName("kotlinx.collections.immutable.a", false, hostCl);
            Class<?> need = listType;
            Method best = null;
            int bestScore = -1;
            for (Method m : ext.getMethods()) {
                if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length != 1) continue;
                if (!pt[0].isAssignableFrom(java.util.List.class)) continue;   // 能接 List
                Class<?> rt = m.getReturnType();
                if (rt == void.class || rt.isPrimitive()) continue;
                if (need != null && !need.isAssignableFrom(rt)) continue;      // 能赋给 #c 首参
                int score = 0;
                if (need != null && rt == need) score += 4;
                if (pt[0] == java.util.Collection.class) score += 3;
                else if (pt[0] == java.lang.Iterable.class) score += 2;
                else if (pt[0] == java.lang.Object.class) score += 1;
                if ("O".equals(m.getName()) || "V".equals(m.getName()) || "T".equals(m.getName())) score += 1;
                if (score > bestScore) { bestScore = score; best = m; }
            }
            if (best == null) {
                if (logBuildFail.compareAndSet(false, true)) {
                    L.w(TAG, "immutable 列表转换函数没找到（listType=" + need + "）");
                }
                return null;
            }
            best.setAccessible(true);
            return best.invoke(null, items);
        } catch (Throwable t) {
            if (logBuildFail.compareAndSet(false, true)) {
                L.w(TAG, "immutable 列表转换失败: " + t);
            }
            return null;
        }
    }
    /**
     * 包装点击回调：点击到本模块插入的 g 项时，取它的媒体模型走 TwDownload 自己的
     * 下载链；其它项（复制链接等）以及原生项原样回调。
     */
    private static Object wrapClick(final Object original) {
        try {
            Object cached = CLICK_WRAP.get(original);
            if (cached != null) return cached;
            if (Proxy.isProxyClass(original.getClass())) return null;
            final Class<?> iface = clickType;
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader(), new Class<?>[]{iface},
                    new InvocationHandler() {
                        @Override public Object invoke(Object self, Method method, Object[] args) throws Throwable {
                            if (method.getDeclaringClass() == Object.class) {
                                if ("equals".equals(method.getName())) return self == args[0];
                                if ("hashCode".equals(method.getName())) return System.identityHashCode(self);
                                if ("toString".equals(method.getName())) return "TwShareClick";
                            }
                            if ("invoke".equals(method.getName()) && args != null && args.length == 1) {
                                Object it = args[0];
                                if (it != null && INSERTED.contains(it)) {
                                    Object media = itemMedia(it);
                                    if (media != null && TwDownload.downloadShareMedia(media)) {
                                        return unitInstance();
                                    }
                                }
                            }
                            try {
                                return method.invoke(original, args);
                            } catch (java.lang.reflect.InvocationTargetException ite) {
                                throw ite.getCause() != null ? ite.getCause() : ite;
                            }
                        }
                    });
            CLICK_WRAP.put(original, proxy);
            return proxy;
        } catch (Throwable t) {
            if (logBuildFail.compareAndSet(false, true)) L.w(TAG, "点击回调包装失败: " + t);
            return null;
        }
    }

    /** g 项里的媒体模型：g.a()（字段名/方法名按 12.5x 反编译固定）。 */
    private static Object itemMedia(Object it) {
        try {
            Method a = it.getClass().getMethod("a");
            a.setAccessible(true);
            return a.invoke(it);
        } catch (Throwable ignored) { }
        try {
            Field f = it.getClass().getDeclaredField("a");
            f.setAccessible(true);
            return f.get(it);
        } catch (Throwable ignored) { }
        return null;
    }

    /** kotlin.Unit 单例（可能被 R8 改名，按「静态且类型是自身字段值」找）。 */
    private static Object unitInstance() {
        try {
            Class<?> u = Class.forName("kotlin.Unit", false, hostCl);
            for (Field f : u.getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                Object v = f.get(null);
                if (v != null && u.isInstance(v)) return v;
            }
        } catch (Throwable ignored) { }
        return null;
    }
}
