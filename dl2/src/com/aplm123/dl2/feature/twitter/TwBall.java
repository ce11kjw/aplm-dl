package com.aplm123.dl2.feature.twitter;

import com.aplm123.dl2.feature.DownloadProgress;

/**
 * 旧的 X 悬浮球入口。下载通知已经并到 {@link DownloadProgress}，
 * 这里只转发，避免再贴第二颗球。
 */
public final class TwBall {

    private TwBall() {}

    public static void install(ClassLoader cl) { DownloadProgress.install(cl); }

    public static void begin(String name) { DownloadProgress.begin(name); }

    public static void update(long done, long total) { DownloadProgress.update(done, total); }

    public static void done(String msg) { DownloadProgress.done(msg); }

    public static void fail(String msg) { DownloadProgress.fail(msg); }
}
