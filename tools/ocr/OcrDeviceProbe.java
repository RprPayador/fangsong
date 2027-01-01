package com.ruisui.fangsong;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import com.ruisui.fangsong.core.ChineseLexicon;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrCtcDecoder;
import com.ruisui.fangsong.core.OcrDictionary;
import com.ruisui.fangsong.core.OcrIpcCodec;
import com.ruisui.fangsong.core.OcrLineRenderer;
import com.ruisui.fangsong.core.OcrModelCache;
import com.ruisui.fangsong.core.OcrPreprocessor;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResult;
import com.ruisui.fangsong.core.PageSemanticContext;
import com.ruisui.fangsong.core.SentenceCandidateRescorer;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Self-contained on-device probe for the :ocr code path. Runs on the tablet's
 * ART with the REAL ARM64 ONNX Runtime libraries extracted from the built APK,
 * the REAL model/dictionary assets from the same APK, the REAL OcrEngine and
 * the REAL core preprocessor/decoder. No install, no Notes, no user notes, no
 * network, no foreground component.
 *
 * Usage (see tools/ocr/run_device_probe.sh):
 *   dalvikvm -cp probe.dex com.ruisui.fangsong.OcrDeviceProbe --apk <apk> \
 *       [--pgm <gray.pgm>] [--legacy-shape]
 */
public final class OcrDeviceProbe {
    static int failures = 0;

    public static void main(String[] args) throws Exception {
        String apk = null, pgm = null, cacheDirArg = null;
        boolean legacy = false;
        for (int i = 0; i < args.length; i++) {
            if ("--apk".equals(args[i]) && i + 1 < args.length) apk = args[++i];
            else if ("--pgm".equals(args[i]) && i + 1 < args.length) pgm = args[++i];
            else if ("--cache-dir".equals(args[i]) && i + 1 < args.length) cacheDirArg = args[++i];
            else if ("--legacy-shape".equals(args[i])) legacy = true;
        }
        if (apk == null) { System.out.println("PROBE_FAIL missing --apk"); System.exit(2); }
        System.out.println("PROBE android=" + System.getProperty("java.vendor")
                + " arch=" + System.getProperty("os.arch"));
        final ZipFile zip = new ZipFile(apk);
        OcrEngine.AssetSource source = new OcrEngine.AssetSource() {
            @Override public byte[] read(String path) throws Exception {
                ZipEntry e = zip.getEntry("assets/" + path);
                if (e == null) throw new IllegalStateException("missing asset " + path);
                InputStream in = zip.getInputStream(e);
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    return bo.toByteArray();
                } finally { in.close(); }
            }
        };
        OcrEngine engine = new OcrEngine(source);
        long t0 = System.currentTimeMillis();
        engine.ensureLoaded();
        System.out.println("PROBE loaded ms=" + (System.currentTimeMillis() - t0));

