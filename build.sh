#!/bin/sh
# Builds the APK without Gradle.
#   ./build.sh                 debug build (signed with a throwaway key)    -> build/space-screensaver-debug.apk
#   ./build.sh release         release build (signed with your release key) -> dist/space-screensaver-<version>.apk (+ .sha256)
#   ./build.sh [release] install   also installs it over adb:  ADB_TARGET=192.168.1.50:5555 ./build.sh install
# Needs: a JDK (11+), the Android SDK command-line tools with build-tools and platform 34 (see README).
set -eu
cd "$(dirname "$0")"
MODE=debug; INSTALL=no
for a in "$@"; do case "$a" in release) MODE=release ;; install) INSTALL=yes ;; *) echo "unknown argument: $a" >&2; exit 2 ;; esac; done

MIN_SDK=21; TARGET_SDK=34
VERSION=$(cat VERSION); IFS=. read -r MA MI PA <<EOV
$VERSION
EOV
CODE=$((MA * 10000 + MI * 100 + PA))

# --- find the SDK and a JDK ---
SDK=""
for d in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
  [ -n "$d" ] && [ -d "$d/build-tools" ] && SDK=$d && break
done
[ -n "$SDK" ] || { echo "Android SDK not found: set ANDROID_HOME (needs build-tools and platforms;android-34)" >&2; exit 1; }
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
AJ="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
if ! javac -version >/dev/null 2>&1; then
  for j in /opt/homebrew/opt/openjdk@17 /opt/homebrew/opt/openjdk /usr/local/opt/openjdk@17 /usr/lib/jvm/default-java; do
    [ -x "$j/bin/javac" ] && export JAVA_HOME="$j" PATH="$j/bin:$PATH" && break
  done
fi
javac -version >/dev/null 2>&1 || { echo "No JDK found: install one (e.g. brew install openjdk@17)" >&2; exit 1; }

# --- compile ---
rm -rf build/obj build/dex build/*.apk build/res.zip; mkdir -p build/obj build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk --manifest AndroidManifest.xml -I "$AJ" -A assets \
  --min-sdk-version $MIN_SDK --target-sdk-version $TARGET_SDK --version-code $CODE --version-name "$VERSION" build/res.zip
javac --release 8 -Xlint:-options -classpath "$AJ" -d build/obj $(find src -name '*.java')
"$BT/d8" --lib "$AJ" --min-api $MIN_SDK --output build/dex $(find build/obj -name '*.class')
(cd build/dex && zip -q ../base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk

# --- sign ---
if [ "$MODE" = release ]; then
  KS="${SPACESAVER_KEYSTORE:-$HOME/.config/space-screensaver/release.keystore}"
  PW="${SPACESAVER_KEYSTORE_PASSFILE:-$HOME/.config/space-screensaver/release.pass}"
  [ -f "$KS" ] && [ -f "$PW" ] || { echo "No release key. Create one once with: tools/make-release-key.sh" >&2; exit 1; }
  mkdir -p dist; OUT="dist/space-screensaver-$VERSION.apk"; ALIAS=space
else
  KS=build/debug.keystore; PW=build/debug.pass; OUT=build/space-screensaver-debug.apk; ALIAS=debug
  if [ ! -f "$KS" ]; then printf 'android\n' > "$PW"; keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias debug \
      -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=debug" >/dev/null 2>&1; fi
fi
rm -f "$OUT" "$OUT.idsig"
"$BT/apksigner" sign --ks "$KS" --ks-pass "file:$PW" --ks-key-alias "$ALIAS" --min-sdk-version $MIN_SDK --v4-signing-enabled false --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT"
[ "$MODE" = release ] && (cd dist && shasum -a 256 "space-screensaver-$VERSION.apk" > "space-screensaver-$VERSION.apk.sha256")
echo "built $OUT ($(du -h "$OUT" | cut -f1)), version $VERSION, minSdk $MIN_SDK"

if [ "$INSTALL" = yes ]; then
  T="${ADB_TARGET:-}"; [ -n "$T" ] && adb connect "$T" >/dev/null
  adb ${T:+-s "$T"} install -r "$OUT"
fi
