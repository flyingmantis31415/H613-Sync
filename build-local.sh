#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?Path to API 35 android.jar}"
: "${BUILD_TOOLS:?Path to Android build-tools 35 directory}"
: "${ECJ_JAR:?Path to Eclipse compiler jar (3.37.0)}"
: "${KEYSTORE:?Path to signing keystore}"
: "${KEY_ALIAS:=h613sync}"
: "${KEY_PASS:?Set keystore/key password}"
mkdir -p build/classes build/dex
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml --min-sdk-version 31 --target-sdk-version 34 -o build/unsigned.apk build/res.zip
java -jar "$ECJ_JAR" -source 8 -target 8 -proc:none -nowarn -classpath "$ANDROID_JAR" -d build/classes $(find app/src/main/java -name '*.java')
"$BUILD_TOOLS/d8" --min-api 31 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KEY_PASS --key-pass env:KEY_PASS --out build/H613Sync.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose build/H613Sync.apk
