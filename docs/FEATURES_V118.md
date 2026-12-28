# v118：Notes 工具栏框选转换入口 + 公式逐笔笔画对象（含真机首轮失败修复）

版本：`versionCode 118` / `versionName 6.0-safety-r24`（分支 `safety-rebuild-v1`，基于未提交的 v117 工作区；r24 将公式普通数字/拉丁字母/运算符/标点/括号/字体已有数学符号改为 Kalam Regular 离线提取中心线笔画，新增公式专用压力/收锋笔宽与变宽度离线预览，保留 LaTeX 解析、分式/上下标/根式/括号/极限布局、HME 回退、选区边界、单事务替换、撤销/擦除与 r20–r23 全部保护；r23 及更早记录保留在下方）
范围仍只在 `com.ruisui.fangsong` 模块自身与 Samsung Notes 进程内公开 SDK/宿主方法反射；不安装、不操作前台、不改用户笔记 / `sdoc.db` / `/dev` / `/proc` / `/sys` / 挂载 / 系统字体 / Magisk / LSPosed 配置。

> **证据级别声明（先看）**：本轮完成的是**源码、纯 Java 单测、静态检查和 APK 构建/签名验证**。  
> 协调者已在测试副本上实测过**前一版 v118**，暴露出两个真实失败：工具栏按钮导致的 `ConstraintLayout` `ConstraintSet.clone` 崩溃，以及原生选择监听注册 `InvocationTargetException`。本轮针对这两项已改代码并通过主机检查/构建，但**修订版尚未安装到真机**；真实三星笔记工具栏按钮显示、原生矩形/套索选择回调、真机公式笔画擦除/追加/撤销、真机自动擦写与 OCR 日志均未在本轮执行。本 chroot 无法打开 `/dev/binder`，且约束禁止安装 APK / 操作前台；因此这里**不声称真机验收通过**，也没有把 ControlActivity 按钮当作工具栏完成。

## 1. 研究结论（只读检查已安装 Notes APK）

被检查的 APK：`/tmp/notes.apk`（com.samsung.android.app.notes，versionName 4.4.46.22，208,215,597 字节，SHA-256 `4da53031e8da992cea39c250875174eadcf74c285e4e644cab218a0d56f5f721`）。证据摘录见 `evidence/v118/notes-api-evidence.txt`（baksmali 2.5.2 反汇编结论）。

1. **真实工具栏与布局链**：`HwToolbarMenu`（public）`onInflated(View)` 从资源 id 取得容器并存入 `mMenuItems`；真正管理按钮顺序、横竖约束和间距的是 `com.samsung.android.support.senl.nt.composer.main.base.view.menu.toolbar.hw.item.HwToolbarOrderManager`：
   - 公开 `buildItemViewByOrder(HwToolbarItemContract, DefaultItemOrder$ItemInfo[])`：内部 `buildItemLayout` 先 `removeAllViews()`，逐个 addView 并把每个 child id 填进 `mChainViewIds:int[]`；
   - `connectConstraint(ZII)` 在 `mItemContainer instanceof ConstraintLayout` 且 `mChainViewIds` 非空时用 `ConstraintSet.clone(...)`，再 `connectToHorizon` / `connectToVertical` 对整个链设约束并 `applyTo`；
   - `ConstraintLayout` 要求所有 child 有 id，否则 `ConstraintSet.clone` 抛 `RuntimeException: All children of ConstraintLayout must have ids to use ConstraintSet`（前一版真机崩溃原因，见 `evidence/v118/device-failure-and-fix.txt`）。
   → 修订版把入口挂在 `HwToolbarOrderManager.buildItemViewByOrder` 的 after hook：向真实 `mItemContainer` 添加一个带 `View.generateViewId()`、`ConstraintLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)` 的 `Button`，并把同一 id 追加进 `mChainViewIds`（`core/ToolbarChain.appendUnique`）。这样按钮受 `HwToolbarOrderManager` 横/竖真实链约束，不与已有笔按钮重叠，也不制造无 id 子视图。仍无悬浮窗/覆盖层，也不使用 ControlActivity 代替入口；若 `mItemContainer` 非 `ConstraintLayout`、链为空、参数类找不到则只写一次 fail-closed 日志，不添加任何替代 UI。
2. **宿主真实选择回调（观察点，不注册/劫持监听器）**：`SpenObjectSelectListenerImpl`（`...presenter.composer.listener`）继承 `com.samsung.android.sdk.composer.listener.SpenObjectSelectListener`，公开 `onObjectSelected(ArrayList pageList, ArrayList selectedObjectList, boolean selected)`；它更新宿主 `ObjectManager.updateSelectedObject`，并把同样的 `(pages, objects, selected)` 原样转发给 `mBridgeListenerList` 中的宿主监听器（已确认 `HwToolbarPresenter$1` 与 `DwToolbarPresenter$3` 均为该基类的公开回调）。  
   → 修订版不再注册任何 `SpenWNote` 选择监听器（前一版 `registerObjectSelectedEventListener` 在真机抛 `InvocationTargetException: null`），而是在这个真实宿主方法 after hook 仅观察 `args`：`selected=false` 取消 pending；`selected=true` 进入 350ms settle + `SelectionPolicy` + 单事务转换流程。不修改、不替换宿主回调。
   → **真机发现**：该回调按「对象」给页列表，同页 76 个对象会得到 `pages=76`（套索为 62/62），旧代码按 `pageCount==1` 判为跨页而拒绝。新增 `core/SelectionPages`：先按可验证页身份（同 wrapper / 同 runtime handle / 同 page id）归并重复页引用；身份不可用时再用**活体页对象对应关系**（该页自己的 `getObjectList()` 是否完整包含全部选中对象）确认唯一持有页，内容完全相同的多 wrapper 也归并为一页。仍存在多个不同持有页或选中对象分散在不同页时保持 `cross-page` 拒绝，真跨页不受影响。
3. **原生选择工具类型跟踪（避免硬猜框选/套索）**：`WritingToolManager.setSelectionSettingInfo(SpenSettingSelectionInfo)` 在初始化后把 `info.type` 推给 `ISpenNoteWritingViewManager.setSelectionType(int)`；`SpenSettingSelectionInfo.type` 为 public 字段，常量 `TYPE_LASSO=0 / TYPE_RECT=1 / TYPE_CIRCLE=2 / TYPE_MAGIC_WAND=3 / TYPE_OBJECT=4`。  
   → 修订版 after hook 公开的 `setSelectionSettingInfo`，缓存最近一次推送给原生工具的类型，并映射到 `SelectionMode` 期望的原生结果名（lasso→`SELECT_TYPE_LASSO`、rect→`SELECT_TYPE_RECTANGLE`，其它→不同/未知类型）；回调时还通过 `HwSettingPresenter.getSettingInfoManager()->getSelectionInfoData()->getSettingSelectionInfo().type` 做只读实时刷新。`SelectionPolicy` 仍要求模式与原生工具类型严格匹配；不通过几何位置猜测类型。
5. **选择对象包装别名解析**：Samsung 原生 callback 传出的 `SpenObjectBase` 可能是新的 Java wrapper（同一原生对象同一公开 UUID/runtime handle），与活动页 `getObjectList()` 实例不一定 `==`。修订版 `core/SelectionBinding` 用 `SamsungBridge.objectKey` 把回调对象解析到活体页对象并保留重复/缺失检测，转换时一律操作活体页对象（`modifying` 事务内的 append/remove 真实生效）；无法解析或重复映射仍由 `SelectionPolicy` 拒绝并保留原笔迹。
4. **HME 公式渲染 API**：`SpenHmeRenderer` 在 installed 版本只有 `layout(String)->android.util.Size` 与 `render(Bitmap, PointF, float)->boolean`（native 仅 `Native_init/Native_layout/Native_render`），`SpenHmeRendererSettings` 只有颜色/描边设置；**没有公开的 path/glyph/outline 矢量输出接口**。因此按任务要求采用受控 bitmap→polyline tracing，但最终对象是真实 Samsung 笔画（见第 3 节），绝不插入 `SpenObjectImage`/位图/公式容器对象。

## 2. 工具栏入口与模式开关（真机裁切/误判后修订）

- 新增 `core/SelectionMode`：模式 `off` / `rect` / `lasso`，`next()` 循环；`matchesSelectionType()` 严格匹配 `SELECT_TYPE_RECTANGLE` / `SELECT_TYPE_LASSO`；新增 `selectionTypeFromSpenSetting(int)` 映射原生工具类型（未知值返回空串，策略拒绝）。
- 新增 `core/SelectionBinding`：把宿主回调对象解析到活体页对象（identity 或公开 `id/runtimeHandle` 匹配），记录 `allLive` 与去重后活体对象数；解析失败/重复由 `SelectionPolicy` 拒绝，不触碰页面。
- `FangSongModule` 修订后的定向公开 hook 共 6 个（仍无 `hookAllMethods`、无 private/native hook）：
  1. `SpenWPage.getObjectList`（页面快照）；
  2. `SpenWPage.appendObject`；
  3. `SpenWPage.appendObjectList`；
  4. `WritingToolManager.setSelectionSettingInfo`（原生工具类型跟踪）；
  5. `SpenObjectSelectListenerImpl.onObjectSelected`（宿主选择回调观察）；
  6. `HwToolbarOrderManager.buildItemViewByOrder`（真实工具栏链入口）。
- 真机第二轮问题与修复（`evidence/v118/device-failure-and-fix.txt` 第 C/D/E/F 条）：
  - 之前用自建 `Button` 加进工具栏链，把 84px 的竖向工具栏撑到 176px 并把原生图标裁切；现在入口改为 inflate Notes 自己的原生工具栏项布局 `R$layout.comp_btn_selection_type`（`ComposerImageClickButton` 样式，32dp 项/24dp 图标），尺寸与原生图标完全一致，不再撑宽横栏或竖栏。布局 inflate 失败或找不到资源时只写一次 fail-closed 日志，不加任何替代 UI。
  - 入口不再追加到链末尾（需滚到底才可见），而是用 `ToolbarChain.insertAfter(chain, R$id.hw_toolbar_selection, id)` 放在原生选择工具右侧；找不到锚点时放到链首（始终可见）。仍统一走 `mChainViewIds`，横/竖 `connectConstraint` 链一致。
  - 原生布局内部的子视图 id 会与 Notes 自己的 id 冲突（`ConstraintSet.clone` 要求所有直接子视图有 id），因此 inflate 后把内部子视图 id 全部清为 `NO_ID` 并对无障碍隐藏，只给入口根视图生成 id；同时新增 `everyChildHasId(container)` 守卫，容器本身已存在无 id 子视图时直接跳过（不制造崩溃）。
  - 入口改成单一开关，无文字标签（避免再撑宽），状态用无障碍描述 + `alpha`/`selected` 表达：开启时同时接受三星原生**矩形与套索**两种真实选区，无需再把模块形状与原生工具形状对齐；点按一次开、再点关。
  - 关闭开关恢复**开启前的自动转换偏好**（`autoEnabledBeforeArea`），不会强行打开或关闭自动转换；控制页 `on`/`off` 在开关打开期间也会记录为待恢复值。
  - 同页重复页引用的归并**不再无条件回读页面**：回调日志只做零回读的身份归并（`pagesDistinct`），只有身份无法证明、且确实出现多个不同 wrapper 时，才在正式提交前读一次页面（`MAX_CONTENT_PAGES=4`、`MAX_LIVE_OBJECTS=8192` 上界，按 wrapper 缓存一次对象键索引），避免 76 选中笔 × 76 页引用 × 整页 1320 笔的主线程反射爆炸。
  - 双页显示时用户在第二页选区：只要该页 `isValid()` 为真、且所有选中对象都被证明就在该页活体列表里（`liveSameSpreadPage`），就接受；关闭/陈旧页与真跨页仍拒绝。
