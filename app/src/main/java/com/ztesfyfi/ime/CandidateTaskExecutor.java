package com.ztesfyfi.ime;

import java.util.concurrent.Future;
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
