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

exec python3 "$ROOT/tools/ocr/check_android_packaging.py" --root "$ROOT" "$APK"
