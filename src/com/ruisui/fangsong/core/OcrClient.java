package com.ruisui.fangsong.core;

/** Narrow bridge the Notes process uses to ask the :ocr process for text and LM rescoring. */
public interface OcrClient {
    OcrResponse recognize(LineImage image, long timeoutMs);

    default OcrIpcCodec.RescoreResponse rescore(OcrIpcCodec.RescoreRequest request, long timeoutMs) {
        return OcrIpcCodec.RescoreResponse.failure(OcrProtocol.STATUS_UNAVAILABLE, "rescore-unsupported");
    }
}
