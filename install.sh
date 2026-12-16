#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APK="$ROOT/dist/AuroraUI.apk"
MODULE="com.aurora.uapp"
TARGET="com.extreamsd.usbaudioplayerpro"

if [ ! -f "$APK" ]; then
  echo "No existe $APK. Ejecuta ./build.sh primero." >&2
  exit 1
fi

adb install -r "$APK"
adb shell "su -c '/data/adb/lspd/cli modules enable $MODULE'"
adb shell "su -c '/data/adb/lspd/cli scope add $MODULE $TARGET/0'"
adb shell "am force-stop $TARGET"
echo "Aurora UI instalado y habilitado para $TARGET. Abre UAPP para verlo."
