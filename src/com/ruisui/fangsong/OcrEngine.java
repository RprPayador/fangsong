package com.ruisui.fangsong;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import android.content.Context;
import android.util.Log;
import com.ruisui.fangsong.core.OcrCtcDecoder;
import com.ruisui.fangsong.core.OcrDictionary;
import com.ruisui.fangsong.core.OcrModelCache;
import com.ruisui.fangsong.core.OcrPreprocessor;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResult;
import com.ruisui.fangsong.core.OcrScratchBuffer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Lazy PP-OCRv5 Mobile text-line recognizer inside the module's own :ocr
 * process. Assets are read from the module APK only; SHA-256, byte length,
 * dictionary count and ONNX output dimension are verified before inference.
 * Production loads stream-verify the model into app-private cache and open the
 * session by file path so no 15.77 MiB Java heap array is allocated.
 * No network or off-device request is made.
 */
final class OcrEngine {
    private static final String TAG = "FangSong";
    /** A failed model load is retried after this cooldown, never cached forever. */
    static final long LOAD_RETRY_COOLDOWN_MS = 2000L;
    private static final String MODEL_CACHE_SUBDIR = "ocr_model_cache";
    private static final String MODEL_CACHE_FILE =
            "ppocrv5_" + OcrProtocol.MODEL_SHA256.substring(0, 16) + ".onnx";

    /** Where model/dictionary bytes come from: APK assets in production. */
    interface AssetSource {
        byte[] read(String path) throws Exception;
    }

    /** Streaming extension used by production APK asset loading. */
    interface StreamingAssetSource extends AssetSource {
        InputStream open(String path) throws Exception;
    }

    private static final class ContextAssets implements StreamingAssetSource {
        private static final int MAX_ASSET_BYTES = 24 * 1024 * 1024;
        private final Context ctx;
        ContextAssets(Context ctx) { this.ctx = ctx; }

        @Override public InputStream open(String path) throws Exception {
            return ctx.getAssets().open(path);
        }

        @Override public byte[] read(String path) throws Exception {
            InputStream in = null;
            try {
                in = open(path);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[OcrModelCache.STREAM_BUFFER_BYTES];
                int n;
                int total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_ASSET_BYTES) throw new IllegalStateException("asset too large");
                    bo.write(buf, 0, n);
                }
                return bo.toByteArray();
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private final AssetSource assets;
    private final File privateCacheDir;
    private final OcrScratchBuffer scratch = new OcrScratchBuffer();
    private OrtEnvironment env;
    private OrtSession session;
    private String inputName;
    private List<String> dict;
    private long lastFailureAtMs = -1L;
    private boolean loaded = false;
    private String lastError = "";

    OcrEngine(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        this.assets = new ContextAssets(app);
        this.privateCacheDir = resolvePrivateCacheDir(app);
    }

    /** Test/probe seam: reads the same asset paths from another source. */
    OcrEngine(AssetSource source) {
        this.assets = source;
        this.privateCacheDir = null;
    }

    private static File resolvePrivateCacheDir(Context app) {
        File base = null;
        try {
            base = app.getCodeCacheDir();
        } catch (Throwable ignored) {}
        if (base == null) {
            base = app.getCacheDir();
        }
        return base == null ? null : new File(base, MODEL_CACHE_SUBDIR);
    }

    private static void logInfo(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
            // Logging must never break recognition (for example in a host probe).
        }
    }

    private static void logWarn(String message) {
        try {
            Log.w(TAG, message);
        } catch (Throwable ignored) {}
    }

