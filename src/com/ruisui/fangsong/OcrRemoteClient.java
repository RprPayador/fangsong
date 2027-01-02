package com.ruisui.fangsong;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import com.ruisui.fangsong.core.FaultLogPolicy;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrClient;
import com.ruisui.fangsong.core.OcrClientBuffer;
import com.ruisui.fangsong.core.OcrConnectionState;
import com.ruisui.fangsong.core.OcrIpcCodec;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResponse;
import com.ruisui.fangsong.core.OcrResult;
import com.ruisui.fangsong.core.SentenceCandidateRescorer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Notes-process client for the module's :ocr service.
 *
 * Threading contract (this is the important part):
 * - The module's conversion pipeline runs on the Notes main thread, and
 *   bindService/onServiceConnected callbacks are delivered on that same main
 *   thread. Blocking the main thread on a binder reply that can only be
 *   produced after onServiceConnected would deadlock.
 * - Therefore a request from the main thread never blocks on a cold bind: it
 *   returns the prefetched result if one is ready, otherwise it reports
 *   "not-ready" immediately and the conversion keeps HWR text.
 * - Prefetching is done from the main thread but only by *enqueueing* work on a
 *   single background daemon thread (render already happened; this is just the
 *   binder round trip), so the main thread never waits for the model.
 * - Off the main thread (tests, warmup) a bounded wait is allowed.
 * One request in flight, one-slot queue, bounded wait, death/timeout handling.
 */
final class OcrRemoteClient implements OcrClient {
    private static final String TAG = "FangSong";
    private final Context appCtx;
    private final Object lock = new Object();
    private final Object inFlightMonitor = new Object();
    private final OcrClientBuffer buffer = new OcrClientBuffer();
    private final OcrConnectionState<OcrConnection, IBinder, IBinder.DeathRecipient>
            connectionState = new OcrConnectionState<OcrConnection, IBinder, IBinder.DeathRecipient>();
    private final AtomicBoolean inFlight = new AtomicBoolean(false);
    private final ThreadPoolExecutor worker;

    private void releaseInFlight() {
        inFlight.set(false);
        synchronized (inFlightMonitor) {
            inFlightMonitor.notifyAll();
        }
    }

