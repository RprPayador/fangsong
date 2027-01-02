package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Keeps the module's in-memory undo depth consistent with Samsung's own
 * history. A native undo/remove that removed every object this module added
 * means the module's transaction is already undone, so the entry must be
 * dropped exactly once; a redo or an unrelated history event must not.
 *
 * Also provides {@link TransactionTracker}, an O(1)-per-event incremental
 * tracker keyed by object reference, UUID, runtime handle, and lightweight
 * endpoint fingerprints so multi-hundred-stroke native undo replays
 * never trigger O(N*M) geometry allocations on the main UI thread.
 */
public final class UndoReconcile {
    public enum Action { DROP, KEEP, CLEAR }

    public static final float ENDPOINT_TOLERANCE = 2f;

    private UndoReconcile() {}

    /**
     * @param historyType          SpenWNote history event type
     * @param entryGroupId         visual page group of the top undo entry
     * @param currentGroupId       visual page group currently active
     * @param anyAddedStillPresent any object this module added is still on the page
     * @param anyOriginalPresent   any original stroke snapshot is already back on the page
     */
    public static Action decide(int historyType, long entryGroupId, long currentGroupId,
            boolean anyAddedStillPresent, boolean anyOriginalPresent) {
        if (entryGroupId == 0 || entryGroupId != currentGroupId) return Action.CLEAR;
        boolean undoLike = historyType == PageTracker.HISTORY_UNDO
                || historyType == PageTracker.HISTORY_REMOVE;
        if (!undoLike) return Action.KEEP;
        if (anyAddedStillPresent) return Action.KEEP;
        // Only drop when the page really shows the restored originals; otherwise
        // keep the entry and let the conservative path preserve the ink.
        return anyOriginalPresent ? Action.DROP : Action.KEEP;
    }

    /** Lightweight primitive endpoint fingerprint (zero point-list allocation). */
    public static final class StrokeFingerprint {
        public final int pointCount;
        public final float startX;
        public final float startY;
        public final float endX;
        public final float endY;

        public StrokeFingerprint(int pointCount, float startX, float startY,
                float endX, float endY) {
            this.pointCount = pointCount;
            this.startX = startX;
            this.startY = startY;
            this.endX = endX;
            this.endY = endY;
        }

        public boolean matches(int count, float x0, float y0, float x1, float y1, float tol) {
            return count == pointCount && count >= 2
                    && Math.abs(x0 - startX) <= tol
                    && Math.abs(y0 - startY) <= tol
                    && Math.abs(x1 - endX) <= tol
                    && Math.abs(y1 - endY) <= tol;
        }
    }

    public interface KeyResolver<T> {
        PageTracker.ObjectKey keyOf(T obj);
    }

    /**
     * Optional last-resort endpoint probe used only when a restored stroke lacks
     * a matching UUID/runtimeHandle. Fills {@code out5 = {count, x0, y0, xLast, yLast}}.
     */
    public interface EndpointProbe<T> {
        boolean fillEndpoints(T obj, float[] out5);
    }

    /**
     * O(1)-per-event tracker for one committed replacement transaction.
     * Tracks removed/re-added module strokes by identity/UUID/handle and detects
     * restored originals by UUID/handle first with a point-count bucketed
     * endpoint fingerprint fallback on newly added history strokes only.
     */
    public static final class TransactionTracker<T> {
        private final IdentityHashMap<T, Integer> addedRefToIdx =
                new IdentityHashMap<T, Integer>();
        private final HashMap<String, Integer> addedIdToIdx =
                new HashMap<String, Integer>();
        private final HashMap<Integer, Integer> addedHandleToIdx =
                new HashMap<Integer, Integer>();
        private final boolean[] addedRemoved;
        private int remainingAdded;

        private final HashSet<String> originalIds = new HashSet<String>();
        private final HashSet<Integer> originalHandles = new HashSet<Integer>();
        private final HashMap<Integer, ArrayList<StrokeFingerprint>> originalsByPointCount =
                new HashMap<Integer, ArrayList<StrokeFingerprint>>();
        private boolean originalObserved = false;

