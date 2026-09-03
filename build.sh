#!/bin/bash
set -e
SDK=/opt/android-sdk
BT=$SDK/build-tools/34.0.0
PLATFORM=$SDK/platforms/android-34/android.jar
XP=libs/xposed-api-82.jar
cd /opt/aplm-dl
OUT=out
VER=$(grep -oP 'versionName="\K[^"]+' AndroidManifest.xml)
rm -rf $OUT && mkdir -p $OUT/classes

echo "[1/6] aapt2 compile"
$BT/aapt2 compile --dir res -o $OUT/res.zip

echo "[2/6] aapt2 link (含 assets)"
$BT/aapt2 link -o $OUT/base.apk -I $PLATFORM \
    --manifest AndroidManifest.xml -A assets \
    -R $OUT/res.zip --auto-add-overlay

echo "[3/6] javac (xposed jar 仅 classpath)"
javac -source 8 -target 8 -bootclasspath $PLATFORM -classpath $XP \
    -d $OUT/classes $(find src -name "*.java") 2>&1 | tee $OUT/javac.log
if grep -q "error:" $OUT/javac.log; then exit 1; fi

echo "[4/6] d8 dex (不含 xposed 类)"
$BT/d8 --lib $PLATFORM --lib $XP --release --output $OUT $(find $OUT/classes -name "*.class")

echo "[5/6] zip + align"
cd $OUT && zip -j -q base.apk classes.dex
$BT/zipalign -f 4 base.apk aligned.apk

echo "[6/6] sign"
$BT/apksigner sign --ks ../aplm-dl.keystore \
    --ks-pass pass:aplmdl123 --key-pass pass:aplmdl123 \
    --out aplm-dl-v$VER.apk aligned.apk
echo "✅ 产物: out/aplm-dl-v$VER.apk"
ls -la aplm-dl-v*.apk
