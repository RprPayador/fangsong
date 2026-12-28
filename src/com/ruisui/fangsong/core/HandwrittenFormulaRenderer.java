package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java hand-authored formula renderer.
 *
 * The HME bitmap tracer stays as the fallback for unsupported LaTeX; this
 * renderer handles the common formula grammar with {@link HandwrittenMathGlyphs}
 * centre lines and emits {@link StrokeSpec} objects through
 * {@link HandStrokeBuilder}, so every logical pen stroke stays one continuous
 * InkPen2 stroke with a smooth pressure envelope.
 *
 * Layout model: coordinates are in em units with y pointing down and the row
 * baseline at y = 0. A layout keeps its ink bounds and advance width; the
 * finished layout is uniformly scaled into the existing {@link FormulaPlacement}
 * target (and kept strictly inside the explicit selection bound when present).
 */
public final class HandwrittenFormulaRenderer {
    public static final int MAX_LATEX_LENGTH = 512;
    public static final int MAX_STROKES = 400;
    public static final int MAX_POINTS = 30000;
    public static final float SCRIPT_SCALE = 0.62f;
    public static final float FRACTION_SCALE = 0.82f;
    public static final float SQRT_SCALE = 0.94f;
    /** Consistent horizontal side bearings measured from each glyph's ink. */
    public static final float GLYPH_LEFT_BEARING = 0.04f;
    public static final float GLYPH_RIGHT_BEARING = 0.06f;
    /** Narrow glyphs (1, i, punctuation) keep at least this advance. */
    public static final float MIN_GLYPH_ADVANCE = 0.16f;
    /** Readable breathing room on each side of a binary/relational operator. */
    public static final float OPERATOR_SPACING = 0.08f;
    /** Thin space after an operator word when the source has whitespace. */
    public static final float WORD_SPACING = 0.08f;

    private HandwrittenFormulaRenderer() {}

    /** Immutable layout of hand-authored centre lines in em units. */
    public static final class Layout {
        public final float advance;
        public final List<List<Geom.Point>> strokes;
        public final float minX, minY, maxX, maxY;
        public final boolean limits;

        Layout(float advance, List<List<Geom.Point>> strokes, boolean limits) {
            this.advance = advance;
            this.limits = limits;
            ArrayList<List<Geom.Point>> copy = new ArrayList<List<Geom.Point>>(strokes.size());
            float lx = Float.MAX_VALUE, rx = -Float.MAX_VALUE;
            float ty = Float.MAX_VALUE, by = -Float.MAX_VALUE;
            for (List<Geom.Point> s : strokes) {
                if (s == null || s.size() < 2) continue;
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(s.size());
                for (Geom.Point p : s) {
                    if (p == null || !Geom.validPoint(p)) continue;
                    pts.add(new Geom.Point(p.x, p.y));
                    if (p.x < lx) lx = p.x;
                    if (p.x > rx) rx = p.x;
                    if (p.y < ty) ty = p.y;
                    if (p.y > by) by = p.y;
                }
                if (pts.size() >= 2) copy.add(pts);
            }
            this.strokes = copy;
            if (lx == Float.MAX_VALUE) {
                this.minX = 0f; this.maxX = 0f; this.minY = 0f; this.maxY = 0f;
            } else {
                this.minX = lx; this.maxX = rx; this.minY = ty; this.maxY = by;
            }
        }

        public float inkWidth() { return maxX - minX; }
        public float inkHeight() { return maxY - minY; }
        public int strokeCount() { return strokes.size(); }
    }

    /** Render result; {@code specs} is null when the input must fall back to HME. */
    public static final class Result {
        public final List<StrokeSpec> specs;
        public final String category;

        Result(List<StrokeSpec> specs, String category) {
            this.specs = specs;
            this.category = category == null ? "error" : category;
        }

        public boolean ok() { return specs != null && !specs.isEmpty(); }

        public int strokeCount() { return specs == null ? 0 : specs.size(); }

        public int pointCount() {
            int n = 0;
            if (specs != null) for (StrokeSpec s : specs) n += s.xs.length;
            return n;
        }
    }

    private static final class ParseError extends Exception {
        final String category;

        ParseError(String category) {
            super(category);
            this.category = category;
        }
    }

    private static final class Delimiter {
        final float width;
        final List<List<Geom.Point>> strokes;

        Delimiter(float width, List<List<Geom.Point>> strokes) {
            this.width = width;
            this.strokes = strokes;
        }
    }

