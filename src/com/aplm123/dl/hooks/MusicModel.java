package com.aplm123.dl.hooks;

import com.aplm123.dl.util.Refl;

/**
 * 背景音乐。类 com.ss.android.ugc.aweme.music.model.Music，挂在 Aweme.music 上。
 *
 * 字段名经 dexdump 实测（抖音 40.2.0，classes52.dex）：
 *   playUrl        UrlModel   音乐直链
 *   strongBeatUrl  UrlModel   另一路，playUrl 缺失时可用
 *   audioTrack     UrlModel   再兜底一路
 *   musicName      String     标题（不叫 title！）
 *   authorName     String     音乐作者
 *
 * 注意：Music 里**没有** downloadUrl 字段，之前的候选链写错了。
 * 命名规律：Java 字段是 camelCase，@SerializedName 是 snake_case，
 * 反射读的是字段名，所以 camelCase 必须排在前面。
 */
public final class MusicModel {
    private MusicModel() {}

    /** 音乐直链，取不到返回 null。 */
    public static String url(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        for (String[] names : new String[][]{
                {"playUrl", "play_url"},
                {"strongBeatUrl", "strong_beat_url"},
                {"audioTrack", "audio_track"}}) {
            String u = Urls.from(Refl.field(music, names));
            if (u != null) return u;
        }
        return null;
    }

    /** 音乐标题，用来命名文件。实测字段是 musicName。 */
    public static String title(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        return Refl.string(music, "musicName", "music_name", "title");
    }

    /** 音乐作者。 */
    public static String author(Object aweme) {
        Object music = Refl.field(aweme, "music");
        if (music == null) return null;
        return Refl.string(music, "authorName", "author_name");
    }
}
