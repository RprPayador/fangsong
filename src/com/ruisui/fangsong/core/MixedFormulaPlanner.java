package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Conservative planner for mixed CJK + formula lines (mixedEnabled &&
 * formulaEnabled). It starts from the HWR character-to-stroke map and proves
 * contiguous CJK runs and non-CJK formula segments; unmapped ink, punctuation
 * and other text are never included in any segment. Any ambiguity, overlap or
 * over-limit formula segment returns null so the caller keeps all original ink.
 */
public final class MixedFormulaPlanner {
    /**
     * Per-segment stroke cap. Real formulas in the offline 《9.偏导》 set are
     * 12-46 strokes (F01 40, F07/F13 up to 46); 64 accommodates them with
     * margin and still rejects the 136-stroke block that took HME 23.4s and
     * returned garbage. HME latency grows nonlinearly, so the cap is fixed.
     */
    public static final int MAX_FORMULA_STROKES = FormulaGate.MAX_STROKES;
    public static final int MIN_FORMULA_CHARS = 1;
    /** Max horizontal gap between whitespace-split formula parts, in line heights. */
    public static final float MERGE_GAP_FACTOR = 1.0f;

    private MixedFormulaPlanner() {}

    public enum Kind { CJK, FORMULA }

    public static final class Segment {
        public final Kind kind;
        public final String text;
        public final int charStart;
        public final int charEnd; // inclusive
        public final int strokeStart;
        public final int strokeEnd; // inclusive

        Segment(Kind kind, String text, int charStart, int charEnd,
                int strokeStart, int strokeEnd) {
            this.kind = kind;
            this.text = text;
            this.charStart = charStart;
            this.charEnd = charEnd;
            this.strokeStart = strokeStart;
            this.strokeEnd = strokeEnd;
        }

        public int strokeCount() {
            return strokeEnd - strokeStart + 1;
        }
    }

    public interface GlyphLookup {
        boolean hasGlyph(char ch);
    }

    public interface BoxLookup {
        Geom.Box boxOf(int strokeIndex);
    }

    /**
     * Returns null when segmentation is ambiguous or unsafe; otherwise returns
     * the ordered CJK/formula segments (possibly empty). Formula segments are
     * capped at MAX_FORMULA_STROKES.
     */
    public static List<Segment> plan(String text, int[] start, int[] end, int strokeCount,
            GlyphLookup glyphs, BoxLookup boxes) {
        return plan(text, start, end, strokeCount, glyphs, boxes, true);
    }

    /**
     * When formulaSegmentsAllowed is false (a selection with no proven 2D math
     * structure), digits/punctuation are treated as ordinary text: they are
     * never sent to HME and never make the plan ambiguous, so normal numbered
     * titles still convert their CJK runs instead of rejecting the whole area.
     */
    public static List<Segment> plan(String text, int[] start, int[] end, int strokeCount,
            GlyphLookup glyphs, BoxLookup boxes, boolean formulaSegmentsAllowed) {
        if (text == null || text.length() == 0 || start == null || end == null
                || start.length != text.length() || end.length != text.length()
                || strokeCount <= 0 || glyphs == null) {
            return null;
        }
        // Validate every visible character map and require writing-order
        // monotonicity across the whole line.
        int prevCharEnd = -1;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int cls = classify(ch, formulaSegmentsAllowed);
            if (cls == 0) continue; // whitespace
            int s = start[i];
            int e = end[i];
            boolean valid = s >= 0 && e >= s && e < strokeCount;
            if (cls == 3) {
                // Punctuation/other text is never converted, but if HWR mapped
                // it we still check ordering so formula segments cannot overlap it.
                if (valid) {
                    if (s <= prevCharEnd) return null;
                    prevCharEnd = e;
                }
                continue;
            }
            if (!valid) return null;
            if (s <= prevCharEnd) return null;
            prevCharEnd = e;
        }

