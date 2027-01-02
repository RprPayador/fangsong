package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Pure-Java planner for explicit user selections: whole-group 2D math planning,
 * per-line selection planning, protected CJK text-run conversion, and bounded
 * decision diagnostics.
 */
public final class SelectionPlanner<T> {
    interface TextRunBuilder<T> {
        Converter.BuiltCjk<T> buildCjkRun(List<T> strokes, List<List<Geom.Point>> points,
                String text, int[] start, int[] end, int strokeCount,
                boolean allowTypographyAnchor) throws Exception;

        void recordTypography(Converter.BuiltCjk<T> built);
    }

    private final Converter.Recognizer<T> recognizer;
    private final Converter.GlyphFactory<T> glyphFactory;
    private final Replacement.PageOps<T> page;
    private final Converter.StrokeAdapter<T> adapter;
    private final Replacement.Observer<T> observer;
    private final Converter.FormulaFactory<T> formula;
    private final FormulaExecutionHelper<T> formulaHelper;
    private final boolean formulaEnabled;
    private final Converter.TextRefiner<T> textRefiner;
    private final TextRunBuilder<T> textRunBuilder;
    private Converter.DecisionSink decisionSink;

    SelectionPlanner(Converter.Recognizer<T> recognizer,
            Converter.GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page,
            Converter.StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer,
            Converter.FormulaFactory<T> formula,
            FormulaExecutionHelper<T> formulaHelper,
            boolean formulaEnabled,
            Converter.TextRefiner<T> textRefiner,
            TextRunBuilder<T> textRunBuilder) {
        this.recognizer = recognizer;
        this.glyphFactory = glyphFactory;
        this.page = page;
        this.adapter = adapter;
        this.observer = observer;
        this.formula = formula;
        this.formulaHelper = formulaHelper;
        this.formulaEnabled = formulaEnabled;
        this.textRefiner = textRefiner;
        this.textRunBuilder = textRunBuilder;
    }

    public void setDecisionSink(Converter.DecisionSink sink) {
        this.decisionSink = sink;
    }

