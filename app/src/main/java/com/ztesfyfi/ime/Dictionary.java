package com.ztesfyfi.ime;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 词库：assets 里的 TSV（音节用空格分开的拼音 TAB 词条 TAB 权重）。
 *
 * 拼音支持三种查法：
 *   1. 全拼：nihao → 你好（前缀匹配，边打边出）
 *   2. 简拼：nh / jntt → 你好 / 今天天天（取每个音节的声母）
 *   3. 纠错：zh/z、ch/c、sh/s、in/ing、en/eng、an/ang 模糊匹配，
 *      再不行按编辑距离 1 兜底（打错一个字母也能出）
 *
 * 条目按首字母分桶，每次击键只扫一个桶（几千条），不会拖慢键盘。
 */
public class Dictionary {

    /** 打够这么多次的词直接提到最前。 */
    private static final int HOT_MIN = 2;

    public static class Entry {
        public final String code;   // 无空格全拼
        public final String word;
        public final int weight;
        public final String abbr;   // 每个音节的声母，如 ni hao → nh

        Entry(String code, String word, int weight, String abbr) {
            this.code = code;
            this.word = word;
            this.weight = weight;
            this.abbr = abbr;
        }
    }

    private final List<Entry> pinyin = new ArrayList<>();
    private final List<Entry> stroke = new ArrayList<>();
    private final List<Entry> wubi = new ArrayList<>();
    private final Map<Character, List<Entry>> pinyinBuckets = new HashMap<>();
    /** 联想用：按词的首字分桶，上屏时只扫一个桶。 */
    private final Map<Character, List<Entry>> wordBuckets = new HashMap<>();
    private final Map<Character, List<Entry>> strokeBuckets = new HashMap<>();
    private final Map<Character, List<Entry>> wubiBuckets = new HashMap<>();
    /** 拼音全拼对应的九宫格数字串，和 pinyin 下标一一对应，避免每次击键重算。 */
    private String[] t9Codes;

    public static Dictionary load(Context ctx) {
        Dictionary d = new Dictionary();
        d.read(ctx, "pinyin_words.tsv", d.pinyin, true);
        d.read(ctx, "stroke_words.tsv", d.stroke, false);
        d.read(ctx, "wubi_words.tsv", d.wubi, false);
        d.bucket(d.pinyin, d.pinyinBuckets);
        for (Entry e : d.pinyin) {
            if (e.word.isEmpty()) continue;
            char c = e.word.charAt(0);
            List<Entry> list = d.wordBuckets.get(c);
            if (list == null) {
                list = new ArrayList<>();
                d.wordBuckets.put(c, list);
            }
            list.add(e);
        }
        d.bucket(d.stroke, d.strokeBuckets);
        d.bucket(d.wubi, d.wubiBuckets);
        d.t9Codes = new String[d.pinyin.size()];
        for (int i = 0; i < d.pinyin.size(); i++) {
            d.t9Codes[i] = toT9(d.pinyin.get(i).code);
        }
        return d;
    }

    private void bucket(List<Entry> src, Map<Character, List<Entry>> out) {
        for (Entry e : src) {
            if (e.code.isEmpty()) continue;
            char c = e.code.charAt(0);
            List<Entry> list = out.get(c);
            if (list == null) {
                list = new ArrayList<>();
                out.put(c, list);
            }
            list.add(e);
        }
    }

