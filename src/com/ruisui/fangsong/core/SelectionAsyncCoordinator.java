package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pure-Java generation-guarded coordinator for asynchronous multi-row
 * selection OCR + {@code MacBERT4CSC} refinement.
 *
 * <p>Allows Samsung HWR (which has UI-thread affinity) to run quickly on the
 * main thread per row, then executes all rows' {@code PP-OCRv5} +
 * {@code MacBERT4CSC} + {@code jieba} rescoring off the UI thread with full
 * per-row timeout budgets (zero 200ms main-thread budget starvation),
 * propagating extracted page terms from row {@code r} into rows
 * {@code r+1..N-1}, and cancelling immediately whenever the user clears
 * selection, edits ink, undoes, or switches pages.
 */
public final class SelectionAsyncCoordinator {
    private final AtomicLong generation = new AtomicLong(0L);

    public static final class RowWork<T> {
        public final int rowIndex;
        public final List<T> strokes;
        public final List<List<Geom.Point>> points;
        public final Converter.Recognition rawHwr;

        public RowWork(int rowIndex, List<T> strokes, List<List<Geom.Point>> points,
                Converter.Recognition rawHwr) {
            this.rowIndex = rowIndex;
            this.strokes = strokes == null
                    ? Collections.<T>emptyList()
                    : Collections.unmodifiableList(new ArrayList<T>(strokes));
            this.points = points == null
                    ? Collections.<List<Geom.Point>>emptyList()
                    : Collections.unmodifiableList(new ArrayList<List<Geom.Point>>(points));
            this.rawHwr = rawHwr;
        }
    }

    public static final class RowOutcome<T> {
        public final int rowIndex;
        public final List<T> strokes;
        public final List<List<Geom.Point>> points;
        public final Converter.Recognition rawHwr;
        public final Converter.Recognition refined;

        public RowOutcome(int rowIndex, List<T> strokes, List<List<Geom.Point>> points,
                Converter.Recognition rawHwr, Converter.Recognition refined) {
            this.rowIndex = rowIndex;
            this.strokes = strokes;
            this.points = points;
            this.rawHwr = rawHwr;
            this.refined = refined;
        }

        public SelectionRecognitionContext<T> toContext() {
            return new SelectionRecognitionContext<T>(
                    strokes, points, null, null, rawHwr, true, refined, true);
        }
    }

    public static final class BatchResult<T> {
        public final long generation;
        public final List<RowOutcome<T>> rows;
        public final int refinedCount;
        public final long elapsedMs;

        public BatchResult(long generation, List<RowOutcome<T>> rows,
                int refinedCount, long elapsedMs) {
            this.generation = generation;
            this.rows = rows == null
                    ? Collections.<RowOutcome<T>>emptyList()
                    : Collections.unmodifiableList(new ArrayList<RowOutcome<T>>(rows));
            this.refinedCount = refinedCount;
            this.elapsedMs = elapsedMs;
        }
    }

    public interface RowRefiner<T> {
        Converter.Recognition refineRow(RowWork<T> row, List<String> rollingPageTerms);
    }

    /** Starts a new async selection generation, invalidating any prior work. */
    public long begin() {
        return generation.incrementAndGet();
    }

    /** Invalidates any in-flight async selection refinement without starting one. */
    public long invalidate() {
        return generation.incrementAndGet();
    }

    public long currentGeneration() {
        return generation.get();
    }

    public boolean isCurrent(long expectedGeneration) {
        return expectedGeneration > 0L && generation.get() == expectedGeneration;
    }

    /**
     * Runs {@code refiner} across every row in {@code rows} sequentially on the
     * caller's background thread, checking generation cancellation before and
     * after every row and accumulating extracted terminology across rows.
     *
     * @return the completed {@link BatchResult}, or {@code null} if cancelled
     */
    public <T> BatchResult<T> refineBatch(long expectedGeneration, List<RowWork<T>> rows,
            List<String> initialPageTerms, RowRefiner<T> refiner) {
        if (!isCurrent(expectedGeneration) || rows == null || rows.isEmpty()) {
            return null;
        }
        long t0 = System.nanoTime();
        ArrayList<String> rollingTerms = new ArrayList<String>();
        if (initialPageTerms != null) {
            for (int i = 0; i < initialPageTerms.size()
                    && rollingTerms.size() < OcrProtocol.MAX_LM_PAGE_TERMS; i++) {
                String t = initialPageTerms.get(i);
                if (t != null && !t.isEmpty() && !rollingTerms.contains(t)) {
                    rollingTerms.add(t);
                }
            }
        }
        ArrayList<RowOutcome<T>> outcomes = new ArrayList<RowOutcome<T>>(rows.size());
        int refinedCount = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (!isCurrent(expectedGeneration)) return null;
            RowWork<T> row = rows.get(i);
            Converter.Recognition out = row.rawHwr;
            if (refiner != null && row.rawHwr != null && row.rawHwr.text != null
                    && !row.rawHwr.text.isEmpty() && !row.points.isEmpty()) {
                try {
                    Converter.Recognition candidate = refiner.refineRow(
                            row, Collections.unmodifiableList(new ArrayList<String>(rollingTerms)));
                    if (candidate != null) {
                        out = candidate;
                    }
                    refinedCount++;
                } catch (Throwable ignored) {
                    out = row.rawHwr;
                }
            }
            if (!isCurrent(expectedGeneration)) return null;
            if (out != null && out.extractedTerms != null) {
                for (int k = 0; k < out.extractedTerms.size()
                        && rollingTerms.size() < OcrProtocol.MAX_LM_PAGE_TERMS; k++) {
                    String term = out.extractedTerms.get(k);
                    if (term != null && term.length() >= 2 && !rollingTerms.contains(term)) {
                        rollingTerms.add(term);
                    }
                }
            }
            outcomes.add(new RowOutcome<T>(row.rowIndex, row.strokes, row.points,
                    row.rawHwr, out));
        }
        if (!isCurrent(expectedGeneration)) return null;
        long elapsedMs = Math.max(0L, (System.nanoTime() - t0) / 1000000L);
        return new BatchResult<T>(expectedGeneration, outcomes, refinedCount, elapsedMs);
    }
}
