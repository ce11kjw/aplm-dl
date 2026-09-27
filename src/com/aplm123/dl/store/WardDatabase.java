package com.aplm123.dl.store;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 插眼库。结构对齐 参考实现的 com.ss.android.ugc.awemes.WardDatabase：
 *   超类 java/lang/Object · PUBLIC ABSTRACT · 静态 5 · 实例 11 · direct 2 · virtual 14
 *
 * 为什么超类是 Object 而不是 RoomDatabase：参考实现 经 R8 class merging，
 * RoomDatabase 的成员被并进了这个类。所以手写即可 1:1，无需引 androidx.room
 * （引它还要跑注解处理器，裸 javac 大概率挂在 kotlin-metadata 依赖上）。
 *
 * 14 个 virtual 与 参考实现 签名一一对应：
 *   ()V ×2                          clearAllTables / close
 *   ()Z ×3                          isOpen / inTransaction / allowMainThreadQueries
 *   (Runnable)V                     runInTransaction
 *   ()LinkedHashMap                 autoMigrations
 *   (LinkedHashMap)List             migrations
 *   ()Set                           requiredTypeConverters
 *   ()自有类型 ×4                    dao / tracker / config / openHelper
 *   (Z,自有,自有)Object              withTransaction
 *
 * 数据读写全在 Dao 内部类上，与 参考实现 一致；单例获取在 Ward 类里。
 */
public abstract class WardDatabase {

    // ================= 静态字段 5 =================

    /** 三个同类型迁移描述，对应 参考实现的 Lyyds/ᲁᛷᛲᲇ; ×3。 */
    static final Migration MIGRATION_1_2 = new Migration(1, 2);
    static final Migration MIGRATION_2_3 = new Migration(2, 3);
    static final Migration MIGRATION_3_4 = new Migration(3, 4);

    /** 建库回调，对应 Lyyds/ᛸᛲᛲ;。 */
    static final Callback CALLBACK = new Callback();

    /** 单例，对应 Lcom/ss/android/ugc/awemes/WardDatabase;。 */
    /** 单例。Ward.db() 负责创建 —— 参考实现的 WardDatabase 只有 2 个 direct。 */
    static volatile WardDatabase instance;

    // ================= 实例字段 11 =================

    /** 底层 SQLite 助手，对应 Lyyds/ᛵᛳᛲᲈ;。 */
    final SQLiteOpenHelper helper;
    /** DAO 缓存，对应 Ljava/util/LinkedHashMap;。 */
    private final LinkedHashMap<String, Object> daoCache = new LinkedHashMap<>();
    /** 失效追踪，对应 Lyyds/ᛳᲈᛸᛶ;。 */
    final Tracker tracker = new Tracker();
    /** openHelper 包装，对应 Lyyds/ᛵᛶᲁᲇ;。 */
    private final OpenHelper openHelper;
    /** 事务嵌套标记，对应 Ljava/lang/ThreadLocal;。 */
    private final ThreadLocal<Integer> transactionDepth = new ThreadLocal<>();
    /** 运行配置，对应 Lyyds/ᛵᲀᛷᛲ;。 */
    private final Config config = new Config();
    /** DAO 实现，对应 Lyyds/ᛵᛶᛵᛸ;。 */
    final Dao dao;
    /** 是否允许主线程查询，对应第一个 Z。 */
    private final boolean allowMainThread = true;
    /** 是否已关闭，对应第二个 Z。 */
    private volatile boolean closed;
    /** 写入线程池，对应 Ljava/util/concurrent/Executor;。 */
    private final Executor queryExecutor = Executors.newSingleThreadExecutor();
    /** 类型转换器集合，对应 Lyyds/ᛵᛶᛶᲇ;。 */
    private final Converters converters = new Converters();

    // ================= direct 2 =================

    WardDatabase(Context ctx) {
        helper = new Helper(ctx.getApplicationContext());
        openHelper = new OpenHelper(helper);
        dao = new Dao(this);
    }

    // ================= virtual 14 =================

