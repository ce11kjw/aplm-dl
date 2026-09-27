package com.aplm123.dl.store;

/**
 * 1:1 对应 参考实现 WardDatabase 里的插眼实体。
 *
 * 参考实现 用 Room（WardDatabase / WardDatabase_Impl，字段被混淆成 ᛳᛶᛲᛷ 等），
 * 这里保留同一份数据形态，但用 SQLite 直写落盘 —— 不引 Room 注解处理器，
 * 模块 APK 不必打包 androidx.room，dex 体积和加载都更轻。
 *
 * 字段与 参考实现 一致的部分：
 *   id         自增主键
 *   kind       插眼类型（video / author）
 *   targetId   目标 id（aid / uid）
 *   title      展示用标题（作品描述前几字 / 作者昵称）
 *   note       用户备注（对应 参考实现「设置备注」）
 *   createdAt  创建时间戳
 *
 * ★ v1.60b 新增两列：
 *   avatar     作者头像 URL（列表显示头像用）
 *   nick       作者昵称（统计页按用户聚合用）
 *
 * 为什么必须拆出 nick：v1 把"作者昵称"塞进了 title，
 * 与"作品描述"混用同一个字段 —— 于是统计页无法区分"这是作者"还是"这是作品"，
 * 列表也没法稳定显示"某个作者下有几条"。拆开后语义才明确。
 * 老记录这两列为 NULL，UI 侧退回占位图与合理降级。
 */
public final class WardEntity {
    public static final String KIND_VIDEO  = "video";
    public static final String KIND_AUTHOR = "author";

    public final long id;
    public final String kind;
    public final String targetId;
    public final String title;
    public final String note;
    public final long createdAt;
    /** 作者头像 URL；老记录为 null。 */
    public final String avatar;
    /** 作者昵称；老记录为 null。 */
    public final String nick;

    public WardEntity(long id, String kind, String targetId,
                      String title, String note, long createdAt) {
        this(id, kind, targetId, title, note, createdAt, null, null);
    }

    public WardEntity(long id, String kind, String targetId,
                      String title, String note, long createdAt,
                      String avatar, String nick) {
        this.id = id;
        this.kind = kind;
        this.targetId = targetId;
        this.title = title;
        this.note = note;
        this.createdAt = createdAt;
        this.avatar = avatar;
        this.nick = nick;
    }

    public boolean isVideo()  { return KIND_VIDEO.equals(kind); }
    public boolean isAuthor() { return KIND_AUTHOR.equals(kind); }

    /** 列表展示文本：有备注优先显示备注，其次标题，最后 id。 */
    public String display() {
        if (note != null && !note.isEmpty()) return note;
        if (title != null && !title.isEmpty()) return title;
        return targetId;
    }

    /**
     * ★ v1.60b：统计页按用户聚合时的"用户键"。
     *
     * 优先 nick（人能看懂），退回 targetId（作者 uid / 作品 id）。
     * 这样即使老记录没有昵称，也能聚成一类，不会全挤在"未知"里。
     */
    public String userKey() {
        if (nick != null && !nick.isEmpty()) return nick;
        return targetId == null ? "未知" : targetId;
    }
}
