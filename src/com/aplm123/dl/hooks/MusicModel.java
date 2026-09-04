package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;

/**
 * 抖音背景音乐。
 *
 * 类名由 Dyyds dex 静态分析确认：com.ss.android.ugc.aweme.music.model.Music，
 * 挂在 Aweme.music 上，地址仍是标准 UrlModel（url_list / urlList）。
 */
public final class MusicModel {
    private MusicModel() {}

    /** 音乐直链，取不到返回 null。 */
    public static String url(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        for (String[] names : new String[][]{
                {"playUrl", "play_url"},
                {"downloadUrl", "download_url"},
                {"strongBeatUrl", "strong_beat_url"}}) {
            String u = Urls.from(Refl.field(music, names));
            if (u != null) return u;
        }
        return null;
    }

    /** 音乐标题，用来命名文件。 */
    public static String title(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        return Refl.string(music, "title", "musicName", "music_name");
    }

    /** 音乐作者。 */
    public static String author(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        return Refl.string(music, "authorName", "author_name", "author");
    }
}
