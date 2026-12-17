# v112：外观返工——连续笔画与自然粗细

版本：`versionCode 112` / `versionName 6.0-safety-r13`（分支 `safety-rebuild-v1`，父 `b8034b4`/v111）
范围不变：仅 `com.samsung.android.app.notes` 进程、仅 Samsung 公开 SDK，无 native/private hook、无系统面改动。

## 0. 前提：v111 功能通过，但外观被主人否决

v111 的真机验收结论是"功能通过、外观否决"。主人原话：**"粗细不对，一个完整笔画不连贯"**。
因此 v111 只是功能基线，**不构成项目完成**；v112 只针对外观，最终仍须真机截图与瑞穗靶心并排对照并由主人认可。

## 1. 只读对照：瑞穗"手写转字体"靶心样图的真实来源

- 工作区 `/root/orca/workspaces/fangsong/fangsong-native-preview` **已为空**（只剩空目录），没有样图，也没有生成源码。
- 实际样图与生成源码在备份包
  `/root/backups/fangsong-native-preview-worktree-20261217.tar.gz`，只读解包后的路径：
  - `fangsong-native-preview/preview/ink-samples/src/PreviewMain.java`（生成器）
  - `fangsong-native-preview/preview/ink-samples/data/manual_strokes.json`（手写笔画数据）
  - `fangsong-native-preview/preview/ink-samples/out/{A-regular,B-natural,C-flowing}.png`、`comparison.png`、`validation.json`、`run.log`、`SHA256SUMS`
  - `fangsong-native-preview/preview/ink-samples/run.sh`（用 `/system/bin/app_process` + Notes APK 真实 SDK 渲染，不是 Pillow/网页）
- 关键文件 SHA-256（本次只读核对）：
  - `manual_strokes.json` `5675029c45a869684e4290f90c064398f40b1ca66a072cc567e38ec89583e99c`
  - `PreviewMain.java` `41dcd59f7d5ef3996d451ea4522a2608709755dcba90f3510387f6b861363445`
  - `comparison.png` `2e962e851e1294983c651b3e1b793ed6c09d53fdb625a77653bbb72f03a68372`
  - `A-regular.png` `3019ce4a26b80796429869c1b1e310305adec4d900769703a849d270ec524735`
  - `B-natural.png` `f35760a0d396b567a3b5bd709de680ceee339a593edbcae45995995c823f484a`
  - `C-flowing.png` `12eda544566d0c010b312c1c5b24aac816fa3985ce0591732e4f2ca956f8f5cf`
- 生成机制（`validation.json` + `PreviewMain.java`）：
  - 只有 5 个字符"手写转字体"，**手工书写笔顺中线**，坐标空间 1000x900，`coordinateModel` 明确写 "Hand-authored 1000x900 stroke-order centre lines; no font outlines, skeleton fragments, TTF rasterisation or Pillow rendering"。
  - 每字 4..8 个逻辑笔画，合计 **30 笔**（手4 写5 转8 字6 体7）。
  - 每个逻辑笔画：`transform`（缩放/斜切/逐字旋转与偏移）→ `catmull`（B/C）或 `chaikin`（A）→ `densify`（间距 1.75px）→ 单个 `SpenObjectStroke`，`InkPen2`、`penSize 15`、`setCurveEnabled(true)`、压力恒为 1.0。
  - 三种候选只差 `xScale/yScale/skew/逐字旋转/偏移/是否 Catmull`：
    A `1.00/1.00/0.000`；B `0.97/0.98/0.045`；C `0.90/0.96/0.085`。
  - 字格 `260x234`（1000:900 同比），`penSize 15 / 260 ≈ 0.058`。
  - 验证方式是三星 SDK `captureContent` 出图 + 重新打开 sdocx 读回 30 个 `SpenObjectStroke`，不是另画的漂亮图。
- **注意**：瑞穗参考数据只包含"手写转字体"5 字；`八`、`中` 不在参考数据里。v112 为回归另行手写了这两字的笔顺中线，坐标模型相同，但不冒充参考样张。

## 2. 当前实现"笔画断裂 / 粗细不对"的代码根因

对照 `/root/work/fangsong` 的 v111 真实写回路径（`GlyphRepository.getGlyph` → `GlyphRenderer.render`）：

1. **一个逻辑笔画被拆成多个 Notes 对象**（断裂主因）
   - `assets/glyphs.txt` 来自字体轮廓骨架：`手` 被拆成 **13** 段、`写` 16、`转` **28**、`字` 19、`体` 17（`八` 2、`中` 13）。
   - `GlyphRenderer.render` 对每个骨架段各建一条 `SpenObjectStroke`，所以屏幕上"一笔"其实是多段独立对象，端点各自圆头 → 视觉断墨、笔锋乱。
   - 参考靶心是 30 个逻辑笔画，v111 对同样 5 字会产生 **93** 段。
2. **笔宽上限过低**（粗细不对主因之一）
   - `GlyphRenderer.glyphPenSize` 硬上限 `7.5`，而参考样张在 `260x234` 字格上用 `penSize 15`（比值 0.058）。大字号时 v111 的笔宽被截到 7.5，明显比手写细。