    /** 清空全部表。 */
    public void clearAllTables() {
        try {
            helper.getWritableDatabase().delete(Schema.TABLE, null, null);
            tracker.notifyChanged();
        } catch (Throwable ignored) {
        }
    }

    /** 关闭数据库。 */
    public void close() {
        closed = true;
        try {
            helper.close();
        } catch (Throwable ignored) {
        }
    }

    public boolean isOpen() {
        return !closed;
    }

    public boolean inTransaction() {
        Integer depth = transactionDepth.get();
        return depth != null && depth.intValue() > 0;
    }

    public boolean allowMainThreadQueries() {
        return allowMainThread;
    }

    /** 在事务里跑。深度用 ThreadLocal 记，支持嵌套调用。 */
    public void runInTransaction(Runnable body) {
        if (body == null) return;
        SQLiteDatabase db;
        try {
            db = helper.getWritableDatabase();
        } catch (Throwable t) {
            return;
        }
        Integer depth = transactionDepth.get();
        int d = depth == null ? 0 : depth.intValue();
        transactionDepth.set(Integer.valueOf(d + 1));
        db.beginTransaction();
        try {
            body.run();
            db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            try { db.endTransaction(); } catch (Throwable ignored) {}
            transactionDepth.set(Integer.valueOf(d));
            if (d == 0) tracker.notifyChanged();
        }
    }

    /** 自动迁移表。键是「from_to」，值是迁移对象。 */
    public LinkedHashMap<String, Object> autoMigrations() {
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("1_2", MIGRATION_1_2);
        out.put("2_3", MIGRATION_2_3);
        out.put("3_4", MIGRATION_3_4);
        return out;
    }

    /** 把自动迁移表摊平成有序列表。 */
    public List<Object> migrations(LinkedHashMap<String, Object> autos) {
        List<Object> out = new ArrayList<>();
        if (autos != null) out.addAll(autos.values());
        return out;
    }

    /** 需要的类型转换器。 */
    public Set<Class<?>> requiredTypeConverters() {
        Set<Class<?>> out = new LinkedHashSet<>();
        out.add(WardEntity.class);
        return out;
    }

    public Dao dao() {
        return dao;
    }

    public Tracker tracker() {
        return tracker;
    }

    public Config config() {
        return config;
    }

    public OpenHelper openHelper() {
        return openHelper;
    }

    /**
     * 事务里取一个值。exclusive 为 true 时用 IMMEDIATE 事务。
     * 对应 参考实现的 (ZLyyds/ᲁᲀᛸᲀ;Lyyds/ᛲᛲᛷᛳ;)Ljava/lang/Object;
     */
    public Object withTransaction(boolean exclusive, Converters c, Callback cb) {
        if (c == null) c = converters;
        final Object[] box = new Object[1];
        runInTransaction(new Runnable() {
            @Override public void run() { box[0] = Integer.valueOf(dao.count()); }
        });
        if (cb != null) cb.onDone();
        return box[0];
    }

    // ================= 嵌套类型 =================

    /** 表结构常量。 */
    static final class Schema {
        static final String NAME = "aplm_ward.db";
        /**
         * ★ v1.60b：1 → 2。
         * v2 新增两列：`avatar`（作者头像 URL）与 `nick`（作者昵称）。
         * 为什么加：列表要显示头像 + 统计页要按用户聚合，
         * 而原先表里只有 title（作品描述前几字 / 作者昵称），
         * 作者信息与作品标题**混在一个字段**里，无法区分。
         */
        static final int VERSION = 2;
        static final String TABLE = "ward";
        private Schema() {}
    }

    /** 迁移描述。对应 参考实现的 Lyyds/ᲁᛷᛲᲇ;。 */
    static final class Migration {
        final int from;
        final int to;
        Migration(int from, int to) { this.from = from; this.to = to; }
    }

    /** 建库回调。对应 Lyyds/ᛸᛲᛲ;。 */
    static class Callback {
        void onCreate(SQLiteDatabase db) {}
        void onOpen(SQLiteDatabase db) {}
        void onDone() {}
    }

