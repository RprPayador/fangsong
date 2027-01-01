package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Conservative geometry filter: annotations stay untouched. */
public final class MarkerFilter {
    private static final float CIRCLE_SCALE_RATIO = 1.65f;
    private static final float MULTI_CHAR_LINE_RATIO = 1.85f;
    private static final float CLUSTER_MERGE_GAP_RATIO = 0.12f;
    private static final float MULTI_CLUSTER_MIN_SPAN_RATIO = 0.80f;
    private static final float MULTI_CLUSTER_MIN_WIDTH_RATIO = 1.45f;

    private MarkerFilter() {}

    public static boolean isAnnotation(List<Geom.Point> stroke, List<List<Geom.Point>> group) {
        Geom.Shape s = Geom.shapeOf(stroke);
        if (s == null || s.box == null) return true;
        Geom.Box box = s.box;
        float longest = Math.max(box.width(), box.height());
        float shortest = Math.max(1f, Math.min(box.width(), box.height()));

        float aspect = longest / shortest;
        if (!s.closed && longest > 50f) {
            // Catch elongated zig-zag scribble-outs or extreme dense scratch-outs
            // while preserving compact single-stroke cursive CJK characters.
            boolean elongatedScribble = s.reversals >= 5 && s.length > longest * 6.0f
                    && aspect >= 1.8f;
            boolean denseScribble = s.reversals >= 7 && s.length > longest * 7.5f;
            if (elongatedScribble || denseScribble) {
                return true;
            }
        }

        int groupSize = group == null ? 1 : group.size();
        if (groupSize <= 1) {
            // A lone tiny dot is an annotation; dots inside a multi-stroke
            // group remain valid Chinese ink.
            if (longest <= 12f && s.length <= 30f) return true;
            return longest > 350f && longest / shortest > 5.5f && s.straight > 0.965f;
        }

        ArrayList<Geom.Shape> shapes = new ArrayList<Geom.Shape>(groupSize);
        Geom.Box all = null;
        for (int i = 0; i < groupSize; i++) {
            List<Geom.Point> other = group.get(i);
            Geom.Shape os = other == stroke ? s : Geom.shapeOf(other);
            shapes.add(os);
            if (os != null && os.box != null) {
                if (all == null) all = os.box.copy();
                else all.include(os.box);
            }
        }
        if (all == null) return false;

        float charScale = estimateCharScale(stroke, group, shapes, all);

        if (!s.closed && longest > 50f && s.reversals >= 4
                && s.length > longest * 5.5f && longest > charScale * CIRCLE_SCALE_RATIO) {
            return true;
        }

        if (s.closed) {
            ArrayList<Geom.Box> enclosed = new ArrayList<Geom.Box>();
            for (int i = 0; i < groupSize; i++) {
                if (group.get(i) == stroke) continue;
                Geom.Shape os = shapes.get(i);
                if (os == null || os.box == null) continue;
                Geom.Box b = os.box;
                if (box.contains(b.centerX(), b.centerY())
                        && box.width() > b.width() * 1.15f
                        && box.height() > b.height() * 1.15f) {
                    enclosed.add(b);
                }
            }
            if (!enclosed.isEmpty()) {
                boolean spansLarge = box.width() > charScale * CIRCLE_SCALE_RATIO
                        || box.height() > charScale * CIRCLE_SCALE_RATIO;
                if (spansLarge || hasMultipleClusters(enclosed, charScale)) {
                    return true;
                }
            }
        }

        if (longest > 80f && longest / shortest > 5f && s.straight > 0.955f
                && box.width() > box.height()) {
            int below = 0, farBelow = 0, through = 0, parallelNear = 0;
            Geom.Box nearby = null;
            ArrayList<Geom.Box> nearbyBoxes = new ArrayList<Geom.Box>();
            for (int i = 0; i < groupSize; i++) {
                if (group.get(i) == stroke) continue;
                Geom.Shape os = shapes.get(i);
                if (os == null || os.box == null) continue;
                Geom.Box b = os.box;
                boolean insideX = b.centerX() >= box.left && b.centerX() <= box.right;
                float verticalGap = Math.max(b.top - box.bottom, box.top - b.bottom);
                boolean near = insideX && verticalGap <= Math.max(80f, box.width() * 0.65f);
                if (near) {
                    if (nearby == null) nearby = b.copy();
                    else nearby.include(b);
                    nearbyBoxes.add(b);
                }
                boolean otherHorizontal = b.width() > b.height();
                if (os.straight > 0.95f) {
                    float otherLong = Math.max(b.width(), b.height());
                    float otherShort = Math.max(1f, Math.min(b.width(), b.height()));
                    if (otherHorizontal && otherLong > 40f && otherLong / otherShort > 3f && near) {
                        parallelNear++;
                    }
                    if (otherLong / otherShort > 5f && otherHorizontal) continue;
                }
                if (insideX) {
                    if (box.top > b.bottom + 24f) farBelow++;
                    if (box.top > b.bottom + 8f) below++;
                    else if (box.centerY() > b.top + 8f && box.centerY() < b.bottom - 8f) through++;
                }
            }
            float own = box.width();
            float nearbyWidth = nearby == null ? 0f : nearby.width();
            boolean multiCluster = own > charScale * MULTI_CLUSTER_MIN_WIDTH_RATIO
                    && hasMultipleClusters(nearbyBoxes, charScale);
            boolean multiCharSpan = own > charScale * MULTI_CHAR_LINE_RATIO || multiCluster;
            boolean spansLine = own > all.width() * 0.62f && multiCharSpan;
            boolean spansNearby = own > Math.max(1f, nearbyWidth) * 1.45f && multiCharSpan;
            boolean spansCrossedInk = own > Math.max(1f, nearbyWidth) * 1.60f && multiCharSpan;
            boolean diagonalStrike = through >= 1 && parallelNear >= 1 && box.width() > 70f
                    && box.height() > 6f && box.height() / box.width() > 0.045f;
            if (below >= 1 && (spansNearby || (spansLine && farBelow >= 1) || multiCluster)) {
                return true;
            }
            if (through >= 2 && (spansCrossedInk || spansLine || multiCluster)) return true;
            if (diagonalStrike && (spansNearby || spansLine || multiCluster)) return true;
        }
        return false;
    }

