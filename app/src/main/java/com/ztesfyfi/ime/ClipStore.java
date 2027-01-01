package com.ztesfyfi.ime;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 剪贴板历史 + 置顶（ARCHITECTURE 第 5 层「个人数据」）。
 * 置顶的条目永远排在最前；其余按捕获时间倒序。落盘格式与旧版本一致。
 */
final class ClipStore {

    static final int CLIP_LIMIT = 200;
    private static final String KEY_HISTORY = "clip_history";
    private static final String KEY_PINNED = "clip_pinned";

    private final SharedPreferences prefs;
    /** 历史（含置顶），置顶在最前。渲染端只读，写入一律走本类方法。 */
    final List<String> history = new ArrayList<>();
    final LinkedHashSet<String> pinned = new LinkedHashSet<>();

    ClipStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void load() {
        history.clear();
        pinned.clear();
        for (String value : prefs.getString(KEY_PINNED, "").split("\n")) {
            if (!value.isEmpty()) pinned.add(value);
        }
        String raw = prefs.getString(KEY_HISTORY, "");
        if (raw.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                history.add(arr.getString(i));
            }
        } catch (org.json.JSONException ignored) {
        }
        reorder();
    }

    void save() {
        JSONArray arr = new JSONArray();
        for (String s : history) arr.put(s);
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply();
    }

    void savePinned() {
        prefs.edit().putString(KEY_PINNED, TextUtils.join("\n", pinned)).apply();
    }

    /** 置顶的排前面，其余保持原有相对顺序。 */
    void reorder() {
        List<String> ordered = new ArrayList<>();
        for (String value : pinned) if (history.contains(value)) ordered.add(value);
        for (String value : history) if (!pinned.contains(value)) ordered.add(value);
        history.clear();
        history.addAll(ordered);
    }

    /** 清空全部记录，置顶一并清除。 */
    void clear() {
        history.clear();
        pinned.clear();
        prefs.edit().remove(KEY_PINNED).apply();
        save();
    }

    void remove(String value) {
        history.remove(value);
        pinned.remove(value);
    }

    void setPinned(String value, boolean pin) {
        if (pin) pinned.add(value);
        else pinned.remove(value);
    }

    /**
     * 捕获一段新文本：去重后插入（置顶条目之后），超限从尾部丢弃。
     * @return 内容是否有变化（调用端据此决定要不要重建剪贴板页）。
     */
    boolean capture(String s) {
        history.remove(s);
        if (pinned.contains(s)) {
            reorder();
        } else {
            history.add(pinned.size(), s);
        }
        while (history.size() > CLIP_LIMIT) {
            history.remove(history.size() - 1);
        }
        save();
        return true;
    }
}