    /** Off-main-thread bounded wait for a cold bind to finish connecting. */
    private IBinder awaitBoundOffMainThread(long maxWaitMs) {
        long cap = Math.min(Math.max(50L, maxWaitMs), 1500L);
        long deadline = SystemClock.elapsedRealtime() + cap;
        synchronized (lock) {
            while (!connectionState.isClosed()) {
                IBinder b = connectionState.activeBinder();
                if (b != null) return b;
                long rem = deadline - SystemClock.elapsedRealtime();
                if (rem <= 0L) return null;
                try {
                    lock.wait(Math.min(rem, 100L));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            return null;
        }
    }

    /** Off-main-thread bounded wait to acquire the single in-flight IPC slot. */
    private boolean acquireInFlightOffMainThread(long maxWaitMs, LineImage cacheProbeImage,
            OcrResponse[] cachedOut) {
        long deadline = SystemClock.elapsedRealtime() + Math.max(50L, maxWaitMs);
        while (true) {
            if (cacheProbeImage != null && cachedOut != null) {
                OcrResponse hit = takeCache(cacheProbeImage);
                if (hit != null) {
                    cachedOut[0] = hit;
                    return false;
                }
            }
            if (inFlight.compareAndSet(false, true)) return true;
            long rem = deadline - SystemClock.elapsedRealtime();
            if (rem <= 0L || isClosed()) return false;
            synchronized (inFlightMonitor) {
                if (!inFlight.get()) continue;
                try {
                    inFlightMonitor.wait(Math.min(rem, 50L));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
    }

    OcrRemoteClient(Context appCtx) {
        this.appCtx = appCtx.getApplicationContext() != null ? appCtx.getApplicationContext() : appCtx;
        ThreadFactory factory = new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "FangSongOcrClient");
                t.setDaemon(true);
                return t;
            }
        };
        this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(1), factory, new ThreadPoolExecutor.AbortPolicy());
    }

    static boolean onMainThread() {
        try {
            return Looper.myLooper() != null && Looper.myLooper() == Looper.getMainLooper();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 发起或按超时策略恢复跨进程绑定；所有系统绑定/解绑调用均在锁外执行且永不阻塞主线程。 */
    void ensureBound() {
        if (appCtx == null) return;
        final long nowMs = SystemClock.elapsedRealtime();
        final OcrConnection candidate;
        final OcrConnectionState.BindPlan<OcrConnection> plan;
        synchronized (lock) {
            if (connectionState.isClosed() || !connectionState.shouldStartBind(nowMs)) return;
            candidate = new OcrConnection();
            plan = connectionState.requestBind(candidate, nowMs);
        }
        if (plan.staleConnectionToUnbind != null) {
            Log.w(TAG, "ocr: bind timeout after " + OcrProtocol.BIND_TIMEOUT_MS
                    + "ms; rebinding gen=" + plan.generation);
            safeUnbind(plan.staleConnectionToUnbind);
        }
        if (!plan.shouldBind) return;
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(
                OcrProtocol.MODULE_PACKAGE, OcrProtocol.SERVICE_CLASS));
        boolean ok = false;
        try {
            // BIND_IMPORTANT signals foreground-client priority so Samsung
            // FreecessController does not freeze the :ocr UID while Notes is
            // active; background memory trims still unbind via ComponentCallbacks2.
            ok = appCtx.bindService(intent, candidate,
                    Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
            if (!ok) {
                Log.w(TAG, "ocr: bindService returned false");
            }
        } catch (Throwable t) {
            Log.w(TAG, "ocr: bindService failed " + t.getClass().getSimpleName());
        }
        if (!ok) {
            synchronized (lock) {
                connectionState.onBindFailed(candidate);
                lock.notifyAll();
            }
        }
    }

    /** Returns true when the :ocr service connection is currently live. */
    boolean isBound() {
        synchronized (lock) {
            return connectionState.isConnected();
        }
    }

    /** 客户端是否已进入终态关闭。 */
    boolean isClosed() {
        synchronized (lock) {
            return connectionState.isClosed();
        }
    }

    /**
     * 可复用解绑：断开 :ocr 服务连接并清空结果缓存与待预取队列，
     * 同时保留工作线程以支持后续通过 {@link #ensureBound()} 自动重连。
     */
    void unbind(String reason) {
        String effectiveReason = (reason == null || reason.isEmpty()) ? "unbind" : reason;
        OcrConnectionState.DropPlan<OcrConnection, IBinder, IBinder.DeathRecipient> dropped;
        synchronized (lock) {
            buffer.clearCache();
            buffer.clearPrefetchQueue();
            dropped = connectionState.unbind(effectiveReason);
            lock.notifyAll();
        }
        if (dropped != null) {
            releaseDroppedConnection(dropped);
        }
    }

    /**
     * 终态关闭：在状态机中标记已关闭，释放连接、死亡监听与缓冲队列，
     * 并终止后台工作线程；关闭后拒绝后续所有绑定、预热、预取与识别请求。
     */
    void close() {
        OcrConnectionState.DropPlan<OcrConnection, IBinder, IBinder.DeathRecipient> dropped;
        synchronized (lock) {
            dropped = connectionState.close("close");
            buffer.clearCache();
            buffer.clearPrefetchQueue();
            lock.notifyAll();
        }
        if (dropped != null) {
            releaseDroppedConnection(dropped);
        }
        worker.shutdownNow();
    }

    /** Starts a single conversion batch main-thread OCR wait budget window. */
    void beginMainThreadBatch() {
        synchronized (lock) {
            buffer.beginMainThreadBatch();
        }
    }

    /** Ends the active conversion batch main-thread OCR wait budget window. */
    void endMainThreadBatch() {
        synchronized (lock) {
            buffer.endMainThreadBatch();
        }
    }

    /**
     * Stages one line image in the bounded multi-line prefetch queue and
     * immediately drains through the single background worker when idle and
     * bound. Safe to call repeatedly during cold bind or warmup; queued items
     * drain automatically once the service connects and warmup finishes.
     *
     * @return {@code true} if the line image was accepted into the prefetch
     *         queue, {@code false} if skipped (null, already cached, or duplicate).
     */
    boolean prefetch(final LineImage image) {
        if (image == null) return false;
        synchronized (lock) {
            if (connectionState.isClosed()) return false;
        }
        ensureBound();
        boolean accepted;
        synchronized (lock) {
            if (connectionState.isClosed()) return false;
            accepted = buffer.enqueuePrefetch(image);
        }
        if (accepted) {
            drainPrefetch();
        }
        return accepted;
    }

    /** Drains the next staged prefetch item onto the single worker if idle and bound. */
    private void drainPrefetch() {
        final IBinder b;
        synchronized (lock) {
            if (connectionState.isClosed()) return;
            b = connectionState.activeBinder();
            if (b == null || buffer.pendingPrefetchSize() == 0) return;
        }
        if (!inFlight.compareAndSet(false, true)) return;
        final IBinder target;
        final LineImage image;
        synchronized (lock) {
            if (connectionState.isClosed()) {
                releaseInFlight();
                return;
            }
            target = connectionState.activeBinder();
            if (target == null) {
                releaseInFlight();
                return;
            }
            image = buffer.pollPrefetch();
            if (image == null) {
                releaseInFlight();
                return;
            }
        }
        try {
            worker.execute(new Runnable() {
                @Override public void run() {
                    try {
                        OcrResponse response = transactRecognize(target, image);
                        if (response != null && response.isOk()) storeCache(image, response);
                    } catch (Throwable t) {
                        handleTransportFailure(target, t);
                    } finally {
                        synchronized (lock) {
                            buffer.completeInFlightPrefetch(image);
                        }
                        releaseInFlight();
                        drainPrefetch();
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            synchronized (lock) {
                buffer.completeInFlightPrefetch(image);
            }
            releaseInFlight();
        }
    }

    /** Asynchronous warmup through the single worker; drains staged prefetches on completion. */
    void warmUp() {
        synchronized (lock) {
            if (connectionState.isClosed()) return;
        }
        ensureBound();
        final IBinder b;
        synchronized (lock) {
            if (connectionState.isClosed()) return;
            b = connectionState.activeBinder();
        }
        if (b == null) return;
        if (!inFlight.compareAndSet(false, true)) return;
        try {
            worker.execute(new Runnable() {
                @Override public void run() {
                    try {
                        transactWarmup(b);
                    } catch (Throwable t) {
                        handleTransportFailure(b, t);
                    } finally {
                        releaseInFlight();
                        drainPrefetch();
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            releaseInFlight();
        }
    }

    @Override public OcrResponse recognize(final LineImage image, long timeoutMs) {
        if (image == null) return OcrResponse.failure(OcrProtocol.STATUS_BAD_INPUT, "null-image");
        synchronized (lock) {
            if (connectionState.isClosed()) {
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "closed");
            }
        }
        OcrResponse cached = takeCache(image);
        if (cached != null) return cached;
        ensureBound();
        final boolean mainThread = onMainThread();
        IBinder b;
        synchronized (lock) {
            if (connectionState.isClosed()) {
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "closed");
            }
            b = connectionState.activeBinder();
        }
        long waitMs = timeoutMs > 0 ? timeoutMs : OcrProtocol.REQUEST_TIMEOUT_MS;
        if (b == null) {
            if (mainThread) {
                // Never wait for a cold bind on the main thread: onServiceConnected
                // is delivered on this very thread, so waiting here can deadlock.
                // Stage the request in the bounded prefetch queue instead.
                prefetch(image);
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "main-thread-not-ready");
            }
            b = awaitBoundOffMainThread(waitMs);
            if (b == null) {
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "not-bound");
            }
        }
        if (mainThread) {
            synchronized (lock) {
                waitMs = buffer.allocateMainThreadWaitMs(waitMs);
            }
            if (waitMs > OcrProtocol.MAIN_THREAD_WAIT_MS) {
                waitMs = OcrProtocol.MAIN_THREAD_WAIT_MS;
            }
            if (waitMs <= 0L) {
                // Single-batch main-thread budget exhausted: fast fallback without blocking.
                return OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT,
                        "main-thread-budget-exhausted");
            }
            if (!inFlight.compareAndSet(false, true)) {
                return OcrResponse.failure(OcrProtocol.STATUS_BUSY, "busy");
            }
        } else {
            OcrResponse[] cachedOut = new OcrResponse[1];
            if (!acquireInFlightOffMainThread(waitMs, image, cachedOut)) {
                if (cachedOut[0] != null) return cachedOut[0];
                return OcrResponse.failure(
                        isClosed() ? OcrProtocol.STATUS_UNAVAILABLE : OcrProtocol.STATUS_BUSY,
                        isClosed() ? "closed" : "busy");
            }
        }
        final IBinder target = b;
        final boolean allowBusyRetry = !mainThread;
        Future<OcrResponse> future;
        try {
            future = worker.submit(new Callable<OcrResponse>() {
                @Override public OcrResponse call() {
                    try {
                        OcrResponse response = transactRecognize(target, image);
                        if (allowBusyRetry && response != null
                                && response.status == OcrProtocol.STATUS_BUSY) {
                            try { Thread.sleep(40L); } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                            if (!isClosed()) {
                                response = transactRecognize(target, image);
                            }
                        }
                        if (response != null && response.isOk()) storeCache(image, response);
                        return response;
                    } catch (Throwable t) {
                        handleTransportFailure(target, t);
                        return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE,
                                t.getClass().getSimpleName());
                    } finally {
                        releaseInFlight();
                        drainPrefetch();
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            releaseInFlight();
            if (isClosed()) {
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "closed");
            }
            return OcrResponse.failure(OcrProtocol.STATUS_BUSY, "busy");
        }
        final long waitStartNanos = System.nanoTime();
        try {
            OcrResponse res = future.get(waitMs, TimeUnit.MILLISECONDS);
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            return res;
        } catch (TimeoutException timeout) {
            // Do not clear inFlight here: the binder call is still running and
            // must not be piled up by another request. When it finishes, it will
            // still store an ok result in the bounded cache for later reuse.
            if (mainThread) consumeMainThreadBudget(waitStartNanos, waitMs);
            Log.w(TAG, "ocr: request timeout " + waitMs + "ms");
            return OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
        } catch (InterruptedException ie) {
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            Thread.currentThread().interrupt();
            return OcrResponse.failure(OcrProtocol.STATUS_ERROR, "interrupted");
        } catch (ExecutionException ee) {
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            String cause = FaultLogPolicy.safeRootCauseName(ee.getCause(), 36);
            Log.w(TAG, "ocr: request execution failed cause=" + cause);
            String detail = "execution:" + cause;
            if (detail.length() > 48) detail = detail.substring(0, 48);
            return OcrResponse.failure(OcrProtocol.STATUS_ERROR, detail);
        }
    }

    @Override public OcrIpcCodec.RescoreResponse rescore(
            final OcrIpcCodec.RescoreRequest request, long timeoutMs) {
        if (request == null || request.baseVisible.isEmpty()) {
            return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_BAD_INPUT, "null-request");
        }
        synchronized (lock) {
            if (connectionState.isClosed()) {
                return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "closed");
            }
            OcrIpcCodec.RescoreResponse cached = buffer.getRescoreCache(request.cacheKeyHash);
            if (cached != null) return cached;
        }
        ensureBound();
        final boolean mainThread = onMainThread();
        IBinder b;
        synchronized (lock) {
            if (connectionState.isClosed()) {
                return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "closed");
            }
            b = connectionState.activeBinder();
        }
        long waitMs = timeoutMs > 0 ? timeoutMs : OcrProtocol.REQUEST_TIMEOUT_MS;
        if (b == null) {
            if (mainThread) {
                return OcrIpcCodec.RescoreResponse.failure(
                        OcrProtocol.STATUS_UNAVAILABLE, "main-thread-not-ready");
            }
            b = awaitBoundOffMainThread(waitMs);
            if (b == null) {
                return OcrIpcCodec.RescoreResponse.failure(
                        OcrProtocol.STATUS_UNAVAILABLE, "not-bound");
            }
        }
        if (mainThread) {
            synchronized (lock) {
                waitMs = buffer.allocateMainThreadWaitMs(waitMs);
            }
            if (waitMs > OcrProtocol.MAIN_THREAD_WAIT_MS) {
                waitMs = OcrProtocol.MAIN_THREAD_WAIT_MS;
            }
            if (waitMs <= 0L) {
                return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_TIMEOUT,
                        "main-thread-budget-exhausted");
            }
            if (!inFlight.compareAndSet(false, true)) {
                return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_BUSY, "busy");
            }
        } else {
            if (!acquireInFlightOffMainThread(waitMs, null, null)) {
                return OcrIpcCodec.RescoreResponse.failure(
                        isClosed() ? OcrProtocol.STATUS_UNAVAILABLE : OcrProtocol.STATUS_BUSY,
                        isClosed() ? "closed" : "busy");
            }
        }
        final IBinder target = b;
        final boolean allowBusyRetry = !mainThread;
        Future<OcrIpcCodec.RescoreResponse> future;
        try {
            future = worker.submit(new Callable<OcrIpcCodec.RescoreResponse>() {
                @Override public OcrIpcCodec.RescoreResponse call() {
                    try {
                        OcrIpcCodec.RescoreResponse response = transactRescoreLm(target, request);
                        if (allowBusyRetry && response != null
                                && response.status == OcrProtocol.STATUS_BUSY) {
                            try { Thread.sleep(40L); } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                            if (!isClosed()) {
                                response = transactRescoreLm(target, request);
                            }
                        }
                        if (response != null && response.isOk()) {
                            synchronized (lock) {
                                buffer.storeRescoreCache(request.cacheKeyHash, response);
                            }
                        }
                        return response;
                    } catch (Throwable t) {
                        handleTransportFailure(target, t);
                        return OcrIpcCodec.RescoreResponse.failure(
                                OcrProtocol.STATUS_UNAVAILABLE, t.getClass().getSimpleName());
                    } finally {
                        releaseInFlight();
                        drainPrefetch();
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            releaseInFlight();
            return OcrIpcCodec.RescoreResponse.failure(
                    isClosed() ? OcrProtocol.STATUS_UNAVAILABLE : OcrProtocol.STATUS_BUSY,
                    isClosed() ? "closed" : "busy");
        }
        final long waitStartNanos = System.nanoTime();
        try {
            OcrIpcCodec.RescoreResponse res = future.get(waitMs, TimeUnit.MILLISECONDS);
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            return res;
        } catch (TimeoutException timeout) {
            if (mainThread) consumeMainThreadBudget(waitStartNanos, waitMs);
            Log.w(TAG, "ocr-lm: rescore timeout " + waitMs + "ms");
            return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
        } catch (InterruptedException ie) {
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            Thread.currentThread().interrupt();
            return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_ERROR, "interrupted");
        } catch (ExecutionException ee) {
            if (mainThread) consumeMainThreadBudget(waitStartNanos, 0L);
            String cause = FaultLogPolicy.safeRootCauseName(ee.getCause(), 36);
            Log.w(TAG, "ocr-lm: rescore execution failed cause=" + cause);
            return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_ERROR, "execution:" + cause);
        }
    }

    private void consumeMainThreadBudget(long waitStartNanos, long floorMs) {
        long elapsedMs = Math.max(0L, (System.nanoTime() - waitStartNanos) / 1000000L);
        long consumed = Math.max(floorMs, elapsedMs);
        synchronized (lock) {
            buffer.consumeMainThreadWaitMs(consumed);
        }
    }

    /** Only successful responses are cached; failures are never sticky. */
    private void storeCache(LineImage image, OcrResponse response) {
        if (image == null || response == null || !response.isOk()) return;
        synchronized (lock) {
            buffer.storeCache(image, response, System.nanoTime());
        }
    }

    private void clearCache() {
        synchronized (lock) {
            buffer.clearCache();
        }
    }

    /** Returns and consumes the cached response when it belongs to this image. */
    private OcrResponse takeCache(LineImage image) {
        if (image == null) return null;
        synchronized (lock) {
            OcrResponse cachedResponse = buffer.takeCache(image);
            if (cachedResponse == null) return null;
            if (!cachedResponse.isOk()) return null;
            return cachedResponse;
        }
    }

    long cacheAgeMs() {
        synchronized (lock) {
            return buffer.cacheAgeMs(System.nanoTime());
        }
    }

    private OcrResponse transactRecognize(IBinder b, LineImage image) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(OcrProtocol.DESCRIPTOR);
            data.writeInt(image.width);
            data.writeInt(image.height);
            data.writeInt(image.gray.length);
            data.writeByteArray(image.gray);
            boolean ok = b.transact(OcrProtocol.TRANSACTION_RECOGNIZE, data, reply, 0);
            if (!ok) return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "transact");
            int status = reply.readInt();
            if (status == OcrProtocol.STATUS_OK) {
                String text = reply.readString();
                float confidence = reply.readFloat();
                int n = reply.readInt();
                if (text == null || text.length() > OcrProtocol.MAX_TEXT_CHARS
                        || n < 0 || n > OcrProtocol.MAX_TEXT_CHARS
                        || n != text.length()) {
                    return OcrResponse.failure(OcrProtocol.STATUS_ERROR, "bad-reply");
                }
                float[] cc = new float[n];
                float[] cm = new float[n];
                float[] cs = new float[n];
                float[] ce = new float[n];
                if (n > 0) {
                    reply.readFloatArray(cc);
                    reply.readFloatArray(cm);
                    reply.readFloatArray(cs);
                    reply.readFloatArray(ce);
                }
                char[] topKChars = null;
                float[] topKProbs = null;
                int hasTopK = reply.dataAvail() > 0 ? reply.readInt() : 0;
                if (hasTopK == 1 && n > 0) {
                    String topKStr = reply.readString();
                    float[] probs = new float[n * OcrResult.TOP_K];
                    reply.readFloatArray(probs);
                    if (OcrIpcCodec.validateTopK(n, topKStr, probs)) {
                        topKChars = topKStr.toCharArray();
                        topKProbs = probs;
                    }
                }
                return OcrResponse.ok(new OcrResult(
                        text, confidence, cc, cm, cs, ce, topKChars, topKProbs));
            }
            String detail = reply.readString();
            return OcrResponse.failure(status, detail);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private OcrIpcCodec.RescoreResponse transactRescoreLm(
            IBinder b, OcrIpcCodec.RescoreRequest request) throws Exception {
        byte[] payload = OcrIpcCodec.encodeRescoreRequest(request);
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(OcrProtocol.DESCRIPTOR);
            data.writeByteArray(payload);
            boolean ok = b.transact(OcrProtocol.TRANSACTION_RESCORE_LM, data, reply, 0);
            if (!ok) {
                return OcrIpcCodec.RescoreResponse.failure(
                        OcrProtocol.STATUS_UNAVAILABLE, "transact");
            }
            int status = reply.readInt();
            if (status == OcrProtocol.STATUS_OK) {
                byte[] outBytes = reply.createByteArray();
                SentenceCandidateRescorer.RescoreOutput out =
                        OcrIpcCodec.decodeRescoreResponse(outBytes);
                return OcrIpcCodec.RescoreResponse.ok(out);
            }
            String detail = reply.readString();
            return OcrIpcCodec.RescoreResponse.failure(status, detail);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void transactWarmup(IBinder b) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(OcrProtocol.DESCRIPTOR);
            boolean ok = b.transact(OcrProtocol.TRANSACTION_WARMUP, data, reply, 0);
            if (!ok) {
                Log.w(TAG, "ocr: warmup transact rejected");
                return;
            }
            int status = reply.readInt();
            String detail = reply.readString();
            Log.i(TAG, "ocr: warmup status=" + status + " detail="
                    + (detail == null ? "" : detail));
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void handleTransportFailure(IBinder b, Throwable t) {
        boolean dead = t instanceof DeadObjectException || t instanceof RemoteException;
        if (dead) {
            dropConnection(null, b, null, t.getClass().getSimpleName());
        } else {
            Log.w(TAG, "ocr: transport error " + t.getClass().getSimpleName());
        }
    }

    private void dropConnection(OcrConnection expectedConn, IBinder expectedBinder,
                                IBinder.DeathRecipient expectedRecipient, String reason) {
        OcrConnectionState.DropPlan<OcrConnection, IBinder, IBinder.DeathRecipient> dropped;
        synchronized (lock) {
            if (expectedConn != null && expectedBinder != null) {
                dropped = connectionState.dropByDeath(
                        expectedConn, expectedBinder, expectedRecipient, reason);
            } else if (expectedConn != null) {
                dropped = connectionState.dropByConnection(expectedConn, reason);
            } else if (expectedBinder != null) {
                dropped = connectionState.dropByBinder(expectedBinder, reason);
            } else {
                dropped = null;
            }
            if (dropped == null) return;
            if (dropped.clearCache) {
                clearCache();
            }
            lock.notifyAll();
        }
        releaseDroppedConnection(dropped);
    }

    private void releaseDroppedConnection(
            OcrConnectionState.DropPlan<OcrConnection, IBinder, IBinder.DeathRecipient> dropped) {
        if (dropped.unlinkDeath) {
            safeUnlinkDeath(dropped.binder, dropped.deathRecipient);
        }
        if (dropped.unbind) {
            safeUnbind(dropped.connection);
        }
        Log.i(TAG, "ocr: connection dropped (" + dropped.reason + " gen=" + dropped.generation + ")");
    }

    private void safeUnlinkDeath(IBinder binder, IBinder.DeathRecipient recipient) {
        if (binder == null || recipient == null) return;
        try {
            binder.unlinkToDeath(recipient, 0);
        } catch (Throwable ignored) {}
    }

    private void safeUnbind(OcrConnection conn) {
        if (conn == null || appCtx == null) return;
        try {
            appCtx.unbindService(conn);
        } catch (Throwable ignored) {}
    }

    private final class OcrConnection implements ServiceConnection {
        @Override public void onServiceConnected(ComponentName name, final IBinder service) {
            if (service == null) {
                dropConnection(this, null, null, "null-binder");
                return;
            }
            final OcrConnection self = this;
            final IBinder.DeathRecipient recipient = new IBinder.DeathRecipient() {
                @Override public void binderDied() {
                    dropConnection(self, service, this, "death");
                }
            };
            boolean accepted;
            synchronized (lock) {
                accepted = connectionState.onConnected(this, service, recipient);
                if (accepted) lock.notifyAll();
            }
            if (!accepted) {
                safeUnbind(this);
                return;
            }
            try {
                service.linkToDeath(recipient, 0);
            } catch (Throwable t) {
                String linkError = FaultLogPolicy.safeExceptionName(t);
                Log.w(TAG, "ocr: linkToDeath failed " + linkError);
                dropConnection(this, service, recipient, "link-to-death-failed");
                return;
            }
            Log.i(TAG, "ocr: service connected");
            warmUp();
            drainPrefetch();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            dropConnection(this, null, null, "disconnected");
        }

        // Added in later Android releases; declared without @Override so the
        // build still targets the API 23 platform jar. At runtime ART dispatches
        // these interface methods when the binding dies or returns null.
        public void onBindingDied(ComponentName name) {
            dropConnection(this, null, null, "binding-died");
        }

        public void onNullBinding(ComponentName name) {
            dropConnection(this, null, null, "null-binding");
        }
    }
}
