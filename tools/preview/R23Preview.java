import com.ruisui.fangsong.core.Geom;
import com.ruisui.fangsong.core.HandStyle;
import com.ruisui.fangsong.core.HandwrittenFormulaRenderer;
import com.ruisui.fangsong.core.InkStyle;
import com.ruisui.fangsong.core.StrokeSpec;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Offline JVM/AWT preview of the production HandwrittenFormulaRenderer output.
 * No Android device, no Samsung Notes, no mock stroke data: every drawn path is
 * a StrokeSpec returned by HandwrittenFormulaRenderer.render(...).
 */
public final class R23Preview {
    private static final int W = 1600;
    private static final int H = 1320;
    private static final int LEFT = 110;
    private static final int RIGHT = W - 90;

    private static final class Sample {
        final String label;
        final String latex;
        final int top;
        final int height;
        final float pen;

        Sample(String label, String latex, int top, int height, float pen) {
            this.label = label;
            this.latex = latex;
            this.top = top;
            this.height = height;
            this.pen = pen;
        }
    }

    public static void main(String[] args) throws Exception {
        String outPath = args.length > 0 ? args[0] : "evidence/v118/r23-preview.png";
        List<Sample> samples = new ArrayList<Sample>();
        samples.add(new Sample("y=1", "y=1", 120, 150, 8f));
        samples.add(new Sample("y=1/x", "y=1/x", 310, 150, 8f));
        samples.add(new Sample("\\frac{y}{1}", "\\frac{y}{1}", 500, 150, 8f));
        samples.add(new Sample("\\sin x+\\cos y", "\\sin x+\\cos y", 690, 150, 8f));
        samples.add(new Sample("\\sqrt{x^2+1}", "\\sqrt{x^2+1}", 880, 150, 8f));
        samples.add(new Sample("large y=1", "y=1", 1070, 200, 11f));

        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(new Color(0xFAFAF7));
        g.fillRect(0, 0, W, H);

        g.setColor(new Color(0x1C2430));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
        g.drawString("r23 handwritten formula preview", LEFT, 56);
        g.setColor(new Color(0x5A6572));
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        g.drawString("Actual HandwrittenFormulaRenderer StrokeSpec output, rendered offline with JVM/AWT",
                LEFT, 84);

        StringBuilder log = new StringBuilder();
        log.append("preview=").append(outPath).append('\n');
        int y = 100;
        for (int i = 0; i < samples.size(); i++) {
            Sample s = samples.get(i);
            Geom.Box card = new Geom.Box(LEFT - 18f, s.top - 14f, RIGHT + 18f, s.top + s.height + 14f);
            // Draw a light card outline and a label gutter.
            g.setColor(new Color(0xE3E7EC));
            g.fillRoundRect((int) card.left, (int) card.top,
                    (int) card.width(), (int) card.height(), 18, 18);
            g.setColor(new Color(0xFFFFFF));
            g.fillRoundRect((int) card.left + 2, (int) card.top + 2,
                    (int) card.width() - 4, (int) card.height() - 4, 16, 16);

            g.setColor(new Color(0x334155));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            g.drawString(s.label, LEFT + 6, s.top + 22);
            g.setColor(new Color(0x94A3B8));
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            g.drawString("latex: " + s.latex, LEFT + 6, s.top + s.height - 8);

            Geom.Box box = new Geom.Box(LEFT + 210f, s.top + 4f,
                    RIGHT - 20f, s.top + s.height - 4f);
            // Explicit bound is the drawable box so nothing can clip outside.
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
            for (StrokeSpec spec : result.specs) {
                points += spec.xs.length;
                Path2D.Float path = new Path2D.Float();
                for (int k = 0; k < spec.xs.length; k++) {
                    float px = spec.xs[k];
                    float py = spec.ys[k];
                    if (k == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                    if (px < minX) minX = px;
                    if (px > maxX) maxX = px;
                    if (py < minY) minY = py;
                    if (py > maxY) maxY = py;
                }
                g.setColor(new Color(spec.color, true));
                g.setStroke(new BasicStroke(Math.max(1.5f, spec.penSize),
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(path);
            }
            log.append("sample=").append(s.latex)
                    .append(" ok=true strokes=").append(result.strokeCount())
                    .append(" points=").append(points)
                    .append(" bbox=").append(Math.round(minX)).append(',')
                    .append(Math.round(minY)).append('-')
                    .append(Math.round(maxX)).append(',').append(Math.round(maxY))
                    .append('\n');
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
}
