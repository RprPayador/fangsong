#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
python3 - "$ROOT" <<'PY'
import hashlib, os, pathlib, re, subprocess, sys, tempfile, zipfile
import xml.etree.ElementTree as ET

root = pathlib.Path(sys.argv[1])
ANDROID = "{http://schemas.android.com/apk/res/android}"
PERM = "com.ruisui.fangsong.permission.CONTROL"
ACTION = "com.ruisui.fangsong.OP"
NOTES_PACKAGE = "com.samsung.android.app.notes"
NOTES_HOME = "com.samsung.android.app.notes.memolist.MemoListActivity"

_JAVA_COMMENT_OR_STRING_RE = re.compile(
    r"//[^\n]*"
    r"|/\*.*?\*/"
    r'|"(?:\\.|[^"\\])*"'
    r"|'(?:\\.|[^'\\])*'",
    re.S,
)

def read(path):
    return (root / path).read_text(encoding="utf-8")

def norm(text):
    return re.sub(r"\s+", " ", text)

def strip_java_comments(text):
    def _repl(match):
        token = match.group(0)
        if token.startswith('"') or token.startswith("'"):
            return token
        return "\n" * token.count("\n") if "\n" in token else " "
    return _JAVA_COMMENT_OR_STRING_RE.sub(_repl, text)

def strip_java_comments_and_strings(text):
    def _repl(match):
        token = match.group(0)
        if token.startswith('"'):
            return '""'
        if token.startswith("'"):
            return "''"
        return "\n" * token.count("\n") if "\n" in token else " "
    return _JAVA_COMMENT_OR_STRING_RE.sub(_repl, text)

def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

def sha_zip_entry(zf, entry_name):
    h = hashlib.sha256()
    with zf.open(entry_name, "r") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

_JAVA_BRACE_LEX_RE = re.compile(
    r"//[^\n]*"
    r"|/\*.*?\*/"
    r'|"(?:\\.|[^"\\])*"'
    r"|'(?:\\.|[^'\\])*'"
    r"|[{}]",
    re.S,
)

def method_body(text, header_pattern):
    m = re.search(header_pattern, text, re.S)
    assert m is not None, "method not found: " + header_pattern
    body_start = None
    depth = 0
    for tok_match in _JAVA_BRACE_LEX_RE.finditer(text, m.end()):
        tok = tok_match.group(0)
        if tok == "{":
            if body_start is None:
                body_start = tok_match.end()
                depth = 1
            else:
                depth += 1
        elif tok == "}":
            if body_start is not None:
                depth -= 1
                if depth == 0:
                    return text[body_start:tok_match.start()]
    assert False, "method body end not found: " + header_pattern

# 1. Manifest: signature-level custom permission requested by the module app.
tree = ET.parse(root / "AndroidManifest.xml")
manifest = tree.getroot()
perms = [e for e in manifest.findall("permission")
         if e.attrib.get(ANDROID + "name") == PERM]
assert len(perms) == 1, "exactly one CONTROL permission must be declared"
assert perms[0].attrib.get(ANDROID + "protectionLevel") == "signature", \
    "CONTROL permission must be signature-protected"
uses = [e for e in manifest.findall("uses-permission")
        if e.attrib.get(ANDROID + "name") == PERM]
assert len(uses) == 1, "module app must request its own signature permission"
all_uses = [e.attrib.get(ANDROID + "name") for e in manifest.findall("uses-permission")]
assert all_uses == [PERM], "module must not request extra permissions: %r" % all_uses
assert manifest.find("queries") is not None, "module manifest should declare Notes package query"
svcs = [e for e in manifest.findall(".//service")
        if e.attrib.get(ANDROID + "name") == ".OcrService"]
assert len(svcs) == 1, "exactly one OCR service declaration expected"
assert svcs[0].attrib.get(ANDROID + "process") == ":ocr", "OCR service must run in :ocr process"
assert svcs[0].attrib.get(ANDROID + "exported") == "true", "OCR service must be bindable by Notes process"
assert svcs[0].attrib.get(ANDROID + "permission") is None, "OCR service must not require signature permission so Notes can bind"
app = manifest.find("application")
assert app is not None and app.attrib.get(ANDROID + "extractNativeLibs") == "true", \
    "native OCR runtime must be extractable on install"
receivers = manifest.findall(".//receiver")
assert not receivers, "control receiver must stay dynamic, not manifest-exported"
acts = [e for e in manifest.findall(".//activity")
        if e.attrib.get(ANDROID + "name") == ".ControlActivity"]
assert len(acts) == 1 and acts[0].attrib.get(ANDROID + "exported") == "true", \
    "ControlActivity launcher entry missing"

# 2. Protocol constants/allow-list, Notes home target, explicit result codes.
protocol = read("src/com/ruisui/fangsong/core/ControlProtocol.java")
protocol_n = norm(protocol)
assert 'ACTION = "%s"' % ACTION in protocol_n
assert 'PERMISSION = "%s"' % PERM in protocol_n
assert 'NOTES_PACKAGE = "%s"' % NOTES_PACKAGE in protocol_n
assert 'NOTES_HOME_ACTIVITY = "%s"' % NOTES_HOME in protocol_n
for op in ("status", "on", "off", "undo"):
    assert 'OP_%s = "%s"' % (op.upper(), op) in protocol
assert 'EXTRA_OP = "op"' in protocol
assert 'EXTRA_AUTO = "auto"' in protocol
assert 'EXTRA_UNDO_RESULT = "undoResult"' in protocol
assert "RESULT_HANDLED = 1" in protocol
assert 'UNDO_OK = "ok"' in protocol and 'UNDO_NONE = "none"' in protocol
assert 'UNDO_FAILED = "failed"' in protocol
assert 'OP_INK_STYLE = "inkstyle"' in protocol_n
assert 'EXTRA_INK_STYLE = "inkStyle"' in protocol_n
assert 'EXTRA_MIXED = "mixed"' in protocol_n
assert 'EXTRA_FORMULA = "formula"' in protocol_n
assert 'EXTRA_VALUE = "value"' in protocol_n
assert 'OP_MIXED = "mixed"' in protocol_n
assert 'OP_FORMULA = "formula"' in protocol_n
for bad in ("addstroke", "tryconvert", "inktest", "redall", "shift", "methods"):
    assert '"%s"' % bad not in protocol, "dangerous op in protocol: " + bad
assert "isAllowedOp" in protocol and "isControlPermission" in protocol
assert "isControlTargetPackage" in protocol, "ControlProtocol 必须提供控制广播目标包名校验方法 isControlTargetPackage"

# 3. Notes-process receiver registration: API 33 overload with broadcaster
#    permission + explicit RECEIVER_EXPORTED (fail closed when absent).
module = read("src/com/ruisui/fangsong/FangSongModule.java")
module_n = norm(module)
assert "ControlProtocol.PERMISSION" in module, "broadcaster permission not wired"
assert 'getField("RECEIVER_EXPORTED")' in module, "RECEIVER_EXPORTED flag not used"
assert "RECEIVER_NOT_EXPORTED" not in module, "must not use RECEIVER_NOT_EXPORTED"
assert "BroadcastReceiver.class, IntentFilter.class, String.class, Handler.class, int.class" in module_n, \
    "API 33 registerReceiver overload with broadcastPermission+flags missing"
assert "BroadcastReceiver.class, IntentFilter.class, int.class" not in module_n, \
    "must not use flag-only registerReceiver overload without broadcaster permission"
assert "register5.invoke(appCtx, receiver, filter, ControlProtocol.PERMISSION, mainHandler, exportedFlag)" in module_n, \
    "broadcaster permission / exported flag not passed to API 33 registration"
assert "register4.invoke(appCtx, receiver, filter, ControlProtocol.PERMISSION, mainHandler)" in module_n, \
    "pre-33 fallback must still pass broadcaster permission"
# Six explicit public-method hooks: getObjectList (snapshot), appendObject and
# appendObjectList (precise baseline), WritingToolManager.setSelectionSettingInfo
# (native tool type tracker), SpenObjectSelectListenerImpl.onObjectSelected
# (host selection observer), HwToolbarOrderManager.buildItemViewByOrder (real
# toolbar chain entry). No hookAllMethods and no XposedHelpers alias hooks.
module_code_n = norm(strip_java_comments_and_strings(module))
assert len(re.findall(r"\bhookMethod\s*\(", module_code_n)) == 6, \
    "expected six targeted public hooks in FangSongModule.java (page snapshot, append x2, selection tool type, selection observer, toolbar chain entry)"
assert len(re.findall(r"\bhookAllConstructors\s*\(", module_code_n)) == 1, \
    "only SpenWNote constructors may be hooked for the public listener"
assert "hookAllMethods" not in module
for alias_hook in ("findAndHookMethod", "findAndHookConstructor", "hookAllMethods"):
    assert not re.search(r"\b" + alias_hook + r"\b", module_code_n), \
        "forbidden Xposed hook alias in FangSongModule.java: " + alias_hook
assert 'findClass("com.samsung.android.sdk.pen.worddoc.SpenWNote", cl)' in module_n
assert 'SpenWNote$ObjectEventListener' in module
assert 'getMethod("registerObjectEventListener", listenerClass)' in module_n
assert "java.lang.reflect.Proxy.newProxyInstance(" in module_n
assert "onObjectAdded" in module_n
assert "PageTracker.isUserAddEvent(historyType)" in module_n
assert "onObjectAddedEvent(" in module_n and "pageTracker.onObjectAddedEvent(" in module_n
for bad in ("WNote_registerObjectEventListener", "Model_WPage", "WPage_AppendObject",
            "nativeHook", "Hook_Method"):
    assert bad not in module, "forbidden private/native token: " + bad
tracker_src = read("src/com/ruisui/fangsong/core/PageTracker.java")
assert "HISTORY_UNDO = 1" in tracker_src and "HISTORY_REDO = 2" in tracker_src
assert "isUserAddEvent" in tracker_src
assert "onObjectAddedEvent" in tracker_src
assert "if (baseline < 0) baseline = newObjectIndex;" in norm(tracker_src), \
    "authoritative baseline must never move backwards"

# 6c. v109: closed-note registration guard and bounded formula diagnostics.
assert "closedNotes" in module and "CLOSED_NOTE_LIMIT" in module
assert "isNoteClosed(" in module_n and 'getMethod("isClosed")' in module_n
assert 'getMethod("getHandle")' in module_n
assert "isAlreadyClosed(" in module_n
assert "note already closed; listener skipped" in module
assert "registerObjectEventListener skipped: note already closed" in module
assert "closedNoteLog.shouldLog(" in module_n, \
    "closed-note degrade logging must be throttled"
assert module_n.count("closedNoteLog.shouldLog(") == 2, \
    "both closed-note log sites must be throttled"
assert "ClosedNoteLogPolicy(" in module_n
log_policy = read("src/com/ruisui/fangsong/core/ClosedNoteLogPolicy.java")
log_n = norm(log_policy)
assert "shouldLog(int closedCount)" in log_n and "limitReported" in log_n
assert "closedCount % reportEvery == 0" in log_n
history_src = read("src/com/ruisui/fangsong/core/HistoryGuard.java")
history_n = norm(history_src)
assert "isHistoryEvent" in history_n and "HISTORY_UNDO" in history_n
assert "onHistoryEvent" in history_n and "onUserAdd" in history_n
assert "isSuppressedFor" in history_n
undo_src = read("src/com/ruisui/fangsong/core/UndoReconcile.java")
undo_n = norm(undo_src)
assert "Action { DROP, KEEP, CLEAR }" in undo_n
assert "anyAddedStillPresent" in undo_n and "anyOriginalPresent" in undo_n
assert "historyGuard.onHistoryEvent(" in module_n, \
    "history events must drive the suppression guard"
assert "historyGuard.onUserAdd(" in module_n
assert "historyGuard.isSuppressedFor(pageTracker.currentGroupId())" in module_n
assert "reconcileUndoAfterHistoryLocked(" in module_n
assert "UndoReconcile.decide(" in module_n
assert "forceBaseline(" in module_n and "history-restored-baseline" in module_n
assert "auto: skipped; history restore suppression active" in module_n, \
    "conversion must be skipped while suppression is active"
assert "module-undo-baseline" in module_n, \
    "module undo must adopt restored ink as baseline"
sizing_src = read("src/com/ruisui/fangsong/core/FormulaSizing.java")
sizing_n = norm(sizing_src)
assert "MAX_FONT = 160f" in sizing_n and "MIN_FONT = 36f" in sizing_n
assert "h * HEIGHT_RATIO" in sizing_n, "font must derive from height"
assert "boxWidth" in sizing_n
assert "FormulaSizing.fontSize(box.width(), box.height())" in module_n, \
    "renderer font must use the height-driven sizing helper"
assert "Math.max(box.width(), box.height()) * 0.65f" not in module_n, \
    "width-driven font sizing must be removed"
assert 'logT("registerObjectEventListener", t)' not in module, \
    "closed-note registration must not print a stack per stroke"
assert "logFormulaFailure(" in module_n
assert "Converter.Diagnostics" in module_n
assert "onFormulaFailure(" in module_n
assert "root=" in module and "formula: failed stage=" in module
converter_src = read("src/com/ruisui/fangsong/core/Converter.java")
converter_n = norm(converter_src)
formula_helper_src = read("src/com/ruisui/fangsong/core/FormulaExecutionHelper.java")
formula_helper_n = norm(formula_helper_src)
assert "interface Diagnostics" in converter_n
assert 'report("recognize", t)' in formula_helper_n
assert 'report("build", t)' in formula_helper_n
assert 'report("box", bad)' in formula_helper_n
bridge_src = read("src/com/ruisui/fangsong/SamsungBridge.java")
bridge_n = norm(bridge_src)
# v118: formula must be rendered as real strokes; no image/bitmap objects.
assert "SpenObjectImage" not in bridge_src and "createFormulaImage" not in bridge_src, \
    "v118 formula path must not use image objects"
assert 'wp.getMethod("appendObject", SamsungBridge.baseClass())' in module_n
assert 'wp.getMethod("appendObjectList", ArrayList.class)' in module_n
assert 'pageObj.getClass().getMethod("getObjectCount", boolean.class)' in module_n
assert "if (modifying) return;" in module_n, "append hook must ignore module writes"
assert "onUserAppend(" in module_n and "pageTracker.onUserAppend(" in module_n
for bad in ("WPage_", "addstroke", "tryconvert", "inktest", "redall",
            "/dev", "/proc", "/sys", "mount", "binder",
            "Model_WPage", "SpenObjectFormula", "SpenObjectMath"):
    assert bad not in module, "forbidden scope token in module: " + bad

# 4. Notes-only lifecycle: early control init and no framework hook.
lifecycle_src = read("src/com/ruisui/fangsong/core/HostLifecyclePolicy.java")
lifecycle_n = norm(lifecycle_src)
assert "ControlProtocol.NOTES_PACKAGE.equals(packageName)" in lifecycle_n \
    and "ControlProtocol.NOTES_PACKAGE.equals(processName)" in lifecycle_n, \
    "HostLifecyclePolicy 必须精确校验包名与进程名均为三星笔记主进程"
assert "retryPending" in lifecycle_n and "LIMIT_REACHED" in lifecycle_n, \
    "HostLifecyclePolicy 必须包含待执行重试去重标记与上限决策"

load_body = norm(method_body(module, r"public void handleLoadPackage\(XC_LoadPackage\.LoadPackageParam lp\)"))
assert "if (lp == null) return;" in load_body
assert "!HOST_PACKAGE.equals(lp.packageName)" in load_body
assert "ignore module package" in load_body and "no Samsung hooks" in load_body
assert "HostLifecyclePolicy.isHostMainProcess(lp.packageName, lp.processName)" in load_body, \
    "handleLoadPackage 必须按 lp.processName 过滤三星笔记后台子进程"
assert 'log("handleLoadPackage Notes v" + VERSION)' in load_body
assert load_body.index("!HOST_PACKAGE.equals(lp.packageName)") < load_body.index("SamsungBridge.init")
assert load_body.index("HOST_PACKAGE.equals(lp.packageName)") < load_body.index("ensureEnvironmentLocked()")
assert load_body.index("lp.processName") < load_body.index("ensureEnvironmentLocked()"), \
    "handleLoadPackage 的 lp.processName 主进程过滤必须先于 ensureEnvironmentLocked()"
assert load_body.index("lp.processName") < load_body.index("SamsungBridge.init"), \
    "handleLoadPackage 的 lp.processName 主进程过滤必须先于 SamsungBridge.init"
assert load_body.index("lp.processName") < load_body.index("installHook"), \
    "handleLoadPackage 的 lp.processName 主进程过滤必须先于 installHook"
assert load_body.index("ensureEnvironmentLocked()") < load_body.index("installHook")
assert load_body.index("regReceiverLocked()") < load_body.index("installHook")
assert "scheduleInitRetryLocked()" in load_body
assert "hostLifecycle.shouldInitBridge()" in load_body \
    and "hostLifecycle.shouldInstallHooks()" in load_body, \
    "handleLoadPackage 必须对桥接初始化与钩子安装提供入口幂等保护"
assert "synchronized (lock)" in load_body \
    and load_body.index("synchronized (lock)") < load_body.index("SamsungBridge.init") \
    and load_body.index("synchronized (lock)") < load_body.index("installHook"), \
    "handleLoadPackage 必须在 synchronized (lock) 内保护桥接与钩子安装"

bridge_init_body = norm(method_body(bridge_src, r"static synchronized void init\(ClassLoader cl\)"))
for nulled_field in ("objectIdMethod = null;", "strokeConstructor = null;", "strokeGetPointsMethod = null;"):
    assert nulled_field not in bridge_init_body, \
        f"SamsungBridge.init 不得在解析前将静态反射字段置空: {nulled_field}"

env_body = norm(method_body(module, r"private static void ensureEnvironmentLocked\(\)"))
assert "ActivityThread" in env_body and "currentApplication" in env_body
assert "AndroidAppHelper" in env_body
assert "loadSettingsLocked()" in env_body
assert 'logT("currentApplication"' not in module, "no noisy ActivityThread stack trace"
assert 'logT("AndroidAppHelper.currentApplication"' not in module, "expected ClassNotFound must not warn"
assert "envFailureLogged" in module and "after ActivityThread and AndroidAppHelper" in module, \
    "only warn once when both context lookups fail"
retry_body = norm(method_body(module, r"private static void scheduleInitRetryLocked\(\)"))
assert "INIT_RETRY_LIMIT" in retry_body and "postDelayed" in retry_body
assert "Looper.getMainLooper()" in retry_body
assert "ensureEnvironmentLocked()" in retry_body and "regReceiverLocked()" in retry_body
assert "appCtx != null && settingsLoaded" not in retry_body, \
    "scheduleInitRetryLocked 不得因 appCtx != null && settingsLoaded 在 reg==false 时提前退出"
assert "hostLifecycle.requestInitRetry(reg)" in retry_body \
    and "hostLifecycle.onInitRetryRun()" in retry_body \
    and "hostLifecycle.onInitRetryScheduleFailed()" in retry_body, \
    "scheduleInitRetryLocked 必须通过 HostLifecyclePolicy 去重并在运行/异常时清除待执行标记"

# 5. Empty-list snapshot still initializes and PageTracker resolves wrapper aliases.
page_body = norm(method_body(module, r"private static void onPageObjects\(XC_MethodHook\.MethodHookParam p\)"))
assert "ensureEnvironmentLocked()" in page_body
assert "if (!reg) regReceiverLocked()" in page_body
assert "if (!reg && appCtx == null) scheduleInitRetryLocked()" not in page_body, \
    "onPageObjects 不得仅在 appCtx == null 时才触发初始化重试"
