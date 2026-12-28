package com.ruisui.fangsong.core;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/**
 * Coordinates one-shot daemon-thread prewarming of a heavy read-only resource
 * (such as GlyphRepository) with synchronous on-demand callers.
 *
 * <p>Uses an internal state lock independent of any caller lock so waiting for
 * an in-flight background load while holding an external lock cannot deadlock.
 * If background prewarm fails, the failure is recorded and cleared so a
 * subsequent on-demand call can retry cleanly.
 */
public final class GlyphPrewarmCoordinator<T> {
    public interface PrewarmListener<T> {
        void onPrewarmSuccess(T value, long elapsedMs);
        void onPrewarmFailure(Throwable error, long elapsedMs);
    }

    public interface LoadListener<T> {
        void onReusedPrewarmed(T value);
        void onWaitedForPrewarm(T value, long waitMs);
        void onPrewarmFailedRetrying(Throwable prewarmError);
        void onLoadedOnDemand(T value, long elapsedMs);
    }

    private final Object stateLock = new Object();
    private final String threadName;
    private boolean prewarmAttempted = false;
    private T ready;
    private FutureTask<T> inFlight;

    public GlyphPrewarmCoordinator() {
        this("FangSong-GlyphPrewarm");
    }

    public GlyphPrewarmCoordinator(String threadName) {
        this.threadName = threadName != null && threadName.length() > 0
                ? threadName : "FangSong-GlyphPrewarm";
    }

    /**
     * Starts a one-shot background daemon thread to prewarm the resource.
     * Returns true if a background prewarm thread was scheduled, false if
     * prewarm was already started or the resource is already ready.
     */
    public boolean startPrewarmOnce(final Callable<T> loader, final PrewarmListener<T> listener) {
        if (loader == null) throw new IllegalArgumentException("null loader");
        final FutureTask<T> task;
        synchronized (stateLock) {
            if (ready != null || prewarmAttempted) {
                return false;
            }
            prewarmAttempted = true;
            task = new FutureTask<T>(new Callable<T>() {
                @Override public T call() throws Exception {
                    T value = loader.call();
                    if (value == null) {
                        throw new IllegalStateException("prewarm loader returned null");
                    }
                    return value;
                }
            });
            inFlight = task;
        }
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                long t0 = System.currentTimeMillis();
                try {
                    task.run();
                    T value = task.get();
                    synchronized (stateLock) {
                        if (ready == null) ready = value;
                        if (inFlight == task) inFlight = null;
                    }
                    if (listener != null) {
                        try {
                            listener.onPrewarmSuccess(value, System.currentTimeMillis() - t0);
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable t) {
                    Throwable cause = (t instanceof ExecutionException && t.getCause() != null)
                            ? t.getCause() : t;
                    synchronized (stateLock) {
                        if (inFlight == task) inFlight = null;
                    }
                    if (listener != null) {
                        try {
                            listener.onPrewarmFailure(cause, System.currentTimeMillis() - t0);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }, threadName);
        worker.setDaemon(true);
        try {
            worker.start();
            return true;
        } catch (Throwable t) {
            synchronized (stateLock) {
                if (inFlight == task) inFlight = null;
            }
            if (listener != null) {
                try {
                    listener.onPrewarmFailure(t, 0L);
                } catch (Throwable ignored) {}
            }
            return false;
        }
    }

    /**
     * Returns the ready resource, waiting for an in-flight prewarm task if one
     * is currently running, or loading synchronously on demand if prewarm was
     * not started or failed.
     */
    public T getOrLoad(Callable<T> onDemandLoader, LoadListener<T> listener) throws Exception {
        if (onDemandLoader == null) throw new IllegalArgumentException("null onDemandLoader");
        FutureTask<T> pending;
        synchronized (stateLock) {
            if (ready != null) {
                if (listener != null) listener.onReusedPrewarmed(ready);
                return ready;
            }
            pending = inFlight;
        }
        if (pending != null) {
            long waitStart = System.currentTimeMillis();
            try {
                T value = pending.get();
                synchronized (stateLock) {
                    if (ready == null) ready = value;
                    if (inFlight == pending) inFlight = null;
                    value = ready;
                }
                if (listener != null) {
                    listener.onWaitedForPrewarm(value, System.currentTimeMillis() - waitStart);
                }
                return value;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted waiting for glyph prewarm", ie);
            } catch (ExecutionException ee) {
                Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
                synchronized (stateLock) {
                    if (inFlight == pending) inFlight = null;
                }
                if (listener != null) listener.onPrewarmFailedRetrying(cause);
            }
        }
        long t0 = System.currentTimeMillis();
        T loaded = onDemandLoader.call();
        if (loaded == null) {
            throw new IllegalStateException("on-demand loader returned null");
        }
        synchronized (stateLock) {
            if (ready == null) ready = loaded;
            loaded = ready;
        }
        if (listener != null) {
            listener.onLoadedOnDemand(loaded, System.currentTimeMillis() - t0);
        }
        return loaded;
    }

    public T peekReady() {
        synchronized (stateLock) {
            return ready;
        }
    }

    public boolean isInFlight() {
        synchronized (stateLock) {
            return inFlight != null;
        }
    }
}