    /** Parse LaTeX into a hand-authored layout, or null when unsupported. */
    public static Layout layout(String latex) {
        return layout(latex, HandStyle.REGULAR);
    }

    public static Layout layout(String latex, HandStyle handStyle) {
        try {
            return parse(latex, handStyle == null ? HandStyle.REGULAR : handStyle);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Layout parse(String latex, HandStyle handStyle) throws ParseError {
        if (latex == null) throw new ParseError("empty");
        String src = latex.trim();
        if (src.isEmpty()) throw new ParseError("empty");
        if (src.length() > MAX_LATEX_LENGTH) throw new ParseError("too-long");
        Parser parser = new Parser(src, handStyle);
        Layout out = parser.parseRoot();
        int strokes = 0;
        int points = 0;
        for (List<Geom.Point> s : out.strokes) {
            strokes++;
            points += s.size();
        }
        if (strokes > MAX_STROKES) throw new ParseError("too-many-strokes");
        if (points > MAX_POINTS) throw new ParseError("too-many-points");
        if (strokes == 0) throw new ParseError("empty");
        return out;
    }

    /**
     * Render LaTeX into continuous hand-authored strokes placed into the same
     * aspect-preserving target used by the HME fallback. When {@code bound} is
     * valid the output stays strictly inside it.
     */
    public static Result render(String latex, Geom.Box box, Geom.Box bound, int color,
            float penSize, InkStyle inkStyle, HandStyle handStyle) {
        try {
            if (box == null || !Geom.validBox(box) || box.width() <= 0f || box.height() <= 0f) {
                return new Result(null, "invalid-box");
            }
            HandStyle style = handStyle == null ? HandStyle.REGULAR : handStyle;
            Layout layout = parse(latex, style);
            float lw = layout.inkWidth();
            float lh = layout.inkHeight();
            if (!Geom.finite(lw) || !Geom.finite(lh) || lw <= 0f || lh <= 0f) {
                return new Result(null, "empty");
            }
            boolean hasBound = bound != null && Geom.validBox(bound)
                    && bound.width() > 0f && bound.height() > 0f;
            Geom.Box innerBound = bound;
            if (hasBound) {
                float inset = Math.min(1f, 0.01f * Math.min(bound.width(), bound.height()));
                if (inset >= 0.05f) {
                    Geom.Box inner = new Geom.Box(bound.left + inset, bound.top + inset,
                            bound.right - inset, bound.bottom - inset);
                    if (Geom.validBox(inner) && inner.width() > 0f && inner.height() > 0f) {
                        innerBound = inner;
                    }
                }
            }
            Geom.Box target = hasBound
                    ? FormulaPlacement.fitWithin(lw, lh, box, innerBound,
                            FormulaPlacement.maxWidthFor(box), FormulaPlacement.MAX_HEIGHT)
                    : FormulaPlacement.fit(lw, lh, box,
                            FormulaPlacement.maxWidthFor(box), FormulaPlacement.MAX_HEIGHT);
            if (target == null || !Geom.validBox(target)
                    || target.width() <= 0f || target.height() <= 0f) {
                return new Result(null, "unsafe-placement");
            }
            if (hasBound && (target.left < bound.left || target.right > bound.right
                    || target.top < bound.top || target.bottom > bound.bottom)) {
                return new Result(null, "out-of-bounds");
            }
            float scale = Math.min(target.width() / lw, target.height() / lh);
            if (!Geom.finite(scale) || scale <= 0f) {
                return new Result(null, "unsafe-placement");
            }
            float ox = target.left + (target.width() - lw * scale) / 2f - layout.minX * scale;
            float oy = target.top + (target.height() - lh * scale) / 2f - layout.minY * scale;
            float effPen = (Geom.finite(penSize) && penSize > 0f)
                    ? penSize : HandStrokeBuilder.basePenSize(target);
            ArrayList<StrokeSpec> specs = new ArrayList<StrokeSpec>(layout.strokes.size());
            for (List<Geom.Point> stroke : layout.strokes) {
                ArrayList<Geom.Point> placed = new ArrayList<Geom.Point>(stroke.size());
                for (Geom.Point p : stroke) {
                    float x = p.x * scale + ox;
                    float y = p.y * scale + oy;
                    if (x < target.left) x = target.left;
                    if (x > target.right) x = target.right;
                    if (y < target.top) y = target.top;
                    if (y > target.bottom) y = target.bottom;
                    placed.add(new Geom.Point(x, y));
                }
                StrokeSpec spec = HandStrokeBuilder.build(placed, target, color,
                        style, effPen);
                if (spec == null) return new Result(null, "stroke-build-failed");
                specs.add(spec);
            }
            if (specs.isEmpty()) return new Result(null, "empty");
            ArrayList<StrokeSpec> clamped = clampToBox(specs, target, color);
            if (clamped == null || clamped.isEmpty()) return new Result(null, "out-of-bounds");
            return new Result(clamped, "ok");
        } catch (ParseError e) {
            return new Result(null, e.category);
        } catch (Throwable t) {
            return new Result(null, "error");
        }
    }

    /**
     * Final safety clamp: Catmull-Rom smoothing can overshoot a control point
     * by a fraction of a pixel near the box edge. Keeping every output point
     * strictly inside the target (which is already inside the selection bound)
     * guarantees no clipping/out-of-bounds ink.
     */
    private static ArrayList<StrokeSpec> clampToBox(List<StrokeSpec> specs, Geom.Box box,
            int color) {
        if (specs == null || box == null || !Geom.validBox(box)) return null;
        float epsX = Math.min(0.001f, box.width() * 0.001f);
        float epsY = Math.min(0.001f, box.height() * 0.001f);
        float left = box.left + epsX;
        float right = box.right - epsX;
        float top = box.top + epsY;
        float bottom = box.bottom - epsY;
        if (!(right > left) || !(bottom > top)) return null;
        ArrayList<StrokeSpec> out = new ArrayList<StrokeSpec>(specs.size());
        for (StrokeSpec spec : specs) {
            int n = spec.xs.length;
            float[] xs = spec.xs.clone();
            float[] ys = spec.ys.clone();
            for (int i = 0; i < n; i++) {
                if (xs[i] < left) xs[i] = left;
                if (xs[i] > right) xs[i] = right;
                if (ys[i] < top) ys[i] = top;
                if (ys[i] > bottom) ys[i] = bottom;
            }
            try {
                out.add(new StrokeSpec(spec.penName, spec.color, spec.penSize,
                        xs, ys, spec.pressures.clone(), spec.timestamps.clone()));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        return out;
    }

    // ---------- layout helpers ----------

    private static Layout emptyLayout() {
        return new Layout(0f, new ArrayList<List<Geom.Point>>(), false);
    }

    private static Layout build(float advance, List<List<Geom.Point>> strokes) {
        return new Layout(advance, strokes, false);
    }

    /** Adds left/right padding around an operator without scaling its ink. */
    private static Layout padHorizontal(Layout l, float pad) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(l.strokes.size());
        for (List<Geom.Point> s : l.strokes) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(s.size());
            for (Geom.Point p : s) pts.add(new Geom.Point(p.x + pad, p.y));
            out.add(pts);
        }
        return new Layout(l.advance + 2f * pad, out, l.limits);
    }

    private static boolean isOperatorToken(String token) {
        if (token == null) return false;
        return "+".equals(token) || "-".equals(token) || "=".equals(token)
                || "<".equals(token) || ">".equals(token)
                || "\\le".equals(token) || "\\leq".equals(token)
                || "\\ge".equals(token) || "\\geq".equals(token)
                || "\\ne".equals(token) || "\\neq".equals(token)
                || "\\approx".equals(token) || "\\to".equals(token)
                || "\\rightarrow".equals(token) || "\\times".equals(token)
                || "\\div".equals(token) || "\\pm".equals(token)
                || "\\mp".equals(token)
                || "\u2264".equals(token) || "\u2265".equals(token)
                || "\u2260".equals(token) || "\u2248".equals(token)
                || "\u2192".equals(token) || "\u00d7".equals(token)
                || "\u00f7".equals(token) || "\u00b1".equals(token)
                || "\u2213".equals(token);
    }

    private static boolean isWordToken(String token) {
        if (token == null) return false;
        return "\\sin".equals(token) || "\\cos".equals(token)
                || "\\tan".equals(token) || "\\log".equals(token)
                || "\\ln".equals(token) || "\\exp".equals(token)
                || "\\lim".equals(token);
    }

    /** Adds a trailing thin space without moving or scaling the glyph ink. */
    private static Layout addTrailingSpace(Layout l, float gap) {
        return new Layout(l.advance + gap, l.strokes, l.limits);
    }

    private static Layout translate(Layout l, float dx, float dy) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(l.strokes.size());
        for (List<Geom.Point> s : l.strokes) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(s.size());
            for (Geom.Point p : s) pts.add(new Geom.Point(p.x + dx, p.y + dy));
            out.add(pts);
        }
        return new Layout(l.advance, out, l.limits);
    }

