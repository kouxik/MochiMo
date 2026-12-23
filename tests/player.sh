#!/bin/bash
set -eu
ANDROID_JAR=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-35/android.jar}
mkdir -p build/check/com/android/tools build/robo
cat >build/check/com/android/tools/test_config.properties <<CONF
android_merged_manifest=$PWD/AndroidManifest.xml
android_resource_apk=$PWD/MochiMo.apk
android_custom_package=app.mochimo
CONF
(cd build/robo && python3 ../../tests/robo_deps.py)
cp="build/check:build/classes:build/robo/*"
javac -proc:none -cp "$ANDROID_JAR:$cp" -d build/check tests/PlayerLayoutTest.java
java -DcaptureIntro=${CAPTURE_INTRO:-false} -Drobolectric.offline=true -Drobolectric.dependency.dir=build/robo -cp "$cp" org.junit.runner.JUnitCore app.mochimo.PlayerLayoutTest
