package com.ruisui.fangsong;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PointF;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public class FangSongModule implements IXposedHookLoadPackage {
    static final String TAG = "FangSong: ";
    static final int VERSION = 12;
    static final Object lock = new Object();
    static Object page;
    static List<?> lastList;
    static boolean reg = false;
    static int lastLoggedSize = -1;
    static Context appCtx;
    static ClassLoader hostCl;

    // auto pipeline state
    static boolean autoEnabled = false;
    static boolean preferHanzi = false;
    static int autoBaseline = -1;
    static int lastSeenSize = -1;
    static int lastKnownSize = -1;
    static boolean modifying = false;
    static Handler mainHandler;
    static Runnable pendingTask;
    static final ArrayList<UndoEntry> undoStack = new ArrayList<UndoEntry>();

    static void log(String s) { XposedBridge.log(TAG + s); }
    static void logT(String s, Throwable t) { XposedBridge.log(TAG + s + ": " + t); }

    static void dumpMethods(String clsName, String filter) {
        try {
            Class<?> c = Class.forName(clsName, false, hostCl);
            StringBuilder sb = new StringBuilder("methods " + clsName + ":");
            for (Method m : c.getDeclaredMethods()) {
                if (filter != null && !m.getName().contains(filter)) continue;
                sb.append("\n  ").append(m.getReturnType().getSimpleName()).append(" ").append(m.getName()).append("(");
                Class<?>[] ps = m.getParameterTypes();
                for (int i = 0; i < ps.length; i++) { if (i > 0) sb.append(","); sb.append(ps[i].getSimpleName()); }
                sb.append(")");
            }
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                sb.append("\n  <init>(");
                Class<?>[] ps = k.getParameterTypes();
                for (int i = 0; i < ps.length; i++) { if (i > 0) sb.append(","); sb.append(ps[i].getSimpleName()); }
                sb.append(")");
            }
            log(sb.toString());
        } catch (Throwable t) { logT("dumpMethods " + clsName, t); }
    }

    // ---------- stroke helpers ----------

    static Class<?> strokeClass() throws Exception {
        return Class.forName("com.samsung.android.sdk.pen.document.SpenObjectStroke", false, hostCl);
    }
    static Class<?> baseClass() throws Exception {
        return Class.forName("com.samsung.android.sdk.pen.document.SpenObjectBase", false, hostCl);
    }

    static RectF bboxOf(List<Object> objs, Class<?> sc) throws Exception {
        RectF box = new RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE);
        for (Object o : objs) {
            PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
            if (pts == null) continue;
            for (PointF q : pts) {
                if (q.x < box.left) box.left = q.x;
                if (q.x > box.right) box.right = q.x;
                if (q.y < box.top) box.top = q.y;
                if (q.y > box.bottom) box.bottom = q.y;
            }
        }
        if (box.left == Float.MAX_VALUE) { box.set(0, 0, 0, 0); }
        return box;
    }

    static float pathLength(PointF[] pts) {
        if (pts == null || pts.length < 2) return 0;
        float len = 0;
        for (int i = 1; i < pts.length; i++) {
            len += (float) Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y);
        }
        return len;
    }

    static boolean isMarkerStroke(Object o, Class<?> sc) {
        try {
            PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
            if (pts == null || pts.length < 2) return true;
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (PointF q : pts) {
                minX = Math.min(minX, q.x); maxX = Math.max(maxX, q.x);
                minY = Math.min(minY, q.y); maxY = Math.max(maxY, q.y);
            }
            float w = maxX - minX, h = maxY - minY;
            float longest = Math.max(w, h), shortest = Math.max(1f, Math.min(w, h));
            float aspect = longest / shortest;
            float len = pathLength(pts);
            float chord = (float) Math.hypot(pts[0].x - pts[pts.length - 1].x, pts[0].y - pts[pts.length - 1].y);
            // tiny dot / speck
            if (longest < 10f) return true;
            // very long nearly straight thin line: underline, arrow shaft, cross-out
            if (longest > 350f && aspect > 4.5f && chord / Math.max(1f, len) > 0.94f) return true;
            // closed loop: circle/ellipse annotation (but not a normal multi-stroke character)
            if (longest > 120f && chord < 0.22f * longest && aspect > 0.55f && aspect < 1.8f && len > 2.2f * longest) return true;
            return false;
        } catch (Throwable t) { logT("isMarkerStroke", t); return false; }
    }

    static String describeStrokes(List<Object> objs, Class<?> sc) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < objs.size(); i++) {
                Object o = objs.get(i);
                PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
                RectF b = bboxOf(java.util.Collections.singletonList(o), sc);
                sb.append("[").append(i).append(" n=").append(pts.length)
                  .append(" b=").append(Math.round(b.left)).append(",").append(Math.round(b.top))
                  .append("-").append(Math.round(b.right)).append(",").append(Math.round(b.bottom))
                  .append(" mark=").append(isMarkerStroke(o, sc)).append("] ");
            }
            return sb.toString();
        } catch (Throwable t) { return "describe fail " + t; }
    }

    // ---------- recognizer ----------

    static Object recObj;
    static Method recAddStroke, recClear, recRecognize, recSetLang, recClose;

    static Object getRecognizer() throws Exception {
        if (recObj != null) return recObj;
        Class<?> rc = Class.forName("com.samsung.android.sdk.pen.recogengine.SpenHwrTextRecognizer", false, hostCl);
        Constructor<?> k = rc.getDeclaredConstructor(Context.class, boolean.class);
        k.setAccessible(true);
        recObj = k.newInstance(appCtx, false);
        recSetLang = rc.getMethod("setLanguage", String.class);
        try { recSetLang.invoke(recObj, "zh_CN"); log("recog: setLanguage zh_CN"); }
        catch (Throwable t) {
            try { recSetLang.invoke(recObj, "en_US"); log("recog: setLanguage en_US"); } catch (Throwable t2) { logT("recog setLang", t2); }
        }
        recClear = rc.getMethod("clearStrokes");
        recRecognize = rc.getMethod("recognize");
        recAddStroke = rc.getMethod("addStroke", strokeClass());
        return recObj;
    }

    static class RecogOutcome {
        String text = "";
        String[] candidates = new String[0];
        int[] charStart; // per-character stroke start index, -1 unknown
        int[] charEnd;
    }

    static RecogOutcome recognizeStrokes(List<Object> strokes) throws Exception {
        RecogOutcome out = new RecogOutcome();
        Object rec = getRecognizer();
        recClear.invoke(rec);
        int added = 0;
        for (Object o : strokes) {
            try { recAddStroke.invoke(rec, o); added++; } catch (Throwable t) { logT("recog addStroke", t); }
        }
        if (added == 0) return out;
        Object res = recRecognize.invoke(rec);
        if (res == null) { log("recog: null result"); return out; }
        String[] cands = (String[]) res.getClass().getMethod("getCandidates").invoke(res);
        out.candidates = cands == null ? new String[0] : cands;
        if (out.candidates.length > 0 && out.candidates[0] != null) out.text = out.candidates[0].trim();
        StringBuilder sb = new StringBuilder("recog: added=" + added + " text=\"" + out.text + "\" top=");
        for (int i = 0; i < Math.min(4, out.candidates.length); i++) {
            String c = out.candidates[i];
            sb.append("[").append(i).append("]=").append(c == null ? "null" : c.replace("\n", "\\n")).append(" ");
        }
        if (out.text.length() > 0) {
            out.charStart = new int[out.text.length()];
            out.charEnd = new int[out.text.length()];
            Method gs = res.getClass().getMethod("getStartStrokeIndex", int.class);
            Method ge = res.getClass().getMethod("getEndStrokeIndex", int.class);
            StringBuilder map = new StringBuilder(" map=");
            for (int ci = 0; ci < out.text.length(); ci++) {
                int s = -1, e = -1;
                try { s = (Integer) gs.invoke(res, ci); } catch (Throwable t) {}
                try { e = (Integer) ge.invoke(res, ci); } catch (Throwable t) {}
                out.charStart[ci] = s;
                out.charEnd[ci] = e;
                map.append(ci).append(":").append(out.text.charAt(ci)).append("=").append(s).append("-").append(e).append(" ");
            }
            sb.append(map);
        }
        log(sb.toString());
        return out;
    }

    // ---------- medians / glyph generation ----------

    static JSONObject medians;
    static void loadMedians() throws Exception {
        if (medians != null) return;
        long t0 = System.currentTimeMillis();
        Context mod = appCtx.createPackageContext("com.ruisui.fangsong", 2);
        InputStream in = new GZIPInputStream(mod.getAssets().open("medians.txt"));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        medians = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
        log("medians loaded " + medians.length() + " in " + (System.currentTimeMillis() - t0) + "ms");
    }

    static boolean hasGlyph(String ch) {
        if (medians == null) return false;
        JSONArray meds = medians.optJSONArray(ch);
        return meds != null && meds.length() > 0;
    }

    // Convert one median polyline (in 1024 y-up space) into a stroke in cell rect.
    static Object buildGlyphStroke(JSONArray med, RectF cell, int color, float basePen, String penName, Class<?> sc) throws Exception {
        // parse
        ArrayList<float[]> raw = new ArrayList<float[]>();
        for (int k = 0; k < med.length(); k++) {
            JSONArray p = med.getJSONArray(k);
            raw.add(new float[]{ p.getInt(0), p.getInt(1) });
        }
        if (raw.size() == 0) return null;
        // Chaikin smoothing (2 passes) for rounder Song/FangSong curves
        ArrayList<float[]> smooth = raw;
        for (int pass = 0; pass < 2; pass++) {
            if (smooth.size() < 3) break;
            ArrayList<float[]> next = new ArrayList<float[]>();
            next.add(smooth.get(0));
            for (int k = 0; k + 1 < smooth.size(); k++) {
                float[] a = smooth.get(k), c = smooth.get(k + 1);
                next.add(new float[]{ a[0] * 0.75f + c[0] * 0.25f, a[1] * 0.75f + c[1] * 0.25f });
                next.add(new float[]{ a[0] * 0.25f + c[0] * 0.75f, a[1] * 0.25f + c[1] * 0.75f });
            }
            next.add(smooth.get(smooth.size() - 1));
            smooth = next;
        }
        float size = Math.max(cell.width(), cell.height());
        if (size < 12f) size = 12f;
        float scale = size / 1024f;
        float ox = cell.left + (cell.width() - size) / 2f;
        float oy = cell.top + (cell.height() - size) / 2f;
        // densify to ~13 glyph units per point
        ArrayList<PointF> pts = new ArrayList<PointF>();
        ArrayList<Float> pros = new ArrayList<Float>();
        float spacing = 13f;
        for (int k = 0; k + 1 < smooth.size(); k++) {
            float[] a = smooth.get(k), c = smooth.get(k + 1);
            float dx = Math.abs(c[0] - a[0]), dy = Math.abs(c[1] - a[1]);
            int sub = Math.max(1, (int) Math.ceil(Math.max(dx, dy) / spacing));
            for (int s = 0; s < sub; s++) {
                float t = s / (float) sub;
                float mx = a[0] + (c[0] - a[0]) * t;
                float my = a[1] + (c[1] - a[1]) * t;
                pts.add(new PointF(ox + mx * scale, oy + (1024f - my) * scale));
                pros.add(0f);
            }
        }
        float[] last = smooth.get(smooth.size() - 1);
        pts.add(new PointF(ox + last[0] * scale, oy + (1024f - last[1]) * scale));
        pros.add(0f);
        if (pts.size() < 2) return null;
        int n = pts.size();
        float[] pres = new float[n];
        int[] ts = new int[n];
        for (int k = 0; k < n; k++) {
            float t = k / (float) (n - 1);
            float pr;
            if (t < 0.12f) pr = 0.42f + (t / 0.12f) * 0.43f;          // 起笔
            else if (t > 0.86f) pr = 0.85f - ((t - 0.86f) / 0.14f) * 0.5f; // 收笔
            else pr = 0.85f;
            pres[k] = pr;
            ts[k] = k * 10;
        }
        PointF[] arr = pts.toArray(new PointF[0]);
        Object ns = sc.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                .newInstance(penName, arr, pres, ts);
        sc.getMethod("setColor", int.class).invoke(ns, color);
        // FangSong weight: vertical thick, horizontal thin, diagonal medium
        float dxs = smooth.get(smooth.size() - 1)[0] - smooth.get(0)[0];
        float dys = smooth.get(smooth.size() - 1)[1] - smooth.get(0)[1];
        float adx = Math.abs(dxs), ady = Math.abs(dys);
        float factor;
        if (adx + ady < 35f) factor = 1.9f;                 // dot
        else if (ady > adx * 1.6f) factor = 2.2f;           // vertical
        else if (adx > ady * 1.8f) factor = 0.95f;          // horizontal
        else factor = 1.35f;                                // diagonal
        sc.getMethod("setPenSize", float.class).invoke(ns, basePen * factor);
        return ns;
    }

    // Generate glyph strokes for one character inside cell
    static void appendGlyph(String ch, RectF cell, int color, float basePen, String penName, Class<?> sc, ArrayList<Object> out) throws Exception {
        JSONArray meds = medians.optJSONArray(ch);
        if (meds == null) return;
        for (int si = 0; si < meds.length(); si++) {
            JSONArray med = meds.getJSONArray(si);
            Object ns = buildGlyphStroke(med, cell, color, basePen, penName, sc);
            if (ns != null) out.add(ns);
        }
    }

    // ---------- undo ----------

    static class StrokeData {
        String penName; int color; float penSize;
        PointF[] pts; float[] pres; int[] ts;

        static StrokeData from(Object o, Class<?> sc) throws Exception {
            StrokeData d = new StrokeData();
            d.penName = (String) sc.getMethod("getPenName").invoke(o);
            d.color = (Integer) sc.getMethod("getColor").invoke(o);
            d.penSize = (Float) sc.getMethod("getPenSize").invoke(o);
            PointF[] p = (PointF[]) sc.getMethod("getPoints").invoke(o);
            d.pts = new PointF[p.length];
            for (int i = 0; i < p.length; i++) d.pts[i] = new PointF(p[i].x, p[i].y);
            d.pres = (float[]) sc.getMethod("getPressures").invoke(o);
            if (d.pres != null) d.pres = d.pres.clone();
            d.ts = (int[]) sc.getMethod("getTimeStamps").invoke(o);
            if (d.ts != null) d.ts = d.ts.clone();
            return d;
        }

        Object build(Class<?> sc) throws Exception {
            if (pres == null) pres = new float[pts.length];
            if (ts == null) { ts = new int[pts.length]; for (int i = 0; i < ts.length; i++) ts[i] = i * 10; }
            Object ns = sc.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                    .newInstance(penName, pts, pres, ts);
            sc.getMethod("setColor", int.class).invoke(ns, color);
            sc.getMethod("setPenSize", float.class).invoke(ns, penSize);
            return ns;
        }
    }

    static class UndoEntry {
        ArrayList<StrokeData> originals = new ArrayList<StrokeData>();
        ArrayList<Object> added = new ArrayList<Object>();
    }

    static void pushUndo(List<Object> removed, List<Object> added, Class<?> sc) {
        try {
            UndoEntry e = new UndoEntry();
            for (Object o : removed) e.originals.add(StrokeData.from(o, sc));
            e.added.addAll(added);
            undoStack.add(e);
            while (undoStack.size() > 5) undoStack.remove(0);
        } catch (Throwable t) { logT("pushUndo", t); }
    }

    static void doUndo() {
        if (page == null || undoStack.isEmpty()) { log("undo: nothing"); return; }
        try {
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            UndoEntry e = undoStack.remove(undoStack.size() - 1);
            synchronized (lock) {
                modifying = true;
                try {
                    for (Object a : e.added) {
                        try { page.getClass().getMethod("removeObject", bc).invoke(page, a); } catch (Throwable t) { logT("undo remove", t); }
                    }
                    int restored = 0;
                    for (StrokeData d : e.originals) {
                        try {
                            Object ns = d.build(sc);
                            page.getClass().getMethod("appendObject", bc).invoke(page, ns);
                            restored++;
                        } catch (Throwable t) { logT("undo append", t); }
                    }
                    log("undo: removedAdded=" + e.added.size() + " restored=" + restored);
                    autoBaseline = -1; lastSeenSize = -1;
                } finally { modifying = false; }
            }
        } catch (Throwable t) { logT("doUndo", t); }
    }

    // ---------- replacement ----------

    // Convert strokes[range] given explicit text, cell strategy fallback equal spacing
    static int replaceGroup(List<Object> group, String text, RecogOutcome outcome, int color, float basePen, String penName, Class<?> sc, Class<?> bc, RectF box) throws Exception {
        loadMedians();
        boolean useCharBoxes = outcome != null && outcome.charStart != null && outcome.charStart.length == text.length();
        ArrayList<Object> newStrokes = new ArrayList<Object>();
        if (useCharBoxes) {
            int gsz = group.size();
            for (int ci = 0; ci < text.length(); ci++) {
                String ch = String.valueOf(text.charAt(ci));
                if (!hasGlyph(ch)) continue;
                int s = outcome.charStart[ci], e = outcome.charEnd[ci];
                RectF cell;
                if (s >= 0 && e >= s && e < gsz) {
                    ArrayList<Object> sub = new ArrayList<Object>();
                    for (int k = s; k <= e; k++) sub.add(group.get(k));
                    RectF cb = bboxOf(sub, sc);
                    float side = Math.max(cb.width(), cb.height());
                    if (side < 12f) side = 12f;
                    float cx = cb.centerX(), cy = cb.centerY();
                    cell = new RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f);
                } else {
                    cell = null;
                }
                if (cell != null) appendGlyph(ch, cell, color, basePen, penName, sc, newStrokes);
            }
        }
        boolean any = !newStrokes.isEmpty();
        if (!any) {
            // fallback equal layout across box
            int len = text.length();
            float H = box.height(); if (H < 10f) H = 120f;
            float W = Math.max(box.width(), 10f);
            float cell = Math.min(H, W / Math.max(1, len));
            if (cell < 24f) cell = 24f;
            float totalW = cell * len;
            float startX = box.centerX() - totalW / 2f;
            if (startX < 30f) startX = 30f;
            // don't overflow typical page
            float maxRight = Math.max(box.right + 30f, 2940f);
            if (startX + totalW > maxRight) startX = Math.max(30f, maxRight - totalW);
            float top = box.centerY() - cell / 2f;
            for (int ci = 0; ci < len; ci++) {
                String ch = String.valueOf(text.charAt(ci));
                if (!hasGlyph(ch)) continue;
                RectF cellR = new RectF(startX + ci * cell, top, startX + (ci + 1) * cell, top + cell);
                appendGlyph(ch, cellR, color, basePen, penName, sc, newStrokes);
            }
        }
        if (newStrokes.isEmpty()) {
            log("replace: no glyph produced for \"" + text + "\" -> keep handwriting");
            return 0;
        }
        // remove originals and append
        for (Object o : group) {
            try { page.getClass().getMethod("removeObject", bc).invoke(page, o); } catch (Throwable t) { logT("remove", t); }
        }
        int made = 0;
        for (Object ns : newStrokes) {
            try { page.getClass().getMethod("appendObject", bc).invoke(page, ns); made++; }
            catch (Throwable t) { logT("append", t); }
        }
        pushUndo(group, newStrokes, sc);
        log("replace: \"" + text + "\" removed=" + group.size() + " made=" + made + " box="
                + Math.round(box.left) + "," + Math.round(box.top) + "," + Math.round(box.right) + "," + Math.round(box.bottom));
        return made;
    }

    static void doFangSong(String text) {
        if (lastList == null || lastList.isEmpty() || page == null) { log("fangsong: no page/strokes"); return; }
        try {
            loadMedians();
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            synchronized (lock) {
                modifying = true;
                try {
                    ArrayList<Object> group = new ArrayList<Object>();
                    for (Object o : lastList) group.add(o);
                    Object first = group.get(0);
                    int color = (Integer) sc.getMethod("getColor").invoke(first);
                    float penSize = (Float) sc.getMethod("getPenSize").invoke(first);
                    String penName = (String) sc.getMethod("getPenName").invoke(first);
                    RectF box = bboxOf(group, sc);
                    int made = replaceGroup(group, text, null, color, penSize, penName, sc, bc, box);
                    int n = lastKnownSize;
                    if (n > 0 && made > 0) { lastKnownSize = n - group.size() + made; autoBaseline = lastKnownSize; lastSeenSize = lastKnownSize; }
                } finally { modifying = false; }
            }
        } catch (Throwable t) { logT("doFangSong", t); }
    }

    static boolean fullGlyphCoverage(String text) {
        int need = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) continue;
            need++;
            if (!hasGlyph(String.valueOf(ch))) return false;
        }
        return need > 0;
    }

    static boolean containsCjk(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= 0x4E00 && ch <= 0x9FFF) return true;
        }
        return false;
    }

    // Auto process newly added strokes (debounced 0.5s after pen lift)
    static void processNewGroup(boolean force) {
        if (!autoEnabled && !force) return;
        if (page == null || lastList == null) return;
        int n = lastList.size();
        if (autoBaseline < 0) { autoBaseline = n; lastSeenSize = n; return; }
        if (n <= autoBaseline) { lastSeenSize = n; return; }
        if (n != lastSeenSize) return; // newer strokes arrived; next timer will handle
        ArrayList<Object> all = new ArrayList<Object>();
        try {
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            synchronized (lock) {
                modifying = true;
                try {
                    for (int i = autoBaseline; i < n; i++) all.add(lastList.get(i));
                    // split marker strokes out, keep them untouched
                    ArrayList<Object> cand = new ArrayList<Object>();
                    for (Object o : all) if (!isMarkerStroke(o, sc)) cand.add(o);
                    log("auto: new=" + all.size() + " cand=" + cand.size() + " -> " + describeStrokes(all, sc));
                    if (cand.isEmpty()) { log("auto: all marker strokes, skip"); autoBaseline = n; return; }
                    // recognition
                    RecogOutcome out;
                    try { out = recognizeStrokes(cand); }
                    catch (Throwable t) { logT("auto recognize", t); autoBaseline = n; return; }
                    String text = out.text;
                    if (text == null || text.length() == 0) { log("auto: empty recognition, skip"); autoBaseline = n; return; }
                    if (preferHanzi && out.candidates != null) {
                        for (int ci = 0; ci < Math.min(4, out.candidates.length); ci++) {
                            String c = out.candidates[ci];
                            if (c == null) continue;
                            c = c.trim();
                            if (c.length() == 0) continue;
                            if (fullGlyphCoverage(c) && containsCjk(c)) { text = c; break; }
                        }
                    }
                    // convertibility / non-text filtering
                    int need = 0, ok = 0;
                    for (int i = 0; i < text.length(); i++) {
                        char ch = text.charAt(i);
                        if (Character.isWhitespace(ch)) continue;
                        need++;
                        if (hasGlyph(String.valueOf(ch))) ok++;
                    }
                    if (need == 0 || ok == 0) { log("auto: unsupported text \"" + text + "\", skip"); autoBaseline = n; return; }
                    if (ok < need) { log("auto: partial glyph coverage " + ok + "/" + need + " for \"" + text + "\", skip"); autoBaseline = n; return; }
                    // style from last stroke
                    Object ref = cand.get(cand.size() - 1);
                    int color = (Integer) sc.getMethod("getColor").invoke(ref);
                    float penSize = (Float) sc.getMethod("getPenSize").invoke(ref);
                    String penName = (String) sc.getMethod("getPenName").invoke(ref);
                    RectF box = bboxOf(cand, sc);
                    int made = replaceGroup(cand, text, out, color, penSize, penName, sc, bc, box);
                    if (made > 0) {
                        int newSize = n - cand.size() + made;
                        lastKnownSize = newSize;
                        autoBaseline = newSize;
                        lastSeenSize = newSize;
                    } else {
                        autoBaseline = n;
                    }
                } finally { modifying = false; }
            }
        } catch (Throwable t) { logT("processNewGroup", t); autoBaseline = n; }
    }

    static void scheduleAuto(long delayMs) {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        if (pendingTask != null) mainHandler.removeCallbacks(pendingTask);
        pendingTask = new Runnable() {
            @Override public void run() {
                pendingTask = null;
                try { processNewGroup(false); } catch (Throwable t) { logT("auto run", t); }
            }
        };
        mainHandler.postDelayed(pendingTask, delayMs);
    }

    // ---------- formula (probe / experiment) ----------

    static void doFormula() {
        if (lastList == null || lastList.isEmpty()) { log("formula: no strokes"); return; }
        try {
            Class<?> sc = strokeClass();
            ArrayList<ArrayList<PointF>> strokes = new ArrayList<ArrayList<PointF>>();
            for (Object o : lastList) {
                PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
                ArrayList<PointF> one = new ArrayList<PointF>();
                for (PointF q : pts) one.add(new PointF(q.x, q.y));
                strokes.add(one);
            }
            // model path probe: try common locations / SpenIMathManager
            String modelPath = null;
            try {
                Class<?> mgr = Class.forName("com.samsung.android.sdk.pen.recoguifeature.math.SpenIMathManager", false, hostCl);
                log("formula: SpenIMathManager=" + mgr);
                // try find an implementation in notes classloader? skip for now
            } catch (Throwable t) { logT("formula mgr", t); }
            if (modelPath == null) {
                // probe app private asset copy and public paths
                String[] probes = {
                    appCtx.getFilesDir().getAbsolutePath() + "/hme_model.dat",
                    appCtx.getFilesDir().getAbsolutePath() + "/hme/document",
                    "/data/local/tmp/hme_model.dat"
                };
                for (String p : probes) {
                    if (new java.io.File(p).exists()) { modelPath = p; break; }
                }
            }
            log("formula: modelPath=" + modelPath + " strokes=" + strokes.size());
            if (modelPath == null) { log("formula: no model path yet"); return; }
            Class<?> hc = Class.forName("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRecognizerLatex", false, hostCl);
            Object h = hc.getConstructor(String.class).newInstance(modelPath);
            String latex = (String) hc.getMethod("recognize", ArrayList.class).invoke(h, strokes);
            log("formula: latex=" + latex);
            try { hc.getMethod("close").invoke(h); } catch (Throwable t) {}
        } catch (Throwable t) { logT("doFormula", t); }
    }

    static void doRecognize() {
        if (lastList == null || lastList.isEmpty()) { log("recog: no strokes"); return; }
        try {
            ArrayList<Object> all = new ArrayList<Object>();
            for (Object o : lastList) all.add(o);
            recognizeStrokes(all);
        } catch (Throwable t) { logT("doRecognize", t); }
    }

    // ---------- broadcast control ----------

    static void regReceiver() {
        try {
            Context ctx = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (ctx == null) return;
            appCtx = ctx;
            mainHandler = new Handler(Looper.getMainLooper());
            IntentFilter f = new IntentFilter("com.ruisui.fangsong.OP");
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    String op = i.getStringExtra("op");
                    log("bc op=" + op);
                    try {
                        if ("status".equals(op)) {
                            log("status: auto=" + autoEnabled + " preferHanzi=" + preferHanzi + " baseline=" + autoBaseline + " lastSeen=" + lastSeenSize
                                + " list=" + (lastList == null ? -1 : lastList.size()) + " page=" + (page != null) + " undo=" + undoStack.size());
                        }
                        if ("preferhanzi".equals(op)) {
                            preferHanzi = i.getBooleanExtra("on", true);
                            log("preferHanzi=" + preferHanzi);
                        }
                        if ("on".equals(op)) {
                            autoEnabled = true;
                            int n = lastList == null ? 0 : lastList.size();
                            autoBaseline = n; lastSeenSize = n; lastKnownSize = n;
                            log("auto ON baseline=" + n);
                        }
                        if ("off".equals(op)) {
                            autoEnabled = false;
                            if (pendingTask != null && mainHandler != null) { mainHandler.removeCallbacks(pendingTask); pendingTask = null; }
                            log("auto OFF");
                        }
                        if ("tryconvert".equals(op)) {
                            if (lastList == null || lastList.isEmpty()) { log("tryconvert: no strokes"); }
                            else {
                                synchronized (lock) {
                                    modifying = true;
                                    try {
                                        int oldBase = autoBaseline;
                                        autoBaseline = Math.max(0, lastList.size() - (i.getIntExtra("n", lastList.size())));
                                        lastSeenSize = lastList.size();
                                        processNewGroup(true);
                                        if (oldBase >= 0 && autoBaseline == oldBase) autoBaseline = oldBase;
                                    } finally { modifying = false; }
                                }
                            }
                        }
                        if ("undo".equals(op)) doUndo();
                        if ("size".equals(op) && lastList != null && !lastList.isEmpty()) {
                            Object o = lastList.get(lastList.size() - 1);
                            Method m = o.getClass().getMethod("setPenSize", float.class);
                            Object r = m.invoke(o, 8f);
                            log("setPenSize(8) -> " + r);
                        }
                        if ("color".equals(op) && lastList != null && !lastList.isEmpty()) {
                            Object o = lastList.get(0);
                            Method m = o.getClass().getMethod("setColor", int.class);
                            Object r = m.invoke(o, 0xFFFF0000);
                            log("setColor(red) -> " + r);
                        }
                        if ("redall".equals(op) && lastList != null) {
                            Method m = strokeClass().getMethod("setColor", int.class);
                            for (Object o : lastList) m.invoke(o, 0xFFFF0000);
                            log("redall -> " + lastList.size());
                        }
                        if ("info".equals(op) && lastList != null) {
                            log("info page=" + (page == null ? "null" : page.getClass().getName()) + " list=" + lastList.size());
                            for (int k = 0; k < Math.min(3, lastList.size()); k++) {
                                Object o = lastList.get(k);
                                Class<?> sc = o.getClass();
                                Object pts = sc.getMethod("getPoints").invoke(o);
                                log("obj[" + k + "] " + sc.getName() + " pen=" + sc.getMethod("getPenName").invoke(o)
                                    + " size=" + sc.getMethod("getPenSize").invoke(o)
                                    + " color=" + sc.getMethod("getColor").invoke(o)
                                    + " tool=" + sc.getMethod("getToolType").invoke(o)
                                    + " pts=" + java.lang.reflect.Array.getLength(pts));
                            }
                        }
                        if ("methods".equals(op)) {
                            String filter = i.getStringExtra("filter");
                            dumpMethods("com.samsung.android.sdk.pen.worddoc.SpenWPage", filter);
                            dumpMethods("com.samsung.android.sdk.pen.document.SpenObjectStroke", filter);
                            dumpMethods("com.samsung.android.sdk.pen.recogengine.SpenHwrTextRecognizer", filter);
                            dumpMethods("com.samsung.android.sdk.pen.recogengine.SpenHwrTextRecognizer$Result", filter);
                            dumpMethods("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRecognizerLatex", filter);
                            dumpMethods("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRenderer", filter);
                        }
                        if ("shift".equals(op) && lastList != null && !lastList.isEmpty()) {
                            Object o = lastList.get(lastList.size() - 1);
                            Class<?> sc = strokeClass();
                            PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
                            float[] pr = (float[]) sc.getMethod("getPressures").invoke(o);
                            int[] ts = (int[]) sc.getMethod("getTimeStamps").invoke(o);
                            float dx = i.getFloatExtra("dx", 100f);
                            float dy = i.getFloatExtra("dy", 0f);
                            log("shift before first=" + pts[0].x + "," + pts[0].y + " n=" + pts.length);
                            for (PointF q : pts) { q.x += dx; q.y += dy; }
                            sc.getMethod("setPoints", PointF[].class, float[].class, int[].class).invoke(o, pts, pr, ts);
                            log("shift done");
                        }
                        if ("line".equals(op) && lastList != null && !lastList.isEmpty()) {
                            Object o = lastList.get(lastList.size() - 1);
                            Class<?> sc = strokeClass();
                            PointF[] old = (PointF[]) sc.getMethod("getPoints").invoke(o);
                            if (old.length >= 2) {
                                PointF a = old[0], b = old[old.length - 1];
                                int n = 20;
                                PointF[] pts = new PointF[n];
                                float[] pr = new float[n]; int[] ts = new int[n];
                                for (int k = 0; k < n; k++) {
                                    float t = k / (float) (n - 1);
                                    pts[k] = new PointF(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t);
                                    pr[k] = 1f; ts[k] = k * 10;
                                }
                                sc.getMethod("setPoints", PointF[].class, float[].class, int[].class).invoke(o, pts, pr, ts);
                                log("line done a=" + a.x + "," + a.y + " b=" + b.x + "," + b.y);
                            }
                        }
                        if ("addstroke".equals(op) && page != null) {
                            Class<?> sc = strokeClass();
                            PointF[] pts = new PointF[10];
                            float[] pr = new float[10]; int[] ts = new int[10];
                            for (int k = 0; k < 10; k++) { pts[k] = new PointF(200 + k * 20, 1200); pr[k] = 1f; ts[k] = k * 10; }
                            Object ns = sc.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                                .newInstance("com.samsung.android.sdk.pen.pen.preload.InkPen2", pts, pr, ts);
                            sc.getMethod("setColor", int.class).invoke(ns, 0xFF0000FF);
                            sc.getMethod("setPenSize", float.class).invoke(ns, 4f);
                            Class<?> bc = baseClass();
                            Object r = page.getClass().getMethod("appendObject", bc).invoke(page, ns);
                            log("addstroke append -> " + r);
                        }
                        if ("recog".equals(op)) doRecognize();
                        if ("formula".equals(op)) doFormula();
                        if ("fangsong".equals(op)) {
                            String text = i.getStringExtra("text");
                            if (text == null || text.isEmpty()) text = "手写转仿宋";
                            doFangSong(text);
                        }
                    } catch (Throwable t) { logT("bc op=" + op, t); }
                }
            };
            Class.forName("android.content.Context").getMethod("registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class).invoke(ctx, r, f, 2);
            reg = true;
            log("receiver registered");
        } catch (Throwable t) { logT("regReceiver fail", t); }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if (!"com.samsung.android.app.notes".equals(lp.packageName)) return;
        log("loaded v" + VERSION); hostCl = lp.classLoader;
        try {
            final Class<?> wp = XposedHelpers.findClass("com.samsung.android.sdk.pen.worddoc.SpenWPage", lp.classLoader);
            XposedBridge.hookAllMethods(wp, "WPage_GetObjectList", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object r = p.getResult();
                        if (!(r instanceof List)) return;
                        List<?> l = (List<?>) r;
                        synchronized (lock) {
                            if (modifying) return;
                            int n = l.size();
                            if (n == 0) return; // background/non-active page probes
                            lastList = l;
                            lastKnownSize = n;
                            if (n != lastLoggedSize) { lastLoggedSize = n; log("list size=" + n); }
                            if (!reg) regReceiver();
                            if (autoBaseline < 0) { autoBaseline = n; lastSeenSize = n; return; }
                            if (n < autoBaseline) { autoBaseline = n; lastSeenSize = n; return; } // deletion/undo
                            if (n > autoBaseline && n > lastSeenSize) {
                                lastSeenSize = n;
                                if (autoEnabled) {
                                    log("auto: strokes " + autoBaseline + "->" + n + ", wait 500ms");
                                    scheduleAuto(500);
                                }
                            }
                        }
                    } catch (Throwable t) { logT("hook", t); }
                }
            });
            XposedBridge.hookAllMethods(wp, "getObjectList", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.thisObject != null) page = p.thisObject;
                        if (!reg) regReceiver();
                    } catch (Throwable t) { logT("capture page", t); }
                }
            });
            log("hooked v" + VERSION);
        } catch (Throwable t) { logT("wp fail", t); }
    }
}
