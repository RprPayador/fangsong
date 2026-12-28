package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Normalizes the page list delivered by Samsung's host selection callback.
 *
 * On real devices the callback returns one page entry per selected object
 * (76 objects on one page produced 76 page entries), and entries may be fresh
 * wrappers for the same native page. Entries are merged by proven local page
 * identity first (same wrapper, same native runtime handle, same page id)
 * without reading any page contents. Only when identity cannot prove the
 * entries are the same page does it fall back to verified page/object
 * correspondence: that page's own live object list must contain every selected
 * object. That fallback reads each distinct page/wrapper at most once, builds
 * one object-key index per page, and is bounded so the main thread never scans
 * an unbounded number of pages. A selection that no single page fully holds,
 * or that resolves to more than one distinct holder page, stays a true
 * cross-page selection and is rejected fail-closed.
 */
public final class SelectionPages {
    public static final int MAX_CONTENT_PAGES = 4;
    public static final int MAX_LIVE_OBJECTS = 8192;

    public interface Identity {
        PageTracker.ObjectKey keyOf(Object page);
    }

    /** Reads one page's live object list (public SpenWPage.getObjectList()). */
    public interface PageObjects {
        List<?> objectsOf(Object page) throws Exception;
    }

    public interface ObjectKeyOf {
        PageTracker.ObjectKey keyOf(Object object);
    }

    public static final class Result {
        public final int rawCount;
        public final int distinctCount;
        public final ArrayList<Object> distinctPages;
        public final boolean paired;
        public final boolean invalidEntry;
        public final boolean verifiedByContent;
        public final String error;

        private Result(int rawCount, int distinctCount, ArrayList<Object> distinctPages,
                boolean paired, boolean invalidEntry, boolean verifiedByContent, String error) {
            this.rawCount = rawCount;
            this.distinctCount = distinctCount;
            this.distinctPages = distinctPages;
            this.paired = paired;
            this.invalidEntry = invalidEntry;
            this.verifiedByContent = verifiedByContent;
            this.error = error == null ? "" : error;
        }
    }

    private SelectionPages() {}

    /** Identity-only merge of repeated page references (cheap, never reads pages). */
    public static Result normalize(List<?> pages, int selectedCount, Identity identity) {
        return normalize(pages, selectedCount, identity, null, null, null);
    }

    /**
     * Merge repeated page references; when identities are unusable, verify
     * page/object correspondence by reading each distinct page at most once.
     * Pass selected=null for the passive callback-log summary so no page is read.
     */
    public static Result normalize(List<?> pages, int selectedCount, Identity identity,
            List<?> selected, PageObjects pageObjects, ObjectKeyOf objectKey) {
        int rawCount = pages == null ? 0 : pages.size();
        ArrayList<Object> distinct = new ArrayList<Object>();
        ArrayList<PageTracker.ObjectKey> keys = new ArrayList<PageTracker.ObjectKey>();
        boolean invalidEntry = false;
        for (int i = 0; i < rawCount; i++) {
            Object page = pages.get(i);
            if (page == null) {
                invalidEntry = true;
                continue;
            }
            PageTracker.ObjectKey key = safePageKey(identity, page);
            boolean merged = false;
            for (int j = 0; j < distinct.size(); j++) {
                if (samePage(distinct.get(j), keys.get(j), page, key)) {
                    merged = true;
                    break;
                }
            }
            if (merged) continue;
            distinct.add(page);
            keys.add(key);
        }
        boolean verifiedByContent = false;
        if (distinct.size() > 1 && selected != null && !selected.isEmpty()
                && pageObjects != null && objectKey != null) {
            HashSet<String> wantedKeys = wantedKeySet(selected, objectKey);
            if (wantedKeys != null) {
                IdentityHashMap<Object, HashSet<String>> cache =
                        new IdentityHashMap<Object, HashSet<String>>();
                ArrayList<Object> holders = pagesHoldingAll(
                        distinct, wantedKeys, pageObjects, objectKey, cache);
                if (holders.size() == 1) {
                    distinct.clear();
                    distinct.add(holders.get(0));
                    verifiedByContent = true;
                } else if (holders.size() > 1) {
                    ArrayList<Object> unique = new ArrayList<Object>();
                    for (Object holder : holders) {
                        boolean same = false;
                        HashSet<String> holderKeys = cache.get(holder);
                        for (Object kept : unique) {
                            if (kept == holder || (holderKeys != null
                                    && holderKeys.equals(cache.get(kept)))) {
                                same = true;
                                break;
                            }
                        }
                        if (!same) unique.add(holder);
                    }
                    if (unique.size() == 1) {
                        distinct.clear();
                        distinct.add(unique.get(0));
                        verifiedByContent = true;
                    } else {
                        distinct.clear();
                        distinct.addAll(unique);
                    }
                }
            }
        }
        boolean paired = rawCount == 1
                || (selectedCount > 0 && rawCount == selectedCount);
        String error = "";
        if (selectedCount > 0) {
            if (rawCount == 0) {
                error = "no-page";
            } else if (invalidEntry) {
                error = "invalid-page-object";
            } else if (!paired) {
                error = "page-object-mismatch";
            } else if (distinct.size() > 1) {
                error = "cross-page";
            }
        }
        return new Result(rawCount, distinct.size(), distinct, paired, invalidEntry,
                verifiedByContent, error);
    }

