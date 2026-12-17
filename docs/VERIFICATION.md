# 重建后验证记录（v100→v112）

环境：本机 Ubuntu 24.04 arm64 chroot，仅主机侧构建与 JVM/静态测试；未连接、未安装到平板。

## 1. 保留性检查

- `evidence/2026-12-17-pre-reboot/` 所有 13 个原始证据文件 SHA-256 校验全部 `OK`，未修改（`evidence/rebuild-verification/evidence-integrity.log`）。
- `legacy/v57/src/com/ruisui/fangsong/FangSongModule.java` 与 `master` blob `a6680d8e...` 一致。
- `legacy/v57/src/com/ruisui/fangsong/ControlActivity.java` 与 `master` blob `03a8df4a...` 一致。
- 重建前 git 快照：`evidence/pre-rebuild/git-snapshot.txt`；跟踪文件哈希：`evidence/pre-rebuild/tracked-sha256.txt`。
- `master` 分支与 `origin/master` 未改动；本分支 `safety-rebuild-v1` 未 push、未 merge。

## 2. 核心 + 控制协议测试（`bash test.sh`）

结果：`OK: 1825 assertions passed`（javac 仅 `bootstrap class path not set` 警告），随后 `tools/check_control_security.sh` 输出 `CONTROL_STATIC_CHECKS_OK: ... page_tracker_wrapper_alias_merge, append_baseline_hook, note_object_listener_baseline, closed_note_guard, closed_note_log_throttle, history_restore_suppression, undo_reconcile, hand_stroke_generator, hand_candidates, formula_height_sizing, formula_root_cause_log, mapping_full_coverage, formula_hwr_weak_ok, page_baseline_first_stroke, notes_home_component, status_no_page, on_off_ordered_confirm, undo_result, activity_onResume, undo_ui, ink_style_opt_in, mixed_runs_single_tx, formula_gate_opt_in (source/static only)`。
日志：`evidence/rebuild-verification/test.log`。