        public TransactionTracker(List<? extends T> addedObjects,
                List<PageTracker.ObjectKey> originalKeys,
                List<StrokeFingerprint> originalFingerprints,
                KeyResolver<T> keyOf) {
            int addedCount = addedObjects == null ? 0 : addedObjects.size();
            this.addedRemoved = new boolean[addedCount];
            this.remainingAdded = addedCount;
            if (addedObjects != null) {
                for (int i = 0; i < addedCount; i++) {
                    T obj = addedObjects.get(i);
                    if (obj == null) {
                        addedRemoved[i] = true;
                        remainingAdded--;
                        continue;
                    }
                    Integer idx = Integer.valueOf(i);
                    addedRefToIdx.put(obj, idx);
                    if (keyOf != null) {
                        PageTracker.ObjectKey k = keyOf.keyOf(obj);
                        if (k != null) {
                            if (k.id != null && !k.id.isEmpty()) addedIdToIdx.put(k.id, idx);
                            if (k.runtimeHandle != 0) {
                                addedHandleToIdx.put(Integer.valueOf(k.runtimeHandle), idx);
                            }
                        }
                    }
                }
            }
            if (originalKeys != null) {
                for (int i = 0; i < originalKeys.size(); i++) {
                    PageTracker.ObjectKey k = originalKeys.get(i);
                    if (k == null) continue;
                    if (k.id != null && !k.id.isEmpty()) originalIds.add(k.id);
                    if (k.runtimeHandle != 0) originalHandles.add(Integer.valueOf(k.runtimeHandle));
                }
            }
            if (originalFingerprints != null) {
                for (int i = 0; i < originalFingerprints.size(); i++) {
                    StrokeFingerprint fp = originalFingerprints.get(i);
                    if (fp == null || fp.pointCount < 2) continue;
                    Integer key = Integer.valueOf(fp.pointCount);
                    ArrayList<StrokeFingerprint> bucket = originalsByPointCount.get(key);
                    if (bucket == null) {
                        bucket = new ArrayList<StrokeFingerprint>(4);
                        originalsByPointCount.put(key, bucket);
                    }
                    bucket.add(fp);
                }
            }
        }

        private int matchAddedIndex(T obj, KeyResolver<T> keyOf, PageTracker.ObjectKey[] keyOut) {
            if (obj == null) return -1;
            Integer byRef = addedRefToIdx.get(obj);
            if (byRef != null) return byRef.intValue();
            if (keyOf == null) return -1;
            PageTracker.ObjectKey k = keyOut != null && keyOut[0] != null
                    ? keyOut[0] : keyOf.keyOf(obj);
            if (keyOut != null) keyOut[0] = k;
            if (k == null) return -1;
            if (k.id != null && !k.id.isEmpty()) {
                Integer byId = addedIdToIdx.get(k.id);
                if (byId != null) return byId.intValue();
            }
            if (k.runtimeHandle != 0) {
                Integer byHandle = addedHandleToIdx.get(Integer.valueOf(k.runtimeHandle));
                if (byHandle != null) return byHandle.intValue();
            }
            return -1;
        }

        private boolean matchesOriginalByKey(PageTracker.ObjectKey k) {
            if (k == null) return false;
            if (k.id != null && !k.id.isEmpty() && originalIds.contains(k.id)) return true;
            return k.runtimeHandle != 0
                    && originalHandles.contains(Integer.valueOf(k.runtimeHandle));
        }

        private boolean matchesOriginalByEndpoint(T obj, EndpointProbe<T> probe, float[] buf5) {
            if (probe == null || originalsByPointCount.isEmpty()) return false;
            if (!probe.fillEndpoints(obj, buf5)) return false;
            int count = (int) buf5[0];
            ArrayList<StrokeFingerprint> bucket = originalsByPointCount.get(Integer.valueOf(count));
            if (bucket == null) return false;
            for (int i = 0; i < bucket.size(); i++) {
                if (bucket.get(i).matches(count, buf5[1], buf5[2], buf5[3], buf5[4],
                        ENDPOINT_TOLERANCE)) {
                    return true;
                }
            }
            return false;
        }

