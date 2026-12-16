package com.ruisui.fangsong.core;

/** Last-resort boundary guard for hook/timer/broadcast callbacks. */
public final class SafeCall {
    public interface Body {
        void run() throws Throwable;
    }

    private SafeCall() {}

    public static boolean run(Body body) {
        if (body == null) return false;
        try {
            body.run();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
