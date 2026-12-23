#!/bin/bash
# Manual APK build (aapt2 + javac + d8 + zipalign + apksigner).
# Equivalent to `./gradlew assembleDebug`; useful in restricted CI/VM
# environments where the Gradle daemon cannot open a localhost socket.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
AMAP_VER="11.3.100_loc11.3.101_sea9.8.1"
mkdir -p build/deps build/gen build/classes build/dex
if [ ! -f build/deps/amap.jar ]; then
  curl -sS -L -o build/deps/amap.jar \
    "https://repo1.maven.org/maven2/com/amap/api/3dmap-location-search/$AMAP_VER/3dmap-location-search-$AMAP_VER.jar"
fi
if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=EmotoDash,C=CN" >/dev/null
fi
rm -rf build/gen/* build/classes/* build/dex/*
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets build/res.zip \
  --java build/gen --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 59 --version-name 2.55 --auto-add-overlay
find app/src/main/java build/gen -name '*.java' > build/sources.txt
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR:$BT/core-lambda-stubs.jar" -cp "$ANDROID_JAR:build/deps/amap.jar" \
  -d build/classes @build/sources.txt
"$JAVA_HOME/bin/java" -Xmx1024m -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --release --min-api 26 --lib "$ANDROID_JAR" --output build/dex \
  $(find build/classes -name '*.class') build/deps/amap.jar
python3 - <<'PY'
import zipfile, shutil
shutil.copy('build/unsigned.apk', 'build/app.apk')
import glob, os
with zipfile.ZipFile('build/app.apk', 'a', zipfile.ZIP_DEFLATED) as apk:
    for dex in sorted(glob.glob('build/dex/*.dex')):
        apk.write(dex, os.path.basename(dex))
    with zipfile.ZipFile('build/deps/amap.jar') as jar:
        for name in jar.namelist():
            if name.startswith('lib/') and name.endswith('.so'):
                apk.writestr(name, jar.read(name))
            # assets/ from the AMap jar live in app/src/main/assets and are
            # already packaged by aapt2 link -A above.
print('assembled build/app.apk')
PY
"$BT/zipalign" -f 4 build/app.apk build/aligned.apk
mkdir -p build/outputs
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out build/outputs/EmotoDash-v2.55.apk build/aligned.apk
"$BT/apksigner" verify --print-certs build/outputs/EmotoDash-v2.55.apk
ls -lh build/outputs/EmotoDash-v2.55.apk
