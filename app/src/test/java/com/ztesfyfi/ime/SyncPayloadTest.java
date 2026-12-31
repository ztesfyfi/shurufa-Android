package com.ztesfyfi.ime;

import org.junit.Test;

import static org.junit.Assert.*;

public class SyncPayloadTest {

    @Test public void parsesAndSerializesCanonicalThreeColumnUserWords() {
        SyncPayload payload = SyncPayload.parse(
                "MYIME-SYNC 1\n!time\t123\n[WORDS]\nni hao\t你好\t9100\nbei jing\t北京\t7000\n");

        assertEquals("ni hao", payload.words.get("你好"));
        assertEquals(Integer.valueOf(9100), payload.wordWeights.get("你好"));
        assertEquals(Integer.valueOf(7000), payload.wordWeights.get("北京"));

        SyncPayload restored = SyncPayload.parse(payload.serialize());
        assertEquals(payload.words, restored.words);
        assertEquals(payload.wordWeights, restored.wordWeights);
        assertEquals(123L, restored.time);
    }

    @Test public void legacyTwoColumnUserWordsReceiveDefaultWeight() {
        SyncPayload payload = SyncPayload.parse(
                "MYIME-SYNC 1\n[WORDS]\nbei jing\t北京\n");

        assertEquals("bei jing", payload.words.get("北京"));
        assertEquals(Integer.valueOf(UserDictionary.DEFAULT_WEIGHT),
                payload.wordWeights.get("北京"));
    }

    @Test public void mergeKeepsLocalReadingAndWeightAndRemoteOnlyWeight() {
        SyncPayload local = SyncPayload.parse(
                "MYIME-SYNC 1\n[WORDS]\nzhong qing\t重庆\t8100\n");
        SyncPayload remote = SyncPayload.parse(
                "MYIME-SYNC 1\n[WORDS]\nchong qing\t重庆\t9200\nshang hai\t上海\t7300\n");

        SyncPayload merged = SyncPayload.merge(local, remote);

        assertEquals("zhong qing", merged.words.get("重庆"));
        assertEquals(Integer.valueOf(8100), merged.wordWeights.get("重庆"));
        assertEquals("shang hai", merged.words.get("上海"));
        assertEquals(Integer.valueOf(7300), merged.wordWeights.get("上海"));

        SyncPayload restored = SyncPayload.parse(merged.serialize());
        assertEquals(merged.words, restored.words);
        assertEquals(merged.wordWeights, restored.wordWeights);
    }

    @Test public void malformedOrOutOfRangeWeightsAreNormalized() {
        SyncPayload payload = SyncPayload.parse(
                "MYIME-SYNC 1\n[WORDS]\na\t甲\tbad\nb\t乙\t0\nc\t丙\t999999999\n");

        assertEquals(Integer.valueOf(UserDictionary.DEFAULT_WEIGHT),
                payload.wordWeights.get("甲"));
        assertEquals(Integer.valueOf(1), payload.wordWeights.get("乙"));
        assertEquals(Integer.valueOf(1000000), payload.wordWeights.get("丙"));
    }
}
