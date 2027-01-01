package com.ztesfyfi.ime;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * 最近用过的符号 / 表情（ARCHITECTURE 第 5 层「个人数据」）。
 * 点过的条目插到最前，超出上限从尾部丢弃；落盘格式与旧版本保持一致：
 * 符号用 \u0001 分隔，表情用空格分隔。
 */
final class RecentSymbolsStore {

    private static final int SYMBOL_LIMIT = 30;
    private static final int EMOJI_LIMIT = 60;
    private static final String KEY_SYMBOLS = "recent_symbols";
    private static final String KEY_EMOJIS = "recent_emojis";

    private final SharedPreferences prefs;
    /** 最近符号，最前是最新点的。渲染端只读，写入一律走 noteSymbol。 */
    final List<String> symbols = new ArrayList<>();
    /** 最近表情，最前是最新点的。 */
    final List<String> emojis = new ArrayList<>();

    RecentSymbolsStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    void loadSymbols() {
        symbols.clear();
        String raw = prefs.getString(KEY_SYMBOLS, "");
        if (raw.isEmpty()) return;
        for (String s : raw.split("\u0001")) {
            if (!s.isEmpty() && !symbols.contains(s)) symbols.add(s);
        }
    }

    void saveSymbols() {
        StringBuilder sb = new StringBuilder();
        for (String s : symbols) {
            if (sb.length() > 0) sb.append('\u0001');
            sb.append(s);
        }
        prefs.edit().putString(KEY_SYMBOLS, sb.toString()).apply();
    }

    /** 点过的符号插到最前，最多留 30 个；下次打开符号页就在「常用」第一排。 */
    void noteSymbol(String sym) {
        if (sym == null || sym.isEmpty()) return;
        symbols.remove(sym);
        symbols.add(0, sym);
        while (symbols.size() > SYMBOL_LIMIT) {
            symbols.remove(symbols.size() - 1);
        }
        saveSymbols();
    }

    void loadEmojis() {
        emojis.clear();
        String raw = prefs.getString(KEY_EMOJIS, "");
        if (raw == null || raw.isEmpty()) return;
        for (String item : raw.split(" ")) {
            if (!item.isEmpty() && !emojis.contains(item)) {
                emojis.add(item);
                if (emojis.size() >= EMOJI_LIMIT) break;
            }
        }
    }

    void noteEmoji(String emoji) {
        if (emoji == null || emoji.isEmpty()) return;
        emojis.remove(emoji);
        emojis.add(0, emoji);
        while (emojis.size() > EMOJI_LIMIT) {
            emojis.remove(emojis.size() - 1);
        }
        prefs.edit().putString(KEY_EMOJIS, String.join(" ", emojis)).apply();
    }
}
