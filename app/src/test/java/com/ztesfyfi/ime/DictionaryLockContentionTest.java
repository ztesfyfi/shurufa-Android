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

    @Test public void pinyin9FrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("是", "shi", 100);
        java.util.concurrent.CountDownLatch callbackEntered =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseCallback =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> lookup = pool.submit(() ->
                    dictionary.lookup("pinyin9", "744", new Dictionary.Freq() {
                        @Override public int count(String word) { return 1; }
                        @Override public long lastUsed(String word) { return System.currentTimeMillis(); }
                        @Override public int penalty(String word) {
                            callbackEntered.countDown();
                            try {
                                if (!releaseCallback.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                                    throw new AssertionError("timed out waiting to release frequency callback");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new AssertionError(e);
                            }
                            return 0;
                        }
                    }));
            assertTrue("lookup should reach frequency callback",
                    callbackEntered.await(1, java.util.concurrent.TimeUnit.SECONDS));

            java.util.concurrent.Future<?> writer = pool.submit(
                    () -> dictionary.addWord("动态词", "dong tai ci", 8000));
            writer.get(1, java.util.concurrent.TimeUnit.SECONDS);
            releaseCallback.countDown();
            lookup.get(1, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue(dictionary.hasWord("动态词"));
        } finally {
            releaseCallback.countDown();
            pool.shutdownNow();
        }
    }

    @Test public void singleCharacterFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        assertWriterCanUpdateDuringFrequencyCallback(
                (dictionary, freq) -> dictionary.singleChars("shi", freq));
    }

    @Test public void associationFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        assertWriterCanUpdateDuringFrequencyCallback(
                (dictionary, freq) -> dictionary.associate("是", freq));
    }

    @Test public void english9FrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        java.lang.reflect.Field entries = Dictionary.class.getDeclaredField("englishT9");
        entries.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.List<Dictionary.Entry> english =
                (java.util.List<Dictionary.Entry>) entries.get(dictionary);
        english.add(new Dictionary.Entry("843", "the", 100, "the", 0));
        assertModeWriterCanUpdate(dictionary, "english9", "84");
    }

    @Test public void jyutpingFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        setIndex(dictionary, "jyutpingBuckets", "nei", "你好", "nei hou");
        assertModeWriterCanUpdate(dictionary, "jyutping", "n");
    }

    @Test public void strokeFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        setIndex(dictionary, "strokeBuckets", "123", "你好", "1234");
        assertModeWriterCanUpdate(dictionary, "stroke", "1");
    }

    @Test public void wubiFrequencyCallbacksDoNotHoldDictionaryMonitor() throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        setIndex(dictionary, "wubiBuckets", "abc", "你好", "abcd");
        assertModeWriterCanUpdate(dictionary, "wubi", "a");
    }

    private static void setIndex(Dictionary dictionary, String fieldName,
                                 String code, String word, String indexedCode) throws Exception {
        java.util.Map<Character, java.util.List<Dictionary.Entry>> index =
                new java.util.HashMap<>();
        index.put(indexedCode.charAt(0), java.util.Collections.singletonList(
                new Dictionary.Entry(code, word, 100, code, 0)));
        java.lang.reflect.Field field = Dictionary.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(dictionary, index);
    }

    private void assertModeWriterCanUpdate(Dictionary dictionary, String mode, String input)
            throws Exception {
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Dictionary.Freq freq = new Dictionary.Freq() {
            @Override public int count(String word) {
                callbackEntered.countDown();
                try {
                    if (!releaseCallback.await(2, TimeUnit.SECONDS)) {
                        throw new AssertionError("timed out waiting to release frequency callback");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return 1;
            }
            @Override public long lastUsed(String word) { return System.currentTimeMillis(); }
        };
        try {
            java.util.concurrent.Future<?> lookup =
                    pool.submit(() -> dictionary.lookup(mode, input, freq));
            assertTrue(mode + " lookup should reach frequency callback",
                    callbackEntered.await(1, TimeUnit.SECONDS));
            java.util.concurrent.Future<?> writer = pool.submit(
                    () -> dictionary.addWord("动态词", "dong tai ci", 8000));
            writer.get(1, TimeUnit.SECONDS);
            releaseCallback.countDown();
            lookup.get(1, TimeUnit.SECONDS);
            assertTrue(dictionary.hasWord("动态词"));
        } finally {
            releaseCallback.countDown();
            pool.shutdownNow();
            pool.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    private void assertWriterCanUpdateDuringFrequencyCallback(
            java.util.function.BiConsumer<Dictionary, Dictionary.Freq> lookupAction) throws Exception {
        Dictionary dictionary = Dictionary.empty(null);
        dictionary.addWord("是", "shi", 100);
        dictionary.addWord("是的", "shi de", 100);
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Dictionary.Freq freq = new Dictionary.Freq() {
            @Override public int count(String word) { return 1; }
            @Override public long lastUsed(String word) { return System.currentTimeMillis(); }
            @Override public int penalty(String word) {
                callbackEntered.countDown();
                try {
                    if (!releaseCallback.await(2, TimeUnit.SECONDS)) {
                        throw new AssertionError("timed out waiting to release frequency callback");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                return 0;
            }
        };
        try {
            java.util.concurrent.Future<?> lookup = pool.submit(() -> lookupAction.accept(dictionary, freq));
            assertTrue("lookup should reach frequency callback",
                    callbackEntered.await(1, TimeUnit.SECONDS));
            java.util.concurrent.Future<?> writer = pool.submit(
                    () -> dictionary.addWord("动态词", "dong tai ci", 8000));
            writer.get(1, TimeUnit.SECONDS);
            releaseCallback.countDown();
            lookup.get(1, TimeUnit.SECONDS);
            assertTrue(dictionary.hasWord("动态词"));
        } finally {
            releaseCallback.countDown();
            pool.shutdownNow();
            pool.awaitTermination(2, TimeUnit.SECONDS);
        }
    }
}
