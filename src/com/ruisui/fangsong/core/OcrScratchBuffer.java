package com.ruisui.fangsong.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Pure-Java reusable scratch buffers for serial OCR inference.
 * Buffers grow on demand and are reused across consecutive recognitions to
 * avoid per-request large heap array allocations and non-direct FloatBuffer
 * copies in ONNX Runtime.
 */
public final class OcrScratchBuffer {
    private float[] horiz;
    private float[] ctcFrame;
    private FloatBuffer directInput;

    public float[] horiz(int needed) {
        if (needed <= 0) {
            throw new IllegalArgumentException("invalid horiz buffer size");
        }
        if (horiz == null || horiz.length < needed) {
            horiz = new float[needed];
        }
        return horiz;
    }

    public float[] ctcFrame(int needed) {
        if (needed <= 0) {
            throw new IllegalArgumentException("invalid ctc frame size");
        }
        if (ctcFrame == null || ctcFrame.length < needed) {
            ctcFrame = new float[needed];
        }
        return ctcFrame;
    }

    /**
     * Returns a native-order direct FloatBuffer with position=0 and
     * limit=needed, allocating a new direct ByteBuffer only when capacity
     * must grow.
     */
    public FloatBuffer directInput(int needed) {
        if (needed <= 0 || (long) needed * 4L > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("invalid direct input size");
        }
        if (directInput == null || directInput.capacity() < needed) {
            directInput = ByteBuffer.allocateDirect(needed * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer();
        }
        directInput.clear();
        directInput.limit(needed);
        return directInput;
    }

    /** Releases all reusable buffers when the engine is closed. */
    public void clear() {
        horiz = null;
        ctcFrame = null;
        directInput = null;
    }

    int horizCapacity() {
        return horiz == null ? 0 : horiz.length;
    }

    int ctcFrameCapacity() {
        return ctcFrame == null ? 0 : ctcFrame.length;
    }

    int directInputCapacity() {
        return directInput == null ? 0 : directInput.capacity();
    }
}
