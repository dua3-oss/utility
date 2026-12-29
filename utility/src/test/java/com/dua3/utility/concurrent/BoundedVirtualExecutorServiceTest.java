package com.dua3.utility.concurrent;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BoundedVirtualExecutorServiceTest {

    private static final long WAIT_SECONDS = 10;

    private static void assertNullArgumentRejected(Executable action) {
        Throwable failure = assertThrows(Throwable.class, action);
        assertTrue(failure instanceof NullPointerException || failure instanceof AssertionError);
    }

    /**
     * A platform thread calling {@code execute()}, recording how the call ended.
     */
    private static final class Submitter {
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicBoolean interruptedAfterwards = new AtomicBoolean();
        final Thread thread;

        Submitter(BoundedVirtualExecutorService executor, Runnable task) {
            thread = Thread.ofPlatform().daemon().start(() -> {
                try {
                    executor.execute(task);
                } catch (Throwable t) {
                    thrown.set(t);
                }
                interruptedAfterwards.set(Thread.currentThread().isInterrupted());
            });
        }

        void awaitBlocked() throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
            while (thread.getState() != Thread.State.WAITING) {
                assertTrue(thread.isAlive(), "submitter should block, but returned");
                assertTrue(System.nanoTime() < deadline, "submitter did not block");
                Thread.sleep(1);
            }
        }

        void awaitDone() throws InterruptedException {
            assertTrue(thread.join(java.time.Duration.ofSeconds(WAIT_SECONDS)), "submitter is still blocked");
        }
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(WAIT_SECONDS, TimeUnit.SECONDS), "timeout waiting for latch");
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException ignored) {
                // simulates a task that does not respond to interruption
            }
        }
    }

    /** Submit a task that occupies a permit, ignoring interrupts, until the latch is released. */
    private static Future<?> occupy(BoundedVirtualExecutorService executor, CountDownLatch release) throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        Future<?> future = executor.submit(() -> {
            started.countDown();
            awaitUninterruptibly(release);
        });
        await(started);
        return future;
    }

    // --- construction and argument checks

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void constructorRejectsNonPositiveLimit(int limit) {
        assertThrows(IllegalArgumentException.class, () -> new BoundedVirtualExecutorService(limit));
        assertThrows(IllegalArgumentException.class, () -> new BoundedVirtualExecutorService(limit, "x-"));
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    @SuppressFBWarnings({"RV_RETURN_VALUE_IGNORED_BAD_PRACTICE", "NP_NONNULL_PARAM_VIOLATION"})
    void nullArgumentsAreRejected() {
        assertNullArgumentRejected(() -> new BoundedVirtualExecutorService(1, null));
        try (var executor = new BoundedVirtualExecutorService(1)) {
            assertNullArgumentRejected(() -> executor.execute(null));
            assertNullArgumentRejected(() -> executor.submit((Runnable) null));
            assertNullArgumentRejected(() -> executor.submit((Callable<?>) null));
        }
    }

    @Test
    void maximumLimitSupportsShutdown() throws Exception {
        var executor = new BoundedVirtualExecutorService(Integer.MAX_VALUE);
        assertEquals(1, executor.submit(() -> 1).get());
        executor.shutdown();
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
    }

    // --- execution

    @Test
    void tasksRunInNewNamedVirtualThreads() throws Exception {
        try (var executor = new BoundedVirtualExecutorService(1, "test-")) {
            Thread first = executor.submit(Thread::currentThread).get();
            Thread second = executor.submit(Thread::currentThread).get();
            assertTrue(first.isVirtual());
            assertTrue(second.isVirtual());
            assertNotSame(first, second);
            assertEquals("test-0", first.getName());
            assertEquals("test-1", second.getName());
        }
    }

    @Test
    void defaultThreadNamePrefix() throws Exception {
        try (var executor = new BoundedVirtualExecutorService(1)) {
            assertEquals("bounded-virtual-0", executor.submit(() -> Thread.currentThread().getName()).get());
        }
    }

    @Test
    void concurrencyReachesButNeverExceedsLimit() throws Exception {
        int limit = 4;
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        CountDownLatch full = new CountDownLatch(limit);
        List<Future<?>> futures = new ArrayList<>();
        try (var executor = new BoundedVirtualExecutorService(limit)) {
            for (int i = 0; i < 200; i++) {
                futures.add(executor.submit(() -> {
                    peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                    try {
                        full.countDown();
                        await(full);
                        Thread.sleep(1);
                    } finally {
                        running.decrementAndGet();
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        }
        assertEquals(limit, peak.get());
    }

    @Test
    void executeBlocksUntilPermitIsAvailable() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch ran = new CountDownLatch(1);
        try (var executor = new BoundedVirtualExecutorService(1)) {
            try {
                occupy(executor, release);
                Submitter submitter = new Submitter(executor, ran::countDown);
                submitter.awaitBlocked();
                assertEquals(1, ran.getCount());

                release.countDown();
                submitter.awaitDone();
                await(ran);
                assertNull(submitter.thrown.get());
                assertFalse(submitter.interruptedAfterwards.get());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void failingTasksReleaseTheirPermit() throws Exception {
        try (var executor = new BoundedVirtualExecutorService(1)) {
            for (int i = 0; i < 5; i++) {
                Future<?> future = executor.submit(() -> {
                    throw new IllegalStateException("expected");
                });
                ExecutionException e = assertThrows(ExecutionException.class, future::get);
                assertInstanceOf(IllegalStateException.class, e.getCause());
            }
            // exceptions from execute() terminate the task's thread
            AtomicReference<Thread> thread = new AtomicReference<>();
            CountDownLatch handled = new CountDownLatch(1);
            executor.execute(() -> {
                thread.set(Thread.currentThread());
                Thread.currentThread().setUncaughtExceptionHandler((t, e) -> handled.countDown());
                throw new IllegalStateException("expected");
            });
            await(handled);
            assertNotNull(thread.get());
            assertEquals("ok", executor.submit(() -> "ok").get());
        }
    }

    @Test
    void invokeAllReturnsAllResultsInOrder() throws Exception {
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            int value = i;
            tasks.add(() -> value);
        }
        try (var executor = new BoundedVirtualExecutorService(3)) {
            List<Future<Integer>> futures = executor.invokeAll(tasks);
            assertEquals(20, futures.size());
            for (int i = 0; i < futures.size(); i++) {
                assertEquals(i, futures.get(i).get());
            }
        }
    }

    @Test
    void invokeAnyReturnsSuccessfulResult() throws Exception {
        List<Callable<String>> tasks = List.of(
                () -> {throw new IllegalStateException("expected");},
                () -> "ok"
        );
        try (var executor = new BoundedVirtualExecutorService(1)) {
            assertEquals("ok", executor.invokeAny(tasks));
        }
    }

    // --- cancellation

    @Test
    void cancelInterruptsOnlyTheCancelledTask() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var executor = new BoundedVirtualExecutorService(2)) {
            Future<?> victim = executor.submit(() -> {
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                }
            });
            Future<String> other = executor.submit(() -> {
                started.countDown();
                release.await();
                return "ok";
            });
            await(started);

            assertTrue(victim.cancel(true));
            await(interrupted);
            assertTrue(victim.isCancelled());
            assertThrows(CancellationException.class, victim::get);

            assertFalse(other.isDone());
            release.countDown();
            assertEquals("ok", other.get());
        }
    }

    @Test
    void cancelDoesNotLeakInterruptIntoLaterTasks() throws Exception {
        try (var executor = new BoundedVirtualExecutorService(1)) {
            for (int i = 0; i < 500; i++) {
                Future<?> victim = executor.submit(Thread::yield);
                victim.cancel(true);
                assertFalse(executor.submit(() -> Thread.currentThread().isInterrupted()).get());
            }
        }
    }

    @Test
    void cancelWithoutInterruptLetsTaskFinish() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        try (var executor = new BoundedVirtualExecutorService(1)) {
            Future<?> future = executor.submit(() -> {
                started.countDown();
                release.await();
                finished.countDown();
                return null;
            });
            await(started);
            assertTrue(future.cancel(false));
            release.countDown();
            await(finished);
        }
    }

    @Test
    void cancelledTaskHoldsPermitUntilItReturns() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch ran = new CountDownLatch(1);
        try (var executor = new BoundedVirtualExecutorService(1)) {
            try {
                Future<?> future = occupy(executor, release);
                assertTrue(future.cancel(true));
                assertTrue(future.isDone());

                Submitter submitter = new Submitter(executor, ran::countDown);
                submitter.awaitBlocked();
                assertEquals(1, ran.getCount());

                release.countDown();
                submitter.awaitDone();
                await(ran);
            } finally {
                release.countDown();
            }
        }
    }

    // --- interruption of the submitting thread

    @Test
    void interruptingBlockedSubmitterRejectsTaskAndKeepsInterruptStatus() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean ran = new AtomicBoolean();
        try (var executor = new BoundedVirtualExecutorService(1)) {
            try {
                occupy(executor, release);
                Submitter submitter = new Submitter(executor, () -> ran.set(true));
                submitter.awaitBlocked();
                submitter.thread.interrupt();
                submitter.awaitDone();

                RejectedExecutionException e = assertInstanceOf(RejectedExecutionException.class, submitter.thrown.get());
                assertInstanceOf(InterruptedException.class, e.getCause());
                assertTrue(submitter.interruptedAfterwards.get());
            } finally {
                release.countDown();
            }
            // no permit was lost
            assertEquals("ok", executor.submit(() -> "ok").get());
        }
        assertFalse(ran.get());
    }

    @Test
    void submissionFromInterruptedThreadIsRejected() throws Exception {
        try (var executor = new BoundedVirtualExecutorService(1)) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(RejectedExecutionException.class, () -> executor.execute(() -> {}));
            } finally {
                assertTrue(Thread.interrupted());
            }
            assertEquals("ok", executor.submit(() -> "ok").get());
        }
    }

    // --- shutdown

    @Test
    void lifecycleStates() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        var executor = new BoundedVirtualExecutorService(1);
        assertFalse(executor.isShutdown());
        assertFalse(executor.isTerminated());

        Future<?> running = occupy(executor, release);
        executor.shutdown();
        executor.shutdown(); // idempotent
        assertTrue(executor.isShutdown());
        assertFalse(executor.isTerminated());
        assertFalse(executor.awaitTermination(10, TimeUnit.MILLISECONDS));
        assertThrows(RejectedExecutionException.class, () -> executor.execute(() -> {}));

        release.countDown();
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        assertTrue(executor.isTerminated());
        running.get();
        assertFalse(running.isCancelled());
    }

    @Test
    void shutdownDoesNotInterruptRunningTasks() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var executor = new BoundedVirtualExecutorService(1);
        Future<String> future = executor.submit(() -> {
            started.countDown();
            release.await();
            return "ok";
        });
        await(started);
        executor.shutdown();
        release.countDown();
        assertEquals("ok", future.get());
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
    }

    @Test
    void shutdownNowInterruptsRunningTasksAndReturnsEmptyList() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch interrupted = new CountDownLatch(2);
        var executor = new BoundedVirtualExecutorService(2);
        for (int i = 0; i < 2; i++) {
            executor.execute(() -> {
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                }
            });
        }
        await(started);
        assertTrue(executor.shutdownNow().isEmpty());
        await(interrupted);
        assertTrue(executor.isShutdown());
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shutdownRejectsAllBlockedSubmittersWithoutInterruptingThem(boolean now) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        var executor = new BoundedVirtualExecutorService(1);
        try {
            occupy(executor, release);
            List<Submitter> submitters = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                submitters.add(new Submitter(executor, ran::incrementAndGet));
            }
            for (Submitter submitter : submitters) {
                submitter.awaitBlocked();
            }

            if (now) {
                assertTrue(executor.shutdownNow().isEmpty());
            } else {
                executor.shutdown();
            }

            // the running task still holds its permit
            for (Submitter submitter : submitters) {
                submitter.awaitDone();
                assertSame(RejectedExecutionException.class, submitter.thrown.get().getClass());
                assertFalse(submitter.interruptedAfterwards.get(), "submitter must not be interrupted by shutdown");
            }
            assertFalse(executor.isTerminated());
        } finally {
            release.countDown();
        }
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(0, ran.get());
    }

    @Test
    void submissionRacingWithShutdownNeverHangs() throws Exception {
        for (int i = 0; i < 500; i++) {
            CountDownLatch release = new CountDownLatch(1);
            AtomicBoolean ran = new AtomicBoolean();
            var executor = new BoundedVirtualExecutorService(1);
            try {
                occupy(executor, release);
                Submitter submitter = new Submitter(executor, () -> ran.set(true));
                if (i % 2 == 0) {
                    Thread.onSpinWait();
                } else {
                    Thread.yield();
                }
                executor.shutdownNow();
                submitter.awaitDone();
                assertInstanceOf(RejectedExecutionException.class, submitter.thrown.get());
                assertFalse(submitter.interruptedAfterwards.get());
            } finally {
                release.countDown();
            }
            assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
            assertFalse(ran.get());
        }
    }

    @Test
    void closeWaitsForRunningTasks() throws Exception {
        AtomicBoolean finished = new AtomicBoolean();
        CountDownLatch started = new CountDownLatch(1);
        var executor = new BoundedVirtualExecutorService(1);
        FutureTask<Void> task = new FutureTask<>(() -> {
            started.countDown();
            Thread.sleep(50);
            finished.set(true);
            return null;
        });
        executor.execute(task);
        await(started);
        executor.close();
        assertTrue(finished.get());
        assertTrue(executor.isTerminated());
        task.get();
        executor.close(); // idempotent
    }
}
