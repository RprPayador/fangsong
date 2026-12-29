package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pure-Java bounded registry of historical toolbar entry view IDs owned by the
 * module.
 *
 * <p>Decouples bounded ID retention from weak-reference view pruning so
 * recently detached or garbage-collected toolbar entries remain recognizable
 * when Samsung Notes rebuilds {@code mChainViewIds} across multi-window,
 * split-screen, rotation, or writeback-rollback scenarios. Active view IDs are
 * never evicted when enforcing the capacity bound.
 */
public final class ToolbarIdRegistry {
    public static final int DEFAULT_LIMIT = 32;

    private final int limit;
    private final LinkedHashSet<Integer> ids = new LinkedHashSet<Integer>();

    public ToolbarIdRegistry() {
        this(DEFAULT_LIMIT);
    }

    public ToolbarIdRegistry(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        this.limit = limit;
    }

    public int limit() {
        return limit;
    }

    public synchronized int size() {
        return ids.size();
    }

    public synchronized boolean contains(int id) {
        return id > 0 && ids.contains(Integer.valueOf(id));
    }

    /**
     * Records a positive owned view ID, refreshing its recency order, and
     * evicts the oldest inactive IDs only when the registry exceeds
     * {@link #limit()}. Active IDs in {@code activeIds} and the newly recorded
     * {@code id} are never evicted.
     */
    public synchronized void record(int id, Set<Integer> activeIds) {
        if (id <= 0) return;
        Integer boxed = Integer.valueOf(id);
        ids.remove(boxed);
        ids.add(boxed);
        if (ids.size() <= limit) return;
        Iterator<Integer> it = ids.iterator();
        while (it.hasNext() && ids.size() > limit) {
            Integer candidate = it.next();
            if (candidate.intValue() == id) continue;
            if (activeIds != null && activeIds.contains(candidate)) continue;
            it.remove();
        }
    }

    /** Returns an order-preserving defensive copy of recorded owned view IDs. */
    public synchronized LinkedHashSet<Integer> snapshot() {
        return new LinkedHashSet<Integer>(ids);
    }

    /** Filters all IDs recorded in this registry out of {@code chain}. */
    public synchronized int[] filterChain(int[] chain) {
        return filterChain(chain, ids);
    }

    /**
     * Returns a copy of {@code chain} with any ID present in {@code ownedIds}
     * removed, preserving the relative order of all non-owned native view IDs.
     */
    public static int[] filterChain(int[] chain, Set<Integer> ownedIds) {
        if (chain == null || chain.length == 0) return chain;
        if (ownedIds == null || ownedIds.isEmpty()) return chain.clone();
        ArrayList<Integer> keep = new ArrayList<Integer>(chain.length);
        for (int value : chain) {
            if (!ownedIds.contains(Integer.valueOf(value))) {
                keep.add(Integer.valueOf(value));
            }
        }
        int[] out = new int[keep.size()];
        for (int i = 0; i < keep.size(); i++) {
            out[i] = keep.get(i).intValue();
        }
        return out;
    }
}
