#!/bin/bash
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir "$out/assets" "$out/classes" "$out/dex"
cp "$RUNNER_TEMP/SyntheticImageAccount.png" "$out/assets/"
android="$ANDROID_HOME/platforms/android-35/android.jar"
bt="$ANDROID_HOME/build-tools/35.0.1"
javac -source 8 -target 8 -cp "$android" -d "$out/classes" "$src/"*.java
"$bt/d8" --min-api 30 --lib "$android" --output "$out/dex" $(find "$out/classes" -name '*.class')
"$bt/aapt2" link -o "$out/unsigned.apk" --manifest "$src/AndroidManifest.xml" -I "$android" -A "$out/assets"
(cd "$out/dex" && zip -q "$out/unsigned.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
keytool -genkeypair -storetype PKCS12 -keystore "$out/ci.keystore" -storepass android -keypass android -alias ci -dname 'CN=Disposable synthetic picker only' -keyalg RSA -keysize 2048 -validity 3
"$bt/apksigner" sign --ks "$out/ci.keystore" --ks-pass pass:android --key-pass pass:android --out "$RUNNER_TEMP/SyntheticQrPicker.apk" "$out/aligned.apk"
"$bt/apksigner" verify "$RUNNER_TEMP/SyntheticQrPicker.apk"
cmp "$RUNNER_TEMP/SyntheticImageAccount.png" <(unzip -p "$RUNNER_TEMP/SyntheticQrPicker.apk" assets/SyntheticImageAccount.png)
