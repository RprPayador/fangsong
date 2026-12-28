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
- 清单：package `com.ruisui.fangsong`，versionCode 115，versionName `6.0-safety-r16`，minSdk 24，targetSdk 33，声明并请求 signature 权限 `com.ruisui.fangsong.permission.CONTROL`，xposedmodule=true，xposedminversion=93。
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

## 9. v116 离线 PP-OCRv5（主机验证与静态/构建）

- `bash test.sh`：`OK: 6827 assertions passed`（v116 两轮：OCR 协议、CTC 解码、行图渲染、对齐器、Refiner、Converter 入口/混排/公式/缺字/超时/重复/撤销回归；第二轮新增字级置信+margin 门槛、行图几何、模型空间投影、预取规划器、`PendingBatch` 与“部分擦除后旁页快照抢在防抖前”场景）；随后 `tools/check_control_security.sh` 输出 `CONTROL_STATIC_CHECKS_OK: ..., ocr_offline_protocol_v116, ocr_aligner_guards_v116, ocr_ipc_identity_v116, ocr_assets_provenance_v116, ocr_per_char_evidence_v116, ocr_main_thread_safety_v116, pending_batch_passive_read_v116, ocr_device_selftest_v116 (source/static only)`。
- `bash tools/ocr/check_android_packaging.sh`：`PACKAGING_CHECKS_OK`（模型/字典/ARM64 ORT/`:ocr` 服务/签名；`.so` 均为 AArch64，`NEEDED` 闭包仅 libc/libm/libdl/liblog(+libonnxruntime)，导出 `Java_ai_onnxruntime*`）。
- `bash build.sh`：`build/fangsong-p0.apk` 23,667,528 字节，SHA-256 `3dbe1e00ac684f521387e64561dbbc1344095c25a8e0593c3f4a41c26250964a`，清单 package `com.ruisui.fangsong`、versionCode 116、versionName `6.0-safety-r17`，签名证书 SHA-256 `e055b368...fe70`（沿用 `build/ks.jks`）。
- 真实模型验证（Linux ARM64 主机 chroot，非 Android 真机）：`tools/ocr/OcrHostVerify.java` 通过 ONNX Runtime 1.19.2 Linux ARM64 原生库加载 `assets/ocr/ppocrv5_mobile_rec.onnx`，校验字典 18383 条与输出维度 18385；日志 `evidence/v116/host-verify.log`。同轮原图（仓库外）与合成「卢玉倩 / 卢玉情 / 情 / 倩 / 事情 / 感情 / 倩影」对齐样例全部按预期识别并对齐。**报告 0.98 与初版 0.668 的差异已定位为预处理几何**（整图缩放 vs 墨迹裁切+白边补齐），对照数据见 `evidence/v116/qian-confidence-gap.txt`；真实原图当前逐字为 卢 p=0.587/m=0.217、玉 0.971/0.960、倩 0.768/0.604，正/反向与“OCR 未说倩就绝不写倩”的反例都在日志中，笔画映射明确标注为模拟。详见 `docs/FEATURES_V116.md` 第 5 节。
- **未安装 APK、未在 Android 真机或 Notes 界面验证**：`:ocr` 进程绑定、JNI `.so` 加载、真实 HWR 逐笔映射、真实笔迹行图渲染、Binder 权限/包可见性和实际耗时仍需协调者真机复测；所有静态检查和主机 JVM/真实模型验证不等同真机通过。


## 10. v117：修复 PP-OCRv5 真机请求全部回退

