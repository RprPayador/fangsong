#!/bin/bash
# Runs the real :ocr core on the tablet's Android ART (not a mock, no install,
# no foreground, no Notes, no user notes). Uses the ARM64 ONNX Runtime
# libraries and the model/dictionary bytes extracted from the built APK, via
# /apex/com.android.art/bin/dalvikvm which does not need the binder.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APK="${APK:-$ROOT/build/fangsong-p0.apk}"
ANDROID_JAR="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
R8_JAR="${R8_JAR:-/tmp/r8.jar}"
DALVIK="${DALVIK:-/apex/com.android.art/bin/dalvikvm}"
ORT_JAR="${ORT_JAR:-$ROOT/third_party/onnxruntime-android-1.19.2/classes.jar}"

[ -f "$APK" ] || { echo "missing APK $APK" >&2; exit 2; }
[ -x "$DALVIK" ] || { echo "Android ART dalvikvm unavailable" >&2; exit 3; }
[ -f "$ANDROID_JAR" ] && [ -f "$R8_JAR" ] || { echo "missing build tools" >&2; exit 2; }

AUTO_WORK=0
if [ -z "${WORK:-}" ]; then
    WORK="$(mktemp -d "${TMPDIR:-/tmp}/fangsong-probe.XXXXXX")"
    AUTO_WORK=1
    cleanup_work() {
        if [ "$AUTO_WORK" -eq 1 ] && [ "${KEEP_WORK:-0}" != "1" ]; then
            rm -rf "$WORK"
        fi
    }
    trap cleanup_work EXIT
else
    rm -rf "$WORK"
fi
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/lib" "$WORK/data/dalvik-cache/arm64"
unzip -oq "$APK" 'lib/arm64-v8a/*' -d "$WORK/lib-extract"
cp -f "$WORK"/lib-extract/lib/arm64-v8a/*.so "$WORK/lib/"

# Compile only the probe; the app classes (including OcrEngine, the ORT Java API
# and the core) are loaded straight from the built APK's classes.dex below.
core_java=()
mapfile -d '' -t core_java < <(find "$ROOT/src/com/ruisui/fangsong/core" -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$ANDROID_JAR" -cp "$ORT_JAR" \
    -d "$WORK/classes" \
    "${core_java[@]}" \
    "$ROOT/src/com/ruisui/fangsong/OcrEngine.java" \
    "$ROOT/tools/ocr/OcrDeviceProbe.java"
rm -rf "$WORK/probe-classes"
mkdir -p "$WORK/probe-classes/com/ruisui/fangsong"
cp "$WORK"/classes/com/ruisui/fangsong/OcrDeviceProbe*.class \
   "$WORK/probe-classes/com/ruisui/fangsong/"
# Probe dex only; runtime CLASSPATH is the built APK itself + this probe dex.
probe_classes=()
mapfile -d '' -t probe_classes < <(find "$WORK/probe-classes" -name '*.class' -print0 | sort -z)
java -cp "$R8_JAR" com.android.tools.r8.D8 --lib "$ANDROID_JAR" --min-api 24 \
    --output "$WORK/dex" "${probe_classes[@]}"

export ANDROID_DATA="$WORK/data" ANDROID_ROOT=/system
unset LD_PRELOAD
probe_args=(--apk "$APK")
if [ -n "${PGM:-}" ]; then
    probe_args+=(--pgm "$PGM")
fi
if [ -n "${LEGACY_SHAPE:-}" ]; then
    probe_args+=(--legacy-shape)
fi
set +e
LD_LIBRARY_PATH="$WORK/lib" CLASSPATH="$APK:$WORK/dex/classes.dex" \
    "$DALVIK" -Xnoimage-dex2oat com.ruisui.fangsong.OcrDeviceProbe \
    "${probe_args[@]}" 2>&1 | tee "$WORK/probe.log"
rc=${PIPESTATUS[0]}
set -e
exit "$rc"