        /** O(K) incremental update for objects removed by a history event. */
        public void onHistoryRemoved(List<? extends T> removed, KeyResolver<T> keyOf) {
            if (removed == null || removed.isEmpty()) return;
            PageTracker.ObjectKey[] cached = new PageTracker.ObjectKey[1];
            for (int i = 0; i < removed.size(); i++) {
                T obj = removed.get(i);
                if (obj == null) continue;
                cached[0] = null;
                int idx = matchAddedIndex(obj, keyOf, cached);
                if (idx >= 0 && !addedRemoved[idx]) {
                    addedRemoved[idx] = true;
                    remainingAdded--;
                }
            }
        }

        /** O(K) incremental update for objects added/restored by a history event. */
        public void onHistoryAdded(List<? extends T> added, KeyResolver<T> keyOf,
                EndpointProbe<T> endpointProbe) {
            if (added == null || added.isEmpty()) return;
            PageTracker.ObjectKey[] cached = new PageTracker.ObjectKey[1];
            float[] buf5 = null;
            for (int i = 0; i < added.size(); i++) {
                T obj = added.get(i);
                if (obj == null) continue;
                cached[0] = null;
                int addedIdx = matchAddedIndex(obj, keyOf, cached);
                if (addedIdx >= 0) {
                    if (addedRemoved[addedIdx]) {
                        addedRemoved[addedIdx] = false;
                        remainingAdded++;
                    }
                    continue;
                }
                if (originalObserved) continue;
                PageTracker.ObjectKey k = cached[0];
                if (k == null && keyOf != null) k = keyOf.keyOf(obj);
                if (matchesOriginalByKey(k)) {
                    originalObserved = true;
                    continue;
                }
                if (endpointProbe != null && !originalsByPointCount.isEmpty()) {
                    if (buf5 == null) buf5 = new float[5];
                    if (matchesOriginalByEndpoint(obj, endpointProbe, buf5)) {
                        originalObserved = true;
                    }
                }
            }
        }

        /**
         * Single O(N) post-burst reconciliation against the live page snapshot.
         * Resolves by reference/UUID/handle first (zero geometry reads); falls
         * back to lightweight endpoint probes only if no added object remains
         * and no original matched by key.
         */
        public void reconcileWithSnapshot(List<? extends T> currentObjects,
                KeyResolver<T> keyOf, EndpointProbe<T> endpointProbe) {
            for (int i = 0; i < addedRemoved.length; i++) addedRemoved[i] = true;
            remainingAdded = 0;
            if (currentObjects == null || currentObjects.isEmpty()) return;
            PageTracker.ObjectKey[] cached = new PageTracker.ObjectKey[1];
            for (int i = 0; i < currentObjects.size(); i++) {
                T obj = currentObjects.get(i);
                if (obj == null) continue;
                cached[0] = null;
                int addedIdx = matchAddedIndex(obj, keyOf, cached);
                if (addedIdx >= 0) {
                    if (addedRemoved[addedIdx]) {
                        addedRemoved[addedIdx] = false;
                        remainingAdded++;
                    }
                    continue;
                }
                if (!originalObserved) {
                    PageTracker.ObjectKey k = cached[0];
                    if (k == null && keyOf != null) k = keyOf.keyOf(obj);
                    if (matchesOriginalByKey(k)) {
                        originalObserved = true;
                    }
                }
            }
            if (remainingAdded == 0 && !originalObserved
                    && endpointProbe != null && !originalsByPointCount.isEmpty()) {
                float[] buf5 = new float[5];
                for (int i = 0; i < currentObjects.size(); i++) {
                    T obj = currentObjects.get(i);
                    if (obj == null) continue;
                    if (matchesOriginalByEndpoint(obj, endpointProbe, buf5)) {
                        originalObserved = true;
                        break;
                    }
                }
            }
        }

        public boolean anyAddedStillPresent() {
            return remainingAdded > 0;
        }

        public boolean anyOriginalPresent() {
            return originalObserved;
        }

        public int remainingAddedCount() {
            return remainingAdded;
        }
    }
}
