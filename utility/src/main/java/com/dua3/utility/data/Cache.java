/*
 * Copyright 2015 Axel Howind (axel@dua3.com).
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.dua3.utility.data;

import org.jspecify.annotations.Nullable;

import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * A simple thread-safe cache implementation.
 * <p>
 * NOTE: This class is not intended as a replacement for {@code JCache} (JSR 107).
 *
 * @param <K> key class
 * @param <V> value class
 */
public class Cache<K, V> {

    private static final Cleaner CLEANER = Cleaner.create();

    private final KeyComparison keyComparison;
    private final Function<V, Reference<V>> newReference;
    private final Function<? super K, ? extends V> compute;
    private final Map<Object, Entry<V>> items = new ConcurrentHashMap<>();
    private final WeakReference<Map<Object, Entry<V>>> weakItems = new WeakReference<>(items);

    /**
     * Constructs a cache that compares keys using {@link Object#equals(Object)}.
     *
     * @param type    the type of the cache, either SOFT_REFERENCES or WEAK_REFERENCES
     * @param compute a function that computes the value for the given key if it is not already present in the cache
     */
    public Cache(ReferenceType type, Function<? super K, ? extends V> compute) {
        this(type, KeyComparison.EQUALITY, compute);
    }

    /**
     * Constructs a cache with the given value reference type and key comparison.
     *
     * @param type the reference type for values
     * @param keyComparison how keys are compared and retained
     * @param compute a function that computes the value for the given key if it is not already present in the cache
     */
    public Cache(ReferenceType type, KeyComparison keyComparison, Function<? super K, ? extends V> compute) {
        this.keyComparison = Objects.requireNonNull(keyComparison);
        this.compute = compute;
        this.newReference = switch (type) {
            case SOFT_REFERENCES -> SoftReference::new;
            case WEAK_REFERENCES -> WeakReference::new;
        };
    }

    /**
     * Gets the value associated with the specified key.
     *
     * @param key the key whose associated value is to be retrieved
     * @return the value to which the specified key is mapped
     */
    public V get(K key) {
        Objects.requireNonNull(key);
        if (keyComparison == KeyComparison.EQUALITY) {
            return get(key, key);
        }

        try {
            return get(key, new IdentityKey(key));
        } finally {
            // Keep the key alive through lookup and publication of the entry.
            Reference.reachabilityFence(key);
        }
    }

    private V get(K key, Object mapKey) {
        Entry<V> entry = items.get(mapKey);
        V value = entry == null ? null : entry.value.get();
        if (value != null) {
            return value;
        }

        Computation<V> result = new Computation<>();
        items.compute(mapKey, (k, current) -> {
            V cached = current == null ? null : current.value.get();
            if (cached != null) {
                result.value = cached;
                return current;
            }

            V computed = Objects.requireNonNull(compute.apply(key));
            result.value = computed;
            result.replaced = current;
            // ConcurrentHashMap retains the original map key when its value changes.
            Object storedKey = current == null ? k : current.key;
            return new Entry<>(storedKey, newReference.apply(computed), weakItems, key, computed);
        });

        if (result.replaced != null) {
            result.replaced.cleanup.cancel();
        }
        return Objects.requireNonNull(result.value);
    }

    /**
     * Clears all entries in the cache.
     * <p>
     * This method empties the cache by clearing all items stored within it.
     * After calling this method, the cache will be empty.
     */
    public void clear() {
        if (keyComparison == KeyComparison.EQUALITY) {
            items.clear();
        } else {
            items.keySet().forEach(key -> {
                Entry<V> removed = items.remove(key);
                if (removed != null) {
                    removed.cleanup.cancel();
                }
            });
        }
    }

    @Override
    public String toString() {
        return String.format("Cache backed by %s [%d entries]", items.getClass().getSimpleName(), items.size());
    }

    /**
     * Determines how the cache compares and retains keys.
     */
    public enum KeyComparison {
        /** Compare keys by {@link Object#equals(Object)} and retain them strongly while cached. */
        EQUALITY,

        /** Compare keys by object identity and retain them weakly, so collection of the key or value evicts the entry. */
        IDENTITY
    }

    private static final class IdentityKey extends WeakReference<Object> {
        private final int hash;

        private IdentityKey(Object key) {
            super(key);
            hash = System.identityHashCode(key);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (this == obj) {
                return true;
            }
            Object key = super.get();
            return key != null && obj instanceof IdentityKey other && other.refersTo(key);
        }
    }

    private static final class Computation<V> {
        private @Nullable V value;
        private @Nullable Entry<V> replaced;
    }

    private static final class Entry<V> {
        private final Object key;
        private final Reference<V> value;
        private final Cleanup<V> cleanup;

        private Entry(Object key, Reference<V> value, WeakReference<Map<Object, Entry<V>>> items,
                      Object originalKey, V originalValue) {
            this.key = key;
            this.value = value;
            this.cleanup = new Cleanup<>(items, this);
            cleanup.register(originalKey, originalValue, key instanceof IdentityKey);
        }
    }

    private static final class Cleanup<V> implements Runnable {
        private final WeakReference<Map<Object, Entry<V>>> items;
        private final WeakReference<Entry<V>> entry;
        private @Nullable Registrations registrations;

        private Cleanup(WeakReference<Map<Object, Entry<V>>> items, Entry<V> entry) {
            // The cleaner must not keep an abandoned cache or a removed entry alive.
            this.items = items;
            this.entry = new WeakReference<>(entry);
        }

        private synchronized void register(Object key, V value, boolean weakKey) {
            Cleaner.Cleanable valueCleanup = CLEANER.register(value, this);
            Cleaner.Cleanable keyCleanup = weakKey ? CLEANER.register(key, this) : null;
            registrations = new Registrations(valueCleanup, keyCleanup);
        }

        // Either cleanup or cancellation claims both registrations exactly once.
        private synchronized @Nullable Registrations takeRegistrations() {
            Registrations current = registrations;
            registrations = null;
            return current;
        }

        @Override
        public void run() {
            Registrations pending = takeRegistrations();
            if (pending != null) {
                try {
                    Map<Object, Entry<V>> map = items.get();
                    Entry<V> current = entry.get();
                    if (map != null && current != null) {
                        map.remove(current.key, current);
                    }
                } finally {
                    pending.clean();
                }
            }
        }

        private void cancel() {
            Registrations pending = takeRegistrations();
            if (pending != null) {
                pending.clean();
            }
        }
    }

    private record Registrations(Cleaner.Cleanable value, Cleaner.@Nullable Cleanable key) {
        private void clean() {
            value.clean();
            if (key != null) {
                key.clean();
            }
        }
    }

    /**
     * Enum representing the different types of reference to be used in the Cache class.
     */
    public enum ReferenceType {

        /**
         * Use {@link SoftReference}.
         */
        SOFT_REFERENCES,

        /**
         * Use {@link WeakReference}.
         */
        WEAK_REFERENCES
    }
}
