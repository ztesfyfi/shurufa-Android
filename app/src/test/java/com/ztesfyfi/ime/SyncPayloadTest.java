package com.ztesfyfi.ime;

import org.junit.Test;
import static org.junit.Assert.*;

public class SyncPayloadTest {
    @Test public void syncWordsRoundTripKeepsCanonicalWeightColumn() {
        SyncPayload source = new SyncPayload();
        source.words.put("优化师", "you hua shi");
        source.wordWeights.put("优化师", 9300);

        String serialized = source.serialize();
        assertTrue(serialized.contains("you hua shi\t优化师\t9300\n"));

        SyncPayload parsed = SyncPayload.parse(serialized);
        assertEquals("you hua shi", parsed.words.get("优化师"));
        assertEquals(Integer.valueOf(9300), parsed.wordWeights.get("优化师"));
    }

    @Test public void legacyTwoColumnCloudWordsRemainReadable() {
        SyncPayload parsed = SyncPayload.parse(
                "MYIME-SYNC 1\n[WORDS]\nbei jing\t北京\n");
        assertEquals("bei jing", parsed.words.get("北京"));
        assertEquals(Integer.valueOf(UserDictionary.DEFAULT_WEIGHT),
                parsed.wordWeights.get("北京"));
    }

    @Test public void mergeKeepsLocalWeightAndRemoteOnlyWeight() {
        SyncPayload local = new SyncPayload();
        local.words.put("北京", "bei jing");
        local.wordWeights.put("北京", 7000);

        SyncPayload remote = new SyncPayload();
        remote.words.put("北京", "bei jing");
        remote.wordWeights.put("北京", 9000);
        remote.words.put("优化师", "you hua shi");
        remote.wordWeights.put("优化师", 8800);

        SyncPayload merged = SyncPayload.merge(local, remote);
        assertEquals(Integer.valueOf(7000), merged.wordWeights.get("北京"));
        assertEquals(Integer.valueOf(8800), merged.wordWeights.get("优化师"));
    }

    @Test public void frequencyTimeAndDownrankRoundTrip() {
        SyncPayload source = new SyncPayload();
        source.freqTimes.put("输入法", 1790000000123L);
        source.downrankedWords.add("错词");

        SyncPayload parsed = SyncPayload.parse(source.serialize());
        assertEquals(Long.valueOf(1790000000123L), parsed.freqTimes.get("输入法"));
        assertTrue(parsed.downrankedWords.contains("错词"));
    }

    @Test public void mergeKeepsNewestFrequencyTimeAndUnionsDownrankState() {
        SyncPayload local = new SyncPayload();
        local.freqTimes.put("你好", 1000L);
        local.downrankedWords.add("本机降权");

        SyncPayload remote = new SyncPayload();
        remote.freqTimes.put("你好", 2000L);
        remote.freqTimes.put("世界", 1500L);
        remote.downrankedWords.add("云端降权");

        SyncPayload merged = SyncPayload.merge(local, remote);
        assertEquals(Long.valueOf(2000L), merged.freqTimes.get("你好"));
        assertEquals(Long.valueOf(1500L), merged.freqTimes.get("世界"));
        assertTrue(merged.downrankedWords.contains("本机降权"));
        assertTrue(merged.downrankedWords.contains("云端降权"));
    }

    @Test public void syncWordLimitMatchesLocalDictionaryLimit() {
        assertEquals(UserDictionary.MAX_ENTRIES, SyncPayload.WORD_LIMIT);
    }
}
