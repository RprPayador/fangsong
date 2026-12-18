package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Conservative conversion pipeline:
 * new strokes -> spatial line -> marker filter -> recognizer (candidate zero)
 * -> pure-CJK full-line conversion, or (opt-in) provable mixed CJK runs, or
 * (opt-in) gated formula conversion. Anything uncertain leaves the original
 * ink untouched; every replacement is append-first with rollback.
 */
public final class Converter<T> {
    public interface StrokeAdapter<T> {
        List<Geom.Point> points(T stroke);
        int color(T stroke);
        default float penSize(T stroke) { return -1f; }
        default String penName(T stroke) { return null; }
    }

    public interface GlyphFactory<T> {
        boolean hasGlyph(char ch);
        List<StrokeSpec> render(char ch, Geom.Box cell, int color) throws Exception;
        default List<StrokeSpec> render(char ch, Geom.Box cell, int color, float penSize) throws Exception {
            return render(ch, cell, color);
        }
        T create(StrokeSpec spec) throws Exception;
    }

    public interface Recognizer<T> {
        Recognition recognize(List<T> strokes) throws Exception;
    }

    /** Optional formula path; must return null when it cannot build safely. */
    public interface FormulaFactory<T> {
        String recognizeLatex(List<T> strokes) throws Exception;
        List<T> buildObjects(String latex, Geom.Box box, int color) throws Exception;
    }

    /** Optional structured diagnostics; implementations must not log ink text. */
    public interface Diagnostics {
        void onFormulaFailure(String stage, Throwable cause);
    }

    public static final class Recognition {
        public String text = "";
        public String[] candidates = new String[0];
        public int[] start;
        public int[] end;
    }

    public static final class Outcome {
        public final boolean converted;
        public final boolean failed;
        public final boolean rollbackIncomplete;
        public final String text;
        public final String error;
        public final int removed;
        public final int added;
        public final long elapsedMs;

        private Outcome(boolean converted, boolean failed, boolean rollbackIncomplete,
                String text, String error, int removed, int added, long elapsedMs) {
            this.converted = converted;
            this.failed = failed;
            this.rollbackIncomplete = rollbackIncomplete;
            this.text = text;
            this.error = error;
            this.removed = removed;
            this.added = added;
            this.elapsedMs = elapsedMs;
        }

        static Outcome skip(String reason, long t0) {
            return new Outcome(false, false, false, "", reason, 0, 0, elapsed(t0));
        }

        static Outcome fail(String error, boolean rollbackIncomplete, long t0) {
            return new Outcome(false, true, rollbackIncomplete, "", error, 0, 0, elapsed(t0));
        }

        static Outcome success(String text, int removed, int added, long t0) {
            return new Outcome(true, false, false, text, "", removed, added, elapsed(t0));
        }

        private static long elapsed(long t0) {
            return (System.nanoTime() - t0) / 1000000L;
        }

        @Override public String toString() {
            if (converted) return "converted text=\"" + text + "\" removed=" + removed + " added=" + added;
            return (failed ? "failed" : "skipped") + (error == null || error.isEmpty() ? "" : ": " + error);
        }
    }

    private final Recognizer<T> recognizer;
    private final GlyphFactory<T> glyphFactory;
    private final Replacement.PageOps<T> page;
    private final StrokeAdapter<T> adapter;
    private final Replacement.Observer<T> observer;
    private final FormulaFactory<T> formula;
    private final Diagnostics diagnostics;
    private final boolean mixedEnabled;
    private final boolean formulaEnabled;
    private final PageTypography<T> typography;
    private final PageTypography.KeyOf<Object> keyOf;

    public Converter(Recognizer<T> recognizer, GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page, StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer) {
        this(recognizer, glyphFactory, page, adapter, observer, null, null, false, false, null, null);
    }

    public Converter(Recognizer<T> recognizer, GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page, StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer, FormulaFactory<T> formula,
            Diagnostics diagnostics, boolean mixedEnabled, boolean formulaEnabled) {
        this(recognizer, glyphFactory, page, adapter, observer, formula, diagnostics,
                mixedEnabled, formulaEnabled, null, null);
    }

