package com.acid.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Multi-Session Persistence Store for Acid Agent.
 * Stores each conversation session as a single JSON file under /files/sessions/.
 * Preserves both:
 *  - `uiItems`: Structured UI bubbles (user, thinking, tool_call with full input/output details, assistant, error)
 *  - `apiMessages`: Pruned OpenAI-compatible conversation history for seamless multi-turn continuation
 *
 * Uses session files as the single source of truth (no duplicate index file), accelerated by a
 * streaming JSON header reader and an in-memory `(fileLength, lastModified)` metadata cache.
 */
public class AcidSessionStore {

    private static final String TAG = "AcidSessionStore";

    private static final String PREF_SESSION = "acid_session_prefs";
    private static final String KEY_ACTIVE_ID = "active_session_id";
    public static final int MAX_PERSISTED_TOOL_RESULT_BYTES = 64 * 1024;

    public static final String TYPE_USER = "user";
    public static final String TYPE_THINKING = "thinking";
    public static final String TYPE_TOOL = "tool";
    public static final String TYPE_ASSISTANT = "assistant";
    public static final String TYPE_ERROR = "error";

    public static class UiMessageItem {
        public volatile String id = "ui_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 100000);
        public volatile String type;
        public volatile String text;          // For user, thinking, assistant, error
        public volatile String toolCallId;    // For tool
        public volatile String toolName;      // For tool (browser, read, write, edit, bash)
        public volatile String toolSummary;   // Short one-line summary shown on the collapsed pill
        public volatile String toolArgsJson;  // Pretty JSON input parameters
        public volatile String toolResult;    // Full tool execution output
        public volatile boolean isRunning;    // True while tool is executing or while streaming
        public volatile boolean isError;      // True if tool returned an error
        public volatile long timestamp;
        public final List<AgentAttachmentHelper.AttachmentItem> attachments =
            new ArrayList<AgentAttachmentHelper.AttachmentItem>();

        public JSONObject toJson() {
            return UiItemSnapshot.from(this).toJson();
        }

        public static UiMessageItem fromJson(JSONObject o) {
            UiMessageItem it = new UiMessageItem();
            it.id = o.optString("id", "ui_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 100000));
            it.type = o.optString("type", TYPE_ASSISTANT);
            it.text = o.optString("text", "");
            it.toolCallId = o.optString("toolCallId", "");
            it.toolName = o.optString("toolName", "");
            it.toolSummary = o.optString("toolSummary", "");
            it.toolArgsJson = o.optString("toolArgsJson", "");
            it.toolResult = o.optString("toolResult", "");
            it.isRunning = false; // Persisted items are no longer actively running
            it.isError = o.optBoolean("isError", false);
            it.timestamp = o.optLong("timestamp", System.currentTimeMillis());
            JSONArray attArr = o.optJSONArray("attachments");
            if (attArr != null) {
                for (int i = 0; i < attArr.length(); i++) {
                    AgentAttachmentHelper.AttachmentItem att =
                        AgentAttachmentHelper.AttachmentItem.fromUiJson(attArr.optJSONObject(i));
                    if (att != null) {
                        it.attachments.add(att);
                    }
                }
            }
            return it;
        }
    }

    public static class SessionMeta {
        public final String id;
        public final String title;
        public final long updatedAt;
        public final int messageCount;

        public SessionMeta(String id, String title, long updatedAt, int messageCount) {
            this.id = id;
            this.title = title;
            this.updatedAt = updatedAt;
            this.messageCount = messageCount;
        }

        public String getFormattedTime() {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(updatedAt));
        }
    }

    public static class AgentSession {
        public String id;
        public String title;
        public long createdAt;
        public long updatedAt;
        public int lastPromptTokens;
        public int lastCompletionTokens;
        public int lastTotalTokens;
        public int lastCachedTokens;
        public transient long saveRevision = 0L;
        public final List<UiMessageItem> uiItems = new CopyOnWriteArrayList<UiMessageItem>();
        public final List<JSONObject> apiMessages = new CopyOnWriteArrayList<JSONObject>();

