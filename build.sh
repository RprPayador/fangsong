#!/bin/bash
set -euo pipefail
BT="${BT:-/usr/lib/android-sdk/build-tools/29.0.3}"
AJ="${AJ:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
API_JAR="${API_JAR:-/tmp/api-82.jar}"
R8_JAR="${R8_JAR:-/tmp/r8.jar}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
ORT=third_party/onnxruntime-android-1.19.2
(cd assets && sha256sum -c SHA256SUMS >/dev/null)
(cd assets/ocr && sha256sum -c SHA256SUMS >/dev/null)
(cd assets/lm && sha256sum -c SHA256SUMS >/dev/null)
(cd "$ORT" && sha256sum -c SHA256SUMS >/dev/null)
rm -rf build/classes build/dex build/libstage build/res.zip build/unsigned.apk build/aligned.apk
mkdir -p build/classes build/dex build/libstage/lib/arm64-v8a
cp "$ORT/jni/arm64-v8a/libonnxruntime.so" "$ORT/jni/arm64-v8a/libonnxruntime4j_jni.so" build/libstage/lib/arm64-v8a/
# Keep the original signing key when available so install -r remains valid.
if [ ! -f "$ROOT/build/ks.jks" ]; then
    keytool -genkeypair -keystore "$ROOT/build/ks.jks" -storepass android -keypass android \
        -alias android -keyalg RSA -keysize 2048 -validity 10000 \
        -dname 'CN=Android Debug,O=Android,C=US' >build/keytool.log 2>&1 || { cat build/keytool.log >&2; exit 1; }
fi
java_sources=()
mapfile -d '' -t java_sources < <(find src -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AJ" -cp "$API_JAR:$AJ:$ORT/classes.jar" -d build/classes "${java_sources[@]}" 2>build/javac.log || { cat build/javac.log >&2; exit 1; }
class_files=()
mapfile -d '' -t class_files < <(find build/classes -name '*.class' -print0 | sort -z)
java -cp "$R8_JAR" com.android.tools.r8.D8 --lib "$AJ" --min-api 24 --output build/dex "${class_files[@]}" "$ORT/classes.jar"
# Use aapt2 (--no-crunch, -0 gz) so pre-gzipped assets/lm/*.onnx.gz stay intact rather than stripped by legacy aapt.
"$BT/aapt2" compile --no-crunch --dir res -o build/res.zip
"$BT/aapt2" link -0 gz -o build/unsigned.apk -I "$AJ" --manifest AndroidManifest.xml -A assets build/res.zip
(cd build/dex && "$BT/aapt" add ../unsigned.apk classes.dex >/dev/null)
(cd build/libstage && "$BT/aapt" add ../unsigned.apk lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libonnxruntime4j_jni.so >/dev/null)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks build/ks.jks --ks-pass pass:android --key-pass pass:android --out build/fangsong-p0.apk build/aligned.apk
ls -la build/fangsong-p0.apk