- 兼容性：旧偏好值 `rect` / `lasso` 仍被 `SelectionMode` 识别并按单一形状工作，控制页保留「关闭/矩形/套索」按钮；工具栏只在新开关 `on`/`off` 间切换。
- 模式持久化到 Notes 自己的 `fangsong` SharedPreferences 键 `selectionMode`。按钮不改变 Notes 原生工具类型；原生选区类型不匹配（圆形/魔术棒/对象等）时 fail-closed 忽略。
- `ControlProtocol` 新增允许 op `selectionmode`（`"selectionmode"`）与 extra `selectionMode`；`status` 广播额外返回 `selectionMode`，字符串状态包含 `selectionMode=...`。`ControlActivity` 显示该状态并提供同控制通道的关闭/矩形/套索按钮（明确标注**只是控制通道回退，不算工具栏入口**）。

## 3. 公式逐笔笔画对象（不再插图）

新增纯 Java `core/FormulaTracer`：

- 输入：`byte[] mask`（非零为墨迹）、宽高、目标 `Geom.Box`、颜色、笔宽。
- 有界校验：`MAX_WIDTH=2048`、`MAX_HEIGHT=1024`、`MAX_PIXELS=2_000_000`、`MAX_STROKES=400`、`MAX_POINTS_PER_STROKE=1024`、`MAX_TOTAL_POINTS=30000`；超宽/超高/超像素/空图/全白/超笔画/超点数抛异常（fail-closed 保留原笔迹）。
- 算法：Zhang-Suen 细化到单像素骨架（最多 64 轮）→ 去角对角冗余边的 8 邻接图 → 端点/分叉节点间折线遍历（闭合环单独遍历）→ Ramer-Douglas-Peucker（0.75px）简化 → 归一化等比映射到 `FormulaPlacement.fit(...)` 目标框（保持原宽高比、垂直居中、保留左起点）→ 线宽 `clampPenSize` 到 [1, 20]（默认 6）→ 每折线生成一个 `StrokeSpec`（`GlyphRenderer.FIXED_PEN_NAME` = InkPen2、当前笔画颜色、pressure=1.0、时间戳递增、点数有界）。
- `FangSongModule.buildFormulaObjectsLocked`：继续用 HME `SpenHmeRecognizerLatex` 识别与 `SpenHmeRenderer` 布局/渲染出透明底 bitmap（`FormulaSizing` 高度字号、`FormulaGate.isUsableLayout` 不变）；把 alpha≥32 的像素作为 mask 交给 `FormulaTracer`，把返回的每个 `StrokeSpec` 经 `SamsungBridge.createStroke` 创建真实 `SpenObjectStroke`（校验 `SamsungBridge.isStroke(stroke)`，否则抛错），返回对象列表。  
  **没有 `SpenObjectImage`、没有位图插入、没有公式/矢量容器对象**；`SamsungBridge.createFormulaImage` 已删除。生成的公式笔画与中文生成笔画共用同一个 `Converter.FormulaFactory -> Replacement.replace` append-first 事务与 observer/undo。
- 追踪失败（超限、空图、无笔画、HME 异常、门禁拒绝）由既有 `Converter` 公式失败路径 catch 并保留全部原笔迹，日志只记录阶段/异常/计数，不记录用户手写内容。

### 纯 Java 单测（`tests/.../CoreTests.java`）

- `testFormulaTracerV118`：横线/分式横线、括号分离、分式上中下分离、相邻字/上标独立、空/全白/超限拒绝、单点、clamp、退化目标框、`StrokeSpec` 元数据；真实墨迹 mask fixture 统计见 `evidence/v118/formula-trace-fixtures.log`（13 个 `cb_F01..F13` 全部在 17–137ms 内追踪为 27–100 条笔画、点数 185–614，全部在 `FormulaTracer` 上限内；仅为纯 Java tracer 证据，不是真机 HME 渲染）。
- `testConverterFormulaVectorV118`：通过真实 `Converter` 公式路径，`FormulaFactory` 返回由 `FormulaTracer` 追踪出的多条 `Stroke` 对象（≥3 条）；验证一个 append-first 事务删除原笔迹、加入多条笔画、页面只含笔画对象，并验证反向 `Replacement.replace` 撤销恢复原笔迹。

## 4. 矩形框选 / 套索区域转换

新增核心（纯 Java，已单测）：

- `core/SelectionMode`：模式常量/循环/类型映射与匹配。
- `core/SelectionPolicy.check(Observation)`：只有同时在区域模式 + `selectionType` 与当前模式匹配 + 恰好 1 个页面 + 选中数量>0 + 全部是 stroke + 页面是当前活动页 + 全部对象仍在活体页 + 无重复对象，才返回 null；否则返回稳定原因（`mode-not-area` / `selection-type-mismatch` / `cross-page-or-no-page` / `empty-selection` / `contains-non-stroke` / `page-not-active` / `object-not-on-live-page` / `duplicate-objects`），**全部保留原笔迹**。
- `core/SelectionBatch.convert(...)`：把选中笔画按 `Geom.splitSpatialGroups` 分成空间行，每一行经调用者 Planner 生成 `Plan(originals, additions, text)`；要求每行 originals 恰好覆盖该行、所有行 originals 恰好覆盖整个选择，任何失败/缺覆盖/非笔画/异常都在**真正修改页面之前**中止；全部成功后只调用**一次** `Replacement.replace(allOriginals, allAdditions, page, observer)`。因此一次区域操作 = 一个 append-first 事务 = 一条 undo 记录，多行中文+公式也一次提交。
- `core/ToolbarChain.appendUnique(int[] chain, int id)`：生成在现有 toolbar chain 后追加一个非零、不重复 id 的新数组；非法 id/重复返回 null，工具栏入口 fail-closed 不加。

`FangSongModule` 接入：

- 通过 `SpenObjectSelectListenerImpl.onObjectSelected` after hook 接收宿主真实回调；仅当 `selectionMode` 为 `rect`/`lasso`、`selected=true` 且当前原生工具类型映射与模式完全匹配时记录并排定转换；`selected=false` 清除待处理；类型不匹配/模式 off 仅记日志忽略。
- 选择回调后先取消旧的 pending 并等待 `SELECTION_SETTLE_MS=350ms` 静默期；切换模式、取消选择或追踪到原生工具类型变化都会取消 pending。
- 到期后在主 looper `performSelectionConversionLocked`：重新验证当前 pattern（页面对象刚好 1 个且与 Notes 跟踪的活动页 wrapper/id/handle 一致、活动页 `getObjectList` 中所有选中对象仍在且全是 stroke、无重复），`SelectionPolicy` 不通过则 `selection: action rejected reason=...` 并保持所有墨迹；通过后 `modifying=true`，用 `planSelectionLineLocked` 构造每行 Converter（**独立 collecting PageOps，不触碰真实页面**；字体/字形/公式/HME/OCR refiner/门禁与普通转换同一套，并显式启用混排/公式门禁以支持显式选择公式——安全门禁仍生效），每行计划对象全部必须为 `SamsungBridge.isStroke`（不允许任何 image/bitmap 返回值混入），最后 `SelectionBatch.convert` 一次性真实提交；observer 对整批原笔画抓 `StrokeData` 快照并 `pushUndo` 一条。
- 成功后 `refreshLastListForceLocked`、`autoBaseline=liveCount`、`pageTracker.forceBaseline(..., "selection-mode")`、清除 pending/防抖；失败/回滚不完整重置 baseline 并保留/恢复原笔迹。
- 日志明确：`selection: native-tool type=... selectionType=...`、`selection: callback mode=rect type=SELECT_TYPE_RECTANGLE pages=1 objects=N settleMs=350`、`selection: action rejected reason=...`、`selection: action ok mode=... selected=N lines=L removed=R addedStrokes=A undoDepth=D baseline=B`（无用户文字/位图）。
- **自动模式暂停**：`selectionMode` 为 `rect`/`lasso` 时，`scheduleAutoLocked` 取消 pending/防抖、清空 pending 并把 baseline 同步为当前活体数；`processNewGroupLocked` 双重 early-return；切回 `off` 时重设 baseline 为当前活体数，旧墨迹不会被自动转换。

### 选择/批处理/工具栏链单测

- `testSelectionModeAndPolicyV118`：模式循环/匹配/未知回退、开关 `on` 同时接受矩形与套索并拒绝圆形、`on/off` 互切与旧值 `rect`→off、原生工具类型映射（rect/lasso/circle/未知）、SelectionPolicy 的正常 rect/lasso 与全部 9 类拒绝原因、`ToolbarChain` 追加/锚点后插入/锚点缺失落到可见链首/重复与零 id 拒绝、`SelectionBinding` 回调 wrapper 别名解析/缺失对象拒绝/重复映射检测/空选择。
- `SelectionPages` 回归：真机形状 `76 页/76 对象`（同页重复引用）按身份归并为一页且零页面回读；无身份但内容对应的多 wrapper 经内容回读归并（每个不同 wrapper 只读一次）；只有完整持有全部选中对象的那一页被保留；跨两页的选中仍返回 `cross-page`；超过 `MAX_CONTENT_PAGES` 的不可识别 wrapper 直接 fail-closed 且不回读；页/对象数量不匹配、null 页、缺页分别返回稳定原因。
- `testSelectionBatchV118`：两行选择 → 仅一次 `Replacement.replace`（所有 append 在所有 remove 之前）、一条 observer/undo 事件；undo 恢复；任一行计划失败整批不触碰页面；部分覆盖拒绝；重复选择拒绝；丢失对象/不可分组拒绝；追加失败时已追加对象回滚且页面保持原样、observer 收到 rolledBack。

## 5. 控制面/持久化

- `ControlProtocol`：`OP_SELECTION_MODE = "selectionmode"`，`EXTRA_SELECTION_MODE = "selectionMode"`，加入 `ALLOWED_OPS`；没有新增危险 op。
- `FangSongModule.handleBroadcast`：`status` 的 state 字符串与 extras 返回 `selectionMode`；未知值拒绝并返回当前值；合法值调用 `setSelectionModeLocked` 并持久化。`loadSettingsLocked` 读取 `selectionMode`，默认 `off`。
- `ControlActivity`：新增状态显示与「关闭/矩形框选/套索框选」按钮（走同一签名权限有序广播 + 返回确认），页面文案明确它不是工具栏入口。
- 工具栏按钮与 ControlActivity 操作都更新同一 `selectionMode` 字段、写同一偏好、更新按钮文案与状态。

## 6. 本轮验证结果（全部为主机/源码/静态，非真机交互）