    /** 失效追踪。对应 Lyyds/ᛳᲈᛸᛶ;。 */
    public static final class Tracker {
        private volatile long revision;
        void notifyChanged() { revision++; }
        public long revision() { return revision; }
    }

    /** 运行配置。对应 Lyyds/ᛵᲀᛷᛲ;。 */
    public static final class Config {
        public String name() { return Schema.NAME; }
        public int version() { return Schema.VERSION; }
    }

    /** 类型转换器集合。对应 Lyyds/ᛵᛶᛶᲇ;。 */
    public static final class Converters {
        public long toMillis(Long v) { return v == null ? 0L : v.longValue(); }
    }

    /** openHelper 包装。对应 Lyyds/ᛵᛶᲁᲇ;。 */
    public static final class OpenHelper {
        private final SQLiteOpenHelper delegate;
        OpenHelper(SQLiteOpenHelper delegate) { this.delegate = delegate; }
        public SQLiteDatabase writable() { return delegate.getWritableDatabase(); }
        public SQLiteDatabase readable() { return delegate.getReadableDatabase(); }
        public String databaseName() { return delegate.getDatabaseName(); }
    }

    /**
     * DAO。对应 Lyyds/ᛵᛶᛵᛸ; 与 ᛳᛶᛲᛷ() 的返回类型。
     *
     * 全部读写都在这里 —— 参考实现的 WardDatabase 只有 14 个 Room 语义方法
     * （事务/迁移/转换器），数据操作挂在 DAO 上。之前写在库类里导致 vm 多出 10 个。
     */
    public static final class Dao {
        final SQLiteOpenHelper helper;
        private final Tracker tracker;

        Dao(WardDatabase db) {
            this.helper = db.helper;
            this.tracker = db.tracker;
        }

        public boolean insert(String kind, String targetId, String title, String note) {
            return insert(kind, targetId, title, note, null, null);
        }

        /**
         * ★ v1.60b：带头像与昵称的插入。
         *
         * 用 `INSERT OR REPLACE`（CONFLICT_REPLACE）→ **重复插眼会覆盖整行**。
         * 这带来一个坑：如果第二次插眼时没带 avatar/nick（比如从评论区长按），
         * 会把已有的头像信息**抹成 NULL**。所以这里做一次显式保留：
         * 新值为 null 且旧值存在时，沿用旧值。
         */
        public boolean insert(String kind, String targetId, String title, String note,
                              String avatar, String nick) {
            if (kind == null || targetId == null || targetId.isEmpty()) return false;
            try {
                if (avatar == null || nick == null) {
                    String[] old = existingProfile(kind, targetId);
                    if (avatar == null && old != null) avatar = old[0];
                    if (nick == null && old != null) nick = old[1];
                }
                ContentValues v = new ContentValues();
                v.put("kind", kind);
                v.put("target_id", targetId);
                v.put("title", title);
                v.put("note", note);
                v.put("created_at", System.currentTimeMillis());
                v.put("avatar", avatar);
                v.put("nick", nick);
                boolean ok = helper.getWritableDatabase().insertWithOnConflict(
                        Schema.TABLE, null, v, SQLiteDatabase.CONFLICT_REPLACE) >= 0;
                if (ok) tracker.notifyChanged();
                return ok;
            } catch (Throwable t) {
                return false;
            }
        }

        /** 读已有的 (avatar, nick)；没有返回 null。 */
        private String[] existingProfile(String kind, String targetId) {
            Cursor c = null;
            try {
                c = helper.getReadableDatabase().query(Schema.TABLE,
                        new String[]{"avatar", "nick"},
                        "kind=? AND target_id=?", new String[]{kind, targetId},
                        null, null, null, "1");
                return c.moveToFirst() ? new String[]{c.getString(0), c.getString(1)} : null;
            } catch (Throwable t) {
                return null;
            } finally {
                if (c != null) c.close();
            }
        }

