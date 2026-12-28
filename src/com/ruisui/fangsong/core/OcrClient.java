package com.ruisui.fangsong.core;

/** Narrow bridge the Notes process uses to ask the :ocr process for text. */
public interface OcrClient {
    OcrResponse recognize(LineImage image, long timeoutMs);
}
