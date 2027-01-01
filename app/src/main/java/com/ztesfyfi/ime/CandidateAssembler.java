package com.ztesfyfi.ime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 候选装配（ARCHITECTURE 第 3 层）：把词库查询结果装配成最终展示序列。
 * 纯函数、无状态，排序语义必须有单测盯住：
 * 逐字组词时单字排最前，否则整词在前、单字垫后；去重保序。
 */
final class CandidateAssembler {

    private CandidateAssembler() {
    }

    /**
     * @param hits     词库整串候选（已过滤生僻字）
     * @param singles  逐字单字候选；null 表示本次没有（未启用多音节切分）
     * @param chaining 是否在逐字组词途中（刚选过上一个音节的字）
     */
    static List<Dictionary.Entry> assemble(List<Dictionary.Entry> hits,
                                           List<Dictionary.Entry> singles,
                                           boolean chaining) {
        List<Dictionary.Entry> show = new ArrayList<>();
        // 已经在逐字组词途中（刚选过上一个字）：单字排前面，
        // 不然「huashi」会先给「化石」，想选「化」得翻好几页。
        if (singles != null && chaining) show.addAll(singles);
        show.addAll(hits);
        if (singles != null && !chaining) show.addAll(singles);
        // 去重只负责合并重复词；保持第一次出现的顺序。
        LinkedHashMap<String, Dictionary.Entry> unique = new LinkedHashMap<>();
        for (Dictionary.Entry e : show) unique.putIfAbsent(e.word, e);
        return new ArrayList<>(unique.values());
    }

    /** 单字候选列表按引用包含判断（渲染时据此给单字标记音节切分长度）。 */
    static boolean contains(List<Dictionary.Entry> list, Dictionary.Entry e) {
        for (Dictionary.Entry x : list) {
            if (x == e) return true;
        }
        return false;
    }
}
