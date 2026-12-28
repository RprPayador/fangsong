package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Converts every selected stroke of one area gesture with ONE page
 * transaction. Each spatial line is planned through the normal converter
 * pipeline (on a collecting page, so nothing is written yet); the batch is
 * committed only when every selected stroke was proven convertible and the
 * union of planned originals equals the whole selection. The single final
 * Replacement.replace appends all replacement strokes first, removes all
 * originals, and raises one undo callback / undo entry. Any failure returns
 * without touching the page.
 */
public final class SelectionBatch {
    private SelectionBatch() {}

    public static final class Plan<T> {
        public final boolean ok;
        public final String error;
        public final String text;
        public final List<T> originals;
        public final List<T> additions;
        /**
         * Strokes of this line that must stay untouched (for example math
         * structure whose handwriting text reading is not trustworthy). They
         * are neither removed nor replaced, but they still count as covered.
         */
        public final List<T> kept;

        private Plan(boolean ok, String error, String text,
                List<T> originals, List<T> additions, List<T> kept) {
            this.ok = ok;
            this.error = error == null ? "" : error;
            this.text = text == null ? "" : text;
            this.originals = originals == null ? new ArrayList<T>() : originals;
            this.additions = additions == null ? new ArrayList<T>() : additions;
            this.kept = kept == null ? new ArrayList<T>() : kept;
        }

        public static <T> Plan<T> success(String text, List<T> originals, List<T> additions) {
            return new Plan<T>(true, "", text, originals, additions, null);
        }

        public static <T> Plan<T> success(String text, List<T> originals, List<T> additions,
                List<T> kept) {
            return new Plan<T>(true, "", text, originals, additions, kept);
        }

        public static <T> Plan<T> failure(String error) {
            return new Plan<T>(false, error, "", null, null, null);
        }
    }

    public interface Planner<T> {
        Plan<T> planLine(List<T> line) throws Exception;

        /**
         * Optional whole-selection plan (e.g. one 2D math group that spans
         * several spatial rows). Returning null falls back to per-line plans.
         */
        default Plan<T> planGroup(List<T> selected) throws Exception {
            return null;
        }
    }

    public static final class Result<T> {
        public final boolean ok;
        public final boolean rollbackIncomplete;
        public final String error;
        public final String text;
        public final int lines;
        public final int removed;
        public final int added;
        /** Selected strokes intentionally left untouched (proven math). */
        public final int kept;

        private Result(boolean ok, boolean rollbackIncomplete, String error, String text,
                int lines, int removed, int added, int kept) {
            this.ok = ok;
            this.rollbackIncomplete = rollbackIncomplete;
            this.error = error == null ? "" : error;
            this.text = text == null ? "" : text;
            this.lines = lines;
            this.removed = removed;
            this.added = added;
            this.kept = kept;
        }

        public static <T> Result<T> failure(String error) {
            return new Result<T>(false, false, error, "", 0, 0, 0, 0);
        }
    }

