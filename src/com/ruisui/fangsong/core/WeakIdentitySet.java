package com.ruisui.fangsong.core;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Identity-matched ({@code ==}) set backed by {@link WeakReference} and a
 * {@link ReferenceQueue}. Designed for host objects such as Samsung Notes'
 * {@code SpenWNote} that may not override {@code equals}/{@code hashCode} or
 * may throw once closed.
 *
 * <p>Never invokes {@code equals()} or {@code hashCode()} on stored elements.
 * Callers synchronize externally if shared across threads.
 */
public final class WeakIdentitySet<T> {
    private static final class Entry<T> extends WeakReference<T> {
        Entry(T referent, ReferenceQueue<T> queue) {
            super(referent, queue);
        }
    }

    private final ReferenceQueue<T> queue = new ReferenceQueue<T>();
    private final ArrayList<Entry<T>> entries = new ArrayList<Entry<T>>();
    private final int maxSize;

    /** Unbounded weak identity set. */
    public WeakIdentitySet() {
        this(0);
    }

    /**
     * @param maxSize maximum number of live entries retained; {@code <= 0} means unbounded
     */
    public WeakIdentitySet(int maxSize) {
        this.maxSize = maxSize;
    }

    /** Drains the reference queue and drops any cleared weak entries. */
    public void expungeStaleEntries() {
        boolean queuedCleared = false;
        Reference<? extends T> ref;
        while ((ref = queue.poll()) != null) {
            queuedCleared = true;
            for (int i = entries.size() - 1; i >= 0; i--) {
                if (entries.get(i) == ref) {
                    entries.remove(i);
                    break;
                }
            }
        }
        if (!queuedCleared && entries.isEmpty()) return;
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).get() == null) {
                entries.remove(i);
            }
        }
    }

    public boolean contains(T item) {
        expungeStaleEntries();
        if (item == null) return false;
        for (int i = entries.size() - 1; i >= 0; i--) {
            T existing = entries.get(i).get();
            if (existing == null) {
                entries.remove(i);
            } else if (existing == item) {
                return true;
            }
        }
        return false;
    }

    public boolean add(T item) {
        expungeStaleEntries();
        if (item == null) return false;
        for (int i = entries.size() - 1; i >= 0; i--) {
            T existing = entries.get(i).get();
            if (existing == null) {
                entries.remove(i);
            } else if (existing == item) {
                return false;
            }
        }
        if (maxSize > 0 && entries.size() >= maxSize) {
            return false;
        }
        entries.add(new Entry<T>(item, queue));
        return true;
    }

    public boolean remove(T item) {
        expungeStaleEntries();
        if (item == null) return false;
        for (int i = entries.size() - 1; i >= 0; i--) {
            T existing = entries.get(i).get();
            if (existing == null) {
                entries.remove(i);
            } else if (existing == item) {
                entries.remove(i);
                return true;
            }
        }
        return false;
    }

    public int size() {
        expungeStaleEntries();
        return entries.size();
    }

    public void clear() {
        entries.clear();
        while (queue.poll() != null) {
            // drain
        }
    }
}
