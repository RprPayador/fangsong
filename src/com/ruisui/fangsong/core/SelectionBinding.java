package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Maps objects delivered by the host selection callback onto the live objects
 * returned by the active page snapshot. Samsung may produce fresh Java wrapper
 * instances for the same native object (same public UUID/runtime handle), so
 * identity alone is not sufficient; stable public keys resolve the alias while
 * keeping strict duplicate/missing detection.
 */
public final class SelectionBinding {
    public interface KeyOf {
        PageTracker.ObjectKey keyOf(Object object);
    }

    public static final class Result {
        public final boolean allLive;
        public final ArrayList<Object> liveObjects;
        public final int distinctResolved;

        private Result(boolean allLive, ArrayList<Object> liveObjects, int distinctResolved) {
            this.allLive = allLive;
            this.liveObjects = liveObjects;
            this.distinctResolved = distinctResolved;
        }
    }

    private SelectionBinding() {}

    public static Result resolve(List<?> selected, List<?> live, KeyOf keyOf) {
        int selectedCount = selected == null ? 0 : selected.size();
        boolean allLive = true;
        ArrayList<Object> resolved = new ArrayList<Object>(selectedCount);
        IdentityHashMap<Object, Boolean> distinct = new IdentityHashMap<Object, Boolean>();
        if (selected == null || selected.isEmpty()) {
            return new Result(true, resolved, 0);
        }
        int liveCount = live == null ? 0 : live.size();
        ArrayList<PageTracker.ObjectKey> liveKeys = new ArrayList<PageTracker.ObjectKey>(liveCount);
        for (int j = 0; j < liveCount; j++) {
            liveKeys.add(safeKey(keyOf, live.get(j)));
        }
        for (int i = 0; i < selectedCount; i++) {
            Object wanted = selected.get(i);
            if (wanted == null) {
                allLive = false;
                resolved.add(null);
                continue;
            }
            PageTracker.ObjectKey wantedKey = safeKey(keyOf, wanted);
            Object matched = null;
            for (int j = 0; j < liveCount; j++) {
                Object candidate = live.get(j);
                if (candidate == null) continue;
                if (candidate == wanted
                        || (wantedKey.valid() && wantedKey.sameAs(liveKeys.get(j)))) {
                    matched = candidate;
                    break;
                }
            }
            if (matched == null) {
                allLive = false;
                resolved.add(null);
            } else {
                resolved.add(matched);
                if (distinct.put(matched, Boolean.TRUE) == null) {
                    // count incremented below via distinct.size()
                }
            }
        }
        return new Result(allLive, resolved, distinct.size());
    }

    private static PageTracker.ObjectKey safeKey(KeyOf keyOf, Object object) {
        if (keyOf == null || object == null) {
            return new PageTracker.ObjectKey(null, 0);
        }
        try {
            PageTracker.ObjectKey key = keyOf.keyOf(object);
            return key == null ? new PageTracker.ObjectKey(null, 0) : key;
        } catch (Throwable t) {
            return new PageTracker.ObjectKey(null, 0);
        }
    }
}
