package com.aplm123.dl.ui.dyyds.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/**
 * 1:1 对应 Dyyds 的 WardDatabase（插眼库）。
 *
 * Dyyds 侧是 Room：WardDatabase（抽象）+ WardDatabase_Impl（生成实现），
 * 单例静态字段 + LinkedHashMap 记录 DAO + ThreadLocal 事务、Executor 写入。
 * 这里保留同一份数据形态与访问契约，底层换成 SQLiteOpenHelper：
 *   - 不引 androidx.room 与注解处理器，dex 不必打包 Room 运行时
 *   - 单例、同名操作（插入/删除/查询/计数/备注）与 Dyyds 一致
 *
 * 表 ward 与 Dyyds 实体字段一一对应，见 WardEntity。
 * UNIQUE(kind, target_id) 保证同一目标只有一条，重复插眼即覆盖。
 */
public final class WardDatabase extends SQLiteOpenHelper {
    private static final String DB = "aplm_ward.db";
    private static final int VERSION = 1;
    private static final String T = "ward";

    private static volatile WardDatabase instance;

    private WardDatabase(Context c) { super(c.getApplicationContext(), DB, null, VERSION); }

    /** 单例，对应 Dyyds WardDatabase 的静态实例字段。 */
    public static WardDatabase of(Context c) {
        WardDatabase d = instance;
        if (d == null) {
            synchronized (WardDatabase.class) {
                d = instance;
                if (d == null) { d = new WardDatabase(c); instance = d; }
            }
        }
        return d;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + T + " ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "kind TEXT NOT NULL,"
                + "target_id TEXT NOT NULL,"
                + "title TEXT,"
                + "note TEXT,"
                + "created_at INTEGER NOT NULL,"
                + "UNIQUE(kind, target_id))");
        db.execSQL("CREATE INDEX idx_ward_kind ON " + T + "(kind)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        // v1 首版，暂无迁移
    }

    /** 插眼：同 kind+targetId 已存在时覆盖（对应 Dyyds 的 REPLACE 语义）。 */
    public boolean insert(String kind, String targetId, String title, String note) {
        if (kind == null || targetId == null || targetId.isEmpty()) return false;
        ContentValues v = new ContentValues();
        v.put("kind", kind);
        v.put("target_id", targetId);
        v.put("title", title);
        v.put("note", note);
        v.put("created_at", System.currentTimeMillis());
        try {
            return getWritableDatabase()
                    .insertWithOnConflict(T, null, v, SQLiteDatabase.CONFLICT_REPLACE) >= 0;
        } catch (Throwable t) { return false; }
    }

    public boolean delete(String kind, String targetId) {
        if (kind == null || targetId == null) return false;
        try {
            return getWritableDatabase()
                    .delete(T, "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
        } catch (Throwable t) { return false; }
    }

    public boolean exists(String kind, String targetId) {
        if (kind == null || targetId == null) return false;
        Cursor c = null;
        try {
            c = getReadableDatabase().query(T, new String[]{"_id"},
                    "kind=? AND target_id=?", new String[]{kind, targetId},
                    null, null, null, "1");
            return c.moveToFirst();
        } catch (Throwable t) { return false; }
        finally { if (c != null) c.close(); }
    }

    /** 只改备注，对应 Dyyds「设置备注」。目标不存在时返回 false。 */
    public boolean updateNote(String kind, String targetId, String note) {
        if (kind == null || targetId == null) return false;
        ContentValues v = new ContentValues();
        v.put("note", note);
        try {
            return getWritableDatabase()
                    .update(T, v, "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
        } catch (Throwable t) { return false; }
    }

    public String noteOf(String kind, String targetId) {
        if (kind == null || targetId == null) return null;
        Cursor c = null;
        try {
            c = getReadableDatabase().query(T, new String[]{"note"},
                    "kind=? AND target_id=?", new String[]{kind, targetId},
                    null, null, null, "1");
            return c.moveToFirst() ? c.getString(0) : null;
        } catch (Throwable t) { return null; }
        finally { if (c != null) c.close(); }
    }

    /** 全部插眼，按时间倒序。 */
    public List<WardEntity> query() { return query(null); }

    /** 按类型查；kind 为 null 时查全部。 */
    public List<WardEntity> query(String kind) {
        List<WardEntity> out = new ArrayList<>();
        Cursor c = null;
        try {
            String where = kind == null ? null : "kind=?";
            String[] args = kind == null ? null : new String[]{kind};
            c = getReadableDatabase().query(T,
                    new String[]{"_id", "kind", "target_id", "title", "note", "created_at"},
                    where, args, null, null, "created_at DESC", "500");
            while (c.moveToNext()) {
                out.add(new WardEntity(c.getLong(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getString(4), c.getLong(5)));
            }
        } catch (Throwable ignored) {
        } finally { if (c != null) c.close(); }
        return out;
    }

    public int count() { return count(null); }

    public int count(String kind) {
        Cursor c = null;
        try {
            if (kind == null) {
                c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + T, null);
            } else {
                c = getReadableDatabase().rawQuery(
                        "SELECT COUNT(*) FROM " + T + " WHERE kind=?", new String[]{kind});
            }
            return c.moveToFirst() ? c.getInt(0) : 0;
        } catch (Throwable t) { return 0; }
        finally { if (c != null) c.close(); }
    }

    /** 插眼列表文本，给宿主内弹窗用。 */
    public String listText() {
        List<WardEntity> rows = query();
        if (rows.isEmpty()) return "还没有插眼记录";
        StringBuilder b = new StringBuilder();
        for (WardEntity e : rows) {
            b.append(e.isVideo() ? "[视频] " : "[作者] ").append(e.display()).append('\n');
        }
        return b.toString().trim();
    }
}
