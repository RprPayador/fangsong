# 第三方字形与许可证

## LXGW WenKai（霞鹜文楷）Regular

- 文件：`LXGWWenKai-Regular.ttf`（v1.530，仅离线构建使用，**不打包进 APK**）。
- 来源：<https://github.com/lxgw/LxgwWenKai/releases/tag/v1.530>（`LXGWWenKai-Regular.ttf`）。
- 版权：Copyright 2021-2026 LXGW；Copyright 2020 The Klee Project Authors。
- 许可证：SIL Open Font License 1.1，全文见 `licenses/LXGWWenKai-OFL.txt`。
- 本次取得的字体 SHA-256 见提交记录 / 构建备注。

`assets/glyphs.txt` 是由上述字体的真实轮廓离线生成的派生字形数据（骨架中心线 + 距离宽度），随项目按 OFL 1.1 提供。生成程序及输入字符列表在 `tools/`（`extract_fangsong.py` / `characters.txt`），不依赖运行时联网或设备字体。

生成流程：以 256 像素栅格化字体轮廓，距离变换 + 骨架图，合并交叉节点，沿骨架提取折线，再用小容差 RDP 简化；每条折线保存中心线坐标和原字形距离半径。空字形/未覆盖字符安全保留用户原笔迹。

## 构建期工具（不进入 APK）

离线提取器使用 Pillow、NumPy、SciPy、scikit-image；许可证随发行包。

## PP-OCRv5 Mobile rec（PaddleOCR）

- 文件：`assets/ocr/ppocrv5_mobile_rec.onnx`（16,534,782 字节，SHA-256 `da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092`）与 `assets/ocr/ppocrv5_dict.txt`（18,383 条，SHA-256 `d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b`）。
- 来源：Hugging Face `PaddlePaddle/PP-OCRv5_mobile_rec_onnx` revision `ed152b8b495f84de93cda5709d768548a9127622` 的 `inference.onnx`；字典从同仓库 `inference.yml` 的 `character_dict` 提取（副本见 `licenses/ppocrv5_mobile_rec_inference.yml`）。
- 许可证：Apache-2.0，全文见 `licenses/Apache-2.0.txt`。仅在模块 APK 的 `:ocr` 进程离线加载，无联网识别请求。

## ONNX Runtime 1.19.2 (Android ARM64)

- 来源：Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.19.2`（AAR SHA-256 `84737dd1fdb715f0ee695c0a9864f6949b66ecb4c46ca733bc9211bf0c2a7b5f`）；仅提取 `classes.jar` 与 `jni/arm64-v8a/libonnxruntime.so`、`libonnxruntime4j_jni.so` 到 `third_party/onnxruntime-android-1.19.2/`（各文件 SHA-256 见该目录 `SHA256SUMS`）。
- 许可证：MIT，全文见 `third_party/onnxruntime-android-1.19.2/LICENSE`。
- 各文件字节哈希由 `tools/check_control_security.sh` 与 `build.sh` 校验。

## Kalam Regular（公式手写笔画来源）

- 文件：`tools/fonts/Kalam-Regular.ttf`（SHA-256 `57cecb63d4608019371954274ae1d8c397764debd5b19d4a33c1efa4dc923c0b`，仅离线构建/提取使用，**不打包进 APK**，`assets/` 中无字体文件）。
- 来源：<https://raw.githubusercontent.com/google/fonts/main/ofl/kalam/Kalam-Regular.ttf>（Google Fonts，Kalam Regular）。
- 版权：Copyright (c) 2014, Indian Type Foundry (info@indiantypefoundry.com)。
- 许可证：SIL Open Font License 1.1，全文见 `licenses/Kalam-OFL.txt`。
- 派生数据：`src/com/ruisui/fangsong/core/KalamFormulaData.java` 由 `tools/extract_kalam_formula.py` 从上述字体离线提取中心线笔画坐标生成（1200px 渲染 + `medial_axis` 骨架 + 短毛刺修剪 + 图路径合并/拆分 + RDP 简化到约 8–28 点，映射到 1000-unit em、基线 760），随项目按 OFL 1.1 提供。提取日志记录每个字符、码点、真实字体 glyph 名和轮廓 bbox，拒绝 `.notdef`/空字形（例如 Kalam 缺失的 U+03A0 大写 Π 不会作为方框提取）。希腊字母（除字体已有小写 π）和 Kalam 缺失的箭头/∓ 由 `HandwrittenMathGlyphs` 少量手工补充。

## MacBERT4CSC Chinese Spelling Correction（离线中文语言模型）

- 文件：`assets/lm/macbert4csc_int8.onnx.gz`（59,469,805 字节，SHA-256 `469a9957ee1fbebb5b3be2cc57af9d83e820ea828b3c66b22ba27152b685e9ec`；流式解压后 `macbert4csc_int8.onnx` 为 103,126,077 字节，SHA-256 `11fd06011b1381bcb2f5ac1cd9c208d502ce652876c79c2903bcd786e0bfb97b`）与 `assets/lm/vocab.txt`（109,540 字节，21,128 个 WordPiece 词元，SHA-256 `45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c`）。
- 来源：Hugging Face `shibing624/macbert4csc-base-chinese`（INT8 动态量化导出）。
- 许可证：Apache-2.0，全文见 `licenses/Apache-2.0.txt` 与 `licenses/LM-NOTICE.txt`。仅在模块 APK 的 `:ocr` 进程离线通过 `OcrModelCache` 流式解压校验并在 `CPUExecutionProvider` 上推理，无任何联网请求。

## jieba 中文词库（衍生纯 CJK 词频表）

- 文件：`assets/lm/jieba_cjk_dict.tsv`（4,238,008 字节，348,811 条纯 CJK 词条及词频，SHA-256 `e3689bba1e28dcad0cdd17670eb6a81915bd3f889840867e3072aad24969622a`）。
- 来源：由 MIT 许可的 `fxsjy/jieba` 词典 `jieba/dict.txt` 离线过滤提取。
- 许可证：MIT，全文见 `licenses/MIT-jieba.txt` 与 `licenses/LM-NOTICE.txt`。

