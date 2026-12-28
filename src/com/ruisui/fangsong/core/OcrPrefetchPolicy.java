package com.ruisui.fangsong.core;

import java.util.List;

/**
 * Pure-Java state machine for debounced, generation-gated, signature-deduplicated
 * OCR prefetching. Zero Android dependencies, Java 8 compatible, thread-safe.
 *
 * Lifecycle:
 * 1. Auto-conversion strokes call {@link #scheduleDebounce()} on every stroke
 *    arrival, advancing the monotonic generation and resetting the debounce
 *    window without erasing {@code completedSignature}.
 * 2. When the debounce timer expires, the main thread extracts a lightweight
 *    immutable stroke-point snapshot, builds a {@link Signature}, and calls
 *    {@link #shouldDispatchDebounced(long, Signature)}. Duplicate signatures
 *    that already completed are skipped.
 * 3. Area selection calls {@link #tryBeginImmediate(Signature)} to immediately
 *    start a background render during the selection settle window, skipping
 *    duplicate in-flight or completed signatures.
 * 4. Background rendering checks {@link #isGenerationCurrent(long)} before
 *    rasterization and {@link #markCommittedIfCurrent(long, Signature)} after
 *    rasterization; stale generations are discarded without poisoning cache or
 *    signature state.
 * 5. Cancellation, conversion start, erasure, or undo calls {@link #invalidate()},
 *    advancing the generation and clearing all pending/completed signatures.
 */
public final class OcrPrefetchPolicy {
    public static final long DEFAULT_DEBOUNCE_MS = 450L;
    public static final int SELECTION_BASELINE = -1;

    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    /** Immutable digest of the pending stroke snapshot. */
    public static final class Signature {
        public final int baseline;
        public final int strokeCount;
        public final long pointsDigest;

        public Signature(int baseline, int strokeCount, long pointsDigest) {
            this.baseline = baseline;
            this.strokeCount = strokeCount;
            this.pointsDigest = pointsDigest;
        }

        /**
         * Computes a deterministic signature from the baseline and valid strokes
         * (matching {@link OcrPrefetchPlanner#plan} which requires {@code size >= 2}).
         */
        public static Signature of(int baseline, List<List<Geom.Point>> strokes) {
            int validCount = 0;
            long h = mixInt(FNV_OFFSET_BASIS, baseline);
            if (strokes != null) {
                for (int i = 0; i < strokes.size(); i++) {
                    List<Geom.Point> stroke = strokes.get(i);
                    if (stroke == null || stroke.size() < 2) continue;
                    validCount++;
                    h = mixInt(h, stroke.size());
                    for (int j = 0; j < stroke.size(); j++) {
                        Geom.Point p = stroke.get(j);
                        if (p == null) {
                            h = mixInt(h, 0x7fc00000);
                            continue;
                        }
                        h = mixInt(h, Float.floatToIntBits(p.x));
                        h = mixInt(h, Float.floatToIntBits(p.y));
                    }
                }
            }
            h = mixInt(h, validCount);
            return new Signature(baseline, validCount, h);
        }

        private static long mixInt(long hash, int value) {
            hash ^= (value & 0xffL);
            hash *= FNV_PRIME;
            hash ^= ((value >>> 8) & 0xffL);
            hash *= FNV_PRIME;
            hash ^= ((value >>> 16) & 0xffL);
            hash *= FNV_PRIME;
            hash ^= ((value >>> 24) & 0xffL);
            hash *= FNV_PRIME;
            return hash;
        }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Signature)) return false;
            Signature other = (Signature) o;
            return baseline == other.baseline
                    && strokeCount == other.strokeCount
                    && pointsDigest == other.pointsDigest;
        }

        @Override public int hashCode() {
            int result = baseline;
            result = 31 * result + strokeCount;
            result = 31 * result + (int) (pointsDigest ^ (pointsDigest >>> 32));
            return result;
        }

        @Override public String toString() {
            return "Signature{baseline=" + baseline + ", strokes=" + strokeCount
                    + ", digest=" + Long.toHexString(pointsDigest) + "}";
        }
    }

    private long generation = 0L;
    private boolean scheduled = false;
    private Signature inFlightSignature = null;
    private Signature completedSignature = null;

    public synchronized long currentGeneration() {
        return generation;
    }

    public synchronized boolean isScheduled() {
        return scheduled;
    }

    public synchronized Signature lastCompletedSignature() {
        return completedSignature;
    }

    /**
     * Records a new stroke event and advances the generation so any older
     * debounce timer or in-flight background render is superseded.
     * Preserves {@code completedSignature} so redundant callbacks with
     * unchanged strokes are skipped when the debounce timer fires.
     */
    public synchronized long scheduleDebounce() {
        generation++;
        scheduled = true;
        inFlightSignature = null;
        return generation;
    }

    /**
     * Called when the debounce timer fires for {@code expectedGeneration}.
     * Returns {@code true} only when the generation is still current, the
     * snapshot has valid strokes, and the signature has not already completed.
     */
    public synchronized boolean shouldDispatchDebounced(long expectedGeneration, Signature signature) {
        if (expectedGeneration <= 0L || expectedGeneration != generation || !scheduled) {
            return false;
        }
        scheduled = false;
        if (signature == null || signature.strokeCount <= 0) {
            inFlightSignature = null;
            return false;
        }
        if (signature.equals(completedSignature)) {
            inFlightSignature = null;
            return false;
        }
        inFlightSignature = signature;
        return true;
    }

    /**
     * Immediately reserves a new generation for area-selection prefetching.
     * Returns the new generation (> 0) to dispatch, or {@code -1L} if the
     * snapshot is empty or already in-flight/completed with the same signature.
     */
    public synchronized long tryBeginImmediate(Signature signature) {
        if (signature == null || signature.strokeCount <= 0) return -1L;
        if (signature.equals(completedSignature) || signature.equals(inFlightSignature)) {
            return -1L;
        }
        generation++;
        scheduled = false;
        inFlightSignature = signature;
        return generation;
    }

    /** Returns {@code true} if {@code expectedGeneration} is still the latest active generation. */
    public synchronized boolean isGenerationCurrent(long expectedGeneration) {
        return expectedGeneration > 0L && expectedGeneration == generation;
    }

    /**
     * Atomically verifies that {@code expectedGeneration} is still current
     * after background rasterization finishes, and records {@code signature}
     * as completed. Returns {@code false} if stale (caller must discard).
     */
    public synchronized boolean markCommittedIfCurrent(long expectedGeneration, Signature signature) {
        if (expectedGeneration <= 0L || expectedGeneration != generation) {
            return false;
        }
        completedSignature = signature;
        inFlightSignature = null;
        return true;
    }

    /** Clears the in-flight marker when a background render produced no images or failed. */
    public synchronized void onRenderAborted(long expectedGeneration) {
        if (expectedGeneration > 0L && expectedGeneration == generation) {
            inFlightSignature = null;
        }
    }

    /**
     * Invalidates all pending timers, in-flight renders, and cached signatures
     * (used on cancellation, conversion start, page change, erasure, or undo).
     */
    public synchronized long invalidate() {
        generation++;
        scheduled = false;
        inFlightSignature = null;
        completedSignature = null;
        return generation;
    }
}
