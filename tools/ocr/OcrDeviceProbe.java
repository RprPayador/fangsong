package com.ruisui.fangsong;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrCtcDecoder;
import com.ruisui.fangsong.core.OcrDictionary;
import com.ruisui.fangsong.core.OcrLineRenderer;
import com.ruisui.fangsong.core.OcrPreprocessor;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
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
        String apk = null, pgm = null;
        boolean legacy = false;
        for (int i = 0; i < args.length; i++) {
            if ("--apk".equals(args[i]) && i + 1 < args.length) apk = args[++i];
            else if ("--pgm".equals(args[i]) && i + 1 < args.length) pgm = args[++i];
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
        System.out.println(failures == 0 ? "PROBE_OK" : ("PROBE_FAIL count=" + failures));
        if (failures != 0) System.exit(1);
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
        System.out.println("PROBE synthetic ok text=" + text + " conf=" + fmt(r.confidence)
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