    /**
     * Estimates the line-level character height scale from the horizontal stroke
     * clusters of the group, guarded by {@link Geom#MIN_CELL}.
     */
    private static float estimateCharScale(List<Geom.Point> stroke, List<List<Geom.Point>> group,
            List<Geom.Shape> shapes, Geom.Box all) {
        ArrayList<Geom.Box> otherBoxes = new ArrayList<Geom.Box>();
        for (int i = 0; i < shapes.size(); i++) {
            if (group.get(i) == stroke) continue;
            Geom.Shape os = shapes.get(i);
            if (os == null || os.box == null) continue;
            Geom.Box b = os.box;
            // Exclude long flat horizontal bars so an annotation line does not
            // bridge separate character clusters when estimating line height.
            if (b.width() > 80f && b.width() > Math.max(1f, b.height()) * 4f
                    && os.straight > 0.95f) {
                continue;
            }
            otherBoxes.add(b);
        }
        List<Geom.Box> clusters = mergeHorizontalClusters(otherBoxes, 0f);
        if (clusters.size() >= 2) {
            ArrayList<Float> heights = new ArrayList<Float>(clusters.size());
            for (int i = 0; i < clusters.size(); i++) {
                float h = clusters.get(i).height();
                if (h >= Geom.MIN_CELL) heights.add(h);
            }
            if (!heights.isEmpty()) {
                return Math.max(Geom.MIN_CELL, Geom.median(heights, Geom.MIN_CELL));
            }
        }
        float singleClusterHeight = clusters.isEmpty() ? 0f : clusters.get(0).height();
        return Math.max(Geom.MIN_CELL, Math.max(singleClusterHeight, all.height()));
    }

    private static boolean hasMultipleClusters(List<Geom.Box> boxes, float charScale) {
        if (boxes == null || boxes.size() < 2) return false;
        float mergeGap = Math.max(4f, charScale * CLUSTER_MERGE_GAP_RATIO);
        List<Geom.Box> clusters = mergeHorizontalClusters(boxes, mergeGap);
        if (clusters.size() < 2) return false;
        float firstCenter = clusters.get(0).centerX();
        float lastCenter = clusters.get(clusters.size() - 1).centerX();
        return (lastCenter - firstCenter) >= charScale * MULTI_CLUSTER_MIN_SPAN_RATIO;
    }

    private static List<Geom.Box> mergeHorizontalClusters(List<Geom.Box> boxes, float mergeGap) {
        ArrayList<Geom.Box> clusters = new ArrayList<Geom.Box>();
        if (boxes == null || boxes.isEmpty()) return clusters;
        ArrayList<Geom.Box> sorted = new ArrayList<Geom.Box>(boxes);
        Collections.sort(sorted, new Comparator<Geom.Box>() {
            @Override
            public int compare(Geom.Box a, Geom.Box b) {
                int cmp = Float.compare(a.left, b.left);
                return cmp != 0 ? cmp : Float.compare(a.right, b.right);
            }
        });
        Geom.Box cur = sorted.get(0).copy();
        for (int i = 1; i < sorted.size(); i++) {
            Geom.Box next = sorted.get(i);
            if (next.left <= cur.right + mergeGap) {
                cur.include(next);
            } else {
                clusters.add(cur);
                cur = next.copy();
            }
        }
        clusters.add(cur);
        return clusters;
    }
}
