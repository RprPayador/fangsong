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
import android.util.Log;
import com.ruisui.fangsong.core.FaultLogPolicy;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrClient;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResponse;
import com.ruisui.fangsong.core.OcrResult;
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
    private IBinder binder;
    private boolean binding;
    private OcrConnection connection;
    private final AtomicBoolean inFlight = new AtomicBoolean(false);
    private final ThreadPoolExecutor worker;
    /** Single-entry prefetch cache: the most recent line image and its result. */
    private LineImage cachedImage;
    private OcrResponse cachedResponse;
    private long cacheStamp;
    private final IBinder.DeathRecipient deathRecipient = new IBinder.DeathRecipient() {
        @Override public void binderDied() {
            dropConnection("death");
        }
    };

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

    /** Starts an explicit bind if not already bound; never blocks. */
    void ensureBound() {
        synchronized (lock) {
            if (binding || binder != null) return;
            if (appCtx == null) return;
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                    OcrProtocol.MODULE_PACKAGE, OcrProtocol.SERVICE_CLASS));
            OcrConnection conn = new OcrConnection();
            try {
                boolean ok = appCtx.bindService(intent, conn, Context.BIND_AUTO_CREATE);
                if (ok) {
                    connection = conn;
                    binding = true;
                } else {
                    Log.w(TAG, "ocr: bindService returned false");
                }
            } catch (Throwable t) {
                Log.w(TAG, "ocr: bindService failed " + t.getClass().getSimpleName());
            }
        }
    }

    /** Returns true when the :ocr service connection is currently live. */
    boolean isBound() {
        synchronized (lock) {
            return binder != null;
        }
    }

    /**
     * Queues one background recognize for this line image. Called after the
     * conversion debounce or selection settle starts, so the binder round trip
     * overlaps the quiet period and the main thread never waits for the model.
     * Safe to call repeatedly; the queue is one slot.
     *
     * @return {@code true} if the recognize job was actually enqueued onto the
     *         worker, {@code false} if skipped (unbound/cold-binding or busy).
     */
    boolean prefetch(final LineImage image) {
        if (image == null) return false;
        ensureBound();
        final IBinder b;
        synchronized (lock) { b = binder; }
        if (b == null) return false;
        if (!inFlight.compareAndSet(false, true)) return false;
        try {
            worker.execute(new Runnable() {
                @Override public void run() {
                    try {
                        OcrResponse response = transactRecognize(b, image);
                        if (response != null && response.isOk()) storeCache(image, response);
                        else clearCache();
                    } catch (Throwable t) {
                        handleTransportFailure(b, t);
                        clearCache();
                    } finally {
                        inFlight.set(false);
                    }
                }
            });
            return true;
        } catch (RejectedExecutionException busy) {
            inFlight.set(false);
            return false;
        }
    }

    /** Asynchronous warmup through the single worker; skips if already busy. */
    void warmUp() {
        ensureBound();
        final IBinder b;
        synchronized (lock) { b = binder; }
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
                        inFlight.set(false);
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            inFlight.set(false);
        }
    }

    @Override public OcrResponse recognize(LineImage image, long timeoutMs) {
        if (image == null) return OcrResponse.failure(OcrProtocol.STATUS_BAD_INPUT, "null-image");
        OcrResponse cached = takeCache(image);
        if (cached != null) return cached;
        ensureBound();
        final boolean mainThread = onMainThread();
        final IBinder b;
        synchronized (lock) { b = binder; }
        if (b == null) {
            if (mainThread) {
                // Never wait for a cold bind on the main thread: onServiceConnected
                // is delivered on this very thread, so waiting here can deadlock.
                // Enqueue the request for the next conversion instead.
                prefetch(image);
                return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "main-thread-not-ready");
            }
            return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "not-bound");
        }
        if (!inFlight.compareAndSet(false, true)) {
            return OcrResponse.failure(OcrProtocol.STATUS_BUSY, "busy");
        }
        final IBinder target = b;
        Future<OcrResponse> future;
        try {
            future = worker.submit(new Callable<OcrResponse>() {
                @Override public OcrResponse call() {
                    try {
                        OcrResponse response = transactRecognize(target, image);
                        if (response != null && response.isOk()) storeCache(image, response);
                        else clearCache();
                        return response;
                    } catch (Throwable t) {
                        handleTransportFailure(target, t);
                        clearCache();
                        return OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE,
                                t.getClass().getSimpleName());
                    } finally {
                        inFlight.set(false);
                    }
                }
            });
        } catch (RejectedExecutionException busy) {
            inFlight.set(false);
            return OcrResponse.failure(OcrProtocol.STATUS_BUSY, "busy");
        }
        long waitMs = timeoutMs > 0 ? timeoutMs : OcrProtocol.REQUEST_TIMEOUT_MS;
        if (mainThread && waitMs > OcrProtocol.MAIN_THREAD_WAIT_MS) {
            // A binder transact on a connected service is served by the :ocr
            // process and wakes this client's worker, so a short wait is safe;
            // it is still capped hard to keep the Notes UI responsive.
            waitMs = OcrProtocol.MAIN_THREAD_WAIT_MS;
        }
        try {
            return future.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            // Do not clear inFlight here: the binder call is still running and
            // must not be piled up by another request.
            Log.w(TAG, "ocr: request timeout " + waitMs + "ms");
            return OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return OcrResponse.failure(OcrProtocol.STATUS_ERROR, "interrupted");
        } catch (ExecutionException ee) {
            String cause = FaultLogPolicy.safeRootCauseName(ee.getCause(), 36);
            Log.w(TAG, "ocr: request execution failed cause=" + cause);
            String detail = "execution:" + cause;
            if (detail.length() > 48) detail = detail.substring(0, 48);
            return OcrResponse.failure(OcrProtocol.STATUS_ERROR, detail);
        }
    }

    /** Only successful responses are cached; failures are never sticky. */
    private void storeCache(LineImage image, OcrResponse response) {
        if (image == null || response == null || !response.isOk()) return;
        synchronized (lock) {
            cachedImage = image;
            cachedResponse = response;
            cacheStamp = System.nanoTime();
        }
    }

    private void clearCache() {
        synchronized (lock) {
            cachedImage = null;
            cachedResponse = null;
        }
    }

    /** Returns and consumes the cached response when it belongs to this image. */
    private OcrResponse takeCache(LineImage image) {
        synchronized (lock) {
            if (cachedImage == null || cachedResponse == null) return null;
            if (cachedImage.width != image.width || cachedImage.height != image.height
                    || cachedImage.gray.length != image.gray.length) {
                return null;
            }
            if (!java.util.Arrays.equals(cachedImage.gray, image.gray)) return null;
            if (!cachedResponse.isOk()) {
                cachedImage = null;
                cachedResponse = null;
                return null;
            }
            OcrResponse out = cachedResponse;
            cachedImage = null;
            cachedResponse = null;
            return out;
        }
    }

    long cacheAgeMs() {
        synchronized (lock) {
            return cachedImage == null ? -1L : (System.nanoTime() - cacheStamp) / 1000000L;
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
                return OcrResponse.ok(new OcrResult(text, confidence, cc, cm, cs, ce));
            }
            String detail = reply.readString();
            return OcrResponse.failure(status, detail);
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
            dropConnection(t.getClass().getSimpleName());
        } else {
            Log.w(TAG, "ocr: transport error " + t.getClass().getSimpleName());
        }
    }

    private void dropConnection(String reason) {
        IBinder oldBinder;
        OcrConnection old;
        synchronized (lock) {
            oldBinder = binder;
            binder = null;
            binding = false;
            old = connection;
            connection = null;
            clearCache();
        }
        if (oldBinder != null) {
            try { oldBinder.unlinkToDeath(deathRecipient, 0); } catch (Throwable ignored) {}
        }
        if (old != null && appCtx != null) {
            try { appCtx.unbindService(old); } catch (Throwable ignored) {}
        }
        Log.i(TAG, "ocr: connection dropped (" + reason + ")");
    }

    private final class OcrConnection implements ServiceConnection {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            String linkError = null;
            synchronized (lock) {
                if (connection != this) return;
                binding = false;
                if (service != null) {
                    try {
                        service.linkToDeath(deathRecipient, 0);
                        binder = service;
                    } catch (Throwable t) {
                        linkError = FaultLogPolicy.safeExceptionName(t);
                    }
                }
            }
            if (service == null) {
                dropConnection("null-binder");
                return;
            }
            if (linkError != null) {
                Log.w(TAG, "ocr: linkToDeath failed " + linkError);
                dropConnection("link-to-death-failed");
                return;
            }
            Log.i(TAG, "ocr: service connected");
            warmUp();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            dropConnection("disconnected");
        }

        // Added in later Android releases; declared without @Override so the
        // build still targets the API 23 platform jar. At runtime ART dispatches
        // these interface methods when the binding dies or returns null.
        public void onBindingDied(ComponentName name) {
            dropConnection("binding-died");
        }

        public void onNullBinding(ComponentName name) {
            dropConnection("null-binding");
        }
    }
}
