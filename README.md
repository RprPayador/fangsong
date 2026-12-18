# 仿宋手写（安全重建最小版）

这是 `safety-rebuild-v1` 分支的安全重建版本：**只在 `com.samsung.android.app.notes` 进程内**，对 `SpenWPage.getObjectList()` 这一个公开方法做定点 hook，默认关闭自动转换。详细安全架构、事故证据边界、旧功能清单与舍弃项见 [`docs/SAFETY_ARCHITECTURE.md`](docs/SAFETY_ARCHITECTURE.md)。

旧版 v57 源码与文档完整保留在 `legacy/v57/`，原始证据在 `evidence/2026-12-17-pre-reboot/` 与 `evidence/pre-rebuild/`；`master` 分支和 git 历史未改动。重建与复审修复提交在 `safety-rebuild-v1` 分支；**未 push、未 merge、未安装、未在真实平板运行**。

## 当前行为（最小可靠子集）

- 仅对三星笔记生效；其他进程直接返回，不安装 hook。
- 默认关闭，偏好键为 Notes 的 `fangsong` SharedPreferences 中 `auto`，默认 `false`；只保留 `status`、`on`、`off`、`undo` 四个安全广播操作，且仅同签名模块 App 能送达。
- 开启后只处理基线之后新增的连续笔画；默认打开已有页面只建立基线；切换页面重建基线并清空内存撤销；新增区间包含非笔画对象时整段跳过。
- 空白页也建立页面身份、`lastList`、`baseline=0`（不保留空页面 undo）：空白页第一笔作为新增笔画按 2500ms 防抖处理，不再被误记为 baseline=1；已有笔记的首次非空快照仍只建立基线不转换；空页/占位符一次暴露多条已有笔画（>1）时按已加载内容建立基线而非自动转换。
- v105 页面归并：`PageTracker` 通过公开页面身份（wrapper/`getId`/`getRuntimeHandle`）、对象列表公开对象 UUID/runtime handle 的前缀关系、空白页候选身份证明同一视觉页；两个不同 wrapper/id 的空白页交替首笔/次笔可合并为同一视觉页组（baseline 保持 0、2500ms 从第二笔重新计时、undo 不被清空）。无法证明同页时 fail-closed：非空未知页只建立基线不转换、隔离 group 并清空 undo；空身份探针只记录候选不破坏当前页/定时器/undo。详见 `docs/PAGE_IDENTITY_ANALYSIS.md`。
- 2500ms 静默防抖：任何新笔画都会取消并重启计时；转换期间用 `modifying` 防止自身写回递归触发。
- 新增笔画按垂直间距拆成空间行；明显注释（孤立小点、长直线、闭合圈、涂黑、下划线/删除线）保持原样。
- 只接受识别器**候选零**为纯中文、字库全覆盖，且识别器字符→笔画映射完整、顺序一致、不重叠的行；映射缺失、越界、重叠、混排、缺字时整行保留原笔迹。
- 不做候选回退与笔画数重打分（识别器只取候选零）。
- v108 公开输入信号（真机已通过）：v107 真机证明真实手写**不经过**公开 `SpenWPage.appendObject/appendObjectList`（日志 `Model_WPage: AppendObject ... type=[1]`，模块 append hook 无任何回调），因此 v107 首笔并未修复。v108 改用 Samsung 公开 `SpenWNote.registerObjectEventListener` + `SpenWNote$ObjectEventListener.onObjectAdded`（只 hook `SpenWNote` 公开构造器，无 native/private hook），用 `objectList.size()` 与公开 `getObjectCount(false)` 得到精确追加前基线，只接受 `HISTORY_EVENT_TYPE_COMMIT/SUBMIT`，忽略 undo/redo/remove；若该监听器仍不触发则保持 fail-closed（新页首笔不转换、旧笔记首快照只建基线），不做时间猜测。
- v112 外观返工：v111 真机"功能通过、外观被否决"（主人原话：粗细不对，一个完整笔画不连贯）。根因是字形来自字体骨架，`手` 被拆 13 段、`转` 28 段（同 5 字共 93 段），每段各自独立圆头造成断墨；笔宽被 `glyphPenSize` 的 7.5 上限截断（参考样张约 260px 字格用 penSize 15）；压力包络偏离参考的 1.0 且在转折处跳变；且未开启公开 `setCurveEnabled(true)`。v112 移植瑞穗手写笔顺中线（`手写转字体` 5 字共 30 笔，与靶心一致）到 `HandWrittenGlyphs`，`八/中` 另作回归手写样张；新增 `HandStyle` 三种候选（A 工整·均衡 / B 自然·微斜 / C 紧凑·连势，参数与参考样张一致）与 `HandStrokeBuilder`（一个逻辑笔画恰好一条连续 `StrokeSpec`：Chaikin/Catmull → 1.75px 加密 → 方向窗口压力 → 平滑 + 0.05 slew 限制 + 向 1.0 压缩压力对比度，笔宽 clamp(size*0.058, 1.1, 20)，写回开启 `setCurveEnabled`），控制页新增三个"字迹"按钮（签名保护广播 `handstyle`，持久化 `handStyle`，默认 `regular`）。**外观仍未经真机与主人认可**，详见 `docs/APPEARANCE_V112.md`。
- v111 修复：v110 真机公式渲染已通过，但原生 undo 恢复 5 笔后被 snapshot 当成新增、2.5 秒后自动重做。v111 新增 `HistoryGuard`（UNDO/REDO/REMOVE 进入抑制、只有 COMMIT/SUBMIT 解除、按视觉页隔离）与 `UndoReconcile`（只有"模块新增对象全部消失且原笔迹快照已回来"才 DROP 一次，REDO/无法证明则 KEEP，跨页 CLEAR），history 事件与抑制期间的快照都用 `forceBaseline` 把恢复内容作为新 baseline 并跳过转换；模块自身 undo 同样采用恢复基线，因此文字与公式事务都不会被自动重做，之后真实新增仍只处理新增。
- v110 修复：v109 真机公式因字号按 ink 宽度计算（12430px 宽 → 字号 1188 → 布局 8078x2023）被 `FormulaGate` 拒绝，公式并未通过；v110 改用 `FormulaSizing` 只按行高定字号（36..160），保留布局上限、空位图拒绝与公开 `setImage(Bitmap, Rect)`。关闭 note 的降级日志改为 `ClosedNoteLogPolicy` 限频：首次 1 行、每 64 条汇总、上限 1 次，长会话最多 2 行，缓存与活动文档注册不变。
- v109 收尾：已关闭 note 不再反复注册监听（公开 `isClosed()`/`getHandle()` 预判 + `SpenAlreadyClosedException` 记入 `closedNotes`，只留一行降级日志）；公式写回加入受限根因日志（`formula: failed stage=... cause=...; root=...`，不含笔迹隐私）、渲染阶段日志与空位图拒绝，并改用公开 `SpenObjectImage.setImage(Bitmap, Rect)`；公式门槛未放宽。
- v107 起精确基线：在同一个 `SpenWPage` 上定点 hook 公开 `appendObject`/`appendObjectList`，用追加前公开对象数作为 baseline（新页首笔 0、旧笔记首次补笔=已有对象数），模块自身写回时 `modifying` 重入忽略；`getObjectList` 快照/alias/undo 逻辑保留，`authoritative` 基线不再被"空→多笔"保护覆盖。
- v107 公式门槛顺序：`formula=true` 且 HWR 文本不含 CJK 时直接调用 HME（HWR 把 `1+1=2` 识别成 `I` 不再阻断），HME 的 LaTeX 仍必须通过门槛与模型/布局/渲染校验，失败保留原笔迹。
- v107 映射覆盖保护：纯 CJK 整行替换必须证明映射完整覆盖全部候选笔画；覆盖不完整时 `mixed=false` 整行保留，`mixed=true` 只替换映射可靠的 CJK run，未映射/拉丁笔画不删。
- v115：公式门禁、长页分组、公式落位与混排公式分段修复（默认仍 opt-in）。`FormulaGate` 结构化检查 LaTeX（支持下标/上标/花括号/`\left`/`\right`/`\mid`/`\in`/`\leq` 等，`MAX_STROKES` 提到 64，136 笔大段仍拒绝，`MAX_LENGTH` 收紧到 512）；`Geom.splitSpatialGroups` 改用局部中位行几何 + 书写顺序，12 条含高分式的真实尺度行不再黏成 1 组；新增 `FormulaPlacement` 按渲染 bitmap 原宽高比落位（等比缩放到上限、垂直居中、保持左起点），`SamsungBridge.createFormulaImage` 不再拉伸；`mixedEnabled && formulaEnabled` 时 `MixedFormulaPlanner` 按 HWR 映射拆出 CJK 段与公式段（单段上限 64 笔，空白相邻段几何合并重试），未映射/标点/其他文字不删，全部对象构建后单事务替换，任何歧义/超限/HME/门禁/布局失败整行保留。详见 `docs/FEATURES_V115.md`。
- v106 起可选：安全混排（默认关闭，只替换映射可靠且字形齐全的连续 CJK 段，英文/数字/标点保持原笔迹，整行一次事务）、可选公式（默认关闭，仅非中文行、HME 模型存在且 LaTeX 通过门槛时用公开 `SpenObjectImage` 呈现，失败保留原笔迹）、三种可切换笔形（`standard` 默认与 v105 一致，另有旧版 `bold`/`pressure`）。详见 `docs/FEATURES_V106.md`。
- 字形来自模块内只读 `assets/glyphs.txt`；输出固定 `InkPen2`，颜色使用当前行原笔画颜色，按映射后的字格统一基线与字高渲染；沿用旧版中线平滑、加密采样、压力包络与时间戳逻辑。
- 写回使用 `SpenWPage` 公开 `appendObject` / `removeObject`；先完整构造并追加全部新笔画，再删除原笔画；任何一步失败都回滚（删除已追加对象、恢复已删除原对象），不调用隐藏 native 方法。
- 内存撤销最多 20 次，保存原始笔画快照；进程退出清空；页面切换清空。`ControlActivity` 提供「撤销最近一次仿宋转换」按钮，通过同一签名权限控制链发送 `op=undo` 有序广播；接收器返回明确结果 `ok`/`none`/`failed` 并在界面显示。撤销仅作用于当前 Samsung Notes 页面、当前 Notes 进程内最近一次转换，切换页面或退出 Notes 后历史清空。
- 跨应用控制：模块声明 `com.ruisui.fangsong.permission.CONTROL`（`protectionLevel="signature"`）并在自身清单请求该权限；Notes 进程内动态接收器在 API 33+ 用 `registerReceiver(..., broadcastPermission, Handler, RECEIVER_EXPORTED)` 创建，只接受同签名发送者；Notes 无需声明该权限。第三方 App 和普通 `adb shell` 无该签名权限，不能 on/off/undo/status。
- 控制通道早期初始化：仅在 `com.samsung.android.app.notes` 的 `handleLoadPackage` 中记录 scope、尝试 `ActivityThread`/`AndroidAppHelper` 取 context、提前注册接收器并加载设置；若 context 尚未就绪，在主 Looper 上有限重试（不 hook 系统框架）。`getObjectList` 回调处理空列表/空白页快照时也会先确保注册和设置加载，因此空白页也能 `status` 返回 `auto=false`、`on/off` 持久保存、`undo` 返回 `none`。控制 App 等非 Notes 包只记录忽略日志，绝不安装 Samsung hook。
- `ControlActivity` 在 `onResume` 重新查询状态；`on/off/status/undo` 全部使用带结果确认的有序广播（`receiverPermission=null`），`on/off` 仅在收到 Notes 确认后显示最终状态，未送达时显示未确认。
- 「打开三星笔记」不再依赖本机返回 null 的 `getLaunchIntentForPackage`：优先显式 `ComponentName(com.samsung.android.app.notes, com.samsung.android.app.notes.memolist.MemoListActivity)` 打开正常笔记主页（不打开固定测试笔记或 ComposerActivity），失败才用带 `setPackage` 的 launcher intent 包内回退，仍失败保留 Toast“找不到三星笔记”。
- Context 获取优先 `ActivityThread.currentApplication()`，仅在其为空时尝试 `AndroidAppHelper.currentApplication()`；`AndroidAppHelper` 的预期 `ClassNotFoundException` 不再单独刷告警，只有两种方式都拿不到 Context 时才记录一次告警并继续有限重试/fail-closed。