assert "if (!reg) scheduleInitRetryLocked()" in page_body, \
    "onPageObjects 必须在 !reg 时触发去重初始化重试"
assert page_body.index("ensureEnvironmentLocked()") < page_body.index("instanceof List")
assert page_body.index("if (!reg) regReceiverLocked()") < page_body.index("instanceof List")
assert "if (list.isEmpty()) return;" not in page_body, "empty list must not bypass registration/baseline"
assert "pageTracker.onObservation(observation, autoEnabled)" in page_body
assert "PageTracker.Observation" in page_body
assert "SamsungBridge.objectKey(o)" in page_body
assert "pageIdOf(p.thisObject)" in page_body and "pageRuntimeHandleOf(p.thisObject)" in page_body
assert "autoBaseline = decision.baseline;" in page_body
assert "lastSeenSize = decision.lastSeen;" in page_body
assert "snapshot ignored; wrapper=" in module and "same visual page merged" in module
assert "reason=" in module
assert "list.isEmpty() ? \" (empty page)\"" in module, "empty page baseline log missing"
assert 'getMethod("getId")' in module and 'getRuntimeHandle' in module
bridge_src = read("src/com/ruisui/fangsong/SamsungBridge.java")
assert "PageTracker.ObjectKey objectKey(" in bridge_src
assert '"getId"' in bridge_src and '"getRuntimeHandle"' in bridge_src
tracker_src = read("src/com/ruisui/fangsong/core/PageTracker.java")
tracker_n = norm(tracker_src)
assert "sameAs(ObjectKey" in tracker_n and "contentProvesSamePage" in tracker_n
assert "same-visual-page:" in tracker_n and "new-page-baseline" in tracker_n
assert "empty-candidate-first-stroke" in tracker_n and "existing-page-baseline" in tracker_n
for bad in ("currentTimeMillis", "nanoTime", "sleep("):
    assert bad not in tracker_src, "PageTracker must not use time guessing: " + bad
baseline_src = read("src/com/ruisui/fangsong/core/PageBaseline.java")
assert "pageChanged" in baseline_src and "clearUndo" in baseline_src
assert "fromEmptyBaseline && size > 1" in norm(baseline_src), \
    "empty->multi-stroke safety baseline missing"

# 6. Broadcast responses do not depend on non-empty page/list.
hb_body = norm(method_body(module, r"private static void handleBroadcast\(BroadcastReceiver self, Intent intent\)"))
assert "ControlProtocol.isAllowedOp(op)" in hb_body
assert "ControlProtocol.OP_STATUS.equals(op)" in hb_body
assert "ControlProtocol.OP_ON.equals(op)" in hb_body and "ControlProtocol.OP_OFF.equals(op)" in hb_body
assert "ControlProtocol.OP_UNDO.equals(op)" in hb_body
assert hb_body.count("self.setResultCode(ControlProtocol.RESULT_HANDLED)") >= 3
assert hb_body.count("self.setResultExtras(values)") >= 3
assert "values.putBoolean(ControlProtocol.EXTRA_AUTO, autoEnabled)" in hb_body
assert "values.putString(ControlProtocol.EXTRA_UNDO_RESULT, undo)" in hb_body
assert 'self.setResultData("auto=" + autoEnabled)' in hb_body
assert 'self.setResultData("undo=" + undo)' in hb_body
status_start = hb_body.index("ControlProtocol.OP_STATUS.equals(op)")
onoff_start = hb_body.index("ControlProtocol.OP_ON.equals(op)")
status_block = hb_body[status_start:onoff_start]
assert "page == null" not in status_block and "list.isEmpty" not in status_block, \
    "status must not depend on page/list"

undo_body = norm(method_body(module, r"private static String doUndoLocked\(\)"))
assert "if (page == null || undoStack.isEmpty())" in undo_body
assert "return ControlProtocol.UNDO_NONE" in undo_body
assert undo_body.index("if (page == null || undoStack.isEmpty())") < undo_body.index("Replacement.replace")
assert "return ControlProtocol.UNDO_OK" in undo_body
assert "return ControlProtocol.UNDO_FAILED" in undo_body
assert "pageTracker.currentGroupId()" in undo_body and "entry.groupId != currentGroup" in undo_body
assert "pageTracker.currentGroupId()" in module_n, "undo entries must record visual page group id"
assert "pageTracker.updateBaseline" in module, "module must sync tracker baseline after mutations"

# 6b. v106 feature toggles: ink style, mixed runs, gated formula.
assert "InkStyle.isKnownKey(key)" in module_n, "ink style key must be validated"
assert "saveStringLocked(\"inkStyle\", inkStyle.key)" in module_n
assert "saveBoolLocked(formulaOp ? \"formula\" : \"mixed\", enable)" in module_n
assert "mixedEnabled = prefs.getBoolean(\"mixed\", false)" in module_n, "mixed must default off"
assert "formulaEnabled = prefs.getBoolean(\"formula\", false)" in module_n, "formula must default off"
assert "InkStyle.byKey(prefs.getString(\"inkStyle\", InkStyle.KEY_STANDARD))" in module_n
assert "renderGlyphLocked(ch, cell, color" in module_n
assert "FormulaGate.isUsableLayout" in module_n
assert "FormulaGate.isPlausible" in formula_helper_src
assert "SpenHmeRecognizerLatex" in module and "SpenHmeRenderer" in module
assert "SpenObjectImage" not in module and "createFormulaImage" not in module, \
    "v118 formula path must not insert image/bitmap objects"
for bad in ("SpenObjectFormula", "SpenObjectMath", "WPage_", "hookAllMethods"):
    assert bad not in module, "forbidden formula path token: " + bad
formula_src = read("src/com/ruisui/fangsong/core/FormulaGate.java")
assert "MAX_STROKES" in formula_src and "MAX_BITMAP_EDGE" in formula_src
converter_src = read("src/com/ruisui/fangsong/core/Converter.java")
converter_n = norm(converter_src)
assert "formulaEnabled" in converter_n and "mixedEnabled" in converter_n
assert "if (!hasCjk && formulaEnabled && formula != null)" in converter_n, \
    "formula path must be CJK-free and opt-in only"
assert "MixedPlanner.plan(" in converter_n
assert "MappingCoverage.fullCoverage(" in converter_n, \
    "whole-line CJK replacement must prove full map coverage"
assert 'if (!hasCjk && formulaEnabled && formula != null)' in converter_n
assert "FormulaGate.isPlausible(latex" in formula_helper_n, "HME latex must still be gated"
assert "formula gate rejected" not in converter_n, \
    "weak HWR text must not block the HME call"
coverage_src = read("src/com/ruisui/fangsong/core/MappingCoverage.java")
assert "fullCoverage" in coverage_src and "expected == strokeCount" in norm(coverage_src)
assert "Replacement.replace(runStrokes, additions, page, observer)" in converter_n, \
    "mixed conversion must be one transaction"
mixed_src = read("src/com/ruisui/fangsong/core/MixedPlanner.java")
assert "hasGlyph" in mixed_src and "return null" in mixed_src
ink_src = read("src/com/ruisui/fangsong/core/InkStyle.java")
ink_n = norm(ink_src)
for key in ("standard", "bold", "pressure"):
    assert '"%s"' % key in ink_src, "missing ink style: " + key
assert "STANDARD" in ink_n and "BOLD" in ink_n and "PRESSURE" in ink_n

# 7. ControlActivity sender chain and explicit Notes home launch.
activity = read("src/com/ruisui/fangsong/ControlActivity.java")
activity_n = norm(activity)
assert "import android.content.ComponentName;" in activity
assert "ControlProtocol.ACTION" in activity
assert "ControlProtocol.EXTRA_OP" in activity
assert "ControlProtocol.OP_ON" in activity and "ControlProtocol.OP_OFF" in activity
assert "ControlProtocol.OP_STATUS" in activity and "ControlProtocol.OP_UNDO" in activity
assert 'checkSelfPermission(ControlProtocol.PERMISSION)' in activity
assert "sendBroadcast(" not in activity_n, "all control sends must be confirmable ordered broadcasts"
assert activity_n.count("sendOrderedBroadcast(intent, null,") >= 3, \
    "on/off/status/undo must pass null receiverPermission (Notes must not need permission)"
assert ACTION not in activity, "activity should use shared ControlProtocol.ACTION"

# 控制广播目标包名与统一构造器门禁：防止隐式有序广播被第三方应用劫持或窃听。
control_intent_builder = norm(method_body(activity, r"private Intent newControlIntent\(String op\)"))
assert "new Intent(ControlProtocol.ACTION)" in control_intent_builder, \
    "统一控制广播构造器 newControlIntent 必须使用 ControlProtocol.ACTION"
assert ".setPackage(ControlProtocol.NOTES_PACKAGE)" in control_intent_builder, \
    "统一控制广播构造器 newControlIntent 必须通过 setPackage(ControlProtocol.NOTES_PACKAGE) 限定三星笔记目标包名"
assert ".putExtra(ControlProtocol.EXTRA_OP, op)" in control_intent_builder, \
    "统一控制广播构造器 newControlIntent 必须写入 ControlProtocol.EXTRA_OP"
bare_control_intents = re.findall(r"new\s+Intent\s*\(\s*ControlProtocol\.ACTION\b", activity)
assert len(bare_control_intents) == 1, \
    "ControlActivity 仅允许在 newControlIntent 内构造 1 处 ControlProtocol.ACTION，禁止散落裸构造（当前数量=%d）" % len(bare_control_intents)
control_broadcast_methods = (
    ("setAuto", r"private void setAuto\(boolean enabled\)"),
    ("queryStatus", r"private void queryStatus\(\)"),
    ("setInkStyle", r"private void setInkStyle\(final String key\)"),
    ("setHandStyle", r"private void setHandStyle\(final String key\)"),
    ("setFeature", r"private void setFeature\(String op, final boolean enable\)"),
    ("setSelectionMode", r"private void setSelectionMode\(final String key\)"),
    ("undoLast", r"private void undoLast\(\)"),
)
for method_name, method_sig in control_broadcast_methods:
    body_raw = method_body(activity, method_sig)
    body_n = norm(body_raw)
    assert "newControlIntent(" in body_n, \
        "控制广播方法 %s 必须通过统一构造器 newControlIntent 生成 Intent" % method_name
    assert not re.search(r"new\s+Intent\s*\(\s*ControlProtocol\.ACTION\b", body_raw), \
        "控制广播方法 %s 禁止直接调用裸 new Intent(ControlProtocol.ACTION)" % method_name
    assert "sendOrderedBroadcast(intent, null," in body_n, \
        "控制广播方法 %s 必须保留 sendOrderedBroadcast(intent, null, ...) 以兼容三星笔记签名" % method_name

setauto = method_body(activity, r"private void setAuto\(boolean enabled\)")
setauto_n = norm(setauto)
assert "ControlProtocol.OP_ON" in setauto_n and "ControlProtocol.OP_OFF" in setauto_n
assert "sendOrderedBroadcast(intent, null," in setauto_n
assert "ControlProtocol.RESULT_HANDLED" in setauto_n and "ControlProtocol.EXTRA_AUTO" in setauto_n
assert "if (actual == enabled)" in setauto_n
assert "Notes" in setauto, "on/off UI must show confirmed Notes result"
assert "handler.postDelayed" not in setauto_n

query = method_body(activity, r"private void queryStatus\(\)")
query_n = norm(query)
assert "ControlProtocol.OP_STATUS" in query_n
assert "sendOrderedBroadcast(intent, null," in query_n
assert "ControlProtocol.RESULT_HANDLED" in query_n and "ControlProtocol.EXTRA_AUTO" in query_n

onres = norm(method_body(activity, r"@Override protected void onResume\(\)"))
assert "super.onResume()" in onres and "queryStatus()" in onres, \
    "ControlActivity must refresh status on returning to foreground"

assert 'button("撤销最近一次仿宋转换' in activity, "visible undo button missing"
assert "setInkStyle(" in activity and "setFeature(" in activity
assert "InkStyle.all()" in activity, "control page must list ink styles"
assert "ControlProtocol.OP_MIXED" in activity and "ControlProtocol.OP_FORMULA" in activity
assert "ControlProtocol.OP_INK_STYLE" in activity
assert activity_n.count("sendOrderedBroadcast(intent, null,") >= 5, \
    "style/feature sends must also be confirmable ordered broadcasts"
assert "公式转换（实验，默认关闭）" in activity, "formula UI must be labelled experimental/off"
for bad in ("ComposerActivity",):
    assert bad not in activity, "must not open editor activity: " + bad
assert "undoLast()" in activity
assert "ControlProtocol.EXTRA_UNDO_RESULT" in activity
assert "ControlProtocol.UNDO_OK" in activity and "ControlProtocol.UNDO_NONE" in activity
undo_act = norm(method_body(activity, r"private void undoLast\(\)"))
assert "if (!hasControlPermission())" in undo_act
assert "ControlProtocol.OP_UNDO" in undo_act
assert "sendOrderedBroadcast(intent, null," in undo_act
assert "ControlProtocol.RESULT_HANDLED" in undo_act and "ControlProtocol.EXTRA_UNDO_RESULT" in undo_act
for ui_text in ("撤销成功", "无可撤销", "撤销失败", "当前 Samsung Notes 页面", "当前 Notes 进程内最近一次转换"):
    assert ui_text in activity, "missing undo UI feedback/scope text: " + ui_text

open_body = norm(method_body(activity, r"private void openNotes\(\)"))
assert "new Intent(Intent.ACTION_MAIN)" in open_body
assert "Intent.CATEGORY_LAUNCHER" in open_body
assert "setComponent(new ComponentName( ControlProtocol.NOTES_PACKAGE, ControlProtocol.NOTES_HOME_ACTIVITY))" in open_body, \
    "openNotes must set explicit normal Notes home component"
assert "startActivity(launch)" in open_body
assert "getLaunchIntentForPackage(ControlProtocol.NOTES_PACKAGE)" in open_body, \
    "fallback launcher lookup must be package-scoped"
assert open_body.index("setComponent(") < open_body.index("getLaunchIntentForPackage("), \
    "explicit component must be tried before fallback"
assert "fallback.setPackage(ControlProtocol.NOTES_PACKAGE)" in open_body, \
    "fallback must stay package-scoped"
assert 'Toast.makeText(this, "找不到三星笔记"' in activity
assert "ComposerActivity" not in activity, "must not open ComposerActivity"
assert ".memolist.MemoListActivity" not in activity, \
    "ControlActivity must use ControlProtocol.NOTES_HOME_ACTIVITY instead of hardcoding .memolist.MemoListActivity"
for bad in ("addstroke", "tryconvert", "inktest", "redall"):
    assert bad not in activity, "dangerous op in activity: " + bad

# 8. Existing loop safety boundary and repo-wide 6-hook / alias redlines across src/**/*.java.
src_files = sorted((root / "src").rglob("*.java"))
src = "\n".join(p.read_text(encoding="utf-8") for p in src_files)
assert "hookAllMethods" not in src
for bad in ("/dev", "/proc", "/sys", "WPage_", "system/fonts", "init.rc"):
    assert bad not in src, "forbidden system token in src: " + bad
module_rel = pathlib.Path("src/com/ruisui/fangsong/FangSongModule.java")
total_hook_methods = 0
total_hook_ctors = 0
for java_path in src_files:
    rel_path = java_path.relative_to(root)
    cleaned_code = norm(strip_java_comments_and_strings(java_path.read_text(encoding="utf-8")))
    for forbidden_hook in ("findAndHookMethod", "findAndHookConstructor", "hookAllMethods"):
        assert not re.search(r"\b" + forbidden_hook + r"\b", cleaned_code), \
            "forbidden Xposed hook API %s in %s" % (forbidden_hook, rel_path)
    assert "XposedBridge.hookAllMethods" not in cleaned_code, \
        "forbidden XposedBridge.hookAllMethods in %s" % rel_path
    hm_count = len(re.findall(r"\bhookMethod\s*\(", cleaned_code))
    hc_count = len(re.findall(r"\bhookAllConstructors\s*\(", cleaned_code))
    if rel_path != module_rel:
        assert hm_count == 0, "unexpected XposedBridge.hookMethod outside FangSongModule.java: %s (%d)" % (rel_path, hm_count)
        assert hc_count == 0, "unexpected hookAllConstructors outside FangSongModule.java: %s (%d)" % (rel_path, hc_count)
    total_hook_methods += hm_count
    total_hook_ctors += hc_count
assert total_hook_methods == 6, \
    "repo-wide XposedBridge.hookMethod count must be strictly 6, got %d" % total_hook_methods
assert total_hook_ctors == 1, \
    "repo-wide hookAllConstructors count must be strictly 1, got %d" % total_hook_ctors

# 9. Optional APK check: compiled manifest keeps signature protection and single uses-permission.
apk = root / "build/fangsong-p0.apk"
aapt = pathlib.Path(os.environ.get("ANDROID_BUILD_TOOLS", "/usr/lib/android-sdk/build-tools/29.0.3")) / "aapt"
if apk.exists() and aapt.exists():
    out = subprocess.check_output(
        [str(aapt), "dump", "xmltree", str(apk), "AndroidManifest.xml"], text=True)
    lines = out.splitlines()
    idx = next((i for i, line in enumerate(lines) if line.strip().startswith("E: permission")), -1)
    assert idx >= 0, "APK manifest missing permission element"
    block = "\n".join(lines[idx:idx + 5])
    assert PERM in block and "protectionLevel" in block and "0x2" in block, \
        "APK manifest protectionLevel is not signature(0x2):\n" + block
    uses_perm_indices = [
        i for i, line in enumerate(lines)
        if line.strip().startswith("E: uses-permission")
    ]
    assert len(uses_perm_indices) == 1, \
        "APK manifest must declare strictly 1 uses-permission, found %d" % len(uses_perm_indices)
    u_idx = uses_perm_indices[0]
    u_indent = len(lines[u_idx]) - len(lines[u_idx].lstrip(" "))
    u_block_lines = []
    for line in lines[u_idx + 1:]:
        if not line.strip():
            continue
        if (len(line) - len(line.lstrip(" "))) <= u_indent:
            break
        u_block_lines.append(line)
    u_block = "\n".join(u_block_lines)
    assert ('"%s"' % PERM) in u_block, \
        "APK manifest sole uses-permission must be %s:\n%s" % (PERM, u_block)
    print("APK manifest: signature permission + single uses-permission verified")

# 6d. v112: hand-authored stroke-order glyphs and three visual candidates.
hand_src = read("src/com/ruisui/fangsong/core/HandWrittenGlyphs.java")
hand_n = norm(hand_src)
assert "手" in hand_src and "写" in hand_src and "转" in hand_src
assert "字" in hand_src and "体" in hand_src and "八" in hand_src and "中" in hand_src
assert "logicalStrokeCount" in hand_n and "strokes(char ch)" in hand_n
assert "styleIndex(char ch)" in hand_n, "per-character style index must be stable"
style_src = read("src/com/ruisui/fangsong/core/HandStyle.java")
style_n = norm(style_src)
for key in ("regular", "natural", "flowing"):
    assert '"%s"' % key in style_src, "missing hand candidate: " + key
