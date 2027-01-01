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
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResult;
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
 * a concurrent request gets STATUS_BUSY immediately instead of queueing. No
 * sockets, no network permissions, no off-device recognition requests.
 */
public class OcrService extends Service {
    private static final String TAG = "FangSong";
    private final AtomicBoolean inFlight = new AtomicBoolean(false);
    private final AtomicBoolean pendingReclaim = new AtomicBoolean(false);
    private final AtomicBoolean destroyed = new AtomicBoolean(false);
    private final OcrBinder binder = new OcrBinder();
    private OcrEngine engine;

    @Override public void onCreate() {
        super.onCreate();
        engine = new OcrEngine(this);
        Log.i(TAG, "ocr-service created (lazy model load)");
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
            reclaimEngine("trim:" + level);
        }
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        reclaimEngine("low-memory");
    }

    @Override public void onDestroy() {
        destroyed.set(true);
        pendingReclaim.set(true);
        final OcrEngine target = engine;
        if (target != null && inFlight.compareAndSet(false, true)) {
            // 空闲时在短生命周期后台守护线程释放引擎，避免阻塞 :ocr 主线程。
            Thread closer = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        if (pendingReclaim.getAndSet(false)) {
                            target.close();
                            Log.i(TAG, "ocr-service reclaimed engine (destroy-async)");
                        }
                    } finally {
                        inFlight.set(false);
                    }
                }
            }, "FangSongOcrDestroy");
            closer.setDaemon(true);
            try {
                closer.start();
            } catch (Throwable t) {
                inFlight.set(false);
                Log.w(TAG, "ocr-service async destroy thread start failed: "
                        + t.getClass().getSimpleName());
            }
        } else if (target != null) {
            // 存在在途请求时立即返回主线程，由 finishInFlight() 在 Binder 线程完成后回收引擎。
            Log.i(TAG, "ocr-service deferred engine reclaim (destroy)");
        }
        Log.i(TAG, "ocr-service destroyed");
        super.onDestroy();
    }

    private void reclaimEngine(String reason) {
        if (engine == null) return;
        pendingReclaim.set(true);
        if (inFlight.compareAndSet(false, true)) {
            try {
                if (pendingReclaim.getAndSet(false)) {
                    engine.close();
                    Log.i(TAG, "ocr-service reclaimed engine (" + reason + ")");
                }
            } finally {
                inFlight.set(false);
            }
        } else {
            Log.i(TAG, "ocr-service deferred engine reclaim (" + reason + ")");
        }
    }

    private void finishInFlight() {
        try {
            if (pendingReclaim.getAndSet(false) && engine != null) {
                engine.close();
                Log.i(TAG, "ocr-service reclaimed engine (deferred)");
            }
        } finally {
            inFlight.set(false);
        }
        if (pendingReclaim.get() && inFlight.compareAndSet(false, true)) {
            try {
                if (pendingReclaim.getAndSet(false) && engine != null) {
                    engine.close();
                    Log.i(TAG, "ocr-service reclaimed engine (deferred)");
                }
            } finally {
                inFlight.set(false);
            }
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
}
