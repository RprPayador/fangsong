# 第三方字形与许可证

## FandolFang-Regular

- 文件：`FandolFang-Regular.otf`（仅离线构建使用，**不打包进 APK**）。
- 项目：Fandol Fonts，镜像 `Yixf-Self/fandol-fonts`。
- 固定来源：<https://github.com/Yixf-Self/fandol-fonts/tree/b93300821373d3092e378e57ae22ecb8e9082c62/FandolFang-Regular>
- 原始文件：<https://raw.githubusercontent.com/Yixf-Self/fandol-fonts/b93300821373d3092e378e57ae22ecb8e9082c62/FandolFang-Regular/FandolFang-Regular.otf>
- 版权：Copyright © 2012–2013, the Fandol team。
- 许可证：GNU General Public License v3.0，全文见 `licenses/FandolFang-GPLv3.txt`。
- 本次取得的 OTF SHA-256：`64a5e4b536fff84a2394ee3aeb6ec3a40903fb378325b1906f188d4c5a6a058b`。

`assets/fangsong.txt` 是由上述字体的真实轮廓离线生成的派生字形数据，按同一 GPLv3 条款提供。生成程序及完整输入字符列表随源码放在 `tools/`，不依赖运行时联网或设备字体。数据 SHA-256：`7852b5a9207107c58f0e52e0d838b248bbc68b754ed8c0b79b6c8018864c3adf`。

生成流程：以 256 像素栅格化字体轮廓，计算距离变换和骨架图，合并交叉节点，沿骨架提取折线，再用小容差 RDP 简化。每条折线保存中心线坐标和原字形的距离半径，以保留横细竖粗、衬线和锋角。原 cmap 中部分 CID 是空字形；这些空项不进入资源，识别到未覆盖字符时保留用户原笔迹。

## 构建期工具（不进入 APK）

离线提取器使用 Pillow、NumPy、SciPy 和 scikit-image；各自许可证由相应发行包提供。它们不是 Android 运行时依赖。
