package com.ztesfyfi.ime;

/**
 * 小鹤双拼 → 全拼。
 *
 * 输入串按两个字母一组切开，每组「声母键 + 韵母键」还原成一个音节，
 * 还原结果直接交给拼音词库查候选（词库的 ü 写成 v，如 lv / nv）。
 */
public final class ShuangPin {

    /** 声母键：v/i/u 分别是 zh/ch/sh。 */
    private static final String[] SM_KEYS = {
            "b", "p", "m", "f", "d", "t", "n", "l", "g", "h", "j", "q", "x",
            "r", "z", "c", "s", "y", "w", "v", "i", "u"};
    private static final String[] SM_VALS = {
            "b", "p", "m", "f", "d", "t", "n", "l", "g", "h", "j", "q", "x",
            "r", "z", "c", "s", "y", "w", "zh", "ch", "sh"};

    /** 韵母键（小鹤布局）。 */
    private static final String[] YM_KEYS = {
            "a", "o", "e", "i", "u", "v",
            "d", "w", "c", "z",
            "j", "f", "b", "y", "h", "g", "k", "s",
            "x", "n", "p", "q", "m", "l", "r", "t"};
    private static final String[] YM_VALS = {
            "a", "o", "e", "i", "u", "v",
            "ai", "ei", "ao", "ou",
            "an", "en", "in", "un", "ang", "eng", "ing", "ong",
            "ia", "iao", "ie", "iu", "ian", "iang", "uan", "ue"};

    private ShuangPin() {
    }

    private static String sm(char c) {
        for (int i = 0; i < SM_KEYS.length; i++) {
            if (SM_KEYS[i].charAt(0) == c) return SM_VALS[i];
        }
        return null;
    }

    private static String ym(char c) {
        for (int i = 0; i < YM_KEYS.length; i++) {
            if (YM_KEYS[i].charAt(0) == c) return YM_VALS[i];
        }
        return null;
    }

    /** 双拼串 → 全拼串；无法还原的字母原样保留，避免吃掉用户输入。 */
    public static String toPinyin(String sp) {
        if (sp == null || sp.isEmpty()) return "";
        sp = sp.toLowerCase(java.util.Locale.ROOT);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < sp.length()) {
            char c1 = sp.charAt(i);
            if (i + 1 >= sp.length()) {
                out.append(c1);
                break;
            }
            char c2 = sp.charAt(i + 1);
            String sm = sm(c1);
            String ym = ym(c2);
            if (sm == null) {
                // 零声母：a/o/e 开头，第二个键就是韵母键
                if (c1 == 'e' && c2 == 'r') out.append("er");
                else out.append(ym != null ? ym : String.valueOf(c2));
            } else {
                out.append(sm).append(ym != null ? ym : String.valueOf(c2));
            }
            i += 2;
        }
        return out.toString();
    }
}
