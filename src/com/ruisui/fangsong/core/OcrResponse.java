package com.ruisui.fangsong.core;

/** Small IPC response envelope between Notes process and the :ocr process. */
public final class OcrResponse {
    public final int status;
    public final OcrResult result;
    public final String detail;

    public OcrResponse(int status, OcrResult result, String detail) {
        this.status = status;
        this.result = result;
        this.detail = detail == null ? "" : detail;
    }

    public static OcrResponse ok(OcrResult result) {
        return new OcrResponse(OcrProtocol.STATUS_OK, result, "");
    }

    public static OcrResponse failure(int status, String detail) {
        return new OcrResponse(status, null, detail);
    }

    public boolean isOk() {
        return status == OcrProtocol.STATUS_OK && result != null;
    }
}
