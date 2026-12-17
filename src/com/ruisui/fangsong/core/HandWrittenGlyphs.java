package com.ruisui.fangsong.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-authored stroke-order centre lines for the five target characters
 * (手写转字体) plus the 八 / 中 regression samples.
 *
 * Each array element is ONE logical pen stroke, written in a 1000x900 glyph
 * cell with 3..11 control points, exactly like real handwriting order. This
 * replaces the font-skeleton fragments (手 had 13 fragments, 转 28) that made a
 * single logical stroke render as several disconnected pieces.
 *
 * Coordinates for 手写转字体 are transcribed from the accepted Ruihui
 * "手写转字体" reference samples (hand-authored centre lines, no font
 * outlines or skeleton splits). 八 / 中 are regression samples authored in
 * the same 1000x900 coordinate model; the Ruihui reference only contains
 * the five characters 手写转字体.
 */
public final class HandWrittenGlyphs {
    private static final String[] CHARS = {"手", "写", "转", "字", "体", "八", "中"};
    private static final float[][][][] STROKES = {
        // 手
        {
            {{680,150},{560,175},{430,210},{340,240}},
            {{300,370},{470,350},{620,330},{720,310}},
            {{140,560},{360,535},{650,500},{870,480}},
            {{510,220},{525,390},{545,650},{545,760},{520,835},{480,870},{390,820}},
        },
        // 写
        {
            {{270,180},{275,235},{260,285},{245,335}},
            {{330,240},{480,215},{690,195},{760,195},{790,220},{730,310}},
            {{400,430},{500,420},{610,405},{650,400}},
            {{420,300},{410,405},{400,520},{450,550},{650,525},{730,510},{760,540},{730,700},{710,780},{680,820},{560,790}},
            {{220,760},{360,740},{520,715},{680,690}},
        },
        // 转
        {
            {{150,300},{270,295},{390,280},{450,270}},
            {{300,150},{280,285},{245,420},{220,500},{300,495},{430,470}},
            {{320,360},{325,500},{325,650},{320,780}},
            {{120,700},{240,650},{350,605},{430,570}},
            {{520,350},{630,335},{760,310},{800,300}},
            {{470,520},{600,500},{780,475},{880,460}},
            {{620,160},{605,310},{580,480},{560,610},{660,605},{780,590},{800,610},{740,700},{680,780}},
            {{600,730},{650,785},{700,835},{720,850}},
        },
        // 字
        {
            {{470,130},{505,155},{540,190}},
            {{260,260},{250,310},{240,355},{230,400}},
            {{340,280},{500,255},{730,235},{790,230},{820,260},{750,350}},
            {{360,440},{480,420},{620,400},{650,390},{680,420},{620,475},{560,530}},
            {{540,520},{548,635},{550,770},{530,825},{500,850},{400,800}},
            {{200,650},{400,625},{650,600},{850,590}},
        },
        // 体
        {
            {{320,150},{285,230},{220,340},{150,450},{100,520}},
            {{240,370},{245,500},{248,660},{250,800}},
            {{360,380},{500,360},{700,330},{820,310}},
            {{580,110},{585,290},{590,480},{580,700},{570,860}},
            {{560,380},{530,455},{470,555},{390,645},{300,720}},
            {{630,390},{690,470},{770,565},{860,640},{940,700}},
            {{450,700},{540,690},{650,680},{720,670}},
        },
        // 八 (regression sample): 撇 + 捺, one continuous stroke each
        {
            {{500,220},{440,400},{370,620},{300,800}},
            {{560,260},{640,480},{720,680},{790,830}},
        },
        // 中 (regression sample): 口 三笔 + 中竖, one continuous stroke each
        {
            {{350,300},{345,450},{350,600}},
            {{350,300},{500,290},{650,295},{660,450},{655,600}},
            {{350,600},{500,595},{655,600}},
            {{500,140},{500,500},{500,880}},
        },
    };

    private HandWrittenGlyphs() {}

    public static boolean has(char ch) {
        return indexOf(ch) >= 0;
    }

    private static int indexOf(char ch) {
        for (int i = 0; i < CHARS.length; i++) {
            if (CHARS[i].charAt(0) == ch) return i;
        }
        return -1;
    }

    /**
     * Position used for the per-character rotation/offset of a hand candidate.
     * The reference styles define five entries for 手写转字体; the 八/中
     * regression samples reuse entry 0 so switching candidates never depends
     * on how many glyphs were converted earlier in the session.
     */
    public static int styleIndex(char ch) {
        int idx = indexOf(ch);
        return idx >= 0 && idx < 5 ? idx : 0;
    }

    /** One list per logical pen stroke, in writing order. */
    public static List<List<Geom.Point>> strokes(char ch) {
        int idx = indexOf(ch);
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        if (idx < 0) return out;
        for (float[][] stroke : STROKES[idx]) {
            ArrayList<Geom.Point> pts = new ArrayList<Geom.Point>(stroke.length);
            for (float[] p : stroke) pts.add(new Geom.Point(p[0], p[1]));
            if (pts.size() >= 2) out.add(pts);
        }
        return out;
    }

    public static int logicalStrokeCount(char ch) {
        int idx = indexOf(ch);
        return idx < 0 ? 0 : STROKES[idx].length;
    }

    /**
     * Sample used by the on-device / host regression: the five target
     * characters plus 八 / 中, each as its logical strokes.
     */
    public static List<List<Geom.Point>> sampleStrokes(String sample) {
        ArrayList<List<Geom.Point>> out = new ArrayList<List<Geom.Point>>();
        if (sample == null) return out;
        for (int i = 0; i < sample.length(); i++) {
            out.addAll(strokes(sample.charAt(i)));
        }
        return out;
    }

    public static String text() {
        StringBuilder sb = new StringBuilder();
        for (String c : CHARS) sb.append(c);
        return sb.toString();
    }
}
