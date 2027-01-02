package com.ruisui.fangsong.core;

/**
 * Shared constants for the in-app offline OCR process (:ocr) and the Notes
 * process client. Pure Java so both the service and host tests can use it.
 * No network endpoint or remote recognition is referenced anywhere.
 */
public final class OcrProtocol {
    private OcrProtocol() {}

    /** Package that runs the module hook; only this caller (besides self) may use :ocr. */
    public static final String HOST_PACKAGE = "com.samsung.android.app.notes";
    public static final String MODULE_PACKAGE = "com.ruisui.fangsong";
    public static final String SERVICE_CLASS = "com.ruisui.fangsong.OcrService";
    public static final String DESCRIPTOR = "com.ruisui.fangsong.ocr.IOcr";

    public static final int TRANSACTION_RECOGNIZE = 1;
    public static final int TRANSACTION_WARMUP = 2;
    public static final int TRANSACTION_PING = 3;
    public static final int TRANSACTION_RESCORE_LM = 4;

    public static final int MAX_LM_CANDIDATES_PER_POS = 8;
    public static final int MAX_LM_PAGE_TERMS = 64;
    public static final int MAX_LM_TERM_CHARS = 16;
    public static final int MAX_LM_SEQ_LEN = 128;
    public static final int MAX_LM_AMBIGUOUS_POSITIONS = 8;
    public static final int MAX_MAIN_THREAD_LM_AMBIGUOUS_POSITIONS = 2;
    public static final int MIN_LM_REMAINING_BUDGET_MS = 45;

    public static final int STATUS_OK = 1;
    public static final int STATUS_UNAVAILABLE = 2;
    public static final int STATUS_TIMEOUT = 3;
    public static final int STATUS_BUSY = 4;
    public static final int STATUS_BAD_INPUT = 5;
    public static final int STATUS_ERROR = 6;

    /** Maximum caller wait in Notes process (worker thread). */
    public static final int REQUEST_TIMEOUT_MS = 800;
    /**
     * Conversion runs on the Notes main thread, where a long wait would stall
     * the UI and could starve the bindService callback that also needs that
     * thread. On the main thread the wait budget is therefore much smaller and
     * a request is skipped outright when the service is not already connected.
     * 200ms is still bounded well below any ANR limit and covers a measured
     * 105ms three-character inference on this device when prefetch missed.
     */
    public static final int MAIN_THREAD_WAIT_MS = 200;
    public static final int WARMUP_TIMEOUT_MS = 5000;
    /** 跨进程绑定 :ocr 服务的超时阈值（毫秒），超时后允许回收旧连接并重新绑定。 */
    public static final int BIND_TIMEOUT_MS = 5000;

    /** Bounded line image carried over Binder. */
    public static final int MAX_IMAGE_WIDTH = 2048;
    public static final int MAX_IMAGE_HEIGHT = 160;
    public static final int MAX_IMAGE_BYTES = MAX_IMAGE_WIDTH * MAX_IMAGE_HEIGHT;
    public static final int MAX_TEXT_CHARS = 128;
    /** Shared upper bound on CTC output time steps across engine and decoder. */
    public static final int MAX_TIME_STEPS = 4096;

    /**
     * Shared line rendering parameters. These match the ink-cropped geometry the
     * offline sample evaluation used: the inked bbox fills the target height and
     * only a thin margin surrounds it. Extra padding measurably cost accuracy
     * (real "卢玉倩" 0.98 -> 0.668), so it is deliberately small.
     */
    public static final float TARGET_INK_HEIGHT = 100f;
    public static final int LINE_MARGIN = 6;
    public static final int LINE_HEIGHT = (int) TARGET_INK_HEIGHT + 2 * LINE_MARGIN;
    /** Model input width is padded (white) up to a multiple of this. */
    public static final int INPUT_WIDTH_PAD = 32;
    /** Soft cap on the per-character IPC payload (mirrors MAX_TEXT_CHARS). */
    public static final int MAX_CHAR_MARGIN = MAX_TEXT_CHARS;
    public static final float PEN_WIDTH = 4.8f;
    public static final int MAX_RENDER_STROKES = 160;
    public static final int MAX_RENDER_POINTS = 24000;

    /** PP-OCRv5 Mobile rec model + CTC dictionary metadata (verified before load). */
    public static final String MODEL_ASSET = "ocr/ppocrv5_mobile_rec.onnx";
    public static final String DICT_ASSET = "ocr/ppocrv5_dict.txt";
    public static final String MODEL_VERSION = "PP-OCRv5_mobile_rec_onnx";
    public static final String MODEL_SHA256 =
            "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092";
    public static final long MODEL_BYTES = 16534782L;
    public static final String DICT_SHA256 =
            "d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b";
    public static final int DICT_ENTRIES = 18383;
    /** [blank] + 18383 dict entries + [space]; verified against the ONNX output dim. */
    public static final int OUTPUT_DIM = DICT_ENTRIES + 2;
    public static final int INPUT_HEIGHT = 48;
    public static final int MAX_MODEL_WIDTH = 1024;
    public static final String ONNXRUNTIME_VERSION = "1.19.2";
    public static final String ONNXRUNTIME_AAR_SHA256 =
            "84737dd1fdb715f0ee695c0a9864f6949b66ecb4c46ca733bc9211bf0c2a7b5f";

    /** Offline MacBERT4CSC + jieba CJK lexicon metadata (verified before load). */
    public static final String LM_MODEL_ASSET = "lm/macbert4csc_int8.onnx.gz";
    public static final String LM_VOCAB_ASSET = "lm/vocab.txt";
    public static final String LM_LEXICON_ASSET = "lm/jieba_cjk_dict.tsv";
    public static final String LM_MODEL_VERSION = "macbert4csc_base_chinese_int8";
    public static final String LM_MODEL_GZ_SHA256 =
            "469a9957ee1fbebb5b3be2cc57af9d83e820ea828b3c66b22ba27152b685e9ec";
    public static final long LM_MODEL_GZ_BYTES = 59469805L;
    public static final String LM_MODEL_ONNX_SHA256 =
            "11fd06011b1381bcb2f5ac1cd9c208d502ce652876c79c2903bcd786e0bfb97b";
    public static final long LM_MODEL_ONNX_BYTES = 103126077L;
    public static final String LM_VOCAB_SHA256 =
            "45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c";
    public static final int LM_VOCAB_ENTRIES = 21128;
    public static final String LM_LEXICON_SHA256 =
            "e3689bba1e28dcad0cdd17670eb6a81915bd3f889840867e3072aad24969622a";
    public static final int LM_LEXICON_ENTRIES = 348811;
}
