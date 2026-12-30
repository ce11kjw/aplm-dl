package com.aplm123.dl2;

import android.app.Application;
import android.content.Context;

import com.aplm123.dl2.core.Ctx;
import com.aplm123.dl2.core.FeatureManager;
import com.aplm123.dl2.core.Hosts;
import com.aplm123.dl2.core.L;
import com.aplm123.dl2.core.LogBridge;
import com.aplm123.dl2.core.Store;
import com.aplm123.dl2.feature.AllowDownload;
import com.aplm123.dl2.feature.AyuTikTok;
import com.aplm123.dl2.feature.AwemeTracker;
import com.aplm123.dl2.feature.CommentImages;
import com.aplm123.dl2.feature.DownloadAddrFix;
import com.aplm123.dl2.feature.DownloadProgress;
import com.aplm123.dl2.feature.HostSaveRing;
import com.aplm123.dl2.feature.ExtraAssets;
import com.aplm123.dl2.feature.ImageWmSwap;
import com.aplm123.dl2.feature.LinkScrub;
import com.aplm123.dl2.feature.NetCapture;
import com.aplm123.dl2.feature.PhotosSpoof;
import com.aplm123.dl2.feature.PhotoViewer;
import com.aplm123.dl2.feature.Purify;
import com.aplm123.dl2.feature.SaveOverride;
import com.aplm123.dl2.feature.ShareExtras;
import com.aplm123.dl2.feature.SharePanel;
import com.aplm123.dl2.feature.SimRegion;
import com.aplm123.dl2.feature.VideoClean;
import com.aplm123.dl2.feature.WatermarkKiller;
import com.aplm123.dl2.feature.twitter.AyuX;
import com.aplm123.dl2.feature.twitter.TwDownload;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ★ v2 入口。
 *
 * 这里不做任何业务逻辑，只负责：
 *   ① 等 Application attach（拿到 Context）
 *   ② 初始化跨进程配置 Store
 *   ③ 按用户开关注册各个 Feature，交给 FeatureManager 逐个独立安装
 *
 * 任何一步失败都不影响宿主启动 —— 全部包在 try/catch 里。
 */
