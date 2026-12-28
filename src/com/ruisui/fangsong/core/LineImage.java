package com.ruisui.fangsong.core;

/** Bounded 8-bit grayscale line image (255 = paper, 0 = ink) plus render transform. */
public final class LineImage {
    public final int width;
    public final int height;
    public final byte[] gray;
    public final float sourceLeft;
    public final float sourceTop;
    public final float scale;
    public final float margin;
    /**
     * Effective canvas width in model space. CTC time steps span the padded
     * model input width, while the canvas is only `resized` wide inside it, so
     * a canvas pixel maps to `canvasWidth * padded / resized` model pixels.
     * Dividing by this keeps source coordinates comparable with CTC intervals
     * both with and without right-side padding.
     */
    public final float modelSpan;

    public LineImage(int width, int height, byte[] gray,
            float sourceLeft, float sourceTop, float scale, float margin) {
        if (width <= 0 || height <= 0 || width > OcrProtocol.MAX_IMAGE_WIDTH
                || height > OcrProtocol.MAX_IMAGE_HEIGHT) {
            throw new IllegalArgumentException("invalid line image size");
        }
        if (gray == null || gray.length != width * height
                || gray.length > OcrProtocol.MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("invalid line image payload");
        }
        if (!Geom.finite(sourceLeft) || !Geom.finite(sourceTop)
                || !Geom.finite(scale) || !Geom.finite(margin) || scale <= 0f) {
            throw new IllegalArgumentException("invalid line image transform");
        }
        this.width = width;
        this.height = height;
        this.gray = gray;
        this.sourceLeft = sourceLeft;
        this.sourceTop = sourceTop;
        this.scale = scale;
        this.margin = margin;
        int resized = OcrPreprocessor.resizedWidth(width, height);
        int padded = OcrPreprocessor.paddedWidth(resized);
        this.modelSpan = width * (padded / (float) resized);
    }

    /** Projects a source x coordinate into the model input's [0,1] width. */
    public float projectX(float sourceX) {
        if (!Geom.finite(sourceX) || !(modelSpan > 0f)) return Float.NaN;
        return (margin + (sourceX - sourceLeft) * scale) / modelSpan;
    }
}
