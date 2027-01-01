package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** PinyinSplit 的切分枚举与 firstCut 语义。 */
public class PinyinSplitTest {

    /** 造一个只有指定音节的「词库」。 */
    private static java.util.function.Predicate<String> syllables(String... set) {
        return new HashSet<>(Arrays.asList(set))::contains;
    }

    @Test
    public void firstCut_zeroWhenNoSplitSelected() {
        assertEquals(0, PinyinSplit.firstCut(null, "huashi"));
        assertEquals(0, PinyinSplit.firstCut("huashi", "huashi"));
        assertEquals(0, PinyinSplit.firstCut("hua'shi", "hua")); // 编码不匹配
        assertEquals(3, PinyinSplit.firstCut("hua'shi", "huashi"));
        assertEquals(2, PinyinSplit.firstCut("ni'hao", "nihao"));
    }

    @Test
    public void options_enumeratesOnlyRealSyllableSplits() {
        List<String> out = PinyinSplit.options("nihao",
                syllables("ni", "hao", "h", "a", "o", "na", "nh"));
        // 只有 ni+hao 是完整合法切分；单字母 h/n 不合法（a/e/o 除外）
        assertTrue(out.contains("ni'hao"));
        assertFalse2(out, "nh'a'o");
        assertFalse2(out, "ni'h'a'o");
    }

    @Test
    public void options_allowsAEO_alone() {
        // a/o/e 是感叹字，允许单音节
        List<String> out = PinyinSplit.options("ao", syllables("a", "o"));
        assertTrue(out.contains("a'o"));
    }

    @Test
    public void options_rejectsShortAndLongCodes() {
        assertTrue(PinyinSplit.options("a", syllables("a")).isEmpty());
        assertTrue(PinyinSplit.options(null, syllables("a")).isEmpty());
        assertTrue(PinyinSplit.options("abcdefghijklmnopqrstuvwxyz",
                syllables("abcdefghijklmnopqrstuvwxyz")).isEmpty());
    }

    @Test
    public void options_capsAt32() {
        // 全部音节存在时结果不超过 32 种
        List<String> out = PinyinSplit.options("aaaaaa", syllables("a", "aa", "aaa"));
        assertTrue(out.size() <= 32);
    }

    private static void assertFalse2(List<String> list, String value) {
        if (list.contains(value)) {
            throw new AssertionError("不应出现切分: " + value + " 实际=" + list);
        }
    }
}
