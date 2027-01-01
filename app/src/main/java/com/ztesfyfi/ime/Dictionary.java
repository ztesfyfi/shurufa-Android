package com.ztesfyfi.ime;

import android.content.Context;

import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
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

    // ---------------- 动态词频（项目自定义学习模型） ----------------
    // 匹配类型优先级保持稳定；动态词频只在同一匹配档位内调整排序。
    static final int SCORE_EXACT_FULL = 100000;
    static final int SCORE_EXACT_ABBR = 86000;
    static final int SCORE_MIXED_EXACT = 70000;
    static final int SCORE_PREFIX_FULL = 50000;
    static final int SCORE_PREFIX_ABBR = 40000;
    static final int SCORE_MIXED_PART = 8000;
    static final int DYNAMIC_FREQ_MAX = 6000;
    /** 模糊音替换按最长韵母优先，避免短替换提前破坏 uang/iang 等组合。 */
    private static final String[][] FUZZY_REPLACEMENTS = {
            {"zh", "z"}, {"ch", "c"}, {"sh", "s"},
            {"uang", "uan"}, {"iang", "ian"},
            {"ing", "in"}, {"eng", "en"}, {"ang", "an"}
    };
    static final int USE_MAX = 99;
    private static final int WEIGHT_MAX = 20000;
    /** 完整候选查询的安全上限；UI 分页，不让异常输入造成无界结果集。 */
    private static final int MAX_LOOKUP_CANDIDATES = 1000;
    /** 主候选栏只展示少量高质量结果；完整列表由「更多」页分页浏览。 */
    static final int MAX_FIRST_SCREEN_CANDIDATES = 10;

    /** 保留原排序与对象引用，只截取主候选栏需要展示的前 N 项。 */
    static List<Entry> firstScreenCandidates(List<Entry> source) {
        if (source == null || source.isEmpty()) return java.util.Collections.emptyList();
        if (source.size() <= MAX_FIRST_SCREEN_CANDIDATES) return source;
        return new ArrayList<>(source.subList(0, MAX_FIRST_SCREEN_CANDIDATES));
    }
    private static final long DAY_MS = 86400000L;
    private static final double FREQ_HALF_LIFE_DAYS = 30.0;

    /** 用户实际上屏记录；词库只读取统计，不负责持久化。 */
    public interface Freq {
        int count(String word);
        long lastUsed(String word);
        default int penalty(String word) { return 0; }
    }

    /** 对数增长：常用词逐步前移，高频后边际收益递减。 */
    static int dynamicFreqBoost(int count) {
        if (count <= 0) return 0;
        double boost = 1200.0 * Math.log1p(Math.min(count, USE_MAX));
        return (int) Math.min(DYNAMIC_FREQ_MAX, Math.round(boost));
    }

    /** 单字使用频率更能代表日常用字习惯；只在同一匹配档位内增强，不跨档抢占准确候选。 */
    static int dynamicCharFreqBoost(String word, int count) {
        int boost = dynamicFreqBoost(count);
        if (word == null || word.isEmpty()
                || word.codePointCount(0, word.length()) != 1
                || Character.UnicodeScript.of(word.codePointAt(0)) != Character.UnicodeScript.HAN) {
            return boost;
        }
        // 个性化频率与静态词库权重分离：一次明确上屏就产生可见偏好，
        // 后续按对数增长，避免 99 次上限后继续膨胀；30 天半衰期在 score() 中统一处理。
        // 1 次约 27,726 分，已超过词库静态权重的最大差值 20,000。
        return (int) Math.round(40000.0 * Math.log1p(Math.min(count, USE_MAX)));
    }

    /** 30 天半衰期，至少保留 5% 的历史学习痕迹。 */
    static double decay(long now, long last) {
        if (last <= 0 || last > now) return 1.0;
        double ageDays = (now - last) / (double) DAY_MS;
        return Math.max(0.05, Math.pow(0.5, ageDays / FREQ_HALF_LIFE_DAYS));
    }

    /** 一条候选 + 它的分数，先算好再排，省得比较时反复查表。 */
    private static final class Hit {
        final Entry e;
        final int level;
        final boolean userWord;
        final long score;

        Hit(Entry e, int level, boolean userWord, long score) {
            this.e = e;
            this.level = level;
            this.userWord = userWord;
            this.score = score;
        }
    }

    /** 分数高的在前；同分时短词优先（越接近打的码越想要），再按词条序保证结果稳定。 */
    private static final Comparator<Hit> BY_SCORE = (a, b) -> {
        // 匹配档位优先；同档内用户自造词优先于系统词。
        if (a.level != b.level) return Integer.compare(b.level, a.level);
        if (a.userWord != b.userWord) return a.userWord ? -1 : 1;
        if (a.e.rare != b.e.rare) return a.e.rare ? 1 : -1;
        if (a.level == SCORE_PREFIX_FULL || a.level == SCORE_PREFIX_ABBR
                || a.level == SCORE_MIXED_PART) {
            if (a.e.word.length() != b.e.word.length())
                return Integer.compare(a.e.word.length(), b.e.word.length());
        }
        if (a.score != b.score) return Long.compare(b.score, a.score);
        if (a.e.code.length() != b.e.code.length()) {
            return Integer.compare(a.e.code.length(), b.e.code.length());
        }
        if (a.e.word.length() != b.e.word.length()) {
            return Integer.compare(a.e.word.length(), b.e.word.length());
        }
        return a.e.word.compareTo(b.e.word);
    };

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
        public final boolean rare;

        Entry(String code, String word, int weight, String abbr, long sylBits) {
            this.code = code;
            this.word = word;
            this.weight = weight;
            this.abbr = abbr;
            this.sylBits = sylBits;
            this.rare = isRareWord(word, weight);
        }

        /** 第 i 个音节的长度，0 表示没有这个音节。 */
        int syllableLen(int i) {
            return (int) ((sylBits >>> (i * 4)) & 0xF);
        }
    }

    private final List<Entry> pinyin = new ArrayList<>();
    private final List<Entry> englishT9 = new ArrayList<>();
    /** 笔画 / 五笔词库按需加载：只用拼音的人不必为它们付内存和启动时间。 */
    private List<Entry> stroke;
    private List<Entry> jyutping;
    private Map<Character, List<Entry>> jyutpingBuckets;
    private List<Entry> wubi;
    private final Map<Character, List<Entry>> pinyinBuckets = new HashMap<>();
    /** 联想用：按词的首字分桶，上屏时只扫一个桶。 */
    private final Map<Character, List<Entry>> wordBuckets = new HashMap<>();
    private Map<Character, List<Entry>> strokeBuckets;
    private Map<Character, List<Entry>> wubiBuckets;
    /**
     * 拼音全拼对应的九宫格数字串，和 pinyin 下标一一对应，避免每次击键重算。
     * 用 List 不用数组：运行期加词（用户自造词）要能就地追加，
     * 数组得整份 copyOf 一遍，一千多个自造词就是几十亿次元素拷贝。
     */
    private volatile List<String> t9Codes;
    /** 九键反向表：数字串 → 能拼出来的音节（用于把「33」显示成「de」）。 */
    private Map<String, List<String>> t9Syllables;
    /** 音节 → 在词库里出现的次数，用来判断哪个拼音组合更常见。 */
    private Map<String, Integer> syllableFreq;
    /** 单字 → 拼音（懒加载，只在组词需要反查时建）。 */
    private Map<Integer, String> charPinyin;
    /** 运行期加过的词（词 + 编码），防止同一句被重复灌进桶里。 */
    private final Set<String> addedKeys = new HashSet<>();
    private final Set<String> userWordTexts = new HashSet<>();
    private Context ctx;

    public static Dictionary load(Context ctx) {
        Dictionary d = new Dictionary();
        d.ctx = ctx;
        d.read("pinyin_words.tsv", d.pinyin, true);
        d.loadEnglishT9();
        d.jyutping = new ArrayList<>();
        d.read("jyutping_words.tsv", d.jyutping, false);
        d.jyutpingBuckets = d.bucket(d.jyutping);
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

    /**
     * 空词库：进程刚起、后台线程还在解析时先用它占位。
     * 这样所有查询都返回空列表而不是抛 NPE，键盘可以立刻显示出来边等边用。
     */
    public static Dictionary empty(Context ctx) {
        Dictionary d = new Dictionary();
        d.ctx = ctx;
        return d;
    }

    /** 词条数，用来判断词库到底加载好没有。 */
    public synchronized int size() {
        return pinyin.size();
    }

    /**
     * 后台加载完成后，先把当前输入方式要用的索引建好。
     * 笔画/五笔/九键的索引原来是「第一次击键时才建」，那一键就会卡一下；
     * 现在挪到加载线程里做，用户察觉不到。
     */
    public synchronized void warm(String mode) {
        if ("stroke".equals(mode)) ensureStroke();
        else if ("wubi".equals(mode)) ensureWubi();
        else if ("pinyin9".equals(mode)) ensureT9();
    }

    /** 第一次用到笔画词库时才读文件。 */
    private synchronized void ensureStroke() {
        if (strokeBuckets != null) return;
        stroke = new ArrayList<>();
        read("stroke_words.tsv", stroke, false);
        strokeBuckets = bucket(stroke);
    }

    /** 第一次用到五笔词库时才读文件。 */
    private synchronized void ensureWubi() {
        if (wubiBuckets != null) return;
        wubi = new ArrayList<>();
        read("wubi_words.tsv", wubi, false);
        wubiBuckets = bucket(wubi);
    }

    /** 九键编码表同样按需生成（全拼词库几十万条时这张表很占内存）。 */
    /**
     * 建九键索引：全拼 → 数字串（逐条），以及反向的「数字串 → 合法音节」。
     *
     * 反向表是给九键显示拼音用的：输入 33 不该只看到「33」，而该看到能拼出来的
     * de（以及 de 开头的所有词）。音节从词库里现取，不内置一份拼音表，
     * 所以不会出现「表里有、词库里没有」的空音节。
     */
    private synchronized void ensureT9() {
        if (t9Codes != null) return;
        List<String> codes = new ArrayList<>(pinyin.size());
        Map<String, Integer> known = new HashMap<>();
        Map<String, List<String>> rev = new HashMap<>();
        for (int i = 0; i < pinyin.size(); i++) {
            Entry e = pinyin.get(i);
            codes.add(toT9(e.code));
            int off = 0;
            for (int k = 0; k < 12; k++) {
                int len = e.syllableLen(k);
                if (len <= 0) break;
                if (off + len > e.code.length()) break;
                String syl = e.code.substring(off, off + len);
                off += len;
                known.merge(syl, 1, Integer::sum);
            }
            if (off == 0) {
                // 没有音节边界的老词条：整串当一个音节
                String syl = e.code;
                if (!syl.isEmpty()) known.merge(syl, 1, Integer::sum);
            }
        }
        for (Map.Entry<String, Integer> en : known.entrySet()) {
            String syl = en.getKey();
            if (!isSyllable(syl)) continue;
            String digits = toT9(syl);
            List<String> list = rev.get(digits);
            if (list == null) {
                list = new ArrayList<>();
                rev.put(digits, list);
            }
            list.add(syl);
        }
        for (List<String> list : rev.values()) {
            list.sort((a, b) -> Integer.compare(known.get(b), known.get(a)));
        }
        t9Syllables = rev;
        syllableFreq = known;
        t9Codes = codes;
    }

    /** 音节就是纯字母、长度 1–6（a / e / o 这种单字母也算）。 */
    private static boolean isSyllable(String s) {
        int n = s.length();
        if (n < 1 || n > 6) return false;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return true;
    }

    /**
     * 数字串能切成的拼音组合，按常见度排序（音节在词库里出现越多越靠前）。
     * 输入 33 → de；输入 336 → fen / den 这类；空表示切不出合法音节。
     */
    /** 仅读取已在后台构建完成的九键组合；绝不在调用线程触发全量索引构建。 */
    public synchronized List<String> t9CombosIfReady(String digits) {
        if (t9Codes == null || digits == null || digits.isEmpty() || t9Syllables == null) {
            return new ArrayList<>();
        }
        List<String> out = new ArrayList<>();
        splitCombos(digits, 0, new StringBuilder(), out);
        if (out.size() > 1) out.sort((a, b) -> Integer.compare(comboScore(b), comboScore(a)));
        if (out.size() > 6) return new ArrayList<>(out.subList(0, 6));
        return out;
    }

    public synchronized List<String> t9Combos(String digits) {
        ensureT9();
        List<String> out = new ArrayList<>();
        if (digits == null || digits.isEmpty() || t9Syllables == null) return out;
        splitCombos(digits, 0, new StringBuilder(), out);
        if (out.size() > 1) {
            out.sort((a, b) -> Integer.compare(comboScore(b), comboScore(a)));
        }
        if (out.size() > 6) return new ArrayList<>(out.subList(0, 6));
        return out;
    }

    /** 递归切分：每一步取 1–6 个数字当成一个音节，能对上就往下走。 */
    private void splitCombos(String digits, int pos, StringBuilder cur,
                             List<String> out) {
        if (out.size() >= 40) return;      // 防止长串爆炸
        if (pos >= digits.length()) {
            if (cur.length() > 0) out.add(cur.toString());
            return;
        }
        int mark = cur.length();
        for (int len = 1; len <= 6 && pos + len <= digits.length(); len++) {
            List<String> syls = t9Syllables.get(digits.substring(pos, pos + len));
            if (syls == null) continue;
            for (String syl : syls) {
                if (mark > 0) cur.append(' ');
                cur.append(syl);
                splitCombos(digits, pos + len, cur, out);
                cur.setLength(mark);
            }
        }
    }

    /** 组合的常见度：各音节在词库里出现次数的和（取对数式衰减，避免长词一边倒）。 */
    private int comboScore(String combo) {
        if (syllableFreq == null) return 0;
        int score = 0;
        for (String s : combo.split(" ")) {
            Integer n = syllableFreq.get(s);
            if (n != null) score += Math.min(n, 20000);
        }
        return score;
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
    /**
     * 读一个词库文件。
     *
     * 不再用 BufferedReader 逐行读：22 万行会造出 22 万个临时 String，光这一项就占
     * 整个加载时间的一半以上。改成整块读进 byte[] 再按字节扫，编码是纯 ASCII、
     * 词条是 UTF-8，扫描时不需要任何解码，只在真正需要的地方才造 String
     * （实测桌面 JVM 从 ~120ms 降到 ~40ms，手机上省得更多）。
     */
    private void read(String file, List<Entry> out, boolean withAbbr) {
        if (ctx == null) return;
        byte[] data;
        try (InputStream in = ctx.getAssets().open(file)) {
            data = readAll(in);
        } catch (IOException e) {
            e.printStackTrace();
            return;
        }
        parseBytes(data, out, withAbbr);
    }

    /** 把一个流读干。资产文件大小可以问出来，所以只分配一次。 */
    private static byte[] readAll(InputStream in) throws IOException {
        int size = in.available();
        if (size <= 0) size = 1 << 16;
        byte[] buf = new byte[size];
        int off = 0;
        while (true) {
            if (off == buf.length) {
                byte[] bigger = new byte[Math.max(buf.length * 2, 1 << 16)];
                System.arraycopy(buf, 0, bigger, 0, off);
                buf = bigger;
            }
            int n = in.read(buf, off, buf.length - off);
            if (n <= 0) break;
            off += n;
        }
        return off == buf.length ? buf : Arrays.copyOf(buf, off);
    }

    /**
     * 按字节扫 TSV：`音节空格分开的拼音 TAB 词条 TAB 权重`。
     * 行为跟老的字符串版 parse() 完全一致（含 sylBits 的 4bit 打包规则）。
     */
    private static void parseBytes(byte[] b, List<Entry> out, boolean withAbbr) {
        final int n = b.length;
        int i = 0;
        // 编码缓冲复用：每行都 new char[] 会让 22 万行的分配量翻倍
        char[] cbuf = new char[32];
        while (i < n) {
            int start = i;
            while (i < n && b[i] != '\n') i++;
            int end = i;
            if (i < n) i++;
            if (end > start && b[end - 1] == '\r') end--;
            if (end <= start) continue;

            int t1 = -1, t2 = -1;
            for (int k = start; k < end; k++) {
                if (b[k] == '\t') {
                    if (t1 < 0) t1 = k;
                    else { t2 = k; break; }
                }
            }
            if (t1 <= start) continue;          // 没有 TAB，或者编码为空
            int wEnd = t2 < 0 ? end : t2;
            if (wEnd <= t1 + 1) continue;       // 词条为空

            int weight = 0;
            if (t2 >= 0) {
                for (int k = t2 + 1; k < end; k++) {
                    byte c = b[k];
                    if (c < '0' || c > '9') break;
                    weight = weight * 10 + (c - '0');
                    if (weight > 1000000) break;
                }
            }

            int sp = -1;
            for (int k = start; k < t1; k++) {
                if (b[k] == ' ') { sp = k; break; }
            }

            String code, abbr;
            long sylBits = 0;
            if (sp > 0) {
                int codeLen = t1 - start;
                if (cbuf.length < codeLen) cbuf = new char[codeLen + 16];
                int ci = 0, syl = 0, sylLen = 0;
                StringBuilder a = new StringBuilder(8);
                boolean head = true;
                for (int k = start; k <= t1; k++) {
                    int ch = k < t1 ? b[k] : ' ';
                    if (ch == ' ') {
                        if (sylLen > 0) {
                            if (syl < 12) sylBits |= ((long) Math.min(sylLen, 15)) << (syl * 4);
                            syl++;
                        }
                        sylLen = 0;
                        head = true;
                        continue;
                    }
                    cbuf[ci++] = (char) ch;
                    if (head) {
                        a.append((char) ch);
                        head = false;
                    }
                    sylLen++;
                }
                if (ci == 0) continue;
                code = new String(cbuf, 0, ci);
                // 单音节词没有「混合」可言，留着反而多扫一遍
                if (syl <= 1) sylBits = 0;
                // 笔画/五笔这类没有音节边界的词条只能全拼匹配，abbr 直接复用 code 省内存
                abbr = withAbbr ? a.toString() : code;
            } else {
                code = new String(b, start, t1 - start, StandardCharsets.ISO_8859_1);
                abbr = code;
            }
            out.add(new Entry(code, new String(b, t1 + 1, wEnd - t1 - 1, StandardCharsets.UTF_8),
                    weight, abbr, sylBits));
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
    public synchronized void addWord(String word, String codeWithSpaces, int weight) {
        if (word == null || word.isEmpty() || codeWithSpaces == null) return;
        // 以「词 + 规范化编码」作为唯一键；同词多音不能互相冒充用户词。
        Entry e = parse(codeWithSpaces, word, weight, true);
        if (e == null) return;
        String userKey = word + '\u0000' + e.code;
        if (!addedKeys.add(userKey)) return;
        userWordTexts.add(userKey);
        pinyin.add(e);
        putInto(pinyinBuckets, e.code.charAt(0), e);
        putInto(wordBuckets, word.charAt(0), e);
        // 新词可能引入全新的音节，平行码表与反向音节表必须一起失效并重建。
        if (t9Codes != null) invalidateT9();
        charPinyin = null;
    }

    /** 在单次锁内替换整批用户词，避免逐词释放锁造成查询看到半更新状态。 */
    public synchronized void replaceRuntimeUserWords(
            Iterable<UserDictionary.Entry> previous,
            Iterable<UserDictionary.Entry> replacement) {
        if (previous != null) {
            for (UserDictionary.Entry entry : previous) {
                if (entry != null) removeWord(entry.word, entry.pinyin);
            }
        }
        if (replacement != null) {
            for (UserDictionary.Entry entry : replacement) {
                if (entry != null) addWord(entry.word, entry.pinyin, entry.weight);
            }
        }
    }

    /** 删除本次运行期加入的用户词，不触碰系统词库中的同名词条。 */
    public synchronized void removeWord(String word, String codeWithSpaces) {
        if (word == null || word.isEmpty() || codeWithSpaces == null) return;
        String code = codeWithSpaces.replace(" ", "");
        String key = word + '\u0000' + code;
        // 两个标记共同表明该条目由运行期加入；修复任一标记意外丢失时仍可清除旧候选。
        boolean tracked = addedKeys.remove(key);
        tracked |= userWordTexts.remove(key);
        if (!tracked) return;
        int index = -1;
        // 运行期词追加在词库尾部，从后向前找，避免误删系统词库的同名词。
        for (int i = pinyin.size() - 1; i >= 0; i--) {
            Entry e = pinyin.get(i);
            if (e.word.equals(word) && e.code.equals(code)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            userWordTexts.remove(word + '\u0000' + code);
            return;
        }

        Entry removed = pinyin.remove(index);
        userWordTexts.remove(word + '\u0000' + removed.code);
        List<Entry> codeBucket = pinyinBuckets.get(removed.code.charAt(0));
        if (codeBucket != null) {
            codeBucket.remove(removed);
            if (codeBucket.isEmpty()) pinyinBuckets.remove(removed.code.charAt(0));
        }
        List<Entry> wordBucket = wordBuckets.get(removed.word.charAt(0));
        if (wordBucket != null) {
            wordBucket.remove(removed);
            if (wordBucket.isEmpty()) wordBuckets.remove(removed.word.charAt(0));
        }
        // 删除可能移除某个音节的最后一个来源，整套九键派生索引统一失效。
        if (t9Codes != null) invalidateT9();
        charPinyin = null;
    }

    /** 先发布 null 使并发读取者停止使用旧平行索引，再清空其余派生表。 */
    private void invalidateT9() {
        t9Codes = null;
        t9Syllables = null;
        syllableFreq = null;
    }

    /** 词库里有没有这个词（用来避免重复收录）。 */
    public synchronized boolean hasWord(String word) {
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
    public synchronized String charPinyin(char c) {
        return charPinyin((int) c);
    }

    /** Unicode code-point lookup supports BMP and supplementary CJK characters. */
    public synchronized String charPinyin(int codePoint) {
        if (charPinyin == null) buildCharPinyin();
        return charPinyin.get(codePoint);
    }

    /**
     * 有没有编码完全一样的词条。
     * 拼音「逐字选择」靠它判断：youhuashi 一个整词都没有，就该切成 you/hua/shi 一个个选。
     */
    public synchronized boolean hasExactCode(String code) {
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
        return singleChars(code, null);
    }

    /**
     * 带用户习惯的单字候选：常打的字排前面。
     * 只在锁内复制单字桶和用户词标记；词频回调、评分和排序在锁外执行。
     */
    public List<Entry> singleChars(String code, Freq freq) {
        List<Entry> out = new ArrayList<>();
        if (code == null || code.isEmpty()) return out;
        List<Entry> bucket;
        Set<String> userWords;
        synchronized (this) {
            List<Entry> source = pinyinBuckets.get(code.charAt(0));
            bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
            userWords = new HashSet<>(userWordTexts);
        }
        if (bucket.isEmpty()) return out;
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (e.word.codePointCount(0, e.word.length()) == 1 && e.code.equals(code)) {
                hits.add(new Hit(e, SCORE_EXACT_FULL,
                        priorityUserWord(e, freq, userWords),
                        score(e, SCORE_EXACT_FULL, freq, now)));
            }
        }
        return collect(hits, 300);
    }

    private synchronized void buildCharPinyin() {
        Map<Integer, Entry> best = new HashMap<>();
        for (Entry e : pinyin) {
            if (e.word.codePointCount(0, e.word.length()) != 1) continue;
            int cp = e.word.codePointAt(0);
            Entry old = best.get(cp);
            if (old == null || e.weight > old.weight) best.put(cp, e);
        }
        Map<Integer, String> out = new HashMap<>(best.size() * 2);
        for (Map.Entry<Integer, Entry> en : best.entrySet()) {
            out.put(en.getKey(), en.getValue().code);
        }
        charPinyin = out;
    }

    /**
     * 生僻字不再只按「超出基本区」一刀切：
     * 扩展区中词库权重达到 500 的条目视为有一定使用依据，不强制标记生僻；
     * 低权重扩展字仍保留标记，避免把低频字与常用字混在首屏。
     */
    private static boolean isRareWord(String word, int weight) {
        if (word == null || word.isEmpty()) return false;
        for (int i = 0; i < word.length();) {
            int cp = word.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                // Supplementary-plane CJK characters are outside ordinary keyboard
                // coverage; keep them out of the first page even when imported with
                // a high personal-dictionary weight (e.g. 𬻿).
                if (cp > 0xFFFF) return true;
                if (weight < 500 && (cp > 0x9FA5 || cp < 0x4E00)) return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    /** Default candidate filtering shared by phrase and single-character paths. */
    static List<Entry> filterRareCandidates(List<Entry> source, boolean showRare) {
        if (source == null || showRare) return source;
        List<Entry> filtered = new ArrayList<>();
        for (Entry entry : source) {
            if (entry != null && !entry.rare) filtered.add(entry);
        }
        return filtered;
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
        return lookup(mode, input, (Freq) null);
    }

    /**
     * freq 是用户打字习惯：常打的、新近打过的词自动前置。
     * 兼容老调用：直接传 Map&lt;String,Integer&gt; 也认（没有时间信息，按「刚打过」算）。
     *
     * 拼音热路径只在锁内复制不可变 Entry 引用和用户词标记快照；
     * 匹配、词频回调、排序全部在锁外执行，避免慢 Freq 实现阻塞自造词更新。
     */
    public List<Entry> lookup(String mode, String input, Freq freq) {
        if (input == null || input.isEmpty()) return new ArrayList<>();
        if ("pinyin".equals(mode) || "shuangpin".equals(mode)) {
            String normalized = normalizePinyinInput(input);
            if (normalized.isEmpty()) return new ArrayList<>();
            List<Entry> bucket;
            Set<String> userWords;
            synchronized (this) {
                List<Entry> source = pinyinBuckets.get(normalized.charAt(0));
                bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
                userWords = new HashSet<>(userWordTexts);
            }
            return lookupPinyin(normalized, freq, true, bucket, userWords);
        }
        if ("pinyin9".equals(mode)) return lookupT9(input, freq);
        if ("english9".equals(mode)) {
            List<Entry> snapshot;
            synchronized (this) {
                snapshot = new ArrayList<>(englishT9);
            }
            return lookupEnglishT9(input, freq, snapshot);
        }
        if ("jyutping".equals(mode)) {
            List<Entry> bucket;
            synchronized (this) {
                List<Entry> source = jyutpingBuckets == null
                        ? null : jyutpingBuckets.get(input.charAt(0));
                bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
            }
            return lookupJyutping(input, freq, bucket);
        }
        boolean isStroke = "stroke".equals(mode);
        List<Entry> bucket;
        Set<String> userWords;
        synchronized (this) {
            if (isStroke) ensureStroke();
            else ensureWubi();
            Map<Character, List<Entry>> index = isStroke ? strokeBuckets : wubiBuckets;
            List<Entry> source = index == null ? null : index.get(input.charAt(0));
            bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
            userWords = new HashSet<>(userWordTexts);
        }
        return rank(bucket, input, freq, isStroke, userWords);
    }

    private void loadEnglishT9() {
        String[] rows = (
                "843	the	1000\n" +
                "23	be	100\n" +
                "86	to	100\n" +
                "63	of	100\n" +
                "263	and	1000\n" +
                "2	a	100\n" +
                "46	in	100\n" +
                "8428	that	100\n" +
                "4283	have	100\n" +
                "4	i	100\n" +
                "48	it	100\n" +
                "367	for	1000\n" +
                "668	not	1000\n" +
                "66	on	100\n" +
                "9484	with	100\n" +
                "43	he	100\n" +
                "27	as	100\n" +
                "968	you	1000\n" +
                "36	do	100\n" +
                "28	at	100\n" +
                "8447	this	100\n" +
                "288	but	1000\n" +
                "447	his	1000\n" +
                "29	by	100\n" +
                "3766	from	100\n" +
                "8439	they	100\n" +
                "93	we	100\n" +
                "729	say	1000\n" +
                "437	her	1000\n" +
                "743	she	1000\n" +
                "67	or	100\n" +
                "26	an	100\n" +
                "9455	will	100\n" +
                "69	my	100\n" +
                "663	one	1000\n" +
                "255	all	1000\n" +
                "96853	would	100\n" +
                "84373	there	100\n" +
                "84347	their	100\n" +
                "9428	what	100\n" +
                "76	so	100\n" +
                "87	up	100\n" +
                "688	out	1000\n" +
                "43	if	100\n" +
                "22688	about	100\n" +
                "946	who	1000\n" +
                "438	get	1000\n" +
                "94424	which	100\n" +
                "46	go	100\n" +
                "63	me	100\n" +
                "9436	when	100\n" +
                "6253	make	100\n" +
                "226	can	1000\n" +
                "5453	like	100\n" +
                "8463	time	100\n" +
                "66	no	100\n" +
                "5878	just	100\n" +
                "446	him	1000\n" +
                "5669	know	100\n" +
                "8253	take	100\n" +
                "736753	people	100\n" +
                "4686	into	100\n" +
                "9327	year	100\n" +
                "9687	your	100\n" +
                "4663	good	100\n" +
                "7663	some	100\n" +
                "26853	could	100\n" +
                "8436	them	100\n" +
                "733	see	1000\n" +
                "68437	other	100\n" +
                "8426	than	100\n" +
                "8436	then	100\n" +
                "669	now	1000\n" +
                "5665	look	100\n" +
                "6659	only	100\n" +
                "2663	come	100\n" +
                "487	its	1000\n" +
                "6837	over	100\n" +
                "84465	think	100\n" +
                "2576	also	100\n" +
                "2225	back	100\n" +
                "23837	after	100\n" +
                "873	use	1000\n" +
                "896	two	1000\n" +
                "469	how	1000\n" +
                "687	our	1000\n" +
                "9675	work	100\n" +
                "34778	first	100\n" +
                "9355	well	100\n" +
                "929	way	1000\n" +
                "3836	even	100\n" +
                "639	new	1000\n" +
                "9268	want	100\n" +
                "2322873	because	100\n" +
                "269	any	1000\n" +
                "84373	these	100\n" +
                "4483	give	100\n" +
                "329	day	1000\n" +
                "6678	most	100\n" +
                "87	us	100\n" +
                "47	is	100\n" +
                "273	are	1000\n" +
                "927	was	1000\n" +
                "9373	were	100\n" +
                "2336	been	100\n" +
                "23464	being	100\n" +
                "26	am	100\n" +
                "423	had	1000\n" +
                "427	has	1000\n" +
                "343	did	1000\n" +
                "3637	does	100\n" +
                "3663	done	100\n" +
                "7243	said	100\n" +
                "7297	says	100\n" +
                "46464	going	100\n" +
                "4637	goes	100\n" +
                "9368	went	100\n" +
                "468	got	1000\n" +
                "6233	made	100\n" +
                "3463	find	100\n" +
                "8355	tell	100\n" +
                "275	ask	1000\n" +
                "879	try	1000\n" +
                "2255	call	100\n" +
                "6333	need	100\n" +
                "3335	feel	100\n" +
                "232663	become	100\n" +
                "53283	leave	100\n" +
                "788	put	1000\n" +
                "6326	mean	100\n" +
                "5337	keep	100\n" +
                "538	let	1000\n" +
                "23446	begin	100\n" +
                "7336	seem	100\n" +
                "4357	help	100\n" +
                "8255	talk	100\n" +
                "8876	turn	100\n" +
                "78278	start	100\n" +
                "7469	show	100\n" +
                "4327	hear	100\n" +
                "7529	play	100\n" +
                "786	run	1000\n" +
                "6683	move	100\n" +
                "5483	live	100\n" +
                "2354383	believe	100\n" +
                "27464	bring	100\n" +
                "427736	happen	100\n" +
                "97483	write	100\n" +
                "7768433	provide	100\n" +
                "748	sit	1000\n" +
                "78263	stand	100\n" +
                "5673	lose	100\n" +
                "729	pay	1000\n" +
                "6338	meet	100\n" +
                "4625833	include	100\n" +
                "26684683	continue	100\n" +
                "738	set	1000\n" +
                "53276	learn	100\n" +
                "242643	change	100\n" +
                "5323	lead	100\n" +
                "8633778263	understand	100\n" +
                "92824	watch	100\n" +
                "365569	follow	100\n" +
                "7867	stop	100\n" +
                "273283	create	100\n" +
                "77325	speak	100\n" +
                "7323	read	100\n" +
                "77363	spend	100\n" +
                "4769	grow	100\n" +
                "6736	open	100\n" +
                "9255	walk	100\n" +
                "946	win	1000\n" +
                "63337	offer	100\n" +
                "73636237	remember	100\n" +
                "5683	love	100\n" +
                "26674337	consider	100\n" +
                "277327	appear	100\n" +
                "289	buy	1000\n" +
                "9248	wait	100\n" +
                "73783	serve	100\n" +
                "343	die	1000\n" +
                "7363	send	100\n" +
                "397328	expect	100\n" +
                "28453	build	100\n" +
                "7829	stay	100\n" +
                "3255	fall	100\n" +
                "288	cut	1000\n" +
                "73224	reach	100\n" +
                "5455	kill	100\n" +
                "736246	remain	100\n" +
                "7844378	suggest	100\n" +
                "72473	raise	100\n" +
                "7277	pass	100\n" +
                "7355	sell	100\n" +
                "7378473	require	100\n" +
                "737678	report	100\n" +
                "332433	decide	100\n" +
                "7855	pull	100\n" +
                "738876	return	100\n" +
                "3975246	explain	100\n" +
                "4673	hope	100\n" +
                "3383567	develop	100\n" +
                "22779	carry	100\n" +
                "27325	break	100\n" +
                "7323483	receive	100\n" +
                "24733	agree	100\n" +
                "7877678	support	100\n" +
                "448	hit	1000\n" +
                "7763823	produce	100\n" +
                "328	eat	1000\n" +
                "26837	cover	100\n" +
                "22824	catch	100\n" +
                "3729	draw	100\n" +
                "246673	choose	100\n" +
                "22873	cause	100\n" +
                "76468	point	100\n" +
                "547836	listen	100\n" +
                "7325493	realize	100\n" +
                "75223	place	100\n" +
                "25673	close	100\n" +
                "4686583	involve	100\n" +
                "46273273	increase	100\n" +
                "4677683	improve	100\n" +
                "626243	manage	100\n" +
                "732646493	recognize	100\n" +
                "6683	note	100\n" +
                "233	add	1000\n" +
                "5646	join	100\n" +
                "733823	reduce	100\n" +
                "7425	pick	100\n" +
                "9327	wear	100\n" +
                "37483	drive	100\n" +
                "83224	teach	100\n" +
                "7473	rise	100\n" +
                "7283	save	100\n" +
                "367438	forget	100\n" +
                "2678	cost	100\n" +
                "277483	arrive	100\n" +
                "3325	deal	100\n" +
                "3223	face	100\n" +
                "7526	plan	100\n" +
                "346474	finish	100\n" +
                "2667273	compare	100\n" +
                "36569	enjoy	100\n" +
                "222378	accept	100\n" +
                "25569	allow	100\n" +
                "267937	answer	100\n" +
                "27483	argue	100\n" +
                "28643	avoid	100\n" +
                "2327	bear	100\n" +
                "2328	beat	100\n" +
                "235664	belong	100\n" +
                "2273	care	100\n" +
                "24325	check	100\n" +
                "25246	claim	100\n" +
                "25326	clean	100\n" +
                "25327	clear	100\n" +
                "26868	count	100\n" +
                "279	cry	1000\n" +
                "32623	dance	100\n" +
                "34726837	discover	100\n" +
                "3767	drop	100\n" +
                "3276	earn	100\n" +
                "36837	enter	100\n" +
                "39478	exist	100\n" +
                "3977377	express	100\n" +
                "3455	fill	100\n" +
                "359	fly	1000\n" +
                "48377	guess	100\n" +
                "4264	hang	100\n" +
                "426353	handle	100\n" +
                "4878	hurt	100\n" +
                "43368439	identify	100\n" +
                "4624463	imagine	100\n" +
                "468483	invite	100\n" +
                "5867	jump	100\n" +
                "52844	laugh	100\n" +
                "543	lie	1000\n" +
                "62779	marry	100\n" +
                "6368466	mention	100\n" +
                "6477	miss	100\n" +
                "668423	notice	100\n" +
                "67337	order	100\n" +
                "696	own	1000\n" +
                "773337	prefer	100\n" +
                "7737273	prepare	100\n" +
                "7737368	present	100\n" +
                "7766473	promise	100\n" +
                "7768328	protect	100\n" +
                "77683	prove	100\n" +
                "7825474	publish	100\n" +
                "7874	push	100\n" +
                "73228	react	100\n" +
                "735283	relate	100\n" +
                "7353273	release	100\n" +
                "73759	reply	100\n" +
                "7378	rest	100\n" +
                "7433	ride	100\n" +
                "7464	ring	100\n" +
                "7655	roll	100\n" +
                "74253	shake	100\n" +
                "74463	shine	100\n" +
                "74668	shoot	100\n" +
                "7464	sing	100\n" +
                "76453	smile	100\n" +
                "76583	solve	100\n" +
                "76863	sound	100\n" +
                "872835	travel	100\n" +
                "87328	treat	100\n" +
                "87878	trust	100\n" +
                "84748	visit	100\n" +
                "8683	vote	100\n" +
                "96779	worry	100\n" +
                "27759	apply	100\n" +
                "27776224	approach	100\n" +
                "277863	assume	100\n" +
                "288363	attend	100\n" +
                "2252623	balance	100\n" +
                "2273	base	100\n" +
                "234283	behave	100\n" +
                "267769	borrow	100\n" +
                "268437	bother	100\n" +
                "235327283	celebrate	100\n" +
                "242553643	challenge	100\n" +
                "242743	charge	100\n" +
                "2655328	collect	100\n" +
                "26675246	complain	100\n" +
                "2666328	connect	100\n" +
                "2668246	contain	100\n" +
                "337363	depend	100\n" +
                "33727423	describe	100\n" +
                "337446	design	100\n" +
                "3378769	destroy	100\n" +
                "3472877	discuss	100\n" +
                "348433	divide	100\n" +
                "368253	double	100\n" +
                "37377	dress	100\n" +
                "37465	drink	100\n" +
                "362687243	encourage	100\n" +
                "372273	escape	100\n" +
                "3926463	examine	100\n" +
                "39242643	exchange	100\n" +
                "3245	fail	100\n" +
                "3333	feed	100\n" +
                "348	fit	1000\n" +
                "349	fix	1000\n" +
                "36723	force	100\n" +
                "4246	gain	100\n" +
                "48433	guide	100\n" +
                "446673	ignore	100\n" +
                "463676	inform	100\n" +
                "468763823	introduce	100\n" +
                "58343	judge	100\n" +
                "56625	knock	100\n" +
                "5263	land	100\n" +
                "5278	last	100\n" +
                "528624	launch	100\n" +
                "5438	lift	100\n" +
                "54648	limit	100\n" +
                "5625	lock	100\n" +
                "6275	mark	100\n" +
                "62824	match	100\n" +
                "6327873	measure	100\n" +
                "6463	mind	100\n" +
                "649	mix	1000\n" +
                "7225	pack	100\n" +
                "7373676	perform	100\n" +
                "7468647274	photograph	100\n" +
                "77228423	practice	100\n" +
                "77377	press	100\n" +
                "7738363	pretend	100\n" +
                "7738368	prevent	100\n" +
                "7767673	propose	100\n" +
                "733873	refuse	100\n" +
                "7335328	reflect	100\n" +
                "73529	relax	100\n" +
                "737247	repair	100\n" +
                "7375223	replace	100\n" +
                "737328	repeat	100\n" +
                "737283	rescue	100\n" +
                "7377328	respect	100\n" +
                "738439	review	100\n" +
                "7475	risk	100\n" +
                "7284739	satisfy	100\n" +
                "732724	search	100\n" +
                "735328	select	100\n" +
                "74273	share	100\n" +
                "74688	shout	100\n" +
                "7446	sign	100\n" +
                "7547	slip	100\n" +
                "76355	smell	100\n" +
                "76653	smoke	100\n" +
                "777323	spread	100\n" +
                "78325	steal	100\n" +
                "7837	step	100\n" +
                "78839	study	100\n" +
                "7822333	succeed	100\n" +
                "783337	suffer	100\n" +
                "787759	supply	100\n" +
                "78777473	surprise	100\n" +
                "82783	taste	100\n" +
                "8378	test	100\n" +
                "84265	thank	100\n" +
                "86824	touch	100\n" +
                "87246	train	100\n" +
                "872675283	translate	100\n" +
                "8973	type	100\n" +
                "87738	upset	100\n" +
                "8279	vary	100\n" +
                "92783	waste	100\n" +
                "9447737	whisper	100\n" +
                "9355	yell	100"
        ).split("\\n");
        for (String row : rows) {
            String[] parts = row.split("\\t");
            if (parts.length >= 2) {
                String word = parts[1];
                englishT9.add(new Entry(parts[0], word,
                        parts.length > 2 ? Integer.parseInt(parts[2]) : 100,
                        word, 0));
            }
        }
    }

    /** 英文 26 键前缀补全：复用离线英文词表，并按个人词频和词库权重排序。 */
    public synchronized List<Entry> lookupEnglishPrefix(String prefix, Freq freq) {
        List<Hit> hits = new ArrayList<>();
        if (prefix == null || prefix.isEmpty()) return new ArrayList<>();
        String query = prefix.toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        for (Entry e : englishT9) {
            if (!e.word.startsWith(query)) continue;
            int level = e.word.equals(query) ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, level, false, score(e, level, freq, now)));
        }
        return collect(hits, 10);
    }

    /** 英文上下文联想：常见搭配作冷启动，用户实际选择的二元词频逐渐接管排序。 */
    public synchronized List<Entry> predictEnglishNext(String previous, Freq freq) {
        List<Entry> out = new ArrayList<>();
        if (previous == null || previous.isEmpty()) return out;
        String key = previous.toLowerCase(java.util.Locale.ROOT);
        String[] defaults;
        switch (key) {
            case "i": defaults = new String[]{"am", "have", "will", "think", "can", "would"}; break;
            case "you": defaults = new String[]{"are", "can", "have", "will", "know", "want"}; break;
            case "we": defaults = new String[]{"are", "can", "have", "will", "need"}; break;
            case "they": defaults = new String[]{"are", "have", "will", "were"}; break;
            case "he": defaults = new String[]{"is", "has", "was", "will"}; break;
            case "she": defaults = new String[]{"is", "has", "was", "will"}; break;
            case "it": defaults = new String[]{"is", "was", "will", "can"}; break;
            case "the": defaults = new String[]{"same", "first", "best", "most", "new"}; break;
            case "this": defaults = new String[]{"is", "was", "will", "one"}; break;
            case "that": defaults = new String[]{"is", "was", "the", "you"}; break;
            case "to": defaults = new String[]{"be", "the", "do", "have", "get"}; break;
            case "and": defaults = new String[]{"the", "i", "you", "we", "then"}; break;
            case "of": defaults = new String[]{"the", "course", "this"}; break;
            case "for": defaults = new String[]{"the", "you", "me", "a"}; break;
            case "are": defaults = new String[]{"you", "the", "we", "not"}; break;
            case "is": defaults = new String[]{"the", "a", "not", "it", "this"}; break;
            case "have": defaults = new String[]{"a", "to", "been", "the"}; break;
            case "will": defaults = new String[]{"be", "do", "have", "not"}; break;
            default: defaults = new String[0];
        }
        Map<String, Entry> available = new HashMap<>();
        for (Entry e : englishT9) available.put(e.word, e);
        Map<String, Integer> seeded = new HashMap<>();
        for (int i = 0; i < defaults.length; i++) seeded.put(defaults[i], defaults.length - i);
        List<Hit> hits = new ArrayList<>();
        for (Entry e : englishT9) {
            int learned = freq == null ? 0 : freq.count("@enbigram:" + key + ":" + e.word);
            int base = seeded.containsKey(e.word) ? seeded.get(e.word) * 1000 : 0;
            if (learned <= 0 && base <= 0) continue;
            long score = (long) e.weight + base + learned * 10000L
                    + dynamicFreqBoost(freq == null ? 0 : freq.count(e.word));
            hits.add(new Hit(e, SCORE_EXACT_FULL, false, score));
        }
        return collect(hits, 8);
    }

    private List<Entry> lookupEnglishT9(String digits, Freq freq) {
        List<Entry> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(englishT9);
        }
        return lookupEnglishT9(digits, freq, snapshot);
    }

    private List<Entry> lookupEnglishT9(String digits, Freq freq, List<Entry> entries) {
        List<Hit> hits = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Entry e : entries) {
            if (!e.code.startsWith(digits)) continue;
            int level = e.code.length() == digits.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            // 英文九键只使用英文词库，不继承拼音自造词的特殊优先级。
            hits.add(new Hit(e, level, false, score(e, level, freq, now)));
        }
        return collect(hits, MAX_LOOKUP_CANDIDATES);
    }

    /** 粤拼免声调前缀检索；字符与词条均来自独立的 CC BY 4.0 粤语词库。 */
    private List<Entry> lookupJyutping(String input, Freq freq) {
        if (input == null || input.isEmpty()) return new ArrayList<>();
        List<Entry> bucket;
        synchronized (this) {
            List<Entry> source = jyutpingBuckets == null
                    ? null : jyutpingBuckets.get(input.charAt(0));
            bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
        }
        return lookupJyutping(input, freq, bucket);
    }

    private List<Entry> lookupJyutping(String input, Freq freq, List<Entry> bucket) {
        if (input == null || input.isEmpty() || bucket.isEmpty()) return new ArrayList<>();
        List<Hit> hits = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Entry e : bucket) {
            if (!e.code.startsWith(input)) continue;
            int level = e.code.length() == input.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            // 粤拼来自独立词库，不继承拼音自造词的特殊优先级。
            hits.add(new Hit(e, level, false, score(e, level, freq, now)));
        }
        return collect(hits, 30);
    }

    /**
     * 拼音：精确、前缀、智能拼音按匹配档位排序；模糊音和编辑距离只在无普通命中时兜底。
     *
     * 动态词频只在同一匹配档位内调整次序，不能跨档压过更准确的匹配；
     * 三十天半衰期让长期不用的学习加成逐渐降低。
     */
    private List<Entry> lookupPinyin(String input, Freq freq) {
        return lookupPinyin(input, freq, true);
    }

    /**
     * allowFuzzy=false 时不走模糊音/编辑距离兜底——九键切出来的组合要用这个：
     * 组合本来就只是「可能」，比如 336 会切出 deo 这种不存在的音，
     * 让它去模糊匹配就会把 dao（到）这类毫不相干的字捞进来。
     */
    private List<Entry> lookupPinyin(String input, Freq freq, boolean allowFuzzy) {
        input = normalizePinyinInput(input);
        if (input.isEmpty()) return new ArrayList<>();
        List<Entry> bucket;
        Set<String> userWords;
        synchronized (this) {
            List<Entry> source = pinyinBuckets.get(input.charAt(0));
            bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
            userWords = new HashSet<>(userWordTexts);
        }
        return lookupPinyin(input, freq, allowFuzzy, bucket, userWords);
    }

    private List<Entry> lookupPinyin(String input, Freq freq, boolean allowFuzzy,
                                     List<Entry> bucket, Set<String> userWords) {
        if (input == null || input.isEmpty() || bucket.isEmpty()) return new ArrayList<>();

        long now = System.currentTimeMillis();
        boolean abbrOk = input.length() >= 2;
        List<Hit> hits = new ArrayList<>();

        for (Entry e : bucket) {
            boolean full = e.code.startsWith(input);
            boolean abbr = abbrOk && e.abbr.startsWith(input);
            int level;
            if (full && e.code.length() == input.length()) {
                level = SCORE_EXACT_FULL;
            } else if (abbr && e.abbr.length() == input.length()) {
                level = SCORE_EXACT_ABBR;
            } else if (full) {
                level = SCORE_PREFIX_FULL;
            } else if (abbr) {
                level = SCORE_PREFIX_ABBR;
            } else {
                // 智能拼音：前半截打全拼、后半截只打声母（或反过来），如 haojh → 好家伙
                int m = smartMatch(e, input);
                if (m == 0) continue;
                level = m == 2 ? SCORE_MIXED_EXACT : SCORE_MIXED_PART;
            }
            hits.add(new Hit(e, level, priorityUserWord(e, freq, userWords), score(e, level, freq, now)));
        }

        List<Entry> out = collect(hits, MAX_LOOKUP_CANDIDATES);

        // 一个都没命中：先按模糊音再按编辑距离捞回来，打错一个字母不至于空着
        if (allowFuzzy && out.isEmpty()) out = fuzzyHits(bucket, input, freq, userWords);
        if (allowFuzzy && out.isEmpty() && input.length() >= 2) {
            out = nearHits(bucket, input, freq, userWords);
        }
        return out;
    }

    static boolean shouldPrioritizeUserWord(boolean isUserWord, int penalty) {
        return isUserWord && penalty <= 0;
    }

    private boolean priorityUserWord(Entry entry, Freq freq, Set<String> userWords) {
        return shouldPrioritizeUserWord(userWords.contains(entry.word + '\u0000' + entry.code),
                freq == null ? 0 : freq.penalty(entry.word));
    }

    /** 非拼音快路径仍在 Dictionary monitor 内调用。 */
    private boolean priorityUserWord(Entry entry, Freq freq) {
        return priorityUserWord(entry, freq, userWordTexts);
    }

    /**
     * 一条候选的总分：匹配分档 + 词库权重 + 用户使用加成（按时间衰减）。
     * 用户加成是浮点算完再取整，衰减档位很少，不会抖。
     */
    private static long score(Entry e, int level, Freq freq, long now) {
        long s = level + Math.min(e.weight, WEIGHT_MAX);
        if (freq == null) return s;
        int count = freq.count(e.word);
        long boost = count <= 0 ? 0
                : Math.round(dynamicCharFreqBoost(e.word, count) * decay(now, freq.lastUsed(e.word)));
        return s + boost - Math.max(0, freq.penalty(e.word));
    }

    /** 排好序、去重、截断。同一个词可能挂在多个编码下，只留分最高的那一条。 */
    private static List<Entry> collect(List<Hit> hits, int limit) {
        if (hits.isEmpty()) return new ArrayList<>();
        hits.sort(BY_SCORE);
        List<Entry> out = new ArrayList<>(Math.min(limit, hits.size()));
        Set<String> seen = new HashSet<>();
        int rareCount = 0;
        for (Hit h : hits) {
            if (out.size() >= limit) break;
            if (h.e.rare && rareCount >= 6) continue;
            if (seen.add(h.e.word)) {
                out.add(h.e);
                if (h.e.rare) rareCount++;
            }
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

    /**
     * 拼音输入统一转为词库使用的小写 ASCII 编码；ü 统一映射为 v。
     * 非拼音字符不参与候选查询，避免把标点误当成模糊拼音继续匹配。
     */
    static String normalizePinyinInput(String input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = Character.toLowerCase(input.charAt(i));
            if (c >= 'a' && c <= 'z') {
                out.append(c);
            } else if (c == 'ü') {
                out.append('v');
            } else {
                return "";
            }
        }
        return out.toString();
    }

    /** zh/z、ch/c、sh/s、in/ing、en/eng、an/ang 归一化后按最宽松的前缀匹配。 */
    private List<Entry> fuzzyHits(List<Entry> bucket, String input, Freq freq, Set<String> userWords) {
        long now = System.currentTimeMillis();
        String fz = fuzzy(input);
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (e.code.startsWith(fz) || fuzzy(e.code).startsWith(fz)
                    || (input.length() >= 2 && e.abbr.startsWith(input))) {
                int level = SCORE_MIXED_PART;
                hits.add(new Hit(e, level, priorityUserWord(e, freq, userWords), score(e, level, freq, now)));
            }
        }
        return collect(hits, 300);
    }

    /** 编辑距离 1 兜底：只看长度差 ≤1 的条目，够快，也不会给出离谱的结果。 */
    private List<Entry> nearHits(List<Entry> bucket, String input, Freq freq, Set<String> userWords) {
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (Math.abs(e.code.length() - input.length()) > 1) continue;
            if (editDistance(e.code, input) <= 1) {
                hits.add(new Hit(e, SCORE_MIXED_PART, priorityUserWord(e, freq, userWords), score(e, SCORE_MIXED_PART, freq, now)));
            }
            // 最多暂存 1000 个近似命中，避免模糊输入扩大内存占用。
            if (hits.size() >= MAX_LOOKUP_CANDIDATES) break;
        }
        return collect(hits, 200);
    }

    static String fuzzy(String s) {
        String result = s;
        for (String[] replacement : FUZZY_REPLACEMENTS) {
            result = result.replace(replacement[0], replacement[1]);
        }
        return result;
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
    private List<Entry> rank(List<Entry> bucket, String input, Freq freq,
                             boolean wildcard) {
        Set<String> userWords;
        synchronized (this) {
            userWords = new HashSet<>(userWordTexts);
        }
        return rank(bucket, input, freq, wildcard, userWords);
    }

    private List<Entry> rank(List<Entry> bucket, String input, Freq freq,
                             boolean wildcard, Set<String> userWords) {
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (!matches(e.code, input, wildcard)) continue;
            int level = e.code.length() == input.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, level, priorityUserWord(e, freq, userWords),
                    score(e, level, freq, now)));
        }
        return collect(hits, MAX_LOOKUP_CANDIDATES);
    }

    /**
     * 拼音九键：先把数字串切成合法拼音组合（33 → de），再按组合走拼音那套排序；
     * 组合之间按常见度排。切不出组合（打了不存在的拼音）才退回数字前缀匹配。
     */
    private List<Entry> lookupT9(String digits, Freq freq) {
        if (digits == null || digits.isEmpty()) return new ArrayList<>();
        ensureT9();
        List<String> codes;
        List<Entry> entries;
        synchronized (this) {
            if (t9Codes == null) return new ArrayList<>();
            codes = new ArrayList<>(t9Codes);
            entries = new ArrayList<>(pinyin);
        }

        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String combo : t9Combos(digits)) {
            String flat = combo.replace(" ", "");
            if (flat.isEmpty()) continue;
            for (Entry e : lookupPinyin(flat, freq, false)) {
                if (out.size() >= MAX_LOOKUP_CANDIDATES) break;
                if (seen.add(e.word)) out.add(e);
            }
            if (out.size() >= MAX_LOOKUP_CANDIDATES) break;
        }
        if (!out.isEmpty()) return out;

        // 兜底：数字前缀匹配（组合切不出来时至少还有候选）
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < codes.size() && i < entries.size(); i++) {
            String code = codes.get(i);
            if (code == null || code.length() < digits.length() || !code.startsWith(digits)) continue;
            Entry e = entries.get(i);
            int level = code.length() == digits.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, level, priorityUserWord(e, freq), score(e, level, freq, now)));
        }
        return collect(hits, MAX_LOOKUP_CANDIDATES);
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

    // ---------------- 联想 ----------------

    /** 上屏后的联想词：找以 word 开头的更长词条，返回剩余部分，按分数排序。 */
    public List<String> associate(String word) {
        return associate(word, (Freq) null);
    }

    /**
     * 带用户习惯的联想：常点、新近点的联想词排前面（整词 = word + 剩余部分）。
     * 只在锁内复制首字桶和用户词标记；词频回调、评分和排序在锁外执行。
     */
    public List<String> associate(String word, Freq freq) {
        List<String> result = new ArrayList<>();
        if (word == null || word.isEmpty()) return result;
        List<Entry> bucket;
        Set<String> userWords;
        synchronized (this) {
            List<Entry> source = wordBuckets.get(word.charAt(0));
            bucket = source == null ? new ArrayList<>() : new ArrayList<>(source);
            userWords = new HashSet<>(userWordTexts);
        }
        if (bucket.isEmpty()) return result;
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            String w = e.word;
            if (w.length() > word.length() && w.length() <= word.length() + 6
                    && w.startsWith(word)) {
                hits.add(new Hit(e, SCORE_PREFIX_FULL,
                        priorityUserWord(e, freq, userWords),
                        score(e, SCORE_PREFIX_FULL, freq, now)));
            }
        }
        hits.sort(BY_SCORE);
        Set<String> seen = new HashSet<>();
        for (Hit h : hits) {
            if (result.size() >= 18) break;
            String rest = h.e.word.substring(word.length());
            if (seen.add(rest)) result.add(rest);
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
