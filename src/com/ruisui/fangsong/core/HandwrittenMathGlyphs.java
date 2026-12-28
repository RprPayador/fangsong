package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pen-stroke centre lines for formula glyphs.
 *
 * Base letter/digit shapes are extracted offline from Kalam Regular
 * (SIL OFL 1.1, Copyright 2014 Indian Type Foundry) by
 * {@code tools/extract_kalam_formula.py}; the generated coordinates live in
 * {@link KalamFormulaData}. The font file itself is only a build-time input
 * and is never packaged into the APK.
 *
 * Targeted manual overrides replace glyphs whose skeleton extraction would be
 * structurally wrong or mechanical (y, 1, i, j, x), all formula operators,
 * punctuation, fences, the summation/integral signs, and every Greek command
 * (Kalam has no Greek glyphs). Overrides are authored in the same slanted
 * gel-pen style, 1000-unit em, y down, baseline y=760, matching the Kalam
 * x-height (~420), baseline (~730 centreline) and descender (~920).
 *
 * Every glyph is a list of logical pen strokes in writing order so that
 * {@link HandStrokeBuilder} turns one logical stroke into one continuous
 * InkPen2 stroke.
 */
public final class HandwrittenMathGlyphs {
    /** Em size of the authored coordinate system. */
    public static final float EM = 1000f;
    /** Baseline y coordinate inside the 1000-unit em. */
    public static final float BASELINE = 760f;

    /** One authored glyph: advance width and logical pen strokes. */
    public static final class Glyph {
        public final String key;
        public final float advance;
        private final float[][][] raw;
        public final float minX, maxX, minY, maxY;

        Glyph(String key, float advance, float[][][] strokes) {
            this.key = key;
            this.advance = advance;
            this.raw = new float[strokes.length][][];
            float lx = Float.MAX_VALUE, rx = -Float.MAX_VALUE;
            float ty = Float.MAX_VALUE, by = -Float.MAX_VALUE;
            for (int i = 0; i < strokes.length; i++) {
                float[][] stroke = strokes[i];
                raw[i] = new float[stroke.length][2];
                for (int j = 0; j < stroke.length; j++) {
                    float x = stroke[j][0];
                    float y = stroke[j][1];
                    raw[i][j][0] = x;
                    raw[i][j][1] = y;
                    if (x < lx) lx = x;
                    if (x > rx) rx = x;
                    if (y < ty) ty = y;
                    if (y > by) by = y;
                }
            }
            this.minX = lx == Float.MAX_VALUE ? 0f : lx;
            this.maxX = rx == -Float.MAX_VALUE ? 0f : rx;
            this.minY = ty == Float.MAX_VALUE ? 0f : ty;
            this.maxY = by == -Float.MAX_VALUE ? 0f : by;
        }

        public int strokeCount() {
            return raw.length;
        }

        /** Fresh copies of the logical strokes in writing order. */
        public List<List<Geom.Point>> strokes() {
            ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>(raw.length);
            for (float[][] stroke : raw) {
                ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(stroke.length);
                for (float[] p : stroke) pts.add(new Geom.Point(p[0], p[1]));
                if (pts.size() >= 2) out.add(pts);
            }
            return out;
        }
    }

    private static final Map<String, Glyph> GLYPHS = new HashMap<String, Glyph>();