- `bash test.sh`：`OK: 7352 assertions passed`（`evidence/v118/test.log`），随后 `tools/check_control_security.sh` 输出 `CONTROL_STATIC_CHECKS_OK: ... formula_vector_trace_v118, selection_mode_toolbar_v118, selection_single_transaction_v118 (source/static only)`。
- `bash build.sh`：产物 `build/fangsong-p0.apk`，**23,708,488 字节**，SHA-256 **`1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`**，`versionCode 118` / `versionName 6.0-safety-r19`，仍使用原 `build/ks.jks` 签名证书 SHA-256 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`（`evidence/v118/apk-signature.log`、`apk-badging.txt`、`apk-contents.txt`、`apk.sha256`）。
- `bash tools/ocr/check_android_packaging.sh`：`PACKAGING_CHECKS_OK`（模型/字典/ARM64 ORT 依赖闭包/`:ocr` 服务/签名；`evidence/v118/packaging-check.log`）。
- `evidence/v118/notes-api-evidence.txt`：已安装 Notes APK 的 `HwToolbarMenu` / `HwToolbarOrderManager`、`SpenObjectSelectListenerImpl` / 宿主回调、`WritingToolManager` 与 `SpenSettingSelectionInfo.TYPE_*`、`SpenHmeRenderer` 仅 bitmap API 的只读反汇编证据。
- `evidence/v118/device-failure-and-fix.txt`：前一版 v118 在真机出现的工具栏 ConstraintLayout 崩溃与选择监听 `InvocationTargetException` 原始日志，以及本轮对应源码修复（明确标记尚未真机验证）。

## 7. 仍需真机确认（不能由本 chroot 替代）

本轮**没有**安装修订版 APK、没有启动或重启 Notes、没有点击/滑动/输入、没有读写用户笔记（`sdoc.db` 未触碰）。需要协调者/用户在允许并备份后按下列最小步骤真机验收并记录返回日志：

1. **安装与加载**：从列表页安全重开 Notes；确认 `FangSong` 日志出现 `handleLoadPackage Notes v118`、`hooked SpenWPage... v118`、`hooked WritingToolManager.setSelectionSettingInfo selection tracker v118`、`hooked SpenObjectSelectListenerImpl.onObjectSelected observer v118`、`hooked HwToolbarOrderManager.buildItemViewByOrder toolbar entry v118`、`toolbar: selection entry added container=ConstraintLayout chainIds=... viewId=... label=仿宋:关闭`。若出现 `toolbar hook unavailable` / `mItemContainer is not a ConstraintLayout` / `selection observer unavailable` 等 fail-closed 日志，说明 installed Notes 方法/字段与只读反汇编存在差异，需要按完整日志定位；此时不得声称工具栏/选择已完成。
2. **崩溃复查**：进入手写编辑页、旋转/调整分屏触发 `HwToolbarOrderManager$1.onLayoutChange -> applyGapMargin -> connectConstraint`，确认不再出现 `All children of ConstraintLayout must have ids to use ConstraintSet`，按钮位置在真实工具栏链内且不遮住现有笔/橡皮按钮。
3. **模式开关与尺寸**：进入编辑器后确认日志 `toolbar: entry size=WxH parent=WxH`，入口尺寸应与原生图标项一致（32dp 量级），横/竖栏都不被撑宽、原生图标不再被裁切，且入口就在原生选择工具旁（无需滚到底）。点该开关：`selection: mode=on ... autoPaused=true`，再点一次 `mode=off ... autoPaused=false autoEnabled=<开启前的值>`；`ControlActivity` 状态页 `selectionMode` 与 `status` 广播一致。
4. **矩形选择**：开关打开后直接用 Notes 原生矩形选择选中一段多行中文+公式（抬起后等 350ms）：应看到 `selection: callback mode=on type=SELECT_TYPE_RECTANGLE pages=76 pagesDistinct=1 verifiedByContent=true objects=76 ...`，随后 `selection: action ok mode=on ... lines=N removed=... addedStrokes=... undoDepth=1`。逐笔擦除、追加、撤销；确认原笔迹/公式恢复且无图片对象。若 `selection: action rejected reason=...` 按原因定位（不修改阈值放行）。
5. **套索选择**：开关保持打开，用原生套索选一条多笔公式：应显示 `type=SELECT_TYPE_LASSO pages=62 pagesDistinct=1` 且只出现一次 `selection: action ok`，公式生成多个普通笔画（`addedStrokes` 应为多个、`undoDepth` +1），逐笔可擦除/追加/撤销；不可出现 image/图片对象。真实跨页选择应仍返回 `reason=cross-page` 且不改动任何墨迹。
6. **自动模式与擦写**：切回「仿宋:关闭」后复现「连续写字 → 中途橡皮擦删掉部分 → 继续写完」；检查日志有 `ocr-engine loaded/warmed`、`ocr-ipc recognize ok`、`ocr: applied=true`（或新 `ocr_error:<类别>`），并确认只处理原页存活新增笔画、一次事务、无重复/丢批次/提前转换。
7. **仍需保留的限制**：真实 selection callback 的触发次数/时机（宿主实现可能有额外回调）、`SELECTION_SETTLE_MS=350` 是否足够避开拖动中间态、原生工具类型跟踪与宿主回调到达的时序、真实 HME 公式位图经 `FormulaTracer` 后的笔画数量/观感/擦除体验、以及工具栏入口在横竖屏/拆分屏/多窗口下 `buildItemViewByOrder` 的调用次数和链长度变化，都需要上述真机步骤确认后再更新本文件。


## 8. 真机第三轮修订：显式选区数学保护 + OCR 预热

真机证据（`evidence/v118/device-failure-and-fix.txt` G/H）：
- 开关尺寸 68×68、竖工具栏恢复宽度，开关 on 生效；套索第二页同页选区 `pages=34→1`，一次提交 34→66、undoDepth=1。
- 但数学选区被 HWR 拆成 `lim` + 错误汉字「双引号加强加的和」，两段各自部分 trace 后其余被当 CJK 写回。

修订：
1. 新增 `core/SelectionMath`：上下标（小笔画相对行中心偏移并与大笔画横向重叠）与分式横线（宽扁笔画上下都有墨）识别二维数学结构；`protectedMask` 把堆叠核心与空间相邻的数学笔画（如 `lim` 主体）扩成保护簇；`isCredibleMath/hasLatexCommand` 判断 HME 结果是否真有数学命令/运算符。
2. `Converter.convertSelectionWholeGroupFormula` + `SelectionBatch.Planner.planGroup` + `FangSongModule.planSelectionGroupFormulaLocked`：显式选区在拆分成空间行**之前**先整组尝试 HME（上下标/分式不再被行拆分压平）；整组数学占优且结果可信时一次事务替换整组；整组数学占优但 HME 不可信时返回 `math-group-untrusted-keep-ink`，保留全部原笔迹，绝不把数学子块的错误 HWR 汉字写回。
3. `Converter.convertSelectionLine`：逐行阶段对保护簇只保留不改写；真实中文+公式混排（非数学占优）走 `protected-text` 计划，CJK 文本段照常转换、数学簇保护；纯数学无文本时整行 kept。
4. `SelectionBatch` 支持 `Plan.kept` 与 kept-only 行，仍保证一条 append-first 事务/一条 undo；整组无可信结果时不动页面并记录 `selection: action kept math structure`。
5. `MixedFormulaPlanner.plan(..., formulaSegmentsAllowed=false)`：显式选区中无二维数学结构时，数字/标点/字母作为普通文本（不送 HME、不制造公式歧义）；`「2、内去,外点..」` 这类编号标题走普通 CJK 文本计划，不再整区拒绝。
6. OCR 预热：`warmOcrForAreaLocked()` 在打开选区开关或工具栏出现在编辑器时后台 `ensureBound`+`warmUp`；选区回调 350ms settle 期间 `prefetchSelectionOcrLocked` 后台预取选区行图，不增加主线程等待（`MAIN_THREAD_WAIT_MS=200` 上限不变）。

回归：`SelectionMath` 上下标/分式/保护簇/编号非数学；整组公式优先、混合中文+公式保护、纯数学 kept、编号标题普通文本；`SelectionBatch` 整组计划/回退/kept 覆盖；`MixedFormulaPlanner` formulaSegmentsAllowed=false。测试总数 `7159`。


## 9. 真机第四轮修订：整组 HME 上限、分簇保护、普通文本不被几何否决

真机证据（`evidence/v118/device-failure-and-fix.txt` J/K/L/M）：
- 34 笔极限式套索仍被拆成 4 笔 `lim` + 30 笔错读汉字，写回 `removed=17 added=39 keptMathStrokes=17`；
- 右页 134 笔两行真混排矩形被整体当 `math-group-untrusted-keep-ink`，提交耗时 17.5 秒；
- 87 笔混排套索因漏一笔 `partial-coverage` 整区失败；
- 纯编号标题「9. 多元函数的连续性」34 笔被几何直接判成数学，0.46 秒后 `group-not-convertible`；
- 5 笔 `x=1` 因无二维几何被硬走文本路径，公式完全没试 HME。

修订：
1. `SelectionMath` 重构为一次 `analyze()`：`mathMask`（绑定上下标 / 分式横线）才是数学证据，`boundCount` 单独暴露；普通汉字内部的竖笔重叠、单纯多竖直带（`bands`）不再算数学；`compact()` 要求数学簇宽度不超过行高 4 倍，宽标题因此不会成簇；新增 `MAX_WHOLE_STROKES = FormulaGate.MAX_STROKES`（64）与 `spatialRows() <= 2` 作为整组 HME 硬上限，134 笔/多行永不再送 HME。
2. `Converter.convertSelectionLine`：整组 HME 只在「简单单行公式读数含关系/运算符」或「compact 且 bound 的二维簇（读数非纯文本或数学占优）」时尝试；纯文本读数不再因几何被提前否决，编号标题走 HWR+OCR 文本判断。
3. 数学不可信时不再只保留部分：`math-keep` 让整组（含相邻基线与下标行）原样保留，`SelectionBatch` 支持 kept-only 整组计划，页面不动并记 `selection: action kept math structure`。
4. `convertTextRunsOnly` 改为可跳过已保护的中间笔画：`withUnmappedProtected` 把未映射笔画纳入保护，`textRuns()` 只在缺口全部受保护时连接文本段，`buildCjkRun` 只用已映射笔画，因此 87 笔中漏一笔不再 `partial-coverage` 整区失败，也不会把半个字截坏。
5. 真实中文+公式混排（非数学占优）继续 `protected-text`：CJK 段一次事务转换、数学簇保留。

回归（`testSelectionHeadingAndBoundsV118`、`testSelectionSimpleFormulaV118`、`testSelectionBatchGroupAndMixedPlannerV118` 等，全部合成几何样本，不含原笔迹）：34 笔编号标题不调 HME 且按文本转换、134 笔两行不整组识别且文本仍转换并保持快速、单笔漏映射不再整区失败且漏映射笔画不被删除、不可信数学整组保留、5 笔 `x=1` 走 HME、编号标点不调 HME。


## 10. 真机第五轮修订：覆盖契约、整组 2D 数学保护、公式边界与冷启动自动偏好

真机（PID 30651，06:57–07:01）实证：
- `x=1` 5 笔成功转 12 根 InkPen2（保留）；
- 134 笔混排矩形从 17.5s 降到 0.88s，但 `line-0-partial-coverage`；
- 34 笔编号标题 `kept=0` 后 `line-0-partial-coverage`；
- 34 笔极限式套索分两行分别规划（先 lim 18 笔、后 30 笔当文本）→ `line-1-partial-coverage`；
- 29 笔纯嵌套极限被拆成两段独立公式且第二段越过选区覆盖邻接笔迹（设备端一次 Undo 已还原）；
- 冷启动 `settings loaded auto=true selectionMode=on`，首次关开关打出 `autoEnabled=false`（丢自动偏好）。

根因与修订：
1. **覆盖契约分歧**：`SelectionBatch` 要求每行 `originals ∪ kept == line`，而 `Converter` 只把保护掩码放进 `kept`，非 CJK/未转换/跳过字符的笔画既不在 originals 也不在 kept → partial-coverage。现在 `Converter` 用 `complement(valid, removed)` 显式返回「未替换即保留」的完整补集，插件行计划仍校验原件属于本行并与 kept 互斥；逐步统计 `total/removed/added/kept/covered` 只记计数不记用户文字。
2. **整组 2D 数学不再拆行**：`Converter.convertSelectionGroup` + 插件 `planSelectionGroupFormulaLocked` 先按整组判定；一旦 `probe.strong && boundCount>=2`（绑定上下标/分式横线）即视为一个 2D 数学组：外围有真实 CJK 文字时保护簇并只转换外围文字（`protected-text`）；否则在 ≤64 笔且 ≤2 行时整组 HME，可信则整组一次事务替换，不可信（或超限）则 `math-keep` 整组保留。整组被判数学后，行计划 `allowFormula=false`，禁止各行生成独立公式。
3. **公式布局边界**：新增 `FormulaPlacement.fitWithin`，显式选取转换时 `selectionFormulaBound` 为选区外接框，HME 渲染的公式笔画严格夹在选区内（宽高同时受选区框和比例约束），不会越界覆盖邻接笔迹。
4. **冷启动自动偏好**：`loadSettingsLocked` 同步 `autoEnabledBeforeArea = autoEnabled` 并置 `autoRestoreCaptured`，开关从 area→off 时恢复持久化的 auto 偏好（冷启动 on 且 auto=true/false 均正确恢复）。
5. 日志不再输出识别原文（`recog: textLen=... mappedChars=...`、行计划仅计数）。

回归：`testSelectionGroupContractV118`（整组公式、混合外围文字、整组不可信保留、补集覆盖、fitWithin 边界），冷启动 auto 同步与静态检查。


## 11. 真机第六轮修订：数学上下文门禁 + 逐字几何校验

真机 PID 14156 实证（07:13–07:16）：冷启动自动偏好恢复通过；x=1 5→12 保持；但 29/34 笔嵌套极限 `strong=false bound=8 rows=2` 被拆行各自公式并写回 78 笔（lim 与 x→x0 重叠）；34 笔含“和”被拆成独立 lim + 错转中文写回 56 笔；89 笔 `strong=false bound=32 rows=4` 多行碎片公式+CJK 写回 184 笔；134 笔混排虽覆盖通过但出现错字，34 笔标题把“性”拆成“小生”。

修订：
1. **不再以 compact 否决 bound 证据**：`SelectionMath.analyze` 中 `boundCount>=2`（绑定上下标/分式横线）直接判 `strong`，宽度只用于否决较弱的 stacked-pair 提示。29/34 的 bound=8 现在触发整组受控 HME（≤64 笔且 ≤2 行）或整组保留。
2. **数学上下文门禁**：新增 `SelectionMath.hasMathContext`（任意 bound 证据或 ≥4 个 stacked pair）；一旦存在数学上下文，整组先规划：外围真实 CJK 文字（字符 ink 完全在数学簇外）保护簇后转换，否则整组 HME，可信则整组一次事务替换、不可信或超限则 `math-keep` 整组保留；整组判数学后所有行计划 `allowFormula=false`，禁止子行独立公式或把未信任数学改写成 CJK。134/89 超过整组上限绝不整组 HME，只转换数学簇之外且映射可验证的文本。
3. **逐字几何校验 `TextRunGuard`**：转换前校验每个字符自身 ink box 的大小与宽高比（≈方形）且与邻字墨迹重叠 ≤30%，被误拆成两半的字（如“性”→“小生”）整段保留原笔迹、相邻正常字仍转换。
4. 新增通用几何回归：`testSelectionMathContextV118`（两行嵌套极限 bound 证据、四行超限整组保护、行计划禁 HME、整组可信一次事务）、单重极限 `lim_{p→p0} f(p)=A`（21 笔 bound=6，整组一次事务且下标不落入基线）、`testTextRunGuardV118`（拆分半宽字拒绝、外侧字接受）；日志新增 `selection: group math-context strokes/bound/strong/rows/cluster` 无个人内容。


## 12. 真机第七轮修订：分离外围文字保护 + 文本优先判定

真机 PID 25490（07:43–07:45）实证：纯单重极限 21 笔→59 笔、纯双重极限 29 笔→77 笔均整组正确（含两层下标与 f(x,y)），这条路径保留；134 笔与 89 笔约 0.9 秒保全成功。仍存问题：同式+右侧“和”34 笔整组把“和”变成 `2'`；`8. 二次极限` 19 笔 bound=3 被 HME 改成 `=12*2/p_R`；`9. 多元函数的连续性` 34 笔 bound=19 被整组当数学全保留。

