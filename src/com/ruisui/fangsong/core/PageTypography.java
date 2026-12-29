package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
        long seq;
        final ArrayList<CharSlot<T>> chars = new ArrayList<CharSlot<T>>();

        LineRecord(float em, float centerY, long seq) {
            this.em = em;
            this.centerY = centerY;
            this.seq = seq;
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
    private long recordSeq = 0L;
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
     * - Same-row inline rewrite into an erased head/middle gap reuses em and centerY
     *   without pushing down to a new line.
     * - New line adopts page body em (while respecting intentional headings),
     *   snaps close left margins, and prevents bidirectional vertical overlap.
     */
    public Geom.LineAnchor resolveAnchor(String text, Geom.Box[] charBoxes) {
        if (lines.isEmpty() || text == null || charBoxes == null
                || charBoxes.length != text.length()) {
            return null;
        }
        ArrayList<Float> sizes = new ArrayList<Float>();
        ArrayList<Float> cys = new ArrayList<Float>();
        ArrayList<Float> rawCxs = new ArrayList<Float>();
        float firstRawCx = Float.NaN;
        float lastRawCx = Float.NaN;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) continue;
            Geom.Box cb = charBoxes[i];
            if (!Geom.validBox(cb)) return null;
            sizes.add(Math.max(cb.width(), cb.height()));
            cys.add(cb.centerY());
            float cx = cb.centerX();
            rawCxs.add(cx);
            if (Float.isNaN(firstRawCx)) firstRawCx = cx;
            lastRawCx = cx;
        }
        if (sizes.isEmpty() || Float.isNaN(firstRawCx)) return null;
        int charCount = sizes.size();
        float rawEm = Math.max(Geom.MIN_CELL, Geom.median(sizes, Geom.MIN_CELL));
        float rawCy = Geom.median(cys, 0f);

        // 1. Check same-line match: (a) right-side continuation, or (b) inline rewrite into
        //    an erased head/middle gap on the same horizontal baseline band.
        LineRecord<T> sameRowContinue = null;
        float bestContinueDist = Float.MAX_VALUE;
        LineRecord<T> sameRowInline = null;
        float bestInlineDy = Float.MAX_VALUE;
        float bestInlineDx = Float.MAX_VALUE;
        for (LineRecord<T> r : lines) {
            if (r.chars.isEmpty()) continue;
            float dy = Math.abs(rawCy - r.centerY);
            if (dy > r.em * 0.65f) continue;
            float minR = charCount <= 2 ? 0.40f : 0.55f;
            float maxR = charCount <= 2 ? 2.00f : 1.75f;
            if (rawEm < r.em * minR || rawEm > r.em * maxR) continue;
            float lastCx = r.lastCenterX();
            if (firstRawCx >= lastCx - r.em * 0.35f) {
                if (firstRawCx > lastCx + r.em * 4.0f) continue;
                float dist = Math.abs(firstRawCx - lastCx);
                if (dist < bestContinueDist) {
                    bestContinueDist = dist;
                    sameRowContinue = r;
                }
            } else {
                float firstCx = r.firstCenterX();
                if (lastRawCx < firstCx - r.em * 4.0f) continue;
                float minSlotGap = r.em * 0.65f;
                boolean clearOfAllSlots = true;
                float nearestDx = Float.MAX_VALUE;
                for (int ci = 0; ci < rawCxs.size() && clearOfAllSlots; ci++) {
                    float cx = rawCxs.get(ci);
                    for (int si = 0; si < r.chars.size(); si++) {
                        float dx = Math.abs(cx - r.chars.get(si).centerX);
                        if (dx < minSlotGap) {
                            clearOfAllSlots = false;
                            break;
                        }
                        if (dx < nearestDx) nearestDx = dx;
                    }
                }
                if (!clearOfAllSlots) continue;
                if (dy < bestInlineDy || (dy == bestInlineDy && nearestDx < bestInlineDx)) {
                    bestInlineDy = dy;
                    bestInlineDx = nearestDx;
                    sameRowInline = r;
                }
            }
        }
        if (sameRowContinue != null) {
            float em = sameRowContinue.em;
            float pitch = em * Geom.CHAR_PITCH_RATIO;
            float lastCx = sameRowContinue.lastCenterX();
            float gap = firstRawCx - lastCx;
            float startCx = gap <= em * Geom.RUN_BREAK_RATIO
                    ? lastCx + pitch
                    : Math.max(firstRawCx, lastCx + em * Geom.SPACE_GAP_RATIO);
            return new Geom.LineAnchor(em, sameRowContinue.centerY, startCx, lastCx + pitch);
        }
        if (sameRowInline != null) {
            float em = sameRowInline.em;
            float pitch = em * Geom.CHAR_PITCH_RATIO;
            CharSlot<T> leftSlot = null;
            for (int si = 0; si < sameRowInline.chars.size(); si++) {
                CharSlot<T> slot = sameRowInline.chars.get(si);
                if (slot.centerX < firstRawCx
                        && (leftSlot == null || slot.centerX > leftSlot.centerX)) {
                    leftSlot = slot;
                }
            }
            float minCx = leftSlot != null ? leftSlot.centerX + pitch : Float.NaN;
            float startCx = leftSlot != null ? Math.max(firstRawCx, minCx) : firstRawCx;
            return new Geom.LineAnchor(em, sameRowInline.centerY, startCx, minCx);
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

        // 4. Prevent vertical overlap with any horizontally overlapping line (bidirectional).
        float targetCy = rawCy;
        float xLo = (Geom.finite(startCx) ? startCx : firstRawCx) - targetEm * 0.5f;
        float xHi = Math.max(lastRawCx, xLo + charCount * targetEm * Geom.CHAR_PITCH_RATIO)
                + targetEm * 0.5f;
        ArrayList<LineRecord<T>> overlapping = new ArrayList<LineRecord<T>>();
        for (LineRecord<T> r : lines) {
            if (r.chars.isEmpty()) continue;
            float rLo = r.firstCenterX() - r.em * 0.5f;
            float rHi = r.lastCenterX() + r.em * 0.5f;
            if (xLo <= rHi && xHi >= rLo) {
                overlapping.add(r);
            }
        }
        if (!overlapping.isEmpty() && hasVerticalConflict(overlapping, targetEm, targetCy)) {
            float upwardCandidate = Float.NaN;
            for (LineRecord<T> r : overlapping) {
                float minCenterDist = (r.em + targetEm) * 0.56f;
                if (rawCy < r.centerY && r.centerY - rawCy < minCenterDist) {
                    upwardCandidate = r.centerY - (r.em + targetEm) * 0.58f;
                    break;
                }
            }
            if (Geom.finite(upwardCandidate)
                    && !hasVerticalConflict(overlapping, targetEm, upwardCandidate)) {
                targetCy = upwardCandidate;
            } else {
                float downCy = rawCy;
                for (int pass = 0; pass <= overlapping.size(); pass++) {
                    boolean moved = false;
                    for (LineRecord<T> r : overlapping) {
                        float minCenterDist = (r.em + targetEm) * 0.56f;
                        if (Math.abs(downCy - r.centerY) < minCenterDist) {
                            float nextCy = r.centerY + (r.em + targetEm) * 0.58f;
                            if (nextCy > downCy) {
                                downCy = nextCy;
                                moved = true;
                            }
                        }
                    }
                    if (!moved) break;
                }
                targetCy = downCy;
            }
        }

        return new Geom.LineAnchor(targetEm, targetCy, startCx, Float.NaN);
    }

    private static <T> boolean hasVerticalConflict(
            List<LineRecord<T>> overlapping, float targetEm, float cy) {
        for (int i = 0; i < overlapping.size(); i++) {
            LineRecord<T> r = overlapping.get(i);
            float minCenterDist = (r.em + targetEm) * 0.56f;
            if (Math.abs(cy - r.centerY) < minCenterDist) {
                return true;
            }
        }
        return false;
    }

    private static <T> void insertSortedChars(
            ArrayList<CharSlot<T>> target, List<CharSlot<T>> slots) {
        target.addAll(slots);
        Collections.sort(target, new Comparator<CharSlot<T>>() {
            @Override public int compare(CharSlot<T> a, CharSlot<T> b) {
                return Float.compare(a.centerX, b.centerX);
            }
        });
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
                insertSortedChars(r.chars, charSlots);
                r.seq = ++recordSeq;
                return;
            }
        }
        LineRecord<T> rec = new LineRecord<T>(em, centerY, ++recordSeq);
        insertSortedChars(rec.chars, charSlots);
        int insertAt = lines.size();
        for (int i = 0; i < lines.size(); i++) {
            if (centerY < lines.get(i).centerY) {
                insertAt = i;
                break;
            }
        }
        lines.add(insertAt, rec);
        while (lines.size() > MAX_LINES) {
            int oldestIdx = 0;
            long oldestSeq = lines.get(0).seq;
            for (int i = 1; i < lines.size(); i++) {
                if (lines.get(i).seq < oldestSeq) {
                    oldestSeq = lines.get(i).seq;
                    oldestIdx = i;
                }
            }
            lines.remove(oldestIdx);
        }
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