    static {
        KalamFormulaData.registerAll();
        registerOverrides();
        // LaTeX command keys map onto the font-extracted Unicode/ASCII glyphs.
        alias("\\le", "\u2264");
        alias("\\leq", "\\le");
        alias("\\ge", "\u2265");
        alias("\\geq", "\\ge");
        alias("\\ne", "\u2260");
        alias("\\neq", "\\ne");
        alias("\\approx", "\u2248");
        alias("\\infty", "\u221e");
        alias("\\partial", "\u2202");
        alias("\\sum", "\u2211");
        alias("\\int", "\u222b");
        alias("\\times", "\u00d7");
        alias("\\div", "\u00f7");
        alias("\\pm", "\u00b1");
        alias("\\cdot", "\u00b7");
        alias("\\sqrt", "\u221a");
        alias("\\pi", "\u03c0");
        alias("\\Pi", "\u03a0");
        alias("\\{", "{");
        alias("\\}", "}");
        alias("\\rightarrow", "\\to");
        alias("\u00d7", "\\times");
        alias("\u00f7", "\\div");
        alias("\u00b1", "\\pm");
        alias("\u2213", "\\mp");
        alias("\u2264", "\\le");
        alias("\u2265", "\\ge");
        alias("\u2260", "\\ne");
        alias("\u2248", "\\approx");
        alias("\u2192", "\\to");
        alias("\u2190", "\\leftarrow");
        alias("\u221e", "\\infty");
        alias("\u2202", "\\partial");
        alias("\u00b7", "\\cdot");
        alias("\u221a", "\\sqrt");
        alias("\\varepsilon", "\\epsilon");
    }

    private HandwrittenMathGlyphs() {}

    /** Package-private so the generated Kalam data class can register glyphs. */
    static void add(String key, float advance, float[][]... strokes) {
        GLYPHS.put(key, new Glyph(key, advance, strokes));
    }

    private static void alias(String alias, String target) {
        Glyph g = GLYPHS.get(target);
        if (g != null) GLYPHS.put(alias, g);
    }

    private static void registerOverrides() {
        // All ordinary digits, Latin letters, operators, fences and
        // punctuation come from the Kalam-derived KalamFormulaData table.
        // Only symbols absent from Kalam (arrows, minus-plus) and Greek
        // letters (Kalam has no Greek except pi/Pi) are supplemented here.
        registerMissingSymbols();
        registerGreek();
    }

    private static void registerMissingSymbols() {
        // Kalam has no arrows and no minus-plus sign; these few symbols are
        // hand-authored in the same slanted gel-pen style.
        add("\\mp", 620f,
            new float[][]{{190, 430}, {320, 424}, {455, 420}, {610, 416}},
            new float[][]{{190, 655}, {320, 649}, {455, 645}, {610, 641}},
            new float[][]{{402, 555}, {400, 645}, {398, 735}, {396, 795}});
        add("\\to", 800f,
            new float[][]{{155, 565}, {280, 560}, {420, 556}, {570, 552}, {735, 548}},
            new float[][]{{610, 455}, {660, 485}, {705, 520}, {755, 552},
                {700, 588}, {655, 618}, {605, 650}});
        add("\\leftarrow", 800f,
            new float[][]{{765, 565}, {640, 560}, {500, 556}, {350, 552}, {175, 548}},
            new float[][]{{305, 455}, {255, 485}, {205, 520}, {160, 552},
                {210, 588}, {255, 618}, {305, 650}});
    }

