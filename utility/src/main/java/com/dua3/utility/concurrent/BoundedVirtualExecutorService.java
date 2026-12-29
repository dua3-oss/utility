package com.dua3.utility.concurrent;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * An {@link ExecutorService} that runs each accepted task in a new virtual thread and limits the
 * number of tasks that have been admitted but have not yet completed.
 *
 * <p>Before dispatching a task, this executor acquires one of the configured permits. The permit
 * is released only after the task's {@link Runnable#run()} method returns, including when it
 * throws. Consequently, calls to {@link #execute(Runnable)} and methods such as
 * {@link #submit(java.util.concurrent.Callable)} can block while all permits are in use. The limit
 * applies to in-flight tasks, not to the number of callers waiting to submit work.
 *
 * <p>Cancellation does not release a permit prematurely. For example, after
 * {@link Future#cancel(boolean) cancel(true)}, a task that ignores interruption continues to hold
 * its permit until it actually returns. This preserves the concurrency bound, but means that a
 * non-cooperative task can continue to occupy capacity after its {@code Future} reports that it is
 * canceled.
 *
 * <p>Example:
 * <pre>{@code
 * try (var executor = new BoundedVirtualExecutorService(8, "render-")) {
 *     Future<Result> result = executor.submit(this::render);
 *     use(result.get());
 * }
 * }</pre>
 *
 * <p>Use care when submitting from tasks running in this same executor: if every permit is held by
 * a task that synchronously submits another task and waits for it, no permit is available for the
 * nested work and the tasks can deadlock. Timed bulk operations can also spend longer than their
 * timeout waiting for submission permits, because the timeout cannot prevent a blocking
 * {@code execute} call from acquiring one.
 *
 * <p>Interruption while a caller is waiting for a permit rejects that submission and restores the
 * caller's interrupt status. Shutdown rejects new submissions and wakes callers already waiting
 * for permits without interrupting them. {@link #shutdownNow()} additionally makes a
 * best-effort attempt to interrupt tasks that have started; a task that is itself blocked
 * submitting to this executor may therefore be interrupted as part of that attempt.
 *
 * <p><strong>Thread naming:</strong> A fresh virtual thread is created for each dispatched task.
 * The supplied thread name prefix is followed by a zero-based sequence number; the default prefix
 * is {@code "bounded-virtual-"}.
 */
public final class BoundedVirtualExecutorService extends AbstractExecutorService {
    private final ExecutorService delegate;
    private final Semaphore semaphore;
    private volatile boolean shutdown = false;

    /**
     * Creates an executor that runs at most {@code maxConcurrentTasks} tasks at a time.
     *
     * <p>Each task runs in its own virtual thread. The thread names use
     * {@code threadNamePrefix} followed by a zero-based sequence number.
     *
     * @param maxConcurrentTasks maximum number of admitted tasks that have not completed; must be
     *                           positive
     * @param threadNamePrefix prefix for virtual-thread names
     * @throws IllegalArgumentException if {@code maxConcurrentTasks} is not positive
     * @throws NullPointerException if {@code threadNamePrefix} is {@code null}
     */
    public BoundedVirtualExecutorService(int maxConcurrentTasks, String threadNamePrefix) {
        if (maxConcurrentTasks <= 0) {
            throw new IllegalArgumentException("maxConcurrentTasks must be > 0");
        }
        Objects.requireNonNull(threadNamePrefix, "threadNamePrefix must not be null");

        // Creates named virtual threads: e.g., "pdf-render-0", "pdf-render-1", ...
        ThreadFactory factory = Thread.ofVirtual()
                .name(threadNamePrefix, 0)
                .factory();

        this.delegate = Executors.newThreadPerTaskExecutor(factory);
        this.semaphore = new Semaphore(maxConcurrentTasks);
    }

    /**
     * Creates an executor that runs at most {@code maxConcurrentTasks} tasks at a time, using the
     * default virtual-thread name prefix {@code "bounded-virtual-"}.
     *
     * @param maxConcurrentTasks maximum number of admitted tasks that have not completed; must be
     *                           positive
     * @throws IllegalArgumentException if {@code maxConcurrentTasks} is not positive
     */
    public BoundedVirtualExecutorService(int maxConcurrentTasks) {
        this(maxConcurrentTasks, "bounded-virtual-");
    }

    /**
     * Executes the command in a new virtual thread after acquiring an execution permit.
     *
     * <p>This method blocks the calling thread if all permits are in use. The permit remains in
     * use until {@code command.run()} returns. If the waiting caller is interrupted, the command
     * is not dispatched, the interrupt status is restored, and a
     * {@link RejectedExecutionException} is thrown.
     *
     * @param command the task to execute
     * @throws NullPointerException if {@code command} is {@code null}
     * @throws RejectedExecutionException if this executor has been shut down, or if the caller is
     *                                     interrupted while waiting for a permit
     */
    @Override
    @SuppressWarnings("java:S1181") // suppress, the throwable is rethrown
    public void execute(Runnable command) {
        Objects.requireNonNull(command);
        if (shutdown) {
            throw new RejectedExecutionException("Executor has been shut down");
        }

        try {
            semaphore.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RejectedExecutionException("Interrupted while waiting for execution permit", e);
        }

        if (shutdown) {
            semaphore.release();
            throw new RejectedExecutionException("Executor was shut down while waiting for permit");
        }

        try {
            delegate.execute(() -> {
                try {
                    command.run();
                } finally {
                    semaphore.release();
                }
            });
        } catch (Throwable t) {
            semaphore.release();
            //noinspection ProhibitedExceptionThrown
            throw t;
        }
    }

    /**
     * Initiates an orderly shutdown. Previously accepted tasks are allowed to finish, but new
     * submissions are rejected. Callers blocked waiting for permits are woken and their pending
     * submissions are rejected; those callers are not interrupted.
     *
     * <p>This method does not wait for active tasks to complete. Use
     * {@link #awaitTermination(long, TimeUnit)} to wait for termination.
     */
    @Override
    public void shutdown() {
        shutdown = true;
        delegate.shutdown();
        wakeSubmitters();
    }

    /**
     * Attempts to stop all actively executing tasks and returns tasks that never commenced
     * execution. Whether an active task stops depends on whether it responds to interruption.
     * Threads waiting for permits are not interrupted merely to wake them. A submitter that is
     * itself an active task of this executor may be interrupted as part of this method's attempt
     * to stop active tasks.
     *
     * @return tasks that never commenced execution (possibly empty)
     */
    @Override
    public List<Runnable> shutdownNow() {
        shutdown = true;
        List<Runnable> neverStarted = delegate.shutdownNow();
        wakeSubmitters();
        return neverStarted;
    }

    private void wakeSubmitters() {
        if (semaphore.availablePermits() == 0) {
            semaphore.release();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isShutdown() {
        return shutdown;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isTerminated() {
        return delegate.isTerminated();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return delegate.awaitTermination(timeout, unit);
    }
}
