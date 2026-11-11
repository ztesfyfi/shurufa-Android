package com.ztesfyfi.ime;

/**
 * 小鹤双拼 → 全拼。
 *
 * 按小鹤双拼键位还原声母和韵母。部分韵母需要结合声母判定：
 * o = uo/o、k = ing/uai、x = ia/ua、l = iang/uang、s = ong/iong。
 * 零声母 a/o/e 使用双写首字母作为编码前缀（aa/oo/ee）。
 */
public final class ShuangPin {

    private ShuangPin() {
    }

    private static String sm(char c) {
        switch (c) {
            case 'b': case 'p': case 'm': case 'f': case 'd': case 't':
            case 'n': case 'l': case 'g': case 'k': case 'h': case 'j':
            case 'q': case 'x': case 'r': case 'z': case 'c': case 's':
            case 'y': case 'w':
                return String.valueOf(c);
            case 'v': return "zh";
            case 'i': return "ch";
            case 'u': return "sh";
            default: return null;
        }
    }

    private static boolean oneOf(char c, String keys) {
        return keys.indexOf(c) >= 0;
    }

    private static String ym(char key, char initialKey) {
        switch (key) {
            case 'a': return "a";
            case 'o': return oneOf(initialKey, "dtnlgkhvuirzcs") ? "uo" : "o";
            case 'e': return "e";
            case 'i': return "i";
            case 'u': return "u";
            case 'v':
                if (oneOf(initialKey, "dtgkhvuirzcs")) return "ui";
                if (oneOf(initialKey, "jqx")) return "u";
                return "v";
            case 'd': return "ai";
            case 'w': return "ei";
            case 'c': return "ao";
            case 'z': return "ou";
            case 'j': return "an";
            case 'f': return "en";
            case 'b': return "in";
            case 'y': return "un";
            case 'h': return "ang";
            case 'g': return "eng";
            case 'k': return oneOf(initialKey, "gkhvuirzcs") ? "uai" : "ing";
            case 's': return oneOf(initialKey, "jqx") ? "iong" : "ong";
            case 'x': return oneOf(initialKey, "gkhvuirzcs") ? "ua" : "ia";
            case 'n': return "iao";
            case 'p': return "ie";
            case 'q': return "iu";
            case 'm': return "ian";
            case 'l': return oneOf(initialKey, "jqxnlb") ? "iang" : "uang";
            case 'r': return "uan";
            case 't': return "ue";
            default: return null;
        }
    }

    /** 双拼串 → 全拼串；未完成的末尾按键原样保留。 */
    public static String toPinyin(String sp) {
        if (sp == null || sp.isEmpty()) return "";
        sp = sp.toLowerCase(java.util.Locale.ROOT);
        StringBuilder out = new StringBuilder(sp.length() * 2);
        int i = 0;
        while (i < sp.length()) {
            char first = sp.charAt(i);
            if (i + 1 >= sp.length()) {
                out.append(first);
                break;
            }

            char second = sp.charAt(i + 1);
            String initial = sm(first);
            if (initial != null) {
                String finalPart = ym(second, first);
                out.append(initial);
                out.append(finalPart != null ? finalPart : String.valueOf(second));
            } else if (oneOf(first, "aoe")) {
                if (first == second) {
                    out.append(first);
                } else if (first == 'e' && second == 'r') {
                    out.append("er");
                } else {
                    String finalPart = ym(second, first);
                    if (finalPart != null) out.append(finalPart);
                    else out.append(first).append(second);
                }
            } else {
                out.append(first).append(second);
            }
            i += 2;
        }
        return out.toString();
    }
}