- 根因：v116 第二轮把 `OcrPreprocessor.preprocess` 改成右侧白边补齐到 32 倍数（返回 `3*48*paddedWidth`），但 `OcrEngine.recognize` 仍用未补齐的 `resizedW` 建 ONNX 张量。真实请求几乎都在 `OnnxTensor.createTensor` 抛 `OrtException: Shape [1,3,48,W], requires N elements but the buffer has M` → `OcrService` 回 `STATUS_ERROR`，对齐器把它压成笼统 `ocr_error`，且预取缓存和 `ensureLoaded` 会把失败粘住。本轮还发现 `OcrCtcDecoder` 对 emoji 代理对 token 会让 `text.length()` 与逐字数组长度不一致，导致 `result-shape` 校验偶发失败。
- 修复：`OcrEngine` 用 `OcrPreprocessor.inputShape(resizedW)`（含 padded 宽度）建张量并断言缓冲区长度；失败 2s 冷却后可重试、不再永久缓存；`OcrRemoteClient` 只缓存 OK 响应、失败清缓存；错误 detail 经 ASCII 净化截断后拼入 reason（`ocr_error:<Class>:<msg>`），不包含文字/位图；`OcrCtcDecoder` 跳过非单 char token；主线程等待上限 120→200ms；`warmup` 增加 64×112 空白预热推理。
- 平板 Android ART 上真实可重放验证（不安装、不用 binder、不碰 Notes）：`tools/ocr/run_device_probe.sh` 用 `/apex/com.android.art/bin/dalvikvm` 加载已构建 APK 的 `classes.dex`、解压出的 ARM64 `.so`、APK 内模型与字典，`OcrEngine` 加载并推理成功：卢玉倩 0.998、卢玉情 0.999、情/倩/事情/感情/倩影全部正确；真实原图 PGM 输出 `卢玉倩` conf 0.776；`LEGACY_SHAPE=1` 准确复现 v116 的 OrtException shape 错误。日志 `evidence/v117/probe-*.log`。
- 验证边界：本 chroot 的 `/dev/binder` 不可用且禁止改 `/dev`，所以尚未安装 v117 走真实 Binder IPC/Notes 前台交互；Binder 协议只做静态核对。真机复核需观察 `ocr-engine loaded/warmed`、`ocr-ipc recognize ok`、`ocr: applied=true`；若再失败，新 reason 会带异常类别。
- 结果：`bash test.sh` → `OK: 6971 assertions passed` + 静态检查（含 `ocr_tensor_shape_v117`、`ocr_error_detail_v117`、`no_sticky_failure_v117`、`ocr_device_probe_v117`）；`bash build.sh` → `build/fangsong-p0.apk` 23,667,528 字节，SHA-256 `892fab4006827f4183eb945cd518e212a7bf7a48e7174be9c274d3b36ca5e522`，versionCode 117 / versionName `6.0-safety-r18`，签名证书仍 `e055b368…fe70`。


## 11. v118：Notes 工具栏入口、矩形/套索区域转换与公式逐笔笔画（含真机失败修订）

