package com.aplm123.dl.ui.dyyds.db;

/**
 * 1:1 对应 Dyyds WardDatabase 里的插眼实体。
 *
 * Dyyds 用 Room（WardDatabase / WardDatabase_Impl，字段被混淆成 ᛳᛶᛲᛷ 等），
 * 这里保留同一份数据形态，但用 SQLite 直写落盘 —— 不引 Room 注解处理器，
 * 模块 APK 不必打包 androidx.room，dex 体积和加载都更轻。
 *
 * 字段与 Dyyds 一致的部分：
 *   id         自增主键
 *   kind       插眼类型（video / author）
 *   targetId   目标 id（aid / uid）
 *   title      展示用标题（作品描述前几字 / 作者昵称）
 *   note       用户备注（对应 Dyyds「设置备注」）
 *   createdAt  创建时间戳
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

    public WardEntity(long id, String kind, String targetId,
                      String title, String note, long createdAt) {
        this.id = id;
        this.kind = kind;
        this.targetId = targetId;
        this.title = title;
        this.note = note;
        this.createdAt = createdAt;
    }

    public boolean isVideo()  { return KIND_VIDEO.equals(kind); }
    public boolean isAuthor() { return KIND_AUTHOR.equals(kind); }

    /** 列表展示文本：有备注优先显示备注，其次标题，最后 id。 */
    public String display() {
        if (note != null && !note.isEmpty()) return note;
        if (title != null && !title.isEmpty()) return title;
        return targetId;
    }
}
