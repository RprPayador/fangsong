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
