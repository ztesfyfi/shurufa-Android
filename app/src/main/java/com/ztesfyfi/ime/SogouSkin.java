package com.ztesfyfi.ime;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 搜狗皮肤包（.ssf = 一个 zip）解析器。
 *
 * 偷懒但有效的兼容策略：
 *  · 在包里找 .ini，按 key=value 全读进来，再按「常见的颜色键名」匹配；
 *  · 找不到的项，用包里背景图 / 预览图的平均色自动推导配色；
 *  · 包里有背景图就存下来当键盘底图。
 * 所以不管是老版 PC 皮肤还是新版手机皮肤，只要带 ini 或图片，都能用上。
 */
public final class SogouSkin {

    private static final String[] KB_KEYS = {"backgroundcolor", "bgcolor", "keyboardbgcolor",
            "keyboardcolor", "kbcolor", "panelcolor", "maincolor", "背景色"};
    private static final String[] KEY_KEYS = {"keycolor", "keybackgroundcolor", "keybgcolor",
            "buttoncolor", "keybg", "按键色"};
    private static final String[] GRAY_KEYS = {"functioncolor", "funckeycolor", "graycolor",
            "toolbarcolor", "功能键色"};
    private static final String[] STROKE_KEYS = {"linecolor", "bordercolor", "strokecolor",
            "splitcolor", "边框色"};
    private static final String[] TEXT_KEYS = {"fontcolor", "textcolor", "keyfontcolor",
            "lettercolor", "文字色"};
    private static final String[] ACCENT_KEYS = {"accentcolor", "highlightcolor", "cursorcolor",
            "sogoucolor", "themecolor", "主题色"};
    private static final String[] NAME_KEYS = {"name", "skinname", "title", "displayname", "名称"};

    private SogouSkin() {
    }

