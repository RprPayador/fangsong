package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Append-first, remove-later page transaction with best-effort rollback.
 * Implementations of PageOps are expected to use only public page methods.
 */
public final class Replacement {
    private Replacement() {}

    public interface PageOps<T> {
        boolean append(T obj) throws Exception;
        boolean remove(T obj) throws Exception;
    }

    public interface Observer<T> {
        void beforeRemove(List<T> originals, List<T> additions) throws Exception;
        void onCommitted(List<T> originals, List<T> additions);
        void onRolledBack(List<T> originals, List<T> additions, boolean complete);
    }

    public static final class Result<T> {
        public final boolean ok;
        public final boolean rollbackComplete;
        public final String error;
        public final List<T> added;
        public final List<T> removed;

        Result(boolean ok, boolean rollbackComplete, String error,
                List<T> added, List<T> removed) {
            this.ok = ok;
            this.rollbackComplete = rollbackComplete;
            this.error = error;
            this.added = added;
            this.removed = removed;
        }
    }

    public static <T> Result<T> replace(List<T> originals, List<T> additions,
            PageOps<T> page, Observer<T> observer) {
        if (originals == null || originals.isEmpty() || additions == null
                || additions.isEmpty() || page == null) {
            return fail("invalid transaction arguments", true);
        }
        final ArrayList<T> orig = new ArrayList<T>(originals);
        final ArrayList<T> add = new ArrayList<T>(additions);
        for (T o : orig) if (o == null) return fail("null original object", true);
        for (T o : add) if (o == null) return fail("null replacement object", true);

        if (observer != null) {
            try {
                observer.beforeRemove(orig, add);
            } catch (Throwable t) {
                return fail("observer beforeRemove failed: " + describe(t), true);
            }
        }

        final ArrayList<T> appended = new ArrayList<T>(add.size());
        for (T o : add) {
            try {
                if (!page.append(o)) throw new IllegalStateException("append returned false");
                appended.add(o);
            } catch (Throwable t) {
                int cleanupFailures = 0;
                for (int i = appended.size() - 1; i >= 0; i--) {
                    try {
                        if (!page.remove(appended.get(i))) cleanupFailures++;
                    } catch (Throwable ignored) {
                        cleanupFailures++;
                    }
                }
                boolean complete = cleanupFailures == 0;
                notifyRolledBack(observer, orig, add, complete);
                return fail("append failed: " + describe(t)
                        + "; cleanupFailures=" + cleanupFailures, complete);
            }
        }

        final ArrayList<T> removed = new ArrayList<T>(orig.size());
        for (T o : orig) {
            try {
                if (!page.remove(o)) throw new IllegalStateException("remove returned false");
                removed.add(o);
            } catch (Throwable t) {
                int cleanupFailures = 0;
                int restoreFailures = 0;
                for (int i = appended.size() - 1; i >= 0; i--) {
                    try {
                        if (!page.remove(appended.get(i))) cleanupFailures++;
                    } catch (Throwable ignored) {
                        cleanupFailures++;
                    }
                }
                for (T old : removed) {
                    try {
                        if (!page.append(old)) restoreFailures++;
                    } catch (Throwable ignored) {
                        restoreFailures++;
                    }
                }
                boolean complete = cleanupFailures == 0 && restoreFailures == 0;
                notifyRolledBack(observer, orig, add, complete);
                return fail("remove failed: " + describe(t)
                        + "; cleanupFailures=" + cleanupFailures
                        + "; restoreFailures=" + restoreFailures, complete);
            }
        }

        if (observer != null) {
            try {
                observer.onCommitted(orig, add);
            } catch (Throwable ignored) {
                // The page change already succeeded; observer failure must not
                // trigger a second mutation of the page.
            }
        }
        return new Result<T>(true, true, "",
                Collections.unmodifiableList(new ArrayList<T>(appended)),
                Collections.unmodifiableList(new ArrayList<T>(removed)));
    }

    private static <T> void notifyRolledBack(Observer<T> observer, List<T> orig,
            List<T> add, boolean complete) {
        if (observer == null) return;
        try {
            observer.onRolledBack(orig, add, complete);
        } catch (Throwable ignored) {}
    }

    private static <T> Result<T> fail(String message, boolean complete) {
        return new Result<T>(false, complete, message,
                Collections.<T>emptyList(), Collections.<T>emptyList());
    }

    static String describe(Throwable t) {
        if (t == null) return "null";
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg == null ? "" : ": " + msg);
    }
}
