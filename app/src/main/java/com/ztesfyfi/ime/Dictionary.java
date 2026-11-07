package com.ztesfyfi.ime;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 词库：assets 里的 TSV（编码 TAB 词条 TAB 权重），按输入码前缀匹配。 */
public class Dictionary {

    public static class Entry {
        public final String code;
        public final String word;
        public final int weight;

        Entry(String code, String word, int weight) {
            this.code = code;
            this.word = word;
            this.weight = weight;
        }
    }

    private final List<Entry> pinyin = new ArrayList<>();
    private final List<Entry> stroke = new ArrayList<>();
    private final List<Entry> wubi = new ArrayList<>();
    /** 拼音全拼对应的九宫格数字串，和 pinyin 下标一一对应，避免每次击键重算。 */
    private String[] t9Codes;

    public static Dictionary load(Context ctx) {
        Dictionary d = new Dictionary();
        d.read(ctx, "pinyin_words.tsv", d.pinyin);
        d.read(ctx, "stroke_words.tsv", d.stroke);
        d.read(ctx, "wubi_words.tsv", d.wubi);
        d.t9Codes = new String[d.pinyin.size()];
        for (int i = 0; i < d.pinyin.size(); i++) {
            d.t9Codes[i] = toT9(d.pinyin.get(i).code);
        }
        return d;
    }

    private void read(Context ctx, String file, List<Entry> out) {
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(ctx.getAssets().open(file), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", 3);
                if (p.length < 2 || p[0].isEmpty() || p[1].isEmpty()) continue;
                int weight = 0;
                if (p.length > 2) {
                    try {
                        weight = Integer.parseInt(p[2].trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
                out.add(new Entry(p[0], p[1], weight));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** '?' 是任意笔画通配符；等长精确码优先，再按权重降序，最多 24 个候选。 */
    public List<Entry> lookup(String mode, String input) {
        return lookup(mode, input, null);
    }

    /** freq 是用户动态词频：打过 3 次以上的字直接置顶，其余按权重 + 次数加分。 */
    public List<Entry> lookup(String mode, String input, Map<String, Integer> freq) {
        List<Entry> hot = new ArrayList<>();
        List<Entry> exact = new ArrayList<>();
        List<Entry> longer = new ArrayList<>();
        if (input == null || input.isEmpty()) return hot;
        if ("pinyin9".equals(mode)) return lookupT9(input, freq);
        List<Entry> src;
        if ("stroke".equals(mode)) src = stroke;
        else if ("wubi".equals(mode)) src = wubi;
        else src = pinyin;
        for (Entry e : src) {
            if (!matches(e.code, input)) continue;
            if (userCount(e.word, freq) >= 3) hot.add(e);
            else if (e.code.length() == input.length()) exact.add(e);
            else longer.add(e);
        }
        if (freq != null) {
            hot.sort((a, b) -> Integer.compare(
                    userCount(b.word, freq), userCount(a.word, freq)));
        }
        java.util.Comparator<Entry> byWeight =
                (a, b) -> Integer.compare(score(b, freq), score(a, freq));
        Collections.sort(exact, byWeight);
        Collections.sort(longer, byWeight);
        hot.addAll(exact);
        hot.addAll(longer);
        // 同一个字/词可能有多个编码（笔画笔顺差异），候选里只保留一次、取权重最高的
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : hot) {
            if (seen.add(e.word)) out.add(e);
            if (out.size() >= 24) break;
        }
        return out;
    }

    /** 拼音九键：数字串按全拼的九宫格编码做前缀匹配。 */
    private List<Entry> lookupT9(String digits, Map<String, Integer> freq) {
        List<Entry> hot = new ArrayList<>();
        List<Entry> exact = new ArrayList<>();
        List<Entry> longer = new ArrayList<>();
        if (digits == null || digits.isEmpty() || t9Codes == null) return hot;
        for (int i = 0; i < t9Codes.length; i++) {
            String code = t9Codes[i];
            if (code == null || code.length() < digits.length()
                    || !code.startsWith(digits)) continue;
            Entry e = pinyin.get(i);
            if (userCount(e.word, freq) >= 3) hot.add(e);
            else if (code.length() == digits.length()) exact.add(e);
            else longer.add(e);
        }
        if (freq != null) {
            hot.sort((a, b) -> Integer.compare(
                    userCount(b.word, freq), userCount(a.word, freq)));
        }
        java.util.Comparator<Entry> byWeight =
                (a, b) -> Integer.compare(score(b, freq), score(a, freq));
        Collections.sort(exact, byWeight);
        Collections.sort(longer, byWeight);
        hot.addAll(exact);
        hot.addAll(longer);
        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : hot) {
            if (seen.add(e.word)) out.add(e);
            if (out.size() >= 24) break;
        }
        return out;
    }

    /** 全拼 → 九宫格数字：abc=2 def=3 ghi=4 jkl=5 mno=6 pqrs=7 tuv=8 wxyz=9。 */
    static String toT9(String pinyin) {
        StringBuilder sb = new StringBuilder(pinyin.length());
        for (int i = 0; i < pinyin.length(); i++) {
            char c = Character.toLowerCase(pinyin.charAt(i));
            if (c >= 'a' && c <= 'c') sb.append('2');
            else if (c >= 'd' && c <= 'f') sb.append('3');
            else if (c >= 'g' && c <= 'i') sb.append('4');
            else if (c >= 'j' && c <= 'l') sb.append('5');
            else if (c >= 'm' && c <= 'o') sb.append('6');
            else if (c >= 'p' && c <= 's') sb.append('7');
            else if (c >= 't' && c <= 'v') sb.append('8');
            else if (c >= 'w' && c <= 'z') sb.append('9');
            else if (c == 'v') sb.append('8');
            else sb.append('0');
        }
        return sb.toString();
    }

    private static int userCount(String word, Map<String, Integer> freq) {
        if (freq == null || !freq.containsKey(word)) return 0;
        return Math.min(freq.get(word), 20);
    }

    private static int score(Entry e, Map<String, Integer> freq) {
        return e.weight + userCount(e.word, freq) * 500;
    }

    /** 上屏后的联想词：找以 word 开头的更长词条，返回剩余部分，按词频排序。 */
    public List<String> associate(String word) {
        return associate(word, null);
    }

    /** 带用户词频的联想：点得多的联想词排前面（整词 = word + 剩余部分）。 */
    public List<String> associate(String word, Map<String, Integer> freq) {
        List<String> result = new ArrayList<>();
        if (word == null || word.isEmpty()) return result;
        List<Map.Entry<String, Integer>> hits = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : pinyin) {
            String w = e.word;
            if (w.length() > word.length() && w.length() <= word.length() + 6
                    && w.startsWith(word)) {
                String rest = w.substring(word.length());
                if (seen.add(rest)) {
                    hits.add(new AbstractMap.SimpleEntry<>(rest, e.weight));
                }
            }
        }
        hits.sort((a, b) -> {
            int ca = userCount(word + a.getKey(), freq);
            int cb = userCount(word + b.getKey(), freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.getValue(), a.getValue());
        });
        for (int i = 0; i < Math.min(18, hits.size()); i++) {
            result.add(hits.get(i).getKey());
        }
        return result;
    }

    private static boolean matches(String code, String input) {
        if (input.length() > code.length()) return false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '?') continue;
            if (code.charAt(i) != c) return false;
        }
        return true;
    }
}
