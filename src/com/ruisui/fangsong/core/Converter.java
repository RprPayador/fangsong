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
    private final TextRefiner<T> textRefiner;
    private DecisionSink decisionSink;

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
        long t0 = System.nanoTime();
        boolean txStarted = false;
        try {
            if (line == null || line.isEmpty()) {
                return new SelectionOutcome<T>(Outcome.skip("empty line", t0), null, "");
            }
            if (recognizer == null || glyphFactory == null || page == null || adapter == null) {
                return new SelectionOutcome<T>(
                        Outcome.skip("converter dependencies missing", t0), null, "");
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
            if (valid.isEmpty()) {
                return new SelectionOutcome<T>(Outcome.skip("no valid strokes", t0), null, "");
            }
            // Text line that contains a long annotation stroke (a marker line
            // drawn across the row): such a stroke corrupts the handwriting
            // reading of its neighbours, so it is excluded from the recognition
            // input, the row is re-read from clean ink, and the annotation is
            // always kept as ink.
            if (ignoreMathMask) {
                boolean[] annotations = SelectionMath.annotationMask(allPoints);
                int annotationCount = SelectionMath.count(annotations);
                if (annotationCount > 0) {
                    // A text line crossed by an annotation stroke is ambiguous by
                    // construction: the marker ink corrupts the handwriting
                    // reading of its neighbours, and re-reading clean ink has no
                    // independent per-character evidence on device (a wrong last
                    // character and a split glyph were both written back). The
                    // safe deliverable outcome is to keep the whole line, which
                    // also preserves the annotation exactly as drawn.
                    logCleanLineDecision(annotationCount, 0, valid.size(), "annotation-line");
                    return new SelectionOutcome<T>(
                            Outcome.skip("annotation line; keep whole line", t0),
                            new ArrayList<T>(valid), "keep");
                }
            }
            boolean stacked = SelectionMath.hasTwoDimensionalStructure(allPoints);
            // Handwriting text is a weak signal for math; it is only used to
            // decide whether a whole-group HME attempt is worth doing at all.
            Recognition rec = null;
            try {
                rec = recognizer.recognize(valid);
            } catch (Throwable t) {
                rec = null;
            }
            if (rec != null && textRefiner != null && rec.text != null
                    && rec.text.length() > 0 && SelectionMath.spatialRows(allPoints) <= 1) {
                try {
                    Recognition refined = textRefiner.refine(valid, allPoints, rec);
                    if (refined != null) rec = refined;
                } catch (Throwable ignored) {}
            }
            String text = rec == null || rec.text == null ? "" : rec.text;
            boolean hasCjk = false;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (!Character.isWhitespace(ch) && isCjkChar(ch)) {
                    hasCjk = true;
                    break;
                }
            }
            // 1. Whole-group math first, but only when the geometry proves 2D
            // structure or the reading contains no CJK at all. A normal
            // numbered/CJK line therefore never spends an HME call. When HWR
            // did produce CJK, whole-group formula is trusted only if the
            // protected math cluster dominates the selection; otherwise this
            // is a genuine CJK+formula mixed line and text runs convert around
            // the protected math ink.
            SelectionMath.Structure probe = SelectionMath.analyze(allPoints);
            boolean[] probeProtect = probe.protect;
            boolean mathDominant = SelectionMath.hasAny(probeProtect)
                    && SelectionMath.count(probeProtect) * 4 >= valid.size() * 3;
            boolean plainText = SelectionMath.isPlainTextReading(text);
            // A compact, strongly stacked cluster that spans at most two rows is
            // a math expression anchor (a standalone lim over its subscript, a
            // fraction). Such a selection goes to whole-group HME even when the
            // HWR text looks like CJK garbage, because HWR of math is unreliable.
            // A wide numbered heading has no compact cluster, so it stays text.
            boolean mathAnchor = probe.strong && probe.protectedCount >= 2
                    && SelectionMath.wholeGroupEligible(allPoints);
            // A simple single-line formula (e.g. "x=1", HWR "X= 1") has no 2D
            // geometry but does carry an operator/relation token, so it is a
            // credible math candidate. Plain numbering/punctuation has no such
            // token and stays on the text path.
            boolean simpleFormula = !plainText && SelectionMath.hasMathToken(text)
                    && valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && SelectionMath.spatialRows(allPoints) <= 2;
            // HME is attempted only with real evidence:
            //  - a simple single-line formula reading with a relation/operator
            //    token (e.g. "x=1"), or
            //  - a compact 2D cluster proven by a bound super/subscript or a
            //    fraction bar, when the reading is not plain text or the math
            //    cluster dominates the selection.
            // Plain vertical stroke overlap inside ordinary CJK glyphs never
            // qualifies, so numbered headings stay on the text path.
            boolean boundMath = probe.boundCount >= 2
                    && SelectionMath.wholeGroupEligible(allPoints)
                    && (!plainText || mathDominant);
            // Single-line CJK priority: any CJK character with a real stroke
            // mapping (HWR or OCR-aligned) is text evidence, so the line is
            // never sent to HME even when geometry looks math-like.
            int cjkMapped = 0;
            if (rec != null && rec.start != null && rec.end != null) {
                for (int i = 0; i < text.length() && i < rec.start.length
                        && i < rec.end.length; i++) {
                    if (!isCjkChar(text.charAt(i))) continue;
                    if (rec.start[i] >= 0 && rec.end[i] >= rec.start[i]
                            && rec.end[i] < valid.size()) cjkMapped++;
                }
            }
            boolean singleRowText = SelectionMath.singleRowTextLine(text, allPoints);
            boolean textEvidence = cjkMapped >= 1 || plainText || singleRowText;
            logDecision("line", text, cjkMapped, textEvidence, singleRowText);
            boolean formulaAttempt = allowFormula && !textEvidence
                    && (simpleFormula || boundMath);
            boolean formulaAttempted = false;
            if (formulaEnabled && formula != null && formulaAttempt) {
                formulaAttempted = true;
                String[] reason = new String[1];
                SelectionOutcome<T> whole = convertWholeSelectionFormula(
                        valid, allPoints, stacked, simpleFormula, t0, reason);
                logFormulaDecision("line", whole != null, reason[0]);
                if (whole != null) return whole;
                // Only a proven strong 2D math group may be kept whole after an
                // untrusted HME result. An unproven single-row selection (for
                // example an ordinary text line whose HWR happens to contain a
                // math token) must fall through to the text plan instead of
                // being turned into an unconditional math-keep.
                if (probe.strong && probe.boundCount >= 2) {
                    ArrayList<T> allKept = new ArrayList<T>(valid);
                    return new SelectionOutcome<T>(
                            Outcome.skip("math group untrusted; keep whole group", t0),
                            allKept, "math-keep");
                }
            }
            if (!formulaAttempted && allowFormula && !mathAnchor && !hasCjk
                    && formulaEnabled && formula != null
                    && valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && SelectionMath.spatialRows(allPoints) <= 2) {
                // Non-CJK reading with no 2D anchor: ordinary formula attempt.
                String[] reason = new String[1];
                SelectionOutcome<T> whole = convertWholeSelectionFormula(
                        valid, allPoints, stacked, simpleFormula, t0, reason);
                logFormulaDecision("line-non-cjk", whole != null, reason[0]);
                if (whole != null) return whole;
            }
            // 2/3. Text plan; proven math structure is protected, never removed
            // and never overwritten by a wrong HWR CJK reading.
            // A plain reading still protects a compact, strongly stacked math
            // cluster (a wrong CJK reading of math must not overwrite it), but a
            // wide plain heading has no such cluster and converts as text.
            // Unmapped ink is protected too, so a partially mapped character is
            // never rebuilt from a subset of its strokes.
            // Protection follows proven 2D math geometry only: HWR of a real
            // formula often comes back as CJK garbage, so the reading cannot be
            // trusted to decide. A wide heading has no bound stacked cluster
            // (probe.strong false), so its text still converts.
            boolean mathGeometry = !ignoreMathMask && probe.strong && probe.boundCount >= 2;
            boolean[] protect;
            if (mathGeometry) {
                // Math-shaped ink that reads as text: convert only characters
                // whose ink is completely outside the math cluster, never the
                // cluster itself (a wrong CJK reading must not overwrite math).
                protect = probe.protect.clone();
                boolean[] inCluster = SelectionMath.clusterCharacters(
                        allPoints, probe.protect, text, rec == null ? null : rec.start,
                        rec == null ? null : rec.end);
                if (rec != null && rec.start != null && rec.end != null) {
                    for (int i = 0; i < text.length() && i < rec.start.length
                            && i < rec.end.length; i++) {
                        if (!inCluster[i]) continue;
                        int s0 = rec.start[i];
                        int e0 = rec.end[i];
                        if (s0 < 0 || e0 < s0) continue;
                        for (int k = s0; k <= e0 && k < protect.length; k++) protect[k] = true;
                    }
                }
            } else {
                protect = new boolean[valid.size()];
            }
            protect = withUnmappedProtected(protect, rec, text, valid.size());
            boolean hasProtect = SelectionMath.hasAny(protect);
            String mode = hasProtect ? "protected-text" : "text";
            ArrayList<T> removed = new ArrayList<T>();
            Outcome textOutcome = convertTextRunsOnly(valid, allPoints, protect, text, rec, t0,
                    removed);
            // Coverage contract: every stroke of this line is either replaced or
            // explicitly kept (untouched). Kept is the exact complement of the
            // replaced originals, so SelectionBatch never sees a partial line.
            ArrayList<T> kept = complement(valid, removed);
            for (T p : kept) {
                if (containsIdentity(removed, p)) {
                    return new SelectionOutcome<T>(
                            Outcome.fail("coverage-invariant", false, t0), null, mode);
                }
            }
            if (!textOutcome.converted && kept.size() == valid.size()) {
                // Everything selected is either proven math structure, unmapped
                // ink or non-CJK text: keep the whole line as a protection.
                return new SelectionOutcome<T>(
                        Outcome.skip("selection kept as ink", t0), kept,
                        "math-keep".equals(mode) ? mode : "keep");
            }
            return new SelectionOutcome<T>(textOutcome, kept, mode);
        } catch (Throwable t) {
            return new SelectionOutcome<T>(
                    Outcome.fail(Replacement.describe(t), txStarted, t0), null, "");
        }
    }

    /**
     * Whole-selection planning for a 2D math group BEFORE any line splitting.
     *
     * Returns null when the selection is not a strong 2D math candidate (the
     * caller then falls back to per-line text planning). For a strong 2D group:
     *  - if genuine CJK text lies completely outside the math cluster, convert
     *    only that surrounding text and keep the cluster untouched;
     *  - otherwise try whole-group HME; credible result replaces the whole group
     *    in one transaction, and an untrusted result keeps every stroke.
     * A math group is never split into per-line independent formulas.
     */
    public SelectionOutcome<T> convertSelectionGroup(List<T> line) {
        long t0 = System.nanoTime();
        if (line == null || line.isEmpty() || recognizer == null || glyphFactory == null
                || page == null || adapter == null) {
            return null;
        }
        try {
            ArrayList<T> valid = new ArrayList<T>();
            ArrayList<List<Geom.Point>> points = new ArrayList<List<Geom.Point>>();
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
                points.add(pts);
            }
            if (valid.isEmpty()) return null;
            SelectionMath.Structure probe = SelectionMath.analyze(points);
            if (!SelectionMath.hasMathContext(points)) return null;
            boolean strongMath = probe.strong && probe.boundCount >= 2;
            if (!strongMath) return null;
            // Handwriting text first: a reading with real CJK character mapping
            // is text evidence, so a math-shaped selection that reads as Chinese
            // is never sent to HME (a numbered heading and "8. 二次极限" both
            // came back as CJK). Pure math selections read as non-CJK and keep
            // the whole-group HME path.
            Recognition rec = null;
            try {
                rec = recognizer.recognize(valid);
            } catch (Throwable t) {
                rec = null;
            }
            if (rec != null && textRefiner != null && rec.text != null
                    && rec.text.length() > 0 && SelectionMath.spatialRows(points) <= 1) {
                try {
                    Recognition refined = textRefiner.refine(valid, points, rec);
                    if (refined != null) rec = refined;
                } catch (Throwable ignored) {}
            }
            String text = rec == null || rec.text == null ? "" : rec.text;
            int[] start = rec == null ? null : rec.start;
            int[] end = rec == null ? null : rec.end;
            int cjkMapped = 0;
            for (int i = 0; i < text.length(); i++) {
                if (!isCjkChar(text.charAt(i))) continue;
                if (start == null || end == null || i >= start.length || i >= end.length) {
                    continue;
                }
                if (start[i] >= 0 && end[i] >= start[i] && end[i] < valid.size()) cjkMapped++;
            }
            boolean singleRowText = SelectionMath.singleRowTextLine(text, points);
            if (singleRowText) {
                // Ordinary single-row CJK line: hand back to the per-line text
                // plan (it converts only characters with a proven map and keeps
                // the rest), never to HME.
                return null;
            }
            int[] evidence = SelectionMath.cjkEvidenceSplit(
                    points, probe.protect, text, start, end);
            int cjkOutside = evidence[0];
            int cjkInside = evidence[1];
            boolean textDominant = SelectionMath.textDominantReading(
                    text, points, probe.protect);
            // Only CJK ink outside the math cluster is independent text evidence.
            // CJK readings whose ink overlaps the cluster are fake readings of
            // math ink and must not veto a credible whole-group HME.
            boolean outsideTextEvidence = cjkOutside >= 1 || textDominant;
            logDecision("group", text, cjkOutside, outsideTextEvidence, false);
            if (decisionSink != null) {
                try {
                    decisionSink.onCjkSplit(cjkOutside, cjkInside, cjkMapped);
                } catch (Throwable ignored) {}
            }
            if (textDominant) {
                // Overwhelmingly CJK text with only a minor incidental cluster:
                // hand back to per-line planning instead of keeping the whole group.
                return null;
            }
            if (outsideTextEvidence) {
                // Genuine mixed 2D math plus independent text: keep the whole
                // group. Converting only part of a two-row expression (or
                // rewriting math ink from a CJK reading) produced wrong output on
                // device; a conservative keep is the safe outcome.
                return new SelectionOutcome<T>(
                        Outcome.skip("mixed math and text; keep whole group", t0),
                        new ArrayList<T>(valid), "math-keep");
            }
            // Whole-group HME uses every selected stroke (never a geometric
            // subset: splitting a trusted expression merged double subscripts and
            // widened the result past the selection on device).
            boolean eligible = valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && SelectionMath.spatialRows(points) <= 2;
            if (eligible && formulaEnabled && formula != null) {
                String[] reason = new String[1];
                SelectionOutcome<T> whole = convertWholeSelectionFormula(
                        valid, points, true, false, t0, reason);
                logFormulaDecision("group", whole != null, reason[0]);
                if (whole != null) return whole;
            }
            return new SelectionOutcome<T>(
                    Outcome.skip(eligible
                            ? "math group untrusted; keep whole group"
                            : "math group over whole-group bounds; keep whole group", t0),
                    new ArrayList<T>(valid), "math-keep");
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Bounded decision log: counts and flags only, never the recognized text.
     */
    private void logDecision(String scope, String text, int cjkMapped,
            boolean textEvidence, boolean singleRowText) {
        if (decisionSink == null) return;
        try {
            decisionSink.onSelectionDecision(scope, SelectionMath.cjkCharCount(text),
                    cjkMapped, textEvidence, singleRowText);
        } catch (Throwable ignored) {}
    }

    private void logCleanLineDecision(int annotations, int removed, int kept, String reason) {
        if (decisionSink == null) return;
        try {
            decisionSink.onCleanLine(annotations, removed, kept, reason);
        } catch (Throwable ignored) {}
    }

    private void logFormulaDecision(String scope, boolean accepted, String reason) {
        if (decisionSink == null) return;
        try {
            decisionSink.onFormulaDecision(scope, accepted,
                    reason == null ? "" : reason);
        } catch (Throwable ignored) {}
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
        this.decisionSink = sink;
    }

    private static <T> ArrayList<T> complement(List<T> all, List<T> removed) {
        ArrayList<T> out = new ArrayList<T>();
        for (T o : all) {
            if (!containsIdentity(removed, o)) out.add(o);
        }
        return out;
    }

    private static <T> boolean containsIdentity(List<T> list, T item) {
        for (T o : list) {
            if (o == item) return true;
        }
        return false;
    }

    /**
     * Whole-group math attempt for an explicit selection before it is split
     * into spatial lines (a limit/fraction spans rows). Returns null when the
     * selection does not carry credible whole-group math evidence, so the
     * caller falls back to per-line planning.
     */
    public SelectionOutcome<T> convertSelectionWholeGroupFormula(List<T> line) {
        long t0 = System.nanoTime();
        if (line == null || line.isEmpty() || formula == null || !formulaEnabled
                || recognizer == null || glyphFactory == null || page == null
                || adapter == null) {
            return null;
        }
        try {
            ArrayList<T> valid = new ArrayList<T>();
            ArrayList<List<Geom.Point>> points = new ArrayList<List<Geom.Point>>();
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
                points.add(pts);
            }
            if (valid.isEmpty()) return null;
            // Hard bounds: HME must never see an over-long group or a real
            // multi-line text block (17.5s and no usable result on device).
            if (valid.size() > SelectionMath.MAX_WHOLE_STROKES) return null;
            if (SelectionMath.spatialRows(points) > 2) return null;
            boolean stacked = SelectionMath.hasTwoDimensionalStructure(points);
            boolean[] protect = SelectionMath.protectedMask(points);
            boolean mathDominant = SelectionMath.hasAny(protect)
                    && SelectionMath.count(protect) * 4 >= valid.size() * 3;
            if (!stacked && !mathDominant) return null;
            // The handwriting reading decides whether this can be math at all:
            // a plain CJK heading is text even when its geometry spans bands.
            String reading = "";
            try {
                Recognition rec = recognizer.recognize(valid);
                if (rec != null && rec.text != null) reading = rec.text;
            } catch (Throwable ignored) {
                reading = "";
            }
            if (SelectionMath.isPlainTextReading(reading)) return null;
            boolean simpleFormula = SelectionMath.hasMathToken(reading)
                    && valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && SelectionMath.spatialRows(points) <= 2;
            String[] reason = new String[1];
            SelectionOutcome<T> whole = convertWholeSelectionFormula(
                    valid, points, stacked, simpleFormula, t0, reason);
            logFormulaDecision("whole-group", whole != null, reason[0]);
            return whole;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Whole-group formula attempt; null means "not proven, fall through".
     * {@code allowSimpleFormula} permits a credible HME result without a
     * backslash command or stacked 2D geometry when the HWR reading itself
     * carried a math token (e.g. "x=1"). {@code reasonOut[0]} receives a
     * bounded ASCII decision category (never recognized text).
     */
    private SelectionOutcome<T> convertWholeSelectionFormula(List<T> candidates,
            List<List<Geom.Point>> points, boolean stacked, boolean allowSimpleFormula,
            long t0, String[] reasonOut) {
        String latex;
        try {
            latex = formula.recognizeLatex(candidates);
        } catch (Throwable t) {
            report("recognize", t);
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "recognize-error";
            return null;
        }
        if (!SelectionMath.isCredibleMath(latex)) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "not-credible";
            return null;
        }
        // A plain numbered title must never become a formula: require either an
        // explicit math command, proven stacked 2D structure, or HWR math-token
        // evidence for a simple formula.
        if (!SelectionMath.hasLatexCommand(latex) && !stacked && !allowSimpleFormula) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "no-command-no-stack";
            return null;
        }
        if (!FormulaGate.isPlausible(latex, candidates.size())) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "gate-rejected";
            return null;
        }
        Geom.Box box;
        try {
            box = Geom.bbox(points.get(0));
            for (int i = 1; i < points.size(); i++) box.include(Geom.bbox(points.get(i)));
        } catch (IllegalArgumentException bad) {
            report("box", bad);
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "box-invalid";
            return null;
        }
        List<T> objects;
        try {
            objects = formula.buildObjects(latex, box,
                    adapter.color(candidates.get(candidates.size() - 1)));
        } catch (Throwable t) {
            report("build", t);
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "build-error";
            return null;
        }
        if (objects == null || objects.isEmpty()) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "empty-objects";
            return null;
        }
        Replacement.Result<T> result = Replacement.replace(candidates, objects, page, observer);
        if (!result.ok) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "commit-failed";
            return new SelectionOutcome<T>(
                    Outcome.fail(result.error, !result.rollbackComplete, t0), null, "formula");
        }
        if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "ok";
        return new SelectionOutcome<T>(Outcome.success(latex, result.removed.size(),
                result.added.size(), t0), null, "formula");
    }

    /**
     * Ordinary text plan for a selection: only contiguous CJK runs with a
     * complete ordered stroke map are replaced; numbering, punctuation, Latin,
     * unmapped ink and every protected math stroke are never removed. Formula
     * segments are disabled here, so digits/punctuation cannot make the plan
     * ambiguous and reject a normal area.
     */
    private Outcome convertTextRunsOnly(List<T> candidates, List<List<Geom.Point>> points,
            boolean[] protect, String text, Recognition rec, long t0,
            ArrayList<T> removedOut) throws Exception {
        if (text == null || text.length() == 0) return Outcome.skip("empty recognition", t0);
        boolean hasCjk = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && isCjkChar(ch)) {
                hasCjk = true;
                break;
            }
        }
        if (!hasCjk) return Outcome.skip("no CJK text in selection; keep ink", t0);
        if (rec == null || rec.start == null || rec.end == null
                || rec.start.length != text.length() || rec.end.length != text.length()) {
            return Outcome.skip("no usable character map; keep ink", t0);
        }
        // Rebuild a compact map of the accepted characters only: an unmapped
        // stroke in the middle of a long selection must not make the whole plan
        // ambiguous, and the unmapped ink is protected separately.
        int accepted = 0;
        for (int i = 0; i < text.length(); i++) {
            if (rec.start[i] >= 0 && rec.end[i] >= rec.start[i]) accepted++;
        }
        if (accepted == 0) return Outcome.skip("no mapped characters; keep ink", t0);
        String mappedText;
        int[] mappedStart;
        int[] mappedEnd;
        if (accepted == text.length()) {
            mappedText = text;
            mappedStart = rec.start;
            mappedEnd = rec.end;
        } else {
            StringBuilder sb = new StringBuilder();
            mappedStart = new int[accepted];
            mappedEnd = new int[accepted];
            int at = 0;
            for (int i = 0; i < text.length(); i++) {
                if (rec.start[i] < 0 || rec.end[i] < rec.start[i]) continue;
                sb.append(text.charAt(i));
                mappedStart[at] = rec.start[i];
                mappedEnd[at] = rec.end[i];
                at++;
            }
            mappedText = sb.toString();
        }
        List<MixedPlanner.Run> runs = textRuns(mappedText, mappedStart, mappedEnd,
                protect, candidates.size());
        if (runs == null || runs.isEmpty()) {
            return Outcome.skip("text runs not provable; keep ink", t0);
        }
        // Never truncate a character whose ink is only partly mapped: strokes
        // that no accepted character covers stay untouched, so a missing map
        // entry (e.g. one missed stroke in an 87-stroke lasso) cannot cut a
        // glyph in half or drop its tail.
        protect = withUnmappedProtected(protect, rec, text, candidates.size());
        ArrayList<T> runStrokes = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        ArrayList<BuiltCjk<T>> builtRuns = new ArrayList<BuiltCjk<T>>();
        StringBuilder convertedText = new StringBuilder();
        int skippedProtected = 0;
        for (MixedPlanner.Run run : runs) {
            // Split around protected math strokes: text chars whose mapped
            // strokes touch proven math structure are left as ink; contiguous
            // unprotected text around them still converts.
            int runCharEnd = run.charStart + run.text.length() - 1;
            int ci = run.charStart;
            while (ci <= runCharEnd) {
                if (charTouchesMapped(protect, mappedStart, mappedEnd, ci)) {
                    skippedProtected++;
                    ci++;
                    continue;
                }
                int cj = ci;
                while (cj + 1 <= runCharEnd
                        && !charTouchesMapped(protect, mappedStart, mappedEnd, cj + 1)) {
                    cj++;
                }
                int subStrokeStart = Integer.MAX_VALUE;
                int subStrokeEnd = -1;
                boolean ordered = true;
                for (int k = ci; k <= cj; k++) {
                    if (mappedStart[k] < 0 || mappedEnd[k] < mappedStart[k]
                            || mappedEnd[k] >= candidates.size()) {
                        ordered = false;
                        break;
                    }
                    if (mappedStart[k] < subStrokeStart) subStrokeStart = mappedStart[k];
                    if (mappedEnd[k] > subStrokeEnd) subStrokeEnd = mappedEnd[k];
                }
                if (subStrokeStart < 0 || subStrokeEnd < subStrokeStart) ordered = false;
                // Geometry verification: only glyph-sized, non-overlapping
                // characters may be replaced. A recognition that split one glyph
                // into two characters (or merged two) keeps its ink instead of
                // writing back the wrong text; accepted neighbours still convert.
                boolean[] ok = new boolean[cj - ci + 1];
                if (ordered) {
                    ok = (rec != null && rec.ocrCorroborated)
                            ? TextRunGuard.acceptable(points, mappedStart, mappedEnd, ci, cj,
                                    TextRunGuard.CURSIVE_MAX_OVERLAP_RATIO)
                            : TextRunGuard.acceptable(points, mappedStart, mappedEnd, ci, cj);
                }
                int k = 0;
                while (k < ok.length) {
                    if (!ok[k]) { skippedProtected++; k++; continue; }
                    int segStart = k;
                    while (k + 1 < ok.length && ok[k + 1]) k++;
                    int segEnd = k;
                    emitTextSpan(ci + segStart, ci + segEnd, mappedText, mappedStart,
                            mappedEnd, candidates, points, protect, runStrokes, additions,
                            builtRuns, convertedText);
                    k++;
                }
                ci = cj + 1;
            }
        }
        if (runStrokes.isEmpty() || additions.isEmpty()) {
            return Outcome.skip(skippedProtected > 0
                    ? "text runs blocked by math structure; keep ink"
                    : "no text replacement objects", t0);
        }
        Replacement.Result<T> result = Replacement.replace(runStrokes, additions, page, observer);
        if (!result.ok) return Outcome.fail(result.error, !result.rollbackComplete, t0);
        if (removedOut != null) removedOut.addAll(runStrokes);
        for (BuiltCjk<T> built : builtRuns) recordTypography(built);
        return Outcome.success(convertedText.toString(), result.removed.size(),
                result.added.size(), t0);
    }

    /** Converts one accepted CJK span, keeping every foreign/protected stroke. */
    private void emitTextSpan(int ci, int cj, String mappedText, int[] mappedStart,
            int[] mappedEnd, List<T> candidates, List<List<Geom.Point>> points,
            boolean[] protect, ArrayList<T> runStrokes, ArrayList<T> additions,
            ArrayList<BuiltCjk<T>> builtRuns, StringBuilder convertedText) throws Exception {
        for (int c = ci; c <= cj; c++) {
            if (charTouchesMapped(protect, mappedStart, mappedEnd, c)) return;
        }
        int subStrokeStart = Integer.MAX_VALUE;
        int subStrokeEnd = -1;
        for (int c = ci; c <= cj; c++) {
            if (mappedStart[c] < 0 || mappedEnd[c] < mappedStart[c]
                    || mappedEnd[c] >= candidates.size()) return;
            if (mappedStart[c] < subStrokeStart) subStrokeStart = mappedStart[c];
            if (mappedEnd[c] > subStrokeEnd) subStrokeEnd = mappedEnd[c];
        }
        if (subStrokeStart < 0 || subStrokeEnd < subStrokeStart
                || subStrokeEnd >= candidates.size()) return;
        // Only the mapped strokes of these characters may be removed; protected
        // or unmapped ink inside the span stays untouched.
        ArrayList<T> strokes = new ArrayList<T>();
        ArrayList<List<Geom.Point>> runPoints = new ArrayList<List<Geom.Point>>();
        ArrayList<Integer> strokeMap = new ArrayList<Integer>();
        for (int idx = subStrokeStart; idx <= subStrokeEnd; idx++) {
            boolean used = false;
            for (int c = ci; c <= cj; c++) {
                if (idx >= mappedStart[c] && idx <= mappedEnd[c]) { used = true; break; }
            }
            if (!used) continue;
            strokeMap.add(idx - subStrokeStart);
            strokes.add(candidates.get(idx));
            runPoints.add(points.get(idx));
        }
        int len = cj - ci + 1;
        int[] s = new int[len];
        int[] e = new int[len];
        for (int c = 0; c < len; c++) {
            int sIdx = strokeMap.indexOf(mappedStart[ci + c] - subStrokeStart);
            int eIdx = strokeMap.indexOf(mappedEnd[ci + c] - subStrokeStart);
            if (sIdx < 0 || eIdx < sIdx) return;
            s[c] = sIdx;
            e[c] = eIdx;
        }
        String subText = mappedText.substring(ci, cj + 1);
        BuiltCjk<T> built = buildCjkRun(strokes, runPoints, subText, s, e,
                strokes.size(), false);
        if (built == null) return;
        builtRuns.add(built);
        runStrokes.addAll(strokes);
        additions.addAll(built.additions);
        if (convertedText.length() > 0) convertedText.append('/');
        convertedText.append(subText);
    }

    /**
     * Extends the math protection mask with every stroke that no accepted
     * character range covers. Unmapped ink is never removed, and any character
     * whose own range would include such a stroke is protected too, so a
     * partially mapped glyph is kept whole instead of being rebuilt from a
     * subset of its strokes.
     */
    private static boolean[] withUnmappedProtected(boolean[] protect, Recognition rec,
            String text, int strokeCount) {
        if (rec == null || rec.start == null || rec.end == null || text == null) return protect;
        boolean[] mapped = new boolean[strokeCount];
        for (int i = 0; i < text.length() && i < rec.start.length; i++) {
            int s = rec.start[i];
            int e = rec.end[i];
            if (s < 0 || e < s) continue;
            for (int k = s; k <= e && k < strokeCount; k++) mapped[k] = true;
        }
        boolean anyUnmapped = false;
        for (boolean b : mapped) if (!b) { anyUnmapped = true; break; }
        if (!anyUnmapped) return protect;
        boolean[] out = new boolean[strokeCount];
        for (int i = 0; i < strokeCount; i++) {
            out[i] = (protect != null && i < protect.length && protect[i]) || !mapped[i];
        }
        return out;
    }

    /**
     * Builds contiguous CJK runs from the accepted character map. Gaps are
     * allowed only when every skipped stroke is protected (unmapped ink or math
     * structure), so one missed stroke in a long selection cannot break the
     * whole plan while no unprotected ink is ever dropped.
     */
    private List<MixedPlanner.Run> textRuns(String text, int[] start, int[] end,
            boolean[] protect, int strokeCount) {
        if (text == null || start == null || end == null
                || start.length != text.length() || end.length != text.length()) {
            return null;
        }
        ArrayList<MixedPlanner.Run> runs = new ArrayList<MixedPlanner.Run>();
        int prevEnd = -1;
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (!isCjkChar(ch)) {
                i++;
                continue;
            }
            int charStart = i;
            int strokeStart = start[i];
            int strokeEnd = end[i];
            int prevCharStart = -1;
            StringBuilder run = new StringBuilder();
            while (i < text.length() && isCjkChar(text.charAt(i))) {
                char cjk = text.charAt(i);
                if (!glyphFactory.hasGlyph(cjk)) return null;
                int s0 = start[i];
                int e0 = end[i];
                if (s0 < 0 || e0 < s0 || e0 >= strokeCount) return null;
                if (run.length() > 0 && s0 != strokeEnd + 1) {
                    if (s0 <= strokeEnd) {
                        // Allow connected cursive stroke shared with previous CJK char.
                        if (s0 < prevCharStart) return null;
                    } else {
                        // Allow a gap only when the skipped ink is protected.
                        for (int k = strokeEnd + 1; k < s0; k++) {
                            if (protect == null || k >= protect.length || !protect[k]) return null;
                        }
                    }
                }
                if (run.length() == 0) strokeStart = s0;
                if (e0 > strokeEnd) strokeEnd = e0;
                prevCharStart = s0;
                run.append(cjk);
                i++;
            }
            if (strokeStart <= prevEnd) return null;
            prevEnd = strokeEnd;
            runs.add(new MixedPlanner.Run(run.toString(), charStart, strokeStart, strokeEnd));
        }
        return runs;
    }

    private static boolean charTouchesMapped(boolean[] protect, int[] start, int[] end,
            int charIndex) {
        if (protect == null || protect.length == 0) return false;
        if (start == null || end == null || charIndex >= start.length) return true;
        int s = start[charIndex];
        int e = end[charIndex];
        if (s < 0 || e < s) return false;
        for (int k = s; k <= e; k++) {
            if (k < protect.length && protect[k]) return true;
        }
        return false;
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
                String latex;
                try {
                    latex = formula.recognizeLatex(strokes);
                } catch (Throwable t) {
                    report("recognize", t);
                    lastFormulaSkipReason = "mixed formula recognition failed; keep ink";
                    continue;
                }
                if (!FormulaGate.isPlausible(latex, strokes.size())) {
                    lastFormulaSkipReason = "mixed formula latex not plausible; keep ink";
                    continue;
                }
                Geom.Box box;
                try {
                    box = Geom.bbox(segPoints.get(0));
                    for (int k = 1; k < segPoints.size(); k++) {
                        box.include(Geom.bbox(segPoints.get(k)));
                    }
                } catch (IllegalArgumentException bad) {
                    report("box", bad);
                    lastFormulaSkipReason = "invalid mixed formula box; keep ink";
                    continue;
                }
                int color;
                List<T> objects;
                try {
                    color = adapter.color(strokes.get(strokes.size() - 1));
                    objects = formula.buildObjects(latex, box, color);
                } catch (Throwable t) {
                    report("build", t);
                    lastFormulaSkipReason = "mixed formula build failed; keep ink";
                    continue;
                }
                if (objects == null || objects.isEmpty()) {
                    report("build", new IllegalStateException("mixed formula produced no objects"));
                    lastFormulaSkipReason = "mixed formula produced no objects; keep ink";
                    continue;
                }
                runStrokes.addAll(strokes);
                additions.addAll(objects);
                if (convertedText.length() > 0) convertedText.append('/');
                convertedText.append(latex);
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