    private static HashSet<String> wantedKeySet(List<?> selected, ObjectKeyOf objectKey) {
        HashSet<String> wantedKeys = new HashSet<String>();
        for (Object wanted : selected) {
            PageTracker.ObjectKey k = safeObjectKey(objectKey, wanted);
            if (!k.valid()) return null;
            wantedKeys.add(keyToken(k));
        }
        return wantedKeys;
    }

    /** Pages whose own live object list contains every selected object. */
    private static ArrayList<Object> pagesHoldingAll(ArrayList<Object> distinct,
            HashSet<String> wantedKeys, PageObjects pageObjects, ObjectKeyOf objectKey,
            IdentityHashMap<Object, HashSet<String>> cache) {
        ArrayList<Object> holders = new ArrayList<Object>();
        if (distinct.size() > MAX_CONTENT_PAGES) {
            // Bounded fail-closed: too many unidentifiable page wrappers to
            // verify cheaply on the main thread.
            return holders;
        }
        for (Object page : distinct) {
            HashSet<String> liveKeys = liveKeyIndex(page, pageObjects, objectKey, cache);
            if (liveKeys != null && liveKeys.containsAll(wantedKeys)) holders.add(page);
        }
        return holders;
    }

    private static HashSet<String> liveKeyIndex(Object page, PageObjects pageObjects,
            ObjectKeyOf objectKey, IdentityHashMap<Object, HashSet<String>> cache) {
        if (cache != null && cache.containsKey(page)) return cache.get(page);
        HashSet<String> keys = null;
        List<?> live = null;
        try {
            live = pageObjects.objectsOf(page);
        } catch (Throwable t) {
            live = null;
        }
        if (live != null && live.size() <= MAX_LIVE_OBJECTS) {
            keys = new HashSet<String>();
            for (Object o : live) {
                PageTracker.ObjectKey k = safeObjectKey(objectKey, o);
                if (!k.valid()) {
                    keys = null;
                    break;
                }
                keys.add(keyToken(k));
            }
        }
        if (cache != null) cache.put(page, keys);
        return keys;
    }

    private static String keyToken(PageTracker.ObjectKey k) {
        return k.id != null ? "id:" + k.id : "h:" + k.runtimeHandle;
    }

    private static boolean samePage(Object a, PageTracker.ObjectKey ka,
            Object b, PageTracker.ObjectKey kb) {
        if (a == b) return true;
        if (ka.runtimeHandle > 0 && kb.runtimeHandle > 0) {
            return ka.runtimeHandle == kb.runtimeHandle;
        }
        if (ka.id != null && kb.id != null) {
            return ka.id.equals(kb.id);
        }
        return false;
    }

    private static PageTracker.ObjectKey safePageKey(Identity identity, Object page) {
        if (identity == null || page == null) return new PageTracker.ObjectKey(null, 0);
        try {
            PageTracker.ObjectKey key = identity.keyOf(page);
            return key == null ? new PageTracker.ObjectKey(null, 0) : key;
        } catch (Throwable t) {
            return new PageTracker.ObjectKey(null, 0);
        }
    }

    private static PageTracker.ObjectKey safeObjectKey(ObjectKeyOf objectKey, Object object) {
        if (objectKey == null || object == null) return new PageTracker.ObjectKey(null, 0);
        try {
            PageTracker.ObjectKey key = objectKey.keyOf(object);
            return key == null ? new PageTracker.ObjectKey(null, 0) : key;
        } catch (Throwable t) {
            return new PageTracker.ObjectKey(null, 0);
        }
    }
}
