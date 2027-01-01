package com.ztesfyfi.ime;

import android.content.SharedPreferences;
import android.os.Handler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 用户自造词（ARCHITECTURE 第 5 层「个人数据」）：
 * 词 → 带音节空格的拼音。解析放在独立后台线程，连续的偏好变更会取消旧任务，
 * 只应用最新快照；「清空」不进队列，立即生效。
 */
final class UserWordsStore {

    /** 自造词上限，超了先丢最早收的。 */
    static final int MAX_ENTRIES = UserDictionary.MAX_ENTRIES;
    static final String PREF_KEY = "user_words";

    interface Listener {
        /** 服务还活着（未被销毁）。 */
        boolean serviceAlive();

        /** 当前主词库（volatile，可能整体替换）。 */
        Dictionary dictionary();

        /** 新词库已在主线程应用完毕，调用端刷新候选。 */
        void onUserWordsApplied();
    }

    private final SharedPreferences prefs;
    private final Handler uiHandler;
    private final Listener listener;

    private final ThreadPoolExecutor loadExecutor = new ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(),
            r -> new Thread(r, "MyIME-UserWords"));
    private final AtomicLong loadRequestId = new AtomicLong();
    private volatile Future<?> activeLoadTask;
    /** Avoid reparsing our own canonical SharedPreferences write-back. */
    private volatile String lastAppliedRaw;

    /** 用户自造词：词 → 编码。渲染与造词读这份 map，替换走 {@link #load()}。 */
    final LinkedHashMap<String, UserDictionary.Entry> entries = new LinkedHashMap<>();

    UserWordsStore(SharedPreferences prefs, Handler uiHandler, Listener listener) {
        this.prefs = prefs;
        this.uiHandler = uiHandler;
        this.listener = listener;
    }

    String lastApplied() {
        return lastAppliedRaw;
    }

    void load() {
        final String raw = prefs == null ? "" : prefs.getString(PREF_KEY, "");
        final long requestId = loadRequestId.incrementAndGet();

        // 新快照到来时取消旧任务，并清理尚未开始的过期任务，避免连续编辑堆积解析。
        Future<?> previousTask = activeLoadTask;
        if (previousTask != null) previousTask.cancel(true);
        loadExecutor.purge();

        // 清空操作必须即时生效：不把「清空后旧候选」窗口交给后台线程。
        if (raw.isEmpty()) {
            activeLoadTask = null;
            apply(requestId, new LinkedHashMap<>(), raw);
            return;
        }

        try {
            activeLoadTask = loadExecutor.submit(() -> {
                final LinkedHashMap<String, UserDictionary.Entry> parsed;
                try {
                    // 兼容旧两列格式；解析/校验/权重规范化全部放在后台线程。
                    parsed = UserDictionary.parse(raw, null);
                } catch (RuntimeException error) {
                    android.util.Log.e("MyIME", "自造词解析失败，保留当前词库", error);
                    return;
                }
                if (Thread.currentThread().isInterrupted()
                        || requestId != loadRequestId.get()) return;
                uiHandler.post(() -> apply(requestId, parsed, raw));
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 服务销毁期间不再接受加载任务。
        }
    }

    private void apply(long requestId,
            LinkedHashMap<String, UserDictionary.Entry> replacement,
            String sourceRaw) {
        if (!listener.serviceAlive() || requestId != loadRequestId.get()) return;
        List<UserDictionary.Entry> previous = new ArrayList<>(entries.values());
        entries.clear();
        entries.putAll(replacement);

        // Dictionary 在单个同步临界区内替换整批词，查询不会观察到半更新状态。
        UserDictionary.replaceRuntimeEntries(listener.dictionary(), previous, entries.values());

        String canonical = UserDictionary.serialize(entries.values());
        if (prefs != null && !canonical.equals(sourceRaw)) {
            lastAppliedRaw = canonical;
            prefs.edit().putString(PREF_KEY, canonical).apply();
        } else {
            lastAppliedRaw = canonical;
        }
        activeLoadTask = null;
        listener.onUserWordsApplied();
    }

    void save() {
        String canonical = UserDictionary.serialize(entries.values());
        lastAppliedRaw = canonical;
        prefs.edit().putString(PREF_KEY, canonical).apply();
    }

    /** 服务销毁：作废在途任务并关闭解析线程。 */
    void shutdown() {
        loadRequestId.incrementAndGet();
        Future<?> pendingTask = activeLoadTask;
        if (pendingTask != null) pendingTask.cancel(true);
        activeLoadTask = null;
        loadExecutor.shutdownNow();
    }
}
