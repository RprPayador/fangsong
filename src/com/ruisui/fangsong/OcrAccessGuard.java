package com.ruisui.fangsong;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import com.ruisui.fangsong.core.FaultLogPolicy;
import com.ruisui.fangsong.core.OcrAccessPolicy;
import com.ruisui.fangsong.core.OcrProtocol;

/**
 * Runtime caller allow-list for the exported :ocr binder. The service cannot
 * use the module's signature permission because the Notes process is signed by
 * Samsung, not by the module key. Service.onBind() runs on the main Looper
 * outside a client Binder transaction (where Binder.getCallingUid() returns the
 * module's own UID), so OcrBinder.onTransact() is the sole effective UID
 * authorization boundary: every transaction resolves the calling UID (backed by
 * a bounded short-TTL cache) and only admits Samsung Notes and the module's own
 * package. No other app (including shell) is admitted, and rejection warning
 * logs are throttled per UID.
 */
final class OcrAccessGuard {
    private static final String TAG = "FangSong";
    private static final OcrAccessPolicy POLICY = new OcrAccessPolicy();
    private static final FaultLogPolicy LOOKUP_FAULT_LOG = new FaultLogPolicy();

    private OcrAccessGuard() {}

    static boolean isAllowedCaller(final Context ctx, int callingUid) {
        if (ctx == null || callingUid <= 0) return false;
        return POLICY.isAllowed(callingUid, SystemClock.elapsedRealtime(),
                new OcrAccessPolicy.UidLookup() {
                    @Override public Boolean lookup(int uid) {
                        return lookupCaller(ctx, uid);
                    }
                });
    }

    static boolean shouldLogRejection(int callingUid) {
        return POLICY.shouldLogRejection(callingUid, SystemClock.elapsedRealtime());
    }

    private static Boolean lookupCaller(Context ctx, int callingUid) {
        try {
            String[] pkgs = ctx.getPackageManager().getPackagesForUid(callingUid);
            if (pkgs == null || pkgs.length == 0) return Boolean.FALSE;
            for (String pkg : pkgs) {
                if (OcrProtocol.HOST_PACKAGE.equals(pkg)
                        || OcrProtocol.MODULE_PACKAGE.equals(pkg)) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        } catch (Throwable t) {
            if (LOOKUP_FAULT_LOG.shouldLog()) {
                Log.w(TAG, "ocr-ipc: PackageManager lookup failed uid=" + callingUid
                        + " err=" + FaultLogPolicy.safeExceptionName(t)
                        + " count=" + LOOKUP_FAULT_LOG.occurrences());
            }
            return null;
        }
    }
}
