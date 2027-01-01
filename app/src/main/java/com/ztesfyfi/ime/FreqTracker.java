package com.ztesfyfi.ime;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;

/**
 * 用户动态词频 + 降权词（ARCHITECTURE 第 5 层「个人数据」）。
 * 词库排序只读 {@link #model()} / {@link #snapshot()} 两个视图；
 * 写入只有 bump 和 downrank 两个入口。落盘攒 1.2 秒批量写，
 * 格式与旧版本保持兼容（老版本只认次数那份 JSON）。
 */
final class FreqTracker {

    /** 词频最多记到这么多次，再多也没区分意义。 */
    private static final int FREQ_MAX = 99;
    /** 降权词的候选惩罚值。 */
    private static final int DOWNRANK_PENALTY = 12000;

    private static final String KEY_COUNTS = "user_freq";
    private static final String KEY_TIMES = "user_freq_time";
    private static final String KEY_DOWNRANKED = "downranked_words";

    /** 延迟执行注入：生产用主线程 Handler，测试可以手动触发攒批落盘。 */
    interface DelayedRun {
        void postDelayed(Runnable task, long delayMillis);
    }

    private final StringPrefs prefs;
    private final DelayedRun delayedRun;
    /** 词 → 上屏次数。 */
    private final HashMap<String, Integer> counts = new HashMap<>();
    /** 词 → 最后一次上屏时间（毫秒）。排序时按它做衰减，老词自动让位。 */
    private final HashMap<String, Long> times = new HashMap<>();
    private final HashSet<String> downranked = new HashSet<>();
    /** 有改动还没落盘（每按一个字都写一次 JSON 太亏，攒一下再写）。 */
    private boolean dirty = false;
    private boolean savePending = false;

    FreqTracker(StringPrefs prefs, DelayedRun delayedRun) {
        this.prefs = prefs;
        this.delayedRun = delayedRun;
    }

    /** 读取次数 + 最后使用时间两份 JSON。 */
    void load() {
        counts.clear();
        times.clear();
        String raw = prefs.get(KEY_COUNTS, "");
        if (!raw.isEmpty()) {
            try {
                JSONObject obj = new JSONObject(raw);
                Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    counts.put(k, obj.getInt(k));
                }
            } catch (JSONException ignored) {
            }
        }
        String stamped = prefs.get(KEY_TIMES, "");
        if (!stamped.isEmpty()) {
            try {
                JSONObject obj = new JSONObject(stamped);
                Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    times.put(k, obj.getLong(k));
                }
            } catch (JSONException ignored) {
            }
        }
    }

    /** 读取降权词列表（JSON 数组）。 */
    void loadDownranked() {
        downranked.clear();
        String raw = prefs.get(KEY_DOWNRANKED, "");
        if (raw.isEmpty()) return;
        try {
            JSONArray values = new JSONArray(raw);
            for (int i = 0; i < values.length(); i++) {
                String word = values.optString(i, "");
                if (!word.isEmpty()) downranked.add(word);
            }
        } catch (JSONException ignored) {
        }
    }

    /** 写盘：次数和最后使用时间各一份 JSON（老版本只认次数，格式保持兼容）。 */
    void flush() {
        JSONObject obj = new JSONObject();
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        JSONObject stamped = new JSONObject();
        for (java.util.Map.Entry<String, Long> e : times.entrySet()) {
            try {
                stamped.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        java.util.Map<String, String> both = new java.util.LinkedHashMap<>();
        both.put(KEY_COUNTS, obj.toString());
        both.put(KEY_TIMES, stamped.toString());
        prefs.putAll(both);
        dirty = false;
    }

    /** 键盘收起时把攒着的改动落一次盘。 */
    void flushIfDirty() {
        if (dirty) flush();
    }

    boolean isDirty() {
        return dirty;
    }

    /** 交给词库的实时「打字习惯」视图：次数 + 最后一次时间 + 降权。 */
    Dictionary.Freq model() {
        return new Dictionary.Freq() {
            @Override
            public int count(String word) {
                Integer n = counts.get(word);
                return n == null ? 0 : n;
            }

            @Override
            public long lastUsed(String word) {
                Long t = times.get(word);
                return t == null ? 0 : t;
            }

            @Override
            public int penalty(String word) {
                return downranked.contains(word) ? DOWNRANK_PENALTY : 0;
            }
        };
    }

    /** 异步候选查询用的只读快照：查询期间词频再变也不影响这次排序。 */
    Dictionary.Freq snapshot() {
        final HashMap<String, Integer> countCopy = new HashMap<>(counts);
        final HashMap<String, Long> timeCopy = new HashMap<>(times);
        final HashSet<String> penaltyCopy = new HashSet<>(downranked);
        return new Dictionary.Freq() {
            @Override public int count(String word) {
                Integer value = countCopy.get(word);
                return value == null ? 0 : value;
            }
            @Override public long lastUsed(String word) {
                Long value = timeCopy.get(word);
                return value == null ? 0L : value;
            }
            @Override public int penalty(String word) {
                return penaltyCopy.contains(word) ? DOWNRANK_PENALTY : 0;
            }
        };
    }

    /** 记录一次实际上屏（调用端负责敏感字段/中文词等门禁）。 */
    void bump(String word) {
        int n = counts.containsKey(word) ? counts.get(word) : 0;
        if (n < FREQ_MAX) counts.put(word, Math.min(FREQ_MAX, n + 1));
        times.put(word, System.currentTimeMillis());
        dirty = true;
        scheduleSave();
    }

    void downrank(String word) {
        if (word == null || word.isEmpty()) return;
        downranked.add(word);
        saveDownranked();
    }

    private void saveDownranked() {
        JSONArray values = new JSONArray();
        for (String word : downranked) values.put(word);
        prefs.put(KEY_DOWNRANKED, values.toString());
    }

    /** 攒 1.2 秒再写一次盘：连打一串字时不必每个字都序列化整个词频表。 */
    private void scheduleSave() {
        if (savePending) return;
        savePending = true;
        delayedRun.postDelayed(() -> {
            savePending = false;
            if (dirty) flush();
        }, 1200);
    }
}