assert "placeStroke(" in style_n and "place(float gx" in style_n
assert "Math.min(cell.width() / 1000f, cell.height() / 900f)" in style_n, \
    "hand placement must preserve the reference 1000:900 aspect"
builder_src = read("src/com/ruisui/fangsong/core/HandStrokeBuilder.java")
builder_n = norm(builder_src)
assert "DENSIFY_SPACING = 1.75f" in builder_n
assert "MAX_STEP = 6f" in builder_n
assert "catmull(" in builder_n and "chaikin(" in builder_n and "densify(" in builder_n
assert "limitSlew(pres, 0.05f)" in builder_n, "pressure must be slew limited"
assert "smoothPressure(pres)" in builder_n
assert "PRESSURE_CONTRAST = 0.25f" in builder_n, "hand pressure must stay near the reference 1.0"
assert "maxWidthJump(" in builder_n, "rendered width curve must be checkable"
assert "GlyphRenderer.FIXED_PEN_NAME" in builder_n, "hand strokes must reuse the Notes pen"
assert "MAX_PEN_SIZE = 20f" in builder_n, "pen weight cap must be raised for real hand weight"
assert 'setCurveEnabled' in read("src/com/ruisui/fangsong/SamsungBridge.java"), \
    "generated strokes must enable Samsung curve rendering"
assert "HandStrokeBuilder.build(" in module_n, \
    "the Notes write-back path must use the shared hand stroke builder"
repo_src = read("src/com/ruisui/fangsong/GlyphRepository.java")
assert "getSkeletonGlyph(" in repo_src
assert "root.optJSONArray(String.valueOf(ch))" in repo_src, \
    "glyph asset must be the single source of glyph shapes"
assert "HandWrittenGlyphs" not in repo_src, \
    "v113: hand-authored glyphs must not override the asset"
assert "placeSkeletonStroke(logical, cell)" in module_n, \
    "v113: every glyph stroke is placed by the shared skeleton placement"
assert "HandWrittenGlyphs.has(" not in module_n, \
    "v113: no separate hand-authored placement path"
assert "charIndexCounter" not in module_n, "per-character index must not leak across conversions"
assert 'OP_HAND_STYLE = "handstyle"' in protocol_n
assert 'EXTRA_HAND_STYLE = "handStyle"' in protocol_n
assert "HandStyle.isKnownKey(key)" in module_n
assert 'saveStringLocked("handStyle", handStyle.key)' in module_n
assert "HandStyle.byKey(prefs.getString(\"handStyle\", HandStyle.KEY_REGULAR))" in module_n
assert "HandStyle.all()" in activity
assert "setHandStyle(" in activity
assert "字迹：" in activity
# The old per-fragment glyph renderer must no longer be the write-back path.
assert "GlyphRenderer.render(glyphs.getGlyph(ch)" not in module_n

# 6e. v114: eraser/removal sync, exact pending stroke tracking, uniform typography, user pen width match.
assert "onObjectRemoved" in module_n and "onObjectRemovedEvent(" in module_n, \
    "v114: ObjectEventListener must handle onObjectRemoved for eraser"
assert "pageTracker.onObjectRemovedEvent(" in module_n, \
    "v114: PageTracker must update baseline on object removal"
assert "onObjectRemovedEvent(" in tracker_src, \
    "v114: PageTracker.onObjectRemovedEvent missing"
assert "PendingBatch" in module_n and "prunePendingAgainstLastListLocked(" in module_n, \
    "v116: exact pending stroke tracking missing"
assert "refreshLastListForceLocked(" in module_n, \
    "v114: unconditional list refresh after erasure missing"
assert "SamsungBridge.penSize(" in module_n and "SamsungBridge.penName(" in module_n, \
    "v114: module must read user stroke penSize and penName"
assert "matchUserPenSize(" in builder_n and "penWidthCalibration(" in builder_n, \
    "v114: HandStrokeBuilder must calibrate user pen width"
assert "PageTypography" in module_n and "PageTypography" in converter_n, \
    "v114: per-page uniform typography must be wired"
typo_src = read("src/com/ruisui/fangsong/core/PageTypography.java")
assert "resolveAnchor(" in typo_src and "onObjectsRemoved(" in typo_src and "pruneMissing(" in typo_src

# 6f. v115: formula gate, long-page grouping, aspect-preserving placement, mixed formula segments.
assert manifest.attrib.get(ANDROID + "versionCode") == "132", "v132 manifest versionCode"
assert manifest.attrib.get(ANDROID + "versionName") == "6.0-safety-r38", "v132 manifest versionName"
assert "static final int VERSION = 132;" in module, "v132 log version"
assert "static final int VERSION = 114;" not in module
gate_src = read("src/com/ruisui/fangsong/core/FormulaGate.java")
gate_n = norm(gate_src)
assert "MAX_STROKES = 64" in gate_n, "v115 gate stroke cap must stay conservative"
assert "MAX_LENGTH = 512" in gate_n
assert "leftCount" in gate_n and "braceDepth" in gate_n
for token in ("frac", "sqrt", "lim", "int", "sum", "left", "right", "mid", "in",
              "leq", "geq", "lt", "gt", "varDelta", "rightarrow"):
    assert '"%s"' % token in gate_src, "v115 gate missing LaTeX token: " + token
placement_src = read("src/com/ruisui/fangsong/core/FormulaPlacement.java")
placement_n = norm(placement_src)
assert "public static Geom.Box fit(" in placement_n
assert "public static float maxWidthFor(" in placement_n
assert "centerY" in placement_n and "inkBox.left" in placement_n
assert "FormulaPlacement.fit(" in module_n, "v118 module must place traced formula by aspect"
assert "new android.graphics.RectF(box.left, box.top, box.right, box.bottom)" not in module_n, \
    "v118 formula must not stretch to original ink box"
geom_src = read("src/com/ruisui/fangsong/core/Geom.java")
geom_n = norm(geom_src)
assert "sortedMedian(" in geom_n and "hasLocalContinuity(" in geom_n
assert "lineCy" in geom_n and "lineSize" in geom_n
mixed_formula_src = read("src/com/ruisui/fangsong/core/MixedFormulaPlanner.java")
mixed_formula_n = norm(mixed_formula_src)
assert "MAX_FORMULA_STROKES = FormulaGate.MAX_STROKES" in mixed_formula_n
assert "onlyWhitespace" in mixed_formula_n and "canMergeFormula" in mixed_formula_n
assert "return null" in mixed_formula_src
assert "MixedFormulaPlanner.plan(" in converter_n
assert "convertMixedFormulaSegments(" in converter_n
assert "mixed formula plan ambiguous; keep ink" in converter_src
assert "mixed formula recognition failed; keep ink" in converter_src
assert "mixed formula latex not plausible; keep ink" in converter_src
assert "mixed formula build failed; keep ink" in converter_src
assert converter_n.count("Replacement.replace(") >= 3, "mixed formula must share single-tx replacement"
assert "SpenHmeSegment" not in src and "SpenHmeRecognizerSegment" not in src, \
    "v115 must not call unverified hidden segmentation APIs"


# 6g. v116: offline PP-OCRv5 in :ocr, identity-guarded IPC, HWR-aligned text refinement.
protocol_src = read("src/com/ruisui/fangsong/core/OcrProtocol.java")
assert 'HOST_PACKAGE = "com.samsung.android.app.notes"' in protocol_src
assert 'MODULE_PACKAGE = "com.ruisui.fangsong"' in protocol_src
assert 'MODEL_VERSION = "PP-OCRv5_mobile_rec_onnx"' in protocol_src
assert "OUTPUT_DIM = DICT_ENTRIES + 2" in protocol_src
assert "MAX_IMAGE_WIDTH = 2048" in protocol_src and "MAX_IMAGE_BYTES = MAX_IMAGE_WIDTH * MAX_IMAGE_HEIGHT" in protocol_src
assert "REQUEST_TIMEOUT_MS = 800" in protocol_src
assert "PEN_WIDTH = 4.8f" in protocol_src
assert "LINE_MARGIN = 6" in protocol_src and "INPUT_WIDTH_PAD = 32" in protocol_src
assert "MAIN_THREAD_WAIT_MS = 200" in protocol_src, \
    "main-thread IPC wait must be hard-capped below the worker budget"
assert "ONNXRUNTIME_VERSION = \"1.19.2\"" in protocol_src
align_src = read("src/com/ruisui/fangsong/core/OcrTextAligner.java")
align_n = norm(align_src)
for token in ("ocr_count_mismatch", "low_confidence", "low_char_confidence",
              "low_char_margin", "MIN_CHAR_MARGIN",
              "geometry_mismatch", "geometry_order", "hwr_map_invalid",
              "hwr_map_overlap", "ocr_shape_mismatch", "ocr_timeout",
              "out.start = hwr.start.clone()", "out.end = hwr.end.clone()"):
    assert token in align_n, "v116 aligner missing guard: " + token
assert "isCjkChar" in align_src and "MAX_CENTER_DEVIATION" in align_src
assert "OcrTextAligner" in read("src/com/ruisui/fangsong/core/OcrTextRefiner.java")
refiner_src = read("src/com/ruisui/fangsong/core/OcrTextRefiner.java")
assert "OcrLineRenderer.render(" in refiner_src and "client.recognize(" in refiner_src
assert "return hwr;" in refiner_src
assert "interface TextRefiner<T>" in converter_n and "textRefiner.refine(candidates, candidatePoints, rec)" in converter_n
assert "OcrTextRefiner" in module_n and "new OcrTextRefiner<Object>(ocrClient, OCR_LISTENER)" in module_n
assert "OcrRemoteClient" in module_n and "ocrClient.ensureBound()" in module_n
# No character-level hardcoding of 情/倩 (or any name) in executable code:
# comments may cite the real sample, code may not branch on those characters.
code_only = []
for path in sorted((root / "src").rglob("*.java")):
    for line in path.read_text(encoding="utf-8").splitlines():
        stripped = line.strip()
        if stripped.startswith("*") or stripped.startswith("//") or stripped.startswith("/*"):
            continue
        code_only.append(line)
# The required v118 r20 UI label "详情" legitimately contains the character 情;
# strip only that exact UI word before enforcing the OCR-name hardcoding ban.
code = "\n".join(code_only).replace("详情", "")
for ch in ("情", "倩", "卢", "玉"):
    assert ch not in code, "no per-character/name hardcoding in src code: " + ch
OFFLINE_NETWORK_BANNED_TOKENS = (
    "java.net",
    "HttpURLConnection",
    "AsynchronousSocketChannel",
    "ServerSocketChannel",
    "SocketChannel",
    "DatagramChannel",
    "Socket",
    "URLConnection",
    "INTERNET",
    "javax.net",
    "android.webkit.WebView",
    "android.app.DownloadManager",
    "android.net.http",
    "okhttp3",
    "retrofit2",
)
for java_path in src_files:
    rel_path = java_path.relative_to(root)
    java_text = java_path.read_text(encoding="utf-8")
    for bad in OFFLINE_NETWORK_BANNED_TOKENS:
        assert bad not in java_text, \
            "v116 OCR must remain offline: %s in %s" % (bad, rel_path)
service_src = read("src/com/ruisui/fangsong/OcrService.java")
guard_src = read("src/com/ruisui/fangsong/OcrAccessGuard.java")
policy_src = read("src/com/ruisui/fangsong/core/OcrAccessPolicy.java")
client_src = read("src/com/ruisui/fangsong/OcrRemoteClient.java")
engine_src = read("src/com/ruisui/fangsong/OcrEngine.java")
on_start_body = method_body(service_src, r"public int onStartCommand\(Intent intent, int flags, int startId\)")
assert "stopSelf(startId)" in on_start_body and "START_NOT_STICKY" in on_start_body, \
    "OcrService.onStartCommand must stopSelf(startId) and return START_NOT_STICKY to prevent keep-alive"
assert "private final OcrBinder binder = new OcrBinder();" in service_src, \
    "OcrService must hold a singleton OcrBinder instance"
on_bind_body = method_body(service_src, r"public IBinder onBind\(Intent intent\)")
assert "return binder;" in on_bind_body and "new OcrBinder()" not in on_bind_body, \
    "OcrService.onBind must return the singleton binder without allocating per bind"
assert "getCallingUid" not in on_bind_body and "isAllowedCaller" not in on_bind_body, \
    "OcrService.onBind must not rely on ineffective main-thread Binder.getCallingUid() checks"
assert "OcrAccessGuard.isAllowedCaller(OcrService.this, uid)" in service_src, "service must check caller on every transact"
assert "OcrAccessGuard.shouldLogRejection(uid)" in service_src, "service must throttle unauthorized transaction logs"
assert service_src.index("OcrAccessGuard.isAllowedCaller(OcrService.this, uid)") < service_src.index("enforceInterface(OcrProtocol.DESCRIPTOR)"), \
    "onTransact must verify caller UID before parsing Parcel payloads"
assert "OcrAccessPolicy" in guard_src and "SystemClock.elapsedRealtime()" in guard_src, \
    "OcrAccessGuard must use OcrAccessPolicy with monotonic clock"
assert "shouldLogRejection" in guard_src, "OcrAccessGuard must expose rejection log throttling"
assert "DEFAULT_CACHE_TTL_MS" in policy_src and "DEFAULT_MAX_ENTRIES" in policy_src and "DEFAULT_DENY_LOG_COOLDOWN_MS" in policy_src, \
    "OcrAccessPolicy must define bounded TTL cache and deny-log cooldown constants"
assert "LinkedHashMap" in policy_src and "evictOldestLocked" in policy_src, \
    "OcrAccessPolicy must bound memory with capacity eviction"
assert "getPackagesForUid(callingUid)" in guard_src
assert 'OcrProtocol.HOST_PACKAGE.equals(pkg)' in guard_src and 'OcrProtocol.MODULE_PACKAGE.equals(pkg)' in guard_src
assert "getCallingUid()" in service_src
assert "new ArrayBlockingQueue<Runnable>(1)" in client_src, "OCR client queue must be bounded to one"
assert "inFlight.compareAndSet(false, true)" in client_src
assert "future.get(waitMs, TimeUnit.MILLISECONDS)" in client_src
assert "DeadObjectException" in client_src and "linkToDeath" in client_src
assert "dropConnection(" in client_src and "not-bound" in client_src
engine_code = strip_java_comments(engine_src)
assert "OrtEnvironment.getEnvironment" in engine_code and "createSession(" in engine_code, \
    "OcrEngine must create an ONNX Runtime session via OrtEnvironment.getEnvironment"
assert "createSession(modelPath, options)" in engine_code, \
    "OcrEngine must load the verified model from app-private cache by file path"
assert "OcrProtocol.MODEL_SHA256.equals(modelSha)" in engine_code, \
    "OcrEngine must verify OcrProtocol.MODEL_SHA256 before creating session"
assert "OcrProtocol.DICT_SHA256.equals(dictSha)" in engine_code, \
    "OcrEngine must verify OcrProtocol.DICT_SHA256 before creating session"
assert engine_code.index("OcrProtocol.DICT_SHA256.equals(dictSha)") < engine_code.index("createSession("), \
    "OcrEngine must verify dictionary SHA-256 before createSession("
assert engine_code.index("OcrProtocol.MODEL_SHA256.equals(modelSha)") < engine_code.index("createSession("), \
    "OcrEngine must verify model SHA-256 before createSession("
assert "getCodeCacheDir()" in engine_code and "getCacheDir()" in engine_code, \
    "OcrEngine must restrict cached model files to app-private cache directories"
assert "OcrModelCache.ensureCachedModel(" in engine_code, \
    "OcrEngine must stream-verify and atomically stage models via OcrModelCache"
for bad_ext in ("getExternalCacheDir", "getExternalFilesDir", "getExternalStorageDirectory", "/sdcard"):
    assert bad_ext not in engine_code, \
        "OcrEngine must never load or cache models on external storage: " + bad_ext
assert "buffer.isDirect()" in engine_code and "FloatBuffer.wrap(" not in engine_code, \
    "OcrEngine.recognize must pass a direct FloatBuffer to OnnxTensor.createTensor"
scratch_src = read("src/com/ruisui/fangsong/core/OcrScratchBuffer.java")
assert "ByteBuffer.allocateDirect(" in scratch_src and "ByteOrder.nativeOrder()" in scratch_src, \
    "OcrScratchBuffer must allocate native-order direct ByteBuffer for zero-copy inference"
assert "outShape[2] != OcrProtocol.OUTPUT_DIM" in engine_src
assert "OcrCtcDecoder.decode(" in engine_src
on_trim_body = method_body(service_src, r"public void onTrimMemory\(int level\)")
on_low_body = method_body(service_src, r"public void onLowMemory\(\)")
assert "engine.close()" not in on_trim_body and "engine.close()" not in on_low_body, \
    "OcrService.onTrimMemory/onLowMemory must reclaim asynchronously off the main thread"
assert "lmEngine.close" not in on_trim_body and "lmEngine.close" not in on_low_body, \
    "OcrService.onTrimMemory/onLowMemory must reclaim LmEngine asynchronously off the main thread"
assert "ScheduledThreadPoolExecutor" in service_src and "OcrIdlePolicy" in service_src, \
    "OcrService must schedule background idle unload via OcrIdlePolicy"
assert "MAX_IMAGE_WIDTH" in service_src and "STATUS_BUSY" in service_src
assert "inFlight.compareAndSet(false, true)" in service_src
assert "onTransact" in service_src and "Binder.getCallingUid()" in service_src

# Offline MacBERT4CSC + jieba lexicon security, XNNPACK exclusion, and private cache checks.
lm_src = read("src/com/ruisui/fangsong/LmEngine.java")
lm_code = strip_java_comments(lm_src)
lm_code_n = norm(lm_code)
assert "Xnnpack" not in lm_code and "addXnnpack" not in lm_code and "XNNPACK" not in lm_code, \
    "LmEngine must NEVER enable XNNPACK (SIGSEGV under ORT 1.19.2 ARM64 XNNPACK on SM-X900)"
assert "setIntraOpNumThreads(4)" in lm_code_n and "setInterOpNumThreads(1)" in lm_code_n \
    and "OptLevel.ALL_OPT" in lm_code_n, \
    "LmEngine must use CPUExecutionProvider with intraOpNumThreads=4, interOpNumThreads=1, OptLevel.ALL_OPT"
assert "OcrModelCache.ensureCachedGzipModel(" in lm_code_n, \
    "LmEngine must stream-verify and decompress model via OcrModelCache.ensureCachedGzipModel"
assert "OcrProtocol.LM_LEXICON_SHA256.equals(lexSha)" in lm_code_n, \
    "LmEngine must verify LM_LEXICON_SHA256 before loading lexicon"
assert "OcrProtocol.LM_VOCAB_SHA256.equals(vocabSha)" in lm_code_n, \
    "LmEngine must verify LM_VOCAB_SHA256 before loading tokenizer"
assert "OcrProtocol.LM_MODEL_ONNX_SHA256.equals(verified.sha256)" in lm_code_n, \
    "LmEngine must verify decompressed LM_MODEL_ONNX_SHA256 before createSession("
assert lm_code.index("OcrProtocol.LM_VOCAB_SHA256.equals(vocabSha)") < lm_code.index("createSession(") \
    and lm_code.index("OcrProtocol.LM_MODEL_ONNX_SHA256.equals(verified.sha256)") < lm_code.index("createSession("), \
    "LmEngine must verify vocab and ONNX SHA-256 before createSession("
assert "getCodeCacheDir()" in lm_code and "getCacheDir()" in lm_code, \
    "LmEngine must store decompressed ONNX only in app-private cache"
