package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Math evidence for an explicit user selection.
 *
 * A selection gesture is the user pointing at a whole expression, so the
 * module must keep the two-dimensional structure of math (fractions,
 * superscripts/subscripts, limit stacks) instead of flattening it through
 * handwriting text recognition. This class only answers two bounded questions
 * with pure geometry / token checks:
 *
 *  - does the LaTeX/token stream look like math at all (so a whole-group HME
 *    result may be trusted), and
 *  - which strokes belong to stacked math structure (so they are never
 *    overwritten by a wrong HWR CJK reading while text runs around them may
 *    still be converted).
 */
public final class SelectionMath {
    public static final int MAX_STROKES = 512;
    /** A stacked glyph is at most this fraction of the line height. */
    public static final float SMALL_RATIO = 0.78f;
    /** Vertical offset from the partner glyph center that marks super/subscript. */
    public static final float STACK_OFFSET_RATIO = 0.30f;
    /** Maximum vertical gap between a super/subscript and its base glyph. */
    public static final float MAX_STACK_GAP_RATIO = 0.55f;
    /** Maximum vertical center distance between a stacked pair or super/subscript. */
    public static final float MAX_STACK_CENTER_RATIO = 1.15f;
    /** Maximum vertical gap between a fraction bar and its numerator/denominator. */
    public static final float MAX_BAR_GAP_RATIO = 1.35f;
    /** Horizontal overlap needed to bind a small glyph to a big one. */
    public static final float OVERLAP_RATIO = 0.45f;
    /** A fraction bar is at least this many times wider than tall. */
    public static final float BAR_ASPECT = 2.5f;
    /**
     * Whole-group HME cap. HME latency grows nonlinearly, so a selection above
     * this is never sent as one group (a real 134-stroke two-line selection
     * took 17.5s and returned nothing usable).
     */
    public static final int MAX_WHOLE_STROKES = FormulaGate.MAX_STROKES;
    /** Vertical band merge threshold, as a fraction of the line size. */
    public static final float BAND_RATIO = 0.55f;
    /** Bands at or above this count prove stacked 2D structure by themselves. */
    public static final int STACKED_BANDS = 3;
    /**
     * A math cluster must be compact: its ink width stays within this many line
     * sizes. A full-width CJK heading spans many columns, so its incidental
     * vertical stroke overlaps never count as math.
     */
    public static final float MAX_CLUSTER_WIDTH_RATIO = 4.0f;

    /** One bounded analysis of a stroke group's 2D structure. */
    public static final class Structure {
        public final boolean[] protect;
        public final boolean strong;
        public final int bands;
        public final int strokes;
        public final int protectedCount;
        /**
         * Strokes proven by a bound super/subscript or a fraction bar. This is
         * real 2D math evidence; plain vertical stroke overlap inside an
         * ordinary glyph is not.
         */
        public final int boundCount;

        Structure(boolean[] protect, boolean strong, int bands, int strokes, int boundCount) {
            this.protect = protect == null ? new boolean[0] : protect;
            this.strong = strong;
            this.bands = bands;
            this.strokes = strokes;
            this.protectedCount = count(this.protect);
            this.boundCount = boundCount;
        }

        public boolean empty() {
            return strokes == 0 || protectedCount == 0;
        }
    }

    private SelectionMath() {}

    public static boolean isMathChar(char c) {
        if (c >= '0' && c <= '9') return true;
        switch (c) {
            case '+': case '-': case '*': case '/': case '=': case '<': case '>':
            case '^': case '_': case '{': case '}': case '(': case ')':
            case '[': case ']': case '|': case '.': case ',': case '\\':
            case '\u00d7': case '\u00f7': case '\u221a': case '\u2211':
            case '\u222b': case '\u2264': case '\u2265': case '\u2192':
            case '\u03c0': case '\u03b1': case '\u03b2': case '\u03b8':
                return true;
            default:
                return false;
        }
    }