    private static void registerGreek() {
        // Kalam has no Greek; all Greek commands are hand-authored in the same
        // slanted gel-pen style, matching the Kalam x-height/baseline.
        add("\\alpha", 580f, new float[][]{
            {535, 505}, {500, 468}, {445, 455}, {380, 478}, {325, 530},
            {295, 612}, {305, 695}, {355, 742}, {425, 748}, {490, 712},
            {530, 645}, {545, 560}, {540, 485}, {555, 560}, {580, 635},
            {615, 695}});
        add("\\beta", 540f, new float[][]{
            {355, 200}, {340, 280}, {330, 400}, {325, 540}, {325, 690},
            {335, 820}, {365, 905}, {410, 930}, {445, 895}, {445, 820},
            {415, 745}, {370, 690}, {340, 640}, {395, 605}, {465, 575},
            {505, 500}, {500, 395}, {465, 290}, {410, 225}, {355, 200}});
        add("\\gamma", 540f, new float[][]{
            {250, 428}, {268, 550}, {315, 665}, {375, 732}, {438, 702},
            {492, 612}, {538, 495}, {552, 428}, {545, 525}, {530, 635},
            {512, 750}, {492, 850}, {468, 915}});
        add("\\delta", 520f, new float[][]{
            {470, 205}, {410, 235}, {355, 305}, {325, 405}, {325, 525},
            {365, 650}, {430, 728}, {505, 742}, {560, 695}, {575, 605},
            {545, 505}, {485, 448}, {410, 432}, {345, 470}, {310, 538}});
        add("\\epsilon", 500f, new float[][]{
            {520, 478}, {470, 428}, {400, 415}, {330, 445}, {290, 510},
            {300, 565}, {355, 588}, {425, 584}, {470, 578}, {425, 608},
            {370, 652}, {345, 702}, {375, 732}, {440, 738}, {505, 718},
            {540, 678}});
        add("\\theta", 540f,
            new float[][]{
                {435, 195}, {355, 220}, {300, 310}, {270, 450}, {275, 590},
                {315, 700}, {385, 738}, {465, 735}, {530, 670}, {560, 550},
                {555, 400}, {520, 285}, {465, 215}, {435, 195}},
            new float[][]{{280, 480}, {400, 475}, {535, 470}});
        add("\\lambda", 540f,
            new float[][]{{520, 205}, {475, 300}, {425, 410}, {370, 525},
                {315, 640}, {260, 745}},
            new float[][]{{345, 525}, {405, 620}, {470, 705}, {520, 745}});
        add("\\mu", 560f, new float[][]{
            {290, 428}, {283, 545}, {277, 675}, {275, 795}, {282, 895},
            {298, 920}, {312, 845}, {318, 725}, {340, 605}, {385, 510},
            {445, 458}, {500, 452}, {535, 505}, {535, 630}, {510, 720},
            {475, 770}});
        add("\\rho", 540f, new float[][]{
            {315, 428}, {308, 560}, {302, 710}, {300, 850}, {305, 915},
            {318, 760}, {330, 640}, {370, 540}, {440, 478}, {510, 465},
            {555, 525}, {555, 625}, {510, 715}, {430, 748}, {350, 725},
            {310, 675}});
        add("\\sigma", 560f, new float[][]{
            {575, 450}, {520, 438}, {450, 432}, {380, 448}, {320, 495},
            {290, 575}, {300, 665}, {350, 730}, {420, 742}, {490, 718},
            {535, 660}, {545, 575}, {520, 490}, {470, 452}});
        add("\\tau", 520f,
            new float[][]{{215, 438}, {340, 431}, {475, 427}, {630, 424}},
            new float[][]{{420, 430}, {416, 540}, {410, 650}, {402, 740}});
        add("\\phi", 540f,
            new float[][]{
                {430, 425}, {350, 455}, {295, 540}, {300, 645}, {365, 725},
                {450, 735}, {530, 685}, {565, 590}, {545, 490}, {480, 435},
                {430, 425}},
            new float[][]{{415, 190}, {412, 345}, {408, 515}, {405, 695},
                {402, 850}, {400, 930}});
        add("\\chi", 520f,
            new float[][]{{255, 428}, {315, 518}, {385, 628}, {450, 750}, {505, 880}},
            new float[][]{{525, 428}, {470, 522}, {400, 638}, {330, 762}, {280, 860}});
        add("\\psi", 580f,
            new float[][]{
                {240, 428}, {242, 545}, {280, 655}, {350, 715}, {430, 710},
                {490, 650}, {515, 545}, {515, 428}},
            new float[][]{{390, 190}, {388, 395}, {386, 615}, {385, 790}, {388, 915}});
        add("\\omega", 640f, new float[][]{
            {225, 432}, {235, 545}, {280, 655}, {345, 712}, {405, 697},
            {438, 608}, {448, 490}, {465, 608}, {505, 697}, {570, 712},
            {625, 655}, {645, 545}, {645, 432}});
        add("\\Delta", 620f, new float[][]{
            {440, 200}, {380, 395}, {310, 595}, {265, 745}, {360, 740},
            {455, 737}, {550, 740}, {620, 743}, {560, 560}, {495, 370},
            {440, 200}});
        add("\\Gamma", 560f, new float[][]{
            {555, 200}, {470, 197}, {385, 195}, {305, 195}, {302, 375},
            {300, 555}, {300, 745}});
        add("\\Lambda", 620f,
            new float[][]{{255, 745}, {330, 530}, {400, 335}, {450, 205}},
            new float[][]{{450, 205}, {500, 355}, {555, 550}, {615, 745}});
        // Kalam has no U+03A0 (its cmap has no glyph; rendering falls back to
        // a .notdef box), so uppercase Pi is one of the few hand-supplemented
        // Greek letters: two slanted legs + top bar in the same pen style.
        add("\\Pi", 600f,
            new float[][]{{250, 212}, {400, 205}, {555, 202}},
            new float[][]{{282, 212}, {279, 390}, {276, 575}, {274, 745}},
            new float[][]{{540, 206}, {542, 390}, {545, 575}, {548, 745}});
        add("\\Sigma", 580f, new float[][]{
            {570, 210}, {460, 204}, {350, 200}, {268, 198}, {325, 330},
            {385, 460}, {430, 510}, {380, 615}, {320, 745}, {445, 740},
            {575, 737}});
        add("\\Phi", 580f,
            new float[][]{
                {430, 225}, {340, 275}, {295, 415}, {305, 560}, {375, 680},
                {465, 725}, {550, 680}, {585, 550}, {565, 390}, {500, 275},
                {430, 225}},
            new float[][]{{430, 185}, {430, 355}, {430, 535}, {430, 715}, {430, 780}});
        add("\\Omega", 660f, new float[][]{
            {220, 738}, {300, 733}, {355, 730}, {320, 640}, {285, 520},
            {295, 390}, {345, 280}, {410, 215}, {465, 198}, {520, 225},
            {570, 310}, {600, 430}, {600, 550}, {565, 660}, {520, 730},
            {585, 734}, {655, 738}});
    }