覆盖：
- 手势坐标：路径解析、负坐标/小数、空路径、缺坐标、NaN/Infinity、越界、点数上限、点列校验、零高度包围盒。
- 空间/布局：同行/换行拆分、无效框跳过、字符格统一基线/中心、长度不匹配/退化框/纯空白拒绝。
- 笔型与渲染：固定 `InkPen2`、颜色保持、字格笔宽上下限、输出坐标在字格内、压力/时间戳有效、NaN/畸形字形拒绝、`StrokeSpec` 防御复制与非法值拒绝。
- 笔型生命周期：追加全部成功后才删除、追加失败清理已追加对象、删除失败恢复已删除对象、回滚失败标记、观察者异常、提交后不二次改页、撤销式事务恢复原笔画、原对象未被修改。
- 异常回退：识别异常、空识别、非中文、混排、缺字、映射缺失/越界/重叠、字形渲染异常、空构造、追加失败、删除失败、注释过滤、`SafeCall` 捕获 `RuntimeException` 与 `Error`。
- 注释过滤：孤立小点、长直线过滤；多笔画组内小点保留；仅注释行不调用识别器且不改页。
- 控制协议：共享 action `com.ruisui.fangsong.OP`、signature 权限名 `com.ruisui.fangsong.permission.CONTROL`、Notes 主页常量 `NOTES_PACKAGE`/`NOTES_HOME_ACTIVITY`（`...memolist.MemoListActivity`，非 Composer）、仅允许 `status`/`on`/`off`/`undo`，旧危险 op 不在 allow-list；`EXTRA_OP`/`EXTRA_AUTO`/`EXTRA_UNDO_RESULT`、`RESULT_HANDLED` 及 undo 结果常量均已断言。
- 页面基线（v104）：`PageBaseline` 场景断言（空白页首次空快照 baseline=0；空白页 0→1 首笔调度不重复；已有笔记首次非空仅建基线；已有笔记新增调度；空占位符后多笔只建基线；切换页面清 undo；null id wrapper 回退；baseline=-1 恢复等）。
- v112（外观）：`HandWrittenGlyphs` 笔顺数据（4/5/8/6/7/2/4 笔，逐字 styleIndex 稳定映射）、`HandStyle` 三候选（默认/回退/斜切递增/紧凑/放置不越格/纯比例缩放）、`HandStrokeBuilder` 连续性（3 候选 × 7 字每笔：笔名、点数 ≥ 控制点、最大间隙 ≤ 6px、压力跳变 ≤ 0.06、真实宽度跳变 ≤ 1.01px、主体压力接近参考 1.0、时间戳递增、起收笔不重于主体）、`手写转字体` 恰好 30 笔、三候选共用同一生成器、笔宽上限提升、超长笔画不截断、异常输入 fail-closed。
- v111：`HistoryGuard`（undo/redo/remove 抑制、用户新增解除、按 group 隔离、reset）、`UndoReconcile`（DROP/KEEP/CLEAR 判定与幂等）、`PageTracker.forceBaseline`（恢复内容不转换、后续新增只转新增、快照不重复转换）。
- v110：`FormulaSizing`（宽 box 字号只由高度决定、上下限、NaN、isSaneFor、拒绝 v109 的 8078x2023）与 `ClosedNoteLogPolicy`（首次/间隔/上限各一次、长会话 2 行、有界计数）。
- v109：`Converter.Diagnostics` 公式失败阶段日志（recognize/box/build 各一条、成功无记录、CJK 无记录）、关闭 note 注册守卫静态断言、`setImage(Bitmap, Rect)` 公开重载断言、空位图拒绝。
- v108：`PageTracker.onObjectAddedEvent` 与 `isUserAddEvent`（commit/submit 才算新增；undo/redo/remove 忽略；精确 before=after-added）、空白页首笔 baseline 0、旧笔记补笔 baseline=已有对象数、`SUBMIT` 批量、非法计数与 null fail-closed、authoritative 基线不回退、"append hook 完全不命中"仍可转换、无证明首快照仍只建基线。
- v107 修复：`MappingCoverage` 覆盖判定、纯 CJK + 尾部未映射笔画的保留/混排行为、公式弱 HWR 文本（`I`）仍调用 HME 与 HME 不合格保留、CJK 不走公式、`PageTracker.onUserAppend` 精确基线（新页首笔 0、旧笔记首笔=对象数、二次追加、快照不误判、冷启动旧页仅基线、非法索引 fail-closed）。
- v106 新功能：`InkStyle`（三风格、默认/未知回退、压力范围与包络连续性、STANDARD 与 v105 逐点一致、方向宽度、渲染差异、仍为 InkPen2）、`MixedPlanner`（单/双 run、关闭、越界、重叠、负数、不连续、映射长度、缺字）、Converter 混排（只删 CJK 笔画、拉丁保留、单事务、追加失败回滚）与公式（默认关闭、合规转换、非数学/空 LaTeX/识别异常/空构造/追加失败均保留笔迹、CJK 不走公式）、`FormulaGate` 门槛。
- 页面归并（v105）：新增纯 Java `PageTracker` 场景断言（约 80 条）：两个不同 wrapper/不同 pageId 的空页交替快照后，第一笔按新增调度 baseline=0；第二笔在另一 wrapper 上通过同一对象 UUID/runtime handle 的有序对象列表前缀证明合并同一视觉页，baseline 保持 0、lastSeen=2、重新防抖 2500ms、清 undo=false、groupId 不变；重复同内容不重复调度；对象 runtime handle 亦可证明同页；空候选身份首笔/次笔及旧空白页 wrapper 候选保留；已有笔记首次加载 baseline-only；真实不同页/不同对象内容按新 group baseline=size 隔离并 clearUndo；内容无法证明同页、对象 key 无效、pageId 冲突但 handle 碰撞均 fail-closed 不合并/不转换；空身份探针不破坏当前页、定时器和 undo；`updateBaseline` 同步模块转换后的基线。

## 3. 跨应用控制与界面撤销静态边界检查（`tools/check_control_security.sh`，已接入 `test.sh`）

日志：`evidence/rebuild-verification/static-check.log`。

