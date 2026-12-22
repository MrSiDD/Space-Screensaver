#!/bin/sh
# Creates the release signing key ONCE, outside the repository. Back it up: updates only install over the same key.
set -eu
if ! keytool -help >/dev/null 2>&1; then
  for j in /opt/homebrew/opt/openjdk@17 /opt/homebrew/opt/openjdk /usr/local/opt/openjdk@17 /usr/lib/jvm/default-java; do
    [ -x "$j/bin/keytool" ] && export PATH="$j/bin:$PATH" && break
  done
fi
keytool -help >/dev/null 2>&1 || { echo "No JDK found (keytool)" >&2; exit 1; }
DIR="${SPACESAVER_KEY_DIR:-$HOME/.config/space-screensaver}"
[ -f "$DIR/release.keystore" ] && { echo "Key already exists in $DIR (not touching it)"; exit 0; }
mkdir -p "$DIR"; chmod 700 "$DIR"
umask 077
openssl rand -base64 24 > "$DIR/release.pass"
keytool -genkeypair -keystore "$DIR/release.keystore" -storepass:file "$DIR/release.pass" -keypass:file "$DIR/release.pass" \
  -alias space -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Space Screensaver"
echo "Created $DIR/release.keystore and release.pass. BACK THESE TWO FILES UP somewhere safe and private."
