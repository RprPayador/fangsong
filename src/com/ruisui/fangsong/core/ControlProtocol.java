package com.ruisui.fangsong.core;

/** Shared control-plane protocol constants and allow-list. */
public final class ControlProtocol {
    private ControlProtocol() {}

    public static final String ACTION = "com.ruisui.fangsong.OP";

    /** Samsung Notes package and its normal note-list home activity. */
    public static final String NOTES_PACKAGE = "com.samsung.android.app.notes";
    public static final String NOTES_HOME_ACTIVITY =
            "com.samsung.android.app.notes.memolist.MemoListActivity";
    /**
     * Signature-level permission declared by this module. The Notes-process
     * receiver uses it as its broadcasterPermission; only the same-signature
     * module app (ControlActivity) is granted it.
     */
    public static final String PERMISSION = "com.ruisui.fangsong.permission.CONTROL";

    public static final String OP_STATUS = "status";
    public static final String OP_ON = "on";
    public static final String OP_OFF = "off";
    public static final String OP_UNDO = "undo";

    public static final String EXTRA_OP = "op";
    public static final String EXTRA_AUTO = "auto";
    public static final String EXTRA_UNDO_RESULT = "undoResult";
    public static final int RESULT_HANDLED = 1;

    public static final String UNDO_OK = "ok";
    public static final String UNDO_NONE = "none";
    public static final String UNDO_FAILED = "failed";

    private static final String[] ALLOWED_OPS = {OP_STATUS, OP_ON, OP_OFF, OP_UNDO};

    public static boolean isAllowedOp(String op) {
        if (op == null) return false;
        for (String allowed : ALLOWED_OPS) {
            if (allowed.equals(op)) return true;
        }
        return false;
    }

    public static boolean isControlPermission(String permission) {
        return PERMISSION.equals(permission);
    }
}