| 检查项 | 结果 | 验证方式 |
| --- | --- | --- |
| 清单声明 `com.ruisui.fangsong.permission.CONTROL` 且 `protectionLevel="signature"` | 通过 | Python XML 解析源清单 + 若存在 APK 用 `aapt dump xmltree` 校验 `protectionLevel=0x2` |
| 模块 App 自身 `<uses-permission>` 请求该权限，且不请求其他权限 | 通过 | Python XML 解析源清单 + APK 清单 |
| Notes 进程动态接收器使用 API 33 五参 `registerReceiver(BroadcastReceiver, IntentFilter, String, Handler, int)` | 通过 | 源码规范化匹配 + 静态检查脚本断言；无三参无权限 `registerReceiver` |
| `broadcastPermission = ControlProtocol.PERMISSION` 传入注册调用 | 通过 | 静态检查脚本断言 `register5.invoke(..., ControlProtocol.PERMISSION, mainHandler, exportedFlag)` 与 pre-33 四参同样带权限 |
| 使用 `Context.RECEIVER_EXPORTED`，不使用 `RECEIVER_NOT_EXPORTED`；字段/重载缺失时 fail-closed | 通过 | 静态检查脚本检查 `getField("RECEIVER_EXPORTED")` 与禁止 `RECEIVER_NOT_EXPORTED`；代码分支检查 |
| 无无权限公开导出 receiver（无 manifest `<receiver>`） | 通过 | 静态检查清单断言无 `<receiver>` 元素 |
| `ControlActivity` 状态/开关发送链 | 通过 | 静态检查：使用 `ControlProtocol.ACTION`/`OP_ON`/`OP_OFF`/`OP_STATUS`，`checkSelfPermission(ControlProtocol.PERMISSION)` 守卫，`sendBroadcast(intent)`（on/off），`sendOrderedBroadcast(intent, null, ...)`（status，receiverPermission 为空，不要求 Notes 持有权限） |
| `ControlActivity` 撤销入口 | 通过 | 静态检查：存在按钮「撤销最近一次仿宋转换」与 `undoLast()`；`undoLast` 内先 `hasControlPermission()` 守卫，使用 `OP_UNDO` + `sendOrderedBroadcast(intent, null, ...)`；无新增权限/无放开 receiverPermission |
| Notes 端 undo 结果回传 | 通过 | 静态检查：`doUndoLocked()` 返回 `UNDO_OK`/`UNDO_NONE`/`UNDO_FAILED`；`handleBroadcast` 写 `EXTRA_UNDO_RESULT`、设置 `RESULT_HANDLED` 与 `undo=...` resultData；status 使用 `EXTRA_AUTO` |
| 撤销 UI 反馈与作用域说明 | 通过 | 静态检查：包含成功/无可撤销/失败三类显示分支及「当前 Samsung Notes 页面」「当前 Notes 进程内最近一次转换」说明文案 |
| Notes 作用域与日志 | 通过 | 静态检查 `handleLoadPackage` 先判断 `HOST_PACKAGE` 才初始化 Samsung bridge/hook/接收器；模块自身包只输出 ignore 日志并返回，不安装 hook |
| 早期初始化与无框架 hook 重试 | 通过 | 静态检查 Notes 分支 `handleLoadPackage` 先 `ensureEnvironmentLocked` + `regReceiverLocked`；`ensureEnvironmentLocked` 支持 `ActivityThread`/`AndroidAppHelper`；context 未就绪时主 Looper 有限重试（40×250ms，fail-closed）；无系统框架 hook |
| 空白页/空列表控制可用 | 通过 | 静态检查 `onPageObjects` 在 `if (list.isEmpty()) return;` 之前执行环境初始化与接收器注册；`handleBroadcast` 的 `status` 分支不依赖 page/list，`on/off` 不依赖笔迹，`undo` 在 page 空/历史空时返回 `UNDO_NONE` |
| on/off 有序广播确认 | 通过 | 静态检查模块对 on/off 设置 `RESULT_HANDLED` + `EXTRA_AUTO`；`ControlActivity.setAuto` 使用 `sendOrderedBroadcast(intent, null, ...)`，无 `sendBroadcast`，仅按 Notes 返回的 `auto` 显示确认状态/未确认 |
| 返回前台刷新 | 通过 | 静态检查 `ControlActivity.onResume` 调用 `queryStatus()` |
| Notes 主页打开按钮（v104） | 通过 | 静态检查 `ControlActivity.openNotes`：`ComponentName(ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_HOME_ACTIVITY)` 显式指向 `com.samsung.android.app.notes.memolist.MemoListActivity`，先 `setComponent` 再回退 `getLaunchIntentForPackage(NOTES_PACKAGE)` + `fallback.setPackage`，Toast「找不到三星笔记」保留，无 `ComposerActivity`/固定测试笔记 |
| 空白页首笔与已有页基线（v104） | 通过 | 静态检查 `onPageObjects` 不再在 `list.isEmpty()` 提前 return，所有快照均更新 `page`/`lastList` 并接入 `PageBaseline.onSnapshot`；核心 JVM 测试覆盖空页首笔、已有页首快照、空→多笔、null id；不冒充真机 |
| Context 获取告警降噪（v104） | 通过 | 静态检查：`ActivityThread.currentApplication()` 优先、`AndroidAppHelper` 仅作回退；无 `logT("AndroidAppHelper.currentApplication")`/`logT("currentApplication")` 误报；仅两种方式都失败时通过 `envFailureLogged` 记录一次告警并继续有限重试/fail-closed |
| v105 页面归并（PageTracker） | 通过 | 源码/静态检查：`onPageObjects` 接入 `PageTracker.Observation`，读取公开 `SpenWPage.getId()`/`getRuntimeHandle()` 与每个对象的公开 `getId()`/`getRuntimeHandle()`，不使用时间窗口；`PageTracker` 实现对象列表前缀证明、空候选、fail-closed、groupId；`UndoEntry` 绑定 `PageTracker.currentGroupId()`；`FangSongModule` 在转换/undo/on 后同步 tracker baseline。仅 JVM/静态验证，真机由主 agent 复测 |
| 其余安全边界 | 通过 | `src/` 仅 1 处 `XposedBridge.hookMethod`、无 `hookAllMethods`、无 `WPage_`/`/dev`/`/proc`/`/sys`/挂载/binder/系统字体/启动脚本等 token；无危险广播 op |