    public static <T> Result<T> convert(List<T> selected, Planner<T> planner,
            Geom.BoxOf<T> boxOf, Replacement.PageOps<T> page,
            Replacement.Observer<T> observer) {
        if (selected == null || selected.isEmpty() || planner == null || boxOf == null
                || page == null) {
            return Result.failure("invalid-selection-input");
        }
        IdentityHashMap<T, Boolean> selectedSet = new IdentityHashMap<T, Boolean>();
        for (T item : selected) {
            if (item == null) return Result.failure("null-selected-object");
            if (selectedSet.put(item, Boolean.TRUE) != null) {
                return Result.failure("duplicate-selected-object");
            }
        }
        // Whole-selection math attempt first: this keeps superscripts,
        // subscripts and fractions together instead of splitting them into
        // separate text lines.
        try {
            Plan<T> groupPlan = planner.planGroup(selected);
            if (groupPlan != null) {
                if (!groupPlan.ok) {
                    return Result.failure("group-not-convertible:" + groupPlan.error);
                }
                IdentityHashMap<T, Boolean> groupOriginals = new IdentityHashMap<T, Boolean>();
                for (T item : groupPlan.originals) {
                    if (item == null) return Result.failure("group-null-original");
                    if (!selectedSet.containsKey(item)) {
                        return Result.failure("group-foreign-original");
                    }
                    if (groupOriginals.put(item, Boolean.TRUE) != null) {
                        return Result.failure("group-duplicate-original");
                    }
                }
                IdentityHashMap<T, Boolean> groupKept = new IdentityHashMap<T, Boolean>();
                for (T item : groupPlan.kept) {
                    if (item == null) return Result.failure("group-null-kept");
                    if (!selectedSet.containsKey(item)) {
                        return Result.failure("group-foreign-kept");
                    }
                    if (groupOriginals.containsKey(item)) {
                        return Result.failure("group-kept-also-original");
                    }
                    if (groupKept.put(item, Boolean.TRUE) != null) {
                        return Result.failure("group-duplicate-kept");
                    }
                }
                if (groupOriginals.size() + groupKept.size() != selectedSet.size()) {
                    return Result.failure("group-partial-coverage");
                }
                if (groupPlan.additions == null || groupPlan.additions.isEmpty()) {
                    if (groupKept.size() == selectedSet.size()) {
                        // Whole selection is a proven math group whose HME result
                        // is not credible: keep every stroke untouched and report
                        // it as a successful protection instead of a failure.
                        return new Result<T>(true, false, "", "", 1, 0, 0, groupKept.size());
                    }
                    return Result.failure("group-empty-additions");
                }
                Replacement.Result<T> replaced;
                try {
                    replaced = Replacement.replace(groupPlan.originals, groupPlan.additions,
                            page, observer);
                } catch (Throwable t) {
                    return Result.failure("group-commit-exception:"
                            + t.getClass().getSimpleName());
                }
                if (!replaced.ok) {
                    return new Result<T>(false, !replaced.rollbackComplete, replaced.error,
                            groupPlan.text, 0, 0, 0, 0);
                }
                return new Result<T>(true, false, "", groupPlan.text, 1,
                        replaced.removed.size(), replaced.added.size(), 0);
            }
        } catch (Throwable t) {
            return Result.failure("group-exception:" + t.getClass().getSimpleName());
        }
        List<List<T>> lines;
        try {
            lines = Geom.splitSpatialGroups(selected, boxOf);
        } catch (Throwable t) {
            return Result.failure("line-grouping-failed:" + t.getClass().getSimpleName());
        }
        if (lines == null || lines.isEmpty()) return Result.failure("no-lines");
        IdentityHashMap<T, Boolean> lineCoverage = new IdentityHashMap<T, Boolean>();
        for (List<T> line : lines) {
            for (T item : line) lineCoverage.put(item, Boolean.TRUE);
        }
        if (lineCoverage.size() != selectedSet.size()) {
            return Result.failure("line-grouping-lost-strokes");
        }
        ArrayList<T> originals = new ArrayList<T>();
        ArrayList<T> additions = new ArrayList<T>();
        int keptTotal = 0;
        int keptLines = 0;
        IdentityHashMap<T, Boolean> plannedKept = new IdentityHashMap<T, Boolean>();
        IdentityHashMap<T, Boolean> plannedOriginals = new IdentityHashMap<T, Boolean>();
        StringBuilder text = new StringBuilder();
        int lineIndex = 0;
        for (List<T> line : lines) {
            Plan<T> plan;
            try {
                plan = planner.planLine(line);
            } catch (Throwable t) {
                return Result.failure("line-" + lineIndex + "-exception:"
                        + t.getClass().getSimpleName());
            }
            if (plan == null || !plan.ok) {
                return Result.failure("line-" + lineIndex + "-not-convertible:"
                        + (plan == null ? "null" : plan.error));
            }
            boolean keptOnly = (plan.originals == null || plan.originals.isEmpty())
                    && (plan.additions == null || plan.additions.isEmpty())
                    && plan.kept != null && plan.kept.size() == line.size();
            if (keptOnly) {
                // Whole line is proven math structure with no trustworthy text:
                // leave every stroke untouched but still account for coverage.
                IdentityHashMap<T, Boolean> keptSet = new IdentityHashMap<T, Boolean>();
                for (T item : plan.kept) {
                    if (item == null) return Result.failure("line-" + lineIndex + "-null-kept");
                    if (!selectedSet.containsKey(item)) {
                        return Result.failure("line-" + lineIndex + "-foreign-kept");
                    }
                    keptSet.put(item, Boolean.TRUE);
                }
                for (T item : line) {
                    if (!keptSet.containsKey(item)) {
                        return Result.failure("line-" + lineIndex + "-partial-coverage");
                    }
                }
                for (T item : plan.kept) plannedKept.put(item, Boolean.TRUE);
                keptTotal += plan.kept.size();
                keptLines++;
                lineIndex++;
                continue;
            }
            if (plan.originals == null || plan.originals.isEmpty()
                    || plan.additions == null || plan.additions.isEmpty()) {
                return Result.failure("line-" + lineIndex + "-empty-plan");
            }
            IdentityHashMap<T, Boolean> lineSet = new IdentityHashMap<T, Boolean>();
            for (T item : plan.originals) {
                if (item == null) return Result.failure("line-" + lineIndex + "-null-original");
                if (lineSet.put(item, Boolean.TRUE) != null) {
                    return Result.failure("line-" + lineIndex + "-duplicate-original");
                }
                if (!selectedSet.containsKey(item)) {
                    return Result.failure("line-" + lineIndex + "-foreign-original");
                }
                if (plannedOriginals.put(item, Boolean.TRUE) != null) {
                    return Result.failure("line-" + lineIndex + "-overlapping-original");
                }
                originals.add(item);
            }
            // Protected strokes stay on the page untouched; they must be part of
            // the selection and disjoint from the replaced originals.
            for (T item : plan.kept) {
                if (item == null) return Result.failure("line-" + lineIndex + "-null-kept");
                if (!selectedSet.containsKey(item)) {
                    return Result.failure("line-" + lineIndex + "-foreign-kept");
                }
                if (lineSet.put(item, Boolean.TRUE) != null) {
                    return Result.failure("line-" + lineIndex + "-kept-also-original");
                }
            }
            for (T item : line) {
                if (!lineSet.containsKey(item)) {
                    return Result.failure("line-" + lineIndex + "-partial-coverage");
                }
            }
            for (T item : plan.kept) plannedKept.put(item, Boolean.TRUE);
            keptTotal += plan.kept.size();
            for (T item : plan.additions) {
                if (item == null) return Result.failure("line-" + lineIndex + "-null-addition");
                additions.add(item);
            }
            if (text.length() > 0) text.append('/');
            text.append(plan.text);
            lineIndex++;
        }
        if (plannedOriginals.size() + plannedKept.size() != selectedSet.size()) {
            return Result.failure("selection-not-fully-covered");
        }
        if (originals.isEmpty() || additions.isEmpty()) {
            if (keptLines > 0 && keptTotal == selectedSet.size()) {
                // Every selected stroke is proven math structure with no
                // trustworthy text: succeed without touching the page so the
                // caller still reports the protection instead of a failure.
                return new Result<T>(true, false, "", "", lines.size(), 0, 0, keptTotal);
            }
            if (keptLines > 0) return Result.failure("nothing-convertible");
            return Result.failure("empty-transaction");
        }
        Replacement.Result<T> replaced;
        try {
            replaced = Replacement.replace(originals, additions, page, observer);
        } catch (Throwable t) {
            return Result.failure("commit-exception:" + t.getClass().getSimpleName());
        }
        if (!replaced.ok) {
            return new Result<T>(false, !replaced.rollbackComplete, replaced.error,
                    text.toString(), 0, 0, 0, 0);
        }
        return new Result<T>(true, false, "", text.toString(), lines.size(),
                replaced.removed.size(), replaced.added.size(), keptTotal);
    }
}
