#!/data/data/com.termux/files/usr/bin/bash
# Shivam - Termux build helper. It CHECKS and BUILDS; it never pretends. Run: bash scripts/termux-build.sh [check|build|release]
set -u
cd "$(dirname "$0")/.."
MODE="${1:-check}"
ok=1
need() { if command -v "$1" >/dev/null 2>&1; then echo "[ok]   $1: $(command -v "$1")"; else echo "[MISSING] $1  ->  $2"; ok=0; fi; }

echo "== Prerequisites =="; echo "arch: $(uname -m)"
need java "pkg install openjdk-17"
need gradle "pkg install gradle   (or run 'gradle wrapper --gradle-version 8.7' once with network, then use ./gradlew)"
java -version 2>&1 | head -1
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK/platforms/android-34" ]; then
  echo "[MISSING] Android SDK with platforms/android-34 (set ANDROID_HOME). Google's SDK build-tools are x86_64 binaries;"
  echo "          on an aarch64 phone you need an aarch64 aapt2 (see BUILDING.md). If that is impractical, use the GitHub Actions workflow."
  ok=0
else
  echo "[ok]   ANDROID_HOME=$SDK"; echo "sdk.dir=$SDK" > local.properties
fi
AAPT2="$(command -v aapt2 || true)"
if [ -n "$AAPT2" ]; then echo "[ok]   aapt2: $AAPT2 (enable android.aapt2FromMavenOverride in gradle.properties if the Maven aapt2 fails to run)"; else echo "[note] aapt2 not on PATH (only needed on non-x86 devices)"; fi
[ "$MODE" = "check" ] && { [ $ok = 1 ] && echo "Prerequisites look OK." || echo "Fix the items above first."; exit $((1-ok)); }
[ $ok = 1 ] || { echo "Cannot build: prerequisites missing."; exit 1; }

GR=gradle; [ -x ./gradlew ] && GR=./gradlew
if [ "$MODE" = "build" ]; then
  $GR --no-daemon test assembleDebug || { echo "BUILD FAILED - see the error output above. No APK was produced by this run."; exit 1; }
  APK="app/build/outputs/apk/debug/app-debug.apk"
elif [ "$MODE" = "release" ]; then
  : "${SHIVAM_KEYSTORE:?set SHIVAM_KEYSTORE (path to YOUR keystore) and the *_PASSWORD/ALIAS variables, see BUILDING.md}"
  $GR --no-daemon assembleRelease \
    -PSHIVAM_KEYSTORE="$SHIVAM_KEYSTORE" -PSHIVAM_KEYSTORE_PASSWORD="$SHIVAM_KEYSTORE_PASSWORD" \
    -PSHIVAM_KEY_ALIAS="$SHIVAM_KEY_ALIAS" -PSHIVAM_KEY_PASSWORD="$SHIVAM_KEY_PASSWORD" || { echo "RELEASE BUILD FAILED"; exit 1; }
  APK="app/build/outputs/apk/release/app-release.apk"
else echo "usage: $0 [check|build|release]"; exit 2; fi

if [ -f "$APK" ]; then echo "APK: $(pwd)/$APK"; ls -l "$APK"; sha256sum "$APK"; else echo "Gradle finished but $APK does not exist. Find outputs with: find app/build/outputs -name '*.apk'"; exit 1; fi