### 仅静态/主机验证，必须真机验证的事项

- 上述接收器 flag、broadcaster permission、早期初始化/主 Looper 重试、空列表注册、status 无 page 返回、on/off 有序确认、onResume 刷新、撤销按钮与 undo 结果 extras/UI 分支**全部只通过源码/清单/APK 清单静态验证和主机 JVM 协议测试**，脚本输出明确标注 `source/static only`；**不是真机验证，也没有伪造真机通过结论**。
- 真机验证由主 agent 做：signature 权限是否自动授予模块 App；Notes 新进程无页面/空页时是否已输出 `receiver registered`/`settings loaded` 并响应 `status`（含 `auto=false`）、`on/off` 持久保存、空白页 `undo` 返回 `none`；`broadcastPermission` 与 `RECEIVER_EXPORTED` 在 Android 14 上是否允许 ControlActivity 跨进程送达；有序广播 on/off/status/undo 结果与 UI 确认/刷新是否正确；点击撤销按钮后当前页面最近一次转换是否真正恢复；第三方 App 与普通 `adb shell` 是否被拒绝；Notes 不需要也不声明该权限是否成立；以及 Notes hook/识别器映射/真笔渲染等运行时行为。

## 4. 构建验证（`bash build.sh`）

- 构建成功，产物：`build/fangsong-p0.apk`，大小 2,597,324 字节。
- SHA-256：`fcb6c741b35405d9e6d2846f786f79e325c2eb76c28820197c5a148f5b197cc2`。
- 日志/哈希：`evidence/rebuild-verification/build.log`、`apk.sha256`。
- APK 内容：`AndroidManifest.xml`、`assets/glyphs.txt`、`assets/xposed_init`（`com.ruisui.fangsong.FangSongModule`）、`classes.dex`、签名文件。
- 清单：package `com.ruisui.fangsong`，versionCode 112，versionName `6.0-safety-r13`，minSdk 24，targetSdk 33，声明并请求 signature 权限 `com.ruisui.fangsong.permission.CONTROL`，xposedmodule=true，xposedminversion=93。
- 未执行安装、adb、设备操作。

## 5. 签名检查（离线）

