package com.ztesfyfi.ime;

import org.junit.Test;
import java.util.LinkedHashMap;
import static org.junit.Assert.*;

public class UserDictionaryTest {
    private static String resolve(int cp) {
        if (cp == '北') return "bei";
        if (cp == '京') return "jing";
        if (cp == '重') return "zhong";
        if (cp == '庆') return "qing";
        if (cp == '你') return "ni";
        if (cp == '好') return "hao";
        return "";
    }

    @Test public void parsesCanonicalThreeColumnTsv() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("ni hao\t你好\t9000\n", UserDictionaryTest::resolve);
        assertEquals(1, rows.size());
        UserDictionary.Entry e = rows.get("你好");
        assertEquals("ni hao", e.pinyin);
        assertEquals(9000, e.weight);
    }

    @Test public void readsLegacyTwoColumnUserWords() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("bei jing\t北京\n", null);
        assertEquals("bei jing", rows.get("北京").pinyin);
        assertEquals(UserDictionary.DEFAULT_WEIGHT, rows.get("北京").weight);
    }

    @Test public void importsRimeYamlRowsInWordPinyinWeightOrder() {
        String yaml = "name: test\nversion: \"1\"\n...\n你好\tni hao\t1200\n";
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse(yaml, UserDictionaryTest::resolve);
        assertEquals(1, rows.size());
        assertEquals("ni hao", rows.get("你好").pinyin);
        assertEquals(1200, rows.get("你好").weight);
    }

    @Test public void importsPlainWordListByResolvingEachCharacter() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("北京\n你好\n", UserDictionaryTest::resolve);
        assertEquals("bei jing", rows.get("北京").pinyin);
        assertEquals("ni hao", rows.get("你好").pinyin);
    }

    @Test public void importsWhitespacePinyinWordRows() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("bei jing 北京\nni hao 你好\n", UserDictionaryTest::resolve);
        assertEquals("bei jing", rows.get("北京").pinyin);
        assertEquals("ni hao", rows.get("你好").pinyin);
    }

    @Test public void ignoresWordsWithoutResolvablePinyin() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("未收录字\n", UserDictionaryTest::resolve);
        assertTrue(rows.isEmpty());
    }

    @Test public void serializesAndReadsCanonicalRows() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("bei jing\t北京\t7000\n", null);
        String saved = UserDictionary.serialize(rows.values());
        assertEquals("bei jing\t北京\t7000\n", saved);
        assertEquals("bei jing", UserDictionary.parse(saved, null).get("北京").pinyin);
    }

    @Test public void streamingLineScannerPreservesCrLfAndBomCompatibility() {
        String source = "\uFEFFbei jing\\t北京\\t7000\\r\\nni hao\\t你好\\t8000\\r\\n";
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse(source, null);
        assertEquals(2, rows.size());
        assertEquals("bei jing", rows.get("北京").pinyin);
        assertEquals(7000, rows.get("北京").weight);
        assertEquals("ni hao", rows.get("你好").pinyin);
        assertEquals(8000, rows.get("你好").weight);
    }

    @Test public void normalizesUmlautAndWhitespace() {
        assertEquals("nv er", UserDictionary.normalizePinyin("NÜ   ER"));
        assertEquals("", UserDictionary.normalizePinyin("ni'hao"));
    }

    @Test public void duplicateWordsKeepLatestPronunciationAndWeight() {
        LinkedHashMap<String, UserDictionary.Entry> rows =
                UserDictionary.parse("zhong qing\t重庆\t100\nchong qing\t重庆\t800\n", null);
        assertEquals(1, rows.size());
        assertEquals("chong qing", rows.get("重庆").pinyin);
        assertEquals(800, rows.get("重庆").weight);
    }
}
