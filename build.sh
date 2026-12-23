#!/usr/bin/env bash
set -eu
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK directory}"
NDK=${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.2.12479018}
BT=${BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}
API=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$BT:$JAVA_HOME/bin:$PATH"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=aarch64-linux-android29-clang
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER=armv7a-linux-androideabi29-clang
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"

mkdir -p build/classes
rm -rf build/lib/*
mkdir -p build/lib/arm64-v8a build/lib/armeabi-v7a

# Rust core engine (64-bit + 32-bit ARM universal build)
cargo build --release --locked --target aarch64-linux-android
cargo build --release --locked --target armv7-linux-androideabi
cp target/aarch64-linux-android/release/libmochimo.so build/lib/arm64-v8a/
cp target/armv7-linux-androideabi/release/libmochimo.so build/lib/armeabi-v7a/

# Android resources, Java, DEX, 16KB-aligned APK, and signing
aapt2 compile --dir res -o build/res.zip
aapt2 link -A assets --java java -o build/app.apk -I "$API" --manifest AndroidManifest.xml build/res.zip
rm -f build/classes/app/mochimo/*.class
javac -source 8 -target 8 -bootclasspath "$BT/core-lambda-stubs.jar:$API" -d build/classes java/app/mochimo/*.java
d8 --min-api 29 --lib "$API" --output build build/classes/app/mochimo/*.class
(cd build && zip -q -r app.apk classes.dex lib)
zipalign -f -P 16 4 build/app.apk build/aligned.apk
KS=${KEYSTORE:-build/debug.jks}
KS_ALIAS=${KEY_ALIAS:-debug}
KS_PASS=${KEY_PASS:-android}
if [[ "$KS" == "build/debug.jks" && ! -f "$KS" ]]; then
  keytool -genkeypair -keystore "$KS" -alias "$KS_ALIAS" -storepass "$KS_PASS" -keypass "$KS_PASS" -dname CN=MochiMo -validity 10000 -keyalg RSA
fi
apksigner sign --ks "$KS" --ks-key-alias "$KS_ALIAS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" --out MochiMo.apk build/aligned.apk
apksigner verify --verbose MochiMo.apk
ls -lh MochiMo.apk
