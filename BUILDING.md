# Building Shivam

**Status: this source was written without access to a Gradle/Android SDK, so it has NOT been compiled yet.**
Expect to fix a few compile errors on the first build. Paste the exact error output into your next message and they get fixed.

Tested toolchain target: JDK 17, Gradle 8.7, Android Gradle Plugin 8.5.2, Kotlin 1.9.24, compileSdk 34.

## Option A — GitHub Actions (most reliable for phones)
1. Push this folder to a **private** GitHub repo. 2. Actions → *build* → Run workflow. 3. Download artifact `shivam-debug-apk`.
(Workflow written but not yet run.)

## Option B — Termux on the phone (may not work on every device)
```
pkg update && pkg install openjdk-17 gradle git
bash scripts/termux-build.sh check      # reports what is missing
bash scripts/termux-build.sh build      # gradle test assembleDebug, then prints the real APK path + sha256
```
Hard part: the Android SDK. Google's `build-tools` ship **x86_64** binaries (aapt2, zipalign). On an arm64 phone you need
an arm64 `aapt2` (check what `pkg search aapt2` offers in your Termux) and then set in `gradle.properties`:
`android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2`.
Set `ANDROID_HOME` to an SDK folder containing `platforms/android-34` and `build-tools`. If you cannot get this working,
use Option A or a PC (`gradle assembleDebug`).

Debug APK path after a successful build: `app/build/outputs/apk/debug/app-debug.apk`
(the script verifies the file exists; it never invents a result).

## Gradle wrapper
`gradle/wrapper/gradle-wrapper.properties` is included, but the binary `gradle-wrapper.jar` cannot be generated offline.
Run once with network: `gradle wrapper --gradle-version 8.7` — or just use the `gradle` command everywhere.

## Release (signed) build
Create **your own** keystore outside the repo: `keytool -genkeypair -v -keystore ~/shivam.jks -alias shivam -keyalg RSA -keysize 2048 -validity 10000`
```
export SHIVAM_KEYSTORE=$HOME/shivam.jks SHIVAM_KEY_ALIAS=shivam
read -s SHIVAM_KEYSTORE_PASSWORD; read -s SHIVAM_KEY_PASSWORD; export SHIVAM_KEYSTORE_PASSWORD SHIVAM_KEY_PASSWORD
bash scripts/termux-build.sh release
```
Never commit the keystore or passwords. Installing an APK needs "Install unknown apps" permission for the installing app.