3. **压力包络离靶心太远，且转折处会跳变**
   - v111 的 `InkStyle.STANDARD` 起笔 0.80、主体 0.96、收笔约 0.706；参考靶心压力恒为 1.0，因此 v111 的收笔/主体都被额外压细。
   - `InkStyle.pressureAt` 按"瞬时方向竖直度"给压力，短笔画/急转处相邻点方向比值可突变；按 v111 算法对 260px 字格复算，短骨架笔画收笔处压力跳变可达约 **0.27**（0.96 → 0.691），InkPen2 把压力当宽度 → 出现粗细台阶。
4. **未启用三星曲线渲染**
   - v111 没调用公开 `SpenObjectStroke.setCurveEnabled(true)`，加密后的折线在拐点显多边形棱角；参考实现显式开启了它。
5. **字形来源是字体骨架而非书写笔顺**
   - 骨架是"形状中线"，不保证书写顺序与起收笔，因此转折位置不像手写；参考实现用手写笔顺中线。

## 3. v112 的修正（全部落在真实 Notes 写回路径）

新增（`src/com/ruisui/fangsong/core/`，全部纯 Java、可单测）：

- `HandWrittenGlyphs`：把参考样张的**手写笔顺中线**（1000x900）移植为 `手写转字体` 的真实笔画数据；`手4/写5/转8/字6/体7`。另含 `八2/中4` 两个回归样张（本重建手写，不是瑞穗参考数据）。
- `HandStyle`：三种候选（`regular`/`natural`/`flowing`），只改 `xScale/yScale/skew/逐字旋转/偏移/平滑方式`，参数与参考样张一致。1000x900 笔顺数据用**同一个**比例尺映射进字格（参考 `260/1000 == 234/900 == 0.26`），方形 Notes 字格不会把字纵向拉高 1000/900。逐字索引由 `HandWrittenGlyphs.styleIndex(ch)` 从字符本身推导，不再使用会跨转换累加的会话计数器。
- `HandStrokeBuilder`：`一个逻辑笔画 → 恰好一个 StrokeSpec`：
  - `chaikin`/`catmull` 平滑 → `densify`（1.75px）→ 方向窗口压力（窗口 2..8，避免拐点突变）→ 压力平滑 + `limitSlew(0.05)`；
  - 手写压力包络先向参考的 1.0 压缩（`PRESSURE_CONTRAST = 0.25`），主体约 0.99、起收笔约 0.95/0.92，既接近靶心的均匀粗细又保留轻微收锋；
  - 笔宽改为 `clamp(size*0.058, 1.1, 20)`，取消 7.5 上限；
  - 输出点数 ≥ 输入控制点数、时间戳严格递增、相邻点间距 ≤ 6px（无断缝）；超长笔画直接失败并保留原笔迹，不再截断后硬接最后一点；
  - 新增 `maxWidthJump` 供测试检查真实渲染宽度（`penSize * pressure`）无异常跳变。
- `SamsungBridge.newStroke`：写回时调用公开 `setCurveEnabled(true)`，与参考实现一致。
- `GlyphRepository`：`hasGlyph` 先认手写数据，再查字体资产；`getGlyph` 对 `手写转字体八中` 走手写笔顺数据，其余字符仍走字体骨架。两条路径都由同一个 `HandStrokeBuilder` 输出连续笔画。
- `FangSongModule.renderGlyphLocked`：真实转换路径改为调用上述生成器，逐字符索引来自 `HandWrittenGlyphs.styleIndex(ch)`；`status` 同时返回 `handStyle`。
- 控制面新增签名保护操作 `handstyle` + `extra value`，持久化键 `handStyle`，默认 `regular`；`ControlActivity` 增加三个"字迹"按钮（含说明），切换后新写的字才生效。

## 4. 自动验证（`bash test.sh`：1825 断言）

新增/加强：

