package com.ruisui.fangsong.core;

/** Immutable description of one Samsung Notes stroke created by the module. */
public final class StrokeSpec {
    public final String penName;
    public final int color;
    public final float penSize;
    public final float[] xs;
    public final float[] ys;
    public final float[] pressures;
    public final int[] timestamps;

    public StrokeSpec(String penName, int color, float penSize,
            float[] xs, float[] ys, float[] pressures, int[] timestamps) {
        this(penName, color, penSize, xs, ys, pressures, timestamps, true);
    }

    /** 包内私有构造路径：调用方独占数组所有权时跳过防御性克隆。 */
    static StrokeSpec wrapOwned(String penName, int color, float penSize,
            float[] xs, float[] ys, float[] pressures, int[] timestamps) {
        return new StrokeSpec(penName, color, penSize, xs, ys, pressures, timestamps, false);
    }

    private StrokeSpec(String penName, int color, float penSize,
            float[] xs, float[] ys, float[] pressures, int[] timestamps, boolean copyArrays) {
        if (penName == null || penName.length() == 0) throw new IllegalArgumentException("penName");
        if (!Geom.finite(penSize) || penSize <= 0f || penSize > 100f) {
            throw new IllegalArgumentException("penSize");
        }
        if (xs == null || ys == null || pressures == null || timestamps == null) {
            throw new IllegalArgumentException("arrays");
        }
        int n = xs.length;
        if (n < 2 || ys.length != n || pressures.length != n || timestamps.length != n) {
            throw new IllegalArgumentException("array length");
        }
        for (int i = 0; i < n; i++) {
            if (!Geom.finite(xs[i]) || !Geom.finite(ys[i])
                    || Math.abs(xs[i]) > Geom.MAX_COORD || Math.abs(ys[i]) > Geom.MAX_COORD) {
                throw new IllegalArgumentException("point out of range");
            }
            if (!Geom.finite(pressures[i]) || pressures[i] < 0f || pressures[i] > 2f) {
                throw new IllegalArgumentException("pressure out of range");
            }
        }
        this.penName = penName;
        this.color = color;
        this.penSize = penSize;
        this.xs = copyArrays ? xs.clone() : xs;
        this.ys = copyArrays ? ys.clone() : ys;
        this.pressures = copyArrays ? pressures.clone() : pressures;
        this.timestamps = copyArrays ? timestamps.clone() : timestamps;
    }
}
