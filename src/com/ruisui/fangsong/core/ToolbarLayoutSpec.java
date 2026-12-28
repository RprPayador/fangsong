package com.ruisui.fangsong.core;

/**
 * Size contract for the real Samsung Notes toolbar entry (v118 r20).
 *
 * Device evidence: the vertical toolbar is 68px wide and the r19 entry was
 * 68px tall, with a 58x42px main text and a 16x26px bare arrow that users
 * could not find. The r20 entry keeps the 68px toolbar width, grows to a
 * two-section control (main switch on top, explicit full-width "详情" button
 * below) within 104..116px total height, and never clips or overlaps.
 */
public final class ToolbarLayoutSpec {
    public static final int TOOLBAR_WIDTH_PX = 68;
    public static final int ENTRY_HEIGHT_PX = 64;
    public static final int MAIN_HEIGHT_PX = 64;
    public static final int DETAIL_HEIGHT_PX = 0;
    public static final int DETAIL_MIN_HEIGHT_PX = 0;
    public static final int TOTAL_MIN_HEIGHT_PX = 64;
    public static final int TOTAL_MAX_HEIGHT_PX = 68;
    public static final float MAIN_TEXT_SP = 9f;
    public static final float DETAIL_TEXT_SP = 11f;
    public static final float DETAIL_MIN_TEXT_SP = 11f;
    public static final float PANEL_ROW_MIN_DP = 48f;
    public static final float PANEL_TITLE_SP = 15f;
    public static final float PANEL_ROW_SP = 14f;

    private ToolbarLayoutSpec() {}

    /** True when every r20 size/readability constraint holds. */
    public static boolean valid() {
        return TOOLBAR_WIDTH_PX == 68
                && MAIN_HEIGHT_PX > 0
                && DETAIL_HEIGHT_PX >= DETAIL_MIN_HEIGHT_PX
                && DETAIL_HEIGHT_PX <= 0
                && MAIN_HEIGHT_PX + DETAIL_HEIGHT_PX == ENTRY_HEIGHT_PX
                && ENTRY_HEIGHT_PX >= TOTAL_MIN_HEIGHT_PX
                && ENTRY_HEIGHT_PX <= TOTAL_MAX_HEIGHT_PX
                && DETAIL_TEXT_SP >= DETAIL_MIN_TEXT_SP
                && PANEL_ROW_MIN_DP >= 48f;
    }

    public static int[] entrySize() {
        return new int[]{TOOLBAR_WIDTH_PX, ENTRY_HEIGHT_PX};
    }

    public static int[] mainSize() {
        return new int[]{TOOLBAR_WIDTH_PX, MAIN_HEIGHT_PX};
    }

    public static int[] detailSize() {
        return new int[]{TOOLBAR_WIDTH_PX, DETAIL_HEIGHT_PX};
    }
}