for bad_ext in ("getExternalCacheDir", "getExternalFilesDir", "getExternalStorageDirectory", "/sdcard"):
    assert bad_ext not in lm_code, \
        "LmEngine must never load or cache models on external storage: " + bad_ext
for core_lm in ("ChineseLexicon.java", "BertWordPieceTokenizer.java", "SentenceCandidateRescorer.java",
                "PageSemanticContext.java", "OcrIpcCodec.java", "MaskedLmScorer.java"):
    core_lm_src = read("src/com/ruisui/fangsong/core/" + core_lm)
    assert "import android." not in core_lm_src and "import ai.onnxruntime." not in core_lm_src, \
        f"core/{core_lm} must remain pure Java 8 without Android or ORT imports"
rescore_body = norm(strip_java_comments(method_body(service_src, r"private boolean handleRescoreLm\(Parcel data, Parcel reply\)")))
assert "inFlight.compareAndSet(false, true)" in rescore_body and "data.createByteArray()" in rescore_body, \
    "handleRescoreLm must guard concurrency before reading Parcel byte payload"
assert rescore_body.index("inFlight.compareAndSet(false, true)") < rescore_body.index("data.createByteArray()"), \
    "handleRescoreLm must acquire inFlight before createByteArray()"
assert "OcrIpcCodec.decodeRescoreRequest(payload)" in rescore_body
assert "TRANSACTION_RESCORE_LM" in service_src
for primary_tok in ("SpenTextRecognizer", "SpenHwrTextRecognizer", "recognizerV10Verified",
                    "SINGLE_LINE", "MULTI_LINE", "setUserDictionary", "PageSemanticContext"):
    assert primary_tok in module, "HWR primary upgrade missing token in FangSongModule: " + primary_tok
assert "frequency >= 1" in read("licenses/LM-NOTICE.txt"), "LM-NOTICE.txt must state frequency >= 1"

build_src = read("build.sh")
assert "third_party/onnxruntime-android-1.19.2" in build_src
assert 'lib/arm64-v8a/libonnxruntime.so' in build_src and 'lib/arm64-v8a/libonnxruntime4j_jni.so' in build_src
assert "classes.jar" in build_src and "sha256sum -c" in build_src
assert "assets/lm" in build_src and "SHA256SUMS" in build_src
# Model/dictionary/ORT bytes must be present and match recorded provenance hashes.
model_path = root / "assets/ocr/ppocrv5_mobile_rec.onnx"
dict_path = root / "assets/ocr/ppocrv5_dict.txt"
lm_model_path = root / "assets/lm/macbert4csc_int8.onnx.gz"
lm_vocab_path = root / "assets/lm/vocab.txt"
lm_lex_path = root / "assets/lm/jieba_cjk_dict.tsv"
assert model_path.is_file() and model_path.stat().st_size == 16534782, "PP-OCRv5 ONNX model missing/wrong size"
assert sha(model_path) == "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092", "model SHA-256 mismatch"
assert dict_path.is_file(), "CTC dictionary missing"
assert sha(dict_path) == "d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b", "dict SHA-256 mismatch"
dict_lines = dict_path.read_text(encoding="utf-8").splitlines()
assert len(dict_lines) == 18383, "dict entry count mismatch: %d" % len(dict_lines)
assert lm_model_path.is_file() and lm_model_path.stat().st_size == 59469805, "MacBERT4CSC gz missing/wrong size"
assert sha(lm_model_path) == "469a9957ee1fbebb5b3be2cc57af9d83e820ea828b3c66b22ba27152b685e9ec", "LM gz SHA-256 mismatch"
assert lm_vocab_path.is_file() and lm_vocab_path.stat().st_size == 109540, "MacBERT4CSC vocab missing/wrong size"
assert sha(lm_vocab_path) == "45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c", "LM vocab SHA-256 mismatch"
vocab_lines = lm_vocab_path.read_text(encoding="utf-8").rstrip("\n").split("\n")
assert len(vocab_lines) == 21128, "LM vocab entry count mismatch: %d" % len(vocab_lines)
assert lm_lex_path.is_file() and lm_lex_path.stat().st_size == 4238008, "Jieba CJK dict missing/wrong size"
assert sha(lm_lex_path) == "e3689bba1e28dcad0cdd17670eb6a81915bd3f889840867e3072aad24969622a", "LM lexicon SHA-256 mismatch"
assert (root / "assets/lm/SHA256SUMS").is_file()
ort_dir = root / "third_party/onnxruntime-android-1.19.2"
assert sha(ort_dir / "classes.jar") == "fe4c6cf4a6a944899f0b9769d6735936899097b6a86e5ee28f1f524f7b98adc3"
assert sha(ort_dir / "jni/arm64-v8a/libonnxruntime.so") == "b414d0bab0f1b1fcaf78423c9a8d9b74e15fb44297605861e8eeada325af7bc5"
assert sha(ort_dir / "jni/arm64-v8a/libonnxruntime4j_jni.so") == "b1cc22660e96a0a2e0617cbb99e7f5dc1dea33853fe9588ee48319984685b89e"
assert (ort_dir / "LICENSE").is_file() and (root / "licenses/Apache-2.0.txt").is_file()
assert (root / "licenses/MIT-jieba.txt").is_file() and (root / "licenses/LM-NOTICE.txt").is_file()
apk_file = root / "build/fangsong-p0.apk"
if apk_file.exists():
    expected_apk_assets = (
        ("assets/ocr/ppocrv5_mobile_rec.onnx", model_path, "APK missing OCR model"),
        ("assets/ocr/ppocrv5_dict.txt", dict_path, "APK missing OCR dict"),
        ("assets/lm/macbert4csc_int8.onnx.gz", lm_model_path, "APK missing LM model"),
        ("assets/lm/vocab.txt", lm_vocab_path, "APK missing LM vocab"),
        ("assets/lm/jieba_cjk_dict.tsv", lm_lex_path, "APK missing LM lexicon"),
        ("lib/arm64-v8a/libonnxruntime.so", ort_dir / "jni/arm64-v8a/libonnxruntime.so", "APK missing ARM64 ORT"),
        ("lib/arm64-v8a/libonnxruntime4j_jni.so", ort_dir / "jni/arm64-v8a/libonnxruntime4j_jni.so", "APK missing ARM64 ORT JNI"),
        ("assets/icons/toolbar_d_light.png", root / "assets/icons/toolbar_d_light.png", "APK missing light icon D"),
        ("assets/icons/toolbar_d_dark.png", root / "assets/icons/toolbar_d_dark.png", "APK missing dark icon D"),
    )
    with zipfile.ZipFile(apk_file) as zf:
        names = set(zf.namelist())
        for apk_entry, src_path, missing_msg in expected_apk_assets:
            assert apk_entry in names, missing_msg
            apk_sha = sha_zip_entry(zf, apk_entry)
            src_sha = sha(src_path)
            assert apk_sha == src_sha, \
                "APK asset SHA-256 mismatch for %s: apk=%s src=%s" % (apk_entry, apk_sha, src_sha)
    if aapt.exists():
        apk_xml = subprocess.check_output([str(aapt), "dump", "xmltree", str(apk_file), "AndroidManifest.xml"], text=True)
        expected_vc = int(manifest.attrib.get(ANDROID + "versionCode", ""))
        expected_vn = manifest.attrib.get(ANDROID + "versionName", "")
        m_vc = re.search(r"A:\s+android:versionCode\([^)]*\)=\(type\s+0x[0-9a-fA-F]+\)(0x[0-9a-fA-F]+|\d+)", apk_xml)
        assert m_vc is not None and int(m_vc.group(1), 0) == expected_vc, \
            "APK manifest versionCode mismatch: expected %d, got %r" % (expected_vc, m_vc.group(1) if m_vc else None)
        assert '":ocr"' in apk_xml and "OcrService" in apk_xml, "APK manifest missing :ocr service"
        m_vn = re.search(r'A:\s+android:versionName\([^)]*\)="([^"]*)"', apk_xml)
        assert m_vn is not None and m_vn.group(1) == expected_vn, \
            "APK manifest versionName mismatch: expected %r, got %r" % (expected_vn, m_vn.group(1) if m_vn else None)
        print("APK OCR contents: model, dict, arm64 ORT, toolbar icons, version and :ocr service verified")
    else:
        print("APK OCR contents: model, dict, arm64 ORT and toolbar icons SHA-256 verified (aapt unavailable; xmltree skipped)")


# 6h. v116 revision 2: per-character evidence, main-thread safety, pending batch (updated for demoted auxiliary OCR + N-best consensus).
assert "MIN_CHAR_MARGIN = 0.60f" in align_n and "MIN_CHAR_CONFIDENCE = 0.90f" in align_n, \
    "demoted standalone per-character evidence thresholds must be 0.90f / 0.60f"
assert "CONSENSUS_MIN_CHAR_CONFIDENCE = 0.45f" in align_n and "CONSENSUS_MIN_CHAR_MARGIN = 0.15f" in align_n, \
    "N-best consensus thresholds must be explicit"
assert "no_nbest_corroboration" in align_n and "MAX_NBEST_CANDIDATES = 8" in align_n, \
    "valid HWR CJK characters must not be overridden without HWR N-best corroboration"
assert "MIN_LINE_CONFIDENCE = 0.35f" in align_n, \
    "line confidence must only be a coarse floor, not the per-character decision"
assert "accepted[j] = true" in align_n, "per-character acceptance must be recorded"
assert "low_char_margin" in align_n, "margin rejection reason must be reported"
assert "TARGET_INK_HEIGHT = 100f" in protocol_src and "LINE_MARGIN = 6" in protocol_src
assert "MAIN_THREAD_WAIT_MS = 200" in protocol_src
client_src2 = read("src/com/ruisui/fangsong/OcrRemoteClient.java")
client_n2 = norm(client_src2)
assert "onMainThread()" in client_n2 and "main-thread-not-ready" in client_n2, \
    "main thread must never wait for a cold bind"
assert "MAIN_THREAD_WAIT_MS" in client_n2, "main-thread wait must be hard-capped"
assert "prefetch(" in client_n2 and "ArrayBlockingQueue<Runnable>(1)" in client_n2
assert "takeCache(" in client_n2 and "storeCache(" in client_n2
assert "pending batch" in module or "PendingBatch" in module_n
assert "pending.markPassivePreserved(" in module_n, "passive reads must not clear the batch"
assert "pageTracker.shouldIgnorePassiveSnapshot(" in module_n, \
    "module must use the tested passive-snapshot guard"
assert "PendingBatch" in tracker_src and "shouldIgnorePassiveSnapshot(PendingBatch" in tracker_n, \
    "PageTracker must integrate PendingBatch in shouldIgnorePassiveSnapshot"
batch_src = read("src/com/ruisui/fangsong/core/PendingBatch.java")
batch_n = norm(batch_src)
assert "resolveAgainst(" in batch_n and "identityUnusable" in batch_n
assert "MAX_PENDING" in batch_n, "pending batch must be bounded"
assert "markPassivePreserved(" in batch_n
assert "adoptPendingStart(" in tracker_src
assert "prefetch" in module_n and "scheduleOcrPrefetchLocked(" in module_n
assert "OcrPrefetchPlanner" in module_n
selftest_src = read("src/com/ruisui/fangsong/OcrSelfTestActivity.java")
assert "OcrRemoteClient" in selftest_src and "OcrLineRenderer.render(" in selftest_src
selftest_acts = [
    e for e in manifest.findall(".//activity")
    if e.attrib.get(ANDROID + "name") == ".OcrSelfTestActivity"
]
assert len(selftest_acts) == 1, \
    "exactly one .OcrSelfTestActivity declaration expected, found %d" % len(selftest_acts)
assert selftest_acts[0].attrib.get(ANDROID + "exported") == "false", \
    "self-test activity must explicitly declare android:exported=false"
# Code (not comments) must not branch on the sample characters.
align_code = "\n".join(l for l in align_src.splitlines()
                       if not l.strip().startswith("*") and not l.strip().startswith("//")
                       and not l.strip().startswith("/*"))
assert "情" not in align_code and "倩" not in align_code, \
    "aligner must not hardcode the sample characters"


# 6i. v117: fix tensor shape/padding mismatch, error detail, no sticky failure cache.
engine_src = read("src/com/ruisui/fangsong/OcrEngine.java")
engine_n = norm(engine_src)
assert "OcrPreprocessor.inputShape(resizedW)" in engine_n, \
    "v117: tensor shape must come from the padded input shape helper"
assert "new long[]{1L, 3L, OcrProtocol.INPUT_HEIGHT, resizedW}" not in engine_n, \
    "v117: must never build a tensor with the unpadded resized width"
assert "LOAD_RETRY_COOLDOWN_MS" in engine_n and "lastFailureAtMs" in engine_n, \
    "v117: failed model load must not be cached forever"
assert "safeCategory(" in engine_n and "rootCause(" in engine_n, \
    "v117: model errors must report a bounded category without user data"
assert "fb.remaining() < expected" in engine_n, "v117: output buffer bounds checked"
assert "interface AssetSource" in engine_src, "v117: probe seam for real on-device test"
assert "static String safeCategory" in engine_src
svc_n = norm(read("src/com/ruisui/fangsong/OcrService.java"))
assert "safeCategory(" in svc_n and "ocr-ipc recognize failed: " in svc_n, \
    "v117: service must log a safe error category and class"
align_src = read("src/com/ruisui/fangsong/core/OcrTextAligner.java")
align_n = norm(align_src)
assert "statusReason(response.status, response.detail)" in align_n, \
    "v117: aligner must carry sanitized failure detail into the reason"
assert "sanitizeDetail(" in align_n and "48" in align_n, "v117: detail sanitized and bounded"
client_src_v117 = read("src/com/ruisui/fangsong/OcrRemoteClient.java")
client_n = norm(client_src_v117)
client_code_n = norm(strip_java_comments(client_src_v117))
assert not re.search(r"!\s*response\.isOk\(\)\s*\)\s*storeCache\s*\(", client_code_n), \
    "v117: prefetch/recognize cache must never store failed responses on !response.isOk()"
store_cache_calls = 0
for m_sc in re.finditer(r"(?<!\.)\bstoreCache\s*\(", client_code_n):
    prefix = client_code_n[max(0, m_sc.start() - 80):m_sc.start()]
    if re.search(r"\bvoid\s+$", prefix):
        continue
    store_cache_calls += 1
    assert re.search(r"if\s*\([^;{}]*\bresponse\.isOk\(\)\s*\)\s*$", prefix) is not None \
        and not re.search(r"!\s*response\.isOk\(\)", prefix), \
        "v117: every storeCache call must be guarded by positive response.isOk(): %r" % prefix
assert store_cache_calls >= 2, \
    "v117: expected storeCache calls in prefetch and recognize, found %d" % store_cache_calls
store_cache_body = norm(strip_java_comments(
    method_body(client_src_v117, r"private void storeCache\(LineImage image, OcrResponse response\)")
))
sc_guard = re.search(r"if\s*\([^)]*!\s*response\.isOk\(\)[^)]*\)\s*return\s*;", store_cache_body)
sc_delegate = re.search(r"\bbuffer\.storeCache\s*\(", store_cache_body)
assert sc_guard is not None and sc_delegate is not None and sc_guard.start() < sc_delegate.start(), \
    "v117: OcrRemoteClient.storeCache must return early when !response.isOk() before delegating to buffer.storeCache"
buffer_src_v117 = read("src/com/ruisui/fangsong/core/OcrClientBuffer.java")
buffer_store_body = norm(strip_java_comments(
    method_body(buffer_src_v117, r"public synchronized void storeCache\(LineImage image, OcrResponse response, long nowNanos\)")
))
buf_sc_guard = re.search(r"if\s*\([^)]*!\s*response\.isOk\(\)[^)]*\)\s*return\s*;", buffer_store_body)
buf_sc_mutate = re.search(r"\bcache\.put\s*\(", buffer_store_body)
assert buf_sc_guard is not None and buf_sc_mutate is not None and buf_sc_guard.start() < buf_sc_mutate.start(), \
    "v117: OcrClientBuffer.storeCache must return early when !response.isOk() before mutating cache"
assert "clearCache()" in client_n and "if (!cachedResponse.isOk())" in client_n, \
    "v117: failures must never be served from cache"
pre_src = read("src/com/ruisui/fangsong/core/OcrPreprocessor.java")
assert "inputShape(" in pre_src and "inputElementCount(" in pre_src
dec_src = read("src/com/ruisui/fangsong/core/OcrCtcDecoder.java")
assert "token.length() != 1" in dec_src, "v117: non-char tokens must not break array shape"
probe_src = read("tools/ocr/OcrDeviceProbe.java")
assert "OcrEngine" in probe_src and "OcrLineRenderer.render(" in probe_src
assert "legacy-shape" in probe_src, "v117: probe can replay the v116 tensor failure"
assert "onnxruntime" in read("tools/ocr/run_device_probe.sh")


# 6j. v118: formula vector strokes, native selection conversion, toolbar entry.
formula_trace_src = read("src/com/ruisui/fangsong/core/FormulaTracer.java")
trace_n = norm(formula_trace_src)
for token in ("MAX_WIDTH", "MAX_HEIGHT", "MAX_STROKES", "MAX_POINTS_PER_STROKE",
              "clampPenSize", "traceMask(", "toStrokeSpecs(", "RDP_EPSILON",
              "GlyphRenderer.FIXED_PEN_NAME", "empty bitmap", "too many strokes"):
    assert token in trace_n or token in formula_trace_src, "v118 tracer missing: " + token
assert "SamsungBridge.createStroke(spec)" in module_n, \
    "v118 traced formula strokes must use SamsungBridge.createStroke"
assert "FormulaTracer.traceMask(" in module_n and "FormulaTracer.toStrokeSpecs(" in module_n
assert "formula: vector strokes=" in module
assert "SpenObjectImage" not in module and "createFormulaImage" not in module
assert "SamsungBridge.isStroke(stroke)" in module_n, \
    "v118 module must verify generated formula object is a stroke"
selmode_src = read("src/com/ruisui/fangsong/core/SelectionMode.java")
for key in ("OFF", "RECT", "LASSO", "SELECT_TYPE_RECTANGLE", "SELECT_TYPE_LASSO"):
    assert key in selmode_src, "v118 selection mode missing: " + key
assert "OP_SELECTION_MODE = \"selectionmode\"" in protocol
assert "EXTRA_SELECTION_MODE = \"selectionMode\"" in protocol
assert "ControlProtocol.OP_SELECTION_MODE" in module_n
assert "ControlProtocol.EXTRA_SELECTION_MODE" in module_n
assert 'saveStringLocked("selectionMode", selectionMode)' in module_n
assert 'prefs.getString("selectionMode"' in module_n
assert "SelectionMode.isAreaMode(selectionMode)" in module_n, \
    "v118 area mode must pause automatic conversion"
assert "SelectionMode.matchesSelectionType(" in module_n
assert "SelectionPolicy.check(obs)" in module_n
assert "SelectionBatch.convert(" in module_n
assert "SelectionBinding.resolve(" in module_n, \
    "v118 revised: callback wrappers must resolve to live page objects"