public final class MainHook implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    private static final String TAG = "main";

    /** 支持的宿主包名。 */
    private static final String[] HOSTS = {
            "com.zhiliaoapp.musically",   // 国际版
            "com.ss.android.ugc.trill",   // 备用包名
            "com.twitter.android",        // X
            "com.google.android.apps.photos",   // Google 相册（机型伪装）
    };

    @Override
    public void initZygote(StartupParam sp) {
        try {
            L.i(TAG, "zygote init, module=" + sp.modulePath);
        } catch (Throwable ignored) { }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        try {
            if (lp == null || !supported(lp.packageName)) return;
            boolean photos = Hosts.isPhotos(lp.packageName);
            boolean sub = lp.processName != null && !lp.processName.equals(lp.packageName);
            // 相册的备份/同步跑在子进程（:backup 等）里，伪装必须覆盖所有进程；
            // TikTok / X 仍只在主进程注入，避免子进程重复注册 Feature。
            if (sub && !photos) {
                L.i(TAG, "skip sub-process " + lp.processName);
                return;
            }
            L.i(TAG, "attaching to " + lp.packageName + (sub ? " (" + lp.processName + ")" : ""));
            if (photos) {
                // ★ 不等 Application.attach：相册可能在 Application 创建之前就读 Build /
                //   hasSystemFeature，越早装越稳。PhotosSpoof 不依赖 Context。
                try {
                    Store.init(null);
                    registerPhotosFeatures();
                    FeatureManager.installAll(lp.classLoader);
                } catch (Throwable t) {
                    L.e(TAG, "相册早期伪装安装失败", t);
                }
            }
            XposedHelpers.findAndHookMethod(Application.class, "attach",
                    Context.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                onAppReady((Context) p.args[0], lp.classLoader);
                            } catch (Throwable t) {
                                L.e(TAG, "onAppReady 失败", t);
                            }
                        }
                    });
        } catch (Throwable t) {
            L.e(TAG, "handleLoadPackage 失败", t);
        }
    }

    private static void onAppReady(Context ctx, ClassLoader cl) {
        Store.init(ctx);
        Ctx.set(ctx);
        // 日志通道：不需要任何权限，App 一问一答（见 core/LogBridge）
        try { LogBridge.installHost(ctx); } catch (Throwable t) { L.w(TAG, "日志通道没装上", t); }

        // ★ 按宿主族分流：X 进程只装 twitter/ 下的 Feature。
        //   否则下面这 18 个 TikTok Feature 会挨个 NOT_FOUND，日志全糊，
        //   还会去 hook 一堆 X 里根本不存在的 aweme 类。
        if (Hosts.isX(ctx.getPackageName())) {
            registerXFeatures(cl);
            FeatureManager.installAll(cl);
            L.i(TAG, "ready x " + ctx.getPackageName());
            return;
        }

        // ★ Google 相册族：伪装已在 handleLoadPackage 里提前装好（FeatureManager 有
        //   installed 幂等保护，这里不会再装一遍），这里只补 ready 日志。
        if (Hosts.isPhotos(ctx.getPackageName())) {
            L.i(TAG, "ready photos " + ctx.getPackageName());
            return;
        }

        ShareExtras.setContext(ctx);   // 分享面板下载音乐需要它
        try { DownloadProgress.install(cl); } catch (Throwable t) {
            L.w(TAG, "下载圆环没装上", t);
        }
        try { HostSaveRing.install(cl); } catch (Throwable t) {
            L.w(TAG, "原生保存圆环没装上", t);
        }

        // ── 地区伪装：必须最早，否则刷不出内容，其它功能没法测 ──
        if (Store.getBool(Store.K_SIM_REGION, true)) {
            FeatureManager.register(new SimRegion());
        }

        // ── 无水印主链路 ──
        FeatureManager.register(new DownloadAddrFix());   // 替换下载协议里的 URL 列表（已真机验证）
        FeatureManager.register(new WatermarkKiller());   // 水印服务观测/放行

        // ── 图集 ──
        if (Store.getBool(Store.K_ALBUM_CLEAN, true)) {
            FeatureManager.register(new ImageWmSwap());
        }

        // ── 作品上下文（下面几个都依赖它拿当前作品）──
        FeatureManager.register(new AwemeTracker());

        // ── 分享面板：存封面 / 存头像 ──
        if (Store.getBool(Store.K_SHARE_PANEL, true)) {
            FeatureManager.register(new SharePanel());
        }
        FeatureManager.register(new ExtraAssets());

        // ── 评论图（默认不注入，缓存到评论图才出现按钮）──
        FeatureManager.register(new CommentImages());
        FeatureManager.register(new PhotoViewer());

        // ── 净化 ──
        if (Store.getBool(Store.K_PURIFY, true)) {
            FeatureManager.register(new Purify());
        }

        // ── 强制显示原生「保存」按钮 ──
        if (Store.getBool(Store.K_SAVE_BUTTON, true)) {
            FeatureManager.register(new AllowDownload());
        }

        FeatureManager.register(new AyuTikTok());
        FeatureManager.register(new LinkScrub());

        // ── 旁路记录干净地址（只记录，不改逻辑）──
        try { NetCapture.install(cl); } catch (Throwable t) { L.e(TAG, "NetCapture 初始化失败", t); }

        // ── 写盘后覆盖（历史方案，默认可关；与主链路同时开易互相干扰）──
        if (Store.getBool(Store.K_SAVE_OVERRIDE, false)) {
            SaveOverride.setResolver(ctx.getContentResolver());
            FeatureManager.register(new SaveOverride());
        }

        // ── 改 getter 兜底（某些页面走 getDownloadAddr）──
        if (Store.getBool(Store.K_VIDEO_CLEAN, false)) {
            FeatureManager.register(new VideoClean());
        }

        FeatureManager.installAll(cl);
        L.i(TAG, "ready " + ctx.getPackageName());
    }

    /** X（Twitter）族：目前只有视频下载一条。 */
    private static void registerXFeatures(ClassLoader cl) {
        if (Store.getBool(Store.K_TW_DOWNLOAD, true)) {
            FeatureManager.register(new TwDownload());
        }
        FeatureManager.register(new AyuX());
        FeatureManager.register(new LinkScrub());
    }

    /** Google 相册族：只有 Pixel XL 机型伪装一条。 */
    private static void registerPhotosFeatures() {
        if (Store.getBool(Store.K_GP_SPOOF, true)) {
            FeatureManager.register(new PhotosSpoof());
        }
    }

    private static boolean supported(String pkg) {
        if (pkg == null) return false;
        for (String h : HOSTS) if (h.equals(pkg)) return true;
        return false;
    }
}
