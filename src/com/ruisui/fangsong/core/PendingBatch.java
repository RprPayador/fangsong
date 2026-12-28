package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Confirmed-but-not-yet-converted stroke batch for one visual page group.
 *
 * "Confirmed" means the objects arrived through a real user-add event
 * (ObjectEventListener COMMIT/SUBMIT or a public append), so converting them
 * cannot touch historical ink. A passive getObjectList on some other page must
 * not destroy this batch: the user is still writing here. At debounce time the
 * batch is resolved against the live page snapshot and only strokes that still
 * exist are converted, so erased strokes never come back and never shift the
 * conversion range.
 *
 * Pure Java: the caller supplies the public identity resolver.
 */
public final class PendingBatch {
    public static final int MAX_PENDING = 512;

    /** Resolves the public identity (UUID / runtime handle) of a page object. */
    public interface KeyOf {
        PageTracker.ObjectKey keyOf(Object object);
    }

    public static final class Resolved {
        public final ArrayList<Object> strokes;
        public final int dropped;
        public final boolean identityUnusable;

        Resolved(ArrayList<Object> strokes, int dropped, boolean identityUnusable) {
            this.strokes = strokes;
            this.dropped = dropped;
            this.identityUnusable = identityUnusable;
        }
    }

    private long groupId;
    private final ArrayList<PageTracker.ObjectKey> keys = new ArrayList<PageTracker.ObjectKey>();
    private final ArrayList<Object> objects = new ArrayList<Object>();
    private boolean preservedAcrossPassiveRead;
    private String lastPassiveReason = "";

    public boolean isEmpty() {
        return objects.isEmpty();
    }

    public int size() {
        return objects.size();
    }

    public long groupId() {
        return groupId;
    }

    public boolean preservedAcrossPassiveRead() {
        return preservedAcrossPassiveRead;
    }

    public String lastPassiveReason() {
        return lastPassiveReason;
    }

    public void clear() {
        keys.clear();
        objects.clear();
        groupId = 0L;
        preservedAcrossPassiveRead = false;
        lastPassiveReason = "";
    }

    /** Adds confirmed user strokes; a group change starts a new batch. */
    public void add(long groupId, List<?> added, KeyOf keyOf) {
        if (added == null || added.isEmpty()) return;
        if (this.groupId != 0L && this.groupId != groupId) clear();
        this.groupId = groupId;
        for (Object o : added) {
            if (o == null) continue;
            PageTracker.ObjectKey key = safeKey(keyOf, o);
            boolean duplicate = false;
            for (int i = 0; i < objects.size(); i++) {
                if (objects.get(i) == o || (key.valid() && keys.get(i).sameAs(key))) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) continue;
            if (objects.size() >= MAX_PENDING) break;
            objects.add(o);
            keys.add(key);
        }
    }

    /** Drops erased/removed objects from the batch. */
    public void remove(List<?> removed, KeyOf keyOf) {
        if (removed == null || removed.isEmpty() || objects.isEmpty()) return;
        for (Object rem : removed) {
            if (rem == null) continue;
            PageTracker.ObjectKey rKey = safeKey(keyOf, rem);
            for (int i = objects.size() - 1; i >= 0; i--) {
                if (objects.get(i) == rem || (rKey.valid() && keys.get(i).sameAs(rKey))) {
                    objects.remove(i);
                    keys.remove(i);
                }
            }
        }
        if (objects.isEmpty()) groupId = 0L;
    }

    /**
     * Keeps only strokes that still exist in the live page snapshot, in the
     * order they were written, and refreshes the references to live instances.
     * If nothing in the live snapshot has a usable identity the batch is
     * dropped instead of converted on trust.
     */
    public Resolved resolveAgainst(List<?> live, KeyOf keyOf) {
        ArrayList<Object> out = new ArrayList<Object>();
        if (live == null || live.isEmpty()) {
            int had = objects.size();
            clear();
            return new Resolved(out, had, false);
        }
        ArrayList<PageTracker.ObjectKey> liveKeys =
                new ArrayList<PageTracker.ObjectKey>(live.size());
        boolean anyValidLiveKey = false;
        for (Object o : live) {
            PageTracker.ObjectKey k = safeKey(keyOf, o);
            liveKeys.add(k);
            if (k.valid()) anyValidLiveKey = true;
        }
        ArrayList<PageTracker.ObjectKey> keptKeys = new ArrayList<PageTracker.ObjectKey>();
        int dropped = 0;
        boolean identityUnusable = false;
        for (int i = 0; i < objects.size(); i++) {
            Object p = objects.get(i);
            PageTracker.ObjectKey pk = keys.get(i);
            Object matched = null;
            for (int j = 0; j < live.size(); j++) {
                Object candidate = live.get(j);
                if (candidate == p || (pk.valid() && pk.sameAs(liveKeys.get(j)))) {
                    matched = candidate;
                    break;
                }
            }
            if (matched != null) {
                out.add(matched);
                keptKeys.add(pk);
            } else if (!anyValidLiveKey) {
                // The live snapshot exposes no usable identity at all, so no
                // batch stroke can be proven to still exist. Drop instead of
                // converting on trust.
                identityUnusable = true;
                dropped = objects.size();
                out.clear();
                keptKeys.clear();
                break;
            } else {
                dropped++;
            }
        }
        objects.clear();
        keys.clear();
        if (out.isEmpty()) {
            groupId = 0L;
            return new Resolved(out, dropped, identityUnusable);
        }
        objects.addAll(out);
        keys.addAll(keptKeys);
        return new Resolved(out, dropped, identityUnusable);
    }

    /** Records that this batch survived a passive read of another page. */
    public void markPassivePreserved(String reason) {
        preservedAcrossPassiveRead = true;
        lastPassiveReason = reason == null ? "" : reason;
    }

    private static PageTracker.ObjectKey safeKey(KeyOf keyOf, Object o) {
        if (keyOf == null) return new PageTracker.ObjectKey(null, 0);
        try {
            PageTracker.ObjectKey k = keyOf.keyOf(o);
            return k == null ? new PageTracker.ObjectKey(null, 0) : k;
        } catch (Throwable t) {
            return new PageTracker.ObjectKey(null, 0);
        }
    }
}
