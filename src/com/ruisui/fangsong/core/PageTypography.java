package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure per-page typography memory so multiple debounced conversions on the
 * same page share a uniform font size, stay level on continued lines, align
 * paragraph left margins, and recover cleanly when strokes are erased.
 */
public final class PageTypography<T> {
    public static final int MAX_LINES = 64;

    public interface KeyOf<T> {
        PageTracker.ObjectKey keyOf(T obj);
    }

    public static final class CharSlot<T> {
        public final float centerX;
        public final ArrayList<T> objects;
        public final ArrayList<PageTracker.ObjectKey> keys;

        public CharSlot(float centerX, List<T> objects, List<PageTracker.ObjectKey> keys) {
            this.centerX = centerX;
            this.objects = new ArrayList<T>(objects);
            this.keys = new ArrayList<PageTracker.ObjectKey>(keys);
        }
    }

    private static final class LineRecord<T> {
        final float em;
        final float centerY;
        final ArrayList<CharSlot<T>> chars = new ArrayList<CharSlot<T>>();

        LineRecord(float em, float centerY) {
            this.em = em;
            this.centerY = centerY;
        }

        float firstCenterX() {
            float min = chars.get(0).centerX;
            for (int i = 1; i < chars.size(); i++) {
                if (chars.get(i).centerX < min) min = chars.get(i).centerX;
            }
            return min;
        }

        float lastCenterX() {
            float max = chars.get(0).centerX;
            for (int i = 1; i < chars.size(); i++) {
                if (chars.get(i).centerX > max) max = chars.get(i).centerX;
            }
            return max;
        }
    }

    private long groupId = 0L;
    private final ArrayList<LineRecord<T>> lines = new ArrayList<LineRecord<T>>();

    public void ensureGroup(long newGroupId) {
        if (newGroupId != groupId) {
            groupId = newGroupId;
            lines.clear();
        }
    }

    public void clear() {
        lines.clear();
    }

    public int lineCount() {
        return lines.size();
    }

    /** Median em across active converted lines on this page, or -1 if empty. */
    public float pageBodyEm() {
        if (lines.isEmpty()) return -1f;
        ArrayList<Float> ems = new ArrayList<Float>(lines.size());
        for (LineRecord<T> r : lines) ems.add(r.em);
        return Geom.median(ems, -1f);
    }

