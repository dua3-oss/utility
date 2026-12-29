package com.dua3.utility.concurrent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Utility class providing helpers and a fluent builder for creating configured {@link ExecutorService} instances.
 */
public final class ConcurrentUtil {
    private static final Logger LOG = LogManager.getLogger(ConcurrentUtil.class);

    private ConcurrentUtil() {
        // utility class constructor
    }

    /**
     * Specifies the type of threads created by an executor.
     */
    public enum ThreadType {
        /**
         * Platform daemon threads that do not prevent the JVM from exiting when all non-daemon threads finish.
         */
        DAEMON,
        /**
         * Standard non-daemon platform threads.
         */
        PLATFORM,
        /**
         * Lightweight virtual threads managed by the JVM.
         */
        VIRTUAL
    }

    /**
     * Thread scheduling priority levels mapped to standard {@link Thread} priority constants.
     */
    public enum Priority {
        /**
         * Minimum thread priority ({@link Thread#MIN_PRIORITY}).
         */
        MIN(Thread.MIN_PRIORITY),
        /**
         * Low thread priority, midway between {@link #MIN} and {@link #NORMAL}.
         */
        LOW((Thread.MIN_PRIORITY + Thread.NORM_PRIORITY) / 2),
        /**
         * Default thread priority ({@link Thread#NORM_PRIORITY}).
         */
        NORMAL(Thread.NORM_PRIORITY),
        /**
         * High thread priority, midway between {@link #NORMAL} and {@link #MAX}.
         */
        HIGH((Thread.MAX_PRIORITY + Thread.NORM_PRIORITY) / 2),
        /**
         * Maximum thread priority ({@link Thread#MAX_PRIORITY}).
         */
        MAX(Thread.MAX_PRIORITY);

        private final int intValue;

        Priority(int priorityAsInt) {
            this.intValue = priorityAsInt;
        }

        /**
         * Returns the corresponding {@link Thread} priority integer value (between {@link Thread#MIN_PRIORITY}
         * and {@link Thread#MAX_PRIORITY}).
         *
         * @return the numeric thread priority
         */
        public int toInt() {
            return intValue;
        }
    }

    /**
     * Strategy interface determining the maximum number of concurrent threads or tasks allowed by an executor.
     */
    @FunctionalInterface
    public interface Concurrency {
        /**
         * Returns the target number of concurrent threads.
         *
         * @return the concurrency level (must be {@code >= 1})
         */
        int nThreads();

        /**
         * Concurrency level of {@code 1} (single-threaded execution).
         */
        Concurrency SINGLE = () -> 1;

        /**
         * Unbounded concurrency ({@link Integer#MAX_VALUE}).
         */
        Concurrency UNBOUND = () -> Integer.MAX_VALUE;

        /**
         * Concurrency matching the number of processors available to the JVM ({@link Runtime#availableProcessors()}).
         */
        Concurrency AVAILABLE_CPUS = () -> Runtime.getRuntime().availableProcessors();

        /**
         * Concurrency equal to {@code Runtime.getRuntime().availableProcessors() - 1}, with a minimum of {@code 1}.
         */
        Concurrency AVAILABLE_CPUS_MINUS_ONE = () -> Math.max(1, Runtime.getRuntime().availableProcessors() - 1);

        /**
         * Creates a fixed concurrency strategy with the specified thread count.
         *
         * @param nThreads the number of concurrent threads (must be {@code >= 1})
         * @return a {@link Concurrency} instance returning {@code nThreads}
         * @throws IllegalArgumentException if {@code nThreads < 1}
         */
        static Concurrency fixed(int nThreads) {
            if (nThreads < 1) {
                throw new IllegalArgumentException("nThreads must be greater than 0");
            }
            return () -> nThreads;
        }
    }

    /**
     * Creates a new {@link ExecutorServiceBuilder} initialized with default settings:
     * {@link ThreadType#PLATFORM}, {@link Priority#NORMAL}, {@link Concurrency#AVAILABLE_CPUS_MINUS_ONE},
     * and prefix {@code "unnamed-"}.
     *
     * @return a new {@link ExecutorServiceBuilder}
     */
    public static ExecutorServiceBuilder executorBuilder() {
        return new ExecutorServiceBuilder();
    }

    /**
     * Fluent builder for creating configured {@link ExecutorService} instances.
     */
    public static final class ExecutorServiceBuilder {
        private ThreadType threadType = ThreadType.PLATFORM;
        private Priority priority = Priority.NORMAL;
        private Concurrency concurrency = Concurrency.AVAILABLE_CPUS_MINUS_ONE;
        private String threadNamePrefix = "unnamed-";

        private ExecutorServiceBuilder() {
            // instantiate via ConcurrentUtil.executorBuilder()
        }

        /**
         * Builds and returns a new {@link ExecutorService} configured according to this builder's settings.
         * <p>
         * Note: If {@link ThreadType#VIRTUAL} is selected with a priority other than {@link Priority#NORMAL},
         * a warning is logged and the priority setting is ignored, as virtual threads always run at
         * {@link Thread#NORM_PRIORITY}.
         *
         * @return a configured {@link ExecutorService}
         * @throws IllegalStateException if the configured {@link Concurrency} returns a value less than {@code 1}
         */
        public ExecutorService build() {
            int nThreads = concurrency.nThreads();

            if (nThreads < 1) {
                throw new IllegalStateException("nThreads must be greater than 0, check the concurrency argument");
            }

            return switch (threadType) {
                case DAEMON, PLATFORM -> {
                    var threadFactory = Thread.ofPlatform()
                            .priority(priority.toInt())
                            .name(threadNamePrefix, 0)
                            .daemon(threadType == ThreadType.DAEMON)
                            .factory();
                    yield switch (nThreads) {
                        case Integer.MAX_VALUE -> Executors.newCachedThreadPool(threadFactory);
                        case 1 -> Executors.newSingleThreadExecutor(threadFactory);
                        default -> Executors.newFixedThreadPool(nThreads, threadFactory);
                    };
                }
                case VIRTUAL -> {
                    if (priority != Priority.NORMAL) {
                        LOG.warn("Setting priority is ignored for virtual threads");
                    }

                    yield nThreads == Integer.MAX_VALUE
                            ? Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name(threadNamePrefix, 0).factory())
                            : new BoundedVirtualExecutorService(nThreads, threadNamePrefix);
                }
            };
        }

        /**
         * Sets the type of threads created by the executor.
         *
         * @param threadType the {@link ThreadType} to use
         * @return this builder
         */
        public ExecutorServiceBuilder type(ThreadType threadType) {
            this.threadType = threadType;
            return this;
        }

        /**
         * Sets the scheduling priority for platform and daemon threads.
         * Ignored when {@link ThreadType#VIRTUAL} is used.
         *
         * @param priority the {@link Priority} to assign
         * @return this builder
         */
        public ExecutorServiceBuilder priority(Priority priority) {
            this.priority = priority;
            return this;
        }

        /**
         * Sets the concurrency strategy controlling the maximum number of concurrent threads or tasks.
         *
         * @param concurrency the {@link Concurrency} strategy
         * @return this builder
         */
        public ExecutorServiceBuilder concurrency(Concurrency concurrency) {
            this.concurrency = concurrency;
            return this;
        }

        /**
         * Sets the prefix used to name worker threads (a zero-based counter is appended automatically).
         *
         * @param threadNamePrefix the thread name prefix
         * @return this builder
         */
        public ExecutorServiceBuilder prefix(String threadNamePrefix) {
            this.threadNamePrefix = threadNamePrefix;
            return this;
        }
    }
}
