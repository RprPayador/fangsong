import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import com.ruisui.fangsong.core.Converter;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.LineImage;
import com.ruisui.fangsong.core.OcrCtcDecoder;
import com.ruisui.fangsong.core.OcrDictionary;
import com.ruisui.fangsong.core.OcrLineRenderer;
import com.ruisui.fangsong.core.OcrPreprocessor;
import com.ruisui.fangsong.core.OcrProtocol;
import com.ruisui.fangsong.core.OcrResponse;
import com.ruisui.fangsong.core.OcrResult;
import com.ruisui.fangsong.core.OcrTextAligner;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;

public final class OcrHostVerify {
    static OrtEnvironment env;
    static OrtSession session;
    static String inputName;
    static List<String> dict;
    static int failures = 0;

    public static void main(String[] args) throws Exception {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8"));
        String root = args[0];
        String fixtures = args[1];
        String specs = args[2];
        byte[] model = Files.readAllBytes(new File(new File(root, "assets"), OcrProtocol.MODEL_ASSET).toPath());
        if (model.length != OcrProtocol.MODEL_BYTES) throw new IllegalStateException("model size");
        byte[] dictBytes = Files.readAllBytes(new File(new File(root, "assets"), OcrProtocol.DICT_ASSET).toPath());
        dict = OcrDictionary.parse(new ByteArrayInputStream(dictBytes));
        if (dict.size() != OcrProtocol.DICT_ENTRIES) throw new IllegalStateException("dict size " + dict.size());
        env = OrtEnvironment.getEnvironment("fangsong-host");
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(2);
        opts.setInterOpNumThreads(1);
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        long t0 = System.currentTimeMillis();
        session = env.createSession(model, opts);
        inputName = session.getInputInfo().keySet().iterator().next();
        TensorInfo inInfo = (TensorInfo) session.getInputInfo().get(inputName).getInfo();
        TensorInfo outInfo = (TensorInfo) session.getOutputInfo().values().iterator().next().getInfo();
        System.out.println("MODEL loaded " + OcrProtocol.MODEL_VERSION + " bytes=" + model.length
                + " dict=" + dict.size() + " inShape=" + Arrays.toString(inInfo.getShape())
                + " outShape=" + Arrays.toString(outInfo.getShape())
                + " outDim=" + outInfo.getShape()[2]
                + " loadMs=" + (System.currentTimeMillis() - t0));
        if (outInfo.getShape()[2] != OcrProtocol.OUTPUT_DIM) throw new IllegalStateException("output dim mismatch");

        File fx = new File(fixtures);
        File[] imgs = fx.listFiles();
        if (imgs != null) {
            Arrays.sort(imgs, (a, b) -> a.getName().compareTo(b.getName()));
            for (File f : imgs) {
                String n = f.getName();
                if (!(n.endsWith(".png") || n.endsWith(".jpg"))) continue;
                if (n.startsWith("cb_F")) continue;
                BufferedImage bi = ImageIO.read(f);
                byte[] g2 = toGray(bi);
                long start = System.currentTimeMillis();
                OcrResult r = recognize(g2, bi.getWidth(), bi.getHeight());
                long ms = System.currentTimeMillis() - start;
                StringBuilder perChar = new StringBuilder();
                for (int i = 0; i < r.text.length(); i++) {
                    if (i > 0) perChar.append(' ');
                    perChar.append(String.format(java.util.Locale.US, "%s(p=%.3f,m=%.3f,x=%.3f-%.3f)",
                            r.text.charAt(i), r.charConfidence[i],
                            i < r.charMargin.length ? r.charMargin[i] : Float.NaN,
                            r.charStartX[i], r.charEndX[i]));
                }
                System.out.println("IMAGE " + n + " " + bi.getWidth() + "x" + bi.getHeight()
                        + " text=\"" + r.text + "\" conf=" + fmt(r.confidence)
                        + " T=" + r.charConfidence.length + " ms=" + ms
                        + "\n    perChar " + perChar);
            }
        }
        // Real sample with an explicitly SIMULATED stroke map: the jpg has no
        // Samsung HWR per-stroke ranges, so we project three equal thirds of the
        // ink bbox as three "characters". This proves the aligner accepts the
        // confident character (倩) and refuses the weak one (卢) on real model
        // output; it is NOT a real HWR mapping.
        File lq = new File(fx, "cb_luyuqian.jpg");
        if (lq.isFile()) {
            BufferedImage bi = ImageIO.read(lq);
            byte[] g = toGray(bi);
            OcrResult r = recognize(g, bi.getWidth(), bi.getHeight());
            LineImage img = OcrLineRenderer.render(simulatedThirds(bi));
            int inkLeft = 0, inkRight = 0;
            int[] cols = inkColumns(bi);
            inkLeft = cols[0];
            inkRight = cols[1];
            ArrayList<List<Geom.Point>> sim = simulatedThirds(bi);
            Converter.Recognition hwr = new Converter.Recognition();
            hwr.text = "卢玉清";
            hwr.start = new int[]{0, 1, 2};
            hwr.end = new int[]{0, 1, 2};
            OcrTextAligner.Result al = OcrTextAligner.align(hwr, sim, OcrResponse.ok(r), img);
            StringBuilder acc = new StringBuilder();
            for (int i = 0; i < al.accepted.length; i++) {
                acc.append(al.accepted[i] ? "1" : "0");
            }
            System.out.println("REALSAMPLE cb_luyuqian.jpg ocr=\"" + r.text + "\" conf="
                    + fmt(r.confidence) + " hwr(simulated)=卢玉清 aligned=\""
                    + al.recognition.text + "\" applied=" + al.applied
                    + " reason=" + al.reason + " changed=" + al.changed
                    + " accepted=" + acc
                    + " (stroke map is SIMULATED, not real Samsung HWR)");
            // Reverse direction: HWR already said 情, OCR says 倩 -> must become 倩.
            Converter.Recognition hwrQing = new Converter.Recognition();
            hwrQing.text = "卢玉情";
            hwrQing.start = new int[]{0, 1, 2};
            hwrQing.end = new int[]{0, 1, 2};
            OcrTextAligner.Result rev = OcrTextAligner.align(hwrQing, sim, OcrResponse.ok(r), img);
            System.out.println("REALSAMPLE reverse hwr(simulated)=卢玉情 aligned=\""
                    + rev.recognition.text + "\" applied=" + rev.applied
                    + " reason=" + rev.reason + " changed=" + rev.changed
                    + " (same real OCR output)");
            // Negative: an OCR text that does NOT contain 倩 must not invent it.
            OcrResult fake = new OcrResult("卢玉清", r.confidence,
                    r.charConfidence.clone(), r.charMargin.clone(),
                    r.charStartX.clone(), r.charEndX.clone());
            OcrTextAligner.Result neg = OcrTextAligner.align(hwrQing, sim, OcrResponse.ok(fake), img);
            System.out.println("REALSAMPLE negative ocr=\"卢玉清\" aligned=\""
                    + neg.recognition.text + "\" applied=" + neg.applied
                    + " reason=" + neg.reason + " (must not write 情 as 倩)");
        }

        File sp = new File(specs);
        File[] specFiles = sp.listFiles();
        if (specFiles != null) {
            Arrays.sort(specFiles, (a, b) -> a.getName().compareTo(b.getName()));
            for (File sf : specFiles) {
                if (!sf.getName().endsWith(".spec")) continue;
                runSpec(sf);
            }
        }
        System.out.println(failures == 0 ? "HOST_VERIFY_OK" : ("HOST_VERIFY_FAILED " + failures));
        if (failures != 0) System.exit(1);
    }