    /**
     * Computes a LineAnchor for a newly written batch of mapped character boxes.
     * - Same-row continuation snaps em, centerY, and seamless horizontal pitch.
     * - New line adopts page body em (while respecting intentional headings),
     *   snaps close left margins, and prevents vertical overlap with lines above.
     */
    public Geom.LineAnchor resolveAnchor(String text, Geom.Box[] charBoxes) {
        if (lines.isEmpty() || text == null || charBoxes == null
                || charBoxes.length != text.length()) {
            return null;
        }
        ArrayList<Float> sizes = new ArrayList<Float>();
        ArrayList<Float> cys = new ArrayList<Float>();
        float firstRawCx = Float.NaN;
        float lastRawCx = Float.NaN;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) continue;
            Geom.Box cb = charBoxes[i];
            if (!Geom.validBox(cb)) return null;
            sizes.add(Math.max(cb.width(), cb.height()));
            cys.add(cb.centerY());
            float cx = cb.centerX();
            if (Float.isNaN(firstRawCx)) firstRawCx = cx;
            lastRawCx = cx;
        }
        if (sizes.isEmpty() || Float.isNaN(firstRawCx)) return null;
        int charCount = sizes.size();
        float rawEm = Math.max(Geom.MIN_CELL, Geom.median(sizes, Geom.MIN_CELL));
        float rawCy = Geom.median(cys, 0f);

        // 1. Check same-line continuation to the right of an existing line.
        LineRecord<T> sameRow = null;
        float bestDist = Float.MAX_VALUE;
        for (LineRecord<T> r : lines) {
            if (r.chars.isEmpty()) continue;
            if (Math.abs(rawCy - r.centerY) > r.em * 0.65f) continue;
            float lastCx = r.lastCenterX();
            if (firstRawCx < lastCx - r.em * 0.35f) continue;
            if (firstRawCx > lastCx + r.em * 4.0f) continue;
            float minR = charCount <= 2 ? 0.40f : 0.55f;
            float maxR = charCount <= 2 ? 2.00f : 1.75f;
            if (rawEm < r.em * minR || rawEm > r.em * maxR) continue;
            float dist = Math.abs(firstRawCx - lastCx);
            if (dist < bestDist) {
                bestDist = dist;
                sameRow = r;
            }
        }
        if (sameRow != null) {
            float em = sameRow.em;
            float pitch = em * Geom.CHAR_PITCH_RATIO;
            float lastCx = sameRow.lastCenterX();
            float gap = firstRawCx - lastCx;
            float startCx = gap <= em * Geom.RUN_BREAK_RATIO
                    ? lastCx + pitch
                    : Math.max(firstRawCx, lastCx + em * Geom.SPACE_GAP_RATIO);
            return new Geom.LineAnchor(em, sameRow.centerY, startCx, lastCx + pitch);
        }

        // 2. New line on the same page: unify body em within tolerance.
        float bodyEm = pageBodyEm();
        float minR = charCount <= 2 ? 0.45f : 0.65f;
        float maxR = charCount <= 2 ? 1.65f : 1.50f;
        float targetEm = (bodyEm >= Geom.MIN_CELL
                && rawEm >= bodyEm * minR && rawEm <= bodyEm * maxR)
                ? bodyEm : rawEm;

        // 3. Snap close left margin to nearest body line above.
        float startCx = Float.NaN;
        LineRecord<T> nearestAbove = null;
        float minDyAbove = Float.MAX_VALUE;
        for (LineRecord<T> r : lines) {
            if (r.chars.isEmpty()) continue;
            float dy = rawCy - r.centerY;
            if (dy <= targetEm * 0.5f || dy > targetEm * 4.5f) continue;
            if (Math.abs(r.em - targetEm) > targetEm * 0.25f) continue;
            if (dy < minDyAbove) {
                minDyAbove = dy;
                nearestAbove = r;
            }
        }
        if (nearestAbove != null
                && Math.abs(firstRawCx - nearestAbove.firstCenterX()) <= targetEm * 0.65f) {
            startCx = nearestAbove.firstCenterX();
        }

        // 4. Prevent vertical overlap with a line directly above.
        float targetCy = rawCy;
        float xLo = (Geom.finite(startCx) ? startCx : firstRawCx) - targetEm * 0.5f;
        float xHi = Math.max(lastRawCx, xLo + charCount * targetEm * Geom.CHAR_PITCH_RATIO)
                + targetEm * 0.5f;
        for (LineRecord<T> r : lines) {
            if (r.chars.isEmpty()) continue;
            if (r.centerY >= targetCy) continue;
            float rLo = r.firstCenterX() - r.em * 0.5f;
            float rHi = r.lastCenterX() + r.em * 0.5f;
            boolean xOverlap = xLo <= rHi && xHi >= rLo;
            if (!xOverlap) continue;
            float minCenterDist = (r.em + targetEm) * 0.56f;
            if (targetCy - r.centerY < minCenterDist) {
                targetCy = r.centerY + (r.em + targetEm) * 0.58f;
            }
        }

        return new Geom.LineAnchor(targetEm, targetCy, startCx, Float.NaN);
    }

    /** Records a committed line's per-character cells and created stroke objects. */
    public void recordLine(float em, float centerY, List<CharSlot<T>> charSlots) {
        if (!Geom.finite(em) || em < Geom.MIN_CELL || !Geom.finite(centerY)
                || charSlots == null || charSlots.isEmpty()) {
            return;
        }
        for (LineRecord<T> r : lines) {
            if (!r.chars.isEmpty()
                    && Math.abs(r.centerY - centerY) <= 1.5f
                    && Math.abs(r.em - em) <= 1.5f) {
                r.chars.addAll(charSlots);
                return;
            }
        }
        LineRecord<T> rec = new LineRecord<T>(em, centerY);
        rec.chars.addAll(charSlots);
        lines.add(rec);
        while (lines.size() > MAX_LINES) lines.remove(0);
    }

    /** Removes erased objects from stored character slots and drops empty lines. */
    public void onObjectsRemoved(List<?> removed, KeyOf<Object> keyOf) {
        if (removed == null || removed.isEmpty() || lines.isEmpty()) return;
        ArrayList<PageTracker.ObjectKey> remKeys = new ArrayList<PageTracker.ObjectKey>(removed.size());
        for (Object o : removed) {
            remKeys.add(keyOf != null ? keyOf.keyOf(o) : null);
        }
        for (int li = lines.size() - 1; li >= 0; li--) {
            LineRecord<T> r = lines.get(li);
            for (int ci = r.chars.size() - 1; ci >= 0; ci--) {
                CharSlot<T> slot = r.chars.get(ci);
                for (int oi = slot.objects.size() - 1; oi >= 0; oi--) {
                    T obj = slot.objects.get(oi);
                    PageTracker.ObjectKey ok = oi < slot.keys.size() ? slot.keys.get(oi) : null;
                    if (matchesAny(obj, ok, removed, remKeys)) {
                        slot.objects.remove(oi);
                        if (oi < slot.keys.size()) slot.keys.remove(oi);
                    }
                }
                if (slot.objects.isEmpty()) r.chars.remove(ci);
            }
            if (r.chars.isEmpty()) lines.remove(li);
        }
    }

    /** Prunes any stored slots whose objects are no longer present in liveObjects. */
    public void pruneMissing(List<?> liveObjects, KeyOf<Object> keyOf) {
        if (liveObjects == null || lines.isEmpty()) return;
        if (liveObjects.isEmpty()) {
            lines.clear();
            return;
        }
        ArrayList<PageTracker.ObjectKey> liveKeys = new ArrayList<PageTracker.ObjectKey>(liveObjects.size());
        boolean anyValidLiveKey = false;
        for (Object o : liveObjects) {
            PageTracker.ObjectKey k = keyOf != null ? keyOf.keyOf(o) : null;
            liveKeys.add(k);
            if (k != null && k.valid()) anyValidLiveKey = true;
        }
        for (int li = lines.size() - 1; li >= 0; li--) {
            LineRecord<T> r = lines.get(li);
            for (int ci = r.chars.size() - 1; ci >= 0; ci--) {
                CharSlot<T> slot = r.chars.get(ci);
                for (int oi = slot.objects.size() - 1; oi >= 0; oi--) {
                    T obj = slot.objects.get(oi);
                    PageTracker.ObjectKey ok = oi < slot.keys.size() ? slot.keys.get(oi) : null;
                    if (!matchesAny(obj, ok, liveObjects, liveKeys)) {
                        // Only drop when either ref or valid key space is active.
                        if (anyValidLiveKey || ok == null || !ok.valid()) {
                            slot.objects.remove(oi);
                            if (oi < slot.keys.size()) slot.keys.remove(oi);
                        }
                    }
                }
                if (slot.objects.isEmpty()) r.chars.remove(ci);
            }
            if (r.chars.isEmpty()) lines.remove(li);
        }
    }

    private static boolean matchesAny(Object target, PageTracker.ObjectKey targetKey,
            List<?> candidates, List<PageTracker.ObjectKey> candidateKeys) {
        for (int i = 0; i < candidates.size(); i++) {
            Object c = candidates.get(i);
            if (c == target) return true;
            if (targetKey != null && targetKey.valid() && i < candidateKeys.size()) {
                PageTracker.ObjectKey ck = candidateKeys.get(i);
                if (ck != null && ck.valid() && targetKey.sameAs(ck)) return true;
            }
        }
        return false;
    }
}
