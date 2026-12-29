package com.ztesfyfi.ime;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** U 模式：按汉字 IDS 结构对应的部件拼音检索。 */
final class UModeDictionary {
    private final Map<Character, List<Dictionary.Entry>> buckets = new HashMap<>();

    static UModeDictionary load(Context context) {
        UModeDictionary result = new UModeDictionary();
        try (InputStream in = context.getAssets().open("u_components.tsv");
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = reader.readLine()) != null) {
                int first = line.indexOf('\t');
                int second = first < 0 ? -1 : line.indexOf('\t', first + 1);
                if (first <= 0 || second <= first + 1) continue;
                String code = line.substring(0, first).trim();
                String word = line.substring(first + 1, second);
                if (code.isEmpty() || word.isEmpty()) continue;
                int weight = 1;
                try { weight = Integer.parseInt(line.substring(second + 1).trim()); }
                catch (NumberFormatException ignored) { }
                Dictionary.Entry entry = new Dictionary.Entry(code, word,
                        Math.max(1, weight), code, 0);
                List<Dictionary.Entry> bucket = result.buckets.get(code.charAt(0));
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    result.buckets.put(code.charAt(0), bucket);
                }
                bucket.add(entry);
            }
            // 词库启动时只排序一次。输入过程中按已排序桶扫描，避免每次按键
            // 都重新对精确码和前缀候选排序。
            for (List<Dictionary.Entry> bucket : result.buckets.values()) {
                bucket.sort((a, b) -> {
                    int byWeight = Integer.compare(b.weight, a.weight);
                    if (byWeight != 0) return byWeight;
                    int byWord = a.word.compareTo(b.word);
                    return byWord != 0 ? byWord : a.code.compareTo(b.code);
                });
            }
        } catch (Exception ignored) {
            // Missing asset leaves U mode safely empty; normal pinyin remains available.
        }
        return result;
    }

    List<Dictionary.Entry> lookup(String input) {
        List<Dictionary.Entry> out = new ArrayList<>();
        if (input == null || input.isEmpty()) return out;
        List<Dictionary.Entry> bucket = buckets.get(input.charAt(0));
        if (bucket == null) return out;
        List<Dictionary.Entry> exact = new ArrayList<>();
        List<Dictionary.Entry> prefix = new ArrayList<>();
        // Each bucket is already sorted by weight, so both result lists inherit
        // ranking order and need no per-keystroke sort.
        for (Dictionary.Entry entry : bucket) {
            if (entry.code.equals(input)) exact.add(entry);
            else if (entry.code.startsWith(input)) prefix.add(entry);
        }
        for (Dictionary.Entry entry : exact) {
            if (out.size() >= 240) break;
            out.add(entry);
        }
        for (Dictionary.Entry entry : prefix) {
            if (out.size() >= 240) break;
            if (!containsWord(out, entry.word)) out.add(entry);
        }
        return out;
    }

    int size() {
        int count = 0;
        for (List<Dictionary.Entry> entries : buckets.values()) count += entries.size();
        return count;
    }

    private static boolean containsWord(List<Dictionary.Entry> entries, String word) {
        for (Dictionary.Entry entry : entries) if (entry.word.equals(word)) return true;
        return false;
    }
}
