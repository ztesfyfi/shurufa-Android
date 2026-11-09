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

    // ---------------- 排序打分 ----------------
    //
    // 候选顺序 = 匹配分档 + 用户使用加成 + 词库权重，一个分数统一比大小。
    // 以前是「打够 2 次就整组提到最前」，结果两个毛病：
    //   1. 只打过 1 次的词一点不提权，下次还得翻半天；
    //   2. 提权的词之间只按次数+词库权重排，词库权重一大堆并列（3812 有一万五千条），
    //      谁在前全看词库里的行序，跟「高频」没关系。
    // 现在改成：打一次就在同类里排第一，打两次开始跨档置顶，久不用的按时间衰减退位。

    /** 编码正好用完（全拼）——最强信号。 */
    private static final int SCORE_EXACT_FULL = 100000;
    /** 简拼正好用完（nh → 你好）。 */
    private static final int SCORE_EXACT_ABBR = 86000;
    /** 智能拼音整词吃满（haojh → 好家伙）。 */
    private static final int SCORE_MIXED_EXACT = 70000;
    /** 全拼还有更多字母（shi → 时候）。 */
    private static final int SCORE_PREFIX_FULL = 50000;
    /** 简拼还有更多字母。 */
    private static final int SCORE_PREFIX_ABBR = 40000;
    /** 智能拼音只盖住前几节（边打边出）。 */
    private static final int SCORE_MIXED_PART = 8000;

    /** 用过的词底分：打一次 = 55000（同类第一，但压不过没打过的精确词）。 */
    private static final int USE_BASE = 35000;
    /** 每多打一次加多少：打两次 75000，正好跨过没打过的精确词。 */
    private static final int USE_PER = 20000;
    /** 次数封顶，跟 MyImeService 存的格式一致。 */
    static final int USE_MAX = 99;
    /**
     * 词库权重上限。
     * 词库里最大的权重是 15000（「的」），要是压到 12800，「的 / 地 / 得」就并列了，
     * 同分只能按字面序排，de 会先出「地」。留到 20000 只是防止以后有人往词库塞离谱权重。
     */
    private static final int WEIGHT_MAX = 20000;

    private static final long DAY_MS = 86400000L;

    /**
     * 用户打字习惯：一个词打过几次、最后一次是什么时候。
     * 只给排序用，Dictionary 不关心它存在哪儿。
     */
    public interface Freq {
        /** 上屏过几次，0 表示没打过。 */
        int count(String word);

        /** 最后一次上屏的时间（毫秒），0 表示不知道。 */
        long lastUsed(String word);
    }

    /** 一条候选 + 它的分数，先算好再排，省得比较时反复查表。 */
    private static final class Hit {
        final Entry e;
        final long score;

        Hit(Entry e, long score) {
            this.e = e;
            this.score = score;
        }
    }

    /** 分数高的在前；同分时短词优先（越接近打的码越想要），再按词条序保证结果稳定。 */
    private static final Comparator<Hit> BY_SCORE = (a, b) -> {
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
    private List<String> t9Codes;
    /** 九键反向表：数字串 → 能拼出来的音节（用于把「33」显示成「de」）。 */
    private Map<String, List<String>> t9Syllables;
    /** 音节 → 在词库里出现的次数，用来判断哪个拼音组合更常见。 */
    private Map<String, Integer> syllableFreq;
    /** 单字 → 拼音（懒加载，只在组词需要反查时建）。 */
    private Map<Character, String> charPinyin;
    /** 运行期加过的词（词 + 编码），防止同一句被重复灌进桶里。 */
    private final Set<String> addedKeys = new HashSet<>();
    private Context ctx;

    public static Dictionary load(Context ctx) {
        Dictionary d = new Dictionary();
        d.ctx = ctx;
        d.read("pinyin_words.tsv", d.pinyin, true);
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
    public int size() {
        return pinyin.size();
    }

    /**
     * 后台加载完成后，先把当前输入方式要用的索引建好。
     * 笔画/五笔/九键的索引原来是「第一次击键时才建」，那一键就会卡一下；
     * 现在挪到加载线程里做，用户察觉不到。
     */
    public void warm(String mode) {
        if ("stroke".equals(mode)) ensureStroke();
        else if ("wubi".equals(mode)) ensureWubi();
        else if ("pinyin9".equals(mode)) ensureT9();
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
    /**
     * 建九键索引：全拼 → 数字串（逐条），以及反向的「数字串 → 合法音节」。
     *
     * 反向表是给九键显示拼音用的：输入 33 不该只看到「33」，而该看到能拼出来的
     * de（以及 de 开头的所有词）。音节从词库里现取，不内置一份拼音表，
     * 所以不会出现「表里有、词库里没有」的空音节。
     */
    private void ensureT9() {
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
    public List<String> t9Combos(String digits) {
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
    public void addWord(String word, String codeWithSpaces, int weight) {
        if (word == null || word.isEmpty() || codeWithSpaces == null) return;
        // 同一条词重复加（云同步后重新灌自造词会走到这里）直接跳过，否则桶里全是重复项
        if (!addedKeys.add(word + '\u0000' + codeWithSpaces)) return;
        Entry e = parse(codeWithSpaces, word, weight, true);
        if (e == null) return;
        pinyin.add(e);
        putInto(pinyinBuckets, e.code.charAt(0), e);
        putInto(wordBuckets, word.charAt(0), e);
        // 九键表跟 pinyin 下标一一对应，加词后要同步补一格
        if (t9Codes != null) t9Codes.add(toT9(e.code));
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
        return singleChars(code, null);
    }

    /**
     * 带用户习惯的单字候选：常打的字排前面。
     * 逐字组词时这一步最关键——「shi」里「是」永远该在第一位，哪怕词库权重并列。
     */
    public List<Entry> singleChars(String code, Freq freq) {
        List<Entry> out = new ArrayList<>();
        if (code == null || code.isEmpty()) return out;
        List<Entry> bucket = pinyinBuckets.get(code.charAt(0));
        if (bucket == null) return out;
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (e.word.length() == 1 && e.code.equals(code)) {
                hits.add(new Hit(e, score(e, SCORE_EXACT_FULL, freq, now)));
            }
        }
        return collect(hits, 12);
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
        return lookup(mode, input, (Freq) null);
    }

    /**
     * freq 是用户打字习惯：常打的、新近打的词自动前置。
     * 兼容老调用：直接传 Map&lt;String,Integer&gt; 也认（没有时间信息，按「刚打过」算）。
     */
    public List<Entry> lookup(String mode, String input, Freq freq) {
        if (input == null || input.isEmpty()) return new ArrayList<>();
        if ("pinyin9".equals(mode)) return lookupT9(input, freq);
        if ("jyutping".equals(mode)) return lookupJyutping(input, freq);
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

    /** 粤拼免声调前缀检索；字符与词条均来自独立的 CC BY 4.0 粤语词库。 */
    private List<Entry> lookupJyutping(String input, Freq freq) {
        if (jyutpingBuckets == null || input == null || input.isEmpty()) return new ArrayList<>();
        List<Entry> bucket = jyutpingBuckets.get(input.charAt(0));
        if (bucket == null) return new ArrayList<>();
        List<Hit> hits = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Entry e : bucket) {
            if (!e.code.startsWith(input)) continue;
            int level = e.code.length() == input.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, score(e, level, freq, now)));
        }
        return collect(hits, 30);
    }

    /**
     * 拼音：全拼前缀 + 简拼前缀 + 混合（智能拼音）+ 纠错，全部丢进一个分数里排。
     *
     * 分档只差几万，用户的「用过」加成最高到十万多，所以：
     *   打过 1 次 → 同类第一；
     *   打过 2 次 → 连更长的词也能排到精确词前面（你老打「时候」，打 shi 就先给时候）；
     *   三个月没碰过 → 加成按衰减掉一大半，让位给最近常用的。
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
        List<Entry> bucket = pinyinBuckets.get(input.charAt(0));
        if (bucket == null) return new ArrayList<>();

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
            hits.add(new Hit(e, score(e, level, freq, now)));
        }

        List<Entry> out = collect(hits, 24);

        // 一个都没命中：先按模糊音再按编辑距离捞回来，打错一个字母不至于空着
        if (allowFuzzy && out.isEmpty()) out = fuzzyHits(bucket, input, freq);
        if (allowFuzzy && out.isEmpty() && input.length() >= 2) {
            out = nearHits(bucket, input, freq);
        }
        return out;
    }

    /**
     * 一条候选的总分：匹配分档 + 词库权重 + 用户使用加成（按时间衰减）。
     * 用户加成是浮点算完再取整，衰减档位很少，不会抖。
     */
    private static long score(Entry e, int level, Freq freq, long now) {
        long s = level + Math.min(e.weight, WEIGHT_MAX);
        if (freq == null) return s;
        int c = freq.count(e.word);
        if (c <= 0) return s;
        long used = USE_BASE + (long) Math.min(c, USE_MAX) * USE_PER;
        return s + (long) (used * decay(now, freq.lastUsed(e.word)));
    }

    /**
     * 时间衰减：最近三天全算，半个月 0.8，一个半月 0.55，四个月 0.3，再久只剩 0.12。
     * 目的只有一个——半年前打过的词别一直霸着第一位。
     */
    static double decay(long now, long last) {
        if (last <= 0 || last > now) return 1.0;   // 没记录或时钟倒着走，按刚打过算
        long age = now - last;
        if (age <= 3 * DAY_MS) return 1.0;
        if (age <= 14 * DAY_MS) return 0.8;
        if (age <= 45 * DAY_MS) return 0.55;
        if (age <= 120 * DAY_MS) return 0.3;
        return 0.12;
    }

    /** 排好序、去重、截断。同一个词可能挂在多个编码下，只留分最高的那一条。 */
    private static List<Entry> collect(List<Hit> hits, int limit) {
        if (hits.isEmpty()) return new ArrayList<>();
        hits.sort(BY_SCORE);
        List<Entry> out = new ArrayList<>(Math.min(limit, hits.size()));
        Set<String> seen = new HashSet<>();
        for (Hit h : hits) {
            if (out.size() >= limit) break;
            if (seen.add(h.e.word)) out.add(h.e);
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
    private List<Entry> fuzzyHits(List<Entry> bucket, String input, Freq freq) {
        long now = System.currentTimeMillis();
        String fz = fuzzy(input);
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (e.code.startsWith(fz) || fuzzy(e.code).startsWith(fz)
                    || (input.length() >= 2 && e.abbr.startsWith(input))) {
                int level = e.code.length() == input.length()
                        ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
                hits.add(new Hit(e, score(e, level, freq, now)));
            }
        }
        return collect(hits, 12);
    }

    /** 编辑距离 1 兜底：只看长度差 ≤1 的条目，够快，也不会给出离谱的结果。 */
    private List<Entry> nearHits(List<Entry> bucket, String input, Freq freq) {
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (Math.abs(e.code.length() - input.length()) > 1) continue;
            if (editDistance(e.code, input) <= 1) {
                hits.add(new Hit(e, score(e, SCORE_MIXED_PART, freq, now)));
            }
            if (hits.size() >= 40) break;
        }
        return collect(hits, 10);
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
    private List<Entry> rank(List<Entry> bucket, String input, Freq freq,
                             boolean wildcard) {
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            if (!matches(e.code, input, wildcard)) continue;
            int level = e.code.length() == input.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, score(e, level, freq, now)));
        }
        return collect(hits, 24);
    }

    /**
     * 拼音九键：先把数字串切成合法拼音组合（33 → de），再按组合走拼音那套排序；
     * 组合之间按常见度排。切不出组合（打了不存在的拼音）才退回数字前缀匹配。
     */
    private List<Entry> lookupT9(String digits, Freq freq) {
        ensureT9();
        if (digits == null || digits.isEmpty() || t9Codes == null) return new ArrayList<>();

        List<Entry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String combo : t9Combos(digits)) {
            String flat = combo.replace(" ", "");
            if (flat.isEmpty()) continue;
            for (Entry e : lookupPinyin(flat, freq, false)) {
                if (out.size() >= 24) break;
                if (seen.add(e.word)) out.add(e);
            }
            if (out.size() >= 24) break;
        }
        if (!out.isEmpty()) return out;

        // 兜底：数字前缀匹配（组合切不出来时至少还有候选）
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < t9Codes.size(); i++) {
            String code = t9Codes.get(i);
            if (code == null || code.length() < digits.length() || !code.startsWith(digits)) continue;
            Entry e = pinyin.get(i);
            int level = code.length() == digits.length()
                    ? SCORE_EXACT_FULL : SCORE_PREFIX_FULL;
            hits.add(new Hit(e, score(e, level, freq, now)));
        }
        return collect(hits, 24);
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
     * 笔画输入逐字打完一个字也会走这里，所以「高」后面能接「跟鞋」。
     */
    public List<String> associate(String word, Freq freq) {
        List<String> result = new ArrayList<>();
        if (word == null || word.isEmpty()) return result;
        List<Entry> bucket = wordBuckets.get(word.charAt(0));
        if (bucket == null) return result;
        long now = System.currentTimeMillis();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : bucket) {
            String w = e.word;
            if (w.length() > word.length() && w.length() <= word.length() + 6
                    && w.startsWith(word)) {
                hits.add(new Hit(e, score(e, SCORE_PREFIX_FULL, freq, now)));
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
