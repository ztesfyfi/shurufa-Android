package com.ztesfyfi.ime;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Shared parser/serializer for personal pinyin dictionaries.
 *
 * Canonical format: syllable-separated-pinyin TAB word TAB weight.
 * Legacy two-column rows (pinyin TAB word) remain readable.
 */
public final class UserDictionary {
    public static final int DEFAULT_WEIGHT = 8000;
    public static final int MAX_ENTRIES = 5000;

    public interface PinyinResolver {
        String pinyinFor(int codePoint);
    }

    public static final class Entry {
        public final String pinyin;
        public final String word;
        public final int weight;

        public Entry(String pinyin, String word, int weight) {
            this.pinyin = normalizePinyin(pinyin);
            this.word = word == null ? "" : word.trim();
            this.weight = Math.max(1, Math.min(1000000, weight));
        }
    }

    private UserDictionary() { }

    public static LinkedHashMap<String, Entry> parse(String source, PinyinResolver resolver) {
        LinkedHashMap<String, Entry> result = new LinkedHashMap<>();
        if (source == null || source.isEmpty()) return result;
        String text = source;
        boolean yamlHeader = false;
        boolean yamlBody = false;
        // Scan one line at a time instead of String.split(): split allocates an
        // array for the entire input before the first cancellation check.
        int lineStart = 0;
        while (lineStart <= text.length()) {
            // Allow superseded background loads to stop before allocating/parsing
            // another line, including dictionaries with thousands of entries.
            if (Thread.currentThread().isInterrupted()) return result;
            int lineEnd = text.indexOf('\\n', lineStart);
            if (lineEnd < 0) lineEnd = text.length();
            String raw = text.substring(lineStart, lineEnd);
            if (raw.endsWith("\\r")) raw = raw.substring(0, raw.length() - 1);
            raw = raw.replace("\\uFEFF", "");
            String line = raw.trim();
            lineStart = lineEnd + 1;
            if (lineEnd == text.length()) lineStart = text.length() + 1;
            if (line.isEmpty() || line.startsWith("#")) continue;
            if ("---".equals(line)) { yamlHeader = true; yamlBody = false; continue; }
            if (yamlHeader && "...".equals(line)) { yamlBody = true; continue; }
            if (yamlHeader && !yamlBody) continue;
            if (!yamlHeader && (line.startsWith("name:") || line.startsWith("version:")
                    || line.startsWith("sort:"))) { yamlHeader = true; continue; }

            String pinyin = "";
            String word = "";
            int weight = DEFAULT_WEIGHT;
            String[] columns = line.split("\\t", -1);
            if (columns.length >= 2) {
                String first = columns[0].trim();
                String second = columns[1].trim();
                if ("pinyin".equalsIgnoreCase(first) && "word".equalsIgnoreCase(second)
                        || first.contains("拼音") && second.contains("词")) continue;
                if (yamlBody) {
                    word = first;
                    pinyin = second;
                } else {
                    pinyin = first;
                    word = second;
                }
                if (columns.length >= 3) {
                    try { weight = Integer.parseInt(columns[2].trim()); }
                    catch (NumberFormatException ignored) { weight = DEFAULT_WEIGHT; }
                }
            } else {
                int split = line.lastIndexOf(' ');
                if (split > 0 && looksLikePinyin(line.substring(0, split))) {
                    pinyin = line.substring(0, split).trim();
                    word = line.substring(split + 1).trim();
                } else {
                    word = line;
                }
            }

            if (!looksLikeWord(word)) continue;
            if (pinyin.isEmpty()) pinyin = derivePinyin(word, resolver);
            pinyin = normalizePinyin(pinyin);
            if (pinyin.isEmpty()) continue;

            Entry entry = new Entry(pinyin, word, weight);
            // The runtime engine stores one pronunciation per word. Prefer the
            // latest imported row while retaining a stable insertion order.
            result.put(word, entry);
            if (result.size() >= MAX_ENTRIES) break;
        }
        return result;
    }

    /** Replace runtime user words atomically from the caller's perspective. */
    public static void replaceRuntimeEntries(Dictionary dictionary,
                                              Iterable<Entry> previous,
                                              Iterable<Entry> replacement) {
        if (dictionary == null) return;
        dictionary.replaceRuntimeUserWords(previous, replacement);
    }

    public static String serialize(Iterable<Entry> entries) {
        StringBuilder out = new StringBuilder();
        if (entries == null) return "";
        for (Entry entry : entries) {
            if (entry == null || entry.word.isEmpty() || entry.pinyin.isEmpty()) continue;
            out.append(entry.pinyin).append('\t')
                    .append(entry.word).append('\t')
                    .append(entry.weight).append('\n');
        }
        return out.toString();
    }

    public static String derivePinyin(String word, PinyinResolver resolver) {
        if (resolver == null || word == null || word.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (int offset = 0; offset < word.length();) {
            int cp = word.codePointAt(offset);
            String syllable = resolver.pinyinFor(cp);
            syllable = normalizePinyin(syllable);
            if (syllable.isEmpty()) return "";
            if (out.length() > 0) out.append(' ');
            out.append(syllable.replace(" ", ""));
            offset += Character.charCount(cp);
        }
        return out.toString();
    }

    public static String normalizePinyin(String value) {
        if (value == null) return "";
        String s = value.trim().toLowerCase(Locale.ROOT).replace('ü', 'v');
        StringBuilder out = new StringBuilder(s.length());
        boolean previousSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') {
                out.append(c);
                previousSpace = false;
            } else if (Character.isWhitespace(c) || c == '\u3000') {
                if (!previousSpace && out.length() > 0) out.append(' ');
                previousSpace = true;
            } else {
                return "";
            }
        }
        int n = out.length();
        if (n > 0 && out.charAt(n - 1) == ' ') out.setLength(n - 1);
        return out.toString();
    }

    private static boolean looksLikePinyin(String value) {
        return !normalizePinyin(value).isEmpty();
    }

    private static boolean looksLikeWord(String word) {
        if (word == null || word.isEmpty() || word.length() > 48
                || word.indexOf('\t') >= 0 || word.indexOf('\n') >= 0) return false;
        boolean visible = false;
        for (int i = 0; i < word.length();) {
            int cp = word.codePointAt(i);
            if (Character.isISOControl(cp)) return false;
            if (Character.isWhitespace(cp)) return false;
            visible = true;
            i += Character.charCount(cp);
        }
        return visible;
    }
}