- 已只读反汇编 installed `/tmp/notes.apk`（4.4.46.22）确认：真实手写工具栏由 `HwToolbarOrderManager` 维护 `mItemContainer`/`mChainViewIds`，`buildItemViewByOrder` 建链、`connectConstraint` 用 `ConstraintSet.clone` 对 `ConstraintLayout` 应用横/竖链约束；选择宿主回调为 `SpenObjectSelectListenerImpl.onObjectSelected(ArrayList,ArrayList,boolean)`（并转发给 `HwToolbarPresenter$1`/`DwToolbarPresenter$3`）；原生工具类型由 `WritingToolManager.setSelectionSettingInfo` -> `SpenSettingSelectionInfo.type`（TYPE_LASSO=0/TYPE_RECT=1/...）驱动；`SpenHmeRenderer` 仅有 bitmap `render` API（无 path/outline）。证据 `evidence/v118/notes-api-evidence.txt`。
- 改动（真机失败后修订）：`FangSongModule` hook 公开 `HwToolbarOrderManager.buildItemViewByOrder`，向真实 `mItemContainer`（ConstraintLayout）加带 generated view id 与 `ConstraintLayout.LayoutParams` 的循环「仿宋:关闭/矩形/套索」Button，并通过 `ToolbarChain.appendUnique` 把同一 id 追加进 `mChainViewIds`（失败即 fail-closed 日志，不用悬浮窗/ControlActivity 冒充）；观察宿主公开 `SpenObjectSelectListenerImpl.onObjectSelected`（不注册原生监听器），用 `WritingToolManager.setSelectionSettingInfo` + `HwSettingPresenter` 跟踪原生 `SpenSettingSelectionInfo.type` 并映射到 `SELECT_TYPE_RECTANGLE/LASSO`，仅接受匹配回调；350ms 静默后按 `SelectionPolicy` 校验（单页/活动页/全 stroke/活体/非空/无重复/类型匹配），`SelectionBinding` 将回调 wrapper 解析到活体页对象，用 `SelectionBatch` + 每行 collecting Converter 计划且**只执行一次** `Replacement.replace`（单 append-first 事务、一条 undo）；`selectionMode` 持久化于 fangsong 偏好，经 `ControlProtocol` (`selectionmode` / `selectionMode`) 在 status 返回；区域模式下暂停自动防抖转换，切回 off 重设 baseline；保留 v116/117 的 PendingBatch/OCR 安全机制。
- 公式：新增纯 Java `FormulaTracer`（Zhang-Suen 细化 + 邻接图折线 + RDP 简化 + 等比 FormulaPlacement 映射 + 笔宽/点数/笔画数上限）；`buildFormulaObjectsLocked` 保留 HME 识别/渲染，把透明 bitmap alpha 墨迹追踪为多个 `StrokeSpec`，逐个经 `SamsungBridge.createStroke` 生成真实 InkPen2 笔画对象，绝不使用 `SpenObjectImage`/位图对象；与中文共用同一 Replacement/undo 事务；失败保留原笔迹。`SamsungBridge.createFormulaImage` 已删除。
- 真机首轮失败（记录于 `evidence/v118/device-failure-and-fix.txt`）：前一版 v118 在真实 Notes 触发 `ConstraintLayout` `ConstraintSet.clone` 崩溃（`All children of ConstraintLayout must have ids to use ConstraintSet`，因为 `onInflated` 加了无 id 子视图），以及原生选择监听注册 `InvocationTargetException: null`。修订版改为 `HwToolbarOrderManager.buildItemViewByOrder` 建链按钮（generated view id + ConstraintLayout.LayoutParams + `ToolbarChain`）并改为观察宿主 `SpenObjectSelectListenerImpl.onObjectSelected` + 追踪 `WritingToolManager.setSelectionSettingInfo` 原生工具类型；两项均尚未真机复验。
- 测试：`bash test.sh` → `OK: 7352 assertions passed` + 静态检查（新增 `formula_vector_trace_v118`、`selection_mode_toolbar_v118`、`selection_single_transaction_v118`）；新增 `FormulaTracer` 单测、`SelectionMode/Policy/SelectionBatch/SelectionBinding` 与 `ToolbarChain` 单测、`Converter` 公式多笔画对象单测与 undo 往返。13 个真实公式 bbox mask 追踪统计见 `evidence/v118/formula-trace-fixtures.log`。
- 构建/签名：`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`，versionCode 118 / versionName `6.0-safety-r19`，签名证书仍 `e055b368…fe70`；`tools/ocr/check_android_packaging.sh` 通过。
- **未做真机验证**：按任务约束未安装修订版 APK、未重启 Notes、未做前台触摸/选择，且本 chroot 的 `/dev/binder` 不可用。真实工具栏按钮显示/无崩溃、Notes 原生矩形/套索回调、公式笔画真机擦除/追加/撤销、自动擦写与 OCR 真机日志仍待真机按 `docs/FEATURES_V118.md` 第 7 节确认；本轮不声称真机验收通过。

- v118 第三轮修订（真机数学选区修复）：新增 `SelectionMath`、`Converter.convertSelectionWholeGroupFormula/convertSelectionLine`、`SelectionBatch.Plan.kept/planGroup`、`planSelectionGroupFormulaLocked`、选区 OCR 预热/预取；显式选区整组数学可信时先整组公式保留上下标/分式，整组不可信时保护原数学簇不改写错误 HWR 汉字，真实中文+公式混排继续转换 CJK，无二维结构的编号/标点走普通文本计划不再整区拒绝。`bash test.sh` 7352 断言 + 静态检查；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第四轮修订：`SelectionMath.analyze/boundCount/compact/wholeGroupEligible/spatialRows`、整组 HME 硬上限 64 笔与 ≤2 行、`math-keep` 整组保护、`withUnmappedProtected`+`textRuns` 缺口保护、简单单行公式（x=1）走 HME、纯编号标题不再被几何否决。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第五轮修订：修复 `partial-coverage` 契约（`kept = complement(valid, removed)`）、整组 2D 数学优先且禁止子行独立公式（`convertSelectionGroup`/`allowFormula`）、公式布局 `fitWithin` 限定选区外接框、冷启动 `autoEnabledBeforeArea` 同步；日志去除识别原文并输出每行 total/removed/added/kept/covered。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第六轮修订：`SelectionMath.hasMathContext` 数学上下文门禁（整组优先、行计划禁公式/禁 CJK 重写数学、超限整组保留、外围可置信文本单独转）、bound 证据不再被 compact 宽度否决（29/34 的 bound=8 触发整组路径）、`TextRunGuard` 逐字几何校验拒绝拆分/合并错认。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第七轮修订：`SelectionMath.separatedOutside`（外围分离 ink 不送 HME，`formula+kept`）与 `SelectionMath.textDominantReading`（CJK 为主且簇较小则走文本路径，编号保留）；整组覆盖计数日志。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第八轮修订：撤回 `separatedOutside` 几何拆分写回（恢复纯 21/29 笔整式整组 HME）、单行与整组都以「有真实 CJK 笔画映射」为文本证据优先并禁 HME、数学簇不被 CJK 读数改写（簇外字符才转，簇覆盖整组则保守保留）。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第九轮修订：`SelectionMath.singleRowTextLine`（≥2 CJK 且单行即文本）短路单行中文，避免 OCR 只对齐 1 字时仍被 `math-keep`；新增只含计数的决策日志（cjkChars/cjkMapped/textDominant/singleRowText/decision）。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- 修订 11（源码回归为主）：决策日志增加 `objects=<选中笔数>`；新增 `testSelectionEvidenceRulesV118` 覆盖「6 笔残缺选择 + 空/拉丁读数不判文本、同样几何 CJK 读数才判文本、单字不足为证」。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。v10 的 6 笔尝试为无效样本（页面滚动），未据其改算法。

