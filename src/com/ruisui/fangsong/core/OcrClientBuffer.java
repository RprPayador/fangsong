package com.ruisui.fangsong.core;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure-Java bounded state manager for {@code OcrRemoteClient}:
 * <ul>
 *   <li>Bounded multi-entry LRU prefetch cache (cap {@link #MAX_CACHE_ENTRIES}),
 *       keyed by image dimensions, content hash, and exact grayscale bytes.
 *       Only {@code isOk()} responses are stored.</li>
 *   <li>Bounded FIFO pending prefetch queue (cap {@link #MAX_PREFETCH_QUEUE}),
 *       deduplicated by exact image content with oldest-unexecuted eviction so
 *       multi-line batches from {@link OcrPrefetchPlanner} are staged and
 *       drained sequentially without silent drops.</li>
 *   <li>Single conversion batch main-thread wait budget tracker capped at
 *       {@link OcrProtocol#MAIN_THREAD_WAIT_MS}.</li>
 *   <li>Connection generation / identity guard ({@link SessionGuard}) that
 *       rejects stale disconnect, binding-died, transport-failure, and
 *       death-recipient callbacks after reconnection.</li>
 * </ul>
 */
public final class OcrClientBuffer {
    public static final int MAX_CACHE_ENTRIES = 8;
    public static final int MAX_PREFETCH_QUEUE = 4;
    public static final int MAX_RESCORE_CACHE_ENTRIES = 16;

    private final int maxCacheEntries;
    private final int maxPrefetchQueue;

    /** Access-ordered LRU map for cached successful OCR responses. */
    private final LinkedHashMap<ImageKey, CacheEntry> cache;
    private final LinkedHashMap<Long, OcrIpcCodec.RescoreResponse> rescoreCache;
    private long lastCacheStampNanos = -1L;

    /** Insertion-ordered FIFO map for deduplicated pending prefetch images. */
    private final LinkedHashMap<ImageKey, LineImage> prefetchQueue;
    private ImageKey inFlightPrefetchKey;

    /** Main-thread wait budget state for the active conversion batch. */
    private boolean mainThreadBatchActive;
    private long remainingMainThreadWaitMs = OcrProtocol.MAIN_THREAD_WAIT_MS;

    public OcrClientBuffer() {
        this(MAX_CACHE_ENTRIES, MAX_PREFETCH_QUEUE);
    }

    public OcrClientBuffer(int maxCacheEntries, int maxPrefetchQueue) {
        if (maxCacheEntries <= 0) {
            throw new IllegalArgumentException("maxCacheEntries must be positive");
        }
        if (maxPrefetchQueue <= 0) {
            throw new IllegalArgumentException("maxPrefetchQueue must be positive");
        }
        this.maxCacheEntries = maxCacheEntries;
        this.maxPrefetchQueue = maxPrefetchQueue;
        this.cache = new LinkedHashMap<ImageKey, CacheEntry>(16, 0.75f, true);
        this.rescoreCache = new LinkedHashMap<Long, OcrIpcCodec.RescoreResponse>(32, 0.75f, true);
        this.prefetchQueue = new LinkedHashMap<ImageKey, LineImage>(8, 0.75f, false);
    }

    // ------------------------------------------------------------------
    // Exact LineImage content key
    // ------------------------------------------------------------------

    static final class ImageKey {
        final int width;
        final int height;
        final byte[] gray;
        final int hash;

        ImageKey(LineImage image) {
            this.width = image.width;
            this.height = image.height;
            this.gray = image.gray;
            int h = width;
            h = 31 * h + height;
            h = 31 * h + gray.length;
            h = 31 * h + Arrays.hashCode(gray);
            this.hash = h;
        }

        @Override public int hashCode() {
            return hash;
        }

        @Override public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof ImageKey)) return false;
            ImageKey other = (ImageKey) obj;
            return hash == other.hash
                    && width == other.width
                    && height == other.height
                    && gray.length == other.gray.length
                    && Arrays.equals(gray, other.gray);
        }
    }

    private static final class CacheEntry {
        final OcrResponse response;
        final long stampNanos;

        CacheEntry(OcrResponse response, long stampNanos) {
            this.response = response;
            this.stampNanos = stampNanos;
        }
    }

    // ------------------------------------------------------------------
    // Bounded multi-entry LRU prefetch cache
    // ------------------------------------------------------------------

    /**
     * Stores a successful OCR response in the bounded LRU cache.
     * Failures or null inputs are ignored.
     */
    public synchronized void storeCache(LineImage image, OcrResponse response, long nowNanos) {
        if (image == null || response == null || !response.isOk()) return;
        ImageKey key = new ImageKey(image);
        cache.put(key, new CacheEntry(response, nowNanos));
        lastCacheStampNanos = nowNanos;
        while (cache.size() > maxCacheEntries) {
            Iterator<Map.Entry<ImageKey, CacheEntry>> it = cache.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
        // Remove any redundant pending prefetch for this now-cached image.
        prefetchQueue.remove(key);
    }

    /**
     * Looks up, consumes, and returns the cached response for {@code image},
     * or {@code null} on miss.
     */
    public synchronized OcrResponse takeCache(LineImage image) {
        if (image == null || cache.isEmpty()) return null;
        ImageKey key = new ImageKey(image);
        CacheEntry entry = cache.remove(key);
        if (entry == null || entry.response == null || !entry.response.isOk()) {
            return null;
        }
        return entry.response;
    }

    /** Returns true if an {@code isOk()} response is currently cached for {@code image}. */
    public synchronized boolean hasCached(LineImage image) {
        if (image == null || cache.isEmpty()) return false;
        CacheEntry entry = cache.get(new ImageKey(image));
        return entry != null && entry.response != null && entry.response.isOk();
    }

    /** Clears all cached OCR and rescore responses. */
    public synchronized void clearCache() {
        cache.clear();
        rescoreCache.clear();
        lastCacheStampNanos = -1L;
    }

    /**
     * Stores a successful rescore response keyed by {@code cacheKeyHash}
     * (covering candidate signatures + page context hash). Cold-load non-LM
     * fallbacks on ambiguous lines are not cached so subsequent calls pick up
     * the neural LM as soon as it finishes warming.
     */
    public synchronized void storeRescoreCache(long cacheKeyHash,
            OcrIpcCodec.RescoreResponse response) {
        if (response == null || !response.isOk() || response.output == null) return;
        if (response.output.ambiguousCount > 0 && !response.output.lmApplied) return;
        rescoreCache.put(Long.valueOf(cacheKeyHash), response);
        while (rescoreCache.size() > MAX_RESCORE_CACHE_ENTRIES) {
            Iterator<Map.Entry<Long, OcrIpcCodec.RescoreResponse>> it =
                    rescoreCache.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    public synchronized OcrIpcCodec.RescoreResponse getRescoreCache(long cacheKeyHash) {
        OcrIpcCodec.RescoreResponse entry = rescoreCache.get(Long.valueOf(cacheKeyHash));
        return (entry != null && entry.isOk()) ? entry : null;
    }

    public synchronized int rescoreCacheSize() {
        return rescoreCache.size();
    }

    public synchronized int cacheSize() {
        return cache.size();
    }

    public synchronized long cacheAgeMs(long nowNanos) {
        if (cache.isEmpty() || lastCacheStampNanos < 0L) return -1L;
        long delta = nowNanos - lastCacheStampNanos;
        return delta <= 0L ? 0L : delta / 1000000L;
    }

    // ------------------------------------------------------------------
    // Bounded FIFO pending prefetch queue
    // ------------------------------------------------------------------

    /**
     * Enqueues a line image for background prefetching.
     * <ul>
     *   <li>Skips if already cached, already queued, or currently in-flight.</li>
     *   <li>When the queue is at capacity ({@link #MAX_PREFETCH_QUEUE}), evicts
     *       the oldest unexecuted entry before appending the new image.</li>
     * </ul>
     *
     * @return {@code true} if the image was newly added to the queue,
     *         {@code false} if ignored (null, cached, in-flight, or duplicate).
     */
    public synchronized boolean enqueuePrefetch(LineImage image) {
        if (image == null) return false;
        ImageKey key = new ImageKey(image);
        CacheEntry cached = cache.get(key);
        if (cached != null && cached.response != null && cached.response.isOk()) {
            return false;
        }
        if (key.equals(inFlightPrefetchKey) || prefetchQueue.containsKey(key)) {
            return false;
        }
        while (prefetchQueue.size() >= maxPrefetchQueue) {
            Iterator<Map.Entry<ImageKey, LineImage>> it = prefetchQueue.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
        prefetchQueue.put(key, image);
        return true;
    }

    /**
     * Removes and returns the next uncached line image in FIFO order and marks
     * it as the active in-flight prefetch, or returns {@code null} if empty.
     */
    public synchronized LineImage pollPrefetch() {
        while (!prefetchQueue.isEmpty()) {
            Iterator<Map.Entry<ImageKey, LineImage>> it = prefetchQueue.entrySet().iterator();
            Map.Entry<ImageKey, LineImage> head = it.next();
            it.remove();
            ImageKey key = head.getKey();
            CacheEntry cached = cache.get(key);
            if (cached != null && cached.response != null && cached.response.isOk()) {
                continue;
            }
            inFlightPrefetchKey = key;
            return head.getValue();
        }
        return null;
    }

    /** Clears the in-flight prefetch marker when the given image finishes. */
    public synchronized void completeInFlightPrefetch(LineImage image) {
        if (image == null || inFlightPrefetchKey == null) return;
        if (inFlightPrefetchKey.equals(new ImageKey(image))) {
            inFlightPrefetchKey = null;
        }
    }

    public synchronized int pendingPrefetchSize() {
        return prefetchQueue.size();
    }

    public synchronized void clearPrefetchQueue() {
        prefetchQueue.clear();
        inFlightPrefetchKey = null;
    }

    // ------------------------------------------------------------------
    // Single-batch main-thread wait budget tracker
    // ------------------------------------------------------------------

    /** Starts a main-thread conversion batch with the default 200ms OCR wait budget. */
    public synchronized void beginMainThreadBatch() {
        beginMainThreadBatch(OcrProtocol.MAIN_THREAD_WAIT_MS);
    }

    /** Starts a main-thread conversion batch with a budget clamped to [0, MAIN_THREAD_WAIT_MS]. */
    public synchronized void beginMainThreadBatch(long budgetMs) {
        long clamped = budgetMs;
        if (clamped < 0L) clamped = 0L;
        if (clamped > OcrProtocol.MAIN_THREAD_WAIT_MS) {
            clamped = OcrProtocol.MAIN_THREAD_WAIT_MS;
        }
        mainThreadBatchActive = true;
        remainingMainThreadWaitMs = clamped;
    }

    /** Ends the active main-thread conversion batch and resets the budget state. */
    public synchronized void endMainThreadBatch() {
        mainThreadBatchActive = false;
        remainingMainThreadWaitMs = OcrProtocol.MAIN_THREAD_WAIT_MS;
    }

    /**
     * Returns the maximum milliseconds this main-thread OCR call may wait.
     * Always {@code <= OcrProtocol.MAIN_THREAD_WAIT_MS}; returns {@code 0} once
     * the active conversion batch budget is exhausted.
     */
    public synchronized long allocateMainThreadWaitMs(long requestedTimeoutMs) {
        long cap = requestedTimeoutMs > 0L
                ? Math.min(requestedTimeoutMs, OcrProtocol.MAIN_THREAD_WAIT_MS)
                : OcrProtocol.MAIN_THREAD_WAIT_MS;
        if (!mainThreadBatchActive) {
            return cap;
        }
        if (remainingMainThreadWaitMs <= 0L) {
            return 0L;
        }
        return Math.min(cap, remainingMainThreadWaitMs);
    }

    /** Deducts elapsed main-thread wait milliseconds from the active batch budget. */
    public synchronized void consumeMainThreadWaitMs(long elapsedMs) {
        if (!mainThreadBatchActive) return;
        if (elapsedMs <= 0L) return;
        remainingMainThreadWaitMs = Math.max(0L, remainingMainThreadWaitMs - elapsedMs);
    }

    public synchronized long remainingMainThreadWaitMs() {
        return mainThreadBatchActive ? remainingMainThreadWaitMs : OcrProtocol.MAIN_THREAD_WAIT_MS;
    }

    public synchronized boolean isMainThreadBatchActive() {
        return mainThreadBatchActive;
    }

    // ------------------------------------------------------------------
    // Connection generation / session identity guard
    // ------------------------------------------------------------------

    /** Outcome returned when an active connection session is legitimately dropped. */
    public static final class DropResult<C, B, D> {
        public final long generation;
        public final C connection;
        public final B binder;
        public final D deathRecipient;
        public final boolean unlinkDeath;
        public final boolean unbind;
        public final String reason;

        DropResult(long generation, C connection, B binder, D deathRecipient, String reason) {
            this.generation = generation;
            this.connection = connection;
            this.binder = binder;
            this.deathRecipient = deathRecipient;
            this.unlinkDeath = binder != null && deathRecipient != null;
            this.unbind = connection != null;
            this.reason = reason == null ? "" : reason;
        }
    }

    /**
     * Pure-Java connection lifecycle state machine enforcing identity and
     * generation checks on bind, connect, disconnect, binding-died, transport
     * failure, and death-recipient callbacks.
     */
    public static final class SessionGuard<C, B, D> {
        private long generation;
        private C activeConnection;
        private B activeBinder;
        private D activeDeathRecipient;
        private boolean binding;
        private boolean closed;

        public synchronized long currentGeneration() {
            return generation;
        }

        public synchronized boolean isBound() {
            return !closed && activeBinder != null;
        }

        public synchronized boolean isBindingOrBound() {
            return !closed && (binding || activeBinder != null);
        }

        public synchronized boolean isClosed() {
            return closed;
        }

        public synchronized C activeConnection() {
            return activeConnection;
        }

        public synchronized B activeBinder() {
            return activeBinder;
        }

        public synchronized D activeDeathRecipient() {
            return activeDeathRecipient;
        }

        /**
         * 记录新的绑定尝试并递增连接代数；若状态机已关闭则拒绝绑定并返回 {@code -1L}。
         */
        public synchronized long beginBind(C connection) {
            if (connection == null) {
                throw new IllegalArgumentException("connection must not be null");
            }
            if (closed) {
                return -1L;
            }
            generation++;
            activeConnection = connection;
            activeBinder = null;
            activeDeathRecipient = null;
            binding = true;
            return generation;
        }

        /**
         * 仅当状态机未关闭且 {@code connection} 仍是当前活跃连接实例时，切换为已绑定状态。
         */
        public synchronized boolean onConnected(C connection, B binder, D deathRecipient) {
            if (closed || connection == null || activeConnection != connection) {
                return false;
            }
            binding = false;
            activeBinder = binder;
            activeDeathRecipient = binder != null ? deathRecipient : null;
            return true;
        }

        /**
         * 显式可复用解绑：清理当前连接状态但保持未关闭，允许后续重新 {@link #beginBind(Object)}。
         */
        public synchronized DropResult<C, B, D> unbind(String reason) {
            return drop(null, null, reason == null || reason.isEmpty() ? "unbind" : reason);
        }

        /**
         * 终态关闭：标记状态机已关闭并清理当前活跃连接；关闭后拒绝后续绑定与异步到达的连接回调。
         */
        public synchronized DropResult<C, B, D> close(String reason) {
            closed = true;
            return drop(null, null, reason == null || reason.isEmpty() ? "close" : reason);
        }

        /**
         * Drops the active session only if every non-null expected identity
         * ({@code expectedConnection}, {@code expectedBinder}) matches the
         * currently active session by reference equality.
         *
         * @return a {@link DropResult} describing required cleanup actions
         *         ({@code unlinkDeath}, {@code unbind}), or {@code null} if
         *         the event was stale or no active session existed.
         */
        public synchronized DropResult<C, B, D> drop(
                C expectedConnection, B expectedBinder, String reason) {
            if (expectedConnection != null && activeConnection != expectedConnection) {
                return null;
            }
            if (expectedBinder != null && activeBinder != expectedBinder) {
                return null;
            }
            if (activeConnection == null && activeBinder == null && !binding) {
                return null;
            }
            DropResult<C, B, D> result = new DropResult<C, B, D>(
                    generation, activeConnection, activeBinder, activeDeathRecipient, reason);
            activeConnection = null;
            activeBinder = null;
            activeDeathRecipient = null;
            binding = false;
            return result;
        }
    }
}
