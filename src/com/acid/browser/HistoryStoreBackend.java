package com.acid.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Storage abstraction for {@link HistoryRepository}.
 *
 * <p>Production Android builds use {@link SqliteHistoryBackend} backed by SQLite in WAL mode with
 * unlimited retention, indexed time ordering, and parameterized SQL search/pagination. Pure JVM
 * unit tests (where no Android {@link Context} is available) use {@link InMemoryHistoryBackend}
 * with identical semantics.
 */
interface HistoryStoreBackend {

    /**
     * Immutable summary of a frequently visited site ordered by visit frequency and recency.
     */
    final class TopSiteEntry {
        public final String title;
        public final String url;
        public final long lastVisitTime;
        public final int visitCount;

        public TopSiteEntry(String title, String url, long lastVisitTime, int visitCount) {
            this.title = title != null ? title : "";
            this.url = url != null ? url : "";
            this.lastVisitTime = lastVisitTime;
            this.visitCount = visitCount;
        }
    }

    void upsert(String url, String title, long lastVisitTime);

    void upsertBatchIfAbsent(List<BrowserDataStore.EntryItem> entries);

    List<BrowserDataStore.EntryItem> queryPage(int limit, int offset, String searchQuery);

    List<BrowserDataStore.EntryItem> queryAll();

    default List<TopSiteEntry> queryTopSites(int limit) {
        return Collections.emptyList();
    }

    int count(String searchQuery);

    Set<String> findExistingUrls(Set<String> candidateUrls);

    int deleteByUrls(Set<String> urls);

    void clear();

    boolean isMigrated();

    void markMigrated();

    void close();

    /**
     * Escapes SQLite LIKE wildcard characters ({@code \}, {@code %}, {@code _}) using {@code \}
     * as the escape character.
     */
    final class SqlUtils {
        private SqlUtils() {}

