package com.ruisui.fangsong;

import android.graphics.PointF;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.GlyphRenderer;
import com.ruisui.fangsong.core.PageTracker;
import com.ruisui.fangsong.core.StrokeSpec;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Reflection bridge limited to Samsung Notes' public SPen document classes. */
final class SamsungBridge {
    private static Class<?> strokeClass;
    private static Class<?> baseClass;
    private static Method objectIdMethod;
    private static Method objectHandleMethod;
    private static Method strokeGetPointsMethod;
    private static Method strokeGetColorMethod;
    private static Method strokeGetPenSizeMethod;
    private static Method strokeGetPenNameMethod;
    private static Method strokeGetPressuresMethod;
    private static Method strokeGetTimeStampsMethod;
    private static Method strokeSetColorMethod;
    private static Method strokeSetPenSizeMethod;
    private static Method strokeSetCurveEnabledMethod;
    private static Constructor<?> strokeConstructor;

    private SamsungBridge() {}

    static synchronized void init(ClassLoader cl) throws Exception {
        // 先将全部类与反射句柄解析到局部变量，全部完成后再一次性发布到静态字段，
        // 避免在调用或重入期间将已就绪的静态反射成员瞬时置空。
        Class<?> resolvedStrokeClass = Class.forName(
                "com.samsung.android.sdk.pen.document.SpenObjectStroke", false, cl);
        Class<?> resolvedBaseClass = Class.forName(
                "com.samsung.android.sdk.pen.document.SpenObjectBase", false, cl);
        Method resolvedObjectIdMethod = null;
        Method resolvedObjectHandleMethod = null;
        Method resolvedStrokeGetPointsMethod = null;
        Method resolvedStrokeGetColorMethod = null;
        Method resolvedStrokeGetPenSizeMethod = null;
        Method resolvedStrokeGetPenNameMethod = null;
        Method resolvedStrokeGetPressuresMethod = null;
        Method resolvedStrokeGetTimeStampsMethod = null;
        Method resolvedStrokeSetColorMethod = null;
        Method resolvedStrokeSetPenSizeMethod = null;
        Method resolvedStrokeSetCurveEnabledMethod = null;
        Constructor<?> resolvedStrokeConstructor = null;
        try { resolvedObjectIdMethod = resolvedBaseClass.getMethod("getId"); } catch (Throwable ignored) {}
        try { resolvedObjectHandleMethod = resolvedBaseClass.getMethod("getRuntimeHandle"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetPointsMethod = resolvedStrokeClass.getMethod("getPoints"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetColorMethod = resolvedStrokeClass.getMethod("getColor"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetPenSizeMethod = resolvedStrokeClass.getMethod("getPenSize"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetPenNameMethod = resolvedStrokeClass.getMethod("getPenName"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetPressuresMethod = resolvedStrokeClass.getMethod("getPressures"); } catch (Throwable ignored) {}
        try { resolvedStrokeGetTimeStampsMethod = resolvedStrokeClass.getMethod("getTimeStamps"); } catch (Throwable ignored) {}
        try { resolvedStrokeSetColorMethod = resolvedStrokeClass.getMethod("setColor", int.class); } catch (Throwable ignored) {}
        try { resolvedStrokeSetPenSizeMethod = resolvedStrokeClass.getMethod("setPenSize", float.class); } catch (Throwable ignored) {}
        try { resolvedStrokeSetCurveEnabledMethod = resolvedStrokeClass.getMethod("setCurveEnabled", boolean.class); } catch (Throwable ignored) {}
        try {
            resolvedStrokeConstructor = resolvedStrokeClass.getConstructor(
                    String.class, PointF[].class, float[].class, int[].class);
        } catch (Throwable ignored) {}
        strokeClass = resolvedStrokeClass;
        baseClass = resolvedBaseClass;
        objectIdMethod = resolvedObjectIdMethod;
        objectHandleMethod = resolvedObjectHandleMethod;
        strokeGetPointsMethod = resolvedStrokeGetPointsMethod;
        strokeGetColorMethod = resolvedStrokeGetColorMethod;
        strokeGetPenSizeMethod = resolvedStrokeGetPenSizeMethod;
        strokeGetPenNameMethod = resolvedStrokeGetPenNameMethod;
        strokeGetPressuresMethod = resolvedStrokeGetPressuresMethod;
        strokeGetTimeStampsMethod = resolvedStrokeGetTimeStampsMethod;
        strokeSetColorMethod = resolvedStrokeSetColorMethod;
        strokeSetPenSizeMethod = resolvedStrokeSetPenSizeMethod;
        strokeSetCurveEnabledMethod = resolvedStrokeSetCurveEnabledMethod;
        strokeConstructor = resolvedStrokeConstructor;
    }

    /** Stable public object keys (UUID and native runtime handle), no geometry. */
    static PageTracker.ObjectKey objectKey(Object obj) {
        String id = null;
        int handle = 0;
        if (obj != null) {
            if (objectIdMethod != null) {
                try {
                    Object v = objectIdMethod.invoke(obj);
                    if (v instanceof String) id = (String) v;
                } catch (Throwable ignored) {}
            }
            if (objectHandleMethod != null) {
                try {
                    Object v = objectHandleMethod.invoke(obj);
                    if (v instanceof Integer) handle = (Integer) v;
                } catch (Throwable ignored) {}
            }
        }
        return new PageTracker.ObjectKey(id, handle);
    }

    static Class<?> baseClass() {
        if (baseClass == null) throw new IllegalStateException("bridge not initialized");
        return baseClass;
    }

    static Class<?> strokeClass() {
        if (strokeClass == null) throw new IllegalStateException("bridge not initialized");
        return strokeClass;
    }

    static boolean isStroke(Object o) {
        return o != null && strokeClass != null && strokeClass.isInstance(o);
    }

    /**
     * Lightweight endpoint probe for fallback undo reconciliation without
     * allocating {@code ArrayList<Geom.Point>} or per-point objects.
     * Fills {@code out5 = {pointCount, x0, y0, xLast, yLast}}.
     */
    static boolean strokeEndpoints(Object stroke, float[] out5) {
        if (out5 == null || out5.length < 5 || !isStroke(stroke)
                || strokeGetPointsMethod == null) {
            return false;
        }
        try {
            PointF[] pts = (PointF[]) strokeGetPointsMethod.invoke(stroke);
            if (pts == null || pts.length < 2) return false;
            PointF first = pts[0];
            PointF last = pts[pts.length - 1];
            if (first == null || last == null) return false;
            out5[0] = pts.length;
            out5[1] = first.x;
            out5[2] = first.y;
            out5[3] = last.x;
            out5[4] = last.y;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static List<Geom.Point> points(Object stroke) {
        if (!isStroke(stroke) || strokeGetPointsMethod == null) return null;
        try {
            PointF[] pts = (PointF[]) strokeGetPointsMethod.invoke(stroke);
            if (pts == null) return null;
            ArrayList<Geom.Point> out = new ArrayList<Geom.Point>(pts.length);
            for (PointF p : pts) {
                if (p == null) return null;
                out.add(new Geom.Point(p.x, p.y));
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    static int color(Object stroke) throws Exception {
        if (strokeClass == null) throw new IllegalStateException("bridge not initialized");
        Method m = strokeGetColorMethod != null
                ? strokeGetColorMethod : strokeClass.getMethod("getColor");
        return (Integer) m.invoke(stroke);
    }

    static float penSize(Object stroke) {
        if (!isStroke(stroke) || strokeGetPenSizeMethod == null) return -1f;
        try {
            Object v = strokeGetPenSizeMethod.invoke(stroke);
            return v instanceof Float ? (Float) v : -1f;
        } catch (Throwable t) {
            return -1f;
        }
    }

    static String penName(Object stroke) {
        if (!isStroke(stroke) || strokeGetPenNameMethod == null) return null;
        try {
            Object v = strokeGetPenNameMethod.invoke(stroke);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static Object createStroke(StrokeSpec spec) throws Exception {
        if (spec == null) throw new IllegalArgumentException("null stroke spec");
        if (!GlyphRenderer.FIXED_PEN_NAME.equals(spec.penName)) {
            throw new IllegalArgumentException("generated strokes must use InkPen2");
        }
        // StrokeSpec 仅一次性消费，直接传递数组避免进入宿主构造器前的冗余克隆。
        return newStroke(spec.penName, spec.color, spec.penSize,
                spec.xs, spec.ys, spec.pressures, spec.timestamps, false);
    }

    private static Object newStroke(String penName, int color, float penSize,
            float[] xs, float[] ys, float[] pressures, int[] timestamps,
            boolean cloneArrays) throws Exception {
        if (strokeClass == null) throw new IllegalStateException("bridge not initialized");
        if (penName == null) penName = GlyphRenderer.FIXED_PEN_NAME;
        PointF[] pts = new PointF[xs.length];
        for (int i = 0; i < xs.length; i++) pts[i] = new PointF(xs[i], ys[i]);
        Constructor<?> ctor = strokeConstructor != null
                ? strokeConstructor
                : strokeClass.getConstructor(String.class, PointF[].class, float[].class, int[].class);
        float[] passedPressures = cloneArrays ? pressures.clone() : pressures;
        int[] passedTimestamps = cloneArrays ? timestamps.clone() : timestamps;
        Object stroke = ctor.newInstance(penName, pts, passedPressures, passedTimestamps);
        Method setColor = strokeSetColorMethod != null
                ? strokeSetColorMethod : strokeClass.getMethod("setColor", int.class);
        setColor.invoke(stroke, color);
        Method setPenSize = strokeSetPenSizeMethod != null
                ? strokeSetPenSizeMethod : strokeClass.getMethod("setPenSize", float.class);
        setPenSize.invoke(stroke, penSize);
        // Samsung renders the point sequence as one smooth curve; without this
        // the densified polyline shows corner facets between segments.
        if (strokeSetCurveEnabledMethod != null) {
            try {
                strokeSetCurveEnabledMethod.invoke(stroke, true);
            } catch (Throwable ignored) {}
        }
        return stroke;
    }

    private static ClassLoader hostCl() {
        ClassLoader cl = strokeClass == null ? null : strokeClass.getClassLoader();
        if (cl == null) throw new IllegalStateException("bridge not initialized");
        return cl;
    }

    /** Deep snapshot of an existing stroke for in-memory undo. */
    static final class StrokeData {
        final String penName;
        final int color;
        final float penSize;
        final float[] xs;
        final float[] ys;
        final float[] pressures;
        final int[] timestamps;
        final PageTracker.ObjectKey objectKey;

        private StrokeData(String penName, int color, float penSize,
                float[] xs, float[] ys, float[] pressures, int[] timestamps,
                PageTracker.ObjectKey objectKey) {
            this.penName = penName;
            this.color = color;
            this.penSize = penSize;
            this.xs = xs;
            this.ys = ys;
            this.pressures = pressures;
            this.timestamps = timestamps;
            this.objectKey = objectKey;
        }

        static StrokeData from(Object stroke) throws Exception {
            if (!isStroke(stroke)) throw new IllegalArgumentException("not a stroke");
            PageTracker.ObjectKey key = objectKey(stroke);
            Method getPenName = strokeGetPenNameMethod != null
                    ? strokeGetPenNameMethod : strokeClass.getMethod("getPenName");
            String pen = (String) getPenName.invoke(stroke);
            if (pen == null) pen = GlyphRenderer.FIXED_PEN_NAME;
            Method getColor = strokeGetColorMethod != null
                    ? strokeGetColorMethod : strokeClass.getMethod("getColor");
            int color = (Integer) getColor.invoke(stroke);
            Method getPenSize = strokeGetPenSizeMethod != null
                    ? strokeGetPenSizeMethod : strokeClass.getMethod("getPenSize");
            float size = (Float) getPenSize.invoke(stroke);
            Method getPoints = strokeGetPointsMethod != null
                    ? strokeGetPointsMethod : strokeClass.getMethod("getPoints");
            PointF[] pts = (PointF[]) getPoints.invoke(stroke);
            if (pts == null || pts.length < 2) throw new IllegalStateException("invalid original stroke points");
            int n = pts.length;
            float[] xs = new float[n];
            float[] ys = new float[n];
            for (int i = 0; i < n; i++) {
                xs[i] = pts[i].x;
                ys[i] = pts[i].y;
            }
            float[] pres = null;
            int[] ts = null;
            if (strokeGetPressuresMethod != null) {
                try { pres = (float[]) strokeGetPressuresMethod.invoke(stroke); }
                catch (Throwable ignored) {}
            }
            if (strokeGetTimeStampsMethod != null) {
                try { ts = (int[]) strokeGetTimeStampsMethod.invoke(stroke); }
                catch (Throwable ignored) {}
            }
            if (pres == null || pres.length != n) {
                pres = new float[n];
                for (int i = 0; i < n; i++) pres[i] = 1f;
            } else {
                pres = pres.clone();
            }
            if (ts == null || ts.length != n) {
                ts = new int[n];
                for (int i = 0; i < n; i++) ts[i] = i * 10;
            } else {
                ts = ts.clone();
            }
            return new StrokeData(pen, color, size, xs, ys, pres, ts, key);
        }

        Object build() throws Exception {
            // 撤销快照可能被多次还原，必须保留数组克隆隔离保护。
            return newStroke(penName, color, penSize, xs, ys, pressures, timestamps, true);
        }
    }
}