        /**
         * Returns an immutable point-in-time snapshot of UI items for thread-safe UI rendering.
         */
        public List<UiMessageItem> getUiItemsSnapshot() {
            return new ArrayList<UiMessageItem>(uiItems);
        }
    }

    private static final class CachedSessionMeta {
        final long fileLength;
        final long lastModified;
        final SessionMeta meta;

        CachedSessionMeta(long fileLength, long lastModified, SessionMeta meta) {
            this.fileLength = fileLength;
            this.lastModified = lastModified;
            this.meta = meta;
        }
    }

    private static final class UiItemSnapshot {
        final String id;
        final String type;
        final String text;
        final String toolCallId;
        final String toolName;
        final String toolSummary;
        final String toolArgsJson;
        final String toolResult;
        final boolean isRunning;
        final boolean isError;
        final long timestamp;
        final List<AgentAttachmentHelper.AttachmentItem> attachments;

        UiItemSnapshot(
            String id,
            String type,
            String text,
            String toolCallId,
            String toolName,
            String toolSummary,
            String toolArgsJson,
            String toolResult,
            boolean isRunning,
            boolean isError,
            long timestamp,
            List<AgentAttachmentHelper.AttachmentItem> attachments
        ) {
            this.id = id;
            this.type = type;
            this.text = text;
            this.toolCallId = toolCallId;
            this.toolName = toolName;
            this.toolSummary = toolSummary;
            this.toolArgsJson = toolArgsJson;
            this.toolResult = toolResult;
            this.isRunning = isRunning;
            this.isError = isError;
            this.timestamp = timestamp;
            this.attachments = attachments;
        }

        static UiItemSnapshot from(UiMessageItem item) {
            List<AgentAttachmentHelper.AttachmentItem> attCopy = item.attachments.isEmpty()
                ? Collections.<AgentAttachmentHelper.AttachmentItem>emptyList()
                : new ArrayList<AgentAttachmentHelper.AttachmentItem>(item.attachments);
            return new UiItemSnapshot(
                item.id,
                item.type,
                item.text,
                item.toolCallId,
                item.toolName,
                item.toolSummary,
                item.toolArgsJson,
                item.toolResult,
                item.isRunning,
                item.isError,
                item.timestamp,
                attCopy
            );
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                if (id != null) o.put("id", id);
                o.put("type", type != null ? type : TYPE_ASSISTANT);
                if (text != null) o.put("text", text);
                if (toolCallId != null) o.put("toolCallId", toolCallId);
                if (toolName != null) o.put("toolName", toolName);
                if (toolSummary != null) o.put("toolSummary", toolSummary);
                if (toolArgsJson != null) o.put("toolArgsJson", toolArgsJson);
                if (toolResult != null) {
                    o.put("toolResult", truncateUtf8ToMaxBytes(toolResult, MAX_PERSISTED_TOOL_RESULT_BYTES));
                }
                o.put("isRunning", isRunning);
                o.put("isError", isError);
                o.put("timestamp", timestamp);
                if (!attachments.isEmpty()) {
                    JSONArray attArr = new JSONArray();
                    for (AgentAttachmentHelper.AttachmentItem att : attachments) {
                        if (att != null) {
                            attArr.put(att.toUiJson());
                        }
                    }
                    o.put("attachments", attArr);
                }
            } catch (Exception e) {
                // org.json declares a checked exception on put(); not thrown in practice,
                // but log rather than silently producing a truncated bubble.
                Log.w(TAG, "Failed to encode UI item of type " + type, e);
            }
            return o;
        }

        UiMessageItem toUiItem() {
            UiMessageItem it = new UiMessageItem();
            it.id = id != null ? id : ("ui_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 100000));
            it.type = type != null ? type : TYPE_ASSISTANT;
            it.text = text != null ? text : "";
            it.toolCallId = toolCallId != null ? toolCallId : "";
            it.toolName = toolName != null ? toolName : "";
            it.toolSummary = toolSummary != null ? toolSummary : "";
            it.toolArgsJson = toolArgsJson != null ? toolArgsJson : "";
            it.toolResult = toolResult != null ? truncateUtf8ToMaxBytes(toolResult, MAX_PERSISTED_TOOL_RESULT_BYTES) : "";
            it.isRunning = false;
            it.isError = isError;
            it.timestamp = timestamp;
            if (!attachments.isEmpty()) {
                it.attachments.addAll(attachments);
            }
            return it;
        }
    }

