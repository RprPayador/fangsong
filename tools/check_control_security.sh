#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
python3 - "$ROOT" <<'PY'
import pathlib, re, subprocess, sys
import xml.etree.ElementTree as ET

root = pathlib.Path(sys.argv[1])
ANDROID = "{http://schemas.android.com/apk/res/android}"
PERM = "com.ruisui.fangsong.permission.CONTROL"
ACTION = "com.ruisui.fangsong.OP"
NOTES_PACKAGE = "com.samsung.android.app.notes"
NOTES_HOME = "com.samsung.android.app.notes.memolist.MemoListActivity"

def read(path):
    return (root / path).read_text(encoding="utf-8")

def norm(text):
    return re.sub(r"\s+", " ", text)

def method_body(text, header_pattern):
    m = re.search(header_pattern + r"[^{]*\{(.*?)\n    \}", text, re.S)
    assert m is not None, "method not found: " + header_pattern
    return m.group(1)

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
# Three explicit public-method hooks on SpenWPage only: getObjectList (snapshot)
# plus appendObject/appendObjectList (precise baseline). No hookAllMethods.
assert module_n.count("XposedBridge.hookMethod(") == 3, "expected exactly three targeted hooks"
assert module_n.count("hookAllConstructors(") == 1, \
    "only SpenWNote constructors may be hooked for the public listener"
assert "hookAllMethods" not in module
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
assert "interface Diagnostics" in converter_n
assert 'report("recognize", t)' in converter_n
assert 'report("build", t)' in converter_n
assert 'report("box", bad)' in converter_n
bridge_src = read("src/com/ruisui/fangsong/SamsungBridge.java")
bridge_n = norm(bridge_src)
assert 'getMethod("setImage", android.graphics.Bitmap.class, android.graphics.Rect.class)' in bridge_n, \
    "formula image must use the public setImage(Bitmap, Rect) overload"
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
load_body = norm(method_body(module, r"public void handleLoadPackage\(XC_LoadPackage\.LoadPackageParam lp\)"))
assert "if (lp == null) return;" in load_body
assert "!HOST_PACKAGE.equals(lp.packageName)" in load_body
assert "ignore module package" in load_body and "no Samsung hooks" in load_body
assert 'log("handleLoadPackage Notes v" + VERSION)' in load_body
assert load_body.index("!HOST_PACKAGE.equals(lp.packageName)") < load_body.index("SamsungBridge.init")
assert load_body.index("HOST_PACKAGE.equals(lp.packageName)") < load_body.index("ensureEnvironmentLocked()")
assert load_body.index("ensureEnvironmentLocked()") < load_body.index("installHook")
assert load_body.index("regReceiverLocked()") < load_body.index("installHook")
assert "scheduleInitRetryLocked()" in load_body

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

# 5. Empty-list snapshot still initializes and PageTracker resolves wrapper aliases.
page_body = norm(method_body(module, r"private static void onPageObjects\(XC_MethodHook\.MethodHookParam p\)"))
assert "ensureEnvironmentLocked()" in page_body
assert "if (!reg) regReceiverLocked()" in page_body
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
assert "FormulaGate.isPlausible" in read("src/com/ruisui/fangsong/core/Converter.java")
assert "SpenHmeRecognizerLatex" in module and "SpenHmeRenderer" in module
assert "SpenObjectImage" in module or "createFormulaImage" in module
for bad in ("SpenObjectFormula", "SpenObjectMath", "WPage_", "hookAllMethods"):
    assert bad not in module, "forbidden formula path token: " + bad
assert "SpenObjectImage" in read("src/com/ruisui/fangsong/SamsungBridge.java")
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
assert "FormulaGate.isPlausible(latex" in converter_n, "HME latex must still be gated"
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

setauto = method_body(activity, r"private void setAuto\(boolean enabled\)")
setauto_n = norm(setauto)
assert "ControlProtocol.OP_ON" in setauto_n and "ControlProtocol.OP_OFF" in setauto_n
assert "sendOrderedBroadcast(intent, null," in setauto_n
assert "ControlProtocol.RESULT_HANDLED" in setauto_n and "ControlProtocol.EXTRA_AUTO" in setauto_n
assert "if (actual == enabled)" in setauto_n
assert "Notes 已确认" in setauto, "on/off UI must show confirmed Notes result"
assert "handler.postDelayed" not in setauto_n