        if (legacy) {
            // Reproduce the v116 defect exactly: tensor shape uses the unpadded
            // width while the preprocessed buffer is padded to a 32-multiple.
            byte[] model = source.read(OcrProtocol.MODEL_ASSET);
            byte[] dict = source.read(OcrProtocol.DICT_ASSET);
            OcrEngine legacyEngine = new OcrEngine(source);
            legacyEngine.ensureLoaded();
            List<Geom.Point> s = Arrays.asList(new Geom.Point(10, 10), new Geom.Point(80, 10),
                    new Geom.Point(45, 90));
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            strokes.add(s);
            LineImage img = OcrLineRenderer.render(strokes);
            int rw = OcrPreprocessor.resizedWidth(img.width, img.height);
            int padded = OcrPreprocessor.paddedWidth(rw);
            float[] in = OcrPreprocessor.preprocess(img.gray, img.width, img.height, rw);
            System.out.println("PROBE legacy input resizedW=" + rw + " padded=" + padded
                    + " floats=" + in.length);
            OrtEnvironment env = OrtEnvironment.getEnvironment("probe-legacy");
            OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
            try {
                OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(in),
                        new long[]{1L, 3L, OcrProtocol.INPUT_HEIGHT, rw});
                System.out.println("PROBE legacy UNEXPECTED_OK");
                t.close();
                failures++;
            } catch (Throwable t) {
                System.out.println("PROBE legacy expected failure: " + t.getClass().getSimpleName()
                        + ": " + t.getMessage());
            } finally {
                opts.close();
            }
        }

        try {
            runSynthetic(engine, zip, "卢玉倩");
            runSynthetic(engine, zip, "卢玉情");
            runSynthetic(engine, zip, "情");
            runSynthetic(engine, zip, "倩");
            runSynthetic(engine, zip, "事情");
            runSynthetic(engine, zip, "感情");
            runSynthetic(engine, zip, "倩影");
        } catch (Throwable t) {
            failures++;
            System.out.println("PROBE synthetic failed: " + t.getClass().getName() + ": " + t.getMessage());
        }

        if (pgm != null) {
            try {
                int[] wh = new int[2];
                byte[] gray = readPgm(new File(pgm), wh);
                long a = System.currentTimeMillis();
                OcrResult r = engine.recognize(gray, wh[0], wh[1]);
                System.out.println("PROBE pgm " + new File(pgm).getName() + " " + wh[0] + "x" + wh[1]
                        + " text=\"" + r.text + "\" conf=" + fmt(r.confidence)
                        + " ms=" + (System.currentTimeMillis() - a) + " chars=" + r.text.length());
                checkResultShape(r);
                if (r.text.length() == 0) failures++;
            } catch (Throwable t) {
                failures++;
                System.out.println("PROBE pgm failed: " + t.getClass().getName() + ": " + t.getMessage());
            }
        }
        try {
            runLmVerification(zip, cacheDirArg);
        } catch (Throwable t) {
            failures++;
            System.out.println("PROBE lm failed: " + t.getClass().getName() + ": " + t.getMessage());
            t.printStackTrace(System.out);
        }
        System.out.println(failures == 0 ? "PROBE_OK" : ("PROBE_FAIL count=" + failures));
        if (failures != 0) System.exit(1);
    }

    static void runLmVerification(final ZipFile zip, String cacheDirArg) throws Exception {
        final File cacheDir = cacheDirArg != null
                ? new File(cacheDirArg)
                : new File(System.getProperty("java.io.tmpdir", "/tmp"),
                        "fangsong-lm-probe-" + System.nanoTime());
        final boolean ownCacheDir = cacheDirArg == null;
        LmEngine.AssetSource lmSource = new LmEngine.AssetSource() {
            @Override public InputStream open(String path) throws Exception {
                ZipEntry e = zip.getEntry("assets/" + path);
                if (e == null) throw new IllegalStateException("missing asset " + path);
                return zip.getInputStream(e);
            }

            @Override public byte[] read(String path) throws Exception {
                InputStream in = open(path);
                try {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    return bo.toByteArray();
                } finally {
                    in.close();
                }
            }
        };

        long rssBefore = readVmRssKb();
        LmEngine lm = new LmEngine(lmSource, cacheDir);
        LmEngine lmWarm = null;
        try {
            long tLex0 = System.currentTimeMillis();
            ChineseLexicon lex = lm.ensureLexiconLoaded();
            long tLexMs = System.currentTimeMillis() - tLex0;
            if (lex == null || lex.size() != OcrProtocol.LM_LEXICON_ENTRIES) {
                throw new IllegalStateException("lexicon entries=" + (lex == null ? -1 : lex.size()));
            }
            System.out.println("PROBE_LM lexicon loaded entries=" + lex.size() + " ms=" + tLexMs);

            long tCold0 = System.currentTimeMillis();
            lm.ensureModelLoaded();
            long tColdMs = System.currentTimeMillis() - tCold0;
            long rssAfterLoad = readVmRssKb();
            if (!lm.isModelReady()) {
                throw new IllegalStateException("lm model not ready after ensureModelLoaded");
            }
            System.out.println("PROBE_LM cold_load ms=" + tColdMs
                    + " rss_before_kb=" + rssBefore + " rss_after_kb=" + rssAfterLoad
                    + " ep=CPU_t4_no_xnnpack");

            // 1. Protect valid proper noun 艾周围 against raw OCR 艾周国.
            verifyLmCase(lm, "艾周围", new String[]{"艾周围", "艾周国"},
                    syntheticOcr("艾周国", 0.96f), true,
                    Collections.<String>emptyList(), "艾周围", false, "protect_ai_zhou_wei");

            // 2. Repair 艾周国 -> 艾周围 when HWR cands[1]/OCR proposes 围.
            verifyLmCase(lm, "艾周国", new String[]{"艾周国", "艾周围"},
                    syntheticOcr("文周围", 0.90f), true,
                    Collections.<String>emptyList(), "艾周围", true, "repair_ai_zhou_wei");

            // 3. Whole-line MacBERT4CSC + Lexicon contextual repairs.
            SentenceCandidateRescorer.RescoreOutput sentOut = verifyLmCase(
                    lm, "今天艾周国的识别效果怎么详",
                    new String[]{"今天艾周国的识别效果怎么详", "今天艾周围的识别效果怎么样"},
                    null, false, Collections.<String>emptyList(),
                    "今天艾周围的识别效果怎么样", true, "sentence_whole_line");
            if (!sentOut.lmApplied || !sentOut.lexiconApplied) {
                throw new IllegalStateException("expected both lmApplied & lexiconApplied on whole sentence");
            }
            verifyLmCase(lm, "手写识另很好", new String[]{"手写识另很好", "手写识别很好"},
                    null, false, Collections.<String>emptyList(),
                    "手写识别很好", true, "csc_shibie");
            verifyLmCase(lm, "计算特证值矩阵", new String[]{"计算特证值矩阵", "计算特征值矩阵"},
                    null, false, Collections.<String>emptyList(),
                    "计算特征值矩阵", true, "csc_tezhengzhi");
            verifyLmCase(lm, "囚为下雨没去", new String[]{"囚为下雨没去", "因为下雨没去"},
                    null, false, Collections.<String>emptyList(),
                    "因为下雨没去", true, "csc_yinwei");

            // 4. Same-page PageSemanticContext cross-line extraction & consistency.
            PageSemanticContext pageCtx = new PageSemanticContext();
            pageCtx.recordConvertedText(1L, sentOut.text, lex, sentOut.extractedTerms);
            List<String> pageTerms = pageCtx.userDictionaryWords(1L);
            if (!pageTerms.contains("艾周围")) {
                throw new IllegalStateException("page context missing 艾周围: " + pageTerms);
            }
            verifyLmCase(lm, "艾周国", new String[]{"艾周国", "艾周围"},
                    null, false, pageTerms, "艾周围", true, "page_context_reuse");

            // 5. Warm cache hit test (reusing decompressed SHA-256 verified ONNX in cacheDir).
            lm.close();
            long rssAfterClose = readVmRssKb();
            long tWarm0 = System.currentTimeMillis();
            lmWarm = new LmEngine(lmSource, cacheDir);
            lmWarm.ensureLexiconLoaded();
            lmWarm.ensureModelLoaded();
            long tWarmMs = System.currentTimeMillis() - tWarm0;
            System.out.println("PROBE_LM warm_load ms=" + tWarmMs + " rss_after_close_kb=" + rssAfterClose);
            System.out.println("PROBE_LM_OK");
        } finally {
            try { lm.close(); } catch (Throwable ignored) {}
            if (lmWarm != null) try { lmWarm.close(); } catch (Throwable ignored) {}
            if (ownCacheDir) deleteTree(cacheDir);
        }
    }

    static SentenceCandidateRescorer.RescoreOutput verifyLmCase(
            LmEngine lm, String hwrText, String[] hwrCands, OcrResult ocr,
            boolean includeOcr, List<String> pageTerms, String expectText,
            boolean expectLmIfMulti, String label) {
        SentenceCandidateRescorer.CandidateSlot[] slots =
                SentenceCandidateRescorer.buildSlots(hwrText, hwrCands, ocr, includeOcr);
        OcrIpcCodec.RescoreRequest req = new OcrIpcCodec.RescoreRequest(
                hwrText, slots, pageTerms, OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS);
        long t0 = System.currentTimeMillis();
        SentenceCandidateRescorer.RescoreOutput out = lm.rescore(req);
        long ms = System.currentTimeMillis() - t0;
        if (!expectText.equals(out.text)) {
            failures++;
            System.out.println("PROBE_LM_MISMATCH case=" + label + " expect=" + expectText
                    + " got=" + out.text + " reason=" + out.reason);
        } else if (expectLmIfMulti && out.ambiguousCount > 0 && !out.lmApplied) {
            failures++;
            System.out.println("PROBE_LM_NO_LM case=" + label + " reason=" + out.reason);
        } else {
            System.out.println("PROBE_LM case=" + label + " out=" + out.text
                    + " changed=" + out.changed + " lex=" + out.lexiconApplied
                    + " lm=" + out.lmApplied + " delta=" + fmt(out.scoreDelta)
                    + " reason=" + out.reason + " ms=" + ms);
        }
        return out;
    }

    static OcrResult syntheticOcr(String text, float conf) {
        int n = text.length();
        float[] cc = new float[n];
        float[] cm = new float[n];
        float[] cs = new float[n];
        float[] ce = new float[n];
        for (int i = 0; i < n; i++) {
            cc[i] = conf;
            cm[i] = conf * 0.9f;
            cs[i] = (i + 0.1f) / (n + 0.2f);
            ce[i] = (i + 0.9f) / (n + 0.2f);
        }
        return new OcrResult(text, conf, cc, cm, cs, ce);
    }

    static long readVmRssKb() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/self/status"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("VmRSS:")) {
                    String num = line.replaceAll("[^0-9]", "");
                    if (!num.isEmpty()) return Long.parseLong(num);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) try { br.close(); } catch (Throwable ignored) {}
        }
        return -1L;
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteTree(c);
            }
        }
        f.setWritable(true, true);
        f.delete();
    }

    static String fmt(float v) {
        return String.format(java.util.Locale.US, "%.3f", v);
    }

    static void checkResultShape(OcrResult r) {
        if (r == null || r.text == null || r.text.length() == 0
                || r.text.length() > OcrProtocol.MAX_TEXT_CHARS
                || r.charConfidence.length != r.text.length()
                || r.charMargin.length != r.text.length()
                || r.charStartX.length != r.text.length()
                || r.charEndX.length != r.text.length()
                || Float.isNaN(r.confidence)) {
            failures++;
            System.out.println("PROBE shape FAIL: " + (r == null ? "null"
                    : "text=" + r.text.length() + " cc=" + r.charConfidence.length
                    + " cm=" + r.charMargin.length));
        }
    }

    static void runSynthetic(OcrEngine engine, ZipFile zip, String text) throws Exception {
        JSONObject root = glyphRoot(zip);
        ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
        float pitch = 125f;
        for (int ci = 0; ci < text.length(); ci++) {
            char ch = text.charAt(ci);
            JSONArray glyph = root.getJSONArray(String.valueOf(ch));
            for (int si = 0; si < glyph.length(); si++) {
                JSONArray stroke = glyph.getJSONArray(si);
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>();
                for (int pi = 0; pi < stroke.length(); pi++) {
                    Object item = stroke.get(pi);
                    if (!(item instanceof JSONArray)) continue;
                    JSONArray p = (JSONArray) item;
                    if (p.length() != 2 || !(p.opt(0) instanceof Number)) continue;
                    double x = p.getDouble(0), y = p.getDouble(1);
                    pts.add(new Geom.Point(ci * pitch + 10f + (float) (x / 1000.0 * 100.0),
                            20f + (float) ((1000.0 - y) / 1000.0 * 100.0)));
                }
                if (pts.size() >= 2) strokes.add(pts);
            }
        }
        LineImage image = OcrLineRenderer.render(strokes);
        if (image == null) throw new IllegalStateException("render failed");
        long t0 = System.currentTimeMillis();
        OcrResult r = engine.recognize(image.gray, image.width, image.height);
        long ms = System.currentTimeMillis() - t0;
        checkResultShape(r);
        if (!text.equals(r.text)) {
            failures++;
            System.out.println("PROBE synthetic MISMATCH expect=" + text + " got=" + r.text
                    + " conf=" + fmt(r.confidence) + " img=" + image.width + "x" + image.height);
            return;
        }
        if (!r.hasTopK()) {
            failures++;
            System.out.println("PROBE synthetic MISSING_TOPK text=" + text);
            return;
        }
        System.out.println("PROBE synthetic ok text=" + text + " conf=" + fmt(r.confidence)
                + " top0=" + r.topKChar(0, 0) + "(" + fmt(r.topKProb(0, 0)) + ")"
                + " img=" + image.width + "x" + image.height + " ms=" + ms);
    }

    static JSONObject glyphRoot(ZipFile zip) throws Exception {
        ZipEntry e = zip.getEntry("assets/glyphs.txt");
        InputStream in = new GZIPInputStream(zip.getInputStream(e));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new JSONObject(new String(bo.toByteArray(), "UTF-8"));
    }

    /** Reads binary PGM (P5), maxval 255. Mirrors the grayscale bytes the app passes. */
    static byte[] readPgm(File f, int[] wh) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) all.write(buf, 0, n);
            byte[] data = all.toByteArray();
            if (data.length < 10 || data[0] != 'P' || data[1] != '5') {
                throw new IllegalStateException("not P5 PGM");
            }
            int pos = 2;
            int[] vals = new int[3];
            int count = 0;
            while (count < 3) {
                while (pos < data.length && (data[pos] == ' ' || data[pos] == '\n'
                        || data[pos] == '\r' || data[pos] == '\t')) pos++;
                if (pos < data.length && data[pos] == '#') {
                    while (pos < data.length && data[pos] != '\n') pos++;
                    continue;
                }
                int start = pos;
                while (pos < data.length && data[pos] >= '0' && data[pos] <= '9') pos++;
                if (pos == start) throw new IllegalStateException("bad PGM header");
                vals[count++] = Integer.parseInt(new String(data, start, pos - start, "US-ASCII"));
            }
            if (data[pos] == '\r') pos++;
            if (data[pos] != '\n') throw new IllegalStateException("bad PGM header end");
            pos++;
            int w = vals[0], h = vals[1], max = vals[2];
            if (w <= 0 || h <= 0 || max != 255 || data.length - pos < w * h) {
                throw new IllegalStateException("bad PGM body");
            }
            wh[0] = w; wh[1] = h;
            byte[] gray = new byte[w * h];
            System.arraycopy(data, pos, gray, 0, w * h);
            return gray;
        } finally { in.close(); }
    }
}
