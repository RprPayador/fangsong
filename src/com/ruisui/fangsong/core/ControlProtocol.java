package com.ruisui.fangsong.core;

/** Shared control-plane protocol constants and allow-list. */
public final class ControlProtocol {
    private ControlProtocol() {}

    public static final String ACTION = "com.ruisui.fangsong.OP";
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