- v118 第十轮修订：文本行判定后把 `ignoreMathMask` 传入行计划，避免误报复用几何掩码保住整行；`SelectionMath.cjkEvidenceSplit` 区分簇内假 CJK 与簇外独立文字，纯整式恢复整组 HME、混排保守整组保留；新增 cjk split 计数日志。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第十一轮修订：`cjkEvidenceSplit` 改用 `mathMask` 锚点盒（不再用扩展簇），34 笔公式+连接字判混排整组保留；`TextRunGuard` 两遍校验避免离群长线框污染整行（长线保留、其余字可转）。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第十二轮修订：`SelectionMath.annotationMask`（长直且穿过 ≥3 条笔画的注记）与 `Converter.convertTextLineWithoutAnnotations`（剔除注记后重新识别、注记始终 kept、无证据整行保留）；新增注记计数日志。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 第十三轮修订：跨字注记的单行一律整行保留（删除去线重识别写回路径），日志 `selection: line annotation-excluded annotations=N removed=0 keptChars=N reason=annotation-line`；普通中文/公式/混排/橡皮路径不变。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- 工具栏交互改版：主入口移至真实工具栏链末尾（竖排即底部），主区域为仿宋转换总开关（`仿宋开/关` + 无障碍描述），小箭头打开锚定在 item 下方的设置面板（总开关/自动停笔/公式/选区/矩形-套索偏好），设置立即持久化；新增 `core/ConversionSettings`、`core/ToolbarEntryModel` 与 `testToolbarMasterAndPanelV118`。`bash test.sh` 7352 断言；`build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `1e81690f402787b7712ac5c7ced2acdc16d0faddca8a037fa9117f35833508df`。尚未真机复验。

- v118 r20 工具栏详情入口纠偏（真机反馈“哪有详情页啊，只有开和关啊”）：r19 入口在竖排工具栏滚动链末尾（约 y=1972–2040、视口到 1688），主文本约 58×42px、详情仅 16×26px 裸“▾”。改为同一真实工具栏项内两独立点击区：主区 `仿宋 开/关`（只切总开关，不展开详情/不改选区公式，深绿/深灰视觉区分）+ 下方占满宽度 `详情 ▾` 按钮（11sp 粗体、48px 高、浅灰底分隔）；入口 68×112px（主 68×64 + 详情 68×48，保持 68px 宽），日志记录 entry/main/detail 实际宽高；面板标题“仿宋转换设置”，5 行（总开关/自动停笔转换/公式转换/选区转换/选区方式），每行≥48dp，状态用开/关与●/○，立即持久化并刷新，非法偏好忽略；面板先测量后经 `PanelLayout.position` 放锚点右侧并双向 clamp 到可见窗口，`PopupWindow.showAtLocation` + focusable/outsideTouchable/背景/OnDismissListener，点外部或返回键关闭且不穿透。新增 `testToolbarVisibilityV118` 与静态检查 `toolbar_visibility_r20`；r20 后续修复总开关关闭时 `applyConversionSettingsLocked` 误把运行时 false 写回 `auto/formula` 偏好的问题（改为持久化 `conversionSettings.auto/formula` 期望值，运行时仍受总开关 gate；`loadSettingsLocked` 不变），新增 `testConversionPreferencePersistenceR20` 与静态检查 `toolbar_prefs_persistence_r20` 证明 off→reload→on 保留 auto/formula 且 off 仍阻断；`bash test.sh` → `OK: 7423 assertions passed`（原 7352 无回退）+ `CONTROL_STATIC_CHECKS_OK: ..., toolbar_visibility_r20, toolbar_prefs_persistence_r20 (source/static only)`；`bash build.sh` → `build/fangsong-p0.apk` 23,708,488 字节，SHA-256 `426a45036dddeb0c1c2ed49a2a93306e489fd2c5f230076b890c3be814c4c096`，versionCode 118 / versionName `6.0-safety-r20`，签名证书仍 `e055b368…fe70`；`tools/ocr/check_android_packaging.sh` 通过。**本轮未安装、未触屏、未操作 Notes 前台，真机入口尺寸/面板可见性与交互仍待协调者验收。**

- v118 r21 选区根因修复（真机 r20 反馈：详情面板开启选区后原生矩形/套索选墨迹无变化）：26 笔单行日志显示 HWR 19 字非 CJK、OCR `ocr_count_mismatch`、随后未证明 HME 返回 null 却 `math-keep kept=26`。修复 `Converter.convertSelectionLine`：`simpleFormula` 与 `stacked` 分离，可信无 `\` 命令/无二维几何 HME（如 `x=1`）可接受；HME null/不可信时只有 `probe.strong && boundCount>=2` 强二维数学才 `math-keep`，否则回落文本计划（强二维/混排整组保留不变），并只尝试一次 HME。`OcrTextAligner` 新增保守单行 OCR 空间回落（高行/逐字置信度与余量、可见字全 CJK、逆 `LineImage` x 区间映射有序连续笔画组、每笔覆盖一次、`TextRunGuard` 字盒校验；歧义保留墨迹），生成标准 Recognition 复用现有文本计划/单事务/一条 undo。新增无内容日志 `selection: formula decision scope=... accepted=... reason=...`、`ocr: spatial fallback accepted=... category=... chars=...` 与 `contains-non-stroke` 的 `nonStrokeClasses=<类名>`（只读检查 `SpenObjectContainer` 有 public `getObjectList` 但无安全页面/撤销 API 只替换子笔画，故不解包、不触碰文本/图片对象）。新增 JVM `testSelectionOcrFallbackR21`、`testSelectionFormulaFallbackR21` 与静态检查 `selection_ocr_fallback_r21`/`formula_fallthrough_r21`/`nonstroke_class_log_r21`；`bash test.sh` → `OK: 7467 assertions passed`；`bash build.sh` → `build/fangsong-p0.apk` 23,712,584 字节，SHA-256 `8189a6d88caab9b89b2624c859c1d5111a3b043b5eead6e25ff13929005f6326`，versionCode 118 / versionName `6.0-safety-r21`，签名证书仍 `e055b368…fe70`；`tools/ocr/check_android_packaging.sh` 通过。**本轮未安装、未触屏、未操作 Notes 前台，不声称真机通过。**
- v118 r22 手写公式笔画：新增 `core/HandwrittenMathGlyphs`（137 键手写中心线，`y` 恰好 1 条连续笔画，`1` 恰好 1 条紧凑斜竖无底横/顶部钩，覆盖数字/大小写/符号/希腊/算子）与 `core/HandwrittenFormulaRenderer`（分组、分式、上下标 0.62、根号、伸缩括号、`\left/\right`、算子词与希腊命令；未知/畸形返回 null 有界分类；经 `HandStrokeBuilder` 输出连续 InkPen2 `StrokeSpec`，等比缩放到 `FormulaPlacement` target 并严格位于 `selectionFormulaBound` 内）。`FangSongModule.buildFormulaObjectsLocked` 先尝试手写渲染器、失败保留既有 HME 位图/`FormulaTracer` 回落，日志仅计数 `formula: hand vector strokes=... points=... penSize=... path=hand|fallback-hme` 与有界分类；r20/r21 选区/工具栏/单事务/撤销/擦除/强二维保护不变。新增 JVM `testHandwrittenMathGlyphsR22`/`testHandwrittenFormulaRendererR22` 与静态检查 `handwritten_formula_r22`/`handwritten_formula_fallback_r22`；`bash test.sh` → `OK: 48450 assertions passed`；`bash build.sh` → `build/fangsong-p0.apk` 23,728,968 字节，SHA-256 `1eecc03e239c66b0945fbfd7a21d303d898a3bdade0abebb7358763437d007d3`，versionCode 118 / versionName `6.0-safety-r22`，签名证书仍 `e055b368…fe70`；`tools/ocr/check_android_packaging.sh` 通过。**仅源码/单测/静态/构建，未安装、未触屏、未操作 Notes 前台，不声称真机通过。**
