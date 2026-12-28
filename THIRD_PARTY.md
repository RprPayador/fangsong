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
