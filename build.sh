#!/usr/bin/env bash
# Builds and signs iqooui-motion on Linux / macOS.
# Usage: ABOUTMOTION_KEYSTORE_PASSWORD=... ./build.sh -t toolchain -k key.keystore -o out.apk
set -euo pipefail

TOOLCHAIN="${ABOUTMOTION_TOOLCHAIN:-toolchain}"
KEYSTORE="${ABOUTMOTION_KEYSTORE:-aboutmotion.keystore}"
ALIAS="${ABOUTMOTION_KEYSTORE_ALIAS:-aboutmotion}"
PASSWORD="${ABOUTMOTION_KEYSTORE_PASSWORD:-}"
OUTPUT="AboutMotion.apk"
ROOT="$(cd "$(dirname "$0")" && pwd)"

while getopts "t:k:a:p:o:" opt; do
  case "$opt" in
    t) TOOLCHAIN="$OPTARG" ;;
    k) KEYSTORE="$OPTARG" ;;
    a) ALIAS="$OPTARG" ;;
    p) PASSWORD="$OPTARG" ;;
    o) OUTPUT="$OPTARG" ;;
    *) echo "usage: $0 [-t toolchain] [-k keystore] [-a alias] [-p password] [-o output]" >&2; exit 2 ;;
  esac
done

need() { [ -e "$1" ] || { echo "missing: $1 ($2)" >&2; exit 1; }; }

ANDROID_JAR="${ANDROID_JAR:-$TOOLCHAIN/android-all-15.jar}"
API_JAR="${ABOUTMOTION_API_JAR:-$TOOLCHAIN/libxposed-api-102.jar}"
APKSIG="$TOOLCHAIN/apksig.jar"
AAPT2="${AAPT2:-$TOOLCHAIN/aapt2-bin/aapt2}"
D8="${D8:-$TOOLCHAIN/android-sdk/cmdline-tools/latest/bin/d8}"
[ -x "$AAPT2" ] || AAPT2="$TOOLCHAIN/aapt2-bin/aapt2.exe"
[ -x "$D8" ] || D8="$TOOLCHAIN/android-sdk/cmdline-tools/latest/bin/d8.bat"

need "$ANDROID_JAR" "Android platform stubs"
need "$API_JAR" "libxposed API 102"

need "$AAPT2" "aapt2"
need "$D8" "d8"
[ -n "$PASSWORD" ] || { echo "set ABOUTMOTION_KEYSTORE_PASSWORD" >&2; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/signer"

SOURCES=()
while IFS= read -r -d '' source; do SOURCES+=("$source"); done < <(find "$ROOT/src" -name '*.java' -print0)
javac -encoding UTF-8 -Xlint:-options -source 8 -target 8 \
      -cp "$ANDROID_JAR:$API_JAR" -d "$WORK/classes" "${SOURCES[@]}"
find "$WORK/classes" -name "*.class" -print0 | xargs -0 "$D8" --min-api 28 \
      --lib "$ANDROID_JAR" --classpath "$API_JAR" --output "$WORK/dex"

"$AAPT2" compile --dir "$ROOT/res" -o "$WORK/resources.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$ROOT/AndroidManifest.xml" \
         -o "$WORK/linked.apk" "$WORK/resources.zip"
python3 -m zipfile -e "$WORK/linked.apk" "$WORK/stage"
cp "$WORK/dex/classes.dex" "$WORK/stage/"
cp -r "$ROOT/assets/xposed/META-INF" "$WORK/stage/"
python3 "$ROOT/repack_apk.py" "$WORK/stage" "$WORK/dex/classes.dex" "$WORK/unsigned.apk"

if [ -f "$APKSIG" ]; then
  javac -encoding UTF-8 -cp "$APKSIG" -d "$WORK/signer" "$ROOT/tools/SignApk.java"
  java -cp "$APKSIG:$WORK/signer" SignApk "$KEYSTORE" "$ALIAS" "$PASSWORD" \
       "$WORK/unsigned.apk" "$(cd "$(dirname "$OUTPUT")" && pwd)/$(basename "$OUTPUT")"
else
  APKSIGNER="${APKSIGNER:-$TOOLCHAIN/apksigner}"
  [ -x "$APKSIGNER" ] || APKSIGNER="$(command -v apksigner || true)"
  [ -n "$APKSIGNER" ] || { echo "need either apksig.jar or apksigner" >&2; exit 1; }
  ABOUTMOTION_SIGN_PASSWORD="$PASSWORD" "$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" \
      --ks-pass env:ABOUTMOTION_SIGN_PASSWORD --key-pass env:ABOUTMOTION_SIGN_PASSWORD \
      --out "$OUTPUT" "$WORK/unsigned.apk"
  "$APKSIGNER" verify --print-certs "$OUTPUT"
fi
echo "Built: $OUTPUT"