## 构建与测试（仅主机 chroot，不安装）

```sh
bash test.sh    # 纯 Java 核心测试 + 控制面静态检查
bash build.sh   # 生成 build/fangsong-p0.apk；只读使用本机工具链，不安装
```

`build.sh` 产物：`build/fangsong-p0.apk`（package `com.ruisui.fangsong`，versionCode 115，versionName `6.0-safety-r16`）。测试与构建都不触碰 `/dev`、`/proc`、`/sys`、挂载、binder、系统字体/框架/启动脚本，也不安装/卸载 APK 或重启设备。

## 控制（不用 adb）

桌面入口 **「仿宋手写开关」**（独立模块 App `com.ruisui.fangsong` 的 `ControlActivity`）在返回前台时自动刷新状态，可查看 Notes 返回的 `auto` 状态、关闭、开启（均等待 Notes 有序广播确认）、**撤销最近一次仿宋转换**、打开三星笔记。撤销按钮通过同一签名权限控制链发送 `op=undo` 有序广播，界面显示 `ok`（撤销成功）/`none`（无可撤销）/`failed`（撤销失败）或未收到 Notes 回应；说明文字明确撤销仅作用于当前页面、当前 Notes 进程内最近一次转换。它使用自身签名权限发送 `com.ruisui.fangsong.OP` 广播给 Notes 进程内的动态接收器；接收器只在 API 33+ 以 `RECEIVER_EXPORTED` + `broadcastPermission=com.ruisui.fangsong.permission.CONTROL` 注册，因此只有同签名模块 App 能控制、查询或撤销，Notes 不需要声明该权限。

