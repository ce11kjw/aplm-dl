package com.aplm123.dl.store;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/**
 * 插眼记录持久化。
 *
 * Dyyds 用 Room（WardDatabase）；这里用 SQLiteOpenHelper —— 同样落盘，
 * 但不引入 Room 依赖和注解处理器，模块 APK 不必打包 androidx。
 * ponytail: 单表够用；要做标签/分组再加表并升 VERSION。
 */
public final class Picks extends SQLiteOpenHelper {
    private static final String DB = "aplm_picks.db";
    private static final int VERSION = 1;
    private static final String T = "picks";

    public static final String KIND_VIDEO = "video";
    public static final String KIND_AUTHOR = "author";

    public static final class Row {
        public final long id;
        public final String kind;
        public final String targetId;
        public final String title;
        public final String note;
        public final long createdAt;
        Row(long id, String kind, String targetId, String title, String note, long createdAt) {
            this.id = id; this.kind = kind; this.targetId = targetId;
            this.title = title; this.note = note; this.createdAt = createdAt;
        }
    }

    private static volatile Picks instance;

    private Picks(Context c) { super(c.getApplicationContext(), DB, null, VERSION); }

    public static Picks of(Context c) {
        Picks p = instance;
        if (p == null) {
            synchronized (Picks.class) {
                p = instance;
                if (p == null) { p = new Picks(c); instance = p; }
            }
        }
        return p;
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
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        // v1 首版，暂无迁移
    }

    public boolean add(String kind, String targetId, String title, String note) {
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

    public boolean remove(String kind, String targetId) {
        if (kind == null || targetId == null) return false;
        try {
            return getWritableDatabase()
                    .delete(T, "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
        } catch (Throwable t) { return false; }
    }

    public boolean has(String kind, String targetId) {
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

    public List<Row> list() {
        List<Row> out = new ArrayList<>();
        Cursor c = null;
        try {
            c = getReadableDatabase().query(T,
                    new String[]{"_id", "kind", "target_id", "title", "note", "created_at"},
                    null, null, null, null, "created_at DESC", "500");
            while (c.moveToNext()) {
                out.add(new Row(c.getLong(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getString(4), c.getLong(5)));
            }
        } catch (Throwable ignored) {
        } finally { if (c != null) c.close(); }
        return out;
    }

    public int count() {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + T, null);
            return c.moveToFirst() ? c.getInt(0) : 0;
        } catch (Throwable t) { return 0; }
        finally { if (c != null) c.close(); }
    }
}
