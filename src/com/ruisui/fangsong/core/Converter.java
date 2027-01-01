package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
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

    /**
     * Optional post-HWR text refinement (e.g. offline PP-OCRv5 in :ocr).
     * Implementations must preserve the HWR stroke range arrays and return the
     * original recognition on any failure or uncertainty.
     */
    public interface TextRefiner<T> {
        Recognition refine(List<T> strokes, List<List<Geom.Point>> points, Recognition hwr)
                throws Exception;
    }

    public static final class Recognition {
        public String text = "";
        public String[] candidates = new String[0];
        public int[] start;
        public int[] end;
        /** True when offline OCR corroborated or aligned this recognition. */
        public boolean ocrCorroborated = false;
        /** Optional multi-char CJK terms extracted by offline lexicon segmentation. */
        public List<String> extractedTerms;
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
        public final List<String> extractedTerms;

        private Outcome(boolean converted, boolean failed, boolean rollbackIncomplete,
                String text, String error, int removed, int added, long elapsedMs,
                List<String> extractedTerms) {
            this.converted = converted;
            this.failed = failed;
            this.rollbackIncomplete = rollbackIncomplete;
            this.text = text;
            this.error = error;
            this.removed = removed;
            this.added = added;
            this.elapsedMs = elapsedMs;
            this.extractedTerms = (extractedTerms == null || extractedTerms.isEmpty())
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<String>(extractedTerms));
        }

        static Outcome skip(String reason, long t0) {
            return new Outcome(false, false, false, "", reason, 0, 0, elapsed(t0), null);
        }

        static Outcome fail(String error, boolean rollbackIncomplete, long t0) {
            return new Outcome(false, true, rollbackIncomplete, "", error, 0, 0, elapsed(t0), null);
        }

        static Outcome success(String text, int removed, int added, long t0) {
            return new Outcome(true, false, false, text, "", removed, added, elapsed(t0), null);
        }

        static Outcome success(String text, int removed, int added, long t0,
                List<String> extractedTerms) {
            return new Outcome(true, false, false, text, "", removed, added, elapsed(t0),
                    extractedTerms);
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
    private final TextRefiner<T> textRefiner;
    private final FormulaExecutionHelper<T> formulaHelper;
    private final SelectionPlanner<T> selectionPlanner;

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
        this(recognizer, glyphFactory, page, adapter, observer, formula, diagnostics,
                mixedEnabled, formulaEnabled, typography, keyOf, null);
    }

    public Converter(Recognizer<T> recognizer, GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page, StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer, FormulaFactory<T> formula,
            Diagnostics diagnostics, boolean mixedEnabled, boolean formulaEnabled,
            PageTypography<T> typography, PageTypography.KeyOf<Object> keyOf,
            TextRefiner<T> textRefiner) {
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
        this.textRefiner = textRefiner;
        this.formulaHelper = new FormulaExecutionHelper<T>(formula, adapter, diagnostics);
        this.selectionPlanner = new SelectionPlanner<T>(
                recognizer, glyphFactory, page, adapter, observer,
                formula, formulaHelper, formulaEnabled, textRefiner,
                new SelectionPlanner.TextRunBuilder<T>() {
                    @Override public BuiltCjk<T> buildCjkRun(List<T> strokes,
                            List<List<Geom.Point>> points, String text, int[] start,
                            int[] end, int strokeCount, boolean allowTypographyAnchor)
                            throws Exception {
                        return Converter.this.buildCjkRun(strokes, points, text, start,
                                end, strokeCount, allowTypographyAnchor);
                    }

                    @Override public void recordTypography(BuiltCjk<T> built) {
                        Converter.this.recordTypography(built);
                    }
                });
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
            if (textRefiner != null && rec.text.length() > 0) {
                try {
                    Recognition refined = textRefiner.refine(candidates, candidatePoints, rec);
                    if (refined != null) rec = refined;
                } catch (Throwable ignored) {
                    // Optional OCR/refinement failure falls back to HWR's result.
                }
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
            // candidate stroke (or valid contiguous cursive shared-stroke spans)
            // may drive a whole-line replacement.
            boolean fullCoverage = mapped && (MappingCoverage.fullCoverage(
                    text, rec.start, rec.end, candidates.size())
                    || MappingCoverage.fullCoverageWithCursiveSpans(
                            text, rec.start, rec.end, candidates.size()));
            if (pureCjkCovered && hasCjk && fullCoverage) {
                return convertCjk(candidates, candidatePoints, text, rec.start, rec.end,
                        candidates.size(), true, rec.extractedTerms, t0);
            }
            if (pureCjkCovered && hasCjk && !fullCoverage) {
                if (!mixedEnabled) {
                    return Outcome.skip("CJK map does not cover all ink; keep ink", t0);
                }
                // Fall through to the mixed planner: only provable CJK runs are
                // replaced, unmapped or Latin strokes are never removed.
            }

            if (hasCjk && mixedEnabled && mapped) {
                boolean formulaPlanAmbiguous = false;
                if (formulaEnabled && formula != null) {
                    List<MixedFormulaPlanner.Segment> segments = MixedFormulaPlanner.plan(
                            text, rec.start, rec.end, candidates.size(),
                            new MixedFormulaPlanner.GlyphLookup() {
                                @Override public boolean hasGlyph(char ch) {
                                    return glyphFactory.hasGlyph(ch);
                                }
                            }, boxLookup(candidatePoints));
                    if (segments == null) {
                        formulaPlanAmbiguous = true;
                    } else {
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
                }
                List<MixedPlanner.Run> runs = MixedPlanner.plan(text, rec.start, rec.end,
                        candidates.size(), new MixedPlanner.GlyphLookup() {
                            @Override public boolean hasGlyph(char ch) {
                                return glyphFactory.hasGlyph(ch);
                            }
                        });
                if (runs == null || runs.isEmpty()) {
                    return Outcome.skip(formulaPlanAmbiguous
                            ? "mixed formula plan ambiguous; keep ink"
                            : "mixed plan unsafe; keep ink", t0);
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
                        mixedResult.added.size(), t0, rec.extractedTerms);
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

    /** Result of an explicit-selection line plan. */
    public static final class SelectionOutcome<T> {
        public final Outcome outcome;
        /** Strokes deliberately left untouched (proven math structure). */
        public final ArrayList<T> kept;
        /** "formula" | "text" | "protected-text" | "" */
        public final String mode;

        SelectionOutcome(Outcome outcome, ArrayList<T> kept, String mode) {
            this.outcome = outcome;
            this.kept = kept == null ? new ArrayList<T>() : kept;
            this.mode = mode == null ? "" : mode;
        }
    }

    /**
     * Explicit user selection: keep math two-dimensional instead of flattening
     * it through handwriting text recognition.
     *
     * 1. If the whole selected group yields credible math evidence (LaTeX
     *    command or math token plus stacked 2D structure), convert the whole
     *    group through HME first, so fractions/superscripts/limit stacks stay
     *    intact.
     * 2. Otherwise, strokes proven to be stacked math structure are protected
     *    (never removed, never replaced by a wrong HWR CJK reading) and only
     *    proven CJK text runs around them are converted.
     * 3. A selection with no math structure uses the ordinary text plan: CJK
     *    runs convert, numbering/punctuation/Latin stay as ink.
     *
     * Any failure keeps all original ink.
     */
    public SelectionOutcome<T> convertSelectionLine(List<T> line) {
        return convertSelectionLine(line, true, false);
    }

    public SelectionOutcome<T> convertSelectionLine(List<T> line, boolean allowFormula) {
        return convertSelectionLine(line, allowFormula, false);
    }

    /**
     * @param allowFormula false when the selection as a whole was already judged
     *        a 2D math group (so a sub-line must never be converted into an
     *        independent formula that breaks the expression apart)
     */
    /**
     * @param ignoreMathMask true when the whole selection was already judged an
     *        ordinary text line: geometry-derived math masks must not protect
     *        strokes there, otherwise a text line keeps every stroke and nothing
     *        is converted.
     */
    public SelectionOutcome<T> convertSelectionLine(List<T> line, boolean allowFormula,
            boolean ignoreMathMask) {
        return convertSelectionLine(line, allowFormula, ignoreMathMask, null);
    }

    public SelectionOutcome<T> convertSelectionLine(List<T> line, boolean allowFormula,
            boolean ignoreMathMask, SelectionRecognitionContext<T> context) {
        return selectionPlanner.convertSelectionLine(line, allowFormula, ignoreMathMask, context);
    }

    /**
     * Whole-selection planning for a 2D math group BEFORE any line splitting.
     *
     * Returns null when the selection is not a strong 2D math candidate (the
     * caller then falls back to per-line text planning).
     */
    public SelectionOutcome<T> convertSelectionGroup(List<T> line) {
        return convertSelectionGroup(line, null, null);
    }

    public SelectionOutcome<T> convertSelectionGroup(List<T> line,
            SelectionRecognitionContext<T> context) {
        return convertSelectionGroup(line, context, null);
    }

    public SelectionOutcome<T> convertSelectionGroup(List<T> line,
            SelectionRecognitionContext<T> context,
            SelectionRecognitionContext.Slot<T> refinedContextOut) {
        return selectionPlanner.convertSelectionGroup(line, context, refinedContextOut);
    }

    /** Optional diagnostics sink (counts only, no ink text). */
    public interface DecisionSink {
        void onSelectionDecision(String scope, int cjkChars, int cjkMapped,
                boolean textEvidence, boolean singleRowText);

        /** CJK evidence split: outside the math cluster vs inside (fake). */
        default void onCjkSplit(int outside, int inside, int mapped) {}

        /**
         * Text line re-read after excluding annotation strokes: how many
         * annotation strokes were kept, replaced characters and kept characters.
         */
        default void onCleanLine(int annotations, int replaced, int keptChars,
                String reason) {}

        /** Bounded formula decision: accepted flag and ASCII reason category only. */
        default void onFormulaDecision(String scope, boolean accepted, String reason) {}
    }

    public void setDecisionSink(DecisionSink sink) {
        selectionPlanner.setDecisionSink(sink);
    }

    /** Optional formula path; every failure keeps the original ink. */
    private Outcome convertFormula(List<T> candidates, List<List<Geom.Point>> points,
            String hwrText, long t0) {
        FormulaExecutionHelper.Prepared<T> prepared = formulaHelper.prepare(
                candidates, points, false, false, false, "formula produced no objects");
        if (!prepared.isOk()) {
            switch (prepared.status) {
                case UNAVAILABLE:
                    return Outcome.skip("formula unavailable; keep ink", t0);
                case RECOGNIZE_ERROR:
                    return Outcome.skip("formula recognition failed; keep ink", t0);
                case GATE_REJECTED:
                    return Outcome.skip("latex not plausible; keep ink", t0);
                case BOX_INVALID:
                    return Outcome.skip("invalid formula box", t0);
                case BUILD_ERROR:
                    return Outcome.skip("formula build failed; keep ink", t0);
                case EMPTY_OBJECTS:
                default:
                    return Outcome.skip("formula produced no objects; keep ink", t0);
            }
        }
        Replacement.Result<T> result = Replacement.replace(candidates, prepared.objects, page, observer);
        if (!result.ok) return Outcome.fail(result.error, !result.rollbackComplete, t0);
        return Outcome.success(prepared.latex, result.removed.size(), result.added.size(), t0);
    }

    /**
     * Mixed CJK + formula line: build every CJK glyph run and every formula
     * image first, then replace all proven source strokes in one transaction
     * so undo restores the whole line. Unmapped/other ink is never removed.
     * When a formula segment fails limit/recognition/gate/build checks, that
     * segment keeps its original ink while validated CJK runs still convert.
     */
    private Outcome convertMixedFormulaSegments(List<T> candidates,
            List<List<Geom.Point>> points, Recognition rec,
            List<MixedFormulaPlanner.Segment> segments, long t0) throws Exception {
        ArrayList<T> runStrokes = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        ArrayList<BuiltCjk<T>> builtRuns = new ArrayList<BuiltCjk<T>>();
        StringBuilder convertedText = new StringBuilder();
        String lastFormulaSkipReason = null;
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
                    lastFormulaSkipReason = "mixed formula segment over stroke limit; keep ink";
                    continue;
                }
                FormulaExecutionHelper.Prepared<T> prepared = formulaHelper.prepare(
                        strokes, segPoints, false, false, false,
                        "mixed formula produced no objects");
                if (!prepared.isOk()) {
                    switch (prepared.status) {
                        case RECOGNIZE_ERROR:
                            lastFormulaSkipReason = "mixed formula recognition failed; keep ink";
                            break;
                        case GATE_REJECTED:
                            lastFormulaSkipReason = "mixed formula latex not plausible; keep ink";
                            break;
                        case BOX_INVALID:
                            lastFormulaSkipReason = "invalid mixed formula box; keep ink";
                            break;
                        case BUILD_ERROR:
                            lastFormulaSkipReason = "mixed formula build failed; keep ink";
                            break;
                        case EMPTY_OBJECTS:
                        case UNAVAILABLE:
                        default:
                            lastFormulaSkipReason = "mixed formula produced no objects; keep ink";
                            break;
                    }
                    continue;
                }
                runStrokes.addAll(strokes);
                additions.addAll(prepared.objects);
                if (convertedText.length() > 0) convertedText.append('/');
                convertedText.append(prepared.latex);
            }
        }
        if (runStrokes.isEmpty() || additions.isEmpty()) {
            return Outcome.skip(lastFormulaSkipReason != null
                    ? lastFormulaSkipReason : "no mixed replacement objects", t0);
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

    static final class BuiltCjk<T> {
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
        ArrayList<Integer> visIdx = new ArrayList<Integer>(text.length());
        for (int ci = 0; ci < text.length(); ci++) {
            if (!Character.isWhitespace(text.charAt(ci))) visIdx.add(ci);
        }
        int lastStart = -1;
        int lastEnd = -1;
        int v = 0;
        while (v < visIdx.size()) {
            int ci = visIdx.get(v);
            int s = start[ci];
            int e = end[ci];
            if (s < 0 || e < s || e >= strokeCount) return null;
            if (s < lastStart) return null;
            if (s <= lastEnd) return null;
            int spanEndV = v;
            int spanStrokeStart = s;
            int spanStrokeEnd = e;
            int prevS = s;
            while (spanEndV + 1 < visIdx.size()) {
                int nextCi = visIdx.get(spanEndV + 1);
                int ns = start[nextCi];
                int ne = end[nextCi];
                if (ns < 0 || ne < ns || ne >= strokeCount) return null;
                if (ns < prevS) return null;
                if (ns <= spanStrokeEnd) {
                    spanEndV++;
                    if (ne > spanStrokeEnd) spanStrokeEnd = ne;
                    prevS = ns;
                } else {
                    break;
                }
            }
            int spanLen = spanEndV - v + 1;
            ArrayList<Geom.Point> sub = new ArrayList<Geom.Point>();
            for (int k = spanStrokeStart; k <= spanStrokeEnd; k++) sub.addAll(points.get(k));
            Geom.Box cb;
            try {
                cb = Geom.bbox(sub);
            } catch (IllegalArgumentException badBox) {
                return null;
            }
            if (cb.width() <= 0f && cb.height() <= 0f) return null;
            if (spanLen == 1) {
                charBoxes[ci] = cb;
            } else {
                int[] spanS = new int[spanLen];
                int[] spanE = new int[spanLen];
                for (int m = 0; m < spanLen; m++) {
                    int mci = visIdx.get(v + m);
                    spanS[m] = start[mci];
                    spanE[m] = end[mci];
                }
                if (!TextRunGuard.isValidCursiveSpanGeometry(points, spanS, spanE,
                        0, spanLen - 1, cb, spanLen)) {
                    return null;
                }
                float subW = cb.width() / spanLen;
                for (int m = 0; m < spanLen; m++) {
                    charBoxes[visIdx.get(v + m)] = new Geom.Box(
                            cb.left + subW * m, cb.top,
                            cb.left + subW * (m + 1), cb.bottom);
                }
            }
            lastStart = prevS;
            lastEnd = spanStrokeEnd;
            v = spanEndV + 1;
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
            boolean requireMap, List<String> extractedTerms, long t0) throws Exception {
        BuiltCjk<T> built = buildCjkRun(strokes, points, text, start, end, strokeCount, true);
        if (built == null) return Outcome.skip("CJK run not convertible; keep ink", t0);
        Replacement.Result<T> result = Replacement.replace(strokes, built.additions, page, observer);
        if (!result.ok) return Outcome.fail(result.error, !result.rollbackComplete, t0);
        recordTypography(built);
        return Outcome.success(text, result.removed.size(), result.added.size(), t0,
                extractedTerms);
    }

    public static boolean isCjkChar(char ch) {
        return ch >= 0x4E00 && ch <= 0x9FFF;
    }
}