binding_src = read("src/com/ruisui/fangsong/core/SelectionBinding.java")
assert "sameAs(" in binding_src and "allLive" in binding_src
# v118 revised: observe host's real selection callback (no native listener
# registration / no listener hijack), track native selection tool type, and
# integrate the entry into HwToolbarOrderManager's real chain with a generated
# ConstraintLayout child id so ConstraintSet.clone cannot crash.
assert "SpenObjectSelectListenerImpl" in module and "onObjectSelected" in module
assert "WritingToolManager" in module and "SpenSettingSelectionInfo" in module
assert "selectionTypeFromSpenSetting" in module_n
assert "HwToolbarOrderManager" in module and "buildItemViewByOrder" in module
assert "attachToolbarEntryToOrder" in module
assert "mChainViewIds" in module and "mItemContainer" in module
assert "mHwToolbarPresenter" in module and "getSelectionInfoData" in module
assert "ConstraintLayout$LayoutParams" in module
assert "createConstraintLayoutParams" in module
assert "View.generateViewId()" in module
assert "ToolbarChain.insertAfter(" in module_n, \
    "v121: entry must sit after the native selection item"
assert "comp_btn_selection_type" in module, \
    "v118 revised: entry must reuse the native toolbar item layout/size"
assert "hw_toolbar_selection" in module, \
    "v118 revised: entry anchor must be the native selection button"
assert "everyChildHasId(" in module, \
    "v118 revised: entry must never create an id-less ConstraintLayout child"
assert "toolbar: entry added container=" in module
assert "setContentDescription(" in module, \
    "v118 revised: entry state must be exposed via content description"
assert "toolbarEntryModel.onMainClick(" in module_n
assert "toolbarEntryModel.onDetailClick(" in module_n
assert "PopupWindow" in module and "showAtLocation(" in module_n
assert "showAsDropDown(" not in module_n, \
    "v118 r20: panel must be measured and clamped instead of blind showAsDropDown"
assert "PanelLayout.position(" in module_n, \
    "v118 r20: panel position must be clamped within visible bounds"
assert "setOutsideTouchable(true)" in module_n and "setFocusable(true)" in module_n, \
    "v118 r20: popup must dismiss on outside tap and back key"
assert "setBackgroundDrawable(" in module_n and "setOnDismissListener(" in module_n, \
    "v118 r20: popup needs a background and dismiss listener"
assert "ConversionSettings" in module and "ToolbarEntryModel" in module
conversion_src = read("src/com/ruisui/fangsong/core/ConversionSettings.java")
layout_spec_src = read("src/com/ruisui/fangsong/core/ToolbarLayoutSpec.java")
panel_layout_src = read("src/com/ruisui/fangsong/core/PanelLayout.java")
assert "\u8be6\u60c5 \u25be" in conversion_src or "详情 \u25be" in conversion_src or "详情 ▾" in conversion_src, \
    "v118 r20: detail label must be explicit 详情 ▾"
assert 'return "\\u25be";' not in conversion_src, \
    "v118 r20: detail label must not be a bare arrow"
assert "PANEL_TITLE" in conversion_src and "仿宋转换设置" in conversion_src, \
    "v118 r20: panel must have the explicit settings title"
assert "mainDescription(" in conversion_src and "detailDescription(" in conversion_src, \
    "v118 r20: main and detail accessibility descriptions must be separate"
assert "panelRowTexts(" in conversion_src and "panelRowText(" in conversion_src, \
    "v118 r20: panel rows must expose explicit on/off and bullet state"
assert "ToolbarLayoutSpec." in module_n, "v118 r20: module must use layout spec constants"
for token in ("TOOLBAR_WIDTH_DP = 34f", "ENTRY_HEIGHT_DP = 32f", "MAIN_HEIGHT_DP = 32f",
              "DETAIL_HEIGHT_DP = 0f", "TOTAL_MIN_HEIGHT_DP = 32f",
              "TOTAL_MAX_HEIGHT_DP = 34f", "DETAIL_MIN_TEXT_SP = 11f",
              "PANEL_ROW_MIN_DP = 48f", "dpToPx(", "resolveEntrySizePx("):
    assert token in layout_spec_src, "toolbar dp spec: ToolbarLayoutSpec missing " + token
assert "public static int[] position(" in panel_layout_src
assert "fullyVisible(" in panel_layout_src
assert "ToolbarLayoutSpec.resolveEntrySizePx(" in module, \
    "toolbar dp spec: attachToolbarEntryToOrder must resolve native/sibling/dp size"
assert re.search(
    r"composite\.addView\(mainArea,\s*new LinearLayout\.LayoutParams\(\s*"
    r"ViewGroup\.LayoutParams\.MATCH_PARENT,\s*ViewGroup\.LayoutParams\.MATCH_PARENT\)\)",
    module_n,
) is not None, \
    "toolbar dp spec: mainArea must use MATCH_PARENT height"
assert "setMinHeight(120)" not in activity, \
    "toolbar dp spec: ControlActivity must not hardcode raw 120px minHeight"
assert "ToolbarLayoutSpec.dpToPx(" in activity, \
    "toolbar dp spec: ControlActivity must scale layout dimensions with ToolbarLayoutSpec.dpToPx"
assert "scheduleToolbarReattachLocked" not in module, \
    "v132: master click must never schedule delayed remove+readd on ConstraintLayout"
assert "ToolbarChain.contains(" in module_n, \
    "v132: attachToolbarEntryToOrder must reuse existing chained entry idempotently"
for click_name, click_sig in (
    ("onToolbarMasterClick()", r"private static void onToolbarMasterClick\(\)"),
    ("onToolbarMasterClick(View)", r"private static void onToolbarMasterClick\(View clickedView\)"),
    ("onToolbarDetailClick()", r"private static void onToolbarDetailClick\(\)"),
    ("onToolbarDetailClick(View)", r"private static void onToolbarDetailClick\(View clickedView\)"),
):
    click_body_code = strip_java_comments_and_strings(method_body(module, click_sig))
    for forbidden_call in ("removeView", "removeViewAt", "addView", "postDelayed", "attachToolbarEntryToOrder"):
        assert not re.search(r"\b" + forbidden_call + r"\b", click_body_code), \
            "v132: %s must not call %s" % (click_name, forbidden_call)
toolbar_chain_src = read("src/com/ruisui/fangsong/core/ToolbarChain.java")
assert "MIN_CHAIN_LENGTH = 2" in toolbar_chain_src, \
    "toolbar chain: must enforce minimum chain length of 2"
assert toolbar_chain_src.count("id <= 0") >= 3, \
    "toolbar chain: appendUnique, insertAfter, and contains must reject id <= 0"
assert "isValidChain(" in toolbar_chain_src and "isValidForContainer(" in toolbar_chain_src, \
    "toolbar chain: must expose chain and container membership validators"
attach_start = module.index("private static void attachToolbarEntryToOrder(Object manager)")
attach_end = module.index("private static int[] removeOldToolbarIds(", attach_start)
attach_body = module[attach_start:attach_end]
attach_body_code = strip_java_comments_and_strings(attach_body)
remove_at_idx = attach_body.index("container.removeViewAt(")
remove_at_code_idx = attach_body_code.index("container.removeViewAt(")
assert "ToolbarChain.contains(" in attach_body_code \
    and attach_body_code.index("ToolbarChain.contains(") < remove_at_code_idx, \
    "v132: ToolbarChain.contains( idempotent reuse branch must precede container.removeViewAt("
for pre_check in ("everyChildHasId(container)", "nativeToolbarItemLayout()", ".inflate(",
                  "ToolbarChain.isValidForContainer(extended,"):
    check_idx = attach_body.index(pre_check)
    assert check_idx < remove_at_idx, \
        "toolbar transactional: " + pre_check + " must run before container.removeViewAt"
assert "ToolbarChain.isValidForContainer(rechained," in attach_body and \
       "toolbar: entry rechained" in attach_body, \
    "toolbar rechain: single existing entry must support validated in-place re-chaining"
assert "container.removeView(entry);" in attach_body and \
       'logT("toolbar chain writeback"' in attach_body, \
    "toolbar rollback: mChainViewIds writeback failure must roll back added entry and log"
assert 'logT("toolbar updateGapMargin"' in attach_body and \
       'logT("toolbar rechain updateGapMargin"' in attach_body, \
    "toolbar logging: updateGapMargin failures must be logged, not silently swallowed"
assert "replacedStale" not in attach_body, \
    "toolbar chain refresh: attachToolbarEntryToOrder must not gate updateGapMargin on replacedStale"
writeback_idx = attach_body.index('XposedHelpers.setObjectField(manager, "mChainViewIds", extended);')
post_writeback = attach_body[writeback_idx:]
assert re.search(
    r"if\s*\(\s*container\.isAttachedToWindow\(\)\s*\)\s*\{[^{}]*?"
    r"try\s*\{\s*invokePublicNoArg\(manager,\s*\"updateGapMargin\"\);\s*\}",
    post_writeback,
    re.S,
) is not None, \
    "toolbar chain refresh: attached ConstraintLayout new-entry path must call updateGapMargin after mChainViewIds writeback"
remove_ids_start = module.index("private static int[] removeOldToolbarIds(")
remove_ids_end = module.index("private static int toolbarIndex(", remove_ids_start)
remove_ids_body = module[remove_ids_start:remove_ids_end]
assert "synchronized (lock)" in remove_ids_body, \
    "toolbar sync: removeOldToolbarIds must synchronize on lock before reading shared collections"
assert remove_ids_body.index("synchronized (lock)") < remove_ids_body.index("ownedToolbarViewIds") and \
       remove_ids_body.index("synchronized (lock)") < remove_ids_body.index("toolbarButtons"), \
    "toolbar sync: ownedToolbarViewIds and toolbarButtons reads must be inside synchronized (lock)"
assert "pruneToolbarButtonsLocked()" in module, \
    "toolbar cleanup: module must prune dead/detached weak references in toolbarButtons"
assert "ownedToolbarViewIds.retainAll(" not in module, \
    "toolbar registry: must not unconditionally prune historical ownedToolbarViewIds via retainAll"
prune_body = norm(method_body(module, r"private static void pruneToolbarButtonsLocked\(\)"))
assert "ownedToolbarViewIds" not in prune_body and "retainAll(" not in prune_body, \
    "toolbar registry: pruneToolbarButtonsLocked must only prune toolbarButtons weak refs, not ownedToolbarViewIds"
id_registry_src = read("src/com/ruisui/fangsong/core/ToolbarIdRegistry.java")
id_registry_n = norm(id_registry_src)
assert "import android." not in id_registry_src, \
    "toolbar registry: ToolbarIdRegistry must stay pure Java with zero Android dependencies"
for token in ("DEFAULT_LIMIT = 32", "synchronized void record(", "synchronized LinkedHashSet<Integer> snapshot(",
              "filterChain("):
    assert token in id_registry_n, "toolbar registry: ToolbarIdRegistry missing " + token
assert "import com.ruisui.fangsong.core.ToolbarIdRegistry;" in module, \
    "toolbar registry: FangSongModule must import ToolbarIdRegistry"
assert "new ToolbarIdRegistry(OWNED_TOOLBAR_ID_LIMIT)" in module_n, \
    "toolbar registry: ownedToolbarViewIds must use bounded ToolbarIdRegistry"
record_id_body = norm(method_body(module, r"private static void recordOwnedToolbarViewIdLocked\(int id\)"))
assert "ownedToolbarViewIds.record(" in record_id_body, \
    "toolbar registry: recordOwnedToolbarViewIdLocked must delegate bounded eviction to ToolbarIdRegistry.record"
assert "ownedToolbarViewIds.snapshot()" in remove_ids_body and \
       "ToolbarIdRegistry.filterChain(" in remove_ids_body, \
    "toolbar registry: removeOldToolbarIds must snapshot under lock and filter via ToolbarIdRegistry.filterChain"
assert "recordOwnedToolbarViewIdLocked(staleId)" in attach_body and \
       attach_body.index("recordOwnedToolbarViewIdLocked(staleId)") < remove_at_idx, \
    "toolbar rollback: stale entry ID must be recorded in ToolbarIdRegistry before container.removeViewAt"
PNG_MAGIC = b"\x89PNG\r\n\x1a\n"
TOOLBAR_ICON_HASHES = (
    ("assets/icons/toolbar_d_light.png", "82723cc8365f6ee96dd5ceae4e415934beb6de962e84a41c9fc889af4ce19c40", "v132: light icon D"),
    ("assets/icons/toolbar_d_dark.png", "06c3c4dc47ae76d643b072c46455dccebd66c0fad2933e5ceebd358f53091f1a", "v132: dark icon D"),
)
for icon_rel, expected_icon_sha, icon_label in TOOLBAR_ICON_HASHES:
    icon_path = root / icon_rel
    assert icon_path.is_file(), icon_label + " asset missing"
    icon_bytes = icon_path.read_bytes()
    assert icon_bytes[:8] == PNG_MAGIC, icon_label + " PNG magic header invalid"
    actual_icon_sha = sha(icon_path)
    assert actual_icon_sha == expected_icon_sha, \
        "%s SHA-256 mismatch: actual=%s expected=%s" % (icon_label, actual_icon_sha, expected_icon_sha)
if apk.exists():
    with zipfile.ZipFile(apk) as zf:
        apk_names = set(zf.namelist())
        for icon_rel, expected_icon_sha, icon_label in TOOLBAR_ICON_HASHES:
            assert icon_rel in apk_names, "APK missing " + icon_label
            assert sha_zip_entry(zf, icon_rel) == expected_icon_sha, \
                "APK %s SHA-256 mismatch" % icon_label
assert "Typeface.DEFAULT_BOLD" in module_n, "v118 r20: labels must be bold"
assert "setMinimumHeight(" in module_n and "PANEL_ROW_MIN_DP" in module_n, \
    "v118 r20: panel rows need >=48dp touch height"
assert "详情" in conversion_src and "DETAIL_TEXT_SP" in module_n, \
    "v118 r20: detail button must have explicit text and 11sp+ size"
assert "toolbar: entry size=" in module and " main=" in module and " detail=" in module, \
    "v118 r20: log must report actual entry/main/detail sizes"
assert "onToolbarMasterClick()" in module and "onToolbarDetailClick()" in module
assert "TOOLBAR_MAIN_TAG" in module and "TOOLBAR_DETAIL_TAG" in module, \
    "v118 r20: main and detail must be separate views"
assert "settings: panel shown title=" in module, \
    "v118 r20: panel log must report title/rows/size/position"
assert "SelectionMode.toggle(" not in module_n, \
    "v118: master switch must not toggle selection mode"
assert "SelectionMode.ON" in selmode_src or '"on"' in selmode_src
assert "SelectionPages.normalize(" in module_n, \
    "v118 revised: callback page list must be normalized before policy"
assert "PAGE_OBJECTS_OF" in module and "PAGE_OBJECT_KEY_OF" in module, \
    "v118 revised: page merge must verify live page/object correspondence"
pages_src = read("src/com/ruisui/fangsong/core/SelectionPages.java")
pages_n = norm(pages_src)
assert "verifiedByContent" in pages_src and "cross-page" in pages_src
assert "pagesHoldingAll(" in pages_src and "liveKeyIndex(" in pages_src
assert "MAX_CONTENT_PAGES" in pages_src and "MAX_LIVE_OBJECTS" in pages_src
assert "IdentityHashMap<Object, HashSet<String>>" in pages_n
assert "SelectionPages.normalize( pages, objects.size(), PAGE_KEY_OF)" in module_n, \
    "v118 revised: callback log summary must be identity-only (no page reads)"
assert module_n.count("PAGE_OBJECTS_OF, PAGE_OBJECT_KEY_OF") == 1, \
    "v118 revised: verified page/object readback must run once at commit"
assert "liveSameSpreadPage" in module_n and 'getMethod("isValid")' in module_n, \
    "v118 revised: two-page spread selection on second live page must be accepted"
assert "autoEnabledBeforeArea" in module_n, \
    "v118 revised: turning the selection switch off must restore the auto preference"
assert "clearDescendantIds(" in module, \
    "v118 revised: native item layout children must not add id-less ConstraintLayout children"
assert "registerObjectSelectedEventListener" not in module_n, \
    "v118 revised: must not call native listener registration"
assert "SpenWNote$ObjectSelectedEventListener" not in module, \
    "v118 revised: native selection listener interface must not be used"
assert "registerNoteSelectedListener" not in module_n
assert "onInflated" not in module, \
    "v118 revised: must not add unconstrained child from onInflated"
assert "applyConversionSettingsLocked(" in module_n
assert "showDetailPanelLocked(" in module_n
assert "SelectionMode.isAreaMode(selectionMode)" in module_n
assert "register5.invoke(appCtx, receiver, filter, ControlProtocol.PERMISSION, mainHandler, exportedFlag)" in module_n
assert "ControlActivity" not in module, \
    "v118 toolbar entry must not be a ControlActivity shortcut"
assert "ControlProtocol.OP_SELECTION_MODE" in activity_n
assert "SelectionMode.RECT" in activity and "SelectionMode.LASSO" in activity
batch_src = read("src/com/ruisui/fangsong/core/SelectionBatch.java")
batch_n = norm(batch_src)
assert "Replacement.replace(originals, additions, page, observer)" in batch_n
assert "plannedOriginals.size() + plannedKept.size() != selectedSet.size()" in batch_n
assert "planGroup(" in batch_src, "v118 selection: whole-group math plan hook missing"
# v118 explicit-selection math protection + OCR prewarm.
conv_src = read("src/com/ruisui/fangsong/core/Converter.java")
conv_n = norm(conv_src)
sel_planner_src = read("src/com/ruisui/fangsong/core/SelectionPlanner.java")
sel_planner_n = norm(sel_planner_src)
sel_ctx_src = read("src/com/ruisui/fangsong/core/SelectionRecognitionContext.java")
sel_ctx_n = norm(sel_ctx_src)
sel_core_src = conv_src + "\n" + sel_planner_src + "\n" + formula_helper_src
sel_core_n = norm(sel_core_src)
assert "convertSelectionWholeGroupFormula(" not in conv_n, \
    "dead zero-caller convertSelectionWholeGroupFormula must be removed"
assert "containsIdentity(" not in sel_core_n, \
    "O(N*M) linear containsIdentity scan must be replaced with IdentityHashMap"
assert "IdentityHashMap<T, Boolean>" in sel_planner_n, \
    "SelectionPlanner must use IdentityHashMap for O(1) complement and coverage checks"
assert "matchesStrokes(" in sel_ctx_n and "withRefined(" in sel_ctx_n, \
    "SelectionRecognitionContext must provide stroke matching and immutable refinement"
assert "selectionGroupRecognitionContext = null;" in module_n, \
    "FangSongModule must clear selectionGroupRecognitionContext in finally"
assert "convertSelectionLine(" in conv_n and "convertSelectionLine(" in sel_planner_n
assert "convertSelectionGroup(" in conv_src and "convertSelectionGroup(" in sel_planner_src
assert "convertSelectionLine( line, allowFormula, ignoreMathMask, selectionGroupRecognitionContext)" in module_n
assert "FormulaPlacement.fitWithin(" in sel_core_n or "FormulaPlacement.fitWithin(" in module_n
assert "fitWithin(" in read("src/com/ruisui/fangsong/core/FormulaPlacement.java")
assert "autoEnabledBeforeArea = autoEnabled;" in module_n
assert "selection: line plan mode=" in module and "covered=" in module
assert 'text=\\"' not in module, "v118 diagnostics must not log user text"

assert "SelectionMath.hasMathContext(" in sel_planner_n, \
    "v118: math context must gate per-line formulas"
assert "selectionGroupHasMath" in module_n
assert "selection: group math-context" in module
assert "reason=weak-math-context" not in module
assert "public static boolean hasMathContext(" in read("src/com/ruisui/fangsong/core/SelectionMath.java")

