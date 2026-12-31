package com.ztesfyfi.ime;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Small, local-only diagnostic log for investigating IME crashes and unexpected restarts.
 * It deliberately records lifecycle labels and stack frames only, never editor/input data.
 */
public final class CrashDiagnostics {
    private static final String FILE_NAME = "myime-diagnostics.log";
    private static final int MAX_BYTES = 256 * 1024;
    private static final int TRIM_TO_BYTES = 128 * 1024;
    private static final Object LOCK = new Object();
    private static volatile File logFile;
    private static volatile boolean installed;

    private CrashDiagnostics() { }

    public static void install(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            logFile = new File(context.getApplicationContext().getFilesDir(), FILE_NAME);
            if (installed) return;
            installed = true;
            appendLocked("process_start sdk=" + Build.VERSION.SDK_INT
                    + " version=" + BuildConfig.VERSION_NAME
                    + " versionCode=" + BuildConfig.VERSION_CODE);
            recordPreviousProcessExits(context.getApplicationContext());
            final Thread.UncaughtExceptionHandler previous =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                try {
                    writeCrash(thread, error);
                } catch (Throwable ignored) {
                    // Never prevent Android's original crash handler from running.
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            });
        }
    }

    private static void recordPreviousProcessExits(Context context) {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            ActivityManager manager =
                    (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return;
            for (ApplicationExitInfo info : manager.getHistoricalProcessExitReasons(
                    context.getPackageName(), 0, 5)) {
                appendLocked("previous_process_exit reason=" + info.getReason()
                        + " status=" + info.getStatus()
                        + " timestamp=" + info.getTimestamp()
                        + " pssKb=" + info.getPss()
                        + " rssKb=" + info.getRss());
            }
        } catch (Throwable ignored) {
            // Historical exit details are optional and must never block IME startup.
        }
    }

    public static void log(String component, String event, String state) {
        if (logFile == null) return;
        String safeComponent = safeLabel(component);
        String safeEvent = safeLabel(event);
        String safeState = safeLabel(state);
        synchronized (LOCK) {
            appendLocked("event component=" + safeComponent + " name=" + safeEvent
                    + " state=" + safeState);
        }
    }

    public static void logException(String component, String event, Throwable error) {
        if (logFile == null) return;
        synchronized (LOCK) {
            appendLocked("event component=" + safeLabel(component)
                    + " name=" + safeLabel(event) + " state=exception");
            Throwable current = error;
            int depth = 0;
            while (current != null && depth++ < 8) {
                appendLocked("exception_type=" + current.getClass().getName());
                StackTraceElement[] frames = current.getStackTrace();
                int limit = Math.min(frames.length, 80);
                for (int i = 0; i < limit; i++) {
                    StackTraceElement frame = frames[i];
                    appendLocked("  at " + frame.getClassName() + "."
                            + frame.getMethodName() + ":" + frame.getLineNumber());
                }
                current = current.getCause();
                if (current != null) appendLocked("caused_by:");
            }
        }
    }

    public static String readLog(Context context) {
        install(context);
        synchronized (LOCK) {
            if (logFile == null || !logFile.isFile()) return "MyIME 暂无诊断日志。";
            try (FileInputStream in = new FileInputStream(logFile)) {
                byte[] bytes = new byte[(int) Math.min(logFile.length(), MAX_BYTES)];
                int offset = 0;
                while (offset < bytes.length) {
                    int count = in.read(bytes, offset, bytes.length - offset);
                    if (count < 0) break;
                    if (count == 0) continue;
                    offset += count;
                }
                if (offset <= 0) return "MyIME 暂无诊断日志。";
                return new String(bytes, 0, offset, StandardCharsets.UTF_8);
            } catch (IOException error) {
                return "读取诊断日志失败：" + error.getClass().getSimpleName();
            }
        }
    }

    private static void writeCrash(Thread thread, Throwable error) {
        synchronized (LOCK) {
            appendLocked("uncaught_exception thread="
                    + (thread == null ? "unknown" : safeLabel(thread.getName())));
            Throwable current = error;
            int depth = 0;
            while (current != null && depth++ < 8) {
                appendLocked("exception_type=" + current.getClass().getName());
                StackTraceElement[] frames = current.getStackTrace();
                int limit = Math.min(frames.length, 80);
                for (int i = 0; i < limit; i++) {
                    appendLocked("  at " + frames[i].toString());
                }
                current = current.getCause();
                if (current != null) appendLocked("caused_by:");
            }
        }
    }

    private static String safeLabel(String value) {
        if (value == null || value.isEmpty()) return "none";
        // Only fixed diagnostic labels and generated state fields are accepted.
        return value.replaceAll("[^A-Za-z0-9_.:=/-]", "_");
    }

    private static void appendLocked(String line) {
        File file = logFile;
        if (file == null) return;
        try {
            if (file.exists() && file.length() > MAX_BYTES) trimLocked(file);
            String record = System.currentTimeMillis() + " elapsedMs="
                    + SystemClock.elapsedRealtime() + " thread="
                    + safeLabel(Thread.currentThread().getName()) + " " + line + "\n";
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(record.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (Throwable ignored) {
            // Diagnostics must never interfere with keyboard operation, including under memory pressure.
        }
    }

    private static void trimLocked(File file) throws IOException {
        long length = file.length();
        int keep = (int) Math.min(length, TRIM_TO_BYTES);
        byte[] tail = new byte[keep];
        try (FileInputStream in = new FileInputStream(file)) {
            long skip = Math.max(0, length - keep);
            while (skip > 0) {
                long moved = in.skip(skip);
                if (moved <= 0) break;
                skip -= moved;
            }
            int offset = 0;
            while (offset < keep) {
                int count = in.read(tail, offset, keep - offset);
                if (count < 0) break;
                offset += count;
            }
            if (offset < keep) tail = java.util.Arrays.copyOf(tail, offset);
        }
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(tail);
        }
    }
}
