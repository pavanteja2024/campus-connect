#!/bin/bash
# Builds CampusConnect.apk on Ubuntu/Debian.
# sudo apt install default-jdk aapt apksigner zipalign dalvik-exchange libandroid-23-java
# First run creates release.keystore. Keep that file private and safe: updates must use the same one.
set -e
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build; mkdir -p build/classes
javac -nowarn -source 8 -target 8 -bootclasspath "$JAR" -d build/classes src/app/campusconnect/wifi/*.java
dalvik-exchange --dex --min-sdk-version=23 --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$JAR" -0 arsc -F build/raw.apk
(cd build && aapt add raw.apk classes.dex >/dev/null)
zipalign -f 4 build/raw.apk build/aligned.apk
if [ ! -f release.keystore ]; then
  head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > keystore.pass
  keytool -genkeypair -keystore release.keystore -alias campus -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Campus Connect" -storepass:file keystore.pass
fi
apksigner sign --ks release.keystore --ks-pass file:keystore.pass --out CampusConnect.apk build/aligned.apk
apksigner verify --verbose CampusConnect.apk | head -4
