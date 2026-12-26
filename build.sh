#!/usr/bin/env bash
# Standalone command-line build with Android SDK platform 35 and Build Tools 35.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
platform="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
tools="${SDK_TOOLS:-$sdk/build-tools/35.0.0}"
out="$PWD/build"
src="$PWD/app/src/main"
mkdir -p "$out"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
mkdir "$temp/classes" "$temp/dex"
"$tools/aapt2" compile --dir "$src/res" -o "$temp/res.zip"
"$tools/aapt2" link -o "$temp/app.apk" -I "$platform" --manifest "$src/AndroidManifest.xml" \
  --min-sdk-version 30 --target-sdk-version 35 --version-code 4 --version-name 3.0.0 "$temp/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 -Xlint:unchecked \
  -bootclasspath "$platform:$tools/core-lambda-stubs.jar" -d "$temp/classes" "$src"/java/in/f6/camera/*.java
"$tools/d8" --lib "$platform" --min-api 30 --release --output "$temp/dex" "$temp"/classes/in/f6/camera/*.class
python3 - "$temp/app.apk" "$temp/dex/classes.dex" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1],"a") as archive:
    archive.write(sys.argv[2],"classes.dex",compress_type=zipfile.ZIP_DEFLATED)
    r=archive.getinfo("resources.arsc")
    archive.fp.seek(r.header_offset+26)
    import struct
    n,e=struct.unpack("<HH",archive.fp.read(4))
    assert r.compress_type==0 and (r.header_offset+30+n+e)%4==0
PY
# Use a personal key for subsequent updates. Never bundle it with the source.
: "${KEYSTORE:?Enter the path of your PKCS12/JKS file}"
: "${KS_PASS:?Provide KS_PASS in your environment}"
"$tools/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KS_PASS --ks-key-alias "${KEY_ALIAS:-f6}" \
   --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
   --out "$out/F6-Camera.apk" "$temp/app.apk"
"$tools/apksigner" verify --verbose --print-certs "$out/F6-Camera.apk"
