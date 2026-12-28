package com.ruisui.fangsong.core;

/**
 * Builds the ordered toolbar chain id array owned by the real Samsung Notes
 * HwToolbarOrderManager. Appending the module entry id to the same chain keeps
 * it integrated in both horizontal and vertical constraint chains instead of
 * overlaying an unconstrained child.
 */
public final class ToolbarChain {
    public static final int MIN_CHAIN_LENGTH = 2;

    private ToolbarChain() {}

    /** Returns a copy of chain with id appended; null if id is invalid/duplicate. */
    public static int[] appendUnique(int[] chain, int id) {
        if (id <= 0) return null;
        if (contains(chain, id)) return null;
        int n = chain == null ? 0 : chain.length;
        int[] out = new int[n + 1];
        if (n > 0) System.arraycopy(chain, 0, out, 0, n);
        out[n] = id;
        return out;
    }

    /**
     * Returns a copy of chain with id placed right after anchorId so the entry
     * sits next to the native item instead of after every item, which would
     * force the user to scroll to the end. When the anchor is absent the entry
     * goes to the front of the chain, which is always visible without scrolling.
     */
    public static int[] insertAfter(int[] chain, int anchorId, int id) {
        if (id <= 0) return null;
        if (contains(chain, id)) return null;
        int n = chain == null ? 0 : chain.length;
        int at = 0;
        if (anchorId > 0 && anchorId != id) {
            for (int i = 0; i < n; i++) {
                if (chain[i] == anchorId) {
                    at = i + 1;
                    break;
                }
            }
        }
        int[] out = new int[n + 1];
        for (int i = 0; i < at; i++) out[i] = chain[i];
        out[at] = id;
        for (int i = at; i < n; i++) out[i + 1] = chain[i];
        return out;
    }

    public static boolean contains(int[] chain, int id) {
        if (chain == null || id <= 0) return false;
        for (int value : chain) {
            if (value == id) return true;
        }
        return false;
    }

    /**
     * Returns true iff chain has at least MIN_CHAIN_LENGTH entries, all
     * strictly positive and pairwise distinct.
     */
    public static boolean isValidChain(int[] chain) {
        if (chain == null || chain.length < MIN_CHAIN_LENGTH) return false;
        for (int i = 0; i < chain.length; i++) {
            int value = chain[i];
            if (value <= 0) return false;
            for (int j = 0; j < i; j++) {
                if (chain[j] == value) return false;
            }
        }
        return true;
    }

    /**
     * Validates that chain is structurally valid and every member other than
     * pendingId (when pendingId > 0) exists in containerChildIds.
     */
    public static boolean isValidForContainer(int[] chain, int[] containerChildIds, int pendingId) {
        if (!isValidChain(chain)) return false;
        if (containerChildIds == null) return false;
        for (int value : chain) {
            if (pendingId > 0 && value == pendingId) continue;
            if (!contains(containerChildIds, value)) return false;
        }
        return true;
    }
}