    private static final class SessionWriteSnapshot {
        final String id;
        final String title;
        final long createdAt;
        final long updatedAt;
        final int lastPromptTokens;
        final int lastCompletionTokens;
        final int lastTotalTokens;
        final int lastCachedTokens;
        final List<UiItemSnapshot> uiItems;
        final List<JSONObject> apiMessages;

        SessionWriteSnapshot(AgentSession s) {
            this.id = s.id;
            this.title = s.title != null ? s.title : "新对话";
            this.createdAt = s.createdAt;
            this.updatedAt = s.updatedAt;
            this.lastPromptTokens = s.lastPromptTokens;
            this.lastCompletionTokens = s.lastCompletionTokens;
            this.lastTotalTokens = s.lastTotalTokens;
            this.lastCachedTokens = s.lastCachedTokens;

            List<UiItemSnapshot> uiCopy = new ArrayList<UiItemSnapshot>(s.uiItems.size());
            for (UiMessageItem item : s.uiItems) {
                if (item != null) {
                    uiCopy.add(UiItemSnapshot.from(item));
                }
            }
            this.uiItems = uiCopy;
            this.apiMessages = new ArrayList<JSONObject>(s.apiMessages);
        }

        SessionMeta toMeta() {
            return new SessionMeta(id, title, updatedAt, uiItems.size());
        }

        AgentSession toAgentSession(long revision) {
            AgentSession s = new AgentSession();
            s.id = id;
            s.title = title;
            s.createdAt = createdAt;
            s.updatedAt = updatedAt;
            s.lastPromptTokens = lastPromptTokens;
            s.lastCompletionTokens = lastCompletionTokens;
            s.lastTotalTokens = lastTotalTokens;
            s.lastCachedTokens = lastCachedTokens;
            s.saveRevision = revision;

            List<UiMessageItem> uiList = new ArrayList<UiMessageItem>(uiItems.size());
            for (int i = 0; i < uiItems.size(); i++) {
                uiList.add(uiItems.get(i).toUiItem());
            }
            s.uiItems.addAll(uiList);
            if (!apiMessages.isEmpty()) {
                s.apiMessages.addAll(apiMessages);
            }
            return s;
        }
    }

    private static final class PendingSessionWrite {
        final long revision;
        final SessionWriteSnapshot snapshot;

        PendingSessionWrite(long revision, SessionWriteSnapshot snapshot) {
            this.revision = revision;
            this.snapshot = snapshot;
        }
    }

    private final Context mContext;
    private final SharedPreferences mPrefs;
    private final File mSessionsDir;
    private final Object mDiskLock = new Object();
    private final ConcurrentHashMap<String, Long> mLatestSaveRevision = new ConcurrentHashMap<String, Long>();
    private final Set<String> mDeletedSessionIds = Collections.synchronizedSet(new HashSet<String>());
    private final ConcurrentHashMap<String, CachedSessionMeta> mMetaCache = new ConcurrentHashMap<String, CachedSessionMeta>();
    private final ConcurrentHashMap<String, PendingSessionWrite> mPendingWrites = new ConcurrentHashMap<String, PendingSessionWrite>();
    private volatile AgentSession mActiveSession;

    public AcidSessionStore(Context context) {
        this(
            context,
            new File(context.getFilesDir(), "sessions"),
            context.getSharedPreferences(PREF_SESSION, Context.MODE_PRIVATE)
        );
    }

    AcidSessionStore(File sessionsDir, SharedPreferences prefs) {
        this(null, sessionsDir, prefs);
    }

    private AcidSessionStore(Context context, File sessionsDir, SharedPreferences prefs) {
        mContext = context;
        mPrefs = prefs;
        mSessionsDir = sessionsDir;
        if (!mSessionsDir.exists()) {
            mSessionsDir.mkdirs();
        }
        AcidIo.cleanupStaleTempFiles(mSessionsDir, null, 60_000L);
        loadOrCreateInitialSession();
    }

