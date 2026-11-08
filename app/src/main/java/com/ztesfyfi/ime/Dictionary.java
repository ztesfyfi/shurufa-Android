package com.ztesfyfi.ime;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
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
        /**
         * 每个音节的长度，4 bit 一节（最多 12 节）。
         *
         * 智能拼音（混合全拼 + 简拼，如 好家伙 → haojiahuo / hjh / haojh）要按音节
         * 切分输入，而 code 里的空格入库时已经去掉了，所以把长度压在这里。
         * 一节的长度不会超过 6，4 bit 够用；单音节词不需要（0 表示不用切）。
         */
        public final long sylBits;

        Entry(String code, String word, int weight, String abbr, long sylBits) {
            this.code = code;
            this.word = word;
            this.weight = weight;
            this.abbr = abbr;
            this.sylBits = sylBits;
        }

        /** 第 i 个音节的长度，0 表示没有这个音节。 */
        int syllableLen(int i) {
            return (int) ((sylBits >>> (i * 4)) & 0xF);
        }
    }

    private final List<Entry> pinyin = new ArrayList<>();
    /** 笔画 / 五笔词库按需加载：只用拼音的人不必为它们付内存和启动时间。 */
    private List<Entry> stroke;
    private List<Entry> wubi;
    private final Map<Character, List<Entry>> pinyinBuckets = new HashMap<>();
    /** 联想用：按词的首字分桶，上屏时只扫一个桶。 */
    private final Map<Character, List<Entry>> wordBuckets = new HashMap<>();
    private Map<Character, List<Entry>> strokeBuckets;
    private Map<Character, List<Entry>> wubiBuckets;
    /** 拼音全拼对应的九宫格数字串，和 pinyin 下标一一对应，避免每次击键重算。 */
    private String[] t9Codes;
    /** 单字 → 拼音（懒加载，只在组词需要反查时建）。 */
    private Map<Character, String> charPinyin;
    private Context ctx;

    public static Dictionary load(Context ctx) {
        Dictionary d = new Dictionary();
        d.ctx = ctx;
        d.read("pinyin_words.tsv", d.pinyin, true);
        d.pinyinBuckets.putAll(d.bucket(d.pinyin));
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
        return d;
    }

    /** 第一次用到笔画词库时才读文件。 */
    private void ensureStroke() {
        if (strokeBuckets != null) return;
        stroke = new ArrayList<>();
        read("stroke_words.tsv", stroke, false);
        strokeBuckets = bucket(stroke);
    }

    /** 第一次用到五笔词库时才读文件。 */
    private void ensureWubi() {
        if (wubiBuckets != null) return;
        wubi = new ArrayList<>();
        read("wubi_words.tsv", wubi, false);
        wubiBuckets = bucket(wubi);
    }

    /** 九键编码表同样按需生成（全拼词库几十万条时这张表很占内存）。 */
    private void ensureT9() {
        if (t9Codes != null) return;
        t9Codes = new String[pinyin.size()];
        for (int i = 0; i < pinyin.size(); i++) {
            t9Codes[i] = toT9(pinyin.get(i).code);
        }
    }

    private Map<Character, List<Entry>> bucket(List<Entry> src) {
        Map<Character, List<Entry>> out = new HashMap<>();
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
        return out;
    }

    /**
     * 读 TSV：音节用空格分开的拼音 TAB 词  TAB 权重。
     *
     * 这里不用 split（正则 + 数组，几十万行时很慢），改成手扫分隔符；
     * 权重也手动累加，省掉异常分支。词库越大越值当（TV 上尤其明显）。
     */
    private void read(String file, List<Entry> out, boolean withAbbr) {
        if (ctx == null) return;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(ctx.getAssets().open(file), "UTF-8"), 1 << 16)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) continue;
                int t1 = line.indexOf('\t');
                if (t1 <= 0) continue;
                int t2 = line.indexOf('\t', t1 + 1);
                String word = t2 < 0 ? line.substring(t1 + 1) : line.substring(t1 + 1, t2);
                if (word.isEmpty()) continue;

                int weight = 0;
                if (t2 >= 0) {
                    for (int i = t2 + 1; i < line.length(); i++) {
                        char ch = line.charAt(i);
                        if (ch < '0' || ch > '9') break;
                        weight = weight * 10 + (ch - '0');
                        if (weight > 1000000) break;
                    }
                }
                Entry e = parse(line.substring(0, t1), word, weight, withAbbr);
                if (e != null) out.add(e);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * 把「you hua shi」这种带音节空格的编码解析成 Entry。
     * 音节长度会压进 sylBits，智能拼音（haojh）要靠它切分。
     */
    private static Entry parse(String raw, String word, int weight, boolean withAbbr) {
        if (raw == null || raw.isEmpty() || word.isEmpty()) return null;
        String code = raw;
        String abbr;
        long sylBits = 0;
        int sp = raw.indexOf(' ');
        if (sp > 0) {
            StringBuilder c = new StringBuilder(raw.length());
            StringBuilder a = new StringBuilder();
            boolean head = true;
            int sylCount = 0;
            int sylLen = 0;
            for (int i = 0; i <= raw.length(); i++) {
                char ch = i < raw.length() ? raw.charAt(i) : ' ';
                if (ch == ' ') {
                    if (sylLen > 0) {
                        if (sylCount < 12) {
                            sylBits |= ((long) Math.min(sylLen, 15)) << (sylCount * 4);
                        }
                        sylCount++;
                    }
                    sylLen = 0;
                    head = true;
                    continue;
                }
                c.append(ch);
                if (head) { a.append(ch); head = false; }
                sylLen++;
            }
            code = c.toString();
            // 没有音节边界的老词条只能全拼匹配，abbr 直接复用 code 省内存
            abbr = withAbbr ? a.toString() : code;
            // 单音节词没有「混合」可言，留着反而多扫一遍
            if (sylCount <= 1) sylBits = 0;
        } else {
            abbr = code;
        }
        if (code.isEmpty()) return null;
        return new Entry(code, word, weight, abbr, sylBits);
    }

    // ---------------- 用户自造词（运行期加词） ----------------

    /**
     * 运行期加一条拼音词条：拼音逐字组词（「优」+「化」+「师」→ 优化师）时用。
     * code 要带音节空格，这样简拼和智能拼音也能命中。
     */
    public void addWord(String word, String codeWithSpaces, int weight) {
        Entry e = parse(codeWithSpaces, word, weight, true);
        if (e == null) return;
        pinyin.add(e);
        putInto(pinyinBuckets, e.code.charAt(0), e);
        putInto(wordBuckets, word.charAt(0), e);
        // 九键表跟 pinyin 下标一一对应，加词后要同步补一格
        if (t9Codes != null) {
            String[] n = Arrays.copyOf(t9Codes, pinyin.size());
            n[n.length - 1] = toT9(e.code);
            t9Codes = n;
        }
    }

    /** 词库里有没有这个词（用来避免重复收录）。 */
    public boolean hasWord(String word) {
        if (word == null || word.isEmpty()) return false;
        List<Entry> list = wordBuckets.get(word.charAt(0));
        if (list == null) return false;
        for (Entry e : list) {
            if (e.word.equals(word)) return true;
        }
        return false;
    }

    /**
     * 单字反查拼音（取词库里权重最高的那个读音）。
     * 组词时用：简拼或九键上屏拿不到完整拼音，就靠它补。
     */
    public String charPinyin(char c) {
        if (charPinyin == null) buildCharPinyin();
        return charPinyin.get(c);
    }

    /**
     * 有没有编码完全一样的词条。
     * 拼音「逐字选择」靠它判断：youhuashi 一个整词都没有，就该切成 you/hua/shi 一个个选。
     */
    public boolean hasExactCode(String code) {
        if (code == null || code.isEmpty()) return false;
        List<Entry> bucket = pinyinBuckets.get(code.charAt(0));
        if (bucket == null) return false;
        for (Entry e : bucket) {
            if (e.code.equals(code)) return true;
        }
        return false;
    }

    /** 这个音节能出哪些单字（按权重），给「逐字选择」铺候选。 */
    public List<Entry> singleChars(String code) {
        List<Entry> out = new ArrayList<>();
        if (code == null || code.isEmpty()) return out;
        List<Entry> bucket = pinyinBuckets.get(code.charAt(0));
        if (bucket == null) return out;
        for (Entry e : bucket) {
            if (e.word.length() == 1 && e.code.equals(code)) out.add(e);
        }
        out.sort((a, b) -> Integer.compare(b.weight, a.weight));
        if (out.size() > 12) return new ArrayList<>(out.subList(0, 12));
        return out;
    }

    private void buildCharPinyin() {
        Map<Character, Entry> best = new HashMap<>();
        for (Entry e : pinyin) {
            if (e.word.length() != 1) continue;
            char c = e.word.charAt(0);
            Entry old = best.get(c);
            if (old == null || e.weight > old.weight) best.put(c, e);
        }
        Map<Character, String> out = new HashMap<>(best.size() * 2);
        for (Map.Entry<Character, Entry> en : best.entrySet()) {
            out.put(en.getKey(), en.getValue().code);
        }
        charPinyin = out;
    }

    private static void putInto(Map<Character, List<Entry>> map, char key, Entry e) {
        List<Entry> list = map.get(key);
        if (list == null) {
            list = new ArrayList<>();
            map.put(key, list);
        }
        list.add(e);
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
        boolean isStroke = "stroke".equals(mode);
        if (isStroke) ensureStroke();
        else ensureWubi();
        List<Entry> src = (isStroke ? strokeBuckets : wubiBuckets).get(input.charAt(0));
        if (src == null) return new ArrayList<>();
        return rank(src, input, freq, isStroke);
    }

    /** 拼音：全拼前缀 + 简拼前缀 + 混合（智能拼音）+ 纠错，按「打过的 → 精确 → 更长」排。 */
    private List<Entry> lookupPinyin(String input, Map<String, Integer> freq) {
        List<Entry> out = new ArrayList<>();
        List<Entry> bucket = pinyinBuckets.get(input.charAt(0));
        if (bucket == null) return out;

        List<Entry> hot = new ArrayList<>();
        List<Entry> exactFull = new ArrayList<>();
        List<Entry> exactAbbr = new ArrayList<>();
        List<Entry> mixedExact = new ArrayList<>();
        List<Entry> mixedPart = new ArrayList<>();
        List<Entry> longerFull = new ArrayList<>();
        List<Entry> longerAbbr = new ArrayList<>();
        boolean abbrOk = input.length() >= 2;

        for (Entry e : bucket) {
            boolean full = e.code.startsWith(input);
            boolean abbr = abbrOk && e.abbr.startsWith(input);
            if (!full && !abbr) {
                // 智能拼音：前半截打全拼、后半截只打声母（或反过来），如 haojh → 好家伙
                int m = smartMatch(e, input);
                if (m == 0) continue;
                if (userCount(e.word, freq) >= HOT_MIN) hot.add(e);
                else if (m == 2) mixedExact.add(e);
                else mixedPart.add(e);
                continue;
            }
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
        Collections.sort(mixedExact, byFreqWeight);
        Collections.sort(mixedPart, byFreqWeight);
        Collections.sort(longerFull, byFreqWeight);
        Collections.sort(longerAbbr, byFreqWeight);

        addUnique(out, hot);
        addUnique(out, exactFull);
        addUnique(out, exactAbbr);
        addUnique(out, mixedExact);
        addUnique(out, longerFull);
        addUnique(out, longerAbbr);
        addUnique(out, mixedPart);

        // 一个都没命中：先按模糊音再按编辑距离捞回来，打错一个字母不至于空着
        if (out.isEmpty()) {
            addUnique(out, fuzzyHits(bucket, input, freq));
        }
        if (out.isEmpty() && input.length() >= 2) {
            addUnique(out, nearHits(bucket, input, freq));
        }
        return out;
    }

    /**
     * 智能拼音：把输入按音节切开，每一节可以是全拼（hao），也可以只有声母（h）。
     *
     * 好家伙（hao jia huo）下面几种都能命中：
     *   haojiahuo（全拼）/ hjh（纯简拼）/ haojh、hjh uo、haojia... 这类混着打的。
     *
     * 返回 2 = 正好盖满整个词；1 = 只盖住前几节（边打边出）；0 = 对不上。
     */
    static int smartMatch(Entry e, String input) {
        if (e.sylBits == 0 || input.isEmpty()) return 0;
        int n = e.abbr.length();
        // 最短是纯简拼、最长是全拼，超出范围不必细看
        if (input.length() < n || input.length() > e.code.length()) return 0;
        if (input.charAt(0) != e.code.charAt(0)) return 0;

        int pos = 0;
        int off = 0;
        for (int i = 0; i < n; i++) {
            int len = e.syllableLen(i);
            if (len <= 0) return 0;
            int left = input.length() - pos;
            if (left == 0) return i == 0 ? 0 : 1;
            // 先试全拼，再退回单声母
            if (left >= len && regionMatch(input, pos, e.code, off, len)) {
                pos += len;
            } else if (input.charAt(pos) == e.code.charAt(off)) {
                pos += 1;
            } else {
                return 0;
            }
            off += len;
            if (pos == input.length()) return i == n - 1 ? 2 : 1;
        }
        return 0;
    }

    private static boolean regionMatch(String a, int aFrom, String b, int bFrom, int len) {
        if (bFrom + len > b.length() || aFrom + len > a.length()) return false;
        for (int k = 0; k < len; k++) {
            if (a.charAt(aFrom + k) != b.charAt(bFrom + k)) return false;
        }
        return true;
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
        ensureT9();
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