修订：
1. `SelectionMath.separatedOutside`：非簇内笔画若其 ink box 与数学簇 box 完全分离（左右或上下不相交），判定为外围文字。强数学簇 + 存在分离外围 ink 时，只把簇内笔画送 HME，外围 ink 原样保留（`formula+kept`），不再让 HME 把连接字改写成撇号；簇内非簇笔画仍视为模糊混排，保守整组保留。
2. `SelectionMath.textDominantReading`：读数里 CJK 占比 ≥70% 且数学簇笔画 <25% 时判为文本（编号 CJK 标题的 bound 证据来自普通字形重叠），插件与 Converter 都在整组规划前用该判定短路到文本路径，`9. 多元函数…` 与 `8. 二次极限` 不再走 HME；编号与标点保持原笔迹。
3. 整组成功路径日志增加 `selection: group coverage removed/added/kept/total/covered` 计数（无个人内容）。

回归：`testSelectionMixedAndTextV118`（分离连接字保留且簇转换、CJK 标题不调 HME 且 textDominantReading 成立）、单重极限 `lim_{p→p0} f(p)=A` 簇转换+外围保留、整组可信一次事务、超限整组保留、`TextRunGuard` 拆分拒绝。


## 13. 真机第八轮修订：撤回几何拆分写回，文本证据优先

真机 PID 15636（07:59–08:01）实证：19 笔「8. 二次极限」仍送 HME 改成数学符号；34 笔「双重极限+和」数学簇吃掉全部 34 笔，输出仍把“和”变成 `2′`；29 笔纯双重极限被 `separatedOutside` 拆出 `f(x,y)` 与部分极限笔画，21→43 且双重下标被合并；34 笔编号中文标题也被送 HME 写回 56 根数学笔迹。

修订（收敛到最小修法）：
1. **撤回 r8 的几何拆分写回**：`Converter.convertSelectionGroup` 删除基于 `separatedOutside` 的簇子集 HME 与 `formula+kept` 写回路径，恢复 r7 的「可信整式整组 HME」——纯 21/29 笔真机已验证正确的路径不再被几何补集破坏。
2. **文本证据优先**：单行与整组都先跑 HWR/OCR；只要存在**有真实笔画映射的 CJK 字符**（`cjkMapped>=1`）或 `textDominantReading`，立即走文字路径并禁止 HME。19 笔 OCR 已对齐与 34 笔 count-mismatch 但仍有 CJK 映射的标题都因此走文本；`TextRunGuard` 继续拒绝明显拆字（“性→小生”）。
3. **数学簇不被 CJK 改写**：几何仍是数学形状但读数是文本时，只转换 ink 完全落在数学簇之外的字符，簇内 ink 原样保留；簇覆盖整组时整组保守保留（`math-keep`），不再为“全转”冒错写。
4. 整组 HME 始终使用全部选中笔画（≤64 笔且 ≤2 行），不再送几何子集。

回归：新增 `testSelectionDeviceCasesV118`（19 笔 CJK 不调 HME、34 笔标题不写公式对象、29 笔纯双重极限整组替换全部笔画、34 笔“极限+和”只转连接字且数学 ink 不动），并保留整组公式/超限整组保留/`TextRunGuard`/分离文本等旧回归；全部为合成几何，无原笔迹。


## 14. 真机第九轮修订：单行 CJK 行判定 + 决策日志

真机 PID 27081（08:09–08:11）实证：纯单重极限 21 笔整组 formula 59 正确；34 笔「双重极限+和」`math-keep` 整组 34 未改写（安全）。失败：19 笔「8. 二次极限」与 34 笔「9. 多元函数的连续性」都先被判 `math-context bound=3/19 strong=true`，随后 `group plan keep-whole mode=math-keep`，未转换任何文字。

根因：`textDominantReading` 要求 CJK 占比 ≥70% **且** 数学簇 <25% 笔画；真机 OCR 只对齐 1 字（`changed=1`）时 CJK 占比远低于 70%，几何簇又覆盖了大部分笔画，两个条件都不满足，于是仍然整组保留。

修订：
1. 新增 `SelectionMath.singleRowTextLine(text, strokes)`：读数含 ≥2 个 CJK 字符且 `spatialRows<=1`（真实二维数学必然跨行）即判普通文本行。插件整组规划与 `Converter.convertSelectionGroup` 都在数学上下文判定后立即用该规则短路到文本路径（`group plan text ...` / 返回 null），单行中文不再被 `math-keep` 卡住。
2. 文本路径仍严格：只有具备真实笔画映射的字符才转换，`TextRunGuard` 继续拒绝明显拆字；映射不足时保持原笔迹，不伪称已转换。
3. 决策日志（只报计数与判定）：`selection: group reading decision cjkChars=… rows=… textDominant=… singleRowText=… bound=…`、`selection: group text decision … reason=single-row-text|text-dominant`、`selection: line/group decision cjkChars=… cjkMapped=… textEvidence=… singleRowText=…`，不含识别原文。
4. 未改动：纯 21/29 笔整组 HME、34 笔混排整组保护、`x=1`、撤销/擦除恢复。

回归：新增 `testSelectionSingleRowTextV118`（19 笔单行 CJK 判文本、整组规划返回 null 且不调 HME、行计划不写公式对象、kept+removed 覆盖整行；两行堆叠表达式不被误判为文本行）。


## 15. 修订 11：证据规则与选择规模解耦（仅源码回归）

v10 装后一次真机尝试用旧坐标，页面已滚动导致实际只选中 6 笔（日志 `cjkChars=0`），不构成中文用例，未据此改动算法。

本轮只做两件事：
1. 决策日志加上选中规模：`selection: group reading decision objects=<n> cjkChars=… rows=… textDominant=… singleRowText=… bound=…`，便于真机按 `objects=19/34` 与 `cjkChars>0` 识别有效样本；仍不记录识别原文。
2. 新增 `testSelectionEvidenceRulesV118`：空读数/纯拉丁读数在同样几何下绝不判文本行（覆盖 6 笔残缺选择），同样几何下 CJK 读数才判文本；`singleRowTextLine` 要求 ≥2 个 CJK 字符，单字不足为证。规则只看读数与行数，不看笔画数或页面滚动位置。

真机复验前提：先把副本滚回原页面位置，只认 `selection: callback ... objects=19` 或 `objects=34` 且 `group reading decision cjkChars>0` 的记录。


## 16. 真机第十轮修订：单行文本行不再复用几何掩码 + 假 CJK 不否决整式 HME

真机 PID 19563（09:00–09:03）实证：21 笔单极限（cjkChars=0）与 x=1 正确且撤销恢复像素一致；但两个 20/35 笔标题被组计划判 `singleRowText=true` 后，行计划又复用几何数学掩码，`mode=keep whole line protected`、`kept=20/35`；准确 29 笔纯双重极限因读数含 2 个落在数学簇内部的假 CJK 被整组保留；34 笔「双重极限+和」整组保留正确。

修订：
1. 插件在整组被判文本（`!mathContext`）时置 `selectionGroupIsText`，把该标志传入行计划 `convertSelectionLine(line, allowFormula, ignoreMathMask)`；`ignoreMathMask=true` 时行计划不再用 `probe.strong && bound>=2` 的几何掩码保护整行，只保护未映射笔画与 `TextRunGuard` 拒绝的拆字，普通单行文字因此能真正转换，独立相交注记/未映射笔画保持原样。
2. 新增 `SelectionMath.cjkEvidenceSplit`：区分「ink 完全在数学簇外」的 CJK（独立文本证据）与「ink 落在簇内」的 CJK（公式被误读出的假 CJK）。整组规划只有簇外 CJK 或 `textDominantReading` 才判混排并整组保留；纯簇内假 CJK 不再否决可信整式 HME。日志新增 `selection: group cjk split outside=… inside=… mapped=…`（仅计数）。
3. 混排（二维数学+独立簇外文本）一律整组保留（`mixed math and text; keep whole group`），不做几何子集截取；纯 21/29 笔整式整组 HME 与 x=1 不变，超限整组保留。

