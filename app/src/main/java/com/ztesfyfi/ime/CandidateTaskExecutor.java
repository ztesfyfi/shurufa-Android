package com.ztesfyfi.ime;

import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.LinkedBlockingQueue;

/** Owns the single-thread candidate queue and removes cancelled work immediately. */
final class CandidateTaskExecutor {
    private CandidateTaskExecutor() { }

    static ThreadPoolExecutor create(ThreadFactory threadFactory) {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), threadFactory);
    }

    /** Returns false instead of throwing when a service teardown races with task dispatch. */
    static boolean executeIfRunning(ThreadPoolExecutor executor, Runnable task) {
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    /** Returns null instead of throwing when a service teardown races with task dispatch. */
    static Future<?> submitIfRunning(ThreadPoolExecutor executor, Runnable task) {
        try {
            return executor.submit(task);
        } catch (RejectedExecutionException ignored) {
            return null;
        }
    }

    static void cancelAndPurge(ThreadPoolExecutor executor, Future<?> task) {
        if (task != null) {
            task.cancel(true);
            if (task instanceof Runnable) {
                executor.remove((Runnable) task);
            }
        }
        executor.purge();
    }
}
