package com.ztesfyfi.ime;

import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 常用语（ARCHITECTURE 第 5 层「个人数据」）：
 * 手动收藏的列表 + 自动学习计数 + 置顶标记，三份数据分开落盘。
 */
final class PhraseStore {

    static final int PHRASE_LIMIT = 200;
    private static final String KEY_PHRASES = "phrases";
    private static final String KEY_PINNED = "pinned_phrases";
    private static final String KEY_COUNTS = "phrase_counts";

    private final SharedPreferences prefs;
    /** 自动学习：连续上屏内容的出现次数。渲染端只读，写入走 noteCount。 */
    final HashMap<String, Integer> counts = new HashMap<>();
    final LinkedHashSet<String> pinned = new LinkedHashSet<>();

    PhraseStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void loadCounts() {
        counts.clear();
        String raw = prefs.getString(KEY_COUNTS, "");
        if (raw.isEmpty()) return;
        try {
            org.json.JSONObject obj = new org.json.JSONObject(raw);
            java.util.Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                counts.put(k, obj.getInt(k));
            }
        } catch (org.json.JSONException ignored) {
        }
    }

    void saveCounts() {
        org.json.JSONObject obj = new org.json.JSONObject();
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (org.json.JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_COUNTS, obj.toString()).apply();
    }

    void loadPinned() {
        pinned.clear();
        String raw = prefs.getString(KEY_PINNED, "");
        for (String phrase : raw.split("\n")) {
            if (!phrase.isEmpty()) pinned.add(phrase);
        }
    }

    void savePinned() {
        prefs.edit().putString(KEY_PINNED, TextUtils.join("\n", pinned)).apply();
    }

    void clearCounts() {
        counts.clear();
    }

    void clearPinned() {
        pinned.clear();
    }

    List<String> loadPhrases() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(KEY_PHRASES, "");
        for (String line : raw.split("\n")) {
            String s = line.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    void savePhrases(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (s == null || s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(s.trim());
        }
        prefs.edit().putString(KEY_PHRASES, sb.toString()).apply();
    }

    /** 收录一条：置顶列表最前，超限从尾部丢；首次见到记一次计数。 */
    void add(String s) {
        if (s == null || s.trim().isEmpty()) return;
        String v = s.trim();
        if (!counts.containsKey(v)) counts.put(v, 1);
        List<String> list = loadPhrases();
        list.remove(v);
        list.add(0, v);
        while (list.size() > PHRASE_LIMIT) list.remove(list.size() - 1);
        savePhrases(list);
    }

    void remove(String s) {
        List<String> list = loadPhrases();
        list.remove(s);
        savePhrases(list);
        pinned.remove(s);
        savePinned();
    }

    /**
     * 自动学习记一次：次数 +1 并立刻落盘（每次上屏才算一次，量不大）。
     * @return 计数后的最新次数。
     */
    int noteCount(String s) {
        int n = counts.containsKey(s) ? counts.get(s) : 0;
        n++;
        counts.put(s, n);
        saveCounts();
        return n;
    }

    /** @return 切换后的置顶状态（true = 现在是置顶）。 */
    boolean togglePinned(String s) {
        if (pinned.contains(s)) {
            pinned.remove(s);
            return false;
        }
        pinned.add(s);
        return true;
    }
}
