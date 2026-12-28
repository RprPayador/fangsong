package com.ruisui.fangsong.core;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure-Java bounded UID authorization cache and rejection-log throttling
 * policy for {@code OcrService.OcrBinder.onTransact()}.
 *
 * <p>No Android framework classes are referenced so host-JVM unit tests can
 * deterministically verify TTL expiry, capacity eviction, and log cooldowns.
 * All mutable state is synchronized for concurrent Binder pool threads.
 */
public final class OcrAccessPolicy {
    public static final long DEFAULT_CACHE_TTL_MS = 10_000L;
    public static final int DEFAULT_MAX_ENTRIES = 64;
    public static final long DEFAULT_DENY_LOG_COOLDOWN_MS = 10_000L;

    /** Callback used to resolve whether a calling UID belongs to an allowed package. */
    public interface UidLookup {
        /**
         * @return {@link Boolean#TRUE} if allowed, {@link Boolean#FALSE} if denied,
         *         or {@code null} on transient lookup failure (treated as denied
         *         without caching).
         */
        Boolean lookup(int uid);
    }

    private static final class CacheEntry {
        final boolean allowed;
        final long checkedAtMs;

        CacheEntry(boolean allowed, long checkedAtMs) {
            this.allowed = allowed;
            this.checkedAtMs = checkedAtMs;
        }
    }

    private final long cacheTtlMs;
    private final int maxEntries;
    private final long denyLogCooldownMs;
    private final Object lock = new Object();
    private final LinkedHashMap<Integer, CacheEntry> decisionCache;
    private final LinkedHashMap<Integer, Long> denyLogTimestamps;

    public OcrAccessPolicy() {
        this(DEFAULT_CACHE_TTL_MS, DEFAULT_MAX_ENTRIES, DEFAULT_DENY_LOG_COOLDOWN_MS);
    }

    public OcrAccessPolicy(long cacheTtlMs, int maxEntries, long denyLogCooldownMs) {
        this.cacheTtlMs = cacheTtlMs < 1L ? 1L : cacheTtlMs;
        this.maxEntries = maxEntries < 1 ? 1 : maxEntries;
        this.denyLogCooldownMs = denyLogCooldownMs < 1L ? 1L : denyLogCooldownMs;
        this.decisionCache = new LinkedHashMap<Integer, CacheEntry>(16, 0.75f, true);
        this.denyLogTimestamps = new LinkedHashMap<Integer, Long>(16, 0.75f, true);
    }

    /**
     * Checks whether {@code uid} is allowed at monotonic timestamp {@code nowMs},
     * consulting the bounded TTL cache before invoking {@code lookup}.
     */
    public boolean isAllowed(int uid, long nowMs, UidLookup lookup) {
        if (uid <= 0) return false;
        synchronized (lock) {
            CacheEntry cached = decisionCache.get(uid);
            if (cached != null && isFresh(cached.checkedAtMs, nowMs, cacheTtlMs)) {
                return cached.allowed;
            }
            if (cached != null) {
                decisionCache.remove(uid);
            }
        }
        Boolean resolved = lookup == null ? null : lookup.lookup(uid);
        if (resolved == null) {
            return false;
        }
        boolean allowed = resolved.booleanValue();
        synchronized (lock) {
            if (!decisionCache.containsKey(uid) && decisionCache.size() >= maxEntries) {
                pruneExpiredDecisionsLocked(nowMs);
            }
            while (!decisionCache.containsKey(uid) && decisionCache.size() >= maxEntries) {
                evictOldestLocked(decisionCache);
            }
            decisionCache.put(uid, new CacheEntry(allowed, nowMs));
        }
        return allowed;
    }

    /**
     * Decides whether a rejection warning log for {@code uid} should be emitted
     * at monotonic timestamp {@code nowMs}. Tracks per-UID cooldowns in a
     * bounded map so repeated unauthorized transactions cannot flood logcat or
     * grow memory without bound.
     */
    public boolean shouldLogRejection(int uid, long nowMs) {
        synchronized (lock) {
            Long lastLoggedMs = denyLogTimestamps.get(uid);
            if (lastLoggedMs != null && isFresh(lastLoggedMs.longValue(), nowMs, denyLogCooldownMs)) {
                return false;
            }
            if (lastLoggedMs == null && denyLogTimestamps.size() >= maxEntries) {
                pruneExpiredDenyLogsLocked(nowMs);
            }
            while (!denyLogTimestamps.containsKey(uid) && denyLogTimestamps.size() >= maxEntries) {
                evictOldestLocked(denyLogTimestamps);
            }
            denyLogTimestamps.put(uid, Long.valueOf(nowMs));
            return true;
        }
    }

    public int cacheSize() {
        synchronized (lock) {
            return decisionCache.size();
        }
    }

    public int denyLogStateSize() {
        synchronized (lock) {
            return denyLogTimestamps.size();
        }
    }

    private static boolean isFresh(long recordedAtMs, long nowMs, long windowMs) {
        return nowMs >= recordedAtMs && (nowMs - recordedAtMs) < windowMs;
    }

    private void pruneExpiredDecisionsLocked(long nowMs) {
        Iterator<Map.Entry<Integer, CacheEntry>> it = decisionCache.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, CacheEntry> entry = it.next();
            if (!isFresh(entry.getValue().checkedAtMs, nowMs, cacheTtlMs)) {
                it.remove();
            }
        }
    }

    private void pruneExpiredDenyLogsLocked(long nowMs) {
        Iterator<Map.Entry<Integer, Long>> it = denyLogTimestamps.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Long> entry = it.next();
            if (!isFresh(entry.getValue().longValue(), nowMs, denyLogCooldownMs)) {
                it.remove();
            }
        }
    }

    private static void evictOldestLocked(LinkedHashMap<Integer, ?> map) {
        Iterator<Integer> it = map.keySet().iterator();
        if (it.hasNext()) {
            it.next();
            it.remove();
        }
    }
}