    public Converter.SelectionOutcome<T> convertSelectionLine(List<T> line, boolean allowFormula,
            boolean ignoreMathMask, SelectionRecognitionContext<T> context) {
        long t0 = System.nanoTime();
        boolean txStarted = false;
        try {
            if (line == null || line.isEmpty()) {
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.skip("empty line", t0), null, "");
            }
            if (recognizer == null || glyphFactory == null || page == null || adapter == null) {
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.skip("converter dependencies missing", t0), null, "");
            }
            boolean contextMatch = context != null && context.matchesStrokes(line);
            List<T> valid;
            List<List<Geom.Point>> allPoints;
            if (contextMatch) {
                valid = context.validStrokes;
                allPoints = context.points;
            } else {
                ArrayList<T> extractedValid = new ArrayList<T>();
                ArrayList<List<Geom.Point>> extractedPoints = new ArrayList<List<Geom.Point>>();
                extractValidStrokes(line, extractedValid, extractedPoints);
                valid = extractedValid;
                allPoints = extractedPoints;
            }
            if (valid.isEmpty()) {
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.skip("no valid strokes", t0), null, "");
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
                    return new Converter.SelectionOutcome<T>(
                            Converter.Outcome.skip("annotation line; keep whole line", t0),
                            new ArrayList<T>(valid), "keep");
                }
            }
            boolean stacked = SelectionMath.hasTwoDimensionalStructure(allPoints);
            // Handwriting text is a weak signal for math; it is only used to
            // decide whether a whole-group HME attempt is worth doing at all.
            Converter.Recognition rec = resolveRecognition(valid, allPoints, contextMatch ? context : null, null);
            String text = rec == null || rec.text == null ? "" : rec.text;
            boolean hasCjk = false;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (!Character.isWhitespace(ch) && Converter.isCjkChar(ch)) {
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
            SelectionMath.Structure probe = (contextMatch && context.structure != null)
                    ? context.structure : SelectionMath.analyze(allPoints);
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
                    if (!Converter.isCjkChar(text.charAt(i))) continue;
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
                Converter.SelectionOutcome<T> whole = convertWholeSelectionFormula(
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
                    return new Converter.SelectionOutcome<T>(
                            Converter.Outcome.skip("math group untrusted; keep whole group", t0),
                            allKept, "math-keep");
                }
            }
            if (!formulaAttempted && allowFormula && !mathAnchor && !hasCjk
                    && formulaEnabled && formula != null
                    && valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && SelectionMath.spatialRows(allPoints) <= 2) {
                // Non-CJK reading with no 2D anchor: ordinary formula attempt.
                String[] reason = new String[1];
                Converter.SelectionOutcome<T> whole = convertWholeSelectionFormula(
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
            // Protection follows proven 2D math geometry, EXCEPT when the row
            // is clearly a pure Chinese text line (4+ mapped CJK chars, 4+
            // horizontal clusters, no math tokens/tall fraction bar, and every
            // anchor stroke belongs to a mapped CJK character). This prevents
            // slanted or tall CJK strokes in multi-row text blocks from locking
            // pure Chinese sentences into protected-text / keep.
            boolean pureChineseRow = !ignoreMathMask && rec != null
                    && SelectionMath.isPureChineseTextRow(text, allPoints, rec.start, rec.end);
            boolean mathGeometry = !ignoreMathMask && !pureChineseRow
                    && probe.strong && probe.boundCount >= 2;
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
            // 2b. Single-row inline mixed line (CJK text + explicit inline math
            // spans): plan via MixedFormulaPlanner so CJK runs convert to
            // FangSong and credible formula spans convert to vector LaTeX in
            // one transaction while failed/untrusted formula spans stay as ink.
            if (allowFormula && formulaEnabled && formula != null && hasCjk && !plainText
                    && SelectionMath.spatialRows(allPoints) <= 1
                    && rec != null && rec.start != null && rec.end != null
                    && rec.start.length == text.length() && rec.end.length == text.length()) {
                Converter.SelectionOutcome<T> mixedOut = convertInlineMixedSelectionLine(
                        valid, allPoints, protect, hasProtect, text, rec, t0);
                if (mixedOut != null) return mixedOut;
            }
            String mode = hasProtect ? "protected-text" : "text";
            ArrayList<T> removed = new ArrayList<T>();
            Converter.Outcome textOutcome = convertTextRunsOnly(valid, allPoints, protect, text, rec, t0,
                    removed);
            // Coverage contract: every stroke of this line is either replaced or
            // explicitly kept (untouched). Kept is the exact complement of the
            // replaced originals, so SelectionBatch never sees a partial line.
            IdentityHashMap<T, Boolean> removedSet = identitySet(removed);
            ArrayList<T> kept = complement(valid, removedSet);
            for (T p : kept) {
                if (removedSet.containsKey(p)) {
                    return new Converter.SelectionOutcome<T>(
                            Converter.Outcome.fail("coverage-invariant", false, t0), null, mode);
                }
            }
            if (!textOutcome.converted && kept.size() == valid.size()) {
                // Everything selected is either proven math structure, unmapped
                // ink or non-CJK text: keep the whole line as a protection.
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.skip("selection kept as ink", t0), kept,
                        "math-keep".equals(mode) ? mode : "keep");
            }
            return new Converter.SelectionOutcome<T>(textOutcome, kept, mode);
        } catch (Throwable t) {
            return new Converter.SelectionOutcome<T>(
                    Converter.Outcome.fail(Replacement.describe(t), txStarted, t0), null, "");
        }
    }

    /**
     * Whole-selection planning for a 2D math group BEFORE any line splitting.
     *
     * Returns null when the selection is not a strong 2D math candidate (the
     * caller then falls back to per-line text planning). When {@code context}
     * matches {@code line} by stroke identity, extracted points, geometry
     * analysis and raw HWR results are reused without invoking the recognizer
     * again. If {@code refinedContextOut} is non-null, it receives the updated
     * context (including any post-HWR refinement) so a single-row fallback can
     * reuse it without repeating HWR or OCR refinement.
     */
    public Converter.SelectionOutcome<T> convertSelectionGroup(List<T> line,
            SelectionRecognitionContext<T> context,
            SelectionRecognitionContext.Slot<T> refinedContextOut) {
        long t0 = System.nanoTime();
        if (line == null || line.isEmpty() || recognizer == null || glyphFactory == null
                || page == null || adapter == null) {
            return null;
        }
        try {
            boolean contextMatch = context != null && context.matchesStrokes(line);
            List<T> valid;
            List<List<Geom.Point>> points;
            if (contextMatch) {
                valid = context.validStrokes;
                points = context.points;
            } else {
                ArrayList<T> extractedValid = new ArrayList<T>();
                ArrayList<List<Geom.Point>> extractedPoints = new ArrayList<List<Geom.Point>>();
                extractValidStrokes(line, extractedValid, extractedPoints);
                valid = extractedValid;
                points = extractedPoints;
            }
            if (valid.isEmpty()) return null;
            SelectionMath.Structure probe = (contextMatch && context.structure != null)
                    ? context.structure : SelectionMath.analyze(points);
            boolean hasMathContext = (contextMatch && context.hasMathContext != null)
                    ? context.hasMathContext.booleanValue()
                    : SelectionMath.hasMathContext(points);
            if (!hasMathContext) return null;
            boolean strongMath = probe.strong && probe.boundCount >= 2;
            if (!strongMath) return null;
            // Handwriting text first: a reading with real CJK character mapping
            // is text evidence, so a math-shaped selection that reads as Chinese
            // is never sent to HME (a numbered heading and "8. 二次极限" both
            // came back as CJK). Pure math selections read as non-CJK and keep
            // the whole-group HME path.
            Converter.Recognition rec = resolveRecognition(
                    valid, points, contextMatch ? context : null, refinedContextOut,
                    probe, Boolean.TRUE);
            String text = rec == null || rec.text == null ? "" : rec.text;
            int[] start = rec == null ? null : rec.start;
            int[] end = rec == null ? null : rec.end;
            int cjkMapped = 0;
            for (int i = 0; i < text.length(); i++) {
                if (!Converter.isCjkChar(text.charAt(i))) continue;
                if (start == null || end == null || i >= start.length || i >= end.length) {
                    continue;
                }
                if (start[i] >= 0 && end[i] >= start[i] && end[i] < valid.size()) cjkMapped++;
            }
            int rows = SelectionMath.spatialRows(points);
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
                // Multi-row mixed blocks that exceed whole-group stroke bounds,
                // span 3+ visual rows, carry substantial independent CJK text,
                // or include independent non-math text rows decompose cleanly
                // row-by-row instead of aborting the whole selection with
                // math-keep (no ink changed).
                if (rows >= 2) {
                    int[] rowStats = SelectionMath.visualRowStats(points);
                    int visualRows = rowStats[0];
                    int unboundRows = rowStats[1];
                    if (valid.size() > SelectionMath.MAX_WHOLE_STROKES
                            || visualRows >= 3
                            || cjkOutside >= 6
                            || (visualRows >= 2 && unboundRows > 0)) {
                        return null;
                    }
                }
                // Compact 1-2 row 2D math plus adjacent connector: keep the
                // whole group conservatively.
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.skip("mixed math and text; keep whole group", t0),
                        new ArrayList<T>(valid), "math-keep");
            }
            // Whole-group HME uses every selected stroke (never a geometric
            // subset: splitting a trusted expression merged double subscripts and
            // widened the result past the selection on device).
            boolean eligible = valid.size() <= SelectionMath.MAX_WHOLE_STROKES
                    && rows <= 2;
            if (eligible && formulaEnabled && formula != null) {
                String[] reason = new String[1];
                Converter.SelectionOutcome<T> whole = convertWholeSelectionFormula(
                        valid, points, true, false, t0, reason);
                logFormulaDecision("group", whole != null, reason[0]);
                if (whole != null) return whole;
            }
            if (!eligible && rows >= 2) {
                int[] rowStats = SelectionMath.visualRowStats(points);
                if (valid.size() > SelectionMath.MAX_WHOLE_STROKES
                        || (rowStats[0] >= 2 && rowStats[1] > 0)) {
                    // Multi-row selection over whole-group HME bounds (e.g. >64
                    // strokes or mixed with independent text rows): fall back to
                    // per-row conversion so each row is recognized independently.
                    return null;
                }
            }
            return new Converter.SelectionOutcome<T>(
                    Converter.Outcome.skip(eligible
                            ? "math group untrusted; keep whole group"
                            : "math group over whole-group bounds; keep whole group", t0),
                    new ArrayList<T>(valid), "math-keep");
        } catch (Throwable t) {
            return null;
        }
    }

    private void extractValidStrokes(List<T> line, ArrayList<T> validOut,
            ArrayList<List<Geom.Point>> pointsOut) {
        for (T o : line) {
            if (o == null) continue;
            List<Geom.Point> pts;
            try {
                pts = adapter.points(o);
            } catch (Throwable t) {
                pts = null;
            }
            if (Geom.shapeOf(pts) == null) continue;
            validOut.add(o);
            pointsOut.add(pts);
        }
    }

    private Converter.Recognition resolveRecognition(List<T> valid,
            List<List<Geom.Point>> points,
            SelectionRecognitionContext<T> context,
            SelectionRecognitionContext.Slot<T> refinedContextOut) {
        return resolveRecognition(valid, points, context, refinedContextOut, null, null);
    }

    private Converter.Recognition resolveRecognition(List<T> valid,
            List<List<Geom.Point>> points,
            SelectionRecognitionContext<T> context,
            SelectionRecognitionContext.Slot<T> refinedContextOut,
            SelectionMath.Structure probeForOut,
            Boolean hasMathContextForOut) {
        if (context != null && context.refined) {
            if (refinedContextOut != null) refinedContextOut.value = context;
            return context.refinedRecognition;
        }
        Converter.Recognition rawRec;
        if (context != null && context.rawRecognized) {
            rawRec = context.rawRecognition;
        } else {
            try {
                rawRec = recognizer.recognize(valid);
            } catch (Throwable t) {
                rawRec = null;
            }
        }
        Converter.Recognition rec = rawRec;
        if (rec != null && textRefiner != null && rec.text != null
                && rec.text.length() > 0 && SelectionMath.spatialRows(points) <= 1) {
            try {
                Converter.Recognition refined = textRefiner.refine(valid, points, rec);
                if (refined != null) rec = refined;
            } catch (Throwable ignored) {}
        }
        if (refinedContextOut != null) {
            if (context != null) {
                refinedContextOut.value = context.withRefined(rec);
            } else {
                refinedContextOut.value = new SelectionRecognitionContext<T>(
                        valid, points, probeForOut, hasMathContextForOut,
                        rawRec, true, rec, true);
            }
        }
        return rec;
    }

    /**
     * Whole-group formula attempt; null means "not proven, fall through".
     * {@code allowSimpleFormula} permits a credible HME result without a
     * backslash command or stacked 2D geometry when the HWR reading itself
     * carried a math token (e.g. "x=1"). {@code reasonOut[0]} receives a
     * bounded ASCII decision category (never recognized text).
     */
    private Converter.SelectionOutcome<T> convertWholeSelectionFormula(List<T> candidates,
            List<List<Geom.Point>> points, boolean stacked, boolean allowSimpleFormula,
            long t0, String[] reasonOut) {
        FormulaExecutionHelper.Prepared<T> prepared = formulaHelper.prepare(
                candidates, points, true, stacked, allowSimpleFormula, null);
        if (!prepared.isOk()) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = prepared.reasonCode;
            return null;
        }
        Replacement.Result<T> result = Replacement.replace(candidates, prepared.objects, page, observer);
        if (!result.ok) {
            if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "commit-failed";
            return new Converter.SelectionOutcome<T>(
                    Converter.Outcome.fail(result.error, !result.rollbackComplete, t0),
                    null, "formula");
        }
        if (reasonOut != null && reasonOut.length > 0) reasonOut[0] = "ok";
        return new Converter.SelectionOutcome<T>(
                Converter.Outcome.success(prepared.latex, result.removed.size(),
                        result.added.size(), t0),
                null, "formula");
    }

    /**
     * Inline mixed selection line (single row with both CJK text and inline
     * formula spans): plans segments with {@link MixedFormulaPlanner} so CJK
     * runs convert to FangSong and credible formula spans convert to vector
     * LaTeX in one transaction. Returns null to fall back to
     * {@link #convertTextRunsOnly} whenever no formula segment is planned or
     * nothing could be built safely.
     */
    private Converter.SelectionOutcome<T> convertInlineMixedSelectionLine(
            List<T> candidates, final List<List<Geom.Point>> points, boolean[] protect,
            boolean hasProtect, String text, Converter.Recognition rec, long t0) throws Exception {
        MixedFormulaPlanner.GlyphLookup glyphLookup = new MixedFormulaPlanner.GlyphLookup() {
            @Override public boolean hasGlyph(char ch) {
                return glyphFactory.hasGlyph(ch);
            }
        };
        MixedFormulaPlanner.BoxLookup boxLookup = new MixedFormulaPlanner.BoxLookup() {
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
        List<MixedFormulaPlanner.Segment> segments = MixedFormulaPlanner.plan(
                text, rec.start, rec.end, candidates.size(), glyphLookup, boxLookup);
        if (segments == null || segments.isEmpty()) {
            segments = MixedFormulaPlanner.planSelectionTolerant(
                    text, rec.start, rec.end, candidates.size(), glyphLookup, boxLookup);
        }
        if (segments == null || segments.isEmpty()) return null;
        boolean hasFormulaSegment = false;
        for (MixedFormulaPlanner.Segment seg : segments) {
            if (seg.kind == MixedFormulaPlanner.Kind.FORMULA) {
                hasFormulaSegment = true;
                break;
            }
        }
        if (!hasFormulaSegment) return null;

        // Once MixedFormulaPlanner has partitioned the line into disjoint CJK
        // and FORMULA segments, surrounding CJK spans must NOT be blocked by
        // the flooded 2D math mask (protect); only unmapped strokes and strokes
        // belonging to FORMULA segments stay protected from CJK replacement.
        boolean[] cjkProtect = withUnmappedProtected(
                new boolean[candidates.size()], rec, text, candidates.size());
        for (MixedFormulaPlanner.Segment seg : segments) {
            if (seg.kind == MixedFormulaPlanner.Kind.FORMULA) {
                for (int k = seg.strokeStart; k <= seg.strokeEnd && k < cjkProtect.length; k++) {
                    if (k >= 0) cjkProtect[k] = true;
                }
            }
        }

        ArrayList<T> runStrokes = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        ArrayList<Converter.BuiltCjk<T>> builtRuns = new ArrayList<Converter.BuiltCjk<T>>();
        StringBuilder convertedText = new StringBuilder();
        boolean anyFormulaConverted = false;
        for (MixedFormulaPlanner.Segment seg : segments) {
            if (seg.kind == MixedFormulaPlanner.Kind.CJK) {
                int ci = seg.charStart;
                while (ci <= seg.charEnd) {
                    if (charTouchesMapped(cjkProtect, rec.start, rec.end, ci)) {
                        ci++;
                        continue;
                    }
                    int cj = ci;
                    while (cj + 1 <= seg.charEnd
                            && !charTouchesMapped(cjkProtect, rec.start, rec.end, cj + 1)) {
                        cj++;
                    }
                    boolean[] ok = rec.ocrCorroborated
                            ? TextRunGuard.acceptable(points, rec.start, rec.end, ci, cj,
                                    TextRunGuard.CURSIVE_MAX_OVERLAP_RATIO)
                            : TextRunGuard.acceptable(points, rec.start, rec.end, ci, cj);
                    int k = 0;
                    while (k < ok.length) {
                        if (!ok[k]) { k++; continue; }
                        int segStart = k;
                        while (k + 1 < ok.length && ok[k + 1]) k++;
                        int segEnd = k;
                        emitTextSpan(ci + segStart, ci + segEnd, text, rec.start, rec.end,
                                candidates, points, cjkProtect, runStrokes, additions,
                                builtRuns, convertedText);
                        k++;
                    }
                    ci = cj + 1;
                }
            } else {
                if (seg.strokeCount() > MixedFormulaPlanner.MAX_FORMULA_STROKES) continue;
                ArrayList<T> segStrokes = new ArrayList<T>(seg.strokeCount());
                ArrayList<List<Geom.Point>> segPoints =
                        new ArrayList<List<Geom.Point>>(seg.strokeCount());
                for (int k = seg.strokeStart; k <= seg.strokeEnd; k++) {
                    segStrokes.add(candidates.get(k));
                    segPoints.add(points.get(k));
                }
                boolean segStacked = SelectionMath.hasTwoDimensionalStructure(segPoints);
                boolean segSimple = SelectionMath.hasMathToken(seg.text);
                FormulaExecutionHelper.Prepared<T> prepared = formulaHelper.prepare(
                        segStrokes, segPoints, true, segStacked, segSimple, null);
                logFormulaDecision("line-mixed", prepared.isOk(), prepared.reasonCode);
                if (!prepared.isOk()) continue;
                runStrokes.addAll(segStrokes);
                additions.addAll(prepared.objects);
                if (convertedText.length() > 0) convertedText.append('/');
                convertedText.append(prepared.latex);
                anyFormulaConverted = true;
            }
        }
        if (runStrokes.isEmpty() || additions.isEmpty()) return null;
        String mode = anyFormulaConverted ? "mixed" : (hasProtect ? "protected-text" : "text");
        Replacement.Result<T> result = Replacement.replace(runStrokes, additions, page, observer);
        if (!result.ok) {
            return new Converter.SelectionOutcome<T>(
                    Converter.Outcome.fail(result.error, !result.rollbackComplete, t0), null, mode);
        }
        for (Converter.BuiltCjk<T> built : builtRuns) textRunBuilder.recordTypography(built);
        IdentityHashMap<T, Boolean> removedSet = identitySet(runStrokes);
        ArrayList<T> kept = complement(candidates, removedSet);
        for (T p : kept) {
            if (removedSet.containsKey(p)) {
                return new Converter.SelectionOutcome<T>(
                        Converter.Outcome.fail("coverage-invariant", false, t0), null, mode);
            }
        }
        return new Converter.SelectionOutcome<T>(
                Converter.Outcome.success(convertedText.toString(), result.removed.size(),
                        result.added.size(), t0, rec == null ? null : rec.extractedTerms),
                kept, mode);
    }

    /**
     * Ordinary text plan for a selection: only contiguous CJK runs with a
     * complete ordered stroke map are replaced; numbering, punctuation, Latin,
     * unmapped ink and every protected math stroke are never removed. Formula
     * segments are disabled here, so digits/punctuation cannot make the plan
     * ambiguous and reject a normal area.
     */
    private Converter.Outcome convertTextRunsOnly(List<T> candidates, List<List<Geom.Point>> points,
            boolean[] protect, String text, Converter.Recognition rec, long t0,
            ArrayList<T> removedOut) throws Exception {
        if (text == null || text.length() == 0) {
            return Converter.Outcome.skip("empty recognition", t0);
        }
        boolean hasCjk = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && Converter.isCjkChar(ch)) {
                hasCjk = true;
                break;
            }
        }
        if (!hasCjk) return Converter.Outcome.skip("no CJK text in selection; keep ink", t0);
        if (rec == null || rec.start == null || rec.end == null
                || rec.start.length != text.length() || rec.end.length != text.length()) {
            return Converter.Outcome.skip("no usable character map; keep ink", t0);
        }
        // Rebuild a compact map of the accepted characters only: an unmapped
        // stroke in the middle of a long selection must not make the whole plan
        // ambiguous, and the unmapped ink is protected separately.
        int accepted = 0;
        for (int i = 0; i < text.length(); i++) {
            if (rec.start[i] >= 0 && rec.end[i] >= rec.start[i]) accepted++;
        }
        if (accepted == 0) return Converter.Outcome.skip("no mapped characters; keep ink", t0);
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
            return Converter.Outcome.skip("text runs not provable; keep ink", t0);
        }
        // Never truncate a character whose ink is only partly mapped: strokes
        // that no accepted character covers stay untouched, so a missing map
        // entry (e.g. one missed stroke in an 87-stroke lasso) cannot cut a
        // glyph in half or drop its tail.
        protect = withUnmappedProtected(protect, rec, text, candidates.size());
        ArrayList<T> runStrokes = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        ArrayList<Converter.BuiltCjk<T>> builtRuns = new ArrayList<Converter.BuiltCjk<T>>();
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
            return Converter.Outcome.skip(skippedProtected > 0
                    ? "text runs blocked by math structure; keep ink"
                    : "no text replacement objects", t0);
        }
        Replacement.Result<T> result = Replacement.replace(runStrokes, additions, page, observer);
        if (!result.ok) {
            return Converter.Outcome.fail(result.error, !result.rollbackComplete, t0);
        }
        if (removedOut != null) removedOut.addAll(runStrokes);
        for (Converter.BuiltCjk<T> built : builtRuns) textRunBuilder.recordTypography(built);
        return Converter.Outcome.success(convertedText.toString(), result.removed.size(),
                result.added.size(), t0, rec == null ? null : rec.extractedTerms);
    }

    /** Converts one accepted CJK span, keeping every foreign/protected stroke. */
    private void emitTextSpan(int ci, int cj, String mappedText, int[] mappedStart,
            int[] mappedEnd, List<T> candidates, List<List<Geom.Point>> points,
            boolean[] protect, ArrayList<T> runStrokes, ArrayList<T> additions,
            ArrayList<Converter.BuiltCjk<T>> builtRuns, StringBuilder convertedText) throws Exception {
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
        Converter.BuiltCjk<T> built = textRunBuilder.buildCjkRun(strokes, runPoints, subText, s, e,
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
    private static boolean[] withUnmappedProtected(boolean[] protect, Converter.Recognition rec,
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
     * Builds disjoint CJK runs from the accepted character map. A single
     * character with a missing glyph, out-of-order stroke index, or unprotected
     * inter-character gap skips only that individual character (leaving its ink
     * untouched) instead of aborting the entire line.
     */
    private List<MixedPlanner.Run> textRuns(String text, int[] start, int[] end,
            boolean[] protect, int strokeCount) {
        if (text == null || start == null || end == null
                || start.length != text.length() || end.length != text.length()
                || strokeCount <= 0) {
            return null;
        }
        ArrayList<MixedPlanner.Run> runs = new ArrayList<MixedPlanner.Run>();
        boolean[] claimed = new boolean[strokeCount];
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (!Converter.isCjkChar(ch)) {
                i++;
                continue;
            }
            int charStart = i;
            int strokeStart = -1;
            int strokeEnd = -1;
            int prevCharStart = -1;
            StringBuilder run = new StringBuilder();
            while (i < text.length() && Converter.isCjkChar(text.charAt(i))) {
                char cjk = text.charAt(i);
                int s0 = start[i];
                int e0 = end[i];
                if (!glyphFactory.hasGlyph(cjk) || s0 < 0 || e0 < s0 || e0 >= strokeCount) {
                    if (run.length() > 0) break;
                    if (s0 >= 0 && e0 >= s0) {
                        for (int k = s0; k <= e0 && k < strokeCount; k++) claimed[k] = true;
                    }
                    i++;
                    charStart = i;
                    continue;
                }
                if (run.length() == 0) {
                    if (anyStrokeClaimed(claimed, s0, e0)) {
                        i++;
                        charStart = i;
                        continue;
                    }
                    strokeStart = s0;
                    strokeEnd = e0;
                    prevCharStart = s0;
                    run.append(cjk);
                    i++;
                } else if (s0 == strokeEnd + 1) {
                    if (anyStrokeClaimed(claimed, s0, e0)) break;
                    strokeEnd = e0;
                    prevCharStart = s0;
                    run.append(cjk);
                    i++;
                } else if (s0 <= strokeEnd) {
                    // Allow connected cursive stroke shared with previous CJK char.
                    if (s0 < prevCharStart
                            || anyStrokeClaimed(claimed, Math.max(s0, strokeEnd + 1), e0)) {
                        break;
                    }
                    if (e0 > strokeEnd) strokeEnd = e0;
                    prevCharStart = s0;
                    run.append(cjk);
                    i++;
                } else {
                    // Gap between characters: stay in one run only when every
                    // skipped stroke is protected; otherwise end this run cleanly
                    // so the next CJK character starts a new run without touching
                    // the gap stroke.
                    boolean gapAllProtected = true;
                    for (int k = strokeEnd + 1; k < s0; k++) {
                        if (protect == null || k >= protect.length || !protect[k]) {
                            gapAllProtected = false;
                            break;
                        }
                    }
                    if (!gapAllProtected || anyStrokeClaimed(claimed, s0, e0)) break;
                    strokeEnd = e0;
                    prevCharStart = s0;
                    run.append(cjk);
                    i++;
                }
            }
            if (run.length() > 0 && strokeStart >= 0 && strokeEnd >= strokeStart) {
                for (int k = strokeStart; k <= strokeEnd && k < strokeCount; k++) {
                    claimed[k] = true;
                }
                runs.add(new MixedPlanner.Run(run.toString(), charStart, strokeStart, strokeEnd));
            }
        }
        return runs;
    }

    private static boolean anyStrokeClaimed(boolean[] claimed, int from, int toInclusive) {
        if (toInclusive < from) return false;
        for (int k = from; k <= toInclusive && k < claimed.length; k++) {
            if (k >= 0 && claimed[k]) return true;
        }
        return false;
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

    private static <T> IdentityHashMap<T, Boolean> identitySet(List<T> items) {
        IdentityHashMap<T, Boolean> set = new IdentityHashMap<T, Boolean>();
        if (items != null) {
            for (T item : items) {
                set.put(item, Boolean.TRUE);
            }
        }
        return set;
    }

    private static <T> ArrayList<T> complement(List<T> all, IdentityHashMap<T, Boolean> removedSet) {
        ArrayList<T> out = new ArrayList<T>();
        for (T o : all) {
            if (!removedSet.containsKey(o)) out.add(o);
        }
        return out;
    }

    /** Bounded decision log: counts and flags only, never the recognized text. */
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
}