    /** True when the string carries at least one math operator/structure token. */
    public static boolean hasMathToken(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '+': case '-': case '*': case '/': case '=': case '<':
                case '>': case '^': case '_': case '{': case '}': case '\\':
                case '\u2264': case '\u2265': case '\u221a': case '\u2211':
                case '\u222b': case '\u2192': case '\u03c0':
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    /** Known LaTeX math commands that make a HME result credible. */
    public static boolean hasLatexCommand(String latex) {
        if (latex == null) return false;
        String[] commands = {"frac", "sqrt", "lim", "sum", "int", "left", "right",
                "cdot", "times", "div", "alpha", "beta", "theta", "pi", "infty",
                "rightarrow", "leq", "geq", "neq", "pm", "partial", "sin", "cos",
                "tan", "log", "ln", "exp", "Delta", "delta", "to"};
        for (String c : commands) {
            int at = latex.indexOf("\\" + c);
            if (at >= 0) {
                int after = at + 1 + c.length();
                if (after >= latex.length() || !Character.isLetter(latex.charAt(after))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A credible math result: it has structure/operator evidence and is not a
     * plain CJK sentence. Pure Latin words without math tokens are rejected.
     */
    public static boolean isCredibleMath(String latex) {
        if (latex == null || latex.trim().isEmpty()) return false;
        if (latex.length() > 512) return false;
        return hasLatexCommand(latex) || hasMathToken(latex);
    }

    /** Per-stroke mask of strokes that belong to stacked 2D math structure. */
    public static boolean[] mathMask(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty() || strokes.size() > MAX_STROKES) {
            return new boolean[0];
        }
        int n = strokes.size();
        Geom.Box[] boxes = new Geom.Box[n];
        ArrayList<Float> sizes = new ArrayList<Float>();
        for (int i = 0; i < n; i++) {
            List<Geom.Point> pts = strokes.get(i);
            if (Geom.shapeOf(pts) == null) continue;
            try {
                boxes[i] = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                boxes[i] = null;
                continue;
            }
            sizes.add(Math.max(boxes[i].width(), boxes[i].height()));
        }
        if (sizes.isEmpty()) return new boolean[n];
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        boolean[] mask = new boolean[n];
        boolean any = false;
        // 1. Super/subscript: clearly smaller stroke stacked locally above or
        // below a larger partner glyph (never paired across distant text rows).
        float maxStackGap = lineSize * MAX_STACK_GAP_RATIO;
        float offsetScale = Math.max(lineSize, percentile(sizes, 0.70f));
        float minStackOffset = offsetScale * STACK_OFFSET_RATIO;
        float maxStackCenter = lineSize * MAX_STACK_CENTER_RATIO;
        // Estimate true per-row character height and vertical [rowTop, rowBottom]
        // band from horizontally merged glyph clusters in each spatial row.
        // Complex CJK glyphs (e.g. 是/意/重/直/真) have many small radical strokes
        // whose median stroke size is far smaller than the actual character height.
        float[] rowScale = new float[n];
        float[] rowTopOf = new float[n];
        float[] rowBottomOf = new float[n];
        boolean[] hasRowBand = new boolean[n];
        for (int i = 0; i < n; i++) rowScale[i] = offsetScale;
        computeRowBands(boxes, offsetScale, rowScale, rowTopOf, rowBottomOf, hasRowBand);
        float[] localCenter = new float[n];
        for (int i = 0; i < n; i++) {
            if (boxes[i] == null) continue;
            ArrayList<Float> nearY = new ArrayList<Float>();
            float cy = boxes[i].centerY();
            for (int k = 0; k < n; k++) {
                if (boxes[k] == null) continue;
                if (Math.abs(boxes[k].centerY() - cy) <= maxStackCenter) {
                    nearY.add(boxes[k].centerY());
                }
            }
            localCenter[i] = nearY.isEmpty() ? cy : median(nearY);
        }
        for (int i = 0; i < n; i++) {
            Geom.Box small = boxes[i];
            if (small == null) continue;
            float smallSize = Math.max(small.width(), small.height());
            if (smallSize > lineSize * SMALL_RATIO) continue;
            boolean bound = false;
            for (int j = 0; j < n; j++) {
                if (j == i || boxes[j] == null) continue;
                Geom.Box base = boxes[j];
                float bigSize = Math.max(base.width(), base.height());
                if (bigSize <= smallSize) continue;
                boolean xOverlap = overlapsX(small, base, small.width());
                boolean verticalBase = !xOverlap && base.width() < 2f
                        && base.centerX() >= small.left && base.centerX() <= small.right;
                if (!xOverlap && !verticalBase) continue;
                // A super/subscript protrudes above or below its base glyph;
                // interior strokes of a CJK character stay within base's Y span.
                if (small.top >= base.top && small.bottom <= base.bottom) continue;
                float effScale = rowScale[j];
                // Within an established multi-character row band, an interior
                // CJK dot/radical staying completely inside [rowTop, rowBottom]
                // is part of an ordinary character, not a protruding super/subscript.
                if (hasRowBand[j]) {
                    float bandTol = effScale * 0.05f;
                    if (small.top >= rowTopOf[j] - bandTol
                            && small.bottom <= rowBottomOf[j] + bandTol) {
                        continue;
                    }
                }
                float gapY = Math.max(small.top - base.bottom, base.top - small.bottom);
                if (gapY > maxStackGap) continue;
                float centerDist = Math.abs(small.centerY() - base.centerY());
                float needOffset = effScale * STACK_OFFSET_RATIO;
                if (centerDist < needOffset || centerDist > maxStackCenter) continue;
                // Partner must sit closer to the local row center than the
                // super/subscript (rejects interior dots paired with a top/bottom bar).
                float rowCy = localCenter[j];
                float dySmall = Math.abs(small.centerY() - rowCy);
                float dyBase = Math.abs(base.centerY() - rowCy);
                float needDy = verticalBase ? effScale * 0.52f : needOffset;
                if (dySmall < needDy || dyBase >= dySmall) continue;
                mask[i] = true;
                mask[j] = true;
                bound = true;
            }
            if (bound) any = true;
        }
        // 2. Fraction bar: wide flat stroke with local 2D ink above and below
        // it, never pierced vertically by a stem/frame stroke and never an
        // interior horizontal stroke of a normal CJK glyph (三/王/主/是/意/重/直/真)
        // or a row-edge horizontal bridging across two ordinary text rows.
        float minPartHeight = Math.max(4f, lineSize * 0.20f);
        for (int i = 0; i < n; i++) {
            Geom.Box bar = boxes[i];
            if (bar == null) continue;
            float h = Math.max(1f, bar.height());
            if (bar.width() < h * BAR_ASPECT) continue;
            boolean pierced = false;
            for (int j = 0; j < n; j++) {
                if (j == i || boxes[j] == null) continue;
                Geom.Box other = boxes[j];
                if (other.top < bar.top - 1f && other.bottom > bar.bottom + 1f
                        && other.right >= bar.left && other.left <= bar.right) {
                    pierced = true;
                    break;
                }
            }
            if (pierced) continue;
            float effScale = rowScale[i];
            float maxBarGap = Math.min(lineSize * MAX_BAR_GAP_RATIO,
                    Math.max(lineSize * 0.85f, bar.width() * 0.70f));
            Geom.Box aboveBox = null;
            Geom.Box belowBox = null;
            float minAboveGap = Float.POSITIVE_INFINITY;
            float minBelowGap = Float.POSITIVE_INFINITY;
            for (int j = 0; j < n; j++) {
                if (j == i || boxes[j] == null) continue;
                boolean onBarX = overlapsX(bar, boxes[j], bar.width() * 0.25f)
                        || (boxes[j].width() < 2f
                        && boxes[j].centerX() >= bar.left && boxes[j].centerX() <= bar.right);
                if (!onBarX) continue;
                if (boxes[j].bottom <= bar.top) {
                    float g = bar.top - boxes[j].bottom;
                    if (g <= maxBarGap) {
                        if (aboveBox == null) aboveBox = boxes[j].copy();
                        else aboveBox.include(boxes[j]);
                        if (g < minAboveGap) minAboveGap = g;
                    }
                }
                if (boxes[j].top >= bar.bottom) {
                    float g = boxes[j].top - bar.bottom;
                    if (g <= maxBarGap) {
                        if (belowBox == null) belowBox = boxes[j].copy();
                        else belowBox.include(boxes[j]);
                        if (g < minBelowGap) minBelowGap = g;
                    }
                }
            }
            if (aboveBox == null || belowBox == null) continue;
            if (Math.max(aboveBox.height(), belowBox.height()) < minPartHeight) continue;
            float stackedHeight = belowBox.bottom - aboveBox.top;
            float maxGapSeen = Math.max(minAboveGap, minBelowGap);
            float minGapSeen = Math.min(minAboveGap, minBelowGap);
            boolean balancedGaps = maxGapSeen <= Math.max(12f,
                    minGapSeen * 3.0f + effScale * 0.35f);
            boolean wideBar = bar.width() + 0.01f >= effScale * 1.20f
                    && stackedHeight + 0.01f >= lineSize * 1.25f
                    && maxGapSeen <= Math.max(effScale * 0.85f, bar.width() * 0.45f)
                    && balancedGaps;
            boolean compactInline = bar.width() >= effScale * 0.85f
                    && stackedHeight >= effScale * 1.25f
                    && aboveBox.height() <= effScale * 0.70f
                    && belowBox.height() <= effScale * 0.70f
                    && maxGapSeen <= effScale * 0.45f
                    && balancedGaps;
            if (wideBar || compactInline) {
                mask[i] = true;
                any = true;
                for (int j = 0; j < n; j++) {
                    if (j == i || boxes[j] == null) continue;
                    boolean onBarX = overlapsX(bar, boxes[j], bar.width() * 0.25f)
                            || (boxes[j].width() < 2f
                            && boxes[j].centerX() >= bar.left && boxes[j].centerX() <= bar.right);
                    if (!onBarX) continue;
                    float gapY = Math.max(boxes[j].top - bar.bottom, bar.top - boxes[j].bottom);
                    if (gapY <= maxBarGap) mask[j] = true;
                }
            }
        }
        return any ? mask : new boolean[n];
    }

    /**
     * True when a handwriting reading looks like ordinary text: only CJK,
     * whitespace, digits and simple numbering/sentence punctuation. Such a line
     * must be judged by HWR/OCR text evidence, never rejected early by a
     * geometry heuristic (a 34-stroke numbered CJK heading spans bands like a
     * fraction does).
     */
    public static boolean isPlainTextReading(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        boolean anyVisible = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            anyVisible = true;
            if (Converter.isCjkChar(c)) continue;
            if (c >= '0' && c <= '9') continue;
            if (".,;:!?'\"()[]{}<>-+*/=%&$#~\\|_^".indexOf(c) >= 0) {
                // Operator-like punctuation is only plain text when it is not
                // part of a formula token stream; a lone '=' or '+' plus digits
                // still looks like math, so those are handled below.
                if (c == '=' || c == '+' || c == '*' || c == '/' || c == '%'
                        || c == '^' || c == '_' || c == '\\' || c == '|'
                        || c == '<' || c == '>' || c == '~') {
                    return false;
                }
                continue;
            }
            if (c == '\u3001' || c == '\u3002' || c == '\uff08' || c == '\uff09'
                    || c == '\uff0c' || c == '\uff1a' || c == '\uff1b'
                    || c == '\u2018' || c == '\u2019' || c == '\u201c'
                    || c == '\u201d' || c == '\u2014' || c == '\u00b7'
                    || c == '\u3000' || c == '\u300a' || c == '\u300b') {
                continue;
            }
            // Latin letters, Greek, arrows, math symbols: not plain text.
            return false;
        }
        return anyVisible;
    }

    /** Bounding box of the protected math cluster, or null when empty. */
    public static Geom.Box clusterBox(List<List<Geom.Point>> strokes, boolean[] mask) {
        if (strokes == null || mask == null || mask.length == 0) return null;
        Geom.Box cluster = null;
        for (int i = 0; i < strokes.size() && i < mask.length; i++) {
            if (!mask[i]) continue;
            List<Geom.Point> pts = strokes.get(i);
            if (Geom.shapeOf(pts) == null) continue;
            Geom.Box b;
            try {
                b = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (cluster == null) cluster = b.copy();
            else cluster.include(b);
        }
        return cluster;
    }

    /**
     * True when a recognized character's ink lies completely outside every
     * local protected math component: such a character is genuine neighbouring
     * text (a CJK word next to a formula), not a wrong reading of math ink.
     */
    public static boolean hasTextOutsideCluster(List<List<Geom.Point>> strokes, boolean[] mask,
            String text, int[] start, int[] end) {
        List<Geom.Box> components = maskComponentBoxes(strokes, mask);
        if (components.isEmpty() || text == null || start == null || end == null) return false;
        for (int i = 0; i < text.length() && i < start.length && i < end.length; i++) {
            if (!Converter.isCjkChar(text.charAt(i))) continue;
            int s = start[i];
            int e = end[i];
            if (s < 0 || e < s || e >= strokes.size()) continue;
            Geom.Box charBox = charRangeBox(strokes, s, e);
            if (charBox == null) continue;
            if (!overlapsAnyBox(charBox, components)) return true;
        }
        return false;
    }

    /**
     * Per-character flag: true when the character's ink overlaps any local
     * protected math component (so its reading is untrustworthy) or is unmapped.
     */
    public static boolean[] clusterCharacters(List<List<Geom.Point>> strokes, boolean[] mask,
            String text, int[] start, int[] end) {
        int n = text == null ? 0 : text.length();
        boolean[] out = new boolean[n];
        List<Geom.Box> components = maskComponentBoxes(strokes, mask);
        if (components.isEmpty()) {
            for (int i = 0; i < n; i++) out[i] = true;
            return out;
        }
        for (int i = 0; i < n; i++) {
            int s = start != null && i < start.length ? start[i] : -1;
            int e = end != null && i < end.length ? end[i] : -1;
            if (s < 0 || e < s || e >= strokes.size()) {
                out[i] = true;
                continue;
            }
            Geom.Box charBox = charRangeBox(strokes, s, e);
            if (charBox == null) {
                out[i] = true;
                continue;
            }
            out[i] = overlapsAnyBox(charBox, components);
        }
        return out;
    }

    /**
     * True when the geometry shows any math context at all: at least one bound
     * super/subscript or fraction bar, or several stacked pairs. Such a
     * selection must never be converted line by line into independent formulas
     * nor have its math ink rewritten as CJK text.
     */
    public static boolean hasMathContext(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty() || strokes.size() > MAX_STROKES) return false;
        Geom.Box[] boxes = boxes(strokes);
        ArrayList<Float> sizes = new ArrayList<Float>();
        for (Geom.Box b : boxes) {
            if (b != null) sizes.add(Math.max(b.width(), b.height()));
        }
        if (sizes.isEmpty()) return false;
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        if (count(mathMask(strokes)) >= 1) return true;
        return count(stackedPairs(boxes, lineSize)) >= 4;
    }

    /**
     * Text-vs-math decision for a selection that has math context.
     *
     * A CJK reading that is overwhelmingly text (most characters are CJK) with
     * only incidental stacked strokes must be treated as text: a numbered CJK
     * heading ("9. 多元函数的连续性") produces bound evidence from ordinary
     * glyph overlap, and sending it to HME rewrites it as a formula. Real math
     * selections read as (mostly) non-CJK or are dominated by the cluster.
     */
    public static boolean textDominantReading(String text, List<List<Geom.Point>> strokes,
            boolean[] mask) {
        if (text == null || text.trim().isEmpty() || strokes == null) return false;
        int visible = 0;
        int cjk = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            visible++;
            if (Converter.isCjkChar(c)) cjk++;
        }
        if (visible == 0) return false;
        int mathStrokes = count(mask);
        int total = strokes.size();
        boolean mostlyText = cjk * 10 >= visible * 7;
        boolean clusterMinor = mathStrokes * 4 < total;
        if (mostlyText && clusterMinor) return true;
        // Horizontal grow() flooding across adjacent CJK glyphs must not lock
        // out an overwhelmingly CJK reading that carries no math operators and
        // only weak bound-anchor evidence (especially large >64-stroke multi-row
        // text selections that would otherwise stall at math-keep).
        if (!hasMathToken(text) && cjk >= 4 && cjk * 10 >= visible * 8 && total > 0) {
            int anchorStrokes = count(mathMask(strokes));
            if (anchorStrokes * 5 < total) return true;
            if (total > MAX_WHOLE_STROKES && cjk >= 6 && anchorStrokes * 3 < total) {
                return true;
            }
        }
        return false;
    }

    /**
     * Mask of strokes that are outside the math cluster AND spatially separated
     * from it (their ink box does not touch the cluster box). Such strokes are a
     * neighbouring text glyph, so they must stay untouched while the cluster is
     * converted; interspersed non-cluster strokes stay inside the cluster and
     * make the group ambiguous.
     */
    public static boolean[] separatedOutside(List<List<Geom.Point>> strokes, boolean[] mask) {
        int n = strokes == null ? 0 : strokes.size();
        boolean[] out = new boolean[n];
        Geom.Box cluster = clusterBox(strokes, mask);
        if (cluster == null) return out;
        for (int i = 0; i < n; i++) {
            if (mask != null && i < mask.length && mask[i]) continue;
            List<Geom.Point> pts = strokes.get(i);
            if (Geom.shapeOf(pts) == null) continue;
            Geom.Box b;
            try {
                b = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                continue;
            }
            boolean apartX = b.right < cluster.left || b.left > cluster.right;
            boolean apartY = b.bottom < cluster.top || b.top > cluster.bottom;
            out[i] = apartX || apartY;
        }
        return out;
    }

    /**
     * Mask of long, straight strokes that cross several other strokes: an
     * annotation line drawn across a text row (an underline/strike used as a
     * marker). Such a stroke must be excluded from handwriting recognition
     * input, because including it corrupts the neighbouring character reading,
     * and it must always stay as ink.
     *
     * Purely geometric and scale relative: no text, stroke-count or coordinate
     * assumptions.
     */
    public static boolean[] annotationMask(List<List<Geom.Point>> strokes) {
        int n = strokes == null ? 0 : strokes.size();
        boolean[] out = new boolean[n];
        if (n < 3) return out;
        Geom.Box[] boxes = boxes(strokes);
        ArrayList<Float> sizes = new ArrayList<Float>();
        for (Geom.Box b : boxes) {
            if (b == null) continue;
            sizes.add(Math.max(b.width(), b.height()));
        }
        if (sizes.isEmpty()) return out;
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        for (int i = 0; i < n; i++) {
            Geom.Box b = boxes[i];
            if (b == null) continue;
            List<Geom.Point> pts = strokes.get(i);
            Geom.Shape shape = Geom.shapeOf(pts);
            if (shape == null || pts.size() < 2) continue;
            float longSide = Math.max(b.width(), b.height());
            float shortSide = Math.max(1f, Math.min(b.width(), b.height()));
            if (longSide < lineSize * 2.0f) continue;
            if (longSide / shortSide < 3.5f) continue;
            if (shape.straight < 0.95f) continue;
            // Count how many distinct other strokes pass close to this line's
            // own path. Distance-based so flat horizontal/vertical strokes
            // (zero-height boxes) are handled correctly.
            float tolerance = Math.max(2f, lineSize * 0.18f);
            int crossed = 0;
            for (int j = 0; j < n; j++) {
                if (j == i) continue;
                List<Geom.Point> other = strokes.get(j);
                if (Geom.shapeOf(other) == null) continue;
                if (nearPolyline(pts, other, tolerance)) crossed++;
            }
            if (crossed >= 3) out[i] = true;
        }
        return out;
    }

    /** True when any point of {@code probe} lies within tolerance of the path. */
    private static boolean nearPolyline(List<Geom.Point> path, List<Geom.Point> probe,
            float tolerance) {
        for (Geom.Point p : probe) {
            for (int k = 1; k < path.size(); k++) {
                Geom.Point a = path.get(k - 1);
                Geom.Point b = path.get(k);
                if (distanceToSegment(p, a, b) <= tolerance) return true;
            }
        }
        return false;
    }

    private static float distanceToSegment(Geom.Point p, Geom.Point a, Geom.Point b) {
        float dx = b.x - a.x;
        float dy = b.y - a.y;
        float len2 = dx * dx + dy * dy;
        if (len2 <= 0f) return (float) Math.hypot(p.x - a.x, p.y - a.y);
        float t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2;
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        float cx = a.x + t * dx;
        float cy = a.y + t * dy;
        return (float) Math.hypot(p.x - cx, p.y - cy);
    }

    /** Number of CJK characters in a reading (mapping not required). */
    public static int cjkCharCount(String text) {
        if (text == null) return 0;
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && Converter.isCjkChar(c)) n++;
        }
        return n;
    }

