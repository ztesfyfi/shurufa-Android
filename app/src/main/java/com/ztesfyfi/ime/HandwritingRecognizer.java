package com.ztesfyfi.ime;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;

/** Bundled, offline, single-character handwriting recognizer. */
public final class HandwritingRecognizer implements AutoCloseable {
    private static final String MODEL = "handwriting-zh_CN.model";
    private static final long MODEL_BYTES = 26834816L;
    private static final String MODEL_SHA256 =
            "e16153d1ff267cd479aea260d6f71a3edda8b4ba06db2d121513adda65a4449e";

    static {
        System.loadLibrary("myime_handwriting");
    }

    private long handle;

    public HandwritingRecognizer(Context context) throws Exception {
        File model = new File(context.getFilesDir(), MODEL);
        if (!model.isFile() || model.length() != MODEL_BYTES || !MODEL_SHA256.equals(sha256(model))) {
            File temp = new File(context.getFilesDir(), MODEL + ".tmp");
            if (temp.exists() && !temp.delete()) throw new IllegalStateException("无法清理旧手写模型");
            try (InputStream in = context.getAssets().open(MODEL);
                 FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.getFD().sync();
            }
            if (temp.length() != MODEL_BYTES || !MODEL_SHA256.equals(sha256(temp))) {
                temp.delete();
                throw new IllegalStateException("手写模型校验失败");
            }
            if (model.exists() && !model.delete()) {
                temp.delete();
                throw new IllegalStateException("无法替换手写模型");
            }
            if (!temp.renameTo(model)) {
                temp.delete();
                throw new IllegalStateException("无法安装手写模型");
            }
        }
        long loaded = nativeCreate(model.getAbsolutePath());
        if (loaded == 0) throw new IllegalStateException("离线手写识别引擎加载失败");
        handle = loaded;
    }

    public synchronized String[] recognize(float[][] strokes, float width, float height) {
        if (handle == 0 || strokes == null || strokes.length == 0) return new String[0];
        String[] result = nativeRecognize(handle, strokes, width, height);
        return result == null ? new String[0] : result;
    }

    @Override public synchronized void close() {
        if (handle != 0) {
            nativeDestroy(handle);
            handle = 0;
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder out = new StringBuilder(64);
        for (byte b : digest.digest()) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static native long nativeCreate(String modelPath);
    private static native String[] nativeRecognize(long handle, float[][] strokes, float width, float height);
    private static native void nativeDestroy(long handle);
}
