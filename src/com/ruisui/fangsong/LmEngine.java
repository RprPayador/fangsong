package com.ruisui.fangsong;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import android.content.Context;
import android.util.Log;
import com.ruisui.fangsong.core.BertWordPieceTokenizer;
import com.ruisui.fangsong.core.ChineseLexicon;
import com.ruisui.fangsong.core.Converter;
import com.ruisui.fangsong.core.MaskedLmScorer;
import com.ruisui.fangsong.core.OcrIpcCodec;
import com.ruisui.fangsong.core.OcrModelCache;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.SentenceCandidateRescorer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline neural LM + Chinese lexicon engine running strictly inside the
 * {@code :ocr} process.
 *
 * <ul>
 *   <li>Streams and verifies {@code assets/lm/macbert4csc_int8.onnx.gz}
 *       (both gzip SHA-256 and decompressed ONNX SHA-256) into app-private
 *       {@code getCodeCacheDir()/ocr_model_cache/} via {@link OcrModelCache},
 *       never touching external storage or loading 103 MB into Java heap.</li>
 *   <li>Uses {@code CPUExecutionProvider} ONLY ({@code OptLevel.ALL_OPT},
 *       {@code intraOpNumThreads=4}, {@code interOpNumThreads=1}). NEVER enables
 *       XNNPACK (which SIGSEGVs on {@code macbert4csc_int8.onnx} under ORT 1.19.2
 *       ARM64 on SM-X900).</li>
 *   <li>Never blocks IPC callers during cold model load: {@link #rescore} runs
 *       {@link ChineseLexicon} immediately (&lt; 1 ms) and attaches neural
 *       {@code [MASK]} log-probs only once background warmup has completed.</li>
 * </ul>
 */
final class LmEngine {
    private static final String TAG = "FangSong";
    private static final String MODEL_CACHE_SUBDIR = "ocr_model_cache";
    private static final String MODEL_CACHE_FILE =
            "macbert4csc_" + OcrProtocol.LM_MODEL_ONNX_SHA256.substring(0, 16) + ".onnx";
    private static final long LOAD_RETRY_COOLDOWN_MS = 3000L;

    interface AssetSource {
        InputStream open(String path) throws Exception;
        byte[] read(String path) throws Exception;
    }

    private static final class ContextAssets implements AssetSource {
        private static final int MAX_SMALL_ASSET_BYTES = 8 * 1024 * 1024;
        private final Context ctx;

        ContextAssets(Context ctx) {
            this.ctx = ctx;
        }

        @Override public InputStream open(String path) throws Exception {
            return ctx.getAssets().open(path);
        }

        @Override public byte[] read(String path) throws Exception {
            InputStream in = null;
            try {
                in = open(path);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[OcrModelCache.STREAM_BUFFER_BYTES];
                int total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_SMALL_ASSET_BYTES) {
                        throw new IllegalStateException("asset too large: " + path);
                    }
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
    private final Object lexiconLock = new Object();
    private final Object loadLock = new Object();
    private final Object inferLock = new Object();
    private final AtomicBoolean warming = new AtomicBoolean(false);

    private volatile ChineseLexicon lexicon;
    private volatile boolean lexiconFailed = false;
    private volatile boolean modelReady = false;
    private volatile boolean closed = false;

    private OrtEnvironment env;
    private OrtSession session;
    private BertWordPieceTokenizer tokenizer;
    private String inputIdsName = "input_ids";
    private String attentionMaskName = "attention_mask";
    private String tokenTypeIdsName = "token_type_ids";
    private int vocabSize = OcrProtocol.LM_VOCAB_ENTRIES;
    private long lastFailureAtMs = -1L;
    private String lastError = "";

    private final MaskedLmScorer readyScorer = new MaskedLmScorer() {
        @Override public float[][] scoreMaskedPositions(
                String visibleText, int[] maskedPositions, char[][] candidatesPerPosition)
                throws Exception {
            return scoreIfReady(visibleText, maskedPositions, candidatesPerPosition);
        }

        @Override public float[][][] scoreJointMaskedPairs(
                String visibleText, int[] pairStarts, char[][] candsAtFirst,
                char[][] candsAtSecond) throws Exception {
            return scoreJointPairsIfReady(visibleText, pairStarts, candsAtFirst, candsAtSecond);
        }

        @Override public List<CscProposal> proposeSemanticFixes(
                String visibleText, int[] suspectPositions) throws Exception {
            return proposeSemanticFixesIfReady(visibleText, suspectPositions);
        }
    };

    LmEngine(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        this.assets = new ContextAssets(app);
        this.privateCacheDir = resolvePrivateCacheDir(app);
    }

    /** Probe/test constructor allowing custom APK/asset sources and cache dir. */
    LmEngine(AssetSource source, File privateCacheDir) {
        this.assets = source;
        this.privateCacheDir = privateCacheDir;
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

    private static void logInfo(String msg) {
        try { Log.i(TAG, msg); } catch (Throwable ignored) {}
    }

    private static void logWarn(String msg) {
        try { Log.w(TAG, msg); } catch (Throwable ignored) {}
    }

    boolean isModelReady() {
        return modelReady && !closed;
    }

    ChineseLexicon ensureLexiconLoaded() {
        ChineseLexicon current = lexicon;
        if (current != null) return current;
        if (closed) return null;
        synchronized (lexiconLock) {
            if (lexicon != null) return lexicon;
            if (closed || lexiconFailed) return null;
            long t0 = System.currentTimeMillis();
            InputStream in = null;
            try {
                byte[] lexBytes = assets.read(OcrProtocol.LM_LEXICON_ASSET);
                String lexSha = sha256Hex(lexBytes);
                if (!OcrProtocol.LM_LEXICON_SHA256.equals(lexSha)) {
                    throw new IllegalStateException("lexicon sha256 mismatch");
                }
                in = new ByteArrayInputStream(lexBytes);
                lexBytes = null;
                ChineseLexicon loaded = ChineseLexicon.load(in);
                if (loaded.size() != OcrProtocol.LM_LEXICON_ENTRIES) {
                    throw new IllegalStateException("lexicon count mismatch: " + loaded.size());
                }
                lexicon = loaded;
                logInfo("lm-lexicon loaded entries=" + loaded.size()
                        + " ms=" + (System.currentTimeMillis() - t0));
                return loaded;
            } catch (Throwable t) {
                lexiconFailed = true;
                logWarn("lm-lexicon load failed: " + OcrEngine.safeCategory(
                        t.getClass().getSimpleName() + ": " + t.getMessage(), 120));
                return null;
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Triggers asynchronous background warmup of lexicon + MacBERT4CSC without blocking. */
    void warmUpAsync() {
        if (closed || (modelReady && lexicon != null)) return;
        if (!warming.compareAndSet(false, true)) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (closed) return;
                    ensureLexiconLoaded();
                    if (!closed) {
                        ensureModelLoaded();
                    }
                } catch (Throwable ignored) {
                    // Errors are already logged and bounded by cooldown.
                } finally {
                    warming.set(false);
                }
            }
        }, "FangSongLmWarmup");
        t.setDaemon(true);
        try {
            t.start();
        } catch (Throwable startErr) {
            warming.set(false);
            logWarn("lm-engine warmup thread failed: " + startErr.getClass().getSimpleName());
        }
    }

    /** Loads and warms MacBERT4CSC synchronously (used by background warmup and probes). */
    void ensureModelLoaded() throws Exception {
        if (modelReady) return;
        if (closed) throw new IllegalStateException("lm-engine closed");
        synchronized (loadLock) {
            if (modelReady) return;
            if (closed) throw new IllegalStateException("lm-engine closed");
            long now = System.currentTimeMillis();
            if (lastFailureAtMs > 0 && now - lastFailureAtMs < LOAD_RETRY_COOLDOWN_MS) {
                throw new IllegalStateException(lastError);
            }
            long t0 = now;
            OrtSession builtSession = null;
            try {
                byte[] vocabBytes = assets.read(OcrProtocol.LM_VOCAB_ASSET);
                String vocabSha = sha256Hex(vocabBytes);
                if (!OcrProtocol.LM_VOCAB_SHA256.equals(vocabSha)) {
                    throw new IllegalStateException("lm vocab sha256 mismatch");
                }
                BertWordPieceTokenizer builtTokenizer = BertWordPieceTokenizer.load(
                        new ByteArrayInputStream(vocabBytes));
                vocabBytes = null;
                if (builtTokenizer.vocabSize() != OcrProtocol.LM_VOCAB_ENTRIES) {
                    throw new IllegalStateException("lm vocab count mismatch: "
                            + builtTokenizer.vocabSize());
                }

                if (privateCacheDir == null) {
                    throw new IllegalStateException("private cache directory unavailable");
                }
                OcrModelCache.VerifiedModel verified = OcrModelCache.ensureCachedGzipModel(
                        privateCacheDir,
                        MODEL_CACHE_FILE,
                        OcrProtocol.LM_MODEL_GZ_BYTES,
                        OcrProtocol.LM_MODEL_GZ_SHA256,
                        OcrProtocol.LM_MODEL_ONNX_BYTES,
                        OcrProtocol.LM_MODEL_ONNX_SHA256,
                        new OcrModelCache.StreamOpener() {
                            @Override public InputStream open() throws Exception {
                                return assets.open(OcrProtocol.LM_MODEL_ASSET);
                            }
                        });
                if (!OcrProtocol.LM_MODEL_ONNX_SHA256.equals(verified.sha256)) {
                    throw new IllegalStateException("lm model sha256 mismatch");
                }
                String modelPath = verified.canonicalPath;

                OrtEnvironment ortEnv = OrtEnvironment.getEnvironment("fangsong-ocr");
                OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                try {
                    // CPUExecutionProvider ONLY: NEVER enable XNNPACK on macbert4csc_int8.onnx
                    // (verified SIGSEGV under ORT 1.19.2 ARM64 XNNPACK on SM-X900).
                    options.setIntraOpNumThreads(4);
                    options.setInterOpNumThreads(1);
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
                    builtSession = ortEnv.createSession(modelPath, options);
                } finally {
                    try { options.close(); } catch (Throwable ignored) {}
                }

                Map<String, NodeInfo> inputs = builtSession.getInputInfo();
                Map<String, NodeInfo> outputs = builtSession.getOutputInfo();
                if (inputs.size() < 3 || outputs.size() != 1) {
                    throw new IllegalStateException("unexpected lm io count");
                }
                TensorInfo outInfo = outputs.values().iterator().next().getInfo() instanceof TensorInfo
                        ? (TensorInfo) outputs.values().iterator().next().getInfo() : null;
                long[] outShape = outInfo == null ? null : outInfo.getShape();
                if (outShape == null || outShape.length != 3
                        || outShape[2] != OcrProtocol.LM_VOCAB_ENTRIES) {
                    throw new IllegalStateException("lm output shape mismatch");
                }

                // Warm up ORT buffers with one tiny dummy forward pass before publishing ready.
                runMaskedBatch(ortEnv, builtSession, builtTokenizer,
                        "input_ids", "attention_mask", "token_type_ids",
                        OcrProtocol.LM_VOCAB_ENTRIES,
                        new long[][]{{BertWordPieceTokenizer.CLS_ID, BertWordPieceTokenizer.MASK_ID,
                                BertWordPieceTokenizer.SEP_ID}},
                        new int[]{1}, new char[][]{{'的'}});

                synchronized (inferLock) {
                    if (closed) {
                        builtSession.close();
                        throw new IllegalStateException("lm-engine closed during load");
                    }
                    this.env = ortEnv;
                    this.session = builtSession;
                    this.tokenizer = builtTokenizer;
                    this.vocabSize = OcrProtocol.LM_VOCAB_ENTRIES;
                    this.modelReady = true;
                    builtSession = null;
                }
                lastFailureAtMs = -1L;
                lastError = "";
                logInfo("lm-engine loaded model=" + OcrProtocol.LM_MODEL_VERSION
                        + " bytes=" + verified.byteCount
                        + " cacheHit=" + verified.cacheHit
                        + " ep=CPU_t4 ms=" + (System.currentTimeMillis() - t0));
            } catch (Throwable t) {
                if (builtSession != null) {
                    try { builtSession.close(); } catch (Throwable ignored) {}
                }
                lastError = "lm load failed: " + OcrEngine.safeCategory(
                        t.getClass().getSimpleName() + ": " + t.getMessage(), 140);
                lastFailureAtMs = System.currentTimeMillis();
                logWarn(lastError);
                throw new IllegalStateException(lastError, t);
            }
        }
    }

    /**
     * Rescores a request immediately using {@link ChineseLexicon} and (when
     * warm) {@code MacBERT4CSC}. Never blocks waiting for cold model load.
     */
    SentenceCandidateRescorer.RescoreOutput rescore(OcrIpcCodec.RescoreRequest req) {
        ChineseLexicon lex = ensureLexiconLoaded();
        MaskedLmScorer scorer = isModelReady() ? readyScorer : null;
        return SentenceCandidateRescorer.rescore(
                req.baseVisible, req.slots, lex, scorer,
                req.pageTerms, req.maxAmbiguousLm);
    }

    float[][] scoreIfReady(String visibleText, int[] maskedPositions,
            char[][] candidatesPerPosition) {
        if (!modelReady || closed || visibleText == null || maskedPositions == null
                || candidatesPerPosition == null || maskedPositions.length == 0
                || maskedPositions.length != candidatesPerPosition.length) {
            return null;
        }
        synchronized (inferLock) {
            if (!modelReady || closed || session == null || tokenizer == null || env == null) {
                return null;
            }
            try {
                return scoreLocked(visibleText, maskedPositions, candidatesPerPosition);
            } catch (Throwable t) {
                logWarn("lm-engine infer failed: " + OcrEngine.safeCategory(
                        t.getClass().getSimpleName() + ": " + t.getMessage(), 120));
                return null;
            }
        }
    }

    private float[][] scoreLocked(String visibleText, int[] maskedPositions,
            char[][] candidatesPerPosition) throws Exception {
        int b = maskedPositions.length;
        int len = visibleText.length();
        int maxContent = OcrProtocol.MAX_LM_SEQ_LEN - 2;
        int winStart = 0;
        int winEnd = len;
        if (len > maxContent) {
            int minPos = len;
            int maxPos = 0;
            for (int i = 0; i < b; i++) {
                if (maskedPositions[i] < minPos) minPos = maskedPositions[i];
                if (maskedPositions[i] > maxPos) maxPos = maskedPositions[i];
            }
            int mid = (minPos + maxPos) / 2;
            winStart = Math.max(0, mid - maxContent / 2);
            winEnd = Math.min(len, winStart + maxContent);
            winStart = Math.max(0, winEnd - maxContent);
        }
        long[] baseIds = tokenizer.encodeVisibleSpan(visibleText, winStart, winEnd);
        int seqLen = baseIds.length;
        long[][] batchIds = new long[b][seqLen];
        int[] tokenPos = new int[b];
        for (int i = 0; i < b; i++) {
            System.arraycopy(baseIds, 0, batchIds[i], 0, seqLen);
            int rel = maskedPositions[i] - winStart;
            if (rel < 0 || rel >= winEnd - winStart) {
                return null;
            }
            int tp = rel + 1;
            batchIds[i][tp] = BertWordPieceTokenizer.MASK_ID;
            tokenPos[i] = tp;
        }

        try {
            return runMaskedBatch(env, session, tokenizer,
                    inputIdsName, attentionMaskName, tokenTypeIdsName,
                    vocabSize, batchIds, tokenPos, candidatesPerPosition);
        } catch (Throwable batchError) {
            if (b == 1) throw batchError;
            // Fallback to sequential [1, seqLen] runs if batched execution throws.
            float[][] out = new float[b][];
            for (int i = 0; i < b; i++) {
                float[][] single = runMaskedBatch(env, session, tokenizer,
                        inputIdsName, attentionMaskName, tokenTypeIdsName,
                        vocabSize, new long[][]{batchIds[i]}, new int[]{tokenPos[i]},
                        new char[][]{candidatesPerPosition[i]});
                out[i] = single[0];
            }
            return out;
        }
    }

    float[][][] scoreJointPairsIfReady(String visibleText, int[] pairStarts,
            char[][] candsAtFirst, char[][] candsAtSecond) {
        if (!modelReady || closed || visibleText == null || pairStarts == null
                || candsAtFirst == null || candsAtSecond == null || pairStarts.length == 0
                || pairStarts.length != candsAtFirst.length
                || pairStarts.length != candsAtSecond.length) {
            return null;
        }
        synchronized (inferLock) {
            if (!modelReady || closed || session == null || tokenizer == null || env == null) {
                return null;
            }
            try {
                return scoreJointPairsLocked(visibleText, pairStarts, candsAtFirst, candsAtSecond);
            } catch (Throwable t) {
                logWarn("lm-engine joint-pair infer failed: " + OcrEngine.safeCategory(
                        t.getClass().getSimpleName() + ": " + t.getMessage(), 120));
                return null;
            }
        }
    }

    private float[][][] scoreJointPairsLocked(String visibleText, int[] pairStarts,
            char[][] candsAtFirst, char[][] candsAtSecond) throws Exception {
        int b = pairStarts.length;
        int len = visibleText.length();
        int maxContent = OcrProtocol.MAX_LM_SEQ_LEN - 2;
        int winStart = 0;
        int winEnd = len;
        if (len > maxContent) {
            int minPos = len;
            int maxPos = 0;
            for (int i = 0; i < b; i++) {
                if (pairStarts[i] < minPos) minPos = pairStarts[i];
                if (pairStarts[i] + 1 > maxPos) maxPos = pairStarts[i] + 1;
            }
            int mid = (minPos + maxPos) / 2;
            winStart = Math.max(0, mid - maxContent / 2);
            winEnd = Math.min(len, winStart + maxContent);
            winStart = Math.max(0, winEnd - maxContent);
        }
        long[] baseIds = tokenizer.encodeVisibleSpan(visibleText, winStart, winEnd);
        int seqLen = baseIds.length;
        long[][] batchIds = new long[b][seqLen];
        int[] tp1 = new int[b];
        int[] tp2 = new int[b];
        for (int i = 0; i < b; i++) {
            System.arraycopy(baseIds, 0, batchIds[i], 0, seqLen);
            int rel0 = pairStarts[i] - winStart;
            int rel1 = rel0 + 1;
            if (rel0 < 0 || rel1 >= winEnd - winStart) return null;
            tp1[i] = rel0 + 1;
            tp2[i] = rel1 + 1;
            batchIds[i][tp1[i]] = BertWordPieceTokenizer.MASK_ID;
            batchIds[i][tp2[i]] = BertWordPieceTokenizer.MASK_ID;
        }
        try {
            return runJointPairsBatch(env, session, tokenizer,
                    inputIdsName, attentionMaskName, tokenTypeIdsName,
                    vocabSize, batchIds, tp1, tp2, candsAtFirst, candsAtSecond);
        } catch (Throwable batchError) {
            if (b == 1) throw batchError;
            float[][][] out = new float[b][][];
            for (int i = 0; i < b; i++) {
                float[][][] single = runJointPairsBatch(env, session, tokenizer,
                        inputIdsName, attentionMaskName, tokenTypeIdsName,
                        vocabSize, new long[][]{batchIds[i]}, new int[]{tp1[i]}, new int[]{tp2[i]},
                        new char[][]{candsAtFirst[i]}, new char[][]{candsAtSecond[i]});
                out[i] = single[0];
            }
            return out;
        }
    }

    private static float[][][] runJointPairsBatch(OrtEnvironment env, OrtSession session,
            BertWordPieceTokenizer tokenizer, String inputIdsName, String attentionMaskName,
            String tokenTypeIdsName, int vocabSize, long[][] batchIds, int[] tp1, int[] tp2,
            char[][] candsAtFirst, char[][] candsAtSecond) throws Exception {
        int b = batchIds.length;
        int seqLen = batchIds[0].length;
        int total = b * seqLen;
        long[] shape = new long[]{b, seqLen};
        LongBuffer idsBuf = allocDirectLong(total);
        LongBuffer maskBuf = allocDirectLong(total);
        LongBuffer typeBuf = allocDirectLong(total);
        for (int i = 0; i < b; i++) {
            for (int j = 0; j < seqLen; j++) {
                idsBuf.put(batchIds[i][j]);
                maskBuf.put(1L);
                typeBuf.put(0L);
            }
        }
        idsBuf.flip();
        maskBuf.flip();
        typeBuf.flip();

        OnnxTensor idsTensor = null;
        OnnxTensor maskTensor = null;
        OnnxTensor typeTensor = null;
        OrtSession.Result result = null;
        try {
            idsTensor = OnnxTensor.createTensor(env, idsBuf, shape);
            maskTensor = OnnxTensor.createTensor(env, maskBuf, shape);
            typeTensor = OnnxTensor.createTensor(env, typeBuf, shape);
            Map<String, OnnxTensor> inputs = new HashMap<String, OnnxTensor>(4);
            inputs.put(inputIdsName, idsTensor);
            inputs.put(attentionMaskName, maskTensor);
            inputs.put(tokenTypeIdsName, typeTensor);
            result = session.run(inputs);
            OnnxValue val = result.get(0);
            if (!(val instanceof OnnxTensor)) {
                throw new IllegalStateException("lm output is not a tensor");
            }
            OnnxTensor outTensor = (OnnxTensor) val;
            FloatBuffer fb = outTensor.getFloatBuffer();
            if (fb == null) throw new IllegalStateException("lm output buffer unavailable");
            long needed = (long) b * seqLen * vocabSize;
            fb.position(0);
            if (fb.remaining() < needed) {
                throw new IllegalStateException("lm output element count mismatch");
            }
            float[][][] out = new float[b][2][];
            float[] rowLogits = new float[vocabSize];
            for (int i = 0; i < b; i++) {
                out[i][0] = extractCandidateLogProbs(fb, (i * seqLen + tp1[i]) * vocabSize,
                        rowLogits, vocabSize, tokenizer, candsAtFirst[i]);
                out[i][1] = extractCandidateLogProbs(fb, (i * seqLen + tp2[i]) * vocabSize,
                        rowLogits, vocabSize, tokenizer, candsAtSecond[i]);
            }
            return out;
        } finally {
            if (result != null) try { result.close(); } catch (Throwable ignored) {}
            if (idsTensor != null) try { idsTensor.close(); } catch (Throwable ignored) {}
            if (maskTensor != null) try { maskTensor.close(); } catch (Throwable ignored) {}
            if (typeTensor != null) try { typeTensor.close(); } catch (Throwable ignored) {}
        }
    }

    private static float[] extractCandidateLogProbs(FloatBuffer fb, int offset,
            float[] rowLogits, int vocabSize, BertWordPieceTokenizer tokenizer, char[] cands) {
        FloatBuffer slice = fb.duplicate();
        slice.position(offset);
        slice.get(rowLogits, 0, vocabSize);
        float logZ = logSumExp(rowLogits, vocabSize);
        float[] scores = new float[cands.length];
        for (int c = 0; c < cands.length; c++) {
            int tid = tokenizer.charTokenId(cands[c]);
            if (tid == BertWordPieceTokenizer.UNK_ID || tid < 0 || tid >= vocabSize) {
                scores[c] = SentenceCandidateRescorer.MIN_LM_LOG_PROB;
            } else {
                scores[c] = SentenceCandidateRescorer.clampLmLogProb(rowLogits[tid] - logZ);
            }
        }
        return scores;
    }

    List<MaskedLmScorer.CscProposal> proposeSemanticFixesIfReady(
            String visibleText, int[] suspectPositions) {
        if (!modelReady || closed || visibleText == null || suspectPositions == null
                || suspectPositions.length == 0) {
            return Collections.emptyList();
        }
        synchronized (inferLock) {
            if (!modelReady || closed || session == null || tokenizer == null || env == null) {
                return Collections.emptyList();
            }
            try {
                return proposeSemanticFixesLocked(visibleText, suspectPositions);
            } catch (Throwable t) {
                logWarn("lm-engine csc propose failed: " + OcrEngine.safeCategory(
                        t.getClass().getSimpleName() + ": " + t.getMessage(), 120));
                return Collections.emptyList();
            }
        }
    }

    private List<MaskedLmScorer.CscProposal> proposeSemanticFixesLocked(
            String visibleText, int[] suspectPositions) throws Exception {
        int len = visibleText.length();
        int maxContent = OcrProtocol.MAX_LM_SEQ_LEN - 2;
        int winStart = 0;
        int winEnd = Math.min(len, maxContent);
        long[] baseIds = tokenizer.encodeVisibleSpan(visibleText, winStart, winEnd);
        int seqLen = baseIds.length;
        long[] shape = new long[]{1L, seqLen};
        LongBuffer idsBuf = allocDirectLong(seqLen);
        LongBuffer maskBuf = allocDirectLong(seqLen);
        LongBuffer typeBuf = allocDirectLong(seqLen);
        for (int j = 0; j < seqLen; j++) {
            idsBuf.put(baseIds[j]);
            maskBuf.put(1L);
            typeBuf.put(0L);
        }
        idsBuf.flip();
        maskBuf.flip();
        typeBuf.flip();

        OnnxTensor idsTensor = null;
        OnnxTensor maskTensor = null;
        OnnxTensor typeTensor = null;
        OrtSession.Result result = null;
        try {
            idsTensor = OnnxTensor.createTensor(env, idsBuf, shape);
            maskTensor = OnnxTensor.createTensor(env, maskBuf, shape);
            typeTensor = OnnxTensor.createTensor(env, typeBuf, shape);
            Map<String, OnnxTensor> inputs = new HashMap<String, OnnxTensor>(4);
            inputs.put(inputIdsName, idsTensor);
            inputs.put(attentionMaskName, maskTensor);
            inputs.put(tokenTypeIdsName, typeTensor);
            result = session.run(inputs);
            OnnxValue val = result.get(0);
            if (!(val instanceof OnnxTensor)) return Collections.emptyList();
            FloatBuffer fb = ((OnnxTensor) val).getFloatBuffer();
            if (fb == null) return Collections.emptyList();
            fb.position(0);
            if (fb.remaining() < (long) seqLen * vocabSize) return Collections.emptyList();

            float[] rowLogits = new float[vocabSize];
            ArrayList<MaskedLmScorer.CscProposal> out =
                    new ArrayList<MaskedLmScorer.CscProposal>();
            for (int i = 0; i < suspectPositions.length; i++) {
                int pos = suspectPositions[i];
                if (pos < winStart || pos >= winEnd) continue;
                int tp = (pos - winStart) + 1;
                FloatBuffer slice = fb.duplicate();
                slice.position(tp * vocabSize);
                slice.get(rowLogits, 0, vocabSize);
                float logZ = logSumExp(rowLogits, vocabSize);
                char origChar = visibleText.charAt(pos);
                int origId = tokenizer.charTokenId(origChar);
                float origProb = (origId >= 0 && origId < vocabSize
                        && origId != BertWordPieceTokenizer.UNK_ID)
                        ? (float) Math.exp(rowLogits[origId] - logZ) : 0f;
                if (origProb > SentenceCandidateRescorer.MAX_CSC_ORIG_PROB) continue;

                int bestId = -1;
                float bestLogit = Float.NEGATIVE_INFINITY;
                for (int tid = 0; tid < vocabSize; tid++) {
                    float lv = rowLogits[tid];
                    if (lv > bestLogit && !Float.isNaN(lv)) {
                        bestLogit = lv;
                        bestId = tid;
                    }
                }
                if (bestId < 0 || bestId == origId) continue;
                float bestProb = (float) Math.exp(bestLogit - logZ);
                if (bestProb < SentenceCandidateRescorer.MIN_CSC_PROPOSAL_PROB) continue;
                String tok = tokenizer.tokenAt(bestId);
                if (tok == null || tok.length() != 1) continue;
                char bestChar = tok.charAt(0);
                if (!Converter.isCjkChar(bestChar) || bestChar == origChar) continue;
                out.add(new MaskedLmScorer.CscProposal(pos, bestChar, bestProb, origProb));
            }
            return out;
        } finally {
            if (result != null) try { result.close(); } catch (Throwable ignored) {}
            if (idsTensor != null) try { idsTensor.close(); } catch (Throwable ignored) {}
            if (maskTensor != null) try { maskTensor.close(); } catch (Throwable ignored) {}
            if (typeTensor != null) try { typeTensor.close(); } catch (Throwable ignored) {}
        }
    }

    private static float[][] runMaskedBatch(OrtEnvironment env, OrtSession session,
            BertWordPieceTokenizer tokenizer, String inputIdsName, String attentionMaskName,
            String tokenTypeIdsName, int vocabSize, long[][] batchIds, int[] tokenPos,
            char[][] candidatesPerPosition) throws Exception {
        int b = batchIds.length;
        int seqLen = batchIds[0].length;
        int total = b * seqLen;
        long[] shape = new long[]{b, seqLen};

        LongBuffer idsBuf = allocDirectLong(total);
        LongBuffer maskBuf = allocDirectLong(total);
        LongBuffer typeBuf = allocDirectLong(total);
        for (int i = 0; i < b; i++) {
            for (int j = 0; j < seqLen; j++) {
                idsBuf.put(batchIds[i][j]);
                maskBuf.put(1L);
                typeBuf.put(0L);
            }
        }
        idsBuf.flip();
        maskBuf.flip();
        typeBuf.flip();

        OnnxTensor idsTensor = null;
        OnnxTensor maskTensor = null;
        OnnxTensor typeTensor = null;
        OrtSession.Result result = null;
        try {
            idsTensor = OnnxTensor.createTensor(env, idsBuf, shape);
            maskTensor = OnnxTensor.createTensor(env, maskBuf, shape);
            typeTensor = OnnxTensor.createTensor(env, typeBuf, shape);
            Map<String, OnnxTensor> inputs = new HashMap<String, OnnxTensor>(4);
            inputs.put(inputIdsName, idsTensor);
            inputs.put(attentionMaskName, maskTensor);
            inputs.put(tokenTypeIdsName, typeTensor);

            result = session.run(inputs);
            OnnxValue val = result.get(0);
            if (!(val instanceof OnnxTensor)) {
                throw new IllegalStateException("lm output is not a tensor");
            }
            OnnxTensor outTensor = (OnnxTensor) val;
            TensorInfo outInfo = outTensor.getInfo() instanceof TensorInfo
                    ? (TensorInfo) outTensor.getInfo() : null;
            long[] outShape = outInfo == null ? null : outInfo.getShape();
            if (outShape == null || outShape.length != 3
                    || outShape[0] != b || outShape[1] != seqLen || outShape[2] != vocabSize) {
                throw new IllegalStateException("lm runtime output shape mismatch");
            }
            FloatBuffer fb = outTensor.getFloatBuffer();
            if (fb == null) throw new IllegalStateException("lm output buffer unavailable");
            long needed = (long) b * seqLen * vocabSize;
            fb.position(0);
            if (fb.remaining() < needed) {
                throw new IllegalStateException("lm output element count mismatch");
            }

            float[][] scores = new float[b][];
            float[] rowLogits = new float[vocabSize];
            for (int i = 0; i < b; i++) {
                int offset = (i * seqLen + tokenPos[i]) * vocabSize;
                FloatBuffer slice = fb.duplicate();
                slice.position(offset);
                slice.get(rowLogits, 0, vocabSize);
                float logZ = logSumExp(rowLogits, vocabSize);
                char[] cands = candidatesPerPosition[i];
                scores[i] = new float[cands.length];
                for (int c = 0; c < cands.length; c++) {
                    int tid = tokenizer.charTokenId(cands[c]);
                    if (tid == BertWordPieceTokenizer.UNK_ID || tid < 0 || tid >= vocabSize) {
                        scores[i][c] = SentenceCandidateRescorer.MIN_LM_LOG_PROB;
                    } else {
                        float lp = rowLogits[tid] - logZ;
                        scores[i][c] = SentenceCandidateRescorer.clampLmLogProb(lp);
                    }
                }
            }
            return scores;
        } finally {
            if (result != null) try { result.close(); } catch (Throwable ignored) {}
            if (idsTensor != null) try { idsTensor.close(); } catch (Throwable ignored) {}
            if (maskTensor != null) try { maskTensor.close(); } catch (Throwable ignored) {}
            if (typeTensor != null) try { typeTensor.close(); } catch (Throwable ignored) {}
        }
    }

    private static float logSumExp(float[] logits, int n) {
        float max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            float v = logits[i];
            if (v > max && !Float.isNaN(v)) max = v;
        }
        if (Float.isInfinite(max)) return 0f;
        double sum = 0d;
        for (int i = 0; i < n; i++) {
            float v = logits[i];
            if (!Float.isNaN(v)) {
                sum += Math.exp(v - max);
            }
        }
        return (float) (max + Math.log(Math.max(1e-30d, sum)));
    }

    private static LongBuffer allocDirectLong(int count) {
        return ByteBuffer.allocateDirect(count * 8)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer();
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return OcrModelCache.toHex(md.digest(data));
    }

    /** Releases ONNX session native memory on idle timeout or memory trim. */
    void closeModel() {
        modelReady = false;
        synchronized (inferLock) {
            modelReady = false;
            if (session != null) {
                try { session.close(); } catch (Throwable ignored) {}
                session = null;
            }
            tokenizer = null;
        }
    }

    /** Releases all native and lexicon memory on service destruction. */
    void close() {
        closed = true;
        closeModel();
        lexicon = null;
    }
}