    private void read(Context ctx, String file, List<Entry> out, boolean withAbbr) {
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
                String raw = p[0].trim();
                String code = raw.replace(" ", "");
                String abbr;
                if (withAbbr && raw.indexOf(' ') > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (String s : raw.split(" ")) {
                        if (!s.isEmpty()) sb.append(s.charAt(0));
                    }
                    abbr = sb.toString();
                } else {
                    abbr = code;   // 没有音节信息的条目只能全拼匹配
                }
                out.add(new Entry(code, p[1], weight, abbr));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** '?' 是任意笔画通配符；等长精确码优先，再按权重降序，最多 24 个候选。 */
    public List<Entry> lookup(String mode, String input) {
        return lookup(mode, input, null);
    }

    /** freq 是用户动态词频：打过的词排在前面，打够 HOT_MIN 次的跨组置顶。 */
    public List<Entry> lookup(String mode, String input, Map<String, Integer> freq) {
        if (input == null || input.isEmpty()) return new ArrayList<>();
        if ("pinyin9".equals(mode)) return lookupT9(input, freq);
        if ("pinyin".equals(mode) || "shuangpin".equals(mode)) {
            return lookupPinyin(input, freq);
        }
        List<Entry> src = "stroke".equals(mode) ? strokeBuckets.get(input.charAt(0))
                : wubiBuckets.get(input.charAt(0));
        if (src == null) return new ArrayList<>();
        return rank(src, input, freq, "stroke".equals(mode));
    }

    /** 拼音：全拼前缀 + 简拼前缀 + 纠错，按「打过的 → 全拼精确 → 简拼精确 → 更长」排。 */
    private List<Entry> lookupPinyin(String input, Map<String, Integer> freq) {
        List<Entry> out = new ArrayList<>();
        List<Entry> bucket = pinyinBuckets.get(input.charAt(0));
        if (bucket == null) return out;

        List<Entry> hot = new ArrayList<>();
        List<Entry> exactFull = new ArrayList<>();
        List<Entry> exactAbbr = new ArrayList<>();
        List<Entry> longerFull = new ArrayList<>();
        List<Entry> longerAbbr = new ArrayList<>();
        boolean abbrOk = input.length() >= 2;

        for (Entry e : bucket) {
            boolean full = e.code.startsWith(input);
            boolean abbr = abbrOk && e.abbr.startsWith(input);
            if (!full && !abbr) continue;
            if (userCount(e.word, freq) >= HOT_MIN) {
                hot.add(e);
            } else if (full && e.code.length() == input.length()) {
                exactFull.add(e);
            } else if (abbr && e.abbr.length() == input.length()) {
                exactAbbr.add(e);
            } else if (full) {
                longerFull.add(e);
            } else {
                longerAbbr.add(e);
            }
        }

        Comparator<Entry> byFreqWeight = (a, b) -> {
            int ca = userCount(a.word, freq);
            int cb = userCount(b.word, freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.weight, a.weight);
        };
        Collections.sort(hot, byFreqWeight);
        Collections.sort(exactFull, byFreqWeight);
        Collections.sort(exactAbbr, byFreqWeight);
        Collections.sort(longerFull, byFreqWeight);
        Collections.sort(longerAbbr, byFreqWeight);

        addUnique(out, hot);
        addUnique(out, exactFull);
        addUnique(out, exactAbbr);
        addUnique(out, longerFull);
        addUnique(out, longerAbbr);

        // 一个都没命中：先按模糊音再按编辑距离捞回来，打错一个字母不至于空着
        if (out.isEmpty()) {
            addUnique(out, fuzzyHits(bucket, input, freq));
        }
        if (out.isEmpty() && input.length() >= 2) {
            addUnique(out, nearHits(bucket, input, freq));
        }
        return out;
    }

    /** zh/z、ch/c、sh/s、in/ing、en/eng、an/ang 归一化后按最宽松的前缀匹配。 */
    private List<Entry> fuzzyHits(List<Entry> bucket, String input, Map<String, Integer> freq) {
        List<Entry> hits = new ArrayList<>();
        String fz = fuzzy(input);
        String fzAbbr = input;   // 简拼不做模糊（本来就只有声母）
        for (Entry e : bucket) {
            if (e.code.startsWith(fz) || fuzzy(e.code).startsWith(fz)
                    || (input.length() >= 2 && e.abbr.startsWith(fzAbbr))) {
                hits.add(e);
            }
        }
        hits.sort((a, b) -> {
            int ca = userCount(a.word, freq);
            int cb = userCount(b.word, freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.weight, a.weight);
        });
        List<Entry> limited = new ArrayList<>();
        for (int i = 0; i < Math.min(12, hits.size()); i++) limited.add(hits.get(i));
        return limited;
    }

    /** 编辑距离 1 兜底：只看长度差 ≤1 的条目，够快，也不会给出离谱的结果。 */
    private List<Entry> nearHits(List<Entry> bucket, String input, Map<String, Integer> freq) {
        List<Entry> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (Math.abs(e.code.length() - input.length()) > 1) continue;
            if (editDistance(e.code, input) <= 1) hits.add(e);
            if (hits.size() >= 40) break;
        }
        hits.sort((a, b) -> {
            int ca = userCount(a.word, freq);
            int cb = userCount(b.word, freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.weight, a.weight);
        });
        List<Entry> limited = new ArrayList<>();
        for (int i = 0; i < Math.min(10, hits.size()); i++) limited.add(hits.get(i));
        return limited;
    }

