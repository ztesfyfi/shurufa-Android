package com.ztesfyfi.ime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 同步内容：一份纯文本，用来在手机和 Cloudflare 之间来回传。
 *
 * 为什么不用 JSON：
 *   1. 不依赖任何库，纯 Java，桌面就能跑单测；
 *   2. 在 Cloudflare 的网页编辑器里直接看得懂、能手动改；
 *   3. 合并规则简单（取大 / 并集），文本比 JSON 好比对。
 *
 * 格式（制表符用 \t，单词条一行）：
 *   MYIME-SYNC 1
 *   !time\t1699999999
 *   [FREQ]
 *   你好\t3
 *   [PHRASES]
 *   我的地址是 xx
 *   [WORDS]
 *   you hua shi\t优化师
 *
 * 只认识这三段；多出来的段落会被忽略（以后加字段不会让老版本崩）。
 */
final class SyncPayload {

    static final String MAGIC = "MYIME-SYNC 1";
    /** 常用语上限，跟键盘里的一致。 */
    static final int PHRASE_LIMIT = 200;
    /** 自造词上限与本地 canonical 词库共用，避免同步阶段二次裁剪。 */
    static final int WORD_LIMIT = UserDictionary.MAX_ENTRIES;

    /** 词 → 打过的次数。 */
    final Map<String, Integer> freq = new LinkedHashMap<>();
    /** 词频最后使用时间（毫秒），用于跨设备保持衰减排序。 */
    final Map<String, Long> freqTimes = new LinkedHashMap<>();
    /** 用户手动降权的词；跨设备取并集。 */
    final Set<String> downrankedWords = new LinkedHashSet<>();
    /** 常用语，按使用顺序。 */
    final List<String> phrases = new ArrayList<>();
    /** 自造词：词 → 带音节空格的拼音；weight 单独存储以兼容旧两列格式。 */
    final Map<String, String> words = new LinkedHashMap<>();
    final Map<String, Integer> wordWeights = new LinkedHashMap<>();
    /** 最后一次改动时间（秒），只用来判断哪边更新，合并时取大。 */
    long time;

    boolean isEmpty() {
        return freq.isEmpty() && freqTimes.isEmpty() && downrankedWords.isEmpty()
                && phrases.isEmpty() && words.isEmpty();
    }

    // ---------------- 解析 ----------------