    private static Layout scale(Layout l, float s) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(l.strokes.size());
        for (List<Geom.Point> stroke : l.strokes) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(stroke.size());
            for (Geom.Point p : stroke) pts.add(new Geom.Point(p.x * s, p.y * s));
            out.add(pts);
        }
        return new Layout(l.advance * s, out, l.limits);
    }

    private static Layout concat(Layout a, Layout b) {
        if (a.strokes.isEmpty() && a.advance <= 0f) {
            return new Layout(b.advance, new ArrayList<List<Geom.Point>>(b.strokes), b.limits);
        }
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(
                a.strokes.size() + b.strokes.size());
        for (List<Geom.Point> s : a.strokes) out.add(new ArrayList<Geom.Point>(s));
        for (List<Geom.Point> s : b.strokes) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(s.size());
            for (Geom.Point p : s) pts.add(new Geom.Point(p.x + a.advance, p.y));
            out.add(pts);
        }
        return new Layout(a.advance + b.advance, out, false);
    }

    // ---------- parser ----------

    private static final class Parser {
        private final String src;
        private final HandStyle style;
        private int pos = 0;
        private int glyphIndex = 0;

        Parser(String src, HandStyle style) {
            this.src = src;
            this.style = style;
        }

        Layout parseRoot() throws ParseError {
            skipSpaces();
            if (pos >= src.length()) throw new ParseError("empty");
            Layout out = parseSequence(false, false);
            skipSpaces();
            if (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == '}') throw new ParseError("malformed");
                throw new ParseError("malformed");
            }
            if (out.strokes.isEmpty()) throw new ParseError("empty");
            return out;
        }

        private void skipSpaces() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
        }

        private boolean hasFollowingToken() {
            int p = pos;
            while (p < src.length() && Character.isWhitespace(src.charAt(p))) p++;
            if (p >= src.length()) return false;
            char c = src.charAt(p);
            if (c == '}') return false;
            return !(c == '\\' && rightCommandAt(p));
        }

        private static boolean isLetter(char c) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
        }

        private boolean rightCommandAt(int p) {
            if (p + 6 > src.length()) return false;
            if (!src.startsWith("\\right", p)) return false;
            return p + 6 == src.length() || !isLetter(src.charAt(p + 6));
        }

        private Layout parseSequence(boolean stopBrace, boolean stopRight) throws ParseError {
            Layout acc = emptyLayout();
            while (true) {
                skipSpaces();
                if (pos >= src.length()) {
                    if (stopBrace) throw new ParseError("malformed");
                    if (stopRight) throw new ParseError("malformed");
                    break;
                }
                char c = src.charAt(pos);
                if (c == '}') {
                    if (stopBrace) {
                        pos++;
                        break;
                    }
                    throw new ParseError("malformed");
                }
                if (c == '\\' && rightCommandAt(pos)) {
                    if (stopRight) break;
                    throw new ParseError("malformed");
                }
                int atomStart = pos;
                Layout atom = parseAtom();
                String token = src.substring(atomStart, pos).trim();
                boolean wordSpace = isWordToken(token) && pos < src.length()
                        && Character.isWhitespace(src.charAt(pos));
                atom = parseScripts(atom);
                if (isOperatorToken(token)) atom = padHorizontal(atom, OPERATOR_SPACING);
                if (wordSpace && hasFollowingToken()) {
                    atom = addTrailingSpace(atom, WORD_SPACING);
                }
                acc = concat(acc, atom);
            }
            return acc;
        }

        private Layout parseAtom() throws ParseError {
            skipSpaces();
            if (pos >= src.length()) throw new ParseError("malformed");
            char c = src.charAt(pos);
            if (c == '{') {
                pos++;
                return parseSequence(true, false);
            }
            if (c == '}' || c == '^' || c == '_') throw new ParseError("malformed");
            if (c == '\\') return parseCommand();
            if (c >= '0' && c <= '9') {
                pos++;
                return glyphLayout(String.valueOf(c));
            }
            if (isLetter(c)) {
                pos++;
                return glyphLayout(String.valueOf(c));
            }
            if (HandwrittenMathGlyphs.has(c)) {
                pos++;
                return glyphLayout(String.valueOf(c));
            }
            throw new ParseError("unsupported-char");
        }

        private Layout parseCommand() throws ParseError {
            pos++; // consume backslash
            if (pos >= src.length()) throw new ParseError("malformed");
            String name;
            char c = src.charAt(pos);
            if (isLetter(c)) {
                int start = pos;
                while (pos < src.length() && isLetter(src.charAt(pos))) pos++;
                name = src.substring(start, pos);
            } else {
                name = String.valueOf(c);
                pos++;
            }
            if ("frac".equals(name)) {
                Layout num = parseRequiredArg();
                Layout den = parseRequiredArg();
                return buildFraction(num, den);
            }
            if ("sqrt".equals(name)) {
                Layout inner = parseRequiredArg();
                return buildSqrt(inner);
            }
            if ("left".equals(name)) return parseFence();
            if ("right".equals(name)) throw new ParseError("malformed");
            if ("begin".equals(name) || "end".equals(name)) {
                throw new ParseError("unsupported-environment");
            }
            if ("sin".equals(name) || "cos".equals(name) || "tan".equals(name)
                    || "log".equals(name) || "ln".equals(name) || "exp".equals(name)) {
                return wordLayout(name, false);
            }
            if ("lim".equals(name)) return wordLayout("lim", true);
            String key = "\\" + name;
            if (HandwrittenMathGlyphs.has(key)) {
                Layout g = glyphLayout(key);
                if ("sum".equals(name)) {
                    return new Layout(g.advance, g.strokes, true);
                }
                return g;
            }
            throw new ParseError("unsupported-command");
        }

        private Layout parseRequiredArg() throws ParseError {
            skipSpaces();
            if (pos >= src.length()) throw new ParseError("malformed");
            if (src.charAt(pos) == '{') {
                pos++;
                return parseSequence(true, false);
            }
            char c = src.charAt(pos);
            if (c == '}' || c == '^' || c == '_' || c == '\\'
                    && rightCommandAt(pos)) {
                throw new ParseError("malformed");
            }
            return parseAtom();
        }

        private Layout parseScripts(Layout base) throws ParseError {
            Layout sup = null;
            Layout sub = null;
            while (true) {
                skipSpaces();
                if (pos >= src.length()) break;
                char c = src.charAt(pos);
                if (c != '^' && c != '_') break;
                pos++;
                Layout arg = parseScriptArg();
                if (c == '^') {
                    if (sup != null) throw new ParseError("malformed");
                    sup = arg;
                } else {
                    if (sub != null) throw new ParseError("malformed");
                    sub = arg;
                }
            }
            if (sup == null && sub == null) return base;
            return buildScripts(base, sup, sub);
        }

        private Layout parseScriptArg() throws ParseError {
            skipSpaces();
            if (pos >= src.length()) throw new ParseError("malformed");
            char c = src.charAt(pos);
            if (c == '{') {
                pos++;
                return parseSequence(true, false);
            }
            if (c == '}' || c == '^' || c == '_') throw new ParseError("malformed");
            return parseAtom();
        }

        private String parseDelimiter() throws ParseError {
            skipSpaces();
            if (pos >= src.length()) throw new ParseError("malformed");
            char c = src.charAt(pos);
            if (c == '\\') {
                pos++;
                if (pos >= src.length()) throw new ParseError("malformed");
                char n = src.charAt(pos);
                if (isLetter(n)) {
                    int start = pos;
                    while (pos < src.length() && isLetter(src.charAt(pos))) pos++;
                    String name = src.substring(start, pos);
                    if ("lvert".equals(name) || "rvert".equals(name)
                            || "vert".equals(name)) {
                        return "|";
                    }
                    if ("lbrace".equals(name)) return "{";
                    if ("rbrace".equals(name)) return "}";
                    throw new ParseError("unsupported-delimiter");
                }
                pos++;
                if (n == '{' || n == '}' || n == '|') return String.valueOf(n);
                throw new ParseError("unsupported-delimiter");
            }
            pos++;
            if (c == '(' || c == ')' || c == '[' || c == ']'
                    || c == '|' || c == '.') {
                return String.valueOf(c);
            }
            throw new ParseError("unsupported-delimiter");
        }

        private Layout parseFence() throws ParseError {
            String left = parseDelimiter();
            Layout inner = parseSequence(false, true);
            skipSpaces();
            if (pos >= src.length() || !rightCommandAt(pos)) {
                throw new ParseError("malformed");
            }
            pos += 6; // consume "\right"
            String right = parseDelimiter();
            return buildFence(left, inner, right);
        }

        private Layout wordLayout(String word, boolean limits) throws ParseError {
            Layout acc = emptyLayout();
            for (int i = 0; i < word.length(); i++) {
                Layout g = glyphLayout(String.valueOf(word.charAt(i)));
                acc = concat(acc, g);
            }
            if (limits) return new Layout(acc.advance, acc.strokes, true);
            return acc;
        }

        private Layout glyphLayout(String key) throws ParseError {
            HandwrittenMathGlyphs.Glyph g = HandwrittenMathGlyphs.glyph(key);
            if (g == null) throw new ParseError("unsupported-command");
            int idx = glyphIndex++;
            float skew = style.skew;
            float angle = (float) Math.toRadians(style.rotation(idx % 5) * 0.6f);
            float cs = (float) Math.cos(angle);
            float sn = (float) Math.sin(angle);
            List<List<Geom.Point>> raw = g.strokes();
            ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(raw.size());
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            for (List<Geom.Point> stroke : raw) {
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(stroke.size());
                for (Geom.Point p : stroke) {
                    float x = p.x + skew * (500f - p.y);
                    float y = p.y;
                    float dx = x - 500f;
                    float dy = y - 500f;
                    float rx = 500f + dx * cs - dy * sn;
                    float ry = 500f + dx * sn + dy * cs;
                    float emX = rx / HandwrittenMathGlyphs.EM;
                    float emY = (ry - HandwrittenMathGlyphs.BASELINE) / HandwrittenMathGlyphs.EM;
                    pts.add(new Geom.Point(emX, emY));
                    if (emX < minX) minX = emX;
                    if (emX > maxX) maxX = emX;
                }
                if (pts.size() >= 2) out.add(pts);
            }
            if (out.isEmpty() || minX == Float.MAX_VALUE) {
                throw new ParseError("unsupported-command");
            }
            // Tighten horizontal metrics from the actual ink extent, never by
            // squeezing the glyph shape: place ink at the left bearing and
            // give narrow glyphs (1, i, punctuation) a small sensible minimum.
            float inkWidth = maxX - minX;
            float advance = Math.max(MIN_GLYPH_ADVANCE,
                    inkWidth + GLYPH_LEFT_BEARING + GLYPH_RIGHT_BEARING);
            float shift = GLYPH_LEFT_BEARING - minX;
            for (List<Geom.Point> stroke : out) {
                for (int i = 0; i < stroke.size(); i++) {
                    Geom.Point p = stroke.get(i);
                    stroke.set(i, new Geom.Point(p.x + shift, p.y));
                }
            }
            return build(advance, out);
        }

        private Layout buildScripts(Layout base, Layout sup, Layout sub) {
            Layout sSup = sup == null ? null : scale(sup, SCRIPT_SCALE);
            Layout sSub = sub == null ? null : scale(sub, SCRIPT_SCALE);
            if (base.limits) {
                float width = base.advance;
                if (sSup != null) width = Math.max(width, sSup.advance);
                if (sSub != null) width = Math.max(width, sSub.advance);
                float gap = 0.10f;
                ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
                Layout bt = translate(base, (width - base.advance) / 2f, 0f);
                strokes.addAll(bt.strokes);
                if (sSup != null) {
                    float y = base.minY - gap - sSup.maxY;
                    Layout st = translate(sSup, (width - sSup.advance) / 2f, y);
                    strokes.addAll(st.strokes);
                }
                if (sSub != null) {
                    float y = base.maxY + gap - sSub.minY;
                    Layout st = translate(sSub, (width - sSub.advance) / 2f, y);
                    strokes.addAll(st.strokes);
                }
                return new Layout(width, strokes, false);
            }
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            strokes.addAll(base.strokes);
            float scriptX = base.advance + 0.02f;
            float extraW = 0f;
            if (sSup != null) {
                Layout st = translate(sSup, scriptX, -0.42f);
                strokes.addAll(st.strokes);
                extraW = Math.max(extraW, sSup.advance);
            }
            if (sSub != null) {
                Layout st = translate(sSub, scriptX, 0.25f);
                strokes.addAll(st.strokes);
                extraW = Math.max(extraW, sSub.advance);
            }
            return new Layout(scriptX + extraW, strokes, false);
        }

        private Layout buildFraction(Layout num, Layout den) {
            float barY = -0.20f;
            float gap = 0.10f;
            float side = 0.12f;
            Layout n = scale(num, FRACTION_SCALE);
            Layout d = scale(den, FRACTION_SCALE);
            float contentW = Math.max(n.advance, d.advance);
            float width = contentW + 2f * side;
            float numX = side + (contentW - n.advance) / 2f;
            float numY = barY - gap - n.maxY;
            float denX = side + (contentW - d.advance) / 2f;
            float denY = barY + gap - d.minY;
            Layout nt = translate(n, numX, numY);
            Layout dt = translate(d, denX, denY);
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            strokes.addAll(nt.strokes);
            strokes.addAll(dt.strokes);
            float barLeft = Math.min(0.04f, width * 0.1f);
            float barRight = width - barLeft;
            ArrayList<Geom.Point> bar = new ArrayList<Geom.Point>(3);
            bar.add(new Geom.Point(barLeft, barY + 0.006f));
            bar.add(new Geom.Point((barLeft + barRight) / 2f, barY));
            bar.add(new Geom.Point(barRight, barY - 0.006f));
            strokes.add(bar);
            return new Layout(width, strokes, false);
        }

        private Layout buildSqrt(Layout inner) {
            Layout in = scale(inner, SQRT_SCALE);
            float radicalW = 0.42f;
            float topY = in.minY - 0.12f;
            if (topY > -0.52f) topY = -0.52f;
            Layout it = translate(in, radicalW, 0f);
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            float overRight = radicalW + in.advance + 0.05f;
            ArrayList<Geom.Point> radical = new ArrayList<Geom.Point>(18);
            List<List<Geom.Point>> fontRad = HandwrittenMathGlyphs.strokes("\\sqrt");
            if (fontRad != null && !fontRad.isEmpty() && fontRad.get(0).size() >= 4) {
                // Use the Kalam radical tick centre line (reversed to natural
                // left-hook -> low point -> top-right order) and continue the
                // same stroke into the dynamic overbar over the radicand.
                List<Geom.Point> src = fontRad.get(0);
                float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
                float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                for (Geom.Point p : src) {
                    if (p.x < minX) minX = p.x;
                    if (p.x > maxX) maxX = p.x;
                    if (p.y < minY) minY = p.y;
                    if (p.y > maxY) maxY = p.y;
                }
                float tickW = 0.30f;
                float lowY = 0.045f;
                float spanX = Math.max(1f, maxX - minX);
                float spanY = Math.max(1f, maxY - minY);
                for (int k = src.size() - 1; k >= 0; k--) {
                    Geom.Point p = src.get(k);
                    float nx = (p.x - minX) / spanX * tickW;
                    float ny = topY + (p.y - minY) / spanY * (lowY - topY);
                    radical.add(new Geom.Point(nx, ny));
                }
                float topX = tickW;
                radical.add(new Geom.Point(topX + (overRight - topX) * 0.35f, topY + 0.006f));
                radical.add(new Geom.Point(topX + (overRight - topX) * 0.70f, topY + 0.011f));
                radical.add(new Geom.Point(overRight, topY + 0.014f));
            } else {
                radical.add(new Geom.Point(0.00f, -0.06f));
                radical.add(new Geom.Point(0.04f, -0.02f));
                radical.add(new Geom.Point(0.09f, 0.045f));
                radical.add(new Geom.Point(0.14f, -0.06f));
                radical.add(new Geom.Point(0.22f, topY + 0.025f));
                radical.add(new Geom.Point(0.28f, topY));
                radical.add(new Geom.Point(0.28f + (overRight - 0.28f) * 0.35f, topY + 0.006f));
                radical.add(new Geom.Point(0.28f + (overRight - 0.28f) * 0.70f, topY + 0.011f));
                radical.add(new Geom.Point(overRight, topY + 0.014f));
            }
            strokes.add(radical);
            strokes.addAll(it.strokes);
            return new Layout(radicalW + in.advance + 0.08f, strokes, false);
        }

        private Layout buildFence(String left, Layout inner, String right) throws ParseError {
            float top = Math.min(inner.minY, -0.30f) - 0.08f;
            float bottom = Math.max(inner.maxY, 0.08f) + 0.08f;
            Delimiter ld = delimiter(left, top, bottom);
            Delimiter rd = delimiter(right, top, bottom);
            float gap = 0.04f;
            float innerX = ld.width + gap;
            float rightX = innerX + inner.advance + gap;
            float width = rightX + rd.width;
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            for (List<Geom.Point> s : ld.strokes) strokes.add(new ArrayList<Geom.Point>(s));
            Layout it = translate(inner, innerX, 0f);
            strokes.addAll(it.strokes);
            for (List<Geom.Point> s : rd.strokes) {
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(s.size());
                for (Geom.Point p : s) pts.add(new Geom.Point(p.x + rightX, p.y));
                strokes.add(pts);
            }
            return new Layout(width, strokes, false);
        }

        private Delimiter delimiter(String d, float top, float bottom) throws ParseError {
            if (".".equals(d)) {
                return new Delimiter(0.02f, new ArrayList<List<Geom.Point>>());
            }
            float h = bottom - top;
            float mid = (top + bottom) / 2f;
            ArrayList<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
            if ("(".equals(d) || ")".equals(d)) {
                float w = 0.30f;
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(9);
                pts.add(new Geom.Point(w, top));
                pts.add(new Geom.Point(0.72f * w, top + 0.08f * h));
                pts.add(new Geom.Point(0.42f * w, top + 0.22f * h));
                pts.add(new Geom.Point(0.20f * w, top + 0.36f * h));
                pts.add(new Geom.Point(0.12f * w, mid));
                pts.add(new Geom.Point(0.20f * w, bottom - 0.36f * h));
                pts.add(new Geom.Point(0.42f * w, bottom - 0.22f * h));
                pts.add(new Geom.Point(0.72f * w, bottom - 0.08f * h));
                pts.add(new Geom.Point(w, bottom));
                if (")".equals(d)) pts = mirrorX(pts, w);
                strokes.add(pts);
                return new Delimiter(w, strokes);
            }
            if ("[".equals(d) || "]".equals(d)) {
                float w = 0.26f;
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(8);
                pts.add(new Geom.Point(w, top));
                pts.add(new Geom.Point(0.62f * w, top + 0.005f * h));
                pts.add(new Geom.Point(0.28f * w, top + 0.02f * h));
                pts.add(new Geom.Point(0.20f * w, top + 0.14f * h));
                pts.add(new Geom.Point(0.18f * w, mid));
                pts.add(new Geom.Point(0.20f * w, bottom - 0.14f * h));
                pts.add(new Geom.Point(0.28f * w, bottom - 0.02f * h));
                pts.add(new Geom.Point(0.64f * w, bottom));
                if ("]".equals(d)) pts = mirrorX(pts, w);
                strokes.add(pts);
                return new Delimiter(w, strokes);
            }
            if ("|".equals(d)) {
                float w = 0.18f;
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(5);
                pts.add(new Geom.Point(0.56f * w, top));
                pts.add(new Geom.Point(0.50f * w, top + 0.25f * h));
                pts.add(new Geom.Point(0.46f * w, mid));
                pts.add(new Geom.Point(0.50f * w, bottom - 0.25f * h));
                pts.add(new Geom.Point(0.56f * w, bottom));
                strokes.add(pts);
                return new Delimiter(w, strokes);
            }
            if ("{".equals(d) || "}".equals(d)) {
                float w = 0.30f;
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(15);
                pts.add(new Geom.Point(w, top));
                pts.add(new Geom.Point(0.72f * w, top + 0.015f * h));
                pts.add(new Geom.Point(0.48f * w, top + 0.06f * h));
                pts.add(new Geom.Point(0.38f * w, top + 0.16f * h));
                pts.add(new Geom.Point(0.36f * w, mid - 0.16f * h));
                pts.add(new Geom.Point(0.28f * w, mid - 0.08f * h));
                pts.add(new Geom.Point(0.12f * w, mid - 0.02f * h));
                pts.add(new Geom.Point(0.08f * w, mid));
                pts.add(new Geom.Point(0.12f * w, mid + 0.02f * h));
                pts.add(new Geom.Point(0.28f * w, mid + 0.08f * h));
                pts.add(new Geom.Point(0.36f * w, mid + 0.16f * h));
                pts.add(new Geom.Point(0.38f * w, bottom - 0.16f * h));
                pts.add(new Geom.Point(0.48f * w, bottom - 0.06f * h));
                pts.add(new Geom.Point(0.72f * w, bottom - 0.015f * h));
                pts.add(new Geom.Point(w, bottom));
                if ("}".equals(d)) pts = mirrorX(pts, w);
                strokes.add(pts);
                return new Delimiter(w, strokes);
            }
            throw new ParseError("unsupported-delimiter");
        }

        private static ArrayList<Geom.Point> mirrorX(ArrayList<Geom.Point> pts, float w) {
            ArrayList<Geom.Point> out = new ArrayList<Geom.Point>(pts.size());
            for (Geom.Point p : pts) out.add(new Geom.Point(w - p.x, p.y));
            return out;
        }
    }
}
