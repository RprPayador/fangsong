package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable per-selection recognition context carried across whole-group and
 * single-row fallback planning within one explicit selection conversion.
 *
 * Callers must never retain instances beyond a single selection conversion
 * lifecycle, so host stroke references cannot leak across selections or pages.
 */
public final class SelectionRecognitionContext<T> {
    /** Type-safe single-element holder for returning an updated immutable context. */
    public static final class Slot<T> {
        public SelectionRecognitionContext<T> value;
    }

    public final List<T> validStrokes;
    public final List<List<Geom.Point>> points;
    public final SelectionMath.Structure structure;
    public final Boolean hasMathContext;
    public final Converter.Recognition rawRecognition;
    public final boolean rawRecognized;
    public final Converter.Recognition refinedRecognition;
    public final boolean refined;

    public SelectionRecognitionContext(List<T> validStrokes,
            List<List<Geom.Point>> points,
            SelectionMath.Structure structure,
            Converter.Recognition rawRecognition,
            Converter.Recognition refinedRecognition) {
        this(validStrokes, points, structure, null, rawRecognition,
                rawRecognition != null, refinedRecognition, refinedRecognition != null);
    }

    public SelectionRecognitionContext(List<T> validStrokes,
            List<List<Geom.Point>> points,
            SelectionMath.Structure structure,
            Boolean hasMathContext,
            Converter.Recognition rawRecognition,
            boolean rawRecognized,
            Converter.Recognition refinedRecognition,
            boolean refined) {
        this.validStrokes = validStrokes == null
                ? Collections.<T>emptyList()
                : Collections.unmodifiableList(new ArrayList<T>(validStrokes));
        this.points = points == null
                ? Collections.<List<Geom.Point>>emptyList()
                : Collections.unmodifiableList(new ArrayList<List<Geom.Point>>(points));
        this.structure = structure;
        this.hasMathContext = hasMathContext;
        this.rawRecognition = rawRecognition;
        this.rawRecognized = rawRecognized;
        this.refinedRecognition = refinedRecognition;
        this.refined = refined;
    }

    /**
     * Returns true iff {@code strokes} contains the exact same stroke object
     * references in the exact same order as {@link #validStrokes}.
     */
    public boolean matchesStrokes(List<T> strokes) {
        if (strokes == null || strokes.size() != validStrokes.size()) return false;
        if (validStrokes.size() != points.size()) return false;
        for (int i = 0; i < validStrokes.size(); i++) {
            if (strokes.get(i) != validStrokes.get(i)) return false;
        }
        return true;
    }

    /** Returns a copy of this context with refinement marked completed. */
    public SelectionRecognitionContext<T> withRefined(Converter.Recognition refinedRec) {
        return new SelectionRecognitionContext<T>(
                validStrokes, points, structure, hasMathContext,
                rawRecognition, rawRecognized, refinedRec, true);
    }
}