assert "SelectionMath.wholeGroupEligible(" in sel_planner_n
assert "MAX_WHOLE_STROKES" in read("src/com/ruisui/fangsong/core/SelectionMath.java")
assert "textRuns(" in sel_planner_n and "withUnmappedProtected(" in sel_planner_n
assert "group-partial-coverage" in batch_src
guard_src = read("src/com/ruisui/fangsong/core/TextRunGuard.java")
assert "acceptable(" in guard_src and "MAX_OVERLAP_RATIO" in guard_src
assert "TextRunGuard.acceptable(" in sel_planner_n
assert "SelectionMath.textDominantReading(" in sel_planner_n and "SelectionMath.textDominantReading(" in module_n
assert "SelectionMath.singleRowTextLine(" in sel_planner_n and "SelectionMath.singleRowTextLine(" in module_n
assert "SelectionMath.annotationMask(" in sel_planner_n, \
    "v118: annotation strokes must be excluded from recognition input"
assert "annotation line; keep whole line" in sel_planner_src, \
    "v118: annotated single row must be kept whole (device-verified wrong writes)"
assert "convertTextLineWithoutAnnotations(" not in sel_core_n
assert "onCleanLine" in module and "onCleanLine" in sel_core_src
assert "selection: line annotation-excluded annotations=" in module
assert "public static boolean[] annotationMask(" in read("src/com/ruisui/fangsong/core/SelectionMath.java")
assert "mathMask(strokes)" in read("src/com/ruisui/fangsong/core/SelectionMath.java"), \
    "v118: CJK evidence split must use bound math anchors"
assert "sizeOk" in read("src/com/ruisui/fangsong/core/TextRunGuard.java"), \
    "v118: TextRunGuard must reject outliers before overlap checks"
assert "SelectionMath.cjkEvidenceSplit(" in sel_planner_n, \
    "v118: fake CJK inside the math cluster must not veto whole-group HME"
assert "onCjkSplit" in module and "onCjkSplit" in sel_core_src
assert "selectionGroupIsText" in module_n
assert "ignoreMathMask" in sel_core_n and "ignoreMathMask" in module_n
assert "selection: group reading decision objects=" in module, \
    "v118: decision log must report the selected object count"
assert "onSelectionDecision" in sel_core_src and "onSelectionDecision" in module
assert "cjkMapped=" in module and "singleRowText=" in module
assert "public static boolean singleRowTextLine(" in read("src/com/ruisui/fangsong/core/SelectionMath.java")
assert "SelectionMath.separatedOutside(" not in sel_core_n, \
    "v118: geometric cluster splitting must not rewrite a trusted expression"
assert "textEvidence" in sel_planner_n and "cjkMapped" in sel_planner_n
assert "mixed math and text; keep whole group" in sel_planner_src
assert "public static boolean textDominantReading(" in read("src/com/ruisui/fangsong/core/SelectionMath.java")
assert "selection: group text decision" in module
assert "formula+kept" not in sel_core_src, "v118: no geometric subset write-back"


assert "SelectionMath.isCredibleMath(" in formula_helper_n
assert "convertTextRunsOnly(" in sel_planner_n
assert "mathDominant" in sel_planner_n
math_src = read("src/com/ruisui/fangsong/core/SelectionMath.java")
assert "hasLatexCommand(" in math_src and "protectedMask(" in math_src
assert "strongMask(" in math_src and "hasTwoDimensionalStructure(" in math_src
assert "planSelectionGroupFormulaLocked(" in module_n
assert "selection: group plan mode=" in module
assert "selection: action kept math structure" in module
assert "warmOcrForAreaLocked(" in module_n and "prefetchSelectionOcrLocked(" in module_n
assert "convertSelectionLine( line, allowFormula, ignoreMathMask, selectionGroupRecognitionContext)" in module_n
# r20 follow-up: applyConversionSettingsLocked must persist desired auto/formula
# preferences, not the master-off runtime gate, and loadSettingsLocked stays intact.
apply_body = norm(method_body(module, r"private static void applyConversionSettingsLocked\(String reason\)"))
load_body = norm(method_body(module, r"private static void loadSettingsLocked\(\)"))
assert "autoEnabled = conversionSettings.runtimeAutoEnabled();" in apply_body, \
    "r20 prefs: runtime auto must be gated by master switch"
assert "formulaEnabled = conversionSettings.runtimeFormulaEnabled();" in apply_body, \
    "r20 prefs: runtime formula must be gated by master switch"
assert "saveAutoLocked(conversionSettings.auto);" in apply_body, \
    "r20 prefs: auto persistence must store desired preference"
assert "saveBoolLocked(ConversionSettings.KEY_FORMULA, conversionSettings.formula);" in apply_body, \
    "r20 prefs: formula persistence must store desired preference"
assert "saveAutoLocked(autoEnabled);" not in apply_body, \
    "r20 prefs: must not overwrite auto preference with gated runtime value"
assert "saveBoolLocked(ConversionSettings.KEY_FORMULA, formulaEnabled);" not in apply_body, \
    "r20 prefs: must not overwrite formula preference with gated runtime value"
assert "if (!conversionSettings.enabled)" in load_body and \
       "autoEnabled = false;" in load_body and "formulaEnabled = false;" in load_body, \
    "r20 prefs: loadSettingsLocked master-off gating must stay intact"
assert "conversionSettings.auto = prefs.getBoolean(ConversionSettings.KEY_AUTO, autoEnabled);" in load_body and \
       "conversionSettings.formula = prefs.getBoolean(ConversionSettings.KEY_FORMULA, formulaEnabled);" in load_body, \
    "r20 prefs: loadSettingsLocked must still restore desired preferences"
settings_src = read("src/com/ruisui/fangsong/core/ConversionSettings.java")
assert "public boolean runtimeAutoEnabled()" in settings_src and \
       "public boolean runtimeFormulaEnabled()" in settings_src, \
    "r20 prefs: runtime gate helpers missing"

policy_src = read("src/com/ruisui/fangsong/core/SelectionPolicy.java")
for reason in ("mode-not-area", "selection-type-mismatch", "cross-page-or-no-page",
               "empty-selection", "contains-non-stroke", "page-not-active",
               "object-not-on-live-page", "duplicate-objects"):
    assert reason in policy_src, "v118 selection policy reason missing: " + reason
for bad in ("sdoc.db", "screenrecord", "sendevent", "input tap", "input swipe"):
    assert bad not in module and bad not in activity, "v118 forbidden device token: " + bad

# r21: selection conversion root-cause fixes and bounded diagnostics.
line_body = norm(method_body(sel_planner_src, r"public Converter\.SelectionOutcome<T> convertSelectionLine\(List<T> line, boolean allowFormula,"))
assert "boolean formulaAttempted = false;" in line_body, \
    "r21: formula fallthrough must avoid a duplicate HME attempt"
assert "convertWholeSelectionFormula( valid, allPoints, stacked, simpleFormula, t0, reason)" in line_body, \
    "r21: simpleFormula evidence must be passed separately from stacked geometry"
assert "if (probe.strong && probe.boundCount >= 2)" in line_body, \
    "r21: only proven strong 2D math may keep the whole line after untrusted HME"
assert "!SelectionMath.hasLatexCommand(latex) && !stacked && !allowSimpleFormula" in formula_helper_n, \
    "r21: credible simple HME result without backslash/stack must be accepted"
assert "onFormulaDecision" in sel_core_src and "onFormulaDecision" in module, \
    "r21: formula decision sink missing"
assert "selection: formula decision scope=" in module, \
    "r21: bounded formula null reason log missing"
assert "allowSimpleFormula" in sel_core_src and "reasonOut" in sel_planner_src
assert "FALLBACK_MIN_LINE_CONFIDENCE = 0.90f" in align_src and \
       "FALLBACK_MIN_CHAR_CONFIDENCE = 0.90f" in align_src and \
       "FALLBACK_MIN_CHAR_MARGIN = 0.60f" in align_src, \
    "r21: spatial OCR fallback confidence gates missing"
assert "spatialFallback(" in align_n and "fallbackOrReject(" in align_n
for cat in ("not_single_row", "non_cjk", "low_char_confidence", "low_char_margin",
            "mapping_ambiguous", "mapping_uncovered", "mapping_noncontiguous",
            "mapping_order", "mapping_coverage", "glyph_geometry", "geometry_mismatch"):
    assert cat in align_src, "r21: OCR fallback category missing: " + cat
assert "spatial_fallback" in align_src
assert "onOcrSpatialFallback" in read("src/com/ruisui/fangsong/core/OcrTextRefiner.java") and \
       "onOcrSpatialFallback" in module, "r21: OCR fallback diagnostic listener missing"
assert "ocr: spatial fallback accepted=" in module and "category=" in module, \
    "r21: OCR fallback accept/reject count log missing"
assert "nonStrokeClassSummary(" in module and "nonStrokeClasses=" in module, \
    "r21: non-stroke object class-only diagnostic missing"
assert 'contains-non-stroke".equals(rejected)' in module_n, \
    "r21: non-stroke class diagnostic must be attached to contains-non-stroke rejection"
assert "SpenObjectContainer" not in module_n, \
    "r21: no container unwrapping in module (class name only)"
# Formula conversion: standard LaTeX rendering traced into editable strokes.
formula_hand_src = read("src/com/ruisui/fangsong/core/HandwrittenFormulaRenderer.java")
glyphs_math_src = read("src/com/ruisui/fangsong/core/HandwrittenMathGlyphs.java")
assert "FormulaTracer" in module_n, "formula tracer must be wired into the module"
assert "HandwrittenMathGlyphs" in glyphs_math_src and "BASELINE = 760f" in glyphs_math_src
assert "HandwrittenMathGlyphs" in formula_hand_src
assert "HandStrokeBuilder.build(" in formula_hand_src, "r22: hand strokes go through HandStrokeBuilder"
assert "buildFraction(" in formula_hand_src and "buildSqrt(" in formula_hand_src
assert "buildFence(" in formula_hand_src and "parseScripts(" in formula_hand_src
assert "SCRIPT_SCALE = 0.62f" in formula_hand_src
assert "FormulaPlacement.fitWithin(" in formula_hand_src and "FormulaPlacement.fit(" in formula_hand_src
assert "unsupported-environment" in formula_hand_src and "unsupported-command" in formula_hand_src
assert "malformed" in formula_hand_src
build_formula_body = norm(method_body(module, r"private static List<Object> buildFormulaObjectsLocked\(String latex, Geom.Box box, int color\)"))
assert "renderFormulaBitmapLocked(" in build_formula_body
assert "FormulaTracer.toStrokeSpecs(" in build_formula_body
assert "formula: vector strokes=" in module and "path=latex-trace" in module, \
    "LaTeX trace path log missing"
assert "SpenObjectImage" not in module and "createFormulaImage" not in module
assert "SamsungBridge.createStroke(spec)" in module_n
assert "SamsungBridge.isStroke(stroke)" in module_n
# r23: compact ink-based glyph metrics, operator spacing, offline preview.
assert "GLYPH_LEFT_BEARING = 0.04f" in formula_hand_src, "r23: left bearing constant missing"
assert "GLYPH_RIGHT_BEARING = 0.06f" in formula_hand_src, "r23: right bearing constant missing"
assert "MIN_GLYPH_ADVANCE = 0.16f" in formula_hand_src, "r23: narrow glyph minimum advance missing"
assert "OPERATOR_SPACING = 0.08f" in formula_hand_src, "r23: operator spacing constant missing"
assert "float inkWidth = maxX - minX;" in formula_hand_src, "r23: glyph metrics must measure ink minX/maxX"
assert "padHorizontal(" in formula_hand_src and "isOperatorToken(" in formula_hand_src, \
    "r23: operator spacing helpers missing"
preview_src = read("tools/preview/R23Preview.java")
assert "HandwrittenFormulaRenderer.render(" in preview_src, "r23: preview must use production renderer"
assert "StrokeSpec" in preview_src and "spec.xs" in preview_src and "new Path2D.Float()" in preview_src, \
    "r23: preview must draw actual StrokeSpec paths (no mock)"
assert "ImageIO.write(" in preview_src, "r23: preview must write PNG"
preview_script = read("tools/preview/render_r23_preview.sh")
assert "evidence/v118/r23-preview.png" in preview_script and "R23Preview" in preview_script, \
    "r23: preview script output path missing"
preview_png = root / "evidence/v118/r23-preview.png"
assert preview_png.is_file() and preview_png.read_bytes()[:8] == b"\x89PNG\r\n\x1a\n", \
    "r23: preview PNG missing or invalid"
# r24: Kalam-extracted font glyph data + variable-pressure preview.
kalam_src = read("src/com/ruisui/fangsong/core/KalamFormulaData.java")
assert 'FONT_SHA256 = "57cecb63d4608019371954274ae1d8c397764debd5b19d4a33c1efa4dc923c0b"' in kalam_src, \
    "r24: Kalam font SHA-256 provenance missing"
assert "EXTRACTED_GLYPH_COUNT = 107" in kalam_src, "r24: extracted glyph count missing"
for ch in "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ":
    assert 'HandwrittenMathGlyphs.add("' + ch + '"' in kalam_src, \
        "r24: Kalam data missing glyph " + ch
for ch in "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ":
    assert 'add("' + ch + '"' not in glyphs_math_src, \
        "r24: ordinary digit/Latin glyph must come from Kalam, not manual override " + ch
assert "\u03a0" not in kalam_src and "Π" not in kalam_src, \
    "r24: uppercase Pi .notdef box must not be extracted from Kalam"
assert 'add("\\\\Pi"' in glyphs_math_src, "r24: uppercase Pi manual supplement missing"
for sym in ["+", "-", "=", "/", "*", "(", ")", "[", "]", "|", "<", ">"]:
    assert 'HandwrittenMathGlyphs.add("' + sym + '"' in kalam_src, \
        "r24: operator/punctuation must come from Kalam " + sym
extractor_src = read("tools/extract_kalam_formula.py")
assert "medial_axis" in extractor_src and "rng=np.random.default_rng(0)" in extractor_src, \
    "r24: deterministic medial_axis extraction missing"
assert "font_glyph_info(" in extractor_src and ".notdef" in extractor_src, \
    "r24: extractor must reject .notdef/empty font glyphs"
assert "cp=U+{:04X}" in extractor_src and "font_glyph=" in extractor_src, \
    "r24: extraction log must record codepoint and real glyph name"
assert not any(p.name.lower().startswith("kalam") for p in (root / "assets").rglob("*")), \
    "r24: Kalam TTF must not be packaged in assets"
assert (root / "licenses/Kalam-OFL.txt").is_file(), "r24: Kalam OFL license missing"
assert "Kalam" in read("THIRD_PARTY.md"), "r24: third-party attribution missing"
r24_preview_src = read("tools/preview/R24Preview.java")
assert "HandwrittenFormulaRenderer.render(" in r24_preview_src and "StrokeSpec" in r24_preview_src, \
    "r24: preview must use production StrokeSpec output"
assert "spec.pressures" in r24_preview_src and "new Path2D.Float()" in r24_preview_src \
    and "Ellipse2D.Float" in r24_preview_src, "r24: preview must draw variable pressure widths"
assert "new BasicStroke" not in r24_preview_src and "import java.awt.BasicStroke" not in r24_preview_src, \
    "r24: preview must not use constant BasicStroke"
r24_script = read("tools/preview/render_r24_preview.sh")
assert "evidence/v118/r24-preview.png" in r24_script and "R24Preview" in r24_script, \
    "r24: preview script output path missing"
r24_png = root / "evidence/v118/r24-preview.png"
assert r24_png.is_file() and r24_png.read_bytes()[:8] == b"\x89PNG\r\n\x1a\n", \
    "r24: preview PNG missing or invalid"
r24_log_path = root / "evidence/v118/r24-preview.log"
assert r24_log_path.is_file(), \
    "r24: preview metrics log missing (run bash tools/preview/render_r24_preview.sh)"
r24_log = read("evidence/v118/r24-preview.log")
assert "pressure=" in r24_log and "width=" in r24_log and "sample=" in r24_log, \
    "r24: preview metrics log missing"

# Anchor-driven popup lifecycle, multi-window presenter isolation, ScrollView,
# and orientation-aware panel positioning static regression checks.
assert "onToolbarMasterClick(v)" in module_n and "onToolbarDetailClick(v)" in module_n, \
    "popup refactor: click listeners must pass clicked View to handlers"
assert "resolveToolbarEntryView(" in module_n, \
    "popup refactor: clicked View must resolve upward to TOOLBAR_ENTRY_TAG"
assert "isValidPopupAnchor(" in module_n \
    and "isAttachedToWindow()" in module_n \
    and "getWindowToken() != null" in module_n \
    and "isShown()" in module_n, \
    "popup refactor: anchor validation must check isAttachedToWindow, getWindowToken, and isShown"
show_panel_body = norm(method_body(module, r"private static void showDetailPanelLocked\(View preferredAnchor\)"))
assert "dismissDetailPanelLocked(" in show_panel_body \
    and show_panel_body.index("dismissDetailPanelLocked(") < show_panel_body.index("new PopupWindow("), \
    "popup refactor: showDetailPanelLocked must dismiss previous popup before constructing a new one"
assert "if (current == popup)" in show_panel_body, \
    "popup refactor: OnDismissListener must verify dismissed popup is still the active detailPopupRef instance"
assert "OnAttachStateChangeListener" in show_panel_body \
    and "onViewDetachedFromWindow(" in show_panel_body \
    and "addOnAttachStateChangeListener(" in show_panel_body, \
    "popup refactor: anchor must register OnAttachStateChangeListener to auto-dismiss on detach"
assert "removeOnAttachStateChangeListener(" in module_n, \
    "popup refactor: detach listener must be unregistered on dismiss"
assert "new ScrollView(" in show_panel_body and "new PopupWindow(scrollView," in show_panel_body, \
    "popup refactor: detail panel must be wrapped in a ScrollView for short viewports"
refresh_panel_body = norm(method_body(module, r"private static void refreshPanelLocked\(\)"))
assert "PANEL_CONTENT_TAG" in refresh_panel_body and "ScrollView" in refresh_panel_body, \
    "popup refactor: refreshPanelLocked must locate the inner settings container inside ScrollView"
attach_body = norm(method_body(module, r"private static void attachToolbarEntryToOrder\(Object manager\)"))
assert "dismissDetailPanelLocked()" in attach_body and "popupAnchor == child || !isValidPopupAnchor(popupAnchor)" in attach_body, \
    "popup refactor: removing stale TOOLBAR_ENTRY_TAG view must dismiss anchored/invalid detail popup"
assert attach_body.count("recordToolbarPresenterLocked(") >= 3, \
    "popup refactor: presenter mapping must be refreshed on fast-path reuse, in-place re-chaining, and slow-path creation"
assert "WeakHashMap<View, WeakReference<Object>>" in module_n \
    and "resolveActiveToolbarPresenterLocked()" in module_n, \
    "popup refactor: host toolbar presenter must be mapped per entry via WeakHashMap"
assert "hostToolbarManagerRef" not in module, \
    "popup refactor: write-only hostToolbarManagerRef must be removed"
assert "boolean horizontalToolbar)" in panel_layout_src, \
    "popup refactor: PanelLayout must expose orientation-aware position(..., boolean horizontalToolbar)"
assert "isHorizontalToolbarAnchor(" in show_panel_body \
    and "horizontalToolbar)" in show_panel_body, \
    "popup refactor: showDetailPanelLocked must pass toolbar orientation to PanelLayout.position"

