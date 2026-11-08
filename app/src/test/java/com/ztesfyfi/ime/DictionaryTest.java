package com.ztesfyfi.ime;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 输入候选核心算法的轻量回归测试，不依赖 Android Context 或设备。 */
public class DictionaryTest {

    private static Dictionary.Entry word(String code, String word, String abbr,
                                         int... syllableLengths) {
        long bits = 0;
        for (int i = 0; i < syllableLengths.length; i++) {
            bits |= ((long) syllableLengths[i]) << (i * 4);
        }
        return new Dictionary.Entry(code, word, 100, abbr, bits);
    }

    @Test
    public void toT9UsesStandardKeyMapping() {
        assertEquals("64426", Dictionary.toT9("nihao"));
        assertEquals("33", Dictionary.toT9("de"));
        assertEquals("", Dictionary.toT9(""));
    }

    @Test
    public void smartPinyinMatchesFullAbbreviatedAndMixedInput() {
        Dictionary.Entry entry = word("haojiahuo", "好家伙", "hjh", 3, 3, 3);

        assertEquals(2, Dictionary.smartMatch(entry, "haojiahuo"));
        assertEquals(2, Dictionary.smartMatch(entry, "hjh"));
        assertEquals(2, Dictionary.smartMatch(entry, "haojh"));
        assertEquals(1, Dictionary.smartMatch(entry, "hao"));
        assertEquals(0, Dictionary.smartMatch(entry, "haox"));
    }

    @Test
    public void smartPinyinRejectsInputOutsideWordSyllables() {
        // ni = 2 个字母，hao = 3 个字母。
        Dictionary.Entry entry = word("nihao", "你好", "nh", 2, 3);

        assertEquals(2, Dictionary.smartMatch(entry, "nh"));
        assertEquals(2, Dictionary.smartMatch(entry, "nihao"));
        assertEquals(0, Dictionary.smartMatch(entry, "nix"));
        assertEquals(0, Dictionary.smartMatch(entry, "nihaoo"));
    }

    @Test
    public void frequencyDecayUsesExpectedAgeBands() {
        // 使用真实量级的毫秒时间戳，确保回退到 180 天时仍大于 0。
        long now = 2_000_000_000_000L;
        long day = 86_400_000L;

        assertEquals(1.0, Dictionary.decay(now, now), 0.0001);
        assertEquals(1.0, Dictionary.decay(now, now - 3 * day), 0.0001);
        assertEquals(0.8, Dictionary.decay(now, now - 10 * day), 0.0001);
        assertEquals(0.55, Dictionary.decay(now, now - 30 * day), 0.0001);
        assertEquals(0.3, Dictionary.decay(now, now - 90 * day), 0.0001);
        assertEquals(0.12, Dictionary.decay(now, now - 180 * day), 0.0001);
    }

    @Test
    public void missingOrFutureFrequencyTimestampDoesNotPenalizeWord() {
        long now = 2_000_000_000_000L;

        assertEquals(1.0, Dictionary.decay(now, 0), 0.0001);
        assertEquals(1.0, Dictionary.decay(now, now + 60_000L), 0.0001);
    }
}
