#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$temp" \
    app/src/main/java/in/f6/camera/{Optics,Controls,Cube,Grade,PhotoTags,Shaders}.java tests/OpticsTest.java tests/ColorTest.java
java -cp "$temp" in.f6.camera.OpticsTest
java -ea -cp "$temp" in.f6.camera.ColorTest "$temp"
if [[ "${RUN_SHADERS:-0}" == 1 ]]; then
    python3 -B tests/check_shaders.py "$temp"
fi
python3 -B tests/simulate.py
python3 -B tests/check_movie.py
export SDK_TOOLS="${SDK_TOOLS:-${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/35.0.0}"
if [[ -f build/F6-Camera.apk ]]; then
    python3 tests/inspect_apk.py build/F6-Camera.apk
fi
