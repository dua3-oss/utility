package com.dua3.utility.concurrent;

import com.dua3.utility.concurrent.ConcurrentUtil.Concurrency;
import com.dua3.utility.concurrent.ConcurrentUtil.Priority;
import com.dua3.utility.concurrent.ConcurrentUtil.ThreadType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ConcurrentUtilTest {

    @Test
    void testPriorityValues() {
        assertEquals(Thread.MIN_PRIORITY, Priority.MIN.toInt());
        assertEquals(Thread.NORM_PRIORITY, Priority.NORMAL.toInt());
        assertEquals(Thread.MAX_PRIORITY, Priority.MAX.toInt());
        assertTrue(Priority.MIN.toInt() < Priority.LOW.toInt());
        assertTrue(Priority.LOW.toInt() < Priority.NORMAL.toInt());
        assertTrue(Priority.NORMAL.toInt() < Priority.HIGH.toInt());
        assertTrue(Priority.HIGH.toInt() < Priority.MAX.toInt());
    }

    @Test
    void testConcurrencyConstants() {
        int cpus = Runtime.getRuntime().availableProcessors();
        assertEquals(1, Concurrency.SINGLE.nThreads());
        assertEquals(Integer.MAX_VALUE, Concurrency.UNBOUND.nThreads());
        assertEquals(cpus, Concurrency.AVAILABLE_CPUS.nThreads());
        assertEquals(Math.max(1, cpus - 1), Concurrency.AVAILABLE_CPUS_MINUS_ONE.nThreads());
        assertEquals(7, Concurrency.fixed(7).nThreads());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -100, Integer.MIN_VALUE})
    void testConcurrencyFixedRejectsNonPositive(int invalidCount) {
        assertThrows(IllegalArgumentException.class, () -> Concurrency.fixed(invalidCount));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void testBuilderRejectsCustomNonPositiveConcurrency(int invalidCount) {
        var builder = ConcurrentUtil.executorBuilder().concurrency(() -> invalidCount);
        assertThrows(IllegalStateException.class, builder::build);
    }

    @Test
    void testDefaultBuilderSettings() throws Exception {
        AtomicBoolean isVirtual = new AtomicBoolean();
        AtomicBoolean isDaemon = new AtomicBoolean();
        AtomicInteger priority = new AtomicInteger();
        AtomicReference<String> threadName = new AtomicReference<>();

        try (ExecutorService executor = ConcurrentUtil.executorBuilder().build()) {
            executor.submit(() -> {
                Thread t = Thread.currentThread();
                isVirtual.set(t.isVirtual());
                isDaemon.set(t.isDaemon());
                priority.set(t.getPriority());
                threadName.set(t.getName());
            }).get(5, TimeUnit.SECONDS);
        }

        assertFalse(isVirtual.get());
        assertFalse(isDaemon.get());
        assertEquals(Thread.NORM_PRIORITY, priority.get());
        assertTrue(threadName.get().startsWith("unnamed-"));
    }

    @ParameterizedTest
    @EnumSource(Priority.class)
    void testPlatformThreadProperties(Priority expectedPriority) throws Exception {
        AtomicBoolean isVirtual = new AtomicBoolean(true);
        AtomicBoolean isDaemon = new AtomicBoolean(true);
        AtomicInteger actualPriority = new AtomicInteger();
        AtomicReference<String> threadName = new AtomicReference<>();

        try (ExecutorService executor = ConcurrentUtil.executorBuilder()
                .type(ThreadType.PLATFORM)
                .priority(expectedPriority)
                .concurrency(Concurrency.SINGLE)
                .prefix("plat-worker-")
                .build()) {
            executor.submit(() -> {
                Thread t = Thread.currentThread();
                isVirtual.set(t.isVirtual());
                isDaemon.set(t.isDaemon());
                actualPriority.set(t.getPriority());
                threadName.set(t.getName());
            }).get(5, TimeUnit.SECONDS);
        }

        assertFalse(isVirtual.get());
        assertFalse(isDaemon.get());
        assertEquals(expectedPriority.toInt(), actualPriority.get());
        assertEquals("plat-worker-0", threadName.get());
    }

    @ParameterizedTest
    @EnumSource(Priority.class)
    void testDaemonThreadProperties(Priority expectedPriority) throws Exception {
        AtomicBoolean isVirtual = new AtomicBoolean(true);
        AtomicBoolean isDaemon = new AtomicBoolean(false);
        AtomicInteger actualPriority = new AtomicInteger();
        AtomicReference<String> threadName = new AtomicReference<>();

        try (ExecutorService executor = ConcurrentUtil.executorBuilder()
                .type(ThreadType.DAEMON)
                .priority(expectedPriority)
                .concurrency(Concurrency.fixed(2))
                .prefix("daemon-worker-")
                .build()) {
            executor.submit(() -> {
                Thread t = Thread.currentThread();
                isVirtual.set(t.isVirtual());
                isDaemon.set(t.isDaemon());
                actualPriority.set(t.getPriority());
                threadName.set(t.getName());
            }).get(5, TimeUnit.SECONDS);
        }

        assertFalse(isVirtual.get());
        assertTrue(isDaemon.get());
        assertEquals(expectedPriority.toInt(), actualPriority.get());
        assertEquals("daemon-worker-0", threadName.get());
    }

    @Test
    void testBoundedVirtualThreadProperties() throws Exception {
        AtomicBoolean isVirtual = new AtomicBoolean(false);
        AtomicInteger actualPriority = new AtomicInteger();
        AtomicReference<String> threadName = new AtomicReference<>();

        try (ExecutorService executor = ConcurrentUtil.executorBuilder()
                .type(ThreadType.VIRTUAL)
                .priority(Priority.MIN) // should log warning and be ignored
                .concurrency(Concurrency.fixed(3))
                .prefix("v-bounded-")
                .build()) {
            assertInstanceOf(BoundedVirtualExecutorService.class, executor);
            executor.submit(() -> {
                Thread t = Thread.currentThread();
                isVirtual.set(t.isVirtual());
                actualPriority.set(t.getPriority());
                threadName.set(t.getName());
            }).get(5, TimeUnit.SECONDS);
        }

        assertTrue(isVirtual.get());
        assertEquals(Thread.NORM_PRIORITY, actualPriority.get());
        assertTrue(threadName.get().startsWith("v-bounded-"));
    }

    @Test
    void testUnboundVirtualThreadProperties() throws Exception {
        int taskCount = 25;
        CountDownLatch allStarted = new CountDownLatch(taskCount);
        CountDownLatch release = new CountDownLatch(1);
        Set<String> names = ConcurrentHashMap.newKeySet();
        AtomicBoolean allVirtual = new AtomicBoolean(true);

        try (ExecutorService executor = ConcurrentUtil.executorBuilder()
                .type(ThreadType.VIRTUAL)
                .concurrency(Concurrency.UNBOUND)
                .prefix("v-unbound-")
                .build()) {
            assertFalse(executor instanceof BoundedVirtualExecutorService);

            for (int i = 0; i < taskCount; i++) {
                executor.execute(() -> {
                    Thread t = Thread.currentThread();
                    if (!t.isVirtual()) {
                        allVirtual.set(false);
                    }
                    names.add(t.getName());
                    allStarted.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }

            assertTrue(allStarted.await(5, TimeUnit.SECONDS), "All unbound virtual threads should run concurrently");
            release.countDown();
        }

        assertTrue(allVirtual.get());
        assertEquals(taskCount, names.size());
        assertTrue(names.stream().allMatch(n -> n.startsWith("v-unbound-")));
    }

    @Test
    void testUnboundPlatformThreadPoolScalesBeyondOne() throws Exception {
        int taskCount = 10;
        CountDownLatch allStarted = new CountDownLatch(taskCount);
        CountDownLatch release = new CountDownLatch(1);

        try (ExecutorService executor = ConcurrentUtil.executorBuilder()
                .type(ThreadType.PLATFORM)
                .concurrency(Concurrency.UNBOUND)
                .prefix("plat-cached-")
                .build()) {
            List<Callable<String>> callables = new ArrayList<>();
            for (int i = 0; i < taskCount; i++) {
                callables.add(() -> {
                    allStarted.countDown();
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                    return Thread.currentThread().getName();
                });
            }

            List<Future<String>> futures = new ArrayList<>();
            for (Callable<String> c : callables) {
                futures.add(executor.submit(c));
            }

            assertTrue(allStarted.await(5, TimeUnit.SECONDS), "Cached thread pool should run all tasks concurrently");
            release.countDown();

            for (Future<String> f : futures) {
                assertTrue(f.get(5, TimeUnit.SECONDS).startsWith("plat-cached-"));
            }
        }
    }
}
