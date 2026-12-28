#!/bin/bash
# Runs the real :ocr core on the tablet's Android ART (not a mock, no install,
# no foreground, no Notes, no user notes). Uses the ARM64 ONNX Runtime
# libraries and the model/dictionary bytes extracted from the built APK, via
# /apex/com.android.art/bin/dalvikvm which does not need the binder.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APK="${APK:-$ROOT/build/fangsong-p0.apk}"
WORK="${WORK:-/tmp/fangsong-v117-probe}"
ANDROID_JAR="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
R8_JAR="${R8_JAR:-/tmp/r8.jar}"
DALVIK="${DALVIK:-/apex/com.android.art/bin/dalvikvm}"
ORT_JAR="${ORT_JAR:-$ROOT/third_party/onnxruntime-android-1.19.2/classes.jar}"

[ -f "$APK" ] || { echo "missing APK $APK" >&2; exit 2; }
[ -x "$DALVIK" ] || { echo "Android ART dalvikvm unavailable" >&2; exit 3; }
[ -f "$ANDROID_JAR" ] && [ -f "$R8_JAR" ] || { echo "missing build tools" >&2; exit 2; }

rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/lib" "$WORK/data/dalvik-cache/arm64"
unzip -oq "$APK" 'lib/arm64-v8a/*' -d "$WORK/lib-extract"
cp -f "$WORK"/lib-extract/lib/arm64-v8a/*.so "$WORK/lib/"

# Compile only the probe; the app classes (including OcrEngine, the ORT Java API
# and the core) are loaded straight from the built APK's classes.dex below.
javac -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$ANDROID_JAR" -cp "$ORT_JAR" \
    -d "$WORK/classes" \
    $(find "$ROOT/src/com/ruisui/fangsong/core" -name '*.java' | sort) \
    "$ROOT/src/com/ruisui/fangsong/OcrEngine.java" \
    "$ROOT/tools/ocr/OcrDeviceProbe.java"
rm -rf "$WORK/probe-classes"
mkdir -p "$WORK/probe-classes/com/ruisui/fangsong"
cp "$WORK"/classes/com/ruisui/fangsong/OcrDeviceProbe*.class \
   "$WORK/probe-classes/com/ruisui/fangsong/"
# Probe dex only; runtime CLASSPATH is the built APK itself + this probe dex.
java -cp "$R8_JAR" com.android.tools.r8.D8 --lib "$ANDROID_JAR" --min-api 24 \
    --output "$WORK/dex" $(find "$WORK/probe-classes" -name '*.class' | sort)

export ANDROID_DATA="$WORK/data" ANDROID_ROOT=/system
unset LD_PRELOAD
EXTRA_PGM=""
if [ -n "${PGM:-}" ]; then EXTRA_PGM="--pgm $PGM"; fi
set +e
LD_LIBRARY_PATH="$WORK/lib" CLASSPATH="$APK:$WORK/dex/classes.dex" \
    "$DALVIK" -Xnoimage-dex2oat com.ruisui.fangsong.OcrDeviceProbe \
    --apk "$APK" $EXTRA_PGM ${LEGACY_SHAPE:+--legacy-shape} 2>&1 | tee "$WORK/probe.log"
rc=${PIPESTATUS[0]}
set -e
exit "$rc"
