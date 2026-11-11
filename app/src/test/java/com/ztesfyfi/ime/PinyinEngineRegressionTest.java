package com.ztesfyfi.ime;

import org.junit.Test;
import static org.junit.Assert.*;

public class PinyinEngineRegressionTest {
    private static Dictionary.Entry phrase(String code, String abbr, int... syllables) {
        long bits = 0;
        for (int i = 0; i < syllables.length && i < 12; i++)
            bits |= ((long) syllables[i] & 0xF) << (i * 4);
        return new Dictionary.Entry(code, "测试词", 100, abbr, bits);
    }

    @Test public void xiaoheShuangpinMapsCommonWords() {
        assertEquals("nihao", ShuangPin.toPinyin("nich"));
        assertEquals("zhongguo", ShuangPin.toPinyin("vsgo"));
        assertEquals("", ShuangPin.toPinyin(""));
    }

    @Test public void xiaoheShuangpinPreservesUnfinishedKey() {
        assertEquals("n", ShuangPin.toPinyin("n"));
    }

    @Test public void smartPinyinAcceptsFullAndAbbreviatedSyllables() {
        Dictionary.Entry e = phrase("haojiahuo", "hjh", 3, 3, 3);
        assertEquals(2, Dictionary.smartMatch(e, "haojiahuo"));
        assertEquals(2, Dictionary.smartMatch(e, "hjh"));
        assertEquals(2, Dictionary.smartMatch(e, "haojh"));
        assertEquals(1, Dictionary.smartMatch(e, "haoj"));
    }

    @Test public void smartPinyinRejectsMismatchedInitials() {
        Dictionary.Entry e = phrase("haojiahuo", "hjh", 3, 3, 3);
        assertEquals(0, Dictionary.smartMatch(e, "haox"));
        assertEquals(0, Dictionary.smartMatch(e, ""));
    }

    @Test public void fuzzyPinyinNormalizesRetroflexAndFinals() {
        assertEquals("zongsang", Dictionary.fuzzy("zhongshang"));
        assertEquals("lin", Dictionary.fuzzy("ling"));
        assertEquals("zen", Dictionary.fuzzy("zheng"));
    }

    @Test public void pinyinConvertsToT9Digits() {
        assertEquals("64426", Dictionary.toT9("nihao"));
        assertEquals("9684", Dictionary.toT9("youi"));
    }
}