    static String fuzzy(String s) {
        String r = s.replace("zh", "z").replace("ch", "c").replace("sh", "s");
        r = r.replace("ing", "in").replace("eng", "en").replace("ang", "an");
        return r;
    }

    private static int editDistance(String a, String b) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > 1) return 9;
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > 1) return 9;   // 这一行已经超过 1，不可能更小
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[m];
    }

    /** 笔画、五笔：等长精确码优先，再按权重。 */
    private List<Entry> rank(List<Entry> bucket, String input, Map<String, Integer> freq,
                             boolean wildcard) {
        List<Entry> hot = new ArrayList<>();
        List<Entry> exact = new ArrayList<>();
        List<Entry> longer = new ArrayList<>();
        for (Entry e : bucket) {
            if (!matches(e.code, input, wildcard)) continue;
            if (userCount(e.word, freq) >= HOT_MIN) hot.add(e);
            else if (e.code.length() == input.length()) exact.add(e);
            else longer.add(e);
        }
        Comparator<Entry> byFreqWeight = (a, b) -> {
            int ca = userCount(a.word, freq);
            int cb = userCount(b.word, freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.weight, a.weight);
        };
        Collections.sort(hot, byFreqWeight);
        Collections.sort(exact, byFreqWeight);
        Collections.sort(longer, byFreqWeight);
        List<Entry> out = new ArrayList<>();
        addUnique(out, hot);
        addUnique(out, exact);
        addUnique(out, longer);
        return out;
    }

    private static void addUnique(List<Entry> out, List<Entry> src) {
        Set<String> seen = new HashSet<>();
        for (Entry e : out) seen.add(e.word);
        for (Entry e : src) {
            if (out.size() >= 24) return;
            if (seen.add(e.word)) out.add(e);
        }
    }

    /** 拼音九键：数字串按全拼的九宫格编码做前缀匹配。 */
    private List<Entry> lookupT9(String digits, Map<String, Integer> freq) {
        if (digits == null || digits.isEmpty() || t9Codes == null) return new ArrayList<>();
        List<Entry> hot = new ArrayList<>();
        List<Entry> exact = new ArrayList<>();
        List<Entry> longer = new ArrayList<>();
        for (int i = 0; i < t9Codes.length; i++) {
            String code = t9Codes[i];
            if (code == null || code.length() < digits.length() || !code.startsWith(digits)) continue;
            Entry e = pinyin.get(i);
            if (userCount(e.word, freq) >= HOT_MIN) hot.add(e);
            else if (code.length() == digits.length()) exact.add(e);
            else longer.add(e);
        }
        Comparator<Entry> byFreqWeight = (a, b) -> {
            int ca = userCount(a.word, freq);
            int cb = userCount(b.word, freq);
            if (ca != cb) return Integer.compare(cb, ca);
            return Integer.compare(b.weight, a.weight);
        };
        Collections.sort(hot, byFreqWeight);
        Collections.sort(exact, byFreqWeight);
        Collections.sort(longer, byFreqWeight);
        List<Entry> out = new ArrayList<>();
        addUnique(out, hot);
        addUnique(out, exact);
        addUnique(out, longer);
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
            else sb.append('0');
        }
        return sb.toString();
    }

    private static int userCount(String word, Map<String, Integer> freq) {
        if (freq == null || !freq.containsKey(word)) return 0;
        return Math.min(freq.get(word), 20);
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
        List<Entry> bucket = wordBuckets.get(word.charAt(0));
        if (bucket == null) return result;
        for (Entry e : bucket) {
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

    private static boolean matches(String code, String input, boolean wildcard) {
        if (input.length() > code.length()) return false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (wildcard && c == '?') continue;
            if (code.charAt(i) != c) return false;
        }
        return true;
    }
}
