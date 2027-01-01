package com.ztesfyfi.ime;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 拼音多音节切分（ARCHITECTURE 第 3 层纯逻辑）。
 * 列出词库中确实存在的完整音节切分，不替用户自动决定；
 * 音节是否存在由调用端注入（词库查询），本类保持无词库依赖、可单测。
 */
final class PinyinSplit {

    /** 最多 32 种，避免歧义编码导致弹窗膨胀。 */
    private static final int MAX_OPTIONS = 32;

    private PinyinSplit() {
    }

    /** 只有用户明确选择多音节切分时才启用逐字候选；返回第一音节长度（0 = 未启用）。 */
    static int firstCut(String selectedSplit, String code) {
        if (selectedSplit == null || selectedSplit.indexOf('\'') < 0) return 0;
        if (!selectedSplit.replace("'", "").equals(code)) return 0;
        return selectedSplit.indexOf('\'');
    }

    /** 递归枚举词库中存在的单字音节切分，音节间用 ' 连接。 */
    static List<String> options(String code, Predicate<String> hasSyllable) {
        List<String> out = new ArrayList<>();
        if (code == null || code.length() < 2 || code.length() > 16) return out;
        collect(code, 0, new StringBuilder(), out, hasSyllable);
        return out;
    }

    private static void collect(String code, int offset, StringBuilder current,
                                List<String> out, Predicate<String> hasSyllable) {
        if (out.size() >= MAX_OPTIONS) return;
        if (offset == code.length()) {
            if (current.length() > 0) out.add(current.toString());
            return;
        }
        int endLimit = Math.min(code.length(), offset + 6);
        for (int end = endLimit; end > offset; end--) {
            String syllable = code.substring(offset, end);
            // n/m 只可能作为特殊感叹字注音，不作为普通音节；a/e/o 保留。
            if (syllable.length() == 1 && !("a".equals(syllable)
                    || "e".equals(syllable) || "o".equals(syllable))) continue;
            if (!hasSyllable.test(syllable)) continue;
            int oldLength = current.length();
            if (oldLength > 0) current.append("'");
            current.append(syllable);
            collect(code, end, current, out, hasSyllable);
            current.setLength(oldLength);
            if (out.size() >= MAX_OPTIONS) return;
        }
    }
}