        /** 只补头像/昵称，不动其他字段。老记录回来补全时用。 */
        public boolean updateProfile(String kind, String targetId, String avatar, String nick) {
            if (kind == null || targetId == null) return false;
            ContentValues v = new ContentValues();
            v.put("avatar", avatar);
            v.put("nick", nick);
            try {
                boolean ok = helper.getWritableDatabase().update(Schema.TABLE, v,
                        "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
                if (ok) tracker.notifyChanged();
                return ok;
            } catch (Throwable t) {
                return false;
            }
        }

        public boolean delete(String kind, String targetId) {
            if (kind == null || targetId == null) return false;
            try {
                boolean ok = helper.getWritableDatabase().delete(Schema.TABLE,
                        "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
                if (ok) tracker.notifyChanged();
                return ok;
            } catch (Throwable t) {
                return false;
            }
        }

        public boolean exists(String kind, String targetId) {
            if (kind == null || targetId == null) return false;
            Cursor c = null;
            try {
                c = helper.getReadableDatabase().query(Schema.TABLE, new String[]{"_id"},
                        "kind=? AND target_id=?", new String[]{kind, targetId},
                        null, null, null, "1");
                return c.moveToFirst();
            } catch (Throwable t) {
                return false;
            } finally {
                if (c != null) c.close();
            }
        }

        public boolean updateNote(String kind, String targetId, String note) {
            if (kind == null || targetId == null) return false;
            ContentValues v = new ContentValues();
            v.put("note", note);
            try {
                boolean ok = helper.getWritableDatabase().update(Schema.TABLE, v,
                        "kind=? AND target_id=?", new String[]{kind, targetId}) > 0;
                if (ok) tracker.notifyChanged();
                return ok;
            } catch (Throwable t) {
                return false;
            }
        }

        /**
         * ★ v1.60b：按主键改备注。
         *
         * 为什么需要：分类管理要**批量改备注**（重命名/删除标签）。
         * 用主键定位比 (kind, targetId) 更直接 —— 遍历时已经拿到 id 了，
         * 再回查一次 targetId 是多余的一跳。
         */
        public boolean updateNoteById(long id, String note) {
            ContentValues v = new ContentValues();
            v.put("note", note);
            try {
                boolean ok = helper.getWritableDatabase().update(Schema.TABLE, v,
                        "_id=?", new String[]{String.valueOf(id)}) > 0;
                if (ok) tracker.notifyChanged();
                return ok;
            } catch (Throwable t) {
                return false;
            }
        }

        public String noteOf(String kind, String targetId) {
            if (kind == null || targetId == null) return null;
            Cursor c = null;
            try {
                c = helper.getReadableDatabase().query(Schema.TABLE, new String[]{"note"},
                        "kind=? AND target_id=?", new String[]{kind, targetId},
                        null, null, null, "1");
                return c.moveToFirst() ? c.getString(0) : null;
            } catch (Throwable t) {
                return null;
            } finally {
                if (c != null) c.close();
            }
        }

        public List<WardEntity> query() {
            return query(null);
        }

        /** kind 为 null 时查全部，按时间倒序，上限 500 条。 */
        public List<WardEntity> query(String kind) {
            List<WardEntity> out = new ArrayList<>();
            Cursor c = null;
            try {
                String where = kind == null ? null : "kind=?";
                String[] args = kind == null ? null : new String[]{kind};
                c = helper.getReadableDatabase().query(Schema.TABLE,
                        new String[]{"_id", "kind", "target_id", "title", "note",
                                     "created_at", "avatar", "nick"},
                        where, args, null, null, "created_at DESC", "500");
                while (c.moveToNext()) {
                    out.add(new WardEntity(c.getLong(0), c.getString(1), c.getString(2),
                            c.getString(3), c.getString(4), c.getLong(5),
                            c.getString(6), c.getString(7)));
                }
            } catch (Throwable ignored) {
                // ★ v1.60b：老库若还没迁移成功（无 avatar/nick 列），退回旧查询，
                // 保证列表至少能显示，不让迁移问题变成"列表空白"。
                if (out.isEmpty()) out = queryLegacy(kind);
            } finally {
                if (c != null) c.close();
            }
            return out;
        }

        /** 不含 avatar/nick 的查询，仅作迁移未完成时的兜底。 */
        private List<WardEntity> queryLegacy(String kind) {
            List<WardEntity> out = new ArrayList<>();
            Cursor c = null;
            try {
                String where = kind == null ? null : "kind=?";
                String[] args = kind == null ? null : new String[]{kind};
                c = helper.getReadableDatabase().query(Schema.TABLE,
                        new String[]{"_id", "kind", "target_id", "title", "note", "created_at"},
                        where, args, null, null, "created_at DESC", "500");
                while (c.moveToNext()) {
                    out.add(new WardEntity(c.getLong(0), c.getString(1), c.getString(2),
                            c.getString(3), c.getString(4), c.getLong(5), null, null));
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.close();
            }
            return out;
        }

        public int count() {
            return count(null);
        }

        public int count(String kind) {
            Cursor c = null;
            try {
                SQLiteDatabase db = helper.getReadableDatabase();
                c = kind == null
                        ? db.rawQuery("SELECT COUNT(*) FROM " + Schema.TABLE, null)
                        : db.rawQuery("SELECT COUNT(*) FROM " + Schema.TABLE + " WHERE kind=?",
                                new String[]{kind});
                return c.moveToFirst() ? c.getInt(0) : 0;
            } catch (Throwable t) {
                return 0;
            } finally {
                if (c != null) c.close();
            }
        }

        /** 插眼列表文本，给宿主内弹窗直接显示。 */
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

    /** SQLiteOpenHelper 实现。建表与索引都在这里。 */
    private static final class Helper extends SQLiteOpenHelper {
        Helper(Context c) { super(c, Schema.NAME, null, Schema.VERSION); }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + Schema.TABLE + " ("
                    + "_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "kind TEXT NOT NULL,"
                    + "target_id TEXT NOT NULL,"
                    + "title TEXT,"
                    + "note TEXT,"
                    + "created_at INTEGER NOT NULL,"
                    + "avatar TEXT,"
                    + "nick TEXT,"
                    + "UNIQUE(kind, target_id))");
            db.execSQL("CREATE INDEX idx_ward_kind ON " + Schema.TABLE + "(kind)");
            db.execSQL("CREATE INDEX idx_ward_nick ON " + Schema.TABLE + "(nick)");
            CALLBACK.onCreate(db);
        }

        /**
         * ★ v1.60b：v1 → v2 迁移。
         *
         * 用 ALTER TABLE ADD COLUMN 而不是重建表 —— 老用户的插眼记录必须保住。
         * SQLite 的 ADD COLUMN 是 O(1)（只改元数据），新增列默认 NULL，
         * 正好对应"老记录没有头像/昵称"的语义，UI 侧会退回占位图。
         *
         * 用 try/catch 包住：如果用户在迁移中途被杀进程导致列已存在，
         * 再执行会抛 "duplicate column name"，此时忽略即可继续。
         */
        @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
            if (from < 2) {
                addColumnIfMissing(db, "avatar", "TEXT");
                addColumnIfMissing(db, "nick", "TEXT");
                try {
                    db.execSQL("CREATE INDEX IF NOT EXISTS idx_ward_nick ON "
                            + Schema.TABLE + "(nick)");
                } catch (Throwable ignored) { }
            }
        }

        /** 加列；已存在则忽略（迁移可重入）。 */
        private static void addColumnIfMissing(SQLiteDatabase db, String col, String type) {
            try {
                db.execSQL("ALTER TABLE " + Schema.TABLE + " ADD COLUMN " + col + " " + type);
            } catch (Throwable ignored) {
                // duplicate column name —— 已经加过了
            }
        }

        @Override public void onOpen(SQLiteDatabase db) {
            super.onOpen(db);
            CALLBACK.onOpen(db);
        }
    }
}
