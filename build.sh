#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Proyectos/android-sdk}}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
XPOSED="$ROOT/libs/xposed-api-82.jar"
MOD="$ROOT/module"
BUILD="$ROOT/build"
DIST="$ROOT/dist"
KS="$ROOT/keystore.jks"
TMP="$ROOT/tools/tmp"

mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$DIST" "$TMP"
export JAVA_OPTS="-Djava.io.tmpdir=$TMP"
export _JAVA_OPTIONS="-Djava.io.tmpdir=$TMP"

if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias aurora \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Aurora UI, OU=Personal, O=Aurora, L=Local, C=ES" >/dev/null 2>&1
fi

rm -rf "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/res.zip" "$BUILD/base.apk"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

"$BT/aapt2" compile --dir "$MOD/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/base.apk" -I "$PLATFORM" --manifest "$MOD/AndroidManifest.xml" \
  -R "$BUILD/res.zip" --java "$BUILD/gen" --auto-add-overlay -A "$MOD/assets" -0 ttf \
  --min-sdk-version 29 --target-sdk-version 34 --version-code 2 --version-name 2.0.0

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -classpath "$PLATFORM:$XPOSED" -d "$BUILD/classes" \
  $(find "$MOD/src" "$BUILD/gen" -name '*.java')

java -Xmx2g -cp "$ROOT/tools/r8-9.6.3.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$PLATFORM" --output "$BUILD/dex" $(find "$BUILD/classes" -name '*.class')

cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD" && zip -q -j unsigned.apk dex/classes.dex)
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$DIST/AuroraUI.apk" "$BUILD/aligned.apk"
"$BT/apksigner" verify "$DIST/AuroraUI.apk"
ls -lh "$DIST/AuroraUI.apk"
