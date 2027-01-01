#!/bin/bash
# Real-device IPC/JNI verification helper for the v116 offline OCR path.
#
# This is the only supported way to prove that Android can bind the :ocr
# service, dlopen the ARM64 ONNX Runtime libraries and run PP-OCRv5. It is NOT
# a mock: it drives the module's own OcrSelfTestActivity, which uses the
# production renderer, binder protocol and service. It never touches Samsung
# Notes, user notes, the foreground app or any system file, and it does not
# change settings.
#
# Usage (only when the coordinator has approved device work):
#   bash tools/ocr/device_selftest.sh                 # print instructions only
#   bash tools/ocr/device_selftest.sh --run           # actually launch + read log
#
# Safety: launching an activity brings it to the foreground, so --run requires
# explicit user/coordinator approval. Without --run nothing is executed.
set -euo pipefail
ADB="${ADB:-/system/bin/adb}"
PKG=com.ruisui.fangsong
ACT="$PKG/.OcrSelfTestActivity"

cat <<'TXT'
=== v116 offline OCR device self-test ===
1) APK must already be installed (this script does not install anything):
     adb shell pm path com.ruisui.fangsong
2) Launch the self-test screen (foreground! needs approval):
     adb shell am start -n com.ruisui.fangsong/.OcrSelfTestActivity
3) Watch the real result stream:
     adb logcat -s FangSong:* | grep selftest
   Expected lines: "IPC 与 JNI 就绪", the decoded text with per-character
   p/margin/x, and a 1ms timeout case that either returns the cached result or
   reports timeout.
4) Confirm the service only admits the two allowed callers:
     adb logcat -s FangSong:* | grep -E "ocr-service (bind|rejected)|ocr-ipc"
   A bind from an unrelated package must log "ocr-service bind rejected".
5) Confirm the model actually loaded (proves dlopen + JNI + assets):
     adb logcat -s FangSong:* | grep -E "ocr-engine loaded|ocr-engine recognize"
6) Optional negative check from a shell (uid 2000, must be rejected):
     adb shell am startservice -n com.ruisui.fangsong/.OcrService
   Expect the service to stay unbound / log a rejection; the shell UID has no
   package in the allow-list.
Nothing here is executed automatically. Re-run with --run to launch steps 2-3.
TXT

if [ "${1:-}" != "--run" ]; then
    echo
    echo "Dry run only. Pass --run to execute the launch and log capture."
    exit 0
fi

if [[ "$ADB" == */* ]]; then
    if [ ! -f "$ADB" ] || [ ! -x "$ADB" ]; then
        echo "adb executable unavailable: $ADB" >&2
        exit 127
    fi
elif ! command -v "$ADB" >/dev/null 2>&1; then
    echo "adb executable unavailable: $ADB" >&2
    exit 127
fi

echo "== launching $ACT"
"$ADB" shell am start -n "$ACT" >/dev/null
echo "== capturing FangSong log for 20s (Ctrl-C to stop early)"
set +e
timeout 20 "$ADB" logcat -s 'FangSong:*'
rc=$?
set -e
if [ "$rc" -ne 0 ] && [ "$rc" -ne 124 ] && [ "$rc" -ne 130 ]; then
    echo "adb logcat failed with exit code $rc" >&2
    exit "$rc"
fi
echo "== done. Copy the captured lines into evidence/v116/ if the run is accepted."
