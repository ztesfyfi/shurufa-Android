package com.ztesfyfi.ime;

import java.util.Collections;
import java.util.List;

/**
 * 后台候选查询计划（ARCHITECTURE 第 3 层「查询 glue」的纯逻辑部分）。
 * 输入是主线程冻结的快照（词库、词频、模式、编码、九键组合），
 * 输出查询结果；不触碰任何视图与可变 UI 状态，JVM 可直接单测。
 */
final class CandidateQuery {

    /** 一次查询的完整结果：整串候选 + 可选的逐字单字候选。 */
    static final class Result {
        final List<Dictionary.Entry> hits;
        final List<Dictionary.Entry> singles;

        Result(List<Dictionary.Entry> hits, List<Dictionary.Entry> singles) {
            this.hits = hits;
            this.singles = singles;
        }
    }

    private CandidateQuery() {
    }

    /**
     * 按模式查询词库：双拼在这里还原成全拼；九键手动选过拼音组合时按组合出词；
     * 拼音多音节切分时补第一音节的单字候选。查询异常时返回空结果，后台线程不崩。
     */
    static Result lookup(Dictionary dictionary, UModeDictionary userDictionary,
                         String mode, String code, String t9Combo, int firstCut,
                         Dictionary.Freq freq) {
        boolean useUserDictionary = "u".equals(mode);
        boolean needSingles = firstCut > 0 && firstCut < code.length();
        List<Dictionary.Entry> hits;
        List<Dictionary.Entry> singles = null;
        try {
            hits = useUserDictionary ? userDictionary.lookup(code)
                    : dictionary.lookup(mode, "shuangpin".equals(mode)
                            ? ShuangPin.toPinyin(code) : code, freq);
            if ("pinyin9".equals(mode) && !t9Combo.isEmpty()) {
                List<Dictionary.Entry> comboHits = dictionary.lookup(
                        "pinyin", t9Combo.replace(" ", ""), freq);
                if (!comboHits.isEmpty()) hits = comboHits;
            }
            if (needSingles && !useUserDictionary) {
                singles = dictionary.singleChars(code.substring(0, firstCut), freq);
            }
        } catch (RuntimeException error) {
            android.util.Log.e("MyIME", "后台候选查询失败", error);
            hits = Collections.emptyList();
        }
        return new Result(hits, singles);
    }
}
