package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Diagnostic regression: the current instance monitor spans Freq callbacks.
 * This does not assert a device latency budget; it makes lock coupling visible
 * so a future lock-scope refactor can safely change the expected behavior.
 */
public class DictionaryLockContentionTest {
    @Test public void lookupHoldsDictionaryMonitorWhileFrequencyProviderRuns() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("基础词", "ji chu ci", 8000);

        CountDownLatch frequencyCallbackEntered = new CountDownLatch(1);
        CountDownLatch releaseFrequencyCallback = new CountDownLatch(1);
        CountDownLatch writerStarted = new CountDownLatch(1);
        CountDownLatch writerFinished = new CountDownLatch(1);
        CountDownLatch lookupFinished = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            pool.submit(() -> {
                dictionary.lookup("pinyin", "jichu", new Dictionary.Freq() {
                    @Override public int count(String word) {
                        frequencyCallbackEntered.countDown();
                        try {
                            if (!releaseFrequencyCallback.await(5, TimeUnit.SECONDS)) {
                                throw new AssertionError("test did not release frequency callback");
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return 0;
                    }

                    @Override public long lastUsed(String word) {
                        return 0;
                    }
                });
                lookupFinished.countDown();
            });

            assertTrue("lookup did not reach Freq callback",
                    frequencyCallbackEntered.await(2, TimeUnit.SECONDS));

            pool.submit(() -> {
                writerStarted.countDown();
                dictionary.addWord("并发新词", "bing fa xin ci", 8000);
                writerFinished.countDown();
            });

            // addWord is synchronized on the same Dictionary instance.
            assertTrue("writer did not start", writerStarted.await(2, TimeUnit.SECONDS));
            assertFalse("writer unexpectedly bypassed the lookup monitor",
                    writerFinished.await(150, TimeUnit.MILLISECONDS));

            releaseFrequencyCallback.countDown();
            assertTrue("writer remained blocked after lookup returned",
                    writerFinished.await(2, TimeUnit.SECONDS));
            assertTrue("lookup did not finish after releasing callback",
                    lookupFinished.await(2, TimeUnit.SECONDS));
        } finally {
            releaseFrequencyCallback.countDown();
            pool.shutdownNow();
            pool.awaitTermination(2, TimeUnit.SECONDS);
        }
    }
}
