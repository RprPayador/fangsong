#!/bin/bash
set -euo pipefail
BT=/usr/lib/android-sdk/build-tools/29.0.3
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
rm -rf build/classes build/dex
mkdir -p build/classes build/dex
# Keep the original signing key when available so install -r remains valid.
if [ ! -f build/ks.jks ]; then
    if [ -f /root/work/fangsong/build/ks.jks ]; then
        cp /root/work/fangsong/build/ks.jks build/ks.jks
    else
        keytool -genkeypair -keystore build/ks.jks -storepass android -keypass android \
            -alias android -keyalg RSA -keysize 2048 -validity 10000 \
            -dname 'CN=Android Debug,O=Android,C=US' >/dev/null 2>&1
    fi
fi
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -cp /tmp/api-82.jar:$AJ -d build/classes $(find src -name '*.java') 2>build/javac.log || { cat build/javac.log; exit 1; }
java -cp /tmp/r8.jar com.android.tools.r8.D8 --lib $AJ --min-api 24 --output build/dex $(find build/classes -name '*.class')
$BT/aapt package -f -M AndroidManifest.xml -A assets -I $AJ -F build/unsigned.apk
(cd build/dex && $BT/aapt add ../unsigned.apk classes.dex >/dev/null)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
$BT/apksigner sign --ks build/ks.jks --ks-pass pass:android --key-pass pass:android --out build/fangsong-p0.apk build/aligned.apk
ls -la build/fangsong-p0.apk
