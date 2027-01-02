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
    /** 同行空白分隔公式段允许的最大水平轻微重叠比例（以行高为单位）。 */
    public static final float MERGE_MAX_OVERLAP_FACTOR = 0.5f;
    /** 同行空白分隔公式段允许的最大垂直间隔比例（以行高为单位）。 */
    public static final float MERGE_MAX_VERTICAL_GAP_FACTOR = 0.35f;
    /** 同行空白分隔公式段允许的最大垂直中心距比例（以行高为单位）。 */
    public static final float MERGE_MAX_CENTER_DY_FACTOR = 0.85f;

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
                // Merge whitespace-separated formula parts (e.g. "x = 1") when
                // the stroke ranges are adjacent and the geometric gap is small.
                if (!segments.isEmpty()) {
                    Segment prev = segments.get(segments.size() - 1);
                    if (prev.kind == Kind.FORMULA
                            && onlyWhitespace(text, prev.charEnd + 1, charStart)
                            && strokeStart == prev.strokeEnd + 1
                            && canMergeFormula(prev, strokeStart, strokeEnd, boxes)) {
                        int mergedEnd = strokeEnd;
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
        // Segment-level math evidence pre-check: only keep FORMULA candidates
        // that show textual math operators/structure or 2D math geometry.
        // Ordinary digits, English words, and punctuation are downgraded to
        // unconverted text so they never trigger HME.
        ArrayList<Segment> filtered = new ArrayList<Segment>(segments.size());
        for (Segment seg : segments) {
            if (seg.kind == Kind.FORMULA) {
                if (!hasFormulaEvidence(seg.text, seg.strokeStart, seg.strokeEnd, boxes)) {
                    continue;
                }
                if (seg.strokeCount() > MAX_FORMULA_STROKES) return null;
            }
            filtered.add(seg);
        }
        // Final safety: CJK and formula segments must be ordered and disjoint.
        int lastEnd = -1;
        for (Segment seg : filtered) {
            if (seg.strokeStart <= lastEnd) return null;
            lastEnd = seg.strokeEnd;
        }
        return filtered;
    }

    /**
     * Tolerant planner for explicit single-row mixed selections: used only when
     * strict {@link #plan} returns null (for example due to a shared cursive
     * CJK stroke, an out-of-order punctuation stroke, or one missing CJK glyph).
     * Extracts disjoint CJK runs and credible FORMULA spans without dropping
     * the entire line.
     */
    static List<Segment> planSelectionTolerant(String text, int[] start, int[] end,
            int strokeCount, GlyphLookup glyphs, BoxLookup boxes) {
        if (text == null || text.length() == 0 || start == null || end == null
                || start.length != text.length() || end.length != text.length()
                || strokeCount <= 0 || glyphs == null) {
            return null;
        }
        boolean[] claimed = new boolean[strokeCount];
        ArrayList<Segment> raw = new ArrayList<Segment>();
        int i = 0;
        while (i < text.length()) {
            int cls = classify(text.charAt(i), true);
            if (cls != 1 && cls != 2) {
                i++;
                continue;
            }
            Kind kind = cls == 1 ? Kind.CJK : Kind.FORMULA;
            int charStart = i;
            int strokeStart = -1;
            int strokeEnd = -1;
            int prevCharStart = -1;
            StringBuilder run = new StringBuilder();
            while (i < text.length() && classify(text.charAt(i), true) == cls) {
                char ch = text.charAt(i);
                int s = start[i];
                int e = end[i];
                boolean valid = s >= 0 && e >= s && e < strokeCount;
                if (!valid || (kind == Kind.CJK && !glyphs.hasGlyph(ch))) {
                    if (run.length() > 0) break;
                    i++;
                    charStart = i;
                    continue;
                }
                if (run.length() == 0) {
                    if (anyClaimed(claimed, s, e)) {
                        i++;
                        charStart = i;
                        continue;
                    }
                    strokeStart = s;
                    strokeEnd = e;
                    prevCharStart = s;
                    run.append(ch);
                    i++;
                } else if (kind == Kind.CJK) {
                    if (s == strokeEnd + 1 && !anyClaimed(claimed, s, e)) {
                        strokeEnd = e;
                        prevCharStart = s;
                        run.append(ch);
                        i++;
                    } else if (s >= prevCharStart && s <= strokeEnd
                            && !anyClaimed(claimed, Math.max(s, strokeEnd + 1), e)) {
                        if (e > strokeEnd) strokeEnd = e;
                        prevCharStart = s;
                        run.append(ch);
                        i++;
                    } else {
                        break;
                    }
                } else {
                    if (s == strokeEnd + 1 && !anyClaimed(claimed, s, e)) {
                        strokeEnd = e;
                        prevCharStart = s;
                        run.append(ch);
                        i++;
                    } else {
                        break;
                    }
                }
            }
            if (run.length() == 0 || strokeStart < 0 || strokeEnd < strokeStart) continue;
            int charEnd = charStart + run.length() - 1;
            if (kind == Kind.FORMULA && !raw.isEmpty()) {
                Segment prev = raw.get(raw.size() - 1);
                if (prev.kind == Kind.FORMULA
                        && onlyWhitespace(text, prev.charEnd + 1, charStart)
                        && strokeStart == prev.strokeEnd + 1
                        && canMergeFormula(prev, strokeStart, strokeEnd, boxes)) {
                    for (int k = strokeStart; k <= strokeEnd; k++) claimed[k] = true;
                    raw.set(raw.size() - 1, new Segment(Kind.FORMULA, prev.text + run.toString(),
                            prev.charStart, charEnd, prev.strokeStart, strokeEnd));
                    continue;
                }
            }
            for (int k = strokeStart; k <= strokeEnd; k++) claimed[k] = true;
            raw.add(new Segment(kind, run.toString(), charStart, charEnd, strokeStart, strokeEnd));
        }
        ArrayList<Segment> filtered = new ArrayList<Segment>(raw.size());
        for (Segment seg : raw) {
            if (seg.kind == Kind.FORMULA) {
                if (seg.strokeCount() > MAX_FORMULA_STROKES) continue;
                if (!hasFormulaEvidence(seg.text, seg.strokeStart, seg.strokeEnd, boxes)) continue;
            }
            filtered.add(seg);
        }
        return filtered.isEmpty() ? null : filtered;
    }

    private static boolean anyClaimed(boolean[] claimed, int from, int toInclusive) {
        if (toInclusive < from) return false;
        for (int k = from; k <= toInclusive && k < claimed.length; k++) {
            if (k >= 0 && claimed[k]) return true;
        }
        return false;
    }

    /**
     * Segment-level pre-check: true when a candidate non-CJK segment has
     * textual math operators/structure or 2D geometric math structure
     * (fraction bar or super/subscript).
     */
    static boolean hasFormulaEvidence(String segText, int strokeStart, int strokeEnd,
            BoxLookup boxes) {
        if (hasMathTextEvidence(segText)) return true;
        return hasGeometricMathEvidence(strokeStart, strokeEnd, boxes);
    }

    private static boolean hasMathTextEvidence(String segText) {
        if (segText == null || segText.length() == 0) return false;
        boolean hasAlnum = false;
        boolean hasOperandOp = false;
        boolean hasExplicitMath = false;
        for (int i = 0; i < segText.length(); i++) {
            char c = segText.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')) {
                hasAlnum = true;
            } else if ("=+-*/^_<>|".indexOf(c) >= 0) {
                hasOperandOp = true;
            } else if (c == '{' || c == '}' || c == '\\') {
                hasExplicitMath = true;
            } else if (isUnicodeMathSymbol(c)) {
                if (isStrongUnicodeMathSymbol(c)) {
                    hasExplicitMath = true;
                } else {
                    hasOperandOp = true;
                }
            }
        }
        if (hasExplicitMath) return true;
        if (hasOperandOp && hasAlnum) return true;
        return hasFunctionParens(segText);
    }

    /**
     * Detects paired parentheses/brackets representing a math function or
     * indexed variable such as f(x), sin(x), f(x,y), a[i], while rejecting
     * plain numbering like (1) or (a).
     */
    static boolean hasFunctionParens(String s) {
        int len = s.length();
        for (int i = 1; i < len; i++) {
            char open = s.charAt(i);
            if (open != '(' && open != '[') continue;
            char close = open == '(' ? ')' : ']';
            // Require a short alphabetic prefix (1..4 letters) immediately before '(' or '['.
            int prefixStart = i;
            while (prefixStart > 0 && isAsciiLetter(s.charAt(prefixStart - 1))) {
                prefixStart--;
            }
            int prefixLen = i - prefixStart;
            if (prefixLen < 1 || prefixLen > 4) continue;
            int depth = 1;
            boolean insideAlnum = false;
            for (int j = i + 1; j < len; j++) {
                char c = s.charAt(j);
                if (c == open) {
                    depth++;
                } else if (c == close) {
                    depth--;
                    if (depth == 0) {
                        if (insideAlnum) return true;
                        break;
                    }
                } else if (isAsciiLetter(c) || (c >= '0' && c <= '9')) {
                    insideAlnum = true;
                }
            }
        }
        return false;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /**
     * Lightweight box-based 2D math check for a single candidate segment:
     * detects fraction bars (wide flat stroke with local ink above and below)
     * and clear super/subscripts protruding above or below a larger base glyph.
     */
    private static boolean hasGeometricMathEvidence(int strokeStart, int strokeEnd,
            BoxLookup boxes) {
        if (boxes == null || strokeEnd <= strokeStart) return false;
        int n = strokeEnd - strokeStart + 1;
        Geom.Box[] strokeBoxes = new Geom.Box[n];
        ArrayList<Float> sizes = new ArrayList<Float>(n);
        for (int i = 0; i < n; i++) {
            Geom.Box b = boxes.boxOf(strokeStart + i);
            if (b != null && Geom.validBox(b)) {
                strokeBoxes[i] = b;
                sizes.add(Math.max(b.width(), b.height()));
            }
        }
        if (sizes.size() < 2) return false;
        float lineSize = Math.max(Geom.MIN_CELL, Geom.median(sizes, Geom.MIN_CELL));

        // 1. Fraction bar: wide flat stroke with local ink both above and below.
        for (int i = 0; i < n; i++) {
            Geom.Box bar = strokeBoxes[i];
            if (bar == null) continue;
            float h = Math.max(1f, bar.height());
            if (bar.width() < h * SelectionMath.BAR_ASPECT) continue;
            float maxBarGap = Math.min(lineSize * SelectionMath.MAX_BAR_GAP_RATIO,
                    Math.max(lineSize * 0.85f, bar.width() * 0.70f));
            boolean above = false;
            boolean below = false;
            for (int j = 0; j < n; j++) {
                if (j == i || strokeBoxes[j] == null) continue;
                Geom.Box other = strokeBoxes[j];
                float overlap = Math.min(bar.right, other.right) - Math.max(bar.left, other.left);
                boolean onBarX = overlap >= bar.width() * 0.25f
                        || (other.width() < 2f
                        && other.centerX() >= bar.left && other.centerX() <= bar.right);
                if (!onBarX) continue;
                if (other.bottom <= bar.top && (bar.top - other.bottom) <= maxBarGap) {
                    above = true;
                }
                if (other.top >= bar.bottom && (other.top - bar.bottom) <= maxBarGap) {
                    below = true;
                }
            }
            if (above && below) return true;
        }

        // 2. Super/subscript: clearly smaller non-dot stroke protruding above
        // or below a larger adjacent/overlapping base stroke.
        float maxStackGap = lineSize * SelectionMath.MAX_STACK_GAP_RATIO;
        float minStackOffset = lineSize * SelectionMath.STACK_OFFSET_RATIO;
        float maxStackCenter = lineSize * SelectionMath.MAX_STACK_CENTER_RATIO;
        for (int i = 0; i < n; i++) {
            Geom.Box small = strokeBoxes[i];
            if (small == null) continue;
            float smallSize = Math.max(small.width(), small.height());
            if (smallSize < lineSize * 0.20f || smallSize > lineSize * SelectionMath.SMALL_RATIO) {
                continue;
            }
            for (int j = 0; j < n; j++) {
                if (j == i || strokeBoxes[j] == null) continue;
                Geom.Box base = strokeBoxes[j];
                float bigSize = Math.max(base.width(), base.height());
                if (bigSize <= smallSize * 1.15f) continue;
                if (small.top >= base.top && small.bottom <= base.bottom) continue;
                // Must sit near or overlapping the right side of the base glyph
                // (avoids pairing a dot directly over a thin vertical stem like 'i').
                float gapX = Math.max(small.left - base.right, base.left - small.right);
                if (gapX > lineSize * 0.45f) continue;
                if (small.centerX() < base.centerX()) continue;
                float gapY = Math.max(small.top - base.bottom, base.top - small.bottom);
                if (gapY > maxStackGap) continue;
                float centerDist = Math.abs(small.centerY() - base.centerY());
                if (centerDist >= minStackOffset && centerDist <= maxStackCenter) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 强数学结构、微积分与集合逻辑 Unicode 符号：无需额外操作数即可作为显式公式证据。
     */
    private static boolean isStrongUnicodeMathSymbol(char c) {
        return c == '\u221a' // √
                || c == '\u2211' // ∑
                || c == '\u222b' // ∫
                || c == '\u221e' // ∞
                || c == '\u2202' // ∂
                || c == '\u2229' // ∩
                || c == '\u222a' // ∪
                || c == '\u2205' // ∅
                || c == '\u2208' // ∈
                || c == '\u2209' // ∉
                || c == '\u2282' // ⊂
                || c == '\u2286' // ⊆
                || c == '\u2283' // ⊃
                || c == '\u2287' // ⊇
                || c == '\u2200' // ∀
                || c == '\u2203' // ∃
                || c == '\u21d2' // ⇒
                || c == '\u21d4' // ⇔
                || c == '\u2207'; // ∇
    }

    /**
     * 二元或常见于中文正文的 Unicode 数学连接符：需与字母数字操作数共存才认定为公式证据。
     */
    private static boolean isOperandUnicodeMathOperator(char c) {
        return c == '\u00d7' // ×
                || c == '\u00f7' // ÷
                || c == '\u2264' // ≤
                || c == '\u2265' // ≥
                || c == '\u2260' // ≠
                || c == '\u00b1' // ±
                || c == '\u2192' // →
                || c == '\u2248' // ≈
                || c == '\u00b0'; // ° (e.g. U°(P) 去心邻域)
    }

    /**
     * 统一判定受支持的 Unicode 数学符号，供 classify 与 hasMathTextEvidence 共享。
     */
    static boolean isUnicodeMathSymbol(char c) {
        return isStrongUnicodeMathSymbol(c) || isOperandUnicodeMathOperator(c);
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
        if (isUnicodeMathSymbol(ch)) return 2;
        return "+-*/=^_{}()[]|<>.,;:!?'\\\"%&$#~".indexOf(ch) >= 0 ? 2 : 3;
    }

    private static boolean onlyWhitespace(String text, int from, int toExclusive) {
        for (int i = from; i < toExclusive; i++) {
            char c = text.charAt(i);
            // 拒绝跨越显式换行符进行公式段合并
            if (c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'
                    || !Character.isWhitespace(c)) {
                return false;
            }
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
        // 限制负水平间距下界（仅允许手写倾斜造成的轻微重叠）与水平间隔上界
        if (gap < -lineH * MERGE_MAX_OVERLAP_FACTOR || gap > lineH * MERGE_GAP_FACTOR) {
            return false;
        }
        // 校验垂直对齐：两段须在垂直方向重叠或处于同行阈值内，阻止跨行折返与纵向分离片段误合并
        float verticalGap = Math.max(nextBox.top - prevBox.bottom, prevBox.top - nextBox.bottom);
        float centerDy = Math.abs(nextBox.centerY() - prevBox.centerY());
        return verticalGap <= lineH * MERGE_MAX_VERTICAL_GAP_FACTOR
                && centerDy <= lineH * MERGE_MAX_CENTER_DY_FACTOR;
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
