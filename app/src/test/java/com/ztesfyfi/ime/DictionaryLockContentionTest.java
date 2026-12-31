package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Regression: pinyin scoring must not hold the Dictionary monitor across Freq callbacks. */
public class DictionaryLockContentionTest {
    @Test public void lookupDoesNotHoldDictionaryMonitorWhileFrequencyProviderRuns() throws Exception {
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
                            throw new AssertionError(e);
                        }
                        return 0;
                    }

                    @Override public long lastUsed(String word) { return 0; }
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

            assertTrue("writer did not start", writerStarted.await(2, TimeUnit.SECONDS));
            assertTrue("writer remained blocked by a frequency callback",
                    writerFinished.await(1, TimeUnit.SECONDS));
            assertTrue("runtime word should be visible after the writer finishes",
                    dictionary.hasWord("并发新词"));

            releaseFrequencyCallback.countDown();
            assertTrue("lookup did not finish after releasing callback",
                    lookupFinished.await(2, TimeUnit.SECONDS));
        } finally {
            releaseFrequencyCallback.countDown();
            pool.shutdownNow();
            pool.awaitTermination(2, TimeUnit.SECONDS);
        }
    }
}