- 笔画拓扑：`手写转字体八中` 逻辑笔画数 `4/5/8/6/7/2/4`，每笔 ≥2 点、点均在 1000x900 内；非目标字（如 `等`）仍回退骨架。
- 候选：三种候选存在、默认 `regular`、未知/null 回退；`regular` 无斜切，B/C 斜切递增且 C 更紧凑；三种候选 `placeStroke` 保持点数、点不越出字格、单笔不跨格跳变；`regular` 在 x/y 两方向均为纯比例缩放。
- 逐字索引：`手/写/转/字/体` 分别映射 0..4，`八/中` 复用 0，未知字回退 0；静态检查禁止会话计数器 `charIndexCounter` 回到写回路径。
- 字格比例：1000x900 数据用统一比例尺 `min(width/1000, height/900)`，1000:900 字格得到 0.2/0.26 等与参考一致的缩放，方形字格保持 10% 上下留白，不纵向拉伸。
- 连续性（对 3 候选 × 7 字 × 每笔）：`StrokeSpec` 非空、笔名固定 `InkPen2`、加密点数 ≥ 控制点数、**单笔最大间隙 ≤ 6px（无断缝）**、**压力跳变 ≤ 0.06**、**真实宽度跳变 ≤ 1.01px**、主体压力接近参考 1.0、时间戳严格递增、起收笔压力不高于主体。
- 规模：`手写转字体` 恰好 30 个逻辑笔画（与靶心一致，v111 为 93 段）。
- 共用生成器：三种候选都通过同一个 `HandStrokeBuilder` 产出 30 笔且笔名一致（不允许另一套"漂亮样图"生成器）。
- 笔宽：`basePenSize` 用 0.058 比值、300px 字格 > 7.5（旧上限已移除）、10px 字格仍有下限。
- 异常：null/单点/NaN 输入返回 null（调用方保留原笔迹）；超长笔画不被截断。
- 静态检查新增 `hand_stroke_generator`、`hand_candidates`：断言 `HandWrittenGlyphs`/`HandStyle`/`HandStrokeBuilder` 存在、`densify`/`catmull`/`chaikin`/`limitSlew`/`smoothPressure`/`maxWidthJump` 齐全、`MAX_PEN_SIZE=20`、`PRESSURE_CONTRAST=0.25`、`setCurveEnabled`、写回路径调用 `HandStrokeBuilder.build`、`GlyphRepository` 走手写数据且 `hasGlyph` 先认手写数据、`handstyle` 广播与持久化、控制页三个候选按钮，且旧的 `GlyphRenderer.render(glyphs.getGlyph(ch)...)` 已不在写回路径。

## 5. 构建与签名

- `bash build.sh` → `build/fangsong-p0.apk`，2,597,324 字节。
- SHA-256：`fcb6c741b35405d9e6d2846f786f79e325c2eb76c28820197c5a148f5b197cc2`
- versionCode 112 / versionName `6.0-safety-r13`；v2/v3 签名通过，证书 SHA-256 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`（与未改动的 `build/ks.jks` 一致）。

## 6. 保留项

v110 `FormulaSizing`、`ClosedNoteLogPolicy`、`FormulaGate`、公开 `setImage(Bitmap, Rect)`；v111 `HistoryGuard`/`UndoReconcile`/`forceBaseline`；v108 公开 `SpenWNote$ObjectEventListener` 基线；v107 `MappingCoverage`；混排单事务与安全门；原始笔迹删除保护与撤销/重做。识别准确率与混排正例仍未验收。

## 7. 主 agent 真机验证步骤（外观）

1. 安装 v112（`fcb6c741...`），保持 `auto=true`。
2. 打开"仿宋手写开关"，依次把"字迹"切到 A/B/C（每次等 Notes 回应确认），`status` 应返回对应 `handStyle`。
3. 每个候选新建一页，用 S Pen 写"手写转字体"，等 2500ms 转换，截图；再写"八"和"中"各截图（回归）。
4. 把三张"手写转字体"截图与瑞穗 `comparison.png`（A/B/C 三段）**并排**，检查：单笔是否连续无断缝、粗细是否接近原笔迹、转折/收锋是否自然。
5. 记录每个候选的截图路径与主观结论，交主人选定；未获主人认可前不得宣称视觉通过。
6. 回归：一次 undo 后不得自动重做（v111 行为），旧笔记只转新增，公式正例仍可见并可撤销。

## 8. 未完成 / 风险

- 本机没有真机渲染能力，v112 的**外观尚未真机验证**；上面的断言只能证明"一笔一个对象、点列连续、压力/宽度无跳变、笔宽不被旧上限截断、压力接近靶心"，不能替代视觉验收。
- 手写笔顺数据只覆盖 `手写转字体八中`；其他汉字仍用字体骨架（虽然每个骨架段内部是连续笔画，但一个逻辑汉字仍可能由多个骨架段组成，书写感不如手写数据）。
- 混排真实正例仍未取得；识别准确率未验收。
- 三种候选的切换只影响之后新写的字，已写回的文字不会被重排。

## 9. 续作来源

本工作区在本次任务开始时已有上一远程续聊 worker（`ctx_138ac267cdd2`）留下的未提交 v112 改动（`HandStrokeBuilder`/`HandStyle`/`HandWrittenGlyphs`、模块/控制页/测试/文档）。本次没有 reset/checkout 丢弃任何改动；审阅后保留了有效的靶心对照、三种候选、连续笔画生成器和控制面，并修正了：
- 逐字候选索引跨转换累加的问题（改为按字符稳定映射）；
- 手写数据映射到方形字格时纵向被拉伸 1000/900 的问题（改为统一比例尺，保持参考 1000:900 字形）；
- 压力包络离靶心 1.0 太远的问题（压缩对比度并新增真实宽度跳变断言）；
- `densify` 超限截断可能造成假断缝的问题（改为失败保留原笔迹）；
- `GlyphRepository.hasGlyph` 对纯手写字符的覆盖；
- 文档中"八中来自参考样张""共 30 笔"等不准确表述。
