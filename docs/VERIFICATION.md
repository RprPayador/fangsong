# 重建后验证记录（含跨应用控制与界面撤销复审修复）

环境：本机 Ubuntu 24.04 arm64 chroot，仅主机侧构建与 JVM/静态测试；未连接、未安装到平板。

## 1. 保留性检查

- `evidence/2026-12-17-pre-reboot/` 所有 13 个原始证据文件 SHA-256 校验全部 `OK`，未修改（`evidence/rebuild-verification/evidence-integrity.log`）。
- `legacy/v57/src/com/ruisui/fangsong/FangSongModule.java` 与 `master` blob `a6680d8e...` 一致。
- `legacy/v57/src/com/ruisui/fangsong/ControlActivity.java` 与 `master` blob `03a8df4a...` 一致。
- 重建前 git 快照：`evidence/pre-rebuild/git-snapshot.txt`；跟踪文件哈希：`evidence/pre-rebuild/tracked-sha256.txt`。
- `master` 分支与 `origin/master` 未改动；本分支 `safety-rebuild-v1` 未 push、未 merge。

## 2. 核心 + 控制协议测试（`bash test.sh`）

结果：`OK: 150 assertions passed`（javac 仅 `bootstrap class path not set` 警告），随后 `tools/check_control_security.sh` 输出 `CONTROL_STATIC_CHECKS_OK`。
日志：`evidence/rebuild-verification/test.log`。

覆盖：
- 手势坐标：路径解析、负坐标/小数、空路径、缺坐标、NaN/Infinity、越界、点数上限、点列校验、零高度包围盒。
- 空间/布局：同行/换行拆分、无效框跳过、字符格统一基线/中心、长度不匹配/退化框/纯空白拒绝。
- 笔型与渲染：固定 `InkPen2`、颜色保持、字格笔宽上下限、输出坐标在字格内、压力/时间戳有效、NaN/畸形字形拒绝、`StrokeSpec` 防御复制与非法值拒绝。
- 笔型生命周期：追加全部成功后才删除、追加失败清理已追加对象、删除失败恢复已删除对象、回滚失败标记、观察者异常、提交后不二次改页、撤销式事务恢复原笔画、原对象未被修改。
- 异常回退：识别异常、空识别、非中文、混排、缺字、映射缺失/越界/重叠、字形渲染异常、空构造、追加失败、删除失败、注释过滤、`SafeCall` 捕获 `RuntimeException` 与 `Error`。
- 注释过滤：孤立小点、长直线过滤；多笔画组内小点保留；仅注释行不调用识别器且不改页。
- 控制协议：共享 action `com.ruisui.fangsong.OP`、signature 权限名 `com.ruisui.fangsong.permission.CONTROL`、仅允许 `status`/`on`/`off`/`undo`，旧危险 op（`addstroke`/`formula`/`redall` 等）不在 allow-list；`EXTRA_OP`/`EXTRA_AUTO`/`EXTRA_UNDO_RESULT`、`RESULT_HANDLED` 及 undo 结果 `ok`/`none`/`failed` 常量均已断言。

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
| 其余安全边界 | 通过 | `src/` 仅 1 处 `XposedBridge.hookMethod`、无 `hookAllMethods`、无 `WPage_`/`/dev`/`/proc`/`/sys`/挂载/binder/系统字体/启动脚本等 token；无危险广播 op |

### 仅静态/主机验证，必须真机验证的事项

- 上述接收器 flag、broadcaster permission、撤销按钮、undo 结果 extras/UI 分支只通过源码/清单/APK 清单静态验证和主机 JVM 协议测试；**未在 Android 运行时执行**。
- 必须真机验证：signature 权限是否自动授予模块 App；`broadcastPermission` 是否使 ControlActivity 的 on/off/status/undo 广播成功送达 Notes 进程动态接收器；`RECEIVER_EXPORTED` 在 Android 14 上是否允许跨进程送达；有序广播 status/undo 结果是否返回并在界面正确显示成功/无可撤销/失败；点击撤销按钮后当前页面最近一次转换是否真正恢复（且切换页面/退出 Notes 后显示无可撤销）；第三方 App 与普通 `adb shell` 是否被拒绝；Notes 不需要也不声明该权限是否成立。

## 4. 构建验证（`bash build.sh`）

- 构建成功，产物：`build/fangsong-p0.apk`，大小 2,564,556 字节。
- SHA-256：`1026d69ac5a17b30ff9b42e38a2bf67aeea0433e959922b839f950e8da4e431e`。
- 日志/哈希：`evidence/rebuild-verification/build.log`、`apk.sha256`。
- APK 内容：`AndroidManifest.xml`、`assets/glyphs.txt`、`assets/xposed_init`（`com.ruisui.fangsong.FangSongModule`）、`classes.dex`、签名文件。
- 清单：package `com.ruisui.fangsong`，versionCode 102，versionName `6.0-safety-r3`，minSdk 24，targetSdk 33，声明并请求 signature 权限 `com.ruisui.fangsong.permission.CONTROL`，xposedmodule=true，xposedminversion=93。
- 未执行安装、adb、设备操作。

## 5. 签名检查（离线）

- `apksigner verify --verbose --print-certs build/fangsong-p0.apk`：`Verifies`，v2/v3 签名通过，1 个签名者，DN `CN=FangSong, O=Ruism`，证书 SHA-256 `e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70`；日志 `evidence/rebuild-verification/apk-signature.log`。
- `build/ks.jks` 为旧项目原签名密钥（创建时间 2026-12-15 14:54:14，重建前后 mtime 未变），keystore 证书 SHA-256 与 APK 签名证书完全一致。
- 旧 v57 APK 文件本身在上一轮重建执行 `build.sh` 时已被覆盖，仓库/工作树中不存在旧 APK 副本，因此无法做旧 APK 与新 APK 的文件级证书比对；能确认的是本次沿用同一未改动的 `build/ks.jks` 签名密钥。

## 6. 字形资源检查

- `assets/glyphs.txt`：gzip JSON，9574 个单字符字形键，308,695 条笔画，721,137 个点，全部为 `[radius, points]` 结构，坐标范围 -133..996，无非法键/坏点/短笔画（`evidence/rebuild-verification/asset-check.log`）。

## 7. 尚未验证（真实设备/运行时）

- 未在真实三星笔记/LSPosed 环境安装或运行，所以 `SpenWPage.getObjectList()` 是否在该 Notes 版本被调用、识别器返回的候选零/字符索引格式、SDK 公开构造器与方法兼容性、实际字形渲染效果、真笔压感/侧键、LSPosed 日志与实际撤销/回滚行为均未验证。
- 跨应用控制权限/送达/拒绝行为及新增的界面撤销按钮/undo 结果回传/UI 反馈仅静态验证，需真机冒烟。
- 需后续在隔离、可回滚、经用户授权的环境中做真机冒烟；本分支按要求未安装、未重启、未触碰任何系统文件。