回归：新增 `testSelectionTextLineMaskV118`（几何掩码单用会整行保留、文本决策忽略掩码后转换、相交注记不删、coverage 完整）、`testSelectionClusterFakeCjkV118`（簇内假 CJK 不阻止整组 HME、簇外独立 CJK 判混排整组保留）、`testSelectionRegressionSetV118`（21 笔单极限整组+一次撤销恢复原件、x=1 走 HME、超限整组保留）。


## 17. 真机第十一轮修订：锚点证据替代扩展包络 + 离群长线不污染逐字校验

真机 PID 31442（09:14）实证：34 笔独立中文标题正确写回 7 字；21/29 笔纯极限 59/77 笔保留下标；x=1 转 12 笔；全部一次撤销像素一致。缺陷：34 笔「双重极限+连接字」`cluster=351x91` 扩展后把连接字吞进簇内（`outside=0 inside=3`），可信 HME 把连接字写成 `2′`；20/35 笔带相交长线标题仍全保留。

修订：
1. **锚点盒判定 CJK 证据**：`SelectionMath.cjkEvidenceSplit` 改用 `mathMask` 生成的绑定锚点盒（上下标/分式横线的实际墨迹），不再用 grow 后的扩展簇。只有字符 ink 与锚点盒重叠才判 `inside`（假 CJK）；簇外独立文字（如右侧连接字）计 `outside>=1`，整组混排走 `math-keep`。纯 29 笔公式的簇内假 CJK 仍 `outside=0`，整组 HME 不受影响。
2. **离群长线不污染 TextRunGuard**：改为两遍校验——先做尺寸/宽高比筛选（超长相交线识别出的巨大字符自己判离群），重叠检查只在尺寸通过的字符之间进行，避免一个离群框否决整行正常字；长线笔画未映射被保护，其他映射字正常转换。
3. 未改动：21/29 笔整组公式、34 笔混排整组保护、x=1、一次撤销/擦除恢复、超限整组保留。

回归：新增 `testSelectionAnchorAndLongLineV118`（公式+连接字按锚点判混排整组保留、纯公式簇内假 CJK 仍整组转换、相交长线被拒但邻居字通过且长线不被删除）。


## 18. 真机第十二轮修订：注记笔画剔除后重新识别（单行中文路径）

真机 PID 8213（09:21）实证：34 笔无相交线标题、21/29 笔纯公式、x=1、34 笔混排 `outside=1` 整组保留、90 笔混排约 1.1s 整组保留、工具栏 on/off、橡皮擦除转换笔画均通过。缺陷：35 笔标题带一条贯穿整行的独立斜线，`cjk=9/mapped=9`，写回 29 删 63 加，原文「多元函数的连续性」变成「多兔函数的连续…」；20 笔题头带长斜线仍全保留。

修订：
1. 新增 `SelectionMath.annotationMask`：纯几何判定「长、直、且路径近距离穿过 ≥3 条其他笔画」的笔画为注记（长直比 ≥3.5、长度 ≥2 倍行尺寸、`straight ≥0.95`、按点到折线距离判定穿越，避免零高度笔画漏判）。无字串/笔数/坐标假设。
2. 单行文本路径（`ignoreMathMask=true`）若检出注记笔画，走 `Converter.convertTextLineWithoutAnnotations`：注记笔画**不进入 HWR/OCR 输入**，其余干净墨迹重新识别并按既有映射+`TextRunGuard` 规则转换；注记笔画**始终 kept、永不删除**；干净读数无文本证据时整行保留，不做猜测。
3. 覆盖不变量保持：`removed ∪ kept == 整行`，并校验相等；新增日志 `selection: line annotation-excluded annotations=N removed=N keptChars=N`（仅计数）。
4. 未改动：21/29 笔整组公式、34 笔混排锚点判据、x=1、超限整组保留、一次撤销/擦除。

回归：新增 `testSelectionAnnotationLineV118`（仅长斜线被判注记、其余字笔画不被误判、去线后标题转换且斜线不删、干净读数无证据时整行保留、无注记的普通编号标题照常转换、覆盖率完整）。


## 19. 真机第十三轮修订：带跨字注记的单行整行保留

真机 PID 17213（09:31）实证：r14 在剔除注记后重新识别仍写错——20 笔题头 `annotations=1 removed=17 added=28 kept=3`，末字被改错；35 笔标题 `OCR count mismatch`、`annotations=1 removed=32 added=65 kept=3`，末字被拆写成两字。说明「去线 + 计数对齐 + applied=true」都不是正确证据。

修订（安全收敛）：
1. 单行文本路径一旦检测到跨字注记（`SelectionMath.annotationMask` 命中），**整行保留原笔迹**，注记同样保留，不写回任何字符；不再走「剔除注记后重识别」的写回路径（`convertTextLineWithoutAnnotations` 已删除）。
2. 新增仅计数日志 `selection: line annotation-excluded annotations=N removed=0 keptChars=N reason=annotation-line`，说明保留原因且不含识别原文。
3. 未改动：无注记的普通中文/编号标题照常转换、21/29 笔纯公式整组、34/90 笔混排整组保留、`x=1`、超限整组保留、一次撤销与橡皮擦除路径。

回归：新增 `testSelectionAnnotatedLineKeepV118`（20 笔题头与 35 笔标题两种真实形状均整行保留且不写回、无注记的同几何标题照常转换、注记笔画计入 kept），并更新原注记回归为「整行保留」语义。


## 20. 工具栏交互改版：主开关 + 锚定详情面板

用户纠正了工具栏交互，本轮只改入口交互与设置模型，既有 r15 中文/公式/混排/斜线保留/撤销/橡皮安全逻辑不动。

1. **位置**：主入口不再插在原生选择工具旁，改为追加到真实工具栏链末尾（`ToolbarChain.appendUnique`，竖排工具栏即现有按钮列表下方），同时支持纵向 `LinearLayout` 容器末尾追加；不建悬浮窗、不用 Activity 冒充、不抢前台。日志 `toolbar: entry added container=… chainIds=… index=… count=… enabled=…` 与 `toolbar: entry size=WxH parent=WxH index=… count=…` 用于真机核对底部位置与尺寸。
2. **主入口语义**：`core/ConversionSettings` + `core/ToolbarEntryModel`。主区域点击只切换「仿宋转换总开关」（`enabled`），标签显示 `仿宋开/仿宋关` 并带完整无障碍描述；主按钮不再驱动选区模式。首次点击只切总开关。
3. **详情面板**：同一真实工具栏 item 内为主开关区 + 小箭头详情区；点击箭头用锚定在 item 下方的 `PopupWindow`（`showAsDropDown(anchor,0,0)`，非悬浮窗、无新入口）展开设置面板，含总开关、自动停笔转换、公式转换、选区转换、选区方式（矩形/套索）。每项改动立即写入 `fangsong` SharedPreferences（`enabled/auto/formula/selectionEnabled/preferredSelection`）；点主区域或外部关闭面板回到 Notes，面板打开不暂停后台、不切页。
4. **选区偏好**：选区总开关开启时同时接受矩形与套索（`selectionModeKey()` 为 `on`），`preferredSelection` 记录矩形/套索偏好并通过原生 `setSelectionSettingInfo` 同步给 Notes；矩形/套索只是选区设置，不是总开关状态。
5. **兼容**：`ControlProtocol` 旧 op（on/off/formula/selectionmode）会同步 `conversionSettings`；总开关关闭时自动转换与选区转换被 gate（`reason=master-off`），关闭保留 auto/formula 偏好，重新开启恢复。公式仍输出真实 InkPen2 笔画。

回归：新增 `testToolbarMasterAndPanelV118`（总开关默认/标签/无障碍描述、首次点击只切总开关且不改选区模式、箭头开合面板、面板 5 行、公式/选区开关、矩形/套索偏好切换与非法值忽略、总开关关闭阻断转换且保留偏好、重新开启恢复）；既有选择/公式/混排/斜线/撤销/OCR 回归全部保留。


## 21. 真机 r20 修订：明确“详情”入口与设置面板可见性

用户真机反馈原话：“哪有详情页啊，只有开和关啊”。r19 候选 `1e81690f` 的真实层级显示：入口位于竖向工具栏滚动链末尾（约 y=1972–2040，视口到 1688，必须滚到底才见），入口内主文本约 58×42px，详情区域只是 16×26px 的裸“▾”，用户完全找不到详情。本轮只做定向纠偏，保留 r19 已验证的转换、撤销、橡皮与安全门禁，不改核心识别/写回算法。

1. **位置不变**：入口仍追加在真实竖向工具栏链末尾/底部（`ToolbarChain.appendUnique` / 纵向 `LinearLayout` 末尾追加），不插回原生选区工具旁，不新建悬浮窗/Activity。
2. **同一工具栏项内两个独立点击区**：
   - 主区：显示 `仿宋 开` / `仿宋 关`（9sp 粗体，开启深绿底白字 / 关闭深灰底灰字，视觉明显区分），无障碍描述为“仿宋转换：开/关，点击切换”。点击只切换转换总开关，不展开详情、不修改选区/公式设置（`ToolbarEntryModel.onMainClick` 始终只切总开关并清除打开状态）。
   - 详情区：主区下方占满整项宽度的明确按钮，文字 `详情 ▾`（11sp 粗体，浅灰底/深色字与主区分隔），高度 48px（≥44–48px），无障碍描述“展开仿宋转换详情”。点击只展开/收起面板，绝不切换总开关。
   - 入口总尺寸 68×112px（主区 68×64 + 详情区 68×48，处于允许的 104–116px 区间），保持 68px 工具栏宽度、不裁切不重叠。`core/ToolbarLayoutSpec` 固化尺寸契约，日志 `toolbar: entry size=WxH main=WxH detail=WxH ...` 记录实际宽高。
