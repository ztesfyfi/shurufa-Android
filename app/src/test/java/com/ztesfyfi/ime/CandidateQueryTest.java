package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** CandidateQuery 的查询计划：普通拼音、逐字单字补充、异常兜底。 */
public class CandidateQueryTest {

    private static Dictionary dict() {
        Dictionary d = Dictionary.empty(null);
        d.addWord("你好", "ni hao", 100);
        d.addWord("拟好", "ni hao", 60);
        d.addWord("你", "ni", 80);
        d.addWord("化", "hua", 90);
        d.addWord("化石", "hua shi", 120);
        return d;
    }

    private static Dictionary.Freq noFreq() {
        return new Dictionary.Freq() {
            @Override public int count(String word) { return 0; }
            @Override public long lastUsed(String word) { return 0; }
            @Override public int penalty(String word) { return 0; }
        };
    }

    @Test
    public void pinyinLookup_returnsWordEntries() {
        CandidateQuery.Result r = CandidateQuery.lookup(dict(), null,
                "pinyin", "nihao", "", 0, noFreq());
        // 未启用切分时 singles 为 null
        assertTrue(r.singles == null || r.singles.isEmpty());
        List<String> words = wordsOf(r.hits);
        assertTrue(words.contains("你好"));
        assertTrue(words.contains("拟好"));
    }

    @Test
    public void pinyinLookup_withFirstCut_suppliesFirstSyllableSingles() {
        CandidateQuery.Result r = CandidateQuery.lookup(dict(), null,
                "pinyin", "huashi", "", 3, noFreq());
        // 第一音节 hua 的单字「化」补进 singles，供逐字组词
        assertTrue(wordsOf(r.singles).contains("化"));
        assertTrue(wordsOf(r.hits).contains("化石"));
    }

    @Test
    public void uMode_usesUserDictionary() {
        // uDict 为 null 时走 userDictionary 分支不应崩溃：兜底返回空结果
        CandidateQuery.Result r = CandidateQuery.lookup(dict(), null,
                "u", "nihao", "", 0, noFreq());
        assertNotNull(r.hits);
        assertTrue(r.hits.isEmpty());
    }

    @Test
    public void nullDictionary_fallsBackToEmptyHits() {
        CandidateQuery.Result r = CandidateQuery.lookup(null, null,
                "pinyin", "nihao", "", 0, noFreq());
        assertTrue(r.hits.isEmpty());
    }

    private static List<String> wordsOf(List<Dictionary.Entry> entries) {
        assertNotNull(entries);
        List<String> out = new java.util.ArrayList<>();
        for (Dictionary.Entry e : entries) out.add(e.word);
        return out;
    }
}