    public Converter(Recognizer<T> recognizer, GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page, StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer, FormulaFactory<T> formula,
            Diagnostics diagnostics, boolean mixedEnabled, boolean formulaEnabled,
            PageTypography<T> typography, PageTypography.KeyOf<Object> keyOf) {
        this.recognizer = recognizer;
        this.glyphFactory = glyphFactory;
        this.page = page;
        this.adapter = adapter;
        this.observer = observer;
        this.formula = formula;
        this.diagnostics = diagnostics;
        this.mixedEnabled = mixedEnabled;
        this.formulaEnabled = formulaEnabled;
        this.typography = typography;
        this.keyOf = keyOf;
    }

    public Outcome convertLine(List<T> line) {
        long t0 = System.nanoTime();
        boolean txStarted = false;
        try {
            if (line == null || line.isEmpty()) return Outcome.skip("empty line", t0);
            if (recognizer == null || glyphFactory == null || page == null || adapter == null) {
                return Outcome.skip("converter dependencies missing", t0);
            }

            ArrayList<T> valid = new ArrayList<T>();
            ArrayList<List<Geom.Point>> allPoints = new ArrayList<List<Geom.Point>>();
            for (T o : line) {
                if (o == null) continue;
                List<Geom.Point> pts;
                try {
                    pts = adapter.points(o);
                } catch (Throwable t) {
                    pts = null;
                }
                if (Geom.shapeOf(pts) == null) continue;
                valid.add(o);
                allPoints.add(pts);
            }
            if (valid.isEmpty()) return Outcome.skip("no valid strokes", t0);

            ArrayList<T> candidates = new ArrayList<T>();
            ArrayList<List<Geom.Point>> candidatePoints = new ArrayList<List<Geom.Point>>();
            for (int i = 0; i < valid.size(); i++) {
                if (!MarkerFilter.isAnnotation(allPoints.get(i), allPoints)) {
                    candidates.add(valid.get(i));
                    candidatePoints.add(allPoints.get(i));
                }
            }
            if (candidates.isEmpty()) return Outcome.skip("only annotation strokes", t0);

            Recognition rec = recognizer.recognize(candidates);
            if (rec == null || rec.text == null) {
                return Outcome.skip("empty recognition", t0);
            }
            String text = rec.text;
            if (text.length() == 0) {
                // Handwriting recognition can be empty for pure math. Formula
                // mode (opt-in, no CJK present) may still try HME; everything
                // else keeps the ink untouched.
                if (formulaEnabled && formula != null) {
                    return convertFormula(candidates, candidatePoints, "", t0);
                }
                return Outcome.skip("empty recognition", t0);
            }
            boolean hasCjk = false;
            boolean pureCjkCovered = true;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (Character.isWhitespace(ch)) continue;
                if (!isCjkChar(ch)) { pureCjkCovered = false; continue; }
                hasCjk = true;
                if (!glyphFactory.hasGlyph(ch)) pureCjkCovered = false;
            }

            boolean mapped = rec.start != null && rec.end != null
                    && rec.start.length == text.length() && rec.end.length == text.length();

            // A pure-CJK recognition may still ignore ink it did not map (for
            // example a trailing Latin stroke). Only a map that covers every
            // candidate stroke exactly once may drive a whole-line replacement.
            boolean fullCoverage = mapped && MappingCoverage.fullCoverage(
                    rec.start, rec.end, text.length(), candidates.size());
            if (pureCjkCovered && hasCjk && fullCoverage) {
                return convertCjk(candidates, candidatePoints, text, rec.start, rec.end,
                        candidates.size(), true, t0);
            }
            if (pureCjkCovered && hasCjk && !fullCoverage) {
                if (!mixedEnabled) {
                    return Outcome.skip("CJK map does not cover all ink; keep ink", t0);
                }
                // Fall through to the mixed planner: only provable CJK runs are
                // replaced, unmapped or Latin strokes are never removed.
            }

            if (hasCjk && mixedEnabled && mapped) {
                if (formulaEnabled && formula != null) {
                    List<MixedFormulaPlanner.Segment> segments = MixedFormulaPlanner.plan(
                            text, rec.start, rec.end, candidates.size(),
                            new MixedFormulaPlanner.GlyphLookup() {
                                @Override public boolean hasGlyph(char ch) {
                                    return glyphFactory.hasGlyph(ch);
                                }
                            }, boxLookup(candidatePoints));
                    if (segments == null) {
                        return Outcome.skip("mixed formula plan ambiguous; keep ink", t0);
                    }
                    boolean hasFormulaSegment = false;
                    for (MixedFormulaPlanner.Segment seg : segments) {
                        if (seg.kind == MixedFormulaPlanner.Kind.FORMULA) {
                            hasFormulaSegment = true;
                            break;
                        }
                    }
                    if (hasFormulaSegment) {
                        return convertMixedFormulaSegments(candidates, candidatePoints,
                                rec, segments, t0);
                    }
                }
                List<MixedPlanner.Run> runs = MixedPlanner.plan(text, rec.start, rec.end,
                        candidates.size(), new MixedPlanner.GlyphLookup() {
                            @Override public boolean hasGlyph(char ch) {
                                return glyphFactory.hasGlyph(ch);
                            }
                        });
                if (runs == null || runs.isEmpty()) {
                    return Outcome.skip("mixed plan unsafe; keep ink", t0);
                }
                // Build every run first, then replace all CJK ink in one
                // transaction so undo restores the whole mixed line at once.
                ArrayList<T> runStrokes = new ArrayList<T>();
                ArrayList<T> additions = new ArrayList<T>();
                ArrayList<BuiltCjk<T>> builtRuns = new ArrayList<BuiltCjk<T>>();
                StringBuilder convertedText = new StringBuilder();
                for (MixedPlanner.Run run : runs) {
                    ArrayList<T> strokes = new ArrayList<T>();
                    ArrayList<List<Geom.Point>> points = new ArrayList<List<Geom.Point>>();
                    for (int k = run.strokeStart; k <= run.strokeEnd; k++) {
                        strokes.add(candidates.get(k));
                        points.add(candidatePoints.get(k));
                    }
                    int len = run.text.length();
                    int[] s = new int[len];
                    int[] e = new int[len];
                    for (int k = 0; k < len; k++) {
                        s[k] = rec.start[run.charStart + k] - run.strokeStart;
                        e[k] = rec.end[run.charStart + k] - run.strokeStart;
                    }
                    BuiltCjk<T> built = buildCjkRun(strokes, points, run.text, s, e,
                            strokes.size(), false);
                    if (built == null) return Outcome.skip("mixed run not convertible; keep ink", t0);
                    builtRuns.add(built);
                    runStrokes.addAll(strokes);
                    additions.addAll(built.additions);
                    if (convertedText.length() > 0) convertedText.append('/');
                    convertedText.append(run.text);
                }
                if (runStrokes.isEmpty() || additions.isEmpty()) {
                    return Outcome.skip("no mixed replacement objects", t0);
                }
                txStarted = true;
                Replacement.Result<T> mixedResult =
                        Replacement.replace(runStrokes, additions, page, observer);
                if (!mixedResult.ok) {
                    return Outcome.fail(mixedResult.error, !mixedResult.rollbackComplete, t0);
                }
                for (BuiltCjk<T> built : builtRuns) recordTypography(built);
                return Outcome.success(convertedText.toString(), mixedResult.removed.size(),
                        mixedResult.added.size(), t0);
            }

            if (!hasCjk && formulaEnabled && formula != null) {
                // The handwriting text recognizer is a weak signal for math
                // (a "1+1=2" line can come back as "I"). The HME LaTeX result
                // is what gets gated; HWR text is only used to exclude CJK.
                return convertFormula(candidates, candidatePoints, text, t0);
            }

            return Outcome.skip("no safe conversion path; keep ink", t0);
        } catch (Throwable t) {
            return Outcome.fail(Replacement.describe(t), txStarted, t0);
        }
    }

    /** Optional formula path; every failure keeps the original ink. */
    private Outcome convertFormula(List<T> candidates, List<List<Geom.Point>> points,
            String hwrText, long t0) {
        if (formula == null || candidates.isEmpty() || points.isEmpty()) {
            return Outcome.skip("formula unavailable; keep ink", t0);
        }
        String latex;
        try {
            latex = formula.recognizeLatex(candidates);
        } catch (Throwable t) {
            report("recognize", t);
            return Outcome.skip("formula recognition failed; keep ink", t0);
        }
        if (!FormulaGate.isPlausible(latex, candidates.size())) {
            return Outcome.skip("latex not plausible; keep ink", t0);
        }
        Geom.Box box;
        try {
            box = Geom.bbox(points.get(0));
            for (int i = 1; i < points.size(); i++) {
                box.include(Geom.bbox(points.get(i)));
            }
        } catch (IllegalArgumentException bad) {
            report("box", bad);
            return Outcome.skip("invalid formula box", t0);
        }
        int color;
        List<T> objects;
        try {
            color = adapter.color(candidates.get(candidates.size() - 1));
            objects = formula.buildObjects(latex, box, color);
        } catch (Throwable t) {
            report("build", t);
            return Outcome.skip("formula build failed; keep ink", t0);
        }
        if (objects == null || objects.isEmpty()) {
            report("build", new IllegalStateException("formula produced no objects"));
            return Outcome.skip("formula produced no objects; keep ink", t0);
        }
        Replacement.Result<T> result = Replacement.replace(candidates, objects, page, observer);
        if (!result.ok) return Outcome.fail(result.error, !result.rollbackComplete, t0);
        return Outcome.success(latex, result.removed.size(), result.added.size(), t0);
    }

    /**
     * Mixed CJK + formula line: build every CJK glyph run and every formula
     * image first, then replace all proven source strokes in one transaction
     * so undo restores the whole line. Unmapped/other ink is never removed.
     * Any formula failure keeps all original ink (nothing is appended).
     */
    private Outcome convertMixedFormulaSegments(List<T> candidates,
            List<List<Geom.Point>> points, Recognition rec,
            List<MixedFormulaPlanner.Segment> segments, long t0) throws Exception {
        ArrayList<T> runStrokes = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        ArrayList<BuiltCjk<T>> builtRuns = new ArrayList<BuiltCjk<T>>();
        StringBuilder convertedText = new StringBuilder();
        for (MixedFormulaPlanner.Segment seg : segments) {
            ArrayList<T> strokes = new ArrayList<T>();
            ArrayList<List<Geom.Point>> segPoints = new ArrayList<List<Geom.Point>>();
            for (int k = seg.strokeStart; k <= seg.strokeEnd; k++) {
                strokes.add(candidates.get(k));
                segPoints.add(points.get(k));
            }
            if (seg.kind == MixedFormulaPlanner.Kind.CJK) {
                int len = seg.text.length();
                int[] s = new int[len];
                int[] e = new int[len];
                for (int k = 0; k < len; k++) {
                    s[k] = rec.start[seg.charStart + k] - seg.strokeStart;
                    e[k] = rec.end[seg.charStart + k] - seg.strokeStart;
                }
                BuiltCjk<T> built = buildCjkRun(strokes, segPoints, seg.text, s, e,
                        strokes.size(), false);
                if (built == null) {
                    return Outcome.skip("mixed segment not convertible; keep ink", t0);
                }
                builtRuns.add(built);
                runStrokes.addAll(strokes);
                additions.addAll(built.additions);
                if (convertedText.length() > 0) convertedText.append('/');
                convertedText.append(seg.text);
            } else {
                if (seg.strokeCount() > MixedFormulaPlanner.MAX_FORMULA_STROKES) {
                    return Outcome.skip("mixed formula segment over stroke limit; keep ink", t0);
                }
                String latex;
                try {
                    latex = formula.recognizeLatex(strokes);
                } catch (Throwable t) {
                    report("recognize", t);
                    return Outcome.skip("mixed formula recognition failed; keep ink", t0);
                }
                if (!FormulaGate.isPlausible(latex, strokes.size())) {
                    return Outcome.skip("mixed formula latex not plausible; keep ink", t0);
                }
                Geom.Box box;
                try {
                    box = Geom.bbox(segPoints.get(0));
                    for (int k = 1; k < segPoints.size(); k++) {
                        box.include(Geom.bbox(segPoints.get(k)));
                    }
                } catch (IllegalArgumentException bad) {
                    report("box", bad);
                    return Outcome.skip("invalid mixed formula box; keep ink", t0);
                }
                int color;
                List<T> objects;
                try {
                    color = adapter.color(strokes.get(strokes.size() - 1));
                    objects = formula.buildObjects(latex, box, color);
                } catch (Throwable t) {
                    report("build", t);
                    return Outcome.skip("mixed formula build failed; keep ink", t0);
                }
                if (objects == null || objects.isEmpty()) {
                    report("build", new IllegalStateException("mixed formula produced no objects"));
                    return Outcome.skip("mixed formula produced no objects; keep ink", t0);
                }
                runStrokes.addAll(strokes);
                additions.addAll(objects);
                if (convertedText.length() > 0) convertedText.append('/');
                convertedText.append(latex);
            }
        }
        if (runStrokes.isEmpty() || additions.isEmpty()) {
            return Outcome.skip("no mixed replacement objects", t0);
        }
        Replacement.Result<T> result = Replacement.replace(runStrokes, additions, page, observer);
        if (!result.ok) {
            return Outcome.fail(result.error, !result.rollbackComplete, t0);
        }
        for (BuiltCjk<T> built : builtRuns) recordTypography(built);
        return Outcome.success(convertedText.toString(), result.removed.size(),
                result.added.size(), t0);
    }

    private static MixedFormulaPlanner.BoxLookup boxLookup(final List<List<Geom.Point>> points) {
        return new MixedFormulaPlanner.BoxLookup() {
            @Override public Geom.Box boxOf(int strokeIndex) {
                if (strokeIndex < 0 || strokeIndex >= points.size()) return null;
                List<Geom.Point> pts = points.get(strokeIndex);
                if (Geom.shapeOf(pts) == null) return null;
                try {
                    return Geom.bbox(pts);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        };
    }

    private static final class BuiltCjk<T> {
        final ArrayList<T> additions = new ArrayList<T>();
        final ArrayList<Float> charCenters = new ArrayList<Float>();
        final ArrayList<ArrayList<T>> charObjects = new ArrayList<ArrayList<T>>();
        final float em;
        final float centerY;

        BuiltCjk(float em, float centerY) {
            this.em = em;
            this.centerY = centerY;
        }
    }

    /** Builds replacement objects for one CJK run, or null when unsafe. */
    private BuiltCjk<T> buildCjkRun(List<T> strokes, List<List<Geom.Point>> points,
            String text, int[] start, int[] end, int strokeCount,
            boolean allowTypographyAnchor) throws Exception {
        if (start == null || end == null || start.length != text.length()
                || end.length != text.length()) {
            return null;
        }
        Geom.Box[] charBoxes = new Geom.Box[text.length()];
        int lastEnd = -1;
        for (int ci = 0; ci < text.length(); ci++) {
            char ch = text.charAt(ci);
            if (Character.isWhitespace(ch)) continue;
            int s = start[ci];
            int e = end[ci];
            if (s < 0 || e < s || e >= strokeCount) return null;
            if (s <= lastEnd) return null;
            ArrayList<Geom.Point> sub = new ArrayList<Geom.Point>();
            for (int k = s; k <= e; k++) sub.addAll(points.get(k));
            Geom.Box cb;
            try {
                cb = Geom.bbox(sub);
            } catch (IllegalArgumentException badBox) {
                return null;
            }
            if (cb.width() <= 0f && cb.height() <= 0f) return null;
            charBoxes[ci] = cb;
            lastEnd = e;
        }
        Geom.LineAnchor anchor = (allowTypographyAnchor && typography != null)
                ? typography.resolveAnchor(text, charBoxes) : null;
        Geom.Box[] cells = Geom.layoutMappedCells(text, charBoxes, anchor);
        if (cells == null) return null;

        Geom.Box refCell = null;
        for (Geom.Box c : cells) {
            if (c != null) { refCell = c; break; }
        }
        if (refCell == null) return null;

        int color = adapter.color(strokes.get(strokes.size() - 1));
        float targetPenSize = resolveUserPenSize(strokes, refCell);
        BuiltCjk<T> built = new BuiltCjk<T>(refCell.width(), refCell.centerY());
        for (int ci = 0; ci < text.length(); ci++) {
            char ch = text.charAt(ci);
            if (Character.isWhitespace(ch)) continue;
            List<StrokeSpec> specs = glyphFactory.render(ch, cells[ci], color, targetPenSize);
            if (specs == null || specs.isEmpty()) return null;
            ArrayList<T> perChar = new ArrayList<T>(specs.size());
            for (StrokeSpec spec : specs) {
                T obj = glyphFactory.create(spec);
                if (obj == null) throw new IllegalStateException("glyph factory returned null object");
                built.additions.add(obj);
                perChar.add(obj);
            }
            built.charCenters.add(cells[ci].centerX());
            built.charObjects.add(perChar);
        }
        return built.additions.isEmpty() ? null : built;
    }

    /**
     * Reads median user penSize and dominant penName across the line's source
     * strokes so every converted character shares the user's real pen thickness.
     */
    private float resolveUserPenSize(List<T> strokes, Geom.Box refCell) {
        if (strokes == null || strokes.isEmpty()) return -1f;
        ArrayList<Float> sizes = new ArrayList<Float>(strokes.size());
        String dominantPen = null;
        int dominantCount = 0;
        ArrayList<String> penNames = new ArrayList<String>(strokes.size());
        for (T s : strokes) {
            if (s == null) continue;
            try {
                float ps = adapter.penSize(s);
                if (Geom.finite(ps) && ps > 0f) sizes.add(ps);
            } catch (Throwable ignored) {}
            try {
                String pn = adapter.penName(s);
                if (pn != null && pn.length() > 0) penNames.add(pn);
            } catch (Throwable ignored) {}
        }
        if (sizes.isEmpty()) return -1f;
        for (int i = 0; i < penNames.size(); i++) {
            String candidate = penNames.get(i);
            int count = 0;
            for (int j = 0; j < penNames.size(); j++) {
                if (candidate.equals(penNames.get(j))) count++;
            }
            if (count >= dominantCount) {
                dominantCount = count;
                dominantPen = candidate;
            }
        }
        float medianUserSize = Geom.median(sizes, -1f);
        if (!Geom.finite(medianUserSize) || medianUserSize <= 0f) return -1f;
        return HandStrokeBuilder.matchUserPenSize(medianUserSize, dominantPen, refCell);
    }

    private void recordTypography(BuiltCjk<T> built) {
        if (typography == null || built == null || built.charCenters.isEmpty()) return;
        ArrayList<PageTypography.CharSlot<T>> slots =
                new ArrayList<PageTypography.CharSlot<T>>(built.charCenters.size());
        for (int i = 0; i < built.charCenters.size(); i++) {
            ArrayList<T> objs = built.charObjects.get(i);
            ArrayList<PageTracker.ObjectKey> keys = new ArrayList<PageTracker.ObjectKey>(objs.size());
            for (T obj : objs) {
                PageTracker.ObjectKey k = null;
                if (keyOf != null) {
                    try { k = keyOf.keyOf(obj); } catch (Throwable ignored) {}
                }
                keys.add(k);
            }
            slots.add(new PageTypography.CharSlot<T>(built.charCenters.get(i), objs, keys));
        }
        typography.recordLine(built.em, built.centerY, slots);
    }

    private Outcome convertCjk(List<T> strokes, List<List<Geom.Point>> points,
            String text, int[] start, int[] end, int strokeCount,
            boolean requireMap, long t0) throws Exception {
        BuiltCjk<T> built = buildCjkRun(strokes, points, text, start, end, strokeCount, true);
        if (built == null) return Outcome.skip("CJK run not convertible; keep ink", t0);
        Replacement.Result<T> result = Replacement.replace(strokes, built.additions, page, observer);
        if (!result.ok) return Outcome.fail(result.error, !result.rollbackComplete, t0);
        recordTypography(built);
        return Outcome.success(text, result.removed.size(), result.added.size(), t0);
    }

    private void report(String stage, Throwable cause) {
        if (diagnostics == null) return;
        try {
            diagnostics.onFormulaFailure(stage, cause);
        } catch (Throwable ignored) {}
    }

    private static int coveredStrokes(int[] start, int[] end) {
        if (start == null || end == null || start.length != end.length) return 0;
        int covered = 0;
        for (int i = 0; i < start.length; i++) {
            if (start[i] >= 0 && end[i] >= start[i]) covered += end[i] - start[i] + 1;
        }
        return covered;
    }

    public static boolean isCjkChar(char ch) {
        return ch >= 0x4E00 && ch <= 0x9FFF;
    }
}