3. **面板内容与触控**：标题“仿宋转换设置”，5 行：总开关、自动停笔转换、公式转换、选区转换、选区方式（矩形/套索）。每行最小高度 48dp，状态用明确文字/标记（开/关、●/○）显示，点击立即持久化并刷新面板；非法偏好值（如 circle）直接忽略而不回退成矩形（`ConversionSettings.setPreferred` 只接受 rect/lasso）。
4. **面板完整可见**：先测量面板内容与可见窗口（`getWindowVisibleDisplayFrame`），`core/PanelLayout.position` 优先放在锚点右侧、空间不足回退左侧，并对水平/垂直双向 clamp（保留 8dp 边距），再用 `PopupWindow.showAtLocation` 定位；不再盲目 `showAsDropDown` 到屏幕外。PopupWindow 设置 `focusable=true`、`outsideTouchable=true`、非空 `ColorDrawable` 背景与 `OnDismissListener`，点外部或返回键关闭，不穿透到笔记、不切页、不暂停后台。
5. **偏好与兼容不变**：`enabled/auto/formula/selectionEnabled/preferredSelection` 键与语义保持不变；总开关关闭仍阻断转换并保留偏好，重开恢复；矩形/套索偏好仍经原生 `setSelectionSettingInfo` 同步；r15/r18 的中文、公式、混排、斜线保留、原生撤销和橡皮逻辑未改动；r19 工作树改动全部保留、未 reset。
6. **回归与静态检查**：新增 `testToolbarVisibilityV118`（两点击区独立、详情标签不再是裸箭头、68px 宽/104–116px 高/详情≥44px/11sp、主区不展开详情、详情不切总开关、面板 5 行与开/关/●/○、非法偏好忽略、锚点右侧定位与底部/右侧 clamp、全可见性）；更新 `testToolbarMasterAndPanelV118` 标签/无障碍断言；静态检查新增 `toolbar_visibility_r20`（禁止裸 `▾`、禁止盲目 `showAsDropDown(`、要求 `showAtLocation`/`PanelLayout.position`/`setOutsideTouchable(true)`/`setFocusable(true)`/背景与 dismiss 监听/`ToolbarLayoutSpec` 尺寸/`setMinimumHeight` 48dp/粗体/entry-main-detail 尺寸日志）。为允许需求指定的 UI 文案“详情”，静态检查在 OCR 人名硬编码禁令前仅剔除“详情”这一整词，其余单字“情/倩/卢/玉”禁令不变。
7. **验证结果**：`bash test.sh` → `OK: 7423 assertions passed`（原 7352 断言无回退）并输出 `CONTROL_STATIC_CHECKS_OK: ..., selection_single_transaction_v118, toolbar_visibility_r20, toolbar_prefs_persistence_r20 (source/static only)`；`bash build.sh` → `build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `426a45036dddeb0c1c2ed49a2a93306e489fd2c5f230076b890c3be814c4c096`，`versionCode 118` / `versionName 6.0-safety-r20`，签名证书仍 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`；`tools/ocr/check_android_packaging.sh` 通过（`evidence/v118/` 已更新 `test.log`、`build.log`、`apk-badging.txt`、`apk-signature.log`、`apk-contents.txt`、`apk.sha256`、`packaging-check.log`）。
8. **仍待真机验收（本轮未安装/未触屏/未操作前台）**：入口仍在竖排工具栏底部、实际日志 `entry=68x112 main=68x64 detail=68x48` 且无裁切重叠；`仿宋 开/关` 与 `详情 ▾` 清晰可见；点主区只切总开关、点详情展开面板；面板标题/5 行/48dp 行高/开-关与●-○标记；入口靠底部时面板出现在锚点右侧并完整留在屏幕内；点外部/返回键关闭且不穿透、不切页；重启 Notes 后偏好保持、总开关关闭阻断并恢复偏好；选区/公式/撤销/橡皮回归不变。**本轮不声称真机通过。**


## 22. r20 后续修复：总开关关闭不覆盖 auto/formula 用户偏好

`applyConversionSettingsLocked` 在总开关关闭时先把运行时 `autoEnabled/formulaEnabled` 置 false，随后却用这两个运行时值调用 `saveAutoLocked(autoEnabled)` / `saveBoolLocked(KEY_FORMULA, formulaEnabled)`，把用户期望的 auto/formula 偏好也写成 false；Notes 在总开关关闭期间重启后，重新打开总开关无法恢复用户之前的选择。

修复：
1. `ConversionSettings` 新增 `runtimeAutoEnabled()` / `runtimeFormulaEnabled()`（`enabled && auto`、`enabled && formula`），总开关关闭时运行时仍严格为 false；`applyConversionSettingsLocked` 用这两个 gate 计算运行时状态，并持久化 `conversionSettings.auto` 与 `conversionSettings.formula` 作为用户期望偏好。
2. `loadSettingsLocked` 行为保持不变：仍先读取 `auto/formula` 到 `conversionSettings.auto/formula`，总开关关闭时仅把运行时 `autoEnabled/formulaEnabled/selectionMode` gate 为 false/OFF，不改写期望偏好。
3. 回归：新增 JVM `testConversionPreferencePersistenceR20`（auto/formula/selection 期望为 on → 总开关 off 运行时全阻断且持久化期望不变 → 模拟重启加载仍 off 且阻断 → 重新开总开关恢复 auto/formula/selection）与静态检查 `toolbar_prefs_persistence_r20`（要求持久化 `conversionSettings.auto/formula`、禁止写回运行时 `autoEnabled/formulaEnabled`、要求 `loadSettingsLocked` gate/恢复逻辑保持）。r20 工具栏改动全部保留。
4. 验证：`bash test.sh` → `OK: 7423 assertions passed` + 静态检查通过；`bash build.sh` → `build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `426a45036dddeb0c1c2ed49a2a93306e489fd2c5f230076b890c3be814c4c096`，versionCode 118 / versionName `6.0-safety-r20`，签名证书仍 `e055b368…fe70`；`tools/ocr/check_android_packaging.sh` 通过（`evidence/v118/` 日志与哈希已更新）。仍未安装、未操作真机/Notes、未提交。


## 23. 真机 r21 修订：普通单行不再无条件 math-keep + 单行 OCR 空间救援

真机 r20 日志（用户反馈：详情面板打开选区开关后，原生矩形/套索选墨迹没有任何变化）：
- 26 笔单行矩形：`selection: callback ... objects=26` → `group plan text strokes=26 strong=false bound=0 rows=1` → `recog: added=26 textLen=19 mappedChars=19` → `ocr: applied=false reason=ocr_count_mismatch changed=0` → `line decision cjkChars=0 cjkMapped=0 textEvidence=false singleRowText=false` → `line plan mode=math-keep kept=26 (whole line protected)` → `action kept math structure ... keptMathStrokes=26`。
- 单对象选区：`objects=1` → `action rejected reason=contains-non-stroke selected=1 strokes=0`。

根因与修订：
1. **普通单行不再被未证明的 HME 尝试卡成 math-keep**（`Converter.convertSelectionLine`）：
   - `convertWholeSelectionFormula` 显式区分 `stacked`（真实二维几何）与 `allowSimpleFormula`（HWR 读数含数学运算符/关系符的简单单行公式）。可信 HME 结果即使没有反斜杠命令、没有上下标/分式几何（如 `x=1`）也可通过；`not-credible` / `gate-rejected` / `no-command-no-stack` / `build-error` 等失败原因通过有界 ASCII 类别记录。
   - 当 HME 返回 null/不可信时，只有 `probe.strong && probe.boundCount >= 2` 的强二维数学结构才整行 `math-keep`；未证明二维结构的普通单行（例如 26 笔 CJK 行被 HWR 读出 `X=1` 类符号）回落到既有文本计划，不再无条件保留整行。一次行规划只尝试一次 HME（`formulaAttempted` 防止回落分支重复调用）。
   - 强二维公式整组/混排整组保护路径不变：`convertSelectionGroup`、整组 HME、混排 `math-keep` 与既有 21/29 笔纯公式行为全部保留。
2. **单行 OCR 整行空间回落**（`OcrTextAligner` + `OcrTextRefiner`）：
   - 仅在单空间行（`SelectionMath.spatialRows(points)==1`）、OCR 行置信度 ≥0.80、逐字置信度 ≥0.80 且逐字领先余量 ≥0.50、可见字全为 CJK（忽略空白）时启用；不再要求 HWR 有 CJK 或字数一致。
   - 用 `LineImage` 逆变换把 OCR 字符 x 区间映射回源坐标，再按笔画中心落入唯一字符区间分配；要求每个字符组非空、笔画索引连续且按字符顺序覆盖全部笔画恰好一次；用 `TextRunGuard` 验证字盒尺寸/宽高比/相邻重叠，并验证字盒中心/重叠与 OCR 区间一致；任何歧义（重叠区间、漏盖、乱序、字形不符）都返回拒绝类别并保留原墨迹，不猜测。
   - 接受时生成标准 `Converter.Recognition`（text/start/end 全覆盖），直接交给现有文本计划；仍走同一个 `Replacement.replace` append-first 事务与一条 undo。日志只记录 `ocr: spatial fallback accepted=... category=... chars=...`，不记录识别原文。
3. **有界无内容诊断**：
   - `selection: formula decision scope=... accepted=... reason=<ascii category>`（不记录 LaTeX/识别文本）。
   - `ocr: spatial fallback accepted=<bool> category=<ascii category> chars=<n>`（accept/reject 类别：`not_single_row` / `non_cjk` / `low_line_confidence` / `low_char_confidence` / `low_char_margin` / `mapping_ambiguous` / `mapping_uncovered` / `mapping_noncontiguous` / `mapping_order` / `mapping_coverage` / `glyph_geometry` / `geometry_mismatch` 等）。
   - `contains-non-stroke` 拒绝时新增 `nonStrokeClasses=<有界类名列表>`，只含对象类名、不读内容/不记录 ID 或文字。
4. **contains-non-stroke 检查结论**：只读反汇编确认已安装 Notes 存在 public final `SpenObjectContainer extends SpenObjectBase` 并提供 public `getObjectList()`；但模块现有单事务/undo 模型只对 `SpenObjectStroke` 做 `StrokeData` 快照与 `page.removeObject`，没有安全公开 API 在不删除容器内文本/图片子对象的前提下替换子笔画或恢复整个容器。因此本轮不实现容器解包，真实文本/图片/容器对象一律保持原样，仅记录类名并 fail-closed（见 `evidence/v118/notes-api-evidence.txt` 第 5 条）。
5. **回归与验证（仅主机/源码/静态）**：
   - 新增 `testSelectionOcrFallbackR21`：26 笔单行、HWR 19 字非 CJK 且字数不匹配、OCR 高置信 6 个 CJK 字 → 空间回落接受、文本计划一次转换、26 笔全部覆盖、单事务 append-first、一次撤销恢复原笔迹；歧义 OCR 区间 → `mapping_ambiguous` 保留墨迹；两行选区拒绝 `not_single_row`。
   - 新增 `testSelectionFormulaFallbackR21`：未证明单行 HME null/不可信不产生 `math-keep` 且只尝试一次；可信无命令/无二维几何的 `x=1` HME 结果正常转换；强二维整组与混排整组仍整组保留。
   - 静态检查新增 `selection_ocr_fallback_r21`、`formula_fallthrough_r21`、`nonstroke_class_log_r21`。
   - `bash test.sh` → `OK: 7467 assertions passed`（原 7423 无回退）+ 上述静态检查通过；`bash build.sh` → `build/fangsong-p0.apk` **23,712,584 字节**，SHA-256 **`8189a6d88caab9b89b2624c859c1d5111a3b043b5eead6e25ff13929005f6326`**，`versionCode 118` / `versionName 6.0-safety-r21`，签名证书仍 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`；`tools/ocr/check_android_packaging.sh` 通过。
   - **本轮未安装、未操作真机/Notes 前台、未做手工触屏验证，不声称真机通过。**

## 24. r22 修订：手写公式笔画渲染（y 一笔、1 手写斜竖）

用户反馈（r21 之后）：选区公式转换已可用，但输出不符合手写习惯——小写 `y` 应一笔连续写成，数字 `1` 不应是印刷/衬线数学字形。原因是公式路径 `FangSongModule.buildFormulaObjectsLocked -> SpenHmeRenderer bitmap -> FormulaTracer` 追踪的是 HME 印刷数学字形，所有字母/数字都是印刷拓扑。本轮新增纯 Java 手写公式渲染器，HME 位图追踪仅作为不支持 LaTeX 的安全回落。

1. **新增 `core/HandwrittenMathGlyphs`**：1000 单位 em、基线 y=760、y 向下的手写中心线笔画表（不是字体轮廓/骨架碎片）。每个字形按书写笔顺存 1–3 条逻辑笔画，共 137 个键（含别名）。
   - 小写 `y` 恰好 1 条连续笔画：左上 `(250,460)` → 降到基线 `(380,760)` → 回到右上 `(560,460)` → 下行到降部 `(650,950)`，无断开第二笔。
   - 数字 `1` 恰好 1 条简单斜竖：`(430,190)` 到 `(350,760)`，宽 80、高 570 单位，无印刷底横/衬线、无顶部钩/衬线，紧凑宽度。
   - 覆盖全部数字 0–9、小写 a–z（自然一笔：a/b/c/d/e/g/h/m/n/o/p/q/r/s/u/v/w/y/z；x 两交叉笔；i/j 带独立点；t/k/f 自然两笔）、大写 A–Z、常用符号 `+ - = / * . · × ÷ ± ∓ < > ≤ ≥ ≠ ≈ ( ) [ ] { } | , : ; ! → ← ∞ ∂`，以及希腊命令 `alpha beta gamma delta epsilon theta lambda mu pi rho sigma tau phi chi psi omega` 与 `Delta Gamma Lambda Pi Sigma Phi Omega`、`\sum`/`\int`。
   - `handStyle`（regular/natural/flowing）只做统一缩放和轻微 skew/旋转（旋转角 ×0.6，围绕字形中心），不拆笔、不改变拓扑，因此 `y` 始终 1 笔、`1` 始终简单紧凑。
