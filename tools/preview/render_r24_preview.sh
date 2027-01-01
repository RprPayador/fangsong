#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
rm -rf build/r24-preview-classes
mkdir -p build/r24-preview-classes
core_java=()
mapfile -d '' -t core_java < <(find src/com/ruisui/fangsong/core -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 -d build/r24-preview-classes \
    "${core_java[@]}" \
    tools/preview/R24Preview.java
java -Djava.awt.headless=true -cp build/r24-preview-classes \
    R24Preview evidence/v118/r24-preview.png \
    | tee evidence/v118/r24-preview.log