        ArrayList<Segment> segments = new ArrayList<Segment>();
        int i = 0;
        while (i < text.length()) {
            int cls = classify(text.charAt(i), formulaSegmentsAllowed);
            if (cls != 1 && cls != 2) {
                i++;
                continue;
            }
            Kind kind = cls == 1 ? Kind.CJK : Kind.FORMULA;
            int charStart = i;
            int strokeStart = start[i];
            int strokeEnd = end[i];
            StringBuilder run = new StringBuilder();
            while (i < text.length()
                    && classify(text.charAt(i), formulaSegmentsAllowed) == cls) {
                char ch = text.charAt(i);
                int s = start[i];
                int e = end[i];
                if (kind == Kind.CJK && !glyphs.hasGlyph(ch)) return null;
                if (run.length() > 0) {
                    if (s != strokeEnd + 1) return null; // gap/overlap inside run
                }
                if (s < 0 || e < s || e >= strokeCount) return null;
                strokeEnd = e;
                run.append(ch);
                i++;
            }
            int charEnd = i - 1;
            if (kind == Kind.FORMULA) {
                if (run.length() < MIN_FORMULA_CHARS) return null;
                if (strokeEnd - strokeStart + 1 > MAX_FORMULA_STROKES) return null;
                // Merge whitespace-separated formula parts (e.g. "x = 1") when
                // the stroke ranges are adjacent and the geometric gap is small.
                if (!segments.isEmpty()) {
                    Segment prev = segments.get(segments.size() - 1);
                    if (prev.kind == Kind.FORMULA
                            && onlyWhitespace(text, prev.charEnd + 1, charStart)
                            && strokeStart == prev.strokeEnd + 1
                            && canMergeFormula(prev, strokeStart, strokeEnd, boxes)) {
                        int mergedEnd = strokeEnd;
                        int mergedCount = mergedEnd - prev.strokeStart + 1;
                        if (mergedCount > MAX_FORMULA_STROKES) return null;
                        String mergedText = prev.text + run.toString();
                        Segment merged = new Segment(Kind.FORMULA, mergedText,
                                prev.charStart, charEnd, prev.strokeStart, mergedEnd);
                        segments.set(segments.size() - 1, merged);
                        continue;
                    }
                }
            }
            segments.add(new Segment(kind, run.toString(), charStart, charEnd,
                    strokeStart, strokeEnd));
        }
        // Final safety: CJK and formula segments must be ordered and disjoint.
        int lastEnd = -1;
        for (Segment seg : segments) {
            if (seg.strokeStart <= lastEnd) return null;
            lastEnd = seg.strokeEnd;
        }
        return segments;
    }

    /** 0 = whitespace, 1 = CJK, 2 = formula char, 3 = other visible text. */
    private static int classify(char ch, boolean formulaSegmentsAllowed) {
        if (Character.isWhitespace(ch)) return 0;
        if (Converter.isCjkChar(ch)) return 1;
        if (!formulaSegmentsAllowed) {
            // No proven 2D math: numbering, letters and punctuation are plain
            // text that stays untouched, never an HME candidate.
            return 3;
        }
        if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                || (ch >= '0' && ch <= '9')) return 2;
        return "+-*/=^_{}()[]|<>.,;:!?'\\\"%&$#~".indexOf(ch) >= 0 ? 2 : 3;
    }

    private static boolean onlyWhitespace(String text, int from, int toExclusive) {
        for (int i = from; i < toExclusive; i++) {
            if (!Character.isWhitespace(text.charAt(i))) return false;
        }
        return true;
    }

    private static boolean canMergeFormula(Segment prev, int nextStart, int nextEnd,
            BoxLookup boxes) {
        if (boxes == null) return true;
        Geom.Box prevBox = unionBox(boxes, prev.strokeStart, prev.strokeEnd);
        Geom.Box nextBox = unionBox(boxes, nextStart, nextEnd);
        if (prevBox == null || nextBox == null) return false;
        float lineH = Math.max(Math.max(prevBox.height(), nextBox.height()), Geom.MIN_CELL);
        float gap = nextBox.left - prevBox.right;
        return gap <= lineH * MERGE_GAP_FACTOR;
    }

    private static Geom.Box unionBox(BoxLookup boxes, int start, int end) {
        Geom.Box union = null;
        for (int k = start; k <= end; k++) {
            Geom.Box b = boxes.boxOf(k);
            if (b == null || !Geom.validBox(b)) return null;
            if (union == null) union = b.copy();
            else union.include(b);
        }
        return union;
    }
}
