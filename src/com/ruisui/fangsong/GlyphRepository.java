package com.ruisui.fangsong;

import android.content.Context;
import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.GlyphLruCache;
import com.ruisui.fangsong.core.GlyphStreamReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only access to the module's own gzip glyph asset. */
final class GlyphRepository {
    private final JSONObject root;
    private final GlyphLruCache cache = new GlyphLruCache(GlyphLruCache.DEFAULT_MAX_ENTRIES);

    GlyphRepository(Context appCtx, String modulePackage) throws Exception {
        Context mod = appCtx.createPackageContext(modulePackage, 2);
        String json;
        try (InputStream raw = mod.getAssets().open("glyphs.txt")) {
            json = GlyphStreamReader.readGzipUtf8(raw);
        }
        root = new JSONObject(json);
        if (root.length() == 0) throw new IllegalStateException("empty glyph asset");
    }

    GlyphRepository(InputStream rawGzipStream) throws Exception {
        String json = GlyphStreamReader.readGzipUtf8(rawGzipStream);
        root = new JSONObject(json);
        if (root.length() == 0) throw new IllegalStateException("empty glyph asset");
    }

    int size() { return root.length(); }

    int cacheSize() { return cache.size(); }

    boolean hasGlyph(char ch) {
        JSONArray a = root.optJSONArray(String.valueOf(ch));
        return a != null && a.length() > 0;
    }

    /**
     * v113: every character comes from the P6 monoline-ballpoint glyph asset
     * (all 9574 characters, Make Me a Hanzi stroke order + P6 skeleton design).
     * The caller must treat each returned list as ONE logical pen stroke.
     */
    List<List<Geom.Point>> getGlyph(char ch) {
        return getSkeletonGlyph(ch);
    }

    List<List<Geom.Point>> getSkeletonGlyph(char ch) {
        List<List<Geom.Point>> cached = cache.get(ch);
        if (cached != null) return cached;

        JSONArray rawStrokes = root.optJSONArray(String.valueOf(ch));
        if (rawStrokes == null) return Collections.emptyList();

        ArrayList<List<Geom.Point>> strokes =
                new ArrayList<List<Geom.Point>>(rawStrokes.length());
        for (int si = 0; si < rawStrokes.length(); si++) {
            JSONArray arr = rawStrokes.optJSONArray(si);
            if (arr == null) continue;
            // Support both [radius, [[x,y],...]] and [[x,y],...] shapes.
            JSONArray ptsArr = arr;
            if (arr.length() > 0 && arr.opt(0) instanceof Number) {
                ptsArr = arr.optJSONArray(1);
            }
            if (ptsArr == null) continue;
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(ptsArr.length());
            for (int k = 0; k < ptsArr.length(); k++) {
                JSONArray pt = ptsArr.optJSONArray(k);
                if (pt == null) continue;
                double dx = pt.optDouble(0, Double.NaN);
                double dy = pt.optDouble(1, Double.NaN);
                if (Double.isNaN(dx) || Double.isInfinite(dx)
                        || Double.isNaN(dy) || Double.isInfinite(dy)) continue;
                float x = (float) dx;
                float y = (float) dy;
                Geom.Point p = new Geom.Point(x, y);
                if (!Geom.validPoint(p)) continue;
                pts.add(p);
            }
            if (pts.size() >= 2) {
                strokes.add(Collections.unmodifiableList(pts));
            }
        }
        List<List<Geom.Point>> immutable = strokes.isEmpty()
                ? Collections.<List<Geom.Point>>emptyList()
                : Collections.unmodifiableList(strokes);
        cache.put(ch, immutable);
        return immutable;
    }
}