2. **新增 `core/HandwrittenFormulaRenderer`**：LaTeX 解析 + 行/分式/上下标/根号/伸缩括号布局，输出 `StrokeSpec` 时每个逻辑笔画经既有 `HandStrokeBuilder.build` 生成一条连续 InkPen2 笔画（平滑压力、限幅宽度、时间戳递增）。
   - 支持：普通字符/数字/字母、花括号分组（嵌套）、`\frac{num}{den}`、`^`/`_`（单 token 或花括号组，脚本缩放 `SCRIPT_SCALE=0.62` 并上/下移；`\lim` 与 `\sum` 的上下限居中排在正上/正下方）、`\sqrt{...}`（手绘根号+横线一笔）、`\left`/`\right` 可伸缩括号（`( ) [ ] \{ \} | .`）、`\cdot \times \div \pm \mp \le/\leq \ge/\geq \ne/\neq \approx \to/\rightarrow \leftarrow \infty \partial`、希腊命令、`\sin \cos \tan \log \ln \exp \lim` 以及 `\sum`/`\int`。
   - 所有行共用基线 0；分式分子/分母缩放 0.82 并在横线两侧居中，横线是一笔手绘横线；根号内容缩放 0.94 并在上方加手绘横线与折线根号。
   - 未知命令/环境（如 `\begin{matrix}`）、未知分隔符、未配对花括号/`\left`/缺失参数、空输入、过长输入（>512）、超笔画（>400）/超点（>30000）均返回失败分类（有界 ASCII：`unsupported-environment`、`unsupported-command`、`unsupported-delimiter`、`malformed`、`empty`、`too-long`、`too-many-strokes`、`too-many-points`、`invalid-box`、`unsafe-placement`、`out-of-bounds`、`stroke-build-failed`、`error`），`specs=null`，由既有 HME 位图/追踪回落。
   - 布局按 `FormulaPlacement` 新增的 float 重载（`fit(float,float,...)`/`fitWithin(float,float,...)`）等比缩放到既有 target；显式选区时先对 `selectionFormulaBound` 内缩安全边距再 `fitWithin`，最后把平滑后可能越界的点严格夹在 target/内缩选区框内，保证不裁切、不越界。
3. **`FangSongModule.buildFormulaObjectsLocked` 接入**：在渲染 HME 位图之前先调用 `HandwrittenFormulaRenderer.render(latex, box, selectionFormulaBound, color, handPenSize, inkStyle, handStyle)`；成功则逐个 `SamsungBridge.createStroke(spec)` 创建真实 `SpenObjectStroke` 并校验 `isStroke` 后返回；不支持或任何异常只写有界 ASCII 分类日志并继续原有 HME 位图 → `FormulaTracer` → `SamsungBridge.createStroke` 路径。新增仅计数日志：`formula: hand vector strokes=... points=... penSize=... path=hand|fallback-hme` 与 `formula: hand rejected category=<ascii> path=fallback-hme`；不记录 LaTeX 或用户文本。识别、FormulaGate、append-first 单事务 Replacement、一条 undo、选区边界、擦除/撤销、强二维/混排保护与 r20/r21 选区/工具栏行为全部保持不变。
4. **测试与验证（仅主机 JVM/静态/构建）**：
   - `tests/.../CoreTests.java` 新增 `testHandwrittenMathGlyphsR22`：`y` 恰好 1 笔且路径依次经过左上→基线→右上→降部、连续无跳点；`1` 恰好 1 笔、紧凑宽度、无底横/顶部钩点模式；数字/大小写/符号/希腊全覆盖、自然一笔集合与 x/i/j/t/k/f 两笔、所有字形中心线在 1000 em 内。
   - 新增 `testHandwrittenFormulaRendererR22`：`y=1` 恰好 4 条逻辑笔画；`y=1/x`(7)、`\frac{y}{1}`(3)、`y_1`(2)、`y^2`(2)、`\lim_{x\to 0}`(9)、希腊/三角/求和/积分/根号/伸缩括号/关系符样本均在 target/box 内且 y 与 1 的每次出现仍各为 1 笔；分式横线位于分子分母之间、上下标缩放与上下移、嵌套分式与根号；`FormulaPlacement` float 重载等比且 `fitWithin` 夹紧；显式选区 `y=1/x` 与 `\frac{y}{1}` 严格位于 `selectionFormulaBound` 内；`\begin{matrix}` 等未知/畸形输入返回 null 且有界分类；三种 `HandStyle` 与三种 `InkStyle` 下 `y=1` 均为 4 笔、`y`/`1` 各 1 笔且 `1` 保持紧凑；每条 `StrokeSpec` 经 `HandStrokeBuilder` 检查连续性（`maxGap <= MAX_STEP`）、压力平滑（`maxPressureJump <= 0.06`）、宽度平滑、时间戳递增、颜色/笔名/点数有界。
   - 静态检查新增 `handwritten_formula_r22` 与 `handwritten_formula_fallback_r22`：要求 `buildFormulaObjectsLocked` 先调用 `HandwrittenFormulaRenderer.render` 再调用 `renderFormulaBitmapLocked`，保留 HME 位图/追踪与 `SamsungBridge.createStroke`/`isStroke`，要求 `HandStrokeBuilder.build`、`FormulaPlacement.fitWithin`/`fit`、`SCRIPT_SCALE=0.62f`、有界分类与 `path=hand|fallback-hme` 计数日志。
   - `bash test.sh`：`OK: 48450 assertions passed`（r21 7467 断言无回退）+ `CONTROL_STATIC_CHECKS_OK`（新增 `handwritten_formula_r22, handwritten_formula_fallback_r22`），日志见 `evidence/v118/test.log`。
   - `bash build.sh`：`build/fangsong-p0.apk` **23,728,968 字节**，SHA-256 **`1eecc03e239c66b0945fbfd7a21d303d898a3bdade0abebb7358763437d007d3`**，`versionCode 118` / `versionName 6.0-safety-r22`，签名证书仍 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`；`tools/ocr/check_android_packaging.sh` 通过（`evidence/v118/apk-badging.txt`、`apk-contents.txt`、`apk-signature.log`、`apk.sha256`、`build.log`、`packaging-check.log` 已更新）。
   - `evidence/v118/handwritten-formula-r22.log`：主机 JVM 样本统计（137 字形、`y` 1 笔 11 控制点、`1` 1 笔宽 80、各公式样本笔画/点数/包围盒、选区严格内界、回落分类、三种 handStyle 均 4 笔）。
   - **本轮未安装 APK、未启动/操作 Notes 前台、未触屏、未做手工设备测试、未改动 `/dev`/`/proc`/`/sys`/挂载/系统字体/全局框架/数据库/Binder；不声称真机通过。** 真机仍需确认 HME 识别出的常见公式 LaTeX 能被手写渲染器接受并呈现自然 y/1 笔画，以及不支持的 LaTeX 确实走原 HME 回落且擦除/撤销/选区边界不回归。

## 25. r23 修订：紧凑自然的手写公式字形与离线预览

用户对 r22 公式输出的反馈：字形横向过散像“火柴棍”；小写 `y` 向右下斜出像 `u` 加一撇；数字 `1` 又长又斜像 `/`。离线渲染 r22 确认了上述缺陷。r23 只改公式手写字形与度量，不改识别/选区/工具栏/事务/安全逻辑。

1. **紧凑水平度量（`HandwrittenFormulaRenderer.glyphLayout`）**：按实际变换后的墨迹 `minX/maxX` 计算每个字形 advance，只平移不缩放字形；墨迹左侧固定留 `GLYPH_LEFT_BEARING = 0.04em`，右侧留 `GLYPH_RIGHT_BEARING = 0.06em`；窄字形（`1`、`i`、标点等）advance 收缩到 `inkWidth + 0.10em`，并保留 `MIN_GLYPH_ADVANCE = 0.16em` 下限，不拉伸字形。`\sin` 等单词按各字自然 advance 拼接，内部不加运算符间距；`+ - = < > \le \ge \ne \approx \to \times \div \pm`（及 `\mp`）等二元/关系运算符两侧各加 `OPERATOR_SPACING = 0.08em`（通过 `padHorizontal` 平移字形并扩展 advance），不改变运算符形状。
2. **小写 `y` 重画为严格一笔连续自然笔画**：`(255,465)` 左上起笔 → 平滑下行到基线 `(385,760)` → 回弯上行至右上 `(555,465)` → 折返向下并向左弯入降部，末点 `(398,955)` 明显位于右上顶点左侧（`x` 从 555 单调递减到 398），不再向右下斜出；逻辑笔画数仍为 1。
3. **数字 `1` 重画为严格一笔紧凑近垂直手写竖**：`(408,190)` → `(370,760)`，高度 570、墨宽 38，横向漂移 38 em-units（约 3.8° 轻微自然斜度，处于要求的 25–45 em-units 区间），无顶部钩、无衬线、无底横；逻辑笔画数仍为 1。
4. **常见公式字形细调**：重写数字 0–9、小写 a–z、大写 A–Z、常用运算符/定界符与希腊字母控制点，使用更平滑的曲线、一致的基线（760）/x-height（约 450–470）/上伸（约 195–210）/下伸（约 900–960）比例与轻微自然右倾；保留自然逻辑笔数（`y`/`1` 一笔，`x` 两交叉笔，`i`/`j` 带独立点，`t`/`k`/`f` 两笔等）与全部原有符号/希腊命令/别名。
5. **离线 JVM/AWT 预览生成器**：新增 `tools/preview/R23Preview.java` 与 `tools/preview/render_r23_preview.sh`，直接调用生产 `HandwrittenFormulaRenderer.render(...)` 获取真实 `StrokeSpec`，用 `Path2D`/`BasicStroke` 绘制到 `evidence/v118/r23-preview.png`（1600×1320，显式 bound 防裁切，无设备、无 Notes、无 mock 笔画）。预览包含 `y=1`、`y=1/x`、`\frac{y}{1}`、`\sin x+\cos y`、`\sqrt{x^2+1}` 与放大 `y=1`；样本统计见 `evidence/v118/r23-preview.log`。
6. **测试与静态检查**：新增 `testHandwrittenGlyphsR23`（`y` 一笔且降部在顶点左侧单调向下；`1` 一笔、宽 ≤60、高 ≥500、漂移 25–45 且高宽比 ≤0.08、无钩/底/衬线）与 `testHandwrittenFormulaRendererR23`（`1`/`i` 最小 advance 0.16、宽字形 advance=ink+0.04+0.06、左/右 bearing、`\sin` 内部无额外间隙、13 个运算符两侧 0.08em 间距、`x` 到 `+` 的墨迹间隙 0.15–0.22em、6 个预览样本在显式 bound 内渲染、三种 `HandStyle` 下 `y=1` 仍 4 笔且 `y`/`1` 各 1 笔、未知 LaTeX 仍返回 null/有界分类走 HME 回落）。静态检查新增 `handwritten_glyph_metrics_r23`、`handwritten_preview_r23`（度量常量/墨迹测量/运算符 helper、预览必须调用生产 renderer 且绘制真实 `StrokeSpec`、PNG 魔数有效）；既有 r20/r21/r22 静态检查与 HME 回落/严格选区夹紧/单事务替换/撤销/擦除回归全部保留。
7. **验证结果（仅主机 JVM/静态/构建）**：`bash test.sh` → `OK: 63253 assertions passed` + `CONTROL_STATIC_CHECKS_OK`（含新增 `handwritten_glyph_metrics_r23, handwritten_preview_r23`），见 `evidence/v118/test.log`；`bash tools/preview/render_r23_preview.sh` 生成 `evidence/v118/r23-preview.png`；`bash build.sh` → `build/fangsong-p0.apk` **23,733,064 字节**，SHA-256 **`0135168dd24a704b30736e3438ed0194722eef74814089820284ef07fd3dce0b`**，`versionCode 118` / `versionName 6.0-safety-r23`，签名证书仍 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`（`evidence/v118/apk-badging.txt`、`apk-contents.txt`、`apk-signature.log`、`apk.sha256`、`build.log` 已更新）；`tools/ocr/check_android_packaging.sh` 通过（`evidence/v118/packaging-check.log`）；`evidence/v118/handwritten-formula-r23.log` 记录 137 字形、`y`/`1` 几何、紧凑布局 advance、样本渲染与回落分类。
8. **未做事项与安全约束**：本轮未安装 APK、未启动/操作 Notes 前台、未触屏、未做真机手工测试；未提交/推送/重置或覆盖既有未提交改动；未改动 `/dev`、`/proc`、`/sys`、挂载、系统字体、全局框架、数据库或 Binder；未生成子代理。真机仍需确认实际 HME 识别出的常见公式 LaTeX 经 r23 手写渲染后的观感与擦除/撤销体验；不支持的 LaTeX 继续走既有 HME 位图/追踪回落。