        static String escapeLikePattern(String raw) {
            if (raw == null || raw.isEmpty()) return "";
            StringBuilder sb = new StringBuilder(raw.length() + 8);
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '\\' || c == '%' || c == '_') {
                    sb.append('\\');
                }
                sb.append(c);
            }
            return sb.toString();
        }
    }

    /**
     * Production SQLite backend using WAL mode and Android's built-in {@link SQLiteOpenHelper}.
     */
    final class SqliteHistoryBackend extends SQLiteOpenHelper implements HistoryStoreBackend {

        private static final String TAG = "AcidHistorySqlite";
        static final String DB_NAME = "acid_history.db";
        private static final int DB_VERSION = 2;

        private static final String TABLE_HISTORY = "history";
        private static final String COL_URL = "url";
        private static final String COL_TITLE = "title";
        private static final String COL_LAST_VISIT_TIME = "last_visit_time";
        private static final String COL_VISIT_COUNT = "visit_count";

        private static final String TABLE_META = "meta";
        private static final String COL_KEY = "k";
        private static final String COL_VAL = "v";
        private static final String META_MIGRATED_V1 = "migrated_from_prefs_v1";

        // Stay well below SQLite's 999 bind-parameter ceiling on older Android releases.
        private static final int SQL_IN_CHUNK_SIZE = 500;

        SqliteHistoryBackend(Context context) {
            this(context, DB_NAME);
        }

        SqliteHistoryBackend(Context context, String dbName) {
            super(context.getApplicationContext(), dbName, null, DB_VERSION);
        }

        @Override
        public void onConfigure(SQLiteDatabase db) {
            super.onConfigure(db);
            try {
                db.enableWriteAheadLogging();
            } catch (Exception e) {
                Log.w(TAG, "Failed to enable WAL mode for history DB", e);
            }
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_HISTORY + " ("
                    + COL_URL + " TEXT PRIMARY KEY, "
                    + COL_TITLE + " TEXT NOT NULL, "
                    + COL_LAST_VISIT_TIME + " INTEGER NOT NULL, "
                    + COL_VISIT_COUNT + " INTEGER NOT NULL DEFAULT 1"
                    + ")"
            );
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_history_time ON "
                    + TABLE_HISTORY + "(" + COL_LAST_VISIT_TIME + " DESC)"
            );
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_history_top_sites ON "
                    + TABLE_HISTORY + "(" + COL_VISIT_COUNT + " DESC, " + COL_LAST_VISIT_TIME + " DESC)"
            );
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_META + " ("
                    + COL_KEY + " TEXT PRIMARY KEY, "
                    + COL_VAL + " TEXT NOT NULL"
                    + ")"
            );
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_history_top_sites ON "
                        + TABLE_HISTORY + "(" + COL_VISIT_COUNT + " DESC, " + COL_LAST_VISIT_TIME + " DESC)"
                );
            }
            onCreate(db);
        }

        @Override
        public void upsert(String url, String title, long lastVisitTime) {
            if (TextUtils.isEmpty(url)) return;
            String cleanTitle = TextUtils.isEmpty(title) ? url : title;
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            try {
                // Compatible with all SQLite versions on Android API 24+ (no ON CONFLICT DO UPDATE).
                SQLiteStatement updateStmt = db.compileStatement(
                    "UPDATE " + TABLE_HISTORY
                        + " SET " + COL_TITLE + " = ?, "
                        + COL_LAST_VISIT_TIME + " = ?, "
                        + COL_VISIT_COUNT + " = " + COL_VISIT_COUNT + " + 1"
                        + " WHERE " + COL_URL + " = ?"
                );
                int affected;
                try {
                    updateStmt.bindString(1, cleanTitle);
                    updateStmt.bindLong(2, lastVisitTime);
                    updateStmt.bindString(3, url);
                    affected = updateStmt.executeUpdateDelete();
                } finally {
                    updateStmt.close();
                }

                if (affected == 0) {
                    ContentValues cv = new ContentValues(4);
                    cv.put(COL_URL, url);
                    cv.put(COL_TITLE, cleanTitle);
                    cv.put(COL_LAST_VISIT_TIME, lastVisitTime);
                    cv.put(COL_VISIT_COUNT, 1);
                    db.insertWithOnConflict(TABLE_HISTORY, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }

        @Override
        public void upsertBatchIfAbsent(List<BrowserDataStore.EntryItem> entries) {
            if (entries == null || entries.isEmpty()) return;
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            SQLiteStatement stmt = null;
            try {
                stmt = db.compileStatement(
                    "INSERT OR IGNORE INTO " + TABLE_HISTORY
                        + " (" + COL_URL + ", " + COL_TITLE + ", " + COL_LAST_VISIT_TIME + ", " + COL_VISIT_COUNT + ")"
                        + " VALUES (?, ?, ?, 1)"
                );
                // Iterate oldest-to-newest so newest items receive higher rowid on equal timestamps.
                for (int i = entries.size() - 1; i >= 0; i--) {
                    BrowserDataStore.EntryItem item = entries.get(i);
                    if (item == null || TextUtils.isEmpty(item.url)) continue;
                    String title = TextUtils.isEmpty(item.title) ? item.url : item.title;
                    stmt.clearBindings();
                    stmt.bindString(1, item.url);
                    stmt.bindString(2, title);
                    stmt.bindLong(3, item.time);
                    stmt.executeInsert();
                }
                db.setTransactionSuccessful();
            } finally {
                if (stmt != null) {
                    try { stmt.close(); } catch (Exception ignored) {}
                }
                db.endTransaction();
            }
        }

        @Override
        public List<BrowserDataStore.EntryItem> queryPage(int limit, int offset, String searchQuery) {
            if (limit <= 0) return new ArrayList<BrowserDataStore.EntryItem>();
            int safeOffset = Math.max(0, offset);
            String trimmed = searchQuery != null ? searchQuery.trim() : "";

            SQLiteDatabase db = getReadableDatabase();
            List<BrowserDataStore.EntryItem> result = new ArrayList<BrowserDataStore.EntryItem>(Math.min(limit, 64));
            Cursor c = null;
            try {
                if (trimmed.isEmpty()) {
                    c = db.rawQuery(
                        "SELECT " + COL_TITLE + ", " + COL_URL + ", " + COL_LAST_VISIT_TIME
                            + " FROM " + TABLE_HISTORY
                            + " ORDER BY " + COL_LAST_VISIT_TIME + " DESC, rowid DESC"
                            + " LIMIT ? OFFSET ?",
                        new String[]{String.valueOf(limit), String.valueOf(safeOffset)}
                    );
                } else {
                    String pattern = "%" + SqlUtils.escapeLikePattern(trimmed) + "%";
                    c = db.rawQuery(
                        "SELECT " + COL_TITLE + ", " + COL_URL + ", " + COL_LAST_VISIT_TIME
                            + " FROM " + TABLE_HISTORY
                            + " WHERE " + COL_TITLE + " LIKE ? ESCAPE '\\'"
                            + " OR " + COL_URL + " LIKE ? ESCAPE '\\'"
                            + " ORDER BY " + COL_LAST_VISIT_TIME + " DESC, rowid DESC"
                            + " LIMIT ? OFFSET ?",
                        new String[]{pattern, pattern, String.valueOf(limit), String.valueOf(safeOffset)}
                    );
                }
                while (c.moveToNext()) {
                    String title = c.getString(0);
                    String url = c.getString(1);
                    long time = c.getLong(2);
                    result.add(new BrowserDataStore.EntryItem(title, url, time));
                }
            } finally {
                if (c != null) c.close();
            }
            return result;
        }

        @Override
        public List<BrowserDataStore.EntryItem> queryAll() {
            SQLiteDatabase db = getReadableDatabase();
            List<BrowserDataStore.EntryItem> result = new ArrayList<BrowserDataStore.EntryItem>();
            Cursor c = null;
            try {
                c = db.rawQuery(
                    "SELECT " + COL_TITLE + ", " + COL_URL + ", " + COL_LAST_VISIT_TIME
                        + " FROM " + TABLE_HISTORY
                        + " ORDER BY " + COL_LAST_VISIT_TIME + " DESC, rowid DESC",
                    null
                );
                while (c.moveToNext()) {
                    result.add(new BrowserDataStore.EntryItem(c.getString(0), c.getString(1), c.getLong(2)));
                }
            } finally {
                if (c != null) c.close();
            }
            return result;
        }

        @Override
        public List<TopSiteEntry> queryTopSites(int limit) {
            if (limit <= 0) return new ArrayList<TopSiteEntry>();
            SQLiteDatabase db = getReadableDatabase();
            List<TopSiteEntry> result = new ArrayList<TopSiteEntry>(Math.min(limit, 32));
            Cursor c = null;
            try {
                c = db.rawQuery(
                    "SELECT " + COL_TITLE + ", " + COL_URL + ", " + COL_LAST_VISIT_TIME + ", " + COL_VISIT_COUNT
                        + " FROM " + TABLE_HISTORY
                        + " ORDER BY " + COL_VISIT_COUNT + " DESC, " + COL_LAST_VISIT_TIME + " DESC, rowid DESC"
                        + " LIMIT ?",
                    new String[]{String.valueOf(limit)}
                );
                while (c.moveToNext()) {
                    result.add(new TopSiteEntry(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3)));
                }
            } finally {
                if (c != null) c.close();
            }
            return result;
        }

        @Override
        public int count(String searchQuery) {
            String trimmed = searchQuery != null ? searchQuery.trim() : "";
            SQLiteDatabase db = getReadableDatabase();
            Cursor c = null;
            try {
                if (trimmed.isEmpty()) {
                    c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_HISTORY, null);
                } else {
                    String pattern = "%" + SqlUtils.escapeLikePattern(trimmed) + "%";
                    c = db.rawQuery(
                        "SELECT COUNT(*) FROM " + TABLE_HISTORY
                            + " WHERE " + COL_TITLE + " LIKE ? ESCAPE '\\'"
                            + " OR " + COL_URL + " LIKE ? ESCAPE '\\'",
                        new String[]{pattern, pattern}
                    );
                }
                return c.moveToFirst() ? c.getInt(0) : 0;
            } finally {
                if (c != null) c.close();
            }
        }

        @Override
        public Set<String> findExistingUrls(Set<String> candidateUrls) {
            Set<String> found = new LinkedHashSet<String>();
            if (candidateUrls == null || candidateUrls.isEmpty()) return found;

            List<String> list = new ArrayList<String>(candidateUrls.size());
            for (String u : candidateUrls) {
                if (!TextUtils.isEmpty(u)) list.add(u);
            }
            if (list.isEmpty()) return found;

            SQLiteDatabase db = getReadableDatabase();
            for (int start = 0; start < list.size(); start += SQL_IN_CHUNK_SIZE) {
                int end = Math.min(list.size(), start + SQL_IN_CHUNK_SIZE);
                int chunkLen = end - start;
                String[] args = new String[chunkLen];
                StringBuilder placeholders = new StringBuilder(chunkLen * 2);
                for (int i = 0; i < chunkLen; i++) {
                    if (i > 0) placeholders.append(',');
                    placeholders.append('?');
                    args[i] = list.get(start + i);
                }
                Cursor c = null;
                try {
                    c = db.rawQuery(
                        "SELECT " + COL_URL + " FROM " + TABLE_HISTORY
                            + " WHERE " + COL_URL + " IN (" + placeholders + ")",
                        args
                    );
                    while (c.moveToNext()) {
                        found.add(c.getString(0));
                    }
                } finally {
                    if (c != null) c.close();
                }
            }
            return found;
        }

        @Override
        public int deleteByUrls(Set<String> urls) {
            if (urls == null || urls.isEmpty()) return 0;
            List<String> list = new ArrayList<String>(urls.size());
            for (String u : urls) {
                if (!TextUtils.isEmpty(u)) list.add(u);
            }
            if (list.isEmpty()) return 0;

            int totalRemoved = 0;
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            try {
                for (int start = 0; start < list.size(); start += SQL_IN_CHUNK_SIZE) {
                    int end = Math.min(list.size(), start + SQL_IN_CHUNK_SIZE);
                    int chunkLen = end - start;
                    String[] args = new String[chunkLen];
                    StringBuilder placeholders = new StringBuilder(chunkLen * 2);
                    for (int i = 0; i < chunkLen; i++) {
                        if (i > 0) placeholders.append(',');
                        placeholders.append('?');
                        args[i] = list.get(start + i);
                    }
                    totalRemoved += db.delete(
                        TABLE_HISTORY,
                        COL_URL + " IN (" + placeholders + ")",
                        args
                    );
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            return totalRemoved;
        }

        @Override
        public void clear() {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            try {
                db.delete(TABLE_HISTORY, null, null);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }

        @Override
        public boolean isMigrated() {
            SQLiteDatabase db = getReadableDatabase();
            Cursor c = null;
            try {
                c = db.rawQuery(
                    "SELECT " + COL_VAL + " FROM " + TABLE_META + " WHERE " + COL_KEY + " = ?",
                    new String[]{META_MIGRATED_V1}
                );
                return c.moveToFirst() && "1".equals(c.getString(0));
            } finally {
                if (c != null) c.close();
            }
        }

        @Override
        public void markMigrated() {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues(2);
            cv.put(COL_KEY, META_MIGRATED_V1);
            cv.put(COL_VAL, "1");
            db.insertWithOnConflict(TABLE_META, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    /**
     * Pure-JVM in-memory backend with identical ordering, deduplication, pagination, and search
     * semantics to {@link SqliteHistoryBackend} for headless unit tests.
     */
    final class InMemoryHistoryBackend implements HistoryStoreBackend {

        private static final class Row {
            final String url;
            String title;
            long lastVisitTime;
            int visitCount;
            long seq;

            Row(String url, String title, long lastVisitTime, int visitCount, long seq) {
                this.url = url;
                this.title = title;
                this.lastVisitTime = lastVisitTime;
                this.visitCount = visitCount;
                this.seq = seq;
            }
        }

        private final Map<String, Row> mRows = new HashMap<String, Row>();
        private long mNextSeq = 1L;
        private boolean mMigrated = false;

        @Override
        public void upsert(String url, String title, long lastVisitTime) {
            if (TextUtils.isEmpty(url)) return;
            String cleanTitle = TextUtils.isEmpty(title) ? url : title;
            Row existing = mRows.get(url);
            if (existing != null) {
                existing.title = cleanTitle;
                existing.lastVisitTime = lastVisitTime;
                existing.visitCount++;
                existing.seq = mNextSeq++;
            } else {
                mRows.put(url, new Row(url, cleanTitle, lastVisitTime, 1, mNextSeq++));
            }
        }

        @Override
        public void upsertBatchIfAbsent(List<BrowserDataStore.EntryItem> entries) {
            if (entries == null || entries.isEmpty()) return;
            // Iterate oldest-to-newest so newest items receive higher seq on equal timestamps.
            for (int i = entries.size() - 1; i >= 0; i--) {
                BrowserDataStore.EntryItem item = entries.get(i);
                if (item == null || TextUtils.isEmpty(item.url)) continue;
                if (!mRows.containsKey(item.url)) {
                    String title = TextUtils.isEmpty(item.title) ? item.url : item.title;
                    mRows.put(item.url, new Row(item.url, title, item.time, 1, mNextSeq++));
                }
            }
        }

        private List<Row> sortedFilteredRows(String searchQuery) {
            String needle = searchQuery != null ? searchQuery.trim().toLowerCase(Locale.ROOT) : "";
            List<Row> list = new ArrayList<Row>(mRows.size());
            for (Row row : mRows.values()) {
                if (needle.isEmpty()
                    || row.title.toLowerCase(Locale.ROOT).contains(needle)
                    || row.url.toLowerCase(Locale.ROOT).contains(needle)) {
                    list.add(row);
                }
            }
            Collections.sort(list, new Comparator<Row>() {
                @Override
                public int compare(Row a, Row b) {
                    if (a.lastVisitTime != b.lastVisitTime) {
                        return a.lastVisitTime > b.lastVisitTime ? -1 : 1;
                    }
                    return a.seq > b.seq ? -1 : (a.seq < b.seq ? 1 : 0);
                }
            });
            return list;
        }

        @Override
        public List<BrowserDataStore.EntryItem> queryPage(int limit, int offset, String searchQuery) {
            if (limit <= 0) return new ArrayList<BrowserDataStore.EntryItem>();
            int safeOffset = Math.max(0, offset);
            List<Row> sorted = sortedFilteredRows(searchQuery);
            if (safeOffset >= sorted.size()) return new ArrayList<BrowserDataStore.EntryItem>();
            int end = Math.min(sorted.size(), safeOffset + limit);
            List<BrowserDataStore.EntryItem> out = new ArrayList<BrowserDataStore.EntryItem>(end - safeOffset);
            for (int i = safeOffset; i < end; i++) {
                Row r = sorted.get(i);
                out.add(new BrowserDataStore.EntryItem(r.title, r.url, r.lastVisitTime));
            }
            return out;
        }

        @Override
        public List<BrowserDataStore.EntryItem> queryAll() {
            List<Row> sorted = sortedFilteredRows(null);
            List<BrowserDataStore.EntryItem> out = new ArrayList<BrowserDataStore.EntryItem>(sorted.size());
            for (int i = 0; i < sorted.size(); i++) {
                Row r = sorted.get(i);
                out.add(new BrowserDataStore.EntryItem(r.title, r.url, r.lastVisitTime));
            }
            return out;
        }

        @Override
        public List<TopSiteEntry> queryTopSites(int limit) {
            if (limit <= 0) return new ArrayList<TopSiteEntry>();
            List<Row> rows = new ArrayList<Row>(mRows.values());
            Collections.sort(rows, new Comparator<Row>() {
                @Override
                public int compare(Row a, Row b) {
                    if (a.visitCount != b.visitCount) {
                        return a.visitCount > b.visitCount ? -1 : 1;
                    }
                    if (a.lastVisitTime != b.lastVisitTime) {
                        return a.lastVisitTime > b.lastVisitTime ? -1 : 1;
                    }
                    return a.seq > b.seq ? -1 : (a.seq < b.seq ? 1 : 0);
                }
            });
            int end = Math.min(rows.size(), limit);
            List<TopSiteEntry> out = new ArrayList<TopSiteEntry>(end);
            for (int i = 0; i < end; i++) {
                Row r = rows.get(i);
                out.add(new TopSiteEntry(r.title, r.url, r.lastVisitTime, r.visitCount));
            }
            return out;
        }

        @Override
        public int count(String searchQuery) {
            String needle = searchQuery != null ? searchQuery.trim().toLowerCase(Locale.ROOT) : "";
            if (needle.isEmpty()) return mRows.size();
            int n = 0;
            for (Row row : mRows.values()) {
                if (row.title.toLowerCase(Locale.ROOT).contains(needle)
                    || row.url.toLowerCase(Locale.ROOT).contains(needle)) {
                    n++;
                }
            }
            return n;
        }

        @Override
        public Set<String> findExistingUrls(Set<String> candidateUrls) {
            Set<String> found = new LinkedHashSet<String>();
            if (candidateUrls == null || candidateUrls.isEmpty()) return found;
            for (String u : candidateUrls) {
                if (!TextUtils.isEmpty(u) && mRows.containsKey(u)) {
                    found.add(u);
                }
            }
            return found;
        }

        @Override
        public int deleteByUrls(Set<String> urls) {
            if (urls == null || urls.isEmpty()) return 0;
            int removed = 0;
            for (String u : urls) {
                if (u != null && mRows.remove(u) != null) {
                    removed++;
                }
            }
            return removed;
        }

        @Override
        public void clear() {
            mRows.clear();
        }

        @Override
        public boolean isMigrated() {
            return mMigrated;
        }

        @Override
        public void markMigrated() {
            mMigrated = true;
        }

        @Override
        public void close() {
            // Nothing to close
        }
    }
}