    /** Keeps diagnostics to a short printable ASCII category; never user data. */
    static String safeCategory(String text, int limit) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length() && sb.length() < limit; i++) {
            char c = text.charAt(i);
            if (c >= 0x20 && c <= 0x7e && c != '\n' && c != '\r') sb.append(c);
            else if (c == '\n' || c == '\r' || c == '\t') sb.append(' ');
            else sb.append('?');
        }
        return sb.toString().trim();
    }

    synchronized void ensureLoaded() throws Exception {
        if (loaded) return;
        long now = System.currentTimeMillis();
        if (lastFailureAtMs > 0 && now - lastFailureAtMs < LOAD_RETRY_COOLDOWN_MS) {
            throw new IllegalStateException(lastError);
        }
        long t0 = now;
        try {
            byte[] dictBytes = assets.read(OcrProtocol.DICT_ASSET);
            String dictSha = sha256Hex(dictBytes);
            if (!OcrProtocol.DICT_SHA256.equals(dictSha)) {
                throw new IllegalStateException("dict sha256 mismatch");
            }
            dict = OcrDictionary.parse(new ByteArrayInputStream(dictBytes));
            dictBytes = null;
            if (dict.size() != OcrProtocol.DICT_ENTRIES) {
                throw new IllegalStateException("dict size mismatch: " + dict.size());
            }
            env = OrtEnvironment.getEnvironment("fangsong-ocr");
            OrtSession.SessionOptions options = new OrtSession.SessionOptions();
            long modelByteCount = OcrProtocol.MODEL_BYTES;
            boolean cacheHit = false;
            try {
                options.setIntraOpNumThreads(2);
                options.setInterOpNumThreads(1);
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
                if (privateCacheDir != null && assets instanceof StreamingAssetSource) {
                    final StreamingAssetSource streamAssets = (StreamingAssetSource) assets;
                    OcrModelCache.VerifiedModel verified = OcrModelCache.ensureCachedModel(
                            privateCacheDir,
                            MODEL_CACHE_FILE,
                            OcrProtocol.MODEL_BYTES,
                            OcrProtocol.MODEL_SHA256,
                            new OcrModelCache.StreamOpener() {
                                @Override public InputStream open() throws Exception {
                                    return streamAssets.open(OcrProtocol.MODEL_ASSET);
                                }
                            });
                    String modelSha = verified.sha256;
                    if (!OcrProtocol.MODEL_SHA256.equals(modelSha)) {
                        throw new IllegalStateException("model sha256 mismatch");
                    }
                    modelByteCount = verified.byteCount;
                    cacheHit = verified.cacheHit;
                    String modelPath = verified.canonicalPath;
                    session = env.createSession(modelPath, options);
                } else {
                    byte[] modelBytes = assets.read(OcrProtocol.MODEL_ASSET);
                    try {
                        if (modelBytes == null || modelBytes.length != OcrProtocol.MODEL_BYTES) {
                            throw new IllegalStateException("model size mismatch: "
                                    + (modelBytes == null ? -1 : modelBytes.length));
                        }
                        String modelSha = sha256Hex(modelBytes);
                        if (!OcrProtocol.MODEL_SHA256.equals(modelSha)) {
                            throw new IllegalStateException("model sha256 mismatch");
                        }
                        modelByteCount = modelBytes.length;
                        session = env.createSession(modelBytes, options);
                    } finally {
                        modelBytes = null;
                    }
                }
            } finally {
                try { options.close(); } catch (Throwable ignored) {}
            }
            Map<String, NodeInfo> inputs = session.getInputInfo();
            Map<String, NodeInfo> outputs = session.getOutputInfo();
            if (inputs.size() != 1 || outputs.size() != 1) {
                throw new IllegalStateException("unexpected model io count");
            }
            inputName = inputs.keySet().iterator().next();
            TensorInfo inInfo = asTensor(inputs.get(inputName).getInfo());
            TensorInfo outInfo = asTensor(outputs.values().iterator().next().getInfo());
            long[] inShape = inInfo == null ? null : inInfo.getShape();
            long[] outShape = outInfo == null ? null : outInfo.getShape();
            if (inShape == null || inShape.length != 4 || inShape[1] != 3
                    || inShape[2] != OcrProtocol.INPUT_HEIGHT
                    || outShape == null || outShape.length != 3
                    || outShape[2] != OcrProtocol.OUTPUT_DIM) {
                throw new IllegalStateException("model shape mismatch in="
                        + (inShape == null ? "?" : java.util.Arrays.toString(inShape))
                        + " out=" + (outShape == null ? "?" : java.util.Arrays.toString(outShape)));
            }
            loaded = true;
            lastFailureAtMs = -1L;
            lastError = "";
            logInfo("ocr-engine loaded model=" + OcrProtocol.MODEL_VERSION
                    + " bytes=" + modelByteCount
                    + " cacheHit=" + cacheHit
                    + " dict=" + dict.size()
                    + " outDim=" + outShape[2]
                    + " ms=" + (System.currentTimeMillis() - t0));
            // A tiny dummy inference warms the runtime/JIT and validates the
            // exact preprocess->tensor->run->decode path before any real line.
            // Without it the first real line can take longer than the bounded
            // main-thread wait even though later lines are fast.
            try {
                byte[] blank = new byte[64 * 112];
                for (int i = 0; i < blank.length; i++) blank[i] = (byte) 255;
                recognize(blank, 64, 112);
                logInfo("ocr-engine warmed ms=" + (System.currentTimeMillis() - t0));
            } catch (Throwable warmError) {
                loaded = false;
                throw warmError;
            }
        } catch (Throwable t) {
            Throwable root = rootCause(t);
            lastError = "load failed: " + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + safeCategory(t.getMessage(), 120))
                    + (root != null && root != t ? " root=" + root.getClass().getSimpleName()
                            + (root.getMessage() == null ? ""
                                    : ": " + safeCategory(root.getMessage(), 120)) : "");
            lastFailureAtMs = System.currentTimeMillis();
            logWarn("ocr-engine " + lastError);
            closeQuietly();
            throw new IllegalStateException(lastError);
        }
    }

    private static Throwable rootCause(Throwable t) {
        Throwable cur = t;
        for (int i = 0; i < 8 && cur != null && cur.getCause() != null && cur.getCause() != cur; i++) {
            cur = cur.getCause();
        }
        return cur;
    }

    private static TensorInfo asTensor(Object v) {
        return v instanceof TensorInfo ? (TensorInfo) v : null;
    }

    synchronized OcrResult recognize(byte[] gray, int width, int height) throws Exception {
        ensureLoaded();
        long t0 = System.currentTimeMillis();
        int resizedW = OcrPreprocessor.resizedWidth(width, height);
        long[] shape = OcrPreprocessor.inputShape(resizedW);
        int paddedW = (int) shape[3];
        FloatBuffer buffer = OcrPreprocessor.preprocess(gray, width, height, resizedW, scratch);
        if (buffer.remaining() != 3 * OcrProtocol.INPUT_HEIGHT * paddedW || !buffer.isDirect()) {
            throw new IllegalStateException("preprocess size mismatch");
        }
        OnnxTensor tensor = null;
        OrtSession.Result result = null;
        try {
            tensor = OnnxTensor.createTensor(env, buffer, shape);
            result = session.run(Collections.singletonMap(inputName, tensor));
            OnnxValue value = result.get(0);
            if (!(value instanceof OnnxTensor)) {
                throw new IllegalStateException("model output is not a tensor");
            }
            OnnxTensor out = (OnnxTensor) value;
            TensorInfo info = out.getInfo() instanceof TensorInfo ? (TensorInfo) out.getInfo() : null;
            long[] outShape = info == null ? null : info.getShape();
            if (outShape == null || outShape.length != 3 || outShape[2] != OcrProtocol.OUTPUT_DIM) {
                throw new IllegalStateException("runtime output shape mismatch");
            }
            long rawTimeSteps = outShape[1];
            if (rawTimeSteps <= 0 || rawTimeSteps > OcrProtocol.MAX_TIME_STEPS) {
                throw new IllegalStateException("runtime output timeSteps out of bounds: " + rawTimeSteps);
            }
            int timeSteps = (int) rawTimeSteps;
            int classes = (int) outShape[2];
            long expected = rawTimeSteps * (long) classes;
            if (expected <= 0 || expected > Integer.MAX_VALUE) {
                throw new IllegalStateException("runtime output element count out of bounds: " + expected);
            }
            FloatBuffer fb = out.getFloatBuffer();
            if (fb == null) throw new IllegalStateException("output buffer unavailable");
            fb.position(0);
            if (fb.remaining() < expected) {
                throw new IllegalStateException("output element count mismatch");
            }
            OcrResult decoded = OcrCtcDecoder.decode(fb, timeSteps, classes, dict, scratch);
            logInfo("ocr-engine recognize w=" + width + " h=" + height
                    + " modelW=" + paddedW + " T=" + timeSteps
                    + " chars=" + decoded.text.length()
                    + " status=ok ms=" + (System.currentTimeMillis() - t0));
            return decoded;
        } finally {
            if (result != null) try { result.close(); } catch (Throwable ignored) {}
            if (tensor != null) try { tensor.close(); } catch (Throwable ignored) {}
        }
    }

    static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    synchronized void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (session != null) {
            try { session.close(); } catch (Throwable ignored) {}
            session = null;
        }
        dict = null;
        inputName = null;
        loaded = false;
        scratch.clear();
    }
}
