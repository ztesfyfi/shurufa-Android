package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class UserDictionaryCancellationTest {
    @Test public void parserStopsAtNextRowAfterSupersededLoadIsInterrupted() {
        AtomicInteger resolved = new AtomicInteger();
        AtomicBoolean interrupted = new AtomicBoolean();
        String source = "你好\n北京\n重庆\n";

        LinkedHashMap<String, UserDictionary.Entry> parsed = UserDictionary.parse(source, codePoint -> {
            resolved.incrementAndGet();
            if (interrupted.compareAndSet(false, true)) Thread.currentThread().interrupt();
            if (codePoint == '你') return "ni";
            if (codePoint == '好') return "hao";
            return "bei";
        });

        assertEquals("only the row already being parsed is retained", 1, parsed.size());
        assertTrue(parsed.containsKey("你好"));
        assertFalse(parsed.containsKey("北京"));
        assertEquals("resolver must not be called for later rows", 2, resolved.get());
        assertTrue("parser must not clear the cancellation signal",
                Thread.currentThread().isInterrupted());
        // Do not leak the interrupt flag into the rest of the test runner.
        Thread.interrupted();
    }
}