- `apksigner verify --verbose --print-certs build/fangsong-p0.apk`：`Verifies`，v2/v3 签名通过，1 个签名者，DN `CN=FangSong, O=Ruism`，证书 SHA-256 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`；日志 `evidence/rebuild-verification/apk-signature.log`。
- `build/ks.jks` 为旧项目原签名密钥（创建时间 2026-12-15 14:54:14，重建前后 mtime 未变），keystore 证书 SHA-256 与 APK 签名证书完全一致。
- 旧 v57 APK 文件本身在上一轮重建执行 `build.sh` 时已被覆盖，仓库/工作树中不存在旧 APK 副本，因此无法做旧 APK 与新 APK 的文件级证书比对；能确认的是本次沿用同一未改动的 `build/ks.jks` 签名密钥。

## 6. 字形资源检查

- `assets/glyphs.txt`：gzip JSON，9574 个单字符字形键，308,695 条笔画，721,137 个点，全部为 `[radius, points]` 结构，坐标范围 -133..996，无非法键/坏点/短笔画（`evidence/rebuild-verification/asset-check.log`）。

## 7. 主 agent 提供的真机观察（仅记录，不等同 v105 验证）

- Notes 空白页 `status/on/off/undo` 有回执；普通 shell（uid 2000）广播 result=0；模块包进程只记录 ignore、不安装 Samsung hooks。
- 真实 `input stylus swipe` 笔迹进入，第二次新笔触发 2500ms 防抖，识别「咖」后 `removed=4 added=29`；`undo` 记录 `removedAdded=29 restored=4`，截图恢复；**识别准确率未验收**。
- v104 真机复测（Notes PID26734）：新建空白笔记等待 8 秒，`getObjectList` 交替两个不同非空 getId（`33661448-...` 与 `33662672-...`）且均 baseline=0；随后第一笔 stylus swipe 使其中一个 id 变成 `page changed baseline=1`，第二笔在另一包装对象上只触发 `auto strokes 1->2`，识别 `added=1 text="'"`，首笔仍被当基线。这直接证明仅按 wrapper/pageId 不可靠，需要 v105 的对象列表/身份归并；v105 尚未真机验证。
- 以上主 agent 真机观察不是 v105 验证；v105 的页面归并、空白页 0→1/1→2 合并、undo group、已有页保护与新 APK 仍由主 agent 真机复测。

## 8. 尚未验证（真实设备/运行时）

- 未在真实三星笔记/LSPosed 环境安装或运行，所以 `SpenWPage.getObjectList()` 在该 Notes 版本的真实调用顺序、识别器候选零/字符索引格式、SDK 公开构造器与方法兼容性、实际字形渲染效果、真笔压感/侧键、LSPosed 日志与实际撤销/回滚行为均未验证。
- v111 真机结论（记录）：功能通过（首笔基线、公式可见、undo 抑制），但**外观被主人否决**（"粗细不对，一个完整笔画不连贯"），故 v112 返工外观；外观尚未真机验证，也未获主人认可。
- v110 真机结论（记录，公式渲染已通过）：`renderer ready font=160`、`layout 812x266`、`rendered 828x282 opaque=1482`，公开 setImage 生成单个可见 Image，5 笔一次事务替换；但原生 undo 后 2.5 秒被自动重做，v111 修复。
- v109 真机结论（记录，公式未通过）：HME 识别 `+1=1`、`layout 8078x2023`，因宽度驱动的字号 1188 导致布局超限被拒，`stage=build` 根因日志生效，原笔迹保留；v110 已改为行高定字号。
- v108 真机结论（记录，已通过）：温热新页首笔 `baseline=0`、第二笔同页、旧测试页追加 `baseline=2` 只转新增 2 笔、`removed=4 added=10` 后模块写回事件全部 modifying 忽略、MappingCoverage 未越界；公式 HME 识别/布局成功但写回失败（v109 修复）。
- v107 真机结论（记录）：真实手写不经过公开 `SpenWPage.appendObject/appendObjectList`，v107 首笔未转换，原笔迹保留；v108 改用公开 `SpenWNote$ObjectEventListener`，其是否被真实手写触发仍需真机确认，若未触发则保持 fail-closed。
- v107 的 appendObject 精确基线、公式门槛顺序、映射覆盖保护仅 JVM/静态验证，需主 agent 真机复测（温热新页首笔、旧测试页追加保护、HME 正例/undo、混排保留与纯中文/笔形回归）。
- v105 的页面归并修复仅 JVM/静态验证（v105 真机核心闭环已由主 agent 确认：首笔+第二笔合并、识别「八」、undo 恢复、重开不误转）；v106 的三种笔形实际观感/断墨、混排真实映射质量、公式 HME 模型存在性与 Image 可见性、公式 LaTeX 门槛、以及 v106 是否回归 v105 首笔/undo/换页隔离，全部需要主 agent 真机验收。识别准确率与公式编辑 UI 仍未实现/未验收。
- 需后续在隔离、可回滚、经用户授权的环境中做真机冒烟；本分支按要求未安装、未重启、未触碰任何系统文件。
