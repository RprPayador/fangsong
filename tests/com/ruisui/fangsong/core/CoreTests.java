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
        testInkStyles();
        testMixedPlanner();
        testFormulaGate();
        testConverterMixed();
        testConverterFormula();
        testMappingCoverage();
        testConverterCoverage();
        testAppendBaseline();
        testObjectAddedEvents();
        testFormulaDiagnostics();
        testFormulaSizing();
        testClosedNoteLogPolicy();
        testHistoryGuard();
        testUndoReconcile();
        testHandWrittenGlyphs();
        testHandStyles();
        testHandStrokeContinuity();
        testEraserAndRemovedEvents();
        testUniformLayoutAndTypography();
        testPenWidthMatching();
        testFormulaGateV115();
        testSpatialGroupsLongPageV115();
        testFormulaPlacementV115();
        testMixedFormulaPlannerV115();
        testConverterMixedFormulaV115();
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
            checkEq(cells[0].width(), 95f, "uniform em cell 0 width");
            checkEq(cells[1].width(), 95f, "uniform em cell 1 width");
            checkEq(cells[0].height(), 95f, "uniform em cell 0 height");
            checkEq(cells[1].height(), 95f, "uniform em cell 1 height");
            checkEq(cells[0].bottom, cells[1].bottom, "shared baseline across line");
            checkEq(cells[0].top, cells[1].top, "shared top across line");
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
        boolean mixedEnabled = false;
        boolean formulaEnabled = false;
        String latex = "";
        boolean formulaBuildNull = false;
        boolean formulaBuildThrows = false;
        boolean formulaThrow = false;
        final List<String> formulaFailures = new ArrayList<String>();
        final List<Integer> formulaColors = new ArrayList<Integer>();
        final List<String> formulaBoxes = new ArrayList<String>();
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
            Converter.Diagnostics formulaDiagnostics = new Converter.Diagnostics() {
                @Override public void onFormulaFailure(String stage, Throwable cause) {
                    formulaFailures.add(stage + ":"
                            + (cause == null ? "null" : cause.getClass().getSimpleName()));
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
            Converter.FormulaFactory<Stroke> formulaFactory =
                    new Converter.FormulaFactory<Stroke>() {
                @Override public String recognizeLatex(List<Stroke> strokes) throws Exception {
                    calls.add("latex:" + strokes.size());
                    if (formulaThrow) throw new IllegalStateException("latex failed");
                    return latex;
                }
                @Override public List<Stroke> buildObjects(String value, Geom.Box box, int color)
                        throws Exception {
                    calls.add("buildFormula:" + value);
                    if (formulaBuildThrows) {
                        throw new IllegalStateException("render failed", new RuntimeException("root"));
                    }
                    formulaColors.add(color);
                    formulaBoxes.add(Math.round(box.width()) + "x" + Math.round(box.height()));
                    if (formulaBuildNull) return null;
                    ArrayList<Stroke> list = new ArrayList<Stroke>();
                    list.add(new Stroke("formula-image", Arrays.asList(
                            new Geom.Point(box.left, box.top),
                            new Geom.Point(box.right, box.bottom)), color));
                    return list;
                }
            };
            Converter<Stroke> converter = new Converter<Stroke>(rec, glyph, page, adapter, obs,
                    formulaFactory, formulaDiagnostics, mixedEnabled, formulaEnabled);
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
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_FORMULA),
                "formula toggle op allowed (gated, default off)");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_INK_STYLE), "ink style op allowed");
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_MIXED), "mixed toggle op allowed");
        check(!ControlProtocol.isAllowedOp("addstroke2"), "unknown op rejected");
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

    private static void testInkStyles() {
        List<InkStyle> all = InkStyle.all();
        checkEq(all.size(), 3, "three selectable ink styles");
        checkEq(all.get(0).key, InkStyle.KEY_STANDARD, "default style is standard");
        checkEq(InkStyle.byKey("bold").key, InkStyle.KEY_BOLD, "bold style resolvable");
        checkEq(InkStyle.byKey("pressure").key, InkStyle.KEY_PRESSURE, "pressure style resolvable");
        checkEq(InkStyle.byKey("nope").key, InkStyle.KEY_STANDARD, "unknown style falls back to standard");
        checkEq(InkStyle.byKey(null).key, InkStyle.KEY_STANDARD, "null style falls back to standard");
        check(InkStyle.isKnownKey("standard") && InkStyle.isKnownKey("bold")
                && InkStyle.isKnownKey("pressure"), "known keys accepted");
        check(!InkStyle.isKnownKey("old"), "legacy v49 old style not exposed");
        for (InkStyle style : all) {
            check(style.label != null && style.label.length() > 0, "style label: " + style.key);
            check(style.description != null && style.description.length() > 0,
                    "style description: " + style.key);
            boolean inRange = true, smooth = true;
            float prev = style.pressureAt(0f, 0.5f);
            for (int i = 0; i <= 100; i++) {
                float t = i / 100f;
                for (float vertical : new float[]{0f, 0.5f, 1f}) {
                    float p = style.pressureAt(t, vertical);
                    if (!Geom.finite(p) || p < 0.05f || p > 1.25f) inRange = false;
                }
                float mid = style.pressureAt(t, 0.5f);
                if (Math.abs(mid - prev) > 0.12f) smooth = false;
                prev = mid;
            }
            check(inRange, "style pressure within safety range: " + style.key);
            check(smooth, "style pressure envelope has no abrupt jumps: " + style.key);
            check(style.pressureAt(0.5f, 0.5f) >= style.pressureAt(0f, 0.5f),
                    "style body not lighter than entry: " + style.key);
            check(style.pressureAt(1f, 0.5f) <= style.pressureAt(0.5f, 0.5f) + 1e-6f,
                    "style exit not heavier than body: " + style.key);
            check(!Float.isNaN(style.pressureAt(Float.NaN, 0.5f)),
                    "NaN t handled: " + style.key);
            check(style.penSize(4f, 100f, 0f) <= 40f && style.penSize(4f, 100f, 0f) > 0f,
                    "pen size bounded: " + style.key);
            check(style.penSize(4f, 0f, 100f) >= style.penSize(4f, 100f, 0f),
                    "vertical not thinner than horizontal: " + style.key);
        }
        // STANDARD must reproduce the previous v105 envelope exactly.
        checkEq(InkStyle.STANDARD.pressureAt(0f, 0.5f), 0.80f, "standard start pressure unchanged");
        checkEq(InkStyle.STANDARD.pressureAt(0.5f, 0.5f), 0.96f, "standard body pressure unchanged");
        check(Math.abs(InkStyle.STANDARD.pressureAt(1f, 0.5f) - 0.7056f) < 1e-3f,
                "standard end pressure unchanged");
        checkEq(InkStyle.STANDARD.horizontalFactor, 1f, "standard width factor unchanged");
        // Styles produce different but valid strokes for the same glyph.
        List<List<Geom.Point>> glyph = new ArrayList<List<Geom.Point>>();
        glyph.add(Arrays.asList(new Geom.Point(0, 0), new Geom.Point(500, 0),
                new Geom.Point(1000, 500), new Geom.Point(500, 1000)));
        Geom.Box cell = new Geom.Box(100, 200, 300, 400);
        List<StrokeSpec> standard = GlyphRenderer.render(glyph, cell, 0xFF000000, InkStyle.STANDARD);
        List<StrokeSpec> bold = GlyphRenderer.render(glyph, cell, 0xFF000000, InkStyle.BOLD);
        List<StrokeSpec> pressure = GlyphRenderer.render(glyph, cell, 0xFF000000, InkStyle.PRESSURE);
        checkEq(standard.size(), 1, "standard render produces a stroke");
        checkEq(bold.size(), 1, "bold render produces a stroke");
        checkEq(pressure.size(), 1, "pressure render produces a stroke");
        if (!standard.isEmpty() && !bold.isEmpty() && !pressure.isEmpty()) {
            check(standard.get(0).penSize != bold.get(0).penSize
                            || standard.get(0).pressures[1] != bold.get(0).pressures[1],
                    "bold style differs from standard");
            check(pressure.get(0).pressures[1] != standard.get(0).pressures[1],
                    "pressure style differs from standard");
            for (StrokeSpec spec : new StrokeSpec[]{standard.get(0), bold.get(0), pressure.get(0)}) {
                checkEq(spec.penName, GlyphRenderer.FIXED_PEN_NAME, "styles keep InkPen2");
                check(spec.penSize > 0f && spec.penSize <= 40f, "style pen size bounded");
                for (float p : spec.pressures) {
                    check(p >= 0f && p <= 2f, "style pressure inside StrokeSpec range");
                    break;
                }
            }
        }
    }

    private static void testMixedPlanner() {
        MixedPlanner.GlyphLookup allGlyphs = new MixedPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return true; }
        };
        List<MixedPlanner.Run> runs = MixedPlanner.plan("中国ab", new int[]{0, 1, 2, 3},
                new int[]{0, 1, 2, 3}, 4, allGlyphs);
        check(runs != null && runs.size() == 1, "mixed: one CJK run planned");
        if (runs != null && !runs.isEmpty()) {
            checkEq(runs.get(0).text, "中国", "mixed: CJK run text");
            checkEq(runs.get(0).strokeStart, 0, "mixed: run stroke start");
            checkEq(runs.get(0).strokeEnd, 1, "mixed: run stroke end");
            checkEq(runs.get(0).charStart, 0, "mixed: run char start");
        }
        List<MixedPlanner.Run> twoRuns = MixedPlanner.plan("中a文", new int[]{0, 1, 2},
                new int[]{0, 1, 2}, 3, allGlyphs);
        check(twoRuns != null && twoRuns.size() == 2, "mixed: two separate CJK runs");
        if (twoRuns != null && twoRuns.size() == 2) {
            checkEq(twoRuns.get(0).text, "中", "mixed: first run text");
            checkEq(twoRuns.get(1).text, "文", "mixed: second run text");
            checkEq(twoRuns.get(1).strokeStart, 2, "mixed: second run stroke start");
        }
        check(MixedPlanner.plan("ab", new int[]{0, 1}, new int[]{0, 1}, 2, allGlyphs).isEmpty(),
                "mixed: no CJK run yields empty plan");
        check(MixedPlanner.plan("中国", new int[]{0, 1}, new int[]{1, 1}, 2, allGlyphs) == null,
                "mixed: overlapping ranges rejected");
        check(MixedPlanner.plan("中国", new int[]{0, 1}, new int[]{0, 5}, 2, allGlyphs) == null,
                "mixed: out-of-range rejected");
        check(MixedPlanner.plan("中国", new int[]{0, -1}, new int[]{0, 1}, 2, allGlyphs) == null,
                "mixed: negative start rejected");
        check(MixedPlanner.plan("中国", new int[]{0, 2}, new int[]{0, 3}, 4, allGlyphs) == null,
                "mixed: non-contiguous run rejected");
        check(MixedPlanner.plan("中国", new int[]{0}, new int[]{0}, 1, allGlyphs) == null,
                "mixed: map length mismatch rejected");
        check(MixedPlanner.plan("中国", null, null, 2, allGlyphs) == null,
                "mixed: missing map rejected");
        check(MixedPlanner.plan(null, new int[]{0}, new int[]{0}, 1, allGlyphs) == null,
                "mixed: null text rejected");
        check(MixedPlanner.plan("中国", new int[]{0, 1}, new int[]{0, 1}, 0, allGlyphs) == null,
                "mixed: zero strokes rejected");
        MixedPlanner.GlyphLookup noGlyph = new MixedPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return ch != '国'; }
        };
        check(MixedPlanner.plan("中国", new int[]{0, 1}, new int[]{0, 1}, 2, noGlyph) == null,
                "mixed: missing glyph rejects plan");
        check(MixedPlanner.hasNonCjkText("中a"), "mixed: latin detected");
        check(!MixedPlanner.hasNonCjkText("中 文"), "mixed: spaces are not non-CJK text");
        check(!MixedPlanner.hasNonCjkText("中文"), "mixed: pure CJK is not non-CJK text");
    }

    private static void testFormulaGate() {
        check(FormulaGate.isPlausible("x+1", 3), "formula: x+1 accepted");
        check(FormulaGate.isPlausible("a/b", 3), "formula: a/b accepted");
        check(FormulaGate.isPlausible("x=1", 3), "formula: x=1 accepted");
        check(FormulaGate.isPlausible("\\frac{1}{2}", 5), "formula: frac accepted");
        check(!FormulaGate.isPlausible("", 3), "formula: empty rejected");
        check(!FormulaGate.isPlausible("x", 3), "formula: single letter rejected");
        check(!FormulaGate.isPlausible("中文", 3), "formula: CJK rejected");
        check(!FormulaGate.isPlausible("ab", 3), "formula: plain word rejected");
        check(!FormulaGate.isPlausible("x+1", 0), "formula: zero strokes rejected");
        check(!FormulaGate.isPlausible("x+1", FormulaGate.MAX_STROKES + 1),
                "formula: too many strokes rejected");
        check(!FormulaGate.isPlausible("x+1\uFFFD", 3), "formula: replacement char rejected");
        check(!FormulaGate.isPlausible(null, 3), "formula: null rejected");
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < FormulaGate.MAX_LENGTH + 1; i++) huge.append('1');
        check(!FormulaGate.isPlausible(huge.toString(), 3), "formula: overlong rejected");
        check(FormulaGate.isUsableLayout(100, 40), "formula: normal layout usable");
        check(!FormulaGate.isUsableLayout(0, 40), "formula: zero width rejected");
        check(!FormulaGate.isUsableLayout(FormulaGate.MAX_BITMAP_EDGE + 1, 40),
                "formula: oversized layout rejected");
    }

    private static void testConverterMixed() {
        // "中a国": CJK runs at strokes 0 and 2; latin stroke 1 must be preserved.
        List<Stroke> orig = Arrays.asList(
                line("m1", 100, 100, 200, 100, 0xFF223344),
                line("m2", 260, 100, 330, 160, 0xFF223344),
                line("m3", 400, 100, 500, 100, 0xFF223344));
        Fixture f = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        f.recText = "中a国";
        f.mixedEnabled = true;
        Converter.Outcome out = f.run();
        check(out.converted, "mixed: conversion succeeded");
        checkEq(out.text, "中/国", "mixed: converted run text");
        checkEq(out.removed, 2, "mixed: only CJK strokes removed");
        checkEq(out.added, 4, "mixed: glyph strokes added per run");
        // One transaction: latin stroke + 4 glyph strokes remain, 2 CJK removed.
        checkEq(f.page.objects.size(), 5, "mixed: page keeps latin plus all glyph strokes");
        boolean latinKept = false;
        for (Stroke kept : f.page.objects) if ("m2".equals(kept.id)) latinKept = true;
        check(latinKept, "mixed: latin ink object still present");
        checkEq(f.page.ops.get(f.page.ops.size() - 1).startsWith("remove:") ? "single-tx" : "?",
                "single-tx", "mixed: removals happen after all appends in one transaction");
        check(!f.page.ops.contains("remove:m2"), "mixed: latin stroke never removed");

        // Mixed mode off keeps everything (v105 behaviour preserved).
        Fixture off = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        off.recText = "中a国";
        Converter.Outcome offOut = off.run();
        check(!offOut.converted && !offOut.failed, "mixed: disabled mode skips mixed line");
        check(off.page.sameElements(orig), "mixed: disabled mode keeps all ink");
        checkEq(off.page.ops.size(), 0, "mixed: disabled mode performs no page ops");

        // Unsafe map rejects the whole mixed plan.
        Fixture unsafe = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        unsafe.recText = "中a国";
        unsafe.mixedEnabled = true;
        unsafe.recEnd = new int[]{0, 1, 9};
        Converter.Outcome unsafeOut = unsafe.run();
        check(!unsafeOut.converted && !unsafeOut.failed, "mixed: unsafe map skipped");
        check(unsafe.page.sameElements(orig) && unsafe.page.ops.isEmpty(),
                "mixed: unsafe map keeps all ink");

        // Missing glyph for a CJK char rejects the plan.
        Fixture missing = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        missing.recText = "中a国";
        missing.mixedEnabled = true;
        missing.hasGlyph = false;
        Converter.Outcome missingOut = missing.run();
        check(!missingOut.converted, "mixed: missing glyph skipped");
        check(missing.page.sameElements(orig), "mixed: missing glyph keeps ink");

        // Mixed conversion failure rolls back and keeps original ink.
        Fixture fail = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        fail.recText = "中a国";
        fail.mixedEnabled = true;
        fail.page.failAppendCall = 0;
        Converter.Outcome failOut = fail.run();
        check(!failOut.converted && failOut.failed, "mixed: append failure reported");
        check(!failOut.rollbackIncomplete, "mixed: append failure rollback complete");
        check(fail.page.sameElements(orig), "mixed: append failure keeps all ink");
    }

    private static void testConverterFormula() {
        List<Stroke> strokes = Arrays.asList(
                line("f1", 100, 100, 200, 100, 0xFF334455),
                line("f2", 120, 100, 180, 200, 0xFF334455),
                line("f3", 210, 150, 260, 150, 0xFF334455));
        // Default: formula mode off, no page mutation.
        Fixture off = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        off.recText = "x+1";
        off.latex = "x+1";
        Converter.Outcome offOut = off.run();
        check(!offOut.converted && !offOut.failed, "formula: default off skips");
        check(off.page.sameElements(strokes) && off.page.ops.isEmpty(),
                "formula: default off keeps ink and no page ops");

        // Enabled: plausible latex converts through the transactional path.
        Fixture on = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        on.recText = "x+1";
        on.latex = "x+1";
        on.formulaEnabled = true;
        Converter.Outcome onOut = on.run();
        check(onOut.converted, "formula: enabled conversion succeeded");
        checkEq(onOut.text, "x+1", "formula: latex result recorded");
        checkEq(onOut.removed, 3, "formula: all source strokes removed");
        checkEq(onOut.added, 1, "formula: single image object added");
        checkEq(on.page.objects.size(), 1, "formula: page has one replacement object");
        checkEq(on.formulaColors.get(0), 0xFF334455, "formula: original colour preserved");
        check(on.formulaBoxes.get(0).equals("160x100"),
                "formula: replacement box matches ink bounds (" + on.formulaBoxes.get(0) + ")");
        checkEq(on.page.ops.toString(),
                "[append:formula-image, remove:f1, remove:f2, remove:f3]",
                "formula: append-first then remove");

        // Weak handwriting text ("I" for 1+1=2) must not block a valid HME result.
        Fixture weakHwr = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        weakHwr.recText = "I";
        weakHwr.latex = "1+1=2";
        weakHwr.formulaEnabled = true;
        Converter.Outcome weakOut = weakHwr.run();
        check(weakOut.converted, "formula: weak HWR text still reaches HME");
        checkEq(weakOut.text, "1+1=2", "formula: weak HWR latex result recorded");
        boolean hmeCalled = false;
        for (String c : weakHwr.calls) if (c.startsWith("latex:")) hmeCalled = true;
        check(hmeCalled, "formula: HME recognizer invoked despite weak HWR text");

        // Empty handwriting text must also be allowed to try HME.
        Fixture emptyHwr = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        emptyHwr.recText = "";
        emptyHwr.latex = "x=1";
        emptyHwr.formulaEnabled = true;
        Converter.Outcome emptyHwrOut = emptyHwr.run();
        check(emptyHwrOut.converted, "formula: empty HWR text still reaches HME");

        // CJK handwriting never goes through the formula path.
        Fixture cjkFormula = new Fixture(gongStrokes(), 0, 2);
        cjkFormula.recText = "工";
        cjkFormula.latex = "x+1";
        cjkFormula.formulaEnabled = true;
        cjkFormula.mixedEnabled = true;
        Converter.Outcome cjkFormulaOut = cjkFormula.run();
        check(cjkFormulaOut.converted, "formula: CJK line still uses glyph path");
        boolean latexCalledForCjk = false;
        for (String c : cjkFormula.calls) if (c.startsWith("latex:")) latexCalledForCjk = true;
        check(!latexCalledForCjk, "formula: HME never called for CJK text");

        // HME result that fails the gate keeps ink.
        Fixture badHme = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        badHme.recText = "I";
        badHme.latex = "ab";
        badHme.formulaEnabled = true;
        Converter.Outcome badHmeOut = badHme.run();
        check(!badHmeOut.converted && !badHmeOut.failed, "formula: non-math HME result skipped");
        check(badHme.page.sameElements(strokes) && badHme.page.ops.isEmpty(),
                "formula: non-math HME result keeps ink");

        // Implausible latex result is rejected.
        Fixture badLatex = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        badLatex.recText = "x+1";
        badLatex.latex = "";
        badLatex.formulaEnabled = true;
        Converter.Outcome badLatexOut = badLatex.run();
        check(!badLatexOut.converted, "formula: empty latex skipped");
        check(badLatex.page.sameElements(strokes), "formula: empty latex keeps ink");

        // Recognition exception keeps ink.
        Fixture throwLatex = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        throwLatex.recText = "x+1";
        throwLatex.formulaEnabled = true;
        throwLatex.formulaThrow = true;
        Converter.Outcome throwOut = throwLatex.run();
        check(!throwOut.converted && !throwOut.failed, "formula: recognition failure skipped");
        check(throwLatex.page.sameElements(strokes), "formula: recognition failure keeps ink");

        // Builder returning nothing keeps ink.
        Fixture nullBuild = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        nullBuild.recText = "x+1";
        nullBuild.latex = "x+1";
        nullBuild.formulaEnabled = true;
        nullBuild.formulaBuildNull = true;
        Converter.Outcome nullBuildOut = nullBuild.run();
        check(!nullBuildOut.converted && !nullBuildOut.failed, "formula: empty build skipped");
        check(nullBuild.page.sameElements(strokes), "formula: empty build keeps ink");

        // Append failure rolls back.
        Fixture appendFail = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        appendFail.recText = "x+1";
        appendFail.latex = "x+1";
        appendFail.formulaEnabled = true;
        appendFail.page.failAppendCall = 0;
        Converter.Outcome appendFailOut = appendFail.run();
        check(!appendFailOut.converted && appendFailOut.failed,
                "formula: append failure reported");
        check(!appendFailOut.rollbackIncomplete, "formula: append failure rollback complete");
        check(appendFail.page.sameElements(strokes), "formula: append failure keeps ink");

        // Pure CJK still goes through glyph conversion even with formula mode on.
        List<Stroke> cjk = gongStrokes();
        Fixture cjkFixture = new Fixture(cjk, 0, 2);
        cjkFixture.recText = "工";
        cjkFixture.formulaEnabled = true;
        Converter.Outcome cjkOut = cjkFixture.run();
        check(cjkOut.converted, "formula: CJK still uses glyph path");
        boolean latexCalled = false;
        for (String c : cjkFixture.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(!latexCalled, "formula: latex recognizer not called for CJK");
    }

    private static void testMappingCoverage() {
        check(MappingCoverage.fullCoverage(new int[]{0}, new int[]{1}, 1, 2),
                "coverage: single char covering both strokes is full");
        check(MappingCoverage.fullCoverage(new int[]{0, 1}, new int[]{0, 3}, 2, 4),
                "coverage: contiguous chars cover all strokes");
        check(!MappingCoverage.fullCoverage(new int[]{0}, new int[]{0}, 1, 2),
                "coverage: trailing unmapped stroke rejected");
        check(!MappingCoverage.fullCoverage(new int[]{1}, new int[]{1}, 1, 2),
                "coverage: leading unmapped stroke rejected");
        check(!MappingCoverage.fullCoverage(new int[]{0, 2}, new int[]{0, 2}, 2, 4),
                "coverage: hole between ranges rejected");
        check(!MappingCoverage.fullCoverage(new int[]{0, 1}, new int[]{1, 1}, 2, 2),
                "coverage: overlapping ranges rejected");
        check(!MappingCoverage.fullCoverage(new int[]{0}, new int[]{5}, 1, 2),
                "coverage: out-of-range end rejected");
        check(!MappingCoverage.fullCoverage(new int[]{-1}, new int[]{0}, 1, 2),
                "coverage: negative start rejected");
        check(!MappingCoverage.fullCoverage(new int[]{0}, new int[]{0}, 2, 2),
                "coverage: map length mismatch rejected");
        check(!MappingCoverage.fullCoverage(null, null, 1, 2), "coverage: null map rejected");
        check(!MappingCoverage.fullCoverage(new int[]{0}, new int[]{0}, 1, 0),
                "coverage: zero strokes rejected");
        checkEq(MappingCoverage.firstStroke(new int[]{3, 1}), 1, "coverage: first stroke found");
        checkEq(MappingCoverage.firstStroke(new int[]{-1}), -1, "coverage: no stroke found");
    }

    private static void testConverterCoverage() {
        // Pure-CJK text "八" whose map only covers stroke 0; a trailing Latin
        // stroke must never be deleted.
        List<Stroke> orig = Arrays.asList(
                line("c1", 100, 100, 200, 180, 0xFF445566),
                line("c2", 260, 120, 320, 160, 0xFF445566));
        Fixture off = new Fixture(orig, 0, 0);
        off.recText = "八";
        Converter.Outcome offOut = off.run();
        check(!offOut.converted && !offOut.failed,
                "coverage: partial CJK map skipped when mixed off");
        check(off.page.sameElements(orig) && off.page.ops.isEmpty(),
                "coverage: partial CJK map keeps all ink when mixed off");

        Fixture on = new Fixture(orig, 0, 0);
        on.recText = "八";
        on.mixedEnabled = true;
        Converter.Outcome onOut = on.run();
        check(onOut.converted, "coverage: mixed on converts only the mapped run");
        checkEq(onOut.removed, 1, "coverage: only mapped CJK stroke removed");
        boolean trailingKept = false;
        for (Stroke kept : on.page.objects) if ("c2".equals(kept.id)) trailingKept = true;
        check(trailingKept, "coverage: trailing unmapped stroke preserved");
        check(!on.page.ops.contains("remove:c2"),
                "coverage: trailing stroke never removed");

        // Full coverage still converts as before.
        Fixture full = new Fixture(orig, 0, 1);
        full.recText = "八";
        Converter.Outcome fullOut = full.run();
        check(fullOut.converted && fullOut.removed == 2,
                "coverage: full CJK coverage converts whole line");
    }

    private static void testAppendBaseline() {
        // Fresh blank page: first appendObject lands at index 0 => baseline 0.
        PageTracker t = new PageTracker();
        Object page = new Object();
        PageTracker.Decision first = t.onUserAppend(page, "new-page", 501, 0, 1, true);
        check(first.accepted && first.pageChanged && first.clearUndo && first.scheduleAuto,
                "append: blank page first stroke schedules");
        checkEq(first.baseline, 0, "append: blank page baseline 0");
        checkEq(first.lastSeen, 1, "append: blank page lastSeen 1");
        PageTracker.Decision second = t.onUserAppend(page, "new-page", 501, 1, 2, true);
        check(second.accepted && !second.pageChanged && second.scheduleAuto,
                "append: second stroke reschedules debounce");
        checkEq(second.baseline, 0, "append: baseline stays 0 for second stroke");
        checkEq(second.lastSeen, 2, "append: lastSeen 2");
        checkEq(second.groupId, first.groupId, "append: same page keeps group id");

        // getObjectList snapshot after the appends must not treat them as old content.
        PageTracker.ObjectKey k1 = new PageTracker.ObjectKey("o1", 11);
        PageTracker.ObjectKey k2 = new PageTracker.ObjectKey("o2", 12);
        PageTracker.Decision snap = t.onObservation(
                new PageTracker.Observation(page, "new-page", 501, Arrays.asList(k1, k2)), true);
        check(snap.accepted && !snap.pageChanged, "append: snapshot keeps page");
        checkEq(snap.baseline, 0, "append: authoritative baseline survives snapshot");
        checkEq(snap.lastSeen, 2, "append: snapshot lastSeen 2");
        check(!snap.scheduleAuto,
                "append: equal-size snapshot does not re-arm the pending debounce");

        // Existing note: first added stroke keeps all old objects out of range.
        PageTracker t2 = new PageTracker();
        Object oldPage = new Object();
        PageTracker.Decision appendOnOld = t2.onUserAppend(oldPage, "old-note", 601, 6, 7, true);
        check(appendOnOld.accepted && appendOnOld.pageChanged && appendOnOld.scheduleAuto,
                "append: existing note append schedules");
        checkEq(appendOnOld.baseline, 6, "append: existing note baseline = old object count");
        checkEq(appendOnOld.lastSeen, 7, "append: existing note lastSeen 7");
        PageTracker.Decision appendOnOld2 = t2.onUserAppend(oldPage, "old-note", 601, 7, 8, true);
        checkEq(appendOnOld2.baseline, 6, "append: existing note baseline unchanged");
        checkEq(appendOnOld2.lastSeen, 8, "append: existing note second append");

        // A cold-start first snapshot on an existing note stays baseline-only.
        PageTracker t3 = new PageTracker();
        PageTracker.Decision cold = t3.onObservation(new PageTracker.Observation(
                new Object(), "cold-note", 701, Arrays.asList(k1, k2)), true);
        check(cold.pageChanged && !cold.scheduleAuto && cold.baseline == 2,
                "append: cold existing note first snapshot is baseline only");
        // Existing note already loaded with 2 objects; the next user append has
        // index 2 and must convert only that new stroke.
        PageTracker t4 = new PageTracker();
        Object coldPage = new Object();
        t4.onObservation(new PageTracker.Observation(
                coldPage, "cold-note", 701, Arrays.asList(k1, k2)), true);
        PageTracker.Decision coldAppend = t4.onUserAppend(coldPage, "cold-note", 701, 2, 3, true);
        check(!coldAppend.pageChanged && coldAppend.scheduleAuto && coldAppend.baseline == 2,
                "append: existing note append keeps old objects as baseline");

        // Module's own writes are ignored by the caller (modifying flag), and an
        // unusable index fails closed.
        PageTracker.Decision bad = t.onUserAppend(page, "new-page", 501, 5, 3, true);
        check(!bad.accepted && !bad.scheduleAuto, "append: unusable index ignored");
        expectIae(new Runnable() {
            public void run() {
                new PageTracker().onUserAppend(null, "x", 1, 0, 1, true);
            }
        }, "append: null wrapper rejected");
    }

    private static void testObjectAddedEvents() {
        PageTracker.ObjectKey k1 = new PageTracker.ObjectKey("e1", 21);
        PageTracker.ObjectKey k2 = new PageTracker.ObjectKey("e2", 22);

        // Blank page: listener reports 1 added object, page now has 1.
        PageTracker t = new PageTracker();
        Object page = new Object();
        PageTracker.Decision first = t.onObjectAddedEvent(
                page, "listener-page", 900, 1, 1, PageTracker.HISTORY_COMMIT, true);
        check(first.accepted && first.pageChanged && first.scheduleAuto,
                "listener: blank page first stroke schedules");
        checkEq(first.baseline, 0, "listener: blank page baseline 0");
        checkEq(first.lastSeen, 1, "listener: blank page lastSeen 1");
        PageTracker.Decision second = t.onObjectAddedEvent(
                page, "listener-page", 900, 1, 2, PageTracker.HISTORY_COMMIT, true);
        check(second.accepted && !second.pageChanged && second.scheduleAuto,
                "listener: second stroke reschedules");
        checkEq(second.baseline, 0, "listener: baseline stays 0");
        checkEq(second.lastSeen, 2, "listener: lastSeen 2");
        checkEq(second.groupId, first.groupId, "listener: same group id");

        // Existing note: 6 objects, one new stroke -> baseline 6.
        PageTracker t2 = new PageTracker();
        Object oldPage = new Object();
        PageTracker.Decision oldAdd = t2.onObjectAddedEvent(
                oldPage, "old-note", 901, 1, 7, PageTracker.HISTORY_COMMIT, true);
        check(oldAdd.pageChanged && oldAdd.scheduleAuto,
                "listener: existing note append schedules");
        checkEq(oldAdd.baseline, 6, "listener: existing note baseline 6");
        checkEq(oldAdd.lastSeen, 7, "listener: existing note lastSeen 7");
        PageTracker.Decision oldAdd2 = t2.onObjectAddedEvent(
                oldPage, "old-note", 901, 1, 8, PageTracker.HISTORY_COMMIT, true);
        checkEq(oldAdd2.baseline, 6, "listener: existing note baseline unchanged");
        checkEq(oldAdd2.lastSeen, 8, "listener: existing note second append");

        // Multi-object submit (paste/redo batch) keeps the range exact.
        PageTracker t3 = new PageTracker();
        Object batchPage = new Object();
        PageTracker.Decision batch = t3.onObjectAddedEvent(
                batchPage, "batch", 902, 3, 13, PageTracker.HISTORY_SUBMIT, true);
        check(batch.accepted && batch.baseline == 10 && batch.lastSeen == 13,
                "listener: multi-object submit keeps exact range");

        // Undo / redo / remove must never arm conversion or move baseline.
        PageTracker t4 = new PageTracker();
        Object undoPage = new Object();
        PageTracker.Decision base = t4.onObjectAddedEvent(
                undoPage, "undo-page", 903, 1, 1, PageTracker.HISTORY_COMMIT, true);
        check(base.baseline == 0, "listener: setup baseline 0");
        int baselineBefore = t4.currentBaseline();
        int lastSeenBefore = t4.currentLastSeen();
        for (int type : new int[]{PageTracker.HISTORY_UNDO, PageTracker.HISTORY_REDO,
                PageTracker.HISTORY_REMOVE, -1}) {
            PageTracker.Decision ignored = t4.onObjectAddedEvent(
                    undoPage, "undo-page", 903, 1, 1, type, true);
            check(!ignored.accepted && !ignored.scheduleAuto,
                    "listener: history event " + type + " ignored");
        }
        checkEq(t4.currentBaseline(), baselineBefore,
                "listener: ignored events keep baseline");
        checkEq(t4.currentLastSeen(), lastSeenBefore,
                "listener: ignored events keep lastSeen");
        check(!PageTracker.isUserAddEvent(PageTracker.HISTORY_UNDO)
                && !PageTracker.isUserAddEvent(PageTracker.HISTORY_REDO)
                && !PageTracker.isUserAddEvent(PageTracker.HISTORY_REMOVE)
                && PageTracker.isUserAddEvent(PageTracker.HISTORY_COMMIT)
                && PageTracker.isUserAddEvent(PageTracker.HISTORY_SUBMIT),
                "listener: only commit/submit are user additions");

        // Unusable counts fail closed.
        check(!t.onObjectAddedEvent(page, "listener-page", 900, 0, 2,
                PageTracker.HISTORY_COMMIT, true).accepted,
                "listener: zero added count ignored");
        check(!t.onObjectAddedEvent(page, "listener-page", 900, 3, 2,
                PageTracker.HISTORY_COMMIT, true).accepted,
                "listener: added greater than total ignored");
        expectIae(new Runnable() {
            public void run() {
                new PageTracker().onObjectAddedEvent(null, "x", 1, 1, 1,
                        PageTracker.HISTORY_COMMIT, true);
            }
        }, "listener: null wrapper rejected");

        // After an authoritative listener baseline, a large snapshot must not be
        // mistaken for freshly loaded existing content.
        PageTracker t5 = new PageTracker();
        Object listenPage = new Object();
        t5.onObjectAddedEvent(listenPage, "listen-page", 904, 1, 1,
                PageTracker.HISTORY_COMMIT, true);
        PageTracker.Decision snap = t5.onObservation(new PageTracker.Observation(
                listenPage, "listen-page", 904, Arrays.asList(k1, k2)), true);
        check(snap.accepted && !snap.pageChanged && snap.scheduleAuto,
                "listener: authoritative baseline survives a bigger snapshot");
        checkEq(snap.baseline, 0, "listener: authoritative baseline stays 0");
        checkEq(snap.lastSeen, 2, "listener: snapshot lastSeen 2");

        // v107 append hook never firing: the listener path alone still gives the
        // blank page baseline 0 and the existing-note baseline.
        PageTracker t6 = new PageTracker();
        Object coldPage = new Object();
        PageTracker.Decision coldBlank = t6.onObjectAddedEvent(
                coldPage, "cold-blank", 905, 1, 1, PageTracker.HISTORY_COMMIT, true);
        check(coldBlank.baseline == 0 && coldBlank.scheduleAuto,
                "listener: cold blank page without append hook still converts");
        PageTracker t7 = new PageTracker();
        Object coldOld = new Object();
        PageTracker.Decision coldOldAdd = t7.onObjectAddedEvent(
                coldOld, "cold-old", 906, 1, 11, PageTracker.HISTORY_COMMIT, true);
        check(coldOldAdd.baseline == 10 && coldOldAdd.scheduleAuto,
                "listener: cold old note without append hook only converts new stroke");

        // Fail-closed when nothing proves the page: first non-empty snapshot
        // stays baseline-only even with the listener path available.
        PageTracker t8 = new PageTracker();
        PageTracker.Decision unproven = t8.onObservation(new PageTracker.Observation(
                new Object(), "unproven", 907, Arrays.asList(k1, k2, k2)), true);
        check(unproven.pageChanged && !unproven.scheduleAuto && unproven.baseline == 3,
                "listener: unproven first snapshot stays baseline-only");
    }

    private static void testFormulaDiagnostics() {
        List<Stroke> strokes = Arrays.asList(
                line("d1", 100, 100, 200, 100, 0xFF445566),
                line("d2", 120, 100, 180, 200, 0xFF445566),
                line("d3", 210, 150, 260, 150, 0xFF445566));

        // Recognition failure is reported with a stage and keeps the ink.
        Fixture recog = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        recog.recText = "+1=\\";
        recog.formulaEnabled = true;
        recog.formulaThrow = true;
        Converter.Outcome recogOut = recog.run();
        check(!recogOut.converted && !recogOut.failed, "formula diag: recognition failure skipped");
        checkEq(recog.formulaFailures.size(), 1, "formula diag: recognition failure reported once");
        check(recog.formulaFailures.get(0).startsWith("recognize:"),
                "formula diag: recognize stage recorded (" + recog.formulaFailures + ")");
        check(recog.page.sameElements(strokes), "formula diag: recognition failure keeps ink");

        // Build failure (render/create) is reported with the build stage.
        Fixture build = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        build.recText = "+1=\\";
        build.latex = "+1=1";
        build.formulaEnabled = true;
        build.formulaBuildThrows = true;
        Converter.Outcome buildOut = build.run();
        check(!buildOut.converted && !buildOut.failed, "formula diag: build failure skipped");
        checkEq(build.formulaFailures.size(), 1, "formula diag: build failure reported once");
        check(build.formulaFailures.get(0).startsWith("build:"),
                "formula diag: build stage recorded (" + build.formulaFailures + ")");
        check(build.page.sameElements(strokes), "formula diag: build failure keeps ink");

        // Empty object list is also reported as a build failure.
        Fixture empty = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        empty.recText = "+1=\\";
        empty.latex = "+1=1";
        empty.formulaEnabled = true;
        empty.formulaBuildNull = true;
        Converter.Outcome emptyOut = empty.run();
        check(!emptyOut.converted, "formula diag: empty build skipped");
        checkEq(empty.formulaFailures.size(), 1, "formula diag: empty build reported");
        check(empty.formulaFailures.get(0).startsWith("build:"),
                "formula diag: empty build stage recorded");

        // Successful conversion reports nothing.
        Fixture ok = new Fixture(strokes, 0, 0, 1, 1, 2, 2);
        ok.recText = "+1=\\";
        ok.latex = "+1=1";
        ok.formulaEnabled = true;
        Converter.Outcome okOut = ok.run();
        check(okOut.converted, "formula diag: successful conversion still works");
        checkEq(ok.formulaFailures.size(), 0, "formula diag: no failure reported on success");

        // Non-formula paths never report formula failures.
        Fixture cjk = new Fixture(gongStrokes(), 0, 2);
        cjk.recText = "工";
        cjk.run();
        checkEq(cjk.formulaFailures.size(), 0, "formula diag: CJK path reports nothing");
    }

    private static void testFormulaSizing() {
        // v109 bug: font came from the ink WIDTH, so a 12430px-wide line got
        // font 1188 and an 8078x2023 layout that FormulaGate then rejected.
        float wide = FormulaSizing.fontSize(12430f, 180f);
        check(wide <= FormulaSizing.MAX_FONT, "sizing: wide box font stays bounded");
        check(Math.abs(wide - 117f) < 0.01f, "sizing: wide box font derives from height only");
        check(FormulaSizing.fontSize(12430f, 180f) == FormulaSizing.fontSize(200f, 180f),
                "sizing: font is independent of ink width");
        checkEq(FormulaSizing.fontSize(100f, 20f), FormulaSizing.MIN_FONT,
                "sizing: tiny box clamped to minimum");
        checkEq(FormulaSizing.fontSize(100f, 100000f), FormulaSizing.MAX_FONT,
                "sizing: huge box clamped to maximum");
        checkEq(FormulaSizing.fontSize(100f, 400f), 160f, "sizing: normal height capped at 160");
        checkEq(FormulaSizing.fontSize(100f, 200f), 130f, "sizing: height ratio applied");
        checkEq(FormulaSizing.fontSize(Float.NaN, Float.NaN), FormulaSizing.MIN_FONT,
                "sizing: NaN box falls back to minimum");

        // Quadratic blow-up guard: with a height-driven font the same formula
        // layout must not scale with the square of the ink width.
        int layoutWide = (int) (2000f * (wide / FormulaSizing.MAX_FONT));
        check(layoutWide < FormulaGate.MAX_BITMAP_EDGE,
                "sizing: wide formula layout stays under the bitmap edge limit");
        check(FormulaSizing.isSaneFor(12430f, 180f, 4000, 900),
                "sizing: 4000x900 layout accepted for a wide box");
        check(!FormulaSizing.isSaneFor(12430f, 180f, 8078, 2023),
                "sizing: v109 8078x2023 layout still rejected by the gate");
        check(!FormulaSizing.isSaneFor(12430f, 180f, 0, 900),
                "sizing: zero-width layout rejected");
        check(!FormulaSizing.isSaneFor(12430f, 180f, 4097, 900),
                "sizing: over-limit width rejected");

        // The old width-driven formula would have produced an absurd font.
        float oldStyle = Math.max(36f, Math.max(12430f, 180f) * 0.65f);
        check(oldStyle > FormulaSizing.MAX_FONT * 5f,
                "sizing: old width-driven font was far beyond the new cap");
        check(FormulaSizing.fontSize(12430f, 180f) < oldStyle / 5f,
                "sizing: new font is far below the old width-driven value");
    }

    private static void testClosedNoteLogPolicy() {
        ClosedNoteLogPolicy policy = new ClosedNoteLogPolicy(4, 10);
        check(policy.shouldLog(1), "log policy: first closed note logged once");
        check(!policy.shouldLog(2), "log policy: second closed note silent");
        check(!policy.shouldLog(3), "log policy: third closed note silent");
        check(policy.shouldLog(4), "log policy: summary at the report interval");
        check(!policy.shouldLog(5), "log policy: after summary silent again");
        check(policy.shouldLog(8), "log policy: next summary at 8");
        check(!policy.shouldLog(9), "log policy: 9 silent");
        check(policy.shouldLog(10), "log policy: limit line logged once");
        check(!policy.shouldLog(10), "log policy: limit line not repeated");
        check(!policy.shouldLog(11), "log policy: beyond limit silent");
        check(!policy.shouldLog(0), "log policy: zero count ignored");

        // A long session must produce a bounded number of lines.
        ClosedNoteLogPolicy longRun = new ClosedNoteLogPolicy(64, 64);
        int lines = 0;
        for (int i = 1; i <= 64; i++) if (longRun.shouldLog(i)) lines++;
        checkEq(lines, 2, "log policy: 64 closed notes produce 2 lines (first + limit)");
        for (int i = 65; i <= 500; i++) {
            if (longRun.shouldLog(i)) lines++;
        }
        checkEq(lines, 2, "log policy: further closed notes add no lines");
        check(longRun.loggedCount() <= 2, "log policy: logged counter stays bounded");
    }

    private static void testHistoryGuard() {
        HistoryGuard guard = new HistoryGuard();
        check(!guard.isSuppressed(), "history: not suppressed initially");
        check(HistoryGuard.isHistoryEvent(PageTracker.HISTORY_UNDO)
                && HistoryGuard.isHistoryEvent(PageTracker.HISTORY_REDO)
                && HistoryGuard.isHistoryEvent(PageTracker.HISTORY_REMOVE),
                "history: undo/redo/remove are history events");
        check(!HistoryGuard.isHistoryEvent(PageTracker.HISTORY_COMMIT)
                && !HistoryGuard.isHistoryEvent(PageTracker.HISTORY_SUBMIT),
                "history: commit/submit are user additions");

        // Native undo after a module transaction: suppress, keep baseline.
        guard.onHistoryEvent(PageTracker.HISTORY_UNDO, 7L);
        check(guard.isSuppressed() && guard.isSuppressedFor(7L),
                "history: native undo suppresses the current group");
        check(!guard.isSuppressedFor(8L),
                "history: suppression is scoped to the observed group");
        checkEq(guard.historyEventCount(), 1, "history: one event counted");

        // Redo/remove keep suppression.
        guard.onHistoryEvent(PageTracker.HISTORY_REDO, 7L);
        guard.onHistoryEvent(PageTracker.HISTORY_REMOVE, 7L);
        check(guard.isSuppressed() && guard.isSuppressedFor(7L),
                "history: redo/remove keep suppression");
        checkEq(guard.historyEventCount(), 3, "history: three events counted");

        // A genuine user addition ends suppression so new ink converts again.
        guard.onUserAdd(7L);
        check(!guard.isSuppressed(), "history: user add ends suppression");
        guard.onHistoryEvent(PageTracker.HISTORY_UNDO, 7L);
        guard.onUserAdd(9L);
        check(guard.isSuppressed(),
                "history: user add on another group keeps suppression");

        guard.reset();
        check(!guard.isSuppressed(), "history: reset clears suppression");
    }

    private static void testUndoReconcile() {
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 5L, 5L, false, true),
                UndoReconcile.Action.DROP,
                "undo reconcile: native undo restored originals drops the entry");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 5L, 5L, true, false),
                UndoReconcile.Action.KEEP,
                "undo reconcile: added objects still present keeps the entry");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 5L, 5L, false, false),
                UndoReconcile.Action.KEEP,
                "undo reconcile: unproven restore keeps the entry (fail-closed)");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_REDO, 5L, 5L, false, true),
                UndoReconcile.Action.KEEP,
                "undo reconcile: redo never drops the entry");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_REMOVE, 5L, 5L, false, true),
                UndoReconcile.Action.DROP,
                "undo reconcile: native remove of added objects drops the entry");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 5L, 6L, false, true),
                UndoReconcile.Action.CLEAR,
                "undo reconcile: different page group clears stale entries");
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 0L, 6L, false, true),
                UndoReconcile.Action.CLEAR,
                "undo reconcile: unknown group clears stale entries");
        // A second identical decision after DROP is not possible because the
        // caller removes the entry; verify the pure function is idempotent.
        checkEq(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 5L, 5L, false, true),
                UndoReconcile.Action.DROP,
                "undo reconcile: decision is pure/idempotent");

        // PageTracker.forceBaseline keeps restored content out of conversion.
        PageTracker tracker = new PageTracker();
        Object page = new Object();
        tracker.onObjectAddedEvent(page, "p", 11, 1, 1, PageTracker.HISTORY_COMMIT, true);
        checkEq(tracker.currentBaseline(), 0, "force baseline: setup baseline 0");
        PageTracker.Decision adopted = tracker.forceBaseline(page, "p", 11, 5, "history-1");
        check(adopted.accepted && !adopted.scheduleAuto,
                "force baseline: restored content never schedules conversion");
        checkEq(adopted.baseline, 5, "force baseline: restored size becomes baseline");
        checkEq(adopted.lastSeen, 5, "force baseline: lastSeen follows restored size");
        check(tracker.matchesActivePage(page, "p", 11), "force baseline: identity preserved");
        PageTracker.Decision next = tracker.onObjectAddedEvent(
                page, "p", 11, 1, 6, PageTracker.HISTORY_COMMIT, true);
        check(next.scheduleAuto && next.baseline == 5 && next.lastSeen == 6,
                "force baseline: later real user stroke only converts the new one");
        PageTracker.Decision snapshot = tracker.onObservation(new PageTracker.Observation(
                page, "p", 11, Arrays.asList(new PageTracker.ObjectKey("a", 1),
                        new PageTracker.ObjectKey("b", 2))), true);
        check(!snapshot.scheduleAuto && snapshot.baseline == 5,
                "force baseline: snapshot after restore never re-converts");
        check(!tracker.matchesActivePage(new Object(), "other", 12),
                "force baseline: different identity is not the active page");
    }

    private static void testHandWrittenGlyphs() {
        // The four target characters plus 八/中 must be hand-authored strokes,
        // not font skeleton fragments (手 had 13, 转 28 before this fix).
        int[] expected = {4, 5, 8, 6, 7, 2, 4};
        String text = HandWrittenGlyphs.text();
        for (int i = 0; i < expected.length; i++) {
            char ch = text.charAt(i);
            check(HandWrittenGlyphs.has(ch), "hand glyph present: " + ch);
            checkEq(HandWrittenGlyphs.logicalStrokeCount(ch), expected[i],
                    "hand glyph logical stroke count: " + ch);
            List<List<Geom.Point>> strokes = HandWrittenGlyphs.strokes(ch);
            checkEq(strokes.size(), expected[i], "hand glyph stroke list size: " + ch);
            for (List<Geom.Point> stroke : strokes) {
                check(stroke.size() >= 2, "hand glyph stroke has >=2 points: " + ch);
                boolean inside = true;
                for (Geom.Point p : stroke) {
                    if (p.x < 0 || p.x > 1000 || p.y < 0 || p.y > 900) inside = false;
                }
                check(inside, "hand glyph points inside the 1000x900 cell: " + ch);
            }
        }
        checkEq(text, "手写转字体八中", "hand glyph text order");
        checkEq(HandWrittenGlyphs.styleIndex('手'), 0, "style index 手");
        checkEq(HandWrittenGlyphs.styleIndex('写'), 1, "style index 写");
        checkEq(HandWrittenGlyphs.styleIndex('转'), 2, "style index 转");
        checkEq(HandWrittenGlyphs.styleIndex('字'), 3, "style index 字");
        checkEq(HandWrittenGlyphs.styleIndex('体'), 4, "style index 体");
        checkEq(HandWrittenGlyphs.styleIndex('八'), 0, "style index 八 reuses entry 0");
        checkEq(HandWrittenGlyphs.styleIndex('中'), 0, "style index 中 reuses entry 0");
        checkEq(HandWrittenGlyphs.styleIndex('等'), 0, "style index fallback");
        check(!HandWrittenGlyphs.has('等'), "non-target char falls back to skeleton");
        checkEq(HandWrittenGlyphs.strokes('等').size(), 0,
                "non-target char has no hand-authored strokes");
    }

    private static void testHandStyles() {
        List<HandStyle> all = HandStyle.all();
        checkEq(all.size(), 3, "three hand-writing candidates");
        checkEq(all.get(0).key, HandStyle.KEY_REGULAR, "default candidate is regular");
        checkEq(HandStyle.byKey("natural").key, HandStyle.KEY_NATURAL, "natural resolvable");
        checkEq(HandStyle.byKey("flowing").key, HandStyle.KEY_FLOWING, "flowing resolvable");
        checkEq(HandStyle.byKey("nope").key, HandStyle.KEY_REGULAR, "unknown candidate falls back");
        checkEq(HandStyle.byKey(null).key, HandStyle.KEY_REGULAR, "null candidate falls back");
        for (HandStyle style : all) {
            check(style.label != null && style.label.length() > 0, "candidate label: " + style.key);
            check(style.description != null && style.description.length() > 0,
                    "candidate description: " + style.key);
        }
        // Regular is upright, the other two lean progressively more.
        checkEq(HandStyle.REGULAR.skew, 0f, "regular has no skew");
        check(HandStyle.NATURAL.skew > HandStyle.REGULAR.skew
                && HandStyle.FLOWING.skew > HandStyle.NATURAL.skew,
                "natural and flowing lean progressively more");
        check(HandStyle.FLOWING.xScale < HandStyle.REGULAR.xScale,
                "flowing is more compact than regular");

        // Placement must keep a logical stroke continuous and inside the cell.
        Geom.Box cell = new Geom.Box(100, 100, 300, 280);
        for (HandStyle style : all) {
            List<Geom.Point> glyph = HandWrittenGlyphs.strokes('手').get(3);
            List<Geom.Point> placed = style.placeStroke(glyph, cell, 0);
            checkEq(placed.size(), glyph.size(), "placement keeps point count: " + style.key);
            boolean inside = true;
            for (Geom.Point p : placed) {
                if (p.x < cell.left - 40 || p.x > cell.right + 40
                        || p.y < cell.top - 40 || p.y > cell.bottom + 40) inside = false;
            }
            check(inside, "placement stays near the cell: " + style.key);
            float maxGap = 0f;
            for (int i = 1; i < placed.size(); i++) {
                maxGap = Math.max(maxGap, (float) Math.hypot(
                        placed.get(i).x - placed.get(i - 1).x,
                        placed.get(i).y - placed.get(i - 1).y));
            }
            check(maxGap < 120f, "placement does not jump across the cell: " + style.key);
        }
        // Regular placement is a pure uniform scale/translate: first point moves
        // by a constant offset relative to the glyph point. The scale must be
        // the same in x and y (reference 260x234 maps 1000x900 with 0.26).
        List<Geom.Point> stroke = HandWrittenGlyphs.strokes('手').get(3);
        float scale = Math.min(cell.width() / 1000f, cell.height() / 900f);
        Geom.Point g0 = stroke.get(0);
        Geom.Point p0 = HandStyle.REGULAR.place(g0.x, g0.y, cell, 0);
        Geom.Point g1 = stroke.get(1);
        Geom.Point p1 = HandStyle.REGULAR.place(g1.x, g1.y, cell, 0);
        check(Math.abs((p1.x - p0.x) - (g1.x - g0.x) * scale) < 0.01f,
                "regular placement scales uniformly in x");
        check(Math.abs((p1.y - p0.y) - (g1.y - g0.y) * scale) < 0.01f,
                "regular placement scales uniformly in y");
        checkEq(scale, 0.2f, "1000:900 cell uses the reference uniform scale");
    }

    private static void testHandStrokeContinuity() {
        Geom.Box cell = new Geom.Box(100, 100, 300, 280);
        for (HandStyle style : HandStyle.all()) {
            for (char ch : "手写转字体八中".toCharArray()) {
                List<List<Geom.Point>> logical = HandWrittenGlyphs.strokes(ch);
                for (int i = 0; i < logical.size(); i++) {
                    List<Geom.Point> placed = style.placeStroke(logical.get(i), cell, 0);
                    StrokeSpec spec = HandStrokeBuilder.build(placed, cell, 0xFF000000,
                            InkStyle.STANDARD, style);
                    String tag = ch + "/" + style.key + "/stroke" + i;
                    check(spec != null, "one logical stroke builds one spec: " + tag);
                    if (spec == null) continue;
                    checkEq(spec.penName, GlyphRenderer.FIXED_PEN_NAME, "hand stroke pen: " + tag);
                    check(spec.xs.length >= logical.get(i).size(),
                            "densified points >= control points: " + tag);
                    check(HandStrokeBuilder.maxGap(spec) <= HandStrokeBuilder.MAX_STEP + 0.01f,
                            "no gap in a logical stroke: " + tag
                                    + " maxGap=" + HandStrokeBuilder.maxGap(spec));
                    check(HandStrokeBuilder.maxPressureJump(spec) <= 0.06f,
                            "pressure curve has no jump: " + tag
                                    + " jump=" + HandStrokeBuilder.maxPressureJump(spec));
                    check(HandStrokeBuilder.maxWidthJump(spec) <= 1.01f,
                            "rendered width curve has no jump: " + tag
                                    + " widthJump=" + HandStrokeBuilder.maxWidthJump(spec));
                    float bodyPressure = spec.pressures[spec.pressures.length / 2];
                    check(Math.abs(bodyPressure - 1f) <= 0.05f,
                            "body pressure stays close to the reference 1.0: " + tag
                                    + " body=" + bodyPressure);
                    boolean ordered = true;
                    for (int k = 1; k < spec.timestamps.length; k++) {
                        if (spec.timestamps[k] <= spec.timestamps[k - 1]) ordered = false;
                    }
                    check(ordered, "timestamps strictly increase: " + tag);
                    // Ends taper: first/last pressure must not exceed the body.
                    float body = spec.pressures[spec.pressures.length / 2];
                    check(spec.pressures[0] <= body + 0.001f,
                            "entry not heavier than body: " + tag);
                    check(spec.pressures[spec.pressures.length - 1] <= body + 0.001f,
                            "exit not heavier than body: " + tag);
                }
            }
        }

        // Smoothing must not invent or drop strokes: 转 has exactly 8 strokes.
        int total = 0;
        for (char ch : "手写转字体".toCharArray()) {
            for (List<Geom.Point> s : HandWrittenGlyphs.strokes(ch)) {
                StrokeSpec spec = HandStrokeBuilder.build(
                        HandStyle.REGULAR.placeStroke(s, cell, 0), cell,
                        0xFF000000, InkStyle.STANDARD, HandStyle.REGULAR);
                if (spec != null) total++;
            }
        }
        checkEq(total, 30, "手写转字体 produces exactly 30 logical strokes like the target");
        // Malformed input is rejected instead of producing a broken stroke.
        check(HandStrokeBuilder.build(null, cell, 0, InkStyle.STANDARD, HandStyle.REGULAR) == null,
                "null stroke rejected");
        check(HandStrokeBuilder.build(Arrays.asList(new Geom.Point(1, 1)), cell, 0,
                InkStyle.STANDARD, HandStyle.REGULAR) == null, "single point rejected");
        check(HandStrokeBuilder.build(Arrays.asList(new Geom.Point(1, 1),
                        new Geom.Point(Float.NaN, 2)), cell, 0,
                InkStyle.STANDARD, HandStyle.REGULAR) == null, "NaN point rejected");
        checkEq(HandStrokeBuilder.densify(Arrays.asList(new Geom.Point(0, 0),
                        new Geom.Point(100000, 0))).size(), 0,
                "oversized stroke is rejected instead of truncated");
        check(Math.abs(HandStrokeBuilder.handPressure(0.80f) - 0.95f) < 1e-5f,
                "hand pressure entry compressed");
        check(Math.abs(HandStrokeBuilder.handPressure(0.96f) - 0.99f) < 1e-5f,
                "hand pressure body compressed");
        checkEq(HandStrokeBuilder.handPressure(1f), 1f, "hand pressure neutral point unchanged");

        // Pen weight must be closer to real hand writing than the old 7.5 cap.
        checkEq(HandStrokeBuilder.basePenSize(cell), Math.min(20f,
                Math.max(cell.width(), cell.height()) * HandStrokeBuilder.PEN_RATIO),
                "base pen size uses the reference ratio");
        Geom.Box big = new Geom.Box(0, 0, 300, 300);
        check(HandStrokeBuilder.basePenSize(big) > 7.5f,
                "large cells are no longer clamped to the old 7.5 cap");
        check(HandStrokeBuilder.basePenSize(new Geom.Box(0, 0, 10, 10))
                >= HandStrokeBuilder.MIN_PEN_SIZE, "pen size floor respected");

        // Every candidate uses the SAME generator, so switching styles cannot
        // change stroke count or pen name.
        for (HandStyle style : HandStyle.all()) {
            int count = 0;
            for (List<Geom.Point> s : HandWrittenGlyphs.sampleStrokes("手写转字体")) {
                StrokeSpec spec = HandStrokeBuilder.build(
                        style.placeStroke(s, cell, 0), cell, 0xFF000000,
                        InkStyle.STANDARD, style);
                if (spec == null) { count = -1; break; }
                checkEq(spec.penName, GlyphRenderer.FIXED_PEN_NAME,
                        "candidate uses the Notes pen: " + style.key);
                count++;
            }
            checkEq(count, 30, "candidate keeps 30 logical strokes: " + style.key);
        }
        checkEq(HandWrittenGlyphs.sampleStrokes("八").size(), 2, "八 sample has 2 strokes");
        checkEq(HandWrittenGlyphs.sampleStrokes("中").size(), 4, "中 sample has 4 strokes");
    }

    private static void testEraserAndRemovedEvents() {
        // Real bug repro (2026-12-18): page had 62 strokes -> converted to 89
        // -> user erased 27 strokes back to 62 -> wrote new strokes 63..75.
        PageTracker t = new PageTracker();
        Object page = new Object();
        t.forceBaseline(page, "note-1", 101, 89, "post-convert");
        PageTracker.Decision rem = t.onObjectRemovedEvent(page, "note-1", 101, 27, 62, 0);
        check(rem.accepted && !rem.scheduleAuto, "eraser: removal accepted without scheduling");
        checkEq(rem.baseline, 62, "eraser: baseline lowered to 62 after erasing converted strokes");
        checkEq(rem.lastSeen, 62, "eraser: lastSeen lowered to 62");
        PageTracker.Decision next1 = t.onObjectAddedEvent(
                page, "note-1", 101, 1, 63, PageTracker.HISTORY_COMMIT, true);
        check(next1.accepted && next1.scheduleAuto, "eraser: first new stroke after erase schedules");
        checkEq(next1.baseline, 62, "eraser: baseline stays 62 on new stroke");
        checkEq(next1.lastSeen, 63, "eraser: lastSeen advances to 63");
        PageTracker.Decision next2 = t.onObjectAddedEvent(
                page, "note-1", 101, 1, 64, PageTracker.HISTORY_COMMIT, true);
        check(next2.accepted && next2.scheduleAuto && next2.baseline == 62 && next2.lastSeen == 64,
                "eraser: second new stroke keeps baseline 62");

        // Mid-word partial erase: baseline=62, 5 pending strokes (after=67), user
        // erases 2 pending strokes -> 3 pending remain, after=65, baseline stays 62.
        PageTracker t2 = new PageTracker();
        Object p2 = new Object();
        t2.forceBaseline(p2, "note-2", 102, 62, "init");
        for (int i = 1; i <= 5; i++) {
            t2.onObjectAddedEvent(p2, "note-2", 102, 1, 62 + i, PageTracker.HISTORY_COMMIT, true);
        }
        PageTracker.Decision midErase = t2.onObjectRemovedEvent(p2, "note-2", 102, 2, 65, 3);
        check(midErase.accepted && midErase.baseline == 62 && midErase.lastSeen == 65,
                "eraser: partial pending erase keeps baseline 62 and shrinks lastSeen to 65");

        // Old stroke erased while 5 pending strokes remain -> baseline shifts down to 60.
        PageTracker.Decision oldErase = t2.onObjectRemovedEvent(p2, "note-2", 102, 2, 63, 5);
        check(oldErase.accepted && oldErase.baseline == 58 && oldErase.lastSeen == 63,
                "eraser: erasing older ink shifts baseline down while keeping 5 pending");

        // Belt-and-suspenders self-healing: even if removal event was missed (or
        // an old page snapshot had baseline=206 while live count is 42), the
        // first real user stroke re-anchors baseline to before=after-added.
        PageTracker t3 = new PageTracker();
        Object p3 = new Object();
        t3.forceBaseline(p3, "old-page", 103, 206, "existing-page-baseline");
        PageTracker.Decision healed1 = t3.onObjectAddedEvent(
                p3, "old-page", 103, 1, 42, PageTracker.HISTORY_COMMIT, true);
        check(healed1.accepted && healed1.scheduleAuto,
                "self-heal: old-page oversized baseline re-anchors on user add");
        checkEq(healed1.baseline, 41, "self-heal: baseline re-anchored to 41");
        checkEq(healed1.lastSeen, 42, "self-heal: lastSeen is 42");
        PageTracker.Decision healed2 = t3.onObjectAddedEvent(
                p3, "old-page", 103, 1, 43, PageTracker.HISTORY_COMMIT, true);
        check(healed2.accepted && healed2.scheduleAuto && healed2.baseline == 41
                && healed2.lastSeen == 43,
                "self-heal: subsequent stroke preserves re-anchored baseline 41");

        // Non-active page / unusable counts fail closed.
        check(!t.onObjectRemovedEvent(new Object(), "other", 999, 1, 10, 0).accepted,
                "eraser: non-active page removal ignored");
        check(!t.onObjectRemovedEvent(page, "note-1", 101, 1, -1, 0).accepted,
                "eraser: negative afterCount ignored");
        check(!new PageTracker().onObjectRemovedEvent(page, "note-1", 101, 1, 0, 0).accepted,
                "eraser: removal before any group ignored");
    }

    private static void testUniformLayoutAndTypography() {
        // 1. Mixed-size uneven handwriting -> 100% uniform em, level centerY, even pitch.
        Geom.Box[] uneven = new Geom.Box[]{
                new Geom.Box(100, 305, 195, 395), // 95x90, cx=147.5, cy=350
                new Geom.Box(200, 290, 315, 420), // 115x130, cx=257.5, cy=355
                new Geom.Box(350, 315, 440, 405)  // 90x90, cx=395.0, cy=360
        };
        Geom.Box[] cells = Geom.layoutMappedCells("艾周围", uneven);
        check(cells != null && cells.length == 3, "uniform layout: 3 cells built");
        if (cells != null) {
            check(Math.abs(cells[0].width() - 95f) < 0.01f, "uniform layout: char 0 exact em 95");
            check(Math.abs(cells[1].width() - 95f) < 0.01f, "uniform layout: char 1 exact em 95 (no 1.15x blowup)");
            check(Math.abs(cells[2].width() - 95f) < 0.01f, "uniform layout: char 2 exact em 95 (no 0.85x shrink)");
            check(Math.abs(cells[0].height() - 95f) < 0.01f, "uniform layout: square height 95");
            check(Math.abs(cells[0].centerY() - 355f) < 0.01f, "uniform layout: shared median centerY");
            check(Math.abs(cells[1].centerY() - 355f) < 0.01f, "uniform layout: char 1 level centerY");
            check(Math.abs(cells[2].centerY() - 355f) < 0.01f, "uniform layout: char 2 level centerY");
            float pitch = 95f * Geom.CHAR_PITCH_RATIO;
            check(Math.abs((cells[1].centerX() - cells[0].centerX()) - pitch) < 0.01f,
                    "uniform layout: even spacing between char 0 and 1");
            check(Math.abs((cells[2].centerX() - cells[1].centerX()) - pitch) < 0.01f,
                    "uniform layout: even spacing between char 1 and 2");
        }

        // 2. Cramped overlapping chars get cleanly separated to uniform pitch.
        Geom.Box[] cramped = new Geom.Box[]{
                new Geom.Box(100, 200, 200, 300), // cx=150
                new Geom.Box(140, 200, 240, 300)  // cx=190 (overlaps!)
        };
        Geom.Box[] uncramped = Geom.layoutMappedCells("你好", cramped);
        check(uncramped != null && Math.abs((uncramped[1].centerX() - uncramped[0].centerX())
                - 100f * Geom.CHAR_PITCH_RATIO) < 0.01f,
                "uniform layout: overlapping chars un-overlapped to even pitch");

        // 3. Flat single char '一' stays centered at its actual Y (no upward jump).
        Geom.Box[] flat = new Geom.Box[]{new Geom.Box(100, 495, 200, 505)};
        Geom.Box[] flatCells = Geom.layoutMappedCells("一", flat);
        check(flatCells != null && Math.abs(flatCells[0].centerY() - 500f) < 0.01f
                && flatCells[0].width() == 100f && flatCells[0].height() == 100f,
                "uniform layout: flat char '一' stays centered at written Y");

        // 4. Explicit whitespace keeps generous gap without collision.
        Geom.Box[] spaced = new Geom.Box[]{
                new Geom.Box(100, 200, 200, 300), null, new Geom.Box(210, 200, 310, 300)};
        Geom.Box[] spacedCells = Geom.layoutMappedCells("你 好", spaced);
        check(spacedCells != null && spacedCells[1] == null
                && (spacedCells[2].centerX() - spacedCells[0].centerX())
                        >= 100f * Geom.SPACE_GAP_RATIO - 0.01f,
                "uniform layout: explicit whitespace prevents collision");

        // 5. Tight carriage-return splits 2 lines without splitting top-bottom char.
        List<Geom.Box> twoTightLines = Arrays.asList(
                new Geom.Box(100, 100, 180, 180),
                new Geom.Box(220, 100, 300, 180),
                new Geom.Box(340, 100, 420, 180),
                new Geom.Box(100, 225, 180, 305)); // gap=45 < 80, jumped back left
        List<List<Geom.Box>> splitTight = Geom.splitSpatialGroups(twoTightLines,
                new Geom.BoxOf<Geom.Box>() { public Geom.Box boxOf(Geom.Box b) { return b; } });
        checkEq(splitTight.size(), 2, "spatial split: tight carriage return starts new line");

        List<Geom.Box> topBottomChar = Arrays.asList(
                new Geom.Box(100, 100, 180, 130),
                new Geom.Box(100, 165, 180, 200)); // gap=35, same X column
        List<List<Geom.Box>> keptOneChar = Geom.splitSpatialGroups(topBottomChar,
                new Geom.BoxOf<Geom.Box>() { public Geom.Box boxOf(Geom.Box b) { return b; } });
        checkEq(keptOneChar.size(), 1, "spatial split: top-bottom single char stays together");

        // 6. PageTypography: same-line continuation, multi-line body unify, big heading,
        //    left-margin snap, and erase-last-char slot recovery.
        PageTypography<String> typo = new PageTypography<String>();
        typo.ensureGroup(1L);
        PageTypography.KeyOf<Object> strKey = new PageTypography.KeyOf<Object>() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey(String.valueOf(o), 0);
            }
        };
        List<PageTypography.CharSlot<String>> line1Slots = Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("l1c0"),
                        Arrays.asList(strKey.keyOf("l1c0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("l1c1"),
                        Arrays.asList(strKey.keyOf("l1c1"))));
        typo.recordLine(100f, 300f, line1Slots);

        // Same-line continuation written bigger (120) and slightly low (315).
        Geom.Box[] contBoxes = new Geom.Box[]{new Geom.Box(300, 255, 420, 375)};
        Geom.LineAnchor contAnchor = typo.resolveAnchor("好", contBoxes);
        check(contAnchor != null && Math.abs(contAnchor.em - 100f) < 0.01f
                && Math.abs(contAnchor.centerY - 300f) < 0.01f
                && Math.abs(contAnchor.startCenterX - (246f + 100f * Geom.CHAR_PITCH_RATIO)) < 0.01f,
                "typography: same-line continuation snaps em, centerY, and pitch");

        // New line below with slight size wobble (115) and slight X wobble (162 vs 150).
        Geom.Box[] line2Boxes = new Geom.Box[]{
                new Geom.Box(105, 410, 220, 525),
                new Geom.Box(230, 410, 345, 525)};
        Geom.LineAnchor line2Anchor = typo.resolveAnchor("今天", line2Boxes);
        check(line2Anchor != null && Math.abs(line2Anchor.em - 100f) < 0.01f
                && Math.abs(line2Anchor.startCenterX - 150f) < 0.01f,
                "typography: new line adopts page body em and snaps left margin");

        // Intentional large heading (210 > 1.5*100) is NOT shrunk to body em.
        Geom.Box[] headingBoxes = new Geom.Box[]{
                new Geom.Box(100, 600, 310, 810),
                new Geom.Box(320, 600, 530, 810),
                new Geom.Box(540, 600, 750, 810)};
        Geom.LineAnchor headingAnchor = typo.resolveAnchor("大标题", headingBoxes);
        check(headingAnchor != null && Math.abs(headingAnchor.em - 210f) < 0.01f,
                "typography: intentional large heading keeps its own em");

        // Erase last character of line 1 ('l1c1') -> continuation snaps right into its slot!
        typo.onObjectsRemoved(Arrays.asList("l1c1"), strKey);
        checkEq(typo.lineCount(), 1, "typography: partial erase keeps remaining line");
        Geom.LineAnchor refill = typo.resolveAnchor("好", new Geom.Box[]{
                new Geom.Box(200, 250, 300, 350)});
        check(refill != null && Math.abs(refill.startCenterX - (150f + 100f * Geom.CHAR_PITCH_RATIO)) < 0.01f,
                "typography: erasing last char frees its slot for next rewrite");

        // Erasing remaining char removes the line completely.
        typo.onObjectsRemoved(Arrays.asList("l1c0"), strKey);
        checkEq(typo.lineCount(), 0, "typography: erasing whole line removes record");

        // Page group change clears records.
        typo.recordLine(100f, 300f, line1Slots);
        typo.ensureGroup(2L);
        checkEq(typo.lineCount(), 0, "typography: switching page clears line memory");
    }

    private static void testPenWidthMatching() {
        Geom.Box cell = new Geom.Box(100, 100, 220, 220); // 120x120
        // InkPen2 / DefaultPen: direct 1:1 match.
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(7.5f,
                GlyphRenderer.FIXED_PEN_NAME, cell) - 7.5f) < 0.001f,
                "pen match: InkPen2 preserves exact user penSize 7.5");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(2.0f,
                "com.samsung.android.sdk.pen.pen.preload.InkPen2", cell) - 2.0f) < 0.001f,
                "pen match: fine InkPen2 2.0 preserved");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.DefaultPen", cell) - 10f) < 0.001f,
                "pen match: DefaultPen 1:1 matched");
        // FountainPen / ChineseBrush / BrushPen / Pencil2 / Calligraphy calibration.
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.FountainPen", cell) - 5.8f) < 0.001f,
                "pen match: FountainPen calibrated to 0.58x");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.ChineseBrush", cell) - 6.2f) < 0.001f,
                "pen match: ChineseBrush calibrated to 0.62x");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.BrushPen", cell) - 8.5f) < 0.001f,
                "pen match: BrushPen calibrated to 0.85x");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.Pencil2", cell) - 9.0f) < 0.001f,
                "pen match: Pencil2 calibrated to 0.90x");
        check(Math.abs(HandStrokeBuilder.matchUserPenSize(10f,
                "com.samsung.android.sdk.pen.pen.preload.ObliquePen", cell) - 7.5f) < 0.001f,
                "pen match: ObliquePen calibrated to 0.75x");
        // Missing/invalid user penSize falls back to basePenSize(cell).
        checkEq(HandStrokeBuilder.matchUserPenSize(-1f, null, cell),
                HandStrokeBuilder.basePenSize(cell),
                "pen match: missing user penSize falls back to cell ratio");
        checkEq(HandStrokeBuilder.matchUserPenSize(Float.NaN, null, cell),
                HandStrokeBuilder.basePenSize(cell),
                "pen match: NaN user penSize falls back to cell ratio");

        // HandStrokeBuilder.build honors userPenSize and uses neutral-speed dt=3.
        List<Geom.Point> stroke = Arrays.asList(
                new Geom.Point(120, 160), new Geom.Point(200, 160));
        StrokeSpec matched = HandStrokeBuilder.build(stroke, cell, 0xFF000000,
                InkStyle.STANDARD, HandStyle.REGULAR, 8.25f);
        check(matched != null && Math.abs(matched.penSize - 8.25f) < 0.001f,
                "pen match: HandStrokeBuilder emits exact user penSize");
        check(matched != null && matched.timestamps.length >= 2
                && (matched.timestamps[1] - matched.timestamps[0]) == 3,
                "pen match: InkPen2 neutral speed timestamp step dt=3");

        // End-to-end Converter propagation of user penSize + PageTypography continuity.
        final List<Float> renderedPens = new ArrayList<Float>();
        final List<Geom.Box> renderedCells = new ArrayList<Geom.Box>();
        PageTypography<Stroke> pageTypo = new PageTypography<Stroke>();
        pageTypo.ensureGroup(42L);
        PageTypography.KeyOf<Object> keyOf = new PageTypography.KeyOf<Object>() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return o instanceof Stroke
                        ? new PageTracker.ObjectKey(((Stroke) o).id, 0)
                        : new PageTracker.ObjectKey(null, 0);
            }
        };
        Converter.StrokeAdapter<Stroke> penAdapter = new Converter.StrokeAdapter<Stroke>() {
            @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
            @Override public int color(Stroke s) { return s.color; }
            @Override public float penSize(Stroke s) { return 7.5f; }
            @Override public String penName(Stroke s) { return GlyphRenderer.FIXED_PEN_NAME; }
        };
        Converter.GlyphFactory<Stroke> captureFactory = new Converter.GlyphFactory<Stroke>() {
            int seq = 0;
            @Override public boolean hasGlyph(char ch) { return true; }
            @Override public List<StrokeSpec> render(char ch, Geom.Box c, int color) {
                return render(ch, c, color, -1f);
            }
            @Override public List<StrokeSpec> render(char ch, Geom.Box c, int color, float pen) {
                renderedPens.add(pen);
                renderedCells.add(c.copy());
                return Arrays.asList(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color,
                        pen > 0 ? pen : 2f,
                        new float[]{c.left, c.right}, new float[]{c.centerY(), c.centerY()},
                        new float[]{1f, 1f}, new int[]{0, 3}));
            }
            @Override public Stroke create(StrokeSpec spec) {
                return new Stroke("out-" + (++seq), Arrays.asList(
                        new Geom.Point(spec.xs[0], spec.ys[0]),
                        new Geom.Point(spec.xs[1], spec.ys[1])), spec.color);
            }
        };
        FakePage fp = new FakePage();
        List<Stroke> batch1 = Arrays.asList(
                line("u1", 100, 200, 200, 300, 0xFF000000),
                line("u2", 210, 200, 330, 320, 0xFF000000));
        fp.objects.addAll(batch1);
        Converter<Stroke> conv1 = new Converter<Stroke>(
                new Converter.Recognizer<Stroke>() {
                    @Override public Converter.Recognition recognize(List<Stroke> s) {
                        Converter.Recognition r = new Converter.Recognition();
                        r.text = "你好";
                        r.start = new int[]{0, 1};
                        r.end = new int[]{0, 1};
                        return r;
                    }
                }, captureFactory, fp, penAdapter, null, null, null, false, false, pageTypo, keyOf);
        Converter.Outcome r1 = conv1.convertLine(batch1);
        check(r1.converted, "e2e typography+pen: batch 1 converted");
        checkEq(renderedPens.size(), 2, "e2e typography+pen: 2 chars rendered");
        check(Math.abs(renderedPens.get(0) - 7.5f) < 0.001f
                && Math.abs(renderedPens.get(1) - 7.5f) < 0.001f,
                "e2e typography+pen: both chars got user penSize 7.5");
        check(Math.abs(renderedCells.get(0).width() - renderedCells.get(1).width()) < 0.01f,
                "e2e typography+pen: both chars have identical uniform em");
        checkEq(pageTypo.lineCount(), 1, "e2e typography+pen: batch 1 recorded in PageTypography");

        // Batch 2 written slightly bigger right after batch 1 on same row -> inherits batch 1 em & Y.
        List<Stroke> batch2 = Arrays.asList(line("u3", 310, 195, 450, 335, 0xFF000000));
        fp.objects.addAll(batch2);
        Converter<Stroke> conv2 = new Converter<Stroke>(
                new Converter.Recognizer<Stroke>() {
                    @Override public Converter.Recognition recognize(List<Stroke> s) {
                        Converter.Recognition r = new Converter.Recognition();
                        r.text = "吗";
                        r.start = new int[]{0};
                        r.end = new int[]{0};
                        return r;
                    }
                }, captureFactory, fp, penAdapter, null, null, null, false, false, pageTypo, keyOf);
        Converter.Outcome r2 = conv2.convertLine(batch2);
        check(r2.converted, "e2e typography+pen: batch 2 converted");
        check(Math.abs(renderedCells.get(2).width() - renderedCells.get(0).width()) < 0.01f,
                "e2e typography+pen: batch 2 unified to batch 1 em");
        check(Math.abs(renderedCells.get(2).centerY() - renderedCells.get(0).centerY()) < 0.01f,
                "e2e typography+pen: batch 2 aligned to batch 1 centerY");
    }

    // ---------- v115: formula gate, long-page grouping, placement, mixed formula ----------

    private static void testFormulaGateV115() {
        String f01 = "\\lim_{\\varDelta x\\rightarrow 0}\\frac{f\\left(x_{0}+\\varDelta x,y_{0}\\right)-f\\left(x_{0},y_{0}\\right)}{\\varDelta x}";
        String f03 = "z_{x}\\mid \\left(x_{0},y_{0}\\right)";
        String f05 = "f_{x}\\left(x_{0},y_{0}\\right)";
        String f12 = "\\left|f\\left(P\\right)\\right|\\leq K,P\\in D;";
        check(FormulaGate.isPlausible(f01, 40), "v115 gate: F01 (40 strokes) plausible");
        check(FormulaGate.isPlausible(f01, 46), "v115 gate: F01/F07/F13 46-stroke range plausible");
        check(FormulaGate.isPlausible(f03, 12), "v115 gate: F03 (12 strokes) plausible");
        check(FormulaGate.isPlausible(f05, 12), "v115 gate: F05 (12 strokes) plausible");
        check(FormulaGate.isPlausible(f12, 21), "v115 gate: F12 (21 strokes) plausible");
        check(FormulaGate.MAX_STROKES > 46 && FormulaGate.MAX_STROKES < 136,
                "v115 gate: stroke cap above real formulas and below 136-stroke block");
        check(!FormulaGate.isPlausible(f01, 136), "v115 gate: 136-stroke block rejected");
        check(!FormulaGate.isPlausible(f01, FormulaGate.MAX_STROKES + 1),
                "v115 gate: over stroke cap rejected");
        check(FormulaGate.isPlausible("\\sqrt{x}", 4), "v115 gate: sqrt plausible");
        check(FormulaGate.isPlausible("\\int_{0}^{1} x dx", 5), "v115 gate: integral plausible");
        check(FormulaGate.isPlausible("\\sum_{i=1}^{n} i", 5), "v115 gate: sum plausible");
        check(FormulaGate.isPlausible("|x|\\leq 1", 5), "v115 gate: abs/relation plausible");
        check(FormulaGate.isPlausible("\\frac{a}{b}", 4), "v115 gate: frac plausible");

        check(!FormulaGate.isPlausible("ab", 3), "v115 gate: plain word rejected");
        check(!FormulaGate.isPlausible("abc def", 3), "v115 gate: plain words rejected");
        check(!FormulaGate.isPlausible("中文", 3), "v115 gate: CJK rejected");
        check(!FormulaGate.isPlausible("", 3), "v115 gate: empty rejected");
        check(!FormulaGate.isPlausible("x+1\uFFFD", 3), "v115 gate: replacement char rejected");
        check(!FormulaGate.isPlausible("x+1\uE000", 3), "v115 gate: private-use char rejected");
        check(!FormulaGate.isPlausible("x+1\u4E2D", 3), "v115 gate: mixed CJK rejected");
        check(!FormulaGate.isPlausible("\\frac{1}{2", 5), "v115 gate: unbalanced braces rejected");
        check(!FormulaGate.isPlausible("\\frac{1}", 5), "v115 gate: missing frac arg rejected");
        check(!FormulaGate.isPlausible("\\left(x+1", 5), "v115 gate: unbalanced left/right rejected");
        check(!FormulaGate.isPlausible("x+1\\", 3), "v115 gate: dangling backslash rejected");
        check(!FormulaGate.isPlausible("\\unknowncmd{x}", 3), "v115 gate: unknown command rejected");
        check(!FormulaGate.isPlausible("x+", 3), "v115 gate: trailing operator rejected");
        check(!FormulaGate.isPlausible("x^^2", 3), "v115 gate: doubled superscript rejected");
        check(!FormulaGate.isPlausible("x+1", 0), "v115 gate: zero strokes rejected");
        check(!FormulaGate.isPlausible(null, 3), "v115 gate: null rejected");
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < FormulaGate.MAX_LENGTH + 1; i++) huge.append('1');
        huge.append("+1");
        check(!FormulaGate.isPlausible(huge.toString(), 3), "v115 gate: overlong rejected");
        check(FormulaGate.isUsableLayout(100, 40), "v115 gate: normal layout usable");
        check(!FormulaGate.isUsableLayout(FormulaGate.MAX_BITMAP_EDGE + 1, 40),
                "v115 gate: oversized layout rejected");
        check(!FormulaGate.isUsableLayout(0, 40), "v115 gate: zero layout rejected");
    }

    private static void testSpatialGroupsLongPageV115() {
        // 12 realistic rows (~77 strokes/row, 926 total) with tall fractions and
        // descenders; the old aggregate-box splitter glued them into one group.
        final List<Geom.Box> boxes = new ArrayList<Geom.Box>();
        for (int line = 0; line < 12; line++) {
            float cy = 400f + line * 260f;
            float x = 140f;
            // tall fraction: numerator, bar, denominator (extends ~105px above/below)
            boxes.add(new Geom.Box(x, cy - 110f, x + 120f, cy - 55f));
            boxes.add(new Geom.Box(x, cy - 4f, x + 140f, cy + 4f));
            boxes.add(new Geom.Box(x + 10f, cy + 50f, x + 130f, cy + 105f));
            float cx = x + 180f;
            for (int c = 0; c < 6; c++) {
                float baseX = cx + c * 190f;
                for (int s = 0; s < 12; s++) {
                    float sx = baseX + (s % 4) * 22f;
                    float top = cy - 55f + (s % 3) * 20f;
                    float bottom = top + ((s % 5 == 0) ? 150f : 55f);
                    boxes.add(new Geom.Box(sx, top, sx + 48f, bottom));
                }
            }
            boxes.add(new Geom.Box(cx + 6 * 190f + 10f, cy - 50f,
                    cx + 6 * 190f + 90f, cy + 50f));
            boxes.add(new Geom.Box(cx + 6 * 190f + 30f, cy + 10f,
                    cx + 6 * 190f + 70f, cy + 120f));
        }
        // pad the last row to mirror the 926-stroke real page
        float lastCy = 400f + 11 * 260f;
        boxes.add(new Geom.Box(1600f, lastCy - 40f, 1660f, lastCy + 40f));
        boxes.add(new Geom.Box(1680f, lastCy - 40f, 1740f, lastCy + 40f));
        checkEq(boxes.size(), 926, "v115 grouping: synthetic page has 926 strokes");
        List<List<Geom.Box>> groups = Geom.splitSpatialGroups(boxes,
                new Geom.BoxOf<Geom.Box>() {
                    public Geom.Box boxOf(Geom.Box b) { return b; }
                });
        checkEq(groups.size(), 12, "v115 grouping: 12 tall-formula rows split into 12 groups");
        if (groups.size() == 12) {
            boolean allRowSizes = true;
            for (int i = 0; i < 11; i++) if (groups.get(i).size() != 77) allRowSizes = false;
            if (groups.get(11).size() != 79) allRowSizes = false;
            check(allRowSizes, "v115 grouping: every row keeps all its strokes");
            // fraction numerator, bar and denominator stay together in row 0
            Geom.Box firstGroupUnion = groups.get(0).get(0).copy();
            for (Geom.Box b : groups.get(0)) firstGroupUnion.include(b);
            check(firstGroupUnion.top <= 400f - 110f + 0.01f
                    && firstGroupUnion.bottom >= 400f + 105f - 0.01f,
                    "v115 grouping: tall fraction stays inside its row group");
        }

        // Anti-split: stacked components of one character and a descender stay.
        List<Geom.Box> stacked = Arrays.asList(
                new Geom.Box(100, 100, 150, 115),   // dot
                new Geom.Box(85, 135, 165, 150),    // horizontal below
                new Geom.Box(115, 150, 135, 230),   // vertical/hook below
                new Geom.Box(110, 230, 140, 250));  // hook end
        List<List<Geom.Box>> kept = Geom.splitSpatialGroups(stacked,
                new Geom.BoxOf<Geom.Box>() {
                    public Geom.Box boxOf(Geom.Box b) { return b; }
                });
        checkEq(kept.size(), 1, "v115 grouping: stacked single-char components stay together");

        // A tall fraction row followed by a normal row still splits.
        List<Geom.Box> fractionThenRow = Arrays.asList(
                new Geom.Box(100, 200, 220, 250),   // numerator
                new Geom.Box(100, 260, 240, 270),   // fraction bar
                new Geom.Box(110, 280, 230, 330),   // denominator
                new Geom.Box(100, 450, 200, 540),   // next row char
                new Geom.Box(220, 450, 320, 540));
        List<List<Geom.Box>> split = Geom.splitSpatialGroups(fractionThenRow,
                new Geom.BoxOf<Geom.Box>() {
                    public Geom.Box boxOf(Geom.Box b) { return b; }
                });
        checkEq(split.size(), 2, "v115 grouping: tall fraction row does not absorb next row");
    }

    private static void testFormulaPlacementV115() {
        Geom.Box ink = new Geom.Box(100, 200, 700, 300); // 600x100, cy=250
        Geom.Box wide = FormulaPlacement.fit(800, 200, ink, 1000f, 1000f);
        check(wide != null, "v115 placement: wide bitmap placed");
        if (wide != null) {
            check(Math.abs(wide.width() / wide.height() - 4f) < 0.001f,
                    "v115 placement: aspect preserved (4:1)");
            check(Math.abs(wide.centerY() - ink.centerY()) < 0.001f,
                    "v115 placement: vertically centered on ink box");
            check(Math.abs(wide.left - ink.left) < 0.001f,
                    "v115 placement: keeps original left start");
            check(Math.abs(wide.height() - ink.height()) < 0.01f,
                    "v115 placement: keeps original ink height");
        }
        Geom.Box capped = FormulaPlacement.fit(800, 200, ink, 200f, 1000f);
        check(capped != null && Math.abs(capped.width() / capped.height() - 4f) < 0.001f,
                "v115 placement: width cap keeps aspect ratio");
        if (capped != null) {
            check(Math.abs(capped.width() - 200f) < 0.01f && capped.height() <= 100f + 0.01f,
                    "v115 placement: width cap shrinks uniformly and stays bounded");
            check(Math.abs(capped.centerY() - ink.centerY()) < 0.001f,
                    "v115 placement: capped formula stays centered");
        }
        Geom.Box tall = FormulaPlacement.fit(100, 300, ink, 1000f, 1000f);
        check(tall != null && Math.abs(tall.width() / tall.height() - (1f / 3f)) < 0.001f,
                "v115 placement: tall bitmap aspect preserved");
        Geom.Box hCapped = FormulaPlacement.fit(100, 300, ink, 1000f, 30f);
        check(hCapped != null && Math.abs(hCapped.width() / hCapped.height() - (1f / 3f)) < 0.001f
                && hCapped.height() <= 30.01f,
                "v115 placement: height cap keeps aspect and stays bounded");
        Geom.Box offCenter = new Geom.Box(-50, 10, 30, 90);
        Geom.Box t2 = FormulaPlacement.fit(600, 300, offCenter, 1000f, 1000f);
        check(t2 != null && Math.abs(t2.centerY() - offCenter.centerY()) < 0.001f
                && Math.abs(t2.left - offCenter.left) < 0.001f,
                "v115 placement: different ink box aligns to its centerY and left");
        Geom.Box tiny = FormulaPlacement.fit(4096, 100, ink, 50f, 1000f);
        check(tiny != null && tiny.width() <= 50.01f && tiny.width() > 0f
                && Math.abs(tiny.width() / tiny.height() - 40.96f) < 0.01f,
                "v115 placement: extreme aspect still bounded and proportional");
        check(FormulaPlacement.fit(0, 100, ink, 1000f, 1000f) == null,
                "v115 placement: zero bitmap width rejected");
        check(FormulaPlacement.fit(100, 100, null, 1000f, 1000f) == null,
                "v115 placement: null ink box rejected");
        check(FormulaPlacement.fit(100, 100, new Geom.Box(0, 0, 0, 0), 1000f, 1000f) == null,
                "v115 placement: zero ink box rejected");
        check(FormulaPlacement.fit(100, 100, new Geom.Box(Float.NaN, 0, 10, 10), 1000f, 1000f) == null,
                "v115 placement: non-finite ink box rejected");
        float maxW = FormulaPlacement.maxWidthFor(ink);
        check(maxW >= ink.width() && maxW <= FormulaPlacement.MAX_WIDTH,
                "v115 placement: default max width bounded and not below ink width");
        check(FormulaPlacement.maxWidthFor(null) == FormulaPlacement.MAX_WIDTH,
                "v115 placement: null ink max width falls back to edge limit");
    }

    private static void testMixedFormulaPlannerV115() {
        final List<Geom.Box> boxes = new ArrayList<Geom.Box>();
        boxes.add(new Geom.Box(100, 100, 200, 200));
        boxes.add(new Geom.Box(150, 100, 150, 200));
        boxes.add(new Geom.Box(260, 100, 340, 200));
        boxes.add(new Geom.Box(360, 100, 360, 200));
        boxes.add(new Geom.Box(380, 150, 460, 150));
        MixedFormulaPlanner.BoxLookup boxLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) { return i >= 0 && i < boxes.size() ? boxes.get(i) : null; }
        };
        MixedFormulaPlanner.GlyphLookup glyphs = new MixedFormulaPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return true; }
        };
        List<MixedFormulaPlanner.Segment> segs = MixedFormulaPlanner.plan(
                "中x=1", new int[]{0, 2, 3, 4}, new int[]{1, 2, 3, 4}, 5, glyphs, boxLookup);
        check(segs != null && segs.size() == 2, "v115 mixed planner: CJK + formula segments");
        if (segs != null && segs.size() == 2) {
            check(segs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                    && segs.get(0).strokeStart == 0 && segs.get(0).strokeEnd == 1,
                    "v115 mixed planner: CJK segment range");
            check(segs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                    && segs.get(1).strokeStart == 2 && segs.get(1).strokeEnd == 4
                    && segs.get(1).strokeCount() == 3,
                    "v115 mixed planner: formula segment range");
        }
        // whitespace-separated formula parts merge when strokes are adjacent
        List<MixedFormulaPlanner.Segment> merged = MixedFormulaPlanner.plan(
                "中x = 1", new int[]{0, 2, -1, 3, -1, 4}, new int[]{1, 2, -1, 3, -1, 4},
                5, glyphs, boxLookup);
        check(merged != null && merged.size() == 2
                && merged.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                && merged.get(1).strokeStart == 2 && merged.get(1).strokeEnd == 4,
                "v115 mixed planner: whitespace-separated formula parts merged");
        // non-contiguous formula map is ambiguous
        check(MixedFormulaPlanner.plan("中ab", new int[]{0, 2, 4}, new int[]{1, 2, 4},
                5, glyphs, boxLookup) == null,
                "v115 mixed planner: non-contiguous formula map rejected");
        // overlapping char map rejected
        check(MixedFormulaPlanner.plan("中ab", new int[]{0, 1, 2}, new int[]{1, 2, 3},
                4, glyphs, boxLookup) == null,
                "v115 mixed planner: overlapping map rejected");
        // missing glyph rejects CJK
        MixedFormulaPlanner.GlyphLookup noGlyph = new MixedFormulaPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return ch != '中'; }
        };
        check(MixedFormulaPlanner.plan("中x=1", new int[]{0, 2, 3, 4}, new int[]{1, 2, 3, 4},
                5, noGlyph, boxLookup) == null,
                "v115 mixed planner: missing CJK glyph rejected");
        // other visible text (e.g. fullwidth punctuation) is a barrier, not converted
        List<MixedFormulaPlanner.Segment> barrier = MixedFormulaPlanner.plan(
                "中，x", new int[]{0, 2, 4}, new int[]{1, 3, 4}, 5, glyphs, boxLookup);
        check(barrier != null && barrier.size() == 2
                && barrier.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && barrier.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                && barrier.get(1).strokeStart == 4 && barrier.get(1).strokeEnd == 4,
                "v115 mixed planner: punctuation barrier keeps its strokes out of segments");
        // stroke cap rejects a segment above the limit
        int over = MixedFormulaPlanner.MAX_FORMULA_STROKES + 1;
        int[] s = new int[2 + over];
        int[] e = new int[2 + over];
        s[0] = 0; e[0] = 1;
        for (int k = 0; k < over; k++) { s[2 + k] = 2 + k; e[2 + k] = 2 + k; }
        StringBuilder sb = new StringBuilder("中");
        for (int k = 0; k < over; k++) sb.append('a');
        check(MixedFormulaPlanner.plan(sb.toString(), s, e, 2 + over, glyphs, null) == null,
                "v115 mixed planner: over-limit formula segment rejected");
    }

    private static void testConverterMixedFormulaV115() {
        // Chinese + formula mixed line; one extra unmapped stroke must be kept.
        List<Stroke> orig = Arrays.asList(
                line("c1", 100, 100, 200, 100, 0xFF112233),
                line("c2", 150, 100, 150, 200, 0xFF112233),
                line("f1", 260, 100, 340, 200, 0xFF112233),
                line("f2", 360, 100, 360, 200, 0xFF112233),
                line("f3", 380, 150, 460, 150, 0xFF112233),
                line("u1", 600, 120, 660, 180, 0xFF112233));
        Fixture ok = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        ok.recText = "中x=1";
        ok.mixedEnabled = true;
        ok.formulaEnabled = true;
        ok.latex = "x=1";
        Converter.Outcome okOut = ok.run();
        check(okOut.converted, "v115 mixed formula: conversion succeeded");
        checkEq(okOut.text, "中/x=1", "v115 mixed formula: outcome text has both parts");
        checkEq(okOut.removed, 5, "v115 mixed formula: removes only proven CJK+formula strokes");
        checkEq(okOut.added, 3, "v115 mixed formula: 2 glyph + 1 formula object added");
        checkEq(ok.page.objects.size(), 4, "v115 mixed formula: unmapped stroke + additions remain");
        boolean unmappedKept = false;
        for (Stroke kept : ok.page.objects) if ("u1".equals(kept.id)) unmappedKept = true;
        check(unmappedKept, "v115 mixed formula: unmapped stroke preserved");
        check(!ok.page.ops.contains("remove:u1"), "v115 mixed formula: unmapped stroke never removed");
        boolean hmeCalled = false;
        for (String c : ok.calls) if ("latex:3".equals(c)) hmeCalled = true;
        check(hmeCalled, "v115 mixed formula: HME called on formula segment strokes");
        // all appends precede removals in one transaction
        int lastAppend = -1, firstRemove = Integer.MAX_VALUE;
        for (int i = 0; i < ok.page.ops.size(); i++) {
            if (ok.page.ops.get(i).startsWith("append:")) lastAppend = i;
            if (ok.page.ops.get(i).startsWith("remove:") && i < firstRemove) firstRemove = i;
        }
        check(lastAppend >= 0 && lastAppend < firstRemove,
                "v115 mixed formula: single append-first transaction");

        // Whitespace-separated formula chars merge into one HME call.
        Fixture ws = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        ws.recText = "中x = 1";
        ws.recStart = new int[]{0, 2, -1, 3, -1, 4};
        ws.recEnd = new int[]{1, 2, -1, 3, -1, 4};
        ws.mixedEnabled = true;
        ws.formulaEnabled = true;
        ws.latex = "x=1";
        Converter.Outcome wsOut = ws.run();
        check(wsOut.converted, "v115 mixed formula: whitespace-separated formula converted");
        int latexCalls = 0;
        for (String c : ws.calls) if (c.startsWith("latex:")) latexCalls++;
        checkEq(latexCalls, 1, "v115 mixed formula: merged formula calls HME once");

        // Ambiguous segmentation keeps all ink and never calls HME.
        List<Stroke> ambigStrokes = Arrays.asList(
                line("a1", 100, 100, 200, 100, 0xFF112233),
                line("a2", 150, 100, 150, 200, 0xFF112233),
                line("a3", 260, 100, 340, 200, 0xFF112233),
                line("a4", 360, 100, 420, 200, 0xFF112233),
                line("a5", 440, 100, 520, 200, 0xFF112233));
        Fixture ambig = new Fixture(ambigStrokes, 0, 1, 2, 2, 4, 4);
        ambig.recText = "中ab";
        ambig.mixedEnabled = true;
        ambig.formulaEnabled = true;
        ambig.latex = "x=1";
        Converter.Outcome ambigOut = ambig.run();
        check(!ambigOut.converted && !ambigOut.failed, "v115 mixed formula: ambiguous segmentation skipped");
        check(ambig.page.sameElements(ambigStrokes) && ambig.page.ops.isEmpty(),
                "v115 mixed formula: ambiguous segmentation keeps all ink");
        boolean ambigHme = false;
        for (String c : ambig.calls) if (c.startsWith("latex:")) ambigHme = true;
        check(!ambigHme, "v115 mixed formula: ambiguous segmentation never calls HME");

        // Over-limit formula segment (65 strokes) is rejected before HME.
        int over = MixedFormulaPlanner.MAX_FORMULA_STROKES + 1;
        List<Stroke> big = new ArrayList<Stroke>();
        big.add(line("h1", 100, 100, 200, 100, 0xFF112233));
        big.add(line("h2", 150, 100, 150, 200, 0xFF112233));
        for (int k = 0; k < over; k++) {
            big.add(line("b" + k, 260 + k * 10, 100, 260 + k * 10, 200, 0xFF112233));
        }
        int[] bigStart = new int[2 + over];
        int[] bigEnd = new int[2 + over];
        bigStart[0] = 0; bigEnd[0] = 1;
        StringBuilder bigText = new StringBuilder("中");
        for (int k = 0; k < over; k++) {
            bigStart[2 + k] = 2 + k;
            bigEnd[2 + k] = 2 + k;
            bigText.append('a');
        }
        Fixture overFixture = new Fixture(big, 0, 1);
        overFixture.recText = bigText.toString();
        overFixture.recStart = bigStart;
        overFixture.recEnd = bigEnd;
        overFixture.mixedEnabled = true;
        overFixture.formulaEnabled = true;
        overFixture.latex = "x=1";
        Converter.Outcome overOut = overFixture.run();
        check(!overOut.converted && !overOut.failed, "v115 mixed formula: over-limit segment skipped");
        check(overFixture.page.sameElements(big) && overFixture.page.ops.isEmpty(),
                "v115 mixed formula: over-limit segment keeps all ink");
        boolean overHme = false;
        for (String c : overFixture.calls) if (c.startsWith("latex:")) overHme = true;
        check(!overHme, "v115 mixed formula: over-limit segment never calls HME");

        // HME exception keeps all ink (no partial CJK commit).
        Fixture hmeThrow = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        hmeThrow.recText = "中x=1";
        hmeThrow.mixedEnabled = true;
        hmeThrow.formulaEnabled = true;
        hmeThrow.formulaThrow = true;
        Converter.Outcome throwOut = hmeThrow.run();
        check(!throwOut.converted && !throwOut.failed,
                "v115 mixed formula: HME exception skipped safely");
        check(hmeThrow.page.sameElements(orig) && hmeThrow.page.ops.isEmpty(),
                "v115 mixed formula: HME exception keeps all ink");
        check(hmeThrow.formulaFailures.contains("recognize:IllegalStateException"),
                "v115 mixed formula: HME exception reported with stage");

        // FormulaGate rejection keeps all ink.
        Fixture gateReject = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        gateReject.recText = "中x=1";
        gateReject.mixedEnabled = true;
        gateReject.formulaEnabled = true;
        gateReject.latex = "ab";
        Converter.Outcome gateOut = gateReject.run();
        check(!gateOut.converted && !gateOut.failed, "v115 mixed formula: gate rejection skipped");
        check(gateReject.page.sameElements(orig) && gateReject.page.ops.isEmpty(),
                "v115 mixed formula: gate rejection keeps all ink");

        // Formula build exception keeps all ink.
        Fixture buildThrow = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        buildThrow.recText = "中x=1";
        buildThrow.mixedEnabled = true;
        buildThrow.formulaEnabled = true;
        buildThrow.latex = "x=1";
        buildThrow.formulaBuildThrows = true;
        Converter.Outcome buildOut = buildThrow.run();
        check(!buildOut.converted && !buildOut.failed, "v115 mixed formula: build exception skipped");
        check(buildThrow.page.sameElements(orig) && buildThrow.page.ops.isEmpty(),
                "v115 mixed formula: build exception keeps all ink");
        check(buildThrow.formulaFailures.contains("build:IllegalStateException"),
                "v115 mixed formula: build exception reported with stage");

        // Append failure rolls back completely in the single transaction.
        Fixture appendFail = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        appendFail.recText = "中x=1";
        appendFail.mixedEnabled = true;
        appendFail.formulaEnabled = true;
        appendFail.latex = "x=1";
        appendFail.page.failAppendCall = 1;
        Converter.Outcome appendOut = appendFail.run();
        check(!appendOut.converted && appendOut.failed, "v115 mixed formula: append failure reported");
        check(!appendOut.rollbackIncomplete, "v115 mixed formula: append failure rollback complete");
        check(appendFail.page.sameElements(orig), "v115 mixed formula: append failure keeps all ink");

        // Remove failure during the mixed transaction restores all originals.
        Fixture removeFail = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        removeFail.recText = "中x=1";
        removeFail.mixedEnabled = true;
        removeFail.formulaEnabled = true;
        removeFail.latex = "x=1";
        removeFail.page.failRemove.add(orig.get(2));
        Converter.Outcome removeOut = removeFail.run();
        check(!removeOut.converted && removeOut.failed, "v115 mixed formula: remove failure reported");
        check(!removeOut.rollbackIncomplete, "v115 mixed formula: remove failure rollback complete");
        check(removeFail.page.sameElements(orig), "v115 mixed formula: remove failure restores all ink");

        // Pure CJK path still converts with mixed+formula enabled.
        Fixture pureCjk = new Fixture(gongStrokes(), 0, 2);
        pureCjk.recText = "工";
        pureCjk.mixedEnabled = true;
        pureCjk.formulaEnabled = true;
        Converter.Outcome pureCjkOut = pureCjk.run();
        check(pureCjkOut.converted, "v115 mixed formula: pure CJK path preserved");
        boolean cjkLatex = false;
        for (String c : pureCjk.calls) if (c.startsWith("latex:")) cjkLatex = true;
        check(!cjkLatex, "v115 mixed formula: pure CJK never calls HME");

        // Pure formula path still works when mixed+formula are enabled.
        List<Stroke> formulaStrokes = Arrays.asList(
                line("p1", 100, 100, 200, 100, 0xFF334455),
                line("p2", 120, 100, 180, 200, 0xFF334455),
                line("p3", 210, 150, 260, 150, 0xFF334455));
        Fixture pureFormula = new Fixture(formulaStrokes, 0, 0, 1, 1, 2, 2);
        pureFormula.recText = "I";
        pureFormula.latex = "1+1=2";
        pureFormula.mixedEnabled = true;
        pureFormula.formulaEnabled = true;
        Converter.Outcome pureFormulaOut = pureFormula.run();
        check(pureFormulaOut.converted, "v115 mixed formula: pure formula path preserved");
        checkEq(pureFormulaOut.removed, 3, "v115 mixed formula: pure formula removes all strokes");

        // Mixed mode off keeps everything even when formula mode is on.
        Fixture mixedOff = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        mixedOff.recText = "中x=1";
        mixedOff.formulaEnabled = true;
        mixedOff.latex = "x=1";
        Converter.Outcome offOut = mixedOff.run();
        check(!offOut.converted && !offOut.failed, "v115 mixed formula: mixed off keeps line");
        check(mixedOff.page.sameElements(orig) && mixedOff.page.ops.isEmpty(),
                "v115 mixed formula: mixed off keeps all ink");
    }
}