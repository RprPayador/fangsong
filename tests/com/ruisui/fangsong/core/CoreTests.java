package com.ruisui.fangsong.core;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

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
        testPageTrackerWeakRefs();
        testPageTrackerEmptyPredicateAndStateRecovery();
        testPageTrackerForceBaselineCrossPageIsolation();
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
        testOcrProtocolAndMetadataV116();
        testOcrDictionaryAndDecoderV116();
        testOcrLineRendererV116();
        testOcrTextAlignerV116();
        testOcrTextRefinerV116();
        testConverterOcrIntegrationV116();
        testPendingBatchV116();
        testPartialErasureThenContinueV116();
        testOcrGeometryAndPerCharGateV116();
        testOcrShapeContractV117();
        testOcrBoundsAndOverflowHardening();
        testFormulaTracerV118();
        testFormulaTracerOptimizationRegressions();
        testSelectionModeAndPolicyV118();
        testSelectionBatchV118();
        testSelectionMathV118();
        testSelectionMathConversionV118();
        testSelectionBatchGroupAndMixedPlannerV118();
        testSelectionHeadingAndBoundsV118();
        testSelectionSimpleFormulaV118();
        testSelectionGroupContractV118();
        testSelectionMathContextV118();
        testTextRunGuardV118();
        testTextRunGuardBoundsAndTwoPass();
        testSelectionMixedAndTextV118();
        testSelectionDeviceCasesV118();
        testSelectionSingleRowTextV118();
        testSelectionEvidenceRulesV118();
        testToolbarMasterAndPanelV118();
        testToolbarVisibilityV118();
        testConversionPreferencePersistenceR20();
        testSelectionTextLineMaskV118();
        testSelectionClusterFakeCjkV118();
        testSelectionRegressionSetV118();
        testSelectionAnchorAndLongLineV118();
        testSelectionAnnotationLineV118();
        testSelectionAnnotatedLineKeepV118();
        testConverterFormulaVectorV118();
        testSelectionOcrFallbackR21();
        testSelectionOcrNarrowPeakFallback();
        testSelectionFormulaFallbackR21();
        testHandwrittenMathGlyphsR22();
        testHandwrittenFormulaRendererR22();
        testHandwrittenGlyphsR23();
        testHandwrittenFormulaRendererR23();
        testHandwrittenFormulaR24();
        testOcrAccessPolicy();
        testMultilineSelectionMathMaskAndFallback();
        testOcrPrefetchPolicy();
        testFormulaPrecheckAndMixedFallback();
        testOcrCtcDecoderFloatBuffer();
        testBrushProfileDominantPenName();
        testToolbarThemeSpec();
        testToolbarIdRegistry();
        testGlyphStreamReader();
        testGlyphLruCache();
        testGlyphPrewarmCoordinator();
        testOcrClientBufferAndSessionGuard();
        testFaultLogPolicy();
        testSelectionFailureStateDistinction();
        testInlineRewriteAndBidirectionalOverlap();
        testMarkerFilterScaleAndGlyphAspect();
        testOcrConnectionStateMachine();
        testOcrScratchBufferReuseAndEquivalence();
        testOcrModelCacheStreamingVerification();
        testOcrIdlePolicyStateMachine();
        testSpatialGroupsLeadingDotGuard();
        testAuthoritativeBaselineShrinkAndPartialErase();
        testSelectionContextReuseAndSplit();
        testSelectionAutoCoexistenceAndToolPolicy();
        testTwoRowChineseInteriorHorizontalsAndFractions();
        testCursiveAndOcrPipelineImprovements();
        testMixedFormulaUnicodeSymbols();
        testGuardedPageObjectListReadsPreventReentry();
        testMultiRowMixedBoxSelectionFallback();
        testHostLifecyclePolicy();
        testNoteListenerProxyHandler();
        testStrokeRenderPipelineOptimizations();
        testPageTrackerLazyObjectKeyProvider();
        testObjectKeyIndexAndCoreHashEquivalence();
        testChineseLexiconRealAssets();
        testBertWordPieceTokenizerRealAssets();
        testOcrCtcDecoderTopKParity();
        testOcrIpcCodecAndBuffer();
        testOcrModelCacheGzipAndValidation();
        testClosedSetRescorerAndPageContext();
        testLiveDeviceFiveBugRegressions();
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

        List<Stroke> removedRefs() {
            ArrayList<Stroke> out = new ArrayList<Stroke>();
            for (String op : ops) {
                if (!op.startsWith("remove:")) continue;
                String id = op.substring("remove:".length());
                for (Stroke s : objects) {
                    if (s.id.equals(id)) { out.add(s); break; }
                }
            }
            return out;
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

        Geom.BoxOf<Geom.Box> idBox = new Geom.BoxOf<Geom.Box>() {
            public Geom.Box boxOf(Geom.Box item) { return item; }
        };

        // Left-aligned short-line list (100px font, single-char lines, gaps 55px and 80px).
        List<Geom.Box> shortSingleCharList = Arrays.asList(
                new Geom.Box(100, 100, 200, 200),
                new Geom.Box(100, 255, 200, 355),   // gap = 55px
                new Geom.Box(100, 435, 200, 535));  // gap = 80px
        List<List<Geom.Box>> shortSingleGroups = Geom.splitSpatialGroups(shortSingleCharList, idBox);
        checkEq(shortSingleGroups.size(), 3, "left-aligned single-char list splits into 3 groups");
        if (shortSingleGroups.size() == 3) {
            checkEq(shortSingleGroups.get(0).size(), 1, "single-char list row 0 count");
            checkEq(shortSingleGroups.get(1).size(), 1, "single-char list row 1 count");
            checkEq(shortSingleGroups.get(2).size(), 1, "single-char list row 2 count");
        }

        // Left-aligned short-line list (100px font, two-char lines, gaps 55px and 80px).
        List<Geom.Box> shortTwoCharList = Arrays.asList(
                new Geom.Box(100, 100, 200, 200),
                new Geom.Box(220, 100, 320, 200),
                new Geom.Box(100, 255, 200, 355),   // gap = 55px
                new Geom.Box(220, 255, 320, 355),
                new Geom.Box(100, 435, 200, 535),   // gap = 80px
                new Geom.Box(220, 435, 320, 535));
        List<List<Geom.Box>> shortTwoGroups = Geom.splitSpatialGroups(shortTwoCharList, idBox);
        checkEq(shortTwoGroups.size(), 3, "left-aligned two-char list splits into 3 groups");
        if (shortTwoGroups.size() == 3) {
            checkEq(shortTwoGroups.get(0).size(), 2, "two-char list row 0 count");
            checkEq(shortTwoGroups.get(1).size(), 2, "two-char list row 1 count");
            checkEq(shortTwoGroups.get(2).size(), 2, "two-char list row 2 count");
        }

        // Same-batch upward write-back: lower line at y=500, then upper line at y=220.
        Geom.Box lower1 = new Geom.Box(100, 450, 200, 550);
        Geom.Box lower2 = new Geom.Box(220, 450, 320, 550);
        Geom.Box upper1 = new Geom.Box(100, 170, 200, 270);
        Geom.Box upper2 = new Geom.Box(220, 170, 320, 270);
        List<List<Geom.Box>> upwardGroups = Geom.splitSpatialGroups(
                Arrays.asList(lower1, lower2, upper1, upper2), idBox);
        checkEq(upwardGroups.size(), 2, "same-batch upward write-back splits into 2 groups");
        if (upwardGroups.size() == 2) {
            checkEq(upwardGroups.get(0).size(), 2, "upward write-back lower group count");
            checkEq(upwardGroups.get(1).size(), 2, "upward write-back upper group count");
            check(upwardGroups.get(0).get(0) == lower1 && upwardGroups.get(0).get(1) == lower2,
                    "upward write-back preserves lower line strokes");
            check(upwardGroups.get(1).get(0) == upper1 && upwardGroups.get(1).get(1) == upper2,
                    "upward write-back preserves upper line strokes");
        }

        // Tight top-bottom single Chinese character (100px, horizontal overlap, gaps 15px & 25px).
        List<Geom.Box> topBottomGap15 = Arrays.asList(
                new Geom.Box(100, 100, 200, 130),
                new Geom.Box(100, 145, 200, 200));  // net vertical gap = 15px
        checkEq(Geom.splitSpatialGroups(topBottomGap15, idBox).size(), 1,
                "top-bottom single char (gap 15px) stays in 1 group");
        List<Geom.Box> topBottomGap25 = Arrays.asList(
                new Geom.Box(100, 100, 200, 130),
                new Geom.Box(100, 155, 200, 200));  // net vertical gap = 25px
        checkEq(Geom.splitSpatialGroups(topBottomGap25, idBox).size(), 1,
                "top-bottom single char (gap 25px) stays in 1 group");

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
        String[] recCandidates;
        int[] recStart = new int[]{0};
        int[] recEnd = new int[]{2};
        boolean recThrow = false;
        boolean renderThrowOnSecond = false;
        boolean createNull = false;
        boolean hasGlyph = true;
        int renderCount = 0;
        boolean mixedEnabled = false;
        boolean formulaEnabled = false;
        final HashSet<Character> missingGlyphs = new HashSet<Character>();
        Converter.TextRefiner<Stroke> textRefiner;
        String latex = "";
        boolean formulaBuildNull = false;
        boolean formulaBuildThrows = false;
        List<Stroke> formulaOverride = null;
        boolean formulaThrow = false;
        final List<String> formulaFailures = new ArrayList<String>();
        final List<Integer> formulaColors = new ArrayList<Integer>();
        final List<String> formulaBoxes = new ArrayList<String>();
        final List<String> selectionObserverEvents = new ArrayList<String>();
        final List<String> selectionDecisions = new ArrayList<String>();
        final List<String> formulaDecisions = new ArrayList<String>();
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
                    r.candidates = recCandidates != null ? recCandidates.clone() : new String[]{recText};
                    r.start = recStart.clone();
                    r.end = recEnd.clone();
                    return r;
                }
            };
            Converter.GlyphFactory<Stroke> glyph = new Converter.GlyphFactory<Stroke>() {
                @Override public boolean hasGlyph(char ch) {
                    calls.add("hasGlyph:" + ch);
                    if (missingGlyphs.contains(ch)) return false;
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
                    if (formulaOverride != null) return new ArrayList<Stroke>(formulaOverride);
                    ArrayList<Stroke> list = new ArrayList<Stroke>();
                    list.add(new Stroke("formula-image", Arrays.asList(
                            new Geom.Point(box.left, box.top),
                            new Geom.Point(box.right, box.bottom)), color));
                    return list;
                }
            };
            Converter<Stroke> converter = new Converter<Stroke>(rec, glyph, page, adapter, obs,
                    formulaFactory, formulaDiagnostics, mixedEnabled, formulaEnabled,
                    null, null, textRefiner);
            outcome = converter.convertLine(strokes);
            calls.add("pageOps:" + page.ops.size());
            return outcome;
        }

        Converter.SelectionOutcome<Stroke> runSelection() {
            return runSelection(true);
        }

        Converter.SelectionOutcome<Stroke> runSelection(final boolean allowFormula) {
            return runSelection(allowFormula, false);
        }

        Converter.SelectionOutcome<Stroke> runSelection(final boolean allowFormula,
                final boolean ignoreMathMask) {
            Converter.StrokeAdapter<Stroke> adapter = new Converter.StrokeAdapter<Stroke>() {
                @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                @Override public int color(Stroke s) { return s.color; }
            };
            Converter.Recognizer<Stroke> rec = new Converter.Recognizer<Stroke>() {
                @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                    calls.add("recognize:" + candidates.size());
                    Converter.Recognition r = new Converter.Recognition();
                    r.text = recText;
                    r.candidates = recCandidates != null ? recCandidates.clone() : new String[]{recText};
                    r.start = recStart.clone();
                    r.end = recEnd.clone();
                    return r;
                }
            };
            Converter.GlyphFactory<Stroke> glyph = new Converter.GlyphFactory<Stroke>() {
                @Override public boolean hasGlyph(char ch) { return true; }
                @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color) {
                    renderCount++;
                    calls.add("render:" + ch);
                    ArrayList<StrokeSpec> list = new ArrayList<StrokeSpec>();
                    list.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, 2f,
                            new float[]{cell.centerX() - 5f, cell.centerX() + 5f},
                            new float[]{cell.centerY(), cell.centerY()},
                            new float[]{0.9f, 0.9f}, new int[]{0, 8}));
                    return list;
                }
                @Override public Stroke create(StrokeSpec spec) {
                    calls.add("create");
                    List<Geom.Point> pts = new ArrayList<Geom.Point>();
                    for (int i = 0; i < spec.xs.length; i++) {
                        pts.add(new Geom.Point(spec.xs[i], spec.ys[i]));
                    }
                    return new Stroke("g" + calls.size(), pts, spec.color);
                }
            };
            Converter.FormulaFactory<Stroke> formulaFactory =
                    new Converter.FormulaFactory<Stroke>() {
                @Override public String recognizeLatex(List<Stroke> strokes) {
                    calls.add("latex:" + strokes.size());
                    return latex;
                }
                @Override public List<Stroke> buildObjects(String value, Geom.Box box, int color) {
                    calls.add("buildFormula:" + value);
                    if (formulaOverride != null) return new ArrayList<Stroke>(formulaOverride);
                    ArrayList<Stroke> list = new ArrayList<Stroke>();
                    list.add(new Stroke("formula-object", Arrays.asList(
                            new Geom.Point(box.left, box.top),
                            new Geom.Point(box.right, box.bottom)), color));
                    return list;
                }
            };
            Replacement.Observer<Stroke> selectionObserver = new Replacement.Observer<Stroke>() {
                @Override public void beforeRemove(List<Stroke> originals, List<Stroke> additions) {
                    selectionObserverEvents.add("before:" + originals.size() + "->" + additions.size());
                }
                @Override public void onCommitted(List<Stroke> originals, List<Stroke> additions) {
                    selectionObserverEvents.add("committed");
                }
                @Override public void onRolledBack(List<Stroke> originals, List<Stroke> additions,
                        boolean complete) {
                    selectionObserverEvents.add("rolledBack:" + complete);
                }
            };
            Converter<Stroke> converter = new Converter<Stroke>(rec, glyph, page, adapter,
                    selectionObserver, formulaFactory, null, true, true, null, null, textRefiner);
            converter.setDecisionSink(new Converter.DecisionSink() {
                @Override public void onSelectionDecision(String scope, int cjkChars,
                        int cjkMapped, boolean textEvidence, boolean singleRowText) {
                    selectionDecisions.add(scope + ":cjk=" + cjkChars + ":mapped=" + cjkMapped
                            + ":evidence=" + textEvidence + ":single=" + singleRowText);
                }
                @Override public void onFormulaDecision(String scope, boolean accepted,
                        String reason) {
                    formulaDecisions.add(scope + ":" + accepted + ":" + reason);
                }
            });
            Converter.SelectionOutcome<Stroke> out =
                    converter.convertSelectionLine(strokes, allowFormula, ignoreMathMask);
            outcome = out.outcome;
            return out;
        }

        Converter.SelectionOutcome<Stroke> runSelectionGroup() {
            Converter.StrokeAdapter<Stroke> adapter = new Converter.StrokeAdapter<Stroke>() {
                @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                @Override public int color(Stroke s) { return s.color; }
            };
            Converter.Recognizer<Stroke> rec = new Converter.Recognizer<Stroke>() {
                @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                    calls.add("recognize:" + candidates.size());
                    Converter.Recognition r = new Converter.Recognition();
                    r.text = recText;
                    r.candidates = recCandidates != null ? recCandidates.clone() : new String[]{recText};
                    r.start = recStart.clone();
                    r.end = recEnd.clone();
                    return r;
                }
            };
            Converter.GlyphFactory<Stroke> glyph = new Converter.GlyphFactory<Stroke>() {
                @Override public boolean hasGlyph(char ch) { return true; }
                @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color) {
                    renderCount++;
                    calls.add("render:" + ch);
                    ArrayList<StrokeSpec> list = new ArrayList<StrokeSpec>();
                    list.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, 2f,
                            new float[]{cell.centerX() - 5f, cell.centerX() + 5f},
                            new float[]{cell.centerY(), cell.centerY()},
                            new float[]{0.9f, 0.9f}, new int[]{0, 8}));
                    return list;
                }
                @Override public Stroke create(StrokeSpec spec) {
                    calls.add("create");
                    List<Geom.Point> pts = new ArrayList<Geom.Point>();
                    for (int i = 0; i < spec.xs.length; i++) {
                        pts.add(new Geom.Point(spec.xs[i], spec.ys[i]));
                    }
                    return new Stroke("g" + calls.size(), pts, spec.color);
                }
            };
            Converter.FormulaFactory<Stroke> formulaFactory =
                    new Converter.FormulaFactory<Stroke>() {
                @Override public String recognizeLatex(List<Stroke> strokes) {
                    calls.add("latex:" + strokes.size());
                    return latex;
                }
                @Override public List<Stroke> buildObjects(String value, Geom.Box box, int color) {
                    calls.add("buildFormula:" + value);
                    if (formulaOverride != null) return new ArrayList<Stroke>(formulaOverride);
                    ArrayList<Stroke> list = new ArrayList<Stroke>();
                    list.add(new Stroke("formula-object", Arrays.asList(
                            new Geom.Point(box.left, box.top),
                            new Geom.Point(box.right, box.bottom)), color));
                    return list;
                }
            };
            Converter<Stroke> converter = new Converter<Stroke>(rec, glyph, page, adapter, null,
                    formulaFactory, null, true, true, null, null, textRefiner);
            Converter.SelectionOutcome<Stroke> out = converter.convertSelectionGroup(strokes);
            outcome = out == null ? null : out.outcome;
            return out;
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
        check(ControlProtocol.isAllowedOp(ControlProtocol.OP_SELECTION_MODE),
                "v118: selection mode op allowed");
        check("selectionmode".equals(ControlProtocol.OP_SELECTION_MODE),
                "v118: selection mode op name");
        check("selectionMode".equals(ControlProtocol.EXTRA_SELECTION_MODE),
                "v118: selection mode extra name");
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
        check(ControlProtocol.isControlTargetPackage(ControlProtocol.NOTES_PACKAGE),
                "控制广播目标包名必须接受三星笔记包名");
        check(!ControlProtocol.isControlTargetPackage(null),
                "控制广播目标包名必须拒绝 null");
        check(!ControlProtocol.isControlTargetPackage(""),
                "控制广播目标包名必须拒绝空字符串");
        check(!ControlProtocol.isControlTargetPackage("com.ruisui.fangsong"),
                "控制广播目标包名必须拒绝模块自身包名");
        check(!ControlProtocol.isControlTargetPackage("com.example.malicious"),
                "控制广播目标包名必须拒绝第三方应用包名");
        check(!ControlProtocol.isControlTargetPackage("com.samsung.android.app.notes.fake"),
                "控制广播目标包名必须拒绝前缀仿冒包名");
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

    private static void testPageTrackerEmptyPredicateAndStateRecovery() {
        PageTracker.ObjectKey a1 = new PageTracker.ObjectKey("rec-a1", 4001);
        PageTracker.ObjectKey a2 = new PageTracker.ObjectKey("rec-a2", 4002);
        PageTracker.ObjectKey b1 = new PageTracker.ObjectKey("rec-b1", 4101);
        PageTracker.ObjectKey b2 = new PageTracker.ObjectKey("rec-b2", 4102);

        // 1. forceBaseline(size=1) clears contentKeys on a non-empty page; switching away
        //    and returning to a 1-stroke snapshot must stay fail-closed (no auto conversion).
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            PageTracker.Decision fb = t.forceBaseline(wA, "rec-fb-A", 5001, 1, "history-undo");
            check(fb.accepted && !fb.scheduleAuto && fb.baseline == 1 && fb.lastSeen == 1,
                    "empty-predicate: forceBaseline(1) establishes non-empty baseline");
            PageTracker.Decision sw = t.onObservation(obs(wB, "rec-fb-B", 5002, b1, b2), true);
            check(sw.accepted && sw.pageChanged && !sw.scheduleAuto,
                    "empty-predicate: switch away from forceBaseline(1) page");
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-fb-A", 5001, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && !back.scheduleAuto,
                    "empty-predicate: return after forceBaseline(1) does not schedule auto");
            checkEq(back.baseline, 1, "empty-predicate: return after forceBaseline(1) baseline 1");
            checkEq(back.lastSeen, 1, "empty-predicate: return after forceBaseline(1) lastSeen 1");
            checkEq(back.reason, "new-page-baseline",
                    "empty-predicate: return after forceBaseline(1) uses new-page-baseline");
        }

        // 2. onObjectRemovedEvent(afterCount=1) clears contentKeys while 1 object remains
        //    (both pending=0 and pending=1 where baseline=0, lastSeen=1).
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            t.onObservation(obs(wA, "rec-rm-A", 5011, a1, a2), true);
            PageTracker.Decision rm = t.onObjectRemovedEvent(wA, "rec-rm-A", 5011, 1, 1, 0);
            check(rm.accepted && !rm.scheduleAuto && rm.baseline == 1 && rm.lastSeen == 1,
                    "empty-predicate: partial remove keeps non-empty count 1");
            t.onObservation(obs(wB, "rec-rm-B", 5012, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-rm-A", 5011, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && !back.scheduleAuto,
                    "empty-predicate: return after onObjectRemovedEvent(1) does not schedule auto");
            checkEq(back.baseline, 1,
                    "empty-predicate: return after onObjectRemovedEvent(1) baseline 1");
            checkEq(back.lastSeen, 1,
                    "empty-predicate: return after onObjectRemovedEvent(1) lastSeen 1");
            checkEq(back.reason, "new-page-baseline",
                    "empty-predicate: return after onObjectRemovedEvent(1) uses new-page-baseline");

            // Also verify baseline=0, lastSeen=1 (remainingPendingCount=1) is not empty.
            PageTracker tPending = new PageTracker();
            tPending.onObservation(obs(wA, "rec-rmp-A", 5013, a1, a2), true);
            PageTracker.Decision rmp = tPending.onObjectRemovedEvent(wA, "rec-rmp-A", 5013, 1, 1, 1);
            check(rmp.accepted && rmp.baseline == 0 && rmp.lastSeen == 1,
                    "empty-predicate: partial remove with pending keeps baseline 0 lastSeen 1");
            tPending.onObservation(obs(wB, "rec-rmp-B", 5014, b1, b2), true);
            PageTracker.Decision backP = tPending.onObservation(obs(wA, "rec-rmp-A", 5013, a1), true);
            check(backP.accepted && backP.pageChanged && !backP.scheduleAuto
                    && backP.baseline == 1 && backP.lastSeen == 1,
                    "empty-predicate: baseline=0 lastSeen=1 is not treated as empty candidate");
        }

        // 3. onUserAppend(0, 1) leaves contentKeys empty before snapshot arrives; switching
        //    away and returning to a 1-stroke snapshot must not treat it as an empty candidate.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            PageTracker.Decision app = t.onUserAppend(wA, "rec-app-A", 5021, 0, 1, true);
            check(app.accepted && app.baseline == 0 && app.lastSeen == 1,
                    "empty-predicate: onUserAppend(0, 1) sets baseline 0 lastSeen 1");
            t.onObservation(obs(wB, "rec-app-B", 5022, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-app-A", 5021, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && !back.scheduleAuto,
                    "empty-predicate: return after onUserAppend(0, 1) does not schedule auto");
            checkEq(back.baseline, 1,
                    "empty-predicate: return after onUserAppend(0, 1) baseline 1");
            checkEq(back.lastSeen, 1,
                    "empty-predicate: return after onUserAppend(0, 1) lastSeen 1");
            checkEq(back.reason, "new-page-baseline",
                    "empty-predicate: return after onUserAppend(0, 1) uses new-page-baseline");
        }

        // 4. adoptPendingStart(0, 1) clears contentKeys while lastSeen=1; switching away
        //    and returning must stay fail-closed.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            PageTracker.Decision ad = t.adoptPendingStart(wA, "rec-ad-A", 5031, 0, 1, true);
            check(ad.accepted && ad.baseline == 0 && ad.lastSeen == 1,
                    "empty-predicate: adoptPendingStart(0, 1) sets baseline 0 lastSeen 1");
            t.onObservation(obs(wB, "rec-ad-B", 5032, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-ad-A", 5031, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && !back.scheduleAuto,
                    "empty-predicate: return after adoptPendingStart(0, 1) does not schedule auto");
            checkEq(back.baseline, 1,
                    "empty-predicate: return after adoptPendingStart(0, 1) baseline 1");
            checkEq(back.lastSeen, 1,
                    "empty-predicate: return after adoptPendingStart(0, 1) lastSeen 1");
            checkEq(back.reason, "new-page-baseline",
                    "empty-predicate: return after adoptPendingStart(0, 1) uses new-page-baseline");
        }

        // 5. updateBaseline(-1, -1) puts the active group in unknown-baseline state even when
        //    contentKeys is empty; switching away and returning must not schedule auto.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            t.onObservation(obs(wA, "rec-unk-A", 5041), true);
            t.updateBaseline(-1, -1);
            checkEq(t.currentBaseline(), -1, "empty-predicate: unknown baseline is -1");
            checkEq(t.currentLastSeen(), -1, "empty-predicate: unknown lastSeen is -1");
            t.onObservation(obs(wB, "rec-unk-B", 5042, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-unk-A", 5041, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && !back.scheduleAuto,
                    "empty-predicate: return after updateBaseline(-1, -1) does not schedule auto");
            checkEq(back.baseline, 1,
                    "empty-predicate: return after updateBaseline(-1, -1) baseline 1");
            checkEq(back.lastSeen, 1,
                    "empty-predicate: return after updateBaseline(-1, -1) lastSeen 1");
            checkEq(back.reason, "new-page-baseline",
                    "empty-predicate: return after updateBaseline(-1, -1) uses new-page-baseline");
        }

        // 6. Positive path: genuine blank page via forceBaseline(size=0) preserves empty
        //    candidate across page switch and schedules first stroke on return.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            t.onObservation(obs(wA, "rec-fb0-A", 5051, a1), true);
            PageTracker.Decision fb0 = t.forceBaseline(wA, "rec-fb0-A", 5051, 0, "history-cleared");
            check(fb0.accepted && !fb0.scheduleAuto && fb0.baseline == 0 && fb0.lastSeen == 0,
                    "empty-predicate: forceBaseline(0) proves blank page");
            t.onObservation(obs(wB, "rec-fb0-B", 5052, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-fb0-A", 5051, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && back.scheduleAuto,
                    "empty-predicate: return after forceBaseline(0) schedules first stroke");
            checkEq(back.baseline, 0, "empty-predicate: forceBaseline(0) return baseline 0");
            checkEq(back.lastSeen, 1, "empty-predicate: forceBaseline(0) return lastSeen 1");
            checkEq(back.reason, "empty-candidate-first-stroke",
                    "empty-predicate: forceBaseline(0) return hits empty-candidate-first-stroke");
        }

        // 7. Positive path: genuine blank page via onObjectRemovedEvent(afterCount=0) preserves
        //    empty candidate across page switch and schedules first stroke on return.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            t.onObservation(obs(wA, "rec-rm0-A", 5061, a1), true);
            PageTracker.Decision rm0 = t.onObjectRemovedEvent(wA, "rec-rm0-A", 5061, 1, 0, 0);
            check(rm0.accepted && !rm0.scheduleAuto && rm0.baseline == 0 && rm0.lastSeen == 0,
                    "empty-predicate: onObjectRemovedEvent(0) proves blank page");
            t.onObservation(obs(wB, "rec-rm0-B", 5062, b1, b2), true);
            PageTracker.Decision back = t.onObservation(obs(wA, "rec-rm0-A", 5061, a1), true);
            check(back.accepted && back.pageChanged && back.clearUndo && back.scheduleAuto,
                    "empty-predicate: return after onObjectRemovedEvent(0) schedules first stroke");
            checkEq(back.baseline, 0,
                    "empty-predicate: onObjectRemovedEvent(0) return baseline 0");
            checkEq(back.lastSeen, 1,
                    "empty-predicate: onObjectRemovedEvent(0) return lastSeen 1");
            checkEq(back.reason, "empty-candidate-first-stroke",
                    "empty-predicate: onObjectRemovedEvent(0) hits empty-candidate-first-stroke");
        }

        // 8. Positive path: initial blank snapshot preserves empty candidate across switches
        //    initiated by onObservation, onUserAppend, and adoptPendingStart.
        {
            PageTracker tObs = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            tObs.onObservation(obs(wA, "rec-init-A", 5071), true);
            tObs.onObservation(obs(wB, "rec-init-B", 5072, b1, b2), true);
            PageTracker.Decision backObs = tObs.onObservation(obs(wA, "rec-init-A", 5071, a1), true);
            check(backObs.accepted && backObs.scheduleAuto && backObs.baseline == 0
                    && backObs.lastSeen == 1 && "empty-candidate-first-stroke".equals(backObs.reason),
                    "empty-predicate: initial blank survives onObservation switch");

            PageTracker tApp = new PageTracker();
            tApp.onObservation(obs(wA, "rec-init2-A", 5073), true);
            tApp.onUserAppend(wB, "rec-init2-B", 5074, 0, 1, true);
            PageTracker.Decision backApp = tApp.onObservation(obs(wA, "rec-init2-A", 5073, a1), true);
            check(backApp.accepted && backApp.scheduleAuto && backApp.baseline == 0
                    && backApp.lastSeen == 1 && "empty-candidate-first-stroke".equals(backApp.reason),
                    "empty-predicate: initial blank survives onUserAppend switch");

            PageTracker tAd = new PageTracker();
            tAd.onObservation(obs(wA, "rec-init3-A", 5075), true);
            tAd.adoptPendingStart(wB, "rec-init3-B", 5076, 0, 1, true);
            PageTracker.Decision backAd = tAd.onObservation(obs(wA, "rec-init3-A", 5075, a1), true);
            check(backAd.accepted && backAd.scheduleAuto && backAd.baseline == 0
                    && backAd.lastSeen == 1 && "empty-candidate-first-stroke".equals(backAd.reason),
                    "empty-predicate: initial blank survives adoptPendingStart switch");
        }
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

        // Nested delegation: appendObjectList (before=4, added=2 -> 4..6) delegates
        // internally to appendObject (4..5 then 5..6). When the outer
        // appendObjectList callback fires afterward with its isolated before=4,
        // baseline and lastSeen stay unchanged and debounce is not re-armed.
        PageTracker t5 = new PageTracker();
        Object nestedPage = new Object();
        PageTracker.Decision inner1 = t5.onUserAppend(nestedPage, "nested-page", 801, 4, 5, true);
        check(inner1.accepted && inner1.pageChanged && inner1.scheduleAuto,
                "append nested: inner appendObject #1 establishes baseline and schedules");
        checkEq(inner1.baseline, 4, "append nested: inner #1 baseline 4");
        checkEq(inner1.lastSeen, 5, "append nested: inner #1 lastSeen 5");
        PageTracker.Decision inner2 = t5.onUserAppend(nestedPage, "nested-page", 801, 5, 6, true);
        check(inner2.accepted && !inner2.pageChanged && inner2.scheduleAuto,
                "append nested: inner appendObject #2 advances lastSeen and reschedules");
        checkEq(inner2.baseline, 4, "append nested: inner #2 baseline stays 4");
        checkEq(inner2.lastSeen, 6, "append nested: inner #2 lastSeen 6");
        PageTracker.Decision outerList = t5.onUserAppend(nestedPage, "nested-page", 801, 4, 6, true);
        check(outerList.accepted && !outerList.pageChanged && !outerList.scheduleAuto,
                "append nested: outer appendObjectList keeps state idempotent without re-arming debounce");
        checkEq(outerList.baseline, 4, "append nested: outer baseline unchanged");
        checkEq(outerList.lastSeen, 6, "append nested: outer lastSeen unchanged");
        checkEq(outerList.groupId, inner1.groupId, "append nested: outer keeps group id");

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
        check(!snapshot.scheduleAuto && snapshot.baseline == 2 && snapshot.lastSeen == 2,
                "force baseline: snapshot after restore never re-converts and shrinks baseline to live size");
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

        // 转义花括号与可选根次回归用例
        check(FormulaGate.isPlausible("\\frac{\\left\\{a\\right.}{b}", 6),
                "公式门禁：分式内含 \\left\\{ 与 \\right. 应通过");
        check(FormulaGate.isPlausible("\\frac{a\\}}{b}", 5),
                "公式门禁：分式内含转义右花括号 \\} 应通过");
        check(FormulaGate.isPlausible("\\sqrt{\\left\\{x\\right.}", 5),
                "公式门禁：根式内含 \\left\\{ 与 \\right. 应通过");
        check(FormulaGate.isPlausible("\\sqrt[3]{x}", 5),
                "公式门禁：带可选根次 \\sqrt[3]{x} 应通过");
        check(FormulaGate.isPlausible("\\sqrt[n+1]{x}", 6),
                "公式门禁：带表达式根次 \\sqrt[n+1]{x} 应通过");
        check(!FormulaGate.isPlausible("\\frac{a}{b\\", 5),
                "公式门禁：分式内悬空反斜杠应拒绝");
        check(!FormulaGate.isPlausible("\\frac{a\\}{b}", 5),
                "公式门禁：分式内转义右花括号导致分组未闭合应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[]{x}", 5),
                "公式门禁：空根次 \\sqrt[]{x} 应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[  ]{x}", 5),
                "公式门禁：仅空白根次 \\sqrt[  ]{x} 应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[3{x}", 5),
                "公式门禁：根次方括号未闭合应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[3\\]{x}", 5),
                "公式门禁：根次内转义右方括号导致未闭合应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[3\\", 5),
                "公式门禁：根次内悬空反斜杠应拒绝");
        check(!FormulaGate.isPlausible("\\sqrt[\\unknown]{x}", 5),
                "公式门禁：根次内含未知命令应拒绝");

        StringBuilder maxDepth = new StringBuilder();
        for (int i = 0; i < FormulaGate.MAX_BRACE_DEPTH; i++) maxDepth.append('{');
        maxDepth.append('x');
        for (int i = 0; i < FormulaGate.MAX_BRACE_DEPTH; i++) maxDepth.append('}');
        check(FormulaGate.isPlausible(maxDepth.toString(), 4),
                "公式门禁：达到 MAX_BRACE_DEPTH 的嵌套花括号应通过");

        StringBuilder overDepth = new StringBuilder("\\frac{");
        for (int i = 0; i < FormulaGate.MAX_BRACE_DEPTH; i++) overDepth.append('{');
        overDepth.append('x');
        for (int i = 0; i < FormulaGate.MAX_BRACE_DEPTH; i++) overDepth.append('}');
        overDepth.append("}{b}");
        check(!FormulaGate.isPlausible(overDepth.toString(), 4),
                "公式门禁：分式内超过 MAX_BRACE_DEPTH 的嵌套花括号应拒绝");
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
        final List<Geom.Box> barrierBoxes = new ArrayList<Geom.Box>(boxes);
        barrierBoxes.add(new Geom.Box(470, 150, 520, 150));
        barrierBoxes.add(new Geom.Box(540, 100, 540, 200));
        MixedFormulaPlanner.BoxLookup barrierLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) {
                return i >= 0 && i < barrierBoxes.size() ? barrierBoxes.get(i) : null;
            }
        };
        List<MixedFormulaPlanner.Segment> barrier = MixedFormulaPlanner.plan(
                "中，x=1", new int[]{0, 2, 4, 5, 6}, new int[]{1, 3, 4, 5, 6}, 7,
                glyphs, barrierLookup);
        check(barrier != null && barrier.size() == 2
                && barrier.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && barrier.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                && barrier.get(1).strokeStart == 4 && barrier.get(1).strokeEnd == 6,
                "v115 mixed planner: punctuation barrier keeps its strokes out of segments");
        List<MixedFormulaPlanner.Segment> plainAfterPunct = MixedFormulaPlanner.plan(
                "中，x", new int[]{0, 2, 4}, new int[]{1, 3, 4}, 5, glyphs, boxLookup);
        check(plainAfterPunct != null && plainAfterPunct.size() == 1
                && plainAfterPunct.get(0).kind == MixedFormulaPlanner.Kind.CJK,
                "v115 mixed planner: single letter after punctuation is downgraded to plain text");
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

        // 跨行折返（上一行右侧与下一行左侧，负水平间距 + 垂直分离）不应误合并
        final List<Geom.Box> wrapBoxes = Arrays.asList(
                new Geom.Box(100, 100, 180, 150), // 中
                new Geom.Box(400, 100, 450, 150), // a
                new Geom.Box(460, 125, 500, 125), // =
                new Geom.Box(510, 100, 550, 150), // 1
                new Geom.Box(100, 300, 150, 350), // b
                new Geom.Box(160, 325, 200, 325), // =
                new Geom.Box(210, 300, 250, 350)); // 2
        MixedFormulaPlanner.BoxLookup wrapLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) {
                return i >= 0 && i < wrapBoxes.size() ? wrapBoxes.get(i) : null;
            }
        };
        List<MixedFormulaPlanner.Segment> wrapSegs = MixedFormulaPlanner.plan(
                "中a=1 b=2",
                new int[]{0, 1, 2, 3, -1, 4, 5, 6},
                new int[]{0, 1, 2, 3, -1, 4, 5, 6},
                7, glyphs, wrapLookup);
        check(wrapSegs != null && wrapSegs.size() == 3
                && wrapSegs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && wrapSegs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                && wrapSegs.get(1).strokeStart == 1 && wrapSegs.get(1).strokeEnd == 3
                && wrapSegs.get(2).kind == MixedFormulaPlanner.Kind.FORMULA
                && wrapSegs.get(2).strokeStart == 4 && wrapSegs.get(2).strokeEnd == 6,
                "混排规划：跨行折返公式片段不得误合并");

        // 同列跨行（窄笔画负间距较小但垂直分离明显）不应误合并
        final List<Geom.Box> sameColBoxes = Arrays.asList(
                new Geom.Box(100, 100, 110, 180), // a=1 合并包围盒窄列上行
                new Geom.Box(112, 140, 118, 140),
                new Geom.Box(120, 100, 126, 180),
                new Geom.Box(100, 220, 110, 300), // b=2 合并包围盒同列下行
                new Geom.Box(112, 260, 118, 260),
                new Geom.Box(120, 220, 126, 300));
        MixedFormulaPlanner.BoxLookup sameColLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) {
                return i >= 0 && i < sameColBoxes.size() ? sameColBoxes.get(i) : null;
            }
        };
        List<MixedFormulaPlanner.Segment> sameColSegs = MixedFormulaPlanner.plan(
                "a=1 b=2",
                new int[]{0, 1, 2, -1, 3, 4, 5},
                new int[]{0, 1, 2, -1, 3, 4, 5},
                6, glyphs, sameColLookup);
        check(sameColSegs != null && sameColSegs.size() == 2
                && sameColSegs.get(0).strokeStart == 0 && sameColSegs.get(0).strokeEnd == 2
                && sameColSegs.get(1).strokeStart == 3 && sameColSegs.get(1).strokeEnd == 5,
                "混排规划：同列跨行公式片段不得误合并");

        // 显式换行分隔（\n 与 \r\n）即使包围盒位于同行也不应合并
        List<MixedFormulaPlanner.Segment> newlineSegs = MixedFormulaPlanner.plan(
                "中x=1\ny=2",
                new int[]{0, 2, 3, 4, -1, 5, 6, 7},
                new int[]{1, 2, 3, 4, -1, 5, 6, 7},
                8, glyphs, null);
        check(newlineSegs != null && newlineSegs.size() == 3
                && newlineSegs.get(1).strokeStart == 2 && newlineSegs.get(1).strokeEnd == 4
                && newlineSegs.get(2).strokeStart == 5 && newlineSegs.get(2).strokeEnd == 7,
                "混排规划：显式换行符 \\n 分隔的公式片段不得合并");
        List<MixedFormulaPlanner.Segment> crlfSegs = MixedFormulaPlanner.plan(
                "中x=1\r\ny=2",
                new int[]{0, 2, 3, 4, -1, -1, 5, 6, 7},
                new int[]{1, 2, 3, 4, -1, -1, 5, 6, 7},
                8, glyphs, null);
        check(crlfSegs != null && crlfSegs.size() == 3
                && crlfSegs.get(1).strokeStart == 2 && crlfSegs.get(1).strokeEnd == 4
                && crlfSegs.get(2).strokeStart == 5 && crlfSegs.get(2).strokeEnd == 7,
                "混排规划：显式换行符 \\r\\n 分隔的公式片段不得合并");

        // 同行轻微负水平重叠（手写倾斜）与扁平符号/上标仍应正常合并
        final List<Geom.Box> slantBoxes = Arrays.asList(
                new Geom.Box(100, 100, 180, 200), // 中
                new Geom.Box(220, 100, 300, 200), // x
                new Geom.Box(280, 150, 350, 150), // =（与 x 存在 -20px 轻微水平重叠且扁平）
                new Geom.Box(340, 80, 380, 130)); // 1（轻微上标偏移且与 = 轻微重叠 -10px）
        MixedFormulaPlanner.BoxLookup slantLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) {
                return i >= 0 && i < slantBoxes.size() ? slantBoxes.get(i) : null;
            }
        };
        List<MixedFormulaPlanner.Segment> slantSegs = MixedFormulaPlanner.plan(
                "中x = 1",
                new int[]{0, 1, -1, 2, -1, 3},
                new int[]{0, 1, -1, 2, -1, 3},
                4, glyphs, slantLookup);
        check(slantSegs != null && slantSegs.size() == 2
                && slantSegs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                && slantSegs.get(1).strokeStart == 1 && slantSegs.get(1).strokeEnd == 3,
                "混排规划：同行轻微重叠与扁平符号/上标偏移应正常合并");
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

        // Overlapping segmentation is rejected by both planners, keeping all ink and never calling HME.
        List<Stroke> ambigStrokes = Arrays.asList(
                line("a1", 100, 100, 200, 100, 0xFF112233),
                line("a2", 150, 100, 150, 200, 0xFF112233),
                line("a3", 260, 100, 340, 200, 0xFF112233),
                line("a4", 360, 100, 420, 200, 0xFF112233));
        Fixture ambig = new Fixture(ambigStrokes, 0, 1, 1, 2, 3, 3);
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

        // HME exception downgrades formula segment (keeps formula ink) while converting CJK.
        Fixture hmeThrow = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        hmeThrow.recText = "中x=1";
        hmeThrow.mixedEnabled = true;
        hmeThrow.formulaEnabled = true;
        hmeThrow.formulaThrow = true;
        Converter.Outcome throwOut = hmeThrow.run();
        check(throwOut.converted && !throwOut.failed,
                "v115 mixed formula: HME exception falls back to CJK conversion");
        checkEq(throwOut.text, "中", "v115 mixed formula: HME exception converts CJK only");
        checkEq(throwOut.removed, 2, "v115 mixed formula: HME exception removes only CJK strokes");
        check(!hmeThrow.page.ops.contains("remove:f1")
                && !hmeThrow.page.ops.contains("remove:f2")
                && !hmeThrow.page.ops.contains("remove:f3"),
                "v115 mixed formula: HME exception preserves formula ink");
        check(hmeThrow.formulaFailures.contains("recognize:IllegalStateException"),
                "v115 mixed formula: HME exception reported with stage");

        // FormulaGate rejection downgrades formula segment while converting CJK.
        Fixture gateReject = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        gateReject.recText = "中x=1";
        gateReject.mixedEnabled = true;
        gateReject.formulaEnabled = true;
        gateReject.latex = "ab";
        Converter.Outcome gateOut = gateReject.run();
        check(gateOut.converted && !gateOut.failed,
                "v115 mixed formula: gate rejection falls back to CJK conversion");
        checkEq(gateOut.text, "中", "v115 mixed formula: gate rejection converts CJK only");
        check(!gateReject.page.ops.contains("remove:f1")
                && !gateReject.page.ops.contains("remove:f2")
                && !gateReject.page.ops.contains("remove:f3"),
                "v115 mixed formula: gate rejection preserves formula ink");

        // Formula build exception downgrades formula segment while converting CJK.
        Fixture buildThrow = new Fixture(orig, 0, 1, 2, 2, 3, 3, 4, 4);
        buildThrow.recText = "中x=1";
        buildThrow.mixedEnabled = true;
        buildThrow.formulaEnabled = true;
        buildThrow.latex = "x=1";
        buildThrow.formulaBuildThrows = true;
        Converter.Outcome buildOut = buildThrow.run();
        check(buildOut.converted && !buildOut.failed,
                "v115 mixed formula: build exception falls back to CJK conversion");
        checkEq(buildOut.text, "中", "v115 mixed formula: build exception converts CJK only");
        check(!buildThrow.page.ops.contains("remove:f1")
                && !buildThrow.page.ops.contains("remove:f2")
                && !buildThrow.page.ops.contains("remove:f3"),
                "v115 mixed formula: build exception preserves formula ink");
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

    // ---------- v116: offline PP-OCRv5 text refinement ----------

    private static final class FakeOcrClient implements OcrClient {
        OcrResponse response;
        boolean throwsError;
        int calls;
        LineImage lastImage;

        @Override public OcrResponse recognize(LineImage image, long timeoutMs) {
            calls++;
            lastImage = image;
            if (throwsError) throw new RuntimeException("ocr failed");
            return response;
        }
    }

    private static List<List<Geom.Point>> threeCharPoints() {
        ArrayList<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>();
        float[] centers = new float[]{100f, 300f, 500f};
        for (int i = 0; i < 3; i++) {
            float cx = centers[i];
            pts.add(Arrays.asList(new Geom.Point(cx - 30f, 20f),
                    new Geom.Point(cx + 30f, 20f),
                    new Geom.Point(cx, 110f)));
        }
        return pts;
    }

    private static OcrResult ocrForCenters(String text, float lineConf,
            List<List<Geom.Point>> points, float[] charSteady, float charConf) {
        LineImage image = OcrLineRenderer.render(points);
        check(image != null, "ocr test: line image renders");
        float[] centers = new float[points.size()];
        for (int i = 0; i < points.size(); i++) {
            Geom.Box b = Geom.bbox(points.get(i));
            centers[i] = image.projectX(b.centerX());
        }
        float[] cc = new float[text.length()];
        float[] cs = new float[text.length()];
        float[] ce = new float[text.length()];
        for (int i = 0; i < text.length(); i++) {
            cc[i] = charConf;
            float c = (charSteady != null && i < charSteady.length) ? charSteady[i] : centers[i];
            cs[i] = c - 0.03f;
            ce[i] = c + 0.03f;
        }
        float[] cm = new float[text.length()];
        for (int i = 0; i < cm.length; i++) cm[i] = charConf * 0.9f;
        return new OcrResult(text, lineConf, cc, cm, cs, ce);
    }

    private static OcrResult ocrFromCenters(String text, float lineConf,
            float[] centers, float charConf) {
        float[] cc = new float[text.length()];
        float[] cm = new float[text.length()];
        float[] cs = new float[text.length()];
        float[] ce = new float[text.length()];
        for (int i = 0; i < text.length(); i++) {
            cc[i] = charConf;
            cm[i] = charConf * 0.9f;
            cs[i] = centers[i] - 0.03f;
            ce[i] = centers[i] + 0.03f;
        }
        return new OcrResult(text, lineConf, cc, cm, cs, ce);
    }

    private static Converter.Recognition hwr(String text, int[] start, int[] end) {
        Converter.Recognition r = new Converter.Recognition();
        r.text = text;
        r.candidates = new String[]{text};
        r.start = start;
        r.end = end;
        return r;
    }

    private static void testOcrProtocolAndMetadataV116() {
        checkEq(OcrProtocol.OUTPUT_DIM, 18385, "v116: model output dim = blank + dict + space");
        checkEq(OcrProtocol.DICT_ENTRIES + 2, OcrProtocol.OUTPUT_DIM, "v116: dict/output dim consistency");
        checkEq(OcrProtocol.MODEL_SHA256.length(), 64, "v116: model sha256 length");
        checkEq(OcrProtocol.DICT_SHA256.length(), 64, "v116: dict sha256 length");
        checkEq(OcrProtocol.MAX_IMAGE_BYTES, OcrProtocol.MAX_IMAGE_WIDTH * OcrProtocol.MAX_IMAGE_HEIGHT,
                "v116: image byte cap bounded");
        check(OcrProtocol.PEN_WIDTH == 4.8f, "v116: shared pen width 4.8px");
        checkEq(OcrProtocol.LINE_HEIGHT, 112, "v116: shared line height = ink 100 + 2*margin 6");
        checkEq(OcrProtocol.LINE_MARGIN, 6, "v116: thin line margin");
        checkEq(OcrProtocol.REQUEST_TIMEOUT_MS, 800, "v116: request wait bound");
        check(OcrProtocol.HOST_PACKAGE.equals("com.samsung.android.app.notes"), "v116: host package allow-list");
        check(OcrProtocol.MODULE_PACKAGE.equals("com.ruisui.fangsong"), "v116: module package allow-list");
        check("1.19.2".equals(OcrProtocol.ONNXRUNTIME_VERSION), "v116: pinned ORT version");
    }

    private static void testOcrDictionaryAndDecoderV116() {
        List<String> small = Arrays.asList("一", "二", "三");
        String[] tokens = OcrDictionary.buildTokens(small);
        checkEq(tokens.length, 5, "v116: tokens = blank + dict + space");
        check(tokens[0] == null, "v116: index 0 is blank");
        checkEq(tokens[1], "一", "v116: dict offset 1");
        checkEq(tokens[4], " ", "v116: last token is space");
        try {
            checkEq(OcrDictionary.parse("　\n一\n二\n三\n").size(), 4, "v116: dict text parse");
        } catch (Exception e) {
            check(false, "v116: dict text parse threw " + e);
        }
        try {
            OcrDictionary.parse("\n");
            check(false, "v116: empty dictionary rejected");
        } catch (Exception expected) { passed++; }

        // classes = 5 (blank + 3 + space). Sequence: 一,一,blank,一,二,blank,space
        int T = 7;
        float[] logits = new float[T * 5];
        int[] labels = new int[]{1, 1, 0, 1, 2, 0, 4};
        for (int t = 0; t < T; t++) {
            for (int c = 0; c < 5; c++) logits[t * 5 + c] = 0.01f;
            logits[t * 5 + labels[t]] = 0.9f - t * 0.01f;
        }
        OcrResult r = OcrCtcDecoder.decode(logits, T, 5, small);
        checkEq(r.text, "一一二 ", "v116: CTC collapses repeats and keeps blank-separated repeat");
        check(r.confidence > 0.8f && r.confidence < 0.95f, "v116: CTC mean confidence");
        checkEq(r.charConfidence.length, 4, "v116: per-token confidence count");
        check(r.charStartX[0] < r.charStartX[1] && r.charStartX[1] < r.charStartX[2],
                "v116: CTC x positions monotonic");
        check(r.charEndX[3] > r.charEndX[2], "v116: CTC end positions monotonic");

        float[] blanks = new float[3 * 5];
        for (int t = 0; t < 3; t++) blanks[t * 5] = 0.99f;
        OcrResult empty = OcrCtcDecoder.decode(blanks, 3, 5, small);
        checkEq(empty.text, "", "v116: blank-only decodes empty");
        checkEq(empty.confidence, 0f, "v116: empty confidence zero");
        try {
            OcrCtcDecoder.decode(new float[3 * 4], 3, 4, small);
            check(false, "v116: wrong output classes rejected");
        } catch (IllegalArgumentException expected) { passed++; }
    }

    private static void testOcrLineRendererV116() {
        List<List<Geom.Point>> pts = threeCharPoints();
        LineImage image = OcrLineRenderer.render(pts);
        check(image != null, "v116: renderer returns image");
        checkEq(image.height, OcrProtocol.LINE_HEIGHT, "v116: renderer canvas height");
        checkEq(image.gray.length, image.width * image.height, "v116: renderer payload length");
        check(image.width > 2 * OcrProtocol.LINE_MARGIN, "v116: renderer has margins");
        check(image.width <= OcrProtocol.MAX_IMAGE_WIDTH, "v116: renderer width bounded");
        int ink = 0;
        for (byte b : image.gray) if ((b & 0xff) < 250) ink++;
        check(ink > 100, "v116: renderer produced ink");
        float x0 = image.projectX(100f);
        float x1 = image.projectX(300f);
        float x2 = image.projectX(500f);
        check(x0 > 0f && x0 < x1 && x1 < x2 && x2 < 1f, "v116: renderer projection monotonic");
        check(OcrLineRenderer.render(new ArrayList<List<Geom.Point>>()) == null,
                "v116: renderer rejects empty");
        ArrayList<List<Geom.Point>> invalid = new ArrayList<List<Geom.Point>>();
        invalid.add(Arrays.asList(new Geom.Point(Float.NaN, 0f), new Geom.Point(1f, 1f)));
        check(OcrLineRenderer.render(invalid) == null, "v116: renderer rejects non-finite point");
        ArrayList<List<Geom.Point>> tooMany = new ArrayList<List<Geom.Point>>();
        for (int i = 0; i <= OcrProtocol.MAX_RENDER_STROKES; i++) {
            tooMany.add(Arrays.asList(new Geom.Point(i, 0f), new Geom.Point(i, 1f)));
        }
        check(OcrLineRenderer.render(tooMany) == null, "v116: renderer rejects too many strokes");
        ArrayList<List<Geom.Point>> hugePoints = new ArrayList<List<Geom.Point>>();
        ArrayList<Geom.Point> one = new ArrayList<Geom.Point>();
        for (int i = 0; i <= OcrProtocol.MAX_RENDER_POINTS; i++) one.add(new Geom.Point(i, i % 10));
        hugePoints.add(one);
        check(OcrLineRenderer.render(hugePoints) == null, "v116: renderer rejects too many points");
        ArrayList<List<Geom.Point>> wide = new ArrayList<List<Geom.Point>>();
        wide.add(Arrays.asList(new Geom.Point(0f, 0f), new Geom.Point(100000f, 10f)));
        LineImage wideImg = OcrLineRenderer.render(wide);
        check(wideImg != null && wideImg.width <= OcrProtocol.MAX_IMAGE_WIDTH,
                "v116: renderer clamps very wide line");
    }

    private static void testOcrTextAlignerV116() {
        List<List<Geom.Point>> pts = threeCharPoints();
        LineImage image = OcrLineRenderer.render(pts);
        check(image != null, "v116 align: image");
        float[] hwrCenters = new float[3];
        for (int i = 0; i < 3; i++) hwrCenters[i] = image.projectX(Geom.bbox(pts.get(i)).centerX());

        // Valid HWR CJK characters are NEVER overwritten by standalone raw OCR alone.
        Converter.Recognition h1Standalone = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        OcrResult o1 = ocrForCenters("卢玉倩", 0.95f, pts, null, 0.95f);
        OcrTextAligner.Result r1NoNbest = OcrTextAligner.align(
                h1Standalone, pts, OcrResponse.ok(o1), image);
        check(!r1NoNbest.applied && "no_nbest_corroboration".equals(r1NoNbest.reason)
                        && "卢玉清".equals(r1NoNbest.recognition.text),
                "demoted align: standalone raw OCR never overrides valid HWR CJK");

        // When HWR N-best (cands[1..k]) independently contains the OCR char, align refines cleanly.
        Converter.Recognition h1 = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        h1.candidates = new String[]{"卢玉清", "卢玉倩", "卢玉情"};
        OcrTextAligner.Result r1 = OcrTextAligner.align(h1, pts, OcrResponse.ok(o1), image);
        check(r1.applied, "v116 align: N-best corroborated refine applied");
        checkEq(r1.recognition.text, "卢玉倩", "v116 align: OCR 倩 + N-best drives 清->倩");
        checkEq(r1.changed, 1, "v116 align: changed count");
        checkEq(r1.recognition.start[0], 0, "v116 align: HWR map preserved");
        checkEq(r1.recognition.end[2], 2, "v116 align: HWR end preserved");
        check(r1.recognition.start != h1.start, "v116 align: arrays copied not aliased");

        // Neither 倩 nor 情 is hardcoded: both directions follow N-best + OCR consensus.
        Converter.Recognition h2 = hwr("卢玉情", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        h2.candidates = new String[]{"卢玉情", "卢玉倩"};
        OcrResult o2 = ocrForCenters("卢玉倩", 0.95f, pts, null, 0.95f);
        OcrTextAligner.Result r2 = OcrTextAligner.align(h2, pts, OcrResponse.ok(o2), image);
        check(r2.applied && "卢玉倩".equals(r2.recognition.text),
                "v116 align: OCR 倩 + N-best refines HWR 情 without global mapping");
        OcrResult o3 = ocrForCenters("卢玉情", 0.95f, pts, null, 0.95f);
        OcrTextAligner.Result r3 = OcrTextAligner.align(h1, pts, OcrResponse.ok(o3), image);
        check(r3.applied && "卢玉情".equals(r3.recognition.text),
                "v116 align: OCR 情 + N-best refines HWR 清 without global mapping");

        // Character count mismatch: never divide strokes by OCR char count.
        OcrResult shortOcr = new OcrResult("卢玉", 0.95f, new float[]{0.9f, 0.9f},
                new float[]{hwrCenters[0] - 0.02f, hwrCenters[1] - 0.02f},
                new float[]{hwrCenters[0] + 0.02f, hwrCenters[1] + 0.02f});
        OcrTextAligner.Result r4 = OcrTextAligner.align(h1, pts, OcrResponse.ok(shortOcr), image);
        check(!r4.applied && "ocr_count_mismatch".equals(r4.reason),
                "v116 align: OCR char count mismatch falls back");
        check(r4.recognition == h1, "v116 align: mismatch returns original recognition");
        float[] c4 = new float[]{hwrCenters[0], hwrCenters[1], hwrCenters[2], 0.99f};
        OcrResult longOcr = new OcrResult("卢玉倩倩", 0.95f, new float[]{0.9f, 0.9f, 0.9f, 0.9f},
                new float[]{c4[0] - 0.02f, c4[1] - 0.02f, c4[2] - 0.02f, 0.97f},
                new float[]{c4[0] + 0.02f, c4[1] + 0.02f, c4[2] + 0.02f, 1.0f});
        OcrTextAligner.Result r5 = OcrTextAligner.align(h1, pts, OcrResponse.ok(longOcr), image);
        check(!r5.applied && "ocr_count_mismatch".equals(r5.reason),
                "v116 align: longer OCR text falls back");

        // Low confidence (line and per-character).
        OcrResult lowLine = ocrForCenters("卢玉倩", 0.30f, pts, null, 0.95f);
        check("low_confidence".equals(OcrTextAligner.align(h1, pts, OcrResponse.ok(lowLine), image).reason),
                "v116 align: line mean below the coarse floor rejected");
        OcrResult lowChar = new OcrResult("卢玉倩", 0.9f, new float[]{0.9f, 0.9f, 0.2f},
                new float[]{hwrCenters[0] - 0.02f, hwrCenters[1] - 0.02f, hwrCenters[2] - 0.02f},
                new float[]{hwrCenters[0] + 0.02f, hwrCenters[1] + 0.02f, hwrCenters[2] + 0.02f});
        check("low_char_confidence".equals(
                        OcrTextAligner.align(h1, pts, OcrResponse.ok(lowChar), image).reason),
                "v116 align: low char confidence rejected");

        // Geometry mismatch and non-monotonic CTC x.
        OcrResult shifted = new OcrResult("卢玉倩", 0.95f,
                new float[]{0.95f, 0.95f, 0.95f},
                new float[]{hwrCenters[0] - 0.02f, hwrCenters[1] - 0.02f, hwrCenters[2] - 0.35f},
                new float[]{hwrCenters[0] + 0.02f, hwrCenters[1] + 0.02f, hwrCenters[2] - 0.15f});
        OcrTextAligner.Result rg = OcrTextAligner.align(h1, pts, OcrResponse.ok(shifted), image);
        check(!rg.applied && rg.reason.startsWith("geometry"),
                "v116 align: misplaced CTC centre rejected");
        OcrResult reversed = new OcrResult("卢玉倩", 0.95f,
                new float[]{0.95f, 0.95f, 0.95f},
                new float[]{hwrCenters[0] - 0.02f, hwrCenters[2] - 0.02f, hwrCenters[1] - 0.02f},
                new float[]{hwrCenters[0] + 0.02f, hwrCenters[2] + 0.02f, hwrCenters[1] + 0.02f});
        OcrTextAligner.Result ro = OcrTextAligner.align(h1, pts, OcrResponse.ok(reversed), image);
        check(!ro.applied && ro.reason.startsWith("geometry"),
                "v116 align: out-of-order/misplaced OCR centres rejected");

        // Bad / overlapping HWR map.
        Converter.Recognition overlap = hwr("卢玉清", new int[]{0, 0, 2}, new int[]{0, 0, 2});
        OcrTextAligner.Result r6 = OcrTextAligner.align(overlap, pts, OcrResponse.ok(o1), image);
        check(!r6.applied && "hwr_map_overlap".equals(r6.reason), "v116 align: overlapping HWR map rejected");
        Converter.Recognition noMap = hwr("卢玉清", null, null);
        check(!OcrTextAligner.align(noMap, pts, OcrResponse.ok(o1), image).applied,
                "v116 align: missing HWR map rejected");
        Converter.Recognition badRange = hwr("卢玉清", new int[]{0, 1, 99}, new int[]{0, 1, 99});
        check("hwr_map_invalid".equals(
                        OcrTextAligner.align(badRange, pts, OcrResponse.ok(o1), image).reason),
                "v116 align: out-of-range HWR map rejected");

        // Punctuation/other visible positions keep HWR character; only CJK is driven by OCR.
        List<List<Geom.Point>> p6 = new ArrayList<List<Geom.Point>>();
        p6.add(Arrays.asList(new Geom.Point(60f, 30f), new Geom.Point(100f, 30f), new Geom.Point(80f, 100f)));
        p6.add(Arrays.asList(new Geom.Point(105f, 35f), new Geom.Point(112f, 100f)));
        p6.add(Arrays.asList(new Geom.Point(220f, 30f), new Geom.Point(250f, 100f)));
        p6.add(Arrays.asList(new Geom.Point(360f, 30f), new Geom.Point(400f, 100f)));
        p6.add(Arrays.asList(new Geom.Point(480f, 30f), new Geom.Point(540f, 30f), new Geom.Point(510f, 100f)));
        p6.add(Arrays.asList(new Geom.Point(545f, 35f), new Geom.Point(555f, 100f)));
        LineImage img6 = OcrLineRenderer.render(p6);
        check(img6 != null, "v116 align: six stroke image");
        Geom.Box b0 = Geom.bbox(p6.get(0)); b0.include(Geom.bbox(p6.get(1)));
        Geom.Box b1 = Geom.bbox(p6.get(2));
        Geom.Box b2 = Geom.bbox(p6.get(3));
        Geom.Box b3 = Geom.bbox(p6.get(4)); b3.include(Geom.bbox(p6.get(5)));
        float[] c6 = new float[]{img6.projectX(b0.centerX()), img6.projectX(b1.centerX()),
                img6.projectX(b2.centerX()), img6.projectX(b3.centerX())};
        Converter.Recognition hMix = hwr("中，a文", new int[]{0, 2, 3, 4}, new int[]{1, 2, 3, 5});
        hMix.candidates = new String[]{"中，a文", "国，a学"};
        OcrResult oMix = ocrFromCenters("国.a学", 0.95f, c6, 0.95f);
        OcrTextAligner.Result rmix = OcrTextAligner.align(hMix, p6, OcrResponse.ok(oMix), img6);
        check(rmix.applied, "v116 align: mixed punctuation/latin line accepted");
        checkEq(rmix.recognition.text, "国，a学", "v116 align: only mapped CJK positions refined");
        checkEq(rmix.recognition.start[1], 2, "v116 align: punctuation stroke range preserved");
        Converter.Recognition hFormula = hwr("中f", new int[]{0, 2}, new int[]{1, 3});
        hFormula.candidates = new String[]{"中f", "国f"};
        List<List<Geom.Point>> p4 = p6.subList(0, 4);
        LineImage img4 = OcrLineRenderer.render(p4);
        Geom.Box fb = Geom.bbox(p4.get(2)); fb.include(Geom.bbox(p4.get(3)));
        float cf0 = img4.projectX(b0.centerX());
        float cf1 = img4.projectX(fb.centerX());
        OcrResult oF2 = ocrFromCenters("国情", 0.95f, new float[]{cf0, cf1}, 0.95f);
        OcrTextAligner.Result rf2 = OcrTextAligner.align(hFormula, p4, OcrResponse.ok(oF2), img4);
        check(rf2.applied && "国f".equals(rf2.recognition.text),
                "v116 align: adjacent formula position keeps HWR char");
        checkEq(rf2.changed, 1, "v116 align: formula position not replaced by OCR CJK");

        // Failure envelopes.
        check(OcrTextAligner.align(h1, pts,
                        OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout"), image)
                        .reason.startsWith("ocr_timeout:"),
                "v116 align: timeout fallback reason");
        check(OcrTextAligner.align(h1, pts,
                        OcrResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "dead"), image)
                        .reason.startsWith("ocr_unavailable:"),
                "v116 align: service death fallback reason");
        check(OcrTextAligner.align(h1, pts,
                        OcrResponse.failure(OcrProtocol.STATUS_BUSY, "busy"), image)
                        .reason.startsWith("ocr_busy:"),
                "v116 align: busy fallback reason");
        // Detailed failure categories must survive into the log reason
        // without ever carrying handwriting text; arbitrary detail is filtered.
        String errReason = OcrTextAligner.align(h1, pts,
                OcrResponse.failure(OcrProtocol.STATUS_ERROR,
                        "OrtException: shape mismatch 卢玉倩\n"), image).reason;
        check(errReason.startsWith("ocr_error:OrtException"), "v117 align: error class in reason");
        check(!errReason.contains("卢") && !errReason.contains("\n")
                        && errReason.length() < 80,
                "v117 align: reason detail is sanitized ASCII and bounded");
        check(errReason.contains("shape_mismatch"), "v117 align: printable detail kept");

        // OCR response shape mismatch (e.g. surrogate token arrays) rejected.
        OcrResult badShape = new OcrResult("卢玉倩", 0.95f, new float[]{0.9f},
                new float[]{0.2f}, new float[]{0.3f});
        check("ocr_shape_mismatch".equals(
                        OcrTextAligner.align(h1, pts, OcrResponse.ok(badShape), image).reason),
                "v116 align: OCR shape mismatch rejected");
    }

    private static void testOcrTextRefinerV116() {
        List<List<Geom.Point>> pts = threeCharPoints();
        LineImage img = OcrLineRenderer.render(pts);
        OcrResult o = ocrForCenters("卢玉倩", 0.95f, pts, null, 0.95f);
        FakeOcrClient client = new FakeOcrClient();
        client.response = OcrResponse.ok(o);
        final List<String> events = new ArrayList<String>();
        OcrTextRefiner<Stroke> refiner = new OcrTextRefiner<Stroke>(client,
                new OcrTextRefiner.Listener() {
                    @Override public void onOcrResult(boolean applied, String reason, int changed, long elapsedMs) {
                        events.add(applied + ":" + reason + ":" + changed);
                    }
                });
        Converter.Recognition hNoNbest = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        Converter.Recognition unrefined = refiner.refine(new ArrayList<Stroke>(), pts, hNoNbest);
        checkEq(unrefined.text, "卢玉清", "demoted refiner: raw OCR alone without N-best/LM keeps HWR");

        Converter.Recognition h = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        h.candidates = new String[]{"卢玉清", "卢玉倩"};
        Converter.Recognition refined = refiner.refine(new ArrayList<Stroke>(), pts, h);
        checkEq(refined.text, "卢玉倩", "v116 refiner: renders, calls client and aligns with N-best");
        checkEq(client.calls, 2, "v116 refiner: client called per refine invocation");
        check(client.lastImage != null && client.lastImage.gray.length <= OcrProtocol.MAX_IMAGE_BYTES,
                "v116 refiner: image bounded");
        checkEq(events.size(), 2, "v116 refiner: listener called per invocation");
        check(events.get(0).startsWith("false:no_nbest_corroboration")
                        && events.get(1).startsWith("true:aligned"),
                "v116 refiner: listener outcomes track demotion and N-best consensus");

        FakeOcrClient failing = new FakeOcrClient();
        failing.throwsError = true;
        OcrTextRefiner<Stroke> r2 = new OcrTextRefiner<Stroke>(failing, null);
        Converter.Recognition fb = r2.refine(new ArrayList<Stroke>(), pts, h);
        check(fb == h, "v116 refiner: exception returns original HWR recognition");
        FakeOcrClient timeout = new FakeOcrClient();
        timeout.response = OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
        Converter.Recognition fb2 = new OcrTextRefiner<Stroke>(timeout, null)
                .refine(new ArrayList<Stroke>(), pts, h);
        check(fb2 == h, "v116 refiner: timeout returns original HWR recognition");
        FakeOcrClient notCalled = new FakeOcrClient();
        ArrayList<List<Geom.Point>> bad = new ArrayList<List<Geom.Point>>();
        bad.add(Arrays.asList(new Geom.Point(Float.NaN, 0f), new Geom.Point(1f, 1f)));
        Converter.Recognition fb3 = new OcrTextRefiner<Stroke>(notCalled, null)
                .refine(new ArrayList<Stroke>(), bad, h);
        check(fb3 == h && notCalled.calls == 0, "v116 refiner: render failure skips client");
        // Empty HWR text never calls OCR.
        FakeOcrClient noHwr = new FakeOcrClient();
        Converter.Recognition emptyHwr = hwr("", new int[0], new int[0]);
        Converter.Recognition fb4 = new OcrTextRefiner<Stroke>(noHwr, null)
                .refine(new ArrayList<Stroke>(), pts, emptyHwr);
        check(fb4 == emptyHwr && noHwr.calls == 0, "v116 refiner: empty HWR skips OCR");
    }

    private static List<Stroke> namedStrokes(String[] ids, List<List<Geom.Point>> pts, int color) {
        ArrayList<Stroke> list = new ArrayList<Stroke>();
        for (int i = 0; i < pts.size(); i++) {
            list.add(new Stroke(ids[i], pts.get(i), color));
        }
        return list;
    }

    private static void testConverterOcrIntegrationV116() {
        // 1. N-best + OCR text drives glyph choice through the real Converter entry;
        //    standalone raw OCR without N-best/LM leaves valid HWR CJK unchanged.
        List<List<Geom.Point>> pts = threeCharPoints();
        List<Stroke> orig = namedStrokes(new String[]{"s0", "s1", "s2"}, pts, 0xFF223344);
        OcrResult o = ocrForCenters("卢玉倩", 0.95f, pts, null, 0.95f);

        Fixture fRawOnly = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        fRawOnly.recText = "卢玉清";
        FakeOcrClient clientRawOnly = new FakeOcrClient();
        clientRawOnly.response = OcrResponse.ok(o);
        fRawOnly.textRefiner = new OcrTextRefiner<Stroke>(clientRawOnly, null);
        Converter.Outcome outRawOnly = fRawOnly.run();
        check(outRawOnly.converted && "卢玉清".equals(outRawOnly.text),
                "demoted converter: standalone raw OCR without N-best/LM preserves HWR CJK");

        Fixture f = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        f.recText = "卢玉清";
        f.recCandidates = new String[]{"卢玉清", "卢玉倩"};
        FakeOcrClient client = new FakeOcrClient();
        client.response = OcrResponse.ok(o);
        f.textRefiner = new OcrTextRefiner<Stroke>(client, null);
        Converter.Outcome out = f.run();
        check(out.converted, "v116 converter: OCR-refined line converts");
        checkEq(out.text, "卢玉倩", "v116 converter: N-best + PP-OCRv5 drives replacement");
        boolean renderedQian = false;
        for (String c : f.calls) if (c.startsWith("render:倩")) renderedQian = true;
        check(renderedQian, "v116 converter: glyph rendered for OCR char 倩");
        checkEq(f.page.objects.size(), 6, "v116 converter: 3 chars * 2 strokes added");
        check(f.page.ops.get(0).startsWith("append:") && f.page.ops.get(f.page.ops.size() - 1).startsWith("remove:"),
                "v116 converter: append-first transaction preserved with OCR");

        // 2. OCR "情" is not globally turned into 倩.
        Fixture fq = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        fq.recText = "卢玉清";
        fq.recCandidates = new String[]{"卢玉清", "卢玉情"};
        OcrResult oq = ocrForCenters("卢玉情", 0.95f, pts, null, 0.95f);
        FakeOcrClient clientQ = new FakeOcrClient();
        clientQ.response = OcrResponse.ok(oq);
        fq.textRefiner = new OcrTextRefiner<Stroke>(clientQ, null);
        Converter.Outcome outQ = fq.run();
        check(outQ.converted && "卢玉情".equals(outQ.text), "v116 converter: 情 follows OCR, not hardcoded");
        boolean renderedQing = false;
        for (String c : fq.calls) if (c.startsWith("render:情")) renderedQing = true;
        check(renderedQing, "v116 converter: glyph rendered for OCR char 情");

        // 3. Count mismatch, timeout and exception fall back to original HWR flow.
        Fixture mismatch = new Fixture(gongStrokes(), 0, 2);
        mismatch.recText = "工";
        OcrResult twoChars = new OcrResult("工工", 0.95f, new float[]{0.9f, 0.9f},
                new float[]{0.2f, 0.6f}, new float[]{0.25f, 0.65f});
        FakeOcrClient mc = new FakeOcrClient();
        mc.response = OcrResponse.ok(twoChars);
        mismatch.textRefiner = new OcrTextRefiner<Stroke>(mc, null);
        Converter.Outcome outM = mismatch.run();
        check(outM.converted && "工".equals(outM.text), "v116 converter: count mismatch falls back to HWR");
        check(mc.calls == 1, "v116 converter: OCR was attempted once");

        Fixture timeoutF = new Fixture(gongStrokes(), 0, 2);
        timeoutF.recText = "工";
        FakeOcrClient tc = new FakeOcrClient();
        tc.response = OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
        timeoutF.textRefiner = new OcrTextRefiner<Stroke>(tc, null);
        Converter.Outcome outT = timeoutF.run();
        check(outT.converted && "工".equals(outT.text), "v116 converter: timeout falls back to HWR");

        Fixture throwF = new Fixture(gongStrokes(), 0, 2);
        throwF.recText = "工";
        FakeOcrClient ec = new FakeOcrClient();
        ec.throwsError = true;
        throwF.textRefiner = new OcrTextRefiner<Stroke>(ec, null);
        Converter.Outcome outE = throwF.run();
        check(outE.converted && "工".equals(outE.text), "v116 converter: OCR exception falls back to HWR");

        // 4. Low confidence falls back to HWR.
        Fixture lowF = new Fixture(gongStrokes(), 0, 2);
        lowF.recText = "工";
        OcrResult lowO = new OcrResult("工", 0.2f, new float[]{0.2f},
                new float[]{0.45f}, new float[]{0.55f});
        FakeOcrClient lc = new FakeOcrClient();
        lc.response = OcrResponse.ok(lowO);
        lowF.textRefiner = new OcrTextRefiner<Stroke>(lc, null);
        Converter.Outcome outL = lowF.run();
        check(outL.converted && "工".equals(outL.text), "v116 converter: low confidence falls back to HWR");

        // 5. Missing glyph in N-best + OCR text keeps the original ink untouched.
        Fixture missing = new Fixture(gongStrokes(), 0, 2);
        missing.recText = "工";
        missing.recCandidates = new String[]{"工", "龘"};
        missing.missingGlyphs.add('龘');
        OcrResult missingO = new OcrResult("龘", 0.95f, new float[]{0.95f},
                new float[]{0.9f}, new float[]{0.4f}, new float[]{0.6f});
        FakeOcrClient missC = new FakeOcrClient();
        missC.response = OcrResponse.ok(missingO);
        missing.textRefiner = new OcrTextRefiner<Stroke>(missC, null);
        Converter.Outcome outMiss = missing.run();
        check(!outMiss.converted, "v116 converter: missing glyph does not convert");
        check(missing.page.sameElements(gongStrokes()) || missing.page.objects.size() == 3,
                "v116 converter: missing glyph keeps all original ink");
        check(missing.page.ops.isEmpty(), "v116 converter: missing glyph has no page ops");

        // 6. Mixed CJK + Latin: OCR refines CJK text but Latin ink is never removed.
        List<List<Geom.Point>> mp = new ArrayList<List<Geom.Point>>();
        mp.add(Arrays.asList(new Geom.Point(60f, 30f), new Geom.Point(120f, 30f), new Geom.Point(90f, 100f)));
        mp.add(Arrays.asList(new Geom.Point(130f, 35f), new Geom.Point(140f, 100f)));
        mp.add(Arrays.asList(new Geom.Point(280f, 30f), new Geom.Point(320f, 100f)));
        mp.add(Arrays.asList(new Geom.Point(470f, 25f), new Geom.Point(510f, 45f), new Geom.Point(480f, 100f)));
        mp.add(Arrays.asList(new Geom.Point(530f, 40f), new Geom.Point(540f, 90f)));
        List<Stroke> mixStrokes = namedStrokes(new String[]{"c0", "c1", "lat", "c3", "c4"}, mp, 0xFF112233);
        Fixture mix = new Fixture(mixStrokes, 0, 1, 2, 2, 3, 4);
        mix.recText = "中a文";
        mix.recCandidates = new String[]{"中a文", "国a学"};
        mix.mixedEnabled = true;
        LineImage mimg = OcrLineRenderer.render(mp);
        Geom.Box mb0 = Geom.bbox(mp.get(0)); mb0.include(Geom.bbox(mp.get(1)));
        Geom.Box mb1 = Geom.bbox(mp.get(2));
        Geom.Box mb2 = Geom.bbox(mp.get(3)); mb2.include(Geom.bbox(mp.get(4)));
        OcrResult mixO = ocrFromCenters("国a学", 0.95f, new float[]{
                mimg.projectX(mb0.centerX()), mimg.projectX(mb1.centerX()),
                mimg.projectX(mb2.centerX())}, 0.95f);
        FakeOcrClient mixC = new FakeOcrClient();
        mixC.response = OcrResponse.ok(mixO);
        mix.textRefiner = new OcrTextRefiner<Stroke>(mixC, null);
        Converter.Outcome outMix = mix.run();
        check(outMix.converted, "v116 converter: mixed OCR line converts");
        checkEq(outMix.text, "国/学", "v116 converter: mixed CJK runs refined by OCR");
        checkEq(outMix.removed, 4, "v116 converter: only 4 CJK strokes removed");
        boolean latinKept = false;
        for (Stroke s : mix.page.objects) if ("lat".equals(s.id)) latinKept = true;
        check(latinKept && !mix.page.ops.contains("remove:lat"),
                "v116 converter: Latin stroke preserved in mixed line");

        // 7. Adjacent punctuation stroke preserved; only CJK runs replaced.
        Fixture punct = new Fixture(mixStrokes, 0, 1, 2, 2, 3, 4);
        punct.recText = "中，文";
        punct.recCandidates = new String[]{"中，文", "国，学"};
        punct.mixedEnabled = true;
        OcrResult punctO = ocrFromCenters("国.学", 0.95f, new float[]{
                mimg.projectX(mb0.centerX()), mimg.projectX(mb1.centerX()),
                mimg.projectX(mb2.centerX())}, 0.95f);
        FakeOcrClient punctC = new FakeOcrClient();
        punctC.response = OcrResponse.ok(punctO);
        punct.textRefiner = new OcrTextRefiner<Stroke>(punctC, null);
        Converter.Outcome outP = punct.run();
        check(outP.converted && "国/学".equals(outP.text),
                "v116 converter: punctuation-adjacent CJK runs converted");
        checkEq(outP.removed, 4, "v116 converter: punctuation stroke kept");
        boolean punctKept = false;
        for (Stroke s : punct.page.objects) if ("lat".equals(s.id)) punctKept = true;
        check(punctKept && !punct.page.ops.contains("remove:lat"),
                "v116 converter: punctuation/other stroke stays in page");

        // 8. Partial coverage: mapped CJK strokes convert, unmapped trailing ink stays.
        List<List<Geom.Point>> pp2 = new ArrayList<List<Geom.Point>>();
        pp2.add(Arrays.asList(new Geom.Point(80f, 30f), new Geom.Point(140f, 30f), new Geom.Point(110f, 100f)));
        pp2.add(Arrays.asList(new Geom.Point(150f, 35f), new Geom.Point(160f, 100f)));
        pp2.add(Arrays.asList(new Geom.Point(300f, 30f), new Geom.Point(360f, 100f)));
        List<Stroke> partialStrokes = namedStrokes(new String[]{"p0", "p1", "extra"}, pp2, 0xFF112233);
        Fixture partial = new Fixture(partialStrokes, 0, 1);
        partial.recText = "中";
        partial.recCandidates = new String[]{"中", "国"};
        partial.mixedEnabled = true;
        LineImage pimage = OcrLineRenderer.render(pp2);
        Geom.Box pb0 = Geom.bbox(pp2.get(0)); pb0.include(Geom.bbox(pp2.get(1)));
        OcrResult partialO = ocrFromCenters("国", 0.95f, new float[]{
                pimage.projectX(pb0.centerX())}, 0.95f);
        FakeOcrClient partialC = new FakeOcrClient();
        partialC.response = OcrResponse.ok(partialO);
        partial.textRefiner = new OcrTextRefiner<Stroke>(partialC, null);
        Converter.Outcome outPartial = partial.run();
        check(outPartial.converted && "国".equals(outPartial.text),
                "v116 converter: partial coverage CJK refined");
        checkEq(outPartial.removed, 2, "v116 converter: partial coverage removes only mapped strokes");
        boolean extraKept = false;
        for (Stroke s : partial.page.objects) if ("extra".equals(s.id)) extraKept = true;
        check(extraKept && !partial.page.ops.contains("remove:extra"),
                "v116 converter: unmapped stroke preserved");

        // 9. Repeated characters: both positions converted with OCR text.
        List<List<Geom.Point>> rp = new ArrayList<List<Geom.Point>>();
        rp.add(Arrays.asList(new Geom.Point(80f, 30f), new Geom.Point(140f, 30f), new Geom.Point(110f, 100f)));
        rp.add(Arrays.asList(new Geom.Point(150f, 35f), new Geom.Point(160f, 100f)));
        rp.add(Arrays.asList(new Geom.Point(300f, 30f), new Geom.Point(360f, 30f), new Geom.Point(330f, 100f)));
        rp.add(Arrays.asList(new Geom.Point(370f, 35f), new Geom.Point(380f, 100f)));
        List<Stroke> repeatStrokes = namedStrokes(new String[]{"r0", "r1", "r2", "r3"}, rp, 0xFF112233);
        Fixture repeat = new Fixture(repeatStrokes, 0, 1, 2, 3);
        repeat.recText = "射射";
        repeat.recCandidates = new String[]{"射射", "谢谢"};
        LineImage rimg = OcrLineRenderer.render(rp);
        Geom.Box rb0 = Geom.bbox(rp.get(0)); rb0.include(Geom.bbox(rp.get(1)));
        Geom.Box rb1 = Geom.bbox(rp.get(2)); rb1.include(Geom.bbox(rp.get(3)));
        OcrResult repeatO = ocrFromCenters("谢谢", 0.95f, new float[]{
                rimg.projectX(rb0.centerX()), rimg.projectX(rb1.centerX())}, 0.95f);
        FakeOcrClient repeatC = new FakeOcrClient();
        repeatC.response = OcrResponse.ok(repeatO);
        repeat.textRefiner = new OcrTextRefiner<Stroke>(repeatC, null);
        Converter.Outcome outRepeat = repeat.run();
        check(outRepeat.converted && "谢谢".equals(outRepeat.text),
                "v116 converter: repeated characters refined");
        checkEq(repeat.renderCount, 2, "v116 converter: repeated chars each rendered");

        // 10. Formula path remains reachable with a refined CJK + formula line.
        List<List<Geom.Point>> fp = new ArrayList<List<Geom.Point>>();
        fp.add(Arrays.asList(new Geom.Point(80f, 30f), new Geom.Point(140f, 30f), new Geom.Point(110f, 100f)));
        fp.add(Arrays.asList(new Geom.Point(150f, 35f), new Geom.Point(160f, 100f)));
        fp.add(Arrays.asList(new Geom.Point(240f, 30f), new Geom.Point(270f, 90f)));
        fp.add(Arrays.asList(new Geom.Point(300f, 60f), new Geom.Point(340f, 60f)));
        fp.add(Arrays.asList(new Geom.Point(370f, 30f), new Geom.Point(375f, 90f)));
        List<Stroke> formulaStrokes = namedStrokes(
                new String[]{"f0", "f1", "fx0", "fx1", "fx2"}, fp, 0xFF112233);
        Fixture formulaMix = new Fixture(formulaStrokes, 0, 1, 2, 2, 3, 3, 4, 4);
        formulaMix.recText = "中x+1";
        formulaMix.recCandidates = new String[]{"中x+1", "国x+1"};
        formulaMix.mixedEnabled = true;
        formulaMix.formulaEnabled = true;
        formulaMix.latex = "x+1";
        LineImage fimg = OcrLineRenderer.render(fp);
        Geom.Box fb0 = Geom.bbox(fp.get(0)); fb0.include(Geom.bbox(fp.get(1)));
        Geom.Box fb1 = Geom.bbox(fp.get(2));
        Geom.Box fb2 = Geom.bbox(fp.get(3));
        Geom.Box fb3 = Geom.bbox(fp.get(4));
        OcrResult formulaO = ocrFromCenters("国x+1", 0.95f, new float[]{
                fimg.projectX(fb0.centerX()), fimg.projectX(fb1.centerX()),
                fimg.projectX(fb2.centerX()), fimg.projectX(fb3.centerX())}, 0.95f);
        FakeOcrClient formulaC = new FakeOcrClient();
        formulaC.response = OcrResponse.ok(formulaO);
        formulaMix.textRefiner = new OcrTextRefiner<Stroke>(formulaC, null);
        Converter.Outcome outFormula = formulaMix.run();
        check(outFormula.converted, "v116 converter: mixed CJK+formula still converts");
        checkEq(outFormula.text, "国/x+1", "v116 converter: CJK OCR text + HME latex");
        check(formulaMix.calls.contains("latex:3"), "v116 converter: HME formula path untouched");

        // 11. Observation/undo snapshot order preserved for OCR-driven transactions.
        final List<String> events = new ArrayList<String>();
        final List<Stroke> originals = new ArrayList<Stroke>();
        final List<Stroke> additions = new ArrayList<Stroke>();
        Fixture undoFixture = new Fixture(orig, 0, 0, 1, 1, 2, 2);
        undoFixture.recText = "卢玉清";
        undoFixture.recCandidates = new String[]{"卢玉清", "卢玉倩"};
        FakeOcrClient undoC = new FakeOcrClient();
        undoC.response = OcrResponse.ok(o);
        undoFixture.textRefiner = new OcrTextRefiner<Stroke>(undoC, null);
        // Re-run with a custom observer is not exposed by Fixture; verify via page ops instead.
        Converter.Outcome outUndo = undoFixture.run();
        check(outUndo.converted && outUndo.added > 0 && outUndo.removed == 3,
                "v116 converter: OCR transaction removable/restorable");
        check(undoFixture.page.ops.get(0).startsWith("append:")
                && undoFixture.page.ops.get(undoFixture.page.ops.size() - 1).startsWith("remove:"),
                "v116 converter: undo snapshot happens after append and before remove");
    }

    // ---------- v116: pending batch survives passive reads ----------

    static final class PendingKeyOf implements PendingBatch.KeyOf {
        @Override public PageTracker.ObjectKey keyOf(Object object) {
            return (PageTracker.ObjectKey) object;
        }
    }

    static List<PageTracker.ObjectKey> keys(String prefix, int count) {
        ArrayList<PageTracker.ObjectKey> list = new ArrayList<PageTracker.ObjectKey>();
        for (int i = 0; i < count; i++) list.add(new PageTracker.ObjectKey(prefix + i, 1000 + i));
        return list;
    }

    private static void testPendingBatchV116() {
        PendingKeyOf kof = new PendingKeyOf();
        PendingBatch b = new PendingBatch();
        check(b.isEmpty() && b.groupId() == 0L, "pending: starts empty");

        List<PageTracker.ObjectKey> first = keys("a", 3);
        b.add(7L, first, kof);
        checkEq(b.size(), 3, "pending: add keeps all confirmed strokes");
        checkEq(b.groupId(), 7L, "pending: group id recorded");

        // Duplicate re-report of the same objects does not double-count.
        b.add(7L, first, kof);
        checkEq(b.size(), 3, "pending: duplicate add ignored");

        // A different group replaces the batch (real page change).
        b.add(9L, keys("b", 2), kof);
        checkEq(b.size(), 2, "pending: group change resets batch");
        checkEq(b.groupId(), 9L, "pending: group id replaced");

        // Erasure drops the erased objects only.
        b.remove(Arrays.asList((Object) new PageTracker.ObjectKey("b0", 2000)), kof);
        checkEq(b.size(), 1, "pending: erase removes matching object");

        // Resolve against live keeps only strokes that still exist and refreshes refs.
        PendingBatch b2 = new PendingBatch();
        List<PageTracker.ObjectKey> batch = keys("c", 4);
        b2.add(1L, batch, kof);
        List<PageTracker.ObjectKey> live = new ArrayList<PageTracker.ObjectKey>();
        live.add(batch.get(0));
        live.add(batch.get(2));
        live.add(new PageTracker.ObjectKey("z", 9001));
        PendingBatch.Resolved r = b2.resolveAgainst(live, kof);
        checkEq(r.strokes.size(), 2, "pending: resolve keeps only live strokes");
        checkEq(r.dropped, 2, "pending: resolve reports dropped count");
        check(r.strokes.get(0) == live.get(0), "pending: resolve refreshes to live instance");
        checkEq(b2.size(), 2, "pending: batch shrinks to resolved strokes");

        // Live snapshot with no identity at all cannot prove liveness -> drop.
        PendingBatch b3 = new PendingBatch();
        b3.add(1L, keys("d", 2), kof);
        PendingBatch.Resolved r2 = b3.resolveAgainst(
                Arrays.asList((Object) new PageTracker.ObjectKey(null, 0)), kof);
        check(r2.identityUnusable && r2.strokes.isEmpty(),
                "pending: unusable identity drops batch instead of converting");

        // Empty live snapshot clears the batch.
        PendingBatch b4 = new PendingBatch();
        b4.add(1L, keys("e", 2), kof);
        PendingBatch.Resolved r3 = b4.resolveAgainst(new ArrayList<Object>(), kof);
        check(r3.strokes.isEmpty() && b4.isEmpty(), "pending: empty live clears batch");

        // Passive-read marker is observable.
        b4.markPassivePreserved("passive-page-read");
        check(b4.preservedAcrossPassiveRead(), "pending: passive preservation recorded");

        // Bounded growth.
        PendingBatch b5 = new PendingBatch();
        ArrayList<PageTracker.ObjectKey> many = new ArrayList<PageTracker.ObjectKey>();
        for (int i = 0; i < PendingBatch.MAX_PENDING + 40; i++) {
            many.add(new PageTracker.ObjectKey("m" + i, 5000 + i));
        }
        b5.add(1L, many, kof);
        checkEq(b5.size(), PendingBatch.MAX_PENDING, "pending: bounded by MAX_PENDING");
    }

    private static void testPartialErasureThenContinueV116() {
        // The user-reported flow: write A..J, erase 4 mid-word, continue writing,
        // then a passive getObjectList of a *different* page arrives before the
        // 2500ms debounce fires. v115 cleared the pending batch and re-baselined
        // on the other page, so nothing converted.
        PageTracker t = new PageTracker();
        Object page = new Object();
        PendingBatch batch = new PendingBatch();
        PendingKeyOf kof = new PendingKeyOf();
        t.forceBaseline(page, "note-1", 501, 0, "empty-page-baseline");

        // A..J = 10 confirmed strokes, each delivered as a COMMIT event.
        ArrayList<PageTracker.ObjectKey> written = new ArrayList<PageTracker.ObjectKey>();
        for (int i = 0; i < 10; i++) {
            PageTracker.ObjectKey k = new PageTracker.ObjectKey("w" + i, 6000 + i);
            written.add(k);
            PageTracker.Decision d = t.onObjectAddedEvent(page, "note-1", 501, 1, i + 1,
                    PageTracker.HISTORY_COMMIT, true);
            check(d.accepted && d.scheduleAuto, "erase-continue: stroke " + i + " schedules");
            batch.add(d.groupId, Arrays.asList((Object) k), kof);
        }
        checkEq(batch.size(), 10, "erase-continue: 10 pending after A..J");
        checkEq(t.currentBaseline(), 0, "erase-continue: baseline stays 0");

        // Erase 4 of them (mid-word). Removal events shrink the batch.
        ArrayList<Object> erased = new ArrayList<Object>();
        for (int i = 3; i < 7; i++) erased.add(written.get(i));
        batch.remove(erased, kof);
        PageTracker.Decision rem = t.onObjectRemovedEvent(page, "note-1", 501, 4, 6, 6);
        check(rem.accepted, "erase-continue: removal accepted");
        checkEq(rem.baseline, 0, "erase-continue: baseline unchanged by pending erase");
        checkEq(batch.size(), 6, "erase-continue: batch shrunk to 6 after erase");

        // Continue writing: 8 more strokes (pending grows back to 14).
        ArrayList<PageTracker.ObjectKey> continued = new ArrayList<PageTracker.ObjectKey>();
        for (int i = 0; i < 8; i++) {
            PageTracker.ObjectKey k = new PageTracker.ObjectKey("n" + i, 7000 + i);
            continued.add(k);
            PageTracker.Decision d = t.onObjectAddedEvent(page, "note-1", 501, 1, 7 + i,
                    PageTracker.HISTORY_COMMIT, true);
            check(d.accepted && d.scheduleAuto, "erase-continue: continued stroke schedules");
            batch.add(d.groupId, Arrays.asList((Object) k), kof);
        }
        checkEq(batch.size(), 14, "erase-continue: 14 pending after continuation");

        // v115 failure: a passive read of another page arrives before debounce.
        // PageTracker.shouldIgnorePassiveSnapshot is the exact guard the module
        // calls; with the live batch it must ignore this snapshot.
        Object otherPage = new Object();
        check(t.shouldIgnorePassiveSnapshot(batch, otherPage, "other-page", 777),
                "erase-continue: passive other-page snapshot is ignored while pending");
        check(!t.shouldIgnorePassiveSnapshot(batch, page, "note-1", 501),
                "erase-continue: the active page snapshot is still accepted");
        check(!t.shouldIgnorePassiveSnapshot(new PendingBatch(), otherPage, "other-page", 777),
                "erase-continue: with no pending batch a page change is still honoured");
        PendingBatch stale = new PendingBatch();
        stale.add(t.currentGroupId() + 7, Arrays.asList(
                (Object) new PageTracker.ObjectKey("stale", 1)), kof);
        check(!t.shouldIgnorePassiveSnapshot(stale, otherPage, "other-page", 777),
                "erase-continue: a batch for another group does not block a page change");
        // The module now refuses to let it steal the active page.
        check(t.matchesActivePage(page, "note-1", 501), "erase-continue: active page intact");
        check(!t.matchesActivePage(new Object(), "other-page", 777),
                "erase-continue: other page is not the active page");
        checkEq(batch.groupId(), t.currentGroupId(),
                "erase-continue: pending still belongs to the active group");

        // Debounce fires: live page has 14 objects (6 original + 8 continued).
        ArrayList<Object> live = new ArrayList<Object>();
        for (int i = 0; i < 10; i++) if (i < 3 || i >= 7) live.add(written.get(i));
        live.addAll(continued);
        checkEq(live.size(), 14, "erase-continue: live page has 14 strokes");
        PendingBatch.Resolved resolved = batch.resolveAgainst(live, kof);
        checkEq(resolved.strokes.size(), 14, "erase-continue: all 14 pending are live");
        checkEq(resolved.dropped, 0, "erase-continue: nothing dropped");
        check(resolved.strokes.get(0) == live.get(0),
                "erase-continue: conversion uses live objects");
        // Every resolved stroke is a confirmed new stroke, never an old one.
        for (Object o : resolved.strokes) {
            boolean confirmed = false;
            for (Object c : live) if (c == o) confirmed = true;
            check(confirmed, "erase-continue: resolved stroke exists on the live page");
        }

        // A stroke erased after the snapshot is dropped at resolve time.
        ArrayList<Object> live2 = new ArrayList<Object>(live);
        live2.remove(0);
        PendingBatch b2 = new PendingBatch();
        b2.add(t.currentGroupId(), live, kof);
        PendingBatch.Resolved r2 = b2.resolveAgainst(live2, kof);
        checkEq(r2.strokes.size(), 13, "erase-continue: late erase drops one stroke");
        checkEq(r2.dropped, 1, "erase-continue: late erase counted");

        // Safety boundaries that must keep failing closed.
        PageTracker fresh = new PageTracker();
        Object p = new Object();
        fresh.forceBaseline(p, "n", 1, 5, "init");
        PageTracker.Decision other = fresh.onObjectRemovedEvent(new Object(), "x", 9, 1, 4, 0);
        check(!other.accepted, "erase-continue: removal on other page still ignored");

        // History restore (undo/redo) must still re-baseline and never convert.
        PageTracker hist = new PageTracker();
        Object hp = new Object();
        hist.forceBaseline(hp, "h", 2, 0, "empty");
        hist.onObjectAddedEvent(hp, "h", 2, 3, 3, PageTracker.HISTORY_COMMIT, true);
        PageTracker.Decision undo = hist.forceBaseline(hp, "h", 2, 3, "history-1");
        check(undo.accepted && !undo.scheduleAuto,
                "erase-continue: history restore never schedules conversion");
        checkEq(undo.baseline, 3, "erase-continue: history restore becomes baseline");

        // Real page switch: a user add on a different page creates a new group and
        // the old pending batch is not reused there.
        PageTracker sw = new PageTracker();
        Object pageA = new Object();
        Object pageB = new Object();
        sw.forceBaseline(pageA, "A", 11, 0, "empty");
        sw.onObjectAddedEvent(pageA, "A", 11, 2, 2, PageTracker.HISTORY_COMMIT, true);
        PageTracker.Decision switchD = sw.onObjectAddedEvent(
                pageB, "B", 12, 1, 1, PageTracker.HISTORY_COMMIT, true);
        check(switchD.accepted && switchD.pageChanged && switchD.clearUndo,
                "erase-continue: real page switch still starts a new group");
        checkEq(switchD.baseline, 0, "erase-continue: new page baseline 0");
        check(sw.matchesActivePage(pageB, "B", 12), "erase-continue: new page is active");
        check(!sw.matchesActivePage(pageA, "A", 11), "erase-continue: old page inactive");

        // Whole-line erase: batch empties, nothing is converted.
        PageTracker we = new PageTracker();
        Object wp = new Object();
        we.forceBaseline(wp, "W", 21, 0, "empty");
        PendingBatch wb = new PendingBatch();
        ArrayList<Object> all = new ArrayList<Object>();
        for (int i = 0; i < 3; i++) {
            PageTracker.ObjectKey k = new PageTracker.ObjectKey("k" + i, 8000 + i);
            all.add(k);
            we.onObjectAddedEvent(wp, "W", 21, 1, i + 1, PageTracker.HISTORY_COMMIT, true);
        }
        wb.add(we.currentGroupId(), all, kof);
        wb.remove(all, kof);
        PageTracker.Decision whole = we.onObjectRemovedEvent(wp, "W", 21, 3, 0, 0);
        check(whole.accepted && whole.baseline == 0, "erase-continue: whole-line erase re-baselines");
        check(wb.isEmpty(), "erase-continue: whole-line erase empties pending");
        check(wb.resolveAgainst(new ArrayList<Object>(), kof).strokes.isEmpty(),
                "erase-continue: nothing to convert after whole-line erase");

        // Erasing already-converted old ink then writing again keeps old ink out.
        PageTracker oc = new PageTracker();
        Object op = new Object();
        oc.forceBaseline(op, "O", 31, 10, "converted-baseline");
        PageTracker.Decision add = oc.onObjectAddedEvent(
                op, "O", 31, 1, 11, PageTracker.HISTORY_COMMIT, true);
        check(add.accepted && add.baseline == 10 && add.scheduleAuto,
                "erase-continue: new stroke after converted ink keeps baseline 10");
        PendingBatch ob = new PendingBatch();
        ob.add(add.groupId, Arrays.asList((Object) new PageTracker.ObjectKey("new1", 9100)), kof);
        ArrayList<Object> oldLive = new ArrayList<Object>();
        for (int i = 0; i < 10; i++) oldLive.add(new PageTracker.ObjectKey("old" + i, 9200 + i));
        oldLive.add(new PageTracker.ObjectKey("new1", 9100));
        PendingBatch.Resolved or = ob.resolveAgainst(oldLive, kof);
        checkEq(or.strokes.size(), 1, "erase-continue: only the new stroke converts");
        check(or.strokes.get(0) == oldLive.get(10), "erase-continue: old ink never in batch");
    }

    private static void testOcrGeometryAndPerCharGateV116() {
        // Real-sample calibration: the module geometry must keep the third glyph
        // of "卢玉倩" both confident and well separated from the runner-up.
        checkEq(OcrProtocol.LINE_MARGIN, 6, "ocr geom: thin margin");
        checkEq(OcrProtocol.LINE_HEIGHT, 112, "ocr geom: canvas = ink + 2*margin");
        checkEq(OcrProtocol.INPUT_WIDTH_PAD, 32, "ocr geom: width padded to 32");
        checkEq(OcrPreprocessor.paddedWidth(123), 128, "ocr geom: 123 -> 128");
        checkEq(OcrPreprocessor.paddedWidth(320), 320, "ocr geom: already aligned stays");
        checkEq(OcrPreprocessor.paddedWidth(1), 32, "ocr geom: tiny width padded");
        check(OcrPreprocessor.paddedWidth(OcrProtocol.MAX_MODEL_WIDTH)
                == OcrProtocol.MAX_MODEL_WIDTH, "ocr geom: pad never exceeds model cap");

        List<List<Geom.Point>> pts = threeCharPoints();
        LineImage image = OcrLineRenderer.render(pts);
        check(image != null, "ocr geom: renders with thin margin");
        checkEq(image.height, OcrProtocol.LINE_HEIGHT, "ocr geom: rendered height matches constant");
        // Horizontal margin must stay small: canvas width is ink width plus the
        // configured margin and pen radius only (no 16px frame like v116-before).
        float expectedWidth = 460f * image.scale + 2f * OcrProtocol.LINE_MARGIN
                + OcrProtocol.PEN_WIDTH;
        check(Math.abs(image.width - expectedWidth) <= 3f,
                "ocr geom: canvas width is ink + thin margin only");
        check(image.margin <= OcrProtocol.LINE_MARGIN + OcrProtocol.PEN_WIDTH,
                "ocr geom: horizontal offset is the thin margin");
        // Ink must reach near the top/bottom of the canvas (small margin only).
        int firstInkRow = -1, lastInkRow = -1;
        for (int y = 0; y < image.height; y++) {
            for (int x = 0; x < image.width; x++) {
                if ((image.gray[y * image.width + x] & 0xff) < 200) {
                    if (firstInkRow < 0) firstInkRow = y;
                    lastInkRow = y;
                    break;
                }
            }
        }
        check(firstInkRow >= 0 && firstInkRow <= OcrProtocol.LINE_MARGIN + 3,
                "ocr geom: ink starts near the top margin");
        check(lastInkRow >= image.height - OcrProtocol.LINE_MARGIN - 4,
                "ocr geom: ink reaches the bottom margin");
        check(image.height - (lastInkRow - firstInkRow + 1) <= 2 * OcrProtocol.LINE_MARGIN + 6,
                "ocr geom: ink fills the canvas height");

        // Preprocessing pads with white and keeps values in [-1,1].
        byte[] gray = new byte[40 * 20];
        for (int i = 0; i < gray.length; i++) gray[i] = (byte) (i % 2 == 0 ? 0 : 255);
        float[] out = OcrPreprocessor.preprocess(gray, 40, 20, 10);
        int padded = OcrPreprocessor.paddedWidth(10);
        checkEq(out.length, 3 * OcrProtocol.INPUT_HEIGHT * padded,
                "ocr geom: preprocessed length uses padded width");
        for (float v : out) {
            check(v >= -1.0001f && v <= 1.0001f, "ocr geom: normalized value in range");
        }
        // Right padding is white (+1).
        float lastCol = out[OcrProtocol.INPUT_HEIGHT * padded - 1];
        check(Math.abs(lastCol - 1f) < 0.001f, "ocr geom: right padding is white");

        // Per-character gate: an ambiguous character (high probability but a
        // near-tie with the runner-up) is skipped instead of replaced; and even
        // 0.99/0.90 standalone OCR never replaces valid HWR CJK without N-best match.
        Converter.Recognition hNoCand = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        Converter.Recognition h = hwr("卢玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        h.candidates = new String[]{"卢玉清", "卢玉倩"};
        LineImage img3 = OcrLineRenderer.render(pts);
        float[] hc = new float[3];
        for (int i = 0; i < 3; i++) hc[i] = img3.projectX(Geom.bbox(pts.get(i)).centerX());
        float[] starts = new float[]{hc[0] - 0.03f, hc[1] - 0.03f, hc[2] - 0.03f};
        float[] ends = new float[]{hc[0] + 0.03f, hc[1] + 0.03f, hc[2] + 0.03f};

        OcrResult strongOcr = new OcrResult("卢玉倩", 0.98f,
                new float[]{0.99f, 0.99f, 0.99f},
                new float[]{0.90f, 0.90f, 0.90f}, starts, ends);
        OcrTextAligner.Result standaloneBlocked = OcrTextAligner.align(
                hNoCand, pts, OcrResponse.ok(strongOcr), img3);
        check(!standaloneBlocked.applied && "no_nbest_corroboration".equals(standaloneBlocked.reason),
                "ocr gate: standalone OCR cannot override valid HWR CJK without N-best");

        OcrResult partial = new OcrResult("卢玉倩", 0.9f,
                new float[]{0.99f, 0.99f, 0.95f},
                new float[]{0.90f, 0.90f, 0.05f}, starts, ends);
        OcrTextAligner.Result r = OcrTextAligner.align(h, pts, OcrResponse.ok(partial), img3);
        check(!r.applied, "ocr gate: ambiguous character keeps HWR text");
        checkEq(r.recognition.text, "卢玉清", "ocr gate: no replacement without margin");
        check(r.reason.equals("low_char_margin"), "ocr gate: reports margin reason");

        // Strong per-character evidence replaces even when the line mean is low (with N-best).
        OcrResult lowLine = new OcrResult("卢玉倩", 0.36f,
                new float[]{0.99f, 0.99f, 0.95f},
                new float[]{0.90f, 0.90f, 0.90f}, starts, ends);
        OcrTextAligner.Result r2 = OcrTextAligner.align(h, pts, OcrResponse.ok(lowLine), img3);
        check(r2.applied && "卢玉倩".equals(r2.recognition.text),
                "ocr gate: per-character evidence works with a low line mean");
        checkEq(r2.changed, 1, "ocr gate: only the differing character counts as changed");
        check(r2.accepted.length == 3 && r2.accepted[0] && r2.accepted[1] && r2.accepted[2],
                "ocr gate: accepted flags cover every visible position");

        // One ambiguous character must not block its confident neighbours: here
        // position 2 keeps HWR while position 0 still changes.
        Converter.Recognition h2 = hwr("清玉清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        h2.candidates = new String[]{"清玉清", "卢玉倩", "卢玉清"};
        OcrResult mixedGate = new OcrResult("卢玉倩", 0.9f,
                new float[]{0.99f, 0.99f, 0.99f},
                new float[]{0.90f, 0.90f, 0.10f}, starts, ends);
        OcrTextAligner.Result r3 = OcrTextAligner.align(h2, pts, OcrResponse.ok(mixedGate), img3);
        check(r3.applied && "卢玉倩".equals(r3.recognition.text) == false
                        && "卢玉清".equals(r3.recognition.text),
                "ocr gate: ambiguous neighbour skipped, others still applied");
        checkEq(r3.changed, 1, "ocr gate: exactly one character changed");
        check(!r3.accepted[2] && r3.accepted[0],
                "ocr gate: accepted flags distinguish the skipped position");

        // A line mean below the coarse floor is still rejected outright.
        OcrResult tooLow = new OcrResult("卢玉倩", 0.10f,
                new float[]{0.99f, 0.99f, 0.99f},
                new float[]{0.90f, 0.90f, 0.90f}, starts, ends);
        check("low_confidence".equals(
                        OcrTextAligner.align(h, pts, OcrResponse.ok(tooLow), img3).reason),
                "ocr gate: coarse line floor still applies");

        // Missing margin array (older payload) fails closed per character.
        OcrResult noMargin = new OcrResult("卢玉倩", 0.9f,
                new float[]{0.99f, 0.99f, 0.99f}, starts, ends);
        check(!OcrTextAligner.align(h, pts, OcrResponse.ok(noMargin), img3).applied,
                "ocr gate: missing margin fails closed");

        // CTC decoder emits the margin and keeps the shape consistent.
        List<String> small = Arrays.asList("一", "二", "三");
        int T = 4;
        float[] logits = new float[T * 5];
        int[] labels = new int[]{1, 0, 2, 4};
        for (int t = 0; t < T; t++) {
            for (int c = 0; c < 5; c++) logits[t * 5 + c] = 0.05f;
            logits[t * 5 + labels[t]] = 0.85f;
        }
        OcrResult dec = OcrCtcDecoder.decode(logits, T, 5, small);
        checkEq(dec.text, "一二 ", "ocr gate: ctc decode text");
        checkEq(dec.charMargin.length, dec.text.length(), "ocr gate: ctc margin array shape");
        check(dec.charMargin[0] > 0.7f, "ocr gate: ctc margin reflects separation");
        checkEq(dec.charConfidence.length, dec.text.length(), "ocr gate: ctc confidence shape");

        // Prefetch planner reuses the converter's line grouping and is bounded.
        List<LineImage> planned = OcrPrefetchPlanner.plan(pts);
        checkEq(planned.size(), 1, "ocr prefetch: one line planned");
        check(planned.get(0).width > 0 && planned.get(0).height == OcrProtocol.LINE_HEIGHT,
                "ocr prefetch: planned image matches renderer geometry");
        check(OcrPrefetchPlanner.plan(new ArrayList<List<Geom.Point>>()).isEmpty(),
                "ocr prefetch: empty input yields no images");
        ArrayList<List<Geom.Point>> tooMany = new ArrayList<List<Geom.Point>>();
        for (int i = 0; i <= OcrProtocol.MAX_RENDER_STROKES; i++) {
            tooMany.add(Arrays.asList(new Geom.Point(i, 0f), new Geom.Point(i, 1f)));
        }
        check(OcrPrefetchPlanner.plan(tooMany).isEmpty(),
                "ocr prefetch: over-limit input yields no images");
    }

    private static void testOcrShapeContractV117() {
        // Regression for the real-device failure: preprocess() returns a buffer
        // padded to a 32-multiple, so the tensor shape MUST use that padded
        // width. v116 passed the unpadded width and every request failed with
        // "requires N elements but the buffer has M".
        int[] widths = new int[]{1, 17, 43, 48, 50, 64, 75, 76, 110, 123, 226, 320, 512, 1024};
        for (int rw : widths) {
            int padded = OcrPreprocessor.paddedWidth(rw);
            check(padded % OcrProtocol.INPUT_WIDTH_PAD == 0 || padded == OcrProtocol.MAX_MODEL_WIDTH,
                    "v117 shape: padded width is a 32-multiple (or the cap)");
            check(padded >= rw && padded <= OcrProtocol.MAX_MODEL_WIDTH,
                    "v117 shape: padded width bounds");
            long[] shape = OcrPreprocessor.inputShape(rw);
            checkEq(shape.length, 4, "v117 shape: rank 4");
            checkEq(shape[0], 1L, "v117 shape: batch 1");
            checkEq(shape[1], 3L, "v117 shape: 3 channels");
            checkEq(shape[2], (long) OcrProtocol.INPUT_HEIGHT, "v117 shape: height 48");
            checkEq(shape[3], (long) padded, "v117 shape: tensor width is padded width");
            long elements = shape[0] * shape[1] * shape[2] * shape[3];
            checkEq(elements, (long) OcrPreprocessor.inputElementCount(rw),
                    "v117 shape: element count matches helper");
            // For every non-aligned resized width the padded buffer is LARGER
            // than the unpadded tensor would expect: mixing the two was the bug.
            byte[] gray = new byte[40 * 20];
            for (int i = 0; i < gray.length; i++) gray[i] = (byte) (i & 0xff);
            float[] input = OcrPreprocessor.preprocess(gray, 40, 20, rw);
            checkEq(input.length, (int) elements,
                    "v117 shape: preprocess buffer length equals tensor elements");
            if (rw % OcrProtocol.INPUT_WIDTH_PAD != 0) {
                long unpadded = 3L * OcrProtocol.INPUT_HEIGHT * rw;
                check(unpadded != elements,
                        "v117 shape: unpadded shape would have failed the element check");
            }
        }

        // Multi-char dictionary tokens (emoji / surrogate pairs) cannot be
        // represented as one Java char; they must not break the per-char array
        // shape invariant that the IPC result check depends on.
        List<String> dict = Arrays.asList("一", "\uD83D\uDE00", "二");
        String[] tokens = OcrDictionary.buildTokens(dict);
        int T = 4;
        float[] logits = new float[T * 5];
        int[] labels = new int[]{1, 2, 3, 0};
        for (int t = 0; t < T; t++) {
            for (int c = 0; c < 5; c++) logits[t * 5 + c] = 0.01f;
            logits[t * 5 + labels[t]] = 0.9f;
        }
        OcrResult r = OcrCtcDecoder.decode(logits, T, 5, dict);
        checkEq(r.text, "一二", "v117 ctc: non-char token skipped");
        checkEq(r.charConfidence.length, r.text.length(), "v117 ctc: confidence length matches text chars");
        checkEq(r.charMargin.length, r.text.length(), "v117 ctc: margin length matches text chars");
        checkEq(r.charStartX.length, r.text.length(), "v117 ctc: start length matches text chars");
        checkEq(r.charEndX.length, r.text.length(), "v117 ctc: end length matches text chars");
    }

    private static void testOcrBoundsAndOverflowHardening() {
        checkEq(OcrProtocol.MAX_TIME_STEPS, 4096, "ocr bounds: shared MAX_TIME_STEPS constant");

        // 32-bit overflow bypass regression: 65536 * 65536 overflows int to 0.
        boolean overflow3Rejected = false;
        try {
            OcrPreprocessor.preprocess(new byte[0], 65536, 65536);
        } catch (IllegalArgumentException expected) {
            overflow3Rejected = true;
        }
        check(overflow3Rejected, "ocr bounds: 65536x65536 empty array rejected (3-arg preprocess)");

        boolean overflow4Rejected = false;
        try {
            OcrPreprocessor.preprocess(new byte[0], 65536, 65536, 32);
        } catch (IllegalArgumentException expected) {
            overflow4Rejected = true;
        }
        check(overflow4Rejected, "ocr bounds: 65536x65536 empty array rejected (4-arg preprocess)");

        boolean overflowResizeRejected = false;
        try {
            OcrPreprocessor.resizedWidth(65536, 65536);
        } catch (IllegalArgumentException expected) {
            overflowResizeRejected = true;
        }
        check(overflowResizeRejected, "ocr bounds: 65536x65536 rejected in resizedWidth");

        // Over MAX_IMAGE_WIDTH and MAX_IMAGE_HEIGHT rejected in both resizedWidth and preprocess.
        int overW = OcrProtocol.MAX_IMAGE_WIDTH + 1;
        int overH = OcrProtocol.MAX_IMAGE_HEIGHT + 1;
        boolean overWResize = false;
        try {
            OcrPreprocessor.resizedWidth(overW, 16);
        } catch (IllegalArgumentException expected) {
            overWResize = true;
        }
        check(overWResize, "ocr bounds: width > MAX_IMAGE_WIDTH rejected in resizedWidth");

        boolean overHResize = false;
        try {
            OcrPreprocessor.resizedWidth(16, overH);
        } catch (IllegalArgumentException expected) {
            overHResize = true;
        }
        check(overHResize, "ocr bounds: height > MAX_IMAGE_HEIGHT rejected in resizedWidth");

        boolean overWPre = false;
        try {
            OcrPreprocessor.preprocess(new byte[overW], overW, 1, 32);
        } catch (IllegalArgumentException expected) {
            overWPre = true;
        }
        check(overWPre, "ocr bounds: width > MAX_IMAGE_WIDTH rejected in preprocess");

        boolean overHPre = false;
        try {
            OcrPreprocessor.preprocess(new byte[overH], 1, overH, 32);
        } catch (IllegalArgumentException expected) {
            overHPre = true;
        }
        check(overHPre, "ocr bounds: height > MAX_IMAGE_HEIGHT rejected in preprocess");

        // Valid boundary dimensions: MAX_IMAGE_WIDTH x 1 (2048x1) and 1 x MAX_IMAGE_HEIGHT (1x160).
        byte[] maxWide = new byte[OcrProtocol.MAX_IMAGE_WIDTH];
        Arrays.fill(maxWide, (byte) 128);
        int maxWideRw = OcrPreprocessor.resizedWidth(OcrProtocol.MAX_IMAGE_WIDTH, 1);
        checkEq(maxWideRw, OcrProtocol.MAX_MODEL_WIDTH, "ocr bounds: 2048x1 resizedWidth capped at MAX_MODEL_WIDTH");
        float[] maxWideOut = OcrPreprocessor.preprocess(maxWide, OcrProtocol.MAX_IMAGE_WIDTH, 1);
        checkEq(maxWideOut.length, OcrPreprocessor.inputElementCount(maxWideRw),
                "ocr bounds: 2048x1 preprocess length matches inputElementCount");
        check(maxWideOut[0] >= -1.0001f && maxWideOut[0] <= 1.0001f,
                "ocr bounds: 2048x1 normalized value in [-1, 1]");

        byte[] maxTall = new byte[OcrProtocol.MAX_IMAGE_HEIGHT];
        Arrays.fill(maxTall, (byte) 64);
        int maxTallRw = OcrPreprocessor.resizedWidth(1, OcrProtocol.MAX_IMAGE_HEIGHT);
        checkEq(maxTallRw, 1, "ocr bounds: 1x160 resizedWidth is 1");
        float[] maxTallOut = OcrPreprocessor.preprocess(maxTall, 1, OcrProtocol.MAX_IMAGE_HEIGHT);
        checkEq(maxTallOut.length, OcrPreprocessor.inputElementCount(maxTallRw),
                "ocr bounds: 1x160 preprocess length matches inputElementCount");
        check(maxTallOut[0] >= -1.0001f && maxTallOut[0] <= 1.0001f,
                "ocr bounds: 1x160 normalized value in [-1, 1]");

        // Length mismatch and null gray input rejected.
        boolean shortGray = false;
        try {
            OcrPreprocessor.preprocess(new byte[40 * 20 - 1], 40, 20, 32);
        } catch (IllegalArgumentException expected) {
            shortGray = true;
        }
        check(shortGray, "ocr bounds: short gray buffer rejected");

        boolean longGray = false;
        try {
            OcrPreprocessor.preprocess(new byte[40 * 20 + 1], 40, 20, 32);
        } catch (IllegalArgumentException expected) {
            longGray = true;
        }
        check(longGray, "ocr bounds: oversized gray buffer rejected");

        boolean nullGray = false;
        try {
            OcrPreprocessor.preprocess(null, 40, 20, 32);
        } catch (IllegalArgumentException expected) {
            nullGray = true;
        }
        check(nullGray, "ocr bounds: null gray buffer rejected");

        // OcrCtcDecoder timeSteps lower/upper bounds.
        List<String> small = Arrays.asList("一", "二", "三");
        int classes = small.size() + 2;

        boolean zeroSteps = false;
        try {
            OcrCtcDecoder.decode(new float[0], 0, classes, small);
        } catch (IllegalArgumentException expected) {
            zeroSteps = true;
        }
        check(zeroSteps, "ocr bounds: ctc timeSteps=0 rejected");

        boolean negSteps = false;
        try {
            OcrCtcDecoder.decode(new float[classes], -1, classes, small);
        } catch (IllegalArgumentException expected) {
            negSteps = true;
        }
        check(negSteps, "ocr bounds: ctc timeSteps=-1 rejected");

        int overSteps = OcrProtocol.MAX_TIME_STEPS + 1;
        boolean overStepsRejected = false;
        try {
            OcrCtcDecoder.decode(new float[overSteps * classes], overSteps, classes, small);
        } catch (IllegalArgumentException expected) {
            overStepsRejected = true;
        }
        check(overStepsRejected, "ocr bounds: ctc timeSteps=4097 rejected");

        // Exact boundary timeSteps = MAX_TIME_STEPS (4096) is accepted for both float[] and FloatBuffer.
        float[] maxStepsLogits = new float[OcrProtocol.MAX_TIME_STEPS * classes];
        for (int t = 0; t < OcrProtocol.MAX_TIME_STEPS; t++) {
            maxStepsLogits[t * classes] = 0.99f;
        }
        OcrResult maxStepsRes = OcrCtcDecoder.decode(
                maxStepsLogits, OcrProtocol.MAX_TIME_STEPS, classes, small);
        checkEq(maxStepsRes.text, "", "ocr bounds: ctc timeSteps=4096 all-blank accepted");
        OcrResult maxStepsFbRes = OcrCtcDecoder.decode(
                FloatBuffer.wrap(maxStepsLogits), OcrProtocol.MAX_TIME_STEPS, classes, small);
        checkEq(maxStepsFbRes.text, "", "ocr bounds: ctc fb timeSteps=4096 all-blank accepted");

        // Overflow guard: expected = (long) timeSteps * classes > Integer.MAX_VALUE rejected on both overloads.
        List<String> hugeDict = new java.util.AbstractList<String>() {
            @Override public String get(int index) { return "一"; }
            @Override public int size() { return 1_000_000; }
        };
        int hugeClasses = hugeDict.size() + 2;
        boolean hugeArrRejected = false;
        try {
            OcrCtcDecoder.decode(new float[0], OcrProtocol.MAX_TIME_STEPS, hugeClasses, hugeDict);
        } catch (IllegalArgumentException expected) {
            hugeArrRejected = true;
        }
        check(hugeArrRejected, "ocr bounds: ctc float[] expected > Integer.MAX_VALUE rejected");

        boolean hugeFbRejected = false;
        try {
            OcrCtcDecoder.decode(FloatBuffer.wrap(new float[0]), OcrProtocol.MAX_TIME_STEPS, hugeClasses, hugeDict);
        } catch (IllegalArgumentException expected) {
            hugeFbRejected = true;
        }
        check(hugeFbRejected, "ocr bounds: ctc FloatBuffer expected > Integer.MAX_VALUE rejected");
    }

    // ---------- v118: formula vector tracing, selection modes/batch ----------

    private static byte[] maskOf(int w, int h) { return new byte[w * h]; }

    private static void setPx(byte[] m, int w, int h, int x, int y, int r) {
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                int nx = x + dx, ny = y + dy;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                if (dx * dx + dy * dy <= r * r + 1) m[ny * w + nx] = 1;
            }
        }
    }

    private static void drawSegment(byte[] m, int w, int h, float x0, float y0,
            float x1, float y1, int r) {
        int steps = (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) * 2f) + 1;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            setPx(m, w, h, Math.round(x0 + (x1 - x0) * t), Math.round(y0 + (y1 - y0) * t), r);
        }
    }

    private static void fillRect(byte[] m, int w, int h, int x0, int y0, int x1, int y1) {
        for (int y = Math.max(0, y0); y <= Math.min(h - 1, y1); y++) {
            for (int x = Math.max(0, x0); x <= Math.min(w - 1, x1); x++) {
                m[y * w + x] = 1;
            }
        }
    }

    private static Geom.Box boxOfPoints(List<List<Geom.Point>> lines) {
        float l = Float.POSITIVE_INFINITY, t = Float.POSITIVE_INFINITY;
        float r = Float.NEGATIVE_INFINITY, b = Float.NEGATIVE_INFINITY;
        for (List<Geom.Point> line : lines) {
            for (Geom.Point p : line) {
                l = Math.min(l, p.x); t = Math.min(t, p.y);
                r = Math.max(r, p.x); b = Math.max(b, p.y);
            }
        }
        return new Geom.Box(l, t, r, b);
    }

    private static void testFormulaTracerV118() {
        // 1) Horizontal line (fraction bar) traces to a long horizontal polyline.
        byte[] m = maskOf(90, 24);
        fillRect(m, 90, 24, 10, 11, 79, 12);
        List<List<Geom.Point>> lines = FormulaTracer.traceMask(m, 90, 24);
        check(lines.size() >= 1, "v118 trace: horizontal line yields stroke(s)");
        float minX = 1000f, maxX = -1f, minY = 1000f, maxY = -1f;
        for (List<Geom.Point> l : lines) {
            for (Geom.Point p : l) {
                minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x);
                minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y);
            }
        }
        check(minX <= 12f && maxX >= 77f, "v118 trace: horizontal stroke spans the bar");
        check(maxY - minY <= 2.5f, "v118 trace: horizontal bar stays horizontal");
        Geom.Box target = new Geom.Box(100f, 50f, 460f, 146f);
        List<StrokeSpec> specs = FormulaTracer.toStrokeSpecs(lines, 90, 24, target,
                0xFF112233, 6f);
        check(!specs.isEmpty(), "v118 trace: horizontal bar becomes StrokeSpec(s)");
        StrokeSpec sp = specs.get(0);
        checkEq(sp.penName, GlyphRenderer.FIXED_PEN_NAME, "v118 trace: uses InkPen2 pen");
        checkEq(sp.color, 0xFF112233, "v118 trace: keeps page color");
        check(Math.abs(sp.penSize - 6f) < 0.001f, "v118 trace: keeps requested pen size");
        check(sp.xs.length == sp.ys.length && sp.xs.length == sp.pressures.length
                && sp.xs.length == sp.timestamps.length, "v118 trace: stroke arrays aligned");
        check(sp.xs.length >= 2 && sp.xs.length <= FormulaTracer.MAX_POINTS_PER_STROKE,
                "v118 trace: points bounded and >=2");
        for (int i = 0; i < sp.xs.length; i++) {
            check(sp.xs[i] >= target.left - 0.01f && sp.xs[i] <= target.right + 0.01f
                    && sp.ys[i] >= target.top - 0.01f && sp.ys[i] <= target.bottom + 0.01f,
                    "v118 trace: mapped point inside target box");
            if (i > 0) check(sp.timestamps[i] > sp.timestamps[i - 1],
                    "v118 trace: timestamps increase");
        }
        check(Math.abs(sp.ys[0] - target.top - (11.5f / 24f) * target.height()) < 3f,
                "v118 trace: vertical position preserves bitmap aspect mapping");
        // Mapping preserves the bitmap's aspect ratio in the target box.
        check(Math.abs((target.width() / 90f) - (target.height() / 24f)) < 0.001f,
                "v118 trace: target box used by caller is aspect-exact");

        // 2) Two parentheses (curved, disconnected) become separate strokes left/right.
        byte[] paren = maskOf(110, 70);
        for (int i = 0; i <= 100; i++) {
            float t = (float) (-Math.PI / 2 + Math.PI * i / 100.0);
            float x = 35f - 12f * (float) Math.cos(t);
            float y = 35f + 24f * (float) Math.sin(t);
            setPx(paren, 110, 70, Math.round(x), Math.round(y), 1);
        }
        for (int i = 0; i <= 100; i++) {
            float t = (float) (-Math.PI / 2 + Math.PI * i / 100.0);
            float x = 75f + 12f * (float) Math.cos(t);
            float y = 35f + 24f * (float) Math.sin(t);
            setPx(paren, 110, 70, Math.round(x), Math.round(y), 1);
        }
        List<List<Geom.Point>> plines = FormulaTracer.traceMask(paren, 110, 70);
        check(plines.size() >= 2, "v118 trace: two parentheses yield >=2 strokes");
        float leftMax = -1f, rightMin = 1000f;
        for (List<Geom.Point> l : plines) {
            Geom.Box b = boxOfPoints(Arrays.asList(l));
            if (b.centerX() < 55f) leftMax = Math.max(leftMax, b.right);
            else rightMin = Math.min(rightMin, b.left);
        }
        check(leftMax > 0f && rightMin < 1000f && leftMax < rightMin,
                "v118 trace: parentheses stay separate left/right strokes");
        check(plines.size() <= 8, "v118 trace: parentheses do not explode into many strokes");

        // 3) Fraction layout: numerator, fraction bar and denominator stay
        // separate strokes ordered top/middle/bottom with the bar widest.
        byte[] frac = maskOf(130, 96);
        fillRect(frac, 130, 96, 30, 12, 100, 14);
        fillRect(frac, 130, 96, 8, 45, 122, 47);
        fillRect(frac, 130, 96, 30, 78, 100, 80);
        List<List<Geom.Point>> fl = FormulaTracer.traceMask(frac, 130, 96);
        check(fl.size() >= 3, "v118 trace: numerator/bar/denominator are separate strokes");
        int barCount = 0;
        float barWidth = 0f, topY = 1000f, bottomY = -1f;
        for (List<Geom.Point> l : fl) {
            Geom.Box b = boxOfPoints(Arrays.asList(l));
            if (b.width() > barWidth) { barWidth = b.width(); barCount = 1; }
            else if (Math.abs(b.width() - barWidth) < 3f) barCount++;
            topY = Math.min(topY, b.top); bottomY = Math.max(bottomY, b.bottom);
        }
        check(barWidth >= 100f, "v118 trace: fraction bar keeps full width");
        check(topY < 20f && bottomY > 75f,
                "v118 trace: numerator and denominator stay vertically separated");
        List<StrokeSpec> fspecs = FormulaTracer.toStrokeSpecs(fl, 130, 96,
                new Geom.Box(200f, 100f, 200f + 130f, 100f + 96f), 0xFF000000, 4f);
        float fMaxY = -1f, fMinY = 10000f;
        for (StrokeSpec f : fspecs) {
            for (float y : f.ys) { fMaxY = Math.max(fMaxY, y); fMinY = Math.min(fMinY, y); }
        }
        check(fMaxY - fMinY > 60f, "v118 trace: fraction vertical layout preserved in page box");

        // 4) Adjacent characters + superscript: separate components remain
        // separate strokes in the right order, never one merged bounding box.
        byte[] chars = maskOf(160, 60);
        fillRect(chars, 160, 60, 10, 25, 38, 50);
        fillRect(chars, 160, 60, 70, 25, 98, 50);
        fillRect(chars, 160, 60, 110, 8, 130, 20);
        List<List<Geom.Point>> cl = FormulaTracer.traceMask(chars, 160, 60);
        check(cl.size() >= 3, "v118 trace: adjacent glyphs + superscript stay separate");
        float c1 = 0f, c2 = 0f, c3 = 0f;
        int seenCount = 0;
        for (List<Geom.Point> l : cl) {
            Geom.Box b = boxOfPoints(Arrays.asList(l));
            if (seenCount == 0) c1 = b.centerX();
            else if (b.centerY() < 20f) c3 = b.centerX();
            else if (b.centerX() < 55f) c1 = b.centerX();
            else c2 = b.centerX();
            seenCount++;
        }
        check(c1 > 0f && c2 > c1, "v118 trace: adjacent character strokes ordered left-to-right");
        // Disconnected tiny superscript produces a separate top component.
        boolean hasSup = false;
        for (List<Geom.Point> l : cl) {
            if (boxOfPoints(Arrays.asList(l)).centerY() < 22f) hasSup = true;
        }
        check(hasSup, "v118 trace: superscript kept as its own component");

        // 5) Empty / all-white bitmap is rejected (no zero-stroke result).
        try {
            FormulaTracer.traceMask(maskOf(40, 20), 40, 20);
            check(false, "v118 trace: empty mask rejected");
        } catch (IllegalArgumentException expected) { passed++; }

        // 6) Too wide / too tall / too many pixels / bad sizes rejected.
        try {
            FormulaTracer.traceMask(new byte[(FormulaTracer.MAX_WIDTH + 1) * 4],
                    FormulaTracer.MAX_WIDTH + 1, 4);
            check(false, "v118 trace: over-wide mask rejected");
        } catch (IllegalArgumentException expected) { passed++; }
        try {
            FormulaTracer.traceMask(new byte[4 * (FormulaTracer.MAX_HEIGHT + 1)],
                    4, FormulaTracer.MAX_HEIGHT + 1);
            check(false, "v118 trace: over-tall mask rejected");
        } catch (IllegalArgumentException expected) { passed++; }
        try {
            FormulaTracer.traceMask(new byte[FormulaTracer.MAX_WIDTH * 1000],
                    FormulaTracer.MAX_WIDTH, 1000);
            check(false, "v118 trace: over MAX_PIXELS rejected");
        } catch (IllegalArgumentException expected) { passed++; }
        try {
            FormulaTracer.traceMask(new byte[10], 4, 4);
            check(false, "v118 trace: mask length mismatch rejected");
        } catch (IllegalArgumentException expected) { passed++; }

        // 7) Bounded pen size clamping (page color/width bounded) & invalid target.
        List<List<Geom.Point>> tiny = FormulaTracer.traceMask(
                new byte[]{1}, 1, 1);
        check(tiny.size() == 1 && tiny.get(0).size() == 1, "v118 trace: single dot yields one dot");
        StrokeSpec dot = FormulaTracer.toStrokeSpecs(tiny, 1, 1,
                new Geom.Box(10f, 10f, 20f, 20f), 0xFF000000, -5f).get(0);
        check(dot.xs.length == 2, "v118 trace: dot becomes a 2-point stroke");
        checkEq(dot.penSize, FormulaTracer.DEFAULT_PEN_SIZE, "v118 trace: invalid pen size -> default");
        checkEq(FormulaTracer.clampPenSize(999f), FormulaTracer.MAX_PEN_SIZE,
                "v118 trace: pen size clamped max");
        checkEq(FormulaTracer.clampPenSize(0.01f), FormulaTracer.MIN_PEN_SIZE,
                "v118 trace: pen size clamped min");
        try {
            FormulaTracer.toStrokeSpecs(tiny, 1, 1, new Geom.Box(1f, 1f, 0f, 0f),
                    0, 4f);
            check(false, "v118 trace: degenerate target rejected");
        } catch (IllegalArgumentException expected) { passed++; }
    }

    private static void testFormulaTracerOptimizationRegressions() {
        // 1) Input mask must remain completely unmodified (read-only), including non-0/1 values.
        int mw = 48, mh = 36;
        byte[] rawMask = maskOf(mw, mh);
        fillRect(rawMask, mw, mh, 6, 8, 40, 12);
        fillRect(rawMask, mw, mh, 20, 4, 24, 30);
        for (int i = 0; i < rawMask.length; i++) {
            if (rawMask[i] != 0) {
                rawMask[i] = (byte) ((i % 3 == 0) ? -1 : ((i % 3 == 1) ? 7 : 1));
            }
        }
        byte[] snapshot = rawMask.clone();
        List<List<Geom.Point>> rawLines = FormulaTracer.traceMask(rawMask, mw, mh);
        check(!rawLines.isEmpty(), "tracer opt: non-binary mask produces polylines");
        check(Arrays.equals(rawMask, snapshot), "tracer opt: input mask is strictly read-only");

        // 2) Bounding-box thinning on a large blank-margin canvas must match a tight canvas
        //    shifted by the exact (offX, offY) offset.
        int tw = 44, th = 32;
        byte[] tight = maskOf(tw, th);
        fillRect(tight, tw, th, 4, 4, 38, 8);
        fillRect(tight, tw, th, 4, 8, 8, 26);
        for (int k = 0; k < 16; k++) {
            fillRect(tight, tw, th, 14 + k, 12 + k / 2, 16 + k, 14 + k / 2);
        }
        int lw = 320, lh = 180;
        int offX = 140, offY = 74;
        byte[] padded = maskOf(lw, lh);
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                padded[(y + offY) * lw + (x + offX)] = tight[y * tw + x];
            }
        }
        List<List<Geom.Point>> tightLines = FormulaTracer.traceMask(tight, tw, th);
        List<List<Geom.Point>> paddedLines = FormulaTracer.traceMask(padded, lw, lh);
        checkEq(paddedLines.size(), tightLines.size(),
                "tracer opt: large-margin bbox thinning yields identical stroke count");
        for (int i = 0; i < tightLines.size(); i++) {
            List<Geom.Point> a = tightLines.get(i);
            List<Geom.Point> b = paddedLines.get(i);
            checkEq(b.size(), a.size(), "tracer opt: shifted polyline point count matches");
            for (int j = 0; j < a.size(); j++) {
                check(Math.abs((b.get(j).x - offX) - a.get(j).x) < 0.001f
                        && Math.abs((b.get(j).y - offY) - a.get(j).y) < 0.001f,
                        "tracer opt: shifted polyline coordinates match exactly");
            }
        }

        // 3) Closed loop (all degree-2 pixels) is extracted intact as a single closed polyline.
        int cw = 40, ch = 34;
        byte[] loop = maskOf(cw, ch);
        for (int x = 10; x <= 28; x++) {
            loop[8 * cw + x] = 1;
            loop[24 * cw + x] = 1;
        }
        for (int y = 8; y <= 24; y++) {
            loop[y * cw + 10] = 1;
            loop[y * cw + 28] = 1;
        }
        List<List<Geom.Point>> loopLines = FormulaTracer.traceMask(loop, cw, ch);
        checkEq(loopLines.size(), 1, "tracer opt: closed degree-2 loop yields one polyline");
        List<Geom.Point> lp = loopLines.get(0);
        check(lp.size() >= 4, "tracer opt: closed loop retains corner vertices");
        Geom.Point first = lp.get(0);
        Geom.Point last = lp.get(lp.size() - 1);
        check(Math.abs(first.x - last.x) < 0.001f && Math.abs(first.y - last.y) < 0.001f,
                "tracer opt: closed loop ends at its starting vertex");
        Geom.Box loopBox = boxOfPoints(loopLines);
        check(Math.abs(loopBox.left - 10.5f) < 0.1f && Math.abs(loopBox.right - 28.5f) < 0.1f
                && Math.abs(loopBox.top - 8.5f) < 0.1f && Math.abs(loopBox.bottom - 24.5f) < 0.1f,
                "tracer opt: closed loop spans full rectangle");

        // 4) Junction / crossing node (degree > 2): 1px '+' cross has a degree-4 center
        //    and must yield all 4 branches without dropping any edge.
        int xw = 41, xh = 41;
        byte[] cross = maskOf(xw, xh);
        for (int x = 5; x <= 35; x++) cross[20 * xw + x] = 1;
        for (int y = 5; y <= 35; y++) cross[y * xw + 20] = 1;
        List<List<Geom.Point>> crossLines = FormulaTracer.traceMask(cross, xw, xh);
        checkEq(crossLines.size(), 4, "tracer opt: degree-4 cross yields 4 branches");
        Geom.Box crossBox = boxOfPoints(crossLines);
        check(Math.abs(crossBox.left - 5.5f) < 0.1f && Math.abs(crossBox.right - 35.5f) < 0.1f
                && Math.abs(crossBox.top - 5.5f) < 0.1f && Math.abs(crossBox.bottom - 35.5f) < 0.1f,
                "tracer opt: cross branches cover full horizontal and vertical extents");

        // 5) Isolated single dot (degree 0) coexisting with a line segment.
        int dw = 36, dh = 24;
        byte[] dotAndBar = maskOf(dw, dh);
        for (int x = 4; x <= 18; x++) dotAndBar[12 * dw + x] = 1;
        dotAndBar[6 * dw + 28] = 1; // isolated single pixel (degree 0)
        List<List<Geom.Point>> dbLines = FormulaTracer.traceMask(dotAndBar, dw, dh);
        checkEq(dbLines.size(), 2, "tracer opt: bar plus isolated dot yields 2 polylines");
        boolean foundDot = false;
        boolean foundBar = false;
        for (List<Geom.Point> line : dbLines) {
            if (line.size() == 1
                    && Math.abs(line.get(0).x - 28.5f) < 0.01f
                    && Math.abs(line.get(0).y - 6.5f) < 0.01f) {
                foundDot = true;
            } else if (line.size() >= 2) {
                Geom.Box bb = boxOfPoints(Arrays.asList(line));
                if (bb.left <= 5f && bb.right >= 18f) foundBar = true;
            }
        }
        check(foundDot && foundBar, "tracer opt: both isolated dot and bar preserved");
        List<StrokeSpec> dbSpecs = FormulaTracer.toStrokeSpecs(dbLines, dw, dh,
                new Geom.Box(0f, 0f, 36f, 24f), 0xFF000000, 4f);
        checkEq(dbSpecs.size(), 2, "tracer opt: isolated dot and bar both map to StrokeSpecs");

        // 6) Tiny masks (w < 3 || h < 3) and border-touching pixels must not go out of bounds.
        List<List<Geom.Point>> m2x2 = FormulaTracer.traceMask(new byte[]{1, 1, 0, 1}, 2, 2);
        check(!m2x2.isEmpty(), "tracer opt: 2x2 mask traces safely");
        List<List<Geom.Point>> m1x3 = FormulaTracer.traceMask(new byte[]{1, 1, 1}, 1, 3);
        checkEq(m1x3.size(), 1, "tracer opt: 1x3 vertical mask traces safely");
        List<List<Geom.Point>> m3x1 = FormulaTracer.traceMask(new byte[]{1, 1, 1}, 3, 1);
        checkEq(m3x1.size(), 1, "tracer opt: 3x1 horizontal mask traces safely");
        byte[] borderOnly = maskOf(10, 10);
        borderOnly[0] = 1;
        borderOnly[9] = 1;
        borderOnly[9 * 10 + 9] = 1;
        List<List<Geom.Point>> borderLines = FormulaTracer.traceMask(borderOnly, 10, 10);
        checkEq(borderLines.size(), 3, "tracer opt: border-touching isolated pixels trace safely");
    }

    private static void testSelectionModeAndPolicyV118() {
        check(SelectionMode.isKnownKey(SelectionMode.OFF), "v118 sel: off known");
        check(SelectionMode.isKnownKey(SelectionMode.RECT), "v118 sel: rect known");
        check(SelectionMode.isKnownKey(SelectionMode.LASSO), "v118 sel: lasso known");
        check(!SelectionMode.isKnownKey("circle"), "v118 sel: unknown key rejected");
        checkEq(SelectionMode.byKey("bogus"), SelectionMode.OFF, "v118 sel: unknown falls back off");
        checkEq(SelectionMode.next(SelectionMode.OFF), SelectionMode.RECT, "v118 sel: off -> rect");
        checkEq(SelectionMode.next(SelectionMode.RECT), SelectionMode.LASSO, "v118 sel: rect -> lasso");
        checkEq(SelectionMode.next(SelectionMode.LASSO), SelectionMode.OFF, "v118 sel: lasso -> off");
        check(SelectionMode.isAreaMode(SelectionMode.RECT), "v118 sel: rect is area mode");
        check(!SelectionMode.isAreaMode(SelectionMode.OFF), "v118 sel: off not area");
        check(SelectionMode.matchesSelectionType(SelectionMode.RECT,
                SelectionMode.TYPE_RECTANGLE), "v118 sel: rect matches native rectangle type");
        check(SelectionMode.matchesSelectionType(SelectionMode.LASSO,
                SelectionMode.TYPE_LASSO), "v118 sel: lasso matches native lasso type");
        check(!SelectionMode.matchesSelectionType(SelectionMode.RECT,
                SelectionMode.TYPE_LASSO), "v118 sel: rect rejects lasso type");
        check(!SelectionMode.matchesSelectionType(SelectionMode.LASSO,
                SelectionMode.TYPE_RECTANGLE), "v118 sel: lasso rejects rect type");
        check(!SelectionMode.matchesSelectionType(SelectionMode.RECT, "SELECT_TYPE_TOUCH"),
                "v118 sel: touch selection type rejected");
        check(!SelectionMode.matchesSelectionType(SelectionMode.OFF,
                "SELECT_TYPE_RECTANGLE"), "v118 sel: off mode never matches");

        String ok = null;
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 3, 3, true, true, 3)),
                ok, "v118 policy: valid rect selection accepted");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.LASSO, "SELECT_TYPE_LASSO", 1, 2, 2, true, true, 2)),
                null, "v118 policy: valid lasso selection accepted");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.OFF, "SELECT_TYPE_RECTANGLE", 1, 3, 3, true, true, 3)),
                "mode-not-area", "v118 policy: off mode rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_LASSO", 1, 3, 3, true, true, 3)),
                "selection-type-mismatch", "v118 policy: mismatched type rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 0, 3, 3, true, true, 3)),
                "cross-page-or-no-page", "v118 policy: no page rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 2, 3, 3, true, true, 3)),
                "cross-page-or-no-page", "v118 policy: multi-page rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 0, 0, true, true, 0)),
                "empty-selection", "v118 policy: empty selection rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 3, 2, true, true, 3)),
                "contains-non-stroke", "v118 policy: non-stroke rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 3, 3, false, true, 3)),
                "page-not-active", "v118 policy: inactive page rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 3, 3, true, false, 3)),
                "object-not-on-live-page", "v118 policy: missing live object rejected");
        checkEq(SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, "SELECT_TYPE_RECTANGLE", 1, 3, 3, true, true, 2)),
                "duplicate-objects", "v118 policy: duplicate object rejected");
        checkEq(SelectionPolicy.check(null), "no-observation", "v118 policy: null observation rejected");
        checkEq(SelectionMode.selectionTypeFromSpenSetting(SelectionMode.SPEN_SETTING_TYPE_RECT),
                SelectionMode.TYPE_RECTANGLE, "v118 sel: native rect tool maps to rectangle result");
        checkEq(SelectionMode.selectionTypeFromSpenSetting(SelectionMode.SPEN_SETTING_TYPE_LASSO),
                SelectionMode.TYPE_LASSO, "v118 sel: native lasso tool maps to lasso result");
        checkEq(SelectionMode.selectionTypeFromSpenSetting(SelectionMode.SPEN_SETTING_TYPE_CIRCLE),
                "SELECT_TYPE_CIRCLE", "v118 sel: native circle tool tracked distinctly");
        checkEq(SelectionMode.selectionTypeFromSpenSetting(99), "",
                "v118 sel: unknown native tool maps empty (rejected)");
        check(!SelectionMode.matchesSelectionType(SelectionMode.RECT,
                SelectionMode.selectionTypeFromSpenSetting(SelectionMode.SPEN_SETTING_TYPE_LASSO)),
                "v118 sel: rect mode rejects native lasso tool state");
        int[] c0 = ToolbarChain.appendUnique(null, 42);
        check(c0 != null && c0.length == 1 && c0[0] == 42,
                "v118 toolbar chain: entry appended to empty chain");
        int[] c1 = ToolbarChain.appendUnique(c0, 77);
        check(c1 != null && c1.length == 2 && c1[0] == 42 && c1[1] == 77,
                "v118 toolbar chain: entry appended after existing ids");
        check(ToolbarChain.appendUnique(c1, 77) == null,
                "v118 toolbar chain: duplicate id rejected");
        check(ToolbarChain.appendUnique(c1, 0) == null,
                "v118 toolbar chain: zero id rejected");
        // Selection callback wrappers can be fresh Java objects with the same
        // public identity key; resolve them onto the live snapshot object.
        final Stroke liveA = line("live-a", 0, 0, 10, 10, 0xFF000000);
        final Stroke liveB = line("live-b", 20, 0, 30, 10, 0xFF000000);
        final Stroke aliasA = line("live-a", 0, 0, 10, 10, 0xFF000000);
        final List<Stroke> liveList = Arrays.asList(liveA, liveB);
        SelectionBinding.KeyOf keyOf = new SelectionBinding.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey("uuid-" + ((Stroke) o).id, 0);
            }
        };
        SelectionBinding.Result br = SelectionBinding.resolve(
                Arrays.asList(aliasA, liveB), liveList, keyOf);
        check(br.allLive && br.liveObjects.size() == 2
                && br.liveObjects.get(0) == liveA && br.liveObjects.get(1) == liveB,
                "v118 binding: callback wrapper alias resolved to live object");
        check(br.distinctResolved == 2, "v118 binding: two distinct live objects");
        Stroke missing = line("missing", 0, 0, 1, 1, 0xFF000000);
        check(!SelectionBinding.resolve(Arrays.asList(aliasA, missing),
                liveList, keyOf).allLive, "v118 binding: missing live object rejected");
        SelectionBinding.Result dup = SelectionBinding.resolve(
                Arrays.asList(aliasA, aliasA), liveList, keyOf);
        check(dup.allLive && dup.distinctResolved == 1,
                "v118 binding: duplicate callback wrapper detected as one live object");
        SelectionBinding.Result empty = SelectionBinding.resolve(
                new ArrayList<Stroke>(), liveList, keyOf);
        check(empty.allLive && empty.liveObjects.isEmpty(),
                "v118 binding: empty selection resolves without false missing");
        // Regression: real Notes callback reports one page entry per selected
        // object (76 objects on one page -> pages=76). Merge only proven local
        // page identities; true cross-page selections must stay rejected.
        final class FakePage {
            final String id;
            final int handle;
            FakePage(String id, int handle) { this.id = id; this.handle = handle; }
        }
        SelectionPages.Identity pageIds = new SelectionPages.Identity() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                FakePage p = (FakePage) o;
                return new PageTracker.ObjectKey(p.id, p.handle);
            }
        };
        FakePage p1 = new FakePage("page-1", 701);
        ArrayList<Object> repeated76 = new ArrayList<Object>();
        for (int i = 0; i < 76; i++) repeated76.add(p1);
        SelectionPages.Result p76 = SelectionPages.normalize(repeated76, 76, pageIds);
        check(p76.distinctCount == 1 && p76.paired && p76.error.isEmpty(),
                "v118 pages: 76 same-page entries merge to one page");
        check(SelectionMode.matchesSelectionType(SelectionMode.ON,
                SelectionMode.TYPE_RECTANGLE)
                && SelectionMode.matchesSelectionType(SelectionMode.ON,
                SelectionMode.TYPE_LASSO),
                "v118 toggle: on accepts both native rectangle and lasso");
        check(!SelectionMode.matchesSelectionType(SelectionMode.ON, "SELECT_TYPE_CIRCLE"),
                "v118 toggle: on rejects non-area selection shapes");
        checkEq(SelectionMode.toggle(SelectionMode.OFF), SelectionMode.ON,
                "v118 toggle: off -> on");
        checkEq(SelectionMode.toggle(SelectionMode.ON), SelectionMode.OFF,
                "v118 toggle: on -> off");
        checkEq(SelectionMode.toggle(SelectionMode.RECT), SelectionMode.OFF,
                "v118 toggle: legacy rect -> off");
        int[] ti = ToolbarChain.insertAfter(new int[]{10, 20, 30}, 20, 99);
        check(ti != null && ti.length == 4 && ti[0] == 10 && ti[1] == 20
                && ti[2] == 99 && ti[3] == 30,
                "v118 toolbar chain: entry inserted right after native anchor");
        check(ToolbarChain.insertAfter(new int[]{10, 20}, 77, 99)[0] == 99,
                "v118 toolbar chain: missing anchor falls back to the visible front");
        check(ToolbarChain.insertAfter(new int[]{10, 20}, 10, 10) == null,
                "v118 toolbar chain: duplicate id rejected by insertAfter");
        check(ToolbarChain.contains(ti, 99),
                "v132 toolbar chain: contains finds mounted entry id");
        check(!ToolbarChain.contains(ti, 123),
                "v132 toolbar chain: contains false for absent id");
        check(!ToolbarChain.contains(ti, 0) && !ToolbarChain.contains(null, 99),
                "v132 toolbar chain: contains rejects zero/null");
        check(!ToolbarChain.contains(ti, -1) && !ToolbarChain.contains(new int[]{-1, 10}, -1),
                "toolbar chain: contains rejects negative/NO_ID");
        check(ToolbarChain.appendUnique(c1, -1) == null
                && ToolbarChain.appendUnique(c1, -42) == null,
                "toolbar chain: appendUnique rejects negative/NO_ID");
        check(ToolbarChain.insertAfter(new int[]{10, 20}, 10, 0) == null
                && ToolbarChain.insertAfter(new int[]{10, 20}, 10, -1) == null
                && ToolbarChain.insertAfter(new int[]{10, 20}, 10, -7) == null,
                "toolbar chain: insertAfter rejects zero and negative/NO_ID");
        check(ToolbarChain.insertAfter(new int[]{-1, 20}, -1, 99)[0] == 99,
                "toolbar chain: insertAfter ignores non-positive anchor id");
        check(!ToolbarChain.isValidChain(null)
                && !ToolbarChain.isValidChain(new int[]{})
                && !ToolbarChain.isValidChain(new int[]{42}),
                "toolbar chain: isValidChain rejects null/empty/single-node chain");
        check(!ToolbarChain.isValidChain(new int[]{10, 0})
                && !ToolbarChain.isValidChain(new int[]{10, -1})
                && !ToolbarChain.isValidChain(new int[]{10, 10}),
                "toolbar chain: isValidChain rejects non-positive or duplicate ids");
        check(ToolbarChain.isValidChain(new int[]{10, 20})
                && ToolbarChain.isValidChain(ti),
                "toolbar chain: isValidChain accepts valid chains of length >= 2");
        check(ToolbarChain.isValidForContainer(new int[]{10, 99, 20}, new int[]{10, 20, 30}, 99),
                "toolbar chain: isValidForContainer accepts valid chain with pending new id");
        check(!ToolbarChain.isValidForContainer(new int[]{10, 99, 88}, new int[]{10, 20, 30}, 99),
                "toolbar chain: isValidForContainer rejects chain with missing container member");
        check(!ToolbarChain.isValidForContainer(new int[]{99}, new int[]{10, 20}, 99),
                "toolbar chain: isValidForContainer rejects single-node chain");
        check(ToolbarChain.isValidForContainer(new int[]{10, 99, 20}, new int[]{10, 99, 20}, 0),
                "toolbar chain: isValidForContainer accepts in-place rechain when all ids exist");
        check(!ToolbarChain.isValidForContainer(new int[]{10, 99, 20}, new int[]{10, 20}, 0),
                "toolbar chain: isValidForContainer rejects in-place rechain when entry id absent");
        ArrayList<Object> wrapperAliases = new ArrayList<Object>();
        for (int i = 0; i < 76; i++) {
            wrapperAliases.add(i % 2 == 0 ? new FakePage("page-1", 701)
                    : new FakePage("page-alias", 701));
        }
        SelectionPages.Result alias76 = SelectionPages.normalize(wrapperAliases, 76, pageIds);
        check(alias76.distinctCount == 1 && alias76.paired && alias76.error.isEmpty(),
                "v118 pages: multiple wrappers with same local handle merge");
        FakePage p2 = new FakePage("page-2", 702);
        ArrayList<Object> cross = new ArrayList<Object>();
        for (int i = 0; i < 76; i++) cross.add(i == 70 ? p2 : p1);
        SelectionPages.Result crossRes = SelectionPages.normalize(cross, 76, pageIds);
        check(crossRes.distinctCount == 2 && "cross-page".equals(crossRes.error),
                "v118 pages: true cross-page selection preserved for rejection");
        check("page-object-mismatch".equals(SelectionPages.normalize(
                new ArrayList<Object>(Arrays.asList(p1, p1, p1)), 2, pageIds).error),
                "v118 pages: misaligned page/object count rejected");
        check("invalid-page-object".equals(SelectionPages.normalize(
                new ArrayList<Object>(Arrays.asList(p1, null)), 2, pageIds).error),
                "v118 pages: null page entry rejected");
        check("no-page".equals(SelectionPages.normalize(
                new ArrayList<Object>(), 1, pageIds).error),
                "v118 pages: missing page entries rejected");
        check(SelectionPages.normalize(
                new ArrayList<Object>(), 0, pageIds).error.isEmpty(),
                "v118 pages: empty selection defers to empty-selection policy");

        // Real device shape: callback returns fresh page wrappers with no usable
        // page identity, one entry per selected object. Pages must be merged by
        // verified page/object correspondence, never by count alone.
        final class LivePage {
            final String label;
            final List<Stroke> objects;
            LivePage(String label, List<Stroke> objects) {
                this.label = label;
                this.objects = objects;
            }
        }
        Stroke s1 = line("o1", 0, 0, 5, 5, 0xFF000000);
        Stroke s2 = line("o2", 10, 0, 15, 5, 0xFF000000);
        Stroke s3 = line("o3", 20, 0, 25, 5, 0xFF000000);
        List<Stroke> pageAObjects = Arrays.asList(s1, s2, s3);
        LivePage pageA = new LivePage("A", pageAObjects);
        LivePage pageB = new LivePage("B", Arrays.asList(
                line("b1", 100, 100, 105, 105, 0xFF000000)));
        SelectionPages.Identity anonymousPages = new SelectionPages.Identity() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey(null, 0);
            }
        };
        SelectionPages.PageObjects liveObjects = new SelectionPages.PageObjects() {
            @Override public List<?> objectsOf(Object page) {
                return ((LivePage) page).objects;
            }
        };
        SelectionPages.ObjectKeyOf strokeKeys = new SelectionPages.ObjectKeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey("uuid-" + ((Stroke) o).id, 0);
            }
        };
        ArrayList<Object> rawPages = new ArrayList<Object>();
        for (int i = 0; i < 76; i++) rawPages.add(pageA);
        List<Stroke> selectedObjects = Arrays.asList(s1, s2, s3);
        // Repeated identical wrapper: merged by identity, zero page reads.
        SelectionPages.Result contentRes = SelectionPages.normalize(
                rawPages, 76, anonymousPages, selectedObjects, liveObjects, strokeKeys);
        check(contentRes.distinctCount == 1 && !contentRes.verifiedByContent
                        && contentRes.error.isEmpty(),
                "v118 pages: repeated identical page wrapper merges by identity without reads");
        // Fresh identity-less wrappers for the same page need content fallback.
        ArrayList<Object> aliasOnlyPages = new ArrayList<Object>();
        for (int i = 0; i < 3; i++) aliasOnlyPages.add(new LivePage("A" + i, pageAObjects));
        SelectionPages.Result contentFallback = SelectionPages.normalize(
                aliasOnlyPages, 3, anonymousPages, selectedObjects, liveObjects, strokeKeys);
        check(contentFallback.distinctCount == 1 && contentFallback.verifiedByContent
                        && contentFallback.error.isEmpty(),
                "v118 pages: identity-less wrappers merged by verified live content");
        ArrayList<Object> mixedPages = new ArrayList<Object>();
        for (int i = 0; i < 76; i++) mixedPages.add(i % 2 == 0 ? pageA : pageB);
        SelectionPages.Result mixedRes = SelectionPages.normalize(
                mixedPages, 76, anonymousPages, selectedObjects, liveObjects, strokeKeys);
        check(mixedRes.distinctCount == 1 && mixedRes.verifiedByContent,
                "v118 pages: only the page holding every selected object survives");
        List<Stroke> foreignSelected = Arrays.asList(s1, pageB.objects.get(0));
        SelectionPages.Result trueCross = SelectionPages.normalize(
                mixedPages, 76, anonymousPages, foreignSelected, liveObjects, strokeKeys);
        check(trueCross.distinctCount == 2 && "cross-page".equals(trueCross.error),
                "v118 pages: selection spanning two pages stays rejected");
        ArrayList<Object> sameContentPages = new ArrayList<Object>();
        LivePage pageAAlias = new LivePage("A-alias", pageAObjects);
        for (int i = 0; i < 76; i++) sameContentPages.add(i % 2 == 0 ? pageA : pageAAlias);
        SelectionPages.Result aliasRes = SelectionPages.normalize(
                sameContentPages, 76, anonymousPages, selectedObjects, liveObjects, strokeKeys);
        check(aliasRes.distinctCount == 1 && aliasRes.verifiedByContent,
                "v118 pages: wrappers with identical content merge to one page");
        // Performance guard: callback identity summary never reads pages, and
        // content fallback reads each distinct wrapper at most once and is
        // bounded for too many unidentifiable wrappers.
        final int[] pageReads = new int[1];
        SelectionPages.PageObjects countingObjects = new SelectionPages.PageObjects() {
            @Override public List<?> objectsOf(Object page) {
                pageReads[0]++;
                return ((LivePage) page).objects;
            }
        };
        SelectionPages.normalize(rawPages, 76, anonymousPages);
        check(pageReads[0] == 0,
                "v118 pages: identity-only summary performs zero page reads");
        pageReads[0] = 0;
        SelectionPages.normalize(aliasOnlyPages, 3, anonymousPages, selectedObjects,
                countingObjects, strokeKeys);
        check(pageReads[0] == 3,
                "v118 pages: cached content fallback reads each distinct wrapper once");
        pageReads[0] = 0;
        ArrayList<Object> tooManyAnonymous = new ArrayList<Object>();
        for (int i = 0; i < SelectionPages.MAX_CONTENT_PAGES + 1; i++) {
            tooManyAnonymous.add(new LivePage("X" + i, pageAObjects));
        }
        SelectionPages.Result bounded = SelectionPages.normalize(tooManyAnonymous, 5,
                anonymousPages, selectedObjects, countingObjects, strokeKeys);
        check(pageReads[0] == 0 && "cross-page".equals(bounded.error),
                "v118 pages: too many unidentifiable wrappers fail closed without reads");
    }

    private static Geom.BoxOf<Stroke> strokeBoxOf() {
        return new Geom.BoxOf<Stroke>() {
            @Override public Geom.Box boxOf(Stroke s) {
                if (s == null || Geom.shapeOf(s.pts) == null) return null;
                try { return Geom.bbox(s.pts); } catch (IllegalArgumentException e) { return null; }
            }
        };
    }

    private static void testSelectionBatchV118() {
        final Stroke a1 = line("a1", 100, 100, 180, 100, 0xFF111111);
        final Stroke a2 = line("a2", 120, 110, 160, 160, 0xFF111111);
        final Stroke b1 = line("b1", 500, 300, 580, 300, 0xFF111111);
        final Stroke b2 = line("b2", 520, 310, 560, 360, 0xFF111111);
        final List<Stroke> selected = new ArrayList<Stroke>(Arrays.asList(a1, a2, b1, b2));
        final FakePage page = new FakePage(a1, a2, b1, b2);
        final ObserverLog obs = new ObserverLog();
        final int[] calls = new int[1];
        SelectionBatch.Planner<Stroke> planner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                calls[0]++;
                ArrayList<Stroke> adds = new ArrayList<Stroke>();
                for (Stroke s : line) {
                    adds.add(new Stroke("new-" + s.id, Arrays.asList(
                            new Geom.Point(s.pts.get(0).x, s.pts.get(0).y),
                            new Geom.Point(s.pts.get(1).x, s.pts.get(1).y)), s.color));
                }
                return SelectionBatch.Plan.success("line" + calls[0],
                        new ArrayList<Stroke>(line), adds);
            }
        };
        SelectionBatch.Result<Stroke> r = SelectionBatch.convert(selected, planner,
                strokeBoxOf(), page, obs);
        check(r.ok, "v118 batch: multi-line selection converted");
        checkEq(r.lines, 2, "v118 batch: two spatial lines planned");
        checkEq(r.removed, 4, "v118 batch: all selected strokes removed");
        checkEq(r.added, 4, "v118 batch: replacement strokes added");
        checkEq(calls[0], 2, "v118 batch: planner called once per line");
        check(obs.events.contains("before:4->4") && obs.events.contains("committed"),
                "v118 batch: single observer transaction for all lines");
        // All appends precede all removes: single append-first transaction.
        int firstRemove = -1, lastAppend = -1;
        for (int i = 0; i < page.ops.size(); i++) {
            if (page.ops.get(i).startsWith("append:")) lastAppend = i;
            if (page.ops.get(i).startsWith("remove:") && firstRemove < 0) firstRemove = i;
        }
        check(lastAppend >= 0 && firstRemove > lastAppend,
                "v118 batch: all appends happen before any remove");
        checkEq(page.objects.size(), 4, "v118 batch: page holds replacement strokes");
        boolean noOriginals = true;
        for (Stroke o : page.objects) if (o == a1 || o == a2 || o == b1 || o == b2) noOriginals = false;
        check(noOriginals, "v118 batch: originals all removed exactly once");

        // Undo restores all originals back in one transaction.
        final FakePage undoPage = page;
        ArrayList<Stroke> additions = new ArrayList<Stroke>(undoPage.objects);
        Replacement.Result<Stroke> undone = Replacement.replace(additions,
                new ArrayList<Stroke>(selected), undoPage, null);
        check(undone.ok && undoPage.sameElements(selected), "v118 batch: undo restores selection");

        // A failing line aborts the whole selection, page untouched.
        final FakePage page2 = new FakePage(a1, a2, b1, b2);
        final ObserverLog obs2 = new ObserverLog();
        SelectionBatch.Planner<Stroke> failPlanner = new SelectionBatch.Planner<Stroke>() {
            int n = 0;
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                if (n++ == 1) return SelectionBatch.Plan.failure("mixed-ambiguous");
                return SelectionBatch.Plan.success("ok", new ArrayList<Stroke>(line),
                        Arrays.asList(new Stroke("x" + n, Arrays.asList(
                                new Geom.Point(1, 1), new Geom.Point(2, 2)), 0)));
            }
        };
        SelectionBatch.Result<Stroke> r2 = SelectionBatch.convert(selected, failPlanner,
                strokeBoxOf(), page2, obs2);
        check(!r2.ok && r2.error.contains("mixed-ambiguous"),
                "v118 batch: failed line aborts whole selection");
        check(page2.ops.isEmpty() && page2.sameElements(selected),
                "v118 batch: aborted selection never touches page");

        // Partial coverage (planner leaves a stroke out) aborts.
        SelectionBatch.Planner<Stroke> partial = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                return SelectionBatch.Plan.success("ok",
                        new ArrayList<Stroke>(Arrays.asList(line.get(0))),
                        Arrays.asList(new Stroke("p", Arrays.asList(
                                new Geom.Point(1, 1), new Geom.Point(2, 2)), 0)));
            }
        };
        SelectionBatch.Result<Stroke> r3 = SelectionBatch.convert(selected, partial,
                strokeBoxOf(), new FakePage(a1, a2, b1, b2), new ObserverLog());
        check(!r3.ok, "v118 batch: partial line coverage rejected");

        // Duplicate selected object rejected.
        ArrayList<Stroke> dup = new ArrayList<Stroke>(selected);
        dup.add(a1);
        SelectionBatch.Result<Stroke> r4 = SelectionBatch.convert(dup, planner,
                strokeBoxOf(), new FakePage(a1, a2, b1, b2), null);
        check(!r4.ok && r4.error.contains("duplicate"), "v118 batch: duplicate selection rejected");

        // Unusable bbox drops a stroke from grouping -> coverage mismatch.
        SelectionBatch.Result<Stroke> r5 = SelectionBatch.convert(selected, planner,
                new Geom.BoxOf<Stroke>() {
                    @Override public Geom.Box boxOf(Stroke s) { return s == b2 ? null : strokeBoxOf().boxOf(s); }
                }, new FakePage(a1, a2, b1, b2), null);
        check(!r5.ok && r5.error.contains("lost"), "v118 batch: lost stroke rejected");

        // Append failure rolls back all already appended replacements.
        final FakePage failPage = new FakePage(a1, a2, b1, b2);
        failPage.failAppendCall = 1;
        final ObserverLog obs3 = new ObserverLog();
        SelectionBatch.Result<Stroke> r6 = SelectionBatch.convert(selected, planner,
                strokeBoxOf(), failPage, obs3);
        check(!r6.ok && !r6.rollbackIncomplete, "v118 batch: append failure reported");
        check(failPage.sameElements(selected), "v118 batch: append failure rolls back additions");
        check(obs3.events.toString().contains("rolledBack"), "v118 batch: rollback notified");
    }

    /** Real-device shape: superscript, subscript and a fraction bar. */
    private static List<Stroke> limitStrokes() {
        return Arrays.asList(
                line("lim1", 100, 100, 160, 100, 0xFF111111),
                line("lim2", 120, 100, 120, 150, 0xFF111111),
                line("lim3", 100, 150, 160, 150, 0xFF111111),
                line("base", 170, 110, 230, 150, 0xFF111111),
                line("sub", 176, 165, 206, 185, 0xFF111111),
                line("sup", 210, 85, 240, 100, 0xFF111111));
    }

    private static void testSelectionMathV118() {
        List<List<Geom.Point>> stacked = new ArrayList<List<Geom.Point>>();
        for (Stroke s : limitStrokes()) stacked.add(s.pts);
        boolean[] mask = SelectionMath.mathMask(stacked);
        checkEq(mask.length, stacked.size(), "v118 math: mask covers every stroke");
        check(SelectionMath.hasAny(mask), "v118 math: superscript/subscript detected");
        check(mask[4], "v118 math: subscript stroke protected");
        check(mask[5], "v118 math: superscript stroke protected");
        check(SelectionMath.hasTwoDimensionalStructure(stacked),
                "v118 math: two-dimensional structure reported");
        check(SelectionMath.isCredibleMath("\\lim_{x \\to 0} \\frac{1}{x}"),
                "v118 math: latex with commands is credible");
        check(SelectionMath.isCredibleMath("x+1=2"), "v118 math: operator stream is credible");
        check(!SelectionMath.isCredibleMath("2、内去,外点.."),
                "v118 math: numbering/punctuation is not math evidence");
        check(!SelectionMath.isCredibleMath("加强加的和"), "v118 math: CJK text is not math evidence");
        check(SelectionMath.hasLatexCommand("\\frac{1}{2}"), "v118 math: frac command found");
        check(!SelectionMath.hasLatexCommand("\\fraction"), "v118 math: command prefix not matched");

        // A plain numbered title must not look like 2D math.
        List<List<Geom.Point>> title = new ArrayList<List<Geom.Point>>();
        title.add(line("n1", 100, 100, 130, 100, 0xFF000000).pts);
        title.add(line("n2", 100, 100, 100, 160, 0xFF000000).pts);
        title.add(line("n3", 150, 110, 200, 110, 0xFF000000).pts);
        title.add(line("n4", 150, 140, 200, 140, 0xFF000000).pts);
        boolean[] titleMask = SelectionMath.mathMask(title);
        check(!SelectionMath.hasAny(SelectionMath.strongMask(title)),
                "v118 math: numbered title has no strong math structure");
        check(titleMask.length == title.size(), "v118 math: title mask bounded");
        check(SelectionMath.strongMask(stacked)[4], "v118 math: strong mask keeps stacked glyph");
        check(SelectionMath.protectedMask(stacked)[0],
                "v118 math: cluster expansion protects the lim glyph too");
        List<List<Geom.Point>> stackedPlusFar = new ArrayList<List<Geom.Point>>(stacked);
        stackedPlusFar.add(line("far", 700, 100, 760, 100, 0xFF111111).pts);
        check(!SelectionMath.protectedMask(stackedPlusFar)[stackedPlusFar.size() - 1],
                "v118 math: far text is not pulled into the math cluster");
    }

    private static void testSelectionMathConversionV118() {
        // 1. Whole group has credible math evidence: one HME conversion for all
        // strokes, preserving fractions/superscripts instead of HWR CJK.
        List<Stroke> mathStrokes = limitStrokes();
        Fixture whole = new Fixture(mathStrokes, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5);
        // Pure math reads as non-CJK on device; a CJK reading now means text.
        whole.recText = "lim x";
        whole.recStart = new int[]{0, 4};
        whole.recEnd = new int[]{3, 5};
        whole.formulaEnabled = true;
        whole.latex = "\\lim_{x \\to 0} \\frac{1}{x}";
        whole.formulaOverride = Arrays.asList(
                line("f1", 100, 100, 160, 100, 0xFF111111),
                line("f2", 120, 100, 120, 150, 0xFF111111),
                line("f3", 100, 150, 160, 150, 0xFF111111));
        Converter.SelectionOutcome<Stroke> wholeOut = whole.runSelection();
        check(wholeOut.outcome.converted && "formula".equals(wholeOut.mode),
                "v118 selection: whole-group math uses the formula path first");
        checkEq(wholeOut.outcome.removed, mathStrokes.size(),
                "v118 selection: whole math group replaced in one transaction");
        boolean latexOnWhole = false;
        for (String c : whole.calls) {
            if (c.equals("latex:" + mathStrokes.size())) latexOnWhole = true;
        }
        check(latexOnWhole, "v118 selection: HME sees the whole group, not sub-blocks");
        check(wholeOut.kept.isEmpty(), "v118 selection: formula path keeps nothing back");

        // 1b. Genuine CJK + formula mixed selection: HWR has real CJK and the
        // math cluster is not dominant, so whole-group formula must not wipe
        // the Chinese; CJK text converts around protected math ink.
        List<Stroke> mixedLine = new ArrayList<Stroke>();
        mixedLine.addAll(limitStrokes());
        mixedLine.add(line("cjk1", 300, 100, 350, 100, 0xFF111111));
        mixedLine.add(line("cjk2", 300, 100, 300, 160, 0xFF111111));
        mixedLine.add(line("cjk3", 300, 160, 350, 160, 0xFF111111));
        Fixture mixedSel = new Fixture(mixedLine);
        mixedSel.recText = "八八八八八八八八八";
        mixedSel.recStart = new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8};
        mixedSel.recEnd = new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8};
        mixedSel.formulaEnabled = true;
        mixedSel.latex = "\\frac{1}{2}";
        Converter.SelectionOutcome<Stroke> mixedOut = mixedSel.runSelection();
        check("protected-text".equals(mixedOut.mode) && mixedOut.outcome.converted,
                "v118 selection: real CJK+formula mixed uses protected text plan");
        boolean mixedLatexCalled = false;
        for (String c : mixedSel.calls) {
            if (c.startsWith("latex:")) mixedLatexCalled = true;
        }
        check(!mixedLatexCalled,
                "v118 selection: mixed CJK line is not flattened into whole-group formula");

        // 2. Math block whose HME result is not credible: protect the stacked
        // math strokes and never write back the wrong HWR CJK reading.
        List<Stroke> mixedStrokes = new ArrayList<Stroke>();
        mixedStrokes.addAll(limitStrokes());
        mixedStrokes.add(line("txt1", 300, 100, 340, 100, 0xFF111111));
        mixedStrokes.add(line("txt2", 300, 100, 300, 150, 0xFF111111));
        mixedStrokes.add(line("txt3", 300, 150, 340, 150, 0xFF111111));
        Fixture protect = new Fixture(mixedStrokes, 0, 0, 1, 1, 2, 2, 3, 3,
                4, 4, 5, 5, 6, 6, 7, 7, 8, 8);
        protect.recText = "加强加的和八工工工";
        protect.recStart = new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8};
        protect.recEnd = new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8};
        protect.formulaEnabled = true;
        protect.latex = "";
        Converter.SelectionOutcome<Stroke> protectOut = protect.runSelection();
        check("protected-text".equals(protectOut.mode),
                "v118 selection: unproven math block uses protected text plan");
        check(protectOut.kept.size() >= 2,
                "v118 selection: stacked math strokes are protected");
        for (Stroke s : protectOut.kept) {
            boolean removed = false;
            for (String op : protect.page.ops) {
                if (op.equals("remove:" + s.id)) removed = true;
            }
            check(!removed, "v118 selection: protected math stroke never removed");
        }
        check(protect.page.sameElements(protectOut.kept) == false,
                "v118 selection: page still holds protected math plus new glyphs");
        for (String id : new String[]{"lim1", "lim2", "lim3", "base", "sub", "sup"}) {
            boolean stillPresent = false;
            for (Stroke o : protect.page.objects) {
                if (id.equals(o.id)) stillPresent = true;
            }
            check(stillPresent, "v118 selection: math ink still present: " + id);
        }
        boolean removedText = false;
        for (String op : protect.page.ops) {
            if (op.equals("remove:txt1")) removedText = true;
        }
        check(removedText, "v118 selection: text strokes are the ones replaced");
        check(protectOut.outcome.converted, "v118 selection: real CJK text still converts");

        // 3. Whole selection is math with no credible result: keep all ink and
        // report success without touching the page.
        Fixture keepAll = new Fixture(limitStrokes(), 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5);
        keepAll.recText = "加强加的和";
        keepAll.recStart = new int[]{0, 1, 2, 3, 4, 5};
        keepAll.recEnd = new int[]{0, 1, 2, 3, 4, 5};
        keepAll.formulaEnabled = true;
        keepAll.latex = "";
        Converter.SelectionOutcome<Stroke> keepOut = keepAll.runSelection();
        check(!keepOut.outcome.converted, "v118 selection: math-only block is not text-converted");
        check(keepAll.page.ops.isEmpty() && keepAll.page.objects.size() == 6,
                "v118 selection: math-only block keeps every original stroke");

        // 4. Numbered title with punctuation: ordinary text plan, no formula
        // ambiguity, CJK still converts and numbering/punctuation stay.
        List<Stroke> title = Arrays.asList(
                line("t0", 100, 100, 130, 100, 0xFF222222),
                line("t1", 150, 100, 200, 100, 0xFF222222),
                line("t2", 150, 100, 150, 160, 0xFF222222),
                line("t3", 150, 160, 200, 160, 0xFF222222),
                line("t4", 210, 120, 220, 140, 0xFF222222));
        Fixture titleFixture = new Fixture(title);
        titleFixture.recText = "2、八.";
        titleFixture.recStart = new int[]{0, 4, 1, 4};
        titleFixture.recEnd = new int[]{0, 4, 3, 4};
        titleFixture.formulaEnabled = true;
        titleFixture.latex = "2,";
        Converter.SelectionOutcome<Stroke> titleOut = titleFixture.runSelection();
        check(titleOut.outcome.converted && "text".equals(titleOut.mode),
                "v118 selection: numbered title converts as ordinary text");
        boolean titleLatexCalled = false;
        for (String c : titleFixture.calls) {
            if (c.startsWith("latex:")) titleLatexCalled = true;
        }
        check(!titleLatexCalled,
                "v118 selection: no HME attempt for numbering/punctuation");
        for (Stroke o : titleFixture.page.objects) {
            check(!o.id.startsWith("formula"), "v118 selection: title has no formula object");
        }
        boolean digitKept = false;
        for (Stroke o : titleFixture.page.objects) {
            if ("t0".equals(o.id)) digitKept = true;
        }
        check(digitKept, "v118 selection: numbering stroke stays as ink");
    }

    private static void testSelectionBatchGroupAndMixedPlannerV118() {
        // MixedFormulaPlanner with formulaSegmentsAllowed=false: numbered title
        // digits/punctuation are ordinary text, CJK runs still convertible.
        String titleText = "2、内去,外点..";
        int[] st = new int[]{0, -1, 1, 2, -1, 3, 4, -1, -1};
        int[] en = new int[]{0, -1, 1, 2, -1, 3, 4, -1, -1};
        final HashSet<Character> glyphs = new HashSet<Character>();
        for (char ch : "内去外点".toCharArray()) glyphs.add(ch);
        MixedFormulaPlanner.GlyphLookup lookup = new MixedFormulaPlanner.GlyphLookup() {
            @Override public boolean hasGlyph(char ch) { return glyphs.contains(ch); }
        };
        List<MixedFormulaPlanner.Segment> segments = MixedFormulaPlanner.plan(
                titleText, st, en, 5, lookup, null, false);
        check(segments != null, "v118 title: text plan is not ambiguous");
        boolean anyFormula = false;
        int cjkChars = 0;
        if (segments != null) {
            for (MixedFormulaPlanner.Segment seg : segments) {
                if (seg.kind == MixedFormulaPlanner.Kind.FORMULA) anyFormula = true;
                else cjkChars += seg.text.length();
            }
        }
        check(!anyFormula, "v118 title: no formula segment for numbering/punctuation");
        check(cjkChars >= 4, "v118 title: CJK run remains convertible");

        // Whole-group plan: one 2D math group across two rows = one transaction.
        final Stroke m1 = line("m1", 100, 100, 160, 100, 0xFF111111);
        final Stroke m2 = line("m2", 120, 100, 120, 150, 0xFF111111);
        final Stroke m3 = line("m3", 100, 150, 160, 150, 0xFF111111);
        final Stroke m4 = line("m4", 176, 165, 206, 185, 0xFF111111);
        final FakePage page = new FakePage(m1, m2, m3, m4);
        final int[] calls = new int[1];
        SelectionBatch.Planner<Stroke> planner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                return SelectionBatch.Plan.failure("should not split");
            }
            @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all) {
                calls[0]++;
                ArrayList<Stroke> adds = new ArrayList<Stroke>();
                adds.add(line("f1", 100, 100, 160, 100, 0xFF111111));
                adds.add(line("f2", 100, 150, 160, 150, 0xFF111111));
                return SelectionBatch.Plan.success("\\frac{1}{2}",
                        new ArrayList<Stroke>(all), adds);
            }
        };
        SelectionBatch.Plan<Stroke> unused = null;
        SelectionBatch.Result<Stroke> gr = SelectionBatch.convert(
                Arrays.asList(m1, m2, m3, m4), planner, strokeBoxOf(), page, new ObserverLog());
        check(gr.ok && gr.lines == 1 && calls[0] == 1,
                "v118 group: whole selection planned as one group");
        checkEq(gr.removed, 4, "v118 group: all selected math strokes replaced");
        checkEq(gr.added, 2, "v118 group: formula strokes added");

        // Group plan returning null falls back to line plans.
        final FakePage page2 = new FakePage(m1, m2, m3, m4);
        SelectionBatch.Planner<Stroke> fallback = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                return SelectionBatch.Plan.failure("line-called");
            }
        };
        SelectionBatch.Result<Stroke> fr = SelectionBatch.convert(
                Arrays.asList(m1, m2, m3, m4), fallback, strokeBoxOf(), page2, new ObserverLog());
        check(!fr.ok && fr.error.contains("line-0-not-convertible"),
                "v118 group: null group plan falls back to line plans");

        // Kept math plan: protected strokes stay, only text originals removed.
        final Stroke k1 = line("k1", 100, 100, 160, 100, 0xFF111111);
        final Stroke k2 = line("k2", 120, 100, 120, 140, 0xFF111111);
        final Stroke k3 = line("k3", 140, 110, 190, 110, 0xFF111111);
        final FakePage page3 = new FakePage(k1, k2, k3);
        SelectionBatch.Planner<Stroke> keptPlanner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                if (!line.contains(k3)) {
                    return SelectionBatch.Plan.success("", null, null, line);
                }
                ArrayList<Stroke> kept = new ArrayList<Stroke>();
                for (Stroke s : line) if (s != k3) kept.add(s);
                return SelectionBatch.Plan.success("text",
                        Arrays.asList(k3), Arrays.asList(
                                line("t1", 300, 100, 350, 100, 0xFF111111)), kept);
            }
        };
        SelectionBatch.Result<Stroke> kr = SelectionBatch.convert(
                Arrays.asList(k1, k2, k3), keptPlanner, strokeBoxOf(), page3,
                new ObserverLog());
        check(kr.ok && kr.removed == 1 && kr.added == 1 && kr.kept == 2,
                "v118 kept: protected math kept while text converted");
        check(page3.objects.size() == 3 && page3.objects.contains(k1)
                        && page3.objects.contains(k2),
                "v118 kept: page keeps math originals and new text glyph");
    }

    /** A wide numbered CJK heading: many strokes over several vertical bands. */
    private static List<Stroke> headingStrokes(int chars) {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        int idx = 0;
        float x = 100f;
        for (int c = 0; c < chars; c++) {
            // Three horizontal-ish strokes plus one vertical: a plausible glyph
            // skeleton whose vertical stroke overlaps the rows above/below.
            out.add(line("h" + (idx++), x, 100, x + 60, 100, 0xFF333333));
            out.add(line("h" + (idx++), x, 130, x + 60, 130, 0xFF333333));
            out.add(line("h" + (idx++), x + 20, 100, x + 20, 170, 0xFF333333));
            x += 90f;
        }
        return out;
    }

    private static void testSelectionHeadingAndBoundsV118() {
        // Real device shape 1: plain numbered heading (34 strokes) must not be
        // vetoed by geometry; it converts through the ordinary text plan.
        List<Stroke> heading = headingStrokes(8);
        heading.add(line("num", 40, 100, 70, 100, 0xFF333333));
        heading.add(line("dot", 74, 130, 78, 134, 0xFF333333));
        int n = heading.size();
        Fixture plain = new Fixture(heading);
        StringBuilder text = new StringBuilder();
        plain.recStart = new int[n];
        plain.recEnd = new int[n];
        int glyphStrokes = n - 2; // trailing two strokes are "9" and "."
        // Each CJK glyph is three strokes (two rows + vertical), matching the
        // heading fixture, so every character box is glyph-sized.
        int chars = glyphStrokes / 3 + 2;
        plain.recStart = new int[chars];
        plain.recEnd = new int[chars];
        int at = 0;
        for (int c = 0; c < glyphStrokes / 3; c++) {
            plain.recStart[at] = c * 3;
            plain.recEnd[at] = c * 3 + 2;
            text.append('工');
            at++;
        }
        plain.recStart[at] = n - 2;
        plain.recEnd[at] = n - 2;
        text.append('9');
        at++;
        plain.recStart[at] = n - 1;
        plain.recEnd[at] = n - 1;
        text.append('.');
        plain.recText = text.toString();
        plain.formulaEnabled = true;
        plain.latex = "9";
        Converter.SelectionOutcome<Stroke> plainOut = plain.runSelection();
        boolean latexCalled = false;
        for (String c : plain.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(!latexCalled,
                "v118 heading: plain numbered CJK heading never calls HME");
        check(plainOut.outcome.converted && "text".equals(plainOut.mode),
                "v118 heading: plain heading converts as ordinary text");
        check(plainOut.kept.size() == 2
                        && plainOut.kept.contains(heading.get(n - 2))
                        && plainOut.kept.contains(heading.get(n - 1)),
                "v118 heading: numbering and dot strokes are kept as non-CJK ink");

        // Real device shape 2: a 134-stroke two-line mixed selection must never
        // be sent to HME as one group (17.5s on device) and must still convert
        // its CJK text in one transaction.
        ArrayList<Stroke> big = new ArrayList<Stroke>();
        big.addAll(headingStrokes(11));
        ArrayList<Stroke> second = new ArrayList<Stroke>();
        for (Stroke s : headingStrokes(11)) {
            second.add(line(s.id + "b", s.pts.get(0).x, s.pts.get(0).y + 140,
                    s.pts.get(1).x, s.pts.get(1).y + 140, s.color));
        }
        big.addAll(second);
        big.add(line("big1", 1200, 100, 1240, 100, 0xFF333333));
        big.add(line("big2", 1200, 100, 1200, 240, 0xFF333333));
        check(big.size() > SelectionMath.MAX_WHOLE_STROKES,
                "v118 bounds: large selection fixture exceeds the HME cap");
        check(!SelectionMath.wholeGroupEligible(pointsOf(big)),
                "v118 bounds: over-limit selection is not whole-group eligible");
        Fixture bigFixture = new Fixture(big);
        StringBuilder bigText = new StringBuilder();
        bigFixture.recStart = new int[big.size()];
        bigFixture.recEnd = new int[big.size()];
        for (int i = 0; i < big.size(); i++) {
            bigFixture.recStart[i] = i;
            bigFixture.recEnd[i] = i;
            bigText.append('工');
        }
        bigFixture.recText = bigText.toString();
        bigFixture.formulaEnabled = true;
        bigFixture.latex = "\\frac{1}{2}";
        long startNs = System.nanoTime();
        Converter.SelectionOutcome<Stroke> bigOut = bigFixture.runSelection();
        long elapsedMs = (System.nanoTime() - startNs) / 1000000L;
        boolean bigLatexCalled = false;
        for (String c : bigFixture.calls) if (c.startsWith("latex:")) bigLatexCalled = true;
        check(!bigLatexCalled,
                "v118 bounds: no whole-group HME for a multi-line 100+ stroke area");
        check(elapsedMs < 5000L,
                "v118 bounds: large selection planning stays fast (ms=" + elapsedMs + ")");
        check(bigOut.outcome.converted,
                "v118 bounds: large mixed area still converts CJK text");

        // Real device shape 3: one unmapped stroke in a long selection must not
        // fail the whole area, and the unmapped stroke is never removed.
        List<Stroke> longSel = headingStrokes(4);
        longSel.add(line("gap", 900, 100, 940, 100, 0xFF333333));
        int m = longSel.size();
        Fixture unmapped = new Fixture(longSel);
        // HWR maps every stroke except one in the middle (a real missed stroke):
        // the map arrays only describe accepted characters.
        StringBuilder unmappedText = new StringBuilder();
        ArrayList<Integer> mappedIdx = new ArrayList<Integer>();
        int unmappedIndex = m - 1; // the trailing "gap" stroke is the missed one
        for (int i = 0; i < m; i++) {
            if (i == unmappedIndex) continue;
            mappedIdx.add(i);
            unmappedText.append('工');
        }
        unmapped.recStart = new int[mappedIdx.size()];
        unmapped.recEnd = new int[mappedIdx.size()];
        for (int i = 0; i < mappedIdx.size(); i++) {
            unmapped.recStart[i] = mappedIdx.get(i);
            unmapped.recEnd[i] = mappedIdx.get(i);
        }
        unmapped.recText = unmappedText.toString();
        Converter.SelectionOutcome<Stroke> unmappedOut = unmapped.runSelection();
        check(unmappedOut.outcome.converted,
                "v118 unmapped: one unmapped stroke does not fail the selection");
        boolean gapRemoved = false;
        for (String op : unmapped.page.ops) {
            if (op.equals("remove:gap")) gapRemoved = true;
        }
        check(!gapRemoved, "v118 unmapped: unmapped stroke is never removed");
        for (Stroke s : unmappedOut.kept) {
            check(s != null, "v118 unmapped: kept list holds real strokes");
        }

        // Real device shape 4: strong math anchor with a wrong CJK reading keeps
        // the whole group instead of converting sub-blocks.
        // A math group whose reading is CJK garbage must not be written as
        // Chinese: the cluster stays as ink (device: "lim" mis-read as CJK).
        List<Stroke> anchorStrokes = limitStrokes();
        Fixture anchor = new Fixture(anchorStrokes);
        anchor.recText = "加强加的和";
        anchor.recStart = new int[]{0, 1, 2, 3, 4, 5};
        anchor.recEnd = new int[]{0, 1, 2, 3, 4, 5};
        anchor.formulaEnabled = true;
        anchor.latex = "";
        Converter.SelectionOutcome<Stroke> anchorOut = anchor.runSelection();
        boolean clusterRemoved = false;
        for (String op : anchor.page.ops) {
            if (op.startsWith("remove:")) clusterRemoved = true;
        }
        check(!clusterRemoved,
                "v118 anchor: math cluster ink is never rewritten as CJK");
        for (Stroke s : anchorStrokes) {
            boolean present = false;
            for (Stroke o : anchor.page.objects) if (o == s) present = true;
            check(present, "v118 anchor: math stroke kept in place");
        }
    }

    /** Synthetic nested limit: two stacked bands sharing a column (2D math). */
    private static List<Stroke> nestedLimitStrokes() {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        // top band: limit glyph strokes
        out.add(line("n1", 100, 100, 160, 100, 0xFF111111));
        out.add(line("n2", 120, 100, 120, 140, 0xFF111111));
        out.add(line("n3", 100, 140, 160, 140, 0xFF111111));
        // lower band: subscript/body overlapping the same column
        out.add(line("n4", 120, 158, 150, 158, 0xFF111111));
        out.add(line("n5", 130, 158, 130, 182, 0xFF111111));
        out.add(line("n6", 150, 170, 220, 170, 0xFF111111));
        return out;
    }

    /** A limit glyph with its subscript: a bound super/subscript pair. */
    private static void addLimit(ArrayList<Stroke> out, String prefix, float x, float y) {
        out.add(line(prefix + "a", x, y, x + 60, y, 0xFF111111));
        out.add(line(prefix + "b", x + 20, y, x + 20, y + 40, 0xFF111111));
        out.add(line(prefix + "c", x, y + 40, x + 60, y + 40, 0xFF111111));
        out.add(line(prefix + "sub", x + 30, y + 52, x + 55, y + 52, 0xFF111111));
    }

    /**
     * Real-device shapes rebuilt from geometry only (no original ink):
     * 29 strokes = nested limits over two rows with 8 bound strokes;
     * 34 strokes adds one neighbouring CJK connector glyph;
     * 89 strokes spreads over four rows with many bound strokes.
     */
    private static List<Stroke> nestedLimitSelection(int rows) {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        float y = 100f;
        for (int r = 0; r < rows; r++) {
            addLimit(out, "L" + r, 100f + r * 40f, y);
            // body terms: arrows/letters drawn as short strokes
            for (int k = 0; k < 3; k++) {
                out.add(line("B" + r + "_" + k, 200f + k * 30f, y + 10f,
                        230f + k * 30f, y + 30f, 0xFF111111));
            }
            y += 90f;
        }
        return out;
    }

    private static void testSelectionMathContextV118() {
        // 29-stroke nested limits: bound evidence must make the group strong even
        // though the expression is wider than the compact cluster limit.
        List<Stroke> nested = nestedLimitSelection(2);
        List<List<Geom.Point>> nestedPts = pointsOf(nested);
        SelectionMath.Structure nestedSt = SelectionMath.analyze(nestedPts);
        check(nestedSt.boundCount >= 4,
                "v118 math-context: nested limits carry bound evidence");
        check(nestedSt.strong,
                "v118 math-context: bound evidence is not vetoed by cluster width");
        check(SelectionMath.hasMathContext(nestedPts),
                "v118 math-context: nested limits report math context");

        // 34 strokes: same expression plus one adjacent CJK connector.
        ArrayList<Stroke> withCjk = new ArrayList<Stroke>(nested);
        withCjk.add(line("cjk1", 600, 100, 640, 100, 0xFF111111));
        withCjk.add(line("cjk2", 600, 100, 600, 150, 0xFF111111));
        withCjk.add(line("cjk3", 600, 150, 640, 150, 0xFF111111));
        withCjk.add(line("cjk4", 600, 125, 640, 125, 0xFF111111));
        withCjk.add(line("cjk5", 620, 100, 620, 150, 0xFF111111));
        check(SelectionMath.hasMathContext(pointsOf(withCjk)),
                "v118 math-context: formula plus connector still reports math");

        // 21-stroke single limit lim_{p->p0} f(p)=A (real device: 4+17 split
        // wrote the subscript into the baseline). Two rows, bound=6.
        ArrayList<Stroke> single = new ArrayList<Stroke>();
        addLimit(single, "S", 100f, 100f);
        for (int k = 0; k < 3; k++) {
            single.add(line("SB" + k, 220f + k * 30f, 100f + k * 10f,
                    250f + k * 30f, 130f + k * 10f, 0xFF111111));
        }
        single.add(line("eq", 330, 130, 360, 130, 0xFF111111));
        single.add(line("eq2", 330, 140, 360, 140, 0xFF111111));
        single.add(line("ans", 380, 100, 420, 100, 0xFF111111));
        single.add(line("ans2", 380, 100, 380, 150, 0xFF111111));
        List<List<Geom.Point>> singlePts = pointsOf(single);
        SelectionMath.Structure singleSt = SelectionMath.analyze(singlePts);
        check(singleSt.boundCount >= 2 && singleSt.strong,
                "v118 math-context: single limit is strong despite width");
        check(SelectionMath.spatialRows(singlePts) <= 2,
                "v118 math-context: single limit spans at most two rows");
        Fixture singleGroup = new Fixture(single);
        singleGroup.recText = "lim p";
        singleGroup.recStart = new int[]{0, 4};
        singleGroup.recEnd = new int[]{3, 7};
        singleGroup.formulaEnabled = true;
        singleGroup.latex = "\\lim_{p \\to p_0} f(p)=A";
        singleGroup.formulaOverride = Arrays.asList(
                line("sg1", 100, 100, 160, 100, 0xFF111111),
                line("sg2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> singleOut = singleGroup.runSelectionGroup();
        check(singleOut != null && "formula".equals(singleOut.mode)
                        && singleOut.outcome.converted,
                "v118 math-context: single limit converts as one whole group");
        checkEq(singleOut.outcome.removed, single.size(),
                "v118 math-context: every stroke of the trusted expression replaced once");

        // 89-stroke, four-row block: math context but over whole-group bounds.
        List<Stroke> big = nestedLimitSelection(4);
        check(big.size() >= 24, "v118 math-context: multi-row fixture built");
        check(!SelectionMath.wholeGroupEligible(pointsOf(big)),
                "v118 math-context: four-row block is not whole-group HME eligible");

        // Per-line planning must not emit independent formulas for a math group.
        Fixture line = new Fixture(nested);
        line.recText = "工工";
        line.recStart = new int[]{0, 4};
        line.recEnd = new int[]{3, 7};
        line.formulaEnabled = true;
        line.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> lineOut = line.runSelection(false);
        boolean latexCalled = false;
        for (String c : line.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(!latexCalled,
                "v118 math-context: line plan never calls HME when group is math");

        // Group planning keeps the whole selection when a 4-row block is over
        // bounds, so no fragment formula is committed.
        Fixture bigGroup = new Fixture(big);
        bigGroup.recText = "工工工工";
        bigGroup.recStart = new int[]{0, 4, 8, 12};
        bigGroup.recEnd = new int[]{3, 7, 11, 15};
        bigGroup.formulaEnabled = true;
        bigGroup.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> bigOut = bigGroup.runSelectionGroup();
        check(bigOut != null && "math-keep".equals(bigOut.mode),
                "v118 math-context: over-bounds math block keeps the whole group");
        check(bigGroup.page.ops.isEmpty(),
                "v118 math-context: no fragment formula written for over-bounds block");
        checkEq(bigOut.kept.size(), big.size(),
                "v118 math-context: every stroke of the block is kept");

        // Strong group with credible HME still converts as one whole group and
        // keeps subscripts inside the same transaction.
        Fixture whole = new Fixture(nested);
        whole.recText = "lim x";
        whole.recStart = new int[]{0, 4};
        whole.recEnd = new int[]{3, 7};
        whole.formulaEnabled = true;
        whole.latex = "\\lim_{x}";
        whole.formulaOverride = Arrays.asList(
                line("w1", 100, 100, 160, 100, 0xFF111111),
                line("w2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> wholeOut = whole.runSelectionGroup();
        check(wholeOut != null && "formula".equals(wholeOut.mode)
                        && wholeOut.outcome.converted,
                "v118 math-context: credible whole-group HME converts once");
        checkEq(wholeOut.outcome.removed, nested.size(),
                "v118 math-context: whole group incl. subscripts replaced in one tx");
    }

    private static void testTextRunGuardV118() {
        // Three glyphs; the middle one is recognized as two characters (a real
        // device mis-split "性" into "小生"). Those two narrow boxes must be
        // rejected while the outer, glyph-sized characters still convert.
        List<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>();
        pts.add(line("a1", 100, 100, 160, 100, 0xFF111111).pts);
        pts.add(line("a2", 100, 130, 160, 130, 0xFF111111).pts);
        pts.add(line("a3", 130, 100, 130, 170, 0xFF111111).pts);
        pts.add(line("b1", 220, 100, 240, 100, 0xFF111111).pts);
        pts.add(line("b2", 220, 100, 220, 170, 0xFF111111).pts);
        pts.add(line("b3", 250, 100, 260, 100, 0xFF111111).pts);
        pts.add(line("b4", 260, 100, 260, 170, 0xFF111111).pts);
        pts.add(line("c1", 320, 100, 380, 100, 0xFF111111).pts);
        pts.add(line("c2", 320, 130, 380, 130, 0xFF111111).pts);
        pts.add(line("c3", 350, 100, 350, 170, 0xFF111111).pts);
        int[] start = new int[]{0, 3, 5, 7};
        int[] end = new int[]{2, 4, 6, 9};
        boolean[] ok = TextRunGuard.acceptable(pts, start, end, 0, 3);
        check(ok[0] && ok[3],
                "v118 guard: glyph-sized outer characters are accepted");
        check(!ok[1] && !ok[2],
                "v118 guard: two split half-width glyphs are rejected");
    }

    private static void testTextRunGuardBoundsAndTwoPass() {
        List<List<Geom.Point>> basic = new ArrayList<List<Geom.Point>>();
        basic.add(Arrays.asList(new Geom.Point(100, 100), new Geom.Point(160, 160)));
        basic.add(Arrays.asList(new Geom.Point(200, 100), new Geom.Point(260, 160)));
        int[] basicStart = new int[]{0, 1};
        int[] basicEnd = new int[]{0, 1};

        // 1. Inverted, int-overflow, and > MAX_CHARS ranges return empty array without throwing.
        checkEq(TextRunGuard.acceptable(basic, basicStart, basicEnd, 2, 0).length, 0,
                "guard bounds: inverted range returns empty array");
        checkEq(TextRunGuard.acceptable(basic, basicStart, basicEnd,
                Integer.MIN_VALUE, Integer.MAX_VALUE).length, 0,
                "guard bounds: MIN_VALUE..MAX_VALUE overflow returns empty array");
        checkEq(TextRunGuard.acceptable(basic, basicStart, basicEnd,
                0, Integer.MAX_VALUE).length, 0,
                "guard bounds: 0..MAX_VALUE overflow returns empty array");
        checkEq(TextRunGuard.acceptable(basic, basicStart, basicEnd,
                Integer.MAX_VALUE, Integer.MIN_VALUE).length, 0,
                "guard bounds: MAX_VALUE..MIN_VALUE inverted overflow returns empty array");
        checkEq(TextRunGuard.acceptable(basic, basicStart, basicEnd,
                0, TextRunGuard.MAX_CHARS).length, 0,
                "guard bounds: span MAX_CHARS + 1 returns empty array");

        // 2. Null inputs and out-of-bounds charStart/charEnd return all-false array of length span.
        boolean[] nullPts = TextRunGuard.acceptable(null, basicStart, basicEnd, 0, 1);
        checkEq(nullPts.length, 2, "guard bounds: null points keeps span length");
        check(!nullPts[0] && !nullPts[1], "guard bounds: null points rejects all");

        boolean[] nullStart = TextRunGuard.acceptable(basic, null, basicEnd, 0, 1);
        checkEq(nullStart.length, 2, "guard bounds: null start keeps span length");
        check(!nullStart[0] && !nullStart[1], "guard bounds: null start rejects all");

        boolean[] nullEnd = TextRunGuard.acceptable(basic, basicStart, null, 0, 1);
        checkEq(nullEnd.length, 2, "guard bounds: null end keeps span length");
        check(!nullEnd[0] && !nullEnd[1], "guard bounds: null end rejects all");

        boolean[] negStart = TextRunGuard.acceptable(basic, basicStart, basicEnd, -1, 0);
        checkEq(negStart.length, 2, "guard bounds: negative charStart keeps span length");
        check(!negStart[0] && !negStart[1], "guard bounds: negative charStart rejects all");

        boolean[] negRange = TextRunGuard.acceptable(basic, basicStart, basicEnd, -2, -1);
        checkEq(negRange.length, 2, "guard bounds: negative charStart/charEnd keeps span length");
        check(!negRange[0] && !negRange[1], "guard bounds: negative range rejects all");

        boolean[] endPastStart = TextRunGuard.acceptable(basic, new int[]{0}, basicEnd, 0, 1);
        checkEq(endPastStart.length, 2, "guard bounds: charEnd >= start.length keeps span length");
        check(!endPastStart[0] && !endPastStart[1],
                "guard bounds: charEnd >= start.length rejects all");

        boolean[] endPastEnd = TextRunGuard.acceptable(basic, basicStart, new int[]{0}, 0, 1);
        checkEq(endPastEnd.length, 2, "guard bounds: charEnd >= end.length keeps span length");
        check(!endPastEnd[0] && !endPastEnd[1],
                "guard bounds: charEnd >= end.length rejects all");

        // 3. Empty points, null/empty/degenerate strokes, and invalid stroke ranges.
        boolean[] emptyPts = TextRunGuard.acceptable(
                new ArrayList<List<Geom.Point>>(), basicStart, basicEnd, 0, 1);
        checkEq(emptyPts.length, 2, "guard bounds: empty points keeps span length");
        check(!emptyPts[0] && !emptyPts[1], "guard bounds: empty points rejects all");

        List<List<Geom.Point>> degenerate = new ArrayList<List<Geom.Point>>();
        degenerate.add(null);
        degenerate.add(new ArrayList<Geom.Point>());
        degenerate.add(Arrays.asList(new Geom.Point(10, 10)));
        degenerate.add(Arrays.asList(new Geom.Point(Float.NaN, 10), new Geom.Point(50, 50)));
        degenerate.add(Arrays.asList(new Geom.Point(100, 100), new Geom.Point(160, 160)));
        degenerate.add(Arrays.asList(new Geom.Point(200, 100), new Geom.Point(260, 160)));
        int[] degStart = new int[]{0, 1, 2, 3, 4, 5, -1, 5, 0};
        int[] degEnd = new int[]{0, 1, 2, 3, 4, 5, 0, 4, 99};
        boolean[] degOk = TextRunGuard.acceptable(degenerate, degStart, degEnd, 0, 8);
        checkEq(degOk.length, 9, "guard degenerate: returns length for full span");
        check(!degOk[0] && !degOk[1] && !degOk[2] && !degOk[3],
                "guard degenerate: null/empty/single-point/NaN strokes rejected safely");
        check(degOk[4] && degOk[5],
                "guard degenerate: valid glyphs still accepted alongside degenerate entries");
        check(!degOk[6] && !degOk[7] && !degOk[8],
                "guard degenerate: out-of-range or inverted stroke indices rejected safely");

        // 4. Pass 1 aspect ratios (narrow < 0.35f rejected; wide/flat boxes accepted within size band).
        List<List<Geom.Point>> aspectPts = new ArrayList<List<Geom.Point>>();
        // char 0: normal 60x60 (aspect 1.0)
        aspectPts.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        // char 1: too narrow 20x60 (aspect 0.333 < 0.35)
        aspectPts.add(Arrays.asList(new Geom.Point(100, 100), new Geom.Point(120, 160)));
        // char 2: just-acceptable narrow 22x60 (aspect 0.367 >= 0.35)
        aspectPts.add(Arrays.asList(new Geom.Point(200, 100), new Geom.Point(222, 160)));
        // char 3: wide/flat 60x20 (aspect 3.0, e.g. flat 二/一)
        aspectPts.add(Arrays.asList(new Geom.Point(300, 120), new Geom.Point(360, 140)));
        // char 4: wide/flat 60x22 (aspect 2.727)
        aspectPts.add(Arrays.asList(new Geom.Point(400, 120), new Geom.Point(460, 142)));
        // char 5: normal 60x60 (aspect 1.0)
        aspectPts.add(Arrays.asList(new Geom.Point(500, 100), new Geom.Point(560, 160)));
        int[] aspectIdx = new int[]{0, 1, 2, 3, 4, 5};
        boolean[] aspectOk = TextRunGuard.acceptable(aspectPts, aspectIdx, aspectIdx, 0, 5);
        check(aspectOk[0] && aspectOk[5], "guard pass1: normal square glyphs accepted");
        check(!aspectOk[1], "guard pass1: narrow aspect 0.333 (< 0.35) rejected");
        check(aspectOk[2], "guard pass1: narrow aspect 0.367 (>= 0.35) accepted");
        check(aspectOk[3], "guard pass1: wide/flat aspect 3.0 accepted");
        check(aspectOk[4], "guard pass1: wide/flat aspect 2.727 accepted");

        // 5. Pass 2 horizontal overlap threshold (MAX_OVERLAP_RATIO = 0.30f).
        // 5a: Overlap > 30% (19 / 60 = 0.3167) rejects both overlapping chars, keeps third.
        List<List<Geom.Point>> overlapOver = new ArrayList<List<Geom.Point>>();
        overlapOver.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        overlapOver.add(Arrays.asList(new Geom.Point(41, 100), new Geom.Point(101, 160)));
        overlapOver.add(Arrays.asList(new Geom.Point(140, 100), new Geom.Point(200, 160)));
        int[] idx3 = new int[]{0, 1, 2};
        boolean[] ovOverOk = TextRunGuard.acceptable(overlapOver, idx3, idx3, 0, 2);
        check(!ovOverOk[0] && !ovOverOk[1],
                "guard pass2: >30% horizontal overlap rejects both adjacent chars");
        check(ovOverOk[2],
                "guard pass2: non-overlapping neighbour stays accepted");

        // 5b: Overlap <= 30% (18 / 60 = 0.30 exactly) is tolerated.
        List<List<Geom.Point>> overlapAt = new ArrayList<List<Geom.Point>>();
        overlapAt.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        overlapAt.add(Arrays.asList(new Geom.Point(42, 100), new Geom.Point(102, 160)));
        overlapAt.add(Arrays.asList(new Geom.Point(140, 100), new Geom.Point(200, 160)));
        boolean[] ovAtOk = TextRunGuard.acceptable(overlapAt, idx3, idx3, 0, 2);
        check(ovAtOk[0] && ovAtOk[1] && ovAtOk[2],
                "guard pass2: 30% horizontal overlap (<= MAX_OVERLAP_RATIO) accepted");

        // 6. Oversized outlier rejected in Pass 1 must not poison overlapping normal glyphs in Pass 2.
        List<List<Geom.Point>> outlierPts = new ArrayList<List<Geom.Point>>();
        outlierPts.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        outlierPts.add(Arrays.asList(new Geom.Point(90, 100), new Geom.Point(150, 160)));
        outlierPts.add(Arrays.asList(new Geom.Point(180, 100), new Geom.Point(240, 160)));
        // Oversized char (size = 240 > 60 * 1.90 = 114) spanning across chars 0, 1, 2.
        outlierPts.add(Arrays.asList(new Geom.Point(0, 80), new Geom.Point(240, 200)));
        int[] idx4 = new int[]{0, 1, 2, 3};
        boolean[] outOk = TextRunGuard.acceptable(outlierPts, idx4, idx4, 0, 3);
        check(outOk[0] && outOk[1] && outOk[2],
                "guard pass2: oversized Pass-1 outlier does not poison overlapping normal chars");
        check(!outOk[3], "guard pass1: oversized outlier itself is rejected");

        // 7. Non-zero charStart subrange indexes start/end with offset and ignores outer chars.
        List<List<Geom.Point>> subPts = new ArrayList<List<Geom.Point>>();
        // char 0 (outside subrange): overlaps char 1 heavily
        subPts.add(Arrays.asList(new Geom.Point(100, 100), new Geom.Point(160, 160)));
        // char 1 (subrange 0): normal 60x60
        subPts.add(Arrays.asList(new Geom.Point(105, 100), new Geom.Point(165, 160)));
        // char 2 (subrange 1): too narrow 15x60 (aspect 0.25 < 0.35)
        subPts.add(Arrays.asList(new Geom.Point(200, 100), new Geom.Point(215, 160)));
        // char 3 (subrange 2): normal 60x60
        subPts.add(Arrays.asList(new Geom.Point(260, 100), new Geom.Point(320, 160)));
        // char 4 (outside subrange): overlaps char 3 heavily
        subPts.add(Arrays.asList(new Geom.Point(265, 100), new Geom.Point(325, 160)));
        int[] idx5 = new int[]{0, 1, 2, 3, 4};
        boolean[] subOk = TextRunGuard.acceptable(subPts, idx5, idx5, 1, 3);
        checkEq(subOk.length, 3, "guard subrange: returns length charEnd - charStart + 1");
        check(subOk[0] && !subOk[1] && subOk[2],
                "guard subrange: evaluates only [charStart, charEnd] without outer interference");
    }

    private static void testSelectionDeviceCasesV118() {
        // Device PID 15636 shapes. All readings that carry CJK with a real
        // stroke map must take the text path; pure math reads as non-CJK.
        // (a) 19 strokes "8. 二次极限" with aligned OCR CJK mapping.
        List<Stroke> cjk19 = new ArrayList<Stroke>();
        for (int c = 0; c < 5; c++) {
            float x = 100f + c * 90f;
            cjk19.add(line("c" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            cjk19.add(line("c" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            cjk19.add(line("c" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        cjk19.add(line("num", 40, 100, 70, 100, 0xFF111111));
        cjk19.add(line("dot", 74, 130, 78, 134, 0xFF111111));
        cjk19.add(line("tail1", 560, 100, 600, 100, 0xFF111111));
        cjk19.add(line("tail2", 560, 100, 560, 170, 0xFF111111));
        cjk19.add(line("tail3", 560, 170, 600, 170, 0xFF111111));
        int n19 = cjk19.size();
        Fixture f19 = new Fixture(cjk19);
        f19.recText = "8.二次极限";
        f19.recStart = new int[]{n19 - 5, n19 - 4, 0, 3, 6, 9};
        f19.recEnd = new int[]{n19 - 5, n19 - 4, 2, 5, 8, n19 - 3};
        f19.formulaEnabled = true;
        f19.latex = "=12*2/p_R";
        Converter.SelectionOutcome<Stroke> out19 = f19.runSelection();
        boolean latex19 = false;
        for (String c : f19.calls) if (c.startsWith("latex:")) latex19 = true;
        check(!latex19,
                "v118 device: 19-stroke CJK line never calls HME");
        check(!out19.outcome.converted || "text".equals(out19.mode)
                        || "protected-text".equals(out19.mode),
                "v118 device: 19-stroke CJK line uses a text plan");
        boolean formulaAdded = false;
        for (Stroke o : f19.page.objects) {
            if (o.id.startsWith("formula")) formulaAdded = true;
        }
        check(!formulaAdded, "v118 device: no formula object written for a CJK line");

        // (b) 34-stroke numbered CJK heading whose OCR count mismatched but HWR
        // still has CJK stroke mapping: text path, no HME rewrite.
        List<Stroke> cjk34 = headingStrokes(11);
        cjk34.add(line("num2", 40, 100, 70, 100, 0xFF333333));
        cjk34.add(line("dot2", 74, 130, 78, 134, 0xFF333333));
        int n34 = cjk34.size();
        Fixture f34 = new Fixture(cjk34);
        StringBuilder sb34 = new StringBuilder();
        int glyphs34 = n34 - 2;
        int chars34 = glyphs34 / 3 + 2;
        f34.recStart = new int[chars34];
        f34.recEnd = new int[chars34];
        int at34 = 0;
        for (int c = 0; c < glyphs34 / 3; c++) {
            f34.recStart[at34] = c * 3;
            f34.recEnd[at34] = c * 3 + 2;
            sb34.append('工');
            at34++;
        }
        f34.recStart[at34] = n34 - 2;
        f34.recEnd[at34] = n34 - 2;
        sb34.append('9');
        at34++;
        f34.recStart[at34] = n34 - 1;
        f34.recEnd[at34] = n34 - 1;
        sb34.append('.');
        f34.recText = sb34.toString();
        f34.formulaEnabled = true;
        f34.latex = "9";
        Converter.SelectionOutcome<Stroke> out34 = f34.runSelection();
        boolean latex34 = false;
        for (String c : f34.calls) if (c.startsWith("latex:")) latex34 = true;
        check(!latex34,
                "v118 device: 34-stroke CJK heading never calls HME");
        boolean formula34 = false;
        for (Stroke o : f34.page.objects) if (o.id.startsWith("formula")) formula34 = true;
        check(!formula34,
                "v118 device: 34-stroke heading writes no formula objects");

        // (c) Pure double limit (29 strokes) reads non-CJK: one whole-group HME
        // with every stroke, so double subscripts stay intact.
        List<Stroke> pure29 = nestedLimitSelection(2);
        Fixture f29 = new Fixture(pure29);
        f29.recText = "lim x";
        f29.recStart = new int[]{0, 4};
        f29.recEnd = new int[]{3, 7};
        f29.formulaEnabled = true;
        f29.latex = "\\lim_{x}";
        f29.formulaOverride = Arrays.asList(
                line("p29a", 100, 100, 160, 100, 0xFF111111),
                line("p29b", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> out29 = f29.runSelectionGroup();
        check(out29 != null && "formula".equals(out29.mode)
                        && out29.outcome.converted,
                "v118 device: pure 29-stroke double limit converts whole");
        checkEq(out29.outcome.removed, pure29.size(),
                "v118 device: every stroke of the pure expression is replaced once");

        // (d) 34 strokes = double limit + connector "和": CJK mapping means text
        // evidence, so the connector converts as text and math ink is untouched.
        ArrayList<Stroke> mixed34 = new ArrayList<Stroke>(nestedLimitSelection(2));
        mixed34.add(line("conn1", 700, 100, 740, 100, 0xFF111111));
        mixed34.add(line("conn2", 700, 100, 700, 150, 0xFF111111));
        mixed34.add(line("conn3", 700, 150, 740, 150, 0xFF111111));
        Fixture f34m = new Fixture(mixed34);
        f34m.recText = "li和";
        f34m.recStart = new int[]{0, 4, mixed34.size() - 3};
        f34m.recEnd = new int[]{3, 5, mixed34.size() - 1};
        f34m.formulaEnabled = true;
        f34m.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> out34m = f34m.runSelectionGroup();
        check(out34m != null && "math-keep".equals(out34m.mode),
                "v118 device: 34-stroke formula+connector is kept whole");
        check(f34m.page.ops.isEmpty(),
                "v118 device: no partial write for the 34-stroke mixed group");
    }

    private static void testSelectionSingleRowTextV118() {
        // Device PID 27081: 19-stroke "8. 二次极限" and 34-stroke numbered CJK
        // heading are single-row lines with bound evidence. They must be judged
        // text (not an untrusted math group) so the text plan runs; when the
        // character map is insufficient nothing is written.
        List<Stroke> line19 = new ArrayList<Stroke>();
        for (int c = 0; c < 5; c++) {
            float x = 100f + c * 90f;
            line19.add(line("s" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            line19.add(line("s" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            line19.add(line("s" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        line19.add(line("num", 40, 100, 70, 100, 0xFF111111));
        line19.add(line("dot", 74, 130, 78, 134, 0xFF111111));
        line19.add(line("tail1", 560, 100, 600, 100, 0xFF111111));
        line19.add(line("tail2", 560, 100, 560, 170, 0xFF111111));
        line19.add(line("tail3", 560, 170, 600, 170, 0xFF111111));
        List<List<Geom.Point>> pts19 = pointsOf(line19);
        check(SelectionMath.spatialRows(pts19) == 1,
                "v118 single-row: 19-stroke line is one spatial row");
        check(SelectionMath.hasMathContext(pts19),
                "v118 single-row: geometry still reports bound evidence");
        check(SelectionMath.singleRowTextLine("8.二次极限", pts19),
                "v118 single-row: CJK single-row reading is judged text");
        check(SelectionMath.textDominantReading("8.二次极限", pts19,
                        SelectionMath.analyze(pts19).protect)
                        || SelectionMath.cjkCharCount("8.二次极限") >= 2,
                "v118 single-row: CJK characters counted for the decision log");

        // Group planning returns null (text plan) for this shape.
        Fixture f19 = new Fixture(line19);
        f19.recText = "8.二次极限";
        f19.recStart = new int[]{17, 18, 0, 3, 6, 9};
        f19.recEnd = new int[]{17, 18, 2, 5, 8, 12};
        f19.formulaEnabled = true;
        f19.latex = "=12*2/p_R";
        Converter.SelectionOutcome<Stroke> groupOut = f19.runSelectionGroup();
        check(groupOut == null,
                "v118 single-row: group planner defers a single-row CJK line to text");
        boolean latexCalled = false;
        for (String c : f19.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(!latexCalled, "v118 single-row: no HME call for a single-row CJK line");

        // The line plan then converts with the text plan and keeps numbering.
        Converter.SelectionOutcome<Stroke> lineOut = f19.runSelection();
        check(lineOut != null && !"formula".equals(lineOut.mode),
                "v118 single-row: line plan uses a text mode");
        boolean formulaObject = false;
        for (Stroke o : f19.page.objects) {
            if (o.id.startsWith("formula")) formulaObject = true;
        }
        check(!formulaObject, "v118 single-row: no formula objects are written");
        checkEq(lineOut.kept.size() + lineOut.outcome.removed, line19.size(),
                "v118 single-row: kept plus replaced covers the whole line");

        // A short partial selection (device: stale coordinates selected only 6
        // strokes, cjkChars=0) must never be treated as a text line: with no CJK
        // reading the math path stays in charge.
        List<Stroke> partial6 = new ArrayList<Stroke>(line19.subList(0, 6));
        List<List<Geom.Point>> pts6 = pointsOf(partial6);
        checkEq(SelectionMath.cjkCharCount(""), 0,
                "v118 single-row: empty reading has zero CJK characters");
        checkEq(SelectionMath.cjkCharCount("lim"), 0,
                "v118 single-row: latin-only reading has zero CJK characters");
        check(!SelectionMath.singleRowTextLine("", pts6),
                "v118 single-row: no reading is never a text line");
        check(!SelectionMath.singleRowTextLine("lim", pts6),
                "v118 single-row: latin-only reading is never a text line");
        check(SelectionMath.cjkCharCount("8.二次极限") >= 2,
                "v118 single-row: CJK reading counts its characters");
        check(SelectionMath.singleRowTextLine("二次极限", pts19),
                "v118 single-row: two or more CJK characters on one row are text");
        check(!SelectionMath.singleRowTextLine("二", pts19),
                "v118 single-row: a single CJK character is not enough evidence");

        // A two-row stacked expression with a CJK reading is NOT a single-row
        // text line: it must stay on the math path (whole group kept or HME).
        List<Stroke> stacked = nestedLimitSelection(2);
        check(SelectionMath.spatialRows(pointsOf(stacked)) >= 2,
                "v118 single-row: stacked expression spans multiple rows");
        check(!SelectionMath.singleRowTextLine("加强加的和", pointsOf(stacked)),
                "v118 single-row: multi-row expression is never treated as text line");
    }

    private static void testSelectionTextLineMaskV118() {
        // Device PID 19563: a single-row CJK line was correctly judged text by
        // the group planner, but the line plan still reused the geometry math
        // mask and kept every stroke ("whole line protected"). With the line
        // marked as text the mask must be ignored so mapped characters convert
        // and only unmapped / intersecting ink stays.
        List<Stroke> line = new ArrayList<Stroke>();
        for (int c = 0; c < 4; c++) {
            float x = 100f + c * 90f;
            line.add(line("t" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            line.add(line("t" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            line.add(line("t" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        // A short stacked annotation stroke under one glyph column (a real
        // device selection often includes a stray mark below the line).
        line.add(line("anno", 120, 180, 150, 180, 0xFF111111));
        int n = line.size();
        Fixture text = new Fixture(line);
        text.recText = "工工工工";
        text.recStart = new int[]{0, 3, 6, 9};
        text.recEnd = new int[]{2, 5, 8, 11};
        Converter.SelectionOutcome<Stroke> withMask = text.runSelection(true, false);
        Converter.SelectionOutcome<Stroke> asText = text.runSelection(false, true);
        check(!withMask.outcome.converted && withMask.kept.size() == n,
                "v118 text-line: geometry mask alone keeps the whole line");
        check(asText.outcome.converted,
                "v118 text-line: text decision ignores the geometry mask");
        boolean annoRemoved = false;
        for (String op : text.page.ops) {
            if (op.equals("remove:anno")) annoRemoved = true;
        }
        check(!annoRemoved,
                "v118 text-line: intersecting annotation stroke is never removed");
        checkEq(asText.kept.size() + asText.outcome.removed, n,
                "v118 text-line: kept plus replaced covers the whole line");
    }

    private static void testSelectionClusterFakeCjkV118() {
        // Device PID 19563: an accurate 29-stroke double limit read back as CJK
        // with 2 mapped characters whose ink lies INSIDE the math cluster. Such a
        // fake reading must not veto the credible whole-group HME.
        List<Stroke> pure29 = nestedLimitSelection(2);
        List<List<Geom.Point>> pts = pointsOf(pure29);
        SelectionMath.Structure st = SelectionMath.analyze(pts);
        check(st.strong && st.boundCount >= 2,
                "v118 fake-cjk: pure expression is strong 2D math");
        // CJK characters map only to cluster strokes; body strokes read as
        // latin letters, exactly like a real mis-read formula.
        int n = pure29.size();
        int[] start = new int[n];
        int[] end = new int[n];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            start[i] = i;
            end[i] = i;
            sb.append(st.protect[i] ? '工' : 'a');
        }
        int[] split = SelectionMath.cjkEvidenceSplit(pts, st.protect, sb.toString(), start, end);
        checkEq(split[0], 0, "v118 fake-cjk: no CJK evidence outside the cluster");
        check(split[1] >= 1, "v118 fake-cjk: CJK readings inside the cluster are ignored");

        Fixture fake = new Fixture(pure29);
        fake.recText = sb.toString();
        fake.recStart = start;
        fake.recEnd = end;
        fake.formulaEnabled = true;
        fake.latex = "\\lim_{x}";
        fake.formulaOverride = Arrays.asList(
                line("fk1", 100, 100, 160, 100, 0xFF111111),
                line("fk2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> out = fake.runSelectionGroup();
        check(out != null && "formula".equals(out.mode) && out.outcome.converted,
                "v118 fake-cjk: fake CJK reading does not block whole-group HME");
        checkEq(out.outcome.removed, pure29.size(),
                "v118 fake-cjk: whole expression replaced once");

        // Same geometry plus one genuinely outside CJK glyph: mixed -> keep whole.
        ArrayList<Stroke> mixed = new ArrayList<Stroke>(pure29);
        mixed.add(line("out1", 700, 100, 740, 100, 0xFF111111));
        mixed.add(line("out2", 700, 100, 700, 150, 0xFF111111));
        mixed.add(line("out3", 700, 150, 740, 150, 0xFF111111));
        List<List<Geom.Point>> mixedPts = pointsOf(mixed);
        SelectionMath.Structure mixedSt = SelectionMath.analyze(mixedPts);
        int m = mixed.size();
        int[] ms = new int[m];
        int[] me = new int[m];
        for (int i = 0; i < m; i++) { ms[i] = i; me[i] = i; }
        StringBuilder mtext = new StringBuilder();
        for (int i = 0; i < m; i++) {
            boolean cluster = i < mixedSt.protect.length && mixedSt.protect[i];
            // The three appended strokes are the independent outside glyph.
            boolean outsideGlyph = i >= m - 3;
            mtext.append(cluster || outsideGlyph ? '工' : 'a');
        }
        int[] mixedSplit = SelectionMath.cjkEvidenceSplit(mixedPts, mixedSt.protect,
                mtext.toString(), ms, me);
        check(mixedSplit[0] >= 1,
                "v118 fake-cjk: independent CJK outside the cluster is real evidence");
        Fixture mixedFixture = new Fixture(mixed);
        mixedFixture.recText = mtext.toString();
        mixedFixture.recStart = ms;
        mixedFixture.recEnd = me;
        mixedFixture.formulaEnabled = true;
        mixedFixture.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> mixedOut = mixedFixture.runSelectionGroup();
        check(mixedOut != null && "math-keep".equals(mixedOut.mode),
                "v118 fake-cjk: real outside text makes the group conservatively kept");
        check(mixedFixture.page.ops.isEmpty(),
                "v118 fake-cjk: no partial write for a mixed group");
    }

    private static void testSelectionRegressionSetV118() {
        // 21-stroke single limit must still convert whole (device verified).
        ArrayList<Stroke> single = new ArrayList<Stroke>();
        addLimit(single, "Z", 100f, 100f);
        single.add(line("Zb1", 220, 110, 250, 140, 0xFF111111));
        single.add(line("Zb2", 250, 110, 280, 140, 0xFF111111));
        single.add(line("Zeq", 300, 130, 330, 130, 0xFF111111));
        single.add(line("Zan", 350, 100, 390, 100, 0xFF111111));
        single.add(line("Zan2", 350, 100, 350, 150, 0xFF111111));
        Fixture f = new Fixture(single);
        f.recText = "lim p";
        f.recStart = new int[]{0, 4};
        f.recEnd = new int[]{3, 6};
        f.formulaEnabled = true;
        f.latex = "\\lim_{p}";
        f.formulaOverride = Arrays.asList(
                line("z1", 100, 100, 160, 100, 0xFF111111),
                line("z2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> out = f.runSelectionGroup();
        check(out != null && "formula".equals(out.mode) && out.outcome.converted,
                "v118 regression: 21-stroke single limit converts whole");
        checkEq(out.outcome.removed, single.size(),
                "v118 regression: every stroke of the single limit replaced once");
        // Undo restores the original ink exactly (single transaction).
        ArrayList<Stroke> added = new ArrayList<Stroke>(f.page.objects);
        Replacement.Result<Stroke> undone = Replacement.replace(added, single, f.page, null);
        check(undone.ok && f.page.sameElements(single),
                "v118 regression: one undo restores the original strokes");

        // x=1 stays a formula path.
        List<Stroke> eq = Arrays.asList(
                line("x1", 100, 100, 130, 140, 0xFF222222),
                line("x2", 130, 100, 100, 140, 0xFF222222),
                line("eq1", 150, 120, 180, 120, 0xFF222222),
                line("eq2", 150, 130, 180, 130, 0xFF222222),
                line("one", 200, 100, 200, 150, 0xFF222222));
        Fixture fx = new Fixture(eq);
        fx.recText = "X= 1";
        fx.recStart = new int[]{0, 1, 4};
        fx.recEnd = new int[]{0, 3, 4};
        fx.formulaEnabled = true;
        fx.latex = "x=1";
        fx.formulaOverride = Arrays.asList(
                line("fx1", 100, 100, 130, 140, 0xFF222222));
        Converter.SelectionOutcome<Stroke> eqOut = fx.runSelection();
        check(eqOut.outcome.converted && "formula".equals(eqOut.mode),
                "v118 regression: x=1 still converts through HME");

        // Over-limit 2D group stays untouched (no whole-group HME, no partial).
        List<Stroke> big = nestedLimitSelection(4);
        Fixture fb = new Fixture(big);
        fb.recText = "lim x";
        fb.recStart = new int[]{0, 4};
        fb.recEnd = new int[]{3, 7};
        fb.formulaEnabled = true;
        fb.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> bigOut = fb.runSelectionGroup();
        check(bigOut != null && "math-keep".equals(bigOut.mode),
                "v118 regression: over-bounds math group keeps everything");
        check(fb.page.ops.isEmpty(),
                "v118 regression: over-bounds group writes nothing");
    }

    private static void testSelectionAnchorAndLongLineV118() {
        // 1. Double limit + connector (generic geometry): the grown cluster can
        // flood across the connector, but the anchor box (bound math ink) does
        // not, so the connector stays independent CJK evidence and the group is
        // conservatively kept whole (no HME rewriting "和" as a prime).
        ArrayList<Stroke> formula = new ArrayList<Stroke>(nestedLimitSelection(2));
        ArrayList<Stroke> withConn = new ArrayList<Stroke>(formula);
        withConn.add(line("cn1", 700, 100, 740, 100, 0xFF111111));
        withConn.add(line("cn2", 700, 100, 700, 150, 0xFF111111));
        withConn.add(line("cn3", 700, 150, 740, 150, 0xFF111111));
        List<List<Geom.Point>> pts = pointsOf(withConn);
        SelectionMath.Structure st = SelectionMath.analyze(pts);
        int m = withConn.size();
        int[] s = new int[m];
        int[] e = new int[m];
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < m; i++) {
            s[i] = i;
            e[i] = i;
            boolean cluster = i < st.protect.length && st.protect[i];
            boolean connector = i >= m - 3;
            // Formula reads as CJK garbage plus latin body; connector is CJK.
            text.append(cluster ? '工' : (connector ? '和' : 'a'));
        }
        int[] split = SelectionMath.cjkEvidenceSplit(pts, st.protect,
                text.toString(), s, e);
        check(split[0] >= 1,
                "v118 anchor: connector outside the anchor box is independent CJK");
        Fixture fx = new Fixture(withConn);
        fx.recText = text.toString();
        fx.recStart = s;
        fx.recEnd = e;
        fx.formulaEnabled = true;
        fx.latex = "\\lim_{x}";
        Converter.SelectionOutcome<Stroke> out = fx.runSelectionGroup();
        check(out != null && "math-keep".equals(out.mode),
                "v118 anchor: formula + connector is kept whole");
        check(fx.page.ops.isEmpty(),
                "v118 anchor: no HME write-back for a mixed group");

        // 2. Same formula without connector with fake CJK inside
        // the anchor box still converts whole.
        List<Stroke> pure = nestedLimitSelection(2);
        List<List<Geom.Point>> purePts = pointsOf(pure);
        SelectionMath.Structure pst = SelectionMath.analyze(purePts);
        int pn = pure.size();
        int[] ps = new int[pn];
        int[] pe = new int[pn];
        StringBuilder ptext = new StringBuilder();
        for (int i = 0; i < pn; i++) {
            ps[i] = i;
            pe[i] = i;
            ptext.append(pst.protect[i] ? '工' : 'a');
        }
        int[] psplit = SelectionMath.cjkEvidenceSplit(purePts, pst.protect,
                ptext.toString(), ps, pe);
        checkEq(psplit[0], 0, "v118 anchor: no CJK evidence outside the pure formula");
        Fixture pf = new Fixture(pure);
        pf.recText = ptext.toString();
        pf.recStart = ps;
        pf.recEnd = pe;
        pf.formulaEnabled = true;
        pf.latex = "\\lim_{x}";
        pf.formulaOverride = Arrays.asList(
                line("pf1", 100, 100, 160, 100, 0xFF111111));
        Converter.SelectionOutcome<Stroke> pout = pf.runSelectionGroup();
        check(pout != null && "formula".equals(pout.mode) && pout.outcome.converted,
                "v118 anchor: pure formula still converts whole despite fake CJK");
        checkEq(pout.outcome.removed, pure.size(),
                "v118 anchor: whole pure expression replaced once");

        // 3. Long intersecting line mapped as one character must not poison the
        // other glyphs through TextRunGuard overlap: only the outlier char is
        // rejected and kept, neighbours still convert.
        List<Stroke> title = new ArrayList<Stroke>();
        for (int c = 0; c < 5; c++) {
            float x = 100f + c * 90f;
            title.add(line("h" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            title.add(line("h" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            title.add(line("h" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        title.add(line("num", 40, 100, 70, 100, 0xFF111111));
        title.add(line("dot", 74, 130, 78, 134, 0xFF111111));
        title.add(line("long", 60, 110, 560, 160, 0xFF111111));
        int tn = title.size();
        int[] ts = new int[]{tn - 3, tn - 2, 0, 3, 6, 9, 12, tn - 1};
        int[] te = new int[]{tn - 3, tn - 2, 2, 5, 8, 11, 14, tn - 1};
        boolean[] ok = TextRunGuard.acceptable(pointsOf(title), ts, te, 0, ts.length - 1);
        int accepted = 0;
        for (boolean b : ok) if (b) accepted++;
        check(accepted >= 5,
                "v118 long-line: outlier long stroke does not reject normal glyphs");
        check(!ok[ok.length - 1],
                "v118 long-line: the oversized stroke itself is rejected");
        // Converter path: the long line stays as ink, mapped glyphs convert.
        Fixture lf = new Fixture(title);
        lf.recText = "8.工工工工工";
        lf.recStart = new int[]{ts[0], ts[1], ts[2], ts[3], ts[4], ts[5], ts[6]};
        lf.recEnd = new int[]{te[0], te[1], te[2], te[3], te[4], te[5], te[6]};
        Converter.SelectionOutcome<Stroke> lout = lf.runSelection(false, true);
        check(!lout.outcome.converted && lout.kept.size() == title.size(),
                "v118 long-line: annotated title keeps the whole line");
        check(lf.page.ops.isEmpty(),
                "v118 long-line: nothing is written for an annotated title");
    }

    private static void testSelectionAnnotationLineV118() {
        // Device PID 8213: a title with one long diagonal line across the whole
        // row had the neighbouring characters rewritten ("多兔函数的连续…").
        // The annotation stroke must be excluded from recognition input, kept as
        // ink, and the remaining clean ink re-read.
        List<Stroke> title = new ArrayList<Stroke>();
        for (int c = 0; c < 5; c++) {
            float x = 100f + c * 90f;
            title.add(line("a" + c + "h", x, 100, x + 60, 100, 0xFF111111));
            title.add(line("a" + c + "m", x, 130, x + 60, 130, 0xFF111111));
            title.add(line("a" + c + "v", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        title.add(line("num", 40, 100, 70, 100, 0xFF111111));
        title.add(line("dot", 74, 130, 78, 134, 0xFF111111));
        title.add(line("strike", 60, 110, 560, 160, 0xFF111111));
        List<List<Geom.Point>> pts = pointsOf(title);
        boolean[] annotations = SelectionMath.annotationMask(pts);
        checkEq(SelectionMath.count(annotations), 1,
                "v118 annotation: exactly the long crossing line is an annotation");
        check(annotations[annotations.length - 1],
                "v118 annotation: the long diagonal line is flagged");
        for (int i = 0; i < annotations.length - 1; i++) {
            check(!annotations[i],
                    "v118 annotation: glyph strokes are never flagged as annotations");
        }

        // Clean reading only: the annotation stroke is not part of the input.
        int clean = title.size() - 1;
        Fixture f = new Fixture(title);
        f.recText = "8.工工工工工";
        f.recStart = new int[]{clean - 2, clean - 1, 0, 3, 6, 9, 12};
        f.recEnd = new int[]{clean - 2, clean - 1, 2, 5, 8, 11, 14};
        Converter.SelectionOutcome<Stroke> out = f.runSelection(false, true);
        // Device evidence: re-reading clean ink still wrote wrong characters, so
        // an annotated line is kept whole (annotation preserved exactly).
        check(!out.outcome.converted,
                "v118 annotation: annotated title keeps the whole line");
        checkEq(out.kept.size(), title.size(),
                "v118 annotation: every stroke including the line is kept");
        check(f.page.ops.isEmpty(),
                "v118 annotation: nothing is written for an annotated line");
        boolean strikeKept = false;
        for (Stroke s : out.kept) if (s.id.equals("strike")) strikeKept = true;
        check(strikeKept, "v118 annotation: the annotation stroke is reported as kept");

        // No text evidence from clean ink -> whole line kept (no guessing).
        Fixture noText = new Fixture(title);
        noText.recText = "";
        noText.recStart = new int[0];
        noText.recEnd = new int[0];
        Converter.SelectionOutcome<Stroke> keepOut = noText.runSelection(false, true);
        check(!keepOut.outcome.converted && keepOut.kept.size() == title.size(),
                "v118 annotation: no clean text evidence keeps the whole line");
        check(noText.page.ops.isEmpty(),
                "v118 annotation: nothing is written without clean text evidence");

        // A normal numbered title without any annotation keeps working.
        List<Stroke> plain = new ArrayList<Stroke>();
        for (int c = 0; c < 4; c++) {
            float x = 100f + c * 90f;
            plain.add(line("p" + c + "h", x, 100, x + 60, 100, 0xFF111111));
            plain.add(line("p" + c + "m", x, 130, x + 60, 130, 0xFF111111));
            plain.add(line("p" + c + "v", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        plain.add(line("pnum", 40, 100, 70, 100, 0xFF111111));
        plain.add(line("pdot", 74, 130, 78, 134, 0xFF111111));
        checkEq(SelectionMath.count(SelectionMath.annotationMask(pointsOf(plain))), 0,
                "v118 annotation: a plain title has no annotation strokes");
        Fixture pf = new Fixture(plain);
        pf.recText = "8.工工工工";
        pf.recStart = new int[]{12, 13, 0, 3, 6, 9};
        pf.recEnd = new int[]{12, 13, 2, 5, 8, 11};
        Converter.SelectionOutcome<Stroke> pOut = pf.runSelection(false, true);
        check(pOut.outcome.converted,
                "v118 annotation: ordinary numbered title still converts");
    }

    private static void testSelectionAnnotatedLineKeepV118() {
        // Device PID 17213 shapes: with the crossing line removed the re-read
        // still wrote a wrong last character (20-stroke header) or split a glyph
        // into two (35-stroke title). Without an independent per-character
        // standard the safe deliverable behaviour is: annotated single row ->
        // keep the whole line, annotation included.
        // (a) short header row
        List<Stroke> header = new ArrayList<Stroke>();
        for (int c = 0; c < 4; c++) {
            float x = 100f + c * 90f;
            header.add(line("h" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            header.add(line("h" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            header.add(line("h" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        header.add(line("hnum", 40, 100, 70, 100, 0xFF111111));
        header.add(line("hline", 55, 105, 470, 165, 0xFF111111));
        checkEq(SelectionMath.count(SelectionMath.annotationMask(pointsOf(header))), 1,
                "v118 annotated: header has exactly one crossing line");
        Fixture hf = new Fixture(header);
        hf.recText = "8.工工工工";
        hf.recStart = new int[]{15, 0, 3, 6, 9};
        hf.recEnd = new int[]{15, 2, 5, 8, 11};
        Converter.SelectionOutcome<Stroke> hOut = hf.runSelection(false, true);
        check(!hOut.outcome.converted && hOut.kept.size() == header.size(),
                "v118 annotated: header line is kept whole");
        check(hf.page.ops.isEmpty(),
                "v118 annotated: no write-back for the header line");

        // (b) longer title row with a split-glyph reading
        List<Stroke> longTitle = new ArrayList<Stroke>();
        for (int c = 0; c < 7; c++) {
            float x = 100f + c * 90f;
            longTitle.add(line("t" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            longTitle.add(line("t" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            longTitle.add(line("t" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        longTitle.add(line("tnum", 40, 100, 70, 100, 0xFF111111));
        longTitle.add(line("tline", 55, 105, 740, 165, 0xFF111111));
        checkEq(SelectionMath.count(SelectionMath.annotationMask(pointsOf(longTitle))), 1,
                "v118 annotated: title has exactly one crossing line");
        Fixture tf = new Fixture(longTitle);
        tf.recText = "9.工工工工工工工";
        tf.recStart = new int[]{21, 0, 3, 6, 9, 12, 15, 18};
        tf.recEnd = new int[]{21, 2, 5, 8, 11, 14, 17, 20};
        Converter.SelectionOutcome<Stroke> tOut = tf.runSelection(false, true);
        check(!tOut.outcome.converted && tOut.kept.size() == longTitle.size(),
                "v118 annotated: title line is kept whole");
        check(tf.page.ops.isEmpty(),
                "v118 annotated: no write-back for the title line");

        // (c) same geometry without the crossing line still converts.
        List<Stroke> clean = new ArrayList<Stroke>();
        for (int c = 0; c < 4; c++) {
            float x = 100f + c * 90f;
            clean.add(line("c" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            clean.add(line("c" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            clean.add(line("c" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        clean.add(line("cnum", 40, 100, 70, 100, 0xFF111111));
        checkEq(SelectionMath.count(SelectionMath.annotationMask(pointsOf(clean))), 0,
                "v118 annotated: clean row has no annotation");
        Fixture cf = new Fixture(clean);
        cf.recText = "8工工工工";
        cf.recStart = new int[]{12, 0, 3, 6, 9};
        cf.recEnd = new int[]{12, 2, 5, 8, 11};
        Converter.SelectionOutcome<Stroke> cOut = cf.runSelection(false, true);
        check(cOut.outcome.converted,
                "v118 annotated: clean row still converts as text");
    }

    private static void testToolbarMasterAndPanelV118() {
        // Main entry = master conversion switch; detail arrow = settings panel.
        ConversionSettings settings = new ConversionSettings();
        ToolbarEntryModel model = new ToolbarEntryModel();
        check(settings.enabled, "v118 toolbar: master defaults on");
        checkEq(settings.masterLabel(), "仿宋 开", "v118 toolbar: master label shows on");
        check(settings.description().contains("仿宋转换"), "v118 toolbar: description names conversion");
        check(settings.description().contains("详情"), "v118 toolbar: description mentions detail");

        // First click on main area toggles master only, never selection mode.
        String beforeMode = settings.selectionModeKey();
        checkEq(model.onMainClick(settings), ToolbarEntryModel.Action.TOGGLE_MASTER,
                "v118 toolbar: first main click toggles master");
        check(!settings.enabled, "v118 toolbar: master is now off");
        checkEq(settings.masterLabel(), "仿宋 关", "v118 toolbar: master label shows off");
        checkEq(settings.selectionModeKey(), beforeMode,
                "v118 toolbar: main click never changes selection mode");
        check(!model.isDetailsOpen(), "v118 toolbar: main click does not open details");

        // Detail arrow opens the panel; a second click closes it.
        checkEq(model.onDetailClick(), ToolbarEntryModel.Action.OPEN_DETAILS,
                "v118 toolbar: detail arrow opens panel");
        check(model.isDetailsOpen(), "v118 toolbar: panel is open");
        check(!settings.enabled, "v118 toolbar: opening details never toggles master");
        checkEq(model.onDetailClick(), ToolbarEntryModel.Action.NONE,
                "v118 toolbar: second detail click closes panel");
        check(!model.isDetailsOpen(), "v118 toolbar: panel closed");

        // Panel rows cover every required setting.
        String[][] rows = settings.panelRows();
        checkEq(rows.length, 5, "v118 toolbar: panel has five rows");
        checkEq(rows[0][0], ConversionSettings.KEY_ENABLED, "v118 toolbar: row 0 master");
        checkEq(rows[1][0], ConversionSettings.KEY_AUTO, "v118 toolbar: row 1 auto");
        checkEq(rows[2][0], ConversionSettings.KEY_FORMULA, "v118 toolbar: row 2 formula");
        checkEq(rows[3][0], ConversionSettings.KEY_SELECTION, "v118 toolbar: row 3 selection");
        checkEq(rows[4][0], ConversionSettings.KEY_PREFERRED, "v118 toolbar: row 4 preferred tool");

        // Panel edits persist independently.
        settings.setEnabled(true);
        check(settings.apply(ConversionSettings.KEY_FORMULA, "on"),
                "v118 toolbar: formula toggle applies");
        check(settings.formula, "v118 toolbar: formula is on");
        check(settings.apply(ConversionSettings.KEY_SELECTION, "on"),
                "v118 toolbar: selection toggle applies");
        check(settings.selection, "v118 toolbar: selection is on");
        checkEq(settings.selectionModeKey(), SelectionMode.ON,
                "v118 toolbar: selection on accepts both native shapes");
        check(settings.apply(ConversionSettings.KEY_PREFERRED, ConversionSettings.TOOL_LASSO),
                "v118 toolbar: preferred tool changes to lasso");
        checkEq(settings.preferred, ConversionSettings.TOOL_LASSO,
                "v118 toolbar: preferred tool persisted value");
        check(settings.apply(ConversionSettings.KEY_PREFERRED, ConversionSettings.TOOL_RECT),
                "v118 toolbar: preferred tool changes to rect");
        checkEq(settings.preferred, ConversionSettings.TOOL_RECT,
                "v118 toolbar: preferred tool back to rect");
        check(!settings.apply(ConversionSettings.KEY_PREFERRED, "circle"),
                "v118 toolbar: unknown preferred tool is ignored");
        checkEq(settings.preferred, ConversionSettings.TOOL_RECT,
                "v118 toolbar: invalid preferred tool leaves value unchanged");
        check(!settings.apply("unknown-key", "on"),
                "v118 toolbar: unknown setting key ignored");

        // Master off disables selection/auto; master on restores settings.
        settings.apply(ConversionSettings.KEY_AUTO, "on");
        settings.apply(ConversionSettings.KEY_ENABLED, "off");
        check(!settings.conversionAllowed(), "v118 toolbar: master off blocks conversion");
        checkEq(settings.selectionModeKey(), SelectionMode.OFF,
                "v118 toolbar: master off forces selection mode off");
        check(settings.auto, "v118 toolbar: master off keeps auto preference");
        settings.apply(ConversionSettings.KEY_ENABLED, "on");
        check(settings.conversionAllowed(), "v118 toolbar: master on allows conversion");
        checkEq(settings.selectionModeKey(), SelectionMode.ON,
                "v118 toolbar: master on restores selection mode");
        check(settings.auto, "v118 toolbar: master on restores auto preference");
        check(settings.formula, "v118 toolbar: master on restores formula preference");
    }

    private static void testToolbarVisibilityV118() {
        // Density-independent dp toolbar contract + native-size-first resolution.
        check(ToolbarLayoutSpec.valid(), "r20 toolbar: layout spec constraints hold");
        check(ToolbarLayoutSpec.TOOLBAR_WIDTH_DP == 34f, "toolbar: keeps 34dp fallback width");
        check(ToolbarLayoutSpec.ENTRY_HEIGHT_DP >= ToolbarLayoutSpec.TOTAL_MIN_HEIGHT_DP
                        && ToolbarLayoutSpec.ENTRY_HEIGHT_DP <= ToolbarLayoutSpec.TOTAL_MAX_HEIGHT_DP,
                "r31+ toolbar: icon-only entry height in 32..34dp");
        check(ToolbarLayoutSpec.DETAIL_HEIGHT_DP == 0f,
                "r31+ toolbar: icon-only entry has no inline detail strip");
        check(ToolbarLayoutSpec.MAIN_HEIGHT_DP + ToolbarLayoutSpec.DETAIL_HEIGHT_DP
                        == ToolbarLayoutSpec.ENTRY_HEIGHT_DP,
                "r20 toolbar: main + detail fill entry without overlap");
        check(ToolbarLayoutSpec.DETAIL_TEXT_SP >= 11f,
                "r20 toolbar: detail text at least 11sp");
        check(ToolbarLayoutSpec.PANEL_ROW_MIN_DP >= 48f,
                "r20 panel: every row at least 48dp touch height");

        // dpToPx scaling across densities and invalid density fallback.
        checkEq(ToolbarLayoutSpec.dpToPx(34f, 2.0f), 68, "dpToPx: 34dp @ 2.0 = 68px");
        checkEq(ToolbarLayoutSpec.dpToPx(32f, 2.0f), 64, "dpToPx: 32dp @ 2.0 = 64px");
        checkEq(ToolbarLayoutSpec.dpToPx(34f, 1.0f), 34, "dpToPx: 34dp @ 1.0 = 34px");
        checkEq(ToolbarLayoutSpec.dpToPx(32f, 1.0f), 32, "dpToPx: 32dp @ 1.0 = 32px");
        checkEq(ToolbarLayoutSpec.dpToPx(34f, 3.0f), 102, "dpToPx: 34dp @ 3.0 = 102px");
        checkEq(ToolbarLayoutSpec.dpToPx(32f, 3.0f), 96, "dpToPx: 32dp @ 3.0 = 96px");
        checkEq(ToolbarLayoutSpec.dpToPx(6f, 2.0f), 12, "dpToPx: 6dp @ 2.0 = 12px");
        checkEq(ToolbarLayoutSpec.dpToPx(60f, 2.0f), 120, "dpToPx: 60dp @ 2.0 = 120px");
        checkEq(ToolbarLayoutSpec.dpToPx(28f, 2.0f), 56, "dpToPx: 28dp @ 2.0 = 56px");
        checkEq(ToolbarLayoutSpec.dpToPx(0f, 2.0f), 0, "dpToPx: 0dp = 0px");
        checkEq(ToolbarLayoutSpec.dpToPx(-4f, 2.0f), 0, "dpToPx: negative dp = 0px");
        checkEq(ToolbarLayoutSpec.dpToPx(34f, 0f), 68, "dpToPx: zero density falls back to 2.0");
        checkEq(ToolbarLayoutSpec.dpToPx(32f, -1f), 64, "dpToPx: negative density falls back to 2.0");
        checkEq(ToolbarLayoutSpec.dpToPx(34f, Float.NaN), 68, "dpToPx: NaN density falls back to 2.0");
        checkEq(ToolbarLayoutSpec.dpToPx(32f, Float.POSITIVE_INFINITY), 64,
                "dpToPx: infinite density falls back to 2.0");

        // resolveEntrySizePx: native > sibling > dp fallback.
        int[] nativeWin = ToolbarLayoutSpec.resolveEntrySizePx(80, 76, 68, 64, 2.0f);
        checkEq(nativeWin[0], 80, "resolveEntrySizePx: positive native width wins");
        checkEq(nativeWin[1], 76, "resolveEntrySizePx: positive native height wins");

        int[] siblingWin = ToolbarLayoutSpec.resolveEntrySizePx(-2, -2, 90, 84, 2.0f);
        checkEq(siblingWin[0], 90, "resolveEntrySizePx: WRAP_CONTENT inherits sibling width");
        checkEq(siblingWin[1], 84, "resolveEntrySizePx: WRAP_CONTENT inherits sibling height");

        int[] matchZeroSibling = ToolbarLayoutSpec.resolveEntrySizePx(0, -1, 72, 70, 3.0f);
        checkEq(matchZeroSibling[0], 72, "resolveEntrySizePx: 0dp inherits sibling width");
        checkEq(matchZeroSibling[1], 70, "resolveEntrySizePx: MATCH_PARENT inherits sibling height");

        int[] mixedAxis = ToolbarLayoutSpec.resolveEntrySizePx(88, -2, 70, 66, 2.0f);
        checkEq(mixedAxis[0], 88, "resolveEntrySizePx: mixed axis keeps positive native width");
        checkEq(mixedAxis[1], 66, "resolveEntrySizePx: mixed axis uses sibling height");

        int[] fallback1x = ToolbarLayoutSpec.resolveEntrySizePx(-2, 0, 0, 0, 1.0f);
        checkEq(fallback1x[0], 34, "resolveEntrySizePx: 1.0x dp fallback width");
        checkEq(fallback1x[1], 32, "resolveEntrySizePx: 1.0x dp fallback height");

        int[] fallback2x = ToolbarLayoutSpec.resolveEntrySizePx(-2, -1, 0, -2, 2.0f);
        checkEq(fallback2x[0], 68, "resolveEntrySizePx: 2.0x dp fallback width");
        checkEq(fallback2x[1], 64, "resolveEntrySizePx: 2.0x dp fallback height");

        int[] fallback3x = ToolbarLayoutSpec.resolveEntrySizePx(0, 0, 0, 0, 3.0f);
        checkEq(fallback3x[0], 102, "resolveEntrySizePx: 3.0x dp fallback width");
        checkEq(fallback3x[1], 96, "resolveEntrySizePx: 3.0x dp fallback height");

        int[] fallbackZeroDensity = ToolbarLayoutSpec.resolveEntrySizePx(0, 0, 0, 0, 0f);
        checkEq(fallbackZeroDensity[0], 68, "resolveEntrySizePx: 0 density fallback width");
        checkEq(fallbackZeroDensity[1], 64, "resolveEntrySizePx: 0 density fallback height");

        int[] fallbackNegDensity = ToolbarLayoutSpec.resolveEntrySizePx(-2, -2, 0, 0, -1f);
        checkEq(fallbackNegDensity[0], 68, "resolveEntrySizePx: negative density fallback width");
        checkEq(fallbackNegDensity[1], 64, "resolveEntrySizePx: negative density fallback height");

        int[] fallbackNanDensity = ToolbarLayoutSpec.resolveEntrySizePx(-2, -2, 0, 0, Float.NaN);
        checkEq(fallbackNanDensity[0], 68, "resolveEntrySizePx: NaN density fallback width");
        checkEq(fallbackNanDensity[1], 64, "resolveEntrySizePx: NaN density fallback height");

        ConversionSettings settings = new ConversionSettings();
        ToolbarEntryModel model = new ToolbarEntryModel();
        checkEq(settings.masterLabel(), "仿宋 开", "r20 toolbar: main label shows on clearly");
        checkEq(settings.mainDescription(), "仿宋转换：开，点击切换",
                "r20 toolbar: main accessibility description on");
        checkEq(settings.detailLabel(), "详情 \u25be",
                "r20 toolbar: detail label is explicit, not a bare arrow");
        check(!"\u25be".equals(settings.detailLabel()),
                "r20 toolbar: detail label is never just the arrow glyph");
        check(settings.detailLabel().contains("详情"),
                "r20 toolbar: detail label contains the word detail");
        checkEq(settings.detailDescription(), "展开仿宋转换详情",
                "r20 toolbar: detail accessibility description");
        checkEq(ConversionSettings.PANEL_TITLE, "仿宋转换设置",
                "r20 panel: explicit title text");

        // Two click regions are independent: detail never toggles master, while
        // the main icon toggles the master and opens the panel when enabling.
        settings.apply(ConversionSettings.KEY_FORMULA, "on");
        settings.apply(ConversionSettings.KEY_SELECTION, "on");
        boolean masterBefore = settings.enabled;
        checkEq(model.onDetailClick(), ToolbarEntryModel.Action.OPEN_DETAILS,
                "r20 toolbar: detail click opens panel");
        check(model.isDetailsOpen(), "r20 toolbar: panel state open");
        checkEq(settings.enabled, masterBefore, "r20 toolbar: detail click never toggles master");
        check(settings.formula && settings.selection,
                "r20 toolbar: detail click never changes formula/selection");
        checkEq(model.onMainClick(settings), ToolbarEntryModel.Action.TOGGLE_MASTER,
                "r20 toolbar: main click always toggles master");
        check(!settings.enabled, "r20 toolbar: main click switched master off");
        check(!model.isDetailsOpen(), "r20 toolbar: main click never leaves/opens details");
        check(settings.formula && settings.selection,
                "r20 toolbar: main click never changes formula/selection");
        checkEq(settings.masterLabel(), "仿宋 关", "r20 toolbar: main label shows off clearly");
        checkEq(settings.mainDescription(), "仿宋转换：关，点击切换",
                "r20 toolbar: main accessibility description off");
        checkEq(model.onDetailClick(), ToolbarEntryModel.Action.OPEN_DETAILS,
                "r20 toolbar: detail click still opens panel when master off");
        check(!settings.enabled, "r20 toolbar: detail click leaves master off");
        checkEq(model.onDetailClick(), ToolbarEntryModel.Action.NONE,
                "r20 toolbar: second detail click closes panel");
        check(!model.isDetailsOpen(), "r20 toolbar: panel closed again");

        checkEq(model.onMainClick(settings), ToolbarEntryModel.Action.OPEN_DETAILS,
                "r31 toolbar: main icon enables conversion and opens panel");
        check(settings.enabled, "r31 toolbar: main icon switched master on");
        check(model.isDetailsOpen(), "r31 toolbar: main icon leaves panel open");
        checkEq(model.onMainClick(settings), ToolbarEntryModel.Action.TOGGLE_MASTER,
                "r31 toolbar: second main icon click disables conversion");
        check(!settings.enabled, "r31 toolbar: second main icon click switched master off");
        check(!model.isDetailsOpen(), "r31 toolbar: disabling closes panel");

        // Panel rows show explicit state marks and keep the five required rows.
        String[] texts = settings.panelRowTexts();
        checkEq(texts.length, 5, "r20 panel: five display rows");
        check(texts[0].startsWith("总开关：") && (texts[0].endsWith("开") || texts[0].endsWith("关")),
                "r20 panel: master row shows explicit on/off text");
        check(texts[1].startsWith("自动停笔转换："), "r20 panel: auto row label");
        check(texts[2].startsWith("公式转换："), "r20 panel: formula row label");
        check(texts[3].startsWith("选区转换："), "r20 panel: selection row label");
        check(texts[4].startsWith("选区方式："), "r20 panel: preferred row label");
        check(texts[4].contains("\u25cf") && texts[4].contains("\u25cb"),
                "r20 panel: preferred row uses bullet marks");
        check(texts[4].contains("矩形") && texts[4].contains("套索"),
                "r20 panel: preferred row names rect and lasso");
        settings.setPreferred(ConversionSettings.TOOL_LASSO);
        check(settings.panelRowTexts()[4].contains("\u25cf 套索"),
                "r20 panel: lasso preference moves the filled bullet");
        check(settings.panelRowTexts()[4].contains("\u25cb 矩形"),
                "r20 panel: unselected rect shows hollow bullet");
        check(!settings.apply(ConversionSettings.KEY_PREFERRED, "circle"),
                "r20 panel: invalid preference value ignored");
        checkEq(settings.preferred, ConversionSettings.TOOL_LASSO,
                "r20 panel: invalid preference leaves value unchanged");

        // Clamped panel positioning: right of anchor when possible, clamped to
        // visible window when the anchor is near the bottom/right edge.
        int[] p1 = PanelLayout.position(0, 200, 68, 312, 520, 400,
                0, 0, 1688, 1688, 16, 16);
        checkEq(p1[0], 84, "r20 panel: placed right of vertical toolbar anchor");
        checkEq(p1[1], 200, "r20 panel: aligned to anchor top when room exists");
        check(PanelLayout.fullyVisible(p1[0], p1[1], 520, 400,
                        0, 0, 1688, 1688, 16),
                "r20 panel: normal position fully visible");

        int[] p2 = PanelLayout.position(0, 1600, 68, 1712, 520, 600,
                0, 0, 1688, 1688, 16, 16);
        check(PanelLayout.fullyVisible(p2[0], p2[1], 520, 600,
                        0, 0, 1688, 1688, 16),
                "r20 panel: bottom anchor clamps panel fully on screen");
        check(p2[1] + 600 <= 1688 - 16,
                "r20 panel: bottom clamp keeps panel inside visible height");
        check(p2[1] >= 16, "r20 panel: bottom clamp keeps panel below top margin");

        int[] p3 = PanelLayout.position(1620, 300, 1688, 412, 520, 400,
                0, 0, 1688, 1688, 16, 16);
        checkEq(p3[0], 1084, "r20 panel: falls back to left side near right edge");
        check(PanelLayout.fullyVisible(p3[0], p3[1], 520, 400,
                        0, 0, 1688, 1688, 16),
                "r20 panel: left fallback stays fully visible");

        int[] p4 = PanelLayout.position(0, 1500, 68, 1612, 520, 400,
                100, 50, 900, 700, 16, 16);
        check(PanelLayout.fullyVisible(p4[0], p4[1], 520, 400,
                        100, 50, 900, 700, 16),
                "r20 panel: custom visible frame clamps on all sides");
        check(p4[0] >= 116 && p4[1] >= 66,
                "r20 panel: custom frame respects margins");

        // Oversized panel is clamped to the area's top-left margin rather than
        // producing negative coordinates (module also caps measured width).
        int[] p5 = PanelLayout.position(0, 200, 68, 312, 2000, 100,
                0, 0, 1688, 1688, 16, 16);
        checkEq(p5[0], 16, "r20 panel: oversized width clamps to left margin");

        // Explicit vertical orientation matches the 12-arg overload.
        int[] pv = PanelLayout.position(0, 200, 68, 312, 520, 400,
                0, 0, 1688, 1688, 16, 16, false);
        checkEq(pv[0], p1[0], "horizontal-aware panel: vertical x matches 12-arg position");
        checkEq(pv[1], p1[1], "horizontal-aware panel: vertical y matches 12-arg position");

        // Horizontal toolbar docked at top: opens below anchor (anchorBottom + gap),
        // horizontally centered around anchor, never overlapping adjacent buttons.
        int[] hTop = PanelLayout.position(800, 0, 868, 64, 520, 400,
                0, 0, 1688, 1200, 16, 16, true);
        checkEq(hTop[0], 574, "horizontal panel: top toolbar centers x on anchor");
        checkEq(hTop[1], 80, "horizontal panel: top toolbar opens below anchor + gap");
        check(PanelLayout.fullyVisible(hTop[0], hTop[1], 520, 400,
                        0, 0, 1688, 1200, 16),
                "horizontal panel: top toolbar placement fully visible");
        check(hTop[1] >= 64 + 16,
                "horizontal panel: top toolbar placement does not overlap toolbar row");

        // Horizontal toolbar docked at bottom: flips above anchor (anchorTop - gap - h).
        int[] hBottom = PanelLayout.position(800, 1136, 868, 1200, 520, 400,
                0, 0, 1688, 1200, 16, 16, true);
        checkEq(hBottom[0], 574, "horizontal panel: bottom toolbar centers x on anchor");
        checkEq(hBottom[1], 720, "horizontal panel: bottom toolbar flips above anchor - gap - h");
        check(PanelLayout.fullyVisible(hBottom[0], hBottom[1], 520, 400,
                        0, 0, 1688, 1200, 16),
                "horizontal panel: bottom toolbar placement fully visible");
        check(hBottom[1] + 400 <= 1136 - 16,
                "horizontal panel: bottom toolbar placement does not overlap toolbar row");

        // Horizontal toolbar near left edge: clamps x to left margin.
        int[] hLeft = PanelLayout.position(20, 0, 88, 64, 520, 400,
                0, 0, 1688, 1200, 16, 16, true);
        checkEq(hLeft[0], 16, "horizontal panel: near left edge clamps to minX");
        checkEq(hLeft[1], 80, "horizontal panel: near left edge stays below anchor");
        check(PanelLayout.fullyVisible(hLeft[0], hLeft[1], 520, 400,
                        0, 0, 1688, 1200, 16),
                "horizontal panel: left-clamped placement fully visible");

        // Horizontal toolbar near right edge: clamps x to right margin.
        int[] hRight = PanelLayout.position(1600, 0, 1668, 64, 520, 400,
                0, 0, 1688, 1200, 16, 16, true);
        checkEq(hRight[0], 1152, "horizontal panel: near right edge clamps to maxX");
        checkEq(hRight[1], 80, "horizontal panel: near right edge stays below anchor");
        check(PanelLayout.fullyVisible(hRight[0], hRight[1], 520, 400,
                        0, 0, 1688, 1200, 16),
                "horizontal panel: right-clamped placement fully visible");

        // Multi-window / split-screen custom visible frame with bottom horizontal toolbar.
        int[] hSplit = PanelLayout.position(780, 620, 848, 684, 520, 400,
                100, 50, 900, 700, 16, 16, true);
        checkEq(hSplit[0], 364, "horizontal panel: split frame clamps x inside right margin");
        checkEq(hSplit[1], 204, "horizontal panel: split frame flips above bottom toolbar");
        check(PanelLayout.fullyVisible(hSplit[0], hSplit[1], 520, 400,
                        100, 50, 900, 700, 16),
                "horizontal panel: split frame placement fully visible");

        // Oversized panel on horizontal toolbar clamps to top-left margins safely.
        int[] hOver = PanelLayout.position(400, 0, 468, 64, 2000, 2000,
                100, 50, 900, 700, 16, 16, true);
        checkEq(hOver[0], 116, "horizontal panel: oversized width clamps to areaLeft + margin");
        checkEq(hOver[1], 66, "horizontal panel: oversized height clamps to areaTop + margin");

        testPopupRepositionAndToolbarSizeSync();
    }

    private static void testPopupRepositionAndToolbarSizeSync() {
        // ToolbarLayoutSpec.needsSizeUpdate boundary conditions.
        check(!ToolbarLayoutSpec.needsSizeUpdate(68, 64, 68, 64),
                "toolbar size sync: identical size needs no update");
        check(ToolbarLayoutSpec.needsSizeUpdate(68, 64, 60, 64),
                "toolbar size sync: width-only change triggers update");
        check(ToolbarLayoutSpec.needsSizeUpdate(68, 64, 68, 56),
                "toolbar size sync: height-only change triggers update");
        check(ToolbarLayoutSpec.needsSizeUpdate(68, 64, 102, 96),
                "toolbar size sync: density/DeX scale change triggers update");
        check(ToolbarLayoutSpec.needsSizeUpdate(-2, -2, 68, 64),
                "toolbar size sync: WRAP_CONTENT current size updates to positive target");
        check(ToolbarLayoutSpec.needsSizeUpdate(-1, 0, 68, 64),
                "toolbar size sync: MATCH_PARENT/0 current size updates to positive target");
        check(!ToolbarLayoutSpec.needsSizeUpdate(68, 64, 0, 64),
                "toolbar size sync: zero target width rejected");
        check(!ToolbarLayoutSpec.needsSizeUpdate(68, 64, 68, -2),
                "toolbar size sync: negative target height rejected");

        // PanelLayout.clampSize clamps oversized measured dimensions inside visible area.
        int[] clampedNormal = PanelLayout.clampSize(520, 400, 0, 0, 1688, 1200, 16);
        checkEq(clampedNormal[0], 520, "clampSize: normal width preserved");
        checkEq(clampedNormal[1], 400, "clampSize: normal height preserved");

        int[] clampedSplit = PanelLayout.clampSize(520, 480, 0, 0, 440, 360, 16);
        checkEq(clampedSplit[0], 408, "clampSize: split-screen shrinks width to area - 2*margin");
        checkEq(clampedSplit[1], 328, "clampSize: split-screen shrinks height to area - 2*margin");

        int[] clampedTiny = PanelLayout.clampSize(520, 480, 0, 0, 20, 20, 16);
        checkEq(clampedTiny[0], 1, "clampSize: degenerate area clamps width to >= 1");
        checkEq(clampedTiny[1], 1, "clampSize: degenerate area clamps height to >= 1");

        // PanelLayout.hasGeometryChanged detects uninitialized, position, and size deltas.
        check(PanelLayout.hasGeometryChanged(0, 0, 0, 0, 84, 200, 520, 400),
                "hasGeometryChanged: uninitialized previous size reports changed");
        check(!PanelLayout.hasGeometryChanged(84, 200, 520, 400, 84, 200, 520, 400),
                "hasGeometryChanged: identical rect reports unchanged");
        check(PanelLayout.hasGeometryChanged(84, 200, 520, 400, 90, 200, 520, 400),
                "hasGeometryChanged: x shift reports changed");
        check(PanelLayout.hasGeometryChanged(84, 200, 520, 400, 84, 240, 520, 400),
                "hasGeometryChanged: y shift reports changed");
        check(PanelLayout.hasGeometryChanged(84, 200, 520, 400, 84, 200, 408, 400),
                "hasGeometryChanged: width change reports changed");
        check(PanelLayout.hasGeometryChanged(84, 200, 520, 400, 84, 200, 520, 328),
                "hasGeometryChanged: height change reports changed");

        // PanelLayout.resolvePlacement: initial portrait vertical toolbar -> unchanged check.
        PanelLayout.Placement initial = PanelLayout.resolvePlacement(
                0, 200, 68, 312, 520, 400,
                0, 0, 1200, 1800, 16, 16, false,
                Integer.MIN_VALUE, Integer.MIN_VALUE, 0, 0);
        check(initial.changed, "resolvePlacement: initial placement marked changed");
        checkEq(initial.x, 84, "resolvePlacement: vertical toolbar x right of anchor");
        checkEq(initial.y, 200, "resolvePlacement: vertical toolbar y aligned to anchor");
        checkEq(initial.width, 520, "resolvePlacement: initial width");
        checkEq(initial.height, 400, "resolvePlacement: initial height");

        PanelLayout.Placement same = PanelLayout.resolvePlacement(
                0, 200, 68, 312, 520, 400,
                0, 0, 1200, 1800, 16, 16, false,
                initial.x, initial.y, initial.width, initial.height);
        check(!same.changed, "resolvePlacement: identical layout pass skips popup.update");

        // Rotation from vertical left toolbar to horizontal top toolbar in landscape.
        PanelLayout.Placement rotated = PanelLayout.resolvePlacement(
                800, 0, 868, 64, 520, 400,
                0, 0, 1800, 1000, 16, 16, true,
                initial.x, initial.y, initial.width, initial.height);
        check(rotated.changed, "resolvePlacement: orientation switch marked changed");
        checkEq(rotated.x, 574, "resolvePlacement: rotated horizontal toolbar centered x");
        checkEq(rotated.y, 80, "resolvePlacement: rotated horizontal toolbar below anchor");
        check(PanelLayout.fullyVisible(rotated.x, rotated.y, rotated.width, rotated.height,
                        0, 0, 1800, 1000, 16),
                "resolvePlacement: rotated panel stays fully visible");

        // Split-screen shrink: shrinks panel width/height and clamps inside smaller visible frame.
        PanelLayout.Placement split = PanelLayout.resolvePlacement(
                100, 50, 168, 114, 520, 480,
                100, 50, 500, 410, 16, 16, true,
                rotated.x, rotated.y, rotated.width, rotated.height);
        check(split.changed, "resolvePlacement: split-screen shrink marked changed");
        checkEq(split.width, 368, "resolvePlacement: split-screen clamps width to 400 - 32");
        checkEq(split.height, 328, "resolvePlacement: split-screen clamps height to 360 - 32");
        check(PanelLayout.fullyVisible(split.x, split.y, split.width, split.height,
                        100, 50, 500, 410, 16),
                "resolvePlacement: split-screen panel stays fully visible");

        // Anchor movement in DeX/multi-window without size change still repositions popup.
        PanelLayout.Placement moved = PanelLayout.resolvePlacement(
                1620, 360, 1688, 424, 520, 400,
                0, 0, 1688, 1200, 16, 16, false,
                initial.x, initial.y, initial.width, initial.height);
        check(moved.changed, "resolvePlacement: anchor move marked changed");
        checkEq(moved.x, 1084, "resolvePlacement: right-docked anchor flips panel to left");
        checkEq(moved.y, 360, "resolvePlacement: right-docked anchor tracks new y");
        check(PanelLayout.fullyVisible(moved.x, moved.y, moved.width, moved.height,
                        0, 0, 1688, 1200, 16),
                "resolvePlacement: moved anchor panel stays fully visible");
    }

    private static void testConversionPreferencePersistenceR20() {
        // off -> reload -> on must preserve auto/formula desired preferences
        // while master off keeps runtime auto/formula blocked.
        ConversionSettings settings = new ConversionSettings();
        check(settings.setAuto(true), "r20 prefs: auto preference on");
        check(settings.setFormula(true), "r20 prefs: formula preference on");
        check(settings.setSelection(true), "r20 prefs: selection preference on");
        check(settings.runtimeAutoEnabled(), "r20 prefs: auto runs while master on");
        check(settings.runtimeFormulaEnabled(), "r20 prefs: formula runs while master on");

        // Master off: runtime gates off, desired preferences stay intact.
        settings.setEnabled(false);
        boolean persistedEnabled = settings.enabled;
        boolean persistedAuto = settings.auto;
        boolean persistedFormula = settings.formula;
        boolean persistedSelection = settings.selection;
        check(!settings.conversionAllowed(), "r20 prefs: master off blocks conversion");
        check(!settings.runtimeAutoEnabled(), "r20 prefs: master off blocks runtime auto");
        check(!settings.runtimeFormulaEnabled(), "r20 prefs: master off blocks runtime formula");
        checkEq(settings.selectionModeKey(), SelectionMode.OFF,
                "r20 prefs: master off blocks selection mode");
        check(persistedAuto && persistedFormula && persistedSelection,
                "r20 prefs: master off persists desired auto/formula/selection");

        // Reload while master is still off: loadSettingsLocked semantics.
        ConversionSettings reloaded = new ConversionSettings();
        reloaded.enabled = persistedEnabled;
        reloaded.auto = persistedAuto;
        reloaded.formula = persistedFormula;
        reloaded.selection = persistedSelection;
        check(!reloaded.enabled, "r20 prefs: reload keeps master off");
        check(reloaded.auto && reloaded.formula && reloaded.selection,
                "r20 prefs: reload preserves auto/formula/selection preferences");
        check(!reloaded.conversionAllowed(), "r20 prefs: reloaded master off stays blocked");
        check(!reloaded.runtimeAutoEnabled(), "r20 prefs: reloaded master off blocks auto");
        check(!reloaded.runtimeFormulaEnabled(), "r20 prefs: reloaded master off blocks formula");
        checkEq(reloaded.selectionModeKey(), SelectionMode.OFF,
                "r20 prefs: reloaded master off blocks selection mode");

        // Re-enable master: desired auto/formula/selection come back.
        reloaded.setEnabled(true);
        check(reloaded.conversionAllowed(), "r20 prefs: master on allows conversion");
        check(reloaded.runtimeAutoEnabled(), "r20 prefs: master on restores runtime auto");
        check(reloaded.runtimeFormulaEnabled(), "r20 prefs: master on restores runtime formula");
        checkEq(reloaded.selectionModeKey(), SelectionMode.ON,
                "r20 prefs: master on restores selection mode");
    }

    private static void testSelectionEvidenceRulesV118() {
        // Regression for the invalid device attempt: stale coordinates selected
        // only 6 strokes and the reading had no CJK characters, so nothing may
        // be treated as a text line. Evidence rules must stay independent of any
        // particular page scroll position or sample text.
        List<Stroke> six = headingStrokes(2);
        checkEq(six.size(), 6, "v118 evidence: partial six-stroke fixture");
        List<List<Geom.Point>> sixPts = pointsOf(six);
        check(!SelectionMath.singleRowTextLine("", sixPts),
                "v118 evidence: empty reading keeps the math path");
        check(!SelectionMath.singleRowTextLine("lim", sixPts),
                "v118 evidence: latin-only reading keeps the math path");
        check(!SelectionMath.textDominantReading("", sixPts,
                        SelectionMath.analyze(sixPts).protect),
                "v118 evidence: empty reading is not text-dominant");

        // A full 19-stroke single-row CJK line is text; the same geometry with a
        // latin-only reading is not, so the rule follows the reading, not size.
        List<Stroke> full = new ArrayList<Stroke>();
        for (int c = 0; c < 5; c++) {
            float x = 100f + c * 90f;
            full.add(line("e" + c + "a", x, 100, x + 60, 100, 0xFF111111));
            full.add(line("e" + c + "b", x, 130, x + 60, 130, 0xFF111111));
            full.add(line("e" + c + "c", x + 20, 100, x + 20, 170, 0xFF111111));
        }
        full.add(line("enum", 40, 100, 70, 100, 0xFF111111));
        full.add(line("edot", 74, 130, 78, 134, 0xFF111111));
        full.add(line("etail", 560, 100, 600, 100, 0xFF111111));
        full.add(line("etail2", 560, 100, 560, 170, 0xFF111111));
        full.add(line("etail3", 560, 170, 600, 170, 0xFF111111));
        List<List<Geom.Point>> fullPts = pointsOf(full);
        check(SelectionMath.singleRowTextLine("二次极限", fullPts),
                "v118 evidence: same geometry with CJK reading is text");
        check(!SelectionMath.singleRowTextLine("lim x", fullPts),
                "v118 evidence: same geometry with latin reading is not text");
    }

    private static void testSelectionMixedAndTextV118() {
        // 1. Pure formula plus a separated connector glyph: the cluster converts,
        // the connector stays untouched (a real device case turned "和" into 2').
        ArrayList<Stroke> math = new ArrayList<Stroke>(nestedLimitStrokes());
        ArrayList<Stroke> withConnector = new ArrayList<Stroke>(math);
        withConnector.add(line("conn1", 700, 100, 740, 100, 0xFF111111));
        withConnector.add(line("conn2", 700, 100, 700, 150, 0xFF111111));
        withConnector.add(line("conn3", 700, 150, 740, 150, 0xFF111111));
        List<List<Geom.Point>> withConnectorPts = pointsOf(withConnector);
        SelectionMath.Structure connectorProbe = SelectionMath.analyze(withConnectorPts);
        boolean[] apart = SelectionMath.separatedOutside(withConnectorPts,
                connectorProbe.protect);
        int separated = 0;
        for (boolean b : apart) if (b) separated++;
        check(separated >= 3,
                "v118 mixed: connector glyph is spatially separated from the cluster");
        Fixture connFixture = new Fixture(withConnector);
        connFixture.recText = "li和";
        connFixture.recStart = new int[]{0, 4, 6};
        connFixture.recEnd = new int[]{3, 5, 8};
        connFixture.formulaEnabled = true;
        connFixture.latex = "\\lim_{x}";
        connFixture.formulaOverride = Arrays.asList(
                line("cf1", 100, 100, 160, 100, 0xFF111111),
                line("cf2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> connOut = connFixture.runSelectionGroup();
        check(connOut != null && "math-keep".equals(connOut.mode),
                "v118 mixed: formula plus connector is kept whole");
        check(connFixture.page.ops.isEmpty(),
                "v118 mixed: no partial write for a formula plus connector");

        // 2. Mostly-CJK reading with incidental bound strokes is text: a numbered
        // CJK heading must not be sent to HME.
        List<Stroke> heading = headingStrokes(8);
        heading.add(line("num", 40, 100, 70, 100, 0xFF333333));
        heading.add(line("dot", 74, 130, 78, 134, 0xFF333333));
        int n = heading.size();
        Fixture textFixture = new Fixture(heading);
        StringBuilder sb = new StringBuilder();
        textFixture.recStart = new int[n];
        textFixture.recEnd = new int[n];
        int glyphs = n - 2;
        int chars = glyphs / 3 + 2;
        textFixture.recStart = new int[chars];
        textFixture.recEnd = new int[chars];
        int at = 0;
        for (int c = 0; c < glyphs / 3; c++) {
            textFixture.recStart[at] = c * 3;
            textFixture.recEnd[at] = c * 3 + 2;
            sb.append('工');
            at++;
        }
        textFixture.recStart[at] = n - 2;
        textFixture.recEnd[at] = n - 2;
        sb.append('9');
        at++;
        textFixture.recStart[at] = n - 1;
        textFixture.recEnd[at] = n - 1;
        sb.append('.');
        textFixture.recText = sb.toString();
        textFixture.formulaEnabled = true;
        textFixture.latex = "9";
        Converter.SelectionOutcome<Stroke> textOut = textFixture.runSelectionGroup();
        boolean latexCalled = false;
        for (String c : textFixture.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(!latexCalled,
                "v118 text: mostly-CJK numbered heading never calls HME");
        check(textOut == null || !"formula".equals(textOut.mode),
                "v118 text: heading is not converted as a formula");
        check(SelectionMath.textDominantReading(sb.toString(), pointsOf(heading),
                        SelectionMath.analyze(pointsOf(heading)).protect),
                "v118 text: text-dominant reading detected for a CJK heading");
    }

    private static void testSelectionGroupContractV118() {
        // 1. Strong 2D math group: convertSelectionGroup handles it as a whole
        // and never returns a line-split plan. Per-line formula stays disabled.
        List<Stroke> math = nestedLimitStrokes();
        Fixture group = new Fixture(math);
        group.recText = "lim x";
        group.recStart = new int[]{0, 4};
        group.recEnd = new int[]{3, 5};
        group.formulaEnabled = true;
        group.latex = "\\lim_{x}";
        group.formulaOverride = Arrays.asList(
                line("g1", 100, 100, 160, 100, 0xFF111111),
                line("g2", 120, 100, 120, 140, 0xFF111111));
        Converter.SelectionOutcome<Stroke> groupOut = group.runSelectionGroup();
        check(groupOut != null && "formula".equals(groupOut.mode)
                        && groupOut.outcome.converted,
                "v118 group: strong 2D group converted as one whole formula");
        checkEq(groupOut.outcome.removed, math.size(),
                "v118 group: whole group removed in one transaction");

        // 2. Mixed: 2D cluster plus genuine neighbouring CJK text that lies
        // outside the cluster converts, cluster stays untouched.
        ArrayList<Stroke> mixed = new ArrayList<Stroke>(nestedLimitStrokes());
        mixed.add(line("t1", 500, 100, 530, 100, 0xFF111111));
        mixed.add(line("t2", 500, 100, 500, 150, 0xFF111111));
        mixed.add(line("t3", 500, 150, 530, 150, 0xFF111111));
        Fixture mixedGroup = new Fixture(mixed);
        // Math reads as non-CJK, the neighbour glyph reads as one CJK character.
        mixedGroup.recText = "li八";
        mixedGroup.recStart = new int[]{0, 4, 6};
        mixedGroup.recEnd = new int[]{3, 5, 8};
        mixedGroup.formulaEnabled = true;
        mixedGroup.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> mixedOut = mixedGroup.runSelectionGroup();
        check(mixedOut != null && "math-keep".equals(mixedOut.mode),
                "v118 group: mixed 2D math + independent text is kept whole");
        check(mixedGroup.page.ops.isEmpty(),
                "v118 group: mixed group writes nothing (conservative keep)");
        checkEq(mixedOut.kept.size(), mixed.size(),
                "v118 group: every stroke of a mixed group is preserved");

        // 3. Strong group whose HME result is not credible keeps every stroke,
        // even when the whole group spans two spatial rows.
        Fixture untrusted = new Fixture(nestedLimitStrokes());
        untrusted.recText = "lim x";
        untrusted.recStart = new int[]{0, 4};
        untrusted.recEnd = new int[]{3, 5};
        untrusted.formulaEnabled = true;
        untrusted.latex = "";
        Converter.SelectionOutcome<Stroke> untrustedOut = untrusted.runSelectionGroup();
        check(untrustedOut != null && "math-keep".equals(untrustedOut.mode),
                "v118 group: untrusted 2D group keeps everything");
        check(untrusted.page.ops.isEmpty(),
                "v118 group: no partial line formula is committed for an untrusted group");

        // 4. Coverage contract: every stroke of a line is either replaced or
        // kept; a line with unmapped / non-CJK strokes reports the rest as kept
        // instead of failing partial-coverage.
        List<Stroke> mixedLine = Arrays.asList(
                line("p1", 100, 100, 140, 100, 0xFF111111),
                line("p2", 100, 100, 100, 150, 0xFF111111),
                line("p3", 100, 150, 140, 150, 0xFF111111),
                line("p4", 180, 100, 200, 100, 0xFF111111),
                line("p5", 180, 100, 180, 150, 0xFF111111));
        Fixture cov = new Fixture(mixedLine);
        cov.recText = "工A";
        cov.recStart = new int[]{0, 3};
        cov.recEnd = new int[]{2, 4};
        Converter.SelectionOutcome<Stroke> covOut = cov.runSelection();
        check(covOut.outcome.converted, "v118 coverage: CJK converts beside non-CJK ink");
        checkEq(covOut.kept.size(), 2,
                "v118 coverage: non-CJK strokes are reported as kept");
        checkEq(covOut.kept.size() + covOut.outcome.removed, mixedLine.size(),
                "v118 coverage: kept + removed covers the whole line");

        // 5. Placement bound: a wide rendered formula is clamped inside the
        // selection bound and never extends to neighbouring ink.
        Geom.Box selBound = new Geom.Box(100f, 100f, 300f, 180f);
        Geom.Box ink = new Geom.Box(120f, 120f, 220f, 160f);
        Geom.Box fit = FormulaPlacement.fitWithin(800, 200, ink, selBound, 1000f, 1000f);
        check(fit != null && fit.left >= selBound.left && fit.right <= selBound.right
                        && fit.top >= selBound.top && fit.bottom <= selBound.bottom,
                "v118 placement: formula stays inside the selection bounding box");
        check(fit.width() >= ink.width(),
                "v118 placement: bounded formula is not over-squeezed below ink width");
    }

    private static void testSelectionSimpleFormulaV118() {
        // Real device: 5 strokes "x=1" inside a rectangle. HWR came back "X= 1";
        // no 2D geometry, but the relation token makes it a math candidate, so
        // HME must be attempted instead of "no CJK text in selection".
        List<Stroke> simple = Arrays.asList(
                line("x1", 100, 100, 130, 140, 0xFF222222),
                line("x2", 130, 100, 100, 140, 0xFF222222),
                line("eq1", 150, 110, 180, 110, 0xFF222222),
                line("eq2", 150, 140, 180, 140, 0xFF222222),
                line("one", 200, 100, 200, 150, 0xFF222222));
        Fixture f = new Fixture(simple);
        f.recText = "X= 1";
        f.recStart = new int[]{0, 1, 4};
        f.recEnd = new int[]{0, 3, 4};
        f.formulaEnabled = true;
        f.latex = "x=1";
        f.formulaOverride = Arrays.asList(
                line("fx1", 100, 100, 130, 140, 0xFF222222),
                line("fx2", 130, 100, 100, 140, 0xFF222222),
                line("feq", 150, 120, 180, 120, 0xFF222222),
                line("fone", 200, 100, 200, 150, 0xFF222222));
        Converter.SelectionOutcome<Stroke> out = f.runSelection();
        boolean latexCalled = false;
        for (String c : f.calls) if (c.startsWith("latex:")) latexCalled = true;
        check(latexCalled, "v118 simple formula: HME is attempted for x=1");
        check(out.outcome.converted && "formula".equals(out.mode),
                "v118 simple formula: single-line formula converts through HME");
        checkEq(out.outcome.removed, 5, "v118 simple formula: all five strokes replaced");

        // The same geometry with plain punctuation only (no math token) must not
        // spend an HME call: numbering/punctuation stays ordinary text.
        Fixture punct = new Fixture(Arrays.asList(
                line("p1", 100, 100, 130, 100, 0xFF222222),
                line("p2", 100, 130, 130, 130, 0xFF222222),
                line("p3", 100, 100, 100, 160, 0xFF222222),
                line("p4", 300, 100, 330, 100, 0xFF222222),
                line("p5", 300, 130, 330, 130, 0xFF222222)));
        punct.recText = "8、工";
        punct.recStart = new int[]{0, 2, 3};
        punct.recEnd = new int[]{1, 2, 4};
        punct.formulaEnabled = true;
        punct.latex = "8,";
        punct.runSelection();
        boolean punctLatex = false;
        for (String c : punct.calls) if (c.startsWith("latex:")) punctLatex = true;
        check(!punctLatex,
                "v118 simple formula: plain numbering/punctuation never calls HME");
    }

    private static void testSelectionOcrFallbackR21() {
        // Device r20: a 26-stroke single-row selection reached the line plan
        // with a 19-character non-CJK HWR reading and a different OCR count, so
        // OcrTextAligner rejected at ocr_count_mismatch and no text converted.
        // Build 26 glyph-like strokes over six CJK columns on one spatial row.
        int[] perChar = new int[]{5, 5, 4, 4, 4, 4};
        ArrayList<Stroke> line26 = new ArrayList<Stroke>();
        ArrayList<Geom.Box> charBoxes = new ArrayList<Geom.Box>();
        int idx = 0;
        for (int c = 0; c < perChar.length; c++) {
            float x0 = 100f + c * 90f;
            float y0 = 100f;
            float w = 60f;
            float h = 70f;
            line26.add(line("s" + (idx++), x0, y0, x0 + w, y0, 0xFF111111));
            line26.add(line("s" + (idx++), x0, y0 + h, x0 + w, y0 + h, 0xFF111111));
            line26.add(line("s" + (idx++), x0 + 15f, y0, x0 + 15f, y0 + h, 0xFF111111));
            line26.add(line("s" + (idx++), x0 + 45f, y0, x0 + 45f, y0 + h, 0xFF111111));
            if (perChar[c] == 5) {
                line26.add(line("s" + (idx++), x0 + 10f, y0, x0 + 30f, y0 + 20f,
                        0xFF111111));
            }
            charBoxes.add(new Geom.Box(x0, y0, x0 + w, y0 + h));
        }
        checkEq(line26.size(), 26, "r21 ocr: 26-stroke selection fixture");
        List<List<Geom.Point>> pts26 = pointsOf(line26);
        checkEq(SelectionMath.spatialRows(pts26), 1, "r21 ocr: fixture is one spatial row");
        SelectionMath.Structure probe26 = SelectionMath.analyze(pts26);
        check(!probe26.strong && probe26.boundCount == 0,
                "r21 ocr: fixture has no proven 2D math geometry");
        LineImage img26 = OcrLineRenderer.render(pts26);
        check(img26 != null, "r21 ocr: 26-stroke line renders");
        String ocrText = "数学公式测试";
        int n = ocrText.length();
        float[] cc = new float[n];
        float[] cm = new float[n];
        float[] cs = new float[n];
        float[] ce = new float[n];
        for (int i = 0; i < n; i++) {
            cc[i] = 0.95f;
            cm[i] = 0.85f;
            Geom.Box b = charBoxes.get(i);
            cs[i] = img26.projectX(b.left);
            ce[i] = img26.projectX(b.right);
        }
        OcrResult ocr = new OcrResult(ocrText, 0.95f, cc, cm, cs, ce);
        FakeOcrClient client = new FakeOcrClient();
        client.response = OcrResponse.ok(ocr);
        final ArrayList<String> fallbackEvents = new ArrayList<String>();
        OcrTextRefiner<Stroke> refiner = new OcrTextRefiner<Stroke>(client,
                new OcrTextRefiner.Listener() {
                    @Override public void onOcrResult(boolean applied, String reason,
                            int changed, long elapsedMs) {
                        fallbackEvents.add("result:" + applied + ":" + reason + ":" + changed);
                    }
                    @Override public void onOcrSpatialFallback(boolean accepted,
                            String category, int chars) {
                        fallbackEvents.add("fallback:" + accepted + ":" + category + ":" + chars);
                    }
                });
        String hwrText = "abcdefghijklmnopqrs";
        Fixture f = new Fixture(line26);
        f.recText = hwrText;
        f.recStart = new int[hwrText.length()];
        f.recEnd = new int[hwrText.length()];
        for (int i = 0; i < hwrText.length(); i++) {
            f.recStart[i] = i % line26.size();
            f.recEnd[i] = i % line26.size();
        }
        f.formulaEnabled = true;
        f.latex = "";
        f.textRefiner = refiner;
        Converter.SelectionOutcome<Stroke> out = f.runSelection(true, true);
        checkEq(client.calls, 1, "r21 ocr: OCR called once for the selection line");
        check(fallbackEvents.contains("fallback:true:accepted:6"),
                "r21 ocr: spatial fallback accepts confident single-row CJK");
        check(out.outcome.converted, "r21 ocr: 26-stroke selection converts");
        checkEq(out.mode, "text", "r21 ocr: conversion uses the existing text plan");
        checkEq(out.outcome.removed, 26, "r21 ocr: every selected stroke replaced once");
        checkEq(out.kept.size(), 0, "r21 ocr: no kept strokes when full map is proven");
        checkEq(out.kept.size() + out.outcome.removed, line26.size(),
                "r21 ocr: coverage complete");
        checkEq(f.page.objects.size(), out.outcome.added, "r21 ocr: page holds new glyph strokes");
        checkEq(f.page.ops.size(), out.outcome.added + line26.size(),
                "r21 ocr: single replacement transaction operations");
        boolean seenRemove = false;
        boolean appendFirst = true;
        for (String op : f.page.ops) {
            if (op.startsWith("remove:")) seenRemove = true;
            else if (op.startsWith("append:") && seenRemove) appendFirst = false;
        }
        check(appendFirst, "r21 ocr: append-first transaction order");
        checkEq(f.selectionObserverEvents.size(), 2, "r21 ocr: one commit callback pair");
        check(f.selectionObserverEvents.get(0).startsWith("before:")
                        && "committed".equals(f.selectionObserverEvents.get(1)),
                "r21 ocr: observer sees one transaction commit");
        // One undo (same Replacement path) restores all original strokes.
        ArrayList<Stroke> added = new ArrayList<Stroke>(f.page.objects);
        Replacement.Result<Stroke> undo = Replacement.replace(added, line26, f.page, null);
        check(undo.ok && f.page.sameElements(line26),
                "r21 ocr: one undo restores all original strokes");

        // Ambiguous OCR spatial mapping: a stroke center falls inside the
        // expanded intervals of two adjacent characters -> keep ink untouched.
        Stroke glyphA = new Stroke("ga", Arrays.asList(
                new Geom.Point(100f, 100f), new Geom.Point(160f, 100f),
                new Geom.Point(160f, 170f), new Geom.Point(100f, 170f)), 0xFF111111);
        Stroke glyphB = new Stroke("gb", Arrays.asList(
                new Geom.Point(250f, 100f), new Geom.Point(310f, 100f),
                new Geom.Point(310f, 170f), new Geom.Point(250f, 170f)), 0xFF111111);
        List<Stroke> ambiguous = Arrays.asList(glyphA, glyphB);
        List<List<Geom.Point>> ambPts = pointsOf(ambiguous);
        LineImage ambImg = OcrLineRenderer.render(ambPts);
        check(ambImg != null, "r21 ocr: ambiguous fixture renders");
        float centerA = ambImg.projectX(Geom.bbox(ambPts.get(0)).centerX());
        float centerB = ambImg.projectX(Geom.bbox(ambPts.get(1)).centerX());
        OcrResult ambOcr = new OcrResult("中文", 0.95f,
                new float[]{0.95f, 0.95f}, new float[]{0.85f, 0.85f},
                new float[]{centerA - 0.03f, centerB},
                new float[]{centerB, centerB + 0.03f});
        FakeOcrClient ambClient = new FakeOcrClient();
        ambClient.response = OcrResponse.ok(ambOcr);
        final ArrayList<String> ambEvents = new ArrayList<String>();
        OcrTextRefiner<Stroke> ambRefiner = new OcrTextRefiner<Stroke>(ambClient,
                new OcrTextRefiner.Listener() {
                    @Override public void onOcrResult(boolean applied, String reason,
                            int changed, long elapsedMs) {
                        ambEvents.add("result:" + applied + ":" + reason);
                    }
                    @Override public void onOcrSpatialFallback(boolean accepted,
                            String category, int chars) {
                        ambEvents.add("fallback:" + accepted + ":" + category);
                    }
                });
        Fixture fa = new Fixture(ambiguous);
        fa.recText = "abc";
        fa.recStart = new int[]{0, 0, 1};
        fa.recEnd = new int[]{0, 0, 1};
        fa.formulaEnabled = true;
        fa.latex = "";
        fa.textRefiner = ambRefiner;
        Converter.SelectionOutcome<Stroke> ambOut = fa.runSelection();
        check(ambEvents.contains("fallback:false:mapping_ambiguous"),
                "r21 ocr: ambiguous spatial mapping is rejected by category");
        check(!ambOut.outcome.converted, "r21 ocr: ambiguous mapping keeps ink");
        checkEq(ambOut.kept.size(), ambiguous.size(),
                "r21 ocr: ambiguous mapping reports all strokes kept");
        check(fa.page.ops.isEmpty() && fa.page.sameElements(ambiguous),
                "r21 ocr: ambiguous mapping never mutates the page");

        // Multi-row ink is never repartitioned by the single-row fallback.
        List<Stroke> twoRows = Arrays.asList(
                line("r1", 100, 100, 160, 100, 0xFF111111),
                line("r2", 100, 300, 160, 300, 0xFF111111));
        List<List<Geom.Point>> rowPts = pointsOf(twoRows);
        LineImage rowImg = OcrLineRenderer.render(rowPts);
        OcrResult rowOcr = new OcrResult("中", 0.95f, new float[]{0.95f},
                new float[]{0.85f}, new float[]{0.40f}, new float[]{0.60f});
        Converter.Recognition rowHwr = hwr("a", new int[]{0}, new int[]{0});
        OcrTextAligner.Result rowRes = OcrTextAligner.align(rowHwr, rowPts,
                OcrResponse.ok(rowOcr), rowImg);
        check(!rowRes.applied && rowRes.fallbackAttempted
                        && "not_single_row".equals(rowRes.fallbackCategory),
                "r21 ocr: multi-row selection rejects spatial fallback");
    }

    private static void testSelectionOcrNarrowPeakFallback() {
        // 1. 26-stroke multi-character line with realistic 1-timestep CTC peaks
        // (matching PP-OCRv5 48px height / stride-8 output) and left-right
        // outer radical strokes that previously triggered mapping_uncovered.
        int[] perChar = new int[]{5, 5, 4, 4, 4, 4};
        ArrayList<Stroke> line26 = new ArrayList<Stroke>();
        ArrayList<Geom.Box> charBoxes = new ArrayList<Geom.Box>();
        int idx = 0;
        for (int c = 0; c < perChar.length; c++) {
            float x0 = 100f + c * 90f;
            float y0 = 100f;
            float w = 60f;
            float h = 70f;
            // Outer left radical stroke, outer right radical stroke, and inner strokes.
            line26.add(line("np" + (idx++), x0, y0, x0, y0 + h, 0xFF111111));
            line26.add(line("np" + (idx++), x0 + 18f, y0, x0 + 18f, y0 + h, 0xFF111111));
            line26.add(line("np" + (idx++), x0, y0 + h * 0.5f, x0 + w, y0 + h * 0.5f, 0xFF111111));
            line26.add(line("np" + (idx++), x0 + w, y0, x0 + w, y0 + h, 0xFF111111));
            if (perChar[c] == 5) {
                line26.add(line("np" + (idx++), x0 + 42f, y0, x0 + 42f, y0 + h, 0xFF111111));
            }
            charBoxes.add(new Geom.Box(x0, y0, x0 + w, y0 + h));
        }
        checkEq(line26.size(), 26, "narrow-peak ocr: 26-stroke fixture");
        List<List<Geom.Point>> pts26 = pointsOf(line26);
        LineImage img26 = OcrLineRenderer.render(pts26);
        check(img26 != null, "narrow-peak ocr: 26-stroke line renders");
        int resized26 = OcrPreprocessor.resizedWidth(img26.width, img26.height);
        int padded26 = OcrPreprocessor.paddedWidth(resized26);
        int steps26 = Math.max(8, padded26 / 8);
        String targetText = "数学公式测试";
        int n = targetText.length();
        float[] cc = new float[n];
        float[] cm = new float[n];
        float[] cs = new float[n];
        float[] ce = new float[n];
        for (int i = 0; i < n; i++) {
            cc[i] = 0.96f;
            cm[i] = 0.88f;
            float cx = img26.projectX(charBoxes.get(i).centerX());
            int step = Math.max(0, Math.min(steps26 - 1, (int) Math.floor(cx * steps26)));
            cs[i] = step / (float) steps26;
            ce[i] = (step + 1f) / (float) steps26;
        }
        OcrResult narrowOcr = new OcrResult(targetText, 0.96f, cc, cm, cs, ce);
        String hwrGarbage = "abcdefghijklmnopqrs";
        int[] hwrStart = new int[hwrGarbage.length()];
        int[] hwrEnd = new int[hwrGarbage.length()];
        for (int i = 0; i < hwrGarbage.length(); i++) {
            hwrStart[i] = i % line26.size();
            hwrEnd[i] = i % line26.size();
        }
        Converter.Recognition badHwr = hwr(hwrGarbage, hwrStart, hwrEnd);
        OcrTextAligner.Result directRes = OcrTextAligner.align(
                badHwr, pts26, OcrResponse.ok(narrowOcr), img26);
        check(directRes.applied && directRes.fallbackAttempted && directRes.fallbackAccepted,
                "narrow-peak ocr: 26-stroke 1-step CTC peaks accepted by spatialFallback");
        checkEq(directRes.fallbackCategory, "accepted",
                "narrow-peak ocr: 26-stroke fallback category is accepted");
        checkEq(directRes.recognition.text, targetText,
                "narrow-peak ocr: 26-stroke fallback text matches target CJK");
        checkEq(directRes.recognition.start[0], 0, "narrow-peak ocr: char 0 starts at stroke 0");
        checkEq(directRes.recognition.end[0], 4, "narrow-peak ocr: char 0 ends at stroke 4");
        checkEq(directRes.recognition.start[5], 22, "narrow-peak ocr: char 5 starts at stroke 22");
        checkEq(directRes.recognition.end[5], 25, "narrow-peak ocr: char 5 ends at stroke 25");

        // End-to-end conversion through Fixture with 1-timestep narrow peaks.
        FakeOcrClient client26 = new FakeOcrClient();
        client26.response = OcrResponse.ok(narrowOcr);
        Fixture f26 = new Fixture(line26);
        f26.recText = hwrGarbage;
        f26.recStart = hwrStart;
        f26.recEnd = hwrEnd;
        f26.formulaEnabled = true;
        f26.latex = "";
        f26.textRefiner = new OcrTextRefiner<Stroke>(client26, null);
        Converter.SelectionOutcome<Stroke> out26 = f26.runSelection(true, true);
        check(out26.outcome.converted && "text".equals(out26.mode),
                "narrow-peak ocr: 26-stroke selection converts to text");
        checkEq(out26.outcome.removed, 26,
                "narrow-peak ocr: all 26 strokes replaced end-to-end");

        // 2. Single-character multi-stroke narrow-peak case: outer left/right
        // strokes must be covered via lineHeight-based outer half-width.
        List<Stroke> singleChar = Arrays.asList(
                line("sc0", 100f, 100f, 100f, 170f, 0xFF111111),
                line("sc1", 100f, 100f, 125f, 100f, 0xFF111111),
                line("sc2", 125f, 100f, 125f, 170f, 0xFF111111),
                line("sc3", 140f, 100f, 140f, 170f, 0xFF111111),
                line("sc4", 165f, 100f, 165f, 170f, 0xFF111111));
        List<List<Geom.Point>> singlePts = pointsOf(singleChar);
        LineImage singleImg = OcrLineRenderer.render(singlePts);
        check(singleImg != null, "narrow-peak ocr: single char renders");
        int singleSteps = Math.max(4,
                OcrPreprocessor.paddedWidth(
                        OcrPreprocessor.resizedWidth(singleImg.width, singleImg.height)) / 8);
        float singleCx = singleImg.projectX(132.5f);
        int singleStep = Math.max(0,
                Math.min(singleSteps - 1, (int) Math.floor(singleCx * singleSteps)));
        OcrResult singleOcr = new OcrResult("明", 0.95f,
                new float[]{0.95f}, new float[]{0.85f},
                new float[]{singleStep / (float) singleSteps},
                new float[]{(singleStep + 1f) / (float) singleSteps});
        Converter.Recognition singleHwr = hwr("ab", new int[]{0, 2}, new int[]{1, 4});
        OcrTextAligner.Result singleRes = OcrTextAligner.align(
                singleHwr, singlePts, OcrResponse.ok(singleOcr), singleImg);
        check(singleRes.applied && singleRes.fallbackAttempted && singleRes.fallbackAccepted
                        && "accepted".equals(singleRes.fallbackCategory),
                "narrow-peak ocr: single multi-stroke char accepted with 1-step peak");
        checkEq(singleRes.recognition.text, "明",
                "narrow-peak ocr: single char text matches");
        checkEq(singleRes.recognition.start[0], 0, "narrow-peak ocr: single char start=0");
        checkEq(singleRes.recognition.end[0], 4, "narrow-peak ocr: single char end=4");

        // 3. First and last characters with wide outer radicals and 1-2 timestep peaks.
        ArrayList<Stroke> edgeWide = new ArrayList<Stroke>();
        // Char 0 ("明"): wide [80..160], center 120
        edgeWide.add(line("ew0", 80f, 100f, 80f, 170f, 0xFF111111));
        edgeWide.add(line("ew1", 105f, 100f, 105f, 170f, 0xFF111111));
        edgeWide.add(line("ew2", 135f, 100f, 135f, 170f, 0xFF111111));
        edgeWide.add(line("ew3", 160f, 100f, 160f, 170f, 0xFF111111));
        // Char 1 ("清"): [195..255], center 225
        edgeWide.add(line("ew4", 195f, 100f, 195f, 170f, 0xFF111111));
        edgeWide.add(line("ew5", 225f, 100f, 225f, 170f, 0xFF111111));
        edgeWide.add(line("ew6", 255f, 100f, 255f, 170f, 0xFF111111));
        // Char 2 ("河"): wide [290..370], center 330
        edgeWide.add(line("ew7", 290f, 100f, 290f, 170f, 0xFF111111));
        edgeWide.add(line("ew8", 320f, 100f, 320f, 170f, 0xFF111111));
        edgeWide.add(line("ew9", 345f, 100f, 345f, 170f, 0xFF111111));
        edgeWide.add(line("ew10", 370f, 100f, 370f, 170f, 0xFF111111));
        List<List<Geom.Point>> edgePts = pointsOf(edgeWide);
        LineImage edgeImg = OcrLineRenderer.render(edgePts);
        check(edgeImg != null, "narrow-peak ocr: edge-wide line renders");
        int edgeSteps = Math.max(8,
                OcrPreprocessor.paddedWidth(
                        OcrPreprocessor.resizedWidth(edgeImg.width, edgeImg.height)) / 8);
        float[] edgeCenters = new float[]{120f, 225f, 330f};
        float[] edgeS = new float[3];
        float[] edgeE = new float[3];
        for (int i = 0; i < 3; i++) {
            float cx = edgeImg.projectX(edgeCenters[i]);
            int st = Math.max(0, Math.min(edgeSteps - 2, (int) Math.floor(cx * edgeSteps)));
            edgeS[i] = st / (float) edgeSteps;
            edgeE[i] = (st + (i == 1 ? 2f : 1f)) / (float) edgeSteps;
        }
        OcrResult edgeOcr = new OcrResult("明清河", 0.95f,
                new float[]{0.95f, 0.95f, 0.95f}, new float[]{0.85f, 0.85f, 0.85f},
                edgeS, edgeE);
        Converter.Recognition edgeHwr = hwr("xyz12", new int[]{0, 2, 4, 6, 8},
                new int[]{1, 3, 5, 7, 10});
        OcrTextAligner.Result edgeRes = OcrTextAligner.align(
                edgeHwr, edgePts, OcrResponse.ok(edgeOcr), edgeImg);
        check(edgeRes.applied && edgeRes.fallbackAttempted && edgeRes.fallbackAccepted
                        && "accepted".equals(edgeRes.fallbackCategory),
                "narrow-peak ocr: wide outer radicals at line edges accepted");
        checkEq(edgeRes.recognition.text, "明清河",
                "narrow-peak ocr: edge-wide line text matches");
        checkEq(edgeRes.recognition.start[0], 0, "narrow-peak ocr: edge char 0 start=0");
        checkEq(edgeRes.recognition.end[0], 3, "narrow-peak ocr: edge char 0 end=3");
        checkEq(edgeRes.recognition.start[2], 7, "narrow-peak ocr: edge char 2 start=7");
        checkEq(edgeRes.recognition.end[2], 10, "narrow-peak ocr: edge char 2 end=10");

        // 4a. Negative: narrow peaks with cross-character interleaved strokes -> rejected.
        List<Stroke> interleaved = Arrays.asList(
                line("il0", 100f, 100f, 100f, 170f, 0xFF111111), // char 0
                line("il1", 210f, 100f, 210f, 170f, 0xFF111111), // char 1
                line("il2", 150f, 100f, 150f, 170f, 0xFF111111), // char 0 (interleaved!)
                line("il3", 260f, 100f, 260f, 170f, 0xFF111111)); // char 1
        List<List<Geom.Point>> ilPts = pointsOf(interleaved);
        LineImage ilImg = OcrLineRenderer.render(ilPts);
        int ilSteps = Math.max(8,
                OcrPreprocessor.paddedWidth(
                        OcrPreprocessor.resizedWidth(ilImg.width, ilImg.height)) / 8);
        int ilS0 = Math.max(0, Math.min(ilSteps - 1,
                (int) Math.floor(ilImg.projectX(125f) * ilSteps)));
        int ilS1 = Math.max(0, Math.min(ilSteps - 1,
                (int) Math.floor(ilImg.projectX(235f) * ilSteps)));
        OcrResult ilOcr = new OcrResult("中文", 0.95f,
                new float[]{0.95f, 0.95f}, new float[]{0.85f, 0.85f},
                new float[]{ilS0 / (float) ilSteps, ilS1 / (float) ilSteps},
                new float[]{(ilS0 + 1f) / (float) ilSteps, (ilS1 + 1f) / (float) ilSteps});
        Converter.Recognition ilHwr = hwr("abc", new int[]{0, 1, 2}, new int[]{0, 1, 3});
        OcrTextAligner.Result ilRes = OcrTextAligner.align(
                ilHwr, ilPts, OcrResponse.ok(ilOcr), ilImg);
        check(!ilRes.applied && ilRes.fallbackAttempted && !ilRes.fallbackAccepted
                        && "mapping_noncontiguous".equals(ilRes.fallbackCategory),
                "narrow-peak ocr: interleaved strokes rejected as mapping_noncontiguous");
        FakeOcrClient ilClient = new FakeOcrClient();
        ilClient.response = OcrResponse.ok(ilOcr);
        Fixture fIl = new Fixture(interleaved);
        fIl.recText = "abc";
        fIl.recStart = new int[]{0, 1, 2};
        fIl.recEnd = new int[]{0, 1, 3};
        fIl.formulaEnabled = true;
        fIl.latex = "";
        fIl.textRefiner = new OcrTextRefiner<Stroke>(ilClient, null);
        Converter.SelectionOutcome<Stroke> ilOut = fIl.runSelection();
        check(!ilOut.outcome.converted && fIl.page.ops.isEmpty()
                        && fIl.page.sameElements(interleaved),
                "narrow-peak ocr: interleaved strokes leave original ink untouched");

        // 4b. Negative: narrow peaks with reversed character stroke order -> mapping_order.
        List<Stroke> reversed = Arrays.asList(
                line("rv0", 210f, 100f, 210f, 170f, 0xFF111111), // char 1 first
                line("rv1", 260f, 100f, 260f, 170f, 0xFF111111), // char 1
                line("rv2", 100f, 100f, 100f, 170f, 0xFF111111), // char 0 second
                line("rv3", 150f, 100f, 150f, 170f, 0xFF111111)); // char 0
        List<List<Geom.Point>> rvPts = pointsOf(reversed);
        LineImage rvImg = OcrLineRenderer.render(rvPts);
        OcrTextAligner.Result rvRes = OcrTextAligner.align(
                ilHwr, rvPts, OcrResponse.ok(ilOcr), rvImg);
        check(!rvRes.applied && rvRes.fallbackAttempted && !rvRes.fallbackAccepted
                        && "mapping_order".equals(rvRes.fallbackCategory),
                "narrow-peak ocr: reversed character order rejected as mapping_order");

        // 4c. Negative: narrow peaks with an isolated distant stroke -> mapping_uncovered.
        List<Stroke> withDistant = Arrays.asList(
                line("ds0", 100f, 100f, 100f, 170f, 0xFF111111),
                line("ds1", 150f, 100f, 150f, 170f, 0xFF111111),
                line("ds2", 210f, 100f, 210f, 170f, 0xFF111111),
                line("ds3", 260f, 100f, 260f, 170f, 0xFF111111),
                line("dsFar", 480f, 100f, 490f, 170f, 0xFF111111));
        List<List<Geom.Point>> dsPts = pointsOf(withDistant);
        LineImage dsImg = OcrLineRenderer.render(dsPts);
        int dsSteps = Math.max(8,
                OcrPreprocessor.paddedWidth(
                        OcrPreprocessor.resizedWidth(dsImg.width, dsImg.height)) / 8);
        int dsS0 = Math.max(0, Math.min(dsSteps - 1,
                (int) Math.floor(dsImg.projectX(125f) * dsSteps)));
        int dsS1 = Math.max(0, Math.min(dsSteps - 1,
                (int) Math.floor(dsImg.projectX(235f) * dsSteps)));
        OcrResult dsOcr = new OcrResult("中文", 0.95f,
                new float[]{0.95f, 0.95f}, new float[]{0.85f, 0.85f},
                new float[]{dsS0 / (float) dsSteps, dsS1 / (float) dsSteps},
                new float[]{(dsS0 + 1f) / (float) dsSteps, (dsS1 + 1f) / (float) dsSteps});
        Converter.Recognition dsHwr = hwr("abc", new int[]{0, 2, 4}, new int[]{1, 3, 4});
        OcrTextAligner.Result dsRes = OcrTextAligner.align(
                dsHwr, dsPts, OcrResponse.ok(dsOcr), dsImg);
        check(!dsRes.applied && dsRes.fallbackAttempted && !dsRes.fallbackAccepted
                        && "mapping_uncovered".equals(dsRes.fallbackCategory),
                "narrow-peak ocr: isolated distant stroke rejected as mapping_uncovered");
        FakeOcrClient dsClient = new FakeOcrClient();
        dsClient.response = OcrResponse.ok(dsOcr);
        Fixture fDs = new Fixture(withDistant);
        fDs.recText = "abc";
        fDs.recStart = new int[]{0, 2, 4};
        fDs.recEnd = new int[]{1, 3, 4};
        fDs.formulaEnabled = true;
        fDs.latex = "";
        fDs.textRefiner = new OcrTextRefiner<Stroke>(dsClient, null);
        Converter.SelectionOutcome<Stroke> dsOut = fDs.runSelection();
        check(!dsOut.outcome.converted && fDs.page.ops.isEmpty()
                        && fDs.page.sameElements(withDistant),
                "narrow-peak ocr: isolated distant stroke leaves original ink untouched");

        // 4d. Negative: narrow peaks with a stroke centered on the midpoint boundary
        // between two characters -> mapping_ambiguous.
        List<Stroke> midAmbig = Arrays.asList(
                line("ma0", 100f, 100f, 150f, 170f, 0xFF111111), // center 125
                line("ma1", 180f, 100f, 180f, 170f, 0xFF111111), // center 180 (midpoint of 125 & 235)
                line("ma2", 210f, 100f, 260f, 170f, 0xFF111111)); // center 235
        List<List<Geom.Point>> maPts = pointsOf(midAmbig);
        LineImage maImg = OcrLineRenderer.render(maPts);
        float maC0 = maImg.projectX(125f);
        float maC1 = maImg.projectX(235f);
        float halfStep = 0.01f;
        OcrResult maOcr = new OcrResult("中文", 0.95f,
                new float[]{0.95f, 0.95f}, new float[]{0.85f, 0.85f},
                new float[]{maC0 - halfStep, maC1 - halfStep},
                new float[]{maC0 + halfStep, maC1 + halfStep});
        Converter.Recognition maHwr = hwr("abc", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        OcrTextAligner.Result maRes = OcrTextAligner.align(
                maHwr, maPts, OcrResponse.ok(maOcr), maImg);
        check(!maRes.applied && maRes.fallbackAttempted && !maRes.fallbackAccepted
                        && "mapping_ambiguous".equals(maRes.fallbackCategory),
                "narrow-peak ocr: midpoint boundary stroke rejected as mapping_ambiguous");
    }

    private static void testSelectionFormulaFallbackR21() {
        List<Stroke> simple = Arrays.asList(
                line("x1", 100, 100, 130, 140, 0xFF222222),
                line("x2", 130, 100, 100, 140, 0xFF222222),
                line("eq1", 150, 110, 180, 110, 0xFF222222),
                line("eq2", 150, 140, 180, 140, 0xFF222222),
                line("one", 200, 100, 200, 150, 0xFF222222));

        // HME null on an unproven single-row selection must fall through to the
        // text plan, never unconditionally return math-keep.
        Fixture f = new Fixture(simple);
        f.recText = "X=1";
        f.recStart = new int[]{0, 1, 4};
        f.recEnd = new int[]{0, 3, 4};
        f.formulaEnabled = true;
        f.latex = "";
        Converter.SelectionOutcome<Stroke> out = f.runSelection();
        check(!out.outcome.converted, "r21 formula: null HME keeps ink via text plan");
        check(!"math-keep".equals(out.mode),
                "r21 formula: null HME on unproven single row is not math-keep");
        checkEq(out.kept.size(), simple.size(),
                "r21 formula: unproven fallthrough keeps every stroke");
        check(f.page.ops.isEmpty(), "r21 formula: unproven fallthrough does not touch page");
        int latexCalls = 0;
        for (String c : f.calls) if (c.startsWith("latex:")) latexCalls++;
        checkEq(latexCalls, 1, "r21 formula: HME is not attempted twice after fallthrough");
        check(f.formulaDecisions.contains("line:false:not-credible"),
                "r21 formula: null reason logged as bounded category");

        // Gate-rejected HME on the same unproven single row also falls through.
        Fixture g = new Fixture(simple);
        g.recText = "X=1";
        g.recStart = new int[]{0, 1, 4};
        g.recEnd = new int[]{0, 3, 4};
        g.formulaEnabled = true;
        g.latex = "x=";
        Converter.SelectionOutcome<Stroke> gOut = g.runSelection();
        check(!"math-keep".equals(gOut.mode),
                "r21 formula: untrusted HME on unproven single row is not math-keep");
        check(g.formulaDecisions.contains("line:false:gate-rejected"),
                "r21 formula: gate rejection reason logged");
        check(g.page.ops.isEmpty(), "r21 formula: gate rejection keeps page unchanged");

        // Credible simple HME result without a backslash command and without
        // 2D geometry converts when the HWR reading carries a math token.
        List<List<Geom.Point>> simplePts = pointsOf(simple);
        check(!SelectionMath.hasLatexCommand("x=1"),
                "r21 formula: simple x=1 has no LaTeX command");
        check(!SelectionMath.hasTwoDimensionalStructure(simplePts),
                "r21 formula: simple x=1 has no stacked geometry");
        check(!SelectionMath.analyze(simplePts).strong,
                "r21 formula: simple x=1 geometry is unproven");
        Fixture h = new Fixture(simple);
        h.recText = "X=1";
        h.recStart = new int[]{0, 1, 4};
        h.recEnd = new int[]{0, 3, 4};
        h.formulaEnabled = true;
        h.latex = "x=1";
        h.formulaOverride = Arrays.asList(
                line("fx1", 100, 100, 130, 140, 0xFF222222),
                line("fx2", 130, 100, 100, 140, 0xFF222222));
        Converter.SelectionOutcome<Stroke> hOut = h.runSelection();
        check(hOut.outcome.converted && "formula".equals(hOut.mode),
                "r21 formula: credible simple HME result converts without command/stack");
        checkEq(hOut.outcome.removed, simple.size(),
                "r21 formula: simple HME replaces all selected strokes");
        check(h.formulaDecisions.contains("line:true:ok"),
                "r21 formula: accepted decision logged");

        // Strong 2D formula group and mixed math/text group still keep whole.
        List<Stroke> nested = nestedLimitSelection(2);
        Fixture strong = new Fixture(nested);
        strong.recText = "lim x";
        strong.recStart = new int[]{0, 4};
        strong.recEnd = new int[]{3, 7};
        strong.formulaEnabled = true;
        strong.latex = "";
        Converter.SelectionOutcome<Stroke> strongOut = strong.runSelectionGroup();
        check(strongOut != null && "math-keep".equals(strongOut.mode),
                "r21 formula: strong 2D group with untrusted HME stays math-keep");
        checkEq(strongOut.kept.size(), nested.size(),
                "r21 formula: strong 2D group keeps every stroke");
        check(strong.page.ops.isEmpty(), "r21 formula: strong 2D group does not touch page");

        ArrayList<Stroke> mixed = new ArrayList<Stroke>(nestedLimitSelection(2));
        mixed.add(line("conn1", 700, 100, 740, 100, 0xFF111111));
        mixed.add(line("conn2", 700, 100, 700, 150, 0xFF111111));
        mixed.add(line("conn3", 700, 150, 740, 150, 0xFF111111));
        Fixture fm = new Fixture(mixed);
        fm.recText = "li和";
        fm.recStart = new int[]{0, 4, mixed.size() - 3};
        fm.recEnd = new int[]{3, 5, mixed.size() - 1};
        fm.formulaEnabled = true;
        fm.latex = "\\lim";
        Converter.SelectionOutcome<Stroke> mixedOut = fm.runSelectionGroup();
        check(mixedOut != null && "math-keep".equals(mixedOut.mode),
                "r21 formula: mixed 2D math + text group stays math-keep");
        checkEq(mixedOut.kept.size(), mixed.size(),
                "r21 formula: mixed group keeps every stroke");
        check(fm.page.ops.isEmpty(), "r21 formula: mixed group does not touch page");
    }

    private static void testHandwrittenMathGlyphsR22() {
        // Lowercase y (Kalam-derived): exactly one continuous stroke,
        // upper-left -> rounded cup near baseline -> upper-right -> descender.
        List<List<Geom.Point>> yStrokes = HandwrittenMathGlyphs.strokes('y');
        checkEq(yStrokes.size(), 1, "r22 glyph: y has exactly one stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('y'), 1,
                "r22 glyph: y logical stroke count is 1");
        List<Geom.Point> yp = yStrokes.get(0);
        check(yp.size() >= 12, "r22 glyph: y has a real Kalam centreline path");
        Geom.Point first = yp.get(0);
        check(first.x < 520f && first.y >= 380f && first.y <= 520f,
                "r22 glyph: y starts upper-left");
        int apexIdx = -1;
        for (int i = 1; i < yp.size(); i++) {
            Geom.Point p = yp.get(i);
            if (p.x >= first.x + 150f && p.y <= 470f) { apexIdx = i; break; }
        }
        check(apexIdx > 0, "r22 glyph: y turns back up to upper-right");
        boolean cup = false;
        for (int i = 0; i < apexIdx; i++) if (yp.get(i).y >= 700f) cup = true;
        check(cup, "r22 glyph: y descends into a rounded cup near the baseline");
        boolean descender = false;
        for (int i = apexIdx + 1; i < yp.size(); i++) {
            if (yp.get(i).y >= 880f) descender = true;
        }
        check(descender, "r22 glyph: y then descends into the descender");
        check(yp.get(yp.size() - 1).x <= yp.get(apexIdx).x - 120f,
                "r22 glyph: y descender curves back left");
        float yMaxGap = 0f;
        for (int i = 1; i < yp.size(); i++) {
            yMaxGap = Math.max(yMaxGap, (float) Math.hypot(
                    yp.get(i).x - yp.get(i - 1).x, yp.get(i).y - yp.get(i - 1).y));
        }
        check(yMaxGap <= 220f, "r22 glyph: y centreline is continuous without jumps");

        // Digit 1 (Kalam-derived): exactly one continuous slanted stroke,
        // full height, no printed base/serif.
        List<List<Geom.Point>> oneStrokes = HandwrittenMathGlyphs.strokes('1');
        checkEq(oneStrokes.size(), 1, "r22 glyph: digit 1 has exactly one stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('1'), 1,
                "r22 glyph: digit 1 logical stroke count is 1");
        Geom.Box oneBox = Geom.bbox(oneStrokes.get(0));
        check(oneBox.width() <= 110f, "r22 glyph: digit 1 is compact");
        check(oneBox.height() >= 400f, "r22 glyph: digit 1 is full height");
        boolean noBase = true, simpleSlant = true;
        float prevY = -1f, prevX = 0f;
        boolean hasPrev = false;
        for (Geom.Point p : oneStrokes.get(0)) {
            if (p.y >= 780f) noBase = false;
            if (hasPrev) {
                if (p.y <= prevY) simpleSlant = false;
                if (Math.abs(p.x - prevX) > 70f) simpleSlant = false;
            }
            prevY = p.y;
            prevX = p.x;
            hasPrev = true;
        }
        check(noBase, "r22 glyph: digit 1 has no printed base/serif");
        check(simpleSlant, "r22 glyph: digit 1 is one simple slanted entry");

        // Coverage: digits, lowercase, uppercase with natural stroke counts.
        String digits = "0123456789";
        String lower = "abcdefghijklmnopqrstuvwxyz";
        String upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        for (int i = 0; i < digits.length(); i++) {
            char ch = digits.charAt(i);
            check(HandwrittenMathGlyphs.has(ch), "r22 glyph: digit present " + ch);
            check(HandwrittenMathGlyphs.logicalStrokeCount(ch) >= 1,
                    "r22 glyph: digit has strokes " + ch);
            check(HandwrittenMathGlyphs.advance(ch) > 0f, "r22 glyph: digit advance " + ch);
        }
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            check(HandwrittenMathGlyphs.has(ch), "r22 glyph: lowercase present " + ch);
            check(HandwrittenMathGlyphs.logicalStrokeCount(ch) >= 1,
                    "r22 glyph: lowercase has strokes " + ch);
            check(HandwrittenMathGlyphs.advance(ch) > 0f, "r22 glyph: lowercase advance " + ch);
        }
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            check(HandwrittenMathGlyphs.has(ch), "r22 glyph: uppercase present " + ch);
            check(HandwrittenMathGlyphs.logicalStrokeCount(ch) >= 1,
                    "r22 glyph: uppercase has strokes " + ch);
            check(HandwrittenMathGlyphs.advance(ch) > 0f, "r22 glyph: uppercase advance " + ch);
        }
        String oneStrokeLower = "abcdeghmnopqrsuvwyz";
        for (int i = 0; i < oneStrokeLower.length(); i++) {
            char ch = oneStrokeLower.charAt(i);
            checkEq(HandwrittenMathGlyphs.logicalStrokeCount(ch), 1,
                    "r22 glyph: natural one-stroke lowercase " + ch);
        }
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('x'), 2,
                "r22 glyph: x is two crossing strokes");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('i'), 2, "r22 glyph: i has dot");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('j'), 2, "r22 glyph: j has dot");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('t'), 2, "r22 glyph: t is two strokes");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('k'), 2, "r22 glyph: k is two strokes");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('f'), 2, "r22 glyph: f is two strokes");
        List<List<Geom.Point>> iStrokes = HandwrittenMathGlyphs.strokes('i');
        check(iStrokes.size() == 2, "r22 glyph: i has stem and dot strokes");
        if (iStrokes.size() == 2) {
            Geom.Box a = Geom.bbox(iStrokes.get(0));
            Geom.Box b = Geom.bbox(iStrokes.get(1));
            check(Math.min(a.height(), b.height()) < 120f,
                    "r22 glyph: i dot is a separate short stroke");
        }

        // Formula symbols and aliases.
        String[] symbols = {"+", "-", "=", "/", "*", ".", "\\cdot", "\\times",
                "\\div", "\\pm", "\\mp", "<", ">", "\\le", "\\leq", "\\ge",
                "\\geq", "\\ne", "\\neq", "\\approx", "(", ")", "[", "]",
                "\\{", "\\}", "|", ",", ":", ";", "!", "\\to", "\\rightarrow",
                "\\leftarrow", "\\infty", "\\partial"};
        for (String key : symbols) {
            check(HandwrittenMathGlyphs.has(key), "r22 glyph: symbol present " + key);
            List<List<Geom.Point>> ss = HandwrittenMathGlyphs.strokes(key);
            check(!ss.isEmpty(), "r22 glyph: symbol has strokes " + key);
            boolean inside = true;
            for (List<Geom.Point> st : ss) {
                if (st.size() < 2) inside = false;
                for (Geom.Point p : st) {
                    if (p.x < 0 || p.x > 1000 || p.y < 0 || p.y > 1000) inside = false;
                }
            }
            check(inside, "r22 glyph: symbol centreline in em bounds " + key);
        }
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount("\\leq"),
                HandwrittenMathGlyphs.logicalStrokeCount("\\le"), "r22 glyph: leq alias");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount("\\geq"),
                HandwrittenMathGlyphs.logicalStrokeCount("\\ge"), "r22 glyph: geq alias");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount("\\neq"),
                HandwrittenMathGlyphs.logicalStrokeCount("\\ne"), "r22 glyph: neq alias");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount("\\rightarrow"),
                HandwrittenMathGlyphs.logicalStrokeCount("\\to"), "r22 glyph: rightarrow alias");

        // Greek commands (lowercase + uppercase).
        String[] greek = {"alpha", "beta", "gamma", "delta", "epsilon", "theta",
                "lambda", "mu", "pi", "rho", "sigma", "tau", "phi", "chi", "psi",
                "omega", "Delta", "Gamma", "Lambda", "Pi", "Sigma", "Phi", "Omega"};
        for (String name : greek) {
            String key = "\\" + name;
            check(HandwrittenMathGlyphs.hasCommand(name), "r22 glyph: greek present " + name);
            check(HandwrittenMathGlyphs.logicalStrokeCount(key) >= 1,
                    "r22 glyph: greek has strokes " + name);
        }

        // Every authored glyph is well-formed in the 1000-unit em.
        for (String key : HandwrittenMathGlyphs.keys()) {
            HandwrittenMathGlyphs.Glyph g = HandwrittenMathGlyphs.glyph(key);
            check(g != null, "r22 glyph: lookup " + key);
            if (g == null) continue;
            check(g.advance > 0f, "r22 glyph: advance positive " + key);
            check(g.strokeCount() >= 1, "r22 glyph: has strokes " + key);
            boolean inside = true;
            for (List<Geom.Point> st : g.strokes()) {
                if (st.size() < 2) inside = false;
                for (Geom.Point p : st) {
                    if (p.x < 0 || p.x > 1000 || p.y < 0 || p.y > 1000) inside = false;
                }
            }
            check(inside, "r22 glyph: centreline in em bounds " + key);
        }
    }

    private static void testHandwrittenFormulaRendererR22() {
        Geom.Box box = new Geom.Box(100f, 100f, 1400f, 300f);
        Geom.Box bound = new Geom.Box(120f, 140f, 380f, 260f);
        HandwrittenFormulaRenderer.Layout l1 = HandwrittenFormulaRenderer.layout("y=1");
        check(l1 != null, "r22 renderer: y=1 layout parses");
        if (l1 != null) {
            checkEq(l1.strokeCount(), 4, "r22 renderer: y=1 layout has exactly 4 logical strokes");
        }
        HandwrittenFormulaRenderer.Result r1 = HandwrittenFormulaRenderer.render(
                "y=1", box, null, 0xFF112233, 5f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(r1.ok(), "r22 renderer: y=1 renders");
        checkEq(r1.strokeCount(), 4, "r22 renderer: y=1 produces exactly 4 logical strokes");
        check(r1.pointCount() >= 8, "r22 renderer: y=1 has dense stroke points");
        checkEq(r1.category, "ok", "r22 renderer: success category");
        checkSpecsValid(r1.specs, box, 0xFF112233, 5f, "y=1");

        // y and 1 occurrences are always one stroke each.
        HandwrittenFormulaRenderer.Layout ly = HandwrittenFormulaRenderer.layout("y");
        HandwrittenFormulaRenderer.Layout l1g = HandwrittenFormulaRenderer.layout("1");
        check(ly != null && ly.strokeCount() == 1, "r22 renderer: layout y is 1 stroke");
        check(l1g != null && l1g.strokeCount() == 1, "r22 renderer: layout 1 is 1 stroke");

        String[] samples = {"y=1/x", "\\frac{y}{1}", "y_1", "y^2",
                "\\lim_{x\\to 0}", "\\alpha+\\beta=\\Delta",
                "\\sin x+\\cos y", "\\sum_{i=1}^{n} i", "\\int_{0}^{1} x dx",
                "\\sqrt{x^2+1}", "\\left(\\frac{y}{1}\\right)",
                "\\left[\\frac{1}{2}\\right]", "\\left\\{\\frac{1}{2}\\right\\}",
                "\\frac{1}{x^2+1}", "\\sqrt{\\frac{1}{2}}",
                "\\le x\\ge y\\ne z\\approx w"};
        int[] expected = {7, 3, 2, 2, 9, 7, 12, 9, 8, 7, 5, 5, 5, 8, 4, 14};
        for (int k = 0; k < samples.length; k++) {
            String latex = samples[k];
            HandwrittenFormulaRenderer.Layout lay = HandwrittenFormulaRenderer.layout(latex);
            check(lay != null, "r22 renderer: layout parses " + latex);
            if (lay != null) {
                checkEq(lay.strokeCount(), expected[k],
                        "r22 renderer: layout stroke count " + latex);
            }
            HandwrittenFormulaRenderer.Result res = HandwrittenFormulaRenderer.render(
                    latex, box, null, 0xFF112233, 5f, InkStyle.STANDARD, HandStyle.REGULAR);
            check(res.ok(), "r22 renderer: renders in bounds " + latex);
            checkEq(res.strokeCount(), expected[k],
                    "r22 renderer: rendered stroke count " + latex);
            if (res.ok()) checkSpecsValid(res.specs, box, 0xFF112233, 5f, latex);
        }

        // Fraction layout: horizontal bar between numerator and denominator.
        HandwrittenFormulaRenderer.Layout frac = HandwrittenFormulaRenderer.layout("\\frac{y}{1}");
        check(frac != null && frac.strokeCount() == 3, "r22 layout: fraction has 3 strokes");
        if (frac != null) {
            int barIdx = -1;
            float barY = 0f;
            for (int i = 0; i < frac.strokes.size(); i++) {
                Geom.Box b = Geom.bbox(frac.strokes.get(i));
                if (b.width() > 0.40f && b.height() < 0.05f) {
                    barIdx = i;
                    barY = b.centerY();
                }
            }
            check(barIdx >= 0, "r22 layout: fraction has a horizontal bar");
            check(barY < 0f && barY > -0.6f, "r22 layout: bar near math axis");
            boolean numAbove = false, denBelow = false;
            for (int i = 0; i < frac.strokes.size(); i++) {
                if (i == barIdx) continue;
                Geom.Box b = Geom.bbox(frac.strokes.get(i));
                if (b.bottom <= barY) numAbove = true;
                if (b.top >= barY) denBelow = true;
            }
            check(numAbove && denBelow, "r22 layout: numerator above bar, denominator below");
        }

        // Scripts scale about 0.62 and shift up/down.
        HandwrittenFormulaRenderer.Layout subL = HandwrittenFormulaRenderer.layout("y_1");
        check(subL != null && subL.strokeCount() == 2, "r22 layout: y_1 has 2 strokes");
        if (subL != null && subL.strokeCount() == 2) {
            Geom.Box base = Geom.bbox(subL.strokes.get(0));
            Geom.Box sub = Geom.bbox(subL.strokes.get(1));
            check(sub.height() < base.height() && sub.bottom > 0f,
                    "r22 layout: subscript is smaller and shifted down");
        }
        HandwrittenFormulaRenderer.Layout supL = HandwrittenFormulaRenderer.layout("y^2");
        check(supL != null && supL.strokeCount() == 2, "r22 layout: y^2 has 2 strokes");
        if (supL != null && supL.strokeCount() == 2) {
            Geom.Box base = Geom.bbox(supL.strokes.get(0));
            Geom.Box sup = Geom.bbox(supL.strokes.get(1));
            check(sup.height() < base.height() && sup.bottom < 0f,
                    "r22 layout: superscript is smaller and shifted up");
        }

        // Placement uses the FormulaPlacement target and the selection bound.
        HandwrittenFormulaRenderer.Layout y1x = HandwrittenFormulaRenderer.layout("y=1/x");
        check(y1x != null, "r22 placement: y=1/x layout parses");
        Geom.Box box2 = new Geom.Box(100f, 100f, 500f, 300f);
        if (y1x != null) {
            Geom.Box target = FormulaPlacement.fit(y1x.inkWidth(), y1x.inkHeight(), box2,
                    FormulaPlacement.maxWidthFor(box2), FormulaPlacement.MAX_HEIGHT);
            check(target != null, "r22 placement: float target computed");
            if (target != null) {
                check(Math.abs((target.width() / y1x.inkWidth())
                        - (target.height() / y1x.inkHeight())) < 0.001f,
                        "r22 placement: target preserves layout aspect");
                HandwrittenFormulaRenderer.Result res = HandwrittenFormulaRenderer.render(
                        "y=1/x", box2, null, 0xFF445566, 4f,
                        InkStyle.STANDARD, HandStyle.REGULAR);
                check(res.ok(), "r22 placement: y=1/x renders in target");
                if (res.ok()) checkSpecsInside(res.specs, target, "fraction placement target");
            }
        }
        HandwrittenFormulaRenderer.Result bounded = HandwrittenFormulaRenderer.render(
                "y=1/x", box2, bound, 0xFF445566, 4f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(bounded.ok(), "r22 placement: bounded y=1/x renders");
        if (bounded.ok()) {
            checkSpecsStrictInside(bounded.specs, bound, "bounded formula inside selection bound");
        }
        HandwrittenFormulaRenderer.Result fracBound = HandwrittenFormulaRenderer.render(
                "\\frac{y}{1}", box2, bound, 0xFF445566, 4f,
                InkStyle.STANDARD, HandStyle.REGULAR);
        check(fracBound.ok(), "r22 placement: bounded fraction renders");
        if (fracBound.ok()) {
            checkSpecsStrictInside(fracBound.specs, bound, "fraction inside selection bound");
        }

        // Unsupported / malformed input returns null so HME fallback runs.
        String[] bad = {"\\begin{matrix}1&2\\\\3&4\\end{matrix}", "\\unknowncmd",
                "\\frac{1}{", "x^", "\\left( x", "", "\\sqrt"};
        String[] badCats = {"unsupported-environment", "unsupported-command",
                "malformed", "malformed", "malformed", "empty", "malformed"};
        for (int k = 0; k < bad.length; k++) {
            HandwrittenFormulaRenderer.Layout bl = HandwrittenFormulaRenderer.layout(bad[k]);
            check(bl == null, "r22 fallback: layout null for bad input " + k);
            HandwrittenFormulaRenderer.Result br = HandwrittenFormulaRenderer.render(
                    bad[k], box, null, 0xFF000000, 5f,
                    InkStyle.STANDARD, HandStyle.REGULAR);
            check(!br.ok() && br.specs == null,
                    "r22 fallback: bad input returns null specs " + k);
            checkEq(br.category, badCats[k], "r22 fallback: category " + k);
            boolean ascii = br.category.length() <= 32 && br.category.length() > 0;
            for (int i = 0; i < br.category.length(); i++) {
                char c = br.category.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-')) ascii = false;
            }
            check(ascii, "r22 fallback: category bounded ascii " + k);
        }
        HandwrittenFormulaRenderer.Result nullRes = HandwrittenFormulaRenderer.render(
                null, box, null, 0, 5f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(!nullRes.ok() && nullRes.specs == null, "r22 fallback: null latex rejected");
        HandwrittenFormulaRenderer.Result badBox = HandwrittenFormulaRenderer.render(
                "y=1", new Geom.Box(10f, 10f, 10f, 10f), null, 0, 5f,
                InkStyle.STANDARD, HandStyle.REGULAR);
        check(!badBox.ok() && "invalid-box".equals(badBox.category),
                "r22 fallback: invalid box rejected");

        // HandStyle semantics: uniform scaling + mild skew/rotation, y stays
        // one stroke and 1 stays a simple compact stroke.
        for (HandStyle hs : HandStyle.all()) {
            HandwrittenFormulaRenderer.Layout yl = HandwrittenFormulaRenderer.layout("y", hs);
            check(yl != null && yl.strokeCount() == 1,
                    "r22 style: y stays one stroke " + hs.key);
            HandwrittenFormulaRenderer.Layout ol = HandwrittenFormulaRenderer.layout("1", hs);
            check(ol != null && ol.strokeCount() == 1,
                    "r22 style: 1 stays one stroke " + hs.key);
            if (ol != null) {
                check(ol.inkWidth() <= 0.25f, "r22 style: 1 stays compact " + hs.key);
            }
            HandwrittenFormulaRenderer.Result sr = HandwrittenFormulaRenderer.render(
                    "y=1", box, null, 0xFF112233, 5f, InkStyle.STANDARD, hs);
            check(sr.ok() && sr.strokeCount() == 4,
                    "r22 style: y=1 stays 4 strokes " + hs.key);
            if (sr.ok()) checkSpecsValid(sr.specs, box, 0xFF112233, 5f, "style " + hs.key);
        }
        for (InkStyle is : InkStyle.all()) {
            HandwrittenFormulaRenderer.Result sr = HandwrittenFormulaRenderer.render(
                    "y=1", box, null, 0xFF112233, 5f, is, HandStyle.REGULAR);
            check(sr.ok() && sr.strokeCount() == 4,
                    "r22 ink: y=1 stays 4 strokes " + is.key);
            if (sr.ok()) checkSpecsValid(sr.specs, box, 0xFF112233, 5f, "ink " + is.key);
        }
        HandwrittenFormulaRenderer.Result defaultPen = HandwrittenFormulaRenderer.render(
                "y=1", box, null, 0xFF112233, -1f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(defaultPen.ok(), "r22 renderer: invalid pen size uses cell default");
        if (defaultPen.ok()) {
            check(defaultPen.specs.get(0).penSize > 0f,
                    "r22 renderer: default pen size positive");
        }

        // Float placement helpers.
        Geom.Box ink = new Geom.Box(100f, 100f, 300f, 200f);
        Geom.Box f1 = FormulaPlacement.fit(2f, 1f, ink, 1000f, 1000f);
        check(f1 != null && Math.abs(f1.width() / f1.height() - 2f) < 0.001f,
                "r22 placement: float fit preserves aspect");
        if (f1 != null) {
            check(Math.abs(f1.left - ink.left) < 0.001f
                    && Math.abs(f1.centerY() - ink.centerY()) < 0.001f,
                    "r22 placement: float fit keeps left/center");
        }
        Geom.Box small = new Geom.Box(120f, 120f, 180f, 170f);
        Geom.Box f2 = FormulaPlacement.fitWithin(4f, 1f, ink, small, 1000f, 1000f);
        check(f2 != null && f2.left >= small.left && f2.right <= small.right
                && f2.top >= small.top && f2.bottom <= small.bottom,
                "r22 placement: float fitWithin clamps inside bound");
    }

    private static void testHandwrittenGlyphsR23() {
        // r23 -> r24: lowercase y is Kalam-derived and stays ONE continuous
        // stroke: upper-left -> cup -> upper-right -> descender curving left.
        List<List<Geom.Point>> yStrokes = HandwrittenMathGlyphs.strokes('y');
        checkEq(yStrokes.size(), 1, "r23 glyph: y has exactly one stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('y'), 1,
                "r23 glyph: y logical stroke count is 1");
        List<Geom.Point> yp = yStrokes.get(0);
        check(yp.size() >= 12, "r23 glyph: y has a smooth Kalam centreline");
        Geom.Point yFirst = yp.get(0);
        check(yFirst.x < 520f && yFirst.y >= 380f && yFirst.y <= 520f,
                "r23 glyph: y starts upper-left");
        int apexIdx = -1;
        for (int i = 1; i < yp.size(); i++) {
            Geom.Point p = yp.get(i);
            if (p.x >= yFirst.x + 150f && p.y <= 470f) { apexIdx = i; break; }
        }
        check(apexIdx > 0, "r23 glyph: y turns back up to upper-right");
        boolean cup = false;
        for (int i = 0; i < apexIdx; i++) if (yp.get(i).y >= 700f) cup = true;
        check(cup, "r23 glyph: y reaches the cup/baseline region");
        Geom.Point apex = yp.get(apexIdx);
        boolean descends = false, leftward = true;
        float prevX = apex.x, maxDescY = apex.y;
        for (int i = apexIdx + 1; i < yp.size(); i++) {
            Geom.Point p = yp.get(i);
            if (p.y >= 880f) descends = true;
            if (p.x > apex.x + 6f) leftward = false;
            if (p.y > maxDescY) maxDescY = p.y;
            prevX = p.x;
        }
        check(descends, "r23 glyph: y reaches a real descender");
        check(leftward, "r23 glyph: y descender curves down-left after apex");
        check(maxDescY >= 900f, "r23 glyph: y descender reaches full depth");
        Geom.Point yLast = yp.get(yp.size() - 1);
        check(yLast.x <= apex.x - 120f,
                "r23 glyph: y ends clearly left of upper-right apex");
        check(yLast.y >= 820f, "r23 glyph: y tail hooks at descender depth");
        float yMaxGap = 0f;
        for (int i = 1; i < yp.size(); i++) {
            yMaxGap = Math.max(yMaxGap, (float) Math.hypot(
                    yp.get(i).x - yp.get(i - 1).x, yp.get(i).y - yp.get(i - 1).y));
        }
        check(yMaxGap <= 220f, "r23 glyph: y remains one continuous path");

        // r24: digit 1 is the natural Kalam one-stroke slanted 1.
        List<List<Geom.Point>> oneStrokes = HandwrittenMathGlyphs.strokes('1');
        checkEq(oneStrokes.size(), 1, "r23 glyph: digit 1 has exactly one stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('1'), 1,
                "r23 glyph: digit 1 logical stroke count is 1");
        List<Geom.Point> op = oneStrokes.get(0);
        Geom.Point oFirst = op.get(0);
        Geom.Point oLast = op.get(op.size() - 1);
        Geom.Box ob = Geom.bbox(op);
        check(ob.width() <= 110f, "r23 glyph: digit 1 is compact");
        check(ob.height() >= 400f, "r23 glyph: digit 1 is full height");
        float drift = Math.abs(oLast.x - oFirst.x);
        check(drift >= 25f && drift <= 120f,
                "r23 glyph: digit 1 keeps the Kalam natural slant");
        check(drift / ob.height() >= 0.05f && drift / ob.height() <= 0.25f,
                "r23 glyph: digit 1 slant is natural, not a bar/slash");
        boolean oneSimple = true;
        float pY = -1f;
        for (Geom.Point p : op) {
            if (p.y <= pY) oneSimple = false;
            if (p.y >= 780f) oneSimple = false;
            pY = p.y;
        }
        check(oneSimple, "r23 glyph: digit 1 has no hook/base/serif and descends simply");
        check(oFirst.y <= 300f && oLast.y >= 700f && oLast.y <= 760f,
                "r23 glyph: digit 1 spans cap height to baseline");
    }

    private static void testHandwrittenFormulaRendererR23() {
        float eps = 0.002f;
        // r23 compact horizontal metrics: ink starts at 0.04em, ends 0.06em
        // before advance; narrow glyphs use the 0.16em minimum advance.
        // r24: Kalam-derived narrow glyphs still use compact ink-based metrics.
        HandwrittenFormulaRenderer.Layout one = HandwrittenFormulaRenderer.layout("1");
        check(one != null, "r23 layout: 1 parses");
        if (one != null) {
            float expectedOne = one.inkWidth() + HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING
                    + HandwrittenFormulaRenderer.GLYPH_RIGHT_BEARING;
            check(one.inkWidth() >= 0.05f && one.inkWidth() <= 0.10f,
                    "r23 layout: 1 ink width stays compact (Kalam)");
            check(one.advance <= 0.20f, "r23 layout: 1 advance is compact");
            check(Math.abs(one.advance - Math.max(HandwrittenFormulaRenderer.MIN_GLYPH_ADVANCE,
                    expectedOne)) < eps, "r23 layout: 1 uses ink-based advance");
            check(Math.abs(one.minX - HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING) < eps,
                    "r23 layout: 1 placed at left bearing");
        }
        HandwrittenFormulaRenderer.Layout ii = HandwrittenFormulaRenderer.layout("i");
        check(ii != null, "r23 layout: i parses");
        if (ii != null) {
            float expectedI = ii.inkWidth() + HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING
                    + HandwrittenFormulaRenderer.GLYPH_RIGHT_BEARING;
            check(ii.inkWidth() >= 0.08f && ii.inkWidth() <= 0.15f,
                    "r23 layout: i ink width stays compact (Kalam)");
            check(ii.advance <= 0.25f, "r23 layout: i advance is compact");
            check(Math.abs(ii.advance - Math.max(HandwrittenFormulaRenderer.MIN_GLYPH_ADVANCE,
                    expectedI)) < eps, "r23 layout: i uses ink-based advance");
        }
        String[] wide = {"a", "0", "m", "x", "y"};
        for (String key : wide) {
            HandwrittenFormulaRenderer.Layout l = HandwrittenFormulaRenderer.layout(key);
            check(l != null, "r23 layout: wide glyph parses " + key);
            if (l == null) continue;
            float expected = l.inkWidth() + HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING
                    + HandwrittenFormulaRenderer.GLYPH_RIGHT_BEARING;
            check(Math.abs(l.advance - expected) < eps,
                    "r23 layout: wide glyph advance is ink + bearings " + key);
            check(Math.abs(l.minX - HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING) < eps,
                    "r23 layout: wide glyph left bearing " + key);
            check(Math.abs((l.advance - l.maxX) - HandwrittenFormulaRenderer.GLYPH_RIGHT_BEARING) < eps,
                    "r23 layout: wide glyph right bearing " + key);
        }

        // Words like sin stay compact and get no operator gaps inside.
        HandwrittenFormulaRenderer.Layout sin = HandwrittenFormulaRenderer.layout("\\sin");
        HandwrittenFormulaRenderer.Layout ls = HandwrittenFormulaRenderer.layout("s");
        HandwrittenFormulaRenderer.Layout li = HandwrittenFormulaRenderer.layout("i");
        HandwrittenFormulaRenderer.Layout ln = HandwrittenFormulaRenderer.layout("n");
        check(sin != null && ls != null && li != null && ln != null,
                "r23 layout: sin word parses");
        if (sin != null && ls != null && li != null && ln != null) {
            float sum = ls.advance + li.advance + ln.advance;
            check(Math.abs(sin.advance - sum) < eps,
                    "r23 layout: sin has no gaps inside the operator word");
            check(sin.advance <= 1.00f, "r23 layout: sin word stays compact");
        }
        HandwrittenFormulaRenderer.Layout trig = HandwrittenFormulaRenderer.layout("\\sin x+\\cos y");
        check(trig != null, "r23 layout: sin x + cos y parses");
        if (trig != null) {
            checkEq(trig.strokeCount(), 12, "r23 layout: sin x + cos y stroke count");
            check(trig.advance <= 3.65f, "r23 layout: sin x + cos y stays compact");
            check(trig.inkWidth() <= 3.45f, "r23 layout: sin x + cos y ink width compact");
        }

        // Operator spacing: ~0.08em on both sides, added once per operator.
        String[] operators = {"+", "-", "=", "<", ">", "\\le", "\\ge", "\\ne",
                "\\approx", "\\to", "\\times", "\\div", "\\pm"};
        for (String op : operators) {
            HandwrittenFormulaRenderer.Layout l = HandwrittenFormulaRenderer.layout(op);
            check(l != null, "r23 layout: operator parses " + op);
            if (l == null) continue;
            float leftGap = l.minX;
            float rightGap = l.advance - l.maxX;
            check(Math.abs(leftGap - (HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING
                    + HandwrittenFormulaRenderer.OPERATOR_SPACING)) < eps,
                    "r23 layout: operator left spacing " + op);
            check(Math.abs(rightGap - (HandwrittenFormulaRenderer.GLYPH_RIGHT_BEARING
                    + HandwrittenFormulaRenderer.OPERATOR_SPACING)) < eps,
                    "r23 layout: operator right spacing " + op);
        }
        HandwrittenFormulaRenderer.Layout xy = HandwrittenFormulaRenderer.layout("xy");
        HandwrittenFormulaRenderer.Layout xpy = HandwrittenFormulaRenderer.layout("x+y");
        check(xy != null && xpy != null, "r23 layout: x+y and xy parse");
        if (xy != null && xpy != null) {
            check(xpy.advance > xy.advance + 0.60f,
                    "r23 layout: operator adds visible horizontal room");
            // x has 2 strokes, + has 2 strokes, y has 1; the ink gap between
            // x and + is x right bearing + operator pad + operator left bearing.
            Geom.Box xBox = new Geom.Box(
                    Math.min(Geom.bbox(xpy.strokes.get(0)).left,
                            Geom.bbox(xpy.strokes.get(1)).left),
                    Math.min(Geom.bbox(xpy.strokes.get(0)).top,
                            Geom.bbox(xpy.strokes.get(1)).top),
                    Math.max(Geom.bbox(xpy.strokes.get(0)).right,
                            Geom.bbox(xpy.strokes.get(1)).right),
                    Math.max(Geom.bbox(xpy.strokes.get(0)).bottom,
                            Geom.bbox(xpy.strokes.get(1)).bottom));
            Geom.Box plusBox = new Geom.Box(
                    Math.min(Geom.bbox(xpy.strokes.get(2)).left,
                            Geom.bbox(xpy.strokes.get(3)).left),
                    Math.min(Geom.bbox(xpy.strokes.get(2)).top,
                            Geom.bbox(xpy.strokes.get(3)).top),
                    Math.max(Geom.bbox(xpy.strokes.get(2)).right,
                            Geom.bbox(xpy.strokes.get(3)).right),
                    Math.max(Geom.bbox(xpy.strokes.get(2)).bottom,
                            Geom.bbox(xpy.strokes.get(3)).bottom));
            float gap = plusBox.left - xBox.right;
            check(gap >= 0.15f && gap <= 0.22f,
                    "r23 layout: x-to-operator ink gap is modest and readable");
        }

        // Renderer regression: preview samples still render in-bounds with
        // one-stroke y and one-stroke compact 1 in every HandStyle.
        Geom.Box box = new Geom.Box(100f, 100f, 1450f, 280f);
        String[] samples = {"y=1", "y=1/x", "\\frac{y}{1}", "\\sin x+\\cos y",
                "\\sqrt{x^2+1}", "\\left(\\frac{y}{1}\\right)"};
        int[] strokes = {4, 7, 3, 12, 7, 5};
        for (int k = 0; k < samples.length; k++) {
            HandwrittenFormulaRenderer.Result res = HandwrittenFormulaRenderer.render(
                    samples[k], box, box, 0xFF16202E, 5f,
                    InkStyle.STANDARD, HandStyle.REGULAR);
            check(res.ok(), "r23 renderer: sample renders " + samples[k]);
            checkEq(res.strokeCount(), strokes[k],
                    "r23 renderer: sample stroke count " + samples[k]);
            if (res.ok()) checkSpecsValid(res.specs, box, 0xFF16202E, 5f, "r23 " + samples[k]);
        }
        for (HandStyle hs : HandStyle.all()) {
            HandwrittenFormulaRenderer.Layout yl = HandwrittenFormulaRenderer.layout("y", hs);
            HandwrittenFormulaRenderer.Layout ol = HandwrittenFormulaRenderer.layout("1", hs);
            check(yl != null && yl.strokeCount() == 1,
                    "r23 style: y stays one stroke " + hs.key);
            check(ol != null && ol.strokeCount() == 1,
                    "r23 style: 1 stays one stroke " + hs.key);
            if (ol != null) {
                check(ol.inkWidth() <= 0.16f,
                        "r23 style: 1 stays compact under skew/rotation " + hs.key);
            }
            HandwrittenFormulaRenderer.Result sr = HandwrittenFormulaRenderer.render(
                    "y=1", box, box, 0xFF112233, 5f, InkStyle.STANDARD, hs);
            check(sr.ok() && sr.strokeCount() == 4,
                    "r23 style: y=1 renders as 4 strokes " + hs.key);
            if (sr.ok()) checkSpecsValid(sr.specs, box, 0xFF112233, 5f, "r23 style " + hs.key);
        }
        // Unsupported LaTeX still fails over to HME fallback.
        HandwrittenFormulaRenderer.Result fallback = HandwrittenFormulaRenderer.render(
                "\\begin{matrix}1&2\\\\3&4\\end{matrix}", box, box,
                0xFF112233, 5f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(!fallback.ok() && fallback.specs == null,
                "r23 renderer: unsupported LaTeX still returns null for HME fallback");
        checkEq(fallback.category, "unsupported-environment",
                "r23 renderer: unsupported LaTeX bounded category");
    }

    private static void testHandwrittenFormulaR24() {
        // ---- Kalam provenance and full glyph coverage ----
        check(KalamFormulaData.FONT_SHA256.equals(
                "57cecb63d4608019371954274ae1d8c397764debd5b19d4a33c1efa4dc923c0b"),
                "r24: Kalam font SHA-256 provenance");
        check(KalamFormulaData.EXTRACTED_GLYPH_COUNT >= 100,
                "r24: Kalam data extracts all digits, Latin, operators, symbols");
        String[] required = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
                "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m",
                "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z",
                "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M",
                "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z",
                "+", "-", "=", "/", "*", ".", ",", ":", ";", "!", "(", ")", "[", "]",
                "\\{", "\\}", "|", "<", ">", "\\times", "\\div", "\\pm", "\\mp",
                "\\le", "\\ge", "\\ne", "\\approx", "\\to", "\\leftarrow",
                "\\infty", "\\partial", "\\sum", "\\int", "\\sqrt", "\\pi", "\\Pi",
                "\\alpha", "\\beta", "\\gamma", "\\delta", "\\epsilon", "\\theta",
                "\\lambda", "\\mu", "\\rho", "\\sigma", "\\tau", "\\phi",
                "\\chi", "\\psi", "\\omega", "\\Delta", "\\Gamma", "\\Lambda",
                "\\Sigma", "\\Phi", "\\Omega"};
        for (String key : required) {
            check(HandwrittenMathGlyphs.has(key), "r24: glyph key supported " + key);
            check(HandwrittenMathGlyphs.logicalStrokeCount(key) >= 1,
                    "r24: glyph has strokes " + key);
        }
        check(HandwrittenMathGlyphs.glyphCount() >= KalamFormulaData.EXTRACTED_GLYPH_COUNT,
                "r24: registered glyph count covers Kalam data + supplements");

        // Every glyph point is inside the 1000-unit em; no tiny accidental spur
        // strokes (short strokes must be compact dot-like intentional marks).
        for (String key : HandwrittenMathGlyphs.keys()) {
            HandwrittenMathGlyphs.Glyph g = HandwrittenMathGlyphs.glyph(key);
            check(g != null, "r24: lookup " + key);
            if (g == null) continue;
            for (List<Geom.Point> st : g.strokes()) {
                check(st.size() >= 2, "r24: stroke has >=2 points " + key);
                float len = 0f;
                Geom.Box b = Geom.bbox(st);
                for (int i = 0; i < st.size(); i++) {
                    Geom.Point p = st.get(i);
                    check(p.x >= 0f && p.x <= 1000f && p.y >= 0f && p.y <= 1000f,
                            "r24: glyph point in em bounds " + key);
                    if (i > 0) {
                        len += (float) Math.hypot(p.x - st.get(i - 1).x, p.y - st.get(i - 1).y);
                    }
                }
                if (len < 70f) {
                    check(b.width() <= 130f && b.height() <= 130f,
                            "r24: short stroke is a dot/small mark not a spur " + key);
                }
            }
        }

        // Key Kalam-derived stroke counts: y/1 one continuous stroke, i/j keep
        // their font dots, x/+ are two clean crossing strokes.
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('y'), 1, "r24 glyph: y 1 stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('1'), 1, "r24 glyph: 1 1 stroke");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('i'), 2, "r24 glyph: i dot + stem");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('j'), 2, "r24 glyph: j dot + stem");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('x'), 2, "r24 glyph: x 2 strokes");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('+'), 2, "r24 glyph: + 2 strokes");
        checkEq(HandwrittenMathGlyphs.logicalStrokeCount('='), 2, "r24 glyph: = 2 strokes");
        for (char ch : new char[]{'i', 'j'}) {
            List<List<Geom.Point>> ss = HandwrittenMathGlyphs.strokes(ch);
            boolean shortDot = false, longStem = false;
            for (List<Geom.Point> st : ss) {
                Geom.Box b = Geom.bbox(st);
                if (b.height() < 120f && b.width() < 120f) shortDot = true;
                if (b.height() >= 200f) longStem = true;
            }
            check(shortDot && longStem, "r24 glyph: dot and stem preserved for " + ch);
        }
        List<List<Geom.Point>> xStrokes = HandwrittenMathGlyphs.strokes('x');
        if (xStrokes.size() == 2) {
            Geom.Box xb0 = Geom.bbox(xStrokes.get(0));
            Geom.Box xb1 = Geom.bbox(xStrokes.get(1));
            check(xb0.right > xb1.left && xb1.right > xb0.left
                    && xb0.bottom > xb1.top && xb1.bottom > xb0.top,
                    "r24 glyph: x strokes cross");
        }
        List<List<Geom.Point>> pStrokes = HandwrittenMathGlyphs.strokes('+');
        if (pStrokes.size() == 2) {
            Geom.Box pb0 = Geom.bbox(pStrokes.get(0));
            Geom.Box pb1 = Geom.bbox(pStrokes.get(1));
            check(pb0.right > pb1.left && pb1.right > pb0.left
                    && pb0.bottom > pb1.top && pb1.bottom > pb0.top,
                    "r24 glyph: + strokes cross");
        }

        // ---- formula-specific pressure / taper ----
        check(Math.abs(HandStrokeBuilder.formulaTaper(0f) - 0.76f) < 0.001f,
                "r24 pressure: entry taper 0.76");
        check(Math.abs(HandStrokeBuilder.formulaTaper(0.5f) - 1.0f) < 0.001f,
                "r24 pressure: body 1.0");
        check(Math.abs(HandStrokeBuilder.formulaTaper(1f) - 0.72f) < 0.001f,
                "r24 pressure: exit taper 0.72");
        float downFactor = HandStrokeBuilder.formulaDirection(0f, 100f);
        float upFactor = HandStrokeBuilder.formulaDirection(0f, -100f);
        float horizFactor = HandStrokeBuilder.formulaDirection(100f, 0f);
        float diagFactor = HandStrokeBuilder.formulaDirection(100f, 100f);
        check(downFactor > horizFactor && downFactor > upFactor,
                "r24 pressure: downstrokes heavier");
        check(horizFactor < 1f && upFactor < 1f,
                "r24 pressure: horizontal/upstrokes lighter");
        check(diagFactor > horizFactor && diagFactor < downFactor,
                "r24 pressure: diagonals between horizontal and down");
        Geom.Box pbox = new Geom.Box(100f, 100f, 700f, 300f);
        Geom.Box pbound = new Geom.Box(100f, 100f, 700f, 300f);
        HandwrittenFormulaRenderer.Result pr = HandwrittenFormulaRenderer.render(
                "y=1/x", pbox, pbound, 0xFF16202E, 8f,
                InkStyle.STANDARD, HandStyle.REGULAR);
        check(pr.ok(), "r24 pressure: sample renders");
        if (pr.ok()) {
            float pMin = Float.MAX_VALUE, pMax = -Float.MAX_VALUE;
            float maxJump = 0f, maxWidthJump = 0f;
            boolean penHonored = true;
            for (StrokeSpec spec : pr.specs) {
                if (Math.abs(spec.penSize - 8f) > 0.001f) penHonored = false;
                for (int i = 0; i < spec.pressures.length; i++) {
                    pMin = Math.min(pMin, spec.pressures[i]);
                    pMax = Math.max(pMax, spec.pressures[i]);
                    if (spec.pressures[i] < 0.5f || spec.pressures[i] > 1.2f) {
                        penHonored = false;
                    }
                    if (i > 0) {
                        maxJump = Math.max(maxJump, Math.abs(
                                spec.pressures[i] - spec.pressures[i - 1]));
                        maxWidthJump = Math.max(maxWidthJump, Math.abs(
                                spec.penSize * (spec.pressures[i] - spec.pressures[i - 1])));
                    }
                }
            }
            check(penHonored, "r24 pressure: honors user pen size and pressure range");
            check(pMax - pMin >= 0.10f, "r24 pressure: visible mild variation");
            check(maxJump <= HandStrokeBuilder.FORMULA_MAX_SLEW + 0.001f,
                    "r24 pressure: smooth pressure, no abrupt steps");
            check(maxWidthJump <= 8f * (HandStrokeBuilder.FORMULA_MAX_SLEW + 0.001f),
                    "r24 pressure: smooth width, no abrupt steps");
        }
        // Synthetic direction test through the formula-only overload.
        java.util.List<Geom.Point> hPts = new java.util.ArrayList<Geom.Point>();
        java.util.List<Geom.Point> dPts = new java.util.ArrayList<Geom.Point>();
        java.util.List<Geom.Point> uPts = new java.util.ArrayList<Geom.Point>();
        for (int i = 0; i < 6; i++) {
            float t = i / 5f;
            hPts.add(new Geom.Point(100f + 400f * t, 200f));
            dPts.add(new Geom.Point(300f, 80f + 240f * t));
            uPts.add(new Geom.Point(500f, 320f - 240f * t));
        }
        StrokeSpec hSpec = HandStrokeBuilder.build(hPts, pbox, 0xFF112233,
                HandStyle.REGULAR, 6f);
        StrokeSpec dSpec = HandStrokeBuilder.build(dPts, pbox, 0xFF112233,
                HandStyle.REGULAR, 6f);
        StrokeSpec uSpec = HandStrokeBuilder.build(uPts, pbox, 0xFF112233,
                HandStyle.REGULAR, 6f);
        check(hSpec != null && dSpec != null && uSpec != null,
                "r24 pressure: synthetic strokes build");
        if (hSpec != null && dSpec != null && uSpec != null) {
            float hAvg = avgPressure(hSpec), dAvg = avgPressure(dSpec), uAvg = avgPressure(uSpec);
            check(dAvg > hAvg + 0.02f, "r24 pressure: downstroke heavier than horizontal");
            check(dAvg > uAvg + 0.02f, "r24 pressure: downstroke heavier than upstroke");
            check(hAvg < 1f && uAvg < 1f, "r24 pressure: horizontal/up below body");
        }

        // ---- operator-word thin space ----
        HandwrittenFormulaRenderer.Layout sinNo = HandwrittenFormulaRenderer.layout("\\sin{x}");
        HandwrittenFormulaRenderer.Layout sinSp = HandwrittenFormulaRenderer.layout("\\sin x");
        check(sinNo != null && sinSp != null, "r24 spacing: sin x parses");
        if (sinNo != null && sinSp != null) {
            check(sinSp.advance > sinNo.advance + 0.03f,
                    "r24 spacing: operator word adds thin space when source has one");
            check(sinSp.inkWidth() > sinNo.inkWidth() + 0.03f,
                    "r24 spacing: thin space visible in ink bounds");
            check(Math.abs((sinSp.advance - sinNo.advance)
                    - HandwrittenFormulaRenderer.WORD_SPACING) < 0.002f,
                    "r24 spacing: exactly one thin word space");
            // No gap inside the word itself.
            HandwrittenFormulaRenderer.Layout ls = HandwrittenFormulaRenderer.layout("s");
            HandwrittenFormulaRenderer.Layout li = HandwrittenFormulaRenderer.layout("i");
            HandwrittenFormulaRenderer.Layout ln = HandwrittenFormulaRenderer.layout("n");
            if (ls != null && li != null && ln != null) {
                HandwrittenFormulaRenderer.Layout sinWord =
                        HandwrittenFormulaRenderer.layout("\\sin");
                check(sinWord != null && Math.abs(sinWord.advance
                        - (ls.advance + li.advance + ln.advance)) < 0.002f,
                        "r24 spacing: no gap inside sin");
            }
        }
        String[] wordSpaces = {"\\cos y", "\\tan x", "\\log x", "\\ln x", "\\lim x"};
        String[] wordTight = {"\\cos{y}", "\\tan{x}", "\\log{x}", "\\ln{x}", "\\lim{x}"};
        for (int i = 0; i < wordSpaces.length; i++) {
            HandwrittenFormulaRenderer.Layout a = HandwrittenFormulaRenderer.layout(wordSpaces[i]);
            HandwrittenFormulaRenderer.Layout b = HandwrittenFormulaRenderer.layout(wordTight[i]);
            check(a != null && b != null && a.advance > b.advance + 0.03f,
                    "r24 spacing: operator word space " + wordSpaces[i]);
        }
        HandwrittenFormulaRenderer.Layout sinBrace =
                HandwrittenFormulaRenderer.layout("\\sin{x}");
        HandwrittenFormulaRenderer.Layout sinOnly =
                HandwrittenFormulaRenderer.layout("\\sin");
        HandwrittenFormulaRenderer.Layout xOnly = HandwrittenFormulaRenderer.layout("x");
        if (sinBrace != null && sinOnly != null && xOnly != null) {
            check(Math.abs(sinBrace.advance - (sinOnly.advance + xOnly.advance)) < 0.002f,
                    "r24 spacing: no forced gap when source has no whitespace");
        }

        // ---- preview sample layouts, bounds and selection-bound clamping ----
        Geom.Box box = new Geom.Box(100f, 100f, 1500f, 300f);
        Geom.Box bound = new Geom.Box(100f, 100f, 1500f, 300f);
        String[] samples = {"y=1", "y=1/x", "\\frac{y}{1}", "\\sin x+\\cos y",
                "\\sqrt{x^2+1}", "\\lim_{x\\to 0}\\frac{\\sin x}{x}=1",
                "\\alpha+\\beta\\le\\gamma", "0123456789",
                "abcdefghijklmnopqrstuvwxyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ"};
        for (String latex : samples) {
            HandwrittenFormulaRenderer.Result res = HandwrittenFormulaRenderer.render(
                    latex, box, bound, 0xFF16202E, 6f,
                    InkStyle.STANDARD, HandStyle.REGULAR);
            check(res.ok(), "r24 render: sample ok " + latex);
            if (res.ok()) {
                checkSpecsStrictInside(res.specs, bound, "r24 bound " + latex);
                check(res.pointCount() >= 8 && res.pointCount() <= 30000,
                        "r24 render: bounded points " + latex);
                float sampleWMin = Float.MAX_VALUE, sampleWMax = -Float.MAX_VALUE;
                boolean pressuresOk = !res.specs.isEmpty();
                for (StrokeSpec spec : res.specs) {
                    if (spec.pressures == null || spec.pressures.length == 0
                            || spec.pressures.length != spec.xs.length
                            || spec.penSize <= 0f) {
                        pressuresOk = false;
                        break;
                    }
                    for (int k = 0; k < spec.pressures.length; k++) {
                        float w = spec.penSize * spec.pressures[k];
                        if (w < sampleWMin) sampleWMin = w;
                        if (w > sampleWMax) sampleWMax = w;
                    }
                }
                check(pressuresOk, "r24 render: non-empty pressures " + latex);
                check(sampleWMax > sampleWMin + 0.05f,
                        "r24 render: variable width range " + latex);
            }
        }
        Geom.Box tight = new Geom.Box(220f, 200f, 420f, 260f);
        for (String latex : new String[]{"y=1/x", "\\sqrt{x^2+1}",
                "\\lim_{x\\to 0}\\frac{\\sin x}{x}=1", "\\alpha+\\beta\\le\\gamma"}) {
            HandwrittenFormulaRenderer.Result res = HandwrittenFormulaRenderer.render(
                    latex, tight, tight, 0xFF16202E, 5f,
                    InkStyle.STANDARD, HandStyle.REGULAR);
            check(res.ok(), "r24 bound: tight selection renders " + latex);
            if (res.ok()) checkSpecsStrictInside(res.specs, tight,
                    "r24 tight selection bound " + latex);
        }

        // ---- HME fallback path unchanged for unsupported/malformed LaTeX ----
        HandwrittenFormulaRenderer.Result fb = HandwrittenFormulaRenderer.render(
                "\\begin{matrix}1&2\\\\3&4\\end{matrix}", box, bound,
                0xFF112233, 5f, InkStyle.STANDARD, HandStyle.REGULAR);
        check(!fb.ok() && fb.specs == null
                && "unsupported-environment".equals(fb.category),
                "r24 fallback: unsupported LaTeX still falls back to HME");
        HandwrittenFormulaRenderer.Result mal = HandwrittenFormulaRenderer.render(
                "\\frac{1}{", box, bound, 0xFF112233, 5f,
                InkStyle.STANDARD, HandStyle.REGULAR);
        check(!mal.ok() && mal.specs == null && "malformed".equals(mal.category),
                "r24 fallback: malformed LaTeX still falls back to HME");
    }

    private static float avgPressure(StrokeSpec spec) {
        if (spec == null || spec.pressures == null || spec.pressures.length == 0) return 0f;
        float sum = 0f;
        for (float p : spec.pressures) sum += p;
        return sum / spec.pressures.length;
    }

    private static void checkSpecsValid(List<StrokeSpec> specs, Geom.Box bounds, int color,
            float pen, String label) {
        check(specs != null && !specs.isEmpty(), "r22 specs: non-empty " + label);
        if (specs == null || specs.isEmpty()) return;
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (StrokeSpec s : specs) {
            checkEq(s.penName, GlyphRenderer.FIXED_PEN_NAME, "r22 specs: pen " + label);
            checkEq(s.color, color, "r22 specs: color " + label);
            check(s.penSize > 0f && s.penSize <= 40f, "r22 specs: pen size " + label);
            check(s.xs.length == s.ys.length && s.xs.length == s.pressures.length
                    && s.xs.length == s.timestamps.length,
                    "r22 specs: arrays aligned " + label);
            check(s.xs.length >= 2 && s.xs.length <= HandStrokeBuilder.MAX_POINTS,
                    "r22 specs: point count bounded " + label);
            for (int i = 0; i < s.xs.length; i++) {
                check(s.xs[i] >= bounds.left - 0.02f && s.xs[i] <= bounds.right + 0.02f
                        && s.ys[i] >= bounds.top - 0.02f && s.ys[i] <= bounds.bottom + 0.02f,
                        "r22 specs: point inside bounds " + label);
                check(s.pressures[i] >= 0f && s.pressures[i] <= 2f,
                        "r22 specs: pressure range " + label);
                if (i > 0) check(s.timestamps[i] > s.timestamps[i - 1],
                        "r22 specs: timestamps increase " + label);
                minX = Math.min(minX, s.xs[i]);
                maxX = Math.max(maxX, s.xs[i]);
                minY = Math.min(minY, s.ys[i]);
                maxY = Math.max(maxY, s.ys[i]);
            }
            check(HandStrokeBuilder.maxGap(s) <= HandStrokeBuilder.MAX_STEP + 0.01f,
                    "r22 specs: continuous point spacing " + label);
            check(HandStrokeBuilder.maxPressureJump(s) <= 0.06f,
                    "r22 specs: smooth pressure " + label);
            check(HandStrokeBuilder.maxWidthJump(s) <= s.penSize * 0.06f + 0.06f,
                    "r22 specs: smooth width " + label);
        }
        check(maxX - minX > 0f && maxY - minY > 0f, "r22 specs: non-degenerate ink " + label);
    }

    private static void checkSpecsInside(List<StrokeSpec> specs, Geom.Box target, String label) {
        check(specs != null && !specs.isEmpty(), "r22 placement: specs present " + label);
        if (specs == null) return;
        for (StrokeSpec s : specs) {
            for (int i = 0; i < s.xs.length; i++) {
                check(s.xs[i] >= target.left - 0.02f && s.xs[i] <= target.right + 0.02f
                        && s.ys[i] >= target.top - 0.02f && s.ys[i] <= target.bottom + 0.02f,
                        "r22 placement: point inside target " + label);
            }
        }
    }

    private static void checkSpecsStrictInside(List<StrokeSpec> specs, Geom.Box bound,
            String label) {
        check(specs != null && !specs.isEmpty(), "r22 placement: specs present " + label);
        if (specs == null) return;
        for (StrokeSpec s : specs) {
            for (int i = 0; i < s.xs.length; i++) {
                check(s.xs[i] > bound.left && s.xs[i] < bound.right
                        && s.ys[i] > bound.top && s.ys[i] < bound.bottom,
                        "r22 placement: point strictly inside bound " + label);
            }
        }
    }

    private static List<List<Geom.Point>> pointsOf(List<Stroke> strokes) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        for (Stroke s : strokes) out.add(s.pts);
        return out;
    }

    private static void testConverterFormulaVectorV118() {
        // Formula conversion now returns several real stroke objects (not one
        // bitmap/image pseudo object), and the same Replacement transaction
        // removes originals; a replacement round-trip restores them.
        List<Stroke> orig = gongStrokes();
        Fixture f = new Fixture(orig, 0, 2);
        f.recText = "l+x"; // non-CJK -> formula path (formula enabled)
        f.formulaEnabled = true;
        f.latex = "x+1";
        // Build a small fraction-like bitmap mask and trace it into strokes
        // placed in the line box.
        byte[] m = maskOf(80, 40);
        fillRect(m, 80, 40, 10, 4, 69, 6);
        fillRect(m, 80, 40, 4, 19, 75, 21);
        fillRect(m, 80, 40, 10, 34, 69, 36);
        Geom.Box ink = new Geom.Box(100f, 100f, 400f, 250f);
        Geom.Box target = FormulaPlacement.fit(80, 40, ink,
                FormulaPlacement.maxWidthFor(ink), FormulaPlacement.MAX_HEIGHT);
        check(target != null, "v118 converter formula: placement valid");
        List<StrokeSpec> specs = FormulaTracer.trace(m, 80, 40, target,
                0xFF112233, 5f);
        check(specs.size() >= 3, "v118 converter formula: traced to multiple strokes");
        ArrayList<Stroke> vec = new ArrayList<Stroke>();
        int idx = 0;
        for (StrokeSpec spec : specs) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>();
            for (int i = 0; i < spec.xs.length; i++) {
                pts.add(new Geom.Point(spec.xs[i], spec.ys[i]));
            }
            vec.add(new Stroke("v" + (idx++), pts, spec.color));
        }
        f.formulaOverride = vec;
        Converter.Outcome out = f.run();
        check(out.converted, "v118 converter formula: vector formula conversion succeeds");
        checkEq(out.removed, 3, "v118 converter formula: originals removed");
        checkEq(out.added, vec.size(), "v118 converter formula: all traced strokes added");
        checkEq(f.page.objects.size(), vec.size(), "v118 converter formula: page holds strokes only");
        check(f.page.ops.get(0).startsWith("append:")
                && f.page.ops.get(f.page.ops.size() - 1).startsWith("remove:"),
                "v118 converter formula: same append-first transaction as CJK");
        // All replacement objects are stroke-like point objects with bounded arrays.
        for (Stroke s : f.page.objects) {
            check(s.id.startsWith("v") && s.pts.size() >= 2,
                    "v118 converter formula: replacement is a stroke object");
        }
        // Undo round trip restores all original strokes.
        ArrayList<Stroke> added = new ArrayList<Stroke>(f.page.objects);
        Replacement.Result<Stroke> undone = Replacement.replace(added, orig, f.page, null);
        check(undone.ok && f.page.sameElements(orig),
                "v118 converter formula: undo restores originals");
    }

    private static void testOcrPrefetchPolicy() {
        checkEq(OcrPrefetchPolicy.DEFAULT_DEBOUNCE_MS, 450L,
                "ocr prefetch policy: default debounce is 450ms");

        // Build deterministic stroke point lists.
        List<Geom.Point> s1 = Arrays.asList(new Geom.Point(10f, 20f), new Geom.Point(40f, 20f));
        List<Geom.Point> s2 = Arrays.asList(new Geom.Point(50f, 20f), new Geom.Point(80f, 20f));
        List<Geom.Point> s2Moved = Arrays.asList(new Geom.Point(50f, 25f), new Geom.Point(80f, 25f));
        List<Geom.Point> singlePt = Arrays.asList(new Geom.Point(100f, 100f));

        List<List<Geom.Point>> oneStroke = Arrays.asList(s1);
        List<List<Geom.Point>> oneStrokePlusInvalid = Arrays.asList(s1, singlePt, null);
        List<List<Geom.Point>> twoStrokes = Arrays.asList(s1, s2);
        List<List<Geom.Point>> twoStrokesMoved = Arrays.asList(s1, s2Moved);

        // 1. Signature determinism and sensitivity.
        OcrPrefetchPolicy.Signature sig1 = OcrPrefetchPolicy.Signature.of(0, oneStroke);
        OcrPrefetchPolicy.Signature sig1WithInvalid = OcrPrefetchPolicy.Signature.of(0, oneStrokePlusInvalid);
        OcrPrefetchPolicy.Signature sig1DiffBase = OcrPrefetchPolicy.Signature.of(3, oneStroke);
        OcrPrefetchPolicy.Signature sig2 = OcrPrefetchPolicy.Signature.of(0, twoStrokes);
        OcrPrefetchPolicy.Signature sig2Moved = OcrPrefetchPolicy.Signature.of(0, twoStrokesMoved);
        OcrPrefetchPolicy.Signature sigEmpty = OcrPrefetchPolicy.Signature.of(0, Arrays.asList(singlePt));

        checkEq(sig1.strokeCount, 1, "ocr prefetch sig: valid stroke count");
        checkEq(sig1, sig1WithInvalid, "ocr prefetch sig: invalid <2pt/null strokes ignored");
        checkEq(sig1.hashCode(), sig1WithInvalid.hashCode(), "ocr prefetch sig: equal hashCode");
        check(!sig1.equals(sig1DiffBase), "ocr prefetch sig: baseline change alters signature");
        check(!sig1.equals(sig2), "ocr prefetch sig: stroke count change alters signature");
        check(!sig2.equals(sig2Moved), "ocr prefetch sig: point coordinate change alters signature");
        checkEq(sigEmpty.strokeCount, 0, "ocr prefetch sig: empty when no >=2pt strokes");

        // 2. Continuous rapid strokes reset debounce and advance monotonic generation.
        OcrPrefetchPolicy policy = new OcrPrefetchPolicy();
        checkEq(policy.currentGeneration(), 0L, "ocr prefetch policy: initial generation 0");
        check(!policy.isScheduled(), "ocr prefetch policy: initially not scheduled");
        long prevGen = 0L;
        for (int i = 0; i < 20; i++) {
            long g = policy.scheduleDebounce();
            check(g > prevGen, "ocr prefetch policy: generation strictly monotonic");
            prevGen = g;
        }
        checkEq(policy.currentGeneration(), 20L, "ocr prefetch policy: 20 strokes -> gen 20");
        check(policy.isScheduled(), "ocr prefetch policy: scheduled after strokes");
        // Earlier timer generations must be rejected.
        check(!policy.shouldDispatchDebounced(1L, sig1),
                "ocr prefetch policy: stale timer gen 1 rejected");
        check(!policy.shouldDispatchDebounced(19L, sig2),
                "ocr prefetch policy: stale timer gen 19 rejected");
        check(policy.isScheduled(), "ocr prefetch policy: rejected stale timer keeps scheduled");
        // Latest generation dispatches once and clears scheduled.
        check(policy.shouldDispatchDebounced(20L, sig2),
                "ocr prefetch policy: latest gen 20 accepted");
        check(!policy.isScheduled(), "ocr prefetch policy: scheduled cleared after dispatch");
        check(!policy.shouldDispatchDebounced(20L, sig2),
                "ocr prefetch policy: double-fire of same timer rejected");
        check(policy.isGenerationCurrent(20L), "ocr prefetch policy: gen 20 current during render");
        check(policy.markCommittedIfCurrent(20L, sig2),
                "ocr prefetch policy: gen 20 commits cleanly");
        checkEq(policy.lastCompletedSignature(), sig2,
                "ocr prefetch policy: completed signature recorded");

        // 3. Duplicate signature skip on redundant callback with unchanged strokes.
        long gen21 = policy.scheduleDebounce();
        checkEq(gen21, 21L, "ocr prefetch policy: redundant schedule advances gen");
        check(!policy.shouldDispatchDebounced(gen21, sig2),
                "ocr prefetch policy: duplicate completed signature skipped");
        // New stroke content with different signature dispatches normally.
        long gen22 = policy.scheduleDebounce();
        check(policy.shouldDispatchDebounced(gen22, sig2Moved),
                "ocr prefetch policy: changed signature dispatches");

        // 4. Stale generation discarded if new stroke arrives while background render runs.
        long gen23 = policy.scheduleDebounce();
        check(!policy.isGenerationCurrent(gen22),
                "ocr prefetch policy: in-flight gen22 invalidated by new stroke");
        check(!policy.markCommittedIfCurrent(gen22, sig2Moved),
                "ocr prefetch policy: stale gen22 commit rejected");
        // Stale rejection must NOT have recorded sig2Moved as completed.
        checkEq(policy.lastCompletedSignature(), sig2,
                "ocr prefetch policy: stale reject does not poison completedSignature");
        // Now gen23 with sig2Moved still dispatches and commits cleanly.
        check(policy.shouldDispatchDebounced(gen23, sig2Moved),
                "ocr prefetch policy: gen23 dispatches after stale gen22 discard");
        check(policy.markCommittedIfCurrent(gen23, sig2Moved),
                "ocr prefetch policy: gen23 commits cleanly");
        checkEq(policy.lastCompletedSignature(), sig2Moved,
                "ocr prefetch policy: completedSignature updated to sig2Moved");

        // 5. Cancel / invalidate cleanup (conversion start, erase, undo, page switch).
        long gen24 = policy.scheduleDebounce();
        long genAfterCancel = policy.invalidate();
        check(genAfterCancel > gen24, "ocr prefetch policy: invalidate advances generation");
        check(!policy.isScheduled(), "ocr prefetch policy: invalidate clears scheduled");
        check(!policy.isGenerationCurrent(gen24), "ocr prefetch policy: invalidate expires pending gen");
        check(!policy.shouldDispatchDebounced(gen24, sig2Moved),
                "ocr prefetch policy: cancelled timer cannot dispatch");
        checkEq(policy.lastCompletedSignature(), null,
                "ocr prefetch policy: invalidate clears completedSignature");
        // After invalidate, identical signature can be prefetched again.
        long gen26 = policy.scheduleDebounce();
        check(policy.shouldDispatchDebounced(gen26, sig2Moved),
                "ocr prefetch policy: identical signature dispatches again after invalidate");
        check(policy.markCommittedIfCurrent(gen26, sig2Moved),
                "ocr prefetch policy: post-invalidate gen commits");

        // 6. Empty snapshot rejected cleanly.
        long gen27 = policy.scheduleDebounce();
        check(!policy.shouldDispatchDebounced(gen27, sigEmpty),
                "ocr prefetch policy: empty signature rejected");
        check(!policy.isScheduled(), "ocr prefetch policy: empty snapshot clears scheduled");

        // 7. Immediate selection prefetch path (tryBeginImmediate + dedupe + abort + invalidate).
        OcrPrefetchPolicy.Signature selSig1 = OcrPrefetchPolicy.Signature.of(
                OcrPrefetchPolicy.SELECTION_BASELINE, oneStroke);
        OcrPrefetchPolicy.Signature selSig2 = OcrPrefetchPolicy.Signature.of(
                OcrPrefetchPolicy.SELECTION_BASELINE, twoStrokes);
        checkEq(policy.tryBeginImmediate(null), -1L, "ocr prefetch selection: null rejected");
        checkEq(policy.tryBeginImmediate(sigEmpty), -1L, "ocr prefetch selection: empty rejected");
        long selGen1 = policy.tryBeginImmediate(selSig1);
        check(selGen1 > gen27, "ocr prefetch selection: immediate begins new gen");
        // Duplicate while in-flight is skipped.
        checkEq(policy.tryBeginImmediate(selSig1), -1L,
                "ocr prefetch selection: duplicate in-flight skipped");
        // Aborted render clears in-flight so retry succeeds.
        policy.onRenderAborted(selGen1);
        long selGen2 = policy.tryBeginImmediate(selSig1);
        check(selGen2 > selGen1, "ocr prefetch selection: retry after abort succeeds");
        check(policy.markCommittedIfCurrent(selGen2, selSig1),
                "ocr prefetch selection: commit succeeds");
        // Duplicate after completion is skipped.
        checkEq(policy.tryBeginImmediate(selSig1), -1L,
                "ocr prefetch selection: duplicate completed skipped");
        // Different selection supersedes generation.
        long selGen3 = policy.tryBeginImmediate(selSig2);
        check(selGen3 > selGen2, "ocr prefetch selection: new selection advances gen");
        check(!policy.isGenerationCurrent(selGen2),
                "ocr prefetch selection: old selection gen expired");
        // Cancel selection invalidates in-flight selection render.
        policy.invalidate();
        check(!policy.isGenerationCurrent(selGen3),
                "ocr prefetch selection: invalidate expires in-flight selection");
        check(!policy.markCommittedIfCurrent(selGen3, selSig2),
                "ocr prefetch selection: invalidated selection cannot commit");

        // 8. Cold-binding / busy abort must not mark committed or skip subsequent prefetch.
        OcrPrefetchPolicy coldPolicy = new OcrPrefetchPolicy();
        long coldAutoGen = coldPolicy.scheduleDebounce();
        check(coldPolicy.shouldDispatchDebounced(coldAutoGen, sig1),
                "ocr prefetch cold-bind: initial debounced dispatch accepted");
        // Service not bound yet (or busy warming up): zero lines queued -> abort, no commit.
        coldPolicy.onRenderAborted(coldAutoGen);
        checkEq(coldPolicy.lastCompletedSignature(), null,
                "ocr prefetch cold-bind: abort leaves completedSignature unset");
        long retryAutoGen = coldPolicy.scheduleDebounce();
        check(coldPolicy.shouldDispatchDebounced(retryAutoGen, sig1),
                "ocr prefetch cold-bind: same signature retries after cold-bind abort");
        check(coldPolicy.markCommittedIfCurrent(retryAutoGen, sig1),
                "ocr prefetch cold-bind: retry commits once queued");
        long dupAfterCommit = coldPolicy.scheduleDebounce();
        check(!coldPolicy.shouldDispatchDebounced(dupAfterCommit, sig1),
                "ocr prefetch cold-bind: duplicate skipped only after actual commit");
    }

    private static List<Stroke> multilineChineseSelection(int rows, int charsPerRow,
            boolean includeTrailingPunct) {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        int idx = 0;
        for (int r = 0; r < rows; r++) {
            float y = 100f + r * 120f;
            for (int c = 0; c < charsPerRow; c++) {
                float x = 100f + c * 90f;
                // Ordinary CJK glyph strokes: horizontal, vertical, mid-bar,
                // and a short diagonal/dot overlapping horizontally with glyphs
                // on adjacent rows.
                out.add(line("mc" + (idx++), x, y, x + 60, y, 0xFF111111));
                out.add(line("mc" + (idx++), x + 28, y, x + 28, y + 60, 0xFF111111));
                out.add(line("mc" + (idx++), x + 10, y + 32, x + 50, y + 32, 0xFF111111));
                out.add(line("mdot" + (idx++), x + 14, y + 10, x + 26, y + 20, 0xFF111111));
            }
            if (includeTrailingPunct) {
                // Trailing punctuation dot at the bottom of the row.
                float px = 100f + charsPerRow * 90f;
                out.add(line("mpunct" + r, px, y + 46, px + 10, y + 56, 0xFF111111));
            }
        }
        return out;
    }

    private static void testMultilineSelectionMathMaskAndFallback() {
        // 1. Two-row and three-row ordinary Chinese selections (including short
        // strokes, dots and punctuation overlapping X with adjacent rows) must
        // produce all-false mathMask and strong==false, boundCount==0.
        List<Stroke> twoRows = multilineChineseSelection(2, 3, true);
        List<List<Geom.Point>> twoPts = pointsOf(twoRows);
        checkEq(SelectionMath.spatialRows(twoPts), 2,
                "multiline: two-row Chinese selection has 2 spatial rows");
        boolean[] twoMask = SelectionMath.mathMask(twoPts);
        checkEq(twoMask.length, twoRows.size(), "multiline: two-row mask covers all strokes");
        check(!SelectionMath.hasAny(twoMask),
                "multiline: two-row ordinary Chinese mathMask is all false");
        SelectionMath.Structure twoSt = SelectionMath.analyze(twoPts);
        check(!twoSt.strong && twoSt.boundCount == 0,
                "multiline: two-row ordinary Chinese analyze is strong==false and boundCount==0");

        List<Stroke> threeRowsWithPunct = multilineChineseSelection(3, 3, true);
        List<List<Geom.Point>> threePunctPts = pointsOf(threeRowsWithPunct);
        checkEq(SelectionMath.spatialRows(threePunctPts), 3,
                "multiline: three-row Chinese selection has 3 spatial rows");
        boolean[] threeMask = SelectionMath.mathMask(threePunctPts);
        checkEq(threeMask.length, threeRowsWithPunct.size(),
                "multiline: three-row mask covers all strokes");
        check(!SelectionMath.hasAny(threeMask),
                "multiline: three-row ordinary Chinese mathMask is all false");
        SelectionMath.Structure threeSt = SelectionMath.analyze(threePunctPts);
        check(!threeSt.strong && threeSt.boundCount == 0,
                "multiline: three-row ordinary Chinese analyze is strong==false and boundCount==0");

        // 2. Three-row ordinary Chinese selection routed through
        // Converter.convertSelectionGroup and SelectionBatch.convert: group
        // planner returns null and per-line conversion converts all 3 rows.
        List<Stroke> threeRows = multilineChineseSelection(3, 3, false);
        Fixture threeGroup = new Fixture(threeRows);
        threeGroup.recText = "工工工工工工工工工";
        threeGroup.formulaEnabled = true;
        threeGroup.latex = "\\frac{1}{2}";
        Converter.SelectionOutcome<Stroke> threeGroupOut = threeGroup.runSelectionGroup();
        check(threeGroupOut == null,
                "multiline: three-row ordinary Chinese convertSelectionGroup returns null");

        final FakePage batchPage = new FakePage(threeRows.toArray(new Stroke[0]));
        final int[] groupCalls = new int[1];
        final int[] lineCalls = new int[1];
        SelectionBatch.Planner<Stroke> batchPlanner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all) {
                groupCalls[0]++;
                Fixture gf = new Fixture(all);
                gf.recText = "工工工工工工工工工";
                gf.formulaEnabled = true;
                gf.latex = "\\frac{1}{2}";
                Converter.SelectionOutcome<Stroke> out = gf.runSelectionGroup();
                if (out == null) return null;
                return SelectionBatch.Plan.success("", null, null, new ArrayList<Stroke>(all));
            }

            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                lineCalls[0]++;
                Fixture lf = new Fixture(line);
                lf.recText = "工工工";
                lf.recStart = new int[]{0, 4, 8};
                lf.recEnd = new int[]{3, 7, 11};
                lf.formulaEnabled = true;
                Converter.SelectionOutcome<Stroke> out = lf.runSelection();
                if (out == null || !out.outcome.converted) {
                    return SelectionBatch.Plan.failure("line-failed");
                }
                ArrayList<Stroke> removed = new ArrayList<Stroke>();
                for (Stroke s : line) {
                    if (!out.kept.contains(s)) removed.add(s);
                }
                ArrayList<Stroke> added = new ArrayList<Stroke>();
                for (Stroke o : lf.page.objects) {
                    if (!line.contains(o)) added.add(o);
                }
                return SelectionBatch.Plan.success(out.outcome.text, removed, added, out.kept);
            }
        };
        SelectionBatch.Result<Stroke> batchRes = SelectionBatch.convert(
                threeRows, batchPlanner, strokeBoxOf(), batchPage, new ObserverLog());
        check(batchRes.ok, "multiline: three-row SelectionBatch.convert succeeds");
        checkEq(groupCalls[0], 1, "multiline: group planner was consulted once");
        checkEq(lineCalls[0], 3, "multiline: all 3 lines routed to per-line conversion");
        check(batchRes.removed > 0 && batchRes.added > 0 && batchRes.kept == 0,
                "multiline: three-row conversion has removed>0, added>0, kept==0");
        checkEq(batchRes.removed, threeRows.size(),
                "multiline: every original stroke across all 3 rows replaced");

        // 3. Genuine 2D math (fraction, super/subscript, limit with subscript)
        // retains strong==true and boundCount>=2, and whole-group formula passes.
        List<Stroke> fraction = Arrays.asList(
                line("num1", 120, 100, 150, 100, 0xFF111111),
                line("num2", 135, 100, 135, 130, 0xFF111111),
                line("bar", 100, 145, 180, 145, 0xFF111111),
                line("den1", 120, 160, 150, 160, 0xFF111111),
                line("den2", 135, 160, 135, 190, 0xFF111111));
        List<List<Geom.Point>> fracPts = pointsOf(fraction);
        check(SelectionMath.hasAny(SelectionMath.mathMask(fracPts)),
                "multiline regression: 2D fraction triggers mathMask");
        SelectionMath.Structure fracSt = SelectionMath.analyze(fracPts);
        check(fracSt.strong && fracSt.boundCount >= 2,
                "multiline regression: 2D fraction has strong==true and boundCount>=2");
        Fixture fracFx = new Fixture(fraction);
        fracFx.recText = "1/2";
        fracFx.recStart = new int[]{0, 2, 3};
        fracFx.recEnd = new int[]{1, 2, 4};
        fracFx.formulaEnabled = true;
        fracFx.latex = "\\frac{1}{2}";
        fracFx.formulaOverride = Arrays.asList(
                line("ff1", 100, 145, 180, 145, 0xFF111111));
        Converter.SelectionOutcome<Stroke> fracOut = fracFx.runSelectionGroup();
        check(fracOut != null && "formula".equals(fracOut.mode) && fracOut.outcome.converted,
                "multiline regression: 2D fraction converts as whole group");

        List<List<Geom.Point>> supSubPts = pointsOf(limitStrokes());
        check(SelectionMath.hasAny(SelectionMath.mathMask(supSubPts)),
                "multiline regression: super/subscript triggers mathMask");
        SelectionMath.Structure supSubSt = SelectionMath.analyze(supSubPts);
        check(supSubSt.strong && supSubSt.boundCount >= 2,
                "multiline regression: super/subscript has strong==true and boundCount>=2");

        List<Stroke> limGroup = nestedLimitSelection(2);
        List<List<Geom.Point>> limPts = pointsOf(limGroup);
        check(SelectionMath.hasAny(SelectionMath.mathMask(limPts)),
                "multiline regression: limit with subscript triggers mathMask");
        SelectionMath.Structure limSt = SelectionMath.analyze(limPts);
        check(limSt.strong && limSt.boundCount >= 2,
                "multiline regression: limit with subscript has strong==true and boundCount>=2");

        // 4. Genuine 2-row "2D formula + adjacent CJK connector" mixed selection
        // still triggers "mixed math and text; keep whole group" with no writes.
        ArrayList<Stroke> mixed2Row = new ArrayList<Stroke>(nestedLimitSelection(2));
        mixed2Row.add(line("mc1", 700, 100, 740, 100, 0xFF111111));
        mixed2Row.add(line("mc2", 700, 100, 700, 150, 0xFF111111));
        mixed2Row.add(line("mc3", 700, 150, 740, 150, 0xFF111111));
        Fixture mixed2Fx = new Fixture(mixed2Row);
        mixed2Fx.recText = "li和";
        mixed2Fx.recStart = new int[]{0, 4, mixed2Row.size() - 3};
        mixed2Fx.recEnd = new int[]{3, 5, mixed2Row.size() - 1};
        mixed2Fx.formulaEnabled = true;
        mixed2Fx.latex = "\\lim_{x}";
        Converter.SelectionOutcome<Stroke> mixed2Out = mixed2Fx.runSelectionGroup();
        check(mixed2Out != null && "math-keep".equals(mixed2Out.mode),
                "multiline regression: 2-row formula + CJK connector returns math-keep");
        check(mixed2Out != null && mixed2Out.outcome != null
                        && "mixed math and text; keep whole group".equals(mixed2Out.outcome.error),
                "multiline regression: 2-row mixed selection reports mixed math and text; keep whole group");
        check(mixed2Fx.page.ops.isEmpty(),
                "multiline regression: 2-row mixed selection writes nothing to page");
    }

    private static boolean waitUntilCleared(WeakReference<?> ref) {
        for (int i = 0; i < 60; i++) {
            if (ref.get() == null) return true;
            byte[] pressure = new byte[128 * 1024];
            if (pressure.length == 0) return false;
            System.gc();
            try { Thread.sleep(10L); } catch (InterruptedException ignored) {}
        }
        return ref.get() == null;
    }

    private static void testPageTrackerWeakRefs() {
        PageTracker.ObjectKey k1 = new PageTracker.ObjectKey("wk-1", 5001);
        PageTracker.ObjectKey k2 = new PageTracker.ObjectKey("wk-2", 5002);
        PageTracker.ObjectKey kOther = new PageTracker.ObjectKey("wk-other", 5003);

        // 1. PageTracker does not strongly hold page wrappers in aliases or activePage.
        PageTracker t1 = new PageTracker();
        Object wOld = new Object();
        WeakReference<Object> wOldRef = new WeakReference<Object>(wOld);
        PageTracker.Decision d0 = t1.onObservation(obs(wOld, "persist-id", 701, k1), true);
        long group1 = d0.groupId;
        d0 = null;
        wOld = null;
        check(waitUntilCleared(wOldRef),
                "tracker weakref: old wrapper reclaimed once caller releases it");

        // 2. Alias with valid id/handle retains identity even after its wrapper is GC'd.
        Object wNew = new Object();
        check(t1.matchesActivePage(wNew, "persist-id", 701),
                "tracker weakref: dead wrapper with valid id/handle still matches active page");
        PageTracker.Decision d1 = t1.onObservation(obs(wNew, "persist-id", 701, k1, k2), true);
        check(d1.accepted && !d1.pageChanged && d1.groupId == group1
                && "same-identity".equals(d1.reason),
                "tracker weakref: new wrapper with same id/handle continues same group");

        // 3. emptyCandidates releases GC'd wrapper-only candidates and does not null==null match.
        PageTracker t2 = new PageTracker();
        Object active = new Object();
        t2.onObservation(obs(active, "active-id", 801, k1), true);
        Object cand = new Object();
        WeakReference<Object> candRef = new WeakReference<Object>(cand);
        PageTracker.Decision c0 = t2.onObservation(obs(cand, null, 0), true);
        check(!c0.accepted && c0.reason.contains("empty-candidate-recorded"),
                "tracker weakref: wrapper-only empty candidate recorded");
        c0 = null;
        cand = null;
        check(waitUntilCleared(candRef),
                "tracker weakref: emptyCandidates does not strongly retain wrapper");
        Object unrelated = new Object();
        PageTracker.Decision c1 = t2.onObservation(obs(unrelated, null, 0, kOther), true);
        check(c1.accepted && c1.pageChanged && !c1.scheduleAuto && c1.baseline == 1
                && "new-page-baseline".equals(c1.reason),
                "tracker weakref: dead emptyCandidate does not null==null false-match");

        // 4. Dead wrapper-only active alias never false-matches an unrelated wrapper-only page.
        PageTracker t3 = new PageTracker();
        Object wOnly = new Object();
        WeakReference<Object> wOnlyRef = new WeakReference<Object>(wOnly);
        PageTracker.Decision a0 = t3.onObservation(obs(wOnly, null, 0, k1), true);
        long group3 = a0.groupId;
        a0 = null;
        wOnly = null;
        check(waitUntilCleared(wOnlyRef),
                "tracker weakref: wrapper-only active page reclaimed");
        Object wOther = new Object();
        check(!t3.matchesActivePage(wOther, null, 0),
                "tracker weakref: dead wrapper-only alias does not match unrelated wrapper");
        PageTracker.Decision a1 = t3.onObservation(obs(wOther, null, 0, kOther), true);
        check(a1.accepted && a1.pageChanged && a1.groupId != group3
                && !a1.scheduleAuto && "new-page-baseline".equals(a1.reason),
                "tracker weakref: dead wrapper-only alias isolates unrelated page fail-closed");

        // 5. Many aliases in one group stay bounded and continue matching by id.
        PageTracker t4 = new PageTracker();
        Object first = new Object();
        PageTracker.Decision b0 = t4.onObservation(obs(first, "bounded-id", 901, k1), true);
        long group4 = b0.groupId;
        for (int i = 0; i < PageTracker.MAX_ALIASES + 20; i++) {
            Object w = new Object();
            PageTracker.Decision di = t4.onObservation(obs(w, "bounded-id", 901, k1), true);
            check(di.accepted && !di.pageChanged && di.groupId == group4,
                    "tracker weakref: bounded alias merge #" + i);
        }
        check(t4.matchesActivePage(new Object(), "bounded-id", 901),
                "tracker weakref: id identity still matches after exceeding MAX_ALIASES");
    }

    private static void testOcrAccessPolicy() {
        final int[] lookupCount = new int[]{0};
        final boolean[] notesAllowed = new boolean[]{true};
        final Boolean[] transientResult = new Boolean[]{null};
        OcrAccessPolicy.UidLookup lookup = new OcrAccessPolicy.UidLookup() {
            @Override public Boolean lookup(int uid) {
                lookupCount[0]++;
                if (uid == 10001) return Boolean.valueOf(notesAllowed[0]);
                if (uid == 10002) return Boolean.TRUE;
                if (uid == 10999) return transientResult[0];
                return Boolean.FALSE;
            }
        };

        OcrAccessPolicy policy = new OcrAccessPolicy(1000L, 3, 5000L);

        // Invalid UIDs are rejected immediately without calling lookup or polluting cache.
        check(!policy.isAllowed(0, 100L, lookup), "ocr access: uid 0 rejected");
        check(!policy.isAllowed(-1, 100L, lookup), "ocr access: negative uid rejected");
        checkEq(lookupCount[0], 0, "ocr access: invalid uids do not invoke lookup");
        checkEq(policy.cacheSize(), 0, "ocr access: invalid uids are not cached");

        // Cache hit within short TTL for allowed and denied callers.
        check(policy.isAllowed(10001, 1000L, lookup), "ocr access: host uid allowed");
        checkEq(lookupCount[0], 1, "ocr access: first host check queries lookup");
        check(policy.isAllowed(10001, 1500L, lookup), "ocr access: host uid cached within ttl");
        checkEq(lookupCount[0], 1, "ocr access: cached host check skips lookup");

        check(!policy.isAllowed(20001, 1500L, lookup), "ocr access: unauthorized uid denied");
        checkEq(lookupCount[0], 2, "ocr access: first unauthorized check queries lookup");
        for (int i = 0; i < 10; i++) {
            check(!policy.isAllowed(20001, 1500L + i * 50L, lookup),
                    "ocr access: repeated unauthorized uid denied from cache");
        }
        checkEq(lookupCount[0], 2, "ocr access: unauthorized flood does not re-query lookup within ttl");

        // TTL expiry re-queries lookup and refreshes cached decision.
        notesAllowed[0] = false;
        check(!policy.isAllowed(10001, 2000L, lookup), "ocr access: ttl expired triggers re-lookup");
        checkEq(lookupCount[0], 3, "ocr access: expired entry re-queried");
        notesAllowed[0] = true;
        check(!policy.isAllowed(10001, 2500L, lookup), "ocr access: refreshed decision stays cached");
        checkEq(lookupCount[0], 3, "ocr access: refreshed decision served from cache");

        // Backward clock jump does not trust stale cache.
        check(policy.isAllowed(10001, 1900L, lookup), "ocr access: backward clock invalidates cache");
        checkEq(lookupCount[0], 4, "ocr access: backward clock re-queried lookup");

        // Transient lookup failure (null) rejects without caching.
        check(!policy.isAllowed(10999, 2500L, lookup), "ocr access: null lookup fails closed");
        checkEq(lookupCount[0], 5, "ocr access: transient failure queried once");
        transientResult[0] = Boolean.TRUE;
        check(policy.isAllowed(10999, 2501L, lookup), "ocr access: transient failure was not cached");
        checkEq(lookupCount[0], 6, "ocr access: subsequent check after transient failure re-queries");

        // Capacity bound evicts oldest entries under UID flood.
        OcrAccessPolicy bounded = new OcrAccessPolicy(10_000L, 4, 5000L);
        final int[] boundedLookups = new int[]{0};
        OcrAccessPolicy.UidLookup denyAll = new OcrAccessPolicy.UidLookup() {
            @Override public Boolean lookup(int uid) {
                boundedLookups[0]++;
                return Boolean.FALSE;
            }
        };
        for (int uid = 30000; uid < 30100; uid++) {
            check(!bounded.isAllowed(uid, 100L, denyAll), "ocr access: flood uid denied");
            check(bounded.cacheSize() <= 4, "ocr access: cache size never exceeds maxEntries");
        }
        checkEq(bounded.cacheSize(), 4, "ocr access: cache holds exactly maxEntries after flood");
        // Most recent 4 UIDs (30096..30099) remain cached; oldest (30000) was evicted.
        int before = boundedLookups[0];
        check(!bounded.isAllowed(30099, 200L, denyAll), "ocr access: recent uid still cached");
        checkEq(boundedLookups[0], before, "ocr access: recent uid did not re-query");
        check(!bounded.isAllowed(30000, 200L, denyAll), "ocr access: evicted uid re-checked");
        checkEq(boundedLookups[0], before + 1, "ocr access: evicted uid triggered lookup");

        // Rejection log throttling: first logs, suppressed inside cooldown, logs again after cooldown.
        OcrAccessPolicy logPolicy = new OcrAccessPolicy(1000L, 3, 5000L);
        check(logPolicy.shouldLogRejection(40001, 0L), "ocr access log: first rejection at t=0 logs");
        check(!logPolicy.shouldLogRejection(40001, 0L), "ocr access log: immediate repeat suppressed");
        check(!logPolicy.shouldLogRejection(40001, 4999L), "ocr access log: inside cooldown suppressed");
        check(logPolicy.shouldLogRejection(40001, 5000L), "ocr access log: at cooldown boundary logs again");
        check(!logPolicy.shouldLogRejection(40001, 9999L), "ocr access log: inside second cooldown suppressed");
        // Distinct UIDs tracked independently while respecting maxEntries bound.
        check(logPolicy.shouldLogRejection(40002, 5100L), "ocr access log: distinct uid logs immediately");
        check(logPolicy.shouldLogRejection(40003, 5200L), "ocr access log: third uid logs immediately");
        check(logPolicy.shouldLogRejection(40004, 5300L), "ocr access log: fourth uid logs and evicts oldest");
        check(logPolicy.denyLogStateSize() <= 3, "ocr access log: deny log state stays bounded");
        checkEq(logPolicy.denyLogStateSize(), 3, "ocr access log: deny log state capped at maxEntries");

        // Invalid constructor arguments clamp safely to >= 1.
        OcrAccessPolicy clamped = new OcrAccessPolicy(0L, 0, -10L);
        check(!clamped.isAllowed(50001, 10L, denyAll), "ocr access: clamped policy works");
        checkEq(clamped.cacheSize(), 1, "ocr access: clamped maxEntries is 1");
        check(clamped.shouldLogRejection(50001, 10L), "ocr access: clamped cooldown first logs");
        check(clamped.shouldLogRejection(50001, 11L), "ocr access: clamped cooldown 1ms allows next ms");
    }

    private static void testPageTrackerForceBaselineCrossPageIsolation() {
        PageTracker.ObjectKey a1 = new PageTracker.ObjectKey("fb-iso-a1", 7001);
        PageTracker.ObjectKey a2 = new PageTracker.ObjectKey("fb-iso-a2", 7002);
        PageTracker.ObjectKey a3 = new PageTracker.ObjectKey("fb-iso-a3", 7003);

        // 1. Same-page forceBaseline keeps groupId unchanged and returns pageChanged=false, clearUndo=false.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wA2 = new Object();
            PageTracker.Decision init = t.onObservation(obs(wA, "fb-same-A", 8001, a1, a2), true);
            long g1 = init.groupId;
            PageTracker.Decision fb = t.forceBaseline(wA2, "fb-same-A", 8001, 2, "same-page-fb");
            check(fb.accepted && !fb.pageChanged && !fb.clearUndo && !fb.scheduleAuto,
                    "forceBaseline same-page: no pageChanged, no clearUndo, no scheduleAuto");
            checkEq(fb.groupId, g1, "forceBaseline same-page: groupId unchanged");
            checkEq(fb.baseline, 2, "forceBaseline same-page: baseline updated");
            checkEq(fb.lastSeen, 2, "forceBaseline same-page: lastSeen updated");
            check(t.hasAuthoritativeBaseline(), "forceBaseline same-page: authoritative is true");
            check(t.matchesActivePage(wA, "fb-same-A", 8001),
                    "forceBaseline same-page: original wrapper still matches");
            check(t.matchesActivePage(wA2, "fb-same-A", 8001),
                    "forceBaseline same-page: new alias wrapper matches");
        }

        // 2. Cross-page forceBaseline allocates new groupId, clears old aliases,
        //    returns pageChanged=true, clearUndo=true, scheduleAuto=false,
        //    and preserves empty active page as candidate.
        {
            PageTracker t = new PageTracker();
            Object wA = new Object();
            Object wB = new Object();
            PageTracker.Decision init = t.onObservation(obs(wA, "fb-cross-A", 8011), true);
            long gA = init.groupId;
            PageTracker.Decision fb = t.forceBaseline(wB, "fb-cross-B", 8012, 2, "cross-page-fb");
            check(fb.accepted && fb.pageChanged && fb.clearUndo && !fb.scheduleAuto,
                    "forceBaseline cross-page: pageChanged=true, clearUndo=true, scheduleAuto=false");
            check(fb.groupId > gA, "forceBaseline cross-page: groupId incremented");
            check(!t.matchesActivePage(wA, "fb-cross-A", 8011),
                    "forceBaseline cross-page: old page alias cleared");
            check(t.matchesActivePage(wB, "fb-cross-B", 8012),
                    "forceBaseline cross-page: new page alias active");
            // Blank old page A was preserved as empty candidate; returning with 1 stroke schedules auto.
            PageTracker.Decision backA = t.onObservation(obs(wA, "fb-cross-A", 8011, a1), true);
            check(backA.accepted && backA.pageChanged && backA.scheduleAuto
                    && "empty-candidate-first-stroke".equals(backA.reason),
                    "forceBaseline cross-page: blank old page preserved as empty candidate");
        }

        // 3. After cross-page forceBaseline, passive snapshot of old page with more objects than
        //    new page baseline does not match new group aliases and never returns scheduleAuto=true.
        {
            PageTracker t = new PageTracker();
            Object wLeft = new Object();
            Object wRight = new Object();
            PageTracker.Decision leftInit = t.onObservation(
                    obs(wLeft, "spread-left", 8021, a1, a2, a3), true);
            long leftGroup = leftInit.groupId;
            PageTracker.Decision rightSwitch = t.forceBaseline(
                    wRight, "spread-right", 8022, 1, "selection-fangsong-switch");
            check(rightSwitch.pageChanged && rightSwitch.clearUndo && !rightSwitch.scheduleAuto,
                    "forceBaseline spread: switched to right page cleanly");
            check(rightSwitch.groupId != leftGroup,
                    "forceBaseline spread: right page has distinct groupId");
            check(!t.matchesActivePage(wLeft, "spread-left", 8021),
                    "forceBaseline spread: left page no longer matches active group");

            // Notes polls left page (3 objects > right baseline 1) with zero new handwriting.
            PageTracker.Decision pollLeft = t.onObservation(
                    obs(wLeft, "spread-left", 8021, a1, a2, a3), true);
            check(pollLeft.accepted && pollLeft.pageChanged && !pollLeft.scheduleAuto,
                    "forceBaseline spread: polling old page never triggers scheduleAuto");
            checkEq(pollLeft.baseline, 3, "forceBaseline spread: old page re-baselined at 3");
            checkEq(pollLeft.lastSeen, 3, "forceBaseline spread: old page lastSeen at 3");
            checkEq(pollLeft.reason, "new-page-baseline",
                    "forceBaseline spread: old page isolated as new-page-baseline");
        }

        // 4. Two-page selection conversion: pre-switch forceBaseline -> commit -> post-commit
        //    forceBaseline keeps the new groupId stable and returns clearUndo=false.
        {
            PageTracker t = new PageTracker();
            Object wLeft = new Object();
            Object wRight = new Object();
            t.onObservation(obs(wLeft, "sel-left", 8031, a1, a2, a3), true);
            long oldGroup = t.currentGroupId();
            check(!t.matchesActivePage(wRight, "sel-right", 8032),
                    "selection two-page: right page initially not active");
            PageTracker.Decision preSwitch = t.forceBaseline(
                    wRight, "sel-right", 8032, 2, "selection-fangsong-switch");
            check(preSwitch.pageChanged && preSwitch.clearUndo && !preSwitch.scheduleAuto,
                    "selection two-page: pre-switch clears old group undo");
            long committedGroup = t.currentGroupId();
            check(committedGroup != oldGroup && committedGroup == preSwitch.groupId,
                    "selection two-page: pushUndo observes new groupId");

            // Post-commit forceBaseline updates object count on the same right page.
            PageTracker.Decision postCommit = t.forceBaseline(
                    wRight, "sel-right", 8032, 5, "selection-fangsong");
            check(postCommit.accepted && !postCommit.pageChanged && !postCommit.clearUndo
                    && !postCommit.scheduleAuto,
                    "selection two-page: post-commit forceBaseline keeps new undo entry");
            checkEq(postCommit.groupId, committedGroup,
                    "selection two-page: post-commit groupId remains stable");
            checkEq(postCommit.baseline, 5, "selection two-page: post-commit baseline updated");
            checkEq(postCommit.lastSeen, 5, "selection two-page: post-commit lastSeen updated");
        }

        // 5. Cross-page native history event: forceBaseline switches group, HistoryGuard binds to
        //    the new group, and UndoReconcile.decide returns CLEAR for the old-group undo entry.
        {
            PageTracker t = new PageTracker();
            HistoryGuard guard = new HistoryGuard();
            Object wA = new Object();
            Object wB = new Object();
            t.onObservation(obs(wA, "hist-A", 8041, a1, a2), true);
            long undoEntryGroupId = t.currentGroupId();

            PageTracker.Decision adopted = t.forceBaseline(
                    wB, "hist-B", 8042, 4, "history-" + PageTracker.HISTORY_UNDO);
            check(adopted.pageChanged && adopted.clearUndo && !adopted.scheduleAuto,
                    "cross-page history: forceBaseline switches group and signals clearUndo");
            check(adopted.groupId != undoEntryGroupId,
                    "cross-page history: adopted groupId differs from old undo entry groupId");

            guard.onHistoryEvent(PageTracker.HISTORY_UNDO, adopted.groupId);
            check(guard.isSuppressedFor(adopted.groupId),
                    "cross-page history: HistoryGuard suppresses new target group");
            check(!guard.isSuppressedFor(undoEntryGroupId),
                    "cross-page history: HistoryGuard not bound to stale old group");

            UndoReconcile.Action action = UndoReconcile.decide(
                    PageTracker.HISTORY_UNDO, undoEntryGroupId, t.currentGroupId(), false, false);
            checkEq(action, UndoReconcile.Action.CLEAR,
                    "cross-page history: UndoReconcile returns CLEAR when groupId mismatches");
            UndoReconcile.Action redoAction = UndoReconcile.decide(
                    PageTracker.HISTORY_REDO, undoEntryGroupId, t.currentGroupId(), true, false);
            checkEq(redoAction, UndoReconcile.Action.CLEAR,
                    "cross-page history redo: UndoReconcile returns CLEAR when groupId mismatches");
        }
    }

    private static void testGlyphStreamReader() {
        // 1. Valid gzip UTF-8 payload decodes cleanly and closes underlying stream.
        try {
            String sample = "{\"手\":[[[100,200],[300,400]]]}";
            java.io.ByteArrayOutputStream gzOut = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(gzOut)) {
                gz.write(sample.getBytes("UTF-8"));
            }
            final boolean[] closed = new boolean[]{false};
            java.io.InputStream tracked = new java.io.ByteArrayInputStream(gzOut.toByteArray()) {
                @Override public void close() throws java.io.IOException {
                    closed[0] = true;
                    super.close();
                }
            };
            String decoded = GlyphStreamReader.readGzipUtf8(tracked, 64);
            checkEq(decoded, sample, "glyph stream: valid gzip UTF-8 decoded");
            check(closed[0], "glyph stream: underlying stream closed on success");
        } catch (Throwable t) {
            check(false, "glyph stream: valid gzip threw " + t);
        }

        // 2. Invalid gzip header (GZIPInputStream constructor throws) still closes raw stream.
        final boolean[] badHeaderClosed = new boolean[]{false};
        java.io.InputStream badHeader = new java.io.ByteArrayInputStream(
                new byte[]{0x00, 0x01, 0x02, 0x03}) {
            @Override public void close() throws java.io.IOException {
                badHeaderClosed[0] = true;
                super.close();
            }
        };
        boolean threwOnBadHeader = false;
        try {
            GlyphStreamReader.readGzipUtf8(badHeader, 64);
        } catch (java.io.IOException expected) {
            threwOnBadHeader = true;
        }
        check(threwOnBadHeader, "glyph stream: invalid gzip header throws IOException");
        check(badHeaderClosed[0], "glyph stream: underlying stream closed when GZIPInputStream ctor fails");

        // 3. Mid-stream IOException during read still closes raw stream.
        final boolean[] midErrorClosed = new boolean[]{false};
        try {
            java.io.ByteArrayOutputStream gzOut = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(gzOut)) {
                gz.write("{\"中\":[[[1,2],[3,4]]]}".getBytes("UTF-8"));
            }
            final byte[] rawBytes = gzOut.toByteArray();
            java.io.InputStream failingMid = new java.io.InputStream() {
                private int pos = 0;
                @Override public int read() throws java.io.IOException {
                    if (pos >= 12) throw new java.io.IOException("simulated mid-stream failure");
                    return rawBytes[pos++] & 0xFF;
                }
                @Override public void close() {
                    midErrorClosed[0] = true;
                }
            };
            boolean threwMid = false;
            try {
                GlyphStreamReader.readGzipUtf8(failingMid, 64);
            } catch (java.io.IOException expected) {
                threwMid = true;
            }
            check(threwMid, "glyph stream: mid-stream IO error throws IOException");
            check(midErrorClosed[0], "glyph stream: underlying stream closed on mid-stream IO error");
        } catch (Throwable t) {
            check(false, "glyph stream: mid-stream setup threw " + t);
        }

        // 4. Default initial buffer capacity is ~8 MiB (>= decompressed 7.46 MiB glyphs.txt).
        check(GlyphStreamReader.INITIAL_BUFFER_BYTES == 8 * 1024 * 1024,
                "glyph stream: initial buffer capacity is 8 MiB");
    }

    private static void testGlyphLruCache() {
        GlyphLruCache cache = new GlyphLruCache(3);
        checkEq(cache.maxEntries(), 3, "glyph cache: maxEntries");
        List<List<Geom.Point>> a = java.util.Collections.unmodifiableList(
                Arrays.asList(java.util.Collections.unmodifiableList(
                        Arrays.asList(new Geom.Point(1f, 2f), new Geom.Point(3f, 4f)))));
        List<List<Geom.Point>> b = java.util.Collections.unmodifiableList(
                Arrays.asList(java.util.Collections.unmodifiableList(
                        Arrays.asList(new Geom.Point(5f, 6f), new Geom.Point(7f, 8f)))));
        List<List<Geom.Point>> c = java.util.Collections.unmodifiableList(
                Arrays.asList(java.util.Collections.unmodifiableList(
                        Arrays.asList(new Geom.Point(9f, 10f), new Geom.Point(11f, 12f)))));
        List<List<Geom.Point>> d = java.util.Collections.unmodifiableList(
                Arrays.asList(java.util.Collections.unmodifiableList(
                        Arrays.asList(new Geom.Point(13f, 14f), new Geom.Point(15f, 16f)))));

        cache.put('一', a);
        cache.put('二', b);
        cache.put('三', c);
        checkEq(cache.size(), 3, "glyph cache: size is 3");
        // Access '一' so '二' becomes least-recently-used.
        check(cache.get('一') == a, "glyph cache: hit returns exact same immutable reference");
        cache.put('四', d);
        checkEq(cache.size(), 3, "glyph cache: bounded at maxEntries");
        check(cache.get('二') == null, "glyph cache: LRU entry '二' evicted");
        check(cache.get('一') == a, "glyph cache: recently accessed '一' retained");
        check(cache.get('三') == c, "glyph cache: '三' retained");
        check(cache.get('四') == d, "glyph cache: '四' retained");
        checkEq(GlyphLruCache.DEFAULT_MAX_ENTRIES, 512, "glyph cache: default capacity is 512");
    }

    private static void testGlyphPrewarmCoordinator() {
        // 1. One-shot background daemon prewarm succeeds and getOrLoad reuses without reloading.
        try {
            final GlyphPrewarmCoordinator<String> coord =
                    new GlyphPrewarmCoordinator<String>("Test-GlyphPrewarm-1");
            final java.util.concurrent.atomic.AtomicInteger loadCount =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            final java.util.concurrent.CountDownLatch done =
                    new java.util.concurrent.CountDownLatch(1);
            final boolean[] ranOnDaemon = new boolean[]{false};
            final boolean[] reused = new boolean[]{false};
            boolean started = coord.startPrewarmOnce(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() {
                            ranOnDaemon[0] = Thread.currentThread().isDaemon();
                            loadCount.incrementAndGet();
                            return "GLYPHS_OK";
                        }
                    },
                    new GlyphPrewarmCoordinator.PrewarmListener<String>() {
                        @Override public void onPrewarmSuccess(String value, long elapsedMs) {
                            done.countDown();
                        }
                        @Override public void onPrewarmFailure(Throwable error, long elapsedMs) {
                            done.countDown();
                        }
                    });
            check(started, "glyph prewarm: first startPrewarmOnce returns true");
            check(!coord.startPrewarmOnce(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() {
                            loadCount.incrementAndGet();
                            return "SECOND";
                        }
                    }, null), "glyph prewarm: second startPrewarmOnce is one-shot no-op");
            check(done.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "glyph prewarm: background thread completes");
            check(ranOnDaemon[0], "glyph prewarm: runs on daemon thread");
            String result = coord.getOrLoad(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() {
                            loadCount.incrementAndGet();
                            return "ON_DEMAND";
                        }
                    },
                    new GlyphPrewarmCoordinator.LoadListener<String>() {
                        @Override public void onReusedPrewarmed(String value) { reused[0] = true; }
                        @Override public void onWaitedForPrewarm(String value, long waitMs) {}
                        @Override public void onPrewarmFailedRetrying(Throwable e) {}
                        @Override public void onLoadedOnDemand(String value, long elapsedMs) {}
                    });
            checkEq(result, "GLYPHS_OK", "glyph prewarm: getOrLoad returns prewarmed instance");
            check(reused[0], "glyph prewarm: getOrLoad reused prewarmed instance");
            checkEq(loadCount.get(), 1, "glyph prewarm: loader invoked exactly once");
        } catch (Throwable t) {
            check(false, "glyph prewarm case 1 threw " + t);
        }

        // 2. Caller arriving while prewarm is in flight waits for single load without duplicate load or deadlock.
        try {
            final GlyphPrewarmCoordinator<String> coord =
                    new GlyphPrewarmCoordinator<String>("Test-GlyphPrewarm-2");
            final java.util.concurrent.CountDownLatch enteredLoader =
                    new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch allowFinish =
                    new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicInteger loadCount =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            final boolean[] waited = new boolean[]{false};
            final Object externalLock = new Object();

            coord.startPrewarmOnce(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() throws Exception {
                            loadCount.incrementAndGet();
                            enteredLoader.countDown();
                            allowFinish.await(5, java.util.concurrent.TimeUnit.SECONDS);
                            return "IN_FLIGHT_RESULT";
                        }
                    }, null);
            check(enteredLoader.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "glyph prewarm: loader entered on background thread");

            Thread releaser = new Thread(new Runnable() {
                @Override public void run() {
                    try { Thread.sleep(30); } catch (InterruptedException ignored) {}
                    allowFinish.countDown();
                }
            });
            releaser.setDaemon(true);
            releaser.start();

            String val;
            synchronized (externalLock) {
                val = coord.getOrLoad(
                        new java.util.concurrent.Callable<String>() {
                            @Override public String call() {
                                loadCount.incrementAndGet();
                                return "DUPLICATE_SHOULD_NOT_RUN";
                            }
                        },
                        new GlyphPrewarmCoordinator.LoadListener<String>() {
                            @Override public void onReusedPrewarmed(String value) {}
                            @Override public void onWaitedForPrewarm(String value, long waitMs) {
                                waited[0] = true;
                            }
                            @Override public void onPrewarmFailedRetrying(Throwable e) {}
                            @Override public void onLoadedOnDemand(String value, long elapsedMs) {}
                        });
            }
            checkEq(val, "IN_FLIGHT_RESULT", "glyph prewarm: caller gets in-flight result");
            check(waited[0], "glyph prewarm: caller waited on in-flight prewarm");
            checkEq(loadCount.get(), 1, "glyph prewarm: no duplicate load during concurrent wait");
        } catch (Throwable t) {
            check(false, "glyph prewarm case 2 threw " + t);
        }

        // 3. Prewarm failure is caught on daemon thread and allows subsequent on-demand retry.
        try {
            final GlyphPrewarmCoordinator<String> coord =
                    new GlyphPrewarmCoordinator<String>("Test-GlyphPrewarm-3");
            final java.util.concurrent.CountDownLatch failedLatch =
                    new java.util.concurrent.CountDownLatch(1);
            final boolean[] failureLogged = new boolean[]{false};
            final boolean[] loadedOnDemand = new boolean[]{false};

            coord.startPrewarmOnce(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() throws Exception {
                            throw new java.io.IOException("simulated asset failure");
                        }
                    },
                    new GlyphPrewarmCoordinator.PrewarmListener<String>() {
                        @Override public void onPrewarmSuccess(String value, long elapsedMs) {
                            failedLatch.countDown();
                        }
                        @Override public void onPrewarmFailure(Throwable error, long elapsedMs) {
                            failureLogged[0] = (error instanceof java.io.IOException);
                            failedLatch.countDown();
                        }
                    });
            check(failedLatch.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "glyph prewarm: failure callback invoked");
            check(failureLogged[0], "glyph prewarm: daemon caught IOException");
            check(coord.peekReady() == null, "glyph prewarm: ready remains null after failure");

            String retryResult = coord.getOrLoad(
                    new java.util.concurrent.Callable<String>() {
                        @Override public String call() {
                            return "RETRY_OK";
                        }
                    },
                    new GlyphPrewarmCoordinator.LoadListener<String>() {
                        @Override public void onReusedPrewarmed(String value) {}
                        @Override public void onWaitedForPrewarm(String value, long waitMs) {}
                        @Override public void onPrewarmFailedRetrying(Throwable e) {}
                        @Override public void onLoadedOnDemand(String value, long elapsedMs) {
                            loadedOnDemand[0] = true;
                        }
                    });
            checkEq(retryResult, "RETRY_OK", "glyph prewarm: on-demand retry succeeds after failure");
            check(loadedOnDemand[0], "glyph prewarm: onLoadedOnDemand callback invoked");
            checkEq(coord.peekReady(), "RETRY_OK", "glyph prewarm: retry result cached as ready");
        } catch (Throwable t) {
            check(false, "glyph prewarm case 3 threw " + t);
        }
    }

    private static int countLatexCalls(List<String> calls) {
        int count = 0;
        for (String c : calls) {
            if (c != null && c.startsWith("latex:")) count++;
        }
        return count;
    }

    private static void testFormulaPrecheckAndMixedFallback() {
        // 1. Mixed + formula enabled on ordinary mixed lines: CJK converts,
        //    non-CJK ink stays untouched, and HME call count is 0.
        String[] plainMixedCases = new String[]{"第1章", "这是App", "3个苹果", "你好,世界"};
        String[] expectedCjkTexts = new String[]{"第/章", "这是", "个苹果", "你好/世界"};
        int[] expectedRemoved = new int[]{2, 2, 3, 4};
        for (int ci = 0; ci < plainMixedCases.length; ci++) {
            String text = plainMixedCases[ci];
            List<Stroke> strokes = new ArrayList<Stroke>();
            int[] st = new int[text.length()];
            int[] en = new int[text.length()];
            List<String> nonCjkIds = new ArrayList<String>();
            for (int k = 0; k < text.length(); k++) {
                String id = "p" + ci + "_" + k;
                strokes.add(line(id, 100 + k * 80, 100, 150 + k * 80, 200, 0xFF112233));
                st[k] = k;
                en[k] = k;
                if (!Converter.isCjkChar(text.charAt(k))) nonCjkIds.add(id);
            }
            Fixture fx = new Fixture(strokes, 0, 0);
            fx.recText = text;
            fx.recStart = st;
            fx.recEnd = en;
            fx.mixedEnabled = true;
            fx.formulaEnabled = true;
            fx.latex = "x=1";
            Converter.Outcome out = fx.run();
            check(out.converted && !out.failed,
                    "precheck plain mixed (" + text + "): CJK converted");
            checkEq(out.text, expectedCjkTexts[ci],
                    "precheck plain mixed (" + text + "): only CJK runs converted");
            checkEq(out.removed, expectedRemoved[ci],
                    "precheck plain mixed (" + text + "): only CJK strokes removed");
            checkEq(countLatexCalls(fx.calls), 0,
                    "precheck plain mixed (" + text + "): HME never called");
            for (String keepId : nonCjkIds) {
                boolean kept = false;
                for (Stroke obj : fx.page.objects) {
                    if (keepId.equals(obj.id)) kept = true;
                }
                check(kept && !fx.page.ops.contains("remove:" + keepId),
                        "precheck plain mixed (" + text + "): non-CJK ink preserved (" + keepId + ")");
            }
        }

        // 2. Real inline formula "解得 x+1=2 成立":
        //    (a) plausible LaTeX converts both CJK and formula;
        //    (b) implausible LaTeX triggers gate and falls back to CJK-only.
        String mathLine = "解得 x+1=2 成立";
        List<Stroke> mathStrokes = new ArrayList<Stroke>();
        int[] mathStart = new int[mathLine.length()];
        int[] mathEnd = new int[mathLine.length()];
        List<String> formulaIds = new ArrayList<String>();
        int sIdx = 0;
        for (int k = 0; k < mathLine.length(); k++) {
            char ch = mathLine.charAt(k);
            if (Character.isWhitespace(ch)) {
                mathStart[k] = -1;
                mathEnd[k] = -1;
                continue;
            }
            String id = "m_" + k;
            mathStrokes.add(line(id, 100 + sIdx * 60, 100, 140 + sIdx * 60, 200, 0xFF112233));
            mathStart[k] = sIdx;
            mathEnd[k] = sIdx;
            if (!Converter.isCjkChar(ch)) formulaIds.add(id);
            sIdx++;
        }
        // (a) valid LaTeX
        Fixture mathOk = new Fixture(mathStrokes, 0, 0);
        mathOk.recText = mathLine;
        mathOk.recStart = mathStart;
        mathOk.recEnd = mathEnd;
        mathOk.mixedEnabled = true;
        mathOk.formulaEnabled = true;
        mathOk.latex = "x+1=2";
        Converter.Outcome mathOkOut = mathOk.run();
        check(mathOkOut.converted && !mathOkOut.failed,
                "precheck inline formula: valid LaTeX converts");
        checkEq(mathOkOut.text, "解得/x+1=2/成立",
                "precheck inline formula: both CJK runs and formula converted");
        checkEq(countLatexCalls(mathOk.calls), 1,
                "precheck inline formula: HME called once");
        checkEq(mathOkOut.removed, mathStrokes.size(),
                "precheck inline formula: all CJK and formula strokes replaced");

        // (b) invalid LaTeX rejected by FormulaGate -> fallback keeps formula ink and converts CJK
        Fixture mathReject = new Fixture(mathStrokes, 0, 0);
        mathReject.recText = mathLine;
        mathReject.recStart = mathStart;
        mathReject.recEnd = mathEnd;
        mathReject.mixedEnabled = true;
        mathReject.formulaEnabled = true;
        mathReject.latex = "notmath";
        Converter.Outcome mathRejectOut = mathReject.run();
        check(mathRejectOut.converted && !mathRejectOut.failed,
                "precheck inline formula reject: falls back to CJK conversion");
        checkEq(mathRejectOut.text, "解得/成立",
                "precheck inline formula reject: only CJK runs converted");
        checkEq(countLatexCalls(mathReject.calls), 1,
                "precheck inline formula reject: HME was attempted once");
        checkEq(mathRejectOut.removed, 4,
                "precheck inline formula reject: only 4 CJK strokes removed");
        for (String fid : formulaIds) {
            boolean kept = false;
            for (Stroke obj : mathReject.page.objects) {
                if (fid.equals(obj.id)) kept = true;
            }
            check(kept && !mathReject.page.ops.contains("remove:" + fid),
                    "precheck inline formula reject: formula ink preserved (" + fid + ")");
        }

        // 3. Spaced pure-CJK line with -1 space mapping:
        //    MappingCoverage.fullCoverage(text, ...) returns true and whole-line
        //    convertCjk succeeds even with mixedEnabled=false.
        check(MappingCoverage.fullCoverage("中 文", new int[]{0, -1, 2}, new int[]{1, -1, 3}, 4),
                "coverage whitespace: spaced pure CJK with -1 space has full coverage");
        check(!MappingCoverage.fullCoverage("   ", new int[]{-1, -1, -1}, new int[]{-1, -1, -1}, 2),
                "coverage whitespace: whitespace-only text rejected");
        check(!MappingCoverage.fullCoverage("中 文", new int[]{0, 2, 3}, new int[]{1, 2, 4}, 5),
                "coverage whitespace: mapped whitespace rejected");
        check(!MappingCoverage.fullCoverage("中 文", new int[]{0, -1, 2}, new int[]{1, -1, 3}, 5),
                "coverage whitespace: trailing unmapped stroke still rejected");
        List<Stroke> spacedCjkStrokes = Arrays.asList(
                line("s0", 100, 100, 180, 100, 0xFF112233),
                line("s1", 140, 100, 140, 200, 0xFF112233),
                line("s2", 300, 100, 380, 100, 0xFF112233),
                line("s3", 340, 100, 340, 200, 0xFF112233));
        Fixture spacedCjk = new Fixture(spacedCjkStrokes, 0, 1);
        spacedCjk.recText = "中 文";
        spacedCjk.recStart = new int[]{0, -1, 2};
        spacedCjk.recEnd = new int[]{1, -1, 3};
        spacedCjk.mixedEnabled = false;
        spacedCjk.formulaEnabled = false;
        Converter.Outcome spacedOut = spacedCjk.run();
        check(spacedOut.converted && !spacedOut.failed,
                "coverage whitespace: spaced pure CJK converts with mixedEnabled=false");
        checkEq(spacedOut.text, "中 文",
                "coverage whitespace: whole-line convertCjk path used");
        checkEq(spacedOut.removed, 4,
                "coverage whitespace: all 4 CJK strokes replaced");

        // 4. MixedPlanner rejects overlapping/interleaved non-CJK and CJK stroke ranges.
        MixedPlanner.GlyphLookup allGlyphs = new MixedPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return true; }
        };
        check(MixedPlanner.plan("中a", new int[]{0, 1}, new int[]{1, 2}, 3, allGlyphs) == null,
                "mixed planner overlap: CJK and trailing non-CJK sharing stroke rejected");
        check(MixedPlanner.plan("a中", new int[]{0, 1}, new int[]{1, 2}, 3, allGlyphs) == null,
                "mixed planner overlap: leading non-CJK and CJK sharing stroke rejected");
        check(MixedPlanner.plan("中a文", new int[]{2, 0, 3}, new int[]{2, 1, 3}, 4, allGlyphs) == null,
                "mixed planner overlap: interleaved non-CJK and CJK rejected");
        List<Stroke> overlapStrokes = Arrays.asList(
                line("o0", 100, 100, 180, 100, 0xFF112233),
                line("o1", 140, 100, 140, 200, 0xFF112233),
                line("o2", 220, 100, 260, 200, 0xFF112233));
        Fixture overlapFx = new Fixture(overlapStrokes, 0, 1, 1, 2);
        overlapFx.recText = "中a";
        overlapFx.mixedEnabled = true;
        overlapFx.formulaEnabled = true;
        Converter.Outcome overlapOut = overlapFx.run();
        check(!overlapOut.converted && !overlapOut.failed,
                "mixed planner overlap: converter skips overlapping non-CJK/CJK line");
        check(overlapFx.page.sameElements(overlapStrokes) && overlapFx.page.ops.isEmpty(),
                "mixed planner overlap: converter keeps all ink untouched");

        // 5. Additional precheck edge cases: function parens vs numbering,
        //    lone separator, 2D fraction bar geometry, and over-limit formula fallback.
        MixedFormulaPlanner.GlyphLookup allFormulaGlyphs = new MixedFormulaPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return true; }
        };
        List<MixedFormulaPlanner.Segment> fnSegs = MixedFormulaPlanner.plan(
                "求f(x)", new int[]{0, 1, 2, 3, 4}, new int[]{0, 1, 2, 3, 4},
                5, allFormulaGlyphs, null);
        check(fnSegs != null && fnSegs.size() == 2
                && fnSegs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA,
                "precheck edge: f(x) retained as FORMULA");
        List<MixedFormulaPlanner.Segment> numParenSegs = MixedFormulaPlanner.plan(
                "第(1)条", new int[]{0, 1, 2, 3, 4}, new int[]{0, 1, 2, 3, 4},
                5, allFormulaGlyphs, null);
        check(numParenSegs != null && numParenSegs.size() == 2
                && numParenSegs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && numParenSegs.get(1).kind == MixedFormulaPlanner.Kind.CJK,
                "precheck edge: (1) numbering downgraded to plain text");
        List<MixedFormulaPlanner.Segment> slashSep = MixedFormulaPlanner.plan(
                "男/女", new int[]{0, 1, 2}, new int[]{0, 1, 2},
                3, allFormulaGlyphs, null);
        check(slashSep != null && slashSep.size() == 2
                && slashSep.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && slashSep.get(1).kind == MixedFormulaPlanner.Kind.CJK,
                "precheck edge: lone slash separator downgraded to plain text");
        // 2D geometric fraction bar without textual operator ("中12" where strokes 1,2,3 form 1 / 2)
        final List<Geom.Box> fracBoxes = Arrays.asList(
                new Geom.Box(100, 100, 180, 200), // 中
                new Geom.Box(260, 90, 290, 130),  // numerator above bar
                new Geom.Box(240, 148, 320, 152), // wide horizontal fraction bar
                new Geom.Box(260, 170, 290, 210)  // denominator below bar
        );
        MixedFormulaPlanner.BoxLookup fracLookup = new MixedFormulaPlanner.BoxLookup() {
            public Geom.Box boxOf(int i) { return i >= 0 && i < fracBoxes.size() ? fracBoxes.get(i) : null; }
        };
        List<MixedFormulaPlanner.Segment> fracSegs = MixedFormulaPlanner.plan(
                "中12", new int[]{0, 1, 3}, new int[]{0, 2, 3},
                4, allFormulaGlyphs, fracLookup);
        check(fracSegs != null && fracSegs.size() == 2
                && fracSegs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA,
                "precheck edge: 2D fraction bar geometry retained as FORMULA");
        // Over-limit real formula (65 strokes with '+' operator): MixedFormulaPlanner
        // returns null, and Converter falls back to MixedPlanner to convert CJK only.
        int over = MixedFormulaPlanner.MAX_FORMULA_STROKES + 1;
        List<Stroke> overMathStrokes = new ArrayList<Stroke>();
        overMathStrokes.add(line("oh0", 100, 100, 180, 100, 0xFF112233));
        overMathStrokes.add(line("oh1", 140, 100, 140, 200, 0xFF112233));
        int[] overSt = new int[1 + over];
        int[] overEn = new int[1 + over];
        overSt[0] = 0; overEn[0] = 1;
        StringBuilder overSb = new StringBuilder("中");
        for (int k = 0; k < over; k++) {
            overMathStrokes.add(line("of" + k, 240 + k * 8, 100, 240 + k * 8, 200, 0xFF112233));
            overSt[1 + k] = 2 + k;
            overEn[1 + k] = 2 + k;
            overSb.append(k % 2 == 0 ? 'x' : '+');
        }
        check(MixedFormulaPlanner.plan(overSb.toString(), overSt, overEn,
                overMathStrokes.size(), allFormulaGlyphs, null) == null,
                "precheck edge: over-limit real formula returns null from MixedFormulaPlanner");
        Fixture overFallback = new Fixture(overMathStrokes, 0, 1);
        overFallback.recText = overSb.toString();
        overFallback.recStart = overSt;
        overFallback.recEnd = overEn;
        overFallback.mixedEnabled = true;
        overFallback.formulaEnabled = true;
        overFallback.latex = "x+x";
        Converter.Outcome overFallbackOut = overFallback.run();
        check(overFallbackOut.converted && !overFallbackOut.failed,
                "precheck edge: over-limit formula falls back to MixedPlanner for CJK");
        checkEq(overFallbackOut.text, "中",
                "precheck edge: over-limit fallback converts only CJK");
        checkEq(countLatexCalls(overFallback.calls), 0,
                "precheck edge: over-limit fallback never calls HME");
    }

    private static void testToolbarThemeSpec() {
        // 1. Light and dark palettes are distinct, opaque, and cover all popup surfaces/text roles.
        ToolbarThemeSpec.Palette light = ToolbarThemeSpec.palette(false);
        ToolbarThemeSpec.Palette dark = ToolbarThemeSpec.palette(true);
        check(light != null && dark != null, "toolbar theme: palettes non-null");
        check(light == ToolbarThemeSpec.LIGHT, "toolbar theme: palette(false) returns LIGHT");
        check(dark == ToolbarThemeSpec.DARK, "toolbar theme: palette(true) returns DARK");
        check(light.panelBg != dark.panelBg, "toolbar theme: panelBg differs between light and dark");
        check(light.windowBg != dark.windowBg, "toolbar theme: windowBg differs between light and dark");
        check(light.rowBg != dark.rowBg, "toolbar theme: rowBg differs between light and dark");
        check(light.titleText != dark.titleText, "toolbar theme: titleText differs between light and dark");
        check(light.bodyText != dark.bodyText, "toolbar theme: bodyText differs between light and dark");
        check(light.selectedText != dark.selectedText, "toolbar theme: selectedText differs between light and dark");
        check(light.unselectedText != dark.unselectedText, "toolbar theme: unselectedText differs between light and dark");
        check(dark.panelBg != 0xFFFFFFFF && dark.windowBg != 0xFFFFFFFF && dark.rowBg != 0xFFFAFAFA,
                "toolbar theme: dark surfaces must not use light constants");
        check((dark.panelBg >>> 24) == 0xFF && (dark.titleText >>> 24) == 0xFF
                && (dark.bodyText >>> 24) == 0xFF && (dark.selectedText >>> 24) == 0xFF,
                "toolbar theme: dark palette colors are fully opaque");
        check(dark.titleText != dark.panelBg && dark.bodyText != dark.rowBg
                && dark.selectedText != dark.unselectedText,
                "toolbar theme: dark palette maintains contrast and selection distinction");

        // 2. Host native probe takes precedence over Android context night mode.
        check(ToolbarThemeSpec.resolveDark(Boolean.TRUE, false),
                "toolbar theme: native dark overrides light context");
        check(!ToolbarThemeSpec.resolveDark(Boolean.FALSE, true),
                "toolbar theme: native light overrides dark context");
        check(ToolbarThemeSpec.resolveDark(null, true),
                "toolbar theme: null native probe falls back to dark context");
        check(!ToolbarThemeSpec.resolveDark(null, false),
                "toolbar theme: null native probe falls back to light context");

        // 3. Configuration change filter preserves native probe across non-theme changes.
        int nightNo = 0x10;  // Configuration.UI_MODE_NIGHT_NO
        int nightYes = 0x20; // Configuration.UI_MODE_NIGHT_YES
        check(!ToolbarThemeSpec.shouldResetNativeProbe(nightNo, nightNo),
                "toolbar theme: rotation/split/font change in light mode keeps native probe");
        check(!ToolbarThemeSpec.shouldResetNativeProbe(nightYes, nightYes),
                "toolbar theme: rotation/split/font change in dark mode keeps native probe");
        check(ToolbarThemeSpec.shouldResetNativeProbe(nightNo, nightYes),
                "toolbar theme: light->dark night mask change triggers reprobe");
        check(ToolbarThemeSpec.shouldResetNativeProbe(nightYes, nightNo),
                "toolbar theme: dark->light night mask change triggers reprobe");

        // 3b. Monochrome tint classifier rejects transparent and chromatic pen tints,
        // and classifies neutral light/dark grays into dark/light toolbar tones.
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0x00000000) == null,
                "toolbar theme: fully transparent black returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0x00FFFFFF) == null,
                "toolbar theme: fully transparent white returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0x40FFFFFF) == null,
                "toolbar theme: low-alpha light tint returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0x80FFFFFF) == null,
                "toolbar theme: semi-transparent white returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0x80212121) == null,
                "toolbar theme: semi-transparent dark gray returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xBFEEEEEE) == null,
                "toolbar theme: alpha just below MIN_TINT_ALPHA returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFE53935) == null,
                "toolbar theme: saturated red pen returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFFFEB3B) == null,
                "toolbar theme: saturated yellow highlighter returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF1E88E5) == null,
                "toolbar theme: saturated blue pen returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF43A047) == null,
                "toolbar theme: saturated green pen returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFFF9800) == null,
                "toolbar theme: saturated orange pen returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFE91E63) == null,
                "toolbar theme: saturated magenta pen returns null");
        check(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFE1C8C8) == null,
                "toolbar theme: chroma above MAX_TINT_CHROMA (25) returns null");

        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFFFFFFF), Boolean.TRUE,
                "toolbar theme: opaque white tint indicates dark toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFEAEAEA), Boolean.TRUE,
                "toolbar theme: light gray tint indicates dark toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFEEF1F7), Boolean.TRUE,
                "toolbar theme: slight cool-neutral light gray indicates dark toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xC0FFFFFF), Boolean.TRUE,
                "toolbar theme: alpha at MIN_TINT_ALPHA boundary accepted");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF8C8C8C), Boolean.TRUE,
                "toolbar theme: luma at DARK_TOOLBAR_LUMA_THRESHOLD (140) indicates dark toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFFE0C8C8), Boolean.TRUE,
                "toolbar theme: chroma at MAX_TINT_CHROMA (24) boundary accepted");

        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF000000), Boolean.FALSE,
                "toolbar theme: opaque black tint indicates light toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF212121), Boolean.FALSE,
                "toolbar theme: dark gray tint indicates light toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF4F555A), Boolean.FALSE,
                "toolbar theme: slight cool-neutral dark gray indicates light toolbar");
        checkEq(ToolbarThemeSpec.classifyMonochromeTintDark(0xFF8B8B8B), Boolean.FALSE,
                "toolbar theme: luma just below threshold (139) indicates light toolbar");

        // 3c. Two-phase config-change reset: clearing cached nativeDark immediately follows
        // new context night mode, and colored pen tints do not invert the resolved theme.
        Boolean cachedNativeDark = Boolean.FALSE; // previously probed light toolbar
        if (ToolbarThemeSpec.shouldResetNativeProbe(nightNo, nightYes)) {
            cachedNativeDark = null;
        }
        check(ToolbarThemeSpec.resolveDark(cachedNativeDark, true),
                "toolbar theme: clearing native probe on light->dark immediately resolves dark");
        Boolean redPenProbe = ToolbarThemeSpec.classifyMonochromeTintDark(0xFFE53935);
        check(ToolbarThemeSpec.resolveDark(redPenProbe, true),
                "toolbar theme: colored pen probe returns null and keeps dark context");
        Boolean selectionLightGrayProbe = ToolbarThemeSpec.classifyMonochromeTintDark(0xFFEAEAEA);
        check(ToolbarThemeSpec.resolveDark(selectionLightGrayProbe, false),
                "toolbar theme: monochrome selection button calibrates independent dark toolbar");

        Boolean cachedNativeLight = Boolean.TRUE; // previously probed dark toolbar
        if (ToolbarThemeSpec.shouldResetNativeProbe(nightYes, nightNo)) {
            cachedNativeLight = null;
        }
        check(!ToolbarThemeSpec.resolveDark(cachedNativeLight, false),
                "toolbar theme: clearing native probe on dark->light immediately resolves light");

        // 4. IconLoadGate cooldown retry and ready short-circuit.
        ToolbarThemeSpec.IconLoadGate gate = new ToolbarThemeSpec.IconLoadGate();
        checkEq(gate.retryCooldownMs(), ToolbarThemeSpec.DEFAULT_RETRY_COOLDOWN_MS,
                "toolbar icon gate: default cooldown is 5000ms");
        check(gate.shouldAttempt(false, false, 0L),
                "toolbar icon gate: initial attempt at t=0 allowed");
        gate.recordResult(false, false, 0L);
        check(!gate.shouldAttempt(false, false, 0L),
                "toolbar icon gate: immediate retry after failure suppressed");
        check(!gate.shouldAttempt(false, false, 4999L),
                "toolbar icon gate: retry inside cooldown suppressed");
        check(gate.shouldAttempt(false, false, 5000L),
                "toolbar icon gate: retry at cooldown boundary allowed");

        // Partial load (light loaded, dark still missing) retries after cooldown.
        gate.recordResult(true, false, 5000L);
        check(!gate.shouldAttempt(true, false, 9999L),
                "toolbar icon gate: partial load suppressed inside cooldown");
        check(gate.shouldAttempt(true, false, 10000L),
                "toolbar icon gate: partial load allowed after cooldown");

        // Backward clock jump does not stall retry forever.
        gate.recordResult(false, true, 20000L);
        check(gate.shouldAttempt(false, true, 15000L),
                "toolbar icon gate: backward clock allows retry");

        // Once both bitmaps are ready, gate immediately short-circuits.
        gate.recordResult(true, true, 20000L);
        check(!gate.shouldAttempt(true, true, 20000L),
                "toolbar icon gate: both ready short-circuits immediately");
        check(!gate.shouldAttempt(true, true, 999999L),
                "toolbar icon gate: both ready stays short-circuited");

        // If a bitmap is later recycled, cleared failure state allows immediate recovery.
        check(gate.shouldAttempt(true, false, 20001L),
                "toolbar icon gate: recycled bitmap after success recovers immediately");

        // Negative cooldown clamps safely to 0.
        ToolbarThemeSpec.IconLoadGate zeroGate = new ToolbarThemeSpec.IconLoadGate(-100L);
        checkEq(zeroGate.retryCooldownMs(), 0L, "toolbar icon gate: negative cooldown clamped to 0");
        zeroGate.recordResult(false, false, 100L);
        check(zeroGate.shouldAttempt(false, false, 100L),
                "toolbar icon gate: zero cooldown allows immediate retry");
    }

    private static void checkOcrResultEq(OcrResult actual, OcrResult expected, String label) {
        checkEq(actual.text, expected.text, label + ": text");
        checkEq(actual.confidence, expected.confidence, label + ": confidence");
        check(Arrays.equals(actual.charConfidence, expected.charConfidence), label + ": charConfidence");
        check(Arrays.equals(actual.charMargin, expected.charMargin), label + ": charMargin");
        check(Arrays.equals(actual.charStartX, expected.charStartX), label + ": charStartX");
        check(Arrays.equals(actual.charEndX, expected.charEndX), label + ": charEndX");
    }

    private static void testOcrCtcDecoderFloatBuffer() {
        // 1. Regular text (repeats, blank-separated repeat, space token, varying margins)
        final List<String> small = Arrays.asList("一", "二", "三");
        int T = 7;
        int C = 5;
        float[] logits = new float[T * C];
        int[] labels = new int[]{1, 1, 0, 1, 2, 0, 4};
        for (int t = 0; t < T; t++) {
            for (int c = 0; c < C; c++) logits[t * C + c] = 0.01f + c * 0.02f;
            logits[t * C + labels[t]] = 0.92f - t * 0.015f;
        }
        OcrResult expected = OcrCtcDecoder.decode(logits, T, C, small);
        FloatBuffer wrapped = FloatBuffer.wrap(logits);
        OcrResult fromWrapped = OcrCtcDecoder.decode(wrapped, T, C, small);
        checkOcrResultEq(fromWrapped, expected, "ctc fb regular wrapped");
        checkEq(wrapped.position(), 0, "ctc fb regular wrapped preserves position");

        // Direct native FloatBuffer (mirrors ONNX Runtime output buffer)
        FloatBuffer direct = ByteBuffer.allocateDirect(logits.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        direct.put(logits);
        direct.flip();
        OcrResult fromDirect = OcrCtcDecoder.decode(direct, T, C, small);
        checkOcrResultEq(fromDirect, expected, "ctc fb regular direct");
        checkEq(direct.position(), 0, "ctc fb regular direct preserves position");

        // 2. Empty result: blank-only and non-finite frames
        float[] blanks = new float[4 * C];
        for (int t = 0; t < 3; t++) blanks[t * C] = 0.99f;
        for (int c = 0; c < C; c++) blanks[3 * C + c] = (c % 2 == 0) ? Float.NaN : Float.POSITIVE_INFINITY;
        OcrResult emptyArr = OcrCtcDecoder.decode(blanks, 4, C, small);
        OcrResult emptyFb = OcrCtcDecoder.decode(FloatBuffer.wrap(blanks), 4, C, small);
        checkOcrResultEq(emptyFb, emptyArr, "ctc fb empty and non-finite");

        // 3. Non-single-char tokens (surrogate pair emoji + empty/null)
        List<String> mixedDict = Arrays.asList("一", "\uD83D\uDE00", "", "二");
        int mixedC = mixedDict.size() + 2;
        int mixedT = 5;
        float[] mixedLogits = new float[mixedT * mixedC];
        int[] mixedLabels = new int[]{1, 2, 3, 4, 5};
        for (int t = 0; t < mixedT; t++) {
            for (int c = 0; c < mixedC; c++) mixedLogits[t * mixedC + c] = 0.02f;
            mixedLogits[t * mixedC + mixedLabels[t]] = 0.88f;
        }
        OcrResult mixedArr = OcrCtcDecoder.decode(mixedLogits, mixedT, mixedC, mixedDict);
        OcrResult mixedFb = OcrCtcDecoder.decode(FloatBuffer.wrap(mixedLogits), mixedT, mixedC, mixedDict);
        checkEq(mixedFb.text, "一二 ", "ctc fb non-single-char skipped");
        checkOcrResultEq(mixedFb, mixedArr, "ctc fb non-single-char parity");

        // 4. Non-zero position offset with leading and trailing sentinel padding
        int lead = 11;
        int trail = 7;
        float[] padded = new float[lead + logits.length + trail];
        Arrays.fill(padded, 999f);
        System.arraycopy(logits, 0, padded, lead, logits.length);
        FloatBuffer offsetBuf = FloatBuffer.wrap(padded);
        offsetBuf.position(lead);
        OcrResult fromOffset = OcrCtcDecoder.decode(offsetBuf, T, C, small);
        checkOcrResultEq(fromOffset, expected, "ctc fb non-zero offset");
        checkEq(offsetBuf.position(), lead, "ctc fb offset preserves position");

        // 5. Invalid dimensions and insufficient remaining elements
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode((FloatBuffer) null, 1, 5, small); }
        }, "ctc fb null buffer rejected");
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(FloatBuffer.wrap(new float[5]), 1, 5, null); }
        }, "ctc fb null dict rejected");
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(FloatBuffer.wrap(new float[5]), 0, 5, small); }
        }, "ctc fb zero timeSteps rejected");
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(FloatBuffer.wrap(new float[5]), 4097, 5, small); }
        }, "ctc fb over-max timeSteps rejected");
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(FloatBuffer.wrap(new float[12]), 3, 4, small); }
        }, "ctc fb wrong classes rejected");
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(FloatBuffer.wrap(new float[T * C - 1]), T, C, small); }
        }, "ctc fb short remaining rejected");
        final FloatBuffer advancedShort = FloatBuffer.wrap(new float[T * C]);
        advancedShort.position(1);
        expectIae(new Runnable() {
            @Override public void run() { OcrCtcDecoder.decode(advancedShort, T, C, small); }
        }, "ctc fb offset short remaining rejected");
    }

    private static void testBrushProfileDominantPenName() {
        checkEq(BrushProfile.dominantPenName(null), null, "dominantPenName: null list");
        checkEq(BrushProfile.dominantPenName(new ArrayList<String>()), null,
                "dominantPenName: empty list");
        checkEq(BrushProfile.dominantPenName(Arrays.asList(null, "", null, "")), null,
                "dominantPenName: all null or empty names");
        checkEq(BrushProfile.dominantPenName(Arrays.asList("FountainPen")), "FountainPen",
                "dominantPenName: single name");
        checkEq(BrushProfile.dominantPenName(Arrays.asList(
                null, "Pencil", "", "FountainPen", "Pencil", "Calligraphy", "Pencil")),
                "Pencil", "dominantPenName: clear majority ignoring null and empty");
        checkEq(BrushProfile.dominantPenName(Arrays.asList(
                "FountainPen", "BrushPen", "FountainPen", "BrushPen")),
                "BrushPen", "dominantPenName: tie keeps latest occurring candidate (interleaved)");
        checkEq(BrushProfile.dominantPenName(Arrays.asList(
                "FountainPen", "BrushPen", "BrushPen", "FountainPen")),
                "FountainPen", "dominantPenName: tie keeps latest occurring candidate (wrapped)");
        checkEq(BrushProfile.dominantPenName(Arrays.asList(
                "Pencil", "BrushPen", "Calligraphy")),
                "Calligraphy", "dominantPenName: all counts equal keeps last candidate");
    }

    private static void testToolbarIdRegistry() {
        // 1. Limit validation and basic recording / defensive snapshot.
        expectIae(new Runnable() {
            @Override public void run() { new ToolbarIdRegistry(0); }
        }, "ToolbarIdRegistry rejects zero limit");
        expectIae(new Runnable() {
            @Override public void run() { new ToolbarIdRegistry(-5); }
        }, "ToolbarIdRegistry rejects negative limit");

        ToolbarIdRegistry reg = new ToolbarIdRegistry();
        checkEq(reg.limit(), ToolbarIdRegistry.DEFAULT_LIMIT, "default limit is 32");
        checkEq(reg.limit(), 32, "default limit literal 32");
        checkEq(reg.size(), 0, "new registry starts empty");

        reg.record(0, null);
        reg.record(-10, null);
        checkEq(reg.size(), 0, "non-positive IDs ignored");
        check(!reg.contains(0) && !reg.contains(-10), "non-positive IDs not contained");

        reg.record(101, new HashSet<Integer>(Arrays.asList(101)));
        reg.record(102, new HashSet<Integer>(Arrays.asList(101, 102)));
        checkEq(reg.size(), 2, "two IDs recorded");
        check(reg.contains(101) && reg.contains(102), "recorded IDs present");

        java.util.LinkedHashSet<Integer> snap = reg.snapshot();
        snap.clear();
        checkEq(reg.size(), 2, "mutating snapshot does not mutate registry");

        // 2. Detached IDs survive across repeated refreshes (no unconditional retainAll).
        HashSet<Integer> onlyWindowBActive = new HashSet<Integer>(Arrays.asList(102));
        for (int refresh = 0; refresh < 5; refresh++) {
            // Simulating repeated refreshes/re-records on window B while window A (101) is detached.
            reg.record(102, onlyWindowBActive);
        }
        check(reg.contains(101), "detached window A ID retained after repeated window B refreshes");
        check(reg.contains(102), "active window B ID retained");
        checkEq(reg.size(), 2, "re-recording active ID does not duplicate entry");

        // 3. Re-recording refreshes recency order so recently touched ID is evicted later.
        ToolbarIdRegistry small = new ToolbarIdRegistry(3);
        small.record(1, null);
        small.record(2, null);
        small.record(3, null);
        // Refresh 1 so order becomes [2, 3, 1].
        small.record(1, null);
        // Adding 4 should evict 2 (oldest), keeping [3, 1, 4].
        small.record(4, null);
        check(!small.contains(2), "oldest unrefreshed ID evicted first");
        check(small.contains(1) && small.contains(3) && small.contains(4),
                "refreshed ID stays ahead of older entries");
        checkEq(small.size(), 3, "bounded to configured limit");

        // 4. Exceeding 32-item bound evicts oldest inactive IDs and never evicts active IDs.
        ToolbarIdRegistry bounded = new ToolbarIdRegistry();
        HashSet<Integer> active = new HashSet<Integer>(Arrays.asList(1001, 1002));
        for (int id = 1001; id <= 1032; id++) {
            bounded.record(id, active);
        }
        checkEq(bounded.size(), 32, "registry fills to 32");
        bounded.record(1033, active);
        bounded.record(1034, active);
        checkEq(bounded.size(), 32, "registry remains capped at 32 when inactive IDs exist");
        check(bounded.contains(1001) && bounded.contains(1002),
                "oldest active IDs protected from eviction");
        check(!bounded.contains(1003) && !bounded.contains(1004),
                "oldest inactive IDs evicted first");
        check(bounded.contains(1005) && bounded.contains(1033) && bounded.contains(1034),
                "newer inactive and latest IDs retained");

        // 4b. When all 32 entries are active, none are evicted and newly recorded ID is retained.
        ToolbarIdRegistry allActiveReg = new ToolbarIdRegistry();
        HashSet<Integer> allActive = new HashSet<Integer>();
        for (int id = 2001; id <= 2032; id++) {
            allActive.add(id);
            allActiveReg.record(id, allActive);
        }
        allActiveReg.record(2033, allActive);
        checkEq(allActiveReg.size(), 33, "active IDs and newly recorded ID are all protected");
        for (int id = 2001; id <= 2033; id++) {
            check(allActiveReg.contains(id), "all-active registry retains ID " + id);
        }

        // 5. Orphaned chain self-healing with ToolbarChain.insertAfter & isValidForContainer.
        int nativePen = 10;
        int nativeSel = 20;
        int nativeEraser = 30;
        int detachedOldEntry = 5001;
        int newEntry = 5002;
        int[] containerChildIds = new int[]{nativePen, nativeSel, nativeEraser};
        int[] hostChainWithOrphan = new int[]{nativePen, nativeSel, detachedOldEntry, nativeEraser};

        // Without stripping the orphaned module ID, chain validation fails closed.
        int[] uncleanedExtended = ToolbarChain.insertAfter(hostChainWithOrphan, nativeSel, newEntry);
        check(!ToolbarChain.isValidForContainer(uncleanedExtended, containerChildIds, newEntry),
                "orphan module ID blocks chain validation if not filtered");

        // Registry retained detachedOldEntry across refreshes -> filterChain strips it and self-heals.
        ToolbarIdRegistry healReg = new ToolbarIdRegistry();
        healReg.record(detachedOldEntry, new HashSet<Integer>(Arrays.asList(detachedOldEntry)));
        // Simulate another window refreshing multiple times after detachedOldEntry left its container.
        healReg.record(6001, new HashSet<Integer>(Arrays.asList(6001)));
        healReg.record(6001, new HashSet<Integer>(Arrays.asList(6001)));
        int[] cleanedChain = ToolbarIdRegistry.filterChain(hostChainWithOrphan, healReg.snapshot());
        check(Arrays.equals(cleanedChain, new int[]{nativePen, nativeSel, nativeEraser}),
                "filterChain strips detached historical module ID while keeping native IDs");
        int[] healedExtended = ToolbarChain.insertAfter(cleanedChain, nativeSel, newEntry);
        check(ToolbarChain.isValidForContainer(healedExtended, containerChildIds, newEntry),
                "self-healed chain passes ToolbarChain.isValidForContainer");
        check(Arrays.equals(healedExtended, new int[]{nativePen, nativeSel, newEntry, nativeEraser}),
                "new entry inserted right after native selection anchor");

        // 6. Rollback scenario: stale ID recorded before removal stays filterable after writeback failure.
        int staleRollbackId = 7001;
        int retryEntryId = 7002;
        healReg.record(staleRollbackId, new HashSet<Integer>());
        int[] chainAfterFailedWriteback = new int[]{nativePen, nativeSel, staleRollbackId, nativeEraser};
        int[] retryBase = healReg.filterChain(chainAfterFailedWriteback);
        int[] retryExtended = ToolbarChain.insertAfter(retryBase, nativeSel, retryEntryId);
        check(ToolbarChain.isValidForContainer(retryExtended, containerChildIds, retryEntryId),
                "rollback stale ID filtered on retry and passes container validation");

        // 7. Unknown dangling native ID is NOT stripped and still fails closed.
        int unknownNativeId = 9999;
        int[] chainWithUnknown = new int[]{nativePen, nativeSel, unknownNativeId, nativeEraser};
        int[] filteredUnknown = ToolbarIdRegistry.filterChain(chainWithUnknown, healReg.snapshot());
        check(Arrays.equals(filteredUnknown, chainWithUnknown),
                "unknown non-owned ID is preserved by filterChain");
        int[] unknownExtended = ToolbarChain.insertAfter(filteredUnknown, nativeSel, 7003);
        check(!ToolbarChain.isValidForContainer(unknownExtended, containerChildIds, 7003),
                "unknown dangling native ID still fails closed in isValidForContainer");
    }

    private static LineImage makeTestLineImage(int width, int height, int seed) {
        byte[] gray = new byte[width * height];
        for (int i = 0; i < gray.length; i++) {
            gray[i] = (byte) ((seed * 31 + i * 7) & 0xff);
        }
        return new LineImage(width, height, gray, 0f, 0f, 1f, 6f);
    }

    private static OcrResponse makeTestOcrOk(String text) {
        int n = text.length();
        float[] cc = new float[n];
        float[] cm = new float[n];
        float[] cs = new float[n];
        float[] ce = new float[n];
        for (int i = 0; i < n; i++) {
            cc[i] = 0.95f;
            cm[i] = 0.80f;
            cs[i] = (float) i / Math.max(1, n);
            ce[i] = (float) (i + 1) / Math.max(1, n);
        }
        return OcrResponse.ok(new OcrResult(text, 0.95f, cc, cm, cs, ce));
    }

    private static void testOcrClientBufferAndSessionGuard() {
        // 1. Multi-line prefetch queue (4 lines staged during warmup) + multi-entry cache
        OcrClientBuffer buf = new OcrClientBuffer();
        LineImage img1 = makeTestLineImage(64, 32, 1);
        LineImage img2 = makeTestLineImage(64, 32, 2);
        LineImage img3 = makeTestLineImage(64, 32, 3);
        LineImage img4 = makeTestLineImage(64, 32, 4);
        LineImage img5 = makeTestLineImage(64, 32, 5);

        // Simulate 4 lines enqueued while warmUp() occupies the single worker
        check(buf.enqueuePrefetch(img1), "prefetch queue accepts line 1");
        check(buf.enqueuePrefetch(img2), "prefetch queue accepts line 2");
        check(buf.enqueuePrefetch(img3), "prefetch queue accepts line 3");
        check(buf.enqueuePrefetch(img4), "prefetch queue accepts line 4");
        checkEq(buf.pendingPrefetchSize(), 4, "prefetch queue holds all 4 lines");
        // Duplicate image does not grow or evict the queue
        LineImage img2Clone = makeTestLineImage(64, 32, 2);
        check(!buf.enqueuePrefetch(img2Clone), "prefetch queue deduplicates identical image");
        checkEq(buf.pendingPrefetchSize(), 4, "prefetch queue size unchanged after dedup");

        // Drain all 4 lines in FIFO order after warmUp() completes
        String[] labels = new String[]{"第一行", "第二行", "第三行", "第四行"};
        LineImage[] expectedOrder = new LineImage[]{img1, img2, img3, img4};
        for (int i = 0; i < 4; i++) {
            LineImage polled = buf.pollPrefetch();
            check(polled == expectedOrder[i], "prefetch drains line " + (i + 1) + " in FIFO order");
            // Re-submitting the currently in-flight image is deduplicated
            check(!buf.enqueuePrefetch(expectedOrder[i]), "in-flight prefetch image deduplicated");
            buf.storeCache(polled, makeTestOcrOk(labels[i]), 1000000L * (i + 1));
            buf.completeInFlightPrefetch(polled);
        }
        checkEq(buf.pendingPrefetchSize(), 0, "prefetch queue drained empty");
        checkEq(buf.cacheSize(), 4, "cache holds all 4 prefetched results");
        check(!buf.enqueuePrefetch(img1), "already-cached image skipped by enqueuePrefetch");

        // All 4 lines hit takeCache using fresh LineImage clones (exact byte match)
        for (int i = 0; i < 4; i++) {
            LineImage query = makeTestLineImage(64, 32, i + 1);
            OcrResponse hit = buf.takeCache(query);
            check(hit != null && hit.isOk(), "takeCache hits line " + (i + 1));
            checkEq(hit.result.text, labels[i], "takeCache returns exact text for line " + (i + 1));
            check(buf.takeCache(query) == null, "takeCache consumes entry for line " + (i + 1));
        }
        checkEq(buf.cacheSize(), 0, "cache empty after consuming all 4 lines");
        checkEq(buf.cacheAgeMs(5000000L), -1L, "cacheAgeMs returns -1 when empty");

        // Submitting a 5th distinct image evicts oldest unexecuted queue entry (line 1)
        check(buf.enqueuePrefetch(img1), "re-enqueue line 1");
        check(buf.enqueuePrefetch(img2), "re-enqueue line 2");
        check(buf.enqueuePrefetch(img3), "re-enqueue line 3");
        check(buf.enqueuePrefetch(img4), "re-enqueue line 4");
        check(buf.enqueuePrefetch(img5), "enqueue line 5 evicts oldest");
        checkEq(buf.pendingPrefetchSize(), OcrClientBuffer.MAX_PREFETCH_QUEUE, "queue bounded to 4");
        LineImage[] afterEvict = new LineImage[]{img2, img3, img4, img5};
        for (int i = 0; i < 4; i++) {
            LineImage polled = buf.pollPrefetch();
            check(polled == afterEvict[i], "bounded queue retains lines 2..5 in order at " + i);
            buf.completeInFlightPrefetch(polled);
        }

        // Bounded LRU cache (cap 8) and non-ok rejection
        buf.storeCache(img1, OcrResponse.failure(OcrProtocol.STATUS_ERROR, "err"), 10L);
        checkEq(buf.cacheSize(), 0, "non-ok response is never cached");
        for (int i = 1; i <= 8; i++) {
            buf.storeCache(makeTestLineImage(48, 24, 100 + i), makeTestOcrOk("字" + i), 1000000L * i);
        }
        checkEq(buf.cacheSize(), OcrClientBuffer.MAX_CACHE_ENTRIES, "cache holds up to 8 entries");
        // Touch entry 1 so entry 2 becomes LRU
        check(buf.hasCached(makeTestLineImage(48, 24, 101)), "entry 1 present and touched");
        buf.storeCache(makeTestLineImage(48, 24, 109), makeTestOcrOk("字9"), 9000000L);
        checkEq(buf.cacheSize(), OcrClientBuffer.MAX_CACHE_ENTRIES, "cache stays bounded at 8");
        check(buf.takeCache(makeTestLineImage(48, 24, 102)) == null, "LRU entry 2 evicted");
        OcrResponse hit1 = buf.takeCache(makeTestLineImage(48, 24, 101));
        OcrResponse hit9 = buf.takeCache(makeTestLineImage(48, 24, 109));
        check(hit1 != null && "字1".equals(hit1.result.text), "MRU-touched entry 1 retained");
        check(hit9 != null && "字9".equals(hit9.result.text), "newly stored entry 9 retained");
        buf.clearCache();
        checkEq(buf.cacheSize(), 0, "clearCache empties all entries");

        // 2. Main-thread single-batch wait budget (4-line cache miss)
        buf.beginMainThreadBatch();
        check(buf.isMainThreadBatchActive(), "main-thread batch active");
        checkEq(buf.remainingMainThreadWaitMs(), (long) OcrProtocol.MAIN_THREAD_WAIT_MS,
                "initial batch budget is MAIN_THREAD_WAIT_MS");
        long totalAllocated = 0L;
        long w1 = buf.allocateMainThreadWaitMs(OcrProtocol.REQUEST_TIMEOUT_MS);
        checkEq(w1, (long) OcrProtocol.MAIN_THREAD_WAIT_MS, "line 1 allocated full 200ms");
        totalAllocated += w1;
        // Line 1 times out and exhausts the 200ms budget
        buf.consumeMainThreadWaitMs(w1);
        for (int line = 2; line <= 4; line++) {
            long w = buf.allocateMainThreadWaitMs(OcrProtocol.REQUEST_TIMEOUT_MS);
            checkEq(w, 0L, "line " + line + " gets 0ms wait after budget exhaustion");
            totalAllocated += w;
        }
        check(totalAllocated <= OcrProtocol.MAIN_THREAD_WAIT_MS,
                "total batch allocated wait strictly <= MAIN_THREAD_WAIT_MS");

        // Partial consumption across 4 lines strictly bounded by 200ms
        buf.beginMainThreadBatch(500L); // clamped to 200ms
        checkEq(buf.remainingMainThreadWaitMs(), (long) OcrProtocol.MAIN_THREAD_WAIT_MS,
                "oversized batch budget clamped to MAIN_THREAD_WAIT_MS");
        long p1 = buf.allocateMainThreadWaitMs(800L);
        checkEq(p1, 200L, "partial batch line 1 cap 200ms");
        buf.consumeMainThreadWaitMs(75L);
        long p2 = buf.allocateMainThreadWaitMs(800L);
        checkEq(p2, 125L, "partial batch line 2 remaining 125ms");
        buf.consumeMainThreadWaitMs(85L);
        long p3 = buf.allocateMainThreadWaitMs(800L);
        checkEq(p3, 40L, "partial batch line 3 remaining 40ms");
        buf.consumeMainThreadWaitMs(40L);
        long p4 = buf.allocateMainThreadWaitMs(800L);
        checkEq(p4, 0L, "partial batch line 4 exhausted -> 0ms");
        buf.endMainThreadBatch();
        check(!buf.isMainThreadBatchActive(), "main-thread batch ended");
        checkEq(buf.allocateMainThreadWaitMs(800L), (long) OcrProtocol.MAIN_THREAD_WAIT_MS,
                "standalone call after batch end capped at MAIN_THREAD_WAIT_MS");

        // 3. Connection generation & identity guard race simulation
        OcrClientBuffer.SessionGuard<Object, Object, Object> guard =
                new OcrClientBuffer.SessionGuard<Object, Object, Object>();
        Object conn1 = new Object();
        Object binder1 = new Object();
        Object death1 = new Object();
        Object conn2 = new Object();
        Object binder2 = new Object();
        Object death2 = new Object();

        checkEq(guard.beginBind(conn1), 1L, "generation 1 bind started");
        check(guard.isBindingOrBound() && !guard.isBound(), "gen 1 binding before connected");
        check(guard.onConnected(conn1, binder1, death1), "gen 1 connected");
        check(guard.isBound(), "gen 1 bound");

        // Switch to generation 2 (e.g. gen 1 dropped and immediately rebound)
        OcrClientBuffer.DropResult<Object, Object, Object> drop1 =
                guard.drop(conn1, null, "disconnected");
        check(drop1 != null && drop1.generation == 1L && drop1.unlinkDeath && drop1.unbind,
                "gen 1 legitimate drop cleans up with unlinkDeath and unbind");
        checkEq(guard.beginBind(conn2), 2L, "generation 2 bind started");
        check(!guard.onConnected(conn1, binder1, death1),
                "stale gen 1 onConnected rejected while gen 2 binding");
        check(guard.onConnected(conn2, binder2, death2), "gen 2 connected");

        // Delayed generation 1 callbacks must all be rejected; gen 2 remains active
        check(guard.drop(conn1, null, "disconnected") == null,
                "stale gen 1 onServiceDisconnected rejected");
        check(guard.drop(conn1, null, "binding-died") == null,
                "stale gen 1 onBindingDied rejected");
        check(guard.drop(conn1, null, "null-binding") == null,
                "stale gen 1 onNullBinding rejected");
        check(guard.drop(null, binder1, "DeadObjectException") == null,
                "stale gen 1 transport failure rejected");
        check(guard.drop(conn1, binder1, "death") == null,
                "stale gen 1 binderDied rejected");
        check(guard.isBound() && guard.activeConnection() == conn2
                && guard.activeBinder() == binder2 && guard.activeDeathRecipient() == death2
                && guard.currentGeneration() == 2L,
                "gen 2 remains intact after all stale gen 1 events");

        // Active generation 2 death event cleans up and marks unlinkToDeath required
        OcrClientBuffer.DropResult<Object, Object, Object> drop2 =
                guard.drop(conn2, binder2, "death");
        check(drop2 != null, "gen 2 binderDied accepted");
        checkEq(drop2.generation, 2L, "gen 2 drop reports generation 2");
        check(drop2.connection == conn2 && drop2.binder == binder2
                && drop2.deathRecipient == death2, "gen 2 drop carries exact handles");
        check(drop2.unlinkDeath && drop2.unbind, "gen 2 drop marks unlinkToDeath and unbind");
        check(!guard.isBound() && !guard.isBindingOrBound(), "guard cleared after gen 2 drop");
        check(guard.drop(conn2, binder2, "death") == null, "duplicate gen 2 drop ignored");

        // 4. 显式可复用解绑与终态关闭状态机验证
        Object conn3 = new Object();
        Object binder3 = new Object();
        Object death3 = new Object();
        Object conn4 = new Object();
        Object binder4 = new Object();
        Object death4 = new Object();

        check(!guard.isClosed(), "显式解绑前状态机未关闭");
        checkEq(guard.beginBind(conn3), 3L, "第 3 代绑定开始");
        check(guard.onConnected(conn3, binder3, death3), "第 3 代绑定连接成功");
        OcrClientBuffer.DropResult<Object, Object, Object> unbind3 =
                guard.unbind("conversion-disabled");
        check(unbind3 != null && unbind3.generation == 3L
                && unbind3.connection == conn3 && unbind3.binder == binder3
                && unbind3.unlinkDeath && unbind3.unbind
                && "conversion-disabled".equals(unbind3.reason),
                "显式解绑应返回第 3 代完整清理句柄");
        check(!guard.isBound() && !guard.isBindingOrBound() && !guard.isClosed(),
                "显式解绑后连接清空但仍保持未关闭状态");
        check(!guard.onConnected(conn3, binder3, death3),
                "显式解绑后旧连接迟到的 onConnected 必须被拒绝");
        check(guard.unbind("conversion-disabled") == null,
                "重复显式解绑应幂等返回 null");

        // 显式解绑后允许自动重连（第 4 代）
        checkEq(guard.beginBind(conn4), 4L, "显式解绑后允许重新发起第 4 代绑定");
        check(guard.isBindingOrBound() && !guard.isBound(), "第 4 代处于绑定中状态");

        // 在第 4 代尚未回调 onConnected 时执行终态关闭
        OcrClientBuffer.DropResult<Object, Object, Object> close4 = guard.close("close");
        check(close4 != null && close4.generation == 4L
                && close4.connection == conn4 && close4.binder == null
                && !close4.unlinkDeath && close4.unbind
                && "close".equals(close4.reason),
                "绑定中关闭应返回需要 unbind 但无需 unlinkDeath 的清理结果");
        check(guard.isClosed() && !guard.isBound() && !guard.isBindingOrBound(),
                "终态关闭后 isClosed 为真且无活跃连接");
        check(!guard.onConnected(conn4, binder4, death4),
                "终态关闭后异步到达的 onConnected 必须被拒绝，不能重新建立有效绑定");
        check(!guard.isBound() && guard.activeBinder() == null,
                "拒绝迟到连接回调后仍保持未绑定状态");
        checkEq(guard.beginBind(new Object()), -1L,
                "终态关闭后禁止再次发起绑定");
        check(guard.close("close") == null,
                "终态关闭重复调用应幂等返回 null");

        // 验证缓冲区缓存与待预取队列在解绑/关闭时可完整清空
        buf.storeCache(img1, makeTestOcrOk("测试"), 300000000L);
        buf.enqueuePrefetch(img2);
        check(buf.cacheSize() > 0 && buf.pendingPrefetchSize() > 0,
                "清空前缓冲区应存在缓存与待预取项");
        buf.clearCache();
        buf.clearPrefetchQueue();
        checkEq(buf.cacheSize(), 0, "清空后结果缓存应归零");
        checkEq(buf.pendingPrefetchSize(), 0, "清空后待预取队列应归零");
    }

    private static void testFaultLogPolicy() {
        // 1. First log, periodic backoff, and upper-limit protection.
        FaultLogPolicy policy = new FaultLogPolicy(4, 3);
        checkEq(policy.occurrences(), 0, "fault log initial occurrences");
        checkEq(policy.loggedCount(), 0, "fault log initial logged");
        check(!policy.isLimitReached(), "fault log initial not at limit");

        check(policy.shouldLog(), "fault log emits on first occurrence");
        checkEq(policy.occurrences(), 1, "fault log occurrences=1");
        checkEq(policy.loggedCount(), 1, "fault log logged=1");

        check(!policy.shouldLog(), "fault log suppresses occurrence 2");
        check(!policy.shouldLog(), "fault log suppresses occurrence 3");
        check(policy.shouldLog(), "fault log emits on interval occurrence 4");
        checkEq(policy.loggedCount(), 2, "fault log logged=2");

        check(!policy.shouldLog(), "fault log suppresses occurrence 5");
        check(!policy.shouldLog(), "fault log suppresses occurrence 6");
        check(!policy.shouldLog(), "fault log suppresses occurrence 7");
        check(policy.shouldLog(), "fault log emits on interval occurrence 8 (reaches cap)");
        checkEq(policy.loggedCount(), 3, "fault log logged=3");
        check(policy.isLimitReached(), "fault log reached maxLogs cap");

        for (int i = 0; i < 100; i++) {
            check(!policy.shouldLog(), "fault log stays silent after cap (" + i + ")");
        }
        checkEq(policy.loggedCount(), 3, "fault log loggedCount remains capped");
        checkEq(policy.occurrences(), 108, "fault log still tracks total occurrences");

        // 2. Non-positive constructor bounds clamp safely to 1.
        FaultLogPolicy clamped = new FaultLogPolicy(0, 0);
        check(clamped.shouldLog(), "clamped policy emits once");
        check(!clamped.shouldLog(), "clamped policy stops at maxLogs=1");
        check(clamped.isLimitReached(), "clamped policy reaches limit after 1");

        // 3. Exception name sanitization and root-cause extraction.
        checkEq(FaultLogPolicy.safeExceptionName(null), "unknown", "safeExceptionName null");
        checkEq(FaultLogPolicy.safeExceptionName(new IllegalStateException("user secret 汉字")),
                "IllegalStateException", "safeExceptionName strips message and user text");
        checkEq(FaultLogPolicy.safeExceptionName(new IllegalStateException("msg"), 10),
                "IllegalSta", "safeExceptionName truncates to maxLen");

        Exception leaf = new IllegalArgumentException("bad");
        Exception mid = new RuntimeException("wrap", leaf);
        Exception top = new Exception("outer", mid);
        checkEq(FaultLogPolicy.safeRootCauseName(top, 36), "IllegalArgumentException",
                "safeRootCauseName unwraps nested cause");
        checkEq(FaultLogPolicy.safeRootCauseName(null, 36), "unknown",
                "safeRootCauseName handles null");
        checkEq(FaultLogPolicy.safeRootCauseName(leaf, 8), "IllegalA",
                "safeRootCauseName enforces maxLen");
    }

    private static void testSelectionFailureStateDistinction() {
        // 1. SelectionPolicy distinguishes getObjectList reflection failure from
        //    object-not-on-live-page and page-not-active.
        SelectionPolicy.Observation liveReadFail = new SelectionPolicy.Observation(
                SelectionMode.RECT, SelectionMode.TYPE_RECTANGLE, 1, 2, 2,
                false, false, 0, true);
        checkEq(SelectionPolicy.check(liveReadFail), "page-object-list-failed",
                "SelectionPolicy reports page-object-list-failed when getObjectList throws");

        SelectionPolicy.Observation notLive = new SelectionPolicy.Observation(
                SelectionMode.RECT, SelectionMode.TYPE_RECTANGLE, 1, 2, 2,
                true, false, 0, false);
        checkEq(SelectionPolicy.check(notLive), "object-not-on-live-page",
                "SelectionPolicy still reports object-not-on-live-page when live list succeeded");

        SelectionPolicy.Observation valid = new SelectionPolicy.Observation(
                SelectionMode.RECT, SelectionMode.TYPE_RECTANGLE, 1, 2, 2,
                true, true, 2, false);
        checkEq(SelectionPolicy.check(valid), null,
                "SelectionPolicy accepts valid selection when liveListReadFailed=false");

        // 2. SelectionBatch aborts cleanly without touching the page when planGroup
        //    reports an explicit HWR failure instead of treating it as empty text.
        final ArrayList<String> pageObjects = new ArrayList<String>(Arrays.asList("s1", "s2"));
        final int[] mutCount = new int[]{0};
        Replacement.PageOps<String> pageOps = new Replacement.PageOps<String>() {
            @Override public boolean append(String obj) {
                mutCount[0]++;
                return pageObjects.add(obj);
            }
            @Override public boolean remove(String obj) {
                mutCount[0]++;
                return pageObjects.remove(obj);
            }
        };
        SelectionBatch.Planner<String> failingHwrPlanner = new SelectionBatch.Planner<String>() {
            @Override public SelectionBatch.Plan<String> planGroup(List<String> selected) {
                return SelectionBatch.Plan.failure("hwr-failed");
            }
            @Override public SelectionBatch.Plan<String> planLine(List<String> line) {
                throw new AssertionError("planLine must not run after group hwr-failed");
            }
        };
        Geom.BoxOf<String> boxOf = new Geom.BoxOf<String>() {
            @Override public Geom.Box boxOf(String o) {
                return new Geom.Box(0f, 0f, 50f, 50f);
            }
        };
        SelectionBatch.Result<String> res = SelectionBatch.convert(
                new ArrayList<String>(pageObjects), failingHwrPlanner, boxOf, pageOps, null);
        check(!res.ok, "SelectionBatch fails when group HWR fails");
        checkEq(res.error, "group-not-convertible:hwr-failed",
                "SelectionBatch propagates explicit group hwr-failed reason");
        checkEq(mutCount[0], 0, "SelectionBatch leaves original strokes untouched on hwr-failed");
        checkEq(pageObjects.size(), 2, "original page objects preserved");
    }

    private static void testInlineRewriteAndBidirectionalOverlap() {
        PageTypography.KeyOf<Object> strKey = new PageTypography.KeyOf<Object>() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey(String.valueOf(o), 0);
            }
        };

        // 1. Erase head character and rewrite in place at original head X.
        PageTypography<String> headTypo = new PageTypography<String>();
        headTypo.ensureGroup(101L);
        headTypo.recordLine(100f, 300f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("c0"),
                        Arrays.asList(strKey.keyOf("c0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("c1"),
                        Arrays.asList(strKey.keyOf("c1"))),
                new PageTypography.CharSlot<String>(342f, Arrays.asList("c2"),
                        Arrays.asList(strKey.keyOf("c2")))));
        headTypo.onObjectsRemoved(Arrays.asList("c0"), strKey);
        checkEq(headTypo.lineCount(), 1, "inline head erase: line remains tracked");

        Geom.Box[] headRewrite = new Geom.Box[]{new Geom.Box(102, 255, 198, 355)}; // cx=150, cy=305, em=100
        Geom.LineAnchor headAnchor = headTypo.resolveAnchor("甲", headRewrite);
        check(headAnchor != null && Math.abs(headAnchor.em - 100f) < 0.01f
                && Math.abs(headAnchor.centerY - 300f) < 0.01f
                && Math.abs(headAnchor.startCenterX - 150f) < 0.01f,
                "inline head rewrite: reuses line em & centerY and keeps head startCenterX");

        // Recording the rewritten head char restores sorted chars so a new line snaps to 150.
        headTypo.recordLine(100f, 300f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("c0_new"),
                        Arrays.asList(strKey.keyOf("c0_new")))));
        Geom.LineAnchor nextLineSnap = headTypo.resolveAnchor("新", new Geom.Box[]{
                new Geom.Box(105, 420, 205, 520)}); // cx=155 near 150
        check(nextLineSnap != null && Math.abs(nextLineSnap.startCenterX - 150f) < 0.01f,
                "inline head rewrite: merged chars stay centerX-sorted for left-margin snap");

        // 2. Erase middle character and rewrite in gap with +0.25*em downward Y offset.
        PageTypography<String> midTypo = new PageTypography<String>();
        midTypo.ensureGroup(102L);
        midTypo.recordLine(100f, 300f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("m0"),
                        Arrays.asList(strKey.keyOf("m0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("m1"),
                        Arrays.asList(strKey.keyOf("m1"))),
                new PageTypography.CharSlot<String>(342f, Arrays.asList("m2"),
                        Arrays.asList(strKey.keyOf("m2")))));
        midTypo.onObjectsRemoved(Arrays.asList("m1"), strKey);
        checkEq(midTypo.lineCount(), 1, "inline mid erase: line remains tracked");

        // Written at cx=240 (slightly left of 150+96=246, still >= 65 from 150 and 342)
        // and rawCy=325 (+0.25 * em below 300).
        Geom.Box[] midRewrite = new Geom.Box[]{new Geom.Box(190, 275, 290, 375)};
        Geom.LineAnchor midAnchor = midTypo.resolveAnchor("乙", midRewrite);
        float expectedMinCx = 150f + 100f * Geom.CHAR_PITCH_RATIO;
        check(midAnchor != null && Math.abs(midAnchor.em - 100f) < 0.01f
                && Math.abs(midAnchor.centerY - 300f) < 0.01f
                && Math.abs(midAnchor.startCenterX - expectedMinCx) < 0.01f
                && Math.abs(midAnchor.minCenterX - expectedMinCx) < 0.01f,
                "inline mid rewrite: snaps to original centerY (+0.25em offset) and respects leftSlot+pitch");
        Geom.Box[] midCells = Geom.layoutMappedCells("乙", midRewrite, midAnchor);
        check(midCells != null && Math.abs(midCells[0].centerY() - 300f) < 0.01f
                && Math.abs(midCells[0].centerX() - expectedMinCx) < 0.01f,
                "inline mid rewrite: layoutMappedCells places char cleanly back in gap");

        // Writing directly on top of an existing slot (< 0.65*em horizontal distance)
        // must NOT match inline rewrite and must instead avoid vertical overlap.
        Geom.Box[] onTopOfSlot = new Geom.Box[]{new Geom.Box(105, 275, 205, 375)}; // cx=155 near 150, cy=325
        Geom.LineAnchor onTopAnchor = midTypo.resolveAnchor("丙", onTopOfSlot);
        check(onTopAnchor != null && Math.abs(onTopAnchor.centerY - 300f) >= (100f + onTopAnchor.em) * 0.56f - 0.01f,
                "inline guard: writing on occupied slot falls through to vertical overlap avoidance");

        // 3. Writing tightly ABOVE an existing line pushes upward to maintain >= 0.56*(r.em+targetEm).
        PageTypography<String> aboveTypo = new PageTypography<String>();
        aboveTypo.ensureGroup(103L);
        aboveTypo.recordLine(100f, 300f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("a0"),
                        Arrays.asList(strKey.keyOf("a0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("a1"),
                        Arrays.asList(strKey.keyOf("a1"))),
                new PageTypography.CharSlot<String>(342f, Arrays.asList("a2"),
                        Arrays.asList(strKey.keyOf("a2")))));
        Geom.Box[] tightAbove = new Geom.Box[]{
                new Geom.Box(100, 175, 200, 275),
                new Geom.Box(200, 175, 300, 275)}; // rawCy=225 < 300, dist=75 < 112
        Geom.LineAnchor aboveAnchor = aboveTypo.resolveAnchor("标题", tightAbove);
        float minAboveDist = (100f + aboveAnchor.em) * 0.56f;
        check(aboveAnchor != null && aboveAnchor.centerY < 300f
                && (300f - aboveAnchor.centerY) >= minAboveDist - 0.01f,
                "bidirectional overlap: tight write above existing line shifts upward safely");

        // 4. Out-of-order recording (lower line first, then upper line) + sandwich insertion.
        // 4a. Tight sandwich where gap cannot fit a new line -> shifts below lower line without overlapping either.
        PageTypography<String> sandwichTight = new PageTypography<String>();
        sandwichTight.ensureGroup(104L);
        sandwichTight.recordLine(100f, 400f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("lo0"),
                        Arrays.asList(strKey.keyOf("lo0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("lo1"),
                        Arrays.asList(strKey.keyOf("lo1")))));
        sandwichTight.recordLine(100f, 220f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("hi0"),
                        Arrays.asList(strKey.keyOf("hi0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("hi1"),
                        Arrays.asList(strKey.keyOf("hi1")))));
        Geom.Box[] midTight = new Geom.Box[]{
                new Geom.Box(100, 260, 200, 360),
                new Geom.Box(200, 260, 300, 360)}; // rawCy=310 between 220 and 400 (gap 180 < 224)
        Geom.LineAnchor tightAnchor = sandwichTight.resolveAnchor("夹层", midTight);
        float tightMinDist = (100f + tightAnchor.em) * 0.56f;
        check(tightAnchor != null
                && Math.abs(tightAnchor.centerY - 220f) >= tightMinDist - 0.01f
                && Math.abs(tightAnchor.centerY - 400f) >= tightMinDist - 0.01f,
                "bidirectional overlap: out-of-order tight sandwich avoids both upper and lower lines");

        // 4b. Spacious sandwich where gap CAN fit a new line, written tightly above lower line ->
        //     shifts upward cleanly inside the gap without overlapping either line.
        PageTypography<String> sandwichRoomy = new PageTypography<String>();
        sandwichRoomy.ensureGroup(105L);
        sandwichRoomy.recordLine(100f, 460f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("rlo0"),
                        Arrays.asList(strKey.keyOf("rlo0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("rlo1"),
                        Arrays.asList(strKey.keyOf("rlo1")))));
        sandwichRoomy.recordLine(100f, 180f, Arrays.asList(
                new PageTypography.CharSlot<String>(150f, Arrays.asList("rhi0"),
                        Arrays.asList(strKey.keyOf("rhi0"))),
                new PageTypography.CharSlot<String>(246f, Arrays.asList("rhi1"),
                        Arrays.asList(strKey.keyOf("rhi1")))));
        Geom.Box[] midRoomy = new Geom.Box[]{
                new Geom.Box(100, 340, 200, 440),
                new Geom.Box(200, 340, 300, 440)}; // rawCy=390, 70px above 460 (<112), room above
        Geom.LineAnchor roomyAnchor = sandwichRoomy.resolveAnchor("插行", midRoomy);
        float roomyMinDist = (100f + roomyAnchor.em) * 0.56f;
        check(roomyAnchor != null
                && roomyAnchor.centerY > 180f && roomyAnchor.centerY < 460f
                && (roomyAnchor.centerY - 180f) >= roomyMinDist - 0.01f
                && (460f - roomyAnchor.centerY) >= roomyMinDist - 0.01f,
                "bidirectional overlap: out-of-order roomy sandwich shifts upward cleanly into gap");
    }

    private static Stroke closedRectStroke(String id, float left, float top, float right, float bottom) {
        return new Stroke(id, Arrays.asList(
                new Geom.Point(left, top),
                new Geom.Point(right, top),
                new Geom.Point(right, bottom),
                new Geom.Point(left, bottom),
                new Geom.Point(left + 2f, top + 2f)), 0xFF111111);
    }

    private static List<Stroke> makeCharBox(String prefix, float x0, float y0, float w, float h) {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        out.add(line(prefix + "h1", x0, y0 + 10f, x0 + w, y0 + 10f, 0xFF111111));
        out.add(line(prefix + "v1", x0 + w * 0.5f, y0, x0 + w * 0.5f, y0 + h, 0xFF111111));
        out.add(line(prefix + "h2", x0, y0 + h - 10f, x0 + w, y0 + h - 10f, 0xFF111111));
        return out;
    }

    private static void checkAllNonAnnotation(List<Stroke> strokes, String label) {
        List<List<Geom.Point>> pts = pointsOf(strokes);
        for (int i = 0; i < pts.size(); i++) {
            check(!MarkerFilter.isAnnotation(pts.get(i), pts),
                    label + ": stroke " + i + " (" + strokes.get(i).id + ") kept as ink");
        }
    }

    private static void testMarkerFilterScaleAndGlyphAspect() {
        // 1. TextRunGuard: natural handwritten "一" (aspect 6.0 and 12.0) and flat "二" (aspect 3.2)
        // must pass, while narrow half-glyph splits (< 0.35) and overly wide lines (> MAX_WIDTH_RATIO)
        // remain rejected.
        List<List<Geom.Point>> guardPts = new ArrayList<List<Geom.Point>>();
        // Char 0: normal CJK (~60x66)
        guardPts.add(line("g0a", 100, 100, 160, 100, 0xFF111111).pts);
        guardPts.add(line("g0b", 130, 100, 130, 166, 0xFF111111).pts);
        // Char 1: natural slanted "一" (60x10 -> aspect 6.0)
        guardPts.add(line("g1a", 190, 138, 250, 128, 0xFF111111).pts);
        // Char 2: flat "二" (64x20 -> aspect 3.2)
        guardPts.add(line("g2a", 285, 122, 338, 122, 0xFF111111).pts);
        guardPts.add(line("g2b", 280, 142, 344, 142, 0xFF111111).pts);
        // Char 3: flatter "一" (60x5 -> aspect 12.0)
        guardPts.add(line("g3a", 370, 135, 430, 130, 0xFF111111).pts);
        // Char 4: normal CJK (~60x66)
        guardPts.add(line("g4a", 460, 100, 520, 100, 0xFF111111).pts);
        guardPts.add(line("g4b", 490, 100, 490, 166, 0xFF111111).pts);
        // Char 5: narrow half-glyph split (18x66 -> aspect 0.27 < 0.35)
        guardPts.add(line("g5a", 550, 100, 568, 100, 0xFF111111).pts);
        guardPts.add(line("g5b", 558, 100, 558, 166, 0xFF111111).pts);
        // Char 6: overly wide line (180x8 -> > medianSize * MAX_WIDTH_RATIO)
        guardPts.add(line("g6a", 600, 134, 780, 126, 0xFF111111).pts);

        int[] gStart = new int[]{0, 2, 3, 5, 6, 8, 10};
        int[] gEnd = new int[]{1, 2, 4, 5, 7, 9, 10};
        boolean[] gOk = TextRunGuard.acceptable(guardPts, gStart, gEnd, 0, 6);
        check(gOk[0] && gOk[4], "aspect guard: normal CJK glyphs accepted");
        check(gOk[1], "aspect guard: natural slanted 一 (aspect 6.0) accepted");
        check(gOk[2], "aspect guard: flat 二 (aspect 3.2) accepted");
        check(gOk[3], "aspect guard: very flat 一 (aspect 12.0) accepted");
        check(!gOk[5], "aspect guard: narrow half-width split (< 0.35) still rejected");
        check(!gOk[6], "aspect guard: overly wide line (> MAX_WIDTH_RATIO) still rejected");

        // 2. Selection conversion & OcrTextAligner.spatialFallback with "工一二工":
        // "一" has aspect ~6.0 (60x10), "二" has aspect ~3.2 (64x20).
        List<Stroke> flatLine = new ArrayList<Stroke>();
        flatLine.addAll(makeCharBox("fl0", 100f, 100f, 60f, 66f)); // 0..2
        flatLine.add(line("fl1_yi", 190f, 138f, 250f, 128f, 0xFF111111)); // 3 (60x10, aspect 6.0)
        flatLine.add(line("fl2_er1", 285f, 122f, 338f, 122f, 0xFF111111)); // 4
        flatLine.add(line("fl2_er2", 280f, 142f, 344f, 142f, 0xFF111111)); // 5 (64x20, aspect 3.2)
        flatLine.addAll(makeCharBox("fl3", 374f, 100f, 60f, 66f)); // 6..8

        Fixture selFlat = new Fixture(flatLine);
        selFlat.recText = "工一二工";
        selFlat.recStart = new int[]{0, 3, 4, 6};
        selFlat.recEnd = new int[]{2, 3, 5, 8};
        Converter.SelectionOutcome<Stroke> selOut = selFlat.runSelection(false, true);
        check(selOut.outcome.converted && "text".equals(selOut.mode),
                "selection conversion: line containing 一 and 二 converts");
        checkEq(selOut.outcome.removed, flatLine.size(),
                "selection conversion: all strokes incl. 一 and 二 replaced");
        check(selOut.kept.isEmpty(),
                "selection conversion: no handwritten 一/二 left behind");

        // OcrTextAligner.spatialFallback path with the same "工一二工" line.
        List<List<Geom.Point>> flatPts = pointsOf(flatLine);
        LineImage flatImg = OcrLineRenderer.render(flatPts);
        check(flatImg != null, "spatialFallback flat glyphs: line renders");
        Geom.Box[] flatCharBoxes = new Geom.Box[]{
                new Geom.Box(100f, 100f, 160f, 166f),
                new Geom.Box(190f, 128f, 250f, 138f),
                new Geom.Box(280f, 122f, 344f, 142f),
                new Geom.Box(374f, 100f, 434f, 166f)
        };
        int flatSteps = Math.max(8, OcrPreprocessor.paddedWidth(
                OcrPreprocessor.resizedWidth(flatImg.width, flatImg.height)) / 8);
        float[] fcc = new float[4];
        float[] fcm = new float[4];
        float[] fcs = new float[4];
        float[] fce = new float[4];
        for (int i = 0; i < 4; i++) {
            fcc[i] = 0.96f;
            fcm[i] = 0.88f;
            float cx = flatImg.projectX(flatCharBoxes[i].centerX());
            int step = Math.max(0, Math.min(flatSteps - 1, (int) Math.floor(cx * flatSteps)));
            fcs[i] = step / (float) flatSteps;
            fce[i] = (step + 1f) / (float) flatSteps;
        }
        OcrResult flatOcr = new OcrResult("工一二工", 0.96f, fcc, fcm, fcs, fce);
        String badHwrText = "abcdefghij";
        int[] badStart = new int[badHwrText.length()];
        int[] badEnd = new int[badHwrText.length()];
        for (int i = 0; i < badHwrText.length(); i++) {
            badStart[i] = i % flatLine.size();
            badEnd[i] = i % flatLine.size();
        }
        OcrTextAligner.Result fbRes = OcrTextAligner.align(
                hwr(badHwrText, badStart, badEnd), flatPts, OcrResponse.ok(flatOcr), flatImg);
        check(fbRes.applied && fbRes.fallbackAttempted && fbRes.fallbackAccepted,
                "spatialFallback: 一 and 二 pass TextRunGuard and align");
        checkEq(fbRes.fallbackCategory, "accepted",
                "spatialFallback: fallback category is accepted for 工一二工");
        checkEq(fbRes.recognition.text, "工一二工",
                "spatialFallback: aligned text preserves 工一二工");

        // 3. MarkerFilter positive cases: single-char long bottom horizontals (上/土/旦/主/立),
        // vertical-crossing horizontals (井/开/共), and single-stroke closed frames (日/田/回/国).
        List<Stroke> shang = Arrays.asList(
                line("shang_v", 130, 100, 130, 160, 0xFF111111),
                line("shang_h1", 130, 128, 158, 128, 0xFF111111),
                line("shang_h2", 90, 160, 180, 160, 0xFF111111));
        checkAllNonAnnotation(shang, "MarkerFilter 上");

        List<Stroke> tu = Arrays.asList(
                line("tu_h1", 112, 125, 152, 125, 0xFF111111),
                line("tu_v", 132, 100, 132, 160, 0xFF111111),
                line("tu_h2", 90, 160, 180, 160, 0xFF111111));
        checkAllNonAnnotation(tu, "MarkerFilter 土");

        List<Stroke> dan = Arrays.asList(
                line("dan_l", 112, 100, 112, 134, 0xFF111111),
                line("dan_t", 112, 100, 152, 100, 0xFF111111),
                line("dan_r", 152, 100, 152, 134, 0xFF111111),
                line("dan_m", 114, 117, 150, 117, 0xFF111111),
                line("dan_b", 112, 134, 152, 134, 0xFF111111),
                line("dan_base", 90, 160, 180, 160, 0xFF111111));
        checkAllNonAnnotation(dan, "MarkerFilter 旦");

        List<Stroke> zhu = Arrays.asList(
                line("zhu_dot", 130, 96, 136, 106, 0xFF111111),
                line("zhu_h1", 110, 116, 156, 116, 0xFF111111),
                line("zhu_h2", 114, 136, 152, 136, 0xFF111111),
                line("zhu_v", 133, 116, 133, 162, 0xFF111111),
                line("zhu_h3", 90, 162, 180, 162, 0xFF111111));
        checkAllNonAnnotation(zhu, "MarkerFilter 主");

        List<Stroke> li = Arrays.asList(
                line("li_dot", 130, 98, 136, 108, 0xFF111111),
                line("li_h1", 108, 116, 158, 116, 0xFF111111),
                line("li_l", 116, 124, 124, 148, 0xFF111111),
                line("li_r", 148, 122, 140, 150, 0xFF111111),
                line("li_h2", 90, 164, 180, 164, 0xFF111111));
        checkAllNonAnnotation(li, "MarkerFilter 立");

        List<Stroke> jing = Arrays.asList(
                line("jing_h1", 104, 118, 162, 118, 0xFF111111),
                line("jing_h2", 90, 144, 180, 144, 0xFF111111),
                line("jing_v1", 120, 100, 120, 166, 0xFF111111),
                line("jing_v2", 148, 100, 148, 166, 0xFF111111));
        checkAllNonAnnotation(jing, "MarkerFilter 井");

        List<Stroke> kai = Arrays.asList(
                line("kai_h1", 108, 110, 158, 110, 0xFF111111),
                line("kai_h2", 90, 138, 180, 138, 0xFF111111),
                line("kai_v1", 120, 110, 118, 166, 0xFF111111),
                line("kai_v2", 148, 110, 148, 166, 0xFF111111));
        checkAllNonAnnotation(kai, "MarkerFilter 开");

        List<Stroke> gong = Arrays.asList(
                line("gong_h1", 108, 116, 158, 116, 0xFF111111),
                line("gong_v1", 120, 100, 120, 140, 0xFF111111),
                line("gong_v2", 148, 100, 148, 140, 0xFF111111),
                line("gong_h2", 90, 140, 180, 140, 0xFF111111),
                line("gong_bl", 122, 148, 108, 166, 0xFF111111),
                line("gong_br", 146, 148, 162, 166, 0xFF111111));
        checkAllNonAnnotation(gong, "MarkerFilter 共");

        List<Stroke> ri = Arrays.asList(
                closedRectStroke("ri_box", 100, 100, 150, 170),
                line("ri_mid", 108, 135, 142, 135, 0xFF111111));
        checkAllNonAnnotation(ri, "MarkerFilter 日");

        List<Stroke> tian = Arrays.asList(
                closedRectStroke("tian_box", 100, 100, 170, 170),
                line("tian_h", 110, 135, 160, 135, 0xFF111111),
                line("tian_v", 135, 110, 135, 160, 0xFF111111));
        checkAllNonAnnotation(tian, "MarkerFilter 田");

        List<Stroke> hui = Arrays.asList(
                closedRectStroke("hui_outer", 100, 100, 170, 170),
                closedRectStroke("hui_inner", 118, 118, 152, 152));
        checkAllNonAnnotation(hui, "MarkerFilter 回");

        List<Stroke> guo = Arrays.asList(
                closedRectStroke("guo_box", 100, 100, 176, 176),
                line("guo_h1", 118, 118, 158, 118, 0xFF111111),
                line("guo_h2", 122, 138, 154, 138, 0xFF111111),
                line("guo_v", 138, 118, 138, 158, 0xFF111111),
                line("guo_h3", 114, 158, 162, 158, 0xFF111111),
                line("guo_dot", 150, 144, 156, 152, 0xFF111111));
        checkAllNonAnnotation(guo, "MarkerFilter 国");

        // Converter.convertLine must pass all strokes of 土/旦/井/田/国 to recognizer with no residual ink.
        List<List<Stroke>> singleCharGroups = Arrays.asList(tu, dan, jing, tian, guo);
        String[] singleCharTexts = new String[]{"土", "旦", "井", "田", "国"};
        for (int i = 0; i < singleCharGroups.size(); i++) {
            List<Stroke> chStrokes = singleCharGroups.get(i);
            Fixture cf = new Fixture(chStrokes, 0, chStrokes.size() - 1);
            cf.recText = singleCharTexts[i];
            Converter.Outcome co = cf.run();
            check(co.converted && !co.failed,
                    "convertLine " + singleCharTexts[i] + ": converts cleanly");
            checkEq(co.removed, chStrokes.size(),
                    "convertLine " + singleCharTexts[i] + ": removes all strokes (no residual ink)");
            check(cf.calls.contains("recognize:" + chStrokes.size()),
                    "convertLine " + singleCharTexts[i] + ": all strokes passed to recognizer");
        }

        // 4. MarkerFilter negative regressions: multi-char underline, strikethrough, circle, scribble.
        // (a) 2-char underline
        List<Stroke> twoCharUnderline = new ArrayList<Stroke>();
        twoCharUnderline.addAll(makeCharBox("u0", 100f, 100f, 60f, 70f));
        twoCharUnderline.addAll(makeCharBox("u1", 190f, 100f, 60f, 70f));
        Stroke underline2 = line("underline2", 90f, 198f, 260f, 198f, 0xFF111111);
        twoCharUnderline.add(underline2);
        List<List<Geom.Point>> ul2Pts = pointsOf(twoCharUnderline);
        check(MarkerFilter.isAnnotation(underline2.pts, ul2Pts),
                "MarkerFilter: 2-char underline detected as annotation");
        for (int i = 0; i < twoCharUnderline.size() - 1; i++) {
            check(!MarkerFilter.isAnnotation(ul2Pts.get(i), ul2Pts),
                    "MarkerFilter: 2-char underline keeps text stroke " + i);
        }
        Fixture ulFix = new Fixture(twoCharUnderline, 0, 2, 3, 5);
        ulFix.recText = "工工";
        Converter.Outcome ulOut = ulFix.run();
        check(ulOut.converted && ulOut.removed == 6,
                "convertLine underline: converts text strokes only");
        check(ulFix.page.objects.contains(underline2),
                "convertLine underline: preserves underline annotation ink");

        // (b) 3-char strikethrough
        List<Stroke> threeCharStrike = new ArrayList<Stroke>();
        threeCharStrike.addAll(makeCharBox("s0", 100f, 100f, 60f, 70f));
        threeCharStrike.addAll(makeCharBox("s1", 190f, 100f, 60f, 70f));
        threeCharStrike.addAll(makeCharBox("s2", 280f, 100f, 60f, 70f));
        Stroke strike3 = line("strike3", 85f, 135f, 355f, 135f, 0xFF111111);
        threeCharStrike.add(strike3);
        List<List<Geom.Point>> st3Pts = pointsOf(threeCharStrike);
        check(MarkerFilter.isAnnotation(strike3.pts, st3Pts),
                "MarkerFilter: 3-char strikethrough detected as annotation");
        for (int i = 0; i < threeCharStrike.size() - 1; i++) {
            check(!MarkerFilter.isAnnotation(st3Pts.get(i), st3Pts),
                    "MarkerFilter: 3-char strikethrough keeps text stroke " + i);
        }
        Fixture stFix = new Fixture(threeCharStrike, 0, 2, 3, 5, 6, 8);
        stFix.recText = "工工工";
        Converter.Outcome stOut = stFix.run();
        check(stOut.converted && stOut.removed == 9,
                "convertLine strikethrough: converts text strokes only");
        check(stFix.page.objects.contains(strike3),
                "convertLine strikethrough: preserves strikethrough annotation ink");

        // (c) 2-char circle
        List<Stroke> twoCharCircle = new ArrayList<Stroke>();
        twoCharCircle.addAll(makeCharBox("c0", 100f, 100f, 60f, 70f));
        twoCharCircle.addAll(makeCharBox("c1", 190f, 100f, 60f, 70f));
        Stroke circle2 = closedRectStroke("circle2", 85f, 85f, 265f, 185f);
        twoCharCircle.add(circle2);
        List<List<Geom.Point>> cir2Pts = pointsOf(twoCharCircle);
        check(MarkerFilter.isAnnotation(circle2.pts, cir2Pts),
                "MarkerFilter: 2-char circle detected as annotation");
        for (int i = 0; i < twoCharCircle.size() - 1; i++) {
            check(!MarkerFilter.isAnnotation(cir2Pts.get(i), cir2Pts),
                    "MarkerFilter: 2-char circle keeps text stroke " + i);
        }
        Fixture cirFix = new Fixture(twoCharCircle, 0, 2, 3, 5);
        cirFix.recText = "工工";
        Converter.Outcome cirOut = cirFix.run();
        check(cirOut.converted && cirOut.removed == 6,
                "convertLine circle: converts text strokes only");
        check(cirFix.page.objects.contains(circle2),
                "convertLine circle: preserves circle annotation ink");

        // (d) High-reversal scribble stroke
        List<Geom.Point> scribble = Arrays.asList(
                new Geom.Point(100, 120), new Geom.Point(200, 125),
                new Geom.Point(100, 130), new Geom.Point(200, 135),
                new Geom.Point(100, 140), new Geom.Point(200, 145),
                new Geom.Point(100, 150), new Geom.Point(200, 155));
        List<List<Geom.Point>> scribbleGroup = new ArrayList<List<Geom.Point>>();
        scribbleGroup.add(scribble);
        scribbleGroup.add(line("sc_ref", 110, 110, 170, 165, 0xFF111111).pts);
        check(MarkerFilter.isAnnotation(scribble, scribbleGroup),
                "MarkerFilter: high-reversal scribble detected as annotation");
    }

    private static void testPageTrackerLazyObjectKeyProvider() {
        // 1. 首次加载与连续多次同身份快照均应 0 次调用惰性提供器
        PageTracker lazyTracker = new PageTracker();
        PageTracker eagerTracker = new PageTracker();
        Object pageA1 = new Object();
        Object pageA2 = new Object();
        Object pageA3 = new Object();
        final int[] calls1 = new int[1];
        final int[] calls2 = new int[1];
        final int[] calls3 = new int[1];
        final List<PageTracker.ObjectKey> keys1 = Arrays.asList(
                new PageTracker.ObjectKey("k1", 101),
                new PageTracker.ObjectKey("k2", 102));
        final List<PageTracker.ObjectKey> keys2 = Arrays.asList(
                new PageTracker.ObjectKey("k1", 101),
                new PageTracker.ObjectKey("k2", 102),
                new PageTracker.ObjectKey("k3", 103));
        final List<PageTracker.ObjectKey> keys3 = Arrays.asList(
                new PageTracker.ObjectKey("k1", 101),
                new PageTracker.ObjectKey("k2", 102),
                new PageTracker.ObjectKey("k3", 103),
                new PageTracker.ObjectKey("k4", 104));

        PageTracker.Decision ld1 = lazyTracker.onObservation(
                new PageTracker.Observation(pageA1, "page-a", 10, keys1.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                calls1[0]++;
                                return keys1;
                            }
                        }), true);
        PageTracker.Decision ed1 = eagerTracker.onObservation(
                new PageTracker.Observation(pageA1, "page-a", 10, keys1), true);
        checkEq(calls1[0], 0, "惰性提供器：首次非空加载不应急切求值");
        check(ld1.accepted == ed1.accepted && ld1.baseline == ed1.baseline
                        && ld1.lastSeen == ed1.lastSeen && ld1.reason.equals(ed1.reason),
                "惰性提供器：首次非空加载决策应与急切模式一致");

        // 同 wrapper 重复快照
        PageTracker.Decision ld2 = lazyTracker.onObservation(
                new PageTracker.Observation(pageA1, "page-a", 10, keys2.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                calls2[0]++;
                                return keys2;
                            }
                        }), true);
        PageTracker.Decision ed2 = eagerTracker.onObservation(
                new PageTracker.Observation(pageA1, "page-a", 10, keys2), true);
        checkEq(calls1[0], 0, "惰性提供器：同 wrapper 快照不应触发前次提供器");
        checkEq(calls2[0], 0, "惰性提供器：同 wrapper 快照不应触发当前提供器");
        check(ld2.accepted == ed2.accepted && !ld2.pageChanged
                        && ld2.baseline == ed2.baseline && ld2.lastSeen == ed2.lastSeen
                        && ld2.scheduleAuto == ed2.scheduleAuto,
                "惰性提供器：同 wrapper 快照决策应与急切模式一致");

        // 不同 wrapper 但同 pageId / runtimeHandle 命中 sameIdentity
        PageTracker.Decision ld3 = lazyTracker.onObservation(
                new PageTracker.Observation(pageA2, "page-a", 0, keys3.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                calls3[0]++;
                                return keys3;
                            }
                        }), true);
        PageTracker.Decision ed3 = eagerTracker.onObservation(
                new PageTracker.Observation(pageA2, "page-a", 0, keys3), true);
        checkEq(calls1[0], 0, "惰性提供器：同 pageId 快照后首次提供器仍为 0 次调用");
        checkEq(calls2[0], 0, "惰性提供器：同 pageId 快照后次次提供器仍为 0 次调用");
        checkEq(calls3[0], 0, "惰性提供器：同 pageId 快照不应触发当前提供器");
        check(ld3.groupId == ed3.groupId && ld3.lastSeen == ed3.lastSeen,
                "惰性提供器：同 pageId 快照应复用活跃分组");

        // 2. 跨身份空快照被忽略时不应触发任何提供器，也不得覆盖活跃分组提供器
        final int[] emptyCalls = new int[1];
        Object emptyOther = new Object();
        PageTracker.Decision ldEmpty = lazyTracker.onObservation(
                new PageTracker.Observation(emptyOther, "page-empty", 99, 0,
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                emptyCalls[0]++;
                                return new ArrayList<PageTracker.ObjectKey>();
                            }
                        }), true);
        eagerTracker.onObservation(
                new PageTracker.Observation(emptyOther, "page-empty", 99,
                        new ArrayList<PageTracker.ObjectKey>()), true);
        check(!ldEmpty.accepted, "惰性提供器：跨身份空快照应返回 accepted=false");
        checkEq(emptyCalls[0], 0, "惰性提供器：空快照提供器不得被调用");
        checkEq(calls3[0], 0, "惰性提供器：跨身份空快照不应触发活跃分组求值");

        // 3. 跨身份非空快照且内容前缀匹配时，仅触发最新活跃提供器与新快照提供器各一次并合并同页
        final int[] mergeCalls = new int[1];
        final List<PageTracker.ObjectKey> keysMerge = Arrays.asList(
                new PageTracker.ObjectKey("k1", 101),
                new PageTracker.ObjectKey("k2", 102),
                new PageTracker.ObjectKey("k3", 103),
                new PageTracker.ObjectKey("k4", 104),
                new PageTracker.ObjectKey("k5", 105));
        PageTracker.Decision ldMerge = lazyTracker.onObservation(
                new PageTracker.Observation(pageA3, "page-alias", 20, keysMerge.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                mergeCalls[0]++;
                                return keysMerge;
                            }
                        }), true);
        PageTracker.Decision edMerge = eagerTracker.onObservation(
                new PageTracker.Observation(pageA3, "page-alias", 20, keysMerge), true);
        checkEq(calls1[0], 0, "惰性提供器：被覆盖的旧快照提供器1不应被调用");
        checkEq(calls2[0], 0, "惰性提供器：被覆盖的旧快照提供器2不应被调用");
        checkEq(calls3[0], 1, "惰性提供器：跨身份比对时最新活跃快照提供器应仅求值一次");
        checkEq(mergeCalls[0], 1, "惰性提供器：跨身份比对时新快照提供器应仅求值一次");
        check(!ldMerge.pageChanged && ldMerge.groupId == ld1.groupId
                        && ldMerge.reason.equals(edMerge.reason)
                        && ldMerge.baseline == edMerge.baseline
                        && ldMerge.lastSeen == edMerge.lastSeen,
                "惰性提供器：跨身份内容合并决策应与急切模式完全一致");

        // 4. 跨身份非空快照内容不匹配时切页，且已物化键在新分组复用不重复求值
        final int[] pageBCalls = new int[1];
        final List<PageTracker.ObjectKey> keysB = Arrays.asList(
                new PageTracker.ObjectKey("b1", 201),
                new PageTracker.ObjectKey("b2", 202));
        Object pageB = new Object();
        PageTracker.Decision ldSwitch = lazyTracker.onObservation(
                new PageTracker.Observation(pageB, "page-b", 30, keysB.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                pageBCalls[0]++;
                                return keysB;
                            }
                        }), true);
        PageTracker.Decision edSwitch = eagerTracker.onObservation(
                new PageTracker.Observation(pageB, "page-b", 30, keysB), true);
        checkEq(mergeCalls[0], 1, "惰性提供器：已物化活跃内容键不应重复求值");
        checkEq(pageBCalls[0], 1, "惰性提供器：跨身份切页快照应仅求值一次");
        check(ldSwitch.pageChanged && ldSwitch.clearUndo
                        && ldSwitch.reason.equals(edSwitch.reason)
                        && ldSwitch.baseline == edSwitch.baseline
                        && ldSwitch.lastSeen == edSwitch.lastSeen,
                "惰性提供器：跨身份切页决策应与急切模式完全一致");

        // 再次跨身份进入页面 C，应直接复用页面 B 已物化的 contentKeys，不再重复调用 pageBCalls
        final int[] pageCCalls = new int[1];
        final List<PageTracker.ObjectKey> keysC = Arrays.asList(
                new PageTracker.ObjectKey("c1", 301));
        Object pageC = new Object();
        PageTracker.Decision ldSwitchC = lazyTracker.onObservation(
                new PageTracker.Observation(pageC, "page-c", 40, keysC.size(),
                        new PageTracker.ObjectKeyProvider() {
                            @Override public List<PageTracker.ObjectKey> provide() {
                                pageCCalls[0]++;
                                return keysC;
                            }
                        }), true);
        checkEq(pageBCalls[0], 1, "惰性提供器：切页后的新分组已物化内容键不应再次触发提供器");
        checkEq(pageCCalls[0], 1, "惰性提供器：新跨身份快照应求值一次");
        check(ldSwitchC.pageChanged, "惰性提供器：不匹配内容应触发切页");

        // 5. 验证 forceBaseline / onUserAppend（含重锚与缩小再追加）/ onObjectAddedEvent / adoptPendingStart / onObjectRemovedEvent 均清空待物化提供器
        for (int mode = 0; mode < 7; mode++) {
            PageTracker t = new PageTracker();
            Object w1 = new Object();
            Object w2 = new Object();
            final int[] staleCalls = new int[1];
            final List<PageTracker.ObjectKey> staleKeys = (mode == 6)
                    ? Arrays.asList(
                            new PageTracker.ObjectKey("s1", 501),
                            new PageTracker.ObjectKey("s2", 502),
                            new PageTracker.ObjectKey("s3", 503),
                            new PageTracker.ObjectKey("s4", 504))
                    : Arrays.asList(
                            new PageTracker.ObjectKey("s1", 501),
                            new PageTracker.ObjectKey("s2", 502));
            if (mode == 6) {
                t.forceBaseline(w1, "p1", 50, 2, "init-baseline");
            }
            t.onObservation(new PageTracker.Observation(w1, "p1", 50, staleKeys.size(),
                    new PageTracker.ObjectKeyProvider() {
                        @Override public List<PageTracker.ObjectKey> provide() {
                            staleCalls[0]++;
                            return staleKeys;
                        }
                    }), true);
            if (mode == 0) {
                t.forceBaseline(w1, "p1", 50, 2, "history-restore");
            } else if (mode == 1) {
                t.onUserAppend(new Object(), "p-new", 51, 0, 1, true);
            } else if (mode == 2) {
                // baseline=2 > before=0 触发基线重锚
                t.onObjectAddedEvent(w1, "p1", 50, 1, 1, PageTracker.HISTORY_COMMIT, true);
            } else if (mode == 3) {
                t.adoptPendingStart(new Object(), "p-adopt", 52, 0, 1, true);
            } else if (mode == 4) {
                t.onObjectRemovedEvent(w1, "p1", 50, 1, 1, 0);
            } else if (mode == 5) {
                // 同页 onUserAppend：baseline=2 > newObjectIndex=1 触发基线重锚分支
                t.onUserAppend(w1, "p1", 50, 1, 2, true);
            } else {
                // 同页 onUserAppend：baseline=2 <= newObjectIndex=2 且 totalCount=3 < lastSeen=4 触发缩小再追加分支
                t.onUserAppend(w1, "p1", 50, 2, 3, true);
            }
            final int[] nextCalls = new int[1];
            PageTracker.Decision after = t.onObservation(
                    new PageTracker.Observation(w2, "p-other", 60, staleKeys.size(),
                            new PageTracker.ObjectKeyProvider() {
                                @Override public List<PageTracker.ObjectKey> provide() {
                                    nextCalls[0]++;
                                    return staleKeys;
                                }
                            }), true);
            checkEq(staleCalls[0], 0,
                    "惰性提供器清空路径 mode=" + mode + "：旧快照提供器必须已清空且不被调用");
            checkEq(nextCalls[0], 0,
                    "惰性提供器清空路径 mode=" + mode + "：无旧内容键时新快照也无需急切求值");
            check(after.pageChanged,
                    "惰性提供器清空路径 mode=" + mode + "：清空后跨身份快照不应误用旧内容键合并");
        }
    }

    private static void testObjectKeyIndexAndCoreHashEquivalence() {
        // 1. 直接验证 ObjectKeyIndex 与 ObjectKey.sameAs + 引用相等严格等价
        final Object refOnly = new Object();
        final Object uuidOnly = new Object();
        final Object uuidAndHandleA = new Object();
        final Object noIdHandle200 = new Object();
        final Object dupHandleLaterRef = new Object();

        ObjectKeyIndex idx = new ObjectKeyIndex(5);
        idx.add(refOnly, new PageTracker.ObjectKey(null, 0));
        idx.add(uuidOnly, new PageTracker.ObjectKey("u-1", 0));
        idx.add(uuidAndHandleA, new PageTracker.ObjectKey("u-2", 100));
        idx.add(noIdHandle200, new PageTracker.ObjectKey(null, 200));
        idx.add(dupHandleLaterRef, new PageTracker.ObjectKey("u-3", 200));

        check(idx.hasAnyValidKey(), "ObjectKeyIndex：存在有效键时 hasAnyValidKey 应为 true");
        checkEq(idx.findFirstIndex(refOnly, new PageTracker.ObjectKey(null, 0)), 0,
                "ObjectKeyIndex：仅引用相等应命中索引 0");
        check(idx.findFirst(new Object(), new PageTracker.ObjectKey(null, 0)) == null,
                "ObjectKeyIndex：无效键且不同引用不应命中");
        check(idx.findFirst(new Object(), new PageTracker.ObjectKey("u-1", 999)) == uuidOnly,
                "ObjectKeyIndex：同 UUID 不同句柄应命中");
        // 关键边界：不同 UUID 但同 runtimeHandle 绝不能匹配！
        check(!idx.matches(new Object(), new PageTracker.ObjectKey("u-other", 100)),
                "ObjectKeyIndex：双非空不同 UUID 即使 runtimeHandle 相同也不应匹配");
        // 目标无 UUID 时，可匹配有 UUID 且同 runtimeHandle 的候选（走 handleAny）
        check(idx.findFirst(new Object(), new PageTracker.ObjectKey(null, 100)) == uuidAndHandleA,
                "ObjectKeyIndex：目标无 UUID 应通过 handleAny 匹配同句柄候选");
        // 目标有 UUID 且句柄匹配无 UUID 候选（走 handleNoId）
        check(idx.findFirst(new Object(), new PageTracker.ObjectKey("u-brand-new", 200)) == noIdHandle200,
                "ObjectKeyIndex：目标有 UUID 应通过 handleNoId 匹配无 UUID 同句柄候选");
        // 多命中首个顺序：索引 3 命中 handleNoId，索引 4 命中引用相等，必须返回首个命中索引 3
        check(idx.findFirst(dupHandleLaterRef, new PageTracker.ObjectKey("u-3", 200)) == noIdHandle200,
                "ObjectKeyIndex：多命中时必须严格返回列表中首个命中对象");
        // 空有效键索引
        ObjectKeyIndex invalidOnlyIdx = new ObjectKeyIndex(1);
        invalidOnlyIdx.add(refOnly, new PageTracker.ObjectKey(null, 0));
        check(!invalidOnlyIdx.hasAnyValidKey(), "ObjectKeyIndex：全无效键时 hasAnyValidKey 应为 false");

        // 2. PageTypography.onObjectsRemoved 与 pruneMissing 边界 + 大规模等价性验证
        PageTypography<Object> typo = new PageTypography<Object>();
        final Object sRef = new Object();
        final Object sUuid = new Object();
        final Object sDiffUuidSameHandle = new Object();
        final Object sNoIdHandle = new Object();
        final Object sMissing = new Object();

        List<PageTypography.CharSlot<Object>> slots = new ArrayList<PageTypography.CharSlot<Object>>();
        slots.add(new PageTypography.CharSlot<Object>(100f,
                Arrays.asList(sRef),
                Arrays.asList(new PageTracker.ObjectKey(null, 0))));
        slots.add(new PageTypography.CharSlot<Object>(160f,
                Arrays.asList(sUuid),
                Arrays.asList(new PageTracker.ObjectKey("t-uuid", 301))));
        slots.add(new PageTypography.CharSlot<Object>(220f,
                Arrays.asList(sDiffUuidSameHandle),
                Arrays.asList(new PageTracker.ObjectKey("t-keep", 302))));
        slots.add(new PageTypography.CharSlot<Object>(280f,
                Arrays.asList(sNoIdHandle),
                Arrays.asList(new PageTracker.ObjectKey(null, 303))));
        slots.add(new PageTypography.CharSlot<Object>(340f,
                Arrays.asList(sMissing),
                Arrays.asList(new PageTracker.ObjectKey("t-gone", 304))));
        typo.recordLine(60f, 120f, slots);
        checkEq(typo.lineCount(), 1, "PageTypography：初始记录 1 行");

        // onObjectsRemoved：移除不同 UUID 同句柄对象时，不应误删 t-keep
        final Object fakeSameHandle = new Object();
        final Object fakeRemoveNoId = new Object();
        typo.onObjectsRemoved(Arrays.asList(fakeSameHandle, fakeRemoveNoId),
                new PageTypography.KeyOf<Object>() {
                    @Override public PageTracker.ObjectKey keyOf(Object obj) {
                        if (obj == fakeSameHandle) return new PageTracker.ObjectKey("t-other", 302);
                        if (obj == fakeRemoveNoId) return new PageTracker.ObjectKey("t-any", 303);
                        return new PageTracker.ObjectKey(null, 0);
                    }
                });
        checkEq(typo.lineCount(), 1, "PageTypography.onObjectsRemoved：行仍应保留");

        // pruneMissing：当 liveObjects 全无有效键时，保留有有效键的槽位（anyValidLiveKey 保护分支），仅清理无效键且未命中引用的槽位
        final Object unrelatedLive = new Object();
        typo.pruneMissing(Arrays.asList(unrelatedLive), new PageTypography.KeyOf<Object>() {
            @Override public PageTracker.ObjectKey keyOf(Object obj) {
                return new PageTracker.ObjectKey(null, 0);
            }
        });
        checkEq(typo.lineCount(), 1,
                "PageTypography.pruneMissing：live 无有效键时应触发 anyValidLiveKey 保护保留有效键行");

        // pruneMissing：live 存在有效键时，保留 sUuid 与 sDiffUuidSameHandle（通过同 UUID / 引用），清理缺失槽位
        final Object liveUuidWrapper = new Object();
        final Object liveWrongUuidSameHandle = new Object();
        typo.pruneMissing(Arrays.asList(liveUuidWrapper, liveWrongUuidSameHandle),
                new PageTypography.KeyOf<Object>() {
                    @Override public PageTracker.ObjectKey keyOf(Object obj) {
                        if (obj == liveUuidWrapper) return new PageTracker.ObjectKey("t-uuid", 999);
                        if (obj == liveWrongUuidSameHandle) return new PageTracker.ObjectKey("t-other", 302);
                        return new PageTracker.ObjectKey(null, 0);
                    }
                });
        // sUuid 存活（centerX=160），sDiffUuidSameHandle 因不同 UUID 同句柄未命中被清理，故行尾应回到 160
        Geom.LineAnchor anchorAfterPrune = typo.resolveAnchor("工",
                new Geom.Box[]{new Geom.Box(190f, 90f, 250f, 150f)});
        check(anchorAfterPrune != null && Math.abs(anchorAfterPrune.centerY - 120f) < 1f,
                "PageTypography.pruneMissing：仅保留匹配 UUID 的槽位并维持行锚点");

        // 3. PendingBatch.resolveAgainst 首个命中顺序、不同 UUID 同句柄边界与 identityUnusable 语义
        PendingBatch batch = new PendingBatch();
        final Object p1 = new Object();
        final Object p2 = new Object();
        final Object p3 = new Object();
        batch.add(1L, Arrays.asList(p1, p2, p3), new PendingBatch.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                if (o == p1) return new PageTracker.ObjectKey("pb-1", 401);
                if (o == p2) return new PageTracker.ObjectKey("pb-2", 402);
                return new PageTracker.ObjectKey(null, 403);
            }
        });
        // live[0] 为无 UUID 同句柄 401（应先于 live[1]==p1 命中！），live[2] 为不同 UUID 同句柄 402（不应命中 p2），live[3] 有 UUID 同句柄 403（应命中 p3）
        final Object live0 = new Object();
        final Object live2 = new Object();
        final Object live3 = new Object();
        PendingBatch.Resolved res = batch.resolveAgainst(
                Arrays.asList(live0, p1, live2, live3),
                new PendingBatch.KeyOf() {
                    @Override public PageTracker.ObjectKey keyOf(Object o) {
                        if (o == live0) return new PageTracker.ObjectKey(null, 401);
                        if (o == p1) return new PageTracker.ObjectKey("pb-1", 401);
                        if (o == live2) return new PageTracker.ObjectKey("pb-other", 402);
                        if (o == live3) return new PageTracker.ObjectKey("pb-3-live", 403);
                        return new PageTracker.ObjectKey(null, 0);
                    }
                });
        check(!res.identityUnusable, "PendingBatch.resolveAgainst：存在有效键时 identityUnusable 应为 false");
        checkEq(res.strokes.size(), 2, "PendingBatch.resolveAgainst：应保留 p1 与 p3、丢弃不同 UUID 同句柄的 p2");
        checkEq(res.dropped, 1, "PendingBatch.resolveAgainst：dropped 计数应为 1");
        check(res.strokes.get(0) == live0,
                "PendingBatch.resolveAgainst：必须严格返回 live 中首个命中对象（live0 而非靠后的 p1）");
        check(res.strokes.get(1) == live3,
                "PendingBatch.resolveAgainst：无 UUID 待处理笔画应通过 handleAny 命中带 UUID 的 live3");

        // identityUnusable 失败关闭语义
        PendingBatch unusableBatch = new PendingBatch();
        final Object pu1 = new Object();
        unusableBatch.add(2L, Arrays.asList(pu1), new PendingBatch.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey("pu-1", 410);
            }
        });
        PendingBatch.Resolved unusableRes = unusableBatch.resolveAgainst(
                Arrays.asList(new Object(), new Object()),
                new PendingBatch.KeyOf() {
                    @Override public PageTracker.ObjectKey keyOf(Object o) {
                        return new PageTracker.ObjectKey(null, 0);
                    }
                });
        check(unusableRes.identityUnusable && unusableRes.strokes.isEmpty() && unusableRes.dropped == 1,
                "PendingBatch.resolveAgainst：live 无有效键且未命中引用时应触发 identityUnusable 失败关闭");

        // 4. 大规模（2000 对象）PageTypography 与 PendingBatch 哈希索引等价性验证
        final int totalLive = 2000;
        final ArrayList<Object> largeLive = new ArrayList<Object>(totalLive);
        final java.util.IdentityHashMap<Object, PageTracker.ObjectKey> keyMap =
                new java.util.IdentityHashMap<Object, PageTracker.ObjectKey>(totalLive * 2);
        for (int i = 0; i < totalLive; i++) {
            Object obj = new Object();
            largeLive.add(obj);
            PageTracker.ObjectKey k = (i % 5 == 0)
                    ? new PageTracker.ObjectKey(null, 10000 + i)
                    : new PageTracker.ObjectKey("lg-" + i, 10000 + i);
            keyMap.put(obj, k);
        }
        PageTypography<Object> largeTypo = new PageTypography<Object>();
        for (int lineIdx = 0; lineIdx < 50; lineIdx++) {
            List<PageTypography.CharSlot<Object>> lineSlots =
                    new ArrayList<PageTypography.CharSlot<Object>>();
            for (int c = 0; c < 10; c++) {
                int idNum = lineIdx * 10 + c;
                int liveIdx = idNum * 2 + 1;
                Object wrapper = new Object();
                // 偶数行存在（同时覆盖同 UUID 与无 UUID 句柄回退），奇数行仅与有非空 UUID 的 live 对象同句柄但不同 UUID（不应匹配）
                PageTracker.ObjectKey sk;
                if (lineIdx % 2 == 0) {
                    sk = new PageTracker.ObjectKey("lg-" + liveIdx, 10000 + liveIdx);
                } else {
                    int nonNullUuidLiveIdx = (liveIdx % 5 == 0) ? liveIdx + 1 : liveIdx;
                    sk = new PageTracker.ObjectKey("missing-" + idNum, 10000 + nonNullUuidLiveIdx);
                }
                lineSlots.add(new PageTypography.CharSlot<Object>(
                        100f + c * 60f, Arrays.asList(wrapper), Arrays.asList(sk)));
            }
            largeTypo.recordLine(50f, 100f + lineIdx * 80f, lineSlots);
        }
        largeTypo.pruneMissing(largeLive, new PageTypography.KeyOf<Object>() {
            @Override public PageTracker.ObjectKey keyOf(Object obj) {
                return keyMap.get(obj);
            }
        });
        checkEq(largeTypo.lineCount(), 25,
                "PageTypography.pruneMissing 大规模验证：应精确保留 25 个存活偶数行并清理 25 个失效奇数行");

        PendingBatch largeBatch = new PendingBatch();
        ArrayList<Object> largePending = new ArrayList<Object>(PendingBatch.MAX_PENDING);
        for (int i = 0; i < PendingBatch.MAX_PENDING; i++) {
            Object pw = new Object();
            largePending.add(pw);
            // 前 256 个命中（混合 UUID 与无 UUID 句柄），后 256 个未命中
            if (i < 256) {
                int targetIdx = i * 5; // 均为无 UUID 句柄 10000 + targetIdx
                keyMap.put(pw, new PageTracker.ObjectKey("pending-u-" + i, 10000 + targetIdx));
            } else {
                keyMap.put(pw, new PageTracker.ObjectKey("erased-" + i, 999999));
            }
        }
        largeBatch.add(7L, largePending, new PendingBatch.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return keyMap.get(o);
            }
        });
        PendingBatch.Resolved largeRes = largeBatch.resolveAgainst(largeLive, new PendingBatch.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return keyMap.get(o);
            }
        });
        check(!largeRes.identityUnusable && largeRes.strokes.size() == 256 && largeRes.dropped == 256,
                "PendingBatch.resolveAgainst 大规模验证：512 待处理笔画对 2000 存活对象应精确命中 256 并丢弃 256");
        check(largeRes.strokes.get(0) == largeLive.get(0)
                        && largeRes.strokes.get(255) == largeLive.get(255 * 5),
                "PendingBatch.resolveAgainst 大规模验证：返回存活对象实例与书写顺序保持一致");
    }

    private static void testHostLifecyclePolicy() {
        // 1. 宿主主进程与子进程、空值、非宿主包名过滤
        check(HostLifecyclePolicy.isHostMainProcess(
                        ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_PACKAGE),
                "HostLifecyclePolicy: 应允许三星笔记主进程附着");
        check(!HostLifecyclePolicy.isHostMainProcess(
                        ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_PACKAGE + ":remote"),
                "HostLifecyclePolicy: 应拒绝带冒号后缀的后台子进程");
        check(!HostLifecyclePolicy.isHostMainProcess(
                        ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_PACKAGE + ":sync"),
                "HostLifecyclePolicy: 应拒绝 sync 后台子进程");
        check(!HostLifecyclePolicy.isHostMainProcess(ControlProtocol.NOTES_PACKAGE, null),
                "HostLifecyclePolicy: 应拒绝 null 进程名");
        check(!HostLifecyclePolicy.isHostMainProcess(ControlProtocol.NOTES_PACKAGE, ""),
                "HostLifecyclePolicy: 应拒绝空字符串进程名");
        check(!HostLifecyclePolicy.isHostMainProcess("com.ruisui.fangsong", "com.ruisui.fangsong"),
                "HostLifecyclePolicy: 应拒绝模块自身包名");
        check(!HostLifecyclePolicy.isHostMainProcess("com.ruisui.fangsong", ControlProtocol.NOTES_PACKAGE),
                "HostLifecyclePolicy: 包名非宿主时即使进程名一致也应拒绝");
        check(!HostLifecyclePolicy.isHostMainProcess(null, ControlProtocol.NOTES_PACKAGE),
                "HostLifecyclePolicy: 应拒绝 null 包名");
        check(!HostLifecyclePolicy.isHostMainProcess(null, null),
                "HostLifecyclePolicy: 应拒绝包名与进程名均为 null");

        // 2. 非法重试上限校验
        expectIae(new Runnable() {
            @Override public void run() { new HostLifecyclePolicy(0); }
        }, "HostLifecyclePolicy: retryLimit=0 应抛出 IllegalArgumentException");
        expectIae(new Runnable() {
            @Override public void run() { new HostLifecyclePolicy(-3); }
        }, "HostLifecyclePolicy: 负 retryLimit 应抛出 IllegalArgumentException");

        // 3. 重复入口幂等（桥接与钩子状态转换）
        HostLifecyclePolicy policy = new HostLifecyclePolicy(3);
        checkEq(policy.retryLimit(), 3, "HostLifecyclePolicy: retryLimit 应保留构造参数");
        check(policy.shouldInitBridge(), "HostLifecyclePolicy: 初始状态应需要初始化桥接");
        check(!policy.isBridgeInitialized(), "HostLifecyclePolicy: 初始桥接未就绪");
        check(!policy.shouldInstallHooks(), "HostLifecyclePolicy: 桥接未就绪前不应安装钩子");
        check(!policy.isHooksInstalled(), "HostLifecyclePolicy: 初始钩子未安装");

        // 桥接成功后再进入钩子安装；若钩子首次失败（未标记），重入仍可补装钩子而不重跑桥接
        policy.markBridgeInitialized();
        check(!policy.shouldInitBridge(), "HostLifecyclePolicy: 桥接就绪后重入应跳过桥接初始化");
        check(policy.isBridgeInitialized(), "HostLifecyclePolicy: 桥接已标记就绪");
        check(policy.shouldInstallHooks(), "HostLifecyclePolicy: 桥接就绪后应允许安装钩子");

        // 钩子安装成功后，后续重复入口全部跳过
        policy.markHooksInstalled();
        check(!policy.shouldInitBridge(), "HostLifecyclePolicy: 钩子安装后重入仍应跳过桥接");
        check(!policy.shouldInstallHooks(), "HostLifecyclePolicy: 钩子安装后重入应跳过重复挂钩");
        check(policy.isHooksInstalled(), "HostLifecyclePolicy: 钩子已标记安装完成");

        // 4. reg == false 时持续重试（不因外部上下文或配置已加载而提前退出）与并发去重
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.SCHEDULE,
                "HostLifecyclePolicy: 第 1 次未注册请求应允许调度重试");
        check(policy.isRetryPending(), "HostLifecyclePolicy: 调度后应置位待执行标记");
        checkEq(policy.retryCount(), 1, "HostLifecyclePolicy: 第 1 次调度后计数应为 1");

        // 并发调用在途期间应去重且不递增重试计数
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.ALREADY_PENDING,
                "HostLifecyclePolicy: 在途期间并发请求应去重返回 ALREADY_PENDING");
        check(policy.isRetryPending(), "HostLifecyclePolicy: 去重后仍保持待执行标记");
        checkEq(policy.retryCount(), 1, "HostLifecyclePolicy: 并发去重不应递增重试计数");

        // 5. 延迟任务实际运行时清除待执行标记，允许下一次重试
        policy.onInitRetryRun();
        check(!policy.isRetryPending(), "HostLifecyclePolicy: 任务运行后应清除待执行标记");
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.SCHEDULE,
                "HostLifecyclePolicy: 第 2 次未注册请求应允许继续调度");
        checkEq(policy.retryCount(), 2, "HostLifecyclePolicy: 第 2 次调度后计数应为 2");

        // 6. 调度抛异常/入队失败时回滚待执行标记，避免后续永久卡死
        policy.onInitRetryScheduleFailed();
        check(!policy.isRetryPending(), "HostLifecyclePolicy: 调度失败后应回滚待执行标记");
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.SCHEDULE,
                "HostLifecyclePolicy: 回滚后第 3 次请求应可重新调度");
        checkEq(policy.retryCount(), 3, "HostLifecyclePolicy: 第 3 次调度后计数应达到上限 3");

        // 7. 达到重试上限后 fail-closed 停止调度
        policy.onInitRetryRun();
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.LIMIT_REACHED,
                "HostLifecyclePolicy: 达到重试上限后应返回 LIMIT_REACHED");
        check(!policy.isRetryPending(), "HostLifecyclePolicy: 达上限后不应置位待执行标记");
        checkEq(policy.retryCount(), 3, "HostLifecyclePolicy: 达上限后计数不应继续增长");

        // 8. 接收器注册成功后清零重试计数与待执行标记
        checkEq(policy.requestInitRetry(true), HostLifecyclePolicy.RetryDecision.ALREADY_REGISTERED,
                "HostLifecyclePolicy: reg=true 时应返回 ALREADY_REGISTERED");
        checkEq(policy.retryCount(), 0, "HostLifecyclePolicy: reg=true 后应清零重试计数");
        check(!policy.isRetryPending(), "HostLifecyclePolicy: reg=true 后应清除待执行标记");

        // 验证 onReceiverRegistered 也可直接清零在途状态
        checkEq(policy.requestInitRetry(false), HostLifecyclePolicy.RetryDecision.SCHEDULE,
                "HostLifecyclePolicy: 清零后若再次未注册应可重新调度");
        policy.onReceiverRegistered();
        checkEq(policy.retryCount(), 0, "HostLifecyclePolicy: onReceiverRegistered 应清零计数");
        check(!policy.isRetryPending(), "HostLifecyclePolicy: onReceiverRegistered 应清除待执行标记");
    }

    private static final class TestCollectingOps implements Replacement.PageOps<Stroke> {
        final ArrayList<Stroke> added = new ArrayList<Stroke>();
        final ArrayList<Stroke> removed = new ArrayList<Stroke>();
        @Override public boolean append(Stroke obj) {
            if (obj == null) return false;
            added.add(obj);
            return true;
        }
        @Override public boolean remove(Stroke obj) {
            if (obj == null) return false;
            removed.add(obj);
            return true;
        }
    }

    private static FakePage fakePageOf(List<Stroke> strokes) {
        return new FakePage(strokes.toArray(new Stroke[strokes.size()]));
    }

    private static void testSelectionContextReuseAndSplit() {
        // 1. Strong 2D math selection: group precheck + Converter.convertSelectionGroup
        // must invoke recognizer.recognize exactly ONCE (down from 2) and match baseline output.
        final List<Stroke> math = nestedLimitStrokes();
        final int[] mathRecCalls = new int[]{0};
        final int[] mathPointCalls = new int[]{0};
        final ArrayList<String> mathDecisions = new ArrayList<String>();
        final ArrayList<String> mathCjkSplits = new ArrayList<String>();
        final ArrayList<String> mathFormulaDecisions = new ArrayList<String>();
        final Converter.StrokeAdapter<Stroke> mathAdapter = new Converter.StrokeAdapter<Stroke>() {
            @Override public List<Geom.Point> points(Stroke s) {
                mathPointCalls[0]++;
                return s.pts;
            }
            @Override public int color(Stroke s) { return s.color; }
        };
        final Converter.Recognizer<Stroke> mathRecognizer = new Converter.Recognizer<Stroke>() {
            @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                mathRecCalls[0]++;
                return hwr("lim x", new int[]{0, 4}, new int[]{3, 5});
            }
        };
        final Converter.GlyphFactory<Stroke> simpleGlyphFactory = new Converter.GlyphFactory<Stroke>() {
            @Override public boolean hasGlyph(char ch) { return true; }
            @Override public List<StrokeSpec> render(char ch, Geom.Box cell, int color) {
                ArrayList<StrokeSpec> list = new ArrayList<StrokeSpec>();
                list.add(new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, color, 2f,
                        new float[]{cell.centerX() - 5f, cell.centerX() + 5f},
                        new float[]{cell.centerY(), cell.centerY()},
                        new float[]{0.9f, 0.9f}, new int[]{0, 8}));
                return list;
            }
            @Override public Stroke create(StrokeSpec spec) {
                List<Geom.Point> pts = new ArrayList<Geom.Point>();
                for (int i = 0; i < spec.xs.length; i++) {
                    pts.add(new Geom.Point(spec.xs[i], spec.ys[i]));
                }
                return new Stroke("g", pts, spec.color);
            }
        };
        final Converter.FormulaFactory<Stroke> mathFormulaFactory = new Converter.FormulaFactory<Stroke>() {
            @Override public String recognizeLatex(List<Stroke> strokes) {
                return "\\lim_{x}";
            }
            @Override public List<Stroke> buildObjects(String value, Geom.Box box, int color) {
                return Arrays.asList(
                        line("fg1", box.left, box.top, box.right, box.top, color),
                        line("fg2", box.left, box.bottom, box.right, box.bottom, color));
            }
        };
        final Converter.DecisionSink mathSink = new Converter.DecisionSink() {
            @Override public void onSelectionDecision(String scope, int cjkChars, int cjkMapped,
                    boolean textEvidence, boolean singleRowText) {
                mathDecisions.add(scope + ":" + cjkChars + ":" + cjkMapped + ":" + textEvidence
                        + ":" + singleRowText);
            }
            @Override public void onCjkSplit(int outside, int inside, int mapped) {
                mathCjkSplits.add(outside + ":" + inside + ":" + mapped);
            }
            @Override public void onFormulaDecision(String scope, boolean accepted, String reason) {
                mathFormulaDecisions.add(scope + ":" + accepted + ":" + reason);
            }
        };

        // Simulate FangSongModule.planSelectionGroupFormulaLocked -> Converter.convertSelectionGroup
        ArrayList<List<Geom.Point>> mathPoints = new ArrayList<List<Geom.Point>>();
        for (Stroke s : math) mathPoints.add(mathAdapter.points(s));
        SelectionMath.Structure mathProbe = SelectionMath.analyze(mathPoints);
        boolean mathCtxFlag = SelectionMath.hasMathContext(mathPoints);
        check(mathCtxFlag && mathProbe.strong && mathProbe.boundCount >= 2,
                "context-reuse: nestedLimitStrokes is strong 2D math");
        Converter.Recognition mathRaw = null;
        try {
            mathRaw = mathRecognizer.recognize(math);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        SelectionRecognitionContext<Stroke> mathCtx = new SelectionRecognitionContext<Stroke>(
                math, mathPoints, mathProbe, Boolean.TRUE, mathRaw, true, null, false);
        FakePage mathPage = fakePageOf(math);
        Converter<Stroke> mathConverter = new Converter<Stroke>(
                mathRecognizer, simpleGlyphFactory, mathPage, mathAdapter, null,
                mathFormulaFactory, null, true, true);
        mathConverter.setDecisionSink(mathSink);
        SelectionRecognitionContext.Slot<Stroke> mathRefinedSlot =
                new SelectionRecognitionContext.Slot<Stroke>();
        Converter.SelectionOutcome<Stroke> mathOut =
                mathConverter.convertSelectionGroup(math, mathCtx, mathRefinedSlot);

        checkEq(mathRecCalls[0], 1,
                "context-reuse: strong 2D math calls recognizer.recognize exactly once");
        checkEq(mathPointCalls[0], math.size(),
                "context-reuse: strong 2D math extracts points once without re-extracting in convertSelectionGroup");
        check(mathOut != null && "formula".equals(mathOut.mode) && mathOut.outcome.converted,
                "context-reuse: strong 2D math converts as formula");
        checkEq(mathOut.outcome.removed, math.size(),
                "context-reuse: strong 2D math removes all strokes");
        check(mathOut.kept.isEmpty(),
                "context-reuse: strong 2D math leaves no kept strokes");

        // Compare against baseline (without context) to confirm identical decision callbacks & result
        final ArrayList<String> baseDecisions = new ArrayList<String>();
        final ArrayList<String> baseCjkSplits = new ArrayList<String>();
        final ArrayList<String> baseFormulaDecisions = new ArrayList<String>();
        FakePage basePage = fakePageOf(math);
        Converter<Stroke> baseConverter = new Converter<Stroke>(
                new Converter.Recognizer<Stroke>() {
                    @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                        return hwr("lim x", new int[]{0, 4}, new int[]{3, 5});
                    }
                }, simpleGlyphFactory, basePage, new Converter.StrokeAdapter<Stroke>() {
                    @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                    @Override public int color(Stroke s) { return s.color; }
                }, null, mathFormulaFactory, null, true, true);
        baseConverter.setDecisionSink(new Converter.DecisionSink() {
            @Override public void onSelectionDecision(String scope, int cjkChars, int cjkMapped,
                    boolean textEvidence, boolean singleRowText) {
                baseDecisions.add(scope + ":" + cjkChars + ":" + cjkMapped + ":" + textEvidence
                        + ":" + singleRowText);
            }
            @Override public void onCjkSplit(int outside, int inside, int mapped) {
                baseCjkSplits.add(outside + ":" + inside + ":" + mapped);
            }
            @Override public void onFormulaDecision(String scope, boolean accepted, String reason) {
                baseFormulaDecisions.add(scope + ":" + accepted + ":" + reason);
            }
        });
        Converter.SelectionOutcome<Stroke> baseOut = baseConverter.convertSelectionGroup(math);
        checkEq(mathOut.outcome.removed, baseOut.outcome.removed,
                "context-reuse: strong 2D math removed count matches baseline");
        checkEq(mathOut.outcome.added, baseOut.outcome.added,
                "context-reuse: strong 2D math added count matches baseline");
        check(mathDecisions.equals(baseDecisions),
                "context-reuse: strong 2D math onSelectionDecision matches baseline");
        check(mathCjkSplits.equals(baseCjkSplits),
                "context-reuse: strong 2D math onCjkSplit matches baseline");
        check(mathFormulaDecisions.equals(baseFormulaDecisions),
                "context-reuse: strong 2D math onFormulaDecision matches baseline");

        // 2. OCR refinement turns a strong-math-geometry selection into single-row CJK text,
        // causing convertSelectionGroup to return null and SelectionBatch to fall back to planLine.
        // recognizer.recognize must be called ONCE and textRefiner.refine ONCE.
        final ArrayList<Stroke> ocrFallbackStrokes = new ArrayList<Stroke>();
        // 5 horizontal CJK-sized characters + 1 small stacked cluster on the same row.
        for (int i = 0; i < 5; i++) {
            float x = 100f + i * 70f;
            ocrFallbackStrokes.add(line("c" + i + "a", x, 100f, x + 50f, 100f, 0xFF111111));
            ocrFallbackStrokes.add(line("c" + i + "b", x + 25f, 100f, x + 25f, 160f, 0xFF111111));
        }
        // Append a compact stacked fraction-like cluster on the same row band so hasMathContext & strongMath trigger
        // while SelectionBatch still groups it into 1 spatial row.
        ocrFallbackStrokes.add(line("m_bar", 470f, 130f, 540f, 130f, 0xFF111111));
        ocrFallbackStrokes.add(line("m_top", 495f, 90f, 515f, 120f, 0xFF111111));
        ocrFallbackStrokes.add(line("m_bot", 495f, 140f, 515f, 170f, 0xFF111111));

        final List<List<Geom.Point>> ocrPts = pointsOf(ocrFallbackStrokes);
        final SelectionMath.Structure ocrProbe = SelectionMath.analyze(ocrPts);
        check(SelectionMath.hasMathContext(ocrPts) && ocrProbe.strong && ocrProbe.boundCount >= 2,
                "context-reuse: OCR fallback fixture triggers strong math context");

        final int[] ocrRecCalls = new int[]{0};
        final int[] ocrRefineCalls = new int[]{0};
        final Converter.Recognizer<Stroke> ocrRecognizer = new Converter.Recognizer<Stroke>() {
            @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                ocrRecCalls[0]++;
                // Raw HWR returns non-CJK so group precheck proceeds to convertSelectionGroup.
                return hwr("ab", new int[]{0, 5}, new int[]{4, 9});
            }
        };
        final Converter.TextRefiner<Stroke> ocrRefinerStub = new Converter.TextRefiner<Stroke>() {
            @Override public Converter.Recognition refine(List<Stroke> strokes,
                    List<List<Geom.Point>> points, Converter.Recognition hwr) {
                ocrRefineCalls[0]++;
                return hwr("一二三四五",
                        new int[]{0, 2, 4, 6, 8},
                        new int[]{1, 3, 5, 7, 9});
            }
        };
        final SelectionRecognitionContext.Slot<Stroke> cachedSlot =
                new SelectionRecognitionContext.Slot<Stroke>();
        final boolean[] groupIsTextFlag = new boolean[]{false};
        final ArrayList<String> ocrDecisions = new ArrayList<String>();
        final FakePage ocrBatchPage = fakePageOf(ocrFallbackStrokes);
        SelectionBatch.Result<Stroke> ocrBatchRes = SelectionBatch.convert(
                ocrFallbackStrokes,
                new SelectionBatch.Planner<Stroke>() {
                    @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all)
                            throws Exception {
                        ArrayList<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>();
                        for (Stroke s : all) pts.add(s.pts);
                        SelectionMath.Structure probe = SelectionMath.analyze(pts);
                        boolean mc = SelectionMath.hasMathContext(pts)
                                && probe.strong && probe.boundCount >= 2;
                        if (!mc) return null;
                        Converter.Recognition raw = ocrRecognizer.recognize(all);
                        SelectionRecognitionContext<Stroke> ctx =
                                new SelectionRecognitionContext<Stroke>(
                                        all, pts, probe, Boolean.TRUE, raw, true, null, false);
                        cachedSlot.value = ctx;
                        String reading = raw == null || raw.text == null ? "" : raw.text;
                        if (SelectionMath.textDominantReading(reading, pts, probe.protect)
                                || SelectionMath.singleRowTextLine(reading, pts)) {
                            groupIsTextFlag[0] = true;
                            return null;
                        }
                        TestCollectingOps collector = new TestCollectingOps();
                        Converter<Stroke> conv = new Converter<Stroke>(
                                ocrRecognizer, simpleGlyphFactory, collector,
                                new Converter.StrokeAdapter<Stroke>() {
                                    @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                                    @Override public int color(Stroke s) { return s.color; }
                                }, null, mathFormulaFactory, null, true, true, null, null,
                                ocrRefinerStub);
                        conv.setDecisionSink(new Converter.DecisionSink() {
                            @Override public void onSelectionDecision(String scope, int cjkChars,
                                    int cjkMapped, boolean textEvidence, boolean singleRowText) {
                                ocrDecisions.add(scope + ":" + cjkChars + ":" + cjkMapped);
                            }
                        });
                        SelectionRecognitionContext.Slot<Stroke> outSlot =
                                new SelectionRecognitionContext.Slot<Stroke>();
                        Converter.SelectionOutcome<Stroke> sel =
                                conv.convertSelectionGroup(all, ctx, outSlot);
                        if (outSlot.value != null) cachedSlot.value = outSlot.value;
                        if (sel == null) return null;
                        return SelectionBatch.Plan.success(
                                sel.outcome.text, collector.removed, collector.added, sel.kept);
                    }

                    @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                        TestCollectingOps collector = new TestCollectingOps();
                        Converter<Stroke> conv = new Converter<Stroke>(
                                ocrRecognizer, simpleGlyphFactory, collector,
                                new Converter.StrokeAdapter<Stroke>() {
                                    @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                                    @Override public int color(Stroke s) { return s.color; }
                                }, null, mathFormulaFactory, null, true, true, null, null,
                                ocrRefinerStub);
                        conv.setDecisionSink(new Converter.DecisionSink() {
                            @Override public void onSelectionDecision(String scope, int cjkChars,
                                    int cjkMapped, boolean textEvidence, boolean singleRowText) {
                                ocrDecisions.add(scope + ":" + cjkChars + ":" + cjkMapped);
                            }
                        });
                        Converter.SelectionOutcome<Stroke> sel = conv.convertSelectionLine(
                                line, false, groupIsTextFlag[0], cachedSlot.value);
                        if (sel == null || sel.outcome == null || !sel.outcome.converted) {
                            return SelectionBatch.Plan.failure("not-converted");
                        }
                        return SelectionBatch.Plan.success(
                                sel.outcome.text, collector.removed, collector.added, sel.kept);
                    }
                },
                new Geom.BoxOf<Stroke>() {
                    @Override public Geom.Box boxOf(Stroke s) { return Geom.bbox(s.pts); }
                },
                ocrBatchPage, null);

        check(ocrBatchRes.ok, "context-reuse: OCR-refined single-row fallback succeeds");
        checkEq(ocrRecCalls[0], 1,
                "context-reuse: OCR-refined single-row fallback calls recognizer.recognize once");
        checkEq(ocrRefineCalls[0], 1,
                "context-reuse: OCR-refined single-row fallback calls textRefiner.refine once");
        checkEq(ocrBatchRes.removed, 10,
                "context-reuse: OCR-refined fallback converts the 10 CJK strokes");
        checkEq(ocrBatchRes.kept, 3,
                "context-reuse: OCR-refined fallback keeps the 3 protected math strokes");
        check(ocrDecisions.contains("line:5:5"),
                "context-reuse: OCR-refined fallback emits expected line decision");

        // 3. Group precheck sees textDominant on raw HWR directly -> caches raw-only context ->
        // falls back to planLine which reuses raw HWR (0 extra recognize calls) and runs refiner once.
        final int[] rawFallbackRecCalls = new int[]{0};
        final int[] rawFallbackRefineCalls = new int[]{0};
        final SelectionRecognitionContext.Slot<Stroke> rawCachedSlot =
                new SelectionRecognitionContext.Slot<Stroke>();
        final Converter.Recognizer<Stroke> rawCjkRecognizer = new Converter.Recognizer<Stroke>() {
            @Override public Converter.Recognition recognize(List<Stroke> candidates) {
                rawFallbackRecCalls[0]++;
                return hwr("一二三四五",
                        new int[]{0, 2, 4, 6, 8},
                        new int[]{1, 3, 5, 7, 9});
            }
        };
        final Converter.TextRefiner<Stroke> rawPassThroughRefiner = new Converter.TextRefiner<Stroke>() {
            @Override public Converter.Recognition refine(List<Stroke> strokes,
                    List<List<Geom.Point>> points, Converter.Recognition hwr) {
                rawFallbackRefineCalls[0]++;
                return hwr;
            }
        };
        FakePage rawFallbackPage = fakePageOf(ocrFallbackStrokes);
        SelectionBatch.Result<Stroke> rawFallbackRes = SelectionBatch.convert(
                ocrFallbackStrokes,
                new SelectionBatch.Planner<Stroke>() {
                    @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all)
                            throws Exception {
                        ArrayList<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>();
                        for (Stroke s : all) pts.add(s.pts);
                        SelectionMath.Structure probe = SelectionMath.analyze(pts);
                        Converter.Recognition raw = rawCjkRecognizer.recognize(all);
                        rawCachedSlot.value = new SelectionRecognitionContext<Stroke>(
                                all, pts, probe, Boolean.TRUE, raw, true, null, false);
                        check(SelectionMath.textDominantReading(raw.text, pts, probe.protect)
                                || SelectionMath.singleRowTextLine(raw.text, pts),
                                "context-reuse: raw CJK reading triggers group text override");
                        return null;
                    }

                    @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                        TestCollectingOps collector = new TestCollectingOps();
                        Converter<Stroke> conv = new Converter<Stroke>(
                                rawCjkRecognizer, simpleGlyphFactory, collector,
                                new Converter.StrokeAdapter<Stroke>() {
                                    @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                                    @Override public int color(Stroke s) { return s.color; }
                                }, null, mathFormulaFactory, null, true, true, null, null,
                                rawPassThroughRefiner);
                        Converter.SelectionOutcome<Stroke> sel = conv.convertSelectionLine(
                                line, true, true, rawCachedSlot.value);
                        return SelectionBatch.Plan.success(
                                sel.outcome.text, collector.removed, collector.added, sel.kept);
                    }
                },
                new Geom.BoxOf<Stroke>() {
                    @Override public Geom.Box boxOf(Stroke s) { return Geom.bbox(s.pts); }
                },
                rawFallbackPage, null);

        check(rawFallbackRes.ok, "context-reuse: raw group text override fallback succeeds");
        checkEq(rawFallbackRecCalls[0], 1,
                "context-reuse: raw group text override calls recognizer.recognize exactly once");
        checkEq(rawFallbackRefineCalls[0], 1,
                "context-reuse: raw group text override runs textRefiner.refine once in planLine");
        checkEq(rawFallbackRes.removed, 10,
                "context-reuse: raw group text override converts all 10 CJK strokes");
        checkEq(rawFallbackRes.kept, 3,
                "context-reuse: raw group text override keeps 3 unmapped strokes");

        // 4. Ordinary single-row CJK text selection (no math context):
        // group precheck skips HWR and caches geometry-only context; planLine calls HWR once.
        final ArrayList<Stroke> plainLine = new ArrayList<Stroke>();
        for (int i = 0; i < 3; i++) {
            float x = 100f + i * 70f;
            plainLine.add(line("p" + i + "a", x, 100f, x + 50f, 100f, 0xFF111111));
            plainLine.add(line("p" + i + "b", x + 25f, 100f, x + 25f, 160f, 0xFF111111));
        }
        final int[] plainRecCalls = new int[]{0};
        final int[] plainAdapterPointCalls = new int[]{0};
        final SelectionRecognitionContext.Slot<Stroke> plainSlot =
                new SelectionRecognitionContext.Slot<Stroke>();
        FakePage plainPage = fakePageOf(plainLine);
        SelectionBatch.Result<Stroke> plainRes = SelectionBatch.convert(
                plainLine,
                new SelectionBatch.Planner<Stroke>() {
                    @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all) {
                        ArrayList<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>();
                        for (Stroke s : all) pts.add(s.pts);
                        SelectionMath.Structure probe = SelectionMath.analyze(pts);
                        check(!SelectionMath.hasMathContext(pts),
                                "context-reuse: ordinary single-row CJK has no math context");
                        plainSlot.value = new SelectionRecognitionContext<Stroke>(
                                all, pts, probe, Boolean.FALSE, null, false, null, false);
                        return null;
                    }

                    @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                        TestCollectingOps collector = new TestCollectingOps();
                        Converter<Stroke> conv = new Converter<Stroke>(
                                new Converter.Recognizer<Stroke>() {
                                    @Override public Converter.Recognition recognize(List<Stroke> c) {
                                        plainRecCalls[0]++;
                                        return hwr("一二三", new int[]{0, 2, 4}, new int[]{1, 3, 5});
                                    }
                                }, simpleGlyphFactory, collector,
                                new Converter.StrokeAdapter<Stroke>() {
                                    @Override public List<Geom.Point> points(Stroke s) {
                                        plainAdapterPointCalls[0]++;
                                        return s.pts;
                                    }
                                    @Override public int color(Stroke s) { return s.color; }
                                }, null, mathFormulaFactory, null, true, true);
                        Converter.SelectionOutcome<Stroke> sel = conv.convertSelectionLine(
                                line, true, true, plainSlot.value);
                        return SelectionBatch.Plan.success(
                                sel.outcome.text, collector.removed, collector.added, sel.kept);
                    }
                },
                new Geom.BoxOf<Stroke>() {
                    @Override public Geom.Box boxOf(Stroke s) { return Geom.bbox(s.pts); }
                },
                plainPage, null);

        check(plainRes.ok, "context-reuse: ordinary single-row text selection succeeds");
        checkEq(plainRecCalls[0], 1,
                "context-reuse: ordinary single-row text calls recognizer.recognize once");
        checkEq(plainAdapterPointCalls[0], 0,
                "context-reuse: ordinary single-row text reuses cached points without calling adapter.points");
        checkEq(plainRes.removed, 6,
                "context-reuse: ordinary single-row text removes all 6 strokes");
        checkEq(plainRes.kept, 0,
                "context-reuse: ordinary single-row text keeps 0 strokes");

        // 5. Context mismatch safety: multi-row split must NOT reuse group context for sub-lines.
        ArrayList<Stroke> twoRows = new ArrayList<Stroke>(plainLine);
        for (int i = 0; i < 2; i++) {
            float x = 100f + i * 70f;
            twoRows.add(line("r2_" + i + "a", x, 360f, x + 50f, 360f, 0xFF111111));
            twoRows.add(line("r2_" + i + "b", x + 25f, 360f, x + 25f, 420f, 0xFF111111));
        }
        SelectionRecognitionContext<Stroke> fullTwoRowCtx = new SelectionRecognitionContext<Stroke>(
                twoRows, pointsOf(twoRows), SelectionMath.analyze(pointsOf(twoRows)),
                Boolean.FALSE, hwr("WRONG", new int[]{0}, new int[]{0}), true, null, false);
        check(!fullTwoRowCtx.matchesStrokes(plainLine),
                "context-reuse: group context rejects shorter sub-line");
        final int[] multiRowRecCalls = new int[]{0};
        FakePage multiRowPage = fakePageOf(twoRows);
        SelectionBatch.Result<Stroke> multiRowRes = SelectionBatch.convert(
                twoRows,
                new SelectionBatch.Planner<Stroke>() {
                    @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                        TestCollectingOps collector = new TestCollectingOps();
                        Converter<Stroke> conv = new Converter<Stroke>(
                                new Converter.Recognizer<Stroke>() {
                                    @Override public Converter.Recognition recognize(List<Stroke> c) {
                                        multiRowRecCalls[0]++;
                                        if (c.size() == 6) {
                                            return hwr("一二三", new int[]{0, 2, 4}, new int[]{1, 3, 5});
                                        }
                                        return hwr("四五", new int[]{0, 2}, new int[]{1, 3});
                                    }
                                }, simpleGlyphFactory, collector,
                                new Converter.StrokeAdapter<Stroke>() {
                                    @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
                                    @Override public int color(Stroke s) { return s.color; }
                                }, null, null, null, true, false);
                        Converter.SelectionOutcome<Stroke> sel = conv.convertSelectionLine(
                                line, false, true, fullTwoRowCtx);
                        return SelectionBatch.Plan.success(
                                sel.outcome.text, collector.removed, collector.added, sel.kept);
                    }
                },
                new Geom.BoxOf<Stroke>() {
                    @Override public Geom.Box boxOf(Stroke s) { return Geom.bbox(s.pts); }
                },
                multiRowPage, null);
        check(multiRowRes.ok && multiRowRes.lines == 2,
                "context-reuse: multi-row selection splits and converts both rows");
        checkEq(multiRowRecCalls[0], 2,
                "context-reuse: mismatched group context causes each sub-line to recognize independently");
        checkEq(multiRowRes.removed, 10,
                "context-reuse: multi-row selection replaces all 10 strokes");

        // 6. FormulaExecutionHelper direct status & diagnostics verification.
        final ArrayList<String> diagStages = new ArrayList<String>();
        Converter.Diagnostics diag = new Converter.Diagnostics() {
            @Override public void onFormulaFailure(String stage, Throwable cause) {
                diagStages.add(stage + ":" + cause.getClass().getSimpleName());
            }
        };
        Converter.StrokeAdapter<Stroke> basicAdapter = new Converter.StrokeAdapter<Stroke>() {
            @Override public List<Geom.Point> points(Stroke s) { return s.pts; }
            @Override public int color(Stroke s) { return s.color; }
        };
        FormulaExecutionHelper<Stroke> unavailableHelper =
                new FormulaExecutionHelper<Stroke>(null, basicAdapter, diag);
        checkEq(unavailableHelper.prepare(plainLine, pointsOf(plainLine), false, false, false, null).status,
                FormulaExecutionHelper.Status.UNAVAILABLE,
                "FormulaExecutionHelper: null factory -> UNAVAILABLE");

        FormulaExecutionHelper<Stroke> recErrHelper = new FormulaExecutionHelper<Stroke>(
                new Converter.FormulaFactory<Stroke>() {
                    @Override public String recognizeLatex(List<Stroke> strokes) {
                        throw new IllegalStateException("hme boom");
                    }
                    @Override public List<Stroke> buildObjects(String latex, Geom.Box box, int color) {
                        return null;
                    }
                }, basicAdapter, diag);
        FormulaExecutionHelper.Prepared<Stroke> recErr = recErrHelper.prepare(
                plainLine, pointsOf(plainLine), true, true, false, null);
        checkEq(recErr.status, FormulaExecutionHelper.Status.RECOGNIZE_ERROR,
                "FormulaExecutionHelper: recognize exception -> RECOGNIZE_ERROR");
        check("recognize-error".equals(recErr.reasonCode),
                "FormulaExecutionHelper: recognize exception reasonCode");

        FormulaExecutionHelper<Stroke> noCmdHelper = new FormulaExecutionHelper<Stroke>(
                new Converter.FormulaFactory<Stroke>() {
                    @Override public String recognizeLatex(List<Stroke> strokes) { return "x=1"; }
                    @Override public List<Stroke> buildObjects(String latex, Geom.Box box, int color) {
                        return Arrays.asList(line("ok", box.left, box.top, box.right, box.bottom, color));
                    }
                }, basicAdapter, diag);
        checkEq(noCmdHelper.prepare(plainLine, pointsOf(plainLine), true, false, false, null).status,
                FormulaExecutionHelper.Status.NO_COMMAND_NO_STACK,
                "FormulaExecutionHelper: x=1 without stack/simpleFormula -> NO_COMMAND_NO_STACK");
        check(noCmdHelper.prepare(plainLine, pointsOf(plainLine), true, false, true, null).isOk(),
                "FormulaExecutionHelper: x=1 with simpleFormula -> OK");

        FormulaExecutionHelper<Stroke> emptyObjHelper = new FormulaExecutionHelper<Stroke>(
                new Converter.FormulaFactory<Stroke>() {
                    @Override public String recognizeLatex(List<Stroke> strokes) { return "\\frac{1}{2}"; }
                    @Override public List<Stroke> buildObjects(String latex, Geom.Box box, int color) {
                        return new ArrayList<Stroke>();
                    }
                }, basicAdapter, diag);
        FormulaExecutionHelper.Prepared<Stroke> emptyObj = emptyObjHelper.prepare(
                plainLine, pointsOf(plainLine), false, false, false, "formula produced no objects");
        checkEq(emptyObj.status, FormulaExecutionHelper.Status.EMPTY_OBJECTS,
                "FormulaExecutionHelper: empty buildObjects -> EMPTY_OBJECTS");
        check(diagStages.contains("recognize:IllegalStateException")
                        && diagStages.contains("build:IllegalStateException"),
                "FormulaExecutionHelper: diagnostics receives recognize and empty-build stages");
    }

    private static void testOcrConnectionStateMachine() {
        // 1. 默认常量与初始 IDLE 状态检查
        check(OcrProtocol.BIND_TIMEOUT_MS > 0, "OcrProtocol.BIND_TIMEOUT_MS 必须为正数");
        OcrConnectionState<Object, Object, Object> sm =
                new OcrConnectionState<Object, Object, Object>(OcrProtocol.BIND_TIMEOUT_MS);
        checkEq(sm.state(), OcrConnectionState.State.IDLE, "初始状态应为 IDLE");
        checkEq(sm.generation(), 0L, "初始连接代数应为 0");
        check(sm.isIdle() && !sm.isBinding() && !sm.isConnected(), "初始状态标记正确");
        check(sm.shouldStartBind(1000L), "IDLE 状态下应允许发起绑定");

        // 2. 正常绑定 -> 未超时复用等待 -> 成功连接 -> 已连接复用
        Object conn1 = new Object();
        Object binder1 = new Object();
        Object death1 = new Object();
        OcrConnectionState.BindPlan<Object> plan1 = sm.requestBind(conn1, 1000L);
        check(plan1.shouldBind && !plan1.timedOutPreviousBind && plan1.staleConnectionToUnbind == null,
                "第 1 代绑定计划应要求发起绑定且无待回收旧连接");
        checkEq(plan1.generation, 1L, "第 1 代绑定代数应为 1");
        checkEq(sm.state(), OcrConnectionState.State.BINDING, "发起绑定后状态应为 BINDING");
        checkEq(sm.bindStartedAtMs(), 1000L, "应记录绑定起始单调时间戳");

        // 未超过 BIND_TIMEOUT_MS 时重复 requestBind 应复用等待，不签发新代数
        long beforeTimeout = 1000L + OcrProtocol.BIND_TIMEOUT_MS - 1L;
        check(!sm.shouldStartBind(beforeTimeout), "未超时绑定期间 shouldStartBind 应返回 false");
        OcrConnectionState.BindPlan<Object> waitPlan = sm.requestBind(new Object(), beforeTimeout);
        check(!waitPlan.shouldBind && waitPlan.staleConnectionToUnbind == null && waitPlan.generation == 1L,
                "未超时绑定期间应继续等待第 1 代连接");

        // 空 Binder 连接回调被拒绝，且通过 dropByConnection 回收活跃连接
        check(!sm.onConnected(conn1, null, death1), "onConnected 必须拒绝空 Binder");
        checkEq(sm.state(), OcrConnectionState.State.BINDING, "拒绝空 Binder 后状态仍由显式拆连处理");
        OcrConnectionState.DropPlan<Object, Object, Object> nullBinderDrop =
                sm.dropByConnection(conn1, "null-binder");
        check(nullBinderDrop != null && nullBinderDrop.unbind && !nullBinderDrop.unlinkDeath
                && nullBinderDrop.clearCache && nullBinderDrop.connection == conn1,
                "活跃连接收到空 Binder 时应拆连并要求解绑、清缓存");
        check(sm.isIdle(), "空 Binder 拆连后应回到 IDLE");

        // 3. 绑定超时回收与重连恢复
        Object connTimeout = new Object();
        OcrConnectionState.BindPlan<Object> plan2 = sm.requestBind(connTimeout, 2000L);
        check(plan2.shouldBind && plan2.generation == 2L, "第 2 代绑定开始");
        long atTimeout = 2000L + OcrProtocol.BIND_TIMEOUT_MS;
        check(sm.shouldStartBind(atTimeout), "达到 BIND_TIMEOUT_MS 后应允许超时回收并重连");

        Object conn3 = new Object();
        Object binder3 = new Object();
        Object death3 = new Object();
        OcrConnectionState.BindPlan<Object> plan3 = sm.requestBind(conn3, atTimeout);
        check(plan3.shouldBind && plan3.timedOutPreviousBind && plan3.staleConnectionToUnbind == connTimeout,
                "超时重连应返回待异步解绑的旧连接句柄");
        checkEq(plan3.generation, 3L, "超时重连应推进连接代数到 3");
        check(sm.activeConnection() == conn3 && sm.bindStartedAtMs() == atTimeout,
                "超时重连后活跃连接与起始时间应更新为第 3 代");

        // 旧超时连接晚到的 onConnected / onServiceDisconnected / onBindingDied / onNullBinding 全部忽略
        check(!sm.onConnected(connTimeout, new Object(), new Object()),
                "超时被淘汰的旧连接晚到 onConnected 必须被忽略");
        check(sm.dropByConnection(connTimeout, "disconnected") == null,
                "旧连接晚到 onServiceDisconnected 必须被忽略");
        check(sm.dropByConnection(connTimeout, "binding-died") == null,
                "旧连接晚到 onBindingDied 必须被忽略");
        check(sm.dropByConnection(connTimeout, "null-binding") == null,
                "旧连接晚到 onNullBinding 必须被忽略");
        check(sm.dropByConnection(connTimeout, "null-binder") == null,
                "旧连接晚到空 Binder 回调必须被忽略");
        check(!sm.onBindFailed(connTimeout), "旧连接晚到 onBindFailed 必须被忽略");

        // 第 3 代连接成功建立，之后重复 onConnected 与已连接时 requestBind 均保持稳定
        check(sm.onConnected(conn3, binder3, death3), "第 3 代连接应成功进入 CONNECTED");
        check(sm.isConnected() && sm.activeBinder() == binder3 && sm.activeDeathRecipient() == death3,
                "第 3 代连接状态与句柄应一致");
        check(!sm.onConnected(conn3, new Object(), new Object()), "已连接后重复 onConnected 应被拒绝");
        check(!sm.shouldStartBind(atTimeout + OcrProtocol.BIND_TIMEOUT_MS * 10L),
                "已连接状态下不应触发绑定超时重连");
        OcrConnectionState.BindPlan<Object> reusePlan =
                sm.requestBind(new Object(), atTimeout + OcrProtocol.BIND_TIMEOUT_MS * 10L);
        check(!reusePlan.shouldBind && reusePlan.staleConnectionToUnbind == null && reusePlan.generation == 3L,
                "已连接状态下 requestBind 应直接复用当前连接");

        // 4. 协同验证：旧连接/旧 Binder 死亡/旧传输失败不误拆第 4 代新连接也不误清有效缓存
        OcrClientBuffer cacheBuf = new OcrClientBuffer();
        LineImage cachedImg = makeTestLineImage(48, 24, 301);
        OcrConnectionState.DropPlan<Object, Object, Object> drop3 =
                sm.dropByConnection(conn3, "disconnected");
        check(drop3 != null && drop3.generation == 3L && drop3.unbind && drop3.unlinkDeath
                && drop3.binder == binder3 && drop3.deathRecipient == death3,
                "活跃第 3 代连接断开应返回完整的 unlinkDeath 与 unbind 句柄");

        Object conn4 = new Object();
        Object binder4 = new Object();
        Object death4 = new Object();
        OcrConnectionState.BindPlan<Object> plan4 = sm.requestBind(conn4, atTimeout + 100L);
        check(plan4.shouldBind && plan4.generation == 4L, "第 4 代重连启动");
        check(sm.onConnected(conn4, binder4, death4), "第 4 代重连成功");
        cacheBuf.storeCache(cachedImg, makeTestOcrOk("新缓存"), 9000000L);

        // 模拟旧第 3 代所有延迟事件：均不可拆毁第 4 代，也不可清空第 4 代预取缓存
        OcrConnectionState.DropPlan<Object, Object, Object> staleDisconnect =
                sm.dropByConnection(conn3, "disconnected");
        if (staleDisconnect != null && staleDisconnect.clearCache) cacheBuf.clearCache();
        OcrConnectionState.DropPlan<Object, Object, Object> staleBindingDied =
                sm.dropByConnection(conn3, "binding-died");
        if (staleBindingDied != null && staleBindingDied.clearCache) cacheBuf.clearCache();
        OcrConnectionState.DropPlan<Object, Object, Object> staleNullBinding =
                sm.dropByConnection(conn3, "null-binding");
        if (staleNullBinding != null && staleNullBinding.clearCache) cacheBuf.clearCache();
        OcrConnectionState.DropPlan<Object, Object, Object> staleDeath =
                sm.dropByDeath(conn3, binder3, death3, "death");
        if (staleDeath != null && staleDeath.clearCache) cacheBuf.clearCache();
        OcrConnectionState.DropPlan<Object, Object, Object> wrongRecipientDeath =
                sm.dropByDeath(conn4, binder4, new Object(), "death");
        if (wrongRecipientDeath != null && wrongRecipientDeath.clearCache) cacheBuf.clearCache();
        OcrConnectionState.DropPlan<Object, Object, Object> staleTransport =
                sm.dropByBinder(binder3, "DeadObjectException");
        if (staleTransport != null && staleTransport.clearCache) cacheBuf.clearCache();

        check(staleDisconnect == null && staleBindingDied == null && staleNullBinding == null
                && staleDeath == null && wrongRecipientDeath == null && staleTransport == null,
                "所有旧连接、旧 Binder、错配 DeathRecipient 与旧传输失败事件必须被拒绝");
        check(sm.isConnected() && sm.activeConnection() == conn4 && sm.activeBinder() == binder4,
                "第 4 代活跃连接应保持完好");
        checkEq(cacheBuf.cacheSize(), 1, "旧事件被忽略时绝不能误清有效预取缓存");

        // 活跃第 4 代真实传输失败：应拆连并清空缓存
        OcrConnectionState.DropPlan<Object, Object, Object> activeTransport =
                sm.dropByBinder(binder4, "DeadObjectException");
        check(activeTransport != null && activeTransport.generation == 4L
                && activeTransport.unbind && activeTransport.unlinkDeath && activeTransport.clearCache
                && activeTransport.connection == conn4 && activeTransport.binder == binder4
                && activeTransport.deathRecipient == death4,
                "活跃第 4 代传输失败应返回完整清理句柄并指示清空缓存");
        if (activeTransport != null && activeTransport.clearCache) cacheBuf.clearCache();
        checkEq(cacheBuf.cacheSize(), 0, "活跃连接真实失败后应清空缓存");
        check(sm.isIdle(), "活跃连接拆连后应回到 IDLE");

        // 5. bindService 同步失败回滚：回到 IDLE 且不影响后续重试
        Object conn5 = new Object();
        OcrConnectionState.BindPlan<Object> plan5 = sm.requestBind(conn5, atTimeout + 500L);
        check(plan5.shouldBind && plan5.generation == 5L, "第 5 代绑定启动");
        check(sm.onBindFailed(conn5), "活跃绑定失败应成功回滚至 IDLE");
        check(sm.isIdle(), "onBindFailed 后状态应回到 IDLE");
        check(!sm.onBindFailed(conn5), "重复 onBindFailed 应返回 false");

        // 6. 并发交错测试：多线程并发发起旧回调、超时重连与活跃连接，验证代数单调与状态一致
        final OcrConnectionState<Object, Object, Object> concurrentSm =
                new OcrConnectionState<Object, Object, Object>(100L);
        final java.util.concurrent.atomic.AtomicBoolean raceError =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Object raceStaleConn = new Object();
        final Object raceStaleBinder = new Object();
        final Object raceStaleDeath = new Object();
        concurrentSm.requestBind(raceStaleConn, 0L);
        concurrentSm.onConnected(raceStaleConn, raceStaleBinder, raceStaleDeath);
        concurrentSm.dropByConnection(raceStaleConn, "init-drop");

        Thread staleWorker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    for (int i = 0; i < 400; i++) {
                        if (concurrentSm.onConnected(raceStaleConn, raceStaleBinder, raceStaleDeath)) {
                            raceError.set(true);
                        }
                        if (concurrentSm.dropByConnection(raceStaleConn, "disconnected") != null) {
                            raceError.set(true);
                        }
                        if (concurrentSm.dropByBinder(raceStaleBinder, "DeadObjectException") != null) {
                            raceError.set(true);
                        }
                        if (concurrentSm.dropByDeath(raceStaleConn, raceStaleBinder, raceStaleDeath, "death") != null) {
                            raceError.set(true);
                        }
                    }
                } catch (Throwable t) {
                    raceError.set(true);
                }
            }
        });
        staleWorker.start();
        long lastGen = concurrentSm.generation();
        long clock = 1000L;
        for (int i = 0; i < 120; i++) {
            Object c = new Object();
            Object b = new Object();
            Object d = new Object();
            OcrConnectionState.BindPlan<Object> p = concurrentSm.requestBind(c, clock);
            if (!p.shouldBind || p.generation <= lastGen) {
                raceError.set(true);
                break;
            }
            lastGen = p.generation;
            if ((i & 1) == 0) {
                // 偶数轮正常连接并按专属死亡监听拆连
                if (!concurrentSm.onConnected(c, b, d)) {
                    raceError.set(true);
                    break;
                }
                OcrConnectionState.DropPlan<Object, Object, Object> dp =
                        concurrentSm.dropByDeath(c, b, d, "death");
                if (dp == null || dp.connection != c || dp.binder != b || dp.deathRecipient != d) {
                    raceError.set(true);
                    break;
                }
                clock += 10L;
            } else {
                // 奇数轮模拟绑定超时，由下一轮推进时钟触发回收
                clock += 150L;
            }
        }
        try {
            staleWorker.join(3000L);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            raceError.set(true);
        }
        check(!raceError.get(), "多线程并发交错下旧回调绝不能干扰活跃连接或破坏代数单调性");

        // 7. 显式可复用 unbind 与终态 close 生命周期验证
        OcrConnectionState<Object, Object, Object> lifeSm =
                new OcrConnectionState<Object, Object, Object>(OcrProtocol.BIND_TIMEOUT_MS);
        Object lc1 = new Object();
        Object lb1 = new Object();
        Object ld1 = new Object();
        check(lifeSm.requestBind(lc1, 100L).shouldBind, "生命周期测试：第 1 代绑定应成功");
        check(lifeSm.onConnected(lc1, lb1, ld1), "生命周期测试：第 1 代连接应成功");
        OcrConnectionState.DropPlan<Object, Object, Object> unbindPlan = lifeSm.unbind("activity-stop");
        check(unbindPlan != null && unbindPlan.unbind && unbindPlan.unlinkDeath
                && unbindPlan.connection == lc1 && unbindPlan.binder == lb1 && unbindPlan.deathRecipient == ld1,
                "可复用 unbind 应返回待释放的连接与死亡监听句柄");
        check(!lifeSm.isClosed() && lifeSm.isIdle(), "可复用 unbind 后应回到 IDLE 且未关闭");
        check(lifeSm.unbind("repeat-unbind") == null, "IDLE 状态下重复 unbind 应幂等返回 null");

        Object lc2 = new Object();
        Object lb2 = new Object();
        Object ld2 = new Object();
        check(lifeSm.shouldStartBind(200L) && lifeSm.requestBind(lc2, 200L).shouldBind,
                "可复用 unbind 后应允许重新发起绑定");
        check(lifeSm.onConnected(lc2, lb2, ld2), "可复用 unbind 后重连应成功进入 CONNECTED");

        OcrConnectionState.DropPlan<Object, Object, Object> closePlan = lifeSm.close("close");
        check(closePlan != null && closePlan.unbind && closePlan.unlinkDeath
                && closePlan.connection == lc2 && closePlan.binder == lb2 && closePlan.deathRecipient == ld2,
                "终态 close 应返回活跃连接与死亡监听句柄");
        check(lifeSm.isClosed() && !lifeSm.isConnected() && !lifeSm.shouldStartBind(300L),
                "终态 close 后应标记已关闭且拒绝后续绑定");
        check(!lifeSm.requestBind(new Object(), 300L).shouldBind, "关闭后 requestBind 必须拒绝绑定");
        check(!lifeSm.onConnected(lc2, lb2, ld2), "关闭后延迟到达的 onConnected 必须被拒绝");
        check(lifeSm.close("repeat-close") == null, "重复 close 应幂等返回 null");
    }

    private static void testOcrScratchBufferReuseAndEquivalence() {
        OcrScratchBuffer scratch = new OcrScratchBuffer();
        int[][] dims = new int[][]{
                {64, 48},
                {1024, 112},
                {40, 120},
                {2048, 160},
                {64, 48},
                {300, 96}
        };
        float[] peakHorizRef = null;
        FloatBuffer peakDirectRef = null;
        for (int idx = 0; idx < dims.length; idx++) {
            int w = dims[idx][0];
            int h = dims[idx][1];
            byte[] gray = new byte[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    gray[y * w + x] = (byte) ((x * 37 + y * 17 + idx * 53) & 0xff);
                }
            }
            int rw = OcrPreprocessor.resizedWidth(w, h);
            int expectedElems = OcrPreprocessor.inputElementCount(rw);
            float[] baseline = OcrPreprocessor.preprocess(gray, w, h, rw);
            FloatBuffer reused = OcrPreprocessor.preprocess(gray, w, h, rw, scratch);
            check(reused.isDirect(), "preprocess scratch: FloatBuffer isDirect (" + w + "x" + h + ")");
            checkEq(reused.order(), ByteOrder.nativeOrder(),
                    "preprocess scratch: native byte order (" + w + "x" + h + ")");
            checkEq(reused.position(), 0, "preprocess scratch: position=0 (" + w + "x" + h + ")");
            checkEq(reused.limit(), expectedElems,
                    "preprocess scratch: limit matches element count (" + w + "x" + h + ")");
            checkEq(baseline.length, expectedElems,
                    "preprocess scratch: baseline length matches (" + w + "x" + h + ")");
            boolean exactMatch = true;
            for (int i = 0; i < expectedElems; i++) {
                if (Float.floatToRawIntBits(reused.get(i)) != Float.floatToRawIntBits(baseline[i])) {
                    exactMatch = false;
                    break;
                }
            }
            check(exactMatch, "preprocess scratch: bit-exact equivalence with baseline (" + w + "x" + h + ")");
            if (w == 2048 && h == 160) {
                peakHorizRef = scratch.horiz(h * rw);
                peakDirectRef = reused;
            } else if (idx > 3) {
                check(scratch.horiz(h * rw) == peakHorizRef,
                        "preprocess scratch: horiz array reused after peak (" + w + "x" + h + ")");
                check(reused == peakDirectRef,
                        "preprocess scratch: direct FloatBuffer reused after peak (" + w + "x" + h + ")");
            }
        }

        // CTC decoder reuse across varying class counts (grow then shrink).
        List<String> dictSmall = Arrays.asList("甲", "乙", "丙");
        List<String> dictLarge = Arrays.asList("一", "二", "三", "四", "五", "六", "七", "八");
        int[][] ctcCases = new int[][]{
                {6, dictSmall.size() + 2},
                {10, dictLarge.size() + 2},
                {8, dictSmall.size() + 2}
        };
        float[] peakFrameRef = null;
        for (int ci = 0; ci < ctcCases.length; ci++) {
            int T = ctcCases[ci][0];
            int C = ctcCases[ci][1];
            List<String> dict = (C == dictSmall.size() + 2) ? dictSmall : dictLarge;
            float[] logits = new float[T * C];
            for (int t = 0; t < T; t++) {
                for (int c = 0; c < C; c++) {
                    logits[t * C + c] = 0.02f * ((t + c) % 5);
                }
                int winner = (t % 2 == 0) ? 0 : (1 + (t % (C - 1)));
                logits[t * C + winner] = 0.91f - 0.01f * t;
            }
            FloatBuffer fb = ByteBuffer.allocateDirect(logits.length * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
            fb.put(logits);
            fb.flip();
            OcrResult expected = OcrCtcDecoder.decode(fb, T, C, dict);
            OcrResult actual = OcrCtcDecoder.decode(fb, T, C, dict, scratch);
            checkEq(actual.text, expected.text, "ctc scratch: text matches case " + ci);
            checkEq(Float.floatToRawIntBits(actual.confidence),
                    Float.floatToRawIntBits(expected.confidence),
                    "ctc scratch: confidence bit-exact case " + ci);
            check(Arrays.equals(actual.charConfidence, expected.charConfidence),
                    "ctc scratch: charConfidence matches case " + ci);
            check(Arrays.equals(actual.charMargin, expected.charMargin),
                    "ctc scratch: charMargin matches case " + ci);
            check(Arrays.equals(actual.charStartX, expected.charStartX),
                    "ctc scratch: charStartX matches case " + ci);
            check(Arrays.equals(actual.charEndX, expected.charEndX),
                    "ctc scratch: charEndX matches case " + ci);
            if (ci == 1) {
                peakFrameRef = scratch.ctcFrame(C);
            } else if (ci == 2) {
                check(scratch.ctcFrame(C) == peakFrameRef,
                        "ctc scratch: frame array reused when shrinking classes");
            }
        }

        // clear() releases all scratch buffers.
        scratch.clear();
        checkEq(scratch.horizCapacity(), 0, "scratch.clear: horiz released");
        checkEq(scratch.ctcFrameCapacity(), 0, "scratch.clear: ctcFrame released");
        checkEq(scratch.directInputCapacity(), 0, "scratch.clear: directInput released");

        // Null scratch guard.
        expectIae(new Runnable() {
            @Override public void run() {
                OcrPreprocessor.preprocess(new byte[64 * 48], 64, 48, 48, null);
            }
        }, "preprocess rejects null scratch");
        expectIae(new Runnable() {
            @Override public void run() {
                OcrCtcDecoder.decode(FloatBuffer.wrap(new float[5]), 1, 5, Arrays.asList("a", "b", "c"), null);
            }
        }, "decode rejects null scratch");
    }

    private static void testOcrModelCacheStreamingVerification() {
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                "fangsong-model-cache-test-" + System.nanoTime());
        try {
            // Create synthetic multi-chunk (> 8 KiB) model payload.
            final byte[] payload = new byte[OcrModelCache.STREAM_BUFFER_BYTES * 3 + 123];
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) ((i * 31 + 7) & 0xff);
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            final String expectedSha = OcrModelCache.toHex(md.digest(payload));
            final int[] openCount = new int[]{0};
            OcrModelCache.StreamOpener opener = new OcrModelCache.StreamOpener() {
                @Override public InputStream open() {
                    openCount[0]++;
                    return new ByteArrayInputStream(payload);
                }
            };

            // 1. Cold extract: streams once, creates read-only file inside cache dir.
            OcrModelCache.VerifiedModel first = OcrModelCache.ensureCachedModel(
                    tmpRoot, "model.onnx", payload.length, expectedSha, opener);
            check(!first.cacheHit, "model cache: first load is cache miss");
            checkEq(openCount[0], 1, "model cache: opener invoked once on cold extract");
            checkEq(first.sha256, expectedSha, "model cache: sha256 matches");
            checkEq(first.byteCount, (long) payload.length, "model cache: byte count matches");
            check(isReadOnlyFile(first.file),
                    "model cache: cached file exists and is read-only");
            check(first.canonicalPath.startsWith(tmpRoot.getCanonicalPath() + File.separator),
                    "model cache: canonical path contained in private dir");

            // 2. Warm hit: verifies existing file without calling opener again.
            OcrModelCache.VerifiedModel second = OcrModelCache.ensureCachedModel(
                    tmpRoot, "model.onnx", payload.length, expectedSha, opener);
            check(second.cacheHit, "model cache: second load is cache hit");
            checkEq(openCount[0], 1, "model cache: opener not called on valid cache hit");
            checkEq(second.sha256, expectedSha, "model cache: hit sha256 matches");

            // 3. Tampered cache file: detected, deleted, and rebuilt from opener.
            first.file.setWritable(true, true);
            FileOutputStream tamper = new FileOutputStream(first.file);
            try {
                byte[] bad = payload.clone();
                bad[bad.length / 2] ^= 0x5a;
                tamper.write(bad);
            } finally {
                tamper.close();
            }
            OcrModelCache.VerifiedModel rebuilt = OcrModelCache.ensureCachedModel(
                    tmpRoot, "model.onnx", payload.length, expectedSha, opener);
            check(!rebuilt.cacheHit, "model cache: tampered cache forces rebuild");
            checkEq(openCount[0], 2, "model cache: opener re-invoked after tamper");
            checkEq(rebuilt.sha256, expectedSha, "model cache: rebuilt sha256 matches");
            check(isReadOnlyFile(rebuilt.file),
                    "model cache: rebuilt file exists and is read-only");

            // 4. Corrupted asset stream rejected and leaves no stray temp files.
            File badDir = new File(tmpRoot, "bad");
            boolean rejected = false;
            try {
                OcrModelCache.ensureCachedModel(badDir, "model.onnx", payload.length,
                        "0000000000000000000000000000000000000000000000000000000000000000", opener);
            } catch (IllegalStateException expected) {
                rejected = true;
            }
            check(rejected, "model cache: mismatched stream sha256 rejected");
            File[] badFiles = badDir.listFiles();
            check(badFiles == null || badFiles.length == 0,
                    "model cache: failed extraction leaves no temp or cache files");

            // 5. Path traversal filename rejected.
            expectIae(new Runnable() {
                @Override public void run() {
                    try {
                        OcrModelCache.ensureCachedModel(tmpRoot, "../escape.onnx",
                                payload.length, expectedSha, opener);
                    } catch (RuntimeException re) {
                        throw re;
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
            }, "model cache: path traversal rejected");
        } catch (Exception e) {
            check(false, "model cache test threw unexpected exception: " + e);
        } finally {
            deleteTree(tmpRoot);
        }
    }

    private static boolean isReadOnlyFile(File file) throws Exception {
        if (file == null || !file.isFile()) return false;
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(file.toPath());
            return !perms.contains(PosixFilePermission.OWNER_WRITE)
                    && !perms.contains(PosixFilePermission.GROUP_WRITE)
                    && !perms.contains(PosixFilePermission.OTHERS_WRITE);
        } catch (UnsupportedOperationException e) {
            return !file.canWrite();
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteTree(c);
            }
        }
        f.setWritable(true, true);
        f.delete();
    }

    private static void testOcrIdlePolicyStateMachine() {
        OcrIdlePolicy def = new OcrIdlePolicy();
        check(def.getIdleUnloadMs() >= 60_000L && def.getIdleUnloadMs() <= 120_000L,
                "idle policy: default timeout within 60s-120s");
        expectIae(new Runnable() {
            @Override public void run() { new OcrIdlePolicy(0L); }
        }, "idle policy: rejects non-positive timeout");

        OcrIdlePolicy p = new OcrIdlePolicy(75_000L);
        long gen1 = p.onRequestStart();
        checkEq(gen1, 1L, "idle policy: first request generation is 1");
        check(!p.isIdleScheduled(), "idle policy: idle canceled on request start");

        OcrIdlePolicy.FinishDecision d1 = p.onRequestFinish();
        checkEq(d1.action, OcrIdlePolicy.FinishAction.SCHEDULE_IDLE,
                "idle policy: normal finish schedules idle unload");
        checkEq(d1.generation, gen1, "idle policy: decision carries current generation");
        checkEq(d1.idleDelayMs, 75_000L, "idle policy: decision carries configured delay");
        check(p.shouldExecuteIdleUnload(gen1), "idle policy: matching generation may unload");

        // Starting a second request invalidates gen1's idle task.
        long gen2 = p.onRequestStart();
        check(!p.shouldExecuteIdleUnload(gen1), "idle policy: stale generation ignored");

        // Memory pressure during in-flight defers reclaim to finish.
        check(p.onMemoryPressure(), "idle policy: memory pressure accepted while alive");
        check(p.isPendingReclaim(), "idle policy: pendingReclaim set");
        OcrIdlePolicy.FinishDecision d2 = p.onRequestFinish();
        checkEq(d2.action, OcrIdlePolicy.FinishAction.RECLAIM_DEFERRED,
                "idle policy: finish triggers deferred reclaim when memory pressure occurred");
        check(!p.shouldExecuteIdleUnload(gen2), "idle policy: idle not scheduled when reclaiming");
        check(p.consumePendingReclaim(), "idle policy: worker consumes pendingReclaim");
        check(!p.consumePendingReclaim(), "idle policy: second consume is false");

        // Normal idle unload completion clears idleScheduled.
        long gen3 = p.onRequestStart();
        OcrIdlePolicy.FinishDecision d3 = p.onRequestFinish();
        checkEq(d3.action, OcrIdlePolicy.FinishAction.SCHEDULE_IDLE, "idle policy: gen3 schedules idle");
        check(p.shouldExecuteIdleUnload(gen3), "idle policy: gen3 eligible for idle unload");
        p.onIdleUnloadCompleted(gen3);
        check(!p.shouldExecuteIdleUnload(gen3), "idle policy: completed idle unload does not repeat");

        // Destroy blocks future idle unloads and forces destroy reclaim on finish.
        long gen4 = p.onRequestStart();
        p.onDestroy();
        check(p.isDestroyed(), "idle policy: destroyed flag set");
        check(!p.shouldExecuteIdleUnload(gen4), "idle policy: destroyed blocks idle unload");
        check(!p.onMemoryPressure(), "idle policy: memory pressure ignored after destroy");
        OcrIdlePolicy.FinishDecision d4 = p.onRequestFinish();
        checkEq(d4.action, OcrIdlePolicy.FinishAction.RECLAIM_DESTROY,
                "idle policy: finish after destroy returns RECLAIM_DESTROY");
    }

    private static void testStrokeRenderPipelineOptimizations() {
        // 1. BrushProfile.forPenName 全部 6 组预设返回缓存单例。
        BrushProfile fountain1 = BrushProfile.forPenName("com.samsung.pen.FountainPen");
        BrushProfile fountain2 = BrushProfile.forPenName("MontblancFountainPen");
        check(fountain1 == fountain2, "BrushProfile: 钢笔预设应复用同一缓存单例");
        checkEq(fountain1.key, BrushProfile.KEY_FOUNTAIN, "BrushProfile: 钢笔预设 key 正确");

        BrushProfile chinese1 = BrushProfile.forPenName("ChineseBrush");
        BrushProfile chinese2 = BrushProfile.forPenName("pkg.ChineseBrush");
        check(chinese1 == chinese2 && chinese1 != fountain1,
                "BrushProfile: 毛笔预设应复用同一缓存单例");

        BrushProfile calli1 = BrushProfile.forPenName("Calligraphy");
        BrushProfile calli2 = BrushProfile.forPenName("ObliquePen");
        check(calli1 == calli2, "BrushProfile: 书法笔预设应复用同一缓存单例");

        BrushProfile brushPen1 = BrushProfile.forPenName("BrushPen");
        BrushProfile brushPen2 = BrushProfile.forPenName("pkg.BrushPen");
        check(brushPen1 == brushPen2, "BrushProfile: 画笔预设应复用同一缓存单例");

        BrushProfile pencil1 = BrushProfile.forPenName("Pencil");
        BrushProfile pencil2 = BrushProfile.forPenName("ColoredPencil");
        check(pencil1 == pencil2, "BrushProfile: 铅笔预设应复用同一缓存单例");

        BrushProfile def1 = BrushProfile.forPenName("InkPen2");
        BrushProfile def2 = BrushProfile.forPenName(null);
        check(def1 == def2 && def1 != fountain1, "BrushProfile: 默认单位预设应复用同一缓存单例");

        // 2. BrushProfile.transform 单位变换短路与非法点过滤。
        Geom.Box cell = new Geom.Box(100f, 200f, 300f, 400f);
        List<Geom.Point> validPts = Arrays.asList(
                new Geom.Point(120f, 220f),
                new Geom.Point(200f, 300f),
                new Geom.Point(280f, 380f));
        List<Geom.Point> identityOut = def1.transform(validPts, cell);
        check(identityOut == validPts, "BrushProfile.transform: 单位变换且点均合法时应直接复用输入列表");

        Geom.Point keepA = new Geom.Point(120f, 220f);
        Geom.Point keepB = new Geom.Point(260f, 360f);
        List<Geom.Point> mixedPts = Arrays.asList(keepA, null, new Geom.Point(Float.NaN, 1f), keepB);
        List<Geom.Point> filteredOut = def1.transform(mixedPts, cell);
        checkEq(filteredOut.size(), 2, "BrushProfile.transform: 单位变换应过滤非法点");
        check(filteredOut.get(0) == keepA && filteredOut.get(1) == keepB,
                "BrushProfile.transform: 单位变换过滤后应复用原 Geom.Point 实例");

        List<Geom.Point> rotatedOut = fountain1.transform(validPts, cell);
        check(rotatedOut != validPts && rotatedOut.size() == validPts.size(),
                "BrushProfile.transform: 非单位变换应返回新点列");

        // 3. HandStrokeBuilder.smoothPressure 原地滑动窗口与拷贝参考实现数值等价。
        float[] origPres = new float[]{0.76f, 0.85f, 1.02f, 0.94f, 1.08f, 0.88f, 0.72f};
        float[] inPlace = origPres.clone();
        float[] ref = origPres.clone();
        for (int pass = 0; pass < 2; pass++) {
            HandStrokeBuilder.smoothPressure(inPlace);
            float[] refCopy = ref.clone();
            for (int k = 1; k < ref.length - 1; k++) {
                ref[k] = (refCopy[k - 1] + 2f * refCopy[k] + refCopy[k + 1]) / 4f;
            }
            for (int k = 0; k < ref.length; k++) {
                check(Math.abs(inPlace[k] - ref[k]) < 1e-6f,
                        "smoothPressure 第 " + (pass + 1) + " 轮索引 " + k + " 应与参考实现一致");
            }
            check(inPlace[0] == origPres[0] && inPlace[inPlace.length - 1] == origPres[origPres.length - 1],
                    "smoothPressure 应保持首尾采样点不变");
        }
        float[] shortPres = new float[]{0.8f, 0.9f};
        HandStrokeBuilder.smoothPressure(shortPres);
        check(shortPres[0] == 0.8f && shortPres[1] == 0.9f, "smoothPressure 长度不足 3 时保持不变");

        // 4. HandStrokeBuilder.build 合并 6/7 参与原地笔刷压力缩放的数值等价性。
        List<Geom.Point> sampleStroke = Arrays.asList(
                new Geom.Point(110f, 220f),
                new Geom.Point(160f, 240f),
                new Geom.Point(210f, 290f),
                new Geom.Point(270f, 350f));
        BrushProfile[] profiles = new BrushProfile[]{
                fountain1, chinese1, calli1, brushPen1, pencil1, def1
        };
        for (BrushProfile bp : profiles) {
            for (HandStyle hs : HandStyle.all()) {
                StrokeSpec base = HandStrokeBuilder.build(sampleStroke, cell, 0xFF112233,
                        InkStyle.PRESSURE, hs, 8.5f);
                StrokeSpec scaled = HandStrokeBuilder.build(sampleStroke, cell, 0xFF112233,
                        InkStyle.PRESSURE, hs, 8.5f, bp);
                check(base != null && scaled != null,
                        "HandStrokeBuilder.build: 合并路径应生成有效 StrokeSpec");
                checkEq(scaled.xs.length, base.xs.length,
                        "HandStrokeBuilder.build: 点数应与 6 参构建一致");
                check(Math.abs(scaled.penSize - base.penSize) < 1e-6f,
                        "HandStrokeBuilder.build: penSize 应与 6 参构建一致");
                for (int i = 0; i < base.xs.length; i++) {
                    check(Math.abs(scaled.xs[i] - base.xs[i]) < 1e-6f
                            && Math.abs(scaled.ys[i] - base.ys[i]) < 1e-6f,
                            "HandStrokeBuilder.build: 坐标应逐点一致");
                    checkEq(scaled.timestamps[i], base.timestamps[i],
                            "HandStrokeBuilder.build: 时间戳应逐点一致");
                    float expectedP = bp.pressureScale == 1f
                            ? base.pressures[i]
                            : Math.max(0.35f, Math.min(1.35f, base.pressures[i] * bp.pressureScale));
                    check(Math.abs(scaled.pressures[i] - expectedP) < 1e-6f,
                            "HandStrokeBuilder.build: 笔刷压力缩放与限幅应逐点一致");
                }
            }
        }

        // 5. StrokeSpec 公开构造器保留防御性拷贝，包内 wrapOwned 零克隆并保留校验。
        float[] xs = new float[]{10f, 20f};
        float[] ys = new float[]{30f, 40f};
        float[] ps = new float[]{0.8f, 1.0f};
        int[] ts = new int[]{0, 3};
        StrokeSpec pubSpec = new StrokeSpec(GlyphRenderer.FIXED_PEN_NAME, 0xFF000000, 5f,
                xs, ys, ps, ts);
        xs[0] = 999f;
        ps[0] = 1.9f;
        ts[0] = 777;
        check(pubSpec.xs[0] == 10f && pubSpec.pressures[0] == 0.8f && pubSpec.timestamps[0] == 0,
                "StrokeSpec 公开构造器必须保留防御性数组拷贝");

        float[] ownX = new float[]{10f, 20f};
        float[] ownY = new float[]{30f, 40f};
        float[] ownP = new float[]{0.8f, 1.0f};
        int[] ownT = new int[]{0, 3};
        StrokeSpec ownSpec = StrokeSpec.wrapOwned(GlyphRenderer.FIXED_PEN_NAME, 0xFF000000, 5f,
                ownX, ownY, ownP, ownT);
        check(ownSpec.xs == ownX && ownSpec.ys == ownY
                && ownSpec.pressures == ownP && ownSpec.timestamps == ownT,
                "StrokeSpec.wrapOwned 应直接复用独占数组避免克隆");
        expectIae(new Runnable() {
            @Override public void run() {
                StrokeSpec.wrapOwned(GlyphRenderer.FIXED_PEN_NAME, 0xFF000000, 5f,
                        new float[]{10f, 20f}, new float[]{30f, 40f},
                        new float[]{0.8f, 2.5f}, new int[]{0, 3});
            }
        }, "StrokeSpec.wrapOwned 必须保留越界压力校验");

        // 6. densify 使用 Math.sqrt 后的间距与边界保护。
        List<Geom.Point> dense = HandStrokeBuilder.densify(Arrays.asList(
                new Geom.Point(0f, 0f), new Geom.Point(30f, 40f)));
        check(dense.size() >= 2, "densify 应生成密化点列");
        check(Math.abs(dense.get(0).x - 0f) < 1e-6f && Math.abs(dense.get(0).y - 0f) < 1e-6f,
                "densify 应保持起点不变");
        Geom.Point last = dense.get(dense.size() - 1);
        check(Math.abs(last.x - 30f) < 1e-6f && Math.abs(last.y - 40f) < 1e-6f,
                "densify 应保持终点不变");
        for (int i = 1; i < dense.size(); i++) {
            float ddx = dense.get(i).x - dense.get(i - 1).x;
            float ddy = dense.get(i).y - dense.get(i - 1).y;
            float dist = (float) Math.sqrt(ddx * ddx + ddy * ddy);
            check(dist <= HandStrokeBuilder.DENSIFY_SPACING + 1e-3f,
                    "densify 相邻点距不应超过 DENSIFY_SPACING");
        }
    }

    private static List<Geom.Point> strokeFromBox(Geom.Box box) {
        return Arrays.asList(
                new Geom.Point(box.left, box.top),
                new Geom.Point(box.right, box.bottom));
    }

    private static void testSpatialGroupsLeadingDotGuard() {
        Geom.BoxOf<Geom.Box> idBox = new Geom.BoxOf<Geom.Box>() {
            public Geom.Box boxOf(Geom.Box item) { return item; }
        };

        // 1. 文/亠：顶笔短点接长横画，应保持 1 组。
        List<Geom.Box> wenTop = Arrays.asList(
                new Geom.Box(144, 100, 156, 118),
                new Geom.Box(100, 128, 200, 134));
        checkEq(Geom.splitSpatialGroups(wenTop, idBox).size(), 1,
                "行首点起笔：文/亠 顶笔接横画应保持 1 组");

        List<Geom.Box> wenFull = Arrays.asList(
                new Geom.Box(144, 100, 156, 118),
                new Geom.Box(100, 128, 200, 134),
                new Geom.Box(115, 136, 175, 198),
                new Geom.Box(120, 140, 195, 198));
        checkEq(Geom.splitSpatialGroups(wenFull, idBox).size(), 1,
                "行首点起笔：完整汉字 文 应保持 1 组");

        // 2. 字/宀：顶笔短点接左点（水平负重叠）与横钩，应保持 1 组。
        List<Geom.Box> ziRoof = Arrays.asList(
                new Geom.Box(145, 100, 155, 115),
                new Geom.Box(102, 120, 112, 142),
                new Geom.Box(108, 118, 198, 138));
        checkEq(Geom.splitSpatialGroups(ziRoof, idBox).size(), 1,
                "行首点起笔：字/宀 顶笔接左点与横钩应保持 1 组");

        List<Geom.Box> ziFull = Arrays.asList(
                new Geom.Box(145, 100, 155, 115),
                new Geom.Box(102, 120, 112, 142),
                new Geom.Box(108, 118, 198, 138),
                new Geom.Box(122, 146, 178, 156),
                new Geom.Box(148, 154, 156, 198),
                new Geom.Box(112, 168, 188, 176));
        checkEq(Geom.splitSpatialGroups(ziFull, idBox).size(), 1,
                "行首点起笔：完整汉字 字 应保持 1 组");

        // 3. 法/氵：第一点接第二点与第三笔提画，以及完整 法 字，均应保持 1 组。
        List<Geom.Box> waterRadical = Arrays.asList(
                new Geom.Box(105, 105, 120, 118),
                new Geom.Box(100, 138, 115, 150),
                new Geom.Box(102, 165, 125, 195));
        checkEq(Geom.splitSpatialGroups(waterRadical, idBox).size(), 1,
                "行首点起笔：氵 三笔单独书写应保持 1 组");

        List<Geom.Box> faFull = Arrays.asList(
                new Geom.Box(105, 105, 120, 118),
                new Geom.Box(100, 138, 115, 150),
                new Geom.Box(102, 165, 125, 195),
                new Geom.Box(135, 122, 192, 130),
                new Geom.Box(160, 102, 168, 152),
                new Geom.Box(130, 150, 198, 158),
                new Geom.Box(136, 158, 190, 194));
        checkEq(Geom.splitSpatialGroups(faFull, idBox).size(), 1,
                "行首点起笔：完整汉字 法 应保持 1 组");

        // 4. 广 与多点起笔字（兴、学）连续三点起笔应保持 1 组。
        List<Geom.Box> guangChar = Arrays.asList(
                new Geom.Box(146, 100, 156, 116),
                new Geom.Box(104, 122, 198, 130),
                new Geom.Box(104, 128, 118, 198));
        checkEq(Geom.splitSpatialGroups(guangChar, idBox).size(), 1,
                "行首点起笔：广 字应保持 1 组");

        List<Geom.Box> xingChar = Arrays.asList(
                new Geom.Box(110, 102, 122, 118),
                new Geom.Box(144, 100, 156, 116),
                new Geom.Box(178, 102, 192, 120),
                new Geom.Box(100, 132, 200, 140),
                new Geom.Box(115, 156, 142, 196),
                new Geom.Box(158, 156, 188, 196));
        checkEq(Geom.splitSpatialGroups(xingChar, idBox).size(), 1,
                "多点起笔：兴 连续三点起笔应保持 1 组");

        List<Geom.Box> xueChar = Arrays.asList(
                new Geom.Box(112, 100, 124, 114),
                new Geom.Box(144, 100, 156, 114),
                new Geom.Box(176, 102, 190, 118),
                new Geom.Box(102, 122, 112, 140),
                new Geom.Box(108, 120, 198, 138),
                new Geom.Box(122, 146, 178, 156),
                new Geom.Box(148, 154, 156, 198),
                new Geom.Box(110, 168, 190, 176));
        checkEq(Geom.splitSpatialGroups(xueChar, idBox).size(), 1,
                "多点起笔：学 连续三点与宝盖起笔应保持 1 组");

        // 5. 小字号正常手写（40px 字高）：单行点起笔不误拆，两行正常切分为 2 组。
        List<Geom.Box> smallRow1 = Arrays.asList(
                new Geom.Box(117, 100, 123, 107),
                new Geom.Box(100, 111, 140, 114),
                new Geom.Box(105, 114, 132, 140),
                new Geom.Box(108, 114, 138, 140),
                new Geom.Box(152, 102, 188, 108),
                new Geom.Box(168, 104, 172, 138),
                new Geom.Box(150, 134, 190, 140));
        checkEq(Geom.splitSpatialGroups(smallRow1, idBox).size(), 1,
                "小字号手写（40px）：行首点起笔单行不应误拆");

        List<Geom.Box> smallTwoRows = new ArrayList<Geom.Box>(smallRow1);
        // 第二行位于 y = 175..215（行距 35px），同样以点起笔汉字开头。
        smallTwoRows.add(new Geom.Box(117, 175, 123, 182));
        smallTwoRows.add(new Geom.Box(101, 184, 105, 193));
        smallTwoRows.add(new Geom.Box(103, 183, 139, 191));
        smallTwoRows.add(new Geom.Box(110, 195, 135, 215));
        smallTwoRows.add(new Geom.Box(152, 177, 188, 183));
        smallTwoRows.add(new Geom.Box(150, 209, 190, 215));
        List<List<Geom.Box>> smallSplit = Geom.splitSpatialGroups(smallTwoRows, idBox);
        checkEq(smallSplit.size(), 2, "小字号手写（40px）：两行应正常切分为 2 组");
        if (smallSplit.size() == 2) {
            checkEq(smallSplit.get(0).size(), 7, "小字号手写（40px）：第 1 行笔画数正确");
            checkEq(smallSplit.get(1).size(), 6, "小字号手写（40px）：第 2 行笔画数正确");
        }

        // 6. 两行均以点起笔汉字开头：标准行距 80px 与紧凑行距 55px 均准确拆分为 2 组。
        List<Geom.Box> twoDotRowsGap80 = new ArrayList<Geom.Box>(wenFull);
        twoDotRowsGap80.add(new Geom.Box(105, 278, 120, 291));
        twoDotRowsGap80.add(new Geom.Box(100, 311, 115, 323));
        twoDotRowsGap80.add(new Geom.Box(102, 338, 125, 368));
        twoDotRowsGap80.add(new Geom.Box(135, 295, 192, 303));
        twoDotRowsGap80.add(new Geom.Box(160, 278, 168, 325));
        twoDotRowsGap80.add(new Geom.Box(130, 323, 198, 331));
        List<List<Geom.Box>> splitGap80 = Geom.splitSpatialGroups(twoDotRowsGap80, idBox);
        checkEq(splitGap80.size(), 2, "双行点起笔（标准行距 80px）：应拆分为 2 组");
        if (splitGap80.size() == 2) {
            checkEq(splitGap80.get(0).size(), 4, "双行点起笔（标准行距 80px）：第 1 行笔画数正确");
            checkEq(splitGap80.get(1).size(), 6, "双行点起笔（标准行距 80px）：第 2 行笔画数正确");
        }

        List<Geom.Box> twoDotRowsGap55 = new ArrayList<Geom.Box>(wenFull);
        // 第 1 行 bottom = 198，第 2 行 top = 253（行距 55px）。
        twoDotRowsGap55.add(new Geom.Box(145, 253, 155, 268));
        twoDotRowsGap55.add(new Geom.Box(102, 273, 112, 295));
        twoDotRowsGap55.add(new Geom.Box(108, 271, 198, 291));
        twoDotRowsGap55.add(new Geom.Box(122, 299, 178, 309));
        twoDotRowsGap55.add(new Geom.Box(148, 307, 156, 351));
        List<List<Geom.Box>> splitGap55 = Geom.splitSpatialGroups(twoDotRowsGap55, idBox);
        checkEq(splitGap55.size(), 2, "双行点起笔（紧凑行距 55px）：应拆分为 2 组");
        if (splitGap55.size() == 2) {
            checkEq(splitGap55.get(0).size(), 4, "双行点起笔（紧凑行距 55px）：第 1 行笔画数正确");
            checkEq(splitGap55.get(1).size(), 5, "双行点起笔（紧凑行距 55px）：第 2 行笔画数正确");
        }

        // 7. 链路集成验证：SelectionMath.spatialRows 与 OcrPrefetchPlanner.plan 对行首点起笔单行返回 1 行。
        List<List<Geom.Point>> leadingDotLineStrokes = new ArrayList<List<Geom.Point>>();
        for (Geom.Box b : faFull) {
            leadingDotLineStrokes.add(strokeFromBox(b));
        }
        // 在同一行右侧续写一个常规汉字，模拟真实词语（如“法制”）。
        leadingDotLineStrokes.add(strokeFromBox(new Geom.Box(220, 110, 300, 118)));
        leadingDotLineStrokes.add(strokeFromBox(new Geom.Box(256, 102, 264, 196)));
        leadingDotLineStrokes.add(strokeFromBox(new Geom.Box(222, 150, 298, 158)));
        checkEq(SelectionMath.spatialRows(leadingDotLineStrokes), 1,
                "SelectionMath.spatialRows：行首点起笔单行应返回 1 行");
        List<LineImage> prefetched = OcrPrefetchPlanner.plan(leadingDotLineStrokes);
        checkEq(prefetched.size(), 1,
                "OcrPrefetchPlanner.plan：行首点起笔单行应生成 1 张预取行图");
    }

    private static List<PageTracker.ObjectKey> objectKeys(String prefix, int count) {
        List<PageTracker.ObjectKey> keys = new ArrayList<PageTracker.ObjectKey>(count);
        for (int i = 0; i < count; i++) {
            keys.add(new PageTracker.ObjectKey(prefix + "-" + i, 30000 + i));
        }
        return keys;
    }

    private static void testAuthoritativeBaselineShrinkAndPartialErase() {
        // 1. 权威基线建立后收到对象数缩小的同页快照：同步下调基线并保持 authoritative，
        //    后续续写第一笔即可触发自动转换，擦空后多笔快照也不误判为冷加载。
        {
            PageTracker t = new PageTracker();
            Object page = new Object();
            t.forceBaseline(page, "shrink-snap", 4101, 10, "post-convert");
            PageTracker.Decision shrunk = t.onObservation(
                    new PageTracker.Observation(page, "shrink-snap", 4101,
                            objectKeys("ss", 5)), true);
            check(shrunk.accepted && !shrunk.pageChanged,
                    "权威基线收缩：5 对象同页快照应被接受且不切页");
            checkEq(shrunk.baseline, 5, "权威基线收缩：baseline 应同步下调至 5");
            checkEq(shrunk.lastSeen, 5, "权威基线收缩：lastSeen 应同步下调至 5");
            check(!shrunk.scheduleAuto, "权威基线收缩：缩小快照本身不调度转换");
            check(t.hasAuthoritativeBaseline(), "权威基线收缩：authoritative 标志应保持为真");

            PageTracker.Decision next = t.onObservation(
                    new PageTracker.Observation(page, "shrink-snap", 4101,
                            objectKeys("ss", 6)), true);
            check(next.accepted && !next.pageChanged && next.scheduleAuto,
                    "权威基线收缩后第 6 笔快照应立即调度自动转换");
            checkEq(next.baseline, 5, "权威基线收缩后续写：baseline 保持 5");
            checkEq(next.lastSeen, 6, "权威基线收缩后续写：lastSeen 更新为 6");

            // 全部擦空至 0 后连续写入 2 笔，因 authoritative 仍为真，不应被误判为冷加载已有内容。
            PageTracker.Decision cleared = t.onObservation(
                    new PageTracker.Observation(page, "shrink-snap", 4101,
                            objectKeys("ss", 0)), true);
            checkEq(cleared.baseline, 0, "权威基线擦空：baseline 下调至 0");
            checkEq(cleared.lastSeen, 0, "权威基线擦空：lastSeen 下调至 0");
            check(!cleared.scheduleAuto && t.hasAuthoritativeBaseline(),
                    "权威基线擦空：不调度且保持 authoritative");
            PageTracker.Decision twoStrokes = t.onObservation(
                    new PageTracker.Observation(page, "shrink-snap", 4101,
                            objectKeys("ss", 2)), true);
            check(twoStrokes.scheduleAuto && twoStrokes.baseline == 0 && twoStrokes.lastSeen == 2,
                    "权威基线擦空后双笔快照应正常调度转换而非冷加载基线");
        }

        // 2. 同页 onUserAppend 高基线自愈重锚：未命中移除事件时直接收到追加事件。
        {
            PageTracker t = new PageTracker();
            Object page = new Object();
            t.forceBaseline(page, "append-heal", 4102, 10, "post-convert");
            PageTracker.Decision a1 = t.onUserAppend(page, "append-heal", 4102, 5, 6, true);
            check(a1.accepted && !a1.pageChanged && a1.scheduleAuto,
                    "同页追加自愈：第 6 笔应接受并触发防抖调度");
            checkEq(a1.baseline, 5, "同页追加自愈：baseline 应重锚至 5");
            checkEq(a1.lastSeen, 6, "同页追加自愈：lastSeen 应同步至 6");

            PageTracker.Decision a2 = t.onUserAppend(page, "append-heal", 4102, 6, 7, true);
            check(a2.accepted && !a2.pageChanged && a2.scheduleAuto,
                    "同页追加自愈：后续第 7 笔应继续触发防抖调度");
            checkEq(a2.baseline, 5, "同页追加自愈：后续笔画保持 baseline 为 5");
            checkEq(a2.lastSeen, 7, "同页追加自愈：lastSeen 更新为 7");

            // autoEnabled=false 时同样重锚基线但不调度。
            PageTracker tOff = new PageTracker();
            Object pageOff = new Object();
            tOff.forceBaseline(pageOff, "append-heal-off", 4103, 10, "post-convert");
            PageTracker.Decision offDec = tOff.onUserAppend(
                    pageOff, "append-heal-off", 4103, 5, 6, false);
            check(offDec.accepted && !offDec.scheduleAuto
                    && offDec.baseline == 5 && offDec.lastSeen == 6,
                    "关闭自动转换时同页追加仍同步重锚基线且不调度");
        }

        // 3. 同页未低于基线但先缩小再追加（totalCount <= lastSeen 且 newObjectIndex >= baseline）。
        {
            PageTracker t = new PageTracker();
            Object page = new Object();
            t.forceBaseline(page, "shrink-append", 4104, 10, "post-convert");
            for (int i = 10; i < 15; i++) {
                t.onUserAppend(page, "shrink-append", 4104, i, i + 1, true);
            }
            checkEq(t.currentBaseline(), 10, "缩小再追加前置：baseline 为 10");
            checkEq(t.currentLastSeen(), 15, "缩小再追加前置：lastSeen 为 15");

            PageTracker.Decision afterPartial = t.onUserAppend(
                    page, "shrink-append", 4104, 12, 13, true);
            check(afterPartial.accepted && !afterPartial.pageChanged && afterPartial.scheduleAuto,
                    "同页先缩小再追加：仍高于基线时应允许调度防抖");
            checkEq(afterPartial.baseline, 10, "同页先缩小再追加：baseline 保持 10 不下移");
            checkEq(afterPartial.lastSeen, 13, "同页先缩小再追加：lastSeen 同步为真实对象数 13");
        }

        // 4. 局部擦除保留未转区间与全部擦除边界。
        {
            PageTracker t = new PageTracker();
            Object page = new Object();
            PageTracker.Decision init = t.forceBaseline(page, "partial-erase", 4105, 10, "post-convert");
            PendingBatch pending = new PendingBatch();
            PendingBatch.KeyOf keyOf = new PendingBatch.KeyOf() {
                @Override public PageTracker.ObjectKey keyOf(Object item) {
                    return (PageTracker.ObjectKey) item;
                }
            };
            List<PageTracker.ObjectKey> all15 = objectKeys("pe", 15);
            for (int i = 10; i < 15; i++) {
                PageTracker.Decision add = t.onUserAppend(page, "partial-erase", 4105, i, i + 1, true);
                pending.add(add.groupId, Arrays.asList((Object) all15.get(i)), keyOf);
            }
            checkEq(pending.size(), 5, "局部擦除前置：待转队列含 5 笔");

            // 擦除最后 2 笔，剩余 13 个对象（高于基线 10）。
            List<PageTracker.ObjectKey> live13 = new ArrayList<PageTracker.ObjectKey>(all15.subList(0, 13));
            PageTracker.Decision partial = t.onObservation(
                    new PageTracker.Observation(page, "partial-erase", 4105, live13), true);
            check(partial.accepted && !partial.pageChanged && !partial.scheduleAuto,
                    "局部擦除快照：同页接受且快照决策不直接触发增长调度");
            checkEq(partial.baseline, 10, "局部擦除快照：baseline 保持 10");
            checkEq(partial.lastSeen, 13, "局部擦除快照：lastSeen 更新为 13");
            check(partial.lastSeen > partial.baseline,
                    "局部擦除快照：满足 lastSeen > baseline 以供 onPageObjects 重调度");
            PendingBatch.Resolved resolved = pending.resolveAgainst(live13, keyOf);
            checkEq(resolved.dropped, 2, "局部擦除快照：裁剪掉已擦除的 2 笔待转对象");
            checkEq(resolved.strokes.size(), 3, "局部擦除快照：保留剩余 3 笔未转新笔迹");

            // 全部擦除至基线 10：lastSeen == baseline，应取消防抖不转换。
            List<PageTracker.ObjectKey> live10 = new ArrayList<PageTracker.ObjectKey>(all15.subList(0, 10));
            PageTracker.Decision exactBase = t.onObservation(
                    new PageTracker.Observation(page, "partial-erase", 4105, live10), true);
            checkEq(exactBase.baseline, 10, "全部擦除至基线：baseline 保持 10");
            checkEq(exactBase.lastSeen, 10, "全部擦除至基线：lastSeen 等于 baseline");
            check(!exactBase.scheduleAuto, "全部擦除至基线：不触发自动转换");

            // 继续擦除至低于基线（8 个对象）：baseline 与 lastSeen 同步降至 8。
            List<PageTracker.ObjectKey> live8 = new ArrayList<PageTracker.ObjectKey>(all15.subList(0, 8));
            PageTracker.Decision belowBase = t.onObservation(
                    new PageTracker.Observation(page, "partial-erase", 4105, live8), true);
            checkEq(belowBase.baseline, 8, "擦除低于基线：baseline 下调至 8");
            checkEq(belowBase.lastSeen, 8, "擦除低于基线：lastSeen 等于 baseline（8）");
            check(!belowBase.scheduleAuto, "擦除低于基线：不触发自动转换");
            checkEq(belowBase.groupId, init.groupId, "擦除全程保持同一页面组");
        }

        // 5. 历史撤销抑制边界：HistoryGuard 抑制窗口内收到缩小或恢复快照不得误转历史墨迹。
        {
            PageTracker t = new PageTracker();
            HistoryGuard guard = new HistoryGuard();
            Object page = new Object();
            PageTracker.Decision init = t.forceBaseline(page, "hist-bound", 4106, 10, "post-convert");
            for (int i = 10; i < 15; i++) {
                t.onUserAppend(page, "hist-bound", 4106, i, i + 1, true);
            }
            guard.onHistoryEvent(PageTracker.HISTORY_UNDO, init.groupId);
            check(guard.isSuppressedFor(init.groupId),
                    "历史撤销抑制边界：UNDO 事件应激活当前页面组抑制");

            PageTracker.Decision shrunkWhileSuppressed = t.onObservation(
                    new PageTracker.Observation(page, "hist-bound", 4106,
                            objectKeys("hb", 13)), true);
            checkEq(shrunkWhileSuppressed.baseline, 10,
                    "历史撤销抑制边界：缩小快照保持 baseline=10");
            checkEq(shrunkWhileSuppressed.lastSeen, 13,
                    "历史撤销抑制边界：缩小快照更新 lastSeen=13");
            check(guard.isSuppressedFor(shrunkWhileSuppressed.groupId),
                    "历史撤销抑制边界：抑制窗口持续生效，阻止 onPageObjects 重调度");

            // 只有真实用户正向提交才解除抑制。
            guard.onUserAdd(init.groupId);
            check(!guard.isSuppressedFor(init.groupId),
                    "历史撤销抑制边界：真实用户提交后解除抑制");
        }
    }

    private static void testMixedFormulaUnicodeSymbols() {
        MixedFormulaPlanner.GlyphLookup allGlyphs = new MixedFormulaPlanner.GlyphLookup() {
            public boolean hasGlyph(char ch) { return true; }
        };

        // 1. 验证单一真值表精确覆盖 13 个 Unicode 数学符号，且不误扩希腊字母/中文标点/ASCII
        final char[] all13 = new char[]{
                '\u00d7', // ×
                '\u00f7', // ÷
                '\u221a', // √
                '\u2211', // ∑
                '\u222b', // ∫
                '\u2264', // ≤
                '\u2265', // ≥
                '\u2260', // ≠
                '\u00b1', // ±
                '\u2192', // →
                '\u2248', // ≈
                '\u221e', // ∞
                '\u2202'  // ∂
        };
        final char[] strong5 = new char[]{'\u221a', '\u2211', '\u222b', '\u221e', '\u2202'};
        final char[] operand8 = new char[]{
                '\u00d7', '\u00f7', '\u2264', '\u2265', '\u2260', '\u00b1', '\u2192', '\u2248'
        };
        for (int i = 0; i < all13.length; i++) {
            char sym = all13[i];
            check(MixedFormulaPlanner.isUnicodeMathSymbol(sym),
                    "Unicode 符号真值表应包含符号: " + sym);
        }
        check(!MixedFormulaPlanner.isUnicodeMathSymbol('\u03b1'),
                "Unicode 符号真值表不应包含希腊字母 α");
        check(!MixedFormulaPlanner.isUnicodeMathSymbol('\uff0c'),
                "Unicode 符号真值表不应包含全角逗号");
        check(!MixedFormulaPlanner.isUnicodeMathSymbol('+'),
                "Unicode 符号真值表不应包含 ASCII 运算符 +");

        // 2. 逐一验证全部 13 个符号带操作数时都能完整进入单一 FORMULA 分段
        for (int i = 0; i < all13.length; i++) {
            char sym = all13[i];
            String text = "求x" + sym + "1";
            List<MixedFormulaPlanner.Segment> segs = MixedFormulaPlanner.plan(
                    text, new int[]{0, 1, 2, 3}, new int[]{0, 1, 2, 3},
                    4, allGlyphs, null);
            check(segs != null && segs.size() == 2
                    && segs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                    && segs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                    && segs.get(1).strokeStart == 1 && segs.get(1).strokeEnd == 3
                    && ("x" + sym + "1").equals(segs.get(1).text),
                    "13 符号全覆盖分段应产出完整单一 FORMULA: " + text);
        }

        // 3. 场景一与场景二：纯 Unicode 公式与混合 ASCII+Unicode 公式（含空格合并）
        final String[] mixedCases = new String[]{
                "求 2 \u00d7 3",
                "若 x \u2265 0",
                "已知 z = \u221ax",
                "求 x + y \u2265 0",
                "偏导 \u2202f/\u2202x = 0"
        };
        final String[] expectedCjk = new String[]{"求", "若", "已知", "求", "偏导"};
        final String[] expectedFormula = new String[]{
                "2\u00d73",
                "x\u22650",
                "z=\u221ax",
                "x+y\u22650",
                "\u2202f/\u2202x=0"
        };
        for (int c = 0; c < mixedCases.length; c++) {
            String text = mixedCases[c];
            int n = text.length();
            int[] st = new int[n];
            int[] en = new int[n];
            final List<Geom.Box> boxes = new ArrayList<Geom.Box>();
            int strokeIdx = 0;
            int formulaStrokeStart = -1;
            int formulaStrokeEnd = -1;
            for (int i = 0; i < n; i++) {
                char ch = text.charAt(i);
                if (Character.isWhitespace(ch)) {
                    st[i] = -1;
                    en[i] = -1;
                } else {
                    st[i] = strokeIdx;
                    en[i] = strokeIdx;
                    float x0 = 100f + strokeIdx * 80f;
                    boxes.add(new Geom.Box(x0, 100f, x0 + 60f, 200f));
                    if (!Converter.isCjkChar(ch)) {
                        if (formulaStrokeStart < 0) formulaStrokeStart = strokeIdx;
                        formulaStrokeEnd = strokeIdx;
                    }
                    strokeIdx++;
                }
            }
            MixedFormulaPlanner.BoxLookup lookup = new MixedFormulaPlanner.BoxLookup() {
                public Geom.Box boxOf(int idx) {
                    return idx >= 0 && idx < boxes.size() ? boxes.get(idx) : null;
                }
            };
            List<MixedFormulaPlanner.Segment> segs = MixedFormulaPlanner.plan(
                    text, st, en, strokeIdx, allGlyphs, lookup);
            check(segs != null && segs.size() == 2,
                    "混排公式应产出 1 个 CJK 与 1 个完整 FORMULA 分段: " + text);
            if (segs != null && segs.size() == 2) {
                checkEq(segs.get(0).kind, MixedFormulaPlanner.Kind.CJK,
                        "首段应为 CJK: " + text);
                checkEq(segs.get(0).text, expectedCjk[c],
                        "首段 CJK 文本应匹配: " + text);
                checkEq(segs.get(1).kind, MixedFormulaPlanner.Kind.FORMULA,
                        "次段应为 FORMULA: " + text);
                checkEq(segs.get(1).text, expectedFormula[c],
                        "公式分段文本应完整合并: " + text);
                checkEq(segs.get(1).strokeStart, formulaStrokeStart,
                        "公式分段起始笔画应覆盖首符号: " + text);
                checkEq(segs.get(1).strokeEnd, formulaStrokeEnd,
                        "公式分段结束笔画应覆盖末符号: " + text);
            }
        }

        // 4. 场景三：中文文本中的孤立二元/连接符（含“步骤一 → 步骤二”）降级保留原墨迹
        List<MixedFormulaPlanner.Segment> arrowSegs = MixedFormulaPlanner.plan(
                "步骤一 \u2192 步骤二",
                new int[]{0, 1, 2, -1, 3, -1, 4, 5, 6},
                new int[]{0, 1, 2, -1, 3, -1, 4, 5, 6},
                7, allGlyphs, null);
        check(arrowSegs != null && arrowSegs.size() == 2
                && arrowSegs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                && "步骤一".equals(arrowSegs.get(0).text)
                && arrowSegs.get(1).kind == MixedFormulaPlanner.Kind.CJK
                && "步骤二".equals(arrowSegs.get(1).text),
                "孤立流程箭头“步骤一 → 步骤二”不应生成 FORMULA 分段");

        for (int i = 0; i < operand8.length; i++) {
            char op = operand8[i];
            String text = "甲" + op + "乙";
            List<MixedFormulaPlanner.Segment> loneSegs = MixedFormulaPlanner.plan(
                    text, new int[]{0, 1, 2}, new int[]{0, 1, 2},
                    3, allGlyphs, null);
            check(loneSegs != null && loneSegs.size() == 2
                    && loneSegs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                    && loneSegs.get(1).kind == MixedFormulaPlanner.Kind.CJK,
                    "中文正文中的孤立二元符号应降级保留原墨迹: " + text);
        }

        // 强数学结构/微积分符号（√、∑、∫、∞、∂）即使无字母数字操作数也可作为显式公式证据
        for (int i = 0; i < strong5.length; i++) {
            char sym = strong5[i];
            String text = "求" + sym;
            List<MixedFormulaPlanner.Segment> strongSegs = MixedFormulaPlanner.plan(
                    text, new int[]{0, 1}, new int[]{0, 1},
                    2, allGlyphs, null);
            check(strongSegs != null && strongSegs.size() == 2
                    && strongSegs.get(1).kind == MixedFormulaPlanner.Kind.FORMULA
                    && String.valueOf(sym).equals(strongSegs.get(1).text),
                    "强数学结构符号应直接认定为显式公式证据: " + text);
        }

        // 5. formulaSegmentsAllowed == false 保护路径：13 个符号均不得产出 FORMULA 分段
        for (int i = 0; i < all13.length; i++) {
            char sym = all13[i];
            String text = "求x" + sym + "1";
            List<MixedFormulaPlanner.Segment> disabledSegs = MixedFormulaPlanner.plan(
                    text, new int[]{0, 1, 2, 3}, new int[]{0, 1, 2, 3},
                    4, allGlyphs, null, false);
            check(disabledSegs != null && disabledSegs.size() == 1
                    && disabledSegs.get(0).kind == MixedFormulaPlanner.Kind.CJK
                    && "求".equals(disabledSegs.get(0).text),
                    "禁用公式分段时 Unicode 数学符号不应产出 FORMULA: " + text);
        }

        // 6. MAX_FORMULA_STROKES 上限保护：超限 Unicode 运算符公式仍返回 null
        int over = MixedFormulaPlanner.MAX_FORMULA_STROKES + 1;
        int[] overSt = new int[1 + over];
        int[] overEn = new int[1 + over];
        overSt[0] = 0; overEn[0] = 0;
        StringBuilder overSb = new StringBuilder("求");
        for (int k = 0; k < over; k++) {
            overSt[1 + k] = 1 + k;
            overEn[1 + k] = 1 + k;
            overSb.append(k % 2 == 0 ? 'x' : '\u00d7');
        }
        check(MixedFormulaPlanner.plan(overSb.toString(), overSt, overEn,
                1 + over, allGlyphs, null) == null,
                "超过 MAX_FORMULA_STROKES 的 Unicode 公式分段应返回 null");

        // 7. Converter.convertLine 端到端集成测试：验证完整公式单次送入 FormulaFactory.recognizeLatex
        // (a) 混合公式“已知 z = √x”：2 个 CJK 字（4 笔）+ 4 个公式字符（4 笔）
        List<Stroke> sqrtStrokes = Arrays.asList(
                line("c0", 100, 100, 160, 100, 0xFF112233),
                line("c1", 130, 100, 130, 200, 0xFF112233),
                line("c2", 180, 100, 240, 100, 0xFF112233),
                line("c3", 210, 100, 210, 200, 0xFF112233),
                line("f0", 280, 100, 340, 200, 0xFF112233), // z
                line("f1", 360, 135, 410, 165, 0xFF112233), // =
                line("f2", 430, 100, 480, 200, 0xFF112233), // √
                line("f3", 500, 100, 560, 200, 0xFF112233)); // x
        Fixture sqrtFx = new Fixture(sqrtStrokes, 0, 1);
        sqrtFx.recText = "已知 z = \u221ax";
        sqrtFx.recStart = new int[]{0, 2, -1, 4, -1, 5, -1, 6, 7};
        sqrtFx.recEnd = new int[]{1, 3, -1, 4, -1, 5, -1, 6, 7};
        sqrtFx.mixedEnabled = true;
        sqrtFx.formulaEnabled = true;
        sqrtFx.latex = "z = \\sqrt{x}";
        Converter.Outcome sqrtOut = sqrtFx.run();
        check(sqrtOut.converted && !sqrtOut.failed,
                "端到端 convertLine “已知 z = √x”应转换成功");
        checkEq(sqrtOut.text, "已知/z = \\sqrt{x}",
                "端到端 convertLine “已知 z = √x”输出应包含完整中文与公式");
        checkEq(countLatexCalls(sqrtFx.calls), 1,
                "端到端 convertLine “已知 z = √x”应仅调用一次 recognizeLatex");
        check(sqrtFx.calls.contains("latex:4"),
                "端到端 convertLine “已知 z = √x”应将全部 4 笔公式一次性送入 recognizeLatex");
        checkEq(sqrtOut.removed, 8,
                "端到端 convertLine “已知 z = √x”应完整替换全部 8 笔无残缺遗留");

        // (b) 混合偏导公式“偏导 ∂f/∂x = 0”：2 个 CJK 字（4 笔）+ 7 个公式字符（7 笔）
        List<Stroke> partialStrokes = Arrays.asList(
                line("p0", 100, 100, 160, 100, 0xFF112233),
                line("p1", 130, 100, 130, 200, 0xFF112233),
                line("p2", 180, 100, 240, 100, 0xFF112233),
                line("p3", 210, 100, 210, 200, 0xFF112233),
                line("pf0", 280, 100, 330, 200, 0xFF112233), // ∂
                line("pf1", 350, 100, 400, 200, 0xFF112233), // f
                line("pf2", 420, 100, 460, 200, 0xFF112233), // /
                line("pf3", 480, 100, 530, 200, 0xFF112233), // ∂
                line("pf4", 550, 100, 600, 200, 0xFF112233), // x
                line("pf5", 620, 135, 670, 165, 0xFF112233), // =
                line("pf6", 690, 100, 740, 200, 0xFF112233)); // 0
        Fixture partialFx = new Fixture(partialStrokes, 0, 1);
        partialFx.recText = "偏导 \u2202f/\u2202x = 0";
        partialFx.recStart = new int[]{0, 2, -1, 4, 5, 6, 7, 8, -1, 9, -1, 10};
        partialFx.recEnd = new int[]{1, 3, -1, 4, 5, 6, 7, 8, -1, 9, -1, 10};
        partialFx.mixedEnabled = true;
        partialFx.formulaEnabled = true;
        partialFx.latex = "\\frac{\\partial f}{\\partial x} = 0";
        Converter.Outcome partialOut = partialFx.run();
        check(partialOut.converted && !partialOut.failed,
                "端到端 convertLine “偏导 ∂f/∂x = 0”应转换成功");
        checkEq(countLatexCalls(partialFx.calls), 1,
                "端到端 convertLine “偏导 ∂f/∂x = 0”应仅调用一次 recognizeLatex");
        check(partialFx.calls.contains("latex:7"),
                "端到端 convertLine “偏导 ∂f/∂x = 0”应将全部 7 笔公式一次性送入 recognizeLatex");
        checkEq(partialOut.removed, 11,
                "端到端 convertLine “偏导 ∂f/∂x = 0”应完整替换全部 11 笔无残缺遗留");

        // (c) 纯 Unicode 运算符公式“求 2 × 3”：1 个 CJK 字（2 笔）+ 3 个公式字符（3 笔）
        List<Stroke> mulStrokes = Arrays.asList(
                line("m0", 100, 100, 160, 100, 0xFF112233),
                line("m1", 130, 100, 130, 200, 0xFF112233),
                line("mf0", 200, 100, 250, 200, 0xFF112233), // 2
                line("mf1", 270, 100, 320, 200, 0xFF112233), // ×
                line("mf2", 340, 100, 390, 200, 0xFF112233)); // 3
        Fixture mulFx = new Fixture(mulStrokes, 0, 1);
        mulFx.recText = "求 2 \u00d7 3";
        mulFx.recStart = new int[]{0, -1, 2, -1, 3, -1, 4};
        mulFx.recEnd = new int[]{1, -1, 2, -1, 3, -1, 4};
        mulFx.mixedEnabled = true;
        mulFx.formulaEnabled = true;
        mulFx.latex = "2 \\times 3";
        Converter.Outcome mulOut = mulFx.run();
        check(mulOut.converted && !mulOut.failed,
                "端到端 convertLine “求 2 × 3”应转换成功");
        checkEq(countLatexCalls(mulFx.calls), 1,
                "端到端 convertLine “求 2 × 3”应仅调用一次 recognizeLatex");
        check(mulFx.calls.contains("latex:3"),
                "端到端 convertLine “求 2 × 3”应将全部 3 笔公式一次性送入 recognizeLatex");
        checkEq(mulOut.removed, 5,
                "端到端 convertLine “求 2 × 3”应完整替换全部 5 笔");

        // (d) 孤立箭头“步骤一 → 步骤二”：仅转换中文，绝不触发 HME，箭头原墨迹保留
        Stroke arrowStroke = line("arr", 380, 110, 440, 190, 0xFF112233);
        List<Stroke> flowStrokes = Arrays.asList(
                line("fl0", 100, 100, 150, 200, 0xFF112233), // 步
                line("fl1", 170, 100, 220, 200, 0xFF112233), // 骤
                line("fl2", 240, 100, 290, 200, 0xFF112233), // 一
                arrowStroke,                                 // →
                line("fl3", 480, 100, 530, 200, 0xFF112233), // 步
                line("fl4", 550, 100, 600, 200, 0xFF112233), // 骤
                line("fl5", 620, 100, 670, 200, 0xFF112233)); // 二
        Fixture flowFx = new Fixture(flowStrokes, 0, 0);
        flowFx.recText = "步骤一 \u2192 步骤二";
        flowFx.recStart = new int[]{0, 1, 2, -1, 3, -1, 4, 5, 6};
        flowFx.recEnd = new int[]{0, 1, 2, -1, 3, -1, 4, 5, 6};
        flowFx.mixedEnabled = true;
        flowFx.formulaEnabled = true;
        flowFx.latex = "\\rightarrow";
        Converter.Outcome flowOut = flowFx.run();
        check(flowOut.converted && !flowOut.failed,
                "端到端 convertLine “步骤一 → 步骤二”应正常转换中文");
        checkEq(countLatexCalls(flowFx.calls), 0,
                "端到端 convertLine “步骤一 → 步骤二”不应触发 recognizeLatex");
        checkEq(flowOut.removed, 6,
                "端到端 convertLine “步骤一 → 步骤二”应仅替换 6 笔中文");
        check(flowFx.page.objects.contains(arrowStroke)
                && !flowFx.page.ops.contains("remove:arr"),
                "端到端 convertLine “步骤一 → 步骤二”应保留孤立箭头原墨迹");
    }

    private static void testGuardedPageObjectListReadsPreventReentry() {
        // Simulates Xposed's afterHookedMethod on SpenWPage.getObjectList(),
        // where every reflective getObjectList() call re-enters onPageObjects
        // on the same thread unless modifying==true short-circuits it.
        final class ReentryPage {
            final String id;
            final int handle;
            final boolean valid;
            final List<Stroke> objects;
            final RuntimeException readError;

            ReentryPage(String id, int handle, boolean valid, List<Stroke> objects,
                    RuntimeException readError) {
                this.id = id;
                this.handle = handle;
                this.valid = valid;
                this.objects = objects;
                this.readError = readError;
            }
        }
        final class ModuleHarness {
            final PageTracker tracker = new PageTracker();
            final ArrayList<String> undoStack = new ArrayList<String>();
            boolean modifying = false;
            int reentryAttempts = 0;
            int reentryHandled = 0;

            List<PageTracker.ObjectKey> keysOf(List<Stroke> strokes) {
                ArrayList<PageTracker.ObjectKey> keys =
                        new ArrayList<PageTracker.ObjectKey>(strokes.size());
                for (Stroke s : strokes) {
                    keys.add(new PageTracker.ObjectKey("uuid-" + s.id, 0));
                }
                return keys;
            }

            void onPageObjects(ReentryPage p) {
                reentryAttempts++;
                if (modifying) return;
                reentryHandled++;
                PageTracker.Decision decision = tracker.onObservation(
                        new PageTracker.Observation(p, p.id, p.handle, keysOf(p.objects)), true);
                if (decision.accepted && decision.clearUndo && !undoStack.isEmpty()) {
                    undoStack.clear();
                }
            }

            List<Stroke> rawGetObjectList(ReentryPage p) {
                if (p.readError != null) throw p.readError;
                onPageObjects(p);
                return p.objects;
            }

            List<?> readPageObjectListGuarded(ReentryPage p) {
                if (p == null) return null;
                boolean previous = modifying;
                modifying = true;
                try {
                    return rawGetObjectList(p);
                } finally {
                    modifying = previous;
                }
            }
        }

        Stroke a1 = line("a1", 0, 0, 10, 10, 0xFF000000);
        Stroke a2 = line("a2", 20, 0, 30, 10, 0xFF000000);
        Stroke x1 = line("x1", 100, 0, 110, 10, 0xFF000000);
        Stroke y1 = line("y1", 200, 0, 210, 10, 0xFF000000);
        Stroke s1 = line("s1", 300, 0, 310, 10, 0xFF000000);
        Stroke s2 = line("s2", 320, 0, 330, 10, 0xFF000000);

        final ReentryPage activePage = new ReentryPage(
                "page-active", 101, true, Arrays.asList(a1, a2), null);
        final ReentryPage anonPageX = new ReentryPage(
                null, 0, true, Arrays.asList(x1), null);
        final ReentryPage anonPageY = new ReentryPage(
                null, 0, true, Arrays.asList(y1), null);
        final ReentryPage staleInactivePage = new ReentryPage(
                "page-stale", 202, false, Arrays.asList(s1, s2), null);
        final ReentryPage throwingPage = new ReentryPage(
                "page-broken", 303, false, Arrays.asList(s1),
                new IllegalStateException("closed-page"));

        SelectionPages.Identity anonymousIds = new SelectionPages.Identity() {
            @Override public PageTracker.ObjectKey keyOf(Object page) {
                ReentryPage p = (ReentryPage) page;
                return new PageTracker.ObjectKey(p.id, p.handle);
            }
        };
        SelectionPages.ObjectKeyOf strokeKeys = new SelectionPages.ObjectKeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey("uuid-" + ((Stroke) o).id, 0);
            }
        };
        SelectionBinding.KeyOf bindingKeys = new SelectionBinding.KeyOf() {
            @Override public PageTracker.ObjectKey keyOf(Object o) {
                return new PageTracker.ObjectKey("uuid-" + ((Stroke) o).id, 0);
            }
        };

        // 1. Content-fallback normalization fails (cross-page): guarded reads must
        //    not pollute PageTracker active page, baseline, or undoStack.
        final ModuleHarness guarded = new ModuleHarness();
        guarded.onPageObjects(activePage);
        guarded.undoStack.add("undo-entry-active");
        long initialGroupId = guarded.tracker.currentGroupId();
        int initialBaseline = guarded.tracker.currentBaseline();
        int initialLastSeen = guarded.tracker.currentLastSeen();
        check(guarded.tracker.matchesActivePage(activePage, "page-active", 101),
                "guarded reentry setup: activePage tracked");
        checkEq(initialBaseline, 2, "guarded reentry setup: initial baseline");

        SelectionPages.PageObjects guardedPageObjects = new SelectionPages.PageObjects() {
            @Override public List<?> objectsOf(Object page) {
                return guarded.readPageObjectListGuarded((ReentryPage) page);
            }
        };
        List<Object> crossPages = Arrays.<Object>asList(anonPageX, anonPageY);
        List<Stroke> crossSelected = Arrays.asList(x1, y1);
        SelectionPages.Result crossNorm = SelectionPages.normalize(
                crossPages, crossSelected.size(), anonymousIds, crossSelected,
                guardedPageObjects, strokeKeys);
        checkEq(crossNorm.error, "cross-page",
                "guarded reentry cross-page: normalize rejects cross-page selection");
        checkEq(crossNorm.distinctCount, 2,
                "guarded reentry cross-page: distinctCount remains 2");
        check(!guarded.modifying,
                "guarded reentry cross-page: modifying restored to false");
        check(guarded.reentryAttempts >= 3 && guarded.reentryHandled == 1,
                "guarded reentry cross-page: re-entrant snapshots suppressed by modifying");
        check(guarded.tracker.matchesActivePage(activePage, "page-active", 101),
                "guarded reentry cross-page: activePage preserved");
        checkEq(guarded.tracker.currentGroupId(), initialGroupId,
                "guarded reentry cross-page: groupId unchanged");
        checkEq(guarded.tracker.currentBaseline(), initialBaseline,
                "guarded reentry cross-page: baseline unchanged");
        checkEq(guarded.tracker.currentLastSeen(), initialLastSeen,
                "guarded reentry cross-page: lastSeen unchanged");
        checkEq(guarded.undoStack.size(), 1,
                "guarded reentry cross-page: undoStack preserved");

        // Negative control: without the modifying guard, the exact same cross-page
        // normalization re-enters onPageObjects, hijacks PageTracker, and clears undo.
        final ModuleHarness unguarded = new ModuleHarness();
        unguarded.onPageObjects(activePage);
        unguarded.undoStack.add("undo-entry-active");
        SelectionPages.PageObjects unguardedPageObjects = new SelectionPages.PageObjects() {
            @Override public List<?> objectsOf(Object page) {
                return unguarded.rawGetObjectList((ReentryPage) page);
            }
        };
        SelectionPages.normalize(crossPages, crossSelected.size(), anonymousIds,
                crossSelected, unguardedPageObjects, strokeKeys);
        check(!unguarded.tracker.matchesActivePage(activePage, "page-active", 101)
                        && unguarded.undoStack.isEmpty(),
                "unguarded control: unprotected getObjectList re-entry corrupts page & undo");

        // 2. Inactive stale/invalid page rejection: live object list read via
        //    guarded helper must not adopt staleInactivePage as active before
        //    trackedActive / SelectionPolicy.check runs.
        List<Object> stalePages = Arrays.<Object>asList(staleInactivePage, staleInactivePage);
        List<Stroke> staleSelected = Arrays.asList(s1, s2);
        SelectionPages.Result staleNorm = SelectionPages.normalize(
                stalePages, staleSelected.size(), anonymousIds, staleSelected,
                guardedPageObjects, strokeKeys);
        checkEq(staleNorm.distinctCount, 1,
                "guarded reentry inactive: single stale page normalized");
        ReentryPage pageObj = (ReentryPage) staleNorm.distinctPages.get(0);
        List<?> live = guarded.readPageObjectListGuarded(pageObj);
        SelectionBinding.Result binding = SelectionBinding.resolve(
                staleSelected, live, bindingKeys);
        boolean trackedActive = guarded.tracker.matchesActivePage(
                pageObj, pageObj.id, pageObj.handle);
        boolean liveSameSpreadPage = pageObj.valid && binding.allLive
                && binding.liveObjects.size() == staleSelected.size();
        boolean sameActive = trackedActive || liveSameSpreadPage;
        String rejected = SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, SelectionMode.TYPE_RECTANGLE,
                staleNorm.distinctCount, staleSelected.size(), staleSelected.size(),
                sameActive, binding.allLive, binding.distinctResolved, false));
        check(!trackedActive,
                "guarded reentry inactive: trackedActive stays false");
        check(!sameActive,
                "guarded reentry inactive: sameActive stays false for stale page");
        checkEq(rejected, "page-not-active",
                "guarded reentry inactive: SelectionPolicy rejects with page-not-active");
        check(!guarded.modifying,
                "guarded reentry inactive: modifying restored to false");
        check(guarded.tracker.matchesActivePage(activePage, "page-active", 101),
                "guarded reentry inactive: activePage preserved");
        checkEq(guarded.tracker.currentGroupId(), initialGroupId,
                "guarded reentry inactive: groupId unchanged");
        checkEq(guarded.tracker.currentBaseline(), initialBaseline,
                "guarded reentry inactive: baseline unchanged");
        checkEq(guarded.tracker.currentLastSeen(), initialLastSeen,
                "guarded reentry inactive: lastSeen unchanged");
        checkEq(guarded.undoStack.size(), 1,
                "guarded reentry inactive: undoStack preserved");

        // 3. Exception path: finally unconditionally restores modifying (from both
        //    false and nested true) and SelectionPolicy reports page-object-list-failed.
        boolean threw = false;
        try {
            guarded.readPageObjectListGuarded(throwingPage);
        } catch (RuntimeException expected) {
            threw = true;
        }
        check(threw && !guarded.modifying,
                "guarded reentry exception: modifying restored to false after throw");
        String failReason = SelectionPolicy.check(new SelectionPolicy.Observation(
                SelectionMode.RECT, SelectionMode.TYPE_RECTANGLE,
                1, 1, 1, false, false, 0, true));
        checkEq(failReason, "page-object-list-failed",
                "guarded reentry exception: SelectionPolicy reports page-object-list-failed");

        guarded.modifying = true;
        boolean nestedThrew = false;
        try {
            guarded.readPageObjectListGuarded(throwingPage);
        } catch (RuntimeException expected) {
            nestedThrew = true;
        }
        check(nestedThrew && guarded.modifying,
                "guarded reentry nested exception: modifying restored to previous true");
        guarded.modifying = false;
        checkEq(guarded.undoStack.size(), 1,
                "guarded reentry exception: undoStack still preserved");
    }

    private interface FakeNoteEventListener {
        void onObjectAdded(Object page, Object objects, int historyType);
        void onObjectRemoved(Object page, Object objects, int historyType);
        boolean onBoolEvent();
        byte onByteEvent();
        short onShortEvent();
        char onCharEvent();
        int onIntEvent();
        long onLongEvent();
        float onFloatEvent();
        double onDoubleEvent();
        String onRefEvent();
    }

    private interface FakePrimitiveEventListener {
        boolean onObjectAdded(Object arg);
        byte onObjectRemoved(Object arg);
    }

    private interface FakePrimitiveAllEventsListener {
        boolean onObjectAdded(boolean marker);
        byte onObjectAdded(byte marker);
        short onObjectAdded(short marker);
        char onObjectAdded(char marker);
        int onObjectAdded(int marker);
        long onObjectAdded(long marker);
        float onObjectAdded(float marker);
        double onObjectAdded(double marker);
        String onObjectAdded(String marker);
    }

    private static void testNoteListenerProxyHandler() {
        final List<String> events = new ArrayList<String>();
        final List<Throwable> errors = new ArrayList<Throwable>();
        final boolean[] throwOnEvent = new boolean[]{false};
        final boolean[] throwOnError = new boolean[]{false};

        NoteListenerProxyHandler.Callbacks callbacks = new NoteListenerProxyHandler.Callbacks() {
            @Override public void onObjectAdded(Object[] args) {
                events.add("added:" + (args == null ? -1 : args.length));
                if (throwOnEvent[0]) {
                    throw new RuntimeException("模拟回调异常");
                }
            }

            @Override public void onObjectRemoved(Object[] args) {
                events.add("removed:" + (args == null ? -1 : args.length));
                if (throwOnEvent[0]) {
                    throw new AssertionError("模拟移除回调错误");
                }
            }

            @Override public void onError(Throwable t) {
                errors.add(t);
                if (throwOnError[0]) {
                    throw new IllegalStateException("模拟错误日志回调异常");
                }
            }
        };

        NoteListenerProxyHandler handlerA = new NoteListenerProxyHandler(callbacks);
        NoteListenerProxyHandler handlerB = new NoteListenerProxyHandler(callbacks);
        FakeNoteEventListener proxyA = (FakeNoteEventListener) Proxy.newProxyInstance(
                FakeNoteEventListener.class.getClassLoader(),
                new Class<?>[]{FakeNoteEventListener.class},
                handlerA);
        FakeNoteEventListener proxyB = (FakeNoteEventListener) Proxy.newProxyInstance(
                FakeNoteEventListener.class.getClassLoader(),
                new Class<?>[]{FakeNoteEventListener.class},
                handlerB);

        // 1. Object 基础方法语义与防递归校验
        check(proxyA.equals(proxyA), "笔记监听代理：equals 自反性应为 true");
        check(!proxyA.equals(proxyB), "笔记监听代理：不同代理实例 equals 应为 false");
        check(!proxyA.equals(null), "笔记监听代理：equals(null) 应为 false");
        check(!proxyA.equals("other"), "笔记监听代理：equals 非代理对象应为 false");
        int expectedHashA = System.identityHashCode(proxyA);
        checkEq(proxyA.hashCode(), expectedHashA, "笔记监听代理：hashCode 应返回 identityHashCode");
        checkEq(proxyA.hashCode(), expectedHashA, "笔记监听代理：hashCode 应保持稳定");
        String strA = proxyA.toString();
        check(strA != null && strA.contains(Integer.toHexString(expectedHashA)),
                "笔记监听代理：toString 应返回包含身份哈希的非空字符串");

        // 2. Object.equals 异常参数边界（args 为 null、空数组、多参数）与 method == null
        try {
            Method equalsMethod = Object.class.getMethod("equals", Object.class);
            checkEq(handlerA.invoke(proxyA, equalsMethod, null), Boolean.FALSE,
                    "笔记监听代理：equals 参数为 null 时应安全返回 false");
            checkEq(handlerA.invoke(proxyA, equalsMethod, new Object[0]), Boolean.FALSE,
                    "笔记监听代理：equals 参数长度为 0 时应安全返回 false");
            checkEq(handlerA.invoke(proxyA, equalsMethod, new Object[]{proxyA, proxyB}), Boolean.FALSE,
                    "笔记监听代理：equals 参数长度异常时应安全返回 false");
            checkEq(handlerA.invoke(proxyA, null, null), null,
                    "笔记监听代理：method 为 null 时应安全返回 null");
        } catch (NoSuchMethodException e) {
            check(false, "笔记监听代理：反射获取 Object.equals 失败: " + e);
        }

        // 3. 集合操作：ArrayList / HashSet / CopyOnWriteArraySet 不应抛出 NPE
        ArrayList<FakeNoteEventListener> arrayList = new ArrayList<FakeNoteEventListener>();
        arrayList.add(proxyA);
        check(arrayList.contains(proxyA), "笔记监听代理：ArrayList.contains 应命中自身");
        check(!arrayList.contains(proxyB), "笔记监听代理：ArrayList.contains 不应误命中其他实例");
        check(arrayList.remove(proxyA), "笔记监听代理：ArrayList.remove 应成功移除");

        HashSet<FakeNoteEventListener> hashSet = new HashSet<FakeNoteEventListener>();
        check(hashSet.add(proxyA), "笔记监听代理：HashSet.add 首次应返回 true");
        check(!hashSet.add(proxyA), "笔记监听代理：HashSet.add 重复添加应返回 false");
        check(hashSet.contains(proxyA), "笔记监听代理：HashSet.contains 应命中");
        check(hashSet.add(proxyB), "笔记监听代理：HashSet.add 不同实例应返回 true");
        checkEq(hashSet.size(), 2, "笔记监听代理：HashSet 应保留两个不同代理实例");
        check(hashSet.remove(proxyA), "笔记监听代理：HashSet.remove 应成功移除");

        CopyOnWriteArraySet<FakeNoteEventListener> cowSet =
                new CopyOnWriteArraySet<FakeNoteEventListener>();
        check(cowSet.add(proxyA), "笔记监听代理：CopyOnWriteArraySet.add 首次应返回 true");
        check(!cowSet.add(proxyA), "笔记监听代理：CopyOnWriteArraySet.add 重复添加应返回 false");
        check(cowSet.contains(proxyA), "笔记监听代理：CopyOnWriteArraySet.contains 应命中");
        check(cowSet.remove(proxyA), "笔记监听代理：CopyOnWriteArraySet.remove 应成功移除");

        // 4. 事件分发与非事件方法正常路径
        proxyA.onObjectAdded("page1", "objs1", 0);
        proxyA.onObjectRemoved("page1", "objs1", 1);
        checkEq(events.size(), 2, "笔记监听代理：应正确分发添加与移除事件");
        checkEq(events.get(0), "added:3", "笔记监听代理：onObjectAdded 参数个数应匹配");
        checkEq(events.get(1), "removed:3", "笔记监听代理：onObjectRemoved 参数个数应匹配");
        checkEq(errors.size(), 0, "笔记监听代理：正常路径不应触发错误回调");

        // 5. 全部 8 种基本类型 + 引用类型 + void 默认返回值（正常路径）
        checkEq(proxyA.onBoolEvent(), Boolean.FALSE, "笔记监听代理：boolean 正常路径默认返回 false");
        checkEq(proxyA.onByteEvent(), Byte.valueOf((byte) 0), "笔记监听代理：byte 正常路径默认返回 0");
        checkEq(proxyA.onShortEvent(), Short.valueOf((short) 0), "笔记监听代理：short 正常路径默认返回 0");
        checkEq(proxyA.onCharEvent(), Character.valueOf('\0'), "笔记监听代理：char 正常路径默认返回 \\0");
        checkEq(proxyA.onIntEvent(), Integer.valueOf(0), "笔记监听代理：int 正常路径默认返回 0");
        checkEq(proxyA.onLongEvent(), Long.valueOf(0L), "笔记监听代理：long 正常路径默认返回 0L");
        checkEq(proxyA.onFloatEvent(), Float.valueOf(0f), "笔记监听代理：float 正常路径默认返回 0f");
        checkEq(proxyA.onDoubleEvent(), Double.valueOf(0d), "笔记监听代理：double 正常路径默认返回 0d");
        checkEq(proxyA.onRefEvent(), null, "笔记监听代理：引用类型正常路径默认返回 null");
        checkEq(NoteListenerProxyHandler.defaultReturnValue(void.class), null,
                "笔记监听代理：void 默认值应为 null");
        checkEq(NoteListenerProxyHandler.defaultReturnValue(null), null,
                "笔记监听代理：null 类型默认值应为 null");
        checkEq(events.size(), 2, "笔记监听代理：未知接口方法不应误触发事件回调");

        // 6. 异常路径：全部 8 种基本类型与引用类型均安全返回默认值，不抛 NPE 或透传异常
        FakePrimitiveAllEventsListener allPrimProxy = (FakePrimitiveAllEventsListener) Proxy.newProxyInstance(
                FakePrimitiveAllEventsListener.class.getClassLoader(),
                new Class<?>[]{FakePrimitiveAllEventsListener.class},
                handlerA);
        throwOnEvent[0] = true;
        checkEq(allPrimProxy.onObjectAdded(true), Boolean.FALSE, "笔记监听代理：异常路径 boolean 应返回 false");
        checkEq(allPrimProxy.onObjectAdded((byte) 1), Byte.valueOf((byte) 0), "笔记监听代理：异常路径 byte 应返回 0");
        checkEq(allPrimProxy.onObjectAdded((short) 1), Short.valueOf((short) 0), "笔记监听代理：异常路径 short 应返回 0");
        checkEq(allPrimProxy.onObjectAdded('a'), Character.valueOf('\0'), "笔记监听代理：异常路径 char 应返回 \\0");
        checkEq(allPrimProxy.onObjectAdded(1), Integer.valueOf(0), "笔记监听代理：异常路径 int 应返回 0");
        checkEq(allPrimProxy.onObjectAdded(1L), Long.valueOf(0L), "笔记监听代理：异常路径 long 应返回 0L");
        checkEq(allPrimProxy.onObjectAdded(1f), Float.valueOf(0f), "笔记监听代理：异常路径 float 应返回 0f");
        checkEq(allPrimProxy.onObjectAdded(1d), Double.valueOf(0d), "笔记监听代理：异常路径 double 应返回 0d");
        checkEq(allPrimProxy.onObjectAdded("x"), null, "笔记监听代理：异常路径引用类型应返回 null");
        checkEq(errors.size(), 9, "笔记监听代理：异常路径每次失败均应通知错误回调");

        // 7. 错误日志回调自身抛出异常时，内层兜底截断并继续返回基本类型默认值
        FakePrimitiveEventListener primProxy = (FakePrimitiveEventListener) Proxy.newProxyInstance(
                FakePrimitiveEventListener.class.getClassLoader(),
                new Class<?>[]{FakePrimitiveEventListener.class},
                handlerA);
        throwOnError[0] = true;
        checkEq(primProxy.onObjectAdded("boom"), Boolean.FALSE,
                "笔记监听代理：onError 自身抛异常时 boolean 仍应安全返回 false");
        checkEq(primProxy.onObjectRemoved("boom"), Byte.valueOf((byte) 0),
                "笔记监听代理：onError 自身抛异常时 byte 仍应安全返回 0");
        checkEq(errors.size(), 11, "笔记监听代理：onError 抛异常前应已被调用");

        // 8. callbacks 为 null 时安全降级为空操作
        FakeNoteEventListener nullCbProxy = (FakeNoteEventListener) Proxy.newProxyInstance(
                FakeNoteEventListener.class.getClassLoader(),
                new Class<?>[]{FakeNoteEventListener.class},
                new NoteListenerProxyHandler(null));
        check(nullCbProxy.equals(nullCbProxy), "笔记监听代理：空回调代理 equals 仍正常工作");
        nullCbProxy.onObjectAdded("p", "o", 0);
        nullCbProxy.onObjectRemoved("p", "o", 0);
        checkEq(nullCbProxy.onIntEvent(), Integer.valueOf(0), "笔记监听代理：空回调代理基本类型返回默认值");
    }

    private static void testSelectionAutoCoexistenceAndToolPolicy() {
        // 1. auto=true + selectionEnabled=true coexist cleanly without suppressing
        // pen-up auto conversion, unless a selection settlement is actively in flight.
        ConversionSettings s = new ConversionSettings();
        s.enabled = true;
        s.auto = true;
        s.selection = true;
        checkEq(s.selectionModeKey(), SelectionMode.ON,
                "fix1: selection=true sets selectionModeKey=on");
        check(s.runtimeAutoEnabled(),
                "fix1: runtimeAutoEnabled stays true alongside selection=true");
        check(s.shouldRunAutoConversion(false),
                "fix1: auto=true + selectionEnabled=true allows normal pen-up auto-conversion");
        check(!s.shouldRunAutoConversion(true),
                "fix1: active selection settlement pauses auto-conversion");

        // Master off or auto off still suppresses auto conversion.
        s.auto = false;
        check(!s.shouldRunAutoConversion(false),
                "fix1: auto=false disables auto-conversion");
        s.auto = true;
        s.enabled = false;
        check(!s.shouldRunAutoConversion(false),
                "fix1: master enabled=false disables auto-conversion");
        checkEq(s.selectionModeKey(), SelectionMode.OFF,
                "fix1: master enabled=false disables selectionModeKey");

        // 2. Native selection tool application policy: master/auto/formula/init
        // toggles must never hijack Notes' writing tool into native selection.
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("master", true, false, true),
                "fix1: master toggle never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("master", true, true, true),
                "fix1: master toggle with selection already on never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("panel-auto", true, true, true),
                "fix1: panel-auto toggle never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("panel-formula", true, true, true),
                "fix1: panel-formula toggle never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("panel-enabled", true, true, true),
                "fix1: panel-enabled toggle never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool("init", true, false, true),
                "fix1: init never pushes native selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool(null, true, false, true),
                "fix1: null reason never pushes native selection tool");

        // Only explicit preferred-tool change or selection false -> true while allowed applies.
        check(ConversionSettings.shouldApplyPreferredSelectionTool("panel-preferred", true, true, true),
                "fix1: panel-preferred applies preferred selection tool");
        check(ConversionSettings.shouldApplyPreferredSelectionTool("panel-preferred", false, false, false),
                "fix1: explicit panel-preferred applies preferred selection tool");
        check(ConversionSettings.shouldApplyPreferredSelectionTool(
                        "panel-" + ConversionSettings.KEY_SELECTION, true, false, true),
                "fix1: panel-selectionEnabled false->true while enabled applies selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool(
                        "panel-" + ConversionSettings.KEY_SELECTION, true, true, false),
                "fix1: panel-selectionEnabled true->false does not apply selection tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool(
                        "panel-" + ConversionSettings.KEY_SELECTION, true, true, true),
                "fix1: panel-selectionEnabled true->true (no transition) does not re-hijack tool");
        check(!ConversionSettings.shouldApplyPreferredSelectionTool(
                        "panel-" + ConversionSettings.KEY_SELECTION, false, false, true),
                "fix1: panel-selectionEnabled false->true while master off does not apply tool");
    }

    private static List<Stroke> makeCjkInteriorHorizontalChar(String p, char kind,
            float x, float y) {
        ArrayList<Stroke> out = new ArrayList<Stroke>();
        if (kind == '三') {
            out.add(line(p + "_h1", x + 8, y + 6, x + 52, y + 6, 0xFF111111));
            out.add(line(p + "_h2", x + 12, y + 32, x + 48, y + 32, 0xFF111111));
            out.add(line(p + "_h3", x + 2, y + 60, x + 58, y + 60, 0xFF111111));
        } else if (kind == '王') {
            out.add(line(p + "_h1", x + 8, y + 6, x + 52, y + 6, 0xFF111111));
            out.add(line(p + "_h2", x + 12, y + 32, x + 48, y + 32, 0xFF111111));
            out.add(line(p + "_v", x + 30, y + 6, x + 30, y + 60, 0xFF111111));
            out.add(line(p + "_h3", x + 2, y + 60, x + 58, y + 60, 0xFF111111));
        } else if (kind == '主') {
            out.add(line(p + "_d", x + 28, y, x + 33, y + 8, 0xFF111111));
            out.add(line(p + "_h1", x + 8, y + 16, x + 52, y + 16, 0xFF111111));
            out.add(line(p + "_h2", x + 12, y + 38, x + 48, y + 38, 0xFF111111));
            out.add(line(p + "_v", x + 30, y + 16, x + 30, y + 62, 0xFF111111));
            out.add(line(p + "_h3", x + 2, y + 62, x + 58, y + 62, 0xFF111111));
        } else if (kind == '是') {
            // 日 over 一 over 疋 (no piercing vertical through the middle horizontal bar)
            out.add(line(p + "_rl", x + 16, y + 2, x + 16, y + 24, 0xFF111111));
            out.add(line(p + "_rt", x + 16, y + 2, x + 44, y + 2, 0xFF111111));
            out.add(line(p + "_rr", x + 44, y + 2, x + 44, y + 24, 0xFF111111));
            out.add(line(p + "_rm", x + 18, y + 13, x + 42, y + 13, 0xFF111111));
            out.add(line(p + "_rb", x + 16, y + 24, x + 44, y + 24, 0xFF111111));
            out.add(line(p + "_mid", x + 2, y + 32, x + 58, y + 32, 0xFF111111));
            out.add(line(p + "_bv", x + 30, y + 38, x + 30, y + 60, 0xFF111111));
            out.add(line(p + "_bh", x + 30, y + 48, x + 48, y + 48, 0xFF111111));
            out.add(line(p + "_bl", x + 18, y + 42, x + 8, y + 64, 0xFF111111));
            out.add(line(p + "_br", x + 16, y + 52, x + 56, y + 64, 0xFF111111));
        } else {
            // 意: 立 + 日 + 心
            out.add(line(p + "_d", x + 28, y, x + 32, y + 6, 0xFF111111));
            out.add(line(p + "_lh1", x + 10, y + 10, x + 50, y + 10, 0xFF111111));
            out.add(line(p + "_lh2", x + 2, y + 20, x + 58, y + 20, 0xFF111111));
            out.add(line(p + "_rl", x + 14, y + 26, x + 14, y + 44, 0xFF111111));
            out.add(line(p + "_rr", x + 46, y + 26, x + 46, y + 44, 0xFF111111));
            out.add(line(p + "_rm", x + 16, y + 35, x + 44, y + 35, 0xFF111111));
            out.add(line(p + "_rb", x + 14, y + 44, x + 46, y + 44, 0xFF111111));
            out.add(line(p + "_xb", x + 12, y + 52, x + 48, y + 64, 0xFF111111));
            out.add(line(p + "_xd", x + 28, y + 50, x + 34, y + 56, 0xFF111111));
        }
        return out;
    }

    private static void testTwoRowChineseInteriorHorizontalsAndFractions() {
        // 1. Two-row >64-stroke Chinese selection containing 三/王/主/是/意 across
        // both rows must NOT trigger false fraction-bar bound marks or stall at math-keep.
        char[] row1Chars = new char[]{'三', '王', '主', '是', '意', '是'};
        char[] row2Chars = new char[]{'意', '是', '王', '三', '主', '意'};
        final ArrayList<Stroke> twoRowCjk = new ArrayList<Stroke>();
        final ArrayList<int[]> row1Ranges = new ArrayList<int[]>();
        final ArrayList<int[]> row2Ranges = new ArrayList<int[]>();
        for (int i = 0; i < row1Chars.length; i++) {
            int s = twoRowCjk.size();
            twoRowCjk.addAll(makeCjkInteriorHorizontalChar("r1_" + i, row1Chars[i],
                    100f + i * 90f, 100f));
            row1Ranges.add(new int[]{s, twoRowCjk.size() - 1});
        }
        int row2Offset = twoRowCjk.size();
        for (int i = 0; i < row2Chars.length; i++) {
            int s = twoRowCjk.size() - row2Offset;
            twoRowCjk.addAll(makeCjkInteriorHorizontalChar("r2_" + i, row2Chars[i],
                    100f + i * 90f, 210f));
            row2Ranges.add(new int[]{s, twoRowCjk.size() - row2Offset - 1});
        }
        check(twoRowCjk.size() > FormulaGate.MAX_STROKES,
                "fix2: 2-row Chinese fixture exceeds FormulaGate.MAX_STROKES (" + twoRowCjk.size() + ")");
        List<List<Geom.Point>> pts = pointsOf(twoRowCjk);
        checkEq(SelectionMath.spatialRows(pts), 2,
                "fix2: 2-row Chinese fixture has 2 spatial rows");
        boolean[] mask = SelectionMath.mathMask(pts);
        checkEq(SelectionMath.count(mask), 0,
                "fix2: interior horizontals (三/王/主/是/意) produce zero false mathMask marks");
        SelectionMath.Structure st = SelectionMath.analyze(pts);
        check(!st.strong && st.boundCount == 0,
                "fix2: 2-row Chinese selection has strong==false and boundCount==0");

        // Even with a synthetically flooded grow() mask (all true), overwhelmingly
        // CJK text without math operators still resolves as textDominantReading.
        boolean[] flooded = new boolean[twoRowCjk.size()];
        for (int i = 0; i < flooded.length; i++) flooded[i] = true;
        check(SelectionMath.textDominantReading("三王主是意是意是王三主意", pts, flooded),
                "fix2: grow() flooding cannot lock out textDominantReading on pure CJK");

        // Group planner returns null (never math-keep) and SelectionBatch converts both rows.
        Fixture grpFx = new Fixture(twoRowCjk);
        grpFx.recText = "三王主是意是意是王三主意";
        grpFx.formulaEnabled = true;
        grpFx.latex = "\\frac{1}{2}";
        check(grpFx.runSelectionGroup() == null,
                "fix2: convertSelectionGroup defers >64-stroke 2-row CJK to per-line text");

        final FakePage page = new FakePage(twoRowCjk.toArray(new Stroke[0]));
        final int[] lineIdx = new int[1];
        SelectionBatch.Planner<Stroke> planner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> all) {
                Fixture gf = new Fixture(all);
                gf.recText = "三王主是意是意是王三主意";
                gf.formulaEnabled = true;
                Converter.SelectionOutcome<Stroke> out = gf.runSelectionGroup();
                return out == null ? null
                        : SelectionBatch.Plan.success("", null, null, new ArrayList<Stroke>(all));
            }
            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                int r = lineIdx[0]++;
                Fixture lf = new Fixture(line);
                lf.recText = r == 0 ? "三王主是意是" : "意是王三主意";
                List<int[]> ranges = r == 0 ? row1Ranges : row2Ranges;
                lf.recStart = new int[ranges.size()];
                lf.recEnd = new int[ranges.size()];
                for (int i = 0; i < ranges.size(); i++) {
                    lf.recStart[i] = ranges.get(i)[0];
                    lf.recEnd[i] = ranges.get(i)[1];
                }
                lf.formulaEnabled = true;
                Converter.SelectionOutcome<Stroke> out = lf.runSelection(true, false);
                if (out == null || !out.outcome.converted) {
                    return SelectionBatch.Plan.failure("line-failed");
                }
                ArrayList<Stroke> removed = new ArrayList<Stroke>();
                for (Stroke s : line) if (!out.kept.contains(s)) removed.add(s);
                ArrayList<Stroke> added = new ArrayList<Stroke>();
                for (Stroke o : lf.page.objects) if (!line.contains(o)) added.add(o);
                return SelectionBatch.Plan.success(out.outcome.text, removed, added, out.kept);
            }
        };
        SelectionBatch.Result<Stroke> batch = SelectionBatch.convert(
                twoRowCjk, planner, strokeBoxOf(), page, new ObserverLog());
        check(batch.ok && batch.lines == 2,
                "fix2: SelectionBatch converts both rows of >64-stroke CJK selection");
        checkEq(batch.removed, twoRowCjk.size(),
                "fix2: every CJK stroke across both rows is replaced");
        checkEq(batch.kept, 0,
                "fix2: zero strokes stuck at math-keep");

        // 2. Real stacked fraction (a+b)/c still triggers mathMask & whole-group formula!
        List<Stroke> fracAbc = Arrays.asList(
                // numerator: a + b (y = 95..130, x = 115..245)
                line("a1", 115, 100, 145, 100, 0xFF111111),
                line("a2", 145, 100, 145, 130, 0xFF111111),
                line("a3", 115, 130, 145, 130, 0xFF111111),
                line("p1", 165, 115, 195, 115, 0xFF111111),
                line("p2", 180, 100, 180, 130, 0xFF111111),
                line("b1", 215, 95, 215, 130, 0xFF111111),
                line("b2", 215, 112, 245, 130, 0xFF111111),
                // wide fraction bar (y = 148, x = 100..260, width = 160)
                line("bar", 100, 148, 260, 148, 0xFF111111),
                // denominator: c (y = 165..195, x = 165..195)
                line("c1", 195, 165, 165, 165, 0xFF111111),
                line("c2", 165, 165, 165, 195, 0xFF111111),
                line("c3", 165, 195, 195, 195, 0xFF111111));
        List<List<Geom.Point>> fracAbcPts = pointsOf(fracAbc);
        boolean[] fracMask = SelectionMath.mathMask(fracAbcPts);
        check(SelectionMath.count(fracMask) >= 5 && fracMask[7],
                "fix2 regression: (a+b)/c fraction bar and terms detected in mathMask");
        SelectionMath.Structure fracSt = SelectionMath.analyze(fracAbcPts);
        check(fracSt.strong && fracSt.boundCount >= 5,
                "fix2 regression: (a+b)/c has strong==true and boundCount>=5");
        Fixture fracFx = new Fixture(fracAbc);
        fracFx.recText = "(a+b)/c";
        fracFx.recStart = new int[]{0, 0, 3, 5, 7, 7, 8};
        fracFx.recEnd = new int[]{2, 2, 4, 6, 7, 7, 10};
        fracFx.formulaEnabled = true;
        fracFx.latex = "\\frac{a+b}{c}";
        fracFx.formulaOverride = Arrays.asList(
                line("out_bar", 100, 148, 260, 148, 0xFF111111));
        Converter.SelectionOutcome<Stroke> fracOut = fracFx.runSelectionGroup();
        check(fracOut != null && "formula".equals(fracOut.mode) && fracOut.outcome.converted,
                "fix2 regression: (a+b)/c converts cleanly as whole-group formula");

        // 3. Multiline stacked math (two stacked fractions across two rows) stays math.
        ArrayList<Stroke> multiMath = new ArrayList<Stroke>(fracAbc);
        multiMath.add(line("f2_n1", 120, 260, 150, 260, 0xFF111111));
        multiMath.add(line("f2_n2", 135, 260, 135, 290, 0xFF111111));
        multiMath.add(line("f2_bar", 100, 305, 190, 305, 0xFF111111));
        multiMath.add(line("f2_d1", 120, 320, 150, 320, 0xFF111111));
        multiMath.add(line("f2_d2", 135, 320, 135, 350, 0xFF111111));
        SelectionMath.Structure multiMathSt = SelectionMath.analyze(pointsOf(multiMath));
        check(multiMathSt.strong && multiMathSt.boundCount >= 8,
                "fix2 regression: multiline stacked fractions keep strong math structure");
    }

    private static void testCursiveAndOcrPipelineImprovements() {
        // 1. MarkerFilter: preserve compact single-stroke cursive CJK while still
        // catching elongated horizontal and multi-char zig-zag scribble-outs.
        List<Geom.Point> cursiveChar = Arrays.asList(
                new Geom.Point(105, 102), new Geom.Point(155, 105),
                new Geom.Point(110, 122), new Geom.Point(158, 126),
                new Geom.Point(108, 142), new Geom.Point(160, 148),
                new Geom.Point(105, 162), new Geom.Point(162, 164));
        // Box is ~57x62 (compact CJK), reversals=5, length ~ 370 > 62 * 5.2 = 322!
        List<List<Geom.Point>> cursiveSolo = new ArrayList<List<Geom.Point>>();
        cursiveSolo.add(cursiveChar);
        check(!MarkerFilter.isAnnotation(cursiveChar, cursiveSolo),
                "fix3 marker: lone single-stroke cursive CJK preserved");
        List<List<Geom.Point>> cursiveLine = new ArrayList<List<Geom.Point>>();
        cursiveLine.add(cursiveChar);
        cursiveLine.add(line("nb1", 190, 100, 250, 100, 0xFF111111).pts);
        cursiveLine.add(line("nb2", 220, 100, 220, 164, 0xFF111111).pts);
        check(!MarkerFilter.isAnnotation(cursiveChar, cursiveLine),
                "fix3 marker: single-stroke cursive CJK inside line preserved");

        List<Geom.Point> wideScribble = Arrays.asList(
                new Geom.Point(100, 120), new Geom.Point(250, 124),
                new Geom.Point(100, 128), new Geom.Point(250, 132),
                new Geom.Point(100, 136), new Geom.Point(250, 140),
                new Geom.Point(100, 144), new Geom.Point(250, 148));
        List<List<Geom.Point>> scribbleLine = new ArrayList<List<Geom.Point>>();
        scribbleLine.add(wideScribble);
        scribbleLine.add(line("ref1", 110, 100, 165, 160, 0xFF111111).pts);
        check(MarkerFilter.isAnnotation(wideScribble, scribbleLine),
                "fix3 marker: elongated zig-zag horizontal scribble-out still caught");

        // 2. Multi-row selections skip single-line 48px OCR in OcrTextRefiner & Converter.
        List<Stroke> twoRowStrokes = Arrays.asList(
                line("mr1", 100, 100, 160, 100, 0xFF111111),
                line("mr2", 130, 100, 130, 160, 0xFF111111),
                line("mr3", 100, 280, 160, 280, 0xFF111111),
                line("mr4", 130, 280, 130, 340, 0xFF111111));
        FakeOcrClient multiRowClient = new FakeOcrClient();
        final ArrayList<String> multiRowReasons = new ArrayList<String>();
        OcrTextRefiner<Stroke> multiRowRefiner = new OcrTextRefiner<Stroke>(multiRowClient,
                new OcrTextRefiner.Listener() {
                    @Override public void onOcrResult(boolean applied, String reason,
                            int changed, long elapsedMs) {
                        multiRowReasons.add(reason);
                    }
                });
        Converter.Recognition mrHwr = hwr("工工", new int[]{0, 2}, new int[]{1, 3});
        Converter.Recognition mrOut = multiRowRefiner.refine(
                twoRowStrokes, pointsOf(twoRowStrokes), mrHwr);
        check(mrOut == mrHwr && multiRowClient.calls == 0,
                "fix3 ocr: OcrTextRefiner skips client call on multi-row input");
        check(multiRowReasons.contains("multi_row_skipped"),
                "fix3 ocr: multi-row skip reports multi_row_skipped");

        // 3. Scale-invariant canvas stroke radius in OcrLineRenderer (small vs normal vs huge).
        float smallR = OcrLineRenderer.normalizedCanvasRadius(4.8f, 100f, 95f);
        float normalR = OcrLineRenderer.normalizedCanvasRadius(0.95f, 100f, 95f);
        float hugeR = OcrLineRenderer.normalizedCanvasRadius(0.18f, 100f, 95f);
        check(smallR <= OcrLineRenderer.MAX_CANVAS_RADIUS + 0.01f
                        && smallR >= OcrLineRenderer.MIN_CANVAS_RADIUS * 0.9f,
                "fix3 renderer: small cursive scale radius clamped (" + smallR + ")");
        check(normalR >= OcrLineRenderer.MIN_CANVAS_RADIUS * 0.9f
                        && normalR <= OcrLineRenderer.MAX_CANVAS_RADIUS + 0.01f,
                "fix3 renderer: normal scale radius stays in optimal band (" + normalR + ")");
        check(hugeR >= OcrLineRenderer.MIN_CANVAS_RADIUS * 0.9f
                        && hugeR <= OcrLineRenderer.MAX_CANVAS_RADIUS + 0.01f,
                "fix3 renderer: large scale radius clamped to legible floor (" + hugeR + ")");

        // Render small 20px cursive vs normal 100px vs huge 450px square glyph strokes.
        List<List<Geom.Point>> smallPts = Arrays.asList(
                Arrays.asList(new Geom.Point(10, 10), new Geom.Point(30, 10)),
                Arrays.asList(new Geom.Point(20, 10), new Geom.Point(20, 30)),
                Arrays.asList(new Geom.Point(10, 30), new Geom.Point(30, 30)));
        List<List<Geom.Point>> hugePts = Arrays.asList(
                Arrays.asList(new Geom.Point(100, 100), new Geom.Point(550, 100)),
                Arrays.asList(new Geom.Point(325, 100), new Geom.Point(325, 550)),
                Arrays.asList(new Geom.Point(100, 550), new Geom.Point(550, 550)));
        LineImage smallImg = OcrLineRenderer.render(smallPts);
        LineImage hugeImg = OcrLineRenderer.render(hugePts);
        check(smallImg != null && hugeImg != null,
                "fix3 renderer: small and huge lines render cleanly");
        int smallInk = 0;
        for (byte b : smallImg.gray) if ((b & 0xff) < 200) smallInk++;
        int hugeInk = 0;
        for (byte b : hugeImg.gray) if ((b & 0xff) < 200) hugeInk++;
        float smallFill = smallInk / (float) smallImg.gray.length;
        float hugeFill = hugeInk / (float) hugeImg.gray.length;
        check(smallFill < 0.35f && smallFill > 0.05f,
                "fix3 renderer: small cursive ink stays crisp, not fused blob (fill=" + smallFill + ")");
        check(hugeFill > 0.04f && hugeFill < 0.35f,
                "fix3 renderer: huge ink stays clearly visible, not faded (fill=" + hugeFill + ")");

        // 4. Shared-stroke cursive spans: MappingCoverage, OcrTextAligner, TextRunGuard, Converter.
        // 3 strokes forming connected cursive "我们" with shared connecting stroke 1:
        // s0: [100..155]x[100..170], s1: [150..215]x[120..160], s2: [210..270]x[100..170]
        List<Stroke> cursivePair = Arrays.asList(
                new Stroke("cp0", Arrays.asList(
                        new Geom.Point(100, 100), new Geom.Point(155, 100),
                        new Geom.Point(130, 170)), 0xFF111111),
                new Stroke("cp1", Arrays.asList(
                        new Geom.Point(150, 160), new Geom.Point(185, 120),
                        new Geom.Point(215, 145)), 0xFF111111),
                new Stroke("cp2", Arrays.asList(
                        new Geom.Point(210, 100), new Geom.Point(270, 100),
                        new Geom.Point(240, 170)), 0xFF111111));
        int[] cpStart = new int[]{0, 1};
        int[] cpEnd = new int[]{1, 2};
        check(!MappingCoverage.fullCoverage("我们", cpStart, cpEnd, 3),
                "fix3 cursive: strict MappingCoverage.fullCoverage keeps non-overlap contract");
        check(MappingCoverage.fullCoverageWithCursiveSpans("我们", cpStart, cpEnd, 3),
                "fix3 cursive: fullCoverageWithCursiveSpans accepts contiguous shared stroke");
        List<MappingCoverage.CursiveSpan> spans = MappingCoverage.mergeCursiveSpans(
                "我们", cpStart, cpEnd, 3);
        check(spans != null && spans.size() == 1
                        && spans.get(0).charStart == 0 && spans.get(0).charEnd == 1
                        && spans.get(0).strokeStart == 0 && spans.get(0).strokeEnd == 2,
                "fix3 cursive: mergeCursiveSpans builds atomic [0..1]->[0..2] span");
        check(!MappingCoverage.fullCoverageWithCursiveSpans("我们", new int[]{0, 2}, new int[]{0, 2}, 3),
                "fix3 cursive: hole at stroke 1 still rejected by cursive coverage");

        List<List<Geom.Point>> cpPts = pointsOf(cursivePair);
        boolean[] guardCp = TextRunGuard.acceptable(cpPts, cpStart, cpEnd, 0, 1);
        check(guardCp.length == 2 && guardCp[0] && guardCp[1],
                "fix3 cursive: TextRunGuard accepts valid shared-stroke cursive pair");

        // Invalid single-glyph overlap split (gongStrokes 100x100 mapped as 2 overlapping chars)
        // must still be rejected by TextRunGuard and Converter!
        boolean[] guardBadSplit = TextRunGuard.acceptable(
                pointsOf(gongStrokes()), new int[]{0, 1}, new int[]{1, 2}, 0, 1);
        check(guardBadSplit.length == 2 && !guardBadSplit[0] && !guardBadSplit[1],
                "fix3 cursive: single-glyph overlap split still rejected by TextRunGuard");

        // OcrTextAligner aligns OCR across shared-stroke cursive span when N-best corroborates,
        // and protects valid HWR CJK against standalone raw OCR without N-best.
        LineImage cpImg = OcrLineRenderer.render(cpPts);
        check(cpImg != null, "fix3 cursive: cursive pair renders");
        float cx0 = cpImg.projectX(142.5f);
        float cx1 = cpImg.projectX(227.5f);
        OcrResult cpOcr = ocrFromCenters("我们", 0.94f, new float[]{cx0, cx1}, 0.94f);
        Converter.Recognition cpHwrStandalone = hwr("我门", cpStart, cpEnd);
        OcrTextAligner.Result cpNoNbest = OcrTextAligner.align(
                cpHwrStandalone, cpPts, OcrResponse.ok(cpOcr), cpImg);
        check(!cpNoNbest.applied && "no_nbest_corroboration".equals(cpNoNbest.reason)
                        && "我门".equals(cpNoNbest.recognition.text),
                "fix3 cursive: standalone raw OCR without N-best keeps valid CJK");

        Converter.Recognition cpHwr = hwr("我门", cpStart, cpEnd);
        cpHwr.candidates = new String[]{"我门", "我们"};
        OcrTextAligner.Result cpAligned = OcrTextAligner.align(
                cpHwr, cpPts, OcrResponse.ok(cpOcr), cpImg);
        check(cpAligned.applied && "aligned".equals(cpAligned.reason),
                "fix3 cursive: OcrTextAligner aligns shared-stroke cursive span with N-best");
        checkEq(cpAligned.recognition.text, "我们",
                "fix3 cursive: shared-stroke span refined from 我门 -> 我们");
        check(cpAligned.recognition.ocrCorroborated,
                "fix3 cursive: aligned recognition marked ocrCorroborated");

        // Converter converts the shared-stroke cursive pair cleanly (auto & selection paths).
        Fixture cpAuto = new Fixture(cursivePair);
        cpAuto.recText = "我们";
        cpAuto.recStart = cpStart;
        cpAuto.recEnd = cpEnd;
        Converter.Outcome cpAutoOut = cpAuto.run();
        check(cpAutoOut.converted && cpAutoOut.removed == 3,
                "fix3 cursive: Converter.convertLine converts shared-stroke cursive pair");

        Fixture cpSel = new Fixture(cursivePair);
        cpSel.recText = "我们";
        cpSel.recStart = cpStart;
        cpSel.recEnd = cpEnd;
        Converter.SelectionOutcome<Stroke> cpSelOut = cpSel.runSelection(false, true);
        check(cpSelOut.outcome.converted && cpSelOut.outcome.removed == 3
                        && cpSelOut.kept.isEmpty(),
                "fix3 cursive: Converter.convertSelectionLine converts shared-stroke cursive pair");

        // 5. N-best HWR (cands[1..4]) + OCR consensus rescue (both per-char and spatialFallback).
        List<List<Geom.Point>> pts3 = threeCharPoints();
        LineImage img3 = OcrLineRenderer.render(pts3);
        check(img3 != null, "fix3 nbest: threeCharPoints renders");
        float[] c3 = new float[3];
        for (int i = 0; i < 3; i++) c3[i] = img3.projectX(Geom.bbox(pts3.get(i)).centerX());
        // Moderate OCR confidence/margin on char 2: 0.52 / 0.22 (below standalone 0.60 / 0.35).
        OcrResult modOcr = new OcrResult("我们好", 0.80f,
                new float[]{0.95f, 0.95f, 0.52f},
                new float[]{0.85f, 0.85f, 0.22f},
                new float[]{c3[0] - 0.02f, c3[1] - 0.02f, c3[2] - 0.02f},
                new float[]{c3[0] + 0.02f, c3[1] + 0.02f, c3[2] + 0.02f});
        Converter.Recognition hwrNoCand = hwr("我们清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        OcrTextAligner.Result noCandRes = OcrTextAligner.align(
                hwrNoCand, pts3, OcrResponse.ok(modOcr), img3);
        check(!noCandRes.applied && "no_nbest_corroboration".equals(noCandRes.reason),
                "fix3 nbest: without N-best consensus, standalone OCR override is rejected");

        Converter.Recognition hwrWithCand = hwr("我们清", new int[]{0, 1, 2}, new int[]{0, 1, 2});
        hwrWithCand.candidates = new String[]{"我们清", "我们好", "我们请"};
        OcrTextAligner.Result withCandRes = OcrTextAligner.align(
                hwrWithCand, pts3, OcrResponse.ok(modOcr), img3);
        check(withCandRes.applied && "我们好".equals(withCandRes.recognition.text),
                "fix3 nbest: cands[1] + OCR consensus rescues moderate-confidence cursive char");

        // Whole-line spatialFallback consensus rescue when cands[0] has wrong count/non-CJK
        // but cands[1] matches OCR at moderate 0.72 line / 0.70 char / 0.38 margin confidence.
        OcrResult modFbOcr = new OcrResult("我们好", 0.72f,
                new float[]{0.70f, 0.72f, 0.74f},
                new float[]{0.38f, 0.40f, 0.42f},
                new float[]{c3[0] - 0.02f, c3[1] - 0.02f, c3[2] - 0.02f},
                new float[]{c3[0] + 0.02f, c3[1] + 0.02f, c3[2] + 0.02f});
        Converter.Recognition badHwrNoCand = hwr("wM", new int[]{0, 1}, new int[]{0, 2});
        OcrTextAligner.Result fbNoCand = OcrTextAligner.align(
                badHwrNoCand, pts3, OcrResponse.ok(modFbOcr), img3);
        check(!fbNoCand.applied && "low_line_confidence".equals(fbNoCand.fallbackCategory),
                "fix3 nbest fallback: without consensus, 0.72 line conf rejected");

        Converter.Recognition badHwrWithCand = hwr("wM", new int[]{0, 1}, new int[]{0, 2});
        badHwrWithCand.candidates = new String[]{"wM", "我们好"};
        OcrTextAligner.Result fbWithCand = OcrTextAligner.align(
                badHwrWithCand, pts3, OcrResponse.ok(modFbOcr), img3);
        check(fbWithCand.applied && fbWithCand.fallbackAccepted
                        && "我们好".equals(fbWithCand.recognition.text),
                "fix3 nbest fallback: cands[1] + OCR consensus rescues spatialFallback");

        // Single continuous stroke cursive pair mapped by spatialFallback.
        Stroke oneStrokePair = new Stroke("one_cur", Arrays.asList(
                new Geom.Point(100, 105), new Geom.Point(160, 110),
                new Geom.Point(130, 165), new Geom.Point(210, 115),
                new Geom.Point(270, 110), new Geom.Point(250, 168)), 0xFF111111);
        List<List<Geom.Point>> oneStrokePts = pointsOf(Arrays.asList(oneStrokePair));
        LineImage oneImg = OcrLineRenderer.render(oneStrokePts);
        check(oneImg != null, "fix3 cursive 1-stroke: renders");
        float ox0 = oneImg.projectX(142.5f);
        float ox1 = oneImg.projectX(227.5f);
        OcrResult oneOcr = ocrFromCenters("我们", 0.92f, new float[]{ox0, ox1}, 0.92f);
        Converter.Recognition oneHwr = hwr("x", new int[]{0}, new int[]{0});
        OcrTextAligner.Result oneFb = OcrTextAligner.align(
                oneHwr, oneStrokePts, OcrResponse.ok(oneOcr), oneImg);
        check(oneFb.applied && oneFb.fallbackAccepted
                        && "我们".equals(oneFb.recognition.text)
                        && oneFb.recognition.start[0] == 0 && oneFb.recognition.end[0] == 0
                        && oneFb.recognition.start[1] == 0 && oneFb.recognition.end[1] == 0,
                "fix3 cursive 1-stroke: spatialFallback maps wide continuous cursive stroke");

        // 6. OCR-corroborated wider cursive overlap (38%: between 0.30 and 0.45).
        List<List<Geom.Point>> ov38 = new ArrayList<List<Geom.Point>>();
        ov38.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        ov38.add(Arrays.asList(new Geom.Point(37, 100), new Geom.Point(97, 160))); // 23/60 = 38.3%
        int[] idx2 = new int[]{0, 1};
        boolean[] strictOv = TextRunGuard.acceptable(ov38, idx2, idx2, 0, 1);
        check(!strictOv[0] && !strictOv[1],
                "fix3 overlap: strict 0.30 guard still rejects 38.3% overlap");
        boolean[] cursiveOv = TextRunGuard.acceptable(ov38, idx2, idx2, 0, 1,
                TextRunGuard.CURSIVE_MAX_OVERLAP_RATIO);
        check(cursiveOv[0] && cursiveOv[1],
                "fix3 overlap: OCR-corroborated 0.45 guard accepts 38.3% cursive overlap");

        List<List<Geom.Point>> ov55 = new ArrayList<List<Geom.Point>>();
        ov55.add(Arrays.asList(new Geom.Point(0, 100), new Geom.Point(60, 160)));
        ov55.add(Arrays.asList(new Geom.Point(27, 100), new Geom.Point(87, 160))); // 33/60 = 55%
        boolean[] heavyOv = TextRunGuard.acceptable(ov55, idx2, idx2, 0, 1,
                TextRunGuard.CURSIVE_MAX_OVERLAP_RATIO);
        check(!heavyOv[0] && !heavyOv[1],
                "fix3 overlap: heavy 55% overlap still rejected even with cursive tolerance");
    }

    private static List<Stroke> makeCjkFiveStrokeChar(String prefix, float x, float y) {
        // 5-stroke CJK character with interior horizontal & vertical strokes
        // (triggers stackedPairs inside CJK, reproducing real Chinese text).
        return Arrays.asList(
                line(prefix + "_0", x, y, x + 56, y, 0xFF111111),
                line(prefix + "_1", x, y + 20, x + 56, y + 20, 0xFF111111),
                line(prefix + "_2", x, y + 40, x + 56, y + 40, 0xFF111111),
                line(prefix + "_3", x, y + 60, x + 56, y + 60, 0xFF111111),
                line(prefix + "_4", x + 28, y, x + 28, y + 60, 0xFF111111));
    }

    private static List<Stroke> makeStackedFraction(String prefix, float x, float y) {
        // 11-stroke stacked fraction (a+b)/c: numerator, wide bar, denominator.
        return Arrays.asList(
                line(prefix + "_a1", x + 15, y, x + 45, y, 0xFF111111),
                line(prefix + "_a2", x + 45, y, x + 45, y + 25, 0xFF111111),
                line(prefix + "_a3", x + 15, y + 25, x + 45, y + 25, 0xFF111111),
                line(prefix + "_p1", x + 65, y + 12, x + 95, y + 12, 0xFF111111),
                line(prefix + "_p2", x + 80, y, x + 80, y + 25, 0xFF111111),
                line(prefix + "_b1", x + 115, y, x + 115, y + 25, 0xFF111111),
                line(prefix + "_b2", x + 115, y + 12, x + 145, y + 25, 0xFF111111),
                line(prefix + "_bar", x, y + 35, x + 160, y + 35, 0xFF111111),
                line(prefix + "_c1", x + 95, y + 45, x + 65, y + 45, 0xFF111111),
                line(prefix + "_c2", x + 65, y + 45, x + 65, y + 70, 0xFF111111),
                line(prefix + "_c3", x + 65, y + 70, x + 95, y + 70, 0xFF111111));
    }

    private static void testMultiRowMixedBoxSelectionFallback() {
        // 1. Reproduce real-device 6-row mixed box-selection failure:
        //    >370 strokes, 70 CJK chars across 6 rows + ~18 bound math strokes.
        ArrayList<Stroke> all = new ArrayList<Stroke>();
        final ArrayList<int[]> rowRanges = new ArrayList<int[]>();
        final ArrayList<String> rowExpectedRec = new ArrayList<String>();
        final ArrayList<int[]> rowStarts = new ArrayList<int[]>();
        final ArrayList<int[]> rowEnds = new ArrayList<int[]>();

        // Row 0: 14 pure CJK chars (70 strokes), y=100..160
        int r0Start = all.size();
        StringBuilder r0Text = new StringBuilder();
        int[] r0s = new int[14];
        int[] r0e = new int[14];
        for (int c = 0; c < 14; c++) {
            int localS = all.size() - r0Start;
            all.addAll(makeCjkFiveStrokeChar("r0c" + c, 80f + c * 90f, 100f));
            r0s[c] = localS;
            r0e[c] = all.size() - r0Start - 1;
            r0Text.append('工');
        }
        rowRanges.add(new int[]{r0Start, all.size() - 1});
        rowExpectedRec.add(r0Text.toString());
        rowStarts.add(r0s);
        rowEnds.add(r0e);

        // Row 1: 6 CJK chars + stacked fraction (a+b)/c (11 strokes) + 6 CJK chars (71 strokes), y=260..355
        int r1Start = all.size();
        StringBuilder r1Text = new StringBuilder();
        ArrayList<Integer> r1sList = new ArrayList<Integer>();
        ArrayList<Integer> r1eList = new ArrayList<Integer>();
        for (int c = 0; c < 6; c++) {
            int localS = all.size() - r1Start;
            all.addAll(makeCjkFiveStrokeChar("r1l" + c, 80f + c * 90f, 270f));
            r1sList.add(localS);
            r1eList.add(all.size() - r1Start - 1);
            r1Text.append('工');
        }
        int r1FracStart = all.size() - r1Start;
        all.addAll(makeStackedFraction("r1f", 680f, 260f));
        int r1FracEnd = all.size() - r1Start - 1;
        // Map inline fraction as monotonic formula segment "a+b/c" for MixedFormulaPlanner.
        r1Text.append("a+b/c");
        r1sList.add(r1FracStart); r1eList.add(r1FracStart + 2);
        r1sList.add(r1FracStart + 3); r1eList.add(r1FracStart + 4);
        r1sList.add(r1FracStart + 5); r1eList.add(r1FracStart + 6);
        r1sList.add(r1FracStart + 7); r1eList.add(r1FracStart + 7);
        r1sList.add(r1FracStart + 8); r1eList.add(r1FracEnd);
        for (int c = 0; c < 6; c++) {
            int localS = all.size() - r1Start;
            all.addAll(makeCjkFiveStrokeChar("r1r" + c, 910f + c * 90f, 270f));
            r1sList.add(localS);
            r1eList.add(all.size() - r1Start - 1);
            r1Text.append('工');
        }
        rowRanges.add(new int[]{r1Start, all.size() - 1});
        rowExpectedRec.add(r1Text.toString());
        int[] r1s = new int[r1sList.size()];
        int[] r1e = new int[r1eList.size()];
        for (int i = 0; i < r1s.length; i++) { r1s[i] = r1sList.get(i); r1e[i] = r1eList.get(i); }
        rowStarts.add(r1s);
        rowEnds.add(r1e);

        // Row 2: 14 pure CJK chars (70 strokes), y=450..510
        int r2Start = all.size();
        StringBuilder r2Text = new StringBuilder();
        int[] r2s = new int[14];
        int[] r2e = new int[14];
        for (int c = 0; c < 14; c++) {
            int localS = all.size() - r2Start;
            all.addAll(makeCjkFiveStrokeChar("r2c" + c, 80f + c * 90f, 450f));
            r2s[c] = localS;
            r2e[c] = all.size() - r2Start - 1;
            r2Text.append('工');
        }
        rowRanges.add(new int[]{r2Start, all.size() - 1});
        rowExpectedRec.add(r2Text.toString());
        rowStarts.add(r2s);
        rowEnds.add(r2e);

        // Row 3: pure formula row (11-stroke stacked fraction, <=64 strokes), y=600..695
        int r3Start = all.size();
        all.addAll(makeStackedFraction("r3f", 200f, 600f));
        rowRanges.add(new int[]{r3Start, all.size() - 1});
        rowExpectedRec.add("a+b/c");
        rowStarts.add(new int[]{0, 3, 5, 7, 8});
        rowEnds.add(new int[]{2, 4, 6, 7, 10});

        // Row 4: 14 pure CJK chars (70 strokes), y=790..850
        int r4Start = all.size();
        StringBuilder r4Text = new StringBuilder();
        int[] r4s = new int[14];
        int[] r4e = new int[14];
        for (int c = 0; c < 14; c++) {
            int localS = all.size() - r4Start;
            all.addAll(makeCjkFiveStrokeChar("r4c" + c, 80f + c * 90f, 790f));
            r4s[c] = localS;
            r4e[c] = all.size() - r4Start - 1;
            r4Text.append('工');
        }
        rowRanges.add(new int[]{r4Start, all.size() - 1});
        rowExpectedRec.add(r4Text.toString());
        rowStarts.add(r4s);
        rowEnds.add(r4e);

        // Row 5: 8 CJK chars + inline "x=1" (5 strokes) + 8 CJK chars (85 strokes), y=950..1010
        int r5Start = all.size();
        StringBuilder r5Text = new StringBuilder();
        ArrayList<Integer> r5sList = new ArrayList<Integer>();
        ArrayList<Integer> r5eList = new ArrayList<Integer>();
        for (int c = 0; c < 8; c++) {
            int localS = all.size() - r5Start;
            all.addAll(makeCjkFiveStrokeChar("r5l" + c, 80f + c * 90f, 950f));
            r5sList.add(localS);
            r5eList.add(all.size() - r5Start - 1);
            r5Text.append('工');
        }
        int eqBase = all.size() - r5Start;
        all.add(line("r5_x1", 840, 955, 870, 1005, 0xFF111111));
        all.add(line("r5_x2", 870, 955, 840, 1005, 0xFF111111));
        all.add(line("r5_eq1", 890, 972, 920, 972, 0xFF111111));
        all.add(line("r5_eq2", 890, 988, 920, 988, 0xFF111111));
        all.add(line("r5_one", 940, 955, 940, 1005, 0xFF111111));
        r5Text.append("x=1");
        r5sList.add(eqBase); r5eList.add(eqBase + 1);
        r5sList.add(eqBase + 2); r5eList.add(eqBase + 3);
        r5sList.add(eqBase + 4); r5eList.add(eqBase + 4);
        for (int c = 0; c < 8; c++) {
            int localS = all.size() - r5Start;
            all.addAll(makeCjkFiveStrokeChar("r5r" + c, 990f + c * 90f, 950f));
            r5sList.add(localS);
            r5eList.add(all.size() - r5Start - 1);
            r5Text.append('工');
        }
        rowRanges.add(new int[]{r5Start, all.size() - 1});
        rowExpectedRec.add(r5Text.toString());
        int[] r5s = new int[r5sList.size()];
        int[] r5e = new int[r5eList.size()];
        for (int i = 0; i < r5s.length; i++) { r5s[i] = r5sList.get(i); r5e[i] = r5eList.get(i); }
        rowStarts.add(r5s);
        rowEnds.add(r5e);

        // Verify geometry: 377 strokes (>300), 6 spatial rows, ~22 bound math strokes.
        check(all.size() > 350 && all.size() <= SelectionMath.MAX_STROKES,
                "multirow-mixed: 6-row fixture has 350+ strokes (" + all.size() + ")");
        List<List<Geom.Point>> allPts = pointsOf(all);
        checkEq(SelectionMath.spatialRows(allPts), 6,
                "multirow-mixed: 6-row fixture splits into 6 spatial rows");
        SelectionMath.Structure st = SelectionMath.analyze(allPts);
        check(st.strong && st.boundCount >= 14,
                "multirow-mixed: math anchors on formula rows are detected (bound=" + st.boundCount + ")");
        check(st.protectedCount < all.size() / 4,
                "multirow-mixed: grow() does not flood across CJK rows (protected="
                        + st.protectedCount + "/" + all.size() + ")");
        // Pure CJK rows (rows 0, 2, 4) must have zero strokes swallowed into protect[].
        for (int pureRow : new int[]{0, 2, 4}) {
            int[] rr = rowRanges.get(pureRow);
            int leaked = 0;
            for (int k = rr[0]; k <= rr[1]; k++) {
                if (st.protect[k]) leaked++;
            }
            checkEq(leaked, 0, "multirow-mixed: pure CJK row " + pureRow + " has zero leaked protect strokes");
        }

        // Build whole-selection reading with 70 CJK chars + 38 non-CJK math tokens
        // (70/108 = 64.8% < 70% so textDominantReading is FALSE, reproducing the exact
        // real-device path that previously stalled at math-keep).
        StringBuilder wholeText = new StringBuilder();
        ArrayList<Integer> wholeS = new ArrayList<Integer>();
        ArrayList<Integer> wholeE = new ArrayList<Integer>();
        for (int r = 0; r < 6; r++) {
            int offset = rowRanges.get(r)[0];
            String rt = rowExpectedRec.get(r);
            int[] rs = rowStarts.get(r);
            int[] re = rowEnds.get(r);
            for (int i = 0; i < rt.length(); i++) {
                wholeText.append(rt.charAt(i));
                wholeS.add(offset + rs[i]);
                wholeE.add(offset + re[i]);
            }
        }
        // Pad non-CJK math tokens (mapped to Row 3 formula strokes) to mirror
        // the real-device 71/109 CJK ratio (textDominant=false).
        for (int p = 0; p < 25; p++) {
            wholeText.append(p % 2 == 0 ? 'x' : '+');
            wholeS.add(r3Start);
            wholeE.add(r3Start);
        }
        int[] ws = new int[wholeS.size()];
        int[] we = new int[wholeE.size()];
        for (int i = 0; i < ws.length; i++) { ws[i] = wholeS.get(i); we[i] = wholeE.get(i); }
        int[] cjkSplit = SelectionMath.cjkEvidenceSplit(allPts, st.protect, wholeText.toString(), ws, we);
        check(cjkSplit[0] >= 65,
                "multirow-mixed: cjkEvidenceSplit counts CJK rows as outside (" + cjkSplit[0] + ")");
        check(cjkSplit[1] <= 5,
                "multirow-mixed: cjkEvidenceSplit does not swallow CJK rows as inside (" + cjkSplit[1] + ")");
        check(!SelectionMath.textDominantReading(wholeText.toString(), allPts, st.protect),
                "multirow-mixed: fixture exercises textDominant=false mixed path");

        // convertSelectionGroup must return null (fall back to per-row), NEVER math-keep!
        Fixture groupMixedFx = new Fixture(all);
        groupMixedFx.recText = wholeText.toString();
        groupMixedFx.recStart = ws;
        groupMixedFx.recEnd = we;
        groupMixedFx.formulaEnabled = true;
        groupMixedFx.latex = "\\frac{a+b}{c}";
        Converter.SelectionOutcome<Stroke> groupMixedOut = groupMixedFx.runSelectionGroup();
        check(groupMixedOut == null,
                "multirow-mixed: 6-row mixed selection falls back instead of math-keep");

        // Even when whole-group HWR produces zero CJK (>64 strokes over whole-group bounds),
        // convertSelectionGroup must still fall back to per-row conversion.
        Fixture groupOverBoundsFx = new Fixture(all);
        groupOverBoundsFx.recText = "x+y=z";
        groupOverBoundsFx.recStart = new int[]{0, 1, 2, 3, 4};
        groupOverBoundsFx.recEnd = new int[]{0, 1, 2, 3, 4};
        groupOverBoundsFx.formulaEnabled = true;
        groupOverBoundsFx.latex = "\\frac{a+b}{c}";
        Converter.SelectionOutcome<Stroke> groupOverOut = groupOverBoundsFx.runSelectionGroup();
        check(groupOverOut == null,
                "multirow-mixed: >64-stroke multi-row over-bounds selection falls back to per-row");

        // End-to-end SelectionBatch.convert across all 6 rows:
        // pure CJK rows -> FangSong text; formula row -> LaTeX; inline mixed rows -> CJK + LaTeX!
        final FakePage batchPage = new FakePage(all.toArray(new Stroke[0]));
        final int[] lineModeText = new int[1];
        final int[] lineModeFormula = new int[1];
        final int[] lineModeMixed = new int[1];
        final int[] rowCounter = new int[1];
        SelectionBatch.Planner<Stroke> batchPlanner = new SelectionBatch.Planner<Stroke>() {
            @Override public SelectionBatch.Plan<Stroke> planGroup(List<Stroke> selected) {
                Fixture gf = new Fixture(selected);
                gf.recText = wholeText.toString();
                gf.recStart = ws;
                gf.recEnd = we;
                gf.formulaEnabled = true;
                gf.latex = "\\frac{a+b}{c}";
                Converter.SelectionOutcome<Stroke> out = gf.runSelectionGroup();
                if (out == null) return null;
                return SelectionBatch.Plan.success("", null, null, new ArrayList<Stroke>(selected));
            }

            @Override public SelectionBatch.Plan<Stroke> planLine(List<Stroke> line) {
                int r = rowCounter[0]++;
                Fixture lf = new Fixture(line);
                lf.recText = rowExpectedRec.get(r);
                lf.recStart = rowStarts.get(r);
                lf.recEnd = rowEnds.get(r);
                lf.formulaEnabled = true;
                lf.latex = (r == 5) ? "x=1" : "\\frac{a+b}{c}";
                lf.formulaOverride = Arrays.asList(
                        line("f_out_" + r + "_a", 200, 100, 260, 100, 0xFF111111),
                        line("f_out_" + r + "_b", 200, 140, 260, 140, 0xFF111111));
                Converter.SelectionOutcome<Stroke> out = lf.runSelection(true, false);
                if (out == null || !out.outcome.converted) {
                    return SelectionBatch.Plan.failure("row-" + r + "-failed:"
                            + (out == null ? "null" : out.mode + ":" + out.outcome.error));
                }
                if ("text".equals(out.mode)) lineModeText[0]++;
                else if ("formula".equals(out.mode)) lineModeFormula[0]++;
                else if ("mixed".equals(out.mode)) lineModeMixed[0]++;
                ArrayList<Stroke> removed = new ArrayList<Stroke>();
                for (Stroke s : line) if (!out.kept.contains(s)) removed.add(s);
                ArrayList<Stroke> added = new ArrayList<Stroke>();
                for (Stroke o : lf.page.objects) if (!line.contains(o)) added.add(o);
                return SelectionBatch.Plan.success(out.outcome.text, removed, added, out.kept);
            }
        };
        SelectionBatch.Result<Stroke> batchRes = SelectionBatch.convert(
                all, batchPlanner, strokeBoxOf(), batchPage, new ObserverLog());
        check(batchRes.ok, "multirow-mixed: 6-row SelectionBatch.convert succeeds (err=" + batchRes.error + ")");
        checkEq(batchRes.lines, 6, "multirow-mixed: all 6 rows processed independently");
        checkEq(lineModeText[0], 3, "multirow-mixed: 3 pure CJK rows convert as text");
        checkEq(lineModeFormula[0], 1, "multirow-mixed: 1 pure formula row converts as formula");
        checkEq(lineModeMixed[0], 2, "multirow-mixed: 2 inline mixed rows convert CJK + formula via MixedFormulaPlanner");
        checkEq(batchRes.removed, all.size(),
                "multirow-mixed: every stroke across all 6 rows replaced (no math-keep stall)");
        check(batchRes.added > 0 && batchRes.kept == 0,
                "multirow-mixed: replacement strokes added with zero stalled ink");

        // 2. Two-row <=64-stroke selection with one independent text row + one formula row:
        //    falls back to per-row so text row converts to FangSong and formula row converts to LaTeX.
        ArrayList<Stroke> twoRowTextPlusFrac = new ArrayList<Stroke>();
        for (int c = 0; c < 4; c++) {
            twoRowTextPlusFrac.addAll(makeCjkFiveStrokeChar("t2c" + c, 80f + c * 90f, 100f));
        }
        twoRowTextPlusFrac.addAll(makeStackedFraction("t2f", 120f, 260f));
        check(twoRowTextPlusFrac.size() <= SelectionMath.MAX_WHOLE_STROKES,
                "multirow-mixed: 2-row text+fraction stays within 64-stroke cap");
        int[] twoStats = SelectionMath.visualRowStats(pointsOf(twoRowTextPlusFrac));
        checkEq(twoStats[0], 2, "multirow-mixed: 2-row text+fraction has 2 visual rows");
        checkEq(twoStats[1], 1, "multirow-mixed: 2-row text+fraction has 1 unbound text row");
        Fixture twoMixedFx = new Fixture(twoRowTextPlusFrac);
        twoMixedFx.recText = "工工工工a+b/c";
        twoMixedFx.recStart = new int[]{0, 5, 10, 15, 20, 23, 25, 27, 28};
        twoMixedFx.recEnd = new int[]{4, 9, 14, 19, 22, 24, 26, 27, 30};
        twoMixedFx.formulaEnabled = true;
        twoMixedFx.latex = "\\frac{a+b}{c}";
        check(twoMixedFx.runSelectionGroup() == null,
                "multirow-mixed: 2-row independent text + fraction defers to per-row conversion");

        // 3. Inline mixed row when HME rejects the formula span: CJK still converts,
        //    formula strokes are safely kept as ink (never corrupted).
        ArrayList<Stroke> rowMixedFail = new ArrayList<Stroke>();
        rowMixedFail.addAll(makeCjkFiveStrokeChar("mf0", 80f, 100f));
        rowMixedFail.addAll(makeCjkFiveStrokeChar("mf1", 170f, 100f));
        rowMixedFail.add(line("mfx1", 280, 105, 310, 155, 0xFF111111));
        rowMixedFail.add(line("mfx2", 310, 105, 280, 155, 0xFF111111));
        rowMixedFail.add(line("mfe1", 330, 122, 360, 122, 0xFF111111));
        rowMixedFail.add(line("mfe2", 330, 138, 360, 138, 0xFF111111));
        rowMixedFail.add(line("mf1n", 380, 105, 380, 155, 0xFF111111));
        Fixture mfFx = new Fixture(rowMixedFail);
        mfFx.recText = "工工x=1";
        mfFx.recStart = new int[]{0, 5, 10, 12, 14};
        mfFx.recEnd = new int[]{4, 9, 11, 13, 14};
        mfFx.formulaEnabled = true;
        mfFx.latex = ""; // HME returns empty/untrusted
        Converter.SelectionOutcome<Stroke> mfOut = mfFx.runSelection(true, false);
        check(mfOut.outcome.converted,
                "multirow-mixed: inline mixed row converts CJK even when HME rejects formula");
        checkEq(mfOut.outcome.removed, 10,
                "multirow-mixed: only CJK strokes removed when inline formula rejected");
        checkEq(mfOut.kept.size(), 5,
                "multirow-mixed: rejected inline formula strokes kept untouched");

        // 4. Regression: cohesive <=64-stroke stacked fraction (a+b)/c and multiline
        //    aligned equation STILL convert whole-group as before.
        List<Stroke> cohesiveFrac = makeStackedFraction("cf", 100f, 100f);
        Fixture cfFx = new Fixture(cohesiveFrac);
        cfFx.recText = "a+b/c";
        cfFx.recStart = new int[]{0, 3, 5, 7, 8};
        cfFx.recEnd = new int[]{2, 4, 6, 7, 10};
        cfFx.formulaEnabled = true;
        cfFx.latex = "\\frac{a+b}{c}";
        cfFx.formulaOverride = Arrays.asList(line("cf_out", 100, 148, 260, 148, 0xFF111111));
        Converter.SelectionOutcome<Stroke> cfOut = cfFx.runSelectionGroup();
        check(cfOut != null && "formula".equals(cfOut.mode) && cfOut.outcome.converted,
                "multirow-mixed regression: cohesive <=64-stroke fraction converts whole-group");

        ArrayList<Stroke> alignedEq = new ArrayList<Stroke>(makeStackedFraction("ae1", 100f, 100f));
        alignedEq.addAll(makeStackedFraction("ae2", 100f, 260f));
        check(alignedEq.size() <= SelectionMath.MAX_WHOLE_STROKES,
                "multirow-mixed regression: 2-row aligned equation stays within 64-stroke cap");
        Fixture aeFx = new Fixture(alignedEq);
        aeFx.recText = "a+b/c=d+e/f";
        aeFx.recStart = new int[]{0, 3, 5, 7, 8, 11, 11, 14, 16, 18, 19};
        aeFx.recEnd = new int[]{2, 4, 6, 7, 10, 11, 13, 15, 17, 18, 21};
        aeFx.formulaEnabled = true;
        aeFx.latex = "\\frac{a+b}{c}=\\frac{d+e}{f}";
        aeFx.formulaOverride = Arrays.asList(line("ae_out", 100, 200, 260, 200, 0xFF111111));
        Converter.SelectionOutcome<Stroke> aeOut = aeFx.runSelectionGroup();
        check(aeOut != null && "formula".equals(aeOut.mode) && aeOut.outcome.converted,
                "multirow-mixed regression: cohesive <=64-stroke 2-row aligned equation converts whole-group");
        checkEq(aeOut.outcome.removed, alignedEq.size(),
                "multirow-mixed regression: 2-row aligned equation replaced atomically");

        // 5. Regression: single-row unconvertible complex 2D math safely keeps ink (math-keep).
        Fixture singleComplex = new Fixture(limitStrokes());
        singleComplex.recText = "lim x";
        singleComplex.recStart = new int[]{0, 4};
        singleComplex.recEnd = new int[]{3, 5};
        singleComplex.formulaEnabled = true;
        singleComplex.latex = "";
        Converter.SelectionOutcome<Stroke> scOut = singleComplex.runSelectionGroup();
        check(scOut != null && "math-keep".equals(scOut.mode),
                "multirow-mixed regression: single-row unconvertible 2D math stays math-keep");
        check(singleComplex.page.ops.isEmpty(),
                "multirow-mixed regression: single-row unconvertible 2D math leaves page untouched");
    }

    private static ChineseLexicon loadRealTestLexicon() throws Exception {
        File f = new File("assets/lm/jieba_cjk_dict.tsv");
        check(f.isFile(), "lm asset: assets/lm/jieba_cjk_dict.tsv exists");
        InputStream in = new java.io.FileInputStream(f);
        try {
            return ChineseLexicon.load(in);
        } finally {
            in.close();
        }
    }

    private static void testChineseLexiconRealAssets() {
        try {
            ChineseLexicon lex = loadRealTestLexicon();
            checkEq(lex.size(), OcrProtocol.LM_LEXICON_ENTRIES,
                    "lm lexicon: exact 348811 CJK entries loaded");
            checkEq(lex.freq("周围"), 5681,
                    "lm lexicon: 周围 freq == 5681");
            checkEq(lex.freq("周国"), 0,
                    "lm lexicon: 周国 absent from dictionary (freq == 0)");
            check(lex.segmentScore("艾周围") > lex.segmentScore("艾周国"),
                    "lm lexicon: DP score(艾周围) > score(艾周国)");
            check(lex.segmentScore("识别效果怎么样") > lex.segmentScore("识另效果怎么详"),
                    "lm lexicon: DP prefers real CJK words (识别/怎么样)");
            check(lex.segmentScore("特征值计算") > lex.segmentScore("特证值计算"),
                    "lm lexicon: DP prefers 特征值 over 特证值");
            List<String> segs = lex.segmentWords("今天艾周围的识别效果怎么样");
            check(segs.contains("周围") && segs.contains("识别") && segs.contains("怎么样"),
                    "lm lexicon: segmentWords extracts real words from sentence");
        } catch (Exception e) {
            check(false, "lm lexicon threw unexpected exception: " + e);
        }
    }

    private static void testBertWordPieceTokenizerRealAssets() {
        try {
            File f = new File("assets/lm/vocab.txt");
            check(f.isFile(), "lm vocab: assets/lm/vocab.txt exists");
            InputStream in = new java.io.FileInputStream(f);
            BertWordPieceTokenizer tok;
            try {
                tok = BertWordPieceTokenizer.load(in);
            } finally {
                in.close();
            }
            checkEq(tok.vocabSize(), OcrProtocol.LM_VOCAB_ENTRIES,
                    "lm vocab: exact 21128 WordPiece tokens preserving U+2028");
            checkEq(tok.tokenAt(BertWordPieceTokenizer.PAD_ID), "[PAD]", "lm vocab: [PAD]=0");
            checkEq(tok.tokenAt(BertWordPieceTokenizer.UNK_ID), "[UNK]", "lm vocab: [UNK]=100");
            checkEq(tok.tokenAt(BertWordPieceTokenizer.CLS_ID), "[CLS]", "lm vocab: [CLS]=101");
            checkEq(tok.tokenAt(BertWordPieceTokenizer.SEP_ID), "[SEP]", "lm vocab: [SEP]=102");
            checkEq(tok.tokenAt(BertWordPieceTokenizer.MASK_ID), "[MASK]", "lm vocab: [MASK]=103");
            check(tok.charTokenId('周') > 103 && tok.charTokenId('围') > 103,
                    "lm vocab: maps CJK chars to valid token IDs");
            long[] ids = tok.encodeVisibleSpan("艾周围", 0, 3);
            checkEq(ids.length, 5, "lm vocab: [CLS] + 3 chars + [SEP]");
            checkEq(ids[0], (long) BertWordPieceTokenizer.CLS_ID, "lm vocab: starts with [CLS]");
            checkEq(ids[4], (long) BertWordPieceTokenizer.SEP_ID, "lm vocab: ends with [SEP]");
        } catch (Exception e) {
            check(false, "lm vocab threw unexpected exception: " + e);
        }
    }

    private static void testOcrCtcDecoderTopKParity() {
        List<String> dict = Arrays.asList("周", "围", "国", "文", "\uD83D\uDE00");
        int T = 4;
        int C = dict.size() + 2; // blank + 5 dict + space = 7
        float[] logits = new float[T * C];
        // Frame 0: blank peak
        logits[0 * C + 0] = 0.90f;
        // Frame 1: 周 top-1 (0.78), 文 top-2 (0.14), 国 top-3 (0.05); emoji filtered out!
        logits[1 * C + 1] = 0.78f;
        logits[1 * C + 4] = 0.14f;
        logits[1 * C + 3] = 0.05f;
        logits[1 * C + 5] = 0.25f; // multi-char surrogate emoji must be skipped from top-K!
        // Frame 2: 国 peak (0.60), 围 runner-up (0.31)
        logits[2 * C + 3] = 0.60f;
        logits[2 * C + 2] = 0.31f;
        logits[2 * C + 1] = 0.04f;
        // Frame 3: blank
        logits[3 * C + 0] = 0.95f;

        OcrResult arr = OcrCtcDecoder.decode(logits, T, C, dict);
        OcrResult wrapped = OcrCtcDecoder.decode(FloatBuffer.wrap(logits), T, C, dict);
        FloatBuffer directBuf = ByteBuffer.allocateDirect(logits.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        directBuf.put(logits).flip();
        OcrResult direct = OcrCtcDecoder.decode(directBuf, T, C, dict);

        checkEq(arr.text, "周国", "ctc topK: decoded text");
        check(arr.hasTopK() && wrapped.hasTopK() && direct.hasTopK(),
                "ctc topK: all 3 decoder overloads expose top-K");
        checkEq(arr.topKChar(0, 0), '周', "ctc topK: slot 0 rank 0 = 周");
        checkEq(arr.topKChar(0, 1), '文', "ctc topK: slot 0 rank 1 = 文 (emoji excluded)");
        checkEq(arr.topKChar(0, 2), '国', "ctc topK: slot 0 rank 2 = 国");
        checkEq(arr.topKChar(1, 0), '国', "ctc topK: slot 1 rank 0 = 国");
        checkEq(arr.topKChar(1, 1), '围', "ctc topK: slot 1 rank 1 = 围");
        checkOcrResultEq(wrapped, arr, "ctc topK: float[] vs wrapped FloatBuffer parity");
        checkOcrResultEq(direct, arr, "ctc topK: float[] vs direct FloatBuffer parity");
        check(Arrays.equals(arr.topKChars, direct.topKChars),
                "ctc topK: direct FloatBuffer exact topKChars match");
        check(Arrays.equals(arr.topKProbs, direct.topKProbs),
                "ctc topK: direct FloatBuffer exact topKProbs match");
    }

    private static void testOcrIpcCodecAndBuffer() {
        try {
            SentenceCandidateRescorer.CandidateSlot[] slots =
                    new SentenceCandidateRescorer.CandidateSlot[]{
                        new SentenceCandidateRescorer.CandidateSlot(
                                new char[]{'艾'}, new int[]{0}, new float[]{0.95f}, true),
                        new SentenceCandidateRescorer.CandidateSlot(
                                new char[]{'周'}, new int[]{0}, new float[]{0.90f}, true),
                        new SentenceCandidateRescorer.CandidateSlot(
                                new char[]{'国', '围'}, new int[]{0, 1}, new float[]{0.55f, 0.35f}, true)
                    };
            List<String> terms = Arrays.asList("艾周围", "识别");
            OcrIpcCodec.RescoreRequest req = new OcrIpcCodec.RescoreRequest(
                    "艾周国", slots, terms, 4);
            byte[] encoded = OcrIpcCodec.encodeRescoreRequest(req);
            OcrIpcCodec.RescoreRequest decoded = OcrIpcCodec.decodeRescoreRequest(encoded);
            checkEq(decoded.baseVisible, "艾周国", "ipc codec: request baseVisible round-trip");
            checkEq(decoded.slots.length, 3, "ipc codec: request slots length");
            checkEq(decoded.slots[2].chars[1], '围', "ipc codec: request candidate char");
            checkEq(decoded.pageTerms, terms, "ipc codec: pageTerms round-trip");

            SentenceCandidateRescorer.RescoreOutput outObj =
                    new SentenceCandidateRescorer.RescoreOutput(
                            "艾周围", true, true, true, 3.25f, 1, 1,
                            "lm_lexicon_rescore", Arrays.asList("艾周围"));
            byte[] outBytes = OcrIpcCodec.encodeRescoreResponse(outObj);
            SentenceCandidateRescorer.RescoreOutput decodedOut =
                    OcrIpcCodec.decodeRescoreResponse(outBytes);
            checkEq(decodedOut.text, "艾周围", "ipc codec: response text");
            check(decodedOut.changed && decodedOut.lmApplied && decodedOut.lexiconApplied,
                    "ipc codec: response flags");
            checkEq(decodedOut.extractedTerms, Arrays.asList("艾周围"),
                    "ipc codec: response extractedTerms");

            // Bounds checks on OcrIpcCodec and OcrClientBuffer rescore LRU cache.
            check(!OcrIpcCodec.validateTopK(1, "周", new float[3]),
                    "ipc codec: validateTopK rejects char length mismatch");
            check(OcrIpcCodec.validateTopK(1, "周文国", new float[]{0.8f, 0.1f, 0.05f}),
                    "ipc codec: validateTopK accepts valid top-3");
            expectIae(new Runnable() {
                @Override public void run() {
                    try {
                        OcrIpcCodec.decodeRescoreRequest(new byte[4]);
                    } catch (RuntimeException re) {
                        throw re;
                    } catch (Exception e) {
                        throw new IllegalArgumentException(e);
                    }
                }
            }, "ipc codec: rejects undersized payload");

            OcrClientBuffer buf = new OcrClientBuffer();
            OcrIpcCodec.RescoreResponse failResp = OcrIpcCodec.RescoreResponse.failure(
                    OcrProtocol.STATUS_ERROR, "err");
            buf.storeRescoreCache(req.cacheKeyHash, failResp);
            check(buf.getRescoreCache(req.cacheKeyHash) == null,
                    "client buffer: never caches failed rescore response");
            buf.storeRescoreCache(req.cacheKeyHash, OcrIpcCodec.RescoreResponse.ok(outObj));
            check(buf.getRescoreCache(req.cacheKeyHash) != null,
                    "client buffer: returns cached rescore response");
            long keyA = OcrPrefetchPlanner.rescorePrefetchKey("艾周国", slots, terms, 4);
            long keyB = OcrPrefetchPlanner.rescorePrefetchKey("艾周国", slots,
                    Arrays.asList("另一词"), 4);
            check(keyA != 0L && keyA != keyB,
                    "prefetch planner: rescore key tracks page terms");
            buf.clearCache();
            check(buf.getRescoreCache(req.cacheKeyHash) == null,
                    "client buffer: clearCache evicts rescore cache");
        } catch (Exception e) {
            check(false, "ipc codec test threw unexpected exception: " + e);
        }
    }

    private static void testOcrModelCacheGzipAndValidation() {
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                "fangsong-gz-cache-test-" + System.nanoTime());
        try {
            final byte[] rawModel = new byte[OcrModelCache.STREAM_BUFFER_BYTES * 2 + 77];
            for (int i = 0; i < rawModel.length; i++) {
                rawModel[i] = (byte) ((i * 17 + 3) & 0xff);
            }
            java.io.ByteArrayOutputStream gzBo = new java.io.ByteArrayOutputStream();
            java.util.zip.GZIPOutputStream gzos = new java.util.zip.GZIPOutputStream(gzBo);
            gzos.write(rawModel);
            gzos.close();
            final byte[] gzBytes = gzBo.toByteArray();

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            final String rawSha = OcrModelCache.toHex(md.digest(rawModel));
            md.reset();
            final String gzSha = OcrModelCache.toHex(md.digest(gzBytes));
            final int[] opens = new int[]{0};
            OcrModelCache.StreamOpener opener = new OcrModelCache.StreamOpener() {
                @Override public InputStream open() {
                    opens[0]++;
                    return new ByteArrayInputStream(gzBytes);
                }
            };

            OcrModelCache.VerifiedModel v1 = OcrModelCache.ensureCachedGzipModel(
                    tmpRoot, "lm.onnx", gzBytes.length, gzSha,
                    rawModel.length, rawSha, opener);
            check(!v1.cacheHit && opens[0] == 1,
                    "gz model cache: cold extract calls opener once");
            checkEq(v1.sha256, rawSha, "gz model cache: inner onnx sha256 verified");
            check(isReadOnlyFile(v1.file), "gz model cache: cached onnx marked read-only");

            OcrModelCache.VerifiedModel v2 = OcrModelCache.ensureCachedGzipModel(
                    tmpRoot, "lm.onnx", gzBytes.length, gzSha,
                    rawModel.length, rawSha, opener);
            check(v2.cacheHit && opens[0] == 1,
                    "gz model cache: warm hit avoids opening gzip stream");

            // Bad outer gz hash fails without leaving artifacts.
            File badGzDir = new File(tmpRoot, "badgz");
            boolean outerRejected = false;
            try {
                OcrModelCache.ensureCachedGzipModel(badGzDir, "lm.onnx", gzBytes.length,
                        "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
                        rawModel.length, rawSha, opener);
            } catch (IllegalStateException expected) {
                outerRejected = true;
            }
            check(outerRejected, "gz model cache: bad gz hash rejected");
            File[] leftover = badGzDir.listFiles();
            check(leftover == null || leftover.length == 0,
                    "gz model cache: failed gz leaves no stray files");

            // Bad inner hash fails without leaving artifacts.
            boolean innerRejected = false;
            try {
                OcrModelCache.ensureCachedGzipModel(badGzDir, "lm.onnx", gzBytes.length, gzSha,
                        rawModel.length,
                        "0000000000000000000000000000000000000000000000000000000000000000", opener);
            } catch (IllegalStateException expected) {
                innerRejected = true;
            }
            check(innerRejected, "gz model cache: bad inner onnx hash rejected");
        } catch (Exception e) {
            check(false, "gz model cache test threw unexpected exception: " + e);
        } finally {
            deleteTree(tmpRoot);
        }
    }

    private static void testClosedSetRescorerAndPageContext() {
        try {
            final ChineseLexicon lex = loadRealTestLexicon();

            // 1. Protect valid proper noun "艾周围" when raw OCR misreads "艾周国" or "文周围",
            //    even when MacBERT4CSC [MASK] outputs weak tail probabilities.
            List<List<Geom.Point>> pts3 = threeCharPoints();
            LineImage img3 = OcrLineRenderer.render(pts3);
            Converter.Recognition hValid = hwr("艾周围", new int[]{0, 1, 2}, new int[]{0, 1, 2});
            hValid.candidates = new String[]{"艾周围", "艾周国"};
            OcrResult ocrMisread = ocrForCenters("艾周国", 0.96f, pts3, null, 0.96f);
            FakeOcrClient ocrClient1 = new FakeOcrClient();
            ocrClient1.response = OcrResponse.ok(ocrMisread);
            MaskedLmScorer properNounLm = new MaskedLmScorer() {
                @Override public float[][] scoreMaskedPositions(String visibleText,
                        int[] maskedPositions, char[][] candidatesPerPosition) {
                    float[][] out = new float[maskedPositions.length][];
                    for (int i = 0; i < maskedPositions.length; i++) {
                        out[i] = new float[candidatesPerPosition[i].length];
                        for (int c = 0; c < candidatesPerPosition[i].length; c++) {
                            // Weak proper-noun noise matching real tablet benchmark (-0.05 log diff).
                            out[i][c] = candidatesPerPosition[i][c] == '国' ? -8.90f : -8.95f;
                        }
                    }
                    return out;
                }
            };
            OcrTextRefiner<Stroke> refinerValid = new OcrTextRefiner<Stroke>(
                    ocrClient1, null, OcrProtocol.REQUEST_TIMEOUT_MS, lex, properNounLm, null);
            Converter.Recognition resValid = refinerValid.refine(
                    new ArrayList<Stroke>(), pts3, hValid);
            checkEq(resValid.text, "艾周围",
                    "rescorer: protects valid proper noun 艾周围 against raw OCR 艾周国");

            // 2. Repair HWR "艾周国" -> "艾周围" when OCR or HWR cands[1] proposes 围.
            Converter.Recognition hBroken = hwr("艾周国", new int[]{0, 1, 2}, new int[]{0, 1, 2});
            hBroken.candidates = new String[]{"艾周国", "艾周围"};
            OcrResult ocrAiZhouWei = ocrForCenters("文周围", 0.90f, pts3, null, 0.90f);
            FakeOcrClient ocrClient2 = new FakeOcrClient();
            ocrClient2.response = OcrResponse.ok(ocrAiZhouWei);
            final ArrayList<String> diagLogs = new ArrayList<String>();
            OcrTextRefiner<Stroke> refinerRepair = new OcrTextRefiner<Stroke>(
                    ocrClient2,
                    new OcrTextRefiner.Listener() {
                        @Override public void onOcrResult(boolean applied, String reason,
                                int changed, long elapsedMs) {}
                        @Override public void onRescoreDiagnostic(String hwrTop, String hwrRunnerUp,
                                String ocrTop, float ocrConf, boolean lexiconApplied,
                                boolean lmApplied, float scoreDelta, String reason,
                                String finalText, long elapsedMs) {
                            diagLogs.add(hwrTop + "->" + finalText + ":lex="
                                    + lexiconApplied + ":lm=" + lmApplied);
                        }
                    },
                    OcrProtocol.REQUEST_TIMEOUT_MS, lex, properNounLm, null);
            Converter.Recognition resRepair = refinerRepair.refine(
                    new ArrayList<Stroke>(), pts3, hBroken);
            checkEq(resRepair.text, "艾周围",
                    "rescorer: repairs 艾周国 -> 艾周围 while keeping 艾 (lexicon + HWR)");
            check(diagLogs.size() == 1 && diagLogs.get(0).contains("艾周国->艾周围:lex=true:lm=true"),
                    "rescorer: diagnostic listener captures HWR/lexicon/LM delta");

            // 3. Whole-line MacBERT4CSC neural context repairs + closed-set protection
            //    against open-vocab hallucination (never outputs '岱'/'棋').
            MaskedLmScorer contextualLm = new MaskedLmScorer() {
                @Override public float[][] scoreMaskedPositions(String visibleText,
                        int[] maskedPositions, char[][] candidatesPerPosition) {
                    float[][] out = new float[maskedPositions.length][];
                    for (int i = 0; i < maskedPositions.length; i++) {
                        out[i] = new float[candidatesPerPosition[i].length];
                        for (int c = 0; c < candidatesPerPosition[i].length; c++) {
                            char ch = candidatesPerPosition[i][c];
                            if (ch == '样' || ch == '别' || ch == '征' || ch == '因') {
                                out[i][c] = -0.02f;
                            } else if (ch == '详' || ch == '另' || ch == '证' || ch == '囚') {
                                out[i][c] = SentenceCandidateRescorer.MIN_LM_LOG_PROB;
                            } else if (ch == '岱' || ch == '棋') {
                                // Even if somehow present, HWR/OCR didn't propose it in real closed set.
                                out[i][c] = 0.0f;
                            } else {
                                out[i][c] = -8.5f;
                            }
                        }
                    }
                    return out;
                }
            };

            String sentenceHwr = "今天艾周国的识别效果怎么详";
            String[] sentenceCands = new String[]{sentenceHwr, "今天艾周围的识别效果怎么样"};
            SentenceCandidateRescorer.CandidateSlot[] sentSlots =
                    SentenceCandidateRescorer.buildSlots(sentenceHwr, sentenceCands, null, false);
            SentenceCandidateRescorer.RescoreOutput sentOut = SentenceCandidateRescorer.rescore(
                    sentenceHwr, sentSlots, lex, contextualLm, null,
                    OcrProtocol.MAX_LM_AMBIGUOUS_POSITIONS);
            check(sentOut.changed && sentOut.lmApplied && sentOut.lexiconApplied,
                    "rescorer: whole-line sentence applies both MacBERT4CSC LM and lexicon");
            checkEq(sentOut.text, "今天艾周围的识别效果怎么样",
                    "rescorer: whole-line fixes both 艾周国->艾周围 and 怎么详->怎么样");
            check(!sentOut.text.contains("岱") && !sentOut.text.contains("棋"),
                    "rescorer: closed-set invariant blocks open-vocab drift");

            // Check additional CSC pairs: 识另->识别, 特证值->特征值, 囚为->因为.
            String[][] cscPairs = new String[][]{
                {"手写识另很好", "手写识别很好"},
                {"计算特证值矩阵", "计算特征值矩阵"},
                {"囚为下雨没去", "因为下雨没去"}
            };
            for (String[] pair : cscPairs) {
                SentenceCandidateRescorer.CandidateSlot[] ps = SentenceCandidateRescorer.buildSlots(
                        pair[0], new String[]{pair[0], pair[1]}, null, false);
                SentenceCandidateRescorer.RescoreOutput po = SentenceCandidateRescorer.rescore(
                        pair[0], ps, lex, contextualLm, null, 4);
                check(po.changed && pair[1].equals(po.text),
                        "rescorer: contextual LM repairs " + pair[0] + " -> " + pair[1]);
            }

            // 4. Graceful non-blocking fallback when LM scorer returns null (cold load).
            MaskedLmScorer unavailableLm = new MaskedLmScorer() {
                @Override public float[][] scoreMaskedPositions(String v, int[] p, char[][] c) {
                    return null;
                }
            };
            SentenceCandidateRescorer.RescoreOutput noLmOut = SentenceCandidateRescorer.rescore(
                    "艾周国",
                    SentenceCandidateRescorer.buildSlots("艾周国", new String[]{"艾周国", "艾周围"},
                            null, false),
                    lex, unavailableLm, null, 4);
            check(!noLmOut.lmApplied && noLmOut.lexiconApplied && "艾周围".equals(noLmOut.text),
                    "rescorer: non-blocking when LM cold/null still uses ChineseLexicon");

            // 5. Same-page PageSemanticContext cross-line consistency and bounds eviction.
            PageSemanticContext ctx = new PageSemanticContext();
            ctx.recordConvertedText(101L, "今天艾周围的识别效果怎么样", lex, sentOut.extractedTerms);
            List<String> dict101 = ctx.userDictionaryWords(101L);
            check(dict101.contains("艾周围"),
                    "page context: extracts compound proper noun 艾周围 from long converted line");
            SentenceCandidateRescorer.CandidateSlot[] nextLineSlots =
                    SentenceCandidateRescorer.buildSlots(
                            "艾周国", new String[]{"艾周国", "艾周围"}, null, false);
            // Even without lexicon or LM, page context resolves ambiguity cleanly!
            SentenceCandidateRescorer.RescoreOutput ctxOut = SentenceCandidateRescorer.rescore(
                    "艾周国", nextLineSlots, null, null, dict101, 4);
            check(ctxOut.changed && "艾周围".equals(ctxOut.text),
                    "page context: cross-line consistency resolves 艾周国 -> 艾周围 without LM");

            // Cross-page isolation & LRU eviction (maxPages=2, maxTermsPerPage=3).
            PageSemanticContext capped = new PageSemanticContext(2, 3);
            capped.recordConvertedText(101L, "艾周围");
            capped.recordConvertedText(102L, "矩阵分解");
            capped.recordConvertedText(103L, "梯度下降");
            checkEq(capped.pageCount(), 2, "page context: evicts LRU page above maxPages=2");
            check(capped.userDictionaryWords(101L).isEmpty()
                            && !capped.userDictionaryWords(103L).isEmpty(),
                    "page context: keeps newest page terms");
            capped.recordConvertedText(103L, "向量");
            capped.recordConvertedText(103L, "投影");
            capped.recordConvertedText(103L, "特征");
            check(capped.termCount(103L) <= 3,
                    "page context: caps terms per page at maxTermsPerPage=3");
        } catch (Exception e) {
            check(false, "closed-set rescorer test threw unexpected exception: " + e);
        }
    }

    /** Build a synthetic single-row Chinese line whose strokes slant slightly downhill
     *  and include small top/bottom strokes that would trigger SelectionMath.mathMask. */
    private static List<Stroke> slantedChineseRowStrokes(int charCount, int[] startOut, int[] endOut) {
        ArrayList<Stroke> strokes = new ArrayList<Stroke>(charCount * 4);
        int idx = 0;
        for (int c = 0; c < charCount; c++) {
            float x = 80f + c * 78f;
            float y = 120f + c * 2.2f; // gentle downhill handwriting slant
            int s0 = idx;
            // Top short dot protruding slightly above median row top on left half
            strokes.add(line("sc_" + c + "_0", x + 22f, y - 14f, x + 36f, y - 6f, 0xFF111111));
            idx++;
            // Main horizontal bar
            strokes.add(line("sc_" + c + "_1", x, y + 6f, x + 56f, y + 6f, 0xFF111111));
            idx++;
            // Vertical stem + lower horizontal
            strokes.add(line("sc_" + c + "_2", x + 28f, y + 6f, x + 28f, y + 58f, 0xFF111111));
            idx++;
            // Bottom short dot protruding slightly below median row bottom on right half
            strokes.add(line("sc_" + c + "_3", x + 18f, y + 68f, x + 42f, y + 74f, 0xFF111111));
            idx++;
            startOut[c] = s0;
            endOut[c] = idx - 1;
        }
        return strokes;
    }

    private static List<List<Geom.Point>> rowPointsForVisible(String text) {
        int[] vis = SentenceCandidateRescorer.visibleIndices(text);
        ArrayList<List<Geom.Point>> pts = new ArrayList<List<Geom.Point>>(vis.length);
        for (int i = 0; i < vis.length; i++) {
            float x = 60f + i * 70f;
            pts.add(Arrays.asList(
                    new Geom.Point(x, 100f),
                    new Geom.Point(x + 48f, 100f),
                    new Geom.Point(x + 24f, 160f)));
        }
        return pts;
    }

    private static OcrResult buildOcrResultForText(String text, float conf, float charMargin) {
        int n = text.length();
        float[] cc = new float[n];
        float[] cm = new float[n];
        float[] cs = new float[n];
        float[] ce = new float[n];
        for (int i = 0; i < n; i++) {
            cc[i] = conf;
            cm[i] = charMargin;
            cs[i] = (float) i / Math.max(1, n);
            ce[i] = (float) (i + 1) / Math.max(1, n);
        }
        return new OcrResult(text, conf, cc, cm, cs, ce);
    }

    private static void testLiveDeviceFiveBugRegressions() {
        // =====================================================================
        // Bug 1: Cold-start selectionMode=on kept active when auto=false
        // =====================================================================
        {
            ConversionSettings cs = new ConversionSettings();
            cs.enabled = false;
            cs.auto = false;
            cs.selection = true;
            cs.formula = true;
            cs.preferred = ConversionSettings.TOOL_RECT;
            check(cs.resolveColdStartActiveSelection(SelectionMode.ON),
                    "live-bug1: cold-start enabled=false + selection=true + mode=on stays active");
            check(cs.resolveColdStartActiveSelection(SelectionMode.RECT),
                    "live-bug1: cold-start enabled=false + selection=true + mode=rect stays active");
            check(cs.resolveColdStartActiveSelection(SelectionMode.LASSO),
                    "live-bug1: cold-start enabled=false + selection=true + mode=lasso stays active");
            check(!cs.resolveColdStartActiveSelection(SelectionMode.OFF),
                    "live-bug1: genuine master-off (mode=off) remains gated off");
            cs.enabled = true;
            check(!cs.runtimeAutoEnabled(),
                    "live-bug1: auto stays false when only selection + formula were active");
            check(cs.runtimeFormulaEnabled(),
                    "live-bug1: formula stays true on cold start");
            checkEq(cs.selectionModeKey(), SelectionMode.ON,
                    "live-bug1: active selection mode key stays on");
            checkEq(cs.preferred, ConversionSettings.TOOL_RECT,
                    "live-bug1: preferred rect selection tool preserved");
            check(!cs.resolveColdStartActiveSelection(SelectionMode.ON),
                    "live-bug1: already-enabled settings do not trigger redundant reconciliation");
        }

        // =====================================================================
        // Bug 2: Large multi-line undo O(N) tracking without O(N^2) shape scans
        // =====================================================================
        {
            final int origCount = 180;
            final int addedCount = 420;
            final int unrelatedCount = 1000;
            final ArrayList<Stroke> origStrokes = new ArrayList<Stroke>(origCount);
            final ArrayList<PageTracker.ObjectKey> origKeys = new ArrayList<PageTracker.ObjectKey>(origCount);
            final ArrayList<UndoReconcile.StrokeFingerprint> origFps =
                    new ArrayList<UndoReconcile.StrokeFingerprint>(origCount);
            for (int i = 0; i < origCount; i++) {
                Stroke s = line("orig-" + i, 50f + i * 2f, 100f, 90f + i * 2f, 140f, 0xFF111111);
                origStrokes.add(s);
                origKeys.add(new PageTracker.ObjectKey("uuid-orig-" + i, 10000 + i));
                origFps.add(new UndoReconcile.StrokeFingerprint(2, 50f + i * 2f, 100f, 90f + i * 2f, 140f));
            }
            final ArrayList<Stroke> addedStrokes = new ArrayList<Stroke>(addedCount);
            for (int i = 0; i < addedCount; i++) {
                addedStrokes.add(line("add-" + i, 50f + i, 200f, 80f + i, 230f, 0xFF111111));
            }
            UndoReconcile.KeyResolver<Stroke> keyResolver = new UndoReconcile.KeyResolver<Stroke>() {
                @Override public PageTracker.ObjectKey keyOf(Stroke obj) {
                    if (obj.id.startsWith("orig-")) {
                        int n = Integer.parseInt(obj.id.substring(5));
                        return new PageTracker.ObjectKey("uuid-orig-" + n, 10000 + n);
                    }
                    if (obj.id.startsWith("add-")) {
                        int n = Integer.parseInt(obj.id.substring(4));
                        return new PageTracker.ObjectKey("uuid-add-" + n, 20000 + n);
                    }
                    return new PageTracker.ObjectKey("uuid-other-" + obj.id, 30000);
                }
            };
            final int[] endpointCalls = new int[]{0};
            UndoReconcile.EndpointProbe<Stroke> countingProbe = new UndoReconcile.EndpointProbe<Stroke>() {
                @Override public boolean fillEndpoints(Stroke obj, float[] out5) {
                    endpointCalls[0]++;
                    if (obj.pts.size() < 2) return false;
                    Geom.Point a = obj.pts.get(0);
                    Geom.Point b = obj.pts.get(obj.pts.size() - 1);
                    out5[0] = obj.pts.size();
                    out5[1] = a.x; out5[2] = a.y; out5[3] = b.x; out5[4] = b.y;
                    return true;
                }
            };

            long t0 = System.nanoTime();
            UndoReconcile.TransactionTracker<Stroke> tracker =
                    new UndoReconcile.TransactionTracker<Stroke>(
                            addedStrokes, origKeys, origFps, keyResolver);
            // Replay 420 one-by-one removes (mirroring Samsung WNote_undo callbacks).
            for (int i = 0; i < addedCount; i++) {
                // Use fresh wrapper instances with same UUID to mirror JNI wrapper churn!
                Stroke freshAddedWrapper = line("add-" + i, 50f + i, 200f, 80f + i, 230f, 0xFF111111);
                tracker.onHistoryRemoved(Collections.singletonList(freshAddedWrapper), keyResolver);
                if (i < addedCount - 1) {
                    check(tracker.anyAddedStillPresent(),
                            "live-bug2: added still present before final remove");
                }
            }
            check(!tracker.anyAddedStillPresent(),
                    "live-bug2: all 420 added strokes marked removed in O(1)/event");
            check(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 7L, 7L,
                    tracker.anyAddedStillPresent(), tracker.anyOriginalPresent())
                    == UndoReconcile.Action.KEEP,
                    "live-bug2: undo entry kept until restored originals arrive");
            // Replay 180 one-by-one original restores.
            for (int i = 0; i < origCount; i++) {
                Stroke freshOrig = line("orig-" + i, 50f + i * 2f, 100f, 90f + i * 2f, 140f, 0xFF111111);
                tracker.onHistoryAdded(Collections.singletonList(freshOrig), keyResolver, countingProbe);
            }
            check(tracker.anyOriginalPresent(), "live-bug2: restored original recognized by UUID");
            check(UndoReconcile.decide(PageTracker.HISTORY_UNDO, 7L, 7L,
                    tracker.anyAddedStillPresent(), tracker.anyOriginalPresent())
                    == UndoReconcile.Action.DROP,
                    "live-bug2: undo entry dropped once all added gone and originals back");
            // Single post-burst snapshot sync across 1,180 objects on page.
            ArrayList<Stroke> snapshot = new ArrayList<Stroke>(unrelatedCount + origCount);
            for (int i = 0; i < unrelatedCount; i++) {
                snapshot.add(line("u" + i, 10f, 300f, 30f, 310f, 0xFF111111));
            }
            snapshot.addAll(origStrokes);
            tracker.reconcileWithSnapshot(snapshot, keyResolver, countingProbe);
            long elapsedMs = (System.nanoTime() - t0) / 1000000L;
            checkEq(endpointCalls[0], 0,
                    "live-bug2: zero geometry endpoint probes when UUID/handle match");
            check(elapsedMs < 500L,
                    "live-bug2: 600-callback undo + 1180-stroke sync fast (<500ms), was " + elapsedMs + "ms");

            // Fallback endpoint probe when restored original lacks UUID/runtimeHandle.
            UndoReconcile.KeyResolver<Stroke> noKeyResolver = new UndoReconcile.KeyResolver<Stroke>() {
                @Override public PageTracker.ObjectKey keyOf(Stroke obj) { return null; }
            };
            UndoReconcile.TransactionTracker<Stroke> epTracker =
                    new UndoReconcile.TransactionTracker<Stroke>(
                            Collections.singletonList(addedStrokes.get(0)),
                            Collections.<PageTracker.ObjectKey>emptyList(),
                            Collections.singletonList(origFps.get(0)),
                            noKeyResolver);
            epTracker.onHistoryRemoved(Collections.singletonList(addedStrokes.get(0)), noKeyResolver);
            epTracker.onHistoryAdded(Collections.singletonList(origStrokes.get(0)), noKeyResolver, countingProbe);
            check(!epTracker.anyAddedStillPresent() && epTracker.anyOriginalPresent()
                    && endpointCalls[0] == 1,
                    "live-bug2: lightweight endpoint fingerprint fallback works without List allocation");
        }

        // =====================================================================
        // Bug 3: Pure Chinese rows + line-mixed Chinese & inline formula
        // =====================================================================
        {
            String[] pureChineseRows = new String[]{
                    "航位推算导航",
                    "转发分组时只用到下三层功能",
                    "各种导航技术的特点",
                    "二级域名和顶级域名"
            };
            for (String rowText : pureChineseRows) {
                int len = rowText.length();
                int[] st = new int[len];
                int[] en = new int[len];
                List<Stroke> rowStrokes = slantedChineseRowStrokes(len, st, en);
                Fixture f = new Fixture(rowStrokes);
                f.recText = rowText;
                f.recStart = st;
                f.recEnd = en;
                f.formulaEnabled = true;
                // Multi-row path calls convertSelectionLine with ignoreMathMask=false!
                Converter.SelectionOutcome<Stroke> out = f.runSelection(true, false);
                check(out.outcome.converted && "text".equals(out.mode),
                        "live-bug3: pure Chinese row converts as text (not protected-text/keep): " + rowText);
                checkEq(out.kept.size(), 0,
                        "live-bug3: pure Chinese row leaves 0 keptMathStrokes: " + rowText);
                checkEq(out.outcome.removed, rowStrokes.size(),
                        "live-bug3: all pure Chinese strokes replaced: " + rowText);
            }

            // Long 34-char Chinese sentence with 1 missing-glyph char: rest of line still converts!
            String longRow = "网络层为主机之间提供逻辑通信，运输层为应用进程之间提供端到端的逻辑通信";
            int longLen = longRow.length();
            int[] longSt = new int[longLen];
            int[] longEn = new int[longLen];
            List<Stroke> longStrokes = slantedChineseRowStrokes(longLen, longSt, longEn);
            Fixture longFix = new Fixture(longStrokes);
            longFix.recText = longRow;
            longFix.recStart = longSt;
            longFix.recEnd = longEn;
            longFix.formulaEnabled = true;
            Converter.SelectionOutcome<Stroke> longOut = longFix.runSelection(true, false);
            check(longOut.outcome.converted && longOut.outcome.removed == (longLen - 1) * 4,
                    "live-bug3: 34-CJK row converts all 34 CJK chars and keeps only comma");

            // Exact 9.偏导 Line 6 mixed case: "若存在点P的去心邻域U°(P)∩E=∅,则称P为E的外点"
            // Includes 2D stacked strokes inside the formula so probe.strong && boundCount>=2!
            check(MixedFormulaPlanner.isUnicodeMathSymbol('\u2229')
                    && MixedFormulaPlanner.isUnicodeMathSymbol('\u2205')
                    && MixedFormulaPlanner.isUnicodeMathSymbol('\u00b0'),
                    "live-bug3: set/logic/degree math symbols recognized for line-mixed");
            String mixedText = "若存在点P的去心邻域U\u00b0(P)\u2229E=\u2205,则称P为E的外点";
            int mLen = mixedText.length();
            ArrayList<Stroke> mixedStrokes = new ArrayList<Stroke>();
            int[] mst = new int[mLen];
            int[] men = new int[mLen];
            int sIdx = 0;
            for (int i = 0; i < mLen; i++) {
                char ch = mixedText.charAt(i);
                float x = 60f + i * 72f;
                int s0 = sIdx;
                if (ch == '\u00b0') {
                    // Superscript ring above U triggering bound 2D math mask!
                    mixedStrokes.add(line("m_" + i + "_0", x - 18f, 80f, x - 4f, 92f, 0xFF111111));
                    sIdx++;
                } else if (ch == '=') {
                    mixedStrokes.add(line("m_" + i + "_0", x, 118f, x + 44f, 118f, 0xFF111111));
                    sIdx++;
                    mixedStrokes.add(line("m_" + i + "_1", x, 134f, x + 44f, 134f, 0xFF111111));
                    sIdx++;
                } else {
                    mixedStrokes.add(line("m_" + i + "_0", x, 100f, x + 52f, 100f, 0xFF111111));
                    sIdx++;
                    mixedStrokes.add(line("m_" + i + "_1", x + 26f, 100f, x + 26f, 160f, 0xFF111111));
                    sIdx++;
                }
                mst[i] = s0;
                men[i] = sIdx - 1;
            }
            Fixture mixedFix = new Fixture(mixedStrokes);
            mixedFix.recText = mixedText;
            mixedFix.recStart = mst;
            mixedFix.recEnd = men;
            mixedFix.formulaEnabled = true;
            mixedFix.latex = "U^{\\circ}(P) \\cap E = \\emptyset";
            mixedFix.formulaOverride = Arrays.asList(
                    line("mf1", 800f, 100f, 900f, 100f, 0xFF111111),
                    line("mf2", 800f, 150f, 900f, 150f, 0xFF111111));
            Converter.SelectionOutcome<Stroke> mixedOut = mixedFix.runSelection(true, false);
            check(mixedOut.outcome.converted && "mixed".equals(mixedOut.mode),
                    "live-bug3: 9.偏导 Line 6 converts in mixed mode");
            check(mixedOut.outcome.text.contains("若存在点")
                    && mixedOut.outcome.text.contains("的去心邻域")
                    && mixedOut.outcome.text.contains("则称")
                    && mixedOut.outcome.text.contains("为")
                    && mixedOut.outcome.text.contains("的外点")
                    && mixedOut.outcome.text.contains("\\emptyset"),
                    "live-bug3: line-mixed converts BOTH inline formula AND all surrounding Chinese spans");
            // Only the 3 standalone Latin tokens (P, P, E) = 6 strokes kept; 0 Chinese strokes left unconverted!
            checkEq(mixedOut.kept.size(), 6,
                    "live-bug3: line-mixed leaves 0 Chinese strokes unconverted");
        }

        // =====================================================================
        // Bug 4: SelectionAsyncCoordinator multi-row unstarved execution + cancel
        // =====================================================================
        {
            SelectionAsyncCoordinator coord = new SelectionAsyncCoordinator();
            ArrayList<SelectionAsyncCoordinator.RowWork<Stroke>> rows =
                    new ArrayList<SelectionAsyncCoordinator.RowWork<Stroke>>();
            for (int r = 0; r < 10; r++) {
                List<Stroke> st = Arrays.asList(line("r" + r, 50f, 100f + r * 120f, 120f, 150f + r * 120f, 0xFF111111));
                Converter.Recognition raw = hwr("第" + r + "行文本", new int[]{0, 0, 0, 0, 0}, new int[]{0, 0, 0, 0, 0});
                rows.add(new SelectionAsyncCoordinator.RowWork<Stroke>(r, st, pointsOf(st), raw));
            }
            long gen1 = coord.begin();
            final ArrayList<Integer> seenTermsPerRow = new ArrayList<Integer>();
            SelectionAsyncCoordinator.BatchResult<Stroke> batch = coord.refineBatch(
                    gen1, rows, Collections.singletonList("初始术语"),
                    new SelectionAsyncCoordinator.RowRefiner<Stroke>() {
                        @Override public Converter.Recognition refineRow(
                                SelectionAsyncCoordinator.RowWork<Stroke> row,
                                List<String> rollingPageTerms) {
                            seenTermsPerRow.add(rollingPageTerms.size());
                            Converter.Recognition out = hwr(row.rawHwr.text, row.rawHwr.start, row.rawHwr.end);
                            if (row.rowIndex == 0) {
                                out.extractedTerms = Arrays.asList("互联网", "应用层");
                            }
                            return out;
                        }
                    });
            check(batch != null && batch.rows.size() == 10 && batch.refinedCount == 10,
                    "live-bug4: all 10 multi-row lines refined without 200ms starvation");
            check(seenTermsPerRow.size() == 10 && seenTermsPerRow.get(0) == 1 && seenTermsPerRow.get(1) == 3,
                    "live-bug4: cross-row extracted terminology propagates from row 0 to rows 1..9");

            // Generation cancellation aborts stale batch mid-flight.
            final SelectionAsyncCoordinator cancelCoord = new SelectionAsyncCoordinator();
            final long gen2 = cancelCoord.begin();
            final int[] processed = new int[]{0};
            SelectionAsyncCoordinator.BatchResult<Stroke> canceled = cancelCoord.refineBatch(
                    gen2, rows, Collections.<String>emptyList(),
                    new SelectionAsyncCoordinator.RowRefiner<Stroke>() {
                        @Override public Converter.Recognition refineRow(
                                SelectionAsyncCoordinator.RowWork<Stroke> row,
                                List<String> rollingPageTerms) {
                            processed[0]++;
                            if (row.rowIndex == 2) cancelCoord.invalidate();
                            return row.rawHwr;
                        }
                    });
            check(canceled == null && processed[0] == 3,
                    "live-bug4: generation invalidation cancels stale multi-row batch immediately");
        }

        // =====================================================================
        // Bug 5: DP alignment + unaborted MacBERT4CSC + joint 2-char mask + CSC
        // =====================================================================
        try {
            final ChineseLexicon lex = loadRealTestLexicon();

            // Case A: 05_应用层 Line 3 (32 vs 30 ocr_count_mismatch!)
            final String line3Hwr = "王强网采用层次树状结构的命各方法任何一个连接在联网上的主机或终由";
            final String line3RunnerUp = "王强网采用层次树状结构的命各方法任何一个连接在联网上的主机或路由";
            final String line3Ocr = "互联网采用层次树状结构的命各方法活何一个标联网上的主机成路由";
            List<List<Geom.Point>> pts32 = rowPointsForVisible(line3Hwr);
            int[] map32 = new int[line3Hwr.length()];
            for (int i = 0; i < map32.length; i++) map32[i] = i;
            Converter.Recognition rec3 = hwr(line3Hwr, map32, map32);
            rec3.candidates = new String[]{line3Hwr, line3RunnerUp};
            OcrResult ocr3 = buildOcrResultForText(line3Ocr, 0.91f, 0.72f);
            LineImage img32 = OcrLineRenderer.render(pts32);
            OcrTextAligner.SequenceAlignment seq3 = OcrTextAligner.alignSequence(rec3, pts32, ocr3, img32);
            check(seq3.ok && seq3.alignedOcrIdx[0] == 0 && seq3.alignedOcrIdx[1] == 1
                    && seq3.alignedOcrIdx[30] == 28,
                    "live-bug5: DP alignment aligns 王↔互, 强↔联, 终↔路 despite 32 vs 30 count mismatch");

            FakeOcrClient client3 = new FakeOcrClient();
            client3.response = OcrResponse.ok(ocr3);
            MaskedLmScorer realNoteLm = new MaskedLmScorer() {
                @Override public float[][] scoreMaskedPositions(String visibleText,
                        int[] maskedPositions, char[][] candidatesPerPosition) {
                    float[][] out = new float[maskedPositions.length][];
                    for (int i = 0; i < maskedPositions.length; i++) {
                        int pos = maskedPositions[i];
                        out[i] = new float[candidatesPerPosition[i].length];
                        for (int c = 0; c < candidatesPerPosition[i].length; c++) {
                            char ch = candidatesPerPosition[i][c];
                            if (visibleText.contains("命各方法") && pos == 13) {
                                out[i][c] = ch == '名' ? -0.02f : -8.8f;
                            } else if (visibleText.contains("终由") && pos == 30) {
                                out[i][c] = ch == '路' ? -0.03f : -7.5f;
                            } else if (visibleText.contains("任何") && pos == 16) {
                                out[i][c] = ch == '任' ? -0.04f : -7.2f;
                            } else if (visibleText.contains("主机或") && pos == 29) {
                                out[i][c] = ch == '或' ? -0.15f : -6.5f;
                            } else if (visibleText.contains("锄于记忆") && pos == 6) {
                                out[i][c] = ch == '易' ? -0.03f : -8.5f;
                            } else if (visibleText.contains("去集") && pos == 0) {
                                out[i][c] = ch == '点' ? -0.03f : -8.2f;
                            } else if (visibleText.contains("内去") && pos == 3) {
                                out[i][c] = ch == '点' ? -0.02f : -8.5f;
                            } else {
                                // Single-mask blinded on adjacent 2-char errors (王强/和秋) or neutral.
                                out[i][c] = -5.0f;
                            }
                        }
                    }
                    return out;
                }

                @Override public float[][][] scoreJointMaskedPairs(String visibleText,
                        int[] pairStarts, char[][] candsAtFirst, char[][] candsAtSecond) {
                    float[][][] out = new float[pairStarts.length][2][];
                    for (int k = 0; k < pairStarts.length; k++) {
                        out[k][0] = new float[candsAtFirst[k].length];
                        out[k][1] = new float[candsAtSecond[k].length];
                        for (int a = 0; a < candsAtFirst[k].length; a++) {
                            char ch = candsAtFirst[k][a];
                            if (visibleText.contains("王强网") && pairStarts[k] == 0) {
                                out[k][0][a] = ch == '互' ? -0.04f : -9.0f;
                            } else if (visibleText.contains("和秋") && pairStarts[k] == 6) {
                                out[k][0][a] = ch == '称' ? -0.04f : -9.0f;
                            } else {
                                out[k][0][a] = -4.0f;
                            }
                        }
                        for (int b = 0; b < candsAtSecond[k].length; b++) {
                            char ch = candsAtSecond[k][b];
                            if (visibleText.contains("王强网") && pairStarts[k] == 0) {
                                out[k][1][b] = ch == '联' ? -0.04f : -9.0f;
                            } else if (visibleText.contains("和秋") && pairStarts[k] == 6) {
                                out[k][1][b] = ch == '为' ? -0.04f : -9.0f;
                            } else {
                                out[k][1][b] = -4.0f;
                            }
                        }
                    }
                    return out;
                }

                @Override public List<CscProposal> proposeSemanticFixes(String visibleText,
                        int[] suspectPositions) {
                    ArrayList<CscProposal> props = new ArrayList<CscProposal>();
                    for (int pos : suspectPositions) {
                        if (visibleText.contains("命各方法") && pos == 13) {
                            props.add(new CscProposal(13, '名', 0.96f, 0.005f));
                        } else if (visibleText.contains("锄于记忆") && pos == 6) {
                            props.add(new CscProposal(6, '易', 0.95f, 0.004f));
                        } else if (visibleText.contains("内去") && pos == 3) {
                            props.add(new CscProposal(3, '点', 0.97f, 0.003f));
                        } else if (visibleText.contains("艾周围") && pos == 2) {
                            // Adversarial proposal trying to overwrite surname 艾 -> 在
                            props.add(new CscProposal(2, '在', 0.98f, 0.001f));
                        }
                    }
                    return props;
                }
            };

            final boolean[] diagLmRan = new boolean[]{false};
            OcrTextRefiner<Stroke> refiner3 = new OcrTextRefiner<Stroke>(
                    client3,
                    new OcrTextRefiner.Listener() {
                        @Override public void onOcrResult(boolean applied, String reason,
                                int changed, long elapsedMs) {}
                        @Override public void onRescoreDiagnostic(String hwrTop, String hwrRunnerUp,
                                String ocrTop, float ocrConf, boolean lexiconApplied,
                                boolean lmApplied, float scoreDelta, String reason,
                                String finalText, long elapsedMs) {
                            diagLmRan[0] = lmApplied && lexiconApplied;
                        }
                    },
                    OcrProtocol.REQUEST_TIMEOUT_MS, lex, realNoteLm, null);
            Converter.Recognition fixed3 = refiner3.refine(new ArrayList<Stroke>(), pts32, rec3);
            check(diagLmRan[0],
                    "live-bug5: MacBERT4CSC + lexicon runs on 05_应用层 Line 3 despite ocr_count_mismatch");
            checkEq(fixed3.text, "互联网采用层次树状结构的命名方法任何一个连接在联网上的主机或路由",
                    "live-bug5: fixes 互联网 + 命名方法 + 路由 while preserving 任何/连接在/或");

            // Case B: 05_应用层 Line 1 (38 vs 28 ocr_count_mismatch -> still runs LM + fixes 锄于记忆!)
            String line1Hwr = "复长的域名和锄于记忆的符串是为了便于人们使用。面之长的几位二进制IP地址则";
            String line1Ocr = "专长的城名和于忆的事是为便于人们使用，长的位二进制地址则";
            List<List<Geom.Point>> pts1 = rowPointsForVisible(line1Hwr);
            int[] map1 = new int[line1Hwr.length()];
            for (int i = 0; i < map1.length; i++) map1[i] = i;
            Converter.Recognition rec1 = hwr(line1Hwr, map1, map1);
            FakeOcrClient client1 = new FakeOcrClient();
            client1.response = OcrResponse.ok(buildOcrResultForText(line1Ocr, 0.85f, 0.60f));
            OcrTextRefiner<Stroke> refiner1 = new OcrTextRefiner<Stroke>(
                    client1, null, OcrProtocol.REQUEST_TIMEOUT_MS, lex, realNoteLm, null);
            Converter.Recognition fixed1 = refiner1.refine(new ArrayList<Stroke>(), pts1, rec1);
            check(fixed1.text.contains("易于记忆") && fixed1.text.contains("域名")
                    && fixed1.text.contains("二进制IP地址"),
                    "live-bug5: 05_应用层 Line 1 runs LM despite 38 vs 28 mismatch and fixes 锄于记忆->易于记忆");

            // Case C: 9.偏导 Line 2 (DP alignment + joint 2-char mask fixes 点集 + 称为, keeps 领域!)
            String pd2Hwr = "去集U(P)和秋却的领域";
            String pd2Ocr = "点集U(P)称为与P的令城";
            List<List<Geom.Point>> ptsPd2 = rowPointsForVisible(pd2Hwr);
            int[] mapPd2 = new int[pd2Hwr.length()];
            for (int i = 0; i < mapPd2.length; i++) mapPd2[i] = i;
            Converter.Recognition recPd2 = hwr(pd2Hwr, mapPd2, mapPd2);
            FakeOcrClient clientPd2 = new FakeOcrClient();
            clientPd2.response = OcrResponse.ok(buildOcrResultForText(pd2Ocr, 0.90f, 0.70f));
            OcrTextRefiner<Stroke> refinerPd2 = new OcrTextRefiner<Stroke>(
                    clientPd2, null, OcrProtocol.REQUEST_TIMEOUT_MS, lex, realNoteLm, null);
            Converter.Recognition fixedPd2 = refinerPd2.refine(new ArrayList<Stroke>(), ptsPd2, recPd2);
            check(fixedPd2.text.startsWith("点集") && fixedPd2.text.contains("称为")
                    && fixedPd2.text.endsWith("领域"),
                    "live-bug5: 9.偏导 Line 2 fixes 点集 + 称为 and preserves 领域 (actual=" + fixedPd2.text + ")");

            // Case D: 9.偏导 Line 3 fixes 2、内去,外点,边界点 -> 2、内点,外点,边界点 EVEN ON OCR TIMEOUT!
            String pd3Hwr = "2、内去,外点,边界点";
            List<List<Geom.Point>> ptsPd3 = rowPointsForVisible(pd3Hwr);
            int[] mapPd3 = new int[pd3Hwr.length()];
            for (int i = 0; i < mapPd3.length; i++) mapPd3[i] = i;
            Converter.Recognition recPd3 = hwr(pd3Hwr, mapPd3, mapPd3);
            FakeOcrClient timeoutClient = new FakeOcrClient();
            timeoutClient.response = OcrResponse.failure(OcrProtocol.STATUS_TIMEOUT, "timeout");
            OcrTextRefiner<Stroke> refinerPd3 = new OcrTextRefiner<Stroke>(
                    timeoutClient, null, OcrProtocol.REQUEST_TIMEOUT_MS, lex, realNoteLm, null);
            Converter.Recognition fixedPd3 = refinerPd3.refine(
                    new ArrayList<Stroke>(), ptsPd3, recPd3, Arrays.asList("内点", "外点", "边界点"));
            checkEq(fixedPd3.text, "2、内点,外点,边界点",
                    "live-bug5: fixes 2、内去->2、内点 via MacBERT4CSC + pageTerms even when OCR times out");

            // Case E: Proper noun 艾周围 and clean control 航位推算导航 stay 100% protected!
            String safeSentence = "今天艾周围的识别效果怎么样";
            List<List<Geom.Point>> ptsSafe = rowPointsForVisible(safeSentence);
            int[] mapSafe = new int[safeSentence.length()];
            for (int i = 0; i < mapSafe.length; i++) mapSafe[i] = i;
            Converter.Recognition recSafe = hwr(safeSentence, mapSafe, mapSafe);
            FakeOcrClient safeClient = new FakeOcrClient();
            safeClient.response = OcrResponse.ok(buildOcrResultForText(safeSentence, 0.96f, 0.85f));
            OcrTextRefiner<Stroke> refinerSafe = new OcrTextRefiner<Stroke>(
                    safeClient, null, OcrProtocol.REQUEST_TIMEOUT_MS, lex, realNoteLm, null);
            Converter.Recognition outSafe = refinerSafe.refine(new ArrayList<Stroke>(), ptsSafe, recSafe);
            checkEq(outSafe.text, safeSentence,
                    "live-bug5: proper noun 艾周围 remains 100% protected against adversarial CSC proposal");
        } catch (Exception e) {
            check(false, "live-bug5 test threw unexpected exception: " + e);
        }
    }
}
