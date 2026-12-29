#!/usr/bin/env bash
set -euo pipefail
: "${DOT_KEYSTORE_BASE64:?Add DOT_KEYSTORE_BASE64 in Actions secrets}"
: "${DOT_KEYSTORE_PASSWORD:?Add DOT_KEYSTORE_PASSWORD in Actions secrets}"
export DOT_KEY_PASSWORD="${DOT_KEY_PASSWORD:-$DOT_KEYSTORE_PASSWORD}"
tools="$ANDROID_HOME/build-tools/37.0.0"
input=app/build/outputs/apk/release/app-release-unsigned.apk
badging=$("$tools/aapt2" dump badging "$input")
package=$(awk -F"'" '/^package:/{print $2;exit}' <<< "$badging")
code=$(awk -F"'" '/^package:/{print $4;exit}' <<< "$badging")
version=$(awk -F"'" '/^package:/{print $6;exit}' <<< "$badging")
[[ "$package" == com.akash.dot && "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$code" =~ ^[0-9]+$ && "$code" -gt 16 ]] || {
  echo "::error::Unexpected DOT package or version."
  exit 1
}
umask 077
store=$(mktemp "$RUNNER_TEMP/dot-store.XXXXXXXX")
trap 'rm -f "$store"' EXIT
printf '%s' "$DOT_KEYSTORE_BASE64" | base64 --decode > "$store"
unset DOT_KEYSTORE_BASE64
mkdir -p dist
apk="DOT-v$version.apk"
"$tools/zipalign" -c 4 "$input"
"$tools/apksigner" sign --ks "$store" --ks-key-alias "${DOT_KEY_ALIAS:-dot}" \
  --ks-pass env:DOT_KEYSTORE_PASSWORD --key-pass env:DOT_KEY_PASSWORD \
  --v4-signing-enabled false --out "dist/$apk" "$input"
report=$("$tools/apksigner" verify --print-certs "dist/$apk")
actual=$(awk '/certificate SHA-256 digest:/ {print $NF}' <<< "$report")
# Public signing certificate fingerprint of DOT-v2.6.0.apk.
expected=${EXPECTED_CERT:-39f5500a5fbb6abb9812cb02a342a9589fcaeb51d5dc7dbc1031489e1412ca50}
expected=${expected//:/}
if [[ "$actual" != "${expected,,}" || "$report" == *"CN=Android Debug"* ]]; then
  echo "::error::Unexpected signing certificate. Use the original DOT release key."
  exit 1
fi
(cd dist && sha256sum "$apk" > "$apk.sha256" && sha256sum -c "$apk.sha256")
echo "Verified $apk (versionCode $code)" >> "$GITHUB_STEP_SUMMARY"
