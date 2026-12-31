package com.ruisui.fangsong.core;

import java.util.List;

/**
 * Shared pure-Java formula execution pipeline:
 * HME LaTeX recognition -> optional selection credibility gate ->
 * {@link FormulaGate#isPlausible} -> bounding box aggregation ->
 * {@link Converter.FormulaFactory#buildObjects} -> bounded failure reporting.
 */
public final class FormulaExecutionHelper<T> {
    public enum Status {
        OK,
        UNAVAILABLE,
        RECOGNIZE_ERROR,
        NOT_CREDIBLE,
        NO_COMMAND_NO_STACK,
        GATE_REJECTED,
        BOX_INVALID,
        BUILD_ERROR,
        EMPTY_OBJECTS
    }

    public static final class Prepared<T> {
        public final Status status;
        public final String reasonCode;
        public final String latex;
        public final List<T> objects;

        private Prepared(Status status, String reasonCode, String latex, List<T> objects) {
            this.status = status;
            this.reasonCode = reasonCode == null ? "" : reasonCode;
            this.latex = latex;
            this.objects = objects;
        }

        public boolean isOk() {
            return status == Status.OK;
        }

        static <T> Prepared<T> ok(String latex, List<T> objects) {
            return new Prepared<T>(Status.OK, "ok", latex, objects);
        }

        static <T> Prepared<T> fail(Status status, String reasonCode) {
            return new Prepared<T>(status, reasonCode, null, null);
        }
    }

    private final Converter.FormulaFactory<T> formula;
    private final Converter.StrokeAdapter<T> adapter;
    private final Converter.Diagnostics diagnostics;

    public FormulaExecutionHelper(Converter.FormulaFactory<T> formula,
            Converter.StrokeAdapter<T> adapter, Converter.Diagnostics diagnostics) {
        this.formula = formula;
        this.adapter = adapter;
        this.diagnostics = diagnostics;
    }

    /**
     * Runs recognition, gating, bounding-box aggregation, and object building
     * for one formula stroke group without touching the page.
     *
     * @param requireSelectionCredibility true for explicit selection formulas
     *        that also require {@link SelectionMath#isCredibleMath} and command/
     *        stack/simpleFormula evidence
     * @param emptyObjectsReportMessage when non-null, reports an
     *        {@link IllegalStateException} with this message under stage "build"
     *        if {@code buildObjects} returns null or empty
     */
    public Prepared<T> prepare(List<T> strokes, List<List<Geom.Point>> points,
            boolean requireSelectionCredibility, boolean stacked, boolean allowSimpleFormula,
            String emptyObjectsReportMessage) {
        if (formula == null || adapter == null || strokes == null || strokes.isEmpty()
                || points == null || points.isEmpty()) {
            return Prepared.fail(Status.UNAVAILABLE, "unavailable");
        }
        String latex;
        try {
            latex = formula.recognizeLatex(strokes);
        } catch (Throwable t) {
            report("recognize", t);
            return Prepared.fail(Status.RECOGNIZE_ERROR, "recognize-error");
        }
        if (requireSelectionCredibility) {
            if (!SelectionMath.isCredibleMath(latex)) {
                return Prepared.fail(Status.NOT_CREDIBLE, "not-credible");
            }
            // A plain numbered title must never become a formula: require either an
            // explicit math command, proven stacked 2D structure, or HWR math-token
            // evidence for a simple formula.
            if (!SelectionMath.hasLatexCommand(latex) && !stacked && !allowSimpleFormula) {
                return Prepared.fail(Status.NO_COMMAND_NO_STACK, "no-command-no-stack");
            }
        }
        if (!FormulaGate.isPlausible(latex, strokes.size())) {
            return Prepared.fail(Status.GATE_REJECTED, "gate-rejected");
        }
        Geom.Box box;
        try {
            box = Geom.bbox(points.get(0));
            for (int i = 1; i < points.size(); i++) {
                box.include(Geom.bbox(points.get(i)));
            }
        } catch (IllegalArgumentException bad) {
            report("box", bad);
            return Prepared.fail(Status.BOX_INVALID, "box-invalid");
        }
        List<T> objects;
        try {
            int color = adapter.color(strokes.get(strokes.size() - 1));
            objects = formula.buildObjects(latex, box, color);
        } catch (Throwable t) {
            report("build", t);
            return Prepared.fail(Status.BUILD_ERROR, "build-error");
        }
        if (objects == null || objects.isEmpty()) {
            if (emptyObjectsReportMessage != null) {
                report("build", new IllegalStateException(emptyObjectsReportMessage));
            }
            return Prepared.fail(Status.EMPTY_OBJECTS, "empty-objects");
        }
        return Prepared.ok(latex, objects);
    }

    private void report(String stage, Throwable cause) {
        if (diagnostics == null) return;
        try {
            diagnostics.onFormulaFailure(stage, cause);
        } catch (Throwable ignored) {}
    }
}