    /**
     * Counts horizontally separated glyph clusters within a stroke set
     * (overlapping X spans merge into one cluster). Used to distinguish a wide
     * multi-character text row from a compact 2-3 cluster math expression.
     */
    static int horizontalClusterCount(Geom.Box[] boxes) {
        if (boxes == null || boxes.length == 0) return 0;
        ArrayList<Geom.Box> valid = new ArrayList<Geom.Box>(boxes.length);
        for (int i = 0; i < boxes.length; i++) {
            if (boxes[i] != null) valid.add(boxes[i]);
        }
        if (valid.isEmpty()) return 0;
        java.util.Collections.sort(valid, new java.util.Comparator<Geom.Box>() {
            @Override public int compare(Geom.Box a, Geom.Box b) {
                int cmp = Float.compare(a.left, b.left);
                return cmp != 0 ? cmp : Float.compare(a.right, b.right);
            }
        });
        int clusters = 1;
        float curRight = valid.get(0).right;
        for (int i = 1; i < valid.size(); i++) {
            Geom.Box next = valid.get(i);
            if (next.left <= curRight) {
                if (next.right > curRight) curRight = next.right;
            } else {
                clusters++;
                curRight = next.right;
            }
        }
        return clusters;
    }

    /**
     * True when the stroke set contains a genuine tall fraction bar whose
     * stacked numerator + bar + denominator height clearly exceeds ordinary
     * single-row CJK glyph height.
     */
    private static boolean hasTallFractionBar(List<List<Geom.Point>> strokes, Geom.Box[] boxes) {
        if (strokes == null || boxes == null || boxes.length < 3) return false;
        ArrayList<Float> sizes = new ArrayList<Float>(boxes.length);
        for (Geom.Box b : boxes) {
            if (b != null) sizes.add(Math.max(b.width(), b.height()));
        }
        if (sizes.isEmpty()) return false;
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        float offsetScale = Math.max(lineSize, percentile(sizes, 0.70f));
        int n = boxes.length;
        float[] rowScale = new float[n];
        float[] rowTopOf = new float[n];
        float[] rowBottomOf = new float[n];
        boolean[] hasRowBand = new boolean[n];
        for (int i = 0; i < n; i++) rowScale[i] = offsetScale;
        computeRowBands(boxes, offsetScale, rowScale, rowTopOf, rowBottomOf, hasRowBand);
        float minPartHeight = Math.max(4f, lineSize * 0.25f);
        for (int i = 0; i < n; i++) {
            Geom.Box bar = boxes[i];
            if (bar == null) continue;
            float h = Math.max(1f, bar.height());
            if (bar.width() < h * BAR_ASPECT) continue;
            float effScale = rowScale[i];
            if (bar.width() < effScale * 1.20f) continue;
            boolean pierced = false;
            for (int j = 0; j < n; j++) {
                if (j == i || boxes[j] == null) continue;
                Geom.Box other = boxes[j];
                if (other.top < bar.top - 1f && other.bottom > bar.bottom + 1f
                        && other.right >= bar.left && other.left <= bar.right) {
                    pierced = true;
                    break;
                }
            }
            if (pierced) continue;
            float maxBarGap = Math.min(lineSize * MAX_BAR_GAP_RATIO,
                    Math.max(lineSize * 0.85f, bar.width() * 0.70f));
            Geom.Box aboveBox = null;
            Geom.Box belowBox = null;
            for (int j = 0; j < n; j++) {
                if (j == i || boxes[j] == null) continue;
                boolean onBarX = overlapsX(bar, boxes[j], bar.width() * 0.25f)
                        || (boxes[j].width() < 2f
                        && boxes[j].centerX() >= bar.left && boxes[j].centerX() <= bar.right);
                if (!onBarX) continue;
                if (boxes[j].bottom <= bar.top && (bar.top - boxes[j].bottom) <= maxBarGap) {
                    if (aboveBox == null) aboveBox = boxes[j].copy();
                    else aboveBox.include(boxes[j]);
                }
                if (boxes[j].top >= bar.bottom && (boxes[j].top - bar.bottom) <= maxBarGap) {
                    if (belowBox == null) belowBox = boxes[j].copy();
                    else belowBox.include(boxes[j]);
                }
            }
            if (aboveBox == null || belowBox == null) continue;
            if (Math.max(aboveBox.height(), belowBox.height()) < minPartHeight) continue;
            float stackedHeight = belowBox.bottom - aboveBox.top;
            if (stackedHeight >= effScale * 1.55f) return true;
        }
        return false;
    }

