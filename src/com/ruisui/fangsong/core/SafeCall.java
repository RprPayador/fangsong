package com.ruisui.fangsong.core;

/** Last-resort boundary guard for hook/timer/broadcast/UI callbacks. */
public final class SafeCall {
    public interface Body {
        void run() throws Throwable;
    }

    public interface ErrorHandler {
        void onError(String tag, Throwable t);
    }

    private SafeCall() {}

    public static boolean run(Body body) {
        return run(null, null, body);
    }

    public static boolean run(String tag, ErrorHandler onError, Body body) {
        if (body == null) return false;
        try {
            body.run();
            return true;
        } catch (Throwable t) {
            if (onError != null) {
                try {
                    onError.onError(tag, t);
                } catch (Throwable ignored) {}
            }
            return false;
        }
    }
}
