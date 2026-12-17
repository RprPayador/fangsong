package com.ruisui.fangsong;

import android.content.Context;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.HandWrittenGlyphs;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only access to the module's own gzip glyph asset. */
final class GlyphRepository {
    private final JSONObject root;

    GlyphRepository(Context appCtx, String modulePackage) throws Exception {
        InputStream in = null;
        try {
            Context mod = appCtx.createPackageContext(modulePackage, 2);
            in = new GZIPInputStream(mod.getAssets().open("glyphs.txt"));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            root = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        if (root.length() == 0) throw new IllegalStateException("empty glyph asset");
    }

    int size() { return root.length(); }

    boolean hasGlyph(char ch) {
        if (HandWrittenGlyphs.has(ch)) return true;
        JSONArray a = root.optJSONArray(String.valueOf(ch));
        return a != null && a.length() > 0;
    }

    /**
     * Hand-authored stroke-order centre lines when available (手写转字体八中),
     * otherwise the font-derived skeleton. The caller must treat each returned
     * list as ONE logical pen stroke.
     */
    List<List<Geom.Point>> getGlyph(char ch) {
        if (HandWrittenGlyphs.has(ch)) return HandWrittenGlyphs.strokes(ch);
        return getSkeletonGlyph(ch);
    }

    List<List<Geom.Point>> getSkeletonGlyph(char ch) {
        ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
        JSONArray rawStrokes = root.optJSONArray(String.valueOf(ch));
        if (rawStrokes == null) return strokes;
        for (int si = 0; si < rawStrokes.length(); si++) {
            JSONArray arr = rawStrokes.optJSONArray(si);
            if (arr == null) continue;
            // Support both [radius, [[x,y],...]] and [[x,y],...] shapes.
            JSONArray ptsArr = arr;
            if (arr.length() > 0 && arr.opt(0) instanceof Number) {
                ptsArr = arr.optJSONArray(1);
            }
            if (ptsArr == null) continue;
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>();
            for (int k = 0; k < ptsArr.length(); k++) {
                JSONArray pt = ptsArr.optJSONArray(k);
                if (pt == null) continue;
                double dx = pt.optDouble(0, Double.NaN);
                double dy = pt.optDouble(1, Double.NaN);
                if (Double.isNaN(dx) || Double.isInfinite(dx)
                        || Double.isNaN(dy) || Double.isInfinite(dy)) continue;
                float x = (float) dx;
                float y = (float) dy;
                if (!Geom.validPoint(new Geom.Point(x, y))) continue;
                pts.add(new Geom.Point(x, y));
            }
            if (pts.size() >= 2) strokes.add(pts);
        }
        return strokes;
    }
}