## 26. r24 修订：Kalam 字体直转公式笔画与自然压力/收锋预览

用户对 r23 的反馈：虽然 `y`/`1` 已改，但整个公式仍像均匀矢量线条，不够像自然中性笔手写。主人明确要求停止继续手绘公式字形，改为与汉字项目一致的**字体直转**路线：普通数字、拉丁字母、运算符等从 Kalam Regular 提取中心线笔画坐标，只有字体缺失的希腊字母、箭头等符号和动态根号布局才少量手工补充。r24 只改公式字形/笔迹外观与公式度量，不动中文转换、工具栏、选区逻辑、HME 回退、单事务替换、撤销/橡皮与 r20–r23 保护。

1. **离线可复现提取器**：新增 `tools/extract_kalam_formula.py`（PIL / scikit-image / fontTools），输入 `tools/fonts/Kalam-Regular.ttf`（SHA-256 `57cecb63d4608019371954274ae1d8c397764debd5b19d4a33c1efa4dc923c0b`，SIL OFL 1.1，版权 2014 Indian Type Foundry；许可证副本 `licenses/Kalam-OFL.txt`，归因见 `THIRD_PARTY.md`）。每个字形以 1200 px 渲染（≥800 px），`medial_axis(..., rng=np.random.default_rng(0))` 确定性骨架化，修剪短毛刺、合并交叉节点簇、按单笔欧拉/覆盖路径（小写字母/`y`/`1`/`M`/`N`/`3` 等）或交叉处直线配对（`x`、`+`、`=`、`×`、`÷`、`±`、`≤`、`≥`、`≠`、`π` 等）拆成自然书写笔画，RDP 简化到约 8–28 个平滑控制点，统一映射到 1000-unit em（y 向下、基线 760，Kalam 字形按 0.72 等比归一到现有 em 高度，不拉伸字形），按实际墨迹宽度 + 左右 bearing 归一 advance。`i`/`j` 的点与主体均来自字体提取（点为独立短笔画，不手写坐标），`y` 保留 Kalam 一笔写成的骨架回走/重描为 1 个连续笔画，`1` 直接使用 Kalam 自然一笔，`x` 为 Kalam 两笔交叉。
2. **嵌入数据与来源校验**：生成 `src/com/ruisui/fangsong/core/KalamFormulaData.java`（107 个字体字形：`0-9`、`a-z`、`A-Z`、ASCII 运算符/标点/括号、以及 Kalam 真实存在的 `× ÷ ± ≤ ≥ ≠ ≈ ∞ ∂ ∑ ∫ · √ π`），常量 `FONT_SHA256` 与 `EXTRACTED_GLYPH_COUNT = 107` 随数据嵌入。提取器通过 fontTools cmap + `BoundsPen` 验证字符对应真实非 `.notdef`/非空轮廓；`evidence/v118/r24-kalam-extract.log` 逐字记录 `glyph=... cp=U+XXXX font_glyph=... outline_bbox=...`。**Kalam 的 U+03A0 大写 Π 不在 cmap 中**（直接渲染会落到 `.notdef` 空心方框），因此明确不提取 Π，改由 `HandwrittenMathGlyphs` 少量手工补两竖一横；`→/←/∓` 同样缺失，手工补充。希腊字母除字体已有的小写 `π` 外均由 `HandwrittenMathGlyphs` 手工补充；所有普通数字/拉丁字母/运算符/标点/括号均无手工覆盖。字体文件仅位于 `tools/fonts/`，不进入 `assets/` 或 APK（`evidence/v118/apk-contents.txt` 已核对无字体文件）。
3. **公式专用自然压力/收锋**：`HandStrokeBuilder` 新增仅由 `HandwrittenFormulaRenderer` 调用的 `build(placed, cell, color, handStyle, userPenSize)` 重载（默认中文 `build(...)` 完全不变）。压力包络 `formulaTaper(t)` 为平滑 `0.76 → 1.0 → 0.72` 起收笔收锋，`formulaDirection(dx, dy)` 提供方向宽度（下行笔约 1.06、水平约 0.94、上行约 0.96、斜线居中），叠加 ±0.025 的轻微笔压波动，三次平滑后按 `FORMULA_MAX_SLEW = 0.04` 限斜率，保证宽度变化连续无台阶；笔宽仍严格采用用户 penSize（无非法值时回退字格基准），不改成粗马克笔。
4. **公式布局与间距**：保留 r23 的 ink-based 紧凑 advance（左 bearing 0.04em、右 0.06em、窄字形最小 0.16em）和运算符两侧 0.08em 间距；`\sin`/`\cos`/`	an`/`\log`/`\ln`/`\exp`/`\lim` 在 LaTeX 源后紧跟空白且后面还有 token 时追加 0.08em thin space（`\sin x` 不再印成 `sinx`，单词内部仍无间隙）；分式横线位于数学轴 `-0.20em`；根号 tick 使用 Kalam `√` 提取中心线（反向为左钩→低点→右上）并在同一笔继续动态 overbar 覆盖被开方项；`\left/ight` 括号/方括号/花括号/竖线为自然手写曲线；上下标 0.62 缩放、分式 0.82、根式 0.94 与 `FormulaPlacement`/选区边界夹紧保持不变。
5. **离线变宽度预览**：新增 `tools/preview/R24Preview.java` 与 `tools/preview/render_r24_preview.sh`，直接调用生产 `HandwrittenFormulaRenderer.render(...)` 取得真实 `StrokeSpec`，按每个稠密采样点的 `spec.penSize * spec.pressures[k]` 生成偏移多边形 + 圆盘并集绘制（**不使用常量 `BasicStroke`**），输出 `evidence/v118/r24-preview.png`（1700×2550）和 `evidence/v118/r24-preview.log`（逐样本记录 strokes/points/bbox、pressure min/avg/max、width min/avg/max、maxWidthJump，以及 1/i/a/0/m/x/y/运算符/公式 layout 指标）。预览包含 `y=1`、`y=1/x`、`\frac{y}{1}`、`\sin x+\cos y`、`\sqrt{x^2+1}`、`\lim_{x\to 0}\frac{\sin x}{x}=1`、`\alpha+\beta\le\gamma`、`0123456789`、`abcdefghijklmnopqrstuvwxyz`、`ABCDEFGHIJKLMNOPQRSTUVWXYZ`，以及约 2 倍行高（300px）的 note-scale `\sin x+\cos y` 行；已人工查看确认字形为自然 Kalam 手写、`sin x` 有可见间距、压力收锋与变宽度生效。
6. **测试更新（JVM/静态）**：旧 r22/r23 中硬编码 r23 手画 `y`/`1` 坐标与 0.05em 宽度的断言已改为验证 Kalam 来源与字形完整性（`FONT_SHA256`、107 字体字形、普通数字/拉丁/运算符无手工覆盖、每个字符/点/笔画数/em 边界、`y` 1 连续笔画且降部向左、`1` 1 笔画自然斜度无底横、`i`/`j` 字体点+主体 2 笔画、`x`/`+` 2 笔交叉、无短小意外毛刺、`\Pi` 手工补充且不含 `.notdef` 方框），保留 `y=1` 4 笔、`y=1/x` 7 笔、分式 3 笔、`sin x+cos y` 12 笔、根式 7 笔、括号分式 5 笔、运算符 0.08em 间距、三种 HandStyle/InkStyle、HME 回退分类与选区边界夹紧；新增 `testHandwrittenFormulaR24` 覆盖 Kalam 来源/完整字形表/关键笔画数/点保留/无毛刺、公式压力 0.76→1.0→0.72 与方向宽度、penSize 保持、压力/宽度跳变上限、operator-word thin space、全部预览样本布局与紧凑选区边界、HME 回退不变。静态检查新增 `kalam_formula_r24`、`handwritten_preview_r24`（Kalam SHA/计数、普通字形不得手工覆盖、无 `.notdef`、提取器确定性与 `.notdef` 校验、日志字符/码点/glyph 名、字体不进 assets、OFL/THIRD_PARTY、预览必须变宽度且无常量 `BasicStroke`、PNG/日志有效），并保留全部 r20–r23 静态与单事务/撤销/擦除/选区/HME 保护。
7. **验证结果（仅主机 JVM/静态/构建）**：`bash test.sh` → `OK: 90299 assertions passed` + `CONTROL_STATIC_CHECKS_OK: ... kalam_formula_r24, handwritten_preview_r24 (source/static only)`（`evidence/v118/test.log`）；`bash tools/preview/render_r24_preview.sh` → `evidence/v118/r24-preview.png`（291,279 字节）与 `r24-preview.log`；`python3 tools/extract_kalam_formula.py` → `KalamFormulaData.java` 107 字形与 `evidence/v118/r24-kalam-extract.log`（确定性：两次运行生成文件一致）；`bash build.sh` → `build/fangsong-p0.apk` **23,749,448 字节**，SHA-256 **`27229a276039189bc87083d6491555c7e7ede7031813887851396f86ae834bbb`**，`versionCode 118` / `versionName 6.0-safety-r24`，签名证书仍 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`（`evidence/v118/build.log`、`apk.sha256`、`apk-badging.txt`、`apk-signature.log`、`apk-contents.txt` 已更新）；`bash tools/ocr/check_android_packaging.sh` 通过（`evidence/v118/packaging-check.log`），APK 内容无 Kalam TTF。
8. **未做事项与安全约束**：未安装 APK、未启动/操作 Notes 前台、未触屏、未做真机手工测试；未 commit/push/reset；未改动 `/dev`、`/proc`、`/sys`、挂载、系统字体、全局框架、数据库或 Binder；未生成子代理或调用其他模型。真机仍需确认实际 HME 识别出的常见公式 LaTeX 经 r24 字体派生笔画后的观感、擦除/撤销与选区转换体验；不支持的 LaTeX 继续走既有 HME 位图/追踪回落。