    private static String normalize(String key) {
        if (key == null || key.isEmpty()) return null;
        if (key.length() == 1 || key.startsWith("\\")) return key;
        return "\\" + key;
    }

    public static boolean has(String key) {
        String k = normalize(key);
        return k != null && GLYPHS.containsKey(k);
    }

    public static boolean has(char ch) {
        return GLYPHS.containsKey(String.valueOf(ch));
    }

    public static boolean hasCommand(String name) {
        return has(name);
    }

    public static Glyph glyph(String key) {
        String k = normalize(key);
        return k == null ? null : GLYPHS.get(k);
    }

    public static Glyph glyph(char ch) {
        return GLYPHS.get(String.valueOf(ch));
    }

    public static List<List<Geom.Point>> strokes(char ch) {
        Glyph g = glyph(ch);
        return g == null ? new ArrayList<List<Geom.Point>>() : g.strokes();
    }

    public static List<List<Geom.Point>> strokes(String key) {
        Glyph g = glyph(key);
        return g == null ? new ArrayList<List<Geom.Point>>() : g.strokes();
    }

    public static int logicalStrokeCount(char ch) {
        Glyph g = glyph(ch);
        return g == null ? 0 : g.strokeCount();
    }

    public static int logicalStrokeCount(String key) {
        Glyph g = glyph(key);
        return g == null ? 0 : g.strokeCount();
    }

    public static float advance(char ch) {
        Glyph g = glyph(ch);
        return g == null ? 0f : g.advance;
    }

    public static float advance(String key) {
        Glyph g = glyph(key);
        return g == null ? 0f : g.advance;
    }

    public static List<String> keys() {
        ArrayList<String> out = new ArrayList<String>(GLYPHS.keySet());
        java.util.Collections.sort(out);
        return out;
    }

    public static int glyphCount() {
        return GLYPHS.size();
    }
}