    private SharedPreferences getPrefs() {
        if (mPrefs != null) return mPrefs;
        if (mContext != null) return mContext.getSharedPreferences(PREF_SESSION, Context.MODE_PRIVATE);
        return null;
    }

    private void loadOrCreateInitialSession() {
        SharedPreferences sp = getPrefs();
        String savedId = sp != null ? sp.getString(KEY_ACTIVE_ID, null) : null;
        if (savedId != null) {
            AgentSession loaded = loadSessionFromDisk(savedId);
            if (loaded != null) {
                mActiveSession = loaded;
                return;
            }
        }
        List<SessionMeta> all = listSessions();
        if (!all.isEmpty()) {
            AgentSession first = loadSessionFromDisk(all.get(0).id);
            if (first != null) {
                mActiveSession = first;
                setActiveSessionIdPref(first.id);
                return;
            }
        }
        createNewSession();
    }

    private void setActiveSessionIdPref(String id) {
        SharedPreferences sp = getPrefs();
        if (sp == null) return;
        sp.edit()
            .putString(KEY_ACTIVE_ID, id)
            .apply();
    }

    public synchronized AgentSession getActiveSession() {
        if (mActiveSession == null) {
            createNewSession();
        }
        return mActiveSession;
    }

    public synchronized AgentSession createNewSession() {
        // If current active session is completely empty, reuse it instead of spawning blank duplicates
        if (mActiveSession != null && mActiveSession.uiItems.isEmpty() && mActiveSession.apiMessages.isEmpty()) {
            return mActiveSession;
        }
        AgentSession s = new AgentSession();
        long now = System.currentTimeMillis();
        s.id = "s_" + now;
        s.title = "新对话";
        s.createdAt = now;
        s.updatedAt = now;
        mDeletedSessionIds.remove(s.id);
        mActiveSession = s;
        saveSession(s);
        setActiveSessionIdPref(s.id);
        return s;
    }

    /**
     * Loads a session from pending in-flight writes or disk WITHOUT holding the store monitor,
     * safe to invoke from background threads. Populates {@code CopyOnWriteArrayList} in O(N) via
     * single {@code addAll} calls.
     */
    public AgentSession loadSessionFromDisk(String id) {
        if (id == null || id.isEmpty()) return null;
        if (mDeletedSessionIds != null && mDeletedSessionIds.contains(id)) return null;

        if (mPendingWrites != null) {
            PendingSessionWrite pending = mPendingWrites.get(id);
            if (pending != null) {
                if (mDeletedSessionIds != null && mDeletedSessionIds.contains(id)) return null;
                return pending.snapshot.toAgentSession(pending.revision);
            }
        }

        File f = new File(mSessionsDir, id + ".json");
        String raw;
        long len;
        long mod;
        synchronized (mDiskLock) {
            if (!f.exists() || !f.isFile()) return null;
            len = f.length();
            mod = f.lastModified();
            try {
                raw = AcidIo.readFileUtf8(f);
            } catch (Exception e) {
                Log.w(TAG, "Failed to read session file: " + id, e);
                return null;
            }
        }

        try {
            JSONObject root = new JSONObject(raw);
            AgentSession s = new AgentSession();
            s.id = root.optString("id", id);
            s.title = root.optString("title", "新对话");
            s.createdAt = root.optLong("createdAt", mod);
            s.updatedAt = root.optLong("updatedAt", mod);
            s.lastPromptTokens = root.optInt("lastPromptTokens", 0);
            s.lastCompletionTokens = root.optInt("lastCompletionTokens", 0);
            s.lastTotalTokens = root.optInt("lastTotalTokens", 0);
            s.lastCachedTokens = root.optInt("lastCachedTokens", 0);

            JSONArray uiArr = root.optJSONArray("uiItems");
            int uiCount = 0;
            if (uiArr != null && uiArr.length() > 0) {
                List<UiMessageItem> uiList = new ArrayList<UiMessageItem>(uiArr.length());
                for (int i = 0; i < uiArr.length(); i++) {
                    JSONObject o = uiArr.optJSONObject(i);
                    if (o != null) {
                        uiList.add(UiMessageItem.fromJson(o));
                    }
                }
                uiCount = uiList.size();
                if (!uiList.isEmpty()) {
                    s.uiItems.addAll(uiList);
                }
            }

            JSONArray apiArr = root.optJSONArray("apiMessages");
            if (apiArr != null && apiArr.length() > 0) {
                List<JSONObject> apiList = new ArrayList<JSONObject>(apiArr.length());
                for (int i = 0; i < apiArr.length(); i++) {
                    JSONObject o = apiArr.optJSONObject(i);
                    if (o != null) {
                        apiList.add(o);
                    }
                }
                if (!apiList.isEmpty()) {
                    s.apiMessages.addAll(apiList);
                }
            }

            Long latestRev = mLatestSaveRevision != null ? mLatestSaveRevision.get(s.id) : null;
            if (latestRev != null && latestRev.longValue() != Long.MAX_VALUE) {
                s.saveRevision = latestRev.longValue();
            }

            if (mMetaCache != null && (mDeletedSessionIds == null || !mDeletedSessionIds.contains(s.id))) {
                SessionMeta meta = new SessionMeta(s.id, s.title, s.updatedAt, uiCount);
                mMetaCache.put(s.id, new CachedSessionMeta(len, mod, meta));
            }
            return s;
        } catch (Exception e) {
            Log.w(TAG, "Failed to parse session file: " + id, e);
            return null;
        }
    }

