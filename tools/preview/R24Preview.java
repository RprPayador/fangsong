import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.HandwrittenFormulaRenderer;
import com.ruisui.fangsong.core.HandwrittenMathGlyphs;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.StrokeSpec;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Offline JVM/AWT preview of the production HandwrittenFormulaRenderer output.
 *
 * Every drawn stroke is the real StrokeSpec returned by
 * HandwrittenFormulaRenderer.render(...). Width is NOT a constant BasicStroke:
 * each dense centre-line sample is drawn with radius
 * spec.penSize * spec.pressures[k] / 2 (plus the offset outline polygon), so
 * the preview shows the formula-specific entry/exit taper and direction-aware
 * pen-pressure variation exactly as Notes receives it.
 */
public final class R24Preview {
    private static final int W = 1700;
    private static final int H = 2550;
    private static final int LEFT = 110;
    private static final int RIGHT = W - 90;

    private static final class Sample {
        final String label;
        final String latex;
        final int height;
        final float pen;
        final boolean wide;

        Sample(String label, String latex, int height, float pen, boolean wide) {
            this.label = label;
            this.latex = latex;
            this.height = height;
            this.pen = pen;
            this.wide = wide;
        }
    }

    public static void main(String[] args) throws Exception {
        String outPath = args.length > 0 ? args[0] : "evidence/v118/r24-preview.png";
        List<Sample> samples = new ArrayList<Sample>();
        samples.add(new Sample("y=1", "y=1", 150, 8f, false));
        samples.add(new Sample("y=1/x", "y=1/x", 150, 8f, false));
        samples.add(new Sample("\\frac{y}{1}", "\\frac{y}{1}", 165, 8f, false));
        samples.add(new Sample("\\sin x+\\cos y", "\\sin x+\\cos y", 155, 8f, false));
        samples.add(new Sample("\\sqrt{x^2+1}", "\\sqrt{x^2+1}", 155, 8f, false));
        samples.add(new Sample("\\lim_{x\\to 0}\\frac{\\sin x}{x}=1",
                "\\lim_{x\\to 0}\\frac{\\sin x}{x}=1", 205, 8f, false));
        samples.add(new Sample("\\alpha+\\beta\\le\\gamma",
                "\\alpha+\\beta\\le\\gamma", 155, 8f, false));
        samples.add(new Sample("0123456789", "0123456789", 150, 8f, true));
        samples.add(new Sample("abcdefghijklmnopqrstuvwxyz",
                "abcdefghijklmnopqrstuvwxyz", 185, 8f, true));
        samples.add(new Sample("ABCDEFGHIJKLMNOPQRSTUVWXYZ",
                "ABCDEFGHIJKLMNOPQRSTUVWXYZ", 185, 8f, true));
        samples.add(new Sample("note-scale (~2x line height) \\sin x+\\cos y",
                "\\sin x+\\cos y", 300, 14f, false));

        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(new Color(0xFAFAF7));
        g.fillRect(0, 0, W, H);

        g.setColor(new Color(0x1C2430));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
        g.drawString("r24 natural handwritten formula preview", LEFT, 56);
        g.setColor(new Color(0x5A6572));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        g.drawString("Actual HandwrittenFormulaRenderer StrokeSpec output; variable per-point width from pressures (no BasicStroke)",
                LEFT, 84);

        StringBuilder log = new StringBuilder();
        log.append("preview=").append(outPath).append('\n');
        log.append("width_mode=pressure_variable_radius_no_basicstroke\n");
        log.append("glyphs=").append(HandwrittenMathGlyphs.glyphCount()).append('\n');
        String[] layoutKeys = {"1", "i", "a", "0", "m", "x", "y", "+", "=",
                "\\le", "\\frac{y}{1}", "\\sqrt{x^2+1}", "\\sin",
                "\\sin x+\\cos y", "y=1", "y=1/x"};
        for (String key : layoutKeys) {
            HandwrittenFormulaRenderer.Layout l = HandwrittenFormulaRenderer.layout(key);
            if (l == null) {
                log.append("layout=").append(key).append(" null\n");
            } else {
                log.append(String.format(java.util.Locale.ROOT,
                        "layout=%s adv=%.4f ink=%.4f minX=%.4f maxX=%.4f strokes=%d%n",
                        key, l.advance, l.inkWidth(), l.minX, l.maxX, l.strokeCount()));
            }
        }
        int top = 104;
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            int cardTop = top;
            int cardBottom = cardTop + s.height + 28;
            Geom.Box card = new Geom.Box(LEFT - 18f, cardTop, RIGHT + 18f, cardBottom);
            g.setColor(new Color(0xE3E7EC));
            g.fillRoundRect((int) card.left, (int) card.top,
                    (int) card.width(), (int) card.height(), 18, 18);
            g.setColor(new Color(0xFFFFFF));
            g.fillRoundRect((int) card.left + 2, (int) card.top + 2,
                    (int) card.width() - 4, (int) card.height() - 4, 16, 16);

            g.setColor(new Color(0x334155));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            Geom.Box box;
            if (s.wide) {
                g.drawString(s.label, LEFT + 6, cardTop + 24);
                g.setColor(new Color(0x94A3B8));
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                g.drawString("latex: " + s.latex, LEFT + 6, cardBottom - 10);
                box = new Geom.Box(LEFT + 30f, cardTop + 34f,
                        RIGHT - 20f, cardBottom - 20f);
            } else {
                g.drawString(s.label, LEFT + 6, cardTop + 24);
                g.setColor(new Color(0x94A3B8));
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                g.drawString("latex: " + s.latex, LEFT + 6, cardBottom - 10);
                box = new Geom.Box(LEFT + 210f, cardTop + 12f,
                        RIGHT - 20f, cardBottom - 12f);
            }
            Geom.Box bound = new Geom.Box(box.left, box.top, box.right, box.bottom);
            HandwrittenFormulaRenderer.Result result = HandwrittenFormulaRenderer.render(
                    s.latex, box, bound, 0xFF16202E, s.pen,
                    InkStyle.STANDARD, HandStyle.REGULAR);
            if (!result.ok()) {
                throw new IllegalStateException("sample failed: " + s.latex + " category=" + result.category);
            }
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            int points = 0;
            float pMin = Float.MAX_VALUE, pMax = -Float.MAX_VALUE, pSum = 0f;
            float wMin = Float.MAX_VALUE, wMax = -Float.MAX_VALUE, wSum = 0f;
            float maxWidthJump = 0f;
            for (StrokeSpec spec : result.specs) {
                points += spec.xs.length;
                drawVariableStroke(g, spec, new Color(spec.color, true));
                for (int k = 0; k < spec.xs.length; k++) {
                    float px = spec.xs[k];
                    float py = spec.ys[k];
                    if (px < minX) minX = px;
                    if (px > maxX) maxX = px;
                    if (py < minY) minY = py;
                    if (py > maxY) maxY = py;
                    float pr = spec.pressures[k];
                    float width = spec.penSize * pr;
                    if (pr < pMin) pMin = pr;
                    if (pr > pMax) pMax = pr;
                    pSum += pr;
                    if (width < wMin) wMin = width;
                    if (width > wMax) wMax = width;
                    wSum += width;
                    if (k > 0) {
                        float prev = spec.penSize * spec.pressures[k - 1];
                        maxWidthJump = Math.max(maxWidthJump, Math.abs(width - prev));
                    }
                }
            }
            log.append("sample=").append(s.latex)
                    .append(" ok=true strokes=").append(result.strokeCount())
                    .append(" points=").append(points)
                    .append(" bbox=").append(Math.round(minX)).append(',')
                    .append(Math.round(minY)).append('-')
                    .append(Math.round(maxX)).append(',').append(Math.round(maxY))
                    .append(String.format(" pressure=%.3f/%.3f/%.3f", pMin, pSum / points, pMax))
                    .append(String.format(" width=%.2f/%.2f/%.2f", wMin, wSum / points, wMax))
                    .append(String.format(" maxWidthJump=%.3f", maxWidthJump))
                    .append(" pen=").append(s.pen)
                    .append(" height=").append(s.height)
                    .append('\n');
            top = cardBottom + 12;
        }
        g.dispose();
        File out = new File(outPath);
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        ImageIO.write(image, "png", out);
        log.append("size=").append(W).append('x').append(H).append('\n');
        log.append("bytes=").append(out.length()).append('\n');
        System.out.print(log);
    }

    /**
     * Fills the real variable-width pen footprint: a polygon offset by each
     * point's pressure-derived half width, unioned with round pen disks at
     * every dense sample so joins/caps stay smooth.
     */
    private static void drawVariableStroke(Graphics2D g, StrokeSpec spec, Color color) {
        int n = spec.xs.length;
        if (n < 2) return;
        float[] hw = new float[n];
        for (int k = 0; k < n; k++) {
            float width = spec.penSize * spec.pressures[k];
            hw[k] = Math.max(0.35f, width * 0.5f);
        }
        float[] lx = new float[n], ly = new float[n];
        float[] rx = new float[n], ry = new float[n];
        for (int k = 0; k < n; k++) {
            int prev = Math.max(0, k - 1);
            int next = Math.min(n - 1, k + 1);
            float dx = spec.xs[next] - spec.xs[prev];
            float dy = spec.ys[next] - spec.ys[prev];
            float len = (float) Math.hypot(dx, dy);
            if (len < 1e-5f) { dx = 1f; dy = 0f; len = 1f; }
            float nx = -dy / len;
            float ny = dx / len;
            lx[k] = spec.xs[k] + nx * hw[k];
            ly[k] = spec.ys[k] + ny * hw[k];
            rx[k] = spec.xs[k] - nx * hw[k];
            ry[k] = spec.ys[k] - ny * hw[k];
        }
        Path2D.Float path = new Path2D.Float();
        path.moveTo(lx[0], ly[0]);
        for (int k = 1; k < n; k++) path.lineTo(lx[k], ly[k]);
        for (int k = n - 1; k >= 0; k--) path.lineTo(rx[k], ry[k]);
        path.closePath();
        g.setColor(color);
        g.fill(path);
        for (int k = 0; k < n; k++) {
            float r = hw[k];
            g.fill(new Ellipse2D.Float(spec.xs[k] - r, spec.ys[k] - r, 2f * r, 2f * r));
        }
    }
}