    public static Skin importFrom(Context ctx, Uri uri) throws Exception {
        String display = uri.getLastPathSegment() == null ? "导入皮肤" : uri.getLastPathSegment();
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("无法读取这个文件");
            return parse(ctx, in, display);
        }
    }

    public static Skin parse(Context ctx, InputStream src, String displayName) throws Exception {
        Map<String, String> kv = new HashMap<>();
        Bitmap bg = null;
        Bitmap anyImage = null;
        boolean hasFile = false;

        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(src), Charset.forName("GBK"));
        try {
            ZipEntry entry;
            int guard = 0;
            while ((entry = zis.getNextEntry()) != null && guard++ < 400) {
                if (entry.isDirectory()) continue;
                String name = entry.getName() == null ? "" : entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".ini") || lower.endsWith(".cfg") || lower.endsWith(".txt")) {
                    String text = new String(readBytes(zis, 512 * 1024), "UTF-8");
                    if (kv.isEmpty()) kv = parseIni(text);
                } else if (lower.endsWith(".png") || lower.endsWith(".jpg")
                        || lower.endsWith(".jpeg") || lower.endsWith(".webp")) {
                    byte[] data = readBytes(zis, 6 * 1024 * 1024);
                    Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length);
                    if (bm != null) {
                        hasFile = true;
                        boolean looksBg = lower.contains("bg") || lower.contains("background")
                                || lower.contains("keyboard") || name.contains("背景")
                                || lower.contains("back");
                        if (looksBg && (bg == null || area(bm) > area(bg))) bg = bm;
                        else if (anyImage == null || area(bm) > area(anyImage)) anyImage = bm;
                    }
                }
                hasFile = true;
            }
        } catch (IOException e) {
            if (!hasFile) throw new IOException("这个文件不是搜狗皮肤包");
        }

        if (kv.isEmpty() && bg == null && anyImage == null) {
            throw new IOException("包里没有找到皮肤配置或图片");
        }

        String name = rawOf(kv, NAME_KEYS);
        if (name == null || name.trim().isEmpty()) name = stripExt(displayName);

        int base = bg != null ? average(bg) : (anyImage != null ? average(anyImage) : 0xFFEDEFF2);
        boolean dark = luminance(base) < 0.45f;

        String kbBg = firstNonNull(colorOf(kv, KB_KEYS), hex(adjust(base, 1.0f)));
        String keyBg = firstNonNull(colorOf(kv, KEY_KEYS), hex(adjust(base, dark ? 1.45f : 1.12f)));
        String grayBg = firstNonNull(colorOf(kv, GRAY_KEYS), hex(adjust(base, dark ? 1.28f : 0.95f)));
        String stroke = firstNonNull(colorOf(kv, STROKE_KEYS), hex(adjust(base, dark ? 1.6f : 0.86f)));
        String text = firstNonNull(colorOf(kv, TEXT_KEYS), luminance(parse(keyBg)) > 0.55f
                ? "#1A1A1A" : "#F2F2F7");
        String accent = firstNonNull(colorOf(kv, ACCENT_KEYS), "#1A7FF3");

        String id = "ssf" + System.currentTimeMillis();
        String imgPath = "";
        if (bg != null) {
            File out = new File(SkinStore.imageDir(ctx), id + ".png");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                bg.compress(Bitmap.CompressFormat.PNG, 92, fos);
            }
            imgPath = out.getAbsolutePath();
        }
        return new Skin(id, "[导入] " + name, kbBg, keyBg, grayBg, stroke, text, accent,
                imgPath, true);
    }

    // ---------------- ini 解析 ----------------

    private static Map<String, String> parseIni(String text) {
        Map<String, String> kv = new HashMap<>();
        if (text == null) return kv;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")
                    || line.startsWith("[") || line.startsWith("//")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) eq = line.indexOf(':');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim().toLowerCase(Locale.ROOT)
                    .replace(" ", "").replace("_", "");
            String v = line.substring(eq + 1).trim().replace("\"", "").replace("'", "");
            if (!k.isEmpty() && !v.isEmpty()) kv.put(k, v);
        }
        return kv;
    }

    /** 先精确匹配，再「键名包含」模糊匹配。 */
    private static String colorOf(Map<String, String> kv, String[] keys) {
        for (String k : keys) {
            String c = normalizeColor(kv.get(k));
            if (c != null) return c;
        }
        for (String k : keys) {
            for (Map.Entry<String, String> e : kv.entrySet()) {
                if (e.getKey().contains(k)) {
                    String c = normalizeColor(e.getValue());
                    if (c != null) return c;
                }
            }
        }
        return null;
    }

    /** 取名称这类纯文本字段。 */
    private static String rawOf(Map<String, String> kv, String[] keys) {
        for (String k : keys) {
            String v = kv.get(k);
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return null;
    }

    private static String normalizeColor(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.length() > 32 || s.contains(" ")) return null;
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        if (s.startsWith("#")) s = s.substring(1);
        if (s.matches("[0-9a-fA-F]{8}")) s = s.substring(2);     // AARRGGBB
        if (!s.matches("[0-9a-fA-F]{6}")) return null;
        return "#" + s.toUpperCase(Locale.ROOT);
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }

    private static String stripExt(String name) {
        if (name == null || name.isEmpty()) return "导入皮肤";
        int dot = name.lastIndexOf('.');
        String s = dot > 0 ? name.substring(0, dot) : name;
        return s.length() > 14 ? s.substring(0, 14) : s;
    }

    // ---------------- 颜色计算 ----------------

    private static int area(Bitmap b) {
        return b.getWidth() * b.getHeight();
    }

    private static int average(Bitmap bm) {
        int w = bm.getWidth(), h = bm.getHeight();
        if (w <= 0 || h <= 0) return 0xFFEDEFF2;
        long r = 0, g = 0, bl = 0, n = 0;
        int stepX = Math.max(1, w / 40), stepY = Math.max(1, h / 40);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = bm.getPixel(x, y);
                r += (p >> 16) & 0xFF;
                g += (p >> 8) & 0xFF;
                bl += p & 0xFF;
                n++;
            }
        }
        if (n == 0) return 0xFFEDEFF2;
        return 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (bl / n);
    }

    private static int adjust(int color, float factor) {
        int a = (color >>> 24) & 0xFF;
        if (a == 0) a = 255;
        int r = Math.min(255, (int) (((color >> 16) & 0xFF) * factor));
        int g = Math.min(255, (int) (((color >> 8) & 0xFF) * factor));
        int b = Math.min(255, (int) ((color & 0xFF) * factor));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float luminance(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
    }

    private static int parse(String hex) {
        try {
            return android.graphics.Color.parseColor(hex);
        } catch (Exception e) {
            return 0xFFFFFFFF;
        }
    }

    private static String hex(int color) {
        return String.format("#%06X", 0xFFFFFF & color);
    }

    // ---------------- 流读取 ----------------

    private static byte[] readBytes(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > limit) break;
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