    /**
     * Commits an already-loaded session as active in memory with zero disk I/O.
     */
    public synchronized AgentSession activateLoadedSession(AgentSession target) {
        if (target == null || target.id == null) return mActiveSession;
        if (mDeletedSessionIds.contains(target.id)) return mActiveSession;
        mActiveSession = target;
        setActiveSessionIdPref(target.id);
        return mActiveSession;
    }

    private synchronized AgentSession activateFallbackIfNoActive(AgentSession fallback) {
        if (mActiveSession != null) return mActiveSession;
        if (fallback == null || fallback.id == null || mDeletedSessionIds.contains(fallback.id)) {
            return createNewSession();
        }
        mActiveSession = fallback;
        setActiveSessionIdPref(fallback.id);
        return mActiveSession;
    }

    public boolean deleteSession(String sessionId) {
        if (sessionId == null) return false;
        boolean wasActive;
        synchronized (this) {
            mDeletedSessionIds.add(sessionId);
            mLatestSaveRevision.put(sessionId, Long.MAX_VALUE);
            if (mPendingWrites != null) mPendingWrites.remove(sessionId);
            if (mMetaCache != null) mMetaCache.remove(sessionId);
            wasActive = (mActiveSession != null && mActiveSession.id.equals(sessionId));
            if (wasActive) {
                mActiveSession = null;
            }
        }
        File f = new File(mSessionsDir, sessionId + ".json");
        boolean deleted;
        synchronized (mDiskLock) {
            deleted = f.exists() && f.delete();
        }
        if (wasActive) {
            List<SessionMeta> remaining = listSessions();
            AgentSession next = null;
            if (!remaining.isEmpty()) {
                next = loadSessionFromDisk(remaining.get(0).id);
            }
            activateFallbackIfNoActive(next);
        }
        return deleted;
    }

