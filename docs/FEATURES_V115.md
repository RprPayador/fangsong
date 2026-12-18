# v115：公式门禁、长页分组、公式落位与混排公式分段

版本：`versionCode 115` / `versionName 6.0-safety-r16`（分支 `safety-rebuild-v1`，父 `4dfa1df`/v114）
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK，无 native/private hook、无系统面改动、无新模型/ONNX/网络依赖。公式与混排仍为 opt-in、默认关闭；任何不确定都保留原笔迹，事务仍为 append-first + 回滚。

## 0. 背景

上一轮用《9.偏导》第 1、3 页真实笔迹离线绕开模块验证：HME 引擎本身约 24–35ms/题，卡点在胶水层：

- 13 道公式的 HME 原始输出里，F01（40 笔）卡在旧 `MAX_STROKES=40` 边界；F03（12 笔）`z_{x}\mid \left(x_{0},y_{0}\right)`、F05（12 笔）`f_{x}\left(x_{0},y_{0}\right)`、F12（21 笔）`\left|f\left(P\right)\right|\leq K,P\in D;` 被旧 `FormulaGate` 误杀。
- 136 笔大段送 HME 耗时 23.4 秒且输出乱码，需要每段笔数上限，超限保留原笔迹。
- 旧 `Geom.splitSpatialGroups` 用当前行聚合包围盒，分式上下延伸/下伸笔画把行高撑大，导致第 3 页下半页 12 行（926 笔）黏成 1 组。
- 旧 `SamsungBridge.createFormulaImage` 按手写原框硬拉伸；`SpenHmeRenderer` 输出相对手写框宽高比平均宽 46%（1.05–1.88 倍），横向压扁 5%–47%。

## 1. FormulaGate（`core/FormulaGate.java`）

- 重写为结构化 LaTeX plausibility 检查：
  - 支持下标 `_`、上标 `^`、花括号、`\left`/`\right`（含 `|`、`(`、`[`、`\{` 等分隔符）、`\mid`、`\in`、`\leq`/`\ge`/`\lt`/`\gt`、`\frac`、`\sqrt`、`\lim`、`\int`、`\sum`、绝对值竖线、关系/运算符、常见函数与希腊字母命令。
  - 检查花括号/圆括号/方括号平衡、`\left`/`\right` 配对、`\frac` 两个花括号参数、`\sqrt` 参数、`_`/`^` 后必须有参数、禁止悬空反斜杠与未知命令、禁止尾随运算符。
  - 仍拒绝纯单词 `ab`、中文/CJK、空串、替换字符 `U+FFFD`、私用区字符、控制字符、非 ASCII 字符、不平衡/明显损坏的 LaTeX、空/异常长度。
- `MAX_STROKES` 从 40 提高到 **64**：依据是离线 13 题中 F01 40 笔、F07/F13 最多 46 笔，64 留有余量；HME 延迟非线性增长，136 笔大段仍被拒绝（>64 且长度超限）。
- `MAX_LENGTH` 收紧到 512；`MAX_BITMAP_EDGE=4096` 与 `isUsableLayout` 保留。
- **FormulaGate 只做 plausibility 门禁，不改变 HME 识别精度，也不代表严格准确率提高。**

## 2. 长页/分式行分组（`core/Geom.java`）

- `splitSpatialGroups` 不再用聚合 `currentBox` 的高度/间距判断换行，而是维护当前行的局部稳健统计：
  - `centerY` 与 `max(w,h)` 的滚动中位数（排序数组），分式/下伸笔画不会撑大行高；
  - 最近 2 笔的局部连续性（横向重叠 + 纵向间隙 ≤ 行尺度比例）保护单字上下结构、横/点/钩与分式分子/分母；
  - 结合书写顺序：明显低于当前行中心且回到左侧/远离行核心带、或纵向深间隙时切新行。
- 回归测试：仿造 12 条真实尺度行（含高分式、上下延伸/下伸笔画与普通行，共 926 笔）切成 12 组而不是 1 组；分式整组不拆、单字上下部件不拆、旧紧换行/同线测试保留。

## 3. 公式落位保持宽高比（`core/FormulaPlacement.java`、`SamsungBridge`、`FangSongModule`）

