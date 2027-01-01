package com.ztesfyfi.ime;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class PinyinEngineRegressionTest {
    private static Dictionary.Entry phrase(String code, String abbr, int... syllables) {
        long bits = 0;
        for (int i = 0; i < syllables.length && i < 12; i++)
            bits |= ((long) syllables[i] & 0xF) << (i * 4);
        return new Dictionary.Entry(code, "测试词", 100, abbr, bits);
    }

    @Test public void firstScreenCandidatesAreCappedWithoutChangingOrder() {
        java.util.List<Dictionary.Entry> source = new java.util.ArrayList<>();
        for (int i = 0; i < 15; i++) {
            source.add(new Dictionary.Entry("code" + i, "词" + i, 100, "c", 0));
        }

        List<Dictionary.Entry> firstPage = Dictionary.firstScreenCandidates(source);

        assertEquals(10, firstPage.size());
        for (int i = 0; i < firstPage.size(); i++) {
            assertSame(source.get(i), firstPage.get(i));
        }
        assertEquals(15, source.size());
        assertEquals("词10", source.get(10).word); // remaining candidates stay available to paging
    }

    @Test public void firstScreenCandidatesHandleShortAndEmptyLists() {
        List<Dictionary.Entry> source = java.util.Collections.singletonList(
                new Dictionary.Entry("ni", "你", 100, "n", 0));
        assertSame(source, Dictionary.firstScreenCandidates(source));
        assertTrue(Dictionary.firstScreenCandidates(java.util.Collections.emptyList()).isEmpty());
        assertTrue(Dictionary.firstScreenCandidates(null).isEmpty());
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

    @Test public void smartPinyinRejectsInputOutsideWordSyllables() {
        Dictionary.Entry e = phrase("nihao", "nh", 2, 3);
        assertEquals(2, Dictionary.smartMatch(e, "nh"));
        assertEquals(2, Dictionary.smartMatch(e, "nihao"));
        assertEquals(0, Dictionary.smartMatch(e, "nix"));
        assertEquals(0, Dictionary.smartMatch(e, "nihaoo"));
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

    @Test public void smartPinyinSupportsZeroInitialAndMixedSyllables() {
        Dictionary.Entry zeroInitial = phrase("aihao", "ah", 2, 3);
        assertEquals(2, Dictionary.smartMatch(zeroInitial, "aihao"));
        assertEquals(2, Dictionary.smartMatch(zeroInitial, "ah"));
        assertEquals(2, Dictionary.smartMatch(zeroInitial, "aih"));
        Dictionary.Entry mixed = phrase("zhongguoren", "zgr", 5, 3, 3);
        assertEquals(2, Dictionary.smartMatch(mixed, "zhonggr"));
    }

    @Test public void fuzzyPinyinCoversMoreCommonFinalConfusions() {
        assertEquals("suan", Dictionary.fuzzy("suang"));
        assertEquals("jian", Dictionary.fuzzy("jiang"));
        assertEquals("zuan", Dictionary.fuzzy("zhuang"));
        assertEquals("cuan", Dictionary.fuzzy("chuang"));
        assertEquals("suan", Dictionary.fuzzy("shuang"));
    }

    @Test public void dynamicWordFrequencyGrowsWithUseButHasACap() {
        assertEquals(0, Dictionary.dynamicFreqBoost(0));
        assertTrue(Dictionary.dynamicFreqBoost(1) > 0);
        assertTrue(Dictionary.dynamicFreqBoost(10) > Dictionary.dynamicFreqBoost(1));
        assertTrue(Dictionary.dynamicFreqBoost(99) <= Dictionary.DYNAMIC_FREQ_MAX);
        assertEquals(Dictionary.dynamicFreqBoost(99), Dictionary.dynamicFreqBoost(1000));
    }

    @Test public void dynamicWordFrequencyDecaysSmoothlyOverTime() {
        long now = 2_000_000_000_000L;
        assertEquals(1.0, Dictionary.decay(now, now), 0.0001);
        assertEquals(0.5, Dictionary.decay(now, now - 30L * 86400000L), 0.0001);
        assertTrue(Dictionary.decay(now, now - 90L * 86400000L)
                < Dictionary.decay(now, now - 30L * 86400000L));
        assertTrue(Dictionary.decay(now, now - 365L * 86400000L) >= 0.05);
    }

    @Test public void learnedSingleCharactersReceiveStrongerFrequencyBoost() {
        assertTrue(Dictionary.dynamicCharFreqBoost("是", 99)
                > Dictionary.dynamicFreqBoost(99));
        // 常用单字需要能与词库最高静态权重（20,000）竞争。
        assertTrue(Dictionary.dynamicCharFreqBoost("是", 5) > 20000);
        assertEquals(Dictionary.dynamicFreqBoost(99),
                Dictionary.dynamicCharFreqBoost("你好", 99));
        assertEquals(Dictionary.dynamicFreqBoost(99),
                Dictionary.dynamicCharFreqBoost("A", 99));
    }

    @Test public void learnedCommonCharacterCanOutrankHeavierSingleCharacterAtSameMatchLevel() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("是", "shi", 1);
        dictionary.addWord("事", "shi", 20000);
        long now = System.currentTimeMillis();
        Dictionary.Freq freq = new Dictionary.Freq() {
            @Override public int count(String word) { return "是".equals(word) ? 5 : 0; }
            @Override public long lastUsed(String word) { return now; }
        };

        assertEquals("是", dictionary.lookup("pinyin", "shi", freq).get(0).word);
    }

    @Test public void learnedCharacterCannotOutrankMoreAccurateMatchLevel() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("你", "ni", 1);
        dictionary.addWord("你好", "ni hao", 20000);
        long now = System.currentTimeMillis();
        Dictionary.Freq freq = new Dictionary.Freq() {
            @Override public int count(String word) { return "你好".equals(word) ? 99 : 0; }
            @Override public long lastUsed(String word) { return now; }
        };

        assertEquals("你", dictionary.lookup("pinyin", "ni", freq).get(0).word);
    }

    @Test public void removingUserWordRemovesOnlyRuntimeEntry() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("测试词", "ce shi ci", 8000);
        assertTrue(dictionary.hasWord("测试词"));
        assertEquals(1, dictionary.size());

        dictionary.removeWord("测试词", "ce shi ci");
        assertFalse(dictionary.hasWord("测试词"));
        assertEquals(0, dictionary.size());

        // 删除同一条用户词是幂等的，不会影响词库状态。
        dictionary.removeWord("测试词", "ce shi ci");
        assertEquals(0, dictionary.size());
    }

    @Test public void singleCharacterCandidatesRemainAvailableWithoutPhraseHit() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("北", "bei", 8000);
        dictionary.addWord("京", "jing", 8000);

        assertEquals("北", dictionary.lookup("pinyin", "bei").get(0).word);
        assertEquals("北", dictionary.singleChars("bei").get(0).word);
    }

    @Test public void supplementaryHanCharactersAreIndexedByFullCodePoint() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("𠀀", "he", 9000);
        assertEquals("he", dictionary.charPinyin(0x20000));
        assertEquals("𠀀", dictionary.singleChars("he").get(0).word);
        assertTrue(new Dictionary.Entry("he", "𠀀", 1, "h", 0).rare);
    }

    @Test public void extensionCharactersUseDictionaryWeightForRareClassification() {
        assertTrue(new Dictionary.Entry("qiu", "㐀", 1, "q", 0).rare);
        assertFalse(new Dictionary.Entry("qiu", "㐀", 500, "q", 0).rare);
        assertTrue(new Dictionary.Entry("yi", "𬻿", 8000, "y", 0).rare);
        assertFalse(new Dictionary.Entry("ni", "你", 1, "n", 0).rare);
    }

    @Test public void supplementaryHanIsRemovedFromDefaultCandidateResults() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("𬻿", "yi", 8000);
        dictionary.addWord("一", "yi", 10000);

        List<Dictionary.Entry> raw = dictionary.lookup("pinyin", "yi");
        assertTrue(raw.stream().anyMatch(entry -> "𬻿".equals(entry.word)));
        assertFalse(Dictionary.filterRareCandidates(raw, false).stream()
                .anyMatch(entry -> "𬻿".equals(entry.word)));
        assertTrue(Dictionary.filterRareCandidates(raw, false).stream()
                .anyMatch(entry -> "一".equals(entry.word)));
        assertTrue(Dictionary.filterRareCandidates(raw, true).stream()
                .anyMatch(entry -> "𬻿".equals(entry.word)));
    }

    @Test public void downrankedUserWordsLoseTheirSpecialPriority() {
        assertTrue(Dictionary.shouldPrioritizeUserWord(true, 0));
        assertFalse(Dictionary.shouldPrioritizeUserWord(true, 12000));
        assertFalse(Dictionary.shouldPrioritizeUserWord(false, 0));
    }

    @Test public void exactPinyinMatchAlwaysRanksAbovePrefixMatch() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("你好", "ni hao", 20000);
        dictionary.addWord("你", "ni", 1);

        assertEquals("你", dictionary.lookup("pinyin", "ni").get(0).word);
    }

    @Test public void userWordPriorityDoesNotCrossMatchLevels() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("你好", "ni hao", 20000);
        dictionary.addWord("你", "ni", 1);

        List<Dictionary.Entry> hits = dictionary.lookup("pinyin", "ni");
        assertEquals("你", hits.get(0).word);
        assertTrue(hits.stream().anyMatch(entry -> "你好".equals(entry.word)));
    }

    @Test public void pinyinConvertsToT9Digits() {
        assertEquals("64426", Dictionary.toT9("nihao"));
        assertEquals("9684", Dictionary.toT9("youi"));
    }

    @Test public void clearingRuntimeUserWordsRemovesOldCandidatesImmediately() {
        Dictionary dictionary = Dictionary.empty(null);
        UserDictionary.Entry oldWord = new UserDictionary.Entry("ce shi", "测试词", 8000);
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.emptyList(), java.util.Collections.singletonList(oldWord));

        assertTrue(dictionary.lookup("pinyin", "ceshi").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));

        // Mirrors loadUserWords when the persisted user_words value becomes empty.
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.singletonList(oldWord),
                java.util.Collections.emptyList());

        assertFalse(dictionary.lookup("pinyin", "ceshi").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));
        assertFalse(dictionary.hasWord("测试词"));
    }

    @Test public void replacingRuntimeUserWordsLeavesOnlyTheNewSnapshot() {
        Dictionary dictionary = Dictionary.empty(null);
        UserDictionary.Entry oldWord = new UserDictionary.Entry("ce shi", "测试词", 8000);
        UserDictionary.Entry newWord = new UserDictionary.Entry("xin ci", "新词", 8000);
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.emptyList(), java.util.Collections.singletonList(oldWord));

        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.singletonList(oldWord), java.util.Collections.singletonList(newWord));

        assertFalse(dictionary.lookup("pinyin", "ceshi").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));
        assertTrue(dictionary.lookup("pinyin", "xinci").stream()
                .anyMatch(entry -> "新词".equals(entry.word)));
    }

    @Test public void runtimeUserWordReplacementIsSafeBeforeDictionaryLoads() {
        UserDictionary.Entry word = new UserDictionary.Entry("ce shi", "测试词", 8000);
        UserDictionary.replaceRuntimeEntries(null,
                java.util.Collections.emptyList(), java.util.Collections.singletonList(word));
    }

    @Test public void batchReplacementInvalidatesCharacterPinyinCache() {
        Dictionary dictionary = Dictionary.empty(null);
        UserDictionary.Entry oldWord = new UserDictionary.Entry("ce", "测", 8000);
        UserDictionary.Entry newWord = new UserDictionary.Entry("xin", "新", 8000);

        assertNull(dictionary.charPinyin("测".codePointAt(0)));
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.emptyList(), java.util.Collections.singletonList(oldWord));
        assertEquals("ce", dictionary.charPinyin("测".codePointAt(0)));

        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.singletonList(oldWord), java.util.Collections.singletonList(newWord));
        assertNull(dictionary.charPinyin("测".codePointAt(0)));
        assertEquals("xin", dictionary.charPinyin("新".codePointAt(0)));
    }

    @Test public void replacingPronunciationForSameUserWordRemovesOldCandidate() {
        Dictionary dictionary = Dictionary.empty(null);
        UserDictionary.Entry oldWord = new UserDictionary.Entry("zhong hang", "重行", 8000);
        UserDictionary.Entry newWord = new UserDictionary.Entry("chong xing", "重行", 9000);
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.emptyList(), java.util.Collections.singletonList(oldWord));
        UserDictionary.replaceRuntimeEntries(dictionary,
                java.util.Collections.singletonList(oldWord), java.util.Collections.singletonList(newWord));

        assertFalse(dictionary.lookup("pinyin", "zhonghang").stream()
                .anyMatch(entry -> "重行".equals(entry.word)));
        assertTrue(dictionary.lookup("pinyin", "chongxing").stream()
                .anyMatch(entry -> "重行".equals(entry.word)));
    }

    @Test public void removalRecoversWhenAddedKeyMarkerWasLost() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("测试词", "ce shi ci", 8000);

        java.lang.reflect.Field field = Dictionary.class.getDeclaredField("addedKeys");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Set<String> addedKeys = (java.util.Set<String>) field.get(dictionary);
        addedKeys.remove("测试词\u0000ceshici");

        dictionary.removeWord("测试词", "ce shi ci");
        assertFalse(dictionary.lookup("pinyin", "ceshici").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));
    }

    @Test public void addingAndRemovingUserWordsKeepsWarmT9IndexAligned() {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("测试词", "ce shi ci", 8000);
        dictionary.warm("pinyin9");
        assertTrue(dictionary.lookup("pinyin9", "23").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));

        dictionary.removeWord("测试词", "ce shi ci");
        assertFalse(dictionary.lookup("pinyin9", "23").stream()
                .anyMatch(entry -> "测试词".equals(entry.word)));
    }

    @Test public void pinyinFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("是", "shi", 100);
        java.util.concurrent.CountDownLatch callbackEntered =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseCallback =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> lookup = pool.submit(() ->
                    dictionary.lookup("pinyin", "shi", new Dictionary.Freq() {
                        @Override public int count(String word) { return 1; }
                        @Override public long lastUsed(String word) { return System.currentTimeMillis(); }
                        @Override public int penalty(String word) {
                            callbackEntered.countDown();
                            try {
                                if (!releaseCallback.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                                    throw new AssertionError("timed out waiting to release frequency callback");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new AssertionError(e);
                            }
                            return 0;
                        }
                    }));
            assertTrue("lookup should reach frequency callback",
                    callbackEntered.await(1, java.util.concurrent.TimeUnit.SECONDS));

            java.util.concurrent.Future<?> writer = pool.submit(
                    () -> dictionary.addWord("动态词", "dong tai ci", 8000));
            // The lookup callback is deliberately blocked. A runtime update must still
            // acquire the Dictionary monitor because scoring now happens outside it.
            writer.get(1, java.util.concurrent.TimeUnit.SECONDS);
            releaseCallback.countDown();
            lookup.get(1, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue(dictionary.hasWord("动态词"));
            assertTrue(dictionary.lookup("pinyin", "dongtai").stream()
                    .anyMatch(entry -> "动态词".equals(entry.word)));
        } finally {
            releaseCallback.countDown();
            pool.shutdownNow();
        }
    }

    @Test public void concurrentLookupAndRuntimeWordUpdatesStayConsistent() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("基础词", "ji chu ci", 8000);

        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> reader = pool.submit(() -> {
                for (int i = 0; i < 300; i++) {
                    dictionary.lookup("pinyin", "jichu");
                    dictionary.singleChars("ji");
                    dictionary.hasWord("动态词");
                    dictionary.charPinyin('基');
                }
            });
            java.util.concurrent.Future<?> writer = pool.submit(() -> {
                for (int i = 0; i < 300; i++) {
                    dictionary.addWord("动态词", "dong tai ci", 8000);
                    dictionary.removeWord("动态词", "dong tai ci");
                }
            });
            reader.get();
            writer.get();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test public void spaceCommitPolicyCoversChineseAndEnglishStates() {
        assertEquals(InputCommitPolicy.Action.INSERT_SPACE,
                InputCommitPolicy.forSpace(false, false, false));
        assertEquals(InputCommitPolicy.Action.INSERT_SPACE,
                InputCommitPolicy.forSpace(false, true, false));
        assertEquals(InputCommitPolicy.Action.COMMIT_FIRST_CANDIDATE,
                InputCommitPolicy.forSpace(false, true, true));
        assertEquals(InputCommitPolicy.Action.INSERT_SPACE,
                InputCommitPolicy.forSpace(true, false, false));
        assertEquals(InputCommitPolicy.Action.INSERT_SPACE,
                InputCommitPolicy.forSpace(true, true, true));
    }

    @Test public void enterCommitPolicyCommitsRawCodeOrForwardsEditorEnter() {
        assertEquals(InputCommitPolicy.Action.SEND_EDITOR_ENTER,
                InputCommitPolicy.forEnter(false));
        assertEquals(InputCommitPolicy.Action.COMMIT_RAW_COMPOSING,
                InputCommitPolicy.forEnter(true));
    }
}
