package com.ruisui.fangsong;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.RectF;
import android.util.Size;
import android.os.Bundle;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public class FangSongModule implements IXposedHookLoadPackage {
    static final String TAG = "FangSong: ";
    static final int VERSION = 57;
    static final long AUTO_DEBOUNCE_MS = 2500L;
    static final Object lock = new Object();
    static Object page;
    static Object lastPage;
    static String lastPageId;
    static int pageHandle;
    static List<?> lastList;
    static boolean reg = false;
    static int lastLoggedSize = -1;
    static Context appCtx;
    static ClassLoader hostCl;

    // Automatic rewriting is opt-in. Opening an existing page only establishes
    // a baseline even after the user explicitly enables it.
    static boolean autoEnabled = false;
    static boolean preferHanzi = true;
    static boolean autoFormula = true;
    static boolean settingsLoaded = false;
    static final int UNDO_LIMIT = 20;
    static String lastLatex = "";
    static int autoBaseline = -1;
    static int lastSeenSize = -1;
    static int lastKnownSize = -1;
    static boolean modifying = false;
    static Handler mainHandler;
    static Runnable pendingTask;
    static final ArrayList<UndoEntry> undoStack = new ArrayList<UndoEntry>();
    static final ArrayList<Object> inkTestObjects = new ArrayList<Object>();

    static void log(String s) { XposedBridge.log(TAG + s); }
    static void logT(String s, Throwable t) {
        Throwable root = t;
        while (root != null && root.getCause() != null && root.getCause() != root) root = root.getCause();
        XposedBridge.log(TAG + s + ": " + t + (root != null && root != t ? "; root=" + root : ""));
    }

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
            if (o == null || !sc.isInstance(o)) continue;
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

    static class Shape {
        RectF box;
        float length;
        float chord;
        float straight;
        int reversals;
        boolean closed;
    }

    static Shape shapeOf(Object o, Class<?> sc) {
        Shape s = new Shape();
        try {
            PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
            if (pts == null || pts.length == 0) return null;
            s.box = bboxOf(Collections.singletonList(o), sc);
            s.length = pathLength(pts);
            if (pts.length > 1) {
                s.chord = (float) Math.hypot(pts[0].x - pts[pts.length - 1].x,
                        pts[0].y - pts[pts.length - 1].y);
            }
            float longest = Math.max(s.box.width(), s.box.height());
            s.straight = s.chord / Math.max(1f, s.length);
            s.closed = pts.length >= 5 && longest > 20f && s.chord < 0.24f * longest
                    && s.length > 2.0f * longest;
            int xReversals = 0, yReversals = 0, lastX = 0, lastY = 0;
            for (int i = 1; i < pts.length; i++) {
                float dx = pts[i].x - pts[i - 1].x, dy = pts[i].y - pts[i - 1].y;
                if (Math.abs(dx) >= 2f) {
                    int sign = dx > 0 ? 1 : -1;
                    if (lastX != 0 && sign != lastX) xReversals++;
                    lastX = sign;
                }
                if (Math.abs(dy) >= 2f) {
                    int sign = dy > 0 ? 1 : -1;
                    if (lastY != 0 && sign != lastY) yReversals++;
                    lastY = sign;
                }
            }
            s.reversals = Math.max(xReversals, yReversals);
            return s;
        } catch (Throwable t) { return null; }
    }

    // Only unambiguous stand-alone annotations are rejected here. Small dots
    // are valid Chinese strokes and must stay in the recognizer input.
    static boolean isMarkerStroke(Object o, Class<?> sc) {
        Shape s = shapeOf(o, sc);
        if (s == null || s.box == null) return true;
        float longest = Math.max(s.box.width(), s.box.height());
        float shortest = Math.max(1f, Math.min(s.box.width(), s.box.height()));
        return longest > 350f && longest / shortest > 5.5f && s.straight > 0.965f;
    }

    static boolean isAnnotationInGroup(Object o, List<Object> group, Class<?> sc) {
        Shape s = shapeOf(o, sc);
        if (s == null || s.box == null) return true;
        // Repeated back-and-forth ink is a black-out/scribble, not one Hanzi
        // stroke. Closed rectangles are excluded from this heuristic.
        if (!s.closed && s.reversals >= 3 && s.length > Math.max(s.box.width(), s.box.height()) * 5.2f
                && Math.max(s.box.width(), s.box.height()) > 50f) return true;
        if (group.size() <= 1) {
            // A lone tiny dot is an annotation; dots inside a multi-stroke
            // group still participate because they may be valid Hanzi ink.
            if (Math.max(s.box.width(), s.box.height()) <= 12f && s.length <= 30f) return true;
            return isMarkerStroke(o, sc);
        }
        // A closed loop containing other stroke centres is normally a circle
        // annotation, not a character. A standalone 口 has no enclosed centre.
        if (s.closed) {
            for (Object other : group) {
                if (other == o || !sc.isInstance(other)) continue;
                RectF b;
                try { b = bboxOf(Collections.singletonList(other), sc); } catch (Exception e) { continue; }
                if (s.box.contains(b.centerX(), b.centerY())
                        && s.box.width() > b.width() * 1.15f && s.box.height() > b.height() * 1.15f) return true;
            }
        }

        // Underlines and strike-throughs span most of a multi-stroke group.
        // Do not apply this rule to a single horizontal 一 or vertical 丨.
        float longest = Math.max(s.box.width(), s.box.height());
        float shortest = Math.max(1f, Math.min(s.box.width(), s.box.height()));
        if (longest > 80f && longest / shortest > 5f && s.straight > 0.955f) {
            boolean horizontal = s.box.width() > s.box.height();
            float own = s.box.width();
            // Only horizontal underline/strike-through is inferred here.
            // Judge it against nearby ink rather than the whole line: an
            // underline below one character need not span neighbouring text.
            if (horizontal) {
                int below = 0, farBelow = 0, through = 0, parallelNear = 0;
                RectF nearby = null;
                RectF all;
                try { all = bboxOf(group, sc); } catch (Exception e) { return false; }
                for (Object other : group) {
                    if (other == o || !sc.isInstance(other)) continue;
                    try {
                        RectF b = bboxOf(Collections.singletonList(other), sc);
                        boolean insideX = b.centerX() >= s.box.left && b.centerX() <= s.box.right;
                        float verticalGap = Math.max(b.top - s.box.bottom, s.box.top - b.bottom);
                        boolean near = insideX && verticalGap <= Math.max(80f, own * 0.65f);
                        if (near) {
                            if (nearby == null) nearby = new RectF(b);
                            else {
                                nearby.left = Math.min(nearby.left, b.left);
                                nearby.top = Math.min(nearby.top, b.top);
                                nearby.right = Math.max(nearby.right, b.right);
                                nearby.bottom = Math.max(nearby.bottom, b.bottom);
                            }
                        }
                        Shape otherShape = shapeOf(other, sc);
                        boolean otherHorizontal = otherShape != null && otherShape.box.width() > otherShape.box.height();
                        if (otherShape != null && otherShape.straight > 0.95f) {
                            float otherLong = Math.max(otherShape.box.width(), otherShape.box.height());
                            float otherShort = Math.max(1f, Math.min(otherShape.box.width(), otherShape.box.height()));
                            if (otherHorizontal && otherLong > 40f && otherLong / otherShort > 3f && near) parallelNear++;
                            if (otherLong / otherShort > 5f && otherHorizontal) continue;
                        }
                        if (insideX) {
                            if (s.box.top > b.bottom + 24f) farBelow++;
                            if (s.box.top > b.bottom + 8f) below++;
                            else if (s.box.centerY() > b.top + 8f && s.box.centerY() < b.bottom - 8f) through++;
                        }
                    } catch (Exception ignored) {}
                }
                // A correction line extends past its local character, or spans
                // most of the whole line. This extra extent test is important:
                // the middle horizontal of 世 also crosses several strokes.
                float nearbyWidth = nearby == null ? 0f : nearby.width();
                boolean spansLine = own > all.width() * 0.62f;
                boolean spansNearby = own > Math.max(1f, nearbyWidth) * 1.45f;
                boolean spansCrossedInk = own > Math.max(1f, nearbyWidth) * 1.60f;
                // A diagonal strike through one stroke needs another nearby
                // horizontal stroke as context; otherwise preserve 十 / +.
                boolean diagonalStrike = through >= 1 && parallelNear >= 1 && s.box.width() > 70f
                        && s.box.height() > 6f && s.box.height() / s.box.width() > 0.045f;
                // A whole-group underline must have clear air below the ink.
                // This avoids discarding the bottom stroke of a handwritten 工
                // when its vertical happens to stop just above the baseline.
                if (below >= 1 && (spansNearby || (spansLine && farBelow >= 1))) return true;
                if (through >= 2 && (spansCrossedInk || spansLine)) return true;
                if (diagonalStrike && (spansNearby || spansLine)) return true;
            }
        }
        return false;
    }

    static ArrayList<ArrayList<Object>> splitSpatialGroups(List<Object> strokes, Class<?> sc) throws Exception {
        ArrayList<ArrayList<Object>> groups = new ArrayList<ArrayList<Object>>();
        ArrayList<Object> current = new ArrayList<Object>();
        RectF currentBox = null;
        for (Object o : strokes) {
            if (!sc.isInstance(o)) continue;
            RectF b = bboxOf(Collections.singletonList(o), sc);
            boolean newLine = false;
            if (!current.isEmpty() && currentBox != null) {
                float gap = Math.max(b.top - currentBox.bottom, currentBox.top - b.bottom);
                float height = Math.max(20f, Math.max(currentBox.height(), b.height()));
                // Touching/overlapping strokes (including zero-height horizontal
                // ink) belong together. Separate lines need a substantial real
                // gap; this keeps 工/三 from becoming several recognition calls.
                newLine = gap > Math.max(80f, height * 0.3f);
            }
            if (newLine) {
                groups.add(current);
                current = new ArrayList<Object>();
                currentBox = null;
            }
            current.add(o);
            if (currentBox == null) {
                currentBox = new RectF(b);
            } else {
                // RectF.union treats zero-height horizontal strokes as empty.
                currentBox.left = Math.min(currentBox.left, b.left);
                currentBox.top = Math.min(currentBox.top, b.top);
                currentBox.right = Math.max(currentBox.right, b.right);
                currentBox.bottom = Math.max(currentBox.bottom, b.bottom);
            }
        }
        if (!current.isEmpty()) groups.add(current);
        return groups;
    }

    static String describeStrokes(List<Object> objs, Class<?> sc) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < objs.size(); i++) {
                Object o = objs.get(i);
                if (!sc.isInstance(o)) { sb.append("[").append(i).append(" non-stroke] "); continue; }
                PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
                RectF b = bboxOf(java.util.Collections.singletonList(o), sc);
                sb.append("[").append(i).append(" n=").append(pts == null ? 0 : pts.length)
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
            if (!strokeClass().isInstance(o)) continue;
            try { recAddStroke.invoke(rec, o); added++; } catch (Throwable t) { logT("recog addStroke", t); }
        }
        if (added == 0) return out;
        Object res = recRecognize.invoke(rec);
        if (res == null) { log("recog: null result"); return out; }
        String[] cands = (String[]) res.getClass().getMethod("getCandidates").invoke(res);
        out.candidates = cands == null ? new String[0] : cands;
        // Keep candidate zero verbatim: Result's character indices include any
        // leading/trailing whitespace, so trimming here would shift the map.
        if (out.candidates.length > 0 && out.candidates[0] != null) out.text = out.candidates[0];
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
        medians = loadGlyphAsset("glyphs.txt");
        log("ZhuqueFangsong skeletons loaded " + medians.length());
    }

    static JSONObject loadGlyphAsset(String name) throws Exception {
        long t0 = System.currentTimeMillis();
        Context mod = appCtx.createPackageContext("com.ruisui.fangsong", 2);
        InputStream in = new GZIPInputStream(mod.getAssets().open(name));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        JSONObject glyphs = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
        log(name + " loaded " + glyphs.length() + " in " + (System.currentTimeMillis() - t0) + "ms");
        return glyphs;
    }

    static boolean hasGlyph(String ch) {
        if (medians == null) return false;
        JSONArray meds = medians.optJSONArray(ch);
        return meds != null && meds.length() > 0;
    }

    static final String FANGSONG_PEN = "com.samsung.android.sdk.pen.pen.preload.InkPen2";

    // One centre-line stroke of the source font == exactly one pen stroke, so the
    // output is made of the same kind of objects as real handwriting: a single
    // continuous SpenObjectStroke per stroke of the character (never a pile of
    // fragments). Medians are 1024-unit, y-up, already smooth; we only densify
    // them and soften the corners slightly so the round pen glides.
    static Object buildGlyphStroke(JSONArray stroke, RectF cell, int color, float penSize, Class<?> sc) throws Exception {
        if (stroke == null || stroke.length() < 2) return null;
        // Two data shapes exist: [radius, [[x,y],...]] and plain [[x,y],...].
        JSONArray ptsArr = stroke;
        if (stroke.opt(0) instanceof Number) {
            ptsArr = stroke.optJSONArray(1);
            if (ptsArr == null) return null;
        }
        if (ptsArr.length() < 2) return null;
        float size = Math.max(cell.width(), cell.height());
        if (size < 12f) size = 12f;
        float scale = size / 1000f;
        float ox = cell.left + (cell.width() - size) / 2f;
        float oy = cell.top + (cell.height() - size) / 2f;

        ArrayList<float[]> raw = new ArrayList<float[]>();
        for (int k = 0; k < ptsArr.length(); k++) {
            JSONArray pt = ptsArr.getJSONArray(k);
            float gx = (float) pt.getDouble(0), gy = (float) pt.getDouble(1);
            raw.add(new float[]{ ox + gx * scale, oy + (1000f - gy) * scale });
        }
        if (raw.size() < 2) return null;

        // Low-pass the median so tiny pen jitter in the source does not turn
        // into visible spurs once a wide round pen rides on top of it. End
        // points stay fixed so strokes still start/end where the glyph says.
        if (raw.size() >= 5) {
            ArrayList<float[]> sm = new ArrayList<float[]>(raw.size());
            for (int k = 0; k < raw.size(); k++) {
                int lo = Math.max(1, k - 2), hi = Math.min(raw.size() - 2, k + 2);
                if (k == 0 || k == raw.size() - 1 || hi < lo) { sm.add(raw.get(k)); continue; }
                float sx = 0f, sy = 0f;
                int cnt = 0;
                for (int j = lo; j <= hi; j++) { sx += raw.get(j)[0]; sy += raw.get(j)[1]; cnt++; }
                sm.add(new float[]{ sx / cnt, sy / cnt });
            }
            raw = sm;
        }

        // Densify so the round pen draws a clean curve (no long straight chords).
        ArrayList<PointF> pts = new ArrayList<PointF>();
        float step = Math.max(0.9f, size / 260f);
        for (int k = 0; k + 1 < raw.size(); k++) {
            float[] a = raw.get(k), c = raw.get(k + 1);
            float dx = c[0] - a[0], dy = c[1] - a[1];
            int sub = Math.max(1, (int) Math.ceil((float) Math.hypot(dx, dy) / step));
            for (int t = 0; t < sub; t++) {
                float u = t / (float) sub;
                pts.add(new PointF(a[0] + dx * u, a[1] + dy * u));
            }
        }
        float[] lastP = raw.get(raw.size() - 1);
        pts.add(new PointF(lastP[0], lastP[1]));
        int n = pts.size();
        if (n < 2) return null;

        float[] pres = new float[n];
        int[] ts = new int[n];
        for (int k = 0; k < n; k++) {
            float t = k / (float) (n - 1);
            // gentle handwriting feel: slightly lighter touch-down and lift-off
            float env;
            if (t < 0.06f) env = 0.80f + 0.18f * (t / 0.06f);
            else if (t > 0.90f) env = 0.98f * (1f - 0.28f * ((t - 0.90f) / 0.10f));
            else env = 0.96f;
            pres[k] = env;
            ts[k] = k * 8;
        }
        Object ns = sc.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                .newInstance(FANGSONG_PEN, pts.toArray(new PointF[0]), pres, ts);
        sc.getMethod("setColor", int.class).invoke(ns, color);
        sc.getMethod("setPenSize", float.class).invoke(ns, penSize);
        return ns;
    }

    // Fixed stroke weight relative to the character cell: the round InkPen2 has
    // no weight contrast of its own, so the width comes from the size only.
    static float glyphPenSize(RectF cell) {
        float size = Math.max(cell.width(), cell.height());
        return Math.max(1.1f, Math.min(7.5f, size * 0.058f));
    }

    static void appendGlyph(String ch, RectF cell, int color, float basePen, String penName, Class<?> sc, ArrayList<Object> out) throws Exception {
        JSONArray strokes = medians.optJSONArray(ch);
        if (strokes == null) return;
        float pen = glyphPenSize(cell);
        for (int si = 0; si < strokes.length(); si++) {
            Object ns = buildGlyphStroke(strokes.getJSONArray(si), cell, color, pen, sc);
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
            while (undoStack.size() > UNDO_LIMIT) undoStack.remove(0);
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
                        try { removePageObject(a, bc); } catch (Throwable t) { logT("undo remove", t); }
                    }
                    int restored = 0;
                    for (StrokeData d : e.originals) {
                        try {
                            Object ns = d.build(sc);
                            appendPageObject(ns, bc);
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

    static float median(ArrayList<Float> values, float fallback) {
        if (values.isEmpty()) return fallback;
        Collections.sort(values);
        return values.get(values.size() / 2);
    }

    static boolean isClosedPageError(Throwable t) {
        while (t != null) {
            if (t.getClass().getName().contains("SpenAlreadyClosedException")) return true;
            if (t.getCause() == t) break;
            t = t.getCause();
        }
        return false;
    }

    static Object invokeNativePage(String name, Object obj, Class<?> bc) throws Exception {
        Class<?> wp = Class.forName("com.samsung.android.sdk.pen.worddoc.SpenWPage", false, hostCl);
        Method m = wp.getDeclaredMethod(name, int.class, bc);
        m.setAccessible(true);
        return m.invoke(null, pageHandle, obj);
    }

    static boolean appendPageObject(Object o, Class<?> bc) throws Exception {
        Object r;
        try { r = page.getClass().getMethod("appendObject", bc).invoke(page, o); }
        catch (Exception t) {
            if (pageHandle == 0 || !isClosedPageError(t)) throw t;
            r = invokeNativePage("WPage_AppendObject", o, bc);
            log("page append used native handle=" + pageHandle);
        }
        return !(r instanceof Boolean) || (Boolean) r;
    }

    static boolean removePageObject(Object o, Class<?> bc) throws Exception {
        Object r;
        try { r = page.getClass().getMethod("removeObject", bc).invoke(page, o); }
        catch (Exception t) {
            if (pageHandle == 0 || !isClosedPageError(t)) throw t;
            r = invokeNativePage("WPage_RemoveObject", o, bc);
            log("page remove used native handle=" + pageHandle);
        }
        return !(r instanceof Boolean) || (Boolean) r;
    }

    static void refreshPageObjects() throws Exception {
        try { page.getClass().getMethod("getObjectList").invoke(page); }
        catch (Exception t) {
            if (pageHandle == 0 || !isClosedPageError(t)) throw t;
            Class<?> wp = Class.forName("com.samsung.android.sdk.pen.worddoc.SpenWPage", false, hostCl);
            Method m = wp.getDeclaredMethod("WPage_GetObjectList", int.class);
            m.setAccessible(true);
            m.invoke(null, pageHandle);
        }
    }

    // Generate a complete replacement first. Originals are removed only after
    // every new object has been appended, so a native failure keeps the ink.
    static int replaceGroup(List<Object> group, String text, RecogOutcome outcome, int color, float basePen, String penName, Class<?> sc, Class<?> bc, RectF box) throws Exception {
        loadMedians();
        final int len = text.length();
        RectF[] cells = new RectF[len];
        boolean mapped = outcome != null && outcome.charStart != null && outcome.charEnd != null
                && outcome.charStart.length == len && outcome.charEnd.length == len;
        if (mapped) {
            ArrayList<Float> heights = new ArrayList<Float>();
            ArrayList<Float> bottoms = new ArrayList<Float>();
            for (int ci = 0; ci < len; ci++) {
                String ch = String.valueOf(text.charAt(ci));
                if (Character.isWhitespace(text.charAt(ci))) continue;
                if (!hasGlyph(ch)) { mapped = false; break; }
                int s = outcome.charStart[ci], e = outcome.charEnd[ci];
                if (s < 0 || e < s || e >= group.size()) { mapped = false; break; }
                ArrayList<Object> sub = new ArrayList<Object>();
                for (int k = s; k <= e; k++) sub.add(group.get(k));
                RectF cb = bboxOf(sub, sc);
                if (cb.width() <= 0f && cb.height() <= 0f) { mapped = false; break; }
                cells[ci] = cb;
                heights.add(Math.max(cb.width(), cb.height()));
                bottoms.add(cb.bottom);
            }
            if (mapped) {
                float em = Math.max(18f, median(heights, box.height()));
                float baseline = median(bottoms, box.bottom);
                for (int ci = 0; ci < len; ci++) {
                    RectF cb = cells[ci];
                    if (cb == null) continue;
                    // One em and one baseline per line prevent individual
                    // radicals from bouncing or growing taller than neighbours.
                    float side = Math.max(18f, Math.min(em * 1.15f, Math.max(em * 0.85f, Math.max(cb.width(), cb.height()))));
                    float cx = cb.centerX();
                    cells[ci] = new RectF(cx - side / 2f, baseline - side, cx + side / 2f, baseline);
                }
            }
        }
        if (!mapped) {
            float cell = Math.min(Math.max(18f, box.height()), Math.max(18f, box.width() / Math.max(1, len)));
            float startX = box.left;
            float safety = Math.max(2f, basePen * 2f);
            if (startX < safety) startX = safety;
            float baseline = box.bottom;
            for (int ci = 0; ci < len; ci++) {
                cells[ci] = new RectF(startX + ci * cell, baseline - cell,
                        startX + (ci + 1) * cell, baseline);
            }
        }

        ArrayList<Object> newStrokes = new ArrayList<Object>();
        int required = 0, produced = 0;
        for (int ci = 0; ci < len; ci++) {
            String ch = String.valueOf(text.charAt(ci));
            if (Character.isWhitespace(text.charAt(ci))) continue;
            required++;
            if (!hasGlyph(ch) || cells[ci] == null) continue;
            int before = newStrokes.size();
            appendGlyph(ch, cells[ci], color, basePen, penName, sc, newStrokes);
            if (newStrokes.size() > before) produced++;
        }
        if (required == 0 || produced != required || newStrokes.isEmpty()) {
            log("replace: incomplete glyph coverage " + produced + "/" + required + " for \"" + text + "\" -> keep handwriting");
            return 0;
        }

        ArrayList<Object> appended = new ArrayList<Object>();
        for (Object ns : newStrokes) {
            try {
                if (!appendPageObject(ns, bc)) throw new IllegalStateException("appendObject returned false");
                appended.add(ns);
            } catch (Throwable t) {
                logT("replace append; rollback", t);
                for (Object a : appended) try { removePageObject(a, bc); } catch (Throwable ignored) {}
                return 0;
            }
        }
        ArrayList<Object> removed = new ArrayList<Object>();
        for (Object o : group) {
            try {
                if (!removePageObject(o, bc)) throw new IllegalStateException("removeObject returned false");
                removed.add(o);
            } catch (Throwable t) {
                logT("replace remove; rollback", t);
                for (Object a : appended) try { removePageObject(a, bc); } catch (Throwable ignored) {}
                for (Object old : removed) try { appendPageObject(old, bc); } catch (Throwable ignored) {}
                return 0;
            }
        }
        pushUndo(group, appended, sc);
        log("replace: \"" + text + "\" removed=" + group.size() + " made=" + appended.size() + " box="
                + Math.round(box.left) + "," + Math.round(box.top) + "," + Math.round(box.right) + "," + Math.round(box.bottom));
        return appended.size();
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
                    for (Object o : lastList) if (sc.isInstance(o)) group.add(o);
                    if (group.isEmpty()) { log("fangsong: no stroke objects"); return; }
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

    // Font-derived glyph data splits one pen stroke at every junction, so the
    // segment count is a monotonic but inflated proxy for stroke count. Ranking
    // candidates with a shared expansion factor keeps that inflation out of the
    // comparison and picks the candidate whose shape matches the ink best.
    static int glyphSegmentCount(String text) {
        if (medians == null || text == null) return -1;
        int total = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) continue;
            JSONArray g = medians.optJSONArray(String.valueOf(ch));
            if (g == null || g.length() == 0) return -1;
            total += g.length();   // number of centre-line segments in the glyph
        }
        return total;
    }

    static String pickBestByStrokeCount(String[] candidates, int inkStrokes) {
        if (candidates == null || candidates.length == 0 || inkStrokes <= 0) return null;
        // Expansion factor from the recogniser's top choice (fallback: none).
        int top = -1;
        for (int i = 0; i < Math.min(4, candidates.length); i++) {
            String c = candidates[i] == null ? null : candidates[i].trim();
            if (c == null || c.isEmpty()) continue;
            if (!containsCjk(c) || !fullGlyphCoverage(c) || hasNonCjkText(c)) continue;
            top = glyphSegmentCount(c);
            break;
        }
        if (top <= 0) return null;
        float k = top / (float) inkStrokes;   // glyph segments per pen stroke
        String best = null;
        float bestErr = Float.MAX_VALUE;
        for (int i = 0; i < Math.min(8, candidates.length); i++) {
            String c = candidates[i] == null ? null : candidates[i].trim();
            if (c == null || c.isEmpty()) continue;
            if (!containsCjk(c) || !fullGlyphCoverage(c) || hasNonCjkText(c)) continue;
            int seg = glyphSegmentCount(c);
            if (seg <= 0) continue;
            float predicted = seg / k;          // expected pen strokes for this candidate
            float err = Math.abs(predicted - inkStrokes) / (float) inkStrokes;
            // A tiny preference for earlier candidates breaks exact ties.
            err += i * 0.01f;
            if (err < bestErr) { bestErr = err; best = c; }
        }
        return best;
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

    static boolean isCjkChar(char ch) {
        return ch >= 0x4E00 && ch <= 0x9FFF;
    }

    static boolean containsCjk(String text) {
        for (int i = 0; i < text.length(); i++) if (isCjkChar(text.charAt(i))) return true;
        return false;
    }

    static boolean hasNonCjkText(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && !isCjkChar(ch)) return true;
        }
        return false;
    }

    static class CjkSegment {
        String text;
        ArrayList<Object> strokes;
        RecogOutcome outcome;
        RectF box;
    }

    // Candidate zero carries reliable character-to-stroke ranges. Use those
    // ranges to remove only contiguous Hanzi runs in a mixed line; Latin,
    // digits, punctuation, spaces and unmapped ink are never in a removal
    // list. Ambiguous/overlapping ranges reject the whole mixed-line plan.
    static ArrayList<CjkSegment> planCjkSegments(String text, RecogOutcome out,
            List<Object> candidates, Class<?> sc) throws Exception {
        if (out == null || out.charStart == null || out.charEnd == null
                || out.charStart.length != text.length() || out.charEnd.length != text.length()) {
            log("mixed: no candidate-zero stroke map -> keep handwriting");
            return null;
        }
        ArrayList<CjkSegment> segments = new ArrayList<CjkSegment>();
        int previousRunEnd = -1;
        int ci = 0;
        while (ci < text.length()) {
            if (!isCjkChar(text.charAt(ci))) { ci++; continue; }
            int charBegin = ci;
            int strokeBegin = -1, strokeEnd = -1;
            while (ci < text.length() && isCjkChar(text.charAt(ci))) {
                if (!hasGlyph(String.valueOf(text.charAt(ci)))) {
                    log("mixed: missing glyph at char " + ci + " -> keep handwriting");
                    return null;
                }
                int s = out.charStart[ci], e = out.charEnd[ci];
                if (s < 0 || e < s || e >= candidates.size()
                        || (strokeBegin >= 0 && s != strokeEnd + 1)) {
                    log("mixed: unsafe map at char " + ci + " range=" + s + "-" + e + " -> keep handwriting");
                    return null;
                }
                if (strokeBegin < 0) strokeBegin = s;
                strokeEnd = e;
                ci++;
            }
            if (strokeBegin <= previousRunEnd) {
                log("mixed: overlapping/out-of-order run at stroke " + strokeBegin + " -> keep handwriting");
                return null;
            }
            previousRunEnd = strokeEnd;
            CjkSegment segment = new CjkSegment();
            segment.text = text.substring(charBegin, ci);
            segment.strokes = new ArrayList<Object>(candidates.subList(strokeBegin, strokeEnd + 1));
            segment.box = bboxOf(segment.strokes, sc);
            RecogOutcome mapped = new RecogOutcome();
            mapped.text = segment.text;
            mapped.charStart = new int[segment.text.length()];
            mapped.charEnd = new int[segment.text.length()];
            for (int k = 0; k < segment.text.length(); k++) {
                mapped.charStart[k] = out.charStart[charBegin + k] - strokeBegin;
                mapped.charEnd[k] = out.charEnd[charBegin + k] - strokeBegin;
            }
            segment.outcome = mapped;
            segments.add(segment);
        }
        return segments;
    }

    static int replaceMixedCjk(String text, RecogOutcome out, List<Object> candidates,
            Class<?> sc, Class<?> bc) throws Exception {
        ArrayList<CjkSegment> segments = planCjkSegments(text, out, candidates, sc);
        if (segments == null || segments.isEmpty()) return 0;
        int sizeDelta = 0;
        for (CjkSegment segment : segments) {
            Object ref = segment.strokes.get(segment.strokes.size() - 1);
            int color = (Integer) sc.getMethod("getColor").invoke(ref);
            float penSize = (Float) sc.getMethod("getPenSize").invoke(ref);
            String penName = (String) sc.getMethod("getPenName").invoke(ref);
            int made = replaceGroup(segment.strokes, segment.text, segment.outcome,
                    color, penSize, penName, sc, bc, segment.box);
            if (made > 0) sizeDelta += made - segment.strokes.size();
        }
        log("mixed: CJK runs=" + segments.size() + " line=\"" + text
                + "\" sizeDelta=" + sizeDelta + "; non-CJK ink preserved");
        return sizeDelta;
    }

    // Auto process only the newly appended contiguous strokes after a quiet
    // period. Any additional stroke cancels and restarts the full debounce.
    // Each spatial line is recognized independently; annotations are excluded
    // from recognition and, crucially, from the removal list.
    static void processNewGroup(boolean force) {
        if (!autoEnabled && !force) return;
        if (page == null || lastList == null) return;
        final int n = lastList.size();
        if (autoBaseline < 0) { autoBaseline = n; lastSeenSize = n; return; }
        if (n <= autoBaseline) { lastSeenSize = n; return; }
        if (n != lastSeenSize) return; // a newer stroke restarted the debounce
        try {
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            synchronized (lock) {
                modifying = true;
                int sizeDelta = 0;
                try {
                    ArrayList<Object> all = new ArrayList<Object>();
                    for (int i = autoBaseline; i < n; i++) {
                        Object o = lastList.get(i);
                        if (sc.isInstance(o)) all.add(o);
                    }
                    log("auto: new=" + all.size() + " -> " + describeStrokes(all, sc));
                    ArrayList<ArrayList<Object>> lines = splitSpatialGroups(all, sc);
                    loadMedians();
                    for (ArrayList<Object> line : lines) {
                        ArrayList<Object> cand = new ArrayList<Object>();
                        int markers = 0;
                        for (Object o : line) {
                            if (isAnnotationInGroup(o, line, sc)) markers++; else cand.add(o);
                        }
                        log("auto: line strokes=" + line.size() + " candidates=" + cand.size() + " markers=" + markers);
                        if (cand.isEmpty()) continue;
                        RecogOutcome out;
                        try { out = recognizeStrokes(cand); }
                        catch (Throwable t) { logT("auto recognize", t); continue; }
                        String text = out.text == null ? "" : out.text;
                        boolean changedCandidate = false;
                        // Font-derived skeletons split a stroke at every
                        // junction, so a glyph's segment count is always larger
                        // than the number of pen strokes. Compare candidates on
                        // a scale-invariant basis instead of rejecting outright:
                        // the expansion factor is estimated from the recogniser's
                        // own top candidate, then every candidate is scored by
                        // how far its predicted pen-stroke count is from the ink
                        // we actually have.
                        String rescored = pickBestByStrokeCount(out.candidates, cand.size());
                        if (rescored != null && !rescored.equals(text)) {
                            log("auto: stroke-count rescore \"" + text + "\" -> \"" + rescored + "\" (ink "
                                    + cand.size() + ")");
                            text = rescored;
                            changedCandidate = true;
                        }
                        if (preferHanzi && cand.size() >= 3 && !(fullGlyphCoverage(text) && containsCjk(text))
                                && !(containsCjk(text) && hasNonCjkText(text)) && out.candidates != null) {
                            // Only candidate zero/one are safe fallbacks, and
                            // only for a multi-stroke group. This rescues I -> 工
                            // without turning a two-stroke arrow into 十 or a
                            // one-stroke check mark into 一. Lower ranked Hanzi
                            // are even more prone to inventing characters.
                            for (int ci = 0; ci < Math.min(2, out.candidates.length); ci++) {
                                String c = out.candidates[ci];
                                if (c == null) continue;
                                c = c.trim();
                                if (fullGlyphCoverage(c) && containsCjk(c)) {
                                    text = c;
                                    changedCandidate = !c.equals(out.text);
                                    break;
                                }
                            }
                        }
                        if (changedCandidate) {
                            // Samsung's stroke indices describe candidate zero.
                            // Reusing them for another candidate misplaces glyphs.
                            out.charStart = null;
                            out.charEnd = null;
                        }
                        boolean textSafe = text.length() > 0 && containsCjk(text)
                                && fullGlyphCoverage(text) && !hasNonCjkText(text);
                        if (textSafe) {
                            Object ref = cand.get(cand.size() - 1);
                            int color = (Integer) sc.getMethod("getColor").invoke(ref);
                            float penSize = (Float) sc.getMethod("getPenSize").invoke(ref);
                            String penName = (String) sc.getMethod("getPenName").invoke(ref);
                            RectF box = bboxOf(cand, sc);
                            int made = replaceGroup(cand, text, out, color, penSize, penName, sc, bc, box);
                            if (made > 0) sizeDelta += made - cand.size();
                            continue;
                        }

                        if (containsCjk(text)) {
                            int delta = replaceMixedCjk(text, out, cand, sc, bc);
                            sizeDelta += delta;
                            // Never feed a partially converted Chinese line to
                            // HME: that could replace the preserved Latin/math
                            // ink with an unrelated formula image.
                            continue;
                        }

                        String latex = "";
                        if (autoFormula) {
                            try { latex = recognizeFormula(cand); }
                            catch (Throwable t) { logT("auto formula", t); }
                        }
                        if (isPlausibleLatex(latex)) {
                            int made = replaceWithFormula(cand, latex, sc, bc);
                            if (made > 0) sizeDelta += made - cand.size();
                        } else {
                            log("auto: suspicious/unsupported text \"" + text + "\" latex=\"" + latex + "\" -> keep handwriting");
                        }
                    }
                } finally {
                    autoBaseline = n + sizeDelta;
                    lastSeenSize = autoBaseline;
                    lastKnownSize = autoBaseline;
                    modifying = false;
                }
            }
        } catch (Throwable t) {
            logT("processNewGroup", t);
            autoBaseline = n;
            lastSeenSize = n;
        }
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

    // ---------- formula recognition / editable formula objects ----------

    static String recognizeFormula(List<Object> group) throws Exception {
        Class<?> sc = strokeClass();
        ArrayList<ArrayList<PointF>> strokes = new ArrayList<ArrayList<PointF>>();
        for (Object o : group) {
            if (!sc.isInstance(o)) continue;
            PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(o);
            if (pts == null || pts.length == 0) continue;
            ArrayList<PointF> one = new ArrayList<PointF>();
            for (PointF q : pts) one.add(new PointF(q.x, q.y));
            strokes.add(one);
        }
        if (strokes.isEmpty()) return "";
        java.io.File model = new java.io.File(appCtx.getFilesDir(), "hme");
        if (!new java.io.File(model, "hme_language.dat").isFile()
                || !new java.io.File(model, "PcmgLstm.dat").isFile()) {
            log("formula: HME model missing at " + model);
            return "";
        }
        Class<?> hc = Class.forName("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRecognizerLatex", false, hostCl);
        Object h = null;
        try {
            h = hc.getConstructor(String.class).newInstance(model.getAbsolutePath());
            String latex = (String) hc.getMethod("recognize", ArrayList.class).invoke(h, strokes);
            lastLatex = latex == null ? "" : latex.trim();
            log("formula: model=" + model.getAbsolutePath() + " strokes=" + strokes.size() + " latex=\"" + lastLatex + "\"");
            return lastLatex;
        } finally {
            if (h != null) try { hc.getMethod("close").invoke(h); } catch (Throwable t) { logT("formula close", t); }
        }
    }

    static boolean isPlausibleLatex(String latex) {
        if (latex == null) return false;
        String s = latex.trim();
        if (s.length() < 2 || s.length() > 1000 || containsCjk(s)) return false;
        boolean alphaNumeric = false, strongMath = false, digit = false, minus = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) alphaNumeric = true;
            if (Character.isDigit(c)) digit = true;
            if (c == '=' || c == '+' || c == '*' || c == '/' || c == '^') strongMath = true;
            if (c == '-') minus = true;
            if (c == 0xFFFD || (c >= 0xE000 && c <= 0xF8FF)) return false;
        }
        String lower = s.toLowerCase();
        if (lower.contains("\\frac") || lower.contains("\\sqrt") || lower.contains("\\sum")
                || lower.contains("\\int") || lower.contains("\\lim") || lower.contains("\\sin")
                || lower.contains("\\cos") || lower.contains("\\tan")) strongMath = true;
        // HME can turn an English word into R_{...}; subscripts/braces alone
        // are not sufficient evidence. Lone arrows and + marks also stay ink.
        return alphaNumeric && (strongMath || (digit && minus));
    }

    static Bitmap renderFormula(String latex, int color, RectF target) throws Exception {
        String fonts = new java.io.File(appCtx.getFilesDir(), "hme/fonts").getAbsolutePath();
        Class<?> settingsClass = Class.forName("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRendererSettings", false, hostCl);
        Object settings = settingsClass.getConstructor().newInstance();
        settingsClass.getMethod("setTextColor", int.class).invoke(settings, color);
        settingsClass.getMethod("setBgColor", int.class).invoke(settings, 0);
        Class<?> rendererClass = Class.forName("com.samsung.android.sdk.pen.recogengine.hme.SpenHmeRenderer", false, hostCl);
        Object renderer = null;
        try {
            float fontSize = Math.max(36f, target.height() * 0.65f);
            renderer = rendererClass.getConstructor(String.class, float.class, float.class, settingsClass)
                    .newInstance(fonts, fontSize, 160f, settings);
            Size size = (Size) rendererClass.getMethod("layout", String.class).invoke(renderer, latex);
            if (size == null || size.getWidth() <= 0 || size.getHeight() <= 0
                    || size.getWidth() > 8192 || size.getHeight() > 8192) {
                throw new IllegalStateException("invalid HME layout " + size);
            }
            int pad = 8;
            Bitmap bitmap = Bitmap.createBitmap(size.getWidth() + pad * 2, size.getHeight() + pad * 2, Bitmap.Config.ARGB_8888);
            Object ok = rendererClass.getMethod("render", Bitmap.class, PointF.class, float.class)
                    .invoke(renderer, bitmap, new PointF(pad, pad), 1f);
            if (ok instanceof Boolean && !(Boolean) ok) throw new IllegalStateException("HME render returned false");
            log("formula: rendered " + bitmap.getWidth() + "x" + bitmap.getHeight() + " font=" + fontSize);
            return bitmap;
        } finally {
            if (renderer != null) try { rendererClass.getMethod("close").invoke(renderer); } catch (Throwable t) { logT("formula renderer close", t); }
        }
    }

    static int replaceWithFormula(List<Object> group, String latex, Class<?> sc, Class<?> bc) throws Exception {
        if (page == null || group.isEmpty() || latex == null || latex.trim().isEmpty()) return 0;
        RectF box = bboxOf(group, sc);
        Class<?> fc = Class.forName("com.samsung.android.sdk.pen.document.SpenObjectFormula", false, hostCl);
        Object formula;
        try {
            // The boolean constructor performs ObjectFormula_init; the no-arg
            // constructor relies on Samsung's private NoteObjectInserter.
            formula = fc.getConstructor(boolean.class).newInstance(false);
        } catch (Exception t) { logT("formula construct", t); throw t; }
        ArrayList<Object> copies = new ArrayList<Object>();
        for (Object o : group) copies.add(StrokeData.from(o, sc).build(sc));
        try { fc.getMethod("setStrokeList", ArrayList.class).invoke(formula, copies); }
        catch (Exception t) { logT("formula setStrokeList", t); throw t; }
        ArrayList<String> latexList = new ArrayList<String>();
        latexList.add(latex);
        try { fc.getMethod("setLatex", ArrayList.class).invoke(formula, latexList); }
        catch (Exception t) { logT("formula setLatex", t); throw t; }
        try { fc.getMethod("setLatexResultRect", RectF.class).invoke(formula, new RectF(box)); }
        catch (Throwable t) { logT("formula result rect", t); }
        int color = (Integer) sc.getMethod("getColor").invoke(group.get(group.size() - 1));
        Bitmap bitmap;
        try { bitmap = renderFormula(latex, color, box); }
        catch (Exception t) { logT("formula render", t); throw t; }
        try { fc.getMethod("setImage", Bitmap.class).invoke(formula, bitmap); }
        catch (Exception t) { logT("formula setImage", t); throw t; }
        try {
            Object stored = fc.getMethod("getLatex").invoke(formula);
            log("formula: object latex readback=" + stored);
        } catch (Throwable t) { logT("formula latex readback", t); }

        try { bc.getMethod("setExtraDataString", String.class, String.class).invoke(formula, "com.ruisui.fangsong.latex", latex); }
        catch (Throwable t) { logT("formula extra latex", t); }
        ArrayList<Object> added = new ArrayList<Object>();
        if (!appendPageObject(formula, bc)) {
            log("formula: append returned false -> keep handwriting");
            return 0;
        }
        added.add(formula);
        try {
            // Formula rectangles need an owning SPen list; setting one before
            // appendObject raises E_DATA_NOT_FOUND on this Notes version.
            bc.getMethod("setRect", RectF.class, boolean.class).invoke(formula, box, false);
            Object actual = bc.getMethod("getRect").invoke(formula);
            log("formula: attached rect=" + actual);
        } catch (Throwable t) { logT("formula generic rect unavailable", t); }
        // A hand-built Formula can have a valid attached rectangle and still
        // paint nothing in Composer (observed with x+1, a/b and x=1). Always
        // add the visible image, not only when setRect throws. Keep Formula's
        // LaTeX/source strokes for a future editor bridge; both objects share
        // one undo entry and the image also carries the LaTeX extra data.
        try {
            Class<?> ic = Class.forName("com.samsung.android.sdk.pen.document.SpenObjectImage", false, hostCl);
            Object image = ic.getConstructor().newInstance();
            ic.getMethod("setImage", Bitmap.class).invoke(image, bitmap);
            ic.getMethod("setRect", RectF.class, boolean.class).invoke(image, box, true);
            bc.getMethod("setExtraDataString", String.class, String.class).invoke(image, "com.ruisui.fangsong.latex", latex);
            if (!appendPageObject(image, bc)) throw new IllegalStateException("image append returned false");
            added.add(image);
            log("formula: visible image fallback rect=" + box);
        } catch (Throwable imageError) {
            logT("formula image fallback; rollback", imageError);
            for (Object a : added) try { removePageObject(a, bc); } catch (Throwable ignored) {}
            return 0;
        }
        ArrayList<Object> removed = new ArrayList<Object>();
        for (Object o : group) {
            try {
                if (!removePageObject(o, bc)) throw new IllegalStateException("removeObject returned false");
                removed.add(o);
            } catch (Throwable t) {
                logT("formula remove; rollback", t);
                for (Object a : added) try { removePageObject(a, bc); } catch (Throwable ignored) {}
                for (Object old : removed) try { appendPageObject(old, bc); } catch (Throwable ignored) {}
                return 0;
            }
        }
        pushUndo(group, added, sc);
        lastLatex = latex;
        log("formula: converted strokes=" + group.size() + " objects=" + added.size() + " latex=\"" + latex + "\" box=" + box);
        return added.size();
    }

    static void doFormula(int requested, boolean convert) {
        if (lastList == null || lastList.isEmpty() || page == null) { log("formula: no page/strokes"); return; }
        try {
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            ArrayList<Object> strokes = new ArrayList<Object>();
            for (Object o : lastList) if (sc.isInstance(o)) strokes.add(o);
            if (strokes.isEmpty()) { log("formula: no stroke objects"); return; }
            int count = requested <= 0 ? strokes.size() : Math.min(requested, strokes.size());
            ArrayList<Object> group = new ArrayList<Object>(strokes.subList(strokes.size() - count, strokes.size()));
            String latex = recognizeFormula(group);
            if (convert && !latex.isEmpty()) {
                synchronized (lock) {
                    modifying = true;
                    try {
                        int made = replaceWithFormula(group, latex, sc, bc);
                        if (made > 0) {
                            int newSize = lastList.size() - group.size() + made;
                            autoBaseline = newSize;
                            lastSeenSize = newSize;
                            lastKnownSize = newSize;
                        }
                    } finally { modifying = false; }
                }
            }
        } catch (Throwable t) { logT("doFormula", t); }
    }

    static void doRecognize() {
        if (lastList == null || lastList.isEmpty()) { log("recog: no strokes"); return; }
        try {
            Class<?> sc = strokeClass();
            ArrayList<Object> all = new ArrayList<Object>();
            for (Object o : lastList) if (sc.isInstance(o)) all.add(o);
            recognizeStrokes(all);
        } catch (Throwable t) { logT("doRecognize", t); }
    }

    // Render diagnostic glyphs without deleting or recognizing any existing
    // ink. Only objects created by inktest are tracked and removable here.
    static void clearInkTest() throws Exception {
        if (page == null || inkTestObjects.isEmpty()) return;
        synchronized (lock) {
            modifying = true;
            try {
                Class<?> bc = baseClass();
                int removed = 0;
                for (Object o : inkTestObjects) {
                    try { if (removePageObject(o, bc)) removed++; } catch (Throwable t) { logT("inktest remove", t); }
                }
                inkTestObjects.clear();
                log("inktest: cleared=" + removed);
            } finally { modifying = false; }
        }
    }

    static void doInkTest(String text, String variant, float x, float y) {
        if (page == null || lastList == null || lastList.isEmpty()) { log("inktest: no page/reference ink"); return; }
        try {
            loadMedians();
            Class<?> sc = strokeClass();
            Class<?> bc = baseClass();
            Object ref = null;
            for (Object o : lastList) if (sc.isInstance(o)) { ref = o; break; }
            if (ref == null) return;
            int color = (Integer) sc.getMethod("getColor").invoke(ref);
            float basePen = (Float) sc.getMethod("getPenSize").invoke(ref);
            String penName = (String) sc.getMethod("getPenName").invoke(ref);
            clearInkTest();
            synchronized (lock) {
                modifying = true;
                try {
                    int points = 0, strokes = 0;
                    float minPressure = Float.MAX_VALUE, maxPressure = 0f;
                    float minSize = Float.MAX_VALUE, maxSize = 0f;
                    float cursor = x;
                    float side = 130f;
                    for (int ci = 0; ci < text.length(); ci++) {
                        String ch = String.valueOf(text.charAt(ci));
                        JSONArray meds = medians.optJSONArray(ch);
                        if (meds != null) {
                            RectF cell = new RectF(cursor, y, cursor + side, y + side);
                            for (int si = 0; si < meds.length(); si++) {
                                Object ns = buildGlyphStroke(meds.getJSONArray(si), cell, color, glyphPenSize(cell), sc);
                                if (ns == null || !appendPageObject(ns, bc)) continue;
                                inkTestObjects.add(ns);
                                PointF[] pts = (PointF[]) sc.getMethod("getPoints").invoke(ns);
                                float[] pres = (float[]) sc.getMethod("getPressures").invoke(ns);
                                float size = (Float) sc.getMethod("getPenSize").invoke(ns);
                                points += pts.length;
                                strokes++;
                                minSize = Math.min(minSize, size);
                                maxSize = Math.max(maxSize, size);
                                for (float p : pres) { minPressure = Math.min(minPressure, p); maxPressure = Math.max(maxPressure, p); }
                            }
                        }
                        cursor += side + 20f;
                    }
                    log("inktest: variant=fangsong text=\"" + text + "\" strokes=" + strokes
                            + " points=" + points + " pressure=" + minPressure + ".." + maxPressure
                            + " penSize=" + minSize + ".." + maxSize + " pen=" + penName
                            + " base=" + basePen + " at=" + x + "," + y);
                } finally { modifying = false; }
            }
            refreshPageObjects();
            autoBaseline = lastList == null ? autoBaseline : lastList.size();
            lastSeenSize = autoBaseline;
            lastKnownSize = autoBaseline;
        } catch (Throwable t) { logT("inktest", t); }
    }

    // ---------- broadcast control ----------

    static void loadSettings() {
        if (settingsLoaded || appCtx == null) return;
        try {
            android.content.SharedPreferences p = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE);
            autoEnabled = p.getBoolean("auto", false);
            autoFormula = p.getBoolean("autoFormula", true);
            preferHanzi = p.getBoolean("preferHanzi", true);
            settingsLoaded = true;
            log("settings loaded: auto=" + autoEnabled + " autoFormula=" + autoFormula + " preferHanzi=" + preferHanzi);
        } catch (Throwable t) {
            // Keep the safe defaults if host preferences are temporarily unavailable.
            logT("settings load", t);
        }
    }

    static void saveSetting(String key, boolean value) {
        try {
            // These are rare user-control writes. commit() avoids losing
            // the last toggle when Notes is force-stopped immediately after it.
            boolean ok = appCtx.getSharedPreferences("fangsong", Context.MODE_PRIVATE)
                    .edit().putBoolean(key, value).commit();
            if (ok) log("setting saved: " + key + "=" + value);
            else log("setting save failed: " + key + "=" + value);
        } catch (Throwable t) { logT("setting save " + key, t); }
    }

    static PointF[] parseStrokePath(String path) {
        if (path == null || path.trim().isEmpty()) return null;
        String[] pairs = path.split(";");
        if (pairs.length < 2 || pairs.length > 4096) throw new IllegalArgumentException("path needs 2..4096 points");
        PointF[] pts = new PointF[pairs.length];
        for (int k = 0; k < pairs.length; k++) {
            String[] xy = pairs[k].split(",");
            if (xy.length != 2) throw new IllegalArgumentException("bad path point: " + pairs[k]);
            float x = Float.parseFloat(xy[0].trim()), y = Float.parseFloat(xy[1].trim());
            if (Float.isNaN(x) || Float.isNaN(y) || Float.isInfinite(x) || Float.isInfinite(y))
                throw new IllegalArgumentException("non-finite path point");
            pts[k] = new PointF(x, y);
        }
        return pts;
    }

    static void regReceiver() {
        try {
            Context ctx = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (ctx == null) return;
            appCtx = ctx;
            loadSettings();
            mainHandler = new Handler(Looper.getMainLooper());
            IntentFilter f = new IntentFilter("com.ruisui.fangsong.OP");
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    String op = i.getStringExtra("op");
                    log("bc op=" + op);
                    try {
                        if ("status".equals(op)) {
                            String state = "auto=" + autoEnabled + ",autoFormula=" + autoFormula + ",preferHanzi=" + preferHanzi;
                            log("status: " + state + " baseline=" + autoBaseline + " lastSeen=" + lastSeenSize
                                + " list=" + (lastList == null ? -1 : lastList.size()) + " page=" + (page != null)
                                + " undo=" + undoStack.size() + " latex=\"" + lastLatex + "\"");
                            // Ordered broadcasts (including `am broadcast`)
                            // receive both a compact string and typed extras.
                            Bundle values = new Bundle();
                            values.putBoolean("auto", autoEnabled);
                            values.putBoolean("autoFormula", autoFormula);
                            values.putBoolean("preferHanzi", preferHanzi);
                            setResultCode(1);
                            setResultData(state);
                            setResultExtras(values);
                        }
                        if ("preferhanzi".equals(op)) {
                            preferHanzi = i.getBooleanExtra("on", true);
                            saveSetting("preferHanzi", preferHanzi);
                            log("preferHanzi=" + preferHanzi);
                        }
                        if ("formulaon".equals(op) || "formulaoff".equals(op)) {
                            autoFormula = "formulaon".equals(op);
                            saveSetting("autoFormula", autoFormula);
                            log("autoFormula=" + autoFormula);
                        }
                        if ("latex".equals(op)) log("last latex=\"" + lastLatex + "\"");
                        if ("on".equals(op)) {
                            autoEnabled = true;
                            saveSetting("auto", true);
                            int n = lastList == null ? 0 : lastList.size();
                            autoBaseline = n; lastSeenSize = n; lastKnownSize = n;
                            log("auto ON baseline=" + n);
                        }
                        if ("off".equals(op)) {
                            autoEnabled = false;
                            saveSetting("auto", false);
                            if (pendingTask != null && mainHandler != null) { mainHandler.removeCallbacks(pendingTask); pendingTask = null; }
                            log("auto OFF");
                        }
                        if ("tryconvert".equals(op)) {
                            if (lastList == null || lastList.isEmpty()) { log("tryconvert: no strokes"); }
                            else {
                                autoBaseline = Math.max(0, lastList.size() - i.getIntExtra("n", lastList.size()));
                                lastSeenSize = lastList.size();
                                processNewGroup(true);
                            }
                        }
                        if ("inktest".equals(op)) {
                            String text = i.getStringExtra("text");
                            if (text == null || text.isEmpty()) text = "工等周围";
                            doInkTest(text, i.getStringExtra("variant"),
                                    i.getFloatExtra("x", 180f), i.getFloatExtra("y", 1380f));
                        }
                        if ("inkclear".equals(op)) {
                            clearInkTest();
                            refreshPageObjects();
                            autoBaseline = lastList == null ? autoBaseline : lastList.size();
                            lastSeenSize = autoBaseline;
                            lastKnownSize = autoBaseline;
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
                            // Deterministic ink injection for integration tests;
                            // no replacement/recognition is invoked by this op.
                            Class<?> sc = strokeClass();
                            float x1 = i.getFloatExtra("x", 200f), y1 = i.getFloatExtra("y", 1200f);
                            float x2 = i.getFloatExtra("x2", 380f), y2 = i.getFloatExtra("y2", y1);
                            PointF[] pts = parseStrokePath(i.getStringExtra("path"));
                            if (pts == null) {
                                pts = new PointF[10];
                                for (int k = 0; k < 10; k++) {
                                    float t = k / 9f;
                                    pts[k] = new PointF(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t);
                                }
                            }
                            float[] pr = new float[pts.length]; int[] ts = new int[pts.length];
                            for (int k = 0; k < pts.length; k++) { pr[k] = 1f; ts[k] = k * 10; }
                            Object ns = sc.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                                .newInstance("com.samsung.android.sdk.pen.pen.preload.InkPen2", pts, pr, ts);
                            sc.getMethod("setColor", int.class).invoke(ns, i.getIntExtra("color", 0xFF0000FF));
                            sc.getMethod("setPenSize", float.class).invoke(ns, 4f);
                            Object r = appendPageObject(ns, baseClass());
                            log("addstroke append -> " + r + " points=" + pts.length + " p=" + pts[0].x + "," + pts[0].y
                                + "-" + pts[pts.length - 1].x + "," + pts[pts.length - 1].y);
                            // Force the same public getObjectList path used by
                            // Notes; the hooked observer owns the quiet-period timer.
                            refreshPageObjects();
                        }
                        if ("recog".equals(op)) doRecognize();
                        if ("formula".equals(op)) doFormula(i.getIntExtra("n", 0), i.getBooleanExtra("convert", false));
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
                            if (p.args != null && p.args.length > 0 && p.args[0] instanceof Integer)
                                pageHandle = (Integer) p.args[0];
                            lastList = l;
                            lastKnownSize = n;
                            if (n != lastLoggedSize) { lastLoggedSize = n; log("list size=" + n); }
                            if (!reg) regReceiver();
                            if (autoBaseline < 0) { autoBaseline = n; lastSeenSize = n; return; }
                            if (n < autoBaseline) { autoBaseline = n; lastSeenSize = n; return; } // deletion/undo
                            if (n > autoBaseline && n > lastSeenSize) {
                                lastSeenSize = n;
                                if (autoEnabled) {
                                    log("auto: strokes " + autoBaseline + "->" + n + ", wait " + AUTO_DEBOUNCE_MS + "ms");
                                    scheduleAuto(AUTO_DEBOUNCE_MS);
                                }
                            }
                        }
                    } catch (Throwable t) { logT("hook", t); }
                }
            });
            XposedBridge.hookAllMethods(wp, "getObjectList", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.thisObject == null || !(p.getResult() instanceof List)) return;
                        List<?> l = (List<?>) p.getResult();
                        if (l.isEmpty()) return; // ignore background empty-page probes
                        synchronized (lock) {
                            String id = null;
                            try { id = (String) p.thisObject.getClass().getMethod("getId").invoke(p.thisObject); }
                            catch (Throwable ignored) {}
                            boolean changed = id != null ? !id.equals(lastPageId) : lastPage != p.thisObject;
                            page = p.thisObject; // newest live wrapper for this page
                            if (changed) {
                                lastPage = p.thisObject;
                                lastPageId = id;
                                lastList = l;
                                autoBaseline = l.size();
                                lastSeenSize = l.size();
                                lastKnownSize = l.size();
                                if (pendingTask != null && mainHandler != null) {
                                    mainHandler.removeCallbacks(pendingTask);
                                    pendingTask = null;
                                }
                                log("page changed; id=" + id + " baseline=" + l.size());
                            }
                        }
                        if (!reg) regReceiver();
                    } catch (Throwable t) { logT("capture page", t); }
                }
            });
            log("hooked v" + VERSION);
        } catch (Throwable t) { logT("wp fail", t); }
    }
}
