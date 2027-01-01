package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders the pending line images for the :ocr process ahead of the actual
 * conversion. Grouping uses the same {@link Geom#splitSpatialGroups} the
 * converter uses, so a prefetched image usually matches the converted line
 * byte-for-byte; a mismatch simply misses the cache and the conversion falls
 * back to HWR text. Pure Java, bounded, no Android dependency.
 */
public final class OcrPrefetchPlanner {
    private OcrPrefetchPlanner() {}

    public static List<LineImage> plan(List<List<Geom.Point>> strokes) {
        ArrayList<LineImage> images = new ArrayList<LineImage>();
        if (strokes == null || strokes.isEmpty()) return images;
        if (strokes.size() > OcrProtocol.MAX_RENDER_STROKES) return images;
        final ArrayList<List<Geom.Point>> valid = new ArrayList<List<Geom.Point>>();
        for (List<Geom.Point> s : strokes) {
            if (s == null || s.size() < 2) continue;
            valid.add(s);
        }
        if (valid.isEmpty()) return images;
        List<List<List<Geom.Point>>> lines = Geom.splitSpatialGroups(valid,
                new Geom.BoxOf<List<Geom.Point>>() {
                    @Override public Geom.Box boxOf(List<Geom.Point> item) {
                        if (Geom.shapeOf(item) == null) return null;
                        try {
                            return Geom.bbox(item);
                        } catch (IllegalArgumentException bad) {
                            return null;
                        }
                    }
                });
        for (List<List<Geom.Point>> line : lines) {
            LineImage image = OcrLineRenderer.render(line);
            if (image != null) images.add(image);
            if (images.size() >= 4) break;
        }
        return images;
    }

    /** Computes a bounded rescore prefetch key for a candidate line + page context. */
    public static long rescorePrefetchKey(String hwrVisible,
            SentenceCandidateRescorer.CandidateSlot[] slots,
            List<String> pageTerms, int maxAmbiguousLm) {
        if (hwrVisible == null || hwrVisible.isEmpty() || slots == null
                || slots.length != hwrVisible.length()) {
            return 0L;
        }
        return new OcrIpcCodec.RescoreRequest(
                hwrVisible, slots, pageTerms, maxAmbiguousLm).cacheKeyHash;
    }
}
