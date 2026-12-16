package com.ruisui.fangsong.core;

import java.util.List;

/** Conservative geometry filter: annotations stay untouched. */
public final class MarkerFilter {
    private MarkerFilter() {}

    public static boolean isAnnotation(List<Geom.Point> stroke, List<List<Geom.Point>> group) {
        Geom.Shape s = Geom.shapeOf(stroke);
        if (s == null || s.box == null) return true;
        Geom.Box box = s.box;
        float longest = Math.max(box.width(), box.height());
        float shortest = Math.max(1f, Math.min(box.width(), box.height()));

        if (!s.closed && s.reversals >= 3 && s.length > longest * 5.2f && longest > 50f) {
            return true;
        }

        int groupSize = group == null ? 1 : group.size();
        if (groupSize <= 1) {
            // A lone tiny dot is an annotation; dots inside a multi-stroke
            // group remain valid Chinese ink.
            if (longest <= 12f && s.length <= 30f) return true;
            return longest > 350f && longest / shortest > 5.5f && s.straight > 0.965f;
        }

        if (s.closed) {
            for (List<Geom.Point> other : group) {
                if (other == stroke) continue;
                Geom.Shape os = Geom.shapeOf(other);
                if (os == null || os.box == null) continue;
                Geom.Box b = os.box;
                if (box.contains(b.centerX(), b.centerY())
                        && box.width() > b.width() * 1.15f
                        && box.height() > b.height() * 1.15f) {
                    return true;
                }
            }
        }

        if (longest > 80f && longest / shortest > 5f && s.straight > 0.955f
                && box.width() > box.height()) {
            int below = 0, farBelow = 0, through = 0, parallelNear = 0;
            Geom.Box nearby = null;
            Geom.Box all = null;
            for (List<Geom.Point> other : group) {
                Geom.Shape os = Geom.shapeOf(other);
                if (os == null || os.box == null) continue;
                if (all == null) all = os.box.copy();
                else all.include(os.box);
            }
            if (all == null) return false;
            for (List<Geom.Point> other : group) {
                if (other == stroke) continue;
                Geom.Shape os = Geom.shapeOf(other);
                if (os == null || os.box == null) continue;
                Geom.Box b = os.box;
                boolean insideX = b.centerX() >= box.left && b.centerX() <= box.right;
                float verticalGap = Math.max(b.top - box.bottom, box.top - b.bottom);
                boolean near = insideX && verticalGap <= Math.max(80f, box.width() * 0.65f);
                if (near) {
                    if (nearby == null) nearby = b.copy();
                    else nearby.include(b);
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
            boolean spansLine = own > all.width() * 0.62f;
            boolean spansNearby = own > Math.max(1f, nearbyWidth) * 1.45f;
            boolean spansCrossedInk = own > Math.max(1f, nearbyWidth) * 1.60f;
            boolean diagonalStrike = through >= 1 && parallelNear >= 1 && box.width() > 70f
                    && box.height() > 6f && box.height() / box.width() > 0.045f;
            if (below >= 1 && (spansNearby || (spansLine && farBelow >= 1))) return true;
            if (through >= 2 && (spansCrossedInk || spansLine)) return true;
            if (diagonalStrike && (spansNearby || spansLine)) return true;
        }
        return false;
    }
}
