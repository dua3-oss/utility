package com.dua3.utility.data;

import org.apache.logging.log4j.internal.annotation.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static com.dua3.utility.data.Cache.KeyComparison.IDENTITY;
import static com.dua3.utility.data.Cache.ReferenceType.WEAK_REFERENCES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class CacheTest {

    @Test
    void testCacheSoftReferences() {
        AtomicInteger computeCount = new AtomicInteger(0);
        Cache<String, String> cache = new Cache<>(Cache.ReferenceType.SOFT_REFERENCES, key -> {
            computeCount.incrementAndGet();
            return "value_for_" + key;
        });

        String first = cache.get("a");
        assertEquals("value_for_a", first);
        assertEquals(1, computeCount.get());

        assertSame(first, cache.get("a"));
        assertEquals(1, computeCount.get());

        assertEquals("value_for_b", cache.get("b"));
        assertEquals(2, computeCount.get());

        assertTrue(cache.toString().contains("Cache backed by"));
    }

    @Test
    void testCacheWeakReferences() {
        AtomicInteger computeCount = new AtomicInteger(0);
        Cache<Integer, String> cache = new Cache<>(Cache.ReferenceType.WEAK_REFERENCES, key -> {
            computeCount.incrementAndGet();
            return "num_" + key;
        });

        String first = cache.get(1);
        assertEquals("num_1", first);
        assertSame(first, cache.get(1));
        assertEquals(1, computeCount.get());
        assertNotNull(cache.toString());
    }

    @Test
    void clearRemovesEntriesAndRecomputesValues() {
        AtomicInteger computeCount = new AtomicInteger(0);
        Cache<String, Object> cache = new Cache<>(Cache.ReferenceType.SOFT_REFERENCES, key -> {
            computeCount.incrementAndGet();
            return new Object();
        });

        Object first = cache.get("key");
        assertEquals(1, computeCount.get());
        assertTrue(cache.toString().contains("[1 entries]"));

        cache.clear();

        assertTrue(cache.toString().contains("[0 entries]"));
        Object second = cache.get("key");
        assertEquals(2, computeCount.get());
        assertNotSame(first, second);
    }

    @Test
    void originalConstructorSharesValuesForEqualKeys() {
        Cache<Key, Value> cache = new Cache<>(WEAK_REFERENCES, Value::new);
        Key first = new Key(1);
        Key second = new Key(1);

        Value value = cache.get(first);

        assertSame(first, value.key());
        assertSame(value, cache.get(second));
        assertTrue(hasEntryCount(cache, 1));
    }

    @Test
    void originalConstructorEvictsCollectedValues() throws InterruptedException {
        Cache<Key, Object> cache = new Cache<>(WEAK_REFERENCES, ignored -> new Object());
        Key key = new Key(1);
        WeakReference<Object> discarded = cacheTemporaryValue(cache, key);

        awaitCollection(() -> discarded.refersTo(null) && hasEntryCount(cache, 0));

        Reference.reachabilityFence(key);
    }

    @ParameterizedTest
    @EnumSource(Cache.ReferenceType.class)
    void identityModeDistinguishesEqualKeys(Cache.ReferenceType type) {
        Cache<Key, Value> cache = new Cache<>(type, IDENTITY, Value::new);
        Key first = new Key(1);
        Key second = new Key(1);
        assertEquals(first, second);

        Value firstValue = cache.get(first);
        Value secondValue = cache.get(second);

        assertNotSame(firstValue, secondValue);
        assertSame(first, firstValue.key());
        assertSame(second, secondValue.key());
        assertSame(firstValue, cache.get(first));
        assertSame(secondValue, cache.get(second));
        assertTrue(hasEntryCount(cache, 2));
    }

    @Test
    void identityModeDoesNotCallKeyEqualityOrHashCode() {
        Object key = new Object() {
            @Override
            @SuppressFBWarnings("EQ_UNUSUAL")
            public boolean equals(Object other) {
                throw new AssertionError("identity cache called equals");
            }

            @Override
            public int hashCode() {
                throw new AssertionError("identity cache called hashCode");
            }
        };
        Cache<Object, Object> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, ignored -> new Object());

        Object value = cache.get(key);
        assertSame(value, cache.get(key));
        cache.clear();
        assertTrue(hasEntryCount(cache, 0));
    }

    @Test
    void concurrentIdentityLookupsComputeOncePerKey() throws Exception {
        int callers = 16;
        CyclicBarrier start = new CyclicBarrier(callers);
        ExecutorService executor = Executors.newFixedThreadPool(callers);
        AtomicInteger computations = new AtomicInteger();
        Cache<Key, Value> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, key -> {
            computations.incrementAndGet();
            return new Value(key);
        });
        Key first = new Key(1);
        Key second = new Key(1);

        try {
            List<Future<Value>> lookups = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                Key key = i % 2 == 0 ? first : second;
                lookups.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return cache.get(key);
                }));
            }

            Value firstValue = lookups.get(0).get(10, TimeUnit.SECONDS);
            Value secondValue = lookups.get(1).get(10, TimeUnit.SECONDS);
            assertSame(first, firstValue.key());
            assertSame(second, secondValue.key());
            for (int i = 0; i < callers; i++) {
                assertSame(i % 2 == 0 ? firstValue : secondValue, lookups.get(i).get(10, TimeUnit.SECONDS));
            }
            assertEquals(2, computations.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void collectedValueEvictsOnlyItsEntryAndCanBeRecomputed() throws InterruptedException {
        AtomicInteger computations = new AtomicInteger();
        Cache<Key, Object> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, key -> {
            computations.incrementAndGet();
            return new Object();
        });
        Key key = new Key(1);
        Key equalKey = new Key(1);
        Object retained = cache.get(equalKey);
        WeakReference<Object> discarded = new WeakReference<>(cache.get(key));

        awaitCollection(() -> discarded.refersTo(null) && hasEntryCount(cache, 1));

        assertSame(retained, cache.get(equalKey));
        Object recomputed = cache.get(key);
        assertSame(recomputed, cache.get(key));
        assertEquals(3, computations.get());
        assertTrue(hasEntryCount(cache, 2));
    }

    @ParameterizedTest
    @EnumSource(Cache.ReferenceType.class)
    void collectedKeyEvictsEntryEvenWhileValueIsLive(Cache.ReferenceType type) throws InterruptedException {
        Object retained = new Object();
        Cache<Key, Object> cache = new Cache<>(type, IDENTITY, ignored -> retained);
        WeakReference<Key> key = cacheTemporaryKey(cache);

        awaitCollection(() -> key.refersTo(null) && hasEntryCount(cache, 0));

        Reference.reachabilityFence(retained);
    }

    @Test
    void keyReturnedAsValueDoesNotKeepEntryAlive() throws InterruptedException {
        Cache<Key, Key> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, Function.identity());
        WeakReference<Key> key = cacheTemporaryKey(cache);

        awaitCollection(() -> key.refersTo(null) && hasEntryCount(cache, 0));
    }

    @Test
    void clearRemovesIdentityEntriesAndOldValuesDoNotEvictReplacements() throws InterruptedException {
        Cache<Key, Value> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, Value::new);
        Key first = new Key(1);
        Key second = new Key(1);
        WeakReference<Value> oldFirst = cacheTemporaryValue(cache, first);
        WeakReference<Value> oldSecond = cacheTemporaryValue(cache, second);

        cache.clear();
        assertTrue(hasEntryCount(cache, 0));
        Value newFirst = cache.get(first);
        Value newSecond = cache.get(second);
        assertFalse(oldFirst.refersTo(newFirst));
        assertFalse(oldSecond.refersTo(newSecond));

        awaitCollection(() -> oldFirst.refersTo(null) && oldSecond.refersTo(null));

        assertTrue(hasEntryCount(cache, 2));
        assertSame(newFirst, cache.get(first));
        assertSame(newSecond, cache.get(second));
    }

    @Test
    void failedIdentityComputationLeavesNoEntryAndCanBeRetried() {
        AtomicInteger attempts = new AtomicInteger();
        Cache<Key, Value> cache = new Cache<>(WEAK_REFERENCES, IDENTITY, key -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("first attempt");
            }
            return new Value(key);
        });
        Key key = new Key(1);

        assertThrows(IllegalStateException.class, () -> cache.get(key));
        assertTrue(hasEntryCount(cache, 0));
        Value value = cache.get(key);
        assertSame(value, cache.get(key));
        assertEquals(2, attempts.get());
    }

    private static WeakReference<Key> cacheTemporaryKey(Cache<Key, ?> cache) {
        Key key = new Key(1);
        Object value = cache.get(key);
        assertTrue(hasEntryCount(cache, 1));
        Reference.reachabilityFence(value);
        return new WeakReference<>(key);
    }

    private static <K, V> WeakReference<V> cacheTemporaryValue(Cache<K, V> cache, K key) {
        return new WeakReference<>(cache.get(key));
    }

    private static boolean hasEntryCount(Cache<?, ?> cache, int count) {
        return cache.toString().endsWith("[" + count + " entries]");
    }

    private static void awaitCollection(BooleanSupplier condition) throws InterruptedException {
        long start = System.nanoTime();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() - start >= Duration.ofSeconds(10).toNanos()) {
                fail("References were not collected and cache entries cleaned within 10 seconds");
            }
            System.gc();
            Thread.sleep(100);
        }
    }

    private record Key(int value) {}

    private record Value(Key key) {}
}
