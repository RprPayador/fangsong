package com.ruisui.fangsong.core;

/**
 * Conversion entry mode exposed by the real Samsung Notes toolbar button and
 * the control protocol. Off preserves the previous auto-only behaviour; rect
 * and lasso arm area conversion for native Samsung selection results.
 */
public final class SelectionMode {
    public static final String OFF = "off";
    /**
     * Single "selection conversion on" switch: accepts both native rectangle
     * and lasso selection results, so the user does not have to match the
     * module mode with the native selection tool shape.
     */
    public static final String ON = "on";
    /** Legacy single-shape values kept for stored preferences/control page. */
    public static final String RECT = "rect";
    public static final String LASSO = "lasso";
    public static final String[] ALL = {OFF, ON, RECT, LASSO};

    public static final String TYPE_RECTANGLE = "SELECT_TYPE_RECTANGLE";
    public static final String TYPE_LASSO = "SELECT_TYPE_LASSO";

    // Values from the Samsung SDK SpenSettingSelectionInfo.type field applied
    // to the native writing view (WritingToolManager.setSelectionSettingInfo).
    public static final int SPEN_SETTING_TYPE_LASSO = 0;
    public static final int SPEN_SETTING_TYPE_RECT = 1;
    public static final int SPEN_SETTING_TYPE_CIRCLE = 2;
    public static final int SPEN_SETTING_TYPE_MAGIC_WAND = 3;
    public static final int SPEN_SETTING_TYPE_OBJECT = 4;

    private SelectionMode() {}

    public static boolean isKnownKey(String key) {
        return OFF.equals(key) || ON.equals(key) || RECT.equals(key) || LASSO.equals(key);
    }

    public static String byKey(String key) {
        return isKnownKey(key) ? key : OFF;
    }

    /** Legacy three-step cycle kept for stored-preference compatibility. */
    public static String next(String key) {
        if (RECT.equals(key)) return LASSO;
        if (LASSO.equals(key)) return OFF;
        return RECT;
    }

    /** Toolbar switch: one tap enables both shapes, next tap turns it off. */
    public static String toggle(String key) {
        return isAreaMode(key) ? OFF : ON;
    }

    public static boolean isAreaMode(String key) {
        return ON.equals(key) || RECT.equals(key) || LASSO.equals(key);
    }

    /**
     * Only a native selection result of the matching geometry type is accepted.
     * Any other selection type (circle, touch, object, text, unknown) is ignored.
     */
    /**
     * Maps the native selection tool setting type to the selection-result enum
     * name. Unknown values map to "" and are rejected by the policy.
     */
    public static String selectionTypeFromSpenSetting(int settingType) {
        switch (settingType) {
            case SPEN_SETTING_TYPE_LASSO: return TYPE_LASSO;
            case SPEN_SETTING_TYPE_RECT: return TYPE_RECTANGLE;
            case SPEN_SETTING_TYPE_CIRCLE: return "SELECT_TYPE_CIRCLE";
            case SPEN_SETTING_TYPE_MAGIC_WAND: return "SELECT_TYPE_MAGIC_WAND";
            case SPEN_SETTING_TYPE_OBJECT: return "SELECT_TYPE_OBJECT";
            default: return "";
        }
    }

    public static boolean matchesSelectionType(String modeKey, String selectionTypeName) {
        if (ON.equals(modeKey)) {
            return TYPE_RECTANGLE.equals(selectionTypeName)
                    || TYPE_LASSO.equals(selectionTypeName);
        }
        if (RECT.equals(modeKey)) return TYPE_RECTANGLE.equals(selectionTypeName);
        if (LASSO.equals(modeKey)) return TYPE_LASSO.equals(selectionTypeName);
        return false;
    }

    public static String label(String key) {
        if (ON.equals(key)) return "选区转换（矩形/套索）";
        if (RECT.equals(key)) return "仅矩形框选转换";
        if (LASSO.equals(key)) return "仅套索框选转换";
        return "关闭";
    }

    public static String shortLabel(String key) {
        if (ON.equals(key)) return "开";
        if (RECT.equals(key)) return "矩形";
        if (LASSO.equals(key)) return "套索";
        return "关";
    }
}
