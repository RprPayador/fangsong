package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** Host-JVM tests for the pure core (no Android framework required). */
public final class CoreTests {
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        testGestureCoordinates();
        testSpatialGroupsAndCells();
        testGlyphRendering();
        testReplacementLifecycle();
        testConverterSuccess();
        testConverterFallbacks();
        testMarkerAndSafeCall();
        testControlProtocol();
        testPageBaseline();
        testPageTracker();
        if (failed > 0) {
            System.out.println("FAILED: " + failed + " assertion(s) failed, " + passed + " passed");
            System.exit(1);
        }
        System.out.println("OK: " + passed + " assertions passed");
    }

    private static void check(boolean cond, String msg) {
        if (cond) passed++;
        else {
            failed++;
            System.out.println("FAIL: " + msg);
        }
    }

    private static void checkEq(Object actual, Object expected, String msg) {
        boolean ok = actual == null ? expected == null : actual.equals(expected);
        check(ok, msg + " (expected=" + expected + ", actual=" + actual + ")");
    }

    private static void expectIae(Runnable r, String msg) {
        try {
            r.run();
            check(false, msg + " (no exception)");
        } catch (IllegalArgumentException e) {
            passed++;
        } catch (Throwable t) {
            check(false, msg + " (wrong exception " + t + ")");
        }
    }

    // ---------- fake strokes/page for lifecycle and converter tests ----------

    static final class Stroke {
        final String id;
        final List<Geom.Point> pts;
        final int color;

        Stroke(String id, List<Geom.Point> pts, int color) {
            this.id = id;
            this.pts = pts;
            this.color = color;
        }
    }

    static final class FakePage implements Replacement.PageOps<Stroke> {
        final List<Stroke> objects = new ArrayList<Stroke>();
        final List<String> ops = new ArrayList<String>();
        final HashSet<Stroke> failRemove = new HashSet<Stroke>();
        int failAppendCall = -1;
        int appendCalls = 0;

        FakePage(Stroke... initial) {
            objects.addAll(Arrays.asList(initial));
        }

        @Override public boolean append(Stroke o) {
            int call = appendCalls++;
            ops.add("append:" + o.id);
            if (call == failAppendCall) return false;
            objects.add(o);
            return true;
        }

        @Override public boolean remove(Stroke o) {
            ops.add("remove:" + o.id);
            if (failRemove.contains(o)) return false;
            for (int i = 0; i < objects.size(); i++) {
                if (objects.get(i) == o) {
                    objects.remove(i);
                    return true;
                }
            }
            return false;
        }

        boolean sameElements(List<Stroke> expected) {
            if (objects.size() != expected.size()) return false;
            ArrayList<Stroke> copy = new ArrayList<Stroke>(objects);
            for (Stroke e : expected) {
                int idx = -1;
                for (int i = 0; i < copy.size(); i++) if (copy.get(i) == e) { idx = i; break; }
                if (idx < 0) return false;
                copy.remove(idx);
            }
            return copy.isEmpty();
        }
    }

    static final class ObserverLog implements Replacement.Observer<Stroke> {
        final List<String> events = new ArrayList<String>();
        boolean throwBefore = false;
        boolean throwCommit = false;

        @Override public void beforeRemove(List<Stroke> originals, List<Stroke> additions) throws Exception {
            events.add("before:" + originals.size() + "->" + additions.size());
            if (throwBefore) throw new Exception("before boom");
        }
        @Override public void onCommitted(List<Stroke> originals, List<Stroke> additions) {
            events.add("committed");
            if (throwCommit) throw new RuntimeException("commit boom");
        }
        @Override public void onRolledBack(List<Stroke> originals, List<Stroke> additions, boolean complete) {
            events.add("rolledBack:" + complete);
        }
    }

    static Stroke line(String id, float x1, float y1, float x2, float y2, int color) {
        return new Stroke(id, Arrays.asList(new Geom.Point(x1, y1), new Geom.Point(x2, y2)), color);
    }

    // ---------- tests ----------

    private static void testGestureCoordinates() {
        List<Geom.Point> p = Geom.parseGesturePath("150,1000;230,1000;300,1000");
        checkEq(p.size(), 3, "path point count");
        checkEq(p.get(1).x, 230f, "path x");
        checkEq(p.get(1).y, 1000f, "path y");
        List<Geom.Point> neg = Geom.parseGesturePath(" -10.5 , 20.25 ; 0,0 ");
        checkEq(neg.get(0).x, -10.5f, "negative x");
        checkEq(neg.get(0).y, 20.25f, "decimal y");

        expectIae(new Runnable() { public void run() { Geom.parseGesturePath(null); } }, "null path");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("  "); } }, "blank path");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("1,2"); } }, "single point");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("1,2;"); } }, "trailing separator");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("1,2;;3,4"); } }, "empty point");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("1,2,3;4,5,6"); } }, "three coords");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("NaN,1;2,3"); } }, "NaN");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("Infinity,1;2,3"); } }, "Infinity");
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath("1000001,0;0,0"); } }, "coord range");
        final StringBuilder huge = new StringBuilder();
        for (int i = 0; i <= Geom.MAX_PATH_POINTS; i++) {
            if (i > 0) huge.append(';');
            huge.append(i).append(",0");
        }
        expectIae(new Runnable() { public void run() { Geom.parseGesturePath(huge.toString()); } }, "too many path points");

        check(!Geom.isValidStroke(null), "null not stroke");
        check(!Geom.isValidStroke(Arrays.asList(new Geom.Point(1, 1))), "single point not stroke");
        check(!Geom.isValidStroke(Arrays.asList(new Geom.Point(1, 1), new Geom.Point(Float.NaN, 2))), "NaN point rejected");
        check(Geom.isValidStroke(p), "valid stroke accepted");

        Geom.Box b = Geom.bbox(Arrays.asList(new Geom.Point(-5, 10), new Geom.Point(65, 10)));
        checkEq(b.width(), 70f, "bbox width");
        checkEq(b.height(), 0f, "zero-height bbox");
        checkEq(b.centerX(), 30f, "bbox center x");
        expectIae(new Runnable() {
            public void run() { Geom.bbox(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(Float.NaN, 1))); }
        }, "bbox invalid points");
    }

    private static void testSpatialGroupsAndCells() {
        List<Geom.Box> boxes = Arrays.asList(
                new Geom.Box(100, 100, 200, 140),
                new Geom.Box(210, 110, 280, 150),
                new Geom.Box(100, 300, 200, 340));
        List<List<Geom.Box>> groups = Geom.splitSpatialGroups(boxes, new Geom.BoxOf<Geom.Box>() {
            public Geom.Box boxOf(Geom.Box item) { return item; }
        });
        checkEq(groups.size(), 2, "split two spatial lines");
        checkEq(groups.get(0).size(), 2, "first line stroke count");
        checkEq(groups.get(1).size(), 1, "second line stroke count");

        List<Geom.Box> horizontalSameLine = Arrays.asList(
                new Geom.Box(0, 100, 80, 100),
                new Geom.Box(10, 90, 90, 130),
                new Geom.Box(20, 110, 100, 110));
        List<List<Geom.Box>> grouped = Geom.splitSpatialGroups(horizontalSameLine, new Geom.BoxOf<Geom.Box>() {
            public Geom.Box boxOf(Geom.Box item) { return item; }
        });
        checkEq(grouped.size(), 1, "zero-height strokes stay in same line");
        List<Geom.Box> invalidBoxes = Arrays.asList(new Geom.Box(Float.NaN, 0, 10, 10), new Geom.Box(1, 1, 50, 50));
        List<List<Geom.Box>> filtered = Geom.splitSpatialGroups(invalidBoxes, new Geom.BoxOf<Geom.Box>() {
            public Geom.Box boxOf(Geom.Box item) { return item; }
        });
        checkEq(filtered.size(), 1, "invalid box skipped in grouping");
        checkEq(filtered.get(0).size(), 1, "valid box remains");

        Geom.Box[] charBoxes = new Geom.Box[]{
                new Geom.Box(100, 500, 200, 600),
                new Geom.Box(300, 520, 380, 610)};
        Geom.Box[] cells = Geom.layoutMappedCells("工工", charBoxes);
        check(cells != null && cells.length == 2, "layout produced cells");
        if (cells != null) {
            checkEq(cells[0].bottom, 610f, "shared baseline cell 0");
            checkEq(cells[1].bottom, 610f, "shared baseline cell 1");
            checkEq(cells[0].centerX(), 150f, "cell 0 center x");
            checkEq(cells[1].centerX(), 340f, "cell 1 center x");
            check(cells[0].width() >= Geom.MIN_CELL, "cell min width");
            check(Geom.validBox(cells[0]) && Geom.validBox(cells[1]), "cells valid");
        }
        check(Geom.layoutMappedCells("工工", new Geom.Box[]{new Geom.Box(0, 0, 10, 10)}) == null,
                "layout length mismatch rejected");
        check(Geom.layoutMappedCells("工", new Geom.Box[]{new Geom.Box(5, 5, 5, 5)}) == null,
                "degenerate char box rejected");
        check(Geom.layoutMappedCells("  ", new Geom.Box[]{null, null}) == null,
                "whitespace-only text rejected");
        Geom.Box[] withSpace = Geom.layoutMappedCells("工 工",
                new Geom.Box[]{new Geom.Box(100, 500, 200, 600), null, new Geom.Box(300, 520, 380, 610)});
        check(withSpace != null && withSpace[1] == null && withSpace[0] != null && withSpace[2] != null,
                "whitespace cell stays null");
    }

    private static void testGlyphRendering() {
        List<Geom.Point> glyph = Arrays.asList(
                new Geom.Point(0, 0), new Geom.Point(500, 0), new Geom.Point(1000, 500),
                new Geom.Point(500, 1000), new Geom.Point(0, 1000));
        List<List<Geom.Point>> strokes = new ArrayList<List<Geom.Point>>();
        strokes.add(glyph);
        Geom.Box cell = new Geom.Box(100, 200, 300, 400);
        List<StrokeSpec> specs = GlyphRenderer.render(strokes, cell, 0xFF123456);
        checkEq(specs.size(), 1, "one glyph stroke rendered");
        if (!specs.isEmpty()) {
            StrokeSpec s = specs.get(0);
            checkEq(s.penName, "com.samsung.android.sdk.pen.pen.preload.InkPen2", "fixed InkPen2 pen");
            checkEq(s.color, 0xFF123456, "glyph color preserved");
            checkEq(s.penSize, GlyphRenderer.glyphPenSize(cell), "glyph pen size");
            check(s.xs.length >= 2 && s.xs.length == s.ys.length, "glyph point count");
            boolean inCell = true, finite = true;
            for (int i = 0; i < s.xs.length; i++) {
                if (!Geom.finite(s.xs[i]) || !Geom.finite(s.ys[i])) finite = false;
                if (s.xs[i] < cell.left - 0.01f || s.xs[i] > cell.right + 0.01f
                        || s.ys[i] < cell.top - 0.01f || s.ys[i] > cell.bottom + 0.01f) inCell = false;
                if (i > 0 && s.timestamps[i] <= s.timestamps[i - 1]) finite = false;
                if (s.pressures[i] < 0.7f || s.pressures[i] > 1.0f) finite = false;
            }
            check(finite, "glyph coordinates/pressure/time finite and ordered");
            check(inCell, "glyph coordinates inside cell");
        }
        checkEq(GlyphRenderer.render(strokes, new Geom.Box(0, 0, 0, 0), 0).size(), 0, "zero cell rejected");
        List<List<Geom.Point>> bad = new ArrayList<List<Geom.Point>>();
        bad.add(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(Float.NaN, 2)));
        checkEq(GlyphRenderer.render(bad, cell, 0).size(), 0, "NaN glyph rejected");
        List<List<Geom.Point>> mixed = new ArrayList<List<Geom.Point>>();
        mixed.add(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(100, 100)));
        mixed.add(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(Float.POSITIVE_INFINITY, 1)));
        checkEq(GlyphRenderer.render(mixed, cell, 0).size(), 0, "malformed stroke rejects whole glyph");
        checkEq(GlyphRenderer.glyphPenSize(new Geom.Box(0, 0, 1000, 1000)), 7.5f, "pen size capped");
        checkEq(GlyphRenderer.glyphPenSize(new Geom.Box(0, 0, 10, 10)), 1.1f, "pen size floor");
        final float[] xs = new float[]{0, 10};
        StrokeSpec spec = new StrokeSpec("pen", 1, 2f, xs, new float[]{0, 10},
                new float[]{0.5f, 0.5f}, new int[]{0, 1});
        xs[0] = 999f;
        checkEq(spec.xs[0], 0f, "stroke spec defensively copies arrays");
        expectIae(new Runnable() {
            public void run() {
                new StrokeSpec("pen", 1, 2f, new float[]{0, Float.NaN}, new float[]{0, 1},
                        new float[]{0.5f, 0.5f}, new int[]{0, 1});
            }
        }, "StrokeSpec rejects NaN");
    }

    private static void testReplacementLifecycle() {
        Stroke o1 = line("o1", 100, 100, 200, 100, 3);
        Stroke o2 = line("o2", 150, 100, 150, 200, 3);
        Stroke n1 = line("n1", 110, 110, 190, 110, 3);
        Stroke n2 = line("n2", 150, 110, 150, 190, 3);
        Stroke n3 = line("n3", 120, 120, 180, 120, 3);

        FakePage page = new FakePage(o1, o2);
        ObserverLog log = new ObserverLog();
        Replacement.Result<Stroke> r = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1, n2, n3), page, log);
        check(r.ok, "replace success");
        check(r.rollbackComplete, "replace success rollbackComplete");
        checkEq(r.removed.size(), 2, "removed count");
        checkEq(r.added.size(), 3, "added count");
        checkEq(page.objects.size(), 3, "page final size");
        check(page.sameElements(Arrays.asList(n1, n2, n3)), "page contains only generated strokes");
        checkEq(page.ops.toString(), "[append:n1, append:n2, append:n3, remove:o1, remove:o2]",
                "append-first remove-later order");
        checkEq(log.events.toString(), "[before:2->3, committed]", "observer lifecycle events");
        check(o1.pts.get(0).x == 100f && o2.pts.get(0).x == 150f, "originals not mutated");
        Replacement.Result<Stroke> undo = Replacement.replace(
                page.objects, Arrays.asList(o1, o2), page, null);
        check(undo.ok && page.sameElements(Arrays.asList(o1, o2)), "undo-style transaction restores originals");

        FakePage appendFailPage = new FakePage(o1, o2);
        appendFailPage.failAppendCall = 1;
        ObserverLog appendLog = new ObserverLog();
        Replacement.Result<Stroke> af = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1, n2, n3), appendFailPage, appendLog);
        check(!af.ok, "append failure reported");
        check(af.rollbackComplete, "append failure rolled back cleanly");
        check(appendFailPage.sameElements(Arrays.asList(o1, o2)), "append failure keeps originals");
        checkEq(appendFailPage.ops.toString(),
                "[append:n1, append:n2, remove:n1]", "append failure cleanup removes appended only");
        checkEq(appendLog.events.toString(), "[before:2->3, rolledBack:true]", "append rollback observer");

        FakePage removeFailPage = new FakePage(o1, o2);
        removeFailPage.failRemove.add(o2);
        ObserverLog removeLog = new ObserverLog();
        Replacement.Result<Stroke> rf = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1, n2), removeFailPage, removeLog);
        check(!rf.ok, "remove failure reported");
        check(rf.rollbackComplete, "remove failure rolled back cleanly");
        check(removeFailPage.sameElements(Arrays.asList(o1, o2)), "remove failure restores original ink");
        checkEq(removeLog.events.toString(), "[before:2->2, rolledBack:true]", "remove rollback observer");

        FakePage cleanupFailPage = new FakePage(o1, o2);
        cleanupFailPage.failRemove.add(o1);
        cleanupFailPage.failRemove.add(n2);
        Replacement.Result<Stroke> cf = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1, n2), cleanupFailPage, null);
        check(!cf.ok, "cleanup failure reported");
        check(!cf.rollbackComplete, "incomplete rollback flagged");
        checkEq(cleanupFailPage.ops.toString(),
                "[append:n1, append:n2, remove:o1, remove:n2, remove:n1]",
                "incomplete rollback ops recorded");

        FakePage observerPage = new FakePage(o1, o2);
        ObserverLog beforeThrows = new ObserverLog();
        beforeThrows.throwBefore = true;
        Replacement.Result<Stroke> br = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1), observerPage, beforeThrows);
        check(!br.ok && observerPage.sameElements(Arrays.asList(o1, o2)), "beforeRemove exception aborts safely");
        checkEq(observerPage.ops.size(), 0, "no page ops when beforeRemove throws");

        FakePage commitPage = new FakePage(o1, o2);
        ObserverLog commitThrows = new ObserverLog();
        commitThrows.throwCommit = true;
        Replacement.Result<Stroke> cr = Replacement.replace(
                Arrays.asList(o1, o2), Arrays.asList(n1), commitPage, commitThrows);
        check(cr.ok && commitPage.sameElements(Arrays.asList(n1)), "committed observer exception does not re-mutate page");

        Replacement.Result<Stroke> invalid = Replacement.replace(
                new ArrayList<Stroke>(), Arrays.asList(n1), page, null);
        check(!invalid.ok, "empty originals rejected");
    }

    // ---------- Converter fixture ----------

    static final class Fixture {
        final List<Stroke> strokes;
        final FakePage page;
        final List<String> calls = new ArrayList<String>();
        final List<Integer> colorsSeen = new ArrayList<Integer>();
        String recText = "工";
        int[] recStart = new int[]{0};
        int[] recEnd = new int[]{2};
        boolean recThrow = false;
        boolean renderThrowOnSecond = false;
        boolean createNull = false;
        boolean hasGlyph = true;
        int renderCount = 0;
        Converter.Outcome outcome;

        Fixture(List<Stroke> strokes, int... startsEnds) {
            this.strokes = new ArrayList<Stroke>(strokes);
            this.page = new FakePage(strokes.toArray(new Stroke[0]));
            if (startsEnds != null && startsEnds.length > 0) {
                int n = startsEnds.length / 2;
                this.recStart = new int[n];
                this.recEnd = new int[n];
                for (int i = 0; i < n; i++) {
                    this.recStart[i] = startsEnds[i * 2];
                    this.recEnd[i] = startsEnds[i * 2 + 1];
                }
            }
        }

        Converter.Outcome run() {
            Converter.StrokeAdapter<Stroke> adapter = new Converter.StrokeAdapter<Stroke>() {
                @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                @Override public int color(Stroke s) { return s.color; }
            };
            Converter.Recognizer<Stroke> rec = new Converter.Recognizer<Stroke>() {
                @Override public Converter.Recognition recognize(List<Stroke> candidates) throws Exception {
                    calls.add("recognize:" + candidates.size());
                    if (recThrow) throw new IllegalStateException("recognizer failed");
                    // Verify marker/valid filtering before recognition.
                    Converter.Recognition r = new Converter.Recognition();
                    r.text = recText;
                    r.candidates = new String[]{recText};
                    r.start = recStart.clone();
                    r.end = recEnd.clone();
                    return r;
                }
            };
            Converter.GlyphFactory<Stroke> glyph = new Converter.GlyphFactory<Stroke>() {
                @Override public boolean hasGlyph(char ch) {
                    calls.add("hasGlyph:" + ch);
                    return hasGlyph;
                }
                @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color) throws Exception {
                    renderCount++;
                    calls.add("render:" + ch + ":" + color + ":" + Math.round(cell.width()));
                    if (renderThrowOnSecond && renderCount == 2) throw new IllegalStateException("render failed");
                    colorsSeen.add(color);
                    ArrayList<StrokeSpec> list = new ArrayList<StrokeSpec>();
                    list.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, 2f,
                            new float[]{cell.centerX() - 5f, cell.centerX() + 5f},
                            new float[]{cell.centerY(), cell.centerY()},
                            new float[]{0.9f, 0.9f}, new int[]{0, 8}));
                    list.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, 2f,
                            new float[]{cell.centerX(), cell.centerX()},
                            new float[]{cell.top + 2f, cell.bottom - 2f},
                            new float[]{0.9f, 0.9f}, new int[]{0, 8}));
                    return list;
                }
                @Override public Stroke create(StrokeSpec spec) {
                    calls.add("create");
                    if (createNull) return null;
                    List<Geom.Point> pts = new ArrayList<Geom.Point>();
                    for (int i = 0; i < spec.xs.length; i++) pts.add(new Geom.Point(spec.xs[i], spec.ys[i]));
                    return new Stroke("g" + calls.size(), pts, spec.color);
                }
            };
            List<String> observerEvents = new ArrayList<String>();
            Replacement.Observer<Stroke> obs = new Replacement.Observer<Stroke>() {
                @Override public void beforeRemove(List<Stroke> originals, List<Stroke> additions) {
                    observerEvents.add("before:" + originals.size() + "->" + additions.size());
                }
                @Override public void onCommitted(List<Stroke> originals, List<Stroke> additions) {
                    observerEvents.add("committed");
                }
                @Override public void onRolledBack(List<Stroke> originals, List<Stroke> additions, boolean complete) {
                    observerEvents.add("rolledBack:" + complete);
                }
            };
            Converter<Stroke> converter = new Converter<Stroke>(rec, glyph, page, adapter, obs);
            outcome = converter.convertLine(strokes);
            calls.add("pageOps:" + page.ops.size());
            return outcome;
        }
    }

    private static List<Stroke> gongStrokes() {
        return Arrays.asList(
                line("s1", 100, 100, 200, 100, 0xFF112233),
                line("s2", 150, 100, 150, 200, 0xFF112233),
                line("s3", 100, 200, 200, 200, 0xFF112233));
    }

    private static void testConverterSuccess() {
        List<Stroke> orig = gongStrokes();
        Fixture f = new Fixture(orig, 0, 2);
        f.recText = "工";
        Converter.Outcome out = f.run();
        check(out.converted, "converter success");
        checkEq(out.text, "工", "converter text");
        checkEq(out.removed, 3, "converter removed");
        checkEq(out.added, 2, "converter added");
        checkEq(f.page.objects.size(), 2, "converter page final size");
        checkEq(f.calls.get(0), "recognize:3", "recognizer receives 3 candidate strokes");
        checkEq(f.colorsSeen.size(), 1, "glyph rendered once per char");
        checkEq(f.colorsSeen.get(0), 0xFF112233, "glyph uses original color");
        checkEq(f.page.ops.toString(), "[append:g4, append:g5, remove:s1, remove:s2, remove:s3]",
                "converter append-first order");

        List<Stroke> two = Arrays.asList(
                line("a1", 50, 50, 120, 50, 0xFF00FF00),
                line("a2", 80, 50, 80, 120, 0xFF00FF00),
                line("b1", 300, 60, 370, 60, 0xFF00FF00),
                line("b2", 330, 60, 330, 130, 0xFF00FF00));
        Fixture f2 = new Fixture(two, 0, 1, 2, 3);
        f2.recText = "工工";
        Converter.Outcome out2 = f2.run();
        check(out2.converted, "two-character conversion success");
        checkEq(out2.added, 4, "two-character added strokes");
        checkEq(f2.colorsSeen.size(), 2, "two characters rendered");
    }

    private static void testConverterFallbacks() {
        List<Stroke> orig = gongStrokes();

        Fixture recThrow = new Fixture(orig, 0, 2);
        recThrow.recThrow = true;
        Converter.Outcome o1 = recThrow.run();
        check(!o1.converted && o1.failed, "recognizer exception reported");
        check(!o1.rollbackIncomplete, "recognizer exception no page mutation");
        check(recThrow.page.sameElements(orig) && recThrow.page.ops.isEmpty(), "recognizer exception keeps page");

        Fixture nonCjk = new Fixture(orig, 0, 2);
        nonCjk.recText = "ab";
        Converter.Outcome o2 = nonCjk.run();
        check(!o2.converted && !o2.failed, "non-CJK skipped");
        check(nonCjk.page.sameElements(orig) && nonCjk.page.ops.isEmpty(), "non-CJK keeps page");

        Fixture mixed = new Fixture(orig, 0, 1, 2, 2);
        mixed.recText = "工a";
        Converter.Outcome o3 = mixed.run();
        check(!o3.converted, "mixed CJK skipped in minimal version");
        check(mixed.page.sameElements(orig) && mixed.page.ops.isEmpty(), "mixed line keeps page");

        Fixture missingGlyph = new Fixture(orig, 0, 2);
        missingGlyph.recText = "工";
        missingGlyph.hasGlyph = false;
        Converter.Outcome o4 = missingGlyph.run();
        check(!o4.converted, "missing glyph skipped");
        check(missingGlyph.page.sameElements(orig) && missingGlyph.page.ops.isEmpty(), "missing glyph keeps page");

        Fixture noMap = new Fixture(orig, 0, 2);
        noMap.recStart = null;
        noMap.recEnd = null;
        Converter.Outcome o5 = noMap.run();
        check(!o5.converted, "missing stroke map skipped");
        check(noMap.page.sameElements(orig) && noMap.page.ops.isEmpty(), "missing map keeps page");

        Fixture badRange = new Fixture(orig, 0, 9);
        Converter.Outcome o6 = badRange.run();
        check(!o6.converted, "out-of-range map skipped");
        check(badRange.page.sameElements(orig) && badRange.page.ops.isEmpty(), "bad range keeps page");

        Fixture overlap = new Fixture(orig, 0, 1, 1, 2);
        overlap.recText = "工工";
        Converter.Outcome o7 = overlap.run();
        check(!o7.converted, "overlapping char ranges skipped");
        check(overlap.page.sameElements(orig) && overlap.page.ops.isEmpty(), "overlap keeps page");

        Fixture renderThrow = new Fixture(orig, 0, 1, 2, 2);
        renderThrow.recText = "工工";
        renderThrow.renderThrowOnSecond = true;
        Converter.Outcome o8 = renderThrow.run();
        check(!o8.converted && o8.failed, "glyph render exception reported");
        check(!o8.rollbackIncomplete, "render exception no page mutation");
        check(renderThrow.page.sameElements(orig) && renderThrow.page.ops.isEmpty(), "render exception keeps page");

        Fixture createNull = new Fixture(orig, 0, 2);
        createNull.createNull = true;
        Converter.Outcome o9 = createNull.run();
        check(!o9.converted && o9.failed, "null created stroke reported");
        check(createNull.page.sameElements(orig) && createNull.page.ops.isEmpty(), "null stroke keeps page");

        Fixture appendFail = new Fixture(orig, 0, 2);
        appendFail.page.failAppendCall = 1;
        Converter.Outcome o10 = appendFail.run();
        check(!o10.converted && o10.failed, "append failure reported by converter");
        check(!o10.rollbackIncomplete, "append failure rollback complete");
        check(appendFail.page.sameElements(orig), "append failure keeps original ink");

        Fixture removeFail = new Fixture(orig, 0, 2);
        removeFail.page.failRemove.add(orig.get(1));
        Converter.Outcome o11 = removeFail.run();
        check(!o11.converted && o11.failed, "remove failure reported by converter");
        check(!o11.rollbackIncomplete, "remove failure rollback complete");
        check(removeFail.page.sameElements(orig), "remove failure keeps original ink");

        Fixture nullRec = new Fixture(orig, 0, 2);
        nullRec.recText = "";
        Converter.Outcome o12 = nullRec.run();
        check(!o12.converted && !o12.failed, "empty recognition skipped");
        check(nullRec.page.sameElements(orig), "empty recognition keeps page");
    }

    private static void testMarkerAndSafeCall() {
        // A lone tiny dot is an annotation; inside a multi-stroke group it is ink.
        List<Geom.Point> dot = Arrays.asList(new Geom.Point(10, 10), new Geom.Point(10, 10));
        List<List<Geom.Point>> group1 = new ArrayList<List<Geom.Point>>();
        group1.add(dot);
        check(MarkerFilter.isAnnotation(dot, group1), "lone tiny dot filtered");

        List<Geom.Point> longLine = Arrays.asList(new Geom.Point(0, 100), new Geom.Point(600, 100));
        List<List<Geom.Point>> group2 = new ArrayList<List<Geom.Point>>();
        group2.add(longLine);
        check(MarkerFilter.isAnnotation(longLine, group2), "lone long straight line filtered");

        List<List<Geom.Point>> group3 = new ArrayList<List<Geom.Point>>();
        group3.add(dot);
        group3.add(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(100, 0)));
        group3.add(Arrays.asList(new Geom.Point(50, 0), new Geom.Point(50, 100)));
        check(!MarkerFilter.isAnnotation(dot, group3), "dot inside multi-stroke group kept");

        // Converter skips marker-only lines without calling the recognizer.
        List<Stroke> markers = Arrays.asList(
                line("dot", 10, 10, 10, 10, 0xFF000000));
        Fixture f = new Fixture(markers, 0, 0);
        Converter.Outcome out = f.run();
        check(!out.converted && !out.failed, "marker-only line skipped");
        boolean calledRecognizer = false;
        for (String c : f.calls) if (c.startsWith("recognize:")) calledRecognizer = true;
        check(!calledRecognizer, "recognizer not called for marker-only line");
        check(f.page.sameElements(markers), "marker-only page unchanged");

        // SafeCall catches all Throwable subclasses.
        check(SafeCall.run(new SafeCall.Body() {
            public void run() { }
        }), "SafeCall success");
        check(!SafeCall.run(new SafeCall.Body() {
            public void run() { throw new IllegalStateException("boom"); }
        }), "SafeCall catches RuntimeException");
        check(!SafeCall.run(new SafeCall.Body() {
            public void run() { throw new AssertionError("boom"); }
        }), "SafeCall catches Error");
        check(!SafeCall.run(null), "SafeCall null body");
    }

    private static void testControlProtocol() {
        checkEq(ControlProtocol.ACTION, "com.ruisui.fangsong.OP", "control action");
        checkEq(ControlProtocol.PERMISSION, "com.ruisui.fangsong.permission.CONTROL",
                "signature control permission name");
        check(ControlProtocol.isControlPermission(ControlProtocol.PERMISSION),
                "control permission accepted");
        check(!ControlProtocol.isControlPermission("android.permission.INTERNET"),
                "foreign permission rejected");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_STATUS), "status op allowed");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_ON), "on op allowed");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_OFF), "off op allowed");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_UNDO), "undo op allowed");
        check(!ControlProtocol.isAllowedOp(null), "null op rejected");
        check(!ControlProtocol.isAllowedOp("addstroke"), "legacy injection op rejected");
        check(!ControlProtocol.isAllowedOp("formula"), "legacy formula op rejected");
        check(!ControlProtocol.isAllowedOp("redall"), "legacy page mutation op rejected");
        checkEq(ControlProtocol.EXTRA_OP, "op", "op extra key");
        checkEq(ControlProtocol.EXTRA_AUTO, "auto", "auto extra key");
        checkEq(ControlProtocol.EXTRA_UNDO_RESULT, "undoResult", "undo result extra key");
        checkEq(ControlProtocol.RESULT_HANDLED, 1, "ordered broadcast handled result code");
        checkEq(ControlProtocol.UNDO_OK, "ok", "undo ok result");
        checkEq(ControlProtocol.UNDO_NONE, "none", "undo none result");
        checkEq(ControlProtocol.UNDO_FAILED, "failed", "undo failed result");
        check(!ControlProtocol.UNDO_OK.equals(ControlProtocol.UNDO_NONE)
                && !ControlProtocol.UNDO_NONE.equals(ControlProtocol.UNDO_FAILED),
                "undo result codes are distinct");
        checkEq(ControlProtocol.NOTES_PACKAGE, "com.samsung.android.app.notes",
                "Notes package constant");
        checkEq(ControlProtocol.NOTES_HOME_ACTIVITY,
                "com.samsung.android.app.notes.memolist.MemoListActivity",
                "Notes home component class");
        check(ControlProtocol.NOTES_HOME_ACTIVITY.endsWith(".memolist.MemoListActivity"),
                "opens normal Notes home, not editor/test note");
        check(!ControlProtocol.NOTES_HOME_ACTIVITY.contains("Composer"),
                "never targets ComposerActivity");
    }

    private static void testPageBaseline() {
        // Blank page: snapshot establishes id/baseline 0; first stroke is new.
        Object w1 = new Object();
        PageBaseline.Decision blank = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w1, "p1", 0, true);
        check(blank.pageChanged && blank.clearUndo && !blank.scheduleAuto,
                "blank page changed, clears undo, does not schedule");
        checkEq(blank.baseline, 0, "blank page baseline");
        checkEq(blank.lastSeen, 0, "blank page lastSeen");
        PageBaseline.Decision first = PageBaseline.onSnapshot(
                true, w1, "p1", blank.baseline, blank.lastSeen, w1, "p1", 1, true);
        check(!first.pageChanged, "first stroke same blank page identity");
        checkEq(first.baseline, 0, "first stroke baseline remains 0");
        checkEq(first.lastSeen, 1, "first stroke lastSeen updates to 1");
        check(first.scheduleAuto, "first stroke schedules auto conversion");
        PageBaseline.Decision repeated = PageBaseline.onSnapshot(
                true, w1, "p1", first.baseline, first.lastSeen, w1, "p1", 1, true);
        check(!repeated.scheduleAuto, "repeated same list size does not reschedule");
        PageBaseline.Decision second = PageBaseline.onSnapshot(
                true, w1, "p1", 0, 1, w1, "p1", 2, true);
        check(second.scheduleAuto && second.baseline == 0 && second.lastSeen == 2,
                "second stroke schedules with original baseline");
        PageBaseline.Decision disabled = PageBaseline.onSnapshot(
                true, w1, "p1", 0, 0, w1, "p1", 1, false);
        check(!disabled.scheduleAuto && disabled.lastSeen == 1,
                "auto-disabled first stroke tracks lastSeen without scheduling");

        // Existing note first non-empty snapshot is baseline only, never converted.
        Object w2 = new Object();
        PageBaseline.Decision existing = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w2, "p2", 5, true);
        check(existing.pageChanged && !existing.scheduleAuto,
                "existing note initial snapshot does not schedule");
        checkEq(existing.baseline, 5, "existing note baseline");
        checkEq(existing.lastSeen, 5, "existing note lastSeen");
        PageBaseline.Decision existingRepeat = PageBaseline.onSnapshot(
                true, w2, "p2", 5, 5, w2, "p2", 5, true);
        check(!existingRepeat.scheduleAuto && existingRepeat.baseline == 5,
                "existing note repeat stays baseline");
        PageBaseline.Decision existingAdd = PageBaseline.onSnapshot(
                true, w2, "p2", 5, 5, w2, "p2", 6, true);
        check(existingAdd.scheduleAuto && existingAdd.baseline == 5 && existingAdd.lastSeen == 6,
                "new stroke after existing baseline schedules");

        // Empty placeholder followed by multiple loaded strokes: safe baseline.
        Object w3 = new Object();
        PageBaseline.Decision placeholderEmpty = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w3, "p3", 0, true);
        PageBaseline.Decision loaded = PageBaseline.onSnapshot(
                true, w3, "p3", placeholderEmpty.baseline, placeholderEmpty.lastSeen, w3, "p3", 5, true);
        check(!loaded.pageChanged && !loaded.scheduleAuto,
                "empty->multi-stroke content does not schedule conversion");
        checkEq(loaded.baseline, 5, "empty->multi baseline adopts content size");
        checkEq(loaded.lastSeen, 5, "empty->multi lastSeen adopts content size");

        // Switching from existing page to another existing page: baseline only.
        Object w4 = new Object();
        PageBaseline.Decision switched = PageBaseline.onSnapshot(
                true, w3, "p3", 5, 5, w4, "p4", 8, true);
        check(switched.pageChanged && switched.clearUndo && !switched.scheduleAuto,
                "new existing page clears undo and schedules nothing");
        checkEq(switched.baseline, 8, "new existing page baseline");
        checkEq(switched.lastSeen, 8, "new existing page lastSeen");

        // Null page id: same wrapper still identifies the blank page.
        Object w5 = new Object();
        PageBaseline.Decision nullEmpty = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w5, null, 0, true);
        PageBaseline.Decision nullFirst = PageBaseline.onSnapshot(
                true, w5, null, nullEmpty.baseline, nullEmpty.lastSeen, w5, null, 1, true);
        check(!nullFirst.pageChanged && nullFirst.scheduleAuto,
                "null id same wrapper first stroke schedules");
        Object w6 = new Object();
        PageBaseline.Decision nullNewWrapper = PageBaseline.onSnapshot(
                true, w5, null, nullEmpty.baseline, nullEmpty.lastSeen, w6, null, 3, true);
        check(nullNewWrapper.pageChanged && !nullNewWrapper.scheduleAuto
                && nullNewWrapper.baseline == 3,
                "null id different wrapper is new page baseline, not auto conversion");

        // Non-null id keeps identity even if wrapper object changes.
        Object w7 = new Object();
        Object w8 = new Object();
        PageBaseline.Decision idEmpty = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w7, "same-id", 0, true);
        PageBaseline.Decision idFirst = PageBaseline.onSnapshot(
                true, w7, "same-id", idEmpty.baseline, idEmpty.lastSeen, w8, "same-id", 1, true);
        check(!idFirst.pageChanged && idFirst.scheduleAuto,
                "same id across wrapper change schedules first stroke");

        // Null id -> non-null id with same wrapper is still the same page.
        Object w9 = new Object();
        PageBaseline.Decision idMissing = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w9, null, 0, true);
        PageBaseline.Decision idAppeared = PageBaseline.onSnapshot(
                true, w9, null, idMissing.baseline, idMissing.lastSeen, w9, "later-id", 1, true);
        check(!idAppeared.pageChanged && idAppeared.scheduleAuto,
                "null->non-null id same wrapper keeps blank baseline");

        // Empty page first snapshot on a different page resets baseline to 0.
        PageBaseline.Decision newEmpty = PageBaseline.onSnapshot(
                true, w9, "later-id", 5, 5, new Object(), "new-empty", 0, true);
        check(newEmpty.pageChanged && newEmpty.clearUndo && newEmpty.baseline == 0
                && newEmpty.lastSeen == 0, "new empty page baseline 0 and clears undo");

        // Recovery from -1 baseline rebaselines without conversion.
        Object w10 = new Object();
        PageBaseline.Decision recovered = PageBaseline.onSnapshot(
                false, null, null, -1, -1, w10, "p10", 4, true);
        PageBaseline.Decision recoverSame = PageBaseline.onSnapshot(
                true, w10, "p10", -1, -1, w10, "p10", 4, true);
        check(!recoverSame.pageChanged && !recoverSame.scheduleAuto
                && recoverSame.baseline == 4 && recoverSame.lastSeen == 4,
                "-1 baseline recovers to current size without conversion");
        checkEq(recovered.baseline, 4, "initial page baseline size");

        expectIae(new Runnable() {
            public void run() {
                PageBaseline.onSnapshot(false, null, null, -1, -1, null, null, 0, true);
            }
        }, "null current page rejected");
        expectIae(new Runnable() {
            public void run() {
                PageBaseline.onSnapshot(false, null, null, -1, -1, new Object(), null, -1, true);
            }
        }, "negative size rejected");
    }

    private static PageTracker.Observation obs(Object wrapper, String id, int handle,
            PageTracker.ObjectKey... keys) {
        return new PageTracker.Observation(wrapper, id, handle, Arrays.asList(keys));
    }

    private static void testPageTracker() {
        PageTracker.ObjectKey k1 = new PageTracker.ObjectKey("obj-1", 101);
        PageTracker.ObjectKey k2 = new PageTracker.ObjectKey("obj-2", 102);
        PageTracker.ObjectKey k3 = new PageTracker.ObjectKey("obj-3", 103);

        // Two wrappers/ids that are provably the same visual page via shared object UUIDs.
        PageTracker t1 = new PageTracker();
        Object wA = new Object();
        Object wB = new Object();
        PageTracker.Decision d0 = t1.onObservation(obs(wA, "id-A", 1001), true);
        check(d0.accepted && d0.pageChanged && d0.clearUndo && !d0.scheduleAuto,
                "tracker: blank page creates group baseline 0");
        checkEq(d0.baseline, 0, "tracker: blank baseline 0");
        checkEq(d0.lastSeen, 0, "tracker: blank lastSeen 0");
        long groupA = d0.groupId;
        PageTracker.Decision d1 = t1.onObservation(obs(wB, "id-B", 2002), true);
        check(!d1.accepted && !d1.pageChanged && !d1.clearUndo,
                "tracker: other empty wrapper only recorded as candidate");
        PageTracker.Decision d2 = t1.onObservation(obs(wA, "id-A", 1001, k1), true);
        check(d2.accepted && !d2.pageChanged && d2.scheduleAuto,
                "tracker: blank page first stroke schedules without baseline reset");
        checkEq(d2.baseline, 0, "tracker: first stroke blank baseline 0");
        checkEq(d2.lastSeen, 1, "tracker: first stroke lastSeen 1");
        checkEq(d2.groupId, groupA, "tracker: first stroke same group");
        PageTracker.Decision d3 = t1.onObservation(obs(wB, "id-B", 2002), true);
        check(!d3.accepted && !d3.pageChanged && !d3.clearUndo,
                "tracker: alternating empty wrapper does not clear undo/state");
        PageTracker.Decision d4 = t1.onObservation(obs(wB, "id-B", 2002, k1, k2), true);
        check(d4.accepted && !d4.pageChanged && !d4.clearUndo,
                "tracker: second stroke on other wrapper merges same visual page");
        check(d4.reason.contains("same-visual-page:content-prefix-extension"),
                "tracker: merge reason content-prefix-extension");
        checkEq(d4.baseline, 0, "tracker: merged second stroke keeps baseline 0");
        checkEq(d4.lastSeen, 2, "tracker: merged second stroke lastSeen 2");
        check(d4.scheduleAuto, "tracker: merged second stroke resets debounce");
        checkEq(d4.groupId, groupA, "tracker: merged alias keeps group/undo");
        check(d4.activePage == wB, "tracker: active wrapper updated to current alias");
        PageTracker.Decision d5 = t1.onObservation(obs(wB, "id-B", 2002, k1, k2), true);
        check(d5.accepted && !d5.scheduleAuto && d5.groupId == groupA,
                "tracker: repeated equal snapshot does not reschedule");
        PageTracker.Decision d6 = t1.onObservation(obs(wB, "id-B", 2002, k1, k2, k3), true);
        check(d6.accepted && d6.scheduleAuto && d6.baseline == 0 && d6.lastSeen == 3
                && d6.groupId == groupA, "tracker: third stroke extends merged page");

        // Same visual page merge by native object runtime handle (ids absent/different).
        PageTracker t2 = new PageTracker();
        Object w1 = new Object();
        Object w2 = new Object();
        PageTracker.ObjectKey h1 = new PageTracker.ObjectKey(null, 42);
        PageTracker.ObjectKey h2 = new PageTracker.ObjectKey("other", 43);
        t2.onObservation(obs(w1, "p1", 11), true);
        PageTracker.Decision m1 = t2.onObservation(obs(w1, "p1", 11, h1), true);
        check(m1.scheduleAuto && m1.baseline == 0, "tracker: handle test first stroke");
        PageTracker.Decision m2 = t2.onObservation(obs(w2, "p2", 22, h1, h2), true);
        check(m2.accepted && !m2.clearUndo && m2.scheduleAuto
                && m2.reason.startsWith("same-visual-page"),
                "tracker: object runtime handle proves same visual page");
        checkEq(m2.lastSeen, 2, "tracker: handle merge lastSeen 2");

        // Empty candidate first stroke on another wrapper, then merge old wrapper.
        PageTracker t3 = new PageTracker();
        Object xA = new Object();
        Object xB = new Object();
        PageTracker.Decision e0 = t3.onObservation(obs(xA, "eA", 501), true);
        t3.onObservation(obs(xB, "eB", 502), true);
        PageTracker.Decision e1 = t3.onObservation(obs(xB, "eB", 502, k1), true);
        check(e1.accepted && e1.pageChanged && e1.clearUndo && e1.scheduleAuto
                && e1.baseline == 0 && e1.lastSeen == 1
                && e1.reason.contains("empty-candidate-first-stroke"),
                "tracker: empty candidate first stroke is new, not baseline");
        long groupB = e1.groupId;
        PageTracker.Decision e2 = t3.onObservation(obs(xA, "eA", 501, k1, k2), true);
        check(e2.accepted && !e2.pageChanged && !e2.clearUndo && e2.scheduleAuto
                && e2.baseline == 0 && e2.lastSeen == 2 && e2.groupId == groupB
                && e2.reason.startsWith("same-visual-page"),
                "tracker: alternate wrapper merges into new blank group");
        check(e0.groupId != groupB, "tracker: new group id assigned for candidate first stroke");

        // Existing note first load is baseline-only; real switch isolates and clears undo.
        PageTracker t4 = new PageTracker();
        Object ex = new Object();
        PageTracker.ObjectKey q1 = new PageTracker.ObjectKey("q-1", 701);
        PageTracker.ObjectKey q2 = new PageTracker.ObjectKey("q-2", 702);
        PageTracker.ObjectKey q3 = new PageTracker.ObjectKey("q-3", 703);
        PageTracker.Decision r0 = t4.onObservation(obs(ex, "existing", 801, q1, q2), true);
        check(r0.accepted && r0.pageChanged && r0.clearUndo && !r0.scheduleAuto
                && r0.baseline == 2 && r0.lastSeen == 2,
                "tracker: existing note first snapshot only baseline");
        PageTracker.Decision r1 = t4.onObservation(obs(ex, "existing", 801, q1, q2, q3), true);
        check(r1.accepted && !r1.pageChanged && r1.scheduleAuto
                && r1.baseline == 2 && r1.lastSeen == 3 && r1.groupId == r0.groupId,
                "tracker: new stroke on existing note schedules");
        Object other = new Object();
        PageTracker.ObjectKey z1 = new PageTracker.ObjectKey("z-1", 901);
        PageTracker.ObjectKey z2 = new PageTracker.ObjectKey("z-2", 902);
        PageTracker.Decision r2 = t4.onObservation(obs(other, "other-note", 901, z1, z2), true);
        check(r2.accepted && r2.pageChanged && r2.clearUndo && !r2.scheduleAuto
                && r2.baseline == 2 && r2.lastSeen == 2 && r2.groupId != r1.groupId,
                "tracker: different page isolates state and clears undo");
        check(r2.reason.contains("new-page-baseline"),
                "tracker: different page baseline reason");

        // Unprovable alias (different object IDs) is fail-closed: never merged/converted.
        PageTracker t5 = new PageTracker();
        Object uA = new Object();
        Object uC = new Object();
        t5.onObservation(obs(uA, "uA", 1101), true);
        PageTracker.Decision u1 = t5.onObservation(obs(uA, "uA", 1101, k1), true);
        long g = u1.groupId;
        PageTracker.ObjectKey bad1 = new PageTracker.ObjectKey("different-1", 1201);
        PageTracker.ObjectKey bad2 = new PageTracker.ObjectKey("different-2", 1202);
        PageTracker.Decision u2 = t5.onObservation(obs(uC, "uC", 1202, bad1, bad2), true);
        check(u2.accepted && u2.pageChanged && u2.clearUndo && !u2.scheduleAuto,
                "tracker: unprovable alias treated as new page baseline (fail-closed)");
        check(u2.groupId != g && u2.baseline == 2 && u2.lastSeen == 2,
                "tracker: unprovable alias isolated with baseline 2");
        check(u2.reason.contains("new-page-baseline"),
                "tracker: unprovable alias reason");

        // Empty probe from another identity keeps active page, pending timer and undo.
        PageTracker t6 = new PageTracker();
        Object pA = new Object();
        Object pB = new Object();
        t6.onObservation(obs(pA, "pA", 1301), true);
        PageTracker.Decision p1 = t6.onObservation(obs(pA, "pA", 1301, k1), true);
        PageTracker.Decision p2 = t6.onObservation(obs(pB, "pB", 1302), true);
        check(!p2.accepted && !p2.pageChanged && !p2.clearUndo,
                "tracker: different empty probe does not disturb active page");
        checkEq(p2.baseline, 0, "tracker: empty probe baseline unchanged");
        checkEq(p2.lastSeen, 1, "tracker: empty probe lastSeen unchanged");
        PageTracker.Decision p3 = t6.onObservation(obs(pA, "pA", 1301, k1, k2), true);
        check(p3.accepted && p3.scheduleAuto && p3.baseline == 0 && p3.lastSeen == 2
                && p3.groupId == p1.groupId,
                "tracker: active page continues after empty probe");

        // Empty page exposing multiple strokes at once retains protection.
        PageTracker t7 = new PageTracker();
        Object w7 = new Object();
        PageTracker.Decision s0 = t7.onObservation(obs(w7, "s0", 1401), true);
        PageTracker.Decision s1 = t7.onObservation(obs(w7, "s0", 1401, k1, k2), true);
        check(s1.accepted && !s1.pageChanged && !s1.scheduleAuto
                && s1.baseline == 2 && s1.lastSeen == 2 && s1.groupId == s0.groupId,
                "tracker: empty->multi content is baseline only");

        // Invalid object keys cannot prove same page.
        PageTracker t8 = new PageTracker();
        Object v8 = new Object();
        t8.onObservation(obs(v8, "v0", 1501), true);
        t8.onObservation(obs(v8, "v0", 1501, k1), true);
        PageTracker.ObjectKey invalid = new PageTracker.ObjectKey("", 0);
        PageTracker.Decision v8b = t8.onObservation(obs(new Object(), "v1", 1502, invalid, k2), true);
        check(v8b.pageChanged && v8b.clearUndo && !v8b.scheduleAuto && v8b.baseline == 2,
                "tracker: invalid object keys fail closed as new page");

        // Same existing content on another wrapper merges without scheduling.
        PageTracker t9 = new PageTracker();
        Object cA = new Object();
        Object cB = new Object();
        PageTracker.Decision c0 = t9.onObservation(
                obs(cA, "cA", 1601, k1, k2), true);
        PageTracker.Decision c1 = t9.onObservation(
                obs(cB, "cB", 1602, k1, k2), true);
        check(c1.accepted && !c1.pageChanged && !c1.clearUndo && !c1.scheduleAuto
                && c1.baseline == 2 && c1.lastSeen == 2 && c1.groupId == c0.groupId
                && c1.reason.contains("content-equal"),
                "tracker: equal content on another wrapper merges without conversion");

        // Empty candidate whose content cannot be proven same must not merge/convert.
        PageTracker t12 = new PageTracker();
        Object qA = new Object();
        Object qB = new Object();
        t12.onObservation(obs(qA, "qA", 1901), true);
        t12.onObservation(obs(qB, "qB", 1902), true);
        PageTracker.Decision q1st = t12.onObservation(obs(qA, "qA", 1901, k1), true);
        PageTracker.ObjectKey other1 = new PageTracker.ObjectKey("o-1", 2001);
        PageTracker.ObjectKey other2 = new PageTracker.ObjectKey("o-2", 2002);
        PageTracker.Decision qBad = t12.onObservation(obs(qB, "qB", 1902, other1, other2), true);
        check(qBad.accepted && qBad.pageChanged && qBad.clearUndo && !qBad.scheduleAuto
                && qBad.baseline == 2 && qBad.lastSeen == 2 && qBad.groupId != q1st.groupId
                && qBad.reason.contains("empty-candidate-loaded-content"),
                "tracker: unprovable candidate content becomes baseline-only new page");

        // Conflicting public ids cannot be merged even if a numeric handle collides.
        PageTracker t11 = new PageTracker();
        Object idA = new Object();
        Object idB = new Object();
        PageTracker.Decision k0 = t11.onObservation(obs(idA, "page-x", 1801, k1, k2), true);
        PageTracker.Decision k1d = t11.onObservation(obs(idB, "page-y", 1801, k2, k3), true);
        check(k1d.accepted && k1d.pageChanged && k1d.clearUndo
                && k1d.groupId != k0.groupId && !k1d.scheduleAuto,
                "tracker: conflicting page ids with same handle fail closed");
        PageTracker.ObjectKey kA = new PageTracker.ObjectKey("same-id-but-diff", 1802);
        PageTracker.ObjectKey kB = new PageTracker.ObjectKey("other-object", 1802);
        check(!kA.sameAs(kB), "tracker: conflicting object ids do not match by handle alone");

        // Baseline sync after module mutation.
        PageTracker t10 = new PageTracker();
        Object b10 = new Object();
        PageTracker.ObjectKey k4 = new PageTracker.ObjectKey("obj-4", 104);
        PageTracker.ObjectKey k5 = new PageTracker.ObjectKey("obj-5", 105);
        PageTracker.ObjectKey k6 = new PageTracker.ObjectKey("obj-6", 106);
        t10.onObservation(obs(b10, "b10", 1701), true);
        t10.onObservation(obs(b10, "b10", 1701, k1), true);
        t10.updateBaseline(5, 5);
        PageTracker.Decision b1 = t10.onObservation(
                obs(b10, "b10", 1701, k1, k2, k3, k4, k5), true);
        check(b1.accepted && !b1.pageChanged && !b1.scheduleAuto
                && b1.baseline == 5 && b1.lastSeen == 5,
                "tracker: synced baseline preserved for same-size snapshot");
        PageTracker.Decision b2 = t10.onObservation(
                obs(b10, "b10", 1701, k1, k2, k3, k4, k5, k6), true);
        check(b2.accepted && b2.baseline == 5 && b2.lastSeen == 6 && b2.scheduleAuto,
                "tracker: stroke beyond synced baseline schedules");
    }
}