#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
rm -rf build/r23-preview-classes
mkdir -p build/r23-preview-classes
core_java=()
mapfile -d '' -t core_java < <(find src/com/ruisui/fangsong/core -name '*.java' -print0 | sort -z)
javac -encoding UTF-8 -source 8 -target 8 -d build/r23-preview-classes \
    "${core_java[@]}" \
    tools/preview/R23Preview.java
java -Djava.awt.headless=true -cp build/r23-preview-classes \
    R23Preview evidence/v118/r23-preview.png \
    | tee evidence/v118/r23-preview.log
