package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** CandidateAssembler 的排序与去重语义（候选链路的纯逻辑部分）。 */
public class CandidateAssemblerTest {

    private static Dictionary.Entry e(String word) {
        return new Dictionary.Entry("code", word, 100, "c", 0);
    }

    private static List<Dictionary.Entry> hits(String... words) {
        List<Dictionary.Entry> list = new ArrayList<>();
        for (String w : words) list.add(e(w));
        return list;
    }

    @Test
    public void notChaining_wordsFirst_singlesLast() {
        List<Dictionary.Entry> show = CandidateAssembler.assemble(
                hits("化石", "化工"), Arrays.asList(e("化"), e("石")), false);
        assertEquals("化石", show.get(0).word);
        assertEquals("化工", show.get(1).word);
        assertEquals("化", show.get(2).word);
        assertEquals("石", show.get(3).word);
    }

    @Test
    public void chaining_singlesFirst_thenWords() {
        // 逐字组词途中：刚选过「化」想继续组「化…师」，单字候选必须排最前
        List<Dictionary.Entry> show = CandidateAssembler.assemble(
                hits("化石", "化工"), Arrays.asList(e("化"), e("师")), true);
        assertEquals("化", show.get(0).word);
        assertEquals("师", show.get(1).word);
        assertEquals("化石", show.get(2).word);
    }

    @Test
    public void dedup_keepsFirstOccurrenceOrder() {
        Dictionary.Entry first = e("词");
        List<Dictionary.Entry> show = CandidateAssembler.assemble(
                hits("词", "别的"), Arrays.asList(first), false);
        assertEquals(2, show.size());
        // hits 里的「词」先出现，保留它（组装顺序：hits 在 singles 之前）
        assertEquals("词", show.get(0).word);
        assertEquals("别的", show.get(1).word);
    }

    @Test
    public void nullSingles_passesHitsThrough() {
        List<Dictionary.Entry> show = CandidateAssembler.assemble(
                hits("你好", "拟好"), null, false);
        assertEquals(2, show.size());
        assertEquals("你好", show.get(0).word);
    }

    @Test
    public void contains_isReferenceBased() {
        Dictionary.Entry entry = e("字");
        List<Dictionary.Entry> list = Arrays.asList(entry);
        assertTrue(CandidateAssembler.contains(list, entry));
        assertFalse(CandidateAssembler.contains(list, e("字"))); // 同词不同对象不算
    }
}
