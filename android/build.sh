#!/usr/bin/env bash
# Build 我的密码本 APK without Gradle: javac -> d8 -> aapt2 -> zipalign -> apksigner.
# Toolchain (JDK 17 + Android platform 34 + build-tools 34) lives in ./toolchain.
set -euo pipefail
cd "$(dirname "$0")"

TC="$PWD/toolchain"
export JAVA_HOME="$TC/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
export LANG=C.UTF-8 LC_ALL=C.UTF-8
BT="$TC/sdk/build-tools/android-14"
ANDROID_JAR="$TC/sdk/platforms/android-34/android.jar"
OUT="$PWD/build"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res"

# 1. Compile Java against android.jar (Java 8 bytecode for d8)
find src -name '*.java' > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -cp "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

# 2. Dex
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

# 3. Resources + manifest + assets
"$BT/aapt2" compile --dir res -o "$OUT/res/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  --manifest AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  -A assets \
  --min-sdk-version 26 --target-sdk-version 34 \
  "$OUT/res/res.zip"

# 4. Add dex, align
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

# 5. Sign (self-signed release key, generated once and kept in ./keystore.jks)
if [ ! -f keystore.jks ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore keystore.jks \
    -alias passwordbook -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass passwordbook -keypass passwordbook \
    -dname "CN=Password Book, OU=App, O=Password Book, L=China, C=CN"
fi
"$BT/apksigner" sign --ks keystore.jks \
  --ks-pass pass:passwordbook --key-pass pass:passwordbook \
  --out "$OUT/password-book.apk" "$OUT/aligned.apk"

cp "$OUT/password-book.apk" "$PWD/../我的密码本.apk"
echo "APK: $PWD/../我的密码本.apk"
"$BT/apksigner" verify --print-certs "$PWD/../我的密码本.apk" | head -3
"$BT/aapt2" dump badging "$PWD/../我的密码本.apk" | head -8
ls -lh "$PWD/../我的密码本.apk"