普通 `am broadcast -a com.ruisui.fangsong.OP ...`（adb shell）不具备该签名权限，不会被接收器处理，不应当作为控制入口。日志过滤 `FangSong`。

## 与旧版 v57 相比缺的功能

- 无 `WPage_GetObjectList` hook 与隐藏 native `WPage_AppendObject`/`WPage_RemoveObject` 兜底。
- 无候选回退（如 `I`→`工`）、无笔画数重打分、无候选替换；候选零不确定时直接保留。
- 混排为可选（默认关闭）；映射不可靠时仍整行保留。真机目前只取得"安全保留"负例（两笔中文+三笔 A 被 HWR 识别为 MA/H A/-A 并原样保留），尚未取得混排正例，不能宣称混排或识别准确率已验收。v115 的混排公式自动分段仅通过主机 JVM 单元测试，**不是 12/12 保证**，也未真机验证。
- 无公式编辑 UI（v106 仅提供可选、默认关闭的公开 Image 呈现；`SpenObjectFormula`/`SpenObjectMath` 仍未使用）。
- 无 `autoFormula` / `preferHanzi` 开关，只保留 `auto`。
- 无映射缺失时的整行等分兜底布局。
- 无旧版全部测试/注入广播操作（`addstroke`、`tryconvert`、`fangsong`、`formula`、`inktest`、`size`/`color`/`redall`、`shift`/`line`、`info`/`methods` 等）。

