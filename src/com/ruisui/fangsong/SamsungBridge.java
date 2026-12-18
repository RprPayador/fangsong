package com.ruisui.fangsong;

import android.graphics.PointF;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.GlyphRenderer;
import com.ruisui.fangsong.core.PageTracker;
import com.ruisui.fangsong.core.StrokeSpec;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Reflection bridge limited to Samsung Notes' public SPen document classes. */
final class SamsungBridge {
    private static Class<?> strokeClass;
    private static Class<?> baseClass;
    private static Method objectIdMethod;
    private static Method objectHandleMethod;

    private SamsungBridge() {}

    static void init(ClassLoader cl) throws Exception {
        strokeClass = Class.forName("com.samsung.android.sdk.pen.document.SpenObjectStroke", false, cl);
        baseClass = Class.forName("com.samsung.android.sdk.pen.document.SpenObjectBase", false, cl);
        try { objectIdMethod = baseClass.getMethod("getId"); } catch (Throwable ignored) {}
        try { objectHandleMethod = baseClass.getMethod("getRuntimeHandle"); } catch (Throwable ignored) {}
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

    static List<Geom.Point> points(Object stroke) {
        if (!isStroke(stroke)) return null;
        try {
            PointF[] pts = (PointF[]) strokeClass.getMethod("getPoints").invoke(stroke);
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
        return (Integer) strokeClass.getMethod("getColor").invoke(stroke);
    }

    static float penSize(Object stroke) {
        if (!isStroke(stroke)) return -1f;
        try {
            Object v = strokeClass.getMethod("getPenSize").invoke(stroke);
            return v instanceof Float ? (Float) v : -1f;
        } catch (Throwable t) {
            return -1f;
        }
    }

    static String penName(Object stroke) {
        if (!isStroke(stroke)) return null;
        try {
            Object v = strokeClass.getMethod("getPenName").invoke(stroke);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static Object createStroke(StrokeSpec spec) throws Exception {
        if (!GlyphRenderer.FIXED_PEN_NAME.equals(spec.penName)) {
            throw new IllegalArgumentException("generated strokes must use InkPen2");
        }
        return newStroke(spec.penName, spec.color, spec.penSize,
                spec.xs, spec.ys, spec.pressures, spec.timestamps);
    }

    private static Object newStroke(String penName, int color, float penSize,
            float[] xs, float[] ys, float[] pressures, int[] timestamps) throws Exception {
        if (strokeClass == null) throw new IllegalStateException("bridge not initialized");
        if (penName == null) penName = GlyphRenderer.FIXED_PEN_NAME;
        PointF[] pts = new PointF[xs.length];
        for (int i = 0; i < xs.length; i++) pts[i] = new PointF(xs[i], ys[i]);
        Object stroke = strokeClass.getConstructor(String.class, PointF[].class, float[].class, int[].class)
                .newInstance(penName, pts, pressures.clone(), timestamps.clone());
        strokeClass.getMethod("setColor", int.class).invoke(stroke, color);
        strokeClass.getMethod("setPenSize", float.class).invoke(stroke, penSize);
        // Samsung renders the point sequence as one smooth curve; without this
        // the densified polyline shows corner facets between segments.
        try {
            strokeClass.getMethod("setCurveEnabled", boolean.class).invoke(stroke, true);
        } catch (Throwable ignored) {}
        return stroke;
    }

    /**
     * Builds a visible SpenObjectImage for a rendered formula bitmap. Only
     * public SpenObjectImage/SpenObjectBase methods are used; no native hook,
     * no hidden page API and no Formula/Math container (the historical
     * Formula+Image path is not needed to show a result and its editor bridge
     * was never verified on this device).
     *
     * The target box preserves the rendered bitmap's aspect ratio (see
     * FormulaPlacement) instead of stretching it into the handwriting box.
     */
    static Object createFormulaImage(android.graphics.Bitmap bitmap, Geom.Box box, int color,
            String latex) throws Exception {
        return createFormulaImage(bitmap, box, color, latex, -1f);
    }

    static Object createFormulaImage(android.graphics.Bitmap bitmap, Geom.Box box, int color,
            String latex, float maxWidth) throws Exception {
        if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            throw new IllegalArgumentException("invalid formula bitmap");
        }
        if (!Geom.validBox(box)) throw new IllegalArgumentException("invalid formula box");
        float widthLimit = maxWidth > 0f ? maxWidth : com.ruisui.fangsong.core.FormulaPlacement.maxWidthFor(box);
        Geom.Box target = com.ruisui.fangsong.core.FormulaPlacement.fit(
                bitmap.getWidth(), bitmap.getHeight(), box, widthLimit,
                com.ruisui.fangsong.core.FormulaPlacement.MAX_HEIGHT);
        if (target == null) throw new IllegalArgumentException("unsafe formula placement");
        Class<?> imageClass = Class.forName(
                "com.samsung.android.sdk.pen.document.SpenObjectImage", false, hostCl());
        Object image = imageClass.getConstructor().newInstance();
        // Public SpenObjectImage.setImage(Bitmap, Rect) also supplies the source
        // rect; the single-argument overload leaves it null and Notes may drop
        // the object when it is appended.
        android.graphics.Rect src = new android.graphics.Rect(0, 0,
                bitmap.getWidth(), bitmap.getHeight());
        imageClass.getMethod("setImage", android.graphics.Bitmap.class,
                android.graphics.Rect.class).invoke(image, bitmap, src);
        baseClass().getMethod("setRect", android.graphics.RectF.class, boolean.class)
                .invoke(image, new android.graphics.RectF(target.left, target.top,
                        target.right, target.bottom), true);
        if (latex != null && latex.length() > 0) {
            baseClass().getMethod("setExtraDataString", String.class, String.class)
                    .invoke(image, "com.ruisui.fangsong.latex", latex);
        }
        return image;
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

        private StrokeData(String penName, int color, float penSize,
                float[] xs, float[] ys, float[] pressures, int[] timestamps) {
            this.penName = penName;
            this.color = color;
            this.penSize = penSize;
            this.xs = xs;
            this.ys = ys;
            this.pressures = pressures;
            this.timestamps = timestamps;
        }

        static StrokeData from(Object stroke) throws Exception {
            if (!isStroke(stroke)) throw new IllegalArgumentException("not a stroke");
            String pen = (String) strokeClass.getMethod("getPenName").invoke(stroke);
            if (pen == null) pen = GlyphRenderer.FIXED_PEN_NAME;
            int color = (Integer) strokeClass.getMethod("getColor").invoke(stroke);
            float size = (Float) strokeClass.getMethod("getPenSize").invoke(stroke);
            PointF[] pts = (PointF[]) strokeClass.getMethod("getPoints").invoke(stroke);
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
            try { pres = (float[]) strokeClass.getMethod("getPressures").invoke(stroke); }
            catch (Throwable ignored) {}
            try { ts = (int[]) strokeClass.getMethod("getTimeStamps").invoke(stroke); }
            catch (Throwable ignored) {}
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
            return new StrokeData(pen, color, size, xs, ys, pres, ts);
        }

        Object build() throws Exception {
            return newStroke(penName, color, penSize, xs, ys, pressures, timestamps);
        }
    }
}
