#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
rm -rf build/test-classes
mkdir -p build/test-classes
core_java=()
mapfile -d '' -t core_java < <(find src/com/ruisui/fangsong/core -name '*.java' -print0 | sort -z)
test_java=()
mapfile -d '' -t test_java < <(find tests -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 -d build/test-classes \
    "${core_java[@]}" \
    "${test_java[@]}"
java -cp build/test-classes com.ruisui.fangsong.core.CoreTests
bash "$ROOT/tools/check_control_security.sh"
python3 "$ROOT/tools/test_check_control_security.py"
python3 "$ROOT/tools/ocr/test_check_android_packaging.py"
