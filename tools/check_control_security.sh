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

def read(path):
    return (root / path).read_text(encoding="utf-8")

def norm(text):
    return re.sub(r"\s+", " ", text)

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

# 2. Protocol constants/allow-list.
protocol = read("src/com/ruisui/fangsong/core/ControlProtocol.java")
assert 'ACTION = "%s"' % ACTION in protocol
assert 'PERMISSION = "%s"' % PERM in protocol
for op in ("status", "on", "off", "undo"):
    assert 'OP_%s = "%s"' % (op.upper(), op) in protocol
assert 'EXTRA_OP = "op"' in protocol
assert 'EXTRA_AUTO = "auto"' in protocol
assert 'EXTRA_UNDO_RESULT = "undoResult"' in protocol
assert "RESULT_HANDLED = 1" in protocol
assert 'UNDO_OK = "ok"' in protocol and 'UNDO_NONE = "none"' in protocol
assert 'UNDO_FAILED = "failed"' in protocol
for bad in ("addstroke", "tryconvert", "formula", "inktest", "redall", "shift", "methods"):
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
assert module_n.count("XposedBridge.hookMethod(") == 1, "exactly one targeted hook expected"
assert "hookAllMethods" not in module
assert "ControlProtocol.isAllowedOp(op)" in module_n
assert "values.putBoolean(ControlProtocol.EXTRA_AUTO, autoEnabled)" in module_n
assert "private static String doUndoLocked()" in module
assert "return ControlProtocol.UNDO_NONE" in module
assert "return ControlProtocol.UNDO_OK" in module
assert "return ControlProtocol.UNDO_FAILED" in module
assert "ControlProtocol.OP_UNDO.equals(op)" in module_n
assert "String undo = doUndoLocked()" in module_n
assert "values.putString(ControlProtocol.EXTRA_UNDO_RESULT, undo)" in module_n
assert 'self.setResultData("undo=" + undo)' in module_n
assert "self.setResultCode(ControlProtocol.RESULT_HANDLED)" in module_n
for bad in ("WPage_", "addstroke", "tryconvert", "formula", "inktest", "redall",
            "SpenObjectFormula", "SpenHme", "/dev", "/proc", "/sys", "mount", "binder"):
    assert bad not in module, "forbidden scope token in module: " + bad

# 4. ControlActivity sender chain in the separate module app process.
activity = read("src/com/ruisui/fangsong/ControlActivity.java")
activity_n = norm(activity)
assert "ControlProtocol.ACTION" in activity
assert "ControlProtocol.OP_ON" in activity and "ControlProtocol.OP_OFF" in activity
assert "ControlProtocol.OP_STATUS" in activity
assert 'checkSelfPermission(ControlProtocol.PERMISSION)' in activity
assert "sendBroadcast(intent)" in activity_n
assert activity_n.count("sendOrderedBroadcast(intent, null,") >= 2, \
    "status and undo must pass null receiverPermission (Notes must not need permission)"
assert ACTION not in activity, "activity should use shared ControlProtocol.ACTION"
assert 'button("撤销最近一次仿宋转换"' in activity, "visible undo button missing"
assert "undoLast()" in activity
assert "ControlProtocol.OP_UNDO" in activity
assert "ControlProtocol.EXTRA_UNDO_RESULT" in activity
assert "ControlProtocol.UNDO_OK" in activity and "ControlProtocol.UNDO_NONE" in activity
assert "ControlProtocol.RESULT_HANDLED" in activity
assert "ControlProtocol.EXTRA_AUTO" in activity
undo_method = re.search(r"private void undoLast\(\)\s*\{(.*?)\n    \}", activity, re.S)
assert undo_method is not None, "undoLast method not found"
undo_body = norm(undo_method.group(1))
assert "if (!hasControlPermission())" in undo_body, "undo must check signature permission"
assert "sendOrderedBroadcast(intent, null," in undo_body, "undo send chain must keep null receiverPermission"
for ui_text in ("撤销成功", "无可撤销", "撤销失败", "当前 Samsung Notes 页面", "当前 Notes 进程内最近一次转换"):
    assert ui_text in activity, "missing undo UI feedback/scope text: " + ui_text
for bad in ("addstroke", "tryconvert", "formula", "inktest", "redall"):
    assert bad not in activity, "dangerous op in activity: " + bad

# 5. Existing loop safety boundary remains in src.
src = "\n".join(p.read_text(encoding="utf-8")
                for p in sorted((root / "src").rglob("*.java")))
assert "hookAllMethods" not in src
for bad in ("/dev", "/proc", "/sys", "WPage_", "system/fonts", "init.rc"):
    assert bad not in src, "forbidden system token in src: " + bad

# 6. Optional APK check: compiled manifest keeps signature protection.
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

print("CONTROL_STATIC_CHECKS_OK")
PY
