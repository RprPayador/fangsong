package com.ruisui.fangsong;

import android.app.Service;
import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import com.ruisui.fangsong.core.OcrIdlePolicy;
import com.ruisui.fangsong.core.OcrIpcCodec;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResult;
import com.ruisui.fangsong.core.SentenceCandidateRescorer;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline PP-OCRv5 service living in the module's own ":ocr" process.
 * Notes only binds after a new line appears (lazy), sends one small grayscale
 * line image per transaction, and waits with a bounded timeout. Because
 * onBind() runs on the main Looper outside client Binder context,
 * OcrBinder.onTransact() is the sole effective UID authorization boundary:
 * every transaction verifies Binder.getCallingUid() through OcrAccessGuard
 * before reading Parcel payloads or triggering lazy model loading. Direct
 * startService() calls are immediately stopped with START_NOT_STICKY so
 * external apps cannot keep ":ocr" alive. One request is processed at a time;
 * a concurrent request gets STATUS_BUSY immediately instead of queueing.
 * Idle engine unloading and memory-pressure reclamation execute on a single
 * background thread so the :ocr main thread is never blocked. No sockets,
 * no network permissions, no off-device recognition requests.
 */
public class OcrService extends Service {
    private static final String TAG = "FangSong";
    private final AtomicBoolean inFlight = new AtomicBoolean(false);
    private final AtomicBoolean pendingReclaim = new AtomicBoolean(false);
    private final AtomicBoolean destroyed = new AtomicBoolean(false);
    private final OcrIdlePolicy idlePolicy;
    private final Object scheduleLock = new Object();
    private final OcrBinder binder = new OcrBinder();
    private ScheduledThreadPoolExecutor lifecycleExecutor;
    private ScheduledFuture<?> idleUnloadTask;
    private OcrEngine engine;
    private LmEngine lmEngine;

    public OcrService() {
        this(OcrIdlePolicy.DEFAULT_IDLE_UNLOAD_MS);
    }

    OcrService(long idleUnloadMs) {
        this.idlePolicy = new OcrIdlePolicy(idleUnloadMs);
    }

