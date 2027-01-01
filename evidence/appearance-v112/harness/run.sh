#!/bin/bash
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
PROJECT="$(cd "$HERE/../../.." && pwd)"
NOTES_APK="${NOTES_APK:-/tmp/notes.apk}"
ANDROID_JAR="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
R8_JAR="${R8_JAR:-/tmp/r8.jar}"
REF_SHEET="${REF_SHEET:-$HERE/../ref-source/comparison.png}"
OUT="${OUT:-$HERE/../out}"
BUILD="${BUILD:-$HERE/build}"
LIB_DIR="$BUILD/lib"
COMMIT="${COMMIT:-$(git -C "$PROJECT" rev-parse --short HEAD 2>/dev/null || echo unknown)}"

for required in "$NOTES_APK" "$ANDROID_JAR" "$R8_JAR" "$REF_SHEET"; do
    if [ ! -f "$required" ]; then
        echo "Missing required local input: $required" >&2
        exit 2
    fi
done
if [ ! -x /system/bin/app_process ] || [ ! -x /apex/com.android.art/bin/dalvikvm64 ]; then
    echo "The local Android runtime is unavailable; no mock renderer will be substituted." >&2
    exit 3
fi

mkdir -p "$OUT" "$BUILD/classes" "$BUILD/dex" "$LIB_DIR" "$BUILD/android-data/dalvik-cache/arm64"
unzip -oq "$NOTES_APK" 'lib/arm64-v8a/*' -d "$BUILD/lib-extract"
cp -f "$BUILD"/lib-extract/lib/arm64-v8a/*.so "$LIB_DIR"/

core_java=()
mapfile -d '' -t core_java < <(find "$PROJECT/src/com/ruisui/fangsong/core" -name '*.java' -print0 | sort -z)
harness_java=()
mapfile -d '' -t harness_java < <(find "$HERE/src" -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
    -d "$BUILD/classes" \
    "${core_java[@]}" \
    "$PROJECT/src/com/ruisui/fangsong/SamsungBridge.java" \
    "${harness_java[@]}"

# Prove the compiled generator classes are byte-identical to the APK build output.
for cls in HandStyle HandStrokeBuilder HandWrittenGlyphs InkStyle StrokeSpec Geom; do
    if [ -f "$PROJECT/build/classes/com/ruisui/fangsong/core/$cls.class" ]; then
        a=$(sha256sum "$BUILD/classes/com/ruisui/fangsong/core/$cls.class" | cut -d' ' -f1)
        b=$(sha256sum "$PROJECT/build/classes/com/ruisui/fangsong/core/$cls.class" | cut -d' ' -f1)
        if [ "$a" = "$b" ]; then
            echo "class-match core/$cls.class $a"
        else
            echo "class-diff core/$cls.class harness=$a apkbuild=$b"
        fi
    fi
done

class_files=()
mapfile -d '' -t class_files < <(find "$BUILD/classes" -name '*.class' -print0 | sort -z)
java -cp "$R8_JAR" com.android.tools.r8.D8 --lib "$ANDROID_JAR" --min-api 24 \
    --output "$BUILD/dex" "${class_files[@]}"

export ANDROID_DATA="$BUILD/android-data"
unset LD_LIBRARY_PATH LD_PRELOAD
export CLASSPATH="$BUILD/dex/classes.dex:/system/framework/android.test.base.jar:/system/framework/android.test.mock.jar"

set +e
/system/bin/app_process /system/bin com.ruisui.fangsong.NativeAppearanceMain \
    --notes "$NOTES_APK" --libs "$LIB_DIR" --out "$OUT" --runtime "$BUILD/runtime" \
    --ref "$REF_SHEET" --commit "$COMMIT" 2>&1 | tee "$OUT/run.log"
rc=${PIPESTATUS[0]}
set -e
if [ "$rc" -ne 0 ]; then
    echo "Native appearance render failed with status $rc; see $OUT/run.log" >&2
    exit "$rc"
fi
(
    cd "$OUT"
    sha256sum v112-A-regular.png v112-A-regular.sdocx v112-B-natural.png v112-B-natural.sdocx \
        v112-C-flowing.png v112-C-flowing.sdocx ref-A-regular.png ref-B-natural.png ref-C-flowing.png \
        board.png validation.json > SHA256SUMS
)