# Real-time popup anchor layout tracking, repositioning, and in-place toolbar size sync.
assert "import android." not in panel_layout_src, \
    "popup reposition: PanelLayout must stay pure Java with zero Android dependencies"
for token in ("class Placement", "clampSize(", "hasGeometryChanged(", "resolvePlacement("):
    assert token in panel_layout_src, "popup reposition: PanelLayout missing " + token
assert "needsSizeUpdate(" in layout_spec_src, \
    "toolbar size sync: ToolbarLayoutSpec missing needsSizeUpdate"
assert "OnLayoutChangeListener" in show_panel_body \
    and "addOnLayoutChangeListener(" in show_panel_body \
    and "scheduleDetailPopupRepositionLocked()" in show_panel_body, \
    "popup reposition: showDetailPanelLocked must register OnLayoutChangeListener and schedule reposition"
detach_anchor_body = norm(method_body(module, r"private static void detachDetailPopupAnchorListenerLocked\(\)"))
assert "cancelPendingDetailPopupRepositionLocked()" in detach_anchor_body \
    and "removeOnLayoutChangeListener(" in detach_anchor_body \
    and "removeOnAttachStateChangeListener(" in detach_anchor_body, \
    "popup reposition: detachDetailPopupAnchorListenerLocked must cancel pending reposition and unregister both listeners"
reposition_body = norm(method_body(module, r"private static void repositionDetailPanelLocked\(\)"))
for token in ("isValidPopupAnchor(", "getWindowVisibleDisplayFrame(",
              "getLocationOnScreen(", "isHorizontalToolbarAnchor(",
              "PanelLayout.position(", "PanelLayout.hasGeometryChanged(",
              "popup.update(", "dismissDetailPanelLocked()"):
    assert token in reposition_body, \
        "popup reposition: repositionDetailPanelLocked missing " + token
assert "repositionDetailPanelLocked()" in refresh_panel_body \
    and "isValidPopupAnchor(" in refresh_panel_body, \
    "popup reposition: refreshPanelLocked must validate anchor and reposition open popup"
sync_size_body = norm(method_body(module, r"private static boolean syncToolbarEntrySize\(View entry, ViewGroup container\)"))
for token in ("findNativeToolbarSiblingSize(", "ToolbarLayoutSpec.resolveEntrySizePx(",
              "ToolbarLayoutSpec.needsSizeUpdate(", "requestLayout()"):
    assert token in sync_size_body, \
        "toolbar size sync: syncToolbarEntrySize missing " + token
assert "removeView" not in sync_size_body and "postDelayed" not in sync_size_body, \
    "toolbar size sync: syncToolbarEntrySize must update LayoutParams in-place without removeView/postDelayed"
assert attach_body.count("syncToolbarEntrySize(") >= 2 \
    and attach_body.index("syncToolbarEntrySize(") < attach_body.index("container.removeViewAt("), \
    "toolbar size sync: attachToolbarEntryToOrder must sync entry size in both reuse and re-chain branches"
on_config_body_sync = norm(method_body(module, r"@Override protected void onConfigurationChanged\(Configuration newConfig\)"))
assert "syncToolbarEntrySize(" in on_config_body_sync \
    and "scheduleDetailPopupRepositionIfShowing()" in on_config_body_sync, \
    "popup reposition: ConversionIconView.onConfigurationChanged must sync entry size and schedule popup reposition"

# OCR bounds, overflow, IPC busy-check ordering, and inference output cap hardening.
assert "public static final int MAX_TIME_STEPS = 4096;" in protocol_src, \
    "ocr hardening: OcrProtocol must define shared MAX_TIME_STEPS = 4096"
pre_resize_body = norm(method_body(pre_src, r"public static int resizedWidth\(int width, int height\)"))
assert "OcrProtocol.MAX_IMAGE_WIDTH" in pre_resize_body \
    and "OcrProtocol.MAX_IMAGE_HEIGHT" in pre_resize_body, \
    "ocr hardening: OcrPreprocessor.resizedWidth must enforce MAX_IMAGE_WIDTH and MAX_IMAGE_HEIGHT"
pre_proc_body = norm(method_body(pre_src, r"public static float\[\] preprocess\(byte\[\] gray, int width, int height, int resizedW\)"))
assert "OcrProtocol.MAX_IMAGE_WIDTH" in pre_proc_body \
    and "OcrProtocol.MAX_IMAGE_HEIGHT" in pre_proc_body \
    and "OcrProtocol.MAX_IMAGE_BYTES" in pre_proc_body, \
    "ocr hardening: OcrPreprocessor.preprocess must enforce MAX_IMAGE_WIDTH, MAX_IMAGE_HEIGHT, and MAX_IMAGE_BYTES"
assert "(long) width * (long) height" in pre_proc_body, \
    "ocr hardening: OcrPreprocessor.preprocess must use 64-bit multiplication for byte length check"
handle_rec_body = norm(method_body(service_src, r"private boolean handleRecognize\(Parcel data, Parcel reply\)"))
assert "(long) width * (long) height" in handle_rec_body, \
    "ocr hardening: OcrService.handleRecognize must use 64-bit multiplication for declared byte check"
assert handle_rec_body.index("inFlight.compareAndSet(false, true)") < handle_rec_body.index("data.createByteArray()"), \
    "ocr hardening: OcrService.handleRecognize must check inFlight busy state before data.createByteArray()"
assert handle_rec_body.index("try {") < handle_rec_body.index("data.createByteArray()") \
    and "finally { finishInFlight(); }" in handle_rec_body, \
    "ocr hardening: OcrService.handleRecognize must guard data.createByteArray() inside try/finally calling finishInFlight()"
finish_in_flight_body = norm(method_body(service_src, r"private void finishInFlight\(\)"))
assert "finally { inFlight.set(false); }" in finish_in_flight_body, \
    "ocr hardening: OcrService.finishInFlight must always release inFlight in finally"
engine_rec_body = norm(method_body(engine_src, r"synchronized OcrResult recognize\(byte\[\] gray, int width, int height\) throws Exception"))
assert "OcrProtocol.MAX_TIME_STEPS" in engine_rec_body \
    and "Integer.MAX_VALUE" in engine_rec_body \
    and engine_rec_body.index("OcrProtocol.MAX_TIME_STEPS") < engine_rec_body.index("out.getFloatBuffer()") \
    and engine_rec_body.index("Integer.MAX_VALUE") < engine_rec_body.index("out.getFloatBuffer()"), \
    "ocr hardening: OcrEngine.recognize must check MAX_TIME_STEPS and Integer.MAX_VALUE before reading output FloatBuffer"
dec_body = norm(method_body(dec_src, r"public static OcrResult decode\(float\[\] logits, int timeSteps, int classes,\s*List<String> dict\)"))
assert "OcrProtocol.MAX_TIME_STEPS" in dec_body \
    and "(long) timeSteps * (long) classes" in dec_body \
    and "Integer.MAX_VALUE" in dec_body, \
    "ocr hardening: OcrCtcDecoder.decode(float[]) must use OcrProtocol.MAX_TIME_STEPS, 64-bit multiplication, and Integer.MAX_VALUE guard"
dec_fb_body = norm(method_body(dec_src, r"public static OcrResult decode\(FloatBuffer logits, int timeSteps, int classes,\s*List<String> dict\)"))
assert "OcrProtocol.MAX_TIME_STEPS" in dec_fb_body \
    and "(long) timeSteps * (long) classes" in dec_fb_body \
    and "Integer.MAX_VALUE" in dec_fb_body, \
    "ocr hardening: OcrCtcDecoder.decode(FloatBuffer) must use OcrProtocol.MAX_TIME_STEPS, 64-bit multiplication, and Integer.MAX_VALUE guard"

# Toolbar theme sync, dark detail panel palette, and icon-load cooldown retry checks.
theme_spec_src = read("src/com/ruisui/fangsong/core/ToolbarThemeSpec.java")
theme_spec_n = norm(theme_spec_src)
assert "import android." not in theme_spec_src, \
    "toolbar theme: ToolbarThemeSpec must stay pure Java with zero Android dependencies"
for token in ("class Palette", "palette(boolean dark)", "resolveDark(",
              "shouldResetNativeProbe(", "classifyMonochromeTintDark(int",
              "class IconLoadGate", "shouldAttempt(", "recordResult("):
    assert token in theme_spec_n, "toolbar theme: ToolbarThemeSpec missing " + token
assert "import com.ruisui.fangsong.core.ToolbarThemeSpec;" in module, \
    "toolbar theme: FangSongModule must import ToolbarThemeSpec"
detect_native_body = norm(method_body(module, r"private static Boolean detectDarkToolbarFromNativeView\(View root\)"))
assert "ToolbarThemeSpec.classifyMonochromeTintDark(" in detect_native_body, \
    "toolbar theme: detectDarkToolbarFromNativeView must filter tints via ToolbarThemeSpec.classifyMonochromeTintDark"
assert "luma >= 140" not in detect_native_body, \
    "toolbar theme: detectDarkToolbarFromNativeView must not use unfiltered inline luma threshold"
detect_container_body = norm(method_body(module, r"private static Boolean detectDarkToolbarFromContainer\(ViewGroup container\)"))
assert "nativeToolbarSelectionId()" in detect_container_body \
    and detect_container_body.index("nativeToolbarSelectionId()") < detect_container_body.index("detectDarkToolbarFromNativeView("), \
    "toolbar theme: detectDarkToolbarFromContainer must prioritize nativeToolbarSelectionId() before scanning other siblings"
assert "ToolbarThemeSpec.palette(" in show_panel_body, \
    "toolbar theme: showDetailPanelLocked must obtain colors from ToolbarThemeSpec.palette"
assert "0xFFFFFFFF" not in show_panel_body and "0xFF212121" not in show_panel_body, \
    "toolbar theme: showDetailPanelLocked must not hardcode light white/dark-gray colors"
toggle_row_body = norm(method_body(module, r"private static void addPanelToggleRow\("))
tool_row_body = norm(method_body(module, r"private static void addPanelToolRow\("))
pref_style_body = norm(method_body(module, r"private static void applyPreferredOptionStyle\("))
assert "0xFFFAFAFA" not in toggle_row_body and "0xFF212121" not in toggle_row_body, \
    "toolbar theme: addPanelToggleRow must not hardcode light colors"
assert "0xFFFAFAFA" not in tool_row_body and "0xFF212121" not in tool_row_body, \
    "toolbar theme: addPanelToolRow must not hardcode light colors"
assert "0xFF1B5E20" not in pref_style_body and "0xFF616161" not in pref_style_body, \
    "toolbar theme: applyPreferredOptionStyle must not hardcode light colors"
assert "ToolbarThemeSpec.palette(" in refresh_panel_body \
    and "applyPreferredOptionStyle(rect, lasso, palette)" in refresh_panel_body \
    and "popup.setBackgroundDrawable(new ColorDrawable(palette.windowBg))" in refresh_panel_body, \
    "toolbar theme: refreshPanelLocked must update popup windowBg and pass active palette"
assert "toolbarIconAssetsAttempted" not in module, \
    "toolbar theme: permanent single-attempt toolbarIconAssetsAttempted flag must be removed"
ensure_icons_body = norm(method_body(module, r"private static void ensureToolbarIconBitmapsLoaded\(Context ctx\)"))
assert "toolbarIconLoadGate.shouldAttempt(" in ensure_icons_body \
    and "toolbarIconLoadGate.recordResult(" in ensure_icons_body \
    and "isValidBitmap(" in ensure_icons_body, \
    "toolbar theme: ensureToolbarIconBitmapsLoaded must use IconLoadGate and bitmap validity checks"
assert "bmp != null && !bmp.isRecycled()" in module_n, \
    "toolbar theme: bitmap validity check must verify !isRecycled()"
assert "isNightModeActive(" not in module, \
    "toolbar theme: must stay API 23 compatible (no API 30 Configuration.isNightModeActive)"
assert "ToolbarThemeSpec.shouldResetNativeProbe(" in module_n \
    and "ToolbarThemeSpec.resolveDark(" in module_n, \
    "toolbar theme: ConversionIconView must use ToolbarThemeSpec theme resolution and config filter"
on_config_body = norm(method_body(module, r"@Override protected void onConfigurationChanged\(Configuration newConfig\)"))
assert "nativeDarkToolbar = null;" in on_config_body \
    and "detectDarkToolbarFromContainer(" not in on_config_body \
    and "refreshShowingDetailPanelIfAny();" in on_config_body \
    and "scheduleDeferredThemeReprobe();" in on_config_body, \
    "toolbar theme: ConversionIconView.onConfigurationChanged must reset nativeDarkToolbar, refresh showing panel, and defer reprobe"
deferred_reprobe_body = norm(method_body(module, r"private void scheduleDeferredThemeReprobe\(\)"))
assert "cancelPendingThemeReprobe();" in deferred_reprobe_body \
    and "isAttachedToWindow()" in deferred_reprobe_body \
    and "detectDarkToolbarFromContainer(" in deferred_reprobe_body \
    and "refreshShowingDetailPanelIfAny();" in deferred_reprobe_body \
    and "post(task)" in deferred_reprobe_body, \
    "toolbar theme: scheduleDeferredThemeReprobe must cancel pending task, post end-of-frame reprobe, and guard with isAttachedToWindow"
on_detach_body = norm(method_body(module, r"@Override protected void onDetachedFromWindow\(\)"))
assert "cancelPendingThemeReprobe();" in on_detach_body, \
    "toolbar theme: ConversionIconView.onDetachedFromWindow must cancel pending reprobe callback"
assert "detectDarkToolbarFromContainer(" in attach_body \
    and "syncToolbarEntryTheme(" in attach_body, \
    "toolbar theme: attachToolbarEntryToOrder must probe container and sync icon theme on reuse"
conversion_icon_view_body = method_body(module, r"class ConversionIconView")
on_draw_body = method_body(conversion_icon_view_body, r"protected void onDraw\(Canvas canvas\)")
assert "ensureToolbarIconBitmapsLoaded(" not in on_draw_body \
    and "detectDarkToolbarFromContainer(" not in on_draw_body, \
    "toolbar theme: ConversionIconView.onDraw must never perform cross-process bitmap loading or container probing"

# Batch async SharedPreferences.Editor.apply() regression checks.
save_auto_body = norm(method_body(module, r"private static void saveAutoLocked\(boolean value\)"))
save_str_body = norm(method_body(module, r"private static void saveStringLocked\(String key, String value\)"))
save_bool_body = norm(method_body(module, r"private static void saveBoolLocked\(String key, boolean value\)"))
for name, body in (("saveAutoLocked", save_auto_body),
                   ("saveStringLocked", save_str_body),
                   ("saveBoolLocked", save_bool_body)):
    assert ".commit(" not in body, \
        "prefs async: " + name + " must not call blocking .commit()"
    assert ".apply()" in body, \
        "prefs async: " + name + " must use asynchronous .apply()"
    assert "pendingPrefsEditor" in body, \
        "prefs async: " + name + " must write into pendingPrefsEditor when batching"
assert "pendingPrefsEditor" in apply_body and "finally" in apply_body and ".apply()" in apply_body, \
    "prefs async: applyConversionSettingsLocked must batch writes via pendingPrefsEditor and apply() in finally"
master_click_body = norm(method_body(module, r"private static void onToolbarMasterClick\(View clickedView\)"))
assert "saveBoolLocked(ConversionSettings.KEY_ENABLED" not in master_click_body, \
    "prefs async: onToolbarMasterClick must not write KEY_ENABLED redundantly before applyConversionSettingsLocked"
assert 'applyConversionSettingsLocked("master")' in master_click_body, \
    "prefs async: onToolbarMasterClick must persist settings via applyConversionSettingsLocked"

# Build and device script hardening: bash syntax, asset checksums, quoting, cleanup, and error propagation.
for script_rel in (
    "build.sh",
    "test.sh",
    "tools/ocr/run_device_probe.sh",
    "tools/ocr/device_selftest.sh",
    "tools/ocr/check_android_packaging.sh",
    "tools/preview/render_r23_preview.sh",
    "tools/preview/render_r24_preview.sh",
    "evidence/appearance-v112/harness/run.sh",
):
    syntax_res = subprocess.run(
        ["bash", "-n", str(root / script_rel)],
        capture_output=True,
        text=True,
    )
    assert syntax_res.returncode == 0, f"bash -n failed for {script_rel}: {syntax_res.stderr}"

for find_script_rel in (
    "test.sh",
    "tools/preview/render_r23_preview.sh",
    "tools/preview/render_r24_preview.sh",
    "evidence/appearance-v112/harness/run.sh",
):
    find_script_src = read(find_script_rel)
    assert "mapfile -d ''" in find_script_src and "-print0 | sort -z" in find_script_src, \
        f"{find_script_rel} must use null-delimited sorted find arrays (mapfile -d '' and -print0 | sort -z)"
    assert "$(find " not in find_script_src, \
        f"{find_script_rel} must not use unquoted $(find ...) expansion"

assets_sums_path = root / "assets/SHA256SUMS"
assert assets_sums_path.is_file(), "assets/SHA256SUMS missing"
assets_sums_text = assets_sums_path.read_text(encoding="utf-8")
for asset_entry in ("glyphs.txt", "icons/toolbar_d_light.png", "icons/toolbar_d_dark.png"):
    assert asset_entry in assets_sums_text, f"assets/SHA256SUMS missing {asset_entry}"
sums_check = subprocess.run(
    ["sha256sum", "-c", "SHA256SUMS"],
    cwd=str(root / "assets"),
    capture_output=True,
    text=True,
)
assert sums_check.returncode == 0, f"assets/SHA256SUMS check failed: {sums_check.stderr}"

assert "(cd assets && sha256sum -c SHA256SUMS >/dev/null)" in build_src, \
    "build.sh must verify assets/SHA256SUMS"
assert "build/keytool.log" in build_src and ">/dev/null 2>&1" not in build_src, \
    "build.sh must capture keytool output in build/keytool.log instead of suppressing stderr"
for env_default in ('BT="${BT:-', 'AJ="${AJ:-', 'API_JAR="${API_JAR:-', 'R8_JAR="${R8_JAR:-'):
    assert env_default in build_src, f"build.sh missing env override: {env_default}"
assert "find src -name '*.java' -print0 | sort -z" in build_src \
    and "find build/classes -name '*.class' -print0 | sort -z" in build_src \
    and "mapfile -d ''" in build_src \
    and "$(find " not in build_src, \
    "build.sh must use null-delimited sorted find arrays"

probe_script = read("tools/ocr/run_device_probe.sh")
assert 'mktemp -d "${TMPDIR:-/tmp}/fangsong-probe.XXXXXX"' in probe_script, \
    "run_device_probe.sh must use mktemp -d when WORK is unset"
assert "trap cleanup_work EXIT" in probe_script and "KEEP_WORK" in probe_script, \
    "run_device_probe.sh must register EXIT cleanup honoring KEEP_WORK"
assert '"${probe_args[@]}"' in probe_script and "$EXTRA_PGM" not in probe_script, \
    "run_device_probe.sh must pass probe_args as a quoted Bash array"
assert "mapfile -d ''" in probe_script and "-print0 | sort -z" in probe_script \
    and "$(find " not in probe_script, \
    "run_device_probe.sh must use null-delimited sorted find arrays"