    static String fmt(float v) { return String.format(java.util.Locale.US, "%.3f", v); }

    static OcrResult recognize(byte[] gray, int w, int h) throws Exception {
        int rw = OcrPreprocessor.resizedWidth(w, h);
        int padded = OcrPreprocessor.paddedWidth(rw);
        float[] input = OcrPreprocessor.preprocess(gray, w, h, rw);
        OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input),
                new long[]{1L, 3L, OcrProtocol.INPUT_HEIGHT, padded});
        OrtSession.Result res = session.run(Collections.singletonMap(inputName, tensor));
        try {
            OnnxTensor out = (OnnxTensor) res.get(0);
            TensorInfo info = (TensorInfo) out.getInfo();
            long[] shape = info.getShape();
            int T = (int) shape[1];
            int C = (int) shape[2];
            FloatBuffer fb = out.getFloatBuffer();
            fb.position(0);
            float[] logits = new float[T * C];
            fb.get(logits);
            return OcrCtcDecoder.decode(logits, T, C, dict);
        } finally {
            res.close();
            tensor.close();
        }
    }

    static byte[] toGray(BufferedImage bi) {
        int w = bi.getWidth(), h = bi.getHeight();
        byte[] g = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = bi.getRGB(x, y);
                int r = (rgb >> 16) & 0xff, gg = (rgb >> 8) & 0xff, b = rgb & 0xff;
                g[y * w + x] = (byte) ((r * 299 + gg * 587 + b * 114) / 1000);
            }
        }
        return g;
    }

    static byte[] readGray(File f) throws Exception {
        return toGray(ImageIO.read(f));
    }

    /** Three equal vertical thirds of the ink bbox, one stroke per third. */
    static ArrayList<List<Geom.Point>> simulatedThirds(BufferedImage bi) {
        int[] cols = inkColumns(bi);
        int[] rows = inkRows(bi);
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        float w = cols[1] - cols[0];
        for (int i = 0; i < 3; i++) {
            float x0 = cols[0] + w * i / 3f;
            float x1 = cols[0] + w * (i + 1) / 3f;
            ArrayList<Geom.Point> st = new ArrayList<Geom.Point>();
            st.add(new Geom.Point(x0 + 2f, rows[0] + 2f));
            st.add(new Geom.Point(x1 - 2f, rows[0] + 2f));
            st.add(new Geom.Point((x0 + x1) / 2f, rows[1] - 2f));
            out.add(st);
        }
        return out;
    }

    static int[] inkColumns(BufferedImage bi) {
        int min = bi.getWidth(), max = -1;
        for (int y = 0; y < bi.getHeight(); y++) {
            for (int x = 0; x < bi.getWidth(); x++) {
                int rgb = bi.getRGB(x, y);
                int l = (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587
                        + (rgb & 0xff) * 114) / 1000;
                if (l < 200) { if (x < min) min = x; if (x > max) max = x; }
            }
        }
        return new int[]{min, max + 1};
    }

    static int[] inkRows(BufferedImage bi) {
        int min = bi.getHeight(), max = -1;
        for (int y = 0; y < bi.getHeight(); y++) {
            for (int x = 0; x < bi.getWidth(); x++) {
                int rgb = bi.getRGB(x, y);
                int l = (((rgb >> 16) & 0xff) * 299 + ((rgb >> 8) & 0xff) * 587
                        + (rgb & 0xff) * 114) / 1000;
                if (l < 200) { if (y < min) min = y; if (y > max) max = y; }
            }
        }
        return new int[]{min, max + 1};
    }

    static void runSpec(File sf) throws Exception {
        String name = "", render = "", hwrText = "";
        ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
        ArrayList<int[]> ranges = new ArrayList<int[]>();
        BufferedReader br = new BufferedReader(new FileReader(sf));
        String line;
        while ((line = br.readLine()) != null) {
            if (line.startsWith("NAME ")) name = line.substring(5);
            else if (line.startsWith("RENDER ")) render = line.substring(7);
            else if (line.startsWith("HWR ")) hwrText = line.substring(4);
            else if (line.startsWith("STROKE ")) {
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>();
                for (String pair : line.substring(7).split(";")) {
                    String[] xy = pair.split(",");
                    if (xy.length == 2) pts.add(new Geom.Point(
                            Float.parseFloat(xy[0]), Float.parseFloat(xy[1])));
                }
                strokes.add(pts);
            } else if (line.startsWith("RANGE ")) {
                String[] p = line.substring(6).split(" ");
                ranges.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])});
            }
        }
        br.close();
        LineImage image = OcrLineRenderer.render(strokes);
        if (image == null) throw new IllegalStateException("render failed for " + name);
        long t0 = System.currentTimeMillis();
        OcrResult ocr = recognize(image.gray, image.width, image.height);
        long ms = System.currentTimeMillis() - t0;
        Converter.Recognition hwr = new Converter.Recognition();
        hwr.text = hwrText;
        hwr.candidates = new String[]{hwrText};
        hwr.start = new int[hwrText.length()];
        hwr.end = new int[hwrText.length()];
        for (int i = 0; i < hwrText.length(); i++) {
            hwr.start[i] = ranges.get(i)[0];
            hwr.end[i] = ranges.get(i)[1];
        }
        OcrTextAligner.Result aligned = OcrTextAligner.align(hwr, strokes, OcrResponse.ok(ocr), image);
        StringBuilder centers = new StringBuilder();
        float maxDev = 0f;
        if (ocr.charStartX.length == hwrText.length() && ranges.size() == hwrText.length()) {
            for (int i = 0; i < hwrText.length(); i++) {
                float oc = (ocr.charStartX[i] + ocr.charEndX[i]) * 0.5f;
                List<Geom.Point> sub = new ArrayList<Geom.Point>();
                for (int k = ranges.get(i)[0]; k <= ranges.get(i)[1]; k++) sub.addAll(strokes.get(k));
                Geom.Box b = Geom.bbox(sub);
                float hc = image.projectX(b.centerX());
                float dev = Math.abs(oc - hc);
                if (dev > maxDev) maxDev = dev;
                if (i > 0) centers.append(',');
                centers.append(String.format(java.util.Locale.US, "%.3f/%.3f", oc, hc));
            }
        }
        // "ok" means the merge produced exactly the rendered text. When OCR text
        // already equals HWR text the aligner correctly reports no_change.
        boolean ok = render.equals(ocr.text) && render.equals(aligned.recognition.text);
        if (!ok) failures++;
        System.out.println("SPEC " + name + " render=" + render + " hwr=" + hwrText
                + " ocr=\"" + ocr.text + "\" conf=" + fmt(ocr.confidence)
                + " ms=" + ms + " aligned=\"" + aligned.recognition.text
                + "\" applied=" + aligned.applied + " reason=" + aligned.reason
                + " changed=" + aligned.changed
                + " maxCenterDev=" + String.format(java.util.Locale.US, "%.3f", maxDev)
                + " centers(ocr/hwr)=" + centers + " ok=" + ok);
    }
}
