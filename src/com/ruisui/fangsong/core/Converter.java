package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal conservative conversion pipeline:
 * new strokes -> spatial line -> marker filter -> recognizer (candidate zero)
 * -> strict pure-CJK + complete glyph coverage + valid stroke map
 * -> mapped cell layout -> build all glyph strokes -> transactional replace.
 * Any exception or uncertainty leaves original ink untouched.
 */
public final class Converter<T> {
    public interface StrokeAdapter<T> {
        List<Geom.Point> points(T stroke);
        int color(T stroke);
    }

    public interface GlyphFactory<T> {
        boolean hasGlyph(char ch);
        List<StrokeSpec> render(char ch, Geom.Box cell, int color) throws Exception;
        T create(StrokeSpec spec) throws Exception;
    }

    public interface Recognizer<T> {
        Recognition recognize(List<T> strokes) throws Exception;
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

    public Converter(Recognizer<T> recognizer, GlyphFactory<T> glyphFactory,
            Replacement.PageOps<T> page, StrokeAdapter<T> adapter,
            Replacement.Observer<T> observer) {
        this.recognizer = recognizer;
        this.glyphFactory = glyphFactory;
        this.page = page;
        this.adapter = adapter;
        this.observer = observer;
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
            if (rec == null || rec.text == null || rec.text.length() == 0) {
                return Outcome.skip("empty recognition", t0);
            }
            String text = rec.text;
            boolean hasCjk = false;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (Character.isWhitespace(ch)) continue;
                if (!isCjkChar(ch)) return Outcome.skip("non-CJK text", t0);
                if (!glyphFactory.hasGlyph(ch)) return Outcome.skip("missing glyph for " + ch, t0);
                hasCjk = true;
            }
            if (!hasCjk) return Outcome.skip("no CJK text", t0);

            if (rec.start == null || rec.end == null
                    || rec.start.length != text.length() || rec.end.length != text.length()) {
                return Outcome.skip("missing character/stroke map", t0);
            }

            Geom.Box[] charBoxes = new Geom.Box[text.length()];
            int lastEnd = -1;
            for (int ci = 0; ci < text.length(); ci++) {
                char ch = text.charAt(ci);
                if (Character.isWhitespace(ch)) continue;
                int s = rec.start[ci];
                int e = rec.end[ci];
                if (s < 0 || e < s || e >= candidates.size()) {
                    return Outcome.skip("bad stroke range at " + ci, t0);
                }
                if (s <= lastEnd) return Outcome.skip("overlapping stroke ranges", t0);
                ArrayList<Geom.Point> sub = new ArrayList<Geom.Point>();
                for (int k = s; k <= e; k++) sub.addAll(candidatePoints.get(k));
                Geom.Box cb;
                try {
                    cb = Geom.bbox(sub);
                } catch (IllegalArgumentException badBox) {
                    return Outcome.skip("invalid character box", t0);
                }
                if (cb.width() <= 0f && cb.height() <= 0f) {
                    return Outcome.skip("degenerate character box", t0);
                }
                charBoxes[ci] = cb;
                lastEnd = e;
            }

            Geom.Box[] cells = Geom.layoutMappedCells(text, charBoxes);
            if (cells == null) return Outcome.skip("unsafe cell layout", t0);

            int color = adapter.color(candidates.get(candidates.size() - 1));
            ArrayList<T> additions = new ArrayList<T>();
            for (int ci = 0; ci < text.length(); ci++) {
                char ch = text.charAt(ci);
                if (Character.isWhitespace(ch)) continue;
                List<StrokeSpec> specs = glyphFactory.render(ch, cells[ci], color);
                if (specs == null || specs.isEmpty()) {
                    return Outcome.skip("glyph rendered no strokes for " + ch, t0);
                }
                for (StrokeSpec spec : specs) {
                    T obj = glyphFactory.create(spec);
                    if (obj == null) throw new IllegalStateException("glyph factory returned null object");
                    additions.add(obj);
                }
            }
            if (additions.isEmpty()) return Outcome.skip("no replacement strokes", t0);

            txStarted = true;
            Replacement.Result<T> result = Replacement.replace(candidates, additions, page, observer);
            if (!result.ok) {
                return Outcome.fail(result.error, !result.rollbackComplete, t0);
            }
            return Outcome.success(text, result.removed.size(), result.added.size(), t0);
        } catch (Throwable t) {
            return Outcome.fail(Replacement.describe(t), txStarted, t0);
        }
    }

    public static boolean isCjkChar(char ch) {
        return ch >= 0x4E00 && ch <= 0x9FFF;
    }
}