with tempfile.TemporaryDirectory(prefix="fangsong-probe-work-check-") as probe_tmp:
    probe_tmp_path = pathlib.Path(probe_tmp)
    real_target = probe_tmp_path / "real_target"
    real_target.mkdir()
    sentinel = real_target / "sentinel.txt"
    sentinel.write_text("keep\n", encoding="utf-8")
    work_link = probe_tmp_path / "work_link"
    work_link.symlink_to(real_target)
    custom_tmpdir = probe_tmp_path / "custom_tmp"
    custom_tmpdir.mkdir()
    fake_home = probe_tmp_path / "fake_home"
    fake_home.mkdir()

    unsafe_work_cases = (
        "",
        "/",
        ".",
        "..",
        str(fake_home),
        str(fake_home) + "/",
        "/tmp",
        "/tmp/",
        str(custom_tmpdir),
        str(custom_tmpdir) + "/",
        str(root),
        str(root) + "/",
        str(root.parent),
        str(work_link),
        str(work_link) + "/",
    )
    for unsafe_work in unsafe_work_cases:
        probe_env = dict(
            os.environ,
            WORK=unsafe_work,
            HOME=str(fake_home),
            TMPDIR=str(custom_tmpdir),
        )
        probe_res = subprocess.run(
            ["bash", str(root / "tools/ocr/run_device_probe.sh")],
            env=probe_env,
            capture_output=True,
            text=True,
        )
        assert probe_res.returncode != 0 \
            and "WORK" in probe_res.stderr \
            and "missing APK" not in probe_res.stderr, \
            f"run_device_probe.sh must reject unsafe WORK={unsafe_work!r} before device checks, " \
            f"got rc={probe_res.returncode} stderr={probe_res.stderr!r}"
    assert work_link.is_symlink() and real_target.is_dir() and sentinel.is_file() \
        and sentinel.read_text(encoding="utf-8") == "keep\n", \
        "run_device_probe.sh must not delete symlink target directory when rejecting unsafe WORK"
    assert custom_tmpdir.is_dir() and fake_home.is_dir(), \
        "run_device_probe.sh must not delete TMPDIR or HOME when rejecting unsafe WORK"

selftest_script = read("tools/ocr/device_selftest.sh")
assert "|| true" not in selftest_script, \
    "device_selftest.sh must not swallow adb failures with || true"
assert "logcat -s 'FangSong:*'" in selftest_script or 'logcat -s "FangSong:*"' in selftest_script, \
    "device_selftest.sh must quote FangSong:* in adb logcat invocation"
with tempfile.TemporaryDirectory(prefix="fangsong-selftest-check-") as tmpdir:
    stub_adb = pathlib.Path(tmpdir) / "stub_adb.sh"
    stub_adb.write_text(
        "#!/bin/bash\n"
        "if [ \"${1:-}\" = \"shell\" ]; then exit 0; fi\n"
        "if [ \"${1:-}\" = \"logcat\" ]; then\n"
        "    if [ -n \"${STUB_LOGCAT_ARGS_FILE:-}\" ]; then\n"
        "        printf '%s\\n' \"$@\" > \"$STUB_LOGCAT_ARGS_FILE\"\n"
        "    fi\n"
        "    exit \"${STUB_LOGCAT_RC:-0}\"\n"
        "fi\n"
        "exit 0\n",
        encoding="utf-8",
    )
    stub_adb.chmod(0o755)
    for ok_rc in ("0", "124", "130"):
        env = dict(os.environ, ADB=str(stub_adb), STUB_LOGCAT_RC=ok_rc)
        res = subprocess.run(
            ["bash", str(root / "tools/ocr/device_selftest.sh"), "--run"],
            env=env,
            capture_output=True,
            text=True,
        )
        assert res.returncode == 0, \
            f"device_selftest.sh --run should allow logcat rc={ok_rc}, got {res.returncode}: {res.stderr}"
    glob_cwd = pathlib.Path(tmpdir) / "glob_cwd"
    glob_cwd.mkdir()
    (glob_cwd / "FangSong:dummy").write_text("dummy\n", encoding="utf-8")
    args_file = pathlib.Path(tmpdir) / "logcat_args.txt"
    glob_env = dict(
        os.environ,
        ADB=str(stub_adb),
        STUB_LOGCAT_RC="0",
        STUB_LOGCAT_ARGS_FILE=str(args_file),
    )
    glob_res = subprocess.run(
        ["bash", str(root / "tools/ocr/device_selftest.sh"), "--run"],
        cwd=str(glob_cwd),
        env=glob_env,
        capture_output=True,
        text=True,
    )
    assert glob_res.returncode == 0, \
        f"device_selftest.sh --run failed in glob_cwd: {glob_res.stderr}"
    captured_args = args_file.read_text(encoding="utf-8").splitlines()
    assert captured_args == ["logcat", "-s", "FangSong:*"], \
        f"device_selftest.sh must pass literal FangSong:* even when FangSong:dummy exists, got {captured_args!r}"
    for fail_rc in ("1", "127"):
        env = dict(os.environ, ADB=str(stub_adb), STUB_LOGCAT_RC=fail_rc)
        res = subprocess.run(
            ["bash", str(root / "tools/ocr/device_selftest.sh"), "--run"],
            env=env,
            capture_output=True,
            text=True,
        )
        assert res.returncode == int(fail_rc), \
            f"device_selftest.sh --run must propagate logcat rc={fail_rc}, got {res.returncode}"
        assert res.stderr.strip(), \
            f"device_selftest.sh --run must emit diagnostic to stderr on rc={fail_rc}"
    missing_env = dict(os.environ, ADB=str(pathlib.Path(tmpdir) / "missing_adb"))
    missing_res = subprocess.run(
        ["bash", str(root / "tools/ocr/device_selftest.sh"), "--run"],
        env=missing_env,
        capture_output=True,
        text=True,
    )
    assert missing_res.returncode == 127 and missing_res.stderr.strip(), \
        f"device_selftest.sh --run must exit 127 when ADB is missing, got {missing_res.returncode}"

# Debounce task identity checks and per-invocation append hook state isolation.
auto_sched_body = norm(method_body(module, r"private static void scheduleAutoLocked\(long delayMs\)"))
assert "final Runnable[] selfRef = new Runnable[1];" in auto_sched_body, \
    "scheduleAutoLocked must capture task identity via final Runnable[] selfRef"
assert "if (pendingTask != selfRef[0]) return;" in auto_sched_body, \
    "scheduleAutoLocked must verify pendingTask == selfRef[0] under lock"
auto_run_body = auto_sched_body[auto_sched_body.index("synchronized (lock)"):]
assert auto_run_body.index("if (pendingTask != selfRef[0]) return;") \
    < auto_run_body.index("pendingTask = null;") < auto_run_body.index("processNewGroupLocked()"), \
    "scheduleAutoLocked must verify task identity under lock before clearing pendingTask and calling processNewGroupLocked"
assert "autoBaseline = -1;" in auto_run_body and "cancelPendingLocked();" in auto_run_body, \
    "scheduleAutoLocked must preserve exception baseline reset and cancelPendingLocked fallback"
assert auto_sched_body.index("pendingTask = task;") < auto_sched_body.index("mainHandler.postDelayed(task, delayMs)"), \
    "scheduleAutoLocked must publish pendingTask under lock before postDelayed"

sel_body = norm(method_body(module, r"private static void onHostObjectSelected\(Object\[\] args\)"))
assert "final Runnable[] selfRef = new Runnable[1];" in sel_body, \
    "onHostObjectSelected must capture task identity via final Runnable[] selfRef"
assert "if (pendingSelectionTask != selfRef[0]) return;" in sel_body, \
    "onHostObjectSelected must verify pendingSelectionTask == selfRef[0] under lock"
sel_run_body = sel_body[sel_body.index("Runnable task = new Runnable()"):]
assert sel_run_body.index("synchronized (lock)") < sel_run_body.index("if (pendingSelectionTask != selfRef[0]) return;") \
    < sel_run_body.index("pendingSelectionTask = null;"), \
    "onHostObjectSelected must verify task identity under lock before clearing pendingSelectionTask"
assert sel_body.index("pendingSelectionTask = task;") < sel_body.index("mainHandler.postDelayed(task, SELECTION_SETTLE_MS)"), \
    "onHostObjectSelected must bind pendingSelectionTask under lock before postDelayed"

assert "appendBeforePage" not in module and "appendBeforeCount" not in module, \
    "hookUserAppend must not share static appendBeforePage/appendBeforeCount fields"
append_hook_body = norm(method_body(module, r"private static void hookUserAppend\(Class<\?> wp\)"))
assert "setObjectExtra(" in append_hook_body and "getObjectExtra(" in append_hook_body, \
    "hookUserAppend must isolate pre-append count per invocation via MethodHookParam setObjectExtra/getObjectExtra"
assert "if (modifying) return;" in append_hook_body, \
    "hookUserAppend must keep modifying guard in both before and after hooks"

# OCR 连接状态机与超时回收防回归检查：纯 Java 状态机、单调时钟绑定超时、锁外系统调用与 API 23 兼容。
assert "BIND_TIMEOUT_MS" in protocol_src, \
    "ocr connection state: OcrProtocol 必须定义跨进程绑定超时常量 BIND_TIMEOUT_MS"
conn_state_src = read("src/com/ruisui/fangsong/core/OcrConnectionState.java")
conn_state_n = norm(conn_state_src)
assert "import android." not in conn_state_src, \
    "ocr connection state: OcrConnectionState 必须保持纯 Java，禁止引入 android.* 依赖"
for token in ("IDLE", "BINDING", "CONNECTED", "requestBind(", "onConnected(",
              "dropByConnection(", "dropByBinder(", "dropByDeath("):
    assert token in conn_state_n, \
        "ocr connection state: OcrConnectionState 缺少关键状态或迁移接口: " + token
assert "OcrConnectionState" in client_src and "SystemClock.elapsedRealtime()" in client_src, \
    "ocr connection state: OcrRemoteClient 必须通过 SystemClock.elapsedRealtime() 驱动 OcrConnectionState"
ensure_bound_body = norm(strip_java_comments(
    method_body(client_src, r"void ensureBound\(\)")
))
assert "requestBind(" in ensure_bound_body and "bindService(" in ensure_bound_body, \
    "ocr connection state: ensureBound 必须通过状态机 requestBind 决策并调用 bindService"
assert re.search(r"synchronized\s*\(\s*lock\s*\)\s*\{[^}]*bindService\s*\(", ensure_bound_body) is None, \
    "ocr connection state: ensureBound 必须在同步锁外调用 bindService"
assert re.search(r"@Override\s+public\s+void\s+onBindingDied\s*\(", client_src) is None \
    and re.search(r"@Override\s+public\s+void\s+onNullBinding\s*\(", client_src) is None, \
    "ocr connection state: onBindingDied 与 onNullBinding 必须保持不加 @Override 以兼容 API 23"
on_conn_body = norm(strip_java_comments(
    method_body(client_src, r"@Override public void onServiceConnected\(ComponentName name, final IBinder service\)")
))
assert "new IBinder.DeathRecipient()" in on_conn_body and "linkToDeath(" in on_conn_body, \
    "ocr connection state: onServiceConnected 必须为每个已连接 IBinder 创建专属 DeathRecipient 并执行 linkToDeath"
assert re.search(r"synchronized\s*\(\s*lock\s*\)\s*\{[^}]*linkToDeath\s*\(", on_conn_body) is None, \
    "ocr connection state: onServiceConnected 必须在同步锁外执行 linkToDeath"
drop_conn_body = norm(strip_java_comments(
    method_body(client_src, r"private void dropConnection\([^)]*\)")
))
assert "if (dropped == null) return;" in drop_conn_body \
    and drop_conn_body.index("if (dropped == null) return;") < drop_conn_body.index("clearCache()"), \
    "ocr connection state: dropConnection 仅可在状态机确认身份匹配后清空预取缓存"
assert re.search(r"synchronized\s*\(\s*lock\s*\)\s*\{[^}]*(?:unlinkToDeath|unbindService)\s*\(", drop_conn_body) is None, \
    "ocr connection state: dropConnection 必须在同步锁外执行 unlinkToDeath 与 unbindService"

# Guarded internal getObjectList() read boundary: all 3 internal reflective reads
# must delegate to readPageObjectListLocked, which saves/restores modifying in try/finally.
read_page_list_body = norm(strip_java_comments(method_body(
    module, r"private static List<\?> readPageObjectListLocked\(Object pageObj\)")))
assert "boolean previous = modifying;" in read_page_list_body, \
    "guarded getObjectList: readPageObjectListLocked must save previous modifying state"
assert "modifying = true;" in read_page_list_body, \
    "guarded getObjectList: readPageObjectListLocked must set modifying = true"
assert "try {" in read_page_list_body and "finally { modifying = previous; }" in read_page_list_body, \
    "guarded getObjectList: readPageObjectListLocked must restore modifying in finally"
assert read_page_list_body.index("modifying = true;") < read_page_list_body.index("try {"), \
    "guarded getObjectList: readPageObjectListLocked must set modifying = true before try"
assert "pageGetObjectListMethod" in read_page_list_body \
    and 'getMethod("getObjectList")' in read_page_list_body \
    and "m.invoke(pageObj)" in read_page_list_body, \
    "guarded getObjectList: readPageObjectListLocked must reuse cached pageGetObjectListMethod with fallback"

page_objects_of_match = re.search(
    r"static final SelectionPages\.PageObjects PAGE_OBJECTS_OF\b[^{]*\{(.*?)\n    \};",
    module, re.S)
assert page_objects_of_match is not None, "guarded getObjectList: PAGE_OBJECTS_OF not found"
page_objects_of_body = norm(strip_java_comments(page_objects_of_match.group(1)))
assert "readPageObjectListLocked(pageObj)" in page_objects_of_body, \
    "guarded getObjectList: PAGE_OBJECTS_OF must delegate to readPageObjectListLocked"
assert 'getMethod("getObjectList")' not in page_objects_of_body and ".invoke(" not in page_objects_of_body, \
    "guarded getObjectList: PAGE_OBJECTS_OF must not call getMethod(\"getObjectList\") directly"

refresh_last_list_body = norm(strip_java_comments(method_body(
    module, r"private static void refreshLastListForceLocked\(\)")))
assert "readPageObjectListLocked(page)" in refresh_last_list_body, \
    "guarded getObjectList: refreshLastListForceLocked must delegate to readPageObjectListLocked"
assert 'getMethod("getObjectList")' not in refresh_last_list_body and ".invoke(" not in refresh_last_list_body, \
    "guarded getObjectList: refreshLastListForceLocked must not call getMethod(\"getObjectList\") directly"

perform_sel_body = norm(strip_java_comments(method_body(
    module, r"private static void performSelectionConversionLocked\(")))
assert "readPageObjectListLocked(pageObj)" in perform_sel_body, \
    "guarded getObjectList: performSelectionConversionLocked must delegate to readPageObjectListLocked"
assert 'getMethod("getObjectList")' not in perform_sel_body, \
    "guarded getObjectList: performSelectionConversionLocked must not call getMethod(\"getObjectList\") directly"
assert "liveReadFailed = true;" in perform_sel_body \
    and "FaultLogPolicy.safeExceptionName(t)" in perform_sel_body, \
    "guarded getObjectList: performSelectionConversionLocked must preserve liveReadFailed and safeExceptionName"

module_no_comments_n = norm(strip_java_comments(module))
assert module_no_comments_n.count('getMethod("getObjectList")') == 2, \
    "guarded getObjectList: FangSongModule.java must only call getMethod(\"getObjectList\") in hook setup and readPageObjectListLocked"

# 笔记监听动态代理处理器防回归门禁：
# 确认 FangSongModule 使用纯 Java 的 NoteListenerProxyHandler，且处理器覆盖 Object 基础方法与基本类型默认值兜底。
reg_listener_body = norm(method_body(
    module,
    r"private static void registerNoteListener\(final Object note, Class<\?> pageClass,\s*Class<\?> listenerClass\)",
))
assert "new NoteListenerProxyHandler(" in reg_listener_body, \
    "FangSongModule.registerNoteListener 必须使用 NoteListenerProxyHandler，禁止回退为裸匿名 InvocationHandler"
proxy_handler_src = read("src/com/ruisui/fangsong/core/NoteListenerProxyHandler.java")
proxy_handler_n = norm(proxy_handler_src)
assert "implements InvocationHandler" in proxy_handler_n, \
    "NoteListenerProxyHandler 必须实现 java.lang.reflect.InvocationHandler"
assert "Object.class" in proxy_handler_n and "System.identityHashCode(" in proxy_handler_n, \
    "NoteListenerProxyHandler 必须显式处理 Object.class 基础方法并使用 System.identityHashCode"
for obj_method in ('"equals"', '"hashCode"', '"toString"'):
    assert obj_method in proxy_handler_n, \
        f"NoteListenerProxyHandler 缺少 Object 基础方法处理: {obj_method}"
assert "defaultReturnValue(" in proxy_handler_n, \
    "NoteListenerProxyHandler 必须提供 defaultReturnValue 基本类型默认值兜底"
for prim_type in ("boolean.class", "byte.class", "short.class", "char.class",
                  "int.class", "long.class", "float.class", "double.class"):
    assert prim_type in proxy_handler_n, \
        f"NoteListenerProxyHandler.defaultReturnValue 缺少基本类型兜底: {prim_type}"

print("CONTROL_STATIC_CHECKS_OK: manifest_signature, api33_exported_broadcaster_permission, notes_only_load_scope, host_main_process_and_retry_policy, early_init_and_retry, empty_list_registration, page_tracker_wrapper_alias_merge, append_baseline_hook, note_object_listener_baseline, eraser_removed_sync, closed_note_guard, closed_note_log_throttle, history_restore_suppression, undo_reconcile, formula_height_sizing, formula_root_cause_log, mapping_full_coverage, formula_hwr_weak_ok, page_baseline_first_stroke, notes_home_component, status_no_page, on_off_ordered_confirm, undo_result, activity_onResume, undo_ui, ink_style_opt_in, hand_stroke_generator, hand_candidates, mixed_runs_single_tx, formula_gate_opt_in, uniform_typography, user_pen_width_match, formula_gate_v115, long_page_grouping_v115, formula_placement_v115, mixed_formula_segments_v115, ocr_offline_protocol_v116, ocr_aligner_guards_v116, ocr_ipc_identity_v116, ocr_assets_provenance_v116, ocr_per_char_evidence_v116, ocr_main_thread_safety_v116, pending_batch_passive_read_v116, ocr_device_selftest_v116, ocr_tensor_shape_v117, ocr_error_detail_v117, no_sticky_failure_v117, ocr_device_probe_v117, formula_vector_trace_v118, selection_mode_toolbar_v118, selection_single_transaction_v118, toolbar_visibility_r20, toolbar_prefs_persistence_r20, selection_ocr_fallback_r21, formula_fallthrough_r21, nonstroke_class_log_r21, handwritten_formula_r22, handwritten_formula_fallback_r22, handwritten_glyph_metrics_r23, handwritten_preview_r23, kalam_formula_r24, handwritten_preview_r24, popup_lifecycle_and_positioning, popup_reposition_and_toolbar_size_sync, control_broadcast_target_package, ocr_bounds_and_ipc_hardening, toolbar_theme_sync_retry, toolbar_id_registry_bounded, batch_async_prefs_apply, build_and_device_script_hardening, debounce_task_identity_and_append_hook_isolation, ocr_connection_state_machine, guarded_page_object_list_reads, note_listener_proxy_handler (source/static only)")
PY
