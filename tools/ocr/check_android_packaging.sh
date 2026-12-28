#!/bin/bash
# Static packaging verification for the v116 offline OCR runtime.
#
# Verifies, without a device and without installing anything:
#   - the APK ships the model, the CTC dictionary and both ARM64 ORT libraries,
#   - the ARM64 native dependency closure is complete (only libc/libm/libdl/
#     liblog plus the sibling ORT library; no C++ shared runtime is required),
#   - the ELF machine is AArch64 and there is no 32-bit/x86 payload,
#   - the manifest keeps the :ocr service and the native-library extraction flag,
#   - the signer certificate is unchanged.
# It does NOT prove that Android can dlopen the libraries; that needs a device.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
APK="${1:-build/fangsong-p0.apk}"
BT=/usr/lib/android-sdk/build-tools/29.0.3
ORT=third_party/onnxruntime-android-1.19.2
EXPECTED_CERT="e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70"

[ -f "$APK" ] || { echo "FAIL: missing APK $APK" >&2; exit 1; }

echo "== APK entries"
unzip -l "$APK" | grep -E 'assets/ocr/|lib/arm64-v8a/|classes.dex' || true
for entry in assets/ocr/ppocrv5_mobile_rec.onnx assets/ocr/ppocrv5_dict.txt \
             lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libonnxruntime4j_jni.so \
             classes.dex; do
    unzip -l "$APK" | awk '{print $4}' | grep -qx "$entry" \
        || { echo "FAIL: APK missing $entry" >&2; exit 1; }
done
echo "OK: model, dictionary, both ARM64 ORT libraries and classes.dex present"

echo "== no non-ARM64 native payload"
if unzip -l "$APK" | awk '{print $4}' | grep -E '^lib/(armeabi|armeabi-v7a|x86|x86_64)/'; then
    echo "FAIL: unexpected non-ARM64 native library in APK" >&2
    exit 1
fi
echo "OK: only lib/arm64-v8a native libraries"

echo "== native dependency closure"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
for so in libonnxruntime.so libonnxruntime4j_jni.so; do
    cp "$ORT/jni/arm64-v8a/$so" "$tmp/$so"
done
for so in libonnxruntime.so libonnxruntime4j_jni.so; do
    machine="$(readelf -h "$tmp/$so" | awk -F: '/Machine/ {print $2}' | xargs)"
    [ "$machine" = "AArch64" ] || { echo "FAIL: $so machine=$machine" >&2; exit 1; }
    echo "  $so machine=$machine"
    while read -r dep; do
        case "$dep" in
            libc.so|libm.so|libdl.so|liblog.so|libonnxruntime.so) ;;
            *) echo "FAIL: $so needs unexpected shared library $dep" >&2; exit 1 ;;
        esac
    done < <(readelf -d "$tmp/$so" | awk -F'[][]' '/NEEDED/ {print $2}')
done
echo "OK: dependency closure is libc/libm/libdl/liblog + libonnxruntime.so only"
echo "   (no libc++_shared.so / libstdc++ requirement; ORT is built with the platform STL)"

echo "== JNI entry symbols"
if command -v nm >/dev/null 2>&1; then
    # Write to a file first: grep -q closes the pipe early and pipefail would
    # turn nm's SIGPIPE into a false failure.
    nm -D --defined-only "$tmp/libonnxruntime4j_jni.so" 2>/dev/null > "$tmp/jni-syms.txt" || true
    if grep -q 'Java_ai_onnxruntime' "$tmp/jni-syms.txt"; then
        echo "OK: libonnxruntime4j_jni.so exports Java_ai_onnxruntime* JNI symbols"
    else
        echo "FAIL: no Java_ai_onnxruntime JNI symbols in libonnxruntime4j_jni.so" >&2
        exit 1
    fi
fi

echo "== manifest"
xml="$("$BT/aapt" dump xmltree "$APK" AndroidManifest.xml)"
echo "$xml" | grep -q 'android:process(0x01010011)=":ocr"' \
    || { echo "FAIL: :ocr service process missing" >&2; exit 1; }
echo "$xml" | grep -q 'OcrService' || { echo "FAIL: OcrService missing" >&2; exit 1; }
echo "$xml" | grep -q 'android:extractNativeLibs(0x010104ea)=(type 0x12)0xffffffff' \
    || { echo "FAIL: extractNativeLibs must be true" >&2; exit 1; }
echo "OK: :ocr service exported with extractNativeLibs=true"

echo "== signature"
cert="$("$BT/apksigner" verify --print-certs "$APK" | awk -F': ' '/certificate SHA-256 digest/ {print $2}' | head -1)"
[ "$cert" = "$EXPECTED_CERT" ] || { echo "FAIL: signer cert $cert != $EXPECTED_CERT" >&2; exit 1; }
echo "OK: signer certificate unchanged ($cert)"

echo "PACKAGING_CHECKS_OK: model, dict, arm64 ORT closure, :ocr service, signature (static only; dlopen untested)"