query = method_body(activity, r"private void queryStatus\(\)")
query_n = norm(query)
assert "ControlProtocol.OP_STATUS" in query_n
assert "sendOrderedBroadcast(intent, null," in query_n
assert "ControlProtocol.RESULT_HANDLED" in query_n and "ControlProtocol.EXTRA_AUTO" in query_n

onres = norm(method_body(activity, r"@Override protected void onResume\(\)"))
assert "super.onResume()" in onres and "queryStatus()" in onres, \
    "ControlActivity must refresh status on returning to foreground"

assert 'button("撤销最近一次仿宋转换"' in activity, "visible undo button missing"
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
assert "Toast.makeText(this, \"找不到三星笔记\"" in activity
assert "ComposerActivity" not in activity, "must not open ComposerActivity"
assert ".memolist.MemoListActivity" not in activity or "NOTES_HOME_ACTIVITY" in activity
for bad in ("addstroke", "tryconvert", "inktest", "redall"):
    assert bad not in activity, "dangerous op in activity: " + bad

# 8. Existing loop safety boundary remains in src.
src = "\n".join(p.read_text(encoding="utf-8")
                for p in sorted((root / "src").rglob("*.java")))
assert "hookAllMethods" not in src
for bad in ("/dev", "/proc", "/sys", "WPage_", "system/fonts", "init.rc"):
    assert bad not in src, "forbidden system token in src: " + bad

# 9. Optional APK check: compiled manifest keeps signature protection.
apk = root / "build/fangsong-p0.apk"
aapt = pathlib.Path("/usr/lib/android-sdk/build-tools/29.0.3/aapt")
if apk.exists() and aapt.exists():
    out = subprocess.check_output(
        [str(aapt), "dump", "xmltree", str(apk), "AndroidManifest.xml"], text=True)
    lines = out.splitlines()
    idx = next((i for i, line in enumerate(lines) if line.strip().startswith("E: permission")), -1)
    assert idx >= 0, "APK manifest missing permission element"
    block = "\n".join(lines[idx:idx + 5])
    assert PERM in block and "protectionLevel" in block and "0x2" in block, \
        "APK manifest protectionLevel is not signature(0x2):\n" + block
    idx2 = next((i for i, line in enumerate(lines) if "E: uses-permission" in line), -1)
    assert idx2 >= 0 and PERM in lines[idx2 + 1], "APK manifest missing uses-permission"
    print("APK manifest: signature permission + uses-permission verified")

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
assert "pendingAdded" in module_n and "prunePendingAgainstLastListLocked(" in module_n, \
    "v114: exact pending stroke tracking missing"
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
assert manifest.attrib.get(ANDROID + "versionCode") == "115", "v115 manifest versionCode"
assert manifest.attrib.get(ANDROID + "versionName") == "6.0-safety-r16", "v115 manifest versionName"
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
assert "FormulaPlacement.fit(" in norm(bridge_src), "v115 bridge must place formula by aspect"
assert "FormulaPlacement.fit(" in module_n, "v115 module must use placement helper"
assert "new android.graphics.RectF(target.left, target.top, target.right, target.bottom)" in norm(bridge_src)
assert "new android.graphics.RectF(box.left, box.top, box.right, box.bottom)" not in norm(bridge_src), \
    "v115 formula must not stretch to original ink box"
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

print("CONTROL_STATIC_CHECKS_OK: manifest_signature, api33_exported_broadcaster_permission, notes_only_load_scope, early_init_and_retry, empty_list_registration, page_tracker_wrapper_alias_merge, append_baseline_hook, note_object_listener_baseline, eraser_removed_sync, closed_note_guard, closed_note_log_throttle, history_restore_suppression, undo_reconcile, formula_height_sizing, formula_root_cause_log, mapping_full_coverage, formula_hwr_weak_ok, page_baseline_first_stroke, notes_home_component, status_no_page, on_off_ordered_confirm, undo_result, activity_onResume, undo_ui, ink_style_opt_in, hand_stroke_generator, hand_candidates, mixed_runs_single_tx, formula_gate_opt_in, uniform_typography, user_pen_width_match, formula_gate_v115, long_page_grouping_v115, formula_placement_v115, mixed_formula_segments_v115 (source/static only)")
PY
