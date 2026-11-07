package com.ztesfyfi.ime;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 皮肤仓库：内置（assets/skins）+ 导入（filesDir/skins）。 */
public final class SkinStore {

    private static final String ASSET_DIR = "skins";

    private SkinStore() {
    }

    public static File customDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "skins");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File imageDir(Context ctx) {
        File d = new File(customDir(ctx), "img");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 内置皮肤按文件名排序（01-、02- …），后面接用户导入的。 */
    public static List<Skin> load(Context ctx) {
        List<Skin> out = new ArrayList<>();
        try {
            String[] files = ctx.getAssets().list(ASSET_DIR);
            if (files != null) {
                Arrays.sort(files);
                for (String f : files) {
                    if (!f.endsWith(".json")) continue;
                    Skin s = Skin.fromJson(readAsset(ctx, ASSET_DIR + "/" + f), false);
                    if (s != null) out.add(s);
                }
            }
        } catch (IOException ignored) {
        }

        File[] custom = customDir(ctx).listFiles();
        if (custom != null) {
            Arrays.sort(custom);
            for (File f : custom) {
                if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                Skin s = Skin.fromJson(readFile(f), true);
                if (s != null) out.add(s);
            }
        }
        if (out.isEmpty()) out.add(defaultSkin());
        return out;
    }

    public static void saveCustom(Context ctx, Skin s) throws IOException {
        File f = new File(customDir(ctx), s.id + ".json");
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(s.toJson().getBytes("UTF-8"));
        }
    }

    public static void deleteCustom(Context ctx, String id) {
        File f = new File(customDir(ctx), id + ".json");
        if (f.exists()) f.delete();
    }

    /** 兜底皮肤，保证任何时候键盘都有颜色可用。 */
    public static Skin defaultSkin() {
        return new Skin("default", "极简白", "#F5F6F8", "#FFFFFF", "#EBEDF0",
                "#DFE2E7", "#16181C", "#2C6BED", "", false);
    }

    private static String readAsset(Context ctx, String path) throws IOException {
        try (InputStream in = ctx.getAssets().open(path)) {
            return readAll(in);
        }
    }

    private static String readFile(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            return readAll(in);
        } catch (IOException e) {
            return "";
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), "UTF-8");
    }
}
