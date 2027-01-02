package com.ruisui.fangsong.core;

/**
 * Persistent conversion settings behind the real Samsung Notes toolbar entry.
 *
 * The entry is a master switch for the whole conversion feature; the detail
 * panel exposes the individual features. Rectangle/lasso is a selection
 * preference, not the master state, and it never changes the master switch.
 */
public final class ConversionSettings {
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_AUTO = "auto";
    public static final String KEY_FORMULA = "formula";
    public static final String KEY_SELECTION = "selectionEnabled";
    public static final String KEY_PREFERRED = "preferredSelection";

    public static final String TOOL_RECT = "rect";
    public static final String TOOL_LASSO = "lasso";
    public static final String PANEL_TITLE = "仿宋转换设置";

    public boolean enabled = true;
    public boolean auto = false;
    public boolean formula = false;
    public boolean selection = false;
    /** Preferred native selection tool used by the selection feature. */
    public String preferred = TOOL_RECT;

    public ConversionSettings() {}

    public static String byTool(String key) {
        return TOOL_LASSO.equals(key) ? TOOL_LASSO : TOOL_RECT;
    }

    /** Master switch label shown on the toolbar entry (clear on/off state). */
    public String masterLabel() {
        return "仿宋 " + (enabled ? "开" : "关");
    }

    /** Accessibility description of the main switch region. */
    public String mainDescription() {
        return "仿宋转换：" + (enabled ? "开" : "关") + "，点击切换";
    }

    /** Accessibility description of the whole entry. */
    public String description() {
        return mainDescription() + "；" + detailDescription();
    }

    /** Explicit detail button label (never a bare arrow). */
    public String detailLabel() {
        return "详情 ▾";
    }

    /** Accessibility description of the detail region. */
    public String detailDescription() {
        return "展开仿宋转换详情";
    }

    /** Detail panel rows in display order: key + current value + label. */
    public String[][] panelRows() {
        return new String[][]{
                {KEY_ENABLED, enabled ? "on" : "off", "总开关"},
                {KEY_AUTO, auto ? "on" : "off", "自动停笔转换"},
                {KEY_FORMULA, formula ? "on" : "off", "公式转换"},
                {KEY_SELECTION, selection ? "on" : "off", "选区转换"},
                {KEY_PREFERRED, preferred, "选区方式（矩形/套索）"},
        };
    }

    /** Explicit display text for one panel row, with on/off or bullet marks. */
    public String panelRowText(String key) {
        if (KEY_ENABLED.equals(key)) return "总开关：" + (enabled ? "开" : "关");
        if (KEY_AUTO.equals(key)) return "自动停笔转换：" + (auto ? "开" : "关");
        if (KEY_FORMULA.equals(key)) return "公式转换：" + (formula ? "开" : "关");
        if (KEY_SELECTION.equals(key)) return "选区转换：" + (selection ? "开" : "关");
        if (KEY_PREFERRED.equals(key)) {
            boolean rect = TOOL_RECT.equals(preferred);
            return "选区方式：" + (rect ? "●" : "○") + " 矩形  "
                    + (rect ? "○" : "●") + " 套索";
        }
        return "";
    }

    /** Display text of the five panel rows in display order. */
    public String[] panelRowTexts() {
        String[][] rows = panelRows();
        String[] out = new String[rows.length];
        for (int i = 0; i < rows.length; i++) out[i] = panelRowText(rows[i][0]);
        return out;
    }

    /**
     * Applies one panel change. Returns true when the value actually changed.
     * Unknown keys or values leave the settings untouched.
     */
    public boolean apply(String key, String value) {
        if (key == null || value == null) return false;
        if (KEY_ENABLED.equals(key)) return setEnabled(parse(value));
        if (KEY_AUTO.equals(key)) return setAuto(parse(value));
        if (KEY_FORMULA.equals(key)) return setFormula(parse(value));
        if (KEY_SELECTION.equals(key)) return setSelection(parse(value));
        if (KEY_PREFERRED.equals(key)) return setPreferred(value);
        return false;
    }

    public boolean setEnabled(boolean v) {
        if (enabled == v) return false;
        enabled = v;
        return true;
    }

    public boolean setAuto(boolean v) {
        if (auto == v) return false;
        auto = v;
        return true;
    }

    public boolean setFormula(boolean v) {
        if (formula == v) return false;
        formula = v;
        return true;
    }

    public boolean setSelection(boolean v) {
        if (selection == v) return false;
        selection = v;
        return true;
    }

    public boolean setPreferred(String tool) {
        if (!TOOL_RECT.equals(tool) && !TOOL_LASSO.equals(tool)) return false;
        if (preferred.equals(tool)) return false;
        preferred = tool;
        return true;
    }

    /**
     * The area-selection mode key derived from these settings. The selection
     * feature accepts both native rectangle and lasso results when enabled; the
     * preferred tool only records which one the user wants to use.
     */
    public String selectionModeKey() {
        if (!enabled || !selection) return SelectionMode.OFF;
        return SelectionMode.ON;
    }

    /** True when conversion work (auto or selection) is allowed at all. */
    public boolean conversionAllowed() {
        return enabled;
    }

    /** Runtime auto conversion preference gated by the master switch. */
    public boolean runtimeAutoEnabled() {
        return enabled && auto;
    }

    /** Runtime formula conversion preference gated by the master switch. */
    public boolean runtimeFormulaEnabled() {
        return enabled && formula;
    }

    /**
     * Reconciles cold-start preferences where explicit area selection is saved
     * active ({@code selectionEnabled=true} and {@code selectionMode != off})
     * alongside a stale {@code enabled=false} (for example when {@code auto=false}
     * or after {@code OP_SELECTION_MODE}). Genuine master-off persists
     * {@code selectionMode="off"} and therefore stays off.
     */
    public boolean resolveColdStartActiveSelection(String persistedSelectionMode) {
        return !enabled && selection && SelectionMode.isAreaMode(persistedSelectionMode);
    }

    /**
     * True when pen-up automatic conversion may run. Having selection
     * conversion enabled alongside auto conversion must NOT suppress direct
     * handwriting conversion; only master-off, auto-off, or an in-flight
     * selection settlement pauses it.
     */
    public boolean shouldRunAutoConversion(boolean selectionSettlementInFlight) {
        return enabled && auto && !selectionSettlementInFlight;
    }

    /**
     * Policy for pushing Samsung Notes' native selection tool setting.
     * Only runs when the user explicitly picks rect/lasso in the detail panel
     * or explicitly switches selection conversion from off to on while enabled.
     * Master, auto, formula, or init updates must never hijack the active pen.
     */
    public static boolean shouldApplyPreferredSelectionTool(String reason, boolean allowed,
            boolean previousSelection, boolean currentSelection) {
        if ("panel-preferred".equals(reason)) return true;
        if (("panel-" + KEY_SELECTION).equals(reason)) {
            return allowed && !previousSelection && currentSelection;
        }
        return false;
    }

    private static boolean parse(String value) {
        return "on".equals(value) || "true".equals(value) || "1".equals(value);
    }
}