    @Override public void onCreate() {
        super.onCreate();
        engine = new OcrEngine(this);
        lmEngine = new LmEngine(this);
        ScheduledThreadPoolExecutor exec = new ScheduledThreadPoolExecutor(1, new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "FangSongOcrLifecycle");
                t.setDaemon(true);
                return t;
            }
        });
        exec.setRemoveOnCancelPolicy(true);
        lifecycleExecutor = exec;
        Log.i(TAG, "ocr-service created (lazy model load, idleUnloadMs="
                + idlePolicy.getIdleUnloadMs() + ")");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            reclaimEngineAsync("trim:" + level);
        }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        reclaimEngineAsync("low-memory");
    }

    @Override public void onDestroy() {
        destroyed.set(true);
        idlePolicy.onDestroy();
        pendingReclaim.set(true);
        cancelIdleUnload();
        ScheduledThreadPoolExecutor exec = lifecycleExecutor;
        lifecycleExecutor = null;
        boolean submitted = false;
        if (exec != null) {
            try {
                exec.execute(new Runnable() {
                    @Override public void run() {
                        executeReclaimOnWorker("destroy-async");
                    }
                });
                submitted = true;
            } catch (Throwable ignored) {}
            exec.shutdown();
        }
        if (!submitted && (engine != null || lmEngine != null)) {
            Thread closer = new Thread(new Runnable() {
                @Override public void run() {
                    executeReclaimOnWorker("destroy-async");
                }
            }, "FangSongOcrDestroy");
            closer.setDaemon(true);
            try {
                closer.start();
            } catch (Throwable t) {
                Log.w(TAG, "ocr-service async destroy thread start failed: "
                        + t.getClass().getSimpleName());
            }
        }
        Log.i(TAG, "ocr-service destroyed");
        super.onDestroy();
    }

    private void onRequestStart() {
        idlePolicy.onRequestStart();
        cancelIdleUnload();
    }

    private void cancelIdleUnload() {
        synchronized (scheduleLock) {
            if (idleUnloadTask != null) {
                idleUnloadTask.cancel(false);
                idleUnloadTask = null;
            }
        }
    }

    private void scheduleIdleUnload(final long expectedGeneration, long delayMs) {
        ScheduledThreadPoolExecutor exec = lifecycleExecutor;
        if (exec == null || exec.isShutdown() || idlePolicy.isDestroyed()) return;
        synchronized (scheduleLock) {
            if (idleUnloadTask != null) {
                idleUnloadTask.cancel(false);
                idleUnloadTask = null;
            }
            if (idlePolicy.isDestroyed() || !idlePolicy.shouldExecuteIdleUnload(expectedGeneration)) {
                return;
            }
            try {
                idleUnloadTask = exec.schedule(new Runnable() {
                    @Override public void run() {
                        executeIdleUnloadOnWorker(expectedGeneration);
                    }
                }, delayMs, TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {}
        }
    }

    private void reclaimEngineAsync(final String reason) {
        if (engine == null && lmEngine == null) return;
        pendingReclaim.set(true);
        if (!idlePolicy.onMemoryPressure()) return;
        cancelIdleUnload();
        submitReclaimTask(reason);
    }

    private boolean submitReclaimTask(final String reason) {
        ScheduledThreadPoolExecutor exec = lifecycleExecutor;
        if (exec == null || exec.isShutdown()) return false;
        try {
            exec.execute(new Runnable() {
                @Override public void run() {
                    executeReclaimOnWorker(reason);
                }
            });
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void executeReclaimOnWorker(String reason) {
        if (engine == null && lmEngine == null) {
            pendingReclaim.set(false);
            idlePolicy.consumePendingReclaim();
            return;
        }
        if (inFlight.compareAndSet(false, true)) {
            try {
                boolean hadPending = pendingReclaim.getAndSet(false);
                boolean policyPending = idlePolicy.consumePendingReclaim();
                if (hadPending || policyPending) {
                    cancelIdleUnload();
                    if (engine != null) engine.close();
                    if (lmEngine != null) {
                        if (destroyed.get()) {
                            lmEngine.close();
                        } else {
                            lmEngine.closeModel();
                        }
                    }
                    Log.i(TAG, "ocr-service reclaimed engine (" + reason + ")");
                }
            } finally {
                inFlight.set(false);
            }
        } else {
            Log.i(TAG, "ocr-service deferred engine reclaim (" + reason + ")");
        }
    }

    private void executeIdleUnloadOnWorker(long expectedGeneration) {
        if ((engine == null && lmEngine == null)
                || !idlePolicy.shouldExecuteIdleUnload(expectedGeneration)) {
            return;
        }
        if (!inFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            if (idlePolicy.shouldExecuteIdleUnload(expectedGeneration)) {
                idlePolicy.onIdleUnloadCompleted(expectedGeneration);
                if (engine != null) engine.close();
                if (lmEngine != null) lmEngine.closeModel();
                Log.i(TAG, "ocr-service unloaded engine (idle-timeout)");
            }
        } finally {
            inFlight.set(false);
        }
    }

    private void finishInFlight() {
        OcrIdlePolicy.FinishDecision decision;
        try {
            decision = idlePolicy.onRequestFinish();
        } finally {
            inFlight.set(false);
        }
        if (decision.action == OcrIdlePolicy.FinishAction.RECLAIM_DESTROY || destroyed.get()) {
            if (!submitReclaimTask("destroy-deferred")) {
                executeReclaimOnWorker("destroy-deferred");
            }
        } else if (decision.action == OcrIdlePolicy.FinishAction.RECLAIM_DEFERRED
                || pendingReclaim.get()) {
            submitReclaimTask("deferred");
        } else {
            scheduleIdleUnload(decision.generation, decision.idleDelayMs);
        }
    }

    private final class OcrBinder extends Binder {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            int uid = Binder.getCallingUid();
            if (!OcrAccessGuard.isAllowedCaller(OcrService.this, uid)) {
                if (OcrAccessGuard.shouldLogRejection(uid)) {
                    Log.w(TAG, "ocr-ipc rejected uid=" + uid + " code=" + code);
                }
                return false;
            }
            switch (code) {
                case OcrProtocol.TRANSACTION_PING:
                    data.enforceInterface(OcrProtocol.DESCRIPTOR);
                    reply.writeInt(OcrProtocol.STATUS_OK);
                    reply.writeString("ok");
                    return true;
                case OcrProtocol.TRANSACTION_WARMUP:
                    return handleWarmup(data, reply);
                case OcrProtocol.TRANSACTION_RECOGNIZE:
                    return handleRecognize(data, reply);
                case OcrProtocol.TRANSACTION_RESCORE_LM:
                    return handleRescoreLm(data, reply);
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    }

    private boolean handleWarmup(Parcel data, Parcel reply) {
        data.enforceInterface(OcrProtocol.DESCRIPTOR);
        if (destroyed.get()) {
            reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
            reply.writeString("destroyed");
            return true;
        }
        if (!inFlight.compareAndSet(false, true)) {
            reply.writeInt(OcrProtocol.STATUS_BUSY);
            reply.writeString("busy");
            return true;
        }
        long t0 = SystemClock.elapsedRealtime();
        try {
            if (destroyed.get()) {
                reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
                reply.writeString("destroyed");
                return true;
            }
            onRequestStart();
            if (lmEngine != null) lmEngine.warmUpAsync();
            engine.ensureLoaded();
            reply.writeInt(OcrProtocol.STATUS_OK);
            reply.writeString("ok");
            Log.i(TAG, "ocr-ipc warmup ok ms=" + (SystemClock.elapsedRealtime() - t0));
        } catch (Throwable t) {
            String cat = OcrEngine.safeCategory(t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()), 140);
            reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
            reply.writeString(cat);
            Log.w(TAG, "ocr-ipc warmup failed: " + cat + " ms="
                    + (SystemClock.elapsedRealtime() - t0));
        } finally {
            finishInFlight();
        }
        return true;
    }

    private boolean handleRecognize(Parcel data, Parcel reply) {
        data.enforceInterface(OcrProtocol.DESCRIPTOR);
        if (destroyed.get()) {
            reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
            reply.writeString("destroyed");
            return true;
        }
        int width = data.readInt();
        int height = data.readInt();
        int declared = data.readInt();
        long expectedBytes = (long) width * (long) height;
        if (width <= 0 || height <= 0
                || width > OcrProtocol.MAX_IMAGE_WIDTH
                || height > OcrProtocol.MAX_IMAGE_HEIGHT
                || declared <= 0 || declared > OcrProtocol.MAX_IMAGE_BYTES
                || declared != expectedBytes) {
            reply.writeInt(OcrProtocol.STATUS_BAD_INPUT);
            reply.writeString("dimensions");
            return true;
        }
        if (!inFlight.compareAndSet(false, true)) {
            reply.writeInt(OcrProtocol.STATUS_BUSY);
            reply.writeString("busy");
            return true;
        }
        long t0 = SystemClock.elapsedRealtime();
        try {
            if (destroyed.get()) {
                reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
                reply.writeString("destroyed");
                return true;
            }
            onRequestStart();
            if (lmEngine != null) lmEngine.warmUpAsync();
            byte[] gray = data.createByteArray();
            if (gray == null || gray.length != declared) {
                reply.writeInt(OcrProtocol.STATUS_BAD_INPUT);
                reply.writeString("payload");
                return true;
            }
            OcrResult result = engine.recognize(gray, width, height);
            if (result == null || result.text == null
                    || result.text.length() > OcrProtocol.MAX_TEXT_CHARS
                    || result.charConfidence.length != result.text.length()
                    || result.charMargin.length != result.text.length()
                    || result.charStartX.length != result.text.length()
                    || result.charEndX.length != result.text.length()) {
                reply.writeInt(OcrProtocol.STATUS_ERROR);
                reply.writeString("result-shape");
                return true;
            }
            reply.writeInt(OcrProtocol.STATUS_OK);
            reply.writeString(result.text);
            reply.writeFloat(result.confidence);
            reply.writeInt(result.charConfidence.length);
            reply.writeFloatArray(result.charConfidence);
            reply.writeFloatArray(result.charMargin);
            reply.writeFloatArray(result.charStartX);
            reply.writeFloatArray(result.charEndX);
            if (result.hasTopK()) {
                reply.writeInt(1);
                reply.writeString(new String(result.topKChars));
                reply.writeFloatArray(result.topKProbs);
            } else {
                reply.writeInt(0);
            }
            Log.i(TAG, "ocr-ipc recognize ok chars=" + result.text.length()
                    + " conf=" + Math.round(result.confidence * 100f) / 100f
                    + " ms=" + (SystemClock.elapsedRealtime() - t0));
        } catch (Throwable t) {
            String cat = OcrEngine.safeCategory(t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()), 140);
            reply.writeInt(OcrProtocol.STATUS_ERROR);
            reply.writeString(cat);
            Log.w(TAG, "ocr-ipc recognize failed: " + cat
                    + " ms=" + (SystemClock.elapsedRealtime() - t0));
        } finally {
            finishInFlight();
        }
        return true;
    }

    private boolean handleRescoreLm(Parcel data, Parcel reply) {
        data.enforceInterface(OcrProtocol.DESCRIPTOR);
        if (destroyed.get() || lmEngine == null) {
            reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
            reply.writeString("destroyed");
            return true;
        }
        if (!inFlight.compareAndSet(false, true)) {
            reply.writeInt(OcrProtocol.STATUS_BUSY);
            reply.writeString("busy");
            return true;
        }
        long t0 = SystemClock.elapsedRealtime();
        try {
            if (destroyed.get()) {
                reply.writeInt(OcrProtocol.STATUS_UNAVAILABLE);
                reply.writeString("destroyed");
                return true;
            }
            onRequestStart();
            byte[] payload = data.createByteArray();
            if (payload == null || payload.length < 16
                    || payload.length > OcrIpcCodec.MAX_PAYLOAD_BYTES) {
                reply.writeInt(OcrProtocol.STATUS_BAD_INPUT);
                reply.writeString("payload");
                return true;
            }
            OcrIpcCodec.RescoreRequest req = OcrIpcCodec.decodeRescoreRequest(payload);
            SentenceCandidateRescorer.RescoreOutput out = lmEngine.rescore(req);
            byte[] outBytes = OcrIpcCodec.encodeRescoreResponse(out);
            reply.writeInt(OcrProtocol.STATUS_OK);
            reply.writeByteArray(outBytes);
            Log.i(TAG, "ocr-ipc rescore ok chars=" + out.text.length()
                    + " changed=" + out.changed
                    + " lex=" + out.lexiconApplied
                    + " lm=" + out.lmApplied
                    + " reason=" + out.reason
                    + " ms=" + (SystemClock.elapsedRealtime() - t0));
        } catch (IllegalArgumentException bad) {
            String cat = OcrEngine.safeCategory(bad.getClass().getSimpleName()
                    + (bad.getMessage() == null ? "" : ": " + bad.getMessage()), 120);
            reply.writeInt(OcrProtocol.STATUS_BAD_INPUT);
            reply.writeString(cat);
            Log.w(TAG, "ocr-ipc rescore bad-input: " + cat
                    + " ms=" + (SystemClock.elapsedRealtime() - t0));
        } catch (Throwable t) {
            String cat = OcrEngine.safeCategory(t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()), 140);
            reply.writeInt(OcrProtocol.STATUS_ERROR);
            reply.writeString(cat);
            Log.w(TAG, "ocr-ipc rescore failed: " + cat
                    + " ms=" + (SystemClock.elapsedRealtime() - t0));
        } finally {
            finishInFlight();
        }
        return true;
    }
}
