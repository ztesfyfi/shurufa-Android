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
        assertEquals("nihao", ShuangPin.toPinyin("nihc"));
        assertEquals("zhongguo", ShuangPin.toPinyin("vsgo"));
        assertEquals("", ShuangPin.toPinyin(""));
    }

    @Test public void xiaoheShuangpinHandlesFlypyFinalsAndZeroInitials() {
        assertEquals("ai", ShuangPin.toPinyin("ad"));
        assertEquals("eng", ShuangPin.toPinyin("eg"));
        assertEquals("a", ShuangPin.toPinyin("aa"));
        assertEquals("o", ShuangPin.toPinyin("oo"));
        assertEquals("e", ShuangPin.toPinyin("ee"));
        assertEquals("ka", ShuangPin.toPinyin("ka"));
    }

    @Test public void xiaoheShuangpinIsCaseInsensitive() {
        assertEquals("nihao", ShuangPin.toPinyin("NIHC"));
        assertEquals("zhongguo", ShuangPin.toPinyin("VSGO"));
    }

    @Test public void pinyinInputIsCanonicalizedBeforeLookup() {
        assertEquals("nihao", Dictionary.normalizePinyinInput("NIHAO"));
        assertEquals("nv", Dictionary.normalizePinyinInput("NÜ"));
        assertEquals("", Dictionary.normalizePinyinInput("ni'hao"));
        assertEquals("", Dictionary.normalizePinyinInput("你好"));
        assertEquals("", Dictionary.normalizePinyinInput(null));
    }

    @Test public void xiaoheShuangpinResolvesContextSensitiveVFinal() {
        assertEquals("dui", ShuangPin.toPinyin("dv"));
        assertEquals("ju", ShuangPin.toPinyin("jv"));
        assertEquals("nv", ShuangPin.toPinyin("nv"));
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
        assertEquals("zongsan", Dictionary.fuzzy("zhongshang"));
        assertEquals("lin", Dictionary.fuzzy("ling"));
        assertEquals("zen", Dictionary.fuzzy("zheng"));
    }

    @Test public void pinyinConvertsToT9Digits() {
        assertEquals("64426", Dictionary.toT9("nihao"));
        assertEquals("9684", Dictionary.toT9("youi"));
    }
}
