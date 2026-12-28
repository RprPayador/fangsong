package com.ruisui.fangsong;

import android.content.Context;
import com.ruisui.fangsong.core.OcrProtocol;

/**
 * Runtime caller allow-list for the exported :ocr binder. The service cannot
 * use the module's signature permission because the Notes process is signed by
 * Samsung, not by the module key; instead every bind and every transaction
 * resolves the calling UID to its package names and only admits Samsung Notes
 * and the module's own package. No other app (including shell) is admitted.
 */
final class OcrAccessGuard {
    private OcrAccessGuard() {}

    static boolean isAllowedCaller(Context ctx, int callingUid) {
        if (ctx == null || callingUid <= 0) return false;
        try {
            String[] pkgs = ctx.getPackageManager().getPackagesForUid(callingUid);
            if (pkgs == null || pkgs.length == 0) return false;
            for (String pkg : pkgs) {
                if (OcrProtocol.HOST_PACKAGE.equals(pkg)
                        || OcrProtocol.MODULE_PACKAGE.equals(pkg)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
