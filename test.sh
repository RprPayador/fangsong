#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
rm -rf build/test-classes
mkdir -p build/test-classes
javac -encoding UTF-8 -source 8 -target 8 -d build/test-classes \
    $(find src/com/ruisui/fangsong/core -name '*.java' | sort) \
    $(find tests -name '*.java' | sort)
java -cp build/test-classes com.ruisui.fangsong.core.CoreTests
bash "$ROOT/tools/check_control_security.sh"
python3 "$ROOT/tools/test_check_control_security.py"
python3 "$ROOT/tools/ocr/test_check_android_packaging.py"