    /**
     * True when a single-row selection is clearly an ordinary Chinese text
     * line rather than a math expression: at least 4 CJK characters (and at
     * least 60% of visible characters are CJK), at least 4 horizontal ink
     * clusters, no math operator/symbol/function tokens, no tall fraction bar,
     * and every bound geometry anchor stroke belongs to a mapped CJK character
     * (so unmapped annotations or adjacent non-CJK math clusters remain
     * protected). Prevents slanted or tall CJK handwriting from being falsely
     * locked into {@code protected-text} / {@code keep}.
     */
    public static boolean isPureChineseTextRow(String text, List<List<Geom.Point>> strokes,
            int[] start, int[] end) {
        if (text == null || text.trim().isEmpty() || strokes == null || strokes.isEmpty()) {
            return false;
        }
        if (start == null || end == null
                || start.length != text.length() || end.length != text.length()) {
            return false;
        }
        if (hasMathToken(text) || MixedFormulaPlanner.hasFunctionParens(text)) return false;
        int visible = 0;
        int cjk = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            if (MixedFormulaPlanner.isUnicodeMathSymbol(c)) return false;
            visible++;
            if (Converter.isCjkChar(c)) cjk++;
        }
        if (cjk < 4 || visible == 0 || cjk * 10 < visible * 6) return false;
        if (spatialRows(strokes) > 1) return false;
        Geom.Box[] strokeBoxes = boxes(strokes);
        if (horizontalClusterCount(strokeBoxes) < 4) return false;
        if (hasTallFractionBar(strokes, strokeBoxes)) return false;
        boolean[] anchor = mathMask(strokes);
        boolean[] mappedCjk = new boolean[strokes.size()];
        for (int i = 0; i < text.length(); i++) {
            if (!Converter.isCjkChar(text.charAt(i))) continue;
            int s0 = start[i];
            int e0 = end[i];
            if (s0 < 0 || e0 < s0) continue;
            for (int k = s0; k <= e0 && k < mappedCjk.length; k++) {
                mappedCjk[k] = true;
            }
        }
        for (int k = 0; k < anchor.length && k < mappedCjk.length; k++) {
            if (anchor[k] && !mappedCjk[k]) return false;
        }
        return true;
    }

    /**
     * A single spatial row whose reading contains CJK characters is an ordinary
     * text line, not a 2D math expression: real stacked math spans rows. Such a
     * selection must take the text plan (which keeps ink when the character map
     * is insufficient) instead of being held back as an untrusted math group.
     */
    public static boolean singleRowTextLine(String text, List<List<Geom.Point>> strokes) {
        if (text == null || strokes == null) return false;
        if (cjkCharCount(text) < 2) return false;
        return spatialRows(strokes) <= 1;
    }

    /**
     * Counts CJK characters of a reading whose ink lies completely outside the
     * math cluster (independent text evidence) and those whose ink overlaps the
     * cluster (a fake CJK reading of math ink). Only the former is text evidence;
     * handwriting recognition of a formula routinely returns CJK garbage for
     * strokes that belong to the expression.
     */
    public static int[] cjkEvidenceSplit(List<List<Geom.Point>> strokes, boolean[] mask,
            String text, int[] start, int[] end) {
        int outside = 0;
        int inside = 0;
        if (text == null || start == null || end == null) return new int[]{0, 0};
        // Anchor components: bound math evidence itself (a small glyph bound
        // to a base glyph, or a fraction bar), grouped into local connected
        // components rather than one global bounding box across all rows. A
        // single global box over scattered math anchors across 6 rows would
        // enclose unrelated CJK rows in between and hide real text evidence.
        boolean[] anchor = mathMask(strokes);
        boolean[] anchorColumn = anchor;
        if (count(anchor) >= 2 && mask != null && mask.length >= anchor.length) {
            // Include same-row, same-column strokes of the grown math cluster
            // (e.g. top bar of a "lim" glyph directly above its bound bottom bar)
            // without ever expanding horizontally into adjacent CJK text.
            Geom.Box[] strokeBoxes = boxes(strokes);
            int[] rowOf = assignSpatialRows(strokeBoxes, null);
            anchorColumn = anchor.clone();
            for (int i = 0; i < anchorColumn.length && i < strokeBoxes.length; i++) {
                if (anchorColumn[i] || !mask[i] || strokeBoxes[i] == null) continue;
                Geom.Box bi = strokeBoxes[i];
                for (int j = 0; j < anchor.length && j < strokeBoxes.length; j++) {
                    if (!anchor[j] || strokeBoxes[j] == null) continue;
                    if (rowOf[i] != rowOf[j]) continue;
                    Geom.Box bj = strokeBoxes[j];
                    float overlapX = Math.min(bi.right, bj.right) - Math.max(bi.left, bj.left);
                    float minW = Math.max(1f, Math.min(bi.width(), bj.width()));
                    if (overlapX >= minW * OVERLAP_RATIO) {
                        anchorColumn[i] = true;
                        break;
                    }
                }
            }
        }
        List<Geom.Box> anchorComponents = count(anchor) >= 2
                ? maskComponentBoxes(strokes, anchorColumn)
                : java.util.Collections.<Geom.Box>emptyList();
        boolean[] inCluster;
        if (anchorComponents.isEmpty()) {
            // No real anchor: fall back to the grown mask components.
            inCluster = clusterCharacters(strokes, mask, text, start, end);
        } else {
            inCluster = new boolean[text.length()];
            for (int i = 0; i < text.length() && i < start.length && i < end.length; i++) {
                int s0 = start[i];
                int e0 = end[i];
                if (s0 < 0 || e0 < s0 || e0 >= strokes.size()) {
                    inCluster[i] = true;
                    continue;
                }
                Geom.Box charBox = charRangeBox(strokes, s0, e0);
                if (charBox == null) {
                    inCluster[i] = true;
                    continue;
                }
                inCluster[i] = overlapsAnyBox(charBox, anchorComponents);
            }
        }
        for (int i = 0; i < text.length() && i < start.length && i < end.length; i++) {
            if (!Converter.isCjkChar(text.charAt(i))) continue;
            int s0 = start[i];
            int e0 = end[i];
            if (s0 < 0 || e0 < s0 || e0 >= (strokes == null ? 0 : strokes.size())) continue;
            if (inCluster[i]) inside++;
            else outside++;
        }
        return new int[]{outside, inside};
    }

    /** Strokes whose ink lies completely outside the math cluster. */
    public static int outsideClusterStrokes(List<List<Geom.Point>> strokes, boolean[] mask) {
        if (strokes == null || mask == null) return 0;
        int n = Math.min(strokes.size(), mask.length);
        int outside = 0;
        for (int i = 0; i < n; i++) {
            if (mask[i]) continue;
            outside++;
        }
        return outside;
    }

    /** True when the group carries stacked 2D math structure. */
    public static boolean hasTwoDimensionalStructure(List<List<Geom.Point>> strokes) {
        boolean[] mask = mathMask(strokes);
        for (boolean b : mask) if (b) return true;
        return false;
    }

    /**
     * Single bounded analysis: stacked 2D evidence, the protection cluster it
     * implies, and the number of vertical bands the group spans.
     */
    public static Structure analyze(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty() || strokes.size() > MAX_STROKES) {
            return new Structure(null, false, 0, strokes == null ? 0 : strokes.size(), 0);
        }
        int n = strokes.size();
        Geom.Box[] boxes = boxes(strokes);
        ArrayList<Float> sizes = new ArrayList<Float>();
        ArrayList<Float> centers = new ArrayList<Float>();
        for (Geom.Box b : boxes) {
            if (b == null) continue;
            sizes.add(Math.max(b.width(), b.height()));
            centers.add(b.centerY());
        }
        if (sizes.isEmpty()) return new Structure(new boolean[n], false, 0, n, 0);
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        boolean[] base = mathMask(strokes);
        int boundCount = count(base);
        int bands = bands(centers, lineSize);
        // Multiple vertical bands alone are NOT math evidence: a numbered CJK
        // title also spans bands. Besides a bound small glyph / fraction bar
        // (mathMask), separated stacked components (e.g. a standalone "lim"
        // with overlapping ink underneath) count as math when boundCount < 2.
        // When boundCount >= 2, seed strictly from proven bound strokes (base)
        // so unrelated stacked horizontal strokes inside ordinary CJK glyphs on
        // other rows never become math seeds.
        boolean[] stack = stackedPairs(boxes, lineSize);
        int stackCount = count(stack);
        if (boundCount < 2 && stackCount < 2) {
            return new Structure(base, false, bands, n, boundCount);
        }
        int[] rowCountOut = new int[1];
        int[] rowOf = assignSpatialRows(boxes, rowCountOut);
        int rows = rowCountOut[0];
        float offsetScale = Math.max(lineSize, percentile(sizes, 0.70f));
        float[] rowScale = new float[n];
        float[] rowTopOf = new float[n];
        float[] rowBottomOf = new float[n];
        boolean[] hasRowBand = new boolean[n];
        for (int i = 0; i < n; i++) rowScale[i] = offsetScale;
        computeRowBands(boxes, offsetScale, rowScale, rowTopOf, rowBottomOf, hasRowBand);
        boolean[] seed = boundCount >= 2 ? base.clone() : stack.clone();
        boolean[] grown = grow(seed, boxes, rowOf, hasRowBand, rowScale, rows, lineSize);
        // A long expression (nested limits, several terms) is legitimately wider
        // than the compact cluster limit, so bound super/subscript or fraction
        // evidence (boundCount) is authoritative and never vetoed by width.
        // Without bound evidence, weak stackedPairs only count within a single
        // compact row (ordinary multi-row CJK glyphs must not be promoted).
        if (boundCount < 2 && (rows > 1 || !compact(grown, boxes, lineSize))) {
            return new Structure(new boolean[n], false, bands, n, boundCount);
        }
        return new Structure(grown, true, bands, n, boundCount);
    }

    /**
     * Visual row summary after merging writing-order spatial groups whose
     * vertical spans overlap (e.g. a connector glyph written after a 2-row
     * formula at the same Y as the top row stays in that visual row).
     * Returns {@code {visualRows, unboundVisualRows}}.
     */
    public static int[] visualRowStats(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty() || strokes.size() > MAX_STROKES) {
            return new int[]{0, 0};
        }
        Geom.Box[] boxes = boxes(strokes);
        ArrayList<Float> sizes = new ArrayList<Float>(boxes.length);
        for (Geom.Box b : boxes) {
            if (b != null) sizes.add(Math.max(b.width(), b.height()));
        }
        if (sizes.isEmpty()) return new int[]{0, 0};
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        int[] rowCountOut = new int[1];
        int[] rowOf = assignSpatialRows(boxes, rowCountOut);
        int rawRows = rowCountOut[0];
        if (rawRows <= 0) return new int[]{0, 0};
        boolean[] anchor = mathMask(strokes);
        Geom.Box[] groupBounds = new Geom.Box[rawRows];
        boolean[] groupHasAnchor = new boolean[rawRows];
        for (int i = 0; i < boxes.length; i++) {
            int r = rowOf[i];
            if (r < 0 || r >= rawRows || boxes[i] == null) continue;
            if (groupBounds[r] == null) groupBounds[r] = boxes[i].copy();
            else groupBounds[r].include(boxes[i]);
            if (i < anchor.length && anchor[i]) groupHasAnchor[r] = true;
        }
        // Merge spatial groups that occupy the same visual vertical band.
        int[] parent = new int[rawRows];
        for (int r = 0; r < rawRows; r++) parent[r] = r;
        for (int a = 0; a < rawRows; a++) {
            if (groupBounds[a] == null) continue;
            for (int b = a + 1; b < rawRows; b++) {
                if (groupBounds[b] == null) continue;
                Geom.Box ba = groupBounds[a];
                Geom.Box bb = groupBounds[b];
                float overlapY = Math.min(ba.bottom, bb.bottom) - Math.max(ba.top, bb.top);
                float minH = Math.max(1f, Math.min(ba.height(), bb.height()));
                boolean sameBand = overlapY >= minH * 0.35f
                        || Math.abs(ba.centerY() - bb.centerY()) <= lineSize * BAND_RATIO;
                if (sameBand) {
                    int ra = findRoot(parent, a);
                    int rb = findRoot(parent, b);
                    if (ra != rb) parent[rb] = ra;
                }
            }
        }
        boolean[] rootPresent = new boolean[rawRows];
        boolean[] rootHasAnchor = new boolean[rawRows];
        for (int r = 0; r < rawRows; r++) {
            if (groupBounds[r] == null) continue;
            int root = findRoot(parent, r);
            rootPresent[root] = true;
            if (groupHasAnchor[r]) rootHasAnchor[root] = true;
        }
        int visualRows = 0;
        int unboundRows = 0;
        for (int r = 0; r < rawRows; r++) {
            if (!rootPresent[r]) continue;
            visualRows++;
            if (!rootHasAnchor[r]) unboundRows++;
        }
        return new int[]{visualRows, unboundRows};
    }

    private static int findRoot(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    /**
     * Whole-group HME eligibility: bounded stroke count, proven 2D evidence and
     * no more than two spatial rows (a real multi-line text block must never be
     * sent to HME as one expression).
     */
    public static boolean wholeGroupEligible(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty()
                || strokes.size() > MAX_WHOLE_STROKES) return false;
        Structure st = analyze(strokes);
        if (!st.strong) return false;
        return spatialRows(strokes) <= 2;
    }

    /** Number of real spatial rows, using the module's own line grouping. */
    public static int spatialRows(List<List<Geom.Point>> strokes) {
        if (strokes == null || strokes.isEmpty()) return 0;
        ArrayList<List<Geom.Point>> copy = new ArrayList<List<Geom.Point>>(strokes);
        List<List<List<Geom.Point>>> groups = Geom.splitSpatialGroups(copy,
                new Geom.BoxOf<List<Geom.Point>>() {
                    @Override public Geom.Box boxOf(List<Geom.Point> item) {
                        if (Geom.shapeOf(item) == null) return null;
                        try {
                            return Geom.bbox(item);
                        } catch (IllegalArgumentException e) {
                            return null;
                        }
                    }
                });
        return groups.size();
    }

    /**
     * Strokes that form vertically separated but column-overlapping pairs: the
     * signature of stacked math (a numerator over a denominator, a limit glyph
     * over its subscript) and never of side-by-side strokes in one CJK glyph.
     */
    private static boolean[] stackedPairs(Geom.Box[] boxes, float lineSize) {
        int n = boxes.length;
        boolean[] mask = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (boxes[i] == null) continue;
            for (int j = i + 1; j < n; j++) {
                if (boxes[j] == null) continue;
                Geom.Box a = boxes[i];
                Geom.Box b = boxes[j];
                float gapY = Math.max(b.top - a.bottom, a.top - b.bottom);
                if (gapY < Math.max(1f, lineSize * 0.06f)) continue;
                if (gapY > lineSize * MAX_STACK_GAP_RATIO) continue;
                if (Math.abs(a.centerY() - b.centerY()) > lineSize * MAX_STACK_CENTER_RATIO) {
                    continue;
                }
                float overlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
                float need = Math.min(a.width(), b.width()) * 0.45f;
                if (overlap < need) continue;
                if (Math.abs(a.centerX() - b.centerX()) > lineSize * 0.75f) continue;
                mask[i] = true;
                mask[j] = true;
            }
        }
        return mask;
    }

    private static boolean compact(boolean[] mask, Geom.Box[] boxes, float lineSize) {
        Geom.Box cluster = null;
        for (int i = 0; i < mask.length; i++) {
            if (!mask[i] || boxes[i] == null) continue;
            if (cluster == null) cluster = boxes[i].copy();
            else cluster.include(boxes[i]);
        }
        if (cluster == null) return false;
        return cluster.width() <= lineSize * MAX_CLUSTER_WIDTH_RATIO
                && cluster.height() <= lineSize * 2.2f;
    }

    private static Geom.Box[] boxes(List<List<Geom.Point>> strokes) {
        Geom.Box[] boxes = new Geom.Box[strokes.size()];
        for (int i = 0; i < strokes.size(); i++) {
            List<Geom.Point> pts = strokes.get(i);
            if (Geom.shapeOf(pts) == null) continue;
            try {
                boxes[i] = Geom.bbox(pts);
            } catch (IllegalArgumentException e) {
                boxes[i] = null;
            }
        }
        return boxes;
    }

    private static int bands(List<Float> centers, float lineSize) {
        if (centers.isEmpty()) return 0;
        ArrayList<Float> sorted = new ArrayList<Float>(centers);
        java.util.Collections.sort(sorted);
        int bands = 1;
        float last = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            float v = sorted.get(i);
            if (v - last > lineSize * BAND_RATIO) bands++;
            last = v;
        }
        return bands;
    }

    private static boolean sameBand(Geom.Box a, Geom.Box b, float lineSize) {
        return Math.abs(a.centerY() - b.centerY()) <= lineSize * BAND_RATIO;
    }

    private static boolean[] grow(boolean[] seed, Geom.Box[] boxes, int[] rowOf,
            boolean[] hasRowBand, float[] rowScale, int rows, float lineSize) {
        int n = seed.length;
        boolean[] mask = new boolean[n];
        float[] originLeft = new float[n];
        float[] originRight = new float[n];
        int[] queue = new int[n];
        int qHead = 0;
        int qTail = 0;

        // 1. Group initial seed strokes into local same-row components so each
        // multi-stroke math seed (e.g. fraction bar + numerator/denominator)
        // defines one unified horizontal origin span [originLeft, originRight].
        int[] compId = new int[n];
        for (int i = 0; i < n; i++) compId[i] = -1;
        int nextComp = 0;
        ArrayList<Float> compLeft = new ArrayList<Float>();
        ArrayList<Float> compRight = new ArrayList<Float>();
        int[] bfs = new int[n];
        for (int i = 0; i < n; i++) {
            if (!seed[i] || boxes[i] == null || compId[i] >= 0) continue;
            int cid = nextComp++;
            float cLeft = boxes[i].left;
            float cRight = boxes[i].right;
            compId[i] = cid;
            int bh = 0;
            int bt = 0;
            bfs[bt++] = i;
            while (bh < bt) {
                int u = bfs[bh++];
                Geom.Box bu = boxes[u];
                float uScale = Math.max(lineSize, rowScale[u]);
                for (int v = 0; v < n; v++) {
                    if (!seed[v] || boxes[v] == null || compId[v] >= 0) continue;
                    if (rowOf[v] != rowOf[u]) continue;
                    Geom.Box bv = boxes[v];
                    float gapX = Math.max(bv.left - bu.right, bu.left - bv.right);
                    float gapY = Math.max(bv.top - bu.bottom, bu.top - bv.bottom);
                    if (gapX <= uScale * 1.5f && gapY <= lineSize * MAX_BAR_GAP_RATIO) {
                        compId[v] = cid;
                        if (bv.left < cLeft) cLeft = bv.left;
                        if (bv.right > cRight) cRight = bv.right;
                        bfs[bt++] = v;
                    }
                }
            }
            compLeft.add(cLeft);
            compRight.add(cRight);
        }

        for (int i = 0; i < n; i++) {
            if (seed[i] && boxes[i] != null && compId[i] >= 0) {
                mask[i] = true;
                originLeft[i] = compLeft.get(compId[i]);
                originRight[i] = compRight.get(compId[i]);
                queue[qTail++] = i;
            }
        }

        // 2. Bounded BFS growth from each seed component:
        //    - Never bridge across spatial rows from a grown non-seed stroke
        //      or into an established multi-character text row band.
        //    - Within the same spatial row, require tight clusterNear spacing
        //      and cap horizontal reach relative to the originating seed span
        //      so adjacent wide CJK text cannot be flooded. Long multi-character
        //      single rows (>= 5 horizontal clusters) keep growth tightly local
        //      (1.5 em) so an inline math cluster never swallows neighbouring
        //      Chinese phrases.
        float reachFactor;
        if (rows > 1) {
            reachFactor = 2.0f;
        } else if (horizontalClusterCount(boxes) >= 5) {
            reachFactor = 1.5f;
        } else {
            reachFactor = MAX_CLUSTER_WIDTH_RATIO;
        }
        while (qHead < qTail) {
            int j = queue[qHead++];
            Geom.Box bj = boxes[j];
            float scale = Math.max(lineSize, rowScale[j]);
            float maxReachX = scale * reachFactor + 0.01f;
            float minAllowedX = originLeft[j] - maxReachX;
            float maxAllowedX = originRight[j] + maxReachX;
            for (int i = 0; i < n; i++) {
                if (mask[i] || boxes[i] == null) continue;
                Geom.Box bi = boxes[i];
                if (rowOf[i] != rowOf[j]) {
                    if (!seed[j] || hasRowBand[i]) continue;
                    float gapY = Math.max(bj.top - bi.bottom, bi.top - bj.bottom);
                    if (gapY > lineSize * MAX_STACK_GAP_RATIO) continue;
                    if (Math.abs(bi.centerY() - bj.centerY()) > lineSize * MAX_STACK_CENTER_RATIO) {
                        continue;
                    }
                    float overlapX = Math.min(bi.right, bj.right) - Math.max(bi.left, bj.left);
                    float minW = Math.max(1f, Math.min(bi.width(), bj.width()));
                    if (overlapX < minW * OVERLAP_RATIO) continue;
                } else {
                    if (!clusterNear(bi, bj, lineSize)) continue;
                    if (bi.right > maxAllowedX || bi.left < minAllowedX) continue;
                }
                mask[i] = true;
                originLeft[i] = originLeft[j];
                originRight[i] = originRight[j];
                queue[qTail++] = i;
            }
        }
        return mask;
    }

    /**
     * Protection mask used before overwriting ink with a text reading. A single
     * small stacked glyph is not enough evidence (a numbered list can look like
     * that), so protection requires at least two structurally bound strokes.
     */
    public static boolean[] strongMask(List<List<Geom.Point>> strokes) {
        boolean[] mask = mathMask(strokes);
        if (count(mask) >= 2) return mask;
        return new boolean[mask.length];
    }

    /**
     * Protection mask for untrusted math: the stacked core plus the strokes
     * spatially bound to it (e.g. the "lim" glyph beside its subscript), so a
     * wrong HWR CJK reading cannot overwrite only part of the math cluster
     * while the text around it still converts.
     */
    public static boolean[] protectedMask(List<List<Geom.Point>> strokes) {
        return analyze(strokes).protect;
    }

    private static boolean clusterNear(Geom.Box a, Geom.Box b, float lineSize) {
        float gapX = Math.max(b.left - a.right, a.left - b.right);
        if (gapX > lineSize * 0.55f) return false;
        float gapY = Math.max(b.top - a.bottom, a.top - b.bottom);
        if (gapY > lineSize * MAX_STACK_GAP_RATIO) return false;
        float overlapY = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
        float overlapX = Math.min(a.right, b.right) - Math.max(a.left, b.left);
        float minH = Math.max(1f, Math.min(a.height(), b.height()));
        float minW = Math.max(1f, Math.min(a.width(), b.width()));
        if (overlapY >= minH * 0.25f || (gapY <= 0f && Math.min(a.height(), b.height()) < 1f)) {
            return true;
        }
        if (Math.abs(a.centerY() - b.centerY()) > lineSize * MAX_STACK_CENTER_RATIO) {
            return false;
        }
        return overlapX >= minW * 0.25f
                || (gapX <= lineSize * 0.35f && gapY <= lineSize * 0.25f);
    }

    private static int[] assignSpatialRows(final Geom.Box[] boxes, int[] rowCountOut) {
        int n = boxes.length;
        int[] rowOf = new int[n];
        for (int i = 0; i < n; i++) rowOf[i] = -1;
        ArrayList<Integer> indices = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) {
            if (boxes[i] != null) indices.add(Integer.valueOf(i));
        }
        if (indices.isEmpty()) {
            if (rowCountOut != null && rowCountOut.length > 0) rowCountOut[0] = 0;
            return rowOf;
        }
        List<List<Integer>> groups = Geom.splitSpatialGroups(indices, new Geom.BoxOf<Integer>() {
            @Override public Geom.Box boxOf(Integer item) {
                return boxes[item.intValue()];
            }
        });
        for (int r = 0; r < groups.size(); r++) {
            for (Integer idx : groups.get(r)) {
                rowOf[idx.intValue()] = r;
            }
        }
        if (rowCountOut != null && rowCountOut.length > 0) rowCountOut[0] = groups.size();
        return rowOf;
    }

    private static Geom.Box charRangeBox(List<List<Geom.Point>> strokes, int start, int end) {
        Geom.Box charBox = null;
        for (int k = start; k <= end; k++) {
            List<Geom.Point> pts = strokes.get(k);
            if (Geom.shapeOf(pts) == null) continue;
            Geom.Box b;
            try {
                b = Geom.bbox(pts);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (charBox == null) charBox = b.copy();
            else charBox.include(b);
        }
        return charBox;
    }

    private static boolean overlapsAnyBox(Geom.Box charBox, List<Geom.Box> components) {
        for (Geom.Box comp : components) {
            float margin = Math.max(2f, Math.min(comp.width(), comp.height()) * 0.05f);
            boolean overlapsX = charBox.right > comp.left - margin
                    && charBox.left < comp.right + margin;
            boolean overlapsY = charBox.bottom > comp.top - margin
                    && charBox.top < comp.bottom + margin;
            if (overlapsX && overlapsY) return true;
        }
        return false;
    }

    /**
     * Groups masked strokes into local connected component bounding boxes so
     * separated math expressions (on different rows or opposite sides of a
     * row) do not merge into one global rectangle covering unrelated CJK text.
     */
    private static List<Geom.Box> maskComponentBoxes(List<List<Geom.Point>> strokes,
            boolean[] mask) {
        ArrayList<Geom.Box> out = new ArrayList<Geom.Box>();
        if (strokes == null || mask == null || mask.length == 0) return out;
        int n = Math.min(strokes.size(), mask.length);
        Geom.Box[] boxes = boxes(strokes);
        ArrayList<Float> sizes = new ArrayList<Float>(n);
        for (Geom.Box b : boxes) {
            if (b != null) sizes.add(Math.max(b.width(), b.height()));
        }
        if (sizes.isEmpty()) return out;
        float lineSize = Math.max(Geom.MIN_CELL, median(sizes));
        int[] rowOf = assignSpatialRows(boxes, null);
        boolean[] visited = new boolean[n];
        int[] bfs = new int[n];
        for (int i = 0; i < n; i++) {
            if (!mask[i] || boxes[i] == null || visited[i]) continue;
            visited[i] = true;
            Geom.Box comp = boxes[i].copy();
            int bh = 0;
            int bt = 0;
            bfs[bt++] = i;
            while (bh < bt) {
                int u = bfs[bh++];
                Geom.Box bu = boxes[u];
                for (int v = 0; v < n; v++) {
                    if (!mask[v] || boxes[v] == null || visited[v]) continue;
                    Geom.Box bv = boxes[v];
                    boolean connected;
                    if (rowOf[u] == rowOf[v]) {
                        float gapX = Math.max(bv.left - bu.right, bu.left - bv.right);
                        float gapY = Math.max(bv.top - bu.bottom, bu.top - bv.bottom);
                        connected = gapX <= lineSize * 1.5f
                                && gapY <= lineSize * MAX_BAR_GAP_RATIO;
                    } else {
                        float gapY = Math.max(bv.top - bu.bottom, bu.top - bv.bottom);
                        float overlapX = Math.min(bu.right, bv.right)
                                - Math.max(bu.left, bv.left);
                        float minW = Math.max(1f, Math.min(bu.width(), bv.width()));
                        connected = gapY <= lineSize * MAX_BAR_GAP_RATIO
                                && overlapX >= minW * 0.25f;
                    }
                    if (connected) {
                        visited[v] = true;
                        comp.include(bv);
                        bfs[bt++] = v;
                    }
                }
            }
            out.add(comp);
        }
        return out;
    }

    public static boolean hasAny(boolean[] mask) {
        if (mask == null) return false;
        for (boolean b : mask) if (b) return true;
        return false;
    }

    public static int count(boolean[] mask) {
        if (mask == null) return 0;
        int c = 0;
        for (boolean b : mask) if (b) c++;
        return c;
    }

    private static boolean overlapsX(Geom.Box a, Geom.Box b, float minWidth) {
        float left = Math.max(a.left, b.left);
        float right = Math.min(a.right, b.right);
        if (right <= left) return false;
        float need = Math.max(1f, Math.min(minWidth, Math.min(a.width(), b.width()))
                * OVERLAP_RATIO);
        return (right - left) >= need;
    }

    private static void computeRowBands(final Geom.Box[] boxes, float offsetScale,
            float[] rowScale, float[] rowTopOf, float[] rowBottomOf, boolean[] hasRowBand) {
        int n = boxes.length;
        ArrayList<Integer> indices = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) {
            if (boxes[i] != null) indices.add(Integer.valueOf(i));
        }
        if (indices.size() < 3) return;
        List<List<Integer>> rows = Geom.splitSpatialGroups(indices, new Geom.BoxOf<Integer>() {
            @Override public Geom.Box boxOf(Integer item) {
                return boxes[item.intValue()];
            }
        });
        for (List<Integer> row : rows) {
            if (row.size() < 3) continue;
            ArrayList<Geom.Box> rowBoxes = new ArrayList<Geom.Box>(row.size());
            for (Integer idx : row) {
                Geom.Box b = boxes[idx.intValue()];
                if (b != null) rowBoxes.add(b);
            }
            if (rowBoxes.size() < 3) continue;
            java.util.Collections.sort(rowBoxes, new java.util.Comparator<Geom.Box>() {
                @Override public int compare(Geom.Box a, Geom.Box b) {
                    int cmp = Float.compare(a.left, b.left);
                    return cmp != 0 ? cmp : Float.compare(a.right, b.right);
                }
            });
            ArrayList<Geom.Box> clusters = new ArrayList<Geom.Box>();
            Geom.Box cur = rowBoxes.get(0).copy();
            for (int k = 1; k < rowBoxes.size(); k++) {
                Geom.Box next = rowBoxes.get(k);
                if (next.left <= cur.right) {
                    cur.include(next);
                } else {
                    clusters.add(cur);
                    cur = next.copy();
                }
            }
            clusters.add(cur);
            if (clusters.size() < 3) continue;
            ArrayList<Float> heights = new ArrayList<Float>(clusters.size());
            ArrayList<Float> tops = new ArrayList<Float>(clusters.size());
            ArrayList<Float> bottoms = new ArrayList<Float>(clusters.size());
            for (Geom.Box c : clusters) {
                heights.add(c.height());
                tops.add(c.top);
                bottoms.add(c.bottom);
            }
            float rowH = median(heights);
            if (rowH < Geom.MIN_CELL) continue;
            float rTop = median(tops);
            float rBot = median(bottoms);
            float eff = Math.max(offsetScale, rowH);
            for (Integer idx : row) {
                int i = idx.intValue();
                rowScale[i] = eff;
                rowTopOf[i] = rTop;
                rowBottomOf[i] = rBot;
                hasRowBand[i] = true;
            }
        }
    }

    private static float median(List<Float> values) {
        if (values.isEmpty()) return 0f;
        ArrayList<Float> sorted = new ArrayList<Float>(values);
        java.util.Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2)
                : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2f;
    }

    private static float percentile(List<Float> values, float p) {
        if (values.isEmpty()) return 0f;
        ArrayList<Float> sorted = new ArrayList<Float>(values);
        java.util.Collections.sort(sorted);
        int idx = Math.round((sorted.size() - 1) * p);
        if (idx < 0) idx = 0;
        if (idx >= sorted.size()) idx = sorted.size() - 1;
        return sorted.get(idx);
    }
}