    static SyncPayload parse(String text) {
        SyncPayload p = new SyncPayload();
        if (text == null || text.isEmpty()) return p;
        String section = "";
        try (BufferedReader r = new BufferedReader(new StringReader(text))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) continue;
                if (line.startsWith("MYIME-SYNC")) continue;
                if (line.startsWith("[") && line.endsWith("]")) {
                    section = line.substring(1, line.length() - 1).trim().toUpperCase();
                    continue;
                }
                if (line.startsWith("!time")) {
                    int t = line.indexOf('\t');
                    if (t > 0) p.time = Math.max(p.time, parseLong(line.substring(t + 1)));
                    continue;
                }
                switch (section) {
                    case "FREQ": {
                        int t = line.lastIndexOf('\t');
                        if (t <= 0) break;
                        String w = line.substring(0, t);
                        if (w.isEmpty()) break;
                        p.freq.put(w, (int) Math.min(99, parseLong(line.substring(t + 1))));
                        break;
                    }
                    case "FREQ_TIME": {
                        int t = line.lastIndexOf('\\t');
                        if (t <= 0) break;
                        String word = line.substring(0, t);
                        if (!word.isEmpty()) p.freqTimes.put(word, parseLong(line.substring(t + 1)));
                        break;
                    }
                    case "DOWNRANK":
                        if (!line.isEmpty()) p.downrankedWords.add(line);
                        break;
                    case "PHRASES":
                        p.phrases.add(line);
                        break;
                    case "WORDS": {
                        int t = line.indexOf('\t');
                        if (t <= 0 || t + 1 >= line.length()) break;
                        String[] columns = line.split("\\t", -1);
                        if (columns.length < 2 || columns[0].isEmpty() || columns[1].isEmpty()) break;
                        String word = columns[1];
                        p.words.put(word, columns[0]);
                        int weight = UserDictionary.DEFAULT_WEIGHT;
                        if (columns.length >= 3) {
                            try { weight = Integer.parseInt(columns[2]); }
                            catch (NumberFormatException ignored) { weight = UserDictionary.DEFAULT_WEIGHT; }
                        }
                        p.wordWeights.put(word, Math.max(1, Math.min(1000000, weight)));
                        break;
                    }
                    default:
                        break;
                }
            }
        } catch (IOException ignored) {
            // StringReader 不会真的抛
        }
        return p;
    }

    private static long parseLong(String s) {
        long v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') break;
            v = v * 10 + (c - '0');
            if (v > 1000000000000L) break;
        }
        return v;
    }

    // ---------------- 序列化 ----------------

    String serialize() {
        StringBuilder sb = new StringBuilder(1024);
        sb.append(MAGIC).append('\n');
        sb.append("!time\t").append(time).append('\n');
        if (!freq.isEmpty()) {
            sb.append("[FREQ]\n");
            for (Map.Entry<String, Integer> e : sortedFreq()) {
                sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
            }
        }
        if (!freqTimes.isEmpty()) {
            sb.append("[FREQ_TIME]\\n");
            List<Map.Entry<String, Long>> times = new ArrayList<>(freqTimes.entrySet());
            times.sort(Map.Entry.comparingByKey());
            for (Map.Entry<String, Long> e : times) {
                sb.append(e.getKey()).append('\\t').append(e.getValue()).append('\\n');
            }
        }
        if (!downrankedWords.isEmpty()) {
            sb.append("[DOWNRANK]\\n");
            List<String> downranked = new ArrayList<>(downrankedWords);
            Collections.sort(downranked);
            for (String word : downranked) sb.append(word).append('\\n');
        }
        if (!phrases.isEmpty()) {
            sb.append("[PHRASES]\n");
            for (String s : phrases) sb.append(s).append('\n');
        }
        if (!words.isEmpty()) {
            sb.append("[WORDS]\n");
            for (Map.Entry<String, String> e : words.entrySet()) {
                sb.append(e.getValue()).append('\t').append(e.getKey()).append('\t')
                        .append(wordWeights.containsKey(e.getKey()) ? wordWeights.get(e.getKey())
                                : UserDictionary.DEFAULT_WEIGHT).append('\n');
            }
        }
        return sb.toString();
    }

    /** 次数高的排前面，输出稳定，方便看 diff。 */
    private List<Map.Entry<String, Integer>> sortedFreq() {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(freq.entrySet());
        list.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });
        return list;
    }

    // ---------------- 合并 ----------------

    /**
     * 双向合并：local 的顺序优先（用户本机习惯），remote 独有的追加在后面。
     * 词频取两边的较大值——同一台机器多打几次就会自然涨上去。
     */
    static SyncPayload merge(SyncPayload local, SyncPayload remote) {
        SyncPayload out = new SyncPayload();
        out.time = Math.max(local.time, remote.time);
        // 词频取大
        out.freq.putAll(local.freq);
        for (Map.Entry<String, Integer> e : remote.freq.entrySet()) {
            Integer old = out.freq.get(e.getKey());
            if (old == null || e.getValue() > old) out.freq.put(e.getKey(), e.getValue());
        }
        // 最后使用时间取较新值，保留衰减排序所需信息。
        out.freqTimes.putAll(local.freqTimes);
        for (Map.Entry<String, Long> e : remote.freqTimes.entrySet()) {
            Long old = out.freqTimes.get(e.getKey());
            if (old == null || e.getValue() > old) out.freqTimes.put(e.getKey(), e.getValue());
        }
        out.downrankedWords.addAll(local.downrankedWords);
        out.downrankedWords.addAll(remote.downrankedWords);
        // 常用语并集，本地顺序优先
        for (String s : local.phrases) {
            if (!out.phrases.contains(s)) out.phrases.add(s);
        }
        for (String s : remote.phrases) {
            if (!out.phrases.contains(s)) out.phrases.add(s);
        }
        while (out.phrases.size() > PHRASE_LIMIT) out.phrases.remove(out.phrases.size() - 1);
        // 自造词并集，本地读音优先
        out.words.putAll(local.words);
        out.wordWeights.putAll(local.wordWeights);
        for (Map.Entry<String, String> e : remote.words.entrySet()) {
            if (!out.words.containsKey(e.getKey())) {
                out.words.put(e.getKey(), e.getValue());
                out.wordWeights.put(e.getKey(), remote.wordWeights.containsKey(e.getKey())
                        ? remote.wordWeights.get(e.getKey()) : UserDictionary.DEFAULT_WEIGHT);
            }
        }
        // 本地词条顺序优先；只在达到统一上限时裁剪远程追加项。
        while (out.words.size() > WORD_LIMIT) {
            String last = null;
            for (String word : out.words.keySet()) last = word;
            if (last == null) break;
            out.words.remove(last);
            out.wordWeights.remove(last);
        }
        return out;
    }

    /** 变化摘要，给界面显示用。 */
    String summary() {
        return "词频 " + freq.size() + " 条 / 常用语 " + phrases.size()
                + " 条 / 自造词 " + words.size() + " 个";
    }
}