## 尚未验证

- 未在真实三星笔记/LSPosed 环境运行，因此 hook 是否在目标 Notes 版本被调用、识别器实际返回值与字符索引格式、Samsung SDK 构造器/页面方法兼容性、真笔压感与侧键、内存占用与真实撤销行为均未验证。
- **外观未通过**：v111 真机功能验收通过，但主人否决外观（粗细不对、一个完整笔画不连贯）；v112 返工外观，尚未真机出图，也未获主人认可。v110 公式渲染**已真机通过**（`layout 812x266`、`rendered 828x282 opaque=1482`、单个可见 Image、一次事务替换 5 笔）；v111 修复原生 undo 后的自动重做，尚待真机验证。v109 公式**未通过**真机（字号/布局被拒绝，原笔迹保留），v110 已改为行高定字号但仍待真机验证；v108 的公开 `ObjectEventListener` 基线路径**已真机确认**（首笔 baseline=0、旧页只转新增、写回事件 modifying 忽略）。v109 的关闭 note 降噪与公式写回修复仍待真机验证；v107 首笔未通过（append hook 未命中），README 不声称 v107 已修复。v105 的页面归并修复（`PageTracker` 多 wrapper/不同 id 同视觉页合并、对象列表前缀证明、空候选首笔/次笔、不可证明时 fail-closed、undo 绑定 group）仅完成主机 JVM 测试（`bash test.sh` 227 断言）与源码静态检查（`tools/check_control_security.sh` 明确标注 source/static only）；**v105 尚未真机验证，也不声称识别准确率已验收**。主 agent 负责安装与真机复测。
- 需要后续在隔离环境（备份、用户授权、可回滚）中做真机冒烟；本分支不包含真机安装或试验。
