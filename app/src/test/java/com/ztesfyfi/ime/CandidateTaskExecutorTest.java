package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CandidateTaskExecutorTest {
    @Test public void dispatchAfterShutdownIsRejectedWithoutThrowing() {
        ThreadPoolExecutor executor = CandidateTaskExecutor.create(r -> new Thread(r, "test-candidates"));
        executor.shutdownNow();
        assertTrue(!CandidateTaskExecutor.executeIfRunning(executor, () -> { }));
        assertEquals(null, CandidateTaskExecutor.submitIfRunning(executor, () -> { }));
    }

    @Test public void cancellingActiveCandidateRemovesQueuedStaleQueries() throws Exception {
        ThreadPoolExecutor executor = CandidateTaskExecutor.create(r -> new Thread(r, "test-candidates"));
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.submit(() -> {
                running.countDown();
                try {
                    release.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(running.await(2, TimeUnit.SECONDS));

            Future<?> queued = executor.submit(() -> { });
            assertEquals(1, executor.getQueue().size());

            CandidateTaskExecutor.cancelAndPurge(executor, queued);

            assertTrue(queued.isCancelled());
            assertEquals(0, executor.getQueue().size());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }
}