    /**
     * Lists session metadata WITHOUT holding the store monitor. Uses in-flight pending snapshots,
     * an in-memory `(fileLength, lastModified)` cache, and a streaming JSON header reader so
     * listing stays fast even when sessions contain multi-megabyte tool outputs or API histories.
     */
    public List<SessionMeta> listSessions() {
        AgentSession activeSnap = mActiveSession;
        Map<String, SessionMeta> byId = new HashMap<String, SessionMeta>();

        File[] files = mSessionsDir != null ? mSessionsDir.listFiles() : null;
        if (files != null) {
            for (File f : files) {
                if (Thread.currentThread().isInterrupted()) break;
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                if (!name.endsWith(".json")) continue;

                String fileId = name.substring(0, name.length() - 5);
                if (mDeletedSessionIds != null && mDeletedSessionIds.contains(fileId)) continue;

                PendingSessionWrite pending = mPendingWrites != null ? mPendingWrites.get(fileId) : null;
                if (pending != null) {
                    SessionMeta meta = pending.snapshot.toMeta();
                    byId.put(meta.id, meta);
                    continue;
                }

                long len = f.length();
                long mod = f.lastModified();
                CachedSessionMeta cached = mMetaCache != null ? mMetaCache.get(fileId) : null;
                if (cached != null && cached.fileLength == len && cached.lastModified == mod) {
                    byId.put(cached.meta.id, cached.meta);
                    continue;
                }

                SessionMeta meta = readSessionMetaFromFile(f);
                if (meta != null && (mDeletedSessionIds == null || !mDeletedSessionIds.contains(meta.id))) {
                    if (mMetaCache != null) {
                        mMetaCache.put(fileId, new CachedSessionMeta(len, mod, meta));
                    }
                    byId.put(meta.id, meta);
                }
            }
        }

        // Include any in-flight newly created sessions not yet flushed to disk
        if (mPendingWrites != null) {
            for (Map.Entry<String, PendingSessionWrite> entry : mPendingWrites.entrySet()) {
                String sid = entry.getKey();
                if (mDeletedSessionIds != null && mDeletedSessionIds.contains(sid)) continue;
                PendingSessionWrite pending = entry.getValue();
                if (pending != null) {
                    SessionMeta meta = pending.snapshot.toMeta();
                    byId.put(meta.id, meta);
                }
            }
        }

        // Ensure active in-memory session always reflects latest title/timestamp/count
        if (activeSnap != null && activeSnap.id != null
                && (mDeletedSessionIds == null || !mDeletedSessionIds.contains(activeSnap.id))) {
            String title = activeSnap.title != null ? activeSnap.title : "新对话";
            byId.put(activeSnap.id, new SessionMeta(activeSnap.id, title, activeSnap.updatedAt, activeSnap.uiItems.size()));
        }

        List<SessionMeta> list = new ArrayList<SessionMeta>(byId.values());
        Collections.sort(list, new Comparator<SessionMeta>() {
            @Override
            public int compare(SessionMeta a, SessionMeta b) {
                return Long.compare(b.updatedAt, a.updatedAt);
            }
        });
        return list;
    }