- 新增纯 JVM helper `FormulaPlacement.fit(bitmapW, bitmapH, inkBox, maxWidth, maxHeight)`：
  - 以原墨迹高度为基准、按渲染 bitmap 原始宽高比计算目标宽度；
  - 超过宽度/高度上限时等比缩小，不改变比例；
  - 垂直中心对齐原框 `centerY`，左缘保持原框 `left`；
  - 校验输入/输出有限且在坐标范围内，非法返回 null。
- `FormulaPlacement.maxWidthFor(inkBox)` 给出有界宽度预算（≥ 原墨迹宽与 6 倍行高，封顶 `MAX_BITMAP_EDGE`）。
- `SamsungBridge.createFormulaImage(..., maxWidth)` 用目标 RectF 调用公开 `SpenObjectBase.setRect`，不再按原框拉伸；`FangSongModule.buildFormulaObjectsLocked` 计算并记录 `formula: place ink=... target=... bitmap=...`，失败路径回收临时 Bitmap；原 renderer 生命周期与日志保留。
- 测试：不同宽高比、不同原框、宽度/高度上限、极端宽高比、非法输入；目标宽高比与 bitmap 误差 < 0.001（极端例 < 0.01）、中心对齐、不越界。

## 4. 混排公式分段（`core/MixedFormulaPlanner.java`、`core/Converter.java`）

- 当 `mixedEnabled && formulaEnabled` 且行内有 CJK 时，新增保守分段：
  - 以 HWR 字符→笔画映射为基础，划分连续 CJK 段与非 CJK 公式段；要求所有可见字符映射有序、不重叠、段内笔画连续；
  - 仅空白分隔且笔画相邻、几何间隙 ≤ 1 个行高的公式段会合并重试（如 `x = 1`）；
  - 未映射墨迹、标点/其他可见文字（如全角标点）不作为任何段的替换对象，保持原笔迹；
  - 公式单段上限 `MixedFormulaPlanner.MAX_FORMULA_STROKES = FormulaGate.MAX_STROKES = 64`（容纳 40–46 笔真实公式，拒绝 136 笔大段）；
  - 不调用任何未经验证的隐藏 SDK 分段 API（本机无 Samsung SDK 公开分段接口可查，继续只用已验证的 HWR 映射与 HME 公开入口）。
- 一次混排转换先构建全部 CJK 字形与公式对象，再单事务 `Replacement.replace` 替换所有被证明的源笔画，撤销恢复整行。
- 任何歧义/超限/FormulaGate 拒绝/HME 识别或构建异常/布局失败都整行保留原笔迹、不提交；日志经 `Outcome` 的跳过原因与既有 `formula: failed stage=...` 记录分段/拒绝原因。
- 纯 CJK、纯公式、混排仅 CJK（formula 关闭）旧路径保持兼容。
- 测试：中文+公式混排成功（中文与公式均替换、未映射笔画保留、append-first 单事务）、空白合并只调一次 HME、歧义分段不调用 HME 且保留全部墨迹、超限段不调用/不提交、HME 异常/门禁拒绝/构建异常保留全部墨迹、append 失败回滚、纯 CJK/纯公式/混排关闭回归。

## 5. 测试与限制

```sh
bash test.sh    # 纯 Java 核心测试 + 控制面静态检查（1990 断言）
bash build.sh   # 生成 build/fangsong-p0.apk，不安装
```

`tools/check_control_security.sh` 新增 `formula_gate_v115`、`long_page_grouping_v115`、`formula_placement_v115`、`mixed_formula_segments_v115` 静态检查，并断言 manifest 为 versionCode 115 / versionName `6.0-safety-r16`。

已知限制：

- 混排自动分段不是 12/12 保证：依赖 HWR 映射质量；HWR 映射缺失/不连续/重叠、公式段超限或 HME/门禁失败时整行保留原笔迹。
- FormulaGate 仅做 plausibility，不代表识别准确率提升；HME 可能返回语义错误但结构合法的 LaTeX，本门禁不校验语义。
- 公式门禁对非 ASCII 字符、非花括号形式 `\frac`/`\sqrt` 保守拒绝（保留原笔迹）。
- **全部验证仅为主机 JVM 单元测试与源码静态检查；未安装 APK、未真机运行、未做端到端公式/混排验收。** 真机安装与验证由协调者在主人同意后另行进行。
