package com.ruisui.fangsong.core;

/**
 * Pure-Java lifecycle state machine for :ocr engine idle timeout unloading and
 * deferred memory reclamation. Coordinates request start/finish generations,
 * memory pressure flags, and service destruction without Android dependencies.
 */
public final class OcrIdlePolicy {
    /** Default idle unload delay (90s, within the 60s-120s target window). */
    public static final long DEFAULT_IDLE_UNLOAD_MS = 90_000L;

    public enum FinishAction {
        SCHEDULE_IDLE,
        RECLAIM_DEFERRED,
        RECLAIM_DESTROY
    }

    public static final class FinishDecision {
        public final FinishAction action;
        public final long generation;
        public final long idleDelayMs;

        FinishDecision(FinishAction action, long generation, long idleDelayMs) {
            this.action = action;
            this.generation = generation;
            this.idleDelayMs = idleDelayMs;
        }
    }

    private final long idleUnloadMs;
    private long generation = 0L;
    private boolean idleScheduled = false;
    private boolean pendingReclaim = false;
    private boolean destroyed = false;

    public OcrIdlePolicy() {
        this(DEFAULT_IDLE_UNLOAD_MS);
    }

    public OcrIdlePolicy(long idleUnloadMs) {
        if (idleUnloadMs <= 0L) {
            throw new IllegalArgumentException("idleUnloadMs must be positive");
        }
        this.idleUnloadMs = idleUnloadMs;
    }

    public long getIdleUnloadMs() {
        return idleUnloadMs;
    }

    /** Called when a warmup or recognize request acquires inFlight. */
    public synchronized long onRequestStart() {
        idleScheduled = false;
        generation++;
        return generation;
    }

    /** Called when an in-flight request finishes and releases inFlight. */
    public synchronized FinishDecision onRequestFinish() {
        if (destroyed) {
            idleScheduled = false;
            return new FinishDecision(FinishAction.RECLAIM_DESTROY, generation, 0L);
        }
        if (pendingReclaim) {
            idleScheduled = false;
            return new FinishDecision(FinishAction.RECLAIM_DEFERRED, generation, 0L);
        }
        idleScheduled = true;
        return new FinishDecision(FinishAction.SCHEDULE_IDLE, generation, idleUnloadMs);
    }

    /**
     * Records memory pressure (onTrimMemory / onLowMemory). Returns true if an
     * async reclaim task should be submitted.
     */
    public synchronized boolean onMemoryPressure() {
        pendingReclaim = true;
        idleScheduled = false;
        return !destroyed;
    }

    /** Consumes pendingReclaim when the background worker acquires inFlight. */
    public synchronized boolean consumePendingReclaim() {
        if (!pendingReclaim) return false;
        pendingReclaim = false;
        idleScheduled = false;
        return true;
    }

    public synchronized boolean isPendingReclaim() {
        return pendingReclaim;
    }

    /** True only if this idle callback still matches the latest request generation. */
    public synchronized boolean shouldExecuteIdleUnload(long expectedGeneration) {
        return !destroyed && idleScheduled && expectedGeneration == generation;
    }

    public synchronized void onIdleUnloadCompleted(long expectedGeneration) {
        if (expectedGeneration == generation) {
            idleScheduled = false;
        }
    }

    public synchronized void onDestroy() {
        destroyed = true;
        idleScheduled = false;
        pendingReclaim = true;
        generation++;
    }

    public synchronized boolean isDestroyed() {
        return destroyed;
    }

    public synchronized boolean isIdleScheduled() {
        return idleScheduled;
    }

    public synchronized long currentGeneration() {
        return generation;
    }
}