    public void saveSession(AgentSession s) {
        if (s == null || s.id == null) return;
        final String sid = s.id;
        final SessionWriteSnapshot snap;
        final File f;
        final long rev;
        synchronized (this) {
            if (mDeletedSessionIds.contains(sid)) {
                return;
            }
            s.updatedAt = System.currentTimeMillis();
            Long prevLatest = mLatestSaveRevision.get(sid);
            long baseRev = (prevLatest != null && prevLatest.longValue() != Long.MAX_VALUE
                    && prevLatest.longValue() > s.saveRevision)
                ? prevLatest.longValue()
                : s.saveRevision;
            rev = baseRev + 1L;
            s.saveRevision = rev;
            mLatestSaveRevision.put(sid, rev);
            snap = new SessionWriteSnapshot(s);
            if (mPendingWrites != null) {
                mPendingWrites.put(sid, new PendingSessionWrite(rev, snap));
            }
            f = new File(mSessionsDir, sid + ".json");
        }
        Runnable writeTask = new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (mDiskLock) {
                        Long latest = mLatestSaveRevision.get(sid);
                        if (mDeletedSessionIds.contains(sid) || (latest != null && rev < latest.longValue())) {
                            return;
                        }
                        try {
                            String jsonText = encodeSnapshotJson(snap).toString();
                            AcidIo.writeFileUtf8(f, jsonText);
                            if (mMetaCache != null && !mDeletedSessionIds.contains(sid)) {
                                mMetaCache.put(sid, new CachedSessionMeta(f.length(), f.lastModified(), snap.toMeta()));
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Failed to persist session " + sid, e);
                        }
                    }
                } finally {
                    if (mPendingWrites != null) {
                        PendingSessionWrite cur = mPendingWrites.get(sid);
                        if (cur != null && cur.revision == rev) {
                            mPendingWrites.remove(sid, cur);
                        }
                    }
                }
            }
        };
        if (AcidAsync.isMainThread()) {
            AcidAsync.runSerialized(writeTask);
        } else {
            writeTask.run();
        }
    }

    public synchronized void saveActiveSession() {
        saveSession(mActiveSession);
    }

    private static String truncateUtf8ToMaxBytes(String text, int maxBytes) {
        if (text == null || maxBytes <= 0) return text;
        if (text.length() * 3L <= maxBytes) {
            return text;
        }
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length <= maxBytes) {
            return text;
        }
        String suffix = "\n...[Tool result truncated at 64KB on disk, original " + utf8.length + " bytes]";
        byte[] suffixBytes = suffix.getBytes(StandardCharsets.UTF_8);
        if (suffixBytes.length >= maxBytes) {
            return new String(utf8, 0, maxBytes, StandardCharsets.UTF_8);
        }
        int limit = maxBytes - suffixBytes.length;
        while (limit > 0 && (utf8[limit] & 0xC0) == 0x80) {
            limit--;
        }
        return new String(utf8, 0, limit, StandardCharsets.UTF_8) + suffix;
    }

    public synchronized void updateTitleIfDefault(String firstUserPrompt) {
        if (mActiveSession == null || firstUserPrompt == null) return;
        String clean = firstUserPrompt.replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return;
        if ("新对话".equals(mActiveSession.title) || mActiveSession.title == null || mActiveSession.title.isEmpty()) {
            mActiveSession.title = clean.length() > 22 ? clean.substring(0, 22) + "..." : clean;
            saveActiveSession();
        }
    }

    private static JSONObject encodeSnapshotJson(SessionWriteSnapshot snap) {
        JSONObject root = new JSONObject();
        try {
            root.put("id", snap.id);
            root.put("title", snap.title);
            root.put("createdAt", snap.createdAt);
            root.put("updatedAt", snap.updatedAt);
            root.put("lastPromptTokens", snap.lastPromptTokens);
            root.put("lastCompletionTokens", snap.lastCompletionTokens);
            root.put("lastTotalTokens", snap.lastTotalTokens);
            root.put("lastCachedTokens", snap.lastCachedTokens);
            // Written before uiItems/apiMessages so readSessionMetaFromFile exits after the header.
            root.put("uiItemCount", snap.uiItems.size());

            JSONArray uiArr = new JSONArray();
            for (int i = 0; i < snap.uiItems.size(); i++) {
                uiArr.put(snap.uiItems.get(i).toJson());
            }
            root.put("uiItems", uiArr);

            JSONArray apiArr = new JSONArray();
            int n = snap.apiMessages.size();
            for (int i = 0; i < n; i++) {
                JSONObject msg = snap.apiMessages.get(i);
                Object rawContent = msg.opt("content");
                if (rawContent instanceof String) {
                    String c = (String) rawContent;
                    if (c.length() > 65536) {
                        JSONObject copy = new JSONObject(msg.toString());
                        copy.put("content", c.substring(0, 32768) + "\n...[Content truncated at 32KB on disk]...\n" + c.substring(c.length() - 8192));
                        apiArr.put(copy);
                    } else {
                        apiArr.put(msg);
                    }
                } else if (rawContent instanceof JSONArray) {
                    JSONArray parts = (JSONArray) rawContent;
                    if (parts.toString().length() > 98304) {
                        JSONObject copy = new JSONObject(msg.toString());
                        JSONArray compactParts = new JSONArray();
                        for (int p = 0; p < parts.length(); p++) {
                            JSONObject part = parts.optJSONObject(p);
                            if (part != null && "image_url".equals(part.optString("type"))) {
                                JSONObject note = new JSONObject();
                                note.put("type", "text");
                                note.put("text", "[Attached image omitted on disk]");
                                compactParts.put(note);
                            } else if (part != null) {
                                compactParts.put(part);
                            }
                        }
                        copy.put("content", compactParts);
                        apiArr.put(copy);
                    } else {
                        apiArr.put(msg);
                    }
                } else {
                    apiArr.put(msg);
                }
            }
            root.put("apiMessages", apiArr);
        } catch (Exception e) {
            Log.w(TAG, "Failed to encode session snapshot " + (snap != null ? snap.id : "?"), e);
        }
        return root;
    }

    static SessionMeta readSessionMetaFromFile(File f) {
        return SessionMetaScanner.readFromFile(f);
    }
}
