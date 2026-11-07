package com.ztesfyfi.ime;

import org.json.JSONObject;

/**
 * 一套皮肤：6 个配色 + 可选背景图。
 * 内置皮肤放在 assets/skins/*.json；导入的搜狗皮肤放 filesDir/skins/*.json。
 * 字段都用颜色字符串（#RRGGBB），和搜狗皮肤包里的颜色值同格式，方便直接复用。
 */
public class Skin {

    public final String id;
    public final String name;
    public final String kbBg;    // 键盘底
    public final String keyBg;   // 普通键底
    public final String grayBg;  // 功能键底
    public final String stroke;  // 描边 / 分隔线
    public final String text;    // 文字
    public final String accent;  // 主题色（编码胶囊、选中态）
    public final String bgImage; // 背景图绝对路径，没有就是空串
    public final boolean custom; // true = 用户导入

    public Skin(String id, String name, String kbBg, String keyBg, String grayBg,
                String stroke, String text, String accent, String bgImage, boolean custom) {
        this.id = id;
        this.name = name;
        this.kbBg = kbBg;
        this.keyBg = keyBg;
        this.grayBg = grayBg;
        this.stroke = stroke;
        this.text = text;
        this.accent = accent;
        this.bgImage = bgImage == null ? "" : bgImage;
        this.custom = custom;
    }

    /** 0 键盘底 / 1 键底 / 2 功能键底 / 3 描边 / 4 文字 / 5 主题色。 */
    public String[] colors() {
        return new String[]{kbBg, keyBg, grayBg, stroke, text, accent};
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("kbBg", kbBg);
            o.put("keyBg", keyBg);
            o.put("grayBg", grayBg);
            o.put("stroke", stroke);
            o.put("text", text);
            o.put("accent", accent);
            o.put("bgImage", bgImage);
            return o.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Skin fromJson(String raw, boolean custom) {
        try {
            JSONObject o = new JSONObject(raw);
            String id = o.optString("id", "");
            if (id.isEmpty()) return null;
            return new Skin(id,
                    o.optString("name", "未命名皮肤"),
                    o.optString("kbBg", "#F2F3F5"),
                    o.optString("keyBg", "#FFFFFF"),
                    o.optString("grayBg", "#E9EBEE"),
                    o.optString("stroke", "#E3E5E8"),
                    o.optString("text", "#1A1A1A"),
                    o.optString("accent", "#1A7FF3"),
                    o.optString("bgImage", ""),
                    custom);
        } catch (Exception e) {
            return null;
        }
    }
}
